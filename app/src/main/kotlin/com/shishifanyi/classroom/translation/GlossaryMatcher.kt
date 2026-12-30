package com.shishifanyi.classroom.translation

import com.shishifanyi.classroom.data.db.TermEntity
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

/**
 * Case-insensitive whole-word/phrase glossary matcher with longest-match precedence
 * (e.g., matches "SiC MOSFET" instead of only "MOSFET", "Park transformation" instead of "Park").
 */
object GlossaryMatcher {
    private val json = Json { ignoreUnknownKeys = true }

    fun match(text: String, glossary: List<TermEntity>): GlossaryMatchResult {
        if (text.isBlank() || glossary.isEmpty()) {
            return GlossaryMatchResult(emptyList(), emptyList())
        }

        // Longest terms first, deduplicating by lowercase english term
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
     * Deterministic helper for ML Kit fallback: appends concise domain term notes
     * so critical EE/EV abbreviations are never mistranslated silently.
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
