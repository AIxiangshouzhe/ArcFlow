package com.shishifanyi.classroom.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shishifanyi.classroom.data.db.CourseEntity
import com.shishifanyi.classroom.data.db.TermEntity
import com.shishifanyi.classroom.translation.ExtractedTermCandidate
import com.shishifanyi.classroom.ui.MainViewModel
import com.shishifanyi.classroom.ui.theme.CinemaError
import com.shishifanyi.classroom.ui.theme.CinemaSecondary

@Composable
fun GlossaryScreen(viewModel: MainViewModel) {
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

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    editingTerm = TermEntity(
                        courseId = activeCourseId,
                        englishTerm = "",
                        chineseTranslation = ""
                    )
                },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "添加术语")
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Surface(color = MaterialTheme.colorScheme.surface) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text(
                        "TERMINOLOGY",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = 10.sp,
                            letterSpacing = 1.8.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text("专业术语库（EE & EV）", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        courses.forEach { course ->
                            FilterChip(
                                selected = course.id == activeCourseId,
                                onClick = { viewModel.selectGlossaryCourse(course.id) },
                                label = { Text(course.name) }
                            )
                        }
                        OutlinedButton(
                            onClick = { showAddCourseDialog = true },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("新建课程")
                        }
                        if (courses.size > 1 && selectedCourse != null) {
                            OutlinedButton(
                                onClick = { deletingCourse = selectedCourse },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, CinemaError.copy(alpha = 0.45f))
                            ) {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = "删除当前课程",
                                    tint = CinemaError,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("删除课程", color = CinemaError)
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // Token budget indicator card
                    val ratio = if (budget.tokenLimit > 0) {
                        budget.estimatedTokens.toFloat() / budget.tokenLimit.toFloat()
                    } else 0f
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = if (budget.isNova3) "Nova-3 热词预算：${budget.selectedCount}/${budget.totalEnabledCount} 词"
                                    else "Nova-2 关键词预算：${budget.selectedCount}/${budget.totalEnabledCount} 词",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "${budget.estimatedTokens} / ${budget.tokenLimit} ${if (budget.isNova3) "tokens" else "词"}",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = if (ratio > 0.9f) CinemaSecondary else MaterialTheme.colorScheme.primary
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { ratio.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                                trackColor = MaterialTheme.colorScheme.outline
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { showCsvDialog = true },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("批量导入")
                        }
                        Button(
                            onClick = { showAiExtractDialog = true },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("课件 AI 提取")
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("搜索英文术语、中文译名或备注…") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            HorizontalDivider(thickness = 0.8.dp, color = MaterialTheme.colorScheme.outline)

            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filteredTerms, key = { it.id }) { term ->
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { editingTerm = term }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(term.englishTerm, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                    Spacer(Modifier.width(8.dp))
                                    Text(term.chineseTranslation, color = MaterialTheme.colorScheme.primary, fontSize = 14.sp)
                                }
                                if (term.notes.isNotBlank()) {
                                    Spacer(Modifier.height(3.dp))
                                    Text(
                                        term.notes,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (term.boostInAsr) {
                                        BadgeTag("ASR 热词", MaterialTheme.colorScheme.primary)
                                    }
                                    if (term.keepEnglish) {
                                        BadgeTag("保留英文", CinemaSecondary)
                                    }
                                }
                            }
                            IconButton(onClick = { editingTerm = term }, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Rounded.Edit, contentDescription = "编辑", modifier = Modifier.size(17.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { viewModel.deleteTerm(term) }, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "删除", modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }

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
            onCreate = { name, domain, desc ->
                viewModel.addCourse(name, domain, desc)
                showAddCourseDialog = false
            }
        )
    }

    deletingCourse?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingCourse = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("删除课程") },
            text = {
                Text("确定删除课程「${target.name}」吗？该课程下的 ${terms.size} 条专业术语也将一并删除（已保存的历史课堂记录不受影响）。")
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteCourse(target)
                    deletingCourse = null
                }) { Text("删除", color = CinemaError) }
            },
            dismissButton = {
                TextButton(onClick = { deletingCourse = null }) { Text("取消") }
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
private fun BadgeTag(text: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(5.dp),
        color = color.copy(alpha = 0.12f),
        border = BorderStroke(0.8.dp, color.copy(alpha = 0.28f))
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.5.sp),
            color = color,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun TermEditDialog(
    initial: TermEntity,
    onDismiss: () -> Unit,
    onSave: (TermEntity) -> Unit
) {
    var en by remember { mutableStateOf(initial.englishTerm) }
    var zh by remember { mutableStateOf(initial.chineseTranslation) }
    var notes by remember { mutableStateOf(initial.notes) }
    var keepEn by remember { mutableStateOf(initial.keepEnglish) }
    var boostAsr by remember { mutableStateOf(initial.boostInAsr) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(if (initial.id == 0L) "添加专业术语" else "编辑专业术语") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = en, onValueChange = { en = it }, label = { Text("英文术语 *") }, singleLine = true)
                OutlinedTextField(value = zh, onValueChange = { zh = it }, label = { Text("标准中文译名 *") }, singleLine = true)
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("备注/解释（可选）") })
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("译文保留英文括号", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = keepEn, onCheckedChange = { keepEn = it })
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("加入 Deepgram 热词", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = boostAsr, onCheckedChange = { boostAsr = it })
                }
            }
        },
        confirmButton = {
            Button(
                enabled = en.isNotBlank() && zh.isNotBlank(),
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
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun AddCourseDialog(
    onDismiss: () -> Unit,
    onCreate: (String, String, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var domain by remember { mutableStateOf("Electrical Engineering & EV") }
    var desc by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("新建课程术语库") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("课程名称（如：电力系统分析）") }, singleLine = true)
                OutlinedTextField(value = domain, onValueChange = { domain = it }, label = { Text("学科领域") }, singleLine = true)
                OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("课程简介（可选）") })
            }
        },
        confirmButton = {
            Button(enabled = name.isNotBlank(), onClick = { onCreate(name, domain, desc) }) { Text("创建") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun CsvImportDialog(
    onDismiss: () -> Unit,
    onImport: (String) -> Unit
) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("批量导入术语") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "每行一条，支持英文逗号、Tab 或等号分隔：\n示例：SVPWM,空间矢量脉宽调制,逆变器调制",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth().height(180.dp),
                    placeholder = { Text("PMSM,永磁同步电机\nSOC,荷电状态") }
                )
            }
        },
        confirmButton = {
            Button(enabled = text.isNotBlank(), onClick = { onImport(text) }) { Text("导入") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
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
    var slideText by remember { mutableStateOf("") }
    var candidates by remember { mutableStateOf<List<ExtractedTermCandidate>>(emptyList()) }
    var checked by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("从课件 AI 提取术语") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (candidates.isEmpty()) {
                    Text(
                        "粘贴本节课 PPT / 讲义 / 大纲英文内容，AI 会自动提取适合「$courseName」的高价值术语。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = slideText,
                        onValueChange = { slideText = it },
                        modifier = Modifier.fillMaxWidth().height(160.dp),
                        placeholder = { Text("粘贴英文课件文字…") }
                    )
                    errorMsg?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium) }
                    if (isExtracting) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("正在提取术语…")
                        }
                    }
                } else {
                    Text("已提取 ${candidates.size} 条，勾选要加入术语库的条目：", style = MaterialTheme.typography.labelMedium)
                    LazyColumn(modifier = Modifier.height(220.dp)) {
                        items(candidates.size) { idx ->
                            val item = candidates[idx]
                            val isChecked = checked.contains(idx)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        checked = if (isChecked) checked - idx else checked + idx
                                    }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = { on ->
                                        checked = if (on) checked + idx else checked - idx
                                    }
                                )
                                Column {
                                    Text("${item.english} → ${item.chinese}", style = MaterialTheme.typography.bodyMedium)
                                    if (item.notes.isNotBlank()) {
                                        Text(item.notes, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                    enabled = slideText.isNotBlank() && !isExtracting,
                    onClick = {
                        errorMsg = null
                        onExtract(slideText) { res ->
                            res.fold(
                                onSuccess = { list ->
                                    candidates = list
                                    checked = list.indices.toSet()
                                },
                                onFailure = { errorMsg = it.message ?: "提取失败" }
                            )
                        }
                    }
                ) { Text("开始提取") }
            } else {
                Button(
                    enabled = checked.isNotEmpty(),
                    onClick = {
                        onSaveSelected(candidates.filterIndexed { idx, _ -> checked.contains(idx) })
                    }
                ) { Text("添加选中 (${checked.size})") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}
