/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ime.duo

import dev.duoime.core.model.KeyAction
import dev.duoime.core.protocol.ExtensionToolbarButton
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.platform.MonotonicClock
import dev.duoshell.app.platform.SharedLock
import dev.duoshell.app.platform.sharedSynchronized
import dev.duoshell.terminal.TerminalEmulator

data class IntegratedExtensionRouterHooks(
    val emulatorProvider: () -> TerminalEmulator?,
    val hasActiveModifier: () -> Boolean,
    val isSelectionActive: () -> Boolean,
    val dispatchGuardedKey: (keyCode: Int, onPassThrough: () -> Unit) -> Unit,
    val dispatchExtensionButton: (ExtensionToolbarButton) -> Unit,
    val dispatchKeyAction: (KeyAction) -> Unit,
    val sendTerminalKey: (keyCode: Int) -> Unit,
    val setLanguageEnglish: () -> Unit
)

/**
 * Cross-platform router for DuoShell's Integrated DuoIME extension bar buttons and One-Handed
 * SideRail actions:
 * - **S1 two-stage ESC**: routes `esc` through `dispatchGuardedKey(KEYCODE_ESCAPE)`, consuming
 *   pre-edit / handwriting candidates first, then sending `0x1B` + switching to `ENGLISH`.
 * - **S1 tri-state PgUp / PgDn**: routes `pgup` / `pgdn` with dynamic repeat throttling (`180ms`
 *   when candidate selection is active vs `55ms` for local scrollback), locally scrolling non-TUI
 *   terminal history or forwarding PTY `PageUp`/`PageDown` in TUI screens after `scrollToBottom()`.
 * - **S3 OneHandedSideRail FIFO sync**: funnels side-rail symbols, `ESC`, and `^C`/`^A` through
 *   DuoIME's actor queue so side-rail taps never overtake queued pinyin strokes.
 */
class IntegratedExtensionButtonRouter(
    private val hooks: IntegratedExtensionRouterHooks,
    private val clockMs: () -> Long = MonotonicClock::nowMs
) {
    private val lock = SharedLock()
    private var lastPageButtonId: String? = null
    private var lastPageDispatchMs: Long = Long.MIN_VALUE

    fun handleExtensionButton(button: ExtensionToolbarButton) {
        when (button.id) {
            DuoShellTerminalExtensionSpec.BUTTON_ESC_ID -> {
                resetPageThrottle()
                if (hooks.hasActiveModifier()) {
                    hooks.dispatchExtensionButton(button)
                } else {
                    dispatchGuardedEscape()
                }
            }
            DuoShellTerminalExtensionSpec.BUTTON_PGUP_ID,
            DuoShellTerminalExtensionSpec.BUTTON_PGDN_ID -> handlePageButton(button)
            else -> {
                resetPageThrottle()
                hooks.dispatchExtensionButton(button)
            }
        }
    }

    fun dispatchSideRailKey(spec: KeySpec) {
        resetPageThrottle()
        when {
            spec.action.startsWith("ASCII_SYMBOL:") -> {
                val sym = spec.action.removePrefix("ASCII_SYMBOL:")
                if (sym.isNotEmpty()) {
                    hooks.dispatchKeyAction(KeyAction.Text(sym))
                }
            }
            spec.action == "SPECIAL:ESCAPE" -> dispatchGuardedEscape()
            spec.action.startsWith("CTRL_CHAR:") -> {
                val ch = spec.action.removePrefix("CTRL_CHAR:").firstOrNull()?.lowercaseChar()
                if (ch != null && ch in 'a'..'z') {
                    hooks.dispatchKeyAction(
                        KeyAction.Code(
                            keyCode = TerminalKeyCodeMap.KEYCODE_A + (ch - 'a'),
                            metaState = TerminalKeyCodeMap.META_CTRL_ON
                        )
                    )
                }
            }
        }
    }

    private fun handlePageButton(button: ExtensionToolbarButton) {
        if (hooks.hasActiveModifier()) {
            resetPageThrottle()
            hooks.dispatchExtensionButton(button)
            return
        }
        val minGapMs = if (hooks.isSelectionActive()) {
            CANDIDATE_PAGE_THROTTLE_MS
        } else {
            TERMINAL_SCROLL_THROTTLE_MS
        }
        val nowMs = clockMs()
        val allowed = sharedSynchronized(lock) {
            val throttled = lastPageButtonId == button.id &&
                lastPageDispatchMs != Long.MIN_VALUE &&
                nowMs >= lastPageDispatchMs &&
                (nowMs - lastPageDispatchMs) < minGapMs
            if (!throttled) {
                lastPageButtonId = button.id
                lastPageDispatchMs = nowMs
            }
            !throttled
        }
        if (!allowed) return
        val isPageUp = button.id == DuoShellTerminalExtensionSpec.BUTTON_PGUP_ID
        val keyCode = if (isPageUp) TerminalKeyCodeMap.KEYCODE_PAGE_UP else TerminalKeyCodeMap.KEYCODE_PAGE_DOWN
        hooks.dispatchGuardedKey(keyCode) {
            handleIdlePageTurn(isPageUp = isPageUp, keyCode = keyCode)
        }
    }

    private fun handleIdlePageTurn(isPageUp: Boolean, keyCode: Int) {
        val emulator = hooks.emulatorProvider() ?: return
        if (!emulator.isTuiModeActive) {
            val pageLines = (emulator.rows - 2).coerceAtLeast(1)
            emulator.scrollBy(if (isPageUp) pageLines else -pageLines)
        } else {
            emulator.scrollToBottom()
            hooks.sendTerminalKey(keyCode)
        }
    }

    private fun dispatchGuardedEscape() {
        hooks.dispatchGuardedKey(TerminalKeyCodeMap.KEYCODE_ESCAPE) {
            hooks.sendTerminalKey(TerminalKeyCodeMap.KEYCODE_ESCAPE)
            hooks.setLanguageEnglish()
        }
    }

    private fun resetPageThrottle() {
        sharedSynchronized(lock) {
            lastPageButtonId = null
            lastPageDispatchMs = Long.MIN_VALUE
        }
    }

    companion object {
        const val CANDIDATE_PAGE_THROTTLE_MS: Long = 180L
        const val TERMINAL_SCROLL_THROTTLE_MS: Long = 55L
    }
}
