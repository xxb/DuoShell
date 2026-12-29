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

/// Window-scoped runtime owning an independent Kotlin `IosDuoShellSessionController`, live
/// `IosHostFeedbackAdapter` (synchronized with shared `AppSettingsRepository`), sheet state,
/// and `GamepadControllerBridge`, with zero view-capture retain cycles and deterministic teardown.
final class DuoShellIosHostRuntime: ObservableObject {
    @Published var showHostManager: Bool = false
    @Published var showSettings: Bool = false

    let services: DuoShellSharedServices
    let feedbackBridge: IosHostFeedbackAdapter
    let sessionController: IosDuoShellSessionController
    private(set) var gamepadBridge: GamepadControllerBridge!

    private var settingsSubscription: (any IosBridgeSubscription)?

    var isModalPresented: Bool {
        showHostManager || showSettings
    }

    init(services: DuoShellSharedServices = .shared) {
        self.services = services
        let initialSettings = IosSettingsBridgeKt.currentAppSettings(repo: services.settingsRepo)
        let feedback = IosHostFeedbackAdapter(
            hapticsEnabled: initialSettings.hapticEnabled,
            enableKeyClickAudio: initialSettings.soundEnabled
        )
        let controller = IosDuoShellSessionController(
            transportFactory: services.transportFactory,
            credentialStore: services.credentialStore,
            profileStore: services.settingsStore
        )
        self.feedbackBridge = feedback
        self.sessionController = controller

        // Start disabled so inactive newly-opened Stage Manager windows never steal GCController
        // ownership before scenePhase becomes .active.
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

        self.settingsSubscription = IosSettingsBridgeKt.observeSettings(repo: services.settingsRepo) { [weak feedback] updated in
            feedback?.updatePreferences(
                hapticsEnabled: updated.hapticEnabled,
                keyClickAudioEnabled: updated.soundEnabled
            )
        }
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
        settingsSubscription?.cancel()
        gamepadBridge?.stopObservingControllers()
        sessionController.dispose()
    }
}

private struct DuoShellWindowRootView: View {
    @Environment(\.scenePhase) private var scenePhase
    @StateObject private var runtime = DuoShellIosHostRuntime()

    private var isGamepadActive: Bool {
        scenePhase == .active && !runtime.isModalPresented
    }

    var body: some View {
        ZStack {
            DuoShellContainerView(
                sessionController: runtime.sessionController,
                settingsRepo: runtime.services.settingsRepo,
                transportFactory: runtime.services.transportFactory,
                credentialStore: runtime.services.credentialStore,
                feedbackBridge: runtime.feedbackBridge,
                settingsStore: runtime.services.settingsStore,
                isModalPresented: runtime.isModalPresented,
                onOpenHostManager: { [weak runtime] in
                    runtime?.openHostManager()
                },
                onOpenSettings: { [weak runtime] in
                    runtime?.openSettings()
                }
            )
            .ignoresSafeArea()

            // Hidden hardware-keyboard shortcut buttons (Cmd+K Hosts, Cmd+, Settings)
            HStack {
                Button("Hosts") {
                    runtime.openHostManager()
                }
                .keyboardShortcut("k", modifiers: .command)
                Button("Settings") {
                    runtime.openSettings()
                }
                .keyboardShortcut(",", modifiers: .command)
            }
            .frame(width: 0, height: 0)
            .opacity(0)
            .accessibilityHidden(true)
        }
        .preferredColorScheme(.dark)
        .onAppear {
            runtime.gamepadBridge.setEnabled(isGamepadActive)
            runtime.gamepadBridge.startObservingControllers()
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
    }
}
