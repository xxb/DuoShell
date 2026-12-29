/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ime.duo

import dev.duoshell.terminal.SpecialKey
import dev.duoshell.terminal.TerminalEmulator
import dev.duoshell.terminal.TerminalKeyModifiers

/**
 * Latch state for touch-operated `CTRL` / `ALT` extra-bar keys in `KeyboardMode.SYSTEM_IME`.
 */
enum class TerminalModifierLatch {
    OFF,
    LATCHED,
    LOCKED
}

/**
 * Immutable snapshot of effective modifier state for the System IME extra-keys bar.
 */
data class TerminalSystemImeModifiers(
    val ctrlLatch: TerminalModifierLatch = TerminalModifierLatch.OFF,
    val altLatch: TerminalModifierLatch = TerminalModifierLatch.OFF,
    val hardwareCtrlHeld: Boolean = false
) {
    val isCtrlEffective: Boolean
        get() = hardwareCtrlHeld || ctrlLatch != TerminalModifierLatch.OFF

    val isAltEffective: Boolean
        get() = altLatch != TerminalModifierLatch.OFF
}

/**
 * Pure-JVM direct-stream terminal input processor for `KeyboardMode.SYSTEM_IME`.
 *
 * Replaces line-buffered chat-box submission with Termux-style immediate PTY byte streaming so Vim
 * normal/insert commands, bash/zsh Tab completion, live Backspace, `sudo` prompts, `Ctrl`/`Alt`
 * chords, and CJK IME commits all behave natively without intermediate local buffering.
 */
