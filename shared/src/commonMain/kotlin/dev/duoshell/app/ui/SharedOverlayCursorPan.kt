/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoshell.app.settings.DeckProportionConstraints
import dev.duoshell.app.ui.components.DockedCandidateStripSlot
import dev.duoshell.app.ui.components.DualScreenOverlayControlPill
import dev.duoshell.app.ui.components.ModifierIndicatorState
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.terminal.TerminalCursorAnchor

private const val OVERLAY_CURSOR_PAN_DURATION_MS = 150
private const val OVERLAY_CURSOR_CLEARANCE_DP = 12

@Immutable
data class OverlayCursorPanState(
    val overlayVisible: Boolean,
    val overlayHeightPx: Int,
    val viewportHeightPx: Int,
    val cursorAnchor: TerminalCursorAnchor?,
    val motionSuppressed: Boolean
)

/**
 * Computes and animates pure vertical GPU cursor pan so an overlay sheet never covers the active
 * terminal cursor line or triggers a PTY resize.
 */
@Composable
fun rememberAnimatedOverlayCursorPanPx(state: OverlayCursorPanState): Float {
    val clearancePx = with(LocalDensity.current) {
        OVERLAY_CURSOR_CLEARANCE_DP.dp.roundToPx()
    }
    val targetPanPx = resolveOverlayCursorPanPx(
        overlayVisible = state.overlayVisible,
        overlayHeightPx = state.overlayHeightPx,
        viewportHeightPx = state.viewportHeightPx,
        cursorAnchor = state.cursorAnchor,
        clearancePx = clearancePx
    )
    val animatedPanPx by animateFloatAsState(
        targetValue = targetPanPx,
        animationSpec = if (state.motionSuppressed) {
            snap()
        } else {
            tween(durationMillis = OVERLAY_CURSOR_PAN_DURATION_MS, easing = FastOutSlowInEasing)
        },
        label = "sharedOverlayCursorPan"
    )
    return animatedPanPx
}

/**
 * Shared top-end floating overlay pills (`⌨▾`/`⌨`, `📌`, `≡`) used by single-screen overlay mode
 * on Android and iOS.
 */
@Composable
fun SharedOverlayControlPills(
    overlayVisible: Boolean,
    onToggleOverlay: () -> Unit,
    onDockBack: () -> Unit,
    onOpenQuickMenu: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        DualScreenOverlayControlPill(
            glyph = if (overlayVisible) "⌨▾" else "⌨",
            contentDesc = if (overlayVisible) {
                strings.deck.hideKeyboardAction
            } else {
                strings.deck.showKeyboardAction
            },
            highlighted = !overlayVisible,
            onClick = onToggleOverlay
        )
        if (!overlayVisible) {
            DualScreenOverlayControlPill(
                glyph = "📌",
                contentDesc = strings.deck.dockKeyboardAction,
                onClick = onDockBack
            )
            DualScreenOverlayControlPill(
                glyph = "≡",
                contentDesc = strings.deck.dualScreenMenuAction,
                onClick = onOpenQuickMenu
            )
        }
    }
}

/**
 * Shared docked candidate strip rendered directly above the classic overlay sheet when Chinese
 * pre-edit or ASCII token bypass is active.
 */
@Composable
fun SharedOverlayCandidateStrip(
    imeSnapshot: LiteEngineSnapshot,
    modifiers: ModifierIndicatorState,
    callbacks: DeckCandidateActions,
    modifier: Modifier = Modifier
) {
    if (!imeSnapshot.hasPreEdit && !modifiers.asciiBypassActive) return
    val stripHeightDp = if (imeSnapshot.hasPreEdit && !imeSnapshot.isExpandedWindow) {
        DeckProportionConstraints.PORTRAIT_CANDIDATE_STRIP_HEIGHT_DP
    } else {
        DeckProportionConstraints.PORTRAIT_CONTROL_STRIP_HEIGHT_DP
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(stripHeightDp.dp)
    ) {
        DockedCandidateStripSlot(
            imeSnapshot = imeSnapshot,
            modifiers = modifiers,
            callbacks = callbacks
        )
    }
}
