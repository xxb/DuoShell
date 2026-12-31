/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import dev.duoime.engine.lite.LiteKeyResult
import dev.duoime.engine.lite.LiteLocalEngine
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.ime.LineTrackerSnapshot
import dev.duoshell.app.ui.components.FlickDirection
import dev.duoshell.app.ui.components.flickAction
import dev.duoshell.app.ui.components.isLowercaseLetterCharAction
import dev.duoshell.terminal.TerminalEmulator

internal val DIRECT_FLICK_CONTROL_ACTIONS = setOf(
    "TOGGLE_LANG",
    "CYCLE_CN_SCHEME",
    "TOGGLE_CN_VARIANT",
    "CLEAR_PREEDIT",
    "OPEN_T9_SYMBOL_PANEL",
    "OPEN_T9_NUMBER_PANEL",
    "CLOSE_T9_SUBPANEL"
)

internal val DEFERRED_CONTROL_FLICK_ACTIONS = DIRECT_FLICK_CONTROL_ACTIONS + setOf(
    "TOGGLE_FN",
    "TOGGLE_L1",
    "LAYER_L1"
)

internal class PendingDeferredTap(
    val spec: KeySpec,
    val pressToken: Any?,
    var lockedFlick: FlickDirection? = null
)

internal class BackspaceHoldState(
    val spec: KeySpec,
    val pressToken: Any?,
    val startedInPreEdit: Boolean,
    var braked: Boolean = false
)

internal class DeckDeferredGestureEnv(
    val providers: DeckDispatcherProviders,
    val state: DeckDispatcherState,
    val runtime: DeckDispatcherRuntimeCallbacks
)

/**
 * Tracks deferred tap releases, backspace auto-repeat holds, and flick undo/replace transitions
 * for [DeckKeyActionDispatcher] while keeping the dispatcher class concise and modular.
 */
@Suppress("TooManyFunctions")
internal class DeckDeferredGestureController(private val env: DeckDeferredGestureEnv) {
    private val pendingDeferredSpecs = ArrayDeque<PendingDeferredTap>()
    private val cancelledTokenlessDeferredSpecs = ArrayDeque<KeySpec>()
    private val activeBackspaceHolds = ArrayDeque<BackspaceHoldState>()

    private var lastKeyDownSpec: KeySpec? = null
    private var lastKeyDownPressToken: Any? = null
    private var lastKeyDownLockedFlick: FlickDirection? = null
    private var lastKeyDownPriorAsciiBypassCount: Int = 0
    private var lastKeyDownPriorLineSnapshot: LineTrackerSnapshot = LineTrackerSnapshot(0, true)
    private var lastKeyDownSinkEmulator: TerminalEmulator? = null

    fun clearOnSessionChange() {
        pendingDeferredSpecs.clear()
        cancelledTokenlessDeferredSpecs.clear()
        resetUndoState()
    }

    fun resetUndoState() {
        lastKeyDownSpec = null
        lastKeyDownPressToken = null
        lastKeyDownLockedFlick = null
        lastKeyDownPriorAsciiBypassCount = 0
        lastKeyDownPriorLineSnapshot = LineTrackerSnapshot(0, true)
        lastKeyDownSinkEmulator = null
        env.state.undo.reset()
        env.state.english.resetKeyDownTracking()
    }

    fun clearCancelledTokenless(spec: KeySpec) {
        val idx = cancelledTokenlessDeferredSpecs.indexOfFirst { it === spec }
        if (idx >= 0) cancelledTokenlessDeferredSpecs.removeAt(idx)
    }

    fun recordBackspaceHold(spec: KeySpec, pressToken: Any?, startedInPreEdit: Boolean) {
        if (activeBackspaceHolds.size >= MAX_TRACKED_KEYS) activeBackspaceHolds.removeFirst()
        activeBackspaceHolds.addLast(BackspaceHoldState(spec, pressToken, startedInPreEdit))
    }

    fun removeBackspaceHold(spec: KeySpec, pressToken: Any?) {
        val matchIdx = findBackspaceHoldIndex(spec, pressToken)
        if (matchIdx >= 0) activeBackspaceHolds.removeAt(matchIdx)
    }

