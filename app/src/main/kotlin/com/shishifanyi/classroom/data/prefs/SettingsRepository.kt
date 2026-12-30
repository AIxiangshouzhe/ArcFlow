package com.shishifanyi.classroom.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "volt_caption_settings")

enum class TranslationMode(val label: String, val description: String) {
    AUTO("智能混合（推荐）", "优先使用 AI 大模型 + 术语表，无 Key 或断网时自动降级到本机 ML Kit 离线翻译"),
    LLM_ONLY("仅 AI 大模型", "只用 OpenAI 兼容接口翻译（适合精准学术术语）"),
    MLKIT_OFFLINE("仅本机离线", "使用 Google ML Kit 端侧模型 + 术语后注释，零额外费用")
}

data class LlmPreset(
    val id: String,
    val name: String,
    val baseUrl: String,
    val model: String
)

val LLM_PRESETS = listOf(
    LlmPreset("deepseek", "DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat"),
    LlmPreset("qwen", "通义千问", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-turbo"),
    LlmPreset("gemini", "Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-2.0-flash"),
    LlmPreset("openai", "OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"),
    LlmPreset("custom", "自定义", "", "")
)

data class AppSettings(
    val deepgramApiKey: String = "",
    val deepgramModel: String = "nova-3",
    val endpointingMs: Int = 500,
    val utteranceEndMs: Int = 1200,
    val translationMode: TranslationMode = TranslationMode.AUTO,
    val llmBaseUrl: String = "https://api.deepseek.com/v1",
    val llmApiKey: String = "",
    val llmModel: String = "deepseek-chat",
    val activeCourseId: Long = 1L,
    val agcEnabled: Boolean = true,
    val fontSizeSp: Int = 18,
    val cinemaDarkMode: Boolean = true,
    val keepScreenOn: Boolean = true
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val DEEPGRAM_API_KEY = stringPreferencesKey("deepgram_api_key")
        val DEEPGRAM_MODEL = stringPreferencesKey("deepgram_model")
        val ENDPOINTING_MS = intPreferencesKey("endpointing_ms")
        val UTTERANCE_END_MS = intPreferencesKey("utterance_end_ms")
        val TRANSLATION_MODE = stringPreferencesKey("translation_mode")
        val LLM_BASE_URL = stringPreferencesKey("llm_base_url")
        val LLM_API_KEY = stringPreferencesKey("llm_api_key")
        val LLM_MODEL = stringPreferencesKey("llm_model")
        val ACTIVE_COURSE_ID = longPreferencesKey("active_course_id")
        val AGC_ENABLED = booleanPreferencesKey("agc_enabled")
        val FONT_SIZE_SP = intPreferencesKey("font_size_sp")
        val CINEMA_DARK_MODE = booleanPreferencesKey("cinema_dark_mode")
        val KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on")
    }

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        val modeRaw = prefs[Keys.TRANSLATION_MODE] ?: TranslationMode.AUTO.name
        val mode = runCatching { TranslationMode.valueOf(modeRaw) }.getOrDefault(TranslationMode.AUTO)
        AppSettings(
            deepgramApiKey = prefs[Keys.DEEPGRAM_API_KEY].orEmpty(),
            deepgramModel = prefs[Keys.DEEPGRAM_MODEL] ?: "nova-3",
            endpointingMs = (prefs[Keys.ENDPOINTING_MS] ?: 500).coerceIn(100, 3000),
            utteranceEndMs = (prefs[Keys.UTTERANCE_END_MS] ?: 1200).coerceIn(800, 5000),
            translationMode = mode,
            llmBaseUrl = prefs[Keys.LLM_BASE_URL] ?: "https://api.deepseek.com/v1",
            llmApiKey = prefs[Keys.LLM_API_KEY].orEmpty(),
            llmModel = prefs[Keys.LLM_MODEL] ?: "deepseek-chat",
            activeCourseId = prefs[Keys.ACTIVE_COURSE_ID] ?: 1L,
            agcEnabled = prefs[Keys.AGC_ENABLED] ?: true,
            fontSizeSp = (prefs[Keys.FONT_SIZE_SP] ?: 18).coerceIn(14, 28),
            cinemaDarkMode = prefs[Keys.CINEMA_DARK_MODE] ?: true,
            keepScreenOn = prefs[Keys.KEEP_SCREEN_ON] ?: true
        )
    }

    suspend fun updateDeepgram(
        apiKey: String? = null,
        model: String? = null,
        endpointingMs: Int? = null,
        utteranceEndMs: Int? = null
    ) {
        context.settingsDataStore.edit { prefs ->
            apiKey?.let { prefs[Keys.DEEPGRAM_API_KEY] = it.trim() }
            model?.let { prefs[Keys.DEEPGRAM_MODEL] = it }
            endpointingMs?.let { prefs[Keys.ENDPOINTING_MS] = it.coerceIn(100, 3000) }
            utteranceEndMs?.let { prefs[Keys.UTTERANCE_END_MS] = it.coerceIn(800, 5000) }
        }
    }

    suspend fun updateTranslation(
        mode: TranslationMode? = null,
        baseUrl: String? = null,
        apiKey: String? = null,
        model: String? = null
    ) {
        context.settingsDataStore.edit { prefs ->
            mode?.let { prefs[Keys.TRANSLATION_MODE] = it.name }
            baseUrl?.let { prefs[Keys.LLM_BASE_URL] = it.trim().trimEnd('/') }
            apiKey?.let { prefs[Keys.LLM_API_KEY] = it.trim() }
            model?.let { prefs[Keys.LLM_MODEL] = it.trim() }
        }
    }

    suspend fun updateActiveCourseId(courseId: Long) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.ACTIVE_COURSE_ID] = courseId
        }
    }

    suspend fun updateAudio(agcEnabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.AGC_ENABLED] = agcEnabled
        }
    }

    suspend fun updateDisplay(
        fontSizeSp: Int? = null,
        cinemaDarkMode: Boolean? = null,
        keepScreenOn: Boolean? = null
    ) {
        context.settingsDataStore.edit { prefs ->
            fontSizeSp?.let { prefs[Keys.FONT_SIZE_SP] = it.coerceIn(14, 28) }
            cinemaDarkMode?.let { prefs[Keys.CINEMA_DARK_MODE] = it }
            keepScreenOn?.let { prefs[Keys.KEEP_SCREEN_ON] = it }
        }
    }
}
