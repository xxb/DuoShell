/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.DeckKeyGridBindings
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.ParchmentColors
import dev.duoshell.app.ui.theme.isEink

internal val T9_LEFT_RAIL_SYMBOLS: List<String> = listOf(
    "，", "。", "？", "！", "、", "：", "；", "“",
    "”", "（", "）", "…", "—", "/", "-", "_",
    ".", "@", "~", ":", "=", "*", "#", "|"
)

@Immutable
internal data class T9GridGeometrySpec(
    val columnCount: Int = 5,
    val rowCount: Int = 4,
    val gapDp: Float = 6.0f,
    val edgePadDp: Float = 4.0f
)

@Immutable
internal data class T9LeftColumnSlotDp(
    val leftDp: Float,
    val topDp: Float,
    val widthDp: Float,
    val heightDp: Float
)

/**
 * Computes the height fraction of rows 0..2 out of the 4-row T9 matrix so the left scrollable
 * symbol rail stays aligned cleanly above the bottom-left `符号` key (`row 3`).
 */
internal fun resolveT9TopThreeRowsFraction(rowHeightWeights: List<Float>): Float {
    if (rowHeightWeights.size < 4) return 0.75f
    val fourRows = rowHeightWeights.take(4)
    if (fourRows.any { !it.isFinite() || it <= 0f }) return 0.75f
    val sumAll = fourRows.sum()
    if (sumAll <= 0f) return 0.75f
    return (fourRows[0] + fourRows[1] + fourRows[2]) / sumAll
}

/**
 * Matches [buildHitCells]'s 5-column × 4-row ortholinear geometry so left-column T9 overlays
 * align edge-for-edge with underlying keycaps without double borders or inset bleed.
 */
internal fun resolveT9LeftColumnSlotDp(
    totalWidthDp: Float,
    totalHeightDp: Float,
    rowHeightWeights: List<Float> = emptyList(),
    coverRowCount: Int = 3,
    geometry: T9GridGeometrySpec = T9GridGeometrySpec()
): T9LeftColumnSlotDp {
    val cols = geometry.columnCount.coerceAtLeast(1)
    val rows = geometry.rowCount.coerceAtLeast(1)
    val covered = coverRowCount.coerceIn(1, rows)
    val gap = geometry.gapDp.coerceAtLeast(0f)
    val pad = geometry.edgePadDp.coerceAtLeast(0f).coerceAtMost(gap)
    if (totalWidthDp <= 10f || totalHeightDp <= 10f) {
        return T9LeftColumnSlotDp(leftDp = pad, topDp = pad, widthDp = 0f, heightDp = 0f)
    }
    val colWidth = ((totalWidthDp - 2f * pad - gap * (cols - 1)) / cols.toFloat()).coerceAtLeast(8f)
    val validWeights = rowHeightWeights.size >= rows &&
        rowHeightWeights.take(rows).all { it.isFinite() && it > 0f }
    val rowHeights = if (validWeights) {
        val weights = rowHeightWeights.take(rows)
        val usableH = (totalHeightDp - 2f * pad - gap * (rows - 1)).coerceAtLeast(12f * rows)
        val totalWeight = weights.sum().coerceAtLeast(0.01f)
        FloatArray(rows) { idx ->
            (usableH * (weights[idx] / totalWeight)).coerceAtLeast(12f)
        }
    } else {
        val uniformH = ((totalHeightDp - 2f * pad - gap * (rows - 1)) / rows.toFloat()).coerceAtLeast(12f)
        FloatArray(rows) { uniformH }
    }
    val rowHeightsSum = (0 until covered).sumOf { rowHeights[it].toDouble() }.toFloat()
    val slotHeight = (rowHeightsSum + gap * (covered - 1)).coerceAtLeast(0f)
    return T9LeftColumnSlotDp(
        leftDp = pad,
        topDp = pad,
        widthDp = colWidth,
        heightDp = slotHeight
    )
}

internal fun resolveT9HiddenLeftColumnRowCount(t9ModeActive: Boolean, imeSnapshot: LiteEngineSnapshot): Int {
    if (!t9ModeActive) return 0
    val hasSyllables = imeSnapshot.hasPreEdit &&
        (imeSnapshot.lockedT9Syllables.isNotEmpty() || imeSnapshot.t9SyllableOptions.isNotEmpty())
    return if (hasSyllables) 4 else 3
}

private data class T9LeftRailVisuals(
    val containerFill: Color,
    val containerBorder: Color,
    val glassContainerFill: Color,
    val glassContainerRim: Color,
    val pressedFill: Color,
    val dividerColor: Color,
    val symbolInk: Color,
    val pressedInk: Color
)

