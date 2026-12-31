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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ssh.HerdrBoardLine
import dev.duoshell.app.ssh.HerdrLineTone
import dev.duoshell.app.ssh.HerdrTerminalEntry
import dev.duoshell.app.ssh.formatHerdrTargetLabel
import dev.duoshell.app.ui.theme.DeckSurfaceTokens
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.isEink
import dev.duoshell.app.ui.theme.isGlass
import dev.duoshell.app.ui.theme.themeSurfaceTokens

internal data class HerdrPanelHeaderProps(
    val dotColor: Color,
    val selectorLabel: String,
    val pickerOpen: Boolean,
    val isRefreshing: Boolean,
    val hasPickerItems: Boolean,
    val viewMode: HerdrBoardViewMode,
    val liveStreaming: Boolean
)

private data class HerdrPanelHeaderColors(
    val chipBg: Color,
    val chipFg: Color,
    val modeTint: Color
)

private fun resolvePanelHeaderColors(
    props: HerdrPanelHeaderProps,
    visualTheme: DeckVisualTheme,
    tokens: DeckSurfaceTokens
): HerdrPanelHeaderColors {
    val isGlass = visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS
    val chipBg = when {
        props.pickerOpen && visualTheme.isEink -> EinkMonochromeColors.PureBlack
        props.pickerOpen -> tokens.selectedBg
        isGlass -> NeonGlassColors.GlassUtilityBase.copy(alpha = 0.72f)
        else -> tokens.keyFn
    }
    val chipFg = when {
        props.pickerOpen && visualTheme.isEink -> EinkMonochromeColors.PureWhite
        props.pickerOpen -> tokens.selectedText
        else -> tokens.textPrimary
    }
    val isLiveMode = props.viewMode == HerdrBoardViewMode.LIVE_TERMINAL
    val modeTint = when {
        isLiveMode && props.liveStreaming -> tokens.successAccent
        isLiveMode -> tokens.primaryAccent
        else -> tokens.textSecondary
    }
    return HerdrPanelHeaderColors(chipBg = chipBg, chipFg = chipFg, modeTint = modeTint)
}

