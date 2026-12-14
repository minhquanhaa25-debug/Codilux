import Foundation

/// TVE-4U (tve-4u.org) — diễn đàn ebook tiếng Việt lớn nhất.
///
/// Tìm chủ đề qua chỉ mục DuckDuckGo (`site:tve-4u.org/threads`), sau đó đọc
/// trang chủ đề để lấy bìa và link tải công khai (EPUB/PDF/Internet Archive)
/// nếu có. Phần lớn tệp đính kèm nằm sau đăng nhập, nên các kết quả còn lại
/// được mở thẳng bằng Safari để người dùng tự đăng nhập và tải.
enum TVE4UClient {
    private struct Anchor {
        let href: String
        let text: String
    }

    private struct DownloadInfo {
        let url: URL?
        let format: String?
        let archiveIdentifier: String?
        let hasDriveLink: Bool
    }

    private static let browserUA =
        "Mozilla/5.0 (iPhone; CPU iPhone OS 16_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/16.0 Mobile/15E148 Safari/604.1"

    private static let skipPrefixes = ["[Mua]", "Yêu cầu sách", "Mục lục"]

    static func search(_ query: String) async throws -> [OnlineBook] {
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty,
              var components = URLComponents(string: "https://html.duckduckgo.com/html/") else {
            return []
        }

        components.queryItems = [
            URLQueryItem(name: "q", value: "site:tve-4u.org/threads \(trimmed)")
        ]
        guard let url = components.url else { throw OnlineCatalogError.badResponse }

        let html = try await fetchHTML(url, timeout: 20)
        let hits = parseSearchResults(html)
        guard !hits.isEmpty else { return [] }

        var results = hits
        let snapshot = Array(hits.prefix(4))

        await withTaskGroup(of: (Int, OnlineBook).self) { group in
            for (index, item) in snapshot.enumerated() {
                group.addTask {
                    (index, await enrich(item))
                }
            }
            for await (index, item) in group {
                if index < results.count {
                    results[index] = item
                }
            }
        }

        return results
    }

    // MARK: - Tìm kiếm

    private static func parseSearchResults(_ html: String) -> [OnlineBook] {
        var books: [OnlineBook] = []
        var seen = Set<String>()

        for anchor in anchors(in: html) {
            guard let url = threadURL(from: anchor.href) else { continue }
            let key = url.absoluteString
            guard seen.insert(key).inserted else { continue }

            let rawTitle = cleanText(anchor.text)
            guard rawTitle.count >= 3 else { continue }
            if skipPrefixes.contains(where: { rawTitle.localizedCaseInsensitiveContains($0) }) {
                continue
            }

            let parsed = parseTitle(rawTitle)
            guard !parsed.title.isEmpty else { continue }
            let id = threadID(from: url) ?? key

            books.append(
                OnlineBook(
                    id: "tve4u:\(id)",
                    title: parsed.title,
                    author: parsed.author ?? "TVE-4U",
                    coverURL: nil,
                    format: parsed.format,
                    source: .tve4u,
                    language: "VI",
                    detail: "Mở chủ đề TVE-4U · cần đăng nhập để tải",
                    downloadURL: nil,
                    archiveIdentifier: nil,
                    webURL: url
                )
            )
            if books.count >= 12 { break }
        }

        return books
    }

    private static func anchors(in html: String) -> [Anchor] {
        allMatches(#"<a\b([^>]*)>(.*?)</a>"#, in: html).compactMap { groups in
            guard groups.count > 2 else { return nil }
            let attributes = groups[1]
            guard let href = attribute("href", in: attributes) else { return nil }
            let classes = attribute("class", in: attributes) ?? ""
            let isResult = classes.contains("result__a")
                || href.localizedCaseInsensitiveContains("tve-4u.org/threads/")
            guard isResult else { return nil }
            return Anchor(href: href, text: groups[2])
        }
    }

