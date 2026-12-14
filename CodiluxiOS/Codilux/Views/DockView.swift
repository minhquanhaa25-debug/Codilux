import SwiftUI
import UIKit

enum AppTab: String, CaseIterable, Identifiable {
    case home
    case library
    case discover

    var id: String { rawValue }

    var title: String {
        switch self {
        case .home: return "Trang chủ"
        case .library: return "Tủ sách"
        case .discover: return "Khám phá"
        }
    }

    var icon: String {
        switch self {
        case .home: return "house"
        case .library: return "books.vertical"
        case .discover: return "sparkles"
        }
    }

    var selectedIcon: String {
        switch self {
        case .home: return "house.fill"
        case .library: return "books.vertical.fill"
        case .discover: return "sparkles"
        }
    }
}

struct DockView: View {
    @Binding var selected: AppTab
    let palette: PaperPalette
    var onSearch: () -> Void

    @Namespace private var selectionNamespace

    var body: some View {
        HStack(spacing: 12) {
            HStack(spacing: 2) {
                ForEach(AppTab.allCases) { tab in
                    Button {
                        UIImpactFeedbackGenerator(style: .soft).impactOccurred()
                        withAnimation(.spring(response: 0.36, dampingFraction: 0.74)) {
                            selected = tab
                        }
                    } label: {
                        VStack(spacing: 3) {
                            Image(systemName: selected == tab ? tab.selectedIcon : tab.icon)
                                .font(.system(size: 19, weight: .semibold))
                            Text(tab.title)
                                .font(.system(size: 10.5, weight: selected == tab ? .semibold : .medium))
                                .lineLimit(1)
                        }
                        .foregroundColor(selected == tab ? palette.ink : palette.inkMuted)
                        .frame(maxWidth: .infinity)
                        .frame(height: 54)
                        .background {
                            if selected == tab {
                                Capsule()
                                    .fill(palette.isDark ? Color.white.opacity(0.14) : Color.white.opacity(0.88))
                                    .matchedGeometryEffect(id: "dockSelection", in: selectionNamespace)
                            }
                        }
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(4)
            .frame(height: 62)
            .glassSurface(radius: 31, dark: palette.isDark)

            Button {
                UIImpactFeedbackGenerator(style: .soft).impactOccurred()
                onSearch()
            } label: {
                Image(systemName: "magnifyingglass")
                    .font(.system(size: 21, weight: .semibold))
                    .foregroundColor(palette.ink)
                    .frame(width: 62, height: 62)
                    .glassSurface(radius: 31, dark: palette.isDark)
            }
            .buttonStyle(PressableButtonStyle())
            .accessibilityLabel("Khám phá và tìm kiếm")
        }
    }
}
