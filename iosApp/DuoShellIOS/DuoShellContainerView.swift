// MIT License
// Copyright (c) 2026 DuoShell Contributors

import DuoShellShared
import SwiftUI
import UIKit

/// UIKit container embedding the single-source Compose `DuoShellIosRootViewController` while
/// capturing external Magic Keyboard / Bluetooth `pressesBegan` events and forwarding translated
/// VT100/xterm bytes directly into `IosDuoShellSessionController`.
final class HardwareKeyboardHostingViewController: UIViewController {
    private let childComposeController: UIViewController
    private let isApplicationCursorKeys: () -> Bool
    private let onHardwareKeyData: (Data) -> Void
    private var isKeyboardCaptureEnabled: Bool = true

    init(
        childComposeController: UIViewController,
        isApplicationCursorKeys: @escaping () -> Bool,
        onHardwareKeyData: @escaping (Data) -> Void
    ) {
        self.childComposeController = childComposeController
        self.isApplicationCursorKeys = isApplicationCursorKeys
        self.onHardwareKeyData = onHardwareKeyData
        super.init(nibName: nil, bundle: nil)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    override var canBecomeFirstResponder: Bool { isKeyboardCaptureEnabled }

    func setKeyboardCaptureEnabled(_ enabled: Bool) {
        isKeyboardCaptureEnabled = enabled
        if enabled {
            if viewIfLoaded?.window != nil && presentedViewController == nil && !isFirstResponder {
                becomeFirstResponder()
            }
        } else if isFirstResponder {
            resignFirstResponder()
        }
    }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = UIColor(red: 0x0B / 255.0, green: 0x0E / 255.0, blue: 0x14 / 255.0, alpha: 1.0)
        addChild(childComposeController)
        childComposeController.view.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(childComposeController.view)
        NSLayoutConstraint.activate([
            childComposeController.view.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            childComposeController.view.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            childComposeController.view.topAnchor.constraint(equalTo: view.topAnchor),
            childComposeController.view.bottomAnchor.constraint(equalTo: view.bottomAnchor)
        ])
        childComposeController.didMove(toParent: self)
    }

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        if isKeyboardCaptureEnabled && presentedViewController == nil && !isFirstResponder {
            becomeFirstResponder()
        }
    }

    override func pressesBegan(_ presses: Set<UIPress>, with event: UIPressesEvent?) {
        guard isKeyboardCaptureEnabled, presentedViewController == nil else {
            super.pressesBegan(presses, with: event)
            return
        }
        let appCursorKeys = isApplicationCursorKeys()
        var unhandled = Set<UIPress>()
        for press in presses {
            if let key = press.key,
               let data = HardwareKeyTranslator.translate(uiKey: key, applicationCursorKeys: appCursorKeys) {
                onHardwareKeyData(data)
            } else {
                unhandled.insert(press)
            }
        }
        if !unhandled.isEmpty {
            super.pressesBegan(unhandled, with: event)
        }
    }
}

struct DuoShellContainerView: UIViewControllerRepresentable {
    let sessionController: IosDuoShellSessionController
    let settingsRepo: AppSettingsRepository
    let transportFactory: IosSshTransportFactory
    let credentialStore: IosCredentialStoreBridge
    let feedbackBridge: IosHostFeedbackBridge
    let settingsStore: SettingsKeyValueStore
    let isModalPresented: Bool
    let onOpenHostManager: () -> Void
    let onOpenSettings: () -> Void

    func makeUIViewController(context: Context) -> HardwareKeyboardHostingViewController {
        let composeController = DuoShellIosRootViewControllerKt.DuoShellIosRootViewController(
            transportFactory: transportFactory,
            credentialStore: credentialStore,
            feedbackBridge: feedbackBridge,
            settingsStore: settingsStore,
            sessionController: sessionController,
            settingsRepo: settingsRepo,
            onOpenHostManager: onOpenHostManager,
            onOpenSettings: onOpenSettings
        )
        let host = HardwareKeyboardHostingViewController(
            childComposeController: composeController,
            isApplicationCursorKeys: { sessionController.emulator.applicationCursorKeys },
            onHardwareKeyData: { data in
                IosSshBridgesKt.sendInputData(controller: sessionController, data: data)
            }
        )
        host.setKeyboardCaptureEnabled(!isModalPresented)
        return host
    }

    func updateUIViewController(_ uiViewController: HardwareKeyboardHostingViewController, context: Context) {
        uiViewController.setKeyboardCaptureEnabled(!isModalPresented)
    }
}
