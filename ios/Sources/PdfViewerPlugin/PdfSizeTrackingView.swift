import UIKit

/// A plain container view that reports when its size changes (rotation, a foldable folding or
/// unfolding, split view or Stage Manager resizing the window).
///
/// `willResize` runs before the subviews are laid out for the new size and `didResize` right after, so
/// callers can capture state (the visible PDF page) under the old geometry and restore it under the new one.
final class PdfSizeTrackingView: UIView {
    var willResize: ((CGSize, CGSize) -> Void)?
    var didResize: ((CGSize, CGSize) -> Void)?

    private var lastSize: CGSize = .zero

    override func layoutSubviews() {
        let newSize = bounds.size
        let oldSize = lastSize
        let changed = PdfSizeTrackingView.isMeaningfulChange(from: oldSize, to: newSize)
        if changed {
            willResize?(oldSize, newSize)
        }
        super.layoutSubviews()
        lastSize = newSize
        if changed {
            didResize?(oldSize, newSize)
        }
    }

    /// The first real size is not a resize; sub-point jitter is ignored.
    static func isMeaningfulChange(from oldSize: CGSize, to newSize: CGSize) -> Bool {
        guard oldSize.width > 0, oldSize.height > 0, newSize.width > 0, newSize.height > 0 else {
            return false
        }
        return abs(oldSize.width - newSize.width) >= 0.5 || abs(oldSize.height - newSize.height) >= 0.5
    }
}
