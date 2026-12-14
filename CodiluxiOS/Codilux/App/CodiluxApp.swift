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
                .onOpenURL { url in
                    guard url.isFileURL else { return }
                    let accessed = url.startAccessingSecurityScopedResource()
                    defer {
                        if accessed { url.stopAccessingSecurityScopedResource() }
                    }
                    _ = try? library.importBook(from: url)
                }
        }
    }
}
