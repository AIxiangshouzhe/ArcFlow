package com.shishifanyi.classroom.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shishifanyi.classroom.data.db.CourseEntity
import com.shishifanyi.classroom.data.db.FolderEntity
import com.shishifanyi.classroom.data.db.LectureSessionEntity
import com.shishifanyi.classroom.export.ExportFormat
import com.shishifanyi.classroom.export.LectureExporter
import com.shishifanyi.classroom.ui.MainViewModel
import com.shishifanyi.classroom.ui.SessionDateGrouping
import com.shishifanyi.classroom.ui.components.ArcFlowMark
import com.shishifanyi.classroom.ui.theme.ArcFlowTheme
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspaceDrawerContent(
    viewModel: MainViewModel,
    activeRoute: String, // "live" | "glossary" | "detail"
    activeDetailSessionId: Long?,
    onNavigateLive: (clearFolder: Boolean) -> Unit,
    onNavigateGlossary: () -> Unit,
    onOpenSession: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    onCloseDrawer: () -> Unit
) {
    val colors = ArcFlowTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val live by viewModel.liveState.collectAsStateWithLifecycle()
    val folders by viewModel.folders.collectAsStateWithLifecycle()
    val courses by viewModel.courses.collectAsStateWithLifecycle()
    val allTerms by viewModel.allTerms.collectAsStateWithLifecycle()
    val activeFolderId by viewModel.activeFolderId.collectAsStateWithLifecycle()
    val query by viewModel.historyQuery.collectAsStateWithLifecycle()
    val filteredSessions by viewModel.historySessions.collectAsStateWithLifecycle()
    val allSessions by viewModel.allSessions.collectAsStateWithLifecycle()

    var showNewFolderDialog by remember { mutableStateOf(false) }
    var newFolderPendingMoveSession by remember { mutableStateOf<LectureSessionEntity?>(null) }
    var folderMenuTarget by remember { mutableStateOf<FolderEntity?>(null) }
    var renameFolderTarget by remember { mutableStateOf<FolderEntity?>(null) }
    var deleteFolderTarget by remember { mutableStateOf<FolderEntity?>(null) }

    var sessionMenuTarget by remember { mutableStateOf<LectureSessionEntity?>(null) }
    var renameSessionTarget by remember { mutableStateOf<LectureSessionEntity?>(null) }
    var moveSessionTarget by remember { mutableStateOf<LectureSessionEntity?>(null) }
    var courseSessionTarget by remember { mutableStateOf<LectureSessionEntity?>(null) }
    var exportSessionTarget by remember { mutableStateOf<LectureSessionEntity?>(null) }
    var deleteSessionTarget by remember { mutableStateOf<LectureSessionEntity?>(null) }

    val validFolderIds = remember(folders) { folders.mapTo(HashSet()) { it.id } }
    val showFolders = query.isBlank()
    val rootSessions = remember(filteredSessions, validFolderIds, showFolders) {
        if (showFolders) {
            filteredSessions.filter { it.folderId == null || it.folderId !in validFolderIds }
        } else {
            filteredSessions
        }
    }
    val groupedSessions = remember(rootSessions) {
        SessionDateGrouping.groupSessions(rootSessions)
    }

    ModalDrawerSheet(
        drawerContainerColor = colors.sidebarBg,
        drawerContentColor = colors.text,
        drawerShape = RoundedCornerShape(topEnd = 20.dp, bottomEnd = 20.dp),
        modifier = Modifier.width(304.dp).fillMaxHeight()
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Top Brand Header (Gemini / ChatGPT mobile drawer header)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            onNavigateLive(true)
                            onCloseDrawer()
                        }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    ArcFlowMark(size = 22.dp, tint = colors.text)
                    Text(
                        text = "声弧",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.2).sp
                        ),
                        color = colors.text
                    )
                }

                IconButton(onClick = onCloseDrawer, modifier = Modifier.size(36.dp)) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = "收起侧边栏",
                        tint = colors.textSecondary,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }

            // Search Pill (ChatGPT mobile style)
            Surface(
                shape = CircleShape,
                color = colors.surface,
                border = BorderStroke(1.dp, colors.border),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .height(38.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.Search,
                        contentDescription = null,
                        tint = colors.textMuted,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(
                                "搜索课堂记录",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                                color = colors.textMuted
                            )
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = { viewModel.setHistoryQuery(it) },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 13.sp,
                                color = colors.text
                            ),
                            cursorBrush = SolidColor(colors.text),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (query.isNotEmpty()) {
                        IconButton(
                            onClick = { viewModel.setHistoryQuery("") },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "清除搜索",
                                tint = colors.textMuted,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))

            // Primary Workspace Actions
            Column(
                modifier = Modifier.padding(horizontal = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                val isNewLiveActive = activeRoute == "live" && (live.isRunning || activeFolderId == null)
                val liveBg = when {
                    live.isRunning && !live.isPaused -> colors.liveSoft
                    live.isRunning && live.isPaused -> colors.warnSoft
                    isNewLiveActive -> colors.surfaceActive
                    else -> Color.Transparent
                }
                val liveContentColor = when {
                    live.isRunning && !live.isPaused -> colors.live
                    live.isRunning && live.isPaused -> colors.warn
                    isNewLiveActive -> colors.text
                    else -> colors.textSecondary
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(liveBg)
                        .clickable {
                            onNavigateLive(true)
                            onCloseDrawer()
                        }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (live.isRunning) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (live.isPaused) colors.warn else colors.live)
                        )
                    } else {
                        Icon(
                            Icons.Rounded.Add,
                            contentDescription = null,
                            tint = liveContentColor,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Text(
                        text = when {
                            live.isRunning && live.isPaused -> "已暂停"
                            live.isRunning -> "正在同传"
                            else -> "新课堂"
                        },
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp),
                        color = liveContentColor,
                        modifier = Modifier.weight(1f)
                    )
                    if (live.isRunning) {
                        Text(
                            text = LectureExporter.formatDuration(live.elapsedSeconds),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = liveContentColor
                        )
                    }
                }

                val isGlossaryActive = activeRoute == "glossary"
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isGlossaryActive) colors.surfaceActive else Color.Transparent)
                        .clickable {
                            onNavigateGlossary()
                            onCloseDrawer()
                        }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        Icons.Outlined.Book,
                        contentDescription = null,
                        tint = if (isGlossaryActive) colors.text else colors.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "术语库",
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp),
                        color = if (isGlossaryActive) colors.text else colors.textSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    if (allTerms.isNotEmpty()) {
                        Text(
                            text = allTerms.size.toString(),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = colors.textMuted
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // Scrollable Folders + Date-Grouped Sessions
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 2.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (showFolders) {
                    item(key = "folder_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                "文件夹",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                                color = colors.textMuted
                            )
                            IconButton(
                                onClick = {
                                    newFolderPendingMoveSession = null
                                    showNewFolderDialog = true
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Add,
                                    contentDescription = "新建文件夹",
                                    tint = colors.textMuted,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    folders.forEach { folder ->
                        val children = allSessions.filter { it.folderId == folder.id }
                        item(key = "folder_${folder.id}") {
                            FolderDrawerRow(
                                folder = folder,
                                childCount = children.size,
                                isSelected = activeRoute == "live" && activeFolderId == folder.id,
                                onToggleCollapse = { viewModel.toggleFolderCollapsed(folder) },
                                onSelectFolder = {
                                    if (live.isRunning) {
                                        viewModel.toggleFolderCollapsed(folder)
                                    } else {
                                        if (folder.collapsed) viewModel.expandFolder(folder.id)
                                        viewModel.selectActiveFolder(folder.id)
                                        onNavigateLive(false)
                                        onCloseDrawer()
                                    }
                                },
                                onMoreClick = { folderMenuTarget = folder }
                            )
                        }

                        if (!folder.collapsed && children.isNotEmpty()) {
                            items(children, key = { "fchild_${folder.id}_${it.id}" }) { child ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 18.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(1.dp)
                                            .height(40.dp)
                                            .background(colors.border)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    SessionDrawerRow(
                                        session = child,
                                        isSelected = activeRoute == "detail" && activeDetailSessionId == child.id,
                                        onClick = {
                                            onOpenSession(child.id)
                                            onCloseDrawer()
                                        },
                                        onMoreClick = { sessionMenuTarget = child },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }

                val hasAnyContent = (showFolders && folders.isNotEmpty()) || groupedSessions.isNotEmpty()
                if (!hasAnyContent) {
                    item(key = "empty_history") {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (query.isNotBlank()) "无匹配记录" else "暂无记录",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textMuted
                            )
                        }
                    }
                } else {
                    groupedSessions.forEach { (label, list) ->
                        item(key = "group_$label") {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                                color = colors.textMuted,
                                modifier = Modifier.padding(start = 10.dp, top = 12.dp, bottom = 4.dp)
                            )
                        }
                        items(list, key = { "sess_${it.id}" }) { session ->
                            SessionDrawerRow(
                                session = session,
                                isSelected = activeRoute == "detail" && activeDetailSessionId == session.id,
                                onClick = {
                                    onOpenSession(session.id)
                                    onCloseDrawer()
                                },
                                onMoreClick = { sessionMenuTarget = session }
                            )
                        }
                    }
                }
            }

            // Pinned Settings Footer
            HorizontalDivider(thickness = 0.8.dp, color = colors.border)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .height(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable {
                        onCloseDrawer()
                        onOpenSettings()
                    }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    Icons.Outlined.Settings,
                    contentDescription = null,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(19.dp)
                )
                Text(
                    text = "设置",
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp),
                    color = colors.text,
                    modifier = Modifier.weight(1f)
                )
                if (settings.deepgramApiKey.isBlank()) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(colors.warn)
                    )
                }
            }
        }
    }

    // Folder Actions Bottom Sheet
    folderMenuTarget?.let { folder ->
        ModalBottomSheet(
            onDismissRequest = { folderMenuTarget = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.surfaceElevated,
            contentColor = colors.text
        ) {
            Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp)) {
                Text(
                    text = folder.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
                HorizontalDivider(thickness = 0.8.dp, color = colors.border)
                DrawerSheetActionRow(Icons.Outlined.Edit, "重命名") {
                    folderMenuTarget = null
                    renameFolderTarget = folder
                }
                DrawerSheetActionRow(Icons.Outlined.DeleteOutline, "删除文件夹", danger = true) {
                    folderMenuTarget = null
                    deleteFolderTarget = folder
                }
            }
        }
    }

    // Session Actions Bottom Sheet (ChatGPT / Gemini Mobile Style)
    sessionMenuTarget?.let { session ->
        ModalBottomSheet(
            onDismissRequest = { sessionMenuTarget = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.surfaceElevated,
            contentColor = colors.text
        ) {
            Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp)) {
                Text(
                    text = session.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
                HorizontalDivider(thickness = 0.8.dp, color = colors.border)
                DrawerSheetActionRow(Icons.Outlined.Edit, "重命名") {
                    sessionMenuTarget = null
                    renameSessionTarget = session
                }
                DrawerSheetActionRow(Icons.Outlined.AutoAwesome, "AI 命名") {
                    sessionMenuTarget = null
                    viewModel.manualAiTitleSession(session)
                }
                DrawerSheetActionRow(Icons.AutoMirrored.Outlined.DriveFileMove, "移至文件夹") {
                    sessionMenuTarget = null
                    moveSessionTarget = session
                }
                DrawerSheetActionRow(Icons.Outlined.Book, "所属课程 · ${session.courseName}") {
                    sessionMenuTarget = null
                    courseSessionTarget = session
                }
                DrawerSheetActionRow(Icons.Outlined.FileDownload, "导出记录") {
                    sessionMenuTarget = null
                    exportSessionTarget = session
                }
                val isLiveSession = (live.isRunning || live.isStarting || live.isStopping) && live.sessionId == session.id
                if (!isLiveSession) {
                    HorizontalDivider(thickness = 0.8.dp, color = colors.border, modifier = Modifier.padding(vertical = 4.dp))
                    DrawerSheetActionRow(Icons.Outlined.DeleteOutline, "删除", danger = true) {
                        sessionMenuTarget = null
                        deleteSessionTarget = session
                    }
                }
            }
        }
    }

    // Move Session to Folder Bottom Sheet
    moveSessionTarget?.let { session ->
        ModalBottomSheet(
            onDismissRequest = { moveSessionTarget = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.surfaceElevated,
            contentColor = colors.text
        ) {
            Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("移至文件夹", style = MaterialTheme.typography.titleMedium, color = colors.text)
                    TextButton(onClick = {
                        moveSessionTarget = null
                        newFolderPendingMoveSession = session
                        showNewFolderDialog = true
                    }) {
                        Text("新建文件夹", color = colors.accent)
                    }
                }
                HorizontalDivider(thickness = 0.8.dp, color = colors.border)
                if (session.folderId != null) {
                    DrawerSheetActionRow(Icons.Outlined.FolderOff, "移出文件夹") {
                        viewModel.moveSessionToFolder(session.id, null)
                        moveSessionTarget = null
                    }
                }
                if (folders.isEmpty()) {
                    Text(
                        "暂无文件夹，点击右上角新建",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textMuted,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp)
                    )
                } else {
                    folders.forEach { folder ->
                        DrawerSheetPickerRow(
                            icon = Icons.Outlined.Folder,
                            label = folder.name,
                            selected = session.folderId == folder.id
                        ) {
                            viewModel.moveSessionToFolder(session.id, folder.id, folder.name)
                            moveSessionTarget = null
                        }
                    }
                }
            }
        }
    }

    // Change Session Course Bottom Sheet
    courseSessionTarget?.let { session ->
        ModalBottomSheet(
            onDismissRequest = { courseSessionTarget = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.surfaceElevated,
            contentColor = colors.text
        ) {
            Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp)) {
                Text(
                    "所属课程",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.text,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
                HorizontalDivider(thickness = 0.8.dp, color = colors.border)
                courses.forEach { course ->
                    DrawerSheetPickerRow(
                        icon = Icons.Outlined.Book,
                        label = course.name,
                        selected = session.courseId == course.id
                    ) {
                        viewModel.changeSessionCourse(session.id, course)
                        courseSessionTarget = null
                    }
                }
            }
        }
    }

    // Export Session Bottom Sheet
    exportSessionTarget?.let { session ->
        ModalBottomSheet(
            onDismissRequest = { exportSessionTarget = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.surfaceElevated,
            contentColor = colors.text
        ) {
            Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp)) {
                Text(
                    "导出记录",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.text,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
                HorizontalDivider(thickness = 0.8.dp, color = colors.border)
                ExportFormat.entries.forEach { fmt ->
                    DrawerSheetActionRow(Icons.Outlined.FileDownload, fmt.label) {
                        exportSessionTarget = null
                        scope.launch {
                            val segs = viewModel.getSessionSegmentsOnce(session.id)
                            LectureExporter.shareExportAsync(context, session, segs, fmt)
                                .onFailure { viewModel.emitToast("导出失败：${it.message}") }
                        }
                    }
                }
            }
        }
    }

    // Dialogs: Create Folder / Rename Folder / Rename Session / Confirm Deletes
    if (showNewFolderDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewFolderDialog = false },
            containerColor = colors.surfaceElevated,
            title = { Text("新建文件夹", color = colors.text) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = { Text("文件夹名称") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    enabled = name.isNotBlank(),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.ctaBg, contentColor = colors.ctaText),
                    onClick = {
                        val pending = newFolderPendingMoveSession
                        val folderName = name.trim()
                        showNewFolderDialog = false
                        if (pending != null) {
                            viewModel.createFolder(folderName, selectAfterCreate = false) { newId ->
                                viewModel.moveSessionToFolder(pending.id, newId, folderName)
                            }
                        } else {
                            viewModel.createFolder(folderName, selectAfterCreate = true)
                            if (!live.isRunning) {
                                onNavigateLive(false)
                                onCloseDrawer()
                            }
                        }
                    }
                ) { Text("创建") }
            },
            dismissButton = {
                TextButton(onClick = { showNewFolderDialog = false }) { Text("取消", color = colors.textSecondary) }
            }
        )
    }

    renameFolderTarget?.let { folder ->
        var name by remember(folder.id) { mutableStateOf(folder.name) }
        AlertDialog(
            onDismissRequest = { renameFolderTarget = null },
            containerColor = colors.surfaceElevated,
            title = { Text("重命名文件夹", color = colors.text) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    enabled = name.isNotBlank(),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.ctaBg, contentColor = colors.ctaText),
                    onClick = {
                        viewModel.renameFolder(folder.id, name)
                        renameFolderTarget = null
                    }
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { renameFolderTarget = null }) { Text("取消", color = colors.textSecondary) }
            }
        )
    }

    deleteFolderTarget?.let { folder ->
        AlertDialog(
            onDismissRequest = { deleteFolderTarget = null },
            containerColor = colors.surfaceElevated,
            title = { Text("删除文件夹", color = colors.text) },
            text = { Text("删除文件夹「${folder.name}」？（里面的课堂记录会保留）", color = colors.textSecondary) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteFolder(folder)
                    deleteFolderTarget = null
                }) { Text("删除", color = colors.danger) }
            },
            dismissButton = {
                TextButton(onClick = { deleteFolderTarget = null }) { Text("取消", color = colors.textSecondary) }
            }
        )
    }

    renameSessionTarget?.let { session ->
        var title by remember(session.id) { mutableStateOf(session.title) }
        AlertDialog(
            onDismissRequest = { renameSessionTarget = null },
            containerColor = colors.surfaceElevated,
            title = { Text("重命名", color = colors.text) },
            text = {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    enabled = title.isNotBlank(),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.ctaBg, contentColor = colors.ctaText),
                    onClick = {
                        viewModel.updateSessionTitle(session.id, title)
                        renameSessionTarget = null
                    }
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { renameSessionTarget = null }) { Text("取消", color = colors.textSecondary) }
            }
        )
    }

    deleteSessionTarget?.let { session ->
        AlertDialog(
            onDismissRequest = { deleteSessionTarget = null },
            containerColor = colors.surfaceElevated,
            title = { Text("删除课堂记录", color = colors.text) },
            text = { Text("确定删除「${session.title}」吗？此操作无法撤销。", color = colors.textSecondary) },
            confirmButton = {
                TextButton(onClick = {
                    val wasViewing = activeRoute == "detail" && activeDetailSessionId == session.id
                    viewModel.deleteSession(session.id)
                    deleteSessionTarget = null
                    if (wasViewing) onNavigateLive(false)
                }) { Text("删除", color = colors.danger) }
            },
            dismissButton = {
                TextButton(onClick = { deleteSessionTarget = null }) { Text("取消", color = colors.textSecondary) }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderDrawerRow(
    folder: FolderEntity,
    childCount: Int,
    isSelected: Boolean,
    onToggleCollapse: () -> Unit,
    onSelectFolder: () -> Unit,
    onMoreClick: () -> Unit
) {
    val colors = ArcFlowTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(if (isSelected) colors.surfaceActive else Color.Transparent)
            .combinedClickable(
                onClick = onSelectFolder,
                onLongClick = onMoreClick
            )
            .padding(start = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onToggleCollapse, modifier = Modifier.size(28.dp)) {
            Icon(
                if (folder.collapsed) Icons.Rounded.ChevronRight else Icons.Rounded.KeyboardArrowDown,
                contentDescription = "展开或折叠",
                tint = colors.textMuted,
                modifier = Modifier.size(16.dp)
            )
        }
        Icon(
            Icons.Outlined.Folder,
            contentDescription = null,
            tint = if (isSelected) colors.text else colors.textMuted,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(7.dp))
        Text(
            text = folder.name,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 13.5.sp,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
            ),
            color = if (isSelected) colors.text else colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (childCount > 0) {
            Text(
                text = childCount.toString(),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = colors.textMuted,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
        IconButton(onClick = onMoreClick, modifier = Modifier.size(30.dp)) {
            Icon(
                Icons.Rounded.MoreHoriz,
                contentDescription = "文件夹设置",
                tint = colors.textMuted,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SessionDrawerRow(
    session: LectureSessionEntity,
    isSelected: Boolean,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = ArcFlowTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(if (isSelected) colors.surfaceActive else Color.Transparent)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onMoreClick
            )
            .padding(start = 10.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = session.title,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 13.5.sp,
                fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal
            ),
            color = if (isSelected) colors.text else colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        IconButton(onClick = onMoreClick, modifier = Modifier.size(30.dp)) {
            Icon(
                Icons.Rounded.MoreHoriz,
                contentDescription = "更多操作",
                tint = colors.textMuted,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun DrawerSheetActionRow(
    icon: ImageVector,
    label: String,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    val colors = ArcFlowTheme.colors
    val tint = if (danger) colors.danger else colors.text
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Icon(icon, contentDescription = null, tint = if (danger) colors.danger else colors.textSecondary, modifier = Modifier.size(20.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp), color = tint)
    }
}

@Composable
private fun DrawerSheetPickerRow(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = ArcFlowTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, contentDescription = null, tint = if (selected) colors.text else colors.textMuted, modifier = Modifier.size(19.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 14.5.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
            ),
            color = if (selected) colors.text else colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (selected) {
            Icon(Icons.Rounded.Check, contentDescription = null, tint = colors.text, modifier = Modifier.size(18.dp))
        }
    }
}
