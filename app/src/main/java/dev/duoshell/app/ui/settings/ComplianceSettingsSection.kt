/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.themeSurfaceTokens

/**
 * Collapsible offline-readable privacy policy summary inside General Settings.
 */
@Composable
internal fun PrivacyPolicyCard(settings: AppSettings) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(settings.visualTheme)
    SettingsCollapsibleCard(
        title = strings.settings.privacyPolicyTitle,
        subtitle = strings.settings.privacyPolicySubtitle
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            strings.settings.privacyPolicySections.forEach { (heading, detail) ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = heading,
                        color = tokens.textPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = LocalCyberMonoFont.current,
                        fontSize = 12.sp
                    )
                    Text(
                        text = detail,
                        color = tokens.textSecondary,
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    )
                }
            }
        }
    }
}
