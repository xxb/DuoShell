/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.ssh.HerdrBoardErrorKind
import dev.duoshell.app.ssh.HerdrBoardSnapshot
import dev.duoshell.app.ssh.HerdrLineTone
import dev.duoshell.app.ssh.HerdrTerminalEntry
import dev.duoshell.app.ssh.HostTelemetryTracker
import dev.duoshell.app.ssh.OutOfBandTimeoutException
import dev.duoshell.app.ssh.TelemetrySource
import dev.duoshell.app.ssh.buildHerdrObserveCommand
import dev.duoshell.app.ssh.buildHerdrProbeCommand
import dev.duoshell.app.ssh.buildHerdrReadCommand
import dev.duoshell.app.ssh.buildHerdrReaderFetchCommand
import dev.duoshell.app.ssh.buildHostTelemetryCommand
import dev.duoshell.app.ssh.compactHerdrScreenLines
import dev.duoshell.app.ssh.formatFixedDecimal
import dev.duoshell.app.ssh.formatLoadAverage
import dev.duoshell.app.ssh.formatMemoryGib
import dev.duoshell.app.ssh.formatMemoryRatioCompact
import dev.duoshell.app.ssh.formatTelemetryPercent
import dev.duoshell.app.ssh.formatTelemetryRate
import dev.duoshell.app.ssh.formatTelemetryRateCompact
import dev.duoshell.app.ssh.formatTemperatureCelsius
import dev.duoshell.app.ssh.isOutOfBandTimeoutError
import dev.duoshell.app.ssh.isValidHerdrSession
import dev.duoshell.app.ssh.isValidHerdrTarget
import dev.duoshell.app.ssh.normalizeForEinkDedup
import dev.duoshell.app.ssh.parseHostTelemetryOutput
import dev.duoshell.app.ssh.resolveHerdrTarget
import dev.duoshell.app.ui.components.HerdrBoardError
import dev.duoshell.app.ui.components.HerdrBoardState
import dev.duoshell.app.ui.components.applyActiveTerminalFontSizeUpdate
import dev.duoshell.app.ui.components.applySelectHerdrBoardTargetSettings
import dev.duoshell.app.ui.components.resolveEffectiveTerminalFontSize
import dev.duoshell.app.ui.components.toOrbitalFeed
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SharedPhase4CTelemetryAndLiveBoardTest {
    @Test
    fun telemetryParsersAndTrackerHandleLinuxDarwinAndWraps() {
        val linux1 = """
            ===OS===
            Linux
            ===PROC_STAT===
            cpu  100 0 50 350 0 0 0 0
            ===PROC_LOADAVG===
            0.75 0.50 0.25 1/100 123
            ===PROC_MEMINFO===
            MemTotal:       16384000 kB
            MemAvailable:    8192000 kB
            ===PROC_NET_DEV===
            lo: 999 0 0 0 0 0 0 0 999 0 0 0 0 0 0 0
            eth0: 1000 0 0 0 0 0 0 0 500 0 0 0 0 0 0 0
            ===DF===
            Filesystem 1K-blocks Used Available Use% Mounted on
            /dev/sda1 1000000 250000 750000 25% /
            ===GPU===
            80, 4096, 8192, 65
            ===CPU_TEMP===
            tz:x86_pkg_temp=55000
        """.trimIndent()
        val linux2 = linux1
            .replace("cpu  100 0 50 350", "cpu  150 0 100 400")
            .replace("eth0: 1000 0 0 0 0 0 0 0 500", "eth0: 3000 0 0 0 0 0 0 0 1500")
        val tracker = HostTelemetryTracker(maxHistorySize = 4)
        val snap1 = tracker.recordRemoteOutput(
            "s1",
            linux1,
            timestampMs = 1_000L,
            hostLabel = "box",
            sourceTag = "ssh:a"
        )
        assertEquals(TelemetrySource.REMOTE_LINUX, snap1.source)
        assertNull(snap1.cpuPercent)
        assertEquals(55f, snap1.cpuTemperatureC)
        assertEquals(1, snap1.gpus.size)

        val snap2 = tracker.recordRemoteOutput(
            "s1",
            linux2,
            timestampMs = 2_000L,
            hostLabel = "box",
            sourceTag = "ssh:a"
        )
        assertEquals(2000.0, snap2.rxBytesPerSec)
        assertEquals(1000.0, snap2.txBytesPerSec)
        assertTrue((snap2.cpuPercent ?: 0f) > 60f)
        assertEquals(true, snap2.toOrbitalFeed().hasLiveTelemetry)

        val wrapped = tracker.recordRemoteOutput(
            "s1",
            linux1,
            timestampMs = 3_000L,
            hostLabel = "box",
            sourceTag = "ssh:a"
        )
        assertNull(wrapped.cpuPercent)
        assertNull(wrapped.rxBytesPerSec)

        val switched = tracker.recordRemoteOutput(
            "s1",
            linux2,
            timestampMs = 4_000L,
            hostLabel = "box",
            sourceTag = "ssh:b"
        )
        assertTrue(switched.cpuHistory.isEmpty())
        tracker.pruneSessions(emptySet())
        assertNull(tracker.latestSnapshot("s1"))

        val darwin = parseHostTelemetryOutput(
            """
            ===OS===
            Darwin
            ===DARWIN_SYSCTL===
            { 1.25 1.10 0.90 }
            17179869184
            ===DARWIN_VM_STAT===
            Mach Virtual Memory Statistics: (page size of 16384 bytes)
            Pages active: 200000.
            Pages wired down: 50000.
            Pages occupied by compressor: 10000.
            ===DARWIN_NETSTAT===
            Name Mtu Network Address Ipkts Ierrs Ibytes Opkts Oerrs Obytes Coll
            en0 1500 <Link#6> aa:bb 10 0 4096 20 0 2048 0
            en0 1500 10.0.0/24 10.0.0.2 10 0 9999 20 0 9999 0
            """.trimIndent()
        )
        assertEquals(TelemetrySource.REMOTE_DARWIN, darwin.source)
        assertNotNull(darwin.memory)
        assertEquals(4096L, darwin.netCounters?.rxBytes)
        assertEquals(2048L, darwin.netCounters?.txBytes)
    }

    @Test
    fun pureKotlinTelemetryFormattersMatchExpectedOutput() {
        assertEquals("1.2", formatFixedDecimal(1.24, 1))
        assertEquals("1.25", formatFixedDecimal(1.25, 2))
        assertEquals("512 B/s", formatTelemetryRate(512.0))
        assertEquals("2.0 KB/s", formatTelemetryRate(2048.0))
        assertEquals("2K", formatTelemetryRateCompact(2048.0))
        assertEquals("1.50 GiB", formatMemoryGib((1.5 * 1024 * 1024 * 1024).toLong()))
        assertEquals(
            "1.50/2.00 G",
            formatMemoryRatioCompact((1.5 * 1024 * 1024 * 1024).toLong(), 2L * 1024 * 1024 * 1024)
        )
        assertEquals("67%", formatTelemetryPercent(66.6f))
        assertEquals("1.25 0.50 0.25", formatLoadAverage(dev.duoshell.app.ssh.LoadAverage(1.25f, 0.5f, 0.25f), true))
        assertEquals("42°C", formatTemperatureCelsius(42.2f))
        assertTrue(isOutOfBandTimeoutError(OutOfBandTimeoutException("timeout")))
        assertFalse(isOutOfBandTimeoutError(IllegalStateException("other")))
    }

    @Test
    fun herdrCommandsAreFishSafeAndParsersResolveTargetsAndDedup() {
        assertTrue(isValidHerdrTarget("t12"))
        assertFalse(isValidHerdrTarget("../bad"))
        assertTrue(isValidHerdrSession("main_1"))
        assertFalse(isValidHerdrSession("-bad"))

        val commands = listOf(
            buildHostTelemetryCommand(),
            buildHerdrProbeCommand("t12"),
            buildHerdrReadCommand("t12"),
            buildHerdrObserveCommand("t12"),
            buildHerdrReaderFetchCommand("t12", "main_1", 100)
        )
        commands.forEach { cmd ->
            assertTrue(cmd.startsWith("/bin/sh -c '") && cmd.endsWith("'"), "Unexpected wrapper: $cmd")
            val inner = cmd.removePrefix("/bin/sh -c '").removeSuffix("'")
            assertFalse(inner.contains('\''), "Inner script contains single quote: $inner")
            assertFalse(inner.contains('\\'), "Inner script contains backslash: $inner")
        }

        val entry = HerdrTerminalEntry("t1", "watch-progress", "Board", "/work", "", "live", null, "node")
        val resolved = resolveHerdrTarget(listOf(entry), configuredTarget = "missing", hint = "watch")
        assertEquals("t1", resolved?.address)

        val compact = compactHerdrScreenLines("AGENT WATCHER\n! 死循环   pane 1\n-----\nq/Ctrl-C 退出轮询")
        assertEquals(listOf(HerdrLineTone.HEADER, HerdrLineTone.ALERT), compact.map { it.tone })

        assertEquals(
            normalizeForEinkDedup("12:00:01 #1 5s ok"),
            normalizeForEinkDedup("12:09:59 #99 12s ok")
        )
    }

    @Test
    fun herdrBoardStateFontLockAndSlotVisibilityWorkAcrossPlatforms() {
        val snap = HerdrBoardSnapshot(
            sessionId = "s1",
            targetAddress = "t1",
            targetHint = "watch",
            targetLabel = "t1 · watch",
            terminals = listOf(HerdrTerminalEntry("t1", "watch", "", "", "", "live", null, "sh")),
            rawText = "ok",
            compactLines = emptyList(),
            dedupKey = "ok",
            sampledAtMs = 1_000L
        )
        val boardState = HerdrBoardState()
        boardState.publishSuccess("s1", snap, configuredTarget = "t1", isEinkTheme = true)
        boardState.publishSuccess("s1", snap.copy(sampledAtMs = 2_000L), configuredTarget = "t1", isEinkTheme = true)
        assertEquals(1_000L, boardState.snapshotFor("s1")?.sampledAtMs)
        boardState.publishError("s1", HerdrBoardError(HerdrBoardErrorKind.NO_LIVE_TERMINALS, "none"))
        assertNull(boardState.snapshotFor("s1"))

        val selected = applySelectHerdrBoardTargetSettings(
            current = AppSettings(terminalFontSizeSp = 15f),
            targetAddress = "t1",
            targetHint = "watch",
            focusedHerdrTerminal = "t1",
            currentBoardSnapshot = snap
        )
        val resolvedLocked = resolveEffectiveTerminalFontSize(selected, "t1", snap)
        assertTrue(resolvedLocked.isBoardLocked)
        assertEquals(15f, resolvedLocked.fontSizeSp)

        val (updated, afterStep) = applyActiveTerminalFontSizeUpdate(selected, 18f, "t1", snap)
        assertTrue(afterStep.isBoardLocked)
        assertEquals(18f, updated.herdrBoardLockedFontSizeSp)
        assertEquals(15f, updated.terminalFontSizeSp)

        val split = AppSettings(
            handMode = DeckHandMode.SPLIT,
            streamlinedDualBayEnabled = true,
            leftSplitBayModule = DeckBayModule.TELEMETRY,
            primaryBayModule = DeckBayModule.LIVE_BOARD
        )
        assertTrue(isTelemetrySlotVisible(split, deckVisible = true))
        assertTrue(isLiveBoardSlotVisible(split, deckVisible = true))
        assertFalse(isTelemetrySlotVisible(split, deckVisible = false))
    }
}
