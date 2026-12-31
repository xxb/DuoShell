/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import android.graphics.Typeface
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.settings.KeyboardMode
import dev.duoshell.app.ssh.AntigravityMicBridge
import dev.duoshell.app.ssh.AntigravityMicState
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ssh.DisconnectReason
import dev.duoshell.app.ssh.HerdrBoardSnapshot
import dev.duoshell.app.ssh.ShellSession
import dev.duoshell.app.ssh.SshSessionManager
import dev.duoshell.app.ssh.isHerdrAgentTerminal
import dev.duoshell.app.ui.components.TerminalConnectionBannerSpec
import dev.duoshell.app.ui.components.TerminalConnectionOverlayBanner
import dev.duoshell.app.ui.components.TerminalSelectionCopiedPillOverlay
import dev.duoshell.app.ui.components.liquidGlassPanel
import dev.duoshell.app.ui.components.resolveEffectiveTerminalFontSize
import dev.duoshell.app.ui.components.resolveTerminalConnectionBannerSpec as resolveSharedTerminalConnectionBannerSpec
import dev.duoshell.app.ui.dock.SharedSessionSwitcherRow
import dev.duoshell.app.ui.i18n.AppStrings
import dev.duoshell.app.ui.i18n.AppStringsZhCn
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.ParchmentColors
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import dev.duoshell.terminal.DEFAULT_PROCESS_ROW_FONT_SCALE
import dev.duoshell.terminal.DuoShellTerminalView
import dev.duoshell.terminal.InlineImePreEdit
import dev.duoshell.terminal.LocalTerminalPalette
import dev.duoshell.terminal.TerminalCursorAnchor
import dev.duoshell.terminal.TerminalPaletteRegistry
import dev.duoshell.terminal.TerminalPaletteSpec
import dev.duoshell.terminal.TerminalPointerController
import kotlinx.coroutines.delay

private const val EINK_BLACK_PULSE_MS = 90L
private const val EINK_WHITE_PULSE_MS = 70L

private data class CenterTerminalState(
    val terminalFontSizeSp: Float,
    val typeface: Typeface?,
    val inlinePreEdit: InlineImePreEdit?,
    val onCursorAnchorChanged: (TerminalCursorAnchor) -> Unit,
    val layoutUnlocked: Boolean,
    val stretchSummary: String,
    val paletteSpec: TerminalPaletteSpec,
    val einkRefreshSeq: Long = 0L,
    val onRequestEinkRefresh: () -> Unit = {},
    val onTerminalTap: () -> Unit = {},
    val pointerController: TerminalPointerController? = null,
    val onLocalSelectionCopy: ((String) -> Unit)? = null,
    val processRowFontScale: Float = DEFAULT_PROCESS_ROW_FONT_SCALE,
    val isAgentSessionHint: Boolean? = null
)

