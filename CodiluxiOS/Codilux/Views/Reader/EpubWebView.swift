import SwiftUI
import WebKit

struct ReaderWebConfig: Equatable {
    var fontScale: Double
    var lineHeight: Double
    var backgroundHex: String
    var inkHex: String
    var mutedHex: String
    var fontFamily: String
}

struct EpubWebView: UIViewRepresentable {
    let chapterURL: URL
    let rootURL: URL
    let config: ReaderWebConfig
    let initialScroll: Double
    let onReady: (String) -> Void
    let onScroll: (Double) -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(parent: self)
    }

    func makeUIView(context: Context) -> WKWebView {
        let contentController = WKUserContentController()
        contentController.add(context.coordinator, name: "codilux")
        contentController.addUserScript(
            WKUserScript(
                source: Self.readerScript,
                injectionTime: .atDocumentEnd,
                forMainFrameOnly: true
            )
        )

        let configuration = WKWebViewConfiguration()
        configuration.userContentController = contentController
        configuration.defaultWebpagePreferences.allowsContentJavaScript = true

        let webView = WKWebView(frame: .zero, configuration: configuration)
        webView.navigationDelegate = context.coordinator
        webView.isOpaque = false
        webView.backgroundColor = .clear
        webView.scrollView.backgroundColor = .clear
        webView.scrollView.contentInsetAdjustmentBehavior = .never
        webView.scrollView.showsVerticalScrollIndicator = false
        webView.allowsBackForwardNavigationGestures = false

        context.coordinator.webView = webView
        context.coordinator.currentChapter = chapterURL
        context.coordinator.currentConfig = config
        context.coordinator.pendingScroll = initialScroll
        webView.loadFileURL(chapterURL, allowingReadAccessTo: rootURL)

        return webView
    }

    func updateUIView(_ webView: WKWebView, context: Context) {
        context.coordinator.parent = self

        if context.coordinator.currentConfig != config {
            context.coordinator.currentConfig = config
            context.coordinator.applyConfig(config, scroll: nil)
        }
    }

    static func dismantleUIView(_ webView: WKWebView, coordinator: Coordinator) {
        webView.stopLoading()
        webView.configuration.userContentController.removeScriptMessageHandler(forName: "codilux")
        webView.navigationDelegate = nil
    }

    final class Coordinator: NSObject, WKNavigationDelegate, WKScriptMessageHandler {
        var parent: EpubWebView
        weak var webView: WKWebView?
        var currentChapter: URL?
        var currentConfig: ReaderWebConfig?
        var pendingScroll: Double = 0
        private var didApplyInitialScroll = false

        init(parent: EpubWebView) {
            self.parent = parent
        }

        func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
            guard currentChapter == webView.url else {
                // Một số EPUB dùng URL tương đối; vẫn áp dụng cấu hình.
                applyConfig(parent.config, scroll: didApplyInitialScroll ? nil : pendingScroll)
                loadChapterText(webView)
                return
            }

            applyConfig(parent.config, scroll: didApplyInitialScroll ? nil : pendingScroll)
            loadChapterText(webView)
        }

        private func loadChapterText(_ webView: WKWebView) {
            webView.evaluateJavaScript("document.body ? document.body.innerText : ''") { [weak self] result, _ in
                guard let self else { return }
                let text = (result as? String) ?? ""
                DispatchQueue.main.async {
                    self.parent.onReady(text)
                }
            }
        }

        func applyConfig(_ config: ReaderWebConfig, scroll: Double?) {
            guard let webView else { return }
            let scrollValue = scroll.map { String($0) } ?? "-1"
            let json = Self.json(config)
            let script = "if (window.codiluxApply) { window.codiluxApply(\(json), \(scrollValue)); }"
            webView.evaluateJavaScript(script) { _, _ in }
            if scroll != nil {
                didApplyInitialScroll = true
            }
        }

        func userContentController(
            _ userContentController: WKUserContentController,
            didReceive message: WKScriptMessage
        ) {
            guard message.name == "codilux",
                  let body = message.body as? [String: Any],
                  let scroll = body["scroll"] as? Double else { return }

            DispatchQueue.main.async {
                self.parent.onScroll(max(0, min(1, scroll)))
            }
        }

        private static func json(_ config: ReaderWebConfig) -> String {
            let font = config.fontFamily.replacingOccurrences(of: "'", with: "")
            return "{bg:'\(config.backgroundHex)',ink:'\(config.inkHex)',muted:'\(config.mutedHex)',scale:\(config.fontScale),lineHeight:\(config.lineHeight),font:'\(font)'}"
        }
    }

    private static let readerScript = """
    (function () {
      if (window.codiluxInstalled) { return; }
      window.codiluxInstalled = true;

      var style = document.createElement('style');
      style.id = 'codilux-reader-style';
      (document.head || document.documentElement).appendChild(style);

      window.codiluxApply = function (cfg, scroll) {
        var css = ''
          + 'html, body { background: ' + cfg.bg + ' !important; color: ' + cfg.ink + ' !important; }'
          + 'body { font-size: ' + (17 * cfg.scale) + 'px !important; line-height: ' + cfg.lineHeight + ' !important; font-family: ' + cfg.font + ' !important; padding: 18px 24px 96px 24px !important; max-width: 100% !important; overflow-x: hidden !important; word-wrap: break-word !important; }'
          + 'img, video, svg { max-width: 100% !important; height: auto !important; }'
          + 'a { color: ' + cfg.ink + ' !important; }'
          + 'p, div, span, li, td, th { color: ' + cfg.ink + ' !important; }'
          + 'h1, h2, h3, h4, h5, h6 { color: ' + cfg.ink + ' !important; line-height: 1.25 !important; }'
          + '::selection { background: ' + cfg.muted + '55; }';
        style.textContent = css;

        if (scroll > 0) {
          var max = Math.max(0, document.documentElement.scrollHeight - window.innerHeight);
          window.scrollTo(0, max * scroll);
        }
        window.codiluxReport(true);
      };

      var lastFraction = -1;
      window.codiluxReport = function (force) {
        var max = Math.max(1, document.documentElement.scrollHeight - window.innerHeight);
        var fraction = Math.min(1, Math.max(0, window.scrollY / max));
        if (force || Math.abs(fraction - lastFraction) > 0.005) {
          lastFraction = fraction;
          if (window.webkit && window.webkit.messageHandlers && window.webkit.messageHandlers.codilux) {
            window.webkit.messageHandlers.codilux.postMessage({ scroll: fraction });
          }
        }
      };

      window.addEventListener('scroll', function () {
        window.requestAnimationFrame(function () { window.codiluxReport(false); });
      }, { passive: true });

      window.codiluxReport(true);
    })();
    """
}
