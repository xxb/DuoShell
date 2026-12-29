/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import android.graphics.Typeface
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.settings.KeyboardMode
import dev.duoshell.app.ssh.AntigravityMicBridge
import dev.duoshell.app.ssh.AntigravityMicState
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ssh.DisconnectReason
import dev.duoshell.app.ssh.HerdrBoardSnapshot
import dev.duoshell.app.ssh.ShellSession
import dev.duoshell.app.ssh.SshSessionManager
import dev.duoshell.app.ssh.isHerdrAgentTerminal
import dev.duoshell.app.ui.components.liquidGlassPanel
import dev.duoshell.app.ui.components.rememberEinkHeldPressedState
import dev.duoshell.app.ui.components.resolveEffectiveTerminalFontSize
import dev.duoshell.app.ui.i18n.AppStrings
import dev.duoshell.app.ui.i18n.AppStringsZhCn
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.DeckSurfaceTokens
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.ParchmentColors
import dev.duoshell.app.ui.theme.isEink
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
private const val SELECTION_COPIED_BADGE_MS = 1_200L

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

internal data class TerminalConnectionBannerSpec(
    val message: String,
    val showRetry: Boolean,
    val isReconnecting: Boolean
)

internal fun resolveTerminalConnectionBannerSpec(
    isSandbox: Boolean,
    connectionState: ConnectionState,
    disconnectReason: DisconnectReason,
    bannerMessage: String?,
    bannerDismissed: Boolean
): TerminalConnectionBannerSpec? = resolveTerminalConnectionBannerSpec(
    isSandbox = isSandbox,
    connectionState = connectionState,
    disconnectReason = disconnectReason,
    bannerMessage = bannerMessage,
    bannerDismissed = bannerDismissed,
    strings = AppStringsZhCn
)

