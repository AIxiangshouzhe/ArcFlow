package com.shishifanyi.classroom.data.backup

import androidx.room.withTransaction
import com.shishifanyi.classroom.data.db.AppDatabase
import com.shishifanyi.classroom.data.db.CourseEntity
import com.shishifanyi.classroom.data.db.FolderEntity
import com.shishifanyi.classroom.data.db.LectureSessionEntity
import com.shishifanyi.classroom.data.db.TermEntity
import com.shishifanyi.classroom.data.db.TranscriptSegmentEntity
import com.shishifanyi.classroom.data.prefs.AppSettings
import com.shishifanyi.classroom.data.prefs.SettingsRepository
import kotlinx.coroutines.Dispatchers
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

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = true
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
        if (payload.data.courses.isEmpty()) {
            throw IllegalArgumentException("备份文件中至少需要包含一个课程")
        }
        return payload
    }

    suspend fun exportBackupJson(db: AppDatabase, settings: AppSettings): Pair<String, BackupStats> =
        withContext(Dispatchers.IO) {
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

    suspend fun importBackupJson(
        db: AppDatabase,
        prefs: SettingsRepository,
        rawJson: String
    ): BackupStats = withContext(Dispatchers.IO) {
        val payload = parseAndValidate(rawJson)
        val validCourseIds = payload.data.courses.map { it.id }.toSet()
        val validFolderIds = payload.data.folders.map { it.id }.toSet()
        val validSessionIds = payload.data.sessions.map { it.id }.toSet()

        val courseEntities = payload.data.courses.map {
            CourseEntity(
                id = it.id,
                name = it.name,
                domain = it.domain,
                description = it.description,
                isGeneral = it.isGeneral || it.name == "EE & EV 综合通用",
                createdAt = it.createdAt
            )
        }
        val termEntities = payload.data.terms
            .filter { it.courseId in validCourseIds && it.englishTerm.isNotBlank() && it.chineseTranslation.isNotBlank() }
            .map {
                TermEntity(
                    id = it.id,
                    courseId = it.courseId,
                    englishTerm = it.englishTerm,
                    chineseTranslation = it.chineseTranslation,
                    keepEnglish = it.keepEnglish,
                    boostInAsr = it.boostInAsr,
                    notes = it.notes
                )
            }
        val folderEntities = payload.data.folders
            .filter { it.name.isNotBlank() }
            .map {
                FolderEntity(
                    id = it.id,
                    name = it.name.trim(),
                    collapsed = it.collapsed,
                    createdAt = it.createdAt
                )
            }
        val sessionEntities = payload.data.sessions.map {
            LectureSessionEntity(
                id = it.id,
                courseId = it.courseId,
                courseName = it.courseName,
                title = it.title,
                folderId = it.folderId?.takeIf { fid -> fid in validFolderIds },
                startedAt = it.startedAt,
                endedAt = it.endedAt,
                durationSec = it.durationSec,
                segmentCount = it.segmentCount,
                summaryMarkdown = it.summaryMarkdown
            )
        }
        val segmentEntities = payload.data.segments
            .filter { it.sessionId in validSessionIds }
            .map {
                TranscriptSegmentEntity(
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
            val resolvedCourseId = p.activeCourseId?.takeIf { it in validCourseIds } ?: courseEntities.first().id
            prefs.applyBackupPreferences(
                deepgramModel = p.deepgramModel,
                endpointingMs = p.endpointingMs,
                utteranceEndMs = p.utteranceEndMs,
                translationMode = p.translationMode,
                llmBaseUrl = p.llmBaseUrl,
                llmModel = p.llmModel,
                backupLlmEnabled = p.backupLlmEnabled,
                backupLlmBaseUrl = p.backupLlmBaseUrl,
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