private fun resolveT9LeftRailVisuals(themeStyle: CandidateBarThemeStyle): T9LeftRailVisuals {
    val k = themeStyle.intensity
    return when (themeStyle.visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS -> T9LeftRailVisuals(
            containerFill = CyberColors.KeyFunction,
            containerBorder = CyberColors.KeyBorder,
            glassContainerFill = NeonGlassColors.GlassCard.copy(alpha = 0.72f),
            glassContainerRim = NeonGlassColors.NeonCyanSoft.copy(alpha = (0.34f + 0.18f * k).coerceIn(0f, 0.70f)),
            pressedFill = NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.24f),
            dividerColor = Color(0xFF66F2FF).copy(alpha = 0.18f),
            symbolInk = NeonGlassColors.InkUtility,
            pressedInk = NeonGlassColors.InkUtility
        )
        DeckVisualTheme.CLASSIC_CHARCOAL -> T9LeftRailVisuals(
            containerFill = CyberColors.KeyFunction,
            containerBorder = CyberColors.KeyBorder,
            glassContainerFill = CyberColors.KeyFunction,
            glassContainerRim = CyberColors.KeyBorder,
            pressedFill = CyberColors.KeyPressed,
            dividerColor = CyberColors.KeyBorder.copy(alpha = 0.65f),
            symbolInk = CyberColors.TextPrimary,
            pressedInk = CyberColors.TextPrimary
        )
        DeckVisualTheme.PAPER_PARCHMENT -> T9LeftRailVisuals(
            containerFill = ParchmentColors.KeyFn,
            containerBorder = ParchmentColors.Border,
            glassContainerFill = ParchmentColors.KeyFn,
            glassContainerRim = ParchmentColors.Border,
            pressedFill = ParchmentColors.KeyPressed,
            dividerColor = ParchmentColors.Border.copy(alpha = 0.55f),
            symbolInk = ParchmentColors.TextPrimary,
            pressedInk = ParchmentColors.TextPrimary
        )
        DeckVisualTheme.EINK_MONOCHROME -> T9LeftRailVisuals(
            containerFill = EinkMonochromeColors.KeyFn,
            containerBorder = EinkMonochromeColors.PureBlack,
            glassContainerFill = EinkMonochromeColors.KeyFn,
            glassContainerRim = EinkMonochromeColors.PureBlack,
            pressedFill = EinkMonochromeColors.KeyPressed,
            dividerColor = EinkMonochromeColors.PureBlack.copy(alpha = 0.28f),
            symbolInk = EinkMonochromeColors.PureBlack,
            pressedInk = EinkMonochromeColors.PureWhite
        )
    }
}

/**
 * WeChat-IME-style vertically scrollable symbol rail aligned to Col 0 Rows 0..2 in idle T9 mode,
 * framed by a single keycap-matched border with borderless symbol rows and subtle hairline dividers.
 */
@Composable
internal fun T9LeftSymbolScrollColumn(bindings: DeckKeyGridBindings, modifier: Modifier = Modifier) {
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val themeStyle = CandidateBarThemeStyle(visualTheme = visualTheme, intensity = intensity)
    val visuals = resolveT9LeftRailVisuals(themeStyle)
    val touchSwallow = remember { MutableInteractionSource() }
    val cornerDp = if (visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS) 9.2.dp else 7.dp

    BoxWithConstraints(
        modifier = modifier
            .clip(RoundedCornerShape(cornerDp))
            .liquidGlassPanel(
                visualTheme = visualTheme,
                intensity = intensity,
                cornerRadius = cornerDp,
                classicFill = visuals.containerFill,
                classicBorder = visuals.containerBorder,
                glassFill = visuals.glassContainerFill,
                topLeftRim = visuals.glassContainerRim,
                bottomRightRim = visuals.glassContainerRim,
                topSheenAlpha = 0.10f,
                strokeWidthDp = 1.dp
            )
            .clickable(interactionSource = touchSwallow, indication = null, onClick = {})
    ) {
        val buttonHeightDp: Dp = (maxHeight / 3.35f).coerceIn(36.dp, 54.dp)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            T9_LEFT_RAIL_SYMBOLS.forEachIndexed { index, sym ->
                T9LeftRailSymbolButton(
                    symbol = sym,
                    heightDp = buttonHeightDp,
                    visuals = visuals,
                    onTap = { dispatchT9RailSymbol(bindings, sym) }
                )
                if (index < T9_LEFT_RAIL_SYMBOLS.lastIndex) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp)
                            .height(0.6.dp)
                            .background(visuals.dividerColor)
                    )
                }
            }
        }
    }
}

@Composable
private fun T9LeftRailSymbolButton(symbol: String, heightDp: Dp, visuals: T9LeftRailVisuals, onTap: () -> Unit) {
    val visualTheme = LocalDeckVisualTheme.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed = rememberEinkHeldPressedState(
        interactionSource = interactionSource,
        isEinkTheme = visualTheme.isEink
    )
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .height(heightDp)
            .background(if (isPressed) visuals.pressedFill else Color.Transparent)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onTap
            )
            .padding(horizontal = 4.dp)
    ) {
        Text(
            text = symbol,
            color = if (isPressed) visuals.pressedInk else visuals.symbolInk,
            fontSize = 18.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            overflow = TextOverflow.Clip
        )
    }
}

private fun dispatchT9RailSymbol(bindings: DeckKeyGridBindings, symbol: String) {
    val spec = KeySpec(label = symbol, action = "ASCII_SYMBOL:$symbol", style = "punctuation")
    bindings.feedbackController.onKeyPress(
        spec = spec,
        hapticEnabled = bindings.hapticEnabled,
        hapticStrength = bindings.hapticStrength,
        soundEnabled = bindings.soundEnabled,
        soundVolume = bindings.soundVolume,
        soundStyle = bindings.soundStyle,
        bandConfig = bindings.bandConfig
    )
    bindings.onStrikeContact()
    bindings.onKeyDown(spec)
    bindings.onKeyUp(spec, false)
}