    fun shouldBrakeBackspaceRepeat(spec: KeySpec, pressToken: Any?): Boolean {
        val holdIdx = findBackspaceHoldIndex(spec, pressToken)
        val hold = if (holdIdx >= 0) activeBackspaceHolds[holdIdx] else null
        val shouldBrake = hold != null && hold.startedInPreEdit &&
            (hold.braked || env.providers.inputEngine()?.snapshot?.hasPreEdit != true)
        if (shouldBrake) {
            hold?.braked = true
        }
        return shouldBrake
    }

    fun enqueuePendingDeferred(spec: KeySpec, pressToken: Any?) {
        pendingDeferredSpecs.addLast(PendingDeferredTap(spec, pressToken))
    }

    fun recordNonDeferredKeyDown(spec: KeySpec, pressToken: Any?, emulator: TerminalEmulator?) {
        lastKeyDownSpec = spec
        lastKeyDownPressToken = pressToken
        lastKeyDownPriorAsciiBypassCount = env.state.asciiBypass.charCount
        lastKeyDownPriorLineSnapshot = env.state.lineTracker.snapshot()
        lastKeyDownSinkEmulator = emulator
    }

    fun flushPendingDeferredTaps() {
        val lockedNonDeferred = lastKeyDownLockedFlick
        val nonDeferredSpec = lastKeyDownSpec
        val nonDeferredToken = lastKeyDownPressToken
        if (lockedNonDeferred != null && nonDeferredSpec != null) {
            lastKeyDownLockedFlick = null
            handleFlick(nonDeferredSpec, lockedNonDeferred, nonDeferredToken)
        }
        while (pendingDeferredSpecs.isNotEmpty()) {
            val pending = pendingDeferredSpecs.removeFirst()
            resetUndoState()
            val locked = pending.lockedFlick
            if (locked != null) {
                executeDeferredFlickAction(pending.spec.flickAction(locked))
            } else {
                env.runtime.dispatchSpecPrimaryAction(pending.spec.action)
            }
        }
    }

    fun cancelPendingDeferredKey(spec: KeySpec, pressToken: Any?): Boolean {
        val removed = removePendingDeferredTap(spec, pressToken) ?: return false
        if (pressToken == null) {
            recordCancelledTokenlessDeferredSpec(spec)
            if (removed.spec !== spec) recordCancelledTokenlessDeferredSpec(removed.spec)
        }
        env.state.english.clearStreakPreview()
        env.state.english.publishBubbleState(env.providers.activeSink())
        return true
    }

    fun handleKeyUp(spec: KeySpec, cancelled: Boolean, pressToken: Any?) {
        if (pressToken == null && cancelled && consumeCancelledTokenlessDeferredSpec(spec)) return
        val removedPending = removePendingDeferredTap(spec, pressToken)
        if (removedPending != null) {
            if (!cancelled) {
                resetUndoState()
                val locked = removedPending.lockedFlick
                if (locked != null) {
                    executeDeferredFlickAction(removedPending.spec.flickAction(locked))
                } else {
                    env.runtime.dispatchSpecPrimaryAction(spec.action)
                }
            }
            return
        }
        val lockedNonDeferred = lastKeyDownLockedFlick
        if (lockedNonDeferred != null && matchesLastKeyDown(spec, pressToken)) {
            lastKeyDownLockedFlick = null
            if (!cancelled) handleFlick(spec, lockedNonDeferred, pressToken)
        }
    }

    fun onFlickPreviewChanged(spec: KeySpec, direction: FlickDirection?, pressToken: Any?) {
        val pending = findPendingDeferredTap(spec, pressToken)
        if (pending != null) {
            pending.lockedFlick = direction
        } else if (matchesLastKeyDown(spec, pressToken)) {
            lastKeyDownLockedFlick = direction
        }
    }

    fun handleFlick(spec: KeySpec, direction: FlickDirection, pressToken: Any?) {
        val flickAct = resolveEffectiveFlickAction(spec, direction)
        when {
            flickAct.isEmpty() -> Unit
            removePendingDeferredTap(spec, pressToken) != null -> {
                resetUndoState()
                executeDeferredFlickAction(flickAct)
            }
            else -> handleLateNonDeferredFlick(spec, flickAct, pressToken)
        }
    }

