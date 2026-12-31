// MIT License
// Copyright (c) 2026 DuoShell Contributors

import DuoShellShared
import SwiftUI

/// Process-wide singleton holding thread-safe shared services (`NSUserDefaultsSettingsStore`,
/// `AppSettingsRepository`, `TofuHostKeyStore`, `KeychainCredentialStore`, and
/// `SwiftNioSshTransportFactory`) so multiple iPadOS Stage Manager / Split View windows share
/// synchronized settings, TOFU host keys, and one NIO event-loop group.
final class DuoShellSharedServices {
    static let shared = DuoShellSharedServices()

    let settingsStore: SettingsKeyValueStore
    let settingsRepo: AppSettingsRepository
    let tofuStore: TofuHostKeyStore
    let credentialStore: KeychainCredentialStore
    let transportFactory: SwiftNioSshTransportFactory

    private init() {
        let store = NSUserDefaultsSettingsStore(userDefaults: .standard)
        let repo = IosSettingsBridgeKt.createIosAppSettingsRepository(store: store)
        let tofu = TofuHostKeyStore(userDefaults: .standard)
        let keychain = KeychainCredentialStore()
        let transport = SwiftNioSshTransportFactory(tofuStore: tofu)
        self.settingsStore = store
        self.settingsRepo = repo
        self.tofuStore = tofu
        self.credentialStore = keychain
        self.transportFactory = transport
    }
}

/// Focused-window command actions routed strictly to the active iPadOS Stage Manager window via
/// UIKit `UIKeyCommand` responder chain and SwiftUI `@FocusedValue` (capturing `[weak runtime]`
/// to avoid any retain cycle).
struct DuoShellWindowActions {
    let newTab: () -> Void
    let closeTab: () -> Void
    let selectTabIndex: (Int) -> Void
    let openHosts: () -> Void
    let openSettings: () -> Void
    let clearTerminal: () -> Void
    let fontSizeUp: () -> Void
    let fontSizeDown: () -> Void
    let fontSizeReset: () -> Void
}

private struct DuoShellWindowActionsKey: FocusedValueKey {
    typealias Value = DuoShellWindowActions
}

extension FocusedValues {
    var duoShellWindowActions: DuoShellWindowActions? {
        get { self[DuoShellWindowActionsKey.self] }
        set { self[DuoShellWindowActionsKey.self] = newValue }
    }
}

/// Window-scoped runtime owning an independent multi-tab `IosDuoShellSessionController`, live
/// `IosHostFeedbackAdapter`, `IosDeckVisibilityController`, `IosModalHostController`,
/// `IosNativeHostModalBridge`, `HardwareKeyboardPresenceMonitor`, and `GamepadControllerBridge`.
final class DuoShellIosHostRuntime: ObservableObject {
    weak static var activeSceneRuntime: DuoShellIosHostRuntime?

    @Published var isModalPresented: Bool = false
    @Published var gamepadShortcutsEnabled: Bool = true
    @Published var isLightTheme: Bool = false
    @Published var voidBgArgb: Int64 = 0xFF080711

    let services: DuoShellSharedServices
    let feedbackBridge: IosHostFeedbackAdapter
    let sessionController: IosDuoShellSessionController
    let deckVisibilityController: IosDeckVisibilityController
    let modalController: IosModalHostController
    let hostModalBridge: IosNativeHostModalBridge
    private(set) var gamepadBridge: GamepadControllerBridge!
    private(set) var keyboardMonitor: HardwareKeyboardPresenceMonitor!

    private var settingsSubscription: (any IosBridgeSubscription)?
    private var hwKbPrefSubscription: (any IosBridgeSubscription)?
    private var modalSubscription: (any IosBridgeSubscription)?

