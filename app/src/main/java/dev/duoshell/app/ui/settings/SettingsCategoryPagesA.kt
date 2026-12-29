/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:OptIn(ExperimentalLayoutApi::class)

package dev.duoshell.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import dev.duoime.core.model.ChineseVariant
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.BuildConfig
import dev.duoshell.app.settings.AppLanguage
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DeckInputScenario
import dev.duoshell.app.settings.DeckLayoutStyle
import dev.duoshell.app.settings.DeckProportionConstraints
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.settings.DualScreenMode
import dev.duoshell.app.settings.DualScreenRole
import dev.duoshell.app.settings.DualScreenSecondaryTheme
import dev.duoshell.app.settings.KeyboardMode
import dev.duoshell.app.settings.OLED_SCREENSAVER_OPTIONS_SECONDS
import dev.duoshell.app.settings.OledScreensaverBrightnessPreset
import dev.duoshell.app.settings.PIXEL_ORBIT_OPTIONS_IDLE_DIM
import dev.duoshell.app.settings.ScreenOrientationMode
import dev.duoshell.app.settings.TerminalColorScheme
import dev.duoshell.app.settings.resolveActiveInputScenario
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.resolveKeypadHeightScale
import dev.duoshell.app.ui.resolveOneHandedWidthMetrics
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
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
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onRequestResetDefaults: () -> Unit
) {
    val strings = LocalAppStrings.current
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
            text = "v${BuildConfig.VERSION_NAME} · ${strings.settings.versionSummaryPrefix}${BuildConfig.VERSION_CODE}",
            color = tokens.textSecondary,
            fontFamily = LocalCyberMonoFont.current,
            fontSize = 12.sp
        )
    }

    PrivacyPolicyCard(settings = settings)

    OpenSourceNoticesCard(settings = settings)
}

