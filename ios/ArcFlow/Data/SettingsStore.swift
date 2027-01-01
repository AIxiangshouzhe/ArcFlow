import Foundation
import Security

/// Outcome of reading a Keychain item so callers can distinguish "no item yet"
/// from entitlement/access errors (e.g. `errSecMissingEntitlement` / `-34018` on sideloaded IPAs).
public enum KeychainReadStatus: Equatable, Sendable {
    case found(Data)
    case notFound
    case unavailable(OSStatus)
}

/// Abstract Keychain backend to enable deterministic unit testing of Keychain & `-34018` fallback paths.
public protocol KeychainBackend: Sendable {
    func read(service: String, account: String) -> KeychainReadStatus
    func write(_ data: Data, service: String, account: String) -> OSStatus
    func delete(service: String, account: String) -> OSStatus
}

/// Default iOS Security.framework Keychain implementation.
public struct SystemKeychainBackend: KeychainBackend {
    public init() {}

    public func read(service: String, account: String) -> KeychainReadStatus {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne,
        ]
        var result: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &result)
        if status == errSecSuccess, let data = result as? Data {
            return .found(data)
        }
        if status == errSecItemNotFound {
            return .notFound
        }
        return .unavailable(status)
    }

    public func write(_ data: Data, service: String, account: String) -> OSStatus {
        let identity: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
        ]
        let attributes: [String: Any] = [
            kSecValueData as String: data,
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        ]
        let updateStatus = SecItemUpdate(identity as CFDictionary, attributes as CFDictionary)
        if updateStatus == errSecSuccess {
            return errSecSuccess
        }
        if updateStatus == errSecItemNotFound {
            var addItem = identity
            addItem[kSecValueData as String] = data
            addItem[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
            return SecItemAdd(addItem as CFDictionary, nil)
        }
        return updateStatus
    }

    public func delete(service: String, account: String) -> OSStatus {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
        ]
        let status = SecItemDelete(query as CFDictionary)
        return (status == errSecItemNotFound) ? errSecSuccess : status
    }
}

/// Settings persistence separating non-sensitive preferences (`UserDefaults`) from
/// sensitive API keys (Keychain first with `AfterFirstUnlockThisDeviceOnly`, falling back
/// to an excluded-from-backup, file-protected file under `Application Support` when
/// sideloaded/re-signed certificates return Keychain errors such as `-34018`).
public enum SettingsStore {
    private static let key = "arcflow_settings_v1"
    private static let keychainService = "com.shishifanyi.arcflow.secrets"
    private static let keychainAccount = "api_keys_v1"

    private struct ApiKeySecrets: Codable, Equatable, Sendable {
        var deepgramApiKey: String = ""
        var llmApiKey: String = ""
        var backupLlmApiKey: String = ""

        var isEmpty: Bool {
            deepgramApiKey.isEmpty && llmApiKey.isEmpty && backupLlmApiKey.isEmpty
        }

        init(deepgramApiKey: String = "", llmApiKey: String = "", backupLlmApiKey: String = "") {
            self.deepgramApiKey = deepgramApiKey
            self.llmApiKey = llmApiKey
            self.backupLlmApiKey = backupLlmApiKey
        }

        init(from settings: AppSettings) {
            self.deepgramApiKey = settings.deepgramApiKey
            self.llmApiKey = settings.llmApiKey
            self.backupLlmApiKey = settings.backupLlmApiKey
        }
    }

    /// Non-sensitive subset written to `UserDefaults`; intentionally omits all API key fields.
    private struct StoredPreferences: Codable, Sendable {
        var deepgramModel: String
        var endpointingMs: Int
        var utteranceEndMs: Int
        var translationMode: String
        var llmBaseUrl: String
        var llmModel: String
        var backupLlmEnabled: Bool
        var backupLlmBaseUrl: String
        var backupLlmModel: String
        var activeCourseId: Int64
        var agcEnabled: Bool
        var fontSizePx: Int
        var darkMode: Bool
        var keepScreenOn: Bool

