import SwiftUI
import UIKit

private enum LibraryFilter: String, CaseIterable, Identifiable {
    case all
    case reading
    case finished

    var id: String { rawValue }

    var title: String {
        switch self {
        case .all: return "Tất cả"
        case .reading: return "Đang đọc"
        case .finished: return "Đã xong"
        }
    }
}

private enum LibrarySort: String, CaseIterable, Identifiable {
    case recent
    case title
    case progress

    var id: String { rawValue }

    var title: String {
        switch self {
        case .recent: return "Mới thêm"
        case .title: return "Tên A–Z"
        case .progress: return "Tiến độ"
        }
    }
}

struct LibraryView: View {
    @EnvironmentObject private var library: LibraryStore
    @Environment(\.colorScheme) private var colorScheme

    var onOpen: (Book) -> Void
    var onImport: () -> Void
    var onSettings: () -> Void

    @State private var query = ""
    @State private var filter: LibraryFilter = .all
    @State private var sortMode: LibrarySort = .recent
    @State private var pendingDelete: Book?

    private var palette: PaperPalette { PaperPalette.make(colorScheme == .dark) }
    private var cellWidth: CGFloat {
        max(84, (UIScreen.main.bounds.width - 40 - 32) / 3)
    }

    private var filteredBooks: [Book] {
        var list = library.books

        switch filter {
        case .all:
            break
        case .reading:
            list = list.filter { !$0.finished }
        case .finished:
            list = list.filter(\.finished)
        }

        let text = query.trimmingCharacters(in: .whitespacesAndNewlines)
        if !text.isEmpty {
            list = list.filter {
                $0.title.localizedCaseInsensitiveContains(text) ||
                $0.author.localizedCaseInsensitiveContains(text)
            }
        }

        switch sortMode {
        case .recent:
            list.sort { $0.addedAt > $1.addedAt }
        case .title:
            list.sort { $0.title.localizedStandardCompare($1.title) == .orderedAscending }
        case .progress:
            list.sort { $0.progress > $1.progress }
        }

        return list
    }

