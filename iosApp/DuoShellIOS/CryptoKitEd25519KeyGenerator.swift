// MIT License
// Copyright (c) 2026 DuoShell Contributors

import CryptoKit
import Foundation
import NIOSSH
import Security

enum OpenSshKeyError: Error, LocalizedError, Equatable {
    case invalidPemEnvelope
    case invalidBase64
    case unsupportedFormat(String)
    case encryptedKeyUnsupported
    case unsupportedKeyType(String)
    case corruptedKeyData(String)

    var errorDescription: String? {
        switch self {
        case .invalidPemEnvelope:
            return "Invalid OpenSSH private key PEM header/footer."
        case .invalidBase64:
            return "OpenSSH private key body is not valid Base64."
        case .unsupportedFormat(let detail):
            return "Unsupported SSH private key format: \(detail)"
        case .encryptedKeyUnsupported:
            return "Passphrase-encrypted OpenSSH private keys are not yet supported on iOS; use an unencrypted Ed25519 key or password auth."
        case .unsupportedKeyType(let keyType):
            return "Unsupported SSH key algorithm '\(keyType)'. DuoShell iOS supports ssh-ed25519 keys."
        case .corruptedKeyData(let reason):
            return "Corrupted OpenSSH Ed25519 key data: \(reason)"
        }
    }
}

struct GeneratedOpenSshKeyPair: Equatable {
    let publicKeyAuthorizedLine: String
    let privateKeyOpenSshPem: String
    let fingerprintSha256: String
}

/// Standards-compliant OpenSSH Ed25519 keypair generator and parser backed by Apple `CryptoKit`.
enum CryptoKitEd25519KeyGenerator {
    private static let keyType = "ssh-ed25519"
    private static let authMagic = Data("openssh-key-v1\0".utf8)
    private static let pemHeader = "-----BEGIN OPENSSH PRIVATE KEY-----"
    private static let pemFooter = "-----END OPENSSH PRIVATE KEY-----"
    private static let blockSize = 8

    static func generate(comment: String = "duoshell-ios") -> GeneratedOpenSshKeyPair {
        let privateKey = Curve25519.Signing.PrivateKey()
        return encode(privateKey: privateKey, comment: comment)
    }

    static func encode(
        privateKey: Curve25519.Signing.PrivateKey,
        comment: String = "duoshell-ios"
    ) -> GeneratedOpenSshKeyPair {
        let publicKeyBytes = privateKey.publicKey.rawRepresentation
        let privateSeedBytes = privateKey.rawRepresentation

        var pubBlob = Data()
        appendSshString(Data(keyType.utf8), to: &pubBlob)
        appendSshString(publicKeyBytes, to: &pubBlob)

        let publicKeyLine = comment.isEmpty
            ? "\(keyType) \(pubBlob.base64EncodedString())"
            : "\(keyType) \(pubBlob.base64EncodedString()) \(comment)"

        let digest = SHA256.hash(data: pubBlob)
        let fingerprint = "SHA256:" + Data(digest).base64EncodedString().trimmingCharacters(in: CharacterSet(charactersIn: "="))

        var checkBytes = [UInt8](repeating: 0, count: 4)
        _ = SecRandomCopyBytes(kSecRandomDefault, checkBytes.count, &checkBytes)
        let checkInt = (UInt32(checkBytes[0]) << 24)
            | (UInt32(checkBytes[1]) << 16)
            | (UInt32(checkBytes[2]) << 8)
            | UInt32(checkBytes[3])

        var privSection = Data()
        appendUInt32(checkInt, to: &privSection)
        appendUInt32(checkInt, to: &privSection)
        appendSshString(Data(keyType.utf8), to: &privSection)
        appendSshString(publicKeyBytes, to: &privSection)
        var combinedKey = Data()
        combinedKey.append(privateSeedBytes)
        combinedKey.append(publicKeyBytes)
        appendSshString(combinedKey, to: &privSection)
        appendSshString(Data(comment.utf8), to: &privSection)

        var padByte: UInt8 = 1
        while privSection.count % blockSize != 0 {
            privSection.append(padByte)
            padByte = padByte &+ 1
        }

        var envelope = Data()
        envelope.append(authMagic)
        appendSshString(Data("none".utf8), to: &envelope) // ciphername
        appendSshString(Data("none".utf8), to: &envelope) // kdfname
        appendSshString(Data(), to: &envelope)             // kdfoptions
        appendUInt32(1, to: &envelope)                     // number of keys
        appendSshString(pubBlob, to: &envelope)
        appendSshString(privSection, to: &envelope)

        let wrapped = wrapBase64(envelope.base64EncodedString(), lineLength: 70)
        let pem = "\(pemHeader)\n\(wrapped)\n\(pemFooter)\n"

        return GeneratedOpenSshKeyPair(
            publicKeyAuthorizedLine: publicKeyLine,
            privateKeyOpenSshPem: pem,
            fingerprintSha256: fingerprint
        )
    }

