import SwiftUI
import UIKit

/// Bảng màu "giấy ấm" của Codilux — giấy, mực và một sắc nhấn.
struct PaperPalette {
    let background: Color
    let surface: Color
    let chip: Color
    let ink: Color
    let inkMuted: Color
    let hairline: Color
    let accent: Color
    let onAccent: Color
    let shadow: Color
    let brandAccent: Color
    let isDark: Bool

    static func make(_ dark: Bool) -> PaperPalette {
        if dark {
            return PaperPalette(
                background: Color(hex: 0x0C0C0E),
                surface: Color(hex: 0x17171A),
                chip: Color(hex: 0x222226),
                ink: Color(hex: 0xF3F0E8),
                inkMuted: Color(hex: 0x8E8B84),
                hairline: Color(hex: 0x28282D),
                accent: Color(hex: 0xF3F0E8),
                onAccent: Color(hex: 0x0C0C0E),
                shadow: .black,
                brandAccent: Color(hex: 0xF3F0E8),
                isDark: true
            )
        }
        return PaperPalette(
            background: Color(hex: 0xF6F5F0),
            surface: Color(hex: 0xFFFFFF),
            chip: Color(hex: 0xECEAE3),
            ink: Color(hex: 0x141413),
            inkMuted: Color(hex: 0x6E6B64),
            hairline: Color(hex: 0xE5E2DA),
            accent: Color(hex: 0x161614),
            onAccent: Color(hex: 0xFFFFFF),
            shadow: Color(hex: 0x181612),
            brandAccent: Color(hex: 0x161614),
            isDark: false
        )
    }
}

extension Color {
    init(hex: UInt32, alpha: Double = 1) {
        self.init(
            .sRGB,
            red: Double((hex >> 16) & 0xFF) / 255.0,
            green: Double((hex >> 8) & 0xFF) / 255.0,
            blue: Double(hex & 0xFF) / 255.0,
            opacity: alpha
        )
    }

    var hexString: String {
        let ui = UIColor(self)
        var r: CGFloat = 0
        var g: CGFloat = 0
        var b: CGFloat = 0
        var a: CGFloat = 0
        ui.getRed(&r, green: &g, blue: &b, alpha: &a)
        return String(format: "#%02X%02X%02X", Int(r * 255), Int(g * 255), Int(b * 255))
    }
}

extension View {
    /// Bo góc liên tục kiểu Apple.
    func continuousCorners(_ radius: CGFloat) -> some View {
        clipShape(RoundedRectangle(cornerRadius: radius, style: .continuous))
    }
}

struct EditorialFont {
    static func serif(_ size: CGFloat, weight: Font.Weight = .regular) -> Font {
        .system(size: size, weight: weight, design: .serif)
    }

    static func sans(_ size: CGFloat, weight: Font.Weight = .regular) -> Font {
        .system(size: size, weight: weight, design: .default)
    }
}

extension Date {
    var shortVietnamese: String {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "vi_VN")
        formatter.dateFormat = "EEEE, d 'tháng' M"
        return formatter.string(from: self).capitalizedFirst
    }
}

extension String {
    var capitalizedFirst: String {
        guard let first else { return self }
        return first.uppercased() + dropFirst()
    }
}