@Suppress("LongParameterList")
internal fun resolveTerminalConnectionBannerSpec(
    isSandbox: Boolean,
    connectionState: ConnectionState,
    disconnectReason: DisconnectReason,
    bannerMessage: String?,
    bannerDismissed: Boolean,
    strings: AppStrings
): TerminalConnectionBannerSpec? {
    if (isSandbox || bannerDismissed) return null
    return when (connectionState) {
        ConnectionState.CONNECTED,
        ConnectionState.SANDBOX -> null
        ConnectionState.CONNECTING -> if (disconnectReason == DisconnectReason.ABNORMAL_DROP) {
            TerminalConnectionBannerSpec(
                message = bannerMessage?.takeIf { it.isNotBlank() } ?: strings.deck.bannerAutoReconnecting,
                showRetry = false,
                isReconnecting = true
            )
        } else {
            null
        }
        ConnectionState.ERROR -> TerminalConnectionBannerSpec(
            message = bannerMessage?.takeIf { it.isNotBlank() } ?: strings.deck.bannerConnectionLost,
            showRetry = true,
            isReconnecting = false
        )
        ConnectionState.DISCONNECTED -> if (disconnectReason != DisconnectReason.NONE) {
            TerminalConnectionBannerSpec(
                message = bannerMessage?.takeIf { it.isNotBlank() } ?: strings.deck.bannerSessionDisconnected,
                showRetry = true,
                isReconnecting = false
            )
        } else {
            null
        }
    }
}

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
private fun TerminalSelectionCopiedPillOverlay(
    copiedBadgeSeq: Long,
    paletteSpec: TerminalPaletteSpec,
    modifier: Modifier = Modifier
) {
    var visible by remember { mutableStateOf(false) }
    var lastHandledSeq by remember { mutableLongStateOf(copiedBadgeSeq) }
    LaunchedEffect(copiedBadgeSeq) {
        if (copiedBadgeSeq > lastHandledSeq) {
            lastHandledSeq = copiedBadgeSeq
            visible = true
            delay(SELECTION_COPIED_BADGE_MS)
            visible = false
        }
    }
    if (!visible) return

    val strings = LocalAppStrings.current
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val tokens = themeSurfaceTokens(visualTheme)
    val isMono = paletteSpec.isMonochrome
    val bgColor = if (isMono) EinkMonochromeColors.PureBlack else tokens.selectedBg
    val borderColor = if (isMono) EinkMonochromeColors.PureBlack else tokens.primaryAccent
    val textColor = if (isMono) EinkMonochromeColors.PureWhite else tokens.selectedText

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .liquidGlassPanel(
                visualTheme = visualTheme,
                intensity = intensity,
                cornerRadius = 999.dp,
                classicFill = bgColor,
                classicBorder = borderColor,
                glassFill = NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.92f),
                topLeftRim = Color(0xFFE8FDFF),
                bottomRightRim = NeonGlassColors.NeonCyan,
                topSheenAlpha = 0.18f
            )
            .padding(horizontal = 12.dp, vertical = 4.dp)
    ) {
        Text(
            text = strings.deck.terminalSelectionCopiedBadge,
            color = if (visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS && !isMono) {
                NeonGlassColors.ActiveCyanInk
            } else {
                textColor
            },
            fontSize = 11.sp,
            lineHeight = 13.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current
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
private fun TerminalConnectionOverlayBanner(
    spec: TerminalConnectionBannerSpec,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val isGlass = visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS
    val tokens = themeSurfaceTokens(visualTheme)
    val accent = if (spec.isReconnecting) tokens.warningAccent else tokens.dangerAccent
    val topRim = if (spec.isReconnecting) CyberColors.CyberAmber else NeonGlassColors.NeonPink
    val bottomRim = if (spec.isReconnecting) NeonGlassColors.NeonCyan else CyberColors.DangerRed
    val classicBannerBg = if (tokens.isLight) {
        tokens.cardBg
    } else {
        CyberColors.VoidBg.copy(alpha = 0.92f)
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .liquidGlassPanel(
                visualTheme = visualTheme,
                intensity = intensity,
                cornerRadius = 8.dp,
                classicFill = classicBannerBg,
                classicBorder = accent,
                glassFill = NeonGlassColors.GlassOverlay.copy(alpha = 0.90f),
                topLeftRim = topRim,
                bottomRightRim = bottomRim,
                topSheenAlpha = 0.14f
            )
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(accent)
        )
        Text(
            text = spec.message,
            color = tokens.textPrimary,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            fontFamily = LocalCyberMonoFont.current,
            modifier = Modifier.weight(1f, fill = false)
        )
        if (spec.showRetry) {
            val retryBg = if (isGlass) {
                NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.88f)
            } else {
                tokens.infoBg
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(retryBg)
                    .clickable(onClick = onRetry)
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    text = LocalAppStrings.current.common.retry,
                    color = if (isGlass) NeonGlassColors.ActiveCyanInk else tokens.infoAccent,
                    fontSize = 11.sp,
                    lineHeight = 13.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = LocalCyberMonoFont.current
                )
            }
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .clip(RoundedCornerShape(5.dp))
                .clickable(onClick = onDismiss)
                .padding(horizontal = 4.dp, vertical = 2.dp)
        ) {
            Text(
                text = "✕",
                color = tokens.textSecondary,
                fontSize = 11.sp,
                lineHeight = 13.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

private data class SessionTabColors(
    val classicFill: Color,
    val classicBorder: Color,
    val glassFill: Color,
    val topLeftRim: Color,
    val bottomRightRim: Color,
    val textColor: Color,
    val topSheenAlpha: Float
)

private fun resolveSessionTabColors(
    isSelected: Boolean,
    isCloseArmed: Boolean,
    visualTheme: DeckVisualTheme,
    intensity: Float
): SessionTabColors {
    val isGlass = visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS
    val tokens = themeSurfaceTokens(visualTheme)
    val base = if (isSelected) {
        SessionTabColors(
            classicFill = tokens.keyBase,
            classicBorder = if (tokens.isLight) tokens.primaryAccent else Color(0xFF5A5E6C),
            glassFill = NeonGlassColors.GlassCharPressed.copy(alpha = 0.68f),
            topLeftRim = Color(0xFFFF72D4).copy(alpha = 0.90f),
            bottomRightRim = NeonGlassColors.NeonCyan.copy(alpha = 0.84f),
            textColor = tokens.textPrimary,
            topSheenAlpha = 0.18f
        )
    } else {
        SessionTabColors(
            classicFill = if (tokens.isLight) tokens.keyFn else tokens.cardBg,
            classicBorder = tokens.border,
            glassFill = NeonGlassColors.GlassUtilityBase.copy(alpha = 0.44f),
            topLeftRim = Color(0xFF66F2FF).copy(alpha = (0.38f + 0.28f * intensity).coerceIn(0f, 0.76f)),
            bottomRightRim = NeonGlassColors.NeonCyan.copy(alpha = (0.28f + 0.26f * intensity).coerceIn(0f, 0.68f)),
            textColor = tokens.textSecondary,
            topSheenAlpha = 0.08f
        )
    }
    if (!isCloseArmed) return base
    return base.copy(
        classicBorder = tokens.dangerAccent,
        topLeftRim = CyberColors.DangerRed,
        bottomRightRim = NeonGlassColors.NeonPink
    )
}

@Composable
internal fun SessionSwitcherRow(
    sessionBindings: DeckSessionDockBindings,
    modifier: Modifier = Modifier,
    tabHeight: Dp = 40.dp
) {
    val activeSessionId = sessionBindings.activeSession?.id
    val closeArmedSessionId = sessionBindings.dialogState.closeArmedSessionId

    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (s in sessionBindings.sessions) {
            SessionTabChip(
                session = s,
                isSelected = s.id == activeSessionId,
                isCloseArmed = !s.isSandbox && closeArmedSessionId == s.id,
                tabHeight = tabHeight,
                sessionBindings = sessionBindings
            )
        }
    }
}

private val SESSION_TAB_MAX_WIDTH = 180.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SessionTabChip(
    session: ShellSession,
    isSelected: Boolean,
    isCloseArmed: Boolean,
    tabHeight: Dp,
    sessionBindings: DeckSessionDockBindings
) {
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val tokens = themeSurfaceTokens(visualTheme)
    val haptics = LocalHapticFeedback.current
    val tabTitle by session.titleState.collectAsState()
    val oscTitle by session.oscTitleState.collectAsState()
    val connState by key(session.state) { session.state.collectAsState() }
    val disconnectReason by key(session.disconnectReasonState) { session.disconnectReasonState.collectAsState() }
    val tabLedColor = when (connState) {
        ConnectionState.CONNECTED -> tokens.successAccent
        ConnectionState.CONNECTING -> tokens.warningAccent
        ConnectionState.ERROR -> tokens.dangerAccent
        ConnectionState.DISCONNECTED ->
            if (disconnectReason == DisconnectReason.ABNORMAL_DROP) tokens.dangerAccent else tokens.textMuted
        ConnectionState.SANDBOX -> if (visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS) {
            NeonGlassColors.NeonCyan
        } else {
            tokens.infoAccent
        }
    }
    val displayTitle = tabTitle.ifBlank {
        if (session.isSandbox) LocalAppStrings.current.deck.sessionLocalFallback else "SSH"
    }
    val chipDescription = if (oscTitle.isNotBlank()) {
        "$displayTitle ($oscTitle)"
    } else {
        displayTitle
    }
    val colors = resolveSessionTabColors(
        isSelected = isSelected,
        isCloseArmed = isCloseArmed,
        visualTheme = visualTheme,
        intensity = intensity
    )

    Row(
        modifier = Modifier
            .height(tabHeight)
            .widthIn(max = SESSION_TAB_MAX_WIDTH)
            .clip(RoundedCornerShape(8.dp))
            .semantics { contentDescription = chipDescription }
            .liquidGlassPanel(
                visualTheme = visualTheme,
                intensity = intensity,
                cornerRadius = 8.dp,
                classicFill = colors.classicFill,
                classicBorder = colors.classicBorder,
                glassFill = colors.glassFill,
                topLeftRim = colors.topLeftRim,
                bottomRightRim = colors.bottomRightRim,
                topSheenAlpha = colors.topSheenAlpha
            )
            .combinedClickable(
                onClick = {
                    sessionBindings.dialogState.resolveCloseArmedSession(
                        targetSessionId = session.id,
                        isSandbox = session.isSandbox,
                        isLongPress = false
                    )
                    sessionBindings.onSelectSession(session.id)
                },
                onLongClick = {
                    if (!session.isSandbox) {
                        if (sessionBindings.hapticEnabled) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                        sessionBindings.dialogState.resolveCloseArmedSession(
                            targetSessionId = session.id,
                            isSandbox = session.isSandbox,
                            isLongPress = true
                        )
                    }
                }
            )
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (!session.isSandbox) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(tabLedColor)
            )
        }
        Text(
            text = displayTitle,
            color = colors.textColor,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            fontFamily = LocalCyberMonoFont.current,
            modifier = Modifier.weight(1f, fill = false)
        )
        if (isCloseArmed) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(tokens.dangerBg.copy(alpha = 0.92f))
                    .clickable {
                        sessionBindings.dialogState.clearCloseArmedSession()
                        sessionBindings.onCloseSession(session.id)
                    }
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = "✕",
                    color = tokens.dangerAccent,
                    fontSize = 12.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

private data class QuickToolPalette(
    val classicBg: Color,
    val classicBorder: Color,
    val glassBg: Color,
    val glassTopRim: Color,
    val glassBottomRim: Color,
    val textColor: Color
)

private fun resolveQuickToolPalette(
    accent: Color,
    active: Boolean,
    tokens: DeckSurfaceTokens,
    intensity: Float
): QuickToolPalette {
    val isGlass = tokens.visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS
    val isDangerActive = active && (accent == tokens.dangerAccent || accent == CyberColors.DangerRed)
    return when {
        isDangerActive -> QuickToolPalette(
            classicBg = tokens.dangerBg,
            classicBorder = tokens.dangerAccent,
            glassBg = CyberColors.DangerRedDim.copy(alpha = 0.85f),
            glassTopRim = CyberColors.DangerRed,
            glassBottomRim = NeonGlassColors.NeonPink,
            textColor = tokens.dangerAccent
        )
        active -> QuickToolPalette(
            classicBg = tokens.selectedBg,
            classicBorder = tokens.selectedBg,
            glassBg = NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.90f),
            glassTopRim = Color(0xFFE8FDFF),
            glassBottomRim = NeonGlassColors.NeonPink.copy(alpha = 0.82f),
            textColor = if (isGlass) NeonGlassColors.ActiveCyanInk else tokens.selectedText
        )
        else -> QuickToolPalette(
            classicBg = tokens.keyFn,
            classicBorder = tokens.border,
            glassBg = NeonGlassColors.GlassUtilityBase.copy(alpha = 0.54f),
            glassTopRim = Color(0xFF66F2FF).copy(alpha = (0.48f + 0.32f * intensity).coerceIn(0f, 0.86f)),
            glassBottomRim = NeonGlassColors.NeonCyan.copy(alpha = (0.38f + 0.32f * intensity).coerceIn(0f, 0.80f)),
            textColor = if (isGlass && accent == CyberColors.TextUtility) NeonGlassColors.InkUtility else accent
        )
    }
}

private fun applyEinkPressedQuickToolPalette(
    palette: QuickToolPalette,
    isEink: Boolean,
    pressed: Boolean
): Pair<QuickToolPalette, Dp> {
    if (!isEink || !pressed) return palette to 1.dp
    val invBg = if (palette.classicBg == EinkMonochromeColors.PureBlack) {
        EinkMonochromeColors.PureWhite
    } else {
        EinkMonochromeColors.PureBlack
    }
    val invInk = if (invBg == EinkMonochromeColors.PureBlack) {
        EinkMonochromeColors.PureWhite
    } else {
        EinkMonochromeColors.PureBlack
    }
    return palette.copy(
        classicBg = invBg,
        classicBorder = EinkMonochromeColors.PureBlack,
        textColor = invInk
    ) to 2.4.dp
}

@Composable
internal fun QuickToolButton(
    spec: QuickToolButtonSpec,
    modifier: Modifier = Modifier,
    buttonHeight: Dp = 38.dp,
    fontSizeDp: Dp = 11.dp,
    horizontalPadding: Dp = 0.dp
) {
    val density = LocalDensity.current
    val fixedFontSize = with(density) { fontSizeDp.toSp() }
    val fixedLineHeight = with(density) { (fontSizeDp + 2.dp).toSp() }
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val tokens = themeSurfaceTokens(visualTheme)
    val basePalette = resolveQuickToolPalette(
        accent = spec.accent,
        active = spec.active,
        tokens = tokens,
        intensity = intensity
    )
    val interactionSource = remember { MutableInteractionSource() }
    val einkPressed = rememberEinkHeldPressedState(interactionSource, visualTheme.isEink)
    val (palette, strokeWidthDp) = applyEinkPressedQuickToolPalette(basePalette, visualTheme.isEink, einkPressed)
    val contentDesc = spec.contentDescription
    val semanticsModifier = if (contentDesc != null) {
        Modifier.semantics { contentDescription = contentDesc }
    } else {
        Modifier
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(buttonHeight)
            .clip(RoundedCornerShape(8.dp))
            .then(semanticsModifier)
            .liquidGlassPanel(
                visualTheme = visualTheme,
                intensity = intensity,
                cornerRadius = 8.dp,
                classicFill = palette.classicBg,
                classicBorder = palette.classicBorder,
                glassFill = palette.glassBg,
                topLeftRim = palette.glassTopRim,
                bottomRightRim = palette.glassBottomRim,
                topSheenAlpha = if (spec.active) 0.24f else 0.11f,
                strokeWidthDp = strokeWidthDp
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = spec.onClick
            )
            .padding(horizontal = horizontalPadding)
    ) {
        Text(
            text = spec.label,
            color = palette.textColor,
            fontSize = fixedFontSize,
            lineHeight = fixedLineHeight,
            fontWeight = FontWeight.SemiBold,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip
        )
    }
}
