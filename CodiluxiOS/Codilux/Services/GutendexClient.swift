import Foundation

struct GutendexAuthor: Decodable {
    let name: String
}

struct GutendexBook: Decodable, Identifiable {
    let id: Int
    let title: String
    let authors: [GutendexAuthor]
    let languages: [String]
    let formats: [String: String]
    let downloadCount: Int?

    enum CodingKeys: String, CodingKey {
        case id, title, authors, languages, formats
        case downloadCount = "download_count"
    }

    var authorLine: String {
        let names = authors.map(\.name).filter { !$0.isEmpty }
        return names.isEmpty ? "Không rõ tác giả" : names.joined(separator: ", ")
    }

    var languageLine: String {
        languages.map { $0.uppercased() }.joined(separator: " · ")
    }
}

struct GutendexResponse: Decodable {
    let count: Int
    let next: String?
    let results: [GutendexBook]
}

enum GutendexError: LocalizedError {
    case badResponse
    case noEpub

    var errorDescription: String? {
        switch self {
        case .badResponse: return "Không kết nối được Project Gutenberg."
        case .noEpub: return "Sách này không có bản EPUB công khai."
        }
    }
}

enum GutendexClient {
    static func search(_ query: String) async throws -> [GutendexBook] {
        var components = URLComponents(string: "https://gutendex.com/books")
        components?.queryItems = [URLQueryItem(name: "search", value: query)]
        guard let url = components?.url else { throw GutendexError.badResponse }

        var request = URLRequest(url: url)
        request.timeoutInterval = 25
        request.setValue("Codilux-iOS/0.1", forHTTPHeaderField: "User-Agent")

        let (data, response) = try await URLSession.shared.data(for: request)
        guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode) else {
            throw GutendexError.badResponse
        }
        return try JSONDecoder().decode(GutendexResponse.self, from: data).results
    }

    static func epubURL(for book: GutendexBook) -> URL? {
        let preferred = book.formats
            .filter { $0.key.lowercased().contains("epub") || $0.value.lowercased().hasSuffix(".epub") }
            .sorted { $0.key.contains("epub+zip") && !$1.key.contains("epub+zip") }
            .first?.value

        guard let preferred else { return nil }
        return secureURL(preferred)
    }

    static func coverURL(for book: GutendexBook) -> URL? {
        guard let raw = book.formats["image/jpeg"] else { return nil }
        return secureURL(raw)
    }

    static func download(_ url: URL) async throws -> URL {
        var request = URLRequest(url: url)
        request.timeoutInterval = 60
        let (data, response) = try await URLSession.shared.data(for: request)
        guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode), !data.isEmpty else {
            throw GutendexError.badResponse
        }

        let temp = FileManager.default.temporaryDirectory
            .appendingPathComponent("gutenberg-\(UUID().uuidString).epub")
        try data.write(to: temp, options: .atomic)
        return temp
    }

    private static func secureURL(_ raw: String) -> URL? {
        var value = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if value.lowercased().hasPrefix("http://") {
            value = "https://" + value.dropFirst("http://".count)
        }
        return URL(string: value)
    }
}
