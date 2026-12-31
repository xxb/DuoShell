/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.ui.components.BoundT9SymbolPanel
import dev.duoshell.app.ui.components.DeckKeypadImeOverlay
import dev.duoshell.app.ui.components.DeckKeypadImeOverlayConfig
import dev.duoshell.app.ui.components.ModifierIndicatorState
import dev.duoshell.app.ui.components.resolveT9HiddenLeftColumnRowCount

@Immutable
data class SharedClassicKeypadState(
    val keypadRows: List<List<KeySpec>>,
    val modifiers: ModifierIndicatorState,
    val imeSnapshot: LiteEngineSnapshot,
    val showT9SymbolPanel: Boolean,
    val t9ModeActive: Boolean,
    val heightDp: Float? = null,
    val rowHeightWeights: List<Float> = emptyList(),
    val showExpandedGrid: Boolean = true,
    val occludeOnExpanded: Boolean = true,
    val verticalPaddingDp: Dp = 2.dp
)

/**
 * Shared classic/T9 ortholinear keypad surface switching between the T9 symbol panel and the
 * multi-touch deck grid overlaid with [DeckKeypadImeOverlay].
 */
@Composable
fun SharedClassicKeypadArea(
    state: SharedClassicKeypadState,
    candidateCallbacks: DeckCandidateActions,
    gridBindings: DeckKeyGridBindings,
    modifier: Modifier = Modifier
) {
    if (state.showT9SymbolPanel) {
        BoundT9SymbolPanel(
            activeCategory = state.modifiers.t9SymbolCategory,
            heightDp = state.heightDp,
            gridBindings = gridBindings,
            modifier = modifier
        )
        return
    }
    val hiddenLeftRows = resolveT9HiddenLeftColumnRowCount(
        t9ModeActive = state.t9ModeActive,
        imeSnapshot = state.imeSnapshot
    )
    val boxModifier = modifier
        .fillMaxWidth()
        .let { if (state.heightDp != null) it.height(state.heightDp.dp) else it }
        .padding(horizontal = 2.dp, vertical = state.verticalPaddingDp)
    Box(modifier = boxModifier) {
        BoundMultiTouchDeckGrid(
            rows = state.keypadRows,
            modifiers = state.modifiers,
            bindings = gridBindings,
            layoutOptions = DeckGridLayoutOptions(
                rowHeightWeights = state.rowHeightWeights,
                hiddenLeftColumnRowCount = hiddenLeftRows,
                occluded = state.occludeOnExpanded &&
                    state.imeSnapshot.hasPreEdit &&
                    state.imeSnapshot.isExpandedWindow
            )
        )
        DeckKeypadImeOverlay(
            config = DeckKeypadImeOverlayConfig(
                imeSnapshot = state.imeSnapshot,
                t9ModeActive = state.t9ModeActive,
                showExpandedGrid = state.showExpandedGrid,
                rowHeightWeights = state.rowHeightWeights
            ),
            callbacks = candidateCallbacks,
            gridBindings = gridBindings
        )
    }
}
