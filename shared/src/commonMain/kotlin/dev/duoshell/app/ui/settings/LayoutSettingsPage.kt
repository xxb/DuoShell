/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:OptIn(ExperimentalLayoutApi::class)
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.settings

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.duoshell.app.platform.LocalPlatformCapabilities
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DeckLayoutStyle
import dev.duoshell.app.settings.DualScreenMode
import dev.duoshell.app.settings.DualScreenRole
import dev.duoshell.app.settings.DualScreenSecondaryTheme
import dev.duoshell.app.settings.KeyboardMode
import dev.duoshell.app.settings.ScreenOrientationMode
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.themeSurfaceTokens

@Composable
internal fun DeckLayoutSettingsPage(
    settings: AppSettings,
    bounds: SettingsLayoutBounds,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit
) {
    when {
        bounds.dualScreenActive -> DualScreenLayoutSettingsContent(settings = settings, onUpdate = onUpdate)
        bounds.isPortraitLayout -> PortraitLayoutSettingsContent(settings, bounds, onUpdate)
        else -> LandscapeLayoutSettingsContent(settings, bounds, onUpdate)
    }
}

@Composable
private fun DualScreenLayoutSettingsContent(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(settings.visualTheme)
    SettingsSectionCard(visualTheme = settings.visualTheme, intensity = settings.neonGlassIntensity) {
        Text(
            text = strings.settings.settingsSectionDualScreenDisplay,
            color = tokens.primaryAccent,
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current,
            fontSize = 12.sp
        )
        DualScreenConfigFlows(settings = settings, includeRowHeight = false, onUpdate = onUpdate)
    }
    SettingsSectionCard(visualTheme = settings.visualTheme, intensity = settings.neonGlassIntensity) {
        Text(
            text = strings.settings.settingsSectionDualScreenDeck,
            color = tokens.primaryAccent,
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current,
            fontSize = 12.sp
        )
        DeckLayoutStyleChipFlow(settings = settings, onUpdate = onUpdate)
        if (settings.keyboardMode == KeyboardMode.CLASSIC) {
            DualScreenRowHeightSlider(settings = settings, onUpdate = onUpdate)
        }
        GamepadShortcutsSwitchRow(settings = settings, onUpdate = onUpdate)
    }
}

@Composable
private fun PortraitLayoutSettingsContent(
    settings: AppSettings,
    bounds: SettingsLayoutBounds,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit
) {
    val strings = LocalAppStrings.current
    val capabilities = LocalPlatformCapabilities.current
    val showDualScreenPrefs = capabilities.supportsSecondaryDisplay &&
        (bounds.dualScreenAvailable || settings.dualScreenMode != DualScreenMode.AUTO)
    SettingsSectionCard(visualTheme = settings.visualTheme, intensity = settings.neonGlassIntensity) {
        DeckLayoutStyleChipFlow(settings = settings, onUpdate = onUpdate)
        if (capabilities.supportsScreenOrientationLock) {
            ScreenOrientationChipFlow(settings = settings, onUpdate = onUpdate)
        }
    }
    KeypadHeightAndLiftSectionCard(settings = settings, bounds = bounds, onUpdate = onUpdate)
    SettingsCollapsibleCard(title = strings.settings.settingsSectionLandscapeHandMode) {
        HandModeAndWidthSectionContent(settings = settings, bounds = bounds, onUpdate = onUpdate)
        if (settings.handMode != DeckHandMode.SPLIT) {
            OneHandedSideRailControls(settings = settings, bounds = bounds, onUpdate = onUpdate)
        }
    }
    DualScreenAndGamepadCollapsibleCard(settings, showDualScreenPrefs, onUpdate)
}

@Composable
private fun LandscapeLayoutSettingsContent(
    settings: AppSettings,
    bounds: SettingsLayoutBounds,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit
) {
    val capabilities = LocalPlatformCapabilities.current
    val showDualScreenPrefs = capabilities.supportsSecondaryDisplay &&
        (bounds.dualScreenAvailable || settings.dualScreenMode != DualScreenMode.AUTO)
    SettingsSectionCard(visualTheme = settings.visualTheme, intensity = settings.neonGlassIntensity) {
        DeckLayoutStyleChipFlow(settings = settings, onUpdate = onUpdate)
        if (capabilities.supportsScreenOrientationLock) {
            ScreenOrientationChipFlow(settings = settings, onUpdate = onUpdate)
        }
    }
    SettingsSectionCard(visualTheme = settings.visualTheme, intensity = settings.neonGlassIntensity) {
        HandModeAndWidthSectionContent(settings = settings, bounds = bounds, onUpdate = onUpdate)
    }
    if (settings.handMode != DeckHandMode.SPLIT) {
        OneHandedSideRailSettingsCard(settings = settings, bounds = bounds, onUpdate = onUpdate)
    }
    KeypadHeightAndLiftSectionCard(settings = settings, bounds = bounds, onUpdate = onUpdate)
    DualScreenAndGamepadCollapsibleCard(settings, showDualScreenPrefs, onUpdate)
}

