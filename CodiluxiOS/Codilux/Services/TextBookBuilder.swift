import Foundation

enum TextBookError: LocalizedError {
    case unreadable
    case empty

    var errorDescription: String? {
        switch self {
        case .unreadable: return "Không đọc được nội dung sách văn bản."
        case .empty: return "Sách không có nội dung để hiển thị."
        }
    }
}

struct TextBookInfo {
    let title: String
    let author: String
}

enum TextBookBuilder {
    static func build(
        from url: URL,
        kind: BookKind,
        cacheDirectory: URL,
        fallbackTitle: String
    ) throws -> TextBookInfo {
        let fm = FileManager.default
        try fm.createDirectory(at: cacheDirectory, withIntermediateDirectories: true)

        let info: TextBookInfo
        let body: String

        switch kind {
        case .txt:
            body = try txtBody(from: url)
            info = TextBookInfo(title: fallbackTitle, author: "Không rõ")
        case .fb2:
            let parsed = try Fb2Reader.parse(url: url)
            body = parsed.body
            info = TextBookInfo(
                title: parsed.title.isEmpty ? fallbackTitle : parsed.title,
                author: parsed.author.isEmpty ? "Không rõ" : parsed.author
            )
        default:
            throw TextBookError.unreadable
        }

        let html = document(title: info.title, body: body)
        try html.write(
            to: cacheDirectory.appendingPathComponent("index.html"),
            atomically: true,
            encoding: .utf8
        )
        return info
    }

    static func escape(_ text: String) -> String {
        text
            .replacingOccurrences(of: "&", with: "&amp;")
            .replacingOccurrences(of: "<", with: "&lt;")
            .replacingOccurrences(of: ">", with: "&gt;")
            .replacingOccurrences(of: "\"", with: "&quot;")
    }

    private static func txtBody(from url: URL) throws -> String {
        let data = try Data(contentsOf: url)
        var decoded = String(data: data, encoding: .utf8)
        if decoded == nil { decoded = String(data: data, encoding: .utf16) }
        if decoded == nil { decoded = String(data: data, encoding: .windowsCP1258) }
        if decoded == nil { decoded = String(data: data, encoding: .isoLatin1) }

        guard let raw = decoded?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else {
            throw TextBookError.empty
        }

        let normalized = raw
            .replacingOccurrences(of: "\r\n", with: "\n")
            .replacingOccurrences(of: "\r", with: "\n")

        let paragraphs = normalized
            .components(separatedBy: "\n\n")
            .map { block in
                block
                    .split(whereSeparator: { $0.isNewline })
                    .joined(separator: " ")
                    .trimmingCharacters(in: .whitespaces)
            }
            .filter { !$0.isEmpty }

        let body = paragraphs
            .prefix(20_000)
            .map { "<p>\(escape($0))</p>" }
            .joined(separator: "\n")

        guard !body.isEmpty else { throw TextBookError.empty }
        return body
    }

    private static func document(title: String, body: String) -> String {
        """
        <!DOCTYPE html>
        <html lang="vi">
        <head>
        <meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <title>\(escape(title))</title>
        </head>
        <body>
        <h1>\(escape(title))</h1>
        \(body)
        </body>
        </html>
        """
    }
}

private struct Fb2Parsed {
    let title: String
    let author: String
    let body: String
}

private enum Fb2Reader {
    static func parse(url: URL) throws -> Fb2Parsed {
        guard let parser = XMLParser(contentsOf: url) else {
            throw TextBookError.unreadable
        }

        let delegate = Fb2Delegate()
        parser.delegate = delegate
        guard parser.parse() else { throw TextBookError.unreadable }

        let body = delegate.html.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !body.isEmpty else { throw TextBookError.empty }

        let author = delegate.authorParts
            .joined(separator: " ")
            .trimmingCharacters(in: .whitespacesAndNewlines)

        return Fb2Parsed(title: delegate.title, author: author, body: body)
    }
}

private final class Fb2Delegate: NSObject, XMLParserDelegate {
    var title = ""
    var authorParts: [String] = []
    var html = ""

    private var inBody = false
    private var capture: String?
    private var buffer = ""
    private var openTags: [(name: String, close: String)] = []

    private static let bodyTags: [String: String] = [
        "section": "section",
        "title": "h2",
        "subtitle": "h3",
        "p": "p",
        "v": "p",
        "epigraph": "blockquote",
        "annotation": "div",
        "stanza": "div",
        "poem": "div",
        "cite": "p",
        "text-author": "p"
    ]

    func parser(
        _ parser: XMLParser,
        didStartElement elementName: String,
        namespaceURI: String?,
        qualifiedName qName: String?,
        attributes attributeDict: [String: String] = [:]
    ) {
        let name = local(elementName)

        if name == "body" {
            inBody = true
            return
        }

        if !inBody {
            if name == "book-title" {
                capture = "title"
                buffer = ""
            } else if ["first-name", "middle-name", "last-name"].contains(name) {
                capture = "author"
                buffer = ""
            }
            return
        }

        if name == "empty-line" {
            html += "<br/>"
            return
        }

        guard let tag = Self.bodyTags[name] else { return }

        var attributes = ""
        if name == "v" { attributes = " class=\"verse\"" }
        if name == "annotation" { attributes = " class=\"annotation\"" }

        html += "<\(tag)\(attributes)>"
        openTags.append((name, "</\(tag)>"))
    }

    func parser(_ parser: XMLParser, foundCharacters string: String) {
        if capture != nil {
            buffer += string
            return
        }
        if inBody {
            html += TextBookBuilder.escape(string)
        }
    }

    func parser(
        _ parser: XMLParser,
        didEndElement elementName: String,
        namespaceURI: String?,
        qualifiedName qName: String?
    ) {
        let name = local(elementName)

        if capture == "title" && name == "book-title" {
            title = buffer.trimmingCharacters(in: .whitespacesAndNewlines)
            capture = nil
            buffer = ""
            return
        }

        if capture == "author" && ["first-name", "middle-name", "last-name"].contains(name) {
            let part = buffer.trimmingCharacters(in: .whitespacesAndNewlines)
            if !part.isEmpty { authorParts.append(part) }
            capture = nil
            buffer = ""
            return
        }

        if name == "body" {
            while let open = openTags.popLast() {
                html += open.close
            }
            inBody = false
            return
        }

        guard inBody else { return }

        if let index = openTags.lastIndex(where: { $0.name == name }) {
            while openTags.count > index + 1 {
                if let open = openTags.popLast() { html += open.close }
            }
            if let open = openTags.popLast() { html += open.close }
        }
    }

    private func local(_ name: String) -> String {
        let value = name.split(separator: ":").last.map(String.init) ?? name
        return value.lowercased()
    }
}
