// MIT License
// Copyright (c) 2026 DuoShell Contributors

import Crypto
@testable import DuoShell
import DuoShellShared
import NIOCore
import NIOPosix
import NIOSSH
import XCTest

final class SwiftNioSshTransportTests: XCTestCase {
    func testPreferredTransportProtectionSchemesIncludeBundledAndEtmMacAliases() {
        let schemes = SwiftNioSshTransportFactory.preferredTransportProtectionSchemes
        XCTAssertGreaterThanOrEqual(schemes.count, 2)
        let leadingBundled = schemes.prefix(2)
        XCTAssertTrue(
            leadingBundled.allSatisfy { $0.macName == nil },
            "Bundled native schemes must stay first so swift-nio-ssh selects them after MAC negotiation."
        )
        XCTAssertEqual(
            Set(leadingBundled.map { $0.cipherName }),
            ["aes256-gcm@openssh.com", "aes128-gcm@openssh.com"]
        )

        let aliasSchemes = schemes.filter { $0.macName != nil }
        XCTAssertTrue(
            aliasSchemes.allSatisfy { $0.cipherName == "aes256-gcm@openssh.com" },
            "MAC-advertising aliases declare aes256-gcm@openssh.com."
        )

        let macNames = Set(aliasSchemes.compactMap { $0.macName })
        XCTAssertTrue(macNames.contains("hmac-sha2-256-etm@openssh.com"))
        XCTAssertTrue(macNames.contains("hmac-sha2-512-etm@openssh.com"))
        XCTAssertTrue(macNames.contains("hmac-sha2-256"))
        XCTAssertTrue(macNames.contains("hmac-sha2-512"))
        XCTAssertTrue(macNames.contains("umac-128-etm@openssh.com"))
    }

    func testEtmAliasProtectionRoundTripsBinaryPacketViaBundledAes256Gcm() throws {
        XCTAssertEqual(Aes256GcmHmacSha256EtmProtection.cipherBlockSize, 16)
        XCTAssertEqual(Aes256GcmHmacSha256EtmProtection.keySizes.encryptionKeySize, 32)
        XCTAssertEqual(Aes256GcmHmacSha256EtmProtection.keySizes.ivSize, 12)

        let iv = [UInt8](0..<12)
        let encKey = SymmetricKey(data: [UInt8](0..<32))
        let macKey = SymmetricKey(data: [UInt8](0..<16))
        let keys = NIOSSHSessionKeys(
            initialInboundIV: iv,
            initialOutboundIV: iv,
            inboundEncryptionKey: encKey,
            outboundEncryptionKey: encKey,
            inboundMACKey: macKey,
            outboundMACKey: macKey
        )

        let protection = try Aes256GcmHmacSha256EtmProtection(initialKeys: keys)
        XCTAssertEqual(protection.macBytes, 16)
        XCTAssertFalse(protection.lengthEncrypted)

        let payload = Array("duoshell-etm-test".utf8)
        let paddingLen = 16 - ((1 + payload.count) % 16)
        let finalPaddingLen = paddingLen < 4 ? paddingLen + 16 : paddingLen
        let packetLength = UInt32(1 + payload.count + finalPaddingLen)

        let allocator = ByteBufferAllocator()
        var buffer = allocator.buffer(capacity: 128)
        buffer.writeInteger(packetLength, endianness: .big)
        buffer.writeInteger(UInt8(finalPaddingLen))
        buffer.writeBytes(payload)
        buffer.writeBytes(Array(repeating: UInt8(0), count: finalPaddingLen))

        try protection.encryptPacket(&buffer, sequenceNumber: 0)
        try protection.decryptFirstBlock(&buffer)
        var decrypted = try protection.decryptAndVerifyRemainingPacket(&buffer, sequenceNumber: 0)

        let decodedBytes = decrypted.readBytes(length: decrypted.readableBytes)
        XCTAssertEqual(decodedBytes, payload)
    }