        init(from s: AppSettings) {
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

        init(from decoder: Decoder) throws {
            let defaults = AppSettings()
            let c = try decoder.container(keyedBy: CodingKeys.self)
            self.deepgramModel = try c.decodeIfPresent(String.self, forKey: .deepgramModel) ?? defaults.deepgramModel
            self.endpointingMs = try c.decodeIfPresent(Int.self, forKey: .endpointingMs) ?? defaults.endpointingMs
            self.utteranceEndMs = try c.decodeIfPresent(Int.self, forKey: .utteranceEndMs) ?? defaults.utteranceEndMs
            self.translationMode = try c.decodeIfPresent(String.self, forKey: .translationMode) ?? defaults.translationMode
            self.llmBaseUrl = try c.decodeIfPresent(String.self, forKey: .llmBaseUrl) ?? defaults.llmBaseUrl
            self.llmModel = try c.decodeIfPresent(String.self, forKey: .llmModel) ?? defaults.llmModel
            self.backupLlmEnabled = try c.decodeIfPresent(Bool.self, forKey: .backupLlmEnabled) ?? defaults.backupLlmEnabled
            self.backupLlmBaseUrl = try c.decodeIfPresent(String.self, forKey: .backupLlmBaseUrl) ?? defaults.backupLlmBaseUrl
            self.backupLlmModel = try c.decodeIfPresent(String.self, forKey: .backupLlmModel) ?? defaults.backupLlmModel
            self.activeCourseId = try c.decodeIfPresent(Int64.self, forKey: .activeCourseId) ?? defaults.activeCourseId
            self.agcEnabled = try c.decodeIfPresent(Bool.self, forKey: .agcEnabled) ?? defaults.agcEnabled
            self.fontSizePx = try c.decodeIfPresent(Int.self, forKey: .fontSizePx) ?? defaults.fontSizePx
            self.darkMode = try c.decodeIfPresent(Bool.self, forKey: .darkMode) ?? defaults.darkMode
            self.keepScreenOn = try c.decodeIfPresent(Bool.self, forKey: .keepScreenOn) ?? defaults.keepScreenOn
        }

        func toAppSettings(secrets: ApiKeySecrets) -> AppSettings {
            var s = AppSettings()
            s.deepgramApiKey = secrets.deepgramApiKey
            s.deepgramModel = deepgramModel
            s.endpointingMs = endpointingMs
            s.utteranceEndMs = utteranceEndMs
            s.translationMode = translationMode
            s.llmBaseUrl = llmBaseUrl
            s.llmApiKey = secrets.llmApiKey
            s.llmModel = llmModel
            s.backupLlmEnabled = backupLlmEnabled
            s.backupLlmBaseUrl = backupLlmBaseUrl
            s.backupLlmApiKey = secrets.backupLlmApiKey
            s.backupLlmModel = backupLlmModel
            s.activeCourseId = activeCourseId
            s.agcEnabled = agcEnabled
            s.fontSizePx = fontSizePx
            s.darkMode = darkMode
            s.keepScreenOn = keepScreenOn
            return s
        }
    }

    /// Used strictly for one-time migration of legacy `UserDefaults` payloads that stored API keys.
    private struct LegacySecretsPayload: Decodable {
        var deepgramApiKey: String?
        var llmApiKey: String?
        var backupLlmApiKey: String?

        var hasAnyNonEmptyKey: Bool {
            !(deepgramApiKey ?? "").isEmpty ||
            !(llmApiKey ?? "").isEmpty ||
            !(backupLlmApiKey ?? "").isEmpty
        }

        var hasAnyKeyField: Bool {
            deepgramApiKey != nil || llmApiKey != nil || backupLlmApiKey != nil
        }
    }

    public static func defaultFallbackFileURL() -> URL? {
        guard let appSupport = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first else {
            return nil
        }
        return appSupport
            .appendingPathComponent("ArcFlow", isDirectory: true)
            .appendingPathComponent("Secrets", isDirectory: true)
            .appendingPathComponent("secrets_v1.json", isDirectory: false)
    }

    public static func load(
        defaults: UserDefaults = .standard,
        keychain: any KeychainBackend = SystemKeychainBackend(),
        fallbackFileURL: URL? = defaultFallbackFileURL()
    ) -> AppSettings {
        let rawDefaultsData = defaults.data(forKey: key)
        var prefs: StoredPreferences
        if let rawDefaultsData,
           let decoded = try? JSONDecoder().decode(StoredPreferences.self, from: rawDefaultsData) {
            prefs = decoded
        } else {
            prefs = StoredPreferences(from: AppSettings())
        }

        if prefs.translationMode == "FREE_FALLBACK" || prefs.translationMode == "MLKIT_OFFLINE" {
            prefs.translationMode = TranslationMode.freeShielded.rawValue
        }

        var secrets = loadSecrets(keychain: keychain, fallbackFileURL: fallbackFileURL)

        // One-time migration from legacy UserDefaults payloads containing plaintext API keys.
        if let rawDefaultsData,
           let legacy = try? JSONDecoder().decode(LegacySecretsPayload.self, from: rawDefaultsData),
           legacy.hasAnyKeyField {
            if legacy.hasAnyNonEmptyKey {
                var merged = secrets
                if merged.deepgramApiKey.isEmpty, let v = legacy.deepgramApiKey, !v.isEmpty {
                    merged.deepgramApiKey = v
                }
                if merged.llmApiKey.isEmpty, let v = legacy.llmApiKey, !v.isEmpty {
                    merged.llmApiKey = v
                }
                if merged.backupLlmApiKey.isEmpty, let v = legacy.backupLlmApiKey, !v.isEmpty {
                    merged.backupLlmApiKey = v
                }
                secrets = merged
                if saveSecrets(merged, keychain: keychain, fallbackFileURL: fallbackFileURL) {
                    writePreferences(prefs, defaults: defaults)
                }
            } else {
                // Legacy payload had empty key fields; scrub them from UserDefaults cleanly.
                writePreferences(prefs, defaults: defaults)
            }
        }

        return prefs.toAppSettings(secrets: secrets)
    }

