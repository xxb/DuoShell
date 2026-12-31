/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.components.liquidGlassPanel
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import kotlin.math.roundToInt

@Composable
fun SettingsCollapsibleCard(
    title: String,
    subtitle: String? = null,
    initiallyExpanded: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val tokens = themeSurfaceTokens(visualTheme)
    var expanded by remember { mutableStateOf(initiallyExpanded) }

    SettingsSectionCard(visualTheme = visualTheme, intensity = intensity) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .clickable { expanded = !expanded }
                .padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    color = tokens.primaryAccent,
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                    fontWeight = FontWeight.Medium
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        color = tokens.textMuted,
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    )
                }
            }
            Text(
                text = if (expanded) "▾" else "▸",
                color = tokens.textSecondary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = LocalCyberMonoFont.current
            )
        }
        if (expanded) {
            content()
        }
    }
}

@Composable
fun SettingsSectionCard(
    visualTheme: DeckVisualTheme = LocalDeckVisualTheme.current,
    intensity: Float = LocalNeonGlassIntensity.current,
    content: @Composable ColumnScope.() -> Unit
) {
    val tokens = themeSurfaceTokens(visualTheme)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .liquidGlassPanel(
                visualTheme = visualTheme,
                intensity = intensity,
                cornerRadius = 10.dp,
                classicFill = tokens.cardBg,
                classicBorder = tokens.border,
                glassFill = NeonGlassColors.GlassUtilityBase.copy(alpha = 0.44f),
                topLeftRim = NeonGlassColors.NeonCyanSoft.copy(alpha = 0.26f + 0.14f * intensity),
                bottomRightRim = NeonGlassColors.NeonPink.copy(alpha = 0.16f + 0.12f * intensity),
                topSheenAlpha = 0.08f
            )
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content
    )
}

@Composable
fun SettingsSwitchRow(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit, subtitle: String? = null) {
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                color = tokens.textPrimary,
                fontSize = 13.sp,
                lineHeight = 17.sp
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = tokens.textMuted,
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

@Composable
fun SettingsSliderControl(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    enabled: Boolean = true
) {
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            color = tokens.textSecondary,
            fontSize = 12.sp,
            lineHeight = 16.sp
        )
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            enabled = enabled
        )
    }
}

@Composable
fun SettingsNotchedSliderControl(
    title: String,
    activeLabel: String,
    selectedStep: Int,
    stepLabels: List<String>,
    onSelectStep: (Int) -> Unit
) {
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val maxIndex = (stepLabels.size - 1).coerceAtLeast(1)
    val clamped = selectedStep.coerceIn(0, maxIndex)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                color = tokens.textPrimary,
                fontSize = 14.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = activeLabel,
                color = tokens.primaryAccent,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = LocalCyberMonoFont.current
            )
        }
        Slider(
            value = clamped.toFloat(),
            onValueChange = { raw ->
                val next = raw.roundToInt().coerceIn(0, maxIndex)
                if (next != clamped) {
                    onSelectStep(next)
                }
            },
            valueRange = 0f..maxIndex.toFloat(),
            steps = (maxIndex - 1).coerceAtLeast(0)
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            stepLabels.forEachIndexed { idx, stepText ->
                val isSelected = idx == clamped
                Text(
                    text = stepText,
                    color = if (isSelected) tokens.primaryAccent else tokens.textMuted,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .clickable { onSelectStep(idx) }
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsLabeledChipFlow(title: String, subtitle: String? = null, content: @Composable FlowRowScope.() -> Unit) {
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (title.isNotBlank()) {
            Text(
                text = title,
                color = tokens.textPrimary,
                fontSize = 13.sp,
                lineHeight = 17.sp
            )
        }
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                color = tokens.textMuted,
                fontSize = 11.sp,
                lineHeight = 15.sp
            )
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            content = content
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ResetDefaultsConfirmDialog(
    visualTheme: DeckVisualTheme,
    intensity: Float,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(visualTheme)
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 20.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = Color.Transparent,
                border = BorderStroke(1.dp, tokens.border),
                shadowElevation = 20.dp
            ) {
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .liquidGlassPanel(
                            visualTheme = visualTheme,
                            intensity = intensity,
                            cornerRadius = 14.dp,
                            classicFill = tokens.panelBg,
                            classicBorder = tokens.border,
                            glassFill = NeonGlassColors.GlassOverlay.copy(alpha = 0.94f),
                            topLeftRim = NeonGlassColors.NeonCyanSoft.copy(alpha = 0.45f),
                            bottomRightRim = NeonGlassColors.NeonPink.copy(alpha = 0.30f),
                            topSheenAlpha = 0.14f,
                            strokeWidthDp = 1.2.dp
                        )
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = strings.settings.resetConfirmTitle,
                        color = tokens.warningAccent,
                        fontWeight = FontWeight.Bold,
                        fontFamily = LocalCyberMonoFont.current,
                        fontSize = 14.sp
                    )
                    Text(
                        text = strings.settings.resetConfirmBody,
                        color = tokens.textSecondary,
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(onClick = onDismiss) {
                            Text(strings.common.cancel)
                        }
                        Button(
                            onClick = onConfirm,
                            colors = ButtonDefaults.buttonColors(containerColor = tokens.dangerAccent)
                        ) {
                            Text(
                                text = strings.settings.resetConfirmAction,
                                color = tokens.onPrimaryAccent,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}
