package com.shishifanyi.classroom.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.Brightness4
import androidx.compose.material.icons.filled.Brightness7
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TextDecrease
import androidx.compose.material.icons.filled.TextIncrease
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shishifanyi.classroom.asr.AsrConnectionState
import com.shishifanyi.classroom.data.db.TranscriptSegmentEntity
import com.shishifanyi.classroom.export.LectureExporter
import com.shishifanyi.classroom.translation.GlossaryMatcher
import com.shishifanyi.classroom.translation.MatchedTermRef
import com.shishifanyi.classroom.ui.MainViewModel
import com.shishifanyi.classroom.ui.theme.CinemaError
import com.shishifanyi.classroom.ui.theme.CinemaSecondary
import com.shishifanyi.classroom.ui.theme.CinemaSuccess
import kotlinx.coroutines.launch

@Composable
fun LiveClassroomScreen(
    viewModel: MainViewModel,
    onNavigateSettings: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val live by viewModel.liveState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val courses by viewModel.courses.collectAsStateWithLifecycle()

    var showCourseMenu by remember { mutableStateOf(false) }
    var noteTarget by remember { mutableStateOf<TranscriptSegmentEntity?>(null) }
    var noteDraft by remember { mutableStateOf("") }
    var inspectedTerm by remember { mutableStateOf<MatchedTermRef?>(null) }

    val activeCourse = courses.find { it.id == settings.activeCourseId } ?: courses.firstOrNull()
    val listState = rememberLazyListState()

    val isAtBottom by remember {
        derivedStateOf {
            val layout = listState.layoutInfo
            val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index ?: 0
            layout.totalItemsCount <= 1 || lastVisible >= layout.totalItemsCount - 2
        }
    }

    // Smart auto-scroll: only scroll when user is near the bottom
    LaunchedEffect(live.segments.size) {
        if (live.segments.isNotEmpty() && isAtBottom) {
            listState.animateScrollToItem(live.segments.size - 1)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val micGranted = grants[Manifest.permission.RECORD_AUDIO] == true
        if (micGranted) {
            viewModel.startLecture(activeCourse?.id ?: 1L)
        } else {
            viewModel.emitToast("需要麦克风权限才能进行课堂实时翻译")
        }
    }

    fun requestStart() {
        if (settings.deepgramApiKey.isBlank()) {
            onNavigateSettings()
            viewModel.emitToast("请先填写 Deepgram API Key")
            return
        }
        val micOk = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (micOk) {
            viewModel.startLecture(activeCourse?.id ?: 1L)
        } else {
            val perms = buildList {
                add(Manifest.permission.RECORD_AUDIO)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            permissionLauncher.launch(perms.toTypedArray())
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Box {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.clickable(enabled = !live.isRunning) { showCourseMenu = true }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (live.isRunning) live.courseName else (activeCourse?.name ?: "选择课程"),
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            DropdownMenu(
                                expanded = showCourseMenu,
                                onDismissRequest = { showCourseMenu = false }
                            ) {
                                courses.forEach { course ->
                                    DropdownMenuItem(
                                        text = { Text(course.name) },
                                        onClick = {
                                            viewModel.selectActiveCourse(course.id)
                                            showCourseMenu = false
                                        }
                                    )
                                }
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { viewModel.updateDisplay(fontSizeSp = settings.fontSizeSp - 2) }) {
                                Icon(Icons.Default.TextDecrease, contentDescription = "缩小字号")
                            }
                            IconButton(onClick = { viewModel.updateDisplay(fontSizeSp = settings.fontSizeSp + 2) }) {
                                Icon(Icons.Default.TextIncrease, contentDescription = "放大字号")
                            }
                            IconButton(onClick = { viewModel.updateDisplay(cinemaDarkMode = !settings.cinemaDarkMode) }) {
                                Icon(
                                    if (settings.cinemaDarkMode) Icons.Default.Brightness7 else Icons.Default.Brightness4,
                                    contentDescription = "切换护眼深色模式"
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(6.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        StatusPill(state = live.asrState, isPaused = live.isPaused)
                        Text(
                            text = "${LectureExporter.formatDuration(live.elapsedSeconds)}  ·  ${live.segments.size} 句",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    live.statusMessage?.let { msg ->
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (live.asrState == AsrConnectionState.ERROR) CinemaError
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Missing API Key banner
            if (settings.deepgramApiKey.isBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onNavigateSettings() }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Settings, contentDescription = null, tint = CinemaSecondary)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("尚未配置 Deepgram API Key", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "点击前往「设置」填入你的 Deepgram Key（支持 Nova-3 + 专业热词），可选填 DeepSeek/通义等 LLM Key。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Transcript stream
            if (live.segments.isEmpty() && live.interimText.isBlank()) {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Default.Mic,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                            modifier = Modifier.size(56.dp)
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = if (live.isRunning) "正在聆听老师发言…" else "准备就绪 · 声弧 ArcFlow",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "已预置 120+ 电气工程与电动汽车专业术语\n点击下方「开始上课翻译」即可长时实时双语转写",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(live.segments, key = { it.id }) { seg ->
                        TranscriptCard(
                            segment = seg,
                            fontSizeSp = settings.fontSizeSp,
                            onToggleStar = { viewModel.toggleStar(seg) },
                            onEditNote = {
                                noteTarget = seg
                                noteDraft = seg.userNote
                            },
                            onRetranslate = {
                                viewModel.retranslateSegment(
                                    seg,
                                    live.courseId,
                                    live.courseName.ifBlank { activeCourse?.name ?: "EE & EV" }
                                )
                            },
                            onTermClick = { inspectedTerm = it }
                        )
                    }
                }
            }

            // Live interim bar + audio meter
            AnimatedVisibility(visible = live.isRunning || live.interimText.isNotBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        LinearProgressIndicator(
                            progress = { live.audioLevel.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                            color = if (live.isPaused) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (live.isPaused) "已暂停录音"
                            else live.interimText.ifBlank { "等待语音输入…" },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Bottom transport controls
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 4.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (!live.isRunning) {
                        Button(
                            onClick = { requestStart() },
                            modifier = Modifier.weight(1f).height(50.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Default.Mic, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("开始上课翻译", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        }
                    } else {
                        FilledTonalButton(
                            onClick = { if (live.isPaused) viewModel.resumeLecture() else viewModel.pauseLecture() },
                            modifier = Modifier.weight(1f).height(48.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                if (live.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                contentDescription = null
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (live.isPaused) "继续" else "暂停")
                        }
                        FilledTonalButton(
                            onClick = { viewModel.starLatest() },
                            modifier = Modifier.height(48.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Star, contentDescription = "标记重点", tint = CinemaSecondary)
                        }
                        Button(
                            onClick = { viewModel.stopLecture() },
                            colors = ButtonDefaults.buttonColors(containerColor = CinemaError),
                            modifier = Modifier.weight(1f).height(48.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Stop, contentDescription = null, tint = Color.White)
                            Spacer(Modifier.width(6.dp))
                            Text("结束保存", color = Color.White)
                        }
                    }
                }
            }
        }

        // Scroll-to-bottom FAB
        if (live.segments.isNotEmpty() && !isAtBottom) {
            FloatingActionButton(
                onClick = {
                    scope.launch { listState.animateScrollToItem(live.segments.size - 1) }
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 128.dp),
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                Icon(Icons.Default.ArrowDownward, contentDescription = "回到底部")
            }
        }
    }

    // Note edit dialog
    noteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { noteTarget = null },
            title = { Text("添加课堂笔记") },
            text = {
                Column {
                    Text(
                        target.chineseText.ifBlank { target.englishText },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = noteDraft,
                        onValueChange = { noteDraft = it },
                        label = { Text("批注 / 考试提示") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.updateNote(target.id, noteDraft)
                    noteTarget = null
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { noteTarget = null }) { Text("取消") }
            }
        )
    }

    // Term tooltip dialog
    inspectedTerm?.let { term ->
        AlertDialog(
            onDismissRequest = { inspectedTerm = null },
            title = { Text(term.englishTerm) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("标准译名：${term.chineseTranslation}", style = MaterialTheme.typography.titleMedium)
                    if (term.notes.isNotBlank()) {
                        Text("说明：${term.notes}", style = MaterialTheme.typography.bodyMedium)
                    }
                    Text(
                        if (term.keepEnglish) "翻译策略：保留英文（中文（English））" else "翻译策略：直接译为中文",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { inspectedTerm = null }) { Text("知道了") }
            }
        )
    }
}

@Composable
private fun StatusPill(state: AsrConnectionState, isPaused: Boolean) {
    val dotColor = when {
        isPaused -> CinemaSecondary
        state == AsrConnectionState.CONNECTED -> CinemaSuccess
        state == AsrConnectionState.CONNECTING || state == AsrConnectionState.RECONNECTING -> CinemaSecondary
        state == AsrConnectionState.ERROR -> CinemaError
        else -> MaterialTheme.colorScheme.outline
    }
    val label = if (isPaused) "已暂停" else state.label
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(dotColor))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TranscriptCard(
    segment: TranscriptSegmentEntity,
    fontSizeSp: Int,
    onToggleStar: () -> Unit,
    onEditNote: () -> Unit,
    onRetranslate: () -> Unit,
    onTermClick: (MatchedTermRef) -> Unit
) {
    val matchedTerms = remember(segment.matchedTermsJson) {
        GlossaryMatcher.decodeMatchedTerms(segment.matchedTermsJson)
    }
    val borderColor = if (segment.isStarred) CinemaSecondary.copy(alpha = 0.7f)
    else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, borderColor, RoundedCornerShape(14.dp)),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = LectureExporter.formatDuration(segment.startOffsetMs / 1000),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (segment.translationEngine.isNotBlank()) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = segment.translationEngine,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row {
                    IconButton(onClick = onRetranslate, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = "重新翻译",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onEditNote, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Default.EditNote,
                            contentDescription = "笔记",
                            modifier = Modifier.size(20.dp),
                            tint = if (segment.userNote.isNotBlank()) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onToggleStar, modifier = Modifier.size(32.dp)) {
                        Icon(
                            if (segment.isStarred) Icons.Default.Star else Icons.Default.StarBorder,
                            contentDescription = "标记重点",
                            modifier = Modifier.size(20.dp),
                            tint = if (segment.isStarred) CinemaSecondary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(Modifier.height(4.dp))

            Text(
                text = segment.englishText,
                fontSize = (fontSizeSp - 3).coerceAtLeast(13).sp,
                lineHeight = (fontSizeSp + 3).sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(6.dp))

            Text(
                text = segment.chineseText.ifBlank { "翻译中…" },
                fontSize = fontSizeSp.sp,
                lineHeight = (fontSizeSp + 8).sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )

            if (matchedTerms.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    matchedTerms.forEach { term ->
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = CinemaSecondary.copy(alpha = 0.16f),
                            modifier = Modifier.clickable { onTermClick(term) }
                        ) {
                            Text(
                                text = "${term.englishTerm} · ${term.chineseTranslation}",
                                style = MaterialTheme.typography.labelMedium,
                                color = CinemaSecondary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }

            if (segment.userNote.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "📝 ${segment.userNote}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                    )
                }
            }
        }
    }
}
