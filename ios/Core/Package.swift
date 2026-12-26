// swift-tools-version:5.9
import PackageDescription

let package = Package(
    name: "TvrdyCore",
    platforms: [.iOS(.v15), .macOS(.v12)],
    products: [.library(name: "TvrdyCore", targets: ["TvrdyCore"])],
    targets: [
        .target(name: "TvrdyCore"),
        .testTarget(name: "TvrdyCoreTests", dependencies: ["TvrdyCore"]),
    ]
)
