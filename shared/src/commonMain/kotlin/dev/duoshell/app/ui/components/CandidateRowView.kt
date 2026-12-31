/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.LocalCyberMonoFont

@Composable
fun CandidateRowView(
    slots: List<CandidateCellSlot>,
    themeStyle: CandidateBarThemeStyle,
    rowStyle: CandidateRowStyle = CandidateRowStyle(),
    onSelectCandidate: (Int) -> Unit
) {
    val cellCorner = when (themeStyle.visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS -> 10.dp
        DeckVisualTheme.CLASSIC_CHARCOAL,
        DeckVisualTheme.PAPER_PARCHMENT,
        DeckVisualTheme.EINK_MONOCHROME -> 8.5.dp
    }
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(rowStyle.rowHeightDp + rowStyle.topHitPadDp + rowStyle.bottomHitPadDp)
    ) {
        val edgePadSumDp = rowStyle.startEdgeHitPadDp.value + rowStyle.endEdgeHitPadDp.value
        val rowWidthDp = if (rowStyle.availableRowWidthDp > 0f) {
            rowStyle.availableRowWidthDp
        } else {
            (maxWidth.value - edgePadSumDp).coerceAtLeast(1f)
        }
        val totalWeight = slots.sumOf { it.widthWeight.toDouble() }.toFloat().coerceAtLeast(0.01f)
        val hitWeights = resolveCandidateSlotHitWeights(
            slotWeights = slots.map { it.widthWeight },
            visualWidthDp = rowWidthDp,
            startEdgeHitPadDp = rowStyle.startEdgeHitPadDp.value,
            endEdgeHitPadDp = rowStyle.endEdgeHitPadDp.value
        )
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(0.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            slots.forEachIndexed { slotIdx, cell ->
                val startPad = if (slotIdx == 0) rowStyle.startEdgeHitPadDp else 3.dp
                val endPad = if (slotIdx == slots.lastIndex) rowStyle.endEdgeHitPadDp else 3.dp
                val cellWeight = cell.widthWeight.coerceAtLeast(0.1f)
                val allocatedWidthDp = rowWidthDp * (cellWeight / totalWeight)
                val layoutWeight = hitWeights.getOrElse(slotIdx) { cellWeight }
                val cand = cell.candidate
                val idx = cell.globalIndex
                if (cand != null && idx != null) {
                    CandidateSlotCell(
                        slotModel = cell,
                        themeStyle = themeStyle,
                        rowStyle = rowStyle,
                        allocatedWidthDp = allocatedWidthDp,
                        startHitPadDp = startPad,
                        endHitPadDp = endPad,
                        modifier = Modifier.weight(layoutWeight),
                        onClick = { onSelectCandidate(idx) }
                    )
                } else {
                    CandidateEmptySlot(
                        visualTheme = themeStyle.visualTheme,
                        cellCorner = cellCorner,
                        modifier = Modifier
                            .weight(layoutWeight)
                            .padding(
                                start = startPad,
                                end = endPad,
                                top = rowStyle.topHitPadDp,
                                bottom = rowStyle.bottomHitPadDp
                            )
                    )
                }
            }
        }
    }
}

private fun applyEinkPressedCandidateVisuals(
    visuals: CandidateCellVisuals,
    isEink: Boolean,
    pressed: Boolean
): CandidateCellVisuals {
    if (!isEink || !pressed) return visuals
    val invertedFill = if (visuals.classicFill == EinkMonochromeColors.PureBlack) {
        EinkMonochromeColors.PureWhite
    } else {
        EinkMonochromeColors.PureBlack
    }
    val invertedInk = if (invertedFill == EinkMonochromeColors.PureBlack) {
        EinkMonochromeColors.PureWhite
    } else {
        EinkMonochromeColors.PureBlack
    }
    return visuals.copy(
        classicFill = invertedFill,
        classicBorder = EinkMonochromeColors.PureBlack,
        wordColor = invertedInk,
        badgeColor = invertedInk,
        strokeWidthDp = 2.6.dp
    )
}

@Suppress("LongParameterList")
@Composable
private fun CandidateSlotCell(
    slotModel: CandidateCellSlot,
    themeStyle: CandidateBarThemeStyle,
    rowStyle: CandidateRowStyle,
    allocatedWidthDp: Float,
    startHitPadDp: Dp = 0.dp,
    endHitPadDp: Dp = 0.dp,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val cand = slotModel.candidate ?: return
    val isPrimary = slotModel.isPagePrimary
    val showBadge = rowStyle.showNumberBadges && slotModel.badge.isNotEmpty()
    val fontScale = LocalDensity.current.fontScale
    val baseVisuals = resolveCandidateCellVisuals(
        text = cand.text,
        isPrimary = isPrimary,
        themeStyle = themeStyle,
        typographyScale = rowStyle.typographyScale,
        showBadge = showBadge,
        cellWidthDp = allocatedWidthDp,
        fontScale = fontScale
    )
    val interactionSource = remember { MutableInteractionSource() }
    val einkPressed = rememberEinkHeldPressedState(
        interactionSource = interactionSource,
        isEinkTheme = themeStyle.isEink
    )
    val visuals = applyEinkPressedCandidateVisuals(
        visuals = baseVisuals,
        isEink = themeStyle.isEink,
        pressed = einkPressed
    )
    Box(
        modifier = modifier
            .fillMaxHeight()
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(
                start = startHitPadDp,
                end = endHitPadDp,
                top = rowStyle.topHitPadDp,
                bottom = rowStyle.bottomHitPadDp
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .clip(RoundedCornerShape(visuals.cellCorner))
                .liquidGlassPanel(
                    visualTheme = themeStyle.visualTheme,
                    intensity = themeStyle.intensity,
                    cornerRadius = visuals.cellCorner,
                    classicFill = visuals.classicFill,
                    classicBorder = visuals.classicBorder,
                    glassFill = visuals.glassFill,
                    topLeftRim = visuals.topLeftRim,
                    bottomRightRim = visuals.bottomRightRim,
                    topSheenAlpha = visuals.topSheenAlpha,
                    strokeWidthDp = visuals.strokeWidthDp
                )
                .padding(horizontal = visuals.horizontalPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (showBadge) {
                Text(
                    text = slotModel.badge,
                    color = visuals.badgeColor,
                    fontSize = visuals.badgeFontSize,
                    lineHeight = visuals.badgeLineHeight,
                    fontWeight = FontWeight.Bold,
                    fontFamily = LocalCyberMonoFont.current
                )
            }
            Text(
                text = cand.text,
                color = visuals.wordColor,
                fontSize = visuals.wordFontSize,
                lineHeight = visuals.wordLineHeight,
                fontWeight = if (isPrimary) FontWeight.ExtraBold else FontWeight.SemiBold,
                softWrap = visuals.maxLines > 1,
                maxLines = visuals.maxLines,
                overflow = TextOverflow.Clip
            )
        }
    }
}

@Composable
private fun CandidateEmptySlot(visualTheme: DeckVisualTheme, cellCorner: Dp, modifier: Modifier = Modifier) {
    // Empty placeholder slot preserves strict 5-column alignment
    Box(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(cellCorner))
            .background(resolveCandidateEmptySlotColor(visualTheme))
    )
}
