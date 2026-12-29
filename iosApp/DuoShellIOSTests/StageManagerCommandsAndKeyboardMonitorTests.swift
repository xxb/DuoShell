// MIT License
// Copyright (c) 2026 DuoShell Contributors

@testable import DuoShell
import DuoShellShared
import Foundation
import XCTest

private final class FakeHardwareKeyboardBackend: HardwareKeyboardBackend {
    var isKeyboardConnected: Bool = false
    private var handler: ((Bool) -> Void)?

    func observeConnectionChanges(onChanged: @escaping (Bool) -> Void) -> [NSObjectProtocol] {
        handler = onChanged
        return []
    }

    func removeObservers(_ observers: [NSObjectProtocol]) {
        handler = nil
    }

    func simulateConnectionChange(_ connected: Bool) {
        isKeyboardConnected = connected
        handler?(connected)
    }
}

final class StageManagerCommandsAndKeyboardMonitorTests: XCTestCase {
    func testHardwareKeyboardMonitorAutoCollapsesPreservesOverrideAndRestores() {
        let backend = FakeHardwareKeyboardBackend()
        var transitions: [Bool] = []
        let monitor = HardwareKeyboardPresenceMonitor(
            backend: backend,
            autoHidePreferenceEnabled: true,
            onAutoHideChanged: { transitions.append($0) }
        )
        defer { monitor.stop() }

        monitor.start()
        XCTAssertEqual(transitions, [false])
        XCTAssertFalse(monitor.shouldAutoHideDeck)

        // Connect Magic Keyboard -> emits single true transition
        backend.simulateConnectionChange(true)
        XCTAssertEqual(transitions, [false, true])
        XCTAssertTrue(monitor.shouldAutoHideDeck)

        // Redundant connect notification does NOT re-emit (preserves manual ⌨ DuoIME summon)
        backend.simulateConnectionChange(true)
        XCTAssertEqual(transitions, [false, true])

        // Disabling preference restores on-screen deck while keyboard stays attached
        monitor.setAutoHidePreferenceEnabled(false)
        XCTAssertEqual(transitions, [false, true, false])
        XCTAssertFalse(monitor.shouldAutoHideDeck)

        // Re-enabling preference while keyboard is still connected auto-hides again
        monitor.setAutoHidePreferenceEnabled(true)
        XCTAssertEqual(transitions, [false, true, false, true])

        // Disconnecting keyboard restores on-screen deck
        backend.simulateConnectionChange(false)
        XCTAssertEqual(transitions, [false, true, false, true, false])
    }

    func testAutoHidePreferencePersistenceAndMultiTabFontCommands() {
        let store = InMemorySettingsKeyValueStore(initial: [:])
        XCTAssertTrue(IosSettingsBridgeKt.getIosAutoHideHardwareKeyboard(store: store))
        IosSettingsBridgeKt.setIosAutoHideHardwareKeyboard(store: store, enabled: false)
        XCTAssertFalse(IosSettingsBridgeKt.getIosAutoHideHardwareKeyboard(store: store))

        let repo = IosSettingsBridgeKt.createIosAppSettingsRepository(store: store)
        let controller = IosDuoShellSessionController(
            transportFactory: nil,
            credentialStore: InMemoryIosCredentialStoreBridge(),
            profileStore: store
        )
        defer { controller.dispose() }

        let actions = DuoShellWindowActions(
            newTab: { _ = controller.createLocalTab(title: nil) },
            closeTab: { controller.closeActiveTab() },
            selectTabIndex: { idx in controller.selectTabAtIndex(index: Int32(idx)) },
            openHosts: {},
            openSettings: {},
            clearTerminal: { controller.clearActiveTerminal() },
            fontSizeUp: {
                let cur = IosSettingsBridgeKt.currentAppSettings(repo: repo).terminalFontSizeSp
                IosSettingsBridgeKt.setIosTerminalFontSizeSp(repo: repo, fontSizeSp: cur + 1.0)
            },
            fontSizeDown: {
                let cur = IosSettingsBridgeKt.currentAppSettings(repo: repo).terminalFontSizeSp
                IosSettingsBridgeKt.setIosTerminalFontSizeSp(repo: repo, fontSizeSp: cur - 1.0)
            },
            fontSizeReset: {
                let defSp = IosSettingsBridgeKt.iosSettingsBounds().defaultFontSizeSp
                IosSettingsBridgeKt.setIosTerminalFontSizeSp(repo: repo, fontSizeSp: defSp)
            }
        )

        XCTAssertEqual(controller.tabsSnapshot().count, 1)
        actions.newTab()
        actions.newTab()
        XCTAssertEqual(controller.tabsSnapshot().count, 3)

        actions.selectTabIndex(0)
        XCTAssertTrue(controller.tabsSnapshot()[0].isActive)

        actions.closeTab()
        XCTAssertEqual(controller.tabsSnapshot().count, 2)

        actions.clearTerminal()

        let startFont = IosSettingsBridgeKt.currentAppSettings(repo: repo).terminalFontSizeSp
        actions.fontSizeUp()
        XCTAssertEqual(IosSettingsBridgeKt.currentAppSettings(repo: repo).terminalFontSizeSp, startFont + 1.0)
        actions.fontSizeDown()
        XCTAssertEqual(IosSettingsBridgeKt.currentAppSettings(repo: repo).terminalFontSizeSp, startFont)
        actions.fontSizeUp()
        actions.fontSizeUp()
        actions.fontSizeReset()
        XCTAssertEqual(
            IosSettingsBridgeKt.currentAppSettings(repo: repo).terminalFontSizeSp,
            IosSettingsBridgeKt.iosSettingsBounds().defaultFontSizeSp
        )
    }
}
