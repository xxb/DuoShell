/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ssh.HerdrBoardSnapshot
import dev.duoshell.app.ssh.HerdrLineTone
import dev.duoshell.app.ssh.HerdrTerminalEntry
import dev.duoshell.app.ssh.OutOfBandExecSession
import dev.duoshell.app.ssh.computeHerdrTargetHint
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.DeckSurfaceTokens
import dev.duoshell.app.ui.theme.EinkMonochromeColors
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
import dev.duoshell.terminal.TerminalPaletteRegistry
import dev.duoshell.terminal.TerminalPaletteSpec

@Composable
fun SharedHerdrBoardPanel(
    boardState: HerdrBoardState,
    activeSession: OutOfBandExecSession?,
    callbacks: HerdrBoardPanelCallbacks,
    modifier: Modifier = Modifier,
    strings: HerdrBoardStrings = LocalAppStrings.current.overlays.toHerdrBoardStrings()
) {
    DisposableEffect(boardState) {
        boardState.visibleInstanceCount += 1
        onDispose { boardState.visibleInstanceCount = (boardState.visibleInstanceCount - 1).coerceAtLeast(0) }
    }
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val tokens = themeSurfaceTokens(visualTheme)
    val sessionId = activeSession?.id
    val connectionState = activeSession?.state?.collectAsState()?.value ?: ConnectionState.DISCONNECTED
    val snapshot = boardState.snapshotFor(sessionId)
    val error = boardState.errorFor(sessionId)
    val isRefreshing = sessionId != null && boardState.refreshingSessionId == sessionId
    val hasLiveFrame by boardState.liveStreamHasFrameFlow.collectAsState()
    val liveEmulator = boardState.liveEmulatorFor(sessionId, snapshot?.targetAddress)
    val shouldShowLive = shouldRenderHerdrLiveTerminal(
        boardState.viewMode,
        boardState.liveStreamStatus,
        hasLiveFrame,
        liveEmulator
    )
    val effectivePalette = resolveEffectiveHerdrBoardPalette(visualTheme, boardState.terminalPaletteSpec)
    var showTargetPicker by remember { mutableStateOf(false) }

    BoxWithConstraints(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .liquidGlassPanel(
                visualTheme = visualTheme,
                intensity = intensity,
                cornerRadius = 8.dp,
                classicFill = if (visualTheme.isPaperLike) tokens.cardBg else CyberColors.VoidBg,
                classicBorder = tokens.border,
                glassFill = NeonGlassColors.NightDeckTop.copy(alpha = 0.84f),
                topLeftRim = NeonGlassColors.NeonCyanSoft.copy(alpha = 0.45f),
                bottomRightRim = NeonGlassColors.NeonPink.copy(alpha = 0.40f),
                topSheenAlpha = 0.08f
            )
            .padding(horizontal = 6.dp, vertical = 4.dp)
    ) {
        val compactHeight = maxHeight < 92.dp
        val hasAlert = snapshot?.compactLines?.any { it.tone == HerdrLineTone.ALERT } == true
        val dotColor = resolveStatusDotColor(connectionState, snapshot, error, hasAlert, tokens)
        HerdrBoardPanelBody(
            state = HerdrPanelBodyState(
                connectionState, snapshot, error, dotColor, isRefreshing, compactHeight, showTargetPicker,
                strings, boardState.viewMode, boardState.liveStreamStatus == HerdrLiveStreamStatus.STREAMING,
                shouldShowLive, liveEmulator, effectivePalette
            ),
            onSetPickerOpen = { showTargetPicker = it },
            onToggleViewMode = {
                callbacks.onMarkInteraction()
                boardState.toggleViewMode()
            },
            onSelectTarget = { entry ->
                callbacks.onMarkInteraction()
                showTargetPicker = false
                callbacks.onSelectTarget(entry.address, computeHerdrTargetHint(entry))
                boardState.requestImmediateRefresh()
            },
            callbacks = callbacks
        )
    }
}

private data class HerdrPanelBodyState(
    val connectionState: ConnectionState,
    val snapshot: HerdrBoardSnapshot?,
    val error: HerdrBoardError?,
    val dotColor: Color,
    val isRefreshing: Boolean,
    val compactHeight: Boolean,
    val showTargetPicker: Boolean,
    val strings: HerdrBoardStrings,
    val viewMode: HerdrBoardViewMode,
    val liveStreaming: Boolean,
    val shouldShowLiveTerminal: Boolean,
    val liveEmulator: TerminalEmulator?,
    val effectivePalette: TerminalPaletteSpec
)

