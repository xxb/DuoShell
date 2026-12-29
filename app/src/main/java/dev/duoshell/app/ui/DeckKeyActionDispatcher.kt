/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import dev.duoime.core.model.ChineseVariant
import dev.duoime.engine.lite.AutoCorrectionRecord
import dev.duoime.engine.lite.CANDIDATE_DEFAULT_WINDOW_ROWS
import dev.duoime.engine.lite.CANDIDATE_EXPANDED_ROWS
import dev.duoime.engine.lite.EnglishLexicon
import dev.duoime.engine.lite.EnglishShadowTracker
import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoime.engine.lite.LiteKeyResult
import dev.duoime.engine.lite.LiteLocalEngine
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.deck.MacroSpec
import dev.duoshell.app.deck.T9SubPanel
import dev.duoshell.app.deck.T9SymbolCategory
import dev.duoshell.app.ime.LineTrackerSnapshot
import dev.duoshell.app.ime.RemotePasswordPromptTracker
import dev.duoshell.app.ime.SinkLineTracker
import dev.duoshell.app.ime.duo.TerminalSinkKeyEncoder
import dev.duoshell.app.input.GamepadTerminalAction
import dev.duoshell.app.ui.components.EnglishBubbleUiState
import dev.duoshell.app.ui.components.FlickDirection
import dev.duoshell.app.ui.components.ModifierIndicatorState
import dev.duoshell.app.ui.components.defersPrimaryToTapRelease
import dev.duoshell.app.ui.components.flickAction
import dev.duoshell.app.ui.components.isLowercaseLetterCharAction
import dev.duoshell.app.ui.components.isT9DigitAction
import dev.duoshell.terminal.SpecialKey
import dev.duoshell.terminal.TerminalEmulator
import dev.duoshell.terminal.TerminalKeyModifiers

private val CTRL_LINE_RESET_CHARS: Set<Char> = setOf('c', 'u', 'j', 'm')

