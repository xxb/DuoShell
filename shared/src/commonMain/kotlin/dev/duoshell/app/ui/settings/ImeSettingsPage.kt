/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:OptIn(ExperimentalLayoutApi::class)
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoime.core.model.ChineseVariant
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.platform.LocalPlatformCapabilities
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckInputScenario
import dev.duoshell.app.settings.KeyboardMode
import dev.duoshell.app.settings.resolveActiveInputScenario
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.themeSurfaceTokens

@Composable
internal fun ImeSettingsPage(
    settings: AppSettings,
    bounds: SettingsLayoutBounds,
    platformHooks: SettingsPlatformHooks,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit
) {
    val strings = LocalAppStrings.current
    val capabilities = LocalPlatformCapabilities.current
    val activeScenario = resolveActiveInputScenario(
        isDualScreenDeck = bounds.dualScreenActive,
        isPortraitLayout = bounds.isPortraitLayout,
        handMode = settings.handMode
    )
    val activeCanonicalScenario = canonicalScenarioForSettings(activeScenario)
    val otherScenarioKeys = buildList {
        if (capabilities.supportsSecondaryDisplay) add(DeckInputScenario.DUAL_SCREEN)
        add(DeckInputScenario.PORTRAIT)
        add(DeckInputScenario.LEFT_ONE_HANDED)
        add(DeckInputScenario.SPLIT)
    }.filter { it != activeCanonicalScenario }

    KeyboardModeSelectorCard(settings = settings, onUpdate = onUpdate)

    if (settings.keyboardMode == KeyboardMode.INTEGRATED_DUOIME ||
        settings.keyboardMode == KeyboardMode.SYSTEM_IME
    ) {
        ShortcutBarQuickInputsCard(settings = settings, onUpdate = onUpdate)
    }

    if (settings.keyboardMode == KeyboardMode.INTEGRATED_DUOIME) {
        platformHooks.integratedDuoImeSection?.invoke()
    }

    val classicExpanded = showClassicImeSettingsExpanded(
        settings = settings,
        dualScreenActive = bounds.dualScreenActive,
        isPortraitLayout = bounds.isPortraitLayout
    )
    if (classicExpanded) {
        ClassicImeSettingsBody(settings, bounds, activeCanonicalScenario, otherScenarioKeys, onUpdate)
    } else {
        SettingsCollapsibleCard(
            title = strings.settings.classicOnlyImeCollapsedTitle,
            subtitle = strings.settings.classicOnlyImeCollapsedSubtitle
        ) {
            ClassicImeSettingsBody(settings, bounds, activeCanonicalScenario, otherScenarioKeys, onUpdate)
        }
    }
}

@Composable
private fun KeyboardModeSelectorCard(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val strings = LocalAppStrings.current
    val capabilities = LocalPlatformCapabilities.current
    val tokens = themeSurfaceTokens(settings.visualTheme)
    val availableModes = KeyboardMode.entries.filter { mode ->
        when (mode) {
            KeyboardMode.INTEGRATED_DUOIME -> true
            KeyboardMode.CLASSIC -> capabilities.supportsClassicKeyboardMode
            KeyboardMode.SYSTEM_IME -> capabilities.supportsSystemImeBar
        }
    }
    SettingsSectionCard(visualTheme = settings.visualTheme, intensity = settings.neonGlassIntensity) {
        SettingsLabeledChipFlow(
            title = strings.systemIme.keyboardModeSectionTitle,
            subtitle = strings.systemIme.keyboardModeSectionDesc
        ) {
            availableModes.forEach { mode ->
                FilterChip(
                    selected = settings.keyboardMode == mode,
                    onClick = { onUpdate { it.copy(keyboardMode = mode) } },
                    label = { Text(strings.keyboardModeLabel(mode), fontSize = 12.sp) }
                )
            }
        }
        Text(
            text = strings.keyboardModeDescription(settings.keyboardMode),
            color = tokens.textSecondary,
            fontSize = 11.sp,
            lineHeight = 15.sp
        )
        Text(
            text = strings.systemIme.keyboardModeSplitInvariantNote,
            color = tokens.textMuted,
            fontSize = 11.sp,
            lineHeight = 15.sp
        )
    }
}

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
        DeckInputScenario.SPLIT -> Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = strings.settings.scenarioSplitRowLabel, color = tokens.textSecondary, fontSize = 12.sp)
            Text(text = strings.settings.scenarioSplitFixedNote, color = tokens.textMuted, fontSize = 11.sp)
        }
        DeckInputScenario.LEFT_ONE_HANDED,
        DeckInputScenario.RIGHT_ONE_HANDED -> ScenarioT9ToggleRow(
            rowLabel = strings.settings.scenarioOneHandedRowLabel,
            t9Selected = settings.isT9EnabledForScenario(DeckInputScenario.LEFT_ONE_HANDED),
            onSelectT9 = { t9 ->
                onUpdate { it.withT9EnabledForScenario(DeckInputScenario.LEFT_ONE_HANDED, t9) }
            }
        )
        DeckInputScenario.PORTRAIT -> ScenarioT9ToggleRow(
            rowLabel = strings.settings.scenarioPortraitRowLabel,
            t9Selected = settings.isT9EnabledForScenario(DeckInputScenario.PORTRAIT),
            onSelectT9 = { t9 ->
                onUpdate { it.withT9EnabledForScenario(DeckInputScenario.PORTRAIT, t9) }
            }
        )
        DeckInputScenario.DUAL_SCREEN -> ScenarioT9ToggleRow(
            rowLabel = strings.settings.scenarioDualScreenRowLabel,
            t9Selected = settings.isT9EnabledForScenario(DeckInputScenario.DUAL_SCREEN),
            onSelectT9 = { t9 ->
                onUpdate { it.withT9EnabledForScenario(DeckInputScenario.DUAL_SCREEN, t9) }
            }
        )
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
        Text(text = rowLabel, color = tokens.textPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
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
