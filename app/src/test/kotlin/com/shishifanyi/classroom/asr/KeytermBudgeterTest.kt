package com.shishifanyi.classroom.asr

import com.shishifanyi.classroom.data.db.TermEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeytermBudgeterTest {

    private fun term(en: String, boost: Boolean = true) = TermEntity(
        id = 0,
        courseId = 1,
        englishTerm = en,
        chineseTranslation = "译文",
        boostInAsr = boost
    )

    @Test
    fun nova3UsesPlainKeytermWithoutBoostSuffix() {
        val params = KeytermBudgeter.buildQueryParams(
            courseTerms = listOf(term("SiC MOSFET"), term("PMSM"), term("ignored", boost = false)),
            generalTerms = listOf(term("Thevenin equivalent")),
            model = "nova-3"
        )
        assertEquals(3, params.size)
        assertTrue(params.all { it.first == "keyterm" })
        assertTrue(params.none { it.second.contains(":") })
    }

    @Test
    fun nova3EnforcesTokenBudgetUnder350() {
        val many = (1..200).map { term("PowerElectronicsTerm$it") }
        val budget = KeytermBudgeter.selectBudget(many, emptyList(), "nova-3")
        assertTrue(budget.estimatedTokens <= KeytermBudgeter.NOVA3_TOKEN_BUDGET)
        assertTrue(budget.selectedCount < many.size)
        assertTrue(budget.isNova3)
    }

    @Test
    fun nova2UsesKeywordsWithWeightSuffix() {
        val params = KeytermBudgeter.buildQueryParams(
            courseTerms = listOf(term("IGBT"), term("SVPWM")),
            generalTerms = emptyList(),
            model = "nova-2"
        )
        assertEquals(2, params.size)
        assertTrue(params.all { it.first == "keywords" && it.second.endsWith(":2") })
        assertFalse(KeytermBudgeter.selectBudget(listOf(term("IGBT")), emptyList(), "nova-2").isNova3)
    }
}