private val GAMEPAD_IME_SPECIAL_HANDLERS: Map<SpecialKey, (DeckKeyActionDispatcher, LiteLocalEngine) -> Unit> = mapOf(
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

internal fun shouldStartAsciiTokenBypass(
    ch: Char,
    hadPreEdit: Boolean,
    mode: LiteSchemaMode,
    atLineStart: Boolean,
    afterWhitespace: Boolean
): Boolean {
    if (hadPreEdit || mode == LiteSchemaMode.ENGLISH || mode == LiteSchemaMode.T9_PINYIN) return false
    return when (ch) {
        '/' -> atLineStart
        '@' -> atLineStart || afterWhitespace
        else -> false
    }
}

internal interface DeckTerminalSink {
    val emulator: TerminalEmulator
    fun sendBytes(bytes: ByteArray)
    fun sendText(text: String) {
        sendBytes(text.toByteArray(Charsets.UTF_8))
    }
    fun clearScreenAndScrollback()
}

/**
 * Pure-Kotlin key & modifier state machine powering both 5x5 thumb matrices and 2x3 upper clusters.
 * Extracted from [DuoShellViewModel] so all modifier latches/locks, IME pre-edit commits,
 * `Win/⌘` shortcuts (`⌘+V`, `⌘+K`, CSI-u), `NL` (`Ctrl+J`), and `Tab`/`⇧Tab` flicks are unit-testable on JVM.
 */
@Suppress("LongParameterList")
internal class DeckKeyActionDispatcher(
    private val activeSinkProvider: () -> DeckTerminalSink?,
    private val inputEngineProvider: () -> LiteLocalEngine?,
    private val preferredChineseSchemeProvider: () -> LiteSchemaMode,
    private val swipeUpEnabledProvider: () -> Boolean,
    private val onToggleChineseScheme: () -> Unit,
    private val onPasteClipboard: () -> Unit,
    private val onStatePublished: (LiteEngineSnapshot, ModifierIndicatorState) -> Unit,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val spacebarScrubEnabledProvider: () -> Boolean = { false },
    private val onToggleChineseVariant: () -> Unit = {},
    private val oneHandedT9EligibleProvider: () -> Boolean = { true },
    private val chineseQwertySwipeDownEnglishProvider: () -> Boolean = { false }
) {
    private var fnToggled = false
    private var activeT9SubPanel = T9SubPanel.NONE
    private var activeT9SymbolCategory = T9SymbolCategory.COMMON
    private var lastObservedImeMode: LiteSchemaMode? = null
    private var lastOneHandedT9Active: Boolean = false

    private var shiftLatched = false
    private var shiftLocked = false
    private var lastShiftTapMs = 0L

    private var ctrlLatched = false
    private var ctrlLocked = false
    private var hardwareCtrlHeld = false
    private var lastCtrlTapMs = 0L

    private var altLatched = false
    private var altLocked = false
    private var lastAltTapMs = 0L

    private var superLatched = false
    private var superLocked = false
    private var lastSuperTapMs = 0L

    private data class PendingDeferredTap(
        val spec: KeySpec,
        val pressToken: Any?,
        var lockedFlick: FlickDirection? = null
    )

    // Pending deferred taps (e.g. Tab / 中/英 / SPACE when scrub is active / flick-eligible keys).
    // Flushed in FIFO order before any subsequent overlapping key/macro/candidate action to preserve strict rollover ordering.
    private val pendingDeferredSpecs = ArrayDeque<PendingDeferredTap>()
    private val cancelledTokenlessDeferredSpecs = ArrayDeque<KeySpec>()

    // Tracks the latest non-deferred key press so upward/downward flick only undoes its own frame-0 emission
    private var lastKeyDownSpec: KeySpec? = null
    private var lastKeyDownPressToken: Any? = null
    private var lastKeyDownLockedFlick: FlickDirection? = null
    private var lastKeyDownTerminalCodePoints: Int = 0
    private var lastKeyDownWentToPreEdit: Boolean = false
    private var lastKeyDownPreEditNoAppend: Boolean = false
    private var lastKeyDownFlippedPageChar: Char = '\u0000'
    private var lastKeyDownPrevHadPreEdit: Boolean = false
    private var lastKeyDownPrevHighlightedIndex: Int = 0
    private var lastKeyDownConsumedCandidatePick: Boolean = false
    private var lastKeyDownPriorAsciiBypassCount: Int = 0
    private var lastKeyDownPriorLineSnapshot: LineTrackerSnapshot = LineTrackerSnapshot(0, true)
    private var lastKeyDownSinkEmulator: TerminalEmulator? = null
    private var lastKeyDownAppendedStreakLetter: Boolean = false

    private class BackspaceHoldState(
        val spec: KeySpec,
        val pressToken: Any?,
        val startedInPreEdit: Boolean,
        var braked: Boolean = false
    )

    // Per-hold Backspace auto-brake states: tied to each physical Backspace press until its own key-up
    // so overlapping presses on other keys (e.g. Fn, Shift) never disarm an active Backspace brake.
    private val activeBackspaceHolds = ArrayDeque<BackspaceHoldState>()

    // Count of live characters in an active `/command` or `@file` ASCII pass-through token while in Chinese mode,
    // strictly scoped to the terminal session (`emulator` identity) where the token started.
    private var asciiTokenBypassCharCount: Int = 0
    private var asciiTokenBypassEmulator: TerminalEmulator? = null

    // Local line-start & whitespace state strictly scoped per emulator so mid-sentence `/` stays Chinese
    // while line-start `/` and post-whitespace `@` keep convenient ASCII bypass without waiting for remote echo.
    private val lineTracker = SinkLineTracker()
    private val lineVisibleCharCount: Int
        get() = lineTracker.lineVisibleCharCount
    private val lastEmittedWasWhitespace: Boolean
        get() = lineTracker.isLastEmittedWhitespace

    internal var englishLexiconProvider: () -> EnglishLexicon? = { null }
    internal var englishKeyBubbleEnabledProvider: () -> Boolean = { true }
    internal var englishAutocorrectEnabledProvider: () -> Boolean = { false }
    internal var isHiddenPromptActiveProvider: () -> Boolean = { false }
    internal var onEnglishBubbleStateChanged: (EnglishBubbleUiState) -> Unit = {}

    private data class PendingEchoEntry(
        val ch: Char,
        val typedAtMs: Long,
        var allowStreak: Boolean = true
    )

    private val englishTracker = EnglishShadowTracker { englishLexiconProvider() }
    private val englishStreakTracker = EnglishRapidStreakTracker()
    private var englishBubbleKeycapPreview: String = ""
    private var englishBubblePreviewSeq: Long = 0L
    private var englishSessionEmulator: TerminalEmulator? = null
    private val passwordPromptTracker = RemotePasswordPromptTracker()
    private var pendingSwipeReplaceCodePoints: Int = 0
    private var pendingSwipeReplaceBaselineTail: String? = null
    private var pendingSwipeReplaceBaselineEmulator: TerminalEmulator? = null
    private var lastKeyDownAutoCorrection: AutoCorrectionRecord? = null
    private var pendingEchoEmulator: TerminalEmulator? = null
    private var pendingEchoBaselineRenderVersion: Long = 0L
    private var pendingEchoBaselineTail: String = ""
    private val pendingEchoEntries = ArrayDeque<PendingEchoEntry>()
    private var lastPublishedEnglishBubbleState = EnglishBubbleUiState()

    fun syncState() {
        publishAll()
        publishEnglishBubbleState(activeSinkProvider())
    }

    fun onActiveEmulatorRendered(emulator: TerminalEmulator) {
        val sink = activeSinkProvider() ?: return
        if (sink.emulator !== emulator) return
        ensureEnglishSessionMatchesSink(sink)
        reconcilePendingRemoteEcho(sink)
        publishEnglishBubbleState(sink)
    }

    fun flushPendingDeferredTaps() {
        val lockedNonDeferred = lastKeyDownLockedFlick
        val nonDeferredSpec = lastKeyDownSpec
        val nonDeferredToken = lastKeyDownPressToken
        if (lockedNonDeferred != null && nonDeferredSpec != null) {
            lastKeyDownLockedFlick = null
            onKeyFlick(nonDeferredSpec, lockedNonDeferred, nonDeferredToken)
        }
        while (pendingDeferredSpecs.isNotEmpty()) {
            val pending = pendingDeferredSpecs.removeFirst()
            resetLastKeyDownUndoState()
            val locked = pending.lockedFlick
            if (locked != null) {
                executeDeferredFlickAction(pending.spec.flickAction(locked))
            } else {
                dispatchSpecPrimaryAction(pending.spec.action)
            }
        }
    }

    private fun findPendingDeferredTap(spec: KeySpec, pressToken: Any?): PendingDeferredTap? {
        if (pressToken != null) {
            return pendingDeferredSpecs.firstOrNull { it.pressToken === pressToken }
        }
        return pendingDeferredSpecs.firstOrNull { it.pressToken == null && it.spec === spec }
            ?: pendingDeferredSpecs.firstOrNull { it.pressToken == null && it.spec == spec }
    }

    private fun removePendingDeferredTap(spec: KeySpec, pressToken: Any?): PendingDeferredTap? {
        if (pressToken != null) {
            val tokenIdx = pendingDeferredSpecs.indexOfFirst { it.pressToken === pressToken }
            if (tokenIdx < 0) return null
            return pendingDeferredSpecs.removeAt(tokenIdx)
        }
        val exactIdx = pendingDeferredSpecs.indexOfFirst { it.pressToken == null && it.spec === spec }
        val matchIdx = if (exactIdx >= 0) {
            exactIdx
        } else {
            pendingDeferredSpecs.indexOfFirst { it.pressToken == null && it.spec == spec }
        }
        if (matchIdx < 0) return null
        return pendingDeferredSpecs.removeAt(matchIdx)
    }

    private fun recordCancelledTokenlessDeferredSpec(spec: KeySpec) {
        if (cancelledTokenlessDeferredSpecs.size >= 16) {
            cancelledTokenlessDeferredSpecs.removeFirst()
        }
        cancelledTokenlessDeferredSpecs.addLast(spec)
    }

    private fun clearCancelledTokenlessDeferredSpec(spec: KeySpec) {
        val exactIdx = cancelledTokenlessDeferredSpecs.indexOfFirst { it === spec }
        if (exactIdx >= 0) {
            cancelledTokenlessDeferredSpecs.removeAt(exactIdx)
        }
    }

    private fun consumeCancelledTokenlessDeferredSpec(spec: KeySpec): Boolean {
        val exactIdx = cancelledTokenlessDeferredSpecs.indexOfFirst { it === spec }
        if (exactIdx < 0) return false
        cancelledTokenlessDeferredSpecs.removeAt(exactIdx)
        return true
    }

    /**
     * Cancels a deferred key tap (e.g. when a held SPACE turns into horizontal cursor scrubbing)
     * without emitting its primary action. Returns true if a pending tap was removed.
     */
    fun cancelPendingDeferredKey(spec: KeySpec, pressToken: Any? = null): Boolean {
        val removed = removePendingDeferredTap(spec, pressToken) ?: return false
        if (pressToken == null) {
            // Remember this cancelled key-down so its later cancelled onKeyUp cannot match
            // another equal-value SPACE key via equality fallback.
            recordCancelledTokenlessDeferredSpec(spec)
            if (removed.spec !== spec) {
                recordCancelledTokenlessDeferredSpec(removed.spec)
            }
        }
        englishStreakTracker.clear()
        englishBubbleKeycapPreview = ""
        publishEnglishBubbleState(activeSinkProvider())
        return true
    }

    fun toggleFnLayer() {
        flushPendingDeferredTaps()
        toggleFnLayerInternal()
    }

    fun selectT9SymbolCategory(category: T9SymbolCategory) {
        flushPendingDeferredTaps()
        activeT9SymbolCategory = category
        publishAll()
    }

    fun closeT9SubPanel() {
        flushPendingDeferredTaps()
        if (activeT9SubPanel != T9SubPanel.NONE) {
            activeT9SubPanel = T9SubPanel.NONE
            publishAll()
        }
    }

    private fun toggleFnLayerInternal() {
        fnToggled = !fnToggled
        if (fnToggled) {
            activeT9SubPanel = T9SubPanel.NONE
        }
        publishAll()
    }

    fun triggerMacro(macro: MacroSpec) {
        flushPendingDeferredTaps()
        dispatchSpecPrimaryAction(macro.action)
    }

    private fun hasActiveNonShiftModifier(): Boolean = ctrlLatched || ctrlLocked || hardwareCtrlHeld ||
        altLatched || altLocked ||
        superLatched || superLocked

    private fun isChinesePreEditContext(spec: KeySpec): Boolean {
        val eng = inputEngineProvider() ?: return false
        if (eng.snapshot.mode == LiteSchemaMode.ENGLISH || asciiTokenBypassCharCount != 0) {
            return false
        }
        if (hasActiveNonShiftModifier()) return false
        if (eng.snapshot.mode == LiteSchemaMode.T9_PINYIN && spec.action.isT9DigitAction()) {
            return true
        }
        if (shiftLatched || shiftLocked) return false
        return spec.action.isLowercaseLetterCharAction()
    }

    fun onKeyDown(spec: KeySpec, pressToken: Any? = null) {
        flushPendingDeferredTaps()
        resetLastKeyDownUndoState()
        if (pressToken == null) {
            clearCancelledTokenlessDeferredSpec(spec)
        }
        val downSink = activeSinkProvider()
        ensureAsciiBypassMatchesSink(downSink)
        ensureLineTrackerMatchesSink(downSink)
        ensureEnglishSessionMatchesSink(downSink)

        if (spec.action == "BACKSPACE") {
            val startedInPreEdit = !hasActiveNonShiftModifier() &&
                (inputEngineProvider()?.snapshot?.hasPreEdit == true)
            if (activeBackspaceHolds.size >= 16) {
                activeBackspaceHolds.removeFirst()
            }
            activeBackspaceHolds.addLast(
                BackspaceHoldState(spec = spec, pressToken = pressToken, startedInPreEdit = startedInPreEdit)
            )
        }

        if (spec.defersPrimaryToTapRelease(
                swipeUpEnabled = swipeUpEnabledProvider(),
                spacebarScrubEnabled = spacebarScrubEnabledProvider(),
                isChinesePreEditMode = isChinesePreEditContext(spec)
            )
        ) {
            pendingDeferredSpecs.addLast(PendingDeferredTap(spec = spec, pressToken = pressToken))
            return
        }
        lastKeyDownSpec = spec
        lastKeyDownPressToken = pressToken
        lastKeyDownPriorAsciiBypassCount = asciiTokenBypassCharCount
        lastKeyDownPriorLineSnapshot = lineTracker.snapshot()
        lastKeyDownSinkEmulator = downSink?.emulator
        dispatchSpecPrimaryAction(spec.action)
    }

    fun onKeyUp(spec: KeySpec, cancelled: Boolean = false, pressToken: Any? = null) {
        if (spec.action == "BACKSPACE") {
            val matchIdx = findBackspaceHoldIndex(spec, pressToken)
            if (matchIdx >= 0) {
                activeBackspaceHolds.removeAt(matchIdx)
            }
        }
        if (pressToken == null && cancelled && consumeCancelledTokenlessDeferredSpec(spec)) {
            return
        }
        val removedPending = removePendingDeferredTap(spec, pressToken)
        if (removedPending != null) {
            if (!cancelled) {
                resetLastKeyDownUndoState()
                val locked = removedPending.lockedFlick
                if (locked != null) {
                    executeDeferredFlickAction(removedPending.spec.flickAction(locked))
                } else {
                    dispatchSpecPrimaryAction(spec.action)
                }
            }
            return
        }
        val lockedNonDeferred = lastKeyDownLockedFlick
        if (lockedNonDeferred != null && matchesLastKeyDown(spec, pressToken)) {
            lastKeyDownLockedFlick = null
            if (!cancelled) {
                onKeyFlick(spec, lockedNonDeferred, pressToken)
            }
        }
    }

    private fun findBackspaceHoldIndex(spec: KeySpec, pressToken: Any?): Int {
        if (pressToken != null) {
            return activeBackspaceHolds.indexOfLast { it.pressToken === pressToken }
        }
        val exactIdx = activeBackspaceHolds.indexOfLast { it.pressToken == null && it.spec === spec }
        return if (exactIdx >= 0) {
            exactIdx
        } else {
            activeBackspaceHolds.indexOfLast { it.pressToken == null && it.spec == spec }
        }
    }

    fun onKeyRepeat(spec: KeySpec, pressToken: Any? = null) {
        flushPendingDeferredTaps()
        if (spec.action == "BACKSPACE") {
            val holdIdx = findBackspaceHoldIndex(spec, pressToken)
            val hold = if (holdIdx >= 0) activeBackspaceHolds[holdIdx] else null
            if (hold != null && hold.startedInPreEdit) {
                if (hold.braked || inputEngineProvider()?.snapshot?.hasPreEdit != true) {
                    // Brake at pre-edit boundary and keep armed for the rest of this Backspace hold
                    hold.braked = true
                    return
                }
            }
        }
        when (spec.action) {
            "BACKSPACE", "SPACE", "SOFT_NEWLINE" -> executeActionString(spec.action, fromSwipeReplace = false)
            else -> if (spec.action.startsWith("SPECIAL:")) {
                executeActionString(spec.action, fromSwipeReplace = false)
            }
        }
    }

    private fun matchesLastKeyDown(spec: KeySpec, pressToken: Any?): Boolean = if (pressToken != null) {
        lastKeyDownPressToken === pressToken
    } else {
        lastKeyDownPressToken == null && lastKeyDownSpec == spec
    }

    fun onKeyFlickPreviewChanged(spec: KeySpec, direction: FlickDirection?, pressToken: Any? = null) {
        val pending = findPendingDeferredTap(spec, pressToken)
        if (pending != null) {
            pending.lockedFlick = direction
            return
        }
        if (matchesLastKeyDown(spec, pressToken)) {
            lastKeyDownLockedFlick = direction
        }
    }

    fun onKeySwipeUpAdjust(spec: KeySpec, pressToken: Any? = null) {
        onKeyFlick(spec, FlickDirection.UP, pressToken)
    }

    fun onKeyFlick(spec: KeySpec, direction: FlickDirection, pressToken: Any? = null) {
        val flickAct = resolveEffectiveFlickAction(spec, direction)
        if (flickAct.isEmpty()) return

        if (removePendingDeferredTap(spec, pressToken) != null) {
            resetLastKeyDownUndoState()
            executeDeferredFlickAction(flickAct)
            return
        }

        // If this key was already resolved by an overlapping subsequent key press (rollover),
        // ignore any late flick drift on release so we never undo or reorder later keys.
        if (!matchesLastKeyDown(spec, pressToken)) {
            return
        }

        if (handleDirectFlickControlAction(flickAct)) return
        if (lastKeyDownConsumedCandidatePick) return

        val curSink = activeSinkProvider()
        val sameSession = curSink != null && curSink.emulator === lastKeyDownSinkEmulator

        if (tryReplacePreEditCharacterOnFlick(flickAct, curSink, sameSession)) return

        undoNonDeferredFrame0Emission(curSink, sameSession, flickAct)
    }

    private fun resolveEffectiveFlickAction(spec: KeySpec, direction: FlickDirection): String {
        val explicit = spec.flickAction(direction)
        if (explicit.isNotEmpty()) return explicit
        if (direction == FlickDirection.DOWN &&
            chineseQwertySwipeDownEnglishProvider() &&
            spec.action.isLowercaseLetterCharAction()
        ) {
            val mode = inputEngineProvider()?.snapshot?.mode
            if (mode == LiteSchemaMode.QUANPIN || mode == LiteSchemaMode.XIAOHE_SHUANGPIN) {
                return "ASCII_LITERAL:${spec.action[5]}"
            }
        }
        return ""
    }

    private fun executeDeferredFlickAction(flickAct: String) {
        when (flickAct) {
            "TOGGLE_FN", "TOGGLE_L1", "LAYER_L1",
            "TOGGLE_LANG", "CYCLE_CN_SCHEME", "TOGGLE_CN_VARIANT",
            "CLEAR_PREEDIT",
            "OPEN_T9_SYMBOL_PANEL", "OPEN_T9_NUMBER_PANEL", "CLOSE_T9_SUBPANEL" -> dispatchSpecPrimaryAction(flickAct)
            else -> executeActionString(flickAct, fromSwipeReplace = true)
        }
    }

    private fun handleDirectFlickControlAction(flickAct: String): Boolean {
        when (flickAct) {
            "TOGGLE_LANG", "CYCLE_CN_SCHEME", "TOGGLE_CN_VARIANT", "CLEAR_PREEDIT",
            "OPEN_T9_SYMBOL_PANEL", "OPEN_T9_NUMBER_PANEL", "CLOSE_T9_SUBPANEL" -> {
                resetLastKeyDownUndoState()
                dispatchSpecPrimaryAction(flickAct)
                return true
            }
            else -> return false
        }
    }

    private fun restoreAsciiBypassAfterUndo(curSink: DeckTerminalSink?, sameSession: Boolean) {
        if (sameSession && lastKeyDownPriorAsciiBypassCount > 0) {
            asciiTokenBypassCharCount = lastKeyDownPriorAsciiBypassCount
            asciiTokenBypassEmulator = curSink?.emulator
        } else {
            clearAsciiTokenBypassInternal()
        }
        if (sameSession) {
            lineTracker.restore(curSink?.emulator, lastKeyDownPriorLineSnapshot)
        } else {
            resetLineTrackerToStart(curSink)
        }
    }

    private fun tryReplacePreEditCharacterOnFlick(
        flickAct: String,
        curSink: DeckTerminalSink?,
        sameSession: Boolean
    ): Boolean {
        if (!lastKeyDownWentToPreEdit || !flickAct.startsWith("CHAR:") || flickAct.length != 6) {
            return false
        }
        val replacement = flickAct[5]
        val res = inputEngineProvider()?.onReplaceLastCharacter(replacement)
        restoreAsciiBypassAfterUndo(curSink, sameSession)
        resetLastKeyDownUndoState()
        publishAll()
        if (res is LiteKeyResult.CommitText) {
            curSink?.let { sendAndRecordText(it, res.text) }
        }
        return true
    }

    private fun undoNonDeferredFrame0Emission(curSink: DeckTerminalSink?, sameSession: Boolean, flickAct: String) {
        if (lastKeyDownWentToPreEdit) {
            val eng = inputEngineProvider()
            eng?.onBackspace()
            if (eng != null) {
                restorePreKeyDownHighlight(eng)
            }
            restoreAsciiBypassAfterUndo(curSink, sameSession)
            publishAll()
        } else if (lastKeyDownPreEditNoAppend) {
            val eng = inputEngineProvider()
            if (eng != null && eng.snapshot.hasPreEdit) {
                restorePreKeyDownHighlight(eng)
            }
            restoreAsciiBypassAfterUndo(curSink, sameSession)
            publishAll()
        } else if (lastKeyDownTerminalCodePoints > 0 && sameSession) {
            val rollbackRes = rollbackTerminalKeyDownForSwipeUp(curSink!!)
            restoreAsciiBypassAfterUndo(curSink, sameSession = true)
            publishAll()
            resetLastKeyDownUndoState()
            pendingSwipeReplaceCodePoints = rollbackRes.remainingCodePoints
            try {
                executeActionString(flickAct, fromSwipeReplace = true)
            } finally {
                pendingSwipeReplaceCodePoints = 0
                pendingSwipeReplaceBaselineTail = null
                pendingSwipeReplaceBaselineEmulator = null
                if (rollbackRes.rolledBackStreak) {
                    publishEnglishBubbleState(curSink)
                }
            }
            return
        } else {
            restoreAsciiBypassAfterUndo(curSink, sameSession)
        }
        resetLastKeyDownUndoState()
        executeActionString(flickAct, fromSwipeReplace = true)
    }

    fun selectImeCandidate(index: Int) {
        flushPendingDeferredTaps()
        val eng = inputEngineProvider() ?: return
        val res = eng.selectCandidate(index)
        publishAll()
        if (res is LiteKeyResult.CommitText) {
            activeSinkProvider()?.let { sendAndRecordText(it, res.text) }
        }
    }

    fun nextImeCandidatePage(): Boolean {
        flushPendingDeferredTaps()
        val changed = inputEngineProvider()?.nextCandidatePage() == true
        publishAll()
        return changed
    }

    fun prevImeCandidatePage(): Boolean {
        flushPendingDeferredTaps()
        val changed = inputEngineProvider()?.prevCandidatePage() == true
        publishAll()
        return changed
    }

    fun clearPreEdit() {
        flushPendingDeferredTaps()
        clearAsciiTokenBypassInternal()
        resetEnglishAssistState()
        inputEngineProvider()?.clearPreEdit()
        publishAll()
    }

    fun toggleImeCandidateExpanded(): Boolean {
        flushPendingDeferredTaps()
        val eng = inputEngineProvider() ?: return false
        val snap = eng.snapshot
        if (!snap.hasPreEdit) return false
        val targetRows = if (snap.isExpandedWindow) {
            CANDIDATE_DEFAULT_WINDOW_ROWS
        } else {
            CANDIDATE_EXPANDED_ROWS
        }
        val changed = eng.setCandidateWindowRows(targetRows)
        if (changed) publishAll()
        return changed
    }

    fun collapseImeCandidateExpanded() {
        val eng = inputEngineProvider() ?: return
        if (eng.snapshot.isExpandedWindow && eng.setCandidateWindowRows(CANDIDATE_DEFAULT_WINDOW_ROWS)) {
            publishAll()
        }
    }

    fun updateCandidateRowWidthBudget(collapsedMaxUnits: Float? = null, expandedMaxUnits: Float? = null) {
        val eng = inputEngineProvider() ?: return
        val before = eng.snapshot
        eng.setCandidateRowWidthBudget(
            collapsedMaxUnits = collapsedMaxUnits,
            expandedMaxUnits = expandedMaxUnits
        )
        if (eng.snapshot != before) {
            publishAll()
        }
    }

    fun backspaceImePreEdit(): Boolean {
        flushPendingDeferredTaps()
        val eng = inputEngineProvider() ?: return false
        val changed = eng.onBackspace()
        if (changed) publishAll()
        return changed
    }

    fun setHardwareCtrlHeld(held: Boolean) {
        if (hardwareCtrlHeld == held) return
        hardwareCtrlHeld = held
        publishAll()
    }

    fun handleGamepadImeAction(action: GamepadTerminalAction): Boolean {
        val eng = inputEngineProvider() ?: return false
        if (!eng.snapshot.hasPreEdit) return false
        return when (action) {
            is GamepadTerminalAction.SendSpecialKey -> dispatchGamepadSpecialKeyToIme(eng, action.key)
            is GamepadTerminalAction.SendSequence -> {
                if (action.sequence == " ") {
                    commitGamepadImePrimary(eng)
                    true
                } else {
                    false
                }
            }
            else -> false
        }
    }

    fun switchImeToEnglishFromGamepad(clearPasswordPrompt: Boolean = false) {
        flushPendingDeferredTaps()
        switchImeToEnglishAndClearPreEdit()
        if (clearPasswordPrompt) {
            clearRemotePasswordPromptTaint()
        }
        publishAll()
    }

    private fun dispatchGamepadSpecialKeyToIme(eng: LiteLocalEngine, key: SpecialKey): Boolean {
        if (key == SpecialKey.ENTER) {
            commitGamepadImePrimary(eng)
            return true
        }
        val handler = GAMEPAD_IME_SPECIAL_HANDLERS[key] ?: return false
        flushPendingDeferredTaps()
        handler(this, eng)
        publishAll()
        return true
    }

    private fun commitGamepadImePrimary(eng: LiteLocalEngine) {
        flushPendingDeferredTaps()
        val res = eng.onSpace()
        publishAll()
        if (res is LiteKeyResult.CommitText) {
            activeSinkProvider()?.let { sendAndRecordText(it, res.text) }
        }
    }

    fun selectImeSyllableFilter(syllable: String?): Boolean {
        flushPendingDeferredTaps()
        val changed = inputEngineProvider()?.selectSyllableFilter(syllable) == true
        publishAll()
        return changed
    }

    fun unlockImeSyllablesFrom(index: Int): Boolean {
        flushPendingDeferredTaps()
        val changed = inputEngineProvider()?.unlockT9SyllablesFrom(index) == true
        publishAll()
        return changed
    }

    fun resetAsciiTokenBypass() {
        if (asciiTokenBypassCharCount != 0 || asciiTokenBypassEmulator != null) {
            clearAsciiTokenBypassInternal()
            publishAll()
        }
    }

    fun resetEnglishAssist() {
        resetEnglishAssistState()
    }

    fun onActiveSessionChanged() {
        pendingDeferredSpecs.clear()
        cancelledTokenlessDeferredSpecs.clear()
        pendingSwipeReplaceCodePoints = 0
        pendingSwipeReplaceBaselineTail = null
        pendingSwipeReplaceBaselineEmulator = null
        resetLastKeyDownUndoState()
        clearAsciiTokenBypassInternal()
        resetLineTrackerToStart(activeSinkProvider())
        clearRemotePasswordPromptTaint()
        resetEnglishAssistState()
        activeT9SubPanel = T9SubPanel.NONE
        publishAll()
    }

    fun onExternalTextSent(sink: DeckTerminalSink, text: String) {
        recordLineTrackerText(sink, text)
    }

    fun onTrackpadVertical(scrollUp: Boolean, fastPage: Boolean) {
        flushPendingDeferredTaps()
        resetLastKeyDownUndoState()
        val sink = activeSinkProvider() ?: return
        if (fastPage) {
            dispatchPageTurnKey(
                sink = sink,
                isPageUp = scrollUp,
                isShift = false,
                isAlt = false,
                isCtrl = false,
                isSuper = false
            )
        } else {
            val wheel = sink.emulator.encodeCenterWheelOrNull(scrollUp = scrollUp)
            if (wheel != null) {
                clearAsciiTokenBypassInternal()
                resetEnglishAssistState()
                publishAll()
                sink.sendBytes(wheel)
            } else {
                sink.emulator.scrollBy(if (scrollUp) 3 else -3)
            }
        }
    }

    fun isActiveTerminalRemoteWheel(): Boolean = activeSinkProvider()?.emulator?.isRemoteMouseWheelActive() == true

    fun onAnalogStickScroll(scrollUp: Boolean, steps: Int) {
        if (steps <= 0) return
        val sink = activeSinkProvider() ?: return
        val wheel = sink.emulator.encodeCenterWheelOrNull(scrollUp = scrollUp)
        if (wheel != null) {
            clearAsciiTokenBypassInternal()
            resetEnglishAssistState()
            publishAll()
            repeat(steps.coerceAtMost(2)) {
                sink.sendBytes(wheel)
            }
        } else {
            sink.emulator.scrollBy(if (scrollUp) steps else -steps)
        }
    }

    fun onTrackpadHorizontal(moveRight: Boolean) {
        flushPendingDeferredTaps()
        resetLastKeyDownUndoState()
        val eng = inputEngineProvider()
        if (eng != null && eng.snapshot.hasPreEdit) {
            eng.moveCandidateHighlightHorizontal(forward = moveRight)
            publishAll()
            return
        }
        clearAsciiTokenBypassInternal()
        resetEnglishAssistState()
        publishAll()
        val sink = activeSinkProvider() ?: return
        markLineTrackerOpaque(sink)
        val key = if (moveRight) SpecialKey.RIGHT else SpecialKey.LEFT
        sink.sendBytes(sink.emulator.encodeSpecialKey(key))
    }

    fun onTerminalDirectInput(sink: DeckTerminalSink, bytes: ByteArray) {
        if (activeSinkProvider()?.emulator === sink.emulator) {
            flushPendingDeferredTaps()
            resetLastKeyDownUndoState()
            resetAsciiTokenBypass()
            if (bytes.any { it == '\r'.code.toByte() || it == '\n'.code.toByte() || it == 0x03.toByte() || it == 0x15.toByte() }) {
                resetLineTrackerToStart(sink)
            } else {
                markLineTrackerOpaque(sink)
            }
            if (bytes.any { it == '\r'.code.toByte() || it == '\n'.code.toByte() || it == 0x03.toByte() || it == 0x04.toByte() }) {
                clearRemotePasswordPromptTaint()
            }
            resetEnglishAssistState()
        }
        sink.sendBytes(bytes)
    }

    /**
     * Flushes pending deferred taps, cancels any active `@`/`/` ASCII pass-through bypass and
     * pre-edit state when [sink] is the currently active session, syncs IME state, and injects
     * external pasted text (e.g. uploaded path).
     */
    private fun prepareActiveSessionForExternalAction() {
        flushPendingDeferredTaps()
        resetLastKeyDownUndoState()
        resetAsciiTokenBypass()
        clearRemotePasswordPromptTaint()
        resetEnglishAssistState()
        inputEngineProvider()?.clearPreEdit()
        syncState()
    }

    fun injectExternalPaste(sink: DeckTerminalSink, text: String) {
        if (text.isEmpty()) return
        if (activeSinkProvider()?.emulator === sink.emulator) {
            prepareActiveSessionForExternalAction()
            markLineTrackerOpaque(sink)
        }
        sink.sendBytes(sink.emulator.encodePaste(text))
    }

    /**
     * Injects a quick-shelf text command/snippet via [injectExternalPaste] after clearing active
     * session pre-edit & ASCII bypass, optionally submitting with a plain Enter key press.
     */
    fun injectQuickCommand(sink: DeckTerminalSink, text: String, pressEnter: Boolean) {
        if (text.isEmpty()) return
        injectExternalPaste(sink, text)
        if (pressEnter) {
            sink.sendBytes(sink.emulator.encodeSpecialKey(SpecialKey.ENTER))
            if (activeSinkProvider()?.emulator === sink.emulator) {
                resetLineTrackerToStart(sink)
            }
        }
    }

    /**
     * Clears any active session Chinese pre-edit & ASCII bypass before dispatching a control byte sequence
     * (e.g. Shift+Tab, Esc×2, Ctrl+R) from an auxiliary shelf button.
     */
    fun sendQuickControlBytes(sink: DeckTerminalSink, bytes: ByteArray) {
        if (bytes.isEmpty()) return
        if (activeSinkProvider()?.emulator === sink.emulator) {
            prepareActiveSessionForExternalAction()
            if (bytes.any { it == '\r'.code.toByte() || it == '\n'.code.toByte() || it == 0x03.toByte() || it == 0x15.toByte() }) {
                resetLineTrackerToStart(sink)
            } else {
                markLineTrackerOpaque(sink)
            }
        }
        sink.sendBytes(bytes)
    }

    /** Clears active pre-edit & ASCII bypass, then clears the terminal viewport + scrollback. */
    fun clearActiveTerminalScreen() {
        val sink = activeSinkProvider() ?: return
        prepareActiveSessionForExternalAction()
        resetLineTrackerToStart(sink)
        sink.clearScreenAndScrollback()
    }

    private fun clearAsciiTokenBypassInternal() {
        asciiTokenBypassCharCount = 0
        asciiTokenBypassEmulator = null
    }

    private fun ensureAsciiBypassMatchesSink(sink: DeckTerminalSink?) {
        if (asciiTokenBypassCharCount > 0 && (sink == null || sink.emulator !== asciiTokenBypassEmulator)) {
            clearAsciiTokenBypassInternal()
        }
    }

    private fun ensureLineTrackerMatchesSink(sink: DeckTerminalSink?) = lineTracker.ensureMatches(sink?.emulator)

    private fun resetLineTrackerToStart(sink: DeckTerminalSink?) = lineTracker.resetToStart(sink?.emulator)

    private fun markLineTrackerOpaque(sink: DeckTerminalSink?) = lineTracker.markOpaque(sink?.emulator)

    private fun recordLineTrackerText(sink: DeckTerminalSink?, text: String) =
        lineTracker.recordText(sink?.emulator, text)

    private fun recordLineTrackerBackspace(sink: DeckTerminalSink?) = lineTracker.recordBackspace(sink?.emulator, 1)

    private fun sendAndRecordText(sink: DeckTerminalSink, text: String) {
        sink.sendText(text)
        recordLineTrackerText(sink, text)
    }

    private fun switchImeToEnglishAndClearPreEdit() {
        clearAsciiTokenBypassInternal()
        resetEnglishAssistState()
        val eng = inputEngineProvider() ?: return
        eng.clearPreEdit()
        if (eng.snapshot.mode != LiteSchemaMode.ENGLISH) {
            eng.setMode(LiteSchemaMode.ENGLISH)
        }
    }

    private fun resetLastKeyDownUndoState() {
        lastKeyDownSpec = null
        lastKeyDownPressToken = null
        lastKeyDownLockedFlick = null
        lastKeyDownTerminalCodePoints = 0
        lastKeyDownWentToPreEdit = false
        lastKeyDownPreEditNoAppend = false
        lastKeyDownFlippedPageChar = '\u0000'
        lastKeyDownPrevHadPreEdit = false
        lastKeyDownPrevHighlightedIndex = 0
        lastKeyDownConsumedCandidatePick = false
        lastKeyDownPriorAsciiBypassCount = 0
        lastKeyDownPriorLineSnapshot = LineTrackerSnapshot(0, true)
        lastKeyDownSinkEmulator = null
        lastKeyDownAppendedStreakLetter = false
        lastKeyDownAutoCorrection = null
    }

    private fun rollbackStreakLetterIfRecorded(): Boolean {
        if (!lastKeyDownAppendedStreakLetter) return false
        englishStreakTracker.rollbackLastAppendedLetter()
        englishBubbleKeycapPreview = englishStreakTracker.currentStreak
        return true
    }

    private fun restorePreKeyDownHighlight(eng: LiteLocalEngine) {
        if (!lastKeyDownPrevHadPreEdit || !eng.snapshot.hasPreEdit) return
        when (lastKeyDownFlippedPageChar) {
            '=' -> eng.prevCandidatePage()
            '-' -> eng.nextCandidatePage()
        }
        val targetIdx = lastKeyDownPrevHighlightedIndex
        if (targetIdx in eng.snapshot.candidates.indices && eng.snapshot.highlightedIndex != targetIdx) {
            val maxSteps = eng.snapshot.candidates.size
            var guard = 0
            while (eng.snapshot.highlightedIndex != targetIdx && guard++ < maxSteps) {
                val forward = eng.snapshot.highlightedIndex < targetIdx
                if (!eng.moveCandidateHighlightHorizontal(forward = forward)) break
            }
        }
    }

    private fun dispatchSpecPrimaryAction(action: String) {
        if (handleModifierOrLayerAction(action) || handleImeControlAction(action)) return
        executeActionString(action, fromSwipeReplace = false)
    }

    private fun handleModifierOrLayerAction(action: String): Boolean = when (action) {
        "TOGGLE_FN", "TOGGLE_L1", "LAYER_L1" -> {
            toggleFnLayerInternal()
            true
        }
        "MOD_SHIFT" -> {
            toggleShiftLatch()
            true
        }
        "MOD_CTRL" -> {
            toggleCtrlLatch()
            true
        }
        "MOD_ALT" -> {
            toggleAltLatch()
            true
        }
        "MOD_SUPER" -> {
            toggleSuperLatch()
            true
        }
        "OPEN_T9_SYMBOL_PANEL" -> {
            openT9SubPanel(T9SubPanel.SYMBOL)
            true
        }
        "OPEN_T9_NUMBER_PANEL" -> {
            openT9SubPanel(T9SubPanel.NUMBER)
            true
        }
        "CLOSE_T9_SUBPANEL" -> {
            activeT9SubPanel = T9SubPanel.NONE
            publishAll()
            true
        }
        else -> false
    }

    private fun handleImeControlAction(action: String): Boolean = when (action) {
        "PASTE_CLIPBOARD" -> {
            performPasteAction()
            true
        }
        "TOGGLE_LANG" -> {
            performLanguageLayerResetAction {
                val eng = inputEngineProvider() ?: return@performLanguageLayerResetAction
                val nextMode = if (eng.snapshot.mode == LiteSchemaMode.ENGLISH) {
                    preferredChineseSchemeProvider()
                } else {
                    LiteSchemaMode.ENGLISH
                }
                eng.setMode(nextMode)
            }
            true
        }
        "CYCLE_CN_SCHEME" -> {
            performLanguageLayerResetAction(onToggleChineseScheme)
            true
        }
        "TOGGLE_CN_VARIANT" -> {
            performLanguageLayerResetAction(onToggleChineseVariant)
            true
        }
        "CLEAR_PREEDIT" -> {
            clearAsciiTokenBypassInternal()
            resetEnglishAssistState()
            inputEngineProvider()?.clearPreEdit()
            consumeOneShotModifiers()
            true
        }
        else -> false
    }

    private fun clearModifiersAndSubPanelInternal() {
        activeT9SubPanel = T9SubPanel.NONE
        shiftLatched = false
        shiftLocked = false
        lastShiftTapMs = 0L
        ctrlLatched = false
        ctrlLocked = false
        lastCtrlTapMs = 0L
        altLatched = false
        altLocked = false
        lastAltTapMs = 0L
        superLatched = false
        superLocked = false
        lastSuperTapMs = 0L
    }

    private fun resetLanguageLayerStateInternal() {
        fnToggled = false
        clearModifiersAndSubPanelInternal()
        clearAsciiTokenBypassInternal()
        resetEnglishAssistState()
    }

    fun resetLanguageLayerState() {
        resetLanguageLayerStateInternal()
        syncState()
    }

    private fun performLanguageLayerResetAction(block: () -> Unit) {
        resetLanguageLayerStateInternal()
        block()
        publishAll()
    }

    private fun openT9SubPanel(panel: T9SubPanel) {
        if (oneHandedT9EligibleProvider() &&
            !fnToggled &&
            inputEngineProvider()?.snapshot?.mode == LiteSchemaMode.T9_PINYIN
        ) {
            activeT9SubPanel = panel
        }
        publishAll()
    }

    private fun performPasteAction() {
        clearAsciiTokenBypassInternal()
        resetEnglishAssistState()
        val eng = inputEngineProvider()
        val sink = activeSinkProvider()
        if (eng != null && eng.snapshot.hasPreEdit) {
            if (sink != null) {
                commitAllPrimaryCandidates(eng, sink)
            } else {
                eng.clearPreEdit()
            }
        }
        sink?.let { markLineTrackerOpaque(it) }
        consumeOneShotModifiers()
        publishAll()
        onPasteClipboard()
    }

    private fun toggleShiftLatch() {
        val now = clockMs()
        if (shiftLocked) {
            shiftLocked = false
            shiftLatched = false
        } else if (shiftLatched && now - lastShiftTapMs < 380L) {
            shiftLocked = true
            shiftLatched = false
        } else {
            shiftLatched = !shiftLatched
        }
        lastShiftTapMs = now
        publishAll()
    }

    private fun toggleCtrlLatch() {
        val now = clockMs()
        if (ctrlLocked) {
            ctrlLocked = false
            ctrlLatched = false
        } else if (ctrlLatched && now - lastCtrlTapMs < 380L) {
            ctrlLocked = true
            ctrlLatched = false
        } else {
            ctrlLatched = !ctrlLatched
        }
        lastCtrlTapMs = now
        switchImeToEnglishAndClearPreEdit()
        publishAll()
    }

    private fun toggleAltLatch() {
        val now = clockMs()
        if (altLocked) {
            altLocked = false
            altLatched = false
        } else if (altLatched && now - lastAltTapMs < 380L) {
            altLocked = true
            altLatched = false
        } else {
            altLatched = !altLatched
        }
        lastAltTapMs = now
        switchImeToEnglishAndClearPreEdit()
        publishAll()
    }

    private fun toggleSuperLatch() {
        val now = clockMs()
        if (superLocked) {
            superLocked = false
            superLatched = false
        } else if (superLatched && now - lastSuperTapMs < 380L) {
            superLocked = true
            superLatched = false
        } else {
            superLatched = !superLatched
        }
        lastSuperTapMs = now
        switchImeToEnglishAndClearPreEdit()
        publishAll()
    }

    private fun updateAsciiTokenBypassAfterLiteral(
        sink: DeckTerminalSink,
        eng: LiteLocalEngine?,
        ch: Char,
        hadPreEdit: Boolean,
        atLineStart: Boolean,
        afterWhitespace: Boolean
    ) {
        val mode = eng?.snapshot?.mode ?: LiteSchemaMode.ENGLISH
        if (eng == null || mode == LiteSchemaMode.ENGLISH || mode == LiteSchemaMode.T9_PINYIN) {
            clearAsciiTokenBypassInternal()
            return
        }
        if (!hadPreEdit && asciiTokenBypassCharCount > 0 && isAsciiTokenContinuationChar(ch)) {
            asciiTokenBypassCharCount++
            asciiTokenBypassEmulator = sink.emulator
        } else if (shouldStartAsciiTokenBypass(
                ch = ch,
                hadPreEdit = hadPreEdit,
                mode = mode,
                atLineStart = atLineStart,
                afterWhitespace = afterWhitespace
            )
        ) {
            asciiTokenBypassCharCount = 1
            asciiTokenBypassEmulator = sink.emulator
        } else {
            clearAsciiTokenBypassInternal()
        }
    }

    private fun executeActionString(action: String, fromSwipeReplace: Boolean) {
        val sink = activeSinkProvider() ?: return
        ensureAsciiBypassMatchesSink(sink)
        ensureLineTrackerMatchesSink(sink)
        ensureEnglishSessionMatchesSink(sink)
        val isPageAction = action == "SPECIAL:PAGE_UP" || action == "SPECIAL:PAGE_DOWN"
        if (!isPageAction) {
            sink.emulator.scrollToBottom()
        }

        val isCtrl = ctrlLatched || ctrlLocked || hardwareCtrlHeld
        val isAlt = altLatched || altLocked
        val isShift = shiftLatched || shiftLocked
        val isSuper = superLatched || superLocked

        when {
            action == "SPACE" -> {
                clearAsciiTokenBypassInternal()
                if (isCtrl || isAlt || isSuper) {
                    resetEnglishAssistState()
                    inputEngineProvider()?.clearPreEdit()
                    publishAll()
                    dispatchModifiedChar(
                        sink = sink,
                        baseCh = ' ',
                        effectiveCh = ' ',
                        isShift = isShift,
                        isAlt = isAlt,
                        isCtrl = isCtrl,
                        isSuper = isSuper
                    )
                    consumeOneShotModifiers()
                } else {
                    consumeOneShotModifiers()
                    val eng = inputEngineProvider()
                    if (eng != null && eng.snapshot.hasPreEdit) {
                        val res = eng.onSpace()
                        publishAll()
                        if (res is LiteKeyResult.CommitText) sendAndRecordText(sink, res.text)
                    } else if (eng == null || eng.snapshot.mode == LiteSchemaMode.ENGLISH) {
                        handleEnglishBoundaryChar(sink = sink, delimiter = ' ')
                    } else {
                        sendAndRecordText(sink, " ")
                    }
                }
            }
            action == "BACKSPACE" -> {
                val eng = inputEngineProvider()
                if (!isCtrl && !isAlt && !isSuper && eng != null && eng.onBackspace()) {
                    consumeOneShotModifiers()
                    publishAll()
                } else if (!isCtrl && !isAlt && !isSuper && (eng == null || eng.snapshot.mode == LiteSchemaMode.ENGLISH)) {
                    handleEnglishBackspaceAction(sink = sink, isShift = isShift)
                } else {
                    if (isCtrl || isAlt || isSuper) {
                        eng?.clearPreEdit()
                        clearAsciiTokenBypassInternal()
                        markLineTrackerOpaque(sink)
                    } else {
                        if (asciiTokenBypassCharCount > 0) {
                            val nextCount = (asciiTokenBypassCharCount - 1).coerceAtLeast(0)
                            if (nextCount == 0) {
                                clearAsciiTokenBypassInternal()
                            } else {
                                asciiTokenBypassCharCount = nextCount
                            }
                        }
                        recordLineTrackerBackspace(sink)
                    }
                    resetEnglishAssistState()
                    sink.sendBytes(
                        sink.emulator.encodeSpecialKey(
                            key = SpecialKey.BACKSPACE,
                            shift = isShift,
                            alt = isAlt,
                            ctrl = isCtrl,
                            superMod = isSuper
                        )
                    )
                    consumeOneShotModifiers()
                }
            }
            action == "ENTER" -> {
                clearAsciiTokenBypassInternal()
                clearRemotePasswordPromptTaint()
                resetEnglishAssistState()
                val eng = inputEngineProvider()
                if (!isCtrl && !isAlt && !isShift && !isSuper && eng != null && eng.snapshot.hasPreEdit) {
                    val res = eng.onEnter()
                    publishAll()
                    if (res is LiteKeyResult.CommitText) sendAndRecordText(sink, res.text)
                } else {
                    if (eng != null && eng.snapshot.hasPreEdit) {
                        commitAllPrimaryCandidates(eng, sink)
                    }
                    sink.sendBytes(
                        sink.emulator.encodeSpecialKey(
                            key = SpecialKey.ENTER,
                            shift = isShift,
                            alt = isAlt,
                            ctrl = isCtrl,
                            superMod = isSuper
                        )
                    )
                    resetLineTrackerToStart(sink)
                    consumeOneShotModifiers()
                }
            }
            action == "SOFT_NEWLINE" -> {
                clearAsciiTokenBypassInternal()
                clearRemotePasswordPromptTaint()
                resetEnglishAssistState()
                val eng = inputEngineProvider()
                if (eng != null && eng.snapshot.hasPreEdit) {
                    commitAllPrimaryCandidates(eng, sink)
                }
                val newlineBytes = when {
                    isSuper -> sink.emulator.encodeCsiUCodePoint(
                        codePoint = 13,
                        shift = isShift,
                        alt = isAlt,
                        ctrl = isCtrl,
                        superMod = true
                    )
                    isAlt && !isCtrl && !isShift -> "\u001B\r".toByteArray(Charsets.US_ASCII)
                    else -> byteArrayOf(
                        0x0A
                    ) // Ctrl+J (LF): universal soft newline across Claude Code, Codex, agy, shells
                }
                sink.sendBytes(newlineBytes)
                resetLineTrackerToStart(sink)
                consumeOneShotModifiers()
            }
            action.startsWith("CTRL_CHAR:") -> {
                val ch = action.removePrefix("CTRL_CHAR:").firstOrNull()?.lowercaseChar() ?: return
                if (ch == 'c' || ch == 'd') {
                    clearRemotePasswordPromptTaint()
                }
                switchImeToEnglishAndClearPreEdit()
                val ctrlByte = (ch.code and 0x1F).toByte()
                sink.sendBytes(byteArrayOf(ctrlByte))
                if (ch == 'c' || ch == 'u' || ch == 'j' || ch == 'm') {
                    resetLineTrackerToStart(sink)
                } else {
                    markLineTrackerOpaque(sink)
                }
                consumeOneShotModifiers()
            }
            action.startsWith("TEXT:") -> {
                val payload = action.removePrefix("TEXT:")
                clearAsciiTokenBypassInternal()
                resetEnglishAssistState()
                val eng = inputEngineProvider()
                if (eng != null && eng.snapshot.hasPreEdit) {
                    commitAllPrimaryCandidates(eng, sink)
                }
                sendAndRecordText(sink, payload)
                consumeOneShotModifiers()
            }
            action.startsWith("SPECIAL:") -> {
                val keyName = action.removePrefix("SPECIAL:")
                val special = runCatching { SpecialKey.valueOf(keyName) }.getOrNull() ?: return
                if (special == SpecialKey.PAGE_UP || special == SpecialKey.PAGE_DOWN) {
                    dispatchPageTurnKey(
                        sink = sink,
                        isPageUp = special == SpecialKey.PAGE_UP,
                        isShift = isShift,
                        isAlt = isAlt,
                        isCtrl = isCtrl,
                        isSuper = isSuper
                    )
                    return
                }
                val eng = inputEngineProvider()
                val hadPreEdit = eng?.snapshot?.hasPreEdit == true

                if (!isCtrl && !isAlt && !isSuper && !isShift && hadPreEdit) {
                    when (special) {
                        SpecialKey.LEFT -> {
                            eng!!.moveCandidateHighlightHorizontal(forward = false)
                            publishAll()
                            return
                        }
                        SpecialKey.RIGHT -> {
                            eng!!.moveCandidateHighlightHorizontal(forward = true)
                            publishAll()
                            return
                        }
                        SpecialKey.UP -> {
                            val engRef = eng!!
                            if (engRef.snapshot.isExpandedWindow) {
                                engRef.prevCandidatePage()
                            } else {
                                engRef.moveCandidateHighlightVertical(down = false)
                            }
                            publishAll()
                            return
                        }
                        SpecialKey.DOWN -> {
                            val engRef = eng!!
                            if (engRef.snapshot.isExpandedWindow) {
                                engRef.nextCandidatePage()
                            } else {
                                engRef.moveCandidateHighlightVertical(down = true)
                            }
                            publishAll()
                            return
                        }
                        SpecialKey.ESCAPE -> {
                            // Stage 1 ESC guard: cancel active Chinese pre-edit without sending ESC to terminal
                            eng!!.clearPreEdit()
                            clearAsciiTokenBypassInternal()
                            publishAll()
                            return
                        }
                        else -> {}
                    }
                }

                clearAsciiTokenBypassInternal()
                resetEnglishAssistState()
                if ((special == SpecialKey.ESCAPE || isFunctionKey(special)) && !hadPreEdit) {
                    switchImeToEnglishAndClearPreEdit()
                } else {
                    eng?.clearPreEdit()
                }
                val bytes = sink.emulator.encodeSpecialKey(
                    key = special,
                    shift = isShift,
                    alt = isAlt,
                    ctrl = isCtrl,
                    superMod = isSuper
                )
                sink.sendBytes(bytes)
                markLineTrackerOpaque(sink)
                consumeOneShotModifiers()
            }
            action.startsWith("RAW:") -> {
                val rawStr = action.removePrefix("RAW:")
                if (rawStr.isEmpty()) return
                if (rawStr.length == 1) {
                    val ch = rawStr[0]
                    val eng = inputEngineProvider()
                    if (!isCtrl && !isAlt && !isSuper &&
                        eng != null &&
                        ch in '0'..'9' &&
                        (eng.snapshot.mode == LiteSchemaMode.T9_PINYIN || (fromSwipeReplace && eng.snapshot.hasPreEdit))
                    ) {
                        // In T9 mode (or literal RAW:0..9 upward flick during Chinese pre-edit), emit literal ASCII digits
                        val outCh = if (isShift && !fromSwipeReplace) shiftUsKey(ch) else ch
                        clearAsciiTokenBypassInternal()
                        if (eng.snapshot.hasPreEdit) {
                            commitAllPrimaryCandidates(eng, sink)
                        }
                        sendAndRecordText(sink, outCh.toString())
                        if (!fromSwipeReplace) {
                            lastKeyDownTerminalCodePoints = 1
                        }
                        consumeOneShotModifiers()
                    } else {
                        dispatchSingleChar(
                            sink = sink,
                            baseCh = ch,
                            isCtrl = isCtrl,
                            isAlt = isAlt,
                            isShift = isShift,
                            isSuper = isSuper,
                            fromSwipeReplace = fromSwipeReplace
                        )
                    }
                } else {
                    clearAsciiTokenBypassInternal()
                    resetEnglishAssistState()
                    val eng = inputEngineProvider()
                    if (fromSwipeReplace && !isCtrl && !isAlt && !isSuper && eng != null && eng.snapshot.hasPreEdit) {
                        commitAllPrimaryCandidates(eng, sink)
                    } else {
                        eng?.clearPreEdit()
                    }
                    sendAndRecordText(sink, rawStr)
                    if (!fromSwipeReplace) {
                        lastKeyDownTerminalCodePoints = rawStr.codePointCount(0, rawStr.length)
                    }
                    consumeOneShotModifiers()
                }
            }
            action.startsWith("T9_DIGIT:") -> {
                val baseCh = action.removePrefix("T9_DIGIT:").firstOrNull() ?: return
                dispatchSingleChar(
                    sink = sink,
                    baseCh = baseCh,
                    isCtrl = isCtrl,
                    isAlt = isAlt,
                    isShift = if (isCtrl || isAlt || isSuper) isShift else false,
                    isSuper = isSuper,
                    fromSwipeReplace = fromSwipeReplace
                )
            }
            action.startsWith("CHAR:") -> {
                val baseCh = action.removePrefix("CHAR:").firstOrNull() ?: return
                dispatchSingleChar(
                    sink = sink,
                    baseCh = baseCh,
                    isCtrl = isCtrl,
                    isAlt = isAlt,
                    isShift = isShift,
                    isSuper = isSuper,
                    fromSwipeReplace = fromSwipeReplace
                )
            }
            action == "T9_KEY_1" -> {
                if (isCtrl || isAlt || isSuper) {
                    clearAsciiTokenBypassInternal()
                    inputEngineProvider()?.clearPreEdit()
                    val effective = if (isShift && !fromSwipeReplace) shiftUsKey('1') else '1'
                    dispatchModifiedChar(
                        sink = sink,
                        baseCh = '1',
                        effectiveCh = effective,
                        isShift = isShift && !fromSwipeReplace,
                        isAlt = isAlt,
                        isCtrl = isCtrl,
                        isSuper = isSuper
                    )
                    consumeOneShotModifiers()
                } else {
                    val eng = inputEngineProvider()
                    if (eng != null && eng.snapshot.hasPreEdit) {
                        consumeOneShotModifiers()
                        eng.onCharacter('\'')
                        publishAll()
                    } else {
                        dispatchSingleChar(
                            sink = sink,
                            baseCh = '/',
                            isCtrl = false,
                            isAlt = false,
                            isShift = false,
                            isSuper = false,
                            fromSwipeReplace = fromSwipeReplace
                        )
                    }
                }
            }
            action.startsWith("T9_LITERAL:") -> {
                val literal = action.removePrefix("T9_LITERAL:")
                if (literal.isEmpty()) return
                if ((isCtrl || isAlt || isSuper) && literal.length == 1) {
                    val ch = literal[0]
                    val effective = if (isShift && !fromSwipeReplace) shiftUsKey(ch) else ch
                    clearAsciiTokenBypassInternal()
                    resetEnglishAssistState()
                    inputEngineProvider()?.clearPreEdit()
                    dispatchModifiedChar(
                        sink = sink,
                        baseCh = ch,
                        effectiveCh = effective,
                        isShift = isShift && !fromSwipeReplace,
                        isAlt = isAlt,
                        isCtrl = isCtrl,
                        isSuper = isSuper
                    )
                    consumeOneShotModifiers()
                } else {
                    clearAsciiTokenBypassInternal()
                    val eng = inputEngineProvider()
                    if (literal.length == 1 && (eng == null || eng.snapshot.mode == LiteSchemaMode.ENGLISH)) {
                        consumeOneShotModifiers()
                        handleEnglishSingleChar(sink, literal[0], fromSwipeReplace)
                    } else {
                        resetEnglishAssistState()
                        if (eng != null && eng.snapshot.hasPreEdit) {
                            commitAllPrimaryCandidates(eng, sink)
                        }
                        sendAndRecordText(sink, literal)
                        if (!fromSwipeReplace) {
                            lastKeyDownTerminalCodePoints = literal.codePointCount(0, literal.length)
                        }
                        consumeOneShotModifiers()
                    }
                }
            }
            action.startsWith("ASCII_SYMBOL:") -> {
                val symStr = action.removePrefix("ASCII_SYMBOL:")
                if (symStr.isEmpty()) return
                if ((isCtrl || isAlt || isSuper) && symStr.length == 1) {
                    val ch = symStr[0]
                    val effective = if (isShift && !fromSwipeReplace) shiftUsKey(ch) else ch
                    clearAsciiTokenBypassInternal()
                    resetEnglishAssistState()
                    inputEngineProvider()?.clearPreEdit()
                    dispatchModifiedChar(
                        sink = sink,
                        baseCh = ch,
                        effectiveCh = effective,
                        isShift = isShift && !fromSwipeReplace,
                        isAlt = isAlt,
                        isCtrl = isCtrl,
                        isSuper = isSuper
                    )
                    consumeOneShotModifiers()
                } else {
                    val eng = inputEngineProvider()
                    val hadPreEdit = eng?.snapshot?.hasPreEdit == true
                    val atLineStart = !hadPreEdit && lineVisibleCharCount == 0
                    val afterWhitespace = !hadPreEdit && lastEmittedWasWhitespace
                    if (!hadPreEdit && symStr.length == 1 && (eng == null || eng.snapshot.mode == LiteSchemaMode.ENGLISH)) {
                        clearAsciiTokenBypassInternal()
                        consumeOneShotModifiers()
                        handleEnglishSingleChar(sink, symStr[0], fromSwipeReplace)
                    } else {
                        resetEnglishAssistState()
                        if (hadPreEdit) {
                            clearAsciiTokenBypassInternal()
                            commitAllPrimaryCandidates(eng, sink)
                        }
                        sendAndRecordText(sink, symStr)
                        if (!fromSwipeReplace) {
                            lastKeyDownTerminalCodePoints = symStr.codePointCount(0, symStr.length)
                        }
                        val ch = symStr.singleOrNull()
                        if (ch != null) {
                            updateAsciiTokenBypassAfterLiteral(
                                sink = sink,
                                eng = eng,
                                ch = ch,
                                hadPreEdit = hadPreEdit,
                                atLineStart = atLineStart,
                                afterWhitespace = afterWhitespace
                            )
                        } else {
                            clearAsciiTokenBypassInternal()
                        }
                        consumeOneShotModifiers()
                    }
                }
            }
            action.startsWith("ASCII_LITERAL:") -> {
                val lit = action.removePrefix("ASCII_LITERAL:")
                val baseCh = lit.firstOrNull() ?: return
                dispatchAsciiLiteralFlick(
                    sink = sink,
                    baseCh = baseCh,
                    isCtrl = isCtrl,
                    isAlt = isAlt,
                    isShift = isShift,
                    isSuper = isSuper
                )
            }
            action.startsWith("T9_PUNCT:") -> {
                val punctCh = action.removePrefix("T9_PUNCT:").firstOrNull() ?: return
                dispatchSingleChar(
                    sink = sink,
                    baseCh = punctCh,
                    isCtrl = isCtrl,
                    isAlt = isAlt,
                    isShift = isShift,
                    isSuper = isSuper,
                    fromSwipeReplace = fromSwipeReplace
                )
            }
        }
    }

    @Suppress("LongParameterList")
    private fun dispatchAsciiLiteralFlick(
        sink: DeckTerminalSink,
        baseCh: Char,
        isCtrl: Boolean,
        isAlt: Boolean,
        isShift: Boolean,
        isSuper: Boolean
    ) {
        if (isCtrl || isAlt || isSuper) {
            clearAsciiTokenBypassInternal()
            resetEnglishAssistState()
            inputEngineProvider()?.clearPreEdit()
            val effective = if (isShift) shiftUsKey(baseCh) else baseCh
            dispatchModifiedChar(
                sink = sink,
                baseCh = baseCh,
                effectiveCh = effective,
                isShift = isShift,
                isAlt = isAlt,
                isCtrl = isCtrl,
                isSuper = isSuper
            )
            consumeOneShotModifiers()
            return
        }
        val outCh = if (isShift) baseCh.uppercaseChar() else baseCh.lowercaseChar()
        clearAsciiTokenBypassInternal()
        resetEnglishAssistState()
        val eng = inputEngineProvider()
        if (eng != null && eng.snapshot.hasPreEdit) {
            commitAllPrimaryCandidates(eng, sink)
        }
        sendAndRecordText(sink, outCh.toString())
        consumeOneShotModifiers()
        publishAll()
    }

    private fun commitAllPrimaryCandidates(eng: LiteLocalEngine, sink: DeckTerminalSink) {
        val committed = StringBuilder()
        var guard = 0
        while (eng.snapshot.hasPreEdit && guard++ < 16) {
            val res = eng.selectCandidate(eng.snapshot.highlightedIndex) ?: eng.selectCandidate(0)
            if (res is LiteKeyResult.CommitText) {
                committed.append(res.text)
            } else {
                val fallback = eng.onEnter()
                if (fallback is LiteKeyResult.CommitText) {
                    committed.append(fallback.text)
                }
                eng.clearPreEdit()
                break
            }
        }
        publishAll()
        if (committed.isNotEmpty()) {
            sendAndRecordText(sink, committed.toString())
        }
    }

    private fun dispatchSingleChar(
        sink: DeckTerminalSink,
        baseCh: Char,
        isCtrl: Boolean,
        isAlt: Boolean,
        isShift: Boolean,
        isSuper: Boolean,
        fromSwipeReplace: Boolean
    ) {
        val effectiveChar = if (isShift && !fromSwipeReplace) shiftUsKey(baseCh) else baseCh
        if (isCtrl || isAlt || isSuper) {
            clearAsciiTokenBypassInternal()
            resetEnglishAssistState()
            inputEngineProvider()?.clearPreEdit()
            dispatchModifiedChar(
                sink = sink,
                baseCh = baseCh,
                effectiveCh = effectiveChar,
                isShift = isShift && !fromSwipeReplace,
                isAlt = isAlt,
                isCtrl = isCtrl,
                isSuper = isSuper
            )
            consumeOneShotModifiers()
            return
        }

        consumeOneShotModifiers()

        val eng = inputEngineProvider()
        if (eng == null || eng.snapshot.mode == LiteSchemaMode.ENGLISH) {
            handleEnglishSingleChar(sink = sink, effectiveChar = effectiveChar, fromSwipeReplace = fromSwipeReplace)
            return
        }

        // Smart Agent `/command` & `@file` ASCII pass-through while in Chinese mode
        if (asciiTokenBypassCharCount > 0 && !eng.snapshot.hasPreEdit) {
            if (isAsciiTokenContinuationChar(effectiveChar)) {
                val outText = effectiveChar.toString()
                sendAndRecordText(sink, outText)
                asciiTokenBypassCharCount++
                asciiTokenBypassEmulator = sink.emulator
                if (!fromSwipeReplace) {
                    lastKeyDownTerminalCodePoints = outText.codePointCount(0, outText.length)
                }
                publishAll()
                return
            } else {
                clearAsciiTokenBypassInternal()
            }
        }

        val initialSnapshot = eng.snapshot
        val hadPreEdit = initialSnapshot.hasPreEdit
        val atLineStart = !hadPreEdit && lineVisibleCharCount == 0
        val afterWhitespace = !hadPreEdit && lastEmittedWasWhitespace

        // Explicit upward flick onto '-' / '=', or '\'' in T9 mode, while pre-edit is active commits
        // the highlighted candidate first and emits the literal symbol; in Quanpin/Shuangpin,
        // H upward flick '\'' acts as a manual syllable separator inside pre-edit.
        if (fromSwipeReplace &&
            eng.snapshot.hasPreEdit &&
            (effectiveChar == '-' || effectiveChar == '=' || (effectiveChar == '\'' && eng.snapshot.mode == LiteSchemaMode.T9_PINYIN))
        ) {
            commitAllPrimaryCandidates(eng, sink)
        }

        val prevSnapshot = eng.snapshot
        val digitSlot = when (effectiveChar) {
            in '1'..'9' -> effectiveChar - '1'
            '0' -> 9
            else -> -1
        }
        val selectedCandidateByDigit = hadPreEdit &&
            prevSnapshot.mode != LiteSchemaMode.T9_PINYIN &&
            digitSlot >= 0 &&
            (prevSnapshot.pageStartIndex + digitSlot) < prevSnapshot.candidates.size

        val res = eng.onCharacter(effectiveChar)
        when (res) {
            LiteKeyResult.Consumed -> {
                if (!fromSwipeReplace) {
                    val nextSnapshot = eng.snapshot
                    lastKeyDownPrevHadPreEdit = hadPreEdit
                    lastKeyDownPrevHighlightedIndex = prevSnapshot.highlightedIndex
                    if (nextSnapshot.rawBuffer.length > prevSnapshot.rawBuffer.length) {
                        lastKeyDownWentToPreEdit = true
                    } else if (hadPreEdit) {
                        lastKeyDownPreEditNoAppend = true
                        if ((effectiveChar == '-' || effectiveChar == '=') &&
                            (
                                nextSnapshot.candidatePage != prevSnapshot.candidatePage ||
                                    nextSnapshot.candidateSubPage != prevSnapshot.candidateSubPage
                                )
                        ) {
                            lastKeyDownFlippedPageChar = effectiveChar
                        }
                    }
                }
            }
            is LiteKeyResult.CommitText -> {
                sendAndRecordText(sink, res.text)
                if (!fromSwipeReplace) {
                    if (selectedCandidateByDigit) {
                        lastKeyDownConsumedCandidatePick = true
                        lastKeyDownTerminalCodePoints = 0
                    } else if (!hadPreEdit) {
                        lastKeyDownTerminalCodePoints = res.text.codePointCount(0, res.text.length)
                    } else {
                        lastKeyDownTerminalCodePoints = 1
                    }
                }
            }
            is LiteKeyResult.PassThrough -> {
                sendAndRecordText(sink, res.text)
                if (!fromSwipeReplace && !hadPreEdit) {
                    lastKeyDownTerminalCodePoints = res.text.codePointCount(0, res.text.length)
                }
            }
        }
        updateAsciiTokenBypassAfterLiteral(
            sink = sink,
            eng = eng,
            ch = effectiveChar,
            hadPreEdit = hadPreEdit,
            atLineStart = atLineStart,
            afterWhitespace = afterWhitespace
        )
        publishAll()
    }

    private fun dispatchModifiedChar(
        sink: DeckTerminalSink,
        baseCh: Char,
        effectiveCh: Char,
        isShift: Boolean,
        isAlt: Boolean,
        isCtrl: Boolean,
        isSuper: Boolean
    ) {
        if (isSuper) {
            val lower = baseCh.lowercaseChar()
            if (!isCtrl && !isAlt && lower == 'v') {
                onPasteClipboard()
                return
            }
            if (!isCtrl && !isAlt && lower == 'k') {
                sink.clearScreenAndScrollback()
                resetLineTrackerToStart(sink)
                return
            }
            sink.sendBytes(
                sink.emulator.encodeCsiUCodePoint(
                    codePoint = lower.code,
                    shift = isShift,
                    alt = isAlt,
                    ctrl = isCtrl,
                    superMod = true
                )
            )
            markLineTrackerOpaque(sink)
            return
        }

        if (isShift || isCtrl || isAlt) {
            val normalizedBase = if (isShift) {
                TerminalSinkKeyEncoder.unshiftedAsciiBase(baseCh)
            } else {
                baseCh.lowercaseChar()
            }
            val shiftedCodePoint = if (isShift) effectiveCh.code else null
            val encoded = sink.emulator.encodeModifiedPrintableKey(
                baseCodePoint = normalizedBase.code,
                shiftedCodePoint = shiftedCodePoint,
                modifiers = TerminalKeyModifiers(shift = isShift, alt = isAlt, ctrl = isCtrl)
            )
            if (encoded != null) {
                sink.sendBytes(encoded)
                if (isCtrl || isAlt) {
                    updateLineTrackerForChord(sink, effectiveCh, isCtrl = isCtrl, isAlt = isAlt)
                } else {
                    recordLineTrackerText(sink, effectiveCh.toString())
                }
                return
            }
        }

        if (isCtrl) {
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
            if (ctrlByte != null) {
                val raw = byteArrayOf(ctrlByte)
                sink.sendBytes(if (isAlt) byteArrayOf(0x1B) + raw else raw)
            } else {
                sink.sendBytes(
                    sink.emulator.encodeCsiUCodePoint(
                        codePoint = baseCh.lowercaseChar().code,
                        shift = isShift,
                        alt = isAlt,
                        ctrl = true,
                        superMod = false
                    )
                )
            }
            updateLineTrackerForChord(sink, effectiveCh, isCtrl = true, isAlt = isAlt)
            return
        }

        val payload = effectiveCh.toString().toByteArray(Charsets.UTF_8)
        if (isAlt) {
            sink.sendBytes(byteArrayOf(0x1B) + payload)
            markLineTrackerOpaque(sink)
        } else {
            sink.sendBytes(payload)
            recordLineTrackerText(sink, effectiveCh.toString())
        }
    }

    private fun updateLineTrackerForChord(sink: DeckTerminalSink, effectiveCh: Char, isCtrl: Boolean, isAlt: Boolean) {
        val resetsLine = isCtrl && !isAlt && effectiveCh.lowercaseChar() in CTRL_LINE_RESET_CHARS
        if (resetsLine) {
            resetLineTrackerToStart(sink)
        } else {
            markLineTrackerOpaque(sink)
        }
    }

    private fun shiftUsKey(ch: Char): Char = when (ch) {
        in 'a'..'z' -> ch.uppercaseChar()
        '1' -> '!'
        '2' -> '@'
        '3' -> '#'
        '4' -> '$'
        '5' -> '%'
        '6' -> '^'
        '7' -> '&'
        '8' -> '*'
        '9' -> '('
        '0' -> ')'
        '-' -> '_'
        '=' -> '+'
        '[' -> '{'
        ']' -> '}'
        '\\' -> '|'
        ';' -> ':'
        ':' -> ';'
        '\'' -> '"'
        ',' -> '<'
        '.' -> '>'
        '/' -> '?'
        '`' -> '~'
        else -> ch
    }

    private fun dispatchPageTurnKey(
        sink: DeckTerminalSink,
        isPageUp: Boolean,
        isShift: Boolean,
        isAlt: Boolean,
        isCtrl: Boolean,
        isSuper: Boolean
    ) {
        val hasModifier = isShift || isAlt || isCtrl || isSuper
        val eng = inputEngineProvider()
        if (!hasModifier && eng?.snapshot?.hasPreEdit == true) {
            if (isPageUp) {
                eng.prevCandidatePage()
            } else {
                eng.nextCandidatePage()
            }
            publishAll()
            return
        }
        if (!hasModifier && !sink.emulator.isTuiModeActive) {
            clearAsciiTokenBypassInternal()
            resetEnglishAssistState()
            publishAll()
            val pageLines = (sink.emulator.rows - 2).coerceAtLeast(1)
            sink.emulator.scrollBy(if (isPageUp) pageLines else -pageLines)
            return
        }
        sink.emulator.scrollToBottom()
        clearAsciiTokenBypassInternal()
        resetEnglishAssistState()
        eng?.clearPreEdit()
        val special = if (isPageUp) SpecialKey.PAGE_UP else SpecialKey.PAGE_DOWN
        sink.sendBytes(
            sink.emulator.encodeSpecialKey(
                key = special,
                shift = isShift,
                alt = isAlt,
                ctrl = isCtrl,
                superMod = isSuper
            )
        )
        markLineTrackerOpaque(sink)
        if (hasModifier) {
            consumeOneShotModifiers()
        } else {
            publishAll()
        }
    }

    private fun isFunctionKey(special: SpecialKey): Boolean = when (special) {
        SpecialKey.F1, SpecialKey.F2, SpecialKey.F3, SpecialKey.F4,
        SpecialKey.F5, SpecialKey.F6, SpecialKey.F7, SpecialKey.F8,
        SpecialKey.F9, SpecialKey.F10, SpecialKey.F11, SpecialKey.F12 -> true
        else -> false
    }

    private fun isAsciiTokenContinuationChar(ch: Char): Boolean = ch in 'a'..'z' ||
        ch in 'A'..'Z' ||
        ch in '0'..'9' ||
        ch == '/' ||
        ch == '@' ||
        ch == '.' ||
        ch == '_' ||
        ch == '-' ||
        ch == '~' ||
        ch == ':'

    private fun consumeOneShotModifiers() {
        shiftLatched = false
        ctrlLatched = false
        altLatched = false
        superLatched = false
        publishAll()
    }

    private fun publishAll() {
        val currentSink = activeSinkProvider()
        ensureAsciiBypassMatchesSink(currentSink)
        ensureLineTrackerMatchesSink(currentSink)
        ensureEnglishSessionMatchesSink(currentSink)
        val snap = inputEngineProvider()?.snapshot ?: LiteEngineSnapshot()
        val isOneHandedT9Active = oneHandedT9EligibleProvider() && snap.mode == LiteSchemaMode.T9_PINYIN
        if (lastObservedImeMode != null && lastObservedImeMode != snap.mode && snap.mode != LiteSchemaMode.ENGLISH) {
            clearModifiersAndSubPanelInternal()
            if (snap.mode == LiteSchemaMode.T9_PINYIN) {
                fnToggled = false
            }
        }
        if (isOneHandedT9Active && !lastOneHandedT9Active) {
            fnToggled = false
            clearModifiersAndSubPanelInternal()
        }
        lastObservedImeMode = snap.mode
        lastOneHandedT9Active = isOneHandedT9Active
        if (snap.mode != LiteSchemaMode.ENGLISH) {
            resetEnglishAssistState()
        }
        if (!oneHandedT9EligibleProvider() || snap.mode != LiteSchemaMode.T9_PINYIN || fnToggled) {
            activeT9SubPanel = T9SubPanel.NONE
        }
        val scheme = preferredChineseSchemeProvider()
        val variantSuffix = if (snap.variant == ChineseVariant.TRADITIONAL) "·繁" else ""
        val badge = when {
            snap.mode != LiteSchemaMode.ENGLISH && asciiTokenBypassCharCount > 0 && !snap.hasPreEdit -> "/@"
            snap.mode == LiteSchemaMode.T9_PINYIN -> "九宫$variantSuffix"
            snap.mode == LiteSchemaMode.XIAOHE_SHUANGPIN -> "小鶴$variantSuffix"
            snap.mode == LiteSchemaMode.QUANPIN -> "全拼$variantSuffix"
            scheme == LiteSchemaMode.T9_PINYIN -> "九宫$variantSuffix"
            scheme == LiteSchemaMode.XIAOHE_SHUANGPIN -> "小鶴$variantSuffix"
            else -> "全拼$variantSuffix"
        }
        val mods = ModifierIndicatorState(
            fnActive = fnToggled,
            fnLocked = fnToggled,
            shiftActive = shiftLatched || shiftLocked,
            shiftLocked = shiftLocked,
            ctrlActive = ctrlLatched || ctrlLocked || hardwareCtrlHeld,
            ctrlLocked = ctrlLocked,
            altActive = altLatched || altLocked,
            altLocked = altLocked,
            superActive = superLatched || superLocked,
            superLocked = superLocked,
            isChineseMode = snap.mode != LiteSchemaMode.ENGLISH,
            chineseBadge = badge,
            asciiBypassActive = snap.mode != LiteSchemaMode.ENGLISH && asciiTokenBypassCharCount > 0,
            hasChinesePreEdit = snap.mode != LiteSchemaMode.ENGLISH && snap.hasPreEdit,
            t9SubPanel = activeT9SubPanel,
            t9SymbolCategory = activeT9SymbolCategory,
            isTraditionalChinese = snap.variant == ChineseVariant.TRADITIONAL
        )
        onStatePublished(snap, mods)
    }

    private data class SwipeRollbackOutcome(
        val remainingCodePoints: Int,
        val rolledBackStreak: Boolean
    )

    private fun rollbackTerminalKeyDownForSwipeUp(curSink: DeckTerminalSink): SwipeRollbackOutcome {
        reconcilePendingRemoteEcho(curSink)
        val boundaryUndo = lastKeyDownAutoCorrection
        if (boundaryUndo != null) {
            return SwipeRollbackOutcome(
                remainingCodePoints = rollbackBoundaryAutoCorrectForSwipeUp(curSink, boundaryUndo),
                rolledBackStreak = false
            )
        }
        val emu = curSink.emulator
        val verBefore = emu.renderVersion.value
        val tailBefore = emu.textBeforeCursorOnCurrentLine(
            maxColumns = ECHO_ANCHOR_TAIL_LEN + 16,
            includeWrappedLines = true
        )
        val replacedCodePoints = lastKeyDownTerminalCodePoints
        val bksp = emu.encodeSpecialKey(SpecialKey.BACKSPACE)
        repeat(replacedCodePoints) {
            curSink.sendBytes(bksp)
        }
        val poppedPending = popTrailingPendingRemoteEcho(emu, replacedCodePoints)
        val remaining = (replacedCodePoints - poppedPending).coerceAtLeast(0)
        val rolledBackStreak = if (remaining > 0) rollbackStreakLetterIfRecorded() else false
        if (remaining > 0 && emu.renderVersion.value == verBefore) {
            pendingSwipeReplaceBaselineTail = dropLastCodePoints(tailBefore, remaining).takeLast(ECHO_ANCHOR_TAIL_LEN)
            pendingSwipeReplaceBaselineEmulator = emu
        }
        return SwipeRollbackOutcome(remainingCodePoints = remaining, rolledBackStreak = rolledBackStreak)
    }

    private fun rollbackBoundaryAutoCorrectForSwipeUp(
        curSink: DeckTerminalSink,
        boundaryUndo: AutoCorrectionRecord
    ): Int {
        val emu = curSink.emulator
        val verBefore = emu.renderVersion.value
        val tailBefore = emu.textBeforeCursorOnCurrentLine(
            maxColumns = ECHO_ANCHOR_TAIL_LEN + 32,
            includeWrappedLines = true
        )
        val trailing = if (boundaryUndo.trailingChar == '\u0000') "" else boundaryUndo.trailingChar.toString()
        val correctedWithTrailing = boundaryUndo.correctedWord + trailing
        val deleteCount = correctedWithTrailing.codePointCount(0, correctedWithTrailing.length)
        val bksp = emu.encodeSpecialKey(SpecialKey.BACKSPACE)
        repeat(deleteCount) {
            curSink.sendBytes(bksp)
        }
        clearPendingRemoteEcho()
        curSink.sendText(boundaryUndo.originalWord)
        englishTracker.restoreBeforeBoundaryAutoCorrect(boundaryUndo)
        val prefix = if (tailBefore.endsWith(correctedWithTrailing)) {
            tailBefore.removeSuffix(correctedWithTrailing)
        } else {
            tailBefore
        }
        val expectedRestoredTail = (prefix + boundaryUndo.originalWord).takeLast(ECHO_ANCHOR_TAIL_LEN)
        if (!didEchoTextSync(emu = emu, verBefore = verBefore, expectedTail = expectedRestoredTail)) {
            pendingSwipeReplaceBaselineTail = expectedRestoredTail
            pendingSwipeReplaceBaselineEmulator = emu
        }
        return 0
    }

    private fun handleEnglishSingleChar(sink: DeckTerminalSink, effectiveChar: Char, fromSwipeReplace: Boolean) {
        val outText = effectiveChar.toString()
        if (isEnglishHiddenPromptActive(sink)) {
            resetEnglishAssistState()
            sendAndRecordText(sink, outText)
            if (!fromSwipeReplace) {
                lastKeyDownTerminalCodePoints = outText.codePointCount(0, outText.length)
            }
            return
        }

        reconcilePendingRemoteEcho(sink)
        val isStreakLetter = englishStreakTracker.isAsciiLetter(effectiveChar)
        if (!isStreakLetter) {
            invalidatePendingStreakEntries()
            englishStreakTracker.clear()
            englishBubbleKeycapPreview = ""
        } else if (!fromSwipeReplace && englishKeyBubbleEnabledProvider()) {
            lastKeyDownAppendedStreakLetter = true
        }
        val isTui = isEnglishTuiActive(sink)
        val swipeReplaceCp = if (fromSwipeReplace) pendingSwipeReplaceCodePoints else 0
        if (fromSwipeReplace) {
            pendingSwipeReplaceCodePoints = 0
            dispatchEnglishCharWithEchoCheck(
                sink = sink,
                ch = effectiveChar,
                isTui = isTui,
                swipeReplaceCp = swipeReplaceCp
            )
            return
        }

        if (effectiveChar in ENGLISH_PUNCTUATION_DELIMITERS) {
            handleEnglishBoundaryChar(
                sink = sink,
                delimiter = effectiveChar,
                recordKeyDownUndo = true
            )
            lastKeyDownTerminalCodePoints = outText.codePointCount(0, outText.length)
            return
        }

        dispatchEnglishCharWithEchoCheck(
            sink = sink,
            ch = effectiveChar,
            isTui = isTui,
            swipeReplaceCp = 0
        )
        lastKeyDownTerminalCodePoints = outText.codePointCount(0, outText.length)
    }

    private fun handleEnglishBoundaryChar(sink: DeckTerminalSink, delimiter: Char, recordKeyDownUndo: Boolean = false) {
        val isHidden = isEnglishHiddenPromptActive(sink)
        reconcilePendingRemoteEcho(sink)
        val hadPendingUnconfirmed = pendingEchoEntries.isNotEmpty()
        clearPendingRemoteEcho()
        englishStreakTracker.clear()
        englishBubbleKeycapPreview = ""

        val isTui = isEnglishTuiActive(sink)
        val autocorrectEnabled = englishAutocorrectEnabledProvider()
        val currentShadow = englishTracker.shadowWord
        val unverifiedShadow = autocorrectEnabled &&
            !isHidden &&
            !isTui &&
            currentShadow.isNotEmpty() &&
            !englishTracker.isTokenExempt &&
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
        val tailBefore = sink.emulator.textBeforeCursorOnCurrentLine(
            maxColumns = ECHO_ANCHOR_TAIL_LEN,
            includeWrappedLines = true
        )
        dispatchBoundaryWrite(
            sink = sink,
            tailBefore = tailBefore,
            action = action,
            delimiter = delimiter,
            recordKeyDownUndo = recordKeyDownUndo
        )
        publishEnglishBubbleState(sink)
    }

    private fun dispatchBoundaryWrite(
        sink: DeckTerminalSink,
        tailBefore: String,
        action: dev.duoime.engine.lite.AutoCorrectAction?,
        delimiter: Char,
        recordKeyDownUndo: Boolean
    ): String {
        if (action == null) {
            sendAndRecordText(sink, delimiter.toString())
            return tailBefore + delimiter
        }
        if (recordKeyDownUndo) {
            lastKeyDownAutoCorrection = AutoCorrectionRecord(
                originalWord = action.originalWord,
                correctedWord = action.correctedWord,
                trailingChar = action.delimiter
            )
        }
        val prefix = if (tailBefore.endsWith(action.originalWord)) {
            tailBefore.removeSuffix(action.originalWord)
        } else {
            tailBefore
        }
        val bksp = sink.emulator.encodeSpecialKey(SpecialKey.BACKSPACE)
        repeat(action.deleteCodePoints) {
            sink.sendBytes(bksp)
            recordLineTrackerBackspace(sink)
        }
        val replacementText = action.correctedWord + action.delimiter
        sendAndRecordText(sink, replacementText)
        return prefix + replacementText
    }

    private fun handleEnglishBackspaceAction(sink: DeckTerminalSink, isShift: Boolean) {
        val isHidden = isEnglishHiddenPromptActive(sink)
        if (isHidden || !englishKeyBubbleEnabledProvider()) {
            englishStreakTracker.clear()
            englishBubbleKeycapPreview = ""
        }
        reconcilePendingRemoteEcho(sink)
        if (!isHidden && pendingEchoEntries.isNotEmpty() && pendingEchoEmulator === sink.emulator) {
            pendingEchoEntries.removeLast()
            if (pendingEchoEntries.isEmpty()) {
                clearPendingRemoteEcho()
            }
            sendPlainBackspace(sink, isShift)
            consumeOneShotModifiers()
            publishEnglishBubbleState(sink)
            return
        }

        if (!isHidden && englishKeyBubbleEnabledProvider()) {
            val nextStreak = englishStreakTracker.onBackspace(clockMs())
            if (nextStreak != englishBubbleKeycapPreview) {
                englishBubbleKeycapPreview = nextStreak
                if (nextStreak.isNotEmpty()) {
                    englishBubblePreviewSeq++
                }
            }
        }

        val isTui = isEnglishTuiActive(sink)
        val undo = englishTracker.onBackspace(isHiddenPrompt = isHidden, isTuiActive = isTui)
        if (undo != null) {
            val suffix = if (undo.trailingChar == '\u0000') "" else undo.trailingChar.toString()
            val expectedRendered = undo.correctedWord + suffix
            if (isTerminalBufferVerifiedForShadow(sink, expectedRendered)) {
                val bksp = sink.emulator.encodeSpecialKey(SpecialKey.BACKSPACE)
                repeat(undo.deleteCodePoints) {
                    sink.sendBytes(bksp)
                    recordLineTrackerBackspace(sink)
                }
                sendAndRecordText(sink, undo.restoredWord)
                consumeOneShotModifiers()
                publishEnglishBubbleState(sink)
                return
            }
            englishTracker.reset()
        }

        sendPlainBackspace(sink, isShift)
        consumeOneShotModifiers()
        publishEnglishBubbleState(sink)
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

    private fun dispatchEnglishCharWithEchoCheck(
        sink: DeckTerminalSink,
        ch: Char,
        isTui: Boolean,
        swipeReplaceCp: Int
    ) {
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
            else -> emu.textBeforeCursorOnCurrentLine(
                maxColumns = ECHO_ANCHOR_TAIL_LEN,
                includeWrappedLines = true
            )
        }
        val outText = ch.toString()
        sendAndRecordText(sink, outText)
        val echoedSync = !hasActivePending &&
            didEchoTextSync(emu = emu, verBefore = verBefore, expectedTail = baselineTail + outText)
        if (echoedSync) {
            applyConfirmedEnglishChar(
                ch = ch,
                typedAtMs = typedAtMs,
                allowStreak = allowStreak,
                isTui = isTui,
                swipeReplaceCp = swipeReplaceCp
            )
        } else {
            if (swipeReplaceCp > 0) {
                englishTracker.onSwipeUpAdjusted(
                    previousCodePoints = swipeReplaceCp,
                    replacementText = "",
                    isHiddenPrompt = false,
                    isTuiActive = isTui
                )
            }
            enqueuePendingRemoteEcho(
                emu = emu,
                verBefore = verBefore,
                baselineTail = baselineTail,
                ch = ch,
                typedAtMs = typedAtMs
            )
        }
        publishEnglishBubbleState(sink)
    }

    private fun applyConfirmedEnglishChar(
        ch: Char,
        typedAtMs: Long,
        allowStreak: Boolean,
        isTui: Boolean,
        swipeReplaceCp: Int
    ) {
        if (swipeReplaceCp > 0) {
            englishTracker.onSwipeUpAdjusted(
                previousCodePoints = swipeReplaceCp,
                replacementText = ch.toString(),
                isHiddenPrompt = false,
                isTuiActive = isTui
            )
        } else {
            englishTracker.onChar(
                ch = ch,
                isHiddenPrompt = false,
                hasModifier = false,
                isTuiActive = isTui
            )
        }
        if (allowStreak && englishKeyBubbleEnabledProvider() && englishStreakTracker.isAsciiLetter(ch)) {
            englishBubbleKeycapPreview = englishStreakTracker.onLetter(ch, typedAtMs)
            englishBubblePreviewSeq++
        } else {
            englishStreakTracker.clear()
            englishBubbleKeycapPreview = ""
        }
    }

    private fun didEchoTextSync(emu: TerminalEmulator, verBefore: Long, expectedTail: String): Boolean {
        if (emu.renderVersion.value <= verBefore || expectedTail.isEmpty()) return false
        val leftText = emu.textBeforeCursorOnCurrentLine(
            maxColumns = expectedTail.length + ECHO_VERIFY_LOOKBACK_PAD,
            includeWrappedLines = true
        )
        return leftText.endsWith(expectedTail)
    }

    private fun invalidatePendingStreakEntries() {
        for (entry in pendingEchoEntries) {
            entry.allowStreak = false
        }
    }

    private fun enqueuePendingRemoteEcho(
        emu: TerminalEmulator,
        verBefore: Long,
        baselineTail: String,
        ch: Char,
        typedAtMs: Long
    ) {
        val allowStreak = englishKeyBubbleEnabledProvider() && englishStreakTracker.isAsciiLetter(ch)
        if (!allowStreak) {
            invalidatePendingStreakEntries()
        }
        if (pendingEchoEmulator !== emu || pendingEchoEntries.isEmpty()) {
            pendingEchoEmulator = emu
            pendingEchoBaselineRenderVersion = verBefore
            pendingEchoBaselineTail = baselineTail.takeLast(ECHO_ANCHOR_TAIL_LEN)
            pendingEchoEntries.clear()
        }
        if (pendingEchoEntries.size >= MAX_PENDING_ECHO_CHARS) {
            pendingEchoEntries.removeFirst()
        }
        pendingEchoEntries.addLast(PendingEchoEntry(ch = ch, typedAtMs = typedAtMs, allowStreak = allowStreak))
    }

    private fun popTrailingPendingRemoteEcho(emu: TerminalEmulator, maxCount: Int): Int {
        if (pendingEchoEmulator !== emu || pendingEchoEntries.isEmpty() || maxCount <= 0) return 0
        var popped = 0
        while (popped < maxCount && pendingEchoEntries.isNotEmpty()) {
            pendingEchoEntries.removeLast()
            popped++
        }
        if (pendingEchoEntries.isEmpty()) {
            clearPendingRemoteEcho()
        }
        return popped
    }

    private fun reconcilePendingRemoteEcho(sink: DeckTerminalSink?) {
        val emu = sink?.emulator
        if (emu == null || emu !== pendingEchoEmulator) {
            clearPendingRemoteEcho()
            return
        }
        if (pendingEchoEntries.isEmpty()) return
        val currentVer = emu.renderVersion.value
        if (currentVer <= pendingEchoBaselineRenderVersion) return

        val pendingStr = buildString(pendingEchoEntries.size) {
            for (entry in pendingEchoEntries) append(entry.ch)
        }
        val leftText = emu.textBeforeCursorOnCurrentLine(
            maxColumns = pendingEchoBaselineTail.length + pendingStr.length + ECHO_VERIFY_LOOKBACK_PAD,
            includeWrappedLines = true
        )
        val matchedCount = findLongestMatchedEchoCount(leftText, pendingEchoBaselineTail, pendingStr)
        if (matchedCount <= 0) {
            if (leftText.endsWith(pendingEchoBaselineTail)) {
                pendingEchoBaselineRenderVersion = currentVer
            } else {
                clearPendingRemoteEcho()
            }
            return
        }

        val isTui = isEnglishTuiActive(sink)
        val isHidden = isEnglishHiddenPromptActive(sink)
        repeat(matchedCount) {
            val entry = pendingEchoEntries.removeFirst()
            pendingEchoBaselineTail = (pendingEchoBaselineTail + entry.ch).takeLast(ECHO_ANCHOR_TAIL_LEN)
            if (!isHidden) {
                applyConfirmedEnglishChar(
                    ch = entry.ch,
                    typedAtMs = entry.typedAtMs,
                    allowStreak = entry.allowStreak,
                    isTui = isTui,
                    swipeReplaceCp = 0
                )
            }
        }
        pendingEchoBaselineRenderVersion = currentVer
        if (pendingEchoEntries.isEmpty()) {
            clearPendingRemoteEcho()
        }
    }

    private fun findLongestMatchedEchoCount(leftText: String, baselineTail: String, pendingStr: String): Int {
        for (k in pendingStr.length downTo 1) {
            if (leftText.endsWith(baselineTail + pendingStr.substring(0, k))) {
                return k
            }
        }
        return 0
    }

    private fun clearPendingRemoteEcho() {
        pendingEchoEmulator = null
        pendingEchoBaselineRenderVersion = 0L
        pendingEchoBaselineTail = ""
        pendingEchoEntries.clear()
    }

    private fun dropLastCodePoints(text: String, count: Int): String {
        var idx = text.length
        var remaining = count
        while (idx > 0 && remaining > 0) {
            idx = text.offsetByCodePoints(idx, -1)
            remaining--
        }
        return text.substring(0, idx)
    }

    private fun ensureEnglishSessionMatchesSink(sink: DeckTerminalSink?) {
        val emu = sink?.emulator
        if (emu == null) {
            clearRemotePasswordPromptTaint()
            resetEnglishAssistState()
            return
        }
        if (englishSessionEmulator !== emu) {
            englishSessionEmulator = emu
            clearRemotePasswordPromptTaint()
            resetEnglishAssistState()
        }
    }

    private fun clearRemotePasswordPromptTaint() {
        passwordPromptTracker.clear()
    }

    private fun resetEnglishAssistState() {
        clearPendingRemoteEcho()
        englishTracker.reset()
        englishStreakTracker.clear()
        englishBubbleKeycapPreview = ""
        emitEnglishBubbleState(EnglishBubbleUiState())
    }

    private fun isEnglishTuiActive(sink: DeckTerminalSink?): Boolean = sink?.emulator?.isTuiModeActive == true

    private fun isEnglishHiddenPromptActive(sink: DeckTerminalSink?): Boolean = passwordPromptTracker.evaluate(
        emulator = sink?.emulator,
        forceHiddenPrompt = isHiddenPromptActiveProvider()
    )

    private fun isTerminalBufferVerifiedForShadow(sink: DeckTerminalSink, expectedSuffix: String): Boolean {
        if (expectedSuffix.isEmpty()) return false
        val emu = sink.emulator
        if (emu.renderVersion.value == 0L) return false
        val leftText = emu.textBeforeCursorOnCurrentLine(
            maxColumns = expectedSuffix.length + ECHO_VERIFY_LOOKBACK_PAD,
            includeWrappedLines = true
        )
        if (!leftText.endsWith(expectedSuffix)) return false
        if (leftText.length == expectedSuffix.length) return true
        val boundaryCh = leftText[leftText.length - expectedSuffix.length - 1]
        return !isTerminalWordJoinChar(boundaryCh)
    }

    private fun isTerminalWordJoinChar(ch: Char): Boolean = ch in 'a'..'z' ||
        ch in 'A'..'Z' ||
        ch in '0'..'9' ||
        ch == '_' ||
        ch == '-' ||
        ch == '/' ||
        ch == '.'

    private fun publishEnglishBubbleState(sink: DeckTerminalSink?) {
        val eng = inputEngineProvider()
        val inEnglishMode = eng == null || eng.snapshot.mode == LiteSchemaMode.ENGLISH
        if (!inEnglishMode || !englishKeyBubbleEnabledProvider() || isEnglishHiddenPromptActive(sink)) {
            englishStreakTracker.clear()
            englishBubbleKeycapPreview = ""
            emitEnglishBubbleState(EnglishBubbleUiState())
            return
        }
        reconcilePendingRemoteEcho(sink)
        val isTui = isEnglishTuiActive(sink)
        val shadow = if (isTui) "" else englishTracker.shadowWord
        val nextState = EnglishBubbleUiState(
            keycapPreview = englishBubbleKeycapPreview,
            shadowWord = shadow,
            previewSeq = englishBubblePreviewSeq
        )
        emitEnglishBubbleState(nextState)
    }

    private fun emitEnglishBubbleState(nextState: EnglishBubbleUiState) {
        if (nextState != lastPublishedEnglishBubbleState) {
            lastPublishedEnglishBubbleState = nextState
            onEnglishBubbleStateChanged(nextState)
        }
    }

    companion object {
        private const val ECHO_ANCHOR_TAIL_LEN = 48
        private const val ECHO_VERIFY_LOOKBACK_PAD = 16
        private const val MAX_PENDING_ECHO_CHARS = 64
        private val ENGLISH_PUNCTUATION_DELIMITERS = setOf(',', '!', '?', ';')
    }
}
