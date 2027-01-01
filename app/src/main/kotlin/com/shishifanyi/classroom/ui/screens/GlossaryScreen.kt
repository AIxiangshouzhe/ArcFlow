package com.shishifanyi.classroom.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.shishifanyi.classroom.data.slides.SlideDocumentExtractor
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shishifanyi.classroom.data.db.CourseEntity
import com.shishifanyi.classroom.data.db.TermEntity
import com.shishifanyi.classroom.translation.ExtractedTermCandidate
import com.shishifanyi.classroom.ui.MainViewModel
import com.shishifanyi.classroom.ui.theme.ArcFlowTheme

@Composable
fun GlossaryScreen(
    viewModel: MainViewModel,
    onOpenDrawer: () -> Unit
) {
    val colors = ArcFlowTheme.colors
    val courses by viewModel.courses.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val selectedCourseIdRaw by viewModel.selectedGlossaryCourseId.collectAsStateWithLifecycle()
    val terms by viewModel.glossaryTerms.collectAsStateWithLifecycle()
    val budget by viewModel.glossaryBudget.collectAsStateWithLifecycle()
    val extracting by viewModel.extractingTerms.collectAsStateWithLifecycle()

    val selectedCourse = courses.find { it.id == (selectedCourseIdRaw ?: settings.activeCourseId) }
        ?: courses.firstOrNull()
    val activeCourseId = selectedCourse?.id ?: 1L

    var searchQuery by remember { mutableStateOf("") }
    var editingTerm by remember { mutableStateOf<TermEntity?>(null) }
    var showAddCourseDialog by remember { mutableStateOf(false) }
    var deletingCourse by remember { mutableStateOf<CourseEntity?>(null) }
    var showCsvDialog by remember { mutableStateOf(false) }
    var showAiExtractDialog by remember { mutableStateOf(false) }

    val filteredTerms = remember(terms, searchQuery) {
        if (searchQuery.isBlank()) terms
        else {
            val q = searchQuery.trim().lowercase()
            terms.filter {
                it.englishTerm.lowercase().contains(q) ||
                    it.chineseTranslation.lowercase().contains(q) ||
                    it.notes.lowercase().contains(q)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Minimal Topbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onOpenDrawer, modifier = Modifier.size(40.dp)) {
                    Icon(
                        Icons.Rounded.Menu,
                        contentDescription = "展开侧边栏",
                        tint = colors.textSecondary,
                        modifier = Modifier.size(21.dp)
                    )
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "术语库",
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.5.sp),
                    color = colors.text
                )
            }

            IconButton(
                onClick = { viewModel.updateDisplay(cinemaDarkMode = !settings.cinemaDarkMode) },
                modifier = Modifier.size(38.dp)
            ) {
                Icon(
                    if (settings.cinemaDarkMode) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                    contentDescription = "切换主题",
                    tint = colors.textSecondary,
                    modifier = Modifier.size(19.dp)
                )
            }
        }

        // Course Tabs Row + New/Delete Course Ops
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                courses.forEach { course ->
                    val active = course.id == activeCourseId
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (active) colors.surfaceActive else Color.Transparent)
                            .clickable { viewModel.selectGlossaryCourse(course.id) }
                            .padding(horizontal = 11.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = course.name,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 13.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium
                            ),
                            color = if (active) colors.text else colors.textSecondary,
                            maxLines = 1
                        )
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showAddCourseDialog = true }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(Icons.Rounded.Add, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(15.dp))
                        Text("新课程", style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
                    }
                }
                if (courses.size > 1 && selectedCourse != null) {
                    IconButton(
                        onClick = { deletingCourse = selectedCourse },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            Icons.Outlined.DeleteOutline,
                            contentDescription = "删除当前课程",
                            tint = colors.textMuted,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }
        }

        HorizontalDivider(thickness = 0.8.dp, color = colors.border, modifier = Modifier.padding(top = 6.dp))

        // Search + Budget + Action Capsule Toolbar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Clean Search Bar
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = colors.surfaceSubtle,
                border = BorderStroke(1.dp, colors.borderStrong),
                modifier = Modifier.fillMaxWidth().height(38.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Search, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (searchQuery.isEmpty()) {
                            Text("搜索术语", style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp, color = colors.text),
                            cursorBrush = SolidColor(colors.text),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = "清除", tint = colors.textMuted, modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }

            // Inline ASR Budget + Action Pills
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val ratio = if (budget.tokenLimit > 0) {
                    (budget.estimatedTokens.toFloat() / budget.tokenLimit.toFloat()).coerceIn(0f, 1f)
                } else 0f

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "${budget.selectedCount} 词 · ${budget.estimatedTokens}/${budget.tokenLimit}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = colors.textMuted
                    )
                    LinearProgressIndicator(
                        progress = { ratio },
                        modifier = Modifier.width(68.dp).height(4.dp).clip(CircleShape),
                        color = if (ratio > 0.9f) colors.warn else colors.text,
                        trackColor = colors.borderStrong
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    GlossaryCapsuleButton("导入", primary = false) { showCsvDialog = true }
                    GlossaryCapsuleButton("AI 提取", primary = false) { showAiExtractDialog = true }
                    GlossaryCapsuleButton("添加", primary = true) {
                        editingTerm = TermEntity(courseId = activeCourseId, englishTerm = "", chineseTranslation = "")
                    }
                }
            }
        }

        HorizontalDivider(thickness = 0.8.dp, color = colors.border)

        // Minimalist Hairline-Divided Term Table
        if (filteredTerms.isEmpty()) {
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Text("暂无匹配术语", style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 28.dp)
            ) {
                items(filteredTerms, key = { it.id }) { term ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { editingTerm = term }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = term.englishTerm,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontSize = 14.5.sp,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = colors.text
                                    )
                                    Text(
                                        text = term.chineseTranslation,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
                                        color = colors.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (term.notes.isNotBlank()) {
                                    Text(
                                        text = term.notes,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                                        color = colors.textMuted,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (term.boostInAsr || term.keepEnglish) {
                                    Row(
                                        modifier = Modifier.padding(top = 3.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        if (term.boostInAsr) QuietTermTag("热词")
                                        if (term.keepEnglish) QuietTermTag("保留英文")
                                    }
                                }
                            }

                            IconButton(onClick = { editingTerm = term }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Outlined.Edit, contentDescription = "编辑", tint = colors.textMuted, modifier = Modifier.size(16.dp))
                            }
                            IconButton(onClick = { viewModel.deleteTerm(term) }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "删除", tint = colors.textMuted, modifier = Modifier.size(17.dp))
                            }
                        }
                        HorizontalDivider(thickness = 0.7.dp, color = colors.border, modifier = Modifier.padding(horizontal = 16.dp))
                    }
                }
            }
        }
    }

    // Dialogs
    editingTerm?.let { initial ->
        TermEditDialog(
            initial = initial,
            onDismiss = { editingTerm = null },
            onSave = {
                viewModel.addOrUpdateTerm(it)
                editingTerm = null
            }
        )
    }

    if (showAddCourseDialog) {
        AddCourseDialog(
            onDismiss = { showAddCourseDialog = false },
            onCreate = { name, domain ->
                viewModel.addCourse(name, domain, "")
                showAddCourseDialog = false
            }
        )
    }

    deletingCourse?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingCourse = null },
            containerColor = colors.surfaceElevated,
            title = { Text("删除课程", color = colors.text) },
            text = {
                Text(
                    "删除「${target.name}」及其 ${terms.size} 条术语？历史课堂记录不受影响。",
                    color = colors.textSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteCourse(target)
                    deletingCourse = null
                }) { Text("删除", color = colors.danger) }
            },
            dismissButton = {
                TextButton(onClick = { deletingCourse = null }) { Text("取消", color = colors.textSecondary) }
            }
        )
    }

    if (showCsvDialog) {
        CsvImportDialog(
            onDismiss = { showCsvDialog = false },
            onImport = { text ->
                viewModel.importCsvTerms(activeCourseId, text)
                showCsvDialog = false
            }
        )
    }

    if (showAiExtractDialog) {
        AiExtractTermsDialog(
            courseName = selectedCourse?.name ?: "EE & EV",
            isExtracting = extracting,
            onExtract = { slideText, cb ->
                viewModel.extractTermsFromSlides(activeCourseId, selectedCourse?.name ?: "EE & EV", slideText, cb)
            },
            onSaveSelected = { selected ->
                viewModel.addExtractedTerms(activeCourseId, selected)
                showAiExtractDialog = false
            },
            onDismiss = { showAiExtractDialog = false }
        )
    }
}