@Suppress("LongParameterList")
@Composable
internal fun BoundCenterTerminalPane(
    uiState: DuoShellUiState,
    metrics: DeckViewportMetrics,
    typeface: Typeface?,
    actions: DuoShellActions,
    modifier: Modifier = Modifier,
    overridePaletteSpec: TerminalPaletteSpec? = null,
    onTerminalTapOverride: (() -> Unit)? = null
) {
    val streams = uiState.streams
    val strings = LocalAppStrings.current
    val settings = streams.settings
    val imeSnapshot = streams.imeSnapshot
    val modifiers = streams.modifiers
    val inlinePreEdit = if (settings.keyboardMode == KeyboardMode.SYSTEM_IME) {
        uiState.systemImeComposingText
            .takeIf { it.isNotEmpty() }
            ?.let { InlineImePreEdit(primaryText = "", formattedPinyin = it) }
    } else {
        resolveInlinePreEdit(
            candidateCursorFollow = settings.candidateCursorFollow,
            imeSnapshot = imeSnapshot
        )
    }
    val stretchSummary = resolveDeckStretchSummary(
        settings = settings,
        imeMode = imeSnapshot.mode,
        fnActive = modifiers.fnActive,
        metrics = metrics,
        strings = strings
    )
    val paletteSpec = overridePaletteSpec
        ?: TerminalPaletteRegistry.specFor(settings.effectiveTerminalPaletteId())
    val activeHerdrTerminal = streams.activeSession?.herdrTerminalState?.collectAsState()?.value
    val boardSnapshot = uiState.herdrBoard.snapshotFor(streams.activeSession?.id)
    val resolvedFontSize = resolveEffectiveTerminalFontSize(
        settings = settings,
        focusedHerdrTerminal = activeHerdrTerminal,
        boardSnapshot = boardSnapshot
    )

    val dualScreenActive = metrics.isDualScreenDeckOnly || metrics.isDualScreenTerminalOnly
    val isAgentSessionHint = resolveCenterHerdrAgentHint(
        focusedHerdrTerminal = activeHerdrTerminal,
        boardSnapshot = boardSnapshot
    )

    CenterTerminalPane(
        activeSession = streams.activeSession,
        terminalState = CenterTerminalState(
            terminalFontSizeSp = resolvedFontSize.fontSizeSp,
            typeface = typeface,
            inlinePreEdit = inlinePreEdit,
            onCursorAnchorChanged = uiState.anchors::updateTerminalCursorAnchor,
            layoutUnlocked = settings.layoutUnlocked,
            stretchSummary = stretchSummary,
            paletteSpec = paletteSpec,
            einkRefreshSeq = uiState.einkRefreshSeq,
            onRequestEinkRefresh = uiState::requestEinkFullRefresh,
            onTerminalTap = {
                if (onTerminalTapOverride != null) {
                    onTerminalTapOverride()
                } else if (shouldWakeDeckOnTerminalTap(uiState.deckVisibility, dualScreenActive)) {
                    actions.layout.onShowDeck()
                }
            },
            pointerController = uiState.terminalPointer,
            onLocalSelectionCopy = actions.keyInput.onCopyTerminalText,
            processRowFontScale = settings.agentProcessFontScale,
            isAgentSessionHint = isAgentSessionHint
        ),
        onFontSizeChange = actions.keyInput.onTerminalFontSizeChange,
        onSessionDirectInput = actions.keyInput.onTerminalDirectInput,
        modifier = modifier.onGloballyPositioned { coords ->
            uiState.anchors.updateTerminalPaneBounds(coords.positionInRoot(), coords.size.width)
        }
    )
}

internal fun resolveCenterHerdrAgentHint(focusedHerdrTerminal: String?, boardSnapshot: HerdrBoardSnapshot?): Boolean? {
    val target = focusedHerdrTerminal?.trim().orEmpty()
    val terminals = boardSnapshot?.terminals.orEmpty()
    val matched = if (target.isEmpty() || terminals.isEmpty()) {
        null
    } else {
        terminals.firstOrNull { entry ->
            entry.address.equals(target, ignoreCase = true) ||
                entry.name.equals(target, ignoreCase = true)
        } ?: terminals.firstOrNull { entry ->
            entry.address.substringAfterLast('/').equals(target, ignoreCase = true)
        }
    }
    return matched?.let(::isHerdrAgentTerminal)
}

@Suppress("LongParameterList")
internal fun resolveTerminalConnectionBannerSpec(
    isSandbox: Boolean,
    connectionState: ConnectionState,
    disconnectReason: DisconnectReason,
    bannerMessage: String?,
    bannerDismissed: Boolean,
    strings: AppStrings = AppStringsZhCn
): TerminalConnectionBannerSpec? = resolveSharedTerminalConnectionBannerSpec(
    isSandbox = isSandbox,
    connectionState = connectionState,
    disconnectReason = disconnectReason,
    bannerMessage = bannerMessage,
    bannerDismissed = bannerDismissed,
    strings = strings
)

