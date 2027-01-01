# DuoShell

**DuoShell** is a cross-platform Kotlin Multiplatform + Jetpack/Compose Multiplatform **Cyberdeck split-thumb SSH client** built for Android tablets, dual-screen handhelds, E-Ink secondary displays, and iPad/iPhone (`iosApp/`) — engineered to drive AI Agent CLIs (`agy`, Claude Code, `tmux`, Neovim) at full speed.

## Highlights

- **100% Vertical Viewport & Flexible Ergonomics**:
  - Supports landscape triptych Cyberdeck layout (`[Left Deck | Center Terminal | Right Deck]`), dual-screen presentation hosts, portrait/one-handed handheld modes, and E-Ink tuned monochrome/color profiles.
  - Lockable drag rails (`🔒/🔓`) resize deck widths, thumb keypad height, and bottom inset in real time with dynamic `SIGWINCH` (`setPtySize`) updates to remote TUIs (`cols × rows`).
- **Zero-Latency Multi-Touch Ortholinear Keypads**:
  - Custom `PointerId`-isolated touch matrix triggers key input, highlight, and haptics on frame 0 of pointer down.
  - Supports true two-thumb rollover, cross-deck `L1` layer hold (code symbols/brackets + Numpad + Inverted-T arrows), and optional upward flick for secondary symbols.
- **Modular Upstream Chinese IME (`dev.duoime:*`)**:
  - Consumes the open-source [`xxb/DuoIME`](https://github.com/xxb/DuoIME) modular SDK from the public static Maven repository for Quanpin / Xiaohe Shuangpin, Simplified/Traditional switching, and optional handwriting/voice capabilities without forking IME code.
- **Pure-Kotlin Multiplatform Terminal Engine (`:terminal-view`)**:
  - Supports 24-bit TrueColor, xterm-256 palette, streaming UTF-8, East Asian `WcWidth` CJK double-width alignment, Braille/Box-Drawing single-width TUI protection, Alternate Screen (`?1049h`), DSR cursor queries (`CSI 6n`), Bracketed Paste (`?2004h`), SGR Vertical & Horizontal Mouse Wheel (`64`–`67`), OSC 52 clipboard, and `OSC 777;duoshell;download` (`scripts/ds-get`).
- **Cross-Platform Native Security & Transport**:
  - **Android (`:app`)**: `com.github.mwiede:jsch` + BouncyCastle (`Ed25519`, `RSA`, `ECDSA`), hardware-backed **Android Keystore (`AES-256-GCM`)** credential vault, and `ForegroundService` keep-alive.
  - **iOS (`iosApp/`)**: Universal iPad & iPhone SwiftUI host embedding `DuoShellShared.framework`, `apple/swift-nio-ssh`, Apple Keychain storage, TOFU host-key verification, CryptoKit Ed25519 key generation, and hardware keyboard forwarding.
- **0-KB Pure-Canvas Cyber Theater Bay**:
  - Switchable pure-vector ambient themes reacting to live terminal activity and key strikes with smart auto-rotation and strict idle hibernation when hidden or backgrounded.

## Module Structure

- [`:app`](app/) — Android Cyberdeck UI, Multi-Touch Ortholinear Deck, Android Keystore Vault, JSch SSH Session Manager, Foreground Keep-Alive Service, and data-driven layout ([`default_deck.json`](shared/src/commonMain/assets/layouts/default_deck.json)).
- [`:shared`](shared/) — Kotlin Multiplatform + Compose Multiplatform shared layer (`DuoShellShared.framework` for iOS) unifying layouts, settings, deck models, SSH contracts, and DuoIME embed host.
- [`:terminal-view`](terminal-view/) — Pure Kotlin Multiplatform + Compose Canvas VT100 / xterm-256 / TrueColor / CJK terminal emulator.
- [`iosApp/`](iosApp/) — Universal iPad & iPhone SwiftUI host generated from [`iosApp/project.yml`](iosApp/project.yml) via XcodeGen.
- [`scripts/`](scripts/) — Local verification (`check.sh`, `check_duoime_boundary.sh`), release APK verification (`verify_release_apk.sh`), remote download helper (`ds-get`), and generic device DuoIME lockstep helper (`sync_device_duoime.sh`).

## Building & Testing

```bash
# Run static checks (ShellCheck, DuoIME boundary, ktlint, detekt) and unit tests
bash scripts/check.sh

# Assemble Android debug APK and run JVM unit tests
./gradlew testDebugUnitTest assembleDebug
```

For iOS build & Simulator tests (macOS + Xcode 16 + XcodeGen), see [`iosApp/README.md`](iosApp/README.md).

> **NixOS Note**: When building against a read-only `/nix/store` Android SDK, pass `-Pandroid.aapt2FromMavenOverride="$ANDROID_HOME/build-tools/34.0.0/aapt2"` (or place `android.aapt2FromMavenOverride=...` in untracked `local.properties`).

## Versioning & Releases

- **SemVer & Build Number (`versionCode`)**: Release tags follow `vMAJOR.MINOR.PATCH`. Both Gradle (`app/build.gradle.kts`) and `.github/scripts/semver.sh` compute `versionCode = major * 100_000_000 + minor * 100_000 + patch * 100 + offset`, where `offset` is `0` on release tags and `1..99` on untagged commits since the latest tag. The same `versionName` and `versionCode` are injected into both Android and iOS release artifacts (`CFBundleShortVersionString` / `CFBundleVersion`).
- **On-Demand Dual-Platform Releases**: `.github/workflows/release.yml` runs via `workflow_dispatch` (`release_as`: `auto | patch | minor | major | X.Y.Z`, `build_ios`: `true` by default) or by pushing a `vX.Y.Z` tag. Each release publishes:
  - `DuoShell-vX.Y.Z-release.apk` — persistently signed, R8-optimized Android APK (`dev.duoshell.app`).
  - `DuoShell-vX.Y.Z-ios-unsigned.ipa` — unsigned physical-device (`arm64`) iOS/iPadOS IPA (`dev.duoshell.ios`), unless `build_ios=false`.
  - `SHA256SUMS.txt` — unified SHA-256 checksums for all published binaries.
- **iOS / iPadOS Sideloading**: The published `.ipa` is intentionally **unsigned** so anyone can audit the build and sign it with their own account. It cannot be installed directly from Safari; install it via **SideStore**, **AltStore**, **Sideloadly**, **TrollStore**, or re-sign it with your own Apple Developer certificate (free Apple IDs require re-signing every 7 days). See [`iosApp/README.md`](iosApp/README.md) for details.
- **SideStore / AltStore Source (`gh-pages`)**: Releases automatically maintain an AltStore/SideStore-compatible source and one-tap landing page on the orphan `gh-pages` branch via `.github/scripts/publish_altstore_pages.sh` and `.github/workflows/altstore-source.yml`:
  - Landing page (one-tap **Add to SideStore** / **Add to AltStore**): `https://xxb.github.io/DuoShell/`
  - Source JSON URL: `https://xxb.github.io/DuoShell/altstore-source.json`
  - Raw fallback URL: `https://raw.githubusercontent.com/xxb/DuoShell/gh-pages/altstore-source.json`
- **Conventional Commit Auto-Bump (`release_as: auto`)**: `BREAKING CHANGE` / `!` bumps `major`, `feat:` bumps `minor`, `fix:` / `perf:` / `refactor:` / `revert:` / `build(deps):` bumps `patch`, and `docs:` / `ci:` / `chore:` / `test:` / `style:` do not trigger a bump.

## License

Released under the [MIT License](LICENSE).
