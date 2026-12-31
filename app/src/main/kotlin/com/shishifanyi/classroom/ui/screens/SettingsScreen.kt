package com.shishifanyi.classroom.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shishifanyi.classroom.data.prefs.LLM_PRESETS
import com.shishifanyi.classroom.data.prefs.TranslationMode
import com.shishifanyi.classroom.ui.MainViewModel

@Composable
fun SettingsScreen(viewModel: MainViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val dgTesting by viewModel.deepgramTesting.collectAsStateWithLifecycle()
    val dgTestResult by viewModel.deepgramTestResult.collectAsStateWithLifecycle()
    val llmTesting by viewModel.llmTesting.collectAsStateWithLifecycle()
    val llmTestResult by viewModel.llmTestResult.collectAsStateWithLifecycle()
    val backupTesting by viewModel.backupLlmTesting.collectAsStateWithLifecycle()
    val backupTestResult by viewModel.backupLlmTestResult.collectAsStateWithLifecycle()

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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(
                    "PREFERENCES",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 10.sp,
                        letterSpacing = 1.8.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text("设置与接口配置", style = MaterialTheme.typography.titleLarge)
            }
        }
        HorizontalDivider(thickness = 0.8.dp, color = MaterialTheme.colorScheme.outline)

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Card 01: ASR
            SettingsCard("01", "Deepgram 语音识别（ASR · 需联网）") {
                Text(
                    "负责将教室英文语音实时转写为英文字幕，独立于下方的文本翻译引擎。",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = dgKey,
                    onValueChange = {
                        dgKey = it
                        viewModel.updateDeepgram(apiKey = it)
                    },
                    label = { Text("Deepgram API Key") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    visualTransformation = if (dgKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { dgKeyVisible = !dgKeyVisible }) {
                            Icon(
                                if (dgKeyVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = "显示或隐藏 Key"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Text("识别模型", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = settings.deepgramModel == "nova-3",
                        onClick = { viewModel.updateDeepgram(model = "nova-3") },
                        label = { Text("nova-3 · 热词增强") }
                    )
                    FilterChip(
                        selected = settings.deepgramModel == "nova-2",
                        onClick = { viewModel.updateDeepgram(model = "nova-2") },
                        label = { Text("nova-2 · 兼容") }
                    )
                }
                Spacer(Modifier.height(8.dp))
                SliderLabel("VAD 断句静音阈值", "${settings.endpointingMs} ms")
                Slider(
                    value = settings.endpointingMs.toFloat(),
                    onValueChange = { viewModel.updateDeepgram(endpointingMs = it.toInt()) },
                    valueRange = 200f..1500f,
                    steps = 12
                )
                SliderLabel("UtteranceEnd 句末判定", "${settings.utteranceEndMs} ms")
                Slider(
                    value = settings.utteranceEndMs.toFloat(),
                    onValueChange = { viewModel.updateDeepgram(utteranceEndMs = it.toInt()) },
                    valueRange = 1000f..3000f,
                    steps = 7
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("教室远场自动增益（AGC）", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text("坐后排时增强老师人声并抑制削波", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = settings.agcEnabled, onCheckedChange = { viewModel.updateAudio(it) })
                }
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { viewModel.testDeepgramKey(dgKey) },
                    enabled = !dgTesting,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    if (dgTesting) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text("测试 Deepgram 连接")
                }
                dgTestResult?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.bodyMedium)
                }
            }

            // Card 02: Failover Translation
            SettingsCard("02", "文本翻译（主备 LLM 容灾 + 术语保护）") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TranslationMode.entries.forEach { mode ->
                        val selected = settings.translationMode == mode
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                            else MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(
                                1.dp,
                                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                                else MaterialTheme.colorScheme.outline
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.updateTranslation(mode = mode) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                RadioButton(
                                    selected = selected,
                                    onClick = { viewModel.updateTranslation(mode = mode) }
                                )
                                Column(modifier = Modifier.padding(top = 10.dp, end = 6.dp)) {
                                    Text(mode.label, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                                    Text(mode.description, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                Text("主力 LLM 预设（OpenAI 兼容接口）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                val matchesNamedPreset = LLM_PRESETS.any {
                    it.baseUrl.isNotEmpty() && llmBaseUrl.startsWith(it.baseUrl)
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LLM_PRESETS.forEach { preset ->
                        FilterChip(
                            selected = if (preset.baseUrl.isNotEmpty()) {
                                llmBaseUrl.startsWith(preset.baseUrl)
                            } else {
                                !matchesNamedPreset
                            },
                            onClick = {
                                if (preset.baseUrl.isNotEmpty()) {
                                    llmBaseUrl = preset.baseUrl
                                    llmModel = preset.model
                                    viewModel.updateTranslation(baseUrl = preset.baseUrl, model = preset.model)
                                } else if (matchesNamedPreset) {
                                    llmBaseUrl = "https://"
                                    viewModel.updateTranslation(baseUrl = "https://")
                                }
                            },
                            label = { Text(preset.name) }
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = llmBaseUrl,
                    onValueChange = {
                        llmBaseUrl = it
                        viewModel.updateTranslation(baseUrl = it)
                    },
                    label = { Text("主力 Base URL") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = llmModel,
                    onValueChange = {
                        llmModel = it
                        viewModel.updateTranslation(model = it)
                    },
                    label = { Text("主力模型名称") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = llmApiKey,
                    onValueChange = {
                        llmApiKey = it
                        viewModel.updateTranslation(apiKey = it)
                    },
                    label = { Text("主力 LLM API Key（可选）") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    visualTransformation = if (llmKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { llmKeyVisible = !llmKeyVisible }) {
                            Icon(
                                if (llmKeyVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = "显示或隐藏 Key"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { viewModel.testLlmTranslation(llmBaseUrl, llmApiKey, llmModel) },
                    enabled = !llmTesting && llmApiKey.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    if (llmTesting) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text("测试主力 EE/EV 专业句翻译")
                }
                llmTestResult?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.bodyMedium)
                }

                Spacer(Modifier.height(14.dp))
                HorizontalDivider(thickness = 0.8.dp, color = MaterialTheme.colorScheme.outline)
                Spacer(Modifier.height(10.dp))

                // Backup LLM Failover subsection
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("启用备用 LLM 容灾线路", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Text("主力超时（12s）或报错时自动无感切换", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = settings.backupLlmEnabled,
                        onCheckedChange = { viewModel.updateBackupTranslation(enabled = it) }
                    )
                }

                AnimatedVisibility(visible = settings.backupLlmEnabled) {
                    Column(modifier = Modifier.padding(top = 10.dp)) {
                        val bkMatchesNamedPreset = LLM_PRESETS.any {
                            it.baseUrl.isNotEmpty() && bkBaseUrl.startsWith(it.baseUrl)
                        }
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LLM_PRESETS.forEach { preset ->
                                FilterChip(
                                    selected = if (preset.baseUrl.isNotEmpty()) {
                                        bkBaseUrl.startsWith(preset.baseUrl)
                                    } else {
                                        !bkMatchesNamedPreset
                                    },
                                    onClick = {
                                        if (preset.baseUrl.isNotEmpty()) {
                                            bkBaseUrl = preset.baseUrl
                                            bkModel = preset.model
                                            viewModel.updateBackupTranslation(baseUrl = preset.baseUrl, model = preset.model)
                                        } else if (bkMatchesNamedPreset) {
                                            bkBaseUrl = "https://"
                                            viewModel.updateBackupTranslation(baseUrl = "https://")
                                        }
                                    },
                                    label = { Text(preset.name) }
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = bkBaseUrl,
                            onValueChange = {
                                bkBaseUrl = it
                                viewModel.updateBackupTranslation(baseUrl = it)
                            },
                            label = { Text("备用 Base URL") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = bkModel,
                            onValueChange = {
                                bkModel = it
                                viewModel.updateBackupTranslation(model = it)
                            },
                            label = { Text("备用模型名称（如 glm-4-flash）") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = bkApiKey,
                            onValueChange = {
                                bkApiKey = it
                                viewModel.updateBackupTranslation(apiKey = it)
                            },
                            label = { Text("备用 LLM API Key") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            visualTransformation = if (bkKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { bkKeyVisible = !bkKeyVisible }) {
                                    Icon(
                                        if (bkKeyVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = "显示或隐藏 Key"
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = { viewModel.testBackupLlmTranslation(bkBaseUrl, bkApiKey, bkModel) },
                            enabled = !backupTesting && bkApiKey.isNotBlank(),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(46.dp)
                        ) {
                            if (backupTesting) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                            }
                            Text("测试备用线路")
                        }
                        backupTestResult?.let {
                            Spacer(Modifier.height(8.dp))
                            Text(it, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }

            // Card 03: Display
            SettingsCard("03", "显示与课堂体验") {
                SliderLabel("译文字号", "${settings.fontSizeSp} sp")
                Slider(
                    value = settings.fontSizeSp.toFloat(),
                    onValueChange = { viewModel.updateDisplay(fontSizeSp = it.toInt()) },
                    valueRange = 14f..28f,
                    steps = 6
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("黑曜石暗室护眼模式", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = settings.cinemaDarkMode, onCheckedChange = { viewModel.updateDisplay(cinemaDarkMode = it) })
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("上课时保持屏幕常亮", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = settings.keepScreenOn, onCheckedChange = { viewModel.updateDisplay(keepScreenOn = it) })
                }
            }

            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun SliderLabel(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Surface(
            shape = RoundedCornerShape(5.dp),
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
        ) {
            Text(
                value,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold
                ),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun SettingsCard(
    stepIndex: String,
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                    border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))
                ) {
                    Text(
                        text = stepIndex,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp
                        ),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(title, style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}
