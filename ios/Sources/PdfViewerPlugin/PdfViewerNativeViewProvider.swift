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
    @MainActor private(set) var loadGenerations: [String: Int] = [:]
    /// Never reset, so a load started for a destroyed view cannot match a remount of the same `surfaceId`.
    @MainActor private var lastGeneration = 0
    /// Concurrent so a slow download for one surface does not hold back the others.
    private let loadQueue = DispatchQueue(
        label: "capgo.pdfviewer.nativeview.load",
        qos: .userInitiated,
        attributes: .concurrent
    )

    private init() {}

    @MainActor
    public func createView(surfaceId: String, options: [String: String]) -> UIView {
        let pdfView = PDFView(frame: .zero)
        pdfView.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        pdfView.autoScales = true
        pdfView.displayDirection = .vertical
        let scrollMode = options["scrollMode"] ?? "continuous"
        pdfView.displayMode = scrollMode == "single" ? .singlePage : .singlePageContinuous
        pdfView.usePageViewController(scrollMode == "single", withViewOptions: nil)
        pdfView.backgroundColor = .systemBackground

        activeViews[surfaceId] = pdfView
        loadGenerations.removeValue(forKey: surfaceId)
        if let source = options["source"], !source.isEmpty {
            load(surfaceId: surfaceId, options: options)
        }
        return pdfView
    }

    @MainActor
    public func destroyView(surfaceId: String, view: UIView) {
        if activeViews[surfaceId] === view {
            loadGenerations.removeValue(forKey: surfaceId)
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

        lastGeneration += 1
        let nextGeneration = lastGeneration
        loadGenerations[surfaceId] = nextGeneration

        loadQueue.async { [weak self] in
            guard let document = try? PdfViewer.loadDocument(
                source: source,
                sourceType: sourceType,
                headers: headers,
                password: password
            ) else {
                return
            }
            Task { @MainActor [weak self] in
                guard let self,
                      self.loadGenerations[surfaceId] == nextGeneration,
                      let pdfView = self.activeViews[surfaceId] else {
                    return
                }
                pdfView.document = document
                let index = PdfViewer.pageIndex(fromOneBased: requestedPage, pageCount: document.pageCount)
                if let target = document.page(at: index) {
                    pdfView.go(to: target)
                }
                if let requestedZoom, requestedZoom.isFinite, requestedZoom > 0 {
                    let baseScale = max(pdfView.scaleFactorForSizeToFit, 0.01)
                    pdfView.autoScales = false
                    pdfView.scaleFactor = PdfViewer.appliedScale(
                        relativeZoom: CGFloat(requestedZoom),
                        baseScale: baseScale
                    )
                }
            }
        }
    }
}

#endif
