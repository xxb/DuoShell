/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ime.duo

import dev.duoime.core.engine.InputSink
import dev.duoime.core.model.EditorContext
import dev.duoime.core.model.FieldKind
import dev.duoime.core.model.SinkCapabilities
import dev.duoime.core.model.SymbolTabId
import dev.duoime.core.protocol.ExtensionActionType
import dev.duoime.core.protocol.ExtensionConfig
import dev.duoime.core.protocol.ExtensionToolbarButton
import dev.duoshell.app.ime.SinkLineTracker
import dev.duoshell.app.platform.utf16CodePointCount
import dev.duoshell.app.platform.utf16OffsetByCodePoints
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.terminal.SpecialKey
import dev.duoshell.terminal.TerminalEmulator
import dev.duoshell.terminal.TerminalKeyModifiers

/**
 * Pure-JVM Android `KeyEvent` keyCode & metaState constants used by [TerminalSinkKeyEncoder] so
 * unit tests verify encoding without Android framework stubs.
 */
object TerminalKeyCodeMap {
    const val META_SHIFT_ON: Int = 1
    const val META_ALT_ON: Int = 2
    const val META_CTRL_ON: Int = 4096
    const val META_META_ON: Int = 65536

    const val KEYCODE_ENTER: Int = 66
    const val KEYCODE_NUMPAD_ENTER: Int = 160
    const val KEYCODE_DEL: Int = 67
    const val KEYCODE_FORWARD_DEL: Int = 112
    const val KEYCODE_TAB: Int = 61
    const val KEYCODE_SPACE: Int = 62
    const val KEYCODE_ESCAPE: Int = 111
    const val KEYCODE_DPAD_UP: Int = 19
    const val KEYCODE_DPAD_DOWN: Int = 20
    const val KEYCODE_DPAD_LEFT: Int = 21
    const val KEYCODE_DPAD_RIGHT: Int = 22
    const val KEYCODE_MOVE_HOME: Int = 122
    const val KEYCODE_MOVE_END: Int = 123
    const val KEYCODE_PAGE_UP: Int = 92
    const val KEYCODE_PAGE_DOWN: Int = 93
    const val KEYCODE_INSERT: Int = 124
    const val KEYCODE_F1: Int = 131
    const val KEYCODE_F12: Int = 142
    const val KEYCODE_0: Int = 7
    const val KEYCODE_9: Int = 16
    const val KEYCODE_A: Int = 29
    const val KEYCODE_C: Int = 31
    const val KEYCODE_J: Int = 38
    const val KEYCODE_M: Int = 41
    const val KEYCODE_U: Int = 49
    const val KEYCODE_Z: Int = 54
    const val KEYCODE_GRAVE: Int = 68
    const val KEYCODE_MINUS: Int = 69
    const val KEYCODE_EQUALS: Int = 70
    const val KEYCODE_LEFT_BRACKET: Int = 71
    const val KEYCODE_RIGHT_BRACKET: Int = 72
    const val KEYCODE_BACKSLASH: Int = 73
    const val KEYCODE_SEMICOLON: Int = 74
    const val KEYCODE_APOSTROPHE: Int = 75
    const val KEYCODE_SLASH: Int = 76
    const val KEYCODE_AT: Int = 77
    const val KEYCODE_COMMA: Int = 55
    const val KEYCODE_PERIOD: Int = 56
}

/**
 * Pure-JVM encoder converting DuoIME [InputSink.sendKey] calls into terminal PTY byte sequences.
 *
 * Matches DuoShell's `DeckKeyActionDispatcher` Ctrl semantics:
 * - Plain `Ctrl + a..z` and `Ctrl + [`/`\`/`]`/`^`/`_`/`@`/`space` (without Shift) as well as
 *   shifted C0 control punctuation (`Ctrl+^`, `Ctrl+_`, `Ctrl+@`, `Ctrl+?`) emit standard C0
 *   control bytes (`0x01..0x1A`, `0x1B..0x1F`, `0x00`), prefixed with `ESC` when combined with Alt.
 * - Special keys delegate to [TerminalEmulator.encodeSpecialKey].
 * - Other modified printable keys (e.g. `Ctrl+Shift+C`, `Alt+key`) delegate to
 *   [TerminalEmulator.encodeCsiUCodePoint] (or ESC-prefixed UTF-8 when CSI-u is not active).
 */
