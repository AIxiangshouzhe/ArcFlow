import AVFoundation
import Foundation

public enum AudioCaptureError: LocalizedError {
    case permissionDenied
    case engineSetupFailed(String)

    public var errorDescription: String? {
        switch self {
        case .permissionDenied:
            return "麦克风权限被拒绝，请在 iPhone 设置 → 声弧 → 麦克风 中允许访问"
        case .engineSetupFailed(let msg):
            return "无法打开麦克风：\(msg)"
        }
    }
}

/// Native iOS 16kHz Int16 PCM microphone capturer using AVAudioEngine + AVAudioSession (supports background audio).
/// Includes continuous fractional-phase resampling, RMS software AGC + tanh soft limiter, and a 10-second ring buffer.
public final class AudioCaptureService: @unchecked Sendable {
    private static let targetSampleRate: Double = 16000.0
    private static let frameSamples100ms = 1600
    private static let ringBufferBytes = 16000 * 2 * 10 // 10 seconds
    private static let noiseFloorRms: Float = 0.008
    private static let maxSwGain: Float = 4.5

    private let lock = NSLock()
    private var engine: AVAudioEngine?
    private var isRunning = false
    private var _isPaused = false
    private var _agcEnabled = true
    private var softwareGain: Float = 1.0

    private var pendingSamples: [Float] = []
    private var resamplePos: Double = 0
    private var prevSample: Float = 0
    private var hasPrevSample = false

    private var ringBuffer = [UInt8](repeating: 0, count: ringBufferBytes)
    private var ringWritePos = 0
    private var ringFilled = false

    private var interruptionObserver: NSObjectProtocol?
    private var routeChangeObserver: NSObjectProtocol?
    private var configChangeObserver: NSObjectProtocol?
    private var mediaResetObserver: NSObjectProtocol?

    private var _onFrame: (@Sendable (_ pcmData: Data?, _ rms: Float) -> Void)?
    private var _onError: (@Sendable (_ message: String) -> Void)?

    public var onFrame: (@Sendable (_ pcmData: Data?, _ rms: Float) -> Void)? {
        get { lock.withLock { _onFrame } }
        set { lock.withLock { _onFrame = newValue } }
    }
    public var onError: (@Sendable (_ message: String) -> Void)? {
        get { lock.withLock { _onError } }
        set { lock.withLock { _onError = newValue } }
    }

    public var isPaused: Bool {
        get { lock.withLock { _isPaused } }
        set {
            lock.withLock {
                _isPaused = newValue
                if newValue {
                    resamplePos = 0
                    hasPrevSample = false
                }
            }
        }
    }

    public var agcEnabled: Bool {
        get { lock.withLock { _agcEnabled } }
        set {
            lock.withLock {
                _agcEnabled = newValue
                if !newValue { softwareGain = 1.0 }
            }
        }
    }

    public init() {}

    deinit {
        stop()
    }

    public func requestPermission() async -> Bool {
        await AVAudioApplication.requestRecordPermission()
    }

    public func start() async throws {
        let granted = await requestPermission()
        guard granted else { throw AudioCaptureError.permissionDenied }

        let session = AVAudioSession.sharedInstance()
        do {
            try session.setCategory(
                .playAndRecord,
                mode: .measurement,
                options: [.defaultToSpeaker, .allowBluetoothHFP, .mixWithOthers]
            )
            try session.setPreferredSampleRate(Self.targetSampleRate)
            try session.setPreferredIOBufferDuration(0.02)
            try session.setActive(true, options: [])
        } catch {
            throw AudioCaptureError.engineSetupFailed(error.localizedDescription)
        }

        removeObservers()

        let newEngine = AVAudioEngine()
        let inputNode = newEngine.inputNode
        let hwFormat = inputNode.outputFormat(forBus: 0)
        guard hwFormat.sampleRate > 0, hwFormat.channelCount > 0 else {
            throw AudioCaptureError.engineSetupFailed("无效的音频输入格式")
        }

        lock.withLock {
            pendingSamples.removeAll(keepingCapacity: true)
            resamplePos = 0
            prevSample = 0
            hasPrevSample = false
            softwareGain = 1.0
            ringWritePos = 0
            ringFilled = false
            isRunning = true
            engine = newEngine
        }

        let tapBufferSize: AVAudioFrameCount = 1024
        inputNode.installTap(onBus: 0, bufferSize: tapBufferSize, format: hwFormat) { [weak self] buffer, _ in
            self?.processInputBuffer(buffer, inputSampleRate: buffer.format.sampleRate)
        }

        newEngine.prepare()
        do {
            try newEngine.start()
        } catch {
            stop()
            throw AudioCaptureError.engineSetupFailed(error.localizedDescription)
        }

        interruptionObserver = NotificationCenter.default.addObserver(
            forName: AVAudioSession.interruptionNotification,
            object: session,
            queue: nil
        ) { [weak self] note in
            self?.handleInterruption(note)
        }
        routeChangeObserver = NotificationCenter.default.addObserver(
            forName: AVAudioSession.routeChangeNotification,
            object: session,
            queue: nil
        ) { [weak self] note in
            self?.handleRouteChange(note)
        }
        configChangeObserver = NotificationCenter.default.addObserver(
            forName: .AVAudioEngineConfigurationChange,
            object: newEngine,
            queue: nil
        ) { [weak self] _ in
            self?.reconfigureAndRestartEngine()
        }
        mediaResetObserver = NotificationCenter.default.addObserver(
            forName: AVAudioSession.mediaServicesWereResetNotification,
            object: session,
            queue: nil
        ) { [weak self] _ in
            self?.reconfigureAndRestartEngine()
        }
    }

