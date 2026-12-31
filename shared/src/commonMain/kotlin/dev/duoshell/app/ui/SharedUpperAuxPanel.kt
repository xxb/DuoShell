/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.ui.components.ModifierIndicatorState

private val UPPER_SIX_KEY_CLUSTER_HEIGHT = 104.dp
private val STREAMLINED_AUX_CLUSTER_HEIGHT = 50.dp
private val LIFT_STEPPER_MIN_HEIGHT_DP = 136.dp

@Immutable
data class SharedDeckLiftStepperState(
    val layoutUnlocked: Boolean,
    val bottomPaddingDp: Float,
    val onAdjustBottomPadding: (Float) -> Unit
)

@Immutable
data class SharedUpperAuxState(
    val auxRows: List<List<KeySpec>>,
    val modifiers: ModifierIndicatorState,
    val liftStepper: SharedDeckLiftStepperState? = null,
    val isStreamlinedLayout: Boolean = false,
    val auxCollapsed: Boolean = false,
    val onToggleAuxCollapsed: () -> Unit = {}
)

/**
 * Shared upper auxiliary deck panel containing the pluggable module bay slot, optional unlocked
 * bottom-lift stepper pill, streamlined aux strip toggle bar, and upper aux key cluster.
 */
@Composable
fun SharedUpperAuxPanelBody(
    auxState: SharedUpperAuxState,
    gridBindings: DeckKeyGridBindings,
    modifier: Modifier = Modifier,
    bayContent: @Composable (Modifier) -> Unit
) {
    val liftStepper = auxState.liftStepper
    if (liftStepper != null) {
        BoxWithConstraints(modifier = modifier) {
            val showStepper = liftStepper.layoutUnlocked && maxHeight >= LIFT_STEPPER_MIN_HEIGHT_DP
            SharedUpperAuxColumnContent(
                auxState = auxState,
                showStepper = showStepper,
                gridBindings = gridBindings,
                modifier = Modifier.fillMaxSize(),
                bayContent = bayContent
            )
        }
    } else {
        SharedUpperAuxColumnContent(
            auxState = auxState,
            showStepper = false,
            gridBindings = gridBindings,
            modifier = modifier,
            bayContent = bayContent
        )
    }
}

@Composable
private fun SharedUpperAuxColumnContent(
    auxState: SharedUpperAuxState,
    showStepper: Boolean,
    gridBindings: DeckKeyGridBindings,
    modifier: Modifier = Modifier,
    bayContent: @Composable (Modifier) -> Unit
) {
    val liftStepper = auxState.liftStepper
    Column(
        modifier = modifier.padding(top = 6.dp, bottom = 2.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        bayContent(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 6.dp)
        )

        if (showStepper && liftStepper != null) {
            BottomOffsetStepperPill(
                bottomPaddingDp = liftStepper.bottomPaddingDp,
                onAdjustBottomPadding = liftStepper.onAdjustBottomPadding,
                modifier = Modifier.padding(horizontal = 6.dp)
            )
        }

        if (auxState.isStreamlinedLayout) {
            AuxStripToggleBar(
                collapsed = auxState.auxCollapsed,
                onToggle = auxState.onToggleAuxCollapsed,
                modifier = Modifier.padding(horizontal = 6.dp)
            )
        }

        if (auxState.auxRows.isNotEmpty() && (!auxState.isStreamlinedLayout || !auxState.auxCollapsed)) {
            val auxHeight = if (auxState.isStreamlinedLayout) {
                STREAMLINED_AUX_CLUSTER_HEIGHT
            } else {
                UPPER_SIX_KEY_CLUSTER_HEIGHT
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(auxHeight)
                    .padding(horizontal = 2.dp)
            ) {
                BoundMultiTouchDeckGrid(
                    rows = auxState.auxRows,
                    modifiers = auxState.modifiers,
                    bindings = gridBindings
                )
            }
        }
    }
}
