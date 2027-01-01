import CoreVideo
import Foundation
import PDFKit
import QuartzCore
import UIKit

#if canImport(CapgoNativeSurfaceCore)
import CapgoNativeSurfaceCore
#elseif canImport(CapgoCapacitorNativeSurface)
import CapgoCapacitorNativeSurface
#endif

#if canImport(CapgoNativeSurfaceCore) || canImport(CapgoCapacitorNativeSurface)

/// Mode A NativeSurface producer (`pdf-viewer`) that renders PDFKit pages into a `CVPixelBuffer`
/// with interactive pan drag, pinch-to-zoom, page navigation, dynamic document loading, and idle heartbeats.
public final class PdfViewerSurfaceProducer: NSObject, NativeSurfaceProducer {
    public let producerType = "pdf-viewer"

    private static let minZoom: CGFloat = 0.5
    private static let maxZoom: CGFloat = 6.0

    private weak var sink: NativeSurfaceSink?
    private let renderQueue = DispatchQueue(label: "capgo.pdfviewer.surface.render", qos: .userInteractive)
    /// Concurrent so a replacement load does not wait for the download it supersedes.
    private let loadQueue = DispatchQueue(
        label: "capgo.pdfviewer.surface.load",
        qos: .userInitiated,
        attributes: .concurrent
    )
    private var heartbeatTimer: Timer?

    private var viewportSize = CGSize(width: 640, height: 480)
    private var document: PDFDocument?
    private var currentPageIndex = 0
    private var zoom: CGFloat = 1.0
    private var panOffset = CGPoint.zero
    private var statusMessage = "No PDF loaded"
    /// The latest load while it is running. `document` is then still the document it replaces, if any.
    private var activeLoad: PdfLoadCancellation?
    private var latestFrame: CVPixelBuffer?

    private var activeFingers = Set<UInt8>()
    private var downTouchPoint = CGPoint.zero
    private var lastTouchPoint = CGPoint.zero
    private var didMoveGesture = false
    private var lastPinchScale: CGFloat = 1.0
    private var isDrawing = false
    private var needsRedraw = false

    public func start(config: NativeSurfaceConfig, sink: NativeSurfaceSink) throws {
        self.sink = sink
        DispatchQueue.main.async { [weak self] in
            guard let self, self.sink != nil else { return }
            self.configureInitialState(config: config)
            self.heartbeatTimer?.invalidate()
            self.heartbeatTimer = Timer.scheduledTimer(withTimeInterval: 0.8, repeats: true) { [weak self] _ in
                guard let self, self.activeFingers.isEmpty, !self.isDrawing, let frame = self.latestFrame else {
                    return
                }
                self.sink?.requestKeyFrame()
                self.sink?.pushPixelBuffer(frame, presentationTimeMs: CACurrentMediaTime() * 1000.0)
            }
            self.draw()
        }
    }

    public func stop() {
        // Strong capture: the session drops the producer right after `stop()`, and the run loop would keep
        // the heartbeat timer scheduled if the producer were gone before this runs.
        DispatchQueue.main.async {
            self.sink = nil
            self.activeLoad?.cancel()
            self.activeLoad = nil
            self.heartbeatTimer?.invalidate()
            self.heartbeatTimer = nil
            self.latestFrame = nil
            self.document = nil
            self.activeFingers.removeAll()
        }
    }

    public func resize(width: Int, height: Int) {
        DispatchQueue.main.async { [weak self] in
            guard let self, width > 0, height > 0 else { return }
            self.latestFrame = nil
            self.viewportSize = CGSize(width: width, height: height)
            self.panOffset = self.clampedPanOffset(self.panOffset)
            self.draw()
        }
    }

    public func handleInput(_ event: SurfaceInputEvent) {
        DispatchQueue.main.async { [weak self] in
            self?.processInput(event)
        }
    }

    public func handleCommand(_ command: String, payload: [String: String]) -> [String: Any]? {
        var response: [String: Any] = ["ok": true]
        let execute = {
            response = self.applyCommand(command, payload: payload)
        }
        if Thread.isMainThread {
            execute()
        } else {
            DispatchQueue.main.sync(execute: execute)
        }
        return response
    }

