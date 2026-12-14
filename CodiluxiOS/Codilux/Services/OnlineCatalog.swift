import Foundation

enum OnlineSource: String, CaseIterable, Identifiable {
    case gutenberg
    case openLibrary
    case internetArchive
    case openStax
    case wikisource
    case standardEbooks
    case tve4u

    var id: String { rawValue }

    static var searchSources: [OnlineSource] {
        [.gutenberg, .openLibrary, .internetArchive, .standardEbooks, .openStax, .wikisource, .tve4u]
    }

    var title: String {
        switch self {
        case .gutenberg: return "Gutenberg"
        case .openLibrary: return "Open Library"
        case .internetArchive: return "Internet Archive"
        case .openStax: return "OpenStax"
        case .wikisource: return "Wikisource"
        case .standardEbooks: return "Standard Ebooks"
        case .tve4u: return "TVE-4U"
        }
    }

    var systemImage: String {
        switch self {
        case .gutenberg: return "book.closed"
        case .openLibrary: return "books.vertical"
        case .internetArchive: return "building.columns"
        case .openStax: return "graduationcap"
        case .wikisource: return "doc.text.magnifyingglass"
        case .standardEbooks: return "text.book.closed"
        case .tve4u: return "person.2"
        }
    }
}

struct OnlineBook: Identifiable, Sendable {
    let id: String
    let title: String
    let author: String
    let coverURL: URL?
    let format: String
    let source: OnlineSource
    let language: String
    let detail: String?
    let downloadURL: URL?
    let archiveIdentifier: String?
    let webURL: URL?

    init(
        id: String,
        title: String,
        author: String,
        coverURL: URL?,
        format: String,
        source: OnlineSource,
        language: String,
        detail: String?,
        downloadURL: URL?,
        archiveIdentifier: String?,
        webURL: URL? = nil
    ) {
        self.id = id
        self.title = title
        self.author = author
        self.coverURL = coverURL
        self.format = format
        self.source = source
        self.language = language
        self.detail = detail
        self.downloadURL = downloadURL
        self.archiveIdentifier = archiveIdentifier
        self.webURL = webURL
    }

    var formatBadge: String { format.uppercased() }

    /// Sách chỉ có thể mở trên trang nguồn (ví dụ chủ đề TVE-4U cần đăng nhập để tải).
    var needsExternalOpen: Bool {
        downloadURL == nil && archiveIdentifier == nil && webURL != nil
    }
}

enum OnlineCatalogError: LocalizedError {
    case badResponse
    case noDownload

    var errorDescription: String? {
        switch self {
        case .badResponse: return "Không tải được dữ liệu từ nguồn sách."
        case .noDownload: return "Sách này không có bản tải công khai."
        }
    }
}

enum OnlineCatalog {
    static func search(_ query: String, source: OnlineSource) async throws -> [OnlineBook] {
        let text = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty else { return [] }

        switch source {
        case .gutenberg:
            return try await searchGutenberg(text)
        case .openLibrary:
            return try await searchOpenLibrary(text)
        case .internetArchive:
            return try await searchInternetArchive(text)
        case .openStax:
            return try await searchOpenStax(text)
        case .wikisource:
            return try await searchWikisource(text)
        case .standardEbooks:
            return try await searchStandardEbooks(text)
        case .tve4u:
            return try await TVE4UClient.search(text)
        }
    }

    static func download(_ book: OnlineBook) async throws -> URL {
        let url = try await resolveDownloadURL(for: book)

        var request = URLRequest(url: url)
        request.timeoutInterval = 90
        request.setValue("Codilux-iOS/0.1", forHTTPHeaderField: "User-Agent")

        let (data, response) = try await URLSession.shared.data(for: request)
        guard let http = response as? HTTPURLResponse,
              (200..<300).contains(http.statusCode),
              !data.isEmpty else {
            throw OnlineCatalogError.badResponse
        }

        let ext = book.format.uppercased().contains("PDF") ? "pdf" : "epub"
        let temp = FileManager.default.temporaryDirectory
            .appendingPathComponent("codilux-online-\(UUID().uuidString).\(ext)")
        try data.write(to: temp, options: .atomic)
        return temp
    }

