import Compression
import Foundation
import PDFKit

public struct TranslationOutcome: Sendable {
    public let chineseText: String
    public let engineLabel: String
    public let isError: Bool
}

public enum TranslatorError: LocalizedError {
    case missingConfig(String)
    case httpError(Int, String)
    case invalidResponse(String)

    public var errorDescription: String? {
        switch self {
        case .missingConfig(let m): return m
        case .httpError(let code, let body): return "LLM 请求失败 (HTTP \(code)): \(body.prefix(180))"
        case .invalidResponse(let m): return m
        }
    }
}

/// Dual-LLM failover translator with EE/EV glossary injection + MyMemory inline-shielded fallback.
public enum TranslatorService {

    private static func callChatCompletion(
        baseUrl: String,
        apiKey: String,
        model: String,
        systemPrompt: String,
        userPrompt: String,
        temperature: Double = 0.2,
        timeoutSec: TimeInterval = 12
    ) async throws -> String {
        let trimmedBase = baseUrl.trimmingCharacters(in: .whitespacesAndNewlines).trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard !trimmedBase.isEmpty,
              let url = URL(string: "\(trimmedBase)/chat/completions"),
              let scheme = url.scheme?.lowercased(),
              (scheme == "https" || scheme == "http"),
              let host = url.host,
              !host.isEmpty else {
            throw TranslatorError.missingConfig("无效的 LLM Base URL（需包含有效域名）")
        }
        let trimmedKey = apiKey.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedKey.isEmpty else {
            throw TranslatorError.missingConfig("未配置 LLM API Key")
        }

        var req = URLRequest(url: url)
        req.httpMethod = "POST"
        req.timeoutInterval = timeoutSec
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.setValue("Bearer \(trimmedKey)", forHTTPHeaderField: "Authorization")

        let payload: [String: Any] = [
            "model": model.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "deepseek-chat" : model.trimmingCharacters(in: .whitespacesAndNewlines),
            "temperature": temperature,
            "stream": false,
            "messages": [
                ["role": "system", "content": systemPrompt],
                ["role": "user", "content": userPrompt],
            ],
        ]
        req.httpBody = try JSONSerialization.data(withJSONObject: payload)

        let (data, response) = try await URLSession.shared.data(for: req)
        let http = response as? HTTPURLResponse
        let bodyText = String(data: data, encoding: .utf8) ?? ""
        if let code = http?.statusCode, !(200...299).contains(code) {
            throw TranslatorError.httpError(code, bodyText)
        }
        guard let root = try JSONSerialization.jsonObject(with: data) as? [String: Any],
              let choices = root["choices"] as? [[String: Any]],
              let message = choices.first?["message"] as? [String: Any],
              let content = message["content"] as? String
        else {
            throw TranslatorError.invalidResponse("LLM 响应缺少 message.content")
        }
        return content.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    public static func translateWithLlm(
        englishText: String,
        courseName: String,
        matchedTerms: [MatchedTermRef],
        recentContext: [ConversationTurn],
        baseUrl: String,
        apiKey: String,
        model: String
    ) async throws -> String {
        let glossaryBlock: String
        if !matchedTerms.isEmpty {
            glossaryBlock = matchedTerms.map { t in
                let fmt = t.keepEnglish ? "\(t.chineseTranslation)（\(t.englishTerm)）" : t.chineseTranslation
                let note = t.notes.isEmpty ? "" : " —— 备注：\(t.notes)"
                return "- \(t.englishTerm) -> \(fmt)\(note)"
            }.joined(separator: "\n")
        } else {
            glossaryBlock = "（本句未命中自定义术语，请按电气工程与电动汽车行业标准学术译法翻译）"
        }

        let tail = Array(recentContext.suffix(4))
        let contextBlock: String
        if !tail.isEmpty {
            contextBlock = tail.enumerated().map { idx, turn in
                "[前\(tail.count - idx)句] EN: \(turn.english)\nZH: \(turn.chinese)"
            }.joined(separator: "\n")
        } else {
            contextBlock = "（开场第一句）"
        }

        let systemPrompt = [
            "你是精通电气工程（Electrical Engineering）与电动汽车（Electric Vehicles）的大学课堂同声传译专家。",
            "当前课程：\(courseName)",
            "任务：将英文课堂实时转写句子准确、自然、流畅地翻译为简体中文。",
            "要求：",
            "1. 严格遵守以下术语对照表，若标注了保留英文，请译为“中文（English）”。",
            "2. 结合前文语境修正可能的轻微语音识别误差，保持专业表述准确。",
            "3. 只输出最终中文译文，不要添加解释、前缀、引号或多余内容。",
            "",
            "【本句命中术语表】",
            glossaryBlock,
        ].joined(separator: "\n")

        let userPrompt = [
            "【最近上下文（仅供参考，不要重复翻译）】",
            contextBlock,
            "",
            "【请翻译以下当前课堂英文原句】",
            englishText,
        ].joined(separator: "\n")

        return try await callChatCompletion(
            baseUrl: baseUrl,
            apiKey: apiKey,
            model: model,
            systemPrompt: systemPrompt,
            userPrompt: userPrompt,
            temperature: 0.2,
            timeoutSec: 12
        )
    }

    private static func safeTruncatePreservingTokens(_ text: String, maxLen: Int = 480) -> String {
        guard text.count > maxLen else { return text }
        let ns = text as NSString
        let utf16Max = min(ns.length, maxLen)
        var cut = utf16Max
        if let re = try? NSRegularExpression(pattern: "ARCX\\d+X", options: [.caseInsensitive]) {
            for m in re.matches(in: text, range: NSRange(location: 0, length: ns.length)) {
                let start = m.range.location
                let end = m.range.location + m.range.length
                if start < cut && end > cut {
                    cut = start
                    break
                }
            }
        }
        let prefixStr = ns.substring(to: cut)
        if let spaceIdx = prefixStr.lastIndex(of: " "), prefixStr.distance(from: prefixStr.startIndex, to: spaceIdx) > Int(Double(maxLen) * 0.6) {
            return String(prefixStr[..<spaceIdx]).trimmingCharacters(in: .whitespacesAndNewlines)
        }
        return prefixStr.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    public static func translateWithFreeShielded(englishText: String, matchedTerms: [MatchedTermRef]) async throws -> String {
        let shielded = GlossaryMatcher.shieldTerms(text: englishText, matchedTerms: matchedTerms)
        let q = safeTruncatePreservingTokens(shielded.maskedText, maxLen: 480)
        var comps = URLComponents(string: "https://api.mymemory.translated.net/get")!
        comps.queryItems = [
            URLQueryItem(name: "q", value: q),
            URLQueryItem(name: "langpair", value: "en|zh-CN"),
        ]
        var req = URLRequest(url: comps.url!)
        req.timeoutInterval = 10
        let (data, response) = try await URLSession.shared.data(for: req)
        if let code = (response as? HTTPURLResponse)?.statusCode, !(200...299).contains(code) {
            throw TranslatorError.invalidResponse("免费翻译接口异常 (HTTP \(code))")
        }
        guard let root = try JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            throw TranslatorError.invalidResponse("免费翻译响应解析失败")
        }
        let status = (root["responseStatus"] as? NSNumber)?.intValue ?? 200
        let responseData = root["responseData"] as? [String: Any]
        let translated = (responseData?["translatedText"] as? String ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let upper = translated.uppercased()
        if status != 200 || translated.isEmpty || upper.hasPrefix("MYMEMORY WARNING") || upper.hasPrefix("INVALID ") {
            let detail = (root["responseDetails"] as? String) ?? translated
            throw TranslatorError.invalidResponse("免费翻译限流或异常 (\(detail.prefix(60)))")
        }
        return GlossaryMatcher.restoreTerms(translated: translated, shielded: shielded)
    }

    private static func tryPrimaryThenBackupLlm(
        englishText: String,
        courseName: String,
        matchedTerms: [MatchedTermRef],
        recentContext: [ConversationTurn],
        settings: AppSettings
    ) async -> (outcome: TranslationOutcome?, error: String?) {
        var lastError: String?
        if !settings.llmApiKey.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            do {
                let zh = try await translateWithLlm(
                    englishText: englishText,
                    courseName: courseName,
                    matchedTerms: matchedTerms,
                    recentContext: recentContext,
                    baseUrl: settings.llmBaseUrl,
                    apiKey: settings.llmApiKey,
                    model: settings.llmModel
                )
                return (TranslationOutcome(chineseText: zh, engineLabel: settings.llmModel.isEmpty ? "主力 LLM" : settings.llmModel, isError: false), nil)
            } catch {
                lastError = error.localizedDescription
            }
        }
        if settings.backupLlmEnabled && !settings.backupLlmApiKey.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            do {
                let zh = try await translateWithLlm(
                    englishText: englishText,
                    courseName: courseName,
                    matchedTerms: matchedTerms,
                    recentContext: recentContext,
                    baseUrl: settings.backupLlmBaseUrl,
                    apiKey: settings.backupLlmApiKey,
                    model: settings.backupLlmModel
                )
                let label = "备·\(settings.backupLlmModel.isEmpty ? "LLM" : settings.backupLlmModel)"
                return (TranslationOutcome(chineseText: zh, engineLabel: label, isError: false), nil)
            } catch {
                lastError = error.localizedDescription
            }
        }
        return (nil, lastError)
    }

