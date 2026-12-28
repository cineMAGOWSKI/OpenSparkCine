// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "OpenSparkCine",
    platforms: [.iOS(.v17)],
    products: [.library(name: "OpenSparkCine", targets: ["OpenSparkCine"])],
    dependencies: [.package(path: "../OpenCine")],
    targets: [
        .target(
            name: "OpenSparkCine",
            dependencies: [
                .product(name: "MonitorUI", package: "OpenCine"),
                .product(name: "MonitorPresentation", package: "OpenCine"),
            ],
            // The assists work on every pixel of every frame: unoptimised code cannot keep up.
            swiftSettings: [.swiftLanguageMode(.v5), .unsafeFlags(["-O"])])
    ]
)
