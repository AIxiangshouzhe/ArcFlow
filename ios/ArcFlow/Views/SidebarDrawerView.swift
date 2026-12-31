import SwiftUI

/// Mobile ChatGPT / Gemini style slide-over sidebar drawer matching WebUI IA:
/// Brand header, Search, 新课堂/正在同传, 术语库, Collapsible Folders, Date-grouped History, Pinned Settings.
public struct SidebarDrawerView: View {
    @Bindable var store: ArcFlowStore
    let onClose: () -> Void

    @State private var folderPendingDelete: LectureFolder? = nil
    @State private var sessionPendingDelete: LectureSession? = nil

    public var body: some View {
        let p = store.palette

        VStack(spacing: 0) {
            // Top Brand Row
            HStack(spacing: 10) {
                Button {
                    store.goToLive(clearFolder: true)
                } label: {
                    HStack(spacing: 9) {
                        ArcBrandMark(size: 22, color: p.text)
                        Text("声弧")
                            .font(.system(size: 17, weight: .semibold))
                            .tracking(-0.3)
                            .foregroundStyle(p.text)
                    }
                    .padding(.vertical, 6)
                    .padding(.horizontal, 6)
                }
                .buttonStyle(.plain)

                Spacer()

                Button {
                    onClose()
                } label: {
                    Image(systemName: "sidebar.left")
                        .font(.system(size: 15, weight: .medium))
                        .foregroundStyle(p.textSecondary)
                        .frame(width: 34, height: 34)
                }
                .glassEffect(.regular.interactive(), in: Circle())
                .accessibilityLabel("收起侧边栏")
            }
            .padding(.horizontal, 14)
            .padding(.top, 10)
            .padding(.bottom, 10)

            // Search Input (ChatGPT mobile style pill)
            HStack(spacing: 8) {
                Image(systemName: "magnifyingglass")
                    .font(.system(size: 13.5, weight: .medium))
                    .foregroundStyle(p.textMuted)
                TextField(
                    "",
                    text: Binding(
                        get: { store.sidebarSearchQuery },
                        set: { store.updateSidebarSearch($0) }
                    ),
                    prompt: Text("搜索课堂记录").foregroundStyle(p.textMuted)
                )
                .font(.system(size: 14))
                .foregroundStyle(p.text)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()

                if !store.sidebarSearchQuery.isEmpty {
                    Button {
                        store.updateSidebarSearch("")
                    } label: {
                        Image(systemName: "xmark.circle.fill")
                            .font(.system(size: 14))
                            .foregroundStyle(p.textMuted)
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.horizontal, 12)
            .frame(height: 38)
            .background(p.surfaceSubtle, in: Capsule())
            .overlay(Capsule().stroke(p.border, lineWidth: 0.75))
            .padding(.horizontal, 14)
            .padding(.bottom, 10)

            // Quick Actions
            VStack(spacing: 3) {
                newOrLiveActionRow(p: p)
                glossaryActionRow(p: p)
            }
            .padding(.horizontal, 10)
            .padding(.bottom, 8)

            Divider().overlay(p.border).padding(.horizontal, 14)

            // Scrollable Folders + History
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 14) {
                    if store.sidebarSearchQuery.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                        foldersSection(p: p)
                    }

                    if store.rootDateGroups.isEmpty && (!store.sidebarSearchQuery.isEmpty || store.folders.isEmpty) {
                        Text(store.sidebarSearchQuery.isEmpty ? "暂无记录" : "无匹配记录")
                            .font(.system(size: 13))
                            .foregroundStyle(p.textMuted)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 32)
                    } else {
                        ForEach(store.rootDateGroups) { group in
                            VStack(alignment: .leading, spacing: 2) {
                                Text(group.title)
                                    .font(.system(size: 11.5, weight: .medium))
                                    .foregroundStyle(p.textMuted)
                                    .padding(.horizontal, 12)
                                    .padding(.bottom, 3)

                                ForEach(group.sessions) { session in
                                    sessionRow(session, p: p)
                                }
                            }
                        }
                    }
                }
                .padding(.horizontal, 10)
                .padding(.vertical, 12)
            }
            .scrollDismissesKeyboard(.interactively)

            Divider().overlay(p.border)