@Composable
internal fun AppearanceSettingsPage(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val strings = LocalAppStrings.current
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
            label = "${strings.settings.terminalFontSizeLabel} ${"%.1f".format(settings.terminalFontSizeSp)} sp",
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

    OledProtectionSettingsCard(settings = settings, onUpdate = onUpdate)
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

@Composable
internal fun DeckLayoutSettingsPage(
    settings: AppSettings,
    bounds: SettingsLayoutBounds,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit
) {
    when {
        bounds.dualScreenActive -> DualScreenLayoutSettingsContent(settings = settings, onUpdate = onUpdate)
        bounds.isPortraitLayout -> PortraitLayoutSettingsContent(
            settings = settings,
            bounds = bounds,
            onUpdate = onUpdate
        )
        else -> LandscapeLayoutSettingsContent(settings = settings, bounds = bounds, onUpdate = onUpdate)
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
    val showDualScreenPrefs = bounds.dualScreenAvailable || settings.dualScreenMode != DualScreenMode.AUTO
    SettingsSectionCard(visualTheme = settings.visualTheme, intensity = settings.neonGlassIntensity) {
        DeckLayoutStyleChipFlow(settings = settings, onUpdate = onUpdate)
        ScreenOrientationChipFlow(settings = settings, onUpdate = onUpdate)
    }
    KeypadHeightAndLiftSectionCard(settings = settings, bounds = bounds, onUpdate = onUpdate)
    SettingsCollapsibleCard(title = strings.settings.settingsSectionLandscapeHandMode) {
        HandModeAndWidthSectionContent(settings = settings, bounds = bounds, onUpdate = onUpdate)
        if (settings.handMode != DeckHandMode.SPLIT) {
            OneHandedSideRailControls(settings = settings, bounds = bounds, onUpdate = onUpdate)
        }
    }
    DualScreenAndGamepadCollapsibleCard(
        settings = settings,
        showDualScreenPrefs = showDualScreenPrefs,
        onUpdate = onUpdate
    )
}

@Composable
private fun LandscapeLayoutSettingsContent(
    settings: AppSettings,
    bounds: SettingsLayoutBounds,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit
) {
    val showDualScreenPrefs = bounds.dualScreenAvailable || settings.dualScreenMode != DualScreenMode.AUTO
    SettingsSectionCard(visualTheme = settings.visualTheme, intensity = settings.neonGlassIntensity) {
        DeckLayoutStyleChipFlow(settings = settings, onUpdate = onUpdate)
        ScreenOrientationChipFlow(settings = settings, onUpdate = onUpdate)
    }
    SettingsSectionCard(visualTheme = settings.visualTheme, intensity = settings.neonGlassIntensity) {
        HandModeAndWidthSectionContent(settings = settings, bounds = bounds, onUpdate = onUpdate)
    }
    if (settings.handMode != DeckHandMode.SPLIT) {
        OneHandedSideRailSettingsCard(
            settings = settings,
            bounds = bounds,
            onUpdate = onUpdate
        )
    }
    KeypadHeightAndLiftSectionCard(settings = settings, bounds = bounds, onUpdate = onUpdate)
    DualScreenAndGamepadCollapsibleCard(
        settings = settings,
        showDualScreenPrefs = showDualScreenPrefs,
        onUpdate = onUpdate
    )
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
private fun HandModeAndWidthSectionContent(
    settings: AppSettings,
    bounds: SettingsLayoutBounds,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit
) {
    val strings = LocalAppStrings.current
    SettingsLabeledChipFlow(title = strings.settings.handModeLabel) {
        DeckHandMode.entries.forEach { mode ->
            FilterChip(
                selected = settings.handMode == mode,
                onClick = { onUpdate { it.copy(handMode = mode) } },
                label = { Text(strings.handModeLabel(mode), fontSize = 12.sp) }
            )
        }
    }
    if (settings.handMode == DeckHandMode.SPLIT) {
        SplitWidthControls(settings = settings, bounds = bounds, onUpdate = onUpdate)
    } else {
        OneHandedWidthControls(settings = settings, bounds = bounds, onUpdate = onUpdate)
    }
}

@Composable
private fun KeypadHeightAndLiftSectionCard(
    settings: AppSettings,
    bounds: SettingsLayoutBounds,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit
) {
    val strings = LocalAppStrings.current
    SettingsSectionCard(visualTheme = settings.visualTheme, intensity = settings.neonGlassIntensity) {
        val keypadScale = resolveKeypadHeightScale(settings)
        val storedKeypad = if (bounds.isPortraitLayout) settings.portraitKeypadHeightDp else settings.keypadHeightDp
        val currentKeypad = (storedKeypad * keypadScale).coerceIn(bounds.minKeypadDp, bounds.maxKeypadDp)
        SettingsSliderControl(
            label = "${strings.settings.keypadHeightLabel} ${currentKeypad.toInt()} dp " +
                "(Max ${bounds.maxKeypadDp.toInt()}dp)",
            value = currentKeypad,
            valueRange = bounds.minKeypadDp..bounds.maxKeypadDp,
            onValueChange = { renderedDp ->
                val stored = renderedDp / keypadScale
                onUpdate { cur ->
                    if (bounds.isPortraitLayout) {
                        cur.copy(portraitKeypadHeightDp = stored)
                    } else {
                        cur.copy(keypadHeightDp = stored)
                    }
                }
            }
        )
        val minLift = DeckProportionConstraints.MIN_BOTTOM_PADDING_DP
        SettingsSliderControl(
            label = "${strings.settings.bottomLiftLabel} ${bounds.effectiveBottomLiftDp.toInt()} dp " +
                "(${minLift.toInt()}–${bounds.maxBottomLiftDp.toInt()}dp)",
            value = bounds.effectiveBottomLiftDp,
            valueRange = minLift..bounds.maxBottomLiftDp,
            onValueChange = { v -> onUpdate { it.copy(bottomPaddingDp = v) } }
        )
    }
}

@Composable
private fun SplitWidthControls(
    settings: AppSettings,
    bounds: SettingsLayoutBounds,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit
) {
    val strings = LocalAppStrings.current
    SettingsSwitchRow(
        title = strings.settings.symmetricStretchLabel,
        checked = settings.symmetricDeckWidths,
        onCheckedChange = { sym ->
            onUpdate { applySymmetricDeckWidths(it, sym, bounds.screenWidthDp) }
        }
    )
    SettingsSliderControl(
        label = "${strings.settings.leftDeckWidthLabel} ${bounds.effectiveLeftDp.toInt()} dp " +
            "(Max ${bounds.maxLeftDp.toInt()}dp${strings.settings.maxWidthCenterInvariantSuffix})",
        value = bounds.effectiveLeftDp,
        valueRange = DeckProportionConstraints.MIN_DECK_WIDTH_DP..bounds.maxLeftDp,
        onValueChange = { v ->
            onUpdate { applyLeftDeckWidth(it, v, bounds.screenWidthDp) }
        }
    )
    if (!settings.symmetricDeckWidths) {
        SettingsSliderControl(
            label = "${strings.settings.rightDeckWidthLabel} ${bounds.effectiveRightDp.toInt()} dp " +
                "(Max ${bounds.maxRightDp.toInt()}dp)",
            value = bounds.effectiveRightDp,
            valueRange = DeckProportionConstraints.MIN_DECK_WIDTH_DP..bounds.maxRightDp,
            onValueChange = { v ->
                onUpdate { applyRightDeckWidth(it, v, bounds.screenWidthDp) }
            }
        )
    }
}

@Composable
private fun OneHandedWidthControls(
    @Suppress("UNUSED_PARAMETER") settings: AppSettings,
    bounds: SettingsLayoutBounds,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit
) {
    val strings = LocalAppStrings.current
    val maxOneHanded = bounds.oneHandedBounds.maxOneHandedWidthDp
    val minOneHanded = DeckProportionConstraints.MIN_ONE_HANDED_DECK_WIDTH_DP
    val sliderMax = maxOf(maxOneHanded, minOneHanded + 1f)
    SettingsSliderControl(
        label = "${strings.settings.oneHandedWidthLabel} " +
            "${bounds.oneHandedBounds.effectiveOneHandedWidthDp.toInt()} dp " +
            "(Max ${maxOneHanded.toInt()}dp${strings.settings.maxWidthCenterInvariantSuffix})",
        value = bounds.oneHandedBounds.effectiveOneHandedWidthDp,
        valueRange = minOneHanded..sliderMax,
        enabled = maxOneHanded > minOneHanded + 0.25f,
        onValueChange = { v ->
            onUpdate { cur ->
                val curBounds = resolveOneHandedWidthMetrics(cur, bounds.screenWidthDp)
                cur.copy(oneHandedDeckWidthDp = v.coerceIn(minOneHanded, curBounds.maxOneHandedWidthDp))
            }
        }
    )
}

@Composable
private fun OneHandedSideRailSettingsCard(
    settings: AppSettings,
    bounds: SettingsLayoutBounds,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit
) {
    SettingsSectionCard(visualTheme = settings.visualTheme, intensity = settings.neonGlassIntensity) {
        OneHandedSideRailControls(settings = settings, bounds = bounds, onUpdate = onUpdate)
    }
}

@Composable
private fun OneHandedSideRailControls(
    settings: AppSettings,
    bounds: SettingsLayoutBounds,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit
) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(settings.visualTheme)
    val oneHandedBounds = bounds.oneHandedBounds

    SettingsSwitchRow(
        title = strings.settings.sideRailTitle,
        subtitle = strings.settings.sideRailDesc,
        checked = settings.oneHandedSideRailEnabled,
        onCheckedChange = { en -> onUpdate { it.copy(oneHandedSideRailEnabled = en) } }
    )
    if (!settings.oneHandedSideRailEnabled) return

    val expandedChipDp = if (!settings.oneHandedSideRailCollapsed) {
        oneHandedBounds.effectiveSideRailWidthDp
    } else {
        DeckProportionConstraints.resolveOneHandedSideRailWidthDp(
            enabled = true,
            collapsed = false,
            screenWidthDp = bounds.screenWidthDp,
            splitterWidthDp = oneHandedBounds.expandedSplitterTotalDp,
            desiredWidthDp = settings.oneHandedSideRailWidthDp
        )
    }

    SettingsLabeledChipFlow(title = strings.settings.sideRailStateLabel) {
        FilterChip(
            selected = !settings.oneHandedSideRailCollapsed,
            onClick = { onUpdate { it.copy(oneHandedSideRailCollapsed = false) } },
            label = { Text("${strings.settings.sideRailExpandedPrefix}${expandedChipDp.roundToInt()}dp)") }
        )
        FilterChip(
            selected = settings.oneHandedSideRailCollapsed,
            onClick = { onUpdate { it.copy(oneHandedSideRailCollapsed = true) } },
            label = { Text(strings.settings.sideRailCollapsedLabel) }
        )
    }

    if (!settings.oneHandedSideRailCollapsed) {
        if (oneHandedBounds.isSideRailExpanded) {
            val minRailDp = DeckProportionConstraints.MIN_SIDE_RAIL_WIDTH_DP
            val maxRailDp = oneHandedBounds.maxSideRailWidthDp
            val upper = maxOf(maxRailDp, minRailDp + 1f)
            SettingsSliderControl(
                label = "${strings.settings.sideRailWidthLabel} " +
                    "${oneHandedBounds.effectiveSideRailWidthDp.roundToInt()} dp " +
                    "(Max ${maxRailDp.roundToInt()}dp${strings.settings.maxWidthCenterInvariantSuffix})",
                value = oneHandedBounds.effectiveSideRailWidthDp,
                valueRange = minRailDp..upper,
                enabled = maxRailDp > minRailDp + 0.25f,
                onValueChange = { v ->
                    onUpdate { cur ->
                        val curBounds = resolveOneHandedWidthMetrics(cur, bounds.screenWidthDp)
                        if (!curBounds.isSideRailExpanded) {
                            cur
                        } else {
                            cur.copy(
                                oneHandedSideRailWidthDp = v.coerceIn(minRailDp, curBounds.maxSideRailWidthDp)
                            )
                        }
                    }
                }
            )
        } else {
            Text(
                text = strings.settings.sideRailNarrowWarning,
                color = tokens.textMuted,
                fontSize = 11.sp
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ImeSettingsPage(
    settings: AppSettings,
    bounds: SettingsLayoutBounds,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit
) {
    val strings = LocalAppStrings.current
    val activeScenario = resolveActiveInputScenario(
        isDualScreenDeck = bounds.dualScreenActive,
        isPortraitLayout = bounds.isPortraitLayout,
        handMode = settings.handMode
    )
    val activeCanonicalScenario = canonicalScenarioForSettings(activeScenario)
    val otherScenarioKeys = listOf(
        DeckInputScenario.DUAL_SCREEN,
        DeckInputScenario.PORTRAIT,
        DeckInputScenario.LEFT_ONE_HANDED,
        DeckInputScenario.SPLIT
    ).filter { it != activeCanonicalScenario }

    KeyboardModeSelectorCard(settings = settings, onUpdate = onUpdate)

    if (settings.keyboardMode == KeyboardMode.INTEGRATED_DUOIME ||
        settings.keyboardMode == KeyboardMode.SYSTEM_IME
    ) {
        ShortcutBarQuickInputsCard(settings = settings, onUpdate = onUpdate)
    }

    if (settings.keyboardMode == KeyboardMode.INTEGRATED_DUOIME) {
        DuoImeSdkSettingsSection()
    }

    val classicExpanded = showClassicImeSettingsExpanded(
        settings = settings,
        dualScreenActive = bounds.dualScreenActive,
        isPortraitLayout = bounds.isPortraitLayout
    )
    if (classicExpanded) {
        ClassicImeSettingsBody(
            settings = settings,
            bounds = bounds,
            activeCanonicalScenario = activeCanonicalScenario,
            otherScenarioKeys = otherScenarioKeys,
            onUpdate = onUpdate
        )
    } else {
        SettingsCollapsibleCard(
            title = strings.settings.classicOnlyImeCollapsedTitle,
            subtitle = strings.settings.classicOnlyImeCollapsedSubtitle
        ) {
            ClassicImeSettingsBody(
                settings = settings,
                bounds = bounds,
                activeCanonicalScenario = activeCanonicalScenario,
                otherScenarioKeys = otherScenarioKeys,
                onUpdate = onUpdate
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClassicImeSettingsBody(
    settings: AppSettings,
    bounds: SettingsLayoutBounds,
    activeCanonicalScenario: DeckInputScenario,
    otherScenarioKeys: List<DeckInputScenario>,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit
) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(settings.visualTheme)
    val intensity = settings.neonGlassIntensity

    SettingsSectionCard(visualTheme = settings.visualTheme, intensity = intensity) {
        SettingsLabeledChipFlow(title = strings.settings.chineseSchemeLabel) {
            FilterChip(
                selected = settings.preferredChineseScheme == LiteSchemaMode.QUANPIN,
                onClick = { onUpdate { it.copy(preferredChineseScheme = LiteSchemaMode.QUANPIN) } },
                label = { Text(strings.settings.chineseSchemeQuanpin, fontSize = 12.sp) }
            )
            FilterChip(
                selected = settings.preferredChineseScheme == LiteSchemaMode.XIAOHE_SHUANGPIN,
                onClick = { onUpdate { it.copy(preferredChineseScheme = LiteSchemaMode.XIAOHE_SHUANGPIN) } },
                label = { Text(strings.settings.chineseSchemeXiaohe, fontSize = 12.sp) }
            )
        }
        SettingsLabeledChipFlow(title = strings.settings.chineseScriptLabel) {
            FilterChip(
                selected = settings.chineseVariant == ChineseVariant.SIMPLIFIED,
                onClick = { onUpdate { it.copy(chineseVariant = ChineseVariant.SIMPLIFIED) } },
                label = { Text(strings.settings.chineseScriptSimplified, fontSize = 12.sp) }
            )
            FilterChip(
                selected = settings.chineseVariant == ChineseVariant.TRADITIONAL,
                onClick = { onUpdate { it.copy(chineseVariant = ChineseVariant.TRADITIONAL) } },
                label = { Text(strings.settings.chineseScriptTraditional, fontSize = 12.sp) }
            )
        }
        Text(
            text = strings.settings.scenarioKeyboardTitle,
            color = tokens.textPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium
        )
        ScenarioImeRow(scenario = activeCanonicalScenario, settings = settings, onUpdate = onUpdate)
    }

    SettingsCollapsibleCard(
        title = strings.settings.settingsSectionOtherScenarioIme,
        subtitle = strings.settings.scenarioKeyboardDesc
    ) {
        otherScenarioKeys.forEach { scenario ->
            ScenarioImeRow(scenario = scenario, settings = settings, onUpdate = onUpdate)
        }
    }

    if (!bounds.dualScreenActive && !bounds.isPortraitLayout) {
        SettingsSectionCard(visualTheme = settings.visualTheme, intensity = intensity) {
            FloatingCandidateSettingsContent(settings = settings, onUpdate = onUpdate)
        }
    } else {
        SettingsCollapsibleCard(title = strings.settings.settingsSectionFloatingCandidateFolded) {
            FloatingCandidateSettingsContent(settings = settings, onUpdate = onUpdate)
        }
    }

    EnglishAssistSettingsCard(settings = settings, onUpdate = onUpdate)
}

private fun canonicalScenarioForSettings(scenario: DeckInputScenario): DeckInputScenario =
    if (scenario == DeckInputScenario.RIGHT_ONE_HANDED) DeckInputScenario.LEFT_ONE_HANDED else scenario

@Composable
private fun ScenarioImeRow(
    scenario: DeckInputScenario,
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit
) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(settings.visualTheme)
    when (scenario) {
        DeckInputScenario.SPLIT -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.settings.scenarioSplitRowLabel,
                    color = tokens.textSecondary,
                    fontSize = 12.sp
                )
                Text(
                    text = strings.settings.scenarioSplitFixedNote,
                    color = tokens.textMuted,
                    fontSize = 11.sp
                )
            }
        }
        DeckInputScenario.LEFT_ONE_HANDED,
        DeckInputScenario.RIGHT_ONE_HANDED -> {
            ScenarioT9ToggleRow(
                rowLabel = strings.settings.scenarioOneHandedRowLabel,
                t9Selected = settings.isT9EnabledForScenario(DeckInputScenario.LEFT_ONE_HANDED),
                onSelectT9 = { t9 ->
                    onUpdate { it.withT9EnabledForScenario(DeckInputScenario.LEFT_ONE_HANDED, t9) }
                }
            )
        }
        DeckInputScenario.PORTRAIT -> {
            ScenarioT9ToggleRow(
                rowLabel = strings.settings.scenarioPortraitRowLabel,
                t9Selected = settings.isT9EnabledForScenario(DeckInputScenario.PORTRAIT),
                onSelectT9 = { t9 ->
                    onUpdate { it.withT9EnabledForScenario(DeckInputScenario.PORTRAIT, t9) }
                }
            )
        }
        DeckInputScenario.DUAL_SCREEN -> {
            ScenarioT9ToggleRow(
                rowLabel = strings.settings.scenarioDualScreenRowLabel,
                t9Selected = settings.isT9EnabledForScenario(DeckInputScenario.DUAL_SCREEN),
                onSelectT9 = { t9 ->
                    onUpdate { it.withT9EnabledForScenario(DeckInputScenario.DUAL_SCREEN, t9) }
                }
            )
        }
    }
}

@Composable
private fun FloatingCandidateSettingsContent(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(settings.visualTheme)
    SettingsSwitchRow(
        title = strings.settings.cursorFollowTitle,
        subtitle = strings.settings.cursorFollowDesc,
        checked = settings.candidateCursorFollow,
        onCheckedChange = { en -> onUpdate { it.copy(candidateCursorFollow = en) } }
    )
    SettingsSwitchRow(
        title = strings.settings.cloudBubbleTitle,
        subtitle = strings.settings.cloudBubbleDesc,
        checked = settings.thumbCandidateStripEnabled,
        onCheckedChange = { en -> onUpdate { it.copy(thumbCandidateStripEnabled = en) } }
    )
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = strings.settings.floatingOverlayTitle,
            color = tokens.textPrimary,
            fontSize = 13.sp,
            modifier = Modifier.align(Alignment.CenterVertically)
        )
        OutlinedButton(
            onClick = {
                onUpdate {
                    it.copy(
                        candidateCursorFollow = true,
                        candidateOverlayNormX = 0.50f,
                        candidateOverlayNormY = 0.80f
                    )
                }
            }
        ) {
            Text(strings.settings.resetFloatingPosition, fontSize = 11.sp)
        }
    }
}

@Composable
private fun EnglishAssistSettingsCard(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(settings.visualTheme)
    SettingsSectionCard(visualTheme = settings.visualTheme, intensity = settings.neonGlassIntensity) {
        Text(
            text = strings.settings.englishBubbleSectionTitle,
            color = tokens.primaryAccent,
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current,
            fontSize = 12.sp
        )
        SettingsSwitchRow(
            title = strings.settings.englishBubbleTitle,
            subtitle = strings.settings.englishBubbleDesc,
            checked = settings.englishKeyBubbleEnabled,
            onCheckedChange = { en -> onUpdate { it.copy(englishKeyBubbleEnabled = en) } }
        )
        SettingsSwitchRow(
            title = strings.settings.englishAutocorrectTitle,
            subtitle = strings.settings.englishAutocorrectDesc,
            checked = settings.englishAutocorrectEnabled,
            onCheckedChange = { en -> onUpdate { it.copy(englishAutocorrectEnabled = en) } }
        )
        Text(
            text = strings.settings.englishGuardrailNote,
            color = tokens.textMuted,
            fontSize = 11.sp,
            lineHeight = 15.sp
        )
    }
}

@Composable
private fun ScenarioT9ToggleRow(rowLabel: String, t9Selected: Boolean, onSelectT9: (Boolean) -> Unit) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = rowLabel,
            color = tokens.textPrimary,
            fontSize = 12.sp,
            modifier = Modifier.weight(1f)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(
                selected = !t9Selected,
                onClick = { onSelectT9(false) },
                label = { Text(strings.settings.scenarioModeQwerty, fontSize = 11.sp) }
            )
            FilterChip(
                selected = t9Selected,
                onClick = { onSelectT9(true) },
                label = { Text(strings.settings.scenarioModeT9, fontSize = 11.sp) }
            )
        }
    }
}

