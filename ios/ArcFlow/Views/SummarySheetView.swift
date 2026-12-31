import SwiftUI
import UIKit
import WebKit

/// Native iOS 26 Liquid Glass Sheet hosting offline KaTeX + Markdown AI Summary + raw Markdown/LaTeX editor.
public struct SummarySheetView: View {
    @Bindable var store: ArcFlowStore
    @Environment(\.dismiss) private var dismiss

    @State private var draftMarkdown: String = ""
    @State private var selectedDetent: PresentationDetent = .large

    public var body: some View {
        let p = store.palette
        let markdown = store.detailSession?.summaryMarkdown.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let hasMd = !markdown.isEmpty

        NavigationStack {
            ZStack {
                p.bg.ignoresSafeArea()

                if store.isSummaryEditing && !store.isSummaryGenerating {
                    VStack(spacing: 12) {
                        TextEditor(text: $draftMarkdown)
                            .font(.system(size: 13.5, design: .monospaced))
                            .scrollContentBackground(.hidden)
                            .foregroundStyle(p.text)
                            .padding(12)
                            .background(p.surfaceSubtle, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                            .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).stroke(p.borderStrong, lineWidth: 0.75))

                        HStack(spacing: 10) {
                            Button("取消") {
                                store.isSummaryEditing = false
                            }
                            .buttonStyle(.glass)

                            Spacer()

                            Button {
                                Task { await store.saveSummaryMarkdown(draftMarkdown) }
                            } label: {
                                Text("保存并渲染")
                                    .font(.system(size: 14, weight: .semibold))
                                    .foregroundStyle(p.ctaText)
                                    .padding(.horizontal, 18)
                                    .frame(height: 38)
                                    .background(p.ctaBg, in: Capsule())
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(16)
                } else if store.isSummaryGenerating {
                    VStack(spacing: 14) {
                        ProgressView()
                            .controlSize(.regular)
                        Text("正在总结课堂与公式…")
                            .font(.system(size: 14))
                            .foregroundStyle(p.textMuted)
                    }
                } else if hasMd {
                    KaTeXMarkdownWebView(
                        markdown: markdown,
                        isDark: store.settings.darkMode,
                        onCopyTex: { tex in
                            UIPasteboard.general.string = tex
                            ArcHaptics.light()
                            store.showToast("已复制公式 LaTeX")
                        }
                    )
                    .ignoresSafeArea(edges: .bottom)
                } else {
                    VStack(spacing: 16) {
                        Image(systemName: "sparkles")
                            .font(.system(size: 30))
                            .foregroundStyle(p.textMuted)
                        Text("一键提炼课堂核心脉络、公式与词汇表")
                            .font(.system(size: 14))
                            .foregroundStyle(p.textSecondary)
                        Button {
                            Task { await store.generateSummary() }
                        } label: {
                            Label("生成 AI 总结", systemImage: "sparkles")
                                .font(.system(size: 14.5, weight: .semibold))
                                .foregroundStyle(p.ctaText)
                                .padding(.horizontal, 20)
                                .frame(height: 42)
                                .background(p.ctaBg, in: Capsule())
                        }
                        .buttonStyle(.plain)
                    }
                    .padding(24)
                }
            }
            .navigationTitle("AI 总结")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button {
                        dismiss()
                    } label: {
                        Image(systemName: "xmark")
                    }
                    .accessibilityLabel("关闭")
                }

                ToolbarItemGroup(placement: .topBarTrailing) {
                    Button {
                        if store.isSummaryEditing {
                            store.isSummaryEditing = false
                        } else {
                            draftMarkdown = store.detailSession?.summaryMarkdown ?? ""
                            store.isSummaryEditing = true
                        }
                    } label: {
                        Image(systemName: store.isSummaryEditing ? "eye" : "pencil")
                    }
                    .disabled(store.isSummaryGenerating)
                    .accessibilityLabel("编辑总结与公式")

                    Button {
                        UIPasteboard.general.string = markdown
                        ArcHaptics.light()
                        store.showToast("已复制总结 Markdown")
                    } label: {
                        Image(systemName: "doc.on.doc")
                    }
                    .disabled(!hasMd || store.isSummaryGenerating)
                    .accessibilityLabel("复制 Markdown")

                    Button {
                        Task { await store.generateSummary() }
                    } label: {
                        Image(systemName: "arrow.clockwise")
                    }
                    .disabled(store.isSummaryGenerating)
                    .accessibilityLabel("重新生成")
                }
            }
        }
        .presentationDetents([.medium, .large], selection: $selectedDetent)
        .presentationDragIndicator(.visible)
    }
}

