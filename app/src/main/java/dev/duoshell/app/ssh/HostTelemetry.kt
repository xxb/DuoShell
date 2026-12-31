/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.Build
import android.os.StatFs
import dev.duoshell.app.platform.MonotonicClock
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val BATTERY_TEMP_MIN_C = 5f
private const val BATTERY_TEMP_MAX_C = 90f
private const val MAX_LOCAL_THERMAL_ZONES = 32
private const val PERCENT_SCALE = 100f
private const val BATTERY_TEMP_DIVISOR = 10f

internal fun parseBatteryIntentExtras(level: Int, scale: Int, rawTempDeciC: Int): Pair<Int?, Float?> {
    val percent = if (level >= 0 && scale > 0) {
        ((level.toFloat() * PERCENT_SCALE) / scale.toFloat()).roundToInt().coerceIn(0, 100)
    } else {
        null
    }
    val tempC = if (rawTempDeciC != Int.MIN_VALUE) {
        (rawTempDeciC.toFloat() / BATTERY_TEMP_DIVISOR).takeIf { it in BATTERY_TEMP_MIN_C..BATTERY_TEMP_MAX_C }
    } else {
        null
    }
    return percent to tempC
}

private fun readLocalBatteryTelemetry(context: Context): Pair<Int?, Float?> = runCatching {
    val stickyIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        ?: return@runCatching null to null
    val level = stickyIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = stickyIntent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
    val rawTemp = stickyIntent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
    parseBatteryIntentExtras(level = level, scale = scale, rawTempDeciC = rawTemp)
}.getOrElse { null to null }

internal fun collectThermalZonesCpuTempText(
    thermalDir: File = File("/sys/class/thermal"),
    maxZones: Int = MAX_LOCAL_THERMAL_ZONES
): String = runCatching {
    if (!thermalDir.isDirectory || maxZones <= 0) return@runCatching ""
    val zoneDirs = thermalDir.listFiles { file ->
        file.isDirectory && file.name.startsWith("thermal_zone")
    }?.sortedBy { zone ->
        zone.name.removePrefix("thermal_zone").toIntOrNull() ?: Int.MAX_VALUE
    }?.take(maxZones).orEmpty()
    buildString {
        for (zone in zoneDirs) {
            val tempFile = File(zone, "temp")
            if (!tempFile.canRead()) continue
            val rawTemp = runCatching { tempFile.readText().trim() }.getOrNull().orEmpty()
            if (rawTemp.isEmpty()) continue
            val typeFile = File(zone, "type")
            val typeName = if (typeFile.canRead()) {
                runCatching { typeFile.readText().trim() }.getOrNull().orEmpty()
            } else {
                ""
            }.ifBlank { zone.name }
            append("tz:").append(typeName).append('=').append(rawTemp).append('\n')
        }
    }
}.getOrDefault("")

/**
 * Collects zero-drain live telemetry on local Android using `ActivityManager.MemoryInfo`,
 * `StatFs(context.filesDir)`, `TrafficStats`, sticky `ACTION_BATTERY_CHANGED` intent, bounded
 * `/sys/class/thermal/thermal_zone*` reads, and readable `/proc/loadavg` or `/proc/stat`
 * (gracefully degrading when SELinux restricts `/proc` or thermal sysfs).
 */
internal fun collectLocalSandboxTelemetry(context: Context): ParsedHostTelemetry {
    val (batteryPercent, batteryTemperatureC) = readLocalBatteryTelemetry(context)
    return ParsedHostTelemetry(
        source = TelemetrySource.LOCAL_SANDBOX,
        osName = "Android ${Build.VERSION.RELEASE ?: ""}".trim(),
        cpuCounters = readLocalCpuCounters(),
        loadAverage = readLocalLoadAverage(),
        memory = readLocalMemoryStats(context),
        netCounters = readLocalNetCounters(),
        disk = readLocalDiskStats(context),
        gpus = emptyList(),
        cpuTemperatureC = parseCpuTemperatureCelsius(collectThermalZonesCpuTempText()),
        batteryPercent = batteryPercent,
        batteryTemperatureC = batteryTemperatureC
    )
}

private fun readLocalMemoryStats(context: Context): MemoryStats? = runCatching {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return@runCatching null
    val memInfo = ActivityManager.MemoryInfo()
    am.getMemoryInfo(memInfo)
    val total = memInfo.totalMem.coerceAtLeast(0L)
    val avail = memInfo.availMem.coerceIn(0L, total)
    if (total > 0L) {
        MemoryStats(
            usedBytes = (total - avail).coerceAtLeast(0L),
            totalBytes = total,
            availableBytes = avail
        )
    } else {
        null
    }
}.getOrNull()

