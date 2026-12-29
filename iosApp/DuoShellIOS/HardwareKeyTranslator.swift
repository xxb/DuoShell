// MIT License
// Copyright (c) 2026 DuoShell Contributors

import Foundation
import UIKit

struct HardwareKeyModifiers: OptionSet, Equatable {
    let rawValue: UInt8

    static let shift = HardwareKeyModifiers(rawValue: 1 << 0)
    static let control = HardwareKeyModifiers(rawValue: 1 << 1)
    static let alternate = HardwareKeyModifiers(rawValue: 1 << 2)
    static let command = HardwareKeyModifiers(rawValue: 1 << 3)

    init(rawValue: UInt8) {
        self.rawValue = rawValue
    }

    init(uiFlags: UIKeyModifierFlags) {
        var value: UInt8 = 0
        if uiFlags.contains(.shift) { value |= Self.shift.rawValue }
        if uiFlags.contains(.control) { value |= Self.control.rawValue }
        if uiFlags.contains(.alternate) { value |= Self.alternate.rawValue }
        if uiFlags.contains(.command) { value |= Self.command.rawValue }
        self.rawValue = value
    }
}

/// Pure-Swift VT100/xterm hardware keyboard translator for Magic Keyboard, Smart Keyboard, and
/// external Bluetooth keyboards on iPad and iPhone.
enum HardwareKeyTranslator {
    // USB HID Keyboard Usage IDs (matching UIKeyboardHIDUsage rawValue)
    static let usageEnter: Int = UIKeyboardHIDUsage.keyboardReturnOrEnter.rawValue
    static let usageKeypadEnter: Int = UIKeyboardHIDUsage.keypadEnter.rawValue
    static let usageEscape: Int = UIKeyboardHIDUsage.keyboardEscape.rawValue
    static let usageBackspace: Int = UIKeyboardHIDUsage.keyboardDeleteOrBackspace.rawValue
    static let usageTab: Int = UIKeyboardHIDUsage.keyboardTab.rawValue
    static let usageSpacebar: Int = UIKeyboardHIDUsage.keyboardSpacebar.rawValue
    static let usageForwardDelete: Int = UIKeyboardHIDUsage.keyboardDeleteForward.rawValue
    static let usageHome: Int = UIKeyboardHIDUsage.keyboardHome.rawValue
    static let usageEnd: Int = UIKeyboardHIDUsage.keyboardEnd.rawValue
    static let usagePageUp: Int = UIKeyboardHIDUsage.keyboardPageUp.rawValue
    static let usagePageDown: Int = UIKeyboardHIDUsage.keyboardPageDown.rawValue
    static let usageRightArrow: Int = UIKeyboardHIDUsage.keyboardRightArrow.rawValue
    static let usageLeftArrow: Int = UIKeyboardHIDUsage.keyboardLeftArrow.rawValue
    static let usageDownArrow: Int = UIKeyboardHIDUsage.keyboardDownArrow.rawValue
    static let usageUpArrow: Int = UIKeyboardHIDUsage.keyboardUpArrow.rawValue

    static func translate(uiKey: UIKey, applicationCursorKeys: Bool = false) -> Data? {
        translate(
            hidUsageRawValue: uiKey.keyCode.rawValue,
            characters: uiKey.characters,
            charactersIgnoringModifiers: uiKey.charactersIgnoringModifiers,
            modifiers: HardwareKeyModifiers(uiFlags: uiKey.modifierFlags),
            applicationCursorKeys: applicationCursorKeys
        )
    }

