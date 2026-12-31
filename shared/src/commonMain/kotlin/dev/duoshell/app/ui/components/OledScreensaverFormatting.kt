/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.components

import androidx.compose.ui.graphics.Color
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ui.i18n.AppStrings
import dev.duoshell.app.ui.i18n.AppStringsZhCn

data class ScreensaverHudColors(
    val accentColor: Color,
    val borderColor: Color,
    val activityTextColor: Color
)

/** Formats terminal quiet duration in compact segments (`0s`, `59s`, `1m`, `59m 59s`, `1h`, `1h 5m`). */
fun formatQuietDuration(quietMs: Long): String {
    val totalSeconds = quietMs.coerceAtLeast(0L) / 1_000L
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    val hours = totalSeconds / 3_600L
    val remMinutes = (totalSeconds % 3_600L) / 60L
    return when {
        totalSeconds < 60L -> "${totalSeconds}s"
        totalSeconds < 3_600L && seconds == 0L -> "${minutes}m"
        totalSeconds < 3_600L -> "${minutes}m ${seconds}s"
        remMinutes == 0L -> "${hours}h"
        else -> "${hours}h ${remMinutes}m"
    }
}

fun resolveConnectionStateLabel(state: ConnectionState, strings: AppStrings = AppStringsZhCn): String =
    strings.screensaverConnectionStateLabel(state)

@Suppress("LongParameterList")
fun formatScreensaverStatusLines(
    clockText: String,
    sessionTitle: String?,
    connectionState: ConnectionState?,
    lastTerminalOutputRealtimeMs: Long?,
    nowRealtimeMs: Long,
    activeOutputWindowMs: Long = DEFAULT_ACTIVE_OUTPUT_WINDOW_MS
): ScreensaverStatusLines = buildScreensaverStatusLines(
    input = ScreensaverStatusInput(
        clockText = clockText,
        sessionTitle = sessionTitle,
        connectionState = connectionState,
        lastTerminalOutputRealtimeMs = lastTerminalOutputRealtimeMs,
        nowRealtimeMs = nowRealtimeMs,
        activeOutputWindowMs = activeOutputWindowMs
    ),
    strings = AppStringsZhCn
)

fun buildScreensaverStatusLines(input: ScreensaverStatusInput, strings: AppStrings): ScreensaverStatusLines {
    val sessionTitle = input.sessionTitle
    val connectionState = input.connectionState
    if (sessionTitle == null || connectionState == null) {
        return ScreensaverStatusLines(
            primaryLine = "${input.clockText} · ${strings.overlays.screensaverNoSession}",
            secondaryLine = strings.overlays.screensaverNoSessionWake,
            isOutputActive = false
        )
    }
    val safeTitle = sessionTitle.ifBlank { strings.overlays.screensaverDefaultSession }
    val stateLabel = resolveConnectionStateLabel(connectionState, strings)
    val outputActive = isTerminalOutputActive(
        lastTerminalOutputRealtimeMs = input.lastTerminalOutputRealtimeMs,
        nowRealtimeMs = input.nowRealtimeMs,
        activeOutputWindowMs = input.activeOutputWindowMs
    )
    val secondaryLine = when {
        outputActive -> strings.overlays.screensaverOutputActive
        input.lastTerminalOutputRealtimeMs == null -> strings.overlays.screensaverQuiet
        else -> {
            val quietMs = (input.nowRealtimeMs - input.lastTerminalOutputRealtimeMs).coerceAtLeast(0L)
            "${strings.overlays.screensaverQuietDurationPrefix}${formatQuietDuration(quietMs)}" +
                strings.overlays.screensaverWakeSuffix
        }
    }
    return ScreensaverStatusLines("${input.clockText} · $safeTitle ($stateLabel)", secondaryLine, outputActive)
}

fun formatScreensaverHudModel(
    clockText: String,
    sessionTitle: String?,
    connectionState: ConnectionState?,
    statusLines: ScreensaverStatusLines,
    strings: AppStrings = AppStringsZhCn
): ScreensaverHudModel {
    val stateLabel = connectionState?.let { resolveConnectionStateLabel(it, strings) }
        ?: strings.overlays.screensaverIdleLabel
    val sessionLine = if (sessionTitle == null || connectionState == null) {
        strings.overlays.screensaverNoSession
    } else {
        "${sessionTitle.ifBlank { strings.overlays.screensaverDefaultSession }} · $stateLabel"
    }
    val activityLine = statusLines.secondaryLine.removeSuffix(strings.overlays.screensaverWakeSuffix).trim()
    return ScreensaverHudModel(
        clockText = clockText,
        activeBadgeText = strings.overlays.screensaverActiveBadge,
        sessionLine = sessionLine,
        stateLabel = stateLabel,
        activityLine = activityLine,
        wakeHintText = strings.overlays.screensaverWakeHint,
        isOutputActive = statusLines.isOutputActive,
        connectionState = connectionState
    )
}

fun resolveScreensaverHudColors(connectionState: ConnectionState?, isOutputActive: Boolean): ScreensaverHudColors =
    when {
        isOutputActive -> ScreensaverHudColors(Color(0xFF2EC4D6), Color(0xFF2EC4D6), Color(0xFF7BE3F0))
        connectionState == ConnectionState.CONNECTED ->
            ScreensaverHudColors(Color(0xFF2D9B78), Color(0xFF2D9B78), Color(0xFF6FE0B8))
        connectionState == ConnectionState.CONNECTING ->
            ScreensaverHudColors(Color(0xFFE0A42B), Color(0xFFD99B26), Color(0xFFF4CA64))
        connectionState == ConnectionState.SANDBOX ->
            ScreensaverHudColors(Color(0xFF4CA8CC), Color(0xFF3E8FAD), Color(0xFF8BD0EA))
        connectionState == ConnectionState.ERROR ->
            ScreensaverHudColors(Color(0xFFD96B75), Color(0xFFD96B75), Color(0xFFF29CA3))
        else -> ScreensaverHudColors(Color(0xFF6C85A3), Color(0xFF4B627D), Color(0xFFA2B6CE))
    }
