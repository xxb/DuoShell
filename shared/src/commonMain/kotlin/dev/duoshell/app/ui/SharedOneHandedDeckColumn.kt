/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DeckProportionConstraints
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.components.HorizontalZoneSplitter
import dev.duoshell.app.ui.components.deckAuroraBackdrop
import dev.duoshell.app.ui.dock.DeckBottomDockSeparator

private const val ONE_HANDED_CHROME_ALLOWANCE_DP = 12f

@Immutable
data class SharedOneHandedColumnConfig(
    val handMode: DeckHandMode,
    val widthDp: Float,
    val keypadHeightDp: Float,
    val bottomDockHeightDp: Float,
    val bottomPaddingDp: Float,
    val layoutUnlocked: Boolean,
    val visualTheme: DeckVisualTheme,
    val neonGlassIntensity: Float,
    val auroraPhaseRad: Float,
    val auroraEnergy: Float,
    val useIntegratedDuoIme: Boolean,
    val auxState: SharedUpperAuxState,
    val keypadState: SharedClassicKeypadState,
    val onDragKeypadHeight: (Float) -> Unit
)

@Immutable
data class SharedOneHandedDeckSlots(
    val mergedColumnContent: @Composable () -> Unit,
    val mainSplitterContent: @Composable () -> Unit,
    val centerTerminalContent: @Composable RowScope.() -> Unit,
    val railSplitterContent: @Composable () -> Unit,
    val sideRailContent: @Composable (dockOnRightEdge: Boolean) -> Unit
)

@Immutable
data class SharedOneHandedColumnSlots(
    val bayContent: @Composable (Modifier) -> Unit,
    val integratedDuoImeContent: @Composable (Modifier) -> Unit,
    val bottomDockContent: @Composable () -> Unit
)

/**
 * Shared left/right one-handed row layout ordering the merged deck column, draggable splitter,
 * center terminal, and optional expanded side rail.
 */
@Composable
fun SharedOneHandedDeckRow(
    isLeftHanded: Boolean,
    isSideRailExpanded: Boolean,
    slots: SharedOneHandedDeckSlots,
    modifier: Modifier = Modifier
) {
    Row(modifier = modifier.fillMaxSize()) {
        if (isLeftHanded) {
            slots.mergedColumnContent()
            slots.mainSplitterContent()
            slots.centerTerminalContent(this)
            if (isSideRailExpanded) {
                slots.railSplitterContent()
            }
            slots.sideRailContent(true)
        } else {
            slots.sideRailContent(false)
            if (isSideRailExpanded) {
                slots.railSplitterContent()
            }
            slots.centerTerminalContent(this)
            slots.mainSplitterContent()
            slots.mergedColumnContent()
        }
    }
}

/**
 * Shared merged one-handed deck column supporting both Integrated DuoIME and Classic/T9 matrices.
 */
@Composable
fun SharedOneHandedDeckColumn(
    config: SharedOneHandedColumnConfig,
    gridBindings: DeckKeyGridBindings,
    candidateCallbacks: DeckCandidateActions,
    slots: SharedOneHandedColumnSlots,
    modifier: Modifier = Modifier
) {
    val useIntegratedDuoIme = config.useIntegratedDuoIme
    BoxWithConstraints(
        modifier = modifier
            .width(config.widthDp.dp)
            .fillMaxHeight()
            .deckAuroraBackdrop(
                visualTheme = config.visualTheme,
                intensity = config.neonGlassIntensity,
                auroraPhaseRad = config.auroraPhaseRad,
                auroraEnergy = config.auroraEnergy,
                mirrorHorizontally = config.handMode == DeckHandMode.RIGHT_ONE_HANDED
            )
    ) {
        val totalHeightDp = maxHeight.value
        val chromeHeightDp = config.bottomDockHeightDp + config.bottomPaddingDp + ONE_HANDED_CHROME_ALLOWANCE_DP
        val availForBayAndKeyboardDp = (totalHeightDp - chromeHeightDp).coerceAtLeast(0f)
        val desiredKeyboardDp = maxOf(
            config.keypadHeightDp,
            DeckProportionConstraints.MIN_INTEGRATED_DUOIME_HEIGHT_DP
        )
        val (integratedBayBudgetDp, integratedKeyboardDp) = DeckProportionConstraints.resolveIntegratedKeyboardBudget(
            availableHeightDp = availForBayAndKeyboardDp,
            desiredBayHeightDp = (availForBayAndKeyboardDp - desiredKeyboardDp).coerceAtLeast(0f)
        )
        val bayCollapsedForIntegrated = integratedBayBudgetDp < DeckProportionConstraints.MIN_COMPACT_AUX_HEIGHT_DP

        Column(modifier = Modifier.fillMaxHeight()) {
            if (!useIntegratedDuoIme || !bayCollapsedForIntegrated) {
                val effectiveAux = if (useIntegratedDuoIme) {
                    config.auxState.copy(auxRows = emptyList(), auxCollapsed = true)
                } else {
                    config.auxState
                }
                SharedUpperAuxPanelBody(
                    auxState = effectiveAux,
                    gridBindings = gridBindings,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    bayContent = slots.bayContent
                )
            }

            HorizontalZoneSplitter(
                unlocked = config.layoutUnlocked,
                onDragDeltaDp = config.onDragKeypadHeight
            )

            if (useIntegratedDuoIme) {
                val panelModifier = if (bayCollapsedForIntegrated) {
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                } else {
                    Modifier
                        .fillMaxWidth()
                        .height(integratedKeyboardDp.dp)
                }
                slots.integratedDuoImeContent(panelModifier)
            } else {
                SharedClassicKeypadArea(
                    state = config.keypadState.copy(
                        heightDp = config.keypadHeightDp,
                        showExpandedGrid = false,
                        occludeOnExpanded = false
                    ),
                    candidateCallbacks = candidateCallbacks,
                    gridBindings = gridBindings
                )
            }

            DeckBottomDockSeparator()

            slots.bottomDockContent()

            Spacer(modifier = Modifier.height(config.bottomPaddingDp.dp))
        }
    }
}
