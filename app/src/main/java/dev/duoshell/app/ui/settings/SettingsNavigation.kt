/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.settings

import androidx.compose.runtime.Immutable
import dev.duoshell.app.settings.AppLanguage
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DeckInputScenario
import dev.duoshell.app.settings.DeckProportionConstraints
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.settings.KeyboardMode
import dev.duoshell.app.settings.resolveActiveInputScenario
import dev.duoshell.app.settings.resolveEffectiveKeyboardMode
import dev.duoshell.app.settings.supportsT9
import dev.duoshell.app.ui.OneHandedWidthMetrics
import dev.duoshell.app.ui.i18n.AppStrings
import dev.duoshell.app.ui.resolveIsPortraitLayout
import dev.duoshell.app.ui.resolveOneHandedWidthMetrics
import dev.duoshell.app.ui.resolvePortraitRenderedKeypadBounds
import dev.duoshell.app.ui.resolveRenderedKeypadBounds
import kotlin.math.roundToInt

internal const val SETTINGS_WIDE_BREAKPOINT_DP = 640f
internal const val HOST_MANAGER_WIDE_BREAKPOINT_DP = 680f
internal const val VAULT_DIALOG_WIDE_BREAKPOINT_DP = 680f

enum class SettingsCategory(val icon: String) {
    GENERAL("⚙"),
    APPEARANCE("🎨"),
    LAYOUT("📐"),
    IME("💬"),
    AUDIO_GESTURES("🔊"),
    BAY_THEATER("🧩"),
    POWER("🔋")
}

enum class SettingsDialogLayoutMode {
    WIDE_SPLIT,
    NARROW_DRILLDOWN
}

fun resolveSettingsDialogLayoutMode(maxWidthDp: Float): SettingsDialogLayoutMode =
    if (maxWidthDp.isFinite() && maxWidthDp < SETTINGS_WIDE_BREAKPOINT_DP) {
        SettingsDialogLayoutMode.NARROW_DRILLDOWN
    } else {
        SettingsDialogLayoutMode.WIDE_SPLIT
    }

fun resolveSettingsDialogSizeFractions(mode: SettingsDialogLayoutMode): Pair<Float, Float> = when (mode) {
    SettingsDialogLayoutMode.WIDE_SPLIT -> 0.86f to 0.88f
    SettingsDialogLayoutMode.NARROW_DRILLDOWN -> 0.95f to 0.92f
}

fun resolveHostManagerSizeFractions(maxWidthDp: Float): Pair<Float, Float> =
    if (maxWidthDp.isFinite() && maxWidthDp < HOST_MANAGER_WIDE_BREAKPOINT_DP) {
        0.95f to 0.92f
    } else {
        0.72f to 0.88f
    }

fun resolveVaultDialogSizeFractions(
    maxWidthDp: Float,
    wideWidthFraction: Float,
    wideHeightFraction: Float
): Pair<Float, Float> = if (maxWidthDp.isFinite() && maxWidthDp < VAULT_DIALOG_WIDE_BREAKPOINT_DP) {
    maxOf(wideWidthFraction, 0.95f) to maxOf(wideHeightFraction, 0.90f)
} else {
    wideWidthFraction to wideHeightFraction
}

fun resolveSettingsCategoryTitle(category: SettingsCategory, strings: AppStrings): String = when (category) {
    SettingsCategory.GENERAL -> strings.settings.categoryGeneralTitle
    SettingsCategory.APPEARANCE -> strings.settings.categoryAppearanceTitle
    SettingsCategory.LAYOUT -> strings.settings.categoryLayoutTitle
    SettingsCategory.IME -> strings.settings.categoryImeTitle
    SettingsCategory.AUDIO_GESTURES -> strings.settings.categoryAudioGesturesTitle
    SettingsCategory.BAY_THEATER -> strings.settings.categoryBayTheaterTitle
    SettingsCategory.POWER -> strings.settings.categoryPowerTitle
}

@Immutable
data class SettingsDisplayEnv(
    val dualScreenActive: Boolean = false,
    val dualScreenAvailable: Boolean = false
)

@Immutable
data class SettingsViewportConfig(
    val screenWidthDp: Float = 1506f,
    val screenHeightDp: Float = 904f,
    val dualScreenActive: Boolean = false,
    val dualScreenAvailable: Boolean = false
)

fun resolveSettingsCategorySummary(
    category: SettingsCategory,
    settings: AppSettings,
    strings: AppStrings,
    dualScreenActive: Boolean = false,
    isPortraitLayout: Boolean = false
): String = when (category) {
    SettingsCategory.GENERAL -> resolveGeneralSummary(settings, strings)
    SettingsCategory.APPEARANCE -> resolveAppearanceSummary(settings, strings)
    SettingsCategory.LAYOUT -> resolveLayoutSummary(settings, strings, dualScreenActive, isPortraitLayout)
    SettingsCategory.IME -> resolveImeSummary(settings, strings, dualScreenActive, isPortraitLayout)
    SettingsCategory.AUDIO_GESTURES -> resolveAudioGesturesSummary(settings, strings)
    SettingsCategory.BAY_THEATER -> resolveBayTheaterSummary(settings, strings, dualScreenActive, isPortraitLayout)
    SettingsCategory.POWER -> strings.backgroundPowerModeLabel(settings.backgroundPowerMode)
}

