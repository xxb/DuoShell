/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ime.duo

import android.content.res.Configuration
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import dev.duoime.core.model.CandidateNavAction
import dev.duoime.core.model.KeyAction
import dev.duoime.core.model.KeyboardPanel
import dev.duoime.core.model.Language
import dev.duoime.core.sketch.SketchMode
import dev.duoime.runtime.input.HardwareKeyDownDecision
import dev.duoime.runtime.input.HardwareKeyDownInput
import dev.duoime.runtime.input.HardwareKeyboardContext
import dev.duoime.runtime.input.HardwareKeyboardSessionTracker
import dev.duoshell.app.input.isGamepadInputSource
import dev.duoshell.app.settings.KeyboardMode
import dev.duoshell.terminal.TerminalEmulator

private const val MODIFIER_CTRL_ALT_META_MASK =
    KeyEvent.META_CTRL_MASK or KeyEvent.META_ALT_MASK or KeyEvent.META_META_MASK

private const val ALL_MODIFIER_META_MASK =
    TerminalKeyCodeMap.META_SHIFT_ON or
        TerminalKeyCodeMap.META_ALT_ON or
        TerminalKeyCodeMap.META_CTRL_ON or
        TerminalKeyCodeMap.META_META_ON

private const val KEYCODE_UNKNOWN_CODE: Int = 0

// ComposingKeyRouter.dispatchGuardedKey short-circuits standalone modifier key codes directly
// to onPassThrough on the actor's FIFO channel even when sticky extensionModifiers are active.
private const val FIFO_FENCE_MODIFIER_KEYCODE: Int = KeyEvent.KEYCODE_SHIFT_LEFT
private const val COMBINING_ACCENT_FLAG: Int = 0x80000000.toInt()
private val LINE_BREAK_CHARS = charArrayOf('\n', '\r')

/**
 * Pure-JVM predicate matching physical USB/Bluetooth keyboard events while excluding soft-keyboard
 * synthetic events and handheld gamepads/joysticks/pure D-pads.
 */
fun isExternalPhysicalKeyboardEvent(source: Int, flags: Int = 0): Boolean =
    (flags and KeyEvent.FLAG_SOFT_KEYBOARD) == 0 &&
        !isGamepadInputSource(source) &&
        (source and InputDevice.SOURCE_KEYBOARD) == InputDevice.SOURCE_KEYBOARD

/**
 * Returns whether Android currently reports an attached, unhidden physical QWERTY keyboard.
 */
fun isPhysicalQwertyKeyboardActive(config: Configuration): Boolean = config.keyboard == Configuration.KEYBOARD_QWERTY &&
    config.hardKeyboardHidden != Configuration.HARDKEYBOARDHIDDEN_YES

/**
 * Returns whether [event] originates from a physical alphabetic keyboard eligible for DuoIME
 * Chinese/English composition and bare-Shift language toggling.
 */
fun isAlphabeticHardwareKeyEvent(event: KeyEvent): Boolean {
    val eligible = isExternalPhysicalKeyboardEvent(event.source, event.flags) && event.deviceId >= 0
    return if (!eligible) {
        false
    } else {
        val deviceType = event.device?.keyboardType
        if (deviceType != null) {
            deviceType == InputDevice.KEYBOARD_TYPE_ALPHABETIC
        } else {
            event.keyCharacterMap.keyboardType == KeyCharacterMap.FULL
        }
    }
}

/**
 * Resolves the terminal Unicode code point for [event], stripping `Ctrl`/`Alt`/`Meta` before
 * querying `KeyEvent.getUnicodeChar` so chords like `Ctrl+/` and `Ctrl+Shift+6` retain their
 * underlying printable character (matching `TerminalImeInputView.resolveKeyUnicode`).
 */
fun resolveHardwareTerminalUnicode(event: KeyEvent): Int {
    val hasChordMods = (event.metaState and MODIFIER_CTRL_ALT_META_MASK) != 0
    return if (hasChordMods) {
        event.getUnicodeChar(event.metaState and MODIFIER_CTRL_ALT_META_MASK.inv())
    } else {
        event.unicodeChar
    }
}

