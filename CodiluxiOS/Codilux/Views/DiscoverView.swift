import SwiftUI

struct DiscoverView: View {
    @EnvironmentObject private var library: LibraryStore
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.openURL) private var openURL

    var onOpen: (Book) -> Void

    @State private var query = ""
    @State private var source: OnlineSource = .gutenberg
    @State private var results: [OnlineBook] = []
    @State private var loading = false
    @State private var hasSearched = false
    @State private var errorText: String?
    @State private var downloadingID: String?

    private var palette: PaperPalette { PaperPalette.make(colorScheme == .dark) }

    private let suggestions = ["Kiếm hiệp", "Triết học", "Thiếu nhi", "Giáo trình", "Văn học Việt"]

    var body: some View {
        ScrollView(.vertical, showsIndicators: false) {
            VStack(alignment: .leading, spacing: 16) {
                header
                GlassSearchField(
                    text: $query,
                    placeholder: "Tìm sách theo tên hoặc tác giả",
                    palette: palette,
                    onSubmit: { runSearch() }
                )
                sourceRow
                content
            }
            .padding(.horizontal, 20)
            .padding(.top, 8)
            .padding(.bottom, 168)
        }
    }

    private var header: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text("Khám phá")
                .font(EditorialFont.serif(30, weight: .medium))
                .foregroundColor(palette.ink)

            Text("Sách công cộng miễn phí · nhiều nguồn mở")
                .font(.system(size: 11.5, weight: .medium))
                .foregroundColor(palette.inkMuted)
        }
    }

    private var sourceRow: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(OnlineSource.searchSources) { item in
                    Button {
                        guard source != item else { return }
                        source = item
                        if hasSearched,
                           !query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                            runSearch(for: item)
                        }
                    } label: {
                        HStack(spacing: 5) {
                            Image(systemName: item.systemImage)
                                .font(.system(size: 10, weight: .semibold))
                            Text(item.title)
                                .font(.system(size: 11.5, weight: source == item ? .semibold : .medium))
                        }
                        .foregroundColor(source == item ? palette.onAccent : palette.ink)
                        .padding(.horizontal, 12)
                        .frame(height: 32)
                        .background(
                            Capsule().fill(source == item ? palette.accent : palette.chip.opacity(0.68))
                        )
                    }
                    .buttonStyle(PressableButtonStyle())
                }
            }
        }
    }

    @ViewBuilder
    private var content: some View {
        if loading {
            loadingCard
        } else if let errorText {
            errorCard(errorText)
        } else if hasSearched {
            if results.isEmpty {
                EmptyStateView(
                    systemImage: "magnifyingglass",
                    title: "Không có kết quả",
                    message: "Thử từ khoá khác, hoặc đổi nguồn sách ở trên. Tìm bằng tiếng Anh thường có nhiều kết quả hơn.",
                    palette: palette
                )
            } else {
                resultsList
            }
        } else {
            hero
        }
    }

    private var hero: some View {
        VStack(alignment: .leading, spacing: 16) {
            HStack(spacing: 14) {
                MeoMucMascotView(size: 88)

                VStack(alignment: .leading, spacing: 5) {
                    Text("Tìm sách để đọc ngay")
                        .font(EditorialFont.serif(19, weight: .medium))
                        .foregroundColor(palette.ink)

                    Text("Chọn nguồn rồi gõ tên sách hoặc tác giả. Codilux tải EPUB/PDF về tủ sách, không cần tài khoản.")
                        .font(.system(size: 12.5))
                        .foregroundColor(palette.inkMuted)
                        .lineSpacing(2)
                }
            }

            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(suggestions, id: \.self) { suggestion in
                        GlassChip(title: suggestion, selected: false, palette: palette) {
                            query = suggestion
                            runSearch()
                        }
                    }
                }
            }

            VStack(alignment: .leading, spacing: 5) {
                HStack(spacing: 6) {
                    Image(systemName: "globe.asia.australia")
                        .font(.system(size: 11))
                    Text("Gutenberg · Open Library · Internet Archive · Standard Ebooks · OpenStax · Wikisource · TVE-4U")
                        .font(.system(size: 10.5))
                }
                Text("Sách công cộng tải trực tiếp từ các kho mở. TVE-4U là diễn đàn sách tiếng Việt: kết quả sẽ mở trang chủ đề để bạn đăng nhập và tải, sau đó nhập lại vào Codilux.")
                    .font(.system(size: 10))
                    .lineSpacing(2)
            }
            .foregroundColor(palette.inkMuted)
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .glassSurface(radius: 24, dark: palette.isDark)
    }

    private var loadingCard: some View {
        VStack(spacing: 14) {
            ProgressView()
                .tint(palette.ink)
            Text("Đang tìm trên \(source.title)…")
                .font(.system(size: 12.5))
                .foregroundColor(palette.inkMuted)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 44)
    }

    private func errorCard(_ message: String) -> some View {
        VStack(spacing: 12) {
            Image(systemName: "wifi.exclamationmark")
                .font(.system(size: 24, weight: .light))
                .foregroundColor(palette.inkMuted)

            Text(message)
                .font(.system(size: 12.5))
                .foregroundColor(palette.ink)
                .multilineTextAlignment(.center)
                .lineSpacing(2)

            InkButton(title: "Thử lại", palette: palette, systemImage: "arrow.clockwise") {
                runSearch()
            }
        }
        .frame(maxWidth: .infinity)
        .padding(20)
        .glassSurface(radius: 22, dark: palette.isDark, elevated: false)
    }

    private var resultsList: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                SectionEyebrow(text: "\(results.count) kết quả · \(source.title)", palette: palette)
                Spacer()
                if downloadingID != nil {
                    HStack(spacing: 6) {
                        LoadingDots(palette: palette)
                        Text("Đang tải…")
                            .font(.system(size: 10.5))
                            .foregroundColor(palette.inkMuted)
                    }
                }
            }

            ForEach(results) { item in
                DiscoverBookRow(
                    book: item,
                    palette: palette,
                    isDownloading: downloadingID == item.id
                ) {
                    download(item)
                }
                .disabled(downloadingID != nil)
            }
        }
    }

    private func runSearch(for targetSource: OnlineSource? = nil) {
        let target = targetSource ?? source
        let value = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !value.isEmpty, !loading else { return }

        source = target
        query = value
        hasSearched = true
        loading = true
        errorText = nil
        results = []

        Task { @MainActor in
            do {
                results = try await OnlineCatalog.search(value, source: target)
            } catch {
                errorText = error.localizedDescription
            }
            loading = false
        }
    }

    private func download(_ item: OnlineBook) {
        guard downloadingID == nil else { return }

        if item.needsExternalOpen, let web = item.webURL {
            openURL(web)
            return
        }

        downloadingID = item.id
        errorText = nil

        Task { @MainActor in
            do {
                let temp = try await OnlineCatalog.download(item)
                let imported = try library.importBook(from: temp)
                try? FileManager.default.removeItem(at: temp)
                downloadingID = nil
                onOpen(imported)
            } catch {
                downloadingID = nil
                if let web = item.webURL {
                    openURL(web)
                } else {
                    errorText = error.localizedDescription
                }
            }
        }
    }
}