    private fun handleLateNonDeferredFlick(spec: KeySpec, flickAct: String, pressToken: Any?) {
        val ignoreLateFlick = !matchesLastKeyDown(spec, pressToken) ||
            handleDirectFlickControlAction(flickAct) ||
            env.state.undo.consumedCandidatePick
        if (ignoreLateFlick) return
        val curSink = env.providers.activeSink()
        val sameSession = curSink != null && curSink.emulator === lastKeyDownSinkEmulator
        if (!tryReplacePreEditCharacterOnFlick(flickAct, curSink, sameSession)) {
            undoNonDeferredFrame0Emission(curSink, sameSession, flickAct)
        }
    }

    private fun resolveEffectiveFlickAction(spec: KeySpec, direction: FlickDirection): String {
        val explicit = spec.flickAction(direction)
        val mode = env.providers.inputEngine()?.snapshot?.mode
        val swipeDownAscii = direction == FlickDirection.DOWN && env.providers.chineseQwertySwipeDownEnglish() &&
            spec.action.isLowercaseLetterCharAction() &&
            (mode == LiteSchemaMode.QUANPIN || mode == LiteSchemaMode.XIAOHE_SHUANGPIN)
        return when {
            explicit.isNotEmpty() -> explicit
            swipeDownAscii -> "ASCII_LITERAL:${spec.action[5]}"
            else -> ""
        }
    }

    private fun executeDeferredFlickAction(flickAct: String) {
        if (flickAct in DEFERRED_CONTROL_FLICK_ACTIONS) {
            env.runtime.dispatchSpecPrimaryAction(flickAct)
        } else {
            env.runtime.executeActionString(flickAct, true)
        }
    }

    private fun handleDirectFlickControlAction(flickAct: String): Boolean {
        if (flickAct !in DIRECT_FLICK_CONTROL_ACTIONS) return false
        resetUndoState()
        env.runtime.dispatchSpecPrimaryAction(flickAct)
        return true
    }

    private fun restoreAsciiBypassAfterUndo(curSink: DeckTerminalSink?, sameSession: Boolean) {
        if (sameSession) {
            env.state.asciiBypass.restore(curSink?.emulator, lastKeyDownPriorAsciiBypassCount)
            env.state.lineTracker.restore(curSink?.emulator, lastKeyDownPriorLineSnapshot)
        } else {
            env.state.asciiBypass.clear()
            env.state.lineTracker.resetToStart(curSink?.emulator)
        }
    }

    private fun tryReplacePreEditCharacterOnFlick(
        flickAct: String,
        curSink: DeckTerminalSink?,
        sameSession: Boolean
    ): Boolean {
        if (!env.state.undo.wentToPreEdit || !flickAct.startsWith("CHAR:") || flickAct.length != 6) return false
        val res = env.providers.inputEngine()?.onReplaceLastCharacter(flickAct[5])
        restoreAsciiBypassAfterUndo(curSink, sameSession)
        resetUndoState()
        env.runtime.publishAll()
        if (res is LiteKeyResult.CommitText) curSink?.let { env.runtime.sendAndRecordText(it, res.text) }
        return true
    }

    private fun undoNonDeferredFrame0Emission(curSink: DeckTerminalSink?, sameSession: Boolean, flickAct: String) {
        when {
            env.state.undo.wentToPreEdit -> {
                val eng = env.providers.inputEngine()
                eng?.onBackspace()
                if (eng != null) restorePreKeyDownHighlight(eng)
                restoreAsciiBypassAfterUndo(curSink, sameSession)
                env.runtime.publishAll()
            }
            env.state.undo.preEditNoAppend -> {
                val eng = env.providers.inputEngine()
                if (eng != null && eng.snapshot.hasPreEdit) restorePreKeyDownHighlight(eng)
                restoreAsciiBypassAfterUndo(curSink, sameSession)
                env.runtime.publishAll()
            }
            env.state.undo.terminalCodePoints > 0 && sameSession && curSink != null -> {
                val outcome = env.state.english.rollbackTerminalKeyDownForSwipeUp(
                    curSink,
                    env.state.undo.terminalCodePoints
                )
                restoreAsciiBypassAfterUndo(curSink, sameSession = true)
                env.runtime.publishAll()
                resetUndoState()
                env.state.english.setPendingSwipeReplaceCodePoints(outcome.remainingCodePoints)
                try {
                    env.runtime.executeActionString(flickAct, true)
                } finally {
                    env.state.english.clearPendingSwipeReplace()
                    if (outcome.rolledBackStreak) env.state.english.publishBubbleState(curSink)
                }
                return
            }
            else -> restoreAsciiBypassAfterUndo(curSink, sameSession)
        }
        resetUndoState()
        env.runtime.executeActionString(flickAct, true)
    }

