/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import androidx.lifecycle.Lifecycle
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.settings.IdleProtectionStage
import dev.duoshell.app.ui.components.HostTelemetryState
import dev.duoshell.app.ui.components.TelemetryLayoutMode
import dev.duoshell.app.ui.components.TelemetryTargetMode
import dev.duoshell.app.ui.components.computeSparklinePoints
import dev.duoshell.app.ui.components.isTelemetryPollingEnabled
import dev.duoshell.app.ui.components.resolveBatteryColor
import dev.duoshell.app.ui.components.resolveCompactTrailingBatteryAndDiskLabel
import dev.duoshell.app.ui.components.resolveStandardCpuTemperatureLabel
import dev.duoshell.app.ui.components.resolveTelemetryActiveTarget
import dev.duoshell.app.ui.components.resolveTelemetryLayoutMode
import dev.duoshell.app.ui.components.resolveTelemetryPanelTargetTitle
import dev.duoshell.app.ui.components.resolveTemperatureColor
import dev.duoshell.app.ui.components.resolveUltraCompactDisplayModel
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HostTelemetryTest {

    @Test
    fun buildHostTelemetryCommandWrapsPosixShWithNoSingleQuotesOrBackslashes() {
        val cmd = buildHostTelemetryCommand()
        assertTrue(cmd.startsWith("/bin/sh -c '"))
        assertTrue(cmd.endsWith("'"))
        val inner = cmd.removePrefix("/bin/sh -c '").removeSuffix("'")
        assertFalse("Inner script must not contain single quotes for fish shell compatibility", inner.contains('\''))
        assertFalse("Inner script must not contain backslashes for fish shell compatibility", inner.contains('\\'))

        val shells = listOf("/bin/sh", "/usr/bin/fish", "/bin/bash", "/usr/bin/zsh")
            .filter { File(it).canExecute() }
        for (shellPath in shells) {
            val execProc = ProcessBuilder(shellPath, "-c", cmd)
                .redirectErrorStream(true)
                .start()
            val stdout = execProc.inputStream.bufferedReader().readText()
            assertTrue("Shell $shellPath timed out", execProc.waitFor(5, TimeUnit.SECONDS))
            assertEquals("Shell execution via $shellPath failed: $stdout", 0, execProc.exitValue())
            val parsed = parseHostTelemetryOutput(stdout)
            assertNotNull("Expected parsed memory stats from $shellPath output", parsed.memory)
            assertNotNull("Expected parsed disk stats from $shellPath output", parsed.disk)
        }
    }

    @Test
    fun parsesFullLinuxProcAndNvidiaSmiOutput() {
        val sample = """
            ===OS===
            Linux
            ===PROC_STAT===
            cpu  1000 50 400 8000 100 20 30 0 10 0
            ===PROC_LOADAVG===
            1.25 0.90 0.75 3/512 9876
            ===PROC_MEMINFO===
            MemTotal:       16777216 kB
            MemFree:         2097152 kB
            MemAvailable:    8388608 kB
            Buffers:          524288 kB
            Cached:          4194304 kB
            ===PROC_NET_DEV===
            Inter-|   Receive                                                |  Transmit
             face |bytes    packets errs drop fifo frame compressed multicast|bytes    packets errs drop fifo colls carrier compressed
                lo: 9999999   1000    0    0    0     0          0         0  9999999   1000    0    0    0     0       0          0
              eth0:104857600   5000    0    0    0     0          0         0 52428800   3000    0    0    0     0       0          0
             wlan0:   524288    200    0    0    0     0          0         0   262144    100    0    0    0     0       0          0
            ===DF===
            Filesystem     1024-blocks      Used Available Capacity Mounted on
            /dev/nvme0n1p2   104857600  41943040  57671680      43% /
            ===GPU===
            68, 12288, 24576, 71
            12, 1024, 24576, [N/A]
        """.trimIndent()

        val parsed = parseHostTelemetryOutput(sample)
        assertEquals(TelemetrySource.REMOTE_LINUX, parsed.source)
        assertEquals("Linux", parsed.osName)

        // CPU: busy = 1000+50+400+20+30+0 = 1500; idle = 8000+100 = 8100; total = 9600
        assertEquals(CpuCounters(busyTicks = 1500L, totalTicks = 9600L), parsed.cpuCounters)

        assertNotNull(parsed.loadAverage)
        assertEquals(1.25f, parsed.loadAverage!!.oneMin, 0.001f)
        assertEquals(0.90f, parsed.loadAverage!!.fiveMin!!, 0.001f)
        assertEquals(0.75f, parsed.loadAverage!!.fifteenMin!!, 0.001f)

        // MemAvailable preferred: total 16 GiB, available 8 GiB, used 8 GiB
        assertNotNull(parsed.memory)
        assertEquals(16L * 1024L * 1024L * 1024L, parsed.memory!!.totalBytes)
        assertEquals(8L * 1024L * 1024L * 1024L, parsed.memory!!.usedBytes)
        assertEquals(50f, parsed.memory!!.usedPercent, 0.01f)

        // Net excludes `lo` and sums eth0 + wlan0 (including no-space colon after eth0)
        assertEquals(
            NetCounters(
                rxBytes = 104_857_600L + 524_288L,
                txBytes = 52_428_800L + 262_144L
            ),
            parsed.netCounters
        )

        assertNotNull(parsed.disk)
        assertEquals("/", parsed.disk!!.mountPoint)
        assertEquals(104_857_600L * 1024L, parsed.disk!!.totalBytes)
        assertEquals(41_943_040L * 1024L, parsed.disk!!.usedBytes)
        assertEquals(43f, parsed.disk!!.usedPercent, 0.01f)

        assertEquals(2, parsed.gpus.size)
        assertEquals(68f, parsed.gpus[0].utilizationPercent!!, 0.01f)
        assertEquals(12288.0, parsed.gpus[0].memoryUsedMiB!!, 0.01)
        assertEquals(24576.0, parsed.gpus[0].memoryTotalMiB!!, 0.01)
        assertEquals(71f, parsed.gpus[0].temperatureC!!, 0.01f)
        assertEquals(50f, parsed.gpus[0].memoryUsedPercent!!, 0.01f)

        assertEquals(12f, parsed.gpus[1].utilizationPercent!!, 0.01f)
        assertNull(parsed.gpus[1].temperatureC)
    }

    @Test
    fun fallsBackToMemFreePlusBuffersPlusCachedWhenMemAvailableMissing() {
        val meminfo = """
            MemTotal:       8388608 kB
            MemFree:        1048576 kB
            Buffers:         524288 kB
            Cached:         2621440 kB
        """.trimIndent()

        val stats = parseProcMeminfo(meminfo)
        assertNotNull(stats)
        // Available = 1048576 + 524288 + 2621440 = 4194304 kB = 4 GiB out of 8 GiB -> 50% used
        assertEquals(4194304L * 1024L, stats!!.availableBytes)
        assertEquals(4194304L * 1024L, stats.usedBytes)
        assertEquals(50f, stats.usedPercent, 0.01f)
    }

    @Test
    fun parsesWrappedTwoLineDfAndIgnoresBrokenNvidiaSmiErrors() {
        val wrappedDf = """
            Filesystem           1K-blocks      Used Available Use% Mounted on
            /dev/mapper/ubuntu--vg-ubuntu--lv
                                 209715200 104857600  94371840  53% /
        """.trimIndent()
        val disk = parseDfKilobytesOutput(wrappedDf)
        assertNotNull(disk)
        assertEquals(209715200L * 1024L, disk!!.totalBytes)
        assertEquals(104857600L * 1024L, disk.usedBytes)
        assertEquals(53f, disk.usedPercent, 0.01f)

        assertTrue(parseNvidiaSmiCsv("").isEmpty())
        assertTrue(
            parseNvidiaSmiCsv("NVIDIA-SMI has failed because it couldn't communicate with the NVIDIA driver.").isEmpty()
        )
    }

    @Test
    fun parsesDarwinFallbackOutputCleanly() {
        val darwin = """
            ===OS===
            Darwin
            ===DARWIN_SYSCTL===
            { 2.15 1.84 1.62 }
            17179869184
            ===DARWIN_VM_STAT===
            Mach Virtual Memory Statistics: (page size of 16384 bytes)
            Pages free:                               100000.
            Pages active:                             300000.
            Pages inactive:                           200000.
            Pages speculative:                         10000.
            Pages wired down:                         150000.
            Pages occupied by compressor:              74288.
            ===DF===
            Filesystem   1024-blocks      Used Available Capacity  Mounted on
            /dev/disk3s1   482797652 241398826 220000000    52%    /
            ===DARWIN_NETSTAT===
            Name       Mtu   Network       Address            Ipkts Ierrs     Ibytes    Opkts Oerrs     Obytes  Coll
            lo0        16384 <Link#1>                        100000     0   50000000   100000     0   50000000     0
            en0        1500  <Link#4>      aa:bb:cc:dd:ee:ff 200000     0  400000000   150000     0  120000000     0
            en0        1500  192.168.1     192.168.1.50      190000     -  390000000   145000     -  115000000     -
            utun0      1380  <Link#8>                          1000     0    1000000      800     0     500000     0
        """.trimIndent()

        val parsed = parseHostTelemetryOutput(darwin)
        assertEquals(TelemetrySource.REMOTE_DARWIN, parsed.source)
        assertEquals("Darwin", parsed.osName)
        assertNull(parsed.cpuCounters)
        assertEquals(2.15f, parsed.loadAverage!!.oneMin, 0.001f)
        assertEquals(1.84f, parsed.loadAverage!!.fiveMin!!, 0.001f)
        assertEquals(1.62f, parsed.loadAverage!!.fifteenMin!!, 0.001f)

        // hw.memsize = 16 GiB, active(300k) + wired(150k) + compressor(74288) = 524288 pages * 16384 = 8 GiB used
        assertNotNull(parsed.memory)
        assertEquals(17179869184L, parsed.memory!!.totalBytes)
        assertEquals(524288L * 16384L, parsed.memory!!.usedBytes)
        assertEquals(50f, parsed.memory!!.usedPercent, 0.1f)

        // Netstat uses <Link#> rows only, excludes lo0, and handles blank Address on utun0
        assertEquals(
            NetCounters(rxBytes = 401_000_000L, txBytes = 120_500_000L),
            parsed.netCounters
        )
        assertNotNull(parsed.disk)
        assertEquals(52f, parsed.disk!!.usedPercent, 0.01f)
    }

    @Test
    fun computesDeltaCpuAndNetRatesWithSessionIsolationAndCounterWrapProtection() {
        val tracker = HostTelemetryTracker(maxHistorySize = 30)

        fun linuxSample(busy: Long, total: Long, rx: Long, tx: Long) = ParsedHostTelemetry(
            source = TelemetrySource.REMOTE_LINUX,
            osName = "Linux",
            cpuCounters = CpuCounters(busyTicks = busy, totalTicks = total),
            netCounters = NetCounters(rxBytes = rx, txBytes = tx)
        )

        // 1. First frame for session A establishes baseline -> null delta rates
        val a1 = tracker.recordSample(
            "sess-A",
            "host-a",
            linuxSample(1000, 10000, 1_000_000L, 500_000L),
            timestampMs = 1_000L
        )
        assertNull(a1.cpuPercent)
        assertNull(a1.rxBytesPerSec)
        assertNull(a1.txBytesPerSec)
        assertTrue(a1.cpuHistory.isEmpty())
        assertTrue(a1.netHistoryBytesPerSec.isEmpty())

        // 2. Second frame for session A (+4s): deltaBusy = 200, deltaTotal = 1000 -> 20%; dRx = 40_000 -> 10_000 B/s
        val a2 = tracker.recordSample(
            "sess-A",
            "host-a",
            linuxSample(1200, 11000, 1_040_000L, 520_000L),
            timestampMs = 5_000L
        )
        assertEquals(20f, a2.cpuPercent!!, 0.01f)
        assertEquals(10_000.0, a2.rxBytesPerSec!!, 0.01)
        assertEquals(5_000.0, a2.txBytesPerSec!!, 0.01)
        assertEquals(listOf(20f), a2.cpuHistory)
        assertEquals(listOf(15_000.0), a2.netHistoryBytesPerSec)

        // 3. Switch to session B with much smaller counters -> MUST NOT produce negative values or use A's baseline
        val b1 = tracker.recordSample("sess-B", "host-b", linuxSample(50, 500, 100L, 50L), timestampMs = 6_000L)
        assertNull(b1.cpuPercent)
        assertNull(b1.rxBytesPerSec)
        assertNull(b1.txBytesPerSec)
        assertTrue(b1.cpuHistory.isEmpty())

        // 4. Session B second frame (+2s) computes against B1 baseline only
        val b2 = tracker.recordSample("sess-B", "host-b", linuxSample(150, 700, 2_100L, 1_050L), timestampMs = 8_000L)
        assertEquals(50f, b2.cpuPercent!!, 0.01f)
        assertEquals(1_000.0, b2.rxBytesPerSec!!, 0.01)
        assertEquals(500.0, b2.txBytesPerSec!!, 0.01)

        // 5. Counter wrap / negative delta on session A resets baseline cleanly without negative rates
        val aWrap = tracker.recordSample(
            "sess-A",
            "host-a",
            linuxSample(100, 1000, 5_000L, 2_000L),
            timestampMs = 9_000L
        )
        assertNull(aWrap.cpuPercent)
        assertNull(aWrap.rxBytesPerSec)
        assertNull(aWrap.txBytesPerSec)
        assertEquals(1, aWrap.cpuHistory.size) // no bogus 0 or negative pushed

        // 6. Frame after wrap recovers cleanly from new baseline
        val aRecover = tracker.recordSample(
            "sess-A",
            "host-a",
            linuxSample(300, 1500, 15_000L, 7_000L),
            timestampMs = 11_000L
        )
        assertEquals(40f, aRecover.cpuPercent!!, 0.01f)
        assertEquals(5_000.0, aRecover.rxBytesPerSec!!, 0.01)
        assertEquals(2_500.0, aRecover.txBytesPerSec!!, 0.01)

        // 7. Inline SSH transition on same sessionId (different sourceTag) resets baseline & history
        val inlineSsh = tracker.recordSample(
            sessionId = "sess-A",
            hostLabel = "gpu@box",
            parsed = linuxSample(10, 100, 500L, 500L),
            timestampMs = 12_000L,
            sourceTag = buildSshSourceTag("gpu", "box", 22, 1001)
        )
        assertNull(inlineSsh.cpuPercent)
        assertNull(inlineSsh.rxBytesPerSec)
        assertTrue(inlineSsh.cpuHistory.isEmpty())
    }

    @Test
    fun preservesBaselineAndHistoryWhenHostLabelChangesForSameSourceTag() {
        val tracker = HostTelemetryTracker(maxHistorySize = 30)
        val stableSourceTag = buildSshSourceTag(
            userName = "alice",
            host = "gpu-node.internal",
            port = 22,
            identityHash = 424242
        )

        fun linuxSample(busy: Long, total: Long, rx: Long, tx: Long) = ParsedHostTelemetry(
            source = TelemetrySource.REMOTE_LINUX,
            osName = "Linux",
            cpuCounters = CpuCounters(busyTicks = busy, totalTicks = total),
            netCounters = NetCounters(rxBytes = rx, txBytes = tx)
        )

        val f1 = tracker.recordSample(
            sessionId = "local-1",
            hostLabel = "alice@gpu-node.internal",
            parsed = linuxSample(100, 1000, 10_000L, 5_000L),
            timestampMs = 1_000L,
            sourceTag = stableSourceTag
        )
        assertNull(f1.cpuPercent)
        assertEquals("alice@gpu-node.internal", f1.hostLabel)

        val f2 = tracker.recordSample(
            sessionId = "local-1",
            hostLabel = "alice@gpu-node.internal: ~/repo",
            parsed = linuxSample(300, 2000, 14_000L, 7_000L),
            timestampMs = 3_000L,
            sourceTag = stableSourceTag
        )
        assertEquals(20f, f2.cpuPercent!!, 0.01f)
        assertEquals(2_000.0, f2.rxBytesPerSec!!, 0.01)
        assertEquals(1_000.0, f2.txBytesPerSec!!, 0.01)
        assertEquals(listOf(20f), f2.cpuHistory)
        assertEquals(listOf(3_000.0), f2.netHistoryBytesPerSec)
        assertEquals("alice@gpu-node.internal: ~/repo", f2.hostLabel)

        // Subsequent OSC title update changes hostLabel again, yet same sourceTag preserves baseline & history
        val f3 = tracker.recordSample(
            sessionId = "local-1",
            hostLabel = "vim train.py",
            parsed = linuxSample(800, 3000, 22_000L, 11_000L),
            timestampMs = 5_000L,
            sourceTag = stableSourceTag
        )
        assertEquals(50f, f3.cpuPercent!!, 0.01f)
        assertEquals(4_000.0, f3.rxBytesPerSec!!, 0.01)
        assertEquals(2_000.0, f3.txBytesPerSec!!, 0.01)
        assertEquals(listOf(20f, 50f), f3.cpuHistory)
        assertEquals(listOf(3_000.0, 6_000.0), f3.netHistoryBytesPerSec)
        assertEquals("vim train.py", f3.hostLabel)

        // New SSH Session instance to same user@host:port has distinct identityHash -> resets cleanly
        val reconnectTag = buildSshSourceTag(
            userName = "alice",
            host = "gpu-node.internal",
            port = 22,
            identityHash = 999999
        )
        val f4 = tracker.recordSample(
            sessionId = "local-1",
            hostLabel = "alice@gpu-node.internal",
            parsed = linuxSample(50, 500, 1_000L, 500L),
            timestampMs = 7_000L,
            sourceTag = reconnectTag
        )
        assertNull(f4.cpuPercent)
        assertNull(f4.rxBytesPerSec)
        assertTrue(f4.cpuHistory.isEmpty())
        assertTrue(f4.netHistoryBytesPerSec.isEmpty())
    }

    @Test
    fun capsHistoryRingBufferAtThirtySamples() {
        val tracker = HostTelemetryTracker(maxHistorySize = 30)
        var busy = 0L
        var total = 0L
        var rx = 0L
        var tx = 0L
        var latest: HostTelemetrySnapshot? = null
        for (i in 0 until 36) {
            busy += (i + 1) * 10L
            total += 1000L
            rx += 1000L * (i + 1)
            tx += 500L * (i + 1)
            latest = tracker.recordSample(
                sessionId = "ring",
                hostLabel = "ring-host",
                parsed = ParsedHostTelemetry(
                    source = TelemetrySource.REMOTE_LINUX,
                    osName = "Linux",
                    cpuCounters = CpuCounters(busy, total),
                    netCounters = NetCounters(rx, tx)
                ),
                timestampMs = (i + 1) * 1_000L
            )
        }
        assertNotNull(latest)
        assertEquals(30, latest!!.cpuHistory.size)
        assertEquals(30, latest.netHistoryBytesPerSec.size)
        // Oldest 5 deltas (i=1..5 -> 2%,3%,4%,5%,6%) evicted; remaining start at i=6 -> 7% up to 36%
        assertEquals(7f, latest.cpuHistory.first(), 0.05f)
        assertEquals(36f, latest.cpuHistory.last(), 0.05f)
    }

    @Test
    fun formatsRatesMemoryPercentAndLoadCorrectly() {
        assertEquals("—", formatTelemetryRate(null))
        assertEquals("—", formatTelemetryRate(Double.NaN))
        assertEquals("—", formatTelemetryRate(-5.0))
        assertEquals("0 B/s", formatTelemetryRate(0.0))
        assertEquals("512 B/s", formatTelemetryRate(512.0))
        assertEquals("1.0 KB/s", formatTelemetryRate(1024.0))
        assertEquals("2.5 MB/s", formatTelemetryRate(2.5 * 1024.0 * 1024.0))
        assertEquals("1.50 GB/s", formatTelemetryRate(1.5 * 1024.0 * 1024.0 * 1024.0))

        assertEquals("—", formatTelemetryRateCompact(null))
        assertEquals("500B", formatTelemetryRateCompact(500.0))
        assertEquals("12K", formatTelemetryRateCompact(12.0 * 1024.0))
        assertEquals("3.4M", formatTelemetryRateCompact(3.4 * 1024.0 * 1024.0))

        assertEquals("—", formatMemoryGib(null))
        assertEquals("0.50 GiB", formatMemoryGib(512L * 1024L * 1024L))
        assertEquals("8.00 GiB", formatMemoryGib(8L * 1024L * 1024L * 1024L))
        assertEquals("16.0 GiB", formatMemoryGib(16L * 1024L * 1024L * 1024L))

        assertEquals("—", formatTelemetryPercent(null))
        assertEquals("68%", formatTelemetryPercent(67.6f))
        assertEquals("100%", formatTelemetryPercent(135f))

        assertEquals("—", formatLoadAverage(null))
        assertEquals("0.42", formatLoadAverage(LoadAverage(0.42f, 0.35f, 0.28f)))
        assertEquals("0.42 0.35 0.28", formatLoadAverage(LoadAverage(0.42f, 0.35f, 0.28f), includeAll = true))
    }

    @Test
    fun pollingGateHonorsVisibilityOledStageAndLifecycle() {
        assertTrue(
            isTelemetryPollingEnabled(
                isTelemetryVisible = true,
                protectionStage = IdleProtectionStage.ACTIVE,
                lifecycleState = Lifecycle.State.STARTED
            )
        )
        assertTrue(
            isTelemetryPollingEnabled(
                isTelemetryVisible = true,
                protectionStage = IdleProtectionStage.ACTIVE,
                lifecycleState = Lifecycle.State.RESUMED
            )
        )
        // Must pause when telemetry slot is hidden/switched away
        assertFalse(
            isTelemetryPollingEnabled(
                isTelemetryVisible = false,
                protectionStage = IdleProtectionStage.ACTIVE,
                lifecycleState = Lifecycle.State.RESUMED
            )
        )
        // Must pause during Stage 2 OLED deck dimming and Stage 3 screensaver
        assertFalse(
            isTelemetryPollingEnabled(
                isTelemetryVisible = true,
                protectionStage = IdleProtectionStage.DECK_DIMMED,
                lifecycleState = Lifecycle.State.RESUMED
            )
        )
        assertFalse(
            isTelemetryPollingEnabled(
                isTelemetryVisible = true,
                protectionStage = IdleProtectionStage.SCREENSAVER,
                lifecycleState = Lifecycle.State.RESUMED
            )
        )
        // Must pause when app moves to background (< STARTED)
        assertFalse(
            isTelemetryPollingEnabled(
                isTelemetryVisible = true,
                protectionStage = IdleProtectionStage.ACTIVE,
                lifecycleState = Lifecycle.State.CREATED
            )
        )
    }

    @Test
    fun resolvesAdaptiveLayoutModesAndSparklineGeometry() {
        assertEquals(TelemetryLayoutMode.ULTRA_COMPACT, resolveTelemetryLayoutMode(60f))
        assertEquals(TelemetryLayoutMode.COMPACT, resolveTelemetryLayoutMode(90f))
        assertEquals(TelemetryLayoutMode.COMPACT, resolveTelemetryLayoutMode(125f))
        assertEquals(TelemetryLayoutMode.STANDARD, resolveTelemetryLayoutMode(150f))
        assertEquals(TelemetryLayoutMode.STANDARD, resolveTelemetryLayoutMode(260f))

        assertTrue(computeSparklinePoints(emptyList(), 100f, 30f).isEmpty())
        val pts = computeSparklinePoints(
            values = listOf(0f, 50f, 100f),
            widthPx = 290f,
            heightPx = 100f,
            fixedMax = 100f,
            maxSlots = 30
        )
        assertEquals(3, pts.size)
        // Right-anchored: last point hits widthPx (290), earlier points step left by 10px per slot
        assertEquals(270f, pts[0].x, 0.01f)
        assertEquals(280f, pts[1].x, 0.01f)
        assertEquals(290f, pts[2].x, 0.01f)
        assertTrue(pts[0].y > pts[1].y)
        assertTrue(pts[1].y > pts[2].y)
    }

    @Test
    fun buildHostTelemetryCommandIncludesCpuTempSectionAndParsesTieredCpuTemperatures() {
        val cmd = buildHostTelemetryCommand()
        assertTrue(cmd.contains(TELEMETRY_SECTION_CPU_TEMP))

        // Tier 1 beats Tier 2 and Tier 3 even when appearing later
        val tier1Wins = """
            tz:acpitz=41000
            tz:gpu-thermal=78000
            tz:cpu-0-0=52000
            hw:k10temp:Tctl=64500
        """.trimIndent()
        assertEquals(64.5f, parseCpuTemperatureCelsius(tier1Wins)!!, 0.01f)

        // Tier 2 beats Tier 3 while excluding gpu/wifi/wlan/modem/batt/chg/usb/skin/nvme
        val tier2ExcludesAndBeatsTier3 = """
            tz:acpitz=43000
            tz:gpu-usr=74000
            tz:wifi-tz=68000
            tz:wlan=66000
            tz:modem-lte=65000
            tz:battery=35000
            tz:chg-therm=42000
            tz:usb-therm=40000
            tz:skin-therm=39000
            hw:nvme:Composite=55000
            tz:tsens_tz_sensor2=53.5
        """.trimIndent()
        assertEquals(53.5f, parseCpuTemperatureCelsius(tier2ExcludesAndBeatsTier3)!!, 0.01f)

        // Tier 3 fallback when only acpitz is valid, skipping invalid 0/-40000/180000 readings
        val tier3WithOutOfRangeSkip = """
            tz:x86_pkg_temp=0
            tz:coretemp=-40000
            tz:cpu-thermal=180000
            tz:acpitz=44000
        """.trimIndent()
        assertEquals(44f, parseCpuTemperatureCelsius(tier3WithOutOfRangeSkip)!!, 0.01f)

        // Out-of-range values alone return null
        assertNull(parseCpuTemperatureCelsius("tz:x86_pkg_temp=4.5\ntz:coretemp=126\ntz:acpitz=0"))

        // Integrated full Linux sample propagates cpuTemperatureC to snapshot
        val fullLinux = """
            ===OS===
            Linux
            ===PROC_STAT===
            cpu  1000 0 200 8800 0 0 0 0 0 0
            ===CPU_TEMP===
            tz:acpitz=42000
            tz:x86_pkg_temp=58200
        """.trimIndent()
        val parsed = parseHostTelemetryOutput(fullLinux)
        assertEquals(58.2f, parsed.cpuTemperatureC!!, 0.01f)
        val tracker = HostTelemetryTracker()
        val snap = tracker.recordSample("s-temp", "box", parsed, timestampMs = 1_000L)
        assertEquals(58.2f, snap.cpuTemperatureC!!, 0.01f)
        assertEquals("58°C", formatTemperatureCelsius(snap.cpuTemperatureC))
        assertEquals("—", formatTemperatureCelsius(null))
    }

    @Test
    fun parsesBatteryExtrasAndCapsLocalThermalZoneScanAtThirtyTwoEntries() {
        assertEquals(82 to 36.4f, parseBatteryIntentExtras(level = 82, scale = 100, rawTempDeciC = 364))
        assertEquals(50 to null, parseBatteryIntentExtras(level = 1, scale = 2, rawTempDeciC = 950))
        assertEquals(null to null, parseBatteryIntentExtras(level = -1, scale = 100, rawTempDeciC = 20))

        val tempThermalDir = Files.createTempDirectory("duoshell-thermal-test").toFile()
        try {
            // Zones 0..31 have non-CPU/ignored type, zone 35 has cpu-thermal -> cap at 32 excludes zone 35
            for (i in 0..39) {
                val z = File(tempThermalDir, "thermal_zone$i").apply { mkdirs() }
                File(z, "type").writeText(if (i == 35) "cpu-thermal" else "skin-therm")
                File(z, "temp").writeText(if (i == 35) "61000" else "34000")
            }
            val textCapped = collectThermalZonesCpuTempText(tempThermalDir, maxZones = 32)
            assertEquals(32, textCapped.lines().filter { it.isNotBlank() }.size)
            assertNull(parseCpuTemperatureCelsius(textCapped))

            // Zone 10 has valid cpu-0-0 -> picked within first 32 entries
            File(File(tempThermalDir, "thermal_zone10"), "type").writeText("cpu-0-0")
            File(File(tempThermalDir, "thermal_zone10"), "temp").writeText("49500")
            val textWithZone10 = collectThermalZonesCpuTempText(tempThermalDir, maxZones = 32)
            assertEquals(49.5f, parseCpuTemperatureCelsius(textWithZone10)!!, 0.01f)
        } finally {
            tempThermalDir.deleteRecursively()
        }
    }

    @Test
    fun resolvesTelemetryTargetModePreservesLocalKeyOnPruneAndMapsThermalColors() {
        val state = HostTelemetryState()
        val localSnap = state.tracker.recordSample(
            sessionId = LOCAL_ANDROID_SESSION_KEY,
            hostLabel = "local",
            parsed = ParsedHostTelemetry(
                source = TelemetrySource.LOCAL_SANDBOX,
                osName = "Android 15",
                batteryPercent = 82,
                batteryTemperatureC = 36f
            ),
            timestampMs = 1_000L
        )
        val sshSnap = state.tracker.recordSample(
            sessionId = "ssh-closed",
            hostLabel = "closed-box",
            parsed = ParsedHostTelemetry(source = TelemetrySource.REMOTE_LINUX, osName = "Linux"),
            timestampMs = 1_000L
        )
        state.publishSuccess(LOCAL_ANDROID_SESSION_KEY, localSnap)
        state.publishSuccess("ssh-closed", sshSnap)
        state.pruneClosedSessions(setOf("ssh-active"))
        assertNotNull(state.snapshotFor(LOCAL_ANDROID_SESSION_KEY))
        assertNotNull(state.tracker.latestSnapshot(LOCAL_ANDROID_SESSION_KEY))
        assertNull(state.snapshotFor("ssh-closed"))

        // Target resolution rules
        val sandboxTarget = resolveTelemetryActiveTarget("local-1", ConnectionState.SANDBOX, TelemetryTargetMode.REMOTE)
        assertEquals(TelemetryTargetMode.LOCAL_ANDROID, sandboxTarget.mode)
        assertEquals(LOCAL_ANDROID_SESSION_KEY, sandboxTarget.sessionKey)
        assertEquals(LOCAL_TELEMETRY_POLL_INTERVAL_MS, sandboxTarget.pollIntervalMs)
        assertFalse(sandboxTarget.showTargetToggle)

        val sshRemoteTarget = resolveTelemetryActiveTarget(
            "ssh-1",
            ConnectionState.CONNECTED,
            TelemetryTargetMode.REMOTE
        )
        assertEquals(TelemetryTargetMode.REMOTE, sshRemoteTarget.mode)
        assertEquals("ssh-1", sshRemoteTarget.sessionKey)
        assertEquals(TELEMETRY_POLL_INTERVAL_MS, sshRemoteTarget.pollIntervalMs)
        assertTrue(sshRemoteTarget.showTargetToggle)

        val sshLocalTarget = resolveTelemetryActiveTarget(
            "ssh-1",
            ConnectionState.DISCONNECTED,
            TelemetryTargetMode.LOCAL_ANDROID
        )
        assertEquals(TelemetryTargetMode.LOCAL_ANDROID, sshLocalTarget.mode)
        assertEquals(LOCAL_ANDROID_SESSION_KEY, sshLocalTarget.sessionKey)
        assertEquals(LOCAL_TELEMETRY_POLL_INTERVAL_MS, sshLocalTarget.pollIntervalMs)
        assertTrue(sshLocalTarget.showTargetToggle)

        assertEquals(
            "本机",
            resolveTelemetryPanelTargetTitle(
                connectionState = ConnectionState.SANDBOX,
                activeProfile = null,
                sessionTitle = "prod-box",
                snapshotHostLabel = "prod-box",
                localLabel = "本机"
            )
        )

        val tokens = themeSurfaceTokens(DeckVisualTheme.CLASSIC_CHARCOAL)
        assertEquals(tokens.dangerAccent, resolveTemperatureColor(85f, tokens.primaryAccent, tokens))
        assertEquals(tokens.warningAccent, resolveTemperatureColor(72f, tokens.primaryAccent, tokens))
        assertEquals(tokens.primaryAccent, resolveTemperatureColor(60f, tokens.primaryAccent, tokens))
        assertEquals(tokens.dangerAccent, resolveBatteryColor(15, tokens.successAccent, tokens))
        assertEquals(tokens.warningAccent, resolveBatteryColor(25, tokens.successAccent, tokens))
        assertEquals(tokens.successAccent, resolveBatteryColor(82, tokens.successAccent, tokens))
    }

    @Test
    fun standardCpuTemperatureNeverFallsBackToBatteryTemperature() {
        assertNull(resolveStandardCpuTemperatureLabel(null))
        assertEquals("56°C", resolveStandardCpuTemperatureLabel(56.4f))
    }

    @Test
    fun compactAndUltraCompactPairBatteryTemperatureFallbackWithBatteryNotCpu() {
        val localBatteryOnlyTemp = HostTelemetrySnapshot(
            sessionId = LOCAL_ANDROID_SESSION_KEY,
            source = TelemetrySource.LOCAL_SANDBOX,
            osName = "Android 15",
            hostLabel = "local",
            cpuPercent = null,
            loadAverage = null,
            memory = null,
            rxBytesPerSec = null,
            txBytesPerSec = null,
            disk = DiskStats(
                usedBytes = 43_000_000_000L,
                totalBytes = 100_000_000_000L,
                availableBytes = 57_000_000_000L,
                usedPercent = 43f
            ),
            gpus = emptyList(),
            cpuHistory = emptyList(),
            netHistoryBytesPerSec = emptyList(),
            sampledAtMs = 1_000L,
            cpuTemperatureC = null,
            batteryPercent = 82,
            batteryTemperatureC = 36.2f
        )
        assertEquals("🔋82% 36°C · DSK 43%", resolveCompactTrailingBatteryAndDiskLabel(localBatteryOnlyTemp))
        val ultraLeadBattery = resolveUltraCompactDisplayModel(localBatteryOnlyTemp)
        assertEquals("🔋82%", ultraLeadBattery.leadText)
        assertEquals("🌡36°C", ultraLeadBattery.leadTempText)

        val batTempWithoutBatPct = localBatteryOnlyTemp.copy(batteryPercent = null)
        assertEquals("BAT 36°C · DSK 43%", resolveCompactTrailingBatteryAndDiskLabel(batTempWithoutBatPct))
        val ultraCpuLeadNoTemp = resolveUltraCompactDisplayModel(batTempWithoutBatPct)
        assertEquals("CPU —", ultraCpuLeadNoTemp.leadText)
        assertNull(ultraCpuLeadNoTemp.leadTempText)
        assertTrue(ultraCpuLeadNoTemp.summaryText.startsWith("BAT 36°C · "))

        val cpuWithPercentButNoCpuTemp = localBatteryOnlyTemp.copy(cpuPercent = 24f)
        val ultraCpuWithPercent = resolveUltraCompactDisplayModel(cpuWithPercentButNoCpuTemp)
        assertEquals("CPU 24%", ultraCpuWithPercent.leadText)
        assertNull(ultraCpuWithPercent.leadTempText)
        assertTrue(ultraCpuWithPercent.summaryText.startsWith("🔋82% 36°C · "))

        val bothCpuAndBatteryTemp = localBatteryOnlyTemp.copy(cpuPercent = 24f, cpuTemperatureC = 54f)
        assertEquals("🔋82% · DSK 43%", resolveCompactTrailingBatteryAndDiskLabel(bothCpuAndBatteryTemp))
        val ultraCpuTempPresent = resolveUltraCompactDisplayModel(bothCpuAndBatteryTemp)
        assertEquals("CPU 24%", ultraCpuTempPresent.leadText)
        assertEquals("54°C", ultraCpuTempPresent.leadTempText)
        assertTrue(ultraCpuTempPresent.summaryText.startsWith("🔋82% · "))
    }
}