/**
 * Pure-JVM key-down snapshot extracted from an Android `KeyEvent` at the host bridge boundary.
 */
@Suppress("LongParameterList")
data class ExternalKeyboardKeyDown(
    val deviceId: Int,
    val keyCode: Int,
    val metaState: Int = 0,
    val repeatCount: Int = 0,
    val imeUnicodeChar: Int = 0,
    val terminalUnicodeChar: Int = imeUnicodeChar,
    val downTimeMs: Long = 0L,
    val eventTimeMs: Long = 0L,
    val isAlphabeticKeyboard: Boolean = true,
    val isSoftKeyboardEvent: Boolean = false
)

/**
 * Pure-JVM key-up snapshot extracted from an Android `KeyEvent` at the host bridge boundary.
 */
data class ExternalKeyboardKeyUp(
    val deviceId: Int,
    val keyCode: Int,
    val eventTimeMs: Long = 0L
)

/**
 * Immutable host UI & keyboard-mode snapshot evaluated synchronously on each physical key event.
 */
data class ExternalKeyboardHostEnv(
    val screensaverActive: Boolean,
    val blockedByModal: Boolean,
    val effectiveKeyboardMode: KeyboardMode,
    val integratedSurfaceMounted: Boolean
) {
    val isHardwareInputBlocked: Boolean
        get() = screensaverActive || blockedByModal || effectiveKeyboardMode == KeyboardMode.SYSTEM_IME

    val isIntegratedDuoMode: Boolean
        get() = effectiveKeyboardMode == KeyboardMode.INTEGRATED_DUOIME
}

/**
 * Immutable Integrated DuoIME controller snapshot queried synchronously by
 * [IntegratedHardwareKeyboardRouter].
 */
@Suppress("LongParameterList")
data class IntegratedDuoUiSnapshot(
    val effectiveLanguage: Language = Language.CHINESE,
    val canToggleLanguage: Boolean = true,
    val isComposing: Boolean = false,
    val isSelectionActive: Boolean = false,
    val candidateCountOnPage: Int = 0,
    val asciiLatchActive: Boolean = false,
    val hasActiveModifiers: Boolean = false,
    val isEffectiveCtrlHeld: Boolean = false,
    val drawerOpen: Boolean = false,
    val panel: KeyboardPanel = KeyboardPanel.PRIMARY,
    val sketchMode: SketchMode = SketchMode.HANDWRITING
)

/**
 * Pure-JVM abstraction over [DuoShellDuoImeHost] so [IntegratedHardwareKeyboardRouter] can be
 * verified on JVM without directly constructing `KeyboardController`.
 */
interface IntegratedDuoHardwareTarget {
    fun currentSnapshot(): IntegratedDuoUiSnapshot

    /**
     * Re-attaches the terminal [dev.duoime.core.engine.InputSink] and, when [revealHeaderFrom] is
     * supplied, closes any Quick Drawer or Whiteboard panel hiding DuoIME's CandidateBar header.
     */
    fun prepareForImeDispatch(revealHeaderFrom: IntegratedDuoUiSnapshot? = null)

    fun toggleLanguage()

    fun setBackspaceHold(holdToken: Long, held: Boolean)

    fun dispatchKeyAction(action: KeyAction)

    fun dispatchNav(action: CandidateNavAction)

    fun selectCandidate(indexOnPage: Int)

    fun dispatchGuardedKey(keyCode: Int, metaState: Int, onPassThrough: () -> Unit)

    fun resetComposingIfActive()

    fun recordPassThroughKey(
        emulator: TerminalEmulator?,
        keyCode: Int,
        unicodeChar: Int,
        effectiveMetaState: Int,
        bytes: ByteArray
    )
}

/**
 * Host terminal & UI side-effect callbacks invoked by [IntegratedHardwareKeyboardRouter].
 */
