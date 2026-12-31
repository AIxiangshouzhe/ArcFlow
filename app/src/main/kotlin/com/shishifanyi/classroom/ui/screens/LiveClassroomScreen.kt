package com.shishifanyi.classroom.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.shishifanyi.classroom.translation.MatchedTermRef
import com.shishifanyi.classroom.ui.MainViewModel
import com.shishifanyi.classroom.ui.components.ArcAcousticEqualizer
import com.shishifanyi.classroom.ui.components.ArcEditorialUtterance
import com.shishifanyi.classroom.ui.components.ArcFlowMark
import com.shishifanyi.classroom.ui.components.ArcInlineInterimUtterance
import com.shishifanyi.classroom.ui.components.ArcStatusDot
import com.shishifanyi.classroom.ui.theme.ArcFlowTheme
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveClassroomScreen(
    viewModel: MainViewModel,
    onOpenDrawer: () -> Unit,
    onOpenSettings: (SettingsPane) -> Unit,
    onOpenSessionDetail: (Long) -> Unit
) {
    val colors = ArcFlowTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val live by viewModel.liveState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val courses by viewModel.courses.collectAsStateWithLifecycle()
    val folders by viewModel.folders.collectAsStateWithLifecycle()
    val allTerms by viewModel.allTerms.collectAsStateWithLifecycle()
    val activeFolderId by viewModel.activeFolderId.collectAsStateWithLifecycle()

    var showCoursePicker by remember { mutableStateOf(false) }
    var noteTarget by remember { mutableStateOf<TranscriptSegmentEntity?>(null) }
    var noteDraft by remember { mutableStateOf("") }
    var inspectedTerm by remember { mutableStateOf<MatchedTermRef?>(null) }

    val activeCourse = courses.find { it.id == settings.activeCourseId } ?: courses.firstOrNull()
    val activeFolder = folders.find { it.id == activeFolderId }
    val isEmpty = !live.isRunning && live.segments.isEmpty()
    val isPostSaved = !live.isRunning && live.segments.isNotEmpty()
    val listState = rememberLazyListState()

    val isAtBottom by remember {
        derivedStateOf {
            val layout = listState.layoutInfo
            val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index ?: 0
            layout.totalItemsCount <= 1 || lastVisible >= layout.totalItemsCount - 2
        }
    }

    LaunchedEffect(live.segments.size, live.interimText.isNotBlank()) {
        val count = live.segments.size + if (live.isRunning && !live.isPaused) 1 else 0
        if (count > 0 && isAtBottom) {
            listState.animateScrollToItem(count - 1)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants[Manifest.permission.RECORD_AUDIO] == true) {
            viewModel.startLecture(activeCourse?.id ?: 1L, activeFolder?.id)
        } else {
            viewModel.emitToast("需要麦克风权限才能进行课堂实时翻译")
        }
    }

    fun requestStart() {
        if (settings.deepgramApiKey.isBlank()) {
            onOpenSettings(SettingsPane.ASR)
            viewModel.emitToast("请先配置 Deepgram API Key")
            return
        }
        val micOk = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (micOk) {
            viewModel.startLecture(activeCourse?.id ?: 1L, activeFolder?.id)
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            // Unified Minimal Gemini / ChatGPT Mobile Topbar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IconButton(onClick = onOpenDrawer, modifier = Modifier.size(40.dp)) {
                        Icon(
                            Icons.Rounded.Menu,
                            contentDescription = "展开侧边栏",
                            tint = colors.textSecondary,
                            modifier = Modifier.size(21.dp)
                        )
                    }

                    if (activeFolder != null) {
                        Surface(
                            shape = CircleShape,
                            color = colors.surfaceSubtle,
                            border = BorderStroke(1.dp, colors.border)
                        ) {
                            Row(
                                modifier = Modifier.padding(
                                    start = 10.dp,
                                    end = if (live.isRunning) 10.dp else 4.dp,
                                    top = 4.dp,
                                    bottom = 4.dp
                                ),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.Folder,
                                    contentDescription = null,
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = activeFolder.name,
                                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp),
                                    color = colors.text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 110.dp)
                                )
                                if (!live.isRunning) {
                                    Box(
                                        modifier = Modifier
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .clickable { viewModel.selectActiveFolder(null) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Rounded.Close,
                                            contentDescription = "退出文件夹",
                                            tint = colors.textMuted,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (!isEmpty) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(enabled = !live.isRunning && !live.isStarting) { showCoursePicker = true }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = if (live.isRunning) live.courseName else (activeCourse?.name ?: "选择课程"),
                                style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.5.sp),
                                color = colors.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 160.dp)
                            )
                            if (!live.isRunning) {
                                Icon(
                                    Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = null,
                                    tint = colors.textMuted,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    } else if (activeFolder == null) {
                        Text(
                            text = "声弧",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = (-0.2).sp
                            ),
                            color = colors.text
                        )
                    }
                }

                // Right Minimal Utility Actions (A- / A+ when reading + Theme toggle)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (!isEmpty) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { viewModel.updateDisplay(fontSizeSp = settings.fontSizeSp - 1) }
                                .padding(horizontal = 7.dp, vertical = 6.dp)
                        ) {
                            Text(
                                "A−",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.textSecondary
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { viewModel.updateDisplay(fontSizeSp = settings.fontSizeSp + 1) }
                                .padding(horizontal = 7.dp, vertical = 6.dp)
                        ) {
                            Text(
                                "A+",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.textSecondary
                            )
                        }
                    }
                    IconButton(
                        onClick = { viewModel.updateDisplay(cinemaDarkMode = !settings.cinemaDarkMode) },
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            if (settings.cinemaDarkMode) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                            contentDescription = "切换深浅主题",
                            tint = colors.textSecondary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }

            // Main Reading Canvas (Welcome Stage OR Editorial Stream)
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (isEmpty) {
                    // Serene Gemini / ChatGPT Centered Welcome Stage
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        ArcFlowMark(
                            size = 48.dp,
                            tint = colors.text.copy(alpha = 0.92f)
                        )
                        Spacer(Modifier.height(16.dp))
                        Text(
                            text = "准备好开始同传",
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontSize = 25.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = (-0.5).sp
                            ),
                            color = colors.text,
                            textAlign = TextAlign.Center
                        )
                        if (activeFolder != null) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "将归档至「${activeFolder.name}」",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textMuted,
                                textAlign = TextAlign.Center
                            )
                        }
                        Spacer(Modifier.height(32.dp))
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp)
                    ) {
                        itemsIndexed(live.segments, key = { _, seg -> seg.id }) { idx, seg ->
                            ArcEditorialUtterance(
                                segment = seg,
                                allTerms = allTerms,
                                fontSizeSp = settings.fontSizeSp,
                                showTopDivider = idx > 0,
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

                        if (live.isRunning && !live.isPaused) {
                            item(key = "live_interim_row") {
                                ArcInlineInterimUtterance(
                                    elapsedSeconds = live.elapsedSeconds,
                                    interimText = live.interimText
                                )
                            }
                        }
                    }

                    // Centered ChatGPT-style Scroll-to-Bottom Button
                    androidx.compose.animation.AnimatedVisibility(
                        visible = live.segments.isNotEmpty() && !isAtBottom,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 12.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = colors.surfaceElevated,
                            border = BorderStroke(1.dp, colors.borderStrong),
                            shadowElevation = 4.dp,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .clickable {
                                    scope.launch {
                                        val lastIdx = (live.segments.size + if (live.isRunning && !live.isPaused) 1 else 0) - 1
                                        if (lastIdx >= 0) listState.animateScrollToItem(lastIdx)
                                    }
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Rounded.ArrowDownward,
                                    contentDescription = "跳至最新",
                                    tint = colors.text,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Floating Mobile Gemini / ChatGPT Composer Command Dock
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, colors.bg.copy(alpha = 0.96f), colors.bg)
                        )
                    )
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val showStatusMsg = !live.statusMessage.isNullOrBlank() &&
                    (live.asrState == AsrConnectionState.ERROR || live.asrState == AsrConnectionState.RECONNECTING)

                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = if (colors.isDark) colors.surface else colors.surfaceElevated,
                    border = BorderStroke(1.dp, colors.borderStrong),
                    shadowElevation = if (colors.isDark) 6.dp else 3.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (showStatusMsg) {
                            Text(
                                text = live.statusMessage.orEmpty(),
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                color = if (live.asrState == AsrConnectionState.ERROR) colors.danger else colors.textMuted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        when {
                            live.isRunning -> {
                                // Running / Paused Dock
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                                    ) {
                                        ArcAcousticEqualizer(
                                            level = live.audioLevel,
                                            isPaused = live.isPaused,
                                            tick = live.elapsedSeconds
                                        )
                                        ArcStatusDot(state = live.asrState, isPaused = live.isPaused)
                                        Text(
                                            text = if (live.isPaused) "已暂停" else live.asrState.label,
                                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                                            color = colors.text
                                        )
                                    }
                                    Text(
                                        text = "${LectureExporter.formatDuration(live.elapsedSeconds)} · ${live.segments.size} 句",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                                        color = colors.textMuted
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = Color.Transparent,
                                        border = BorderStroke(1.dp, colors.borderStrong),
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .clickable(enabled = !live.isStopping) {
                                                viewModel.starLatest()
                                                viewModel.emitToast("已切换最新一句重点")
                                            }
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                Icons.Rounded.StarOutline,
                                                contentDescription = "标记重点",
                                                tint = colors.textSecondary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }

                                    Surface(
                                        shape = CircleShape,
                                        color = Color.Transparent,
                                        border = BorderStroke(1.dp, colors.borderStrong),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(38.dp)
                                            .clip(CircleShape)
                                            .clickable(enabled = !live.isStopping) {
                                                if (live.isPaused) viewModel.resumeLecture() else viewModel.pauseLecture()
                                            }
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center
                                        ) {
                                            Icon(
                                                if (live.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                                contentDescription = null,
                                                tint = colors.text,
                                                modifier = Modifier.size(17.dp)
                                            )
                                            Spacer(Modifier.width(5.dp))
                                            Text(
                                                text = if (live.isPaused) "继续" else "暂停",
                                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp),
                                                color = colors.text
                                            )
                                        }
                                    }

                                    Surface(
                                        shape = CircleShape,
                                        color = colors.dangerSoft,
                                        border = BorderStroke(1.dp, colors.danger.copy(alpha = 0.36f)),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(38.dp)
                                            .clip(CircleShape)
                                            .clickable(enabled = !live.isStopping) { viewModel.stopLecture() }
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center
                                        ) {
                                            Icon(
                                                Icons.Rounded.Stop,
                                                contentDescription = null,
                                                tint = colors.danger,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(Modifier.width(5.dp))
                                            Text(
                                                text = if (live.isStopping) "保存中…" else "结束",
                                                style = MaterialTheme.typography.labelLarge.copy(
                                                    fontSize = 13.5.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                ),
                                                color = colors.danger
                                            )
                                        }
                                    }
                                }
                            }

                            isPostSaved -> {
                                // Post-session saved bar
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
                                            text = "已保存 · ${live.segments.size} 句",
                                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                                            color = colors.textMuted
                                        )
                                        live.sessionId?.let { sid ->
                                            Text(
                                                text = "打开归档",
                                                style = MaterialTheme.typography.labelMedium.copy(
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Medium
                                                ),
                                                color = colors.accent,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .clickable { onOpenSessionDetail(sid) }
                                                    .padding(horizontal = 6.dp, vertical = 3.dp)
                                            )
                                        }
                                    }

                                    Button(
                                        onClick = { requestStart() },
                                        enabled = !live.isStarting,
                                        shape = CircleShape,
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = colors.ctaBg,
                                            contentColor = colors.ctaText
                                        ),
                                        modifier = Modifier.height(38.dp)
                                    ) {
                                        Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            if (live.isStarting) "连接中…" else "新录制",
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }

                            else -> {
                                // Idle Gemini / ChatGPT Composer Pill Card
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    // Course pill
                                    Surface(
                                        shape = CircleShape,
                                        color = colors.surfaceSubtle,
                                        border = BorderStroke(1.dp, colors.border),
                                        modifier = Modifier
                                            .weight(1f, fill = false)
                                            .height(34.dp)
                                            .clip(CircleShape)
                                            .clickable(enabled = !live.isStarting) { showCoursePicker = true }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(start = 12.dp, end = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = activeCourse?.name ?: "选择课程",
                                                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp),
                                                color = colors.text,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Icon(
                                                Icons.Rounded.KeyboardArrowDown,
                                                contentDescription = null,
                                                tint = colors.textMuted,
                                                modifier = Modifier.size(15.dp)
                                            )
                                        }
                                    }

                                    // Engine / Model pill
                                    Surface(
                                        shape = CircleShape,
                                        color = Color.Transparent,
                                        border = BorderStroke(1.dp, colors.border),
                                        modifier = Modifier
                                            .height(34.dp)
                                            .clip(CircleShape)
                                            .clickable { onOpenSettings(SettingsPane.LLM) }
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(horizontal = 11.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = settings.activeEngineSummary(),
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                                                color = colors.textSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }

                                // Primary Monochrome Start CTA (full-width pill on mobile for crisp thumb reach)
                                Button(
                                    onClick = { requestStart() },
                                    enabled = !live.isStarting,
                                    shape = CircleShape,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = colors.ctaBg,
                                        contentColor = colors.ctaText
                                    ),
                                    modifier = Modifier.fillMaxWidth().height(44.dp)
                                ) {
                                    Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(7.dp))
                                    Text(
                                        text = if (live.isStarting) "连接中…" else "开始同传",
                                        fontSize = 14.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }

                // Quiet Missing Key Footnote below Composer (exact Web UI pattern)
                if (!live.isRunning && settings.deepgramApiKey.isBlank()) {
                    Spacer(Modifier.height(9.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "首次使用需配置 Deepgram Key",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                            color = colors.textMuted
                        )
                        Text(
                            text = "去设置",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            color = colors.accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onOpenSettings(SettingsPane.ASR) }
                                .padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }
    }

    // Course Picker Bottom Sheet
    if (showCoursePicker) {
        ModalBottomSheet(
            onDismissRequest = { showCoursePicker = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.surfaceElevated,
            contentColor = colors.text
        ) {
            Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp)) {
                Text(
                    "选择课程术语库",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.text,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
                HorizontalDivider(thickness = 0.8.dp, color = colors.border)
                courses.forEach { course ->
                    val selected = course.id == activeCourse?.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                viewModel.selectActiveCourse(course.id)
                                showCoursePicker = false
                            }
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            Icons.Outlined.Book,
                            contentDescription = null,
                            tint = if (selected) colors.text else colors.textMuted,
                            modifier = Modifier.size(19.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = course.name,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 14.5.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                ),
                                color = if (selected) colors.text else colors.textSecondary
                            )
                            if (course.domain.isNotBlank()) {
                                Text(
                                    text = course.domain,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.textMuted
                                )
                            }
                        }
                        if (selected) {
                            Icon(Icons.Rounded.Check, contentDescription = null, tint = colors.text, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }

    // Classroom Note Modal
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

    // Inline Term Definition Modal
    inspectedTerm?.let { term ->
        AlertDialog(
            onDismissRequest = { inspectedTerm = null },
            containerColor = colors.surfaceElevated,
            title = { Text(term.englishTerm, color = colors.text) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = term.chineseTranslation,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.text
                    )
                    if (term.notes.isNotBlank()) {
                        Text(
                            text = term.notes,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary
                        )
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
