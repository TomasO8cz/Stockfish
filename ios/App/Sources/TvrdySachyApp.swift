import SwiftUI

@main
struct TvrdySachyApp: App {
    @StateObject private var model = GameModel()
    var body: some Scene {
        WindowGroup {
            RootView().environmentObject(model)
        }
    }
}
