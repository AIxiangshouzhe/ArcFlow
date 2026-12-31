import SwiftUI
import UIKit

/// Exact WebUI design tokens adapted for native iOS 26 Liquid Glass (Obsidian Dark #131314 & Crisp Light #FFFFFF).
public struct ArcPalette: Sendable {
    public let bg: Color
    public let sidebarBg: Color
    public let surface: Color
    public let surfaceElevated: Color
    public let surfaceSubtle: Color
    public let surfaceHover: Color
    public let border: Color
    public let borderStrong: Color
    public let text: Color
    public let textSecondary: Color
    public let textMuted: Color
    public let ctaBg: Color
    public let ctaText: Color
    public let accent: Color
    public let accentSoft: Color
    public let live: Color
    public let liveSoft: Color
    public let warn: Color
    public let warnSoft: Color
    public let danger: Color
    public let dangerSoft: Color

    public static let dark = ArcPalette(
        bg: Color(hex: 0x131314),
        sidebarBg: Color(hex: 0x18181A),
        surface: Color(hex: 0x1E1F22),
        surfaceElevated: Color(hex: 0x26272B),
        surfaceSubtle: Color.white.opacity(0.045),
        surfaceHover: Color.white.opacity(0.07),
        border: Color.white.opacity(0.09),
        borderStrong: Color.white.opacity(0.15),
        text: Color(hex: 0xECECEC),
        textSecondary: Color(hex: 0xA1A1AA),
        textMuted: Color(hex: 0x71717A),
        ctaBg: Color(hex: 0xF4F4F5),
        ctaText: Color(hex: 0x0F0F11),
        accent: Color(hex: 0x60A5FA),
        accentSoft: Color(hex: 0x60A5FA).opacity(0.14),
        live: Color(hex: 0x22C55E),
        liveSoft: Color(hex: 0x22C55E).opacity(0.15),
        warn: Color(hex: 0xEAB308),
        warnSoft: Color(hex: 0xEAB308).opacity(0.15),
        danger: Color(hex: 0xF87171),
        dangerSoft: Color(hex: 0xF87171).opacity(0.14)
    )

    public static let light = ArcPalette(
        bg: Color(hex: 0xFFFFFF),
        sidebarBg: Color(hex: 0xF8F8FA),
        surface: Color(hex: 0xF4F4F6),
        surfaceElevated: Color(hex: 0xFFFFFF),
        surfaceSubtle: Color.black.opacity(0.035),
        surfaceHover: Color.black.opacity(0.055),
        border: Color.black.opacity(0.08),
        borderStrong: Color.black.opacity(0.14),
        text: Color(hex: 0x171717),
        textSecondary: Color(hex: 0x52525B),
        textMuted: Color(hex: 0x8E8E93),
        ctaBg: Color(hex: 0x171717),
        ctaText: Color(hex: 0xFFFFFF),
        accent: Color(hex: 0x2563EB),
        accentSoft: Color(hex: 0x2563EB).opacity(0.10),
        live: Color(hex: 0x16A34A),
        liveSoft: Color(hex: 0x16A34A).opacity(0.12),
        warn: Color(hex: 0xCA8A04),
        warnSoft: Color(hex: 0xCA8A04).opacity(0.12),
        danger: Color(hex: 0xDC2626),
        dangerSoft: Color(hex: 0xDC2626).opacity(0.10)
    )

    public static func current(isDark: Bool) -> ArcPalette {
        isDark ? .dark : .light
    }
}

public extension Color {
    init(hex: UInt32, alpha: Double = 1.0) {
        self.init(
            .sRGB,
            red: Double((hex >> 16) & 0xFF) / 255.0,
            green: Double((hex >> 8) & 0xFF) / 255.0,
            blue: Double(hex & 0xFF) / 255.0,
            opacity: alpha
        )
    }
}

/// Exact dual-arc vector brand mark matching docs/icon.svg
public struct ArcBrandMark: View {
    public var size: CGFloat = 24
    public var lineWidthRatio: CGFloat = 2.4 / 32.0
    public var color: Color = .primary

    public init(size: CGFloat = 24, lineWidthRatio: CGFloat = 2.4 / 32.0, color: Color = .primary) {
        self.size = size
        self.lineWidthRatio = lineWidthRatio
        self.color = color
    }

    public var body: some View {
        ZStack {
            ArcCurve(x0: 12.2, c1x: 16.2, c2x: 24.4, x1: 28.4)
                .stroke(
                    color.opacity(0.36),
                    style: StrokeStyle(lineWidth: size * lineWidthRatio, lineCap: .round)
                )
            ArcCurve(x0: 3.6, c1x: 7.6, c2x: 15.8, x1: 19.8)
                .stroke(
                    color,
                    style: StrokeStyle(lineWidth: size * lineWidthRatio, lineCap: .round)
                )
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }

    private struct ArcCurve: Shape {
        let x0: CGFloat
        let c1x: CGFloat
        let c2x: CGFloat
        let x1: CGFloat

        func path(in rect: CGRect) -> Path {
            let sx = rect.width / 32.0
            let sy = rect.height / 32.0
            var p = Path()
            p.move(to: CGPoint(x: x0 * sx, y: 23.2 * sy))
            p.addCurve(
                to: CGPoint(x: x1 * sx, y: 23.2 * sy),
                control1: CGPoint(x: c1x * sx, y: 5.2 * sy),
                control2: CGPoint(x: c2x * sx, y: 5.2 * sy)
            )
            return p
        }
    }
}

@MainActor
public enum ArcHaptics {
    public static func light() {
        UIImpactFeedbackGenerator(style: .light).impactOccurred()
    }

    public static func medium() {
        UIImpactFeedbackGenerator(style: .medium).impactOccurred()
    }

    public static func success() {
        UINotificationFeedbackGenerator().notificationOccurred(.success)
    }
}