    init(
        services: DuoShellSharedServices = .shared,
        hardwareKeyboardBackend: any HardwareKeyboardBackend = SystemHardwareKeyboardBackend()
    ) {
        self.services = services
        let initialSettings = IosSettingsBridgeKt.currentAppSettings(repo: services.settingsRepo)
        self.gamepadShortcutsEnabled = initialSettings.gamepadTerminalShortcutsEnabled
        self.isLightTheme = IosSettingsBridgeKt.isIosVisualThemeLight(theme: initialSettings.visualTheme)
        self.voidBgArgb = IosSettingsBridgeKt.iosThemeVoidBgArgb(theme: initialSettings.visualTheme)
        let feedback = IosHostFeedbackAdapter(
            hapticsEnabled: initialSettings.hapticEnabled,
            enableKeyClickAudio: initialSettings.soundEnabled
        )
        let controller = IosDuoShellSessionController(
            transportFactory: services.transportFactory,
            credentialStore: services.credentialStore,
            profileStore: services.settingsStore
        )
        let deckVisibility = IosDeckVisibilityController()
        let modals = IosModalHostController()
        let modalBridge = IosNativeHostModalBridge(
            credentialStore: services.credentialStore,
            tofuStore: services.tofuStore
        )
        self.feedbackBridge = feedback
        self.sessionController = controller
        self.deckVisibilityController = deckVisibility
        self.modalController = modals
        self.hostModalBridge = modalBridge

        let sink = IosSessionGamepadSink(
            sessionController: controller,
            settingsRepo: services.settingsRepo,
            onQuickMenu: { [weak modals] in
                modals?.toggleHostManager()
            },
            onHardwareInteraction: { [weak modals] in
                modals?.notifyHardwareInteraction() ?? false
            },
            onAdjustFontSize: { [weak self] deltaSp in
                self?.adjustFontSize(deltaSp: deltaSp)
            }
        )
        self.gamepadBridge = GamepadControllerBridge(sink: sink, initiallyEnabled: false)

        let autoHidePref = IosSettingsBridgeKt.getIosAutoHideHardwareKeyboard(store: services.settingsStore)
        self.keyboardMonitor = HardwareKeyboardPresenceMonitor(
            backend: hardwareKeyboardBackend,
            autoHidePreferenceEnabled: autoHidePref
        ) { [weak deckVisibility] autoHideActive in
            deckVisibility?.setHardwareKeyboardAutoHide(autoHideActive: autoHideActive)
        }

        self.settingsSubscription = IosSettingsBridgeKt.observeSettings(repo: services.settingsRepo) { [weak self, weak feedback] updated in
            feedback?.updatePreferences(
                hapticsEnabled: updated.hapticEnabled,
                keyClickAudioEnabled: updated.soundEnabled
            )
            self?.gamepadShortcutsEnabled = updated.gamepadTerminalShortcutsEnabled
            self?.isLightTheme = IosSettingsBridgeKt.isIosVisualThemeLight(theme: updated.visualTheme)
            self?.voidBgArgb = IosSettingsBridgeKt.iosThemeVoidBgArgb(theme: updated.visualTheme)
        }
        let storeRef = services.settingsStore
        self.hwKbPrefSubscription = IosSettingsBridgeKt.observeIosAutoHideHardwareKeyboard { [weak self] in
            let enabled = IosSettingsBridgeKt.getIosAutoHideHardwareKeyboard(store: storeRef)
            self?.keyboardMonitor.setAutoHidePreferenceEnabled(enabled)
        }
        self.modalSubscription = IosModalBridgesKt.observeModalPresentation(controller: modals) { [weak self] presented in
            self?.isModalPresented = presented.boolValue
        }
    }

    private func performWindowAction(_ action: (DuoShellIosHostRuntime) -> Void) {
        if modalController.notifyHardwareInteraction() {
            return
        }
        action(self)
    }

    func makeFocusedActions() -> DuoShellWindowActions {
        DuoShellWindowActions(
            newTab: { [weak self] in self?.performWindowAction { _ = $0.sessionController.createLocalTab(title: nil) } },
            closeTab: { [weak self] in self?.performWindowAction { $0.sessionController.closeActiveTab() } },
            selectTabIndex: { [weak self] idx in self?.performWindowAction { $0.sessionController.selectTabAtIndex(index: Int32(idx)) } },
            openHosts: { [weak self] in self?.performWindowAction { $0.openHostManager() } },
            openSettings: { [weak self] in self?.performWindowAction { $0.openSettings() } },
            clearTerminal: { [weak self] in self?.performWindowAction { $0.sessionController.clearActiveTerminal() } },
            fontSizeUp: { [weak self] in self?.performWindowAction { $0.adjustFontSize(deltaSp: 1.0) } },
            fontSizeDown: { [weak self] in self?.performWindowAction { $0.adjustFontSize(deltaSp: -1.0) } },
            fontSizeReset: { [weak self] in self?.performWindowAction { $0.resetFontSize() } }
        )
    }

    func adjustFontSize(deltaSp: Float) {
        IosSettingsBridgeKt.adjustIosTerminalFontSize(
            repo: services.settingsRepo,
            deltaSp: deltaSp,
            modalController: modalController
        )
    }

    func resetFontSize() {
        IosSettingsBridgeKt.resetIosTerminalFontSize(
            repo: services.settingsRepo,
            modalController: modalController
        )
    }

    func openHostManager() {
        DispatchQueue.main.async { [weak self] in
            self?.modalController.openHostManager()
        }
    }

    func openSettings() {
        DispatchQueue.main.async { [weak self] in
            self?.modalController.openSettings()
        }
    }

