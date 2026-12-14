import Foundation

struct ChatMessage: Codable, Identifiable, Equatable {
    var id: UUID = UUID()
    var role: String
    var content: String
}

enum AiError: LocalizedError {
    case missingKey
    case badURL
    case server(String)
    case empty

    var errorDescription: String? {
        switch self {
        case .missingKey: return "Chưa có API key cho Mèo Mực."
        case .badURL: return "Base URL chưa hợp lệ."
        case .server(let message): return message
        case .empty: return "Mèo Mực không trả lời được."
        }
    }
}

struct AiClient {
    var baseURL: String
    var apiKey: String
    var model: String

    func complete(system: String, messages: [ChatMessage]) async throws -> String {
        let key = apiKey.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !key.isEmpty else { throw AiError.missingKey }

        let base = baseURL.trimmingCharacters(in: .whitespacesAndNewlines)
        let endpoint = base.hasSuffix("/chat/completions")
            ? base
            : base.trimmingCharacters(in: CharacterSet(charactersIn: "/")) + "/chat/completions"

        guard let url = URL(string: endpoint) else { throw AiError.badURL }

        var payloadMessages: [[String: String]] = [["role": "system", "content": system]]
        for message in messages {
            payloadMessages.append(["role": message.role, "content": message.content])
        }

        let payload: [String: Any] = [
            "model": model,
            "messages": payloadMessages,
            "temperature": 0.7
        ]

        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.timeoutInterval = 45
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue("Bearer \(key)", forHTTPHeaderField: "Authorization")
        request.httpBody = try JSONSerialization.data(withJSONObject: payload)

        let (data, response) = try await URLSession.shared.data(for: request)
        guard let http = response as? HTTPURLResponse else {
            throw AiError.server("Không có phản hồi từ máy chủ AI.")
        }
        guard (200..<300).contains(http.statusCode) else {
            let body = String(data: data, encoding: .utf8)?.prefix(260) ?? ""
            throw AiError.server("AI trả lỗi HTTP \(http.statusCode). \(body)")
        }

        struct CompletionResponse: Decodable {
            struct Choice: Decodable {
                struct Message: Decodable { let content: String }
                let message: Message
            }
            let choices: [Choice]
        }

        let decoded = try JSONDecoder().decode(CompletionResponse.self, from: data)
        guard let answer = decoded.choices.first?.message.content.trimmingCharacters(in: .whitespacesAndNewlines),
              !answer.isEmpty else {
            throw AiError.empty
        }
        return answer
    }
}
