import XCTest
@testable import ArcFlow

final class ArcFlowCoreTests: XCTestCase {

    func testKeytermBudgetNova3AndNova2() {
        let courseTerms = [
            GlossaryTerm(id: 1, courseId: 2, englishTerm: "SiC MOSFET", chineseTranslation: "碳化硅场效应管", keepEnglish: true, boostInAsr: true),
            GlossaryTerm(id: 2, courseId: 2, englishTerm: "PMSM", chineseTranslation: "永磁同步电机", keepEnglish: true, boostInAsr: true),
            GlossaryTerm(id: 3, courseId: 2, englishTerm: "ignored term", chineseTranslation: "忽略", keepEnglish: false, boostInAsr: false),
        ]
        let generalTerms = [
            GlossaryTerm(id: 4, courseId: 1, englishTerm: "pmsm", chineseTranslation: "重复大小写", keepEnglish: true, boostInAsr: true),
            GlossaryTerm(id: 5, courseId: 1, englishTerm: "impedance", chineseTranslation: "阻抗", keepEnglish: false, boostInAsr: true),
        ]

        let nova3 = KeytermBudgeter.selectBudget(courseTerms: courseTerms, generalTerms: generalTerms, model: "nova-3")
        XCTAssertTrue(nova3.isNova3)
        XCTAssertEqual(nova3.tokenLimit, 350)
        XCTAssertEqual(nova3.selectedTerms, ["SiC MOSFET", "PMSM", "impedance"])

        let q3 = KeytermBudgeter.buildQueryItems(courseTerms: courseTerms, generalTerms: generalTerms, model: "nova-3")
        XCTAssertEqual(q3.map(\.name), ["keyterm", "keyterm", "keyterm"])
        XCTAssertEqual(q3.map(\.value), ["SiC MOSFET", "PMSM", "impedance"])

        let q2 = KeytermBudgeter.buildQueryItems(courseTerms: courseTerms, generalTerms: generalTerms, model: "nova-2")
        XCTAssertEqual(q2.map(\.name), ["keywords", "keywords", "keywords"])
        XCTAssertEqual(q2.map(\.value), ["SiC MOSFET:2", "PMSM:2", "impedance:2"])
    }

    func testGlossaryLongestFirstAndShieldRestore() {
        let terms = [
            GlossaryTerm(id: 1, courseId: 2, englishTerm: "MOSFET", chineseTranslation: "场效应管", keepEnglish: true, boostInAsr: true),
            GlossaryTerm(id: 2, courseId: 2, englishTerm: "SiC MOSFET", chineseTranslation: "碳化硅场效应管", keepEnglish: true, boostInAsr: true),
            GlossaryTerm(id: 3, courseId: 2, englishTerm: "switching loss", chineseTranslation: "开关损耗", keepEnglish: false, boostInAsr: true),
        ]

        let sentence = "The SiC MOSFET reduces switching loss dramatically."
        let match = GlossaryMatcher.match(text: sentence, glossary: terms)
        XCTAssertEqual(match.matchedTerms.map(\.englishTerm), ["SiC MOSFET", "switching loss"])
        XCTAssertEqual(match.spans.count, 2)

        let shielded = GlossaryMatcher.shieldTerms(text: sentence, matchedTerms: match.matchedTerms)
        XCTAssertEqual(shielded.maskedText, "The ARCX0X reduces ARCX1X dramatically.")

        let restored = GlossaryMatcher.restoreTerms(translated: "ARCX0X 大幅降低了 ARCX1X。", shielded: shielded)
        XCTAssertEqual(restored, "碳化硅场效应管（SiC MOSFET）大幅降低了开关损耗。")

        let partialRestored = GlossaryMatcher.restoreTerms(translated: "该器件大幅降低了 ARCX1X。", shielded: shielded)
        XCTAssertTrue(partialRestored.contains("含术语：碳化硅场效应管（SiC MOSFET）"))

        // CJK text without spaces around placeholders (regression test for ICU Unicode \b bug)
        let compactRestored = GlossaryMatcher.restoreTerms(translated: "使用ARCX0X降低ARCX1X。", shielded: shielded)
        XCTAssertEqual(compactRestored, "使用碳化硅场效应管（SiC MOSFET）降低开关损耗。")
    }

    func testUtteranceAssemblerFlushesProperly() {
        let asm = UtteranceAssembler(minWordsForPunctuationFlush: 10, maxAccumulatedWords: 45)

        let r1 = asm.onTranscript(transcript: "Hello class", isFinal: false, speechFinal: false, eventStartOffsetMs: 1000)
        XCTAssertEqual(r1.interimDisplayText, "Hello class")
        XCTAssertNil(r1.finalizedUtterance)

        // Short final sentence with period (<10 words) should accumulate
        let r2 = asm.onTranscript(transcript: "Today we study PMSM.", isFinal: true, speechFinal: false, eventStartOffsetMs: 1200)
        XCTAssertNil(r2.finalizedUtterance)
        XCTAssertEqual(r2.interimDisplayText, "Today we study PMSM.")

        // Next final chunk triggers speechFinal flush with original startOffsetMs
        let r3 = asm.onTranscript(transcript: "Let us derive the d-q equations.", isFinal: true, speechFinal: true, eventStartOffsetMs: 3500)
        XCTAssertEqual(r3.finalizedUtterance?.text, "Today we study PMSM. Let us derive the d-q equations.")
        XCTAssertEqual(r3.finalizedUtterance?.startOffsetMs, 1200)
    }