private fun readLocalDiskStats(context: Context): DiskStats? = runCatching {
    val statFs = StatFs(context.filesDir.absolutePath)
    val total = statFs.totalBytes.coerceAtLeast(0L)
    val avail = statFs.availableBytes.coerceIn(0L, total)
    if (total > 0L) {
        val used = (total - avail).coerceAtLeast(0L)
        DiskStats(
            mountPoint = "/",
            usedBytes = used,
            totalBytes = total,
            availableBytes = avail,
            usedPercent = ((used.toDouble() / total.toDouble()) * 100.0).toFloat().coerceIn(0f, 100f)
        )
    } else {
        null
    }
}.getOrNull()

private fun readLocalLoadAverage(): LoadAverage? = runCatching {
    val file = File("/proc/loadavg")
    if (file.canRead()) parseLoadAverage(file.readText()) else null
}.getOrNull()

private fun readLocalCpuCounters(): CpuCounters? = runCatching {
    val file = File("/proc/stat")
    if (file.canRead()) {
        file.bufferedReader().use { reader -> reader.readLine()?.let(::parseProcStatCpuLine) }
    } else {
        null
    }
}.getOrNull()

private fun readLocalNetCounters(): NetCounters? = runCatching {
    val rx = TrafficStats.getTotalRxBytes()
    val tx = TrafficStats.getTotalTxBytes()
    val unsupported = TrafficStats.UNSUPPORTED.toLong()
    if (rx != unsupported && tx != unsupported && rx >= 0L && tx >= 0L) {
        NetCounters(
            rxBytes = rx,
            txBytes = tx
        )
    } else {
        null
    }
}.getOrNull()

internal suspend fun sampleLocalAndroidTelemetry(
    context: Context,
    tracker: HostTelemetryTracker,
    monotonicNowMs: Long = MonotonicClock.nowMs()
): Result<HostTelemetrySnapshot> = runCatching {
    val parsed = withContext(Dispatchers.IO) {
        collectLocalSandboxTelemetry(context)
    }
    tracker.recordSample(
        sessionId = LOCAL_ANDROID_SESSION_KEY,
        hostLabel = "local",
        parsed = parsed,
        timestampMs = monotonicNowMs,
        sourceTag = "local:android"
    )
}

internal fun buildSshSourceTag(connection: SshSessionConnection): String = buildSshSourceTag(
    userName = connection.remoteUserName,
    host = connection.remoteHost,
    port = connection.remotePort,
    identityHash = connection.identityToken
)

/**
 * Resolves the stable host label for telemetry snapshots from the session's active [HostProfile]
 * (including inline SSH sessions) or its fixed identity title, ignoring dynamic OSC 0/2 titles.
 */
internal fun resolveTelemetryHostLabel(session: ShellSession): String {
    val profileTitle = session.hostProfileState.value?.displayTitle?.trim().orEmpty()
    if (profileTitle.isNotEmpty()) return profileTitle
    return session.title.trim().ifEmpty { "SSH" }
}

internal suspend fun sampleSessionTelemetry(
    context: Context,
    session: ShellSession,
    tracker: HostTelemetryTracker,
    monotonicNowMs: Long = MonotonicClock.nowMs()
): Result<HostTelemetrySnapshot> {
    val connState = session.state.value
    val activeSsh = session.activeTransportSession
    return when {
        session.canRunOutOfBandExec && activeSsh != null -> {
            sampleRemoteTelemetry(
                session = session.asOutOfBandExecSession(),
                tracker = tracker,
                monotonicNowMs = monotonicNowMs
            )
        }
        connState == ConnectionState.SANDBOX && activeSsh == null && session.remoteOut == null -> {
            val parsed = withContext(Dispatchers.IO) {
                collectLocalSandboxTelemetry(context)
            }
            Result.success(
                tracker.recordSample(
                    sessionId = session.id,
                    hostLabel = "local",
                    parsed = parsed,
                    timestampMs = monotonicNowMs,
                    sourceTag = "sandbox:local"
                )
            )
        }
        connState == ConnectionState.CONNECTING -> Result.failure(IllegalStateException("正在连接 SSH..."))
        else -> Result.failure(IllegalStateException("会话未连接"))
    }
}
