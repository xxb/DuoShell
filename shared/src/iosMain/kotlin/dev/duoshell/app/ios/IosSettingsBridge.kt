@file:Suppress("MatchingDeclarationName")

/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */

package dev.duoshell.app.ios

import dev.duoshell.app.platform.SettingsKeyValueStore
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.AppSettingsRepository
import dev.duoshell.app.settings.MAX_TERMINAL_FONT_SIZE_SP
import dev.duoshell.app.settings.MIN_TERMINAL_FONT_SIZE_SP
import dev.duoshell.app.settings.TerminalColorScheme
import dev.duoshell.terminal.TerminalPaletteRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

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
    val defaultQuickInputs: List<String>
)

/** Returns font size bounds and default quick-input chips from [AppSettings]. */
fun iosSettingsBounds(): IosSettingsBounds = IosSettingsBounds(
    minFontSizeSp = MIN_TERMINAL_FONT_SIZE_SP,
    maxFontSizeSp = MAX_TERMINAL_FONT_SIZE_SP,
    defaultQuickInputs = AppSettings.DEFAULT_IME_QUICK_INPUTS
)

/** Creates a shared [AppSettingsRepository] backed by [store] for iOS multi-window hosts. */
fun createIosAppSettingsRepository(store: SettingsKeyValueStore): AppSettingsRepository =
    AppSettingsRepository(store = store, isEinkDevice = false)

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
