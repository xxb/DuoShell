// MIT License
// Copyright (c) 2026 DuoShell Contributors

import DuoShellShared
import Foundation
import Security
import UIKit
import UniformTypeIdentifiers

private final class NotificationBridgeSubscription: NSObject, IosBridgeSubscription {
    private let onCancel: () -> Void
    private var cancelled = false

    init(onCancel: @escaping () -> Void) {
        self.onCancel = onCancel
    }

    func cancel() {
        guard !cancelled else { return }
        cancelled = true
        onCancel()
    }
}

private final class OpenSshDocumentPickerCoordinator: NSObject, UIDocumentPickerDelegate {
    private let onComplete: (String?, String?) -> Void
    private let onRelease: () -> Void
    private var finished = false

    init(
        onComplete: @escaping (String?, String?) -> Void,
        onRelease: @escaping () -> Void
    ) {
        self.onComplete = onComplete
        self.onRelease = onRelease
    }

    func documentPicker(_ controller: UIDocumentPickerViewController, didPickDocumentsAt urls: [URL]) {
        guard !finished else { return }
        finished = true
        defer { onRelease() }
        guard let url = urls.first else {
            onComplete(nil, nil)
            return
        }
        do {
            let text = try OpenSshConfigFileLoader.readConfigText(from: url)
            onComplete(text, nil)
        } catch {
            onComplete(nil, error.localizedDescription)
        }
    }

    func documentPickerWasCancelled(_ controller: UIDocumentPickerViewController) {
        guard !finished else { return }
        finished = true
        defer { onRelease() }
        onComplete(nil, nil)
    }
}

/// Native iOS implementation of Kotlin's `IosHostModalBridge`, wiring Keychain atomic saves,
/// CryptoKit Ed25519 keygen/validation, TOFU fingerprint storage, and UIDocumentPickerViewController
/// directly into `:shared`'s single-source Compose Host Manager and OpenSSH import dialogs.
final class IosNativeHostModalBridge: IosHostModalBridge {
    private let credentialStore: KeychainCredentialStore
    private let tofuStore: TofuHostKeyStore
    private let activePickerLock = NSLock()
    private var activePickerCoordinator: OpenSshDocumentPickerCoordinator?

    init(
        credentialStore: KeychainCredentialStore,
        tofuStore: TofuHostKeyStore
    ) {
        self.credentialStore = credentialStore
        self.tofuStore = tofuStore
    }

    func saveSecretWithError(profileId: String, secret: HostSecret) -> String? {
        let status = credentialStore.saveSecretWithStatus(profileId: profileId, secret: secret)
        guard status == errSecSuccess else {
            return "Failed to save credentials in Apple Keychain (OSStatus \(status))."
        }
        return nil
    }

    func loadSecret(profileId: String) -> HostSecret? {
        credentialStore.loadSecret(profileId: profileId)
    }

    func generateEd25519KeyPair(comment: String) -> GeneratedSshKeyPair {
        let pair = CryptoKitEd25519KeyGenerator.generate(comment: comment)
        return GeneratedSshKeyPair(
            publicKeyAuthorizedLine: pair.publicKeyAuthorizedLine,
            privateKeyPem: pair.privateKeyOpenSshPem,
            fingerprintSha256: pair.fingerprintSha256
        )
    }

    func validateEd25519PrivateKeyPem(pem: String) -> String? {
        do {
            _ = try CryptoKitEd25519KeyGenerator.parseCurve25519PrivateKey(fromOpenSshPem: pem)
            return nil
        } catch {
            return error.localizedDescription
        }
    }

    func listTrustedHosts() -> [TrustedHostKeyEntry] {
        tofuStore.allTrustedHosts()
            .sorted(by: { $0.key < $1.key })
            .map { TrustedHostKeyEntry(canonicalHostPort: $0.key, fingerprint: $0.value) }
    }

    func resetTrustedHost(canonicalHostPort: String) {
        guard let parsed = IosModalBridgesKt.parseCanonicalHostPort(canonicalKey: canonicalHostPort) else {
            return
        }
        tofuStore.resetFingerprint(host: parsed.host, port: Int(parsed.port))
    }

    func observeTrustedHostsChanges(onChanged: @escaping () -> Void) -> any IosBridgeSubscription {
        let token = NotificationCenter.default.addObserver(
            forName: TofuHostKeyStore.didChangeNotification,
            object: tofuStore,
            queue: .main
        ) { _ in
            onChanged()
        }
        return NotificationBridgeSubscription {
            NotificationCenter.default.removeObserver(token)
        }
    }

    func pickOpenSshConfigFile(onResult: @escaping (String?, String?) -> Void) {
        DispatchQueue.main.async { [weak self] in
            guard let self else { return }
            guard let presenter = Self.findTopViewController() else {
                onResult(nil, "Unable to present file picker right now.")
                return
            }
            let coordinator = OpenSshDocumentPickerCoordinator(
                onComplete: onResult,
                onRelease: { [weak self] in
                    self?.clearActivePickerCoordinator()
                }
            )
            self.activePickerLock.lock()
            self.activePickerCoordinator = coordinator
            self.activePickerLock.unlock()

            let picker = UIDocumentPickerViewController(
                forOpeningContentTypes: [.data, .plainText, .text],
                asCopy: false
            )
            picker.allowsMultipleSelection = false
            picker.delegate = coordinator
            presenter.present(picker, animated: true)
        }
    }

    private func clearActivePickerCoordinator() {
        activePickerLock.lock()
        activePickerCoordinator = nil
        activePickerLock.unlock()
    }

    private static func findTopViewController() -> UIViewController? {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let activeScene = scenes.first(where: { $0.activationState == .foregroundActive }) ?? scenes.first
        let keyWindow = activeScene?.windows.first(where: { $0.isKeyWindow }) ?? activeScene?.windows.first
        var top = keyWindow?.rootViewController
        while let presented = top?.presentedViewController {
            top = presented
        }
        return top
    }
}
