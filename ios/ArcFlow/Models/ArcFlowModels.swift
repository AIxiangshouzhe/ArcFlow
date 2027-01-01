import Foundation

// MARK: - Domain Models (100% compatible with WebUI arcflow-backup v2 schema)

public struct Course: Identifiable, Codable, Hashable, Sendable {
    public var id: Int64
    public var name: String
    public var domain: String
    public var description: String
    public var isGeneral: Bool
    public var createdAt: Int64

    public init(
        id: Int64 = 0,
        name: String,
        domain: String = "Electrical Engineering & EV",
        description: String = "",
        isGeneral: Bool = false,
        createdAt: Int64 = Int64(Date().timeIntervalSince1970 * 1000)
    ) {
        self.id = id
        self.name = name
        self.domain = domain
        self.description = description
        self.isGeneral = isGeneral
        self.createdAt = createdAt
    }

    enum CodingKeys: String, CodingKey {
        case id, name, domain, description, isGeneral, createdAt
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.id = try c.decodeIfPresent(Int64.self, forKey: .id) ?? 0
        self.name = try c.decode(String.self, forKey: .name)
        self.domain = try c.decodeIfPresent(String.self, forKey: .domain) ?? "EE & EV"
        self.description = try c.decodeIfPresent(String.self, forKey: .description) ?? ""
        self.isGeneral = try c.decodeIfPresent(Bool.self, forKey: .isGeneral) ?? (self.name == "EE & EV 综合通用")
        self.createdAt = try c.decodeIfPresent(Int64.self, forKey: .createdAt) ?? Int64(Date().timeIntervalSince1970 * 1000)
    }
}

public struct GlossaryTerm: Identifiable, Codable, Hashable, Sendable {
    public var id: Int64
    public var courseId: Int64
    public var englishTerm: String
    public var chineseTranslation: String
    public var keepEnglish: Bool
    public var boostInAsr: Bool
    public var notes: String

    public init(
        id: Int64 = 0,
        courseId: Int64,
        englishTerm: String,
        chineseTranslation: String,
        keepEnglish: Bool = true,
        boostInAsr: Bool = true,
        notes: String = ""
    ) {
        self.id = id
        self.courseId = courseId
        self.englishTerm = englishTerm
        self.chineseTranslation = chineseTranslation
        self.keepEnglish = keepEnglish
        self.boostInAsr = boostInAsr
        self.notes = notes
    }

    enum CodingKeys: String, CodingKey {
        case id, courseId, englishTerm, chineseTranslation, keepEnglish, boostInAsr, notes
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.id = try c.decodeIfPresent(Int64.self, forKey: .id) ?? 0
        self.courseId = try c.decodeIfPresent(Int64.self, forKey: .courseId) ?? 1
        self.englishTerm = try c.decode(String.self, forKey: .englishTerm)
        self.chineseTranslation = try c.decode(String.self, forKey: .chineseTranslation)
        self.keepEnglish = try c.decodeIfPresent(Bool.self, forKey: .keepEnglish) ?? true
        self.boostInAsr = try c.decodeIfPresent(Bool.self, forKey: .boostInAsr) ?? true
        self.notes = try c.decodeIfPresent(String.self, forKey: .notes) ?? ""
    }

    public var asMatchedRef: MatchedTermRef {
        MatchedTermRef(
            englishTerm: englishTerm,
            chineseTranslation: chineseTranslation,
            keepEnglish: keepEnglish,
            notes: notes
        )
    }
}

public struct MatchedTermRef: Codable, Hashable, Sendable, Identifiable {
    public var id: String { englishTerm.lowercased() }
    public var englishTerm: String
    public var chineseTranslation: String
    public var keepEnglish: Bool
    public var notes: String

    public init(englishTerm: String, chineseTranslation: String, keepEnglish: Bool = true, notes: String = "") {
        self.englishTerm = englishTerm
        self.chineseTranslation = chineseTranslation
        self.keepEnglish = keepEnglish
        self.notes = notes
    }

    enum CodingKeys: String, CodingKey {
        case englishTerm, chineseTranslation, keepEnglish, notes
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.englishTerm = try c.decode(String.self, forKey: .englishTerm)
        self.chineseTranslation = try c.decode(String.self, forKey: .chineseTranslation)
        self.keepEnglish = try c.decodeIfPresent(Bool.self, forKey: .keepEnglish) ?? true
        self.notes = try c.decodeIfPresent(String.self, forKey: .notes) ?? ""
    }
}

