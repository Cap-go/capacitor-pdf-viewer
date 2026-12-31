import XCTest
@testable import PdfViewerPlugin

class PdfViewerTests: XCTestCase {
    func testInferSourceTypeUrl() {
        XCTAssertEqual(
            PdfViewer.inferSourceType(source: "https://example.com/a.pdf", sourceType: nil),
            "url"
        )
    }

    func testInferSourceTypeBase64DataUri() {
        XCTAssertEqual(
            PdfViewer.inferSourceType(source: "data:application/pdf;base64,AAA", sourceType: nil),
            "base64"
        )
    }

    func testInferSourceTypeExplicitWins() {
        XCTAssertEqual(
            PdfViewer.inferSourceType(source: "https://example.com/a.pdf", sourceType: "file"),
            "file"
        )
    }

    func testInferSourceTypePath() {
        XCTAssertEqual(
            PdfViewer.inferSourceType(source: "/tmp/doc.pdf", sourceType: nil),
            "file"
        )
    }

    func testPageIndexClamping() {
        XCTAssertEqual(PdfViewer.pageIndex(fromOneBased: 1, pageCount: 5), 0)
        XCTAssertEqual(PdfViewer.pageIndex(fromOneBased: 5, pageCount: 5), 4)
        XCTAssertEqual(PdfViewer.pageIndex(fromOneBased: 0, pageCount: 5), 0)
        XCTAssertEqual(PdfViewer.pageIndex(fromOneBased: 99, pageCount: 5), 4)
    }

    func testOneBasedPage() {
        XCTAssertEqual(PdfViewer.oneBasedPage(fromIndex: 0, pageCount: 3), 1)
        XCTAssertEqual(PdfViewer.oneBasedPage(fromIndex: 2, pageCount: 3), 3)
    }

    func testLayoutCssPositiveDimension() {
        XCTAssertNil(PdfLayoutCss.positiveDimension(nil))
        XCTAssertNil(PdfLayoutCss.positiveDimension(0))
        XCTAssertNil(PdfLayoutCss.positiveDimension(-10))
        XCTAssertEqual(PdfLayoutCss.positiveDimension(320), 320)
    }

    func testGetPluginVersion() {
        let implementation = PdfViewer()
        XCTAssertEqual(implementation.getPluginVersion(), "native")
    }

    func testColorFromHexRRGGBB() {
        let color = PdfViewer.color(fromHex: "#1a2b3c")
        XCTAssertNotNil(color)
        var red: CGFloat = 0
        var green: CGFloat = 0
        var blue: CGFloat = 0
        var alpha: CGFloat = 0
        color?.getRed(&red, green: &green, blue: &blue, alpha: &alpha)
        XCTAssertEqual(red, 26 / 255, accuracy: 0.01)
        XCTAssertEqual(green, 43 / 255, accuracy: 0.01)
        XCTAssertEqual(blue, 60 / 255, accuracy: 0.01)
        XCTAssertEqual(alpha, 1, accuracy: 0.01)
    }

    func testColorFromHexInvalid() {
        XCTAssertNil(PdfViewer.color(fromHex: "nope"))
        XCTAssertNil(PdfViewer.color(fromHex: "#12345"))
        XCTAssertNil(PdfViewer.color(fromHex: "0x1234"))
        XCTAssertNil(PdfViewer.color(fromHex: "#0X123456"))
    }

    func testSizeTrackingIgnoresFirstLayoutAndJitter() {
        XCTAssertFalse(PdfSizeTrackingView.isMeaningfulChange(from: .zero, to: CGSize(width: 466, height: 678)))
        XCTAssertFalse(PdfSizeTrackingView.isMeaningfulChange(
            from: CGSize(width: 466, height: 678),
            to: CGSize(width: 466.2, height: 678)
        ))
    }

    func testSizeTrackingReportsFoldAndUnfold() {
        let cover = CGSize(width: 466, height: 678)
        let inner = CGSize(width: 951, height: 669)
        XCTAssertTrue(PdfSizeTrackingView.isMeaningfulChange(from: cover, to: inner))
        XCTAssertTrue(PdfSizeTrackingView.isMeaningfulChange(from: inner, to: cover))
    }

    func testAppliedScaleClampsAndRelativeZoomReportsTheClampedValue() {
        // baseScale 0.5, requested 0.1 -> absolute 0.05 is clamped to 0.1, i.e. 0.2 relative to the fit scale.
        let applied = PdfViewer.appliedScale(relativeZoom: 0.1, baseScale: 0.5)
        XCTAssertEqual(applied, 0.1, accuracy: 0.0001)
        XCTAssertEqual(PdfViewer.relativeZoom(scaleFactor: applied, baseScale: 0.5), 0.2, accuracy: 0.0001)
        // Unclamped zoom round-trips.
        let doubled = PdfViewer.appliedScale(relativeZoom: 2, baseScale: 0.5)
        XCTAssertEqual(PdfViewer.relativeZoom(scaleFactor: doubled, baseScale: 0.5), 2, accuracy: 0.0001)
    }

