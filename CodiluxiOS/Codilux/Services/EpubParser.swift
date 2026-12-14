import Foundation
import ZIPFoundation

struct EpubChapter: Identifiable {
    let id: Int
    let href: String
    let url: URL
    let title: String
}

struct EpubMetadata {
    var title: String
    var author: String
    var coverData: Data?
    var coverExtension: String
}

struct EpubBook {
    let rootURL: URL
    let opfURL: URL
    let metadata: EpubMetadata
    let chapters: [EpubChapter]
}

enum EpubParserError: LocalizedError {
    case unreadableArchive
    case missingContainer
    case missingPackage
    case emptySpine

    var errorDescription: String? {
        switch self {
        case .unreadableArchive: return "Không mở được file EPUB."
        case .missingContainer: return "EPUB thiếu META-INF/container.xml."
        case .missingPackage: return "Không đọc được file OPF của EPUB."
        case .emptySpine: return "EPUB không có chương nào để đọc."
        }
    }
}

enum EpubParser {
    static func ensureBook(epubURL: URL, cacheDir: URL) throws -> EpubBook {
        let container = cacheDir.appendingPathComponent("META-INF/container.xml")
        if FileManager.default.fileExists(atPath: container.path) {
            if let book = try? load(fromExtracted: cacheDir) {
                return book
            }
        }
        return try extractAndParse(epubURL: epubURL, to: cacheDir)
    }

    static func extractAndParse(epubURL: URL, to directory: URL) throws -> EpubBook {
        let fm = FileManager.default
        if fm.fileExists(atPath: directory.path) {
            try? fm.removeItem(at: directory)
        }
        try fm.createDirectory(at: directory, withIntermediateDirectories: true)

        guard let archive = Archive(url: epubURL, accessMode: .read) else {
            throw EpubParserError.unreadableArchive
        }

        for entry in archive {
            if entry.type == .directory || entry.type == .symlink { continue }
            let path = entry.path.replacingOccurrences(of: "\\", with: "/")
            let parts = path.split(separator: "/")
            guard !path.hasPrefix("/"), !parts.contains(".."), !path.isEmpty else { continue }

            let destination = directory.appendingPathComponent(path)
            try fm.createDirectory(
                at: destination.deletingLastPathComponent(),
                withIntermediateDirectories: true
            )
            _ = try archive.extract(entry, to: destination)
        }

        return try load(fromExtracted: directory)
    }

    static func load(fromExtracted directory: URL) throws -> EpubBook {
        let fm = FileManager.default
        let containerURL = directory.appendingPathComponent("META-INF/container.xml")
        guard fm.fileExists(atPath: containerURL.path) else {
            throw EpubParserError.missingContainer
        }

        let containerDelegate = ContainerDelegate()
        let containerParser = XMLParser(contentsOf: containerURL)
        containerParser?.delegate = containerDelegate
        guard containerParser?.parse() == true, let rootPath = containerDelegate.rootPath else {
            throw EpubParserError.missingContainer
        }

        let decodedRoot = rootPath.removingPercentEncoding ?? rootPath
        let opfURL = directory.appendingPathComponent(decodedRoot).standardizedFileURL
        guard fm.fileExists(atPath: opfURL.path) else {
            throw EpubParserError.missingPackage
        }

        let opfDelegate = OPFDelegate()
        let opfParser = XMLParser(contentsOf: opfURL)
        opfParser?.delegate = opfDelegate
        guard opfParser?.parse() == true else {
            throw EpubParserError.missingPackage
        }

        let opfDirectory = opfURL.deletingLastPathComponent()
        let itemsByID = Dictionary(
            opfDelegate.items.map { ($0.id, $0) },
            uniquingKeysWith: { first, _ in first }
        )

        var chapters: [EpubChapter] = []
        for idref in opfDelegate.spine {
            guard let item = itemsByID[idref] else { continue }
            let type = item.mediaType.lowercased()
            let ext = (item.href as NSString).pathExtension.lowercased()
            guard type.contains("html") || ["xhtml", "html", "htm"].contains(ext) else { continue }

            let url = resolve(href: item.href, relativeTo: opfDirectory)
            guard fm.fileExists(atPath: url.path) else { continue }

            let index = chapters.count
            chapters.append(
                EpubChapter(
                    id: index,
                    href: item.href,
                    url: url,
                    title: chapterTitle(at: url, index: index)
                )
            )
        }

        guard !chapters.isEmpty else { throw EpubParserError.emptySpine }

        let title = opfDelegate.title.trimmingCharacters(in: .whitespacesAndNewlines)
        let author = opfDelegate.creator.trimmingCharacters(in: .whitespacesAndNewlines)
        let cover = coverData(
            items: opfDelegate.items,
            coverID: opfDelegate.coverID,
            opfDirectory: opfDirectory
        )

        let metadata = EpubMetadata(
            title: title.isEmpty ? "Không rõ tiêu đề" : title,
            author: author.isEmpty ? "Không rõ" : author,
            coverData: cover?.data,
            coverExtension: cover?.ext ?? "jpg"
        )

        return EpubBook(
            rootURL: directory,
            opfURL: opfURL,
            metadata: metadata,
            chapters: chapters
        )
    }

