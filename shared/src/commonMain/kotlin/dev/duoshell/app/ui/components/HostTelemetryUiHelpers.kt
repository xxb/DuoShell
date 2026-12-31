/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.components

import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ssh.HostTelemetrySnapshot
import dev.duoshell.app.ssh.formatTelemetryPercent
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.DeckSurfaceTokens
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.ParchmentColors
import dev.duoshell.app.ui.theme.isEink
import dev.duoshell.app.ui.theme.isPaperLike
import dev.duoshell.app.ui.theme.isParchment
import kotlin.math.roundToInt

internal fun resolveTelemetryBodyColors(visualTheme: DeckVisualTheme, tokens: DeckSurfaceTokens): TelemetryBodyColors {
    val isGlass = visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS
    return TelemetryBodyColors(
        cpuAccent = if (isGlass) NeonGlassColors.NeonCyan else tokens.primaryAccent,
        netAccent = if (isGlass) NeonGlassColors.NeonPink else tokens.infoAccent,
        gpuAccent = if (isGlass) NeonGlassColors.NeonViolet else tokens.warningAccent,
        inkPrimary = tokens.textPrimary,
        inkSub = if (visualTheme.isPaperLike) tokens.textSecondary else tokens.textMuted,
        trackColor = when {
            isGlass -> NeonGlassColors.GlassUtilityBase.copy(alpha = 0.72f)
            visualTheme.isEink -> EinkMonochromeColors.KeyFn
            visualTheme.isParchment -> ParchmentColors.KeyFn
            else -> CyberColors.CardBg
        }
    )
}

internal fun resolveEffectiveTelemetryConnState(
    supportsLocalTelemetry: Boolean,
    mode: TelemetryTargetMode,
    sessionState: ConnectionState
): ConnectionState = if (supportsLocalTelemetry && mode == TelemetryTargetMode.LOCAL_ANDROID) {
    ConnectionState.SANDBOX
} else {
    sessionState
}

internal fun resolveUltraCompactLead(
    snapshot: HostTelemetrySnapshot,
    showBatteryLead: Boolean,
    isBatteryTempLead: Boolean
): Triple<String, String?, Float?> = when {
    isBatteryTempLead -> Triple(
        "🔋${snapshot.batteryPercent}%",
        "🌡${snapshot.batteryTemperatureC?.roundToInt()}°C",
        snapshot.batteryTemperatureC
    )
    showBatteryLead -> Triple("🔋${snapshot.batteryPercent}%", null, null)
    else -> Triple(
        "CPU ${formatTelemetryPercent(snapshot.cpuPercent)}",
        resolveStandardCpuTemperatureLabel(snapshot.cpuTemperatureC),
        snapshot.cpuTemperatureC
    )
}
