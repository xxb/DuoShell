/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import dev.duoshell.app.ssh.GpuTelemetry
import dev.duoshell.app.ssh.HostTelemetrySnapshot
import dev.duoshell.app.ssh.MemoryStats
import dev.duoshell.app.ssh.TelemetrySource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrbitalTelemetryAdapterTest {
    @Test
    fun `passive telemetry mapping extracts host ratios and falls back safely on null`() {
        val nullFeed = (null as HostTelemetrySnapshot?).toOrbitalFeed()
        assertFalse(nullFeed.hasLiveTelemetry)
        assertEquals(0f, nullFeed.cpuRatio, 0.0001f)

        val liveSnap = HostTelemetrySnapshot(
            sessionId = "s-1",
            source = TelemetrySource.REMOTE_LINUX,
            osName = "Linux",
            hostLabel = "node-a",
            cpuPercent = 75f,
            loadAverage = null,
            memory = MemoryStats(usedBytes = 80L, totalBytes = 100L, availableBytes = 20L),
            rxBytesPerSec = 2_000_000.0,
            txBytesPerSec = 500_000.0,
            disk = null,
            gpus = listOf(
                GpuTelemetry(0, utilizationPercent = 90f, null, null, null),
                GpuTelemetry(1, utilizationPercent = 40f, null, null, null)
            ),
            cpuHistory = emptyList(),
            netHistoryBytesPerSec = emptyList(),
            sampledAtMs = 1_000L
        )
        val liveFeed = liveSnap.toOrbitalFeed()
        assertTrue(liveFeed.hasLiveTelemetry)
        assertEquals(0.75f, liveFeed.cpuRatio, 0.0001f)
        assertEquals(0.80f, liveFeed.memRatio, 0.0001f)
        assertEquals(0.50f, liveFeed.netRatio, 0.0001f)
        assertEquals(0.90f, liveFeed.gpuRatio, 0.0001f)
    }
}
