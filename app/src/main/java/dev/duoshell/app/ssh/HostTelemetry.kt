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
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal const val TELEMETRY_POLL_INTERVAL_MS = 4_000L
internal const val LOCAL_TELEMETRY_POLL_INTERVAL_MS = 5_000L
internal const val LOCAL_ANDROID_SESSION_KEY = "__local_android__"
internal const val TELEMETRY_SSH_TIMEOUT_MS = 6_000L
internal const val DEFAULT_TELEMETRY_HISTORY_SIZE = 30

private const val KIB_BYTES = 1024L
private const val MIB_BYTES = 1024.0 * 1024.0
private const val GIB_BYTES = 1024.0 * 1024.0 * 1024.0
private const val CPU_TEMP_MILLIDEGREE_THRESHOLD = 200f
private const val CPU_TEMP_MIN_C = 5f
private const val CPU_TEMP_MAX_C = 125f
private const val BATTERY_TEMP_MIN_C = 5f
private const val BATTERY_TEMP_MAX_C = 90f
private const val MAX_LOCAL_THERMAL_ZONES = 32
private const val PERCENT_SCALE = 100f
private const val BATTERY_TEMP_DIVISOR = 10f

internal const val TELEMETRY_SECTION_OS = "===OS==="
internal const val TELEMETRY_SECTION_PROC_STAT = "===PROC_STAT==="
internal const val TELEMETRY_SECTION_PROC_LOADAVG = "===PROC_LOADAVG==="
internal const val TELEMETRY_SECTION_PROC_MEMINFO = "===PROC_MEMINFO==="
internal const val TELEMETRY_SECTION_PROC_NET_DEV = "===PROC_NET_DEV==="
internal const val TELEMETRY_SECTION_DF = "===DF==="
internal const val TELEMETRY_SECTION_GPU = "===GPU==="
internal const val TELEMETRY_SECTION_CPU_TEMP = "===CPU_TEMP==="
internal const val TELEMETRY_SECTION_DARWIN_SYSCTL = "===DARWIN_SYSCTL==="
internal const val TELEMETRY_SECTION_DARWIN_VM_STAT = "===DARWIN_VM_STAT==="
internal const val TELEMETRY_SECTION_DARWIN_NETSTAT = "===DARWIN_NETSTAT==="

private val CPU_TEMP_TIER_1_TOKENS = listOf(
    "x86_pkg_temp",
    "coretemp",
    "k10temp",
    "zenpower",
    "cpu-thermal",
    "cpu_thermal",
    "soc-thermal",
    "soc_thermal",
    "tctl",
    "tdie"
)

private val CPU_TEMP_TIER_2_TOKENS = listOf(
    "cpu",
    "soc",
    "pkg",
    "core",
    "tsens"
)

private val CPU_TEMP_EXCLUDED_TOKENS = listOf(
    "gpu",
    "wifi",
    "wlan",
    "modem",
    "batt",
    "chg",
    "usb",
    "skin",
    "nvme"
)

private val CPU_TEMP_TIER_3_TOKENS = listOf("acpitz")

enum class TelemetrySource {
    REMOTE_LINUX,
    REMOTE_DARWIN,
    REMOTE_UNKNOWN,
    LOCAL_SANDBOX
}

data class CpuCounters(
    val busyTicks: Long,
    val totalTicks: Long
)

data class NetCounters(
    val rxBytes: Long,
    val txBytes: Long
)

data class LoadAverage(
    val oneMin: Float,
    val fiveMin: Float? = null,
    val fifteenMin: Float? = null
)

data class MemoryStats(
    val usedBytes: Long,
    val totalBytes: Long,
    val availableBytes: Long
) {
    val usedPercent: Float
        get() = if (totalBytes > 0L) {
            ((usedBytes.toDouble() / totalBytes.toDouble()) * 100.0).toFloat().coerceIn(0f, 100f)
        } else {
            0f
        }
}

data class DiskStats(
    val mountPoint: String = "/",
    val usedBytes: Long,
    val totalBytes: Long,
    val availableBytes: Long,
    val usedPercent: Float
)

data class GpuTelemetry(
    val index: Int = 0,
    val utilizationPercent: Float?,
    val memoryUsedMiB: Double?,
    val memoryTotalMiB: Double?,
    val temperatureC: Float?
) {
    val memoryUsedPercent: Float?
        get() = if (memoryUsedMiB != null && memoryTotalMiB != null && memoryTotalMiB > 0.0) {
            ((memoryUsedMiB / memoryTotalMiB) * 100.0).toFloat().coerceIn(0f, 100f)
        } else {
            null
        }
}

data class ParsedHostTelemetry(
    val source: TelemetrySource,
    val osName: String,
    val cpuCounters: CpuCounters? = null,
    val loadAverage: LoadAverage? = null,
    val memory: MemoryStats? = null,
    val netCounters: NetCounters? = null,
    val disk: DiskStats? = null,
    val gpus: List<GpuTelemetry> = emptyList(),
    val cpuTemperatureC: Float? = null,
    val batteryPercent: Int? = null,
    val batteryTemperatureC: Float? = null
)

