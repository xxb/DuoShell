/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import dev.duoime.core.model.ChineseVariant
import dev.duoime.engine.lite.CANDIDATE_DEFAULT_WINDOW_ROWS
import dev.duoime.engine.lite.CANDIDATE_EXPANDED_ROWS
import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoime.engine.lite.LiteLocalEngine
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.platform.utf16CodePointCount
import dev.duoshell.terminal.SpecialKey
import dev.duoshell.terminal.TerminalEmulator

internal val CTRL_LINE_RESET_CHARS: Set<Char> = setOf('c', 'u', 'j', 'm')

internal val GAMEPAD_IME_SPECIAL_HANDLERS: Map<SpecialKey, (DeckKeyActionDispatcher, LiteLocalEngine) -> Unit> = mapOf(
    SpecialKey.LEFT to { _, eng -> eng.moveCandidateHighlightHorizontal(forward = false) },
    SpecialKey.RIGHT to { _, eng -> eng.moveCandidateHighlightHorizontal(forward = true) },
    SpecialKey.UP to { _, eng -> eng.moveCandidateHighlightVertical(down = false) },
    SpecialKey.DOWN to { _, eng -> eng.moveCandidateHighlightVertical(down = true) },
    SpecialKey.PAGE_UP to { _, eng -> eng.prevCandidatePage() },
    SpecialKey.PAGE_DOWN to { _, eng -> eng.nextCandidatePage() },
    SpecialKey.BACKSPACE to { _, eng -> eng.onBackspace() },
    SpecialKey.TAB to { _, eng ->
        val target = if (eng.snapshot.isExpandedWindow) {
            CANDIDATE_DEFAULT_WINDOW_ROWS
        } else {
            CANDIDATE_EXPANDED_ROWS
        }
        eng.setCandidateWindowRows(target)
    },
    SpecialKey.ESCAPE to { dispatcher, eng ->
        if (eng.snapshot.isExpandedWindow) {
            eng.setCandidateWindowRows(CANDIDATE_DEFAULT_WINDOW_ROWS)
        } else {
            dispatcher.clearPreEdit()
        }
    }
)

private val US_SHIFT_MAP: Map<Char, Char> = mapOf(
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
    ':' to ';',
    '\'' to '"',
    ',' to '<',
    '.' to '>',
    '/' to '?',
    '`' to '~'
)

private val ASCII_TOKEN_CONTINUATION_SYMBOLS: Set<Char> = setOf('/', '@', '.', '_', '-', '~', ':')

interface DeckTerminalSink {
    val emulator: TerminalEmulator
    fun sendBytes(bytes: ByteArray)
    fun sendText(text: String) {
        sendBytes(text.encodeToByteArray())
    }
    fun clearScreenAndScrollback()
}

fun shouldStartAsciiTokenBypass(
    ch: Char,
    hadPreEdit: Boolean,
    mode: LiteSchemaMode,
    atLineStart: Boolean,
    afterWhitespace: Boolean
): Boolean = when {
    hadPreEdit || mode == LiteSchemaMode.ENGLISH || mode == LiteSchemaMode.T9_PINYIN -> false
    ch == '/' -> atLineStart
    ch == '@' -> atLineStart || afterWhitespace
    else -> false
}

internal fun shiftUsKey(ch: Char): Char = when {
    ch in 'a'..'z' -> ch.uppercaseChar()
    else -> US_SHIFT_MAP[ch] ?: ch
}

internal fun isAsciiTokenContinuationChar(ch: Char): Boolean =
    ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' || ch in ASCII_TOKEN_CONTINUATION_SYMBOLS

internal fun isFunctionKey(special: SpecialKey): Boolean = when (special) {
    SpecialKey.F1, SpecialKey.F2, SpecialKey.F3, SpecialKey.F4,
    SpecialKey.F5, SpecialKey.F6, SpecialKey.F7, SpecialKey.F8,
    SpecialKey.F9, SpecialKey.F10, SpecialKey.F11, SpecialKey.F12 -> true
    else -> false
}

internal fun ByteArray.containsLineResetControlByte(): Boolean = any { b ->
    b == '\r'.code.toByte() || b == '\n'.code.toByte() || b == 0x03.toByte() || b == 0x15.toByte()
}

internal fun ByteArray.containsPasswordResetControlByte(): Boolean = any { b ->
    b == '\r'.code.toByte() || b == '\n'.code.toByte() || b == 0x03.toByte() || b == 0x04.toByte()
}

internal fun countCodePoints(text: String): Int = utf16CodePointCount(text)

internal fun dropLastCodePoints(text: String, count: Int): String {
    var idx = text.length
    var remaining = count
    while (idx > 0 && remaining > 0) {
        idx -= if (idx >= 2 && text[idx - 1].isLowSurrogate() && text[idx - 2].isHighSurrogate()) 2 else 1
        remaining--
    }
    return text.substring(0, idx)
}

internal fun buildImeChineseBadge(
    snap: LiteEngineSnapshot,
    preferredScheme: LiteSchemaMode,
    asciiBypassActive: Boolean
): String {
    val variantSuffix = if (snap.variant == ChineseVariant.TRADITIONAL) "·繁" else ""
    return when {
        snap.mode != LiteSchemaMode.ENGLISH && asciiBypassActive && !snap.hasPreEdit -> "/@"
        snap.mode == LiteSchemaMode.T9_PINYIN -> "九宫$variantSuffix"
        snap.mode == LiteSchemaMode.XIAOHE_SHUANGPIN -> "小鶴$variantSuffix"
        snap.mode == LiteSchemaMode.QUANPIN -> "全拼$variantSuffix"
        preferredScheme == LiteSchemaMode.T9_PINYIN -> "九宫$variantSuffix"
        preferredScheme == LiteSchemaMode.XIAOHE_SHUANGPIN -> "小鶴$variantSuffix"
        else -> "全拼$variantSuffix"
    }
}
