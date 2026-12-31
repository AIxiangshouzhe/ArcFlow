import Foundation

public struct KeytermBudgetResult: Sendable, Equatable {
    public let selectedTerms: [String]
    public let selectedCount: Int
    public let totalEnabledCount: Int
    public let estimatedTokens: Int
    public let tokenLimit: Int
    public let isNova3: Bool
}

public enum KeytermBudgeter {
    public static let nova3TokenBudget = 350
    public static let nova2MaxKeywords = 80
    private static let maxQuerySegmentChars = 3500

    public static func estimateTokens(_ term: String) -> Int {
        let cleaned = term.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleaned.isEmpty else { return 0 }
        let words = cleaned.split { $0.isWhitespace }.map(String.init)
        var total = 0
        let sepChars = CharacterSet(charactersIn: "-_/")
        for w in words {
            let subPieces = w.components(separatedBy: sepChars).filter { !$0.isEmpty }.count
            let lenEstimate = (w.count + 3) / 4
            total += max(1, subPieces, lenEstimate)
        }
        return total
    }

    public static func selectBudget(
        courseTerms: [GlossaryTerm],
        generalTerms: [GlossaryTerm],
        model: String = "nova-3"
    ) -> KeytermBudgetResult {
        let isNova3 = (model.isEmpty ? "nova-3" : model).lowercased().hasPrefix("nova-3")
        let enabledPrimary = courseTerms.compactMap { t -> String? in
            guard t.boostInAsr else { return nil }
            let s = t.englishTerm.trimmingCharacters(in: .whitespacesAndNewlines)
            return s.isEmpty ? nil : s
        }
        let enabledGeneral = generalTerms.compactMap { t -> String? in
            guard t.boostInAsr else { return nil }
            let s = t.englishTerm.trimmingCharacters(in: .whitespacesAndNewlines)
            return s.isEmpty ? nil : s
        }

        var seen = Set<String>()
        var candidates: [String] = []
        for t in enabledPrimary + enabledGeneral {
            let k = t.lowercased()
            if seen.insert(k).inserted {
                candidates.append(t)
            }
        }

        let tokenLimit = isNova3 ? nova3TokenBudget : nova2MaxKeywords
        var selected: [String] = []
        var usedTokens = 0
        var urlChars = 0

        for term in candidates {
            let cost = isNova3 ? estimateTokens(term) : 1
            if cost == 0 { continue }
            let encoded = term.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? term
            let encodedLen = encoded.count + (isNova3 ? 10 : 13)
            if usedTokens + cost > tokenLimit { continue }
            if urlChars + encodedLen > maxQuerySegmentChars { continue }
            selected.append(term)
            usedTokens += cost
            urlChars += encodedLen
        }

        return KeytermBudgetResult(
            selectedTerms: selected,
            selectedCount: selected.count,
            totalEnabledCount: candidates.count,
            estimatedTokens: usedTokens,
            tokenLimit: tokenLimit,
            isNova3: isNova3
        )
    }

    public static func buildQueryItems(
        courseTerms: [GlossaryTerm],
        generalTerms: [GlossaryTerm],
        model: String = "nova-3"
    ) -> [URLQueryItem] {
        let budget = selectBudget(courseTerms: courseTerms, generalTerms: generalTerms, model: model)
        if budget.isNova3 {
            return budget.selectedTerms.map { URLQueryItem(name: "keyterm", value: $0) }
        }
        return budget.selectedTerms.map { URLQueryItem(name: "keywords", value: "\($0):2") }
    }
}