    static func parseHeaders(_ raw: String?) -> [String: String]? {
        guard let raw, !raw.isEmpty, let data = raw.data(using: .utf8) else { return nil }
        guard let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return nil }
        var result: [String: String] = [:]
        for (key, value) in json {
            result[key] = (value as? String) ?? "\(value)"
        }
        return result.isEmpty ? nil : result
    }

    static func clampZoom(_ value: CGFloat) -> CGFloat {
        value.isFinite ? min(maxZoom, max(minZoom, value)) : 1.0
    }

    private func configureInitialState(config: NativeSurfaceConfig) {
        viewportSize = CGSize(width: config.width, height: config.height)
        if let rawZoom = config.options["zoom"] ?? config.options["scale"], let parsed = Double(rawZoom) {
            zoom = Self.clampZoom(CGFloat(parsed))
        } else {
            zoom = 1.0
        }
        panOffset = .zero
        currentPageIndex = 0
        document = nil
        if let source = config.options["source"], !source.isEmpty {
            loadDocumentAsync(options: config.options)
        } else {
            statusMessage = "No PDF loaded"
        }
    }

    private func loadDocumentAsync(options: [String: String]) {
        guard let source = options["source"], !source.isEmpty else { return }
        let sourceType = PdfViewer.inferSourceType(source: source, sourceType: options["sourceType"])
        let headers = Self.parseHeaders(options["headers"])
        let requestedPage = options["page"].flatMap(Int.init) ?? 1
        let requestedZoom = (options["zoom"] ?? options["scale"]).flatMap(Double.init)

        activeLoad?.cancel()
        let load = PdfLoadCancellation()
        activeLoad = load
        statusMessage = "Loading PDF…"
        draw()
        loadQueue.async { [weak self] in
            do {
                let loaded = try PdfViewer.loadDocument(
                    source: source,
                    sourceType: sourceType,
                    headers: headers,
                    password: options["password"],
                    cancellation: load
                )
                DispatchQueue.main.async { [weak self] in
                    guard let self, self.activeLoad === load else { return }
                    self.activeLoad = nil
                    self.applyLoadedDocument(loaded, page: requestedPage, zoom: requestedZoom)
                }
            } catch {
                let message = error.localizedDescription
                DispatchQueue.main.async { [weak self] in
                    guard let self, self.activeLoad === load else { return }
                    self.activeLoad = nil
                    self.document = nil
                    self.currentPageIndex = 0
                    self.statusMessage = message
                    self.draw()
                }
            }
        }
    }

    private func applyLoadedDocument(_ loaded: PDFDocument, page: Int, zoom requestedZoom: Double?) {
        document = loaded
        currentPageIndex = PdfViewer.pageIndex(fromOneBased: page, pageCount: loaded.pageCount)
        if let requestedZoom, requestedZoom.isFinite {
            zoom = Self.clampZoom(CGFloat(requestedZoom))
        }
        panOffset = .zero
        statusMessage = ""
        sink?.requestKeyFrame()
        draw()
    }

    private func currentOneBasedPage() -> Int {
        guard let doc = document, doc.pageCount > 0 else { return 1 }
        return PdfViewer.oneBasedPage(fromIndex: currentPageIndex, pageCount: doc.pageCount)
    }

    private func currentPage() -> PDFPage? {
        guard let doc = document, doc.pageCount > 0 else { return nil }
        let index = max(0, min(currentPageIndex, doc.pageCount - 1))
        return doc.page(at: index)
    }

    private func clampedPanOffset(_ candidate: CGPoint) -> CGPoint {
        guard let page = currentPage() else { return .zero }
        let drawSize = PdfViewerSurfaceRenderer.scaledPageSize(
            for: page,
            viewportSize: viewportSize,
            zoom: zoom
        )
        let margin = PdfViewerSurfaceRenderer.pageMargin
        let maxPanX = max(0.0, (drawSize.width - viewportSize.width) / 2.0 + margin)
        let maxPanY = max(0.0, (drawSize.height - viewportSize.height) / 2.0 + margin)
        return CGPoint(
            x: min(maxPanX, max(-maxPanX, candidate.x)),
            y: min(maxPanY, max(-maxPanY, candidate.y))
        )
    }

    private func draw() {
        guard sink != nil else { return }
        if isDrawing {
            needsRedraw = true
            return
        }
        isDrawing = true
        needsRedraw = false

        let snapshot = PdfSurfaceRenderSnapshot(
            size: viewportSize,
            page: currentPage(),
            pageNumber: currentOneBasedPage(),
            pageCount: document?.pageCount ?? 0,
            zoom: zoom,
            panOffset: panOffset,
            statusMessage: statusMessage
        )

        renderQueue.async { [weak self] in
            let frame = PdfViewerSurfaceRenderer.renderFrame(snapshot)
            DispatchQueue.main.async { [weak self] in
                guard let self else { return }
                self.isDrawing = false
                if let frame, self.viewportSize == snapshot.size {
                    self.latestFrame = frame
                    self.sink?.pushPixelBuffer(frame, presentationTimeMs: CACurrentMediaTime() * 1000.0)
                }
                if self.needsRedraw {
                    self.draw()
                }
            }
        }
    }
}

