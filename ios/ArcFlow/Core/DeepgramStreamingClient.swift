import Foundation

public enum DeepgramEvent: Sendable {
    case results(transcript: String, confidence: Double, isFinal: Bool, speechFinal: Bool, startSec: Double, durationSec: Double)
    case utteranceEnd(lastWordEndSec: Double)
    case metadata(requestId: String?)
    case error(message: String, code: String?)
    case unknown
}

public struct DeepgramConfig: Sendable {
    public let apiKey: String
    public let model: String
    public let endpointingMs: Int
    public let utteranceEndMs: Int
    public let keytermItems: [URLQueryItem]
}

/// Native URLSessionWebSocketTask Deepgram streaming ASR client.
public final class DeepgramStreamingClient: NSObject, URLSessionWebSocketDelegate, @unchecked Sendable {
    private let queue = DispatchQueue(label: "com.arcflow.deepgram")
    private var urlSession: URLSession?
    private var socketTask: URLSessionWebSocketTask?
    private var config: DeepgramConfig?

    private let stateLock = NSLock()
    private var fastOpenTask: URLSessionWebSocketTask?
    private var shouldStayConnected = false
    private var hasConnectedOnce = false
    private var consecutiveInitialFailures = 0
    private var reconnectAttempt = 0
    private var isSocketOpen = false
    private var lastAudioSentAt = Date()
    private var keepAliveTimer: DispatchSourceTimer?
    private var reconnectWorkItem: DispatchWorkItem?

    private var _onEvent: (@Sendable (DeepgramEvent) -> Void)?
    private var _onStateChange: (@Sendable (ASRConnectionState, String) -> Void)?
    private var _onReconnectReplay: (@Sendable (_ isReconnect: Bool) -> Data?)?

    public var onEvent: (@Sendable (DeepgramEvent) -> Void)? {
        get { stateLock.withLock { _onEvent } }
        set { stateLock.withLock { _onEvent = newValue } }
    }
    public var onStateChange: (@Sendable (ASRConnectionState, String) -> Void)? {
        get { stateLock.withLock { _onStateChange } }
        set { stateLock.withLock { _onStateChange = newValue } }
    }
    public var onReconnectReplay: (@Sendable (_ isReconnect: Bool) -> Data?)? {
        get { stateLock.withLock { _onReconnectReplay } }
        set { stateLock.withLock { _onReconnectReplay = newValue } }
    }

    public static func authHeaderValue(for rawCredential: String) -> String {
        let trimmed = rawCredential.trimmingCharacters(in: .whitespacesAndNewlines)
        let isJwt = trimmed.split(separator: ".").count == 3 && trimmed.count > 80
        return "\(isJwt ? "Bearer" : "Token") \(trimmed)"
    }

    public static func buildURL(config: DeepgramConfig) -> URL {
        var comps = URLComponents(string: "wss://api.deepgram.com/v1/listen")!
        var items: [URLQueryItem] = [
            URLQueryItem(name: "model", value: config.model.isEmpty ? "nova-3" : config.model),
            URLQueryItem(name: "encoding", value: "linear16"),
            URLQueryItem(name: "sample_rate", value: "16000"),
            URLQueryItem(name: "channels", value: "1"),
            URLQueryItem(name: "language", value: "en"),
            URLQueryItem(name: "smart_format", value: "true"),
            URLQueryItem(name: "punctuate", value: "true"),
            URLQueryItem(name: "interim_results", value: "true"),
            URLQueryItem(name: "endpointing", value: String(config.endpointingMs > 0 ? config.endpointingMs : 500)),
            URLQueryItem(name: "utterance_end_ms", value: String(config.utteranceEndMs > 0 ? config.utteranceEndMs : 1200)),
        ]
        items.append(contentsOf: config.keytermItems)
        comps.queryItems = items
        return comps.url!
    }

