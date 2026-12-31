package com.shishifanyi.classroom.translation

import com.shishifanyi.classroom.data.db.TermEntity
import com.shishifanyi.classroom.data.db.TranscriptSegmentEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlossaryMatcherTest {

    private val glossary = listOf(
        TermEntity(id = 1, courseId = 1, englishTerm = "MOSFET", chineseTranslation = "场效应管", keepEnglish = true),
        TermEntity(id = 2, courseId = 1, englishTerm = "SiC MOSFET", chineseTranslation = "碳化硅场效应管", keepEnglish = true),
        TermEntity(id = 3, courseId = 1, englishTerm = "SOC", chineseTranslation = "荷电状态", keepEnglish = false),
        TermEntity(id = 4, courseId = 1, englishTerm = "Park transformation", chineseTranslation = "派克变换", keepEnglish = true)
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
    fun shieldsAndRestoresTermsInline() {
        val shielded = GlossaryMatcher.shieldTerms("The SiC MOSFET controls SOC cleanly.", glossary)
        assertEquals("The ARCX0X controls ARCX1X cleanly.", shielded.maskedText)

        // Simulate MT output lowercasing one placeholder and keeping another
        val restored = GlossaryMatcher.restoreTerms("arcx0x 控制 ARCX1X 很平稳。", shielded)
        assertTrue(restored.contains("碳化硅场效应管（SiC MOSFET）"))
        assertTrue(restored.contains("荷电状态"))
        assertFalse(restored.contains("含术语："))
    }

    @Test
    fun appendsDroppedTermsSafelyWhenPlaceholderLost() {
        val shielded = GlossaryMatcher.shieldTerms("The SiC MOSFET controls SOC.", glossary)
        val restored = GlossaryMatcher.restoreTerms("该器件控制 ARCX1X。", shielded)
        assertTrue(restored.contains("荷电状态"))
        assertTrue(restored.contains("含术语：碳化硅场效应管（SiC MOSFET）"))
    }

    @Test
    fun detectsDegradedSegmentsAccurately() {
        val freeSeg = TranscriptSegmentEntity(
            id = 1, sessionId = 1, seqIndex = 1, startOffsetMs = 0,
            englishText = "Hi", chineseText = "你好", translationEngine = "免费直译"
        )
        val fallbackSeg = freeSeg.copy(translationEngine = "降级直译")
        val failSeg = freeSeg.copy(translationEngine = "LLM 失败")
        val llmSeg = freeSeg.copy(translationEngine = "deepseek-chat")
        val backupSeg = freeSeg.copy(translationEngine = "备·glm-4-flash")

        assertTrue(GlossaryMatcher.isDegradedSegment(freeSeg))
        assertTrue(GlossaryMatcher.isDegradedSegment(fallbackSeg))
        assertTrue(GlossaryMatcher.isDegradedSegment(failSeg))
        assertFalse(GlossaryMatcher.isDegradedSegment(llmSeg))
        assertFalse(GlossaryMatcher.isDegradedSegment(backupSeg))
    }
}