private extension PdfViewerSurfaceProducer {
    func processInput(_ event: SurfaceInputEvent) {
        guard sink != nil else { return }
        let point = CGPoint(
            x: CGFloat(event.x) * viewportSize.width,
            y: CGFloat(event.y) * viewportSize.height
        )
        switch event.type {
        case .pointerDown:
            handlePointerDown(pointerId: event.pointerId, point: point)
        case .pointerMove:
            handlePointerMove(point: point)
        case .pinch:
            handlePinch(point: point, factor: max(0.01, CGFloat(event.param1)))
        case .pointerUp, .pointerCancel:
            activeFingers.remove(event.pointerId)
            if activeFingers.isEmpty {
                lastPinchScale = 1.0
            }
        default:
            return
        }
    }

    func handlePointerDown(pointerId: UInt8, point: CGPoint) {
        activeFingers.insert(pointerId)
        downTouchPoint = point
        lastTouchPoint = point
        didMoveGesture = activeFingers.count > 1
        lastPinchScale = 1.0
    }

    func handlePointerMove(point: CGPoint) {
        guard activeFingers.count == 1, lastPinchScale == 1.0 else { return }
        if !didMoveGesture && hypot(point.x - downTouchPoint.x, point.y - downTouchPoint.y) < 4.0 {
            return
        }
        didMoveGesture = true
        let nextOffset = CGPoint(
            x: panOffset.x + (point.x - lastTouchPoint.x),
            y: panOffset.y + (point.y - lastTouchPoint.y)
        )
        panOffset = clampedPanOffset(nextOffset)
        lastTouchPoint = point
        draw()
    }

    func handlePinch(point: CGPoint, factor: CGFloat) {
        let midpoint = CGPoint(x: viewportSize.width / 2.0, y: viewportSize.height / 2.0)
        let ratio = factor / max(0.01, lastPinchScale)
        let oldZoom = zoom
        let newZoom = Self.clampZoom(oldZoom * ratio)
        let scaleRatio = newZoom / max(0.01, oldZoom)
        let relX = point.x - midpoint.x
        let relY = point.y - midpoint.y
        let nextOffset = CGPoint(
            x: relX - (relX - panOffset.x) * scaleRatio,
            y: relY - (relY - panOffset.y) * scaleRatio
        )
        zoom = newZoom
        panOffset = clampedPanOffset(nextOffset)
        lastPinchScale = factor
        didMoveGesture = true
        draw()
    }
}

private extension PdfViewerSurfaceProducer {
    func applyCommand(_ command: String, payload: [String: String]) -> [String: Any] {
        switch command {
        case "setPage", "goToPage":
            return handleSetPage(payload["page"].flatMap(Int.init) ?? 1)
        case "nextPage":
            return handleStepPage(delta: 1)
        case "prevPage", "previousPage":
            return handleStepPage(delta: -1)
        case "setZoom":
            return handleSetZoom(payload)
        case "load":
            return handleLoad(payload)
        case "getState":
            return [
                "ok": true,
                "page": currentOneBasedPage(),
                "pageCount": document?.pageCount ?? 0,
                "zoom": Double(zoom),
                "loaded": document != nil,
                "loading": activeLoad != nil,
                "ready": document != nil && activeLoad == nil,
                "status": statusMessage
            ]
        case "redraw":
            draw()
            return ["ok": true]
        default:
            return ["ok": false, "error": "Unknown command '\(command)'"]
        }
    }

    func handleSetPage(_ requested: Int) -> [String: Any] {
        guard let doc = document, doc.pageCount > 0 else {
            return ["ok": true, "page": 1, "pageCount": 0]
        }
        currentPageIndex = PdfViewer.pageIndex(fromOneBased: requested, pageCount: doc.pageCount)
        panOffset = .zero
        draw()
        return ["ok": true, "page": currentOneBasedPage(), "pageCount": doc.pageCount]
    }

    func handleStepPage(delta: Int) -> [String: Any] {
        guard let doc = document, doc.pageCount > 0 else {
            return ["ok": true, "page": 1, "pageCount": 0]
        }
        let target = max(0, min(doc.pageCount - 1, currentPageIndex + delta))
        if target != currentPageIndex {
            currentPageIndex = target
            panOffset = .zero
            draw()
        }
        return ["ok": true, "page": currentOneBasedPage(), "pageCount": doc.pageCount]
    }

    func handleSetZoom(_ payload: [String: String]) -> [String: Any] {
        let raw = payload["zoom"] ?? payload["scale"]
        guard let parsed = raw.flatMap(Double.init), parsed.isFinite else {
            return ["ok": false, "error": "zoom is required"]
        }
        zoom = Self.clampZoom(CGFloat(parsed))
        panOffset = clampedPanOffset(panOffset)
        draw()
        return ["ok": true, "zoom": Double(zoom)]
    }

    func handleLoad(_ payload: [String: String]) -> [String: Any] {
        guard let source = payload["source"], !source.isEmpty else {
            return ["ok": false, "error": "source is required"]
        }
        loadDocumentAsync(options: payload)
        return ["ok": true, "loading": true]
    }
}

#endif
