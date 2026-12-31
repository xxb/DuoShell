/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import dev.duoshell.app.ime.duo.TerminalSinkKeyEncoder
import dev.duoshell.terminal.TerminalKeyModifiers

/**
 * Encodes modifier-chorded characters (`Ctrl`, `Alt`, `Super`, `Shift`) to legacy PTY bytes
 * or CSI-u sequences and keeps line tracking consistent.
 */
internal class DeckModifiedCharEncoder(private val env: DeckCharRouterEnv) {
    fun dispatchSingleModifiedLiteral(
        sink: DeckTerminalSink,
        baseCh: Char,
        mods: ActiveModifierSnapshot,
        fromSwipeReplace: Boolean
    ) {
        val effective = if (mods.isShift && !fromSwipeReplace) shiftUsKey(baseCh) else baseCh
        env.state.asciiBypass.clear()
        env.state.english.resetAssistState()
        env.providers.inputEngine()?.clearPreEdit()
        dispatchModifiedChar(sink, baseCh, effective, mods.copy(isShift = mods.isShift && !fromSwipeReplace))
        env.runtime.consumeOneShot()
    }

    fun dispatchModifiedChar(sink: DeckTerminalSink, baseCh: Char, effectiveCh: Char, mods: ActiveModifierSnapshot) {
        if (mods.isSuper) {
            dispatchSuperModifiedChar(sink, baseCh, mods)
            return
        }
        val encoded = if (mods.isShift || mods.isCtrl || mods.isAlt) {
            val normalizedBase = if (mods.isShift) {
                TerminalSinkKeyEncoder.unshiftedAsciiBase(baseCh)
            } else {
                baseCh.lowercaseChar()
            }
            sink.emulator.encodeModifiedPrintableKey(
                baseCodePoint = normalizedBase.code,
                shiftedCodePoint = if (mods.isShift) effectiveCh.code else null,
                modifiers = TerminalKeyModifiers(shift = mods.isShift, alt = mods.isAlt, ctrl = mods.isCtrl)
            )
        } else {
            null
        }
        when {
            encoded != null -> {
                sink.sendBytes(encoded)
                if (mods.isCtrl || mods.isAlt) {
                    updateLineTrackerForChord(sink, effectiveCh, mods.isCtrl, mods.isAlt)
                } else {
                    env.state.lineTracker.recordText(sink.emulator, effectiveCh.toString())
                }
            }
            mods.isCtrl -> dispatchLegacyCtrlChar(sink, baseCh, effectiveCh, mods)
            else -> {
                val payload = effectiveCh.toString().encodeToByteArray()
                if (mods.isAlt) {
                    sink.sendBytes(byteArrayOf(0x1B) + payload)
                    env.state.lineTracker.markOpaque(sink.emulator)
                } else {
                    sink.sendBytes(payload)
                    env.state.lineTracker.recordText(sink.emulator, effectiveCh.toString())
                }
            }
        }
    }

    private fun dispatchSuperModifiedChar(sink: DeckTerminalSink, baseCh: Char, mods: ActiveModifierSnapshot) {
        val lower = baseCh.lowercaseChar()
        when {
            !mods.isCtrl && !mods.isAlt && lower == 'v' -> env.host.onPasteClipboard()
            !mods.isCtrl && !mods.isAlt && lower == 'k' -> {
                sink.clearScreenAndScrollback()
                env.state.lineTracker.resetToStart(sink.emulator)
            }
            else -> {
                sink.sendBytes(
                    sink.emulator.encodeCsiUCodePoint(
                        lower.code,
                        mods.isShift,
                        mods.isAlt,
                        mods.isCtrl,
                        superMod = true
                    )
                )
                env.state.lineTracker.markOpaque(sink.emulator)
            }
        }
    }

    private fun dispatchLegacyCtrlChar(
        sink: DeckTerminalSink,
        baseCh: Char,
        effectiveCh: Char,
        mods: ActiveModifierSnapshot
    ) {
        val ctrlByte: Byte? = when (effectiveCh.lowercaseChar()) {
            in 'a'..'z' -> (effectiveCh.lowercaseChar().code and 0x1F).toByte()
            '[', '3' -> 0x1B
            '\\', '4' -> 0x1C
            ']', '5' -> 0x1D
            '^', '6' -> 0x1E
            '_', '-', '7', '/', '?' -> 0x1F
            ' ', '@', '2', '`' -> 0x00
            '8' -> 0x7F
            else -> null
        }
        val bytes = if (ctrlByte != null) {
            val raw = byteArrayOf(ctrlByte)
            if (mods.isAlt) byteArrayOf(0x1B) + raw else raw
        } else {
            sink.emulator.encodeCsiUCodePoint(
                baseCh.lowercaseChar().code,
                mods.isShift,
                mods.isAlt,
                ctrl = true,
                superMod = false
            )
        }
        sink.sendBytes(bytes)
        updateLineTrackerForChord(sink, effectiveCh, isCtrl = true, isAlt = mods.isAlt)
    }

    private fun updateLineTrackerForChord(sink: DeckTerminalSink, effectiveCh: Char, isCtrl: Boolean, isAlt: Boolean) {
        val resetsLine = isCtrl && !isAlt && effectiveCh.lowercaseChar() in CTRL_LINE_RESET_CHARS
        if (resetsLine) {
            env.state.lineTracker.resetToStart(
                sink.emulator
            )
        } else {
            env.state.lineTracker.markOpaque(sink.emulator)
        }
    }
}
