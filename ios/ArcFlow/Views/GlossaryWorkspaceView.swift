import SwiftUI
import UniformTypeIdentifiers

/// Native Glossary Workspace matching WebUI (#tab-glossary):
/// Course pills, add/delete course, search, ASR keyterm token budget progress, CSV import, AI slide extract, term CRUD.
public struct GlossaryWorkspaceView: View {
    @Bindable var store: ArcFlowStore
    let onOpenSidebar: () -> Void

    @State private var searchText: String = ""
    @State private var editingTerm: GlossaryTerm? = nil
    @State private var isAddTermPresented: Bool = false
    @State private var isNewCoursePresented: Bool = false
    @State private var isDeleteCourseConfirm: Bool = false
    @State private var isCsvImportPresented: Bool = false
    @State private var isAiExtractPresented: Bool = false

    private var selectedCourseId: Int64 {
        store.glossaryCourseId ?? store.courses.first?.id ?? 1
    }

    private var selectedCourse: Course? {
        store.courses.first { $0.id == selectedCourseId } ?? store.courses.first
    }

    private var filteredTerms: [GlossaryTerm] {
        let q = searchText.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return store.allTerms
            .filter { $0.courseId == selectedCourseId }
            .filter { t in
                q.isEmpty
                    || t.englishTerm.lowercased().contains(q)
                    || t.chineseTranslation.lowercased().contains(q)
                    || t.notes.lowercased().contains(q)
            }
            .sorted { $0.englishTerm.localizedCaseInsensitiveCompare($1.englishTerm) == .orderedAscending }
    }

    public var body: some View {
        let p = store.palette
        let budget = store.keytermBudget(for: selectedCourseId)
        let ratio = min(1.0, Double(budget.estimatedTokens) / Double(max(1, budget.tokenLimit)))

        ZStack {
            p.bg.ignoresSafeArea()

            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    // Horizontal Course Tabs
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            ForEach(store.courses) { course in
                                let active = course.id == selectedCourseId
                                Button {
                                    ArcHaptics.light()
                                    store.glossaryCourseId = course.id
                                } label: {
                                    Text(course.name)
                                        .font(.system(size: 13.5, weight: active ? .semibold : .medium))
                                        .foregroundStyle(active ? p.ctaText : p.textSecondary)
                                        .padding(.horizontal, 14)
                                        .frame(height: 34)
                                        .background(active ? p.ctaBg : p.surfaceSubtle, in: Capsule())
                                        .overlay(Capsule().stroke(active ? Color.clear : p.border, lineWidth: 0.75))
                                }
                                .buttonStyle(.plain)
                            }
                        }
                        .padding(.horizontal, 14)
                    }

                    // Search + Budget + Actions
                    VStack(spacing: 10) {
                        HStack(spacing: 8) {
                            Image(systemName: "magnifyingglass")
                                .font(.system(size: 13.5))
                                .foregroundStyle(p.textMuted)
                            TextField(
                                "",
                                text: $searchText,
                                prompt: Text("搜索术语").foregroundStyle(p.textMuted)
                            )
                            .font(.system(size: 14.5))
                            .foregroundStyle(p.text)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                            if !searchText.isEmpty {
                                Button { searchText = "" } label: {
                                    Image(systemName: "xmark.circle.fill")
                                        .foregroundStyle(p.textMuted)
                                }
                                .buttonStyle(.plain)
                            }
                        }
                        .padding(.horizontal, 13)
                        .frame(height: 40)
                        .background(p.surfaceSubtle, in: Capsule())
                        .overlay(Capsule().stroke(p.border, lineWidth: 0.75))

                        // Budget & Action Pills
                        HStack(spacing: 8) {
                            VStack(alignment: .leading, spacing: 4) {
                                Text("ASR 热词 · \(budget.selectedCount) 词 · \(budget.estimatedTokens)/\(budget.tokenLimit)")
                                    .font(.system(size: 11.5, weight: .medium).monospacedDigit())
                                    .foregroundStyle(p.textMuted)
                                GeometryReader { barGeo in
                                    ZStack(alignment: .leading) {
                                        Capsule().fill(p.borderStrong)
                                        Capsule()
                                            .fill(ratio > 0.9 ? p.warn : p.text)
                                            .frame(width: barGeo.size.width * ratio)
                                    }
                                }
                                .frame(width: 118, height: 4)
                            }

                            Spacer()

                            GlassEffectContainer(spacing: 6) {
                                HStack(spacing: 6) {
                                    Button {
                                        isCsvImportPresented = true
                                    } label: {
                                        Text("导入")
                                            .font(.system(size: 12.5, weight: .medium))
                                            .foregroundStyle(p.text)
                                            .padding(.horizontal, 11)
                                            .frame(height: 32)
                                    }
                                    .glassEffect(.regular.interactive(), in: Capsule())

                                    Button {
                                        isAiExtractPresented = true
                                    } label: {
                                        Label("AI 提取", systemImage: "sparkles")
                                            .font(.system(size: 12.5, weight: .medium))
                                            .foregroundStyle(p.text)
                                            .padding(.horizontal, 11)
                                            .frame(height: 32)
                                    }
                                    .glassEffect(.regular.interactive(), in: Capsule())
                                }
                            }
                        }
                    }
                    .padding(.horizontal, 14)