    deinit {
        if Self.activeSceneRuntime === self {
            Self.activeSceneRuntime = nil
        }
        settingsSubscription?.cancel()
        hwKbPrefSubscription?.cancel()
        modalSubscription?.cancel()
        keyboardMonitor?.stop()
        gamepadBridge?.stopObservingControllers()
        sessionController.dispose()
    }
}

private struct DuoShellWindowCommands: Commands {
    @FocusedValue(\.duoShellWindowActions) private var focusedActions

    private var resolvedActions: DuoShellWindowActions? {
        focusedActions ?? DuoShellIosHostRuntime.activeSceneRuntime?.makeFocusedActions()
    }

    var body: some Commands {
        CommandGroup(replacing: .newItem) {
            Button("New Tab") { resolvedActions?.newTab() }
                .keyboardShortcut("t", modifiers: .command)
                .disabled(resolvedActions == nil)
            Button("Close Tab") { resolvedActions?.closeTab() }
                .keyboardShortcut("w", modifiers: .command)
                .disabled(resolvedActions == nil)
        }

        CommandGroup(replacing: .appSettings) {
            Button("Settings...") { resolvedActions?.openSettings() }
                .keyboardShortcut(",", modifiers: .command)
                .disabled(resolvedActions == nil)
        }

        CommandMenu("Session") {
            Button("SSH Hosts...") { resolvedActions?.openHosts() }
                .keyboardShortcut("k", modifiers: .command)
                .disabled(resolvedActions == nil)
            Button("Clear Terminal") { resolvedActions?.clearTerminal() }
                .keyboardShortcut("l", modifiers: .command)
                .disabled(resolvedActions == nil)
            Divider()
            Button("Increase Font Size") { resolvedActions?.fontSizeUp() }
                .keyboardShortcut("=", modifiers: .command)
                .disabled(resolvedActions == nil)
            Button("Decrease Font Size") { resolvedActions?.fontSizeDown() }
                .keyboardShortcut("-", modifiers: .command)
                .disabled(resolvedActions == nil)
            Button("Reset Font Size") { resolvedActions?.fontSizeReset() }
                .keyboardShortcut("0", modifiers: .command)
                .disabled(resolvedActions == nil)
            Divider()
            ForEach(1...9, id: \.self) { number in
                Button("Select Tab \(number)") { resolvedActions?.selectTabIndex(number - 1) }
                    .keyboardShortcut(KeyEquivalent(Character("\(number)")), modifiers: .command)
                    .disabled(resolvedActions == nil)
            }
        }
    }
}

private struct DuoShellWindowRootView: View {
    @Environment(\.scenePhase) private var scenePhase
    @StateObject private var runtime = DuoShellIosHostRuntime()

    private var isGamepadActive: Bool {
        scenePhase == .active && !runtime.isModalPresented && runtime.gamepadShortcutsEnabled
    }

    var body: some View {
        let actions = runtime.makeFocusedActions()
        DuoShellContainerView(
            sessionController: runtime.sessionController,
            settingsRepo: runtime.services.settingsRepo,
            deckVisibilityController: runtime.deckVisibilityController,
            modalController: runtime.modalController,
            hostModalBridge: runtime.hostModalBridge,
            windowActions: actions,
            transportFactory: runtime.services.transportFactory,
            credentialStore: runtime.services.credentialStore,
            feedbackBridge: runtime.feedbackBridge,
            settingsStore: runtime.services.settingsStore,
            backgroundColorArgb: runtime.voidBgArgb,
            isModalPresented: runtime.isModalPresented
        )
        .ignoresSafeArea()
        .preferredColorScheme(runtime.isLightTheme ? .light : .dark)
        .focusedSceneValue(\.duoShellWindowActions, actions)
        .onAppear {
            if scenePhase == .active {
                DuoShellIosHostRuntime.activeSceneRuntime = runtime
            }
            runtime.modalController.setAppForeground(foreground: scenePhase == .active)
            runtime.gamepadBridge.setEnabled(isGamepadActive)
            runtime.gamepadBridge.startObservingControllers()
            runtime.keyboardMonitor.start()
        }
        .onChange(of: scenePhase) { phase in
            if phase == .active {
                DuoShellIosHostRuntime.activeSceneRuntime = runtime
            }
            runtime.modalController.setAppForeground(foreground: phase == .active)
        }
        .onChange(of: isGamepadActive) { active in
            runtime.gamepadBridge.setEnabled(active)
        }
    }
}

@main
struct DuoShellApp: App {
    var body: some Scene {
        WindowGroup {
            DuoShellWindowRootView()
        }
        .commands {
            DuoShellWindowCommands()
        }
    }
}
