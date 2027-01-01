import SwiftUI
import UIKit

/// Editorial Bilingual Utterance Row matching WebUI (.utterance) with native inline dotted-underlined EE/EV terms.
public struct UtteranceRowView: View {
    public let segment: TranscriptSegment
    public let allTerms: [GlossaryTerm]
    public let fontSize: CGFloat
    public let palette: ArcPalette
    public let searchQuery: String
    public let isCurrentSearchMatch: Bool
    public let onTapTerm: (MatchedTermRef) -> Void
    public let onToggleStar: () -> Void
    public let onEditNote: () -> Void
    public let onRetranslate: () -> Void

    @State private var pulseTranslating = false

    public var body: some View {
        let decodedTerms = segment.matchedTerms
        let englishBuilt = buildHighlightedEnglish(decodedTerms: decodedTerms)
        let fallbackChips = decodedTerms.filter { term in
            !englishBuilt.inlineKeys.contains(term.englishTerm.trimmingCharacters(in: .whitespacesAndNewlines).lowercased())
        }

        VStack(alignment: .leading, spacing: 8) {
            // Top Meta Row (timestamp + pending badge + subtle action tools)
            HStack(spacing: 8) {
                Text(LectureExporter.formatDuration(ms: segment.startOffsetMs))
                    .font(.system(size: 12, design: .monospaced).monospacedDigit())
                    .foregroundStyle(palette.textMuted)

                if !segment.isTranslating && segment.isDegraded {
                    Text("待精译")
                        .font(.system(size: 10.5, weight: .semibold))
                        .foregroundStyle(palette.warn)
                        .padding(.horizontal, 7)
                        .padding(.vertical, 2)
                        .background(palette.warnSoft, in: Capsule())
                }

                Spacer(minLength: 4)

                if !segment.translationEngine.isEmpty {
                    Text(segment.translationEngine)
                        .font(.system(size: 11))
                        .foregroundStyle(palette.textMuted)
                        .lineLimit(1)
                }

                HStack(spacing: 2) {
                    Button(action: onRetranslate) {
                        Image(systemName: "arrow.clockwise")
                            .font(.system(size: 12.5, weight: .medium))
                            .foregroundStyle(palette.textMuted)
                            .frame(width: 28, height: 28)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("重新翻译")

                    Button(action: onEditNote) {
                        Image(systemName: "pencil.line")
                            .font(.system(size: 12.5, weight: .medium))
                            .foregroundStyle(segment.userNote.isEmpty ? palette.textMuted : palette.accent)
                            .frame(width: 28, height: 28)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("课堂笔记")

                    Button(action: onToggleStar) {
                        Image(systemName: segment.isStarred ? "star.fill" : "star")
                            .font(.system(size: 13, weight: .medium))
                            .foregroundStyle(segment.isStarred ? palette.warn : palette.textMuted)
                            .frame(width: 28, height: 28)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("标记重点")
                }
            }

            // English Source Text with Inline Dotted-Underlined EE/EV Terms
            Text(englishBuilt.attributed)
                .font(.system(size: max(13, fontSize - 3)))
                .lineSpacing(4.5)
                .fixedSize(horizontal: false, vertical: true)
                .environment(\.openURL, OpenURLAction { url in
                    guard url.scheme == "arcflow-term",
                          let host = url.host,
                          let idx = Int(host),
                          idx >= 0,
                          idx < englishBuilt.lookupTerms.count
                    else { return .discarded }
                    ArcHaptics.light()
                    onTapTerm(englishBuilt.lookupTerms[idx])
                    return .handled
                })

            // Chinese Translation Text
            if segment.isTranslating {
                Text("翻译中…")
                    .font(.system(size: fontSize))
                    .foregroundStyle(palette.textMuted)
                    .opacity(pulseTranslating ? 0.45 : 0.9)
                    .onAppear {
                        withAnimation(.easeInOut(duration: 1.0).repeatForever(autoreverses: true)) {
                            pulseTranslating = true
                        }
                    }
            } else {
                Text(highlightedPlainText(segment.chineseText, defaultColor: palette.text))
                    .font(.system(size: fontSize, weight: .regular))
                    .lineSpacing(6)
                    .fixedSize(horizontal: false, vertical: true)
            }

            // Inline User Note
            if !segment.userNote.isEmpty {
                HStack(spacing: 0) {
                    RoundedRectangle(cornerRadius: 1.5)
                        .fill(palette.accent)
                        .frame(width: 2.5)
                    Text(highlightedPlainText(segment.userNote, defaultColor: palette.textSecondary))
                        .font(.system(size: 13))
                        .lineSpacing(4)
                        .padding(.leading, 10)
                        .padding(.vertical, 3)
                }
                .padding(.top, 2)
            }

            // Fallback Term Chips (only if a matched term did not appear inline)
            if !fallbackChips.isEmpty {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 6) {
                        ForEach(fallbackChips) { term in
                            Button {
                                ArcHaptics.light()
                                onTapTerm(term)
                            } label: {
                                Text("\(term.englishTerm) · \(term.chineseTranslation)")
                                    .font(.system(size: 11.5, weight: .medium))
                                    .foregroundStyle(palette.textSecondary)
                                    .padding(.horizontal, 10)
                                    .padding(.vertical, 4)
                                    .background(palette.surfaceSubtle, in: Capsule())
                                    .overlay(Capsule().stroke(palette.border, lineWidth: 0.75))
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
                .padding(.top, 2)
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .fill(isCurrentSearchMatch ? palette.warnSoft : (segment.isStarred ? palette.warn.opacity(0.055) : Color.clear))
        )
        .overlay(alignment: .leading) {
            if segment.isStarred {
                RoundedRectangle(cornerRadius: 2)
                    .fill(palette.warn)
                    .frame(width: 2.5)
                    .padding(.vertical, 14)
                    .padding(.leading, 2)
            }
        }
        .overlay(alignment: .bottom) {
            Rectangle()
                .fill(palette.border)
                .frame(height: 0.6)
                .padding(.horizontal, 14)
        }
        .contextMenu {
            Button {
                UIPasteboard.general.string = segment.chineseText
            } label: {
                Label("复制中文译文", systemImage: "doc.on.doc")
            }
            Button {
                UIPasteboard.general.string = "\(segment.englishText)\n\(segment.chineseText)"
            } label: {
                Label("复制双语对照", systemImage: "doc.on.clipboard")
            }
            Divider()
            Button(action: onToggleStar) {
                Label(segment.isStarred ? "取消重点" : "标记重点", systemImage: segment.isStarred ? "star.slash" : "star")
            }
            Button(action: onEditNote) {
                Label(segment.userNote.isEmpty ? "添加笔记" : "编辑笔记", systemImage: "pencil.line")
            }
            Button(action: onRetranslate) {
                Label("重新翻译", systemImage: "arrow.clockwise")
            }
        }
    }

    // MARK: - Attributed Inline Glossary + Search Highlighting

    private struct BuiltEnglish {
        let attributed: AttributedString
        let inlineKeys: Set<String>
        let lookupTerms: [MatchedTermRef]
    }

    private func buildHighlightedEnglish(decodedTerms: [MatchedTermRef]) -> BuiltEnglish {
        var combined: [MatchedTermRef] = []
        var seen = Set<String>()
        for t in decodedTerms + allTerms.map(\.asMatchedRef) {
            let k = t.englishTerm.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            if !k.isEmpty && seen.insert(k).inserted {
                combined.append(t)
            }
        }

        var indexByKey: [String: Int] = [:]
        for (idx, t) in combined.enumerated() {
            let k = t.englishTerm.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            if indexByKey[k] == nil { indexByKey[k] = idx }
        }

        let text = segment.englishText
        var attr = AttributedString(text)
        attr.foregroundColor = palette.textSecondary

        let matchRes = GlossaryMatcher.match(text: text, refs: combined)
        var inlineKeys = Set<String>()

        for span in matchRes.spans {
            guard let stringRange = Range(span.utf16Range, in: text),
                  let attrRange = Range(stringRange, in: attr)
            else { continue }
            let key = span.term.englishTerm.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            let idx = indexByKey[key] ?? 0
            inlineKeys.insert(key)
            attr[attrRange].link = URL(string: "arcflow-term://\(idx)")
            attr[attrRange].foregroundColor = palette.textSecondary
            attr[attrRange].underlineStyle = Text.LineStyle(pattern: .dot, color: palette.textMuted)
        }

        applySearchHighlight(to: &attr, source: text)
        return BuiltEnglish(attributed: attr, inlineKeys: inlineKeys, lookupTerms: combined)
    }

    private func highlightedPlainText(_ text: String, defaultColor: Color) -> AttributedString {
        var attr = AttributedString(text)
        attr.foregroundColor = defaultColor
        applySearchHighlight(to: &attr, source: text)
        return attr
    }

    private func applySearchHighlight(to attr: inout AttributedString, source: String) {
        let q = searchQuery.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !q.isEmpty else { return }
        var searchStart = source.startIndex
        while searchStart < source.endIndex,
              let range = source.range(of: q, options: [.caseInsensitive], range: searchStart..<source.endIndex) {
            if let attrRange = Range(range, in: attr) {
                attr[attrRange].backgroundColor = isCurrentSearchMatch ? palette.warn : palette.warn.opacity(0.28)
                if isCurrentSearchMatch {
                    attr[attrRange].foregroundColor = Color(hex: 0x111111)
                }
            }
            searchStart = range.upperBound
        }
    }
}
