import Foundation

enum BookKind: String, Codable, CaseIterable {
    case epub
    case pdf

    var badge: String {
        switch self {
        case .epub: return "EPUB"
        case .pdf: return "PDF"
        }
    }
}

struct Book: Identifiable, Codable, Hashable {
    var id: UUID
    var title: String
    var author: String
    var kind: BookKind
    var fileName: String
    var coverFileName: String?
    var addedAt: Date
    var lastOpened: Date?
    var progress: Double
    var chapterIndex: Int
    var pageIndex: Int
    var totalPages: Int
    var finished: Bool
    var scrollFraction: Double?

    init(
        id: UUID = UUID(),
        title: String,
        author: String,
        kind: BookKind,
        fileName: String,
        coverFileName: String? = nil,
        addedAt: Date = Date(),
        lastOpened: Date? = nil,
        progress: Double = 0,
        chapterIndex: Int = 0,
        pageIndex: Int = 0,
        totalPages: Int = 0,
        finished: Bool = false,
        scrollFraction: Double? = nil
    ) {
        self.id = id
        self.title = title
        self.author = author
        self.kind = kind
        self.fileName = fileName
        self.coverFileName = coverFileName
        self.addedAt = addedAt
        self.lastOpened = lastOpened
        self.progress = progress
        self.chapterIndex = chapterIndex
        self.pageIndex = pageIndex
        self.totalPages = totalPages
        self.finished = finished
        self.scrollFraction = scrollFraction
    }

    var cleanAuthor: String? {
        let trimmed = author.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }
        let lower = trimmed.lowercased()
        if lower == "unknown" || lower == "không rõ" || lower == "khong ro" { return nil }
        return trimmed
    }

    var progressPercent: Int {
        Int((max(0, min(1, progress)) * 100).rounded())
    }
}
