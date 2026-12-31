/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckVisualTheme

data class ResolvedKeycapColors(
    val fill: Color,
    val border: Color,
    val borderBottomRight: Color = border,
    val glowColor: Color = Color.Transparent,
    val glowAlpha: Float = 0f,
    val topSheenAlpha: Float = 0f,
    val mainText: Color,
    val subText: Color,
    val isSelected: Boolean,
    val showLockBar: Boolean,
    val isLiquidGlass: Boolean = false
)

/**
 * Four-theme keycap color & material resolver shared across Android and iOS.
 */
fun resolveKeycapColors(
    spec: KeySpec,
    isPressed: Boolean,
    modifiers: ModifierIndicatorState,
    visualTheme: DeckVisualTheme = DeckVisualTheme.CLASSIC_CHARCOAL,
    neonGlassIntensity: Float = AppSettings.DEFAULT_NEON_GLASS_INTENSITY
): ResolvedKeycapColors {
    val active = isKeyLatchedOrActive(spec.action, modifiers)
    val locked = isKeyModifierLocked(spec.action, modifiers)
    return when (visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS ->
            resolveLiquidGlassKeycapColors(spec, isPressed, active, locked, neonGlassIntensity)
        DeckVisualTheme.PAPER_PARCHMENT ->
            if (active) {
                resolveParchmentActiveColors(spec.action == "TOGGLE_LANG", isPressed, locked)
            } else {
                resolveParchmentIdleColors(spec, isPressed)
            }
        DeckVisualTheme.EINK_MONOCHROME -> resolveEinkKeycapColors(spec, isPressed, active, locked)
        DeckVisualTheme.CLASSIC_CHARCOAL ->
            if (active) resolveCharcoalActiveColors(isPressed, locked) else resolveCharcoalIdleColors(spec, isPressed)
    }
}

private fun isKeyLatchedOrActive(action: String, modifiers: ModifierIndicatorState): Boolean = when (action) {
    "TOGGLE_FN", "TOGGLE_L1", "LAYER_L1" -> modifiers.fnActive
    "MOD_SHIFT" -> modifiers.shiftActive || modifiers.shiftLocked
    "MOD_CTRL" -> modifiers.ctrlActive || modifiers.ctrlLocked
    "MOD_ALT" -> modifiers.altActive || modifiers.altLocked
    "MOD_SUPER" -> modifiers.superActive || modifiers.superLocked
    "TOGGLE_LANG" -> modifiers.isChineseMode
    else -> false
}

private fun isKeyModifierLocked(action: String, modifiers: ModifierIndicatorState): Boolean = when (action) {
    "MOD_SHIFT" -> modifiers.shiftLocked
    "MOD_CTRL" -> modifiers.ctrlLocked
    "MOD_ALT" -> modifiers.altLocked
    "MOD_SUPER" -> modifiers.superLocked
    else -> false
}

internal fun resolveAnimatedKeycapColors(
    cell: HitCell,
    state: KeycapCellState,
    pulseDecay: Float
): ResolvedKeycapColors {
    val idleColors = resolveKeycapColors(
        spec = cell.spec,
        isPressed = false,
        modifiers = state.modifiers,
        visualTheme = state.visualTheme,
        neonGlassIntensity = state.neonGlassIntensity
    )
    return if (!state.isPressed && pulseDecay <= 0.01f) {
        idleColors
    } else {
        val pressedColors = resolveKeycapColors(
            spec = cell.spec,
            isPressed = true,
            modifiers = state.modifiers,
            visualTheme = state.visualTheme,
            neonGlassIntensity = state.neonGlassIntensity
        )
        if (state.isPressed) {
            pressedColors
        } else {
            val t = (pulseDecay * 0.78f).coerceIn(0f, 1f)
            idleColors.copy(
                fill = lerp(idleColors.fill, pressedColors.fill, t),
                border = lerp(idleColors.border, pressedColors.border, t),
                borderBottomRight = lerp(idleColors.borderBottomRight, pressedColors.borderBottomRight, t),
                glowColor = if (idleColors.glowColor == Color.Transparent) {
                    pressedColors.glowColor
                } else {
                    lerp(idleColors.glowColor, pressedColors.glowColor, t)
                },
                glowAlpha = idleColors.glowAlpha + (pressedColors.glowAlpha - idleColors.glowAlpha) * t,
                topSheenAlpha = idleColors.topSheenAlpha + (pressedColors.topSheenAlpha - idleColors.topSheenAlpha) * t,
                mainText = lerp(idleColors.mainText, pressedColors.mainText, t),
                subText = lerp(idleColors.subText, pressedColors.subText, t)
            )
        }
    }
}
