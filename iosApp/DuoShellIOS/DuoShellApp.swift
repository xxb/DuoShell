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
/// `IosHostFeedbackAdapter` (synchronized with shared `AppSettingsRepository`), and
/// `GamepadControllerBridge`, with deterministic teardown on `deinit`.
final class DuoShellIosHostRuntime: ObservableObject {
    let services: DuoShellSharedServices
    let feedbackBridge: IosHostFeedbackAdapter
    let sessionController: IosDuoShellSessionController
    let gamepadBridge: GamepadControllerBridge

    private var settingsSubscription: (any IosBridgeSubscription)?
    private var onQuickMenuHandler: (() -> Void)?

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

        var quickMenuRef: (() -> Void)?
        let sink = IosSessionGamepadSink(
            sessionController: controller,
            settingsRepo: services.settingsRepo,
            onQuickMenu: { quickMenuRef?() }
        )
        self.gamepadBridge = GamepadControllerBridge(sink: sink, requireDangerConfirm: false)
        quickMenuRef = { [weak self] in
            self?.onQuickMenuHandler?()
        }

        self.settingsSubscription = IosSettingsBridgeKt.observeSettings(repo: services.settingsRepo) { [weak feedback] updated in
            feedback?.updatePreferences(
                hapticsEnabled: updated.hapticEnabled,
                keyClickAudioEnabled: updated.soundEnabled
            )
        }
    }

    func setQuickMenuHandler(_ handler: @escaping () -> Void) {
        onQuickMenuHandler = handler
    }

    deinit {
        settingsSubscription?.cancel()
        gamepadBridge.stopObservingControllers()
        sessionController.dispose()
    }
}

private struct DuoShellWindowRootView: View {
    @Environment(\.scenePhase) private var scenePhase
    @StateObject private var runtime = DuoShellIosHostRuntime()
    @State private var showHostManager = false
    @State private var showSettings = false

    private var isModalPresented: Bool {
        showHostManager || showSettings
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
                isModalPresented: isModalPresented,
                onOpenHostManager: {
                    DispatchQueue.main.async {
                        showSettings = false
                        showHostManager = true
                    }
                },
                onOpenSettings: {
                    DispatchQueue.main.async {
                        showHostManager = false
                        showSettings = true
                    }
                }
            )
            .ignoresSafeArea()

            // Hidden hardware-keyboard shortcut buttons (Cmd+K Hosts, Cmd+, Settings)
            HStack {
                Button("Hosts") {
                    showSettings = false
                    showHostManager = true
                }
                .keyboardShortcut("k", modifiers: .command)
                Button("Settings") {
                    showHostManager = false
                    showSettings = true
                }
                .keyboardShortcut(",", modifiers: .command)
            }
            .frame(width: 0, height: 0)
            .opacity(0)
            .accessibilityHidden(true)
        }
        .preferredColorScheme(.dark)
        .onAppear {
            runtime.setQuickMenuHandler {
                showSettings = false
                showHostManager.toggle()
            }
            runtime.gamepadBridge.startObservingControllers()
            runtime.gamepadBridge.setEnabled(!isModalPresented)
        }
        .onChange(of: isModalPresented) { presented in
            runtime.gamepadBridge.setEnabled(!presented)
        }
        .onChange(of: scenePhase) { phase in
            if phase == .active {
                runtime.gamepadBridge.rebindConnectedControllers()
            }
        }
        .sheet(isPresented: $showHostManager) {
            HostManagerSheet(
                sessionController: runtime.sessionController,
                credentialStore: runtime.services.credentialStore,
                tofuStore: runtime.services.tofuStore,
                onDismiss: { showHostManager = false }
            )
        }
        .sheet(isPresented: $showSettings) {
            IosSettingsSheet(
                settingsRepo: runtime.services.settingsRepo,
                onDismiss: { showSettings = false }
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