data class HostTelemetrySnapshot(
    val sessionId: String,
    val source: TelemetrySource,
    val osName: String,
    val hostLabel: String,
    val cpuPercent: Float?,
    val loadAverage: LoadAverage?,
    val memory: MemoryStats?,
    val rxBytesPerSec: Double?,
    val txBytesPerSec: Double?,
    val disk: DiskStats?,
    val gpus: List<GpuTelemetry>,
    val cpuHistory: List<Float>,
    val netHistoryBytesPerSec: List<Double>,
    val sampledAtMs: Long,
    val cpuTemperatureC: Float? = null,
    val batteryPercent: Int? = null,
    val batteryTemperatureC: Float? = null
) {
    val totalNetBytesPerSec: Double?
        get() = if (rxBytesPerSec != null && txBytesPerSec != null) {
            rxBytesPerSec + txBytesPerSec
        } else {
            null
        }
}

/**
 * Builds a read-only POSIX `/bin/sh -c '<inner>'` telemetry sampling command compatible with both
 * POSIX shells and non-POSIX login shells (such as `fish`): `<inner>` intentionally contains zero
 * single quotes (`'`) or backslashes (`\`).
 */
internal fun buildHostTelemetryCommand(): String {
    val inner = buildString {
        append("LC_ALL=C; export LC_ALL; ")
        append("PATH=\"\$PATH:/usr/sbin:/sbin:/usr/local/nvidia/bin\"; export PATH; ")
        append("os=\$(uname -s 2>/dev/null || echo Unknown); ")
        append("echo \"$TELEMETRY_SECTION_OS\"; echo \"\$os\"; ")
        append("if [ \"\$os\" = \"Darwin\" ]; then ")
        append("echo \"$TELEMETRY_SECTION_DARWIN_SYSCTL\"; sysctl -n vm.loadavg hw.memsize 2>/dev/null || true; ")
        append("echo \"$TELEMETRY_SECTION_DARWIN_VM_STAT\"; vm_stat 2>/dev/null || true; ")
        append("echo \"$TELEMETRY_SECTION_DF\"; df -kP / 2>/dev/null || true; ")
        append("echo \"$TELEMETRY_SECTION_DARWIN_NETSTAT\"; netstat -ibn 2>/dev/null || true; ")
        append("else ")
        append("echo \"$TELEMETRY_SECTION_PROC_STAT\"; head -n 1 /proc/stat 2>/dev/null || true; ")
        append("echo \"$TELEMETRY_SECTION_PROC_LOADAVG\"; cat /proc/loadavg 2>/dev/null || true; ")
        append("echo \"$TELEMETRY_SECTION_PROC_MEMINFO\"; cat /proc/meminfo 2>/dev/null || true; ")
        append("echo \"$TELEMETRY_SECTION_PROC_NET_DEV\"; cat /proc/net/dev 2>/dev/null || true; ")
        append("echo \"$TELEMETRY_SECTION_DF\"; df -kP / 2>/dev/null || df -k / 2>/dev/null || true; ")
        append("echo \"$TELEMETRY_SECTION_GPU\"; ")
        append(
            "nvidia-smi --query-gpu=utilization.gpu,memory.used,memory.total,temperature.gpu " +
                "--format=csv,noheader,nounits 2>/dev/null || true; "
        )
        append("echo \"$TELEMETRY_SECTION_CPU_TEMP\"; ")
        append("for z in /sys/class/thermal/thermal_zone*; do ")
        append("if [ -r \"\$z/temp\" ]; then ")
        append("zt=\$(cat \"\$z/type\" 2>/dev/null); zv=\$(cat \"\$z/temp\" 2>/dev/null); ")
        append("echo \"tz:\$zt=\$zv\"; ")
        append("fi; done; ")
        append("for h in /sys/class/hwmon/hwmon*; do ")
        append("if [ -d \"\$h\" ]; then ")
        append("hn=\$(cat \"\$h/name\" 2>/dev/null); ")
        append("for t in \"\$h\"/temp*_input; do ")
        append("if [ -r \"\$t\" ]; then ")
        append("tl=\$(cat \"\${t%_input}_label\" 2>/dev/null); ")
        append("tv=\$(cat \"\$t\" 2>/dev/null); ")
        append("echo \"hw:\$hn:\$tl=\$tv\"; ")
        append("fi; done; ")
        append("fi; done; ")
        append("true; ")
        append("fi")
    }
    return "/bin/sh -c '$inner'"
}

internal fun splitTelemetrySections(rawOutput: String): Map<String, String> {
    val result = linkedMapOf<String, StringBuilder>()
    var currentSection: String? = null
    for (rawLine in rawOutput.lineSequence()) {
        val trimmed = rawLine.trim()
        if (trimmed.startsWith("===") && trimmed.endsWith("===") && trimmed.length > 6) {
            currentSection = trimmed
            result.getOrPut(trimmed) { StringBuilder() }
        } else if (currentSection != null) {
            result.getOrPut(currentSection) { StringBuilder() }.appendLine(rawLine)
        }
    }
    return result.mapValues { it.value.toString().trim() }
}