interface ExternalKeyboardTerminalCallbacks {
    fun activeEmulator(): TerminalEmulator?

    fun sendActiveSessionBytes(bytes: ByteArray)

    fun onWakeScreensaver()

    fun onUserInteraction()

    fun onKeyboardTyping(isPlainEscape: Boolean)

    fun hasClassicPreEdit(): Boolean = false

    fun onClearClassicPreEdit() {}
}

/**
 * Production [IntegratedDuoHardwareTarget] backed by [DuoShellDuoImeHost].
 */
internal class DuoShellDuoHardwareTarget(
    private val host: DuoShellDuoImeHost
) : IntegratedDuoHardwareTarget {
    override fun currentSnapshot(): IntegratedDuoUiSnapshot {
        val uiState = host.controller.uiState.value
        val ctrlHeld = host.isEffectiveCtrlHeld()
        return IntegratedDuoUiSnapshot(
            effectiveLanguage = uiState.derived.effectiveLanguage,
            canToggleLanguage = uiState.derived.canToggleLanguage,
            isComposing = uiState.snapshot.isComposing,
            isSelectionActive = uiState.isSelectionActive,
            candidateCountOnPage = uiState.snapshot.candidates.size,
            asciiLatchActive = uiState.asciiLatchActive,
            hasActiveModifiers = uiState.hostModifiers.anyActive ||
                uiState.extensionModifiers.toHostModifiers().anyActive,
            isEffectiveCtrlHeld = ctrlHeld,
            drawerOpen = uiState.derived.drawerOpen,
            panel = uiState.derived.panel,
            sketchMode = uiState.derived.sketchMode
        )
    }

    override fun prepareForImeDispatch(revealHeaderFrom: IntegratedDuoUiSnapshot?) {
        host.controller.attachSink(host.sink)
        if (revealHeaderFrom == null) return
        if (revealHeaderFrom.drawerOpen) {
            host.controller.toggleDrawer()
        }
        if (revealHeaderFrom.panel == KeyboardPanel.SKETCH &&
            revealHeaderFrom.sketchMode == SketchMode.WHITEBOARD
        ) {
            host.controller.closePanel()
        }
    }

    override fun toggleLanguage() {
        host.controller.toggleLanguage()
    }

    override fun setBackspaceHold(holdToken: Long, held: Boolean) {
        if (held) {
            host.controller.beginKeyHold(holdToken)
        } else {
            host.controller.endKeyHold(holdToken)
        }
    }

    override fun dispatchKeyAction(action: KeyAction) {
        host.controller.dispatchKeyAction(action)
    }

    override fun dispatchNav(action: CandidateNavAction) {
        host.controller.dispatchNav(action)
    }

    override fun selectCandidate(indexOnPage: Int) {
        host.controller.selectCandidate(indexOnPage)
    }

    override fun dispatchGuardedKey(keyCode: Int, metaState: Int, onPassThrough: () -> Unit) {
        host.controller.dispatchGuardedKey(keyCode, metaState, onPassThrough)
    }

    override fun resetComposingIfActive() {
        val uiState = host.controller.uiState.value
        if (uiState.snapshot.isComposing || uiState.isSelectionActive) {
            host.controller.reset()
        }
    }

    override fun recordPassThroughKey(
        emulator: TerminalEmulator?,
        keyCode: Int,
        unicodeChar: Int,
        effectiveMetaState: Int,
        bytes: ByteArray
    ) {
        host.recordHardwarePassThroughKey(
            emulator = emulator,
            keyCode = keyCode,
            unicodeChar = unicodeChar,
            effectiveMetaState = effectiveMetaState,
            bytes = bytes
        )
    }
}