                    // Term Rows
                    if filteredTerms.isEmpty {
                        Text("暂无匹配术语")
                            .font(.system(size: 14))
                            .foregroundStyle(p.textMuted)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 48)
                    } else {
                        LazyVStack(spacing: 0) {
                            ForEach(filteredTerms) { term in
                                termRow(term, p: p)
                            }
                        }
                        .padding(.horizontal, 10)
                    }
                }
                .padding(.top, 8)
                .padding(.bottom, 32)
            }
            .scrollEdgeEffectStyle(.soft, for: .all)
            .scrollDismissesKeyboard(.interactively)
        }
        .safeAreaBar(edge: .top, spacing: 0) {
            topGlossaryBar(p: p)
        }
        .sheet(isPresented: $isAddTermPresented) {
            TermEditSheet(courseId: selectedCourseId, existing: nil, palette: p) { term in
                Task { await store.saveTerm(term) }
            }
            .preferredColorScheme(store.settings.darkMode ? .dark : .light)
        }
        .sheet(item: $editingTerm) { term in
            TermEditSheet(courseId: term.courseId, existing: term, palette: p) { updated in
                Task { await store.saveTerm(updated) }
            }
            .preferredColorScheme(store.settings.darkMode ? .dark : .light)
        }
        .sheet(isPresented: $isNewCoursePresented) {
            NewCourseSheet(palette: p) { name, domain in
                Task { await store.addCourse(name: name, domain: domain) }
            }
            .preferredColorScheme(store.settings.darkMode ? .dark : .light)
        }
        .sheet(isPresented: $isCsvImportPresented) {
            CsvImportSheet(courseId: selectedCourseId, store: store)
                .preferredColorScheme(store.settings.darkMode ? .dark : .light)
        }
        .sheet(isPresented: $isAiExtractPresented) {
            AiTermExtractSheet(
                courseId: selectedCourseId,
                courseName: selectedCourse?.name ?? "EE & EV",
                store: store
            )
            .preferredColorScheme(store.settings.darkMode ? .dark : .light)
        }
        .confirmationDialog(
            "删除课程「\(selectedCourse?.name ?? "")」？",
            isPresented: $isDeleteCourseConfirm,
            titleVisibility: .visible
        ) {
            Button("删除课程及术语", role: .destructive) {
                if let c = selectedCourse {
                    Task { await store.deleteCourse(c) }
                }
            }
            Button("取消", role: .cancel) {}
        } message: {
            let count = store.allTerms.filter { $0.courseId == selectedCourseId }.count
            Text("将删除该课程及其 \(count) 条术语，历史课堂记录不受影响。")
        }
    }

    @ViewBuilder
    private func topGlossaryBar(p: ArcPalette) -> some View {
        GlassEffectContainer(spacing: 8) {
            HStack(spacing: 8) {
                Button(action: onOpenSidebar) {
                    Image(systemName: "line.3.horizontal")
                        .font(.system(size: 16, weight: .medium))
                        .foregroundStyle(p.text)
                        .frame(width: 40, height: 40)
                }
                .glassEffect(.regular.interactive(), in: Circle())
                .accessibilityLabel("展开侧边栏")

                Text("术语库")
                    .font(.system(size: 16, weight: .semibold))
                    .foregroundStyle(p.text)
                    .padding(.leading, 4)

                Spacer()

                Menu {
                    Button {
                        isNewCoursePresented = true
                    } label: {
                        Label("新建课程", systemImage: "folder.badge.plus")
                    }
                    Button(role: .destructive) {
                        isDeleteCourseConfirm = true
                    } label: {
                        Label("删除当前课程", systemImage: "trash")
                    }
                    .disabled(store.courses.count <= 1)
                } label: {
                    Image(systemName: "ellipsis")
                        .font(.system(size: 15.5, weight: .semibold))
                        .foregroundStyle(p.text)
                        .frame(width: 38, height: 38)
                }
                .glassEffect(.regular.interactive(), in: Circle())

                Button {
                    ArcHaptics.light()
                    isAddTermPresented = true
                } label: {
                    Label("添加", systemImage: "plus")
                        .font(.system(size: 13.5, weight: .semibold))
                        .foregroundStyle(p.ctaText)
                        .padding(.horizontal, 14)
                        .frame(height: 38)
                        .background(p.ctaBg, in: Capsule())
                }
                .buttonStyle(.plain)
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 8)
        }
    }

    @ViewBuilder
    private func termRow(_ term: GlossaryTerm, p: ArcPalette) -> some View {
        Button {
            editingTerm = term
        } label: {
            HStack(alignment: .center, spacing: 10) {
                VStack(alignment: .leading, spacing: 3) {
                    HStack(alignment: .firstTextBaseline, spacing: 8) {
                        Text(term.englishTerm)
                            .font(.system(size: 14.5, weight: .semibold))
                            .foregroundStyle(p.text)
                        Text(term.chineseTranslation)
                            .font(.system(size: 13.5))
                            .foregroundStyle(p.textSecondary)
                    }
                    if !term.notes.isEmpty {
                        Text(term.notes)
                            .font(.system(size: 12))
                            .foregroundStyle(p.textMuted)
                            .lineLimit(2)
                    }
                }
                Spacer(minLength: 6)

                HStack(spacing: 4) {
                    if term.boostInAsr {
                        Text("热词")
                            .font(.system(size: 10.5, weight: .medium))
                            .foregroundStyle(p.textMuted)
                            .padding(.horizontal, 6)
                            .padding(.vertical, 2)
                            .overlay(RoundedRectangle(cornerRadius: 5).stroke(p.border, lineWidth: 0.75))
                    }
                    if term.keepEnglish {
                        Text("保留英文")
                            .font(.system(size: 10.5, weight: .medium))
                            .foregroundStyle(p.textMuted)
                            .padding(.horizontal, 6)
                            .padding(.vertical, 2)
                            .overlay(RoundedRectangle(cornerRadius: 5).stroke(p.border, lineWidth: 0.75))
                    }
                }
            }
            .padding(.horizontal, 10)
            .padding(.vertical, 12)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .overlay(alignment: .bottom) {
            Rectangle().fill(p.border).frame(height: 0.6).padding(.horizontal, 8)
        }
        .contextMenu {
            Button {
                editingTerm = term
            } label: {
                Label("编辑术语", systemImage: "pencil")
            }
            Button(role: .destructive) {
                Task { await store.deleteTerm(term) }
            } label: {
                Label("删除术语", systemImage: "trash")
            }
        }
    }
}