    private static func threadURL(from href: String) -> URL? {
        var raw = decodeEntities(href).trimmingCharacters(in: .whitespacesAndNewlines)
        if raw.hasPrefix("//") {
            raw = "https:" + raw
        }

        if let marker = raw.range(of: "uddg=") {
            let tail = raw[marker.upperBound...]
            let encoded = tail.split(separator: "&").first.map(String.init) ?? ""
            if let decoded = encoded.removingPercentEncoding {
                raw = decoded
            }
        }

        guard var components = URLComponents(string: raw),
              let host = components.host,
              host.localizedCaseInsensitiveContains("tve-4u.org"),
              let scheme = components.scheme,
              scheme.hasPrefix("http"),
              components.path.localizedCaseInsensitiveContains("/threads/") else {
            return nil
        }

        components.fragment = nil
        components.query = nil

        var path = components.path
        if let range = path.range(of: #"/page-\d+/?$"#, options: .regularExpression) {
            path.removeSubrange(range)
        }
        if !path.hasSuffix("/") {
            path += "/"
        }
        components.path = path

        return components.url
    }

    private static func threadID(from url: URL) -> String? {
        firstCapture(#"\.(\d+)/?$"#, in: url.path)
    }

    private static func parseTitle(_ raw: String) -> (title: String, author: String?, format: String) {
        var cleaned = replacing(
            #"\s*[|–-]\s*(?:THƯ VIỆN EBOOK.*|TVE-4U.*)$"#,
            with: "",
            in: raw
        )
        cleaned = replacing(
            #"^(?:Tuổi hoa|Sách scan|Văn học Việt Nam|Văn học nước ngoài)\s*-\s*"#,
            with: "",
            in: cleaned
        )
        cleaned = replacing(
            #"\s*-\s*(?:Bản\s*PDF|PDF|Bản\s*đẹp|Sách\s*scan|Full)\s*$"#,
            with: "",
            in: cleaned
        )

        let upper = cleaned.uppercased()
        let format: String
        if upper.contains("[PDF") || upper.contains("PDF SCAN") || upper.contains(".PDF") {
            format = "PDF"
        } else if upper.contains("[MOBI") || upper.contains("[PRC") {
            format = "MOBI"
        } else if upper.contains("[AZW3") {
            format = "AZW3"
        } else {
            format = "EPUB"
        }

        cleaned = replacing(
            #"\[(?:EPUB|PDF|MOBI|AZW3|PRC|Bản đẹp|Sách scan|Full)[^\]]*\]"#,
            with: "",
            in: cleaned
        )
        cleaned = cleaned.trimmingCharacters(in: .whitespacesAndNewlines)
        cleaned = cleaned.trimmingCharacters(in: CharacterSet(charactersIn: "-|· "))

        if let range = cleaned.range(of: " - ", options: .backwards) {
            let title = String(cleaned[..<range.lowerBound]).trimmingCharacters(in: .whitespaces)
            let author = String(cleaned[range.upperBound...]).trimmingCharacters(in: .whitespaces)
            let bannedWords = ["Tập", "Quyển", "Phần", "Bản", "Full", "Trọn", "PDF", "EPUB"]
            let looksLikeAuthor = author.count >= 2
                && author.count <= 48
                && author.split(separator: " ").count <= 5
                && !author.contains("(")
                && !author.contains(")")
                && !author.contains(",")
                && author.rangeOfCharacter(from: .decimalDigits) == nil
                && !bannedWords.contains(where: { author.localizedCaseInsensitiveContains($0) })
                && !author.localizedCaseInsensitiveContains("TVE")
                && !title.isEmpty

            if looksLikeAuthor {
                return (title, author, format)
            }
        }

        return (cleaned, nil, format)
    }

    // MARK: - Làm giàu kết quả

    private static func enrich(_ item: OnlineBook) async -> OnlineBook {
        guard let webURL = item.webURL,
              let html = try? await fetchHTML(webURL, timeout: 4) else {
            return item
        }

        let cover = coverURL(in: html, base: webURL)
        let info = downloadInfo(in: html, base: webURL)

        let detail: String
        if info.archiveIdentifier != nil {
            detail = "Internet Archive · tải công khai"
        } else if info.url != nil {
            detail = "Link tải công khai · TVE-4U"
        } else if info.hasDriveLink {
            detail = "Có link Google Drive trong chủ đề · mở web để tải"
        } else {
            detail = "Mở chủ đề TVE-4U · cần đăng nhập để tải"
        }

        return OnlineBook(
            id: item.id,
            title: item.title,
            author: item.author,
            coverURL: cover ?? item.coverURL,
            format: info.format ?? item.format,
            source: item.source,
            language: item.language,
            detail: detail,
            downloadURL: info.url,
            archiveIdentifier: info.archiveIdentifier ?? item.archiveIdentifier,
            webURL: webURL
        )
    }

    private static func coverURL(in html: String, base: URL) -> URL? {
        for groups in allMatches(#"<img\b([^>]*)>"#, in: html) {
            guard groups.count > 1,
                  let src = attribute("src", in: groups[1]) else { continue }
            let lower = src.lowercased()
            if lower.isEmpty || lower.hasPrefix("data:") { continue }
            if lower.contains("smilies")
                || lower.contains("emoji")
                || lower.contains("/data/avatars/")
                || lower.contains("avatar")
                || lower.contains("/styles/")
                || lower.contains("logo")
                || lower.contains("banner") {
                continue
            }
            guard let url = URL(string: src, relativeTo: base)?.absoluteURL,
                  let scheme = url.scheme?.lowercased(),
                  scheme == "http" || scheme == "https" else { continue }
            return url
        }
        return nil
    }

    private static func downloadInfo(in html: String, base: URL) -> DownloadInfo {
        var hasDriveLink = false

        for groups in allMatches(#"<a\b([^>]*)>"#, in: html) {
            guard groups.count > 1,
                  let href = attribute("href", in: groups[1]) else { continue }

            let lower = href.lowercased()
            if lower.hasPrefix("javascript:") || lower.hasPrefix("mailto:") { continue }
            guard let url = URL(string: href, relativeTo: base)?.absoluteURL else { continue }
            let absolute = url.absoluteString

            if absolute.localizedCaseInsensitiveContains("drive.google.com") {
                hasDriveLink = true
                continue
            }
            if absolute.localizedCaseInsensitiveContains("/attachments/") { continue }

            if let archive = firstCapture(
                #"archive\.org/(?:details|download)/([A-Za-z0-9._-]+)"#,
                in: absolute
            ) {
                return DownloadInfo(
                    url: nil,
                    format: nil,
                    archiveIdentifier: archive,
                    hasDriveLink: hasDriveLink
                )
            }

            let path = url.path.lowercased()
            if path.hasSuffix(".epub") {
                return DownloadInfo(
                    url: url,
                    format: "EPUB",
                    archiveIdentifier: nil,
                    hasDriveLink: hasDriveLink
                )
            }
            if path.hasSuffix(".pdf") {
                return DownloadInfo(
                    url: url,
                    format: "PDF",
                    archiveIdentifier: nil,
                    hasDriveLink: hasDriveLink
                )
            }
        }

        return DownloadInfo(
            url: nil,
            format: nil,
            archiveIdentifier: nil,
            hasDriveLink: hasDriveLink
        )
    }

    // MARK: - HTTP / HTML

    private static func fetchHTML(_ url: URL, timeout: TimeInterval) async throws -> String {
        var request = URLRequest(url: url)
        request.timeoutInterval = timeout
        request.setValue(browserUA, forHTTPHeaderField: "User-Agent")
        request.setValue("vi-VN,vi;q=0.9,en;q=0.6", forHTTPHeaderField: "Accept-Language")
        request.setValue("text/html,application/xhtml+xml", forHTTPHeaderField: "Accept")

        let (data, response) = try await URLSession.shared.data(for: request)
        guard let http = response as? HTTPURLResponse,
              (200..<300).contains(http.statusCode) else {
            throw OnlineCatalogError.badResponse
        }
        return String(data: data, encoding: .utf8) ?? String(decoding: data, as: UTF8.self)
    }

    private static func allMatches(_ pattern: String, in text: String) -> [[String]] {
        guard let regex = try? NSRegularExpression(
            pattern: pattern,
            options: [.caseInsensitive, .dotMatchesLineSeparators]
        ) else { return [] }

        let ns = text as NSString
        return regex.matches(
            in: text,
            range: NSRange(location: 0, length: ns.length)
        ).map { match in
            (0..<match.numberOfRanges).map { index in
                let range = match.range(at: index)
                return range.location == NSNotFound ? "" : ns.substring(with: range)
            }
        }
    }

    private static func firstCapture(_ pattern: String, in text: String) -> String? {
        for groups in allMatches(pattern, in: text) where groups.count > 1 {
            if !groups[1].isEmpty { return groups[1] }
        }
        return nil
    }

    private static func attribute(_ name: String, in attributes: String) -> String? {
        let pattern = "\\b"
            + NSRegularExpression.escapedPattern(for: name)
            + #"\s*=\s*(?:"([^"]*)"|'([^']*)')"#

        for groups in allMatches(pattern, in: attributes) {
            if groups.count > 1, !groups[1].isEmpty {
                return decodeEntities(groups[1])
            }
            if groups.count > 2, !groups[2].isEmpty {
                return decodeEntities(groups[2])
            }
        }
        return nil
    }

    private static func replacing(_ pattern: String, with template: String, in text: String) -> String {
        guard let regex = try? NSRegularExpression(
            pattern: pattern,
            options: [.caseInsensitive]
        ) else { return text }

        return regex.stringByReplacingMatches(
            in: text,
            range: NSRange(location: 0, length: (text as NSString).length),
            withTemplate: template
        )
    }

    private static func cleanText(_ html: String) -> String {
        let stripped = html.replacingOccurrences(
            of: "<[^>]+>",
            with: " ",
            options: .regularExpression
        )
        return decodeEntities(stripped)
            .replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private static func decodeEntities(_ text: String) -> String {
        var value = text
            .replacingOccurrences(of: "&amp;", with: "&")
            .replacingOccurrences(of: "&quot;", with: "\"")
            .replacingOccurrences(of: "&#39;", with: "'")
            .replacingOccurrences(of: "&#x27;", with: "'")
            .replacingOccurrences(of: "&apos;", with: "'")
            .replacingOccurrences(of: "&lt;", with: "<")
            .replacingOccurrences(of: "&gt;", with: ">")
            .replacingOccurrences(of: "&nbsp;", with: " ")

        guard let regex = try? NSRegularExpression(pattern: "&#(?:x([0-9a-fA-F]+)|([0-9]+));") else {
            return value
        }

        let matches = regex.matches(
            in: value,
            range: NSRange(location: 0, length: (value as NSString).length)
        ).reversed()

        for match in matches {
            let ns = value as NSString
            let hexRange = match.range(at: 1)
            let decimalRange = match.range(at: 2)
            let scalar: UInt32?

            if hexRange.location != NSNotFound {
                scalar = UInt32(ns.substring(with: hexRange), radix: 16)
            } else if decimalRange.location != NSNotFound {
                scalar = UInt32(ns.substring(with: decimalRange))
            } else {
                scalar = nil
            }

            if let scalar, let unicode = UnicodeScalar(scalar) {
                value = (value as NSString).replacingCharacters(
                    in: match.range,
                    with: String(unicode)
                )
            }
        }

        return value
    }
}
