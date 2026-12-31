/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.ParchmentColors
import kotlin.math.roundToInt

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HeaderControlPill(
    label: String,
    themeStyle: CandidateBarThemeStyle,
    pillStyle: HeaderControlPillStyle = HeaderControlPillStyle(),
    pillHeightDp: Dp = 26.dp,
    onClick: () -> Unit
) {
    val palette = resolveControlPillPalette(themeStyle, pillStyle)
    val enabled = pillStyle.enabled
    val interactionSource = remember { MutableInteractionSource() }
    val einkPressed = rememberEinkHeldPressedState(
        interactionSource = interactionSource,
        isEinkTheme = themeStyle.isEink
    )
    val einkInvertedFill = if (themeStyle.isEink && einkPressed) {
        if (palette.classicFill == EinkMonochromeColors.PureBlack) {
            EinkMonochromeColors.PureWhite
        } else {
            EinkMonochromeColors.PureBlack
        }
    } else {
        palette.classicFill
    }
    val einkInvertedText = if (themeStyle.isEink && einkPressed) {
        if (einkInvertedFill == EinkMonochromeColors.PureBlack) {
            EinkMonochromeColors.PureWhite
        } else {
            EinkMonochromeColors.PureBlack
        }
    } else {
        palette.textColor
    }
    val clickModifier = when {
        !enabled -> Modifier
        pillStyle.onLongClick != null -> Modifier.combinedClickable(
            interactionSource = interactionSource,
            indication = null,
            onClick = onClick,
            onLongClick = pillStyle.onLongClick
        )
        else -> Modifier.clickable(
            interactionSource = interactionSource,
            indication = null,
            onClick = onClick
        )
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .defaultMinSize(minWidth = pillStyle.minWidthDp)
            .height(pillHeightDp)
            .clip(RoundedCornerShape(6.dp))
            .liquidGlassPanel(
                visualTheme = themeStyle.visualTheme,
                intensity = themeStyle.intensity,
                cornerRadius = 6.dp,
                classicFill = einkInvertedFill,
                classicBorder = if (themeStyle.isEink && einkPressed) {
                    EinkMonochromeColors.PureBlack
                } else {
                    palette.classicBorder
                },
                glassFill = palette.glassFill,
                topLeftRim = palette.topLeftRim,
                bottomRightRim = palette.bottomRightRim,
                topSheenAlpha = palette.topSheenAlpha,
                strokeWidthDp = if (themeStyle.isEink && einkPressed) 2.4.dp else 1.dp
            )
            .then(clickModifier)
            .padding(horizontal = pillStyle.horizontalPaddingDp)
    ) {
        Text(
            text = label,
            color = einkInvertedText,
            fontSize = pillStyle.fontSizeSp,
            lineHeight = (pillStyle.fontSizeSp.value + 2f).sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1
        )
    }
}

@Immutable
data class T9SyllableFilterState(
    val lockedSyllables: List<String>,
    val nextSyllables: List<String>,
    val chipHeightDp: Dp = CandidatePageGrid.T9_SYLLABLE_CHIP_HEIGHT_DP.dp
)

