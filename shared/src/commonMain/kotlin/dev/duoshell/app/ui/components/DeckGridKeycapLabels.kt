/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.graphics.Color
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.i18n.AppStrings
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.ParchmentColors
import dev.duoshell.app.ui.theme.isEink

data class SplitDownHintSegment(
    val text: String,
    val color: Color,
    val isBold: Boolean
)

/**
 * Resolves the primary keycap face label (`CHAR:a..z` lowercase unless Shift is active/locked).
 */
fun resolveKeyDisplayLabel(
    spec: KeySpec,
    modifiers: ModifierIndicatorState,
    useFallbackPasteEmoji: Boolean = false,
    strings: AppStrings? = null
): String = if (strings != null) {
    strings.localizeKeyDisplayLabel(spec, modifiers, useFallbackPasteEmoji)
} else {
    when {
        spec.action == "TOGGLE_LANG" -> if (modifiers.isChineseMode) "中" else "EN"
        spec.action == "T9_KEY_1" -> if (modifiers.hasChinesePreEdit) "分词" else "/"
        spec.action == "PASTE_CLIPBOARD" && useFallbackPasteEmoji -> "📋"
        spec.action.startsWith("CHAR:") && spec.label.length == 1 && spec.label[0].isLetter() -> {
            if (modifiers.shiftActive || modifiers.shiftLocked) spec.label.uppercase() else spec.label.lowercase()
        }
        else -> spec.label
    }
}

fun stripTraditionalBadgeSuffix(badge: String): String = badge.removeSuffix("·繁").removeSuffix("·T")

fun resolveKeyHintLabel(
    spec: KeySpec,
    modifiers: ModifierIndicatorState,
    showLockBar: Boolean,
    strings: AppStrings? = null
): String = when {
    spec.action in setOf("TOGGLE_FN", "TOGGLE_L1", "LAYER_L1") ->
        if (modifiers.fnActive) "ON" else (strings?.localizeKeySubLabel(spec) ?: spec.subLabel)
    spec.action == "TOGGLE_LANG" ->
        stripTraditionalBadgeSuffix(strings?.localizeChineseBadge(modifiers.chineseBadge) ?: modifiers.chineseBadge)
    showLockBar -> "LOCK"
    spec.subLabel.isNotEmpty() -> strings?.localizeKeySubLabel(spec) ?: spec.subLabel
    spec.swipeUpLabel.isNotEmpty() && !spec.swipeUpLabel.equals(spec.label, ignoreCase = true) ->
        strings?.localizeKeyFlickLabel(spec.swipeUpLabel) ?: spec.swipeUpLabel
    else -> ""
}

fun resolveToggleLangSplitDownHintSegments(
    downHint: String,
    isTraditionalChinese: Boolean,
    visualTheme: DeckVisualTheme,
    isPressed: Boolean,
    colors: ResolvedKeycapColors
): List<SplitDownHintSegment>? {
    val slashIdx = downHint.indexOf('/')
    if (slashIdx <= 0 || slashIdx >= downHint.lastIndex) return null
    val left = downHint.substring(0, slashIdx)
    val right = downHint.substring(slashIdx + 1)
    val activeOnDarkOrSelected = isPressed || colors.isSelected
    val activeColor = when {
        activeOnDarkOrSelected -> colors.mainText
        visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS -> NeonGlassColors.NeonCyan
        visualTheme == DeckVisualTheme.CLASSIC_CHARCOAL -> CyberColors.CyberCyan
        visualTheme == DeckVisualTheme.PAPER_PARCHMENT -> ParchmentColors.ActiveAccent
        else -> colors.mainText
    }
    val inactiveColor = if (visualTheme.isEink) {
        if (activeOnDarkOrSelected) Color(0xFF9E9E9E) else EinkMonochromeColors.DisabledBorder
    } else {
        colors.mainText.copy(alpha = 0.45f)
    }
    val leftActive = !isTraditionalChinese
    return listOf(
        SplitDownHintSegment(left, if (leftActive) activeColor else inactiveColor, leftActive),
        SplitDownHintSegment("/", inactiveColor, false),
        SplitDownHintSegment(right, if (!leftActive) activeColor else inactiveColor, !leftActive)
    )
}

internal data class KeycapLabelLayout(
    val displayMain: String,
    val hint: String,
    val downHint: String,
    val activeFlickLabel: String,
    val absProgress: Float,
    val isAnimatingFlick: Boolean,
    val isFlickingUp: Boolean,
    val isBinaryEinkLocked: Boolean,
    val verticalBias: Float
)

internal fun resolveActiveFlickLabel(
    spec: KeySpec,
    hint: String,
    flickProgress: Float,
    state: KeycapCellState
): String = when {
    flickProgress > 0.005f ->
        (state.strings?.localizeKeyFlickLabel(spec.swipeUpLabel) ?: spec.swipeUpLabel).ifEmpty { hint }
    flickProgress < -0.005f -> spec.effectiveSwipeDownPreviewLabel(
        modifiers = state.modifiers,
        isChineseQwertyMode = state.modifiers.isChineseQwertyMode(),
        chineseSwipeDownEnglishEnabled = state.chineseQwertySwipeDownEnglish,
        strings = state.strings
    )
    else -> ""
}

internal fun resolveKeycapLabelLayout(
    spec: KeySpec,
    colors: ResolvedKeycapColors,
    state: KeycapCellState,
    useFallbackPasteEmoji: Boolean
): KeycapLabelLayout {
    val displayMain = resolveKeyDisplayLabel(
        spec = spec,
        modifiers = state.modifiers,
        useFallbackPasteEmoji = useFallbackPasteEmoji,
        strings = state.strings
    )
    val hint = resolveKeyHintLabel(
        spec = spec,
        modifiers = state.modifiers,
        showLockBar = colors.showLockBar,
        strings = state.strings
    )
    val downHint = if (!colors.showLockBar && spec.swipeDownLabel.isNotEmpty()) {
        state.strings?.localizeKeyFlickLabel(spec.swipeDownLabel) ?: spec.swipeDownLabel
    } else {
        ""
    }
    val flickProgress = if (state.allowPressMotion || state.isBinaryEinkFlick) {
        state.flickProgress.coerceIn(-1f, 1f)
    } else {
        0f
    }
    val absProgress = kotlin.math.abs(flickProgress)
    val activeFlickLabel = resolveActiveFlickLabel(spec, hint, flickProgress, state)
    val isAnimatingFlick = absProgress > 0.005f && activeFlickLabel.isNotEmpty()
    val verticalBias = when {
        hint.isNotEmpty() && downHint.isNotEmpty() -> 0.52f
        hint.isNotEmpty() -> 0.60f
        downHint.isNotEmpty() -> 0.46f
        else -> 0.54f
    }
    return KeycapLabelLayout(
        displayMain = displayMain,
        hint = hint,
        downHint = downHint,
        activeFlickLabel = activeFlickLabel,
        absProgress = absProgress,
        isAnimatingFlick = isAnimatingFlick,
        isFlickingUp = flickProgress > 0f,
        isBinaryEinkLocked = state.isBinaryEinkFlick && isAnimatingFlick && absProgress >= 0.99f,
        verticalBias = verticalBias
    )
}
