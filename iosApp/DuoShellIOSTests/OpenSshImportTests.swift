// MIT License
// Copyright (c) 2026 DuoShell Contributors

@testable import DuoShell
import DuoShellShared
import Foundation
import XCTest

final class OpenSshImportTests: XCTestCase {
    func testParseMultiHostConfigSkipsWildcardsAndDeduplicatesImport() {
        let config = """
            Host *
                ServerAliveInterval 60

            Host app-server
                HostName 198.51.100.42
                User deploy
                Port 2202
                IdentityFile ~/.ssh/id_ed25519

            Host jump-node
                HostName 203.0.113.7
                ProxyJump bastion
        """

        let result = IosOpenSshImportBridgeKt.parseIosOpenSshConfig(configText: config)
        XCTAssertEqual(result.profiles.count, 2)
        XCTAssertEqual(result.profiles[0].alias, "app-server")
        XCTAssertEqual(result.profiles[0].host, "198.51.100.42")
        XCTAssertEqual(result.profiles[0].port, 2202)
        XCTAssertEqual(result.profiles[0].username, "deploy")
        XCTAssertEqual(result.profiles[0].authMethod, .privateKey)
        XCTAssertEqual(result.profiles[1].alias, "jump-node")
        XCTAssertEqual(result.profiles[1].username, "root")
        XCTAssertTrue(result.warnings.contains(where: { $0.contains("ProxyJump") }))
        XCTAssertTrue(result.warnings.contains(where: { $0.contains("IdentityFile") }))

        let store = InMemorySettingsKeyValueStore(initial: [:])
        let controller = IosDuoShellSessionController(
            transportFactory: nil,
            credentialStore: InMemoryIosCredentialStoreBridge(),
            profileStore: store
        )
        defer { controller.dispose() }

        let first = IosOpenSshImportBridgeKt.importIosProfilesDeduplicated(
            controller: controller,
            candidates: result.profiles
        )
        XCTAssertEqual(first.importedCount, 2)
        XCTAssertEqual(first.skippedDuplicateCount, 0)

        let second = IosOpenSshImportBridgeKt.importIosProfilesDeduplicated(
            controller: controller,
            candidates: result.profiles
        )
        XCTAssertEqual(second.importedCount, 0)
        XCTAssertEqual(second.skippedDuplicateCount, 2)
    }

    func testFileLoaderReadsUtf8AndEnforcesSizeLimit() throws {
        let tmpDir = FileManager.default.temporaryDirectory
        let smallUrl = tmpDir.appendingPathComponent("duoshell-ssh-small-\(UUID().uuidString).conf")
        let bigUrl = tmpDir.appendingPathComponent("duoshell-ssh-big-\(UUID().uuidString).conf")
        defer {
            try? FileManager.default.removeItem(at: smallUrl)
            try? FileManager.default.removeItem(at: bigUrl)
        }

        let sample = "Host demo\n  HostName 192.0.2.5\n  User tester\n"
        try sample.write(to: smallUrl, atomically: true, encoding: .utf8)
        let loaded = try OpenSshConfigFileLoader.readConfigText(from: smallUrl, maxBytes: 1024)
        XCTAssertEqual(loaded, sample)

        let oversized = String(repeating: "A", count: 2048)
        try oversized.write(to: bigUrl, atomically: true, encoding: .utf8)
        XCTAssertThrowsError(try OpenSshConfigFileLoader.readConfigText(from: bigUrl, maxBytes: 1024)) { error in
            XCTAssertEqual(error as? OpenSshConfigFileError, .fileTooLarge(maxBytes: 1024))
        }
    }
}