    static func parseCurve25519PrivateKey(fromOpenSshPem pem: String) throws -> Curve25519.Signing.PrivateKey {
        let lines = pem
            .replacingOccurrences(of: "\r\n", with: "\n")
            .replacingOccurrences(of: "\r", with: "\n")
            .split(separator: "\n", omittingEmptySubsequences: true)
            .map { $0.trimmingCharacters(in: .whitespaces) }

        guard let startIdx = lines.firstIndex(of: pemHeader),
              let endIdx = lines.lastIndex(of: pemFooter),
              startIdx < endIdx
        else {
            throw OpenSshKeyError.invalidPemEnvelope
        }

        let b64Body = lines[(startIdx + 1)..<endIdx].joined()
        guard let raw = Data(base64Encoded: b64Body) else {
            throw OpenSshKeyError.invalidBase64
        }

        var reader = SshWireReader(data: raw)
        let magic = try reader.readBytes(count: authMagic.count)
        guard magic == authMagic else {
            throw OpenSshKeyError.unsupportedFormat("missing openssh-key-v1 header")
        }

        let cipher = try reader.readString()
        let kdf = try reader.readString()
        _ = try reader.readData() // kdfoptions
        guard cipher == "none" && kdf == "none" else {
            throw OpenSshKeyError.encryptedKeyUnsupported
        }

        let keyCount = try reader.readUInt32()
        guard keyCount >= 1 else {
            throw OpenSshKeyError.corruptedKeyData("zero keys in container")
        }

        let outerPubBlob = try reader.readData()
        let privateBlock = try reader.readData()

        var privReader = SshWireReader(data: privateBlock)
        let check1 = try privReader.readUInt32()
        let check2 = try privReader.readUInt32()
        guard check1 == check2 else {
            throw OpenSshKeyError.corruptedKeyData("checkint mismatch")
        }

        let alg = try privReader.readString()
        guard alg == keyType else {
            throw OpenSshKeyError.unsupportedKeyType(alg)
        }

        let innerPub = try privReader.readData()
        let privCombined = try privReader.readData()
        _ = try privReader.readData() // comment

        guard innerPub.count == 32 else {
            throw OpenSshKeyError.corruptedKeyData("expected 32-byte Ed25519 public key")
        }
        guard privCombined.count == 64 else {
            throw OpenSshKeyError.corruptedKeyData("expected 64-byte Ed25519 private+public material")
        }

        let seed = privCombined.prefix(32)
        let embeddedPub = privCombined.suffix(32)
        guard embeddedPub == innerPub else {
            throw OpenSshKeyError.corruptedKeyData("embedded public key mismatch")
        }

        // Verify outer public blob matches inner key
        var pubReader = SshWireReader(data: outerPubBlob)
        let outerAlg = try pubReader.readString()
        let outerPub = try pubReader.readData()
        guard outerAlg == keyType && outerPub == innerPub else {
            throw OpenSshKeyError.corruptedKeyData("outer public key blob mismatch")
        }

        // Validate OpenSSH deterministic padding bytes 1, 2, 3...
        var expectedPad: UInt8 = 1
        while privReader.remainingCount > 0 {
            let b = try privReader.readByte()
            guard b == expectedPad else {
                throw OpenSshKeyError.corruptedKeyData("invalid padding sequence")
            }
            expectedPad = expectedPad &+ 1
        }

        do {
            let key = try Curve25519.Signing.PrivateKey(rawRepresentation: seed)
            guard key.publicKey.rawRepresentation == innerPub else {
                throw OpenSshKeyError.corruptedKeyData("derived public key does not match stored public key")
            }
            return key
        } catch let err as OpenSshKeyError {
            throw err
        } catch {
            throw OpenSshKeyError.corruptedKeyData(error.localizedDescription)
        }
    }

    static func parseNioSshPrivateKey(fromOpenSshPem pem: String) throws -> NIOSSHPrivateKey {
        let curveKey = try parseCurve25519PrivateKey(fromOpenSshPem: pem)
        return NIOSSHPrivateKey(ed25519Key: curveKey)
    }

    private static func appendUInt32(_ value: UInt32, to data: inout Data) {
        var big = value.bigEndian
        withUnsafeBytes(of: &big) { data.append(contentsOf: $0) }
    }

    private static func appendSshString(_ bytes: Data, to data: inout Data) {
        appendUInt32(UInt32(bytes.count), to: &data)
        data.append(bytes)
    }

    private static func wrapBase64(_ b64: String, lineLength: Int) -> String {
        var lines: [Substring] = []
        var idx = b64.startIndex
        while idx < b64.endIndex {
            let end = b64.index(idx, offsetBy: lineLength, limitedBy: b64.endIndex) ?? b64.endIndex
            lines.append(b64[idx..<end])
            idx = end
        }
        return lines.joined(separator: "\n")
    }
}

private struct SshWireReader {
    private let data: Data
    private var offset: Int = 0

    init(data: Data) {
        self.data = data
    }

    var remainingCount: Int {
        data.count - offset
    }

    mutating func readByte() throws -> UInt8 {
        guard offset < data.count else {
            throw OpenSshKeyError.corruptedKeyData("unexpected end of key data")
        }
        let b = data[data.startIndex + offset]
        offset += 1
        return b
    }

    mutating func readBytes(count: Int) throws -> Data {
        guard count >= 0, offset + count <= data.count else {
            throw OpenSshKeyError.corruptedKeyData("truncated key payload")
        }
        let start = data.startIndex + offset
        let slice = data[start..<(start + count)]
        offset += count
        return Data(slice)
    }

    mutating func readUInt32() throws -> UInt32 {
        let bytes = try readBytes(count: 4)
        let b0 = UInt32(bytes[bytes.startIndex])
        let b1 = UInt32(bytes[bytes.startIndex + 1])
        let b2 = UInt32(bytes[bytes.startIndex + 2])
        let b3 = UInt32(bytes[bytes.startIndex + 3])
        return (b0 << 24) | (b1 << 16) | (b2 << 8) | b3
    }

    mutating func readData() throws -> Data {
        let length = try readUInt32()
        guard length <= UInt32(remainingCount) else {
            throw OpenSshKeyError.corruptedKeyData("field length exceeds remaining payload")
        }
        return try readBytes(count: Int(length))
    }

    mutating func readString() throws -> String {
        let bytes = try readData()
        guard let str = String(data: bytes, encoding: .utf8) else {
            throw OpenSshKeyError.corruptedKeyData("invalid UTF-8 string field")
        }
        return str
    }
}
