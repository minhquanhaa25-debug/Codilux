import SwiftUI
import UIKit
import UniformTypeIdentifiers

struct RootView: View {
    @EnvironmentObject private var library: LibraryStore
    @EnvironmentObject private var settingsStore: SettingsStore
    @Environment(\.colorScheme) private var colorScheme

    @State private var tab: AppTab = .home
    @State private var showSettings = false
    @State private var showMeoMuc = false
    @State private var showImporter = false
    @State private var showSplash = true
    @State private var selectedBook: Book?
    @State private var importError: String?
    @State private var isImporting = false

    private var palette: PaperPalette { PaperPalette.make(colorScheme == .dark) }

    var body: some View {
        ZStack(alignment: .bottom) {
            AuroraBackground(palette: palette)

            Group {
                switch tab {
                case .home:
                    HomeView(
                        onOpen: open,
                        onImport: { showImporter = true },
                        onSettings: { showSettings = true },
                        onDiscover: { switchTab(.discover) }
                    )
                case .library:
                    LibraryView(
                        onOpen: open,
                        onImport: { showImporter = true },
                        onSettings: { showSettings = true }
                    )
                case .discover:
                    DiscoverView(onOpen: open)
                }
            }
            .transition(.opacity)

            VStack(spacing: 10) {
                HStack {
                    Spacer()
                    MeoMucFloatingButton(palette: palette) {
                        showMeoMuc = true
                    }
                    .padding(.trailing, 24)
                }

                DockView(selected: $tab, palette: palette) {
                    switchTab(.discover)
                }
                .padding(.horizontal, 20)
            }
            .padding(.bottom, 6)

            if showSplash {
                MeoMucSplash(palette: palette)
                    .transition(.opacity)
                    .zIndex(20)
            }

            if isImporting {
                ZStack {
                    Color.black.opacity(0.22).ignoresSafeArea()

                    VStack(spacing: 12) {
                        LoadingDots(palette: palette)
                        Text("Đang nhập sách…")
                            .font(.system(size: 13, weight: .medium))
                            .foregroundColor(palette.ink)
                    }
                    .padding(.horizontal, 26)
                    .padding(.vertical, 20)
                    .glassSurface(radius: 22, dark: palette.isDark)
                }
                .zIndex(30)
            }
        }
        .preferredColorScheme(settingsStore.settings.themeMode.colorScheme)
        .fileImporter(
            isPresented: $showImporter,
            allowedContentTypes: ImportFileTypes.allowed,
            allowsMultipleSelection: false
        ) { result in
            switch result {
            case .success(let urls):
                guard let url = urls.first else { return }
                importBook(url)
            case .failure(let error):
                importError = error.localizedDescription
            }
        }
        .sheet(isPresented: $showSettings) {
            SettingsView()
        }
        .sheet(isPresented: $showMeoMuc) {
            MeoMucView {
                showMeoMuc = false
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.45) {
                    showSettings = true
                }
            }
        }
        .fullScreenCover(item: $selectedBook) { book in
            ReaderScreen(book: book)
        }
        .alert(
            "Không nhập được sách",
            isPresented: Binding(
                get: { importError != nil },
                set: { if !$0 { importError = nil } }
            )
        ) {
            Button("Đóng", role: .cancel) { importError = nil }
        } message: {
            Text(importError ?? "")
        }
        .onAppear {
            DispatchQueue.main.asyncAfter(deadline: .now() + 1.25) {
                withAnimation(.easeOut(duration: 0.35)) {
                    showSplash = false
                }
            }
        }
    }

    private func switchTab(_ newTab: AppTab) {
        withAnimation(.easeInOut(duration: 0.2)) {
            tab = newTab
        }
    }

    private func open(_ book: Book) {
        UIImpactFeedbackGenerator(style: .soft).impactOccurred()
        selectedBook = book
    }

    private func importBook(_ url: URL) {
        guard !isImporting else { return }
        isImporting = true

        DispatchQueue.main.asyncAfter(deadline: .now() + 0.08) {
            do {
                let book = try library.importBook(from: url)
                isImporting = false
                selectedBook = book
            } catch {
                isImporting = false
                importError = error.localizedDescription
            }
        }
    }
}
