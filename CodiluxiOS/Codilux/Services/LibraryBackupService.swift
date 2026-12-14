import Foundation
import ZIPFoundation

enum LibraryBackupError: LocalizedError {
    case emptyLibrary
    case cannotCreateArchive
    case invalidArchive
    case missingLibraryData

    var errorDescription: String? {
        switch self {
        case .emptyLibrary: return "Thư viện chưa có sách nào để sao lưu."
        case .cannotCreateArchive: return "Không tạo được tệp sao lưu."
        case .invalidArchive: return "Tệp ZIP không phải bản sao lưu Codilux hợp lệ."
        case .missingLibraryData: return "Bản sao lưu thiếu dữ liệu thư viện."
        }
    }
}

struct LibraryBackupResult {
    let books: [Book]
    let skipped: Int
}

enum LibraryBackupService {
    /// Tạo một tệp ZIP gồm library.json, toàn bộ sách và ảnh bìa.
    static func createBackup(books: [Book], booksURL: URL, coversURL: URL) throws -> URL {
        guard !books.isEmpty else { throw LibraryBackupError.emptyLibrary }

        let fm = FileManager.default
        let archiveURL = fm.temporaryDirectory
            .appendingPathComponent("Codilux-\(stamp()).zip")
        if fm.fileExists(atPath: archiveURL.path) {
            try? fm.removeItem(at: archiveURL)
        }

        let archive: Archive
        do {
            archive = try Archive(url: archiveURL, accessMode: .create)
        } catch {
            throw LibraryBackupError.cannotCreateArchive
        }

        let encoder = JSONEncoder()
        encoder.dateEncodingStrategy = .iso8601
        encoder.outputFormatting = [.prettyPrinted, .sortedKeys]
        let data = try encoder.encode(books)
        try archive.addEntry(
            with: "library.json",
            type: .file,
            uncompressedSize: Int64(data.count),
            compressionMethod: .deflate,
            provider: { position, size in
                let start = Int(position)
                let end = min(start + size, data.count)
                guard start < end else { return Data() }
                return data.subdata(in: start..<end)
            }
        )

        for book in books {
            let file = booksURL.appendingPathComponent(book.fileName)
            if fm.fileExists(atPath: file.path) {
                try archive.addEntry(
                    with: "Books/\(book.fileName)",
                    relativeTo: booksURL.deletingLastPathComponent(),
                    compressionMethod: .deflate
                )
            }

            if let coverName = book.coverFileName {
                let cover = coversURL.appendingPathComponent(coverName)
                if fm.fileExists(atPath: cover.path) {
                    try archive.addEntry(
                        with: "Covers/\(coverName)",
                        relativeTo: coversURL.deletingLastPathComponent(),
                        compressionMethod: .deflate
                    )
                }
            }
        }

        return archiveURL
    }

    /// Giải nén bản sao lưu và chép sách vào thư viện hiện tại.
    /// Trả về danh sách sách đã chép để tầng giao diện gộp vào LibraryStore.
    static func restoreBackup(from archiveURL: URL, booksURL: URL, coversURL: URL) throws -> LibraryBackupResult {
        let fm = FileManager.default
        let work = fm.temporaryDirectory
            .appendingPathComponent("CodiluxRestore-\(UUID().uuidString)", isDirectory: true)
        try fm.createDirectory(at: work, withIntermediateDirectories: true)
        defer { try? fm.removeItem(at: work) }

        let archive: Archive
        do {
            archive = try Archive(url: archiveURL, accessMode: .read)
        } catch {
            throw LibraryBackupError.invalidArchive
        }

        for entry in archive {
            guard entry.type == .file else { continue }
            let path = entry.path.replacingOccurrences(of: "\\", with: "/")
            guard !path.isEmpty, !path.hasPrefix("/") else { continue }
            guard !path.split(separator: "/").contains("..") else { continue }

            let destination = work.appendingPathComponent(path)
            try fm.createDirectory(
                at: destination.deletingLastPathComponent(),
                withIntermediateDirectories: true
            )
            _ = try archive.extract(entry, to: destination)
        }

        let libraryFile = work.appendingPathComponent("library.json")
        guard let data = try? Data(contentsOf: libraryFile) else {
            throw LibraryBackupError.missingLibraryData
        }

        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        guard let incoming = try? decoder.decode([Book].self, from: data) else {
            throw LibraryBackupError.invalidArchive
        }

        var restored: [Book] = []
        var skipped = 0

        for book in incoming {
            let source = work.appendingPathComponent("Books/\(book.fileName)")
            guard fm.fileExists(atPath: source.path) else {
                skipped += 1
                continue
            }

            do {
                let destination = booksURL.appendingPathComponent(book.fileName)
                if fm.fileExists(atPath: destination.path) {
                    try fm.removeItem(at: destination)
                }
                try fm.copyItem(at: source, to: destination)

                if let coverName = book.coverFileName {
                    let coverSource = work.appendingPathComponent("Covers/\(coverName)")
                    if fm.fileExists(atPath: coverSource.path) {
                        let coverDestination = coversURL.appendingPathComponent(coverName)
                        if fm.fileExists(atPath: coverDestination.path) {
                            try? fm.removeItem(at: coverDestination)
                        }
                        try? fm.copyItem(at: coverSource, to: coverDestination)
                    }
                }
                restored.append(book)
            } catch {
                skipped += 1
            }
        }

        return LibraryBackupResult(books: restored, skipped: skipped)
    }

    private static func stamp() -> String {
        let formatter = DateFormatter()
        formatter.dateFormat = "yyyyMMdd-HHmmss"
        return formatter.string(from: Date())
    }
}
