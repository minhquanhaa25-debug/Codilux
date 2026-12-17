import SwiftUI
import UIKit
import UniformTypeIdentifiers

struct SettingsView: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var colorScheme
    @EnvironmentObject private var settingsStore: SettingsStore
    @EnvironmentObject private var library: LibraryStore

    @State private var showImporter = false
    @State private var isImporting = false
    @State private var alertMessage: String?
    @State private var showRestoreImporter = false
    @State private var isBackingUp = false
    @State private var isRestoring = false
    @State private var backupURL: URL?
    @State private var showBackupShare = false

    private var palette: PaperPalette { PaperPalette.make(colorScheme == .dark) }
    private var settings: AppSettings { settingsStore.settings }

    private var version: String {
        Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "1.0"
    }

    var body: some View {
        ZStack {
            AuroraBackground(palette: palette)

            ScrollView(.vertical, showsIndicators: false) {
                VStack(alignment: .leading, spacing: 16) {
                    header
                    appearanceCard
                    readingCard
                    aiCard
                    libraryCard
                    backupCard
                        .fileImporter(
                            isPresented: $showRestoreImporter,
                            allowedContentTypes: ImportFileTypes.backups,
                            allowsMultipleSelection: false
                        ) { result in
                            switch result {
                            case .success(let urls):
                                guard let url = urls.first else { return }
                                restoreBackup(url)
                            case .failure(let error):
                                alertMessage = error.localizedDescription
                            }
                        }
                    aboutCard
                }
                .padding(.horizontal, 20)
                .padding(.top, 12)
                .padding(.bottom, 40)
            }
        }
        .fileImporter(
            isPresented: $showImporter,
            allowedContentTypes: ImportFileTypes.allowed,
            allowsMultipleSelection: false
        ) { result in
            switch result {
            case .success(let urls):
                guard let url = urls.first else { return }
                importBook(url)
            case .failure(let error):
                alertMessage = error.localizedDescription
            }
        }
        .sheet(
            isPresented: $showBackupShare,
            onDismiss: {
                if let url = backupURL {
                    try? FileManager.default.removeItem(at: url)
                }
                backupURL = nil
            }
        ) {
            if let backupURL {
                ActivityShareSheet(items: [backupURL])
            }
        }
        .alert(
            "Thông báo",
            isPresented: Binding(
                get: { alertMessage != nil },
                set: { if !$0 { alertMessage = nil } }
            )
        ) {
            Button("Đóng", role: .cancel) { alertMessage = nil }
        } message: {
            Text(alertMessage ?? "")
        }
        .presentationDetents([.large])
        .presentationDragIndicator(.visible)
    }

    private var header: some View {
        HStack {
            VStack(alignment: .leading, spacing: 3) {
                Text("Cài đặt")
                    .font(EditorialFont.serif(30, weight: .medium))
                    .foregroundColor(palette.ink)

                Text("Cá nhân hoá Codilux")
                    .font(.system(size: 11.5, weight: .medium))
                    .foregroundColor(palette.inkMuted)
            }

            Spacer()

            Button {
                dismiss()
            } label: {
                Image(systemName: "xmark")
                    .font(.system(size: 13, weight: .bold))
                    .foregroundColor(palette.ink)
                    .frame(width: 38, height: 38)
                    .glassSurface(radius: 19, dark: palette.isDark, elevated: false)
            }
            .buttonStyle(.plain)
        }
    }

    private var appearanceCard: some View {
        settingsCard(title: "Giao diện") {
            HStack(spacing: 8) {
                ForEach(AppThemeMode.allCases) { mode in
                    GlassChip(
                        title: mode.title,
                        selected: settings.themeMode == mode,
                        palette: palette
                    ) {
                        settingsStore.settings.themeMode = mode
                    }
                }
            }

            Text("Bảng màu giấy ấm, mực đen và điểm nhấn mực tím của Mèo Mực.")
                .font(.system(size: 11.5))
                .foregroundColor(palette.inkMuted)
                .lineSpacing(2)
        }
    }

    private var readingCard: some View {
        settingsCard(title: "Đọc sách") {
            HStack(spacing: 8) {
                ForEach(ReaderTheme.allCases) { theme in
                    GlassChip(
                        title: theme.title,
                        selected: settings.readerTheme == theme,
                        palette: palette
                    ) {
                        settingsStore.settings.readerTheme = theme
                    }
                }
            }

            SettingsSliderRow(
                title: "Cỡ chữ",
                valueText: "\(Int(settings.fontScale * 100))%",
                value: $settingsStore.settings.fontScale,
                range: 0.8...1.6,
                palette: palette
            )

            SettingsSliderRow(
                title: "Giãn dòng",
                valueText: String(format: "%.1f", settings.lineSpacing),
                value: $settingsStore.settings.lineSpacing,
                range: 1.3...2.2,
                palette: palette
            )

            SettingsSliderRow(
                title: "Tốc độ đọc TTS",
                valueText: String(format: "%.2f", settings.ttsRate),
                value: $settingsStore.settings.ttsRate,
                range: 0.35...0.65,
                palette: palette
            )

            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text("Giọng đọc")
                        .font(.system(size: 12, weight: .medium))
                        .foregroundColor(palette.ink)
                    Text(voiceName)
                        .font(.system(size: 10.5))
                        .foregroundColor(palette.inkMuted)
                }

                Spacer()

                Menu {
                    Button("Mặc định (vi-VN)") {
                        settingsStore.settings.ttsVoiceID = nil
                    }
                    ForEach(TTSController.vietnameseVoices) { voice in
                        Button(voice.name) {
                            settingsStore.settings.ttsVoiceID = voice.id
                        }
                    }
                } label: {
                    HStack(spacing: 4) {
                        Text("Chọn")
                        Image(systemName: "chevron.up.chevron.down")
                            .font(.system(size: 9, weight: .bold))
                    }
                    .font(.system(size: 11.5, weight: .semibold))
                    .foregroundColor(palette.ink)
                    .padding(.horizontal, 12)
                    .frame(height: 30)
                    .background(Capsule().fill(palette.chip.opacity(0.7)))
                }
            }

            Toggle(isOn: $settingsStore.settings.autoResume) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("Tự mở lại sách đang đọc")
                        .font(.system(size: 12, weight: .medium))
                        .foregroundColor(palette.ink)
                    Text("Tiếp tục đúng chương và vị trí cuộn.")
                        .font(.system(size: 10.5))
                        .foregroundColor(palette.inkMuted)
                }
            }
            .tint(palette.ink)
        }
    }

    private var aiCard: some View {
        settingsCard(title: "Mèo Mực AI") {
            Text("Dùng API tương thích OpenAI (Groq, OpenRouter, LM Studio…). Key chỉ lưu trên máy này.")
                .font(.system(size: 11.5))
                .foregroundColor(palette.inkMuted)
                .lineSpacing(2)

            SettingsTextField(
                title: "Base URL",
                placeholder: "https://api.groq.com/openai/v1",
                text: $settingsStore.settings.aiBaseURL,
                palette: palette
            )

            SettingsTextField(
                title: "Model",
                placeholder: "llama-3.3-70b-versatile",
                text: $settingsStore.settings.aiModel,
                palette: palette
            )

            SettingsTextField(
                title: "API Key",
                placeholder: "gsk_…",
                text: $settingsStore.settings.aiKey,
                palette: palette,
                secure: true
            )

            HStack(spacing: 5) {
                Image(systemName: "key")
                    .font(.system(size: 10))
                Text("Groq: console.groq.com/keys · Không bắt buộc để đọc sách")
                    .font(.system(size: 10.5))
            }
            .foregroundColor(palette.inkMuted)
        }
    }

    private var libraryCard: some View {
        settingsCard(title: "Thư viện") {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text("\(library.books.count) cuốn sách")
                        .font(.system(size: 12.5, weight: .medium))
                        .foregroundColor(palette.ink)
                    Text("Dung lượng: \(library.librarySizeDescription)")
                        .font(.system(size: 10.5))
                        .foregroundColor(palette.inkMuted)
                }
                Spacer()
            }

            InkButton(
                title: isImporting ? "Đang nhập…" : "Thêm sách từ thiết bị",
                palette: palette,
                systemImage: "plus",
                fullWidth: true
            ) {
                guard !isImporting else { return }
                showImporter = true
            }

            Text("Sách nằm trong Thư mục “Codilux” của app, có thể mở bằng Files.")
                .font(.system(size: 10.5))
                .foregroundColor(palette.inkMuted)
        }
    }

    private var backupCard: some View {
        settingsCard(title: "Sao lưu & khôi phục") {
            Text("Xuất toàn bộ sách gốc (EPUB, PDF, TXT, FB2, CBZ), ảnh bìa và tiến độ đọc thành một tệp ZIP để giữ lại khi cài lại app hoặc đổi máy.")
                .font(.system(size: 11.5))
                .foregroundColor(palette.inkMuted)
                .lineSpacing(2)

            InkButton(
                title: isBackingUp ? "Đang sao lưu…" : "Sao lưu thư viện",
                palette: palette,
                systemImage: "square.and.arrow.up",
                fullWidth: true
            ) {
                makeBackup()
            }
            .disabled(isBackingUp || library.books.isEmpty)

            Button {
                guard !isRestoring else { return }
                showRestoreImporter = true
            } label: {
                HStack(spacing: 8) {
                    Image(systemName: "arrow.down.doc")
                        .font(.system(size: 14, weight: .semibold))
                    Text(isRestoring ? "Đang khôi phục…" : "Khôi phục từ tệp ZIP")
                        .font(.system(size: 15, weight: .semibold))
                }
                .foregroundColor(palette.ink)
                .frame(maxWidth: .infinity)
                .frame(height: 46)
                .background(Capsule().fill(palette.chip.opacity(0.7)))
                .overlay {
                    Capsule().strokeBorder(palette.hairline, lineWidth: 0.75)
                }
            }
            .buttonStyle(PressableButtonStyle())
            .disabled(isRestoring)

            Text("Tệp ZIP chứa đúng file sách bạn đã nhập, kể cả CBZ. Bản sao lưu dùng riêng cho Codilux iOS; không trộn với bản Android.")
                .font(.system(size: 10.5))
                .foregroundColor(palette.inkMuted)
        }
    }

    private var aboutCard: some View {
        settingsCard(title: "Về Codilux") {
            HStack {
                MeoMucMascotView(size: 54)

                VStack(alignment: .leading, spacing: 3) {
                    Text("Codilux for iOS")
                        .font(EditorialFont.serif(16, weight: .medium))
                        .foregroundColor(palette.ink)
                    Text("Phiên bản \(version) beta · port từ Codilux 1.9.5")
                        .font(.system(size: 10.5))
                        .foregroundColor(palette.inkMuted)
                }
                Spacer()
            }

            Text("Liquid Glass, Mèo Mực và thư viện cục bộ. TTS dùng giọng hệ thống iOS (vi-VN); AI dùng API bên ngoài do bạn cấu hình.")
                .font(.system(size: 11.5))
                .foregroundColor(palette.inkMuted)
                .lineSpacing(2)

            Text("Bản iOS đầu tiên — dựng lại giao diện Android bằng SwiftUI. Một số tính năng nâng cao (MCP server, AI local, page curl thật) sẽ bổ sung ở bản sau.")
                .font(.system(size: 10.5))
                .foregroundColor(palette.inkMuted)
                .lineSpacing(2)
        }
    }

    private var voiceName: String {
        guard let id = settings.ttsVoiceID,
              let voice = TTSController.vietnameseVoices.first(where: { $0.id == id }) else {
            return "Mặc định (vi-VN)"
        }
        return voice.name
    }

    private func settingsCard<Content: View>(
        title: String,
        @ViewBuilder content: () -> Content
    ) -> some View {
        VStack(alignment: .leading, spacing: 14) {
            SectionEyebrow(text: title, palette: palette)
            content()
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .glassSurface(radius: 22, dark: palette.isDark)
    }

    private func importBook(_ url: URL) {
        guard !isImporting else { return }
        isImporting = true

        DispatchQueue.main.asyncAfter(deadline: .now() + 0.05) {
            do {
                let book = try library.importBook(from: url)
                isImporting = false
                alertMessage = "Đã thêm “\(book.title)” vào tủ sách."
            } catch {
                isImporting = false
                alertMessage = error.localizedDescription
            }
        }
    }

    private func makeBackup() {
        guard !isBackingUp, !library.books.isEmpty else { return }
        isBackingUp = true

        let books = library.books
        let booksURL = library.booksURL
        let coversURL = library.coversURL

        DispatchQueue.global(qos: .userInitiated).async {
            do {
                let url = try LibraryBackupService.createBackup(
                    books: books,
                    booksURL: booksURL,
                    coversURL: coversURL
                )
                DispatchQueue.main.async {
                    isBackingUp = false
                    backupURL = url
                    showBackupShare = true
                }
            } catch {
                DispatchQueue.main.async {
                    isBackingUp = false
                    alertMessage = error.localizedDescription
                }
            }
        }
    }

    private func restoreBackup(_ url: URL) {
        guard !isRestoring else { return }
        isRestoring = true

        let access = url.startAccessingSecurityScopedResource()
        let booksURL = library.booksURL
        let coversURL = library.coversURL

        DispatchQueue.global(qos: .userInitiated).async {
            defer {
                if access { url.stopAccessingSecurityScopedResource() }
            }

            do {
                let result = try LibraryBackupService.restoreBackup(
                    from: url,
                    booksURL: booksURL,
                    coversURL: coversURL
                )
                DispatchQueue.main.async {
                    library.mergeRestored(result.books)
                    isRestoring = false

                    if result.books.isEmpty {
                        alertMessage = "Không tìm thấy sách nào để khôi phục trong tệp này."
                    } else if result.skipped > 0 {
                        alertMessage = "Đã khôi phục \(result.books.count) cuốn sách, bỏ qua \(result.skipped) mục không hợp lệ."
                    } else {
                        alertMessage = "Đã khôi phục \(result.books.count) cuốn sách vào thư viện."
                    }
                }
            } catch {
                DispatchQueue.main.async {
                    isRestoring = false
                    alertMessage = error.localizedDescription
                }
            }
        }
    }
}