    public static func translateSegment(
        englishText: String,
        courseName: String,
        matchedTerms: [MatchedTermRef],
        recentContext: [ConversationTurn],
        settings: AppSettings
    ) async -> TranslationOutcome {
        let mode = settings.resolvedTranslationMode

        if mode == .freeShielded {
            do {
                let zh = try await translateWithFreeShielded(englishText: englishText, matchedTerms: matchedTerms)
                return TranslationOutcome(chineseText: zh, engineLabel: "免费直译", isError: false)
            } catch {
                return TranslationOutcome(
                    chineseText: "（免费翻译暂不可用：\(error.localizedDescription.prefix(60))，可稍后一键精译）",
                    engineLabel: "翻译失败",
                    isError: true
                )
            }
        }

        if mode == .llmOnly {
            guard settings.hasAnyLlmKey else {
                return TranslationOutcome(chineseText: "（请先在设置填写主力或备用 LLM API Key）", engineLabel: "未配置", isError: true)
            }
            let res = await tryPrimaryThenBackupLlm(
                englishText: englishText,
                courseName: courseName,
                matchedTerms: matchedTerms,
                recentContext: recentContext,
                settings: settings
            )
            if let outcome = res.outcome { return outcome }
            return TranslationOutcome(
                chineseText: "（LLM 失败：\((res.error ?? "未知错误").prefix(70))，可点重译）",
                engineLabel: "LLM 失败",
                isError: true
            )
        }

        // AUTO: Primary -> Backup -> Free Shielded
        let res = await tryPrimaryThenBackupLlm(
            englishText: englishText,
            courseName: courseName,
            matchedTerms: matchedTerms,
            recentContext: recentContext,
            settings: settings
        )
        if let outcome = res.outcome { return outcome }

        do {
            let zh = try await translateWithFreeShielded(englishText: englishText, matchedTerms: matchedTerms)
            return TranslationOutcome(chineseText: zh, engineLabel: settings.hasAnyLlmKey ? "降级直译" : "免费直译", isError: false)
        } catch {
            let msg = res.error ?? error.localizedDescription
            return TranslationOutcome(
                chineseText: "（翻译暂失败：\(msg.prefix(60))，可稍后一键精译）",
                engineLabel: "翻译失败",
                isError: true
            )
        }
    }

