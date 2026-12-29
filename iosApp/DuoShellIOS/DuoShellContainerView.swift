// MIT License
// Copyright (c) 2026 DuoShell Contributors

import DuoShellShared
import SwiftUI
import UIKit

/// UIKit container embedding the single-source Compose `DuoShellIosRootViewController` while
/// capturing external Magic Keyboard / Bluetooth `pressesBegan` events and exposing iPadOS
/// `UIKeyCommand` shortcuts (`⌘T`, `⌘W`, `⌘1..9`, `⌘K`, `⌘,`, `⌘L`, `⌘+/=/-/0`) directly on the
/// focused window's UIKit responder chain.
final class HardwareKeyboardHostingViewController: UIViewController {
    private let childComposeController: UIViewController
    private let isApplicationCursorKeys: () -> Bool
    private let onHardwareKeyData: (Data) -> Void
    private var windowActions: DuoShellWindowActions
    private var isKeyboardCaptureEnabled: Bool = true
    private lazy var cachedKeyCommands: [UIKeyCommand] = buildKeyCommands()

    init(
        childComposeController: UIViewController,
        windowActions: DuoShellWindowActions,
        isApplicationCursorKeys: @escaping () -> Bool,
        onHardwareKeyData: @escaping (Data) -> Void
    ) {
        self.childComposeController = childComposeController
        self.windowActions = windowActions
        self.isApplicationCursorKeys = isApplicationCursorKeys
        self.onHardwareKeyData = onHardwareKeyData
        super.init(nibName: nil, bundle: nil)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    override var canBecomeFirstResponder: Bool { isKeyboardCaptureEnabled }

    override var keyCommands: [UIKeyCommand]? {
        guard isKeyboardCaptureEnabled, presentedViewController == nil else { return nil }
        return cachedKeyCommands
    }

    func updateWindowActions(_ actions: DuoShellWindowActions) {
        windowActions = actions
    }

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

    private func buildKeyCommands() -> [UIKeyCommand] {
        var commands: [UIKeyCommand] = [
            makeCommand(title: "New Tab", input: "t", action: #selector(handleNewTabCommand)),
            makeCommand(title: "Close Tab", input: "w", action: #selector(handleCloseTabCommand)),
            makeCommand(title: "SSH Hosts", input: "k", action: #selector(handleHostsCommand)),
            makeCommand(title: "Settings", input: ",", action: #selector(handleSettingsCommand)),
            makeCommand(title: "Clear Terminal", input: "l", action: #selector(handleClearTerminalCommand)),
            makeCommand(title: "Increase Font Size", input: "=", action: #selector(handleFontSizeUpCommand)),
            makeCommand(title: "Increase Font Size", input: "+", action: #selector(handleFontSizeUpCommand)),
            makeCommand(title: "Decrease Font Size", input: "-", action: #selector(handleFontSizeDownCommand)),
            makeCommand(title: "Reset Font Size", input: "0", action: #selector(handleFontSizeResetCommand))
        ]
        for number in 1...9 {
            let cmd = UIKeyCommand(
                title: "Select Tab \(number)",
                action: #selector(handleSelectTabCommand(_:)),
                input: "\(number)",
                modifierFlags: .command,
                propertyList: number - 1
            )
            cmd.wantsPriorityOverSystemBehavior = true
            commands.append(cmd)
        }
        return commands
    }

    private func makeCommand(title: String, input: String, action: Selector) -> UIKeyCommand {
        let cmd = UIKeyCommand(title: title, action: action, input: input, modifierFlags: .command)
        cmd.wantsPriorityOverSystemBehavior = true
        return cmd
    }

    @objc private func handleNewTabCommand() { windowActions.newTab() }
    @objc private func handleCloseTabCommand() { windowActions.closeTab() }
    @objc private func handleHostsCommand() { windowActions.openHosts() }
    @objc private func handleSettingsCommand() { windowActions.openSettings() }
    @objc private func handleClearTerminalCommand() { windowActions.clearTerminal() }
    @objc private func handleFontSizeUpCommand() { windowActions.fontSizeUp() }
    @objc private func handleFontSizeDownCommand() { windowActions.fontSizeDown() }
    @objc private func handleFontSizeResetCommand() { windowActions.fontSizeReset() }
    @objc private func handleSelectTabCommand(_ sender: UIKeyCommand) {
        if let index = sender.propertyList as? Int {
            windowActions.selectTabIndex(index)
        }
    }
}

struct DuoShellContainerView: UIViewControllerRepresentable {
    let sessionController: IosDuoShellSessionController
    let settingsRepo: AppSettingsRepository
    let deckVisibilityController: IosDeckVisibilityController
    let windowActions: DuoShellWindowActions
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
            deckVisibilityController: deckVisibilityController,
            onOpenHostManager: onOpenHostManager,
            onOpenSettings: onOpenSettings
        )
        let host = HardwareKeyboardHostingViewController(
            childComposeController: composeController,
            windowActions: windowActions,
            isApplicationCursorKeys: { sessionController.emulator.applicationCursorKeys },
            onHardwareKeyData: { data in
                IosSshBridgesKt.sendInputData(controller: sessionController, data: data)
            }
        )
        host.setKeyboardCaptureEnabled(!isModalPresented)
        return host
    }

    func updateUIViewController(_ uiViewController: HardwareKeyboardHostingViewController, context: Context) {
        uiViewController.updateWindowActions(windowActions)
        uiViewController.setKeyboardCaptureEnabled(!isModalPresented)
    }
}
