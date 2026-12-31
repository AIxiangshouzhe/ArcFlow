package com.shishifanyi.classroom.translation

import com.shishifanyi.classroom.data.db.TermEntity
import com.shishifanyi.classroom.data.db.TranscriptSegmentEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class MatchedTermRef(
    val englishTerm: String,
    val chineseTranslation: String,
    val keepEnglish: Boolean,
    val notes: String = ""
)

data class HighlightSpan(
    val start: Int,
    val end: Int,
    val term: TermEntity
)

data class GlossaryMatchResult(
    val matchedTerms: List<TermEntity>,
    val spans: List<HighlightSpan>
)

data class ShieldedText(
    val maskedText: String,
    val replacements: Map<Int, String>,
    val matchedTerms: List<TermEntity>
)

/**
 * Case-insensitive whole-word/phrase glossary matcher with longest-match precedence
 * (e.g., matches "SiC MOSFET" instead of only "MOSFET", "Park transformation" instead of "Park").
 * Also provides inline placeholder shielding for zero-LLM fallback translation.
 */
object GlossaryMatcher {
    private val json = Json { ignoreUnknownKeys = true }
    private val PLACEHOLDER_REGEX = Regex("(?i)\\bARCX(\\d+)X\\b")
    private val CJK_SPACE_LEFT = Regex("([\\u4e00-\\u9fa5])\\s+([\\u4e00-\\u9fa5（])")
    private val CJK_SPACE_RIGHT = Regex("(）)\\s+([\\u4e00-\\u9fa5])")

    fun match(text: String, glossary: List<TermEntity>): GlossaryMatchResult {
        if (text.isBlank() || glossary.isEmpty()) {
            return GlossaryMatchResult(emptyList(), emptyList())
        }

        val sorted = glossary
            .filter { it.englishTerm.isNotBlank() }
            .distinctBy { it.englishTerm.trim().lowercase() }
            .sortedByDescending { it.englishTerm.trim().length }

        val occupied = BooleanArray(text.length)
        val spans = mutableListOf<HighlightSpan>()
        val matched = linkedMapOf<String, TermEntity>()

        for (term in sorted) {
            val needle = term.englishTerm.trim()
            val regex = buildBoundaryRegex(needle)
            for (result in regex.findAll(text)) {
                val start = result.range.first
                val end = result.range.last + 1
                var overlaps = false
                for (i in start until end) {
                    if (occupied[i]) {
                        overlaps = true
                        break
                    }
                }
                if (!overlaps) {
                    for (i in start until end) occupied[i] = true
                    spans.add(HighlightSpan(start, end, term))
                    matched.putIfAbsent(needle.lowercase(), term)
                }
            }
        }

        spans.sortBy { it.start }
        return GlossaryMatchResult(
            matchedTerms = matched.values.toList(),
            spans = spans
        )
    }

    /**
     * Replaces matched EE/EV terminology with neutral opaque tokens (`ARCX0X`, `ARCX1X`, ...)
     * so free machine translation engines keep them intact for inline restoration.
     */
    fun shieldTerms(text: String, glossary: List<TermEntity>): ShieldedText {
        val matchResult = match(text, glossary)
        if (matchResult.spans.isEmpty()) {
            return ShieldedText(text, emptyMap(), emptyList())
        }
        val sb = StringBuilder()
        val replacements = linkedMapOf<Int, String>()
        var cursor = 0
        matchResult.spans.forEachIndexed { idx, span ->
            if (span.start > cursor) {
                sb.append(text, cursor, span.start)
            }
            val token = "ARCX${idx}X"
            val target = if (span.term.keepEnglish) {
                "${span.term.chineseTranslation}（${span.term.englishTerm}）"
            } else {
                span.term.chineseTranslation
            }
            replacements[idx] = target
            sb.append(token)
            cursor = span.end
        }
        if (cursor < text.length) {
            sb.append(text, cursor, text.length)
        }
        return ShieldedText(
            maskedText = sb.toString(),
            replacements = replacements,
            matchedTerms = matchResult.matchedTerms
        )
    }

    /**
     * Restores `ARCX<N>X` tokens inline into the translated Chinese sentence.
     * Any term whose placeholder was dropped by the MT engine is appended cleanly as a fallback note.
     */
    fun restoreTerms(translated: String, shielded: ShieldedText): String {
        if (shielded.replacements.isEmpty()) return translated.trim()
        val restoredIds = mutableSetOf<Int>()
        var result = PLACEHOLDER_REGEX.replace(translated) { m ->
            val id = m.groupValues[1].toIntOrNull()
            val value = if (id != null) shielded.replacements[id] else null
            if (id != null && value != null) {
                restoredIds.add(id)
                value
            } else {
                m.value
            }
        }
        // Tidy redundant spaces introduced around restored Chinese tokens
        result = CJK_SPACE_LEFT.replace(result, "$1$2")
        result = CJK_SPACE_RIGHT.replace(result, "$1$2")
        result = result.trim()

        val missed = shielded.replacements
            .filterKeys { it !in restoredIds }
            .values
            .distinct()
        return if (missed.isNotEmpty()) {
            "$result（含术语：${missed.joinToString("、")}）"
        } else {
            result
        }
    }

    fun isDegradedSegment(segment: TranscriptSegmentEntity): Boolean {
        val eng = segment.translationEngine
        if (eng.isBlank()) return segment.chineseText.isBlank() || segment.chineseText == "翻译中…"
        return eng.contains("免费") ||
            eng.contains("降级") ||
            eng.contains("失败") ||
            eng.contains("离线") ||
            eng.contains("待配置") ||
            eng.contains("未配置")
    }

    private fun buildBoundaryRegex(term: String): Regex {
        val escaped = Regex.escape(term)
        val prefix = if (term.first().isLetterOrDigit()) "(?<![A-Za-z0-9])" else ""
        val suffix = if (term.last().isLetterOrDigit()) "(?![A-Za-z0-9])" else ""
        return Regex("$prefix$escaped$suffix", RegexOption.IGNORE_CASE)
    }

    fun encodeMatchedTerms(terms: List<TermEntity>): String {
        val refs = terms.map {
            MatchedTermRef(
                englishTerm = it.englishTerm,
                chineseTranslation = it.chineseTranslation,
                keepEnglish = it.keepEnglish,
                notes = it.notes
            )
        }
        return json.encodeToString(refs)
    }

    fun decodeMatchedTerms(rawJson: String): List<MatchedTermRef> {
        if (rawJson.isBlank() || rawJson == "[]") return emptyList()
        return runCatching { json.decodeFromString<List<MatchedTermRef>>(rawJson) }
            .getOrDefault(emptyList())
    }

    /**
     * Kept for backwards unit-test/reference compatibility.
     */
    fun annotateForOfflineTranslation(baseChinese: String, matchedTerms: List<TermEntity>): String {
        if (matchedTerms.isEmpty()) return baseChinese
        val glossaryHint = matchedTerms.take(5).joinToString("；") { term ->
            "${term.englishTerm}→${term.chineseTranslation}"
        }
        return if (baseChinese.isBlank()) {
            "【术语：$glossaryHint】"
        } else {
            "$baseChinese\n【术语：$glossaryHint】"
        }
    }
}
