import Foundation
import Observation
import SwiftUI
import UIKit

public enum ActiveWorkspaceView: Equatable {
    case live
    case detail(Int64)
    case glossary
}

public enum SettingsPane: String, CaseIterable, Identifiable {
    case asr
    case llm
    case general

    public var id: String { rawValue }
    public var title: String {
        switch self {
        case .asr: return "语音识别"
        case .llm: return "翻译引擎"
        case .general: return "通用"
        }
    }
    public var systemImage: String {
        switch self {
        case .asr: return "mic"
        case .llm: return "sparkles"
        case .general: return "slider.horizontal.3"
        }
    }
}

public struct DateSessionGroup: Identifiable {
    public let id: String
    public let title: String
    public let sessions: [LectureSession]
}

@MainActor
@Observable
public final class ArcFlowStore {
    public let db: ArcFlowDatabase

    // Persisted settings & core collections
    public var settings: AppSettings
    public var courses: [Course] = []
    public var folders: [LectureFolder] = []
    public var allTerms: [GlossaryTerm] = []
    public var sessions: [LectureSession] = []

    // Navigation & UI state
    public var activeView: ActiveWorkspaceView = .live
    public var isSidebarOpen: Bool = false
    public var activeFolderId: Int64? = nil
    public var glossaryCourseId: Int64? = nil
    public var sidebarSearchQuery: String = ""
    public var sidebarSearchMatchedSessionIds: Set<Int64> = []

    // Settings sheet
    public var isSettingsPresented: Bool = false
    public var settingsPane: SettingsPane = .asr

    // Live classroom state
    public var isRunning: Bool = false
    public var isPaused: Bool = false
    public var isStarting: Bool = false
    public var isStopping: Bool = false
    public var liveSessionId: Int64? = nil
    public var liveCourseId: Int64 = 1
    public var liveCourseName: String = ""
    public var liveSegments: [TranscriptSegment] = []
    public var interimText: String = "正在聆听…"
    public var elapsedSeconds: Int = 0
    public var asrState: ASRConnectionState = .idle
    public var statusMessage: String = ""
    public var currentRms: Float = 0

    // Detail view state
    public var detailSession: LectureSession? = nil
    public var detailSegments: [TranscriptSegment] = []
    public var detailStarredOnly: Bool = false
    public var isDetailFindOpen: Bool = false
    public var detailSearchQuery: String = ""
    public var detailFindMatchIds: [Int64] = []
    public var detailFindIndex: Int = 0
    public var isBatchPolishing: Bool = false
    public var batchPolishProgress: String = ""

    // AI Summary Sheet
    public var isSummarySheetPresented: Bool = false
    public var isSummaryGenerating: Bool = false
    public var isSummaryEditing: Bool = false

    // Active modals / sheets
    public var inspectedTerm: MatchedTermRef? = nil
    public var editingNoteSegment: TranscriptSegment? = nil
    public var renamingSession: LectureSession? = nil
    public var movingSession: LectureSession? = nil
    public var changingCourseSession: LectureSession? = nil
    public var exportingSession: LectureSession? = nil
    public var renamingFolder: LectureFolder? = nil
    public var isNewFolderPresented: Bool = false
    public var shareExportURL: URL? = nil
    public var isShareSheetPresented: Bool = false

    // Toast
    public var toastMessage: String? = nil

    // Internal live pipeline components
    private let assembler = UtteranceAssembler()
    private var audioService: AudioCaptureService?
    private var deepgramClient: DeepgramStreamingClient?
    private var liveTimerTask: Task<Void, Never>?
    private var toastTask: Task<Void, Never>?
    private var searchTask: Task<Void, Never>?
    private var detailLoadTask: Task<Void, Never>?
    private var courseGlossary: [GlossaryTerm] = []
    private var recentTurns: [ConversationTurn] = []
    private var seqCounter: Int = 0
    private var socketBaseOffsetMs: Int = 0
    private var lastUtteranceOffsetMs: Int = 0
    private var inFlightTasks: [UUID: Task<Void, Never>] = [:]

    public var palette: ArcPalette {
        ArcPalette.current(isDark: settings.darkMode)
    }

    public var activeCourse: Course? {
        courses.first { $0.id == settings.activeCourseId } ?? courses.first
    }

    public var activeFolder: LectureFolder? {
        guard let fid = activeFolderId else { return nil }
        return folders.first { $0.id == fid }
    }

    public var isLiveEmpty: Bool {
        !isRunning && liveSegments.isEmpty
    }

    public init(database: ArcFlowDatabase = ArcFlowDatabase()) {
        self.db = database
        self.settings = SettingsStore.load()
    }

    // MARK: - Bootstrap

    public func bootstrap() async {
        do {
            try await db.initialize()
            await reloadAll()
            #if DEBUG
            if ProcessInfo.processInfo.arguments.contains("-ui-preview-seed") {
                await seedPreviewDataIfNeeded()
            }
            #endif
        } catch {
            showToast("初始化失败：\(error.localizedDescription)")
        }
    }

    public func reloadAll() async {
        do {
            courses = try await db.getCourses()
            allTerms = try await db.getAllTerms()
            folders = try await db.getFolders()
            sessions = try await db.getSessions()

            if !courses.contains(where: { $0.id == settings.activeCourseId }), let first = courses.first {
                updateSettings { $0.activeCourseId = first.id }
            }
            if glossaryCourseId == nil || !courses.contains(where: { $0.id == glossaryCourseId }) {
                glossaryCourseId = settings.activeCourseId
            }
            if let fid = activeFolderId, !folders.contains(where: { $0.id == fid }) {
                activeFolderId = nil
            }
            if case .detail(let sid) = activeView {
                await loadDetail(sessionId: sid)
            }
        } catch {
            showToast("加载数据失败：\(error.localizedDescription)")
        }
    }

    // MARK: - Settings