/**
 * Pure-JVM coordinator routing external physical keyboard events across DuoShell's Integrated
 * DuoIME mode and Classic mode:
 * - Delegates Chinese/English IME composition, candidate selection/navigation, Backspace hold
 *   auto-braking, and bare-Shift / `Ctrl+Space` toggling to DuoIME's [HardwareKeyboardSessionTracker]
 *   whenever the Integrated DuoIME surface is mounted and visible.
 * - Routes `PassThrough` keys and hidden-deck keys in `INTEGRATED_DUOIME` FIFO-fenced through
 *   `dispatchGuardedKey` (guarded by session generation + emulator identity) into
 *   [TerminalSystemImeProcessor.encodeHardwareKeyBytes], while `CLASSIC` mode emits directly.
 * - Keeps modals, Book Reader, screensaver wake (including held-key repeats), gamepads, and
 *   `SYSTEM_IME` completely isolated.
 */
class IntegratedHardwareKeyboardRouter(
    private val duoTargetProvider: () -> IntegratedDuoHardwareTarget?,
    private val terminalCallbacks: ExternalKeyboardTerminalCallbacks
) {
    private val duoTracker = HardwareKeyboardSessionTracker()
    private val passthroughConsumedKeys = HashSet<Long>()
    private val screensaverWakeKeys = HashSet<Long>()
    private val activeBackspaceHoldDevices = HashSet<Int>()
    private var sessionGeneration: Long = 0L

    fun onKeyDown(input: ExternalKeyboardKeyDown, env: ExternalKeyboardHostEnv): Boolean {
        val packed = packKey(input.deviceId, input.keyCode)
        val isScreensaverWakeRepeat = input.repeatCount > 0 && screensaverWakeKeys.contains(packed)
        if (input.repeatCount == 0) {
            screensaverWakeKeys.remove(packed)
        }
        return when {
            TerminalSystemImeProcessor.isIgnoredSystemKeyCode(input.keyCode) -> false
            env.screensaverActive -> {
                duoTracker.cancelPendingShift()
                screensaverWakeKeys.add(packed)
                passthroughConsumedKeys.add(packed)
                if (input.repeatCount == 0) {
                    terminalCallbacks.onWakeScreensaver()
                }
                true
            }
            isScreensaverWakeRepeat -> true
            env.blockedByModal || env.effectiveKeyboardMode == KeyboardMode.SYSTEM_IME -> {
                duoTracker.cancelPendingShift()
                false
            }
            else -> {
                terminalCallbacks.onUserInteraction()
                val emulator = terminalCallbacks.activeEmulator()
                if (emulator == null) {
                    false
                } else {
                    val duoTarget = duoTargetProvider()?.takeIf {
                        env.effectiveKeyboardMode == KeyboardMode.INTEGRATED_DUOIME
                    }
                    (
                        duoTarget != null &&
                            env.integratedSurfaceMounted &&
                            tryRouteIntegratedDuoKeyDown(input, duoTarget)
                        ) || routeTerminalPassThroughKeyDown(input, env, emulator, duoTarget)
                }
            }
        }
    }

    fun onKeyUp(input: ExternalKeyboardKeyUp, env: ExternalKeyboardHostEnv): Boolean {
        val packed = packKey(input.deviceId, input.keyCode)
        screensaverWakeKeys.remove(packed)
        val passthroughConsumed = passthroughConsumedKeys.remove(packed)
        val duoTarget = duoTargetProvider() ?: return passthroughConsumed
        val snap = duoTarget.currentSnapshot()
        val canToggleLanguage = !env.screensaverActive &&
            !env.blockedByModal &&
            env.effectiveKeyboardMode == KeyboardMode.INTEGRATED_DUOIME &&
            env.integratedSurfaceMounted &&
            snap.canToggleLanguage
        val upDecision = duoTracker.onKeyUp(
            deviceId = input.deviceId,
            keyCode = input.keyCode,
            eventTimeMs = input.eventTimeMs,
            canToggleLanguage = canToggleLanguage,
            currentLanguage = snap.effectiveLanguage
        )
        if (input.keyCode == TerminalKeyCodeMap.KEYCODE_DEL &&
            (upDecision.consumed || activeBackspaceHoldDevices.contains(input.deviceId))
        ) {
            activeBackspaceHoldDevices.remove(input.deviceId)
            duoTarget.setBackspaceHold(hardwareBackspaceHoldToken(input.deviceId), held = false)
        }
        if (upDecision.toggleLanguage) {
            duoTarget.prepareForImeDispatch(revealHeaderFrom = snap)
            duoTarget.toggleLanguage()
        }
        return passthroughConsumed || upDecision.consumed
    }

    fun onKeyMultiple(keyCode: Int, characters: String?, env: ExternalKeyboardHostEnv): Boolean {
        val text = characters?.takeIf {
            it.isNotEmpty() && keyCode == KEYCODE_UNKNOWN_CODE && !env.isHardwareInputBlocked
        }
        val emulator = if (text != null) terminalCallbacks.activeEmulator() else null
        return if (text == null || emulator == null) {
            false
        } else {
            terminalCallbacks.onUserInteraction()
            val duoTarget = if (env.isIntegratedDuoMode) duoTargetProvider() else null
            val isMultiLine = text.indexOfAny(LINE_BREAK_CHARS) >= 0
            when {
                duoTarget == null ->
                    sendDirectTerminalPayload(emulator, text, isMultiLine, terminalCallbacks, duoTarget = null)
                env.integratedSurfaceMounted && !isMultiLine -> {
                    duoTarget.prepareForImeDispatch()
                    terminalCallbacks.onKeyboardTyping(isPlainEscape = false)
                    duoTarget.dispatchKeyAction(KeyAction.Text(text))
                }
                else -> {
                    val queuedGeneration = sessionGeneration
                    duoTarget.prepareForImeDispatch()
                    duoTarget.resetComposingIfActive()
                    duoTarget.dispatchGuardedKey(FIFO_FENCE_MODIFIER_KEYCODE, 0) {
                        if (sessionGeneration == queuedGeneration && terminalCallbacks.activeEmulator() === emulator) {
                            sendDirectTerminalPayload(emulator, text, isMultiLine, terminalCallbacks, duoTarget)
                        }
                    }
                }
            }
            true
        }
    }

    fun onIntegratedSurfaceDeactivated() {
        releaseActiveBackspaceHolds()
        duoTracker.clear()
        duoTargetProvider()?.resetComposingIfActive()
    }

    fun onSessionChanged() {
        sessionGeneration++
        releaseActiveBackspaceHolds()
        duoTracker.clear()
        passthroughConsumedKeys.clear()
        screensaverWakeKeys.clear()
    }

    fun onHostFocusLost() {
        releaseActiveBackspaceHolds()
        duoTracker.cancelPendingShift()
        passthroughConsumedKeys.clear()
        screensaverWakeKeys.clear()
    }

    private fun tryRouteIntegratedDuoKeyDown(
        input: ExternalKeyboardKeyDown,
        duoTarget: IntegratedDuoHardwareTarget
    ): Boolean {
        val snap = duoTarget.currentSnapshot()
        val hwContext = HardwareKeyboardContext(
            isEditableTarget = true,
            isAlphabeticKeyboard = input.isAlphabeticKeyboard,
            isSoftKeyboardEvent = input.isSoftKeyboardEvent,
            effectiveLanguage = snap.effectiveLanguage,
            canToggleLanguage = snap.canToggleLanguage,
            isComposing = snap.isComposing,
            isSelectionActive = snap.isSelectionActive,
            candidateCountOnPage = snap.candidateCountOnPage,
            asciiLatchActive = snap.asciiLatchActive,
            hasActiveExtensionModifiers = snap.hasActiveModifiers
        )
        val hwInput = HardwareKeyDownInput(
            deviceId = input.deviceId,
            keyCode = input.keyCode,
            metaState = input.metaState,
            repeatCount = input.repeatCount,
            unicodeChar = input.imeUnicodeChar,
            downTimeMs = input.downTimeMs,
            eventTimeMs = input.eventTimeMs
        )
        return when (val decision = duoTracker.onKeyDown(hwInput, hwContext)) {
            HardwareKeyDownDecision.PassThrough -> false
            HardwareKeyDownDecision.ConsumedNoOp -> true
            HardwareKeyDownDecision.ToggleLanguage -> {
                duoTarget.prepareForImeDispatch(revealHeaderFrom = snap)
                duoTarget.toggleLanguage()
                terminalCallbacks.onKeyboardTyping(isPlainEscape = false)
                true
            }
            is HardwareKeyDownDecision.DispatchAction -> {
                duoTarget.prepareForImeDispatch(revealHeaderFrom = snap)
                if (decision.action == KeyAction.Backspace) {
                    val holdToken = hardwareBackspaceHoldToken(input.deviceId)
                    if (input.repeatCount == 0) {
                        activeBackspaceHoldDevices.remove(input.deviceId)
                        duoTarget.setBackspaceHold(holdToken, held = false)
                    } else if (input.repeatCount == 1) {
                        activeBackspaceHoldDevices.add(input.deviceId)
                        duoTarget.setBackspaceHold(holdToken, held = true)
                    }
                }
                duoTarget.dispatchKeyAction(decision.action)
                terminalCallbacks.onKeyboardTyping(isPlainEscape = false)
                true
            }
            is HardwareKeyDownDecision.DispatchNav -> {
                duoTarget.prepareForImeDispatch()
                duoTarget.dispatchNav(decision.action)
                terminalCallbacks.onKeyboardTyping(isPlainEscape = false)
                true
            }
            is HardwareKeyDownDecision.SelectCandidate -> {
                duoTarget.prepareForImeDispatch()
                duoTarget.selectCandidate(decision.indexOnPage)
                terminalCallbacks.onKeyboardTyping(isPlainEscape = false)
                true
            }
        }
    }

    private fun routeTerminalPassThroughKeyDown(
        input: ExternalKeyboardKeyDown,
        env: ExternalKeyboardHostEnv,
        emulator: TerminalEmulator,
        duoTarget: IntegratedDuoHardwareTarget?
    ): Boolean {
        val extraCtrl = duoTarget?.currentSnapshot()?.isEffectiveCtrlHeld == true
        val isPlainClassicPreEditEscape = env.effectiveKeyboardMode == KeyboardMode.CLASSIC &&
            terminalCallbacks.hasClassicPreEdit() &&
            input.keyCode == TerminalKeyCodeMap.KEYCODE_ESCAPE &&
            !hasAnyModifier(input.metaState, extraCtrl = false)
        return when {
            TerminalSystemImeProcessor.isIgnoredOrModifierOnlyKey(input.keyCode) -> false
            isPlainClassicPreEditEscape -> {
                passthroughConsumedKeys.add(packKey(input.deviceId, input.keyCode))
                terminalCallbacks.onClearClassicPreEdit()
                terminalCallbacks.onKeyboardTyping(isPlainEscape = true)
                true
            }
            !isRecognizedTerminalKey(emulator, input, extraCtrl) -> false
            else -> {
                passthroughConsumedKeys.add(packKey(input.deviceId, input.keyCode))
                if (duoTarget != null) {
                    val queuedGeneration = sessionGeneration
                    duoTarget.prepareForImeDispatch()
                    duoTarget.dispatchGuardedKey(input.keyCode, input.metaState) {
                        if (sessionGeneration == queuedGeneration && terminalCallbacks.activeEmulator() === emulator) {
                            executeDirectTerminalKey(input, duoTarget, isClassic = false)
                        }
                    }
                } else {
                    executeDirectTerminalKey(input, duoTarget = null, isClassic = true)
                }
                true
            }
        }
    }

    private fun executeDirectTerminalKey(
        input: ExternalKeyboardKeyDown,
        duoTarget: IntegratedDuoHardwareTarget?,
        isClassic: Boolean
    ) {
        val emulator = terminalCallbacks.activeEmulator() ?: return
        val extraCtrl = duoTarget?.currentSnapshot()?.isEffectiveCtrlHeld == true
        val noMods = !hasAnyModifier(input.metaState, extraCtrl)
        val isPageScroll = input.keyCode == TerminalKeyCodeMap.KEYCODE_PAGE_UP ||
            input.keyCode == TerminalKeyCodeMap.KEYCODE_PAGE_DOWN
        if (noMods && isPageScroll && !emulator.isTuiModeActive) {
            val pageLines = (emulator.rows - 2).coerceAtLeast(1)
            val delta = if (input.keyCode == TerminalKeyCodeMap.KEYCODE_PAGE_UP) pageLines else -pageLines
            emulator.scrollBy(delta)
        } else {
            val effectiveMeta = if (extraCtrl) {
                input.metaState or TerminalKeyCodeMap.META_CTRL_ON
            } else {
                input.metaState
            }
            val bytes = TerminalSystemImeProcessor.encodeHardwareKeyBytes(
                emulator = emulator,
                keyCode = input.keyCode,
                unicodeChar = input.terminalUnicodeChar,
                metaState = effectiveMeta
            )?.takeIf { it.isNotEmpty() } ?: return
            if (isClassic && terminalCallbacks.hasClassicPreEdit()) {
                terminalCallbacks.onClearClassicPreEdit()
            }
            val isPlainEscape = input.keyCode == TerminalKeyCodeMap.KEYCODE_ESCAPE && noMods
            terminalCallbacks.onKeyboardTyping(isPlainEscape = isPlainEscape)
            emulator.scrollToBottom()
            duoTarget?.recordPassThroughKey(
                emulator = emulator,
                keyCode = input.keyCode,
                unicodeChar = input.terminalUnicodeChar,
                effectiveMetaState = effectiveMeta,
                bytes = bytes
            )
            terminalCallbacks.sendActiveSessionBytes(bytes)
        }
    }

    private fun releaseActiveBackspaceHolds() {
        val duoTarget = duoTargetProvider()
        if (duoTarget != null) {
            for (deviceId in activeBackspaceHoldDevices) {
                duoTarget.setBackspaceHold(hardwareBackspaceHoldToken(deviceId), held = false)
            }
        }
        activeBackspaceHoldDevices.clear()
    }
}