object TerminalSinkKeyEncoder {
    fun encodeKey(emulator: TerminalEmulator, keyCode: Int, metaState: Int): ByteArray? {
        val shift = (metaState and TerminalKeyCodeMap.META_SHIFT_ON) != 0
        val alt = (metaState and TerminalKeyCodeMap.META_ALT_ON) != 0
        val ctrl = (metaState and TerminalKeyCodeMap.META_CTRL_ON) != 0

        val special = toSpecialKey(keyCode)
        if (special != null) {
            return emulator.encodeSpecialKey(special, shift = shift, alt = alt, ctrl = ctrl)
        }

        val baseChar = toBaseAsciiChar(keyCode) ?: return null
        return encodePrintableKey(
            emulator = emulator,
            baseChar = baseChar,
            shift = shift,
            alt = alt,
            ctrl = ctrl
        )
    }

    fun encodeBackspace(emulator: TerminalEmulator, count: Int): ByteArray {
        val safeCount = count.coerceAtLeast(0)
        if (safeCount == 0) return ByteArray(0)
        val unit = emulator.encodeSpecialKey(SpecialKey.BACKSPACE)
        if (safeCount == 1) return unit
        val out = ByteArray(unit.size * safeCount)
        for (i in 0 until safeCount) {
            unit.copyInto(out, destinationOffset = i * unit.size)
        }
        return out
    }

    private fun encodePrintableKey(
        emulator: TerminalEmulator,
        baseChar: Char,
        shift: Boolean,
        alt: Boolean,
        ctrl: Boolean
    ): ByteArray {
        if (shift || ctrl || alt) {
            val (baseCodePoint, shiftedCodePoint) = resolveModifiedCodePoints(baseChar, shift)
            emulator.encodeModifiedPrintableKey(
                baseCodePoint = baseCodePoint,
                shiftedCodePoint = shiftedCodePoint,
                modifiers = TerminalKeyModifiers(shift = shift, alt = alt, ctrl = ctrl)
            )?.let { return it }
        }
        if (ctrl) {
            val c0 = if (!shift) {
                resolvePlainCtrlByte(baseChar)
            } else {
                resolveShiftedCtrlSymbolByte(shiftAsciiChar(baseChar))
            }
            if (c0 != null) {
                val raw = byteArrayOf(c0)
                return if (alt) byteArrayOf(0x1B) + raw else raw
            }
        }
        if (ctrl || alt) {
            return emulator.encodeCsiUCodePoint(
                codePoint = baseChar.lowercaseChar().code,
                shift = shift,
                alt = alt,
                ctrl = ctrl,
                superMod = false
            )
        }
        val effective = if (shift) shiftAsciiChar(baseChar) else baseChar
        return effective.toString().encodeToByteArray()
    }

    fun unshiftedAsciiBase(ch: Char): Char = UNSHIFTED_PUNCTUATION_MAP[ch] ?: ch.lowercaseChar()

    fun resolveModifiedCodePoints(charOrBase: Char, shift: Boolean): Pair<Int, Int?> {
        if (!shift) {
            val baseCode = charOrBase.lowercaseChar().code
            val effectiveCode = if (charOrBase.isUpperCase()) charOrBase.code else null
            return baseCode to effectiveCode
        }
        val baseChar = unshiftedAsciiBase(charOrBase)
        val resolvedShift = if (charOrBase != baseChar) charOrBase else shiftAsciiChar(baseChar)
        return baseChar.code to resolvedShift.code
    }

