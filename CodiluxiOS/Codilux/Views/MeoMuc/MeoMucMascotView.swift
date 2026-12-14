import SwiftUI
import UIKit

/// Mèo Mực — linh vật pixel art 26×19 của Codilux.
struct MeoMucMascotView: View {
    var size: CGFloat = 120
    var walking: Bool = false

    @State private var blink = false
    @State private var step = 0

    private static let gridWidth = 26

    private static func row(_ parts: [(String, Int)]) -> String {
        var value = parts.map { String(repeating: $0.0, count: $0.1) }.joined()
        if value.count < gridWidth {
            value += String(repeating: ".", count: gridWidth - value.count)
        }
        return String(value.prefix(gridWidth))
    }

    private static func rows(step: Int, blink: Bool) -> [String] {
        let body = row([(".", 3), ("O", 20), (".", 3)])
        let eyes = row([(".", 3), ("O", 5), ("P", 2), ("W", 1), ("O", 5), ("P", 3), ("O", 4), (".", 3)])
        let blinkEyes = row([(".", 3), ("O", 5), ("P", 3), ("O", 5), ("P", 3), ("O", 4), (".", 3)])

        var result: [String] = []
        result.append(row([(".", 6), ("O", 3), (".", 8), ("O", 3), (".", 6)]))
        result.append(row([(".", 5), ("O", 2), ("K", 1), ("O", 2), (".", 6), ("O", 2), ("K", 1), ("O", 2), (".", 5)]))
        result.append(row([(".", 3), ("H", 4), ("O", 16), (".", 3)]))
        result.append(body)

        if blink {
            result.append(body)
            result.append(blinkEyes)
            result.append(body)
        } else {
            result.append(eyes)
            result.append(eyes)
            result.append(eyes)
        }

        result.append(body)
        result.append(row([(".", 3), ("O", 5), ("K", 2), ("O", 6), ("K", 2), ("O", 5), (".", 3)]))
        result.append(row([(".", 3), ("O", 8), ("P", 1), ("O", 2), ("P", 1), ("O", 8), (".", 3)]))
        result.append(row([(".", 3), ("O", 5), ("B", 10), ("O", 5), (".", 3)]))
        result.append(body)
        result.append(row([(".", 3), ("O", 19), ("I", 4)]))
        result.append(row([(".", 3), ("O", 18), ("I", 3), ("D", 2)]))
        result.append(row([(".", 3), ("O", 19), ("I", 2), ("D", 2)]))
        result.append(row([(".", 3), ("O", 20), ("I", 2), ("D", 1)]))
        result.append(row([(".", 3), ("S", 20), (".", 3)]))

        if step == 0 {
            let legs = row([(".", 6), ("O", 2), (".", 2), ("O", 2), (".", 2), ("O", 2), (".", 2), ("O", 2), (".", 6)])
            result.append(legs)
            result.append(legs)
        } else {
            result.append(row([(".", 7), ("O", 2), (".", 2), ("O", 2), (".", 2), ("O", 2), (".", 2), ("O", 2), (".", 5)]))
            result.append(row([(".", 10), ("O", 2), (".", 2), ("O", 2), (".", 10)]))
        }

        return result
    }

    private static func color(for character: Character) -> Color {
        switch character {
        case "O": return Color(hex: 0x6C5CE7)
        case "H": return Color(hex: 0xA79BFF)
        case "S": return Color(hex: 0x4B3FB3)
        case "B": return Color(hex: 0xF3F0E8)
        case "K": return Color(hex: 0xFF8FA3)
        case "P": return Color(hex: 0x1B1630)
        case "W": return Color(hex: 0xF7F5FF)
        case "I": return Color(hex: 0x2B2145)
        case "D": return Color(hex: 0x4FD8C8)
        default: return .clear
        }
    }

    var body: some View {
        TimelineView(.animation(minimumInterval: 1.0 / 30.0)) { timeline in
            Canvas { context, canvasSize in
                let cell = canvasSize.width / CGFloat(Self.gridWidth)
                let time = timeline.date.timeIntervalSinceReferenceDate
                let bob = sin(time * 2.4) * cell * (walking ? 0.45 : 0.30)

                for (rowIndex, value) in Self.rows(step: step, blink: blink).enumerated() {
                    for (columnIndex, character) in value.enumerated() where character != "." {
                        let rect = CGRect(
                            x: CGFloat(columnIndex) * cell,
                            y: CGFloat(rowIndex) * cell + bob,
                            width: cell + 0.5,
                            height: cell + 0.5
                        )
                        context.fill(Path(rect), with: .color(Self.color(for: character)))
                    }
                }
            }
        }
        .frame(width: size, height: size * 19.0 / 26.0)
        .onReceive(Timer.publish(every: 3.1, on: .main, in: .common).autoconnect()) { _ in
            blink = true
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.14) {
                blink = false
            }
        }
        .onReceive(Timer.publish(every: walking ? 0.18 : 0.55, on: .main, in: .common).autoconnect()) { _ in
            step = step == 0 ? 1 : 0
        }
    }
}

struct MeoMucFloatingButton: View {
    let palette: PaperPalette
    let action: () -> Void
    @State private var breathing = false

    var body: some View {
        Button {
            UIImpactFeedbackGenerator(style: .soft).impactOccurred()
            action()
        } label: {
            ZStack {
                MeoMucMascotView(size: 38)
            }
            .frame(width: 58, height: 58)
            .glassSurface(radius: 29, dark: palette.isDark)
            .overlay(alignment: .topTrailing) {
                Circle()
                    .fill(Color(hex: 0x4FD8C8))
                    .frame(width: 10, height: 10)
                    .overlay(Circle().strokeBorder(palette.background, lineWidth: 2))
                    .offset(x: -7, y: 7)
            }
            .scaleEffect(breathing ? 1.025 : 0.985)
            .animation(.easeInOut(duration: 2.2).repeatForever(autoreverses: true), value: breathing)
        }
        .buttonStyle(PressableButtonStyle())
        .onAppear { breathing = true }
        .accessibilityLabel("Mở Mèo Mực")
    }
}

struct MeoMucSplash: View {
    let palette: PaperPalette
    @State private var appeared = false

    var body: some View {
        ZStack {
            palette.background.ignoresSafeArea()

            VStack(spacing: 18) {
                MeoMucMascotView(size: 150)
                    .shadow(color: Color(hex: 0x6C5CE7).opacity(0.28), radius: 30, x: 0, y: 14)

                VStack(spacing: 6) {
                    Text("Codilux")
                        .font(EditorialFont.serif(30, weight: .medium))
                        .foregroundColor(palette.ink)

                    Text("Mèo Mực đang mở sách…")
                        .font(.system(size: 13))
                        .foregroundColor(palette.inkMuted)
                }
            }
            .scaleEffect(appeared ? 1 : 0.72)
            .opacity(appeared ? 1 : 0)
            .animation(.spring(response: 0.55, dampingFraction: 0.68), value: appeared)
        }
        .onAppear { appeared = true }
    }
}
