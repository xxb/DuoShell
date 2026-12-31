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
/// `IosHostFeedbackAdapter`, `IosDeckVisibilityController`, `HardwareKeyboardPresenceMonitor`,
/// sheet state, and `GamepadControllerBridge`, with zero view-capture retain cycles.
final class DuoShellIosHostRuntime: ObservableObject {
    // Weak fallback pointing to the most recently active iPadOS window so SwiftUI `.commands`
    // menu items remain enabled even while UIKit first-responder holds focus inside the representable.
    weak static var activeSceneRuntime: DuoShellIosHostRuntime?

    @Published var showHostManager: Bool = false
    @Published var showSettings: Bool = false
    @Published var isLightTheme: Bool = false
    @Published var voidBgArgb: Int64 = 0xFF080711

    let services: DuoShellSharedServices
    let feedbackBridge: IosHostFeedbackAdapter
    let sessionController: IosDuoShellSessionController
    let deckVisibilityController: IosDeckVisibilityController
    private(set) var gamepadBridge: GamepadControllerBridge!
    private(set) var keyboardMonitor: HardwareKeyboardPresenceMonitor!

    private var settingsSubscription: (any IosBridgeSubscription)?
    private var hwKbPrefSubscription: (any IosBridgeSubscription)?

    var isModalPresented: Bool {
        showHostManager || showSettings
    }

    init(
        services: DuoShellSharedServices = .shared,
        hardwareKeyboardBackend: any HardwareKeyboardBackend = SystemHardwareKeyboardBackend()
    ) {
        self.services = services
        let initialSettings = IosSettingsBridgeKt.currentAppSettings(repo: services.settingsRepo)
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
        self.feedbackBridge = feedback
        self.sessionController = controller
        self.deckVisibilityController = deckVisibility

        let sink = IosSessionGamepadSink(
            sessionController: controller,
            settingsRepo: services.settingsRepo,
            onQuickMenu: { [weak self] in
                guard let self else { return }
                self.showSettings = false
                self.showHostManager.toggle()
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
            self?.isLightTheme = IosSettingsBridgeKt.isIosVisualThemeLight(theme: updated.visualTheme)
            self?.voidBgArgb = IosSettingsBridgeKt.iosThemeVoidBgArgb(theme: updated.visualTheme)
        }
        let storeRef = services.settingsStore
        self.hwKbPrefSubscription = IosSettingsBridgeKt.observeIosAutoHideHardwareKeyboard { [weak self] in
            let enabled = IosSettingsBridgeKt.getIosAutoHideHardwareKeyboard(store: storeRef)
            self?.keyboardMonitor.setAutoHidePreferenceEnabled(enabled)
        }
    }

    func makeFocusedActions() -> DuoShellWindowActions {
        DuoShellWindowActions(
            newTab: { [weak self] in _ = self?.sessionController.createLocalTab(title: nil) },
            closeTab: { [weak self] in self?.sessionController.closeActiveTab() },
            selectTabIndex: { [weak self] idx in self?.sessionController.selectTabAtIndex(index: Int32(idx)) },
            openHosts: { [weak self] in self?.openHostManager() },
            openSettings: { [weak self] in self?.openSettings() },
            clearTerminal: { [weak self] in self?.sessionController.clearActiveTerminal() },
            fontSizeUp: { [weak self] in self?.adjustFontSize(deltaSp: 1.0) },
            fontSizeDown: { [weak self] in self?.adjustFontSize(deltaSp: -1.0) },
            fontSizeReset: { [weak self] in self?.resetFontSize() }
        )
    }

    func adjustFontSize(deltaSp: Float) {
        let current = IosSettingsBridgeKt.currentAppSettings(repo: services.settingsRepo).terminalFontSizeSp
        IosSettingsBridgeKt.setIosTerminalFontSizeSp(repo: services.settingsRepo, fontSizeSp: current + deltaSp)
    }

    func resetFontSize() {
        let defaultSp = IosSettingsBridgeKt.iosSettingsBounds().defaultFontSizeSp
        IosSettingsBridgeKt.setIosTerminalFontSizeSp(repo: services.settingsRepo, fontSizeSp: defaultSp)
    }

    func openHostManager() {
        DispatchQueue.main.async { [weak self] in
            guard let self else { return }
            self.showSettings = false
            self.showHostManager = true
        }
    }

    func openSettings() {
        DispatchQueue.main.async { [weak self] in
            guard let self else { return }
            self.showHostManager = false
            self.showSettings = true
        }
    }

    deinit {
        if Self.activeSceneRuntime === self {
            Self.activeSceneRuntime = nil
        }
        settingsSubscription?.cancel()
        hwKbPrefSubscription?.cancel()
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
        scenePhase == .active && !runtime.isModalPresented
    }

    var body: some View {
        let actions = runtime.makeFocusedActions()
        DuoShellContainerView(
            sessionController: runtime.sessionController,
            settingsRepo: runtime.services.settingsRepo,
            deckVisibilityController: runtime.deckVisibilityController,
            windowActions: actions,
            transportFactory: runtime.services.transportFactory,
            credentialStore: runtime.services.credentialStore,
            feedbackBridge: runtime.feedbackBridge,
            settingsStore: runtime.services.settingsStore,
            backgroundColorArgb: runtime.voidBgArgb,
            isModalPresented: runtime.isModalPresented,
            onOpenHostManager: { [weak runtime] in
                runtime?.openHostManager()
            },
            onOpenSettings: { [weak runtime] in
                runtime?.openSettings()
            }
        )
        .ignoresSafeArea()
        .preferredColorScheme(runtime.isLightTheme ? .light : .dark)
        .focusedSceneValue(\.duoShellWindowActions, actions)
        .onAppear {
            if scenePhase == .active {
                DuoShellIosHostRuntime.activeSceneRuntime = runtime
            }
            runtime.gamepadBridge.setEnabled(isGamepadActive)
            runtime.gamepadBridge.startObservingControllers()
            runtime.keyboardMonitor.start()
        }
        .onChange(of: scenePhase) { phase in
            if phase == .active {
                DuoShellIosHostRuntime.activeSceneRuntime = runtime
            }
        }
        .onChange(of: isGamepadActive) { active in
            runtime.gamepadBridge.setEnabled(active)
        }
        .sheet(isPresented: $runtime.showHostManager) {
            HostManagerSheet(
                sessionController: runtime.sessionController,
                credentialStore: runtime.services.credentialStore,
                tofuStore: runtime.services.tofuStore,
                onDismiss: { runtime.showHostManager = false }
            )
        }
        .sheet(isPresented: $runtime.showSettings) {
            IosSettingsSheet(
                settingsRepo: runtime.services.settingsRepo,
                settingsStore: runtime.services.settingsStore,
                onDismiss: { runtime.showSettings = false }
            )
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
