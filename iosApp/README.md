# DuoShell iOS (`iosApp`)

Universal iPad & iPhone SwiftUI host powered by the single-source `:shared` Kotlin Multiplatform + Compose Multiplatform framework (`DuoShellShared.framework`), `:terminal-view` (Skia/Skiko terminal emulator with CJK/emoji fallback), and `dev.duoime:duoime-embed` (bundled Chinese Pinyin / English / S2T dictionaries).

## Native Apple Capabilities
- **SSH Transport**: [`SwiftNioSshTransport.swift`](DuoShellIOS/SwiftNioSshTransport.swift) (`apple/swift-nio-ssh`) supporting interactive `xterm-256color` PTY allocation, live `WindowChangeRequest` resizes, password & Ed25519 private-key authentication, and keep-alive.
- **TOFU Host Key Verification**: [`TofuHostKeyStore.swift`](DuoShellIOS/TofuHostKeyStore.swift) persists SHA-256 SSH host key fingerprints per `host:port`, rejects mismatches with an actionable MITM warning, and supports explicit host-key reset from Host Manager.
- **Apple Keychain Secrets**: [`KeychainCredentialStore.swift`](DuoShellIOS/KeychainCredentialStore.swift) stores passwords, private keys, and passphrases using `Security.framework` (`kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`).
- **CryptoKit Ed25519**: [`CryptoKitEd25519KeyGenerator.swift`](DuoShellIOS/CryptoKitEd25519KeyGenerator.swift) generates standards-compliant `ssh-ed25519` public keys and `openssh-key-v1` PEM private keys and parses them into `NIOSSHPrivateKey`.
- **Hardware Keyboard Forwarding**: [`DuoShellContainerView.swift`](DuoShellIOS/DuoShellContainerView.swift) captures Magic Keyboard / Bluetooth `UIKit` key presses and forwards VT100/xterm sequences to `IosDuoShellSessionController`.
- **Universal Multitasking**: Full support for iPad Split View, Slide Over, Stage Manager, and all 4 iPad orientations (`UIRequiresFullScreen = false`, `UIApplicationSupportsMultipleScenes = true`).

## Local Build & Test (macOS + Xcode 16 + XcodeGen)

```bash
# 1. Build the static KMP framework for iOS Simulator (Apple Silicon)
./gradlew :shared:linkDebugFrameworkIosSimulatorArm64

# 2. Generate DuoShellIOS.xcodeproj from project.yml (single source of truth)
brew install xcodegen   # if not installed
(cd iosApp && xcodegen generate)

# 3. Build & run unit tests on iOS Simulator
xcodebuild test \
  -project iosApp/DuoShellIOS.xcodeproj \
  -scheme DuoShellIOS \
  -destination 'platform=iOS Simulator,name=iPhone 16' \
  CODE_SIGNING_ALLOWED=NO
```