// MARK: - Glossary Sheets

private struct TermEditSheet: View {
    let courseId: Int64
    let existing: GlossaryTerm?
    let palette: ArcPalette
    let onSave: (GlossaryTerm) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var en: String
    @State private var zh: String
    @State private var notes: String
    @State private var keepEnglish: Bool
    @State private var boostInAsr: Bool

    init(courseId: Int64, existing: GlossaryTerm?, palette: ArcPalette, onSave: @escaping (GlossaryTerm) -> Void) {
        self.courseId = courseId
        self.existing = existing
        self.palette = palette
        self.onSave = onSave
        _en = State(initialValue: existing?.englishTerm ?? "")
        _zh = State(initialValue: existing?.chineseTranslation ?? "")
        _notes = State(initialValue: existing?.notes ?? "")
        _keepEnglish = State(initialValue: existing?.keepEnglish ?? true)
        _boostInAsr = State(initialValue: existing?.boostInAsr ?? true)
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField("英文术语（如 SiC MOSFET）", text: $en)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                    TextField("中文译名（如 碳化硅场效应管）", text: $zh)
                    TextField("备注（可选）", text: $notes)
                }
                Section {
                    Toggle("译文保留英文", isOn: $keepEnglish)
                    Toggle("加入 ASR 热词", isOn: $boostInAsr)
                }
            }
            .navigationTitle(existing == nil ? "添加术语" : "编辑术语")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") {
                        let t = GlossaryTerm(
                            id: existing?.id ?? 0,
                            courseId: courseId,
                            englishTerm: en.trimmingCharacters(in: .whitespacesAndNewlines),
                            chineseTranslation: zh.trimmingCharacters(in: .whitespacesAndNewlines),
                            keepEnglish: keepEnglish,
                            boostInAsr: boostInAsr,
                            notes: notes.trimmingCharacters(in: .whitespacesAndNewlines)
                        )
                        onSave(t)
                        dismiss()
                    }
                    .disabled(en.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || zh.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }
            }
        }
        .presentationDetents([.medium])
        .presentationDragIndicator(.visible)
    }
}

