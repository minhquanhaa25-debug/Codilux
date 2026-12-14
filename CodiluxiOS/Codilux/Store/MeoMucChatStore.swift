import Foundation

final class MeoMucChatStore: ObservableObject {
    @Published var messages: [ChatMessage]

    private let fileURL: URL

    static let greeting = "Mèo Mực đây! Hỏi mình về sách đang đọc, nhờ mình gợi ý sách mới, hoặc giải thích một từ khó nhé."

    init() {
        let documents = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
        fileURL = documents.appendingPathComponent("meomuc_chat.json")

        if let data = try? Data(contentsOf: fileURL),
           let decoded = try? JSONDecoder().decode([ChatMessage].self, from: data),
           !decoded.isEmpty {
            messages = decoded
        } else {
            messages = [ChatMessage(role: "assistant", content: Self.greeting)]
        }
    }

    func add(role: String, content: String) {
        messages.append(ChatMessage(role: role, content: content))
        if messages.count > 80 {
            messages.removeFirst(messages.count - 80)
        }
        save()
    }

    func clear() {
        messages = [ChatMessage(role: "assistant", content: Self.greeting)]
        save()
    }

    private func save() {
        guard let data = try? JSONEncoder().encode(messages) else { return }
        try? data.write(to: fileURL, options: .atomic)
    }
}
