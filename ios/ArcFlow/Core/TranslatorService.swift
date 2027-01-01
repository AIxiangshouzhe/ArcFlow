import Foundation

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
            "你是电气工程与电动汽车专业的助教。请从用户粘贴的课件/PPT/大纲文本中，提取最值得在课堂实时语音识别和翻译中重点保护的专业术语（最多 25 条）。",
            "请严格返回 JSON 数组，不要包含 Markdown 代码块或任何解释。格式如下：",
            #"[{"english":"term","chinese":"中文规范译名","keepEnglish":true,"notes":"简短解释"}]"#,
        ].joined(separator: "\n")

        let raw = try await runWithLlmFailover(settings: settings) { baseUrl, apiKey, model in
            try await callChatCompletion(
                baseUrl: baseUrl,
                apiKey: apiKey,
                model: model,
                systemPrompt: systemPrompt,
                userPrompt: "课程：\(courseName)\n\n课件文本：\n\(String(slideText.prefix(6000)))",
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
