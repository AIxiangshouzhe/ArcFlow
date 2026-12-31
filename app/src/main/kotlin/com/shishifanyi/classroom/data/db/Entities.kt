package com.shishifanyi.classroom.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "courses")
data class CourseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val domain: String,
    val description: String = "",
    @ColumnInfo(defaultValue = "0") val isGeneral: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "terms",
    foreignKeys = [
        ForeignKey(
            entity = CourseEntity::class,
            parentColumns = ["id"],
            childColumns = ["courseId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("courseId"), Index(value = ["courseId", "englishTerm"], unique = true)]
)
data class TermEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val courseId: Long,
    val englishTerm: String,
    val chineseTranslation: String,
    val keepEnglish: Boolean = true,
    val boostInAsr: Boolean = true,
    val notes: String = ""
)

@Entity(tableName = "folders")
data class FolderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    @ColumnInfo(defaultValue = "0") val collapsed: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "lecture_sessions",
    indices = [Index("courseId"), Index("startedAt"), Index("folderId")]
)
data class LectureSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val courseId: Long,
    val courseName: String,
    val title: String,
    @ColumnInfo(defaultValue = "NULL") val folderId: Long? = null,
    val startedAt: Long = System.currentTimeMillis(),
    val endedAt: Long? = null,
    val durationSec: Long = 0,
    val segmentCount: Int = 0,
    val summaryMarkdown: String = ""
)

@Entity(
    tableName = "transcript_segments",
    foreignKeys = [
        ForeignKey(
            entity = LectureSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("sessionId"), Index(value = ["sessionId", "seqIndex"])]
)
data class TranscriptSegmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val seqIndex: Int,
    val startOffsetMs: Long,
    val englishText: String,
    val chineseText: String = "",
    val matchedTermsJson: String = "[]",
    val isStarred: Boolean = false,
    val userNote: String = "",
    val translationEngine: String = "",
    val createdAt: Long = System.currentTimeMillis()
)
