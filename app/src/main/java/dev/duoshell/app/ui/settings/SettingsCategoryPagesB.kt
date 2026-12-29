/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:OptIn(ExperimentalLayoutApi::class)

package dev.duoshell.app.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.feedback.BandInstrumentConfig
import dev.duoshell.app.feedback.KeyFeedbackController
import dev.duoshell.app.feedback.KeyInstrumentZone
import dev.duoshell.app.feedback.KeySoundStyle
import dev.duoshell.app.feedback.LocalKeyFeedbackController
import dev.duoshell.app.feedback.sanitizeBandZoneInstrument
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.BackgroundPowerMode
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.settings.DeckInputScenario
import dev.duoshell.app.settings.LONG_KEEP_ALIVE_OPTIONS_MINUTES
import dev.duoshell.app.settings.THEATER_ROTATION_INTERVAL_OPTIONS
import dev.duoshell.app.settings.TheaterMatchup
import dev.duoshell.app.settings.TheaterRotationMode
import dev.duoshell.app.settings.resolveActiveInputScenario
import dev.duoshell.app.ssh.AntigravityMicBridge
import dev.duoshell.app.ui.components.LocalTheaterSignalBus
import dev.duoshell.app.ui.components.resolveSettingsHighlightedMatchup
import dev.duoshell.app.ui.components.resolveSettingsRotationSelection
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.selectDualScreenBayModuleSettings
import dev.duoshell.app.ui.selectPortraitBayModuleSettings
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val BAND_ZONE_STYLE_OPTIONS: List<KeySoundStyle> = KeySoundStyle.entries.filter { !it.isBandMode }
private const val HAPTIC_ANCHOR_WHISPER = 5
private const val HAPTIC_ANCHOR_NIGHT = 15

@Composable
internal fun AudioGesturesSettingsPage(
    settings: AppSettings,
    bounds: SettingsLayoutBounds,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit
) {
    val strings = LocalAppStrings.current
    val intensity = settings.neonGlassIntensity
    val classicExpanded = showClassicImeSettingsExpanded(
        settings = settings,
        dualScreenActive = bounds.dualScreenActive,
        isPortraitLayout = bounds.isPortraitLayout
    )

    SettingsSectionCard(visualTheme = settings.visualTheme, intensity = intensity) {
        SettingsSwitchRow(
            title = strings.settings.keySoundToggleTitle,
            checked = settings.soundEnabled,
            onCheckedChange = { en -> onUpdate { it.copy(soundEnabled = en) } }
        )
        if (settings.soundEnabled) {
            SettingsSliderControl(
                label = "${strings.settings.keySoundVolumeLabel} ${(settings.soundVolume * 100).toInt()}%",
                value = settings.soundVolume,
                valueRange = 0.05f..1.0f,
                onValueChange = { v -> onUpdate { it.copy(soundVolume = v) } }
            )
            KeySoundStyleSelector(settings = settings, onUpdate = onUpdate)
        }
    }

    SettingsSectionCard(visualTheme = settings.visualTheme, intensity = intensity) {
        val feedbackController = LocalKeyFeedbackController.current
        val effectiveHapticStrength = if (!settings.hapticEnabled) {
            0
        } else {
            settings.hapticStrength.coerceIn(0, AppSettings.MAX_HAPTIC_STRENGTH)
        }
        val activeSummary = if (effectiveHapticStrength == 0) {
            strings.settings.hapticLevelOff
        } else {
            "${strings.hapticStrengthBandLabel(effectiveHapticStrength)} · $effectiveHapticStrength%"
        }
        val hapticAnchors = listOf(
            SteplessSliderAnchor(0, strings.settings.hapticLevelOff),
            SteplessSliderAnchor(HAPTIC_ANCHOR_WHISPER, strings.settings.hapticLevelWhisper),
            SteplessSliderAnchor(HAPTIC_ANCHOR_NIGHT, strings.settings.hapticLevelNight),
            SteplessSliderAnchor(AppSettings.DEFAULT_HAPTIC_STRENGTH, strings.settings.hapticLevelMedium),
            SteplessSliderAnchor(AppSettings.MAX_HAPTIC_STRENGTH, strings.settings.hapticLevelStrong)
        )
        SettingsSteplessSliderControl(
            title = strings.settings.hapticToggleTitle,
            activeLabel = activeSummary,
            value = effectiveHapticStrength,
            anchors = hapticAnchors,
            onChange = { nextStrength, shouldPreview ->
                val clean = nextStrength.coerceIn(0, AppSettings.MAX_HAPTIC_STRENGTH)
                val nextEnabled = clean > 0
                if (clean != effectiveHapticStrength || settings.hapticEnabled != nextEnabled) {
                    onUpdate { it.copy(hapticStrength = clean, hapticEnabled = nextEnabled) }
                }
                if (shouldPreview && clean > 0) {
                    feedbackController?.previewHapticStrength(clean)
                }
            }
        )
        if (classicExpanded) {
            ClassicDeckGestureSwitches(settings = settings, onUpdate = onUpdate)
        }
    }

    SettingsSectionCard(visualTheme = settings.visualTheme, intensity = intensity) {
        SettingsSwitchRow(
            title = strings.settings.remoteMicForwardingTitle,
            subtitle = strings.settings.remoteMicForwardingDesc,
            checked = settings.remoteMicForwardingEnabled,
            onCheckedChange = { en ->
                onUpdate { it.copy(remoteMicForwardingEnabled = en) }
                if (en) {
                    AntigravityMicBridge.onPermissionRequired?.invoke()
                }
            }
        )
        if (settings.remoteMicForwardingEnabled) {
            SettingsSwitchRow(
                title = strings.settings.remoteMicAutoExportTitle,
                subtitle = strings.settings.remoteMicAutoExportDesc,
                checked = settings.remoteMicAutoExportEnv,
                onCheckedChange = { en -> onUpdate { it.copy(remoteMicAutoExportEnv = en) } }
            )
        }
    }

    if (!classicExpanded) {
        SettingsCollapsibleCard(
            title = strings.settings.classicOnlyGesturesCollapsedTitle,
            subtitle = strings.settings.classicOnlyGesturesCollapsedSubtitle
        ) {
            ClassicDeckGestureSwitches(settings = settings, onUpdate = onUpdate)
        }
    }
}

