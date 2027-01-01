# DuoShell Agent Guidelines

## Repository Modules
- `:app` — Android Cyberdeck UI, Multi-Touch Ortholinear Deck, Android Keystore SSH Vault, JSch session manager, foreground keep-alive service, and DuoIME host integration (`dev.duoshell.app.ime.duo`).
- `:shared` — Kotlin Multiplatform + Compose Multiplatform shared module for layouts, settings, deck models, SSH contracts, and DuoIME embed host (`DuoShellShared.framework` for iOS).
- `:terminal-view` — Pure Kotlin Multiplatform + Compose Canvas VT100/xterm-256/TrueColor terminal emulator.
- `iosApp/` — Universal iPad & iPhone SwiftUI host powered by `:shared`, `apple/swift-nio-ssh`, Keychain, and CryptoKit Ed25519 (`iosApp/project.yml` is the single source of truth).

## DuoIME Single-Source Boundary
- All IME engine, keyboard UI, candidate navigation, handwriting, voice, and system-IME improvements belong in the upstream `xxb/DuoIME` repository (consumed via `dev.duoime:*` modular artifacts in `gradle/libs.versions.toml`).
- DuoShell only owns host integration (`app/src/main/java/dev/duoshell/app/ime/duo/`, `shared/src/commonMain/kotlin/dev/duoshell/app/ime/duo/`, and `shared/src/iosMain/kotlin/dev/duoshell/app/ime/duo/`), mode selection, terminal byte routing, and the legacy classic deck UI fallback.
- Never fork or shadow `dev.duoime.*` packages in DuoShell, re-add `:ime-core`, vendor DuoIME `.aar`/`.so` binaries, instantiate `KeyboardController(` / `KeyboardControllerConfig(` directly outside `DuoImeRuntime.createKeyboardController(...)` on Android (or the single-entry `shared/src/iosMain/kotlin/dev/duoshell/app/ime/duo/IosDuoImeRuntime.kt` factory on iOS, where Android-only `duoime-runtime` is unavailable), or commit `useLocalDuoIme=true` (`local.properties` or `-PuseLocalDuoIme=true` may be used strictly for local co-development).
- Automated checks in `scripts/check_duoime_boundary.sh` enforce this boundary in `scripts/check.sh` and CI.
- To keep standalone `dev.duoime.app` on a connected Android device in version lockstep with `gradle/libs.versions.toml`, run `bash scripts/sync_device_duoime.sh --device <adb-serial> --install` (or omit `--device` when a single device is attached).

## Mandatory Pre-Push Gate
Always run `bash scripts/check.sh` in your assigned repository/worktree **before** `git push` or opening/updating a pull request:
```bash
bash scripts/check.sh
```
- If `ktlintCheck` reports formatting issues, run `./gradlew ktlintFormat` (passing `-Pandroid.aapt2FromMavenOverride="$ANDROID_HOME/build-tools/34.0.0/aapt2"` automatically on NixOS if needed), inspect the diff, and re-run `bash scripts/check.sh`.
- Fix all `ktlint`, `detekt`, `shellcheck`, unit-test, and Android Lint (`:app:lintDebug`) failures locally so PRs pass GitHub Actions on the first push.

## Worktree Cleanliness
- Never commit secrets, keystores (`*.jks`, `*.p12`, `*.keystore`), APKs, `local.properties`, generated Xcode projects (`iosApp/DuoShellIOS.xcodeproj/`), or untracked temporary/build files.
- `git status --porcelain` must remain clean after running `bash scripts/check.sh` and CI verification (do not create or modify `local.properties` inside git worktrees).

## Conventional Commits & On-Demand Release
- Pull requests are squash-merged to `main` using Conventional Commit titles:
  - `feat:` bumps minor version on the next release.
  - `fix:` / `perf:` / `refactor:` / `build(deps):` bumps patch version on the next release.
  - `ci:` / `docs:` / `chore:` / `test:` / `style:` is ignored when scanning commits since the last tag.
- `.github/workflows/release.yml` runs on-demand via `workflow_dispatch` (default `release_as: auto` derives SemVer from Conventional Commits since the last `v*.*.*` tag; `build_ios: true` builds the unsigned arm64 iOS IPA) or when pushing a `vX.Y.Z` tag — it publishes `DuoShell-vX.Y.Z-release.apk`, optional `DuoShell-vX.Y.Z-ios-unsigned.ipa`, and unified `SHA256SUMS.txt` without building on every push to `main`.
- When a release includes an iOS IPA, `update-altstore-source` (and the standalone `.github/workflows/altstore-source.yml` workflow on `release` events or `workflow_dispatch`) runs `.github/scripts/publish_altstore_pages.sh` and `scripts/generate_altstore_source.py` to publish `altstore-source.json`, `icon.png`, `.nojekyll`, and `index.html` to the orphan `gh-pages` branch.
- Pure documentation-only changes should use `docs: ...` and avoid touching code/build files so PR CI is automatically skipped.

## Cloud CI (GitHub-Hosted)
- `.github/workflows/ci.yml` runs on `pull_request` to `main` (and `workflow_dispatch`) using pure GitHub-hosted runners (`ubuntu-latest` and `macos-latest`) and automatically detects PR scope from changed files:
  - `Build & Unit Tests` (`ubuntu-latest`) runs fast checks (`ktlintCheck`, `detekt`, `shellcheck`, `check_duoime_boundary.sh`), `testDebugUnitTest`, `:app:lintDebug`, and `assembleDebug` using fixed CI version metadata (`-PappVersionName=0.0.0-ci -PappVersionCode=1`).
  - Automatically runs `assembleRelease` (R8 pre-check) and `scripts/verify_release_apk.sh` when ProGuard rules, Gradle build scripts, or `gradle/libs.versions.toml` change.
  - Automatically runs `Instrumentation Smoke (Emulator)` (`ubuntu-latest`) when `androidTest` suites, `AndroidManifest.xml`, SSH vault/keep-alive classes, or multi-touch/splitter components change (or via `workflow_dispatch` with `run_emulator: true`).
  - Automatically runs `KMP iOS Verify` (`macos-latest`) when `:terminal-view`, `:shared`, `iosApp/`, Gradle wrapper/build configs, or `ci.yml` change (or via `workflow_dispatch` with `run_ios: true`), verifying Kotlin/Native iOS simulator tests, `DuoShellShared.framework` linking, arm64 compilation, and `xcodebuild test` for `DuoShellIOSTests`.
  - Conditionally runs the `needs_ios_ipa` pre-check (`:shared:linkReleaseFrameworkIosArm64` + `scripts/package_ios_unsigned_ipa.sh` + `scripts/verify_release_ipa.sh`) inside `KMP iOS Verify` when `iosApp/project.yml`, `Info.plist`, `Assets.xcassets/`, IPA scripts, or `.github/workflows/release.yml` change (or via `workflow_dispatch` with `run_ios: true`).
