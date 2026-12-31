/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.i18n

import androidx.compose.runtime.Composable
import platform.Foundation.NSLocale
import platform.Foundation.currentLocale
import platform.Foundation.localeIdentifier
import platform.Foundation.preferredLanguages

@Composable
actual fun rememberSystemLanguageTag(): String {
    val preferred = NSLocale.preferredLanguages.firstOrNull() as? String
    return preferred?.takeIf { it.isNotBlank() } ?: NSLocale.currentLocale.localeIdentifier
}
