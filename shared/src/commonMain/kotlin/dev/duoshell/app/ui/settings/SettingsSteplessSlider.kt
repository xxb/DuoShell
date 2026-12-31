/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.platform.MonotonicClock
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import kotlin.math.abs
import kotlin.math.roundToInt

data class SteplessSliderAnchor(
    val value: Int,
    val label: String
)

private const val STEPLESS_SLIDER_MIN = 0
private const val STEPLESS_SLIDER_MAX = AppSettings.MAX_HAPTIC_STRENGTH
private const val STEPLESS_PREVIEW_MIN_INTERVAL_MS = 95L
private const val STEPLESS_PREVIEW_MIN_DELTA = 3

private fun shouldEmitSteplessDragPreview(
    prevValue: Int,
    nextValue: Int,
    lastPreviewValue: Int,
    nowMs: Long,
    lastPreviewMs: Long
): Boolean {
    val elapsedOk = (nowMs - lastPreviewMs) >= STEPLESS_PREVIEW_MIN_INTERVAL_MS
    val deltaOk = lastPreviewValue < 0 || abs(nextValue - lastPreviewValue) >= STEPLESS_PREVIEW_MIN_DELTA
    return nextValue > 0 && (prevValue == 0 || (elapsedOk && deltaOk))
}

@Composable
fun SettingsSteplessSliderControl(
    title: String,
    activeLabel: String,
    value: Int,
    anchors: List<SteplessSliderAnchor>,
    onChange: (value: Int, preview: Boolean) -> Unit
) {
    val clamped = value.coerceIn(STEPLESS_SLIDER_MIN, STEPLESS_SLIDER_MAX)
    var draftValue by remember { mutableFloatStateOf(clamped.toFloat()) }
    var isDragging by remember { mutableStateOf(false) }
    var lastCommittedValue by remember { mutableIntStateOf(clamped) }
    var lastPreviewMs by remember { mutableLongStateOf(0L) }
    var lastPreviewValue by remember { mutableIntStateOf(-1) }

    LaunchedEffect(clamped, isDragging) {
        if (!isDragging) {
            draftValue = clamped.toFloat()
            lastCommittedValue = clamped
        }
    }

    val commitDirect: (Int) -> Unit = { target ->
        val next = target.coerceIn(STEPLESS_SLIDER_MIN, STEPLESS_SLIDER_MAX)
        isDragging = false
        draftValue = next.toFloat()
        lastCommittedValue = next
        val preview = next > 0
        if (preview) {
            lastPreviewMs = MonotonicClock.nowMs()
            lastPreviewValue = next
        } else {
            lastPreviewValue = 0
        }
        onChange(next, preview)
    }

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        SteplessSliderHeaderRow(
            title = title,
            activeLabel = activeLabel,
            value = clamped,
            maxValue = STEPLESS_SLIDER_MAX,
            onNudge = { delta ->
                val next = (clamped + delta).coerceIn(STEPLESS_SLIDER_MIN, STEPLESS_SLIDER_MAX)
                if (next != clamped) commitDirect(next)
            }
        )
        Slider(
            value = draftValue.coerceIn(STEPLESS_SLIDER_MIN.toFloat(), STEPLESS_SLIDER_MAX.toFloat()),
            onValueChange = { raw ->
                isDragging = true
                draftValue = raw
                val next = raw.roundToInt().coerceIn(STEPLESS_SLIDER_MIN, STEPLESS_SLIDER_MAX)
                val prev = lastCommittedValue
                if (next != prev) {
                    lastCommittedValue = next
                    val nowMs = MonotonicClock.nowMs()
                    val shouldPreview = if (next <= 0) {
                        lastPreviewValue = 0
                        false
                    } else {
                        shouldEmitSteplessDragPreview(prev, next, lastPreviewValue, nowMs, lastPreviewMs)
                    }
                    if (shouldPreview) {
                        lastPreviewMs = nowMs
                        lastPreviewValue = next
                    }
                    onChange(next, shouldPreview)
                }
            },
            onValueChangeFinished = {
                isDragging = false
                val finalInt = draftValue.roundToInt().coerceIn(STEPLESS_SLIDER_MIN, STEPLESS_SLIDER_MAX)
                draftValue = finalInt.toFloat()
                lastCommittedValue = finalInt
                val shouldPreview = finalInt > 0 && finalInt != lastPreviewValue
                if (shouldPreview) {
                    lastPreviewMs = MonotonicClock.nowMs()
                    lastPreviewValue = finalInt
                }
                if (finalInt != clamped || shouldPreview) onChange(finalInt, shouldPreview)
            },
            valueRange = STEPLESS_SLIDER_MIN.toFloat()..STEPLESS_SLIDER_MAX.toFloat()
        )
        SteplessSliderAnchorsRow(
            anchors = anchors,
            selectedValue = clamped,
            onSelectAnchor = commitDirect
        )
    }
}

@Composable
private fun SteplessSliderHeaderRow(
    title: String,
    activeLabel: String,
    value: Int,
    maxValue: Int,
    onNudge: (Int) -> Unit
) {
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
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
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp)
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SteplessStepButton(
                symbol = "−",
                enabled = value > STEPLESS_SLIDER_MIN,
                onClick = { onNudge(-1) }
            )
            Text(
                text = activeLabel,
                color = tokens.primaryAccent,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = LocalCyberMonoFont.current,
                maxLines = 1
            )
            SteplessStepButton(
                symbol = "+",
                enabled = value < maxValue,
                onClick = { onNudge(1) }
            )
        }
    }
}

@Composable
private fun SteplessStepButton(symbol: String, enabled: Boolean, onClick: () -> Unit) {
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val bg = if (enabled) tokens.cardBg else tokens.cardBg.copy(alpha = 0.45f)
    val borderColor = if (enabled) tokens.border else tokens.border.copy(alpha = 0.45f)
    val textColor = if (enabled) tokens.textPrimary else tokens.textMuted.copy(alpha = 0.5f)
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .border(1.dp, borderColor, RoundedCornerShape(6.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = symbol,
            color = textColor,
            fontSize = 13.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current
        )
    }
}

@Composable
private fun SteplessSliderAnchorsRow(
    anchors: List<SteplessSliderAnchor>,
    selectedValue: Int,
    onSelectAnchor: (Int) -> Unit
) {
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        anchors.forEach { anchor ->
            val isSelected = anchor.value == selectedValue
            Text(
                text = anchor.label,
                color = if (isSelected) tokens.primaryAccent else tokens.textMuted,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable { onSelectAnchor(anchor.value) }
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            )
        }
    }
}
