import Foundation
import ZIPFoundation

enum ComicParserError: LocalizedError {
    case unreadableArchive
    case emptyComic

    var errorDescription: String? {
        switch self {
        case .unreadableArchive: return "Không mở được file CBZ."
        case .emptyComic: return "File CBZ không có trang ảnh nào."
        }
    }
}

enum ComicParser {
    static let imageExtensions: Set<String> = ["jpg", "jpeg", "png", "gif", "webp", "heic"]

    static func extract(cbzURL: URL, to cacheDir: URL) throws -> [URL] {
        let fm = FileManager.default
        let pagesDir = cacheDir.appendingPathComponent("Pages", isDirectory: true)

        if fm.fileExists(atPath: pagesDir.path) {
            let existing = pageURLs(in: pagesDir)
            if !existing.isEmpty { return existing }
            try? fm.removeItem(at: pagesDir)
        }

        try fm.createDirectory(at: pagesDir, withIntermediateDirectories: true)

        guard let archive = Archive(url: cbzURL, accessMode: .read) else {
            throw ComicParserError.unreadableArchive
        }

        let entries = archive
            .filter { entry in
                guard entry.type == .file else { return false }
                let ext = (entry.path as NSString).pathExtension.lowercased()
                return imageExtensions.contains(ext)
            }
            .sorted { $0.path.localizedStandardCompare($1.path) == .orderedAscending }

        guard !entries.isEmpty else { throw ComicParserError.emptyComic }

        for (index, entry) in entries.enumerated() {
            let ext = (entry.path as NSString).pathExtension.lowercased()
            let name = String(format: "%04d", index) + "." + ext
            let destination = pagesDir.appendingPathComponent(name)
            _ = try archive.extract(entry, to: destination)
        }

        let pages = pageURLs(in: pagesDir)
        guard !pages.isEmpty else { throw ComicParserError.emptyComic }
        return pages
    }

    static func pageURLs(in pagesDir: URL) -> [URL] {
        let fm = FileManager.default
        guard let files = try? fm.contentsOfDirectory(
            at: pagesDir,
            includingPropertiesForKeys: nil,
            options: [.skipsHiddenFiles]
        ) else { return [] }

        return files
            .filter { imageExtensions.contains($0.pathExtension.lowercased()) }
            .sorted { $0.lastPathComponent.localizedStandardCompare($1.lastPathComponent) == .orderedAscending }
    }
}