    fun resolveShiftedCtrlSymbolByte(ch: Char): Byte? = when (ch) {
        '^' -> 0x1E
        '_', '?' -> 0x1F
        '@' -> 0x00
        else -> null
    }

    fun resolvePlainCtrlByte(ch: Char): Byte? = when (ch.lowercaseChar()) {
        in 'a'..'z' -> (ch.lowercaseChar().code and 0x1F).toByte()
        '[', '3' -> 0x1B
        '\\', '4' -> 0x1C
        ']', '5' -> 0x1D
        '^', '6' -> 0x1E
        '_', '-', '7', '/', '?' -> 0x1F
        ' ', '@', '2', '`' -> 0x00
        '8' -> 0x7F
        else -> null
    }

    private val FUNCTION_KEYS: List<SpecialKey> = listOf(
        SpecialKey.F1,
        SpecialKey.F2,
        SpecialKey.F3,
        SpecialKey.F4,
        SpecialKey.F5,
        SpecialKey.F6,
        SpecialKey.F7,
        SpecialKey.F8,
        SpecialKey.F9,
        SpecialKey.F10,
        SpecialKey.F11,
        SpecialKey.F12
    )

    private val SPECIAL_KEY_BY_CODE: Map<Int, SpecialKey> = mapOf(
        TerminalKeyCodeMap.KEYCODE_ENTER to SpecialKey.ENTER,
        TerminalKeyCodeMap.KEYCODE_NUMPAD_ENTER to SpecialKey.ENTER,
        TerminalKeyCodeMap.KEYCODE_DEL to SpecialKey.BACKSPACE,
        TerminalKeyCodeMap.KEYCODE_FORWARD_DEL to SpecialKey.DELETE,
        TerminalKeyCodeMap.KEYCODE_TAB to SpecialKey.TAB,
        TerminalKeyCodeMap.KEYCODE_ESCAPE to SpecialKey.ESCAPE,
        TerminalKeyCodeMap.KEYCODE_DPAD_UP to SpecialKey.UP,
        TerminalKeyCodeMap.KEYCODE_DPAD_DOWN to SpecialKey.DOWN,
        TerminalKeyCodeMap.KEYCODE_DPAD_LEFT to SpecialKey.LEFT,
        TerminalKeyCodeMap.KEYCODE_DPAD_RIGHT to SpecialKey.RIGHT,
        TerminalKeyCodeMap.KEYCODE_MOVE_HOME to SpecialKey.HOME,
        TerminalKeyCodeMap.KEYCODE_MOVE_END to SpecialKey.END,
        TerminalKeyCodeMap.KEYCODE_PAGE_UP to SpecialKey.PAGE_UP,
        TerminalKeyCodeMap.KEYCODE_PAGE_DOWN to SpecialKey.PAGE_DOWN,
        TerminalKeyCodeMap.KEYCODE_INSERT to SpecialKey.INSERT
    )

    private val PUNCTUATION_CHAR_BY_CODE: Map<Int, Char> = mapOf(
        TerminalKeyCodeMap.KEYCODE_SPACE to ' ',
        TerminalKeyCodeMap.KEYCODE_GRAVE to '`',
        TerminalKeyCodeMap.KEYCODE_MINUS to '-',
        TerminalKeyCodeMap.KEYCODE_EQUALS to '=',
        TerminalKeyCodeMap.KEYCODE_LEFT_BRACKET to '[',
        TerminalKeyCodeMap.KEYCODE_RIGHT_BRACKET to ']',
        TerminalKeyCodeMap.KEYCODE_BACKSLASH to '\\',
        TerminalKeyCodeMap.KEYCODE_SEMICOLON to ';',
        TerminalKeyCodeMap.KEYCODE_APOSTROPHE to '\'',
        TerminalKeyCodeMap.KEYCODE_SLASH to '/',
        TerminalKeyCodeMap.KEYCODE_AT to '@',
        TerminalKeyCodeMap.KEYCODE_COMMA to ',',
        TerminalKeyCodeMap.KEYCODE_PERIOD to '.'
    )

