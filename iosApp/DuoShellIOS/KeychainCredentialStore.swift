// MIT License
// Copyright (c) 2026 DuoShell Contributors

import Foundation
import Security
import DuoShellShared

/// Thin abstraction over Apple `Security.framework` Keychain operations so production uses real
/// Keychain storage while unsigned CI builds (`CODE_SIGNING_ALLOWED=NO`, `errSecMissingEntitlement`)
/// can still unit-test `KeychainCredentialStore`'s JSON encoding, atomic update-or-add, and error paths.
protocol KeychainBackend {
    func update(query: [String: Any], attributes: [String: Any]) -> OSStatus
    func add(query: [String: Any]) -> OSStatus
    func copyMatching(query: [String: Any]) -> (OSStatus, Data?)
    func delete(query: [String: Any]) -> OSStatus
}

struct SystemKeychainBackend: KeychainBackend {
    func update(query: [String: Any], attributes: [String: Any]) -> OSStatus {
        SecItemUpdate(query as CFDictionary, attributes as CFDictionary)
    }

    func add(query: [String: Any]) -> OSStatus {
        SecItemAdd(query as CFDictionary, nil)
    }

    func copyMatching(query: [String: Any]) -> (OSStatus, Data?) {
        var result: AnyObject?
        let status = SecItemCopyMatching(query as CFDictionary, &result)
        return (status, result as? Data)
    }

    func delete(query: [String: Any]) -> OSStatus {
        SecItemDelete(query as CFDictionary)
    }
}

/// Apple Keychain-backed implementation of Kotlin's `IosCredentialStoreBridge`.
/// Stores host credentials under `kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`
/// with atomic update-or-add semantics and zero secret logging.
final class KeychainCredentialStore: IosCredentialStoreBridge {
    private struct EncodedSecret: Codable {
        let password: String
        let privateKeyPem: String
        let passphrase: String
    }

    private let service: String
    private let backend: any KeychainBackend
    private let encoder = JSONEncoder()
    private let decoder = JSONDecoder()

    init(
        service: String = "dev.duoshell.ios.ssh.credentials",
        backend: any KeychainBackend = SystemKeychainBackend()
    ) {
        self.service = service
        self.backend = backend
    }

    @discardableResult
    func saveSecretWithStatus(profileId: String, secret: HostSecret) -> OSStatus {
        let payload = EncodedSecret(
            password: secret.password,
            privateKeyPem: secret.privateKeyPem,
            passphrase: secret.passphrase
        )
        guard let data = try? encoder.encode(payload) else {
            return errSecParam
        }

        let baseQuery: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: profileId
        ]
        let attributesToUpdate: [String: Any] = [
            kSecValueData as String: data,
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        ]

        let updateStatus = backend.update(query: baseQuery, attributes: attributesToUpdate)
        if updateStatus == errSecItemNotFound {
            var addQuery = baseQuery
            addQuery[kSecValueData as String] = data
            addQuery[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
            return backend.add(query: addQuery)
        }
        return updateStatus
    }

    func saveSecret(profileId: String, secret: HostSecret) {
        _ = saveSecretWithStatus(profileId: profileId, secret: secret)
    }

    func loadSecret(profileId: String) -> HostSecret? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: profileId,
            kSecReturnData as String: kCFBooleanTrue as Any,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        let (status, data) = backend.copyMatching(query: query)
        guard status == errSecSuccess,
              let data,
              let decoded = try? decoder.decode(EncodedSecret.self, from: data)
        else {
            return nil
        }
        return HostSecret(
            password: decoded.password,
            privateKeyPem: decoded.privateKeyPem,
            passphrase: decoded.passphrase
        )
    }

    @discardableResult
    func deleteSecretWithStatus(profileId: String) -> OSStatus {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: profileId
        ]
        return backend.delete(query: query)
    }

    func deleteSecret(profileId: String) {
        _ = deleteSecretWithStatus(profileId: profileId)
    }
}
