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
import androidx.compose.ui.unit.sp
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DeckProportionConstraints
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.resolveKeypadHeightScale
import dev.duoshell.app.ui.resolveOneHandedWidthMetrics
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import kotlin.math.roundToInt

@Composable
internal fun HandModeAndWidthSectionContent(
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
        OneHandedWidthControls(bounds = bounds, onUpdate = onUpdate)
    }
}

@Composable
internal fun KeypadHeightAndLiftSectionCard(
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
private fun OneHandedWidthControls(bounds: SettingsLayoutBounds, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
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
internal fun OneHandedSideRailSettingsCard(
    settings: AppSettings,
    bounds: SettingsLayoutBounds,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit
) {
    SettingsSectionCard(visualTheme = settings.visualTheme, intensity = settings.neonGlassIntensity) {
        OneHandedSideRailControls(settings = settings, bounds = bounds, onUpdate = onUpdate)
    }
}

@Composable
internal fun OneHandedSideRailControls(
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
            Text(text = strings.settings.sideRailNarrowWarning, color = tokens.textMuted, fontSize = 11.sp)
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
    return cur.copy(symmetricDeckWidths = symmetric, leftDeckWidthDp = curL, rightDeckWidthDp = curR)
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
    return cur.copy(leftDeckWidthDp = clampedL, rightDeckWidthDp = if (cur.symmetricDeckWidths) clampedL else curR)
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
    return cur.copy(leftDeckWidthDp = curL, rightDeckWidthDp = clampedR)
}
