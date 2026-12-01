// swift-tools-version:5.9
import PackageDescription

// 纯逻辑层先成包：没有任何 UI / UIKit / SwiftUI 依赖。
// 这样它能在 CI 的 macOS runner 上直接 swift test——
// 本机没有 Swift 工具链，这是目前唯一能编译验证这几个文件的途径。
//
// 备份层用了 CryptoKit（PBKDF2 靠自己拼 HMAC）与 Security（SecRandomCopyBytes），
// 因此平台限定在 Apple 系，不去追 Linux 兼容。
let package = Package(
    name: "TanglaileCore",
    platforms: [.iOS(.v16), .macOS(.v13)],
    products: [
        .library(name: "TanglaileCore", targets: ["TanglaileCore"]),
    ],
    targets: [
        .target(name: "TanglaileCore"),
        .testTarget(
            name: "TanglaileCoreTests",
            dependencies: ["TanglaileCore"],
            // 跨设备备份夹具要随测试包一起走。
            // 逐个文件列出而不是 .copy("Fixtures")：目录会被原样拷成一个子目录，
            // 逐个文件拷才会落在 bundle 根下，Bundle.module 查找才稳定。
            resources: [
                .copy("Fixtures/android-backup.tlbak"),
                .copy("Fixtures/android-backup.expected.json"),
            ]
        ),
    ]
)