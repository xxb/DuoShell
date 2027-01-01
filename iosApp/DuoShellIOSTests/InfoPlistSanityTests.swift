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

    func testInfoPlistResolvesVersionStrings() {
        let shortVersion = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String
        XCTAssertNotNil(shortVersion)
        let trimmedShort = shortVersion?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        XCTAssertFalse(trimmedShort.isEmpty, "CFBundleShortVersionString must be non-empty.")
        XCTAssertFalse(
            trimmedShort.contains("$("),
            "CFBundleShortVersionString must be resolved, got '\(trimmedShort)'."
        )

        let buildVersion = Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String
        XCTAssertNotNil(buildVersion)
        let trimmedBuild = buildVersion?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let parsedBuild = Int(trimmedBuild)
        XCTAssertNotNil(parsedBuild, "CFBundleVersion must be an integer string, got '\(trimmedBuild)'.")
        XCTAssertGreaterThan(parsedBuild ?? 0, 0, "CFBundleVersion must be a positive integer.")
    }

    func testAppIconCompiledIntoMainBundle() {
        let directIconName = Bundle.main.object(forInfoDictionaryKey: "CFBundleIconName") as? String
        let bundleIcons = Bundle.main.object(forInfoDictionaryKey: "CFBundleIcons") as? [String: Any]
        let primaryIcon = bundleIcons?["CFBundlePrimaryIcon"] as? [String: Any]
        let primaryIconName = primaryIcon?["CFBundleIconName"] as? String
        XCTAssertTrue(
            directIconName == "AppIcon" || primaryIconName == "AppIcon",
            "Main bundle Info.plist must declare AppIcon via CFBundleIconName or CFBundleIcons.CFBundlePrimaryIcon.CFBundleIconName."
        )
    }
}