@Composable
internal fun HerdrPanelHeader(
    props: HerdrPanelHeaderProps,
    onTogglePicker: () -> Unit,
    onToggleViewMode: () -> Unit,
    onRefresh: () -> Unit,
    onExpand: () -> Unit
) {
    val density = LocalDensity.current
    val visualTheme = LocalDeckVisualTheme.current
    val tokens = themeSurfaceTokens(visualTheme)
    val colors = resolvePanelHeaderColors(props, visualTheme, tokens)
    val isLiveMode = props.viewMode == HerdrBoardViewMode.LIVE_TERMINAL
    Row(
        modifier = Modifier.fillMaxWidth().height(20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(props.dotColor))
        Box(
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier
                .weight(1f)
                .height(19.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(colors.chipBg)
                .border(0.8.dp, tokens.border, RoundedCornerShape(5.dp))
                .clickable(enabled = props.hasPickerItems, onClick = onTogglePicker)
                .padding(horizontal = 5.dp)
        ) {
            Text(
                text = props.selectorLabel,
                color = colors.chipFg,
                fontSize = with(density) { 9.dp.toSp() },
                lineHeight = with(density) { 10.5.dp.toSp() },
                fontWeight = FontWeight.SemiBold,
                fontFamily = LocalCyberMonoFont.current,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        HerdrIconPill(if (isLiveMode) "📺" else "📝", colors.modeTint, onToggleViewMode)
        HerdrIconPill(
            if (props.isRefreshing) "⏳" else "↻",
            if (props.isRefreshing) tokens.warningAccent else tokens.textSecondary,
            onRefresh
        )
        HerdrIconPill("⛶", tokens.textSecondary, onExpand)
    }
}

@Composable
internal fun HerdrIconPill(label: String, tint: Color, onClick: () -> Unit, height: Dp = 19.dp) {
    val density = LocalDensity.current
    val visualTheme = LocalDeckVisualTheme.current
    val tokens = themeSurfaceTokens(visualTheme)
    val bg = when {
        visualTheme.isEink -> EinkMonochromeColors.PureWhite
        visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS -> NeonGlassColors.GlassUtilityBase.copy(alpha = 0.72f)
        else -> tokens.keyFn
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .height(height)
            .clip(RoundedCornerShape(5.dp))
            .background(bg)
            .border(0.8.dp, tokens.border, RoundedCornerShape(5.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 5.dp)
    ) {
        Text(
            text = label,
            color = if (visualTheme.isEink) EinkMonochromeColors.PureBlack else tint,
            fontSize = with(density) { 9.5.dp.toSp() },
            lineHeight = with(density) { 11.dp.toSp() },
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
internal fun HerdrTargetSwitcherStrip(
    terminals: List<HerdrTerminalEntry>,
    selectedAddress: String,
    chipHeight: Dp,
    onSelect: (HerdrTerminalEntry) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (entry in terminals) {
            HerdrTargetChip(formatHerdrTargetLabel(entry), entry.address == selectedAddress, chipHeight) {
                onSelect(entry)
            }
        }
    }
}

@Composable
private fun HerdrTargetChip(label: String, selected: Boolean, chipHeight: Dp, onClick: () -> Unit) {
    val density = LocalDensity.current
    val visualTheme = LocalDeckVisualTheme.current
    val tokens = themeSurfaceTokens(visualTheme)
    val (bg, fg, borderColor) = resolveTargetChipColors(selected, visualTheme, tokens)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .height(chipHeight)
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .border(if (visualTheme.isEink) 1.dp else 0.8.dp, borderColor, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp)
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = with(density) { (chipHeight * 0.44f).toSp() },
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            softWrap = false
        )
    }
}

private fun resolveTargetChipColors(
    selected: Boolean,
    visualTheme: DeckVisualTheme,
    tokens: DeckSurfaceTokens
): Triple<Color, Color, Color> = when {
    visualTheme.isEink && selected ->
        Triple(EinkMonochromeColors.PureBlack, EinkMonochromeColors.PureWhite, EinkMonochromeColors.PureBlack)
    visualTheme.isEink ->
        Triple(EinkMonochromeColors.PureWhite, EinkMonochromeColors.PureBlack, EinkMonochromeColors.PureBlack)
    visualTheme.isGlass && selected ->
        Triple(NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.90f), NeonGlassColors.ActiveCyanInk, tokens.border)
    visualTheme.isGlass ->
        Triple(NeonGlassColors.GlassUtilityBase.copy(alpha = 0.62f), tokens.textSecondary, tokens.border)
    selected -> Triple(tokens.selectedBg, tokens.selectedText, tokens.border)
    else -> Triple(tokens.keyFn, tokens.textSecondary, tokens.border)
}

@Composable
internal fun HerdrCompactLinesList(
    lines: List<HerdrBoardLine>,
    compactSpacing: Boolean,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(if (compactSpacing) 1.dp else 2.dp)
    ) {
        for (line in lines) {
            HerdrStyledLineRow(line = line, fontSizeDp = 8.5f, softWrap = true)
        }
    }
}

@Composable
internal fun HerdrStyledLineRow(line: HerdrBoardLine, fontSizeDp: Float, softWrap: Boolean) {
    val density = LocalDensity.current
    val visualTheme = LocalDeckVisualTheme.current
    val tokens = themeSurfaceTokens(visualTheme)
    val isEink = visualTheme.isEink
    if (line.tone == HerdrLineTone.ALERT) {
        HerdrAlertLineRow(line.text, fontSizeDp, softWrap)
        return
    }
    val fg = resolveHerdrLineToneColor(line.tone, visualTheme, tokens)
    val weight = when (line.tone) {
        HerdrLineTone.HEADER -> FontWeight.Bold
        HerdrLineTone.ACTIVE -> FontWeight.SemiBold
        else -> FontWeight.Normal
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = line.text,
            color = fg,
            fontSize = with(density) { fontSizeDp.dp.toSp() },
            lineHeight = with(density) { (fontSizeDp + 2.5f).dp.toSp() },
            fontWeight = weight,
            fontFamily = LocalCyberMonoFont.current,
            softWrap = softWrap
        )
        if (line.tone == HerdrLineTone.HEADER) {
            HorizontalDivider(
                thickness = if (isEink) 1.dp else 0.6.dp,
                color = if (isEink) EinkMonochromeColors.PureBlack else tokens.divider,
                modifier = Modifier.padding(top = 1.5.dp)
            )
        }
    }
}

@Composable
private fun HerdrAlertLineRow(text: String, fontSizeDp: Float, softWrap: Boolean) {
    val density = LocalDensity.current
    val visualTheme = LocalDeckVisualTheme.current
    val tokens = themeSurfaceTokens(visualTheme)
    val isEink = visualTheme.isEink
    val alertBg = if (isEink) EinkMonochromeColors.PureWhite else tokens.dangerBg.copy(alpha = 0.72f)
    val alertBorder = if (isEink) EinkMonochromeColors.PureBlack else tokens.dangerAccent
    val alertFg = if (isEink) EinkMonochromeColors.PureBlack else tokens.dangerAccent
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(4.dp))
            .background(alertBg)
            .border(if (isEink) 1.dp else 0.8.dp, alertBorder, RoundedCornerShape(4.dp))
            .padding(horizontal = 4.dp, vertical = 1.5.dp)
    ) {
        Text(
            text = "[!] $text",
            color = alertFg,
            fontSize = with(density) { fontSizeDp.dp.toSp() },
            lineHeight = with(density) { (fontSizeDp + 2.5f).dp.toSp() },
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current,
            softWrap = softWrap
        )
    }
}

private fun resolveHerdrLineToneColor(
    tone: HerdrLineTone,
    visualTheme: DeckVisualTheme,
    tokens: DeckSurfaceTokens
): Color {
    val isEink = visualTheme.isEink
    val isGlass = visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS
    return when (tone) {
        HerdrLineTone.HEADER -> when {
            isEink -> EinkMonochromeColors.PureBlack
            isGlass -> NeonGlassColors.NeonCyan
            else -> tokens.primaryAccent
        }
        HerdrLineTone.ACTIVE -> if (isEink) EinkMonochromeColors.PureBlack else tokens.successAccent
        HerdrLineTone.DONE -> if (isEink) EinkMonochromeColors.SubInk else tokens.infoAccent
        HerdrLineTone.MUTED -> if (isEink) EinkMonochromeColors.SubInk else tokens.textMuted
        HerdrLineTone.NORMAL,
        HerdrLineTone.ALERT -> if (isEink) EinkMonochromeColors.PureBlack else tokens.textPrimary
    }
}
