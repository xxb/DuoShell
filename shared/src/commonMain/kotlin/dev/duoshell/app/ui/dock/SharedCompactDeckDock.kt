/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.dock

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.platform.DuoShellPlatformCapabilities
import dev.duoshell.app.platform.LocalPlatformCapabilities
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import dev.duoshell.app.ui.voice.VoiceHintKind

private val COMPACT_SINGLE_ROW_WIDTH_DP = 520.dp
private val COMPACT_TWO_ROW_WIDTH_DP = 360.dp

@Immutable
data class SharedCompactDeckDockState(
    val singleRow: Boolean,
    val dockHeightDp: Float,
    val bayModule: DeckBayModule = DeckBayModule.NONE,
    val bayExpanded: Boolean = false,
    val onToggleBayExpanded: () -> Unit = {},
    val sessionDockState: SessionDockState,
    val dockToolState: SharedDockToolState,
    val toolCallbacks: SharedDockToolCallbacks,
    val showBayToggle: Boolean = true,
    val extraLeadingButton: QuickToolButtonSpec? = null
)

/**
 * Shared single-row or two-row compact bottom dock used by Single-Screen Overlay and Dual-Screen
 * deck controllers across Android and iOS.
 */
@Composable
fun SharedCompactDeckDock(
    state: SharedCompactDeckDockState,
    modifier: Modifier = Modifier,
    capabilities: DuoShellPlatformCapabilities = LocalPlatformCapabilities.current
) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val dockHeight = state.dockHeightDp.dp
    val displayModule = if (state.bayModule == DeckBayModule.NONE) {
        DeckBayModule.WHITEBOARD
    } else {
        state.bayModule
    }
    val bayDescription = if (state.bayExpanded) {
        strings.deck.portraitBoardReturnKeyboard
    } else {
        "${strings.deck.portraitBayExpandPrefix} · ${strings.deckBayModuleShortLabel(displayModule)}"
    }
    val baySpec = QuickToolButtonSpec(
        label = if (state.bayExpanded) "⌨" else displayModule.icon,
        accent = if (state.bayExpanded) tokens.selectedText else tokens.textUtility,
        active = state.bayExpanded,
        weight = 0.88f,
        onClick = state.onToggleBayExpanded,
        contentDescription = bayDescription
    )

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(dockHeight)
    ) {
        val isCompactWidth = if (state.singleRow) {
            maxWidth < COMPACT_SINGLE_ROW_WIDTH_DP
        } else {
            maxWidth < COMPACT_TWO_ROW_WIDTH_DP
        }
        val env = DockButtonStyleEnv(
            tokens = tokens,
            strings = strings,
            sshSyncConnected = state.dockToolState.sshSyncAvailable,
            capabilities = capabilities
        )
        val toolButtons = if (state.dockToolState.isStreamlinedLayout) {
            buildStreamlinedDockButtonSpecs(isCompactWidth, state.dockToolState, state.toolCallbacks, env)
        } else {
            buildMergedDockButtonSpecs(
                handMode = state.dockToolState.handMode,
                isCompactWidth = isCompactWidth,
                dockState = state.dockToolState,
                callbacks = state.toolCallbacks,
                env = env
            )
        }
        val leadingButtons = buildList {
            state.extraLeadingButton?.let { add(it) }
            if (state.showBayToggle) {
                add(baySpec)
            }
        }
        val allButtons = leadingButtons + toolButtons

        if (state.singleRow) {
            CompactSingleRowDockBody(
                state = state,
                allButtons = allButtons,
                dockHeight = dockHeight,
                maxWidth = maxWidth
            )
        } else {
            CompactTwoRowDockBody(
                state = state,
                allButtons = allButtons,
                dockHeight = dockHeight
            )
        }
    }
}

@Composable
private fun CompactSingleRowDockBody(
    state: SharedCompactDeckDockState,
    allButtons: List<QuickToolButtonSpec>,
    dockHeight: Dp,
    maxWidth: Dp
) {
    val rowHeight = maxOf(30.dp, dockHeight - 6.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(dockHeight)
            .padding(horizontal = 4.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CompactDockSessionStrip(
            state = state,
            rowHeight = rowHeight,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        )
        Row(
            modifier = Modifier
                .widthIn(max = (maxWidth * 0.58f).coerceAtLeast(180.dp))
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (spec in allButtons) {
                QuickToolButton(
                    spec = spec,
                    modifier = Modifier.widthIn(min = 34.dp),
                    buttonHeight = rowHeight,
                    fontSizeDp = 10.5.dp,
                    horizontalPadding = 8.dp
                )
            }
        }
    }
}

@Composable
private fun CompactTwoRowDockBody(
    state: SharedCompactDeckDockState,
    allButtons: List<QuickToolButtonSpec>,
    dockHeight: Dp
) {
    val rowHeight = maxOf(28.dp, (dockHeight - 10.dp) / 2)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(dockHeight)
            .padding(horizontal = 4.dp, vertical = 3.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)
    ) {
        CompactDockSessionStrip(
            state = state,
            rowHeight = rowHeight,
            modifier = Modifier
                .fillMaxWidth()
                .height(rowHeight)
        )
        DeckQuickToolbarRow(
            buttons = allButtons,
            spacing = 3.dp,
            buttonHeight = rowHeight,
            fontSizeDp = 9.5.dp
        )
    }
}

@Composable
private fun CompactDockSessionStrip(state: SharedCompactDeckDockState, rowHeight: Dp, modifier: Modifier = Modifier) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        SessionHostConnectButton(
            onClick = state.toolCallbacks.onOpenHosts,
            modifier = Modifier.fillMaxHeight()
        )
        if (state.dockToolState.voiceListening || state.dockToolState.voicePartial.isNotEmpty()) {
            val voiceText = if (state.dockToolState.voiceHintKind != VoiceHintKind.NONE) {
                strings.voiceHintMessage(state.dockToolState.voiceHintKind)
            } else {
                state.dockToolState.voicePartial
            }
            Text(
                text = "🎙 $voiceText",
                color = tokens.infoAccent,
                fontSize = 11.sp,
                lineHeight = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        } else {
            SharedSessionSwitcherRow(
                dockState = state.sessionDockState,
                modifier = Modifier.weight(1f),
                tabHeight = rowHeight
            )
        }
    }
}
