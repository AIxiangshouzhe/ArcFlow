package com.shishifanyi.classroom.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.shishifanyi.classroom.VoltCaptionApp
import com.shishifanyi.classroom.asr.DeepgramStreamingClient
import com.shishifanyi.classroom.asr.KeytermBudgetStats
import com.shishifanyi.classroom.asr.KeytermBudgeter
import com.shishifanyi.classroom.data.db.CourseEntity
import com.shishifanyi.classroom.data.db.LectureSessionEntity
import com.shishifanyi.classroom.data.db.TermEntity
import com.shishifanyi.classroom.data.db.TranscriptSegmentEntity
import com.shishifanyi.classroom.data.prefs.AppSettings
import com.shishifanyi.classroom.data.prefs.TranslationMode
import com.shishifanyi.classroom.service.LectureTranslationService
import com.shishifanyi.classroom.service.LiveSessionState
import com.shishifanyi.classroom.service.SessionController
import com.shishifanyi.classroom.translation.BilingualTurn
import com.shishifanyi.classroom.translation.ExtractedTermCandidate
import com.shishifanyi.classroom.translation.GlossaryMatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as VoltCaptionApp
    private val db = app.database
    private val prefs = app.settingsRepository

    val settings: StateFlow<AppSettings> = prefs.settingsFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        AppSettings()
    )

    val liveState: StateFlow<LiveSessionState> = SessionController.state

    val courses: StateFlow<List<CourseEntity>> = db.courseDao().observeAll().stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val allTerms: StateFlow<List<TermEntity>> = db.termDao().observeAll().stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    private val _selectedGlossaryCourseId = MutableStateFlow<Long?>(null)
    val selectedGlossaryCourseId: StateFlow<Long?> = _selectedGlossaryCourseId.asStateFlow()

    val glossaryTerms: StateFlow<List<TermEntity>> = combine(courses, _selectedGlossaryCourseId, settings) { list, sel, s ->
        sel ?: s.activeCourseId.takeIf { id -> list.any { it.id == id } } ?: list.firstOrNull()?.id ?: 1L
    }.flatMapLatest { courseId ->
        db.termDao().observeByCourse(courseId)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val glossaryBudget: StateFlow<KeytermBudgetStats> = combine(
        courses,
        _selectedGlossaryCourseId,
        allTerms,
        settings
    ) { courseList, selId, terms, s ->
        val resolvedId = selId ?: s.activeCourseId.takeIf { id -> courseList.any { it.id == id } }
            ?: courseList.firstOrNull()?.id ?: 1L
        val courseTerms = terms.filter { it.courseId == resolvedId }
        val generalId = courseList.firstOrNull()?.id
        val generalTerms = if (generalId != null && generalId != resolvedId) {
            terms.filter { it.courseId == generalId }
        } else emptyList()
        KeytermBudgeter.selectBudget(courseTerms, generalTerms, s.deepgramModel)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        KeytermBudgetStats(emptyList(), 0, 0, 0, KeytermBudgeter.NOVA3_TOKEN_BUDGET, true)
    )

    private val _historyQuery = MutableStateFlow("")
    val historyQuery: StateFlow<String> = _historyQuery.asStateFlow()

    val historySessions: StateFlow<List<LectureSessionEntity>> = _historyQuery
        .flatMapLatest { q ->
            if (q.isBlank()) db.lectureSessionDao().observeAll()
            else db.lectureSessionDao().searchSessions(q.trim())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // One-shot test & AI task states
    private val _deepgramTestResult = MutableStateFlow<String?>(null)
    val deepgramTestResult: StateFlow<String?> = _deepgramTestResult.asStateFlow()

    private val _deepgramTesting = MutableStateFlow(false)
    val deepgramTesting: StateFlow<Boolean> = _deepgramTesting.asStateFlow()

    private val _llmTestResult = MutableStateFlow<String?>(null)
    val llmTestResult: StateFlow<String?> = _llmTestResult.asStateFlow()

    private val _llmTesting = MutableStateFlow(false)
    val llmTesting: StateFlow<Boolean> = _llmTesting.asStateFlow()

    private val _mlKitDownloaded = MutableStateFlow(false)
    val mlKitDownloaded: StateFlow<Boolean> = _mlKitDownloaded.asStateFlow()

    private val _mlKitDownloading = MutableStateFlow(false)
    val mlKitDownloading: StateFlow<Boolean> = _mlKitDownloading.asStateFlow()

    private val _mlKitStatus = MutableStateFlow<String?>(null)
    val mlKitStatus: StateFlow<String?> = _mlKitStatus.asStateFlow()

    private val _extractingTerms = MutableStateFlow(false)
    val extractingTerms: StateFlow<Boolean> = _extractingTerms.asStateFlow()

    private val _summaryGenerating = MutableStateFlow(false)
    val summaryGenerating: StateFlow<Boolean> = _summaryGenerating.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    init {
        refreshMlKitStatus()
    }

    fun clearToast() {
        _toastMessage.value = null
    }

    fun emitToast(msg: String) {
        _toastMessage.value = msg
    }

    fun selectActiveCourse(courseId: Long) {
        viewModelScope.launch {
            prefs.updateActiveCourseId(courseId)
        }
    }

    fun selectGlossaryCourse(courseId: Long) {
        _selectedGlossaryCourseId.value = courseId
    }

    fun setHistoryQuery(q: String) {
        _historyQuery.value = q
    }

    fun startLecture(courseId: Long) {
        LectureTranslationService.start(app, courseId)
    }

    fun pauseLecture() {
        LectureTranslationService.sendAction(app, LectureTranslationService.ACTION_PAUSE)
    }

    fun resumeLecture() {
        LectureTranslationService.sendAction(app, LectureTranslationService.ACTION_RESUME)
    }

    fun stopLecture() {
        LectureTranslationService.sendAction(app, LectureTranslationService.ACTION_STOP)
    }

    fun starLatest() {
        LectureTranslationService.sendAction(app, LectureTranslationService.ACTION_STAR_LATEST)
    }

    fun toggleStar(segment: TranscriptSegmentEntity) {
        viewModelScope.launch {
            db.transcriptSegmentDao().updateStar(segment.id, !segment.isStarred)
        }
    }

    fun updateNote(segmentId: Long, note: String) {
        viewModelScope.launch {
            db.transcriptSegmentDao().updateNote(segmentId, note.trim())
        }
    }

    fun retranslateSegment(segment: TranscriptSegmentEntity, courseId: Long, courseName: String) {
        viewModelScope.launch {
            val courseTerms = db.termDao().getByCourse(courseId)
            val generalId = courses.value.firstOrNull()?.id
            val generalTerms = if (generalId != null && generalId != courseId) {
                db.termDao().getByCourse(generalId)
            } else emptyList()
            val glossary = (courseTerms + generalTerms).distinctBy { it.englishTerm.lowercase() }
            val matched = GlossaryMatcher.match(segment.englishText, glossary)
            val sessionSegs = db.transcriptSegmentDao().getBySession(segment.sessionId)
            val idx = sessionSegs.indexOfFirst { it.id == segment.id }
            val ctx = if (idx > 0) {
                sessionSegs.subList(maxOf(0, idx - 3), idx)
                    .filter { it.chineseText.isNotBlank() && it.chineseText != "翻译中…" }
                    .map { BilingualTurn(it.englishText, it.chineseText) }
            } else emptyList()

            val outcome = app.translationCoordinator.translateSegment(
                englishText = segment.englishText,
                courseName = courseName,
                matchedTerms = matched.matchedTerms,
                recentContext = ctx,
                settings = settings.value
            )
            db.transcriptSegmentDao().updateTranslation(
                id = segment.id,
                chineseText = outcome.chineseText,
                engine = outcome.engineLabel,
                matchedTermsJson = GlossaryMatcher.encodeMatchedTerms(matched.matchedTerms)
            )
            _toastMessage.value = "已重新翻译（${outcome.engineLabel}）"
        }
    }

    // Glossary CRUD
    fun addCourse(name: String, domain: String, description: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            val id = db.courseDao().insert(
                CourseEntity(
                    name = name.trim(),
                    domain = domain.trim().ifEmpty { "EE & EV" },
                    description = description.trim()
                )
            )
            _selectedGlossaryCourseId.value = id
            _toastMessage.value = "已创建课程：$name"
        }
    }

    fun addOrUpdateTerm(term: TermEntity) {
        viewModelScope.launch {
            if (term.id == 0L) {
                db.termDao().insert(term.copy(englishTerm = term.englishTerm.trim(), chineseTranslation = term.chineseTranslation.trim()))
            } else {
                db.termDao().update(term.copy(englishTerm = term.englishTerm.trim(), chineseTranslation = term.chineseTranslation.trim()))
            }
            _toastMessage.value = "已保存术语：${term.englishTerm}"
        }
    }

    fun deleteTerm(term: TermEntity) {
        viewModelScope.launch {
            db.termDao().delete(term)
        }
    }

    fun importCsvTerms(courseId: Long, rawText: String) {
        viewModelScope.launch {
            val lines = rawText.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }
            val batch = mutableListOf<TermEntity>()
            for (line in lines) {
                val parts = line.split(',', '，', '\t', '=').map { it.trim() }.filter { it.isNotEmpty() }
                if (parts.size >= 2) {
                    batch.add(
                        TermEntity(
                            courseId = courseId,
                            englishTerm = parts[0],
                            chineseTranslation = parts[1],
                            keepEnglish = true,
                            boostInAsr = true,
                            notes = parts.getOrNull(2).orEmpty()
                        )
                    )
                }
            }
            if (batch.isEmpty()) {
                _toastMessage.value = "未识别到有效术语行（格式：英文,中文）"
                return@launch
            }
            db.termDao().insertAll(batch)
            _toastMessage.value = "已导入 ${batch.size} 条术语（自动跳过重复项）"
        }
    }

    fun extractTermsFromSlides(
        courseId: Long,
        courseName: String,
        slideText: String,
        onResult: (Result<List<ExtractedTermCandidate>>) -> Unit
    ) {
        viewModelScope.launch {
            _extractingTerms.value = true
            val s = settings.value
            val result = app.translationCoordinator.llmTranslator.extractTermsFromSlideText(
                slideText = slideText,
                courseName = courseName,
                baseUrl = s.llmBaseUrl,
                apiKey = s.llmApiKey,
                model = s.llmModel
            )
            _extractingTerms.value = false
            onResult(result)
        }
    }

    fun addExtractedTerms(courseId: Long, candidates: List<ExtractedTermCandidate>) {
        viewModelScope.launch {
            val entities = candidates.map {
                TermEntity(
                    courseId = courseId,
                    englishTerm = it.english.trim(),
                    chineseTranslation = it.chinese.trim(),
                    keepEnglish = it.keepEnglish,
                    boostInAsr = true,
                    notes = it.notes.trim()
                )
            }
            db.termDao().insertAll(entities)
            _toastMessage.value = "已添加 ${entities.size} 个 AI 提取术语"
        }
    }

    // History & Session detail
    fun observeSession(sessionId: Long): Flow<LectureSessionEntity?> =
        db.lectureSessionDao().observeById(sessionId)

    fun observeSessionSegments(sessionId: Long): Flow<List<TranscriptSegmentEntity>> =
        db.transcriptSegmentDao().observeBySession(sessionId)

    fun updateSessionTitle(sessionId: Long, title: String) {
        viewModelScope.launch {
            if (title.isNotBlank()) db.lectureSessionDao().updateTitle(sessionId, title.trim())
        }
    }

    fun deleteSession(sessionId: Long) {
        viewModelScope.launch {
            db.lectureSessionDao().deleteById(sessionId)
            _toastMessage.value = "已删除课程记录"
        }
    }

    fun generateSummary(session: LectureSessionEntity, segments: List<TranscriptSegmentEntity>) {
        viewModelScope.launch {
            _summaryGenerating.value = true
            val s = settings.value
            val res = app.translationCoordinator.llmTranslator.generateLectureSummary(
                courseName = session.courseName,
                sessionTitle = session.title,
                segments = segments,
                baseUrl = s.llmBaseUrl,
                apiKey = s.llmApiKey,
                model = s.llmModel
            )
            _summaryGenerating.value = false
            res.fold(
                onSuccess = { md ->
                    db.lectureSessionDao().updateSummary(session.id, md)
                    _toastMessage.value = "课后 AI 总结已生成"
                },
                onFailure = { err ->
                    _toastMessage.value = "生成总结失败：${err.message}"
                }
            )
        }
    }

    // Settings updates & tests
    fun updateDeepgram(
        apiKey: String? = null,
        model: String? = null,
        endpointingMs: Int? = null,
        utteranceEndMs: Int? = null
    ) {
        viewModelScope.launch {
            prefs.updateDeepgram(apiKey, model, endpointingMs, utteranceEndMs)
        }
    }

    fun updateTranslation(
        mode: TranslationMode? = null,
        baseUrl: String? = null,
        apiKey: String? = null,
        model: String? = null
    ) {
        viewModelScope.launch {
            prefs.updateTranslation(mode, baseUrl, apiKey, model)
        }
    }

    fun updateAudio(agcEnabled: Boolean) {
        viewModelScope.launch { prefs.updateAudio(agcEnabled) }
    }

    fun updateDisplay(
        fontSizeSp: Int? = null,
        cinemaDarkMode: Boolean? = null,
        keepScreenOn: Boolean? = null
    ) {
        viewModelScope.launch { prefs.updateDisplay(fontSizeSp, cinemaDarkMode, keepScreenOn) }
    }

    fun testDeepgramKey(apiKey: String) {
        viewModelScope.launch {
            _deepgramTesting.value = true
            _deepgramTestResult.value = null
            val res = DeepgramStreamingClient.testApiKey(apiKey)
            _deepgramTesting.value = false
            _deepgramTestResult.value = res.fold(
                onSuccess = { "✅ $it" },
                onFailure = { "❌ ${it.message}" }
            )
        }
    }

    fun testLlmTranslation(baseUrl: String, apiKey: String, model: String) {
        viewModelScope.launch {
            _llmTesting.value = true
            _llmTestResult.value = null
            val res = app.translationCoordinator.llmTranslator.testTranslation(
                baseUrl = baseUrl,
                apiKey = apiKey,
                model = model,
                glossary = allTerms.value
            )
            _llmTesting.value = false
            _llmTestResult.value = res.fold(
                onSuccess = { "✅ $it" },
                onFailure = { "❌ ${it.message}" }
            )
        }
    }

    fun refreshMlKitStatus() {
        viewModelScope.launch {
            val downloaded = app.translationCoordinator.mlKitTranslator.isModelDownloaded()
            _mlKitDownloaded.value = downloaded
            _mlKitStatus.value = if (downloaded) "已就绪（离线可用）" else "未下载（约 30MB）"
        }
    }

    fun downloadMlKitModel() {
        viewModelScope.launch {
            _mlKitDownloading.value = true
            _mlKitStatus.value = "正在下载英→中离线模型…"
            val res = app.translationCoordinator.mlKitTranslator.downloadModel()
            _mlKitDownloading.value = false
            res.fold(
                onSuccess = {
                    _mlKitDownloaded.value = true
                    _mlKitStatus.value = "✅ 下载完成（离线可用）"
                },
                onFailure = {
                    _mlKitStatus.value = "❌ 下载失败：${it.message}"
                }
            )
        }
    }
}
