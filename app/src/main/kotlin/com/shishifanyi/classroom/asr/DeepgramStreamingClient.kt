package com.shishifanyi.classroom.asr

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.toByteString
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

enum class AsrConnectionState(val label: String) {
    IDLE("未连接"),
    CONNECTING("连接中…"),
    CONNECTED("Deepgram 在线"),
    RECONNECTING("断线重连中…"),
    ERROR("连接异常")
}

data class DeepgramConfig(
    val apiKey: String,
    val model: String = "nova-3",
    val endpointingMs: Int = 500,
    val utteranceEndMs: Int = 1200,
    val keytermParams: List<Pair<String, String>> = emptyList()
)

class DeepgramStreamingClient(
    private val scope: CoroutineScope,
    private val onEvent: (DeepgramEvent) -> Unit,
    private val onStateChange: (AsrConnectionState, String?) -> Unit,
    private val onSocketOpenedReplayRequest: (isReconnect: Boolean) -> ByteArray = { ByteArray(0) }
) {
    @Volatile
    private var webSocket: WebSocket? = null

    @Volatile
    private var activeConfig: DeepgramConfig? = null

    private val shouldStayConnected = AtomicBoolean(false)
    private val hasConnectedOnce = AtomicBoolean(false)
    private val isSocketOpen = AtomicBoolean(false)
    private val sendLock = Any()
    private val lastAudioSentAtMs = AtomicLong(0L)
    private var reconnectAttempt = 0
    private var keepAliveJob: Job? = null
    private var reconnectJob: Job? = null

    fun connect(config: DeepgramConfig) {
        activeConfig = config
        shouldStayConnected.set(true)
        hasConnectedOnce.set(false)
        reconnectAttempt = 0
        reconnectJob?.cancel()
        openSocket(config, isReconnect = false)
        startKeepAliveLoop()
    }

    private fun openSocket(config: DeepgramConfig, isReconnect: Boolean) {
        val old: WebSocket?
        synchronized(sendLock) {
            isSocketOpen.set(false)
            old = webSocket
            webSocket = null
        }
        runCatching { old?.cancel() }

        onStateChange(
            if (isReconnect) AsrConnectionState.RECONNECTING else AsrConnectionState.CONNECTING,
            null
        )

        val url = buildWebSocketUrl(config)
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Token ${config.apiKey.trim()}")
            .build()

        webSocket = wsHttpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (webSocket !== this@DeepgramStreamingClient.webSocket) return
                val isReconnect = hasConnectedOnce.getAndSet(true)
                reconnectAttempt = 0
                synchronized(sendLock) {
                    val replay = onSocketOpenedReplayRequest(isReconnect)
                    if (replay.isNotEmpty()) {
                        sendAudioChunked(webSocket, replay)
                    }
                    isSocketOpen.set(true)
                    lastAudioSentAtMs.set(System.currentTimeMillis())
                }
                onStateChange(AsrConnectionState.CONNECTED, null)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (webSocket !== this@DeepgramStreamingClient.webSocket) return
                val event = DeepgramMessageParser.parse(text)
                if (event is DeepgramEvent.Error) {
                    onStateChange(AsrConnectionState.ERROR, event.message)
                }
                onEvent(event)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(code, reason)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (webSocket !== this@DeepgramStreamingClient.webSocket) return
                isSocketOpen.set(false)
                if (shouldStayConnected.get()) {
                    scheduleReconnect("连接已断开 ($code)")
                } else {
                    onStateChange(AsrConnectionState.IDLE, null)
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (webSocket !== this@DeepgramStreamingClient.webSocket) return
                isSocketOpen.set(false)
                val httpCode = response?.code
                val msg = when (httpCode) {
                    401, 403 -> "Deepgram API Key 无效或无权限 (HTTP $httpCode)"
                    400 -> "Deepgram 参数错误 (HTTP 400): ${response.message}"
                    else -> t.message ?: "网络异常"
                }
                if (httpCode == 401 || httpCode == 403 || httpCode == 400) {
                    // Non-recoverable config error: stop retry loop so user sees clear error
                    shouldStayConnected.set(false)
                    onStateChange(AsrConnectionState.ERROR, msg)
                    onEvent(DeepgramEvent.Error(msg, httpCode.toString()))
                    return
                }
                if (shouldStayConnected.get()) {
                    scheduleReconnect(msg)
                } else {
                    onStateChange(AsrConnectionState.ERROR, msg)
                }
            }
        })
    }

    private fun scheduleReconnect(reason: String) {
        val cfg = activeConfig ?: return
        if (!shouldStayConnected.get()) return
        reconnectJob?.cancel()
        val delayMs = (1000L * (1L shl reconnectAttempt.coerceAtMost(4))).coerceAtMost(15_000L)
        reconnectAttempt++
        onStateChange(AsrConnectionState.RECONNECTING, "$reason，${delayMs / 1000}s 后重连")
        reconnectJob = scope.launch {
            delay(delayMs)
            if (shouldStayConnected.get()) {
                openSocket(cfg, isReconnect = true)
            }
        }
    }

    private fun startKeepAliveLoop() {
        keepAliveJob?.cancel()
        keepAliveJob = scope.launch {
            while (isActive && shouldStayConnected.get()) {
                delay(4000L)
                if (!isSocketOpen.get()) continue
                val ws = webSocket ?: continue
                if (System.currentTimeMillis() - lastAudioSentAtMs.get() >= 7500L) {
                    ws.send("""{"type":"KeepAlive"}""")
                    lastAudioSentAtMs.set(System.currentTimeMillis())
                }
            }
        }
    }

    fun sendAudio(pcmBytes: ByteArray): Boolean {
        if (pcmBytes.isEmpty()) return false
        synchronized(sendLock) {
            val ws = webSocket
            if (ws == null || !isSocketOpen.get()) return false
            val ok = ws.send(pcmBytes.toByteString(0, pcmBytes.size))
            if (ok) {
                lastAudioSentAtMs.set(System.currentTimeMillis())
            }
            return ok
        }
    }

    private fun sendAudioChunked(ws: WebSocket, pcm: ByteArray) {
        var offset = 0
        val chunkSize = 6400
        while (offset < pcm.size) {
            val end = minOf(offset + chunkSize, pcm.size)
            if (!ws.send(pcm.toByteString(offset, end - offset))) break
            offset = end
        }
        lastAudioSentAtMs.set(System.currentTimeMillis())
    }

    suspend fun finalizeAndDisconnect(drainWaitMs: Long = 450L) {
        shouldStayConnected.set(false)
        keepAliveJob?.cancel()
        reconnectJob?.cancel()
        val ws = webSocket
        if (ws != null && isSocketOpen.get()) {
            runCatching { ws.send("""{"type":"Finalize"}""") }
            if (drainWaitMs > 0) {
                delay(drainWaitMs)
            }
        }
        synchronized(sendLock) {
            isSocketOpen.set(false)
            webSocket = null
        }
        if (ws != null) {
            runCatching { ws.send("""{"type":"CloseStream"}""") }
            runCatching { ws.close(1000, "Session ended") }
        }
        onStateChange(AsrConnectionState.IDLE, null)
    }

    fun disconnectNow() {
        shouldStayConnected.set(false)
        keepAliveJob?.cancel()
        reconnectJob?.cancel()
        val ws: WebSocket?
        synchronized(sendLock) {
            isSocketOpen.set(false)
            ws = webSocket
            webSocket = null
        }
        if (ws != null) {
            runCatching { ws.send("""{"type":"CloseStream"}""") }
            runCatching { ws.close(1000, "Destroyed") }
        }
        onStateChange(AsrConnectionState.IDLE, null)
    }

    companion object {
        private val sharedJson = Json { ignoreUnknownKeys = true }
        private val wsHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .pingInterval(20, TimeUnit.SECONDS)
                .build()
        }
        private val testHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(12, TimeUnit.SECONDS)
                .build()
        }

        fun buildWebSocketUrl(config: DeepgramConfig): String {
            val builder = "https://api.deepgram.com/v1/listen".toHttpUrl().newBuilder()
                .addQueryParameter("model", config.model)
                .addQueryParameter("encoding", "linear16")
                .addQueryParameter("sample_rate", "16000")
                .addQueryParameter("channels", "1")
                .addQueryParameter("language", "en")
                .addQueryParameter("smart_format", "true")
                .addQueryParameter("punctuate", "true")
                .addQueryParameter("interim_results", "true")
                .addQueryParameter("endpointing", config.endpointingMs.toString())
                .addQueryParameter("utterance_end_ms", config.utteranceEndMs.toString())

            for ((k, v) in config.keytermParams) {
                builder.addQueryParameter(k, v)
            }
            return builder.build().toString().replaceFirst("https://", "wss://")
        }

        /** One-tap API key verification using GET https://api.deepgram.com/v1/projects. */
        suspend fun testApiKey(apiKey: String): Result<String> = withContext(Dispatchers.IO) {
            val trimmed = apiKey.trim()
            if (trimmed.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("请先填写 Deepgram API Key"))
            }
            val req = Request.Builder()
                .url("https://api.deepgram.com/v1/projects")
                .header("Authorization", "Token $trimmed")
                .get()
                .build()

            runCatching {
                testHttpClient.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val msg = when (resp.code) {
                            401, 403 -> "API Key 无效或已失效 (HTTP ${resp.code})"
                            else -> "请求失败 (HTTP ${resp.code}): ${body.take(120)}"
                        }
                        error(msg)
                    }
                    val root = sharedJson.parseToJsonElement(body).jsonObject
                    val projects = root["projects"]?.jsonArray
                    val firstProjectName = projects?.firstOrNull()?.jsonObject?.get("name")?.jsonPrimitive?.content
                    if (!firstProjectName.isNullOrBlank()) {
                        "连接成功 · 项目：$firstProjectName"
                    } else {
                        "连接成功 · Key 有效（共 ${projects?.size ?: 0} 个项目）"
                    }
                }
            }
        }
    }
}