    private val SHIFTED_PUNCTUATION_MAP: Map<Char, Char> = mapOf(
        '1' to '!',
        '2' to '@',
        '3' to '#',
        '4' to '$',
        '5' to '%',
        '6' to '^',
        '7' to '&',
        '8' to '*',
        '9' to '(',
        '0' to ')',
        '-' to '_',
        '=' to '+',
        '[' to '{',
        ']' to '}',
        '\\' to '|',
        ';' to ':',
        '\'' to '"',
        ',' to '<',
        '.' to '>',
        '/' to '?',
        '`' to '~'
    )

    private val UNSHIFTED_PUNCTUATION_MAP: Map<Char, Char> =
        SHIFTED_PUNCTUATION_MAP.entries.associate { (base, shifted) -> shifted to base }

    private fun toSpecialKey(keyCode: Int): SpecialKey? =
        SPECIAL_KEY_BY_CODE[keyCode] ?: if (keyCode in TerminalKeyCodeMap.KEYCODE_F1..TerminalKeyCodeMap.KEYCODE_F12) {
            FUNCTION_KEYS.getOrNull(keyCode - TerminalKeyCodeMap.KEYCODE_F1)
        } else {
            null
        }

    internal fun toBaseAsciiChar(keyCode: Int): Char? = when (keyCode) {
        in TerminalKeyCodeMap.KEYCODE_A..TerminalKeyCodeMap.KEYCODE_Z ->
            ('a'.code + (keyCode - TerminalKeyCodeMap.KEYCODE_A)).toChar()
        in TerminalKeyCodeMap.KEYCODE_0..TerminalKeyCodeMap.KEYCODE_9 ->
            ('0'.code + (keyCode - TerminalKeyCodeMap.KEYCODE_0)).toChar()
        else -> PUNCTUATION_CHAR_BY_CODE[keyCode]
    }

    private fun shiftAsciiChar(ch: Char): Char = when {
        ch in 'a'..'z' -> ch.uppercaseChar()
        else -> SHIFTED_PUNCTUATION_MAP[ch] ?: ch
    }
}

/**
 * [InputSink] bridging DuoIME's [dev.duoime.embed.KeyboardController] directly to DuoShell's
 * active PTY terminal session via [SinkCapabilities.TERMINAL].
 */