@Composable
private fun ClassicDeckGestureSwitches(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val strings = LocalAppStrings.current
    SettingsSwitchRow(
        title = strings.settings.flickGestureTitle,
        subtitle = strings.settings.flickGestureDesc,
        checked = settings.swipeUpEnabled,
        onCheckedChange = { en -> onUpdate { it.copy(swipeUpEnabled = en) } }
    )
    if (settings.swipeUpEnabled) {
        SettingsSwitchRow(
            title = strings.settings.invertFlickTitle,
            subtitle = strings.settings.invertFlickDesc,
            checked = settings.invertFlickDirection,
            onCheckedChange = { inv -> onUpdate { it.copy(invertFlickDirection = inv) } }
        )
        SettingsSwitchRow(
            title = strings.settings.chineseSwipeDownEnglishTitle,
            subtitle = strings.settings.chineseSwipeDownEnglishDesc,
            checked = settings.chineseQwertySwipeDownEnglish,
            onCheckedChange = { en -> onUpdate { it.copy(chineseQwertySwipeDownEnglish = en) } }
        )
    }
    SettingsSwitchRow(
        title = strings.settings.spacebarScrubTitle,
        checked = settings.spacebarCursorScrubEnabled,
        onCheckedChange = { en -> onUpdate { it.copy(spacebarCursorScrubEnabled = en) } }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeySoundStyleSelector(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val strings = LocalAppStrings.current
    val feedbackController = LocalKeyFeedbackController.current
    val tokens = themeSurfaceTokens(settings.visualTheme)
    val scope = rememberCoroutineScope()
    val bandConfig = settings.resolveBandInstrumentConfig()
    var previewStep by remember { mutableIntStateOf(0) }
    var arpeggioJob by remember { mutableStateOf<Job?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = strings.settings.keySoundStyleTitle,
                color = tokens.textSecondary,
                fontSize = 12.sp
            )
            if (settings.soundStyle.isMusical && feedbackController != null) {
                OutlinedButton(
                    onClick = {
                        arpeggioJob?.cancel()
                        arpeggioJob = launchSoundPreviewArpeggio(
                            scope = scope,
                            controller = feedbackController,
                            style = settings.soundStyle,
                            volume = settings.soundVolume,
                            bandConfig = bandConfig
                        )
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier.height(28.dp)
                ) {
                    val previewLabel = if (settings.soundStyle.isBandMode) {
                        strings.settings.previewBandEnsemble
                    } else {
                        strings.settings.previewArpeggio
                    }
                    Text(previewLabel, fontSize = 11.sp)
                }
            }
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            for (style in KeySoundStyle.entries) {
                FilterChip(
                    selected = settings.soundStyle == style,
                    onClick = {
                        arpeggioJob?.cancel()
                        val step = previewStep
                        previewStep += 1
                        onUpdate { it.copy(soundStyle = style) }
                        feedbackController?.playPreview(
                            style = style,
                            volume = settings.soundVolume,
                            bandConfig = bandConfig,
                            previewStep = step
                        )
                    },
                    label = { Text(strings.keySoundStyleLabel(style), fontSize = 12.sp) }
                )
            }
        }
        if (settings.soundStyle.isBandMode) {
            BandInstrumentZoneSection(
                settings = settings,
                feedbackController = feedbackController,
                onUpdate = onUpdate
            )
        }
    }
}

private fun launchSoundPreviewArpeggio(
    scope: CoroutineScope,
    controller: KeyFeedbackController,
    style: KeySoundStyle,
    volume: Float,
    bandConfig: BandInstrumentConfig
): Job = scope.launch {
    repeat(4) { step ->
        controller.playPreview(
            style = style,
            volume = volume,
            bandConfig = bandConfig,
            previewStep = step
        )
        if (step < 3) delay(125L)
    }
}

@Composable
private fun BandInstrumentZoneSection(
    settings: AppSettings,
    feedbackController: KeyFeedbackController?,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit
) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(settings.visualTheme)
    val bandConfig = settings.resolveBandInstrumentConfig()
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = tokens.cardBg.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, tokens.border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = strings.settings.bandZoneHeader,
                color = tokens.textSecondary,
                fontSize = 11.sp
            )
            for (zone in KeyInstrumentZone.entries) {
                BandZoneInstrumentGroup(
                    zone = zone,
                    selectedStyle = bandConfig.styleFor(zone),
                    soundVolume = settings.soundVolume,
                    feedbackController = feedbackController,
                    onSelectStyle = { chosen ->
                        val sanitized = sanitizeBandZoneInstrument(chosen, bandConfig.styleFor(zone))
                        onUpdate { cur -> updateBandZoneSetting(cur, zone, sanitized) }
                    }
                )
            }
        }
    }
}