private fun resolveGeneralSummary(settings: AppSettings, strings: AppStrings): String {
    val activeLang = strings.appLanguageLabel(strings.effectiveLanguage)
    return if (settings.appLanguage == AppLanguage.FOLLOW_SYSTEM) {
        "${strings.appLanguageLabel(AppLanguage.FOLLOW_SYSTEM)} ($activeLang)"
    } else {
        activeLang
    }
}

private fun resolveAppearanceSummary(settings: AppSettings, strings: AppStrings): String {
    val theme = strings.visualThemeLabel(settings.visualTheme)
    val fontSize = "${settings.terminalFontSizeSp.roundToInt()}sp"
    return "$theme · $fontSize"
}

private fun resolveLayoutSummary(
    settings: AppSettings,
    strings: AppStrings,
    dualScreenActive: Boolean = false,
    isPortraitLayout: Boolean = false
): String {
    if (dualScreenActive) {
        val stepIdx = (settings.dualScreenRowHeightPreset - 1)
            .coerceIn(0, strings.settings.dualScreenRowHeightSteps.lastIndex)
        return "${strings.inputScenarioLabel(DeckInputScenario.DUAL_SCREEN)} · " +
            strings.settings.dualScreenRowHeightSteps[stepIdx]
    }
    if (isPortraitLayout) {
        return "${strings.inputScenarioLabel(DeckInputScenario.PORTRAIT)} · " +
            strings.deckLayoutStyleLabel(settings.deckLayoutStyle)
    }
    val hand = strings.handModeLabel(settings.handMode)
    val detail = if (settings.handMode == DeckHandMode.SPLIT) {
        if (settings.symmetricDeckWidths) {
            strings.settings.summarySplitSymmetric
        } else {
            strings.settings.summarySplitCustom
        }
    } else if (settings.oneHandedSideRailEnabled) {
        strings.settings.summarySideRailOn
    } else {
        strings.settings.summarySideRailOff
    }
    return "$hand · $detail"
}

private fun resolveImeSummary(
    settings: AppSettings,
    strings: AppStrings,
    dualScreenActive: Boolean = false,
    isPortraitLayout: Boolean = false
): String {
    val effectiveMode = resolveEffectiveKeyboardMode(
        requested = settings.keyboardMode,
        isDualScreen = dualScreenActive,
        isPortraitLayout = isPortraitLayout,
        isSingleScreenOverlay = false,
        handMode = settings.handMode
    )
    if (effectiveMode != KeyboardMode.CLASSIC) {
        return strings.keyboardModeLabel(effectiveMode)
    }
    val scheme = strings.localizeChineseModeLabel(settings.preferredChineseScheme)
    val activeScenario = resolveActiveInputScenario(dualScreenActive, isPortraitLayout, settings.handMode)
    val t9Active = activeScenario.supportsT9 && settings.isT9EnabledForScenario(activeScenario)
    val t9 = if (t9Active) {
        strings.settings.summaryT9On
    } else {
        strings.settings.summaryT9Off
    }
    return "$scheme · $t9"
}

/**
 * Returns whether Classic Deck IME & gesture toggles are active in the current effective mode.
 */
fun showClassicImeSettingsExpanded(
    settings: AppSettings,
    dualScreenActive: Boolean = false,
    isPortraitLayout: Boolean = false
): Boolean = resolveEffectiveKeyboardMode(
    requested = settings.keyboardMode,
    isDualScreen = dualScreenActive,
    isPortraitLayout = isPortraitLayout,
    isSingleScreenOverlay = false,
    handMode = settings.handMode
) == KeyboardMode.CLASSIC

private fun resolveAudioGesturesSummary(settings: AppSettings, strings: AppStrings): String {
    val sound = if (settings.soundEnabled) {
        strings.keySoundStyleLabel(settings.soundStyle)
    } else {
        strings.settings.summarySoundOff
    }
    val haptic = if (settings.hapticEnabled && settings.hapticStrength > 0) {
        strings.hapticStrengthSummary(settings.hapticStrength)
    } else {
        strings.settings.summaryHapticOff
    }
    return "$sound · $haptic"
}

