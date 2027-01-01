package com.shishifanyi.classroom

import com.shishifanyi.classroom.asr.UtteranceAssembler
import com.shishifanyi.classroom.audio.UnsentAudioRingBuffer
import com.shishifanyi.classroom.data.backup.BackupManager
import com.shishifanyi.classroom.translation.FreeInlineTranslator
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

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

    @Test
    fun utteranceAssemblerIsThreadSafeUnderConcurrentTranscriptAndFlush() {
        val assembler = UtteranceAssembler(minWordsForPunctuationFlush = 20, maxAccumulatedWords = 60)
        val errors = CopyOnWriteArrayList<Throwable>()
        val emitted = CopyOnWriteArrayList<String>()
        val pool = Executors.newFixedThreadPool(4)

        try {
            repeat(2) { worker ->
                pool.submit {
                    runCatching {
                        for (i in 1..200) {
                            val out = assembler.onTranscript(
                                transcript = "term_${worker}_$i",
                                isFinal = true,
                                speechFinal = (i % 7 == 0),
                                eventStartOffsetMs = i * 100L
                            )
                            out.finalizedUtterance?.let { emitted.add(it.text) }
                        }
                    }.onFailure { errors.add(it) }
                }
            }
            repeat(2) {
                pool.submit {
                    runCatching {
                        for (i in 1..200) {
                            assembler.flushAll(i * 100L)?.let { emitted.add(it.text) }
                        }
                    }.onFailure { errors.add(it) }
                }
            }
            pool.shutdown()
            assertTrue("Executor did not finish in time", pool.awaitTermination(15, TimeUnit.SECONDS))
            assembler.flushAll(99_999L)?.let { emitted.add(it.text) }
            assertTrue("Concurrent errors: $errors", errors.isEmpty())
            val totalTokens = emitted.sumOf { line -> line.split(Regex("\\s+")).count { it.isNotBlank() } }
            assertEquals(400, totalTokens)
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun backupSafeIdAllocatorHandlesMaxLongAndDuplicatesWithoutOverflow() {
        val alloc = BackupManager.SafeIdAllocator()
        assertEquals(1L, alloc.allocate(Long.MAX_VALUE))
        assertEquals(2L, alloc.allocate(0L))
        assertEquals(3L, alloc.allocate(-5L))
        assertEquals(42L, alloc.allocate(42L))
        assertEquals(4L, alloc.allocate(42L))
        assertEquals(5L, alloc.allocate(1L))
    }

    @Test
    fun backupBaseUrlFilterAllowsOnlyOfficialPresets() {
        assertEquals(
            "https://dashscope.aliyuncs.com/compatible-mode/v1/",
            BackupManager.filterTrustedBackupBaseUrl("  https://dashscope.aliyuncs.com/compatible-mode/v1/  ")
        )
        assertEquals(null, BackupManager.filterTrustedBackupBaseUrl("https://evil.example/v1"))
        assertEquals(null, BackupManager.filterTrustedBackupBaseUrl("http://api.deepseek.com/v1"))
        assertEquals(null, BackupManager.filterTrustedBackupBaseUrl(null))
    }
}
