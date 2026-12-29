/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.i18n

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.os.ConfigurationCompat
import dev.duoshell.app.settings.AppLanguage
import dev.duoshell.app.settings.resolveEffectiveLanguage
import java.util.Locale

val LocalAppStrings = staticCompositionLocalOf<AppStrings> { AppStringsZhCn }

fun resolveAppStrings(appLanguage: AppLanguage, locale: Locale = Locale.getDefault()): AppStrings =
    when (resolveEffectiveLanguage(appLanguage, locale)) {
        AppLanguage.ZH_CN -> AppStringsZhCn
        AppLanguage.ZH_TW -> AppStringsZhTw
        AppLanguage.EN,
        AppLanguage.FOLLOW_SYSTEM -> AppStringsEn
    }

/**
 * Resolves [appLanguage] against [locale] into a concrete BCP-47 [Locale] (`zh-CN`, `zh-TW`,
 * or `en`) so embedded DuoIME surfaces (`ChromePolicy.uiLocale` / `ProvideDuoLocale`) stay
 * synchronized with DuoShell's active in-app language regardless of Android system locale.
 */
fun resolveEffectiveLocale(appLanguage: AppLanguage, locale: Locale = Locale.getDefault()): Locale =
    when (resolveEffectiveLanguage(appLanguage, locale)) {
        AppLanguage.ZH_CN -> Locale.forLanguageTag("zh-CN")
        AppLanguage.ZH_TW -> Locale.forLanguageTag("zh-TW")
        AppLanguage.EN,
        AppLanguage.FOLLOW_SYSTEM -> Locale.forLanguageTag("en")
    }

@Composable
fun rememberAppStrings(appLanguage: AppLanguage): AppStrings {
    val configuration = LocalConfiguration.current
    val systemLocale = ConfigurationCompat.getLocales(configuration).get(0) ?: Locale.getDefault()
    return remember(appLanguage, systemLocale) {
        resolveAppStrings(appLanguage = appLanguage, locale = systemLocale)
    }
}
