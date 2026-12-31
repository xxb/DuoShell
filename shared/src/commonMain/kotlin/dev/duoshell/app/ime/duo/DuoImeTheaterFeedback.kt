/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ime.duo

import dev.duoime.core.model.FeedbackKey
import dev.duoime.core.model.FeedbackZone
import dev.duoshell.app.deck.KeySpec

/**
 * Returns whether a DuoIME [FeedbackKey] event represents a real physical key strike for
 * `TheaterSignalBus` (excluding repeats, candidate selections, and toolbar taps).
 */
fun shouldRecordDuoImeTheaterStrike(key: FeedbackKey, isRepeat: Boolean): Boolean =
    !isRepeat && key.zone != FeedbackZone.CANDIDATE && key.zone != FeedbackZone.TOOLBAR

/**
 * Maps a DuoIME [FeedbackKey] into a synthetic DuoShell [KeySpec] so DuoShell's unified
 * `KeyFeedbackController` and `TheaterSignalBus` render matching sound, band zone, haptics,
 * and theater impulses across Android and iOS.
 */
fun feedbackKeyToDuoShellSpec(key: FeedbackKey): KeySpec = when (key.zone) {
    FeedbackZone.ENTER -> KeySpec(
        label = key.label.ifEmpty { "↵" },
        action = "SPECIAL:ENTER",
        style = "enter"
    )
    FeedbackZone.BACKSPACE -> KeySpec(
        label = key.label.ifEmpty { "⌫" },
        action = "SPECIAL:BACKSPACE",
        style = "fn"
    )
    FeedbackZone.SPACE -> KeySpec(label = " ", action = "CHAR: ", style = "alpha")
    FeedbackZone.DIGIT -> {
        val digit = key.label.ifEmpty { "0" }
        KeySpec(label = digit, action = "CHAR:$digit", style = "alpha")
    }
    FeedbackZone.SYMBOL -> {
        val symbol = key.label.ifEmpty { "." }
        KeySpec(label = symbol, action = "CHAR:$symbol", style = "symbol")
    }
    FeedbackZone.LETTER -> {
        val letter = key.label.ifEmpty { "a" }
        KeySpec(label = letter, action = "CHAR:$letter", style = "alpha")
    }
    FeedbackZone.ACTION,
    FeedbackZone.TOOLBAR,
    FeedbackZone.CANDIDATE -> KeySpec(
        label = key.label.ifEmpty { "fn" },
        action = "SPECIAL:TAB",
        style = "fn"
    )
}