    public func updateSettings(_ mutate: (inout AppSettings) -> Void) {
        mutate(&settings)
        SettingsStore.save(settings)
        audioService?.agcEnabled = settings.agcEnabled
        updateIdleTimer()
    }

    public func toggleTheme() {
        ArcHaptics.light()
        updateSettings { $0.darkMode.toggle() }
    }

    public func adjustFontSize(delta: Int) {
        ArcHaptics.light()
        updateSettings { $0.fontSizePx = min(26, max(14, $0.fontSizePx + delta)) }
    }

    public func openSettings(pane: SettingsPane? = nil) {
        if let pane {
            settingsPane = pane
        } else if !settings.hasDeepgramKey {
            settingsPane = .asr
        }
        isSidebarOpen = false
        isSettingsPresented = true
    }

    private func updateIdleTimer() {
        UIApplication.shared.isIdleTimerDisabled = isRunning && settings.keepScreenOn
    }

    // MARK: - Toast

    public func showToast(_ message: String) {
        toastMessage = message
        toastTask?.cancel()
        toastTask = Task {
            try? await Task.sleep(nanoseconds: 2_400_000_000)
            guard !Task.isCancelled else { return }
            withAnimation(.easeOut(duration: 0.2)) {
                toastMessage = nil
            }
        }
    }

    // MARK: - Navigation

    public func goToLive(resetIfIdle: Bool = false, clearFolder: Bool = false) {
        if clearFolder && !isRunning {
            activeFolderId = nil
        }
        if resetIfIdle && !isRunning && !liveSegments.isEmpty {
            resetLiveCanvas()
        }
        closeDetailFindBar()
        activeView = .live
        withAnimation(.spring(response: 0.34, dampingFraction: 0.88)) {
            isSidebarOpen = false
        }
    }

    public func goToGlossary() {
        closeDetailFindBar()
        activeView = .glossary
        withAnimation(.spring(response: 0.34, dampingFraction: 0.88)) {
            isSidebarOpen = false
        }
    }

    public func selectActiveFolder(_ folderId: Int64?) {
        if isRunning {
            showToast("请先结束当前录制再切换文件夹")
            return
        }
        activeFolderId = folderId
        if !liveSegments.isEmpty {
            resetLiveCanvas()
        }
        activeView = .live
        withAnimation(.spring(response: 0.34, dampingFraction: 0.88)) {
            isSidebarOpen = false
        }
    }

    public func openSessionDetail(_ sessionId: Int64) {
        closeDetailFindBar()
        detailStarredOnly = false
        isSummaryEditing = false
        isSummaryGenerating = false
        activeView = .detail(sessionId)
        withAnimation(.spring(response: 0.34, dampingFraction: 0.88)) {
            isSidebarOpen = false
        }
        detailLoadTask?.cancel()
        detailLoadTask = Task { [weak self] in
            await self?.loadDetail(sessionId: sessionId)
        }
    }

    public func loadDetail(sessionId: Int64) async {
        do {
            guard let sess = try await db.getSession(id: sessionId) else {
                guard activeView == .detail(sessionId) else { return }
                activeView = .live
                detailSession = nil
                detailSegments = []
                return
            }
            let segs = try await db.getSegments(sessionId: sessionId)
            guard !Task.isCancelled, activeView == .detail(sessionId) else { return }
            detailSession = sess
            detailSegments = segs
            if isDetailFindOpen && !detailSearchQuery.isEmpty {
                recomputeDetailFindMatches()
            }
        } catch {
            showToast("读取课堂记录失败：\(error.localizedDescription)")
        }
    }

    public func resetLiveCanvas() {
        guard !isRunning else { return }
        liveSessionId = nil
        liveSegments = []
        recentTurns = []
        elapsedSeconds = 0
        asrState = .idle
        statusMessage = ""
        interimText = "正在聆听…"
        currentRms = 0
    }

    // MARK: - Glossary Helpers

    public func courseAndGeneralTerms(for courseId: Int64) -> (courseTerms: [GlossaryTerm], generalTerms: [GlossaryTerm]) {
        let courseTerms = allTerms.filter { $0.courseId == courseId }
        let generalId = courses.first(where: \.isGeneral)?.id
        let generalTerms = (generalId != nil && generalId != courseId)
            ? allTerms.filter { $0.courseId == generalId }
            : []
        return (courseTerms, generalTerms)
    }

    public func keytermBudget(for courseId: Int64) -> KeytermBudgetResult {
        let (ct, gt) = courseAndGeneralTerms(for: courseId)
        return KeytermBudgeter.selectBudget(courseTerms: ct, generalTerms: gt, model: settings.deepgramModel)
    }

    // MARK: - Sidebar Search & Grouping

    public func updateSidebarSearch(_ query: String) {
        sidebarSearchQuery = query
        searchTask?.cancel()
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else {
            sidebarSearchMatchedSessionIds = []
            return
        }
        searchTask = Task {
            try? await Task.sleep(nanoseconds: 140_000_000)
            guard !Task.isCancelled else { return }
            let matched = (try? await db.searchSessionIdsMatching(query: trimmed)) ?? []
            if !Task.isCancelled {
                sidebarSearchMatchedSessionIds = matched
            }
        }
    }

    public var filteredSidebarSessions: [LectureSession] {
        let q = sidebarSearchQuery.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard !q.isEmpty else { return sessions }
        return sessions.filter { s in
            s.title.lowercased().contains(q)
                || s.courseName.lowercased().contains(q)
                || s.summaryMarkdown.lowercased().contains(q)
                || sidebarSearchMatchedSessionIds.contains(s.id)
        }
    }

