package com.shishifanyi.classroom.asr

data class FinalUtterance(
    val text: String,
    val startOffsetMs: Long
)

data class AssemblerOutput(
    val interimDisplayText: String,
    val finalizedUtterance: FinalUtterance? = null
)

/**
 * Buffers Deepgram `is_final=true` chunks into coherent academic sentences so the LLM
 * sees complete clauses instead of choppy fragments, while keeping latency bounded.
 */
class UtteranceAssembler(
    private val minWordsForPunctuationFlush: Int = 10,
    private val maxAccumulatedWords: Int = 45
) {
    private val finalizedParts = mutableListOf<String>()
    private var currentStartOffsetMs: Long? = null

    @Synchronized
    fun onTranscript(
        transcript: String,
        isFinal: Boolean,
        speechFinal: Boolean,
        eventStartOffsetMs: Long
    ): AssemblerOutput {
        val cleaned = transcript.trim()

        if (!isFinal) {
            val preview = joinParts(finalizedParts, cleaned)
            return AssemblerOutput(interimDisplayText = preview, finalizedUtterance = null)
        }

        if (cleaned.isNotEmpty()) {
            if (currentStartOffsetMs == null) {
                currentStartOffsetMs = eventStartOffsetMs
            }
            finalizedParts.add(cleaned)
        }

        val combined = joinParts(finalizedParts, "")
        val wordCount = countWords(combined)
        val endsWithSentencePunct = combined.endsWith('.') || combined.endsWith('?') || combined.endsWith('!')

        val shouldFlush = combined.isNotEmpty() && (
            speechFinal ||
                wordCount >= maxAccumulatedWords ||
                (endsWithSentencePunct && wordCount >= minWordsForPunctuationFlush)
            )

        return if (shouldFlush) {
            val utterance = FinalUtterance(
                text = combined,
                startOffsetMs = currentStartOffsetMs ?: eventStartOffsetMs
            )
            reset()
            AssemblerOutput(interimDisplayText = "", finalizedUtterance = utterance)
        } else {
            AssemblerOutput(interimDisplayText = combined, finalizedUtterance = null)
        }
    }

    @Synchronized
    fun onUtteranceEnd(fallbackOffsetMs: Long): AssemblerOutput {
        val combined = joinParts(finalizedParts, "")
        if (combined.isEmpty()) {
            return AssemblerOutput(interimDisplayText = "", finalizedUtterance = null)
        }
        val utterance = FinalUtterance(
            text = combined,
            startOffsetMs = currentStartOffsetMs ?: fallbackOffsetMs
        )
        reset()
        return AssemblerOutput(interimDisplayText = "", finalizedUtterance = utterance)
    }

    @Synchronized
    fun flushAll(fallbackOffsetMs: Long): FinalUtterance? {
        val combined = joinParts(finalizedParts, "")
        if (combined.isEmpty()) return null
        val utterance = FinalUtterance(
            text = combined,
            startOffsetMs = currentStartOffsetMs ?: fallbackOffsetMs
        )
        reset()
        return utterance
    }

    @Synchronized
    fun reset() {
        finalizedParts.clear()
        currentStartOffsetMs = null
    }

    private fun joinParts(parts: List<String>, tail: String): String {
        val sb = StringBuilder()
        for (p in parts) {
            val trimmed = p.trim()
            if (trimmed.isNotEmpty()) {
                if (sb.isNotEmpty()) sb.append(' ')
                sb.append(trimmed)
            }
        }
        val trimmedTail = tail.trim()
        if (trimmedTail.isNotEmpty()) {
            if (sb.isNotEmpty()) sb.append(' ')
            sb.append(trimmedTail)
        }
        return sb.toString()
    }

    private fun countWords(text: String): Int {
        if (text.isBlank()) return 0
        return text.trim().split(Regex("\\s+")).size
    }
}
