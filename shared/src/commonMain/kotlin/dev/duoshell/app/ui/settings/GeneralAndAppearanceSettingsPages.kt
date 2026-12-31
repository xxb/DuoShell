/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:OptIn(ExperimentalLayoutApi::class)
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.platform.LocalPlatformCapabilities
import dev.duoshell.app.settings.AppLanguage
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.settings.OLED_SCREENSAVER_OPTIONS_SECONDS
import dev.duoshell.app.settings.OledScreensaverBrightnessPreset
import dev.duoshell.app.settings.PIXEL_ORBIT_OPTIONS_IDLE_DIM
import dev.duoshell.app.settings.TerminalColorScheme
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import dev.duoshell.terminal.MAX_PROCESS_ROW_FONT_SCALE
import dev.duoshell.terminal.MIN_PROCESS_ROW_FONT_SCALE
import dev.duoshell.terminal.PROCESS_ROW_SCALE_ACTIVE_EPSILON
import dev.duoshell.terminal.TerminalPaletteId
import dev.duoshell.terminal.TerminalPaletteRegistry
import dev.duoshell.terminal.sanitizeProcessRowFontScale
import kotlin.math.roundToInt

private val ORDERED_TERMINAL_SCHEMES = listOf(
    TerminalColorScheme.FOLLOW_VISUAL_THEME,
    TerminalColorScheme.EINK_MONOCHROME,
    TerminalColorScheme.GRUVBOX_DARK,
    TerminalColorScheme.GRUVBOX_LIGHT,
    TerminalColorScheme.BOOK_PAPER_WARM,
    TerminalColorScheme.BOOK_PAPER_IVORY,
    TerminalColorScheme.SOLARIZED_LIGHT,
    TerminalColorScheme.EVERFOREST_LIGHT,
    TerminalColorScheme.CATPPUCCIN_LATTE,
    TerminalColorScheme.ROSE_PINE_DAWN,
    TerminalColorScheme.GITHUB_LIGHT,
    TerminalColorScheme.TOKYO_NIGHT,
    TerminalColorScheme.NORD_FROST,
    TerminalColorScheme.CYBERDECK_DARK,
    TerminalColorScheme.AMBER_PHOSPHOR
)

private fun previewPaletteIdForScheme(
    scheme: TerminalColorScheme,
    visualTheme: DeckVisualTheme,
    einkColorAccentEnabled: Boolean = false
): TerminalPaletteId = AppSettings(
    visualTheme = visualTheme,
    terminalColorScheme = scheme,
    einkColorAccentEnabled = einkColorAccentEnabled
).effectiveTerminalPaletteId()

@Composable
internal fun GeneralSettingsPage(
    settings: AppSettings,
    platformHooks: SettingsPlatformHooks,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onRequestResetDefaults: () -> Unit
) {
    val strings = LocalAppStrings.current
    val capabilities = LocalPlatformCapabilities.current
    val tokens = themeSurfaceTokens(settings.visualTheme)
    val intensity = settings.neonGlassIntensity

    SettingsSectionCard(visualTheme = settings.visualTheme, intensity = intensity) {
        val followActive = if (settings.appLanguage == AppLanguage.FOLLOW_SYSTEM) {
            " (${strings.settings.languageFollowSystemActivePrefix}" +
                "${strings.appLanguageLabel(strings.effectiveLanguage)})"
        } else {
            ""
        }
        SettingsLabeledChipFlow(
            title = strings.settings.languageSectionTitle,
            subtitle = "${strings.settings.languageSectionDesc}$followActive"
        ) {
            AppLanguage.entries.forEach { lang ->
                FilterChip(
                    selected = settings.appLanguage == lang,
                    onClick = { onUpdate { it.copy(appLanguage = lang) } },
                    label = { Text(strings.appLanguageLabel(lang), fontSize = 12.sp) }
                )
            }
        }
    }

    val hwAutoHide = platformHooks.hardwareKeyboardAutoHide
    val onToggleHwAutoHide = platformHooks.onToggleHardwareKeyboardAutoHide
    if (capabilities.supportsHardwareKeyboardAutoHide && hwAutoHide != null && onToggleHwAutoHide != null) {
        HardwareKeyboardAutoHideCard(settings, hwAutoHide, onToggleHwAutoHide)
    }

    SettingsSectionCard(visualTheme = settings.visualTheme, intensity = intensity) {
        Text(
            text = strings.settings.resetSectionTitle,
            color = tokens.primaryAccent,
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current,
            fontSize = 12.sp
        )
        Text(
            text = strings.settings.resetSectionDesc,
            color = tokens.textMuted,
            fontSize = 11.sp,
            lineHeight = 15.sp
        )
        OutlinedButton(onClick = onRequestResetDefaults) {
            Text(strings.settings.resetDefaultsButton, fontSize = 12.sp)
        }
    }

    SettingsSectionCard(visualTheme = settings.visualTheme, intensity = intensity) {
        Text(
            text = strings.settings.versionSectionTitle,
            color = tokens.textPrimary,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp
        )
        Text(
            text = "v${platformHooks.appVersionName} · " +
                "${strings.settings.versionSummaryPrefix}${platformHooks.appVersionCode}",
            color = tokens.textSecondary,
            fontFamily = LocalCyberMonoFont.current,
            fontSize = 12.sp
        )
    }

    PrivacyPolicyCard(settings = settings)
    OpenSourceNoticesCard(settings = settings)
}

