/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ios

import androidx.compose.runtime.Stable
import dev.duoshell.app.ui.DeckVisibilityState
import dev.duoshell.app.ui.SingleScreenDeckMode
import dev.duoshell.app.ui.shouldWakeDeckOnTerminalTap

/**
 * Bridges DuoShell's shared [DeckVisibilityState] with iOS physical hardware-keyboard (`GCKeyboard`)
 * auto-collapse while preserving one-tap manual overrides.
 */
@Stable
internal class IosDeckVisibilityHost(
    val state: DeckVisibilityState = DeckVisibilityState()
) {
    private var savedPreAutoHideState: Pair<SingleScreenDeckMode, Boolean>? = null

    fun applyHardwareKeyboardAutoHide(autoHide: Boolean) {
        if (autoHide) {
            if (savedPreAutoHideState == null) {
                savedPreAutoHideState = state.singleScreenMode to state.singleScreenOverlayVisible
            }
            state.hideDeck(dualScreenActive = false)
        } else {
            savedPreAutoHideState?.let { (prevMode, prevVisible) ->
                state.singleScreenMode = prevMode
                state.singleScreenOverlayVisible = prevVisible
                savedPreAutoHideState = null
            }
        }
    }

    fun isDeckVisible(): Boolean = state.isDeckVisible(dualScreenActive = false)

    fun isSingleScreenOverlayActive(): Boolean = state.isSingleScreenOverlayActive(dualScreenActive = false)

    fun hideDeck(hwKeyboardAutoHide: Boolean) {
        if (hwKeyboardAutoHide) savedPreAutoHideState = null
        state.hideDeck(dualScreenActive = false)
    }

    fun toggleDeckVisibility(hwKeyboardAutoHide: Boolean) {
        if (hwKeyboardAutoHide) savedPreAutoHideState = null
        state.toggleDeckVisibility(dualScreenActive = false)
    }

    fun dockSingleScreenDeck(hwKeyboardAutoHide: Boolean) {
        if (hwKeyboardAutoHide) savedPreAutoHideState = null
        state.dockSingleScreenDeck()
    }

    fun onTerminalTap(hwKeyboardAutoHide: Boolean) {
        if (!hwKeyboardAutoHide && shouldWakeDeckOnTerminalTap(state, dualScreenActive = false)) {
            state.showDeck(dualScreenActive = false)
        }
    }
}
