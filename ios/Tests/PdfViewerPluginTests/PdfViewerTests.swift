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
}