internal fun parseProcStatCpuLine(text: String): CpuCounters? {
    val line = text.lineSequence()
        .map { it.trim() }
        .firstOrNull { line ->
            line.startsWith("cpu ") || line.startsWith("cpu\t")
        } ?: return null

    val tokens = line.split(Regex("\\s+"))
    if (tokens.size < 5 || tokens[0] != "cpu") return null
    val nums = tokens.drop(1).mapNotNull { it.toLongOrNull() }
    if (nums.size < 4) return null

    val user = nums.getOrElse(0) { 0L }.coerceAtLeast(0L)
    val nice = nums.getOrElse(1) { 0L }.coerceAtLeast(0L)
    val system = nums.getOrElse(2) { 0L }.coerceAtLeast(0L)
    val idle = nums.getOrElse(3) { 0L }.coerceAtLeast(0L)
    val iowait = nums.getOrElse(4) { 0L }.coerceAtLeast(0L)
    val irq = nums.getOrElse(5) { 0L }.coerceAtLeast(0L)
    val softirq = nums.getOrElse(6) { 0L }.coerceAtLeast(0L)
    val steal = nums.getOrElse(7) { 0L }.coerceAtLeast(0L)

    val idleAll = idle + iowait
    val busy = user + nice + system + irq + softirq + steal
    val total = idleAll + busy
    if (total <= 0L) return null
    return CpuCounters(busyTicks = busy, totalTicks = total)
}

internal fun parseLoadAverage(text: String): LoadAverage? {
    val cleaned = text.replace("{", " ").replace("}", " ").replace(",", " ").trim()
    if (cleaned.isEmpty()) return null
    val floats = cleaned.split(Regex("\\s+"))
        .take(3)
        .mapNotNull { it.toFloatOrNull()?.takeIf(Float::isFinite) }
    val one = floats.getOrNull(0)?.coerceAtLeast(0f) ?: return null
    return LoadAverage(
        oneMin = one,
        fiveMin = floats.getOrNull(1)?.coerceAtLeast(0f),
        fifteenMin = floats.getOrNull(2)?.coerceAtLeast(0f)
    )
}

internal fun parseProcMeminfo(text: String): MemoryStats? {
    if (text.isBlank()) return null
    val kvKb = HashMap<String, Long>()
    for (line in text.lineSequence()) {
        val colonIdx = line.indexOf(':')
        if (colonIdx <= 0) continue
        val key = line.substring(0, colonIdx).trim()
        val valueToken = line.substring(colonIdx + 1)
            .trim()
            .split(Regex("\\s+"))
            .firstOrNull()
            ?.toLongOrNull() ?: continue
        kvKb[key] = valueToken.coerceAtLeast(0L)
    }

    val totalKb = kvKb["MemTotal"] ?: return null
    if (totalKb <= 0L) return null

    val availableKb = kvKb["MemAvailable"] ?: run {
        val free = kvKb["MemFree"]
        val buffers = kvKb["Buffers"] ?: 0L
        val cached = kvKb["Cached"] ?: 0L
        if (free == null && kvKb["Buffers"] == null && kvKb["Cached"] == null) {
            return null
        }
        (free ?: 0L) + buffers + cached
    }

    val clampedAvailKb = availableKb.coerceIn(0L, totalKb)
    val totalBytes = totalKb * KIB_BYTES
    val availableBytes = clampedAvailKb * KIB_BYTES
    val usedBytes = (totalBytes - availableBytes).coerceAtLeast(0L)
    return MemoryStats(
        usedBytes = usedBytes,
        totalBytes = totalBytes,
        availableBytes = availableBytes
    )
}

internal fun parseProcNetDev(text: String): NetCounters? {
    if (text.isBlank()) return null
    var rxSum = 0L
    var txSum = 0L
    var parsedAnyLine = false

    for (rawLine in text.lineSequence()) {
        val colonIdx = rawLine.indexOf(':')
        if (colonIdx <= 0) continue
        val iface = rawLine.substring(0, colonIdx).trim()
        if (iface.isEmpty()) continue
        parsedAnyLine = true
        if (iface == "lo" || iface == "lo0") continue

        val cols = rawLine.substring(colonIdx + 1).trim().split(Regex("\\s+"))
        if (cols.size < 9) continue
        val rx = cols[0].toLongOrNull()?.coerceAtLeast(0L) ?: continue
        val tx = cols[8].toLongOrNull()?.coerceAtLeast(0L) ?: continue
        rxSum += rx
        txSum += tx
    }

    return if (parsedAnyLine) NetCounters(rxBytes = rxSum, txBytes = txSum) else null
}

