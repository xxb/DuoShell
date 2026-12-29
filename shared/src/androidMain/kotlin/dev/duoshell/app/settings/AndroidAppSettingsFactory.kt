/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.settings

import android.content.Context
import android.content.SharedPreferences
import dev.duoshell.app.platform.SharedPreferencesSettingsStore
import java.util.Locale

fun resolveEffectiveLanguage(appLanguage: AppLanguage, locale: Locale = Locale.getDefault()): AppLanguage =
    resolveEffectiveLanguageForTag(
        appLanguage = appLanguage,
        languageTag = locale.toLanguageTag()
    )

fun AppSettingsRepository(
    prefs: SharedPreferences,
    isEinkDevice: Boolean = isKnownEinkDevice()
): AppSettingsRepository = AppSettingsRepository(
    store = SharedPreferencesSettingsStore(prefs),
    isEinkDevice = isEinkDevice
)

fun AppSettingsRepository(context: Context, isEinkDevice: Boolean = isKnownEinkDevice()): AppSettingsRepository =
    AppSettingsRepository(
        prefs = context.getSharedPreferences(AppSettingsRepository.SETTINGS_PREFS_NAME, Context.MODE_PRIVATE),
        isEinkDevice = isEinkDevice
    )
