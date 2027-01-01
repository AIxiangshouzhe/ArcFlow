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

    static func dismantleUIView(_ uiView: WKWebView, coordinator: Coordinator) {
        uiView.configuration.userContentController.removeScriptMessageHandler(forName: "copyTex")
        uiView.navigationDelegate = nil
        uiView.stopLoading()
    }

    private func loadShell(into webView: WKWebView) {
        if let katexBase = Bundle.main.resourceURL?.appendingPathComponent("katex", isDirectory: true) {
            let htmlURL = katexBase.appendingPathComponent("summary.html")
            if FileManager.default.fileExists(atPath: htmlURL.path) {
                webView.loadFileURL(htmlURL, allowingReadAccessTo: katexBase)
                return
            }
        }
        let katexBase = Bundle.main.resourceURL?.appendingPathComponent("katex", isDirectory: true)
            ?? Bundle.main.resourceURL
        let bodyClass = isDark ? "" : "light"
        let html = "<!DOCTYPE html><html><body class=\"\(bodyClass)\"><article id=\"prose\"></article></body></html>"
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

        func webView(_ webView: WKWebView, decidePolicyFor navigationAction: WKNavigationAction, decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
            if let url = navigationAction.request.url, url.isFileURL || url.absoluteString == "about:blank" {
                decisionHandler(.allow)
            } else {
                decisionHandler(.cancel)
            }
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