    var body: some View {
        ScrollView(.vertical, showsIndicators: false) {
            VStack(alignment: .leading, spacing: 16) {
                header
                GlassSearchField(text: $query, placeholder: "Tìm theo tên sách hoặc tác giả", palette: palette)
                filterRow

                if library.books.isEmpty {
                    EmptyStateView(
                        systemImage: "books.vertical",
                        title: "Chưa có cuốn nào",
                        message: "Thêm EPUB, PDF, TXT, FB2 hoặc CBZ từ máy, hoặc tải sách miễn phí ở tab Khám phá.",
                        palette: palette,
                        actionTitle: "Thêm sách",
                        action: onImport
                    )
                    .padding(.top, 10)
                } else if filteredBooks.isEmpty {
                    Text("Không tìm thấy sách phù hợp.")
                        .font(.system(size: 13))
                        .foregroundColor(palette.inkMuted)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 40)
                } else {
                    LazyVGrid(
                        columns: Array(repeating: GridItem(.flexible(), spacing: 16, alignment: .top), count: 3),
                        spacing: 20
                    ) {
                        ForEach(filteredBooks) { book in
                            LibraryBookCell(
                                book: book,
                                coverURL: library.coverURL(for: book),
                                palette: palette,
                                width: cellWidth,
                                onOpen: { onOpen(book) },
                                onToggleFinished: {
                                    library.setFinished(book.id, finished: !book.finished)
                                },
                                onDelete: { pendingDelete = book }
                            )
                        }
                    }
                }
            }
            .padding(.horizontal, 20)
            .padding(.top, 8)
            .padding(.bottom, 168)
        }
        .alert(
            "Xoá sách?",
            isPresented: Binding(
                get: { pendingDelete != nil },
                set: { if !$0 { pendingDelete = nil } }
            )
        ) {
            Button("Xoá", role: .destructive) {
                if let book = pendingDelete {
                    library.delete(book)
                }
                pendingDelete = nil
            }
            Button("Huỷ", role: .cancel) {
                pendingDelete = nil
            }
        } message: {
            Text("File và tiến độ đọc của “\(pendingDelete?.title ?? "")” sẽ bị xoá khỏi máy.")
        }
    }

    private var header: some View {
        HStack(alignment: .center) {
            VStack(alignment: .leading, spacing: 3) {
                Text("Tủ sách")
                    .font(EditorialFont.serif(30, weight: .medium))
                    .foregroundColor(palette.ink)

                Text("\(library.books.count) cuốn · \(library.librarySizeDescription)")
                    .font(.system(size: 11.5, weight: .medium))
                    .foregroundColor(palette.inkMuted)
            }

            Spacer()

            HStack(spacing: 8) {
                GlassIconButton(systemName: "plus", palette: palette, size: 40) {
                    onImport()
                }
                GlassIconButton(systemName: "gearshape", palette: palette, size: 40) {
                    onSettings()
                }
            }
        }
    }

    private var filterRow: some View {
        HStack(spacing: 8) {
            ForEach(LibraryFilter.allCases) { item in
                GlassChip(
                    title: item.title,
                    selected: filter == item,
                    palette: palette
                ) {
                    withAnimation(.easeInOut(duration: 0.18)) {
                        filter = item
                    }
                }
            }

            Spacer(minLength: 4)

            Menu {
                ForEach(LibrarySort.allCases) { mode in
                    Button {
                        sortMode = mode
                    } label: {
                        if sortMode == mode {
                            Label(mode.title, systemImage: "checkmark")
                        } else {
                            Text(mode.title)
                        }
                    }
                }
            } label: {
                HStack(spacing: 5) {
                    Image(systemName: "arrow.up.arrow.down")
                        .font(.system(size: 10, weight: .semibold))
                    Text(sortMode.title)
                        .font(.system(size: 11, weight: .medium))
                }
                .foregroundColor(palette.inkMuted)
                .padding(.horizontal, 11)
                .frame(height: 32)
                .background(Capsule().fill(palette.chip.opacity(0.6)))
            }
        }
    }
}

private struct LibraryBookCell: View {
    let book: Book
    let coverURL: URL?
    let palette: PaperPalette
    let width: CGFloat
    let onOpen: () -> Void
    let onToggleFinished: () -> Void
    let onDelete: () -> Void

    var body: some View {
        Button {
            onOpen()
        } label: {
            VStack(alignment: .leading, spacing: 7) {
                BookCoverView(book: book, coverURL: coverURL, palette: palette, width: width)

                ThinProgress(value: book.progress, palette: palette, height: 2)

                Text(book.title)
                    .font(.system(size: 12, weight: .medium))
                    .foregroundColor(palette.ink)
                    .lineLimit(2)
                    .multilineTextAlignment(.leading)
                    .frame(width: width, alignment: .leading)

                HStack(spacing: 4) {
                    Text(book.cleanAuthor ?? book.kind.badge)
                        .font(.system(size: 10))
                        .foregroundColor(palette.inkMuted)
                        .lineLimit(1)

                    Spacer(minLength: 0)

                    if book.finished {
                        Image(systemName: "checkmark.circle.fill")
                            .font(.system(size: 10))
                            .foregroundColor(palette.inkMuted)
                    }
                }
                .frame(width: width)
            }
        }
        .buttonStyle(.plain)
        .contextMenu {
            Button {
                onOpen()
            } label: {
                Label("Đọc", systemImage: "book")
            }

            Button {
                onToggleFinished()
            } label: {
                Label(
                    book.finished ? "Đánh dấu chưa đọc" : "Đánh dấu đã đọc",
                    systemImage: book.finished ? "arrow.uturn.backward" : "checkmark.circle"
                )
            }

            Button(role: .destructive) {
                onDelete()
            } label: {
                Label("Xoá", systemImage: "trash")
            }
        }
    }
}
