import SwiftUI
import UIKit
import UniformTypeIdentifiers

// MARK: - Term Definition Sheet

public struct TermInfoSheet: View {
    public let term: MatchedTermRef
    public let palette: ArcPalette
    @Environment(\.dismiss) private var dismiss

    public var body: some View {
        NavigationStack {
            VStack(alignment: .leading, spacing: 10) {
                Text(term.chineseTranslation)
                    .font(.system(size: 18, weight: .semibold))
                    .foregroundStyle(palette.text)

                if !term.notes.isEmpty {
                    Text(term.notes)
                        .font(.system(size: 14))
                        .foregroundStyle(palette.textSecondary)
                        .lineSpacing(4)
                }

                Spacer()
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(20)
            .navigationTitle(term.englishTerm)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("关闭") { dismiss() }
                }
            }
        }
    }
}

// MARK: - Segment Note Editor Sheet

public struct NoteEditorSheet: View {
    public let segment: TranscriptSegment
    public let palette: ArcPalette
    public let onSave: (String) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var text: String

    public init(segment: TranscriptSegment, palette: ArcPalette, onSave: @escaping (String) -> Void) {
        self.segment = segment
        self.palette = palette
        self.onSave = onSave
        _text = State(initialValue: segment.userNote)
    }

    public var body: some View {
        NavigationStack {
            VStack(spacing: 12) {
                TextEditor(text: $text)
                    .font(.system(size: 15))
                    .padding(10)
                    .background(palette.surfaceSubtle, in: RoundedRectangle(cornerRadius: 12))
                    .overlay(RoundedRectangle(cornerRadius: 12).stroke(palette.borderStrong, lineWidth: 0.75))
            }
            .padding(16)
            .navigationTitle("课堂笔记")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") {
                        onSave(text)
                        dismiss()
                    }
                }
            }
        }
    }
}

// MARK: - Reusable Single-Line Text Prompt Sheet (New Folder / Rename)

public struct TextPromptSheet: View {
    let title: String
    let placeholder: String
    let confirmTitle: String
    let palette: ArcPalette
    let onSubmit: (String) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var value: String
    @FocusState private var focused: Bool

    public init(title: String, placeholder: String, initialText: String, confirmTitle: String, palette: ArcPalette, onSubmit: @escaping (String) -> Void) {
        self.title = title
        self.placeholder = placeholder
        self.confirmTitle = confirmTitle
        self.palette = palette
        self.onSubmit = onSubmit
        _value = State(initialValue: initialText)
    }

    public var body: some View {
        NavigationStack {
            VStack(spacing: 14) {
                TextField(placeholder, text: $value)
                    .font(.system(size: 16))
                    .padding(.horizontal, 14)
                    .frame(height: 44)
                    .background(palette.surfaceSubtle, in: RoundedRectangle(cornerRadius: 12))
                    .overlay(RoundedRectangle(cornerRadius: 12).stroke(palette.borderStrong, lineWidth: 0.75))
                    .focused($focused)
                    .submitLabel(.done)
                    .onSubmit(commit)
                Spacer()
            }
            .padding(20)
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(confirmTitle, action: commit)
                        .disabled(value.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }
            }
            .onAppear {
                focused = true
            }
        }
    }

    private func commit() {
        let trimmed = value.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        onSubmit(trimmed)
        dismiss()
    }
}

// MARK: - Move Session to Folder Sheet

public struct MoveSessionFolderSheet: View {
    @Bindable var store: ArcFlowStore
    let session: LectureSession
    @Environment(\.dismiss) private var dismiss
    @State private var showQuickNewFolder = false
    @State private var newFolderName = ""