private struct DiscoverBookRow: View {
    let book: OnlineBook
    let palette: PaperPalette
    let isDownloading: Bool
    let onTap: () -> Void

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            AsyncImage(url: book.coverURL) { phase in
                switch phase {
                case .success(let image):
                    image
                        .resizable()
                        .aspectRatio(contentMode: .fill)
                default:
                    ZStack {
                        Rectangle().fill(palette.chip)
                        Image(systemName: "book.closed")
                            .font(.system(size: 18))
                            .foregroundColor(palette.inkMuted)
                    }
                }
            }
            .frame(width: 54, height: 80)
            .clipShape(RoundedRectangle(cornerRadius: 6, style: .continuous))
            .overlay {
                RoundedRectangle(cornerRadius: 6, style: .continuous)
                    .strokeBorder(palette.ink.opacity(0.08), lineWidth: 0.75)
            }

            VStack(alignment: .leading, spacing: 4) {
                Text(book.title)
                    .font(.system(size: 14.5, weight: .medium, design: .serif))
                    .foregroundColor(palette.ink)
                    .lineLimit(2)

                Text(book.author)
                    .font(.system(size: 11))
                    .foregroundColor(palette.inkMuted)
                    .lineLimit(1)

                HStack(spacing: 6) {
                    StatusBadge(text: book.formatBadge, palette: palette)
                    Text(book.source.title)
                        .font(.system(size: 9.5, weight: .semibold))
                        .foregroundColor(palette.inkMuted)
                    if !book.language.isEmpty {
                        Text("· \(book.language)")
                            .font(.system(size: 9.5, weight: .medium))
                            .foregroundColor(palette.inkMuted)
                    }
                }
                .padding(.top, 2)

                if let detail = book.detail, !detail.isEmpty {
                    Text(detail)
                        .font(.system(size: 9.5))
                        .foregroundColor(palette.inkMuted)
                        .lineLimit(1)
                }
            }

            Spacer(minLength: 0)

            ZStack {
                Circle()
                    .fill(palette.chip.opacity(0.85))
                    .frame(width: 38, height: 38)

                if isDownloading {
                    ProgressView()
                        .scaleEffect(0.62)
                        .tint(palette.ink)
                } else {
                    Image(systemName: book.needsExternalOpen ? "safari" : "arrow.down")
                        .font(.system(size: 13, weight: .bold))
                        .foregroundColor(palette.ink)
                }
            }
            .padding(.top, 22)
        }
        .padding(12)
        .glassSurface(radius: 18, dark: palette.isDark, elevated: false)
        .contentShape(Rectangle())
        .onTapGesture(perform: onTap)
    }
}
