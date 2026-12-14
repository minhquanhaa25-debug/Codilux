import AVFoundation
import Combine

struct TTSVoiceOption: Identifiable {
    let id: String
    let name: String
    let language: String
}

final class TTSController: NSObject, ObservableObject, AVSpeechSynthesizerDelegate {
    @Published var isSpeaking = false
    @Published var isPaused = false

    private let synthesizer = AVSpeechSynthesizer()
    private var chunks: [String] = []
    private var index = 0
    private var rate: Float = 0.5
    private var voiceID: String?
    private var stopped = true

    override init() {
        super.init()
        synthesizer.delegate = self
    }

    static var vietnameseVoices: [TTSVoiceOption] {
        AVSpeechSynthesisVoice.speechVoices()
            .filter { $0.language.lowercased().hasPrefix("vi") }
            .map { TTSVoiceOption(id: $0.identifier, name: $0.name, language: $0.language) }
    }

    func speak(_ text: String, rate: Double, voiceID: String?) {
        let clean = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty else { return }

        stop()
        self.rate = Float(max(0.30, min(0.70, rate)))
        self.voiceID = voiceID
        chunks = Self.chunk(clean)
        index = 0
        stopped = false
        configureSession()
        speakNext()
    }

    func pauseResume() {
        if synthesizer.isPaused {
            synthesizer.continueSpeaking()
            isPaused = false
        } else if synthesizer.isSpeaking {
            synthesizer.pauseSpeaking(at: .word)
            isPaused = true
        }
    }

    func stop() {
        stopped = true
        synthesizer.stopSpeaking(at: .immediate)
        chunks = []
        index = 0
        isSpeaking = false
        isPaused = false
        try? AVAudioSession.sharedInstance().setActive(false, options: [.notifyOthersOnDeactivation])
    }

    private func speakNext() {
        guard !stopped, index < chunks.count else {
            isSpeaking = false
            isPaused = false
            stopped = true
            return
        }

        let utterance = AVSpeechUtterance(string: chunks[index])
        utterance.rate = rate
        utterance.pitchMultiplier = 1.0
        utterance.volume = 1.0
        utterance.postUtteranceDelay = 0.05

        if let voiceID, let voice = AVSpeechSynthesisVoice(identifier: voiceID) {
            utterance.voice = voice
        } else if let vietnamese = AVSpeechSynthesisVoice(language: "vi-VN") {
            utterance.voice = vietnamese
        }

        isSpeaking = true
        isPaused = false
        synthesizer.speak(utterance)
    }

    private func configureSession() {
        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(
            .playback,
            mode: .spokenAudio,
            options: [.duckOthers, .allowBluetoothA2DP]
        )
        try? session.setActive(true, options: [])
    }

    private static func chunk(_ text: String) -> [String] {
        var result: [String] = []
        var current = ""

        for word in text.split(whereSeparator: { $0 == " " || $0 == "\n" || $0 == "\t" }) {
            let piece = String(word)
            if current.count + piece.count + 1 > 420 {
                if !current.isEmpty { result.append(current) }
                current = piece
            } else {
                current += current.isEmpty ? piece : " " + piece
            }
        }

        if !current.isEmpty { result.append(current) }
        return result
    }

    func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didFinish utterance: AVSpeechUtterance) {
        DispatchQueue.main.async { [weak self] in
            guard let self, !self.stopped else { return }
            self.index += 1
            self.speakNext()
        }
    }

    func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didCancel utterance: AVSpeechUtterance) {
        DispatchQueue.main.async { [weak self] in
            guard let self, !self.stopped else { return }
            self.index += 1
            self.speakNext()
        }
    }
}