@Suppress("LongParameterList")
class DuoShellTerminalInputSink(
    private val emulatorProvider: () -> TerminalEmulator?,
    private val sendBytes: (ByteArray) -> Unit,
    private val onHostCommand: (action: String, payload: String) -> Boolean = { _, _ -> false },
    private val onCtrlKeyDispatched: () -> Unit = {},
    private val onUserActivity: () -> Unit = {},
    internal val lineTracker: SinkLineTracker? = null,
    private val onBytesEmitted: (ByteArray) -> Unit = {}
) : InputSink {
    override val capabilities: SinkCapabilities = SinkCapabilities.TERMINAL

    override fun commitText(text: CharSequence) {
        val raw = text.toString()
        if (raw.isEmpty()) return
        val bytes = raw.encodeToByteArray()
        lineTracker?.recordText(emulatorProvider(), raw)
        onUserActivity()
        sendBytes(bytes)
        onBytesEmitted(bytes)
    }

    override fun setComposing(text: CharSequence?) {
        // Terminal PTY sessions do not support Android composing spans; DuoIME renders active
        // pre-edit inline inside its CandidateBar.
    }

    override fun deleteBackward(count: Int) {
        val emulator = emulatorProvider() ?: return
        val bytes = TerminalSinkKeyEncoder.encodeBackspace(emulator, count)
        if (bytes.isNotEmpty()) {
            lineTracker?.recordBackspace(emulator, count)
            onUserActivity()
            sendBytes(bytes)
            onBytesEmitted(bytes)
        }
    }

    override fun sendKey(keyCode: Int, metaState: Int) {
        val emulator = emulatorProvider() ?: return
        val bytes = TerminalSinkKeyEncoder.encodeKey(emulator, keyCode, metaState) ?: return
        if (bytes.isEmpty()) return
        recordKeyOnLineTracker(emulator, keyCode, metaState, bytes)
        onUserActivity()
        sendBytes(bytes)
        onBytesEmitted(bytes)
        if ((metaState and TerminalKeyCodeMap.META_CTRL_ON) != 0) {
            onCtrlKeyDispatched()
        }
    }

    fun recordKeyOnLineTracker(
        emulator: TerminalEmulator?,
        keyCode: Int,
        metaState: Int,
        encodedBytes: ByteArray,
        explicitPrintableText: String? = null
    ) {
        val hasChordMods = (
            metaState and (
                TerminalKeyCodeMap.META_CTRL_ON or
                    TerminalKeyCodeMap.META_ALT_ON or
                    TerminalKeyCodeMap.META_META_ON
                )
            ) != 0
        val printableText = explicitPrintableText?.takeIf { !hasChordMods && it.isNotEmpty() }
            ?: resolveUnmodifiedPrintableText(keyCode, metaState, encodedBytes)
        when {
            keyCode == TerminalKeyCodeMap.KEYCODE_DEL && metaState == 0 ->
                lineTracker?.recordBackspace(emulator, 1)
            printableText != null ->
                lineTracker?.recordText(emulator, printableText)
            isLineResetModifiedKey(keyCode, metaState) ->
                lineTracker?.resetToStart(emulator)
            else ->
                lineTracker?.recordRawBytes(emulator, encodedBytes)
        }
    }

    private fun resolveUnmodifiedPrintableText(keyCode: Int, metaState: Int, encodedBytes: ByteArray): String? {
        val hasCtrlOrAlt = (metaState and (TerminalKeyCodeMap.META_CTRL_ON or TerminalKeyCodeMap.META_ALT_ON)) != 0
        if (hasCtrlOrAlt || TerminalSinkKeyEncoder.toBaseAsciiChar(keyCode) == null) return null
        val byteVal = encodedBytes.singleOrNull()?.let { it.toInt() and UNSIGNED_BYTE_MASK }
        return byteVal?.takeIf { it in PRINTABLE_ASCII_MIN..PRINTABLE_ASCII_MAX }?.toChar()?.toString()
    }

    private fun isLineResetModifiedKey(keyCode: Int, metaState: Int): Boolean {
        val ctrlOnly = (metaState and TerminalKeyCodeMap.META_CTRL_ON) != 0 &&
            (metaState and TerminalKeyCodeMap.META_ALT_ON) == 0 &&
            (metaState and TerminalKeyCodeMap.META_SHIFT_ON) == 0
        return ctrlOnly && keyCode in CTRL_LINE_RESET_KEYCODES
    }

    override fun performEditorAction(actionId: Int) {
        sendKey(TerminalKeyCodeMap.KEYCODE_ENTER, 0)
    }

    override fun sendHostCommand(action: String, payload: String): Boolean {
        onUserActivity()
        return when {
            action == DuoShellTerminalExtensionSpec.BUTTON_NL_ID ||
                payload == DuoShellTerminalExtensionSpec.CMD_SOFT_NEWLINE -> emitRawHostBytes(byteArrayOf(0x0A))
            action == DuoShellTerminalExtensionSpec.BUTTON_TMUX_PREFIX_ID ||
                payload == DuoShellTerminalExtensionSpec.CMD_TMUX_PREFIX -> emitRawHostBytes(byteArrayOf(0x02))
            action == DuoShellTerminalExtensionSpec.BUTTON_SHIFT_TAB_ID ||
                payload == DuoShellTerminalExtensionSpec.CMD_SHIFT_TAB -> {
                val emulator = emulatorProvider() ?: return false
                val bytes = emulator.encodeSpecialKey(SpecialKey.TAB, shift = true)
                bytes.isNotEmpty() && emitRawHostBytes(bytes)
            }
            else -> onHostCommand(action, payload)
        }
    }

    private fun emitRawHostBytes(bytes: ByteArray): Boolean {
        lineTracker?.recordRawBytes(emulatorProvider(), bytes)
        sendBytes(bytes)
        onBytesEmitted(bytes)
        return true
    }

    private companion object {
        private const val PRINTABLE_ASCII_MIN = 0x20
        private const val PRINTABLE_ASCII_MAX = 0x7E
        private const val UNSIGNED_BYTE_MASK = 0xFF
        private val CTRL_LINE_RESET_KEYCODES: Set<Int> = setOf(
            TerminalKeyCodeMap.KEYCODE_C,
            TerminalKeyCodeMap.KEYCODE_J,
            TerminalKeyCodeMap.KEYCODE_M,
            TerminalKeyCodeMap.KEYCODE_U,
            TerminalKeyCodeMap.KEYCODE_ENTER,
            TerminalKeyCodeMap.KEYCODE_NUMPAD_ENTER
        )
    }
}

