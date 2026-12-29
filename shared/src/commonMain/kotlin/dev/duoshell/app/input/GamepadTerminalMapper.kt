/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.input

import dev.duoshell.terminal.SpecialKey
import dev.duoshell.terminal.TerminalEmulator

/**
 * Platform-neutral physical gamepad button identifier shared by Android (`KeyEvent.KEYCODE_*`)
 * and Apple (`GCController` / `GCExtendedGamepad` / `GCMicroGamepad`).
 */
enum class GamepadButton {
    DPAD_UP,
    DPAD_DOWN,
    DPAD_LEFT,
    DPAD_RIGHT,
    BUTTON_A,
    BUTTON_B,
    BUTTON_X,
    BUTTON_Y,
    BUTTON_L1,
    BUTTON_R1,
    BUTTON_L2,
    BUTTON_R2,
    BUTTON_START,
    BUTTON_SELECT
}

/**
 * Semantic action produced from a physical handheld gamepad or D-pad button event.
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
 * (`L2/LT` scroll up, `R2/RT` scroll down) state across digital button events and analog axis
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

    @Suppress("ReturnCount")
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

    @Suppress("ReturnCount")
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

private val DIRECT_GAMEPAD_SPECIAL_KEYS: Map<GamepadButton, SpecialKey> = mapOf(
    GamepadButton.DPAD_UP to SpecialKey.UP,
    GamepadButton.DPAD_DOWN to SpecialKey.DOWN,
    GamepadButton.DPAD_RIGHT to SpecialKey.RIGHT,
    GamepadButton.DPAD_LEFT to SpecialKey.LEFT,
    GamepadButton.BUTTON_A to SpecialKey.ENTER,
    GamepadButton.BUTTON_B to SpecialKey.ESCAPE,
    GamepadButton.BUTTON_X to SpecialKey.BACKSPACE
)

private val L1_CHORD_GAMEPAD_SPECIAL_KEYS: Map<GamepadButton, SpecialKey> = mapOf(
    GamepadButton.DPAD_UP to SpecialKey.PAGE_UP,
    GamepadButton.DPAD_DOWN to SpecialKey.PAGE_DOWN,
    GamepadButton.DPAD_RIGHT to SpecialKey.END,
    GamepadButton.DPAD_LEFT to SpecialKey.HOME
)

private val DIRECT_GAMEPAD_SEQUENCES: Map<GamepadButton, String> = mapOf(
    GamepadButton.BUTTON_Y to " "
)

private val L1_CHORD_GAMEPAD_SEQUENCES: Map<GamepadButton, String> = mapOf(
    GamepadButton.BUTTON_A to "\u0004",
    GamepadButton.BUTTON_B to "\u0003",
    GamepadButton.BUTTON_X to "\u0017",
    GamepadButton.BUTTON_Y to "\u000c"
)

private val GUARDED_DIRECT_BUTTONS: Set<GamepadButton> = setOf(GamepadButton.BUTTON_B)
private val GUARDED_L1_BUTTONS: Set<GamepadButton> = setOf(GamepadButton.BUTTON_A, GamepadButton.BUTTON_B)

private const val TMUX_PREFIX_CTRL_B = "\u0002"

private fun mapShoulderOrTriggerButton(
    button: GamepadButton,
    isKeyDown: Boolean,
    repeatCount: Int,
    modifierState: GamepadModifierState
): GamepadTerminalAction? = when (button) {
    GamepadButton.BUTTON_L1 -> {
        val changed = modifierState.updateL1(isDown = isKeyDown)
        if (changed != null) GamepadTerminalAction.SetHardwareCtrl(changed) else GamepadTerminalAction.ConsumedNoOp
    }
    GamepadButton.BUTTON_R1 -> when {
        !isKeyDown -> GamepadTerminalAction.ConsumedNoOp
        repeatCount == 0 -> GamepadTerminalAction.SendSequence(TMUX_PREFIX_CTRL_B)
        else -> GamepadTerminalAction.ConsumedNoOp
    }
    GamepadButton.BUTTON_L2 -> {
        val fire = modifierState.updateDigitalL2(isDown = isKeyDown, repeatCount = repeatCount)
        if (fire) {
            GamepadTerminalAction.ScrollTerminal(scrollUp = true, fastPage = modifierState.l1Held)
        } else {
            GamepadTerminalAction.ConsumedNoOp
        }
    }
    GamepadButton.BUTTON_R2 -> {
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
 * Single-source translator mapping a platform-neutral [GamepadButton] transition into a
 * [GamepadTerminalAction].
 */
@Suppress("ReturnCount")
fun mapGamepadButton(
    button: GamepadButton,
    isKeyDown: Boolean,
    repeatCount: Int = 0,
    modifierState: GamepadModifierState
): GamepadTerminalAction {
    mapShoulderOrTriggerButton(
        button = button,
        isKeyDown = isKeyDown,
        repeatCount = repeatCount,
        modifierState = modifierState
    )?.let { return it }
    if (!isKeyDown) {
        return GamepadTerminalAction.ConsumedNoOp
    }
    return mapGamepadButtonDown(
        button = button,
        l1Held = modifierState.l1Held,
        repeatCount = repeatCount
    )
}

