// swift-tools-version: 5.9
import PackageDescription

let package = Package(
    name: "CapgoCapacitorPdfViewer",
    platforms: [.iOS(.v16)],
    products: [
        .library(
            name: "CapgoCapacitorPdfViewer",
            targets: ["PdfViewerPlugin"])
    ],
    dependencies: [
        .package(url: "https://github.com/ionic-team/capacitor.git", from: "9.0.0"),
        .package(url: "https://github.com/Cap-go/capacitor-native-surface.git", from: "9.1.0"), // native-surface (configured by sync hook)
    ],
    targets: [
        .target(
            name: "PdfViewerPlugin",
            dependencies: [
                .product(name: "Capacitor", package: "capacitor"),
                .product(name: "CapgoNativeSurfaceCore", package: "capacitor-native-surface"), // native-surface (configured by sync hook)
                .product(name: "CapgoCapacitorNativeSurface", package: "capacitor-native-surface"), // native-surface (configured by sync hook)
            ],
            path: "ios/Sources/PdfViewerPlugin"),
        .testTarget(
            name: "PdfViewerPluginTests",
            dependencies: [
                "PdfViewerPlugin",
                .product(name: "Capacitor", package: "capacitor")
            ],
            path: "ios/Tests/PdfViewerPluginTests")
    ]
)