private struct ActivityShareSheet: UIViewControllerRepresentable {
    let items: [Any]

    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: items, applicationActivities: nil)
    }

    func updateUIViewController(_ controller: UIActivityViewController, context: Context) {}
}

private struct SettingsSliderRow: View {
    let title: String
    let valueText: String
    @Binding var value: Double
    let range: ClosedRange<Double>
    let palette: PaperPalette

    var body: some View {
        VStack(spacing: 4) {
            HStack {
                Text(title)
                    .font(.system(size: 12, weight: .medium))
                    .foregroundColor(palette.ink)
                Spacer()
                Text(valueText)
                    .font(.system(size: 11, weight: .medium, design: .monospaced))
                    .foregroundColor(palette.inkMuted)
            }

            Slider(value: $value, in: range)
                .tint(palette.ink)
        }
    }
}

private struct SettingsTextField: View {
    let title: String
    let placeholder: String
    @Binding var text: String
    let palette: PaperPalette
    var secure: Bool = false

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(title)
                .font(.system(size: 10.5, weight: .semibold))
                .foregroundColor(palette.inkMuted)

            ZStack(alignment: .leading) {
                if text.isEmpty {
                    Text(placeholder)
                        .font(.system(size: 12.5))
                        .foregroundColor(palette.inkMuted.opacity(0.7))
                        .lineLimit(1)
                }

                Group {
                    if secure {
                        SecureField("", text: $text)
                    } else {
                        TextField("", text: $text)
                    }
                }
                .font(.system(size: 12.5))
                .foregroundColor(palette.ink)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
            }
            .padding(.horizontal, 12)
            .frame(height: 42)
            .background(
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .fill(palette.chip.opacity(0.55))
            )
            .overlay {
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .strokeBorder(palette.hairline, lineWidth: 0.75)
            }
        }
    }
}