@Suppress("ReturnCount")
private fun mapGamepadButtonDown(button: GamepadButton, l1Held: Boolean, repeatCount: Int): GamepadTerminalAction {
    val guardedButtons = if (l1Held) GUARDED_L1_BUTTONS else GUARDED_DIRECT_BUTTONS
    if (repeatCount > 0 && button in guardedButtons) {
        return GamepadTerminalAction.ConsumedNoOp
    }
    val specialKeyTable = if (l1Held) L1_CHORD_GAMEPAD_SPECIAL_KEYS else DIRECT_GAMEPAD_SPECIAL_KEYS
    specialKeyTable[button]?.let { specialKey ->
        return GamepadTerminalAction.SendSpecialKey(specialKey)
    }
    val seqTable = if (l1Held) L1_CHORD_GAMEPAD_SEQUENCES else DIRECT_GAMEPAD_SEQUENCES
    seqTable[button]?.let { seq ->
        return GamepadTerminalAction.SendSequence(seq)
    }
    return when (button) {
        GamepadButton.BUTTON_START ->
            if (repeatCount == 0) GamepadTerminalAction.ToggleQuickMenu else GamepadTerminalAction.ConsumedNoOp
        GamepadButton.BUTTON_SELECT ->
            if (repeatCount == 0) {
                GamepadTerminalAction.TriggerSecondaryContextAction
            } else {
                GamepadTerminalAction.ConsumedNoOp
            }
        else -> GamepadTerminalAction.ConsumedNoOp
    }
}

private val NORMAL_SPECIAL_KEY_SEQUENCES: Map<SpecialKey, String> = mapOf(
    SpecialKey.UP to "\u001B[A",
    SpecialKey.DOWN to "\u001B[B",
    SpecialKey.RIGHT to "\u001B[C",
    SpecialKey.LEFT to "\u001B[D",
    SpecialKey.HOME to "\u001B[H",
    SpecialKey.END to "\u001B[F",
    SpecialKey.PAGE_UP to "\u001B[5~",
    SpecialKey.PAGE_DOWN to "\u001B[6~",
    SpecialKey.ENTER to "\r",
    SpecialKey.ESCAPE to "\u001B",
    SpecialKey.BACKSPACE to "\u007F",
    SpecialKey.TAB to "\t",
    SpecialKey.DELETE to "\u001B[3~",
    SpecialKey.INSERT to "\u001B[2~"
)

private val APP_CURSOR_SPECIAL_KEY_SEQUENCES: Map<SpecialKey, String> = mapOf(
    SpecialKey.UP to "\u001BOA",
    SpecialKey.DOWN to "\u001BOB",
    SpecialKey.RIGHT to "\u001BOC",
    SpecialKey.LEFT to "\u001BOD",
    SpecialKey.HOME to "\u001BOH",
    SpecialKey.END to "\u001BOF"
)

/**
 * Encodes a terminal-sending [GamepadTerminalAction] (`SendSpecialKey` or `SendSequence`) through
 * the live [emulator]'s [TerminalEmulator.encodeSpecialKey], honoring all negotiated terminal
 * modes (including Kitty keyboard disambiguation `ESC[>1u` and DECCKM `applicationCursorKeys`).
 */
fun encodeGamepadActionBytes(action: GamepadTerminalAction, emulator: TerminalEmulator): ByteArray? = when (action) {
    is GamepadTerminalAction.SendSequence -> action.sequence.encodeToByteArray()
    is GamepadTerminalAction.SendSpecialKey -> emulator.encodeSpecialKey(action.key)
    else -> null
}

/**
 * Encodes a terminal-sending [GamepadTerminalAction] (`SendSpecialKey` or `SendSequence`) into
 * VT100/xterm bytes respecting DECCKM (`applicationCursorKeys`), returning `null` for non-byte
 * actions (`ScrollTerminal`, `SetHardwareCtrl`, `ToggleQuickMenu`, etc.).
 */
fun encodeGamepadActionBytes(action: GamepadTerminalAction, applicationCursorKeys: Boolean = false): ByteArray? =
    when (action) {
        is GamepadTerminalAction.SendSequence -> action.sequence.encodeToByteArray()
        is GamepadTerminalAction.SendSpecialKey -> {
            val seq = (if (applicationCursorKeys) APP_CURSOR_SPECIAL_KEY_SEQUENCES[action.key] else null)
                ?: NORMAL_SPECIAL_KEY_SEQUENCES.getValue(action.key)
            seq.encodeToByteArray()
        }
        else -> null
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
 * Resolves a [GamepadTerminalAction.ScrollTerminal] into signed scrollback lines (`+` up into
 * history, `-` down toward live prompt), or `0` for non-scroll actions.
 */
fun resolveGamepadScrollDeltaLines(action: GamepadTerminalAction, fastPageLines: Int, normalLines: Int): Int =
    when (action) {
        is GamepadTerminalAction.ScrollTerminal -> {
            val magnitude = if (action.fastPage) fastPageLines else normalLines
            if (action.scrollUp) magnitude else -magnitude
        }
        else -> 0
    }

/** Returns true when [action] is [GamepadTerminalAction.ToggleQuickMenu]. */
fun isGamepadToggleQuickMenu(action: GamepadTerminalAction): Boolean = action is GamepadTerminalAction.ToggleQuickMenu

/**
 * Returns true when a gamepad action interrupts/terminates the remote foreground command (^C / ^D),
 * matching touchscreen Ctrl key handling that clears stale password-prompt IME bypass state.
 */
fun shouldGamepadActionClearPasswordPromptTaint(action: GamepadTerminalAction): Boolean =
    action is GamepadTerminalAction.SendSequence &&
        (action.sequence == "\u0003" || action.sequence == "\u0004")