internal fun parseDfKilobytesOutput(text: String): DiskStats? {
    val lines = text.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .toList()
    if (lines.size < 2) return null

    // Drop header line and merge tokens so wrapped 2-line `df -k /` output parses cleanly too.
    val tokens = lines.drop(1).flatMap { it.split(Regex("\\s+")) }.filter { it.isNotEmpty() }
    if (tokens.size < 6) return null

    for (i in 1..tokens.size - 4) {
        val totalKb = tokens[i].toLongOrNull() ?: continue
        val usedKb = tokens[i + 1].toLongOrNull() ?: continue
        val availKb = tokens[i + 2].toLongOrNull() ?: continue
        val capToken = tokens[i + 3]
        if (!capToken.endsWith("%")) continue
        if (totalKb <= 0L) continue

        val totalBytes = totalKb * KIB_BYTES
        val usedBytes = usedKb.coerceAtLeast(0L) * KIB_BYTES
        val availBytes = availKb.coerceAtLeast(0L) * KIB_BYTES
        val pctFromCol = capToken.removeSuffix("%").toFloatOrNull()
        val usedPercent = (pctFromCol ?: ((usedBytes.toDouble() / totalBytes.toDouble()) * 100.0).toFloat())
            .coerceIn(0f, 100f)
        val mountPoint = tokens.drop(i + 4).joinToString(" ").ifBlank { "/" }
        return DiskStats(
            mountPoint = mountPoint,
            usedBytes = usedBytes,
            totalBytes = totalBytes,
            availableBytes = availBytes,
            usedPercent = usedPercent
        )
    }
    return null
}

internal fun parseNvidiaSmiCsv(text: String): List<GpuTelemetry> {
    if (text.isBlank()) return emptyList()
    val gpus = mutableListOf<GpuTelemetry>()
    for (rawLine in text.lineSequence()) {
        val trimmed = rawLine.trim()
        if (trimmed.isEmpty()) continue
        val cols = trimmed.split(',').map { it.trim() }
        if (cols.size < 3) continue

        val util = parseOptionalGpuDouble(cols[0])?.toFloat()?.coerceIn(0f, 100f)
        val memUsed = parseOptionalGpuDouble(cols[1])?.coerceAtLeast(0.0)
        val memTotal = parseOptionalGpuDouble(cols[2])?.takeIf { it > 0.0 }
        val temp = cols.getOrNull(3)?.let(::parseOptionalGpuDouble)?.toFloat()

        if (util != null || memTotal != null) {
            gpus.add(
                GpuTelemetry(
                    index = gpus.size,
                    utilizationPercent = util,
                    memoryUsedMiB = memUsed,
                    memoryTotalMiB = memTotal,
                    temperatureC = temp
                )
            )
        }
    }
    return gpus
}

private fun parseOptionalGpuDouble(raw: String): Double? {
    val clean = raw.trim().removeSuffix("%").trim()
    if (clean.isEmpty() || clean.contains("N/A", ignoreCase = true) || clean.contains("Not Supported", ignoreCase = true)) {
        return null
    }
    return clean.toDoubleOrNull()?.takeIf { it.isFinite() }
}

internal fun parseDarwinSysctl(text: String): Pair<LoadAverage?, Long?> {
    if (text.isBlank()) return null to null
    var loadAvg: LoadAverage? = null
    var memBytes: Long? = null
    for (rawLine in text.lineSequence()) {
        val line = rawLine.trim()
        if (line.isEmpty()) continue
        if (loadAvg == null && (line.startsWith("{") || line.contains(" "))) {
            val parsedLoad = parseLoadAverage(line)
            if (parsedLoad != null) {
                loadAvg = parsedLoad
                continue
            }
        }
        val num = line.toLongOrNull()
        if (num != null && num >= 65_536L && memBytes == null) {
            memBytes = num
        }
    }
    return loadAvg to memBytes
}

internal fun parseDarwinVmStat(text: String, hwMemSizeBytes: Long?): MemoryStats? {
    if (text.isBlank() && (hwMemSizeBytes == null || hwMemSizeBytes <= 0L)) return null

    val pageSizeRegex = Regex("""page size of (\d+) bytes""", RegexOption.IGNORE_CASE)
    val pageSize = pageSizeRegex.find(text)?.groupValues?.get(1)?.toLongOrNull()?.takeIf { it > 0L } ?: 4096L

    var pagesFree = 0L
    var pagesActive = 0L
    var pagesInactive = 0L
    var pagesSpeculative = 0L
    var pagesWired = 0L
    var pagesCompressor = 0L
    var parsedAnyPageField = false

    for (rawLine in text.lineSequence()) {
        val colonIdx = rawLine.indexOf(':')
        if (colonIdx <= 0) continue
        val label = rawLine.substring(0, colonIdx).trim().lowercase(Locale.US)
        val value = rawLine.substring(colonIdx + 1)
            .trim()
            .trimEnd('.')
            .toLongOrNull()
            ?.coerceAtLeast(0L) ?: continue
        parsedAnyPageField = true
        when {
            label.contains("pages free") -> pagesFree = value
            label.contains("pages active") -> pagesActive = value
            label.contains("pages inactive") -> pagesInactive = value
            label.contains("pages speculative") -> pagesSpeculative = value
            label.contains("pages wired") -> pagesWired = value
            label.contains("pages occupied by compressor") -> pagesCompressor = value
        }
    }

    if (!parsedAnyPageField) return null
    val fallbackTotal = (pagesFree + pagesActive + pagesInactive + pagesSpeculative + pagesWired + pagesCompressor) * pageSize
    val totalBytes = hwMemSizeBytes?.takeIf { it > 0L } ?: fallbackTotal.takeIf { it > 0L } ?: return null

    val activePlusWired = pagesActive + pagesWired + pagesCompressor
    val usedBytes = if (activePlusWired > 0L) {
        (activePlusWired * pageSize).coerceIn(0L, totalBytes)
    } else {
        val freeBytes = ((pagesFree + pagesInactive + pagesSpeculative) * pageSize).coerceIn(0L, totalBytes)
        (totalBytes - freeBytes).coerceAtLeast(0L)
    }
    val availableBytes = (totalBytes - usedBytes).coerceAtLeast(0L)
    return MemoryStats(
        usedBytes = usedBytes,
        totalBytes = totalBytes,
        availableBytes = availableBytes
    )
}