    func testSingleAttemptUserAuthDelegateReportsRejectionAndUnsupportedMethod() throws {
        let group = MultiThreadedEventLoopGroup(numberOfThreads: 1)
        defer { try? group.syncShutdownGracefully() }
        let loop = group.next()

        let profile = HostProfile(
            id: "test-host-1",
            alias: "mpc2",
            host: "192.0.2.1",
            port: 22,
            username: "tester",
            authMethod: .password,
            startupCommand: "",
            fallbackHosts: [],
            vaultKeyPath: nil
        )
        let secret = HostSecret(password: "secret-pass", privateKeyPem: "", passphrase: "")
        let delegate = SingleAttemptUserAuthDelegate(profile: profile, secret: secret)

        // First call with .all succeeds with the password offer.
        let p1 = loop.makePromise(of: NIOSSHUserAuthenticationOffer?.self)
        delegate.nextAuthenticationType(availableMethods: .all, nextChallengePromise: p1)
        let firstOffer = try p1.futureResult.wait()
        XCTAssertEqual(firstOffer?.username, "tester")

        // Second call (after server USERAUTH_FAILURE still allowing password) fails with authenticationRejected.
        let p2 = loop.makePromise(of: NIOSSHUserAuthenticationOffer?.self)
        delegate.nextAuthenticationType(availableMethods: [.password, .publicKey], nextChallengePromise: p2)
        XCTAssertThrowsError(try p2.futureResult.wait()) { error in
            guard case SwiftNioSshAuthError.authenticationRejected = error else {
                return XCTFail("Expected authenticationRejected, got \(error)")
            }
        }

        // Rejected password attempt where server follows up with reduced methods ([.publicKey]) still reports authenticationRejected.
        let reducedFollowUpDelegate = SingleAttemptUserAuthDelegate(profile: profile, secret: secret)
        let pReduced1 = loop.makePromise(of: NIOSSHUserAuthenticationOffer?.self)
        reducedFollowUpDelegate.nextAuthenticationType(availableMethods: .all, nextChallengePromise: pReduced1)
        XCTAssertEqual(try pReduced1.futureResult.wait()?.username, "tester")

        let pReduced2 = loop.makePromise(of: NIOSSHUserAuthenticationOffer?.self)
        reducedFollowUpDelegate.nextAuthenticationType(availableMethods: [.publicKey], nextChallengePromise: pReduced2)
        XCTAssertThrowsError(try pReduced2.futureResult.wait()) { error in
            guard case SwiftNioSshAuthError.authenticationRejected = error else {
                return XCTFail("Expected authenticationRejected after reduced follow-up methods, got \(error)")
            }
        }

        // Fresh delegate against publickey-only server fails with unsupportedAuthMethod.
        let pubKeyOnlyDelegate = SingleAttemptUserAuthDelegate(profile: profile, secret: secret)
        let p3 = loop.makePromise(of: NIOSSHUserAuthenticationOffer?.self)
        pubKeyOnlyDelegate.nextAuthenticationType(availableMethods: [.publicKey], nextChallengePromise: p3)
        XCTAssertThrowsError(try p3.futureResult.wait()) { error in
            guard case SwiftNioSshAuthError.unsupportedAuthMethod(let requested, let available) = error else {
                return XCTFail("Expected unsupportedAuthMethod, got \(error)")
            }
            XCTAssertEqual(requested, "password")
            XCTAssertEqual(available, [.publicKey])
        }
    }

    func testDescribeSshErrorProducesActionableMessages() {
        let rejected = describeSshError(SwiftNioSshAuthError.authenticationRejected)
        XCTAssertFalse(rejected.isEmpty)
        XCTAssertTrue(rejected.lowercased().contains("rejected"))

        let unsupported = describeSshError(
            SwiftNioSshAuthError.unsupportedAuthMethod(requested: "password", available: [.publicKey])
        )
        XCTAssertTrue(unsupported.contains("password"))
        XCTAssertTrue(unsupported.contains("publickey"))
    }

    func testBoundedByteAccumulatorTruncatesAtLimit() {
        var acc = BoundedByteAccumulator(limitBytes: 5)
        acc.append(Array("abc".utf8))
        XCTAssertFalse(acc.truncated)
        acc.append(Array("defg".utf8))
        XCTAssertTrue(acc.truncated)
        XCTAssertEqual(acc.count, 5)
        XCTAssertEqual(acc.utf8String(), "abcde")
    }

    func testOutOfBandExecStateMachineHandlesSuccessFailureSignalAndTimeout() {
        var ok = SshOutOfBandExecStateMachine(maxStdoutBytes: 2048)
        ok.onExecSuccess()
        ok.onStdout(Array("hello".utf8))
        ok.onExitStatus(0)
        let okResult = ok.makeResult(timedOut: false, timeoutMs: 1_000)
        XCTAssertEqual(okResult.output, "hello")
        XCTAssertNil(okResult.errorMessage)
        XCTAssertFalse(okResult.timedOut)

        var err = SshOutOfBandExecStateMachine(maxStdoutBytes: 2048)
        err.onStderr(Array("denied".utf8))
        err.onExitStatus(1)
        let errResult = err.makeResult(timedOut: false, timeoutMs: 1_000)
        XCTAssertNil(errResult.output)
        XCTAssertEqual(errResult.errorMessage, "denied")

        var sig = SshOutOfBandExecStateMachine(maxStdoutBytes: 2048)
        sig.onExitSignal("TERM")
        let sigResult = sig.makeResult(timedOut: false, timeoutMs: 1_000)
        XCTAssertTrue(sigResult.errorMessage?.contains("TERM") == true)

        let timeoutResult = ok.makeResult(timedOut: true, timeoutMs: 500)
        XCTAssertTrue(timeoutResult.timedOut)
        XCTAssertNil(timeoutResult.output)
    }

    func testOutOfBandObserveStateMachineAndRegistryCancelAll() {
        var machine = SshOutOfBandObserveStateMachine()
        XCTAssertEqual(machine.onChannelSuccess(), .sendExecRequest)
        XCTAssertEqual(machine.onChannelSuccess(), .enterStreaming)
        XCTAssertEqual(machine.requestCancel(), .sendDetachAndClose)
        let cancelledClose = machine.makeCloseResult(error: nil)
        XCTAssertEqual(cancelledClose.exitCode, 0)
        XCTAssertNil(cancelledClose.errorMessage)

        var rejected = SshOutOfBandObserveStateMachine()
        if case .closeWithError = rejected.onChannelFailure() {
            // expected
        } else {
            XCTFail("Expected closeWithError on PTY rejection")
        }

        final class SpyHandle: IosOutOfBandStreamHandle {
            var cancelCount = 0
            func cancel() { cancelCount += 1 }
        }
        let registry = OobSubchannelRegistry()
        let h1 = SpyHandle()
        let h2 = SpyHandle()
        _ = registry.register(h1)
        let id2 = registry.register(h2)
        registry.remove(id2)
        registry.cancelAll()
        XCTAssertEqual(h1.cancelCount, 1)
        XCTAssertEqual(h2.cancelCount, 0)
    }
}
