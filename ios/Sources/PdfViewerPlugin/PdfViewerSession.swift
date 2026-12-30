import Foundation
import Capacitor
import PDFKit
import UIKit
import WebKit

struct PdfLayoutCss {
    var x: CGFloat?
    var y: CGFloat?
    var width: CGFloat?
    var height: CGFloat?

    static func positiveDimension(_ value: CGFloat?) -> CGFloat? {
        guard let value, value > 0 else { return nil }
        return value
    }
}

struct PdfOpenRequest {
    let document: PDFDocument
    let mode: String
    let elementId: String?
    let page: Int
    let scrollMode: String
    let nativeUi: Bool
    let layout: PdfLayoutCss
    let backgroundColorHex: String?
}

final class PdfViewerSession: NSObject, PDFViewDelegate {
    private weak var plugin: CAPPlugin?
    private weak var webView: WKWebView?
    private weak var hostController: UIViewController?

    private var pdfView: PDFView?
    private var containerView: UIView?
    private var fullscreenController: UIViewController?
    private var pageObserver: NSObjectProtocol?
    private var scaleObserver: NSObjectProtocol?
    private var pendingZoomEmit: DispatchWorkItem?
    private var baseScale: CGFloat = 1.0
    private var isInline = false
    private var isUnderWebView = false
    private var layout = PdfLayoutCss()
  private var webViewBackgroundColor: UIColor?
  private var webViewScrollBackgroundColor: UIColor?
  private var webViewSuperviewBackgroundColor: UIColor?
  private var webViewWasOpaque = true
  private var isHiddenLayer = false
  private var touchRouter: PdfWebViewTouchRouter?
    private var customBackgroundColor: UIColor?
    private weak var closeButton: UIButton?
    /// Watches the WebView's host so an inline viewer follows its element after a rotation or fold.
    private var webViewSizeObserver: PdfSizeTrackingView?
    private var inlineElementId: String?
    private var remeasureWork: [DispatchWorkItem] = []
    private var resizeAnchor: (page: PDFPage, point: CGPoint)?
    private var resizeRelativeScale: CGFloat?
    /// True between a viewer resize and the deferred refit, so PDFKit's own re-scaling is not reported as a
    /// user zoom (the relative zoom level is unchanged by a rotation or fold).
    private var isResizing = false
    /// Only the latest queued restore runs; earlier ones from the same burst of layout passes are dropped.
    private var resizeRestoreGeneration = 0
    /// Also watches the WebView itself, which can resize inside an unchanged parent.
    private var webViewOwnSizeObserver: PdfSizeTrackingView?

    init(plugin: CAPPlugin, webView: WKWebView?, hostController: UIViewController?) {
        self.plugin = plugin
        self.webView = webView
        self.hostController = hostController
    }

    func present(request: PdfOpenRequest, call: CAPPluginCall) {
        dismiss(emitClose: false)

        let view = PDFView()
        view.autoScales = true
        view.displayDirection = .vertical
        view.displayMode = request.scrollMode == "single" ? .singlePage : .singlePageContinuous
        view.usePageViewController(request.scrollMode == "single", withViewOptions: nil)
        view.document = request.document
        view.delegate = self
        if let parsed = PdfViewer.color(fromHex: request.backgroundColorHex) {
            customBackgroundColor = parsed
            view.backgroundColor = parsed
        } else {
            customBackgroundColor = nil
            view.backgroundColor = request.mode == "underWebView" ? .clear : .systemBackground
        }

        let index = PdfViewer.pageIndex(fromOneBased: request.page, pageCount: request.document.pageCount)
        if let target = request.document.page(at: index) {
            view.go(to: target)
        }

        let host = makeResizeHost(for: view)

        pdfView = view
        isInline = request.mode == "inline"
        isUnderWebView = request.mode == "underWebView"
        layout = request.layout
        observePageChanges(view)
        observeZoomChanges(view)

        if request.mode == "inline" {
            guard let elementId = request.elementId else {
                dismiss(emitClose: false)
                call.reject(PdfViewerError.missingElementId.localizedDescription)
                return
            }
            measureElement(elementId) { [weak self] rect in
                guard let self else { return }
                guard let rect else {
                    // Drop the viewer that was never attached, unless a newer open() already replaced it.
                    if self.pdfView === view {
                        self.dismiss(emitClose: false)
                    }
                    let message = PdfViewerError.elementNotFound.localizedDescription
                    self.plugin?.notifyListeners("error", data: ["message": message])
                    call.reject(message)
                    return
                }
                self.attachInline(host: host, rect: rect, elementId: elementId)
                self.finishOpen(call: call, document: request.document, pdfView: view)
            }
        } else if isUnderWebView {
            attachUnderWebView(host: host)
            finishOpen(call: call, document: request.document, pdfView: view)
        } else {
            attachFullscreen(host: host, showNativeUi: request.nativeUi)
            finishOpen(call: call, document: request.document, pdfView: view)
        }
    }

