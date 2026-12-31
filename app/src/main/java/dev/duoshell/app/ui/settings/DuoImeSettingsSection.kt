/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.settings

import android.content.ContextWrapper
import android.content.res.AssetManager
import android.content.res.Resources
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import dev.duoime.settings.DuoImeKeyboardPrefsCardOptions
import dev.duoime.settings.DuoImeSettingsSections
import dev.duoime.settings.DuoImeSettingsSectionsConfig
import dev.duoime.ui.i18n.ProvideDuoLocale
import dev.duoshell.app.ime.duo.LocalDuoShellDuoImeHost
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.i18n.resolveEffectiveLocale
import java.util.Locale

/**
 * Mounts `:duoime-settings`'s [DuoImeSettingsSections] directly at top level (no double-nested
 * card wrapper) with collapsible 1-line status summaries and DuoShell host-owned controls
 * (theme, height, dual-screen swap, and key feedback) hidden so ownership stays unambiguous.
 */
@Composable
internal fun DuoImeSdkSettingsSection() {
    val host = LocalDuoShellDuoImeHost.current ?: return
    val strings = LocalAppStrings.current
    val duoSettings by host.settings.collectAsState()
    val uiLocale = remember(strings.effectiveLanguage) {
        resolveEffectiveLocale(strings.effectiveLanguage)
    }
    val config = remember {
        DuoImeSettingsSectionsConfig(
            showEngineCard = true,
            showKeyboardPreferencesCard = true,
            showHandwritingCard = true,
            showVoiceCard = true,
            showFeedbackCard = false,
            showBackupCard = true,
            keyboardPrefsOptions = DuoImeKeyboardPrefsCardOptions(
                showSameScreenToggle = false,
                showDualScreenHeightRanges = false,
                showThemePresetSelector = false,
                showHeightControl = false
            ),
            collapsibleCards = true
        )
    }

    ProvideDuoSettingsLocale(locale = uiLocale) {
        DuoImeSettingsSections(
            runtime = host.runtime,
            settings = duoSettings,
            onSettingsChanged = host::updateGeneralSettings,
            modifier = Modifier.fillMaxWidth(),
            config = config
        )
    }
}

/**
 * Applies [ProvideDuoLocale] to `:duoime-settings` cards while preserving the ambient Activity
 * `ContextWrapper` chain and [LocalActivityResultRegistryOwner] required by SAF document pickers,
 * runtime permission launchers, and App Details intents inside [DuoImeSettingsSections].
 */
@Composable
private fun ProvideDuoSettingsLocale(locale: Locale, content: @Composable () -> Unit) {
    val baseContext = LocalContext.current
    val activityResultRegistryOwner = LocalActivityResultRegistryOwner.current
    ProvideDuoLocale(locale = locale) {
        val localizedResources = LocalContext.current.resources
        val settingsContext = remember(baseContext, localizedResources) {
            object : ContextWrapper(baseContext) {
                override fun getResources(): Resources = localizedResources
                override fun getAssets(): AssetManager = localizedResources.assets
            }
        }
        if (activityResultRegistryOwner != null) {
            CompositionLocalProvider(
                LocalContext provides settingsContext,
                LocalActivityResultRegistryOwner provides activityResultRegistryOwner,
                content = content
            )
        } else {
            CompositionLocalProvider(
                LocalContext provides settingsContext,
                content = content
            )
        }
    }
}
