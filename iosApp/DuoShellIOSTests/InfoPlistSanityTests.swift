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
}
