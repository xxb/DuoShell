/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import dev.duoime.engine.lite.CANDIDATE_DEFAULT_WINDOW_ROWS
import dev.duoime.engine.lite.CANDIDATE_EXPANDED_ROWS
import dev.duoime.engine.lite.EnglishLexicon
import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoime.engine.lite.LiteKeyResult
import dev.duoime.engine.lite.LiteLocalEngine
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.deck.MacroSpec
import dev.duoshell.app.deck.T9SubPanel
import dev.duoshell.app.deck.T9SymbolCategory
import dev.duoshell.app.ime.SinkLineTracker
import dev.duoshell.app.input.GamepadTerminalAction
import dev.duoshell.app.platform.MonotonicClock
import dev.duoshell.app.ui.components.EnglishBubbleUiState
import dev.duoshell.app.ui.components.FlickDirection
import dev.duoshell.app.ui.components.ModifierIndicatorState
import dev.duoshell.app.ui.components.defersPrimaryToTapRelease
import dev.duoshell.app.ui.components.isLowercaseLetterCharAction
import dev.duoshell.app.ui.components.isT9DigitAction
import dev.duoshell.terminal.SpecialKey
import dev.duoshell.terminal.TerminalEmulator

/**
 * Pure-Kotlin key & modifier state machine powering DuoShell's thumb matrices across Android and iOS.
 */