    func setBackgroundColor(_ hex: String, call: CAPPluginCall) {
        guard let pdfView else {
            call.reject("No PDF is open")
            return
        }
        guard let color = PdfViewer.color(fromHex: hex) else {
            call.reject("Invalid color; expected #RRGGBB or #AARRGGBB")
            return
        }
        customBackgroundColor = color
        if let controller = fullscreenController {
            controller.view.backgroundColor = color
        }
        if let closeButton {
            PdfCloseButtonStyle.apply(to: closeButton)
        }
        applyPdfRegionBackground(to: pdfView)
        call.resolve()
    }

    /// Paint the custom color on one layer only. In fullscreen the shell view already shows it behind the PDF view, so a
    /// translucent color on both would composite twice in the page margins; the PDF view stays clear there instead.
    private func applyPdfRegionBackground(to pdfView: PDFView) {
        guard let color = customBackgroundColor else { return }
        var alpha: CGFloat = 1
        color.getRed(nil, green: nil, blue: nil, alpha: &alpha)
        pdfView.backgroundColor = fullscreenController != nil && alpha < 1 ? .clear : color
    }

    func getViewerBackgroundColor(call: CAPPluginCall) {
        guard let pdfView else {
            call.reject("No PDF is open")
            return
        }
        // Report the color the plugin applied (the PDF view may be clear while the fullscreen shell paints it), and
        // resolve dynamic defaults such as .systemBackground with the view's own traits, not the ambient ones.
        let color = (customBackgroundColor ?? pdfView.backgroundColor ?? .clear)
            .resolvedColor(with: pdfView.traitCollection)
        let hex = PdfViewer.hexString(from: color)
        call.resolve(["color": hex])
    }

    func goToPage(_ pageNumber: Int, call: CAPPluginCall) {
        guard let pdfView, let document = pdfView.document else {
            call.reject("No PDF is open")
            return
        }
        let index = PdfViewer.pageIndex(fromOneBased: pageNumber, pageCount: document.pageCount)
        guard let page = document.page(at: index) else {
            call.reject("Invalid page")
            return
        }
        pdfView.go(to: page)
        retargetPendingResize(to: page)
        call.resolve()
    }

    func nextPage(call: CAPPluginCall) {
        guard let pdfView else {
            call.reject("No PDF is open")
            return
        }
        if pdfView.canGoToNextPage {
            pdfView.goToNextPage(nil)
            // Only a real navigation replaces the reading position a pending resize will restore.
            retargetPendingResize(to: pdfView.currentPage)
        }
        call.resolve()
    }

    func previousPage(call: CAPPluginCall) {
        guard let pdfView else {
            call.reject("No PDF is open")
            return
        }
        if pdfView.canGoToPreviousPage {
            pdfView.goToPreviousPage(nil)
            retargetPendingResize(to: pdfView.currentPage)
        }
        call.resolve()
    }