public struct LectureFolder: Identifiable, Codable, Hashable, Sendable {
    public var id: Int64
    public var name: String
    public var collapsed: Bool
    public var createdAt: Int64

    public init(
        id: Int64 = 0,
        name: String,
        collapsed: Bool = false,
        createdAt: Int64 = Int64(Date().timeIntervalSince1970 * 1000)
    ) {
        self.id = id
        self.name = name
        self.collapsed = collapsed
        self.createdAt = createdAt
    }

    enum CodingKeys: String, CodingKey {
        case id, name, collapsed, createdAt
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.id = try c.decodeIfPresent(Int64.self, forKey: .id) ?? 0
        self.name = try c.decode(String.self, forKey: .name)
        self.collapsed = try c.decodeIfPresent(Bool.self, forKey: .collapsed) ?? false
        self.createdAt = try c.decodeIfPresent(Int64.self, forKey: .createdAt) ?? Int64(Date().timeIntervalSince1970 * 1000)
    }
}

public struct LectureSession: Identifiable, Codable, Hashable, Sendable {
    public var id: Int64
    public var courseId: Int64
    public var courseName: String
    public var title: String
    public var folderId: Int64?
    public var startedAt: Int64
    public var endedAt: Int64?
    public var durationSec: Int
    public var segmentCount: Int
    public var summaryMarkdown: String

    public init(
        id: Int64 = 0,
        courseId: Int64,
        courseName: String,
        title: String,
        folderId: Int64? = nil,
        startedAt: Int64 = Int64(Date().timeIntervalSince1970 * 1000),
        endedAt: Int64? = nil,
        durationSec: Int = 0,
        segmentCount: Int = 0,
        summaryMarkdown: String = ""
    ) {
        self.id = id
        self.courseId = courseId
        self.courseName = courseName
        self.title = title
        self.folderId = folderId
        self.startedAt = startedAt
        self.endedAt = endedAt
        self.durationSec = durationSec
        self.segmentCount = segmentCount
        self.summaryMarkdown = summaryMarkdown
    }

    enum CodingKeys: String, CodingKey {
        case id, courseId, courseName, title, folderId, startedAt, endedAt, durationSec, segmentCount, summaryMarkdown
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.id = try c.decodeIfPresent(Int64.self, forKey: .id) ?? 0
        self.courseId = try c.decodeIfPresent(Int64.self, forKey: .courseId) ?? 1
        self.courseName = try c.decodeIfPresent(String.self, forKey: .courseName) ?? "EE & EV"
        self.title = try c.decodeIfPresent(String.self, forKey: .title) ?? "课堂记录"
        self.folderId = try c.decodeIfPresent(Int64.self, forKey: .folderId)
        self.startedAt = try c.decodeIfPresent(Int64.self, forKey: .startedAt) ?? Int64(Date().timeIntervalSince1970 * 1000)
        self.endedAt = try c.decodeIfPresent(Int64.self, forKey: .endedAt)
        self.durationSec = try c.decodeIfPresent(Int.self, forKey: .durationSec) ?? 0
        self.segmentCount = try c.decodeIfPresent(Int.self, forKey: .segmentCount) ?? 0
        self.summaryMarkdown = try c.decodeIfPresent(String.self, forKey: .summaryMarkdown) ?? ""
    }
}

public struct TranscriptSegment: Identifiable, Codable, Hashable, Sendable {
    public var id: Int64
    public var sessionId: Int64
    public var seqIndex: Int
    public var startOffsetMs: Int
    public var englishText: String
    public var chineseText: String
    public var matchedTermsJson: String
    public var isStarred: Bool
    public var userNote: String
    public var translationEngine: String
    public var createdAt: Int64

    public init(
        id: Int64 = 0,
        sessionId: Int64,
        seqIndex: Int,
        startOffsetMs: Int,
        englishText: String,
        chineseText: String = "翻译中…",
        matchedTermsJson: String = "[]",
        isStarred: Bool = false,
        userNote: String = "",
        translationEngine: String = "",
        createdAt: Int64 = Int64(Date().timeIntervalSince1970 * 1000)
    ) {
        self.id = id
        self.sessionId = sessionId
        self.seqIndex = seqIndex
        self.startOffsetMs = startOffsetMs
        self.englishText = englishText
        self.chineseText = chineseText
        self.matchedTermsJson = matchedTermsJson
        self.isStarred = isStarred
        self.userNote = userNote
        self.translationEngine = translationEngine
        self.createdAt = createdAt
    }