    static func translate(
        hidUsageRawValue: Int,
        characters: String,
        charactersIgnoringModifiers: String,
        modifiers: HardwareKeyModifiers,
        applicationCursorKeys: Bool = false
    ) -> Data? {
        // Never hijack iPadOS/iOS Cmd shortcuts (Cmd+Space, Cmd+Tab, Cmd+C/V, etc.).
        if modifiers.contains(.command) {
            return nil
        }

        if let special = translateSpecialKey(
            hidUsageRawValue: hidUsageRawValue,
            modifiers: modifiers,
            applicationCursorKeys: applicationCursorKeys
        ) {
            return special
        }

        if modifiers.contains(.control) {
            let base = charactersIgnoringModifiers.isEmpty ? characters : charactersIgnoringModifiers
            if let ctrlByte = resolveControlByte(for: base, hidUsageRawValue: hidUsageRawValue) {
                if modifiers.contains(.alternate) {
                    return Data([0x1B, ctrlByte])
                }
                return Data([ctrlByte])
            }
        }

        if modifiers.contains(.alternate) {
            let text = charactersIgnoringModifiers.isEmpty ? characters : charactersIgnoringModifiers
            if !text.isEmpty, let utf8 = text.data(using: .utf8) {
                var out = Data([0x1B])
                out.append(utf8)
                return out
            }
        }

        guard !characters.isEmpty else { return nil }
        // Ignore non-printable UIKit private-use function key scalars (U+F700..U+F8FF).
        if characters.unicodeScalars.allSatisfy({ $0.value >= 0xF700 && $0.value <= 0xF8FF }) {
            return nil
        }
        return characters.data(using: .utf8)
    }

    private static func translateSpecialKey(
        hidUsageRawValue: Int,
        modifiers: HardwareKeyModifiers,
        applicationCursorKeys: Bool
    ) -> Data? {
        switch hidUsageRawValue {
        case usageEscape:
            return Data([0x1B])
        case usageEnter, usageKeypadEnter:
            return modifiers.contains(.alternate) ? Data([0x1B, 0x0D]) : Data([0x0D])
        case usageBackspace:
            return modifiers.contains(.alternate) ? Data([0x1B, 0x7F]) : Data([0x7F])
        case usageForwardDelete:
            return Data("\u{1B}[3~".utf8)
        case usageTab:
            return modifiers.contains(.shift) ? Data("\u{1B}[Z".utf8) : Data([0x09])
        case usageUpArrow:
            return csiCursorSequence(finalByte: "A", modifiers: modifiers, applicationCursorKeys: applicationCursorKeys)
        case usageDownArrow:
            return csiCursorSequence(finalByte: "B", modifiers: modifiers, applicationCursorKeys: applicationCursorKeys)
        case usageRightArrow:
            return csiCursorSequence(finalByte: "C", modifiers: modifiers, applicationCursorKeys: applicationCursorKeys)
        case usageLeftArrow:
            return csiCursorSequence(finalByte: "D", modifiers: modifiers, applicationCursorKeys: applicationCursorKeys)
        case usageHome:
            return csiCursorSequence(finalByte: "H", modifiers: modifiers, applicationCursorKeys: applicationCursorKeys)
        case usageEnd:
            return csiCursorSequence(finalByte: "F", modifiers: modifiers, applicationCursorKeys: applicationCursorKeys)
        case usagePageUp:
            return Data("\u{1B}[5~".utf8)
        case usagePageDown:
            return Data("\u{1B}[6~".utf8)
        default:
            return nil
        }
    }

    private static func csiCursorSequence(
        finalByte: String,
        modifiers: HardwareKeyModifiers,
        applicationCursorKeys: Bool
    ) -> Data {
        var modCode = 1
        if modifiers.contains(.shift) { modCode += 1 }
        if modifiers.contains(.alternate) { modCode += 2 }
        if modifiers.contains(.control) { modCode += 4 }
        if modCode == 1 {
            let prefix = applicationCursorKeys ? "\u{1B}O" : "\u{1B}["
            return Data("\(prefix)\(finalByte)".utf8)
        }
        return Data("\u{1B}[1;\(modCode)\(finalByte)".utf8)
    }

    private static func resolveControlByte(for text: String, hidUsageRawValue: Int) -> UInt8? {
        if hidUsageRawValue == usageSpacebar {
            return 0x00
        }
        guard let scalar = text.unicodeScalars.first else { return nil }
        let code = scalar.value
        switch code {
        case 0x61...0x7A: // a..z
            return UInt8(code - 0x60)
        case 0x41...0x5A: // A..Z
            return UInt8(code - 0x40)
        case 0x40, 0x20: // @, space -> NUL
            return 0x00
        case 0x5B: // [ -> ESC
            return 0x1B
        case 0x5C: // \ -> FS
            return 0x1C
        case 0x5D: // ] -> GS
            return 0x1D
        case 0x5E, 0x36: // ^ / 6 -> RS
            return 0x1E
        case 0x5F, 0x2D: // _ / - -> US
            return 0x1F
        case 0x3F: // ? -> DEL
            return 0x7F
        default:
            return nil
        }
    }
}
