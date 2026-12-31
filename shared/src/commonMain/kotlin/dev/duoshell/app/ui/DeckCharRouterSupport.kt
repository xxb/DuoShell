/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import dev.duoime.engine.lite.LiteLocalEngine
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.ime.SinkLineTracker
import dev.duoshell.terminal.TerminalEmulator

internal data class LiteralLineContext(
    val hadPreEdit: Boolean,
    val atLineStart: Boolean,
    val afterWhitespace: Boolean
)

internal class DeckDispatcherProviders(
    val activeSink: () -> DeckTerminalSink?,
    val inputEngine: () -> LiteLocalEngine?,
    val preferredChineseScheme: () -> LiteSchemaMode,
    val oneHandedT9Eligible: () -> Boolean,
    val chineseQwertySwipeDownEnglish: () -> Boolean
)

internal class DeckDispatcherState(
    val modifiers: DeckModifierLatchController,
    val asciiBypass: AsciiBypassTracker,
    val lineTracker: SinkLineTracker,
    val undo: KeyDownUndoRecorder,
    val english: DeckEnglishShadowCoordinator
)

internal class DeckDispatcherHostCallbacks(
    val onToggleChineseScheme: () -> Unit,
    val onToggleChineseVariant: () -> Unit,
    val onPasteClipboard: () -> Unit
)

@Suppress("LongParameterList")
internal class DeckDispatcherRuntimeCallbacks(
    val publishAll: () -> Unit,
    val consumeOneShot: () -> Unit,
    val sendAndRecordText: (DeckTerminalSink, String) -> Unit,
    val switchToEnglishAndClearPreEdit: () -> Unit,
    val dispatchSpecPrimaryAction: (String) -> Unit,
    val executeActionString: (String, Boolean) -> Unit
)

internal class KeyDownUndoRecorder {
    var terminalCodePoints: Int = 0
    var wentToPreEdit: Boolean = false
    var preEditNoAppend: Boolean = false
    var flippedPageChar: Char = '\u0000'
    var prevHadPreEdit: Boolean = false
    var prevHighlightedIndex: Int = 0
    var consumedCandidatePick: Boolean = false

    fun reset() {
        terminalCodePoints = 0
        wentToPreEdit = false
        preEditNoAppend = false
        flippedPageChar = '\u0000'
        prevHadPreEdit = false
        prevHighlightedIndex = 0
        consumedCandidatePick = false
    }
}

internal class AsciiBypassTracker {
    var charCount: Int = 0
        private set
    var emulator: TerminalEmulator? = null
        private set

    fun clear() {
        charCount = 0
        emulator = null
    }

    fun restore(targetEmulator: TerminalEmulator?, count: Int) {
        if (count > 0 && targetEmulator != null) {
            charCount = count
            emulator = targetEmulator
        } else {
            clear()
        }
    }

    fun ensureMatches(sink: DeckTerminalSink?) {
        if (charCount > 0 && (sink == null || sink.emulator !== emulator)) {
            clear()
        }
    }

    fun decrementOrClear() {
        val next = (charCount - 1).coerceAtLeast(0)
        if (next == 0) clear() else charCount = next
    }

    fun updateAfterLiteral(sink: DeckTerminalSink, eng: LiteLocalEngine?, ch: Char, context: LiteralLineContext) {
        val mode = eng?.snapshot?.mode ?: LiteSchemaMode.ENGLISH
        when {
            eng == null || mode == LiteSchemaMode.ENGLISH || mode == LiteSchemaMode.T9_PINYIN -> clear()
            !context.hadPreEdit && charCount > 0 && isAsciiTokenContinuationChar(ch) -> {
                charCount++
                emulator = sink.emulator
            }
            shouldStartAsciiTokenBypass(ch, context.hadPreEdit, mode, context.atLineStart, context.afterWhitespace) -> {
                charCount = 1
                emulator = sink.emulator
            }
            else -> clear()
        }
    }
}

internal class DeckCharRouterEnv(
    val providers: DeckDispatcherProviders,
    val state: DeckDispatcherState,
    val host: DeckDispatcherHostCallbacks,
    val runtime: DeckDispatcherRuntimeCallbacks
)

internal data class CharDispatchRequest(
    val sink: DeckTerminalSink,
    val baseCh: Char,
    val mods: ActiveModifierSnapshot,
    val fromSwipeReplace: Boolean
)