    public static func parseMessage(_ rawJson: String) -> DeepgramEvent {
        guard let data = rawJson.data(using: .utf8),
              let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any]
        else {
            return .error(message: "解析 Deepgram 响应失败", code: nil)
        }
        let type = root["type"] as? String ?? ""
        if type == "Results" {
            let channel = root["channel"] as? [String: Any]
            let alts = channel?["alternatives"] as? [[String: Any]]
            let alt = alts?.first
            return .results(
                transcript: alt?["transcript"] as? String ?? "",
                confidence: alt?["confidence"] as? Double ?? 0,
                isFinal: root["is_final"] as? Bool ?? false,
                speechFinal: root["speech_final"] as? Bool ?? false,
                startSec: (root["start"] as? NSNumber)?.doubleValue ?? 0,
                durationSec: (root["duration"] as? NSNumber)?.doubleValue ?? 0
            )
        }
        if type == "UtteranceEnd" {
            let lastEnd = (root["last_word_end"] as? NSNumber)?.doubleValue ?? 0
            return .utteranceEnd(lastWordEndSec: lastEnd)
        }
        if type == "Metadata" {
            return .metadata(requestId: root["request_id"] as? String)
        }
        if type == "Error" || root["err_msg"] != nil || root["error"] != nil {
            let msg = (root["description"] as? String)
                ?? (root["message"] as? String)
                ?? (root["err_msg"] as? String)
                ?? (root["error"] as? String)
                ?? "Deepgram 未知错误"
            return .error(message: msg, code: root["err_code"] as? String)
        }
        return .unknown
    }

    public static func testConnection(apiKey: String, model: String = "nova-3") async throws -> String {
        let trimmed = apiKey.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else {
            throw NSError(domain: "Deepgram", code: -1, userInfo: [NSLocalizedDescriptionKey: "请先填写 Deepgram API Key"])
        }
        let modelName = model.isEmpty ? "nova-3" : model
        var comps = URLComponents(string: "wss://api.deepgram.com/v1/listen")!
        comps.queryItems = [
            URLQueryItem(name: "model", value: modelName),
            URLQueryItem(name: "encoding", value: "linear16"),
            URLQueryItem(name: "sample_rate", value: "16000"),
        ]
        var req = URLRequest(url: comps.url!)
        req.timeoutInterval = 10
        req.setValue(authHeaderValue(for: trimmed), forHTTPHeaderField: "Authorization")

        return try await withCheckedThrowingContinuation { continuation in
            let delegate = ConnectionTestDelegate { result in
                continuation.resume(with: result)
            }
            let session = URLSession(configuration: .ephemeral, delegate: delegate, delegateQueue: nil)
            let task = session.webSocketTask(with: req)
            delegate.attach(session: session, task: task, modelName: modelName)
            task.resume()
        }
    }

    public func connect(config: DeepgramConfig) {
        queue.async { [weak self] in
            guard let self else { return }
            self.config = config
            self.shouldStayConnected = true
            self.hasConnectedOnce = false
            self.consecutiveInitialFailures = 0
            self.reconnectAttempt = 0
            self.reconnectWorkItem?.cancel()
            self.reconnectWorkItem = nil
            self.openSocketLocked(isReconnect: false)
            self.startKeepAliveLocked()
        }
    }

    @discardableResult
    public func sendAudio(_ pcmData: Data) -> Bool {
        guard !pcmData.isEmpty else { return false }
        let task = stateLock.withLock { fastOpenTask }
        guard let task else { return false }
        task.send(.data(pcmData)) { [weak self] err in
            guard let self, let err else { return }
            self.queue.async {
                self.handleSocketFailureLocked(task: task, error: err)
            }
        }
        queue.async { [weak self] in
            self?.lastAudioSentAt = Date()
        }
        return true
    }

    public func finalizeAndDisconnect(drainWaitMs: UInt64 = 420) async {
        let taskToDrain: URLSessionWebSocketTask? = queue.sync {
            shouldStayConnected = false
            keepAliveTimer?.cancel()
            keepAliveTimer = nil
            reconnectWorkItem?.cancel()
            reconnectWorkItem = nil
            if isSocketOpen, let task = socketTask {
                task.send(.string("{\"type\":\"Finalize\"}")) { _ in }
                return task
            }
            return nil
        }

        if taskToDrain != nil && drainWaitMs > 0 {
            try? await Task.sleep(nanoseconds: drainWaitMs * 1_000_000)
        }

        queue.sync {
            let task = socketTask
            socketTask = nil
            isSocketOpen = false
            stateLock.withLock { fastOpenTask = nil }
            if let task {
                task.send(.string("{\"type\":\"CloseStream\"}")) { _ in }
                task.cancel(with: .normalClosure, reason: "Session ended".data(using: .utf8))
            }
            urlSession?.invalidateAndCancel()
            urlSession = nil
        }
        onStateChange?(.idle, "未连接")
        stateLock.withLock {
            _onEvent = nil
            _onStateChange = nil
            _onReconnectReplay = nil
        }
    }

    public func disconnect() {
        queue.async { [weak self] in
            guard let self else { return }
            self.shouldStayConnected = false
            self.keepAliveTimer?.cancel()
            self.keepAliveTimer = nil
            self.reconnectWorkItem?.cancel()
            self.reconnectWorkItem = nil
            let task = self.socketTask
            self.socketTask = nil
            self.isSocketOpen = false
            self.stateLock.withLock { self.fastOpenTask = nil }
            if let task {
                task.send(.string("{\"type\":\"Finalize\"}")) { _ in }
                task.send(.string("{\"type\":\"CloseStream\"}")) { _ in }
                task.cancel(with: .normalClosure, reason: "Session ended".data(using: .utf8))
            }
            self.urlSession?.invalidateAndCancel()
            self.urlSession = nil
            self.onStateChange?(.idle, "未连接")
            self.stateLock.withLock {
                self._onEvent = nil
                self._onStateChange = nil
                self._onReconnectReplay = nil
            }
        }
    }

    private func openSocketLocked(isReconnect: Bool) {
        if let old = socketTask {
            socketTask = nil
            isSocketOpen = false
            stateLock.withLock { fastOpenTask = nil }
            old.cancel(with: .goingAway, reason: nil)
        }
        urlSession?.invalidateAndCancel()
        urlSession = nil

        guard let config else { return }
        onStateChange?(isReconnect ? .reconnecting : .connecting, isReconnect ? "断线重连中…" : "连接中…")

        let url = Self.buildURL(config: config)
        var req = URLRequest(url: url)
        req.timeoutInterval = 15
        req.setValue(Self.authHeaderValue(for: config.apiKey), forHTTPHeaderField: "Authorization")

        let opQueue = OperationQueue()
        opQueue.underlyingQueue = queue
        let session = URLSession(configuration: .default, delegate: self, delegateQueue: opQueue)
        let task = session.webSocketTask(with: req)
        self.urlSession = session
        self.socketTask = task
        task.resume()
        receiveNextLocked(task: task)
    }

    private func receiveNextLocked(task: URLSessionWebSocketTask) {
        task.receive { [weak self] result in
            guard let self else { return }
            self.queue.async {
                guard task === self.socketTask else { return }
                switch result {
                case .success(let message):
                    if case .string(let text) = message {
                        let event = Self.parseMessage(text)
                        if case .error(let msg, _) = event {
                            self.onStateChange?(.error, msg)
                        }
                        self.onEvent?(event)
                    }
                    self.receiveNextLocked(task: task)
                case .failure(let error):
                    self.handleSocketFailureLocked(task: task, error: error)
                }
            }
        }
    }

    public func urlSession(_ session: URLSession, webSocketTask: URLSessionWebSocketTask, didOpenWithProtocol protocol: String?) {
        guard webSocketTask === socketTask else { return }
        let reconnecting = hasConnectedOnce
        hasConnectedOnce = true
        consecutiveInitialFailures = 0
        reconnectAttempt = 0
        isSocketOpen = true
        stateLock.withLock { fastOpenTask = webSocketTask }
        lastAudioSentAt = Date()
        onStateChange?(.connected, "Deepgram 在线")

        if let replay = onReconnectReplay?(reconnecting), !replay.isEmpty {
            sendChunkedLocked(task: webSocketTask, data: replay)
        }
    }

    public func urlSession(_ session: URLSession, webSocketTask: URLSessionWebSocketTask, didCloseWith closeCode: URLSessionWebSocketTask.CloseCode, reason: Data?) {
        guard webSocketTask === socketTask else { return }
        socketTask = nil
        isSocketOpen = false
        stateLock.withLock { fastOpenTask = nil }
        if shouldStayConnected {
            if closeCode == .policyViolation {
                shouldStayConnected = false
                keepAliveTimer?.cancel()
                keepAliveTimer = nil
                onStateChange?(.error, "Deepgram API Key 无效或无权限")
                return
            }
            handleDisconnectLocked(reason: "连接断开 (\(closeCode.rawValue))")
        } else {
            onStateChange?(.idle, "未连接")
        }
    }

    public func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        guard let wsTask = task as? URLSessionWebSocketTask, wsTask === socketTask else { return }
        if let http = task.response as? HTTPURLResponse, (http.statusCode == 401 || http.statusCode == 403) {
            socketTask = nil
            isSocketOpen = false
            stateLock.withLock { fastOpenTask = nil }
            shouldStayConnected = false
            keepAliveTimer?.cancel()
            keepAliveTimer = nil
            onStateChange?(.error, "Deepgram API Key 无效或无权限 (HTTP \(http.statusCode))")
            return
        }
        if let error {
            handleSocketFailureLocked(task: wsTask, error: error)
        }
    }

    private func handleSocketFailureLocked(task: URLSessionWebSocketTask, error: Error) {
        guard task === socketTask else { return }
        socketTask = nil
        isSocketOpen = false
        stateLock.withLock { fastOpenTask = nil }
        guard shouldStayConnected else { return }
        if let http = task.response as? HTTPURLResponse, (http.statusCode == 401 || http.statusCode == 403) {
            shouldStayConnected = false
            keepAliveTimer?.cancel()
            keepAliveTimer = nil
            onStateChange?(.error, "Deepgram API Key 无效或无权限 (HTTP \(http.statusCode))")
            return
        }
        handleDisconnectLocked(reason: "连接异常：\(error.localizedDescription)")
    }

    private func handleDisconnectLocked(reason: String) {
        guard shouldStayConnected else { return }
        if !hasConnectedOnce {
            consecutiveInitialFailures += 1
            if consecutiveInitialFailures >= 3 {
                shouldStayConnected = false
                onStateChange?(.error, "连续 3 次连接握手失败，请检查 Deepgram API Key 或网络")
                return
            }
        }
        scheduleReconnectLocked(reason: reason)
    }

    private func scheduleReconnectLocked(reason: String) {
        guard shouldStayConnected else { return }
        reconnectWorkItem?.cancel()
        let delaySec = min(15.0, pow(2.0, Double(min(reconnectAttempt, 4))))
        reconnectAttempt += 1
        onStateChange?(.reconnecting, "\(reason)，\(Int(delaySec))s 后重连")
        let item = DispatchWorkItem { [weak self] in
            guard let self, self.shouldStayConnected else { return }
            self.openSocketLocked(isReconnect: true)
        }
        reconnectWorkItem = item
        queue.asyncAfter(deadline: .now() + delaySec, execute: item)
    }

    private func startKeepAliveLocked() {
        keepAliveTimer?.cancel()
        let timer = DispatchSource.makeTimerSource(queue: queue)
        timer.schedule(deadline: .now() + 3, repeating: 3)
        timer.setEventHandler { [weak self] in
            guard let self, self.shouldStayConnected, self.isSocketOpen, let task = self.socketTask else { return }
            if Date().timeIntervalSince(self.lastAudioSentAt) >= 4.5 {
                task.send(.string("{\"type\":\"KeepAlive\"}")) { _ in }
                self.lastAudioSentAt = Date()
            }
        }
        timer.resume()
        keepAliveTimer = timer
    }

    private func sendChunkedLocked(task: URLSessionWebSocketTask, data: Data) {
        let chunkSize = 6400
        var offset = 0
        while offset < data.count {
            let end = min(offset + chunkSize, data.count)
            let chunk = data.subdata(in: offset..<end)
            task.send(.data(chunk)) { _ in }
            offset = end
        }
        lastAudioSentAt = Date()
    }
}