    func setZoom(_ scale: CGFloat, call: CAPPluginCall) {
        guard let pdfView else {
            call.reject("No PDF is open")
            return
        }
        let previousScale = pdfView.scaleFactor
        pdfView.autoScales = false
        pdfView.scaleFactor = PdfViewer.appliedScale(relativeZoom: scale, baseScale: baseScale)
        // The zoom actually applied (clamped by us and by PDFKit), relative to the fit scale.
        let appliedRelative = PdfViewer.relativeZoom(scaleFactor: pdfView.scaleFactor, baseScale: baseScale)
        if isResizing {
            // A resize restore is pending: refit to this zoom level, not the one captured before the resize.
            resizeRelativeScale = appliedRelative
            // Scale notifications are muted until the restore, so report the applied zoom directly.
            scheduleZoomEmit(relativeScale: appliedRelative)
        } else if pdfView.scaleFactor == previousScale {
            emitZoom(relativeScale: appliedRelative)
        }
        call.resolve()
    }

    func getPageCount(call: CAPPluginCall) {
        guard let document = pdfView?.document else {
            call.reject("No PDF is open")
            return
        }
        call.resolve(["pageCount": document.pageCount])
    }

    func getCurrentPage(call: CAPPluginCall) {
        guard let pdfView, let document = pdfView.document else {
            call.reject("No PDF is open")
            return
        }
        let page: Int
        if let currentPage = pdfView.currentPage {
            page = PdfViewer.oneBasedPage(
                fromIndex: document.index(for: currentPage),
                pageCount: document.pageCount
            )
        } else {
            page = 1
        }
        call.resolve(["page": page])
    }

    func hide(call: CAPPluginCall) {
        guard containerView != nil else {
            call.reject("No PDF is open")
            return
        }
        guard isUnderWebView || isInline else {
            call.reject("hide is only supported in underWebView or inline mode")
            return
        }
        isHiddenLayer = true
        containerView?.isHidden = true
        touchRouter?.setRoutingEnabled(false)
        call.resolve()
    }

    func show(call: CAPPluginCall) {
        guard containerView != nil else {
            call.reject("No PDF is open")
            return
        }
        guard isUnderWebView || isInline else {
            call.reject("show is only supported in underWebView or inline mode")
            return
        }
        isHiddenLayer = false
        containerView?.isHidden = false
        touchRouter?.setRoutingEnabled(true)
        touchRouter?.refreshOverlayRegions()
        call.resolve()
    }

    func updateLayout(_ layout: PdfLayoutCss, call: CAPPluginCall) {
        guard isUnderWebView, let containerView else {
            call.reject("updateLayout is only supported in underWebView / toBack mode")
            return
        }
        self.layout = layout
        applyUnderWebViewFrame(to: containerView)
        touchRouter?.refreshOverlayRegions()
        call.resolve()
    }

    func dismiss(emitClose: Bool) {
        if let pageObserver {
            NotificationCenter.default.removeObserver(pageObserver)
            self.pageObserver = nil
        }
        if let scaleObserver {
            NotificationCenter.default.removeObserver(scaleObserver)
            self.scaleObserver = nil
        }
        cancelPendingZoomEmit()
        removeWebViewSizeObserver()
        resizeAnchor = nil
        resizeRelativeScale = nil
        isResizing = false
        resizeRestoreGeneration += 1
        pdfView?.delegate = nil
        pdfView?.document = nil
        pdfView?.removeFromSuperview()
        pdfView = nil

        if let fullscreenController {
            fullscreenController.dismiss(animated: true)
            self.fullscreenController = nil
        }
        if isUnderWebView {
            touchRouter?.uninstall()
            touchRouter = nil
            restoreWebViewVisualState()
        }
        if isInline || isUnderWebView {
            containerView?.removeFromSuperview()
        }
        containerView = nil
        isInline = false
        isUnderWebView = false
        isHiddenLayer = false
        customBackgroundColor = nil

        if emitClose {
            plugin?.notifyListeners("close", data: [:])
        }
    }

    func pdfViewWillClick(onLink sender: PDFView, with url: URL) {
        plugin?.notifyListeners("linkTap", data: ["url": url.absoluteString])
    }

