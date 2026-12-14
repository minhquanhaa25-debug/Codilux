import SwiftUI

enum AppThemeMode: String, Codable, CaseIterable, Identifiable {
    case system
    case light
    case dark

    var id: String { rawValue }

    var title: String {
        switch self {
        case .system: return "Hệ thống"
        case .light: return "Sáng"
        case .dark: return "Tối"
        }
    }

    var colorScheme: ColorScheme? {
        switch self {
        case .system: return nil
        case .light: return .light
        case .dark: return .dark
        }
    }
}

enum ReaderTheme: String, Codable, CaseIterable, Identifiable {
    case paper
    case sepia
    case night

    var id: String { rawValue }

    var title: String {
        switch self {
        case .paper: return "Giấy"
        case .sepia: return "Sepia"
        case .night: return "Đêm"
        }
    }

    var background: Color {
        switch self {
        case .paper: return Color(hex: 0xF6F5F0)
        case .sepia: return Color(hex: 0xF0E6D2)
        case .night: return Color(hex: 0x0C0C0E)
        }
    }

    var ink: Color {
        switch self {
        case .paper: return Color(hex: 0x141413)
        case .sepia: return Color(hex: 0x3B2F1E)
        case .night: return Color(hex: 0xE8E4DA)
        }
    }

    var muted: Color {
        switch self {
        case .paper: return Color(hex: 0x6E6B64)
        case .sepia: return Color(hex: 0x7A6A52)
        case .night: return Color(hex: 0x8E8B84)
        }
    }

    var isDark: Bool { self == .night }
}

struct AppSettings: Codable {
    var themeMode: AppThemeMode = .system
    var readerTheme: ReaderTheme = .paper
    var fontScale: Double = 1.0
    var lineSpacing: Double = 1.65
    var ttsRate: Double = 0.5
    var ttsVoiceID: String? = nil
    var aiBaseURL: String = "https://api.groq.com/openai/v1"
    var aiModel: String = "llama-3.3-70b-versatile"
    var aiKey: String = ""
    var autoResume: Bool = true

    init() {}

    enum CodingKeys: String, CodingKey {
        case themeMode, readerTheme, fontScale, lineSpacing, ttsRate, ttsVoiceID
        case aiBaseURL, aiModel, aiKey, autoResume
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        themeMode = try c.decodeIfPresent(AppThemeMode.self, forKey: .themeMode) ?? .system
        readerTheme = try c.decodeIfPresent(ReaderTheme.self, forKey: .readerTheme) ?? .paper
        fontScale = try c.decodeIfPresent(Double.self, forKey: .fontScale) ?? 1.0
        lineSpacing = try c.decodeIfPresent(Double.self, forKey: .lineSpacing) ?? 1.65
        ttsRate = try c.decodeIfPresent(Double.self, forKey: .ttsRate) ?? 0.5
        ttsVoiceID = try c.decodeIfPresent(String.self, forKey: .ttsVoiceID)
        aiBaseURL = try c.decodeIfPresent(String.self, forKey: .aiBaseURL) ?? "https://api.groq.com/openai/v1"
        aiModel = try c.decodeIfPresent(String.self, forKey: .aiModel) ?? "llama-3.3-70b-versatile"
        aiKey = try c.decodeIfPresent(String.self, forKey: .aiKey) ?? ""
        autoResume = try c.decodeIfPresent(Bool.self, forKey: .autoResume) ?? true
    }
}

final class SettingsStore: ObservableObject {
    @Published var settings: AppSettings {
        didSet { save() }
    }

    private let key = "codilux.settings.v1"

    init() {
        if let data = UserDefaults.standard.data(forKey: key),
           let decoded = try? JSONDecoder().decode(AppSettings.self, from: data) {
            settings = decoded
        } else {
            settings = AppSettings()
        }
    }

    private func save() {
        guard let data = try? JSONEncoder().encode(settings) else { return }
        UserDefaults.standard.set(data, forKey: key)
    }
}
