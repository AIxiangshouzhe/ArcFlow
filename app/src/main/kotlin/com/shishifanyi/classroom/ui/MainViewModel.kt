package com.shishifanyi.classroom.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.shishifanyi.classroom.VoltCaptionApp
import com.shishifanyi.classroom.asr.DeepgramStreamingClient
import com.shishifanyi.classroom.asr.KeytermBudgetStats
import com.shishifanyi.classroom.asr.KeytermBudgeter
import com.shishifanyi.classroom.data.backup.BackupManager
import com.shishifanyi.classroom.data.backup.BackupStats
import com.shishifanyi.classroom.data.db.CourseEntity
import com.shishifanyi.classroom.data.db.FolderEntity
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar

object SessionDateGrouping {
    fun labelFor(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val startToday = cal.timeInMillis
        val startYesterday = startToday - 86_400_000L
        val startWeek = startToday - 6L * 86_400_000L
        return when {
            timestampMs >= startToday -> "今天"
            timestampMs >= startYesterday -> "昨天"
            timestampMs >= startWeek -> "近 7 天"
            else -> "更早"
        }
    }

    fun groupSessions(
        sessions: List<LectureSessionEntity>,
        nowMs: Long = System.currentTimeMillis()
    ): List<Pair<String, List<LectureSessionEntity>>> {
        val map = LinkedHashMap<String, MutableList<LectureSessionEntity>>()
        for (s in sessions) {
            val label = labelFor(s.startedAt, nowMs)
            map.getOrPut(label) { mutableListOf() }.add(s)
        }
        return map.entries.map { it.key to it.value }
    }
}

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

    val folders: StateFlow<List<FolderEntity>> = db.folderDao().observeAll().stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val allTerms: StateFlow<List<TermEntity>> = db.termDao().observeAll().stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    private val _activeFolderId = MutableStateFlow<Long?>(null)
    val activeFolderId: StateFlow<Long?> = _activeFolderId.asStateFlow()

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
        val generalId = courseList.firstOrNull { it.isGeneral }?.id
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

    val allSessions: StateFlow<List<LectureSessionEntity>> = db.lectureSessionDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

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

    private val _backupLlmTestResult = MutableStateFlow<String?>(null)
    val backupLlmTestResult: StateFlow<String?> = _backupLlmTestResult.asStateFlow()

    private val _backupLlmTesting = MutableStateFlow(false)
    val backupLlmTesting: StateFlow<Boolean> = _backupLlmTesting.asStateFlow()

    private val _polishingProgress = MutableStateFlow<String?>(null)
    val polishingProgress: StateFlow<String?> = _polishingProgress.asStateFlow()
    private val _polishingSessionId = MutableStateFlow<Long?>(null)
    val polishingSessionId: StateFlow<Long?> = _polishingSessionId.asStateFlow()

    private val _extractingTerms = MutableStateFlow(false)
    val extractingTerms: StateFlow<Boolean> = _extractingTerms.asStateFlow()

    private val _summaryGenerating = MutableStateFlow(false)
    val summaryGenerating: StateFlow<Boolean> = _summaryGenerating.asStateFlow()
    private val _summaryGeneratingSessionId = MutableStateFlow<Long?>(null)
    val summaryGeneratingSessionId: StateFlow<Long?> = _summaryGeneratingSessionId.asStateFlow()

    private val _aiTitlingSessionId = MutableStateFlow<Long?>(null)
    val aiTitlingSessionId: StateFlow<Long?> = _aiTitlingSessionId.asStateFlow()

    private val _backupBusy = MutableStateFlow(false)
    val backupBusy: StateFlow<Boolean> = _backupBusy.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    fun clearToast() {
        _toastMessage.value = null
    }

    fun emitToast(msg: String) {
        _toastMessage.value = msg
    }

    suspend fun loadCurrentSettings(): AppSettings = prefs.settingsFlow.first()

    fun selectActiveCourse(courseId: Long) {
        _selectedGlossaryCourseId.value = courseId
        viewModelScope.launch { prefs.updateActiveCourseId(courseId) }
    }

    fun selectGlossaryCourse(courseId: Long) {
        _selectedGlossaryCourseId.value = courseId
    }

    fun selectActiveFolder(folderId: Long?) {
        if (liveState.value.isRunning) {
            _toastMessage.value = "请先结束当前录制再切换文件夹"
            return
        }
        _activeFolderId.value = folderId
        if (liveState.value.segments.isNotEmpty()) {
            SessionController.clearIdleSession()
        }
    }

    fun clearLiveCanvas() {
        if (!liveState.value.isRunning) {
            _activeFolderId.value = null
            SessionController.clearIdleSession()
        }
    }

    fun setHistoryQuery(q: String) {
        _historyQuery.value = q
    }

    fun startLecture(courseId: Long, folderId: Long? = _activeFolderId.value) {
        LectureTranslationService.start(app, courseId, folderId)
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

    // Folder CRUD
    fun createFolder(name: String, selectAfterCreate: Boolean = true, onCreated: ((Long) -> Unit)? = null) {
        val clean = name.trim()
        if (clean.isEmpty()) {
            _toastMessage.value = "请输入文件夹名称"
            return
        }
        viewModelScope.launch {
            val id = db.folderDao().insert(FolderEntity(name = clean))
            if (selectAfterCreate && !liveState.value.isRunning) {
                _activeFolderId.value = id
            }
            onCreated?.invoke(id)
            _toastMessage.value = "已创建「$clean」"
        }
    }

    fun renameFolder(folderId: Long, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            db.folderDao().updateName(folderId, clean)
        }
    }

    fun toggleFolderCollapsed(folder: FolderEntity) {
        viewModelScope.launch {
            db.folderDao().updateCollapsed(folder.id, !folder.collapsed)
        }
    }

    fun expandFolder(folderId: Long) {
        viewModelScope.launch {
            db.folderDao().updateCollapsed(folderId, false)
        }
    }

    fun deleteFolder(folder: FolderEntity) {
        viewModelScope.launch {
            db.withTransaction {
                db.lectureSessionDao().clearFolderFromSessions(folder.id)
                db.folderDao().deleteById(folder.id)
            }
            if (_activeFolderId.value == folder.id) {
                _activeFolderId.value = null
            }
            _toastMessage.value = "已删除文件夹「${folder.name}」"
        }
    }

    fun moveSessionToFolder(sessionId: Long, folderId: Long?, folderName: String? = null) {
        viewModelScope.launch {
            db.lectureSessionDao().updateFolder(sessionId, folderId)
            if (folderId != null) {
                db.folderDao().updateCollapsed(folderId, false)
            }
            _toastMessage.value = if (folderId == null) "已移出文件夹" else "已移至「${folderName ?: "文件夹"}」"
        }
    }

    fun changeSessionCourse(sessionId: Long, course: CourseEntity) {
        viewModelScope.launch {
            db.lectureSessionDao().updateCourse(sessionId, course.id, course.name)
            _toastMessage.value = "已切换至「${course.name}」"
        }
    }

    fun updateSessionSummary(sessionId: Long, markdown: String) {
        viewModelScope.launch {
            db.lectureSessionDao().updateSummary(sessionId, markdown.trim())
            _toastMessage.value = "总结已保存"
        }
    }

    suspend fun getSessionSegmentsOnce(sessionId: Long): List<TranscriptSegmentEntity> =
        db.transcriptSegmentDao().getBySession(sessionId)

    fun manualAiTitleSession(session: LectureSessionEntity) {
        if (_aiTitlingSessionId.value != null) {
            _toastMessage.value = "已有标题生成任务进行中"
            return
        }
        if (!settings.value.hasAnyLlmKey()) {
            _toastMessage.value = "请先在「设置」中配置 LLM API Key"
            return
        }
        viewModelScope.launch {
            _aiTitlingSessionId.value = session.id
            try {
                val segs = db.transcriptSegmentDao().getBySession(session.id)
                if (segs.isEmpty()) {
                    _toastMessage.value = "本节暂无转写内容"
                    return@launch
                }
                _toastMessage.value = "正在生成标题…"
                val res = runWithLlmFailover { baseUrl, apiKey, model ->
                    app.translationCoordinator.llmTranslator.generateLectureTitle(
                        courseName = session.courseName,
                        segments = segs,
                        baseUrl = baseUrl,
                        apiKey = apiKey,
                        model = model
                    )
                }
                res.fold(
                    onSuccess = { aiTitle ->
                        db.lectureSessionDao().updateTitle(session.id, aiTitle)
                        _toastMessage.value = "已命名：$aiTitle"
                    },
                    onFailure = { err ->
                        _toastMessage.value = "命名失败：${err.message}"
                    }
                )
            } finally {
                _aiTitlingSessionId.value = null
            }
        }
    }

    // Backup Export / Import (compatible with Web UI `arcflow-backup` v2)
    suspend fun buildBackupJson(): Result<Pair<String, BackupStats>> {
        _backupBusy.value = true
        return try {
            val currentSettings = loadCurrentSettings()
            Result.success(BackupManager.exportBackupJson(db, currentSettings))
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            _backupBusy.value = false
        }
    }

    fun importBackupJson(rawJson: String, onSuccess: ((BackupStats) -> Unit)? = null) {
        if (liveState.value.isRunning || liveState.value.isStarting || liveState.value.isStopping) {
            _toastMessage.value = "请先结束当前录制再导入备份"
            return
        }
        if (_backupBusy.value) return
        viewModelScope.launch {
            _backupBusy.value = true
            try {
                val stats = BackupManager.importBackupJson(db, prefs, rawJson)
                _activeFolderId.value = null
                _selectedGlossaryCourseId.value = null
                SessionController.clearIdleSession()
                _toastMessage.value = "已恢复 ${stats.sessions} 堂课 · ${stats.terms} 条术语"
                onSuccess?.invoke(stats)
            } catch (t: Throwable) {
                _toastMessage.value = "导入失败：${t.message ?: "文件无效"}"
            } finally {
                _backupBusy.value = false
            }
        }
    }

    private suspend fun buildCourseGlossary(courseId: Long): List<TermEntity> {
        val courseTerms = db.termDao().getByCourse(courseId)
        val generalId = courses.value.firstOrNull { it.isGeneral }?.id
        val generalTerms = if (generalId != null && generalId != courseId) {
            db.termDao().getByCourse(generalId)
        } else emptyList()
        return (courseTerms + generalTerms).distinctBy { it.englishTerm.lowercase() }
    }

    fun retranslateSegment(segment: TranscriptSegmentEntity, courseId: Long, courseName: String) {
        viewModelScope.launch {
            val glossary = buildCourseGlossary(courseId)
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
            _toastMessage.value = "已重译 · ${outcome.engineLabel}"
        }
    }

    fun batchPolishSession(session: LectureSessionEntity, onlyDegraded: Boolean) {
        if (_polishingProgress.value != null) return
        val s = settings.value
        if (!s.hasAnyLlmKey()) {
            _toastMessage.value = "请先在「设置」中填写主力或备用 LLM API Key"
            return
        }
        viewModelScope.launch {
            var succeeded = 0
            var total = 0
            try {
                val allSegs = db.transcriptSegmentDao().getBySession(session.id)
                val targets = if (onlyDegraded) {
                    allSegs.filter { GlossaryMatcher.isDegradedSegment(it) }
                } else allSegs

                if (targets.isEmpty()) {
                    _toastMessage.value = "本课所有句子均已完成 AI 精译"
                    return@launch
                }

                total = targets.size
                _polishingSessionId.value = session.id
                val glossary = buildCourseGlossary(session.courseId)
                val polishSettings = s.copy(translationMode = TranslationMode.LLM_ONLY)
                val updatedMap = allSegs.associateBy { it.id }.toMutableMap()

                for ((i, seg) in targets.withIndex()) {
                    if (db.lectureSessionDao().getById(session.id) == null) break
                    _polishingProgress.value = "${i + 1}/${targets.size}"
                    val pos = allSegs.indexOfFirst { it.id == seg.id }
                    val ctx = if (pos > 0) {
                        allSegs.subList(maxOf(0, pos - 3), pos)
                            .mapNotNull { updatedMap[it.id] }
                            .filter { it.chineseText.isNotBlank() && it.chineseText != "翻译中…" }
                            .map { BilingualTurn(it.englishText, it.chineseText) }
                    } else emptyList()

                    val matched = GlossaryMatcher.match(seg.englishText, glossary)
                    val outcome = app.translationCoordinator.translateSegment(
                        englishText = seg.englishText,
                        courseName = session.courseName,
                        matchedTerms = matched.matchedTerms,
                        recentContext = ctx,
                        settings = polishSettings
                    )
                    if (!outcome.isFallbackOrError) {
                        succeeded++
                        val jsonRefs = GlossaryMatcher.encodeMatchedTerms(matched.matchedTerms)
                        db.transcriptSegmentDao().updateTranslation(
                            id = seg.id,
                            chineseText = outcome.chineseText,
                            engine = outcome.engineLabel,
                            matchedTermsJson = jsonRefs
                        )
                        updatedMap[seg.id] = seg.copy(
                            chineseText = outcome.chineseText,
                            translationEngine = outcome.engineLabel,
                            matchedTermsJson = jsonRefs
                        )
                    }
                }
                _toastMessage.value = "已精译 $succeeded/$total 句"
            } finally {
                _polishingProgress.value = null
                _polishingSessionId.value = null
            }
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
            _toastMessage.value = "已创建 $name"
        }
    }

    private suspend fun <T> runWithLlmFailover(
        block: suspend (baseUrl: String, apiKey: String, model: String) -> Result<T>
    ): Result<T> {
        val s = settings.value
        var lastFailure: Throwable? = null
        if (s.llmApiKey.isNotBlank()) {
            val primary = block(s.llmBaseUrl, s.llmApiKey, s.llmModel)
            if (primary.isSuccess) return primary
            lastFailure = primary.exceptionOrNull()
        }
        if (s.backupLlmEnabled && s.backupLlmApiKey.isNotBlank()) {
            val backup = block(s.backupLlmBaseUrl, s.backupLlmApiKey, s.backupLlmModel)
            if (backup.isSuccess) return backup
            lastFailure = backup.exceptionOrNull() ?: lastFailure
        }
        return Result.failure(lastFailure ?: IllegalStateException("请先在设置中填写主力或备用 LLM API Key"))
    }

    fun deleteCourse(course: CourseEntity) {
        if (liveState.value.isRunning && liveState.value.courseId == course.id) {
            _toastMessage.value = "请先结束当前录制"
            return
        }
        if (courses.value.size <= 1) {
            _toastMessage.value = "至少保留一个课程"
            return
        }
        viewModelScope.launch {
            if (db.courseDao().count() <= 1) {
                _toastMessage.value = "至少保留一个课程"
                return@launch
            }
            val fallback = courses.value.firstOrNull { it.id != course.id }
            db.courseDao().delete(course)
            _selectedGlossaryCourseId.value = fallback?.id
            if (settings.value.activeCourseId == course.id && fallback != null) {
                prefs.updateActiveCourseId(fallback.id)
            }
            _toastMessage.value = "已删除 ${course.name}"
        }
    }

    fun addOrUpdateTerm(term: TermEntity) {
        val cleanEn = term.englishTerm.trim()
        val cleanZh = term.chineseTranslation.trim()
        if (cleanEn.isEmpty() || cleanZh.isEmpty()) return
        viewModelScope.launch {
            if (term.id == 0L) {
                val insertedId = db.termDao().insert(
                    term.copy(
                        englishTerm = cleanEn,
                        chineseTranslation = cleanZh
                    )
                )
                _toastMessage.value = if (insertedId == -1L) {
                    "该课程已存在相同术语：$cleanEn"
                } else {
                    "已保存 $cleanEn"
                }
            } else {
                try {
                    db.termDao().update(
                        term.copy(
                            englishTerm = cleanEn,
                            chineseTranslation = cleanZh
                        )
                    )
                    _toastMessage.value = "已保存 $cleanEn"
                } catch (_: android.database.sqlite.SQLiteConstraintException) {
                    _toastMessage.value = "该课程已存在相同英文术语：$cleanEn"
                }
            }
        }
    }

    fun deleteTerm(term: TermEntity) {
        viewModelScope.launch { db.termDao().delete(term) }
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
                _toastMessage.value = "未识别到有效内容"
                return@launch
            }
            val inserted = db.termDao().insertAll(batch).count { it != -1L }
            _toastMessage.value = "已导入 $inserted 条"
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
            val result = try {
                runWithLlmFailover { baseUrl, apiKey, model ->
                    app.translationCoordinator.llmTranslator.extractTermsFromSlideText(
                        slideText = slideText,
                        courseName = courseName,
                        baseUrl = baseUrl,
                        apiKey = apiKey,
                        model = model
                    )
                }
            } finally {
                _extractingTerms.value = false
            }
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
            val added = db.termDao().insertAll(entities).count { it != -1L }
            _toastMessage.value = "已添加 $added 条"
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
        val live = liveState.value
        if (live.sessionId == sessionId && (live.isRunning || live.isStarting || live.isStopping)) {
            _toastMessage.value = "请先结束当前录制再删除"
            return
        }
        viewModelScope.launch {
            db.lectureSessionDao().deleteById(sessionId)
            if (liveState.value.sessionId == sessionId && !liveState.value.isRunning) {
                SessionController.clearIdleSession()
            }
            _toastMessage.value = "已删除"
        }
    }

    fun generateSummary(session: LectureSessionEntity, segments: List<TranscriptSegmentEntity>) {
        if (_summaryGenerating.value) {
            _toastMessage.value = "已有总结正在生成中，请稍候"
            return
        }
        viewModelScope.launch {
            _summaryGenerating.value = true
            _summaryGeneratingSessionId.value = session.id
            val res = try {
                runWithLlmFailover { baseUrl, apiKey, model ->
                    app.translationCoordinator.llmTranslator.generateLectureSummary(
                        courseName = session.courseName,
                        sessionTitle = session.title,
                        segments = segments,
                        baseUrl = baseUrl,
                        apiKey = apiKey,
                        model = model
                    )
                }
            } finally {
                _summaryGenerating.value = false
                _summaryGeneratingSessionId.value = null
            }
            res.fold(
                onSuccess = { md ->
                    if (db.lectureSessionDao().getById(session.id) != null) {
                        db.lectureSessionDao().updateSummary(session.id, md)
                        _toastMessage.value = "AI 总结已生成"
                    }
                },
                onFailure = { err ->
                    _toastMessage.value = "生成失败：${err.message}"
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

    fun updateBackupTranslation(
        enabled: Boolean? = null,
        baseUrl: String? = null,
        apiKey: String? = null,
        model: String? = null
    ) {
        viewModelScope.launch {
            prefs.updateBackupTranslation(enabled, baseUrl, apiKey, model)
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
            val res = try {
                DeepgramStreamingClient.testApiKey(apiKey)
            } finally {
                _deepgramTesting.value = false
            }
            _deepgramTestResult.value = res.fold(
                onSuccess = { "验证通过 · $it" },
                onFailure = { "连接失败 · ${it.message}" }
            )
        }
    }

    fun testLlmTranslation(baseUrl: String, apiKey: String, model: String) {
        viewModelScope.launch {
            _llmTesting.value = true
            _llmTestResult.value = null
            val res = try {
                app.translationCoordinator.llmTranslator.testTranslation(
                    baseUrl = baseUrl,
                    apiKey = apiKey,
                    model = model,
                    glossary = allTerms.value
                )
            } finally {
                _llmTesting.value = false
            }
            _llmTestResult.value = res.fold(
                onSuccess = { "验证通过\n$it" },
                onFailure = { "请求失败 · ${it.message}" }
            )
        }
    }

    fun testBackupLlmTranslation(baseUrl: String, apiKey: String, model: String) {
        viewModelScope.launch {
            _backupLlmTesting.value = true
            _backupLlmTestResult.value = null
            val res = try {
                app.translationCoordinator.llmTranslator.testTranslation(
                    baseUrl = baseUrl,
                    apiKey = apiKey,
                    model = model,
                    glossary = allTerms.value
                )
            } finally {
                _backupLlmTesting.value = false
            }
            _backupLlmTestResult.value = res.fold(
                onSuccess = { "备用线路验证通过\n$it" },
                onFailure = { "备用线路失败 · ${it.message}" }
            )
        }
    }
}
