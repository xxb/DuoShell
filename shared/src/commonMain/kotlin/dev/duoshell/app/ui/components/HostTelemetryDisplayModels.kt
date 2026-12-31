/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ssh.DEFAULT_TELEMETRY_HISTORY_SIZE
import dev.duoshell.app.ssh.HostProfile
import dev.duoshell.app.ssh.HostTelemetrySnapshot
import dev.duoshell.app.ssh.LOCAL_ANDROID_SESSION_KEY
import dev.duoshell.app.ssh.LOCAL_TELEMETRY_POLL_INTERVAL_MS
import dev.duoshell.app.ssh.TELEMETRY_POLL_INTERVAL_MS
import dev.duoshell.app.ssh.TelemetrySource
import dev.duoshell.app.ssh.formatMemoryGib
import dev.duoshell.app.ssh.formatMemoryRatioCompact
import dev.duoshell.app.ssh.formatTelemetryPercent
import dev.duoshell.app.ssh.formatTelemetryRateCompact
import dev.duoshell.app.ssh.isOutOfBandTimeoutError
import dev.duoshell.app.ui.i18n.AppStrings
import dev.duoshell.app.ui.i18n.AppStringsZhCn
import kotlin.math.roundToInt

enum class TelemetryLayoutMode {
    ULTRA_COMPACT,
    COMPACT,
    STANDARD
}

enum class TelemetryTargetMode {
    REMOTE,
    LOCAL_ANDROID
}

data class TelemetryActiveTarget(
    val mode: TelemetryTargetMode,
    val sessionKey: String,
    val pollIntervalMs: Long,
    val showTargetToggle: Boolean
)

data class UltraCompactDisplayModel(
    val leadText: String,
    val showBatteryLead: Boolean,
    val leadTempText: String?,
    val leadTempC: Float?,
    val summaryText: String
)

internal data class TelemetryBodyColors(
    val cpuAccent: Color,
    val netAccent: Color,
    val gpuAccent: Color,
    val inkPrimary: Color,
    val inkSub: Color,
    val trackColor: Color
)

internal data class TelemetryHeaderModel(
    val dotColor: Color,
    val title: String,
    val isRefreshing: Boolean,
    val inkPrimary: Color,
    val inkSub: Color,
    val isGlass: Boolean,
    val showTargetToggle: Boolean,
    val targetMode: TelemetryTargetMode
)

internal data class TelemetryTogglePillStyle(
    val isGlass: Boolean,
    val btnBg: Color,
    val btnBorder: Color,
    val inkSub: Color
)

fun resolveTelemetryLayoutMode(maxHeightDp: Float): TelemetryLayoutMode = when {
    !maxHeightDp.isFinite() || maxHeightDp < 76f -> TelemetryLayoutMode.ULTRA_COMPACT
    maxHeightDp < 136f -> TelemetryLayoutMode.COMPACT
    else -> TelemetryLayoutMode.STANDARD
}

@Suppress("LongParameterList")
fun computeSparklinePoints(
    values: List<Float>,
    widthPx: Float,
    heightPx: Float,
    minCeiling: Float = 1f,
    fixedMax: Float? = null,
    maxSlots: Int = DEFAULT_TELEMETRY_HISTORY_SIZE
): List<Offset> {
    if (values.isEmpty() || widthPx <= 0f || heightPx <= 0f) return emptyList()
    val safeSlots = maxSlots.coerceAtLeast(2)
    val clipped = if (values.size > safeSlots) values.takeLast(safeSlots) else values
    val clean = clipped.map { if (it.isFinite() && it >= 0f) it else 0f }
    val ceiling = fixedMax?.takeIf { it.isFinite() && it > 0f }
        ?: maxOf(clean.maxOrNull() ?: 0f, minCeiling.coerceAtLeast(0.001f))
    val usableHeight = heightPx * 0.84f
    val bottomBaseline = heightPx * 0.92f
    val startSlot = safeSlots - clean.size
    return clean.mapIndexed { idx, value ->
        val x = ((startSlot + idx).toFloat() / (safeSlots - 1).toFloat()) * widthPx
        val norm = (value / ceiling).coerceIn(0f, 1f)
        Offset(x, bottomBaseline - norm * usableHeight)
    }
}

fun formatTelemetryErrorMessage(
    error: Throwable,
    connectionState: ConnectionState?,
    strings: AppStrings = AppStringsZhCn
): String = when {
    isOutOfBandTimeoutError(error) -> strings.overlays.telemetryTimeout
    connectionState == ConnectionState.CONNECTING -> strings.overlays.telemetryConnectingSsh
    connectionState == ConnectionState.DISCONNECTED || connectionState == ConnectionState.ERROR ->
        strings.overlays.telemetryDisconnected
    else -> error.message?.trim()?.take(28)?.ifBlank { strings.overlays.telemetrySampleFailed }
        ?: strings.overlays.telemetrySampleFailed
}