@Composable
private fun HardwareKeyboardAutoHideCard(settings: AppSettings, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(settings.visualTheme)
    SettingsSectionCard(visualTheme = settings.visualTheme, intensity = settings.neonGlassIntensity) {
        Text(
            text = strings.settings.hardwareKeyboardSectionTitle,
            color = tokens.primaryAccent,
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current,
            fontSize = 12.sp
        )
        SettingsSwitchRow(
            title = strings.settings.hardwareKeyboardAutoHideTitle,
            subtitle = strings.settings.hardwareKeyboardAutoHideDesc,
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

@Composable
private fun PrivacyPolicyCard(settings: AppSettings) {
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

@Composable
private fun OpenSourceNoticesCard(settings: AppSettings) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(settings.visualTheme)
    SettingsCollapsibleCard(
        title = strings.systemIme.openSourceNoticesTitle,
        subtitle = strings.systemIme.openSourceNoticesDesc
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            strings.systemIme.openSourceNoticeEntries.forEach { (component, licenseDetail) ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = component,
                        color = tokens.textPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = LocalCyberMonoFont.current,
                        fontSize = 12.sp
                    )
                    Text(
                        text = licenseDetail,
                        color = tokens.textSecondary,
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    )
                }
            }
        }
    }
}

@Composable
internal fun AppearanceSettingsPage(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val strings = LocalAppStrings.current
    val capabilities = LocalPlatformCapabilities.current
    val intensity = settings.neonGlassIntensity

    SettingsSectionCard(visualTheme = settings.visualTheme, intensity = intensity) {
        SettingsLabeledChipFlow(title = strings.settings.visualThemeLabel) {
            DeckVisualTheme.entries.forEach { theme ->
                FilterChip(
                    selected = settings.visualTheme == theme,
                    onClick = { onUpdate { it.withSelectedVisualTheme(theme) } },
                    label = { Text(strings.visualThemeLabel(theme), fontSize = 12.sp) }
                )
            }
        }
        if (settings.visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS) {
            SettingsSliderControl(
                label = "${strings.settings.neonGlassIntensityLabel} ${(settings.neonGlassIntensity * 100).toInt()}%",
                value = settings.neonGlassIntensity,
                valueRange = AppSettings.MIN_NEON_GLASS_INTENSITY..AppSettings.MAX_NEON_GLASS_INTENSITY,
                onValueChange = { v ->
                    onUpdate { it.copy(neonGlassIntensity = AppSettings.sanitizeNeonGlassIntensity(v)) }
                }
            )
        }
        TerminalPaletteSection(settings = settings, onUpdate = onUpdate)
        if (settings.isEinkTerminalActive()) {
            SettingsSwitchRow(
                title = strings.settings.kaleidoAccentTitle,
                subtitle = strings.settings.kaleidoAccentDesc,
                checked = settings.einkColorAccentEnabled,
                onCheckedChange = { en -> onUpdate { it.copy(einkColorAccentEnabled = en) } }
            )
        }
        SettingsSliderControl(
            label = "${strings.settings.terminalFontSizeLabel} ${formatOneDecimal(settings.terminalFontSizeSp)} sp",
            value = settings.terminalFontSizeSp,
            valueRange = 10f..24f,
            onValueChange = { v -> onUpdate { it.copy(terminalFontSizeSp = v) } }
        )
        val processScalePct = (settings.agentProcessFontScale * 100f).roundToInt()
        val processScaleLabel = if (settings.agentProcessFontScale >= PROCESS_ROW_SCALE_ACTIVE_EPSILON) {
            "${strings.settings.agentProcessFontScaleLabel}${strings.settings.agentProcessFontScaleOff}"
        } else {
            "${strings.settings.agentProcessFontScaleLabel}$processScalePct%"
        }
        SettingsSliderControl(
            label = processScaleLabel,
            value = settings.agentProcessFontScale,
            valueRange = MIN_PROCESS_ROW_FONT_SCALE..MAX_PROCESS_ROW_FONT_SCALE,
            onValueChange = { v ->
                val snapped = if (v >= PROCESS_ROW_SCALE_ACTIVE_EPSILON) {
                    MAX_PROCESS_ROW_FONT_SCALE
                } else {
                    sanitizeProcessRowFontScale(v)
                }
                onUpdate { it.copy(agentProcessFontScale = snapped) }
            }
        )
    }

    if (capabilities.supportsOledScreensaver) {
        OledProtectionSettingsCard(settings = settings, onUpdate = onUpdate)
    }
}