internal fun parseDarwinNetstatIbn(text: String): NetCounters? {
    val lines = text.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .toList()
    if (lines.size < 2) return null

    val headerTokens = lines.first().split(Regex("\\s+"))
    val ibytesIdx = headerTokens.indexOfFirst { it.equals("Ibytes", ignoreCase = true) }
    val obytesIdx = headerTokens.indexOfFirst { it.equals("Obytes", ignoreCase = true) }
    if (ibytesIdx < 0 || obytesIdx < 0) return null

    val ibytesFromEnd = headerTokens.size - ibytesIdx
    val obytesFromEnd = headerTokens.size - obytesIdx

    data class RowSample(
        val iface: String,
        val isLinkRow: Boolean,
        val rx: Long,
        val tx: Long
    )

    val rows = mutableListOf<RowSample>()
    for (line in lines.drop(1)) {
        val tokens = line.split(Regex("\\s+"))
        if (tokens.size < maxOf(ibytesFromEnd, obytesFromEnd) + 2) continue
        val iface = tokens[0].trimEnd('*')
        if (iface.isEmpty() || iface == "lo" || iface == "lo0") continue

        val networkCol = tokens.getOrNull(2).orEmpty()
        val isLinkRow = networkCol.startsWith("<Link#")
        val rxStr = tokens[tokens.size - ibytesFromEnd]
        val txStr = tokens[tokens.size - obytesFromEnd]
        val rx = if (rxStr == "-") 0L else (rxStr.toLongOrNull()?.coerceAtLeast(0L) ?: continue)
        val tx = if (txStr == "-") 0L else (txStr.toLongOrNull()?.coerceAtLeast(0L) ?: continue)
        rows.add(RowSample(iface = iface, isLinkRow = isLinkRow, rx = rx, tx = tx))
    }

    if (rows.isEmpty()) return null
    val hasLinkRows = rows.any { it.isLinkRow }
    val seen = HashSet<String>()
    var rxSum = 0L
    var txSum = 0L
    for (row in rows) {
        if (hasLinkRows && !row.isLinkRow) continue
        if (seen.add(row.iface)) {
            rxSum += row.rx
            txSum += row.tx
        }
    }
    return NetCounters(rxBytes = rxSum, txBytes = txSum)
}

internal fun parseCpuTemperatureCelsius(text: String): Float? {
    if (text.isBlank()) return null
    var tier1: Float? = null
    var tier2: Float? = null
    var tier3: Float? = null
    for (rawLine in text.lineSequence()) {
        val (labelLower, tempC) = parseCpuTemperatureLine(rawLine) ?: continue
        when (classifyCpuTemperatureTier(labelLower)) {
            1 -> if (tier1 == null) tier1 = tempC
            2 -> if (tier2 == null) tier2 = tempC
            3 -> if (tier3 == null) tier3 = tempC
        }
    }
    return tier1 ?: tier2 ?: tier3
}

private fun parseCpuTemperatureLine(rawLine: String): Pair<String, Float>? {
    val line = rawLine.trim()
    if (line.isEmpty()) return null
    val eqIdx = line.indexOf('=')
    val (rawLabel, rawValue) = when {
        eqIdx > 0 -> line.substring(0, eqIdx) to line.substring(eqIdx + 1)
        line.contains(':') -> {
            val colonIdx = line.lastIndexOf(':')
            if (colonIdx <= 0) return null
            line.substring(0, colonIdx) to line.substring(colonIdx + 1)
        }
        else -> {
            val tokens = line.split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (tokens.size < 2) return null
            tokens.dropLast(1).joinToString(" ") to tokens.last()
        }
    }
    val labelLower = rawLabel.trim().lowercase(Locale.US)
    if (labelLower.isEmpty()) return null
    val rawNumeric = rawValue.trim().toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
    val celsius = if (rawNumeric > CPU_TEMP_MILLIDEGREE_THRESHOLD) rawNumeric / 1000f else rawNumeric
    val validCelsius = celsius.takeIf { it in CPU_TEMP_MIN_C..CPU_TEMP_MAX_C } ?: return null
    return labelLower to validCelsius
}

private fun classifyCpuTemperatureTier(labelLower: String): Int? {
    val hasExcluded = CPU_TEMP_EXCLUDED_TOKENS.any { it in labelLower }
    if (!hasExcluded && CPU_TEMP_TIER_1_TOKENS.any { it in labelLower }) return 1
    if (hasExcluded) return null
    if (CPU_TEMP_TIER_2_TOKENS.any { it in labelLower }) return 2
    if (CPU_TEMP_TIER_3_TOKENS.any { it in labelLower }) return 3
    return null
}

