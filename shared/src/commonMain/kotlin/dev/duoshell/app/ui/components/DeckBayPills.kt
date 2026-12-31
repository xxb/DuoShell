/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.themeSurfaceTokens

private data class CompactBayPillColors(
    val bg: Color,
    val fg: Color,
    val border: Color
)

private data class CompactBayPillMetrics(
    val cornerDp: Dp,
    val horizPadDp: Dp,
    val fontSizeDp: Dp,
    val lineHeightDp: Dp
)

private fun resolveCompactBayPillColors(
    selected: Boolean,
    visualTheme: DeckVisualTheme,
    intensity: Float
): CompactBayPillColors {
    if (visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS) {
        return if (selected) {
            CompactBayPillColors(
                bg = NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.88f),
                fg = NeonGlassColors.ActiveCyanInk,
                border = Color(0xFFE8FDFF)
            )
        } else {
            CompactBayPillColors(
                bg = NeonGlassColors.GlassUtilityBase.copy(alpha = 0.50f),
                fg = NeonGlassColors.InkUtilitySub,
                border = NeonGlassColors.NeonCyanSoft.copy(alpha = 0.30f + 0.18f * intensity)
            )
        }
    }
    val tokens = themeSurfaceTokens(visualTheme)
    return if (selected) {
        CompactBayPillColors(bg = tokens.selectedBg, fg = tokens.selectedText, border = tokens.selectedBg)
    } else {
        CompactBayPillColors(bg = tokens.cardBg, fg = tokens.textSecondary, border = tokens.border)
    }
}

private fun resolveCompactBayPillMetrics(isFullTab: Boolean): CompactBayPillMetrics = if (isFullTab) {
    CompactBayPillMetrics(cornerDp = 8.dp, horizPadDp = 10.dp, fontSizeDp = 11.5.dp, lineHeightDp = 13.dp)
} else {
    CompactBayPillMetrics(cornerDp = 6.dp, horizPadDp = 7.dp, fontSizeDp = 9.5.dp, lineHeightDp = 11.dp)
}

@Composable
fun CompactBayPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    pillHeightDp: Dp = 22.dp
) {
    val density = LocalDensity.current
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val colors = resolveCompactBayPillColors(selected, visualTheme, intensity)
    val pillMetrics = resolveCompactBayPillMetrics(pillHeightDp >= 26.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(pillHeightDp)
            .clip(RoundedCornerShape(pillMetrics.cornerDp))
            .background(colors.bg)
            .border(0.8.dp, colors.border, RoundedCornerShape(pillMetrics.cornerDp))
            .clickable(onClick = onClick)
            .padding(horizontal = pillMetrics.horizPadDp)
    ) {
        Text(
            text = label,
            color = colors.fg,
            fontSize = with(density) { pillMetrics.fontSizeDp.toSp() },
            lineHeight = with(density) { pillMetrics.lineHeightDp.toSp() },
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
internal fun RestoreModulePill(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val visualTheme = LocalDeckVisualTheme.current
    val isGlass = visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS
    val tokens = themeSurfaceTokens(visualTheme)
    val bg = if (isGlass) NeonGlassColors.GlassUtilityBase.copy(alpha = 0.42f) else tokens.cardBg.copy(alpha = 0.85f)
    val fg = if (isGlass) NeonGlassColors.InkUtilitySub.copy(alpha = 0.85f) else tokens.textSecondary
    val border = if (isGlass) NeonGlassColors.NeonCyanSoft.copy(alpha = 0.32f) else tokens.border.copy(alpha = 0.85f)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(20.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .border(0.8.dp, border, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp)
    ) {
        Text(
            text = LocalAppStrings.current.deck.bayRestoreModule,
            color = fg,
            fontSize = with(density) { 9.dp.toSp() },
            lineHeight = with(density) { 11.dp.toSp() },
            fontWeight = FontWeight.Medium,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            softWrap = false
        )
    }
}
