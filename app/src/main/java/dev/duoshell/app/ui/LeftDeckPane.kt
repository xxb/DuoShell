/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.duoshell.app.ui.dock.SharedLeftDeckBottomDock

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
    SharedSplitDeckColumn(
        config = SharedSplitColumnConfig(
            widthDp = columnState.widthDp,
            keypadHeightDp = columnState.effectiveKeypadHeightDp,
            bottomDockHeightDp = columnState.effectiveBottomDockHeightDp,
            bottomPaddingDp = columnState.effectiveBottomPaddingDp,
            layoutUnlocked = columnState.layoutUnlocked,
            visualTheme = columnState.visualTheme,
            neonGlassIntensity = columnState.neonGlassIntensity,
            auroraPhaseRad = aurora.phaseRad,
            auroraEnergy = effectiveAuroraEnergy,
            mirrorHorizontally = false,
            auxState = SharedUpperAuxState(
                auxRows = columnState.auxRows,
                modifiers = columnState.modifiers,
                liftStepper = SharedDeckLiftStepperState(
                    layoutUnlocked = columnState.layoutUnlocked,
                    bottomPaddingDp = columnState.effectiveBottomPaddingDp,
                    onAdjustBottomPadding = columnState.onAdjustBottomPadding
                ),
                isStreamlinedLayout = columnState.isStreamlinedLayout,
                auxCollapsed = columnState.auxCollapsed,
                onToggleAuxCollapsed = columnState.onToggleAuxCollapsed
            ),
            keypadRows = columnState.keypadRows,
            onDragKeypadHeight = columnState.onDragKeypadHeight
        ),
        gridBindings = columnDeps.gridBindings,
        modifier = deckOrbitDimModifier,
        bayContent = { bayModifier ->
            BoundDeckModuleBay(
                module = columnState.bayModule,
                onSelectModule = columnState.onSelectBayModule,
                actions = columnDeps.bayActions,
                modifier = bayModifier
            )
        },
        bottomDockContent = {
            SharedLeftDeckBottomDock(
                sessionDockState = rememberSessionDockState(columnDeps.sessionBindings),
                onOpenHosts = columnDeps.sessionBindings.dialogState::openHostDialog,
                dockHeight = columnState.effectiveBottomDockHeightDp.dp
            )
        }
    )
}
