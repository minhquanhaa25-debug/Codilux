import SwiftUI
import UIKit
import PDFKit

struct ReaderScreen: View {
    let book: Book

    @Environment(\.dismiss) private var dismiss
    @EnvironmentObject private var library: LibraryStore
    @EnvironmentObject private var settingsStore: SettingsStore

    @StateObject private var tts = TTSController()

    @State private var epub: EpubBook?
    @State private var loadError: String?
    @State private var chapterIndex: Int
    @State private var pageIndex: Int
    @State private var totalPages: Int
    @State private var progress: Double
    @State private var scrollFraction: Double
    @State private var initialScroll: Double
    @State private var chapterText = ""
    @State private var pageText = ""
    @State private var comicPages: [URL] = []
    @State private var showSettings = false
    @State private var showTOC = false
    @State private var saveWork: DispatchWorkItem?

    init(book: Book) {
        self.book = book
        _chapterIndex = State(initialValue: book.chapterIndex)
        _pageIndex = State(initialValue: book.pageIndex)
        _totalPages = State(initialValue: book.totalPages)
        _progress = State(initialValue: book.progress)
        _scrollFraction = State(initialValue: book.scrollFraction ?? 0)
        _initialScroll = State(initialValue: book.scrollFraction ?? 0)
    }

    private var settings: AppSettings { settingsStore.settings }
    private var readerTheme: ReaderTheme { settingsStore.settings.readerTheme }
    private var palette: PaperPalette { PaperPalette.make(readerTheme.isDark) }
    private var chapterCount: Int { max(epub?.chapters.count ?? book.totalPages, 1) }

    private var subtitle: String {
        if book.kind.usesWebReader {
            if let epub, chapterIndex < epub.chapters.count {
                return epub.chapters[chapterIndex].title
            }
            return "Đang mở…"
        }
        return "Trang \(pageIndex + 1) / \(max(totalPages, 1))"
    }

    private var webConfig: ReaderWebConfig {
        ReaderWebConfig(
            fontScale: settings.fontScale,
            lineHeight: settings.lineSpacing,
            backgroundHex: readerTheme.background.hexString,
            inkHex: readerTheme.ink.hexString,
            mutedHex: readerTheme.muted.hexString,
            fontFamily: "Georgia, 'New York', serif"
        )
    }

    private var currentText: String {
        book.kind.usesWebReader ? chapterText : pageText
    }

    var body: some View {
        ZStack {
            readerTheme.background.ignoresSafeArea()

            VStack(spacing: 0) {
                topBar
                content
                if tts.isSpeaking {
                    ttsBar
                }
                bottomBar
            }
        }
        .preferredColorScheme(readerTheme.isDark ? .dark : .light)
        .onAppear {
            UIApplication.shared.isIdleTimerDisabled = true
            prepare()
        }
        .onDisappear {
            UIApplication.shared.isIdleTimerDisabled = false
            persistProgress()
            saveWork?.cancel()
            tts.stop()
        }
        .sheet(isPresented: $showSettings) {
            ReaderSettingsView()
        }
        .sheet(isPresented: $showTOC) {
            tocSheet
        }
    }

    // MARK: - Thanh trên

