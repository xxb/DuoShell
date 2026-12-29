// MIT License
// Copyright (c) 2026 DuoShell Contributors

@testable import DuoShell
import XCTest

final class HardwareKeyTranslatorTests: XCTestCase {
    func testSpecialNavigationAndControlKeys() {
        XCTAssertEqual(
            HardwareKeyTranslator.translate(
                hidUsageRawValue: HardwareKeyTranslator.usageEscape,
                characters: "",
                charactersIgnoringModifiers: "",
                modifiers: []
            ),
            Data([0x1B])
        )
        XCTAssertEqual(
            HardwareKeyTranslator.translate(
                hidUsageRawValue: HardwareKeyTranslator.usageTab,
                characters: "\t",
                charactersIgnoringModifiers: "\t",
                modifiers: []
            ),
            Data([0x09])
        )
        XCTAssertEqual(
            HardwareKeyTranslator.translate(
                hidUsageRawValue: HardwareKeyTranslator.usageTab,
                characters: "\t",
                charactersIgnoringModifiers: "\t",
                modifiers: [.shift]
            ),
            Data("\u{1B}[Z".utf8)
        )
        XCTAssertEqual(
            HardwareKeyTranslator.translate(
                hidUsageRawValue: HardwareKeyTranslator.usageEnter,
                characters: "\r",
                charactersIgnoringModifiers: "\r",
                modifiers: []
            ),
            Data([0x0D])
        )
        XCTAssertEqual(
            HardwareKeyTranslator.translate(
                hidUsageRawValue: HardwareKeyTranslator.usageBackspace,
                characters: "",
                charactersIgnoringModifiers: "",
                modifiers: []
            ),
            Data([0x7F])
        )
        XCTAssertEqual(
            HardwareKeyTranslator.translate(
                hidUsageRawValue: HardwareKeyTranslator.usageForwardDelete,
                characters: "",
                charactersIgnoringModifiers: "",
                modifiers: []
            ),
            Data("\u{1B}[3~".utf8)
        )
    }

    func testArrowsHomeEndPageUpDownAndModifiers() {
        XCTAssertEqual(
            HardwareKeyTranslator.translate(
                hidUsageRawValue: HardwareKeyTranslator.usageUpArrow,
                characters: "",
                charactersIgnoringModifiers: "",
                modifiers: []
            ),
            Data("\u{1B}[A".utf8)
        )
        XCTAssertEqual(
            HardwareKeyTranslator.translate(
                hidUsageRawValue: HardwareKeyTranslator.usageDownArrow,
                characters: "",
                charactersIgnoringModifiers: "",
                modifiers: []
            ),
            Data("\u{1B}[B".utf8)
        )
        XCTAssertEqual(
            HardwareKeyTranslator.translate(
                hidUsageRawValue: HardwareKeyTranslator.usageRightArrow,
                characters: "",
                charactersIgnoringModifiers: "",
                modifiers: [.control]
            ),
            Data("\u{1B}[1;5C".utf8)
        )
        XCTAssertEqual(
            HardwareKeyTranslator.translate(
                hidUsageRawValue: HardwareKeyTranslator.usageLeftArrow,
                characters: "",
                charactersIgnoringModifiers: "",
                modifiers: []
            ),
            Data("\u{1B}[D".utf8)
        )
        XCTAssertEqual(
            HardwareKeyTranslator.translate(
                hidUsageRawValue: HardwareKeyTranslator.usageHome,
                characters: "",
                charactersIgnoringModifiers: "",
                modifiers: []
            ),
            Data("\u{1B}[H".utf8)
        )
        XCTAssertEqual(
            HardwareKeyTranslator.translate(
                hidUsageRawValue: HardwareKeyTranslator.usageEnd,
                characters: "",
                charactersIgnoringModifiers: "",
                modifiers: []
            ),
            Data("\u{1B}[F".utf8)
        )
        XCTAssertEqual(
            HardwareKeyTranslator.translate(
                hidUsageRawValue: HardwareKeyTranslator.usagePageUp,
                characters: "",
                charactersIgnoringModifiers: "",
                modifiers: []
            ),
            Data("\u{1B}[5~".utf8)
        )
        XCTAssertEqual(
            HardwareKeyTranslator.translate(
                hidUsageRawValue: HardwareKeyTranslator.usagePageDown,
                characters: "",
                charactersIgnoringModifiers: "",
                modifiers: []
            ),
            Data("\u{1B}[6~".utf8)
        )
    }

    func testCtrlAltAndCommandPassthrough() {
        XCTAssertEqual(
            HardwareKeyTranslator.translate(
                hidUsageRawValue: 0,
                characters: "c",
                charactersIgnoringModifiers: "c",
                modifiers: [.control]
            ),
            Data([0x03])
        )
        XCTAssertEqual(
            HardwareKeyTranslator.translate(
                hidUsageRawValue: 0,
                characters: "d",
                charactersIgnoringModifiers: "d",
                modifiers: [.control]
            ),
            Data([0x04])
        )
        XCTAssertEqual(
            HardwareKeyTranslator.translate(
                hidUsageRawValue: HardwareKeyTranslator.usageSpacebar,
                characters: " ",
                charactersIgnoringModifiers: " ",
                modifiers: [.control]
            ),
            Data([0x00])
        )
        XCTAssertEqual(
            HardwareKeyTranslator.translate(
                hidUsageRawValue: 0,
                characters: "f",
                charactersIgnoringModifiers: "f",
                modifiers: [.alternate]
            ),
            Data("\u{1B}f".utf8)
        )
        // Cmd shortcuts must return nil so UIKit/iPadOS handles them
        XCTAssertNil(
            HardwareKeyTranslator.translate(
                hidUsageRawValue: 0,
                characters: "v",
                charactersIgnoringModifiers: "v",
                modifiers: [.command]
            )
        )
    }

    func testApplicationCursorKeysModeEmitsSs3ForUnmodifiedNavigation() {
        XCTAssertEqual(
            HardwareKeyTranslator.translate(
                hidUsageRawValue: HardwareKeyTranslator.usageUpArrow,
                characters: "",
                charactersIgnoringModifiers: "",
                modifiers: [],
                applicationCursorKeys: true
            ),
            Data("\u{1B}OA".utf8)
        )
        XCTAssertEqual(
            HardwareKeyTranslator.translate(
                hidUsageRawValue: HardwareKeyTranslator.usageDownArrow,
                characters: "",
                charactersIgnoringModifiers: "",
                modifiers: [],
                applicationCursorKeys: true
            ),
            Data("\u{1B}OB".utf8)
        )
        XCTAssertEqual(
            HardwareKeyTranslator.translate(
                hidUsageRawValue: HardwareKeyTranslator.usageHome,
                characters: "",
                charactersIgnoringModifiers: "",
                modifiers: [],
                applicationCursorKeys: true
            ),
            Data("\u{1B}OH".utf8)
        )
        XCTAssertEqual(
            HardwareKeyTranslator.translate(
                hidUsageRawValue: HardwareKeyTranslator.usageEnd,
                characters: "",
                charactersIgnoringModifiers: "",
                modifiers: [],
                applicationCursorKeys: true
            ),
            Data("\u{1B}OF".utf8)
        )
        // Modified arrows keep CSI 1;<mod><final> even in application cursor mode
        XCTAssertEqual(
            HardwareKeyTranslator.translate(
                hidUsageRawValue: HardwareKeyTranslator.usageRightArrow,
                characters: "",
                charactersIgnoringModifiers: "",
                modifiers: [.control],
                applicationCursorKeys: true
            ),
            Data("\u{1B}[1;5C".utf8)
        )
    }
}
