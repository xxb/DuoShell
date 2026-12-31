// MIT License
// Copyright (c) 2026 DuoShell Contributors

@testable import DuoShell
import DuoShellShared
import Foundation
import Security
import XCTest

private final class StubKeychainBackend: KeychainBackend {
    var nextSaveStatus: OSStatus = errSecSuccess
    var stored: [String: Data] = [:]

    func update(query: [String: Any], attributes: [String: Any]) -> OSStatus {
        guard nextSaveStatus == errSecSuccess else { return nextSaveStatus }
        guard let account = query[kSecAttrAccount as String] as? String else { return errSecParam }
        guard stored[account] != nil else { return errSecItemNotFound }
        stored[account] = attributes[kSecValueData as String] as? Data
        return errSecSuccess
    }

    func add(query: [String: Any]) -> OSStatus {
        guard nextSaveStatus == errSecSuccess else { return nextSaveStatus }
        guard let account = query[kSecAttrAccount as String] as? String else { return errSecParam }
        stored[account] = query[kSecValueData as String] as? Data
        return errSecSuccess
    }

    func copyMatching(query: [String: Any]) -> (OSStatus, Data?) {
        guard let account = query[kSecAttrAccount as String] as? String,
              let data = stored[account]
        else {
            return (errSecItemNotFound, nil)
        }
        return (errSecSuccess, data)
    }

    func delete(query: [String: Any]) -> OSStatus {
        guard let account = query[kSecAttrAccount as String] as? String else { return errSecParam }
        stored.removeValue(forKey: account)
        return errSecSuccess
    }
}

final class IosNativeHostModalBridgeTests: XCTestCase {
    private var suiteName: String!
    private var defaults: UserDefaults!

    override func setUp() {
        super.setUp()
        suiteName = "dev.duoshell.ios.tests.modalbridge.\(UUID().uuidString)"
        defaults = UserDefaults(suiteName: suiteName)!
    }

    override func tearDown() {
        defaults.removePersistentDomain(forName: suiteName)
        defaults = nil
        suiteName = nil
        super.tearDown()
    }

    func testKeychainSaveErrorPropagationAndEd25519KeyValidation() {
        let backend = StubKeychainBackend()
        let keychain = KeychainCredentialStore(service: "dev.duoshell.test", backend: backend)
        let tofu = TofuHostKeyStore(userDefaults: defaults)
        let bridge = IosNativeHostModalBridge(credentialStore: keychain, tofuStore: tofu)

        // Successful Keychain save + load
        let secret = HostSecret(password: "hunter2", privateKeyPem: "", passphrase: "")
        XCTAssertNil(bridge.saveSecretWithError(profileId: "host-1", secret: secret))
        XCTAssertEqual(bridge.loadSecret(profileId: "host-1")?.password, "hunter2")

        // Keychain failure surfaces OSStatus error string without overwriting
        backend.nextSaveStatus = errSecMissingEntitlement
        let err = bridge.saveSecretWithError(profileId: "host-2", secret: secret)
        XCTAssertNotNil(err)
        XCTAssertTrue(err?.contains("\(errSecMissingEntitlement)") == true)
        XCTAssertNil(bridge.loadSecret(profileId: "host-2"))

        // CryptoKit Ed25519 generation & PEM validation
        let pair = bridge.generateEd25519KeyPair(comment: "unit-test")
        XCTAssertTrue(pair.publicKeyAuthorizedLine.hasPrefix("ssh-ed25519 "))
        XCTAssertNil(bridge.validateEd25519PrivateKeyPem(pem: pair.privateKeyPem))
        XCTAssertNotNil(bridge.validateEd25519PrivateKeyPem(pem: "invalid-pem"))
    }

    func testTofuListResetAndNotificationObservation() {
        let keychain = KeychainCredentialStore(service: "dev.duoshell.test", backend: StubKeychainBackend())
        let tofu = TofuHostKeyStore(userDefaults: defaults)
        let bridge = IosNativeHostModalBridge(credentialStore: keychain, tofuStore: tofu)

        let changedExpectation = expectation(description: "TOFU store verify and reset notifications")
        changedExpectation.expectedFulfillmentCount = 2
        let sub = bridge.observeTrustedHostsChanges {
            changedExpectation.fulfill()
        }
        defer { sub.cancel() }

        _ = tofu.verifyOrTrust(host: "devbox.local", port: 2222, fingerprint: "SHA256:testfp")
        let listed = bridge.listTrustedHosts()
        XCTAssertEqual(listed.count, 1)
        XCTAssertEqual(listed[0].canonicalHostPort, "[devbox.local]:2222")
        XCTAssertEqual(listed[0].fingerprint, "SHA256:testfp")

        bridge.resetTrustedHost(canonicalHostPort: "[devbox.local]:2222")
        wait(for: [changedExpectation], timeout: 2.0)
        XCTAssertTrue(bridge.listTrustedHosts().isEmpty)
    }
}
