package com.shishifanyi.classroom.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeepgramParserTest {

    @Test
    fun parsesResultsTranscriptAndFlags() {
        val raw = """
            {
              "type": "Results",
              "channel_index": [0, 1],
              "duration": 2.4,
              "start": 12.5,
              "is_final": true,
              "speech_final": true,
              "channel": {
                "alternatives": [
                  {
                    "transcript": "The SiC MOSFET inverter reduces switching loss.",
                    "confidence": 0.98
                  }
                ]
              }
            }
        """.trimIndent()

        val event = DeepgramMessageParser.parse(raw)
        assertTrue(event is DeepgramEvent.TranscriptResult)
        val res = event as DeepgramEvent.TranscriptResult
        assertEquals("The SiC MOSFET inverter reduces switching loss.", res.transcript)
        assertTrue(res.isFinal)
        assertTrue(res.speechFinal)
        assertEquals(12.5, res.startSec, 0.001)
        assertEquals(2.4, res.durationSec, 0.001)
        assertEquals(0.98, res.confidence, 0.001)
    }

    @Test
    fun parsesUtteranceEnd() {
        val raw = """{"type":"UtteranceEnd","last_word_end":4.25}"""
        val event = DeepgramMessageParser.parse(raw)
        assertTrue(event is DeepgramEvent.UtteranceEnd)
        assertEquals(4.25, (event as DeepgramEvent.UtteranceEnd).lastWordEndSec, 0.001)
    }

    @Test
    fun parsesErrorMessage() {
        val raw = """{"type":"Error","err_code":"CONFIGURE_KEYTERM_LIMIT_EXCEEDED","description":"Too many keyterms"}"""
        val event = DeepgramMessageParser.parse(raw)
        assertTrue(event is DeepgramEvent.Error)
        val err = event as DeepgramEvent.Error
        assertEquals("Too many keyterms", err.message)
        assertEquals("CONFIGURE_KEYTERM_LIMIT_EXCEEDED", err.code)
    }

    @Test
    fun parsesMalformedJsonAsError() {
        val event = DeepgramMessageParser.parse("{not-json")
        assertTrue(event is DeepgramEvent.Error)
    }
}
