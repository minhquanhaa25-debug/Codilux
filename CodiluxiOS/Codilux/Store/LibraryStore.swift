import Foundation
import UIKit
import PDFKit

enum LibraryImportError: LocalizedError {
    case unsupported
    case copyFailed

    var errorDescription: String? {
        switch self {
        case .unsupported: return "Chỉ hỗ trợ EPUB, PDF, TXT, FB2 hoặc CBZ."
        case .copyFailed: return "Không sao chép được file vào thư viện."
        }
    }
}

final class LibraryStore: ObservableObject {
    @Published private(set) var books: [Book] = []

    private let fm = FileManager.default
    let documentsURL: URL
    let booksURL: URL
    let coversURL: URL
    let cacheRoot: URL
    private let libraryFile: URL
    private var saveWorkItem: DispatchWorkItem?

    init() {
        let documents = fm.urls(for: .documentDirectory, in: .userDomainMask)[0]
        let caches = fm.urls(for: .cachesDirectory, in: .userDomainMask)[0]

        documentsURL = documents
        booksURL = documents.appendingPathComponent("Books", isDirectory: true)
        coversURL = documents.appendingPathComponent("Covers", isDirectory: true)
        cacheRoot = caches.appendingPathComponent("Epub", isDirectory: true)
        libraryFile = documents.appendingPathComponent("library.json")

        for directory in [booksURL, coversURL, cacheRoot] {
            try? fm.createDirectory(at: directory, withIntermediateDirectories: true)
        }

        load()
    }

    // MARK: - Đọc / lưu

    private func load() {
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        guard let data = try? Data(contentsOf: libraryFile),
              let decoded = try? decoder.decode([Book].self, from: data) else {
            books = []
            return
        }
        books = decoded
            .filter { fm.fileExists(atPath: fileURL(for: $0).path) }
            .sorted { $0.addedAt > $1.addedAt }
    }

    private func saveNow() {
        let encoder = JSONEncoder()
        encoder.dateEncodingStrategy = .iso8601
        encoder.outputFormatting = [.prettyPrinted, .sortedKeys]
        guard let data = try? encoder.encode(books) else { return }
        try? data.write(to: libraryFile, options: .atomic)
    }

