import SwiftUI
import UIKit

struct BookCoverView: View {
    let book: Book
    let coverURL: URL?
    let palette: PaperPalette
    var width: CGFloat

    private var height: CGFloat { width * 1.5 }

    private var stableSeed: Int {
        book.title.unicodeScalars.reduce(17) { ($0 &* 31 &+ Int($1.value)) & 0x7fffffff }
    }

    private var baseColor: Color {
        let hue = Double(stableSeed % 360) / 360.0
        return palette.isDark
            ? Color(hue: hue, saturation: 0.30, brightness: 0.36)
            : Color(hue: hue, saturation: 0.20, brightness: 0.88)
    }

    var body: some View {
        ZStack(alignment: .topLeading) {
            if let coverURL, let image = UIImage(contentsOfFile: coverURL.path) {
                Image(uiImage: image)
                    .resizable()
                    .aspectRatio(contentMode: .fill)
            } else {
                fallback
            }
        }
        .frame(width: width, height: height)
        .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
        .overlay {
            RoundedRectangle(cornerRadius: 8, style: .continuous)
                .strokeBorder(palette.ink.opacity(0.12), lineWidth: 0.75)
        }
        .shadow(color: palette.shadow.opacity(palette.isDark ? 0.38 : 0.16), radius: 10, x: 0, y: 6)
    }

    private var fallback: some View {
        ZStack(alignment: .topLeading) {
            LinearGradient(
                colors: [baseColor, baseColor.opacity(0.72)],
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            )

            LinearGradient(
                colors: [Color.white.opacity(0.24), Color.clear, Color.black.opacity(0.10)],
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            )

            Rectangle()
                .fill(Color.black.opacity(0.16))
                .frame(width: max(3, width * 0.035))
                .padding(.leading, 4)

            VStack(alignment: .leading, spacing: 6) {
                Text(book.title)
                    .font(.system(size: max(10, width * 0.125), weight: .medium, design: .serif))
                    .foregroundColor(.white.opacity(0.94))
                    .lineLimit(4)
                    .minimumScaleFactor(0.8)

                Spacer(minLength: 0)

                if let author = book.cleanAuthor {
                    Text(author)
                        .font(.system(size: max(7, width * 0.075), weight: .medium))
                        .foregroundColor(.white.opacity(0.62))
                        .lineLimit(1)
                }

                Rectangle()
                    .fill(Color.white.opacity(0.28))
                    .frame(width: width * 0.28, height: 0.75)
            }
            .padding(.leading, width * 0.12)
            .padding(.trailing, width * 0.09)
            .padding(.top, width * 0.13)
            .padding(.bottom, width * 0.10)
        }
    }
}

struct ThinProgress: View {
    let value: Double
    let palette: PaperPalette
    var height: CGFloat = 3

    var body: some View {
        GeometryReader { geo in
            ZStack(alignment: .leading) {
                Capsule().fill(palette.hairline)
                Capsule()
                    .fill(palette.brandAccent)
                    .frame(width: max(0, geo.size.width * CGFloat(max(0, min(1, value)))))
            }
        }
        .frame(height: height)
    }
}

struct GlassChip: View {
    let title: String
    let selected: Bool
    let palette: PaperPalette
    var action: () -> Void

    var body: some View {
        Button {
            UIImpactFeedbackGenerator(style: .soft).impactOccurred()
            action()
        } label: {
            Text(title)
                .font(.system(size: 12.5, weight: selected ? .semibold : .medium))
                .foregroundColor(selected ? palette.onAccent : palette.ink)
                .padding(.horizontal, 14)
                .frame(height: 34)
                .background {
                    if selected {
                        Capsule().fill(palette.accent)
                    } else {
                        Capsule().fill(palette.chip.opacity(palette.isDark ? 0.65 : 0.72))
                    }
                }
                .overlay {
                    Capsule().strokeBorder(
                        selected ? Color.clear : palette.hairline,
                        lineWidth: 0.75
                    )
                }
        }
        .buttonStyle(PressableButtonStyle())
    }
}

struct StatusBadge: View {
    let text: String
    let palette: PaperPalette
    var tint: Color? = nil

    var body: some View {
        Text(text.uppercased())
            .font(.system(size: 9, weight: .semibold))
            .tracking(0.8)
            .foregroundColor(tint ?? palette.inkMuted)
            .padding(.horizontal, 8)
            .frame(height: 20)
            .background(
                Capsule().fill((tint ?? palette.inkMuted).opacity(0.10))
            )
    }
}

struct StatCard: View {
    let value: String
    let label: String
    let palette: PaperPalette
    var systemImage: String

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Image(systemName: systemImage)
                .font(.system(size: 14, weight: .semibold))
                .foregroundColor(palette.inkMuted)

            Text(value)
                .font(.system(size: 22, weight: .medium, design: .serif))
                .foregroundColor(palette.ink)
                .lineLimit(1)
                .minimumScaleFactor(0.7)

            Text(label)
                .font(.system(size: 11, weight: .medium))
                .foregroundColor(palette.inkMuted)
                .lineLimit(1)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(14)
        .glassSurface(radius: 20, dark: palette.isDark, elevated: false)
    }
}

struct SectionHeader: View {
    let title: String
    let palette: PaperPalette
    var actionTitle: String? = nil
    var action: (() -> Void)? = nil

    var body: some View {
        HStack(alignment: .firstTextBaseline) {
            Text(title)
                .font(.system(size: 19, weight: .medium, design: .serif))
                .foregroundColor(palette.ink)

            Spacer()

            if let actionTitle, let action {
                Button(actionTitle, action: action)
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundColor(palette.inkMuted)
            }
        }
    }
}

struct EmptyStateView: View {
    let systemImage: String
    let title: String
    let message: String
    let palette: PaperPalette
    var actionTitle: String? = nil
    var action: (() -> Void)? = nil

    var body: some View {
        VStack(spacing: 14) {
            ZStack {
                Circle()
                    .fill(palette.chip.opacity(0.75))
                    .frame(width: 72, height: 72)
                Image(systemName: systemImage)
                    .font(.system(size: 26, weight: .light))
                    .foregroundColor(palette.inkMuted)
            }

            VStack(spacing: 6) {
                Text(title)
                    .font(.system(size: 18, weight: .medium, design: .serif))
                    .foregroundColor(palette.ink)

                Text(message)
                    .font(.system(size: 13))
                    .foregroundColor(palette.inkMuted)
                    .multilineTextAlignment(.center)
                    .lineSpacing(3)
            }

            if let actionTitle, let action {
                InkButton(title: actionTitle, palette: palette, systemImage: "plus", action: action)
                    .padding(.top, 4)
            }
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 36)
        .padding(.horizontal, 24)
    }
}

struct DividerLine: View {
    let palette: PaperPalette

    var body: some View {
        Rectangle()
            .fill(palette.hairline)
            .frame(height: 0.75)
    }
}

struct LoadingDots: View {
    let palette: PaperPalette
    @State private var phase: Int = 0

    var body: some View {
        HStack(spacing: 4) {
            ForEach(0..<3, id: \.self) { index in
                Circle()
                    .fill(palette.inkMuted)
                    .frame(width: 4, height: 4)
                    .opacity(phase == index ? 1 : 0.35)
            }
        }
        .onReceive(Timer.publish(every: 0.35, on: .main, in: .common).autoconnect()) { _ in
            phase = (phase + 1) % 3
        }
    }
}
