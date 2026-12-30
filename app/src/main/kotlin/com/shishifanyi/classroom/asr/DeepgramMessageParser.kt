package com.shishifanyi.classroom.asr

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

sealed class DeepgramEvent {
    data class TranscriptResult(
        val transcript: String,
        val isFinal: Boolean,
        val speechFinal: Boolean,
        val startSec: Double,
        val durationSec: Double,
        val confidence: Double
    ) : DeepgramEvent()

    data class UtteranceEnd(val lastWordEndSec: Double) : DeepgramEvent()
    data class Error(val message: String, val code: String? = null) : DeepgramEvent()
    data class Metadata(val requestId: String?) : DeepgramEvent()
    data object Unknown : DeepgramEvent()
}

object DeepgramMessageParser {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(rawJson: String): DeepgramEvent {
        return try {
            val root = json.parseToJsonElement(rawJson).jsonObject
            when (val type = root["type"]?.jsonPrimitive?.content) {
                "Results" -> {
                    val channel = root["channel"]?.jsonObject
                    val alt = channel?.get("alternatives")?.jsonArray?.firstOrNull()?.jsonObject
                    val transcript = alt?.get("transcript")?.jsonPrimitive?.content.orEmpty()
                    val confidence = alt?.get("confidence")?.jsonPrimitive?.doubleOrNull ?: 0.0
                    val isFinal = root["is_final"]?.jsonPrimitive?.booleanOrNull ?: false
                    val speechFinal = root["speech_final"]?.jsonPrimitive?.booleanOrNull ?: false
                    val startSec = root["start"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                    val durationSec = root["duration"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                    DeepgramEvent.TranscriptResult(
                        transcript = transcript,
                        isFinal = isFinal,
                        speechFinal = speechFinal,
                        startSec = startSec,
                        durationSec = durationSec,
                        confidence = confidence
                    )
                }
                "UtteranceEnd" -> {
                    val lastEnd = root["last_word_end"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                    DeepgramEvent.UtteranceEnd(lastEnd)
                }
                "Metadata" -> {
                    val reqId = root["request_id"]?.jsonPrimitive?.content
                    DeepgramEvent.Metadata(reqId)
                }
                "Error" -> {
                    val msg = root["description"]?.jsonPrimitive?.content
                        ?: root["message"]?.jsonPrimitive?.content
                        ?: root["err_msg"]?.jsonPrimitive?.content
                        ?: "Deepgram 返回未知错误"
                    val code = root["err_code"]?.jsonPrimitive?.content
                    DeepgramEvent.Error(msg, code)
                }
                else -> {
                    val errMsg = root["err_msg"]?.jsonPrimitive?.content
                    if (!errMsg.isNullOrBlank()) {
                        DeepgramEvent.Error(errMsg, root["err_code"]?.jsonPrimitive?.content)
                    } else if (type == null && root.containsKey("error")) {
                        DeepgramEvent.Error(root["error"]?.jsonPrimitive?.content ?: "Unknown error")
                    } else {
                        DeepgramEvent.Unknown
                    }
                }
            }
        } catch (t: Throwable) {
            DeepgramEvent.Error("解析 Deepgram 响应失败: ${t.message}")
        }
    }
}
