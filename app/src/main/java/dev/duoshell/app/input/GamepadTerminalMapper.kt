/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.input

import android.view.InputDevice
import android.view.KeyEvent
import dev.duoshell.terminal.SpecialKey

/**
 * Semantic action produced from a physical handheld gamepad or D-pad key event.
 */
sealed interface GamepadTerminalAction {
    data class SendSpecialKey(val key: SpecialKey) : GamepadTerminalAction
    data class SendSequence(val sequence: String) : GamepadTerminalAction
    data class ScrollTerminal(val scrollUp: Boolean, val fastPage: Boolean) : GamepadTerminalAction
    data class SetHardwareCtrl(val held: Boolean) : GamepadTerminalAction
    data object ToggleQuickMenu : GamepadTerminalAction
    data object TriggerSecondaryContextAction : GamepadTerminalAction
    data object ConsumedNoOp : GamepadTerminalAction
}

enum class GuardedGamepadAction {
    ESCAPE,
    CTRL_C,
    CTRL_D
}

sealed interface GuardedGamepadDecision {
    data class Armed(val action: GuardedGamepadAction, val expiresInMs: Long) : GuardedGamepadDecision
    data object Allow : GuardedGamepadDecision
}

/**
 * Two-tap / rapid-streak confirmation guard for destructive or mode-exiting gamepad actions
 * (`ESC`, `Ctrl+C`, `Ctrl+D`) so stray thumb presses require an intentional second tap.
 */
class GamepadDangerActionGuard(
    private val armWindowMs: Long = ARM_WINDOW_MS,
    private val streakWindowMs: Long = STREAK_WINDOW_MS
) {
    private var armedAction: GuardedGamepadAction? = null
    private var armedAtMs: Long = Long.MIN_VALUE
    private var lastAllowedAction: GuardedGamepadAction? = null
    private var lastAllowedAtMs: Long = Long.MIN_VALUE

    fun evaluate(action: GuardedGamepadAction, nowMs: Long): GuardedGamepadDecision {
        val inStreak = lastAllowedAction == action &&
            lastAllowedAtMs != Long.MIN_VALUE &&
            nowMs >= lastAllowedAtMs &&
            (nowMs - lastAllowedAtMs) <= streakWindowMs
        val isArmedMatch = armedAction == action &&
            armedAtMs != Long.MIN_VALUE &&
            nowMs >= armedAtMs &&
            (nowMs - armedAtMs) < armWindowMs
        if (inStreak || isArmedMatch) {
            armedAction = null
            armedAtMs = Long.MIN_VALUE
            lastAllowedAction = action
            lastAllowedAtMs = nowMs
            return GuardedGamepadDecision.Allow
        }
        armedAction = action
        armedAtMs = nowMs
        lastAllowedAction = null
        lastAllowedAtMs = Long.MIN_VALUE
        return GuardedGamepadDecision.Armed(action = action, expiresInMs = armWindowMs)
    }

    fun reset() {
        armedAction = null
        armedAtMs = Long.MIN_VALUE
        lastAllowedAction = null
        lastAllowedAtMs = Long.MIN_VALUE
    }

    companion object {
        const val ARM_WINDOW_MS = 1_500L
        const val STREAK_WINDOW_MS = 1_200L
    }
}

fun resolveGuardedGamepadAction(action: GamepadTerminalAction): GuardedGamepadAction? = when {
    action is GamepadTerminalAction.SendSpecialKey && action.key == SpecialKey.ESCAPE ->
        GuardedGamepadAction.ESCAPE
    action is GamepadTerminalAction.SendSequence && action.sequence == "\u0003" ->
        GuardedGamepadAction.CTRL_C
    action is GamepadTerminalAction.SendSequence && action.sequence == "\u0004" ->
        GuardedGamepadAction.CTRL_D
    else -> null
}

data class AnalogTriggerTransition(
    val scrollUp: Boolean,
    val scrollDown: Boolean
)

