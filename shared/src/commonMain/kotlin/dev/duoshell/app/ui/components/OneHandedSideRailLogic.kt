/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.NeonGlassColors

internal const val SIDE_RAIL_MIN_VISIBLE_SYMBOL_ROWS = 2
internal const val SIDE_RAIL_DIVIDER_TOTAL_DP = 3f

val LocalSideRailMotionSuppressed = compositionLocalOf { false }

data class SideRailLayoutMetrics(
    val buttonSideDp: Float,
    val keyGapDp: Float,
    val useWholeColumnScroll: Boolean,
    val fixedFontDp: Float,
    val collapseFontDp: Float,
    val symbolFontDp: Float
)

fun resolveSideRailLayoutMetrics(availWidthDp: Float, availHeightDp: Float): SideRailLayoutMetrics {
    val cleanWidth = if (availWidthDp.isFinite()) availWidthDp else 42f
    val cleanHeight = if (availHeightDp.isFinite()) availHeightDp else 600f
    val buttonSideDp = cleanWidth.coerceAtLeast(16f)
    val keyGapDp = if (cleanHeight < 430f) 3f else 4f
    val fixedPlusMinSymbolsCount = 4 + SIDE_RAIL_MIN_VISIBLE_SYMBOL_ROWS
    val splitScrollGapCount = 6 + (SIDE_RAIL_MIN_VISIBLE_SYMBOL_ROWS - 1)
    val minSplitScrollHeightDp =
        fixedPlusMinSymbolsCount * buttonSideDp +
            2f * SIDE_RAIL_DIVIDER_TOTAL_DP +
            splitScrollGapCount * keyGapDp
    val useWholeColumnScroll = cleanHeight < minSplitScrollHeightDp
    return SideRailLayoutMetrics(
        buttonSideDp = buttonSideDp,
        keyGapDp = keyGapDp,
        useWholeColumnScroll = useWholeColumnScroll,
        fixedFontDp = (buttonSideDp * 0.25f).coerceIn(9.5f, 14.5f),
        collapseFontDp = (buttonSideDp * 0.235f).coerceIn(9.0f, 13.5f),
        symbolFontDp = (buttonSideDp * 0.38f).coerceIn(14.0f, 22.0f)
    )
}

data class SideRailPressVisualMetrics(
    val scale: Float,
    val translationYDp: Float,
    val flashAlpha: Float,
    val rimStrokeDp: Float,
    val haloSpreadDp: Float,
    val haloAlpha: Float
)

fun resolveSideRailPressVisualMetrics(
    isPressed: Boolean,
    afterglowProgress: Float,
    isLiquidGlass: Boolean,
    intensity: Float,
    pulseMotionAllowed: Boolean = true
): SideRailPressVisualMetrics {
    val energy = when {
        !pulseMotionAllowed -> 0f
        isPressed -> 1f
        else -> afterglowProgress.coerceIn(0f, 1f)
    }
    if (energy <= 0.001f) {
        return SideRailPressVisualMetrics(
            scale = 1f,
            translationYDp = 0f,
            flashAlpha = 0f,
            rimStrokeDp = if (isLiquidGlass) 1.15f else 1.0f,
            haloSpreadDp = 0f,
            haloAlpha = 0f
        )
    }
    val safeIntensity = if (intensity.isFinite()) intensity.coerceIn(0f, 1f) else 0.8f
    return SideRailPressVisualMetrics(
        scale = 1f - 0.055f * energy,
        translationYDp = 1.2f * energy,
        flashAlpha = energy,
        rimStrokeDp = if (isLiquidGlass) 1.15f + 1.10f * energy else 1.0f + 0.85f * energy,
        haloSpreadDp = 5.5f * energy,
        haloAlpha = if (isLiquidGlass) (0.42f + 0.26f * safeIntensity) * energy else 0.46f * energy
    )
}

fun isSideRailPulseMotionAllowed(
    animScale: Float,
    powerSaveMode: Boolean,
    lifecycleStarted: Boolean,
    motionSuppressed: Boolean
): Boolean {
    val finiteScale = if (animScale.isFinite()) animScale else 1f
    return lifecycleStarted && !motionSuppressed && !powerSaveMode && finiteScale > 0.01f
}