class TerminalSystemImeProcessor(
    private val emulatorProvider: () -> TerminalEmulator?,
    private val sendBytes: (ByteArray) -> Unit,
    private val onUserActivity: () -> Unit = {},
    private val onModifiersChanged: (TerminalSystemImeModifiers) -> Unit = {}
) {
    private var ctrlLatch: TerminalModifierLatch = TerminalModifierLatch.OFF
    private var altLatch: TerminalModifierLatch = TerminalModifierLatch.OFF
    private var hardwareCtrlHeld: Boolean = false
    private var lastCtrlTapMs: Long = 0L
    private var lastAltTapMs: Long = 0L

    var modifiers: TerminalSystemImeModifiers = TerminalSystemImeModifiers()
        private set

    fun tapCtrl(nowMs: Long = System.currentTimeMillis()) {
        val outcome = advanceModifierOnTap(ctrlLatch, lastCtrlTapMs, nowMs)
        ctrlLatch = outcome.first
        lastCtrlTapMs = outcome.second
        publishModifiers()
    }

    fun lockCtrl() {
        ctrlLatch = if (ctrlLatch == TerminalModifierLatch.LOCKED) {
            TerminalModifierLatch.OFF
        } else {
            TerminalModifierLatch.LOCKED
        }
        publishModifiers()
    }

    fun tapAlt(nowMs: Long = System.currentTimeMillis()) {
        val outcome = advanceModifierOnTap(altLatch, lastAltTapMs, nowMs)
        altLatch = outcome.first
        lastAltTapMs = outcome.second
        publishModifiers()
    }

    fun lockAlt() {
        altLatch = if (altLatch == TerminalModifierLatch.LOCKED) {
            TerminalModifierLatch.OFF
        } else {
            TerminalModifierLatch.LOCKED
        }
        publishModifiers()
    }

    fun setHardwareCtrlHeld(held: Boolean) {
        if (hardwareCtrlHeld == held) return
        hardwareCtrlHeld = held
        publishModifiers()
    }

    fun consumeOneShot() {
        var changed = false
        if (ctrlLatch == TerminalModifierLatch.LATCHED) {
            ctrlLatch = TerminalModifierLatch.OFF
            changed = true
        }
        if (altLatch == TerminalModifierLatch.LATCHED) {
            altLatch = TerminalModifierLatch.OFF
            changed = true
        }
        if (changed) {
            publishModifiers()
        }
    }

    /**
     * Emits a universal soft newline (`Ctrl+J` / LF `0x0A`, or `ESC CR` when `Alt` is held)
     * matching `DeckKeyActionDispatcher` so agent prompts like `agy` and Claude Code insert a
     * newline instead of submitting.
     */
    fun onSoftNewline() {
        val bytes = if (modifiers.isAltEffective && !modifiers.isCtrlEffective) {
            byteArrayOf(ASCII_ESC, '\r'.code.toByte())
        } else {
            byteArrayOf('\n'.code.toByte())
        }
        emitBytes(bytes)
        consumeOneShot()
    }

    /**
     * Streams committed IME text directly to the active PTY session.
     *
     * Standalone `"\n"` triggers [onSoftNewline] (LF `0x0A`), `"\r"` triggers `SpecialKey.ENTER`
     * (CR `0x0D`), single characters with active `Ctrl`/`Alt` emit modified control/ESC bytes,
     * multi-line text uses `encodePaste`, and regular text streams directly as UTF-8 bytes.
     */
    fun onCommitText(text: String) {
        if (text.isEmpty()) return
        val emulator = emulatorProvider() ?: return
        val ctrl = modifiers.isCtrlEffective
        val alt = modifiers.isAltEffective

        if (text == "\n") {
            onSoftNewline()
            return
        }
        if (text == "\r") {
            onSpecialKey(SpecialKey.ENTER)
            return
        }

        if ((ctrl || alt) && text.codePointCount(0, text.length) == 1) {
            when (val codePoint = text.codePointAt(0)) {
                '\n'.code -> onSoftNewline()
                '\r'.code -> onSpecialKey(SpecialKey.ENTER)
                else -> {
                    emitBytes(
                        encodeDirectCodePoint(
                            emulator = emulator,
                            codePoint = codePoint,
                            shift = false,
                            alt = alt,
                            ctrl = ctrl
                        )
                    )
                    consumeOneShot()
                }
            }
            return
        }

        val payload = if (text.contains('\n') || text.contains('\r')) {
            emulator.encodePaste(text)
        } else {
            text.toByteArray(Charsets.UTF_8)
        }
        emitBytes(payload)
    }

    /**
     * Streams one or more terminal backspace events (`0x7F` / modified) immediately to the PTY.
     */
    fun onDeleteBackward(count: Int = 1) {
        val emulator = emulatorProvider() ?: return
        val bytes = TerminalSinkKeyEncoder.encodeBackspace(emulator, count)
        if (bytes.isNotEmpty()) {
            emitBytes(bytes)
        }
    }

    /**
     * Streams a [SpecialKey] combined with both explicit and sticky `Ctrl`/`Alt` modifiers.
     */
    fun onSpecialKey(key: SpecialKey, shift: Boolean = false, alt: Boolean = false, ctrl: Boolean = false) {
        val emulator = emulatorProvider() ?: return
        val mergedAlt = alt || modifiers.isAltEffective
        val mergedCtrl = ctrl || modifiers.isCtrlEffective
        val bytes = emulator.encodeSpecialKey(
            key = key,
            shift = shift,
            alt = mergedAlt,
            ctrl = mergedCtrl
        )
        if (bytes.isNotEmpty()) {
            emitBytes(bytes)
        }
        consumeOneShot()
    }

    /**
     * Handles an Android `ACTION_DOWN` key event from the system IME or hardware keyboard.
     *
     * Returns `false` for system navigation/modifier-only keys (`BACK`, volume, power, Shift/Ctrl/Alt)
     * so normal Android handling is preserved.
     */
    fun onAndroidKeyDown(keyCode: Int, unicodeChar: Int, metaState: Int): Boolean {
        if (keyCode in IGNORED_SYSTEM_KEYCODES || isModifierOnlyKeyCode(keyCode)) {
            return false
        }
        val emulator = emulatorProvider() ?: return false
        val encoded = encodeAndroidKeyBytes(emulator, keyCode, unicodeChar, metaState) ?: return false
        if (encoded.isEmpty()) return false
        emitBytes(encoded)
        consumeOneShot()
        return true
    }

    private fun encodeAndroidKeyBytes(
        emulator: TerminalEmulator,
        keyCode: Int,
        unicodeChar: Int,
        metaState: Int
    ): ByteArray? {
        val alt = (metaState and TerminalKeyCodeMap.META_ALT_ON) != 0 || modifiers.isAltEffective
        val ctrl = (metaState and TerminalKeyCodeMap.META_CTRL_ON) != 0 || modifiers.isCtrlEffective
        val mergedMeta = mergeMetaState(metaState, alt = alt, ctrl = ctrl)
        return encodeHardwareKeyBytes(emulator, keyCode, unicodeChar, mergedMeta)
    }

    private fun mergeMetaState(metaState: Int, alt: Boolean, ctrl: Boolean): Int {
        val cleared = metaState and (TerminalKeyCodeMap.META_ALT_ON or TerminalKeyCodeMap.META_CTRL_ON).inv()
        return cleared or
            (if (alt) TerminalKeyCodeMap.META_ALT_ON else 0) or
            (if (ctrl) TerminalKeyCodeMap.META_CTRL_ON else 0)
    }

    private fun emitBytes(bytes: ByteArray) {
        if (bytes.isEmpty()) return
        onUserActivity()
        sendBytes(bytes)
    }

    private fun publishModifiers() {
        val next = TerminalSystemImeModifiers(
            ctrlLatch = ctrlLatch,
            altLatch = altLatch,
            hardwareCtrlHeld = hardwareCtrlHeld
        )
        if (next != modifiers) {
            modifiers = next
            onModifiersChanged(next)
        }
    }

    private fun advanceModifierOnTap(
        current: TerminalModifierLatch,
        lastTapMs: Long,
        nowMs: Long
    ): Pair<TerminalModifierLatch, Long> = when (current) {
        TerminalModifierLatch.OFF -> TerminalModifierLatch.LATCHED to nowMs
        TerminalModifierLatch.LATCHED -> {
            if (nowMs - lastTapMs <= DOUBLE_TAP_LOCK_WINDOW_MS) {
                TerminalModifierLatch.LOCKED to 0L
            } else {
                TerminalModifierLatch.OFF to 0L
            }
        }
        TerminalModifierLatch.LOCKED -> TerminalModifierLatch.OFF to 0L
    }

    companion object {
        internal const val DOUBLE_TAP_LOCK_WINDOW_MS: Long = 380L
        private const val COMBINING_ACCENT_FLAG: Int = 0x80000000.toInt()
        private const val ASCII_ESC: Byte = 0x1B
        private const val KEYCODE_NUMPAD_ENTER: Int = 160

        private val IGNORED_SYSTEM_KEYCODES: Set<Int> = setOf(
            // BACK, VOLUME_UP, VOLUME_DOWN, POWER, VOLUME_MUTE, MENU, HOME, APP_SWITCH, MEDIA_*
            4,
            24,
            25,
            26,
            164,
            82,
            3,
            187,
            85,
            87,
            88
        )

        private val MODIFIER_ONLY_KEYCODES: Set<Int> = setOf(
            // ALT_L/R, SHIFT_L/R, SYM, CTRL_L/R, CAPS_LOCK, SCROLL_LOCK, META_L/R, FUNCTION, NUM_LOCK
            57,
            58,
            59,
            60,
            63,
            113,
            114,
            115,
            116,
            117,
            118,
            119,
            143
        )

        internal fun isIgnoredSystemKeyCode(keyCode: Int): Boolean = keyCode in IGNORED_SYSTEM_KEYCODES

        internal fun isModifierOnlyKeyCode(keyCode: Int): Boolean = keyCode in MODIFIER_ONLY_KEYCODES

        internal fun isIgnoredOrModifierOnlyKey(keyCode: Int): Boolean =
            keyCode in IGNORED_SYSTEM_KEYCODES || isModifierOnlyKeyCode(keyCode)

        internal fun encodeHardwareKeyBytes(
            emulator: TerminalEmulator,
            keyCode: Int,
            unicodeChar: Int,
            metaState: Int
        ): ByteArray? {
            val shift = (metaState and TerminalKeyCodeMap.META_SHIFT_ON) != 0
            val alt = (metaState and TerminalKeyCodeMap.META_ALT_ON) != 0
            val ctrl = (metaState and TerminalKeyCodeMap.META_CTRL_ON) != 0
            val normalizedKeyCode = if (keyCode == KEYCODE_NUMPAD_ENTER) {
                TerminalKeyCodeMap.KEYCODE_ENTER
            } else {
                keyCode
            }
            val specialBytes = if (isMappedSpecialKeyCode(normalizedKeyCode)) {
                TerminalSinkKeyEncoder.encodeKey(emulator, normalizedKeyCode, metaState)?.takeIf { it.isNotEmpty() }
            } else {
                null
            }
            val usableUnicode = unicodeChar != 0 && (unicodeChar and COMBINING_ACCENT_FLAG) == 0
            return specialBytes
                ?: (
                    if (usableUnicode) {
                        encodeDirectCodePoint(
                            emulator = emulator,
                            codePoint = unicodeChar,
                            shift = shift,
                            alt = alt,
                            ctrl = ctrl
                        ).takeIf { it.isNotEmpty() }
                    } else {
                        null
                    }
                    )
                ?: TerminalSinkKeyEncoder.encodeKey(emulator, normalizedKeyCode, metaState)
        }

        private fun isMappedSpecialKeyCode(keyCode: Int): Boolean = when (keyCode) {
            TerminalKeyCodeMap.KEYCODE_ENTER,
            160, // KEYCODE_NUMPAD_ENTER
            TerminalKeyCodeMap.KEYCODE_DEL,
            TerminalKeyCodeMap.KEYCODE_FORWARD_DEL,
            TerminalKeyCodeMap.KEYCODE_TAB,
            TerminalKeyCodeMap.KEYCODE_ESCAPE,
            TerminalKeyCodeMap.KEYCODE_DPAD_UP,
            TerminalKeyCodeMap.KEYCODE_DPAD_DOWN,
            TerminalKeyCodeMap.KEYCODE_DPAD_LEFT,
            TerminalKeyCodeMap.KEYCODE_DPAD_RIGHT,
            TerminalKeyCodeMap.KEYCODE_MOVE_HOME,
            TerminalKeyCodeMap.KEYCODE_MOVE_END,
            TerminalKeyCodeMap.KEYCODE_PAGE_UP,
            TerminalKeyCodeMap.KEYCODE_PAGE_DOWN,
            TerminalKeyCodeMap.KEYCODE_INSERT,
            in TerminalKeyCodeMap.KEYCODE_F1..TerminalKeyCodeMap.KEYCODE_F12 -> true
            else -> false
        }

        internal fun encodeDirectCodePoint(
            emulator: TerminalEmulator,
            codePoint: Int,
            shift: Boolean,
            alt: Boolean,
            ctrl: Boolean
        ): ByteArray {
            val baseChar = if (Character.isBmpCodePoint(codePoint)) codePoint.toChar() else null
            if (shift || ctrl || alt) {
                val (baseCodePoint, shiftedCodePoint) = if (baseChar != null) {
                    TerminalSinkKeyEncoder.resolveModifiedCodePoints(baseChar, shift)
                } else {
                    codePoint to null
                }
                emulator.encodeModifiedPrintableKey(
                    baseCodePoint = baseCodePoint,
                    shiftedCodePoint = shiftedCodePoint,
                    modifiers = TerminalKeyModifiers(shift = shift, alt = alt, ctrl = ctrl)
                )?.let { return it }
            }
            if (!ctrl) {
                val utf8 = String(Character.toChars(codePoint)).toByteArray(Charsets.UTF_8)
                return if (alt) byteArrayOf(ASCII_ESC) + utf8 else utf8
            }
            val ctrlByte = if (baseChar != null) {
                if (!shift) {
                    TerminalSinkKeyEncoder.resolvePlainCtrlByte(baseChar)
                } else {
                    TerminalSinkKeyEncoder.resolveShiftedCtrlSymbolByte(baseChar)
                }
            } else {
                null
            }
            if (ctrlByte != null) {
                val raw = byteArrayOf(ctrlByte)
                return if (alt) byteArrayOf(ASCII_ESC) + raw else raw
            }

            val normalized = baseChar?.lowercaseChar()?.code ?: codePoint
            return emulator.encodeCsiUCodePoint(
                codePoint = normalized,
                shift = shift,
                alt = alt,
                ctrl = true,
                superMod = false
            )
        }
    }
}
