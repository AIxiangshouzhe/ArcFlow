import SwiftUI

/// Live Classroom Stage:
/// - Gemini / ChatGPT mobile centered welcome when idle & empty
/// - Editorial bilingual transcript stream with inline live utterance
/// - Native iOS 26 Liquid Glass floating top chrome & morphing bottom Audio Command Dock
public struct LiveClassroomView: View {
    @Bindable var store: ArcFlowStore
    let onOpenSidebar: () -> Void

    @Namespace private var glassNS
    @State private var isNearBottom: Bool = true
    @State private var scrollTrigger: Int = 0

    public var body: some View {
        let p = store.palette

        ZStack(alignment: .bottom) {
            p.bg.ignoresSafeArea()

            if store.isLiveEmpty {
                sereneWelcomeCanvas(p: p)
            } else {
                transcriptStreamCanvas(p: p)
            }

            // Floating Scroll-to-Bottom Glass Button
            if !store.isLiveEmpty && !isNearBottom {
                Button {
                    ArcHaptics.light()
                    isNearBottom = true
                    scrollTrigger += 1
                } label: {
                    Image(systemName: "arrow.down")
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(p.text)
                        .frame(width: 38, height: 38)
                }
                .glassEffect(.regular.interactive(), in: Circle())
                .padding(.bottom, 128)
                .transition(.scale(scale: 0.85).combined(with: .opacity))
            }
        }
        .safeAreaBar(edge: .top, spacing: 0) {
            topLiquidGlassBar(p: p)
        }
        .safeAreaBar(edge: .bottom, spacing: 0) {
            bottomAudioCommandDock(p: p)
        }
    }

    // MARK: - Floating Liquid Glass Top Bar

