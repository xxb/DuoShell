/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.i18n

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.os.ConfigurationCompat
import dev.duoshell.app.settings.AppLanguage
import java.util.Locale

fun resolveAppStrings(appLanguage: AppLanguage, locale: Locale = Locale.getDefault()): AppStrings =
    resolveAppStringsForTag(appLanguage, locale.toLanguageTag())

/**
 * Resolves [appLanguage] against [locale] into a concrete BCP-47 [Locale] (`zh-CN`, `zh-TW`,
 * or `en`) so embedded DuoIME surfaces stay synchronized with DuoShell's in-app language.
 */
fun resolveEffectiveLocale(appLanguage: AppLanguage, locale: Locale = Locale.getDefault()): Locale =
    Locale.forLanguageTag(resolveEffectiveLocaleTag(appLanguage, locale.toLanguageTag()))

@Composable
actual fun rememberSystemLanguageTag(): String {
    val configuration = LocalConfiguration.current
    val systemLocale = ConfigurationCompat.getLocales(configuration).get(0) ?: Locale.getDefault()
    return systemLocale.toLanguageTag()
}
