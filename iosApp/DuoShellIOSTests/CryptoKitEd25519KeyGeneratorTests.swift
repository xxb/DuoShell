// MIT License
// Copyright (c) 2026 DuoShell Contributors

import CryptoKit
import NIOSSH
@testable import DuoShell
import XCTest

final class CryptoKitEd25519KeyGeneratorTests: XCTestCase {
    func testGenerateAndRoundTripOpenSshEd25519KeyPair() throws {
        let pair = CryptoKitEd25519KeyGenerator.generate(comment: "unit-test")

        XCTAssertTrue(pair.publicKeyAuthorizedLine.hasPrefix("ssh-ed25519 "))
        XCTAssertTrue(pair.publicKeyAuthorizedLine.hasSuffix(" unit-test"))
        XCTAssertTrue(pair.fingerprintSha256.hasPrefix("SHA256:"))
        XCTAssertTrue(pair.privateKeyOpenSshPem.contains("-----BEGIN OPENSSH PRIVATE KEY-----"))
        XCTAssertTrue(pair.privateKeyOpenSshPem.contains("-----END OPENSSH PRIVATE KEY-----"))

        let parsedCurveKey = try CryptoKitEd25519KeyGenerator.parseCurve25519PrivateKey(
            fromOpenSshPem: pair.privateKeyOpenSshPem
        )
        let nioPrivateKey = try CryptoKitEd25519KeyGenerator.parseNioSshPrivateKey(
            fromOpenSshPem: pair.privateKeyOpenSshPem
        )
        let parsedPublicKey = try NIOSSHPublicKey(openSSHPublicKey: pair.publicKeyAuthorizedLine)

        XCTAssertEqual(nioPrivateKey.publicKey, parsedPublicKey)
        XCTAssertEqual(TofuHostKeyStore.sha256Fingerprint(of: parsedPublicKey), pair.fingerprintSha256)

        // Verify CryptoKit signature round-trip with the parsed private key
        let message = Data("duoshell-ios-ed25519-verify".utf8)
        let signature = try parsedCurveKey.signature(for: message)
        XCTAssertTrue(parsedCurveKey.publicKey.isValidSignature(signature, for: message))
    }

    func testRejectsMalformedAndEncryptedOpenSshPrivateKeys() {
        XCTAssertThrowsError(
            try CryptoKitEd25519KeyGenerator.parseCurve25519PrivateKey(fromOpenSshPem: "not-a-pem")
        ) { error in
            XCTAssertEqual(error as? OpenSshKeyError, .invalidPemEnvelope)
        }

        let badB64 = """
        -----BEGIN OPENSSH PRIVATE KEY-----
        %%%INVALID_BASE64%%%
        -----END OPENSSH PRIVATE KEY-----
        """
        XCTAssertThrowsError(
            try CryptoKitEd25519KeyGenerator.parseCurve25519PrivateKey(fromOpenSshPem: badB64)
        ) { error in
            XCTAssertEqual(error as? OpenSshKeyError, .invalidBase64)
        }

        // Minimal openssh-key-v1 header with cipher "aes256-ctr" and kdf "bcrypt"
        var encrypted = Data("openssh-key-v1\0".utf8)
        func appendString(_ s: String) {
            let bytes = Data(s.utf8)
            var len = UInt32(bytes.count).bigEndian
            withUnsafeBytes(of: &len) { encrypted.append(contentsOf: $0) }
            encrypted.append(bytes)
        }
        appendString("aes256-ctr")
        appendString("bcrypt")
        appendString("")
        let encryptedPem = """
        -----BEGIN OPENSSH PRIVATE KEY-----
        \(encrypted.base64EncodedString())
        -----END OPENSSH PRIVATE KEY-----
        """
        XCTAssertThrowsError(
            try CryptoKitEd25519KeyGenerator.parseCurve25519PrivateKey(fromOpenSshPem: encryptedPem)
        ) { error in
            XCTAssertEqual(error as? OpenSshKeyError, .encryptedKeyUnsupported)
        }
    }
}