fun resolveTelemetryActiveTarget(
    activeSessionId: String?,
    sessionState: ConnectionState?,
    requestedMode: TelemetryTargetMode
): TelemetryActiveTarget {
    val isLocalSandbox = sessionState == ConnectionState.SANDBOX
    val effectiveMode = if (isLocalSandbox || requestedMode == TelemetryTargetMode.LOCAL_ANDROID) {
        TelemetryTargetMode.LOCAL_ANDROID
    } else {
        TelemetryTargetMode.REMOTE
    }
    val sessionKey = if (effectiveMode == TelemetryTargetMode.LOCAL_ANDROID) {
        LOCAL_ANDROID_SESSION_KEY
    } else {
        activeSessionId.orEmpty()
    }
    val intervalMs = if (effectiveMode == TelemetryTargetMode.LOCAL_ANDROID) {
        LOCAL_TELEMETRY_POLL_INTERVAL_MS
    } else {
        TELEMETRY_POLL_INTERVAL_MS
    }
    return TelemetryActiveTarget(
        mode = effectiveMode,
        sessionKey = sessionKey,
        pollIntervalMs = intervalMs,
        showTargetToggle = activeSessionId != null && !isLocalSandbox
    )
}

fun resolveTelemetryPanelTargetTitle(
    connectionState: ConnectionState,
    activeProfile: HostProfile?,
    sessionTitle: String,
    snapshotHostLabel: String?,
    localLabel: String = "LOCAL"
): String {
    if (connectionState == ConnectionState.SANDBOX) return localLabel
    return activeProfile?.displayTitle?.takeIf { it.isNotBlank() }
        ?: sessionTitle.takeIf { it.isNotBlank() }
        ?: snapshotHostLabel?.takeIf { it.isNotBlank() }
        ?: "SSH"
}

fun resolveStandardCpuTemperatureLabel(cpuTemperatureC: Float?): String? =
    cpuTemperatureC?.let { "${it.roundToInt()}°C" }

private fun resolveBatterySegment(batteryPercent: Int?, fallbackTempC: Float?): String? = when {
    batteryPercent != null && fallbackTempC != null -> "🔋$batteryPercent% ${fallbackTempC.roundToInt()}°C"
    batteryPercent != null -> "🔋$batteryPercent%"
    fallbackTempC != null -> "BAT ${fallbackTempC.roundToInt()}°C"
    else -> null
}

fun resolveCompactTrailingBatteryAndDiskLabel(snapshot: HostTelemetrySnapshot): String {
    val diskPct = formatTelemetryPercent(snapshot.disk?.usedPercent)
    val fallbackTemp = if (snapshot.cpuTemperatureC == null) snapshot.batteryTemperatureC else null
    val batterySegment = resolveBatterySegment(snapshot.batteryPercent, fallbackTemp)
    return if (batterySegment != null) "$batterySegment · DSK $diskPct" else "DSK $diskPct"
}

fun resolveUltraCompactDisplayModel(snapshot: HostTelemetrySnapshot): UltraCompactDisplayModel {
    val memStr = snapshot.memory?.let { formatTelemetryPercent(it.usedPercent) } ?: "—"
    val rxStr = formatTelemetryRateCompact(snapshot.rxBytesPerSec)
    val txStr = formatTelemetryRateCompact(snapshot.txBytesPerSec)
    val gpuSuffix = snapshot.gpus.firstOrNull()?.utilizationPercent?.let {
        " GPU ${formatTelemetryPercent(
            it
        )}"
    }.orEmpty()
    val showBatteryLead = snapshot.source == TelemetrySource.LOCAL_SANDBOX &&
        snapshot.cpuPercent == null &&
        snapshot.batteryPercent != null
    val fallbackTemp = if (snapshot.cpuTemperatureC == null) snapshot.batteryTemperatureC else null
    val isBatteryTempLead = showBatteryLead && snapshot.cpuTemperatureC == null && snapshot.batteryTemperatureC != null
    val (leadText, leadTempText, leadTempC) = resolveUltraCompactLead(snapshot, showBatteryLead, isBatteryTempLead)
    val prefix = when {
        isBatteryTempLead -> ""
        showBatteryLead -> snapshot.cpuTemperatureC?.let { "CPU ${it.roundToInt()}°C · " }.orEmpty()
        else -> resolveBatterySegment(snapshot.batteryPercent, fallbackTemp)?.let { "$it · " }.orEmpty()
    }
    return UltraCompactDisplayModel(
        leadText = leadText,
        showBatteryLead = showBatteryLead,
        leadTempText = leadTempText,
        leadTempC = leadTempC,
        summaryText = "${prefix}RAM $memStr · ↓$rxStr ↑$txStr$gpuSuffix"
    )
}

internal fun formatUsageRatioLabel(
    usedBytes: Long?,
    totalBytes: Long?,
    usedPercent: Float?,
    narrowWidth: Boolean
): String {
    if (usedBytes == null || totalBytes == null || usedPercent == null) return "—"
    return if (narrowWidth) {
        "${formatMemoryRatioCompact(usedBytes, totalBytes)} (${formatTelemetryPercent(usedPercent)})"
    } else {
        "${formatMemoryGib(usedBytes)} / ${formatMemoryGib(totalBytes)} (${formatTelemetryPercent(usedPercent)})"
    }
}