    private fun restorePreKeyDownHighlight(eng: LiteLocalEngine) {
        if (!env.state.undo.prevHadPreEdit || !eng.snapshot.hasPreEdit) return
        when (env.state.undo.flippedPageChar) {
            '=' -> eng.prevCandidatePage()
            '-' -> eng.nextCandidatePage()
        }
        val targetIdx = env.state.undo.prevHighlightedIndex
        if (targetIdx in eng.snapshot.candidates.indices && eng.snapshot.highlightedIndex != targetIdx) {
            val maxSteps = eng.snapshot.candidates.size
            var guard = 0
            while (eng.snapshot.highlightedIndex != targetIdx && guard++ < maxSteps) {
                if (!eng.moveCandidateHighlightHorizontal(eng.snapshot.highlightedIndex < targetIdx)) break
            }
        }
    }

    private fun findPendingDeferredTap(spec: KeySpec, pressToken: Any?): PendingDeferredTap? = if (pressToken != null) {
        pendingDeferredSpecs.firstOrNull { it.pressToken === pressToken }
    } else {
        pendingDeferredSpecs.firstOrNull { it.pressToken == null && it.spec === spec }
            ?: pendingDeferredSpecs.firstOrNull { it.pressToken == null && it.spec == spec }
    }

    private fun removePendingDeferredTap(spec: KeySpec, pressToken: Any?): PendingDeferredTap? {
        val matchIdx = if (pressToken != null) {
            pendingDeferredSpecs.indexOfFirst { it.pressToken === pressToken }
        } else {
            val exactIdx = pendingDeferredSpecs.indexOfFirst { it.pressToken == null && it.spec === spec }
            if (exactIdx >= 0) exactIdx else pendingDeferredSpecs.indexOfFirst { it.pressToken == null && it.spec == spec }
        }
        return if (matchIdx < 0) null else pendingDeferredSpecs.removeAt(matchIdx)
    }

    private fun recordCancelledTokenlessDeferredSpec(spec: KeySpec) {
        if (cancelledTokenlessDeferredSpecs.size >= MAX_TRACKED_KEYS) cancelledTokenlessDeferredSpecs.removeFirst()
        cancelledTokenlessDeferredSpecs.addLast(spec)
    }

    private fun consumeCancelledTokenlessDeferredSpec(spec: KeySpec): Boolean {
        val idx = cancelledTokenlessDeferredSpecs.indexOfFirst { it === spec }
        if (idx >= 0) cancelledTokenlessDeferredSpecs.removeAt(idx)
        return idx >= 0
    }

    private fun findBackspaceHoldIndex(spec: KeySpec, pressToken: Any?): Int = if (pressToken != null) {
        activeBackspaceHolds.indexOfLast { it.pressToken === pressToken }
    } else {
        val exactIdx = activeBackspaceHolds.indexOfLast { it.pressToken == null && it.spec === spec }
        if (exactIdx >= 0) exactIdx else activeBackspaceHolds.indexOfLast { it.pressToken == null && it.spec == spec }
    }

    private fun matchesLastKeyDown(spec: KeySpec, pressToken: Any?): Boolean = if (pressToken != null) {
        lastKeyDownPressToken === pressToken
    } else {
        lastKeyDownPressToken == null && lastKeyDownSpec == spec
    }

    private companion object {
        const val MAX_TRACKED_KEYS = 16
    }
}
