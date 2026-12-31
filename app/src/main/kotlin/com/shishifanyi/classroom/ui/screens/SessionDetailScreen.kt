package com.shishifanyi.classroom.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shishifanyi.classroom.data.db.TranscriptSegmentEntity
import com.shishifanyi.classroom.export.ExportFormat
import com.shishifanyi.classroom.export.LectureExporter
import com.shishifanyi.classroom.translation.GlossaryMatcher
import com.shishifanyi.classroom.translation.MatchedTermRef
import com.shishifanyi.classroom.ui.MainViewModel
import com.shishifanyi.classroom.ui.theme.CinemaSecondary
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionDetailScreen(
    sessionId: Long,
    viewModel: MainViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val session by viewModel.observeSession(sessionId).collectAsStateWithLifecycle(initialValue = null)
    val segments by viewModel.observeSessionSegments(sessionId).collectAsStateWithLifecycle(initialValue = emptyList())
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val summarizing by viewModel.summaryGenerating.collectAsStateWithLifecycle()
    val polishingProgress by viewModel.polishingProgress.collectAsStateWithLifecycle()

    var starredOnly by remember { mutableStateOf(false) }
    var showExportMenu by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var titleDraft by remember { mutableStateOf("") }
    var noteTarget by remember { mutableStateOf<TranscriptSegmentEntity?>(null) }
    var noteDraft by remember { mutableStateOf("") }
    var inspectedTerm by remember { mutableStateOf<MatchedTermRef?>(null) }

    val degradedCount = remember(segments) {
        segments.count { GlossaryMatcher.isDegradedSegment(it) }
    }
    val displayed = remember(segments, starredOnly) {
        if (starredOnly) segments.filter { it.isStarred } else segments
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                        }
                    },
                    title = {
                        Text(
                            session?.title ?: "课堂详情",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium
                        )
                    },
                    actions = {
                        IconButton(onClick = {
                            titleDraft = session?.title.orEmpty()
                            showRenameDialog = true
                        }) {
                            Icon(Icons.Rounded.Edit, contentDescription = "重命名", modifier = Modifier.size(19.dp))
                        }
                        IconButton(onClick = { showExportMenu = true }) {
                            Icon(Icons.Rounded.Share, contentDescription = "导出分享", modifier = Modifier.size(19.dp))
                        }
                        DropdownMenu(
                            expanded = showExportMenu,
                            onDismissRequest = { showExportMenu = false }
                        ) {
                            ExportFormat.entries.forEach { fmt ->
                                DropdownMenuItem(
                                    text = { Text("导出 ${fmt.label}") },
                                    onClick = {
                                        showExportMenu = false
                                        session?.let { s ->
                                            scope.launch {
                                                LectureExporter.shareExportAsync(context, s, segments, fmt)
                                                    .onFailure { err ->
                                                        viewModel.emitToast("导出失败：${err.message}")
                                                    }
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                )
                HorizontalDivider(thickness = 0.8.dp, color = MaterialTheme.colorScheme.outline)
            }
        }
    ) { innerPadding ->
        val s = session
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = !starredOnly,
                        onClick = { starredOnly = false },
                        label = { Text("全部 (${segments.size})") }
                    )
                    FilterChip(
                        selected = starredOnly,
                        onClick = { starredOnly = true },
                        leadingIcon = {
                            Icon(Icons.Rounded.Star, contentDescription = null, modifier = Modifier.size(15.dp), tint = CinemaSecondary)
                        },
                        label = { Text("重点 (${segments.count { it.isStarred }})") }
                    )
                    OutlinedButton(
                        enabled = s != null && segments.isNotEmpty() && polishingProgress == null,
                        onClick = {
                            if (s != null) {
                                viewModel.batchPolishSession(s, onlyDegraded = degradedCount > 0)
                            }
                        },
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        if (polishingProgress != null) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(5.dp))
                            Text("精译中 $polishingProgress")
                        } else {
                            Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(15.dp), tint = CinemaSecondary)
                            Spacer(Modifier.width(5.dp))
                            Text(if (degradedCount > 0) "一键精译 ($degradedCount)" else "全课精译")
                        }
                    }
                    OutlinedButton(
                        enabled = s != null && segments.isNotEmpty() && !summarizing,
                        onClick = { if (s != null) viewModel.generateSummary(s, segments) },
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        if (summarizing) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp))
                        }
                        Spacer(Modifier.width(5.dp))
                        Text("AI 总结")
                    }
                }
            }

            if (s != null && s.summaryMarkdown.isNotBlank()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, CinemaSecondary.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = CinemaSecondary, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(7.dp))
                                Text("课后 AI 总结与词汇回顾", style = MaterialTheme.typography.titleMedium, color = CinemaSecondary)
                            }
                            Spacer(Modifier.height(9.dp))
                            Text(
                                text = s.summaryMarkdown,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            items(displayed, key = { it.id }) { seg ->
                TranscriptCard(
                    segment = seg,
                    fontSizeSp = settings.fontSizeSp,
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

    if (showRenameDialog) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("修改课程标题") },
            text = {
                OutlinedTextField(
                    value = titleDraft,
                    onValueChange = { titleDraft = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.updateSessionTitle(sessionId, titleDraft)
                    showRenameDialog = false
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { showRenameDialog = false }) { Text("取消") } }
        )
    }

    noteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { noteTarget = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("编辑课堂笔记") },
            text = {
                OutlinedTextField(
                    value = noteDraft,
                    onValueChange = { noteDraft = it },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3
                )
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
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("中文：${term.chineseTranslation}", style = MaterialTheme.typography.titleMedium)
                    if (term.notes.isNotBlank()) {
                        Text("备注：${term.notes}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            },
            confirmButton = { Button(onClick = { inspectedTerm = null }) { Text("关闭") } }
        )
    }
}
