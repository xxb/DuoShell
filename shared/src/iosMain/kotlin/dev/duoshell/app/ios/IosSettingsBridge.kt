@file:Suppress("MatchingDeclarationName", "TooManyFunctions")

/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */

package dev.duoshell.app.ios

import androidx.compose.ui.graphics.toArgb
import dev.duoshell.app.platform.SettingsKeyValueStore
import dev.duoshell.app.settings.AppLanguage
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.AppSettingsRepository
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.settings.MAX_TERMINAL_FONT_SIZE_SP
import dev.duoshell.app.settings.MIN_TERMINAL_FONT_SIZE_SP
import dev.duoshell.app.settings.TerminalColorScheme
import dev.duoshell.app.ui.i18n.resolveAppStringsForTag
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import dev.duoshell.terminal.TerminalPaletteRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val KEY_IOS_AUTO_HIDE_HW_KEYBOARD = "ios_auto_hide_deck_hw_keyboard_v1"
private const val DEFAULT_IOS_FONT_SIZE_SP = 14f

private val GlobalAutoHideHardwareKeyboardRevision = MutableStateFlow(0L)

/**
 * Swift-friendly descriptor for a deck visual theme sourced from [themeSurfaceTokens].
 */
data class IosVisualThemeOption(
    val theme: DeckVisualTheme,
    val displayName: String,
    val isLight: Boolean,
    val previewBgArgb: Long,
    val previewAccentArgb: Long
)

/**
 * Swift-friendly descriptor for a terminal color palette sourced directly from
 * [TerminalColorScheme] and [TerminalPaletteRegistry] so iOS Settings renders accurate swatches
 * without duplicating color tables.
 */
data class IosTerminalPaletteOption(
    val scheme: TerminalColorScheme,
    val displayName: String,
    val isLight: Boolean,
    val isMonochrome: Boolean,
    val backgroundArgb: Long,
    val foregroundArgb: Long
)

/** Swift-friendly settings bounds and defaults avoiding ObjC acronym-lowercasing on constants. */
data class IosSettingsBounds(
    val minFontSizeSp: Float,
    val maxFontSizeSp: Float,
    val defaultFontSizeSp: Float,
    val defaultQuickInputs: List<String>
)

/** Returns font size bounds and default quick-input chips from [AppSettings]. */
fun iosSettingsBounds(): IosSettingsBounds = IosSettingsBounds(
    minFontSizeSp = MIN_TERMINAL_FONT_SIZE_SP,
    maxFontSizeSp = MAX_TERMINAL_FONT_SIZE_SP,
    defaultFontSizeSp = DEFAULT_IOS_FONT_SIZE_SP,
    defaultQuickInputs = AppSettings.DEFAULT_IME_QUICK_INPUTS
)

/** Creates a shared [AppSettingsRepository] backed by [store] for iOS multi-window hosts. */
fun createIosAppSettingsRepository(store: SettingsKeyValueStore): AppSettingsRepository =
    AppSettingsRepository(store = store, isEinkDevice = false)

/** Returns all 4 deck visual themes with English labels sourced from `AppStrings`. */
fun allIosVisualThemes(): List<IosVisualThemeOption> = allIosVisualThemesForLanguage(AppLanguage.EN, "en")

/** Returns all 4 deck visual themes with labels localized via `AppStrings` and swatches from [themeSurfaceTokens]. */
fun allIosVisualThemesForLanguage(appLanguage: AppLanguage, systemLanguageTag: String): List<IosVisualThemeOption> {
    val strings = resolveAppStringsForTag(appLanguage, systemLanguageTag)
    return DeckVisualTheme.entries.map { theme ->
        val tokens = themeSurfaceTokens(theme)
        IosVisualThemeOption(
            theme = theme,
            displayName = strings.visualThemeLabel(theme),
            isLight = tokens.isLight,
            previewBgArgb = tokens.deckBg.toArgb().toLong() and 0xFFFFFFFFL,
            previewAccentArgb = tokens.primaryAccent.toArgb().toLong() and 0xFFFFFFFFL
        )
    }
}

/** Returns all concrete terminal palettes from [TerminalColorScheme] and [TerminalPaletteRegistry]. */
fun allIosTerminalPalettes(): List<IosTerminalPaletteOption> = TerminalColorScheme.entries
    .filter { it != TerminalColorScheme.FOLLOW_VISUAL_THEME }
    .map { scheme ->
        val paletteId = AppSettings(terminalColorScheme = scheme).effectiveTerminalPaletteId()
        val spec = TerminalPaletteRegistry.specFor(paletteId)
        IosTerminalPaletteOption(
            scheme = scheme,
            displayName = spec.displayName,
            isLight = spec.isLight,
            isMonochrome = spec.isMonochrome,
            backgroundArgb = spec.defaultBg.toLong() and 0xFFFFFFFFL,
            foregroundArgb = spec.defaultFg.toLong() and 0xFFFFFFFFL
        )
    }

/** Returns all supported in-app languages for iOS Settings. */
fun allIosAppLanguages(): List<AppLanguage> = AppLanguage.entries.toList()

/** Returns whether [theme] is a light UI theme so SwiftUI drives `.preferredColorScheme`. */
fun isIosVisualThemeLight(theme: DeckVisualTheme): Boolean = themeSurfaceTokens(theme).isLight

