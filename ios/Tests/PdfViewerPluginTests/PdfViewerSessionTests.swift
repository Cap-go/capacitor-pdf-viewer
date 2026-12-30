import Capacitor
import PDFKit
import XCTest
@testable import PdfViewerPlugin

class PdfViewerSessionTests: XCTestCase {
    private func makeCall(onReject: @escaping (String?) -> Void) -> CAPPluginCall {
        CAPPluginCall(
            callbackId: "test",
            methodName: "test",
            options: [:],
            success: { _, _ in XCTFail("call resolved") },
            error: { error in onReject(error?.message) }
        )
    }

    /// Without a WebView the inline element can't be found, so `present` rejects synchronously.
    func testColorCallsRejectAfterFailedInlineOpen() {
        let session = PdfViewerSession(plugin: CAPPlugin(), webView: nil, hostController: nil)
        let request = PdfOpenRequest(
            document: PDFDocument(),
            mode: "inline",
            elementId: "missing",
            page: 1,
            scrollMode: "continuous",
            nativeUi: false,
            layout: PdfLayoutCss(),
            backgroundColorHex: "#223344"
        )
        var rejections: [String?] = []
        session.present(request: request, call: makeCall { rejections.append($0) })
        session.setBackgroundColor("#335577", call: makeCall { rejections.append($0) })
        session.getViewerBackgroundColor(call: makeCall { rejections.append($0) })
        XCTAssertEqual(rejections, ["Inline element not found", "No PDF is open", "No PDF is open"])
    }
}