/**
 * Toolbar button IDs & [EditorContext] factory for DuoShell's integrated DuoIME terminal mode.
 */
object DuoShellTerminalExtensionSpec {
    const val PACKAGE_NAME: String = "dev.duoshell.app"
    const val HOST_NAME: String = "DuoShell"
    const val BUTTON_ESC_ID: String = "esc"
    const val BUTTON_TAB_ID: String = "tab"
    const val BUTTON_CTRL_ID: String = "ctrl"
    const val BUTTON_NL_ID: String = "nl"
    const val BUTTON_PGUP_ID: String = "pgup"
    const val BUTTON_PGDN_ID: String = "pgdn"
    const val BUTTON_SHIFT_TAB_ID: String = "shift_tab"
    const val BUTTON_TMUX_PREFIX_ID: String = "ctrl_b"
    const val BUTTON_QUICK_INPUT_PREFIX: String = "quick_"
    const val MAX_QUICK_INPUT_LABEL_CODE_POINTS: Int = 16
    const val CMD_TOGGLE_CTRL: String = "toggle_ctrl"
    const val CMD_SOFT_NEWLINE: String = "soft_newline"
    const val CMD_SHIFT_TAB: String = "shift_tab"
    const val CMD_TMUX_PREFIX: String = "ctrl_b"
    const val SEND_KEY_SHIFT_TAB: String = "shift+tab"
    const val SEND_KEY_TMUX_PREFIX: String = "ctrl+b"

    enum class SoftCtrlVisualState {
        OFF,
        LATCHED,
        LOCKED,
        HARDWARE_HELD
    }

    fun formatQuickInputLabel(text: String): String {
        val codePoints = utf16CodePointCount(text)
        if (codePoints <= MAX_QUICK_INPUT_LABEL_CODE_POINTS) return text
        val endIdx = utf16OffsetByCodePoints(text, 0, MAX_QUICK_INPUT_LABEL_CODE_POINTS - 1)
        return "${text.substring(0, endIdx)}…"
    }

    private fun sendKeyBtn(
        id: String,
        label: String,
        value: String,
        repeatable: Boolean = false
    ): ExtensionToolbarButton = ExtensionToolbarButton(
        id = id,
        label = label,
        actionType = ExtensionActionType.SEND_KEY,
        value = value,
        repeatable = repeatable
    )

