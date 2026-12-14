import SwiftUI
import PDFKit

struct PdfKitView: UIViewRepresentable {
    let url: URL
    @Binding var pageIndex: Int
    let onPageChanged: (Int, String) -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(parent: self)
    }

    func makeUIView(context: Context) -> PDFView {
        let view = PDFView()
        view.backgroundColor = .clear
        view.autoScales = true
        view.displayMode = .singlePage
        view.displayDirection = .horizontal
        view.displaysPageBreaks = false
        view.pageShadowsEnabled = false

        if let document = PDFDocument(url: url) {
            view.document = document
            view.usePageViewController(true, withViewOptions: nil)

            if pageIndex > 0, pageIndex < document.pageCount, let page = document.page(at: pageIndex) {
                view.go(to: page)
            }

            let text = document.page(at: max(0, min(pageIndex, document.pageCount - 1)))?.string ?? ""
            DispatchQueue.main.async {
                onPageChanged(pageIndex, text)
            }
        }

        NotificationCenter.default.addObserver(
            context.coordinator,
            selector: #selector(Coordinator.pageDidChange(_:)),
            name: .PDFViewPageChanged,
            object: view
        )

        return view
    }

    func updateUIView(_ view: PDFView, context: Context) {
        context.coordinator.parent = self
        guard let document = view.document else { return }
        let current = view.currentPage.map { document.index(for: $0) } ?? 0
        if current != pageIndex, pageIndex >= 0, pageIndex < document.pageCount, let page = document.page(at: pageIndex) {
            view.go(to: page)
        }
    }

    static func dismantleUIView(_ view: PDFView, coordinator: Coordinator) {
        NotificationCenter.default.removeObserver(coordinator)
    }

    final class Coordinator: NSObject {
        var parent: PdfKitView

        init(parent: PdfKitView) {
            self.parent = parent
        }

        @objc func pageDidChange(_ notification: Notification) {
            guard let view = notification.object as? PDFView,
                  let document = view.document,
                  let page = view.currentPage else { return }

            let index = document.index(for: page)
            let text = page.string ?? ""

            DispatchQueue.main.async {
                self.parent.pageIndex = index
                self.parent.onPageChanged(index, text)
            }
        }
    }
}
