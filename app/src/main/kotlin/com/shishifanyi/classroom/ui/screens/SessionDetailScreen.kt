package com.shishifanyi.classroom.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shishifanyi.classroom.data.db.LectureSessionEntity
import com.shishifanyi.classroom.data.db.TranscriptSegmentEntity
import com.shishifanyi.classroom.export.ExportFormat
import com.shishifanyi.classroom.export.LectureExporter
import com.shishifanyi.classroom.translation.GlossaryMatcher
import com.shishifanyi.classroom.translation.MatchedTermRef
import com.shishifanyi.classroom.ui.MainViewModel
import com.shishifanyi.classroom.ui.components.ArcEditorialUtterance
import com.shishifanyi.classroom.ui.components.ArcKaTeXMarkdownView
import com.shishifanyi.classroom.ui.components.ArcSegmentedControl
import com.shishifanyi.classroom.ui.components.findSearchMatchesInSegments
import com.shishifanyi.classroom.ui.theme.ArcFlowTheme
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionDetailScreen(
    sessionId: Long,
    viewModel: MainViewModel,
    onOpenDrawer: () -> Unit,
    onBackToLive: () -> Unit,
    onOpenSettings: (SettingsPane) -> Unit,
    overlaysActive: Boolean = false
) {
    val colors = ArcFlowTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val session by viewModel.observeSession(sessionId).collectAsStateWithLifecycle(initialValue = null)
    val segments by viewModel.observeSessionSegments(sessionId).collectAsStateWithLifecycle(initialValue = emptyList())
    val allTerms by viewModel.allTerms.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val rawSummarizing by viewModel.summaryGenerating.collectAsStateWithLifecycle()
    val summarizingSessionId by viewModel.summaryGeneratingSessionId.collectAsStateWithLifecycle()
    val summarizing = rawSummarizing && summarizingSessionId == sessionId
    val rawPolishingProgress by viewModel.polishingProgress.collectAsStateWithLifecycle()
    val polishingSessionId by viewModel.polishingSessionId.collectAsStateWithLifecycle()
    val polishingProgress = if (polishingSessionId == sessionId) rawPolishingProgress else null

    var starredOnly by remember(sessionId) { mutableStateOf(false) }
    var findOpen by remember(sessionId) { mutableStateOf(false) }
    var findQuery by remember(sessionId) { mutableStateOf("") }
    var findMatchIdx by remember(sessionId) { mutableIntStateOf(0) }

    var summaryOpen by remember(sessionId) { mutableStateOf(false) }
    var summaryEditing by remember(sessionId) { mutableStateOf(false) }
    var summaryDraft by remember(sessionId) { mutableStateOf("") }

    var showExportSheet by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var titleDraft by remember { mutableStateOf("") }
    var noteTarget by remember { mutableStateOf<TranscriptSegmentEntity?>(null) }
    var noteDraft by remember { mutableStateOf("") }
    var inspectedTerm by remember { mutableStateOf<MatchedTermRef?>(null) }

    val listState = rememberLazyListState()
    val dateFmt = remember { SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()) }

    val degradedCount = remember(segments) { segments.count { GlossaryMatcher.isDegradedSegment(it) } }
    val starredCount = remember(segments) { segments.count { it.isStarred } }
    val displayed = remember(segments, starredOnly) {
        if (starredOnly) segments.filter { it.isStarred } else segments
    }

    val searchMatches = remember(displayed, findQuery, findOpen) {
        if (findOpen && findQuery.isNotBlank()) findSearchMatchesInSegments(displayed, findQuery)
        else emptyList()
    }
    val clampedMatchIdx = if (searchMatches.isEmpty()) 0 else findMatchIdx.coerceIn(0, searchMatches.lastIndex)
    val activeMatch = searchMatches.getOrNull(clampedMatchIdx)

    LaunchedEffect(findQuery, starredOnly) {
        findMatchIdx = 0
    }

    LaunchedEffect(activeMatch) {
        val target = activeMatch ?: return@LaunchedEffect
        val segPos = displayed.indexOfFirst { it.id == target.segmentId }
        if (segPos >= 0) {
            // +1 accounts for meta line item at index 0
            listState.animateScrollToItem(segPos + 1)
        }
    }

    LaunchedEffect(session) {
        // Nothing needed on initial load; deletion navigation is handled by drawer/back.
    }

    // Intercept back to close summary overlay or find bar before exiting detail (yield to Drawer/Settings)
    BackHandler(enabled = !overlaysActive && (summaryOpen || findOpen)) {
        when {
            summaryEditing -> summaryEditing = false
            summaryOpen -> summaryOpen = false
            findOpen -> {
                findOpen = false
                findQuery = ""
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(colors.bg)) {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            // Unified Minimal Topbar (Gemini / ChatGPT Mobile Style)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onOpenDrawer, modifier = Modifier.size(40.dp)) {
                    Icon(
                        Icons.Rounded.Menu,
                        contentDescription = "展开侧边栏",
                        tint = colors.textSecondary,
                        modifier = Modifier.size(21.dp)
                    )
                }

                // Tappable Title to Rename
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = session != null) {
                            titleDraft = session?.title.orEmpty()
                            showRenameDialog = true
                        }
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = session?.title ?: "课堂记录",
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                        color = colors.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Icon(
                        Icons.Outlined.Edit,
                        contentDescription = "重命名",
                        tint = colors.textMuted,
                        modifier = Modifier.size(14.dp)
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            if (findOpen) {
                                findOpen = false
                                findQuery = ""
                            } else {
                                findOpen = true
                            }
                        },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Search,
                            contentDescription = "课内搜索",
                            tint = if (findOpen) colors.text else colors.textSecondary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { viewModel.updateDisplay(fontSizeSp = settings.fontSizeSp - 1) }
                            .padding(horizontal = 5.dp, vertical = 6.dp)
                    ) {
                        Text("A−", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), color = colors.textSecondary)
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { viewModel.updateDisplay(fontSizeSp = settings.fontSizeSp + 1) }
                            .padding(horizontal = 5.dp, vertical = 6.dp)
                    ) {
                        Text("A+", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), color = colors.textSecondary)
                    }
                    IconButton(
                        onClick = { viewModel.updateDisplay(cinemaDarkMode = !settings.cinemaDarkMode) },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            if (settings.cinemaDarkMode) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                            contentDescription = "切换主题",
                            tint = colors.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // Secondary Clean Action Strip (Filter + Polish + KaTeX AI Summary + Export)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ArcSegmentedControl(
                    options = listOf(
                        false to "全部",
                        true to if (starredCount > 0) "重点 ($starredCount)" else "重点"
                    ),
                    selected = starredOnly,
                    onSelect = { starredOnly = it },
                    compact = true
                )

                val s = session
                DetailGhostPill(
                    label = when {
                        polishingProgress != null -> polishingProgress!!
                        degradedCount > 0 -> "精译 ($degradedCount)"
                        else -> "精译"
                    },
                    icon = {
                        if (polishingProgress != null) {
                            CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 1.8.dp, color = colors.text)
                        } else {
                            Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(14.dp))
                        }
                    },
                    active = polishingProgress != null,
                    enabled = s != null && segments.isNotEmpty() && polishingProgress == null,
                    onClick = {
                        if (s != null) {
                            if (!settings.hasAnyLlmKey()) {
                                onOpenSettings(SettingsPane.LLM)
                                viewModel.emitToast("请先填写 LLM API Key")
                            } else {
                                viewModel.batchPolishSession(s, onlyDegraded = degradedCount > 0)
                            }
                        }
                    }
                )

                val hasSummary = !s?.summaryMarkdown.isNullOrBlank()
                DetailGhostPill(
                    label = if (summarizing) "生成中…" else "总结",
                    icon = {
                        if (summarizing) {
                            CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 1.8.dp, color = colors.text)
                        } else {
                            Icon(
                                Icons.Outlined.AutoAwesome,
                                contentDescription = null,
                                tint = if (hasSummary) colors.text else colors.textSecondary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    },
                    active = summaryOpen || hasSummary,
                    enabled = s != null,
                    onClick = {
                        if (s != null) {
                            summaryEditing = false
                            summaryOpen = true
                            if (s.summaryMarkdown.isBlank() && !summarizing) {
                                if (!settings.hasAnyLlmKey()) {
                                    onOpenSettings(SettingsPane.LLM)
                                    viewModel.emitToast("请先配置 LLM API Key")
                                } else {
                                    viewModel.generateSummary(s, segments)
                                }
                            }
                        }
                    }
                )

                DetailGhostPill(
                    label = "导出",
                    icon = {
                        Icon(Icons.Outlined.FileDownload, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(14.dp))
                    },
                    enabled = s != null,
                    onClick = { showExportSheet = true }
                )
            }

            // Floating In-Session Find Bar (matches Web UI #detailFindBar)
            AnimatedVisibility(
                visible = findOpen,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Surface(
                    shape = CircleShape,
                    color = colors.surfaceElevated,
                    border = BorderStroke(1.dp, colors.borderStrong),
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                        .height(40.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Rounded.Search, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(16.dp))
                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (findQuery.isEmpty()) {
                                Text("搜索本节内容", style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
                            }
                            BasicTextField(
                                value = findQuery,
                                onValueChange = { findQuery = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp, color = colors.text),
                                cursorBrush = SolidColor(colors.text),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = {
                                    if (searchMatches.isNotEmpty()) {
                                        findMatchIdx = (clampedMatchIdx + 1) % searchMatches.size
                                    }
                                }),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (findQuery.isNotBlank()) {
                            Text(
                                text = if (searchMatches.isEmpty()) "0/0" else "${clampedMatchIdx + 1}/${searchMatches.size}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = colors.textMuted,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                        }
                        IconButton(
                            enabled = searchMatches.isNotEmpty(),
                            onClick = {
                                if (searchMatches.isNotEmpty()) {
                                    findMatchIdx = (clampedMatchIdx - 1 + searchMatches.size) % searchMatches.size
                                }
                            },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "上一处", tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                        }
                        IconButton(
                            enabled = searchMatches.isNotEmpty(),
                            onClick = {
                                if (searchMatches.isNotEmpty()) {
                                    findMatchIdx = (clampedMatchIdx + 1) % searchMatches.size
                                }
                            },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "下一处", tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                        }
                        IconButton(
                            onClick = {
                                findOpen = false
                                findQuery = ""
                            },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "关闭搜索", tint = colors.textSecondary, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            HorizontalDivider(thickness = 0.8.dp, color = colors.border)

            // Editorial Transcript List
            val s = session
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth().navigationBarsPadding(),
                contentPadding = PaddingValues(top = 10.dp, bottom = 36.dp)
            ) {
                item(key = "detail_meta_line") {
                    if (s != null) {
                        Text(
                            text = "${s.courseName} · ${dateFmt.format(Date(s.startedAt))} · ${LectureExporter.formatDuration(s.durationSec)} · ${segments.size} 句",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp
                            ),
                            color = colors.textMuted,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                        )
                    }
                }

                if (displayed.isEmpty()) {
                    item(key = "detail_empty") {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (starredOnly) "暂无重点标记" else "暂无转写内容",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textMuted
                            )
                        }
                    }
                } else {
                    itemsIndexed(displayed, key = { _, seg -> seg.id }) { idx, seg ->
                        ArcEditorialUtterance(
                            segment = seg,
                            allTerms = allTerms,
                            fontSizeSp = settings.fontSizeSp,
                            showTopDivider = idx > 0,
                            searchQuery = if (findOpen) findQuery else "",
                            activeSearchMatch = if (findOpen) activeMatch else null,
                            onToggleStar = { viewModel.toggleStar(seg) },
                            onEditNote = {
                                noteTarget = seg
                                noteDraft = seg.userNote
                            },
                            onRetranslate = {
                                if (s != null) viewModel.retranslateSegment(seg, s.courseId, s.courseName)
                            },
                            onTermClick = { inspectedTerm = it }
                        )
                    }
                }
            }
        }

        // Dedicated Fullscreen KaTeX + Markdown AI Summary Panel Overlay
        AnimatedVisibility(
            visible = summaryOpen,
            enter = slideInVertically(initialOffsetY = { it / 4 }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it / 4 }) + fadeOut()
        ) {
            KaTeXSummaryPanelOverlay(
                session = session,
                isDark = settings.cinemaDarkMode,
                isGenerating = summarizing,
                isEditing = summaryEditing,
                editDraft = summaryDraft,
                onEditDraftChange = { summaryDraft = it },
                onToggleEdit = {
                    if (!summaryEditing) {
                        summaryDraft = session?.summaryMarkdown.orEmpty()
                        summaryEditing = true
                    } else {
                        summaryEditing = false
                    }
                },
                onCancelEdit = { summaryEditing = false },
                onSaveEdit = {
                    session?.let { s ->
                        viewModel.updateSessionSummary(s.id, summaryDraft)
                        summaryEditing = false
                    }
                },
                onCopyMarkdown = {
                    val md = session?.summaryMarkdown?.trim().orEmpty()
                    if (md.isNotEmpty()) {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("ArcFlow Summary", md))
                        viewModel.emitToast("已复制总结 Markdown")
                    }
                },
                onRegenerate = {
                    val s = session ?: return@KaTeXSummaryPanelOverlay
                    if (!settings.hasAnyLlmKey()) {
                        onOpenSettings(SettingsPane.LLM)
                        viewModel.emitToast("请先配置 LLM API Key")
                    } else {
                        summaryEditing = false
                        viewModel.generateSummary(s, segments)
                    }
                },
                onLatexCopied = { viewModel.emitToast("已复制公式 LaTeX") },
                onClose = {
                    summaryEditing = false
                    summaryOpen = false
                }
            )
        }
    }

    // Export Format Bottom Sheet
    if (showExportSheet) {
        ModalBottomSheet(
            onDismissRequest = { showExportSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.surfaceElevated,
            contentColor = colors.text
        ) {
            Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp)) {
                Text(
                    "导出课堂记录",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.text,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
                HorizontalDivider(thickness = 0.8.dp, color = colors.border)
                ExportFormat.entries.forEach { fmt ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showExportSheet = false
                                session?.let { s ->
                                    scope.launch {
                                        LectureExporter.shareExportAsync(context, s, segments, fmt)
                                            .onFailure { viewModel.emitToast("导出失败：${it.message}") }
                                    }
                                }
                            }
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Outlined.FileDownload, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(19.dp))
                        Text(fmt.label, style = MaterialTheme.typography.bodyMedium, color = colors.text)
                    }
                }
            }
        }
    }

    // Rename Dialog
    if (showRenameDialog) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            containerColor = colors.surfaceElevated,
            title = { Text("重命名", color = colors.text) },
            text = {
                OutlinedTextField(
                    value = titleDraft,
                    onValueChange = { titleDraft = it },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    enabled = titleDraft.isNotBlank(),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.ctaBg, contentColor = colors.ctaText),
                    onClick = {
                        viewModel.updateSessionTitle(sessionId, titleDraft)
                        showRenameDialog = false
                    }
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) { Text("取消", color = colors.textSecondary) }
            }
        )
    }

    // Note Modal
    noteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { noteTarget = null },
            containerColor = colors.surfaceElevated,
            title = { Text("课堂笔记", color = colors.text) },
            text = {
                OutlinedTextField(
                    value = noteDraft,
                    onValueChange = { noteDraft = it },
                    placeholder = { Text("添加课堂笔记…") },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3
                )
            },
            confirmButton = {
                Button(
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.ctaBg, contentColor = colors.ctaText),
                    onClick = {
                        viewModel.updateNote(target.id, noteDraft)
                        noteTarget = null
                    }
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { noteTarget = null }) { Text("取消", color = colors.textSecondary) }
            }
        )
    }

    // Term Inspection Modal
    inspectedTerm?.let { term ->
        AlertDialog(
            onDismissRequest = { inspectedTerm = null },
            containerColor = colors.surfaceElevated,
            title = { Text(term.englishTerm, color = colors.text) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(term.chineseTranslation, style = MaterialTheme.typography.titleMedium, color = colors.text)
                    if (term.notes.isNotBlank()) {
                        Text(term.notes, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                    }
                }
            },
            confirmButton = {
                Button(
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.ctaBg, contentColor = colors.ctaText),
                    onClick = { inspectedTerm = null }
                ) { Text("关闭") }
            }
        )
    }
}

