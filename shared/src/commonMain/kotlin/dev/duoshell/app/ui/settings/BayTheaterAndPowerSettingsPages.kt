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
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.duoshell.app.platform.LocalPlatformCapabilities
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.BackgroundPowerMode
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.settings.DeckInputScenario
import dev.duoshell.app.settings.LONG_KEEP_ALIVE_OPTIONS_MINUTES
import dev.duoshell.app.settings.THEATER_ROTATION_INTERVAL_OPTIONS
import dev.duoshell.app.settings.TheaterMatchup
import dev.duoshell.app.settings.TheaterRotationMode
import dev.duoshell.app.settings.resolveActiveInputScenario
import dev.duoshell.app.ui.components.LocalTheaterDisplaySignalPort
import dev.duoshell.app.ui.components.resolveSettingsHighlightedMatchup
import dev.duoshell.app.ui.components.resolveSettingsRotationSelection
import dev.duoshell.app.ui.components.resolveSupportedBayModule
import dev.duoshell.app.ui.components.supportedDeckBayModules
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.selectDualScreenBayModuleSettings
import dev.duoshell.app.ui.selectPortraitBayModuleSettings
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.themeSurfaceTokens

private enum class BoardSettingsGroup {
    DUAL_SCREEN,
    PORTRAIT,
    LANDSCAPE_SINGLE
}

@Composable
internal fun ModuleBayTheaterSettingsPage(
    settings: AppSettings,
    bounds: SettingsLayoutBounds,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit
) {
    val strings = LocalAppStrings.current
    val capabilities = LocalPlatformCapabilities.current
    val tokens = themeSurfaceTokens(settings.visualTheme)
    val activeScenario = resolveActiveInputScenario(
        isDualScreenDeck = bounds.dualScreenActive,
        isPortraitLayout = bounds.isPortraitLayout,
        handMode = settings.handMode
    )
    val activeGroup = when (activeScenario) {
        DeckInputScenario.DUAL_SCREEN -> BoardSettingsGroup.DUAL_SCREEN
        DeckInputScenario.PORTRAIT -> BoardSettingsGroup.PORTRAIT
        else -> BoardSettingsGroup.LANDSCAPE_SINGLE
    }
    val otherGroups = BoardSettingsGroup.entries.filter {
        it != activeGroup && (capabilities.supportsSecondaryDisplay || it != BoardSettingsGroup.DUAL_SCREEN)
    }

    SettingsSectionCard(visualTheme = settings.visualTheme, intensity = settings.neonGlassIntensity) {
        Text(
            text = strings.settings.upperBayTitle,
            color = tokens.primaryAccent,
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current,
            fontSize = 12.sp
        )
        Text(
            text = strings.settings.upperBayDesc,
            color = tokens.textMuted,
            fontSize = 11.sp,
            lineHeight = 15.sp
        )
        BoardModuleGroupFlows(group = activeGroup, settings = settings, onUpdate = onUpdate)
    }

    SettingsCollapsibleCard(title = strings.settings.settingsSectionOtherScenarioBoards) {
        otherGroups.forEach { group ->
            BoardModuleGroupFlows(group = group, settings = settings, onUpdate = onUpdate)
        }
    }

    if (DeckBayModule.THEATER in capabilities.supportedBayModules) {
        SettingsSectionCard(visualTheme = settings.visualTheme, intensity = settings.neonGlassIntensity) {
            Text(
                text = strings.settings.settingsSectionTheater,
                color = tokens.primaryAccent,
                fontWeight = FontWeight.Bold,
                fontFamily = LocalCyberMonoFont.current,
                fontSize = 12.sp
            )
            TheaterBaySettingsSection(settings = settings, onUpdate = onUpdate)
        }
    }
}

@Composable
private fun BoardModuleGroupFlows(
    group: BoardSettingsGroup,
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit
) {
    val strings = LocalAppStrings.current
    when (group) {
        BoardSettingsGroup.DUAL_SCREEN -> DeckBayModuleChipFlow(
            title = strings.settings.dualScreenBoardModuleLabel,
            selected = settings.dualScreenBayModule,
            allowNone = false,
            fallback = DeckBayModule.WHITEBOARD,
            onSelect = { mod -> onUpdate { selectDualScreenBayModuleSettings(it, mod) } }
        )
        BoardSettingsGroup.PORTRAIT -> DeckBayModuleChipFlow(
            title = strings.settings.portraitBoardModuleLabel,
            selected = settings.portraitBayModule,
            allowNone = false,
            fallback = DeckBayModule.WHITEBOARD,
            onSelect = { mod -> onUpdate { selectPortraitBayModuleSettings(it, mod) } }
        )
        BoardSettingsGroup.LANDSCAPE_SINGLE -> {
            DeckBayModuleChipFlow(
                title = strings.settings.primaryBayLabel,
                selected = settings.primaryBayModule,
                fallback = DeckBayModule.WHITEBOARD,
                onSelect = { mod ->
                    onUpdate {
                        it.copy(
                            primaryBayModule = mod,
                            trackpadEnabled = mod != DeckBayModule.NONE,
                            deckBayMigrated = true
                        )
                    }
                }
            )
            DeckBayModuleChipFlow(
                title = strings.settings.leftSplitBayLabel,
                selected = settings.effectiveLeftSplitBayModule(),
                fallback = DeckBayModule.QUICK_SHELF,
                onSelect = { mod ->
                    onUpdate {
                        it.copy(
                            leftSplitBayModule = mod,
                            streamlinedDualBayEnabled = mod != DeckBayModule.NONE,
                            deckBayMigrated = true,
                            telemetryDefaultApplied = true
                        )
                    }
                }
            )
        }
    }
}

