package com.shishifanyi.classroom.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface CourseDao {
    @Query("SELECT * FROM courses ORDER BY id ASC")
    fun observeAll(): Flow<List<CourseEntity>>

    @Query("SELECT * FROM courses ORDER BY id ASC")
    suspend fun getAll(): List<CourseEntity>

    @Query("SELECT * FROM courses WHERE id = :id")
    suspend fun getById(id: Long): CourseEntity?

    @Query("SELECT COUNT(*) FROM courses")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(course: CourseEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(courses: List<CourseEntity>)

    @Update
    suspend fun update(course: CourseEntity)

    @Delete
    suspend fun delete(course: CourseEntity)

    @Query("DELETE FROM courses")
    suspend fun deleteAll()
}

@Dao
interface TermDao {
    @Query("SELECT * FROM terms WHERE courseId = :courseId ORDER BY englishTerm COLLATE NOCASE ASC")
    fun observeByCourse(courseId: Long): Flow<List<TermEntity>>

    @Query("SELECT * FROM terms WHERE courseId = :courseId ORDER BY englishTerm COLLATE NOCASE ASC")
    suspend fun getByCourse(courseId: Long): List<TermEntity>

    @Query("SELECT * FROM terms ORDER BY englishTerm COLLATE NOCASE ASC")
    suspend fun getAll(): List<TermEntity>

    @Query("SELECT * FROM terms ORDER BY englishTerm COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<TermEntity>>

    @Query("SELECT COUNT(*) FROM terms WHERE courseId = :courseId")
    suspend fun countByCourse(courseId: Long): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(term: TermEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(terms: List<TermEntity>): List<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllReplace(terms: List<TermEntity>)

    @Update
    suspend fun update(term: TermEntity)

    @Delete
    suspend fun delete(term: TermEntity)

    @Query("DELETE FROM terms WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM terms")
    suspend fun deleteAll()
}

@Dao
interface FolderDao {
    @Query("SELECT * FROM folders ORDER BY createdAt ASC, id ASC")
    fun observeAll(): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders ORDER BY createdAt ASC, id ASC")
    suspend fun getAll(): List<FolderEntity>

    @Query("SELECT * FROM folders WHERE id = :id")
    suspend fun getById(id: Long): FolderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(folder: FolderEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(folders: List<FolderEntity>)

    @Query("UPDATE folders SET name = :name WHERE id = :id")
    suspend fun updateName(id: Long, name: String)

    @Query("UPDATE folders SET collapsed = :collapsed WHERE id = :id")
    suspend fun updateCollapsed(id: Long, collapsed: Boolean)

    @Query("DELETE FROM folders WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM folders")
    suspend fun deleteAll()
}

@Dao
interface LectureSessionDao {
    @Query("SELECT * FROM lecture_sessions ORDER BY startedAt DESC")
    fun observeAll(): Flow<List<LectureSessionEntity>>

    @Query("SELECT * FROM lecture_sessions ORDER BY startedAt DESC")
    suspend fun getAll(): List<LectureSessionEntity>

    @Query(
        """
        SELECT * FROM lecture_sessions
        WHERE title LIKE '%' || :query || '%'
           OR courseName LIKE '%' || :query || '%'
           OR summaryMarkdown LIKE '%' || :query || '%'
           OR id IN (
               SELECT DISTINCT sessionId FROM transcript_segments
               WHERE englishText LIKE '%' || :query || '%'
                  OR chineseText LIKE '%' || :query || '%'
                  OR userNote LIKE '%' || :query || '%'
           )
        ORDER BY startedAt DESC
        """
    )
    fun searchSessions(query: String): Flow<List<LectureSessionEntity>>

    @Query("SELECT * FROM lecture_sessions WHERE id = :id")
    fun observeById(id: Long): Flow<LectureSessionEntity?>

    @Query("SELECT * FROM lecture_sessions WHERE id = :id")
    suspend fun getById(id: Long): LectureSessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(session: LectureSessionEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(sessions: List<LectureSessionEntity>)

    @Update
    suspend fun update(session: LectureSessionEntity)

    @Query(
        """
        UPDATE lecture_sessions
        SET endedAt = :endedAt, durationSec = :durationSec, segmentCount = :segmentCount
        WHERE id = :id
        """
    )
    suspend fun updateProgress(id: Long, endedAt: Long?, durationSec: Long, segmentCount: Int)

    @Query(
        """
        UPDATE lecture_sessions
        SET durationSec = :durationSec, segmentCount = :segmentCount
        WHERE id = :id AND endedAt IS NULL
        """
    )
    suspend fun updateLiveProgress(id: Long, durationSec: Long, segmentCount: Int)

    @Query("UPDATE lecture_sessions SET summaryMarkdown = :summary WHERE id = :id")
    suspend fun updateSummary(id: Long, summary: String)

    @Query("UPDATE lecture_sessions SET title = :title WHERE id = :id")
    suspend fun updateTitle(id: Long, title: String)

    @Query("UPDATE lecture_sessions SET folderId = :folderId WHERE id = :id")
    suspend fun updateFolder(id: Long, folderId: Long?)

    @Query("UPDATE lecture_sessions SET courseId = :courseId, courseName = :courseName WHERE id = :id")
    suspend fun updateCourse(id: Long, courseId: Long, courseName: String)

    @Query("UPDATE lecture_sessions SET folderId = NULL WHERE folderId = :folderId")
    suspend fun clearFolderFromSessions(folderId: Long)

    @Delete
    suspend fun delete(session: LectureSessionEntity)

    @Query("DELETE FROM lecture_sessions WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM lecture_sessions")
    suspend fun deleteAll()
}

@Dao
interface TranscriptSegmentDao {
    @Query("SELECT * FROM transcript_segments WHERE sessionId = :sessionId ORDER BY seqIndex ASC, id ASC")
    fun observeBySession(sessionId: Long): Flow<List<TranscriptSegmentEntity>>

    @Query("SELECT * FROM transcript_segments WHERE sessionId = :sessionId ORDER BY seqIndex ASC, id ASC")
    suspend fun getBySession(sessionId: Long): List<TranscriptSegmentEntity>

    @Query("SELECT * FROM transcript_segments ORDER BY sessionId ASC, seqIndex ASC, id ASC")
    suspend fun getAll(): List<TranscriptSegmentEntity>

    @Query("SELECT * FROM transcript_segments WHERE id = :id")
    suspend fun getById(id: Long): TranscriptSegmentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(segment: TranscriptSegmentEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllReplace(segments: List<TranscriptSegmentEntity>)

    @Query(
        """
        UPDATE transcript_segments
        SET chineseText = :chineseText, translationEngine = :engine, matchedTermsJson = :matchedTermsJson
        WHERE id = :id
        """
    )
    suspend fun updateTranslation(id: Long, chineseText: String, engine: String, matchedTermsJson: String)

    @Query("UPDATE transcript_segments SET isStarred = :isStarred WHERE id = :id")
    suspend fun updateStar(id: Long, isStarred: Boolean)

    @Query("UPDATE transcript_segments SET userNote = :note WHERE id = :id")
    suspend fun updateNote(id: Long, note: String)

    @Query("SELECT * FROM transcript_segments WHERE sessionId = :sessionId ORDER BY seqIndex DESC LIMIT 1")
    suspend fun getLastBySession(sessionId: Long): TranscriptSegmentEntity?

    @Query("SELECT COUNT(*) FROM transcript_segments WHERE sessionId = :sessionId")
    suspend fun countBySession(sessionId: Long): Int

    @Query("DELETE FROM transcript_segments")
    suspend fun deleteAll()
}