private fun applySymmetricDeckWidths(cur: AppSettings, symmetric: Boolean, screenWidthDp: Float): AppSettings {
    val splitW = if (cur.layoutUnlocked) 24f else 2f
    val (curL, curR) = DeckProportionConstraints.resolveEffectiveWidths(
        leftWidthDp = cur.leftDeckWidthDp,
        rightWidthDp = cur.rightDeckWidthDp,
        symmetric = symmetric,
        screenWidthDp = screenWidthDp,
        splitterTotalWidthDp = splitW
    )
    return cur.copy(
        symmetricDeckWidths = symmetric,
        leftDeckWidthDp = curL,
        rightDeckWidthDp = curR
    )
}

private fun applyLeftDeckWidth(cur: AppSettings, value: Float, screenWidthDp: Float): AppSettings {
    val splitW = if (cur.layoutUnlocked) 24f else 2f
    val (_, curR) = DeckProportionConstraints.resolveEffectiveWidths(
        leftWidthDp = cur.leftDeckWidthDp,
        rightWidthDp = cur.rightDeckWidthDp,
        symmetric = cur.symmetricDeckWidths,
        screenWidthDp = screenWidthDp,
        splitterTotalWidthDp = splitW
    )
    val maxL = DeckProportionConstraints.maxLeftDeckWidthDp(
        screenWidthDp = screenWidthDp,
        currentRightWidthDp = curR,
        symmetric = cur.symmetricDeckWidths,
        splitterTotalWidthDp = splitW
    )
    val clampedL = value.coerceIn(DeckProportionConstraints.MIN_DECK_WIDTH_DP, maxL)
    return cur.copy(
        leftDeckWidthDp = clampedL,
        rightDeckWidthDp = if (cur.symmetricDeckWidths) clampedL else curR
    )
}