    private func scheduleSave() {
        saveWorkItem?.cancel()
        let item = DispatchWorkItem { [weak self] in
            self?.saveNow()
        }
        saveWorkItem = item
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.8, execute: item)
    }

    // MARK: - Đường dẫn

    func fileURL(for book: Book) -> URL {
        booksURL.appendingPathComponent(book.fileName)
    }

    func coverURL(for book: Book) -> URL? {
        guard let name = book.coverFileName else { return nil }
        let url = coversURL.appendingPathComponent(name)
        return fm.fileExists(atPath: url.path) ? url : nil
    }

    func cacheDir(for book: Book) -> URL {
        cacheRoot.appendingPathComponent(book.id.uuidString, isDirectory: true)
    }

    func comicPages(for book: Book) throws -> [URL] {
        let directory = cacheDir(for: book)
        let pagesDirectory = directory.appendingPathComponent("Pages", isDirectory: true)
        let existing = ComicParser.pageURLs(in: pagesDirectory)
        if !existing.isEmpty { return existing }
        return try ComicParser.extract(cbzURL: fileURL(for: book), to: directory)
    }

    // MARK: - Nhập sách

    func importBook(from url: URL) throws -> Book {
        let access = url.startAccessingSecurityScopedResource()
        defer {
            if access { url.stopAccessingSecurityScopedResource() }
        }

        let ext = url.pathExtension.lowercased()
        guard ["epub", "pdf", "txt", "fb2", "cbz"].contains(ext) else {
            throw LibraryImportError.unsupported
        }

        let id = UUID()
        let fileName = "\(id.uuidString).\(ext)"
        let destination = booksURL.appendingPathComponent(fileName)
        let cacheDirectory = cacheRoot.appendingPathComponent(id.uuidString, isDirectory: true)

        do {
            if fm.fileExists(atPath: destination.path) {
                try? fm.removeItem(at: destination)
            }
            try fm.copyItem(at: url, to: destination)
        } catch {
            throw LibraryImportError.copyFailed
        }

        do {
            let book: Book
            let fallbackTitle = url.deletingPathExtension().lastPathComponent

            switch ext {
            case "epub":
                let parsed = try EpubParser.extractAndParse(epubURL: destination, to: cacheDirectory)

                var coverFileName: String?
                if let coverData = parsed.metadata.coverData {
                    let name = "\(id.uuidString).\(parsed.metadata.coverExtension)"
                    if (try? coverData.write(to: coversURL.appendingPathComponent(name))) != nil {
                        coverFileName = name
                    }
                }

                book = Book(
                    id: id,
                    title: parsed.metadata.title,
                    author: parsed.metadata.author,
                    kind: .epub,
                    fileName: fileName,
                    coverFileName: coverFileName,
                    totalPages: parsed.chapters.count
                )

            case "pdf":
                let document = PDFDocument(url: destination)
                let pageCount = document?.pageCount ?? 0

                var coverFileName: String?
                if let firstPage = document?.page(at: 0) {
                    let image = firstPage.thumbnail(of: CGSize(width: 600, height: 900), for: .mediaBox)
                    if let data = image.jpegData(compressionQuality: 0.86) {
                        let name = "\(id.uuidString).jpg"
                        if (try? data.write(to: coversURL.appendingPathComponent(name))) != nil {
                            coverFileName = name
                        }
                    }
                }

                book = Book(
                    id: id,
                    title: fallbackTitle,
                    author: "Không rõ",
                    kind: .pdf,
                    fileName: fileName,
                    coverFileName: coverFileName,
                    totalPages: pageCount
                )

            case "txt", "fb2":
                let kind: BookKind = ext == "txt" ? .txt : .fb2
                let info = try TextBookBuilder.build(
                    from: destination,
                    kind: kind,
                    cacheDirectory: cacheDirectory,
                    fallbackTitle: fallbackTitle
                )

                book = Book(
                    id: id,
                    title: info.title,
                    author: info.author,
                    kind: kind,
                    fileName: fileName,
                    coverFileName: nil,
                    totalPages: 1
                )

            case "cbz":
                let pages = try ComicParser.extract(cbzURL: destination, to: cacheDirectory)

                var coverFileName: String?
                if let first = pages.first,
                   let data = try? Data(contentsOf: first),
                   !data.isEmpty {
                    let coverExt = first.pathExtension.lowercased()
                    let name = "\(id.uuidString).\(coverExt.isEmpty ? "jpg" : coverExt)"
                    if (try? data.write(to: coversURL.appendingPathComponent(name))) != nil {
                        coverFileName = name
                    }
                }

                book = Book(
                    id: id,
                    title: fallbackTitle,
                    author: "Không rõ",
                    kind: .cbz,
                    fileName: fileName,
                    coverFileName: coverFileName,
                    totalPages: pages.count
                )

            default:
                throw LibraryImportError.unsupported
            }

            books.insert(book, at: 0)
            saveNow()
            return book
        } catch {
            try? fm.removeItem(at: destination)
            try? fm.removeItem(at: cacheDirectory)
            throw error
        }
    }

    // MARK: - Cập nhật

    func markOpened(_ bookID: UUID) {
        guard let index = books.firstIndex(where: { $0.id == bookID }) else { return }
        books[index].lastOpened = Date()
        scheduleSave()
    }

    func setProgress(
        bookID: UUID,
        progress: Double,
        chapterIndex: Int? = nil,
        pageIndex: Int? = nil,
        scrollFraction: Double? = nil,
        finished: Bool? = nil
    ) {
        guard let index = books.firstIndex(where: { $0.id == bookID }) else { return }
        let clamped = max(0, min(1, progress))
        books[index].progress = clamped
        if let chapterIndex {
            books[index].chapterIndex = max(0, chapterIndex)
        }
        if let pageIndex {
            books[index].pageIndex = max(0, pageIndex)
        }
        if let scrollFraction {
            books[index].scrollFraction = max(0, min(1, scrollFraction))
        }
        if let finished {
            books[index].finished = finished
        } else if clamped >= 0.995 {
            books[index].finished = true
        }
        books[index].lastOpened = Date()
        scheduleSave()
    }

    func setFinished(_ bookID: UUID, finished: Bool) {
        guard let index = books.firstIndex(where: { $0.id == bookID }) else { return }
        books[index].finished = finished
        if finished { books[index].progress = 1 }
        scheduleSave()
    }

    func delete(_ book: Book) {
        try? fm.removeItem(at: fileURL(for: book))
        if let cover = coverURL(for: book) {
            try? fm.removeItem(at: cover)
        }
        try? fm.removeItem(at: cacheDir(for: book))
        books.removeAll { $0.id == book.id }
        saveNow()
    }

    /// Gộp sách khôi phục từ bản sao lưu. Sách trùng id thì bản sao lưu thắng.
    func mergeRestored(_ incoming: [Book]) {
        guard !incoming.isEmpty else { return }

        var byID: [UUID: Book] = [:]
        for book in books { byID[book.id] = book }
        for book in incoming { byID[book.id] = book }

        books = byID.values.sorted { $0.addedAt > $1.addedAt }
        saveNow()
    }

    // MARK: - Thống kê

    var readingBooks: [Book] {
        books.filter { !$0.finished && $0.progress > 0.001 }
            .sorted { ($0.lastOpened ?? .distantPast) > ($1.lastOpened ?? .distantPast) }
    }

    var recentBooks: [Book] {
        books.sorted { $0.addedAt > $1.addedAt }
    }

    var librarySizeDescription: String {
        var bytes: Int64 = 0
        for book in books {
            if let attributes = try? fm.attributesOfItem(atPath: fileURL(for: book).path),
               let size = attributes[.size] as? NSNumber {
                bytes += size.int64Value
            }
        }
        let formatter = ByteCountFormatter()
        formatter.countStyle = .file
        return formatter.string(fromByteCount: bytes)
    }
}
