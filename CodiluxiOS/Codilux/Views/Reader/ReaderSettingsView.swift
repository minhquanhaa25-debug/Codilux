import SwiftUI

struct ReaderSettingsView: View {
    @Environment(\.dismiss) private var dismiss
    @EnvironmentObject private var settingsStore: SettingsStore

    private var theme: ReaderTheme { settingsStore.settings.readerTheme }
    private var palette: PaperPalette { PaperPalette.make(theme.isDark) }
    private var settings: AppSettings { settingsStore.settings }

    private var voiceName: String {
        guard let id = settings.ttsVoiceID,
              let voice = TTSController.vietnameseVoices.first(where: { $0.id == id }) else {
            return "Mặc định (vi-VN)"
        }
        return voice.name
    }

    var body: some View {
        ZStack {
            theme.background.ignoresSafeArea()

            ScrollView(.vertical, showsIndicators: false) {
                VStack(alignment: .leading, spacing: 16) {
                    header

                    card(title: "Kiểu chữ") {
                        HStack(spacing: 8) {
                            ForEach(ReaderTheme.allCases) { item in
                                GlassChip(
                                    title: item.title,
                                    selected: settings.readerTheme == item,
                                    palette: palette
                                ) {
                                    settingsStore.settings.readerTheme = item
                                }
                            }
                        }

                        ReaderSliderRow(
                            title: "Cỡ chữ",
                            valueText: "\(Int(settings.fontScale * 100))%",
                            value: $settingsStore.settings.fontScale,
                            range: 0.8...1.6,
                            palette: palette
                        )

                        ReaderSliderRow(
                            title: "Giãn dòng",
                            valueText: String(format: "%.1f", settings.lineSpacing),
                            value: $settingsStore.settings.lineSpacing,
                            range: 1.3...2.2,
                            palette: palette
                        )
                    }

                    card(title: "Đọc thành tiếng") {
                        ReaderSliderRow(
                            title: "Tốc độ",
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

                        Text("Dùng giọng tiếng Việt có sẵn của iOS. Có thể tải thêm giọng trong Cài đặt hệ thống → Trợ năng → Nội dung đọc.")
                            .font(.system(size: 10.5))
                            .foregroundColor(palette.inkMuted)
                            .lineSpacing(2)
                    }
                }
                .padding(.horizontal, 20)
                .padding(.top, 14)
                .padding(.bottom, 28)
            }
        }
        .preferredColorScheme(theme.isDark ? .dark : .light)
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
    }

    private var header: some View {
        HStack {
            VStack(alignment: .leading, spacing: 3) {
                Text("Tuỳ chỉnh đọc")
                    .font(EditorialFont.serif(24, weight: .medium))
                    .foregroundColor(palette.ink)

                Text("Áp dụng ngay cho trang đang mở")
                    .font(.system(size: 11))
                    .foregroundColor(palette.inkMuted)
            }

            Spacer()

            Button {
                dismiss()
            } label: {
                Image(systemName: "xmark")
                    .font(.system(size: 12, weight: .bold))
                    .foregroundColor(palette.ink)
                    .frame(width: 34, height: 34)
                    .background(Circle().fill(palette.chip.opacity(0.7)))
            }
            .buttonStyle(.plain)
        }
    }

    private func card<Content: View>(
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
}

private struct ReaderSliderRow: View {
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