    public var rootDateGroups: [DateSessionGroup] {
        let q = sidebarSearchQuery.trimmingCharacters(in: .whitespacesAndNewlines)
        let validFolderIds = Set(folders.map(\.id))
        let list: [LectureSession]
        if q.isEmpty {
            list = sessions.filter { s in
                guard let fid = s.folderId else { return true }
                return !validFolderIds.contains(fid)
            }
        } else {
            list = filteredSidebarSessions
        }

        let order = ["今天", "昨天", "近 7 天", "更早"]
        var buckets: [String: [LectureSession]] = [:]
        for s in list {
            let label = Self.dateGroupLabel(timestampMs: s.startedAt)
            buckets[label, default: []].append(s)
        }
        return order.compactMap { label in
            guard let items = buckets[label], !items.isEmpty else { return nil }
            return DateSessionGroup(id: label, title: label, sessions: items)
        }
    }

    public func sessions(in folderId: Int64) -> [LectureSession] {
        sessions.filter { $0.folderId == folderId }
    }

    private static func dateGroupLabel(timestampMs: Int64) -> String {
        let cal = Calendar.current
        let date = Date(timeIntervalSince1970: Double(timestampMs) / 1000.0)
        if cal.isDateInToday(date) { return "今天" }
        if cal.isDateInYesterday(date) { return "昨天" }
        let startToday = cal.startOfDay(for: Date())
        if let weekAgo = cal.date(byAdding: .day, value: -6, to: startToday), date >= weekAgo {
            return "近 7 天"
        }
        return "更早"
    }

    // MARK: - Live Lecture Recording Pipeline

