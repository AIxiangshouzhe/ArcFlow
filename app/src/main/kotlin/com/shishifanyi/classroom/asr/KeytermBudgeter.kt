package com.shishifanyi.classroom.asr

import com.shishifanyi.classroom.data.db.TermEntity
import java.net.URLEncoder

data class KeytermBudgetStats(
    val selectedTerms: List<String>,
    val selectedCount: Int,
    val totalEnabledCount: Int,
    val estimatedTokens: Int,
    val tokenLimit: Int,
    val isNova3: Boolean
)

/**
 * Budgets EE & EV terminology strictly inside Deepgram limits:
 * - Nova-3: plain `keyterm` query params (NO `:boost` weight suffix), <= 350 est. tokens
 *   (safe headroom under Deepgram's 500-token hard limit).
 * - Nova-2: `keywords=<term>:2` query params, capped at 80 terms.
 */
object KeytermBudgeter {
    const val NOVA3_TOKEN_BUDGET = 350
    const val NOVA2_MAX_KEYWORDS = 80
    private const val MAX_QUERY_SEGMENT_CHARS = 3500

    fun estimateTokens(term: String): Int {
        val cleaned = term.trim()
        if (cleaned.isEmpty()) return 0
        val words = cleaned.split(Regex("\\s+")).filter { it.isNotEmpty() }
        var total = 0
        for (w in words) {
            // Subword-conservative estimate: acronyms, hyphens, and long technical words take more tokens
            val subPieces = w.split('-', '_', '/').count { it.isNotEmpty() }
            val lenEstimate = (w.length + 3) / 4
            total += maxOf(1, subPieces, lenEstimate)
        }
        return total
    }

    fun selectBudget(
        courseTerms: List<TermEntity>,
        generalTerms: List<TermEntity>,
        model: String
    ): KeytermBudgetStats {
        val isNova3 = model.lowercase().startsWith("nova-3")
        val enabledPrimary = courseTerms
            .filter { it.boostInAsr && it.englishTerm.isNotBlank() }
            .map { it.englishTerm.trim() }
        val enabledGeneral = generalTerms
            .filter { it.boostInAsr && it.englishTerm.isNotBlank() }
            .map { it.englishTerm.trim() }

        val seen = linkedSetOf<String>()
        val candidates = mutableListOf<String>()
        for (t in enabledPrimary + enabledGeneral) {
            val key = t.lowercase()
            if (seen.add(key)) {
                candidates.add(t)
            }
        }

        val tokenLimit = if (isNova3) NOVA3_TOKEN_BUDGET else NOVA2_MAX_KEYWORDS
        val selected = mutableListOf<String>()
        var usedTokens = 0
        var urlChars = 0

        for (term in candidates) {
            val cost = if (isNova3) estimateTokens(term) else 1
            if (cost == 0) continue
            val encodedLen = URLEncoder.encode(term, "UTF-8").length + if (isNova3) 10 else 13
            if (usedTokens + cost > tokenLimit) continue
            if (urlChars + encodedLen > MAX_QUERY_SEGMENT_CHARS) continue
            selected.add(term)
            usedTokens += cost
            urlChars += encodedLen
        }

        return KeytermBudgetStats(
            selectedTerms = selected,
            selectedCount = selected.size,
            totalEnabledCount = candidates.size,
            estimatedTokens = usedTokens,
            tokenLimit = tokenLimit,
            isNova3 = isNova3
        )
    }

    /**
     * Returns query parameter pairs `(name, value)` ready to append to Deepgram WebSocket URL.
     */
    fun buildQueryParams(
        courseTerms: List<TermEntity>,
        generalTerms: List<TermEntity>,
        model: String
    ): List<Pair<String, String>> {
        val budget = selectBudget(courseTerms, generalTerms, model)
        return if (budget.isNova3) {
            // Nova-3 MUST use plain `keyterm` without `:boost` suffix
            budget.selectedTerms.map { "keyterm" to it }
        } else {
            // Nova-2 uses `keywords=<term>:2`
            budget.selectedTerms.map { "keywords" to "$it:2" }
        }
    }
}