    public var body: some View {
        NavigationStack {
            List {
                if session.folderId != nil {
                    Button {
                        Task {
                            await store.moveSession(session, toFolderId: nil)
                            dismiss()
                        }
                    } label: {
                        Label("移出文件夹", systemImage: "folder.badge.minus")
                    }
                }

                if store.folders.isEmpty {
                    Text("暂无文件夹")
                        .foregroundStyle(.secondary)
                } else {
                    ForEach(store.folders) { folder in
                        Button {
                            Task {
                                await store.moveSession(session, toFolderId: folder.id)
                                dismiss()
                            }
                        } label: {
                            HStack {
                                Label(folder.name, systemImage: "folder")
                                Spacer()
                                if session.folderId == folder.id {
                                    Image(systemName: "checkmark")
                                        .fontWeight(.semibold)
                                }
                            }
                        }
                    }
                }
            }
            .navigationTitle("移至文件夹")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("新建文件夹") {
                        newFolderName = ""
                        showQuickNewFolder = true
                    }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("关闭") { dismiss() }
                }
            }
            .alert("新建文件夹", isPresented: $showQuickNewFolder) {
                TextField("文件夹名称", text: $newFolderName)
                Button("取消", role: .cancel) {}
                Button("创建并移入") {
                    let name = newFolderName.trimmingCharacters(in: .whitespacesAndNewlines)
                    guard !name.isEmpty else { return }
                    Task {
                        if let fid = await store.createFolder(name: name, selectAfter: false) {
                            await store.moveSession(session, toFolderId: fid)
                            dismiss()
                        }
                    }
                }
            }
        }
    }
}

// MARK: - Change Session Course Sheet

public struct ChangeSessionCourseSheet: View {
    @Bindable var store: ArcFlowStore
    let session: LectureSession
    @Environment(\.dismiss) private var dismiss

    public var body: some View {
        NavigationStack {
            List(store.courses) { course in
                Button {
                    Task {
                        await store.changeSessionCourse(session, to: course)
                        dismiss()
                    }
                } label: {
                    HStack {
                        Label(course.name, systemImage: "book.closed")
                        Spacer()
                        if session.courseId == course.id {
                            Image(systemName: "checkmark")
                                .fontWeight(.semibold)
                        }
                    }
                }
            }
            .navigationTitle("所属课程")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("关闭") { dismiss() }
                }
            }
        }
    }
}

// MARK: - Export Session Format Sheet

public struct ExportSessionSheet: View {
    @Bindable var store: ArcFlowStore
    let session: LectureSession
    @Environment(\.dismiss) private var dismiss

    public var body: some View {
        NavigationStack {
            List(ExportFormat.allCases) { fmt in
                Button {
                    dismiss()
                    Task {
                        try? await Task.sleep(nanoseconds: 200_000_000)
                        await store.exportSession(session, format: fmt)
                    }
                } label: {
                    Label(fmt.title, systemImage: "square.and.arrow.up")
                }
            }
            .navigationTitle("导出记录")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
            }
        }
    }
}

// MARK: - Native UIActivityViewController Wrapper

public struct ShareActivityView: UIViewControllerRepresentable {
    public let items: [Any]

    public func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: items, applicationActivities: nil)
    }

    public func updateUIViewController(_ uiViewController: UIActivityViewController, context: Context) {}
}

// MARK: - Native UIDocumentPickerViewController Wrapper (asCopy: true)

public struct DocumentCopyPicker: UIViewControllerRepresentable {
    public let contentTypes: [UTType]
    public let onCompletion: (URL?) -> Void

    public init(
        contentTypes: [UTType] = [.data],
        onCompletion: @escaping (URL?) -> Void
    ) {
        self.contentTypes = contentTypes
        self.onCompletion = onCompletion
    }

    public func makeUIViewController(context: Context) -> UIDocumentPickerViewController {
        // Using `asCopy: true` copies the selected file into this app's sandbox temporary inbox
        // before returning, avoiding security-scoped bookmark & FileProvider failures under
        // sideloaded / personal certificate signing. Using `[.data]` also ensures files from
        // third-party providers reported as generic data remain selectable.
        let picker = UIDocumentPickerViewController(forOpeningContentTypes: contentTypes, asCopy: true)
        picker.allowsMultipleSelection = false
        picker.delegate = context.coordinator
        return picker
    }

    public func updateUIViewController(_ uiViewController: UIDocumentPickerViewController, context: Context) {}

    public func makeCoordinator() -> Coordinator {
        Coordinator(onCompletion: onCompletion)
    }

    public final class Coordinator: NSObject, UIDocumentPickerDelegate {
        private let onCompletion: (URL?) -> Void

        init(onCompletion: @escaping (URL?) -> Void) {
            self.onCompletion = onCompletion
        }

        public func documentPicker(_ controller: UIDocumentPickerViewController, didPickDocumentsAt urls: [URL]) {
            onCompletion(urls.first)
        }

        public func documentPickerWasCancelled(_ controller: UIDocumentPickerViewController) {
            onCompletion(nil)
        }
    }
}
