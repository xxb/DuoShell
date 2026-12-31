/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.i18n

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import dev.duoime.embed.PlatformLocale
import dev.duoime.embed.platformLocaleForTag
import dev.duoshell.app.settings.AppLanguage
import dev.duoshell.app.settings.resolveEffectiveLanguageForTag

val LocalAppStrings = staticCompositionLocalOf<AppStrings> { AppStringsZhCn }

fun resolveAppStringsForTag(appLanguage: AppLanguage, languageTag: String): AppStrings =
    when (resolveEffectiveLanguageForTag(appLanguage, languageTag)) {
        AppLanguage.ZH_CN -> AppStringsZhCn
        AppLanguage.ZH_TW -> AppStringsZhTw
        AppLanguage.EN,
        AppLanguage.FOLLOW_SYSTEM -> AppStringsEn
    }

/**
 * Resolves [appLanguage] against [languageTag] into a concrete BCP-47 tag (`"zh-CN"`, `"zh-TW"`,
 * or `"en"`) so embedded DuoIME surfaces stay synchronized with DuoShell's in-app language.
 */
fun resolveEffectiveLocaleTag(appLanguage: AppLanguage, languageTag: String): String =
    when (resolveEffectiveLanguageForTag(appLanguage, languageTag)) {
        AppLanguage.ZH_CN -> "zh-CN"
        AppLanguage.ZH_TW -> "zh-TW"
        AppLanguage.EN,
        AppLanguage.FOLLOW_SYSTEM -> "en"
    }

fun resolveEffectivePlatformLocale(appLanguage: AppLanguage, languageTag: String): PlatformLocale =
    platformLocaleForTag(resolveEffectiveLocaleTag(appLanguage, languageTag))

@Composable
expect fun rememberSystemLanguageTag(): String

@Composable
fun rememberAppStrings(appLanguage: AppLanguage): AppStrings {
    val systemLanguageTag = rememberSystemLanguageTag()
    return remember(appLanguage, systemLanguageTag) {
        resolveAppStringsForTag(appLanguage = appLanguage, languageTag = systemLanguageTag)
    }
}
