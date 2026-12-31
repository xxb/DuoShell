/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.dock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.platform.DuoShellPlatformCapabilities
import dev.duoshell.app.platform.LocalPlatformCapabilities
import dev.duoshell.app.settings.DeckProportionConstraints
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import dev.duoshell.app.ui.voice.VoiceHintKind

private val SPLIT_RIGHT_COMPACT_THRESHOLD_DP = 205.dp

/**
 * Shared left-wing split-deck bottom dock containing the SSH host button and session tabs.
 */
@Composable
fun SharedLeftDeckBottomDock(
    sessionDockState: SessionDockState,
    onOpenHosts: () -> Unit,
    modifier: Modifier = Modifier,
    dockHeight: Dp = DeckProportionConstraints.BOTTOM_DOCK_HEIGHT_DP.dp
) {
    val density = LocalDensity.current
    val tabRowHeight = maxOf(44.dp, with(density) { 15.sp.toDp() + 20.dp })

    Box(
        modifier = modifier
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
                onClick = onOpenHosts,
                modifier = Modifier.fillMaxHeight()
            )
            SharedSessionSwitcherRow(
                dockState = sessionDockState,
                modifier = Modifier.weight(1f),
                tabHeight = tabRowHeight
            )
        }
    }
}

/**
 * Shared right-wing split-deck bottom dock rendering voice hint banner and capability-gated
 * quick tool buttons.
 */
@Composable
fun SharedRightDeckBottomDock(
    dockToolState: SharedDockToolState,
    toolCallbacks: SharedDockToolCallbacks,
    modifier: Modifier = Modifier,
    dockHeight: Dp = DeckProportionConstraints.BOTTOM_DOCK_HEIGHT_DP.dp,
    capabilities: DuoShellPlatformCapabilities = LocalPlatformCapabilities.current
) {
    val strings = LocalAppStrings.current
    val density = LocalDensity.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val showVoiceBanner = dockToolState.voiceListening || dockToolState.voicePartial.isNotEmpty()
    val buttonHeight = if (showVoiceBanner) {
        maxOf(46.dp, with(density) { 15.sp.toDp() + 18.dp })
    } else {
        maxOf(52.dp, with(density) { 15.sp.toDp() + 24.dp })
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(dockHeight)
    ) {
        val isCompactWidth = maxWidth < SPLIT_RIGHT_COMPACT_THRESHOLD_DP
        val buttonSpacing = if (isCompactWidth) 2.5.dp else 4.dp
        val horizontalPad = if (isCompactWidth) 4.dp else 6.dp
        val buttonFontSizeDp = if (isCompactWidth) 9.dp else 10.5.dp
        val env = DockButtonStyleEnv(
            tokens = tokens,
            strings = strings,
            sshSyncConnected = dockToolState.sshSyncAvailable,
            capabilities = capabilities
        )
        val buttons = if (dockToolState.isStreamlinedLayout) {
            buildStreamlinedDockButtonSpecs(isCompactWidth, dockToolState, toolCallbacks, env)
        } else {
            buildRightDockButtonSpecs(isCompactWidth, dockToolState, toolCallbacks, env)
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = horizontalPad, vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)
        ) {
            if (showVoiceBanner) {
                val voiceText = if (dockToolState.voiceHintKind != VoiceHintKind.NONE) {
                    strings.voiceHintMessage(dockToolState.voiceHintKind)
                } else {
                    dockToolState.voicePartial
                }
                Text(
                    text = "🎙 $voiceText",
                    color = tokens.infoAccent,
                    fontSize = 11.sp,
                    lineHeight = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            DeckQuickToolbarRow(
                buttons = buttons,
                spacing = buttonSpacing,
                buttonHeight = buttonHeight,
                fontSizeDp = buttonFontSizeDp
            )
        }
    }
}