/**
 * Tracks physical shoulder (`L1/LB` dual-role hardware Ctrl & chord/turbo) and trigger
 * (`L2/LT` scroll up, `R2/RT` scroll down) state across digital key events and analog axis
 * reports without double-firing on initial press when a controller reports both.
 */
class GamepadModifierState {
    var l1Held: Boolean = false
        internal set
    var digitalL2Held: Boolean = false
        internal set
    var analogL2Held: Boolean = false
        internal set
    var digitalR2Held: Boolean = false
        internal set
    var analogR2Held: Boolean = false
        internal set
    private var l2FiredDuringHold: Boolean = false
    private var r2FiredDuringHold: Boolean = false

    val ctrlHeld: Boolean
        get() = l1Held

    fun updateL1(isDown: Boolean): Boolean? {
        if (l1Held == isDown) return null
        l1Held = isDown
        return l1Held
    }

    fun updateDigitalL2(isDown: Boolean, repeatCount: Int): Boolean {
        if (isDown) {
            digitalL2Held = true
            if (repeatCount > 0) return true
            if (!l2FiredDuringHold) {
                l2FiredDuringHold = true
                return true
            }
            return false
        }
        digitalL2Held = false
        if (!analogL2Held) {
            l2FiredDuringHold = false
        }
        return false
    }

    fun updateDigitalR2(isDown: Boolean, repeatCount: Int): Boolean {
        if (isDown) {
            digitalR2Held = true
            if (repeatCount > 0) return true
            if (!r2FiredDuringHold) {
                r2FiredDuringHold = true
                return true
            }
            return false
        }
        digitalR2Held = false
        if (!analogR2Held) {
            r2FiredDuringHold = false
        }
        return false
    }

    fun updateAnalogTriggers(lTrigger: Float, rTrigger: Float): AnalogTriggerTransition {
        var scrollUp = false
        when {
            lTrigger >= TRIGGER_ENGAGE_THRESHOLD -> {
                analogL2Held = true
                if (!l2FiredDuringHold) {
                    l2FiredDuringHold = true
                    scrollUp = true
                }
            }
            lTrigger <= TRIGGER_RELEASE_THRESHOLD -> {
                analogL2Held = false
                if (!digitalL2Held) {
                    l2FiredDuringHold = false
                }
            }
        }

        var scrollDown = false
        when {
            rTrigger >= TRIGGER_ENGAGE_THRESHOLD -> {
                analogR2Held = true
                if (!r2FiredDuringHold) {
                    r2FiredDuringHold = true
                    scrollDown = true
                }
            }
            rTrigger <= TRIGGER_RELEASE_THRESHOLD -> {
                analogR2Held = false
                if (!digitalR2Held) {
                    r2FiredDuringHold = false
                }
            }
        }
        return AnalogTriggerTransition(scrollUp = scrollUp, scrollDown = scrollDown)
    }

    fun reset() {
        l1Held = false
        digitalL2Held = false
        analogL2Held = false
        digitalR2Held = false
        analogR2Held = false
        l2FiredDuringHold = false
        r2FiredDuringHold = false
    }

    companion object {
        const val TRIGGER_ENGAGE_THRESHOLD = 0.55f
        const val TRIGGER_RELEASE_THRESHOLD = 0.25f
    }
}

private val DIRECT_GAMEPAD_SPECIAL_KEYS: Map<Int, SpecialKey> = mapOf(
    KeyEvent.KEYCODE_DPAD_UP to SpecialKey.UP,
    KeyEvent.KEYCODE_DPAD_DOWN to SpecialKey.DOWN,
    KeyEvent.KEYCODE_DPAD_RIGHT to SpecialKey.RIGHT,
    KeyEvent.KEYCODE_DPAD_LEFT to SpecialKey.LEFT,
    KeyEvent.KEYCODE_BUTTON_A to SpecialKey.ENTER,
    KeyEvent.KEYCODE_BUTTON_B to SpecialKey.ESCAPE,
    KeyEvent.KEYCODE_BUTTON_X to SpecialKey.BACKSPACE
)