    private func removeObservers() {
        let nc = NotificationCenter.default
        if let obs = interruptionObserver { nc.removeObserver(obs); interruptionObserver = nil }
        if let obs = routeChangeObserver { nc.removeObserver(obs); routeChangeObserver = nil }
        if let obs = configChangeObserver { nc.removeObserver(obs); configChangeObserver = nil }
        if let obs = mediaResetObserver { nc.removeObserver(obs); mediaResetObserver = nil }
    }

    public func stop() {
        removeObservers()
        let eng = lock.withLock { () -> AVAudioEngine? in
            isRunning = false
            _onFrame = nil
            _onError = nil
            pendingSamples.removeAll()
            resamplePos = 0
            prevSample = 0
            hasPrevSample = false
            let e = engine
            engine = nil
            return e
        }
        if let eng {
            eng.inputNode.removeTap(onBus: 0)
            eng.stop()
        }
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }

    public func clearUnsentBuffer() {
        lock.withLock {
            ringWritePos = 0
            ringFilled = false
        }
    }

    public func bufferUnsentFrame(_ data: Data) {
        guard !data.isEmpty else { return }
        lock.withLock {
            data.withUnsafeBytes { raw in
                guard let base = raw.bindMemory(to: UInt8.self).baseAddress else { return }
                var offset = 0
                var remaining = data.count
                while remaining > 0 {
                    let space = ringBuffer.count - ringWritePos
                    let copyLen = min(space, remaining)
                    for i in 0..<copyLen {
                        ringBuffer[ringWritePos + i] = base[offset + i]
                    }
                    ringWritePos += copyLen
                    if ringWritePos >= ringBuffer.count {
                        ringWritePos = 0
                        ringFilled = true
                    }
                    offset += copyLen
                    remaining -= copyLen
                }
            }
        }
    }

    public func drainUnsentAudio() -> Data {
        lock.withLock {
            let avail = ringFilled ? ringBuffer.count : ringWritePos
            guard avail > 0 else { return Data() }
            var out = [UInt8](repeating: 0, count: avail)
            let start = ringFilled ? ringWritePos : 0
            let first = min(avail, ringBuffer.count - start)
            for i in 0..<first { out[i] = ringBuffer[start + i] }
            if first < avail {
                for i in 0..<(avail - first) { out[first + i] = ringBuffer[i] }
            }
            ringWritePos = 0
            ringFilled = false
            return Data(out)
        }
    }

    private func handleInterruption(_ note: Notification) {
        guard let info = note.userInfo,
              let typeRaw = info[AVAudioSessionInterruptionTypeKey] as? UInt,
              let type = AVAudioSession.InterruptionType(rawValue: typeRaw) else { return }
        switch type {
        case .began:
            let cb = lock.withLock { _onFrame }
            cb?(nil, 0)
        case .ended:
            let shouldContinue = lock.withLock { isRunning }
            guard shouldContinue else { return }
            let optsRaw = info[AVAudioSessionInterruptionOptionKey] as? UInt ?? 0
            let opts = AVAudioSession.InterruptionOptions(rawValue: optsRaw)
            if opts.contains(.shouldResume) {
                reconfigureAndRestartEngine()
            }
        @unknown default:
            break
        }
    }

    private func handleRouteChange(_ note: Notification) {
        guard let info = note.userInfo,
              let reasonRaw = info[AVAudioSessionRouteChangeReasonKey] as? UInt,
              let reason = AVAudioSession.RouteChangeReason(rawValue: reasonRaw) else { return }
        switch reason {
        case .newDeviceAvailable, .oldDeviceUnavailable, .categoryChange, .override:
            reconfigureAndRestartEngine()
        default:
            break
        }
    }