@Composable
private fun TerminalPaletteSection(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(settings.visualTheme)
    val effectivePaletteName = strings.terminalPaletteDisplayName(settings.effectiveTerminalPaletteId())
    val hintText = if (settings.terminalColorScheme == TerminalColorScheme.FOLLOW_VISUAL_THEME) {
        "${strings.settings.terminalPaletteFollowingPrefix}$effectivePaletteName"
    } else {
        "${strings.settings.terminalPaletteOverridePrefix}$effectivePaletteName" +
            strings.settings.terminalPaletteOverrideSuffix
    }
    SettingsLabeledChipFlow(
        title = strings.settings.terminalPaletteLabel,
        subtitle = hintText
    ) {
        for (scheme in ORDERED_TERMINAL_SCHEMES) {
            val previewSpec = TerminalPaletteRegistry.specFor(
                previewPaletteIdForScheme(
                    scheme = scheme,
                    visualTheme = settings.visualTheme,
                    einkColorAccentEnabled = settings.einkColorAccentEnabled
                )
            )
            FilterChip(
                selected = settings.terminalColorScheme == scheme,
                onClick = { onUpdate { it.copy(terminalColorScheme = scheme) } },
                label = {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TerminalSwatchDot(Color(previewSpec.defaultBg), tokens.borderStrong)
                        TerminalSwatchDot(Color(previewSpec.defaultFg), tokens.borderStrong)
                        TerminalSwatchDot(Color(previewSpec.cursorColor), tokens.borderStrong)
                        Text(strings.terminalColorSchemeLabel(scheme), fontSize = 12.sp)
                    }
                }
            )
        }
    }
}

@Composable
private fun TerminalSwatchDot(color: Color, borderColor: Color) {
    Box(
        modifier = Modifier
            .size(8.dp)
            .clip(CircleShape)
            .background(color)
            .border(0.6.dp, borderColor, CircleShape)
    )
}

@Composable
private fun OledProtectionSettingsCard(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(settings.visualTheme)
    SettingsSectionCard(visualTheme = settings.visualTheme, intensity = settings.neonGlassIntensity) {
        Text(
            text = strings.settings.oledSectionTitle,
            color = tokens.primaryAccent,
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current,
            fontSize = 12.sp
        )
        SettingsSwitchRow(
            title = strings.settings.pixelOrbitTitle,
            subtitle = strings.settings.pixelOrbitDesc,
            checked = settings.pixelOrbitEnabled,
            onCheckedChange = { en -> onUpdate { it.copy(pixelOrbitEnabled = en) } }
        )
        SettingsLabeledChipFlow(
            title = strings.settings.deckAutoDimTitle,
            subtitle = strings.settings.deckAutoDimDesc
        ) {
            PIXEL_ORBIT_OPTIONS_IDLE_DIM.forEach { seconds ->
                FilterChip(
                    selected = settings.deckAutoDimSeconds == seconds,
                    onClick = { onUpdate { it.copy(deckAutoDimSeconds = seconds) } },
                    label = { Text(strings.formatAutoDimOption(seconds), fontSize = 12.sp) }
                )
            }
        }
        SettingsLabeledChipFlow(
            title = strings.settings.oledScreensaverTitle,
            subtitle = strings.settings.oledScreensaverDesc
        ) {
            OLED_SCREENSAVER_OPTIONS_SECONDS.forEach { seconds ->
                FilterChip(
                    selected = settings.oledScreensaverSeconds == seconds,
                    onClick = { onUpdate { it.copy(oledScreensaverSeconds = seconds) } },
                    label = { Text(strings.formatScreensaverOption(seconds), fontSize = 12.sp) }
                )
            }
        }
        SettingsLabeledChipFlow(
            title = strings.settings.screensaverVisibilityTitle,
            subtitle = strings.settings.screensaverVisibilityDesc
        ) {
            OledScreensaverBrightnessPreset.entries.forEach { preset ->
                FilterChip(
                    selected = settings.oledScreensaverBrightnessPreset == preset,
                    onClick = { onUpdate { it.copy(oledScreensaverBrightnessPreset = preset) } },
                    label = { Text(strings.oledBrightnessLabel(preset), fontSize = 12.sp) }
                )
            }
        }
    }
}
