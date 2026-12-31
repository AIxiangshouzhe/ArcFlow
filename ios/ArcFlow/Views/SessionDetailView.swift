import SwiftUI

/// Session Detail View (Past Lecture Review):
/// - Floating Liquid Glass top bar (Sidebar, Title + Rename, Find, AI Summary, Overflow menu)
/// - Floating Liquid Glass In-Session Find Bar with prev/next match stepping
/// - Floating Liquid Glass bottom review dock (全部 / 重点 filter + 精译 + 总结)
public struct SessionDetailView: View {
    @Bindable var store: ArcFlowStore
    let onOpenSidebar: () -> Void

    @State private var confirmDeleteSession = false
    @FocusState private var findFieldFocused: Bool

    public var body: some View {
        let p = store.palette
        let session = store.detailSession
        let displayed = store.detailStarredOnly ? store.detailSegments.filter(\.isStarred) : store.detailSegments
        let degradedCount = store.detailSegments.filter(\.isDegraded).count
        let starredCount = store.detailSegments.filter(\.isStarred).count

        ZStack(alignment: .top) {
            p.bg.ignoresSafeArea()

            ScrollViewReader { proxy in
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: 0) {
                        if let session {
                            Text(metaLine(for: session, count: store.detailSegments.count))
                                .font(.system(size: 12.5).monospacedDigit())
                                .foregroundStyle(p.textMuted)
                                .padding(.horizontal, 18)
                                .padding(.top, store.isDetailFindOpen ? 60 : 8)
                                .padding(.bottom, 10)
                        }

                        if displayed.isEmpty {
                            Text(store.detailStarredOnly ? "暂无重点标记" : "暂无转写内容")
                                .font(.system(size: 14))
                                .foregroundStyle(p.textMuted)
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 60)
                        } else {
                            ForEach(displayed) { seg in
                                UtteranceRowView(
                                    segment: seg,
                                    allTerms: store.allTerms,
                                    fontSize: CGFloat(store.settings.fontSizePx),
                                    palette: p,
                                    searchQuery: store.isDetailFindOpen ? store.detailSearchQuery : "",
                                    isCurrentSearchMatch: store.isDetailFindOpen && store.currentDetailFindSegmentId == seg.id,
                                    onTapTerm: { store.inspectedTerm = $0 },
                                    onToggleStar: { Task { await store.toggleSegmentStar(seg) } },
                                    onEditNote: { store.editingNoteSegment = seg },
                                    onRetranslate: {
                                        if let session {
                                            Task { await store.retranslateSegment(seg, courseId: session.courseId, courseName: session.courseName) }
                                        }
                                    }
                                )
                                .id(seg.id)
                            }
                        }

                        Color.clear.frame(height: 24)
                    }
                    .padding(.horizontal, 6)
                }
                .scrollEdgeEffectStyle(.soft, for: .all)
                .onChange(of: store.detailFindIndex) { _, _ in
                    if let targetId = store.currentDetailFindSegmentId {
                        withAnimation(.easeInOut(duration: 0.25)) {
                            proxy.scrollTo(targetId, anchor: .center)
                        }
                    }
                }
                .onChange(of: store.detailFindMatchIds) { _, _ in
                    if let targetId = store.currentDetailFindSegmentId {
                        withAnimation(.easeInOut(duration: 0.25)) {
                            proxy.scrollTo(targetId, anchor: .center)
                        }
                    }
                }
            }

            // Floating Liquid Glass In-Session Find Bar
            if store.isDetailFindOpen {
                findBar(p: p)
                    .padding(.horizontal, 14)
                    .padding(.top, 8)
                    .transition(.move(edge: .top).combined(with: .opacity))
            }
        }
        .safeAreaBar(edge: .top, spacing: 0) {
            topDetailBar(session: session, degradedCount: degradedCount, p: p)
        }
        .safeAreaBar(edge: .bottom, spacing: 0) {
            bottomReviewBar(starredCount: starredCount, degradedCount: degradedCount, p: p)
        }
        .confirmationDialog(
            "删除「\(session?.title ?? "")」？",
            isPresented: $confirmDeleteSession,
            titleVisibility: .visible
        ) {
            Button("删除", role: .destructive) {
                if let session {
                    Task { await store.deleteSession(session) }
                }
            }
            Button("取消", role: .cancel) {}
        } message: {
            Text("此操作不可撤销。")
        }
    }

    @ViewBuilder
    private func topDetailBar(session: LectureSession?, degradedCount: Int, p: ArcPalette) -> some View {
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

                // Tappable Title Capsule (tap to rename)
                Button {
                    if let session {
                        ArcHaptics.light()
                        store.renamingSession = session
                    }
                } label: {
                    HStack(spacing: 5) {
                        Text(session?.title ?? "课堂记录")
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(p.text)
                            .lineLimit(1)
                        Image(systemName: "pencil")
                            .font(.system(size: 11, weight: .medium))
                            .foregroundStyle(p.textMuted)
                    }
                    .padding(.horizontal, 12)
                    .frame(height: 36)
                }
                .buttonStyle(.plain)
                .glassEffect(.regular.interactive(), in: Capsule())

                Spacer(minLength: 4)

                // Find Button
                Button {
                    ArcHaptics.light()
                    withAnimation(.spring(response: 0.28, dampingFraction: 0.85)) {
                        if store.isDetailFindOpen {
                            store.closeDetailFindBar()
                        } else {
                            store.openDetailFindBar()
                            findFieldFocused = true
                        }
                    }
                } label: {
                    Image(systemName: "magnifyingglass")
                        .font(.system(size: 15, weight: .medium))
                        .foregroundStyle(store.isDetailFindOpen ? p.accent : p.text)
                        .frame(width: 38, height: 38)
                }
                .glassEffect(.regular.interactive(), in: Circle())
                .accessibilityLabel("课内搜索")

                // Overflow Menu (Export, Font, AI Rename, Folder, Course, Delete)
                Menu {
                    if let session {
                        Menu {
                            ForEach(ExportFormat.allCases) { fmt in
                                Button {
                                    Task { await store.exportSession(session, format: fmt) }
                                } label: {
                                    Label(fmt.title, systemImage: "doc.text")
                                }
                            }
                        } label: {
                            Label("导出记录", systemImage: "square.and.arrow.up")
                        }

                        Button {
                            Task { await store.aiTitleSession(session) }
                        } label: {
                            Label("AI 自动命名", systemImage: "sparkles")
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

                        Divider()

                        Button {
                            store.adjustFontSize(delta: -1)
                        } label: {
                            Label("缩小字号 (A−)", systemImage: "textformat.size.smaller")
                        }
                        Button {
                            store.adjustFontSize(delta: 1)
                        } label: {
                            Label("放大字号 (A+)", systemImage: "textformat.size.larger")
                        }
                        Button {
                            store.toggleTheme()
                        } label: {
                            Label(store.settings.darkMode ? "切换浅色模式" : "切换深色模式", systemImage: store.settings.darkMode ? "sun.max" : "moon")
                        }

                        Divider()

                        Button(role: .destructive) {
                            confirmDeleteSession = true
                        } label: {
                            Label("删除记录", systemImage: "trash")
                        }
                    }
                } label: {
                    Image(systemName: "ellipsis")
                        .font(.system(size: 16, weight: .semibold))
                        .foregroundStyle(p.text)
                        .frame(width: 38, height: 38)
                }
                .glassEffect(.regular.interactive(), in: Circle())
                .accessibilityLabel("更多操作")
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 8)
        }
    }

    @ViewBuilder
    private func findBar(p: ArcPalette) -> some View {
        HStack(spacing: 6) {
            Image(systemName: "magnifyingglass")
                .font(.system(size: 13.5, weight: .medium))
                .foregroundStyle(p.textMuted)

            TextField(
                "",
                text: Binding(
                    get: { store.detailSearchQuery },
                    set: {
                        store.detailSearchQuery = $0
                        store.recomputeDetailFindMatches()
                    }
                ),
                prompt: Text("搜索本节内容").foregroundStyle(p.textMuted)
            )
            .font(.system(size: 14))
            .foregroundStyle(p.text)
            .focused($findFieldFocused)
            .submitLabel(.search)
            .onSubmit { store.stepDetailFind(delta: 1) }

            if !store.detailSearchQuery.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                let total = store.detailFindMatchIds.count
                Text(total > 0 ? "\(store.detailFindIndex + 1)/\(total)" : "0/0")
                    .font(.system(size: 11.5, weight: .medium).monospacedDigit())
                    .foregroundStyle(p.textMuted)
            }

            Button {
                store.stepDetailFind(delta: -1)
            } label: {
                Image(systemName: "chevron.up")
                    .font(.system(size: 12.5, weight: .semibold))
                    .frame(width: 28, height: 28)
            }
            .disabled(store.detailFindMatchIds.isEmpty)
            .foregroundStyle(store.detailFindMatchIds.isEmpty ? p.textMuted.opacity(0.4) : p.text)
            .buttonStyle(.plain)

            Button {
                store.stepDetailFind(delta: 1)
            } label: {
                Image(systemName: "chevron.down")
                    .font(.system(size: 12.5, weight: .semibold))
                    .frame(width: 28, height: 28)
            }
            .disabled(store.detailFindMatchIds.isEmpty)
            .foregroundStyle(store.detailFindMatchIds.isEmpty ? p.textMuted.opacity(0.4) : p.text)
            .buttonStyle(.plain)

            Button {
                withAnimation(.spring(response: 0.25, dampingFraction: 0.88)) {
                    store.closeDetailFindBar()
                }
            } label: {
                Image(systemName: "xmark")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(p.textSecondary)
                    .frame(width: 28, height: 28)
            }
            .buttonStyle(.plain)
        }
        .padding(.horizontal, 14)
        .frame(height: 44)
        .glassEffect(.regular, in: Capsule())
    }

    @ViewBuilder
    private func bottomReviewBar(starredCount: Int, degradedCount: Int, p: ArcPalette) -> some View {
        GlassEffectContainer(spacing: 8) {
            HStack(spacing: 8) {
                // Filter Capsule (全部 / 重点)
                HStack(spacing: 2) {
                    filterChip(title: "全部", active: !store.detailStarredOnly, p: p) {
                        ArcHaptics.light()
                        store.detailStarredOnly = false
                        store.recomputeDetailFindMatches()
                    }
                    filterChip(
                        title: starredCount > 0 ? "重点 \(starredCount)" : "重点",
                        active: store.detailStarredOnly,
                        p: p
                    ) {
                        ArcHaptics.light()
                        store.detailStarredOnly = true
                        store.recomputeDetailFindMatches()
                    }
                }
                .padding(3)
                .glassEffect(.regular, in: Capsule())

                Spacer(minLength: 4)

                // Batch AI Polish Button
                Button {
                    ArcHaptics.light()
                    Task { await store.batchPolishDetailSession() }
                } label: {
                    HStack(spacing: 5) {
                        if store.isBatchPolishing {
                            ProgressView()
                                .scaleEffect(0.72)
                        } else {
                            Image(systemName: "wand.and.stars")
                                .font(.system(size: 12.5, weight: .semibold))
                        }
                        Text(store.isBatchPolishing
                             ? store.batchPolishProgress
                             : (degradedCount > 0 ? "精译 \(degradedCount)" : "精译"))
                            .font(.system(size: 13, weight: .semibold).monospacedDigit())
                    }
                    .foregroundStyle(degradedCount > 0 ? p.warn : p.text)
                    .padding(.horizontal, 13)
                    .frame(height: 38)
                }
                .disabled(store.isBatchPolishing || store.detailSegments.isEmpty)
                .glassEffect(.regular.interactive(), in: Capsule())

                // AI Summary Sheet Trigger (KaTeX)
                Button {
                    ArcHaptics.light()
                    store.openOrGenerateSummary()
                } label: {
                    HStack(spacing: 5) {
                        Image(systemName: "sparkles")
                            .font(.system(size: 12.5, weight: .semibold))
                        Text("总结")
                            .font(.system(size: 13, weight: .semibold))
                    }
                    .foregroundStyle(p.ctaText)
                    .padding(.horizontal, 15)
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
    private func filterChip(title: String, active: Bool, p: ArcPalette, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title)
                .font(.system(size: 12.5, weight: active ? .semibold : .medium).monospacedDigit())
                .foregroundStyle(active ? p.text : p.textSecondary)
                .padding(.horizontal, 11)
                .frame(height: 32)
                .background(active ? p.surfaceHover : Color.clear, in: Capsule())
        }
        .buttonStyle(.plain)
    }

    private func metaLine(for session: LectureSession, count: Int) -> String {
        let df = DateFormatter()
        df.locale = Locale(identifier: "zh_CN")
        df.dateFormat = "MM/dd HH:mm"
        let timeStr = df.string(from: Date(timeIntervalSince1970: Double(session.startedAt) / 1000.0))
        return "\(session.courseName) · \(timeStr) · \(LectureExporter.formatDuration(seconds: session.durationSec)) · \(count) 句"
    }
}
