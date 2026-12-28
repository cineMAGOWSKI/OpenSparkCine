import MonitorUI
import SwiftUI

@main
struct OpenSparkCineApp: App {
    @StateObject private var model = CineModel()
    @Environment(\.scenePhase) private var scenePhase

    init() {
        MonitorTheme.prepareResources()
    }

    var body: some Scene {
        WindowGroup {
            LiveScreen(model: model)
                .preferredColorScheme(.dark)
                .statusBarHidden()
                .persistentSystemOverlays(.hidden)
                .onAppear { model.start() }
        }
        .onChange(of: scenePhase) { _, phase in
            if phase == .background { model.stop() } else if phase == .active { model.start() }
        }
    }
}
