import SwiftUI
import UIKit

public struct RootWorkspaceView: View {
    @Bindable var store: ArcFlowStore
    @State private var dragOffset: CGFloat = 0
    @State private var isDraggingDrawer: Bool = false

    public init(store: ArcFlowStore) {
        self.store = store
    }

    public var body: some View {
        GeometryReader { geo in
            let drawerWidth = min(312, geo.size.width * 0.84)
            let progress = drawerProgress(drawerWidth: drawerWidth)

            ZStack(alignment: .leading) {
                // Main Stage
                mainStage
                    .frame(width: geo.size.width, height: geo.size.height)
                    .background(store.palette.bg.ignoresSafeArea())
                    .offset(x: progress * (drawerWidth * 0.14))
                    .overlay {
                        if progress > 0.01 {
                            Color.black
                                .opacity(0.42 * progress)
                                .ignoresSafeArea()
                                .onTapGesture {
                                    closeDrawer()
                                }
                                .allowsHitTesting(store.isSidebarOpen)
                        }
                    }

                // Slide-Over Sidebar Drawer (ChatGPT / Gemini mobile pattern)
                SidebarDrawerView(store: store, onClose: closeDrawer)
                    .frame(width: drawerWidth, height: geo.size.height)
                    .offset(x: -drawerWidth + progress * drawerWidth)
                    .shadow(color: Color.black.opacity(0.35 * progress), radius: 24, x: 8, y: 0)
                    .accessibilityHidden(!store.isSidebarOpen)

                // Floating Liquid Glass Toast
                if let message = store.toastMessage {
                    VStack {
                        Spacer()
                        Text(message)
                            .font(.subheadline.weight(.medium))
                            .foregroundStyle(store.palette.text)
                            .padding(.horizontal, 16)
                            .padding(.vertical, 10)
                            .glassEffect(.regular, in: Capsule())
                            .shadow(color: Color.black.opacity(0.2), radius: 12, y: 4)
                            .padding(.bottom, 108)
                            .transition(.move(edge: .bottom).combined(with: .opacity))
                    }
                    .frame(maxWidth: .infinity)
                    .allowsHitTesting(false)
                    .zIndex(90)
                }
            }
            .simultaneousGesture(drawerDragGesture(drawerWidth: drawerWidth))
        }
        .sheet(isPresented: $store.isSettingsPresented) {
            SettingsSheetView(store: store)
                .preferredColorScheme(store.settings.darkMode ? .dark : .light)
        }
        .sheet(isPresented: $store.isSummarySheetPresented) {
            SummarySheetView(store: store)
                .preferredColorScheme(store.settings.darkMode ? .dark : .light)
        }
        .sheet(item: $store.inspectedTerm) { term in
            TermInfoSheet(term: term, palette: store.palette)
                .presentationDetents([.height(220), .medium])
                .presentationDragIndicator(.visible)
                .preferredColorScheme(store.settings.darkMode ? .dark : .light)
        }
        .sheet(item: $store.editingNoteSegment) { seg in
            NoteEditorSheet(segment: seg, palette: store.palette) { note in
                Task { await store.saveSegmentNote(seg, note: note) }
            }
            .presentationDetents([.height(280), .medium])
            .presentationDragIndicator(.visible)
            .preferredColorScheme(store.settings.darkMode ? .dark : .light)
        }
        .sheet(item: $store.movingSession) { session in
            MoveSessionFolderSheet(store: store, session: session)
                .presentationDetents([.medium, .large])
                .presentationDragIndicator(.visible)
                .preferredColorScheme(store.settings.darkMode ? .dark : .light)
        }
        .sheet(item: $store.changingCourseSession) { session in
            ChangeSessionCourseSheet(store: store, session: session)
                .presentationDetents([.medium])
                .presentationDragIndicator(.visible)
                .preferredColorScheme(store.settings.darkMode ? .dark : .light)
        }
        .sheet(item: $store.exportingSession) { session in
            ExportSessionSheet(store: store, session: session)
                .presentationDetents([.height(280)])
                .presentationDragIndicator(.visible)
                .preferredColorScheme(store.settings.darkMode ? .dark : .light)
        }
        .sheet(isPresented: $store.isShareSheetPresented) {
            if let url = store.shareExportURL {
                ShareActivityView(items: [url])
                    .ignoresSafeArea()
            }
        }
        .sheet(isPresented: $store.isNewFolderPresented) {
            TextPromptSheet(
                title: "新建文件夹",
                placeholder: "文件夹名称",
                initialText: "",
                confirmTitle: "创建",
                palette: store.palette
            ) { name in
                Task { _ = await store.createFolder(name: name, selectAfter: true) }
            }
            .presentationDetents([.height(220)])
            .presentationDragIndicator(.visible)
            .preferredColorScheme(store.settings.darkMode ? .dark : .light)
        }
        .sheet(item: $store.renamingFolder) { folder in
            TextPromptSheet(
                title: "重命名文件夹",
                placeholder: "文件夹名称",
                initialText: folder.name,
                confirmTitle: "保存",
                palette: store.palette
            ) { name in
                Task { await store.renameFolder(folder, to: name) }
            }
            .presentationDetents([.height(220)])
            .presentationDragIndicator(.visible)
            .preferredColorScheme(store.settings.darkMode ? .dark : .light)
        }
        .sheet(item: $store.renamingSession) { session in
            TextPromptSheet(
                title: "重命名",
                placeholder: "课堂标题",
                initialText: session.title,
                confirmTitle: "保存",
                palette: store.palette
            ) { title in
                Task { await store.renameSession(session, to: title) }
            }
            .presentationDetents([.height(220)])
            .presentationDragIndicator(.visible)
            .preferredColorScheme(store.settings.darkMode ? .dark : .light)
        }
    }