/**
 * `MainActivity`-scoped bridge forwarding external physical keyboard `KeyEvent`s from
 * `Activity.dispatchKeyEvent` into the active [IntegratedHardwareKeyboardRouter].
 */
class HardwareKeyboardHostBridge {
    @Volatile
    private var boundRouter: IntegratedHardwareKeyboardRouter? = null

    @Volatile
    private var envProvider: (() -> ExternalKeyboardHostEnv)? = null

    fun bind(router: IntegratedHardwareKeyboardRouter, envProvider: () -> ExternalKeyboardHostEnv) {
        this.boundRouter = router
        this.envProvider = envProvider
    }

    fun unbind(router: IntegratedHardwareKeyboardRouter) {
        if (boundRouter === router) {
            boundRouter = null
            envProvider = null
        }
    }

    @Suppress("DEPRECATION")
    fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val router = if (isExternalPhysicalKeyboardEvent(event.source, event.flags)) boundRouter else null
        val env = if (router != null) envProvider?.invoke() else null
        return if (router == null || env == null) {
            false
        } else {
            when (event.action) {
                KeyEvent.ACTION_DOWN -> router.onKeyDown(event.toExternalKeyDown(), env)
                KeyEvent.ACTION_UP -> router.onKeyUp(
                    ExternalKeyboardKeyUp(
                        deviceId = event.deviceId,
                        keyCode = event.keyCode,
                        eventTimeMs = event.eventTime
                    ),
                    env
                )
                KeyEvent.ACTION_MULTIPLE -> dispatchKeyMultiple(router, event, env)
                else -> false
            }
        }
    }

    fun onHostFocusLost() {
        boundRouter?.onHostFocusLost()
    }

    @Suppress("DEPRECATION")
    private fun dispatchKeyMultiple(
        router: IntegratedHardwareKeyboardRouter,
        event: KeyEvent,
        env: ExternalKeyboardHostEnv
    ): Boolean = router.onKeyMultiple(event.keyCode, event.characters, env)

    private fun KeyEvent.toExternalKeyDown(): ExternalKeyboardKeyDown = ExternalKeyboardKeyDown(
        deviceId = deviceId,
        keyCode = keyCode,
        metaState = metaState,
        repeatCount = repeatCount,
        imeUnicodeChar = getUnicodeChar(metaState),
        terminalUnicodeChar = resolveHardwareTerminalUnicode(this),
        downTimeMs = downTime,
        eventTimeMs = eventTime,
        isAlphabeticKeyboard = isAlphabeticHardwareKeyEvent(this),
        isSoftKeyboardEvent = (flags and KeyEvent.FLAG_SOFT_KEYBOARD) != 0
    )
}