private struct NewCourseSheet: View {
    let palette: ArcPalette
    let onCreate: (String, String) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var name: String = ""
    @State private var domain: String = "Electrical Engineering & EV"

    var body: some View {
        NavigationStack {
            Form {
                TextField("课程名称（如 电力系统分析）", text: $name)
                TextField("领域", text: $domain)
            }
            .navigationTitle("新建课程")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("创建") {
                        onCreate(name, domain)
                        dismiss()
                    }
                    .disabled(name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }
            }
        }
        .presentationDetents([.height(260)])
        .presentationDragIndicator(.visible)
    }
}

private struct CsvImportSheet: View {
    let courseId: Int64
    @Bindable var store: ArcFlowStore
    @Environment(\.dismiss) private var dismiss
    @State private var csvText: String = ""

    var body: some View {
        NavigationStack {
            VStack(alignment: .leading, spacing: 10) {
                Text("每行一条，支持逗号 / Tab / 等号分隔：英文,中文,备注")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                TextEditor(text: $csvText)
                    .font(.system(size: 14, design: .monospaced))
                    .overlay(RoundedRectangle(cornerRadius: 12).stroke(store.palette.borderStrong, lineWidth: 0.75))
            }
            .padding(16)
            .navigationTitle("批量导入术语")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("导入") {
                        let lines = csvText.components(separatedBy: .newlines)
                            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                            .filter { !$0.isEmpty }
                        let sep = CharacterSet(charactersIn: ",，\t=")
                        var batch: [GlossaryTerm] = []
                        for line in lines {
                            let parts = line.components(separatedBy: sep)
                                .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                                .filter { !$0.isEmpty }
                            if parts.count >= 2 {
                                batch.append(GlossaryTerm(
                                    courseId: courseId,
                                    englishTerm: parts[0],
                                    chineseTranslation: parts[1],
                                    keepEnglish: true,
                                    boostInAsr: true,
                                    notes: parts.count >= 3 ? parts[2] : ""
                                ))
                            }
                        }
                        Task {
                            let added = await store.bulkInsertTerms(courseId: courseId, terms: batch)
                            store.showToast(added > 0 ? "已导入 \(added) 条" : "未识别到新术语")
                            dismiss()
                        }
                    }
                    .disabled(csvText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }
            }
        }
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
    }
}

private struct AiTermExtractSheet: View {
    let courseId: Int64
    let courseName: String
    @Bindable var store: ArcFlowStore
    @Environment(\.dismiss) private var dismiss

    @State private var slideText: String = ""
    @State private var isExtracting: Bool = false
    @State private var isParsingFile: Bool = false
    @State private var isFileImporterPresented: Bool = false
    @State private var importedFileSummary: String = ""
    @State private var statusText: String = ""
    @State private var extracted: [GlossaryTerm] = []
    @State private var selectedIds: Set<Int> = []

    private var allowedTypes: [UTType] {
        var types: [UTType] = [.pdf, .text, .plainText, .commaSeparatedText]
        let identifiers = [
            "org.openxmlformats.presentationml.presentation",
            "org.openxmlformats.wordprocessingml.document",
            "net.daringfireball.markdown",
        ]
        for id in identifiers {
            if let t = UTType(id), !types.contains(t) { types.append(t) }
        }
        for ext in ["pptx", "docx", "md", "markdown", "srt"] {
            if let t = UTType(filenameExtension: ext), !types.contains(t) { types.append(t) }
        }
        return types
    }

