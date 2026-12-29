// MIT License
// Copyright (c) 2026 DuoShell Contributors

import CryptoKit
import Foundation
import NIOSSH

enum TofuHostKeyDecision: Equatable {
    case trustedFirstUse(fingerprint: String)
    case verified(fingerprint: String)
    case mismatch(expected: String, actual: String)
}

enum TofuHostKeyError: Error, LocalizedError, Equatable {
    case hostKeyMismatch(hostPort: String, expected: String, actual: String)

    var errorDescription: String? {
        switch self {
        case .hostKeyMismatch(let hostPort, let expected, let actual):
            return "HOST KEY VERIFICATION FAILED for \(hostPort)! Expected \(expected), got \(actual). " +
                "Possible MITM attack or host reinstall. If expected, reset the trusted key in Host Manager."
        }
    }
}

/// Thread-safe Trust-On-First-Use (TOFU) SSH host key store keyed by canonical `host:port`.
/// Persists OpenSSH SHA-256 fingerprints (`SHA256:...`), verifies subsequent connections,
/// rejects mismatches without silently overwriting, and supports explicit user-initiated reset.
final class TofuHostKeyStore {
    static let didChangeNotification = Notification.Name("dev.duoshell.ios.tofuHostKeyStoreDidChange")
    private static let defaultsKey = "duoshell_ios_tofu_known_hosts_v1"

    private let lock = NSLock()
    private let defaults: UserDefaults
    private var cache: [String: String]

    init(userDefaults: UserDefaults = .standard) {
        self.defaults = userDefaults
        if let stored = userDefaults.dictionary(forKey: Self.defaultsKey) as? [String: String] {
            self.cache = stored
        } else {
            self.cache = [:]
        }
    }

    static func canonicalHostPort(host: String, port: Int) -> String {
        let normalizedHost = host.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return "[\(normalizedHost)]:\(port)"
    }

    static func sha256Fingerprint(of hostKey: NIOSSHPublicKey) -> String {
        let openSshLine = String(openSSHPublicKey: hostKey)
        let parts = openSshLine.split(separator: " ", maxSplits: 2)
        let keyMaterial: Data
        if parts.count >= 2, let decoded = Data(base64Encoded: String(parts[1])) {
            keyMaterial = decoded
        } else {
            keyMaterial = Data(openSshLine.utf8)
        }
        let digest = SHA256.hash(data: keyMaterial)
        let b64 = Data(digest).base64EncodedString().trimmingCharacters(in: CharacterSet(charactersIn: "="))
        return "SHA256:\(b64)"
    }

    func verifyOrTrust(host: String, port: Int, hostKey: NIOSSHPublicKey) -> TofuHostKeyDecision {
        verifyOrTrust(host: host, port: port, fingerprint: Self.sha256Fingerprint(of: hostKey))
    }

    func verifyOrTrust(host: String, port: Int, fingerprint: String) -> TofuHostKeyDecision {
        let key = Self.canonicalHostPort(host: host, port: port)
        let decision: TofuHostKeyDecision
        var didMutate = false
        lock.lock()
        if let existing = cache[key] {
            decision = existing == fingerprint
                ? .verified(fingerprint: fingerprint)
                : .mismatch(expected: existing, actual: fingerprint)
        } else {
            cache[key] = fingerprint
            defaults.set(cache, forKey: Self.defaultsKey)
            decision = .trustedFirstUse(fingerprint: fingerprint)
            didMutate = true
        }
        lock.unlock()
        if didMutate {
            notifyDidChange()
        }
        return decision
    }

    func trustedFingerprint(host: String, port: Int) -> String? {
        let key = Self.canonicalHostPort(host: host, port: port)
        lock.lock()
        defer { lock.unlock() }
        return cache[key]
    }

    func resetFingerprint(host: String, port: Int) {
        let key = Self.canonicalHostPort(host: host, port: port)
        var didMutate = false
        lock.lock()
        if cache.removeValue(forKey: key) != nil {
            defaults.set(cache, forKey: Self.defaultsKey)
            didMutate = true
        }
        lock.unlock()
        if didMutate {
            notifyDidChange()
        }
    }

    func allTrustedHosts() -> [String: String] {
        lock.lock()
        defer { lock.unlock() }
        return cache
    }

    private func notifyDidChange() {
        DispatchQueue.main.async { [weak self] in
            guard let self else { return }
            NotificationCenter.default.post(name: Self.didChangeNotification, object: self)
        }
    }
}