/** Returns the ARGB `voidBg` color of [theme] so UIKit hosting views avoid launch/resize flash. */
fun iosThemeVoidBgArgb(theme: DeckVisualTheme): Long =
    themeSurfaceTokens(theme).voidBg.toArgb().toLong() and 0xFFFFFFFFL

/** Strongly-typed Swift snapshot of the current [AppSettings]. */
fun currentAppSettings(repo: AppSettingsRepository): AppSettings = repo.settings.value

/**
 * Reactively observes [AppSettingsRepository.settings] on [Dispatchers.Main.immediate] without
 * polling timers, skipping the initial value so callers perform one initial read on appear.
 */
fun observeSettings(repo: AppSettingsRepository, onChanged: (AppSettings) -> Unit): IosBridgeSubscription {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    scope.launch {
        repo.settings.drop(1).collect { settings ->
            onChanged(settings)
        }
    }
    return object : IosBridgeSubscription {
        override fun cancel() {
            scope.cancel()
        }
    }
}

/** Updates the active [DeckVisualTheme] in [repo] across all open iOS windows. */
fun setIosVisualTheme(repo: AppSettingsRepository, theme: DeckVisualTheme) {
    repo.update { it.copy(visualTheme = theme) }
}

/** Updates the active [AppLanguage] in [repo] across all open iOS windows. */
fun setIosAppLanguage(repo: AppSettingsRepository, language: AppLanguage) {
    repo.update { it.copy(appLanguage = language) }
}

/** Updates the active [TerminalColorScheme] in [repo] across all open iOS windows. */
fun setIosTerminalColorScheme(repo: AppSettingsRepository, scheme: TerminalColorScheme) {
    repo.update { it.copy(terminalColorScheme = scheme) }
}

/** Updates and clamps `terminalFontSizeSp` in [repo] across all open iOS windows. */
fun setIosTerminalFontSizeSp(repo: AppSettingsRepository, fontSizeSp: Float) {
    if (!fontSizeSp.isFinite()) return
    val clamped = fontSizeSp.coerceIn(MIN_TERMINAL_FONT_SIZE_SP, MAX_TERMINAL_FONT_SIZE_SP)
    repo.update { it.copy(terminalFontSizeSp = clamped) }
}

/**
 * Steps the active terminal font size (respecting Herdr board font-lock when Compose root has
 * registered [IosModalHostController.activeFontStepHandler], falling back to global font size).
 */
fun adjustIosTerminalFontSize(
    repo: AppSettingsRepository,
    deltaSp: Float,
    modalController: IosModalHostController? = null
) {
    val handler = modalController?.activeFontStepHandler
    if (handler != null) {
        handler(deltaSp)
    } else {
        setIosTerminalFontSizeSp(repo, repo.settings.value.terminalFontSizeSp + deltaSp)
    }
}

/**
 * Resets the active terminal font size to default (respecting Herdr board font-lock when Compose
 * root has registered [IosModalHostController.activeFontSetHandler], falling back to global size).
 */
fun resetIosTerminalFontSize(repo: AppSettingsRepository, modalController: IosModalHostController? = null) {
    val defaultSp = AppSettings().terminalFontSizeSp
    val handler = modalController?.activeFontSetHandler
    if (handler != null) {
        handler(defaultSp)
    } else {
        setIosTerminalFontSizeSp(repo, defaultSp)
    }
}

/** Updates `hapticEnabled` in [repo] across all open iOS windows. */
fun setIosHapticEnabled(repo: AppSettingsRepository, enabled: Boolean) {
    repo.update { it.copy(hapticEnabled = enabled) }
}

/** Updates `soundEnabled` (key-click audio) in [repo] across all open iOS windows. */
fun setIosSoundEnabled(repo: AppSettingsRepository, enabled: Boolean) {
    repo.update { it.copy(soundEnabled = enabled) }
}

/** Updates and sanitizes custom DuoIME quick-input chips in [repo]. */
fun setIosImeQuickInputs(repo: AppSettingsRepository, inputs: List<String>) {
    repo.update { it.copy(imeQuickInputs = AppSettings.sanitizeImeQuickInputs(inputs)) }
}

/**
 * Returns whether the on-screen DuoIME deck should automatically collapse when a physical iPad
 * Magic Keyboard or Bluetooth keyboard is connected (defaults to `true`).
 */
fun getIosAutoHideHardwareKeyboard(store: SettingsKeyValueStore): Boolean =
    store.getString(KEY_IOS_AUTO_HIDE_HW_KEYBOARD)?.toBooleanStrictOrNull() ?: true

/** Persists `autoHideHardwareKeyboard` in [store] and notifies all open iOS windows. */
fun setIosAutoHideHardwareKeyboard(store: SettingsKeyValueStore, enabled: Boolean) {
    store.putString(KEY_IOS_AUTO_HIDE_HW_KEYBOARD, enabled.toString())
    GlobalAutoHideHardwareKeyboardRevision.update { it + 1L }
}

/** Reactively observes changes to `autoHideHardwareKeyboard` across open iOS windows. */
fun observeIosAutoHideHardwareKeyboard(onChanged: () -> Unit): IosBridgeSubscription {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    scope.launch {
        GlobalAutoHideHardwareKeyboardRevision.drop(1).collect {
            onChanged()
        }
    }
    return object : IosBridgeSubscription {
        override fun cancel() {
            scope.cancel()
        }
    }
}