    fun buildToolbarButtons(): List<ExtensionToolbarButton> = listOf(
        sendKeyBtn("left", "←", TerminalKeyCodeMap.KEYCODE_DPAD_LEFT.toString(), repeatable = true),
        sendKeyBtn("up", "↑", TerminalKeyCodeMap.KEYCODE_DPAD_UP.toString(), repeatable = true),
        sendKeyBtn("down", "↓", TerminalKeyCodeMap.KEYCODE_DPAD_DOWN.toString(), repeatable = true),
        sendKeyBtn("right", "→", TerminalKeyCodeMap.KEYCODE_DPAD_RIGHT.toString(), repeatable = true)
    )

    fun buildAccessoryButtons(
        ctrlState: SoftCtrlVisualState = SoftCtrlVisualState.OFF,
        quickInputs: List<String> = AppSettings.DEFAULT_IME_QUICK_INPUTS
    ): List<ExtensionToolbarButton> {
        val ctrlLabel = if (ctrlState == SoftCtrlVisualState.HARDWARE_HELD) "L1^" else "CTRL"
        val cleanQuickInputs = AppSettings.sanitizeImeQuickInputs(quickInputs)
        return buildList {
            add(sendKeyBtn(BUTTON_ESC_ID, "ESC", TerminalKeyCodeMap.KEYCODE_ESCAPE.toString()))
            add(
                ExtensionToolbarButton(
                    id = BUTTON_TAB_ID,
                    label = "Tab",
                    actionType = ExtensionActionType.SEND_KEY,
                    value = TerminalKeyCodeMap.KEYCODE_TAB.toString(),
                    longPressActionType = ExtensionActionType.SEND_KEY,
                    longPressValue = SEND_KEY_SHIFT_TAB,
                    longPressLabel = "⇧"
                )
            )
            add(ExtensionToolbarButton(BUTTON_CTRL_ID, ctrlLabel, ExtensionActionType.MODIFIER, "ctrl"))
            add(ExtensionToolbarButton("alt", "ALT", ExtensionActionType.MODIFIER, "alt"))
            add(sendKeyBtn(BUTTON_TMUX_PREFIX_ID, "^B", SEND_KEY_TMUX_PREFIX))
            cleanQuickInputs.forEachIndexed { index, input ->
                add(
                    ExtensionToolbarButton(
                        id = "$BUTTON_QUICK_INPUT_PREFIX$index",
                        label = formatQuickInputLabel(input),
                        actionType = ExtensionActionType.SEND_TEXT,
                        value = input,
                        longPressSubmit = true
                    )
                )
            }
            add(sendKeyBtn("home", "Home", TerminalKeyCodeMap.KEYCODE_MOVE_HOME.toString()))
            add(sendKeyBtn("end", "End", TerminalKeyCodeMap.KEYCODE_MOVE_END.toString()))
            add(sendKeyBtn(BUTTON_PGUP_ID, "PgUp", TerminalKeyCodeMap.KEYCODE_PAGE_UP.toString(), repeatable = true))
            add(sendKeyBtn(BUTTON_PGDN_ID, "PgDn", TerminalKeyCodeMap.KEYCODE_PAGE_DOWN.toString(), repeatable = true))
        }
    }

    fun buildEditorContext(
        ctrlState: SoftCtrlVisualState = SoftCtrlVisualState.OFF,
        passwordTainted: Boolean = false,
        quickInputs: List<String> = AppSettings.DEFAULT_IME_QUICK_INPUTS
    ): EditorContext = EditorContext(
        packageName = PACKAGE_NAME,
        incognito = passwordTainted,
        fieldKind = FieldKind.TERMINAL,
        extension = ExtensionConfig(
            hostName = HOST_NAME,
            fieldKind = FieldKind.TERMINAL,
            defaultSymbolTab = SymbolTabId.CLI,
            gamepadPassthrough = true,
            toolbarButtons = buildToolbarButtons(),
            accessoryButtons = buildAccessoryButtons(ctrlState, quickInputs)
        )
    )
}
