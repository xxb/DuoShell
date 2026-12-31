// MIT License
// Copyright (c) 2026 DuoShell Contributors

@testable import DuoShell
import DuoShellShared
import XCTest

private final class RecordingSshHandle: IosSshConnectionHandle {
    var sentPayloads: [Data] = []
    func sendBytes(bytes: KotlinByteArray) {
        sentPayloads.append(IosSshBridgesKt.byteArrayToNSData(bytes: bytes))
    }
    func resizePty(cols: Int32, rows: Int32) {}
    func disconnect() {}
    func execOutOfBand(
        command: String,
        timeoutMs: Int64,
        maxOutputBytes: Int32,
        onComplete: @escaping (IosOutOfBandExecResult) -> Void
    ) -> any IosOutOfBandStreamHandle {
        onComplete(IosOutOfBandExecResult(output: nil, errorMessage: "unused", timedOut: false))
        return NoOpOobStreamHandle()
    }
    func streamOutOfBandPty(
        command: String,
        cols: Int32,
        rows: Int32,
        connectTimeoutMs: Int32,
        onChunk: @escaping (KotlinByteArray) -> Void,
        onClosed: @escaping (IosOutOfBandStreamClose) -> Void
    ) -> any IosOutOfBandStreamHandle {
        onClosed(IosOutOfBandStreamClose(exitCode: 0, errorMessage: nil))
        return NoOpOobStreamHandle()
    }
}

private final class RecordingTransportFactory: IosSshTransportFactory {
    let handle = RecordingSshHandle()
    func connect(
        profile: HostProfile,
        secret: HostSecret?,
        initialCols: Int32,
        initialRows: Int32,
        onBytesReceived: @escaping (KotlinByteArray) -> Void,
        onStateChanged: @escaping (IosSshConnectionState, String?) -> Void
    ) -> any IosSshConnectionHandle {
        onStateChanged(.connected, "Connected")
        return handle
    }
}

final class IosSettingsBridgeTests: XCTestCase {
    func testPaletteCatalogFontClampingQuickInputsAndLiveFeedbackToggles() {
        let store = InMemorySettingsKeyValueStore(initial: [:])
        let repo = IosSettingsBridgeKt.createIosAppSettingsRepository(store: store)
        let bounds = IosSettingsBridgeKt.iosSettingsBounds()

        let palettes = IosSettingsBridgeKt.allIosTerminalPalettes()
        XCTAssertTrue(palettes.count >= 10)
        XCTAssertTrue(palettes.contains(where: { $0.isLight }))
        XCTAssertTrue(palettes.contains(where: { $0.isMonochrome }))
        XCTAssertTrue(palettes.contains(where: { !$0.isLight && !$0.isMonochrome }))
        XCTAssertFalse(bounds.defaultQuickInputs.isEmpty)

        // Visual theme updates & SwiftUI host theme metadata
        let themes = IosSettingsBridgeKt.allIosVisualThemes()
        XCTAssertEqual(themes.count, 4)
        IosSettingsBridgeKt.setIosVisualTheme(repo: repo, theme: .paperParchment)
        XCTAssertEqual(
            IosSettingsBridgeKt.currentAppSettings(repo: repo).visualTheme,
            .paperParchment
        )
        XCTAssertTrue(IosSettingsBridgeKt.isIosVisualThemeLight(theme: .paperParchment))
        XCTAssertTrue(IosSettingsBridgeKt.isIosVisualThemeLight(theme: .einkMonochrome))
        XCTAssertFalse(IosSettingsBridgeKt.isIosVisualThemeLight(theme: .neonLiquidGlass))
        XCTAssertFalse(IosSettingsBridgeKt.isIosVisualThemeLight(theme: .classicCharcoal))
        XCTAssertNotEqual(
            IosSettingsBridgeKt.iosThemeVoidBgArgb(theme: .einkMonochrome),
            IosSettingsBridgeKt.iosThemeVoidBgArgb(theme: .neonLiquidGlass)
        )

        // App language updates
        XCTAssertEqual(IosSettingsBridgeKt.allIosAppLanguages().count, 4)
        IosSettingsBridgeKt.setIosAppLanguage(repo: repo, language: .en)
        XCTAssertEqual(IosSettingsBridgeKt.currentAppSettings(repo: repo).appLanguage, .en)
        IosSettingsBridgeKt.setIosAppLanguage(repo: repo, language: .zhTw)
        XCTAssertEqual(IosSettingsBridgeKt.currentAppSettings(repo: repo).appLanguage, .zhTw)

        // Theme palette update persists through shared AppSettingsRepository
        IosSettingsBridgeKt.setIosTerminalColorScheme(repo: repo, scheme: .followVisualTheme)
        XCTAssertEqual(
            IosSettingsBridgeKt.currentAppSettings(repo: repo).terminalColorScheme,
            .followVisualTheme
        )
        IosSettingsBridgeKt.setIosTerminalColorScheme(repo: repo, scheme: .tokyoNight)
        XCTAssertEqual(
            IosSettingsBridgeKt.currentAppSettings(repo: repo).terminalColorScheme,
            .tokyoNight
        )

        // Font size clamps cleanly to AppSettingsRepository bounds (10..24pt)
        IosSettingsBridgeKt.setIosTerminalFontSizeSp(repo: repo, fontSizeSp: 4.0)
        XCTAssertEqual(
            IosSettingsBridgeKt.currentAppSettings(repo: repo).terminalFontSizeSp,
            bounds.minFontSizeSp
        )
        IosSettingsBridgeKt.setIosTerminalFontSizeSp(repo: repo, fontSizeSp: 99.0)
        XCTAssertEqual(
            IosSettingsBridgeKt.currentAppSettings(repo: repo).terminalFontSizeSp,
            bounds.maxFontSizeSp
        )
        IosSettingsBridgeKt.setIosTerminalFontSizeSp(repo: repo, fontSizeSp: 18.0)
        XCTAssertEqual(IosSettingsBridgeKt.currentAppSettings(repo: repo).terminalFontSizeSp, 18.0)

        // Custom DuoIME quick-input chips persist and sanitize blanks
        IosSettingsBridgeKt.setIosImeQuickInputs(repo: repo, inputs: ["git status", "  ", "ls -la"])
        XCTAssertEqual(
            IosSettingsBridgeKt.currentAppSettings(repo: repo).imeQuickInputs,
            ["git status", "ls -la"]
        )

        // Live haptic & key-click audio preferences
        IosSettingsBridgeKt.setIosHapticEnabled(repo: repo, enabled: false)
        IosSettingsBridgeKt.setIosSoundEnabled(repo: repo, enabled: true)
        let latest = IosSettingsBridgeKt.currentAppSettings(repo: repo)
        XCTAssertFalse(latest.hapticEnabled)
        XCTAssertTrue(latest.soundEnabled)

        let adapter = IosHostFeedbackAdapter(hapticsEnabled: true, enableKeyClickAudio: false)
        adapter.updatePreferences(hapticsEnabled: latest.hapticEnabled, keyClickAudioEnabled: latest.soundEnabled)
        XCTAssertFalse(adapter.hapticsEnabled)
        XCTAssertTrue(adapter.keyClickAudioEnabled)
        // Must not crash when invoked with disabled haptics
        adapter.performLongPressHaptic()
    }

