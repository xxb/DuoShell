/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.graphics.Color
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.ui.theme.NeonGlassColors

internal fun resolveLiquidGlassKeycapColors(
    spec: KeySpec,
    isPressed: Boolean,
    isLatchedOrActive: Boolean,
    isLocked: Boolean,
    neonGlassIntensity: Float
): ResolvedKeycapColors {
    val k = AppSettings.sanitizeNeonGlassIntensity(neonGlassIntensity)
    val isEnterStyle = spec.style == "enter" || spec.style == "accent_green"
    return when {
        isLatchedOrActive -> resolveLiquidGlassActiveColors(spec.action == "TOGGLE_LANG", isPressed, isLocked, k)
        isEnterStyle -> resolveLiquidGlassEnterColors(isPressed, k)
        spec.style in DECK_UTILITY_STYLES -> resolveLiquidGlassUtilityColors(isPressed, k)
        else -> resolveLiquidGlassCharColors(isPressed, k)
    }
}

private fun resolveLiquidGlassEnterColors(isPressed: Boolean, k: Float): ResolvedKeycapColors = ResolvedKeycapColors(
    fill = if (isPressed) {
        NeonGlassColors.GlassEnterPressed.copy(alpha = 0.86f)
    } else {
        NeonGlassColors.GlassEnterBase.copy(alpha = 0.56f + 0.08f * k)
    },
    border = if (isPressed) {
        Color(0xFFF5FFFF).copy(alpha = 0.99f)
    } else {
        Color(0xFF7AF5FF).copy(alpha = (0.64f + 0.32f * k).coerceIn(0f, 0.96f))
    },
    borderBottomRight = if (isPressed) {
        NeonGlassColors.NeonPink.copy(alpha = 0.98f)
    } else {
        NeonGlassColors.NeonPink.copy(alpha = (0.58f + 0.34f * k).coerceIn(0f, 0.94f))
    },
    glowColor = NeonGlassColors.NeonCyan,
    glowAlpha = if (isPressed) (0.64f + 0.30f * k).coerceAtMost(0.94f) else 0.15f + 0.22f * k,
    topSheenAlpha = if (isPressed) 0.32f else (0.12f + 0.06f * k),
    mainText = Color.White,
    subText = NeonGlassColors.InkUtility,
    isSelected = false,
    showLockBar = false,
    isLiquidGlass = true
)

private fun resolveLiquidGlassActiveColors(
    isLangKey: Boolean,
    isPressed: Boolean,
    isLocked: Boolean,
    k: Float
): ResolvedKeycapColors {
    val plate = when {
        isLangKey && isPressed -> NeonGlassColors.ActivePinkPressed
        isLangKey -> NeonGlassColors.ActivePinkPlate
        isPressed -> NeonGlassColors.ActiveCyanPressed
        else -> NeonGlassColors.ActiveCyanPlate
    }
    val glow = if (isLangKey) NeonGlassColors.NeonPink else NeonGlassColors.NeonCyan
    val ink = if (isLangKey) NeonGlassColors.ActivePinkInk else NeonGlassColors.ActiveCyanInk
    return ResolvedKeycapColors(
        fill = plate.copy(alpha = 0.92f),
        border = if (isLangKey) Color(0xFFFFEBFA) else Color(0xFFE8FDFF),
        borderBottomRight = glow,
        glowColor = glow,
        glowAlpha = ((if (isPressed) 0.78f else 0.50f) * (0.45f + 0.55f * k)).coerceIn(0f, 0.96f),
        topSheenAlpha = if (isPressed) 0.36f else 0.30f,
        mainText = ink,
        subText = ink.copy(alpha = 0.74f),
        isSelected = true,
        showLockBar = isLocked,
        isLiquidGlass = true
    )
}

private fun resolveLiquidGlassUtilityColors(isPressed: Boolean, k: Float): ResolvedKeycapColors = ResolvedKeycapColors(
    fill = if (isPressed) {
        NeonGlassColors.GlassUtilityPressed.copy(alpha = 0.86f)
    } else {
        NeonGlassColors.GlassUtilityBase.copy(alpha = 0.48f + 0.08f * k)
    },
    border = if (isPressed) {
        Color(0xFFF0FEFF).copy(alpha = 0.99f)
    } else {
        Color(0xFF66F2FF).copy(alpha = (0.56f + 0.34f * k).coerceIn(0f, 0.94f))
    },
    borderBottomRight = if (isPressed) {
        NeonGlassColors.NeonCyan.copy(alpha = 0.98f)
    } else {
        NeonGlassColors.NeonCyan.copy(alpha = (0.50f + 0.36f * k).coerceIn(0f, 0.90f))
    },
    glowColor = NeonGlassColors.NeonCyan,
    glowAlpha = if (isPressed) (0.62f + 0.30f * k).coerceAtMost(0.92f) else 0.11f + 0.19f * k,
    topSheenAlpha = if (isPressed) 0.30f else (0.08f + 0.05f * k),
    mainText = if (isPressed) Color.White else NeonGlassColors.InkUtility,
    subText = if (isPressed) Color.White.copy(alpha = 0.86f) else NeonGlassColors.InkUtilitySub,
    isSelected = false,
    showLockBar = false,
    isLiquidGlass = true
)

private fun resolveLiquidGlassCharColors(isPressed: Boolean, k: Float): ResolvedKeycapColors = ResolvedKeycapColors(
    fill = if (isPressed) {
        NeonGlassColors.GlassCharPressed.copy(alpha = 0.86f)
    } else {
        NeonGlassColors.GlassCharBase.copy(alpha = 0.52f + 0.08f * k)
    },
    border = if (isPressed) {
        Color(0xFFFFF0FC).copy(alpha = 0.99f)
    } else {
        Color(0xFFFF72D4).copy(alpha = (0.60f + 0.34f * k).coerceIn(0f, 0.95f))
    },
    borderBottomRight = if (isPressed) {
        NeonGlassColors.NeonPink.copy(alpha = 0.98f)
    } else {
        NeonGlassColors.NeonPink.copy(alpha = (0.54f + 0.36f * k).coerceIn(0f, 0.92f))
    },
    glowColor = NeonGlassColors.NeonPink,
    glowAlpha = if (isPressed) (0.64f + 0.30f * k).coerceAtMost(0.94f) else 0.13f + 0.21f * k,
    topSheenAlpha = if (isPressed) 0.32f else (0.10f + 0.06f * k),
    mainText = if (isPressed) Color.White else NeonGlassColors.InkChar,
    subText = if (isPressed) Color.White.copy(alpha = 0.88f) else NeonGlassColors.InkCharSub,
    isSelected = false,
    showLockBar = false,
    isLiquidGlass = true
)
