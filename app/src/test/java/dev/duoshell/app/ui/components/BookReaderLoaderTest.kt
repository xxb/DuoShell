/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import android.content.Context
import android.content.ContextWrapper
import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import dev.duoshell.app.ssh.BidirectionalExecChannel
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ssh.DEFAULT_OUT_OF_BAND_OUTPUT_BYTES
import dev.duoshell.app.ssh.DisconnectReason
import dev.duoshell.app.ssh.HERDR_READER_MAX_OUTPUT_BYTES
import dev.duoshell.app.ssh.HERDR_READER_SSH_TIMEOUT_MS
import dev.duoshell.app.ssh.HERDR_SECTION_GET
import dev.duoshell.app.ssh.HERDR_SECTION_MISSING
import dev.duoshell.app.ssh.HERDR_SECTION_READ
import dev.duoshell.app.ssh.HERDR_WIRE_KIND_DATA
import dev.duoshell.app.ssh.HostProfile
import dev.duoshell.app.ssh.KeepAliveServiceController
import dev.duoshell.app.ssh.MAX_OUT_OF_BAND_OUTPUT_BYTES
import dev.duoshell.app.ssh.ShellSession
import dev.duoshell.app.ssh.SshConnectMode
import dev.duoshell.app.ssh.SshDisconnectOutcome
import dev.duoshell.app.ssh.SshDisconnectSnapshot
import dev.duoshell.app.ssh.SshSessionManager
import dev.duoshell.app.ssh.SshStreamExecutor
import dev.duoshell.app.ssh.classifySshDisconnect
import dev.duoshell.app.ssh.encodeHerdrCloseFrame
import dev.duoshell.app.ssh.encodeHerdrWireFrame
import dev.duoshell.app.ssh.execOutOfBandOnChannel
import dev.duoshell.app.ssh.fetchHerdrReaderPayload
import dev.duoshell.app.ssh.readHerdrJsonLine
import dev.duoshell.app.ssh.readHerdrWireFrame
import dev.duoshell.terminal.TerminalPaletteRegistry
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BookReaderLoaderTest {

    private class FakeAppContext : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this
    }

    private val noOpKeepAliveController = object : KeepAliveServiceController {
        override fun start(context: Context): Boolean = true
        override fun stop(context: Context) {}
    }

    @Before
    fun setUp() {
        SshSessionManager.resetForTest()
        SshSessionManager.keepAliveServiceController = noOpKeepAliveController
        SshSessionManager.wakeReconnectRetryAttempts = 0
        SshSessionManager.wakeReconnectRetryDelayMs = 0L
    }

    @After
    fun tearDown() {
        SshSessionManager.resetForTest()
    }

    private fun osc1337SetUserVar(key: String, value: String): String {
        val b64 = Base64.getEncoder().encodeToString(value.toByteArray(Charsets.UTF_8))
        return "\u001B]1337;SetUserVar=$key=$b64\u0007"
    }

    private fun makeConnectedJschSession(host: String = "192.0.2.10"): Session =
        JSch().getSession("tester", host, 22).also { jschSession ->
            val field = Session::class.java.getDeclaredField("isConnected")
            field.isAccessible = true
            field.setBoolean(jschSession, true)
        }

    private fun makeDoc(title: String, sourceLabel: String, text: String) = BookDocument(
        title = title,
        sourceLabel = sourceLabel,
        blocks = listOf(
            BookBlock.Paragraph(
                anchorLineIndex = 0,
                spans = listOf(BookTextSpan(text = text, style = BookTextStyle.PLAIN))
            )
        )
    )

    @Test
    fun loadReturnsRemoteDocumentWhenFocusAndHerdrFetchSucceed() = runTest {
        var fallbackCalls = 0
        var seenCommand = ""
        var capturedIsAgent: Boolean? = null

        val result = BookReaderLoader.load(
            focus = HerdrReaderFocus(terminal = "t7", session = "dev-work"),
            fallbackTitle = "Local Tab",
            execRemote = { cmd ->
                seenCommand = cmd
                Result.success(
                    """
                    $HERDR_SECTION_GET
                    {"address":"t7","name":"claude-pane","state":"live","reported":true,"foreground":{"name":"claude"}}
                    $HERDR_SECTION_READ
                    {"complete":true,"text":"\u001b[1m# Result\u001b[0m\r\nRemote body"}
                    """.trimIndent()
                )
            },
            parseRemoteText = { rawText, title, sourceLabel, isAgent ->
                capturedIsAgent = isAgent
                makeDoc(title = title, sourceLabel = sourceLabel, text = rawText)
            },
            extractLocalFallback = {
                fallbackCalls++
                makeDoc(title = "Local Tab", sourceLabel = "local", text = "fallback")
            }
        )

        assertEquals(0, fallbackCalls)
        assertTrue(seenCommand.contains("HC_SESSION=\"dev-work\"; export HC_SESSION;"))
        assertTrue(seenCommand.contains("hc get \"t7\" --json"))
        assertTrue(seenCommand.contains("hc read \"t7\" --lines 1200 --json"))
        assertEquals("claude-pane", result.title)
        assertEquals("herdr-core", result.sourceLabel)
        assertEquals(true, capturedIsAgent)
        assertEquals("# Result\nRemote body", result.toPlainText(hideProcess = false))
    }

    @Test
    fun loadPassesNullIsAgentAndUsesTitleFallbackWhenGetSectionAbsent() = runTest {
        var capturedIsAgent: Boolean? = true
        val doc = BookReaderLoader.load(
            focus = HerdrReaderFocus(terminal = "t9", session = null),
            fallbackTitle = "Session Tab",
            execRemote = {
                Result.success(
                    """
                    $HERDR_SECTION_GET
                    $HERDR_SECTION_READ
                    {"text":"line one\nline two"}
                    """.trimIndent()
                )
            },
            parseRemoteText = { rawText, title, sourceLabel, isAgent ->
                capturedIsAgent = isAgent
                makeDoc(title = title, sourceLabel = sourceLabel, text = rawText)
            },
            extractLocalFallback = {
                error("fallback should not be called")
            }
        )

        assertNull(capturedIsAgent)
        assertEquals("t9", doc.title)
        assertEquals("herdr-core", doc.sourceLabel)
    }

    @Test
    fun loadFallsBackSilentlyWhenFocusMissingBlankOrExecRemoteNull() = runTest {
        val localDoc = makeDoc(title = "Local", sourceLabel = "local", text = "local-buffer")
        var remoteCalls = 0
        var parseCalls = 0

        val countingRemote: suspend (String) -> Result<String> = {
            remoteCalls++
            Result.success("")
        }

        val cases = listOf<Pair<HerdrReaderFocus?, (suspend (String) -> Result<String>)?>>(
            null to countingRemote,
            HerdrReaderFocus(terminal = "", session = "dev") to countingRemote,
            HerdrReaderFocus(terminal = "   ", session = null) to countingRemote,
            HerdrReaderFocus(terminal = "t7", session = null) to null
        )

        for ((focus, execRemote) in cases) {
            val doc = BookReaderLoader.load(
                focus = focus,
                fallbackTitle = "Local",
                execRemote = execRemote,
                parseRemoteText = { rawText, title, sourceLabel, _ ->
                    parseCalls++
                    makeDoc(title, sourceLabel, rawText)
                },
                extractLocalFallback = { localDoc }
            )
            assertSame(localDoc, doc)
        }
        assertEquals(0, remoteCalls)
        assertEquals(0, parseCalls)
    }

    @Test
    fun loadFallsBackSilentlyOnMissingHcTargetAbsentEmptyReadAndTimeouts() = runTest {
        val localDoc = makeDoc(title = "Local", sourceLabel = "local", text = "local-buffer")
        val failureResponders: List<suspend (String) -> Result<String>> = listOf(
            { Result.success("$HERDR_SECTION_MISSING\n") },
            { Result.success("$HERDR_SECTION_GET\n\n$HERDR_SECTION_READ\n") },
            { Result.success("$HERDR_SECTION_READ\n{\"text\":\"   \\n\"}") },
            { Result.success("$HERDR_SECTION_READ\nnot-json") },
            { Result.failure(TimeoutException("ssh channel timed out")) },
            { throw IllegalStateException("ssh disconnected") }
        )

        for (responder in failureResponders) {
            var parseCalled = false
            val doc = BookReaderLoader.load(
                focus = HerdrReaderFocus(terminal = "t7", session = "default"),
                fallbackTitle = "Local",
                execRemote = responder,
                parseRemoteText = { rawText, title, sourceLabel, _ ->
                    parseCalled = true
                    makeDoc(title, sourceLabel, rawText)
                },
                extractLocalFallback = { localDoc }
            )
            assertFalse(parseCalled)
            assertSame(localDoc, doc)
        }
    }

    @Test
    fun loadRejectsInjectionCharsInTerminalOrSessionWithoutCallingExecRemote() = runTest {
        val localDoc = makeDoc(title = "Local", sourceLabel = "local", text = "safe-local")
        val unsafePayloads = listOf(
            "; rm -rf /",
            "$(id)",
            "`id`",
            "--flag",
            "../etc",
            "bad value",
            "a'b",
            "a\"b",
            "a\\b",
            "a\nb",
            "a\rb"
        )

        var remoteCalls = 0
        for (bad in unsafePayloads) {
            val badTerminalDoc = BookReaderLoader.load(
                focus = HerdrReaderFocus(terminal = bad, session = "safe-session"),
                fallbackTitle = "Local",
                execRemote = {
                    remoteCalls++
                    Result.success("")
                },
                parseRemoteText = { rawText, title, sourceLabel, _ ->
                    makeDoc(title, sourceLabel, rawText)
                },
                extractLocalFallback = { localDoc }
            )
            assertSame(localDoc, badTerminalDoc)

            val badSessionDoc = BookReaderLoader.load(
                focus = HerdrReaderFocus(terminal = "t7", session = bad),
                fallbackTitle = "Local",
                execRemote = {
                    remoteCalls++
                    Result.success("")
                },
                parseRemoteText = { rawText, title, sourceLabel, _ ->
                    makeDoc(title, sourceLabel, rawText)
                },
                extractLocalFallback = { localDoc }
            )
            assertSame(localDoc, badSessionDoc)
        }

        assertEquals(0, remoteCalls)
    }

    @Test
    fun loadRethrowsCancellationExceptionInsteadOfFallingBack() = runTest {
        var fallbackCalled = false
        var caught: CancellationException? = null
        try {
            BookReaderLoader.load(
                focus = HerdrReaderFocus(terminal = "t7"),
                fallbackTitle = "Local",
                execRemote = { throw CancellationException("cancelled") },
                parseRemoteText = { rawText, title, sourceLabel, _ ->
                    makeDoc(title, sourceLabel, rawText)
                },
                extractLocalFallback = {
                    fallbackCalled = true
                    makeDoc("Local", "local", "fallback")
                }
            )
        } catch (ce: CancellationException) {
            caught = ce
        }

        assertTrue(caught != null)
        assertFalse(fallbackCalled)
    }

    @Test
    fun loadForSessionSkipsRemoteExecForSandboxAndDisconnectedSessions() = runTest {
        var remoteCalls = 0

        val sandbox = ShellSession(initialTitle = "Local Sandbox", isSandbox = true).apply {
            emulator.processText(osc1337SetUserVar("herdr_terminal", "t7"))
            emulator.processText(osc1337SetUserVar("herdr_session", "dev-work"))
            emulator.processText("sandbox local output line\r\n")
            execOutOfBandOverrideForTest = { _, _, _, _ ->
                remoteCalls++
                Result.success("")
            }
        }
        assertEquals("t7", sandbox.herdrTerminal)
        assertEquals("dev-work", sandbox.herdrSession)

        val sandboxDoc = BookReaderLoader.loadForSession(sandbox, TerminalPaletteRegistry.EINK_MONOCHROME)
        assertEquals(0, remoteCalls)
        assertEquals("终端输出提取", sandboxDoc.sourceLabel)
        assertTrue(sandboxDoc.toPlainText(hideProcess = false).contains("sandbox local output line"))

        val disconnected = ShellSession(
            initialTitle = "Remote Node",
            isSandbox = false,
            hostProfile = HostProfile(id = "h-disc", alias = "Remote Node", host = "192.0.2.11", username = "tester")
        ).apply {
            emulator.processText(osc1337SetUserVar("herdr_terminal", "t7"))
            emulator.processText("disconnected local output line\r\n")
            execOutOfBandOverrideForTest = { _, _, _, _ ->
                remoteCalls++
                Result.success("")
            }
        }
        val disconnectedDoc = BookReaderLoader.loadForSession(disconnected, TerminalPaletteRegistry.EINK_MONOCHROME)
        assertEquals(0, remoteCalls)
        assertEquals("终端输出提取", disconnectedDoc.sourceLabel)
        assertTrue(disconnectedDoc.toPlainText(hideProcess = false).contains("disconnected local output line"))

        // Even if state is CONNECTED, a null or disconnected JSch session must skip remote exec
        disconnected.updateState(ConnectionState.CONNECTED)
        disconnected.jschSession = JSch().getSession("tester", "192.0.2.11", 22)
        val noTransportDoc = BookReaderLoader.loadForSession(disconnected, TerminalPaletteRegistry.EINK_MONOCHROME)
        assertEquals(0, remoteCalls)
        assertTrue(noTransportDoc.toPlainText(hideProcess = false).contains("disconnected local output line"))
    }

    @Test
    fun loadForSessionReadsOsc1337FocusWhenConnectedAndClearsOnDisconnectDropAndReconnectStart() = runTest {
        val profile = HostProfile(id = "h-conn", alias = "build-box", host = "192.0.2.20", username = "tester")
        val session = ShellSession(
            initialTitle = profile.displayTitle,
            isSandbox = false,
            hostProfile = profile
        ).apply {
            jschSession = makeConnectedJschSession(profile.host)
            updateState(ConnectionState.CONNECTED)
        }
        SshSessionManager.setSessionsForTest(listOf(session), activeId = session.id)

        var seenCommand = ""
        var seenTimeoutMs = -1L
        var seenMaxOutputBytes = -1
        var remoteCalls = 0
        session.execOutOfBandOverrideForTest = { command, _, timeoutMs, maxOutputBytes ->
            remoteCalls++
            seenCommand = command
            seenTimeoutMs = timeoutMs
            seenMaxOutputBytes = maxOutputBytes
            Result.success(
                """
                $HERDR_SECTION_GET
                {"address":"t7","name":"agent-pane","state":"live","reported":true,"foreground":{"name":"claude"}}
                $HERDR_SECTION_READ
                {"complete":true,"text":"● Reading src/app.kt\n\n## Summary\nEverything is wired."}
                """.trimIndent()
            )
        }

        session.emulator.processText("Preserved screen line\r\n")
        session.emulator.processText(osc1337SetUserVar("herdr_terminal", "  t7  "))
        session.emulator.processText(osc1337SetUserVar("herdr_session", "  work-1 "))
        assertEquals("t7", session.herdrTerminal)
        assertEquals("work-1", session.herdrSession)

        val agentDoc = BookReaderLoader.loadForSession(session, TerminalPaletteRegistry.EINK_MONOCHROME)
        assertEquals(1, remoteCalls)
        assertEquals(HERDR_READER_SSH_TIMEOUT_MS, seenTimeoutMs)
        assertEquals(HERDR_READER_MAX_OUTPUT_BYTES, seenMaxOutputBytes)
        assertTrue(seenCommand.contains("HC_SESSION=\"work-1\"; export HC_SESSION;"))
        assertTrue(seenCommand.contains("hc get \"t7\" --json"))
        assertTrue(seenCommand.contains("hc read \"t7\" --lines 1200 --json"))
        assertEquals("herdr-core", agentDoc.sourceLabel)
        assertEquals("agent-pane", agentDoc.title)
        assertEquals(BookContentKind.AGENT, agentDoc.contentKind)
        assertTrue(agentDoc.defaultCompactMode)
        assertTrue(agentDoc.toPlainText(hideProcess = true).contains("Everything is wired."))

        // 1. Abnormal drop preserves screen text while clearing remote herdr user vars
        SshSessionManager.applyDisconnectOutcome(
            context = null,
            sessionObj = session,
            profile = profile,
            mode = SshConnectMode.INITIAL,
            outcome = SshDisconnectOutcome(
                reason = DisconnectReason.ABNORMAL_DROP,
                targetState = ConnectionState.ERROR,
                shouldAutoCloseTab = false,
                bannerMessage = "dropped"
            )
        )
        assertNull(session.herdrTerminal)
        assertNull(session.herdrSession)
        val afterDropDoc = BookReaderLoader.loadForSession(session, TerminalPaletteRegistry.EINK_MONOCHROME)
        assertEquals(1, remoteCalls)
        assertEquals("终端输出提取", afterDropDoc.sourceLabel)
        assertTrue(afterDropDoc.toPlainText(hideProcess = false).contains("Preserved screen line"))

        // 2. Reconnect start clears any stale remote herdr user vars immediately
        session.emulator.processText(osc1337SetUserVar("herdr_terminal", "t8"))
        session.emulator.processText(osc1337SetUserVar("herdr_session", "stale-sess"))
        val reconnectGate = CountDownLatch(1)
        val reconnectStarted = CountDownLatch(1)
        SshSessionManager.sshStreamExecutor = SshStreamExecutor {
            reconnectStarted.countDown()
            assertTrue(reconnectGate.await(3, TimeUnit.SECONDS))
            classifySshDisconnect(SshDisconnectSnapshot(manualDisconnect = false, caughtException = IOException("eof")))
        }
        assertTrue(SshSessionManager.reconnectSession(FakeAppContext(), session.id, isAutoWake = false))
        assertNull(session.herdrTerminal)
        assertNull(session.herdrSession)
        assertTrue(reconnectStarted.await(3, TimeUnit.SECONDS))
        reconnectGate.countDown()

        // 3. Manual disconnect and direct clearRemoteUserVars() clear vars too
        session.jschSession = makeConnectedJschSession(profile.host)
        session.updateState(ConnectionState.CONNECTED)
        session.emulator.processText(osc1337SetUserVar("herdr_terminal", "t9"))
        session.emulator.processText(osc1337SetUserVar("herdr_session", "live-sess"))
        SshSessionManager.disconnectAllRemote(FakeAppContext())
        assertNull(session.herdrTerminal)
        assertNull(session.herdrSession)

        session.emulator.processText(osc1337SetUserVar("herdr_terminal", "t10"))
        session.clearRemoteUserVars()
        assertNull(session.herdrTerminal)
    }

    @Test
    fun loadForSessionFetches1200LinesAndPreservesLongRemoteAgentHistoryWithoutClippingAt600() = runTest {
        val profile = HostProfile(id = "h-long", alias = "build-box", host = "192.0.2.30", username = "tester")
        val session = ShellSession(
            initialTitle = profile.displayTitle,
            isSandbox = false,
            hostProfile = profile
        ).apply {
            jschSession = makeConnectedJschSession(profile.host)
            updateState(ConnectionState.CONNECTED)
        }
        SshSessionManager.setSessionsForTest(listOf(session), activeId = session.id)
        session.emulator.processText(osc1337SetUserVar("herdr_terminal", "t7"))

        val longAgentBody = (1..900).joinToString("\\n") { idx ->
            when (idx) {
                1 -> "❯ Initial prompt"
                12 -> "Early agent detail line 12"
                895 -> "❯ Follow-up prompt"
                896 -> "Thought for 1s"
                897 -> "● Final remote reply"
                else -> "Agent log line $idx"
            }
        }
        var seenCommand = ""
        var seenMaxOutputBytes = -1
        session.execOutOfBandOverrideForTest = { command, _, _, maxOutputBytes ->
            seenCommand = command
            seenMaxOutputBytes = maxOutputBytes
            Result.success(
                """
                $HERDR_SECTION_GET
                {"address":"t7","name":"agent-long","state":"live","reported":true,"foreground":{"name":"claude"}}
                $HERDR_SECTION_READ
                {"complete":true,"text":"$longAgentBody"}
                """.trimIndent()
            )
        }

        val doc = BookReaderLoader.loadForSession(session, TerminalPaletteRegistry.EINK_MONOCHROME)
        assertTrue(seenCommand.contains("hc read \"t7\" --lines 1200 --json"))
        assertEquals(HERDR_READER_MAX_OUTPUT_BYTES, seenMaxOutputBytes)
        assertEquals(BookContentKind.AGENT, doc.contentKind)
        val rawText = doc.toPlainText(hideProcess = false)
        assertTrue(
            "Agent history > 600 lines must reach parsePlainText without 600-line clipping",
            rawText.contains("Early agent detail line 12")
        )
        assertTrue(rawText.contains("Final remote reply"))
    }

    @Test
    fun execOutOfBandOnChannelPreserves80KiBReaderPayloadUnderReaderLimitAndClampsOver1MiB() = runTest {
        val longAgentBody = (1..900).joinToString("\\n") { idx ->
            when (idx) {
                1 -> "❯ Initial prompt"
                12 -> "Early detail line 12 — padding to exceed 32 KiB transport cap cleanly"
                895 -> "❯ Follow-up prompt"
                896 -> "Thought for 1s"
                897 -> "● Final reply past 80 KiB"
                else -> "Agent transport payload line $idx with deterministic padding text 0123456789abcdef"
            }
        }
        val payloadText =
            """
            $HERDR_SECTION_GET
            {"address":"t7","name":"agent-80k","state":"live","reported":true,"foreground":{"name":"claude"}}
            $HERDR_SECTION_READ
            {"complete":true,"text":"$longAgentBody"}
            """.trimIndent()
        val payloadBytes = payloadText.toByteArray(Charsets.UTF_8)
        assertTrue("Expected payload > 70 KiB but got ${payloadBytes.size}", payloadBytes.size > 70 * 1024)

        // 1. Default 32 KiB limit truncates ~80 KiB payload at DEFAULT_OUT_OF_BAND_OUTPUT_BYTES and fails JSON parse
        val defaultRes = execOutOfBandOnChannel(
            exec = ReaderFakeChannelExec(payloadBytes),
            timeoutMs = 2_000L
        )
        assertTrue(defaultRes.isSuccess)
        assertEquals(
            DEFAULT_OUT_OF_BAND_OUTPUT_BYTES,
            defaultRes.getOrThrow().toByteArray(Charsets.UTF_8).size
        )
        val truncatedFetch = fetchHerdrReaderPayload(target = "t7") { defaultRes }
        assertTrue(truncatedFetch.isFailure)

        // 2. HERDR_READER_MAX_OUTPUT_BYTES preserves the full ~80 KiB payload through fetch + parsePlainText
        val readerRes = execOutOfBandOnChannel(
            exec = ReaderFakeChannelExec(payloadBytes),
            timeoutMs = 2_000L,
            maxOutputBytes = HERDR_READER_MAX_OUTPUT_BYTES
        )
        assertTrue(readerRes.isSuccess)
        assertEquals(payloadBytes.size, readerRes.getOrThrow().toByteArray(Charsets.UTF_8).size)
        val fullPayload = fetchHerdrReaderPayload(target = "t7") { readerRes }.getOrThrow()
        val parsedDoc = BookReaderParser.parsePlainText(
            rawText = fullPayload.rawText,
            title = fullPayload.title,
            sourceLabel = "herdr-core",
            contentKindHint = fullPayload.isAgent?.let {
                if (it) BookContentKind.AGENT else BookContentKind.TERMINAL
            }
        )
        val parsedText = parsedDoc.toPlainText(hideProcess = false)
        assertTrue(parsedText.contains("Early detail line 12"))
        assertTrue(parsedText.contains("Final reply past 80 KiB"))

        // 3. Hard ceiling clamps >1 MiB stdout strictly to MAX_OUT_OF_BAND_OUTPUT_BYTES (1,048,576 bytes)
        val oversizedBytes = ByteArray(1_100_000) { 'x'.code.toByte() }
        val clampedRes = execOutOfBandOnChannel(
            exec = ReaderFakeChannelExec(oversizedBytes),
            timeoutMs = 2_000L,
            maxOutputBytes = 2 * 1024 * 1024
        )
        assertTrue(clampedRes.isSuccess)
        assertEquals(
            MAX_OUT_OF_BAND_OUTPUT_BYTES,
            clampedRes.getOrThrow().toByteArray(Charsets.UTF_8).size
        )
    }

    @Test
    fun loadForSessionPrefersStyledHcConnectStreamAndFallsBackOnAltScreenOrFailure() = runBlocking {
        val profile = HostProfile(id = "h-styled", alias = "build-box", host = "192.0.2.40", username = "tester")
        val session = ShellSession(
            initialTitle = profile.displayTitle,
            isSandbox = false,
            hostProfile = profile
        ).apply {
            jschSession = makeConnectedJschSession(profile.host)
            updateState(ConnectionState.CONNECTED)
            emulator.processText("Local screen fallback line\r\n")
            emulator.processText(osc1337SetUserVar("herdr_terminal", "t7h"))
            emulator.processText(osc1337SetUserVar("herdr_session", "work"))
        }
        var plainExecCalls = 0
        session.execOutOfBandOverrideForTest = { _, _, _, _ ->
            plainExecCalls++
            Result.success(
                """
                $HERDR_SECTION_GET
                {"address":"t7h","name":"agy-plain","state":"live","reported":true,"status":{"app":"antigravity"}}
                $HERDR_SECTION_READ
                {"complete":true,"text":"────\n> Fallback prompt\n\n▸ Thought for 2s\n\n  Plain text fallback reply."}
                """.trimIndent()
            )
        }

        val styledAnsi = buildString {
            append("\u001b[38;5;8m────────────────────────────────────────\u001b[0m\r\n")
            append("\u001b[1m\u001b[38;5;4m> First question\u001b[0m\r\n\r\n")
            append("\u001b[38;5;7m▸ Thought for 3s\u001b[0m\r\n\r\n")
            append("  Checking progress update...\r\n\r\n")
            append("\u001b[38;5;2m● \u001b[1m\u001b[38;5;3mRan \u001b[0m\u001b[38;5;7mpytest\u001b[0m\r\n\r\n")
            append("  \u001b[1m結論摘要\u001b[0m\r\n")
            append("  Verified on \u001b[38;5;12mPocket Duo\u001b[0m.\r\n")
        }
        session.interactiveExecOverrideForTest = { _, _, block ->
            val clientToSrvIn = PipedInputStream(64 * 1024)
            val clientOut = PipedOutputStream(clientToSrvIn)
            val srvToClientIn = PipedInputStream(64 * 1024)
            val srvOut = PipedOutputStream(srvToClientIn)
            val job = launch(Dispatchers.IO) {
                readHerdrJsonLine(clientToSrvIn)
                srvOut.write(("""{"jsonrpc":"2.0","id":1,"result":{"ok":true}}""" + "\n").toByteArray(Charsets.UTF_8))
                srvOut.flush()
                readHerdrWireFrame(clientToSrvIn)
                val attachJson =
                    """{"jsonrpc":"2.0","id":2,"result":{"channel":4,"terminal":{"address":"t7h","name":"agy-styled","cols":120,"rows":32,"reported":true}}}"""
                srvOut.write(encodeHerdrWireFrame(0, HERDR_WIRE_KIND_DATA, attachJson.toByteArray(Charsets.UTF_8)))
                srvOut.write(encodeHerdrWireFrame(4, HERDR_WIRE_KIND_DATA, styledAnsi.toByteArray(Charsets.UTF_8)))
                srvOut.write(encodeHerdrCloseFrame(4))
                srvOut.flush()
            }
            val res = block(
                BidirectionalExecChannel(
                    stdout = srvToClientIn,
                    stdin = clientOut,
                    close = {
                        runCatching { srvOut.close() }
                        runCatching { clientOut.close() }
                    }
                )
            )
            job.join()
            res
        }

        val styledDoc = BookReaderLoader.loadForSession(session, TerminalPaletteRegistry.EINK_MONOCHROME)
        assertEquals(0, plainExecCalls)
        assertEquals("agy-styled", styledDoc.title)
        assertEquals("herdr-core", styledDoc.sourceLabel)
        assertEquals(BookContentKind.AGENT, styledDoc.contentKind)
        assertEquals(1, styledDoc.turns.size)
        assertEquals(1, styledDoc.turns[0].progressSegments.size)
        assertTrue(styledDoc.turns[0].bodyBlocks.any { it is BookBlock.Heading && it.level == 3 })

        // Alternate-screen styled attach automatically falls back to plain hc get + hc read
        session.interactiveExecOverrideForTest = { _, _, block ->
            val clientToSrvIn = PipedInputStream(64 * 1024)
            val clientOut = PipedOutputStream(clientToSrvIn)
            val srvToClientIn = PipedInputStream(64 * 1024)
            val srvOut = PipedOutputStream(srvToClientIn)
            val job = launch(Dispatchers.IO) {
                readHerdrJsonLine(clientToSrvIn)
                srvOut.write(("""{"jsonrpc":"2.0","id":1,"result":{"ok":true}}""" + "\n").toByteArray(Charsets.UTF_8))
                srvOut.flush()
                readHerdrWireFrame(clientToSrvIn)
                val attachJson =
                    """{"jsonrpc":"2.0","id":2,"result":{"channel":6,"terminal":{"address":"t7h","name":"alt-pane","cols":80,"rows":24,"reported":true}}}"""
                srvOut.write(encodeHerdrWireFrame(0, HERDR_WIRE_KIND_DATA, attachJson.toByteArray(Charsets.UTF_8)))
                srvOut.write(
                    encodeHerdrWireFrame(6, HERDR_WIRE_KIND_DATA, "\u001b[?1049hAlt screen TUI".toByteArray(Charsets.UTF_8))
                )
                srvOut.write(encodeHerdrCloseFrame(6))
                srvOut.flush()
            }
            val res = block(
                BidirectionalExecChannel(
                    stdout = srvToClientIn,
                    stdin = clientOut,
                    close = {
                        runCatching { srvOut.close() }
                        runCatching { clientOut.close() }
                    }
                )
            )
            job.join()
            res
        }
        val altFallbackDoc = BookReaderLoader.loadForSession(session, TerminalPaletteRegistry.EINK_MONOCHROME)
        assertEquals(1, plainExecCalls)
        assertEquals("agy-plain", altFallbackDoc.title)
        assertTrue(altFallbackDoc.toPlainText(hideProcess = true).contains("Plain text fallback reply."))

        // If both styled and plain remote paths fail, falls back cleanly to local session emulator
        session.interactiveExecOverrideForTest = { _, _, _ -> Result.failure(IOException("connect failed")) }
        session.execOutOfBandOverrideForTest = { _, _, _, _ -> Result.failure(IOException("read failed")) }
        val localDoc = BookReaderLoader.loadForSession(session, TerminalPaletteRegistry.EINK_MONOCHROME)
        assertEquals("终端输出提取", localDoc.sourceLabel)
        assertTrue(localDoc.toPlainText(hideProcess = false).contains("Local screen fallback line"))
    }

    private class ReaderFakeChannelExec(stdoutBytes: ByteArray) : ChannelExec() {
        private val outStream = ByteArrayInputStream(stdoutBytes)
        private val errStream = ByteArrayInputStream(ByteArray(0))

        override fun connect(connectTimeout: Int) {}

        override fun getInputStream(): InputStream = outStream

        override fun getErrStream(): InputStream = errStream

        override fun isClosed(): Boolean = outStream.available() == 0 && errStream.available() == 0

        override fun getExitStatus(): Int = 0

        override fun disconnect() {}
    }
}