    static func resolveDownloadURL(for book: OnlineBook) async throws -> URL {
        if let downloadURL = book.downloadURL {
            return downloadURL
        }
        guard let identifier = book.archiveIdentifier, !identifier.isEmpty else {
            throw OnlineCatalogError.noDownload
        }
        return try await internetArchiveFile(identifier: identifier, format: book.format)
    }

    // MARK: - Project Gutenberg

    private static func searchGutenberg(_ query: String) async throws -> [OnlineBook] {
        let items = try await GutendexClient.search(query)
        return items.compactMap { item in
            guard let download = GutendexClient.epubURL(for: item) else { return nil }
            return OnlineBook(
                id: "pg:\(item.id)",
                title: item.title,
                author: item.authorLine,
                coverURL: GutendexClient.coverURL(for: item),
                format: "EPUB",
                source: .gutenberg,
                language: item.languageLine,
                detail: item.downloadCount.map { "\($0) lượt tải" },
                downloadURL: download,
                archiveIdentifier: nil
            )
        }
    }

    // MARK: - Open Library

    private static func searchOpenLibrary(_ query: String) async throws -> [OnlineBook] {
        var components = URLComponents(string: "https://openlibrary.org/search.json")
        let expression = query.contains(" ") ? "title:\"\(query)\"" : "title:\(query)"
        components?.queryItems = [
            URLQueryItem(name: "q", value: expression),
            URLQueryItem(name: "limit", value: "40"),
            URLQueryItem(
                name: "fields",
                value: "key,title,author_name,cover_i,ia,id_project_gutenberg,id_standard_ebooks,language,ebook_access"
            )
        ]
        guard let url = components?.url else { throw OnlineCatalogError.badResponse }

        let response: OpenLibraryResponse = try await fetch(url)
        var seen = Set<String>()
        var books: [OnlineBook] = []

        for doc in response.docs {
            let title = (doc.title ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            guard !title.isEmpty else { continue }

            let authors = doc.author_name?.values ?? []
            let author = authors.isEmpty ? "Không rõ tác giả" : authors.joined(separator: ", ")
            let language = (doc.language?.values.first ?? "").uppercased()
            let cover = doc.cover_i.flatMap {
                URL(string: "https://covers.openlibrary.org/b/id/\($0)-M.jpg")
            }

            if let rawID = doc.id_project_gutenberg?.values.first(where: {
                !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            }) {
                let gutenbergID = rawID.trimmingCharacters(in: .whitespacesAndNewlines)
                let download = URL(string: "https://www.gutenberg.org/ebooks/\(gutenbergID).epub3.images")
                let fallbackCover = URL(string: "https://www.gutenberg.org/cache/epub/\(gutenbergID)/pg\(gutenbergID).cover.medium.jpg")
                let book = OnlineBook(
                    id: "pg:\(gutenbergID)",
                    title: title,
                    author: author,
                    coverURL: cover ?? fallbackCover,
                    format: "EPUB",
                    source: .gutenberg,
                    language: language,
                    detail: "Project Gutenberg",
                    downloadURL: download,
                    archiveIdentifier: nil
                )
                if seen.insert(book.id).inserted { books.append(book) }
                continue
            }

            if let rawSlug = doc.id_standard_ebooks?.values.first(where: {
                !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            }) {
                let slug = rawSlug.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
                guard !slug.isEmpty else { continue }
                let fileName = slug.replacingOccurrences(of: "/", with: "_")
                let download = URL(string: "https://standardebooks.org/ebooks/\(slug)/downloads/\(fileName).epub?source=feed")
                let fallbackCover = URL(string: "https://standardebooks.org/ebooks/\(slug)/downloads/cover-thumbnail.jpg")
                let book = OnlineBook(
                    id: "se:\(fileName)",
                    title: title,
                    author: author,
                    coverURL: cover ?? fallbackCover,
                    format: "EPUB",
                    source: .standardEbooks,
                    language: language.isEmpty ? "EN" : language,
                    detail: "Standard Ebooks",
                    downloadURL: download,
                    archiveIdentifier: nil
                )
                if seen.insert(book.id).inserted { books.append(book) }
                continue
            }

            if let archiveID = doc.ia?.values.first(where: {
                !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            }), (doc.ebook_access ?? "").caseInsensitiveCompare("public") == .orderedSame {
                let identifier = archiveID.trimmingCharacters(in: .whitespacesAndNewlines)
                let book = OnlineBook(
                    id: "ia:\(identifier)",
                    title: title,
                    author: author,
                    coverURL: cover ?? URL(string: "https://archive.org/services/img/\(identifier)"),
                    format: "EPUB",
                    source: .internetArchive,
                    language: language,
                    detail: "Internet Archive",
                    downloadURL: nil,
                    archiveIdentifier: identifier
                )
                if seen.insert(book.id).inserted { books.append(book) }
            }
        }

        return books
    }

    // MARK: - OpenStax

    private static func searchOpenStax(_ query: String) async throws -> [OnlineBook] {
        let tokens = searchTokens(query)
        guard !tokens.isEmpty else { return [] }

        var catalog: [OpenStaxBook] = []
        var offset = 0

        for _ in 0..<3 {
            guard var components = URLComponents(string: "https://openstax.org/apps/cms/api/v2/pages/") else {
                throw OnlineCatalogError.badResponse
            }
            components.queryItems = [
                URLQueryItem(name: "type", value: "books.Book"),
                URLQueryItem(name: "fields", value: "title,book_state,pdf_url,authors,book_subjects"),
                URLQueryItem(name: "limit", value: "100"),
                URLQueryItem(name: "offset", value: String(offset))
            ]
            guard let url = components.url else { throw OnlineCatalogError.badResponse }

            let page: OpenStaxResponse = try await fetch(url)
            let items = page.items ?? []
            catalog.append(contentsOf: items)
            if items.count < 100 { break }
            offset += items.count
        }

        var books: [OnlineBook] = []
        for item in catalog {
            let title = (item.title ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            guard !title.isEmpty,
                  let pdf = item.pdf_url?.trimmingCharacters(in: .whitespacesAndNewlines),
                  pdf.lowercased().hasPrefix("http") else { continue }

            let state = (item.book_state ?? "").lowercased()
            if state == "retired" || state == "deprecated" { continue }

            let authors = (item.authors ?? []).compactMap { reference -> String? in
                let name = reference.value?.name?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                return name.isEmpty ? nil : name
            }
            let subjects = (item.book_subjects ?? []).compactMap { subject -> String? in
                let name = subject.subject_name?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                return name.isEmpty ? nil : name
            }

            let haystack = ([title] + authors + subjects).joined(separator: " ")
            let words = normalizedWords(haystack)
            let matches = tokens.contains { token in
                words.contains { word in
                    word == token || (token.count >= 5 && word.hasPrefix(token))
                }
            }
            guard matches else { continue }

            let subjectLine = subjects.prefix(2).joined(separator: " · ")
            let detail = subjectLine.isEmpty ? "CC BY · OpenStax" : "\(subjectLine) · CC BY"
            let slug = item.meta?.slug?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            let id = slug.isEmpty ? title.lowercased() : slug

            books.append(
                OnlineBook(
                    id: "openstax:\(id)",
                    title: title,
                    author: authors.isEmpty ? "OpenStax" : authors.joined(separator: ", "),
                    coverURL: nil,
                    format: "PDF",
                    source: .openStax,
                    language: "EN",
                    detail: detail,
                    downloadURL: URL(string: pdf),
                    archiveIdentifier: nil
                )
            )
        }

        return books
    }

    // MARK: - Wikisource

    private static func searchWikisource(_ query: String) async throws -> [OnlineBook] {
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return [] }

        let phrase = trimmed.contains(" ") ? "intitle:\"\(trimmed)\"" : "intitle:\(trimmed)"
        var hits = try await wikisourceHits(phrase)
        if hits.isEmpty {
            hits = try await wikisourceHits(trimmed)
        }
        guard !hits.isEmpty else { return [] }

        let tokens = searchTokens(trimmed)
        var seen = Set<String>()
        var books: [OnlineBook] = []

        for hit in hits {
            let title = (hit.title ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            guard !title.isEmpty else { continue }

            let snippet = (hit.snippet ?? "").replacingOccurrences(
                of: "<[^>]+>",
                with: " ",
                options: .regularExpression
            )
            if !tokens.isEmpty {
                let words = normalizedWords(title + " " + snippet)
                let matches = tokens.contains { token in
                    words.contains { word in
                        word == token || (token.count >= 5 && word.hasPrefix(token))
                    }
                }
                guard matches else { continue }
            }

            let canonical = title.replacingOccurrences(of: " ", with: "_")
            var export = URLComponents(string: "https://ws-export.wmcloud.org/tool/book.php")
            export?.queryItems = [
                URLQueryItem(name: "lang", value: "vi"),
                URLQueryItem(name: "format", value: "epub"),
                URLQueryItem(name: "page", value: canonical)
            ]
            guard let downloadURL = export?.url else { continue }

            let id = "ws:\(hit.pageid.map { String($0) } ?? canonical)"
            guard seen.insert(id).inserted else { continue }

            books.append(
                OnlineBook(
                    id: id,
                    title: title,
                    author: "Không rõ tác giả",
                    coverURL: nil,
                    format: "EPUB",
                    source: .wikisource,
                    language: "VI",
                    detail: "Wikisource tiếng Việt · CC BY-SA",
                    downloadURL: downloadURL,
                    archiveIdentifier: nil
                )
            )
        }

        return Array(books.prefix(30))
    }

    private static func wikisourceHits(_ search: String) async throws -> [WikisourceHit] {
        guard var components = URLComponents(string: "https://vi.wikisource.org/w/api.php") else {
            throw OnlineCatalogError.badResponse
        }
        components.queryItems = [
            URLQueryItem(name: "action", value: "query"),
            URLQueryItem(name: "list", value: "search"),
            URLQueryItem(name: "srsearch", value: search),
            URLQueryItem(name: "srnamespace", value: "0"),
            URLQueryItem(name: "srlimit", value: "40"),
            URLQueryItem(name: "format", value: "json"),
            URLQueryItem(name: "formatversion", value: "2")
        ]
        guard let url = components.url else { throw OnlineCatalogError.badResponse }

        let response: WikisourceResponse = try await fetch(url)
        return response.query?.search ?? []
    }

    // MARK: - Standard Ebooks

    private static func searchStandardEbooks(_ query: String) async throws -> [OnlineBook] {
        var components = URLComponents(string: "https://standardebooks.org/ebooks")
        components?.queryItems = [URLQueryItem(name: "query", value: query)]
        guard let url = components?.url else { throw OnlineCatalogError.badResponse }

        let html = try await fetchHTML(url)
        let chunks = html.components(separatedBy: "<li typeof=\"schema:Book\"")
        var seen = Set<String>()
        var books: [OnlineBook] = []

        for chunk in chunks.dropFirst() {
            guard let slug = firstCapture(#"about="/ebooks/([^"]+)""#, in: chunk) else { continue }
            guard let rawTitle = firstCapture(#"<span property="schema:name">(.*?)</span>"#, in: chunk) else { continue }

            let title = decodeHTMLEntities(stripTags(rawTitle))
                .trimmingCharacters(in: .whitespacesAndNewlines)
            guard !title.isEmpty else { continue }

            let author = firstCapture(#"<p class="author".*?<span property="schema:name">(.*?)</span>"#, in: chunk)
                .map { decodeHTMLEntities(stripTags($0)).trimmingCharacters(in: .whitespacesAndNewlines) }
            let fileName = slug.replacingOccurrences(of: "/", with: "_")

            guard seen.insert(fileName).inserted else { continue }
            guard let download = URL(string: "https://standardebooks.org/ebooks/\(slug)/downloads/\(fileName).epub?source=feed") else {
                continue
            }

            let cover: URL? = firstCapture(#"<img src="(/images/covers/[^"]+)""#, in: chunk)
                .flatMap { URL(string: "https://standardebooks.org\($0)") }

            books.append(
                OnlineBook(
                    id: "se:\(fileName)",
                    title: title,
                    author: author?.isEmpty == false ? author! : "Standard Ebooks",
                    coverURL: cover,
                    format: "EPUB",
                    source: .standardEbooks,
                    language: "EN",
                    detail: "Standard Ebooks · EPUB chuẩn",
                    downloadURL: download,
                    archiveIdentifier: nil
                )
            )
            if books.count >= 24 { break }
        }

        return books
    }

    // MARK: - Internet Archive

    private static func searchInternetArchive(_ query: String) async throws -> [OnlineBook] {
        let safe = sanitizeLucene(query)
        guard !safe.isEmpty else { return [] }

        var components = URLComponents(string: "https://archive.org/advancedsearch.php")
        components?.queryItems = [
            URLQueryItem(
                name: "q",
                value: "(title:(\"\(safe)\") OR creator:(\"\(safe)\")) AND mediatype:texts AND (format:EPUB OR format:\"Text PDF\")"
            ),
            URLQueryItem(
                name: "fl[]",
                value: "identifier,title,creator,language,format,year,downloads,access-restricted-item,collection"
            ),
            URLQueryItem(name: "rows", value: "30"),
            URLQueryItem(name: "output", value: "json")
        ]
        guard let url = components?.url else { throw OnlineCatalogError.badResponse }

        let response: InternetArchiveResponse = try await fetch(url)
        let docs = response.response?.docs ?? []
        var books: [OnlineBook] = []

        for doc in docs {
            guard let rawIdentifier = doc.identifier,
                  !rawIdentifier.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
                continue
            }
            let identifier = rawIdentifier.trimmingCharacters(in: .whitespacesAndNewlines)

            let collections = (doc.collection?.values ?? []).map { $0.lowercased() }
            let lending = collections.contains {
                $0.contains("inlibrary") || $0.contains("printdisabled") || $0.contains("lending")
            }
            if doc.accessRestricted == true || lending { continue }

            let formats = doc.format?.values ?? []
            let format: String
            if formats.contains(where: { $0.caseInsensitiveCompare("EPUB") == .orderedSame }) {
                format = "EPUB"
            } else if formats.contains(where: { $0.uppercased().contains("PDF") }) {
                format = "PDF"
            } else {
                continue
            }

            let title = (doc.title?.values.first ?? identifier)
                .trimmingCharacters(in: .whitespacesAndNewlines)
            let authors = doc.creator?.values ?? []
            let author = authors.isEmpty ? "Không rõ tác giả" : authors.joined(separator: ", ")
            let language = (doc.language?.values.first ?? "").uppercased()
            let year = doc.year?.values.first
            let downloads = doc.downloads.map { "\($0) lượt tải" }
            let detail = [year, downloads].compactMap { $0 }.joined(separator: " · ")

            books.append(
                OnlineBook(
                    id: "ia:\(identifier)",
                    title: title.isEmpty ? identifier : title,
                    author: author,
                    coverURL: URL(string: "https://archive.org/services/img/\(identifier)"),
                    format: format,
                    source: .internetArchive,
                    language: language,
                    detail: detail.isEmpty ? "Internet Archive" : detail,
                    downloadURL: nil,
                    archiveIdentifier: identifier
                )
            )
        }

        return books
    }

    private static func internetArchiveFile(identifier: String, format: String) async throws -> URL {
        guard let metadataURL = URL(string: "https://archive.org/metadata/\(identifier)") else {
            throw OnlineCatalogError.badResponse
        }

        let metadata: InternetArchiveMetadata = try await fetch(metadataURL)
        let files = metadata.files ?? []
        let wantsPDF = format.uppercased().contains("PDF")

        let candidates = files.filter { file in
            guard let name = file.name?.lowercased(), !name.isEmpty else { return false }
            if wantsPDF {
                return name.hasSuffix(".pdf")
            }
            return name.hasSuffix(".epub") || (file.format ?? "").lowercased().contains("epub")
        }

        let chosen = candidates.first(where: {
            !($0.name ?? "").lowercased().contains("_advanced")
        }) ?? candidates.first

        guard let fileName = chosen?.name, !fileName.isEmpty else {
            throw OnlineCatalogError.noDownload
        }

        guard var components = URLComponents(string: "https://archive.org/download/\(identifier)") else {
            throw OnlineCatalogError.badResponse
        }
        components.path += "/" + fileName
        guard let downloadURL = components.url else {
            throw OnlineCatalogError.badResponse
        }
        return downloadURL
    }

    // MARK: - Helpers

    private static func fetch<T: Decodable>(_ url: URL) async throws -> T {
        var request = URLRequest(url: url)
        request.timeoutInterval = 30
        request.setValue("Codilux-iOS/0.1", forHTTPHeaderField: "User-Agent")
        request.setValue("application/json", forHTTPHeaderField: "Accept")

        let (data, response) = try await URLSession.shared.data(for: request)
        guard let http = response as? HTTPURLResponse,
              (200..<300).contains(http.statusCode) else {
            throw OnlineCatalogError.badResponse
        }

        do {
            return try JSONDecoder().decode(T.self, from: data)
        } catch {
            throw OnlineCatalogError.badResponse
        }
    }

    private static func fetchHTML(_ url: URL) async throws -> String {
        var request = URLRequest(url: url)
        request.timeoutInterval = 30
        request.setValue(
            "Mozilla/5.0 (iPhone; CPU iPhone OS 16_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/16.0 Mobile/15E148 Safari/604.1",
            forHTTPHeaderField: "User-Agent"
        )
        request.setValue("text/html,application/xhtml+xml", forHTTPHeaderField: "Accept")

        let (data, response) = try await URLSession.shared.data(for: request)
        guard let http = response as? HTTPURLResponse,
              (200..<300).contains(http.statusCode) else {
            throw OnlineCatalogError.badResponse
        }
        return String(data: data, encoding: .utf8) ?? String(decoding: data, as: UTF8.self)
    }

    private static func firstCapture(_ pattern: String, in text: String) -> String? {
        guard let regex = try? NSRegularExpression(
            pattern: pattern,
            options: [.caseInsensitive, .dotMatchesLineSeparators]
        ) else { return nil }

        let ns = text as NSString
        guard let match = regex.firstMatch(
            in: text,
            range: NSRange(location: 0, length: ns.length)
        ), match.numberOfRanges > 1 else { return nil }

        let range = match.range(at: 1)
        guard range.location != NSNotFound else { return nil }
        return ns.substring(with: range)
    }

    private static func stripTags(_ text: String) -> String {
        text.replacingOccurrences(
            of: "<[^>]+>",
            with: " ",
            options: .regularExpression
        )
    }

    private static func decodeHTMLEntities(_ text: String) -> String {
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
            let decRange = match.range(at: 2)
            let scalar: UInt32?

            if hexRange.location != NSNotFound {
                scalar = UInt32(ns.substring(with: hexRange), radix: 16)
            } else if decRange.location != NSNotFound {
                scalar = UInt32(ns.substring(with: decRange))
            } else {
                scalar = nil
            }

            if let scalar, let unicode = UnicodeScalar(scalar) {
                value = (value as NSString).replacingCharacters(
                    in: match.range,
                    with: String(Character(unicode))
                )
            }
        }

        return value
    }

    private static func normalizedWords(_ text: String) -> [String] {
        text
            .folding(options: [.diacriticInsensitive, .caseInsensitive], locale: .current)
            .components(separatedBy: CharacterSet.alphanumerics.inverted)
            .filter { !$0.isEmpty }
    }

    private static func searchTokens(_ text: String) -> [String] {
        normalizedWords(text).filter { $0.count >= 2 }
    }

    private static func sanitizeLucene(_ text: String) -> String {
        let invalid = CharacterSet(charactersIn: "+-&|!(){}[]^\"~*?:\\/")
        let cleaned = text.components(separatedBy: invalid).joined(separator: " ")
        return cleaned
            .split(whereSeparator: { $0.isWhitespace })
            .joined(separator: " ")
    }
}

// MARK: - Response models

private struct OpenStaxResponse: Decodable {
    let items: [OpenStaxBook]?
}

private struct OpenStaxBook: Decodable {
    let title: String?
    let book_state: String?
    let pdf_url: String?
    let authors: [OpenStaxAuthorRef]?
    let book_subjects: [OpenStaxSubject]?
    let meta: OpenStaxMeta?
}

private struct OpenStaxAuthorRef: Decodable {
    let value: OpenStaxAuthorValue?
}

private struct OpenStaxAuthorValue: Decodable {
    let name: String?
}

private struct OpenStaxSubject: Decodable {
    let subject_name: String?
}

private struct OpenStaxMeta: Decodable {
    let slug: String?
    let html_url: String?
}

private struct WikisourceResponse: Decodable {
    let query: WikisourceQuery?
}

private struct WikisourceQuery: Decodable {
    let search: [WikisourceHit]?
}

private struct WikisourceHit: Decodable {
    let title: String?
    let pageid: Int?
    let snippet: String?
}

private struct FlexibleStringList: Decodable {
    let values: [String]

    init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        if let list = try? container.decode([String].self) {
            values = list
        } else if let single = try? container.decode(String.self) {
            values = [single]
        } else if let numbers = try? container.decode([Int].self) {
            values = numbers.map(String.init)
        } else if let number = try? container.decode(Int.self) {
            values = [String(number)]
        } else {
            values = []
        }
    }
}

private struct OpenLibraryResponse: Decodable {
    let docs: [OpenLibraryDoc]
}

private struct OpenLibraryDoc: Decodable {
    let key: String?
    let title: String?
    let author_name: FlexibleStringList?
    let cover_i: Int?
    let ia: FlexibleStringList?
    let id_project_gutenberg: FlexibleStringList?
    let id_standard_ebooks: FlexibleStringList?
    let language: FlexibleStringList?
    let ebook_access: String?
}

private struct InternetArchiveResponse: Decodable {
    let response: InternetArchiveBody?
}

private struct InternetArchiveBody: Decodable {
    let docs: [InternetArchiveDoc]
}

private struct InternetArchiveDoc: Decodable {
    let identifier: String?
    let title: FlexibleStringList?
    let creator: FlexibleStringList?
    let format: FlexibleStringList?
    let language: FlexibleStringList?
    let year: FlexibleStringList?
    let downloads: Int?
    let collection: FlexibleStringList?
    let accessRestricted: Bool?

    enum CodingKeys: String, CodingKey {
        case identifier, title, creator, format, language, year, downloads, collection
        case accessRestricted = "access-restricted-item"
    }
}

private struct InternetArchiveMetadata: Decodable {
    let files: [InternetArchiveFile]?
}

private struct InternetArchiveFile: Decodable {
    let name: String?
    let format: String?
}
