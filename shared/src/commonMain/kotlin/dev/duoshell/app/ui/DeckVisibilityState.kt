/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.duoshell.app.settings.DualScreenRole
import dev.duoshell.terminal.TerminalCursorAnchor

/**
 * Single-screen layout mode tracking whether the deck is inline-docked or detached into a
 * fullscreen-terminal overlay sheet so show/hide cycles never trigger PTY resize/reflow.
 */
enum class SingleScreenDeckMode {
    DOCKED,
    OVERLAY
}

/**
 * Runtime visibility controller for dual-screen secondary presentation dismissal and zero-jitter
 * single-screen overlay deck show/hide transitions.
 */
@Stable
class DeckVisibilityState {
    var dualScreenDeckHidden by mutableStateOf(false)
    var dualScreenBoardActive by mutableStateOf(false)
    var portraitBoardActive by mutableStateOf(false)
    var singleScreenMode by mutableStateOf(SingleScreenDeckMode.DOCKED)
    var singleScreenOverlayVisible by mutableStateOf(false)

    fun isDeckVisible(dualScreenActive: Boolean): Boolean = if (dualScreenActive) {
        !dualScreenDeckHidden
    } else {
        singleScreenMode == SingleScreenDeckMode.DOCKED || singleScreenOverlayVisible
    }

    fun isSingleScreenOverlayActive(dualScreenActive: Boolean): Boolean =
        !dualScreenActive && singleScreenMode == SingleScreenDeckMode.OVERLAY

    /**
     * Hides the deck and returns `true` when the deck transitioned from visible to hidden.
     */
    fun hideDeck(dualScreenActive: Boolean): Boolean = if (dualScreenActive) {
        val wasVisible = !dualScreenDeckHidden
        dualScreenDeckHidden = true
        wasVisible
    } else {
        val wasVisible = isDeckVisible(dualScreenActive = false)
        singleScreenMode = SingleScreenDeckMode.OVERLAY
        singleScreenOverlayVisible = false
        wasVisible
    }

    fun showDeck(dualScreenActive: Boolean) {
        if (dualScreenActive) {
            dualScreenDeckHidden = false
        } else if (singleScreenMode == SingleScreenDeckMode.OVERLAY) {
            singleScreenOverlayVisible = true
        }
    }

    /**
     * Toggles deck visibility and returns `true` when transitioning from visible to hidden.
     */
    fun toggleDeckVisibility(dualScreenActive: Boolean): Boolean = if (isDeckVisible(dualScreenActive)) {
        hideDeck(dualScreenActive)
    } else {
        showDeck(dualScreenActive)
        false
    }

    fun dockSingleScreenDeck() {
        singleScreenMode = SingleScreenDeckMode.DOCKED
        singleScreenOverlayVisible = false
    }
}

/**
 * Resolves whether the Android secondary [android.app.Presentation] window should be shown:
 * dismissing it when the user hides the keyboard or opens a modal requiring the system IME while
 * the deck is on the secondary display, while keeping the E-Ink/external terminal active when the
 * deck is on the primary display.
 */
fun resolveSecondaryPresentationEnabled(
    dualScreenActive: Boolean,
    role: DualScreenRole,
    dualScreenDeckHidden: Boolean,
    systemImeModalOpen: Boolean = false,
    bookReaderSpanActive: Boolean = false
): Boolean {
    if (!dualScreenActive) return false
    if (bookReaderSpanActive) return true
    return when (role) {
        DualScreenRole.TERMINAL_ON_PRIMARY -> !dualScreenDeckHidden && !systemImeModalOpen
        DualScreenRole.TERMINAL_ON_SECONDARY -> true
    }
}

/**
 * Returns whether the dual-screen terminal display should render the top-right overlay control
 * pills (`⌨`, `⇄`, `≡`). Kept enabled for both [DualScreenRole.TERMINAL_ON_PRIMARY] and
 * [DualScreenRole.TERMINAL_ON_SECONDARY] so swapping screens never strands the user without
 * one-tap swap-back, deck visibility, or quick-menu controls on the terminal display.
 */
fun shouldShowDualScreenTerminalControls(dualScreenActive: Boolean, role: DualScreenRole): Boolean {
    if (!dualScreenActive) return false
    return when (role) {
        DualScreenRole.TERMINAL_ON_PRIMARY,
        DualScreenRole.TERMINAL_ON_SECONDARY -> true
    }
}

/**
 * Returns whether a quick tap on the terminal surface should wake DuoShell's hidden deck.
 * Returns `true` only while the deck is currently hidden (dual-screen hidden deck or
 * single-screen fullscreen overlay with the keyboard sheet collapsed), leaving visible decks
 * and open utility boards undisturbed.
 */
fun shouldWakeDeckOnTerminalTap(deckVisibility: DeckVisibilityState, dualScreenActive: Boolean): Boolean =
    !deckVisibility.isDeckVisible(dualScreenActive)

/**
 * Computes pure vertical GPU pan (`translationY = -panPx`) so an overlay keyboard sheet lifts the
 * live cursor line just above the sheet top without mutating PTY rows or firing `SIGWINCH`.
 */
fun resolveOverlayCursorPanPx(
    overlayVisible: Boolean,
    overlayHeightPx: Int,
    viewportHeightPx: Int,
    cursorAnchor: TerminalCursorAnchor?,
    clearancePx: Int = 12
): Float {
    if (!overlayVisible ||
        overlayHeightPx <= 0 ||
        viewportHeightPx <= 0 ||
        cursorAnchor == null ||
        !cursorAnchor.cursorVisible ||
        cursorAnchor.scrolledUp
    ) {
        return 0f
    }
    val visibleBottomPx = (viewportHeightPx - overlayHeightPx - clearancePx.coerceAtLeast(0)).coerceAtLeast(0)
    val overflowPx = cursorAnchor.cursorBottomPx - visibleBottomPx
    if (overflowPx <= 0f) return 0f
    val maxPanPx = minOf(overlayHeightPx.toFloat(), cursorAnchor.cursorTopPx.coerceAtLeast(0f))
    return overflowPx.coerceIn(0f, maxPanPx)
}
