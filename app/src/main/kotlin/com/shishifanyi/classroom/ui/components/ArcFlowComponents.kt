package com.shishifanyi.classroom.ui.components

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color as AndroidColor
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.shishifanyi.classroom.asr.AsrConnectionState
import com.shishifanyi.classroom.data.db.TermEntity
import com.shishifanyi.classroom.data.db.TranscriptSegmentEntity
import com.shishifanyi.classroom.export.LectureExporter
import com.shishifanyi.classroom.translation.GlossaryMatcher
import com.shishifanyi.classroom.translation.MatchedTermRef
import com.shishifanyi.classroom.ui.theme.ArcFlowTheme
import java.io.ByteArrayInputStream
import kotlin.math.abs
import kotlin.math.sin

/**
 * Minimalist dual overlapping acoustic arc mark matching docs/icon.svg.
 */
@Composable
fun ArcFlowMark(
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    tint: Color = ArcFlowTheme.colors.text,
    strokeRatio: Float = 2.4f / 32f
) {
    Canvas(modifier = modifier.size(size)) {
        val sx = this.size.width / 32f
        val sy = this.size.height / 32f
        val sw = this.size.width * strokeRatio

        val secondary = Path().apply {
            moveTo(12.2f * sx, 23.2f * sy)
            cubicTo(16.2f * sx, 5.2f * sy, 24.4f * sx, 5.2f * sy, 28.4f * sx, 23.2f * sy)
        }
        drawPath(
            path = secondary,
            color = tint.copy(alpha = 0.36f),
            style = Stroke(width = sw, cap = StrokeCap.Round)
        )

        val primary = Path().apply {
            moveTo(3.6f * sx, 23.2f * sy)
            cubicTo(7.6f * sx, 5.2f * sy, 15.8f * sx, 5.2f * sy, 19.8f * sx, 23.2f * sy)
        }
        drawPath(
            path = primary,
            color = tint,
            style = Stroke(width = sw, cap = StrokeCap.Round)
        )
    }
}

/**
 * Compact 7-bar responsive acoustic equalizer matching Web UI #eqWaveform.
 */
