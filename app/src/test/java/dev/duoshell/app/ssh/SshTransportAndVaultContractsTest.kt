/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import android.content.Context
import android.content.ContextWrapper
import dev.duoshell.app.ui.components.BookReaderLoader
import dev.duoshell.terminal.TerminalPaletteRegistry
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SshTransportAndVaultContractsTest {

    @After
    fun tearDown() {
        SshSessionManager.resetForTest()
    }

    private class FakeSshPtyShellChannel(
        override var isConnected: Boolean = true
    ) : SshPtyShellChannel {
        val resizeEvents = mutableListOf<List<Int>>()
        var disconnected: Boolean = false

        override fun setPtySize(cols: Int, rows: Int, widthPx: Int, heightPx: Int) {
            synchronized(resizeEvents) {
                resizeEvents += listOf(cols, rows, widthPx, heightPx)
            }
        }

        override fun disconnect() {
            disconnected = true
            isConnected = false
        }
    }

    private class FakeSshSessionConnection(
        override var isConnected: Boolean = true,
        override val remoteHost: String = "fake.local",
        override val remotePort: Int = 2222,
        override val remoteUserName: String = "ops",
        override val identityToken: Int = 42,
        override val supportsOutOfBandExec: Boolean = false,
        override val supportsSftpDownload: Boolean = false,
        override val supportsRemoteSshSync: Boolean = false,
        private val execHandler: suspend (command: String) -> Result<String> = {
            Result.failure(UnsupportedOperationException("No fake exec handler configured"))
        }
    ) : SshSessionConnection {
        var appliedIntervalMs: Int = -1
        var appliedCountMax: Int = -1
        val keepAlivePings = AtomicInteger(0)
        var disconnectCount = AtomicInteger(0)

        override fun applyKeepAlive(serverAliveIntervalMs: Int, serverAliveCountMax: Int) {
            appliedIntervalMs = serverAliveIntervalMs
            appliedCountMax = serverAliveCountMax
        }

        override fun sendKeepAliveMsg() {
            keepAlivePings.incrementAndGet()
        }

        override fun disconnect() {
            disconnectCount.incrementAndGet()
            isConnected = false
        }

        override suspend fun execOutOfBand(
            command: String,
            stdinBytes: ByteArray?,
            timeoutMs: Long,
            maxOutputBytes: Int
        ): Result<String> = execHandler(command)
    }

    @Test
    fun `activateConnectedTransport streams startup FIFO and routes PTY resizes without JSch`() {
        val session = ShellSession(initialTitle = "non-jsch", isSandbox = false)
        val fakeConn = FakeSshSessionConnection()
        val fakePty = FakeSshPtyShellChannel()
        val written = ByteArrayOutputStream()

        session.updateState(ConnectionState.CONNECTING)
        session.notifyResize(cols = 90, rows = 30, widthPx = 900, heightPx = 600)
        session.sendText("queued\n")
        session.activateConnectedTransport(
            connection = fakeConn,
            ptyChannel = fakePty,
            outputStream = written,
            startupCommand = "tmux attach",
            micEnvExportCommand = "export MIC=1"
        )

        assertEquals(ConnectionState.CONNECTED, session.state.value)
        assertTrue(session.isRemoteTransportConnected)
        assertNull(session.jschSession)
        assertNull(session.shellChannel)
        assertEquals(fakeConn, session.activeTransportSession)
        assertEquals(fakePty, session.activePtyChannel)

        session.notifyResize(cols = 120, rows = 40, widthPx = 1200, heightPx = 800)

        awaitUntil("Expected initial + follow-up PTY resizes and ordered writes") {
            val bytesText = written.toString(Charsets.UTF_8.name())
            val resizeCount = synchronized(fakePty.resizeEvents) { fakePty.resizeEvents.size }
            resizeCount >= 2 && bytesText.contains("queued\n")
        }

        val payload = written.toString(Charsets.UTF_8.name())
        val micIdx = payload.indexOf("export MIC=1\r")
        val startupIdx = payload.indexOf("tmux attach\r")
        val queuedIdx = payload.indexOf("queued\n")
        assertTrue("Expected mic env before startupCommand in '$payload'", micIdx in 0 until startupIdx)
        assertTrue("Expected startupCommand before queued input in '$payload'", startupIdx in 0 until queuedIdx)

        val lastResize = synchronized(fakePty.resizeEvents) { fakePty.resizeEvents.last() }
        assertEquals(listOf(120, 40, 1200, 800), lastResize)

        // Setting jschSession = null clears activeTransportSession
        session.jschSession = null
        assertNull(session.activeTransportSession)
        assertFalse(session.isRemoteTransportConnected)
    }

    @Test
    fun `keepAlive and wake probe operate over pure-Kotlin SshSessionConnection`() {
        val fakeConn = FakeSshSessionConnection()
        val plan = SshLifecycleKeepAlivePlan(
            shouldRunService = false,
            wakeLockTimeoutMs = 0L,
            serverAliveIntervalMs = 25_000,
            serverAliveCountMax = 3,
            notificationLabel = "test"
        )
        SshSessionManager.applyKeepAliveToConnection(fakeConn, plan)
        assertEquals(25_000, fakeConn.appliedIntervalMs)
        assertEquals(3, fakeConn.appliedCountMax)

        val disconnectLatch = CountDownLatch(1)
        val probeLatch = CountDownLatch(1)
        val profile = HostProfile(alias = "fake", host = "fake.local", port = 2222, username = "ops")
        val session = ShellSession(initialTitle = "fake", isSandbox = false, hostProfile = profile)
        session.attachTransportSession(fakeConn)
        session.updateState(ConnectionState.CONNECTED)
        val fakeContext = object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
        }
        SshSessionManager.keepAliveServiceController = object : KeepAliveServiceController {
            override fun start(context: Context): Boolean = true
            override fun stop(context: Context) = Unit
        }
        SshSessionManager.setSessionsForTest(listOf(session), activeId = session.id)
        SshSessionManager.sessionLinkCheck = { it === fakeConn && it.isConnected }
        SshSessionManager.sessionKeepAliveProber = { conn ->
            conn.sendKeepAliveMsg()
            probeLatch.countDown()
            false
        }
        SshSessionManager.sessionDisconnector = { conn ->
            conn.disconnect()
            disconnectLatch.countDown()
        }
        SshSessionManager.updateBackgroundKeepAlivePolicy(
            policy = SshBackgroundKeepAlivePolicy.POWER_SAVER,
            context = fakeContext
        )

        SshSessionManager.onAppForegroundChanged(fakeContext, inForeground = false)
        awaitUntil("Expected power-saver keepalive config applied") {
            fakeConn.appliedIntervalMs == POWER_SAVER_BG_SERVER_ALIVE_INTERVAL_MS
        }
        SshSessionManager.onAppForegroundChanged(fakeContext, inForeground = true)

        assertTrue("Expected wake probe on FakeSshSessionConnection", probeLatch.await(3, TimeUnit.SECONDS))
        assertTrue("Expected disconnect on failed wake probe", disconnectLatch.await(3, TimeUnit.SECONDS))
        assertEquals(1, fakeConn.keepAlivePings.get())
        assertEquals(1, fakeConn.disconnectCount.get())
        assertFalse(fakeConn.isConnected)
    }

    @Test
    fun `capability flags gate out-of-band exec, SFTP, sync, and BookReaderLoader cleanly`() = runTest {
        val minimalConn = FakeSshSessionConnection(
            supportsOutOfBandExec = false,
            supportsSftpDownload = false,
            supportsRemoteSshSync = false
        )
        val minimalSession = ShellSession(initialTitle = "minimal", isSandbox = false)
        minimalSession.attachTransportSession(minimalConn)
        minimalSession.updateState(ConnectionState.CONNECTED)
        minimalSession.emulator.processText("Local fallback buffer line\r\n")

        assertFalse(minimalSession.canRunOutOfBandExec)
        assertFalse(minimalSession.canRunInteractiveOutOfBandExec)
        assertFalse(minimalSession.canUploadFiles())
        assertFalse(minimalSession.canDownloadRemoteFiles())
        assertFalse(minimalSession.canStageRemoteSshSync)
        minimalSession.interactiveExecOverrideForTest = { _, _, _ ->
            Result.failure(IllegalStateException("unused"))
        }
        assertFalse(minimalSession.canRunOutOfBandExec)
        assertTrue(minimalSession.canRunInteractiveOutOfBandExec)
        minimalSession.interactiveExecOverrideForTest = null

        val minimalHerdr = sampleHerdrBoard(minimalSession, "t1", "", 1_000L)
        assertTrue(minimalHerdr.isFailure)
        assertEquals(
            HerdrBoardErrorKind.SSH_NOT_CONNECTED,
            (minimalHerdr.exceptionOrNull() as? HerdrBoardException)?.kind
        )
        val fakeContext = object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
        }
        val minimalTelemetry = sampleSessionTelemetry(fakeContext, minimalSession, HostTelemetryTracker(), 1_000L)
        assertTrue(minimalTelemetry.isFailure)
        assertTrue(minimalTelemetry.exceptionOrNull() is IllegalStateException)

        val minimalDoc = BookReaderLoader.loadForSession(minimalSession, TerminalPaletteRegistry.EINK_MONOCHROME)
        assertEquals("终端输出提取", minimalDoc.sourceLabel)
        assertTrue(minimalDoc.toPlainText(hideProcess = false).contains("Local fallback buffer line"))

        val execConn = FakeSshSessionConnection(
            supportsOutOfBandExec = true,
            execHandler = { cmd ->
                when {
                    cmd.contains(HERDR_SECTION_LS) -> Result.success(
                        """
                        $HERDR_SECTION_LS
                        {"terminals":[{"address":"t1","name":"fake-agent","state":"live","reported":true}]}
                        $HERDR_SECTION_READ_TARGET
                        t1
                        $HERDR_SECTION_GET
                        {"address":"t1","name":"fake-agent","state":"live","reported":true}
                        $HERDR_SECTION_READ
                        {"text":"Reply from fake non-JSch transport."}
                        """.trimIndent()
                    )
                    cmd.contains("hc ") -> Result.success(
                        """
                        $HERDR_SECTION_GET
                        {"address":"t1","name":"fake-agent","state":"live","reported":true}
                        $HERDR_SECTION_READ
                        {"text":"Reply from fake non-JSch transport."}
                        """.trimIndent()
                    )
                    else -> Result.success("ok:$cmd")
                }
            }
        )
        val capableSession = ShellSession(initialTitle = "capable", isSandbox = false)
        capableSession.attachTransportSession(execConn)
        capableSession.updateState(ConnectionState.CONNECTED)
        capableSession.emulator.processText("\u001b]1337;SetUserVar=herdr_terminal=dDE=\u0007")

        assertTrue(capableSession.canRunOutOfBandExec)
        assertFalse(capableSession.canUploadFiles())
        assertEquals("ok:uname", capableSession.execOutOfBand("uname").getOrNull())
        val herdrSnapshot = sampleHerdrBoard(
            session = capableSession,
            configuredTarget = "t1",
            configuredHint = "",
            monotonicNowMs = 1_000L
        )
        assertTrue("Expected HerdrBoard probe success, got $herdrSnapshot", herdrSnapshot.isSuccess)
        val readerDoc = BookReaderLoader.loadForSession(capableSession, TerminalPaletteRegistry.EINK_MONOCHROME)
        assertEquals("fake-agent", readerDoc.title)
        assertTrue(readerDoc.toPlainText(hideProcess = false).contains("Reply from fake non-JSch transport."))
    }

    @Test
    fun `inMemoryHostCredentialVaultStore syncs profiles and secrets through SshSessionManager`() {
        val initial = HostProfile(id = "h1", alias = "alpha", host = "10.0.0.1", username = "ops")
        val store = InMemoryHostCredentialVaultStore(
            initialProfiles = listOf(initial),
            initialSecrets = mapOf("h1" to HostSecret(password = "pw-1"))
        )
        SshSessionManager.bindCredentialVaultStore(store)

        assertEquals(listOf(initial), SshSessionManager.currentSavedProfiles())
        assertEquals("pw-1", SshSessionManager.currentSavedSecret("h1").password)

        val added = HostProfile(id = "h2", alias = "beta", host = "10.0.0.2", username = "dev")
        assertTrue(store.saveHost(added, HostSecret(password = "pw-2")))
        assertEquals(2, SshSessionManager.currentSavedProfiles().size)
        assertEquals("pw-2", SshSessionManager.currentSavedSecret("h2").password)

        store.deleteHost("h1")
        assertEquals(listOf(added), SshSessionManager.currentSavedProfiles())
        assertEquals("", SshSessionManager.currentSavedSecret("h1").password)
        assertNull(store.getSecret("h1"))
    }

    private fun awaitUntil(message: String, timeoutMs: Long = 2_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(10L)
        }
        assertTrue(message, condition())
    }
}
