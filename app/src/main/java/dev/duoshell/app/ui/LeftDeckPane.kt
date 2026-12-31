/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.ui.components.HorizontalZoneSplitter
import dev.duoshell.app.ui.components.deckAuroraBackdrop
import dev.duoshell.app.ui.dock.DeckBottomDockSeparator
import dev.duoshell.app.ui.dock.SessionHostConnectButton

@Composable
internal fun LeftSplitDeckColumn(
    columnState: SplitDeckColumnState,
    aurora: AuroraStrikeState,
    screensaver: OledScreensaverState,
    columnDeps: LeftSplitDeckColumnDeps,
    deckOrbitDimModifier: Modifier
) {
    val effectiveAuroraEnergy = aurora.effectiveEnergy(
        suppressed = screensaver.isDeckDimmed || screensaver.isScreensaverActive
    )
    Column(
        modifier = Modifier
            .width(columnState.widthDp.dp)
            .fillMaxHeight()
            .then(deckOrbitDimModifier)
            .deckAuroraBackdrop(
                visualTheme = columnState.visualTheme,
                intensity = columnState.neonGlassIntensity,
                auroraPhaseRad = aurora.phaseRad,
                auroraEnergy = effectiveAuroraEnergy,
                mirrorHorizontally = false
            )
    ) {
        LeftUpperAuxPanel(
            auxState = DeckUpperAuxState(
                auxRows = columnState.auxRows,
                modifiers = columnState.modifiers,
                bayModule = columnState.bayModule,
                onSelectBayModule = columnState.onSelectBayModule,
                liftStepper = DeckLiftStepperState(
                    layoutUnlocked = columnState.layoutUnlocked,
                    bottomPaddingDp = columnState.effectiveBottomPaddingDp,
                    onAdjustBottomPadding = columnState.onAdjustBottomPadding
                ),
                isStreamlinedLayout = columnState.isStreamlinedLayout,
                auxCollapsed = columnState.auxCollapsed,
                onToggleAuxCollapsed = columnState.onToggleAuxCollapsed
            ),
            bayActions = columnDeps.bayActions,
            gridBindings = columnDeps.gridBindings,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        )

        HorizontalZoneSplitter(
            unlocked = columnState.layoutUnlocked,
            onDragDeltaDp = columnState.onDragKeypadHeight
        )

        // Left Golden Thumb Zone: 6x5 Ortholinear Matrix lifted above Bottom Dock
        DeckKeypadZone(
            rows = columnState.keypadRows,
            modifiers = columnState.modifiers,
            heightDp = columnState.effectiveKeypadHeightDp,
            gridBindings = columnDeps.gridBindings
        )

        DeckBottomDockSeparator()

        LeftDeckBottomDock(
            sessionBindings = columnDeps.sessionBindings,
            dockHeight = columnState.effectiveBottomDockHeightDp.dp
        )

        Spacer(modifier = Modifier.height(columnState.effectiveBottomPaddingDp.dp))
    }
}

@Composable
private fun LeftUpperAuxPanel(
    auxState: DeckUpperAuxState,
    bayActions: DeckBayHostActions,
    gridBindings: DeckKeyGridBindings,
    modifier: Modifier = Modifier
) {
    // Left Symmetric 2x3 Control Cluster ([ESC][^A/^E][Paste/^V] / [Tab][^C][^B]) anchored above 6x5 keypad
    DeckUpperAuxPanelBody(
        auxState = auxState,
        bayActions = bayActions,
        gridBindings = gridBindings,
        modifier = modifier
    )
}

@Composable
private fun LeftDeckBottomDock(sessionBindings: DeckSessionDockBindings, dockHeight: Dp = DECK_BOTTOM_DOCK_HEIGHT) {
    val density = LocalDensity.current
    val tabRowHeight = maxOf(44.dp, with(density) { 15.sp.toDp() + 20.dp })

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(dockHeight)
            .padding(horizontal = 6.dp, vertical = 5.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(tabRowHeight),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            SessionHostConnectButton(
                onClick = sessionBindings.dialogState::openHostDialog,
                modifier = Modifier.fillMaxHeight()
            )
            SessionSwitcherRow(
                sessionBindings = sessionBindings,
                modifier = Modifier.weight(1f),
                tabHeight = tabRowHeight
            )
        }
    }
}
