import Foundation

public enum ExportFormat: String, CaseIterable, Identifiable, Sendable {
    case md
    case srt
    case txt

    public var id: String { rawValue }

    public var title: String {
        switch self {
        case .md: return "Markdown (.md)"
        case .srt: return "SRT 字幕 (.srt)"
        case .txt: return "纯文本 (.txt)"
        }
    }
}

public enum LectureExporter {
    public static func formatDuration(seconds: Int) -> String {
        let safe = max(0, seconds)
        let h = safe / 3600
        let m = (safe % 3600) / 60
        let s = safe % 60
        if h > 0 {
            return String(format: "%02d:%02d:%02d", h, m, s)
        }
        return String(format: "%02d:%02d", m, s)
    }

    public static func formatDuration(ms: Int) -> String {
        formatDuration(seconds: max(0, ms) / 1000)
    }

    public static func formatSrtTimestamp(offsetMs: Int) -> String {
        let safe = max(0, offsetMs)
        let h = safe / 3_600_000
        let m = (safe % 3_600_000) / 60_000
        let s = (safe % 60_000) / 1000
        let ms = safe % 1000
        return String(format: "%02d:%02d:%02d,%03d", h, m, s, ms)
    }

    public static func buildMarkdown(session: LectureSession, segments: [TranscriptSegment]) -> String {
        let df = DateFormatter()
        df.locale = Locale(identifier: "zh_CN")
        df.dateStyle = .medium
        df.timeStyle = .medium
        let dateStr = df.string(from: Date(timeIntervalSince1970: Double(session.startedAt) / 1000.0))

        var lines: [String] = [
            "# \(session.title)",
            "",
            "- **课程**：\(session.courseName)",
            "- **开始时间**：\(dateStr)",
            "- **时长**：\(formatDuration(seconds: session.durationSec))",
            "- **句数**：\(segments.count)",
            "",
        ]

        let trimmedSummary = session.summaryMarkdown.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmedSummary.isEmpty {
            lines.append("## 课后 AI 总结")
            lines.append("")
            lines.append(trimmedSummary)
            lines.append("")
        }

        let starred = segments.filter(\.isStarred)
        if !starred.isEmpty {
            lines.append("## 重点标记回顾 (\(starred.count))")
            lines.append("")
            for seg in starred {
                lines.append("- **[\(formatDuration(ms: seg.startOffsetMs))]** \(seg.chineseText)")
                lines.append("  > \(seg.englishText)")
                let note = seg.userNote.trimmingCharacters(in: .whitespacesAndNewlines)
                if !note.isEmpty {
                    lines.append("  - 笔记：\(note)")
                }
            }
            lines.append("")
        }

        lines.append("## 完整双语记录")
        lines.append("")
        for seg in segments {
            let star = seg.isStarred ? " ★" : ""
            lines.append("### [\(formatDuration(ms: seg.startOffsetMs))]\(star)")
            lines.append(seg.englishText)
            lines.append("")
            let zh = seg.chineseText.trimmingCharacters(in: .whitespacesAndNewlines)
            if !zh.isEmpty {
                lines.append("> " + zh.replacingOccurrences(of: "\n", with: "\n> "))
                lines.append("")
            }
            let note = seg.userNote.trimmingCharacters(in: .whitespacesAndNewlines)
            if !note.isEmpty {
                lines.append("*笔记：\(note)*")
                lines.append("")
            }
        }
        return lines.joined(separator: "\n")
    }

    public static func buildSrt(segments: [TranscriptSegment]) -> String {
        var blocks: [String] = []
        for i in 0..<segments.count {
            let seg = segments[i]
            let startMs = max(0, seg.startOffsetMs)
            let nextStart = i + 1 < segments.count ? segments[i + 1].startOffsetMs : nil
            let estEnd = startMs + max(3500, seg.englishText.count * 70)
            let endMs: Int
            if let ns = nextStart, ns > startMs + 500 {
                endMs = min(estEnd, ns - 100)
            } else {
                endMs = estEnd
            }
            let zh = seg.chineseText.replacingOccurrences(of: "\n", with: " ")
            blocks.append("\(i + 1)\n\(formatSrtTimestamp(offsetMs: startMs)) --> \(formatSrtTimestamp(offsetMs: endMs))\n\(seg.englishText)\n\(zh)")
        }
        return blocks.joined(separator: "\n\n") + "\n"
    }

    public static func buildTxt(session: LectureSession, segments: [TranscriptSegment]) -> String {
        var lines: [String] = [
            "\(session.title) (\(session.courseName))",
            "时长: \(formatDuration(seconds: session.durationSec)) | 句数: \(segments.count)",
            String(repeating: "=", count: 40),
            "",
        ]
        for seg in segments {
            let star = seg.isStarred ? " [★]" : ""
            lines.append("[\(formatDuration(ms: seg.startOffsetMs))]\(star) \(seg.englishText)")
            if !seg.chineseText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                lines.append(seg.chineseText)
            }
            if !seg.userNote.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                lines.append("笔记: \(seg.userNote)")
            }
            lines.append("")
        }
        return lines.joined(separator: "\n")
    }

    public static func exportContent(session: LectureSession, segments: [TranscriptSegment], format: ExportFormat) -> String {
        switch format {
        case .md: return buildMarkdown(session: session, segments: segments)
        case .srt: return buildSrt(segments: segments)
        case .txt: return buildTxt(session: session, segments: segments)
        }
    }

    public static func writeTemporaryFile(session: LectureSession, segments: [TranscriptSegment], format: ExportFormat) throws -> URL {
        let content = exportContent(session: session, segments: segments, format: format)
        let allowed = CharacterSet.alphanumerics.union(CharacterSet(charactersIn: "_-"))
        let cleaned = String(session.title.unicodeScalars.map {
            let v = $0.value
            if allowed.contains($0) || (v >= 0x4E00 && v <= 0x9FA5) {
                return Character($0)
            }
            return "_"
        }.prefix(40))
        let baseName = cleaned.isEmpty ? "ArcFlow" : cleaned
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("\(baseName)_\(session.id).\(format.rawValue)")
        try content.write(to: url, atomically: true, encoding: .utf8)
        return url
    }
}