internal fun resolvePrintableCodePointText(unicodeChar: Int): String? {
    val valid = unicodeChar != 0 &&
        (unicodeChar and COMBINING_ACCENT_FLAG) == 0 &&
        Character.isValidCodePoint(unicodeChar) &&
        !Character.isISOControl(unicodeChar)
    return if (valid) String(Character.toChars(unicodeChar)) else null
}

private fun sendDirectTerminalPayload(
    emulator: TerminalEmulator,
    text: String,
    isMultiLine: Boolean,
    terminalCallbacks: ExternalKeyboardTerminalCallbacks,
    duoTarget: IntegratedDuoHardwareTarget?
) {
    val payload = if (isMultiLine) emulator.encodePaste(text) else text.toByteArray(Charsets.UTF_8)
    if (duoTarget == null && terminalCallbacks.hasClassicPreEdit()) {
        terminalCallbacks.onClearClassicPreEdit()
    }
    terminalCallbacks.onKeyboardTyping(isPlainEscape = false)
    emulator.scrollToBottom()
    val unicodeChar = if (!isMultiLine && text.codePointCount(0, text.length) == 1) text.codePointAt(0) else 0
    duoTarget?.recordPassThroughKey(emulator, FIFO_FENCE_MODIFIER_KEYCODE, unicodeChar, 0, payload)
    terminalCallbacks.sendActiveSessionBytes(payload)
}

