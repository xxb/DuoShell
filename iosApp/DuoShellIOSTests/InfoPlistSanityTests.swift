// MIT License
// Copyright (c) 2026 DuoShell Contributors

import Foundation
import XCTest

final class InfoPlistSanityTests: XCTestCase {
    func testInfoPlistDeclaresHighRefreshRateForComposeMultiplatform() {
        let value = Bundle.main.object(forInfoDictionaryKey: "CADisableMinimumFrameDurationOnPhone") as? Bool
        XCTAssertEqual(
            value,
            true,
            "Info.plist must declare CADisableMinimumFrameDurationOnPhone = true to pass Compose Multiplatform PlistSanityCheck on iOS hardware."
        )
    }

    func testInfoPlistDeclaresLocalNetworkUsageDescription() {
        let value = Bundle.main.object(forInfoDictionaryKey: "NSLocalNetworkUsageDescription") as? String
        XCTAssertNotNil(value)
        XCTAssertFalse(
            value?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true,
            "Info.plist must declare a non-empty NSLocalNetworkUsageDescription for local-network SSH connections."
        )
    }

    func testBundledSharedAssetsPresentInMainBundle() {
        let fontUrl = Bundle.main.url(forResource: "MapleMono-NF-CN-Regular", withExtension: "ttf")
            ?? Bundle.main.url(forResource: "MapleMono-NF-CN-Regular", withExtension: "ttf", subdirectory: "fonts")
        XCTAssertNotNil(
            fontUrl,
            "Shared MapleMono-NF-CN-Regular.ttf must be bundled into DuoShell.app resources."
        )
        let deckUrl = Bundle.main.url(forResource: "default_deck", withExtension: "json")
            ?? Bundle.main.url(forResource: "default_deck", withExtension: "json", subdirectory: "layouts")
        XCTAssertNotNil(
            deckUrl,
            "Shared default_deck.json must be bundled into DuoShell.app resources."
        )
    }
}
