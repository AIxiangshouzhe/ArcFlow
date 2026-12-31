package com.shishifanyi.classroom.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TextDecrease
import androidx.compose.material.icons.rounded.TextIncrease
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import com.shishifanyi.classroom.ui.theme.CinemaPrimaryBright
import com.shishifanyi.classroom.ui.theme.CinemaPrimaryDeep
import com.shishifanyi.classroom.ui.theme.CinemaSecondary
import com.shishifanyi.classroom.ui.theme.CinemaSuccess
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sin

@OptIn(ExperimentalLayoutApi::class)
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

    val ambientGlowBrush = Brush.radialGradient(
        colors = listOf(
            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
            Color.Transparent
        ),
        radius = 700f
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .background(ambientGlowBrush)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Obsidian glass top bar
            Surface(color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)) {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Box {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier.clickable(enabled = !live.isRunning) { showCourseMenu = true }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (live.isRunning) live.courseName else (activeCourse?.name ?: "选择课程"),
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Icon(
                                        Icons.Rounded.KeyboardArrowDown,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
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
                                Icon(Icons.Rounded.TextDecrease, contentDescription = "缩小字号", modifier = Modifier.size(19.dp))
                            }
                            IconButton(onClick = { viewModel.updateDisplay(fontSizeSp = settings.fontSizeSp + 2) }) {
                                Icon(Icons.Rounded.TextIncrease, contentDescription = "放大字号", modifier = Modifier.size(19.dp))
                            }
                            IconButton(onClick = { viewModel.updateDisplay(cinemaDarkMode = !settings.cinemaDarkMode) }) {
                                Icon(
                                    if (settings.cinemaDarkMode) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                    contentDescription = "切换护眼深色模式",
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        StatusPill(state = live.asrState, isPaused = live.isPaused)
                        Text(
                            text = "${LectureExporter.formatDuration(live.elapsedSeconds)}  ·  ${live.segments.size} 句",
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    live.statusMessage?.let { msg ->
                        Spacer(Modifier.height(5.dp))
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
            HorizontalDivider(thickness = 0.8.dp, color = MaterialTheme.colorScheme.outline)

            // Missing API Key banner
            if (settings.deepgramApiKey.isBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, CinemaSecondary.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .clickable { onNavigateSettings() }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(CinemaSecondary.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Key, contentDescription = null, tint = CinemaSecondary, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("尚未配置 Deepgram API Key", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "前往「设置」填入 Key（仅存本机），可选配 LLM 解锁专业术语精译。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Hero empty state or live transcript
            if (live.segments.isEmpty() && live.interimText.isBlank()) {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        ArcFlowHeroEmblem(
                            accent = MaterialTheme.colorScheme.primary,
                            accentBright = CinemaPrimaryBright,
                            gold = CinemaSecondary,
                            ringColor = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "ARCFLOW · 声弧同传",
                            style = MaterialTheme.typography.labelMedium.copy(
                                letterSpacing = 2.6.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = if (live.isRunning) "正在聆听老师发言…" else "精准聆听每一堂专业课",
                            style = MaterialTheme.typography.titleLarge.copy(fontSize = 23.sp),
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "专为电气工程与电动汽车课堂打造的低延迟双语字幕工作台",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(18.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ReadinessPill("Deepgram Nova-3", MaterialTheme.colorScheme.primary)
                            ReadinessPill("124 条 EE/EV 术语", CinemaSecondary)
                            ReadinessPill("主备 LLM 容灾", CinemaSuccess)
                        }
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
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

            // Live 16-bar equalizer + interim transcript console
            AnimatedVisibility(visible = live.isRunning || live.interimText.isNotBlank()) {
                Column {
                    HorizontalDivider(thickness = 0.8.dp, color = MaterialTheme.colorScheme.outline)
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                AcousticEqualizer(
                                    level = if (live.isPaused) 0f else live.audioLevel,
                                    tick = live.elapsedSeconds,
                                    modifier = Modifier.weight(1f).height(20.dp)
                                )
                                Surface(
                                    shape = RoundedCornerShape(5.dp),
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                                ) {
                                    Text(
                                        text = if (live.isPaused) "PAUSED" else "LIVE",
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = 1.4.sp
                                        ),
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }
                            }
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
            }

            // Bottom transport controls
            HorizontalDivider(thickness = 0.8.dp, color = MaterialTheme.colorScheme.outline)
            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (!live.isRunning) {
                        Button(
                            onClick = { requestStart() },
                            enabled = !live.isStarting,
                            modifier = Modifier.weight(1f).height(50.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            )
                        ) {
                            Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(19.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (live.isStarting) "启动中…" else "开始上课翻译",
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    } else {
                        FilledTonalButton(
                            onClick = { if (live.isPaused) viewModel.resumeLecture() else viewModel.pauseLecture() },
                            enabled = !live.isStopping,
                            modifier = Modifier.weight(1f).height(48.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                if (live.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                contentDescription = null,
                                modifier = Modifier.size(19.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (live.isPaused) "继续" else "暂停")
                        }
                        FilledTonalButton(
                            onClick = { viewModel.starLatest() },
                            enabled = !live.isStopping,
                            modifier = Modifier.size(48.dp),
                            contentPadding = PaddingValues(0.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.Star, contentDescription = "标记重点", tint = CinemaSecondary, modifier = Modifier.size(20.dp))
                        }
                        FilledTonalButton(
                            onClick = { viewModel.stopLecture() },
                            enabled = !live.isStopping,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = CinemaError.copy(alpha = 0.16f),
                                contentColor = CinemaError
                            ),
                            border = BorderStroke(1.dp, CinemaError.copy(alpha = 0.42f)),
                            modifier = Modifier.weight(1f).height(48.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (live.isStopping) "保存中…" else "结束保存")
                        }
                    }
                }
            }
        }

        // Scroll-to-bottom pill FAB
        if (live.segments.isNotEmpty() && !isAtBottom) {
            FloatingActionButton(
                onClick = {
                    scope.launch { listState.animateScrollToItem(live.segments.size - 1) }
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 134.dp),
                shape = CircleShape,
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.primary
            ) {
                Icon(Icons.Rounded.ArrowDownward, contentDescription = "回到底部")
            }
        }
    }

    noteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { noteTarget = null },
            containerColor = MaterialTheme.colorScheme.surface,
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
                    Spacer(Modifier.height(10.dp))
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
            dismissButton = { TextButton(onClick = { noteTarget = null }) { Text("取消") } }
        )
    }

    inspectedTerm?.let { term ->
        AlertDialog(
            onDismissRequest = { inspectedTerm = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(term.englishTerm) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("标准译名：${term.chineseTranslation}", style = MaterialTheme.typography.titleMedium)
                    if (term.notes.isNotBlank()) {
                        Text("说明：${term.notes}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(
                        if (term.keepEnglish) "翻译策略：保留英文（中文（English））" else "翻译策略：直接译为中文",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(onClick = { inspectedTerm = null }) { Text("知道了") }
            }
        )
    }
}

@Composable
private fun ArcFlowHeroEmblem(
    accent: Color,
    accentBright: Color,
    gold: Color,
    ringColor: Color
) {
    Canvas(modifier = Modifier.size(148.dp)) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h / 2f
        val s = w / 180f

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(accent.copy(alpha = 0.20f), Color.Transparent),
                center = Offset(cx, cy * 0.94f),
                radius = 82f * s
            ),
            radius = 82f * s,
            center = Offset(cx, cy)
        )
        drawCircle(
            color = ringColor.copy(alpha = 0.08f),
            radius = 72f * s,
            center = Offset(cx, cy),
            style = Stroke(width = 1.1f * s)
        )
        drawCircle(
            color = ringColor.copy(alpha = 0.12f),
            radius = 56f * s,
            center = Offset(cx, cy),
            style = Stroke(
                width = 1.1f * s,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f * s, 7f * s))
            )
        )

        val archPath = Path().apply {
            moveTo(46f * s, 101f * s)
            cubicTo(56f * s, 70f * s, 71f * s, 52f * s, 90f * s, 52f * s)
            cubicTo(109f * s, 52f * s, 124f * s, 70f * s, 134f * s, 101f * s)
        }
        drawPath(
            path = archPath,
            color = accent.copy(alpha = 0.18f),
            style = Stroke(width = 14f * s, cap = StrokeCap.Round)
        )
        val wavePath = Path().apply {
            moveTo(50f * s, 108f * s)
            cubicTo(65f * s, 126f * s, 78f * s, 125f * s, 90f * s, 102f * s)
            cubicTo(102f * s, 79f * s, 115f * s, 78f * s, 130f * s, 96f * s)
        }
        drawPath(
            path = wavePath,
            color = accent.copy(alpha = 0.56f),
            style = Stroke(width = 3.6f * s, cap = StrokeCap.Round)
        )
        drawPath(
            path = archPath,
            brush = Brush.horizontalGradient(listOf(CinemaPrimaryDeep, accentBright, accent)),
            style = Stroke(width = 5.2f * s, cap = StrokeCap.Round)
        )

        val barColor = Color(0xFFBAE6FD).copy(alpha = 0.88f)
        drawLine(barColor, Offset(72f * s, 92f * s), Offset(72f * s, 107f * s), strokeWidth = 3.2f * s, cap = StrokeCap.Round)
        drawLine(barColor, Offset(90f * s, 78f * s), Offset(90f * s, 109f * s), strokeWidth = 3.2f * s, cap = StrokeCap.Round)
        drawLine(barColor, Offset(108f * s, 92f * s), Offset(108f * s, 107f * s), strokeWidth = 3.2f * s, cap = StrokeCap.Round)

        drawCircle(color = gold.copy(alpha = 0.28f), radius = 7.2f * s, center = Offset(90f * s, 52f * s))
        drawCircle(color = gold, radius = 3.6f * s, center = Offset(90f * s, 52f * s))
    }
}

@Composable
private fun ReadinessPill(label: String, dotColor: Color) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(dotColor))
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun AcousticEqualizer(
    level: Float,
    tick: Long,
    modifier: Modifier = Modifier
) {
    val barCount = 16
    val primary = MaterialTheme.colorScheme.primary
    val deep = CinemaPrimaryDeep
    Canvas(modifier = modifier) {
        val gap = 4.dp.toPx()
        val barWidth = (size.width - gap * (barCount - 1)) / barCount
        val mid = (barCount - 1) / 2f
        val clamped = level.coerceIn(0f, 1f)
        for (i in 0 until barCount) {
            val bell = 1f - abs(i - mid) / (mid + 1.5f)
            val wave = (0.55f + 0.45f * sin((tick + i * 0.72f).toDouble())).toFloat()
            val barH = if (clamped < 0.02f) 3.dp.toPx() else (3.dp.toPx() + clamped * bell * wave * (size.height - 3.dp.toPx()))
            val top = (size.height - barH) / 2f
            drawRoundRect(
                brush = Brush.verticalGradient(listOf(primary, deep)),
                topLeft = Offset(i * (barWidth + gap), top),
                size = Size(barWidth, barH),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
                alpha = if (clamped > 0.04f) 0.92f else 0.35f
            )
        }
    }
}

@Composable
private fun StatusPill(state: AsrConnectionState, isPaused: Boolean) {
    val dotColor = when {
        isPaused -> CinemaSecondary
        state == AsrConnectionState.CONNECTED -> CinemaSuccess
        state == AsrConnectionState.CONNECTING || state == AsrConnectionState.RECONNECTING -> CinemaSecondary
        state == AsrConnectionState.ERROR -> CinemaError
        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
    }
    val label = if (isPaused) "已暂停" else state.label
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 4.dp)
        ) {
            Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(dotColor))
            Spacer(Modifier.width(7.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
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
    val borderColor = if (segment.isStarred) CinemaSecondary.copy(alpha = 0.45f)
    else MaterialTheme.colorScheme.outline
    val accentColor = if (segment.isStarred) CinemaSecondary
    else MaterialTheme.colorScheme.primary.copy(alpha = 0.48f)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(modifier = Modifier.height(IntrinsicSize.Min)) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .padding(vertical = 14.dp)
                    .clip(RoundedCornerShape(topEnd = 3.dp, bottomEnd = 3.dp))
                    .background(accentColor)
            )
            Column(modifier = Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 13.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = LectureExporter.formatDuration(segment.startOffsetMs / 1000),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (segment.translationEngine.isNotBlank()) {
                            Spacer(Modifier.width(8.dp))
                            Surface(
                                shape = RoundedCornerShape(5.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Text(
                                    text = segment.translationEngine,
                                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                )
                            }
                        }
                        if (GlossaryMatcher.isDegradedSegment(segment)) {
                            Spacer(Modifier.width(6.dp))
                            Surface(
                                shape = RoundedCornerShape(5.dp),
                                color = CinemaSecondary.copy(alpha = 0.14f),
                                border = BorderStroke(0.8.dp, CinemaSecondary.copy(alpha = 0.32f))
                            ) {
                                Text(
                                    text = "待精译",
                                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.sp),
                                    color = CinemaSecondary,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                    Row {
                        IconButton(onClick = onRetranslate, modifier = Modifier.size(30.dp)) {
                            Icon(
                                Icons.Rounded.Refresh,
                                contentDescription = "重新翻译",
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = onEditNote, modifier = Modifier.size(30.dp)) {
                            Icon(
                                Icons.Rounded.EditNote,
                                contentDescription = "笔记",
                                modifier = Modifier.size(18.dp),
                                tint = if (segment.userNote.isNotBlank()) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = onToggleStar, modifier = Modifier.size(30.dp)) {
                            Icon(
                                if (segment.isStarred) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                                contentDescription = "标记重点",
                                modifier = Modifier.size(18.dp),
                                tint = if (segment.isStarred) CinemaSecondary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Spacer(Modifier.height(5.dp))
                Text(
                    text = segment.englishText,
                    fontSize = (fontSizeSp - 3).coerceAtLeast(13).sp,
                    lineHeight = (fontSizeSp + 4).sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(Modifier.height(7.dp))
                Text(
                    text = segment.chineseText.ifBlank { "翻译中…" },
                    fontSize = fontSizeSp.sp,
                    lineHeight = (fontSizeSp + 9).sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface
                )

                if (matchedTerms.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        matchedTerms.forEach { term ->
                            Surface(
                                shape = RoundedCornerShape(7.dp),
                                color = CinemaSecondary.copy(alpha = 0.13f),
                                border = BorderStroke(0.8.dp, CinemaSecondary.copy(alpha = 0.30f)),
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
                    Spacer(Modifier.height(9.dp))
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Rounded.EditNote,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = segment.userNote,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}
