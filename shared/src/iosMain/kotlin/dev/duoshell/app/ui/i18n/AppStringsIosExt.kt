/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.i18n

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import platform.Foundation.NSCurrentLocaleDidChangeNotification
import platform.Foundation.NSLocale
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.currentLocale
import platform.Foundation.localeIdentifier
import platform.Foundation.preferredLanguages

private fun currentIosSystemLanguageTag(): String {
    val preferred = NSLocale.preferredLanguages.firstOrNull() as? String
    return preferred?.takeIf { it.isNotBlank() } ?: NSLocale.currentLocale.localeIdentifier
}

@Composable
actual fun rememberSystemLanguageTag(): String {
    var languageTag by remember { mutableStateOf(currentIosSystemLanguageTag()) }
    DisposableEffect(Unit) {
        val center = NSNotificationCenter.defaultCenter
        val observer = center.addObserverForName(
            name = NSCurrentLocaleDidChangeNotification,
            `object` = null,
            queue = NSOperationQueue.mainQueue
        ) { _ ->
            languageTag = currentIosSystemLanguageTag()
        }
        onDispose {
            center.removeObserver(observer)
        }
    }
    return languageTag
}
