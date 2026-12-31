package com.shishifanyi.classroom.export

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.shishifanyi.classroom.data.db.LectureSessionEntity
import com.shishifanyi.classroom.data.db.TranscriptSegmentEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class ExportFormat(val ext: String, val label: String, val mimeType: String) {
    MARKDOWN("md", "Markdown 笔记 (.md)", "text/markdown"),
    SRT("srt", "双语字幕 (.srt)", "application/x-subrip"),
    TXT("txt", "纯文本 (.txt)", "text/plain")
}

object LectureExporter {

    fun formatDuration(seconds: Long): String {
        val safe = seconds.coerceAtLeast(0)
        val h = safe / 3600
        val m = (safe % 3600) / 60
        val s = safe % 60
        return if (h > 0) {
            String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%02d:%02d", m, s)
        }
    }

    fun formatSrtTimestamp(offsetMs: Long): String {
        val safe = offsetMs.coerceAtLeast(0)
        val h = safe / 3_600_000
        val m = (safe % 3_600_000) / 60_000
        val s = (safe % 60_000) / 1000
        val ms = safe % 1000
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", h, m, s, ms)
    }

    fun buildMarkdown(
        session: LectureSessionEntity,
        segments: List<TranscriptSegmentEntity>
    ): String {
        val df = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        val sb = StringBuilder()
        sb.appendLine("# ${session.title}")
        sb.appendLine()
        sb.appendLine("- **课程**：${session.courseName}")
        sb.appendLine("- **开始时间**：${df.format(Date(session.startedAt))}")
        sb.appendLine("- **时长**：${formatDuration(session.durationSec)}")
        sb.appendLine("- **句数**：${segments.size}")
        sb.appendLine()

        if (session.summaryMarkdown.isNotBlank()) {
            sb.appendLine("## 课后 AI 总结")
            sb.appendLine()
            sb.appendLine(session.summaryMarkdown.trim())
            sb.appendLine()
        }

        val starred = segments.filter { it.isStarred }
        if (starred.isNotEmpty()) {
            sb.appendLine("## 重点标记回顾 (${starred.size})")
            sb.appendLine()
            for (seg in starred) {
                val ts = formatDuration(seg.startOffsetMs / 1000)
                sb.appendLine("- **[$ts]** ${seg.chineseText}")
                sb.appendLine("  > ${seg.englishText}")
                if (seg.userNote.isNotBlank()) {
                    sb.appendLine("  - 笔记：${seg.userNote}")
                }
            }
            sb.appendLine()
        }

        sb.appendLine("## 完整双语记录")
        sb.appendLine()
        for (seg in segments) {
            val ts = formatDuration(seg.startOffsetMs / 1000)
            val star = if (seg.isStarred) " ★" else ""
            sb.appendLine("### [$ts]$star")
            sb.appendLine(seg.englishText)
            sb.appendLine()
            if (seg.chineseText.isNotBlank()) {
                sb.appendLine("> ${seg.chineseText.replace("\n", "\n> ")}")
                sb.appendLine()
            }
            if (seg.userNote.isNotBlank()) {
                sb.appendLine("*笔记：${seg.userNote}*")
                sb.appendLine()
            }
        }
        return sb.toString()
    }

    fun buildPlainText(
        session: LectureSessionEntity,
        segments: List<TranscriptSegmentEntity>
    ): String {
        val sb = StringBuilder()
        sb.appendLine("${session.title} (${session.courseName})")
        sb.appendLine("时长: ${formatDuration(session.durationSec)} | 句数: ${segments.size}")
        sb.appendLine("=".repeat(40))
        sb.appendLine()
        for (seg in segments) {
            val ts = formatDuration(seg.startOffsetMs / 1000)
            val star = if (seg.isStarred) " [★]" else ""
            sb.appendLine("[$ts]$star ${seg.englishText}")
            if (seg.chineseText.isNotBlank()) {
                sb.appendLine(seg.chineseText)
            }
            if (seg.userNote.isNotBlank()) {
                sb.appendLine("笔记: ${seg.userNote}")
            }
            sb.appendLine()
        }
        return sb.toString()
    }

    fun buildSrt(segments: List<TranscriptSegmentEntity>): String {
        val sb = StringBuilder()
        for ((index, seg) in segments.withIndex()) {
            val startMs = seg.startOffsetMs.coerceAtLeast(0)
            val nextStartMs = segments.getOrNull(index + 1)?.startOffsetMs
            val estimatedEnd = startMs + maxOf(3500L, (seg.englishText.length * 70L))
            val endMs = if (nextStartMs != null && nextStartMs > startMs + 500L) {
                minOf(estimatedEnd, nextStartMs - 100L)
            } else {
                estimatedEnd
            }
            sb.appendLine(index + 1)
            sb.appendLine("${formatSrtTimestamp(startMs)} --> ${formatSrtTimestamp(endMs)}")
            sb.appendLine(seg.englishText)
            if (seg.chineseText.isNotBlank()) {
                sb.appendLine(seg.chineseText.replace("\n", " "))
            }
            sb.appendLine()
        }
        return sb.toString()
    }

    suspend fun shareExportAsync(
        context: Context,
        session: LectureSessionEntity,
        segments: List<TranscriptSegmentEntity>,
        format: ExportFormat
    ): Result<Unit> = runCatching {
        val (file, mimeType) = withContext(Dispatchers.IO) {
            val content = when (format) {
                ExportFormat.MARKDOWN -> buildMarkdown(session, segments)
                ExportFormat.SRT -> buildSrt(segments)
                ExportFormat.TXT -> buildPlainText(session, segments)
            }
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            val safeName = session.title.replace(Regex("[^a-zA-Z0-9\\u4e00-\\u9fa5_-]"), "_").take(40)
            val targetFile = File(dir, "${safeName}_${session.id}.${format.ext}")
            targetFile.writeText(content, Charsets.UTF_8)
            targetFile to format.mimeType
        }
        withContext(Dispatchers.Main) {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, session.title)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, "分享 ${format.label}").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }
    }

    fun shareExport(
        context: Context,
        session: LectureSessionEntity,
        segments: List<TranscriptSegmentEntity>,
        format: ExportFormat
    ) {
        val content = when (format) {
            ExportFormat.MARKDOWN -> buildMarkdown(session, segments)
            ExportFormat.SRT -> buildSrt(segments)
            ExportFormat.TXT -> buildPlainText(session, segments)
        }
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val safeName = session.title.replace(Regex("[^a-zA-Z0-9\\u4e00-\\u9fa5_-]"), "_").take(40)
        val file = File(dir, "${safeName}_${session.id}.${format.ext}")
        file.writeText(content, Charsets.UTF_8)

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = format.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, session.title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, "分享 ${format.label}").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }
}
