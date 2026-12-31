/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.settings.DeckProportionConstraints
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ssh.DisconnectReason
import dev.duoshell.app.ui.i18n.AppStrings
import dev.duoshell.app.ui.i18n.AppStringsZhCn
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.isEink
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import dev.duoshell.terminal.TerminalPaletteSpec
import kotlinx.coroutines.delay

private const val SELECTION_COPIED_BADGE_MS = 1_200L
private const val EINK_BLACK_PULSE_MS = 90L
private const val EINK_WHITE_PULSE_MS = 70L

@Immutable
data class TerminalConnectionBannerSpec(
    val message: String,
    val showRetry: Boolean,
    val isReconnecting: Boolean
)

fun resolveTerminalConnectionBannerSpec(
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
fun resolveTerminalConnectionBannerSpec(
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
fun TerminalSelectionCopiedPillOverlay(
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
fun TerminalConnectionOverlayBanner(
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
    val classicBannerBg = if (tokens.isLight) tokens.cardBg else CyberColors.VoidBg.copy(alpha = 0.92f)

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
            val retryBg = if (isGlass) NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.88f) else tokens.infoBg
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

private data class OverlayControlPillColors(
    val classicFill: Color,
    val classicBorder: Color,
    val glassFill: Color,
    val textColor: Color,
    val strokeWidthDp: Dp
)

private fun resolveOverlayControlPillColors(
    visualTheme: DeckVisualTheme,
    highlighted: Boolean,
    einkPressed: Boolean
): OverlayControlPillColors {
    val tokens = themeSurfaceTokens(visualTheme)
    val isGlass = visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS
    val baseFill = if (highlighted) tokens.selectedBg else tokens.cardBg.copy(alpha = 0.84f)
    val baseBorder = when {
        highlighted -> tokens.primaryAccent
        tokens.isLight -> tokens.borderStrong
        else -> tokens.border
    }
    val glassFill = if (highlighted) {
        NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.88f)
    } else {
        NeonGlassColors.GlassOverlay.copy(alpha = 0.72f)
    }
    val baseText = when {
        highlighted && isGlass -> NeonGlassColors.ActiveCyanInk
        highlighted -> tokens.selectedText
        else -> tokens.primaryAccent
    }
    if (visualTheme.isEink && einkPressed) {
        val invFill = if (highlighted) EinkMonochromeColors.PureWhite else EinkMonochromeColors.PureBlack
        val invText = if (highlighted) EinkMonochromeColors.PureBlack else EinkMonochromeColors.PureWhite
        return OverlayControlPillColors(
            classicFill = invFill,
            classicBorder = EinkMonochromeColors.PureBlack,
            glassFill = glassFill,
            textColor = invText,
            strokeWidthDp = 2.4.dp
        )
    }
    return OverlayControlPillColors(
        classicFill = baseFill,
        classicBorder = baseBorder,
        glassFill = glassFill,
        textColor = baseText,
        strokeWidthDp = 1.dp
    )
}

@Composable
fun DualScreenOverlayControlPill(
    glyph: String,
    contentDesc: String,
    onClick: () -> Unit,
    highlighted: Boolean = false
) {
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val interactionSource = remember { MutableInteractionSource() }
    val einkPressed = rememberEinkHeldPressedState(interactionSource, visualTheme.isEink)
    val colors = resolveOverlayControlPillColors(visualTheme, highlighted, einkPressed)

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .defaultMinSize(minWidth = 42.dp, minHeight = 38.dp)
            .clip(RoundedCornerShape(9.dp))
            .liquidGlassPanel(
                visualTheme = visualTheme,
                intensity = intensity,
                cornerRadius = 9.dp,
                classicFill = colors.classicFill,
                classicBorder = colors.classicBorder,
                glassFill = colors.glassFill,
                topLeftRim = NeonGlassColors.NeonCyan.copy(alpha = if (highlighted) 0.78f else 0.45f),
                bottomRightRim = NeonGlassColors.NeonPinkSoft.copy(alpha = if (highlighted) 0.60f else 0.30f),
                topSheenAlpha = if (highlighted) 0.24f else 0.14f,
                strokeWidthDp = colors.strokeWidthDp
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .semantics { contentDescription = contentDesc }
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Text(
            text = glyph,
            color = colors.textColor,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current
        )
    }
}

@Suppress("LongParameterList")
@Composable
fun PortraitControlStripRow(
    primaryLabel: String,
    primaryHighlighted: Boolean,
    onPrimaryClick: () -> Unit,
    secondaryLabel: String? = null,
    secondaryHighlighted: Boolean = false,
    onSecondaryClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(DeckProportionConstraints.PORTRAIT_CONTROL_STRIP_HEIGHT_DP.dp)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PortraitStripPill(
            label = primaryLabel,
            highlighted = primaryHighlighted,
            onClick = onPrimaryClick,
            modifier = Modifier.weight(1f)
        )
        if (secondaryLabel != null && onSecondaryClick != null) {
            PortraitStripPill(
                label = secondaryLabel,
                highlighted = secondaryHighlighted,
                onClick = onSecondaryClick,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
fun PortraitStripPill(label: String, highlighted: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val tokens = themeSurfaceTokens(visualTheme)
    val textColor = if (highlighted) tokens.selectedText else tokens.textSecondary
    val classicFill = if (highlighted) tokens.selectedBg else tokens.cardBg.copy(alpha = 0.72f)
    val classicBorder = if (tokens.isLight) tokens.border else Color.Transparent

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .liquidGlassPanel(
                visualTheme = visualTheme,
                intensity = intensity,
                cornerRadius = 6.dp,
                classicFill = classicFill,
                classicBorder = classicBorder,
                glassFill = NeonGlassColors.GlassCharPressed.copy(alpha = 0.44f),
                topLeftRim = NeonGlassColors.NeonCyan.copy(alpha = 0.35f),
                bottomRightRim = NeonGlassColors.NeonPinkSoft.copy(alpha = 0.25f),
                topSheenAlpha = 0.10f
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Immutable
data class EinkHostRefreshHooks(
    val onInvalidate: () -> Unit,
    val onPostInvalidate: () -> Unit = onInvalidate
)

@Composable
fun BoxScope.EinkAntiGhostingOverlay(
    einkRefreshSeq: Long,
    onRequestRefresh: () -> Unit,
    contentDesc: String,
    modifier: Modifier = Modifier,
    hostRefreshHooks: EinkHostRefreshHooks? = null
) {
    var lastHandledSeq by remember { mutableLongStateOf(einkRefreshSeq) }
    var einkPulsePhase by remember { mutableIntStateOf(0) }

    LaunchedEffect(einkRefreshSeq) {
        if (einkRefreshSeq > lastHandledSeq) {
            lastHandledSeq = einkRefreshSeq
            try {
                einkPulsePhase = 1
                withFrameNanos { }
                hostRefreshHooks?.onInvalidate?.invoke()
                delay(EINK_BLACK_PULSE_MS)
                einkPulsePhase = 2
                withFrameNanos { }
                hostRefreshHooks?.onInvalidate?.invoke()
                delay(EINK_WHITE_PULSE_MS)
            } finally {
                einkPulsePhase = 0
                hostRefreshHooks?.onPostInvalidate?.invoke()
            }
        }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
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
