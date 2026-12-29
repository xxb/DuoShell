// MIT License
// Copyright (c) 2026 DuoShell Contributors

import NIOSSH
@testable import DuoShell
import XCTest

final class TofuHostKeyStoreTests: XCTestCase {
    private var suiteName: String!
    private var defaults: UserDefaults!

    override func setUp() {
        super.setUp()
        suiteName = "dev.duoshell.ios.tests.tofu.\(UUID().uuidString)"
        defaults = UserDefaults(suiteName: suiteName)!
    }

    override func tearDown() {
        defaults.removePersistentDomain(forName: suiteName)
        defaults = nil
        suiteName = nil
        super.tearDown()
    }

    func testFirstUseTrustRepeatVerifyMismatchRejectionAndReset() throws {
        let pair1 = CryptoKitEd25519KeyGenerator.generate(comment: "host-1")
        let pair2 = CryptoKitEd25519KeyGenerator.generate(comment: "host-2")
        let pubKey1 = try NIOSSHPublicKey(openSSHPublicKey: pair1.publicKeyAuthorizedLine)
        let pubKey2 = try NIOSSHPublicKey(openSSHPublicKey: pair2.publicKeyAuthorizedLine)

        let store = TofuHostKeyStore(userDefaults: defaults)
        XCTAssertNil(store.trustedFingerprint(host: "devbox.example.com", port: 22))

        // 1. First connection trusts and persists fingerprint
        let firstDecision = store.verifyOrTrust(host: "DevBox.Example.COM", port: 22, hostKey: pubKey1)
        XCTAssertEqual(firstDecision, .trustedFirstUse(fingerprint: pair1.fingerprintSha256))

        // 2. Reload from UserDefaults and confirm persistence + repeat verification
        let reloaded = TofuHostKeyStore(userDefaults: defaults)
        XCTAssertEqual(reloaded.trustedFingerprint(host: "devbox.example.com", port: 22), pair1.fingerprintSha256)
        XCTAssertEqual(
            reloaded.verifyOrTrust(host: "devbox.example.com", port: 22, hostKey: pubKey1),
            .verified(fingerprint: pair1.fingerprintSha256)
        )

        // 3. Different key on same host:port is rejected and does NOT overwrite stored fingerprint
        let mismatch = reloaded.verifyOrTrust(host: "devbox.example.com", port: 22, hostKey: pubKey2)
        XCTAssertEqual(mismatch, .mismatch(expected: pair1.fingerprintSha256, actual: pair2.fingerprintSha256))
        XCTAssertEqual(reloaded.trustedFingerprint(host: "devbox.example.com", port: 22), pair1.fingerprintSha256)

        // 4. Different port is tracked independently
        XCTAssertEqual(
            reloaded.verifyOrTrust(host: "devbox.example.com", port: 2222, hostKey: pubKey2),
            .trustedFirstUse(fingerprint: pair2.fingerprintSha256)
        )

        // 5. Explicit reset allows re-trusting new host key
        reloaded.resetFingerprint(host: "devbox.example.com", port: 22)
        XCTAssertNil(reloaded.trustedFingerprint(host: "devbox.example.com", port: 22))
        XCTAssertEqual(
            reloaded.verifyOrTrust(host: "devbox.example.com", port: 22, hostKey: pubKey2),
            .trustedFirstUse(fingerprint: pair2.fingerprintSha256)
        )
    }
}
