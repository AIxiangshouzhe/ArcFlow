import SwiftUI

/// Real-time 7-bar micro audio equalizer matching WebUI eq-waveform
public struct EqualizerView: View {
    public let rms: Float
    public let isPaused: Bool
    public let palette: ArcPalette

    private let barCount = 7

    public init(rms: Float, isPaused: Bool, palette: ArcPalette) {
        self.rms = rms
        self.isPaused = isPaused
        self.palette = palette
    }

    public var body: some View {
        TimelineView(.animation(minimumInterval: 1.0 / 24.0, paused: isPaused)) { ctx in
            let t = ctx.date.timeIntervalSinceReferenceDate * 5.5
            let level = isPaused ? 0.0 : Double(min(1.0, max(0.0, rms)))
            let mid = Double(barCount - 1) / 2.0

            HStack(alignment: .center, spacing: 2.5) {
                ForEach(0..<barCount, id: \.self) { i in
                    let bell = 1.0 - abs(Double(i) - mid) / (mid + 1.4)
                    let wave = 0.55 + 0.45 * sin(t + Double(i) * 0.78)
                    let h: CGFloat = level < 0.01 ? 4 : CGFloat(4.0 + level * bell * wave * 14.0)
                    Capsule()
                        .fill(level > 0.04 ? palette.live : palette.textMuted.opacity(0.45))
                        .frame(width: 2.5, height: h)
                        .animation(.linear(duration: 0.08), value: h)
                }
            }
            .frame(height: 18)
        }
        .accessibilityHidden(true)
    }
}

/// Pulsing live status indicator dot
public struct StatusDotView: View {
    public let state: ASRConnectionState
    public let isPaused: Bool
    public let palette: ArcPalette
    public var pulsing: Bool = false

    @State private var pulse = false

    public var body: some View {
        let color: Color = {
            if isPaused { return palette.warn }
            switch state {
            case .connected: return palette.live
            case .connecting, .reconnecting: return palette.warn
            case .error: return palette.danger
            case .idle: return palette.textMuted
            }
        }()

        ZStack {
            if (state == .connected && !isPaused) || pulsing {
                Circle()
                    .fill(color.opacity(0.24))
                    .frame(width: 13, height: 13)
                    .scaleEffect(pulse ? 1.15 : 0.85)
                    .opacity(pulse ? 0.45 : 0.9)
                    .onAppear {
                        withAnimation(.easeInOut(duration: 1.5).repeatForever(autoreverses: true)) {
                            pulse = true
                        }
                    }
            }
            Circle()
                .fill(color)
                .frame(width: 7, height: 7)
        }
        .frame(width: 13, height: 13)
    }
}
