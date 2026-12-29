/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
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

@Immutable
internal data class CandidateBarThemeStyle(
    val visualTheme: DeckVisualTheme,
    val intensity: Float
) {
    val isGlass: Boolean get() = visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS
    val isParchment: Boolean get() = visualTheme == DeckVisualTheme.PAPER_PARCHMENT
    val isEink: Boolean get() = visualTheme == DeckVisualTheme.EINK_MONOCHROME
}

@Immutable
internal data class HeaderControlPillStyle(
    val enabled: Boolean = true,
    val highlighted: Boolean = false,
    val subtleHighlight: Boolean = false,
    val textColorOverride: Color? = null,
    val minWidthDp: Dp = 0.dp,
    val fontSizeSp: TextUnit = 11.sp,
    val horizontalPaddingDp: Dp = 7.dp,
    val onLongClick: (() -> Unit)? = null
)

internal data class ControlPillPalette(
    val textColor: Color,
    val classicFill: Color,
    val classicBorder: Color,
    val glassFill: Color,
    val topLeftRim: Color,
    val bottomRightRim: Color,
    val topSheenAlpha: Float
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HeaderControlPill(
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

internal fun resolveControlPillPalette(
    themeStyle: CandidateBarThemeStyle,
    pillStyle: HeaderControlPillStyle
): ControlPillPalette {
    val intensity = themeStyle.intensity
    return when {
        pillStyle.highlighted -> resolveHighlightedControlPillPalette(themeStyle, pillStyle.textColorOverride)
        pillStyle.subtleHighlight && pillStyle.enabled ->
            resolveSubtleHighlightedControlPillPalette(themeStyle, intensity, pillStyle.textColorOverride)
        pillStyle.enabled -> resolveEnabledControlPillPalette(themeStyle, intensity, pillStyle.textColorOverride)
        else -> resolveDisabledControlPillPalette(themeStyle, pillStyle.textColorOverride)
    }
}

private fun resolveSubtleHighlightedControlPillPalette(
    themeStyle: CandidateBarThemeStyle,
    intensity: Float,
    textColorOverride: Color?
): ControlPillPalette {
    val defaultInk = when (themeStyle.visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS -> NeonGlassColors.NeonCyanSoft
        DeckVisualTheme.CLASSIC_CHARCOAL -> CyberColors.CyberCyan
        DeckVisualTheme.PAPER_PARCHMENT -> ParchmentColors.ActiveAccent
        DeckVisualTheme.EINK_MONOCHROME -> EinkMonochromeColors.PureBlack
    }
    return ControlPillPalette(
        textColor = textColorOverride ?: defaultInk,
        classicFill = when (themeStyle.visualTheme) {
            DeckVisualTheme.PAPER_PARCHMENT -> ParchmentColors.SuccessGreenBg
            DeckVisualTheme.EINK_MONOCHROME -> EinkMonochromeColors.KeyEnter
            else -> CyberColors.CyberCyanDim
        },
        classicBorder = when (themeStyle.visualTheme) {
            DeckVisualTheme.PAPER_PARCHMENT -> ParchmentColors.ActiveAccent
            DeckVisualTheme.EINK_MONOCHROME -> EinkMonochromeColors.PureBlack
            else -> CyberColors.CyberCyan
        },
        glassFill = lerp(NeonGlassColors.GlassUtilityBase, NeonGlassColors.ActiveCyanPlate, 0.22f)
            .copy(alpha = 0.72f),
        topLeftRim = Color(0xFF8FF6FF).copy(alpha = (0.70f + 0.24f * intensity).coerceIn(0f, 0.94f)),
        bottomRightRim = NeonGlassColors.NeonCyan.copy(alpha = (0.62f + 0.28f * intensity).coerceIn(0f, 0.90f)),
        topSheenAlpha = 0.16f
    )
}

private fun resolveHighlightedControlPillPalette(
    themeStyle: CandidateBarThemeStyle,
    textColorOverride: Color?
): ControlPillPalette {
    val defaultInk = when (themeStyle.visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS -> NeonGlassColors.ActiveCyanInk
        DeckVisualTheme.CLASSIC_CHARCOAL -> CyberColors.KeySelectedInk
        DeckVisualTheme.PAPER_PARCHMENT -> ParchmentColors.ActiveText
        DeckVisualTheme.EINK_MONOCHROME -> EinkMonochromeColors.PureWhite
    }
    return ControlPillPalette(
        textColor = textColorOverride ?: defaultInk,
        classicFill = when (themeStyle.visualTheme) {
            DeckVisualTheme.PAPER_PARCHMENT -> ParchmentColors.ActiveAccent
            DeckVisualTheme.EINK_MONOCHROME -> EinkMonochromeColors.PureBlack
            else -> CyberColors.KeySelected
        },
        classicBorder = when (themeStyle.visualTheme) {
            DeckVisualTheme.PAPER_PARCHMENT -> ParchmentColors.ActiveAccentPressed
            DeckVisualTheme.EINK_MONOCHROME -> EinkMonochromeColors.PureBlack
            else -> CyberColors.KeySelected
        },
        glassFill = NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.88f),
        topLeftRim = Color(0xFFE8FDFF),
        bottomRightRim = NeonGlassColors.NeonPink.copy(alpha = 0.82f),
        topSheenAlpha = 0.22f
    )
}

private fun resolveEnabledControlPillPalette(
    themeStyle: CandidateBarThemeStyle,
    intensity: Float,
    textColorOverride: Color?
): ControlPillPalette {
    val defaultInk = when (themeStyle.visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS -> NeonGlassColors.InkUtility
        DeckVisualTheme.CLASSIC_CHARCOAL -> CyberColors.TextUtility
        DeckVisualTheme.PAPER_PARCHMENT -> ParchmentColors.TextPrimary
        DeckVisualTheme.EINK_MONOCHROME -> EinkMonochromeColors.PureBlack
    }
    return ControlPillPalette(
        textColor = textColorOverride ?: defaultInk,
        classicFill = when (themeStyle.visualTheme) {
            DeckVisualTheme.PAPER_PARCHMENT -> ParchmentColors.KeyFn
            DeckVisualTheme.EINK_MONOCHROME -> EinkMonochromeColors.KeyFn
            else -> CyberColors.KeyFunction
        },
        classicBorder = when (themeStyle.visualTheme) {
            DeckVisualTheme.PAPER_PARCHMENT -> ParchmentColors.Border
            DeckVisualTheme.EINK_MONOCHROME -> EinkMonochromeColors.PureBlack
            else -> CyberColors.KeyBorder
        },
        glassFill = NeonGlassColors.GlassUtilityBase.copy(alpha = 0.62f),
        topLeftRim = Color(0xFF66F2FF).copy(alpha = (0.48f + 0.32f * intensity).coerceIn(0f, 0.86f)),
        bottomRightRim = NeonGlassColors.NeonCyan.copy(alpha = (0.38f + 0.32f * intensity).coerceIn(0f, 0.78f)),
        topSheenAlpha = 0.12f
    )
}

private data class DisabledPillColorSpec(
    val defaultInk: Color,
    val disabledAlpha: Float,
    val classicFill: Color,
    val classicBorder: Color
)

private fun resolveDisabledPillColorSpec(visualTheme: DeckVisualTheme): DisabledPillColorSpec = when (visualTheme) {
    DeckVisualTheme.NEON_LIQUID_GLASS -> DisabledPillColorSpec(
        defaultInk = NeonGlassColors.InkUtility,
        disabledAlpha = 0.36f,
        classicFill = CyberColors.CardBg,
        classicBorder = Color.Transparent
    )
    DeckVisualTheme.CLASSIC_CHARCOAL -> DisabledPillColorSpec(
        defaultInk = CyberColors.TextUtility,
        disabledAlpha = 0.36f,
        classicFill = CyberColors.CardBg,
        classicBorder = Color.Transparent
    )
    DeckVisualTheme.PAPER_PARCHMENT -> DisabledPillColorSpec(
        defaultInk = ParchmentColors.TextSecondary,
        disabledAlpha = 0.52f,
        classicFill = ParchmentColors.PanelBg,
        classicBorder = ParchmentColors.Border.copy(alpha = 0.45f)
    )
    DeckVisualTheme.EINK_MONOCHROME -> DisabledPillColorSpec(
        defaultInk = EinkMonochromeColors.MutedInk,
        disabledAlpha = 1f,
        classicFill = EinkMonochromeColors.SubtleSurface,
        classicBorder = EinkMonochromeColors.DisabledBorder
    )
}

private fun resolveDisabledControlPillPalette(
    themeStyle: CandidateBarThemeStyle,
    textColorOverride: Color?
): ControlPillPalette {
    val spec = resolveDisabledPillColorSpec(themeStyle.visualTheme)
    val baseInk = textColorOverride ?: spec.defaultInk
    val resolvedInk = if (spec.disabledAlpha >= 0.999f) baseInk else baseInk.copy(alpha = spec.disabledAlpha)
    return ControlPillPalette(
        textColor = resolvedInk,
        classicFill = spec.classicFill,
        classicBorder = spec.classicBorder,
        glassFill = NeonGlassColors.GlassUtilityBase.copy(alpha = 0.28f),
        topLeftRim = Color.White.copy(alpha = 0.12f),
        bottomRightRim = Color.Transparent,
        topSheenAlpha = 0.04f
    )
}

@Immutable
internal data class T9SyllableFilterState(
    val lockedSyllables: List<String>,
    val nextSyllables: List<String>,
    val chipHeightDp: Dp = CandidatePageGrid.T9_SYLLABLE_CHIP_HEIGHT_DP.dp
)

@Composable
internal fun T9SyllableFilterRow(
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

internal data class SyllableChipPalette(
    val textColor: Color,
    val classicFill: Color,
    val classicBorder: Color,
    val glassFill: Color,
    val topLeftRim: Color,
    val bottomRightRim: Color,
    val topSheenAlpha: Float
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

internal fun resolveSyllableChipPalette(isSelected: Boolean, themeStyle: CandidateBarThemeStyle): SyllableChipPalette =
    if (isSelected) {
        resolveSelectedSyllableChipPalette(themeStyle.visualTheme)
    } else {
        resolveUnselectedSyllableChipPalette(themeStyle.visualTheme, themeStyle.intensity)
    }

private fun resolveSelectedSyllableChipPalette(visualTheme: DeckVisualTheme): SyllableChipPalette = when (visualTheme) {
    DeckVisualTheme.NEON_LIQUID_GLASS -> SyllableChipPalette(
        textColor = NeonGlassColors.ActivePinkInk,
        classicFill = CyberColors.KeySelected,
        classicBorder = CyberColors.KeySelected,
        glassFill = NeonGlassColors.ActivePinkPlate.copy(alpha = 0.92f),
        topLeftRim = Color(0xFFFFEBFA),
        bottomRightRim = NeonGlassColors.NeonPink,
        topSheenAlpha = 0.26f
    )
    DeckVisualTheme.CLASSIC_CHARCOAL -> SyllableChipPalette(
        textColor = CyberColors.KeySelectedInk,
        classicFill = CyberColors.KeySelected,
        classicBorder = CyberColors.KeySelected,
        glassFill = NeonGlassColors.ActivePinkPlate.copy(alpha = 0.92f),
        topLeftRim = Color(0xFFFFEBFA),
        bottomRightRim = NeonGlassColors.NeonPink,
        topSheenAlpha = 0.26f
    )
    DeckVisualTheme.PAPER_PARCHMENT -> SyllableChipPalette(
        textColor = ParchmentColors.ActiveText,
        classicFill = ParchmentColors.ImeAccent,
        classicBorder = ParchmentColors.ImeAccentPressed,
        glassFill = ParchmentColors.ImeAccent,
        topLeftRim = ParchmentColors.ImeAccentPressed,
        bottomRightRim = ParchmentColors.ImeAccentPressed,
        topSheenAlpha = 0f
    )
    DeckVisualTheme.EINK_MONOCHROME -> SyllableChipPalette(
        textColor = EinkMonochromeColors.PureWhite,
        classicFill = EinkMonochromeColors.PureBlack,
        classicBorder = EinkMonochromeColors.PureBlack,
        glassFill = EinkMonochromeColors.PureBlack,
        topLeftRim = EinkMonochromeColors.PureBlack,
        bottomRightRim = EinkMonochromeColors.PureBlack,
        topSheenAlpha = 0f
    )
}

private fun resolveUnselectedSyllableChipPalette(visualTheme: DeckVisualTheme, intensity: Float): SyllableChipPalette =
    when (visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS -> SyllableChipPalette(
            textColor = NeonGlassColors.NeonCyanSoft,
            classicFill = CyberColors.KeyFunction,
            classicBorder = CyberColors.KeyBorder,
            glassFill = NeonGlassColors.GlassUtilityBase.copy(alpha = 0.56f),
            topLeftRim = Color(0xFF66F2FF).copy(alpha = (0.50f + 0.32f * intensity).coerceIn(0f, 0.88f)),
            bottomRightRim = NeonGlassColors.NeonCyan.copy(alpha = (0.40f + 0.32f * intensity).coerceIn(0f, 0.80f)),
            topSheenAlpha = 0.12f
        )
        DeckVisualTheme.CLASSIC_CHARCOAL -> SyllableChipPalette(
            textColor = CyberColors.TextPrimary,
            classicFill = CyberColors.KeyFunction,
            classicBorder = CyberColors.KeyBorder,
            glassFill = NeonGlassColors.GlassUtilityBase.copy(alpha = 0.56f),
            topLeftRim = Color(0xFF66F2FF).copy(alpha = (0.50f + 0.32f * intensity).coerceIn(0f, 0.88f)),
            bottomRightRim = NeonGlassColors.NeonCyan.copy(alpha = (0.40f + 0.32f * intensity).coerceIn(0f, 0.80f)),
            topSheenAlpha = 0.12f
        )
        DeckVisualTheme.PAPER_PARCHMENT -> SyllableChipPalette(
            textColor = ParchmentColors.TextPrimary,
            classicFill = ParchmentColors.KeyBase,
            classicBorder = ParchmentColors.Border,
            glassFill = ParchmentColors.KeyBase,
            topLeftRim = ParchmentColors.Border,
            bottomRightRim = ParchmentColors.Border,
            topSheenAlpha = 0f
        )
        DeckVisualTheme.EINK_MONOCHROME -> SyllableChipPalette(
            textColor = EinkMonochromeColors.PureBlack,
            classicFill = EinkMonochromeColors.PureWhite,
            classicBorder = EinkMonochromeColors.PureBlack,
            glassFill = EinkMonochromeColors.PureWhite,
            topLeftRim = EinkMonochromeColors.PureBlack,
            bottomRightRim = EinkMonochromeColors.PureBlack,
            topSheenAlpha = 0f
        )
    }

@Immutable
internal data class CandidateRowStyle(
    val showNumberBadges: Boolean = true,
    val rowHeightDp: Dp = 48.dp,
    val typographyScale: Float = 1f,
    val topHitPadDp: Dp = 0.dp,
    val bottomHitPadDp: Dp = 0.dp,
    val startEdgeHitPadDp: Dp = 0.dp,
    val endEdgeHitPadDp: Dp = 0.dp,
    val availableRowWidthDp: Float = 0f
)

/**
 * Computes Compose Row layout weights so expanding the first/last candidate slot's outer hit-target
 * padding ([startEdgeHitPadDp] / [endEdgeHitPadDp]) preserves identical visual widths across all
 * candidate pills.
 */
internal fun resolveCandidateSlotHitWeights(
    slotWeights: List<Float>,
    visualWidthDp: Float,
    startEdgeHitPadDp: Float,
    endEdgeHitPadDp: Float
): List<Float> {
    if (slotWeights.isEmpty()) return emptyList()
    val safeWeights = slotWeights.map { it.coerceAtLeast(0.1f) }
    val safeStart = startEdgeHitPadDp.coerceAtLeast(0f)
    val safeEnd = endEdgeHitPadDp.coerceAtLeast(0f)
    if (safeStart <= 0f && safeEnd <= 0f) return safeWeights
    val safeVisualW = visualWidthDp.coerceAtLeast(1f)
    val totalWeight = safeWeights.sumOf { it.toDouble() }.toFloat().coerceAtLeast(0.01f)
    return safeWeights.mapIndexed { idx, w ->
        val visualShare = safeVisualW * (w / totalWeight)
        val extraStart = if (idx == 0) safeStart else 0f
        val extraEnd = if (idx == safeWeights.lastIndex) safeEnd else 0f
        (visualShare + extraStart + extraEnd).coerceAtLeast(0.1f)
    }
}

@Composable
internal fun CandidateRowView(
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

internal data class CandidateCellLayoutSpec(
    val fontSizeSp: Float,
    val lineHeightSp: Float,
    val maxLines: Int,
    val horizontalPaddingDp: Float
)

internal data class CandidateCellVisuals(
    val cellCorner: Dp,
    val badgeColor: Color,
    val wordColor: Color,
    val wordFontSize: TextUnit,
    val wordLineHeight: TextUnit,
    val maxLines: Int,
    val badgeFontSize: TextUnit,
    val badgeLineHeight: TextUnit,
    val horizontalPadding: Dp,
    val classicFill: Color,
    val classicBorder: Color,
    val glassFill: Color,
    val topLeftRim: Color,
    val bottomRightRim: Color,
    val topSheenAlpha: Float,
    val strokeWidthDp: Dp
)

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

internal fun resolveCandidateEmptySlotColor(visualTheme: DeckVisualTheme): Color = when (visualTheme) {
    DeckVisualTheme.NEON_LIQUID_GLASS -> NeonGlassColors.GlassUtilityBase.copy(alpha = 0.25f)
    DeckVisualTheme.CLASSIC_CHARCOAL -> CyberColors.CardBg.copy(alpha = 0.45f)
    DeckVisualTheme.PAPER_PARCHMENT -> ParchmentColors.KeyFn.copy(alpha = 0.50f)
    DeckVisualTheme.EINK_MONOCHROME -> EinkMonochromeColors.SubtleSurface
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

private data class CandidateCellColorSpec(
    val badgeColor: Color,
    val wordColor: Color,
    val classicFill: Color,
    val classicBorder: Color,
    val glassFill: Color,
    val topLeftRim: Color,
    val bottomRightRim: Color,
    val topSheenAlpha: Float,
    val strokeWidthDp: Dp
)

private fun resolvePrimaryCellColorSpec(visualTheme: DeckVisualTheme): CandidateCellColorSpec = when (visualTheme) {
    DeckVisualTheme.NEON_LIQUID_GLASS -> CandidateCellColorSpec(
        badgeColor = NeonGlassColors.ActiveCyanInk.copy(alpha = 0.75f),
        wordColor = NeonGlassColors.ActiveCyanInk,
        classicFill = CyberColors.KeySelected,
        classicBorder = CyberColors.KeySelected,
        glassFill = NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.94f),
        topLeftRim = Color(0xFFF2FEFF),
        bottomRightRim = NeonGlassColors.NeonPink.copy(alpha = 0.92f),
        topSheenAlpha = 0.30f,
        strokeWidthDp = 1.55.dp
    )
    DeckVisualTheme.CLASSIC_CHARCOAL -> CandidateCellColorSpec(
        badgeColor = CyberColors.KeySelectedInk.copy(alpha = 0.72f),
        wordColor = CyberColors.KeySelectedInk,
        classicFill = CyberColors.KeySelected,
        classicBorder = CyberColors.KeySelected,
        glassFill = NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.94f),
        topLeftRim = Color(0xFFF2FEFF),
        bottomRightRim = NeonGlassColors.NeonPink.copy(alpha = 0.92f),
        topSheenAlpha = 0.30f,
        strokeWidthDp = 1.55.dp
    )
    DeckVisualTheme.PAPER_PARCHMENT -> CandidateCellColorSpec(
        badgeColor = ParchmentColors.ActiveText.copy(alpha = 0.86f),
        wordColor = ParchmentColors.ActiveText,
        classicFill = ParchmentColors.ActiveAccent,
        classicBorder = ParchmentColors.ActiveAccentPressed,
        glassFill = ParchmentColors.ActiveAccent,
        topLeftRim = ParchmentColors.ActiveAccentPressed,
        bottomRightRim = ParchmentColors.ActiveAccentPressed,
        topSheenAlpha = 0f,
        strokeWidthDp = 1.35.dp
    )
    DeckVisualTheme.EINK_MONOCHROME -> CandidateCellColorSpec(
        badgeColor = EinkMonochromeColors.PureWhite,
        wordColor = EinkMonochromeColors.PureWhite,
        classicFill = EinkMonochromeColors.PureBlack,
        classicBorder = EinkMonochromeColors.PureBlack,
        glassFill = EinkMonochromeColors.PureBlack,
        topLeftRim = EinkMonochromeColors.PureBlack,
        bottomRightRim = EinkMonochromeColors.PureBlack,
        topSheenAlpha = 0f,
        strokeWidthDp = 1.5.dp
    )
}

private fun resolveSecondaryCellColorSpec(visualTheme: DeckVisualTheme, intensity: Float): CandidateCellColorSpec {
    return when (visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS -> CandidateCellColorSpec(
            badgeColor = NeonGlassColors.NeonPinkSoft,
            wordColor = NeonGlassColors.InkChar,
            classicFill = CyberColors.KeyBase,
            classicBorder = Color(0xFF474A55),
            glassFill = NeonGlassColors.GlassCharBase.copy(alpha = 0.58f),
            topLeftRim = Color(0xFFFF72D4).copy(alpha = (0.52f + 0.34f * intensity).coerceIn(0f, 0.90f)),
            bottomRightRim = NeonGlassColors.NeonPink.copy(alpha = (0.44f + 0.34f * intensity).coerceIn(0f, 0.84f)),
            topSheenAlpha = 0.12f,
            strokeWidthDp = 1.25.dp
        )
        DeckVisualTheme.CLASSIC_CHARCOAL -> CandidateCellColorSpec(
            badgeColor = CyberColors.TextSecondary,
            wordColor = CyberColors.TextPrimary,
            classicFill = CyberColors.KeyBase,
            classicBorder = Color(0xFF474A55),
            glassFill = NeonGlassColors.GlassCharBase.copy(alpha = 0.58f),
            topLeftRim = Color(0xFFFF72D4).copy(alpha = (0.52f + 0.34f * intensity).coerceIn(0f, 0.90f)),
            bottomRightRim = NeonGlassColors.NeonPink.copy(alpha = (0.44f + 0.34f * intensity).coerceIn(0f, 0.84f)),
            topSheenAlpha = 0.12f,
            strokeWidthDp = 1.25.dp
        )
        DeckVisualTheme.PAPER_PARCHMENT -> CandidateCellColorSpec(
            badgeColor = ParchmentColors.ImeAccent,
            wordColor = ParchmentColors.TextPrimary,
            classicFill = ParchmentColors.KeyBase,
            classicBorder = ParchmentColors.Border,
            glassFill = ParchmentColors.KeyBase,
            topLeftRim = ParchmentColors.Border,
            bottomRightRim = ParchmentColors.Border,
            topSheenAlpha = 0f,
            strokeWidthDp = 1.25.dp
        )
        DeckVisualTheme.EINK_MONOCHROME -> CandidateCellColorSpec(
            badgeColor = EinkMonochromeColors.PureBlack,
            wordColor = EinkMonochromeColors.PureBlack,
            classicFill = EinkMonochromeColors.PureWhite,
            classicBorder = EinkMonochromeColors.PureBlack,
            glassFill = EinkMonochromeColors.PureWhite,
            topLeftRim = EinkMonochromeColors.PureBlack,
            bottomRightRim = EinkMonochromeColors.PureBlack,
            topSheenAlpha = 0f,
            strokeWidthDp = 1.5.dp
        )
    }
}

internal fun resolveCandidateCellVisuals(
    textLength: Int,
    isPrimary: Boolean,
    themeStyle: CandidateBarThemeStyle,
    typographyScale: Float = 1f
): CandidateCellVisuals = resolveCandidateCellVisuals(
    text = "一".repeat(textLength.coerceAtLeast(1)),
    isPrimary = isPrimary,
    themeStyle = themeStyle,
    typographyScale = typographyScale
)

@Suppress("LongParameterList")
internal fun resolveCandidateCellVisuals(
    text: String,
    isPrimary: Boolean,
    themeStyle: CandidateBarThemeStyle,
    typographyScale: Float = 1f,
    showBadge: Boolean = true,
    cellWidthDp: Float = 0f,
    fontScale: Float = 1f
): CandidateCellVisuals {
    val scale = typographyScale.coerceIn(0.72f, 1f)
    val layoutSpec = resolveCandidateCellLayoutSpec(
        text = text,
        isPrimary = isPrimary,
        showBadge = showBadge,
        typographyScale = scale,
        cellWidthDp = cellWidthDp,
        fontScale = fontScale
    )
    val badgeFontSize = ((if (isPrimary) 13.5f else 12.5f) * scale).sp
    val badgeLineHeight = (16f * scale).sp
    val cellCorner = when (themeStyle.visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS -> 10.dp
        DeckVisualTheme.CLASSIC_CHARCOAL,
        DeckVisualTheme.PAPER_PARCHMENT,
        DeckVisualTheme.EINK_MONOCHROME -> 8.5.dp
    }
    val colorSpec = if (isPrimary) {
        resolvePrimaryCellColorSpec(themeStyle.visualTheme)
    } else {
        resolveSecondaryCellColorSpec(themeStyle.visualTheme, themeStyle.intensity)
    }
    return CandidateCellVisuals(
        cellCorner = cellCorner,
        badgeColor = colorSpec.badgeColor,
        wordColor = colorSpec.wordColor,
        wordFontSize = layoutSpec.fontSizeSp.sp,
        wordLineHeight = layoutSpec.lineHeightSp.sp,
        maxLines = layoutSpec.maxLines,
        badgeFontSize = badgeFontSize,
        badgeLineHeight = badgeLineHeight,
        horizontalPadding = layoutSpec.horizontalPaddingDp.dp,
        classicFill = colorSpec.classicFill,
        classicBorder = colorSpec.classicBorder,
        glassFill = colorSpec.glassFill,
        topLeftRim = colorSpec.topLeftRim,
        bottomRightRim = colorSpec.bottomRightRim,
        topSheenAlpha = colorSpec.topSheenAlpha,
        strokeWidthDp = colorSpec.strokeWidthDp
    )
}

@Suppress("LongParameterList")
internal fun resolveCandidateCellLayoutSpec(
    text: String,
    isPrimary: Boolean,
    showBadge: Boolean,
    typographyScale: Float,
    cellWidthDp: Float,
    fontScale: Float = 1f
): CandidateCellLayoutSpec {
    val scale = typographyScale.coerceIn(0.72f, 1f)
    val (baseFontSp, baseLineSp) = resolveCandidateTypographySp(text.length, isPrimary, scale)
    val defaultPadDp = if (scale < 0.92f) 6f else 8f
    if (!cellWidthDp.isFinite() || cellWidthDp <= 0f) {
        return CandidateCellLayoutSpec(
            fontSizeSp = baseFontSp,
            lineHeightSp = baseLineSp,
            maxLines = 1,
            horizontalPaddingDp = defaultPadDp
        )
    }
    val badgeReserveDp = if (showBadge) 18f * scale else 0f
    val innerWidthDp = (cellWidthDp - defaultPadDp * 2f - badgeReserveDp - 4f).coerceAtLeast(16f)
    val textUnits = dev.duoime.engine.lite.CandidateRowLayout.measureCandidateTextUnits(text).coerceAtLeast(0.5f)
    val safeFontScale = if (fontScale.isFinite()) fontScale.coerceIn(0.85f, 1.8f) else 1f
    val estimatedWidthAtBase = textUnits * baseFontSp * safeFontScale * 1.03f
    if (estimatedWidthAtBase <= innerWidthDp) {
        return CandidateCellLayoutSpec(
            fontSizeSp = baseFontSp,
            lineHeightSp = baseLineSp,
            maxLines = 1,
            horizontalPaddingDp = defaultPadDp
        )
    }
    val minSingleLineSp = if (scale < 0.85f) 11f else 12f
    val fitFontSp = innerWidthDp / (textUnits * safeFontScale * 1.03f)
    if (fitFontSp >= minSingleLineSp) {
        val clampedSp = fitFontSp.coerceAtMost(baseFontSp)
        return CandidateCellLayoutSpec(
            fontSizeSp = clampedSp,
            lineHeightSp = clampedSp + 2.5f,
            maxLines = 1,
            horizontalPaddingDp = defaultPadDp
        )
    }
    val twoLineInnerDp = (cellWidthDp - 8f - badgeReserveDp - 4f).coerceAtLeast(16f)
    val fitTwoLineSp = ((twoLineInnerDp * 1.88f) / (textUnits * safeFontScale * 1.03f))
        .coerceIn(9.5f, minSingleLineSp)
    return CandidateCellLayoutSpec(
        fontSizeSp = fitTwoLineSp,
        lineHeightSp = fitTwoLineSp + 1.5f,
        maxLines = 2,
        horizontalPaddingDp = 4f
    )
}

private fun resolveCandidateTypographySp(
    textLength: Int,
    isPrimary: Boolean,
    typographyScale: Float = 1f
): Pair<Float, Float> {
    val scale = typographyScale.coerceIn(0.72f, 1f)
    val (baseFont, baseLine) = when {
        isPrimary && textLength >= 6 -> 17.5f to 20f
        isPrimary && textLength >= 4 -> 19.5f to 22f
        isPrimary -> 22f to 25f
        textLength >= 6 -> 15.5f to 18f
        textLength >= 4 -> 17.5f to 20f
        else -> 19f to 22f
    }
    return (baseFont * scale) to (baseLine * scale)
}
