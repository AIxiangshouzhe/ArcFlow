package com.shishifanyi.classroom.translation

import com.shishifanyi.classroom.data.db.TermEntity
import com.shishifanyi.classroom.data.db.TranscriptSegmentEntity
import com.shishifanyi.classroom.data.prefs.AppSettings
import com.shishifanyi.classroom.data.prefs.TranslationMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

data class BilingualTurn(
    val english: String,
    val chinese: String
)

data class TranslationOutcome(
    val chineseText: String,
    val engineLabel: String,
    val isFallbackOrError: Boolean = false
)

@Serializable
data class ExtractedTermCandidate(
    val english: String = "",
    val chinese: String = "",
    val keepEnglish: Boolean = true,
    val notes: String = ""
)

class OpenAiCompatibleTranslator {
    // Fast client for real-time single-sentence classroom translation
    private val liveClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()

    // Longer client for batch extraction and lecture summary generation
    private val batchClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }
    private val mediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun translate(
        englishText: String,
        courseName: String,
        matchedTerms: List<TermEntity>,
        recentContext: List<BilingualTurn>,
        baseUrl: String,
        apiKey: String,
        model: String
    ): Result<String> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) return@withContext Result.failure(IllegalStateException("未配置 LLM API Key"))
        if (baseUrl.isBlank()) return@withContext Result.failure(IllegalStateException("未配置 LLM Base URL"))

        val glossaryBlock = if (matchedTerms.isEmpty()) {
            "（本句未命中自定义术语，请按电气工程与电动汽车行业标准学术译法翻译）"
        } else {
            matchedTerms.joinToString("\n") { term ->
                val formatHint = if (term.keepEnglish) {
                    "${term.chineseTranslation}（${term.englishTerm}）"
                } else {
                    term.chineseTranslation
                }
                val notePart = if (term.notes.isNotBlank()) " —— 备注：${term.notes}" else ""
                "- ${term.englishTerm} -> $formatHint$notePart"
            }
        }

        val contextBlock = if (recentContext.isEmpty()) {
            "（开场第一句）"
        } else {
            val tail = recentContext.takeLast(4)
            tail.mapIndexed { idx, turn ->
                "[前${tail.size - idx}句] EN: ${turn.english}\nZH: ${turn.chinese}"
            }.joinToString("\n")
        }

        val systemPrompt = """
            你是精通电气工程（Electrical Engineering）与电动汽车（Electric Vehicles）的大学课堂同声传译专家。
            当前课程：$courseName
            任务：将英文课堂实时转写句子准确、自然、流畅地翻译为简体中文。
            要求：
            1. 严格遵守以下术语对照表，若标注了保留英文，请译为“中文（English）”。
            2. 结合前文语境修正可能的轻微语音识别误差，保持专业表述准确。
            3. 只输出最终中文译文，不要添加解释、前缀、引号或多余内容。

            【本句命中术语表】
            $glossaryBlock
        """.trimIndent()

        val userPrompt = """
            【最近上下文（仅供参考，不要重复翻译）】
            $contextBlock

            【请翻译以下当前课堂英文原句】
            $englishText
        """.trimIndent()

        callChatCompletion(
            client = liveClient,
            baseUrl = baseUrl,
            apiKey = apiKey,
            model = model,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            temperature = 0.2
        )
    }

    suspend fun testTranslation(
        baseUrl: String,
        apiKey: String,
        model: String,
        glossary: List<TermEntity>
    ): Result<String> {
        val sample = "The SiC MOSFET inverter reduces switching loss in 800V PMSM drivetrains."
        val matched = GlossaryMatcher.match(sample, glossary).matchedTerms
        return translate(
            englishText = sample,
            courseName = "电力电子与电机驱动",
            matchedTerms = matched,
            recentContext = emptyList(),
            baseUrl = baseUrl,
            apiKey = apiKey,
            model = model
        ).map { zh -> "测试原句：$sample\n译文：$zh" }
    }

    suspend fun extractTermsFromSlideText(
        slideText: String,
        courseName: String,
        baseUrl: String,
        apiKey: String,
        model: String
    ): Result<List<ExtractedTermCandidate>> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) return@withContext Result.failure(IllegalStateException("请先在设置中填写主力或备用 LLM API Key"))
        val systemPrompt = """
            你是大学专业英文课堂助教。请从用户提供的课件/PPT/大纲文本中，提取最值得在课堂实时语音识别和翻译中重点保护的专业术语（最多 25 条）。
            请严格返回 JSON 数组，不要包含 Markdown 代码块或任何解释。格式如下：
            [{"english":"term","chinese":"中文规范译名","keepEnglish":true,"notes":"简短解释"}]
        """.trimIndent()

        val userPrompt = "课程：$courseName\n\n课件文本：\n${slideText.take(12_000)}"

        callChatCompletion(
            client = batchClient,
            baseUrl = baseUrl,
            apiKey = apiKey,
            model = model,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            temperature = 0.1
        ).mapCatching { raw ->
            val cleaned = raw
                .replace(Regex("```json\\s*", RegexOption.IGNORE_CASE), "")
                .replace("```", "")
                .trim()
            val startIdx = cleaned.indexOf('[')
            val endIdx = cleaned.lastIndexOf(']')
            val jsonSlice = if (startIdx >= 0 && endIdx > startIdx) {
                cleaned.substring(startIdx, endIdx + 1)
            } else {
                cleaned
            }
            json.decodeFromString<List<ExtractedTermCandidate>>(jsonSlice)
                .filter { it.english.isNotBlank() && it.chinese.isNotBlank() }
        }
    }

    suspend fun generateLectureSummary(
        courseName: String,
        sessionTitle: String,
        segments: List<TranscriptSegmentEntity>,
        baseUrl: String,
        apiKey: String,
        model: String
    ): Result<String> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) return@withContext Result.failure(IllegalStateException("请先在设置中填写主力或备用 LLM API Key"))
        if (segments.isEmpty()) return@withContext Result.failure(IllegalStateException("本节课暂无转写内容"))

        val transcriptSample = segments.joinToString("\n") { seg ->
            val star = if (seg.isStarred) " [★重点]" else ""
            val note = if (seg.userNote.isNotBlank()) " (笔记: ${seg.userNote})" else ""
            "- EN: ${seg.englishText}\n  ZH: ${seg.chineseText}$star$note"
        }.take(18_000)

        val systemPrompt = """
            你是电气工程与电动汽车专业的学习助手。请根据课堂双语记录生成一份结构清晰、适合考前复习的 Markdown 课后总结，包含：
            1. **本节核心脉络**（3-5 条要点）
            2. **关键公式/原理与工程结论**（如有提及）
            3. **重点标记与批注回顾**（结合 ★ 重点句）
            4. **本节专业词汇表**（Markdown 表格：英文 | 中文 | 简要说明）
            5. 所有数学公式、变量符号与变换矩阵请使用标准 LaTeX 语法：行内公式用 `${'$'}...${'$'}`，独立公式块用 `${'$'}${'$'}...${'$'}${'$'}`（独占一行）。
            使用简体中文，保持专业严谨、排版整洁。
        """.trimIndent()

        val userPrompt = "课程：$courseName\n标题：$sessionTitle\n\n课堂记录：\n$transcriptSample"

        callChatCompletion(
            client = batchClient,
            baseUrl = baseUrl,
            apiKey = apiKey,
            model = model,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            temperature = 0.3
        )
    }

    suspend fun generateLectureTitle(
        courseName: String,
        segments: List<TranscriptSegmentEntity>,
        baseUrl: String,
        apiKey: String,
        model: String
    ): Result<String> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) return@withContext Result.failure(IllegalStateException("请先在设置中填写主力或备用 LLM API Key"))
        if (segments.isEmpty()) return@withContext Result.failure(IllegalStateException("暂无转写内容"))

        val sample = segments.take(28).joinToString("\n") { seg ->
            val zh = seg.chineseText.takeIf { it.isNotBlank() && it != "翻译中…" }
            if (zh != null) "${seg.englishText} / $zh" else seg.englishText
        }.take(4200)

        val systemPrompt = """
            你是大学课堂记录助手。请根据课堂双语内容提炼一个简短、精准的中文主题标题。
            要求：
            1. 长度控制在 6～14 个字左右，核心英文专业缩写（如 SiC、PMSM、FOC、BMS、SVPWM）可直接保留。
            2. 只输出标题本身，不要引号、书名号、序号、日期、时间或句尾标点。
        """.trimIndent()

        callChatCompletion(
            client = liveClient,
            baseUrl = baseUrl,
            apiKey = apiKey,
            model = model,
            systemPrompt = systemPrompt,
            userPrompt = "课程：$courseName\n\n课堂片段：\n$sample",
            temperature = 0.2
        ).mapCatching { raw ->
            val cleaned = cleanAiTitle(raw)
            if (cleaned.isBlank()) error("AI 未返回有效标题")
            cleaned
        }
    }

    companion object {
        private val TITLE_PREFIX_REGEX = Regex("^(标题|主题)\\s*[:：]\\s*", RegexOption.IGNORE_CASE)
        private val TITLE_LEADING_TRIM = Regex("^[\"'“”‘’「」『』《》【】\\s]+")
        private val TITLE_TRAILING_TRIM = Regex("[\"'“”‘’「」『』《》【】。.!！?？\\s]+$")

        fun cleanAiTitle(raw: String): String {
            val firstLine = raw.lineSequence().firstOrNull().orEmpty()
            return firstLine
                .replace(TITLE_PREFIX_REGEX, "")
                .replace(TITLE_LEADING_TRIM, "")
                .replace(TITLE_TRAILING_TRIM, "")
                .trim()
                .take(32)
        }
    }

    private fun callChatCompletion(
        client: OkHttpClient,
        baseUrl: String,
        apiKey: String,
        model: String,
        systemPrompt: String,
        userPrompt: String,
        temperature: Double
    ): Result<String> = runCatching {
        val endpoint = "${baseUrl.trim().trimEnd('/')}/chat/completions"
        val payload = buildJsonObject {
            put("model", model.trim().ifEmpty { "deepseek-chat" })
            put("temperature", temperature)
            put("stream", false)
            putJsonArray("messages") {
                addJsonObject {
                    put("role", "system")
                    put("content", systemPrompt)
                }
                addJsonObject {
                    put("role", "user")
                    put("content", userPrompt)
                }
            }
        }
        val req = Request.Builder()
            .url(endpoint)
            .header("Authorization", "Bearer ${apiKey.trim()}")
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(mediaType))
            .build()

        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                error("LLM 请求失败 (HTTP ${resp.code}): ${body.take(180)}")
            }
            val root = json.parseToJsonElement(body).jsonObject
            val choices: JsonArray = root["choices"]?.jsonArray ?: error("LLM 响应缺少 choices")
            val firstChoice: JsonObject = choices.firstOrNull()?.jsonObject ?: error("LLM 返回空结果")
            val content = firstChoice["message"]?.jsonObject?.get("content")?.jsonPrimitive?.content
                ?: error("LLM 响应缺少 message.content")
            content.trim()
        }
    }
}

