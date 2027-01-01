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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class LectureTranslationService : LifecycleService() {

    private lateinit var app: VoltCaptionApp
    private val capturer = ClassroomAudioCapturer()
    private val assembler = UtteranceAssembler()
    private var deepgramClient: DeepgramStreamingClient? = null

    private var startJob: Job? = null
    private var captureJob: Job? = null
    private var timerJob: Job? = null
    private var settingsJob: Job? = null
    private var segmentsJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private val inFlightTranslations = ConcurrentHashMap.newKeySet<Job>()
    private val isStarting = AtomicBoolean(false)
    private val isStopping = AtomicBoolean(false)

    @Volatile
    private var lastStartId: Int = -1

    @Volatile
    private var socketBaseOffsetMs: Long = 0L

    @Volatile
    private var lastUtteranceOffsetMs: Long = 0L

    @Volatile
    private var currentSessionId: Long? = null
    @Volatile
    private var currentCourseName: String = ""
    @Volatile
    private var currentGlossary: List<TermEntity> = emptyList()
    @Volatile
    private var currentSettings: AppSettings = AppSettings()
    @Volatile
    private var sessionStartMs: Long = 0L
    @Volatile
    private var elapsedSeconds: Long = 0L
    private val seqCounter = AtomicInteger(0)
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
        lastStartId = startId
        when (intent?.action) {
            ACTION_START -> {
                val courseId = intent.getLongExtra(EXTRA_COURSE_ID, -1L)
                val rawFolderId = intent.getLongExtra(EXTRA_FOLDER_ID, -1L)
                val folderId = rawFolderId.takeIf { it > 0L }
                startLectureSession(courseId, folderId)
            }
            ACTION_PAUSE -> togglePause(true)
            ACTION_RESUME -> togglePause(false)
            ACTION_STOP -> stopLectureSession()
            ACTION_STAR_LATEST -> starLatestSegment()
        }
        return START_NOT_STICKY
    }

    private fun startLectureSession(requestedCourseId: Long, requestedFolderId: Long?) {
        if (SessionController.state.value.isRunning || isStopping.get() || !isStarting.compareAndSet(false, true)) {
            if (!SessionController.state.value.isRunning) {
                promoteToForeground("正在处理课堂任务…", isPaused = false)
            }
            return
        }

        SessionController.update { it.copy(isStarting = true, statusMessage = "正在启动课堂录音…") }
        promoteToForeground("正在启动课堂录音…", isPaused = false)
        acquireWakeLock()

        startJob = lifecycleScope.launch {
            try {
                val settings = app.settingsRepository.settingsFlow.first()
                currentSettings = settings

                if (settings.deepgramApiKey.isBlank()) {
                    SessionController.update {
                        it.copy(
                            isRunning = false,
                            isStarting = false,
                            asrState = AsrConnectionState.ERROR,
                            statusMessage = "请先在「设置」中填写 Deepgram API Key"
                        )
                    }
                    return@launch
                }

                val courseId = if (requestedCourseId > 0) requestedCourseId else settings.activeCourseId
                val allCourses = app.database.courseDao().getAll()
                val course = allCourses.find { it.id == courseId } ?: allCourses.firstOrNull()
                val resolvedCourseId = course?.id ?: 1L
                currentCourseName = course?.name ?: "EE & EV 课堂"

                val targetFolder = requestedFolderId?.let { app.database.folderDao().getById(it) }
                if (targetFolder?.collapsed == true) {
                    app.database.folderDao().updateCollapsed(targetFolder.id, false)
                }

                val courseTerms = app.database.termDao().getByCourse(resolvedCourseId)
                val generalCourse = allCourses.firstOrNull { it.isGeneral }
                val generalTerms = if (generalCourse != null && generalCourse.id != resolvedCourseId) {
                    app.database.termDao().getByCourse(generalCourse.id)
                } else emptyList()

                currentGlossary = (courseTerms + generalTerms).distinctBy { it.englishTerm.lowercase() }
                val budget = KeytermBudgeter.selectBudget(courseTerms, generalTerms, settings.deepgramModel)
                val keytermParams = KeytermBudgeter.buildQueryParams(courseTerms, generalTerms, settings.deepgramModel)

                sessionStartMs = System.currentTimeMillis()
                elapsedSeconds = 0L
                seqCounter.set(0)
                socketBaseOffsetMs = 0L
                lastUtteranceOffsetMs = 0L
                isStopping.set(false)
                inFlightTranslations.clear()
                turnsMutex.withLock { recentTurns.clear() }
                assembler.reset()
                capturer.clearUnsentBuffer()
                capturer.isPaused = false
                capturer.agcEnabled = settings.agcEnabled

                val existingTitles = app.database.lectureSessionDao().getAll().map { it.title }
                val cleanTitle = generateCleanSessionTitle(currentCourseName, existingTitles)

                val sessionId = app.database.lectureSessionDao().insert(
                    LectureSessionEntity(
                        courseId = resolvedCourseId,
                        courseName = currentCourseName,
                        title = cleanTitle,
                        folderId = targetFolder?.id,
                        startedAt = sessionStartMs
                    )
                )
                currentSessionId = sessionId

                SessionController.update {
                    it.copy(
                        isRunning = true,
                        isStarting = false,
                        isStopping = false,
                        isPaused = false,
                        sessionId = sessionId,
                        folderId = targetFolder?.id,
                        courseId = resolvedCourseId,
                        courseName = currentCourseName,
                        elapsedSeconds = 0L,
                        asrState = AsrConnectionState.CONNECTING,
                        statusMessage = null,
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
                segmentsJob?.cancel()
                segmentsJob = lifecycleScope.launch {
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
                                statusMessage = if (state == AsrConnectionState.ERROR || state == AsrConnectionState.RECONNECTING) {
                                    msg
                                } else null
                            )
                        }
                        updateNotification(
                            "${state.label} · ${LectureExporter.formatDuration(elapsedSeconds)}",
                            capturer.isPaused
                        )
                    },
                    onSocketOpenedReplayRequest = { isReconnect ->
                        val unsent = capturer.drainUnsentAudio()
                        if (isReconnect) {
                            val replayDurationMs = (unsent.size / 32L).coerceAtLeast(0L)
                            socketBaseOffsetMs = maxOf(
                                lastUtteranceOffsetMs,
                                (elapsedSeconds * 1000L - replayDurationMs).coerceAtLeast(0L)
                            )
                        }
                        unsent
                    }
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
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                SessionController.update {
                    it.copy(
                        isRunning = false,
                        isStarting = false,
                        asrState = AsrConnectionState.ERROR,
                        statusMessage = "启动失败：${t.message ?: t.javaClass.simpleName}"
                    )
                }
            } finally {
                isStarting.set(false)
                SessionController.update { it.copy(isStarting = false) }
                if (!SessionController.state.value.isRunning) {
                    releaseWakeLock()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
    }

    private fun startCaptureLoop() {
        captureJob?.cancel()
        captureJob = lifecycleScope.launch {
            capturer.captureLoop(
                onFrame = { pcm, rms ->
                    SessionController.update { it.copy(audioLevel = rms) }
                    if (pcm.isNotEmpty() && !capturer.isPaused) {
                        val sent = deepgramClient?.sendAudio(pcm) == true
                        if (!sent) {
                            capturer.bufferUnsentFrame(pcm)
                        }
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
                    val count = seqCounter.get()
                    val sid = currentSessionId
                    if (sid != null && elapsedSeconds % 5L == 0L) {
                        app.database.lectureSessionDao().updateLiveProgress(
                            id = sid,
                            durationSec = elapsedSeconds,
                            segmentCount = count
                        )
                    }
                    val asrLabel = SessionController.state.value.asrState.label
                    updateNotification(
                        "$asrLabel · ${LectureExporter.formatDuration(elapsedSeconds)} · $count 句",
                        isPaused = false
                    )
                }
            }
        }
    }

    private fun computeMonotonicOffsetMs(eventSec: Double, advanceFloor: Boolean): Long {
        val rawMs = if (eventSec.isFinite() && eventSec >= 0.0) {
            socketBaseOffsetMs + (eventSec * 1000.0).toLong()
        } else {
            (elapsedSeconds * 1000L).coerceAtLeast(0L)
        }
        val monotonic = maxOf(lastUtteranceOffsetMs, rawMs)
        if (advanceFloor) {
            lastUtteranceOffsetMs = monotonic
        }
        return monotonic
    }

    private fun handleDeepgramEvent(event: DeepgramEvent) {
        when (event) {
            is DeepgramEvent.TranscriptResult -> {
                val offsetMs = computeMonotonicOffsetMs(event.startSec, advanceFloor = event.isFinal)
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
                val fallbackMs = computeMonotonicOffsetMs(event.lastWordEndSec, advanceFloor = true)
                val out = assembler.onUtteranceEnd(fallbackMs)
                SessionController.update { it.copy(interimText = out.interimDisplayText) }
                out.finalizedUtterance?.let { persistAndTranslate(it) }
            }
            is DeepgramEvent.Error -> {
                SessionController.update {
                    it.copy(asrState = AsrConnectionState.ERROR, statusMessage = event.message)
                }
            }
            else -> Unit
        }
    }

    private fun persistAndTranslate(utterance: FinalUtterance) {
        val sessionId = currentSessionId ?: return
        val courseName = currentCourseName
        val glossary = currentGlossary
        val settingsSnapshot = currentSettings
        val seq = seqCounter.incrementAndGet()
        val job = app.applicationScope.launch {
            val matchResult = GlossaryMatcher.match(utterance.text, glossary)
            val matchedJson = GlossaryMatcher.encodeMatchedTerms(matchResult.matchedTerms)

            val segId = dbMutex.withLock {
                try {
                    val id = app.database.transcriptSegmentDao().insert(
                        TranscriptSegmentEntity(
                            sessionId = sessionId,
                            seqIndex = seq,
                            startOffsetMs = utterance.startOffsetMs,
                            englishText = utterance.text,
                            chineseText = "翻译中…",
                            matchedTermsJson = matchedJson,
                            translationEngine = ""
                        )
                    )
                    app.database.lectureSessionDao().updateLiveProgress(
                        id = sessionId,
                        durationSec = elapsedSeconds,
                        segmentCount = seqCounter.get()
                    )
                    id
                } catch (_: android.database.sqlite.SQLiteConstraintException) {
                    return@launch
                }
            }

            val contextSnapshot = turnsMutex.withLock { recentTurns.toList() }
            val outcome = app.translationCoordinator.translateSegment(
                englishText = utterance.text,
                courseName = courseName,
                matchedTerms = matchResult.matchedTerms,
                recentContext = contextSnapshot,
                settings = settingsSnapshot
            )

            app.database.transcriptSegmentDao().updateTranslation(
                id = segId,
                chineseText = outcome.chineseText,
                engine = outcome.engineLabel,
                matchedTermsJson = matchedJson
            )

            if (!outcome.isFallbackOrError && outcome.chineseText.isNotBlank() && currentSessionId == sessionId) {
                turnsMutex.withLock {
                    if (currentSessionId == sessionId) {
                        recentTurns.addLast(BilingualTurn(utterance.text, outcome.chineseText))
                        while (recentTurns.size > 4) recentTurns.removeFirst()
                    }
                }
            }
        }
        inFlightTranslations.add(job)
        job.invokeOnCompletion { inFlightTranslations.remove(job) }
    }

    private fun togglePause(pause: Boolean) {
        if (!SessionController.state.value.isRunning || isStopping.get()) return
        capturer.isPaused = pause
        if (pause) {
            assembler.flushAll(maxOf(lastUtteranceOffsetMs, elapsedSeconds * 1000L))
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
        if (!isStopping.compareAndSet(false, true)) return
        val sid = currentSessionId
        val endedCourseName = currentCourseName
        val settingsSnap = currentSettings
        val client = deepgramClient
        deepgramClient = null
        startJob?.cancel()
        startJob = null
        captureJob?.cancel()
        timerJob?.cancel()
        SessionController.update {
            it.copy(
                isStopping = true,
                audioLevel = 0f,
                interimText = "",
                statusMessage = null
            )
        }

        app.applicationScope.launch {
            try {
                client?.finalizeAndDisconnect(450L)
                val fallbackMs = maxOf(lastUtteranceOffsetMs, elapsedSeconds * 1000L)
                assembler.flushAll(fallbackMs)?.let { persistAndTranslate(it) }

                withTimeoutOrNull(14_000L) {
                    inFlightTranslations.toList().joinAll()
                }

                var expectedTitle = ""
                var finalSegments = emptyList<TranscriptSegmentEntity>()
                val finalCount = if (sid != null) {
                    val existing = app.database.lectureSessionDao().getById(sid)
                    expectedTitle = existing?.title.orEmpty()
                    finalSegments = app.database.transcriptSegmentDao().getBySession(sid)
                    app.database.lectureSessionDao().updateProgress(
                        id = sid,
                        endedAt = System.currentTimeMillis(),
                        durationSec = elapsedSeconds,
                        segmentCount = finalSegments.size
                    )
                    finalSegments.size
                } else {
                    seqCounter.get()
                }

                settingsJob?.cancel()
                segmentsJob?.cancel()
                currentSessionId = null

                if (sid != null && finalCount > 0) {
                    autoTitleSessionInBackground(sid, endedCourseName, finalSegments, expectedTitle, settingsSnap)
                }
                withContext(Dispatchers.Main) {
                    releaseWakeLock()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    val stopId = lastStartId
                    if (stopId > 0) stopSelf(stopId) else stopSelf()
                }
                SessionController.update {
                    it.copy(
                        isRunning = false,
                        isStopping = false,
                        isPaused = false,
                        audioLevel = 0f,
                        interimText = "",
                        asrState = AsrConnectionState.IDLE,
                        statusMessage = null,
                        segments = finalSegments
                    )
                }
            } finally {
                withContext(Dispatchers.Main) {
                    releaseWakeLock()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    val stopId = lastStartId
                    if (stopId > 0) stopSelf(stopId) else stopSelf()
                }
                isStopping.set(false)
                SessionController.update {
                    it.copy(isRunning = false, isStopping = false)
                }
            }
        }
    }

    private fun autoTitleSessionInBackground(
        sessionId: Long,
        courseName: String,
        segments: List<TranscriptSegmentEntity>,
        expectedTitle: String,
        settings: AppSettings
    ) {
        if (!settings.hasAnyLlmKey()) return
        val totalChars = segments.sumOf { it.englishText.trim().length }
        if (totalChars < 20) return
        app.applicationScope.launch {
            val result = tryTitleWithFailover(courseName, segments, settings)
            result.onSuccess { aiTitle ->
                val current = app.database.lectureSessionDao().getById(sessionId) ?: return@onSuccess
                if (expectedTitle.isNotBlank() && current.title != expectedTitle) return@onSuccess
                app.database.lectureSessionDao().updateTitle(sessionId, aiTitle)
            }
        }
    }

    private suspend fun tryTitleWithFailover(
        courseName: String,
        segments: List<TranscriptSegmentEntity>,
        settings: AppSettings
    ): Result<String> {
        var lastErr: Throwable? = null
        if (settings.llmApiKey.isNotBlank()) {
            val r = app.translationCoordinator.llmTranslator.generateLectureTitle(
                courseName, segments, settings.llmBaseUrl, settings.llmApiKey, settings.llmModel
            )
            if (r.isSuccess) return r
            lastErr = r.exceptionOrNull()
        }
        if (settings.backupLlmEnabled && settings.backupLlmApiKey.isNotBlank()) {
            val r = app.translationCoordinator.llmTranslator.generateLectureTitle(
                courseName, segments, settings.backupLlmBaseUrl, settings.backupLlmApiKey, settings.backupLlmModel
            )
            if (r.isSuccess) return r
            lastErr = r.exceptionOrNull() ?: lastErr
        }
        return Result.failure(lastErr ?: IllegalStateException("未配置 LLM"))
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
            acquire(4 * 60 * 60 * 1000L)
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    override fun onDestroy() {
        isStarting.set(false)
        isStopping.set(false)
        startJob?.cancel()
        captureJob?.cancel()
        timerJob?.cancel()
        settingsJob?.cancel()
        segmentsJob?.cancel()
        deepgramClient?.disconnectNow()
        releaseWakeLock()
        val s = SessionController.state.value
        if (s.isRunning || s.isStarting || s.isStopping) {
            currentSessionId = null
            SessionController.update {
                it.copy(
                    isRunning = false,
                    isStarting = false,
                    isStopping = false,
                    isPaused = false,
                    audioLevel = 0f,
                    interimText = "",
                    asrState = AsrConnectionState.IDLE
                )
            }
        }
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
        const val EXTRA_FOLDER_ID = "extra_folder_id"

        fun generateCleanSessionTitle(courseName: String, existingTitles: Collection<String>): String {
            val base = courseName.trim().ifEmpty { "课堂记录" }
            val normalized = existingTitles.mapTo(HashSet()) { it.trim() }
            if (base !in normalized) return base
            var n = 2
            while ("$base $n" in normalized) n++
            return "$base $n"
        }

        fun start(context: Context, courseId: Long, folderId: Long? = null) {
            val intent = Intent(context, LectureTranslationService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_COURSE_ID, courseId)
                if (folderId != null) putExtra(EXTRA_FOLDER_ID, folderId)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun sendAction(context: Context, action: String) {
            val intent = Intent(context, LectureTranslationService::class.java).setAction(action)
            context.startService(intent)
        }
    }
}