class SideRailCtrlCGuard(
    private val armWindowMs: Long = ARM_WINDOW_MS,
    private val streakWindowMs: Long = STREAK_WINDOW_MS
) {
    private var armedAtMs: Long = Long.MIN_VALUE
    private var lastFiredAtMs: Long = Long.MIN_VALUE

    fun isArmed(nowMs: Long): Boolean {
        val armedAt = armedAtMs
        return armedAt != Long.MIN_VALUE && nowMs >= armedAt && (nowMs - armedAt) < armWindowMs
    }

    fun remainingArmDelayMs(nowMs: Long): Long {
        val armedAt = armedAtMs
        return if (armedAt == Long.MIN_VALUE) 0L else (armedAt + armWindowMs - nowMs).coerceAtLeast(0L)
    }

    fun onCtrlCTap(nowMs: Long): Boolean {
        val lastFired = lastFiredAtMs
        val inStreak = lastFired != Long.MIN_VALUE &&
            nowMs >= lastFired &&
            (nowMs - lastFired) <= streakWindowMs
        return if (inStreak || isArmed(nowMs)) {
            armedAtMs = Long.MIN_VALUE
            lastFiredAtMs = nowMs
            true
        } else {
            lastFiredAtMs = Long.MIN_VALUE
            armedAtMs = nowMs
            false
        }
    }

    fun onCtrlCLongPress(nowMs: Long): Boolean {
        armedAtMs = Long.MIN_VALUE
        lastFiredAtMs = nowMs
        return true
    }

    fun disarm() {
        armedAtMs = Long.MIN_VALUE
        lastFiredAtMs = Long.MIN_VALUE
    }

    companion object {
        const val ARM_WINDOW_MS = 1_800L
        const val STREAK_WINDOW_MS = 1_500L
    }
}

fun applySideRailArmedOverride(base: ResolvedKeycapColors, visualTheme: DeckVisualTheme): ResolvedKeycapColors =
    when (visualTheme) {
        DeckVisualTheme.EINK_MONOCHROME -> base.copy(
            fill = EinkMonochromeColors.PureBlack,
            border = EinkMonochromeColors.PureBlack,
            borderBottomRight = EinkMonochromeColors.PureBlack,
            glowColor = EinkMonochromeColors.PureBlack,
            glowAlpha = 0f,
            topSheenAlpha = 0f,
            mainText = EinkMonochromeColors.PureWhite,
            subText = EinkMonochromeColors.PressedSubInk,
            isSelected = true
        )
        DeckVisualTheme.PAPER_PARCHMENT -> base.copy(
            fill = Color(0xFF9E1C1C),
            border = Color(0xFF7A1212),
            borderBottomRight = Color(0xFF7A1212),
            glowColor = Color.Transparent,
            glowAlpha = 0f,
            topSheenAlpha = 0f,
            mainText = Color.White,
            subText = Color.White.copy(alpha = 0.88f),
            isSelected = true
        )
        DeckVisualTheme.CLASSIC_CHARCOAL -> base.copy(
            fill = Color(0xFF8C1D28),
            border = CyberColors.DangerRed,
            borderBottomRight = CyberColors.DangerRed,
            glowColor = CyberColors.DangerRed,
            glowAlpha = 0.45f,
            topSheenAlpha = 0.16f,
            mainText = Color(0xFFFFF5F5),
            subText = Color(0xFFFFD6D6),
            isSelected = true
        )
        DeckVisualTheme.NEON_LIQUID_GLASS -> base.copy(
            fill = Color(0xD98A1538),
            border = CyberColors.DangerRed,
            borderBottomRight = NeonGlassColors.NeonPink,
            glowColor = CyberColors.DangerRed,
            glowAlpha = 0.65f,
            topSheenAlpha = 0.22f,
            mainText = Color.White,
            subText = Color(0xFFFFDCE8),
            isSelected = true
        )
    }