    func testScrollTerminalLinesHandlesLocalScrollbackAndRemoteSgrWheel() {
        let factory = RecordingTransportFactory()
        let controller = IosDuoShellSessionController(
            transportFactory: factory,
            credentialStore: InMemoryIosCredentialStoreBridge(),
            profileStore: InMemorySettingsKeyValueStore(initial: [:])
        )
        defer { controller.dispose() }

        // Local primary scrollback
        for idx in 1...60 {
            controller.emulator.processText(text: "line-\(idx)\r\n")
        }
        XCTAssertEqual(controller.emulator.scrollOffset, 0)

        IosSshBridgesKt.scrollTerminalLines(controller: controller, deltaLines: 8)
        XCTAssertEqual(controller.emulator.scrollOffset, 8)

        IosSshBridgesKt.scrollTerminalLines(controller: controller, deltaLines: -3)
        XCTAssertEqual(controller.emulator.scrollOffset, 5)

        // Connected + SGR 1006 mouse-wheel tracking (e.g. tmux/neovim/btop) emits SGR wheel packets
        let profile = HostProfile(
            id: "test-host",
            alias: "demo",
            host: "example.invalid",
            port: 22,
            username: "tester",
            authMethod: .password,
            startupCommand: "",
            fallbackHosts: [],
            vaultKeyPath: nil
        )
        controller.connect(profile: profile)
        controller.emulator.processText(text: "\u{1B}[?1000h\u{1B}[?1006h")
        XCTAssertTrue(IosSshBridgesKt.isRemoteWheelActive(controller: controller))

        IosSshBridgesKt.scrollTerminalLines(controller: controller, deltaLines: 2)
        XCTAssertEqual(factory.handle.sentPayloads.count, 2)
        let firstPacket = String(data: factory.handle.sentPayloads[0], encoding: .utf8) ?? ""
        XCTAssertTrue(firstPacket.hasPrefix("\u{1B}[<64;"))
        XCTAssertTrue(firstPacket.hasSuffix("M"))

        // Kitty keyboard disambiguation (ESC[>1u) + DECCKM (ESC[?1h) via live IosSessionGamepadSink
        factory.handle.sentPayloads.removeAll()
        controller.emulator.processText(text: "\u{1B}[?1h\u{1B}[>1u")
        let settingsRepo = IosSettingsBridgeKt.createIosAppSettingsRepository(
            store: InMemorySettingsKeyValueStore(initial: [:])
        )
        let sink = IosSessionGamepadSink(sessionController: controller, settingsRepo: settingsRepo, onQuickMenu: {})
        let bridge = GamepadControllerBridge(sink: sink)
        bridge.handleButton(.buttonB, pressed: true)
        bridge.handleButton(.dpadUp, pressed: true)
        XCTAssertEqual(factory.handle.sentPayloads, [Data("\u{1B}[27u".utf8), Data("\u{1B}[A".utf8)])

        var swallowNextWake = true
        let wakeSink = IosSessionGamepadSink(
            sessionController: controller,
            settingsRepo: settingsRepo,
            onQuickMenu: {},
            onHardwareInteraction: {
                let wasSleeping = swallowNextWake
                swallowNextWake = false
                return wasSleeping
            }
        )
        let wakeBridge = GamepadControllerBridge(sink: wakeSink)
        factory.handle.sentPayloads.removeAll()
        wakeBridge.handleButton(.buttonB, pressed: true)
        XCTAssertTrue(factory.handle.sentPayloads.isEmpty)
        wakeBridge.handleButton(.buttonB, pressed: true)
        XCTAssertEqual(factory.handle.sentPayloads, [Data("\u{1B}[27u".utf8)])

        // Verify Vision.framework linkage & persistent learning status inside DuoShellShared.framework
        XCTAssertEqual(IosUserLearningStorageKt.iosHandwritingEngineStatusName(), "READY")
        XCTAssertEqual(IosUserLearningStorageKt.iosLearningStorageStatusLabel(), "Persistent")
    }
}