@Composable
private fun DetailGhostPill(
    label: String,
    icon: @Composable () -> Unit,
    active: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val colors = ArcFlowTheme.colors
    Surface(
        shape = CircleShape,
        color = if (active) colors.surfaceActive else colors.surfaceSubtle,
        border = BorderStroke(1.dp, if (active) colors.borderStrong else colors.border),
        modifier = Modifier
            .height(31.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            icon()
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp),
                color = if (active) colors.text else colors.textSecondary,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun KaTeXSummaryPanelOverlay(
    session: LectureSessionEntity?,
    isDark: Boolean,
    isGenerating: Boolean,
    isEditing: Boolean,
    editDraft: String,
    onEditDraftChange: (String) -> Unit,
    onToggleEdit: () -> Unit,
    onCancelEdit: () -> Unit,
    onSaveEdit: () -> Unit,
    onCopyMarkdown: () -> Unit,
    onRegenerate: () -> Unit,
    onLatexCopied: (String) -> Unit,
    onClose: () -> Unit
) {
    val colors = ArcFlowTheme.colors
    val md = session?.summaryMarkdown?.trim().orEmpty()
    val hasMd = md.isNotEmpty()

    Surface(
        color = colors.sidebarBg,
        modifier = Modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .padding(start = 18.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        Icons.Outlined.AutoAwesome,
                        contentDescription = null,
                        tint = colors.text,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "AI 总结",
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.5.sp),
                        color = colors.text
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onToggleEdit, enabled = !isGenerating, modifier = Modifier.size(36.dp)) {
                        Icon(
                            Icons.Outlined.Edit,
                            contentDescription = "编辑总结 / 公式",
                            tint = if (isEditing) colors.accent else colors.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(onClick = onCopyMarkdown, enabled = hasMd && !isGenerating, modifier = Modifier.size(36.dp)) {
                        Icon(
                            Icons.Outlined.ContentCopy,
                            contentDescription = "复制 Markdown",
                            tint = colors.textSecondary,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                    IconButton(onClick = onRegenerate, enabled = !isGenerating, modifier = Modifier.size(36.dp)) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = "重新生成",
                            tint = colors.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(onClick = onClose, modifier = Modifier.size(36.dp)) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "关闭",
                            tint = colors.textSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            HorizontalDivider(thickness = 0.8.dp, color = colors.border)

            when {
                isEditing && !isGenerating -> {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedTextField(
                            value = editDraft,
                            onValueChange = onEditDraftChange,
                            placeholder = { Text("支持 Markdown 与 LaTeX 公式（\$...\$ / \$\$...\$\$）") },
                            textStyle = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                                lineHeight = 20.sp,
                                color = colors.text
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = onCancelEdit,
                                shape = CircleShape,
                                border = BorderStroke(1.dp, colors.borderStrong)
                            ) {
                                Text("取消", color = colors.text)
                            }
                            Spacer(Modifier.width(8.dp))
                            Button(
                                onClick = onSaveEdit,
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colors.ctaBg,
                                    contentColor = colors.ctaText
                                )
                            ) {
                                Text("保存并渲染")
                            }
                        }
                    }
                }

                isGenerating -> {
                    Box(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                strokeWidth = 2.2.dp,
                                color = colors.text
                            )
                            Text(
                                text = "正在总结课堂与公式…",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textMuted
                            )
                        }
                    }
                }

                !hasMd -> {
                    Box(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Button(
                            onClick = onRegenerate,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.ctaBg,
                                contentColor = colors.ctaText
                            )
                        ) {
                            Text("生成 AI 总结")
                        }
                    }
                }

                else -> {
                    ArcKaTeXMarkdownView(
                        markdown = md,
                        isDark = isDark,
                        onLatexCopied = onLatexCopied,
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    )
                }
            }
        }
    }
}