@Composable
private fun HerdrBoardPanelBody(
    state: HerdrPanelBodyState,
    onSetPickerOpen: (Boolean) -> Unit,
    onToggleViewMode: () -> Unit,
    onSelectTarget: (HerdrTerminalEntry) -> Unit,
    callbacks: HerdrBoardPanelCallbacks
) {
    val snapshot = state.snapshot
    val error = state.error
    val selectorText = snapshot?.targetLabel ?: state.strings.targetPickerFallback
    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            HerdrPanelHeader(
                props = HerdrPanelHeaderProps(
                    dotColor = state.dotColor,
                    selectorLabel = "📡 $selectorText ▾",
                    pickerOpen = state.showTargetPicker,
                    isRefreshing = state.isRefreshing,
                    hasPickerItems = snapshot != null && snapshot.terminals.isNotEmpty(),
                    viewMode = state.viewMode,
                    liveStreaming = state.liveStreaming
                ),
                onTogglePicker = {
                    callbacks.onMarkInteraction()
                    if (snapshot != null && snapshot.terminals.isNotEmpty()) {
                        onSetPickerOpen(!state.showTargetPicker)
                    }
                },
                onToggleViewMode = onToggleViewMode,
                onRefresh = {
                    callbacks.onMarkInteraction()
                    callbacks.onRefresh()
                },
                onExpand = {
                    callbacks.onMarkInteraction()
                    callbacks.onExpandModal()
                }
            )
            if (state.showTargetPicker && snapshot != null && snapshot.terminals.isNotEmpty()) {
                HerdrTargetSwitcherStrip(snapshot.terminals, snapshot.targetAddress, 20.dp, onSelectTarget)
            }
            HerdrBoardPanelContentArea(state, callbacks, Modifier.weight(1f).fillMaxWidth())
        }
        val hasErrorOverlay = snapshot != null && error != null
        val allowRetryCapsule = !state.compactHeight && !state.shouldShowLiveTerminal
        if (hasErrorOverlay && allowRetryCapsule) {
            HerdrRetryCapsule(
                message = error.message,
                onClick = {
                    callbacks.onMarkInteraction()
                    callbacks.onRefresh()
                },
                modifier = Modifier.align(Alignment.BottomEnd)
            )
        }
    }
}

@Composable
private fun HerdrBoardPanelContentArea(
    state: HerdrPanelBodyState,
    callbacks: HerdrBoardPanelCallbacks,
    modifier: Modifier = Modifier
) {
    val snapshot = state.snapshot
    val visualTheme = LocalDeckVisualTheme.current
    val tokens = themeSurfaceTokens(visualTheme)
    val liveEmulator = state.liveEmulator
    when {
        snapshot == null -> HerdrEmptyOrErrorState(state.connectionState, state.error, state.strings, modifier)
        state.shouldShowLiveTerminal && liveEmulator != null -> {
            val liveShape = RoundedCornerShape(6.dp)
            val borderColor = if (visualTheme.isEink) {
                EinkMonochromeColors.PureBlack
            } else {
                tokens.border.copy(alpha = 0.65f)
            }
            AutoFitReadOnlyTerminalView(
                emulator = liveEmulator,
                palette = state.effectivePalette,
                config = ReadOnlyTerminalConfig(
                    typeface = LocalCyberMonoTypeface.current,
                    showCursor = false,
                    minFrameIntervalMs = resolveHerdrLiveFrameIntervalMs(visualTheme.isEink),
                    enablePinchZoomAndPan = false,
                    zoomResetLabel = state.strings.zoomResetLabel
                ),
                onTap = {
                    callbacks.onMarkInteraction()
                    callbacks.onExpandModal()
                },
                modifier = modifier.clip(liveShape).border(0.6.dp, borderColor, liveShape)
            )
        }
        else -> HerdrCompactLinesList(snapshot.compactLines, state.compactHeight, modifier)
    }
}

