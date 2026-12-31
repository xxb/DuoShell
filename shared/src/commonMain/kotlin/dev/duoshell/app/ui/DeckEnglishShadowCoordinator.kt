/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import dev.duoime.engine.lite.AutoCorrectAction
import dev.duoime.engine.lite.AutoCorrectionRecord
import dev.duoime.engine.lite.EnglishLexicon
import dev.duoime.engine.lite.EnglishShadowTracker
import dev.duoime.engine.lite.LiteLocalEngine
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.ime.RemotePasswordPromptTracker
import dev.duoshell.app.ui.components.EnglishBubbleUiState
import dev.duoshell.terminal.SpecialKey
import dev.duoshell.terminal.TerminalEmulator

private const val ECHO_ANCHOR_TAIL_LEN = 48
private const val ECHO_VERIFY_LOOKBACK_PAD = 16
private const val MAX_PENDING_ECHO_CHARS = 64
private val ENGLISH_PUNCTUATION_DELIMITERS = setOf(',', '!', '?', ';')

internal data class SwipeRollbackOutcome(
    val remainingCodePoints: Int,
    val rolledBackStreak: Boolean
)

private data class PendingEchoEntry(
    val ch: Char,
    val typedAtMs: Long,
    var allowStreak: Boolean = true
)

/**
 * Coordinates English rapid-streak keycap bubble preview, boundary autocorrect + undo,
 * remote SSH echo reconciliation, and hidden password-prompt suppression.
 */
