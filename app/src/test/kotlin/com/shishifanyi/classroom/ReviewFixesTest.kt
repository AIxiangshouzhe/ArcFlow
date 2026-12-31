package com.shishifanyi.classroom

import com.shishifanyi.classroom.audio.UnsentAudioRingBuffer
import com.shishifanyi.classroom.translation.FreeInlineTranslator
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class ReviewFixesTest {

    @Test
    fun emptyUnsentRingBufferDrainsEmpty() {
        val buf = UnsentAudioRingBuffer(16)
        assertEquals(0, buf.sizeBytes())
        assertArrayEquals(ByteArray(0), buf.drain())
    }

    @Test
    fun unsentRingBufferDrainsInOrderAndClears() {
        val buf = UnsentAudioRingBuffer(16)
        buf.append(byteArrayOf(1, 2, 3))
        buf.append(byteArrayOf(4, 5))
        assertEquals(5, buf.sizeBytes())
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5), buf.drain())
        assertEquals(0, buf.sizeBytes())
        assertArrayEquals(ByteArray(0), buf.drain())
    }

    @Test
    fun unsentRingBufferWraparoundKeepsLatestBytesChronologically() {
        val buf = UnsentAudioRingBuffer(5)
        buf.append(byteArrayOf(1, 2, 3))
        buf.append(byteArrayOf(4, 5, 6, 7))
        assertEquals(5, buf.sizeBytes())
        assertArrayEquals(byteArrayOf(3, 4, 5, 6, 7), buf.drain())
        assertEquals(0, buf.sizeBytes())
    }

    @Test
    fun myMemoryValid200ReturnsTrimmedTranslation() {
        val json = """
            {
              "responseStatus": 200,
              "responseData": {
                "translatedText": "  永磁同步电机  "
              }
            }
        """.trimIndent()
        assertEquals("永磁同步电机", FreeInlineTranslator.extractValidMyMemoryTranslation(json))
    }

    @Test(expected = IllegalStateException::class)
    fun myMemoryRejectsSoft429Status() {
        val json = """
            {
              "responseStatus": 429,
              "responseDetails": "MYMEMORY WARNING: quota exceeded",
              "responseData": {
                "translatedText": "some text"
              }
            }
        """.trimIndent()
        FreeInlineTranslator.extractValidMyMemoryTranslation(json)
    }

    @Test(expected = IllegalStateException::class)
    fun myMemoryRejectsWarningTextWith200Status() {
        val json = """
            {
              "responseStatus": 200,
              "responseData": {
                "translatedText": "MYMEMORY WARNING: YOU USED ALL AVAILABLE FREE TRANSLATIONS FOR TODAY."
              }
            }
        """.trimIndent()
        FreeInlineTranslator.extractValidMyMemoryTranslation(json)
    }

    @Test(expected = IllegalStateException::class)
    fun myMemoryRejectsInvalidPrefixWith200Status() {
        val json = """
            {
              "responseStatus": 200,
              "responseData": {
                "translatedText": "INVALID LANGUAGE PAIR"
              }
            }
        """.trimIndent()
        FreeInlineTranslator.extractValidMyMemoryTranslation(json)
    }
}
