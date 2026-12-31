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
    private let onHardwareInteraction: () -> Bool
    private let isScreensaverActive: () -> Bool
    private var windowActions: DuoShellWindowActions
    private var isKeyboardCaptureEnabled: Bool = true
    private var backgroundColorArgb: Int64
    private lazy var cachedKeyCommands: [UIKeyCommand] = buildKeyCommands()

    init(
        childComposeController: UIViewController,
        windowActions: DuoShellWindowActions,
        initialBackgroundArgb: Int64,
        isApplicationCursorKeys: @escaping () -> Bool,
        onHardwareKeyData: @escaping (Data) -> Void,
        onHardwareInteraction: @escaping () -> Bool = { false },
        isScreensaverActive: @escaping () -> Bool = { false }
    ) {
        self.childComposeController = childComposeController
        self.windowActions = windowActions
        self.backgroundColorArgb = initialBackgroundArgb
        self.isApplicationCursorKeys = isApplicationCursorKeys
        self.onHardwareKeyData = onHardwareKeyData
        self.onHardwareInteraction = onHardwareInteraction
        self.isScreensaverActive = isScreensaverActive
        super.init(nibName: nil, bundle: nil)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    override var canBecomeFirstResponder: Bool { isKeyboardCaptureEnabled }

    override var keyCommands: [UIKeyCommand]? {
        guard isKeyboardCaptureEnabled, presentedViewController == nil, !isScreensaverActive() else { return nil }
        return cachedKeyCommands
    }

    func updateWindowActions(_ actions: DuoShellWindowActions) {
        windowActions = actions
    }

    func updateBackgroundColor(argb: Int64) {
        guard backgroundColorArgb != argb else { return }
        backgroundColorArgb = argb
        if isViewLoaded {
            view.backgroundColor = Self.uiColor(fromArgb: argb)
        }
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
        view.backgroundColor = Self.uiColor(fromArgb: backgroundColorArgb)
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

    private static func uiColor(fromArgb argb: Int64) -> UIColor {
        let a = CGFloat((argb >> 24) & 0xFF) / 255.0
        let r = CGFloat((argb >> 16) & 0xFF) / 255.0
        let g = CGFloat((argb >> 8) & 0xFF) / 255.0
        let b = CGFloat(argb & 0xFF) / 255.0
        return UIColor(red: r, green: g, blue: b, alpha: a)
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
        // Swallow the wake key press when dismissing OLED screensaver so no bytes reach the PTY.
        if presses.contains(where: { $0.key != nil }) && onHardwareInteraction() {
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
    let modalController: IosModalHostController
    let hostModalBridge: IosHostModalBridge
    let windowActions: DuoShellWindowActions
    let transportFactory: IosSshTransportFactory
    let credentialStore: IosCredentialStoreBridge
    let feedbackBridge: IosHostFeedbackBridge
    let settingsStore: SettingsKeyValueStore
    let backgroundColorArgb: Int64
    let isModalPresented: Bool

    func makeUIViewController(context: Context) -> HardwareKeyboardHostingViewController {
        let composeController = DuoShellIosRootViewControllerKt.DuoShellIosRootViewController(
            transportFactory: transportFactory,
            credentialStore: credentialStore,
            feedbackBridge: feedbackBridge,
            settingsStore: settingsStore,
            sessionController: sessionController,
            settingsRepo: settingsRepo,
            deckVisibilityController: deckVisibilityController,
            modalController: modalController,
            hostModalBridge: hostModalBridge
        )
        let host = HardwareKeyboardHostingViewController(
            childComposeController: composeController,
            windowActions: windowActions,
            initialBackgroundArgb: backgroundColorArgb,
            isApplicationCursorKeys: { sessionController.emulator.applicationCursorKeys },
            onHardwareKeyData: { data in
                IosSshBridgesKt.sendInputData(controller: sessionController, data: data)
            },
            onHardwareInteraction: { modalController.notifyHardwareInteraction() },
            isScreensaverActive: { modalController.isScreensaverActive }
        )
        host.setKeyboardCaptureEnabled(!isModalPresented)
        return host
    }

    func updateUIViewController(_ uiViewController: HardwareKeyboardHostingViewController, context: Context) {
        uiViewController.updateWindowActions(windowActions)
        uiViewController.updateBackgroundColor(argb: backgroundColorArgb)
        uiViewController.setKeyboardCaptureEnabled(!isModalPresented)
    }
}
