/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.window.DialogProperties
import dev.duoime.ui.i18n.ProvideDuoLocaleTag
import dev.duoshell.app.settings.AppLanguage
import dev.duoshell.app.ui.i18n.rememberSystemLanguageTag
import dev.duoshell.app.ui.i18n.resolveEffectiveLocaleTag

@Composable
actual fun ProvideSharedDuoLocale(appLanguage: AppLanguage, content: @Composable () -> Unit) {
    val systemTag = rememberSystemLanguageTag()
    ProvideDuoLocaleTag(localeTag = resolveEffectiveLocaleTag(appLanguage, systemTag), content = content)
}

actual fun fullscreenWhiteboardDialogProperties(): DialogProperties = DialogProperties(usePlatformDefaultWidth = false)

@Composable
actual fun ConfigureFullscreenWhiteboardWindow() = Unit
