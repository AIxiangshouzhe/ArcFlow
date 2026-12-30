package com.shishifanyi.classroom.translation

import com.shishifanyi.classroom.data.db.TermEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlossaryMatcherTest {

    private val glossary = listOf(
        TermEntity(id = 1, courseId = 1, englishTerm = "MOSFET", chineseTranslation = "场效应管"),
        TermEntity(id = 2, courseId = 1, englishTerm = "SiC MOSFET", chineseTranslation = "碳化硅场效应管"),
        TermEntity(id = 3, courseId = 1, englishTerm = "SOC", chineseTranslation = "荷电状态"),
        TermEntity(id = 4, courseId = 1, englishTerm = "Park transformation", chineseTranslation = "派克变换")
    )

    @Test
    fun prefersLongestMatchOverShorterSubstring() {
        val res = GlossaryMatcher.match("We choose a SiC MOSFET for the inverter.", glossary)
        assertEquals(1, res.matchedTerms.size)
        assertEquals("SiC MOSFET", res.matchedTerms.first().englishTerm)
        assertEquals(1, res.spans.size)
    }

    @Test
    fun enforcesWholeWordBoundariesAndCaseInsensitivity() {
        val res = GlossaryMatcher.match("Social society uses soc estimation and park transformation.", glossary)
        val names = res.matchedTerms.map { it.englishTerm }
        assertTrue(names.contains("SOC"))
        assertTrue(names.contains("Park transformation"))
        assertEquals(2, names.size)
    }

    @Test
    fun annotatesOfflineTranslationWithMatchedTerms() {
        val matched = GlossaryMatcher.match("The SOC drops rapidly.", glossary).matchedTerms
        val annotated = GlossaryMatcher.annotateForOfflineTranslation("电量迅速下降。", matched)
        assertTrue(annotated.contains("SOC→荷电状态"))
    }
}
