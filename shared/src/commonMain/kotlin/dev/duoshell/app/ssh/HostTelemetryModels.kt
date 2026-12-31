/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ssh

import dev.duoshell.app.platform.SharedLock
import dev.duoshell.app.platform.sharedSynchronized

const val TELEMETRY_POLL_INTERVAL_MS = 4_000L
const val LOCAL_TELEMETRY_POLL_INTERVAL_MS = 5_000L
const val LOCAL_ANDROID_SESSION_KEY = "__local_android__"
const val TELEMETRY_SSH_TIMEOUT_MS = 6_000L
const val DEFAULT_TELEMETRY_HISTORY_SIZE = 30

const val TELEMETRY_SECTION_OS = "===OS==="
const val TELEMETRY_SECTION_PROC_STAT = "===PROC_STAT==="
const val TELEMETRY_SECTION_PROC_LOADAVG = "===PROC_LOADAVG==="
const val TELEMETRY_SECTION_PROC_MEMINFO = "===PROC_MEMINFO==="
const val TELEMETRY_SECTION_PROC_NET_DEV = "===PROC_NET_DEV==="
const val TELEMETRY_SECTION_DF = "===DF==="
const val TELEMETRY_SECTION_GPU = "===GPU==="
const val TELEMETRY_SECTION_CPU_TEMP = "===CPU_TEMP==="
const val TELEMETRY_SECTION_DARWIN_SYSCTL = "===DARWIN_SYSCTL==="
const val TELEMETRY_SECTION_DARWIN_VM_STAT = "===DARWIN_VM_STAT==="
const val TELEMETRY_SECTION_DARWIN_NETSTAT = "===DARWIN_NETSTAT==="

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
 * Thread-safe, session-isolated telemetry accumulator computing CPU % and network throughput
 * from consecutive counter snapshots while guarding against session switches and counter wraps.
 */
class HostTelemetryTracker(
    private val maxHistorySize: Int = DEFAULT_TELEMETRY_HISTORY_SIZE
) {
    private class SessionTelemetryState(var sourceTag: String) {
        var previousCpu: CpuCounters? = null
        var previousNet: NetCounters? = null
        var previousTimestampMs: Long? = null
        val cpuHistory: ArrayDeque<Float> = ArrayDeque()
        val netHistory: ArrayDeque<Double> = ArrayDeque()
        var latestSnapshot: HostTelemetrySnapshot? = null
    }

    private val lock = SharedLock()
    private val sessions = HashMap<String, SessionTelemetryState>()

    fun recordRemoteOutput(
        sessionId: String,
        rawOutput: String,
        timestampMs: Long,
        hostLabel: String = "ssh",
        sourceTag: String = "ssh:$hostLabel"
    ): HostTelemetrySnapshot = recordSample(
        sessionId = sessionId,
        hostLabel = hostLabel,
        parsed = parseHostTelemetryOutput(rawOutput),
        timestampMs = timestampMs,
        sourceTag = sourceTag
    )

    fun recordSample(
        sessionId: String,
        hostLabel: String,
        parsed: ParsedHostTelemetry,
        timestampMs: Long,
        sourceTag: String = "${parsed.source.name}:$hostLabel"
    ): HostTelemetrySnapshot = sharedSynchronized(lock) {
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

    fun latestSnapshot(sessionId: String): HostTelemetrySnapshot? = sharedSynchronized(lock) {
        sessions[sessionId]?.latestSnapshot
    }

    fun clearSession(sessionId: String) {
        sharedSynchronized(lock) {
            sessions.remove(sessionId)
        }
    }

    fun pruneSessions(activeSessionIds: Set<String>) {
        sharedSynchronized(lock) {
            sessions.keys.retainAll(activeSessionIds)
        }
    }

    private fun computeNextCpuPercent(state: SessionTelemetryState, current: CpuCounters?, cap: Int): Float? {
        val prev = state.previousCpu
        state.previousCpu = current
        val deltaTotal = if (current != null && prev != null) current.totalTicks - prev.totalTicks else 0L
        val deltaBusy = if (current != null && prev != null) current.busyTicks - prev.busyTicks else 0L
        val valid = current != null && prev != null && deltaTotal > 0L && deltaBusy in 0L..deltaTotal
        if (!valid) return null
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
        val dtMs = if (prevTs != null) timestampMs - prevTs else 0L
        val deltaRx = if (current != null && prev != null) current.rxBytes - prev.rxBytes else -1L
        val deltaTx = if (current != null && prev != null) current.txBytes - prev.txBytes else -1L
        val valid = current != null && prev != null && dtMs > 0L && deltaRx >= 0L && deltaTx >= 0L
        if (!valid) return null to null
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
}
