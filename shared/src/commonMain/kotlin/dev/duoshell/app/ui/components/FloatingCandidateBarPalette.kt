/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.ParchmentColors
import kotlin.math.abs

@Immutable
data class CandidateBarCardPalette(
    val cardCorner: Dp,
    val shadowElevation: Dp,
    val classicFill: Color,
    val classicBorder: Color,
    val glassFill: Color,
    val topLeftRim: Color,
    val bottomRightRim: Color,
    val handleClassicFill: Color,
    val handleClassicBorder: Color,
    val handleGlassFill: Color,
    val handleTopLeftRim: Color,
    val handleBottomRightRim: Color,
    val gripInkColor: Color,
    val preEditColor: Color,
    val pageLabelColor: Color,
    val clearButtonColor: Color
)

data class SwipePagingSnapshot(
    val hasPrev: Boolean,
    val hasNext: Boolean,
    val thresholdPx: Float,
    val onPrev: () -> Unit,
    val onNext: () -> Unit
)

fun resolveCandidateBarCardPalette(themeStyle: CandidateBarThemeStyle, isDragging: Boolean): CandidateBarCardPalette =
    when (themeStyle.visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS -> resolveGlassCandidateBarCardPalette(themeStyle.intensity, isDragging)
        DeckVisualTheme.CLASSIC_CHARCOAL -> resolveCharcoalCandidateBarCardPalette(isDragging)
        DeckVisualTheme.PAPER_PARCHMENT -> resolveParchmentCandidateBarCardPalette(isDragging)
        DeckVisualTheme.EINK_MONOCHROME -> resolveEinkCandidateBarCardPalette(isDragging)
    }

private fun resolveGlassCandidateBarCardPalette(intensity: Float, isDragging: Boolean): CandidateBarCardPalette =
    CandidateBarCardPalette(
        cardCorner = 16.dp,
        shadowElevation = 16.dp,
        classicFill = CyberColors.DeckBg.copy(alpha = 0.96f),
        classicBorder = Color(0xFF4A4D58),
        glassFill = NeonGlassColors.GlassOverlay.copy(alpha = 0.88f),
        topLeftRim = if (isDragging) {
            Color.White
        } else {
            Color(0xFF7AF5FF).copy(alpha = (0.62f + 0.34f * intensity).coerceIn(0f, 0.96f))
        },
        bottomRightRim = if (isDragging) {
            NeonGlassColors.NeonPink
        } else {
            NeonGlassColors.NeonPink.copy(alpha = (0.52f + 0.36f * intensity).coerceIn(0f, 0.92f))
        },
        handleClassicFill = CyberColors.KeyFunction,
        handleClassicBorder = Color.Transparent,
        handleGlassFill = if (isDragging) {
            NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.90f)
        } else {
            NeonGlassColors.GlassUtilityBase.copy(alpha = 0.62f)
        },
        handleTopLeftRim = if (isDragging) Color.White else NeonGlassColors.NeonCyanSoft.copy(alpha = 0.34f),
        handleBottomRightRim = NeonGlassColors.NeonCyan.copy(alpha = 0.22f),
        gripInkColor = if (isDragging) NeonGlassColors.ActiveCyanInk else NeonGlassColors.InkUtility,
        preEditColor = NeonGlassColors.NeonCyanSoft,
        pageLabelColor = NeonGlassColors.InkUtilitySub,
        clearButtonColor = CyberColors.DangerRed
    )

private fun resolveCharcoalCandidateBarCardPalette(isDragging: Boolean): CandidateBarCardPalette =
    CandidateBarCardPalette(
        cardCorner = 14.dp,
        shadowElevation = 12.dp,
        classicFill = CyberColors.DeckBg.copy(alpha = 0.96f),
        classicBorder = if (isDragging) CyberColors.KeySelected else Color(0xFF4A4D58),
        glassFill = NeonGlassColors.GlassOverlay.copy(alpha = 0.88f),
        topLeftRim = Color.White,
        bottomRightRim = NeonGlassColors.NeonPink,
        handleClassicFill = if (isDragging) CyberColors.KeySelected else CyberColors.KeyFunction,
        handleClassicBorder = Color.Transparent,
        handleGlassFill = NeonGlassColors.GlassUtilityBase,
        handleTopLeftRim = Color.White,
        handleBottomRightRim = NeonGlassColors.NeonCyan,
        gripInkColor = if (isDragging) CyberColors.KeySelectedInk else CyberColors.TextSecondary,
        preEditColor = CyberColors.CyberAmber,
        pageLabelColor = CyberColors.TextSecondary,
        clearButtonColor = CyberColors.DangerRed
    )

