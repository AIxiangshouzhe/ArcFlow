import SwiftUI
import UniformTypeIdentifiers

/// Native iOS 26 Settings Sheet mirroring all 3 WebUI Settings Panes (语音识别 / 翻译引擎 / 通用)
/// including live connection/translation testers and WebUI-compatible arcflow-backup v2 JSON import/export.
public struct SettingsSheetView: View {
    @Bindable var store: ArcFlowStore
    @Environment(\.dismiss) private var dismiss

    @State private var showDgKey = false
    @State private var showLlmKey = false
    @State private var showBackupKey = false
    @State private var endpointingExpanded = false

    @State private var testingDg = false
    @State private var dgResult: (ok: Bool, text: String)? = nil

    @State private var testingLlm = false
    @State private var llmResult: (ok: Bool, text: String)? = nil

    @State private var testingBackup = false
    @State private var backupResult: (ok: Bool, text: String)? = nil

    @State private var isImporterPresented = false
    @State private var pendingImportData: Data? = nil
    @State private var isImportConfirmPresented = false

    public var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                Picker("设置分类", selection: $store.settingsPane) {
                    ForEach(SettingsPane.allCases) { pane in
                        Text(pane.title).tag(pane)
                    }
                }
                .pickerStyle(.segmented)
                .padding(.horizontal, 16)
                .padding(.vertical, 10)

