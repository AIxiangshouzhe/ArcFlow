import Compression
import Security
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

    func testSlideDocumentExtractorParsesPptxDocxAndTxt() throws {
        func appendU16(_ d: inout Data, _ v: UInt16) {
            var le = v.littleEndian
            d.append(Data(bytes: &le, count: 2))
        }
        func appendU32(_ d: inout Data, _ v: UInt32) {
            var le = v.littleEndian
            d.append(Data(bytes: &le, count: 4))
        }
        func buildStoredZip(_ entries: [(String, String)]) -> Data {
            var body = Data()
            var cd = Data()
            for (name, content) in entries {
                let nameData = Data(name.utf8)
                let contentData = Data(content.utf8)
                let offset = UInt32(body.count)

                appendU32(&body, 0x04034b50)
                appendU16(&body, 20)
                appendU16(&body, 0)
                appendU16(&body, 0) // stored
                appendU16(&body, 0)
                appendU16(&body, 0)
                appendU32(&body, 0)
                appendU32(&body, UInt32(contentData.count))
                appendU32(&body, UInt32(contentData.count))
                appendU16(&body, UInt16(nameData.count))
                appendU16(&body, 0)
                body.append(nameData)
                body.append(contentData)

                appendU32(&cd, 0x02014b50)
                appendU16(&cd, 20)
                appendU16(&cd, 20)
                appendU16(&cd, 0)
                appendU16(&cd, 0) // stored
                appendU16(&cd, 0)
                appendU16(&cd, 0)
                appendU32(&cd, 0)
                appendU32(&cd, UInt32(contentData.count))
                appendU32(&cd, UInt32(contentData.count))
                appendU16(&cd, UInt16(nameData.count))
                appendU16(&cd, 0)
                appendU16(&cd, 0)
                appendU16(&cd, 0)
                appendU16(&cd, 0)
                appendU32(&cd, 0)
                appendU32(&cd, offset)
                cd.append(nameData)
            }
            let cdOffset = UInt32(body.count)
            body.append(cd)
            appendU32(&body, 0x06054b50)
            appendU16(&body, 0)
            appendU16(&body, 0)
            appendU16(&body, UInt16(entries.count))
            appendU16(&body, UInt16(entries.count))
            appendU32(&body, UInt32(cd.count))
            appendU32(&body, cdOffset)
            appendU16(&body, 0)
            return body
        }

        let slide2 = #"<p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><p:cSld><a:p><a:r><a:t>Second slide SiC MOSFET</a:t></a:r></a:p></p:cSld></p:sld>"#
        let slide1 = #"<p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><p:cSld><a:p><a:r><a:t>First slide PMSM FOC</a:t></a:r></a:p></p:cSld></p:sld>"#
        let pptx = buildStoredZip([("ppt/slides/slide2.xml", slide2), ("ppt/slides/slide1.xml", slide1)])
        let pptxDoc = try SlideDocumentExtractor.extract(data: pptx, fileName: "lecture.pptx")
        XCTAssertEqual(pptxDoc.unitCount, 2)
        XCTAssertEqual(pptxDoc.unitLabel, "页")
        let r1 = pptxDoc.text.range(of: "First slide PMSM FOC")
        let r2 = pptxDoc.text.range(of: "Second slide SiC MOSFET")
        XCTAssertNotNil(r1)
        XCTAssertNotNil(r2)
        XCTAssertTrue(r1!.lowerBound < r2!.lowerBound)

        let docxXml = #"<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body><w:p><w:r><w:t>Chapter 3 Control</w:t></w:r></w:p><w:p><w:r><w:t>Bode plot</w:t></w:r></w:p></w:body></w:document>"#
        let docx = buildStoredZip([("word/document.xml", docxXml)])
        let docxDoc = try SlideDocumentExtractor.extract(data: docx, fileName: "notes.docx")
        XCTAssertEqual(docxDoc.unitCount, 2)
        XCTAssertTrue(docxDoc.text.contains("Chapter 3 Control"))
        XCTAssertTrue(docxDoc.text.contains("Bode plot"))

        let txtDoc = try SlideDocumentExtractor.extract(data: Data("\u{FEFF}Hello courseware\nLine two".utf8), fileName: "outline.txt")
        XCTAssertEqual(txtDoc.unitCount, 2)
        XCTAssertFalse(txtDoc.text.hasPrefix("\u{FEFF}"))
    }

    func testSlideDocumentExtractorHandlesDeflateOver64KBXmlBreaksAndOle2() throws {
        func appendU16(_ d: inout Data, _ v: UInt16) {
            var le = v.littleEndian
            d.append(Data(bytes: &le, count: 2))
        }
        func appendU32(_ d: inout Data, _ v: UInt32) {
            var le = v.littleEndian
            d.append(Data(bytes: &le, count: 4))
        }
        func deflateRaw(_ input: Data) throws -> Data {
            let srcBytes = [UInt8](input)
            var dst = [UInt8](repeating: 0, count: srcBytes.count + 1024)
            let encoded = srcBytes.withUnsafeBytes { srcRaw -> Int in
                guard let base = srcRaw.baseAddress?.assumingMemoryBound(to: UInt8.self) else { return 0 }
                return dst.withUnsafeMutableBufferPointer { dstBuf in
                    compression_encode_buffer(dstBuf.baseAddress!, dstBuf.count, base, srcBytes.count, nil, COMPRESSION_ZLIB)
                }
            }
            XCTAssertGreaterThan(encoded, 0)
            return Data(dst.prefix(encoded))
        }
        func buildDeflatedZip(_ entries: [(String, String, Bool)]) throws -> Data {
            var body = Data()
            var cd = Data()
            for (name, content, zeroUncompSize) in entries {
                let nameData = Data(name.utf8)
                let rawData = Data(content.utf8)
                let compData = try deflateRaw(rawData)
                let headerUncomp = zeroUncompSize ? UInt32(0) : UInt32(rawData.count)
                let offset = UInt32(body.count)

                appendU32(&body, 0x04034b50)
                appendU16(&body, 20)
                appendU16(&body, 0)
                appendU16(&body, 8) // deflate
                appendU16(&body, 0)
                appendU16(&body, 0)
                appendU32(&body, 0)
                appendU32(&body, UInt32(compData.count))
                appendU32(&body, headerUncomp)
                appendU16(&body, UInt16(nameData.count))
                appendU16(&body, 0)
                body.append(nameData)
                body.append(compData)

                appendU32(&cd, 0x02014b50)
                appendU16(&cd, 20)
                appendU16(&cd, 20)
                appendU16(&cd, 0)
                appendU16(&cd, 8) // deflate
                appendU16(&cd, 0)
                appendU16(&cd, 0)
                appendU32(&cd, 0)
                appendU32(&cd, UInt32(compData.count))
                appendU32(&cd, headerUncomp)
                appendU16(&cd, UInt16(nameData.count))
                appendU16(&cd, 0)
                appendU16(&cd, 0)
                appendU16(&cd, 0)
                appendU16(&cd, 0)
                appendU32(&cd, 0)
                appendU32(&cd, offset)
                cd.append(nameData)
            }
            let cdOffset = UInt32(body.count)
            body.append(cd)
            appendU32(&body, 0x06054b50)
            appendU16(&body, 0)
            appendU16(&body, 0)
            appendU16(&body, UInt16(entries.count))
            appendU16(&body, UInt16(entries.count))
            appendU32(&body, UInt32(cd.count))
            appendU32(&body, cdOffset)
            appendU16(&body, 0)
            return body
        }

        // > 70 KB DOCX XML with expectedSize == 0 (tests streaming inflate doesn't truncate at 64 KB)
        let padding = String(repeating: " ", count: 72_000)
        let bigDocxXml = #"<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body><w:p><w:r><w:t>StartMarker</w:t></w:r><w:r><w:tab/></w:r><w:r><w:t>\#(padding)</w:t></w:r><w:r><w:br/></w:r><w:r><w:t>TailMarker</w:t></w:r><w:txbxContent><w:p><w:r><w:t>NestedBox</w:t></w:r></w:p></w:txbxContent></w:p></w:body></w:document>"#
        let bigDocx = try buildDeflatedZip([("word/document.xml", bigDocxXml, true)])
        let docxDoc = try SlideDocumentExtractor.extract(data: bigDocx, fileName: "big.docx")
        XCTAssertTrue(docxDoc.text.contains("StartMarker"))
        XCTAssertTrue(docxDoc.text.contains("TailMarker"))
        XCTAssertEqual(docxDoc.text.components(separatedBy: "NestedBox").count - 1, 1)

        // PPTX <a:br/> and image-only slide speaker notes
        let slide1 = #"<p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><p:cSld><a:p><a:r><a:t>SiC</a:t></a:r><a:br/><a:r><a:t>MOSFET</a:t></a:r></a:p></p:cSld></p:sld>"#
        let note3 = #"<p:notes xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><p:cSld><a:p><a:r><a:t>IGBT clamping note</a:t></a:r></a:p></p:cSld></p:notes>"#
        let pptx = try buildDeflatedZip([
            ("ppt/slides/slide1.xml", slide1, false),
            ("ppt/notesSlides/notesSlide3.xml", note3, false),
        ])
        let pptxDoc = try SlideDocumentExtractor.extract(data: pptx, fileName: "breaks.pptx")
        XCTAssertFalse(pptxDoc.text.contains("SiCMOSFET"))
        XCTAssertTrue(pptxDoc.text.contains("SiC\nMOSFET"))
        XCTAssertTrue(pptxDoc.text.contains("IGBT clamping note"))
        XCTAssertEqual(pptxDoc.unitCount, 2)

        // OLE2 encrypted Office file
        let ole2 = Data([0xD0, 0xCF, 0x11, 0xE0, 0xA1, 0xB1, 0x1A, 0xE1, 0, 0, 0, 0])
        XCTAssertThrowsError(try SlideDocumentExtractor.extract(data: ole2, fileName: "locked.pptx")) { err in
            XCTAssertTrue(err.localizedDescription.contains("已加密"))
        }
    }

    func testSecurityHardeningRejectsUntrustedBackupUrlsAndZip64Overflow() {
        // Untrusted HTTPS backup endpoint must be rejected even when no API key is configured
        var settings = AppSettings()
        settings.llmApiKey = ""
        settings.llmBaseUrl = "https://api.deepseek.com/v1"
        var prefs = SafeBackupPreferences(from: settings)
        prefs.llmBaseUrl = "https://evil.example/v1"
        let afterEvil = prefs.applying(to: settings)
        XCTAssertEqual(afterEvil.llmBaseUrl, "https://api.deepseek.com/v1")

        // Official preset endpoint is still accepted when no key is configured
        prefs.llmBaseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1/"
        let afterPreset = prefs.applying(to: settings)
        XCTAssertEqual(afterPreset.llmBaseUrl, "https://dashscope.aliyuncs.com/compatible-mode/v1/")

        // Malicious ZIP64 locator offset == Int.max must throw instead of trapping on overflow
        var zip64 = Data()
        func u16(_ v: UInt16) { var le = v.littleEndian; zip64.append(Data(bytes: &le, count: 2)) }
        func u32(_ v: UInt32) { var le = v.littleEndian; zip64.append(Data(bytes: &le, count: 4)) }
        func u64(_ v: UInt64) { var le = v.littleEndian; zip64.append(Data(bytes: &le, count: 8)) }
        u32(0x07064b50) // ZIP64 EOCD Locator
        u32(0)
        u64(UInt64(Int.max))
        u32(1)
        u32(0x06054b50) // EOCD
        u16(0); u16(0); u16(0xFFFF); u16(0xFFFF)
        u32(0); u32(0xFFFF_FFFF); u16(0)
        XCTAssertThrowsError(try SlideDocumentExtractor.extract(data: zip64, fileName: "overflow.pptx"))
    }

    func testSettingsStoreKeychainFallbackAndLegacyMigration() throws {
        final class MockKeychain: KeychainBackend, @unchecked Sendable {
            private let lock = NSLock()
            private var items: [String: Data] = [:]
            var forcedError: OSStatus? = nil

            func read(service: String, account: String) -> KeychainReadStatus {
                lock.withLock {
                    if let err = forcedError { return .unavailable(err) }
                    if let data = items["\(service)::\(account)"] { return .found(data) }
                    return .notFound
                }
            }

            func write(_ data: Data, service: String, account: String) -> OSStatus {
                lock.withLock {
                    if let err = forcedError { return err }
                    items["\(service)::\(account)"] = data
                    return errSecSuccess
                }
            }

            func delete(service: String, account: String) -> OSStatus {
                lock.withLock {
                    if let err = forcedError { return err }
                    items.removeValue(forKey: "\(service)::\(account)")
                    return errSecSuccess
                }
            }

            var itemCount: Int { lock.withLock { items.count } }
        }

        let suiteName = "ArcFlowSettingsStoreTest.\(UUID().uuidString)"
        let defaults = try XCTUnwrap(UserDefaults(suiteName: suiteName))
        defaults.removePersistentDomain(forName: suiteName)
        defer { defaults.removePersistentDomain(forName: suiteName) }

        let tempDir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        let fallbackURL = tempDir.appendingPathComponent("Secrets", isDirectory: true).appendingPathComponent("secrets_v1.json")
        defer { try? FileManager.default.removeItem(at: tempDir) }

        // 1. Keychain happy path: API keys never written to UserDefaults
        let keychain = MockKeychain()
        var s = AppSettings()
        s.deepgramApiKey = "dg-secret-123"
        s.llmApiKey = "llm-secret-456"
        s.backupLlmApiKey = "backup-secret-789"
        s.fontSizePx = 19

        XCTAssertTrue(SettingsStore.save(s, defaults: defaults, keychain: keychain, fallbackFileURL: fallbackURL))
        XCTAssertEqual(keychain.itemCount, 1)
        XCTAssertFalse(FileManager.default.fileExists(atPath: fallbackURL.path))

        let rawDefaultsJson = String(data: try XCTUnwrap(defaults.data(forKey: "arcflow_settings_v1")), encoding: .utf8) ?? ""
        XCTAssertFalse(rawDefaultsJson.contains("dg-secret-123"))
        XCTAssertFalse(rawDefaultsJson.contains("llm-secret-456"))
        XCTAssertFalse(rawDefaultsJson.contains("backup-secret-789"))
        XCTAssertFalse(rawDefaultsJson.contains("deepgramApiKey"))

        let loaded = SettingsStore.load(defaults: defaults, keychain: keychain, fallbackFileURL: fallbackURL)
        XCTAssertEqual(loaded.deepgramApiKey, "dg-secret-123")
        XCTAssertEqual(loaded.llmApiKey, "llm-secret-456")
        XCTAssertEqual(loaded.backupLlmApiKey, "backup-secret-789")
        XCTAssertEqual(loaded.fontSizePx, 19)

        // 2. Keychain entitlement failure (-34018): falls back to excluded-from-backup file
        let failingKeychain = MockKeychain()
        failingKeychain.forcedError = errSecMissingEntitlement
        XCTAssertTrue(SettingsStore.save(s, defaults: defaults, keychain: failingKeychain, fallbackFileURL: fallbackURL))
        XCTAssertTrue(FileManager.default.fileExists(atPath: fallbackURL.path))

        let resourceValues = try fallbackURL.resourceValues(forKeys: [.isExcludedFromBackupKey])
        XCTAssertEqual(resourceValues.isExcludedFromBackup, true)

        let loadedFromFallback = SettingsStore.load(defaults: defaults, keychain: failingKeychain, fallbackFileURL: fallbackURL)
        XCTAssertEqual(loadedFromFallback.deepgramApiKey, "dg-secret-123")
        XCTAssertEqual(loadedFromFallback.llmApiKey, "llm-secret-456")
        XCTAssertEqual(loadedFromFallback.backupLlmApiKey, "backup-secret-789")

        // 3. When Keychain becomes available again, fallback secrets promote to Keychain & file is removed
        let freshKeychain = MockKeychain()
        let promoted = SettingsStore.load(defaults: defaults, keychain: freshKeychain, fallbackFileURL: fallbackURL)
        XCTAssertEqual(promoted.deepgramApiKey, "dg-secret-123")
        XCTAssertEqual(freshKeychain.itemCount, 1)
        XCTAssertFalse(FileManager.default.fileExists(atPath: fallbackURL.path))

        // 4. Legacy UserDefaults migration: moves plaintext keys out and scrubs UserDefaults
        var legacy = AppSettings()
        legacy.deepgramApiKey = "legacy-dg-key"
        legacy.llmApiKey = "legacy-llm-key"
        legacy.backupLlmApiKey = "legacy-backup-key"
        legacy.darkMode = false
        defaults.set(try JSONEncoder().encode(legacy), forKey: "arcflow_settings_v1")

        let migratedKeychain = MockKeychain()
        let migrated = SettingsStore.load(defaults: defaults, keychain: migratedKeychain, fallbackFileURL: fallbackURL)
        XCTAssertEqual(migrated.deepgramApiKey, "legacy-dg-key")
        XCTAssertEqual(migrated.llmApiKey, "legacy-llm-key")
        XCTAssertEqual(migrated.backupLlmApiKey, "legacy-backup-key")
        XCTAssertEqual(migrated.darkMode, false)
        XCTAssertEqual(migratedKeychain.itemCount, 1)

        let scrubbedJson = String(data: try XCTUnwrap(defaults.data(forKey: "arcflow_settings_v1")), encoding: .utf8) ?? ""
        XCTAssertFalse(scrubbedJson.contains("legacy-dg-key"))
        XCTAssertFalse(scrubbedJson.contains("legacy-llm-key"))
        XCTAssertFalse(scrubbedJson.contains("legacy-backup-key"))

        // 5. Legacy migration safety: if both Keychain and fallback fail, legacy UserDefaults is NOT scrubbed
        defaults.set(try JSONEncoder().encode(legacy), forKey: "arcflow_settings_v1")
        let brokenKeychain = MockKeychain()
        brokenKeychain.forcedError = errSecMissingEntitlement
        let preserved = SettingsStore.load(defaults: defaults, keychain: brokenKeychain, fallbackFileURL: nil)
        XCTAssertEqual(preserved.deepgramApiKey, "legacy-dg-key")
        let stillIntactJson = String(data: try XCTUnwrap(defaults.data(forKey: "arcflow_settings_v1")), encoding: .utf8) ?? ""
        XCTAssertTrue(stillIntactJson.contains("legacy-dg-key"))

        // 6. Clearing all keys removes items from both Keychain and fallback storage
        var cleared = migrated
        cleared.deepgramApiKey = ""
        cleared.llmApiKey = ""
        cleared.backupLlmApiKey = ""
        XCTAssertTrue(SettingsStore.save(cleared, defaults: defaults, keychain: migratedKeychain, fallbackFileURL: fallbackURL))
        XCTAssertEqual(migratedKeychain.itemCount, 0)
        XCTAssertFalse(FileManager.default.fileExists(atPath: fallbackURL.path))
    }
}