private fun resolveParchmentCandidateBarCardPalette(isDragging: Boolean): CandidateBarCardPalette =
    CandidateBarCardPalette(
        cardCorner = 14.dp,
        shadowElevation = 10.dp,
        classicFill = ParchmentColors.PanelBg.copy(alpha = 0.98f),
        classicBorder = if (isDragging) ParchmentColors.ActiveAccent else ParchmentColors.Border,
        glassFill = ParchmentColors.PanelBg,
        topLeftRim = ParchmentColors.Border,
        bottomRightRim = ParchmentColors.Border,
        handleClassicFill = if (isDragging) ParchmentColors.ActiveAccent else ParchmentColors.KeyFn,
        handleClassicBorder = if (isDragging) ParchmentColors.ActiveAccentPressed else ParchmentColors.Border,
        handleGlassFill = ParchmentColors.KeyFn,
        handleTopLeftRim = ParchmentColors.Border,
        handleBottomRightRim = ParchmentColors.Border,
        gripInkColor = if (isDragging) ParchmentColors.ActiveText else ParchmentColors.TextSecondary,
        preEditColor = ParchmentColors.ImeAccent,
        pageLabelColor = ParchmentColors.TextSecondary,
        clearButtonColor = ParchmentColors.DangerRed
    )

private fun resolveEinkCandidateBarCardPalette(isDragging: Boolean): CandidateBarCardPalette = CandidateBarCardPalette(
    cardCorner = 12.dp,
    shadowElevation = 0.dp,
    classicFill = EinkMonochromeColors.PureWhite,
    classicBorder = EinkMonochromeColors.PureBlack,
    glassFill = EinkMonochromeColors.PureWhite,
    topLeftRim = EinkMonochromeColors.PureBlack,
    bottomRightRim = EinkMonochromeColors.PureBlack,
    handleClassicFill = if (isDragging) EinkMonochromeColors.PureBlack else EinkMonochromeColors.KeyFn,
    handleClassicBorder = EinkMonochromeColors.PureBlack,
    handleGlassFill = EinkMonochromeColors.KeyFn,
    handleTopLeftRim = EinkMonochromeColors.PureBlack,
    handleBottomRightRim = EinkMonochromeColors.PureBlack,
    gripInkColor = if (isDragging) EinkMonochromeColors.PureWhite else EinkMonochromeColors.PureBlack,
    preEditColor = EinkMonochromeColors.PureBlack,
    pageLabelColor = EinkMonochromeColors.SubInk,
    clearButtonColor = EinkMonochromeColors.PureBlack
)

fun Modifier.candidateGridHorizontalPageSwipe(latestSwipePaging: State<SwipePagingSnapshot>): Modifier =
    this.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var pagedInGesture = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val tracked = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                if (!pagedInGesture && tracked != null) {
                    val dx = tracked.position.x - down.position.x
                    val dy = tracked.position.y - down.position.y
                    val snapshot = latestSwipePaging.value
                    if (tryTriggerSwipePage(dx, dy, snapshot)) {
                        pagedInGesture = true
                    }
                }
                if (pagedInGesture) {
                    for (change in event.changes) {
                        change.consume()
                    }
                }
                if (event.changes.none { it.pressed }) break
            }
        }
    }

private fun tryTriggerSwipePage(dx: Float, dy: Float, snapshot: SwipePagingSnapshot): Boolean {
    if (abs(dx) < snapshot.thresholdPx || abs(dx) <= abs(dy) * 1.2f) return false
    return when {
        dx <= -snapshot.thresholdPx && snapshot.hasNext -> {
            snapshot.onNext()
            true
        }
        dx >= snapshot.thresholdPx && snapshot.hasPrev -> {
            snapshot.onPrev()
            true
        }
        else -> false
    }
}
