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

enum class TranslationMode(val shortLabel: String, val label: String, val description: String) {
    AUTO("智能容灾", "智能主备容灾（推荐）", "优先主力 LLM → 备用 LLM → 行内术语保护免费直译"),
    LLM_ONLY("仅 AI", "仅 AI 大模型", "只用主力/备用 LLM 翻译（最高专业术语精度）"),
    FREE_SHIELDED("免费直译", "免 Key 直译 + 行内术语保护", "无需 LLM Key，通过占位符保护将专业词自然嵌入译文")
}

data class LlmPreset(
    val id: String,
    val name: String,
    val shortName: String,
    val baseUrl: String,
    val model: String
)

val LLM_PRESETS = listOf(
    LlmPreset("deepseek", "DeepSeek", "DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat"),
    LlmPreset("qwen", "通义千问", "通义千问", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-turbo"),
    LlmPreset("zhipu", "智谱 GLM Flash", "智谱 GLM", "https://open.bigmodel.cn/api/paas/v4", "glm-4-flash"),
    LlmPreset("siliconflow", "硅基流动", "硅基流动", "https://api.siliconflow.cn/v1", "Qwen/Qwen2.5-7B-Instruct"),
    LlmPreset("gemini", "Gemini", "Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-2.0-flash"),
    LlmPreset("groq", "Groq", "Groq", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile"),
    LlmPreset("openai", "OpenAI", "OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"),
    LlmPreset("custom", "自定义", "自定义", "", "")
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
    val backupLlmEnabled: Boolean = false,
    val backupLlmBaseUrl: String = "https://open.bigmodel.cn/api/paas/v4",
    val backupLlmApiKey: String = "",
    val backupLlmModel: String = "glm-4-flash",
    val activeCourseId: Long = 1L,
    val agcEnabled: Boolean = true,
    val fontSizeSp: Int = 17,
    val cinemaDarkMode: Boolean = true,
    val keepScreenOn: Boolean = true
) {
    fun hasAnyLlmKey(): Boolean =
        llmApiKey.isNotBlank() || (backupLlmEnabled && backupLlmApiKey.isNotBlank())

    fun activeEngineSummary(): String {
        val asr = deepgramModel.ifBlank { "nova-3" }
        val trans = if (translationMode == TranslationMode.FREE_SHIELDED) {
            "免费直译"
        } else if (llmApiKey.isNotBlank()) {
            val preset = LLM_PRESETS.firstOrNull { it.baseUrl.isNotEmpty() && llmBaseUrl.startsWith(it.baseUrl) }
            preset?.shortName ?: llmModel.ifBlank { "AI" }
        } else if (backupLlmEnabled && backupLlmApiKey.isNotBlank()) {
            backupLlmModel.ifBlank { "备用 AI" }
        } else {
            "免费直译"
        }
        return "$asr · $trans"
    }
}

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
        val BACKUP_LLM_ENABLED = booleanPreferencesKey("backup_llm_enabled")
        val BACKUP_LLM_BASE_URL = stringPreferencesKey("backup_llm_base_url")
        val BACKUP_LLM_API_KEY = stringPreferencesKey("backup_llm_api_key")
        val BACKUP_LLM_MODEL = stringPreferencesKey("backup_llm_model")
        val ACTIVE_COURSE_ID = longPreferencesKey("active_course_id")
        val AGC_ENABLED = booleanPreferencesKey("agc_enabled")
        val FONT_SIZE_SP = intPreferencesKey("font_size_sp")
        val CINEMA_DARK_MODE = booleanPreferencesKey("cinema_dark_mode")
        val KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on")
    }

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        val modeRaw = prefs[Keys.TRANSLATION_MODE] ?: TranslationMode.AUTO.name
        val mode = when (modeRaw) {
            "MLKIT_OFFLINE", "FREE_FALLBACK" -> TranslationMode.FREE_SHIELDED
            else -> runCatching { TranslationMode.valueOf(modeRaw) }.getOrDefault(TranslationMode.AUTO)
        }
        AppSettings(
            deepgramApiKey = prefs[Keys.DEEPGRAM_API_KEY].orEmpty(),
            deepgramModel = prefs[Keys.DEEPGRAM_MODEL] ?: "nova-3",
            endpointingMs = (prefs[Keys.ENDPOINTING_MS] ?: 500).coerceIn(100, 3000),
            utteranceEndMs = (prefs[Keys.UTTERANCE_END_MS] ?: 1200).coerceIn(800, 5000),
            translationMode = mode,
            llmBaseUrl = prefs[Keys.LLM_BASE_URL] ?: "https://api.deepseek.com/v1",
            llmApiKey = prefs[Keys.LLM_API_KEY].orEmpty(),
            llmModel = prefs[Keys.LLM_MODEL] ?: "deepseek-chat",
            backupLlmEnabled = prefs[Keys.BACKUP_LLM_ENABLED] ?: false,
            backupLlmBaseUrl = prefs[Keys.BACKUP_LLM_BASE_URL] ?: "https://open.bigmodel.cn/api/paas/v4",
            backupLlmApiKey = prefs[Keys.BACKUP_LLM_API_KEY].orEmpty(),
            backupLlmModel = prefs[Keys.BACKUP_LLM_MODEL] ?: "glm-4-flash",
            activeCourseId = prefs[Keys.ACTIVE_COURSE_ID] ?: 1L,
            agcEnabled = prefs[Keys.AGC_ENABLED] ?: true,
            fontSizeSp = (prefs[Keys.FONT_SIZE_SP] ?: 17).coerceIn(14, 26),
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
            baseUrl?.let { prefs[Keys.LLM_BASE_URL] = it.trim() }
            apiKey?.let { prefs[Keys.LLM_API_KEY] = it.trim() }
            model?.let { prefs[Keys.LLM_MODEL] = it.trim() }
        }
    }

    suspend fun updateBackupTranslation(
        enabled: Boolean? = null,
        baseUrl: String? = null,
        apiKey: String? = null,
        model: String? = null
    ) {
        context.settingsDataStore.edit { prefs ->
            enabled?.let { prefs[Keys.BACKUP_LLM_ENABLED] = it }
            baseUrl?.let { prefs[Keys.BACKUP_LLM_BASE_URL] = it.trim() }
            apiKey?.let { prefs[Keys.BACKUP_LLM_API_KEY] = it.trim() }
            model?.let { prefs[Keys.BACKUP_LLM_MODEL] = it.trim() }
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
            fontSizeSp?.let { prefs[Keys.FONT_SIZE_SP] = it.coerceIn(14, 26) }
            cinemaDarkMode?.let { prefs[Keys.CINEMA_DARK_MODE] = it }
            keepScreenOn?.let { prefs[Keys.KEEP_SCREEN_ON] = it }
        }
    }

    /**
     * Applies non-secret preferences imported from a backup JSON.
     * Deliberately never modifies Deepgram / LLM / Backup LLM API keys.
     */
    suspend fun applyBackupPreferences(
        deepgramModel: String?,
        endpointingMs: Int?,
        utteranceEndMs: Int?,
        translationMode: String?,
        llmBaseUrl: String?,
        llmModel: String?,
        backupLlmEnabled: Boolean?,
        backupLlmBaseUrl: String?,
        backupLlmModel: String?,
        activeCourseId: Long?,
        agcEnabled: Boolean?,
        fontSizeSp: Int?,
        darkMode: Boolean?,
        keepScreenOn: Boolean?
    ) {
        context.settingsDataStore.edit { prefs ->
            deepgramModel?.takeIf { it == "nova-3" || it == "nova-2" }?.let { prefs[Keys.DEEPGRAM_MODEL] = it }
            endpointingMs?.let { prefs[Keys.ENDPOINTING_MS] = it.coerceIn(200, 1500) }
            utteranceEndMs?.let { prefs[Keys.UTTERANCE_END_MS] = it.coerceIn(1000, 3000) }
            translationMode?.let { raw ->
                val resolved = when (raw) {
                    "FREE_FALLBACK", "MLKIT_OFFLINE" -> TranslationMode.FREE_SHIELDED
                    else -> runCatching { TranslationMode.valueOf(raw) }.getOrNull()
                }
                resolved?.let { prefs[Keys.TRANSLATION_MODE] = it.name }
            }
            llmBaseUrl?.takeIf { it.isNotBlank() }?.let { prefs[Keys.LLM_BASE_URL] = it.trim() }
            llmModel?.takeIf { it.isNotBlank() }?.let { prefs[Keys.LLM_MODEL] = it.trim() }
            backupLlmEnabled?.let { prefs[Keys.BACKUP_LLM_ENABLED] = it }
            backupLlmBaseUrl?.takeIf { it.isNotBlank() }?.let { prefs[Keys.BACKUP_LLM_BASE_URL] = it.trim() }
            backupLlmModel?.takeIf { it.isNotBlank() }?.let { prefs[Keys.BACKUP_LLM_MODEL] = it.trim() }
            activeCourseId?.let { prefs[Keys.ACTIVE_COURSE_ID] = it }
            agcEnabled?.let { prefs[Keys.AGC_ENABLED] = it }
            fontSizeSp?.let { prefs[Keys.FONT_SIZE_SP] = it.coerceIn(14, 26) }
            darkMode?.let { prefs[Keys.CINEMA_DARK_MODE] = it }
            keepScreenOn?.let { prefs[Keys.KEEP_SCREEN_ON] = it }
        }
    }
}
