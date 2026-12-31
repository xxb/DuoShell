/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.settings

import dev.duoshell.app.settings.AppLanguage
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DeckInputScenario
import dev.duoshell.app.settings.KeyboardMode
import dev.duoshell.app.settings.resolveActiveInputScenario
import dev.duoshell.app.settings.resolveEffectiveKeyboardMode
import dev.duoshell.app.settings.supportsT9
import dev.duoshell.app.ui.i18n.AppStrings
import kotlin.math.roundToInt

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
): String = when {
    dualScreenActive -> {
        val stepIdx = (settings.dualScreenRowHeightPreset - 1)
            .coerceIn(0, strings.settings.dualScreenRowHeightSteps.lastIndex)
        "${strings.inputScenarioLabel(DeckInputScenario.DUAL_SCREEN)} · " +
            strings.settings.dualScreenRowHeightSteps[stepIdx]
    }
    isPortraitLayout -> {
        "${strings.inputScenarioLabel(DeckInputScenario.PORTRAIT)} · " +
            strings.deckLayoutStyleLabel(settings.deckLayoutStyle)
    }
    else -> {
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
        "$hand · $detail"
    }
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
    val t9 = if (t9Active) strings.settings.summaryT9On else strings.settings.summaryT9Off
    return "$scheme · $t9"
}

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
): String = when {
    dualScreenActive -> {
        "${strings.inputScenarioLabel(DeckInputScenario.DUAL_SCREEN)} · " +
            strings.deckBayModuleShortLabel(settings.dualScreenBayModule)
    }
    isPortraitLayout -> {
        "${strings.inputScenarioLabel(DeckInputScenario.PORTRAIT)} · " +
            strings.deckBayModuleShortLabel(settings.portraitBayModule)
    }
    else -> {
        val primary = strings.deckBayModuleShortLabel(settings.primaryBayModule)
        val left = strings.deckBayModuleShortLabel(settings.effectiveLeftSplitBayModule())
        "$primary / $left"
    }
}
