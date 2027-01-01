package com.shishifanyi.classroom

import com.shishifanyi.classroom.data.backup.BackupManager
import com.shishifanyi.classroom.data.db.CourseEntity
import com.shishifanyi.classroom.data.db.FolderEntity
import com.shishifanyi.classroom.data.db.LectureSessionEntity
import com.shishifanyi.classroom.data.db.TermEntity
import com.shishifanyi.classroom.data.db.TranscriptSegmentEntity
import com.shishifanyi.classroom.data.prefs.AppSettings
import com.shishifanyi.classroom.data.prefs.TranslationMode
import com.shishifanyi.classroom.service.LectureTranslationService
import com.shishifanyi.classroom.translation.OpenAiCompatibleTranslator
import com.shishifanyi.classroom.ui.SessionDateGrouping
import com.shishifanyi.classroom.ui.components.findSearchMatchesInSegments
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class WebUiMigrationTest {

    @Test
    fun backupRoundTripMatchesWebSchemaAndOmitsApiKeys() {
        val courses = listOf(
            CourseEntity(id = 1, name = "电力电子与电机驱动", domain = "EE & EV", isGeneral = false, createdAt = 1000L)
        )
        val terms = listOf(
            TermEntity(id = 10, courseId = 1, englishTerm = "SiC MOSFET", chineseTranslation = "碳化硅场效应管", notes = "宽禁带")
        )
        val folders = listOf(
            FolderEntity(id = 5, name = "2026 秋季课程", collapsed = false, createdAt = 1100L)
        )
        val sessions = listOf(
            LectureSessionEntity(
                id = 20,
                courseId = 1,
                courseName = "电力电子与电机驱动",
                title = "SiC 逆变器开关损耗分析",
                folderId = 5,
                startedAt = 2000L,
                endedAt = 5000L,
                durationSec = 300,
                segmentCount = 1,
                summaryMarkdown = "## 公式\n\n\$\$P_{sw} = f_{sw} E_{sw}\$\$"
            )
        )
        val segments = listOf(
            TranscriptSegmentEntity(
                id = 100,
                sessionId = 20,
                seqIndex = 1,
                startOffsetMs = 12000,
                englishText = "SiC MOSFET reduces switching loss.",
                chineseText = "碳化硅场效应管（SiC MOSFET）降低了开关损耗。",
                isStarred = true,
                userNote = "必考重点",
                translationEngine = "deepseek-chat",
                createdAt = 2500L
            )
        )
        val settings = AppSettings(
            deepgramApiKey = "SECRET_DG_KEY_SHOULD_NOT_EXPORT",
            llmApiKey = "SECRET_LLM_KEY_SHOULD_NOT_EXPORT",
            backupLlmApiKey = "SECRET_BACKUP_KEY_SHOULD_NOT_EXPORT",
            deepgramModel = "nova-3",
            translationMode = TranslationMode.AUTO,
            fontSizeSp = 18,
            cinemaDarkMode = true
        )

        val payload = BackupManager.buildPayload(courses, terms, folders, sessions, segments, settings)
        val encoded = BackupManager.encodePayload(payload)

        assertFalse("Must never export Deepgram key", encoded.contains("SECRET_DG_KEY"))
        assertFalse("Must never export LLM key", encoded.contains("SECRET_LLM_KEY"))
        assertFalse("Must never export Backup LLM key", encoded.contains("SECRET_BACKUP_KEY"))
        assertTrue(encoded.contains("\"schema\": \"arcflow-backup\""))
        assertTrue(encoded.contains("\"version\": 2"))

        val parsed = BackupManager.parseAndValidate(encoded)
        assertEquals(1, parsed.data.courses.size)
        assertEquals(1, parsed.data.terms.size)
        assertEquals(1, parsed.data.folders.size)
        assertEquals(5L, parsed.data.sessions.first().folderId)
        assertEquals(18, parsed.preferences?.fontSizePx)
        assertEquals(true, parsed.preferences?.darkMode)
    }

    @Test(expected = IllegalArgumentException::class)
    fun backupRejectsUnknownSchema() {
        BackupManager.parseAndValidate("""{"schema":"other","version":1,"data":{"courses":[{"id":1,"name":"X"}]}}""")
    }

    @Test(expected = IllegalArgumentException::class)
    fun backupRejectsEmptyCourses() {
        BackupManager.parseAndValidate("""{"schema":"arcflow-backup","version":2,"data":{"courses":[]}}""")
    }

    @Test
    fun cleanSessionTitleAppendsIncrementingNumbers() {
        assertEquals("电力电子", LectureTranslationService.generateCleanSessionTitle("电力电子", emptyList()))
        assertEquals("电力电子 2", LectureTranslationService.generateCleanSessionTitle("电力电子", listOf("电力电子")))
        assertEquals(
            "电力电子 3",
            LectureTranslationService.generateCleanSessionTitle("电力电子", listOf("电力电子", "电力电子 2"))
        )
    }

    @Test
    fun cleanAiTitleStripsPrefixQuotesAndPunctuation() {
        assertEquals(
            "SiC MOSFET 开关损耗",
            OpenAiCompatibleTranslator.cleanAiTitle("标题：「SiC MOSFET 开关损耗」。\n第二行说明")
        )
        assertEquals(
            "PMSM 矢量控制原理",
            OpenAiCompatibleTranslator.cleanAiTitle("\"PMSM 矢量控制原理\"")
        )
    }

    @Test
    fun sessionDateGroupingBucketsChronologically() {
        val now = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 31, 15, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val today = now - 3_600_000L
        val yesterday = now - 28L * 3_600_000L
        val fourDaysAgo = now - 4L * 86_400_000L
        val twoWeeksAgo = now - 14L * 86_400_000L

        assertEquals("今天", SessionDateGrouping.labelFor(today, now))
        assertEquals("昨天", SessionDateGrouping.labelFor(yesterday, now))
        assertEquals("近 7 天", SessionDateGrouping.labelFor(fourDaysAgo, now))
        assertEquals("更早", SessionDateGrouping.labelFor(twoWeeksAgo, now))
    }

    @Test
    fun inSessionSearchFindsAcrossEnglishChineseAndNotes() {
        val segs = listOf(
            TranscriptSegmentEntity(
                id = 1,
                sessionId = 1,
                seqIndex = 1,
                startOffsetMs = 0,
                englishText = "PMSM uses FOC control.",
                chineseText = "永磁同步电机使用 FOC 控制。",
                userNote = "FOC 考试重点"
            )
        )
        val hits = findSearchMatchesInSegments(segs, "foc")
        assertEquals(3, hits.size)
        assertEquals(listOf("en", "zh", "note"), hits.map { it.field })
    }

    @Test(expected = IllegalArgumentException::class)
    fun backupRejectsUnsupportedVersion() {
        BackupManager.parseAndValidate("""{"schema":"arcflow-backup","version":99,"data":{"courses":[{"id":1,"name":"EE"}]}}""")
    }

    @Test
    fun backupAcceptsExplicitNullDefaultsWithCoerceInputValues() {
        val raw = """
            {
              "schema": "arcflow-backup",
              "version": 2,
              "data": {
                "courses": [{"id": 1, "name": "Power Electronics", "domain": null}],
                "terms": [{"id": 1, "courseId": 1, "englishTerm": "FOC", "chineseTranslation": "磁场定向控制", "notes": null}],
                "folders": [{"id": 2, "name": "   "}],
                "sessions": [{"id": 3, "courseId": 1, "courseName": "Power Electronics", "title": "L1", "folderId": 2, "summaryMarkdown": null}],
                "segments": []
              }
            }
        """.trimIndent()
        val parsed = BackupManager.parseAndValidate(raw)
        assertEquals(1, parsed.data.courses.size)
        assertEquals("", parsed.data.terms.first().notes)
        assertEquals("", parsed.data.sessions.first().summaryMarkdown)
    }

    @Test
    fun safeTruncateNeverSplitsArcxPlaceholder() {
        val prefix = "a".repeat(477)
        val input = "$prefix ARCX123X trailing text"
        val out = com.shishifanyi.classroom.translation.FreeInlineTranslator.safeTruncatePreservingTokens(input, 480)
        assertFalse("Should not slice mid-ARCX token: $out", out.contains("ARCX1") && !out.contains("ARCX123X"))
    }
}
