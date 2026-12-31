/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ssh.HerdrBoardErrorKind
import dev.duoshell.app.ssh.HerdrBoardLine
import dev.duoshell.app.ssh.HerdrBoardSnapshot
import dev.duoshell.app.ssh.classifyHerdrLineTone
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalCyberMonoTypeface
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.isEink
import dev.duoshell.app.ui.theme.isPaperLike
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import dev.duoshell.terminal.AutoFitReadOnlyTerminalView
import dev.duoshell.terminal.ReadOnlyTerminalConfig
import dev.duoshell.terminal.TerminalEmulator
import dev.duoshell.terminal.TerminalPaletteSpec

internal data class HerdrModalHeaderProps(
    val title: String,
    val isRefreshing: Boolean,
    val viewMode: HerdrBoardViewMode,
    val modeToggleLabel: String,
    val closeLabel: String
)

internal data class HerdrModalBodyState(
    val snapshot: HerdrBoardSnapshot?,
    val connectionState: ConnectionState,
    val error: HerdrBoardError?,
    val strings: HerdrBoardStrings,
    val shouldShowLiveTerminal: Boolean,
    val liveEmulator: TerminalEmulator?,
    val effectivePalette: TerminalPaletteSpec
)

@Composable
internal fun HerdrEmptyOrErrorState(
    connectionState: ConnectionState,
    error: HerdrBoardError?,
    strings: HerdrBoardStrings,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val visualTheme = LocalDeckVisualTheme.current
    val tokens = themeSurfaceTokens(visualTheme)
    val mainFg = if (visualTheme.isEink) EinkMonochromeColors.PureBlack else tokens.textPrimary
    val subFg = if (visualTheme.isEink) EinkMonochromeColors.SubInk else tokens.textMuted
    val (headline, hint) = resolveEmptyHeadlineAndHint(connectionState, error, strings)
    Column(
        modifier = modifier.padding(horizontal = 6.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = headline,
            color = mainFg,
            fontSize = with(density) { 9.5.dp.toSp() },
            fontWeight = FontWeight.SemiBold,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (hint != null) {
            Text(
                text = hint,
                color = subFg,
                fontSize = with(density) { 8.dp.toSp() },
                fontFamily = LocalCyberMonoFont.current,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun resolveEmptyHeadlineAndHint(
    connectionState: ConnectionState,
    error: HerdrBoardError?,
    strings: HerdrBoardStrings
): Pair<String, String?> = when {
    error?.kind == HerdrBoardErrorKind.HC_MISSING -> "⚠ ${strings.hcMissingTitle}" to strings.hcMissingHint
    error?.kind == HerdrBoardErrorKind.NO_LIVE_TERMINALS ->
        "○ ${strings.noLiveSessionsTitle}" to strings.noLiveSessionsHint
    error != null -> {
        val prefix = if (connectionState == ConnectionState.CONNECTED) "⚠ " else "○ "
        "$prefix${error.message}" to null
    }
    connectionState == ConnectionState.CONNECTING -> "⏳ ${strings.sshConnecting}" to null
    connectionState != ConnectionState.CONNECTED -> "○ ${strings.sshNotConnected}" to null
    else -> strings.collecting to null
}

@Composable
internal fun HerdrRetryCapsule(message: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val visualTheme = LocalDeckVisualTheme.current
    val tokens = themeSurfaceTokens(visualTheme)
    val bg = if (visualTheme.isEink) EinkMonochromeColors.PureWhite else tokens.warningBg
    val border = if (visualTheme.isEink) EinkMonochromeColors.PureBlack else tokens.warningAccent
    val fg = if (visualTheme.isEink) EinkMonochromeColors.PureBlack else tokens.warningAccent
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .border(if (visualTheme.isEink) 1.dp else 0.8.dp, border, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = "⚠ $message",
            color = fg,
            fontSize = with(density) { 8.5.dp.toSp() },
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun HerdrModalHeader(
    props: HerdrModalHeaderProps,
    onToggleViewMode: () -> Unit,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit
) {
    val density = LocalDensity.current
    val visualTheme = LocalDeckVisualTheme.current
    val tokens = themeSurfaceTokens(visualTheme)
    val titleColor = when {
        visualTheme.isEink -> EinkMonochromeColors.PureBlack
        visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS -> NeonGlassColors.NeonCyan
        else -> tokens.primaryAccent
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = props.title,
            color = titleColor,
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current,
            fontSize = with(density) { 13.dp.toSp() },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(end = 8.dp)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            HerdrIconPill(
                label = props.modeToggleLabel,
                tint = if (props.viewMode == HerdrBoardViewMode.LIVE_TERMINAL) {
                    tokens.primaryAccent
                } else {
                    tokens.textPrimary
                },
                height = 26.dp,
                onClick = onToggleViewMode
            )
            HerdrIconPill(
                label = if (props.isRefreshing) "⏳" else "↻",
                tint = if (props.isRefreshing) tokens.warningAccent else tokens.textPrimary,
                height = 26.dp,
                onClick = onRefresh
            )
            HerdrIconPill(label = props.closeLabel, tint = tokens.textPrimary, height = 26.dp, onClick = onDismiss)
        }
    }
}

@Composable
internal fun HerdrModalBodyBox(state: HerdrModalBodyState, onRefresh: () -> Unit, modifier: Modifier = Modifier) {
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val tokens = themeSurfaceTokens(visualTheme)
    val fill = when {
        visualTheme.isEink -> EinkMonochromeColors.PureWhite
        visualTheme.isPaperLike -> tokens.keyBase
        else -> CyberColors.VoidBg
    }
    val snapshot = state.snapshot
    val error = state.error
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .liquidGlassPanel(
                visualTheme = visualTheme,
                intensity = intensity,
                cornerRadius = 10.dp,
                classicFill = fill,
                classicBorder = if (visualTheme.isEink) EinkMonochromeColors.PureBlack else tokens.border,
                glassFill = NeonGlassColors.NightDeckTop.copy(alpha = 0.88f),
                topLeftRim = NeonGlassColors.NeonCyanSoft.copy(alpha = 0.48f),
                bottomRightRim = NeonGlassColors.NeonPink.copy(alpha = 0.42f),
                topSheenAlpha = 0.08f,
                strokeWidthDp = 1.dp
            )
            .padding(if (state.shouldShowLiveTerminal) 4.dp else 10.dp)
    ) {
        when {
            snapshot == null -> HerdrEmptyOrErrorState(
                state.connectionState,
                error,
                state.strings,
                Modifier.fillMaxSize()
            )
            state.shouldShowLiveTerminal && state.liveEmulator != null -> {
                AutoFitReadOnlyTerminalView(
                    emulator = state.liveEmulator,
                    palette = state.effectivePalette,
                    config = ReadOnlyTerminalConfig(
                        typeface = LocalCyberMonoTypeface.current,
                        showCursor = false,
                        minFrameIntervalMs = resolveHerdrLiveFrameIntervalMs(visualTheme.isEink),
                        enablePinchZoomAndPan = true,
                        zoomResetLabel = state.strings.zoomResetLabel
                    ),
                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp))
                )
                if (error != null) {
                    HerdrRetryCapsule(error.message, onRefresh, Modifier.align(Alignment.TopEnd))
                }
            }
            else -> {
                val rawLines = remember(snapshot.rawText) { snapshot.rawText.lineSequence().toList() }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    for (rawLine in rawLines) {
                        val trimmed = rawLine.trimEnd()
                        if (trimmed.isNotEmpty()) {
                            HerdrStyledLineRow(
                                HerdrBoardLine(trimmed, classifyHerdrLineTone(trimmed)),
                                11.5f,
                                softWrap = false
                            )
                        }
                    }
                }
                if (error != null) {
                    HerdrRetryCapsule(error.message, onRefresh, Modifier.align(Alignment.BottomEnd))
                }
            }
        }
    }
}