    private func reconfigureAndRestartEngine() {
        let eng = lock.withLock { isRunning ? engine : nil }
        guard let eng else { return }
        do {
            try AVAudioSession.sharedInstance().setActive(true)
            let inputNode = eng.inputNode
            inputNode.removeTap(onBus: 0)
            let hwFormat = inputNode.outputFormat(forBus: 0)
            guard hwFormat.sampleRate > 0, hwFormat.channelCount > 0 else { return }
            lock.withLock {
                pendingSamples.removeAll(keepingCapacity: true)
                resamplePos = 0
                prevSample = 0
                hasPrevSample = false
            }
            inputNode.installTap(onBus: 0, bufferSize: 1024, format: hwFormat) { [weak self] buffer, _ in
                self?.processInputBuffer(buffer, inputSampleRate: buffer.format.sampleRate)
            }
            eng.prepare()
            if !eng.isRunning {
                try eng.start()
            }
        } catch {
            let errCb = lock.withLock { _onError }
            errCb?("音频路由切换后恢复失败：\(error.localizedDescription)")
        }
    }

    private func processInputBuffer(_ buffer: AVAudioPCMBuffer, inputSampleRate: Double) {
        guard let floatData = buffer.floatChannelData else { return }
        let frameCount = Int(buffer.frameLength)
        guard frameCount > 0 else { return }
        let channelCount = Int(buffer.format.channelCount)

        // Downmix to mono Float array
        var mono = [Float](repeating: 0, count: frameCount)
        if channelCount == 1 {
            let ch0 = floatData[0]
            for i in 0..<frameCount { mono[i] = ch0[i] }
        } else {
            let scale = 1.0 / Float(channelCount)
            for ch in 0..<channelCount {
                let ptr = floatData[ch]
                for i in 0..<frameCount { mono[i] += ptr[i] * scale }
            }
        }

        var framesToEmit: [(Data, Float)] = []
        var pausedTick = false

        lock.withLock {
            guard isRunning else { return }
            if _isPaused {
                pausedTick = true
                return
            }

            if abs(inputSampleRate - Self.targetSampleRate) < 1.0 {
                pendingSamples.append(contentsOf: mono)
            } else {
                let ratio = inputSampleRate / Self.targetSampleRate
                var pos = hasPrevSample ? resamplePos : 0.0
                let limit = Double(frameCount - 1)
                while pos < limit {
                    let i0 = Int(floor(pos))
                    let frac = Float(pos - Double(i0))
                    let s0 = i0 < 0 ? prevSample : mono[i0]
                    let s1 = mono[i0 + 1]
                    pendingSamples.append(s0 + (s1 - s0) * frac)
                    pos += ratio
                }
                prevSample = mono[frameCount - 1]
                hasPrevSample = true
                resamplePos = pos - Double(frameCount)
            }

            while pendingSamples.count >= Self.frameSamples100ms {
                let chunk = Array(pendingSamples.prefix(Self.frameSamples100ms))
                pendingSamples.removeFirst(Self.frameSamples100ms)
                framesToEmit.append(encodeFrameLocked(chunk))
            }
        }

        let frameCb = lock.withLock { _onFrame }
        if pausedTick {
            frameCb?(nil, 0)
            return
        }
        for (pcm, rms) in framesToEmit {
            frameCb?(pcm, rms)
        }
    }

    private func encodeFrameLocked(_ samples: [Float]) -> (Data, Float) {
        let n = samples.count
        var sumSq: Float = 0
        for s in samples { sumSq += s * s }
        let rawRms = sqrt(sumSq / Float(n))

        if _agcEnabled && rawRms > Self.noiseFloorRms {
            let desired = min(Self.maxSwGain, max(1.0, 0.14 / rawRms))
            let alpha: Float = desired < softwareGain ? 0.35 : 0.08
            softwareGain += (desired - softwareGain) * alpha
        } else if !_agcEnabled {
            softwareGain = 1.0
        }

        let gain = softwareGain
        var pcm = [Int16](repeating: 0, count: n)
        var outSumSq: Float = 0
        for i in 0..<n {
            var v = samples[i] * gain
            if abs(v) > 0.85 { v = tanh(v) }
            v = max(-1.0, min(1.0, v))
            let sampleInt = v < 0 ? Int16(max(-32768, Int(v * 32768.0))) : Int16(min(32767, Int(v * 32767.0)))
            pcm[i] = sampleInt.littleEndian
            outSumSq += v * v
        }

        let outRms = min(1.0, sqrt(outSumSq / Float(n)) * 3.2)
        let data = pcm.withUnsafeBufferPointer { Data(buffer: $0) }
        return (data, outRms)
    }
}
