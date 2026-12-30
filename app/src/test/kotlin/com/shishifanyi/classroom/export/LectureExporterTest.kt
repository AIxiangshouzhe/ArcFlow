package com.shishifanyi.classroom.export

import com.shishifanyi.classroom.data.db.LectureSessionEntity
import com.shishifanyi.classroom.data.db.TranscriptSegmentEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LectureExporterTest {

    @Test
    fun formatsSrtAndDurationTimestamps() {
        assertEquals("00:00:05,250", LectureExporter.formatSrtTimestamp(5250L))
        assertEquals("01:02:03,009", LectureExporter.formatSrtTimestamp(3_723_009L))
        assertEquals("05:12", LectureExporter.formatDuration(312L))
        assertEquals("01:02:03", LectureExporter.formatDuration(3723L))
    }

    @Test
    fun buildsMarkdownAndSrtWithStarredSection() {
        val session = LectureSessionEntity(
            id = 1,
            courseId = 1,
            courseName = "电力电子与电机驱动",
            title = "Week 3 Inverters",
            startedAt = 1_700_000_000_000L,
            durationSec = 3600L,
            segmentCount = 2,
            summaryMarkdown = "本节主要讲解 SiC MOSFET 逆变器。"
        )
        val segments = listOf(
            TranscriptSegmentEntity(
                id = 1,
                sessionId = 1,
                seqIndex = 1,
                startOffsetMs = 10_000L,
                englishText = "Dead time prevents shoot-through.",
                chineseText = "死区时间用于防止桥臂直通。",
                isStarred = true,
                userNote = "期中必考"
            ),
            TranscriptSegmentEntity(
                id = 2,
                sessionId = 1,
                seqIndex = 2,
                startOffsetMs = 18_500L,
                englishText = "SVPWM improves DC bus utilization.",
                chineseText = "SVPWM 提高直流母线电压利用率。"
            )
        )

        val md = LectureExporter.buildMarkdown(session, segments)
        assertTrue(md.contains("# Week 3 Inverters"))
        assertTrue(md.contains("## 课后 AI 总结"))
        assertTrue(md.contains("## 重点标记回顾 (1)"))
        assertTrue(md.contains("期中必考"))

        val srt = LectureExporter.buildSrt(segments)
        assertTrue(srt.contains("00:00:10,000 --> "))
        assertTrue(srt.contains("00:00:18,500 --> "))
        assertTrue(srt.contains("死区时间用于防止桥臂直通。"))
    }
}
