/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ime.duo

import dev.duoime.core.model.CandidateNavAction
import dev.duoshell.app.input.GamepadTerminalAction
import dev.duoshell.app.input.LeftStickCandidateAction
import dev.duoshell.terminal.SpecialKey

/**
 * Pure-JVM routing helpers bridging DuoShell's gamepad & left-stick input into DuoIME's
 * actor-serialized [dev.duoime.embed.KeyboardController.dispatchNav].
 *
 * Invariants:
 * - Only candidate-navigable actions (`D-Pad`, `L1+D-Pad` paging `PAGE_UP`/`PAGE_DOWN`/`HOME`/`END`,
 *   `A`/`Y` commit, `B` cancel, `X` backspace) route through `dispatchNav`.
 * - Shoulder/trigger/chord/menu actions (`L1`, `R1`, `L2`, `R2`, `Start`, `Select`, `L1+ABXY`,
 *   `^B`, `^C`, `^D`, `Tab`) return `null` so they bypass candidate nav directly.
 */
object DuoImeGamepadBridge {
    private val SPECIAL_KEY_NAV_MAP: Map<SpecialKey, CandidateNavAction> = mapOf(
        SpecialKey.LEFT to CandidateNavAction.MoveLeft,
        SpecialKey.RIGHT to CandidateNavAction.MoveRight,
        SpecialKey.UP to CandidateNavAction.MoveUp,
        SpecialKey.DOWN to CandidateNavAction.MoveDown,
        SpecialKey.PAGE_UP to CandidateNavAction.PagePrev,
        SpecialKey.HOME to CandidateNavAction.PagePrev,
        SpecialKey.PAGE_DOWN to CandidateNavAction.PageNext,
        SpecialKey.END to CandidateNavAction.PageNext,
        SpecialKey.ENTER to CandidateNavAction.CommitHighlighted,
        SpecialKey.ESCAPE to CandidateNavAction.Cancel,
        SpecialKey.BACKSPACE to CandidateNavAction.Backspace
    )

    fun mapGamepadActionToCandidateNav(action: GamepadTerminalAction): CandidateNavAction? = when (action) {
        is GamepadTerminalAction.SendSpecialKey -> SPECIAL_KEY_NAV_MAP[action.key]
        is GamepadTerminalAction.SendSequence -> if (action.sequence == " ") {
            CandidateNavAction.CommitHighlighted
        } else {
            null
        }
        else -> null
    }

    fun mapLeftStickActionToCandidateNav(action: LeftStickCandidateAction): CandidateNavAction = when (action) {
        LeftStickCandidateAction.EXPAND -> CandidateNavAction.Expand
        LeftStickCandidateAction.COLLAPSE -> CandidateNavAction.Collapse
        LeftStickCandidateAction.MOVE_LEFT -> CandidateNavAction.MoveLeft
        LeftStickCandidateAction.MOVE_RIGHT -> CandidateNavAction.MoveRight
    }

    /**
     * Routes [action] through [dispatchNav] when candidate-navigable, guaranteeing atomic
     * `selection active -> danger guard -> switch EN -> send terminal` ordering:
     * - If the controller actor consumes the nav action while selection is active, [onTerminalPassThrough]
     *   is NOT called.
     * - [onSelectionActiveFeedback] runs only when [selectionActiveHint] is true (so an idle
     *   two-tap danger guard like `ESC` is never cleared prematurely before the asynchronous
     *   [onTerminalPassThrough] callback runs).
     * - If selection is idle on the actor thread, [onTerminalPassThrough] runs on the sink
     *   dispatcher with full danger guard, switch-to-EN, terminal send, and HUD feedback.
     */
    fun dispatchAction(
        action: GamepadTerminalAction,
        selectionActiveHint: Boolean,
        dispatchNav: (CandidateNavAction, () -> Unit) -> Unit,
        onSelectionActiveFeedback: () -> Unit,
        onTerminalPassThrough: () -> Unit
    ) {
        val navAction = mapGamepadActionToCandidateNav(action)
        if (navAction == null) {
            onTerminalPassThrough()
            return
        }
        if (selectionActiveHint) {
            onSelectionActiveFeedback()
        }
        dispatchNav(navAction) {
            onTerminalPassThrough()
        }
    }
}
