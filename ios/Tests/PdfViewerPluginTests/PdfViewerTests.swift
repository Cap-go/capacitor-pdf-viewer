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
    func testNativeViewLoadGenerationIsNotReusedAfterRemount() {
        #if canImport(CapgoNativeSurfaceCore) || canImport(CapgoCapacitorNativeSurface)
        let provider = PdfViewerNativeViewProvider.shared
        let options = ["source": "/missing.pdf", "sourceType": "path"]
        let surfaceId = "remount-test"

        let firstView = provider.createView(surfaceId: surfaceId, options: options)
        let firstGeneration = provider.loadGenerations[surfaceId]
        XCTAssertNotNil(firstGeneration)
        provider.destroyView(surfaceId: surfaceId, view: firstView)
        XCTAssertNil(provider.loadGenerations[surfaceId])

        let secondView = provider.createView(surfaceId: surfaceId, options: options)
        XCTAssertNotEqual(provider.loadGenerations[surfaceId], firstGeneration)

        // Destroying the old view again must not detach its replacement.
        provider.destroyView(surfaceId: surfaceId, view: firstView)
        XCTAssertTrue(provider.pdfView(for: surfaceId) === secondView)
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
}