@Suppress("LongParameterList", "TooManyFunctions")
class DeckKeyActionDispatcher(
    private val activeSinkProvider: () -> DeckTerminalSink?,
    private val inputEngineProvider: () -> LiteLocalEngine?,
    private val preferredChineseSchemeProvider: () -> LiteSchemaMode,
    private val swipeUpEnabledProvider: () -> Boolean,
    private val onToggleChineseScheme: () -> Unit,
    private val onPasteClipboard: () -> Unit,
    private val onStatePublished: (LiteEngineSnapshot, ModifierIndicatorState) -> Unit,
    private val clockMs: () -> Long = MonotonicClock::nowMs,
    private val spacebarScrubEnabledProvider: () -> Boolean = { false },
    private val onToggleChineseVariant: () -> Unit = {},
    private val oneHandedT9EligibleProvider: () -> Boolean = { true },
    private val chineseQwertySwipeDownEnglishProvider: () -> Boolean = { false }
) {
    private val modifiers = DeckModifierLatchController(clockMs)
    private val asciiBypass = AsciiBypassTracker()
    private val lineTracker = SinkLineTracker()
    private val undo = KeyDownUndoRecorder()

    private var lastObservedImeMode: LiteSchemaMode? = null
    private var lastOneHandedT9Active: Boolean = false

    private val english = DeckEnglishShadowCoordinator(
        clockMs = clockMs,
        inputEngineProvider = inputEngineProvider,
        sendAndRecordText = ::sendAndRecordText,
        recordLineTrackerBackspace = { sink -> lineTracker.recordBackspace(sink?.emulator, 1) },
        consumeOneShotModifiers = ::consumeOneShotModifiers
    )

    private val providers = DeckDispatcherProviders(
        activeSink = activeSinkProvider,
        inputEngine = inputEngineProvider,
        preferredChineseScheme = preferredChineseSchemeProvider,
        oneHandedT9Eligible = oneHandedT9EligibleProvider,
        chineseQwertySwipeDownEnglish = chineseQwertySwipeDownEnglishProvider
    )

    private val state = DeckDispatcherState(
        modifiers = modifiers,
        asciiBypass = asciiBypass,
        lineTracker = lineTracker,
        undo = undo,
        english = english
    )

    private val host = DeckDispatcherHostCallbacks(
        onToggleChineseScheme = onToggleChineseScheme,
        onToggleChineseVariant = onToggleChineseVariant,
        onPasteClipboard = onPasteClipboard
    )

    private val runtime = DeckDispatcherRuntimeCallbacks(
        publishAll = ::publishAll,
        consumeOneShot = ::consumeOneShotModifiers,
        sendAndRecordText = ::sendAndRecordText,
        switchToEnglishAndClearPreEdit = ::switchImeToEnglishAndClearPreEdit,
        dispatchSpecPrimaryAction = ::dispatchSpecPrimaryAction,
        executeActionString = ::executeActionString
    )

    private val router = DeckCharActionRouter(DeckCharRouterEnv(providers, state, host, runtime))
    private val gestures = DeckDeferredGestureController(DeckDeferredGestureEnv(providers, state, runtime))
    private val controlActions = DeckControlActionHandler(DeckControlActionEnv(providers, state, host, runtime, router))

    var englishLexiconProvider: () -> EnglishLexicon?
        get() = english.englishLexiconProvider
        set(value) {
            english.englishLexiconProvider = value
        }

    var englishKeyBubbleEnabledProvider: () -> Boolean
        get() = english.englishKeyBubbleEnabledProvider
        set(value) {
            english.englishKeyBubbleEnabledProvider = value
        }

    var englishAutocorrectEnabledProvider: () -> Boolean
        get() = english.englishAutocorrectEnabledProvider
        set(value) {
            english.englishAutocorrectEnabledProvider = value
        }

    var isHiddenPromptActiveProvider: () -> Boolean
        get() = english.isHiddenPromptActiveProvider
        set(value) {
            english.isHiddenPromptActiveProvider = value
        }

    var onEnglishBubbleStateChanged: (EnglishBubbleUiState) -> Unit
        get() = english.onEnglishBubbleStateChanged
        set(value) {
            english.onEnglishBubbleStateChanged = value
        }

    fun syncState() {
        publishAll()
        english.publishBubbleState(activeSinkProvider())
    }

    fun onActiveEmulatorRendered(emulator: TerminalEmulator) {
        val sink = activeSinkProvider() ?: return
        if (sink.emulator !== emulator) return
        english.ensureSessionMatchesSink(sink)
        english.reconcilePendingRemoteEcho(sink)
        english.publishBubbleState(sink)
    }

    fun flushPendingDeferredTaps() = gestures.flushPendingDeferredTaps()

    fun cancelPendingDeferredKey(spec: KeySpec, pressToken: Any? = null): Boolean =
        gestures.cancelPendingDeferredKey(spec, pressToken)

    fun toggleFnLayer() {
        flushPendingDeferredTaps()
        modifiers.toggleFn()
        publishAll()
    }

    fun selectT9SymbolCategory(category: T9SymbolCategory) {
        flushPendingDeferredTaps()
        modifiers.activeT9SymbolCategory = category
        publishAll()
    }

    fun closeT9SubPanel() {
        flushPendingDeferredTaps()
        if (modifiers.activeT9SubPanel != T9SubPanel.NONE) {
            modifiers.activeT9SubPanel = T9SubPanel.NONE
            publishAll()
        }
    }

    fun triggerMacro(macro: MacroSpec) {
        flushPendingDeferredTaps()
        dispatchSpecPrimaryAction(macro.action)
    }

    fun onKeyDown(spec: KeySpec, pressToken: Any? = null) {
        flushPendingDeferredTaps()
        gestures.resetUndoState()
        if (pressToken == null) gestures.clearCancelledTokenless(spec)
        val downSink = activeSinkProvider()
        asciiBypass.ensureMatches(downSink)
        lineTracker.ensureMatches(downSink?.emulator)
        english.ensureSessionMatchesSink(downSink)

        if (spec.action == "BACKSPACE") {
            val startedInPreEdit = !modifiers.hasActiveNonShiftModifier() &&
                (inputEngineProvider()?.snapshot?.hasPreEdit == true)
            gestures.recordBackspaceHold(spec, pressToken, startedInPreEdit)
        }
        val defer = spec.defersPrimaryToTapRelease(
            swipeUpEnabled = swipeUpEnabledProvider(),
            spacebarScrubEnabled = spacebarScrubEnabledProvider(),
            isChinesePreEditMode = isChinesePreEditContext(spec)
        )
        if (defer) {
            gestures.enqueuePendingDeferred(spec, pressToken)
            return
        }
        gestures.recordNonDeferredKeyDown(spec, pressToken, downSink?.emulator)
        dispatchSpecPrimaryAction(spec.action)
    }

    fun onKeyUp(spec: KeySpec, cancelled: Boolean = false, pressToken: Any? = null) {
        if (spec.action == "BACKSPACE") gestures.removeBackspaceHold(spec, pressToken)
        gestures.handleKeyUp(spec, cancelled, pressToken)
    }

    fun onKeyRepeat(spec: KeySpec, pressToken: Any? = null) {
        flushPendingDeferredTaps()
        if (spec.action == "BACKSPACE" && gestures.shouldBrakeBackspaceRepeat(spec, pressToken)) return
        val repeatable = spec.action == "BACKSPACE" || spec.action == "SPACE" ||
            spec.action == "SOFT_NEWLINE" || spec.action.startsWith("SPECIAL:")
        if (repeatable) executeActionString(spec.action, fromSwipeReplace = false)
    }

    fun onKeyFlickPreviewChanged(spec: KeySpec, direction: FlickDirection?, pressToken: Any? = null) =
        gestures.onFlickPreviewChanged(spec, direction, pressToken)

    fun onKeySwipeUpAdjust(spec: KeySpec, pressToken: Any? = null) {
        onKeyFlick(spec, FlickDirection.UP, pressToken)
    }

    fun onKeyFlick(spec: KeySpec, direction: FlickDirection, pressToken: Any? = null) =
        gestures.handleFlick(spec, direction, pressToken)

    fun selectImeCandidate(index: Int) {
        flushPendingDeferredTaps()
        val res = inputEngineProvider()?.selectCandidate(index)
        publishAll()
        if (res is LiteKeyResult.CommitText) activeSinkProvider()?.let { sendAndRecordText(it, res.text) }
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
        asciiBypass.clear()
        english.resetAssistState()
        inputEngineProvider()?.clearPreEdit()
        publishAll()
    }

    fun toggleImeCandidateExpanded(): Boolean {
        flushPendingDeferredTaps()
        val eng = inputEngineProvider()
        val snap = eng?.snapshot
        val targetRows = if (snap?.isExpandedWindow == true) CANDIDATE_DEFAULT_WINDOW_ROWS else CANDIDATE_EXPANDED_ROWS
        val changed = eng != null && snap?.hasPreEdit == true && eng.setCandidateWindowRows(targetRows)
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
        eng.setCandidateRowWidthBudget(collapsedMaxUnits, expandedMaxUnits)
        if (eng.snapshot != before) publishAll()
    }

    fun backspaceImePreEdit(): Boolean {
        flushPendingDeferredTaps()
        val changed = inputEngineProvider()?.onBackspace() == true
        if (changed) publishAll()
        return changed
    }

    fun setHardwareCtrlHeld(held: Boolean) {
        if (modifiers.setHardwareCtrl(held)) publishAll()
    }

    fun handleGamepadImeAction(action: GamepadTerminalAction): Boolean {
        val eng = inputEngineProvider()
        val canHandle = eng != null && eng.snapshot.hasPreEdit
        return when {
            !canHandle -> false
            action is GamepadTerminalAction.SendSpecialKey -> dispatchGamepadSpecialKeyToIme(eng!!, action.key)
            action is GamepadTerminalAction.SendSequence && action.sequence == " " -> {
                flushPendingDeferredTaps()
                val res = eng!!.onSpace()
                publishAll()
                if (res is LiteKeyResult.CommitText) activeSinkProvider()?.let { sendAndRecordText(it, res.text) }
                true
            }
            else -> false
        }
    }

    fun switchImeToEnglishFromGamepad(clearPasswordPrompt: Boolean = false) {
        flushPendingDeferredTaps()
        switchImeToEnglishAndClearPreEdit()
        if (clearPasswordPrompt) english.clearPasswordPromptTaint()
        publishAll()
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
        if (asciiBypass.charCount != 0 || asciiBypass.emulator != null) {
            asciiBypass.clear()
            publishAll()
        }
    }

    fun resetEnglishAssist() {
        english.resetAssistState()
    }

    fun resetLanguageLayerState() {
        modifiers.resetForLanguageChange()
        asciiBypass.clear()
        english.resetAssistState()
        syncState()
    }

    fun onActiveSessionChanged() {
        gestures.clearOnSessionChange()
        english.clearPendingSwipeReplace()
        asciiBypass.clear()
        lineTracker.resetToStart(activeSinkProvider()?.emulator)
        english.clearPasswordPromptTaint()
        english.resetAssistState()
        modifiers.activeT9SubPanel = T9SubPanel.NONE
        publishAll()
    }

    fun onExternalTextSent(sink: DeckTerminalSink, text: String) {
        lineTracker.recordText(sink.emulator, text)
    }

    fun onTrackpadVertical(scrollUp: Boolean, fastPage: Boolean) {
        flushPendingDeferredTaps()
        gestures.resetUndoState()
        val sink = activeSinkProvider() ?: return
        if (fastPage) {
            val plain = ActiveModifierSnapshot(false, false, false, false)
            router.dispatchPageTurnKey(sink, scrollUp, plain)
            return
        }
        val wheel = sink.emulator.encodeCenterWheelOrNull(scrollUp = scrollUp)
        if (wheel != null) {
            asciiBypass.clear()
            english.resetAssistState()
            publishAll()
            sink.sendBytes(wheel)
        } else {
            sink.emulator.scrollBy(if (scrollUp) 3 else -3)
        }
    }

    fun isActiveTerminalRemoteWheel(): Boolean = activeSinkProvider()?.emulator?.isRemoteMouseWheelActive() == true

    fun onAnalogStickScroll(scrollUp: Boolean, steps: Int) {
        if (steps <= 0) return
        val sink = activeSinkProvider() ?: return
        val wheel = sink.emulator.encodeCenterWheelOrNull(scrollUp = scrollUp)
        if (wheel != null) {
            asciiBypass.clear()
            english.resetAssistState()
            publishAll()
            repeat(steps.coerceAtMost(2)) { sink.sendBytes(wheel) }
        } else {
            sink.emulator.scrollBy(if (scrollUp) steps else -steps)
        }
    }

    fun onTrackpadHorizontal(moveRight: Boolean) {
        flushPendingDeferredTaps()
        gestures.resetUndoState()
        val eng = inputEngineProvider()
        if (eng != null && eng.snapshot.hasPreEdit) {
            eng.moveCandidateHighlightHorizontal(forward = moveRight)
            publishAll()
            return
        }
        asciiBypass.clear()
        english.resetAssistState()
        publishAll()
        val sink = activeSinkProvider() ?: return
        lineTracker.markOpaque(sink.emulator)
        sink.sendBytes(sink.emulator.encodeSpecialKey(if (moveRight) SpecialKey.RIGHT else SpecialKey.LEFT))
    }

    fun onTerminalDirectInput(sink: DeckTerminalSink, bytes: ByteArray) {
        if (activeSinkProvider()?.emulator === sink.emulator) {
            flushPendingDeferredTaps()
            gestures.resetUndoState()
            resetAsciiTokenBypass()
            if (bytes.containsLineResetControlByte()) {
                lineTracker.resetToStart(sink.emulator)
            } else {
                lineTracker.markOpaque(sink.emulator)
            }
            if (bytes.containsPasswordResetControlByte()) english.clearPasswordPromptTaint()
            english.resetAssistState()
        }
        sink.sendBytes(bytes)
    }

    fun injectExternalPaste(sink: DeckTerminalSink, text: String) {
        if (text.isEmpty()) return
        if (activeSinkProvider()?.emulator === sink.emulator) {
            prepareActiveSessionForExternalAction()
            lineTracker.markOpaque(sink.emulator)
        }
        sink.sendBytes(sink.emulator.encodePaste(text))
    }

    fun injectQuickCommand(sink: DeckTerminalSink, text: String, pressEnter: Boolean) {
        if (text.isEmpty()) return
        injectExternalPaste(sink, text)
        if (pressEnter) {
            sink.sendBytes(sink.emulator.encodeSpecialKey(SpecialKey.ENTER))
            if (activeSinkProvider()?.emulator === sink.emulator) lineTracker.resetToStart(sink.emulator)
        }
    }

    fun sendQuickControlBytes(sink: DeckTerminalSink, bytes: ByteArray) {
        if (bytes.isEmpty()) return
        if (activeSinkProvider()?.emulator === sink.emulator) {
            prepareActiveSessionForExternalAction()
            if (bytes.containsLineResetControlByte()) {
                lineTracker.resetToStart(sink.emulator)
            } else {
                lineTracker.markOpaque(sink.emulator)
            }
        }
        sink.sendBytes(bytes)
    }

    fun clearActiveTerminalScreen() {
        val sink = activeSinkProvider() ?: return
        prepareActiveSessionForExternalAction()
        lineTracker.resetToStart(sink.emulator)
        sink.clearScreenAndScrollback()
    }

    private fun prepareActiveSessionForExternalAction() {
        flushPendingDeferredTaps()
        gestures.resetUndoState()
        resetAsciiTokenBypass()
        english.clearPasswordPromptTaint()
        english.resetAssistState()
        inputEngineProvider()?.clearPreEdit()
        syncState()
    }

    private fun sendAndRecordText(sink: DeckTerminalSink, text: String) {
        sink.sendText(text)
        lineTracker.recordText(sink.emulator, text)
    }

    private fun switchImeToEnglishAndClearPreEdit() {
        asciiBypass.clear()
        english.resetAssistState()
        val eng = inputEngineProvider() ?: return
        eng.clearPreEdit()
        if (eng.snapshot.mode != LiteSchemaMode.ENGLISH) eng.setMode(LiteSchemaMode.ENGLISH)
    }

    private fun consumeOneShotModifiers() {
        modifiers.consumeOneShot()
        publishAll()
    }

    private fun dispatchSpecPrimaryAction(action: String) {
        if (controlActions.handleAction(action)) return
        executeActionString(action, fromSwipeReplace = false)
    }

    private fun executeActionString(action: String, fromSwipeReplace: Boolean) {
        val sink = activeSinkProvider() ?: return
        asciiBypass.ensureMatches(sink)
        lineTracker.ensureMatches(sink.emulator)
        english.ensureSessionMatchesSink(sink)
        router.executeAction(sink, action, fromSwipeReplace)
    }

    private fun dispatchGamepadSpecialKeyToIme(eng: LiteLocalEngine, key: SpecialKey): Boolean {
        val handler = GAMEPAD_IME_SPECIAL_HANDLERS[key]
        return when {
            key == SpecialKey.ENTER -> {
                flushPendingDeferredTaps()
                val res = eng.onSpace()
                publishAll()
                if (res is LiteKeyResult.CommitText) activeSinkProvider()?.let { sendAndRecordText(it, res.text) }
                true
            }
            handler != null -> {
                flushPendingDeferredTaps()
                handler(this, eng)
                publishAll()
                true
            }
            else -> false
        }
    }

    private fun isChinesePreEditContext(spec: KeySpec): Boolean {
        val mode = inputEngineProvider()?.snapshot?.mode ?: return false
        val blocked = mode == LiteSchemaMode.ENGLISH || asciiBypass.charCount != 0 || modifiers.hasActiveNonShiftModifier()
        return when {
            blocked -> false
            mode == LiteSchemaMode.T9_PINYIN && spec.action.isT9DigitAction() -> true
            modifiers.shift.isActive -> false
            else -> spec.action.isLowercaseLetterCharAction()
        }
    }

    private fun publishAll() {
        val currentSink = activeSinkProvider()
        asciiBypass.ensureMatches(currentSink)
        lineTracker.ensureMatches(currentSink?.emulator)
        english.ensureSessionMatchesSink(currentSink)
        val snap = inputEngineProvider()?.snapshot ?: LiteEngineSnapshot()
        val isOneHandedT9Active = oneHandedT9EligibleProvider() && snap.mode == LiteSchemaMode.T9_PINYIN
        if (lastObservedImeMode != null && lastObservedImeMode != snap.mode && snap.mode != LiteSchemaMode.ENGLISH) {
            modifiers.clearModifiersAndSubPanel()
            if (snap.mode == LiteSchemaMode.T9_PINYIN) modifiers.fnToggled = false
        }
        if (isOneHandedT9Active && !lastOneHandedT9Active) {
            modifiers.fnToggled = false
            modifiers.clearModifiersAndSubPanel()
        }
        lastObservedImeMode = snap.mode
        lastOneHandedT9Active = isOneHandedT9Active
        if (snap.mode != LiteSchemaMode.ENGLISH) english.resetAssistState()
        if (!isOneHandedT9Active || modifiers.fnToggled) modifiers.activeT9SubPanel = T9SubPanel.NONE
        val mods = modifiers.buildIndicatorState(
            snap = snap,
            preferredScheme = preferredChineseSchemeProvider(),
            asciiBypassActive = asciiBypass.charCount > 0
        )
        onStatePublished(snap, mods)
    }
}