@Composable
fun T9SyllableFilterRow(
    state: T9SyllableFilterState,
    themeStyle: CandidateBarThemeStyle,
    onUnlockSyllablesFrom: (Int) -> Unit,
    onSelectSyllable: (String?) -> Unit
) {
    val scrollState = rememberScrollState()
    var rowViewportWidthPx by remember { mutableIntStateOf(0) }
    var tailLockedLeftPx by remember { mutableIntStateOf(0) }
    var tailLockedRightPx by remember { mutableIntStateOf(0) }
    var firstNextRightPx by remember { mutableIntStateOf(0) }

    LaunchedEffect(state.lockedSyllables, state.nextSyllables) {
        if (state.lockedSyllables.isEmpty()) {
            tailLockedLeftPx = 0
            tailLockedRightPx = 0
            firstNextRightPx = 0
            scrollState.scrollTo(0)
        } else if (state.nextSyllables.isEmpty()) {
            firstNextRightPx = 0
        }
    }
    LaunchedEffect(
        state.lockedSyllables,
        state.nextSyllables,
        rowViewportWidthPx,
        tailLockedLeftPx,
        tailLockedRightPx,
        firstNextRightPx
    ) {
        if (state.lockedSyllables.isNotEmpty() && tailLockedRightPx > tailLockedLeftPx) {
            val targetRight = if (state.nextSyllables.isNotEmpty() && firstNextRightPx > tailLockedRightPx) {
                firstNextRightPx
            } else {
                tailLockedRightPx
            }
            val targetScroll = FloatingCandidatePlacement.resolveEnsureVisibleScrollPx(
                currentScrollPx = scrollState.value,
                viewportWidthPx = rowViewportWidthPx,
                itemLeftPx = tailLockedLeftPx,
                itemRightPx = targetRight
            )
            if (targetScroll != scrollState.value) {
                scrollState.scrollTo(targetScroll)
            }
        }
    }

    val sepColor = when (themeStyle.visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS -> NeonGlassColors.InkUtilitySub
        DeckVisualTheme.CLASSIC_CHARCOAL -> CyberColors.TextMuted
        DeckVisualTheme.PAPER_PARCHMENT -> ParchmentColors.TextSecondary
        DeckVisualTheme.EINK_MONOCHROME -> EinkMonochromeColors.PureBlack
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .onSizeChanged { rowViewportWidthPx = it.width }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(scrollState),
            horizontalArrangement = Arrangement.spacedBy(CandidatePageGrid.T9_SYLLABLE_CHIP_SPACING_DP.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = LocalAppStrings.current.deck.candidatePinyinPrefix,
                color = sepColor,
                fontSize = 12.5.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.Medium,
                fontFamily = LocalCyberMonoFont.current,
                modifier = Modifier.padding(end = 2.dp)
            )
            state.lockedSyllables.forEachIndexed { index, syl ->
                val isTailLocked = index == state.lockedSyllables.lastIndex
                T9SyllableChip(
                    chipModel = T9SyllableChipModel(
                        label = "$syl ×",
                        isSelected = true,
                        trackBounds = isTailLocked,
                        chipHeightDp = state.chipHeightDp
                    ),
                    themeStyle = themeStyle,
                    onPositionedBoundsX = { left, right ->
                        tailLockedLeftPx = left
                        tailLockedRightPx = right
                    },
                    onClick = { onUnlockSyllablesFrom(index) }
                )
                if (!isTailLocked || state.nextSyllables.isNotEmpty()) {
                    Text(
                        text = "›",
                        color = sepColor,
                        fontSize = 13.sp,
                        lineHeight = 15.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = LocalCyberMonoFont.current
                    )
                }
            }
            state.nextSyllables.forEachIndexed { index, syl ->
                T9SyllableChip(
                    chipModel = T9SyllableChipModel(
                        label = syl,
                        isSelected = false,
                        trackBounds = index == 0,
                        chipHeightDp = state.chipHeightDp
                    ),
                    themeStyle = themeStyle,
                    onPositionedBoundsX = { _, right -> firstNextRightPx = right },
                    onClick = { onSelectSyllable(syl) }
                )
            }
        }
    }
}

@Immutable
private data class T9SyllableChipModel(
    val label: String,
    val isSelected: Boolean,
    val trackBounds: Boolean,
    val chipHeightDp: Dp
)

@Composable
private fun T9SyllableChip(
    chipModel: T9SyllableChipModel,
    themeStyle: CandidateBarThemeStyle,
    onPositionedBoundsX: (Int, Int) -> Unit,
    onClick: () -> Unit
) {
    val isSelected = chipModel.isSelected
    val chipCorner = when (themeStyle.visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS -> 9.5.dp
        DeckVisualTheme.CLASSIC_CHARCOAL,
        DeckVisualTheme.PAPER_PARCHMENT,
        DeckVisualTheme.EINK_MONOCHROME -> 8.5.dp
    }
    val palette = resolveSyllableChipPalette(isSelected, themeStyle)
    val chipScale = (chipModel.chipHeightDp.value / CandidatePageGrid.T9_SYLLABLE_CHIP_HEIGHT_DP).coerceIn(0.74f, 1.18f)
    val minChipWidth = (CandidatePageGrid.T9_SYLLABLE_CHIP_MIN_WIDTH_DP * chipScale).dp
    val horizPad = (CandidatePageGrid.T9_SYLLABLE_CHIP_HORIZ_PADDING_DP * chipScale).dp
    val chipFontSp = (CandidatePageGrid.T9_SYLLABLE_CHIP_FONT_SP * (0.86f + 0.14f * chipScale)).sp
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .defaultMinSize(
                minWidth = minChipWidth,
                minHeight = chipModel.chipHeightDp
            )
            .height(chipModel.chipHeightDp)
            .then(
                if (chipModel.trackBounds) {
                    Modifier.onGloballyPositioned { coords ->
                        val x = coords.positionInParent().x.roundToInt()
                        onPositionedBoundsX(x, x + coords.size.width)
                    }
                } else {
                    Modifier
                }
            )
            .clip(RoundedCornerShape(chipCorner))
            .liquidGlassPanel(
                visualTheme = themeStyle.visualTheme,
                intensity = themeStyle.intensity,
                cornerRadius = chipCorner,
                classicFill = palette.classicFill,
                classicBorder = palette.classicBorder,
                glassFill = palette.glassFill,
                topLeftRim = palette.topLeftRim,
                bottomRightRim = palette.bottomRightRim,
                topSheenAlpha = palette.topSheenAlpha
            )
            .clickable { onClick() }
            .padding(horizontal = horizPad)
    ) {
        Text(
            text = chipModel.label,
            color = palette.textColor,
            fontSize = chipFontSp,
            lineHeight = (18f * (0.86f + 0.14f * chipScale)).sp,
            fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1
        )
    }
}
