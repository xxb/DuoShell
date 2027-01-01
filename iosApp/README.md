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

## Unsigned Release IPA & Sideloading

GitHub Releases publish an **unsigned** physical-device (`arm64`) archive named `DuoShell-vX.Y.Z-ios-unsigned.ipa` (built by `.github/workflows/release.yml` with dynamic SemVer and build-number injection via `DUOSHELL_MARKETING_VERSION` and `DUOSHELL_BUILD_VERSION`).

### Installing on iPhone / iPad
Because the `.ipa` is unsigned, Safari cannot install it directly. Use one of:
- **SideStore** (recommended for PC-free updates & 7-day refreshes after initial setup)
- **AltStore** or **Sideloadly** (sign over Wi-Fi/USB with a free or paid Apple ID)
- **TrollStore** (on compatible iOS/iPadOS versions, permanent install without re-signing)
- **Self-signing** with your own Apple Developer certificate (`codesign` / `ios-deploy` / Xcode)

> Free Apple IDs require re-signing every 7 days. DuoShell iOS uses no paid-only entitlements (no Push, iCloud, or App Groups), so SSH, Keychain, Ed25519, hardware keyboards, gamepads, and iPad multitasking all work with free sideloading.

### Local Packaging & Verification (macOS)

```bash
# Build Release DuoShellShared.framework, compile unsigned arm64 Release app,
# archive Payload/DuoShell.app, and run verify_release_ipa.sh
bash scripts/package_ios_unsigned_ipa.sh \
  --version-name 0.1.0 \
  --version-code 100000 \
  --output dist/DuoShell-v0.1.0-ios-unsigned.ipa

# Standalone verification (works on both Linux and macOS)
bash scripts/verify_release_ipa.sh dist/DuoShell-v0.1.0-ios-unsigned.ipa \
  --expected-version 0.1.0 \
  --expected-build 100000
```

### One-Tap SideStore / AltStore Source

An orphan `gh-pages` branch hosts the auto-generated AltStore/SideStore source JSON, app icon, and dark landing page (updated by `.github/workflows/release.yml` and `.github/workflows/altstore-source.yml`):

- **Landing page**: `https://xxb.github.io/DuoShell/`
- **Source JSON URL**: `https://xxb.github.io/DuoShell/altstore-source.json`
- **Raw `gh-pages` fallback**: `https://raw.githubusercontent.com/xxb/DuoShell/gh-pages/altstore-source.json`

> **One-Time GitHub Pages Setup**: After merging and running the source publisher once (creating `gh-pages`), enable Pages in GitHub under **Settings → Pages → Build and deployment → Deploy from a branch → `gh-pages` / `(root)`**.

```bash
# Local dry-run against GitHub Releases API (does not push or touch git state)
bash .github/scripts/publish_altstore_pages.sh --repo xxb/DuoShell --dry-run
```