private final class ConnectionTestDelegate: NSObject, URLSessionWebSocketDelegate, @unchecked Sendable {
    private let lock = NSLock()
    private var settled = false
    private let completion: (Result<String, Error>) -> Void
    private var session: URLSession?
    private var task: URLSessionWebSocketTask?
    private var modelName = "nova-3"
    private var timeoutWork: DispatchWorkItem?

    init(completion: @escaping (Result<String, Error>) -> Void) {
        self.completion = completion
    }

    func attach(session: URLSession, task: URLSessionWebSocketTask, modelName: String) {
        self.session = session
        self.task = task
        self.modelName = modelName
        let item = DispatchWorkItem { [weak self] in
            self?.finish(.failure(NSError(domain: "Deepgram", code: -2, userInfo: [NSLocalizedDescriptionKey: "连接超时（请检查网络是否可访问 api.deepgram.com）"])))
        }
        timeoutWork = item
        DispatchQueue.global().asyncAfter(deadline: .now() + 10, execute: item)
    }

    private func finish(_ result: Result<String, Error>) {
        let shouldFire = lock.withLock { () -> Bool in
            guard !settled else { return false }
            settled = true
            return true
        }
        guard shouldFire else { return }
        timeoutWork?.cancel()
        task?.cancel(with: .normalClosure, reason: nil)
        session?.invalidateAndCancel()
        completion(result)
    }

    func urlSession(_ session: URLSession, webSocketTask: URLSessionWebSocketTask, didOpenWithProtocol protocol: String?) {
        webSocketTask.send(.string("{\"type\":\"CloseStream\"}")) { _ in }
        finish(.success("连接成功 · 模型 \(modelName) 握手正常"))
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        if let http = task.response as? HTTPURLResponse, (http.statusCode == 401 || http.statusCode == 403) {
            finish(.failure(NSError(domain: "Deepgram", code: http.statusCode, userInfo: [NSLocalizedDescriptionKey: "连接被拒绝 (HTTP \(http.statusCode))：请确认 API Key 有效"])))
            return
        }
        let msg = error?.localizedDescription ?? "握手失败：请检查 API Key 是否有效、或当前网络能否直连 Deepgram"
        finish(.failure(NSError(domain: "Deepgram", code: -3, userInfo: [NSLocalizedDescriptionKey: msg])))
    }
}