@Composable
private fun DeckBayModuleChipFlow(
    title: String,
    selected: DeckBayModule,
    allowNone: Boolean = true,
    fallback: DeckBayModule = DeckBayModule.TRACKPAD,
    onSelect: (DeckBayModule) -> Unit
) {
    val strings = LocalAppStrings.current
    val capabilities = LocalPlatformCapabilities.current
    val modules = supportedDeckBayModules(capabilities, allowNone)
    val effectiveSelected = resolveSupportedBayModule(selected, capabilities, allowNone, fallback)
    SettingsLabeledChipFlow(title = title) {
        modules.forEach { module ->
            FilterChip(
                selected = effectiveSelected == module,
                onClick = { onSelect(module) },
                label = { Text(strings.deckBayModuleSettingsLabel(module), fontSize = 12.sp) }
            )
        }
    }
}

@Composable
private fun TheaterBaySettingsSection(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val strings = LocalAppStrings.current
    val signalPort = LocalTheaterDisplaySignalPort.current
    val liveDisplayed = signalPort?.displayedMatchup?.collectAsState()?.value
    val highlightedMatchup = resolveSettingsHighlightedMatchup(settings, liveDisplayed)

    SettingsLabeledChipFlow(title = strings.settings.theaterMatchupLabel) {
        TheaterMatchup.entries.forEach { matchup ->
            FilterChip(
                selected = highlightedMatchup == matchup,
                onClick = {
                    signalPort?.notifyManualMatchupSelected()
                    onUpdate { it.copy(theaterMatchup = matchup) }
                },
                label = { Text(strings.theaterMatchupLabel(matchup), fontSize = 12.sp) }
            )
        }
    }
    SettingsLabeledChipFlow(title = strings.settings.theaterRotationLabel) {
        TheaterRotationMode.entries.forEach { mode ->
            FilterChip(
                selected = settings.theaterRotationMode == mode,
                onClick = {
                    onUpdate { current ->
                        resolveSettingsRotationSelection(current, mode, liveDisplayed)
                    }
                },
                label = { Text(strings.theaterRotationModeSettingsLabel(mode), fontSize = 12.sp) }
            )
        }
    }
    if (settings.theaterRotationMode != TheaterRotationMode.OFF) {
        val intervalOptions = if (settings.theaterRotationSeconds in THEATER_ROTATION_INTERVAL_OPTIONS) {
            THEATER_ROTATION_INTERVAL_OPTIONS
        } else {
            (THEATER_ROTATION_INTERVAL_OPTIONS + settings.theaterRotationSeconds).distinct().sorted()
        }
        SettingsLabeledChipFlow(title = strings.settings.theaterRotationIntervalLabel) {
            intervalOptions.forEach { sec ->
                FilterChip(
                    selected = settings.theaterRotationSeconds == sec,
                    onClick = { onUpdate { it.copy(theaterRotationSeconds = sec) } },
                    label = { Text(strings.formatRotationIntervalSeconds(sec), fontSize = 12.sp) }
                )
            }
        }
    }
}

@Composable
internal fun BackgroundPowerSettingsPage(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(settings.visualTheme)
    SettingsSectionCard(visualTheme = settings.visualTheme, intensity = settings.neonGlassIntensity) {
        Text(
            text = strings.settings.powerSectionTitle,
            color = tokens.primaryAccent,
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current,
            fontSize = 12.sp
        )
        Text(
            text = strings.settings.powerSectionDesc,
            color = tokens.textMuted,
            fontSize = 11.sp,
            lineHeight = 15.sp
        )
        SettingsLabeledChipFlow(title = "") {
            BackgroundPowerMode.entries.forEach { mode ->
                FilterChip(
                    selected = settings.backgroundPowerMode == mode,
                    onClick = { onUpdate { it.copy(backgroundPowerMode = mode) } },
                    label = { Text(strings.backgroundPowerModeLabel(mode), fontSize = 12.sp) }
                )
            }
        }
        Text(
            text = strings.backgroundPowerModeDescription(settings.backgroundPowerMode),
            color = tokens.textSecondary,
            fontSize = 11.sp,
            lineHeight = 16.sp
        )
        if (settings.backgroundPowerMode == BackgroundPowerMode.LONG_KEEPALIVE) {
            SettingsLabeledChipFlow(title = strings.settings.longKeepAliveCapLabel) {
                LONG_KEEP_ALIVE_OPTIONS_MINUTES.forEach { minutes ->
                    FilterChip(
                        selected = settings.longKeepAliveMinutes == minutes,
                        onClick = { onUpdate { it.copy(longKeepAliveMinutes = minutes) } },
                        label = { Text(strings.formatLongKeepAliveMinutes(minutes), fontSize = 12.sp) }
                    )
                }
            }
        }
    }
}