            // Pinned Settings Footer
            Button {
                ArcHaptics.light()
                store.openSettings()
            } label: {
                HStack(spacing: 11) {
                    Image(systemName: "gearshape")
                        .font(.system(size: 16, weight: .medium))
                        .foregroundStyle(p.textSecondary)
                        .frame(width: 22)
                    Text("设置")
                        .font(.system(size: 14.5, weight: .medium))
                        .foregroundStyle(p.text)
                    Spacer()
                    if !store.settings.hasDeepgramKey {
                        Circle()
                            .fill(p.warn)
                            .frame(width: 7.5, height: 7.5)
                    }
                    Image(systemName: "chevron.right")
                        .font(.system(size: 11.5, weight: .semibold))
                        .foregroundStyle(p.textMuted)
                }
                .padding(.horizontal, 12)
                .frame(height: 44)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .padding(.horizontal, 8)
            .padding(.vertical, 6)
        }
        .background(p.sidebarBg.ignoresSafeArea())
        .overlay(alignment: .trailing) {
            Rectangle()
                .fill(p.border)
                .frame(width: 0.75)
                .ignoresSafeArea()
        }
        .confirmationDialog(
            "删除文件夹「\(folderPendingDelete?.name ?? "")」？",
            isPresented: Binding(
                get: { folderPendingDelete != nil },
                set: { if !$0 { folderPendingDelete = nil } }
            ),
            titleVisibility: .visible
        ) {
            Button("删除文件夹", role: .destructive) {
                if let f = folderPendingDelete {
                    Task { await store.deleteFolder(f) }
                }
                folderPendingDelete = nil
            }
            Button("取消", role: .cancel) { folderPendingDelete = nil }
        } message: {
            Text("里面的课堂记录会保留并移回列表。")
        }
        .confirmationDialog(
            "删除「\(sessionPendingDelete?.title ?? "")」？",
            isPresented: Binding(
                get: { sessionPendingDelete != nil },
                set: { if !$0 { sessionPendingDelete = nil } }
            ),
            titleVisibility: .visible
        ) {
            Button("删除", role: .destructive) {
                if let s = sessionPendingDelete {
                    Task { await store.deleteSession(s) }
                }
                sessionPendingDelete = nil
            }
            Button("取消", role: .cancel) { sessionPendingDelete = nil }
        } message: {
            Text("此操作不可撤销，该课堂的双语记录将被永久删除。")
        }
    }

    @ViewBuilder
    private func newOrLiveActionRow(p: ArcPalette) -> some View {
        let isActive = store.activeView == .live && (store.isRunning || store.activeFolderId == nil)
        let bgColor: Color = {
            if store.isRunning {
                return store.isPaused ? p.warnSoft : p.liveSoft
            }
            return isActive ? p.surfaceHover : .clear
        }()
        let fgColor: Color = {
            if store.isRunning {
                return store.isPaused ? p.warn : p.live
            }
            return isActive ? p.text : p.textSecondary
        }()

        Button {
            ArcHaptics.light()
            store.goToLive(resetIfIdle: true, clearFolder: true)
        } label: {
            HStack(spacing: 11) {
                if store.isRunning {
                    StatusDotView(state: store.asrState, isPaused: store.isPaused, palette: p, pulsing: !store.isPaused)
                        .frame(width: 20)
                } else {
                    Image(systemName: "square.and.pencil")
                        .font(.system(size: 15, weight: .medium))
                        .frame(width: 20)
                }

                Text(store.isRunning ? (store.isPaused ? "已暂停" : "正在同传") : "新课堂")
                    .font(.system(size: 14.5, weight: .medium))
                Spacer()
                if store.isRunning {
                    Text(LectureExporter.formatDuration(seconds: store.elapsedSeconds))
                        .font(.system(size: 12, weight: .semibold).monospacedDigit())
                        .foregroundStyle(fgColor)
                }
            }
            .foregroundStyle(fgColor)
            .padding(.horizontal, 12)
            .frame(height: 40)
            .background(bgColor, in: RoundedRectangle(cornerRadius: 11, style: .continuous))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    @ViewBuilder
    private func glossaryActionRow(p: ArcPalette) -> some View {
        let isActive = store.activeView == .glossary
        Button {
            ArcHaptics.light()
            store.goToGlossary()
        } label: {
            HStack(spacing: 11) {
                Image(systemName: "book.closed")
                    .font(.system(size: 15, weight: .medium))
                    .frame(width: 20)
                Text("术语库")
                    .font(.system(size: 14.5, weight: .medium))
                Spacer()
                if !store.allTerms.isEmpty {
                    Text("\(store.allTerms.count)")
                        .font(.system(size: 12).monospacedDigit())
                        .foregroundStyle(p.textMuted)
                }
            }
            .foregroundStyle(isActive ? p.text : p.textSecondary)
            .padding(.horizontal, 12)
            .frame(height: 40)
            .background(isActive ? p.surfaceHover : .clear, in: RoundedRectangle(cornerRadius: 11, style: .continuous))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    @ViewBuilder
    private func foldersSection(p: ArcPalette) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            HStack {
                Text("文件夹")
                    .font(.system(size: 11.5, weight: .medium))
                    .foregroundStyle(p.textMuted)
                Spacer()
                Button {
                    ArcHaptics.light()
                    store.isNewFolderPresented = true
                } label: {
                    Image(systemName: "plus")
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundStyle(p.textMuted)
                        .frame(width: 26, height: 26)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("新建文件夹")
            }
            .padding(.horizontal, 10)

            ForEach(store.folders) { folder in
                let children = store.sessions(in: folder.id)
                let isSelectedFolder = store.activeView == .live && store.activeFolderId == folder.id

                VStack(alignment: .leading, spacing: 2) {
                    HStack(spacing: 6) {
                        Button {
                            Task { await store.toggleFolderCollapsed(folder) }
                        } label: {
                            Image(systemName: "chevron.right")
                                .font(.system(size: 10.5, weight: .semibold))
                                .foregroundStyle(p.textMuted)
                                .rotationEffect(.degrees(folder.collapsed ? 0 : 90))
                                .frame(width: 22, height: 28)
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)

                        Button {
                            ArcHaptics.light()
                            if store.isRunning {
                                Task { await store.toggleFolderCollapsed(folder) }
                            } else {
                                if folder.collapsed {
                                    Task { await store.toggleFolderCollapsed(folder) }
                                }
                                store.selectActiveFolder(folder.id)
                            }
                        } label: {
                            HStack(spacing: 7) {
                                Image(systemName: "folder")
                                    .font(.system(size: 13.5, weight: .medium))
                                    .foregroundStyle(isSelectedFolder ? p.text : p.textMuted)
                                Text(folder.name)
                                    .font(.system(size: 13.5, weight: isSelectedFolder ? .semibold : .medium))
                                    .foregroundStyle(isSelectedFolder ? p.text : p.textSecondary)
                                    .lineLimit(1)
                                Spacer(minLength: 4)
                                if !children.isEmpty {
                                    Text("\(children.count)")
                                        .font(.system(size: 11.5).monospacedDigit())
                                        .foregroundStyle(p.textMuted)
                                }
                            }
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)

                        Menu {
                            Button {
                                store.renamingFolder = folder
                            } label: {
                                Label("重命名", systemImage: "pencil")
                            }
                            Divider()
                            Button(role: .destructive) {
                                folderPendingDelete = folder
                            } label: {
                                Label("删除文件夹", systemImage: "trash")
                            }
                        } label: {
                            Image(systemName: "ellipsis")
                                .font(.system(size: 13))
                                .foregroundStyle(p.textMuted)
                                .frame(width: 28, height: 28)
                                .contentShape(Rectangle())
                        }
                    }
                    .padding(.horizontal, 6)
                    .frame(height: 36)
                    .background(isSelectedFolder ? p.surfaceHover : .clear, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                    .contextMenu {
                        Button {
                            store.renamingFolder = folder
                        } label: {
                            Label("重命名", systemImage: "pencil")
                        }
                        Button(role: .destructive) {
                            folderPendingDelete = folder
                        } label: {
                            Label("删除文件夹", systemImage: "trash")
                        }
                    }

                    if !folder.collapsed && !children.isEmpty {
                        VStack(spacing: 1) {
                            ForEach(children) { session in
                                sessionRow(session, p: p)
                            }
                        }
                        .padding(.leading, 18)
                        .overlay(alignment: .leading) {
                            Rectangle()
                                .fill(p.border)
                                .frame(width: 1)
                                .padding(.leading, 12)
                                .padding(.vertical, 4)
                        }
                    }
                }
            }
        }
    }

    @ViewBuilder
    private func sessionRow(_ session: LectureSession, p: ArcPalette) -> some View {
        let isActive: Bool = {
            if case .detail(let sid) = store.activeView { return sid == session.id }
            return false
        }()

        HStack(spacing: 4) {
            Button {
                ArcHaptics.light()
                store.openSessionDetail(session.id)
            } label: {
                Text(session.title)
                    .font(.system(size: 13.5, weight: isActive ? .semibold : .regular))
                    .foregroundStyle(isActive ? p.text : p.textSecondary)
                    .lineLimit(1)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.vertical, 9)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)

            Menu {
                sessionMenuItems(session)
            } label: {
                Image(systemName: "ellipsis")
                    .font(.system(size: 13))
                    .foregroundStyle(p.textMuted)
                    .frame(width: 28, height: 28)
                    .contentShape(Rectangle())
            }
        }
        .padding(.leading, 11)
        .padding(.trailing, 4)
        .background(isActive ? p.surfaceHover : .clear, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
        .contextMenu {
            sessionMenuItems(session)
        }
    }

    @ViewBuilder
    private func sessionMenuItems(_ session: LectureSession) -> some View {
        Button {
            store.renamingSession = session
        } label: {
            Label("重命名", systemImage: "pencil")
        }
        Button {
            Task { await store.aiTitleSession(session) }
        } label: {
            Label("AI 命名", systemImage: "sparkles")
        }
        Button {
            store.movingSession = session
        } label: {
            Label("移至文件夹", systemImage: "folder")
        }
        Button {
            store.changingCourseSession = session
        } label: {
            Label("所属课程", systemImage: "book.closed")
        }
        Button {
            store.exportingSession = session
        } label: {
            Label("导出记录", systemImage: "square.and.arrow.up")
        }
        Divider()
        Button(role: .destructive) {
            sessionPendingDelete = session
        } label: {
            Label("删除", systemImage: "trash")
        }
    }
}
