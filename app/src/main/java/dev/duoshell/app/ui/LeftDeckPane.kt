/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ssh.DisconnectReason
import dev.duoshell.app.ui.components.HorizontalZoneSplitter
import dev.duoshell.app.ui.components.deckAuroraBackdrop
import dev.duoshell.app.ui.components.liquidGlassPanel
import dev.duoshell.app.ui.i18n.AppStrings
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.themeSurfaceTokens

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

internal fun resolveConnectionStatusLabel(
    connState: ConnectionState,
    disconnectReason: DisconnectReason,
    strings: AppStrings? = null
): String = if (strings != null) {
    strings.connectionStatusPillLabel(connState, disconnectReason)
} else {
    when (connState) {
        ConnectionState.CONNECTED -> "CONNECTED"
        ConnectionState.CONNECTING ->
            if (disconnectReason == DisconnectReason.ABNORMAL_DROP) "RECONNECTING" else "CONNECTING"
        ConnectionState.SANDBOX -> "SANDBOX"
        ConnectionState.ERROR ->
            if (disconnectReason == DisconnectReason.ABNORMAL_DROP) "DROPPED" else "ERROR"
        ConnectionState.DISCONNECTED ->
            if (disconnectReason == DisconnectReason.ABNORMAL_DROP) "DROPPED" else "DISCONNECTED"
    }
}

@Composable
internal fun SessionHostConnectButton(onClick: () -> Unit, modifier: Modifier = Modifier, compact: Boolean = false) {
    val strings = LocalAppStrings.current
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val tokens = themeSurfaceTokens(visualTheme)
    val label = if (compact) strings.deck.dockSshCompact else strings.deck.dockSshFull
    val accent = if (visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS) {
        NeonGlassColors.NeonCyan
    } else {
        tokens.primaryAccent
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .liquidGlassPanel(
                visualTheme = visualTheme,
                intensity = intensity,
                cornerRadius = 8.dp,
                classicFill = tokens.keyFn,
                classicBorder = if (tokens.isLight) tokens.primaryAccent else tokens.border,
                glassFill = NeonGlassColors.GlassUtilityBase.copy(alpha = 0.56f),
                topLeftRim = Color(0xFF66F2FF).copy(alpha = (0.48f + 0.32f * intensity).coerceIn(0f, 0.86f)),
                bottomRightRim = NeonGlassColors.NeonCyan.copy(
                    alpha = (0.38f + 0.32f * intensity).coerceIn(0f, 0.80f)
                ),
                topSheenAlpha = 0.12f
            )
            .clickable(onClickLabel = strings.ssh.savedHostsTitle, onClick = onClick)
            .padding(horizontal = if (compact) 8.dp else 10.dp)
    ) {
        Text(
            text = label,
            color = accent,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            fontFamily = LocalCyberMonoFont.current
        )
    }
}