/**
 * Zero-key fallback translator using MyMemory wrapped with inline placeholder term shielding
 * so critical EE/EV terminology flows naturally inside the translated Chinese sentence.
 */
class FreeInlineTranslator {
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    suspend fun translate(englishText: String, glossary: List<TermEntity>): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val shielded = GlossaryMatcher.shieldTerms(englishText, glossary)
                val safeQuery = safeTruncatePreservingTokens(shielded.maskedText, 480)
                val url = "https://api.mymemory.translated.net/get".toHttpUrl().newBuilder()
                    .addQueryParameter("q", safeQuery)
                    .addQueryParameter("langpair", "en|zh-CN")
                    .build()

                val req = Request.Builder().url(url).get().build()
                client.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        error("免费翻译接口异常 (HTTP ${resp.code})")
                    }
                    val translated = extractValidMyMemoryTranslation(body)
                    GlossaryMatcher.restoreTerms(translated, shielded)
                }
            }
        }

    companion object {
        private val sharedJson = Json { ignoreUnknownKeys = true }
        private val SOFT_ERROR_PREFIX = Regex("^(MYMEMORY WARNING|INVALID )", RegexOption.IGNORE_CASE)
        private val TOKEN_REGEX = Regex("ARCX\\d+X", RegexOption.IGNORE_CASE)

        fun safeTruncatePreservingTokens(text: String, maxLen: Int = 480): String {
            if (text.length <= maxLen) return text
            var cut = maxLen
            for (m in TOKEN_REGEX.findAll(text)) {
                val start = m.range.first
                val end = m.range.last + 1
                if (start < cut && end > cut) {
                    cut = start
                    break
                }
            }
            val lastSpace = text.lastIndexOf(' ', cut)
            if (lastSpace > (maxLen * 0.6).toInt()) cut = lastSpace
            return text.substring(0, cut).trim()
        }

        fun extractValidMyMemoryTranslation(rawJson: String): String {
            val root = sharedJson.parseToJsonElement(rawJson).jsonObject
            val status = root["responseStatus"]?.jsonPrimitive?.content?.toIntOrNull() ?: 200
            val translated = root["responseData"]?.jsonObject?.get("translatedText")?.jsonPrimitive?.content
                ?.trim()
                .orEmpty()
            if (status != 200 || translated.isBlank() || SOFT_ERROR_PREFIX.containsMatchIn(translated)) {
                val detail = root["responseDetails"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                    ?: translated.ifBlank { "status $status" }
                error("免费翻译限流或异常 (${detail.take(60)})")
            }
            return translated
        }
    }
}

