// MIT License
// Copyright (c) 2026 DuoShell Contributors

import Security
@testable import DuoShell
import DuoShellShared
import XCTest

private final class InMemoryKeychainBackend: KeychainBackend {
    private struct Key: Hashable {
        let service: String
        let account: String
    }

    private var storage: [Key: Data] = [:]
    var forcedAddStatus: OSStatus?

    private func extractKey(_ query: [String: Any]) -> Key? {
        guard let service = query[kSecAttrService as String] as? String,
              let account = query[kSecAttrAccount as String] as? String
        else {
            return nil
        }
        return Key(service: service, account: account)
    }

    func update(query: [String: Any], attributes: [String: Any]) -> OSStatus {
        guard let key = extractKey(query), let data = attributes[kSecValueData as String] as? Data else {
            return errSecParam
        }
        guard storage[key] != nil else {
            return errSecItemNotFound
        }
        storage[key] = data
        return errSecSuccess
    }

    func add(query: [String: Any]) -> OSStatus {
        if let forcedAddStatus {
            return forcedAddStatus
        }
        guard let key = extractKey(query), let data = query[kSecValueData as String] as? Data else {
            return errSecParam
        }
        guard storage[key] == nil else {
            return errSecDuplicateItem
        }
        storage[key] = data
        return errSecSuccess
    }

    func copyMatching(query: [String: Any]) -> (OSStatus, Data?) {
        guard let key = extractKey(query) else {
            return (errSecParam, nil)
        }
        guard let data = storage[key] else {
            return (errSecItemNotFound, nil)
        }
        return (errSecSuccess, data)
    }

    func delete(query: [String: Any]) -> OSStatus {
        guard let key = extractKey(query) else {
            return errSecParam
        }
        return storage.removeValue(forKey: key) != nil ? errSecSuccess : errSecItemNotFound
    }
}

final class KeychainCredentialStoreTests: XCTestCase {
    func testSaveLoadUpdateDeleteAndErrorPropagation() {
        let backend = InMemoryKeychainBackend()
        let store = KeychainCredentialStore(service: "dev.duoshell.ios.tests.mem", backend: backend)
        let profileId = "profile-\(UUID().uuidString)"

        XCTAssertNil(store.loadSecret(profileId: profileId))

        let initial = HostSecret(password: "initial-pw", privateKeyPem: "", passphrase: "")
        XCTAssertEqual(store.saveSecretWithStatus(profileId: profileId, secret: initial), errSecSuccess)
        let loaded = store.loadSecret(profileId: profileId)
        XCTAssertEqual(loaded?.password, "initial-pw")
        XCTAssertEqual(loaded?.privateKeyPem, "")

        let pair = CryptoKitEd25519KeyGenerator.generate(comment: "kc-test")
        let updated = HostSecret(password: "", privateKeyPem: pair.privateKeyOpenSshPem, passphrase: "")
        XCTAssertEqual(store.saveSecretWithStatus(profileId: profileId, secret: updated), errSecSuccess)
        let reloaded = store.loadSecret(profileId: profileId)
        XCTAssertEqual(reloaded?.password, "")
        XCTAssertEqual(reloaded?.privateKeyPem, pair.privateKeyOpenSshPem)

        XCTAssertEqual(store.deleteSecretWithStatus(profileId: profileId), errSecSuccess)
        XCTAssertNil(store.loadSecret(profileId: profileId))

        // Verify error status propagates cleanly to callers when Keychain refuses write
        backend.forcedAddStatus = errSecInteractionNotAllowed
        XCTAssertEqual(
            store.saveSecretWithStatus(profileId: profileId, secret: initial),
            errSecInteractionNotAllowed
        )
    }

    func testSystemKeychainRoundTripWhenEntitled() throws {
        let serviceName = "dev.duoshell.ios.tests.sys.\(UUID().uuidString)"
        let profileId = "profile-\(UUID().uuidString)"
        let store = KeychainCredentialStore(service: serviceName)
        defer { store.deleteSecret(profileId: profileId) }

        let secret = HostSecret(password: "sim-pw", privateKeyPem: "", passphrase: "")
        let status = store.saveSecretWithStatus(profileId: profileId, secret: secret)
        if status == errSecMissingEntitlement {
            throw XCTSkip("Unsigned Simulator build (CODE_SIGNING_ALLOWED=NO) lacks Keychain entitlement (-34018).")
        }
        XCTAssertEqual(status, errSecSuccess)
        XCTAssertEqual(store.loadSecret(profileId: profileId)?.password, "sim-pw")
        XCTAssertEqual(store.deleteSecretWithStatus(profileId: profileId), errSecSuccess)
        XCTAssertNil(store.loadSecret(profileId: profileId))
    }
}