private val L1_CHORD_GAMEPAD_SPECIAL_KEYS: Map<Int, SpecialKey> = mapOf(
    KeyEvent.KEYCODE_DPAD_UP to SpecialKey.PAGE_UP,
    KeyEvent.KEYCODE_DPAD_DOWN to SpecialKey.PAGE_DOWN,
    KeyEvent.KEYCODE_DPAD_RIGHT to SpecialKey.END,
    KeyEvent.KEYCODE_DPAD_LEFT to SpecialKey.HOME
)

private val DIRECT_GAMEPAD_SEQUENCES: Map<Int, String> = mapOf(
    KeyEvent.KEYCODE_BUTTON_Y to " "
)

private val L1_CHORD_GAMEPAD_SEQUENCES: Map<Int, String> = mapOf(
    KeyEvent.KEYCODE_BUTTON_A to "\u0004",
    KeyEvent.KEYCODE_BUTTON_B to "\u0003",
    KeyEvent.KEYCODE_BUTTON_X to "\u0017",
    KeyEvent.KEYCODE_BUTTON_Y to "\u000c"
)

private val GUARDED_DIRECT_KEYCODES: Set<Int> = setOf(KeyEvent.KEYCODE_BUTTON_B)
private val GUARDED_L1_KEYCODES: Set<Int> = setOf(KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B)

private val MAPPED_GAMEPAD_KEYCODES: Set<Int> = DIRECT_GAMEPAD_SPECIAL_KEYS.keys +
    DIRECT_GAMEPAD_SEQUENCES.keys +
    setOf(
        KeyEvent.KEYCODE_BUTTON_L1,
        KeyEvent.KEYCODE_BUTTON_R1,
        KeyEvent.KEYCODE_BUTTON_L2,
        KeyEvent.KEYCODE_BUTTON_R2,
        KeyEvent.KEYCODE_BUTTON_START,
        KeyEvent.KEYCODE_BUTTON_SELECT
    )

private const val TMUX_PREFIX_CTRL_B = "\u0002"

/**
 * Returns whether [source] identifies an attached gamepad, joystick, or standalone D-pad controller,
 * excluding standard USB/Bluetooth hardware keyboards that also carry directional keys.
 */