    private var topBar: some View {
        HStack(spacing: 10) {
            chromeButton("chevron.left") {
                persistProgress()
                dismiss()
            }

            VStack(alignment: .leading, spacing: 1) {
                Text(book.title)
                    .font(.system(size: 13.5, weight: .semibold))
                    .foregroundColor(palette.ink)
                    .lineLimit(1)

                Text(subtitle)
                    .font(.system(size: 10.5))
                    .foregroundColor(palette.inkMuted)
                    .lineLimit(1)
            }

            Spacer(minLength: 4)

            if book.kind != .cbz {
                chromeButton(tts.isSpeaking ? "speaker.wave.3.fill" : "speaker.wave.2", active: tts.isSpeaking) {
                    toggleTTS()
                }
            }

            if book.kind.supportsTOC {
                chromeButton("list.bullet") {
                    showTOC = true
                }
            }

            chromeButton("textformat.size") {
                showSettings = true
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 8)
        .background(.ultraThinMaterial)
        .overlay(alignment: .bottom) {
            DividerLine(palette: palette)
        }
    }

    private func chromeButton(
        _ systemName: String,
        active: Bool = false,
        action: @escaping () -> Void
    ) -> some View {
        Button {
            UIImpactFeedbackGenerator(style: .soft).impactOccurred()
            action()
        } label: {
            Image(systemName: systemName)
                .font(.system(size: 13.5, weight: .semibold))
                .foregroundColor(active ? palette.onAccent : palette.ink)
                .frame(width: 34, height: 34)
                .background(
                    Circle().fill(active ? palette.accent : palette.chip.opacity(0.65))
                )
        }
        .buttonStyle(.plain)
    }

    // MARK: - Nội dung

    @ViewBuilder
    private var content: some View {
        if let loadError {
            errorView(loadError)
        } else if book.kind.usesWebReader {
            if let epub, !epub.chapters.isEmpty {
                let safeIndex = min(chapterIndex, epub.chapters.count - 1)
                EpubWebView(
                    chapterURL: epub.chapters[safeIndex].url,
                    rootURL: epub.rootURL,
                    config: webConfig,
                    initialScroll: initialScroll,
                    onReady: { text in
                        chapterText = text
                    },
                    onScroll: { fraction in
                        handleScroll(fraction)
                    }
                )
                .id(safeIndex)
                .background(readerTheme.background)
            } else {
                loadingView
            }
        } else if book.kind == .cbz {
            if comicPages.isEmpty {
                loadingView
            } else {
                CbzReaderView(pages: comicPages, pageIndex: $pageIndex) { index in
                    progress = Double(index + 1) / Double(max(totalPages, 1))
                    scheduleSave()
                }
                .background(readerTheme.background)
            }
        } else {
            PdfKitView(
                url: library.fileURL(for: book),
                pageIndex: $pageIndex
            ) { index, text in
                pageText = text
                progress = Double(index + 1) / Double(max(totalPages, 1))
                scheduleSave()
            }
            .background(readerTheme.background)
        }
    }

    private var loadingView: some View {
        VStack(spacing: 12) {
            ProgressView()
                .tint(palette.ink)
            Text("Đang mở sách…")
                .font(.system(size: 12.5))
                .foregroundColor(palette.inkMuted)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private func errorView(_ message: String) -> some View {
        VStack(spacing: 14) {
            Image(systemName: "book.closed")
                .font(.system(size: 30, weight: .light))
                .foregroundColor(palette.inkMuted)

            Text(message)
                .font(.system(size: 13))
                .foregroundColor(palette.ink)
                .multilineTextAlignment(.center)
                .lineSpacing(3)
                .padding(.horizontal, 30)

            InkButton(title: "Quay lại", palette: palette, systemImage: "chevron.left") {
                dismiss()
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    // MARK: - Thanh dưới

    @ViewBuilder
    private var bottomBar: some View {
        if book.kind.usesWebReader {
            HStack(spacing: 12) {
                chapterNavButton("chevron.left", disabled: chapterIndex <= 0) {
                    goToChapter(chapterIndex - 1)
                }

                Button {
                    showTOC = true
                } label: {
                    VStack(spacing: 5) {
                        Text("Chương \(min(chapterIndex + 1, chapterCount)) / \(chapterCount)")
                            .font(.system(size: 10.5, weight: .medium))
                            .foregroundColor(palette.inkMuted)

                        ThinProgress(value: progress, palette: palette, height: 2)
                    }
                    .frame(maxWidth: .infinity)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)

                chapterNavButton("chevron.right", disabled: chapterIndex >= chapterCount - 1) {
                    goToChapter(chapterIndex + 1)
                }
            }
            .padding(.horizontal, 16)
            .padding(.top, 8)
            .padding(.bottom, 4)
            .background(.ultraThinMaterial)
        } else {
            VStack(spacing: 7) {
                HStack {
                    Text("Trang \(pageIndex + 1)")
                    Spacer()
                    Text("/ \(max(totalPages, 1))")
                }
                .font(.system(size: 10.5, weight: .medium))
                .foregroundColor(palette.inkMuted)

                Slider(
                    value: Binding(
                        get: { Double(pageIndex) },
                        set: { newValue in
                            pageIndex = Int(newValue.rounded())
                        }
                    ),
                    in: 0...Double(max(totalPages - 1, 1)),
                    step: 1
                )
                .tint(palette.ink)
            }
            .padding(.horizontal, 20)
            .padding(.top, 8)
            .padding(.bottom, 4)
            .background(.ultraThinMaterial)
        }
    }

    private func chapterNavButton(
        _ systemName: String,
        disabled: Bool,
        action: @escaping () -> Void
    ) -> some View {
        Button {
            UIImpactFeedbackGenerator(style: .soft).impactOccurred()
            action()
        } label: {
            Image(systemName: systemName)
                .font(.system(size: 13, weight: .bold))
                .foregroundColor(disabled ? palette.inkMuted.opacity(0.4) : palette.ink)
                .frame(width: 40, height: 40)
                .background(Circle().fill(palette.chip.opacity(0.55)))
        }
        .buttonStyle(.plain)
        .disabled(disabled)
    }

    private var ttsBar: some View {
        HStack(spacing: 12) {
            Button {
                tts.pauseResume()
            } label: {
                Image(systemName: tts.isPaused ? "play.fill" : "pause.fill")
                    .font(.system(size: 14, weight: .bold))
                    .foregroundColor(palette.onAccent)
                    .frame(width: 38, height: 38)
                    .background(Circle().fill(palette.accent))
            }
            .buttonStyle(.plain)

            VStack(alignment: .leading, spacing: 1) {
                Text("Mèo Mực đang đọc")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundColor(palette.ink)
                Text(tts.isPaused ? "Đang tạm dừng" : "Giọng đọc hệ thống · \(readerTheme.title)")
                    .font(.system(size: 10))
                    .foregroundColor(palette.inkMuted)
            }

            Spacer()

            Button {
                tts.stop()
            } label: {
                Image(systemName: "xmark")
                    .font(.system(size: 12, weight: .bold))
                    .foregroundColor(palette.inkMuted)
                    .frame(width: 32, height: 32)
                    .background(Circle().fill(palette.chip.opacity(0.6)))
            }
            .buttonStyle(.plain)
        }
        .padding(10)
        .glassSurface(radius: 18, dark: palette.isDark, elevated: false)
        .padding(.horizontal, 16)
        .padding(.bottom, 6)
    }

    // MARK: - Mục lục

    private var tocSheet: some View {
        ZStack {
            readerTheme.background.ignoresSafeArea()

            VStack(spacing: 0) {
                HStack {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Mục lục")
                            .font(EditorialFont.serif(22, weight: .medium))
                            .foregroundColor(palette.ink)
                        Text(book.title)
                            .font(.system(size: 11))
                            .foregroundColor(palette.inkMuted)
                            .lineLimit(1)
                    }

                    Spacer()

                    Button {
                        showTOC = false
                    } label: {
                        Image(systemName: "xmark")
                            .font(.system(size: 12, weight: .bold))
                            .foregroundColor(palette.ink)
                            .frame(width: 34, height: 34)
                            .background(Circle().fill(palette.chip.opacity(0.7)))
                    }
                    .buttonStyle(.plain)
                }
                .padding(.horizontal, 18)
                .padding(.top, 18)
                .padding(.bottom, 12)

                DividerLine(palette: palette)

                ScrollView {
                    LazyVStack(spacing: 0) {
                        ForEach(epub?.chapters ?? []) { chapter in
                            Button {
                                goToChapter(chapter.id)
                                showTOC = false
                            } label: {
                                HStack(spacing: 12) {
                                    Text("\(chapter.id + 1)")
                                        .font(.system(size: 10, weight: .semibold, design: .monospaced))
                                        .foregroundColor(palette.inkMuted)
                                        .frame(width: 26, alignment: .trailing)

                                    Text(chapter.title)
                                        .font(.system(size: 13.5, weight: chapter.id == chapterIndex ? .semibold : .regular))
                                        .foregroundColor(palette.ink)
                                        .lineLimit(2)
                                        .multilineTextAlignment(.leading)

                                    Spacer(minLength: 8)

                                    if chapter.id == chapterIndex {
                                        Image(systemName: "bookmark.fill")
                                            .font(.system(size: 10))
                                            .foregroundColor(palette.inkMuted)
                                    }
                                }
                                .padding(.horizontal, 18)
                                .padding(.vertical, 12)
                                .background(chapter.id == chapterIndex ? palette.chip.opacity(0.5) : Color.clear)
                            }
                            .buttonStyle(.plain)

                            DividerLine(palette: palette)
                                .padding(.leading, 18)
                        }
                    }
                }
            }
        }
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
        .preferredColorScheme(readerTheme.isDark ? .dark : .light)
    }

    // MARK: - Luồng đọc

    private func prepare() {
        library.markOpened(book.id)

        switch book.kind {
        case .epub:
            do {
                let parsed = try EpubParser.ensureBook(
                    epubURL: library.fileURL(for: book),
                    cacheDir: library.cacheDir(for: book)
                )
                epub = parsed
                if chapterIndex >= parsed.chapters.count {
                    chapterIndex = 0
                    initialScroll = 0
                }
                if parsed.chapters.count > 0 {
                    progress = min(1, (Double(chapterIndex) + scrollFraction) / Double(parsed.chapters.count))
                }
            } catch {
                loadError = error.localizedDescription
            }

        case .txt, .fb2:
            do {
                let cacheDirectory = library.cacheDir(for: book)
                let indexURL = cacheDirectory.appendingPathComponent("index.html")
                if !FileManager.default.fileExists(atPath: indexURL.path) {
                    _ = try TextBookBuilder.build(
                        from: library.fileURL(for: book),
                        kind: book.kind,
                        cacheDirectory: cacheDirectory,
                        fallbackTitle: book.title
                    )
                }
                let chapter = EpubChapter(id: 0, href: "index.html", url: indexURL, title: book.title)
                let metadata = EpubMetadata(
                    title: book.title,
                    author: book.author,
                    coverData: nil,
                    coverExtension: "jpg"
                )
                epub = EpubBook(
                    rootURL: cacheDirectory,
                    opfURL: indexURL,
                    metadata: metadata,
                    chapters: [chapter]
                )
                chapterIndex = 0
                progress = min(1, max(0, scrollFraction))
            } catch {
                loadError = error.localizedDescription
            }

        case .pdf:
            if totalPages <= 0 {
                totalPages = PDFDocument(url: library.fileURL(for: book))?.pageCount ?? 0
            }
            progress = Double(pageIndex + 1) / Double(max(totalPages, 1))

        case .cbz:
            do {
                comicPages = try library.comicPages(for: book)
                totalPages = comicPages.count
                if pageIndex >= totalPages {
                    pageIndex = 0
                }
                progress = Double(pageIndex + 1) / Double(max(totalPages, 1))
            } catch {
                loadError = error.localizedDescription
            }
        }
    }

    private func handleScroll(_ fraction: Double) {
        scrollFraction = fraction
        let count = Double(max(epub?.chapters.count ?? 1, 1))
        progress = min(1, max(0, (Double(chapterIndex) + fraction) / count))
        scheduleSave()
    }

    private func goToChapter(_ index: Int) {
        guard let epub else { return }
        let target = max(0, min(index, epub.chapters.count - 1))
        guard target != chapterIndex else { return }

        tts.stop()
        chapterIndex = target
        scrollFraction = 0
        initialScroll = 0
        chapterText = ""
        progress = Double(target) / Double(max(epub.chapters.count, 1))
        persistProgress()
    }

    private func scheduleSave() {
        saveWork?.cancel()
        let work = DispatchWorkItem {
            persistProgress()
        }
        saveWork = work
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.9, execute: work)
    }

    private func persistProgress() {
        if book.kind.usesWebReader {
            library.setProgress(
                bookID: book.id,
                progress: progress,
                chapterIndex: chapterIndex,
                scrollFraction: scrollFraction
            )
        } else {
            library.setProgress(
                bookID: book.id,
                progress: progress,
                pageIndex: pageIndex
            )
        }
    }

    private func toggleTTS() {
        if tts.isSpeaking {
            tts.stop()
            return
        }

        let text = currentText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty else { return }

        tts.speak(text, rate: settings.ttsRate, voiceID: settings.ttsVoiceID)
    }
}
