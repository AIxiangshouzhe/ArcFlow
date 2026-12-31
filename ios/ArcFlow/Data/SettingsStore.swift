import Foundation

/// Local-first UserDefaults persistence (100% reliable on unsigned/sideloaded IPAs without keychain entitlement issues).
public enum SettingsStore {
    private static let key = "arcflow_settings_v1"

    public static func load(defaults: UserDefaults = .standard) -> AppSettings {
        guard let data = defaults.data(forKey: key),
              var decoded = try? JSONDecoder().decode(AppSettings.self, from: data)
        else {
            return AppSettings()
        }
        if decoded.translationMode == "FREE_FALLBACK" || decoded.translationMode == "MLKIT_OFFLINE" {
            decoded.translationMode = TranslationMode.freeShielded.rawValue
        }
        return decoded
    }

    public static func save(_ settings: AppSettings, defaults: UserDefaults = .standard) {
        if let data = try? JSONEncoder().encode(settings) {
            defaults.set(data, forKey: key)
        }
    }
}