@Composable
private fun GlossaryCapsuleButton(label: String, primary: Boolean, onClick: () -> Unit) {
    val colors = ArcFlowTheme.colors
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = if (primary) colors.ctaBg else Color.Transparent,
        border = if (primary) null else BorderStroke(1.dp, colors.borderStrong),
        modifier = Modifier
            .height(32.dp)
            .clip(RoundedCornerShape(9.dp))
            .clickable(onClick = onClick)
    ) {
        Box(modifier = Modifier.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 12.5.sp,
                    fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Medium
                ),
                color = if (primary) colors.ctaText else colors.text
            )
        }
    }
}

@Composable
private fun QuietTermTag(text: String) {
    val colors = ArcFlowTheme.colors
    Surface(
        shape = RoundedCornerShape(5.dp),
        color = Color.Transparent,
        border = BorderStroke(0.8.dp, colors.border)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
            color = colors.textMuted,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp)
        )
    }
}

@Composable
private fun TermEditDialog(
    initial: TermEntity,
    onDismiss: () -> Unit,
    onSave: (TermEntity) -> Unit
) {
    val colors = ArcFlowTheme.colors
    var en by remember { mutableStateOf(initial.englishTerm) }
    var zh by remember { mutableStateOf(initial.chineseTranslation) }
    var notes by remember { mutableStateOf(initial.notes) }
    var keepEn by remember { mutableStateOf(initial.keepEnglish) }
    var boostAsr by remember { mutableStateOf(initial.boostInAsr) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceElevated,
        title = { Text(if (initial.id == 0L) "添加术语" else "编辑术语", color = colors.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = en,
                    onValueChange = { en = it },
                    label = { Text("英文术语") },
                    placeholder = { Text("SiC MOSFET") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = zh,
                    onValueChange = { zh = it },
                    label = { Text("中文译名") },
                    placeholder = { Text("碳化硅场效应管") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("备注（可选）") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("译文保留英文", style = MaterialTheme.typography.bodyMedium, color = colors.text)
                    Switch(
                        checked = keepEn,
                        onCheckedChange = { keepEn = it },
                        colors = SwitchDefaults.colors(checkedTrackColor = colors.live, checkedThumbColor = Color.White)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("加入 ASR 热词", style = MaterialTheme.typography.bodyMedium, color = colors.text)
                    Switch(
                        checked = boostAsr,
                        onCheckedChange = { boostAsr = it },
                        colors = SwitchDefaults.colors(checkedTrackColor = colors.live, checkedThumbColor = Color.White)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = en.isNotBlank() && zh.isNotBlank(),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = colors.ctaBg, contentColor = colors.ctaText),
                onClick = {
                    onSave(
                        initial.copy(
                            englishTerm = en,
                            chineseTranslation = zh,
                            notes = notes,
                            keepEnglish = keepEn,
                            boostInAsr = boostAsr
                        )
                    )
                }
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", color = colors.textSecondary) }
        }
    )
}

@Composable
private fun AddCourseDialog(
    onDismiss: () -> Unit,
    onCreate: (String, String) -> Unit
) {
    val colors = ArcFlowTheme.colors
    var name by remember { mutableStateOf("") }
    var domain by remember { mutableStateOf("Electrical Engineering & EV") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceElevated,
        title = { Text("新建课程", color = colors.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("课程名称") },
                    placeholder = { Text("电力系统分析") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = domain,
                    onValueChange = { domain = it },
                    label = { Text("领域") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank(),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = colors.ctaBg, contentColor = colors.ctaText),
                onClick = { onCreate(name, domain) }
            ) { Text("创建") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", color = colors.textSecondary) }
        }
    )
}

@Composable
private fun CsvImportDialog(
    onDismiss: () -> Unit,
    onImport: (String) -> Unit
) {
    val colors = ArcFlowTheme.colors
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceElevated,
        title = { Text("批量导入", color = colors.text) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("每行一条：英文,中文,备注\nPMSM,永磁同步电机\nSOC,荷电状态") },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().height(160.dp)
            )
        },
        confirmButton = {
            Button(
                enabled = text.isNotBlank(),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = colors.ctaBg, contentColor = colors.ctaText),
                onClick = { onImport(text) }
            ) { Text("导入") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", color = colors.textSecondary) }
        }
    )
}

@Composable
private fun AiExtractTermsDialog(
    courseName: String,
    isExtracting: Boolean,
    onExtract: (String, (Result<List<ExtractedTermCandidate>>) -> Unit) -> Unit,
    onSaveSelected: (List<ExtractedTermCandidate>) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = ArcFlowTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var slideText by remember { mutableStateOf("") }
    var isParsingFile by remember { mutableStateOf(false) }
    var importedFileSummary by remember { mutableStateOf<String?>(null) }
    var candidates by remember { mutableStateOf<List<ExtractedTermCandidate>>(emptyList()) }
    var checked by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        errorMsg = null
        isParsingFile = true
        scope.launch {
            runCatching {
                SlideDocumentExtractor.extractFromUri(context, uri)
            }.fold(
                onSuccess = { doc ->
                    slideText = doc.text
                    val suffix = if (doc.truncated) "（已截取前部分）" else ""
                    importedFileSummary = "已导入：${doc.fileName} · ${doc.unitCount} ${doc.unitLabel} · ${doc.text.length} 字$suffix"
                },
                onFailure = { err ->
                    errorMsg = err.message ?: "课件解析失败"
                }
            )
            isParsingFile = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceElevated,
        title = { Text("AI 课件提取", color = colors.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (candidates.isEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            enabled = !isParsingFile && !isExtracting,
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            onClick = {
                                filePicker.launch(
                                    arrayOf(
                                        "application/pdf",
                                        "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                        "text/*",
                                        "application/octet-stream"
                                    )
                                )
                            }
                        ) {
                            Icon(Icons.Outlined.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (isParsingFile) "解析中…" else "导入课件文件", style = MaterialTheme.typography.labelMedium)
                        }
                        Text(
                            "PDF / PPTX / DOCX / TXT / MD",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textMuted
                        )
                    }
                    importedFileSummary?.let { info ->
                        Text(info, style = MaterialTheme.typography.labelSmall, color = colors.accent)
                    }
                    OutlinedTextField(
                        value = slideText,
                        onValueChange = { slideText = it },
                        placeholder = { Text("粘贴英文课件文本，或点击上方导入课件文件（$courseName）…") },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().height(150.dp)
                    )
                    errorMsg?.let { Text(it, color = colors.danger, style = MaterialTheme.typography.labelSmall) }
                    if (isParsingFile) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = colors.text)
                            Text("正在解析课件…", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                        }
                    } else if (isExtracting) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = colors.text)
                            Text("提取中…", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("已提取 ${candidates.size} 条", style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
                        TextButton(
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            onClick = {
                                candidates = emptyList()
                                checked = emptySet()
                                errorMsg = null
                            }
                        ) {
                            Text("重新导入", style = MaterialTheme.typography.labelSmall, color = colors.accent)
                        }
                    }
                    LazyColumn(modifier = Modifier.height(220.dp)) {
                        items(candidates.size) { idx ->
                            val item = candidates[idx]
                            val isChecked = checked.contains(idx)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { checked = if (isChecked) checked - idx else checked + idx }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = { on -> checked = if (on) checked + idx else checked - idx }
                                )
                                Column {
                                    Text("${item.english} · ${item.chinese}", style = MaterialTheme.typography.bodySmall, color = colors.text)
                                    if (item.notes.isNotBlank()) {
                                        Text(item.notes, style = MaterialTheme.typography.labelSmall, color = colors.textMuted)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (candidates.isEmpty()) {
                Button(
                    enabled = slideText.isNotBlank() && !isExtracting && !isParsingFile,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.ctaBg, contentColor = colors.ctaText),
                    onClick = {
                        errorMsg = null
                        onExtract(slideText) { res ->
                            res.fold(
                                onSuccess = { list ->
                                    if (list.isEmpty()) {
                                        errorMsg = "未从课件中提取到新的专业术语，请检查文本或换一页试试"
                                    } else {
                                        candidates = list
                                        checked = list.indices.toSet()
                                    }
                                },
                                onFailure = { errorMsg = it.message ?: "提取失败" }
                            )
                        }
                    }
                ) { Text("提取") }
            } else {
                Button(
                    enabled = checked.isNotEmpty(),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.ctaBg, contentColor = colors.ctaText),
                    onClick = { onSaveSelected(candidates.filterIndexed { idx, _ -> checked.contains(idx) }) }
                ) { Text("添加选中 (${checked.size})") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("关闭", color = colors.textSecondary) }
        }
    )
}