    func testDeepgramParserAndAuthHeader() {
        XCTAssertEqual(DeepgramStreamingClient.authHeaderValue(for: "dg_abc123"), "Token dg_abc123")
        let fakeJwt = String(repeating: "a", count: 35) + "." + String(repeating: "b", count: 35) + "." + String(repeating: "c", count: 35)
        XCTAssertEqual(DeepgramStreamingClient.authHeaderValue(for: fakeJwt), "Bearer \(fakeJwt)")

        let json = #"{"type":"Results","is_final":true,"speech_final":true,"start":4.25,"duration":2.1,"channel":{"alternatives":[{"transcript":"SiC MOSFET inverter","confidence":0.98}]}}"#
        if case let .results(transcript, _, isFinal, speechFinal, startSec, _) = DeepgramStreamingClient.parseMessage(json) {
            XCTAssertEqual(transcript, "SiC MOSFET inverter")
            XCTAssertTrue(isFinal)
            XCTAssertTrue(speechFinal)
            XCTAssertEqual(startSec, 4.25, accuracy: 0.001)
        } else {
            XCTFail("Expected .results")
        }
    }

    func testLectureExporterFormats() {
        XCTAssertEqual(LectureExporter.formatDuration(seconds: 65), "01:05")
        XCTAssertEqual(LectureExporter.formatDuration(seconds: 3661), "01:01:01")
        XCTAssertEqual(LectureExporter.formatSrtTimestamp(offsetMs: 65432), "00:01:05,432")

        let session = LectureSession(id: 7, courseId: 2, courseName: "电力电子", title: "FOC 控制", durationSec: 120, segmentCount: 1, summaryMarkdown: "## 摘要\n$$T_e = 1.5 p \\psi_f i_q$$")
        let seg = TranscriptSegment(id: 1, sessionId: 7, seqIndex: 1, startOffsetMs: 5000, englishText: "Field oriented control.", chineseText: "磁场定向控制。", isStarred: true, userNote: "考点")

        let md = LectureExporter.buildMarkdown(session: session, segments: [seg])
        XCTAssertTrue(md.contains("# FOC 控制"))
        XCTAssertTrue(md.contains("## 课后 AI 总结"))
        XCTAssertTrue(md.contains("重点标记回顾 (1)"))
        XCTAssertTrue(md.contains("考点"))

        let srt = LectureExporter.buildSrt(segments: [seg])
        XCTAssertTrue(srt.contains("00:00:05,000 -->"))
        XCTAssertTrue(srt.contains("磁场定向控制。"))
    }

    func testSQLiteDatabaseSeedCrudAndWebBackupRoundTrip() async throws {
        let tmpPath = FileManager.default.temporaryDirectory
            .appendingPathComponent("arcflow_test_\(UUID().uuidString).sqlite").path
        defer { try? FileManager.default.removeItem(atPath: tmpPath) }

        let db = ArcFlowDatabase(path: tmpPath)
        try await db.initialize()

        let courses = try await db.getCourses()
        let terms = try await db.getAllTerms()
        XCTAssertEqual(courses.count, 4)
        XCTAssertEqual(terms.count, 124)

        let fid = try await db.addFolder(name: "2026 秋季学期")
        let sid = try await db.createSession(courseId: courses[1].id, courseName: courses[1].name, title: "第一讲", folderId: fid)
        _ = try await db.addSegment(TranscriptSegment(sessionId: sid, seqIndex: 1, startOffsetMs: 1000, englishText: "SVPWM modulation", chineseText: "空间矢量脉宽调制"))

        let matchedIds = try await db.searchSessionIdsMatching(query: "SVPWM")
        XCTAssertTrue(matchedIds.contains(sid))

        // Delete folder must preserve session with folderId = nil
        try await db.deleteFolder(id: fid)
        let sessionAfterFolderDel = try await db.getSession(id: sid)
        XCTAssertNotNil(sessionAfterFolderDel)
        XCTAssertNil(sessionAfterFolderDel?.folderId)

        // Export & re-import WebUI-compatible backup v2
        let backup = try await db.exportBackup(settings: AppSettings())
        XCTAssertEqual(backup.schema, "arcflow-backup")
        XCTAssertEqual(backup.version, 2)
        let json = try JSONEncoder().encode(backup)
        let decoded = try JSONDecoder().decode(BackupPayload.self, from: json)
        let stats = try await db.importBackup(decoded)
        XCTAssertEqual(stats.courses, 4)
        XCTAssertEqual(stats.terms, 124)
        XCTAssertEqual(stats.sessions, 1)
        XCTAssertEqual(stats.segments, 1)
    }
}
