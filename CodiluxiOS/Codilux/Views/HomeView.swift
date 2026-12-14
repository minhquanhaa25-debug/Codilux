import SwiftUI

struct HomeView: View {
    @EnvironmentObject private var library: LibraryStore
    @Environment(\.colorScheme) private var colorScheme

    var onOpen: (Book) -> Void
    var onImport: () -> Void
    var onSettings: () -> Void
    var onDiscover: () -> Void

    private var palette: PaperPalette { PaperPalette.make(colorScheme == .dark) }
    private var reading: Book? { library.readingBooks.first }

    var body: some View {
        ScrollView(.vertical, showsIndicators: false) {
            VStack(alignment: .leading, spacing: 22) {
                header

                if let reading {
                    readingHero(reading)
                } else {
                    onboarding
                }

                statsRow

                if !library.recentBooks.isEmpty {
                    recentSection
                }

                discoverPromo
            }
            .padding(.horizontal, 20)
            .padding(.top, 8)
            .padding(.bottom, 168)
        }
    }

    private var header: some View {
        HStack(alignment: .center) {
            VStack(alignment: .leading, spacing: 3) {
                Text("Codilux")
                    .font(EditorialFont.serif(34, weight: .medium))
                    .foregroundColor(palette.ink)

                Text(Date().shortVietnamese)
                    .font(.system(size: 12, weight: .medium))
                    .foregroundColor(palette.inkMuted)
            }

            Spacer()

            GlassIconButton(systemName: "gearshape", palette: palette) {
                onSettings()
            }
        }
    }

    private func readingHero(_ book: Book) -> some View {
        Button {
            onOpen(book)
        } label: {
            VStack(alignment: .leading, spacing: 14) {
                HStack {
                    SectionEyebrow(text: "Đang đọc", palette: palette)
                    Spacer()
                    StatusBadge(text: "\(book.progressPercent)%", palette: palette)
                }

                HStack(alignment: .top, spacing: 14) {
                    BookCoverView(
                        book: book,
                        coverURL: library.coverURL(for: book),
                        palette: palette,
                        width: 82
                    )

                    VStack(alignment: .leading, spacing: 6) {
                        Text(book.title)
                            .font(EditorialFont.serif(19, weight: .medium))
                            .foregroundColor(palette.ink)
                            .lineLimit(2)
                            .multilineTextAlignment(.leading)

                        if let author = book.cleanAuthor {
                            Text(author)
                                .font(.system(size: 12))
                                .foregroundColor(palette.inkMuted)
                                .lineLimit(1)
                        }

                        Spacer(minLength: 4)

                        ThinProgress(value: book.progress, palette: palette, height: 3)

                        HStack {
                            Text(book.kind.usesWebReader ? "Chương \(book.chapterIndex + 1)" : "Trang \(book.pageIndex + 1)")
                                .font(.system(size: 10.5))
                                .foregroundColor(palette.inkMuted)

                            Spacer()

                            HStack(spacing: 5) {
                                Text("Đọc tiếp")
                                Image(systemName: "arrow.right")
                            }
                            .font(.system(size: 11.5, weight: .semibold))
                            .foregroundColor(palette.ink)
                        }
                    }
                    .frame(height: 123, alignment: .topLeading)
                }
            }
            .padding(16)
            .glassSurface(radius: 24, dark: palette.isDark)
        }
        .buttonStyle(PressableButtonStyle())
    }

    private var onboarding: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 14) {
                MeoMucMascotView(size: 78)

                VStack(alignment: .leading, spacing: 5) {
                    Text("Tủ sách đang trống")
                        .font(EditorialFont.serif(19, weight: .medium))
                        .foregroundColor(palette.ink)

                    Text("Thêm EPUB, PDF, TXT, FB2 hoặc CBZ, hoặc tải sách miễn phí từ các nguồn mở.")
                        .font(.system(size: 12.5))
                        .foregroundColor(palette.inkMuted)
                        .lineSpacing(2)
                }
            }

            HStack(spacing: 10) {
                InkButton(title: "Thêm sách", palette: palette, systemImage: "plus") {
                    onImport()
                }

                Button {
                    onDiscover()
                } label: {
                    Text("Khám phá")
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundColor(palette.ink)
                        .padding(.horizontal, 18)
                        .frame(height: 46)
                        .background(Capsule().fill(palette.chip.opacity(0.75)))
                }
                .buttonStyle(PressableButtonStyle())
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .glassSurface(radius: 24, dark: palette.isDark)
    }

    private var statsRow: some View {
        HStack(spacing: 10) {
            StatCard(
                value: "\(library.books.count)",
                label: "Trong tủ",
                palette: palette,
                systemImage: "books.vertical"
            )
            StatCard(
                value: "\(library.books.filter { !$0.finished && $0.progress > 0.001 }.count)",
                label: "Đang đọc",
                palette: palette,
                systemImage: "book"
            )
            StatCard(
                value: "\(library.books.filter(\.finished).count)",
                label: "Đã xong",
                palette: palette,
                systemImage: "checkmark.seal"
            )
        }
    }

    private var recentSection: some View {
        VStack(alignment: .leading, spacing: 12) {
            SectionHeader(title: "Gần đây", palette: palette)

            ScrollView(.horizontal, showsIndicators: false) {
                HStack(alignment: .top, spacing: 14) {
                    ForEach(library.recentBooks.prefix(10)) { book in
                        Button {
                            onOpen(book)
                        } label: {
                            VStack(alignment: .leading, spacing: 7) {
                                BookCoverView(
                                    book: book,
                                    coverURL: library.coverURL(for: book),
                                    palette: palette,
                                    width: 92
                                )

                                Text(book.title)
                                    .font(.system(size: 11.5, weight: .medium))
                                    .foregroundColor(palette.ink)
                                    .lineLimit(2)
                                    .multilineTextAlignment(.leading)
                                    .frame(width: 92, alignment: .leading)
                            }
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.vertical, 2)
            }
        }
    }

    private var discoverPromo: some View {
        Button {
            onDiscover()
        } label: {
            HStack(spacing: 14) {
                VStack(alignment: .leading, spacing: 5) {
                    SectionEyebrow(text: "Kho sách & diễn đàn", palette: palette)
                    Text("Khám phá kho sách miễn phí")
                        .font(EditorialFont.serif(18, weight: .medium))
                        .foregroundColor(palette.ink)
                    Text("Hơn 70.000 đầu sách từ Gutenberg, Open Library, Internet Archive, Standard Ebooks, OpenStax, Wikisource và diễn đàn TVE-4U.")
                        .font(.system(size: 11.5))
                        .foregroundColor(palette.inkMuted)
                        .lineSpacing(2)
                }

                Spacer(minLength: 0)

                ZStack {
                    Circle()
                        .fill(palette.chip.opacity(0.8))
                        .frame(width: 44, height: 44)
                    Image(systemName: "sparkles")
                        .font(.system(size: 17, weight: .medium))
                        .foregroundColor(palette.ink)
                }
            }
            .padding(16)
            .glassSurface(radius: 22, dark: palette.isDark, elevated: false)
        }
        .buttonStyle(PressableButtonStyle())
    }
}