@Suppress("TooManyFunctions")
internal class DeckEnglishShadowCoordinator(
    private val clockMs: () -> Long,
    private val inputEngineProvider: () -> LiteLocalEngine?,
    private val sendAndRecordText: (DeckTerminalSink, String) -> Unit,
    private val recordLineTrackerBackspace: (DeckTerminalSink?) -> Unit,
    private val consumeOneShotModifiers: () -> Unit
) {
    var englishLexiconProvider: () -> EnglishLexicon? = { null }
    var englishKeyBubbleEnabledProvider: () -> Boolean = { true }
    var englishAutocorrectEnabledProvider: () -> Boolean = { false }
    var isHiddenPromptActiveProvider: () -> Boolean = { false }
    var onEnglishBubbleStateChanged: (EnglishBubbleUiState) -> Unit = {}

    private val englishTracker = EnglishShadowTracker { englishLexiconProvider() }
    private val englishStreakTracker = EnglishRapidStreakTracker()
    private val passwordPromptTracker = RemotePasswordPromptTracker()
    private var englishBubbleKeycapPreview: String = ""
    private var englishBubblePreviewSeq: Long = 0L
    private var englishSessionEmulator: TerminalEmulator? = null
    private var pendingSwipeReplaceCodePoints: Int = 0
    private var pendingSwipeReplaceBaselineTail: String? = null
    private var pendingSwipeReplaceBaselineEmulator: TerminalEmulator? = null
    private var lastKeyDownAutoCorrection: AutoCorrectionRecord? = null
    private var lastKeyDownAppendedStreakLetter: Boolean = false
    private var pendingEchoEmulator: TerminalEmulator? = null
    private var pendingEchoBaselineRenderVersion: Long = 0L
    private var pendingEchoBaselineTail: String = ""
    private val pendingEchoEntries = ArrayDeque<PendingEchoEntry>()
    private var lastPublishedEnglishBubbleState = EnglishBubbleUiState()

    fun resetKeyDownTracking() {
        lastKeyDownAppendedStreakLetter = false
        lastKeyDownAutoCorrection = null
    }

    fun clearPendingSwipeReplace() {
        pendingSwipeReplaceCodePoints = 0
        pendingSwipeReplaceBaselineTail = null
        pendingSwipeReplaceBaselineEmulator = null
    }

    fun setPendingSwipeReplaceCodePoints(count: Int) {
        pendingSwipeReplaceCodePoints = count
    }

    fun clearPasswordPromptTaint() {
        passwordPromptTracker.clear()
    }

    fun clearStreakPreview() {
        englishStreakTracker.clear()
        englishBubbleKeycapPreview = ""
    }

    fun ensureSessionMatchesSink(sink: DeckTerminalSink?) {
        val emu = sink?.emulator
        if (emu == null) {
            clearPasswordPromptTaint()
            resetAssistState()
        } else if (englishSessionEmulator !== emu) {
            englishSessionEmulator = emu
            clearPasswordPromptTaint()
            resetAssistState()
        }
    }

    fun resetAssistState() {
        clearPendingRemoteEcho()
        englishTracker.reset()
        clearStreakPreview()
        emitBubbleState(EnglishBubbleUiState())
    }

    fun handleSingleChar(
        sink: DeckTerminalSink,
        effectiveChar: Char,
        fromSwipeReplace: Boolean,
        onRecordCodePoints: (Int) -> Unit
    ) {
        val outText = effectiveChar.toString()
        if (isHiddenPromptActive(sink)) {
            resetAssistState()
            sendAndRecordText(sink, outText)
            if (!fromSwipeReplace) onRecordCodePoints(countCodePoints(outText))
            return
        }
        reconcilePendingRemoteEcho(sink)
        updateStreakForIncomingChar(effectiveChar, fromSwipeReplace)
        val isTui = sink.emulator.isTuiModeActive
        when {
            fromSwipeReplace -> {
                val swipeReplaceCp = pendingSwipeReplaceCodePoints
                pendingSwipeReplaceCodePoints = 0
                dispatchCharWithEchoCheck(sink, effectiveChar, isTui, swipeReplaceCp)
            }
            effectiveChar in ENGLISH_PUNCTUATION_DELIMITERS -> {
                handleBoundaryChar(sink, effectiveChar, recordKeyDownUndo = true)
                onRecordCodePoints(countCodePoints(outText))
            }
            else -> {
                dispatchCharWithEchoCheck(sink, effectiveChar, isTui, swipeReplaceCp = 0)
                onRecordCodePoints(countCodePoints(outText))
            }
        }
    }

    private fun updateStreakForIncomingChar(ch: Char, fromSwipeReplace: Boolean) {
        if (!englishStreakTracker.isAsciiLetter(ch)) {
            for (entry in pendingEchoEntries) entry.allowStreak = false
            clearStreakPreview()
        } else if (!fromSwipeReplace && englishKeyBubbleEnabledProvider()) {
            lastKeyDownAppendedStreakLetter = true
        }
    }

    fun handleBoundaryChar(sink: DeckTerminalSink, delimiter: Char, recordKeyDownUndo: Boolean = false) {
        val isHidden = isHiddenPromptActive(sink)
        reconcilePendingRemoteEcho(sink)
        val hadPendingUnconfirmed = pendingEchoEntries.isNotEmpty()
        clearPendingRemoteEcho()
        clearStreakPreview()

        val isTui = sink.emulator.isTuiModeActive
        val autocorrectEnabled = englishAutocorrectEnabledProvider()
        val currentShadow = englishTracker.shadowWord
        val unverifiedShadow = autocorrectEnabled && !isHidden && !isTui &&
            currentShadow.isNotEmpty() && !englishTracker.isTokenExempt &&
            !isTerminalBufferVerifiedForShadow(sink, currentShadow)
        if (hadPendingUnconfirmed || unverifiedShadow) {
            englishTracker.reset()
        }
        val action = englishTracker.onCommitBoundary(
            delimiter = delimiter,
            autocorrectEnabled = autocorrectEnabled && !hadPendingUnconfirmed,
            isTuiActive = isTui,
            isHiddenPrompt = isHidden
        )
        dispatchBoundaryWrite(sink, action, delimiter, recordKeyDownUndo)
        publishBubbleState(sink)
    }

    private fun dispatchBoundaryWrite(
        sink: DeckTerminalSink,
        action: AutoCorrectAction?,
        delimiter: Char,
        recordKeyDownUndo: Boolean
    ) {
        if (action == null) {
            sendAndRecordText(sink, delimiter.toString())
            return
        }
        if (recordKeyDownUndo) {
            lastKeyDownAutoCorrection = AutoCorrectionRecord(
                originalWord = action.originalWord,
                correctedWord = action.correctedWord,
                trailingChar = action.delimiter
            )
        }
        val bksp = sink.emulator.encodeSpecialKey(SpecialKey.BACKSPACE)
        repeat(action.deleteCodePoints) {
            sink.sendBytes(bksp)
            recordLineTrackerBackspace(sink)
        }
        sendAndRecordText(sink, action.correctedWord + action.delimiter)
    }

    fun handleBackspaceAction(sink: DeckTerminalSink, isShift: Boolean) {
        val isHidden = isHiddenPromptActive(sink)
        if (isHidden || !englishKeyBubbleEnabledProvider()) clearStreakPreview()
        reconcilePendingRemoteEcho(sink)
        if (!isHidden && pendingEchoEntries.isNotEmpty() && pendingEchoEmulator === sink.emulator) {
            pendingEchoEntries.removeLast()
            if (pendingEchoEntries.isEmpty()) clearPendingRemoteEcho()
            sendPlainBackspace(sink, isShift)
            consumeOneShotModifiers()
            publishBubbleState(sink)
            return
        }
        if (!isHidden && englishKeyBubbleEnabledProvider()) {
            val nextStreak = englishStreakTracker.onBackspace(clockMs())
            if (nextStreak != englishBubbleKeycapPreview) {
                englishBubbleKeycapPreview = nextStreak
                if (nextStreak.isNotEmpty()) englishBubblePreviewSeq++
            }
        }
        val handledUndo = tryUndoBoundaryAutoCorrectOnBackspace(sink, isHidden)
        if (!handledUndo) sendPlainBackspace(sink, isShift)
        consumeOneShotModifiers()
        publishBubbleState(sink)
    }

    private fun tryUndoBoundaryAutoCorrectOnBackspace(sink: DeckTerminalSink, isHidden: Boolean): Boolean {
        val undo = englishTracker.onBackspace(isHiddenPrompt = isHidden, isTuiActive = sink.emulator.isTuiModeActive)
            ?: return false
        val suffix = if (undo.trailingChar == '\u0000') "" else undo.trailingChar.toString()
        val verified = isTerminalBufferVerifiedForShadow(sink, undo.correctedWord + suffix)
        if (!verified) {
            englishTracker.reset()
        } else {
            val bksp = sink.emulator.encodeSpecialKey(SpecialKey.BACKSPACE)
            repeat(undo.deleteCodePoints) {
                sink.sendBytes(bksp)
                recordLineTrackerBackspace(sink)
            }
            sendAndRecordText(sink, undo.restoredWord)
        }
        return verified
    }

    private fun sendPlainBackspace(sink: DeckTerminalSink, isShift: Boolean) {
        sink.sendBytes(
            sink.emulator.encodeSpecialKey(
                key = SpecialKey.BACKSPACE,
                shift = isShift,
                alt = false,
                ctrl = false,
                superMod = false
            )
        )
        recordLineTrackerBackspace(sink)
    }

    fun rollbackTerminalKeyDownForSwipeUp(curSink: DeckTerminalSink, replacedCodePoints: Int): SwipeRollbackOutcome {
        reconcilePendingRemoteEcho(curSink)
        val boundaryUndo = lastKeyDownAutoCorrection
        if (boundaryUndo != null) {
            return SwipeRollbackOutcome(rollbackBoundaryAutoCorrect(curSink, boundaryUndo), rolledBackStreak = false)
        }
        val emu = curSink.emulator
        val verBefore = emu.renderVersion.value
        val tailBefore = emu.textBeforeCursorOnCurrentLine(ECHO_ANCHOR_TAIL_LEN + 16, includeWrappedLines = true)
        val bksp = emu.encodeSpecialKey(SpecialKey.BACKSPACE)
        repeat(replacedCodePoints) { curSink.sendBytes(bksp) }
        val poppedPending = popTrailingPendingRemoteEcho(emu, replacedCodePoints)
        val remaining = (replacedCodePoints - poppedPending).coerceAtLeast(0)
        val rolledBackStreak = if (remaining > 0 && lastKeyDownAppendedStreakLetter) {
            englishStreakTracker.rollbackLastAppendedLetter()
            englishBubbleKeycapPreview = englishStreakTracker.currentStreak
            true
        } else {
            false
        }
        if (remaining > 0 && emu.renderVersion.value == verBefore) {
            pendingSwipeReplaceBaselineTail = dropLastCodePoints(tailBefore, remaining).takeLast(ECHO_ANCHOR_TAIL_LEN)
            pendingSwipeReplaceBaselineEmulator = emu
        }
        return SwipeRollbackOutcome(remaining, rolledBackStreak)
    }

    private fun rollbackBoundaryAutoCorrect(curSink: DeckTerminalSink, boundaryUndo: AutoCorrectionRecord): Int {
        val emu = curSink.emulator
        val verBefore = emu.renderVersion.value
        val tailBefore = emu.textBeforeCursorOnCurrentLine(ECHO_ANCHOR_TAIL_LEN + 32, includeWrappedLines = true)
        val trailing = if (boundaryUndo.trailingChar == '\u0000') "" else boundaryUndo.trailingChar.toString()
        val correctedWithTrailing = boundaryUndo.correctedWord + trailing
        val bksp = emu.encodeSpecialKey(SpecialKey.BACKSPACE)
        repeat(countCodePoints(correctedWithTrailing)) { curSink.sendBytes(bksp) }
        clearPendingRemoteEcho()
        curSink.sendText(boundaryUndo.originalWord)
        englishTracker.restoreBeforeBoundaryAutoCorrect(boundaryUndo)
        val prefix = if (tailBefore.endsWith(correctedWithTrailing)) {
            tailBefore.removeSuffix(correctedWithTrailing)
        } else {
            tailBefore
        }
        val expectedRestoredTail = (prefix + boundaryUndo.originalWord).takeLast(ECHO_ANCHOR_TAIL_LEN)
        if (!didEchoTextSync(emu, verBefore, expectedRestoredTail)) {
            pendingSwipeReplaceBaselineTail = expectedRestoredTail
            pendingSwipeReplaceBaselineEmulator = emu
        }
        return 0
    }

    private fun dispatchCharWithEchoCheck(sink: DeckTerminalSink, ch: Char, isTui: Boolean, swipeReplaceCp: Int) {
        val typedAtMs = clockMs()
        val allowStreak = englishKeyBubbleEnabledProvider() && englishStreakTracker.isAsciiLetter(ch)
        val emu = sink.emulator
        val verBefore = emu.renderVersion.value
        val overrideBaseline = if (pendingSwipeReplaceBaselineEmulator === emu) {
            pendingSwipeReplaceBaselineTail
        } else {
            null
        }
        pendingSwipeReplaceBaselineTail = null
        pendingSwipeReplaceBaselineEmulator = null

        val hasActivePending = pendingEchoEntries.isNotEmpty() && pendingEchoEmulator === emu
        val baselineTail = when {
            hasActivePending -> pendingEchoBaselineTail
            overrideBaseline != null -> overrideBaseline
            else -> emu.textBeforeCursorOnCurrentLine(ECHO_ANCHOR_TAIL_LEN, includeWrappedLines = true)
        }
        val outText = ch.toString()
        sendAndRecordText(sink, outText)
        val echoedSync = !hasActivePending && didEchoTextSync(emu, verBefore, baselineTail + outText)
        if (echoedSync) {
            applyConfirmedChar(ch, typedAtMs, allowStreak, isTui, swipeReplaceCp)
        } else {
            if (swipeReplaceCp > 0) {
                englishTracker.onSwipeUpAdjusted(swipeReplaceCp, "", isHiddenPrompt = false, isTuiActive = isTui)
            }
            enqueuePendingRemoteEcho(emu, verBefore, baselineTail, PendingEchoEntry(ch, typedAtMs, allowStreak))
        }
        publishBubbleState(sink)
    }

    private fun applyConfirmedChar(
        ch: Char,
        typedAtMs: Long,
        allowStreak: Boolean,
        isTui: Boolean,
        swipeReplaceCp: Int
    ) {
        if (swipeReplaceCp > 0) {
            englishTracker.onSwipeUpAdjusted(swipeReplaceCp, ch.toString(), isHiddenPrompt = false, isTuiActive = isTui)
        } else {
            englishTracker.onChar(ch, isHiddenPrompt = false, hasModifier = false, isTuiActive = isTui)
        }
        if (allowStreak && englishKeyBubbleEnabledProvider() && englishStreakTracker.isAsciiLetter(ch)) {
            englishBubbleKeycapPreview = englishStreakTracker.onLetter(ch, typedAtMs)
            englishBubblePreviewSeq++
        } else {
            clearStreakPreview()
        }
    }

    private fun didEchoTextSync(emu: TerminalEmulator, verBefore: Long, expectedTail: String): Boolean =
        emu.renderVersion.value > verBefore &&
            expectedTail.isNotEmpty() &&
            emu.textBeforeCursorOnCurrentLine(
                expectedTail.length + ECHO_VERIFY_LOOKBACK_PAD,
                includeWrappedLines = true
            ).endsWith(expectedTail)

    private fun enqueuePendingRemoteEcho(
        emu: TerminalEmulator,
        verBefore: Long,
        baselineTail: String,
        entry: PendingEchoEntry
    ) {
        if (!entry.allowStreak) {
            for (existing in pendingEchoEntries) existing.allowStreak = false
        }
        if (pendingEchoEmulator !== emu || pendingEchoEntries.isEmpty()) {
            pendingEchoEmulator = emu
            pendingEchoBaselineRenderVersion = verBefore
            pendingEchoBaselineTail = baselineTail.takeLast(ECHO_ANCHOR_TAIL_LEN)
            pendingEchoEntries.clear()
        }
        if (pendingEchoEntries.size >= MAX_PENDING_ECHO_CHARS) pendingEchoEntries.removeFirst()
        pendingEchoEntries.addLast(entry)
    }

    private fun popTrailingPendingRemoteEcho(emu: TerminalEmulator, maxCount: Int): Int {
        var popped = 0
        if (pendingEchoEmulator === emu && maxCount > 0) {
            while (popped < maxCount && pendingEchoEntries.isNotEmpty()) {
                pendingEchoEntries.removeLast()
                popped++
            }
            if (pendingEchoEntries.isEmpty()) clearPendingRemoteEcho()
        }
        return popped
    }

    fun reconcilePendingRemoteEcho(sink: DeckTerminalSink?) {
        val emu = sink?.emulator
        if (emu == null || emu !== pendingEchoEmulator) {
            clearPendingRemoteEcho()
            return
        }
        val currentVer = emu.renderVersion.value
        if (pendingEchoEntries.isEmpty() || currentVer <= pendingEchoBaselineRenderVersion) return
        val pendingStr = buildString(pendingEchoEntries.size) {
            for (entry in pendingEchoEntries) append(entry.ch)
        }
        val leftText = emu.textBeforeCursorOnCurrentLine(
            pendingEchoBaselineTail.length + pendingStr.length + ECHO_VERIFY_LOOKBACK_PAD,
            includeWrappedLines = true
        )
        val matchedCount = (pendingStr.length downTo 1).firstOrNull { k ->
            leftText.endsWith(pendingEchoBaselineTail + pendingStr.substring(0, k))
        } ?: 0
        if (matchedCount <= 0) {
            if (leftText.endsWith(pendingEchoBaselineTail)) {
                pendingEchoBaselineRenderVersion = currentVer
            } else {
                clearPendingRemoteEcho()
            }
        } else {
            val isTui = emu.isTuiModeActive
            val isHidden = isHiddenPromptActive(sink)
            repeat(matchedCount) {
                val entry = pendingEchoEntries.removeFirst()
                pendingEchoBaselineTail = (pendingEchoBaselineTail + entry.ch).takeLast(ECHO_ANCHOR_TAIL_LEN)
                if (!isHidden) applyConfirmedChar(entry.ch, entry.typedAtMs, entry.allowStreak, isTui, 0)
            }
            pendingEchoBaselineRenderVersion = currentVer
            if (pendingEchoEntries.isEmpty()) clearPendingRemoteEcho()
        }
    }

    private fun clearPendingRemoteEcho() {
        pendingEchoEmulator = null
        pendingEchoBaselineRenderVersion = 0L
        pendingEchoBaselineTail = ""
        pendingEchoEntries.clear()
    }

    private fun isHiddenPromptActive(sink: DeckTerminalSink?): Boolean = passwordPromptTracker.evaluate(
        emulator = sink?.emulator,
        forceHiddenPrompt = isHiddenPromptActiveProvider()
    )

    private fun isTerminalBufferVerifiedForShadow(sink: DeckTerminalSink, expectedSuffix: String): Boolean {
        val emu = sink.emulator
        val hasValidInput = expectedSuffix.isNotEmpty() && emu.renderVersion.value != 0L
        if (!hasValidInput) return false
        val leftText = emu.textBeforeCursorOnCurrentLine(
            expectedSuffix.length + ECHO_VERIFY_LOOKBACK_PAD,
            includeWrappedLines = true
        )
        val boundaryOk = when {
            !leftText.endsWith(expectedSuffix) -> false
            leftText.length == expectedSuffix.length -> true
            else -> !isTerminalWordJoinChar(leftText[leftText.length - expectedSuffix.length - 1])
        }
        return boundaryOk
    }

    private fun isTerminalWordJoinChar(ch: Char): Boolean = ch in 'a'..'z' ||
        ch in 'A'..'Z' || ch in '0'..'9' || ch == '_' || ch == '-' || ch == '/' || ch == '.'

    fun publishBubbleState(sink: DeckTerminalSink?) {
        val eng = inputEngineProvider()
        val inEnglishMode = eng == null || eng.snapshot.mode == LiteSchemaMode.ENGLISH
        if (!inEnglishMode || !englishKeyBubbleEnabledProvider() || isHiddenPromptActive(sink)) {
            clearStreakPreview()
            emitBubbleState(EnglishBubbleUiState())
            return
        }
        reconcilePendingRemoteEcho(sink)
        val shadow = if (sink?.emulator?.isTuiModeActive == true) "" else englishTracker.shadowWord
        emitBubbleState(EnglishBubbleUiState(englishBubbleKeycapPreview, shadow, englishBubblePreviewSeq))
    }

    private fun emitBubbleState(nextState: EnglishBubbleUiState) {
        if (nextState != lastPublishedEnglishBubbleState) {
            lastPublishedEnglishBubbleState = nextState
            onEnglishBubbleStateChanged(nextState)
        }
    }
}
