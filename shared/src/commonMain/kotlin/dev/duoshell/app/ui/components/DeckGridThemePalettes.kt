/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.graphics.Color
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.ParchmentColors

internal val DECK_UTILITY_STYLES = setOf(
    "modifier", "function", "space", "layer", "arrow", "t9_punct", "punctuation",
    "accent_amber", "accent_red", "accent_cyan"
)

internal fun resolveCharcoalActiveColors(isPressed: Boolean, isLocked: Boolean): ResolvedKeycapColors {
    val fill = if (isPressed) CyberColors.KeySelectedPressed else CyberColors.KeySelected
    return ResolvedKeycapColors(
        fill = fill,
        border = if (isPressed) Color(0xFF9BE7F5) else fill,
        borderBottomRight = if (isPressed) CyberColors.CyberCyan else fill,
        glowColor = if (isPressed) CyberColors.CyberCyan else Color.Transparent,
        glowAlpha = if (isPressed) 0.52f else 0f,
        topSheenAlpha = if (isPressed) 0.22f else 0f,
        mainText = CyberColors.KeySelectedInk,
        subText = CyberColors.KeySelectedInk.copy(alpha = 0.72f),
        isSelected = true,
        showLockBar = isLocked,
        isLiquidGlass = false
    )
}

internal fun resolveCharcoalIdleColors(spec: KeySpec, isPressed: Boolean): ResolvedKeycapColors =
    if (isPressed) resolveCharcoalIdlePressedColors() else resolveCharcoalIdleRestColors(spec)

private fun resolveCharcoalIdlePressedColors(): ResolvedKeycapColors = ResolvedKeycapColors(
    fill = CyberColors.KeyPressed,
    border = Color(0xFFB8F3FF),
    borderBottomRight = CyberColors.CyberCyan,
    glowColor = CyberColors.CyberCyan,
    glowAlpha = 0.56f,
    topSheenAlpha = 0.24f,
    mainText = Color.White,
    subText = Color.White.copy(alpha = 0.85f),
    isSelected = false,
    showLockBar = false,
    isLiquidGlass = false
)

private fun resolveCharcoalIdleRestColors(spec: KeySpec): ResolvedKeycapColors {
    val isUtility = spec.style in DECK_UTILITY_STYLES
    val isEnter = spec.style == "enter" || spec.style == "accent_green"
    val border = when {
        isEnter -> Color(0xFF3D4E66)
        isUtility -> CyberColors.KeyBorder
        else -> Color(0xFF474A55)
    }
    return ResolvedKeycapColors(
        fill = when {
            isEnter -> CyberColors.KeyEnter
            isUtility -> CyberColors.KeyFunction
            else -> CyberColors.KeyBase
        },
        border = border,
        borderBottomRight = border,
        mainText = if (isUtility) CyberColors.TextUtility else CyberColors.TextPrimary,
        subText = if (spec.style == "modifier") CyberColors.TextSecondary else CyberColors.TextMuted,
        isSelected = false,
        showLockBar = false,
        isLiquidGlass = false
    )
}

internal fun resolveParchmentActiveColors(
    isLangKey: Boolean,
    isPressed: Boolean,
    isLocked: Boolean
): ResolvedKeycapColors {
    val fill = when {
        isLangKey && isPressed -> ParchmentColors.ImeAccentPressed
        isLangKey -> ParchmentColors.ImeAccent
        isPressed -> ParchmentColors.ActiveAccentPressed
        else -> ParchmentColors.ActiveAccent
    }
    val border = if (isLangKey) ParchmentColors.ImeAccentPressed else ParchmentColors.ActiveAccentPressed
    return ResolvedKeycapColors(
        fill = fill,
        border = border,
        borderBottomRight = border,
        mainText = ParchmentColors.ActiveText,
        subText = ParchmentColors.ActiveText.copy(alpha = 0.85f),
        isSelected = true,
        showLockBar = isLocked
    )
}

internal fun resolveParchmentIdleColors(spec: KeySpec, isPressed: Boolean): ResolvedKeycapColors {
    val isUtility = spec.style in DECK_UTILITY_STYLES
    val isEnter = spec.style == "enter" || spec.style == "accent_green"
    val border = when {
        isPressed -> ParchmentColors.ActiveAccent
        isEnter -> ParchmentColors.EnterBorder
        else -> ParchmentColors.Border
    }
    return ResolvedKeycapColors(
        fill = when {
            isPressed -> ParchmentColors.KeyPressed
            isEnter -> ParchmentColors.KeyEnter
            isUtility -> ParchmentColors.KeyFn
            else -> ParchmentColors.KeyBase
        },
        border = border,
        borderBottomRight = border,
        mainText = ParchmentColors.TextPrimary,
        subText = if (isPressed) ParchmentColors.TextPrimary.copy(alpha = 0.82f) else ParchmentColors.TextSecondary,
        isSelected = false,
        showLockBar = false
    )
}

internal fun resolveEinkKeycapColors(
    spec: KeySpec,
    isPressed: Boolean,
    isLatchedOrActive: Boolean,
    isLocked: Boolean
): ResolvedKeycapColors = if (isLatchedOrActive) {
    resolveEinkActiveColors(isPressed, isLocked)
} else {
    resolveEinkIdleColors(spec, isPressed)
}

private fun resolveEinkActiveColors(isPressed: Boolean, isLocked: Boolean): ResolvedKeycapColors {
    val border = if (isPressed) EinkMonochromeColors.PressedBorder else EinkMonochromeColors.PureBlack
    return ResolvedKeycapColors(
        fill = if (isPressed) EinkMonochromeColors.ActivePressed else EinkMonochromeColors.PureBlack,
        border = border,
        borderBottomRight = border,
        mainText = if (isPressed) EinkMonochromeColors.PureBlack else EinkMonochromeColors.PureWhite,
        subText = if (isPressed) EinkMonochromeColors.PureBlack else EinkMonochromeColors.PressedSubInk,
        isSelected = true,
        showLockBar = isLocked
    )
}

private fun resolveEinkIdleColors(spec: KeySpec, isPressed: Boolean): ResolvedKeycapColors {
    val isUtility = spec.style in DECK_UTILITY_STYLES
    val isEnter = spec.style == "enter" || spec.style == "accent_green"
    val border = if (isPressed) EinkMonochromeColors.PressedBorder else EinkMonochromeColors.PureBlack
    return ResolvedKeycapColors(
        fill = when {
            isPressed -> EinkMonochromeColors.KeyPressed
            isEnter -> EinkMonochromeColors.KeyEnter
            isUtility -> EinkMonochromeColors.KeyFn
            else -> EinkMonochromeColors.PureWhite
        },
        border = border,
        borderBottomRight = border,
        mainText = if (isPressed) EinkMonochromeColors.PureWhite else EinkMonochromeColors.PureBlack,
        subText = when {
            isPressed -> EinkMonochromeColors.PressedSubInk
            isEnter -> EinkMonochromeColors.PureBlack
            else -> EinkMonochromeColors.SubInk
        },
        isSelected = false,
        showLockBar = false
    )
}