private fun resolveBayTheaterSummary(
    settings: AppSettings,
    strings: AppStrings,
    dualScreenActive: Boolean = false,
    isPortraitLayout: Boolean = false
): String {
    if (dualScreenActive) {
        return "${strings.inputScenarioLabel(DeckInputScenario.DUAL_SCREEN)} · " +
            strings.deckBayModuleShortLabel(settings.dualScreenBayModule)
    }
    if (isPortraitLayout) {
        return "${strings.inputScenarioLabel(DeckInputScenario.PORTRAIT)} · " +
            strings.deckBayModuleShortLabel(settings.portraitBayModule)
    }
    val primary = strings.deckBayModuleShortLabel(settings.primaryBayModule)
    val left = strings.deckBayModuleShortLabel(settings.effectiveLeftSplitBayModule())
    return "$primary / $left"
}

internal data class SettingsLayoutBounds(
    val screenWidthDp: Float,
    val screenHeightDp: Float,
    val effectiveLeftDp: Float,
    val effectiveRightDp: Float,
    val maxLeftDp: Float,
    val maxRightDp: Float,
    val oneHandedBounds: OneHandedWidthMetrics,
    val effectiveDockHeightDp: Float,
    val maxBottomLiftDp: Float,
    val effectiveBottomLiftDp: Float,
    val maxKeypadDp: Float,
    val minKeypadDp: Float,
    val isPortraitLayout: Boolean = false,
    val dualScreenActive: Boolean = false,
    val dualScreenAvailable: Boolean = false
)

internal fun resolveSettingsLayoutBounds(
    settings: AppSettings,
    screenWidthDp: Float,
    screenHeightDp: Float,
    effectiveDockHeightDp: Float,
    displayEnv: SettingsDisplayEnv = SettingsDisplayEnv()
): SettingsLayoutBounds {
    val splitterAllowance = if (settings.layoutUnlocked) 24f else 2f
    val (effectiveLeftDp, effectiveRightDp) = DeckProportionConstraints.resolveEffectiveWidths(
        leftWidthDp = settings.leftDeckWidthDp,
        rightWidthDp = settings.rightDeckWidthDp,
        symmetric = settings.symmetricDeckWidths,
        screenWidthDp = screenWidthDp,
        splitterTotalWidthDp = splitterAllowance
    )
    val oneHandedBounds = resolveOneHandedWidthMetrics(settings, screenWidthDp)
    val maxLeftDp = DeckProportionConstraints.maxLeftDeckWidthDp(
        screenWidthDp = screenWidthDp,
        currentRightWidthDp = effectiveRightDp,
        symmetric = settings.symmetricDeckWidths,
        splitterTotalWidthDp = splitterAllowance
    )
    val maxRightDp = DeckProportionConstraints.maxRightDeckWidthDp(
        screenWidthDp = screenWidthDp,
        currentLeftWidthDp = effectiveLeftDp,
        symmetric = settings.symmetricDeckWidths,
        splitterTotalWidthDp = splitterAllowance
    )
    val maxBottomLiftDp = DeckProportionConstraints.maxBottomPaddingDp(
        screenHeightDp = screenHeightDp,
        bottomDockHeightDp = effectiveDockHeightDp
    )
    val effectiveBottomLiftDp = DeckProportionConstraints.resolveEffectiveBottomPaddingDp(
        bottomPaddingDp = settings.bottomPaddingDp,
        screenHeightDp = screenHeightDp,
        bottomDockHeightDp = effectiveDockHeightDp
    )
    val isPortrait = resolveIsPortraitLayout(screenWidthDp, screenHeightDp)
    val (minKeypadDp, maxKeypadDp) = if (isPortrait) {
        resolvePortraitRenderedKeypadBounds(
            settings = settings,
            screenHeightDp = screenHeightDp,
            effectiveBottomPaddingDp = effectiveBottomLiftDp,
            bottomDockHeightDp = effectiveDockHeightDp
        )
    } else {
        resolveRenderedKeypadBounds(
            settings = settings,
            screenHeightDp = screenHeightDp,
            effectiveBottomPaddingDp = effectiveBottomLiftDp,
            bottomDockHeightDp = effectiveDockHeightDp
        )
    }
    return SettingsLayoutBounds(
        screenWidthDp = screenWidthDp,
        screenHeightDp = screenHeightDp,
        effectiveLeftDp = effectiveLeftDp,
        effectiveRightDp = effectiveRightDp,
        maxLeftDp = maxLeftDp,
        maxRightDp = maxRightDp,
        oneHandedBounds = oneHandedBounds,
        effectiveDockHeightDp = effectiveDockHeightDp,
        maxBottomLiftDp = maxBottomLiftDp,
        effectiveBottomLiftDp = effectiveBottomLiftDp,
        maxKeypadDp = maxKeypadDp,
        minKeypadDp = minKeypadDp,
        isPortraitLayout = isPortrait,
        dualScreenActive = displayEnv.dualScreenActive,
        dualScreenAvailable = displayEnv.dualScreenAvailable
    )
}

internal fun resolveEffectiveSettingsVisualTheme(settings: AppSettings): DeckVisualTheme = settings.visualTheme