    public func startLecture() async {
        guard !isRunning && !isStarting && !isStopping else { return }
        guard settings.hasDeepgramKey else {
            openSettings(pane: .asr)
            showToast("请先配置 Deepgram API Key")
            return
        }

        ArcHaptics.medium()
        isStarting = true
        defer { isStarting = false }

        let course = activeCourse ?? Course(id: 1, name: "EE & EV")
        liveCourseId = course.id
        liveCourseName = course.name

        let (courseTerms, generalTerms) = courseAndGeneralTerms(for: course.id)
        var seen = Set<String>()
        courseGlossary = (courseTerms + generalTerms).filter { seen.insert($0.englishTerm.lowercased()).inserted }
        let keytermItems = KeytermBudgeter.buildQueryItems(courseTerms: courseTerms, generalTerms: generalTerms, model: settings.deepgramModel)

        let capturer = AudioCaptureService()
        let client = DeepgramStreamingClient()
        capturer.agcEnabled = settings.agcEnabled
        capturer.onFrame = { [weak self, weak capturer, weak client] pcmData, rms in
            Task { @MainActor [weak self] in
                guard let self else { return }
                self.currentRms = self.isPaused ? 0 : rms
            }
            if let pcmData, let capturer, !capturer.isPaused {
                let sent = client?.sendAudio(pcmData) ?? false
                if !sent {
                    capturer.bufferUnsentFrame(pcmData)
                }
            }
        }
        capturer.onError = { [weak self] msg in
            Task { @MainActor [weak self] in
                guard let self else { return }
                self.asrState = .error
                self.statusMessage = msg
            }
        }

        do {
            try await capturer.start()
        } catch {
            showToast(error.localizedDescription)
            asrState = .error
            statusMessage = error.localizedDescription
            return
        }
        audioService = capturer

        elapsedSeconds = 0
        seqCounter = 0
        liveSegments = []
        recentTurns = []
        socketBaseOffsetMs = 0
        lastUtteranceOffsetMs = 0
        inFlightTasks.removeAll()
        isRunning = true
        isPaused = false
        interimText = "正在聆听…"
        assembler.reset()
        updateIdleTimer()

        let title = generateCleanSessionTitle(base: liveCourseName)
        let targetFolderId = activeFolder?.id
        if let f = activeFolder, f.collapsed {
            try? await db.updateFolder(id: f.id, collapsed: false)
        }

        do {
            let sid = try await db.createSession(
                courseId: liveCourseId,
                courseName: liveCourseName,
                title: title,
                folderId: targetFolderId
            )
            liveSessionId = sid
            sessions = try await db.getSessions()
            folders = try await db.getFolders()
        } catch {
            capturer.stop()
            audioService = nil
            isRunning = false
            isPaused = false
            asrState = .error
            statusMessage = "创建课堂记录失败：\(error.localizedDescription)"
            updateIdleTimer()
            showToast(statusMessage)
            return
        }

        asrState = .connecting
        statusMessage = ""

        client.onEvent = { [weak self] event in
            Task { @MainActor [weak self] in
                self?.handleDeepgramEvent(event)
            }
        }
        client.onStateChange = { [weak self] st, msg in
            Task { @MainActor [weak self] in
                guard let self else { return }
                self.asrState = st
                self.statusMessage = (st == .error || st == .reconnecting) ? msg : ""
            }
        }
        client.onReconnectReplay = { [weak self, weak capturer] isReconnect in
            guard let capturer else { return nil }
            let unsent = capturer.drainUnsentAudio()
            if isReconnect {
                let replayMs = unsent.count / 32
                Task { @MainActor [weak self] in
                    guard let self else { return }
                    self.socketBaseOffsetMs = max(self.lastUtteranceOffsetMs, max(0, self.elapsedSeconds * 1000 - replayMs))
                }
            }
            return unsent
        }
        deepgramClient = client

        client.connect(config: DeepgramConfig(
            apiKey: settings.deepgramApiKey,
            model: settings.deepgramModel,
            endpointingMs: settings.endpointingMs,
            utteranceEndMs: settings.utteranceEndMs,
            keytermItems: keytermItems
        ))

        liveTimerTask?.cancel()
        liveTimerTask = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(nanoseconds: 1_000_000_000)
                guard !Task.isCancelled, let self else { break }
                if self.isRunning && !self.isPaused {
                    self.elapsedSeconds += 1
                    if let sid = self.liveSessionId, self.elapsedSeconds % 5 == 0 {
                        await self.syncLiveSessionMeta(sessionId: sid)
                    }
                }
            }
        }
    }

    public func togglePause() {
        guard isRunning && !isStopping else { return }
        ArcHaptics.light()
        isPaused.toggle()
        audioService?.isPaused = isPaused
        if isPaused {
            let fallback = max(lastUtteranceOffsetMs, elapsedSeconds * 1000)
            if let flushed = assembler.flushAll(fallbackOffsetMs: fallback) {
                persistAndTranslate(flushed)
            }
            currentRms = 0
            interimText = "已暂停"
        } else {
            interimText = "正在聆听…"
        }
    }

    public func stopLecture() async {
        guard isRunning && !isStopping else { return }
        ArcHaptics.medium()
        isStopping = true
        defer { isStopping = false }

        liveTimerTask?.cancel()
        liveTimerTask = nil

        audioService?.stop()
        audioService = nil

        if let client = deepgramClient {
            await client.finalizeAndDisconnect(drainWaitMs: 420)
            deepgramClient = nil
        }

        let fallback = max(lastUtteranceOffsetMs, elapsedSeconds * 1000)
        if let flushed = assembler.flushAll(fallbackOffsetMs: fallback) {
            persistAndTranslate(flushed)
        }

        // Wait up to 14s for in-flight translations; cancel any stragglers after timeout
        let pending = Array(inFlightTasks.values)
        if !pending.isEmpty {
            await withTaskGroup(of: Void.self) { group in
                group.addTask {
                    for t in pending { await t.value }
                }
                group.addTask {
                    try? await Task.sleep(nanoseconds: 14_000_000_000)
                }
                await group.next()
                group.cancelAll()
            }
            for t in pending { t.cancel() }
        }

        let finalCount = liveSegments.count
        let endedSessionId = liveSessionId
        let endedCourseName = liveCourseName
        let endedSegments = liveSegments
        var expectedTitle = ""

        if let sid = endedSessionId, var sess = try? await db.getSession(id: sid) {
            expectedTitle = sess.title
            sess.endedAt = Int64(Date().timeIntervalSince1970 * 1000)
            sess.durationSec = elapsedSeconds
            sess.segmentCount = finalCount
            try? await db.updateSession(sess)
        }

        isRunning = false
        isPaused = false
        asrState = .idle
        statusMessage = ""
        currentRms = 0
        updateIdleTimer()

        await reloadAll()
        ArcHaptics.success()
        showToast("已保存（\(finalCount) 句）")

        if let sid = endedSessionId, !endedSegments.isEmpty {
            Task { [weak self] in
                await self?.autoTitleSessionInBackground(
                    sessionId: sid,
                    courseName: endedCourseName,
                    segments: endedSegments,
                    expectedTitle: expectedTitle
                )
            }
        }
    }

    public func starLatestSegment() async {
        guard let latest = liveSegments.last else {
            showToast("暂无可标记句子")
            return
        }
        await toggleSegmentStar(latest)
        showToast(latest.isStarred ? "已取消重点" : "已标重点")
    }

    private func computeMonotonicOffsetMs(eventSec: Double, advanceFloor: Bool) -> Int {
        let rawMs = (eventSec.isFinite && eventSec >= 0)
            ? socketBaseOffsetMs + Int((eventSec * 1000.0).rounded())
            : max(0, elapsedSeconds * 1000)
        let mono = max(lastUtteranceOffsetMs, rawMs)
        if advanceFloor { lastUtteranceOffsetMs = mono }
        return mono
    }

    private func handleDeepgramEvent(_ event: DeepgramEvent) {
        switch event {
        case let .results(transcript, _, isFinal, speechFinal, startSec, _):
            let offsetMs = computeMonotonicOffsetMs(eventSec: startSec, advanceFloor: isFinal)
            let out = assembler.onTranscript(
                transcript: transcript,
                isFinal: isFinal,
                speechFinal: speechFinal,
                eventStartOffsetMs: offsetMs
            )
            interimText = isPaused ? "已暂停" : (out.interimDisplayText.isEmpty ? "正在聆听…" : out.interimDisplayText)
            if let utt = out.finalizedUtterance {
                persistAndTranslate(utt)
            }
        case let .utteranceEnd(lastWordEndSec):
            let fallback = computeMonotonicOffsetMs(eventSec: lastWordEndSec, advanceFloor: true)
            let out = assembler.onUtteranceEnd(fallbackOffsetMs: fallback)
            interimText = out.interimDisplayText.isEmpty ? "正在聆听…" : out.interimDisplayText
            if let utt = out.finalizedUtterance {
                persistAndTranslate(utt)
            }
        case let .error(message, _):
            asrState = .error
            statusMessage = message
        case .metadata, .unknown:
            break
        }
    }

    private func persistAndTranslate(_ utterance: FinalizedUtterance) {
        guard let sid = liveSessionId else { return }
        let cName = liveCourseName
        let glossarySnap = courseGlossary
        let settingsSnap = settings
        let taskId = UUID()

        let task = Task { [weak self] in
            defer {
                Task { @MainActor [weak self] in
                    self?.inFlightTasks.removeValue(forKey: taskId)
                }
            }
            guard let self else { return }

            let matchRes = GlossaryMatcher.match(text: utterance.text, glossary: glossarySnap)
            let jsonData = (try? JSONEncoder().encode(matchRes.matchedTerms)) ?? Data("[]".utf8)
            let matchedJson = String(data: jsonData, encoding: .utf8) ?? "[]"

            self.seqCounter += 1
            var seg = TranscriptSegment(
                sessionId: sid,
                seqIndex: self.seqCounter,
                startOffsetMs: utterance.startOffsetMs,
                englishText: utterance.text,
                chineseText: "翻译中…",
                matchedTermsJson: matchedJson,
                isStarred: false,
                userNote: "",
                translationEngine: ""
            )

            if let newId = try? await self.db.addSegment(seg) {
                seg.id = newId
            }
            self.liveSegments.append(seg)
            await self.syncLiveSessionMeta(sessionId: sid)

            let outcome = await TranslatorService.translateSegment(
                englishText: utterance.text,
                courseName: cName,
                matchedTerms: matchRes.matchedTerms,
                recentContext: Array(self.recentTurns.suffix(4)),
                settings: settingsSnap
            )

            guard !Task.isCancelled else { return }
            try? await self.db.updateSegmentTranslation(
                id: seg.id,
                chineseText: outcome.chineseText,
                matchedTermsJson: matchedJson,
                translationEngine: outcome.engineLabel
            )

            if let idx = self.liveSegments.firstIndex(where: { $0.id == seg.id }) {
                self.liveSegments[idx].chineseText = outcome.chineseText
                self.liveSegments[idx].translationEngine = outcome.engineLabel
                self.liveSegments[idx].matchedTermsJson = matchedJson
            }
            if !outcome.isError && !outcome.chineseText.isEmpty && self.liveSessionId == sid {
                self.recentTurns.append(ConversationTurn(english: utterance.text, chinese: outcome.chineseText))
                if self.recentTurns.count > 4 { self.recentTurns.removeFirst() }
            }
        }
        inFlightTasks[taskId] = task
    }

    private func syncLiveSessionMeta(sessionId: Int64) async {
        guard var sess = try? await db.getSession(id: sessionId) else { return }
        sess.durationSec = elapsedSeconds
        sess.segmentCount = liveSegments.count
        try? await db.updateSession(sess)
    }

    private func generateCleanSessionTitle(base: String) -> String {
        let clean = base.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "课堂记录" : base.trimmingCharacters(in: .whitespacesAndNewlines)
        let titles = Set(sessions.map { $0.title.trimmingCharacters(in: .whitespacesAndNewlines) })
        if !titles.contains(clean) { return clean }
        var n = 2
        while titles.contains("\(clean) \(n)") { n += 1 }
        return "\(clean) \(n)"
    }

    private func autoTitleSessionInBackground(sessionId: Int64, courseName: String, segments: [TranscriptSegment], expectedTitle: String) async {
        guard settings.hasAnyLlmKey else { return }
        let totalChars = segments.reduce(0) { $0 + $1.englishText.trimmingCharacters(in: .whitespacesAndNewlines).count }
        guard totalChars >= 20 else { return }
        do {
            let aiTitle = try await TranslatorService.generateLectureTitle(courseName: courseName, segments: segments, settings: settings)
            guard var current = try await db.getSession(id: sessionId) else { return }
            if !expectedTitle.isEmpty && current.title != expectedTitle { return }
            current.title = aiTitle
            try await db.updateSession(current)
            await reloadAll()
            showToast("已自动命名：\(aiTitle)")
        } catch {
            // Silent fallback to keep clean default title
        }
    }

    // MARK: - Segment Actions (Star / Note / Retranslate)

    public func toggleSegmentStar(_ seg: TranscriptSegment) async {
        ArcHaptics.light()
        var updated = seg
        updated.isStarred.toggle()
        try? await db.updateSegment(updated)
        applySegmentUpdateLocally(updated)
    }

    public func saveSegmentNote(_ seg: TranscriptSegment, note: String) async {
        var updated = seg
        updated.userNote = note.trimmingCharacters(in: .whitespacesAndNewlines)
        try? await db.updateSegment(updated)
        applySegmentUpdateLocally(updated)
    }

    public func retranslateSegment(_ seg: TranscriptSegment, courseId: Int64, courseName: String) async {
        let (ct, gt) = courseAndGeneralTerms(for: courseId)
        let matchRes = GlossaryMatcher.match(text: seg.englishText, glossary: ct + gt)
        let matchedJson = String(data: (try? JSONEncoder().encode(matchRes.matchedTerms)) ?? Data("[]".utf8), encoding: .utf8) ?? "[]"

        let sessionSegs = (try? await db.getSegments(sessionId: seg.sessionId)) ?? []
        let idx = sessionSegs.firstIndex(where: { $0.id == seg.id }) ?? 0
        let context: [ConversationTurn] = idx > 0
            ? sessionSegs[max(0, idx - 3)..<idx]
                .filter { !$0.isTranslating }
                .map { ConversationTurn(english: $0.englishText, chinese: $0.chineseText) }
            : []

        let outcome = await TranslatorService.translateSegment(
            englishText: seg.englishText,
            courseName: courseName,
            matchedTerms: matchRes.matchedTerms,
            recentContext: context,
            settings: settings
        )

        try? await db.updateSegmentTranslation(
            id: seg.id,
            chineseText: outcome.chineseText,
            matchedTermsJson: matchedJson,
            translationEngine: outcome.engineLabel
        )
        applyTranslationUpdateLocally(id: seg.id, chineseText: outcome.chineseText, engine: outcome.engineLabel, matchedTermsJson: matchedJson)
        showToast("已重译 · \(outcome.engineLabel)")
    }

    private func applyTranslationUpdateLocally(id: Int64, chineseText: String, engine: String, matchedTermsJson: String) {
        if let i = liveSegments.firstIndex(where: { $0.id == id }) {
            liveSegments[i].chineseText = chineseText
            liveSegments[i].translationEngine = engine
            liveSegments[i].matchedTermsJson = matchedTermsJson
        }
        if let i = detailSegments.firstIndex(where: { $0.id == id }) {
            detailSegments[i].chineseText = chineseText
            detailSegments[i].translationEngine = engine
            detailSegments[i].matchedTermsJson = matchedTermsJson
        }
    }

    private func applySegmentUpdateLocally(_ updated: TranscriptSegment) {
        if let i = liveSegments.firstIndex(where: { $0.id == updated.id }) {
            liveSegments[i] = updated
        }
        if let i = detailSegments.firstIndex(where: { $0.id == updated.id }) {
            detailSegments[i] = updated
        }
    }

    // MARK: - Session & Folder Management

    public func createFolder(name: String, selectAfter: Bool = true) async -> Int64? {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else {
            showToast("请输入文件夹名称")
            return nil
        }
        do {
            let newId = try await db.addFolder(name: trimmed)
            await reloadAll()
            if selectAfter && !isRunning {
                selectActiveFolder(newId)
            }
            showToast("已创建「\(trimmed)」")
            return newId
        } catch {
            showToast("创建失败：\(error.localizedDescription)")
            return nil
        }
    }

    public func renameFolder(_ folder: LectureFolder, to name: String) async {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        try? await db.updateFolder(id: folder.id, name: trimmed)
        await reloadAll()
    }

    public func toggleFolderCollapsed(_ folder: LectureFolder) async {
        try? await db.updateFolder(id: folder.id, collapsed: !folder.collapsed)
        await reloadAll()
    }

    public func deleteFolder(_ folder: LectureFolder) async {
        try? await db.deleteFolder(id: folder.id)
        if activeFolderId == folder.id { activeFolderId = nil }
        await reloadAll()
        showToast("已删除文件夹")
    }

    public func renameSession(_ session: LectureSession, to title: String) async {
        let trimmed = title.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        var updated = session
        updated.title = trimmed
        try? await db.updateSession(updated)
        await reloadAll()
    }

    public func aiTitleSession(_ session: LectureSession) async {
        guard settings.hasAnyLlmKey else {
            openSettings(pane: .llm)
            showToast("请先配置 LLM API Key")
            return
        }
        let segs = (try? await db.getSegments(sessionId: session.id)) ?? []
        guard !segs.isEmpty else {
            showToast("本节暂无转写内容")
            return
        }
        showToast("正在生成标题…")
        do {
            let title = try await TranslatorService.generateLectureTitle(courseName: session.courseName, segments: segs, settings: settings)
            var updated = session
            updated.title = title
            try await db.updateSession(updated)
            await reloadAll()
            showToast("已命名：\(title)")
        } catch {
            showToast("命名失败：\(error.localizedDescription)")
        }
    }

    public func moveSession(_ session: LectureSession, toFolderId folderId: Int64?) async {
        var updated = session
        updated.folderId = folderId
        try? await db.updateSession(updated)
        if let fid = folderId {
            try? await db.updateFolder(id: fid, collapsed: false)
        }
        await reloadAll()
        if let fid = folderId, let f = folders.first(where: { $0.id == fid }) {
            showToast("已移至「\(f.name)」")
        } else {
            showToast("已移出文件夹")
        }
    }

    public func changeSessionCourse(_ session: LectureSession, to course: Course) async {
        var updated = session
        updated.courseId = course.id
        updated.courseName = course.name
        try? await db.updateSession(updated)
        await reloadAll()
        showToast("已切换至「\(course.name)」")
    }

    public func deleteSession(_ session: LectureSession) async {
        try? await db.deleteSession(id: session.id)
        if case .detail(let sid) = activeView, sid == session.id {
            activeView = .live
            detailSession = nil
            detailSegments = []
        }
        if liveSessionId == session.id && !isRunning {
            resetLiveCanvas()
        }
        await reloadAll()
        showToast("已删除")
    }

    public func exportSession(_ session: LectureSession, format: ExportFormat) async {
        let segs = (try? await db.getSegments(sessionId: session.id)) ?? []
        do {
            let url = try LectureExporter.writeTemporaryFile(session: session, segments: segs, format: format)
            shareExportURL = url
            isShareSheetPresented = true
        } catch {
            showToast("导出失败：\(error.localizedDescription)")
        }
    }

    // MARK: - Detail Find Bar, Batch Polish & AI Summary

    public func openDetailFindBar() {
        isDetailFindOpen = true
        recomputeDetailFindMatches()
    }

    public func closeDetailFindBar() {
        isDetailFindOpen = false
        detailSearchQuery = ""
        detailFindMatchIds = []
        detailFindIndex = 0
    }

    public func recomputeDetailFindMatches() {
        let q = detailSearchQuery.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard !q.isEmpty else {
            detailFindMatchIds = []
            detailFindIndex = 0
            return
        }
        let displayed = detailStarredOnly ? detailSegments.filter(\.isStarred) : detailSegments
        detailFindMatchIds = displayed.compactMap { seg in
            let hit = seg.englishText.lowercased().contains(q)
                || seg.chineseText.lowercased().contains(q)
                || seg.userNote.lowercased().contains(q)
            return hit ? seg.id : nil
        }
        detailFindIndex = 0
    }

    public func stepDetailFind(delta: Int) {
        guard !detailFindMatchIds.isEmpty else { return }
        let n = detailFindMatchIds.count
        detailFindIndex = ((detailFindIndex + delta) % n + n) % n
    }

    public var currentDetailFindSegmentId: Int64? {
        guard detailFindIndex >= 0 && detailFindIndex < detailFindMatchIds.count else { return nil }
        return detailFindMatchIds[detailFindIndex]
    }

    public func batchPolishDetailSession() async {
        guard !isBatchPolishing, let sess = detailSession, !detailSegments.isEmpty else { return }
        guard settings.hasAnyLlmKey else {
            openSettings(pane: .llm)
            showToast("请先填写 LLM API Key")
            return
        }

        let degraded = detailSegments.filter(\.isDegraded)
        let targets = degraded.isEmpty ? detailSegments : degraded
        let (ct, gt) = courseAndGeneralTerms(for: sess.courseId)
        let glossary = ct + gt
        var polishSettings = settings
        polishSettings.translationMode = TranslationMode.llmOnly.rawValue

        isBatchPolishing = true
        defer {
            isBatchPolishing = false
            batchPolishProgress = ""
        }

        var okCount = 0
        var map = Dictionary(uniqueKeysWithValues: detailSegments.map { ($0.id, $0) })

        for (i, seg) in targets.enumerated() {
            batchPolishProgress = "\(i + 1)/\(targets.count)"
            let pos = detailSegments.firstIndex(where: { $0.id == seg.id }) ?? 0
            let ctx: [ConversationTurn] = pos > 0
                ? detailSegments[max(0, pos - 3)..<pos]
                    .compactMap { map[$0.id] }
                    .filter { !$0.isTranslating }
                    .map { ConversationTurn(english: $0.englishText, chinese: $0.chineseText) }
                : []
            let matchRes = GlossaryMatcher.match(text: seg.englishText, glossary: glossary)
            let outcome = await TranslatorService.translateSegment(
                englishText: seg.englishText,
                courseName: sess.courseName,
                matchedTerms: matchRes.matchedTerms,
                recentContext: ctx,
                settings: polishSettings
            )
            if !outcome.isError {
                okCount += 1
                let matchedJson = String(data: (try? JSONEncoder().encode(matchRes.matchedTerms)) ?? Data("[]".utf8), encoding: .utf8) ?? "[]"
                try? await db.updateSegmentTranslation(
                    id: seg.id,
                    chineseText: outcome.chineseText,
                    matchedTermsJson: matchedJson,
                    translationEngine: outcome.engineLabel
                )
                var updated = seg
                updated.chineseText = outcome.chineseText
                updated.translationEngine = outcome.engineLabel
                updated.matchedTermsJson = matchedJson
                map[seg.id] = updated
                applyTranslationUpdateLocally(id: seg.id, chineseText: outcome.chineseText, engine: outcome.engineLabel, matchedTermsJson: matchedJson)
            }
        }
        ArcHaptics.success()
        showToast("已精译 \(okCount)/\(targets.count) 句")
    }

    public func openOrGenerateSummary() {
        guard let sess = detailSession else { return }
        isSummaryEditing = false
        isSummarySheetPresented = true
        if sess.summaryMarkdown.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            Task { await generateSummary() }
        }
    }

    public func generateSummary() async {
        guard !isSummaryGenerating, let sess = detailSession else { return }
        let targetId = sess.id
        guard settings.hasAnyLlmKey else {
            isSummarySheetPresented = false
            openSettings(pane: .llm)
            showToast("请先配置 LLM API Key")
            return
        }
        isSummaryEditing = false
        isSummaryGenerating = true
        defer { isSummaryGenerating = false }

        do {
            let md = try await TranslatorService.generateLectureSummary(
                courseName: sess.courseName,
                sessionTitle: sess.title,
                segments: detailSegments,
                settings: settings
            )
            try await db.updateSessionSummary(id: targetId, summaryMarkdown: md)
            if detailSession?.id == targetId {
                detailSession?.summaryMarkdown = md
            }
            await reloadAll()
            ArcHaptics.success()
            showToast("AI 总结已生成")
        } catch {
            showToast("生成失败：\(error.localizedDescription)")
        }
    }

    public func saveSummaryMarkdown(_ markdown: String) async {
        guard let sess = detailSession else { return }
        let trimmed = markdown.trimmingCharacters(in: .whitespacesAndNewlines)
        try? await db.updateSessionSummary(id: sess.id, summaryMarkdown: trimmed)
        detailSession?.summaryMarkdown = trimmed
        isSummaryEditing = false
        await reloadAll()
        showToast("已保存")
    }

    // MARK: - Glossary CRUD

    public func addCourse(name: String, domain: String) async {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        if let newId = try? await db.addCourse(name: trimmed, domain: domain) {
            glossaryCourseId = newId
            await reloadAll()
            showToast("已创建 \(trimmed)")
        }
    }

    public func deleteCourse(_ course: Course) async {
        guard courses.count > 1 else {
            showToast("至少保留一个课程")
            return
        }
        if isRunning && liveCourseId == course.id {
            showToast("请先结束当前录制")
            return
        }
        let fallback = courses.first { $0.id != course.id }
        try? await db.deleteCourse(id: course.id)
        glossaryCourseId = fallback?.id
        if settings.activeCourseId == course.id, let fb = fallback {
            updateSettings { $0.activeCourseId = fb.id }
        }
        await reloadAll()
        showToast("已删除 \(course.name)")
    }

    public func saveTerm(_ term: GlossaryTerm) async {
        _ = try? await db.upsertTerm(term)
        await reloadAll()
        showToast("已保存 \(term.englishTerm)")
    }

    public func deleteTerm(_ term: GlossaryTerm) async {
        try? await db.deleteTerm(id: term.id)
        await reloadAll()
    }

    public func bulkInsertTerms(courseId: Int64, terms: [GlossaryTerm]) async -> Int {
        let added = (try? await db.bulkInsertTerms(courseId: courseId, terms: terms)) ?? 0
        await reloadAll()
        return added
    }

    // MARK: - Backup Export / Import (v2 WebUI compatible)

    public func buildBackupFile() async throws -> (URL, BackupPayload) {
        let payload = try await db.exportBackup(settings: settings)
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.prettyPrinted, .sortedKeys]
        let data = try encoder.encode(payload)
        let df = DateFormatter()
        df.dateFormat = "yyyyMMdd"
        let stamp = df.string(from: Date())
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("ArcFlow_backup_\(stamp).json")
        try data.write(to: url, options: .atomic)
        return (url, payload)
    }

    public func importBackup(from data: Data) async throws -> BackupImportStats {
        guard !isRunning else {
            throw DatabaseError.invalidBackup("请先结束当前录制再导入备份")
        }
        let payload = try JSONDecoder().decode(BackupPayload.self, from: data)
        let stats = try await db.importBackup(payload)
        if let prefs = payload.preferences {
            updateSettings { $0 = prefs.applying(to: $0) }
        }
        resetLiveCanvas()
        activeFolderId = nil
        activeView = .live
        detailSession = nil
        detailSegments = []
        await reloadAll()
        return stats
    }

    // MARK: - DEBUG Preview Seed (only triggered via explicit -ui-preview-seed launch arg)
    #if DEBUG
    private func seedPreviewDataIfNeeded() async {
        var previewSessionId = sessions.first?.id
        if sessions.isEmpty {
            let fid1 = (try? await db.addFolder(name: "电力电子 · 2026秋")) ?? nil
            _ = try? await db.addFolder(name: "EV 三电专题")
            let course = courses.first(where: { $0.name.contains("电力电子") }) ?? courses.first!
            if let sid = try? await db.createSession(
                courseId: course.id,
                courseName: course.name,
                title: "SiC MOSFET 逆变器与 FOC 矢量控制",
                folderId: fid1
            ) {
                previewSessionId = sid
                let samples: [(Int, String, String, Bool, String, String)] = [
                    (
                        12_000,
                        "In modern 800V architecture drivetrains, replacing silicon IGBT modules with SiC MOSFET significantly reduces switching loss and dead time distortion.",
                        "在现代 800V 高压架构（800V architecture）动力总成中，用碳化硅场效应管（SiC MOSFET）替代硅基绝缘栅双极型晶体管（IGBT）模块可显著降低开关损耗与死区时间畸变。",
                        true,
                        "期末高频考点：对比 SiC 与 IGBT 在高速轻载区的损耗分布",
                        "deepseek-chat"
                    ),
                    (
                        46_000,
                        "By applying the Clarke transformation and Park transformation, three-phase stator currents are projected onto the synchronous rotating d-q axis for decoupled FOC.",
                        "通过应用克拉克变换（Clarke transformation）和派克变换（Park transformation），三相定子电流被投影到同步旋转 d-q 轴（d-q axis）上，实现解耦的磁场定向控制（FOC）。",
                        false,
                        "",
                        "deepseek-chat"
                    ),
                    (
                        88_000,
                        "Above base speed, we inject negative d-axis current for flux weakening so the PMSM stays within the voltage ellipse limit generated by SVPWM.",
                        "高于基速后，我们注入负 d 轴电流进行弱磁控制（flux weakening），使永磁同步电机（PMSM）保持在空间矢量脉宽调制（SVPWM）所产生的电压极限圆内。",
                        false,
                        "",
                        "免费直译"
                    ),
                ]

                let (ct, gt) = courseAndGeneralTerms(for: course.id)
                let gloss = ct + gt

                for (idx, item) in samples.enumerated() {
                    let matched = GlossaryMatcher.match(text: item.1, glossary: gloss).matchedTerms
                    let json = String(data: (try? JSONEncoder().encode(matched)) ?? Data("[]".utf8), encoding: .utf8) ?? "[]"
                    let seg = TranscriptSegment(
                        sessionId: sid,
                        seqIndex: idx + 1,
                        startOffsetMs: item.0,
                        englishText: item.1,
                        chineseText: item.2,
                        matchedTermsJson: json,
                        isStarred: item.3,
                        userNote: item.4,
                        translationEngine: item.5
                    )
                    _ = try? await db.addSegment(seg)
                }

                if var sess = try? await db.getSession(id: sid) {
                    sess.durationSec = 2740
                    sess.segmentCount = samples.count
                    sess.summaryMarkdown = """
                    ## 本节核心脉络
                    - **800V 高压平台**：采用 `SiC MOSFET` 替代传统 `IGBT`，大幅降低高频 `switching loss` 与 `dead time` 谐波。
                    - **FOC 矢量控制**：借助 Clarke / Park 变换将三相交流量映射至同步旋转 $d$-$q$ 坐标系。
                    - **高速弱磁扩速**：在超过基速时注入 $i_d < 0$ 抵消永磁体磁链 $\\psi_f$，维持电压约束。

                    ## 关键公式与工程结论
                    PMSM 在同步旋转 $d$-$q$ 轴下的稳态电压方程与电磁转矩方程：

                    $$u_d = R_s i_d - \\omega_e L_q i_q, \\qquad u_q = R_s i_q + \\omega_e (L_d i_d + \\psi_f)$$

                    $$T_e = \\frac{3}{2} p \\left[ \\psi_f i_q + (L_d - L_q) i_d i_q \\right]$$

                    > 对于内置式永磁同步电机（IPMSM），因 $L_d < L_q$，负 $i_d$ 同时贡献正向磁阻转矩。

                    ## 本节专业词汇表
                    | 英文术语 | 中文规范译名 | 简要说明 |
                    | --- | --- | --- |
                    | SiC MOSFET | 碳化硅场效应管 | 宽禁带高压低损耗功率开关 |
                    | FOC | 磁场定向控制 | 同步旋转坐标系解耦矢量控制 |
                    | SVPWM | 空间矢量脉宽调制 | 直流母线电压利用率提升 15.47% |
                    """
                    try? await db.updateSession(sess)
                }

                _ = try? await db.createSession(
                    courseId: courses.last?.id ?? 1,
                    courseName: courses.last?.name ?? "动力电池与 BMS",
                    title: "EKF 扩展卡尔曼滤波与 SOC 估算",
                    folderId: nil
                )
                await reloadAll()
            }
        }

        let targetSid = sessions.first(where: { $0.title.contains("SiC MOSFET") })?.id ?? previewSessionId
        let args = ProcessInfo.processInfo.arguments
        updateSettings { $0.darkMode = !args.contains("-light-mode") }

        if args.contains("-open-detail"), let sid = targetSid {
            openSessionDetail(sid)
        } else if args.contains("-open-summary"), let sid = targetSid {
            openSessionDetail(sid)
            try? await Task.sleep(nanoseconds: 200_000_000)
            isSummarySheetPresented = true
        } else if args.contains("-open-sidebar") {
            isSidebarOpen = true
        } else if args.contains("-open-glossary") {
            activeView = .glossary
        } else if args.contains("-open-settings") {
            isSettingsPresented = true
        }
    }
    #endif
}