    private func finishOpen(call: CAPPluginCall, document: PDFDocument, pdfView: PDFView) {
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.05) { [weak self] in
            guard let self else { return }
            self.baseScale = max(pdfView.scaleFactorForSizeToFit, 0.01)
            let current: Int
            if let currentPage = pdfView.currentPage {
                current = PdfViewer.oneBasedPage(
                    fromIndex: document.index(for: currentPage),
                    pageCount: document.pageCount
                )
            } else {
                current = 1
            }
            let payload: [String: Any] = [
                "pageCount": document.pageCount,
                "page": current
            ]
            self.plugin?.notifyListeners("load", data: payload)
            // Drop a scale change queued by PDFKit's initial fit: it was measured before baseScale existed.
            self.cancelPendingZoomEmit()
            self.emitZoom(relativeScale: pdfView.scaleFactor / max(self.baseScale, 0.01))
            call.resolve(payload)
        }
    }

    private func attachFullscreen(host: PdfSizeTrackingView, showNativeUi: Bool) {
        guard let hostController else { return }
        let controller = PdfFullscreenViewController()
        controller.view.backgroundColor = customBackgroundColor ?? .systemBackground
        host.translatesAutoresizingMaskIntoConstraints = false
        controller.view.addSubview(host)

        var topAnchor = controller.view.safeAreaLayoutGuide.topAnchor
        if showNativeUi {
            controller.onEscape = { [weak self] in self?.dismiss(emitClose: true) }
            let closeButton = UIButton(type: .system)
            closeButton.setTitle("Close", for: .normal)
            closeButton.accessibilityLabel = "Close PDF viewer"
            closeButton.titleLabel?.font = UIFont.preferredFont(forTextStyle: .body)
            closeButton.titleLabel?.adjustsFontForContentSizeCategory = true
            closeButton.addTarget(self, action: #selector(closeTapped), for: .touchUpInside)
            if customBackgroundColor != nil {
                PdfCloseButtonStyle.apply(to: closeButton)
            }
            self.closeButton = closeButton
            closeButton.translatesAutoresizingMaskIntoConstraints = false
            controller.view.addSubview(closeButton)
            let safeArea = controller.view.safeAreaLayoutGuide
            NSLayoutConstraint.activate([
                closeButton.topAnchor.constraint(equalTo: safeArea.topAnchor, constant: 2),
                // Follow the safe area horizontally too so the button clears the notch / rounded corners in landscape.
                closeButton.trailingAnchor.constraint(equalTo: safeArea.trailingAnchor, constant: -16),
                // 44pt minimum hit target (HIG).
                closeButton.heightAnchor.constraint(greaterThanOrEqualToConstant: 44),
                closeButton.widthAnchor.constraint(greaterThanOrEqualToConstant: 44),
            ])
            topAnchor = closeButton.bottomAnchor
        }

        // Keep the pages inside the horizontal safe area: on a landscape iPhone the notch, and on a foldable
        // the side status column (e.g. the iPhone Duo cover screen), would otherwise cover the page edge.
        // The bottom stays edge to edge so the document scrolls under the home indicator.
        let safeArea = controller.view.safeAreaLayoutGuide
        NSLayoutConstraint.activate([
            host.topAnchor.constraint(equalTo: topAnchor, constant: showNativeUi ? 2 : 0),
            host.leadingAnchor.constraint(equalTo: safeArea.leadingAnchor),
            host.trailingAnchor.constraint(equalTo: safeArea.trailingAnchor),
            host.bottomAnchor.constraint(equalTo: controller.view.bottomAnchor),
        ])

        controller.modalPresentationStyle = .fullScreen
        hostController.present(controller, animated: true)
        fullscreenController = controller
        if let pdfView {
            applyPdfRegionBackground(to: pdfView)
        }
        containerView = controller.view
    }

    private func attachInline(host container: PdfSizeTrackingView, rect: CGRect, elementId: String) {
        guard let webView else { return }
        container.frame = rect
        webView.superview?.addSubview(container)
        containerView = container
        installWebViewSizeObserver()
        inlineElementId = elementId
    }

    private func attachUnderWebView(host container: PdfSizeTrackingView) {
        guard let webView else { return }
        if let superview = webView.superview {
            superview.insertSubview(container, belowSubview: webView)
        } else {
            webView.addSubview(container)
            webView.sendSubviewToBack(container)
        }
        containerView = container
        applyUnderWebViewFrame(to: container)
        makeWebViewTransparent()
        let router = PdfWebViewTouchRouter()
        router.install(webView: webView, pdfTarget: container)
        touchRouter = router
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) { [weak self] in
            self?.touchRouter?.refreshOverlayRegions()
        }
        container.isHidden = isHiddenLayer
    }

    private func applyUnderWebViewFrame(to container: UIView) {
        guard let webView else { return }
        let explicitWidth = PdfLayoutCss.positiveDimension(layout.width)
        let explicitHeight = PdfLayoutCss.positiveDimension(layout.height)
        var autoresizingMask: UIView.AutoresizingMask = []
        if explicitWidth == nil {
            autoresizingMask.insert(.flexibleWidth)
        }
        if explicitHeight == nil {
            autoresizingMask.insert(.flexibleHeight)
        }
        container.autoresizingMask = autoresizingMask
        let bounds = webView.bounds
        let x = layout.x ?? 0
        let y = layout.y ?? 0
        let width = explicitWidth ?? bounds.width
        let height = explicitHeight ?? bounds.height
        let rect = CGRect(x: x, y: y, width: width, height: height)
        if container.superview === webView {
            container.frame = rect
        } else {
            container.frame = webView.convert(rect, to: container.superview)
        }
    }

    private func makeWebViewTransparent() {
        guard let webView else { return }
        if webViewBackgroundColor == nil {
            webViewWasOpaque = webView.isOpaque
            webViewBackgroundColor = webView.backgroundColor
            webViewScrollBackgroundColor = webView.scrollView.backgroundColor
            webViewSuperviewBackgroundColor = webView.superview?.backgroundColor
        }
        webView.isOpaque = false
        webView.backgroundColor = .clear
        webView.scrollView.backgroundColor = .clear
        webView.superview?.backgroundColor = .clear
    }

    private func restoreWebViewVisualState() {
        guard let webView else { return }
        webView.isOpaque = webViewWasOpaque
        if let saved = webViewBackgroundColor {
            webView.backgroundColor = saved
        } else {
            webView.backgroundColor = .white
        }
        if let savedScroll = webViewScrollBackgroundColor {
            webView.scrollView.backgroundColor = savedScroll
        }
        if let savedSuper = webViewSuperviewBackgroundColor {
            webView.superview?.backgroundColor = savedSuper
        }
        webViewBackgroundColor = nil
        webViewScrollBackgroundColor = nil
        webViewSuperviewBackgroundColor = nil
        webViewWasOpaque = true
    }

    /// Wraps the PDFView in a container that keeps the visible page (and any `setZoom` level) when the viewer
    /// is resized by a rotation, a fold / unfold, or a window resize. PDFKit refits the page width on its
    /// own while `autoScales` is on, but it neither keeps the reading position reliably nor refits after
    /// `setZoom` turned `autoScales` off.
    private func makeResizeHost(for view: PDFView) -> PdfSizeTrackingView {
        let host = PdfSizeTrackingView(frame: .zero)
        host.clipsToBounds = true
        host.backgroundColor = .clear
        view.frame = host.bounds
        view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        host.addSubview(view)
        host.willResize = { [weak self, weak view] _, _ in
            guard let self, let view, view === self.pdfView else { return }
            // Keep the first anchor if several layout passes happen before the deferred restore runs.
            // New scale notifications are PDFKit refitting, not the user: suppress them until the restore.
            // A zoomChange already queued by setZoom is left alone and still delivered.
            self.isResizing = true
            if self.resizeAnchor == nil {
                self.resizeAnchor = Self.topLeftAnchor(of: view)
                self.resizeRelativeScale = view.autoScales ? nil : view.scaleFactor / max(self.baseScale, 0.01)
            }
        }
        host.didResize = { [weak self, weak view] _, _ in
            guard let self else { return }
            self.resizeRestoreGeneration += 1
            let generation = self.resizeRestoreGeneration
            // PDFView lays out its own scroll view after this pass, so restore on the next run loop turn.
            DispatchQueue.main.async { [weak self, weak view] in
                guard let self, let view, generation == self.resizeRestoreGeneration, view === self.pdfView else {
                    return
                }
                self.restoreAfterResize(view)
            }
        }
        return host
    }

    private func restoreAfterResize(_ view: PDFView) {
        let anchor = resizeAnchor
        let relativeScale = resizeRelativeScale
        resizeAnchor = nil
        resizeRelativeScale = nil
        defer {
            isResizing = false
        }
        view.layoutIfNeeded()
        let fit = view.scaleFactorForSizeToFit
        if fit > 0 {
            baseScale = fit
        }
        if let relativeScale {
            view.scaleFactor = max(0.1, baseScale * relativeScale)
        } else if fit > 0 {
            // PDFKit does not always refit after several quick resizes (an inline element following a fold
            // reflow), so apply the new fit explicitly and keep auto scaling on.
            view.scaleFactor = fit
            view.autoScales = true
        }
        if let anchor {
            // A fresh destination (no zoom) so `go(to:)` keeps the scale chosen above.
            view.go(to: PDFDestination(page: anchor.page, at: anchor.point))
        }
    }

    /// A page command accepted while a resize restore is pending wins over the position captured before it.
    private func retargetPendingResize(to page: PDFPage?) {
        guard isResizing, let page, let view = pdfView else { return }
        let bounds = page.bounds(for: view.displayBox)
        resizeAnchor = (page, CGPoint(x: bounds.minX, y: bounds.maxY))
    }

    /// The page under the viewer's top-left corner and that corner in page space.
    private static func topLeftAnchor(of view: PDFView) -> (page: PDFPage, point: CGPoint)? {
        let corner = CGPoint(x: view.bounds.minX, y: view.bounds.minY)
        guard let page = view.page(for: corner, nearest: true) else { return nil }
        return (page, view.convert(corner, to: page))
    }

    private func installWebViewSizeObserver() {
        removeWebViewSizeObserver()
        guard let superview = webView?.superview else { return }
        let observer = PdfSizeTrackingView(frame: superview.bounds)
        observer.isUserInteractionEnabled = false
        observer.backgroundColor = .clear
        observer.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        observer.accessibilityElementsHidden = true
        observer.didResize = { [weak self] _, _ in
            self?.scheduleInlineRemeasure()
        }
        superview.insertSubview(observer, at: 0)
        webViewSizeObserver = observer

        if let webView {
            let ownObserver = PdfSizeTrackingView(frame: webView.bounds)
            ownObserver.isUserInteractionEnabled = false
            ownObserver.backgroundColor = .clear
            ownObserver.autoresizingMask = [.flexibleWidth, .flexibleHeight]
            ownObserver.accessibilityElementsHidden = true
            ownObserver.didResize = { [weak self] _, _ in
                self?.scheduleInlineRemeasure()
            }
            webView.insertSubview(ownObserver, at: 0)
            webViewOwnSizeObserver = ownObserver
        }
    }

    private func removeWebViewSizeObserver() {
        remeasureWork.forEach { $0.cancel() }
        remeasureWork.removeAll()
        webViewSizeObserver?.removeFromSuperview()
        webViewSizeObserver = nil
        webViewOwnSizeObserver?.removeFromSuperview()
        webViewOwnSizeObserver = nil
        inlineElementId = nil
    }

    /// The page reflows asynchronously after the WebView resizes, so measure the element once the new CSS
    /// layout is likely done and once more as a safety net for slower reflows.
    private func scheduleInlineRemeasure() {
        remeasureWork.forEach { $0.cancel() }
        remeasureWork.removeAll()
        for delay in [0.12, 0.45] {
            let work = DispatchWorkItem { [weak self] in
                self?.remeasureInline()
            }
            remeasureWork.append(work)
            DispatchQueue.main.asyncAfter(deadline: .now() + delay, execute: work)
        }
    }

    private func remeasureInline() {
        guard isInline, let elementId = inlineElementId, let container = containerView else { return }
        measureElement(elementId) { [weak self, weak container] rect in
            guard let self, let container, container === self.containerView, let rect else { return }
            if container.frame != rect {
                container.frame = rect
            }
        }
    }

    private func measureElement(_ elementId: String, completion: @escaping (CGRect?) -> Void) {
        guard let webView else {
            completion(nil)
            return
        }
        let escaped = elementId
            .replacingOccurrences(of: "\\", with: "\\\\")
            .replacingOccurrences(of: "'", with: "\\'")
        let script = """
        (function(){
          var el = document.getElementById('\(escaped)');
          if (!el) return null;
          var r = el.getBoundingClientRect();
          return {x:r.left,y:r.top,width:r.width,height:r.height};
        })();
        """
        webView.evaluateJavaScript(script) { result, _ in
            guard let dict = result as? [String: Any],
                  let originX = Self.cssNumber(dict["x"]),
                  let originY = Self.cssNumber(dict["y"]),
                  let width = Self.cssNumber(dict["width"]),
                  let height = Self.cssNumber(dict["height"])
            else {
                completion(nil)
                return
            }
            let cssRect = CGRect(x: originX, y: originY, width: width, height: height)
            let converted = webView.convert(cssRect, to: webView.superview)
            completion(converted)
        }
    }

    private static func cssNumber(_ value: Any?) -> CGFloat? {
        if let number = value as? CGFloat {
            return number
        }
        if let number = value as? Double {
            return CGFloat(number)
        }
        if let number = value as? NSNumber {
            return CGFloat(truncating: number)
        }
        return nil
    }

    private func observePageChanges(_ pdfView: PDFView) {
        if let pageObserver {
            NotificationCenter.default.removeObserver(pageObserver)
        }
        pageObserver = NotificationCenter.default.addObserver(
            forName: .PDFViewPageChanged,
            object: pdfView,
            queue: .main
        ) { [weak self] _ in
            guard let self,
                  let document = pdfView.document,
                  let currentPage = pdfView.currentPage else { return }
            let page = PdfViewer.oneBasedPage(
                fromIndex: document.index(for: currentPage),
                pageCount: document.pageCount
            )
            self.plugin?.notifyListeners("pageChange", data: [
                "page": page,
                "pageCount": document.pageCount
            ])
        }
    }

    private func observeZoomChanges(_ pdfView: PDFView) {
        if let scaleObserver {
            NotificationCenter.default.removeObserver(scaleObserver)
        }
        cancelPendingZoomEmit()
        scaleObserver = NotificationCenter.default.addObserver(
            forName: .PDFViewScaleChanged,
            object: pdfView,
            queue: .main
        ) { [weak self] _ in
            guard let self, !pdfView.autoScales, !self.isResizing else { return }
            let relative = pdfView.scaleFactor / max(self.baseScale, 0.01)
            self.scheduleZoomEmit(relativeScale: relative)
        }
    }

    private func scheduleZoomEmit(relativeScale: CGFloat) {
        pendingZoomEmit?.cancel()
        let work = DispatchWorkItem { [weak self] in
            self?.pendingZoomEmit = nil
            self?.emitZoom(relativeScale: relativeScale)
        }
        pendingZoomEmit = work
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.08, execute: work)
    }

    private func cancelPendingZoomEmit() {
        pendingZoomEmit?.cancel()
        pendingZoomEmit = nil
    }

    private func emitZoom(relativeScale: CGFloat) {
        plugin?.notifyListeners("zoomChange", data: [
            "scale": Double(relativeScale)
        ])
    }

    @objc private func closeTapped() {
        dismiss(emitClose: true)
    }
}

/// Fullscreen host that maps the VoiceOver escape gesture (two-finger scrub) and a hardware-keyboard Esc
/// to the viewer's close action when native UI is shown.
final class PdfFullscreenViewController: UIViewController {
    var onEscape: (() -> Void)?

    override var canBecomeFirstResponder: Bool {
        onEscape != nil
    }

    override var keyCommands: [UIKeyCommand]? {
        guard onEscape != nil else { return nil }
        let command = UIKeyCommand(input: UIKeyCommand.inputEscape, modifierFlags: [], action: #selector(handleEscape))
        command.discoverabilityTitle = "Close"
        return [command]
    }

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        if onEscape != nil {
            becomeFirstResponder()
        }
    }

    override func accessibilityPerformEscape() -> Bool {
        guard let onEscape else { return false }
        onEscape()
        return true
    }

    @objc private func handleEscape() {
        onEscape?()
    }
}