@Composable
private fun CenterTerminalPane(
    activeSession: ShellSession?,
    terminalState: CenterTerminalState,
    onFontSizeChange: (Float) -> Unit,
    onSessionDirectInput: (ShellSession, ByteArray) -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val context = LocalContext.current
    val visualTheme = LocalDeckVisualTheme.current
    val tokens = themeSurfaceTokens(visualTheme)
    val paletteSpec = terminalState.paletteSpec
    val currentOnSessionDirectInput by rememberUpdatedState(onSessionDirectInput)
    val frameBorderColor = if (paletteSpec.isLight != tokens.isLight) {
        if (paletteSpec.isLight) ParchmentColors.Border.copy(alpha = 0.72f) else tokens.border
    } else {
        null
    }
    Box(
        modifier = modifier
            .background(Color(paletteSpec.defaultBg))
            .then(
                if (frameBorderColor != null) {
                    Modifier.border(1.dp, frameBorderColor)
                } else {
                    Modifier
                }
            )
    ) {
        if (activeSession != null) {
            val boundSession = activeSession
            val sessionOnRemoteBytes: (ByteArray) -> Unit = remember(boundSession) {
                { bytes -> currentOnSessionDirectInput(boundSession, bytes) }
            }
            CompositionLocalProvider(LocalTerminalPalette provides paletteSpec) {
                DuoShellTerminalView(
                    emulator = boundSession.emulator,
                    fontSizeSp = terminalState.terminalFontSizeSp,
                    typeface = terminalState.typeface,
                    inlinePreEdit = terminalState.inlinePreEdit,
                    onCursorAnchorChanged = terminalState.onCursorAnchorChanged,
                    onFontSizeChange = onFontSizeChange,
                    onTerminalResize = { cols, rows, wPx, hPx ->
                        boundSession.notifyResize(cols, rows, wPx, hPx)
                    },
                    onRemoteBytes = sessionOnRemoteBytes,
                    onTap = terminalState.onTerminalTap,
                    pointerController = terminalState.pointerController,
                    onLocalSelectionCopy = terminalState.onLocalSelectionCopy,
                    processRowFontScale = terminalState.processRowFontScale,
                    isAgentSessionHint = terminalState.isAgentSessionHint,
                    modifier = Modifier.fillMaxSize()
                )
            }

            val antigravityMicState by AntigravityMicBridge.state.collectAsState()
            AntigravityMicStatusPillOverlay(
                micState = antigravityMicState,
                paletteSpec = paletteSpec,
                onRequestPermission = { AntigravityMicBridge.onPermissionRequired?.invoke() },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 8.dp, end = 8.dp)
            )

            terminalState.pointerController?.let { ptrCtrl ->
                TerminalSelectionCopiedPillOverlay(
                    copiedBadgeSeq = ptrCtrl.copiedBadgeSeq,
                    paletteSpec = paletteSpec,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = if (terminalState.layoutUnlocked) 42.dp else 10.dp)
                )
            }

            if (terminalState.layoutUnlocked) {
                TerminalLayoutStretchBanner(
                    activeSession = activeSession,
                    stretchSummary = terminalState.stretchSummary,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 8.dp)
                )
            }

            val connState by key(boundSession.id) { boundSession.state.collectAsState() }
            val disconnectReason by key(boundSession.id) { boundSession.disconnectReasonState.collectAsState() }
            val bannerMessage by key(boundSession.id) { boundSession.disconnectBannerMessage.collectAsState() }
            val bannerDismissed by key(boundSession.id) { boundSession.disconnectBannerDismissed.collectAsState() }
            val bannerSpec = resolveTerminalConnectionBannerSpec(
                isSandbox = boundSession.isSandbox,
                connectionState = connState,
                disconnectReason = disconnectReason,
                bannerMessage = bannerMessage,
                bannerDismissed = bannerDismissed,
                strings = strings
            )
            if (bannerSpec != null) {
                TerminalConnectionOverlayBanner(
                    spec = bannerSpec,
                    onRetry = {
                        SshSessionManager.reconnectSession(
                            context = context,
                            sessionId = boundSession.id,
                            isAutoWake = false
                        )
                    },
                    onDismiss = { boundSession.dismissDisconnectBanner() },
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(
                            top = if (terminalState.layoutUnlocked) 42.dp else 8.dp,
                            start = 10.dp,
                            end = 10.dp
                        )
                )
            }
        }

        if (paletteSpec.isMonochrome) {
            EinkAntiGhostingOverlay(
                einkRefreshSeq = terminalState.einkRefreshSeq,
                onRequestRefresh = terminalState.onRequestEinkRefresh,
                contentDesc = strings.deck.einkFullRefreshAction
            )
        }
    }
}