internal fun parseHostTelemetryOutput(rawOutput: String): ParsedHostTelemetry {
    val sections = splitTelemetrySections(rawOutput)
    val osName = sections[TELEMETRY_SECTION_OS]?.lineSequence()?.firstOrNull()?.trim().orEmpty().ifBlank { "Unknown" }

    if (osName.equals("Darwin", ignoreCase = true) ||
        sections.containsKey(TELEMETRY_SECTION_DARWIN_SYSCTL) ||
        sections.containsKey(TELEMETRY_SECTION_DARWIN_VM_STAT)
    ) {
        val (loadAvg, hwMemSize) = parseDarwinSysctl(sections[TELEMETRY_SECTION_DARWIN_SYSCTL].orEmpty())
        val memory = parseDarwinVmStat(sections[TELEMETRY_SECTION_DARWIN_VM_STAT].orEmpty(), hwMemSize)
        val disk = parseDfKilobytesOutput(sections[TELEMETRY_SECTION_DF].orEmpty())
        val net = parseDarwinNetstatIbn(sections[TELEMETRY_SECTION_DARWIN_NETSTAT].orEmpty())
        return ParsedHostTelemetry(
            source = TelemetrySource.REMOTE_DARWIN,
            osName = if (osName == "Unknown") "Darwin" else osName,
            cpuCounters = null,
            loadAverage = loadAvg,
            memory = memory,
            netCounters = net,
            disk = disk,
            gpus = emptyList()
        )
    }

    val cpu = parseProcStatCpuLine(sections[TELEMETRY_SECTION_PROC_STAT].orEmpty())
    val loadAvg = parseLoadAverage(sections[TELEMETRY_SECTION_PROC_LOADAVG].orEmpty())
    val memory = parseProcMeminfo(sections[TELEMETRY_SECTION_PROC_MEMINFO].orEmpty())
    val net = parseProcNetDev(sections[TELEMETRY_SECTION_PROC_NET_DEV].orEmpty())
    val disk = parseDfKilobytesOutput(sections[TELEMETRY_SECTION_DF].orEmpty())
    val gpus = parseNvidiaSmiCsv(sections[TELEMETRY_SECTION_GPU].orEmpty())
    val cpuTemp = parseCpuTemperatureCelsius(sections[TELEMETRY_SECTION_CPU_TEMP].orEmpty())
    val hasLinuxProc = cpu != null || memory != null || loadAvg != null || net != null
    val source = when {
        osName.equals("Linux", ignoreCase = true) || hasLinuxProc -> TelemetrySource.REMOTE_LINUX
        else -> TelemetrySource.REMOTE_UNKNOWN
    }
    return ParsedHostTelemetry(
        source = source,
        osName = osName,
        cpuCounters = cpu,
        loadAverage = loadAvg,
        memory = memory,
        netCounters = net,
        disk = disk,
        gpus = gpus,
        cpuTemperatureC = cpuTemp
    )
}

/**
 * Stateful, session-isolated telemetry accumulator that computes CPU % and network throughput
 * from consecutive counter snapshots while guarding against session switches and counter wraps.
 */