    @discardableResult
    public static func save(
        _ settings: AppSettings,
        defaults: UserDefaults = .standard,
        keychain: any KeychainBackend = SystemKeychainBackend(),
        fallbackFileURL: URL? = defaultFallbackFileURL()
    ) -> Bool {
        writePreferences(StoredPreferences(from: settings), defaults: defaults)
        return saveSecrets(ApiKeySecrets(from: settings), keychain: keychain, fallbackFileURL: fallbackFileURL)
    }

    // MARK: - Private Helpers

    private static func writePreferences(_ prefs: StoredPreferences, defaults: UserDefaults) {
        if let data = try? JSONEncoder().encode(prefs) {
            defaults.set(data, forKey: key)
        }
    }

    private static func loadSecrets(
        keychain: any KeychainBackend,
        fallbackFileURL: URL?
    ) -> ApiKeySecrets {
        switch keychain.read(service: keychainService, account: keychainAccount) {
        case .found(let data):
            if let decoded = try? JSONDecoder().decode(ApiKeySecrets.self, from: data) {
                return decoded
            }
            return readFallbackSecrets(from: fallbackFileURL) ?? ApiKeySecrets()

        case .notFound:
            if let fallback = readFallbackSecrets(from: fallbackFileURL), !fallback.isEmpty {
                // If Keychain is now accessible (e.g. moved from unsigned to signed build),
                // promote fallback secrets into Keychain and clean up the fallback file.
                if let encoded = try? JSONEncoder().encode(fallback),
                   keychain.write(encoded, service: keychainService, account: keychainAccount) == errSecSuccess {
                    removeFallbackFile(fallbackFileURL)
                }
                return fallback
            }
            return ApiKeySecrets()

        case .unavailable:
            return readFallbackSecrets(from: fallbackFileURL) ?? ApiKeySecrets()
        }
    }

    private static func saveSecrets(
        _ secrets: ApiKeySecrets,
        keychain: any KeychainBackend,
        fallbackFileURL: URL?
    ) -> Bool {
        if secrets.isEmpty {
            _ = keychain.delete(service: keychainService, account: keychainAccount)
            removeFallbackFile(fallbackFileURL)
            return true
        }

        guard let encoded = try? JSONEncoder().encode(secrets) else {
            return false
        }

        let status = keychain.write(encoded, service: keychainService, account: keychainAccount)
        if status == errSecSuccess {
            removeFallbackFile(fallbackFileURL)
            return true
        }

        // Keychain failed (e.g. `-34018` errSecMissingEntitlement on free/re-signed certs):
        // fall back to an excluded-from-backup, file-protected file under Application Support.
        return writeFallbackSecrets(encoded, to: fallbackFileURL)
    }

    private static func readFallbackSecrets(from fileURL: URL?) -> ApiKeySecrets? {
        guard let fileURL,
              FileManager.default.fileExists(atPath: fileURL.path),
              let data = try? Data(contentsOf: fileURL),
              let decoded = try? JSONDecoder().decode(ApiKeySecrets.self, from: data)
        else {
            return nil
        }
        return decoded
    }

    private static func writeFallbackSecrets(_ data: Data, to fileURL: URL?) -> Bool {
        guard let fileURL else { return false }
        let fm = FileManager.default
        let dirURL = fileURL.deletingLastPathComponent()
        do {
            try fm.createDirectory(at: dirURL, withIntermediateDirectories: true, attributes: [.posixPermissions: 0o700])
            var dirValues = URLResourceValues()
            dirValues.isExcludedFromBackup = true
            var mutableDirURL = dirURL
            try? mutableDirURL.setResourceValues(dirValues)

            try data.write(to: fileURL, options: [.atomic, .completeFileProtectionUnlessOpen])

            try? fm.setAttributes([.posixPermissions: 0o600], ofItemAtPath: fileURL.path)

            // Re-apply isExcludedFromBackup after atomic write (atomic replace creates a fresh inode).
            var fileValues = URLResourceValues()
            fileValues.isExcludedFromBackup = true
            var mutableFileURL = fileURL
            try mutableFileURL.setResourceValues(fileValues)
            return true
        } catch {
            return false
        }
    }

    private static func removeFallbackFile(_ fileURL: URL?) {
        guard let fileURL, FileManager.default.fileExists(atPath: fileURL.path) else { return }
        try? FileManager.default.removeItem(at: fileURL)
    }
}