    @ViewBuilder
    private var mainStage: some View {
        switch store.activeView {
        case .live:
            LiveClassroomView(store: store, onOpenSidebar: openDrawer)
        case .detail:
            SessionDetailView(store: store, onOpenSidebar: openDrawer)
        case .glossary:
            GlossaryWorkspaceView(store: store, onOpenSidebar: openDrawer)
        }
    }

    private func drawerProgress(drawerWidth: CGFloat) -> CGFloat {
        let base: CGFloat = store.isSidebarOpen ? 1.0 : 0.0
        guard isDraggingDrawer else { return base }
        let delta = dragOffset / drawerWidth
        return min(1.0, max(0.0, base + delta))
    }

    private func openDrawer() {
        ArcHaptics.light()
        withAnimation(.spring(response: 0.34, dampingFraction: 0.88)) {
            store.isSidebarOpen = true
        }
    }

    private func closeDrawer() {
        withAnimation(.spring(response: 0.32, dampingFraction: 0.90)) {
            store.isSidebarOpen = false
        }
    }

    private func drawerDragGesture(drawerWidth: CGFloat) -> some Gesture {
        DragGesture(minimumDistance: 16, coordinateSpace: .global)
            .onChanged { value in
                let isHorizontal = abs(value.translation.width) > abs(value.translation.height) * 1.15
                if !isDraggingDrawer {
                    guard isHorizontal else { return }
                    if !store.isSidebarOpen && value.startLocation.x < 34 && value.translation.width > 0 {
                        isDraggingDrawer = true
                    } else if store.isSidebarOpen && value.translation.width < 0 {
                        isDraggingDrawer = true
                    }
                }
                if isDraggingDrawer {
                    dragOffset = value.translation.width
                }
            }
            .onEnded { value in
                guard isDraggingDrawer else { return }
                let predicted = value.predictedEndTranslation.width
                let shouldOpen: Bool
                if store.isSidebarOpen {
                    shouldOpen = !(value.translation.width < -drawerWidth * 0.28 || predicted < -140)
                } else {
                    shouldOpen = (value.translation.width > drawerWidth * 0.28 || predicted > 140)
                }
                withAnimation(.spring(response: 0.32, dampingFraction: 0.88)) {
                    store.isSidebarOpen = shouldOpen
                    dragOffset = 0
                    isDraggingDrawer = false
                }
            }
    }
}