@Composable
private fun DeckLayoutStyleChipFlow(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val strings = LocalAppStrings.current
    SettingsLabeledChipFlow(
        title = strings.settings.deckLayoutStyleLabel,
        subtitle = strings.settings.deckLayoutStyleDesc
    ) {
        DeckLayoutStyle.entries.forEach { style ->
            FilterChip(
                selected = settings.deckLayoutStyle == style,
                onClick = { onUpdate { it.copy(deckLayoutStyle = style) } },
                label = { Text(strings.deckLayoutStyleLabel(style), fontSize = 12.sp) }
            )
        }
    }
}

@Composable
private fun ScreenOrientationChipFlow(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val strings = LocalAppStrings.current
    SettingsLabeledChipFlow(
        title = strings.settings.screenOrientationLabel,
        subtitle = strings.settings.screenOrientationDesc
    ) {
        ScreenOrientationMode.entries.forEach { mode ->
            FilterChip(
                selected = settings.screenOrientationMode == mode,
                onClick = { onUpdate { it.copy(screenOrientationMode = mode) } },
                label = { Text(strings.screenOrientationModeLabel(mode), fontSize = 12.sp) }
            )
        }
    }
}

@Composable
private fun DualScreenAndGamepadCollapsibleCard(
    settings: AppSettings,
    showDualScreenPrefs: Boolean,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit
) {
    val strings = LocalAppStrings.current
    if (showDualScreenPrefs) {
        SettingsCollapsibleCard(title = strings.settings.settingsSectionDualScreenAndGamepad) {
            DualScreenConfigFlows(settings = settings, includeRowHeight = true, onUpdate = onUpdate)
            GamepadShortcutsSwitchRow(settings = settings, onUpdate = onUpdate)
        }
    } else {
        SettingsSectionCard(visualTheme = settings.visualTheme, intensity = settings.neonGlassIntensity) {
            GamepadShortcutsSwitchRow(settings = settings, onUpdate = onUpdate)
        }
    }
}

@Composable
private fun DualScreenConfigFlows(
    settings: AppSettings,
    includeRowHeight: Boolean,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit
) {
    val strings = LocalAppStrings.current
    SettingsLabeledChipFlow(
        title = strings.settings.dualScreenModeLabel,
        subtitle = strings.settings.dualScreenModeDesc
    ) {
        DualScreenMode.entries.forEach { mode ->
            FilterChip(
                selected = settings.dualScreenMode == mode,
                onClick = { onUpdate { it.copy(dualScreenMode = mode) } },
                label = { Text(strings.dualScreenModeLabel(mode), fontSize = 12.sp) }
            )
        }
    }
    SettingsLabeledChipFlow(
        title = strings.settings.dualScreenRoleLabel,
        subtitle = strings.settings.dualScreenRoleDesc
    ) {
        DualScreenRole.entries.forEach { role ->
            FilterChip(
                selected = settings.dualScreenRole == role,
                onClick = { onUpdate { it.copy(dualScreenRole = role) } },
                label = { Text(strings.dualScreenRoleLabel(role), fontSize = 12.sp) }
            )
        }
    }
    SettingsLabeledChipFlow(
        title = strings.settings.dualScreenSecondaryThemeLabel,
        subtitle = strings.settings.dualScreenSecondaryThemeDesc
    ) {
        DualScreenSecondaryTheme.entries.forEach { theme ->
            FilterChip(
                selected = settings.dualScreenSecondaryTheme == theme,
                onClick = { onUpdate { it.copy(dualScreenSecondaryTheme = theme) } },
                label = { Text(strings.dualScreenSecondaryThemeLabel(theme), fontSize = 12.sp) }
            )
        }
    }
    if (includeRowHeight) {
        DualScreenRowHeightSlider(settings = settings, onUpdate = onUpdate)
    }
}

@Composable
private fun DualScreenRowHeightSlider(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val strings = LocalAppStrings.current
    val rowHeightStep = (settings.dualScreenRowHeightPreset - 1)
        .coerceIn(0, strings.settings.dualScreenRowHeightSteps.lastIndex)
    SettingsNotchedSliderControl(
        title = strings.settings.dualScreenRowHeightTitle,
        activeLabel = strings.settings.dualScreenRowHeightSteps[rowHeightStep],
        selectedStep = rowHeightStep,
        stepLabels = strings.settings.dualScreenRowHeightSteps,
        onSelectStep = { idx ->
            onUpdate { it.copy(dualScreenRowHeightPreset = idx + 1) }
        }
    )
}

@Composable
private fun GamepadShortcutsSwitchRow(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val strings = LocalAppStrings.current
    val supportsStickRadar = LocalPlatformCapabilities.current.supportsGamepadStickRadar
    SettingsSwitchRow(
        title = strings.settings.gamepadShortcutsTitle,
        subtitle = strings.settings.gamepadShortcutsDesc,
        checked = settings.gamepadTerminalShortcutsEnabled,
        onCheckedChange = { enabled ->
            onUpdate { it.copy(gamepadTerminalShortcutsEnabled = enabled) }
        }
    )
    if (settings.gamepadTerminalShortcutsEnabled && supportsStickRadar) {
        SettingsSwitchRow(
            title = strings.settings.gamepadStickRadarTitle,
            subtitle = strings.settings.gamepadStickRadarDesc,
            checked = settings.gamepadStickRadarEnabled,
            onCheckedChange = { enabled ->
                onUpdate { it.copy(gamepadStickRadarEnabled = enabled) }
            }
        )
    }
}