    private static func resolve(href: String, relativeTo directory: URL) -> URL {
        let decoded = href.removingPercentEncoding ?? href
        let withoutFragment = decoded.split(separator: "#", maxSplits: 1).first.map(String.init) ?? decoded
        if withoutFragment.hasPrefix("/") {
            return directory.appendingPathComponent(String(withoutFragment.dropFirst())).standardizedFileURL
        }
        return directory.appendingPathComponent(withoutFragment).standardizedFileURL
    }

    private static func coverData(
        items: [OPFItem],
        coverID: String?,
        opfDirectory: URL
    ) -> (data: Data, ext: String)? {
        let candidates = items.filter { item in
            let media = item.mediaType.lowercased()
            guard media.hasPrefix("image/") else { return false }
            if item.properties.lowercased().contains("cover-image") { return true }
            if let coverID, item.id == coverID { return true }
            return item.href.lowercased().contains("cover")
        }

        for item in candidates {
            guard !item.mediaType.lowercased().contains("svg") else { continue }
            let url = resolve(href: item.href, relativeTo: opfDirectory)
            guard let data = try? Data(contentsOf: url), !data.isEmpty else { continue }

            let ext: String
            if item.mediaType.contains("png") {
                ext = "png"
            } else if item.mediaType.contains("gif") {
                ext = "gif"
            } else {
                ext = "jpg"
            }
            return (data, ext)
        }
        return nil
    }

    private static func chapterTitle(at url: URL, index: Int) -> String {
        guard let data = try? Data(contentsOf: url) else { return "Chương \(index + 1)" }
        let html = String(data: data, encoding: .utf8)
            ?? String(data: data, encoding: .isoLatin1)
            ?? ""

        guard let range = html.range(of: "<title[^>]*>(.*?)</title>", options: [.regularExpression, .caseInsensitive]) else {
            return "Chương \(index + 1)"
        }

        var title = String(html[range])
        title = title.replacingOccurrences(of: "<[^>]+>", with: "", options: .regularExpression)
        title = title
            .replacingOccurrences(of: "&amp;", with: "&")
            .replacingOccurrences(of: "&quot;", with: "\"")
            .replacingOccurrences(of: "&#39;", with: "'")
            .replacingOccurrences(of: "&apos;", with: "'")
            .replacingOccurrences(of: "&lt;", with: "<")
            .replacingOccurrences(of: "&gt;", with: ">")
            .replacingOccurrences(of: "&nbsp;", with: " ")
        title = title.trimmingCharacters(in: .whitespacesAndNewlines)

        return title.isEmpty ? "Chương \(index + 1)" : title
    }
}

private struct OPFItem {
    let id: String
    let href: String
    let mediaType: String
    let properties: String
}

private final class ContainerDelegate: NSObject, XMLParserDelegate {
    var rootPath: String?

    func parser(
        _ parser: XMLParser,
        didStartElement elementName: String,
        namespaceURI: String?,
        qualifiedName qName: String?,
        attributes attributeDict: [String: String] = [:]
    ) {
        if elementName.lowercased() == "rootfile" {
            rootPath = attributeDict["full-path"]
        }
    }
}

private final class OPFDelegate: NSObject, XMLParserDelegate {
    var title = ""
    var creator = ""
    var items: [OPFItem] = []
    var spine: [String] = []
    var coverID: String?

    private var inMetadata = false
    private var captureTitle = false
    private var captureCreator = false
    private var titleBuffer = ""
    private var creatorBuffer = ""

    func parser(
        _ parser: XMLParser,
        didStartElement elementName: String,
        namespaceURI: String?,
        qualifiedName qName: String?,
        attributes attributeDict: [String: String] = [:]
    ) {
        let name = elementName.lowercased()
        let local = name.split(separator: ":").last.map(String.init) ?? name

        if name == "metadata" {
            inMetadata = true
        }

        if inMetadata && local == "title" && !captureTitle && title.isEmpty {
            captureTitle = true
            titleBuffer = ""
        }

        if inMetadata && local == "creator" && !captureCreator && creator.isEmpty {
            captureCreator = true
            creatorBuffer = ""
        }

        if local == "item" {
            items.append(
                OPFItem(
                    id: attributeDict["id"] ?? "",
                    href: attributeDict["href"] ?? "",
                    mediaType: attributeDict["media-type"] ?? "",
                    properties: attributeDict["properties"] ?? ""
                )
            )
        }

        if local == "itemref", let idref = attributeDict["idref"] {
            spine.append(idref)
        }

        if local == "meta", attributeDict["name"]?.lowercased() == "cover" {
            coverID = attributeDict["content"]
        }
    }

    func parser(_ parser: XMLParser, foundCharacters string: String) {
        if captureTitle { titleBuffer += string }
        if captureCreator { creatorBuffer += string }
    }

    func parser(
        _ parser: XMLParser,
        didEndElement elementName: String,
        namespaceURI: String?,
        qualifiedName qName: String?
    ) {
        let name = elementName.lowercased()
        let local = name.split(separator: ":").last.map(String.init) ?? name

        if local == "title" && captureTitle {
            title = titleBuffer
            captureTitle = false
        }

        if local == "creator" && captureCreator {
            creator = creatorBuffer
            captureCreator = false
        }

        if name == "metadata" {
            inMetadata = false
        }
    }
}
