package com.shishifanyi.classroom.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.shishifanyi.classroom.MainActivity
import com.shishifanyi.classroom.R
import com.shishifanyi.classroom.VoltCaptionApp
import com.shishifanyi.classroom.asr.AsrConnectionState
import com.shishifanyi.classroom.asr.DeepgramConfig
import com.shishifanyi.classroom.asr.DeepgramEvent
import com.shishifanyi.classroom.asr.DeepgramStreamingClient
import com.shishifanyi.classroom.asr.FinalUtterance
import com.shishifanyi.classroom.asr.KeytermBudgeter
import com.shishifanyi.classroom.asr.UtteranceAssembler
import com.shishifanyi.classroom.audio.ClassroomAudioCapturer
import com.shishifanyi.classroom.data.db.LectureSessionEntity
import com.shishifanyi.classroom.data.db.TermEntity
import com.shishifanyi.classroom.data.db.TranscriptSegmentEntity
import com.shishifanyi.classroom.data.prefs.AppSettings
import com.shishifanyi.classroom.export.LectureExporter
import com.shishifanyi.classroom.translation.BilingualTurn
import com.shishifanyi.classroom.translation.GlossaryMatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class LectureTranslationService : LifecycleService() {

    private lateinit var app: VoltCaptionApp
    private val capturer = ClassroomAudioCapturer()
    private val assembler = UtteranceAssembler()
    private var deepgramClient: DeepgramStreamingClient? = null

    private var captureJob: Job? = null
    private var timerJob: Job? = null
    private var settingsJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private var currentSessionId: Long? = null
    private var currentCourseName: String = ""
    private var currentGlossary: List<TermEntity> = emptyList()
    private var currentSettings: AppSettings = AppSettings()
    private var sessionStartMs: Long = 0L
    private var elapsedSeconds: Long = 0L
    private var seqCounter: Int = 0
    private val recentTurns = ArrayDeque<BilingualTurn>()
    private val turnsMutex = Mutex()
    private val dbMutex = Mutex()

    override fun onCreate() {
        super.onCreate()
        app = application as VoltCaptionApp
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_START -> {
                val courseId = intent.getLongExtra(EXTRA_COURSE_ID, -1L)
                startLectureSession(courseId)
            }
            ACTION_PAUSE -> togglePause(true)
            ACTION_RESUME -> togglePause(false)
            ACTION_STOP -> stopLectureSession()
            ACTION_STAR_LATEST -> starLatestSegment()
        }
        return START_NOT_STICKY
    }

    private fun startLectureSession(requestedCourseId: Long) {
        if (SessionController.state.value.isRunning) return

        promoteToForeground("正在启动课堂录音…", isPaused = false)
        acquireWakeLock()

        lifecycleScope.launch {
            val settings = app.settingsRepository.settingsFlow.first()
            currentSettings = settings

            if (settings.deepgramApiKey.isBlank()) {
                SessionController.update {
                    it.copy(
                        isRunning = false,
                        asrState = AsrConnectionState.ERROR,
                        statusMessage = "请先在「设置」中填写 Deepgram API Key"
                    )
                }
                releaseWakeLock()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return@launch
            }

            val courseId = if (requestedCourseId > 0) requestedCourseId else settings.activeCourseId
            val allCourses = app.database.courseDao().getAll()
            val course = allCourses.find { it.id == courseId } ?: allCourses.firstOrNull()
            val resolvedCourseId = course?.id ?: 1L
            currentCourseName = course?.name ?: "EE & EV 课堂"

            val courseTerms = app.database.termDao().getByCourse(resolvedCourseId)
            val generalCourse = allCourses.firstOrNull()
            val generalTerms = if (generalCourse != null && generalCourse.id != resolvedCourseId) {
                app.database.termDao().getByCourse(generalCourse.id)
            } else emptyList()

            currentGlossary = (courseTerms + generalTerms).distinctBy { it.englishTerm.lowercase() }
            val budget = KeytermBudgeter.selectBudget(courseTerms, generalTerms, settings.deepgramModel)
            val keytermParams = KeytermBudgeter.buildQueryParams(courseTerms, generalTerms, settings.deepgramModel)

            sessionStartMs = System.currentTimeMillis()
            elapsedSeconds = 0L
            seqCounter = 0
            recentTurns.clear()
            assembler.reset()
            capturer.clearRingBuffer()
            capturer.isPaused = false
            capturer.agcEnabled = settings.agcEnabled

            val titleDate = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(sessionStartMs))
            val sessionId = app.database.lectureSessionDao().insert(
                LectureSessionEntity(
                    courseId = resolvedCourseId,
                    courseName = currentCourseName,
                    title = "$currentCourseName · $titleDate",
                    startedAt = sessionStartMs
                )
            )
            currentSessionId = sessionId

            SessionController.update {
                it.copy(
                    isRunning = true,
                    isPaused = false,
                    sessionId = sessionId,
                    courseId = resolvedCourseId,
                    courseName = currentCourseName,
                    elapsedSeconds = 0L,
                    asrState = AsrConnectionState.CONNECTING,
                    statusMessage = "已注入 ${budget.selectedCount} 个专业热词 (${budget.estimatedTokens}/${budget.tokenLimit})",
                    audioLevel = 0f,
                    interimText = "",
                    activeKeytermCount = budget.selectedCount,
                    activeKeytermTokens = budget.estimatedTokens,
                    segments = emptyList()
                )
            }

            // Watch live settings changes (e.g., AGC toggle or LLM mode switch mid-lecture)
            settingsJob?.cancel()
            settingsJob = lifecycleScope.launch {
                app.settingsRepository.settingsFlow.collect { updated ->
                    currentSettings = updated
                    capturer.agcEnabled = updated.agcEnabled
                }
            }

            // Observe DB segments so UI always reflects persisted source of truth
            launch {
                app.database.transcriptSegmentDao().observeBySession(sessionId).collect { list ->
                    SessionController.update { it.copy(segments = list) }
                }
            }

            deepgramClient = DeepgramStreamingClient(
                scope = lifecycleScope,
                onEvent = ::handleDeepgramEvent,
                onStateChange = { state, msg ->
                    SessionController.update {
                        it.copy(
                            asrState = state,
                            statusMessage = msg ?: if (state == AsrConnectionState.CONNECTED) {
                                "已注入 ${budget.selectedCount} 个专业热词 (${budget.estimatedTokens}/${budget.tokenLimit})"
                            } else it.statusMessage
                        )
                    }
                    updateNotification(
                        "${state.label} · ${LectureExporter.formatDuration(elapsedSeconds)}",
                        capturer.isPaused
                    )
                },
                onReconnectedReplayRequest = { capturer.snapshotRecentAudio() }
            ).also {
                it.connect(
                    DeepgramConfig(
                        apiKey = settings.deepgramApiKey,
                        model = settings.deepgramModel,
                        endpointingMs = settings.endpointingMs,
                        utteranceEndMs = settings.utteranceEndMs,
                        keytermParams = keytermParams
                    )
                )
            }

            startTimerLoop()
            startCaptureLoop()
        }
    }

    private fun startCaptureLoop() {
        captureJob?.cancel()
        captureJob = lifecycleScope.launch {
            capturer.captureLoop(
                onFrame = { pcm, rms ->
                    SessionController.update { it.copy(audioLevel = rms) }
                    if (pcm.isNotEmpty() && !capturer.isPaused) {
                        deepgramClient?.sendAudio(pcm)
                    }
                },
                onError = { err ->
                    SessionController.update {
                        it.copy(
                            asrState = AsrConnectionState.ERROR,
                            statusMessage = err
                        )
                    }
                    updateNotification(err, isPaused = true)
                }
            )
        }
    }

    private fun startTimerLoop() {
        timerJob?.cancel()
        timerJob = lifecycleScope.launch {
            while (isActive) {
                delay(1000L)
                if (!capturer.isPaused) {
                    elapsedSeconds++
                    SessionController.update { it.copy(elapsedSeconds = elapsedSeconds) }
                    val sid = currentSessionId
                    if (sid != null && elapsedSeconds % 5L == 0L) {
                        app.database.lectureSessionDao().updateProgress(
                            id = sid,
                            endedAt = null,
                            durationSec = elapsedSeconds,
                            segmentCount = seqCounter
                        )
                    }
                    val asrLabel = SessionController.state.value.asrState.label
                    updateNotification(
                        "$asrLabel · ${LectureExporter.formatDuration(elapsedSeconds)} · $seqCounter 句",
                        isPaused = false
                    )
                }
            }
        }
    }

    private fun handleDeepgramEvent(event: DeepgramEvent) {
        when (event) {
            is DeepgramEvent.TranscriptResult -> {
                val offsetMs = (event.startSec * 1000.0).toLong()
                    .takeIf { it >= 0 }
                    ?: (System.currentTimeMillis() - sessionStartMs).coerceAtLeast(0L)
                val out = assembler.onTranscript(
                    transcript = event.transcript,
                    isFinal = event.isFinal,
                    speechFinal = event.speechFinal,
                    eventStartOffsetMs = offsetMs
                )
                SessionController.update { it.copy(interimText = out.interimDisplayText) }
                out.finalizedUtterance?.let { persistAndTranslate(it) }
            }
            is DeepgramEvent.UtteranceEnd -> {
                val fallbackMs = (event.lastWordEndSec * 1000.0).toLong()
                    .takeIf { it >= 0 }
                    ?: (System.currentTimeMillis() - sessionStartMs).coerceAtLeast(0L)
                val out = assembler.onUtteranceEnd(fallbackMs)
                SessionController.update { it.copy(interimText = out.interimDisplayText) }
                out.finalizedUtterance?.let { persistAndTranslate(it) }
            }
            is DeepgramEvent.Error -> {
                SessionController.update {
                    it.copy(statusMessage = event.message)
                }
            }
            else -> Unit
        }
    }

    private fun persistAndTranslate(utterance: FinalUtterance) {
        val sessionId = currentSessionId ?: return
        lifecycleScope.launch {
            val matchResult = GlossaryMatcher.match(utterance.text, currentGlossary)
            val matchedJson = GlossaryMatcher.encodeMatchedTerms(matchResult.matchedTerms)

            val segId = dbMutex.withLock {
                seqCounter++
                val id = app.database.transcriptSegmentDao().insert(
                    TranscriptSegmentEntity(
                        sessionId = sessionId,
                        seqIndex = seqCounter,
                        startOffsetMs = utterance.startOffsetMs,
                        englishText = utterance.text,
                        chineseText = "翻译中…",
                        matchedTermsJson = matchedJson,
                        translationEngine = ""
                    )
                )
                app.database.lectureSessionDao().updateProgress(
                    id = sessionId,
                    endedAt = null,
                    durationSec = elapsedSeconds,
                    segmentCount = seqCounter
                )
                id
            }

            val contextSnapshot = turnsMutex.withLock { recentTurns.toList() }
            val outcome = app.translationCoordinator.translateSegment(
                englishText = utterance.text,
                courseName = currentCourseName,
                matchedTerms = matchResult.matchedTerms,
                recentContext = contextSnapshot,
                settings = currentSettings
            )

            app.database.transcriptSegmentDao().updateTranslation(
                id = segId,
                chineseText = outcome.chineseText,
                engine = outcome.engineLabel,
                matchedTermsJson = matchedJson
            )

            if (!outcome.isFallbackOrError && outcome.chineseText.isNotBlank()) {
                turnsMutex.withLock {
                    recentTurns.addLast(BilingualTurn(utterance.text, outcome.chineseText))
                    while (recentTurns.size > 4) recentTurns.removeFirst()
                }
            }
        }
    }

    private fun togglePause(pause: Boolean) {
        capturer.isPaused = pause
        if (pause) {
            assembler.flushAll((System.currentTimeMillis() - sessionStartMs).coerceAtLeast(0L))
                ?.let { persistAndTranslate(it) }
            SessionController.update {
                it.copy(isPaused = true, audioLevel = 0f, interimText = "")
            }
            updateNotification("已暂停 · ${LectureExporter.formatDuration(elapsedSeconds)}", isPaused = true)
        } else {
            SessionController.update { it.copy(isPaused = false) }
            updateNotification("录音中 · ${LectureExporter.formatDuration(elapsedSeconds)}", isPaused = false)
        }
    }

    private fun starLatestSegment() {
        val sid = currentSessionId ?: return
        lifecycleScope.launch {
            val latest = app.database.transcriptSegmentDao().getLastBySession(sid) ?: return@launch
            app.database.transcriptSegmentDao().updateStar(latest.id, !latest.isStarred)
        }
    }

    private fun stopLectureSession() {
        val sid = currentSessionId
        lifecycleScope.launch {
            assembler.flushAll((System.currentTimeMillis() - sessionStartMs).coerceAtLeast(0L))
                ?.let { persistAndTranslate(it) }

            captureJob?.cancel()
            timerJob?.cancel()
            settingsJob?.cancel()
            deepgramClient?.disconnectGracefully()
            deepgramClient = null

            if (sid != null) {
                app.database.lectureSessionDao().updateProgress(
                    id = sid,
                    endedAt = System.currentTimeMillis(),
                    durationSec = elapsedSeconds,
                    segmentCount = seqCounter
                )
            }
            SessionController.update {
                it.copy(
                    isRunning = false,
                    isPaused = false,
                    audioLevel = 0f,
                    interimText = "",
                    asrState = AsrConnectionState.IDLE,
                    statusMessage = "课程已保存（共 $seqCounter 句）"
                )
            }
            currentSessionId = null
            releaseWakeLock()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun promoteToForeground(text: String, isPaused: Boolean) {
        val notification = buildNotification(text, isPaused)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(text: String, isPaused: Boolean) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(text, isPaused))
    }

    private fun buildNotification(text: String, isPaused: Boolean): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPending = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val toggleAction = if (isPaused) ACTION_RESUME else ACTION_PAUSE
        val toggleLabel = if (isPaused) "继续" else "暂停"
        val togglePending = PendingIntent.getService(
            this, 1,
            Intent(this, LectureTranslationService::class.java).setAction(toggleAction),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopPending = PendingIntent.getService(
            this, 2,
            Intent(this, LectureTranslationService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("声弧 · ArcFlow")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPending)
            .addAction(0, toggleLabel, togglePending)
            .addAction(0, "结束并保存", stopPending)
            .build()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_desc)
            setShowBadge(false)
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(channel)
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "VoltCaption::LectureWakeLock").apply {
            setReferenceCounted(false)
            acquire(4 * 60 * 60 * 1000L) // Up to 4 hours safety timeout
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    override fun onDestroy() {
        captureJob?.cancel()
        timerJob?.cancel()
        settingsJob?.cancel()
        deepgramClient?.disconnectGracefully()
        releaseWakeLock()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "volt_caption_live_channel"
        private const val NOTIFICATION_ID = 1001

        const val ACTION_START = "com.shishifanyi.classroom.action.START"
        const val ACTION_PAUSE = "com.shishifanyi.classroom.action.PAUSE"
        const val ACTION_RESUME = "com.shishifanyi.classroom.action.RESUME"
        const val ACTION_STOP = "com.shishifanyi.classroom.action.STOP"
        const val ACTION_STAR_LATEST = "com.shishifanyi.classroom.action.STAR_LATEST"
        const val EXTRA_COURSE_ID = "extra_course_id"

        fun start(context: Context, courseId: Long) {
            val intent = Intent(context, LectureTranslationService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_COURSE_ID, courseId)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun sendAction(context: Context, action: String) {
            val intent = Intent(context, LectureTranslationService::class.java).setAction(action)
            context.startService(intent)
        }
    }
}