    @MainActor
    func testNativeViewRemountCancelsTheOldLoadAndKeepsTheNewView() {
        #if canImport(CapgoNativeSurfaceCore) || canImport(CapgoCapacitorNativeSurface)
        let provider = PdfViewerNativeViewProvider.shared
        let options = ["source": "/missing.pdf", "sourceType": "path"]
        let surfaceId = "remount-test"

        let firstView = provider.createView(surfaceId: surfaceId, options: options)
        let firstLoad = provider.activeLoads[surfaceId]
        XCTAssertEqual(firstLoad?.isCancelled, false)
        provider.destroyView(surfaceId: surfaceId, view: firstView)
        XCTAssertNil(provider.activeLoads[surfaceId])
        XCTAssertEqual(firstLoad?.isCancelled, true)

        let secondView = provider.createView(surfaceId: surfaceId, options: options)
        let secondLoad = provider.activeLoads[surfaceId]
        XCTAssertFalse(secondLoad === firstLoad)

        // Destroying the old view again must not detach its replacement.
        provider.destroyView(surfaceId: surfaceId, view: firstView)
        XCTAssertTrue(provider.pdfView(for: surfaceId) === secondView)
        XCTAssertEqual(secondLoad?.isCancelled, false)
        provider.destroyView(surfaceId: surfaceId, view: secondView)
        XCTAssertNil(provider.pdfView(for: surfaceId))
        #endif
    }

    func testSurfaceProducerHelpersAndIdentifiers() {
        #if canImport(CapgoNativeSurfaceCore) || canImport(CapgoCapacitorNativeSurface)
        let producer = PdfViewerSurfaceProducer()
        XCTAssertEqual(producer.producerType, "pdf-viewer")
        XCTAssertEqual(PdfViewerNativeViewProvider.shared.viewType, "pdf-viewer-view")
        XCTAssertEqual(PdfViewerSurfaceProducer.clampZoom(0.1), 0.5, accuracy: 0.0001)
        XCTAssertEqual(PdfViewerSurfaceProducer.clampZoom(10.0), 6.0, accuracy: 0.0001)
        XCTAssertEqual(PdfViewerSurfaceProducer.clampZoom(2.5), 2.5, accuracy: 0.0001)
        for value in [CGFloat.nan, .infinity, -.infinity] {
            XCTAssertEqual(PdfViewerSurfaceProducer.clampZoom(value), 1.0)
        }

        let headers = PdfViewerSurfaceProducer.parseHeaders("{\"Authorization\":\"Bearer abc\"}")
        XCTAssertEqual(headers?["Authorization"], "Bearer abc")
        XCTAssertNil(PdfViewerSurfaceProducer.parseHeaders("not-json"))

        let zoomResult = producer.handleCommand("setZoom", payload: ["zoom": "2.0"])
        XCTAssertEqual(zoomResult?["ok"] as? Bool, true)
        XCTAssertEqual(zoomResult?["zoom"] as? Double ?? 0, 2.0, accuracy: 0.0001)

        let missingSource = producer.handleCommand("load", payload: [:])
        XCTAssertEqual(missingSource?["ok"] as? Bool, false)
        #endif
    }

    @MainActor
    func testSurfaceProducerIsNotReadyWhileAReplacementLoads() throws {
        #if canImport(CapgoNativeSurfaceCore) || canImport(CapgoCapacitorNativeSurface)
        HangingURLProtocol.reset()
        URLProtocol.registerClass(HangingURLProtocol.self)
        defer { URLProtocol.unregisterClass(HangingURLProtocol.self) }

        let producer = PdfViewerSurfaceProducer()
        func state(_ key: String) -> Bool? {
            producer.handleCommand("getState", payload: [:])?[key] as? Bool
        }
        XCTAssertEqual(state("ready"), false)
        XCTAssertEqual(state("loading"), false)

        let bounds = CGRect(x: 0, y: 0, width: 100, height: 100)
        let pdf = UIGraphicsPDFRenderer(bounds: bounds).pdfData { $0.beginPage() }
        _ = producer.handleCommand("load", payload: ["source": pdf.base64EncodedString(), "sourceType": "base64"])
        XCTAssertEqual(state("ready"), false)
        XCTAssertEqual(state("loading"), true)
        wait(for: [expectation(for: NSPredicate { _, _ in state("ready") == true }, evaluatedWith: nil)], timeout: 5)

        // The first document stays on screen while its replacement downloads.
        _ = producer.handleCommand("load", payload: ["source": "https://hanging.test/b.pdf"])
        XCTAssertEqual(state("loaded"), true)
        XCTAssertEqual(state("ready"), false)
        XCTAssertEqual(state("loading"), true)

        // Stopping aborts the download instead of waiting for it.
        wait(for: [HangingURLProtocol.started], timeout: 5)
        producer.stop()
        wait(for: [HangingURLProtocol.stopped], timeout: 5)
        XCTAssertEqual(state("ready"), false)
        XCTAssertEqual(state("loading"), false)
        #endif
    }

    func testCancelledLoadDoesNotStartADownload() {
        let cancellation = PdfLoadCancellation()
        cancellation.cancel()
        XCTAssertThrowsError(try PdfViewer.loadDocument(
            source: "https://hanging.test/a.pdf",
            sourceType: "url",
            headers: nil,
            password: nil,
            cancellation: cancellation
        )) { XCTAssertTrue($0 is CancellationError) }
    }
}

/// Accepts requests to `hanging.test` and never answers them.
private final class HangingURLProtocol: URLProtocol {
    static var started = XCTestExpectation(description: "download started")
    static var stopped = XCTestExpectation(description: "download aborted")

    static func reset() {
        started = XCTestExpectation(description: "download started")
        stopped = XCTestExpectation(description: "download aborted")
    }

    override static func canInit(with request: URLRequest) -> Bool { request.url?.host == "hanging.test" }
    override static func canonicalRequest(for request: URLRequest) -> URLRequest { request }
    override func startLoading() { Self.started.fulfill() }
    override func stopLoading() { Self.stopped.fulfill() }
}
