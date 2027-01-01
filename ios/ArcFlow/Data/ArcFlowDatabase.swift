import Foundation
import SQLite3

private let SQLITE_TRANSIENT = unsafeBitCast(-1, to: sqlite3_destructor_type.self)

public enum DatabaseError: LocalizedError {
    case openFailed(String)
    case execFailed(String)
    case invalidBackup(String)

    public var errorDescription: String? {
        switch self {
        case .openFailed(let m): return "数据库打开失败：\(m)"
        case .execFailed(let m): return "数据库操作失败：\(m)"
        case .invalidBackup(let m): return m
        }
    }
}

/// Thread-safe SQLite3 persistence actor mirroring WebUI IndexedDB schema (courses, terms, folders, sessions, segments).
public actor ArcFlowDatabase {
    private nonisolated(unsafe) var db: OpaquePointer?
    private let path: String

    public init(path: String? = nil) {
        if let path {
            self.path = path
        } else {
            let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first!
            let dir = base.appendingPathComponent("ArcFlow", isDirectory: true)
            try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
            self.path = dir.appendingPathComponent("arcflow.sqlite").path
        }
    }

    deinit {
        if let db {
            sqlite3_close(db)
        }
    }

    public func initialize() throws {
        if db != nil { return }
        var handle: OpaquePointer?
        let rc = sqlite3_open_v2(path, &handle, SQLITE_OPEN_READWRITE | SQLITE_OPEN_CREATE | SQLITE_OPEN_FULLMUTEX, nil)
        guard rc == SQLITE_OK, let opened = handle else {
            let msg = handle.flatMap { String(cString: sqlite3_errmsg($0)) } ?? "code \(rc)"
            if let handle { sqlite3_close(handle) }
            throw DatabaseError.openFailed(msg)
        }
        self.db = opened
        try exec("PRAGMA journal_mode=WAL;")
        try exec("PRAGMA synchronous=NORMAL;")
        try createTables()
        try seedIfEmpty()
    }

    private func ensureOpen() throws -> OpaquePointer {
        if db == nil { try initialize() }
        guard let db else { throw DatabaseError.openFailed("未打开数据库") }
        return db
    }

    private func exec(_ sql: String) throws {
        let db = try ensureOpen()
        var errMsg: UnsafeMutablePointer<CChar>?
        let rc = sqlite3_exec(db, sql, nil, nil, &errMsg)
        if rc != SQLITE_OK {
            let msg = errMsg.map { String(cString: $0) } ?? "SQLite error \(rc)"
            if let errMsg { sqlite3_free(errMsg) }
            throw DatabaseError.execFailed(msg)
        }
    }

    private func createTables() throws {
        try exec("""
            CREATE TABLE IF NOT EXISTS courses (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                domain TEXT NOT NULL DEFAULT 'Electrical Engineering & EV',
                description TEXT NOT NULL DEFAULT '',
                is_general INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL
            );
            CREATE TABLE IF NOT EXISTS terms (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                course_id INTEGER NOT NULL,
                english_term TEXT NOT NULL,
                chinese_translation TEXT NOT NULL,
                keep_english INTEGER NOT NULL DEFAULT 1,
                boost_in_asr INTEGER NOT NULL DEFAULT 1,
                notes TEXT NOT NULL DEFAULT ''
            );
            CREATE INDEX IF NOT EXISTS idx_terms_course_id ON terms(course_id);

            CREATE TABLE IF NOT EXISTS folders (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                collapsed INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL
            );

            CREATE TABLE IF NOT EXISTS sessions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                course_id INTEGER NOT NULL,
                course_name TEXT NOT NULL,
                title TEXT NOT NULL,
                folder_id INTEGER,
                started_at INTEGER NOT NULL,
                ended_at INTEGER,
                duration_sec INTEGER NOT NULL DEFAULT 0,
                segment_count INTEGER NOT NULL DEFAULT 0,
                summary_markdown TEXT NOT NULL DEFAULT ''
            );
            CREATE INDEX IF NOT EXISTS idx_sessions_started_at ON sessions(started_at DESC);

            CREATE TABLE IF NOT EXISTS segments (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                session_id INTEGER NOT NULL,
                seq_index INTEGER NOT NULL,
                start_offset_ms INTEGER NOT NULL DEFAULT 0,
                english_text TEXT NOT NULL,
                chinese_text TEXT NOT NULL DEFAULT '',
                matched_terms_json TEXT NOT NULL DEFAULT '[]',
                is_starred INTEGER NOT NULL DEFAULT 0,
                user_note TEXT NOT NULL DEFAULT '',
                translation_engine TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL
            );
            CREATE INDEX IF NOT EXISTS idx_segments_session_id ON segments(session_id, seq_index);
        """)
    }

    private func seedIfEmpty() throws {
        let count = try scalarInt64("SELECT COUNT(*) FROM courses;")
        if count > 0 { return }

        try exec("BEGIN IMMEDIATE TRANSACTION;")
        do {
            let now = Int64(Date().timeIntervalSince1970 * 1000)
            for c in PreloadedEeEvGlossary.courses {
                let cid = try insertCourseInternal(name: c.name, domain: c.domain, description: c.description, isGeneral: c.isGeneral, createdAt: now)
                for t in c.terms {
                    _ = try insertTermInternal(
                        courseId: cid,
                        englishTerm: t.en,
                        chineseTranslation: t.zh,
                        keepEnglish: t.keepEn,
                        boostInAsr: t.boost,
                        notes: t.notes
                    )
                }
            }
            try exec("COMMIT;")
        } catch {
            try? exec("ROLLBACK;")
            throw error
        }
    }

    private func scalarInt64(_ sql: String) throws -> Int64 {
        let db = try ensureOpen()
        var stmt: OpaquePointer?
        guard sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK else {
            throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
        }
        defer { sqlite3_finalize(stmt) }
        if sqlite3_step(stmt) == SQLITE_ROW {
            return sqlite3_column_int64(stmt, 0)
        }
        return 0
    }

    private func colText(_ stmt: OpaquePointer?, _ idx: Int32) -> String {
        guard let cstr = sqlite3_column_text(stmt, idx) else { return "" }
        return String(cString: cstr)
    }

    private func colOptionalInt64(_ stmt: OpaquePointer?, _ idx: Int32) -> Int64? {
        sqlite3_column_type(stmt, idx) == SQLITE_NULL ? nil : sqlite3_column_int64(stmt, idx)
    }

    // MARK: - Courses

    public func getCourses() throws -> [Course] {
        let db = try ensureOpen()
        var stmt: OpaquePointer?
        guard sqlite3_prepare_v2(db, "SELECT id, name, domain, description, is_general, created_at FROM courses ORDER BY id ASC;", -1, &stmt, nil) == SQLITE_OK else {
            throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
        }
        defer { sqlite3_finalize(stmt) }
        var out: [Course] = []
        while sqlite3_step(stmt) == SQLITE_ROW {
            out.append(Course(
                id: sqlite3_column_int64(stmt, 0),
                name: colText(stmt, 1),
                domain: colText(stmt, 2),
                description: colText(stmt, 3),
                isGeneral: sqlite3_column_int(stmt, 4) != 0,
                createdAt: sqlite3_column_int64(stmt, 5)
            ))
        }
        return out
    }

    @discardableResult
    public func addCourse(name: String, domain: String = "Electrical Engineering & EV", description: String = "") throws -> Int64 {
        try insertCourseInternal(
            name: name.trimmingCharacters(in: .whitespacesAndNewlines),
            domain: domain.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "EE & EV" : domain.trimmingCharacters(in: .whitespacesAndNewlines),
            description: description.trimmingCharacters(in: .whitespacesAndNewlines),
            isGeneral: false,
            createdAt: Int64(Date().timeIntervalSince1970 * 1000)
        )
    }

    private func insertCourseInternal(id: Int64? = nil, name: String, domain: String, description: String, isGeneral: Bool, createdAt: Int64) throws -> Int64 {
        let db = try ensureOpen()
        let sql = id != nil
            ? "INSERT INTO courses (id, name, domain, description, is_general, created_at) VALUES (?, ?, ?, ?, ?, ?);"
            : "INSERT INTO courses (name, domain, description, is_general, created_at) VALUES (?, ?, ?, ?, ?);"
        var stmt: OpaquePointer?
        guard sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK else {
            throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
        }
        defer { sqlite3_finalize(stmt) }
        var idx: Int32 = 1
        if let id { sqlite3_bind_int64(stmt, idx, id); idx += 1 }
        sqlite3_bind_text(stmt, idx, name, -1, SQLITE_TRANSIENT); idx += 1
        sqlite3_bind_text(stmt, idx, domain, -1, SQLITE_TRANSIENT); idx += 1
        sqlite3_bind_text(stmt, idx, description, -1, SQLITE_TRANSIENT); idx += 1
        sqlite3_bind_int(stmt, idx, isGeneral ? 1 : 0); idx += 1
        sqlite3_bind_int64(stmt, idx, createdAt)
        guard sqlite3_step(stmt) == SQLITE_DONE else {
            throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
        }
        return id ?? sqlite3_last_insert_rowid(db)
    }

    public func deleteCourse(id: Int64) throws {
        try exec("BEGIN IMMEDIATE TRANSACTION;")
        do {
            try deleteById(table: "terms", column: "course_id", id: id)
            try deleteById(table: "courses", column: "id", id: id)
            try exec("COMMIT;")
        } catch {
            try? exec("ROLLBACK;")
            throw error
        }
    }

    // MARK: - Terms

    public func getAllTerms() throws -> [GlossaryTerm] {
        let db = try ensureOpen()
        var stmt: OpaquePointer?
        guard sqlite3_prepare_v2(db, "SELECT id, course_id, english_term, chinese_translation, keep_english, boost_in_asr, notes FROM terms ORDER BY english_term COLLATE NOCASE ASC;", -1, &stmt, nil) == SQLITE_OK else {
            throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
        }
        defer { sqlite3_finalize(stmt) }
        var out: [GlossaryTerm] = []
        while sqlite3_step(stmt) == SQLITE_ROW {
            out.append(GlossaryTerm(
                id: sqlite3_column_int64(stmt, 0),
                courseId: sqlite3_column_int64(stmt, 1),
                englishTerm: colText(stmt, 2),
                chineseTranslation: colText(stmt, 3),
                keepEnglish: sqlite3_column_int(stmt, 4) != 0,
                boostInAsr: sqlite3_column_int(stmt, 5) != 0,
                notes: colText(stmt, 6)
            ))
        }
        return out
    }

    @discardableResult
    public func upsertTerm(_ term: GlossaryTerm) throws -> Int64 {
        let en = term.englishTerm.trimmingCharacters(in: .whitespacesAndNewlines)
        let zh = term.chineseTranslation.trimmingCharacters(in: .whitespacesAndNewlines)
        let notes = term.notes.trimmingCharacters(in: .whitespacesAndNewlines)
        if term.id > 0 {
            let db = try ensureOpen()
            var stmt: OpaquePointer?
            let sql = "UPDATE terms SET course_id=?, english_term=?, chinese_translation=?, keep_english=?, boost_in_asr=?, notes=? WHERE id=?;"
            guard sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK else {
                throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
            }
            defer { sqlite3_finalize(stmt) }
            sqlite3_bind_int64(stmt, 1, term.courseId)
            sqlite3_bind_text(stmt, 2, en, -1, SQLITE_TRANSIENT)
            sqlite3_bind_text(stmt, 3, zh, -1, SQLITE_TRANSIENT)
            sqlite3_bind_int(stmt, 4, term.keepEnglish ? 1 : 0)
            sqlite3_bind_int(stmt, 5, term.boostInAsr ? 1 : 0)
            sqlite3_bind_text(stmt, 6, notes, -1, SQLITE_TRANSIENT)
            sqlite3_bind_int64(stmt, 7, term.id)
            guard sqlite3_step(stmt) == SQLITE_DONE else {
                throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
            }
            return term.id
        } else {
            return try insertTermInternal(
                courseId: term.courseId,
                englishTerm: en,
                chineseTranslation: zh,
                keepEnglish: term.keepEnglish,
                boostInAsr: term.boostInAsr,
                notes: notes
            )
        }
    }

    private func insertTermInternal(id: Int64? = nil, courseId: Int64, englishTerm: String, chineseTranslation: String, keepEnglish: Bool, boostInAsr: Bool, notes: String) throws -> Int64 {
        let db = try ensureOpen()
        let sql = id != nil
            ? "INSERT INTO terms (id, course_id, english_term, chinese_translation, keep_english, boost_in_asr, notes) VALUES (?, ?, ?, ?, ?, ?, ?);"
            : "INSERT INTO terms (course_id, english_term, chinese_translation, keep_english, boost_in_asr, notes) VALUES (?, ?, ?, ?, ?, ?);"
        var stmt: OpaquePointer?
        guard sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK else {
            throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
        }
        defer { sqlite3_finalize(stmt) }
        var idx: Int32 = 1
        if let id { sqlite3_bind_int64(stmt, idx, id); idx += 1 }
        sqlite3_bind_int64(stmt, idx, courseId); idx += 1
        sqlite3_bind_text(stmt, idx, englishTerm, -1, SQLITE_TRANSIENT); idx += 1
        sqlite3_bind_text(stmt, idx, chineseTranslation, -1, SQLITE_TRANSIENT); idx += 1
        sqlite3_bind_int(stmt, idx, keepEnglish ? 1 : 0); idx += 1
        sqlite3_bind_int(stmt, idx, boostInAsr ? 1 : 0); idx += 1
        sqlite3_bind_text(stmt, idx, notes, -1, SQLITE_TRANSIENT)
        guard sqlite3_step(stmt) == SQLITE_DONE else {
            throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
        }
        return id ?? sqlite3_last_insert_rowid(db)
    }

    public func bulkInsertTerms(courseId: Int64, terms: [GlossaryTerm]) throws -> Int {
        let existing = try getAllTerms().filter { $0.courseId == courseId }
        var seen = Set(existing.map { $0.englishTerm.lowercased() })
        var added = 0
        try exec("BEGIN IMMEDIATE TRANSACTION;")
        do {
            for t in terms {
                let en = t.englishTerm.trimmingCharacters(in: .whitespacesAndNewlines)
                let zh = t.chineseTranslation.trimmingCharacters(in: .whitespacesAndNewlines)
                guard !en.isEmpty, !zh.isEmpty, !seen.contains(en.lowercased()) else { continue }
                seen.insert(en.lowercased())
                _ = try insertTermInternal(
                    courseId: courseId,
                    englishTerm: en,
                    chineseTranslation: zh,
                    keepEnglish: t.keepEnglish,
                    boostInAsr: t.boostInAsr,
                    notes: t.notes.trimmingCharacters(in: .whitespacesAndNewlines)
                )
                added += 1
            }
            try exec("COMMIT;")
        } catch {
            try? exec("ROLLBACK;")
            throw error
        }
        return added
    }

    public func deleteTerm(id: Int64) throws {
        try deleteById(table: "terms", column: "id", id: id)
    }

    // MARK: - Folders

    public func getFolders() throws -> [LectureFolder] {
        let db = try ensureOpen()
        var stmt: OpaquePointer?
        guard sqlite3_prepare_v2(db, "SELECT id, name, collapsed, created_at FROM folders ORDER BY created_at ASC, id ASC;", -1, &stmt, nil) == SQLITE_OK else {
            throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
        }
        defer { sqlite3_finalize(stmt) }
        var out: [LectureFolder] = []
        while sqlite3_step(stmt) == SQLITE_ROW {
            out.append(LectureFolder(
                id: sqlite3_column_int64(stmt, 0),
                name: colText(stmt, 1),
                collapsed: sqlite3_column_int(stmt, 2) != 0,
                createdAt: sqlite3_column_int64(stmt, 3)
            ))
        }
        return out
    }

    @discardableResult
    public func addFolder(name: String) throws -> Int64 {
        try insertFolderInternal(
            name: name.trimmingCharacters(in: .whitespacesAndNewlines),
            collapsed: false,
            createdAt: Int64(Date().timeIntervalSince1970 * 1000)
        )
    }

    private func insertFolderInternal(id: Int64? = nil, name: String, collapsed: Bool, createdAt: Int64) throws -> Int64 {
        let db = try ensureOpen()
        let sql = id != nil
            ? "INSERT INTO folders (id, name, collapsed, created_at) VALUES (?, ?, ?, ?);"
            : "INSERT INTO folders (name, collapsed, created_at) VALUES (?, ?, ?);"
        var stmt: OpaquePointer?
        guard sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK else {
            throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
        }
        defer { sqlite3_finalize(stmt) }
        var idx: Int32 = 1
        if let id { sqlite3_bind_int64(stmt, idx, id); idx += 1 }
        sqlite3_bind_text(stmt, idx, name, -1, SQLITE_TRANSIENT); idx += 1
        sqlite3_bind_int(stmt, idx, collapsed ? 1 : 0); idx += 1
        sqlite3_bind_int64(stmt, idx, createdAt)
        guard sqlite3_step(stmt) == SQLITE_DONE else {
            throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
        }
        return id ?? sqlite3_last_insert_rowid(db)
    }

    public func updateFolder(id: Int64, name: String? = nil, collapsed: Bool? = nil) throws {
        let db = try ensureOpen()
        if let name {
            var stmt: OpaquePointer?
            guard sqlite3_prepare_v2(db, "UPDATE folders SET name=? WHERE id=?;", -1, &stmt, nil) == SQLITE_OK else {
                throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
            }
            defer { sqlite3_finalize(stmt) }
            sqlite3_bind_text(stmt, 1, name.trimmingCharacters(in: .whitespacesAndNewlines), -1, SQLITE_TRANSIENT)
            sqlite3_bind_int64(stmt, 2, id)
            guard sqlite3_step(stmt) == SQLITE_DONE else {
                throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
            }
        }
        if let collapsed {
            var stmt: OpaquePointer?
            guard sqlite3_prepare_v2(db, "UPDATE folders SET collapsed=? WHERE id=?;", -1, &stmt, nil) == SQLITE_OK else {
                throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
            }
            defer { sqlite3_finalize(stmt) }
            sqlite3_bind_int(stmt, 1, collapsed ? 1 : 0)
            sqlite3_bind_int64(stmt, 2, id)
            guard sqlite3_step(stmt) == SQLITE_DONE else {
                throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
            }
        }
    }

    public func deleteFolder(id: Int64) throws {
        let db = try ensureOpen()
        try exec("BEGIN IMMEDIATE TRANSACTION;")
        do {
            var stmt: OpaquePointer?
            guard sqlite3_prepare_v2(db, "UPDATE sessions SET folder_id=NULL WHERE folder_id=?;", -1, &stmt, nil) == SQLITE_OK else {
                throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
            }
            defer { sqlite3_finalize(stmt) }
            sqlite3_bind_int64(stmt, 1, id)
            guard sqlite3_step(stmt) == SQLITE_DONE else {
                throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
            }
            try deleteById(table: "folders", column: "id", id: id)
            try exec("COMMIT;")
        } catch {
            try? exec("ROLLBACK;")
            throw error
        }
    }

    // MARK: - Sessions

    public func createSession(courseId: Int64, courseName: String, title: String, folderId: Int64?) throws -> Int64 {
        try insertSessionInternal(
            courseId: courseId,
            courseName: courseName,
            title: title,
            folderId: folderId,
            startedAt: Int64(Date().timeIntervalSince1970 * 1000),
            endedAt: nil,
            durationSec: 0,
            segmentCount: 0,
            summaryMarkdown: ""
        )
    }

    private func insertSessionInternal(
        id: Int64? = nil,
        courseId: Int64,
        courseName: String,
        title: String,
        folderId: Int64?,
        startedAt: Int64,
        endedAt: Int64?,
        durationSec: Int,
        segmentCount: Int,
        summaryMarkdown: String
    ) throws -> Int64 {
        let db = try ensureOpen()
        let sql = id != nil
            ? "INSERT INTO sessions (id, course_id, course_name, title, folder_id, started_at, ended_at, duration_sec, segment_count, summary_markdown) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?);"
            : "INSERT INTO sessions (course_id, course_name, title, folder_id, started_at, ended_at, duration_sec, segment_count, summary_markdown) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?);"
        var stmt: OpaquePointer?
        guard sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK else {
            throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
        }
        defer { sqlite3_finalize(stmt) }
        var idx: Int32 = 1
        if let id { sqlite3_bind_int64(stmt, idx, id); idx += 1 }
        sqlite3_bind_int64(stmt, idx, courseId); idx += 1
        sqlite3_bind_text(stmt, idx, courseName, -1, SQLITE_TRANSIENT); idx += 1
        sqlite3_bind_text(stmt, idx, title, -1, SQLITE_TRANSIENT); idx += 1
        if let folderId { sqlite3_bind_int64(stmt, idx, folderId) } else { sqlite3_bind_null(stmt, idx) }; idx += 1
        sqlite3_bind_int64(stmt, idx, startedAt); idx += 1
        if let endedAt { sqlite3_bind_int64(stmt, idx, endedAt) } else { sqlite3_bind_null(stmt, idx) }; idx += 1
        sqlite3_bind_int(stmt, idx, Int32(clamping: max(0, durationSec))); idx += 1
        sqlite3_bind_int(stmt, idx, Int32(clamping: max(0, segmentCount))); idx += 1
        sqlite3_bind_text(stmt, idx, summaryMarkdown, -1, SQLITE_TRANSIENT)
        guard sqlite3_step(stmt) == SQLITE_DONE else {
            throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
        }
        return id ?? sqlite3_last_insert_rowid(db)
    }

    public func getSessions() throws -> [LectureSession] {
        let db = try ensureOpen()
        var stmt: OpaquePointer?
        let sql = "SELECT id, course_id, course_name, title, folder_id, started_at, ended_at, duration_sec, segment_count, summary_markdown FROM sessions ORDER BY started_at DESC;"
        guard sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK else {
            throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
        }
        defer { sqlite3_finalize(stmt) }
        var out: [LectureSession] = []
        while sqlite3_step(stmt) == SQLITE_ROW {
            out.append(readSessionRow(stmt))
        }
        return out
    }

    public func getSession(id: Int64) throws -> LectureSession? {
        let db = try ensureOpen()
        var stmt: OpaquePointer?
        let sql = "SELECT id, course_id, course_name, title, folder_id, started_at, ended_at, duration_sec, segment_count, summary_markdown FROM sessions WHERE id=? LIMIT 1;"
        guard sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK else {
            throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
        }
        defer { sqlite3_finalize(stmt) }
        sqlite3_bind_int64(stmt, 1, id)
        if sqlite3_step(stmt) == SQLITE_ROW {
            return readSessionRow(stmt)
        }
        return nil
    }

    private func readSessionRow(_ stmt: OpaquePointer?) -> LectureSession {
        LectureSession(
            id: sqlite3_column_int64(stmt, 0),
            courseId: sqlite3_column_int64(stmt, 1),
            courseName: colText(stmt, 2),
            title: colText(stmt, 3),
            folderId: colOptionalInt64(stmt, 4),
            startedAt: sqlite3_column_int64(stmt, 5),
            endedAt: colOptionalInt64(stmt, 6),
            durationSec: Int(sqlite3_column_int(stmt, 7)),
            segmentCount: Int(sqlite3_column_int(stmt, 8)),
            summaryMarkdown: colText(stmt, 9)
        )
    }

    public func updateSession(_ session: LectureSession) throws {
        let db = try ensureOpen()
        var stmt: OpaquePointer?
        let sql = """
            UPDATE sessions SET course_id=?, course_name=?, title=?, folder_id=?,
            ended_at=?, duration_sec=?, segment_count=?, summary_markdown=? WHERE id=?;
        """
        guard sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK else {
            throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
        }
        defer { sqlite3_finalize(stmt) }
        sqlite3_bind_int64(stmt, 1, session.courseId)
        sqlite3_bind_text(stmt, 2, session.courseName, -1, SQLITE_TRANSIENT)
        sqlite3_bind_text(stmt, 3, session.title, -1, SQLITE_TRANSIENT)
        if let f = session.folderId { sqlite3_bind_int64(stmt, 4, f) } else { sqlite3_bind_null(stmt, 4) }
        if let e = session.endedAt { sqlite3_bind_int64(stmt, 5, e) } else { sqlite3_bind_null(stmt, 5) }
        sqlite3_bind_int(stmt, 6, Int32(clamping: max(0, session.durationSec)))
        sqlite3_bind_int(stmt, 7, Int32(clamping: max(0, session.segmentCount)))
        sqlite3_bind_text(stmt, 8, session.summaryMarkdown, -1, SQLITE_TRANSIENT)
        sqlite3_bind_int64(stmt, 9, session.id)
        guard sqlite3_step(stmt) == SQLITE_DONE else {
            throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
        }
    }

    public func deleteSession(id: Int64) throws {
        try exec("BEGIN IMMEDIATE TRANSACTION;")
        do {
            try deleteById(table: "segments", column: "session_id", id: id)
            try deleteById(table: "sessions", column: "id", id: id)
            try exec("COMMIT;")
        } catch {
            try? exec("ROLLBACK;")
            throw error
        }
    }

    // MARK: - Segments

    @discardableResult
    public func addSegment(_ seg: TranscriptSegment) throws -> Int64 {
        try insertSegmentInternal(seg, includeId: false)
    }

    private func insertSegmentInternal(_ seg: TranscriptSegment, includeId: Bool) throws -> Int64 {
        let db = try ensureOpen()
        let sql = includeId
            ? "INSERT INTO segments (id, session_id, seq_index, start_offset_ms, english_text, chinese_text, matched_terms_json, is_starred, user_note, translation_engine, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?);"
            : "INSERT INTO segments (session_id, seq_index, start_offset_ms, english_text, chinese_text, matched_terms_json, is_starred, user_note, translation_engine, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?);"
        var stmt: OpaquePointer?
        guard sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK else {
            throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
        }
        defer { sqlite3_finalize(stmt) }
        var idx: Int32 = 1
        if includeId { sqlite3_bind_int64(stmt, idx, seg.id); idx += 1 }
        sqlite3_bind_int64(stmt, idx, seg.sessionId); idx += 1
        sqlite3_bind_int(stmt, idx, Int32(clamping: max(0, seg.seqIndex))); idx += 1
        sqlite3_bind_int64(stmt, idx, Int64(max(0, seg.startOffsetMs))); idx += 1
        sqlite3_bind_text(stmt, idx, seg.englishText, -1, SQLITE_TRANSIENT); idx += 1
        sqlite3_bind_text(stmt, idx, seg.chineseText, -1, SQLITE_TRANSIENT); idx += 1
        sqlite3_bind_text(stmt, idx, seg.matchedTermsJson, -1, SQLITE_TRANSIENT); idx += 1
        sqlite3_bind_int(stmt, idx, seg.isStarred ? 1 : 0); idx += 1
        sqlite3_bind_text(stmt, idx, seg.userNote, -1, SQLITE_TRANSIENT); idx += 1
        sqlite3_bind_text(stmt, idx, seg.translationEngine, -1, SQLITE_TRANSIENT); idx += 1
        sqlite3_bind_int64(stmt, idx, seg.createdAt)
        guard sqlite3_step(stmt) == SQLITE_DONE else {
            throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
        }
        return includeId ? seg.id : sqlite3_last_insert_rowid(db)
    }

    public func getSegments(sessionId: Int64) throws -> [TranscriptSegment] {
        let db = try ensureOpen()
        var stmt: OpaquePointer?
        let sql = "SELECT id, session_id, seq_index, start_offset_ms, english_text, chinese_text, matched_terms_json, is_starred, user_note, translation_engine, created_at FROM segments WHERE session_id=? ORDER BY seq_index ASC, id ASC;"
        guard sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK else {
            throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
        }
        defer { sqlite3_finalize(stmt) }
        sqlite3_bind_int64(stmt, 1, sessionId)
        var out: [TranscriptSegment] = []
        while sqlite3_step(stmt) == SQLITE_ROW {
            out.append(readSegmentRow(stmt))
        }
        return out
    }

    public func getAllSegments() throws -> [TranscriptSegment] {
        let db = try ensureOpen()
        var stmt: OpaquePointer?
        let sql = "SELECT id, session_id, seq_index, start_offset_ms, english_text, chinese_text, matched_terms_json, is_starred, user_note, translation_engine, created_at FROM segments ORDER BY id ASC;"
        guard sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK else {
            throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
        }
        defer { sqlite3_finalize(stmt) }
        var out: [TranscriptSegment] = []
        while sqlite3_step(stmt) == SQLITE_ROW {
            out.append(readSegmentRow(stmt))
        }
        return out
    }

    public func searchSessionIdsMatching(query: String) throws -> Set<Int64> {
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return [] }
        let escaped = trimmed
            .replacingOccurrences(of: "\\", with: "\\\\")
            .replacingOccurrences(of: "%", with: "\\%")
            .replacingOccurrences(of: "_", with: "\\_")
        let pattern = "%\(escaped)%"
        let db = try ensureOpen()
        var stmt: OpaquePointer?
        let sql = """
            SELECT DISTINCT session_id FROM segments
            WHERE english_text LIKE ? ESCAPE '\\' COLLATE NOCASE
               OR chinese_text LIKE ? ESCAPE '\\' COLLATE NOCASE
               OR user_note LIKE ? ESCAPE '\\' COLLATE NOCASE;
        """
        guard sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK else {
            throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
        }
        defer { sqlite3_finalize(stmt) }
        sqlite3_bind_text(stmt, 1, pattern, -1, SQLITE_TRANSIENT)
        sqlite3_bind_text(stmt, 2, pattern, -1, SQLITE_TRANSIENT)
        sqlite3_bind_text(stmt, 3, pattern, -1, SQLITE_TRANSIENT)
        var ids = Set<Int64>()
        while sqlite3_step(stmt) == SQLITE_ROW {
            ids.insert(sqlite3_column_int64(stmt, 0))
        }
        return ids
    }

    public func updateSegmentTranslation(
        id: Int64,
        chineseText: String,
        matchedTermsJson: String,
        translationEngine: String
    ) throws {
        let db = try ensureOpen()
        var stmt: OpaquePointer?
        let sql = "UPDATE segments SET chinese_text=?, matched_terms_json=?, translation_engine=? WHERE id=?;"
        guard sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK else {
            throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
        }
        defer { sqlite3_finalize(stmt) }
        sqlite3_bind_text(stmt, 1, chineseText, -1, SQLITE_TRANSIENT)
        sqlite3_bind_text(stmt, 2, matchedTermsJson, -1, SQLITE_TRANSIENT)
        sqlite3_bind_text(stmt, 3, translationEngine, -1, SQLITE_TRANSIENT)
        sqlite3_bind_int64(stmt, 4, id)
        guard sqlite3_step(stmt) == SQLITE_DONE else {
            throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
        }
    }

    public func updateSessionSummary(id: Int64, summaryMarkdown: String) throws {
        let db = try ensureOpen()
        var stmt: OpaquePointer?
        let sql = "UPDATE sessions SET summary_markdown=? WHERE id=?;"
        guard sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK else {
            throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
        }
        defer { sqlite3_finalize(stmt) }
        sqlite3_bind_text(stmt, 1, summaryMarkdown, -1, SQLITE_TRANSIENT)
        sqlite3_bind_int64(stmt, 2, id)
        guard sqlite3_step(stmt) == SQLITE_DONE else {
            throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
        }
    }

    public func updateSegment(_ seg: TranscriptSegment) throws {
        let db = try ensureOpen()
        var stmt: OpaquePointer?
        let sql = """
            UPDATE segments SET chinese_text=?, matched_terms_json=?, is_starred=?, user_note=?, translation_engine=? WHERE id=?;
        """
        guard sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK else {
            throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
        }
        defer { sqlite3_finalize(stmt) }
        sqlite3_bind_text(stmt, 1, seg.chineseText, -1, SQLITE_TRANSIENT)
        sqlite3_bind_text(stmt, 2, seg.matchedTermsJson, -1, SQLITE_TRANSIENT)
        sqlite3_bind_int(stmt, 3, seg.isStarred ? 1 : 0)
        sqlite3_bind_text(stmt, 4, seg.userNote, -1, SQLITE_TRANSIENT)
        sqlite3_bind_text(stmt, 5, seg.translationEngine, -1, SQLITE_TRANSIENT)
        sqlite3_bind_int64(stmt, 6, seg.id)
        guard sqlite3_step(stmt) == SQLITE_DONE else {
            throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
        }
    }

    private func readSegmentRow(_ stmt: OpaquePointer?) -> TranscriptSegment {
        TranscriptSegment(
            id: sqlite3_column_int64(stmt, 0),
            sessionId: sqlite3_column_int64(stmt, 1),
            seqIndex: Int(sqlite3_column_int(stmt, 2)),
            startOffsetMs: Int(sqlite3_column_int64(stmt, 3)),
            englishText: colText(stmt, 4),
            chineseText: colText(stmt, 5),
            matchedTermsJson: colText(stmt, 6),
            isStarred: sqlite3_column_int(stmt, 7) != 0,
            userNote: colText(stmt, 8),
            translationEngine: colText(stmt, 9),
            createdAt: sqlite3_column_int64(stmt, 10)
        )
    }

    private func deleteById(table: String, column: String, id: Int64) throws {
        let db = try ensureOpen()
        var stmt: OpaquePointer?
        guard sqlite3_prepare_v2(db, "DELETE FROM \(table) WHERE \(column)=?;", -1, &stmt, nil) == SQLITE_OK else {
            throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
        }
        defer { sqlite3_finalize(stmt) }
        sqlite3_bind_int64(stmt, 1, id)
        guard sqlite3_step(stmt) == SQLITE_DONE else {
            throw DatabaseError.execFailed(String(cString: sqlite3_errmsg(db)))
        }
    }

    // MARK: - Backup v2 (WebUI Cross-Compatible)

    public func exportBackup(settings: AppSettings) throws -> BackupPayload {
        let courses = try getCourses()
        let terms = try getAllTerms()
        let folders = try getFolders()
        let sessions = try getSessions()
        let segments = try getAllSegments()
        return BackupPayload(
            schema: "arcflow-backup",
            version: 2,
            exportedAt: ISO8601DateFormatter().string(from: Date()),
            data: BackupDataBundle(courses: courses, terms: terms, folders: folders, sessions: sessions, segments: segments),
            preferences: SafeBackupPreferences(from: settings)
        )
    }

    public func importBackup(_ payload: BackupPayload) throws -> BackupImportStats {
        guard payload.schema == "arcflow-backup" else {
            throw DatabaseError.invalidBackup("无效的声弧备份文件")
        }
        guard !payload.data.courses.isEmpty else {
            throw DatabaseError.invalidBackup("备份文件中至少需要包含一个课程")
        }
        try exec("BEGIN IMMEDIATE TRANSACTION;")
        do {
            try exec("DELETE FROM segments; DELETE FROM sessions; DELETE FROM folders; DELETE FROM terms; DELETE FROM courses;")
            var validFolderIds = Set<Int64>()
            for f in payload.data.folders where !f.name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                let fid = try insertFolderInternal(id: f.id > 0 ? f.id : nil, name: f.name.trimmingCharacters(in: .whitespacesAndNewlines), collapsed: f.collapsed, createdAt: f.createdAt)
                validFolderIds.insert(fid)
            }
            var validCourseIds = Set<Int64>()
            for c in payload.data.courses where !c.name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                let cid = try insertCourseInternal(id: c.id > 0 ? c.id : nil, name: c.name.trimmingCharacters(in: .whitespacesAndNewlines), domain: c.domain, description: c.description, isGeneral: c.isGeneral, createdAt: c.createdAt)
                validCourseIds.insert(cid)
            }
            guard let fallbackCourseId = validCourseIds.first else {
                throw DatabaseError.invalidBackup("备份文件中至少需要包含一个有效课程")
            }
            for t in payload.data.terms where validCourseIds.contains(t.courseId) {
                _ = try insertTermInternal(id: t.id > 0 ? t.id : nil, courseId: t.courseId, englishTerm: t.englishTerm, chineseTranslation: t.chineseTranslation, keepEnglish: t.keepEnglish, boostInAsr: t.boostInAsr, notes: t.notes)
            }
            var validSessionIds = Set<Int64>()
            for s in payload.data.sessions {
                let safeCourseId = validCourseIds.contains(s.courseId) ? s.courseId : fallbackCourseId
                let safeFolderId = s.folderId.flatMap { validFolderIds.contains($0) ? $0 : nil }
                let sid = try insertSessionInternal(id: s.id > 0 ? s.id : nil, courseId: safeCourseId, courseName: s.courseName, title: s.title, folderId: safeFolderId, startedAt: s.startedAt, endedAt: s.endedAt, durationSec: s.durationSec, segmentCount: s.segmentCount, summaryMarkdown: s.summaryMarkdown)
                validSessionIds.insert(sid)
            }
            for seg in payload.data.segments where validSessionIds.contains(seg.sessionId) {
                _ = try insertSegmentInternal(seg, includeId: seg.id > 0)
            }
            try exec("COMMIT;")
            return BackupImportStats(
                courses: validCourseIds.count,
                terms: payload.data.terms.filter { validCourseIds.contains($0.courseId) }.count,
                folders: validFolderIds.count,
                sessions: validSessionIds.count,
                segments: payload.data.segments.filter { validSessionIds.contains($0.sessionId) }.count
            )
        } catch {
            try? exec("ROLLBACK;")
            throw error
        }
    }
}
