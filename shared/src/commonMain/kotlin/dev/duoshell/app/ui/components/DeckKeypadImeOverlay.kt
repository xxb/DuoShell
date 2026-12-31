/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.duoshell.app.ui.DeckCandidateActions
import dev.duoshell.app.ui.DeckKeyGridBindings

/**
 * Shared keypad overlay rendering either the one-shot 4-row candidate grid, the highlighted
 * full-height T9 vertical Pinyin selector during composing, or the idle WeChat-style scrollable
 * symbol rail above the bottom-left symbol key.
 */
@Composable
fun BoxScope.DeckKeypadImeOverlay(
    config: DeckKeypadImeOverlayConfig,
    callbacks: DeckCandidateActions,
    gridBindings: DeckKeyGridBindings
) {
    val snap = config.imeSnapshot
    if (config.showExpandedGrid && snap.hasPreEdit && snap.isExpandedWindow) {
        CandidateExpandedFourRowGrid(
            imeSnapshot = snap,
            callbacks = callbacks,
            modifier = Modifier.matchParentSize()
        )
        return
    }
    if (!config.t9ModeActive) return
    val hasSyllables = snap.hasPreEdit &&
        (snap.lockedT9Syllables.isNotEmpty() || snap.t9SyllableOptions.isNotEmpty())
    BoxWithConstraints(modifier = Modifier.matchParentSize()) {
        val slot = resolveT9LeftColumnSlotDp(
            totalWidthDp = maxWidth.value,
            totalHeightDp = maxHeight.value,
            rowHeightWeights = config.rowHeightWeights,
            coverRowCount = if (hasSyllables) 4 else 3
        )
        if (slot.widthDp <= 0f || slot.heightDp <= 0f) return@BoxWithConstraints
        val slotModifier = Modifier
            .offset(x = slot.leftDp.dp, y = slot.topDp.dp)
            .width(slot.widthDp.dp)
            .height(slot.heightDp.dp)
        if (hasSyllables) {
            T9SyllableVerticalColumn(
                imeSnapshot = snap,
                onSelectSyllable = callbacks.onSelectSyllableFilter,
                onUnlockSyllablesFrom = callbacks.onUnlockSyllablesFrom,
                modifier = slotModifier
            )
        } else {
            T9LeftSymbolScrollColumn(
                bindings = gridBindings,
                modifier = slotModifier
            )
        }
    }
}
