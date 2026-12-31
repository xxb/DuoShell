/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:OptIn(ExperimentalFoundationApi::class)

package dev.duoshell.app.ui.dock

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.platform.DuoShellPlatformCapabilities
import dev.duoshell.app.platform.LocalPlatformCapabilities
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DeckProportionConstraints
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ssh.DisconnectReason
import dev.duoshell.app.ui.components.liquidGlassPanel
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.DeckSurfaceTokens
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import dev.duoshell.app.ui.voice.VoiceHintKind

private val SESSION_TAB_MAX_WIDTH = 180.dp

@Composable
fun DeckBottomDockSeparator() {
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp)
            .height(1.dp)
            .background(tokens.divider)
    )
}

@Composable
fun SessionHostConnectButton(onClick: () -> Unit, modifier: Modifier = Modifier, compact: Boolean = false) {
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
fun SharedSessionSwitcherRow(dockState: SessionDockState, modifier: Modifier = Modifier, tabHeight: Dp = 40.dp) {
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (tab in dockState.tabs) {
            key(tab.id) {
                SharedSessionTabChip(
                    tab = tab,
                    isSelected = tab.id == dockState.activeTabId,
                    isCloseArmed = !tab.isSandbox && dockState.closeArmedTabId == tab.id,
                    tabHeight = tabHeight,
                    dockState = dockState
                )
            }
        }
        dockState.onCreateTab?.let { onCreate ->
            SessionNewTabButton(onClick = onCreate, tabHeight = tabHeight)
        }
    }
}

@Composable
private fun SessionNewTabButton(onClick: () -> Unit, tabHeight: Dp) {
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val tokens = themeSurfaceTokens(visualTheme)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .height(tabHeight)
            .clip(RoundedCornerShape(8.dp))
            .liquidGlassPanel(
                visualTheme = visualTheme,
                intensity = intensity,
                cornerRadius = 8.dp,
                classicFill = tokens.keyFn,
                classicBorder = tokens.border,
                glassFill = NeonGlassColors.GlassUtilityBase.copy(alpha = 0.48f),
                topLeftRim = Color(0xFF66F2FF).copy(alpha = (0.40f + 0.28f * intensity).coerceIn(0f, 0.80f)),
                bottomRightRim = NeonGlassColors.NeonCyan.copy(alpha = (0.30f + 0.26f * intensity).coerceIn(0f, 0.72f)),
                topSheenAlpha = 0.10f
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp)
    ) {
        Text(
            text = "+",
            color = tokens.primaryAccent,
            fontSize = 13.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current
        )
    }
}

@Composable
private fun SharedSessionTabChip(
    tab: SessionTabItem,
    isSelected: Boolean,
    isCloseArmed: Boolean,
    tabHeight: Dp,
    dockState: SessionDockState
) {
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val tokens = themeSurfaceTokens(visualTheme)
    val haptics = LocalHapticFeedback.current
    val tabLedColor = resolveSessionTabLedColor(tab, tokens, visualTheme)
    val displayTitle = tab.title.ifBlank {
        if (tab.isSandbox) LocalAppStrings.current.deck.sessionLocalFallback else "SSH"
    }
    val chipDescription = if (tab.oscTitle.isNotBlank()) "$displayTitle (${tab.oscTitle})" else displayTitle
    val colors = resolveSessionTabColors(isSelected, isCloseArmed, visualTheme, intensity)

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
                    dockState.onToggleCloseArm(tab.id, tab.isSandbox, false)
                    dockState.onSelectTab(tab.id)
                },
                onLongClick = {
                    if (!tab.isSandbox) {
                        if (dockState.hapticEnabled) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                        dockState.onToggleCloseArm(tab.id, tab.isSandbox, true)
                    }
                }
            )
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (!tab.isSandbox) {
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
        if (tab.hasUnreadOutput && !isSelected) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(tokens.infoAccent)
            )
        }
        if (isCloseArmed) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(tokens.dangerBg.copy(alpha = 0.92f))
                    .clickable {
                        dockState.onClearCloseArm()
                        dockState.onCloseTab(tab.id)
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

private fun resolveSessionTabLedColor(
    tab: SessionTabItem,
    tokens: DeckSurfaceTokens,
    visualTheme: DeckVisualTheme
): Color = when (tab.connectionState) {
    ConnectionState.CONNECTED -> tokens.successAccent
    ConnectionState.CONNECTING -> tokens.warningAccent
    ConnectionState.ERROR -> tokens.dangerAccent
    ConnectionState.DISCONNECTED ->
        if (tab.disconnectReason == DisconnectReason.ABNORMAL_DROP) tokens.dangerAccent else tokens.textMuted
    ConnectionState.SANDBOX -> if (visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS) {
        NeonGlassColors.NeonCyan
    } else {
        tokens.infoAccent
    }
}

@Suppress("LongParameterList")
@Composable
fun SharedMergedDeckBottomDock(
    handMode: DeckHandMode,
    sessionDockState: SessionDockState,
    dockToolState: SharedDockToolState,
    toolCallbacks: SharedDockToolCallbacks,
    dockHeight: Dp = DeckProportionConstraints.BOTTOM_DOCK_HEIGHT_DP.dp,
    capabilities: DuoShellPlatformCapabilities = LocalPlatformCapabilities.current
) {
    val strings = LocalAppStrings.current
    val density = LocalDensity.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val rowHeight = maxOf(38.dp, with(density) { 15.sp.toDp() + 16.dp })

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(dockHeight)
    ) {
        val isCompactWidth = maxWidth < 245.dp
        val buttonSpacing = if (isCompactWidth) 3.dp else 5.dp
        val buttonFontSizeDp = if (isCompactWidth) 9.5.dp else 11.dp
        val env = DockButtonStyleEnv(
            tokens = tokens,
            strings = strings,
            sshSyncConnected = dockToolState.sshSyncAvailable,
            capabilities = capabilities
        )
        val buttons = if (dockToolState.isStreamlinedLayout) {
            buildStreamlinedDockButtonSpecs(isCompactWidth, dockToolState, toolCallbacks, env)
        } else {
            buildMergedDockButtonSpecs(handMode, isCompactWidth, dockToolState, toolCallbacks, env)
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(dockHeight)
                .padding(horizontal = if (isCompactWidth) 4.dp else 6.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(rowHeight),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                SessionHostConnectButton(
                    onClick = toolCallbacks.onOpenHosts,
                    modifier = Modifier.fillMaxHeight()
                )
                if (dockToolState.voiceListening || dockToolState.voicePartial.isNotEmpty()) {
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
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    SharedSessionSwitcherRow(
                        dockState = sessionDockState,
                        modifier = Modifier.weight(1f),
                        tabHeight = rowHeight
                    )
                }
            }
            DeckQuickToolbarRow(
                buttons = buttons,
                spacing = buttonSpacing,
                buttonHeight = rowHeight,
                fontSizeDp = buttonFontSizeDp
            )
        }
    }
}