class HybridTranslationCoordinator(
    val llmTranslator: OpenAiCompatibleTranslator = OpenAiCompatibleTranslator(),
    val freeTranslator: FreeInlineTranslator = FreeInlineTranslator()
) {
    private suspend fun tryPrimaryThenBackupLlm(
        englishText: String,
        courseName: String,
        matchedTerms: List<TermEntity>,
        recentContext: List<BilingualTurn>,
        settings: AppSettings
    ): Pair<TranslationOutcome?, String?> {
        var lastError: String? = null

        if (settings.llmApiKey.isNotBlank()) {
            val primary = llmTranslator.translate(
                englishText = englishText,
                courseName = courseName,
                matchedTerms = matchedTerms,
                recentContext = recentContext,
                baseUrl = settings.llmBaseUrl,
                apiKey = settings.llmApiKey,
                model = settings.llmModel
            )
            if (primary.isSuccess) {
                return TranslationOutcome(
                    primary.getOrThrow(),
                    settings.llmModel.ifBlank { "主力 LLM" }
                ) to null
            }
            lastError = primary.exceptionOrNull()?.message
        }

        if (settings.backupLlmEnabled && settings.backupLlmApiKey.isNotBlank()) {
            val backup = llmTranslator.translate(
                englishText = englishText,
                courseName = courseName,
                matchedTerms = matchedTerms,
                recentContext = recentContext,
                baseUrl = settings.backupLlmBaseUrl,
                apiKey = settings.backupLlmApiKey,
                model = settings.backupLlmModel
            )
            if (backup.isSuccess) {
                val label = "备·${settings.backupLlmModel.ifBlank { "LLM" }}"
                return TranslationOutcome(backup.getOrThrow(), label) to null
            }
            lastError = backup.exceptionOrNull()?.message ?: lastError
        }

        return null to lastError
    }

    suspend fun translateSegment(
        englishText: String,
        courseName: String,
        matchedTerms: List<TermEntity>,
        recentContext: List<BilingualTurn>,
        settings: AppSettings
    ): TranslationOutcome {
        return when (settings.translationMode) {
            TranslationMode.FREE_SHIELDED -> {
                freeTranslator.translate(englishText, matchedTerms).fold(
                    onSuccess = { TranslationOutcome(it, "免费直译") },
                    onFailure = {
                        TranslationOutcome("（免费翻译暂不可用：${it.message?.take(60)}，可稍后点重译或一键精译）", "翻译失败", true)
                    }
                )
            }
            TranslationMode.LLM_ONLY -> {
                val hasAnyKey = settings.llmApiKey.isNotBlank() ||
                    (settings.backupLlmEnabled && settings.backupLlmApiKey.isNotBlank())
                if (!hasAnyKey) {
                    return TranslationOutcome("（请先在设置中填写主力或备用 LLM API Key）", "未配置", true)
                }
                val (okOutcome, err) = tryPrimaryThenBackupLlm(
                    englishText, courseName, matchedTerms, recentContext, settings
                )
                okOutcome ?: TranslationOutcome("（LLM 翻译失败：${err?.take(70)}，可点重译）", "LLM 失败", true)
            }
            TranslationMode.AUTO -> {
                val hasAnyKey = settings.llmApiKey.isNotBlank() ||
                    (settings.backupLlmEnabled && settings.backupLlmApiKey.isNotBlank())
                val (okOutcome, lastError) = tryPrimaryThenBackupLlm(
                    englishText, courseName, matchedTerms, recentContext, settings
                )
                if (okOutcome != null) return okOutcome

                freeTranslator.translate(englishText, matchedTerms).fold(
                    onSuccess = {
                        val label = if (hasAnyKey) "降级直译" else "免费直译"
                        TranslationOutcome(it, label, false)
                    },
                    onFailure = { freeErr ->
                        val reason = lastError ?: freeErr.message
                        TranslationOutcome(
                            "（翻译暂失败：${reason?.take(60)}，可稍后一键精译）",
                            "翻译失败",
                            true
                        )
                    }
                )
            }
        }
    }
}