@Composable
fun ArcAcousticEqualizer(
    level: Float,
    isPaused: Boolean,
    tick: Long,
    modifier: Modifier = Modifier
) {
    val colors = ArcFlowTheme.colors
    val barCount = 7
    Canvas(modifier = modifier.width(34.dp).height(18.dp)) {
        val clamped = if (isPaused) 0f else level.coerceIn(0f, 1f)
        val gap = 2.5.dp.toPx()
        val barWidth = ((size.width - gap * (barCount - 1)) / barCount).coerceAtLeast(2.dp.toPx())
        val mid = (barCount - 1) / 2f
        val active = clamped > 0.04f
        val barColor = if (active) colors.live else colors.textMuted.copy(alpha = 0.45f)

        for (i in 0 until barCount) {
            val bell = 1f - abs(i - mid) / (mid + 1.4f)
            val wave = (0.55f + 0.45f * sin(tick * 1.3 + i * 0.78)).toFloat()
            val minH = 4.dp.toPx()
            val barH = if (clamped < 0.01f) minH else (minH + clamped * bell * wave * (size.height - minH))
            val top = (size.height - barH) / 2f
            drawRoundRect(
                color = barColor,
                topLeft = Offset(i * (barWidth + gap), top),
                size = Size(barWidth, barH),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}

/**
 * Clean 7dp status dot with subtle halo when connected.
 */
@Composable
fun ArcStatusDot(
    state: AsrConnectionState,
    isPaused: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = ArcFlowTheme.colors
    val dotColor = when {
        isPaused -> colors.warn
        state == AsrConnectionState.CONNECTED -> colors.live
        state == AsrConnectionState.CONNECTING || state == AsrConnectionState.RECONNECTING -> colors.warn
        state == AsrConnectionState.ERROR -> colors.danger
        else -> colors.textMuted
    }
    val showHalo = !isPaused && state == AsrConnectionState.CONNECTED
    Box(
        modifier = modifier.size(13.dp),
        contentAlignment = Alignment.Center
    ) {
        if (showHalo) {
            Box(
                modifier = Modifier
                    .size(13.dp)
                    .clip(CircleShape)
                    .background(colors.liveSoft)
            )
        }
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
    }
}

/**
 * Flat capsule segmented control matching Web UI .seg-control.
 */
@Composable
fun <T> ArcSegmentedControl(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val colors = ArcFlowTheme.colors
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = colors.surfaceSubtle,
        border = BorderStroke(1.dp, colors.border)
    ) {
        Row(
            modifier = Modifier.padding(if (compact) 2.dp else 3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            options.forEach { (value, label) ->
                val isSelected = value == selected
                Surface(
                    shape = CircleShape,
                    color = if (isSelected) colors.surfaceElevated else Color.Transparent,
                    border = if (isSelected) BorderStroke(1.dp, colors.borderStrong) else null,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { onSelect(value) }
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = if (compact) 12.sp else 12.5.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                        ),
                        color = if (isSelected) colors.text else colors.textSecondary,
                        maxLines = 1,
                        modifier = Modifier.padding(
                            horizontal = if (compact) 11.dp else 13.dp,
                            vertical = if (compact) 5.dp else 6.dp
                        )
                    )
                }
            }
        }
    }
}

/**
 * Search highlight helper shared across English, Chinese, and User Note text.
 */
data class SearchMatchLocation(
    val segmentId: Long,
    val field: String, // "en" | "zh" | "note"
    val start: Int,
    val end: Int
)

fun findSearchMatchesInSegments(
    segments: List<TranscriptSegmentEntity>,
    query: String
): List<SearchMatchLocation> {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return emptyList()
    val results = mutableListOf<SearchMatchLocation>()
    fun collect(segId: Long, field: String, text: String) {
        if (text.isEmpty()) return
        val lower = text.lowercase()
        var pos = 0
        while (true) {
            val hit = lower.indexOf(q, pos)
            if (hit < 0) break
            results.add(SearchMatchLocation(segId, field, hit, hit + q.length))
            pos = hit + q.length
        }
    }
    for (seg in segments) {
        collect(seg.id, "en", seg.englishText)
        collect(seg.id, "zh", seg.chineseText)
        if (seg.userNote.isNotBlank()) collect(seg.id, "note", seg.userNote)
    }
    return results
}

private fun buildHighlightedPlainText(
    text: String,
    searchQuery: String,
    activeMatchRange: IntRange?,
    hitBg: Color,
    activeBg: Color,
    activeText: Color
): AnnotatedString {
    val q = searchQuery.trim().lowercase()
    if (q.isEmpty()) return AnnotatedString(text)
    val lower = text.lowercase()
    return buildAnnotatedString {
        append(text)
        var pos = 0
        while (true) {
            val hit = lower.indexOf(q, pos)
            if (hit < 0) break
            val end = hit + q.length
            val isActive = activeMatchRange != null && activeMatchRange.first == hit && activeMatchRange.last == end - 1
            addStyle(
                style = if (isActive) SpanStyle(background = activeBg, color = activeText)
                else SpanStyle(background = hitBg),
                start = hit,
                end = end
            )
            pos = end
        }
    }
}

/**
 * Editorial bilingual transcript stream item matching Web UI .utterance:
 * - Zero heavy cards; crisp hairline dividers
 * - Inline dotted-underline glossary terms (clickable to inspect definition)
 * - Optional in-session search highlighting
 * - Warm amber left bar + soft tint when starred
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ArcEditorialUtterance(
    segment: TranscriptSegmentEntity,
    allTerms: List<TermEntity>,
    fontSizeSp: Int,
    onToggleStar: () -> Unit,
    onEditNote: () -> Unit,
    onRetranslate: () -> Unit,
    onTermClick: (MatchedTermRef) -> Unit,
    modifier: Modifier = Modifier,
    showTopDivider: Boolean = true,
    searchQuery: String = "",
    activeSearchMatch: SearchMatchLocation? = null
) {
    val colors = ArcFlowTheme.colors
    val matchedRefs = remember(segment.matchedTermsJson) {
        GlossaryMatcher.decodeMatchedTerms(segment.matchedTermsJson)
    }

    // Merge segment matchedTerms with global allTerms so cross-course/newly-added terms also highlight inline
    val inlineData = remember(segment.englishText, matchedRefs, allTerms) {
        val combined = mutableListOf<TermEntity>()
        val seen = HashSet<String>()
        for (ref in matchedRefs) {
            val key = ref.englishTerm.trim().lowercase()
            if (key.isNotEmpty() && seen.add(key)) {
                combined.add(
                    TermEntity(
                        courseId = 0L,
                        englishTerm = ref.englishTerm,
                        chineseTranslation = ref.chineseTranslation,
                        keepEnglish = ref.keepEnglish,
                        boostInAsr = true,
                        notes = ref.notes
                    )
                )
            }
        }
        for (t in allTerms) {
            val key = t.englishTerm.trim().lowercase()
            if (key.isNotEmpty() && seen.add(key)) {
                combined.add(t)
            }
        }
        val matchRes = GlossaryMatcher.match(segment.englishText, combined)
        val inlineKeys = matchRes.spans.mapTo(HashSet()) { it.term.englishTerm.trim().lowercase() }
        val fallbackChips = matchedRefs.filter { it.englishTerm.trim().lowercase() !in inlineKeys }
        Triple(matchRes.spans, fallbackChips, combined)
    }

    val spans = inlineData.first
    val fallbackChips = inlineData.second
    val isTranslating = segment.chineseText.isBlank() || segment.chineseText == "翻译中…"
    val isDegraded = !isTranslating && GlossaryMatcher.isDegradedSegment(segment)

    val pulseAlpha = if (isTranslating) {
        val inf = rememberInfiniteTransition(label = "translatingPulse")
        val a by inf.animateFloat(
            initialValue = 0.45f,
            targetValue = 0.92f,
            animationSpec = infiniteRepeatable(tween(750), RepeatMode.Reverse),
            label = "alpha"
        )
        a
    } else 1f

    val hitBg = colors.warn.copy(alpha = 0.28f)
    val activeBg = colors.warn
    val activeTextColor = Color(0xFF111111)

    val activeEnRange = if (activeSearchMatch?.segmentId == segment.id && activeSearchMatch.field == "en") {
        activeSearchMatch.start until activeSearchMatch.end
    } else null
    val activeZhRange = if (activeSearchMatch?.segmentId == segment.id && activeSearchMatch.field == "zh") {
        activeSearchMatch.start until activeSearchMatch.end
    } else null
    val activeNoteRange = if (activeSearchMatch?.segmentId == segment.id && activeSearchMatch.field == "note") {
        activeSearchMatch.start until activeSearchMatch.end
    } else null

    val englishAnnotated = remember(segment.englishText, spans, searchQuery, activeEnRange, colors.isDark) {
        buildAnnotatedString {
            append(segment.englishText)
            // Apply inline clickable glossary term links
            spans.forEachIndexed { idx, span ->
                val ref = MatchedTermRef(
                    englishTerm = span.term.englishTerm,
                    chineseTranslation = span.term.chineseTranslation,
                    keepEnglish = span.term.keepEnglish,
                    notes = span.term.notes
                )
                addLink(
                    clickable = LinkAnnotation.Clickable(
                        tag = "term_$idx",
                        linkInteractionListener = { onTermClick(ref) }
                    ),
                    start = span.start,
                    end = span.end
                )
            }
            // Apply search hit highlights on top
            val q = searchQuery.trim().lowercase()
            if (q.isNotEmpty()) {
                val lower = segment.englishText.lowercase()
                var pos = 0
                while (true) {
                    val hit = lower.indexOf(q, pos)
                    if (hit < 0) break
                    val end = hit + q.length
                    val isActive = activeEnRange != null && activeEnRange.first == hit && activeEnRange.last == end - 1
                    addStyle(
                        style = if (isActive) SpanStyle(background = activeBg, color = activeTextColor)
                        else SpanStyle(background = hitBg),
                        start = hit,
                        end = end
                    )
                    pos = end
                }
            }
        }
    }

    val chineseAnnotated = remember(segment.chineseText, searchQuery, activeZhRange, colors.isDark) {
        val text = segment.chineseText.ifBlank { "翻译中…" }
        buildHighlightedPlainText(text, searchQuery, activeZhRange, hitBg, activeBg, activeTextColor)
    }

    val noteAnnotated = remember(segment.userNote, searchQuery, activeNoteRange, colors.isDark) {
        buildHighlightedPlainText(segment.userNote, searchQuery, activeNoteRange, hitBg, activeBg, activeTextColor)
    }

    var enLayoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(if (segment.isStarred) colors.warn.copy(alpha = 0.055f) else Color.Transparent)
    ) {
        if (showTopDivider) {
            HorizontalDivider(thickness = 0.8.dp, color = colors.border)
        }
        Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            if (segment.isStarred) {
                Box(
                    modifier = Modifier
                        .width(2.5.dp)
                        .fillMaxHeight()
                        .padding(vertical = 14.dp)
                        .clip(RoundedCornerShape(topEnd = 2.dp, bottomEnd = 2.dp))
                        .background(colors.warn)
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(
                        start = if (segment.isStarred) 13.5.dp else 16.dp,
                        end = 14.dp,
                        top = 14.dp,
                        bottom = 10.dp
                    )
            ) {
                // Compact gutter header: timestamp + optional 待精译 + engine label
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = LectureExporter.formatDuration(segment.startOffsetMs / 1000),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp
                            ),
                            color = colors.textMuted
                        )
                        if (isDegraded) {
                            Surface(
                                shape = CircleShape,
                                color = colors.warnSoft
                            ) {
                                Text(
                                    text = "待精译",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                    color = colors.warn,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.5.dp)
                                )
                            }
                        }
                    }

                    if (segment.translationEngine.isNotBlank()) {
                        Text(
                            text = segment.translationEngine,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = colors.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))

                // English source line with real dotted underlines on matched glossary terms
                val dotColor = colors.textMuted
                Text(
                    text = englishAnnotated,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = (fontSizeSp - 3).coerceAtLeast(13).sp,
                        lineHeight = ((fontSizeSp - 3).coerceAtLeast(13) * 1.56f).sp,
                        color = colors.textSecondary
                    ),
                    onTextLayout = { enLayoutResult = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .drawBehind {
                            val layout = enLayoutResult ?: return@drawBehind
                            if (spans.isEmpty()) return@drawBehind
                            val strokePx = 1.3.dp.toPx()
                            val dashEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()), 0f)
                            val yOffset = 2.dp.toPx()
                            for (span in spans) {
                                if (span.start >= layout.layoutInput.text.length) continue
                                val endIdx = (span.end - 1).coerceAtMost(layout.layoutInput.text.length - 1)
                                val startLine = layout.getLineForOffset(span.start)
                                val endLine = layout.getLineForOffset(endIdx)
                                for (line in startLine..endLine) {
                                    val segStart = if (line == startLine) span.start else layout.getLineStart(line)
                                    val segEnd = if (line == endLine) endIdx else (layout.getLineEnd(line, true) - 1).coerceAtLeast(segStart)
                                    val leftBox = layout.getBoundingBox(segStart)
                                    val rightBox = layout.getBoundingBox(segEnd)
                                    val y = (maxOf(leftBox.bottom, rightBox.bottom) - yOffset).coerceAtMost(size.height)
                                    drawLine(
                                        color = dotColor,
                                        start = Offset(leftBox.left, y),
                                        end = Offset(rightBox.right, y),
                                        strokeWidth = strokePx,
                                        pathEffect = dashEffect
                                    )
                                }
                            }
                        }
                )

                Spacer(Modifier.height(6.dp))

                // Chinese translation line
                Text(
                    text = chineseAnnotated,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = fontSizeSp.sp,
                        lineHeight = (fontSizeSp * 1.68f).sp,
                        fontWeight = FontWeight.Normal,
                        color = if (isTranslating) colors.textMuted else colors.text
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .alpha(pulseAlpha)
                )

                // User classroom note (left blue accent rule)
                if (segment.userNote.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(2.dp)
                                .fillMaxHeight()
                                .background(colors.accent)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = noteAnnotated,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 13.sp,
                                lineHeight = 20.sp
                            ),
                            color = colors.textSecondary,
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                    }
                }

                // Footer row: fallback term chips + subtle action tools (ChatGPT / Gemini style)
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    if (fallbackChips.isNotEmpty()) {
                        FlowRow(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            fallbackChips.forEach { term ->
                                Surface(
                                    shape = CircleShape,
                                    color = colors.surfaceSubtle,
                                    border = BorderStroke(0.8.dp, colors.border),
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { onTermClick(term) }
                                ) {
                                    Text(
                                        text = "${term.englishTerm} · ${term.chineseTranslation}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                                        color = colors.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        IconButton(onClick = onRetranslate, modifier = Modifier.size(32.dp)) {
                            Icon(
                                Icons.Rounded.Refresh,
                                contentDescription = "重新翻译",
                                tint = colors.textMuted,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        IconButton(onClick = onEditNote, modifier = Modifier.size(32.dp)) {
                            Icon(
                                Icons.Rounded.EditNote,
                                contentDescription = "课堂笔记",
                                tint = if (segment.userNote.isNotBlank()) colors.accent else colors.textMuted,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                        IconButton(onClick = onToggleStar, modifier = Modifier.size(32.dp)) {
                            Icon(
                                if (segment.isStarred) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                                contentDescription = "标记重点",
                                tint = if (segment.isStarred) colors.warn else colors.textMuted,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Live streaming utterance rendered inline at the bottom of the transcript flow (matching Web UI #interimBar).
 */
@Composable
fun ArcInlineInterimUtterance(
    elapsedSeconds: Long,
    interimText: String,
    modifier: Modifier = Modifier
) {
    val colors = ArcFlowTheme.colors
    val infinite = rememberInfiniteTransition(label = "liveInterim")
    val dotAlpha by infinite.animateFloat(
        initialValue = 1f,
        targetValue = 0.45f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "dotAlpha"
    )
    val caretAlpha by infinite.animateFloat(
        initialValue = 0.85f,
        targetValue = 0.0f,
        animationSpec = infiniteRepeatable(tween(520), RepeatMode.Reverse),
        label = "caretAlpha"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .drawBehind {
                drawLine(
                    color = colors.borderStrong,
                    start = Offset(16.dp.toPx(), 0f),
                    end = Offset(size.width - 16.dp.toPx(), 0f),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx()), 0f)
                )
            }
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .alpha(dotAlpha),
                contentAlignment = Alignment.Center
            ) {
                Box(modifier = Modifier.size(12.dp).clip(CircleShape).background(colors.liveSoft))
                Box(modifier = Modifier.size(6.5.dp).clip(CircleShape).background(colors.live))
            }
            Text(
                text = LectureExporter.formatDuration(elapsedSeconds),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp
                ),
                color = colors.textMuted
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = interimText.ifBlank { "正在聆听…" },
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = 15.sp,
                    lineHeight = 24.sp
                ),
                color = colors.textSecondary,
                modifier = Modifier.weight(1f, fill = false)
            )
            Spacer(Modifier.width(4.dp))
            Box(
                modifier = Modifier
                    .padding(bottom = 4.dp)
                    .width(2.dp)
                    .height(15.dp)
                    .alpha(caretAlpha)
                    .background(colors.textMuted, RoundedCornerShape(1.dp))
            )
        }
    }
}

