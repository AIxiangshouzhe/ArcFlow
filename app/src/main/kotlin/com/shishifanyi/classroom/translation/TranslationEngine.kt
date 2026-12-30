package com.shishifanyi.classroom.translation

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.shishifanyi.classroom.data.db.TermEntity
import com.shishifanyi.classroom.data.db.TranscriptSegmentEntity
import com.shishifanyi.classroom.data.prefs.AppSettings
import com.shishifanyi.classroom.data.prefs.TranslationMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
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
    val english: String,
    val chinese: String,
    val keepEnglish: Boolean = true,
    val notes: String = ""
)

class OpenAiCompatibleTranslator {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }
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
            recentContext.takeLast(4).mapIndexed { idx, turn ->
                "[前${recentContext.takeLast(4).size - idx}句] EN: ${turn.english}\nZH: ${turn.chinese}"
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
        if (apiKey.isBlank()) return@withContext Result.failure(IllegalStateException("请先在设置中填写 LLM API Key"))
        val systemPrompt = """
            你是电气工程与电动汽车专业的助教。请从用户粘贴的课件/PPT/大纲文本中，提取最值得在课堂实时语音识别和翻译中重点保护的专业术语（最多 25 条）。
            请严格返回 JSON 数组，不要包含 Markdown 代码块或任何解释。格式如下：
            [{"english":"term","chinese":"中文规范译名","keepEnglish":true,"notes":"简短解释"}]
        """.trimIndent()

        val userPrompt = "课程：$courseName\n\n课件文本：\n${slideText.take(6000)}"

        callChatCompletion(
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
        if (apiKey.isBlank()) return@withContext Result.failure(IllegalStateException("请先在设置中填写 LLM API Key"))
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
            使用简体中文，保持专业严谨、排版整洁。
        """.trimIndent()

        val userPrompt = "课程：$courseName\n标题：$sessionTitle\n\n课堂记录：\n$transcriptSample"

        callChatCompletion(
            baseUrl = baseUrl,
            apiKey = apiKey,
            model = model,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            temperature = 0.3
        )
    }

    private fun callChatCompletion(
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
                val snippet = body.take(200)
                error("LLM 请求失败 (HTTP ${resp.code}): $snippet")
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

class MlKitFallbackTranslator {
    @Volatile
    private var translator: Translator? = null

    @Volatile
    private var modelDownloaded: Boolean = false

    private fun getOrCreateTranslator(): Translator {
        return translator ?: synchronized(this) {
            translator ?: Translation.getClient(
                TranslatorOptions.Builder()
                    .setSourceLanguage(TranslateLanguage.ENGLISH)
                    .setTargetLanguage(TranslateLanguage.CHINESE)
                    .build()
            ).also { translator = it }
        }
    }

    suspend fun isModelDownloaded(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val model = TranslateRemoteModel.Builder(TranslateLanguage.CHINESE).build()
            val downloaded = RemoteModelManager.getInstance().isModelDownloaded(model).await()
            modelDownloaded = downloaded
            downloaded
        }.getOrDefault(false)
    }

    /** Downloads EN->ZH model on cellular or Wi-Fi so campus classrooms always work. */
    suspend fun downloadModel(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val conditions = DownloadConditions.Builder().build()
            getOrCreateTranslator().downloadModelIfNeeded(conditions).await()
            modelDownloaded = true
        }
    }

    suspend fun translate(englishText: String, matchedTerms: List<TermEntity>): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val t = getOrCreateTranslator()
                if (!modelDownloaded) {
                    val conditions = DownloadConditions.Builder().build()
                    t.downloadModelIfNeeded(conditions).await()
                    modelDownloaded = true
                }
                val baseZh = t.translate(englishText).await()
                GlossaryMatcher.annotateForOfflineTranslation(baseZh, matchedTerms)
            }
        }
}

class HybridTranslationCoordinator(
    val llmTranslator: OpenAiCompatibleTranslator = OpenAiCompatibleTranslator(),
    val mlKitTranslator: MlKitFallbackTranslator = MlKitFallbackTranslator()
) {
    suspend fun translateSegment(
        englishText: String,
        courseName: String,
        matchedTerms: List<TermEntity>,
        recentContext: List<BilingualTurn>,
        settings: AppSettings
    ): TranslationOutcome {
        return when (settings.translationMode) {
            TranslationMode.MLKIT_OFFLINE -> {
                mlKitTranslator.translate(englishText, matchedTerms).fold(
                    onSuccess = { TranslationOutcome(it, "ML Kit 离线") },
                    onFailure = {
                        val hint = GlossaryMatcher.annotateForOfflineTranslation("", matchedTerms)
                        TranslationOutcome("（离线翻译不可用：${it.message}）$hint", "离线失败", true)
                    }
                )
            }
            TranslationMode.LLM_ONLY -> {
                if (settings.llmApiKey.isBlank()) {
                    TranslationOutcome("（请先在设置中填写 LLM API Key，或切换为智能混合/本机离线）", "未配置", true)
                } else {
                    llmTranslator.translate(
                        englishText = englishText,
                        courseName = courseName,
                        matchedTerms = matchedTerms,
                        recentContext = recentContext,
                        baseUrl = settings.llmBaseUrl,
                        apiKey = settings.llmApiKey,
                        model = settings.llmModel
                    ).fold(
                        onSuccess = { TranslationOutcome(it, settings.llmModel.ifBlank { "LLM" }) },
                        onFailure = {
                            TranslationOutcome("（LLM 翻译失败：${it.message?.take(80)}，可点重译）", "LLM 失败", true)
                        }
                    )
                }
            }
            TranslationMode.AUTO -> {
                if (settings.llmApiKey.isNotBlank()) {
                    val llmResult = llmTranslator.translate(
                        englishText = englishText,
                        courseName = courseName,
                        matchedTerms = matchedTerms,
                        recentContext = recentContext,
                        baseUrl = settings.llmBaseUrl,
                        apiKey = settings.llmApiKey,
                        model = settings.llmModel
                    )
                    if (llmResult.isSuccess) {
                        return TranslationOutcome(
                            llmResult.getOrThrow(),
                            settings.llmModel.ifBlank { "LLM" }
                        )
                    }
                    // Automatic graceful degradation to ML Kit on LLM error
                    mlKitTranslator.translate(englishText, matchedTerms).fold(
                        onSuccess = { TranslationOutcome(it, "ML Kit 降级", false) },
                        onFailure = {
                            TranslationOutcome(
                                "（翻译失败：${llmResult.exceptionOrNull()?.message?.take(60)}）",
                                "翻译失败",
                                true
                            )
                        }
                    )
                } else {
                    mlKitTranslator.translate(englishText, matchedTerms).fold(
                        onSuccess = { TranslationOutcome(it, "ML Kit 离线") },
                        onFailure = {
                            val hint = GlossaryMatcher.annotateForOfflineTranslation("", matchedTerms)
                            TranslationOutcome(
                                "（离线模型未就绪：${it.message?.take(60)}，请在设置下载模型或填 LLM Key）$hint",
                                "待配置",
                                true
                            )
                        }
                    )
                }
            }
        }
    }
}