    var body: some View {
        NavigationStack {
            VStack(spacing: 12) {
                HStack(spacing: 8) {
                    Button {
                        isFileImporterPresented = true
                    } label: {
                        HStack(spacing: 6) {
                            if isParsingFile {
                                ProgressView().scaleEffect(0.75)
                            } else {
                                Image(systemName: "doc.badge.plus")
                            }
                            Text(isParsingFile ? "解析中…" : "导入课件文件")
                        }
                    }
                    .buttonStyle(.glass)
                    .disabled(isParsingFile || isExtracting)

                    Text("PDF / PPTX / DOCX / TXT / MD")
                        .font(.caption)
                        .foregroundStyle(store.palette.textMuted)
                    Spacer()
                }

                if !importedFileSummary.isEmpty {
                    Text(importedFileSummary)
                        .font(.caption)
                        .foregroundStyle(store.palette.accent)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }

                TextEditor(text: $slideText)
                    .frame(height: 130)
                    .padding(8)
                    .background(store.palette.surfaceSubtle, in: RoundedRectangle(cornerRadius: 12))
                    .overlay(RoundedRectangle(cornerRadius: 12).stroke(store.palette.borderStrong, lineWidth: 0.75))
                    .overlay(alignment: .topLeading) {
                        if slideText.isEmpty {
                            Text("粘贴英文课件文本，或点击上方导入课件文件…")
                                .font(.system(size: 14))
                                .foregroundStyle(store.palette.textMuted)
                                .padding(.horizontal, 13)
                                .padding(.vertical, 16)
                                .allowsHitTesting(false)
                        }
                    }

                HStack {
                    if !statusText.isEmpty {
                        Text(statusText)
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                    Spacer()
                    Button {
                        Task { await runExtract() }
                    } label: {
                        HStack(spacing: 6) {
                            if isExtracting { ProgressView().scaleEffect(0.75) }
                            Text(isExtracting ? "提取中…" : "AI 提取")
                        }
                    }
                    .buttonStyle(.glass)
                    .disabled(isExtracting || isParsingFile || slideText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }

                if !extracted.isEmpty {
                    List {
                        ForEach(Array(extracted.enumerated()), id: \.offset) { idx, term in
                            Button {
                                if selectedIds.contains(idx) { selectedIds.remove(idx) }
                                else { selectedIds.insert(idx) }
                            } label: {
                                HStack(alignment: .top, spacing: 10) {
                                    Image(systemName: selectedIds.contains(idx) ? "checkmark.circle.fill" : "circle")
                                        .foregroundStyle(selectedIds.contains(idx) ? store.palette.accent : store.palette.textMuted)
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text("\(term.englishTerm) · \(term.chineseTranslation)")
                                            .font(.system(size: 14, weight: .medium))
                                            .foregroundStyle(store.palette.text)
                                        if !term.notes.isEmpty {
                                            Text(term.notes)
                                                .font(.caption)
                                                .foregroundStyle(store.palette.textMuted)
                                        }
                                    }
                                }
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .listStyle(.plain)
                } else {
                    Spacer()
                }
            }
            .padding(16)
            .navigationTitle("AI 课件提取")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("关闭") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("添加选中") {
                        let chosen = extracted.enumerated().compactMap { selectedIds.contains($0.offset) ? $0.element : nil }
                        Task {
                            let added = await store.bulkInsertTerms(courseId: courseId, terms: chosen)
                            store.showToast("已添加 \(added) 条")
                            dismiss()
                        }
                    }
                    .disabled(selectedIds.isEmpty || isExtracting || isParsingFile)
                }
            }
        }
        .presentationDetents([.large])
        .presentationDragIndicator(.visible)
        .fileImporter(
            isPresented: $isFileImporterPresented,
            allowedContentTypes: allowedTypes,
            allowsMultipleSelection: false
        ) { result in
            switch result {
            case .success(let urls):
                guard let url = urls.first else { return }
                Task { await handleImportedFile(url) }
            case .failure(let err):
                statusText = "选择文件失败：\(err.localizedDescription)"
            }
        }
    }

    private func handleImportedFile(_ url: URL) async {
        isParsingFile = true
        importedFileSummary = ""
        extracted = []
        selectedIds = []
        statusText = "正在本地解析课件…"
        defer { isParsingFile = false }

        do {
            let doc = try await Task.detached(priority: .userInitiated) {
                let scoped = url.startAccessingSecurityScopedResource()
                defer { if scoped { url.stopAccessingSecurityScopedResource() } }
                return try SlideDocumentExtractor.extract(from: url)
            }.value
            slideText = doc.text
            let suffix = doc.truncated ? "（已截取前部分）" : ""
            importedFileSummary = "已导入：\(doc.fileName) · \(doc.unitCount) \(doc.unitLabel) · \(doc.text.count) 字\(suffix)"
            statusText = "解析完成，点击「AI 提取」识别专业术语"
        } catch {
            statusText = "解析失败：\(error.localizedDescription)"
        }
    }

    private func runExtract() async {
        isExtracting = true
        statusText = "正在分析课件术语…"
        defer { isExtracting = false }
        do {
            let terms = try await TranslatorService.extractTermsFromSlideText(
                slideText: slideText,
                courseName: courseName,
                courseId: courseId,
                settings: store.settings
            )
            extracted = terms
            selectedIds = Set(0..<terms.count)
            statusText = "已提取 \(terms.count) 条术语"
        } catch {
            statusText = "失败：\(error.localizedDescription)"
        }
    }
}
