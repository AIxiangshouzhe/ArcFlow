import SwiftUI

@main
struct ArcFlowApp: App {
    @State private var store = ArcFlowStore()

    var body: some Scene {
        WindowGroup {
            RootWorkspaceView(store: store)
                .preferredColorScheme(store.settings.darkMode ? .dark : .light)
                .task {
                    await store.bootstrap()
                }
        }
    }
}
