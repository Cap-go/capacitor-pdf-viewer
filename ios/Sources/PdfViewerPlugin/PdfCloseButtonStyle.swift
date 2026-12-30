import UIKit

/// Look of the fullscreen Close button on an app-chosen background. The system tint disappears on a matching color
/// (such as #007AFF), so the label sits on its own opaque dark pill. Matches the web viewer's Close button.
enum PdfCloseButtonStyle {
    static let foreground = UIColor.white
    static let surface = UIColor(red: 28 / 255, green: 28 / 255, blue: 30 / 255, alpha: 1)
    static let border = UIColor.white.withAlphaComponent(0.32)

    static func apply(to button: UIButton) {
        var configuration = UIButton.Configuration.filled()
        configuration.title = button.title(for: .normal) ?? button.configuration?.title
        configuration.baseForegroundColor = foreground
        configuration.baseBackgroundColor = surface
        configuration.background.strokeColor = border
        configuration.background.strokeWidth = 1
        configuration.cornerStyle = .capsule
        configuration.titleTextAttributesTransformer = UIConfigurationTextAttributesTransformer { attributes in
            var attributes = attributes
            attributes.font = UIFont.preferredFont(forTextStyle: .body)
            return attributes
        }
        button.configuration = configuration
    }
}
