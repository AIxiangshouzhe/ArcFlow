package com.shishifanyi.classroom.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shishifanyi.classroom.data.backup.BackupManager
import com.shishifanyi.classroom.data.prefs.LLM_PRESETS
import com.shishifanyi.classroom.data.prefs.TranslationMode
import com.shishifanyi.classroom.ui.MainViewModel
import com.shishifanyi.classroom.ui.components.ArcSegmentedControl
import com.shishifanyi.classroom.ui.theme.ArcFlowTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class SettingsPane(val label: String, val icon: ImageVector) {
    ASR("语音识别", Icons.Outlined.Mic),
    LLM("翻译引擎", Icons.Outlined.AutoAwesome),
    GENERAL("通用", Icons.Outlined.Tune)
}

@Composable
fun SettingsScreen(
    viewModel: MainViewModel,
    initialPane: SettingsPane = SettingsPane.ASR,
    onClose: () -> Unit,
    onBackupRestored: () -> Unit
) {
    val colors = ArcFlowTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val live by viewModel.liveState.collectAsStateWithLifecycle()
    val dgTesting by viewModel.deepgramTesting.collectAsStateWithLifecycle()
    val dgTestResult by viewModel.deepgramTestResult.collectAsStateWithLifecycle()
    val llmTesting by viewModel.llmTesting.collectAsStateWithLifecycle()
    val llmTestResult by viewModel.llmTestResult.collectAsStateWithLifecycle()
    val backupTesting by viewModel.backupLlmTesting.collectAsStateWithLifecycle()
    val backupTestResult by viewModel.backupLlmTestResult.collectAsStateWithLifecycle()
    val backupBusy by viewModel.backupBusy.collectAsStateWithLifecycle()

    var activePane by remember(initialPane) { mutableStateOf(initialPane) }
    var advancedExpanded by remember { mutableStateOf(false) }

    var dgKey by remember { mutableStateOf(settings.deepgramApiKey) }
    var dgKeyVisible by remember { mutableStateOf(false) }

    var llmBaseUrl by remember { mutableStateOf(settings.llmBaseUrl) }
    var llmApiKey by remember { mutableStateOf(settings.llmApiKey) }
    var llmModel by remember { mutableStateOf(settings.llmModel) }
    var llmKeyVisible by remember { mutableStateOf(false) }

    var bkBaseUrl by remember { mutableStateOf(settings.backupLlmBaseUrl) }
    var bkApiKey by remember { mutableStateOf(settings.backupLlmApiKey) }
    var bkModel by remember { mutableStateOf(settings.backupLlmModel) }
    var bkKeyVisible by remember { mutableStateOf(false) }

    var pendingImportJson by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        val loaded = viewModel.loadCurrentSettings()
        dgKey = loaded.deepgramApiKey
        llmBaseUrl = loaded.llmBaseUrl
        llmApiKey = loaded.llmApiKey
        llmModel = loaded.llmModel
        bkBaseUrl = loaded.backupLlmBaseUrl
        bkApiKey = loaded.backupLlmApiKey
        bkModel = loaded.backupLlmModel
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            viewModel.buildBackupJson().fold(
                onSuccess = { (jsonStr, stats) ->
                    runCatching {
                        withContext(Dispatchers.IO) {
                            context.contentResolver.openOutputStream(uri, "wt")?.use { os ->
                                os.write(jsonStr.toByteArray(Charsets.UTF_8))
                            } ?: error("无法写入目标文件")
                        }
                    }.fold(
                        onSuccess = {
                            viewModel.emitToast("已导出备份（${stats.sessions} 堂课 · ${stats.terms} 条术语）")
                        },
                        onFailure = { err ->
                            viewModel.emitToast("导出失败：${err.message}")
                        }
                    )
                },
                onFailure = { err ->
                    viewModel.emitToast("导出失败：${err.message}")
                }
            )
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val raw = withContext(Dispatchers.IO) {
                    val maxBytes = 20L * 1024L * 1024L
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        var total = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            total += n
                            if (total > maxBytes) error("备份文件过大（超过 20 MB）")
                            out.write(buf, 0, n)
                        }
                        out.toString(Charsets.UTF_8.name())
                    } ?: error("无法读取备份文件")
                }
                BackupManager.parseAndValidate(raw)
                raw
            }.fold(
                onSuccess = { validatedRaw -> pendingImportJson = validatedRaw },
                onFailure = { err -> viewModel.emitToast("导入失败：${err.message}") }
            )
        }
    }

    Surface(
        color = colors.bg,
        modifier = Modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
        ) {
            // Settings Topbar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .padding(start = 18.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "设置",
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                    color = colors.text
                )
                IconButton(onClick = onClose, modifier = Modifier.size(38.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭设置", tint = colors.textSecondary, modifier = Modifier.size(20.dp))
                }
            }

            HorizontalDivider(thickness = 0.8.dp, color = colors.border)

            // 3-Tab Pill Bar (matches Web UI mobile Settings nav)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.sidebarBg)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SettingsPane.entries.forEach { pane ->
                    val active = pane == activePane
                    Surface(
                        shape = CircleShape,
                        color = if (active) colors.surfaceActive else Color.Transparent,
                        modifier = Modifier
                            .weight(1f)
                            .height(36.dp)
                            .clip(CircleShape)
                            .clickable { activePane = pane }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        ) {
                            Icon(
                                pane.icon,
                                contentDescription = null,
                                tint = if (active) colors.text else colors.textSecondary,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = pane.label,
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
            }

            HorizontalDivider(thickness = 0.8.dp, color = colors.border)

            // Active Settings Pane Content
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                when (activePane) {
                    SettingsPane.ASR -> {
                        SettingsFieldLabel("Deepgram API Key")
                        OutlinedTextField(
                            value = dgKey,
                            onValueChange = {
                                dgKey = it
                                viewModel.updateDeepgram(apiKey = it)
                            },
                            placeholder = { Text("粘贴 Key") },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                            shape = RoundedCornerShape(10.dp),
                            visualTransformation = if (dgKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { dgKeyVisible = !dgKeyVisible }) {
                                    Icon(
                                        if (dgKeyVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = "显示或隐藏",
                                        tint = colors.textSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )

                        SettingsRow("识别模型") {
                            ArcSegmentedControl(
                                options = listOf("nova-3" to "nova-3", "nova-2" to "nova-2"),
                                selected = settings.deepgramModel,
                                onSelect = { viewModel.updateDeepgram(model = it) }
                            )
                        }

                        SettingsRow("远场自动增益 (AGC)") {
                            Switch(
                                checked = settings.agcEnabled,
                                onCheckedChange = { viewModel.updateAudio(it) },
                                colors = SwitchDefaults.colors(checkedTrackColor = colors.live, checkedThumbColor = Color.White)
                            )
                        }

                        // Collapsible Advanced Endpointing Accordion
                        HorizontalDivider(thickness = 0.8.dp, color = colors.border)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { advancedExpanded = !advancedExpanded }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("断句参数", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = colors.text)
                            Icon(
                                if (advancedExpanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                contentDescription = null,
                                tint = colors.textMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        AnimatedVisibility(visible = advancedExpanded) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                SettingsSliderGroup(
                                    label = "静音断句",
                                    valueLabel = "${settings.endpointingMs} ms",
                                    value = settings.endpointingMs.toFloat(),
                                    range = 200f..1500f,
                                    steps = 12,
                                    onValueChange = { viewModel.updateDeepgram(endpointingMs = (it / 100f).toInt() * 100) }
                                )
                                SettingsSliderGroup(
                                    label = "句末判定",
                                    valueLabel = "${settings.utteranceEndMs} ms",
                                    value = settings.utteranceEndMs.toFloat(),
                                    range = 1000f..3000f,
                                    steps = 9,
                                    onValueChange = { viewModel.updateDeepgram(utteranceEndMs = (it / 200f).toInt() * 200) }
                                )
                            }
                        }

                        SettingsCapsuleAction(
                            label = if (dgTesting) "连接中…" else "测试连接",
                            loading = dgTesting,
                            enabled = !dgTesting,
                            onClick = { viewModel.testDeepgramKey(dgKey) }
                        )

                        dgTestResult?.let { res ->
                            TestResultText(res)
                        }
                    }

                    SettingsPane.LLM -> {
                        SettingsRow("翻译模式") {
                            ArcSegmentedControl(
                                options = TranslationMode.entries.map { it to it.shortLabel },
                                selected = settings.translationMode,
                                onSelect = { viewModel.updateTranslation(mode = it) },
                                compact = true
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SettingsFieldLabel("服务商")
                            LlmPresetGrid(
                                currentBaseUrl = llmBaseUrl,
                                onPick = { preset ->
                                    if (preset.baseUrl.isNotEmpty()) {
                                        llmBaseUrl = preset.baseUrl
                                        llmModel = preset.model
                                        viewModel.updateTranslation(baseUrl = preset.baseUrl, model = preset.model)
                                    } else {
                                        val matched = LLM_PRESETS.any { it.baseUrl.isNotEmpty() && llmBaseUrl.startsWith(it.baseUrl) }
                                        if (matched) {
                                            llmBaseUrl = "https://"
                                            viewModel.updateTranslation(baseUrl = "https://")
                                        }
                                    }
                                }
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            SettingsFieldLabel("Base URL")
                            OutlinedTextField(
                                value = llmBaseUrl,
                                onValueChange = {
                                    llmBaseUrl = it
                                    viewModel.updateTranslation(baseUrl = it)
                                },
                                placeholder = { Text("https://api.deepseek.com/v1") },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            SettingsFieldLabel("模型")
                            OutlinedTextField(
                                value = llmModel,
                                onValueChange = {
                                    llmModel = it
                                    viewModel.updateTranslation(model = it)
                                },
                                placeholder = { Text("deepseek-chat") },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            SettingsFieldLabel("API Key")
                            OutlinedTextField(
                                value = llmApiKey,
                                onValueChange = {
                                    llmApiKey = it
                                    viewModel.updateTranslation(apiKey = it)
                                },
                                placeholder = { Text("可选") },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                                shape = RoundedCornerShape(10.dp),
                                visualTransformation = if (llmKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    IconButton(onClick = { llmKeyVisible = !llmKeyVisible }) {
                                        Icon(
                                            if (llmKeyVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                            contentDescription = "显示或隐藏",
                                            tint = colors.textSecondary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        SettingsCapsuleAction(
                            label = if (llmTesting) "测试中…" else "测试翻译",
                            loading = llmTesting,
                            enabled = !llmTesting && llmApiKey.isNotBlank(),
                            onClick = { viewModel.testLlmTranslation(llmBaseUrl, llmApiKey, llmModel) }
                        )

                        llmTestResult?.let { TestResultText(it) }

                        HorizontalDivider(thickness = 0.8.dp, color = colors.border)

                        SettingsRow("备用线路") {
                            Switch(
                                checked = settings.backupLlmEnabled,
                                onCheckedChange = { viewModel.updateBackupTranslation(enabled = it) },
                                colors = SwitchDefaults.colors(checkedTrackColor = colors.live, checkedThumbColor = Color.White)
                            )
                        }

                        AnimatedVisibility(visible = settings.backupLlmEnabled) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = colors.surfaceSubtle,
                                border = BorderStroke(1.dp, colors.border),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    LlmPresetGrid(
                                        currentBaseUrl = bkBaseUrl,
                                        onPick = { preset ->
                                            if (preset.baseUrl.isNotEmpty()) {
                                                bkBaseUrl = preset.baseUrl
                                                bkModel = preset.model
                                                viewModel.updateBackupTranslation(baseUrl = preset.baseUrl, model = preset.model)
                                            } else {
                                                val matched = LLM_PRESETS.any { it.baseUrl.isNotEmpty() && bkBaseUrl.startsWith(it.baseUrl) }
                                                if (matched) {
                                                    bkBaseUrl = "https://"
                                                    viewModel.updateBackupTranslation(baseUrl = "https://")
                                                }
                                            }
                                        }
                                    )

                                    OutlinedTextField(
                                        value = bkBaseUrl,
                                        onValueChange = {
                                            bkBaseUrl = it
                                            viewModel.updateBackupTranslation(baseUrl = it)
                                        },
                                        label = { Text("备用 URL") },
                                        singleLine = true,
                                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    OutlinedTextField(
                                        value = bkModel,
                                        onValueChange = {
                                            bkModel = it
                                            viewModel.updateBackupTranslation(model = it)
                                        },
                                        label = { Text("备用模型") },
                                        singleLine = true,
                                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    OutlinedTextField(
                                        value = bkApiKey,
                                        onValueChange = {
                                            bkApiKey = it
                                            viewModel.updateBackupTranslation(apiKey = it)
                                        },
                                        label = { Text("备用 API Key") },
                                        singleLine = true,
                                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                                        shape = RoundedCornerShape(10.dp),
                                        visualTransformation = if (bkKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                        trailingIcon = {
                                            IconButton(onClick = { bkKeyVisible = !bkKeyVisible }) {
                                                Icon(
                                                    if (bkKeyVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                                    contentDescription = "显示或隐藏",
                                                    tint = colors.textSecondary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    SettingsCapsuleAction(
                                        label = if (backupTesting) "测试中…" else "测试备用",
                                        loading = backupTesting,
                                        enabled = !backupTesting && bkApiKey.isNotBlank(),
                                        onClick = { viewModel.testBackupLlmTranslation(bkBaseUrl, bkApiKey, bkModel) }
                                    )

                                    backupTestResult?.let { TestResultText(it) }
                                }
                            }
                        }
                    }

                    SettingsPane.GENERAL -> {
                        SettingsRow("外观") {
                            ArcSegmentedControl(
                                options = listOf(true to "深色", false to "浅色"),
                                selected = settings.cinemaDarkMode,
                                onSelect = { viewModel.updateDisplay(cinemaDarkMode = it) }
                            )
                        }

                        SettingsSliderGroup(
                            label = "译文字号",
                            valueLabel = "${settings.fontSizeSp} sp",
                            value = settings.fontSizeSp.toFloat(),
                            range = 14f..26f,
                            steps = 11,
                            onValueChange = { viewModel.updateDisplay(fontSizeSp = it.toInt()) }
                        )

                        SettingsRow("保持屏幕常亮") {
                            Switch(
                                checked = settings.keepScreenOn,
                                onCheckedChange = { viewModel.updateDisplay(keepScreenOn = it) },
                                colors = SwitchDefaults.colors(checkedTrackColor = colors.live, checkedThumbColor = Color.White)
                            )
                        }

                        HorizontalDivider(thickness = 0.8.dp, color = colors.border)

                        // Data Backup Export & Import (Cross-platform JSON compatible with Web UI)
                        SettingsRow("数据备份") {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SettingsCapsuleAction(
                                    label = "导出备份",
                                    loading = false,
                                    enabled = !backupBusy,
                                    onClick = { exportLauncher.launch(BackupManager.suggestedBackupFileName()) }
                                )
                                SettingsCapsuleAction(
                                    label = "导入备份",
                                    loading = false,
                                    enabled = !backupBusy,
                                    onClick = {
                                        if (live.isRunning) {
                                            viewModel.emitToast("请先结束当前录制再导入备份")
                                        } else {
                                            importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                                        }
                                    }
                                )
                            }
                        }

                        HorizontalDivider(thickness = 0.8.dp, color = colors.border)

                        // Quiet Footer
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("数据仅存本机", style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
                            Surface(
                                shape = CircleShape,
                                color = Color.Transparent,
                                border = BorderStroke(1.dp, colors.border),
                                modifier = Modifier
                                    .height(30.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        runCatching {
                                            context.startActivity(
                                                Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/AIxiangshouzhe/ArcFlow"))
                                            )
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text("GitHub", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                                    Icon(Icons.Rounded.NorthEast, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(13.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Confirm Backup Import Dialog
    pendingImportJson?.let { raw ->
        AlertDialog(
            onDismissRequest = { pendingImportJson = null },
            containerColor = colors.surfaceElevated,
            title = { Text("导入备份", color = colors.text) },
            text = {
                Text(
                    "导入备份将覆盖当前本地记录与术语库（API Key 保持不变），确定继续？",
                    color = colors.textSecondary
                )
            },
            confirmButton = {
                Button(
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.ctaBg, contentColor = colors.ctaText),
                    onClick = {
                        pendingImportJson = null
                        viewModel.importBackupJson(raw) { onBackupRestored() }
                    }
                ) { Text("确认导入") }
            },
            dismissButton = {
                TextButton(onClick = { pendingImportJson = null }) { Text("取消", color = colors.textSecondary) }
            }
        )
    }
}

@Composable
private fun SettingsFieldLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp),
        color = ArcFlowTheme.colors.textSecondary
    )
}

@Composable
private fun SettingsRow(
    label: String,
    trailing: @Composable () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = ArcFlowTheme.colors.text
        )
        trailing()
    }
}

@Composable
private fun SettingsSliderGroup(
    label: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit
) {
    val colors = ArcFlowTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = colors.text)
            Text(
                valueLabel,
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                color = colors.textMuted
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = colors.text,
                activeTrackColor = colors.text,
                inactiveTrackColor = colors.borderStrong
            )
        )
    }
}

@Composable
private fun SettingsCapsuleAction(
    label: String,
    loading: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val colors = ArcFlowTheme.colors
    Surface(
        shape = CircleShape,
        color = Color.Transparent,
        border = BorderStroke(1.dp, if (enabled) colors.borderStrong else colors.border),
        modifier = Modifier
            .height(36.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (loading) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 1.8.dp, color = colors.text)
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp),
                color = if (enabled) colors.text else colors.textMuted
            )
        }
    }
}

@Composable
private fun TestResultText(result: String) {
    val colors = ArcFlowTheme.colors
    val isOk = result.startsWith("验证通过") || result.startsWith("备用线路验证通过")
    Text(
        text = result,
        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 19.sp),
        color = if (isOk) colors.live else colors.danger
    )
}

/**
 * Balanced 2-column flat capsule grid for the 8 LLM providers (matches Web UI mobile .preset-wrap).
 */
@Composable
private fun LlmPresetGrid(
    currentBaseUrl: String,
    onPick: (com.shishifanyi.classroom.data.prefs.LlmPreset) -> Unit
) {
    val colors = ArcFlowTheme.colors
    val matchesNamed = LLM_PRESETS.any { it.baseUrl.isNotEmpty() && currentBaseUrl.startsWith(it.baseUrl) }
    val rows = remember { LLM_PRESETS.chunked(2) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                pair.forEach { preset ->
                    val isActive = (preset.baseUrl.isNotEmpty() && currentBaseUrl.startsWith(preset.baseUrl)) ||
                        (preset.baseUrl.isEmpty() && !matchesNamed)
                    Surface(
                        shape = CircleShape,
                        color = if (isActive) colors.surfaceActive else Color.Transparent,
                        border = BorderStroke(1.dp, if (isActive) colors.borderStrong else colors.border),
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .clip(CircleShape)
                            .clickable { onPick(preset) }
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp)) {
                            Text(
                                text = preset.shortName,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontSize = 12.5.sp,
                                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium
                                ),
                                color = if (isActive) colors.text else colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}
