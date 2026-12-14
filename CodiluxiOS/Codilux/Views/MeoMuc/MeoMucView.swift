import SwiftUI

struct MeoMucView: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dismiss) private var dismiss
    @EnvironmentObject private var settingsStore: SettingsStore
    @EnvironmentObject private var library: LibraryStore

    @StateObject private var chat = MeoMucChatStore()
    @State private var input = ""
    @State private var sending = false
    @State private var errorText: String?
    @FocusState private var inputFocused: Bool

    var onOpenSettings: () -> Void

    private var palette: PaperPalette { PaperPalette.make(colorScheme == .dark) }

    private var suggestions: [String] {
        [
            "Gợi ý sách cho mình",
            "Tóm tắt sách đang đọc",
            "Giải thích 'liquid glass' là gì"
        ]
    }

    var body: some View {
        ZStack {
            AuroraBackground(palette: palette)

            VStack(spacing: 0) {
                header

                ScrollViewReader { proxy in
                    ScrollView {
                        LazyVStack(spacing: 12) {
                            ForEach(chat.messages) { message in
                                bubble(for: message)
                            }

                            if sending {
                                typingBubble
                            }

                            if let errorText {
                                errorCard(errorText)
                            }

                            Color.clear.frame(height: 1).id("bottom")
                        }
                        .padding(.horizontal, 18)
                        .padding(.top, 8)
                        .padding(.bottom, 12)
                    }
                    .scrollDismissesKeyboard(.interactively)
                    .onChange(of: chat.messages.count) { _ in
                        scrollToBottom(proxy)
                    }
                    .onAppear {
                        scrollToBottom(proxy)
                    }
                }

                if chat.messages.count <= 1 {
                    suggestionRow
                }

                inputBar
            }
        }
        .presentationDetents([.large])
        .presentationDragIndicator(.visible)
    }

    private var header: some View {
        HStack(spacing: 12) {
            MeoMucMascotView(size: 48)
                .padding(6)
                .glassSurface(radius: 26, dark: palette.isDark)

            VStack(alignment: .leading, spacing: 2) {
                Text("Mèo Mực")
                    .font(EditorialFont.serif(21, weight: .medium))
                    .foregroundColor(palette.ink)

                Text(sending ? "Đang viết…" : "Trợ lý đọc sách của Codilux")
                    .font(.system(size: 11.5))
                    .foregroundColor(palette.inkMuted)
            }

            Spacer()

            Button {
                chat.clear()
                errorText = nil
            } label: {
                Image(systemName: "arrow.counterclockwise")
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundColor(palette.inkMuted)
                    .frame(width: 34, height: 34)
                    .background(Circle().fill(palette.chip.opacity(0.7)))
            }
            .buttonStyle(.plain)

            Button {
                dismiss()
            } label: {
                Image(systemName: "xmark")
                    .font(.system(size: 13, weight: .bold))
                    .foregroundColor(palette.ink)
                    .frame(width: 34, height: 34)
                    .glassSurface(radius: 17, dark: palette.isDark, elevated: false)
            }
            .buttonStyle(.plain)
        }
        .padding(.horizontal, 18)
        .padding(.top, 18)
        .padding(.bottom, 10)
    }

    private func bubble(for message: ChatMessage) -> some View {
        HStack(alignment: .bottom, spacing: 8) {
            if message.role == "assistant" {
                MeoMucMascotView(size: 24)
                    .padding(.bottom, 2)
            } else {
                Spacer(minLength: 40)
            }

            Text(message.content)
                .font(.system(size: 14.5))
                .lineSpacing(4)
                .foregroundColor(message.role == "user" ? palette.onAccent : palette.ink)
                .textSelection(.enabled)
                .padding(.horizontal, 14)
                .padding(.vertical, 11)
                .background {
                    if message.role == "user" {
                        RoundedRectangle(cornerRadius: 18, style: .continuous)
                            .fill(palette.accent)
                    } else {
                        RoundedRectangle(cornerRadius: 18, style: .continuous)
                            .fill(.ultraThinMaterial)
                            .overlay {
                                RoundedRectangle(cornerRadius: 18, style: .continuous)
                                    .fill(palette.surface.opacity(palette.isDark ? 0.35 : 0.55))
                            }
                    }
                }
                .overlay {
                    if message.role == "assistant" {
                        RoundedRectangle(cornerRadius: 18, style: .continuous)
                            .strokeBorder(palette.hairline, lineWidth: 0.75)
                    }
                }

            if message.role == "assistant" {
                Spacer(minLength: 40)
            }
        }
    }

    private var typingBubble: some View {
        HStack(alignment: .bottom, spacing: 8) {
            MeoMucMascotView(size: 24)
            LoadingDots(palette: palette)
                .padding(.horizontal, 16)
                .frame(height: 40)
                .glassSurface(radius: 18, dark: palette.isDark, elevated: false)
            Spacer()
        }
    }

    private func errorCard(_ text: String) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 8) {
                Image(systemName: "exclamationmark.triangle.fill")
                    .font(.system(size: 12))
                    .foregroundColor(Color(hex: 0xE7A6A0))
                Text(text)
                    .font(.system(size: 12.5))
                    .foregroundColor(palette.ink)
                    .fixedSize(horizontal: false, vertical: true)
            }

            if settingsStore.settings.aiKey.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                Button {
                    onOpenSettings()
                } label: {
                    Text("Mở Cài đặt để nhập API key")
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundColor(palette.ink)
                        .padding(.horizontal, 12)
                        .frame(height: 32)
                        .background(Capsule().fill(palette.chip))
                }
                .buttonStyle(.plain)
            }
        }
        .padding(12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .fill(Color(hex: 0x8A2F2A).opacity(palette.isDark ? 0.28 : 0.10))
        )
        .overlay {
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .strokeBorder(Color(hex: 0x8A2F2A).opacity(0.25), lineWidth: 0.75)
        }
    }

    private var suggestionRow: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(suggestions, id: \.self) { suggestion in
                    Button {
                        input = suggestion
                        send()
                    } label: {
                        Text(suggestion)
                            .font(.system(size: 12, weight: .medium))
                            .foregroundColor(palette.ink)
                            .padding(.horizontal, 12)
                            .frame(height: 32)
                            .background(Capsule().fill(palette.chip.opacity(0.75)))
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.horizontal, 18)
            .padding(.vertical, 8)
        }
    }

    private var inputBar: some View {
        HStack(spacing: 10) {
            ZStack(alignment: .leading) {
                if input.isEmpty {
                    Text("Nhắn cho Mèo Mực…")
                        .font(.system(size: 14))
                        .foregroundColor(palette.inkMuted)
                }
                TextField("", text: $input, axis: .vertical)
                    .font(.system(size: 14))
                    .foregroundColor(palette.ink)
                    .lineLimit(1...4)
                    .focused($inputFocused)
                    .submitLabel(.send)
                    .onSubmit { send() }
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 10)
            .frame(minHeight: 44)
            .glassSurface(radius: 22, dark: palette.isDark, elevated: false)

            Button {
                send()
            } label: {
                Image(systemName: "arrow.up")
                    .font(.system(size: 15, weight: .bold))
                    .foregroundColor(palette.onAccent)
                    .frame(width: 42, height: 42)
                    .background(Circle().fill(palette.accent))
                    .opacity(input.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || sending ? 0.4 : 1)
            }
            .buttonStyle(PressableButtonStyle())
            .disabled(input.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || sending)
        }
        .padding(.horizontal, 18)
        .padding(.top, 8)
        .padding(.bottom, 14)
    }

    private func scrollToBottom(_ proxy: ScrollViewProxy) {
        withAnimation(.easeOut(duration: 0.25)) {
            proxy.scrollTo("bottom", anchor: .bottom)
        }
    }

    private func send() {
        let text = input.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty, !sending else { return }

        input = ""
        inputFocused = false
        errorText = nil
        chat.add(role: "user", content: text)
        sending = true

        let settings = settingsStore.settings
        guard !settings.aiKey.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            sending = false
            errorText = AiError.missingKey.localizedDescription
            return
        }

        let client = AiClient(baseURL: settings.aiBaseURL, apiKey: settings.aiKey, model: settings.aiModel)
        let contextMessages = Array(chat.messages.suffix(12))
        let system = systemPrompt()

        Task {
            do {
                let answer = try await client.complete(system: system, messages: contextMessages)
                await MainActor.run {
                    chat.add(role: "assistant", content: answer)
                    sending = false
                }
            } catch {
                await MainActor.run {
                    sending = false
                    errorText = error.localizedDescription
                }
            }
        }
    }

    private func systemPrompt() -> String {
        let shelf = library.books.prefix(12).map { book in
            "- \(book.title) — \(book.cleanAuthor ?? "không rõ tác giả") (\(book.kind.badge))"
        }.joined(separator: "\n")

        return """
        Bạn là Mèo Mực, linh vật mực tím của ứng dụng đọc sách Codilux. \
        Trả lời bằng tiếng Việt, ngắn gọn, thân thiện, tối đa 6 câu trừ khi được hỏi sâu. \
        Bạn có thể gợi ý sách, tóm tắt, giải thích từ khó và trò chuyện về việc đọc. \
        Không bịa thông tin; nếu không chắc thì nói rõ.

        Thư viện hiện tại của người dùng:
        \(shelf.isEmpty ? "(thư viện đang trống)" : shelf)
        """
    }
}