                Form {
                    switch store.settingsPane {
                    case .asr:
                        asrPane
                    case .llm:
                        llmPane
                    case .general:
                        generalPane
                    }
                }
                .scrollDismissesKeyboard(.interactively)
            }
            .navigationTitle("设置")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("完成") {
                        dismiss()
                    }
                }
            }
        }
        .sheet(isPresented: $isImporterPresented) {
            DocumentCopyPicker(contentTypes: [.data]) { url in
                isImporterPresented = false
                guard let url else { return }
                Task {
                    do {
                        let data = try await Task.detached(priority: .userInitiated) {
                            let scoped = url.startAccessingSecurityScopedResource()
                            defer { if scoped { url.stopAccessingSecurityScopedResource() } }
                            return try Data(contentsOf: url)
                        }.value
                        pendingImportData = data
                        isImportConfirmPresented = true
                    } catch {
                        store.showToast("读取备份失败：\(error.localizedDescription)")
                    }
                }
            }
        }
        .alert("确认导入备份？", isPresented: $isImportConfirmPresented) {
            Button("覆盖导入", role: .destructive) {
                guard let data = pendingImportData else { return }
                pendingImportData = nil
                Task {
                    do {
                        let stats = try await store.importBackup(from: data)
                        dismiss()
                        store.showToast("已恢复 \(stats.sessions) 堂课 · \(stats.terms) 条术语")
                    } catch {
                        store.showToast("导入失败：\(error.localizedDescription)")
                    }
                }
            }
            Button("取消", role: .cancel) { pendingImportData = nil }
        } message: {
            Text("导入备份将覆盖当前本地课堂记录与术语库（API Key 保持不变），兼容 Web 版导出的 JSON 备份。")
        }
    }

    // MARK: - Pane 1: ASR

    @ViewBuilder
    private var asrPane: some View {
        Section("Deepgram 流式语音识别") {
            HStack {
                Group {
                    if showDgKey {
                        TextField("粘贴 Deepgram API Key", text: binding(\.deepgramApiKey))
                    } else {
                        SecureField("粘贴 Deepgram API Key", text: binding(\.deepgramApiKey))
                    }
                }
                .font(.system(size: 14, design: .monospaced))
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()

                Button {
                    showDgKey.toggle()
                } label: {
                    Image(systemName: showDgKey ? "eye.slash" : "eye")
                        .foregroundStyle(.secondary)
                }
                .buttonStyle(.plain)
            }

            Picker("识别模型", selection: binding(\.deepgramModel)) {
                Text("nova-3").tag("nova-3")
                Text("nova-2").tag("nova-2")
            }

            Toggle("远场自动增益 (AGC)", isOn: binding(\.agcEnabled))
        }

        Section {
            DisclosureGroup("断句参数", isExpanded: $endpointingExpanded) {
                VStack(alignment: .leading, spacing: 6) {
                    HStack {
                        Text("静音断句")
                        Spacer()
                        Text("\(store.settings.endpointingMs) ms")
                            .font(.subheadline.monospacedDigit())
                            .foregroundStyle(.secondary)
                    }
                    Slider(
                        value: Binding(
                            get: { Double(store.settings.endpointingMs) },
                            set: { val in store.updateSettings { $0.endpointingMs = Int(val) } }
                        ),
                        in: 200...1500,
                        step: 100
                    )
                }
                .padding(.vertical, 4)

                VStack(alignment: .leading, spacing: 6) {
                    HStack {
                        Text("句末判定")
                        Spacer()
                        Text("\(store.settings.utteranceEndMs) ms")
                            .font(.subheadline.monospacedDigit())
                            .foregroundStyle(.secondary)
                    }
                    Slider(
                        value: Binding(
                            get: { Double(store.settings.utteranceEndMs) },
                            set: { val in store.updateSettings { $0.utteranceEndMs = Int(val) } }
                        ),
                        in: 1000...3000,
                        step: 200
                    )
                }
                .padding(.vertical, 4)
            }
        }

        Section {
            Button {
                Task { await testDeepgram() }
            } label: {
                HStack {
                    Text(testingDg ? "连接中…" : "测试 Deepgram 连接")
                    Spacer()
                    if testingDg { ProgressView() }
                }
            }
            .disabled(testingDg)

            if let dgResult {
                Text(dgResult.text)
                    .font(.caption)
                    .foregroundStyle(dgResult.ok ? store.palette.live : store.palette.danger)
            }
        }
    }

    // MARK: - Pane 2: LLM Translation

    @ViewBuilder
    private var llmPane: some View {
        Section("翻译策略") {
            Picker("翻译模式", selection: binding(\.translationMode)) {
                ForEach(TranslationMode.allCases) { mode in
                    Text(mode.displayName).tag(mode.rawValue)
                }
            }
            .pickerStyle(.segmented)
        }

        Section("主力服务商") {
            presetGrid(currentUrl: store.settings.llmBaseUrl) { preset in
                if !preset.baseUrl.isEmpty {
                    store.updateSettings {
                        $0.llmBaseUrl = preset.baseUrl
                        $0.llmModel = preset.model
                    }
                } else {
                    if LLMPreset.matching(baseUrl: store.settings.llmBaseUrl).id != "custom" {
                        store.updateSettings { $0.llmBaseUrl = "https://" }
                    }
                }
            }
            .listRowInsets(EdgeInsets(top: 10, leading: 12, bottom: 10, trailing: 12))

            LabeledField(label: "Base URL", text: binding(\.llmBaseUrl), placeholder: "https://api.deepseek.com/v1")
            LabeledField(label: "模型", text: binding(\.llmModel), placeholder: "deepseek-chat")

            HStack {
                Group {
                    if showLlmKey {
                        TextField("API Key（可选）", text: binding(\.llmApiKey))
                    } else {
                        SecureField("API Key（可选）", text: binding(\.llmApiKey))
                    }
                }
                .font(.system(size: 14, design: .monospaced))
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                Button { showLlmKey.toggle() } label: {
                    Image(systemName: showLlmKey ? "eye.slash" : "eye").foregroundStyle(.secondary)
                }
                .buttonStyle(.plain)
            }

            Button {
                Task { await testPrimaryLlm() }
            } label: {
                HStack {
                    Text(testingLlm ? "测试中…" : "测试 EE/EV 专业句翻译")
                    Spacer()
                    if testingLlm { ProgressView() }
                }
            }
            .disabled(testingLlm)

            if let llmResult {
                Text(llmResult.text)
                    .font(.caption)
                    .foregroundStyle(llmResult.ok ? store.palette.live : store.palette.danger)
            }
        }

        Section("备用容灾线路") {
            Toggle("启用备用 LLM", isOn: binding(\.backupLlmEnabled))

            if store.settings.backupLlmEnabled {
                presetGrid(currentUrl: store.settings.backupLlmBaseUrl) { preset in
                    if !preset.baseUrl.isEmpty {
                        store.updateSettings {
                            $0.backupLlmBaseUrl = preset.baseUrl
                            $0.backupLlmModel = preset.model
                        }
                    } else {
                        if LLMPreset.matching(baseUrl: store.settings.backupLlmBaseUrl).id != "custom" {
                            store.updateSettings { $0.backupLlmBaseUrl = "https://" }
                        }
                    }
                }
                .listRowInsets(EdgeInsets(top: 10, leading: 12, bottom: 10, trailing: 12))

                LabeledField(label: "备用 URL", text: binding(\.backupLlmBaseUrl), placeholder: "https://open.bigmodel.cn/api/paas/v4")
                LabeledField(label: "备用模型", text: binding(\.backupLlmModel), placeholder: "glm-4-flash")

                HStack {
                    Group {
                        if showBackupKey {
                            TextField("粘贴备用 API Key", text: binding(\.backupLlmApiKey))
                        } else {
                            SecureField("粘贴备用 API Key", text: binding(\.backupLlmApiKey))
                        }
                    }
                    .font(.system(size: 14, design: .monospaced))
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    Button { showBackupKey.toggle() } label: {
                        Image(systemName: showBackupKey ? "eye.slash" : "eye").foregroundStyle(.secondary)
                    }
                    .buttonStyle(.plain)
                }

                Button {
                    Task { await testBackupLlm() }
                } label: {
                    HStack {
                        Text(testingBackup ? "测试中…" : "测试备用线路")
                        Spacer()
                        if testingBackup { ProgressView() }
                    }
                }
                .disabled(testingBackup)

                if let backupResult {
                    Text(backupResult.text)
                        .font(.caption)
                        .foregroundStyle(backupResult.ok ? store.palette.live : store.palette.danger)
                }
            }
        }
    }

    // MARK: - Pane 3: General

    @ViewBuilder
    private var generalPane: some View {
        Section("外观与阅读") {
            Picker("外观", selection: binding(\.darkMode)) {
                Text("深色").tag(true)
                Text("浅色").tag(false)
            }
            .pickerStyle(.segmented)

            VStack(alignment: .leading, spacing: 6) {
                HStack {
                    Text("译文字号")
                    Spacer()
                    Text("\(store.settings.fontSizePx) px")
                        .font(.subheadline.monospacedDigit())
                        .foregroundStyle(.secondary)
                }
                Slider(
                    value: Binding(
                        get: { Double(store.settings.fontSizePx) },
                        set: { val in store.updateSettings { $0.fontSizePx = Int(val) } }
                    ),
                    in: 14...26,
                    step: 1
                )
                Text("SiC MOSFET 碳化硅场效应管降低 800V 逆变器开关损耗。")
                    .font(.system(size: CGFloat(store.settings.fontSizePx)))
                    .foregroundStyle(.secondary)
                    .padding(.top, 2)
            }
            .padding(.vertical, 4)

            Toggle("上课时保持屏幕常亮", isOn: binding(\.keepScreenOn))
        }

        Section("原生 iPhone 能力") {
            HStack {
                Label("锁屏 / 后台持续收音", systemImage: "waveform.badge.mic")
                Spacer()
                Text("已启用")
                    .font(.caption.weight(.medium))
                    .foregroundStyle(store.palette.live)
            }
        }

        Section("数据备份（兼容 Web 版 JSON）") {
            Button {
                Task { await exportBackupFile() }
            } label: {
                Label("导出备份 (.json)", systemImage: "square.and.arrow.up")
            }

            Button {
                if store.isRunning {
                    store.showToast("请先结束当前录制再导入备份")
                } else {
                    isImporterPresented = true
                }
            } label: {
                Label("导入备份 (.json)", systemImage: "square.and.arrow.down")
            }
        }

        Section {
            HStack {
                Text("所有数据与密钥仅存本机")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                Spacer()
                Link(destination: URL(string: "https://github.com/AIxiangshouzhe/ArcFlow")!) {
                    Label("GitHub", systemImage: "arrow.up.right")
                        .font(.caption.weight(.medium))
                }
            }
        }
    }

    // MARK: - Helpers

    private func binding<V>(_ keyPath: WritableKeyPath<AppSettings, V>) -> Binding<V> {
        Binding(
            get: { store.settings[keyPath: keyPath] },
            set: { newVal in store.updateSettings { $0[keyPath: keyPath] = newVal } }
        )
    }

    @ViewBuilder
    private func presetGrid(currentUrl: String, onSelect: @escaping (LLMPreset) -> Void) -> some View {
        let activeId = LLMPreset.matching(baseUrl: currentUrl).id
        let columns = [GridItem(.adaptive(minimum: 84), spacing: 8)]
        LazyVGrid(columns: columns, spacing: 8) {
            ForEach(LLMPreset.all) { preset in
                let isActive = preset.id == activeId
                Button {
                    ArcHaptics.light()
                    onSelect(preset)
                } label: {
                    Text(preset.shortLabel)
                        .font(.system(size: 12.5, weight: isActive ? .semibold : .medium))
                        .foregroundStyle(isActive ? store.palette.ctaText : store.palette.textSecondary)
                        .lineLimit(1)
                        .frame(maxWidth: .infinity)
                        .frame(height: 32)
                        .background(isActive ? store.palette.ctaBg : store.palette.surfaceSubtle, in: Capsule())
                        .overlay(Capsule().stroke(isActive ? Color.clear : store.palette.border, lineWidth: 0.75))
                }
                .buttonStyle(.plain)
            }
        }
    }

    private func testDeepgram() async {
        testingDg = true
        dgResult = nil
        defer { testingDg = false }
        do {
            let msg = try await DeepgramStreamingClient.testConnection(
                apiKey: store.settings.deepgramApiKey,
                model: store.settings.deepgramModel
            )
            dgResult = (true, msg)
        } catch {
            dgResult = (false, error.localizedDescription)
        }
    }

    private func testPrimaryLlm() async {
        testingLlm = true
        llmResult = nil
        defer { testingLlm = false }
        do {
            let msg = try await TranslatorService.testLlmTranslation(
                baseUrl: store.settings.llmBaseUrl,
                apiKey: store.settings.llmApiKey,
                model: store.settings.llmModel,
                glossary: store.allTerms
            )
            llmResult = (true, msg)
        } catch {
            llmResult = (false, error.localizedDescription)
        }
    }

    private func testBackupLlm() async {
        testingBackup = true
        backupResult = nil
        defer { testingBackup = false }
        do {
            let msg = try await TranslatorService.testLlmTranslation(
                baseUrl: store.settings.backupLlmBaseUrl,
                apiKey: store.settings.backupLlmApiKey,
                model: store.settings.backupLlmModel,
                glossary: store.allTerms
            )
            backupResult = (true, msg)
        } catch {
            backupResult = (false, error.localizedDescription)
        }
    }

    private func exportBackupFile() async {
        do {
            let (url, payload) = try await store.buildBackupFile()
            dismiss()
            try? await Task.sleep(nanoseconds: 250_000_000)
            store.shareExportURL = url
            store.isShareSheetPresented = true
            store.showToast("已导出备份（\(payload.data.sessions.count) 堂课 · \(payload.data.terms.count) 条术语）")
        } catch {
            store.showToast("导出失败：\(error.localizedDescription)")
        }
    }
}

private struct LabeledField: View {
    let label: String
    @Binding var text: String
    let placeholder: String

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(label)
                .font(.caption)
                .foregroundStyle(.secondary)
            TextField(placeholder, text: $text)
                .font(.system(size: 13.5, design: .monospaced))
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
        }
        .padding(.vertical, 2)
    }
}