/// Offline KaTeX + GFM Markdown renderer using bundled katex.min.js / katex.min.css / markdown-math.js.
struct KaTeXMarkdownWebView: UIViewRepresentable {
    let markdown: String
    let isDark: Bool
    let onCopyTex: (String) -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(onCopyTex: onCopyTex)
    }

    func makeUIView(context: Context) -> WKWebView {
        let cfg = WKWebViewConfiguration()
        cfg.userContentController.add(context.coordinator, name: "copyTex")

        let webView = WKWebView(frame: .zero, configuration: cfg)
        webView.isOpaque = false
        webView.backgroundColor = .clear
        webView.scrollView.backgroundColor = .clear
        webView.scrollView.contentInsetAdjustmentBehavior = .automatic
        webView.navigationDelegate = context.coordinator

        context.coordinator.pendingMarkdown = markdown
        context.coordinator.pendingDark = isDark
        loadShell(into: webView)
        return webView
    }

    func updateUIView(_ webView: WKWebView, context: Context) {
        context.coordinator.onCopyTex = onCopyTex
        context.coordinator.render(webView: webView, markdown: markdown, isDark: isDark)
    }

    private func loadShell(into webView: WKWebView) {
        let katexBase = Bundle.main.resourceURL?.appendingPathComponent("katex", isDirectory: true)
            ?? Bundle.main.resourceURL

        let html = """
        <!DOCTYPE html>
        <html lang="zh-CN">
        <head>
          <meta charset="UTF-8">
          <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
          <link rel="stylesheet" href="katex.min.css">
          <script src="katex.min.js"></script>
          <script src="markdown-math.js"></script>
          <style>
            :root {
              --bg: #131314;
              --surface: #1B1C1F;
              --surface-subtle: rgba(255,255,255,0.04);
              --border: rgba(255,255,255,0.09);
              --border-strong: rgba(255,255,255,0.16);
              --text: #ECECEC;
              --text-secondary: #B4B4BD;
              --text-muted: #71717A;
              --accent: #60A5FA;
            }
            body.light {
              --bg: #FFFFFF;
              --surface: #F7F7F9;
              --surface-subtle: rgba(0,0,0,0.03);
              --border: rgba(0,0,0,0.08);
              --border-strong: rgba(0,0,0,0.14);
              --text: #171717;
              --text-secondary: #52525B;
              --text-muted: #8E8E93;
              --accent: #2563EB;
            }
            * { box-sizing: border-box; -webkit-tap-highlight-color: transparent; }
            html, body {
              margin: 0;
              padding: 0;
              background: transparent;
              color: var(--text);
              font-family: -apple-system, BlinkMacSystemFont, "SF Pro Text", "PingFang SC", sans-serif;
              font-size: 15px;
              line-height: 1.72;
              -webkit-font-smoothing: antialiased;
            }
            #prose {
              padding: 16px 18px 44px;
              word-break: break-word;
            }
            #prose > :first-child { margin-top: 0; }
            h1, h2, h3, h4 {
              color: var(--text);
              font-weight: 600;
              letter-spacing: -0.015em;
              line-height: 1.38;
              margin: 22px 0 10px;
            }
            h1 { font-size: 18px; }
            h2 { font-size: 16px; padding-bottom: 6px; border-bottom: 1px solid var(--border); }
            h3 { font-size: 15px; }
            p { margin: 8px 0 12px; color: var(--text-secondary); }
            strong { color: var(--text); font-weight: 600; }
            ul, ol { margin: 8px 0 14px; padding-left: 20px; color: var(--text-secondary); }
            li { margin: 6px 0; }
            hr { border: none; border-top: 1px solid var(--border); margin: 16px 0; }
            blockquote {
              margin: 12px 0 14px;
              padding: 6px 0 6px 13px;
              border-left: 2.5px solid var(--accent);
              color: var(--text-secondary);
            }
            code {
              font-family: "SF Mono", ui-monospace, Menlo, monospace;
              font-size: 13px;
              padding: 1px 6px;
              border-radius: 6px;
              background: var(--surface-subtle);
              color: var(--text);
            }
            pre.md-code, pre.math-fallback {
              margin: 12px 0 14px;
              padding: 12px 14px;
              border-radius: 12px;
              background: var(--surface);
              border: 1px solid var(--border);
              overflow-x: auto;
              font-size: 12.5px;
              line-height: 1.55;
            }
            pre.md-code code { background: transparent; padding: 0; }
            .math-block {
              margin: 14px 0 16px;
              padding: 13px 14px;
              border-radius: 14px;
              background: var(--surface);
              border: 1px solid var(--border);
              overflow-x: auto;
              text-align: center;
              -webkit-overflow-scrolling: touch;
            }
            .math-block:active { border-color: var(--accent); }
            .math-block .katex-display { margin: 0; }
            .katex { font-size: 0.96em; color: var(--text); }
            .md-table-wrap {
              margin: 14px 0 16px;
              overflow-x: auto;
              border: 1px solid var(--border);
              border-radius: 12px;
              background: var(--surface);
              -webkit-overflow-scrolling: touch;
            }
            table { width: 100%; border-collapse: collapse; font-size: 13.5px; line-height: 1.5; }
            th, td { padding: 9px 11px; text-align: left; border-bottom: 1px solid var(--border); vertical-align: top; }
            th { font-weight: 600; color: var(--text); background: var(--surface-subtle); white-space: nowrap; }
            td { color: var(--text-secondary); }
            tr:last-child td { border-bottom: none; }
          </style>
        </head>
        <body>
          <article id="prose"></article>
          <script>
            window.applyArcFlowSummary = function(md, isDark) {
              document.body.classList.toggle('light', !isDark);
              var el = document.getElementById('prose');
              if (typeof window.renderMarkdownWithMath === 'function') {
                el.innerHTML = window.renderMarkdownWithMath(md || '');
              } else {
                el.textContent = md || '';
              }
              el.querySelectorAll('.math-block').forEach(function(block) {
                block.addEventListener('click', function() {
                  var tex = block.getAttribute('data-tex') || '';
                  if (tex && window.webkit && window.webkit.messageHandlers && window.webkit.messageHandlers.copyTex) {
                    window.webkit.messageHandlers.copyTex.postMessage(tex);
                  }
                });
              });
            };
          </script>
        </body>
        </html>
        """
        webView.loadHTMLString(html, baseURL: katexBase)
    }

    final class Coordinator: NSObject, WKNavigationDelegate, WKScriptMessageHandler {
        var onCopyTex: (String) -> Void
        var isLoaded = false
        var pendingMarkdown = ""
        var pendingDark = true
        var lastRenderedMarkdown = ""
        var lastRenderedDark: Bool? = nil

        init(onCopyTex: @escaping (String) -> Void) {
            self.onCopyTex = onCopyTex
        }

        func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
            isLoaded = true
            render(webView: webView, markdown: pendingMarkdown, isDark: pendingDark, force: true)
        }

        func render(webView: WKWebView, markdown: String, isDark: Bool, force: Bool = false) {
            pendingMarkdown = markdown
            pendingDark = isDark
            guard isLoaded else { return }
            if !force && markdown == lastRenderedMarkdown && lastRenderedDark == isDark { return }
            lastRenderedMarkdown = markdown
            lastRenderedDark = isDark
            guard let jsonData = try? JSONSerialization.data(withJSONObject: [markdown]),
                  let jsonArr = String(data: jsonData, encoding: .utf8)
            else { return }
            let js = "window.applyArcFlowSummary((\(jsonArr))[0], \(isDark ? "true" : "false"));"
            webView.evaluateJavaScript(js, completionHandler: nil)
        }

        func userContentController(_ userContentController: WKUserContentController, didReceive message: WKScriptMessage) {
            if message.name == "copyTex", let tex = message.body as? String {
                DispatchQueue.main.async {
                    self.onCopyTex(tex)
                }
            }
        }
    }
}