/**
 * Offline KaTeX + Markdown WebView renderer matching Web UI .md-prose.
 * Blocks external network requests; renders bundled assets/katex/summary.html.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ArcKaTeXMarkdownView(
    markdown: String,
    isDark: Boolean,
    onLatexCopied: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val bgInt = if (isDark) AndroidColor.parseColor("#18181A") else AndroidColor.parseColor("#F8F8FA")
    val encodedMd = remember(markdown) {
        Base64.encodeToString(markdown.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
    }
    val latestEncodedMd by rememberUpdatedState(encodedMd)
    val latestIsDark by rememberUpdatedState(isDark)
    val latestOnCopied by rememberUpdatedState(onLatexCopied)

    var pageLoaded by remember { mutableStateOf(false) }

    AndroidView(
        modifier = modifier,
        factory = { context ->
            val appCtx = context.applicationContext
            WebView(context).apply {
                setBackgroundColor(bgInt)
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = false
                    allowFileAccess = false
                    allowContentAccess = false
                    builtInZoomControls = false
                    displayZoomControls = false
                    useWideViewPort = true
                    loadWithOverviewMode = true
                }
                addJavascriptInterface(
                    object {
                        @JavascriptInterface
                        fun copyLatex(tex: String) {
                            post {
                                val cm = appCtx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("LaTeX", tex))
                                latestOnCopied(tex)
                            }
                        }
                    },
                    "ArcFlowBridge"
                )
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): Boolean = true

                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): WebResourceResponse? {
                        val uri = request?.url
                        val url = uri?.toString().orEmpty()
                        val path = uri?.path.orEmpty()
                        // Strictly offline: allow only local android_asset/katex loads without traversal
                        val allowed = url.startsWith("file:///android_asset/katex/") && !path.contains("..")
                        return if (allowed) {
                            super.shouldInterceptRequest(view, request)
                        } else {
                            WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                        }
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        pageLoaded = true
                        val key = "$latestEncodedMd|$latestIsDark"
                        if (view != null && view.tag != key) {
                            view.tag = key
                            view.evaluateJavascript(
                                "window.ArcFlowSummary && window.ArcFlowSummary.render('$latestEncodedMd', $latestIsDark);",
                                null
                            )
                        }
                    }
                }
                loadUrl("file:///android_asset/katex/summary.html")
            }
        },
        update = { webView ->
            webView.setBackgroundColor(bgInt)
            if (pageLoaded) {
                val key = "$encodedMd|$isDark"
                if (webView.tag != key) {
                    webView.tag = key
                    webView.evaluateJavascript(
                        "window.ArcFlowSummary && window.ArcFlowSummary.render('$encodedMd', $isDark);",
                        null
                    )
                }
            }
        },
        onRelease = { webView ->
            webView.removeJavascriptInterface("ArcFlowBridge")
            webView.stopLoading()
            webView.loadUrl("about:blank")
            webView.clearHistory()
            webView.destroy()
        }
    )
}
