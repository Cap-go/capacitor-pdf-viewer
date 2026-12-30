import CoreVideo
import Foundation
import PDFKit
import UIKit

#if canImport(CapgoNativeSurfaceCore)
import CapgoNativeSurfaceCore
#elseif canImport(CapgoCapacitorNativeSurface)
import CapgoCapacitorNativeSurface
#endif

#if canImport(CapgoNativeSurfaceCore) || canImport(CapgoCapacitorNativeSurface)

struct PdfSurfaceRenderSnapshot {
    let size: CGSize
    let page: PDFPage?
    let pageNumber: Int
    let pageCount: Int
    let zoom: CGFloat
    let panOffset: CGPoint
    let statusMessage: String
}

enum PdfViewerSurfaceRenderer {
    static let pageMargin: CGFloat = 16.0

    static func effectivePageSize(for page: PDFPage) -> CGSize {
        let bounds = page.bounds(for: .mediaBox)
        let isRotated = (page.rotation % 180) != 0
        let width = max(1.0, isRotated ? bounds.height : bounds.width)
        let height = max(1.0, isRotated ? bounds.width : bounds.height)
        return CGSize(width: width, height: height)
    }

    static func fitScale(for pageSize: CGSize, viewportSize: CGSize) -> CGFloat {
        let availW = max(1.0, viewportSize.width - pageMargin * 2.0)
        let availH = max(1.0, viewportSize.height - pageMargin * 2.0)
        return min(availW / pageSize.width, availH / pageSize.height)
    }

    static func scaledPageSize(for page: PDFPage, viewportSize: CGSize, zoom: CGFloat) -> CGSize {
        let base = effectivePageSize(for: page)
        let scale = fitScale(for: base, viewportSize: viewportSize) * zoom
        return CGSize(width: base.width * scale, height: base.height * scale)
    }

    static func renderFrame(_ snapshot: PdfSurfaceRenderSnapshot) -> CVPixelBuffer? {
        let width = max(2, Int(snapshot.size.width))
        let height = max(2, Int(snapshot.size.height))
        var pixelBuffer: CVPixelBuffer?
        let attrs = [kCVPixelBufferIOSurfacePropertiesKey: [:] as CFDictionary] as CFDictionary
        CVPixelBufferCreate(nil, width, height, kCVPixelFormatType_32BGRA, attrs, &pixelBuffer)
        guard let buffer = pixelBuffer else { return nil }

        CVPixelBufferLockBaseAddress(buffer, [])
        defer { CVPixelBufferUnlockBaseAddress(buffer, []) }

        let bitmapInfo = CGBitmapInfo.byteOrder32Little.rawValue | CGImageAlphaInfo.premultipliedFirst.rawValue
        guard let context = CGContext(
            data: CVPixelBufferGetBaseAddress(buffer),
            width: width,
            height: height,
            bitsPerComponent: 8,
            bytesPerRow: CVPixelBufferGetBytesPerRow(buffer),
            space: CGColorSpaceCreateDeviceRGB(),
            bitmapInfo: bitmapInfo
        ) else {
            return nil
        }

        let bounds = CGRect(origin: .zero, size: snapshot.size)
        context.setFillColor(UIColor(red: 0.09, green: 0.11, blue: 0.15, alpha: 1.0).cgColor)
        context.fill(bounds)

        if let page = snapshot.page {
            drawPage(page, snapshot: snapshot, in: context)
        }

        context.saveGState()
        context.translateBy(x: 0, y: snapshot.size.height)
        context.scaleBy(x: 1, y: -1)
        UIGraphicsPushContext(context)
        drawOverlayBadge(snapshot: snapshot)
        UIGraphicsPopContext()
        context.restoreGState()

        return buffer
    }

    private static func drawPage(_ page: PDFPage, snapshot: PdfSurfaceRenderSnapshot, in context: CGContext) {
        let pageSize = effectivePageSize(for: page)
        let drawScale = fitScale(for: pageSize, viewportSize: snapshot.size) * snapshot.zoom
        let drawW = pageSize.width * drawScale
        let drawH = pageSize.height * drawScale

        let screenX = (snapshot.size.width - drawW) / 2.0 + snapshot.panOffset.x
        let screenY = (snapshot.size.height - drawH) / 2.0 + snapshot.panOffset.y
        let cgRect = CGRect(
            x: screenX,
            y: snapshot.size.height - screenY - drawH,
            width: drawW,
            height: drawH
        )

        context.saveGState()
        context.setFillColor(UIColor.white.cgColor)
        context.fill(cgRect)
        context.clip(to: cgRect)
        context.translateBy(x: cgRect.minX, y: cgRect.minY)
        context.scaleBy(x: drawScale, y: drawScale)
        page.draw(with: .mediaBox, to: context)
        context.restoreGState()
    }

    private static func drawOverlayBadge(snapshot: PdfSurfaceRenderSnapshot) {
        if snapshot.page != nil && snapshot.pageCount > 0 {
            let pct = Int((snapshot.zoom * 100.0).rounded())
            let label = "Page \(snapshot.pageNumber) / \(snapshot.pageCount) · \(pct)%"
            drawPill(
                label,
                at: CGPoint(x: snapshot.size.width / 2.0, y: snapshot.size.height - 28.0),
                color: UIColor.black.withAlphaComponent(0.72),
                fontSize: 16.0
            )
        } else if !snapshot.statusMessage.isEmpty {
            drawPill(
                snapshot.statusMessage,
                at: CGPoint(x: snapshot.size.width / 2.0, y: snapshot.size.height / 2.0),
                color: UIColor.black.withAlphaComponent(0.78),
                fontSize: 18.0
            )
        }
    }

    private static func drawPill(_ text: String, at point: CGPoint, color: UIColor, fontSize: CGFloat) {
        let attributes: [NSAttributedString.Key: Any] = [
            .font: UIFont.boldSystemFont(ofSize: fontSize),
            .foregroundColor: UIColor.white
        ]
        let textSize = (text as NSString).size(withAttributes: attributes)
        let box = CGRect(
            x: point.x - textSize.width / 2.0,
            y: point.y - textSize.height / 2.0,
            width: textSize.width,
            height: textSize.height
        )
        color.setFill()
        UIBezierPath(roundedRect: box.insetBy(dx: -12.0, dy: -6.0), cornerRadius: 18.0).fill()
        (text as NSString).draw(in: box, withAttributes: attributes)
    }
}

#endif