class HostTelemetryTracker(
    private val maxHistorySize: Int = DEFAULT_TELEMETRY_HISTORY_SIZE
) {
    private class SessionTelemetryState(
        var sourceTag: String,
        var previousCpu: CpuCounters? = null,
        var previousNet: NetCounters? = null,
        var previousTimestampMs: Long? = null,
        val cpuHistory: ArrayDeque<Float> = ArrayDeque(),
        val netHistory: ArrayDeque<Double> = ArrayDeque(),
        var latestSnapshot: HostTelemetrySnapshot? = null
    )

    private val lock = Any()
    private val sessions = HashMap<String, SessionTelemetryState>()

    fun recordRemoteOutput(
        sessionId: String,
        rawOutput: String,
        timestampMs: Long,
        hostLabel: String = "ssh",
        sourceTag: String = "ssh:$hostLabel"
    ): HostTelemetrySnapshot {
        val parsed = parseHostTelemetryOutput(rawOutput)
        return recordSample(
            sessionId = sessionId,
            hostLabel = hostLabel,
            parsed = parsed,
            timestampMs = timestampMs,
            sourceTag = sourceTag
        )
    }

    fun recordSample(
        sessionId: String,
        hostLabel: String,
        parsed: ParsedHostTelemetry,
        timestampMs: Long,
        sourceTag: String = "${parsed.source.name}:$hostLabel"
    ): HostTelemetrySnapshot = synchronized(lock) {
        val cap = maxHistorySize.coerceAtLeast(1)
        val state = sessions.getOrPut(sessionId) { SessionTelemetryState(sourceTag = sourceTag) }
        if (state.sourceTag != sourceTag) {
            state.sourceTag = sourceTag
            state.previousCpu = null
            state.previousNet = null
            state.previousTimestampMs = null
            state.cpuHistory.clear()
            state.netHistory.clear()
            state.latestSnapshot = null
        }

        val cpuPercent = computeNextCpuPercent(state, parsed.cpuCounters, cap)
        val (rxRate, txRate) = computeNextNetRates(state, parsed.netCounters, timestampMs, cap)

        val snapshot = HostTelemetrySnapshot(
            sessionId = sessionId,
            source = parsed.source,
            osName = parsed.osName,
            hostLabel = hostLabel,
            cpuPercent = cpuPercent,
            loadAverage = parsed.loadAverage,
            memory = parsed.memory,
            rxBytesPerSec = rxRate,
            txBytesPerSec = txRate,
            disk = parsed.disk,
            gpus = parsed.gpus,
            cpuHistory = state.cpuHistory.toList(),
            netHistoryBytesPerSec = state.netHistory.toList(),
            sampledAtMs = timestampMs,
            cpuTemperatureC = parsed.cpuTemperatureC,
            batteryPercent = parsed.batteryPercent,
            batteryTemperatureC = parsed.batteryTemperatureC
        )
        state.latestSnapshot = snapshot
        snapshot
    }

    private fun computeNextCpuPercent(state: SessionTelemetryState, current: CpuCounters?, cap: Int): Float? {
        if (current == null) {
            state.previousCpu = null
            return null
        }
        val prev = state.previousCpu
        state.previousCpu = current
        if (prev == null) return null

        val deltaTotal = current.totalTicks - prev.totalTicks
        val deltaBusy = current.busyTicks - prev.busyTicks
        if (deltaTotal <= 0L || deltaBusy < 0L || deltaBusy > deltaTotal) {
            // Counter wrapped or host rebooted; baseline has already reset to `current`.
            return null
        }
        val pct = ((deltaBusy.toDouble() / deltaTotal.toDouble()) * 100.0).toFloat().coerceIn(0f, 100f)
        appendCapped(state.cpuHistory, pct, cap)
        return pct
    }

    private fun computeNextNetRates(
        state: SessionTelemetryState,
        current: NetCounters?,
        timestampMs: Long,
        cap: Int
    ): Pair<Double?, Double?> {
        val prev = state.previousNet
        val prevTs = state.previousTimestampMs
        state.previousNet = current
        state.previousTimestampMs = timestampMs

        if (current == null || prev == null || prevTs == null) {
            return null to null
        }
        val dtMs = timestampMs - prevTs
        if (dtMs <= 0L) {
            return null to null
        }
        val deltaRx = current.rxBytes - prev.rxBytes
        val deltaTx = current.txBytes - prev.txBytes
        if (deltaRx < 0L || deltaTx < 0L) {
            // Counter wrapped or interface reset; baseline has already reset to `current`.
            return null to null
        }
        val dtSec = dtMs.toDouble() / 1_000.0
        val rxRate = (deltaRx.toDouble() / dtSec).coerceAtLeast(0.0)
        val txRate = (deltaTx.toDouble() / dtSec).coerceAtLeast(0.0)
        appendCapped(state.netHistory, rxRate + txRate, cap)
        return rxRate to txRate
    }

    private fun <T> appendCapped(deque: ArrayDeque<T>, value: T, cap: Int) {
        deque.addLast(value)
        while (deque.size > cap) {
            deque.removeFirst()
        }
    }

    fun latestSnapshot(sessionId: String): HostTelemetrySnapshot? = synchronized(lock) {
        sessions[sessionId]?.latestSnapshot
    }

    fun clearSession(sessionId: String) {
        synchronized(lock) {
            sessions.remove(sessionId)
        }
    }

    fun pruneSessions(activeSessionIds: Set<String>) {
        synchronized(lock) {
            sessions.keys.retainAll(activeSessionIds)
        }
    }
}

fun formatTelemetryRate(bytesPerSec: Double?): String {
    if (bytesPerSec == null || !bytesPerSec.isFinite() || bytesPerSec < 0.0) return "—"
    return when {
        bytesPerSec < 1024.0 -> "${bytesPerSec.roundToInt()} B/s"
        bytesPerSec < MIB_BYTES -> String.format(Locale.US, "%.1f KB/s", bytesPerSec / 1024.0)
        bytesPerSec < GIB_BYTES -> String.format(Locale.US, "%.1f MB/s", bytesPerSec / MIB_BYTES)
        else -> String.format(Locale.US, "%.2f GB/s", bytesPerSec / GIB_BYTES)
    }
}

fun formatTelemetryRateCompact(bytesPerSec: Double?): String {
    if (bytesPerSec == null || !bytesPerSec.isFinite() || bytesPerSec < 0.0) return "—"
    return when {
        bytesPerSec < 1024.0 -> "${bytesPerSec.roundToInt()}B"
        bytesPerSec < MIB_BYTES -> String.format(Locale.US, "%.0fK", bytesPerSec / 1024.0)
        bytesPerSec < GIB_BYTES -> String.format(Locale.US, "%.1fM", bytesPerSec / MIB_BYTES)
        else -> String.format(Locale.US, "%.1fG", bytesPerSec / GIB_BYTES)
    }
}