    enum CodingKeys: String, CodingKey {
        case id, sessionId, seqIndex, startOffsetMs, englishText, chineseText, matchedTermsJson, isStarred, userNote, translationEngine, createdAt
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.id = try c.decodeIfPresent(Int64.self, forKey: .id) ?? 0
        self.sessionId = try c.decodeIfPresent(Int64.self, forKey: .sessionId) ?? 0
        self.seqIndex = try c.decodeIfPresent(Int.self, forKey: .seqIndex) ?? 0
        self.startOffsetMs = try c.decodeIfPresent(Int.self, forKey: .startOffsetMs) ?? 0
        self.englishText = try c.decodeIfPresent(String.self, forKey: .englishText) ?? ""
        self.chineseText = try c.decodeIfPresent(String.self, forKey: .chineseText) ?? ""
        self.matchedTermsJson = try c.decodeIfPresent(String.self, forKey: .matchedTermsJson) ?? "[]"
        self.isStarred = try c.decodeIfPresent(Bool.self, forKey: .isStarred) ?? false
        self.userNote = try c.decodeIfPresent(String.self, forKey: .userNote) ?? ""
        self.translationEngine = try c.decodeIfPresent(String.self, forKey: .translationEngine) ?? ""
        self.createdAt = try c.decodeIfPresent(Int64.self, forKey: .createdAt) ?? Int64(Date().timeIntervalSince1970 * 1000)
    }

    public var isTranslating: Bool {
        chineseText.isEmpty || chineseText == "翻译中…"
    }

    public var matchedTerms: [MatchedTermRef] {
        guard let data = matchedTermsJson.data(using: .utf8),
              let decoded = try? JSONDecoder().decode([MatchedTermRef].self, from: data)
        else { return [] }
        return decoded
    }

    public var isDegraded: Bool {
        if translationEngine.isEmpty {
            return isTranslating
        }
        let degradedTokens = ["免费", "降级", "失败", "离线", "待配置", "未配置"]
        return degradedTokens.contains { translationEngine.contains($0) }
    }
}

// MARK: - Settings & Presets

public enum TranslationMode: String, Codable, CaseIterable, Sendable, Identifiable {
    case auto = "AUTO"
    case llmOnly = "LLM_ONLY"
    case freeShielded = "FREE_SHIELDED"

    public var id: String { rawValue }

    public var displayName: String {
        switch self {
        case .auto: return "智能容灾"
        case .llmOnly: return "仅 AI"
        case .freeShielded: return "免费直译"
        }
    }
}

public enum DeepgramModel: String, Codable, CaseIterable, Sendable, Identifiable {
    case nova3 = "nova-3"
    case nova2 = "nova-2"

    public var id: String { rawValue }
}

public struct LLMPreset: Identifiable, Hashable, Sendable {
    public let id: String
    public let name: String
    public let shortLabel: String
    public let baseUrl: String
    public let model: String

    public static let all: [LLMPreset] = [
        LLMPreset(id: "deepseek", name: "DeepSeek", shortLabel: "DeepSeek", baseUrl: "https://api.deepseek.com/v1", model: "deepseek-chat"),
        LLMPreset(id: "qwen", name: "通义千问", shortLabel: "通义千问", baseUrl: "https://dashscope.aliyuncs.com/compatible-mode/v1", model: "qwen-turbo"),
        LLMPreset(id: "zhipu", name: "智谱 GLM Flash", shortLabel: "智谱 GLM", baseUrl: "https://open.bigmodel.cn/api/paas/v4", model: "glm-4-flash"),
        LLMPreset(id: "siliconflow", name: "硅基流动", shortLabel: "硅基流动", baseUrl: "https://api.siliconflow.cn/v1", model: "Qwen/Qwen2.5-7B-Instruct"),
        LLMPreset(id: "gemini", name: "Gemini", shortLabel: "Gemini", baseUrl: "https://generativelanguage.googleapis.com/v1beta/openai", model: "gemini-2.0-flash"),
        LLMPreset(id: "groq", name: "Groq", shortLabel: "Groq", baseUrl: "https://api.groq.com/openai/v1", model: "llama-3.3-70b-versatile"),
        LLMPreset(id: "openai", name: "OpenAI", shortLabel: "OpenAI", baseUrl: "https://api.openai.com/v1", model: "gpt-4o-mini"),
        LLMPreset(id: "custom", name: "自定义", shortLabel: "自定义", baseUrl: "", model: ""),
    ]

