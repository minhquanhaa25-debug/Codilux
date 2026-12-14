import SwiftUI

@main
struct CodiluxApp: App {
    @StateObject private var library = LibraryStore()
    @StateObject private var settingsStore = SettingsStore()

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(library)
                .environmentObject(settingsStore)
        }
    }
}
