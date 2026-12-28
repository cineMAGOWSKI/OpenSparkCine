// swift-tools-version: 6.0
// The four targets of OpenCine (Apache 2.0, see NOTICE) that the monitor UI needs, sources unchanged.
// The string catalog is left out: compiling it needs a macOS tool, and its English equals the keys.
import PackageDescription

let package = Package(
    name: "OpenCine",
    defaultLocalization: "en",
    platforms: [.iOS(.v17)],
    products: [
        .library(name: "MonitorUI", targets: ["MonitorUI"]),
        .library(name: "MonitorPresentation", targets: ["MonitorPresentation"]),
    ],
    targets: [
        .target(name: "OpenCineCore"),
        .target(name: "OpenCineMedia", dependencies: ["OpenCineCore"]),
        .target(name: "MonitorPresentation", dependencies: ["OpenCineMedia"]),
        .target(
            name: "MonitorUI", dependencies: ["MonitorPresentation", "OpenCineMedia"],
            exclude: ["Resources/Localizable.xcstrings"],
            resources: [.process("Resources/Fonts"), .copy("Resources/Icons"), .copy("Resources/Legal")]
        ),
    ]
)