@Composable
private fun AntigravityMicStatusPillOverlay(
    micState: AntigravityMicState,
    paletteSpec: TerminalPaletteSpec,
    onRequestPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (micState != AntigravityMicState.RECORDING && micState != AntigravityMicState.PERMISSION_REQUIRED) return
    val strings = LocalAppStrings.current
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val tokens = themeSurfaceTokens(visualTheme)
    val isMono = paletteSpec.isMonochrome
    val isRecording = micState == AntigravityMicState.RECORDING
    val label = if (isRecording) {
        strings.settings.remoteMicRecordingBadge
    } else {
        strings.settings.remoteMicPermissionNeededBadge
    }
    val classicFill = if (isMono) {
        EinkMonochromeColors.PureBlack
    } else if (isRecording) {
        Color(0xFFB71C1C)
    } else {
        tokens.selectedBg
    }
    val classicBorder = if (isMono) {
        EinkMonochromeColors.PureBlack
    } else if (isRecording) {
        Color(0xFFFF6E6E)
    } else {
        tokens.primaryAccent
    }
    val textColor = if (isMono || isRecording) Color.White else tokens.selectedText

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .liquidGlassPanel(
                visualTheme = visualTheme,
                intensity = intensity,
                cornerRadius = 999.dp,
                classicFill = classicFill,
                classicBorder = classicBorder,
                glassFill = classicFill.copy(alpha = 0.90f),
                topLeftRim = Color(0xFFFFD8D8),
                bottomRightRim = classicBorder,
                topSheenAlpha = 0.16f
            )
            .then(
                if (!isRecording) {
                    Modifier.clickable(onClick = onRequestPermission)
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            text = label,
            color = textColor,
            fontFamily = LocalCyberMonoFont.current,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@Composable
private fun TerminalLayoutStretchBanner(
    activeSession: ShellSession,
    stretchSummary: String,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val tokens = themeSurfaceTokens(visualTheme)
    val dims by activeSession.dimensions.collectAsState()
    val stretchBg = if (tokens.isLight) {
        tokens.cardBg
    } else {
        CyberColors.VoidBg.copy(alpha = 0.88f)
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .liquidGlassPanel(
                visualTheme = visualTheme,
                intensity = intensity,
                cornerRadius = 8.dp,
                classicFill = stretchBg,
                classicBorder = tokens.primaryAccent,
                glassFill = NeonGlassColors.GlassOverlay.copy(alpha = 0.86f),
                topLeftRim = NeonGlassColors.NeonCyan,
                bottomRightRim = NeonGlassColors.NeonPink,
                topSheenAlpha = 0.16f
            )
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            text = strings.formatStretchBanner(dims.first, dims.second, stretchSummary),
            color = tokens.primaryAccent,
            fontSize = 11.sp,
            fontFamily = LocalCyberMonoFont.current
        )
    }
}

@Composable
private fun BoxScope.EinkAntiGhostingOverlay(einkRefreshSeq: Long, onRequestRefresh: () -> Unit, contentDesc: String) {
    val view = LocalView.current
    var lastHandledSeq by remember { mutableLongStateOf(einkRefreshSeq) }
    var einkPulsePhase by remember { mutableIntStateOf(0) }

    LaunchedEffect(einkRefreshSeq) {
        if (einkRefreshSeq > lastHandledSeq) {
            lastHandledSeq = einkRefreshSeq
            try {
                einkPulsePhase = 1
                withFrameNanos { }
                view.invalidate()
                delay(EINK_BLACK_PULSE_MS)
                einkPulsePhase = 2
                withFrameNanos { }
                view.invalidate()
                delay(EINK_WHITE_PULSE_MS)
            } finally {
                einkPulsePhase = 0
                view.postInvalidate()
            }
        }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(8.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(EinkMonochromeColors.PureWhite.copy(alpha = 0.92f))
            .border(1.dp, EinkMonochromeColors.PureBlack, RoundedCornerShape(8.dp))
            .clickable(onClick = onRequestRefresh)
            .semantics { contentDescription = contentDesc }
            .padding(horizontal = 9.dp, vertical = 4.dp)
    ) {
        Text(
            text = "⟳",
            color = EinkMonochromeColors.PureBlack,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current
        )
    }

    if (einkPulsePhase != 0) {
        val pulseColor = if (einkPulsePhase == 1) Color.Black else Color.White
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(pulseColor)
        )
    }
}

@Composable
internal fun SessionSwitcherRow(
    sessionBindings: DeckSessionDockBindings,
    modifier: Modifier = Modifier,
    tabHeight: Dp = 40.dp
) {
    SharedSessionSwitcherRow(
        dockState = rememberSessionDockState(sessionBindings),
        modifier = modifier,
        tabHeight = tabHeight
    )
}