fun isGamepadInputSource(source: Int): Boolean {
    val hasGamepad = (source and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
    val hasJoystick = (source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
    val hasPureDpad = (source and InputDevice.SOURCE_DPAD) == InputDevice.SOURCE_DPAD &&
        (source and InputDevice.SOURCE_KEYBOARD) != InputDevice.SOURCE_KEYBOARD
    return hasGamepad || hasJoystick || hasPureDpad
}

private fun mapShoulderOrTriggerKeyEvent(
    keyCode: Int,
    isKeyDown: Boolean,
    repeatCount: Int,
    modifierState: GamepadModifierState
): GamepadTerminalAction? = when (keyCode) {
    KeyEvent.KEYCODE_BUTTON_L1 -> {
        val changed = modifierState.updateL1(isDown = isKeyDown)
        if (changed != null) GamepadTerminalAction.SetHardwareCtrl(changed) else GamepadTerminalAction.ConsumedNoOp
    }
    KeyEvent.KEYCODE_BUTTON_R1 -> when {
        !isKeyDown -> GamepadTerminalAction.ConsumedNoOp
        repeatCount == 0 -> GamepadTerminalAction.SendSequence(TMUX_PREFIX_CTRL_B)
        else -> GamepadTerminalAction.ConsumedNoOp
    }
    KeyEvent.KEYCODE_BUTTON_L2 -> {
        val fire = modifierState.updateDigitalL2(isDown = isKeyDown, repeatCount = repeatCount)
        if (fire) {
            GamepadTerminalAction.ScrollTerminal(scrollUp = true, fastPage = modifierState.l1Held)
        } else {
            GamepadTerminalAction.ConsumedNoOp
        }
    }
    KeyEvent.KEYCODE_BUTTON_R2 -> {
        val fire = modifierState.updateDigitalR2(isDown = isKeyDown, repeatCount = repeatCount)
        if (fire) {
            GamepadTerminalAction.ScrollTerminal(scrollUp = false, fastPage = modifierState.l1Held)
        } else {
            GamepadTerminalAction.ConsumedNoOp
        }
    }
    else -> null
}

/**
 * Translates a physical gamepad [keyCode] event into a [GamepadTerminalAction], returning `null`
 * if the button is unmapped so system defaults (such as Volume keys) remain unaffected.
 */
fun mapGamepadKeyEvent(
    keyCode: Int,
    isKeyDown: Boolean,
    repeatCount: Int,
    modifierState: GamepadModifierState
): GamepadTerminalAction? {
    mapShoulderOrTriggerKeyEvent(
        keyCode = keyCode,
        isKeyDown = isKeyDown,
        repeatCount = repeatCount,
        modifierState = modifierState
    )?.let { return it }
    if (!isKeyDown) {
        return if (keyCode in MAPPED_GAMEPAD_KEYCODES) GamepadTerminalAction.ConsumedNoOp else null
    }
    return mapGamepadKeyDown(
        keyCode = keyCode,
        l1Held = modifierState.l1Held,
        repeatCount = repeatCount
    )
}

private fun isGuardedRepeatPress(keyCode: Int, l1Held: Boolean, repeatCount: Int): Boolean =
    repeatCount > 0 && (if (l1Held) keyCode in GUARDED_L1_KEYCODES else keyCode in GUARDED_DIRECT_KEYCODES)

private fun mapGamepadKeyDown(keyCode: Int, l1Held: Boolean, repeatCount: Int): GamepadTerminalAction? {
    if (isGuardedRepeatPress(keyCode, l1Held, repeatCount)) {
        return GamepadTerminalAction.ConsumedNoOp
    }
    val specialKeyTable = if (l1Held) L1_CHORD_GAMEPAD_SPECIAL_KEYS else DIRECT_GAMEPAD_SPECIAL_KEYS
    specialKeyTable[keyCode]?.let { specialKey ->
        return GamepadTerminalAction.SendSpecialKey(specialKey)
    }
    val seqTable = if (l1Held) L1_CHORD_GAMEPAD_SEQUENCES else DIRECT_GAMEPAD_SEQUENCES
    seqTable[keyCode]?.let { seq ->
        return GamepadTerminalAction.SendSequence(seq)
    }
    return when (keyCode) {
        KeyEvent.KEYCODE_BUTTON_START ->
            if (repeatCount == 0) GamepadTerminalAction.ToggleQuickMenu else GamepadTerminalAction.ConsumedNoOp
        KeyEvent.KEYCODE_BUTTON_SELECT ->
            if (repeatCount == 0) GamepadTerminalAction.TriggerSecondaryContextAction else GamepadTerminalAction.ConsumedNoOp
        else -> null
    }
}

private const val CTRL_ASCII_MIN = 0x01
private const val CTRL_ASCII_MAX = 0x1A

/**
 * Returns true when a physical gamepad action sends a standalone ASCII Ctrl byte (^A..^Z)
 * or terminal ESC so local IME switches back to English (matching touchscreen ^B/^C/^D/^W/^L/ESC).
 * Multi-byte self-contained sequences (e.g. stick `^b p` / `^b n`) stay excluded.
 */
fun shouldGamepadActionSwitchImeToEnglish(action: GamepadTerminalAction): Boolean = when (action) {
    is GamepadTerminalAction.SendSequence ->
        action.sequence.length == 1 && action.sequence[0].code in CTRL_ASCII_MIN..CTRL_ASCII_MAX
    is GamepadTerminalAction.SendSpecialKey -> action.key == SpecialKey.ESCAPE
    else -> false
}

/**
 * Returns true when a gamepad action interrupts/terminates the remote foreground command (^C / ^D),
 * matching touchscreen Ctrl key handling that clears stale password-prompt IME bypass state.
 */
fun shouldGamepadActionClearPasswordPromptTaint(action: GamepadTerminalAction): Boolean =
    action is GamepadTerminalAction.SendSequence &&
        (action.sequence == "\u0003" || action.sequence == "\u0004")