private fun applyRightDeckWidth(cur: AppSettings, value: Float, screenWidthDp: Float): AppSettings {
    val splitW = if (cur.layoutUnlocked) 24f else 2f
    val (curL, _) = DeckProportionConstraints.resolveEffectiveWidths(
        leftWidthDp = cur.leftDeckWidthDp,
        rightWidthDp = cur.rightDeckWidthDp,
        symmetric = false,
        screenWidthDp = screenWidthDp,
        splitterTotalWidthDp = splitW
    )
    val maxR = DeckProportionConstraints.maxRightDeckWidthDp(
        screenWidthDp = screenWidthDp,
        currentLeftWidthDp = curL,
        symmetric = false,
        splitterTotalWidthDp = splitW
    )
    val clampedR = value.coerceIn(DeckProportionConstraints.MIN_DECK_WIDTH_DP, maxR)
    return cur.copy(
        leftDeckWidthDp = curL,
        rightDeckWidthDp = clampedR
    )
}

@Composable
private fun DualScreenAndGamepadCollapsibleCard(
    settings: AppSettings,
    showDualScreenPrefs: Boolean,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit
) {
    val strings = LocalAppStrings.current
    SettingsCollapsibleCard(title = strings.settings.settingsSectionDualScreenAndGamepad) {
        if (showDualScreenPrefs) {
            DualScreenConfigFlows(settings = settings, includeRowHeight = true, onUpdate = onUpdate)
        }
        GamepadShortcutsSwitchRow(settings = settings, onUpdate = onUpdate)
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
    SettingsSwitchRow(
        title = strings.settings.gamepadShortcutsTitle,
        subtitle = strings.settings.gamepadShortcutsDesc,
        checked = settings.gamepadTerminalShortcutsEnabled,
        onCheckedChange = { enabled ->
            onUpdate { it.copy(gamepadTerminalShortcutsEnabled = enabled) }
        }
    )
    if (settings.gamepadTerminalShortcutsEnabled) {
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