    @ViewBuilder
    private func topLiquidGlassBar(p: ArcPalette) -> some View {
        GlassEffectContainer(spacing: 10) {
            HStack(spacing: 8) {
                // Sidebar Trigger
                Button(action: onOpenSidebar) {
                    Image(systemName: "line.3.horizontal")
                        .font(.system(size: 16, weight: .medium))
                        .foregroundStyle(p.text)
                        .frame(width: 40, height: 40)
                }
                .glassEffect(.regular.interactive(), in: Circle())
                .accessibilityLabel("展开侧边栏")

                // Center Context Pill (Folder badge or ChatGPT-style Course picker pill)
                if let folder = store.activeFolder {
                    HStack(spacing: 6) {
                        Image(systemName: "folder")
                            .font(.system(size: 12.5, weight: .medium))
                            .foregroundStyle(p.textSecondary)
                        Text(folder.name)
                            .font(.system(size: 13.5, weight: .semibold))
                            .foregroundStyle(p.text)
                            .lineLimit(1)
                        if !store.isRunning {
                            Button {
                                ArcHaptics.light()
                                store.selectActiveFolder(nil)
                            } label: {
                                Image(systemName: "xmark")
                                    .font(.system(size: 10.5, weight: .bold))
                                    .foregroundStyle(p.textMuted)
                                    .frame(width: 20, height: 20)
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel("退出文件夹")
                        }
                    }
                    .padding(.leading, 12)
                    .padding(.trailing, store.isRunning ? 12 : 8)
                    .frame(height: 36)
                    .glassEffect(.regular.interactive(), in: Capsule())
                } else if !store.isLiveEmpty {
                    courseMenuPill(p: p, compact: true)
                } else {
                    // Subtle brand/course pill in top center like ChatGPT/Gemini mobile
                    courseMenuPill(p: p, compact: false)
                }

                Spacer(minLength: 4)

                // Right Controls (Font menu when reading + Theme toggle)
                HStack(spacing: 6) {
                    if !store.isLiveEmpty {
                        Menu {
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
                            Divider()
                            Text("当前字号：\(store.settings.fontSizePx) px")
                        } label: {
                            Text("Aa")
                                .font(.system(size: 13.5, weight: .semibold))
                                .foregroundStyle(p.text)
                                .frame(width: 38, height: 38)
                        }
                        .glassEffect(.regular.interactive(), in: Circle())
                        .accessibilityLabel("调整字号")
                    }

                    Button {
                        store.toggleTheme()
                    } label: {
                        Image(systemName: store.settings.darkMode ? "sun.max" : "moon")
                            .font(.system(size: 15.5, weight: .medium))
                            .foregroundStyle(p.text)
                            .frame(width: 38, height: 38)
                    }
                    .glassEffect(.regular.interactive(), in: Circle())
                    .accessibilityLabel("切换主题")
                }
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 8)
        }
    }

    @ViewBuilder
    private func courseMenuPill(p: ArcPalette, compact: Bool) -> some View {
        Menu {
            ForEach(store.courses) { course in
                Button {
                    ArcHaptics.light()
                    store.updateSettings { $0.activeCourseId = course.id }
                    store.glossaryCourseId = course.id
                } label: {
                    if course.id == store.activeCourse?.id {
                        Label(course.name, systemImage: "checkmark")
                    } else {
                        Text(course.name)
                    }
                }
            }
        } label: {
            HStack(spacing: 5) {
                Text(store.activeCourse?.name ?? "选择课程")
                    .font(.system(size: compact ? 13.5 : 14, weight: .semibold))
                    .foregroundStyle(p.text)
                    .lineLimit(1)
                Image(systemName: "chevron.down")
                    .font(.system(size: 10.5, weight: .semibold))
                    .foregroundStyle(p.textMuted)
            }
            .padding(.horizontal, 13)
            .frame(height: 36)
        }
        .disabled(store.isRunning || store.isStarting)
        .glassEffect(.regular.interactive(), in: Capsule())
    }

    // MARK: - Centered Gemini / ChatGPT Welcome

    @ViewBuilder
    private func sereneWelcomeCanvas(p: ArcPalette) -> some View {
        VStack(spacing: 16) {
            Spacer()
            ArcBrandMark(size: 50, color: p.text.opacity(0.92))
            Text("准备好开始同传")
                .font(.system(size: 27, weight: .semibold))
                .tracking(-0.5)
                .foregroundStyle(p.text)

            if let course = store.activeCourse {
                let budget = store.keytermBudget(for: course.id)
                Text("\(course.name) · \(budget.selectedCount) 条热词就绪")
                    .font(.system(size: 13))
                    .foregroundStyle(p.textMuted)
                    .padding(.top, -4)
            }
            Spacer()
            Spacer().frame(height: 36)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .padding(.horizontal, 24)
    }

    // MARK: - Editorial Bilingual Transcript Stream

    @ViewBuilder
    private func transcriptStreamCanvas(p: ArcPalette) -> some View {
        ScrollViewReader { proxy in
            ScrollView {
                LazyVStack(spacing: 0) {
                    ForEach(store.liveSegments) { seg in
                        UtteranceRowView(
                            segment: seg,
                            allTerms: store.allTerms,
                            fontSize: CGFloat(store.settings.fontSizePx),
                            palette: p,
                            searchQuery: "",
                            isCurrentSearchMatch: false,
                            onTapTerm: { store.inspectedTerm = $0 },
                            onToggleStar: { Task { await store.toggleSegmentStar(seg) } },
                            onEditNote: { store.editingNoteSegment = seg },
                            onRetranslate: { Task { await store.retranslateSegment(seg, courseId: store.liveCourseId, courseName: store.liveCourseName) } }
                        )
                        .id(seg.id)
                    }

                    // Inline Live Streaming Utterance
                    if store.isRunning && !store.isPaused {
                        LiveInterimRowView(
                            elapsedSeconds: store.elapsedSeconds,
                            interimText: store.interimText,
                            palette: p
                        )
                        .id("live-interim-anchor")
                    }

                    Color.clear
                        .frame(height: 16)
                        .id("bottom-anchor")
                        .onAppear { isNearBottom = true }
                        .onDisappear {
                            if !store.liveSegments.isEmpty {
                                isNearBottom = false
                            }
                        }
                }
                .padding(.horizontal, 6)
                .padding(.top, 6)
            }
            .scrollEdgeEffectStyle(.soft, for: .all)
            .onChange(of: store.liveSegments.count) { _, _ in
                if isNearBottom {
                    withAnimation(.easeOut(duration: 0.22)) {
                        proxy.scrollTo("bottom-anchor", anchor: .bottom)
                    }
                }
            }
            .onChange(of: store.interimText) { _, _ in
                if isNearBottom && store.isRunning {
                    proxy.scrollTo("bottom-anchor", anchor: .bottom)
                }
            }
            .onChange(of: scrollTrigger) { _, _ in
                withAnimation(.easeOut(duration: 0.25)) {
                    proxy.scrollTo("bottom-anchor", anchor: .bottom)
                }
            }
        }
    }

    // MARK: - Floating Liquid Glass Audio Command Dock

    @ViewBuilder
    private func bottomAudioCommandDock(p: ArcPalette) -> some View {
        let isPostSaved = !store.isRunning && !store.liveSegments.isEmpty
        let showStatusMsg = !store.statusMessage.isEmpty && (store.asrState == .error || store.asrState == .reconnecting)

        VStack(spacing: 8) {
            GlassEffectContainer(spacing: 10) {
                VStack(alignment: .leading, spacing: 10) {
                    if showStatusMsg {
                        HStack(spacing: 6) {
                            Image(systemName: store.asrState == .error ? "exclamationmark.triangle.fill" : "arrow.triangle.2.circlepath")
                                .font(.system(size: 11.5))
                            Text(store.statusMessage)
                                .font(.system(size: 12, weight: .medium))
                                .lineLimit(2)
                        }
                        .foregroundStyle(store.asrState == .error ? p.danger : p.warn)
                        .padding(.horizontal, 6)
                        .transition(.opacity)
                    }

                    if store.isRunning {
                        // Live Running Audio Instrument State
                        VStack(spacing: 10) {
                            HStack(spacing: 10) {
                                EqualizerView(rms: store.currentRms, isPaused: store.isPaused, palette: p)
                                StatusDotView(state: store.asrState, isPaused: store.isPaused, palette: p)
                                Text(store.isPaused ? "已暂停" : store.asrState.label)
                                    .font(.system(size: 13, weight: .medium))
                                    .foregroundStyle(p.text)
                                Spacer()
                                Text("\(LectureExporter.formatDuration(seconds: store.elapsedSeconds)) · \(store.liveSegments.count) 句")
                                    .font(.system(size: 12.5, weight: .medium).monospacedDigit())
                                    .foregroundStyle(p.textSecondary)
                            }
                            .padding(.horizontal, 6)

                            HStack(spacing: 8) {
                                Button {
                                    Task { await store.starLatestSegment() }
                                } label: {
                                    Image(systemName: store.liveSegments.last?.isStarred == true ? "star.fill" : "star")
                                        .font(.system(size: 15, weight: .medium))
                                        .foregroundStyle(store.liveSegments.last?.isStarred == true ? p.warn : p.text)
                                        .frame(width: 40, height: 38)
                                }
                                .disabled(store.isStopping)
                                .glassEffect(.regular.interactive(), in: Circle())
                                .glassEffectID("starBtn", in: glassNS)
                                .accessibilityLabel("标记最新一句为重点")

                                Button {
                                    store.togglePause()
                                } label: {
                                    Label(store.isPaused ? "继续" : "暂停", systemImage: store.isPaused ? "play.fill" : "pause.fill")
                                        .font(.system(size: 13.5, weight: .semibold))
                                        .foregroundStyle(p.text)
                                        .frame(maxWidth: .infinity)
                                        .frame(height: 38)
                                }
                                .disabled(store.isStopping)
                                .glassEffect(.regular.interactive(), in: Capsule())
                                .glassEffectID("pauseBtn", in: glassNS)

                                Button {
                                    Task { await store.stopLecture() }
                                } label: {
                                    Label(store.isStopping ? "保存中…" : "结束", systemImage: "stop.fill")
                                        .font(.system(size: 13.5, weight: .semibold))
                                        .foregroundStyle(p.danger)
                                        .padding(.horizontal, 18)
                                        .frame(height: 38)
                                }
                                .disabled(store.isStopping)
                                .glassEffect(.regular.tint(p.danger.opacity(0.22)).interactive(), in: Capsule())
                                .glassEffectID("primaryAction", in: glassNS)
                            }
                        }
                    } else if isPostSaved {
                        // Post-Session Saved Bar
                        HStack(spacing: 10) {
                            VStack(alignment: .leading, spacing: 2) {
                                Text("已保存 · \(store.liveSegments.count) 句")
                                    .font(.system(size: 13.5, weight: .medium).monospacedDigit())
                                    .foregroundStyle(p.text)
                                Button {
                                    if let sid = store.liveSessionId {
                                        store.openSessionDetail(sid)
                                    }
                                } label: {
                                    Text("打开归档复盘 →")
                                        .font(.system(size: 12.5, weight: .medium))
                                        .foregroundStyle(p.accent)
                                }
                                .buttonStyle(.plain)
                            }
                            .padding(.leading, 6)

                            Spacer()

                            Button {
                                Task { await store.startLecture() }
                            } label: {
                                Label(store.isStarting ? "连接中…" : "新录制", systemImage: "mic.fill")
                                    .font(.system(size: 14, weight: .semibold))
                                    .foregroundStyle(p.ctaText)
                                    .padding(.horizontal, 16)
                                    .frame(height: 40)
                                    .background(p.ctaBg, in: Capsule())
                            }
                            .buttonStyle(.plain)
                            .disabled(store.isStarting)
                            .glassEffectID("primaryAction", in: glassNS)
                        }
                    } else {
                        // Idle Composer Pill (Gemini / ChatGPT mobile floating bar)
                        HStack(spacing: 8) {
                            Button {
                                ArcHaptics.light()
                                store.openSettings(pane: .llm)
                            } label: {
                                HStack(spacing: 5) {
                                    Image(systemName: "waveform")
                                        .font(.system(size: 12, weight: .medium))
                                        .foregroundStyle(p.textSecondary)
                                    Text(store.settings.dockEngineSummary)
                                        .font(.system(size: 12.5, weight: .medium))
                                        .foregroundStyle(p.textSecondary)
                                        .lineLimit(1)
                                }
                                .padding(.horizontal, 12)
                                .frame(height: 36)
                                .background(p.surfaceSubtle, in: Capsule())
                                .overlay(Capsule().stroke(p.border, lineWidth: 0.75))
                            }
                            .buttonStyle(.plain)

                            Spacer(minLength: 4)

                            Button {
                                Task { await store.startLecture() }
                            } label: {
                                HStack(spacing: 7) {
                                    if store.isStarting {
                                        ProgressView()
                                            .tint(p.ctaText)
                                            .scaleEffect(0.8)
                                    } else {
                                        Image(systemName: "mic.fill")
                                            .font(.system(size: 13.5, weight: .semibold))
                                    }
                                    Text(store.isStarting ? "连接中…" : "开始同传")
                                        .font(.system(size: 14, weight: .semibold))
                                }
                                .foregroundStyle(p.ctaText)
                                .padding(.horizontal, 18)
                                .frame(height: 40)
                                .background(p.ctaBg, in: Capsule())
                            }
                            .buttonStyle(.plain)
                            .disabled(store.isStarting)
                            .glassEffectID("primaryAction", in: glassNS)
                        }
                    }
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 10)
                .glassEffect(.regular, in: RoundedRectangle(cornerRadius: 28, style: .continuous))
            }
            .animation(.spring(response: 0.36, dampingFraction: 0.85), value: store.isRunning)
            .animation(.spring(response: 0.36, dampingFraction: 0.85), value: isPostSaved)

            // Quiet Missing-Key Footnote (matches WebUI dock-footnote)
            if !store.settings.hasDeepgramKey && !store.isRunning {
                HStack(spacing: 6) {
                    Text("首次使用需配置 Deepgram Key")
                        .font(.system(size: 12))
                        .foregroundStyle(p.textMuted)
                    Button("去设置") {
                        store.openSettings(pane: .asr)
                    }
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(p.accent)
                }
                .padding(.top, 2)
            }
        }
        .padding(.horizontal, 14)
        .padding(.bottom, 8)
        .padding(.top, 4)
    }
}

/// Inline Live Streaming Utterance with blinking cursor (matches WebUI .utterance-live)
private struct LiveInterimRowView: View {
    let elapsedSeconds: Int
    let interimText: String
    let palette: ArcPalette

    @State private var caretVisible = true

    var body: some View {
        VStack(alignment: .leading, spacing: 7) {
            HStack(spacing: 7) {
                StatusDotView(state: .connected, isPaused: false, palette: palette, pulsing: true)
                Text(LectureExporter.formatDuration(seconds: elapsedSeconds))
                    .font(.system(size: 12, design: .monospaced).monospacedDigit())
                    .foregroundStyle(palette.textMuted)
            }

            HStack(alignment: .lastTextBaseline, spacing: 2) {
                Text(interimText)
                    .font(.system(size: 15))
                    .foregroundStyle(palette.textSecondary)
                    .lineSpacing(5)
                RoundedRectangle(cornerRadius: 1)
                    .fill(palette.textMuted)
                    .frame(width: 2, height: 15)
                    .opacity(caretVisible ? 0.8 : 0.0)
                    .onAppear {
                        withAnimation(.easeInOut(duration: 0.55).repeatForever(autoreverses: true)) {
                            caretVisible.toggle()
                        }
                    }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, 14)
        .padding(.vertical, 14)
        .overlay(alignment: .top) {
            Rectangle()
                .stroke(style: StrokeStyle(lineWidth: 1, dash: [4, 4]))
                .foregroundStyle(palette.border)
                .frame(height: 1)
                .padding(.horizontal, 14)
        }
    }
}
