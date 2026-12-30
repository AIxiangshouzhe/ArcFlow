package com.shishifanyi.classroom.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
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
    val mlKitDownloaded by viewModel.mlKitDownloaded.collectAsStateWithLifecycle()
    val mlKitDownloading by viewModel.mlKitDownloading.collectAsStateWithLifecycle()
    val mlKitStatus by viewModel.mlKitStatus.collectAsStateWithLifecycle()

    var dgKey by remember(settings.deepgramApiKey) { mutableStateOf(settings.deepgramApiKey) }
    var dgKeyVisible by remember { mutableStateOf(false) }

    var llmBaseUrl by remember(settings.llmBaseUrl) { mutableStateOf(settings.llmBaseUrl) }
    var llmApiKey by remember(settings.llmApiKey) { mutableStateOf(settings.llmApiKey) }
    var llmModel by remember(settings.llmModel) { mutableStateOf(settings.llmModel) }
    var llmKeyVisible by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.refreshMlKitStatus()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("设置与接口配置", style = MaterialTheme.typography.titleLarge)

        // Deepgram card
        SettingsCard("1. Deepgram 流式语音识别（主力 ASR）") {
            OutlinedTextField(
                value = dgKey,
                onValueChange = {
                    dgKey = it
                    viewModel.updateDeepgram(apiKey = it)
                },
                label = { Text("Deepgram API Key") },
                singleLine = true,
                visualTransformation = if (dgKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { dgKeyVisible = !dgKeyVisible }) {
                        Icon(
                            if (dgKeyVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = "显示或隐藏 Key"
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            Text("识别模型", style = MaterialTheme.typography.labelMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = settings.deepgramModel == "nova-3",
                    onClick = { viewModel.updateDeepgram(model = "nova-3") },
                    label = { Text("nova-3（推荐 · keyterm）") }
                )
                FilterChip(
                    selected = settings.deepgramModel == "nova-2",
                    onClick = { viewModel.updateDeepgram(model = "nova-2") },
                    label = { Text("nova-2") }
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "VAD 断句静音阈值：${settings.endpointingMs} ms",
                style = MaterialTheme.typography.labelMedium
            )
            Slider(
                value = settings.endpointingMs.toFloat(),
                onValueChange = { viewModel.updateDeepgram(endpointingMs = it.toInt()) },
                valueRange = 200f..1500f,
                steps = 12
            )
            Text(
                "UtteranceEnd 句末判定：${settings.utteranceEndMs} ms",
                style = MaterialTheme.typography.labelMedium
            )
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
                    Text("教室远场自动增益（AGC）", style = MaterialTheme.typography.bodyMedium)
                    Text("坐后排时增强老师人声并抑制削波", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = settings.agcEnabled, onCheckedChange = { viewModel.updateAudio(it) })
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { viewModel.testDeepgramKey(dgKey) },
                enabled = !dgTesting,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (dgTesting) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text("测试 Deepgram 连接")
            }
            dgTestResult?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, style = MaterialTheme.typography.bodyMedium)
            }
        }

        // Translation mode & LLM card
        SettingsCard("2. 翻译引擎与术语增强") {
            TranslationMode.entries.forEach { mode ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = settings.translationMode == mode,
                        onClick = { viewModel.updateTranslation(mode = mode) }
                    )
                    Column {
                        Text(mode.label, fontWeight = FontWeight.Medium)
                        Text(mode.description, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Text("LLM 快捷预设（OpenAI 兼容接口）", style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LLM_PRESETS.forEach { preset ->
                    FilterChip(
                        selected = preset.baseUrl.isNotEmpty() && llmBaseUrl.startsWith(preset.baseUrl),
                        onClick = {
                            if (preset.baseUrl.isNotEmpty()) {
                                llmBaseUrl = preset.baseUrl
                                llmModel = preset.model
                                viewModel.updateTranslation(baseUrl = preset.baseUrl, model = preset.model)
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
                label = { Text("Base URL") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = llmModel,
                onValueChange = {
                    llmModel = it
                    viewModel.updateTranslation(model = it)
                },
                label = { Text("模型名称（如 deepseek-chat / qwen-turbo）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = llmApiKey,
                onValueChange = {
                    llmApiKey = it
                    viewModel.updateTranslation(apiKey = it)
                },
                label = { Text("LLM API Key（可选，留空自动用离线 ML Kit）") },
                singleLine = true,
                visualTransformation = if (llmKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { llmKeyVisible = !llmKeyVisible }) {
                        Icon(
                            if (llmKeyVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = "显示或隐藏 Key"
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { viewModel.testLlmTranslation(llmBaseUrl, llmApiKey, llmModel) },
                enabled = !llmTesting && llmApiKey.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (llmTesting) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text("测试 EE/EV 专业句翻译")
            }
            llmTestResult?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, style = MaterialTheme.typography.bodyMedium)
            }
        }

        // Offline ML Kit card
        SettingsCard("3. 本机离线翻译兜底（Google ML Kit）") {
            Text(
                "状态：${mlKitStatus ?: "检测中…"}",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { viewModel.downloadMlKitModel() },
                enabled = !mlKitDownloading,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (mlKitDownloading) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text(if (mlKitDownloaded) "重新校验离线模型" else "下载英→中离线模型（约 30MB）")
            }
        }

        // Display card
        SettingsCard("4. 课堂显示偏好") {
            Text("译文字号：${settings.fontSizeSp} sp", style = MaterialTheme.typography.labelMedium)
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
                Text("暗室护眼深色模式", style = MaterialTheme.typography.bodyMedium)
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

        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}
