package com.shishifanyi.classroom.data.backup

import androidx.room.withTransaction
import com.shishifanyi.classroom.data.db.AppDatabase
import com.shishifanyi.classroom.data.db.CourseEntity
import com.shishifanyi.classroom.data.db.FolderEntity
import com.shishifanyi.classroom.data.db.LectureSessionEntity
import com.shishifanyi.classroom.data.db.TermEntity
import com.shishifanyi.classroom.data.db.TranscriptSegmentEntity
import com.shishifanyi.classroom.data.prefs.AppSettings
import com.shishifanyi.classroom.data.prefs.LLM_PRESETS
import com.shishifanyi.classroom.data.prefs.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@Serializable
data class BackupCourse(
    val id: Long = 0,
    val name: String,
    val domain: String = "EE & EV",
    val description: String = "",
    val isGeneral: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Serializable
data class BackupTerm(
    val id: Long = 0,
    val courseId: Long,
    val englishTerm: String,
    val chineseTranslation: String,
    val keepEnglish: Boolean = true,
    val boostInAsr: Boolean = true,
    val notes: String = ""
)

@Serializable
data class BackupFolder(
    val id: Long = 0,
    val name: String,
    val collapsed: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Serializable
data class BackupSession(
    val id: Long = 0,
    val courseId: Long,
    val courseName: String = "",
    val title: String,
    val folderId: Long? = null,
    val startedAt: Long = System.currentTimeMillis(),
    val endedAt: Long? = null,
    val durationSec: Long = 0,
    val segmentCount: Int = 0,
    val summaryMarkdown: String = ""
)

@Serializable
data class BackupSegment(
    val id: Long = 0,
    val sessionId: Long,
    val seqIndex: Int = 0,
    val startOffsetMs: Long = 0,
    val englishText: String,
    val chineseText: String = "",
    val matchedTermsJson: String = "[]",
    val isStarred: Boolean = false,
    val userNote: String = "",
    val translationEngine: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Serializable
data class BackupData(
    val courses: List<BackupCourse>,
    val terms: List<BackupTerm> = emptyList(),
    val folders: List<BackupFolder> = emptyList(),
    val sessions: List<BackupSession> = emptyList(),
    val segments: List<BackupSegment> = emptyList()
)

@Serializable
data class BackupPreferences(
    val deepgramModel: String? = null,
    val endpointingMs: Int? = null,
    val utteranceEndMs: Int? = null,
    val translationMode: String? = null,
    val llmBaseUrl: String? = null,
    val llmModel: String? = null,
    val backupLlmEnabled: Boolean? = null,
    val backupLlmBaseUrl: String? = null,
    val backupLlmModel: String? = null,
    val activeCourseId: Long? = null,
    val agcEnabled: Boolean? = null,
    val fontSizePx: Int? = null,
    val darkMode: Boolean? = null,
    val keepScreenOn: Boolean? = null
)

@Serializable
data class ArcFlowBackupPayload(
    val schema: String = BackupManager.SCHEMA_ID,
    val version: Int = BackupManager.SCHEMA_VERSION,
    val exportedAt: String = "",
    val data: BackupData,
    val preferences: BackupPreferences? = null
)

data class BackupStats(
    val courses: Int,
    val terms: Int,
    val folders: Int,
    val sessions: Int,
    val segments: Int
)

/**
 * Cross-platform compatible local backup serializer/restorer matching Web/PWA `arcflow-backup` v2 schema.
 * Never exports or overwrites API keys.
 */
object BackupManager {
    const val SCHEMA_ID = "arcflow-backup"
    const val SCHEMA_VERSION = 2
    private const val MAX_IMPORT_ENTITY_ID = 1_000_000_000L

    private val TRUSTED_PRESET_BASE_URLS: Set<String> = LLM_PRESETS
        .map { it.baseUrl.trim().trimEnd('/').lowercase(Locale.ROOT) }
        .filter { it.isNotEmpty() }
        .toSet()

    internal fun filterTrustedBackupBaseUrl(raw: String?): String? {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val normalized = trimmed.trimEnd('/').lowercase(Locale.ROOT)
        return if (normalized in TRUSTED_PRESET_BASE_URLS) trimmed else null
    }

    internal class SafeIdAllocator {
        private var nextId = 1L
        private val used = mutableSetOf<Long>()

        fun allocate(rawId: Long): Long {
            val id = if (rawId in 1L..MAX_IMPORT_ENTITY_ID && rawId !in used) {
                rawId
            } else {
                while (nextId in used) nextId++
                nextId++
            }
            used.add(id)
            return id
        }
    }

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = true
        coerceInputValues = true
    }

    fun buildPayload(
        courses: List<CourseEntity>,
        terms: List<TermEntity>,
        folders: List<FolderEntity>,
        sessions: List<LectureSessionEntity>,
        segments: List<TranscriptSegmentEntity>,
        settings: AppSettings
    ): ArcFlowBackupPayload {
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date())

        return ArcFlowBackupPayload(
            schema = SCHEMA_ID,
            version = SCHEMA_VERSION,
            exportedAt = iso,
            data = BackupData(
                courses = courses.map {
                    BackupCourse(
                        id = it.id,
                        name = it.name,
                        domain = it.domain,
                        description = it.description,
                        isGeneral = it.isGeneral,
                        createdAt = it.createdAt
                    )
                },
                terms = terms.map {
                    BackupTerm(
                        id = it.id,
                        courseId = it.courseId,
                        englishTerm = it.englishTerm,
                        chineseTranslation = it.chineseTranslation,
                        keepEnglish = it.keepEnglish,
                        boostInAsr = it.boostInAsr,
                        notes = it.notes
                    )
                },
                folders = folders.map {
                    BackupFolder(
                        id = it.id,
                        name = it.name,
                        collapsed = it.collapsed,
                        createdAt = it.createdAt
                    )
                },
                sessions = sessions.map {
                    BackupSession(
                        id = it.id,
                        courseId = it.courseId,
                        courseName = it.courseName,
                        title = it.title,
                        folderId = it.folderId,
                        startedAt = it.startedAt,
                        endedAt = it.endedAt,
                        durationSec = it.durationSec,
                        segmentCount = it.segmentCount,
                        summaryMarkdown = it.summaryMarkdown
                    )
                },
                segments = segments.map {
                    BackupSegment(
                        id = it.id,
                        sessionId = it.sessionId,
                        seqIndex = it.seqIndex,
                        startOffsetMs = it.startOffsetMs,
                        englishText = it.englishText,
                        chineseText = it.chineseText,
                        matchedTermsJson = it.matchedTermsJson,
                        isStarred = it.isStarred,
                        userNote = it.userNote,
                        translationEngine = it.translationEngine,
                        createdAt = it.createdAt
                    )
                }
            ),
            preferences = BackupPreferences(
                deepgramModel = settings.deepgramModel,
                endpointingMs = settings.endpointingMs,
                utteranceEndMs = settings.utteranceEndMs,
                translationMode = settings.translationMode.name,
                llmBaseUrl = settings.llmBaseUrl,
                llmModel = settings.llmModel,
                backupLlmEnabled = settings.backupLlmEnabled,
                backupLlmBaseUrl = settings.backupLlmBaseUrl,
                backupLlmModel = settings.backupLlmModel,
                activeCourseId = settings.activeCourseId,
                agcEnabled = settings.agcEnabled,
                fontSizePx = settings.fontSizeSp,
                darkMode = settings.cinemaDarkMode,
                keepScreenOn = settings.keepScreenOn
            )
        )
    }

    fun encodePayload(payload: ArcFlowBackupPayload): String = json.encodeToString(payload)

    fun parseAndValidate(rawJson: String): ArcFlowBackupPayload {
        val payload = runCatching { json.decodeFromString<ArcFlowBackupPayload>(rawJson) }
            .getOrElse { throw IllegalArgumentException("备份文件 JSON 格式无效：${it.message}") }
        if (payload.schema != SCHEMA_ID) {
            throw IllegalArgumentException("不是有效的声弧备份文件")
        }
        if (payload.version !in 1..SCHEMA_VERSION) {
            throw IllegalArgumentException("不支持的备份版本：${payload.version}")
        }
        if (payload.data.courses.isEmpty()) {
            throw IllegalArgumentException("备份文件中至少需要包含一个课程")
        }
        return payload
    }

    suspend fun exportBackupJson(db: AppDatabase, settings: AppSettings): Pair<String, BackupStats> =
        withContext(Dispatchers.IO) {
            db.withTransaction {
                val courses = db.courseDao().getAll()
                val terms = db.termDao().getAll()
                val folders = db.folderDao().getAll()
                val sessions = db.lectureSessionDao().getAll()
                val segments = db.transcriptSegmentDao().getAll()
                val payload = buildPayload(courses, terms, folders, sessions, segments, settings)
                val stats = BackupStats(
                    courses = courses.size,
                    terms = terms.size,
                    folders = folders.size,
                    sessions = sessions.size,
                    segments = segments.size
                )
                encodePayload(payload) to stats
            }
        }

    suspend fun importBackupJson(
        db: AppDatabase,
        prefs: SettingsRepository,
        rawJson: String
    ): BackupStats = withContext(Dispatchers.IO) {
        val payload = parseAndValidate(rawJson)

        val courseIdAllocator = SafeIdAllocator()
        val courseIdMap = mutableMapOf<Long, Long>()
        val courseEntities = payload.data.courses
            .filter { it.name.isNotBlank() }
            .map { c ->
                val id = courseIdAllocator.allocate(c.id)
                if (c.id > 0L && c.id !in courseIdMap) courseIdMap[c.id] = id
                CourseEntity(
                    id = id,
                    name = c.name.trim(),
                    domain = c.domain.trim(),
                    description = c.description.trim(),
                    isGeneral = c.isGeneral || c.name.trim() == "EE & EV 综合通用",
                    createdAt = c.createdAt
                )
            }
        if (courseEntities.isEmpty()) {
            throw IllegalArgumentException("备份文件中至少需要包含一个有效课程")
        }

        val folderIdAllocator = SafeIdAllocator()
        val folderIdMap = mutableMapOf<Long, Long>()
        val folderEntities = payload.data.folders
            .filter { it.name.isNotBlank() }
            .map { f ->
                val id = folderIdAllocator.allocate(f.id)
                if (f.id > 0L && f.id !in folderIdMap) folderIdMap[f.id] = id
                FolderEntity(
                    id = id,
                    name = f.name.trim(),
                    collapsed = f.collapsed,
                    createdAt = f.createdAt
                )
            }

        val termIdAllocator = SafeIdAllocator()
        val termEntities = payload.data.terms
            .mapNotNull { t ->
                val cid = courseIdMap[t.courseId] ?: return@mapNotNull null
                if (t.englishTerm.isBlank() || t.chineseTranslation.isBlank()) return@mapNotNull null
                val id = termIdAllocator.allocate(t.id)
                TermEntity(
                    id = id,
                    courseId = cid,
                    englishTerm = t.englishTerm.trim(),
                    chineseTranslation = t.chineseTranslation.trim(),
                    keepEnglish = t.keepEnglish,
                    boostInAsr = t.boostInAsr,
                    notes = t.notes.trim()
                )
            }

        val sessionIdAllocator = SafeIdAllocator()
        val sessionIdMap = mutableMapOf<Long, Long>()
        val sessionEntities = payload.data.sessions.map { s ->
            val id = sessionIdAllocator.allocate(s.id)
            if (s.id > 0L && s.id !in sessionIdMap) sessionIdMap[s.id] = id
            val cid = courseIdMap[s.courseId] ?: courseEntities.first().id
            val fid = s.folderId?.let { folderIdMap[it] }
            LectureSessionEntity(
                id = id,
                courseId = cid,
                courseName = s.courseName.ifBlank { courseEntities.first { it.id == cid }.name },
                title = s.title.ifBlank { s.courseName.ifBlank { "未命名课堂" } },
                folderId = fid,
                startedAt = s.startedAt,
                endedAt = s.endedAt,
                durationSec = s.durationSec,
                segmentCount = s.segmentCount,
                summaryMarkdown = s.summaryMarkdown
            )
        }

        val segIdAllocator = SafeIdAllocator()
        val segmentEntities = payload.data.segments.mapNotNull { seg ->
            val sid = sessionIdMap[seg.sessionId] ?: return@mapNotNull null
            val id = segIdAllocator.allocate(seg.id)
            TranscriptSegmentEntity(
                id = id,
                sessionId = sid,
                seqIndex = seg.seqIndex,
                startOffsetMs = seg.startOffsetMs,
                englishText = seg.englishText,
                chineseText = seg.chineseText,
                matchedTermsJson = seg.matchedTermsJson,
                isStarred = seg.isStarred,
                userNote = seg.userNote,
                translationEngine = seg.translationEngine,
                createdAt = seg.createdAt
            )
        }

        db.withTransaction {
            db.transcriptSegmentDao().deleteAll()
            db.lectureSessionDao().deleteAll()
            db.termDao().deleteAll()
            db.folderDao().deleteAll()
            db.courseDao().deleteAll()

            db.courseDao().insertAll(courseEntities)
            if (termEntities.isNotEmpty()) db.termDao().insertAllReplace(termEntities)
            if (folderEntities.isNotEmpty()) db.folderDao().insertAll(folderEntities)
            if (sessionEntities.isNotEmpty()) db.lectureSessionDao().insertAll(sessionEntities)
            if (segmentEntities.isNotEmpty()) db.transcriptSegmentDao().insertAllReplace(segmentEntities)
        }

        payload.preferences?.let { p ->
            val resolvedCourseId = p.activeCourseId?.let { courseIdMap[it] } ?: courseEntities.first().id
            val safePrimaryUrl = filterTrustedBackupBaseUrl(p.llmBaseUrl)
            val safeBackupUrl = filterTrustedBackupBaseUrl(p.backupLlmBaseUrl)
            val existingSettings = prefs.settingsFlow.first()
            prefs.applyBackupPreferences(
                deepgramModel = p.deepgramModel,
                endpointingMs = p.endpointingMs,
                utteranceEndMs = p.utteranceEndMs,
                translationMode = p.translationMode,
                llmBaseUrl = if (existingSettings.llmApiKey.isBlank()) safePrimaryUrl else null,
                llmModel = p.llmModel,
                backupLlmEnabled = p.backupLlmEnabled,
                backupLlmBaseUrl = if (existingSettings.backupLlmApiKey.isBlank()) safeBackupUrl else null,
                backupLlmModel = p.backupLlmModel,
                activeCourseId = resolvedCourseId,
                agcEnabled = p.agcEnabled,
                fontSizeSp = p.fontSizePx,
                darkMode = p.darkMode,
                keepScreenOn = p.keepScreenOn
            )
        }

        BackupStats(
            courses = courseEntities.size,
            terms = termEntities.size,
            folders = folderEntities.size,
            sessions = sessionEntities.size,
            segments = segmentEntities.size
        )
    }

    fun suggestedBackupFileName(): String {
        val stamp = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        return "ArcFlow_backup_$stamp.json"
    }
}
