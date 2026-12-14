import SwiftUI

struct DiscoverView: View {
    @EnvironmentObject private var library: LibraryStore
    @Environment(\.colorScheme) private var colorScheme

    var onOpen: (Book) -> Void

    @State private var query = ""
    @State private var results: [GutendexBook] = []
    @State private var loading = false
    @State private var hasSearched = false
    @State private var errorText: String?
    @State private var downloadingID: Int?

    private var palette: PaperPalette { PaperPalette.make(colorScheme == .dark) }

    private let suggestions = ["Kiếm hiệp", "Triết học", "Thiếu nhi", "Kinh điển", "Khoa học"]

    var body: some View {
        ScrollView(.vertical, showsIndicators: false) {
            VStack(alignment: .leading, spacing: 16) {
                header
                GlassSearchField(
                    text: $query,
                    placeholder: "Tìm sách trên Project Gutenberg",
                    palette: palette,
                    onSubmit: { runSearch() }
                )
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

            Text("Sách công cộng miễn phí · Project Gutenberg")
                .font(.system(size: 11.5, weight: .medium))
                .foregroundColor(palette.inkMuted)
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
                    message: "Thử từ khoá khác, hoặc tìm bằng tiếng Anh để có nhiều sách hơn.",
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

                    Text("Gõ tên sách hoặc tác giả ở trên. Codilux sẽ tải EPUB về tủ sách, không cần tài khoản.")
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

            HStack(spacing: 6) {
                Image(systemName: "globe.asia.australia")
                    .font(.system(size: 11))
                Text("Nguồn: gutendex.com · Hơn 70.000 đầu sách")
                    .font(.system(size: 10.5))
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
            Text("Đang tìm trên Project Gutenberg…")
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
                SectionEyebrow(text: "\(results.count) kết quả", palette: palette)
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
                    coverURL: GutendexClient.coverURL(for: item),
                    palette: palette,
                    isDownloading: downloadingID == item.id
                ) {
                    download(item)
                }
            }
        }
    }

    private func runSearch(_ text: String? = nil) {
        let value = (text ?? query).trimmingCharacters(in: .whitespacesAndNewlines)
        guard !value.isEmpty, !loading else { return }

        query = value
        hasSearched = true
        loading = true
        errorText = nil
        results = []

        Task { @MainActor in
            do {
                results = try await GutendexClient.search(value)
            } catch {
                errorText = error.localizedDescription
            }
            loading = false
        }
    }

    private func download(_ item: GutendexBook) {
        guard downloadingID == nil else { return }
        guard let url = GutendexClient.epubURL(for: item) else {
            errorText = "Sách này không có bản EPUB. Thử một kết quả khác nhé."
            return
        }

        downloadingID = item.id
        errorText = nil

        Task { @MainActor in
            do {
                let temp = try await GutendexClient.download(url)
                let imported = try library.importBook(from: temp)
                try? FileManager.default.removeItem(at: temp)
                downloadingID = nil
                onOpen(imported)
            } catch {
                downloadingID = nil
                errorText = error.localizedDescription
            }
        }
    }
}

private struct DiscoverBookRow: View {
    let book: GutendexBook
    let coverURL: URL?
    let palette: PaperPalette
    let isDownloading: Bool
    let onTap: () -> Void

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            AsyncImage(url: coverURL) { phase in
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

                Text(book.authorLine)
                    .font(.system(size: 11))
                    .foregroundColor(palette.inkMuted)
                    .lineLimit(1)

                HStack(spacing: 6) {
                    StatusBadge(text: "EPUB", palette: palette)
                    Text(book.languageLine)
                        .font(.system(size: 9.5, weight: .medium))
                        .foregroundColor(palette.inkMuted)
                    if let count = book.downloadCount {
                        Text("· \(count) lượt tải")
                            .font(.system(size: 9.5))
                            .foregroundColor(palette.inkMuted)
                    }
                }
                .padding(.top, 2)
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
                    Image(systemName: "arrow.down")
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
