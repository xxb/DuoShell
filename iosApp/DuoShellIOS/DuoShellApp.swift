// MIT License
// Copyright (c) 2026 DuoShell Contributors

import DuoShellShared
import SwiftUI

/// Process-wide singleton holding thread-safe shared services (`NSUserDefaultsSettingsStore`,
/// `TofuHostKeyStore`, `KeychainCredentialStore`, and `SwiftNioSshTransportFactory`) so multiple
/// iPadOS Stage Manager / Split View windows share one synchronized TOFU cache and NIO event-loop
/// group without overwriting each other's persisted fingerprints or spawning redundant threads.
final class DuoShellSharedServices {
    static let shared = DuoShellSharedServices()

    let settingsStore: SettingsKeyValueStore
    let tofuStore: TofuHostKeyStore
    let credentialStore: KeychainCredentialStore
    let transportFactory: SwiftNioSshTransportFactory

    private init() {
        let store = NSUserDefaultsSettingsStore(userDefaults: .standard)
        let tofu = TofuHostKeyStore(userDefaults: .standard)
        let keychain = KeychainCredentialStore()
        let transport = SwiftNioSshTransportFactory(tofuStore: tofu)
        self.settingsStore = store
        self.tofuStore = tofu
        self.credentialStore = keychain
        self.transportFactory = transport
    }
}

/// Window-scoped runtime owning an independent Kotlin `IosDuoShellSessionController` and
/// `IosHostFeedbackAdapter` backed by `DuoShellSharedServices.shared`, with deterministic
/// teardown on `deinit`.
final class DuoShellIosHostRuntime: ObservableObject {
    let services: DuoShellSharedServices
    let feedbackBridge: IosHostFeedbackAdapter
    let sessionController: IosDuoShellSessionController

    init(services: DuoShellSharedServices = .shared) {
        self.services = services
        self.feedbackBridge = IosHostFeedbackAdapter(enableKeyClickAudio: false)
        self.sessionController = IosDuoShellSessionController(
            transportFactory: services.transportFactory,
            credentialStore: services.credentialStore,
            profileStore: services.settingsStore
        )
    }

    deinit {
        sessionController.dispose()
    }
}

private struct DuoShellWindowRootView: View {
    @StateObject private var runtime = DuoShellIosHostRuntime()
    @State private var showHostManager = false

    var body: some View {
        DuoShellContainerView(
            sessionController: runtime.sessionController,
            transportFactory: runtime.services.transportFactory,
            credentialStore: runtime.services.credentialStore,
            feedbackBridge: runtime.feedbackBridge,
            settingsStore: runtime.services.settingsStore,
            isHostSheetPresented: showHostManager,
            onOpenHostManager: {
                DispatchQueue.main.async {
                    showHostManager = true
                }
            }
        )
        .ignoresSafeArea()
        .preferredColorScheme(.dark)
        .sheet(isPresented: $showHostManager) {
            HostManagerSheet(
                sessionController: runtime.sessionController,
                credentialStore: runtime.services.credentialStore,
                tofuStore: runtime.services.tofuStore,
                onDismiss: { showHostManager = false }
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