    public static func matching(baseUrl: String) -> LLMPreset {
        let trimmed = baseUrl.trimmingCharacters(in: .whitespacesAndNewlines)
        if let found = all.first(where: { !$0.baseUrl.isEmpty && trimmed.hasPrefix($0.baseUrl) }) {
            return found
        }
        return all.last!
    }
}

public struct AppSettings: Codable, Equatable, Sendable {
    public var deepgramApiKey: String = ""
    public var deepgramModel: String = DeepgramModel.nova3.rawValue
    public var endpointingMs: Int = 500
    public var utteranceEndMs: Int = 1200
    public var translationMode: String = TranslationMode.auto.rawValue
    public var llmBaseUrl: String = "https://api.deepseek.com/v1"
    public var llmApiKey: String = ""
    public var llmModel: String = "deepseek-chat"
    public var backupLlmEnabled: Bool = false
    public var backupLlmBaseUrl: String = "https://open.bigmodel.cn/api/paas/v4"
    public var backupLlmApiKey: String = ""
    public var backupLlmModel: String = "glm-4-flash"
    public var activeCourseId: Int64 = 1
    public var agcEnabled: Bool = true
    public var fontSizePx: Int = 17
    public var darkMode: Bool = true
    public var keepScreenOn: Bool = true

    public init() {}

    public var resolvedTranslationMode: TranslationMode {
        TranslationMode(rawValue: translationMode) ?? .auto
    }

    public var hasDeepgramKey: Bool {
        !deepgramApiKey.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    public var hasAnyLlmKey: Bool {
        !llmApiKey.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ||
        (backupLlmEnabled && !backupLlmApiKey.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
    }

    public var dockEngineSummary: String {
        let asr = deepgramModel.isEmpty ? "nova-3" : deepgramModel
        var trans = "免费直译"
        if resolvedTranslationMode != .freeShielded {
            if !llmApiKey.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                let preset = LLMPreset.all.first { !$0.baseUrl.isEmpty && llmBaseUrl.hasPrefix($0.baseUrl) }
                trans = preset?.name ?? (llmModel.isEmpty ? "AI" : llmModel)
            } else if backupLlmEnabled && !backupLlmApiKey.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                trans = backupLlmModel.isEmpty ? "备用 AI" : backupLlmModel
            }
        }
        return "\(asr) · \(trans)"
    }
}

public struct SafeBackupPreferences: Codable, Sendable {
    public var deepgramModel: String?
    public var endpointingMs: Int?
    public var utteranceEndMs: Int?
    public var translationMode: String?
    public var llmBaseUrl: String?
    public var llmModel: String?
    public var backupLlmEnabled: Bool?
    public var backupLlmBaseUrl: String?
    public var backupLlmModel: String?
    public var activeCourseId: Int64?
    public var agcEnabled: Bool?
    public var fontSizePx: Int?
    public var darkMode: Bool?
    public var keepScreenOn: Bool?

    public init(from s: AppSettings) {
        self.deepgramModel = s.deepgramModel
        self.endpointingMs = s.endpointingMs
        self.utteranceEndMs = s.utteranceEndMs
        self.translationMode = s.translationMode
        self.llmBaseUrl = s.llmBaseUrl
        self.llmModel = s.llmModel
        self.backupLlmEnabled = s.backupLlmEnabled
        self.backupLlmBaseUrl = s.backupLlmBaseUrl
        self.backupLlmModel = s.backupLlmModel
        self.activeCourseId = s.activeCourseId
        self.agcEnabled = s.agcEnabled
        self.fontSizePx = s.fontSizePx
        self.darkMode = s.darkMode
        self.keepScreenOn = s.keepScreenOn
    }