@Composable
fun SharedExpandedHerdrBoardModal(
    boardState: HerdrBoardState,
    activeSession: OutOfBandExecSession?,
    callbacks: HerdrBoardModalCallbacks,
    strings: HerdrBoardStrings = LocalAppStrings.current.overlays.toHerdrBoardStrings()
) {
    DisposableEffect(boardState) {
        boardState.visibleInstanceCount += 1
        onDispose { boardState.visibleInstanceCount = (boardState.visibleInstanceCount - 1).coerceAtLeast(0) }
    }
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val tokens = themeSurfaceTokens(visualTheme)
    val sessionId = activeSession?.id
    val connectionState = activeSession?.state?.collectAsState()?.value ?: ConnectionState.DISCONNECTED
    val snapshot = boardState.snapshotFor(sessionId)
    val error = boardState.errorFor(sessionId)
    val isRefreshing = sessionId != null && boardState.refreshingSessionId == sessionId
    val hasLiveFrame by boardState.liveStreamHasFrameFlow.collectAsState()
    val liveEmulator = boardState.liveEmulatorFor(sessionId, snapshot?.targetAddress)
    val shouldShowLive = shouldRenderHerdrLiveTerminal(
        boardState.viewMode,
        boardState.liveStreamStatus,
        hasLiveFrame,
        liveEmulator
    )
    val effectivePalette = resolveEffectiveHerdrBoardPalette(visualTheme, boardState.terminalPaletteSpec)
    val modeToggleLabel = if (boardState.viewMode == HerdrBoardViewMode.LIVE_TERMINAL) {
        "📺 ${strings.modeLiveLabel}"
    } else {
        "📝 ${strings.modeSummaryLabel}"
    }
    Dialog(
        onDismissRequest = callbacks.onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.90f),
                shape = RoundedCornerShape(14.dp),
                color = Color.Transparent,
                shadowElevation = if (visualTheme.isEink) 0.dp else 20.dp
            ) {
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .liquidGlassPanel(
                            visualTheme = visualTheme,
                            intensity = intensity,
                            cornerRadius = 14.dp,
                            classicFill = if (visualTheme.isEink) EinkMonochromeColors.PureWhite else tokens.panelBg,
                            classicBorder = tokens.border,
                            glassFill = NeonGlassColors.GlassOverlay.copy(alpha = 0.94f),
                            topLeftRim = NeonGlassColors.NeonCyanSoft.copy(alpha = 0.48f + 0.24f * intensity),
                            bottomRightRim = NeonGlassColors.NeonPink.copy(alpha = 0.34f + 0.24f * intensity),
                            topSheenAlpha = 0.12f,
                            ambientAuroraOverlay = !visualTheme.isEink,
                            strokeWidthDp = 1.25.dp
                        )
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HerdrModalHeader(
                        props = HerdrModalHeaderProps(
                            snapshot?.let { "${strings.modalTitle} · ${it.targetLabel}" } ?: strings.modalTitle,
                            isRefreshing,
                            boardState.viewMode,
                            modeToggleLabel,
                            strings.closeLabel
                        ),
                        onToggleViewMode = {
                            callbacks.onMarkInteraction()
                            boardState.toggleViewMode()
                        },
                        onRefresh = {
                            callbacks.onMarkInteraction()
                            callbacks.onRefresh()
                        },
                        onDismiss = {
                            callbacks.onMarkInteraction()
                            callbacks.onDismiss()
                        }
                    )
                    if (snapshot != null && snapshot.terminals.isNotEmpty()) {
                        HerdrTargetSwitcherStrip(snapshot.terminals, snapshot.targetAddress, 26.dp) { entry ->
                            callbacks.onMarkInteraction()
                            callbacks.onSelectTarget(entry.address, computeHerdrTargetHint(entry))
                            boardState.requestImmediateRefresh()
                        }
                    }
                    HerdrModalBodyBox(
                        state = HerdrModalBodyState(
                            snapshot,
                            connectionState,
                            error,
                            strings,
                            shouldShowLive,
                            liveEmulator,
                            effectivePalette
                        ),
                        onRefresh = {
                            callbacks.onMarkInteraction()
                            callbacks.onRefresh()
                        },
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    )
                }
            }
        }
    }
}

private fun resolveEffectiveHerdrBoardPalette(
    visualTheme: DeckVisualTheme,
    configured: TerminalPaletteSpec
): TerminalPaletteSpec = if (visualTheme.isEink && !configured.isMonochrome) {
    TerminalPaletteRegistry.EINK_MONOCHROME
} else {
    configured
}

private fun resolveStatusDotColor(
    connectionState: ConnectionState,
    snapshot: HerdrBoardSnapshot?,
    error: HerdrBoardError?,
    hasAlert: Boolean,
    tokens: DeckSurfaceTokens
): Color = when {
    connectionState == ConnectionState.CONNECTING -> tokens.warningAccent
    connectionState != ConnectionState.CONNECTED -> tokens.dangerAccent
    hasAlert -> tokens.dangerAccent
    error != null -> tokens.warningAccent
    snapshot != null -> tokens.successAccent
    else -> tokens.warningAccent
}
