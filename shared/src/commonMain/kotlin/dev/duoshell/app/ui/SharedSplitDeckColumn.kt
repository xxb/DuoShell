/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.components.HorizontalZoneSplitter
import dev.duoshell.app.ui.components.deckAuroraBackdrop
import dev.duoshell.app.ui.dock.DeckBottomDockSeparator

@Immutable
data class SharedSplitColumnConfig(
    val widthDp: Float,
    val keypadHeightDp: Float,
    val bottomDockHeightDp: Float,
    val bottomPaddingDp: Float,
    val layoutUnlocked: Boolean,
    val visualTheme: DeckVisualTheme,
    val neonGlassIntensity: Float,
    val auroraPhaseRad: Float,
    val auroraEnergy: Float,
    val mirrorHorizontally: Boolean,
    val auxState: SharedUpperAuxState,
    val keypadRows: List<List<KeySpec>>,
    val onDragKeypadHeight: (Float) -> Unit
)

/**
 * Shared left/right wing column for two-handed landscape split decks across Android and iOS.
 */
@Composable
fun SharedSplitDeckColumn(
    config: SharedSplitColumnConfig,
    gridBindings: DeckKeyGridBindings,
    modifier: Modifier = Modifier,
    bayContent: @Composable (Modifier) -> Unit,
    bottomDockContent: @Composable () -> Unit
) {
    Column(
        modifier = modifier
            .width(config.widthDp.dp)
            .fillMaxHeight()
            .deckAuroraBackdrop(
                visualTheme = config.visualTheme,
                intensity = config.neonGlassIntensity,
                auroraPhaseRad = config.auroraPhaseRad,
                auroraEnergy = config.auroraEnergy,
                mirrorHorizontally = config.mirrorHorizontally
            )
    ) {
        SharedUpperAuxPanelBody(
            auxState = config.auxState,
            gridBindings = gridBindings,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            bayContent = bayContent
        )

        HorizontalZoneSplitter(
            unlocked = config.layoutUnlocked,
            onDragDeltaDp = config.onDragKeypadHeight
        )

        DeckKeypadZone(
            rows = config.keypadRows,
            modifiers = config.auxState.modifiers,
            heightDp = config.keypadHeightDp,
            gridBindings = gridBindings
        )

        DeckBottomDockSeparator()

        bottomDockContent()

        Spacer(modifier = Modifier.height(config.bottomPaddingDp.dp))
    }
}
