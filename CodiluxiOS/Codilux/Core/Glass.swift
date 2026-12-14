import SwiftUI
import UIKit

/// Nền giấy + quầng sáng màu mực/mint để chất liệu kính có thứ để khúc xạ.
struct AuroraBackground: View {
    let palette: PaperPalette

    var body: some View {
        ZStack {
            palette.background

            GeometryReader { geo in
                let w = geo.size.width
                let h = geo.size.height
                ZStack {
                    Circle()
                        .fill(Color(hex: 0x6C5CE7).opacity(palette.isDark ? 0.30 : 0.16))
                        .frame(width: w * 1.05, height: w * 1.05)
                        .blur(radius: 95)
                        .offset(x: -w * 0.38, y: -h * 0.28)

                    Circle()
                        .fill(Color(hex: 0x4FD8C8).opacity(palette.isDark ? 0.18 : 0.12))
                        .frame(width: w * 0.9, height: w * 0.9)
                        .blur(radius: 100)
                        .offset(x: w * 0.42, y: h * 0.10)

                    Ellipse()
                        .fill(Color(hex: 0xFF8FA3).opacity(palette.isDark ? 0.10 : 0.07))
                        .frame(width: w * 0.8, height: h * 0.28)
                        .blur(radius: 90)
                        .offset(x: -w * 0.2, y: h * 0.46)
                }
            }
            .ignoresSafeArea()
        }
        .ignoresSafeArea()
    }
}

struct GlassSurface: ViewModifier {
    let radius: CGFloat
    let dark: Bool
    var tint: Color? = nil
    var elevated: Bool = true

    func body(content: Content) -> some View {
        content
            .background {
                ZStack {
                    RoundedRectangle(cornerRadius: radius, style: .continuous)
                        .fill(.ultraThinMaterial)

                    RoundedRectangle(cornerRadius: radius, style: .continuous)
                        .fill(tint ?? Color.clear)

                    RoundedRectangle(cornerRadius: radius, style: .continuous)
                        .fill(
                            LinearGradient(
                                colors: [
                                    Color.white.opacity(dark ? 0.07 : 0.56),
                                    Color.white.opacity(dark ? 0.015 : 0.10),
                                    Color.clear
                                ],
                                startPoint: .topLeading,
                                endPoint: .bottomTrailing
                            )
                        )

                    RoundedRectangle(cornerRadius: radius, style: .continuous)
                        .fill(
                            LinearGradient(
                                colors: [
                                    Color.clear,
                                    Color.black.opacity(dark ? 0.16 : 0.035)
                                ],
                                startPoint: .top,
                                endPoint: .bottom
                            )
                        )
                }
            }
            .clipShape(RoundedRectangle(cornerRadius: radius, style: .continuous))
            .overlay {
                RoundedRectangle(cornerRadius: radius, style: .continuous)
                    .strokeBorder(
                        LinearGradient(
                            colors: dark
                                ? [Color.white.opacity(0.34), Color.white.opacity(0.06), Color.white.opacity(0.20)]
                                : [Color.white.opacity(0.95), Color.black.opacity(0.05), Color.white.opacity(0.82)],
                            startPoint: .topLeading,
                            endPoint: .bottomTrailing
                        ),
                        lineWidth: 0.75
                    )
            }
            .shadow(
                color: dark ? Color.black.opacity(0.38) : paletteShadow,
                radius: elevated ? 18 : 0,
                x: 0,
                y: elevated ? 10 : 0
            )
    }

    private var paletteShadow: Color {
        Color(hex: 0x181612).opacity(0.08)
    }
}

extension View {
    func glassSurface(
        radius: CGFloat = 24,
        dark: Bool,
        tint: Color? = nil,
        elevated: Bool = true
    ) -> some View {
        modifier(GlassSurface(radius: radius, dark: dark, tint: tint, elevated: elevated))
    }
}

struct GlassIconButton: View {
    let systemName: String
    let palette: PaperPalette
    var size: CGFloat = 44
    var tint: Color? = nil
    var action: () -> Void

    var body: some View {
        Button {
            UIImpactFeedbackGenerator(style: .soft).impactOccurred()
            action()
        } label: {
            Image(systemName: systemName)
                .font(.system(size: size * 0.38, weight: .semibold))
                .foregroundColor(tint ?? palette.ink)
                .frame(width: size, height: size)
                .glassSurface(radius: size / 2, dark: palette.isDark)
                .contentShape(Circle())
        }
        .buttonStyle(PressableButtonStyle())
    }
}

struct InkButton: View {
    let title: String
    let palette: PaperPalette
    var systemImage: String? = nil
    var fullWidth: Bool = false
    var action: () -> Void

    var body: some View {
        Button {
            UIImpactFeedbackGenerator(style: .soft).impactOccurred()
            action()
        } label: {
            HStack(spacing: 8) {
                if let systemImage {
                    Image(systemName: systemImage)
                        .font(.system(size: 14, weight: .semibold))
                }
                Text(title)
                    .font(.system(size: 15, weight: .semibold))
            }
            .foregroundColor(palette.onAccent)
            .padding(.horizontal, 20)
            .frame(height: 46)
            .frame(maxWidth: fullWidth ? .infinity : nil)
            .background(Capsule().fill(palette.accent))
            .overlay {
                Capsule().strokeBorder(Color.white.opacity(palette.isDark ? 0.18 : 0.10), lineWidth: 0.75)
            }
            .shadow(color: Color.black.opacity(0.16), radius: 12, x: 0, y: 6)
        }
        .buttonStyle(PressableButtonStyle())
    }
}

struct GlassSearchField: View {
    @Binding var text: String
    let placeholder: String
    let palette: PaperPalette
    var onSubmit: (() -> Void)? = nil

    var body: some View {
        HStack(spacing: 10) {
            Image(systemName: "magnifyingglass")
                .font(.system(size: 15, weight: .semibold))
                .foregroundColor(palette.inkMuted)

            ZStack(alignment: .leading) {
                if text.isEmpty {
                    Text(placeholder)
                        .font(.system(size: 15))
                        .foregroundColor(palette.inkMuted)
                }
                TextField("", text: $text)
                    .font(.system(size: 15))
                    .foregroundColor(palette.ink)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .submitLabel(.search)
                    .onSubmit { onSubmit?() }
            }

            if !text.isEmpty {
                Button {
                    text = ""
                } label: {
                    Image(systemName: "xmark.circle.fill")
                        .font(.system(size: 15))
                        .foregroundColor(palette.inkMuted)
                }
                .buttonStyle(.plain)
            }
        }
        .padding(.horizontal, 16)
        .frame(height: 48)
        .glassSurface(radius: 24, dark: palette.isDark, tint: palette.surface.opacity(palette.isDark ? 0.18 : 0.30), elevated: false)
    }
}

struct SectionEyebrow: View {
    let text: String
    let palette: PaperPalette

    var body: some View {
        Text(text.uppercased())
            .font(.system(size: 10, weight: .semibold))
            .tracking(1.5)
            .foregroundColor(palette.inkMuted)
    }
}

struct PressableButtonStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed ? 0.94 : 1)
            .animation(.spring(response: 0.28, dampingFraction: 0.7), value: configuration.isPressed)
    }
}