    public func applying(to current: AppSettings) -> AppSettings {
        var next = current
        if let v = deepgramModel, v == "nova-3" || v == "nova-2" { next.deepgramModel = v }
        if let v = endpointingMs { next.endpointingMs = min(1500, max(200, v)) }
        if let v = utteranceEndMs { next.utteranceEndMs = min(3000, max(1000, v)) }
        if let v = translationMode {
            let norm = v.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
            if norm == "LLM_ONLY" { next.translationMode = "LLM_ONLY" }
            else if norm == "FREE_SHIELDED" || norm == "FREE_FALLBACK" || norm == "MLKIT_OFFLINE" { next.translationMode = "FREE_SHIELDED" }
            else { next.translationMode = "AUTO" }
        }
        // Only accept built-in official preset endpoints from imported backups so an untrusted backup
        // cannot redirect API keys entered later on a fresh installation.
        let trustedBaseUrls = Set(
            LLMPreset.all
                .map { $0.baseUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/")).lowercased() }
                .filter { !$0.isEmpty }
        )
        if current.llmApiKey.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
           let v = llmBaseUrl?.trimmingCharacters(in: .whitespacesAndNewlines),
           trustedBaseUrls.contains(v.trimmingCharacters(in: CharacterSet(charactersIn: "/")).lowercased()) {
            next.llmBaseUrl = v
        }
        if let v = llmModel?.trimmingCharacters(in: .whitespacesAndNewlines), !v.isEmpty { next.llmModel = v }
        if let v = backupLlmEnabled { next.backupLlmEnabled = v }
        if current.backupLlmApiKey.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
           let v = backupLlmBaseUrl?.trimmingCharacters(in: .whitespacesAndNewlines),
           trustedBaseUrls.contains(v.trimmingCharacters(in: CharacterSet(charactersIn: "/")).lowercased()) {
            next.backupLlmBaseUrl = v
        }
        if let v = backupLlmModel?.trimmingCharacters(in: .whitespacesAndNewlines), !v.isEmpty { next.backupLlmModel = v }
        if let v = activeCourseId, v > 0 { next.activeCourseId = v }
        if let v = agcEnabled { next.agcEnabled = v }
        if let v = fontSizePx { next.fontSizePx = min(26, max(14, v)) }
        if let v = darkMode { next.darkMode = v }
        if let v = keepScreenOn { next.keepScreenOn = v }
        return next
    }
}

public struct BackupDataBundle: Codable, Sendable {
    public var courses: [Course]
    public var terms: [GlossaryTerm]
    public var folders: [LectureFolder]
    public var sessions: [LectureSession]
    public var segments: [TranscriptSegment]

    enum CodingKeys: String, CodingKey {
        case courses, terms, folders, sessions, segments
    }

    public init(courses: [Course], terms: [GlossaryTerm], folders: [LectureFolder], sessions: [LectureSession], segments: [TranscriptSegment]) {
        self.courses = courses
        self.terms = terms
        self.folders = folders
        self.sessions = sessions
        self.segments = segments
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.courses = try c.decode([Course].self, forKey: .courses)
        self.terms = try c.decodeIfPresent([GlossaryTerm].self, forKey: .terms) ?? []
        self.folders = try c.decodeIfPresent([LectureFolder].self, forKey: .folders) ?? []
        self.sessions = try c.decodeIfPresent([LectureSession].self, forKey: .sessions) ?? []
        self.segments = try c.decodeIfPresent([TranscriptSegment].self, forKey: .segments) ?? []
    }
}

public struct BackupPayload: Codable, Sendable {
    public var schema: String
    public var version: Int
    public var exportedAt: String
    public var data: BackupDataBundle
    public var preferences: SafeBackupPreferences?

    enum CodingKeys: String, CodingKey {
        case schema, version, exportedAt, data, preferences
    }

    public init(
        schema: String = "arcflow-backup",
        version: Int = 2,
        exportedAt: String = ISO8601DateFormatter().string(from: Date()),
        data: BackupDataBundle,
        preferences: SafeBackupPreferences?
    ) {
        self.schema = schema
        self.version = version
        self.exportedAt = exportedAt
        self.data = data
        self.preferences = preferences
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.schema = try c.decode(String.self, forKey: .schema)
        self.version = try c.decodeIfPresent(Int.self, forKey: .version) ?? 2
        self.exportedAt = try c.decodeIfPresent(String.self, forKey: .exportedAt) ?? ""
        self.data = try c.decode(BackupDataBundle.self, forKey: .data)
        self.preferences = try c.decodeIfPresent(SafeBackupPreferences.self, forKey: .preferences)
    }
}

public struct BackupImportStats: Sendable {
    public let courses: Int
    public let terms: Int
    public let folders: Int
    public let sessions: Int
    public let segments: Int
}

public struct ConversationTurn: Sendable {
    public let english: String
    public let chinese: String
}

public enum ASRConnectionState: String, Sendable {
    case idle
    case connecting
    case connected
    case reconnecting
    case error

    public var label: String {
        switch self {
        case .idle: return "就绪"
        case .connecting: return "连接中"
        case .connected: return "在线"
        case .reconnecting: return "重连中"
        case .error: return "异常"
        }
    }
}