fun formatMemoryGib(bytes: Long?): String {
    if (bytes == null || bytes < 0L) return "—"
    val gib = bytes.toDouble() / GIB_BYTES
    return if (gib >= 100.0) {
        String.format(Locale.US, "%.0f GiB", gib)
    } else if (gib >= 10.0) {
        String.format(Locale.US, "%.1f GiB", gib)
    } else {
        String.format(Locale.US, "%.2f GiB", gib)
    }
}

fun formatMemoryRatioCompact(usedBytes: Long, totalBytes: Long): String {
    if (totalBytes <= 0L) return "—"
    val usedGib = usedBytes.coerceAtLeast(0L).toDouble() / GIB_BYTES
    val totalGib = totalBytes.toDouble() / GIB_BYTES
    val usedFmt = if (usedGib >= 10.0) "%.1f" else "%.2f"
    val totalFmt = if (totalGib >= 10.0) "%.1f" else "%.2f"
    return String.format(Locale.US, "$usedFmt/$totalFmt G", usedGib, totalGib)
}

fun formatTelemetryPercent(value: Float?): String {
    if (value == null || !value.isFinite()) return "—"
    return "${value.coerceIn(0f, 100f).roundToInt()}%"
}

fun formatLoadAverage(load: LoadAverage?, includeAll: Boolean = false): String {
    if (load == null) return "—"
    return if (includeAll && load.fiveMin != null && load.fifteenMin != null) {
        String.format(Locale.US, "%.2f %.2f %.2f", load.oneMin, load.fiveMin, load.fifteenMin)
    } else {
        String.format(Locale.US, "%.2f", load.oneMin)
    }
}

fun formatTemperatureCelsius(tempC: Float?): String {
    if (tempC == null || !tempC.isFinite()) return "—"
    return "${tempC.roundToInt()}°C"
}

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
    val memory = runCatching {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        if (am != null) {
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
        } else {
            null
        }
    }.getOrNull()

    val disk = runCatching {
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

    val loadAvg = runCatching {
        val file = File("/proc/loadavg")
        if (file.canRead()) parseLoadAverage(file.readText()) else null
    }.getOrNull()

    val cpu = runCatching {
        val file = File("/proc/stat")
        if (file.canRead()) {
            file.bufferedReader().use { reader ->
                val firstLine = reader.readLine()
                if (firstLine != null) parseProcStatCpuLine(firstLine) else null
            }
        } else {
            null
        }
    }.getOrNull()

    val net = runCatching {
        val rx = TrafficStats.getTotalRxBytes()
        val tx = TrafficStats.getTotalTxBytes()
        val unsupported = TrafficStats.UNSUPPORTED.toLong()
        if (rx != unsupported && tx != unsupported && rx >= 0L && tx >= 0L) {
            NetCounters(rxBytes = rx, txBytes = tx)
        } else {
            null
        }
    }.getOrNull()

    val (batteryPercent, batteryTemperatureC) = readLocalBatteryTelemetry(context)
    val cpuTemperatureC = parseCpuTemperatureCelsius(collectThermalZonesCpuTempText())

    return ParsedHostTelemetry(
        source = TelemetrySource.LOCAL_SANDBOX,
        osName = "Android ${Build.VERSION.RELEASE ?: ""}".trim(),
        cpuCounters = cpu,
        loadAverage = loadAvg,
        memory = memory,
        netCounters = net,
        disk = disk,
        gpus = emptyList(),
        cpuTemperatureC = cpuTemperatureC,
        batteryPercent = batteryPercent,
        batteryTemperatureC = batteryTemperatureC
    )
}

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

internal fun buildSshSourceTag(userName: String?, host: String?, port: Int, identityHash: Int): String =
    "ssh:${userName.orEmpty()}@${host.orEmpty()}:$port#$identityHash"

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
            val sourceTag = buildSshSourceTag(activeSsh)
            val result = session.execOutOfBand(
                command = buildHostTelemetryCommand(),
                timeoutMs = TELEMETRY_SSH_TIMEOUT_MS
            )
            result.mapCatching { output ->
                check(
                    session.activeTransportSession === activeSsh && session.state.value == ConnectionState.CONNECTED
                ) {
                    "SSH 会话状态已切换"
                }
                if (output.isBlank()) {
                    throw IllegalStateException("远端未返回监控数据")
                }
                val parsed = parseHostTelemetryOutput(output)
                val hasAnyMetric = parsed.cpuCounters != null ||
                    parsed.loadAverage != null ||
                    parsed.memory != null ||
                    parsed.netCounters != null ||
                    parsed.disk != null ||
                    parsed.gpus.isNotEmpty() ||
                    parsed.cpuTemperatureC != null
                if (!hasAnyMetric) {
                    throw IllegalStateException("未解析到监控指标")
                }
                val hostLabel = resolveTelemetryHostLabel(session)
                tracker.recordSample(
                    sessionId = session.id,
                    hostLabel = hostLabel,
                    parsed = parsed,
                    timestampMs = monotonicNowMs,
                    sourceTag = sourceTag
                )
            }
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
        connState == ConnectionState.CONNECTING -> {
            Result.failure(IllegalStateException("正在连接 SSH..."))
        }
        else -> {
            Result.failure(IllegalStateException("会话未连接"))
        }
    }
}
