/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import androidx.lifecycle.Lifecycle
import dev.duoshell.app.settings.IdleProtectionStage
import dev.duoshell.app.ui.components.HerdrBoardError
import dev.duoshell.app.ui.components.HerdrBoardState
import dev.duoshell.app.ui.components.HerdrBoardViewMode
import dev.duoshell.app.ui.components.HerdrLiveObserveConfig
import dev.duoshell.app.ui.components.HerdrLiveStreamStatus
import dev.duoshell.app.ui.components.HerdrLoopConfig
import dev.duoshell.app.ui.components.isHerdrBoardPollingEnabled
import dev.duoshell.app.ui.components.resolveActiveHerdrMetadataPollIntervalMs
import dev.duoshell.app.ui.components.resolveEffectiveHerdrLiveDimensions
import dev.duoshell.app.ui.components.resolveHerdrBoardPollIntervalMs
import dev.duoshell.app.ui.components.resolveHerdrLiveFrameIntervalMs
import dev.duoshell.app.ui.components.runHerdrBoardPollingLoop
import dev.duoshell.app.ui.components.runHerdrLiveObserveLoop
import dev.duoshell.app.ui.components.shouldRenderHerdrLiveTerminal
import dev.duoshell.terminal.AnsiPalette
import dev.duoshell.terminal.TerminalEmulator
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HerdrBoardClientAndPanelTest {

    @Test
    fun buildHerdrProbeCommandIsFishSafeAndRejectsUnsafeTargets() {
        val discoveryCmd = buildHerdrProbeCommand(null)
        assertTrue(discoveryCmd.startsWith("/bin/sh -c '"))
        assertTrue(discoveryCmd.endsWith("'"))
        val discoveryInner = discoveryCmd.removePrefix("/bin/sh -c '").removeSuffix("'")
        assertFalse("Inner script must not contain single quotes", discoveryInner.contains('\''))
        assertFalse("Inner script must not contain backslashes", discoveryInner.contains('\\'))
        assertTrue(discoveryInner.contains(HERDR_SECTION_MISSING))
        assertTrue(discoveryInner.contains(HERDR_SECTION_LS))
        assertFalse(discoveryInner.contains(HERDR_SECTION_READ))

        val validCmd = buildHerdrProbeCommand("machine/t4m_1")
        val validInner = validCmd.removePrefix("/bin/sh -c '").removeSuffix("'")
        assertFalse(validInner.contains('\''))
        assertFalse(validInner.contains('\\'))
        assertTrue(validInner.contains(HERDR_SECTION_READ_TARGET))
        assertTrue(validInner.contains("hc read \"machine/t4m_1\" --json"))

        val unsafeTargets = listOf(
            "",
            "   ",
            "; rm -rf /",
            "t4m; id",
            "$(whoami)",
            "`id`",
            "t4m foo",
            "t4m|cat",
            "-h",
            "..",
            "a".repeat(65)
        )
        for (bad in unsafeTargets) {
            assertFalse("Expected '$bad' to be rejected", isValidHerdrTarget(bad))
            val sanitizedCmd = buildHerdrProbeCommand(bad)
            assertFalse("Probe command must omit hc read for unsafe '$bad'", sanitizedCmd.contains(HERDR_SECTION_READ))
            assertFalse("Probe command must not leak unsafe payload '$bad'", sanitizedCmd.contains("rm -rf"))
            assertFalse("Probe command must not leak unsafe payload '$bad'", sanitizedCmd.contains("whoami"))
            assertThrows(IllegalArgumentException::class.java) {
                buildHerdrReadCommand(bad)
            }
        }
    }

    @Test
    fun buildHerdrProbeCommandExecutesCleanlyUnderLocalShells() {
        val cmd = buildHerdrProbeCommand(null)
        val shells = listOf("/bin/sh", "/usr/bin/fish", "/bin/bash", "/usr/bin/zsh")
            .filter { File(it).canExecute() }
        for (shellPath in shells) {
            val proc = ProcessBuilder(shellPath, "-c", cmd)
                .redirectErrorStream(true)
                .start()
            val stdout = proc.inputStream.bufferedReader().readText()
            assertTrue("Shell $shellPath timed out", proc.waitFor(5, TimeUnit.SECONDS))
            assertEquals("Shell $shellPath exited non-zero: $stdout", 0, proc.exitValue())
            assertTrue(
                "Expected HC_LS or HC_MISSING marker from $shellPath: $stdout",
                stdout.contains(HERDR_SECTION_LS) || stdout.contains(HERDR_SECTION_MISSING)
            )
        }
    }

    @Test
    fun parseHerdrTerminalsFiltersLiveAndExtractsForegroundMetadata() {
        val lsJson = """
            {
              "hidden_finished": 4,
              "terminals": [
                {
                  "address": "t4h",
                  "agent": "antigravity",
                  "cwd": "/home/xxb/codes/xBoard",
                  "state": "live",
                  "status": "done",
                  "turn": 75
                },
                {
                  "address": "t4w",
                  "agent": "zsh",
                  "cwd": "/home/xxb/codes/DuoShell",
                  "state": "finished",
                  "exit_code": 0,
                  "turn": 8
                },
                {
                  "address": "t4m",
                  "name": "watcher-pane",
                  "agent": "zsh",
                  "cwd": "/home/xxb/codes/DuoShell",
                  "state": "live",
                  "status": "null",
                  "turn": 0,
                  "title": "bash ~/codes/perch/briefs/watch-progress.sh --tui",
                  "foreground": {
                    "name": "python3.13",
                    "argv": ["python3.13", "/home/xxb/codes/perch/briefs/watch-progress.py", "--tui"],
                    "cwd": "/home/xxb/codes/DuoShell"
                  }
                }
              ]
            }
        """.trimIndent()

        val live = parseHerdrTerminals(lsJson)
        assertEquals(2, live.size)
        assertEquals("t4h", live[0].address)
        assertEquals("done", live[0].status)
        assertEquals("t4m", live[1].address)
        assertEquals("watcher-pane", live[1].name)
        assertNull(live[1].status)
        assertEquals("python3.13", live[1].fgName)
        assertTrue(live[1].fgArgv.contains("watch-progress.py"))
        assertTrue(parseHerdrTerminals("not-json").isEmpty())
    }

    @Test
    fun resolveHerdrTargetHandlesExactMatchRestartRebindAndWatchPreference() {
        val terminals = listOf(
            HerdrTerminalEntry(
                address = "t4h",
                name = "",
                title = "antigravity",
                cwd = "/home/xxb/codes/xBoard",
                agent = "antigravity",
                state = "live",
                status = "done",
                fgName = "node"
            ),
            HerdrTerminalEntry(
                address = "t5a",
                name = "",
                title = "bash ~/codes/perch/briefs/watch-progress.sh --tui",
                cwd = "/home/xxb/codes/DuoShell",
                agent = "zsh",
                state = "live",
                status = null,
                fgName = "python3.13",
                fgArgv = "python3.13 watch-progress.py --tui"
            ),
            HerdrTerminalEntry(
                address = "t5b",
                name = "build-box",
                title = "gradle test",
                cwd = "/home/xxb/codes/AppCore",
                agent = "zsh",
                state = "live",
                status = null,
                fgName = "java"
            )
        )

        // 1. Exact address or name match wins
        assertEquals("t5b", resolveHerdrTarget(terminals, "t5b", "")?.address)
        assertEquals("t5b", resolveHerdrTarget(terminals, "build-box", "")?.address)

        // 2. Old address vanished -> re-match via hint (title / cwd basename)
        assertEquals(
            "t5a",
            resolveHerdrTarget(
                terminals,
                configuredTarget = "t4m",
                hint = "bash ~/codes/perch/briefs/watch-progress.sh --tui"
            )?.address
        )
        assertEquals(
            "t4h",
            resolveHerdrTarget(terminals, configuredTarget = "t40", hint = "xBoard")?.address
        )

        // 3. Unconfigured -> prefers watch-progress / watcher / board terminal
        assertEquals("t5a", resolveHerdrTarget(terminals, "", "")?.address)

        // 4. Fallback to first live terminal when no watcher present
        val plainOnly = listOf(terminals[0], terminals[2])
        assertEquals("t4h", resolveHerdrTarget(plainOnly, "", "")?.address)
        assertNull(resolveHerdrTarget(emptyList(), "", ""))
    }

    @Test
    fun compactHerdrScreenLinesStripsChromeCollapsesSpacingAndClassifiesTones() {
        val rawScreen = """
             AGENT WATCHER           1 异常 / 4 pane | #76  00:17:54
            ----------------------------------------------------
             状态       PANE   TAB         静默 当前动作
             ! 死循环   t4x    DuoShell    12m [重复x4] 编译失败
             ^ 卡住     t4y    xBoard        6m 日志无新增
             ? 待批准   t4w    perch         1m 等待人工确认
             * 正常     t4z    DuoShell     0s 阅读代码: watch..
             + 完成     t51    mihomo     59.3m 任务已完成
             - 空闲     t52    notes      10.0m 空闲待命
            --- 近期事件 (120, 最新在上) -----------------------
             00:17:54  t4x      DuoShell     ERROR: Gradle failed
             q/Ctrl-C 退出 | Up/Down 滚屏事件 | r 刷新 | 轮询 2.5s
        """.trimIndent()

        val lines = compactHerdrScreenLines(rawScreen)
        assertFalse(lines.any { it.text.startsWith("---") && it.text.all { ch -> ch == '-' } })
        assertFalse(lines.any { it.text.contains("q/Ctrl-C") })

        assertEquals(HerdrLineTone.HEADER, lines[0].tone)
        assertTrue(lines[0].text.contains(" · "))

        assertEquals(HerdrLineTone.MUTED, lines[1].tone)
        assertEquals(HerdrLineTone.ALERT, lines[2].tone)
        assertTrue(lines[2].text.contains("! 死循环 · t4x · DuoShell"))
        assertEquals(HerdrLineTone.ALERT, lines[3].tone)
        assertEquals(HerdrLineTone.ALERT, lines[4].tone)
        assertEquals(HerdrLineTone.ACTIVE, lines[5].tone)
        assertEquals(HerdrLineTone.DONE, lines[6].tone)
        assertEquals(HerdrLineTone.MUTED, lines[7].tone)
        assertEquals(HerdrLineTone.MUTED, lines[8].tone)
        assertEquals("--- 近期事件 (120, 最新在上)", lines[8].text)
        assertEquals(HerdrLineTone.ALERT, lines[9].tone)
    }

    @Test
    fun normalizeForEinkDedupSuppressesClockAndCounterTicksButPreservesStateChanges() {
        val tick1 = """
             AGENT WATCHER   0 异常 / 4 pane | #76  00:17:54
            ------------------------------------------------
             * 正常     t4z    DuoShell     4s 阅读代码: watc..
        """.trimIndent()
        val tick2 = """
             AGENT WATCHER   0 异常 / 4 pane | #77  00:17:58
            ------------------------------------------------
             * 正常     t4z    DuoShell    12s 阅读代码: watc..
        """.trimIndent()
        val stateChanged = """
             AGENT WATCHER   1 异常 / 4 pane | #78  00:18:02
            ------------------------------------------------
             ^ 卡住     t4z    DuoShell   305s 阅读代码: watc..
        """.trimIndent()

        val k1 = normalizeForEinkDedup(tick1)
        val k2 = normalizeForEinkDedup(tick2)
        val k3 = normalizeForEinkDedup(stateChanged)
        assertEquals(k1, k2)
        assertNotEquals(k1, k3)
    }

    @Test
    fun probeHerdrBoardPerformsFollowUpReadOnDiscoveryOrRestartAndHandlesErrors() = runTest {
        val commands = mutableListOf<String>()
        val lsPayload = """
            {"terminals":[{"address":"t4m","agent":"zsh","cwd":"/home/xxb/codes/DuoShell","state":"live","title":"watch-progress.sh --tui"}]}
        """.trimIndent()
        val readPayload = """{"complete":true,"how":"screen","text":" AGENT WATCHER 0 异常 / 1 pane\n * 正常 t4m DuoShell 2s 运行中"}"""

        val result = probeHerdrBoard(
            sessionId = "ssh-1",
            configuredTarget = "t4old",
            configuredHint = "watch-progress.sh",
            sampledAtMs = 1_000L
        ) { cmd ->
            commands.add(cmd)
            if (cmd.contains(HERDR_SECTION_LS)) {
                Result.success(
                    "$HERDR_SECTION_LS\n$lsPayload\n$HERDR_SECTION_READ_TARGET\nt4old\n$HERDR_SECTION_READ\n"
                )
            } else {
                Result.success("$HERDR_SECTION_READ_TARGET\nt4m\n$HERDR_SECTION_READ\n$readPayload")
            }
        }

        assertTrue(result.isSuccess)
        assertEquals(2, commands.size)
        assertTrue(commands[1].contains("hc read \"t4m\" --json"))
        val snap = result.getOrThrow()
        assertEquals("t4m", snap.targetAddress)
        assertEquals("t4m · watch-progress", snap.targetLabel)
        assertEquals(2, snap.compactLines.size)

        val missingResult = probeHerdrBoard("ssh-1", "", "", 2_000L) {
            Result.success("$HERDR_SECTION_MISSING\n")
        }
        assertTrue(missingResult.isFailure)
        val missingErr = missingResult.exceptionOrNull() as? HerdrBoardException
        assertNotNull(missingErr)
        assertEquals(HerdrBoardErrorKind.HC_MISSING, missingErr!!.kind)
    }

    @Test
    fun herdrBoardStateDedupsEinkClockChurnAndPollingGateHonorsConstraints() {
        val state = HerdrBoardState()
        val snap1 = HerdrBoardSnapshot(
            sessionId = "s1",
            targetAddress = "t4m",
            targetHint = "watch-progress",
            targetLabel = "t4m · watch-progress",
            terminals = emptyList(),
            rawText = "AGENT WATCHER | #76 00:17:54\n* 正常 t4m 4s",
            compactLines = emptyList(),
            dedupKey = normalizeForEinkDedup("AGENT WATCHER | #76 00:17:54\n* 正常 t4m 4s"),
            sampledAtMs = 1_000L
        )
        val snap2ClockOnly = snap1.copy(
            rawText = "AGENT WATCHER | #77 00:17:58\n* 正常 t4m 8s",
            dedupKey = normalizeForEinkDedup("AGENT WATCHER | #77 00:17:58\n* 正常 t4m 8s"),
            sampledAtMs = 7_000L
        )
        val snap3Alert = snap1.copy(
            rawText = "AGENT WATCHER | #78 00:18:02\n^ 卡住 t4m 305s",
            dedupKey = normalizeForEinkDedup("AGENT WATCHER | #78 00:18:02\n^ 卡住 t4m 305s"),
            sampledAtMs = 13_000L
        )

        // On E-Ink, pure clock/counter ticks keep exact previous snapshot instance
        state.publishSuccess("s1", snap1, configuredTarget = "t4m", isEinkTheme = true)
        assertSame(snap1, state.snapshotFor("s1"))
        state.publishSuccess("s1", snap2ClockOnly, configuredTarget = "t4m", isEinkTheme = true)
        assertSame(snap1, state.snapshotFor("s1"))

        // Real state change updates snapshot even on E-Ink
        state.publishSuccess("s1", snap3Alert, configuredTarget = "t4m", isEinkTheme = true)
        assertSame(snap3Alert, state.snapshotFor("s1"))

        // Non-E-Ink updates on clock ticks
        state.publishSuccess("s2", snap1, configuredTarget = "t4m", isEinkTheme = false)
        state.publishSuccess("s2", snap2ClockOnly, configuredTarget = "t4m", isEinkTheme = false)
        assertNotSame(snap1, state.snapshotFor("s2"))
        assertSame(snap2ClockOnly, state.snapshotFor("s2"))

        // Transient timeout keeps snapshot, while NO_LIVE_TERMINALS clears stale snapshot
        state.publishError("s2", HerdrBoardError(HerdrBoardErrorKind.TIMEOUT, "采样超时"))
        assertNotNull(state.snapshotFor("s2"))
        state.publishError("s2", HerdrBoardError(HerdrBoardErrorKind.NO_LIVE_TERMINALS, "暂无活跃"))
        assertNull(state.snapshotFor("s2"))

        state.pruneClosedSessions(setOf("s1"))
        assertNotNull(state.snapshotFor("s1"))
        assertNull(state.errorFor("s2"))

        assertEquals(3_500L, resolveHerdrBoardPollIntervalMs(isEinkTheme = false))
        assertEquals(6_000L, resolveHerdrBoardPollIntervalMs(isEinkTheme = true))

        assertTrue(isHerdrBoardPollingEnabled(true, IdleProtectionStage.ACTIVE, Lifecycle.State.STARTED))
        assertTrue(isHerdrBoardPollingEnabled(true, IdleProtectionStage.ACTIVE, Lifecycle.State.RESUMED))
        assertFalse(isHerdrBoardPollingEnabled(false, IdleProtectionStage.ACTIVE, Lifecycle.State.RESUMED))
        assertFalse(isHerdrBoardPollingEnabled(true, IdleProtectionStage.DECK_DIMMED, Lifecycle.State.RESUMED))
        assertFalse(isHerdrBoardPollingEnabled(true, IdleProtectionStage.SCREENSAVER, Lifecycle.State.RESUMED))
        assertFalse(isHerdrBoardPollingEnabled(true, IdleProtectionStage.ACTIVE, Lifecycle.State.CREATED))
    }

    @Test
    fun pollingLoopReusesReboundReadTargetAndRecoversFromTransientFailures() = runTest {
        val state = HerdrBoardState()
        val seenProbeTargets = mutableListOf<String>()
        var attempts = 0
        val job = launch {
            runHerdrBoardPollingLoop(
                config = HerdrLoopConfig(
                    boardState = state,
                    sessionId = "s-loop",
                    sessionState = ConnectionState.CONNECTED,
                    configuredTarget = "t4old",
                    isEinkTheme = true,
                    pollIntervalMs = 5_000L
                )
            ) { probeTarget ->
                seenProbeTargets.add(probeTarget)
                attempts++
                when (attempts) {
                    1 -> Result.success(
                        HerdrBoardSnapshot(
                            sessionId = "s-loop",
                            targetAddress = "t5m",
                            targetHint = "watch-progress",
                            targetLabel = "t5m · watch-progress",
                            terminals = emptyList(),
                            rawText = "AGENT WATCHER | #1 00:00:01",
                            compactLines = emptyList(),
                            dedupKey = normalizeForEinkDedup("AGENT WATCHER | #1 00:00:01"),
                            sampledAtMs = 100L
                        )
                    )
                    2 -> Result.failure(IllegalStateException("temporary glitch"))
                    else -> throw CancellationException("done")
                }
            }
        }
        testScheduler.advanceUntilIdle()
        state.requestImmediateRefresh()
        testScheduler.advanceUntilIdle()
        state.requestImmediateRefresh()
        testScheduler.advanceUntilIdle()
        job.join()

        assertEquals(listOf("t4old", "t5m", "t5m"), seenProbeTargets)
        assertEquals("t5m", state.snapshotFor("s-loop")?.targetAddress)
        assertEquals(HerdrBoardErrorKind.READ_FAILED, state.errorFor("s-loop")?.kind)
        assertNull(state.refreshingSessionId)
    }

    @Test
    fun buildHerdrReaderFetchCommandHandlesSessionsClampingAndShellSafety() {
        val noSessionCmd = buildHerdrReaderFetchCommand(target = "t7")
        assertTrue(noSessionCmd.startsWith("/bin/sh -c '"))
        assertTrue(noSessionCmd.endsWith("'"))
        val noSessionInner = noSessionCmd.removePrefix("/bin/sh -c '").removeSuffix("'")
        assertFalse(noSessionInner.contains('\''))
        assertFalse(noSessionInner.contains('\\'))
        assertFalse(noSessionInner.contains("HC_SESSION"))
        assertFalse(noSessionInner.contains("--session"))
        assertTrue(noSessionInner.contains(HERDR_SECTION_MISSING))
        assertTrue(noSessionInner.contains(HERDR_SECTION_GET))
        assertTrue(noSessionInner.contains(HERDR_SECTION_READ))
        assertEquals(1200, HERDR_READER_DEFAULT_LINES)
        assertTrue(noSessionInner.contains("hc get \"t7\" --json"))
        assertTrue(noSessionInner.contains("hc read \"t7\" --lines 1200 --json"))

        val blankSessionCmd = buildHerdrReaderFetchCommand(target = "t7", session = "   ", lines = 12)
        assertFalse(blankSessionCmd.contains("HC_SESSION"))
        assertTrue(blankSessionCmd.contains("--lines 50 --json"))

        val withSessionCmd = buildHerdrReaderFetchCommand(
            target = "box-1/t7_a",
            session = "  work-1.dev_2  ",
            lines = 9_999
        )
        val withSessionInner = withSessionCmd.removePrefix("/bin/sh -c '").removeSuffix("'")
        assertFalse(withSessionInner.contains('\''))
        assertFalse(withSessionInner.contains('\\'))
        assertFalse(withSessionInner.contains("--session"))
        assertTrue(withSessionInner.contains("HC_SESSION=\"work-1.dev_2\"; export HC_SESSION;"))
        assertTrue(withSessionInner.contains("hc get \"box-1/t7_a\" --json"))
        assertTrue(withSessionInner.contains("hc read \"box-1/t7_a\" --lines $HERDR_READER_MAX_LINES --json"))

        // Syntax-check generated inner shell script under /bin/sh -n without executing external binaries
        val shSyntax = ProcessBuilder("/bin/sh", "-n")
            .redirectErrorStream(true)
            .start()
        shSyntax.outputStream.bufferedWriter().use { it.write(withSessionInner) }
        val syntaxOut = shSyntax.inputStream.bufferedReader().readText()
        assertTrue("sh -n timed out", shSyntax.waitFor(5, TimeUnit.SECONDS))
        assertEquals("sh -n failed: $syntaxOut", 0, shSyntax.exitValue())
    }

    @Test
    fun readerCommandRejectsInjectionPayloadsForTargetAndSession() {
        val validTargets = listOf("t7", "node-1/t4m_2", "box.local:t8")
        for (ok in validTargets) {
            assertTrue("Expected valid target '$ok'", isValidHerdrTarget(ok))
        }
        val validSessions = listOf("default", "work-1.a_b", ".hidden")
        for (ok in validSessions) {
            assertTrue("Expected valid session '$ok'", isValidHerdrSession(ok))
        }

        val unsafeTargets = listOf(
            "",
            "   ",
            "; rm -rf /",
            "$(id)",
            "`id`",
            "--flag",
            "-t",
            "../etc",
            "./t7",
            "/etc/passwd",
            "a/../b",
            ".",
            "..",
            "t7 foo",
            "t7'a",
            "t7\"a",
            "t7\\a",
            "t7\nid",
            "t7\n",
            "t7\r",
            "t7|cat",
            "a".repeat(65)
        )
        for (bad in unsafeTargets) {
            assertFalse("Expected invalid target '$bad'", isValidHerdrTarget(bad))
            assertThrows(IllegalArgumentException::class.java) {
                buildHerdrReaderFetchCommand(bad)
            }
        }

        val unsafeSessions = listOf(
            "",
            "   ",
            "; rm -rf /",
            "$(id)",
            "`id`",
            "--flag",
            "-s",
            "../etc",
            ".",
            "..",
            "sess foo",
            "sess'a",
            "sess\"a",
            "sess\\a",
            "sess\nid",
            "sess\n",
            "sess\r",
            "a/b",
            "a:b",
            "a".repeat(65)
        )
        for (bad in unsafeSessions) {
            assertFalse("Expected invalid session '$bad'", isValidHerdrSession(bad))
            if (bad.isNotBlank()) {
                assertThrows(IllegalArgumentException::class.java) {
                    buildHerdrReaderFetchCommand("t7", bad)
                }
            }
        }
    }

    @Test
    fun parseHerdrTerminalDetailAndReadTextHandleDirectWrappedAndAnsiPayloads() {
        val directFinishedJson = """
            {
              "address": "t7",
              "name": "agent-pane",
              "title": "Codex",
              "cwd": "/workspace/project",
              "agent": "codex",
              "template": "codex",
              "state": "finished",
              "reported": true,
              "status": {
                "state": "working",
                "app": "codex",
                "msg": "Running unit tests"
              },
              "foreground": {
                "name": "node",
                "argv": ["node", "/usr/local/bin/codex", "--full-auto"]
              }
            }
        """.trimIndent()
        val direct = parseHerdrTerminalDetail(directFinishedJson)
        assertNotNull(direct)
        direct!!
        assertEquals("t7", direct.address)
        assertEquals("agent-pane", direct.name)
        assertEquals("finished", direct.state)
        assertTrue(direct.reported)
        assertEquals("codex", direct.template)
        assertEquals("working", direct.status)
        assertEquals("working", direct.statusState)
        assertEquals("codex", direct.statusApp)
        assertEquals("node", direct.fgName)
        assertEquals("node /usr/local/bin/codex --full-auto", direct.fgArgv)

        val wrappedJson = """
            {
              "ok": true,
              "terminal": {
                "address": "box-1/t8",
                "state": "live",
                "status": {
                  "app": "claude",
                  "msg": "Idle"
                },
                "argv": ["claude", "--resume"]
              }
            }
        """.trimIndent()
        val wrapped = parseHerdrTerminalDetail(wrappedJson)
        assertNotNull(wrapped)
        wrapped!!
        assertEquals("box-1/t8", wrapped.address)
        assertEquals("Idle", wrapped.status)
        assertEquals("claude", wrapped.statusApp)
        assertEquals("", wrapped.statusState)
        assertEquals("claude --resume", wrapped.fgArgv)

        val nullStatusJson = """
            {"address":"t9","state":"live","status":null,"reported":false,"foreground":{"name":"zsh","argv":["-zsh"]}}
        """.trimIndent()
        val plain = parseHerdrTerminalDetail(nullStatusJson)
        assertNotNull(plain)
        assertNull(plain!!.status)
        assertFalse(plain.reported)
        assertEquals("zsh", plain.fgName)
        assertEquals("-zsh", plain.fgArgv)

        assertNull(parseHerdrTerminalDetail(""))
        assertNull(parseHerdrTerminalDetail("not-json"))
        assertNull(parseHerdrTerminalDetail("""{"error":"not found"}"""))
        assertNull(parseHerdrTerminalDetail("""{"address":"../etc","state":"live"}"""))

        val lsWithDetails = """
            {
              "terminals": [
                {
                  "address": "t1",
                  "state": "live",
                  "template": "claude",
                  "reported": true,
                  "status": {"state": "busy", "app": "claude"}
                }
              ]
            }
        """.trimIndent()
        val lsEntries = parseHerdrTerminals(lsWithDetails)
        assertEquals(1, lsEntries.size)
        assertTrue(lsEntries[0].reported)
        assertEquals("claude", lsEntries[0].template)
        assertEquals("claude", lsEntries[0].statusApp)
        assertEquals("busy", lsEntries[0].statusState)

        val readJson = """{"complete":true,"text":"\u001b[1;32mHello\u001b[0m\r\n\u001b]0;title\u0007World\rLine3"}"""
        assertEquals("Hello\nWorld\nLine3", parseHerdrReadText(readJson))
    }

    @Test
    fun isHerdrAgentTerminalDistinguishesAgentsFromPlainShellsAndTools() {
        fun entry(
            fgName: String = "",
            fgArgv: String = "",
            agent: String = "",
            template: String = "",
            status: String? = null,
            statusState: String = "",
            statusApp: String = "",
            reported: Boolean = false
        ) = HerdrTerminalEntry(
            address = "t1",
            name = "",
            title = "",
            cwd = "/workspace/app",
            agent = agent,
            state = "live",
            status = status,
            fgName = fgName,
            fgArgv = fgArgv,
            reported = reported,
            template = template,
            statusApp = statusApp,
            statusState = statusState
        )

        // Priority 1: native herdr-core status/reported always wins
        assertTrue(isHerdrAgentTerminal(entry(fgName = "bash", status = "working")))
        assertTrue(isHerdrAgentTerminal(entry(fgName = "zsh", statusState = "idle")))
        assertTrue(isHerdrAgentTerminal(entry(fgName = "sh", statusApp = "claude")))
        assertTrue(isHerdrAgentTerminal(entry(fgName = "zsh", reported = true)))

        // Priority 2: known coding agents via fgName, template, agent, or runtime argv
        val knownAgents = listOf(
            "claude",
            "codex",
            "opencode",
            "aider",
            "gemini",
            "agy",
            "antigravity",
            "copilot",
            "cursor-agent",
            "goose",
            "amp",
            "cline",
            "droid",
            "kimi",
            "qwen",
            "freebuff",
            "pi"
        )
        for (agentName in knownAgents) {
            assertTrue("Expected fgName '$agentName' to be agent", isHerdrAgentTerminal(entry(fgName = agentName)))
            assertTrue(
                "Expected path '/usr/local/bin/$agentName' to be agent",
                isHerdrAgentTerminal(entry(fgName = "/usr/local/bin/$agentName"))
            )
            assertTrue("Expected template '$agentName' to be agent", isHerdrAgentTerminal(entry(template = agentName)))
            assertTrue("Expected agent '$agentName' to be agent", isHerdrAgentTerminal(entry(agent = agentName)))
        }
        assertTrue(isHerdrAgentTerminal(entry(fgName = "Claude")))
        assertTrue(isHerdrAgentTerminal(entry(fgName = "node", fgArgv = "node /opt/bin/codex.js --model o3")))
        assertTrue(isHerdrAgentTerminal(entry(fgName = "python3.12", fgArgv = "python3.12 /opt/aider.py --yes")))
        assertTrue(isHerdrAgentTerminal(entry(fgName = "", fgArgv = "/usr/bin/gemini")))

        // Plain shells & ordinary CLI tools without native status/reported -> false
        val plainShells = listOf(
            "sh",
            "bash",
            "zsh",
            "fish",
            "dash",
            "ash",
            "csh",
            "tcsh",
            "ksh",
            "nu",
            "nushell",
            "pwsh",
            "login",
            "tmux",
            "screen",
            "-zsh"
        )
        for (shell in plainShells) {
            assertFalse(
                "Expected plain shell '$shell' to be false",
                isHerdrAgentTerminal(entry(fgName = shell, agent = shell))
            )
        }
        val plainTools = listOf(
            entry(fgName = "vim", fgArgv = "vim notes/claude.md"),
            entry(fgName = "git", fgArgv = "git status"),
            entry(fgName = "htop"),
            entry(fgName = "python", fgArgv = "python app.py"),
            entry(fgName = "python3.13", fgArgv = "python3.13 /workspace/watch-progress.py --tui"),
            entry(fgName = "cargo", fgArgv = "cargo test"),
            entry(fgName = "pip", fgArgv = "pip list"),
            entry(fgName = "ping", fgArgv = "ping example.test"),
            entry(fgName = "node", fgArgv = "node server.js")
        )
        for (tool in plainTools) {
            assertFalse("Expected non-agent tool '${tool.fgName}' to be false", isHerdrAgentTerminal(tool))
        }
    }

    @Test
    fun fetchHerdrReaderPayloadHandlesSuccessMissingAndInvalidInputs() = runTest {
        val seenCommands = mutableListOf<String>()
        val okResult = fetchHerdrReaderPayload(target = "t7", session = "dev-sess") { cmd ->
            seenCommands.add(cmd)
            Result.success(
                """
                $HERDR_SECTION_GET
                {"address":"t7","name":"codex-review","state":"live","status":{"state":"done","app":"codex"}}
                $HERDR_SECTION_READ
                {"complete":true,"text":"\u001b[36mSummary\u001b[0m\r\nAll checks passed."}
                """.trimIndent()
            )
        }
        assertTrue(okResult.isSuccess)
        assertEquals(1, seenCommands.size)
        assertTrue(seenCommands[0].contains("HC_SESSION=\"dev-sess\"; export HC_SESSION;"))
        assertTrue(seenCommands[0].contains("hc read \"t7\" --lines 1200 --json"))
        val payload = okResult.getOrThrow()
        assertEquals("codex-review", payload.title)
        assertEquals("Summary\nAll checks passed.", payload.rawText)
        assertEquals(true, payload.isAgent)

        // hc get empty while hc read succeeds -> isAgent = null, title = target
        val readOnlyResult = fetchHerdrReaderPayload(target = "t8") {
            Result.success(
                """
                $HERDR_SECTION_GET
                $HERDR_SECTION_READ
                {"text":"plain output line"}
                """.trimIndent()
            )
        }
        assertTrue(readOnlyResult.isSuccess)
        val readOnly = readOnlyResult.getOrThrow()
        assertNull(readOnly.isAgent)
        assertEquals("t8", readOnly.title)
        assertEquals("plain output line", readOnly.rawText)

        // hc missing
        val missingRes = fetchHerdrReaderPayload("t7") {
            Result.success("$HERDR_SECTION_MISSING\n")
        }
        assertEquals(
            HerdrBoardErrorKind.HC_MISSING,
            (missingRes.exceptionOrNull() as? HerdrBoardException)?.kind
        )

        // Target absent / empty read section / timeout
        val emptyRead = fetchHerdrReaderPayload("t7") {
            Result.success("$HERDR_SECTION_GET\n\n$HERDR_SECTION_READ\n")
        }
        assertEquals(
            HerdrBoardErrorKind.READ_FAILED,
            (emptyRead.exceptionOrNull() as? HerdrBoardException)?.kind
        )
        val blankText = fetchHerdrReaderPayload("t7") {
            Result.success("$HERDR_SECTION_READ\n{\"text\":\"   \\n\"}")
        }
        assertEquals(
            HerdrBoardErrorKind.READ_FAILED,
            (blankText.exceptionOrNull() as? HerdrBoardException)?.kind
        )
        val timedOut = fetchHerdrReaderPayload("t7") {
            Result.failure(TimeoutException("timed out"))
        }
        assertTrue(timedOut.exceptionOrNull() is TimeoutException)

        // Unsafe target or session must fail BEFORE calling execCommand
        var callsOnUnsafe = 0
        val badTarget = fetchHerdrReaderPayload(target = "; rm -rf /", session = "ok") {
            callsOnUnsafe++
            Result.success("")
        }
        val badSession = fetchHerdrReaderPayload(target = "t7", session = "$(id)") {
            callsOnUnsafe++
            Result.success("")
        }
        assertEquals(0, callsOnUnsafe)
        assertTrue(badTarget.exceptionOrNull() is IllegalArgumentException)
        assertTrue(badSession.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun buildHerdrObserveCommandIsFishSafeExportsTrueColorAndRejectsUnsafeTargets() {
        val observeCmd = buildHerdrObserveCommand("machine/t4m_1")
        assertTrue(observeCmd.startsWith("/bin/sh -c '"))
        assertTrue(observeCmd.endsWith("'"))
        val inner = observeCmd.removePrefix("/bin/sh -c '").removeSuffix("'")
        assertFalse("Inner script must not contain single quotes", inner.contains('\''))
        assertFalse("Inner script must not contain backslashes", inner.contains('\\'))
        assertTrue(inner.contains("TERM=\"xterm-256color\""))
        assertTrue(inner.contains("COLORTERM=\"truecolor\""))
        assertTrue(inner.contains("exec hc attach --observe \"machine/t4m_1\""))

        // Syntax-check generated shell command with /bin/sh -n
        val shSyntax = ProcessBuilder("/bin/sh", "-n")
            .redirectErrorStream(true)
            .start()
        shSyntax.outputStream.bufferedWriter().use { it.write(inner) }
        val syntaxOut = shSyntax.inputStream.bufferedReader().readText()
        assertTrue("sh -n timed out", shSyntax.waitFor(5, TimeUnit.SECONDS))
        assertEquals("sh -n failed: $syntaxOut", 0, shSyntax.exitValue())

        for (bad in listOf("", "; rm -rf /", "$(id)", "`id`", "-h", "..", "t4m foo")) {
            assertThrows(IllegalArgumentException::class.java) {
                buildHerdrObserveCommand(bad)
            }
        }
    }

    @Test
    fun probeHerdrBoardCapturesTargetDimensionsFromHcGetAndHcLs() = runTest {
        val lsPayload = """
            {"terminals":[{"address":"t4m","agent":"zsh","cwd":"/home/xxb","state":"live","title":"btop","cols":120,"rows":36}]}
        """.trimIndent()
        val getPayload = """{"address":"t4m","state":"live","cols":144,"rows":42,"title":"btop"}"""
        val readPayload = """{"complete":true,"text":"btop frame"}"""

        val result = probeHerdrBoard("s-dim", "t4m", "", 1_000L) {
            Result.success(
                "$HERDR_SECTION_LS\n$lsPayload\n" +
                    "$HERDR_SECTION_READ_TARGET\nt4m\n" +
                    "$HERDR_SECTION_GET\n$getPayload\n" +
                    "$HERDR_SECTION_READ\n$readPayload"
            )
        }

        val snap = result.getOrThrow()
        assertEquals(144, snap.targetCols)
        assertEquals(42, snap.targetRows)
        assertEquals(120, snap.terminals.single().cols)
        assertEquals(36, snap.terminals.single().rows)
    }

    @Test
    fun runHerdrLiveObserveLoopStreamsBytesTransitionsStatusAndFallsBackOnUnavailable() = runTest {
        val observedStatuses = mutableListOf<HerdrLiveStreamStatus>()
        val emulator = TerminalEmulator(initialCols = 40, initialRows = 8, maxScrollback = 50)
        var attempts = 0

        val job = launch {
            runHerdrLiveObserveLoop(
                config = HerdrLiveObserveConfig(
                    sessionId = "s-obs",
                    targetAddress = "t4m",
                    cols = 40,
                    rows = 8,
                    retryDelayMs = 50L,
                    maxInitialFailures = 2
                ),
                onStatusChanged = { observedStatuses.add(it) },
                onBytesReceived = { bytes, len -> emulator.processBytes(bytes, 0, len) }
            ) { _, _, onChunk ->
                attempts++
                if (attempts == 1) {
                    val payload = "\u001B[?1049h\u001B[38;2;10;200;120mBTOP_OK\u001B[0m".toByteArray(Charsets.UTF_8)
                    onChunk(payload, payload.size)
                    Result.success(Unit)
                } else {
                    throw CancellationException("stop")
                }
            }
        }
        testScheduler.advanceUntilIdle()
        job.join()

        assertTrue(observedStatuses.contains(HerdrLiveStreamStatus.CONNECTING))
        assertTrue(observedStatuses.contains(HerdrLiveStreamStatus.STREAMING))
        assertEquals(HerdrLiveStreamStatus.IDLE, observedStatuses.last())
        emulator.withLock {
            val row0 = activeBuffer.getScreenRow(0)
            assertEquals("BTOP_OK", row0.toPlainString())
            assertEquals(AnsiPalette.packRgb(10, 200, 120), row0.fgColors[0])
        }

        // Empty initial failures quickly mark UNAVAILABLE and stop spinning
        val fallbackStatuses = mutableListOf<HerdrLiveStreamStatus>()
        var failAttempts = 0
        runHerdrLiveObserveLoop(
            config = HerdrLiveObserveConfig(
                sessionId = "s-fail",
                targetAddress = "t4m",
                cols = 40,
                rows = 8,
                retryDelayMs = 50L,
                maxInitialFailures = 2
            ),
            onStatusChanged = { fallbackStatuses.add(it) },
            onBytesReceived = { _, _ -> }
        ) { _, _, _ ->
            failAttempts++
            Result.failure(IllegalStateException("unsupported"))
        }
        assertEquals(2, failAttempts)
        assertEquals(HerdrLiveStreamStatus.UNAVAILABLE, fallbackStatuses.last())
    }

    @Test
    fun herdrBoardStateManagesLiveEmulatorLifecycleViewModeToggleAndEinkThrottling() {
        val state = HerdrBoardState()
        assertEquals(HerdrBoardViewMode.LIVE_TERMINAL, state.viewMode)
        assertEquals(80 to 24, resolveEffectiveHerdrLiveDimensions(0, -1))
        assertEquals(400 to 200, resolveEffectiveHerdrLiveDimensions(999, 999))
        assertEquals(1_500L, resolveHerdrLiveFrameIntervalMs(isEinkTheme = true))
        assertEquals(33L, resolveHerdrLiveFrameIntervalMs(isEinkTheme = false))

        val emu1 = state.acquireLiveEmulator("s1", "t4m", cols = 100, rows = 30)
        assertSame(emu1, state.liveEmulatorFor("s1", "t4m"))
        // Resizing same key reuses emulator instance
        val emu1Resized = state.acquireLiveEmulator("s1", "t4m", cols = 120, rows = 40)
        assertSame(emu1, emu1Resized)
        assertEquals(120, emu1.cols)
        assertEquals(40, emu1.rows)

        // Not rendered until first frame arrives
        state.liveStreamStatus = HerdrLiveStreamStatus.STREAMING
        assertFalse(shouldRenderHerdrLiveTerminal(state.viewMode, state.liveStreamStatus, false, emu1))
        state.liveStreamHasFrameFlow.value = true
        assertTrue(shouldRenderHerdrLiveTerminal(state.viewMode, state.liveStreamStatus, true, emu1))
        assertEquals(HERDR_BOARD_LIVE_METADATA_POLL_INTERVAL_MS, resolveActiveHerdrMetadataPollIntervalMs(state, false))
        assertEquals(
            HERDR_BOARD_LIVE_EINK_METADATA_POLL_INTERVAL_MS,
            resolveActiveHerdrMetadataPollIntervalMs(state, true)
        )

        // Toggling to compact summary disables live canvas rendering and restores standard poll rate
        state.toggleViewMode()
        assertEquals(HerdrBoardViewMode.COMPACT_TEXT, state.viewMode)
        assertFalse(shouldRenderHerdrLiveTerminal(state.viewMode, state.liveStreamStatus, true, emu1))
        assertEquals(HERDR_BOARD_POLL_INTERVAL_MS, resolveActiveHerdrMetadataPollIntervalMs(state, false))

        // Toggling back from UNAVAILABLE resets state and bumps reconnect nonce
        state.liveStreamStatus = HerdrLiveStreamStatus.UNAVAILABLE
        val nonceBefore = state.liveReconnectNonce
        state.toggleViewMode()
        assertEquals(HerdrBoardViewMode.LIVE_TERMINAL, state.viewMode)
        assertEquals(HerdrLiveStreamStatus.IDLE, state.liveStreamStatus)
        assertEquals(nonceBefore + 1, state.liveReconnectNonce)

        // Switching target replaces emulator & resets hasFrame
        val emu2 = state.acquireLiveEmulator("s1", "t9z", cols = 80, rows = 24)
        assertNotSame(emu1, emu2)
        assertFalse(state.liveStreamHasFrame)

        // Pruning session clears live holder
        state.pruneClosedSessions(setOf("other-session"))
        assertNull(state.liveEmulatorFor("s1", "t9z"))
        assertEquals(HerdrLiveStreamStatus.IDLE, state.liveStreamStatus)
    }
}
