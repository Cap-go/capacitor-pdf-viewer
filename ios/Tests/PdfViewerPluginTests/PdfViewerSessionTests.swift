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

    private func luminance(_ color: UIColor) -> CGFloat {
        var red: CGFloat = 0, green: CGFloat = 0, blue: CGFloat = 0, alpha: CGFloat = 0
        XCTAssertTrue(color.getRed(&red, green: &green, blue: &blue, alpha: &alpha))
        XCTAssertEqual(alpha, 1, "a translucent color would let the chosen background through")
        let linear = [red, green, blue].map { $0 <= 0.03928 ? $0 / 12.92 : pow(($0 + 0.055) / 1.055, 2.4) }
        return 0.2126 * linear[0] + 0.7152 * linear[1] + 0.0722 * linear[2]
    }

    private func findCloseButton(in view: UIView) -> UIButton? {
        if let button = view as? UIButton, button.accessibilityLabel == "Close PDF viewer" { return button }
        return view.subviews.lazy.compactMap { self.findCloseButton(in: $0) }.first
    }

    private final class PresentingController: UIViewController {
        var presented: UIViewController?
        override func present(_ controller: UIViewController, animated: Bool, completion: (() -> Void)? = nil) {
            presented = controller
        }
    }

    private func openFullscreen(backgroundColorHex: String?) throws -> (PdfViewerSession, UIButton) {
        let hostController = PresentingController()
        let session = PdfViewerSession(plugin: CAPPlugin(), webView: nil, hostController: hostController)
        let request = PdfOpenRequest(
            document: PDFDocument(),
            mode: "fullscreen",
            elementId: nil,
            page: 1,
            scrollMode: "continuous",
            nativeUi: true,
            layout: PdfLayoutCss(),
            backgroundColorHex: backgroundColorHex
        )
        let call: CAPPluginCall = CAPPluginCall(callbackId: "open", methodName: "open", options: [:], success: { _, _ in }, error: { _ in })
        session.present(request: request, call: call)
        let view = try XCTUnwrap(hostController.presented?.view)
        return (session, try XCTUnwrap(findCloseButton(in: view)))
    }

    private func assertReadablePill(_ button: UIButton, file: StaticString = #filePath, line: UInt = #line) throws {
        let configuration = try XCTUnwrap(button.configuration, file: file, line: line)
        XCTAssertEqual(configuration.title, "Close", file: file, line: line)
        let foreground = luminance(try XCTUnwrap(configuration.baseForegroundColor, file: file, line: line))
        let surface = luminance(try XCTUnwrap(configuration.baseBackgroundColor, file: file, line: line))
        let contrast = (max(foreground, surface) + 0.05) / (min(foreground, surface) + 0.05)
        XCTAssertGreaterThanOrEqual(contrast, 4.5, file: file, line: line)
    }

    func testCloseButtonStaysReadableWhenOpenedOnTheSystemTint() throws {
        let (session, button) = try openFullscreen(backgroundColorHex: "#007AFF")
        try assertReadablePill(button)
        session.dismiss(emitClose: false)
    }

    func testCloseButtonStaysReadableAfterSetBackgroundColor() throws {
        let (session, button) = try openFullscreen(backgroundColorHex: nil)
        XCTAssertNil(button.configuration, "the default viewer keeps the plain system button")
        for hex in ["#007AFF", "#FFFFFF", "#1C1C1E"] {
            let call: CAPPluginCall = CAPPluginCall(callbackId: "set", methodName: "set", options: [:], success: { _, _ in }, error: { _ in
                XCTFail("setBackgroundColor rejected")
            })
            session.setBackgroundColor(hex, call: call)
            try assertReadablePill(button)
        }
        session.dismiss(emitClose: false)
    }
}
