package com.shishifanyi.classroom.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UtteranceAssemblerTest {

    @Test
    fun emitsInterimPreviewWithoutFlushing() {
        val assembler = UtteranceAssembler()
        val out = assembler.onTranscript("The rotor", isFinal = false, speechFinal = false, eventStartOffsetMs = 1000)
        assertEquals("The rotor", out.interimDisplayText)
        assertNull(out.finalizedUtterance)
    }

    @Test
    fun flushesOnSpeechFinal() {
        val assembler = UtteranceAssembler()
        assembler.onTranscript("In a permanent magnet motor", isFinal = true, speechFinal = false, eventStartOffsetMs = 2000)
        val out = assembler.onTranscript("flux weakening increases top speed.", isFinal = true, speechFinal = true, eventStartOffsetMs = 3500)
        val utt = requireNotNull(out.finalizedUtterance)
        assertEquals("In a permanent magnet motor flux weakening increases top speed.", utt.text)
        assertEquals(2000L, utt.startOffsetMs)
        assertEquals("", out.interimDisplayText)
    }

    @Test
    fun flushesOnUtteranceEnd() {
        val assembler = UtteranceAssembler()
        assembler.onTranscript("Check the phase margin", isFinal = true, speechFinal = false, eventStartOffsetMs = 5000)
        val out = assembler.onUtteranceEnd(6500)
        val utt = requireNotNull(out.finalizedUtterance)
        assertEquals("Check the phase margin", utt.text)
        assertEquals(5000L, utt.startOffsetMs)
    }

    @Test
    fun flushesWhenAccumulatedWordsExceedLimit() {
        val assembler = UtteranceAssembler(minWordsForPunctuationFlush = 10, maxAccumulatedWords = 12)
        val longText = "one two three four five six seven eight nine ten eleven twelve thirteen"
        val out = assembler.onTranscript(longText, isFinal = true, speechFinal = false, eventStartOffsetMs = 100)
        val utt = requireNotNull(out.finalizedUtterance)
        assertEquals(longText, utt.text)
    }
}
