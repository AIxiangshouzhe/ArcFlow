import Foundation

public struct MatchedTermSpan: Sendable {
    public let utf16Range: NSRange
    public let term: MatchedTermRef
}

public struct GlossaryMatchResult: Sendable {
    public let matchedTerms: [MatchedTermRef]
    public let spans: [MatchedTermSpan]
}

public struct ShieldedText: Sendable {
    public let maskedText: String
    public let replacements: [Int: String]
    public let matchedTerms: [MatchedTermRef]
}

public enum GlossaryMatcher {
    private final class RegexCache: @unchecked Sendable {
        private let lock = NSLock()
        private var storage: [String: NSRegularExpression] = [:]

        func regex(for key: String) -> NSRegularExpression? {
            lock.withLock { storage[key] }
        }

        func store(_ regex: NSRegularExpression, for key: String) {
            lock.withLock {
                if storage.count > 1024 { storage.removeAll(keepingCapacity: true) }
                storage[key] = regex
            }
        }
    }

    private static let regexCache = RegexCache()
    private static let restoreTokenRegex = try! NSRegularExpression(pattern: "(?<![A-Za-z0-9])ARCX(\\d+)X(?![A-Za-z0-9])", options: [.caseInsensitive])
    private static let cjkSpaceLeftRegex = try? NSRegularExpression(pattern: "([\\u4e00-\\u9fa5])\\s+([\\u4e00-\\u9fa5（])")
    private static let cjkSpaceRightRegex = try? NSRegularExpression(pattern: "(）)\\s+([\\u4e00-\\u9fa5])")

    private static func isAsciiAlphaNum(_ scalar: UnicodeScalar) -> Bool {
        let v = scalar.value
        return (v >= 48 && v <= 57) || (v >= 65 && v <= 90) || (v >= 97 && v <= 122)
    }

    private static func boundaryRegex(for term: String) -> NSRegularExpression? {
        let cacheKey = term.lowercased()
        if let cached = regexCache.regex(for: cacheKey) {
            return cached
        }
        let escaped = NSRegularExpression.escapedPattern(for: term)
        let firstAlpha = term.unicodeScalars.first.map(isAsciiAlphaNum) ?? false
        let lastAlpha = term.unicodeScalars.last.map(isAsciiAlphaNum) ?? false
        let prefix = firstAlpha ? "(?<![A-Za-z0-9])" : ""
        let suffix = lastAlpha ? "(?![A-Za-z0-9])" : ""
        guard let re = try? NSRegularExpression(pattern: "\(prefix)\(escaped)\(suffix)", options: [.caseInsensitive]) else {
            return nil
        }
        regexCache.store(re, for: cacheKey)
        return re
    }

    public static func match(text: String, glossary: [GlossaryTerm]) -> GlossaryMatchResult {
        match(text: text, refs: glossary.map(\.asMatchedRef))
    }