private fun updateBandZoneSetting(current: AppSettings, zone: KeyInstrumentZone, style: KeySoundStyle): AppSettings =
    when (zone) {
        KeyInstrumentZone.LETTER -> current.copy(bandLetterInstrument = style)
        KeyInstrumentZone.NUMBER -> current.copy(bandNumberInstrument = style)
        KeyInstrumentZone.SYMBOL -> current.copy(bandSymbolInstrument = style)
        KeyInstrumentZone.FUNCTION -> current.copy(bandFunctionInstrument = style)
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BandZoneInstrumentGroup(
    zone: KeyInstrumentZone,
    selectedStyle: KeySoundStyle,
    soundVolume: Float,
    feedbackController: KeyFeedbackController?,
    onSelectStyle: (KeySoundStyle) -> Unit
) {
    var zonePreviewStep by remember(zone) { mutableIntStateOf(0) }
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = strings.keyInstrumentZoneLabel(zone),
            color = tokens.textPrimary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            for (option in BAND_ZONE_STYLE_OPTIONS) {
                FilterChip(
                    selected = selectedStyle == option,
                    onClick = {
                        val step = zonePreviewStep
                        zonePreviewStep += 1
                        onSelectStyle(option)
                        feedbackController?.playPreview(
                            style = option,
                            volume = soundVolume,
                            previewStep = step
                        )
                    },
                    label = { Text(strings.keySoundStyleLabel(option), fontSize = 11.sp) }
                )
            }
        }
    }
}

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
    val otherGroups = BoardSettingsGroup.entries.filter { it != activeGroup }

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

@Composable
private fun BoardModuleGroupFlows(
    group: BoardSettingsGroup,
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit
) {
    val strings = LocalAppStrings.current
    when (group) {
        BoardSettingsGroup.DUAL_SCREEN -> {
            DeckBayModuleChipFlow(
                title = strings.settings.dualScreenBoardModuleLabel,
                selected = settings.dualScreenBayModule,
                allowNone = false,
                onSelect = { mod -> onUpdate { selectDualScreenBayModuleSettings(it, mod) } }
            )
        }
        BoardSettingsGroup.PORTRAIT -> {
            DeckBayModuleChipFlow(
                title = strings.settings.portraitBoardModuleLabel,
                selected = settings.portraitBayModule,
                allowNone = false,
                onSelect = { mod -> onUpdate { selectPortraitBayModuleSettings(it, mod) } }
            )
        }
        BoardSettingsGroup.LANDSCAPE_SINGLE -> {
            DeckBayModuleChipFlow(
                title = strings.settings.primaryBayLabel,
                selected = settings.primaryBayModule,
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
    onSelect: (DeckBayModule) -> Unit
) {
    val strings = LocalAppStrings.current
    val modules = if (allowNone) {
        DeckBayModule.entries
    } else {
        DeckBayModule.entries.filter { it != DeckBayModule.NONE }
    }
    SettingsLabeledChipFlow(title = title) {
        modules.forEach { module ->
            FilterChip(
                selected = selected == module,
                onClick = { onSelect(module) },
                label = { Text(strings.deckBayModuleSettingsLabel(module), fontSize = 12.sp) }
            )
        }
    }
}

@Composable
private fun TheaterBaySettingsSection(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val strings = LocalAppStrings.current
    val signalBus = LocalTheaterSignalBus.current
    val liveDisplayed = signalBus?.displayedMatchup?.collectAsState()?.value
    val highlightedMatchup = resolveSettingsHighlightedMatchup(settings, liveDisplayed)

    SettingsLabeledChipFlow(title = strings.settings.theaterMatchupLabel) {
        TheaterMatchup.entries.forEach { matchup ->
            FilterChip(
                selected = highlightedMatchup == matchup,
                onClick = {
                    signalBus?.notifyManualMatchupSelected()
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