internal fun hardwareBackspaceHoldToken(deviceId: Int): Long =
    (deviceId.toLong() shl 32) or TerminalKeyCodeMap.KEYCODE_DEL.toLong()

private fun isRecognizedTerminalKey(
    emulator: TerminalEmulator,
    input: ExternalKeyboardKeyDown,
    extraCtrl: Boolean
): Boolean {
    val noMods = !hasAnyModifier(input.metaState, extraCtrl)
    val isPageScroll = input.keyCode == TerminalKeyCodeMap.KEYCODE_PAGE_UP ||
        input.keyCode == TerminalKeyCodeMap.KEYCODE_PAGE_DOWN
    if (noMods && isPageScroll) {
        return true
    }
    val effectiveMeta = if (extraCtrl) {
        input.metaState or TerminalKeyCodeMap.META_CTRL_ON
    } else {
        input.metaState
    }
    val encoded = TerminalSystemImeProcessor.encodeHardwareKeyBytes(
        emulator = emulator,
        keyCode = input.keyCode,
        unicodeChar = input.terminalUnicodeChar,
        metaState = effectiveMeta
    )
    return encoded != null && encoded.isNotEmpty()
}

private fun hasAnyModifier(metaState: Int, extraCtrl: Boolean): Boolean =
    extraCtrl || (metaState and ALL_MODIFIER_META_MASK) != 0

private fun packKey(deviceId: Int, keyCode: Int): Long =
    (deviceId.toLong() shl 32) or (keyCode.toLong() and 0xffffffffL)