    public static func match(text: String, refs: [MatchedTermRef]) -> GlossaryMatchResult {
        guard !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty, !refs.isEmpty else {
            return GlossaryMatchResult(matchedTerms: [], spans: [])
        }

        var seen = Set<String>()
        let sorted = refs
            .filter { !$0.englishTerm.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
            .filter { seen.insert($0.englishTerm.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()).inserted }
            .sorted {
                $0.englishTerm.trimmingCharacters(in: .whitespacesAndNewlines).count >
                $1.englishTerm.trimmingCharacters(in: .whitespacesAndNewlines).count
            }

        let nsText = text as NSString
        let utf16Len = nsText.length
        var occupied = [Bool](repeating: false, count: utf16Len)
        var spans: [MatchedTermSpan] = []
        var matchedMap: [String: MatchedTermRef] = [:]

        for term in sorted {
            let needle = term.englishTerm.trimmingCharacters(in: .whitespacesAndNewlines)
            guard let regex = boundaryRegex(for: needle) else { continue }
            let fullRange = NSRange(location: 0, length: utf16Len)
            let matches = regex.matches(in: text, options: [], range: fullRange)
            for m in matches {
                let r = m.range
                guard r.location >= 0, r.length > 0, r.location + r.length <= utf16Len else { continue }
                var overlaps = false
                for i in r.location..<(r.location + r.length) {
                    if occupied[i] { overlaps = true; break }
                }
                if !overlaps {
                    for i in r.location..<(r.location + r.length) {
                        occupied[i] = true
                    }
                    spans.append(MatchedTermSpan(utf16Range: r, term: term))
                    let key = needle.lowercased()
                    if matchedMap[key] == nil {
                        matchedMap[key] = term
                    }
                }
            }
        }

        spans.sort { $0.utf16Range.location < $1.utf16Range.location }
        var orderedKeys = Set<String>()
        var matchedList: [MatchedTermRef] = []
        for span in spans {
            let key = span.term.englishTerm.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            if orderedKeys.insert(key).inserted, let ref = matchedMap[key] {
                matchedList.append(ref)
            }
        }
        return GlossaryMatchResult(matchedTerms: matchedList, spans: spans)
    }

    public static func shieldTerms(text: String, matchedTerms: [MatchedTermRef]) -> ShieldedText {
        let result = match(text: text, refs: matchedTerms)
        guard !result.spans.isEmpty else {
            return ShieldedText(maskedText: text, replacements: [:], matchedTerms: [])
        }
        let nsText = text as NSString
        var masked = ""
        var replacements: [Int: String] = [:]
        var cursor = 0

        for (idx, span) in result.spans.enumerated() {
            if span.utf16Range.location > cursor {
                masked += nsText.substring(with: NSRange(location: cursor, length: span.utf16Range.location - cursor))
            }
            let token = "ARCX\(idx)X"
            replacements[idx] = span.term.keepEnglish
                ? "\(span.term.chineseTranslation)（\(span.term.englishTerm)）"
                : span.term.chineseTranslation
            masked += token
            cursor = span.utf16Range.location + span.utf16Range.length
        }
        if cursor < nsText.length {
            masked += nsText.substring(from: cursor)
        }
        return ShieldedText(maskedText: masked, replacements: replacements, matchedTerms: result.matchedTerms)
    }

    public static func restoreTerms(translated: String, shielded: ShieldedText) -> String {
        guard !shielded.replacements.isEmpty else {
            return translated.trimmingCharacters(in: .whitespacesAndNewlines)
        }
        var restoredIds = Set<Int>()
        let nsInput = translated as NSString
        let matches = restoreTokenRegex.matches(in: translated, options: [], range: NSRange(location: 0, length: nsInput.length))

        var out = ""
        var cursor = 0
        for m in matches {
            if m.range.location > cursor {
                out += nsInput.substring(with: NSRange(location: cursor, length: m.range.location - cursor))
            }
            let idStr = nsInput.substring(with: m.range(at: 1))
            if let idx = Int(idStr), let val = shielded.replacements[idx] {
                restoredIds.insert(idx)
                out += val
            } else {
                out += nsInput.substring(with: m.range)
            }
            cursor = m.range.location + m.range.length
        }
        if cursor < nsInput.length {
            out += nsInput.substring(from: cursor)
        }

        // Clean stray spaces around restored Chinese phrases
        if let re1 = cjkSpaceLeftRegex {
            out = re1.stringByReplacingMatches(in: out, range: NSRange(location: 0, length: (out as NSString).length), withTemplate: "$1$2")
        }
        if let re2 = cjkSpaceRightRegex {
            out = re2.stringByReplacingMatches(in: out, range: NSRange(location: 0, length: (out as NSString).length), withTemplate: "$1$2")
        }
        out = out.trimmingCharacters(in: .whitespacesAndNewlines)

        var missed: [String] = []
        for idx in shielded.replacements.keys.sorted() {
            if !restoredIds.contains(idx), let val = shielded.replacements[idx], !missed.contains(val) {
                missed.append(val)
            }
        }
        return missed.isEmpty ? out : "\(out)（含术语：\(missed.joined(separator: "、"))）"
    }
}
