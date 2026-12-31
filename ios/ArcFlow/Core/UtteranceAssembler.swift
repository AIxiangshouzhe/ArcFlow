import Foundation

public struct FinalizedUtterance: Sendable, Equatable {
    public let text: String
    public let startOffsetMs: Int
}

public struct UtteranceOutput: Sendable, Equatable {
    public let interimDisplayText: String
    public let finalizedUtterance: FinalizedUtterance?
}

public final class UtteranceAssembler {
    private let minWords: Int
    private let maxWords: Int
    private var parts: [String] = []
    private var startOffsetMs: Int?

    public init(minWordsForPunctuationFlush: Int = 10, maxAccumulatedWords: Int = 45) {
        self.minWords = minWordsForPunctuationFlush
        self.maxWords = maxAccumulatedWords
    }

    public func onTranscript(
        transcript: String,
        isFinal: Bool,
        speechFinal: Bool,
        eventStartOffsetMs: Int
    ) -> UtteranceOutput {
        let cleaned = transcript.trimmingCharacters(in: .whitespacesAndNewlines)
        if !isFinal {
            return UtteranceOutput(interimDisplayText: join(tail: cleaned), finalizedUtterance: nil)
        }
        if !cleaned.isEmpty {
            if startOffsetMs == nil { startOffsetMs = eventStartOffsetMs }
            parts.append(cleaned)
        }
        let combined = join(tail: "")
        let wordCount = combined.isEmpty ? 0 : combined.split { $0.isWhitespace }.count
        let endsPunct = combined.last.map { $0 == "." || $0 == "?" || $0 == "!" } ?? false
        let shouldFlush = !combined.isEmpty && (speechFinal || wordCount >= maxWords || (endsPunct && wordCount >= minWords))

        if shouldFlush {
            let utt = FinalizedUtterance(text: combined, startOffsetMs: startOffsetMs ?? eventStartOffsetMs)
            reset()
            return UtteranceOutput(interimDisplayText: "", finalizedUtterance: utt)
        }
        return UtteranceOutput(interimDisplayText: combined, finalizedUtterance: nil)
    }

    public func onUtteranceEnd(fallbackOffsetMs: Int) -> UtteranceOutput {
        let combined = join(tail: "")
        guard !combined.isEmpty else {
            return UtteranceOutput(interimDisplayText: "", finalizedUtterance: nil)
        }
        let utt = FinalizedUtterance(text: combined, startOffsetMs: startOffsetMs ?? fallbackOffsetMs)
        reset()
        return UtteranceOutput(interimDisplayText: "", finalizedUtterance: utt)
    }

    public func flushAll(fallbackOffsetMs: Int) -> FinalizedUtterance? {
        let combined = join(tail: "")
        guard !combined.isEmpty else { return nil }
        let utt = FinalizedUtterance(text: combined, startOffsetMs: startOffsetMs ?? fallbackOffsetMs)
        reset()
        return utt
    }

    public func reset() {
        parts.removeAll()
        startOffsetMs = nil
    }

    private func join(tail: String) -> String {
        var arr = parts
        if !tail.isEmpty { arr.append(tail) }
        return arr.joined(separator: " ").trimmingCharacters(in: .whitespacesAndNewlines)
    }
}
