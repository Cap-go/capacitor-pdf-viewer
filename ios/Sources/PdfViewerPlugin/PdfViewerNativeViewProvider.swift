import Foundation
import PDFKit
import UIKit

#if canImport(CapgoNativeSurfaceCore)
import CapgoNativeSurfaceCore
#elseif canImport(CapgoCapacitorNativeSurface)
import CapgoCapacitorNativeSurface
#endif

#if canImport(CapgoNativeSurfaceCore) || canImport(CapgoCapacitorNativeSurface)

/// Mode B NativeViewProvider (`pdf-viewer-view`) for same-layer / overlay / underlay
/// hosting of a genuine `PDFView` via `@capgo/capacitor-native-surface`.
public final class PdfViewerNativeViewProvider: NativeViewProvider {
    public static let shared = PdfViewerNativeViewProvider()

    public let viewType = "pdf-viewer-view"
    @MainActor private var activeViews: [String: PDFView] = [:]
    /// Loads still running, compared by identity so a load started for a destroyed view cannot match a remount
    /// of the same `surfaceId`.
    @MainActor private(set) var activeLoads: [String: PdfLoadCancellation] = [:]
    /// Concurrent so a slow download for one surface does not hold back the others.
    private let loadQueue = DispatchQueue(
        label: "capgo.pdfviewer.nativeview.load",
        qos: .userInitiated,
        attributes: .concurrent
    )

    private init() {}

    @MainActor
    public func createView(surfaceId: String, options: [String: String]) -> UIView {
        let pdfView = PdfRelativeZoomView(frame: .zero)
        pdfView.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        pdfView.autoScales = true
        pdfView.displayDirection = .vertical
        let scrollMode = options["scrollMode"] ?? "continuous"
        pdfView.displayMode = scrollMode == "single" ? .singlePage : .singlePageContinuous
        pdfView.usePageViewController(scrollMode == "single", withViewOptions: nil)
        pdfView.backgroundColor = .systemBackground

        activeViews[surfaceId] = pdfView
        activeLoads.removeValue(forKey: surfaceId)?.cancel()
        if let source = options["source"], !source.isEmpty {
            load(surfaceId: surfaceId, options: options)
        }
        return pdfView
    }

    @MainActor
    public func destroyView(surfaceId: String, view: UIView) {
        if activeViews[surfaceId] === view {
            activeLoads.removeValue(forKey: surfaceId)?.cancel()
            activeViews.removeValue(forKey: surfaceId)
        }
        if let pdfView = view as? PDFView {
            pdfView.document = nil
        }
    }

    @MainActor
    public func pdfView(for surfaceId: String) -> PDFView? {
        activeViews[surfaceId]
    }

    @MainActor
    public func load(surfaceId: String, options: [String: String]) {
        guard let source = options["source"], !source.isEmpty, activeViews[surfaceId] != nil else { return }
        let sourceType = PdfViewer.inferSourceType(source: source, sourceType: options["sourceType"])
        let headers = PdfViewerSurfaceProducer.parseHeaders(options["headers"])
        let password = options["password"]
        let requestedPage = options["page"].flatMap(Int.init) ?? 1
        let requestedZoom = (options["zoom"] ?? options["scale"]).flatMap(Double.init)

        let load = PdfLoadCancellation()
        activeLoads.updateValue(load, forKey: surfaceId)?.cancel()

        loadQueue.async { [weak self] in
            let loaded = try? PdfViewer.loadDocument(
                source: source,
                sourceType: sourceType,
                headers: headers,
                password: password,
                cancellation: load
            )
            Task { @MainActor [weak self] in
                guard let self,
                      self.activeLoads[surfaceId] === load,
                      let pdfView = self.activeViews[surfaceId] else {
                    return
                }
                self.activeLoads.removeValue(forKey: surfaceId)
                guard let document = loaded else { return }
                pdfView.document = document
                let index = PdfViewer.pageIndex(fromOneBased: requestedPage, pageCount: document.pageCount)
                if let target = document.page(at: index) {
                    pdfView.go(to: target)
                }
                if let requestedZoom, requestedZoom.isFinite, requestedZoom > 0,
                   let zoomView = pdfView as? PdfRelativeZoomView {
                    // Applied once the view has a size; a hidden or unsized element would get a bogus fit scale.
                    zoomView.pendingRelativeZoom = CGFloat(requestedZoom)
                    zoomView.setNeedsLayout()
                    zoomView.layoutIfNeeded()
                }
            }
        }
    }
}

/// `PDFView` that keeps a `zoom` relative to the fit scale. PDFKit stops refitting once `autoScales` is off,
/// so the scale is reapplied against the new fit whenever the element is resized (rotation, fold, CSS).
final class PdfRelativeZoomView: PDFView {
    /// Zoom relative to the fit scale, waiting for a laid-out view with a document.
    var pendingRelativeZoom: CGFloat?
    private var fitScale: CGFloat = 0
    private var lastSize: CGSize = .zero

    override func layoutSubviews() {
        let oldSize = lastSize
        super.layoutSubviews()
        let newSize = bounds.size
        guard newSize.width > 0, newSize.height > 0 else { return }
        // Zero sizes (hidden or collapsed) are skipped so the next real size compares against the last real one.
        lastSize = newSize
        guard document != nil else { return }
        let fit = scaleFactorForSizeToFit
        guard fit > 0 else { return }
        if let zoom = pendingRelativeZoom {
            pendingRelativeZoom = nil
            autoScales = false
            scaleFactor = PdfViewer.appliedScale(relativeZoom: zoom, baseScale: fit)
        } else if !autoScales, fitScale > 0, PdfSizeTrackingView.isMeaningfulChange(from: oldSize, to: newSize) {
            // Keeps user pinches: the current scale is carried over relative to the old fit.
            let relative = PdfViewer.relativeZoom(scaleFactor: scaleFactor, baseScale: fitScale)
            scaleFactor = PdfViewer.appliedScale(relativeZoom: relative, baseScale: fit)
        }
        fitScale = fit
    }
}

#endif
