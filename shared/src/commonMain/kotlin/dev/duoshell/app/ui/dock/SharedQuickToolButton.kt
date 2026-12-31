/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.dock

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.components.liquidGlassPanel
import dev.duoshell.app.ui.components.rememberEinkHeldPressedState
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.DeckSurfaceTokens
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.isEink
import dev.duoshell.app.ui.theme.themeSurfaceTokens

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
fun QuickToolButton(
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
    val basePalette = resolveQuickToolPalette(spec.accent, spec.active, tokens, intensity)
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

@Composable
fun DeckQuickToolbarRow(buttons: List<QuickToolButtonSpec>, spacing: Dp, buttonHeight: Dp, fontSizeDp: Dp = 11.dp) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(spacing)
    ) {
        for (spec in buttons) {
            QuickToolButton(
                spec = spec,
                modifier = Modifier.weight(spec.weight),
                buttonHeight = buttonHeight,
                fontSizeDp = fontSizeDp
            )
        }
    }
}
