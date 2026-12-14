import SwiftUI
import UIKit

struct CbzReaderView: View {
    let pages: [URL]
    @Binding var pageIndex: Int
    let onPageChanged: (Int) -> Void

    @Environment(\.colorScheme) private var colorScheme

    private var palette: PaperPalette { PaperPalette.make(colorScheme == .dark) }

    var body: some View {
        TabView(selection: $pageIndex) {
            ForEach(pages.indices, id: \.self) { index in
                ComicPageView(url: pages[index], palette: palette)
                    .tag(index)
            }
        }
        .tabViewStyle(.page(indexDisplayMode: .never))
        .background(palette.background)
        .onChange(of: pageIndex) { newValue in
            guard !pages.isEmpty else { return }
            let clamped = max(0, min(newValue, pages.count - 1))
            if clamped != newValue {
                pageIndex = clamped
                return
            }
            onPageChanged(clamped)
        }
    }
}

private struct ComicPageView: View {
    let url: URL
    let palette: PaperPalette

    @State private var image: UIImage?

    var body: some View {
        ZStack {
            palette.background

            if let image {
                Image(uiImage: image)
                    .resizable()
                    .scaledToFit()
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                ProgressView()
                    .tint(palette.ink)
            }
        }
        .task(id: url) {
            image = UIImage(contentsOfFile: url.path)
        }
    }
}