    public static func testLlmTranslation(baseUrl: String, apiKey: String, model: String, glossary: [GlossaryTerm]) async throws -> String {
        let sample = "The SiC MOSFET inverter reduces switching loss in 800V PMSM drivetrains."
        let matched = GlossaryMatcher.match(text: sample, glossary: glossary).matchedTerms
        let zh = try await translateWithLlm(
            englishText: sample,
            courseName: "电力电子与电机驱动",
            matchedTerms: matched,
            recentContext: [],
            baseUrl: baseUrl,
            apiKey: apiKey,
            model: model
        )
        return "测试原句：\(sample)\n译文：\(zh)"
    }

    private static func runWithLlmFailover<T>(settings: AppSettings, _ fn: (_ baseUrl: String, _ apiKey: String, _ model: String) async throws -> T) async throws -> T {
        var lastError: Error?
        if !settings.llmApiKey.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            do {
                return try await fn(settings.llmBaseUrl, settings.llmApiKey, settings.llmModel)
            } catch {
                lastError = error
            }
        }
        if settings.backupLlmEnabled && !settings.backupLlmApiKey.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            do {
                return try await fn(settings.backupLlmBaseUrl, settings.backupLlmApiKey, settings.backupLlmModel)
            } catch {
                lastError = error
            }
        }
        throw lastError ?? TranslatorError.missingConfig("请先在设置中填写主力或备用 LLM API Key")
    }

    public static func generateLectureTitle(courseName: String, segments: [TranscriptSegment], settings: AppSettings) async throws -> String {
        guard !segments.isEmpty else { throw TranslatorError.invalidResponse("暂无转写内容") }
        let sample = String(segments.prefix(28).map { seg in
            let zh = (!seg.chineseText.isEmpty && seg.chineseText != "翻译中…") ? " / \(seg.chineseText)" : ""
            return "\(seg.englishText)\(zh)"
        }.joined(separator: "\n").prefix(4200))

        let systemPrompt = [
            "你是大学课堂记录助手。请根据课堂双语内容提炼一个简短、精准的中文主题标题。",
            "要求：",
            "1. 长度控制在 6～14 个字左右，核心英文专业缩写（如 SiC、PMSM、FOC、BMS、SVPWM）可直接保留。",
            "2. 只输出标题本身，不要引号、书名号、序号、日期、时间或句尾标点。",
        ].joined(separator: "\n")

        let raw = try await runWithLlmFailover(settings: settings) { baseUrl, apiKey, model in
            try await callChatCompletion(
                baseUrl: baseUrl,
                apiKey: apiKey,
                model: model,
                systemPrompt: systemPrompt,
                userPrompt: "课程：\(courseName)\n\n课堂片段：\n\(sample)",
                temperature: 0.2,
                timeoutSec: 12
            )
        }
        let firstLine = raw.components(separatedBy: .newlines).first ?? raw
        let strippedPrefix = firstLine.replacingOccurrences(of: #"^(标题|主题)\s*[:：]\s*"#, with: "", options: .regularExpression)
        let trimChars = CharacterSet(charactersIn: "\"'“”‘’「」『』《》【】。.!！?？ ").union(.whitespacesAndNewlines)
        let cleaned = String(strippedPrefix.trimmingCharacters(in: trimChars).prefix(32))
        guard !cleaned.isEmpty else { throw TranslatorError.invalidResponse("AI 未返回有效标题") }
        return cleaned
    }

    public static func extractTermsFromSlideText(slideText: String, courseName: String, courseId: Int64, settings: AppSettings) async throws -> [GlossaryTerm] {
        let systemPrompt = [
            "你是大学专业英文课堂助教。请从用户提供的课件/PPT/大纲文本中，提取最值得在课堂实时语音识别和翻译中重点保护的专业术语（最多 25 条）。",
            "请严格返回 JSON 数组，不要包含 Markdown 代码块或任何解释。格式如下：",
            #"[{"english":"term","chinese":"中文规范译名","keepEnglish":true,"notes":"简短解释"}]"#,
        ].joined(separator: "\n")

        let raw = try await runWithLlmFailover(settings: settings) { baseUrl, apiKey, model in
            try await callChatCompletion(
                baseUrl: baseUrl,
                apiKey: apiKey,
                model: model,
                systemPrompt: systemPrompt,
                userPrompt: "课程：\(courseName)\n\n课件文本：\n\(String(slideText.prefix(12000)))",
                temperature: 0.1,
                timeoutSec: 45
            )
        }

        let cleaned = raw
            .replacingOccurrences(of: "```json", with: "", options: .caseInsensitive)
            .replacingOccurrences(of: "```", with: "")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let jsonSlice: String
        if let start = cleaned.firstIndex(of: "["), let end = cleaned.lastIndex(of: "]"), start < end {
            jsonSlice = String(cleaned[start...end])
        } else {
            jsonSlice = cleaned
        }

        guard let data = jsonSlice.data(using: .utf8),
              let arr = try JSONSerialization.jsonObject(with: data) as? [[String: Any]]
        else {
            throw TranslatorError.invalidResponse("AI 返回格式不是有效的术语数组")
        }

        return arr.compactMap { item -> GlossaryTerm? in
            guard let en = (item["english"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines), !en.isEmpty,
                  let zh = (item["chinese"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines), !zh.isEmpty
            else { return nil }
            let keepEn = (item["keepEnglish"] as? Bool) ?? true
            let notes = (item["notes"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            return GlossaryTerm(
                courseId: courseId,
                englishTerm: en,
                chineseTranslation: zh,
                keepEnglish: keepEn,
                boostInAsr: true,
                notes: notes
            )
        }
    }

    public static func generateLectureSummary(
        courseName: String,
        sessionTitle: String,
        segments: [TranscriptSegment],
        settings: AppSettings
    ) async throws -> String {
        guard !segments.isEmpty else { throw TranslatorError.invalidResponse("本节课暂无转写内容") }
        let sample = String(segments.map { seg in
            let star = seg.isStarred ? " [★重点]" : ""
            let note = seg.userNote.isEmpty ? "" : " (笔记: \(seg.userNote))"
            return "- EN: \(seg.englishText)\n  ZH: \(seg.chineseText)\(star)\(note)"
        }.joined(separator: "\n").prefix(18000))

        let systemPrompt = [
            "你是电气工程与电动汽车专业的学习助手。请根据课堂双语记录生成一份结构清晰、适合考前复习的 Markdown 课后总结，包含：",
            "1. **本节核心脉络**（3-5 条要点）",
            "2. **关键公式/原理与工程结论**（如有提及）",
            "3. **重点标记与批注回顾**（结合 ★ 重点句）",
            "4. **本节专业词汇表**（Markdown 表格：英文 | 中文 | 简要说明）",
            "5. 所有数学公式、变量符号与变换矩阵请使用标准 LaTeX 语法：行内公式用 `$...$`，独立公式块用 `$$...$$`（独占一行）。",
            "使用简体中文，保持专业严谨、排版整洁。",
        ].joined(separator: "\n")

        return try await runWithLlmFailover(settings: settings) { baseUrl, apiKey, model in
            try await callChatCompletion(
                baseUrl: baseUrl,
                apiKey: apiKey,
                model: model,
                systemPrompt: systemPrompt,
                userPrompt: "课程：\(courseName)\n标题：\(sessionTitle)\n\n课堂记录：\n\(sample)",
                temperature: 0.3,
                timeoutSec: 45
            )
        }
    }
}

// MARK: - Local Courseware Document Extractor (.pdf / .pptx / .docx / .txt / .md)

public struct ExtractedSlideDocument: Sendable {
    public let fileName: String
    public let text: String
    public let unitCount: Int
    public let unitLabel: String
    public let truncated: Bool
}

public enum SlideDocumentExtractor {
    public static let maxFileBytes = 25 * 1024 * 1024
    public static let maxExtractedChars = 30_000
    public static let maxZipEntries = 1000
    public static let maxUncompressedBytes = 20 * 1024 * 1024

    private static let ole2Signature: [UInt8] = [0xD0, 0xCF, 0x11, 0xE0, 0xA1, 0xB1, 0x1A, 0xE1]

    public static func extract(from url: URL) throws -> ExtractedSlideDocument {
        // Prefer direct read for local sandbox copies (e.g. from `UIDocumentPickerViewController(..., asCopy: true)`)
        // to avoid NSFileCoordinator / FileProvider failures under personal or ad-hoc certificate signing.
        if FileManager.default.isReadableFile(atPath: url.path) {
            let vals = try? url.resourceValues(forKeys: [.fileSizeKey])
            if let size = vals?.fileSize, size > maxFileBytes {
                throw TranslatorError.invalidResponse("课件文件过大（超过 25 MB），请拆分或导出节选后再试")
            }
            if let data = try? Data(contentsOf: url) {
                if data.count > maxFileBytes {
                    throw TranslatorError.invalidResponse("课件文件过大（超过 25 MB），请拆分或导出节选后再试")
                }
                return try extract(data: data, fileName: url.lastPathComponent)
            }
        }

        var coordError: NSError?
        var readResult: Result<Data, Error>?
        let coordinator = NSFileCoordinator()
        coordinator.coordinate(readingItemAt: url, options: [], error: &coordError) { coordinatedURL in
            readResult = Result {
                let vals = try? coordinatedURL.resourceValues(forKeys: [.fileSizeKey])
                if let size = vals?.fileSize, size > maxFileBytes {
                    throw TranslatorError.invalidResponse("课件文件过大（超过 25 MB），请拆分或导出节选后再试")
                }
                let data = try Data(contentsOf: coordinatedURL)
                if data.count > maxFileBytes {
                    throw TranslatorError.invalidResponse("课件文件过大（超过 25 MB），请拆分或导出节选后再试")
                }
                return data
            }
        }
        if let coordError {
            throw coordError
        }
        guard let readResult else {
            throw TranslatorError.invalidResponse("无法读取所选文件")
        }
        let data = try readResult.get()
        return try extract(data: data, fileName: url.lastPathComponent)
    }

    public static func extract(data: Data, fileName: String) throws -> ExtractedSlideDocument {
        guard !data.isEmpty else {
            throw TranslatorError.invalidResponse("文件内容为空")
        }
        let ext = (fileName as NSString).pathExtension.lowercased()
        if ext == "ppt" || ext == "doc" {
            throw TranslatorError.invalidResponse("暂不支持 .ppt/.doc 旧版二进制格式，请另存为 .pptx/.docx/.pdf 后导入")
        }

        let raw: String
        let unitCount: Int
        let unitLabel: String
        let hitLimit: Bool

        switch ext {
        case "pdf":
            let res = try extractPdf(data: data)
            raw = res.text
            unitCount = res.pageCount
            unitLabel = "页"
            hitLimit = res.hitLimit
        case "pptx":
            let res = try extractPptx(data: data)
            raw = res.text
            unitCount = res.slideCount
            unitLabel = "页"
            hitLimit = res.hitLimit
        case "docx":
            let res = try extractDocx(data: data)
            raw = res.0
            unitCount = res.1
            unitLabel = "段"
            hitLimit = false
        case "txt", "md", "markdown", "srt", "csv":
            let decoded = decodeText(data)
            let stripped = decoded.hasPrefix("\u{FEFF}") ? String(decoded.dropFirst()) : decoded
            raw = stripped
            unitCount = stripped.split(whereSeparator: \.isNewline).filter { !$0.trimmingCharacters(in: .whitespaces).isEmpty }.count
            unitLabel = "行"
            hitLimit = false
        default:
            throw TranslatorError.invalidResponse("暂不支持此文件格式，请选择 PDF / PPTX / DOCX / TXT / MD")
        }

        let (cleaned, truncated) = cleanAndTruncate(raw, hitLimit: hitLimit)
        guard !cleaned.isEmpty else {
            if ext == "pdf" {
                throw TranslatorError.invalidResponse("该 PDF 未包含可提取文字（可能是纯图片扫描件），请转为文字版或复制文本")
            }
            throw TranslatorError.invalidResponse("未从文件中提取到有效文字")
        }
        return ExtractedSlideDocument(fileName: fileName, text: cleaned, unitCount: unitCount, unitLabel: unitLabel, truncated: truncated)
    }

    private static func decodeText(_ data: Data) -> String {
        if let s = String(data: data, encoding: .utf8) { return s }
        if let s = String(data: data, encoding: .utf16) { return s }
        return String(data: data, encoding: .isoLatin1) ?? ""
    }

    private static func extractPdf(data: Data) throws -> (text: String, pageCount: Int, hitLimit: Bool) {
        guard let doc = PDFDocument(data: data) else {
            throw TranslatorError.invalidResponse("无法解析 PDF 文件，可能已损坏")
        }
        if doc.isLocked {
            throw TranslatorError.invalidResponse("该 PDF 已加密，请先解除密码保护后再导入")
        }
        var out = ""
        var hitLimit = false
        let pageCount = doc.pageCount
        for i in 0..<pageCount {
            if let page = doc.page(at: i), let s = page.string?.trimmingCharacters(in: .whitespacesAndNewlines), !s.isEmpty {
                out += s + "\n\n"
            }
            if out.count >= maxExtractedChars {
                if i < pageCount - 1 { hitLimit = true }
                break
            }
        }
        return (out, pageCount, hitLimit)
    }

    private static func extractPptx(data: Data) throws -> (text: String, slideCount: Int, hitLimit: Bool) {
        let slideRe = try NSRegularExpression(pattern: #"^ppt/slides/slide(\d+)\.xml$"#, options: [.caseInsensitive])
        let noteRe = try NSRegularExpression(pattern: #"^ppt/notesSlides/notesSlide(\d+)\.xml$"#, options: [.caseInsensitive])
        let entries = try readZipEntries(data: data) { name in
            let r = NSRange(location: 0, length: (name as NSString).length)
            return slideRe.firstMatch(in: name, range: r) != nil || noteRe.firstMatch(in: name, range: r) != nil
        }

        var slides: [Int: String] = [:]
        var notes: [Int: String] = [:]
        for (name, xmlData) in entries {
            let ns = name as NSString
            let full = NSRange(location: 0, length: ns.length)
            let parsed = OfficeXmlTextParser.extract(from: xmlData)
            guard !parsed.text.isEmpty else { continue }
            if let m = slideRe.firstMatch(in: name, range: full), let num = Int(ns.substring(with: m.range(at: 1))) {
                slides[num] = parsed.text
            } else if let m = noteRe.firstMatch(in: name, range: full), let num = Int(ns.substring(with: m.range(at: 1))) {
                notes[num] = parsed.text
            }
        }
        let allNums = Set(slides.keys).union(notes.keys).sorted()
        var out = ""
        var hitLimit = false
        for (idx, num) in allNums.enumerated() {
            out += "[Slide \(num)]\n"
            if let body = slides[num], !body.isEmpty {
                out += "\(body)\n"
            }
            if let note = notes[num], !note.isEmpty {
                out += "Notes: \(note)\n"
            }
            out += "\n"
            if out.count >= maxExtractedChars {
                if idx < allNums.count - 1 { hitLimit = true }
                break
            }
        }
        return (out, allNums.count, hitLimit)
    }

    private static func extractDocx(data: Data) throws -> (String, Int) {
        let entries = try readZipEntries(data: data) { name in
            name.lowercased() == "word/document.xml"
        }
        guard let xmlData = entries.first?.1 else {
            throw TranslatorError.invalidResponse("未找到 DOCX 正文（word/document.xml）")
        }
        let parsed = OfficeXmlTextParser.extract(from: xmlData)
        return (parsed.text, parsed.paragraphCount)
    }

    private static func isOle2Header(_ bytes: [UInt8]) -> Bool {
        guard bytes.count >= ole2Signature.count else { return false }
        for i in 0..<ole2Signature.count {
            if bytes[i] != ole2Signature[i] { return false }
        }
        return true
    }

    private static func readZipEntries(data: Data, matching: (String) -> Bool) throws -> [(String, Data)] {
        let bytes = [UInt8](data)
        if isOle2Header(bytes) {
            throw TranslatorError.invalidResponse("该 Office 文档已加密（或为旧版二进制格式），请先解除密码保护或另存为未加密的 .pptx/.docx")
        }
        guard bytes.count >= 22 else {
            throw TranslatorError.invalidResponse("文件不是有效的 Office ZIP 文档")
        }
        func u16(_ offset: Int) -> UInt16 {
            UInt16(bytes[offset]) | (UInt16(bytes[offset + 1]) << 8)
        }
        func u32(_ offset: Int) -> UInt32 {
            UInt32(bytes[offset])
                | (UInt32(bytes[offset + 1]) << 8)
                | (UInt32(bytes[offset + 2]) << 16)
                | (UInt32(bytes[offset + 3]) << 24)
        }
        func u64(_ offset: Int) -> UInt64 {
            UInt64(u32(offset)) | (UInt64(u32(offset + 4)) << 32)
        }

        let minPos = max(0, bytes.count - 65557)
        var eocdPos = -1
        var i = bytes.count - 22
        while i >= minPos {
            if u32(i) == 0x06054b50 {
                let commentLen = Int(u16(i + 20))
                if i + 22 + commentLen == bytes.count {
                    eocdPos = i
                    break
                }
            }
            i -= 1
        }
        guard eocdPos >= 0 else {
            throw TranslatorError.invalidResponse("未找到 ZIP 目录索引，文件可能已损坏")
        }

        var totalEntries = Int(u16(eocdPos + 10))
        var cdOffset = Int(u32(eocdPos + 16))

        // ZIP64 EOCD Locator (0x07064b50) -> ZIP64 EOCD (0x06064b50)
        if (totalEntries == 0xFFFF || cdOffset == 0xFFFF_FFFF) && eocdPos >= 20 {
            let locPos = eocdPos - 20
            if u32(locPos) == 0x07064b50 {
                let z64OffVal = u64(locPos + 8)
                if bytes.count >= 56 && z64OffVal <= UInt64(bytes.count - 56) {
                    let z64Off = Int(z64OffVal)
                    if u32(z64Off) == 0x06064b50 {
                        let eCount = u64(z64Off + 32)
                        let cOff = u64(z64Off + 48)
                        if eCount <= UInt64(maxZipEntries), cOff <= UInt64(bytes.count) {
                            totalEntries = Int(eCount)
                            cdOffset = Int(cOff)
                        }
                    }
                }
            }
        }

        guard totalEntries <= maxZipEntries else {
            throw TranslatorError.invalidResponse("课件压缩包条目过多，无法安全解析")
        }
        var pos = cdOffset
        var results: [(String, Data)] = []
        var totalOut = 0

        for _ in 0..<totalEntries {
            guard pos >= 0, bytes.count - pos >= 46, u32(pos) == 0x02014b50 else { break }
            let flags = u16(pos + 8)
            let method = u16(pos + 10)
            var compSize = UInt64(u32(pos + 20))
            var uncompSize = UInt64(u32(pos + 24))
            let nameLen = Int(u16(pos + 28))
            let extraLen = Int(u16(pos + 30))
            let commentLen = Int(u16(pos + 32))
            var localOff = UInt64(u32(pos + 42))

            let tailLen = nameLen + extraLen + commentLen
            guard bytes.count - pos >= 46 + tailLen else { break }
            let nameStart = pos + 46
            let nameData = Data(bytes[nameStart..<(nameStart + nameLen)])
            let name = (String(data: nameData, encoding: .utf8) ?? "").replacingOccurrences(of: "\\", with: "/")

            let extraStart = nameStart + nameLen
            let extraEnd = extraStart + extraLen
            if uncompSize == 0xFFFF_FFFF || compSize == 0xFFFF_FFFF || localOff == 0xFFFF_FFFF {
                var ex = extraStart
                while extraEnd - ex >= 4 {
                    let headerId = u16(ex)
                    let dataSize = Int(u16(ex + 2))
                    guard extraEnd - (ex + 4) >= dataSize else { break }
                    let fieldEnd = ex + 4 + dataSize
                    if headerId == 0x0001 {
                        var zpos = ex + 4
                        if uncompSize == 0xFFFF_FFFF && fieldEnd - zpos >= 8 {
                            uncompSize = u64(zpos)
                            zpos += 8
                        }
                        if compSize == 0xFFFF_FFFF && fieldEnd - zpos >= 8 {
                            compSize = u64(zpos)
                            zpos += 8
                        }
                        if localOff == 0xFFFF_FFFF && fieldEnd - zpos >= 8 {
                            localOff = u64(zpos)
                        }
                        break
                    }
                    ex = fieldEnd
                }
            }

            pos += 46 + tailLen

            guard matching(name) else { continue }
            if (flags & 0x0001) != 0 {
                throw TranslatorError.invalidResponse("该 Office 文档已加密，请先解除密码保护后再导入")
            }
            guard bytes.count >= 30, localOff <= UInt64(bytes.count - 30) else { continue }
            let localOffsetInt = Int(localOff)
            guard u32(localOffsetInt) == 0x04034b50 else { continue }
            let lNameLen = Int(u16(localOffsetInt + 26))
            let lExtraLen = Int(u16(localOffsetInt + 28))
            let lHeaderLen = 30 + lNameLen + lExtraLen
            guard bytes.count - localOffsetInt >= lHeaderLen else { continue }
            let dataStart = localOffsetInt + lHeaderLen
            guard compSize <= UInt64(bytes.count - dataStart) else { continue }
            let compSizeInt = Int(compSize)
            let dataEnd = dataStart + compSizeInt

            let remaining = maxUncompressedBytes - totalOut
            guard remaining > 0 else {
                throw TranslatorError.invalidResponse("课件解压后体积过大（超过 20 MB），请拆分后再试")
            }

            let payload: Data
            if method == 0 {
                guard compSizeInt <= remaining else {
                    throw TranslatorError.invalidResponse("课件解压后体积过大（超过 20 MB），请拆分后再试")
                }
                payload = Data(bytes[dataStart..<dataEnd])
            } else if method == 8 {
                payload = try inflateRawDeflate(bytes: bytes, start: dataStart, length: compSizeInt, maxOutputBytes: remaining)
            } else {
                throw TranslatorError.invalidResponse("不支持的 ZIP 压缩方式 (\(method))")
            }

            totalOut += payload.count
            if totalOut > maxUncompressedBytes {
                throw TranslatorError.invalidResponse("课件解压后体积过大（超过 20 MB），请拆分后再试")
            }
            results.append((name, payload))
        }
        return results
    }

    private static func inflateRawDeflate(bytes: [UInt8], start: Int, length: Int, maxOutputBytes: Int) throws -> Data {
        if length == 0 { return Data() }
        let scratchSize = 65_536
        var scratch = [UInt8](repeating: 0, count: scratchSize)
        var output = Data()

        try bytes.withUnsafeBytes { srcRaw in
            guard let srcBase = srcRaw.baseAddress?.assumingMemoryBound(to: UInt8.self) else {
                throw TranslatorError.invalidResponse("解压 Office 文档内容失败")
            }
            try scratch.withUnsafeMutableBufferPointer { dstBuf in
                guard let dstBase = dstBuf.baseAddress else {
                    throw TranslatorError.invalidResponse("解压 Office 文档内容失败")
                }
                var stream = compression_stream(
                    dst_ptr: dstBase,
                    dst_size: 0,
                    src_ptr: srcBase.advanced(by: start),
                    src_size: 0,
                    state: nil
                )
                let initStatus = compression_stream_init(&stream, COMPRESSION_STREAM_DECODE, COMPRESSION_ZLIB)
                guard initStatus != COMPRESSION_STATUS_ERROR else {
                    throw TranslatorError.invalidResponse("解压 Office 文档内容失败")
                }
                defer { compression_stream_destroy(&stream) }

                stream.src_ptr = srcBase.advanced(by: start)
                stream.src_size = length

                while true {
                    stream.dst_ptr = dstBase
                    stream.dst_size = scratchSize
                    let status = compression_stream_process(&stream, Int32(COMPRESSION_STREAM_FINALIZE.rawValue))
                    let produced = scratchSize - stream.dst_size
                    if produced > 0 {
                        if output.count + produced > maxOutputBytes {
                            throw TranslatorError.invalidResponse("课件解压后体积过大（超过 20 MB），请拆分后再试")
                        }
                        output.append(dstBase, count: produced)
                    }
                    if status == COMPRESSION_STATUS_END {
                        break
                    }
                    if status == COMPRESSION_STATUS_ERROR || (produced == 0 && stream.src_size == 0) {
                        throw TranslatorError.invalidResponse("解压 Office 文档内容失败")
                    }
                }
            }
        }
        return output
    }

    private static func cleanAndTruncate(_ raw: String, hitLimit: Bool = false) -> (String, Bool) {
        let norm = raw
            .replacingOccurrences(of: "\r\n", with: "\n")
            .replacingOccurrences(of: "\r", with: "\n")
            .replacingOccurrences(of: "[ \\t]{2,}", with: " ", options: .regularExpression)
            .replacingOccurrences(of: "\\n{3,}", with: "\n\n", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines)
        if norm.count > maxExtractedChars {
            return (String(norm.prefix(maxExtractedChars)).trimmingCharacters(in: .whitespacesAndNewlines), true)
        }
        return (norm, hitLimit)
    }
}

private final class OfficeXmlTextParser: NSObject, XMLParserDelegate {
    private var inTextElement = false
    private var paragraphStack: [String] = []
    private var looseText = ""
    private var paragraphs: [String] = []

    static func extract(from data: Data) -> (text: String, paragraphCount: Int) {
        let delegate = OfficeXmlTextParser()
        let parser = XMLParser(data: data)
        parser.shouldResolveExternalEntities = false
        parser.delegate = delegate
        parser.parse()
        while let leftover = delegate.paragraphStack.popLast() {
            let trimmed = leftover.trimmingCharacters(in: .whitespacesAndNewlines)
            if !trimmed.isEmpty { delegate.paragraphs.append(trimmed) }
        }
        if !delegate.paragraphs.isEmpty {
            return (delegate.paragraphs.joined(separator: "\n"), delegate.paragraphs.count)
        }
        let fallback = delegate.looseText.trimmingCharacters(in: .whitespacesAndNewlines)
        return (fallback, fallback.isEmpty ? 0 : 1)
    }

    private func appendFragment(_ s: String) {
        if !paragraphStack.isEmpty {
            paragraphStack[paragraphStack.count - 1] += s
        } else {
            looseText += s
        }
    }

    private static func localName(_ elementName: String) -> String {
        if let idx = elementName.lastIndex(of: ":") {
            return String(elementName[elementName.index(after: idx)...])
        }
        return elementName
    }

    func parser(_ parser: XMLParser, didStartElement elementName: String, namespaceURI: String?, qualifiedName qName: String?, attributes attributeDict: [String: String] = [:]) {
        let local = Self.localName(elementName)
        if local == "p" {
            paragraphStack.append("")
        } else if local == "t" {
            inTextElement = true
        } else if local == "br" || local == "cr" {
            appendFragment("\n")
        } else if local == "tab" {
            appendFragment(" ")
        }
    }

    func parser(_ parser: XMLParser, foundCharacters string: String) {
        if inTextElement {
            appendFragment(string)
        }
    }

    func parser(_ parser: XMLParser, didEndElement elementName: String, namespaceURI: String?, qualifiedName qName: String?) {
        let local = Self.localName(elementName)
        if local == "t" {
            inTextElement = false
        } else if local == "p" {
            if let finished = paragraphStack.popLast() {
                let trimmed = finished.trimmingCharacters(in: .whitespacesAndNewlines)
                if !trimmed.isEmpty {
                    paragraphs.append(trimmed)
                }
            }
        }
    }
}
