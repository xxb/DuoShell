/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import android.content.Context
import android.content.ContextWrapper
import com.jcraft.jsch.JSch
import dev.duoshell.app.ui.resolveConnectionStatusLabel
import dev.duoshell.app.ui.resolveTerminalConnectionBannerSpec
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SshLifecycleAndKeepAliveTest {

    private class FakeAppContext : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this
    }

    private class RecordingKeepAliveController(var startResult: Boolean = true) : KeepAliveServiceController {
        val events = mutableListOf<String>()
        override fun start(context: Context): Boolean {
            synchronized(events) { events.add("start") }
            return startResult
        }

        override fun stop(context: Context) {
            synchronized(events) { events.add("stop") }
        }

        fun snapshot(): List<String> = synchronized(events) { events.toList() }
    }

    private lateinit var fakeContext: FakeAppContext
    private lateinit var keepAliveController: RecordingKeepAliveController

    @Before
    fun setUp() {
        SshSessionManager.resetForTest()
        fakeContext = FakeAppContext()
        keepAliveController = RecordingKeepAliveController()
        SshSessionManager.keepAliveServiceController = keepAliveController
        SshSessionManager.wakeReconnectRetryAttempts = 0
        SshSessionManager.wakeReconnectRetryDelayMs = 0L
    }

    @After
    fun tearDown() {
        SshSessionManager.resetForTest()
    }

    @Test
    fun `classifySshDisconnect prioritizes manual disconnect and transport evidence over Ctrl D heuristic`() {
        // 1. Manual disconnect wins even if exception or recent Ctrl+D was recorded
        val manual = classifySshDisconnect(
            SshDisconnectSnapshot(
                manualDisconnect = true,
                caughtException = SocketException("Socket closed"),
                recentCtrlD = true
            )
        )
        assertEquals(DisconnectReason.MANUAL_DISCONNECT, manual.reason)
        assertEquals(ConnectionState.DISCONNECTED, manual.targetState)
        assertFalse(manual.shouldAutoCloseTab)

        // 2. Transport exception classifies as ABNORMAL_DROP regardless of recent Ctrl+D
        val ioDrop = classifySshDisconnect(
            SshDisconnectSnapshot(
                manualDisconnect = false,
                caughtException = IOException("Connection reset by peer"),
                recentCtrlD = true
            )
        )
        assertEquals(DisconnectReason.ABNORMAL_DROP, ioDrop.reason)
        assertEquals(ConnectionState.ERROR, ioDrop.targetState)
        assertFalse(ioDrop.shouldAutoCloseTab)

        // 3. Loop exit with dead transport (e.g. Ctrl+D in vim followed by silent TCP death) MUST NOT close tab
        val deadTransportAfterCtrlD = classifySshDisconnect(
            SshDisconnectSnapshot(
                manualDisconnect = false,
                caughtException = null,
                channelIsEof = true,
                channelExitStatus = -1,
                sshSessionConnected = false,
                recentCtrlD = true
            )
        )
        assertEquals(DisconnectReason.ABNORMAL_DROP, deadTransportAfterCtrlD.reason)
        assertEquals(ConnectionState.ERROR, deadTransportAfterCtrlD.targetState)
        assertFalse(deadTransportAfterCtrlD.shouldAutoCloseTab)

        // 4. Clean EOF with exitStatus == 0 closes session cleanly
        val cleanZero = classifySshDisconnect(
            SshDisconnectSnapshot(
                manualDisconnect = false,
                caughtException = null,
                channelIsEof = true,
                channelExitStatus = 0,
                sshSessionConnected = true,
                recentCtrlD = false
            )
        )
        assertEquals(DisconnectReason.USER_EOF_EXIT, cleanZero.reason)
        assertEquals(ConnectionState.DISCONNECTED, cleanZero.targetState)
        assertTrue(cleanZero.shouldAutoCloseTab)

        // 5. Clean EOF after recent Ctrl+D even with non-zero $? closes session cleanly
        val ctrlDWithPrevNonZero = classifySshDisconnect(
            SshDisconnectSnapshot(
                manualDisconnect = false,
                caughtException = null,
                channelIsEof = true,
                channelExitStatus = 1,
                sshSessionConnected = true,
                recentCtrlD = true
            )
        )
        assertEquals(DisconnectReason.USER_EOF_EXIT, ctrlDWithPrevNonZero.reason)
        assertTrue(ctrlDWithPrevNonZero.shouldAutoCloseTab)

        // 6. Startup command failure (exitStatus > 0 without recent Ctrl+D) preserves tab in ERROR
        val startupFailure = classifySshDisconnect(
            SshDisconnectSnapshot(
                manualDisconnect = false,
                caughtException = null,
                channelIsEof = true,
                channelExitStatus = 127,
                sshSessionConnected = true,
                recentCtrlD = false
            )
        )
        assertEquals(DisconnectReason.NONE, startupFailure.reason)
        assertEquals(ConnectionState.ERROR, startupFailure.targetState)
        assertFalse(startupFailure.shouldAutoCloseTab)
    }

    @Test
    fun `Ctrl D user eof closes tab switches to sibling session or emits openHostManagerRequests when last`() =
        runBlocking {
            val localTab = ShellSession(initialTitle = LOCAL_SANDBOX_TITLE, isSandbox = true)
            val otherSsh = ShellSession(
                initialTitle = "backup-node",
                isSandbox = false,
                hostProfile = HostProfile(id = "h-other", alias = "backup-node", host = "10.0.0.2", username = "ops")
            ).apply {
                updateState(ConnectionState.CONNECTED)
            }
            SshSessionManager.setSessionsForTest(listOf(localTab, otherSsh), activeId = localTab.id)

            var nowMs = 10_000L
            SshSessionManager.realtimeClockMs = { nowMs }
            val eofSignal = CountDownLatch(1)
            val remotePipe = ByteArrayOutputStream()

            SshSessionManager.sshStreamExecutor = SshStreamExecutor { request ->
                request.sessionObj.remoteOut = remotePipe
                request.sessionObj.updateState(ConnectionState.CONNECTED)
                assertTrue(eofSignal.await(3, TimeUnit.SECONDS))
                classifySshDisconnect(
                    SshDisconnectSnapshot(
                        manualDisconnect = request.sessionObj.manualDisconnectRequested,
                        caughtException = null,
                        channelIsEof = true,
                        channelExitStatus = 0,
                        sshSessionConnected = true,
                        recentCtrlD = request.sessionObj.hasRecentCtrlD(nowMs)
                    )
                )
            }

            // Connect primary SSH tab alongside existing sibling remote tab
            val p1 = HostProfile(id = "h1", alias = "prod-web", host = "10.0.0.1", username = "dev")
            val s1 = SshSessionManager.connectHost(fakeContext, p1, HostSecret())
            awaitCondition { s1.state.value == ConnectionState.CONNECTED }

            // Send Ctrl+D (0x04) and allow remote shell to exit cleanly
            s1.sendBytes(byteArrayOf(CTRL_D_BYTE))
            assertTrue(s1.hasRecentCtrlD(nowMs))
            nowMs += 200L
            eofSignal.countDown()

            awaitCondition { SshSessionManager.sessions.value.none { it.id == s1.id } }
            // Sibling SSH tab remains -> switched away from closed tab, no host manager popup requested
            assertEquals(listOf(localTab.id, otherSsh.id), SshSessionManager.sessions.value.map { it.id })
            assertEquals(otherSsh.id, SshSessionManager.activeSessionId.value)

            // Now remove sibling so only local sandbox + new SSH tab remain, and exit via Ctrl+D again
            SshSessionManager.setSessionsForTest(listOf(localTab), activeId = localTab.id)
            val hostManagerDeferred = async(start = CoroutineStart.UNDISPATCHED) {
                SshSessionManager.openHostManagerRequests.first()
            }
            val eofSignal2 = CountDownLatch(1)
            SshSessionManager.sshStreamExecutor = SshStreamExecutor { request ->
                request.sessionObj.remoteOut = remotePipe
                request.sessionObj.updateState(ConnectionState.CONNECTED)
                assertTrue(eofSignal2.await(3, TimeUnit.SECONDS))
                classifySshDisconnect(
                    SshDisconnectSnapshot(
                        manualDisconnect = request.sessionObj.manualDisconnectRequested,
                        caughtException = null,
                        channelIsEof = true,
                        channelExitStatus = 0,
                        sshSessionConnected = true,
                        recentCtrlD = request.sessionObj.hasRecentCtrlD(nowMs)
                    )
                )
            }

            val p2 = HostProfile(id = "h2", alias = "gpu-node", host = "10.0.0.9", username = "dev")
            val s2 = SshSessionManager.connectHost(fakeContext, p2, HostSecret())
            awaitCondition { s2.state.value == ConnectionState.CONNECTED }
            s2.sendBytes(byteArrayOf(CTRL_D_BYTE))
            eofSignal2.countDown()

            awaitCondition { SshSessionManager.sessions.value.none { it.id == s2.id } }
            assertEquals(listOf(localTab.id), SshSessionManager.sessions.value.map { it.id })
            assertEquals(localTab.id, SshSessionManager.activeSessionId.value)
            assertNotNull(withTimeout(3_000L) { hostManagerDeferred.await() })
        }

    @Test
    fun `startupCommand non zero exit without Ctrl D stays in ERROR without closing or auto reconnecting`() =
        runBlocking {
            val localTab = ShellSession(initialTitle = LOCAL_SANDBOX_TITLE, isSandbox = true)
            SshSessionManager.setSessionsForTest(listOf(localTab), activeId = localTab.id)

            SshSessionManager.sshStreamExecutor = SshStreamExecutor { request ->
                request.sessionObj.updateState(ConnectionState.CONNECTED)
                request.sessionObj.emulator.processText("bash: missing_cmd: command not found\r\n")
                classifySshDisconnect(
                    SshDisconnectSnapshot(
                        manualDisconnect = false,
                        caughtException = null,
                        channelIsEof = true,
                        channelExitStatus = 127,
                        sshSessionConnected = true,
                        recentCtrlD = false
                    )
                )
            }

            val profile = HostProfile(
                id = "h-fail",
                alias = "bad-startup",
                host = "10.0.0.5",
                username = "dev",
                startupCommand = "missing_cmd"
            )
            val session = SshSessionManager.connectHost(fakeContext, profile, HostSecret())
            awaitCondition { session.state.value == ConnectionState.ERROR }

            assertTrue(SshSessionManager.sessions.value.any { it.id == session.id })
            assertEquals(session.id, SshSessionManager.activeSessionId.value)
            assertEquals(DisconnectReason.NONE, session.disconnectReason)
            assertFalse(session.canAutoReconnectOnWake)
            assertTrue(session.emulator.activeBuffer.dumpVisibleText().contains("command not found"))
            assertEquals(0, SshSessionManager.reconnectAbnormalSessionsOnWake(fakeContext))
        }

    @Test
    fun `abnormal drop preserves alt buffer frame and wake reconnect handles dedup manual exclusion and failure fallback`() =
        runBlocking {
            val localTab = ShellSession(initialTitle = LOCAL_SANDBOX_TITLE, isSandbox = true)
            SshSessionManager.setSessionsForTest(listOf(localTab), activeId = localTab.id)

            val dropGate = CountDownLatch(1)
            val reconnectStarted = CountDownLatch(1)
            val reconnectProceed = CountDownLatch(1)
            val attemptCounter = AtomicInteger(0)

            SshSessionManager.sshStreamExecutor = SshStreamExecutor { request ->
                val attempt = attemptCounter.incrementAndGet()
                if (attempt == 1) {
                    request.sessionObj.updateState(ConnectionState.CONNECTED)
                    request.sessionObj.emulator.processText("primary-line\r\n")
                    request.sessionObj.emulator.processText(
                        "\u001B[?1049h\u001B[?1000h\u001B[?1006h\u001B[?2004h\u001B[?25l"
                    )
                    request.sessionObj.emulator.processText("\u001B[1;1HVIM_PRESERVED_FRAME")
                    assertTrue(dropGate.await(3, TimeUnit.SECONDS))
                    classifySshDisconnect(
                        SshDisconnectSnapshot(
                            manualDisconnect = request.sessionObj.manualDisconnectRequested,
                            caughtException = IOException("Network is unreachable")
                        )
                    )
                } else {
                    reconnectStarted.countDown()
                    assertTrue(reconnectProceed.await(3, TimeUnit.SECONDS))
                    classifySshDisconnect(
                        SshDisconnectSnapshot(
                            manualDisconnect = request.sessionObj.manualDisconnectRequested,
                            caughtException = IOException("ETIMEDOUT")
                        )
                    )
                }
            }

            val p1 = HostProfile(id = "h-vim", alias = "vim-host", host = "10.0.0.10", username = "dev")
            val s1 = SshSessionManager.connectHost(fakeContext, p1, HostSecret())
            awaitCondition { s1.state.value == ConnectionState.CONNECTED }
            dropGate.countDown()
            awaitCondition { s1.state.value == ConnectionState.ERROR }

            // Verify alt buffer frame & modes after ABNORMAL_DROP
            assertEquals(DisconnectReason.ABNORMAL_DROP, s1.disconnectReason)
            assertTrue(s1.canAutoReconnectOnWake)
            assertTrue(s1.emulator.isUsingAltBuffer)
            val preservedFrame = s1.emulator.activeBuffer.dumpVisibleText()
            assertTrue(preservedFrame.contains("VIM_PRESERVED_FRAME"))
            assertFalse(preservedFrame.contains("Connection"))
            assertFalse(preservedFrame.contains("ETIMEDOUT"))
            assertFalse(s1.emulator.mouseTrackingMode)
            assertFalse(s1.emulator.sgrMouseMode)
            assertFalse(s1.emulator.bracketedPasteMode)
            assertTrue(s1.emulator.cursorVisible)

            // Also create a manually disconnected session that MUST NEVER auto-reconnect on wake
            val manualSession = ShellSession(
                initialTitle = "manual-host",
                isSandbox = false,
                hostProfile = HostProfile(id = "h-man", alias = "manual-host", host = "10.0.0.20", username = "dev")
            )
            SshSessionManager.setSessionsForTest(listOf(localTab, s1, manualSession), activeId = s1.id)
            SshSessionManager.disconnectAllRemote(fakeContext)
            // Restore s1 to abnormal drop (disconnectAllRemote marked both manual; re-simulate s1 as ABNORMAL_DROP)
            s1.resetDisconnectTrackingForConnect(clearDisconnectReason = false)
            s1.setDisconnectBannerState(DisconnectReason.ABNORMAL_DROP, "连接异常中断", dismissed = false)
            s1.updateState(ConnectionState.ERROR)
            assertEquals(DisconnectReason.MANUAL_DISCONNECT, manualSession.disconnectReason)
            assertFalse(manualSession.canAutoReconnectOnWake)

            // Trigger wake auto-reconnect -> only s1 starts (in-place), manualSession ignored
            val firstWakeCount = SshSessionManager.reconnectAbnormalSessionsOnWake(fakeContext)
            assertEquals(1, firstWakeCount)
            assertTrue(reconnectStarted.await(3, TimeUnit.SECONDS))
            assertEquals(ConnectionState.CONNECTING, s1.state.value)
            assertEquals(ConnectionState.DISCONNECTED, manualSession.state.value)

            // Duplicate wake trigger while reconnect is active MUST be deduplicated
            assertEquals(0, SshSessionManager.reconnectAbnormalSessionsOnWake(fakeContext))
            assertFalse(SshSessionManager.reconnectSession(fakeContext, s1.id, isAutoWake = true))

            // Allow reconnect attempt to fail -> original session & active tab & alt buffer remain 100% intact
            reconnectProceed.countDown()
            awaitCondition { s1.state.value == ConnectionState.ERROR }
            assertEquals(2, attemptCounter.get())
            assertEquals(listOf(localTab.id, s1.id, manualSession.id), SshSessionManager.sessions.value.map { it.id })
            assertEquals(s1.id, SshSessionManager.activeSessionId.value)
            assertTrue(s1.emulator.isUsingAltBuffer)
            assertEquals(preservedFrame, s1.emulator.activeBuffer.dumpVisibleText())
            assertEquals(DisconnectReason.ABNORMAL_DROP, s1.disconnectReason)
            assertTrue(s1.canAutoReconnectOnWake)
        }

    @Test
    fun `non interactive TerminalJschUserInfo never writes auth prompts into preserved screen`() {
        val session = ShellSession(
            initialTitle = "prod",
            isSandbox = false,
            hostProfile = HostProfile(id = "h-auth", alias = "prod", host = "10.0.0.3", username = "ops")
        )
        session.emulator.processText("\u001B[?1049h\u001B[1;1HSAVED_HTOP_SCREEN")
        val frameBefore = session.emulator.activeBuffer.dumpVisibleText()

        val nonInteractiveInfo = TerminalJschUserInfo(
            sessionObj = session,
            userAtHost = "ops@10.0.0.3",
            initialPassword = "",
            initialPassphrase = "",
            allowInteractivePrompts = false
        )

        assertFalse(nonInteractiveInfo.promptPassword("Password:"))
        assertFalse(nonInteractiveInfo.promptPassphrase("Passphrase:"))
        assertNull(
            nonInteractiveInfo.promptKeyboardInteractive(
                destination = null,
                name = null,
                instruction = "Enter OTP",
                prompt = arrayOf("Verification code:"),
                echo = booleanArrayOf(true)
            )
        )
        assertFalse(nonInteractiveInfo.promptYesNo("Accept host key?"))
        nonInteractiveInfo.showMessage("Server banner")

        assertTrue(session.emulator.isUsingAltBuffer)
        assertEquals(frameBefore, session.emulator.activeBuffer.dumpVisibleText())
    }

    @Test
    fun `keepalive policy foreground vs background wake lock and dynamic JSch ServerAliveInterval transitions`() {
        // 1. Policy plan resolution
        val fgPlan = resolveSshLifecycleKeepAlivePlan(
            inForeground = true,
            activeRemoteCount = 2,
            config = SshKeepAliveConfig(SshBackgroundKeepAlivePolicy.LONG_KEEPALIVE, 4 * 60 * 60 * 1000L)
        )
        assertFalse(fgPlan.shouldRunService)
        assertEquals(0L, fgPlan.wakeLockTimeoutMs)
        assertEquals(FOREGROUND_SERVER_ALIVE_INTERVAL_MS, fgPlan.serverAliveIntervalMs)

        val idleBgPlan = resolveSshLifecycleKeepAlivePlan(
            inForeground = false,
            activeRemoteCount = 0,
            config = SshKeepAliveConfig(SshBackgroundKeepAlivePolicy.BALANCED)
        )
        assertFalse(idleBgPlan.shouldRunService)
        assertEquals(0L, idleBgPlan.wakeLockTimeoutMs)

        val balancedBgPlan = resolveSshLifecycleKeepAlivePlan(
            inForeground = false,
            activeRemoteCount = 1,
            config = SshKeepAliveConfig(SshBackgroundKeepAlivePolicy.BALANCED)
        )
        assertTrue(balancedBgPlan.shouldRunService)
        assertTrue(balancedBgPlan.wakeLockTimeoutMs in 1L..BALANCED_BG_WAKE_LOCK_TIMEOUT_MS)
        assertTrue(balancedBgPlan.serverAliveIntervalMs >= 60_000)

        val powerSaverBgPlan = resolveSshLifecycleKeepAlivePlan(
            inForeground = false,
            activeRemoteCount = 1,
            config = SshKeepAliveConfig(SshBackgroundKeepAlivePolicy.POWER_SAVER)
        )
        assertFalse(powerSaverBgPlan.shouldRunService)
        assertEquals(0L, powerSaverBgPlan.wakeLockTimeoutMs)
        assertEquals(0, powerSaverBgPlan.serverAliveIntervalMs)

        val longBgPlan = resolveSshLifecycleKeepAlivePlan(
            inForeground = false,
            activeRemoteCount = 1,
            config = SshKeepAliveConfig(
                policy = SshBackgroundKeepAlivePolicy.LONG_KEEPALIVE,
                longKeepAliveTimeoutMs = longKeepAliveMinutesToTimeoutMs(30)
            )
        )
        assertTrue(longBgPlan.shouldRunService)
        assertEquals(30 * 60 * 1000L, longBgPlan.wakeLockTimeoutMs)
        assertEquals(LONG_KEEPALIVE_BG_SERVER_ALIVE_INTERVAL_MS, longBgPlan.serverAliveIntervalMs)
        assertEquals(DEFAULT_LONG_KEEPALIVE_TIMEOUT_MS, longKeepAliveMinutesToTimeoutMs(0))
        assertEquals(MIN_LONG_KEEPALIVE_TIMEOUT_MS, longKeepAliveMinutesToTimeoutMs(10))
        assertEquals(30 * 60 * 1000L, MIN_LONG_KEEPALIVE_TIMEOUT_MS)

        // 2. Service command directive verification (START_NOT_STICKY guard when idle or disabled)
        assertEquals(
            KeepAliveCommandDirective.DISCONNECT_ALL_AND_STOP,
            resolveKeepAliveCommandDirective(SshKeepAliveService.ACTION_DISCONNECT_ALL, shouldRunService = true)
        )
        assertEquals(
            KeepAliveCommandDirective.STOP_IDLE_OR_POLICY_DISABLED,
            resolveKeepAliveCommandDirective(action = null, shouldRunService = false)
        )
        assertEquals(
            KeepAliveCommandDirective.RUN_FOREGROUND_KEEPALIVE,
            resolveKeepAliveCommandDirective(action = null, shouldRunService = true)
        )

        // 3. Foreground connect does NOT start SshKeepAliveService; backgrounding starts/stops per policy
        val activeRemote = ShellSession(
            initialTitle = "node-1",
            isSandbox = false,
            hostProfile = HostProfile(id = "h-ka", alias = "node-1", host = "10.0.0.30", username = "dev")
        ).apply { updateState(ConnectionState.CONNECTED) }
        SshSessionManager.setSessionsForTest(listOf(activeRemote), activeId = activeRemote.id)

        SshSessionManager.onAppForegroundChanged(fakeContext, inForeground = true)
        assertEquals(listOf("stop"), keepAliveController.snapshot())

        SshSessionManager.onAppForegroundChanged(fakeContext, inForeground = false)
        assertEquals(listOf("stop", "start"), keepAliveController.snapshot())

        SshSessionManager.updateBackgroundKeepAlivePolicy(
            policy = SshBackgroundKeepAlivePolicy.POWER_SAVER,
            context = fakeContext
        )
        assertEquals(listOf("stop", "start", "stop"), keepAliveController.snapshot())

        SshSessionManager.updateBackgroundKeepAlivePolicy(
            policy = SshBackgroundKeepAlivePolicy.LONG_KEEPALIVE,
            longKeepAliveTimeoutMs = 60 * 60 * 1000L,
            context = fakeContext
        )
        assertEquals(listOf("stop", "start", "stop", "start"), keepAliveController.snapshot())

        SshSessionManager.onAppForegroundChanged(fakeContext, inForeground = true)
        assertEquals(listOf("stop", "start", "stop", "start", "stop"), keepAliveController.snapshot())

        // 4. Verify real JSch 0.2.21 Session accepts dynamic runtime ServerAliveInterval transitions
        val jschSession = JSch().getSession("dev", "127.0.0.1", 2222)
        SshSessionManager.applyKeepAliveToSession(jschSession, fgPlan)
        assertEquals(15_000, jschSession.serverAliveInterval)
        assertEquals(4, jschSession.serverAliveCountMax)

        SshSessionManager.applyKeepAliveToSession(jschSession, balancedBgPlan)
        assertEquals(60_000, jschSession.serverAliveInterval)
        assertEquals(4, jschSession.serverAliveCountMax)

        SshSessionManager.applyKeepAliveToSession(jschSession, powerSaverBgPlan)
        assertEquals(0, jschSession.serverAliveInterval)
        assertEquals(1, jschSession.serverAliveCountMax)

        SshSessionManager.applyKeepAliveToSession(jschSession, fgPlan)
        assertEquals(15_000, jschSession.serverAliveInterval)
    }

    @Test
    fun `status pill and overlay banner helpers reflect abnormal drop reconnecting and dismiss state`() {
        assertEquals("CONNECTED", resolveConnectionStatusLabel(ConnectionState.CONNECTED, DisconnectReason.NONE))
        assertEquals("CONNECTING", resolveConnectionStatusLabel(ConnectionState.CONNECTING, DisconnectReason.NONE))
        assertEquals(
            "RECONNECTING",
            resolveConnectionStatusLabel(ConnectionState.CONNECTING, DisconnectReason.ABNORMAL_DROP)
        )
        assertEquals("DROPPED", resolveConnectionStatusLabel(ConnectionState.ERROR, DisconnectReason.ABNORMAL_DROP))
        assertEquals("ERROR", resolveConnectionStatusLabel(ConnectionState.ERROR, DisconnectReason.NONE))
        assertEquals(
            "DISCONNECTED",
            resolveConnectionStatusLabel(ConnectionState.DISCONNECTED, DisconnectReason.MANUAL_DISCONNECT)
        )

        assertNull(
            resolveTerminalConnectionBannerSpec(
                isSandbox = true,
                connectionState = ConnectionState.ERROR,
                disconnectReason = DisconnectReason.ABNORMAL_DROP,
                bannerMessage = "ignored",
                bannerDismissed = false
            )
        )
        assertNull(
            resolveTerminalConnectionBannerSpec(
                isSandbox = false,
                connectionState = ConnectionState.CONNECTED,
                disconnectReason = DisconnectReason.NONE,
                bannerMessage = null,
                bannerDismissed = false
            )
        )
        assertNull(
            resolveTerminalConnectionBannerSpec(
                isSandbox = false,
                connectionState = ConnectionState.ERROR,
                disconnectReason = DisconnectReason.ABNORMAL_DROP,
                bannerMessage = "dropped",
                bannerDismissed = true
            )
        )

        val reconnectingBanner = resolveTerminalConnectionBannerSpec(
            isSandbox = false,
            connectionState = ConnectionState.CONNECTING,
            disconnectReason = DisconnectReason.ABNORMAL_DROP,
            bannerMessage = "正在重连 prod...",
            bannerDismissed = false
        )
        assertNotNull(reconnectingBanner)
        assertTrue(reconnectingBanner!!.isReconnecting)
        assertFalse(reconnectingBanner.showRetry)

        val droppedBanner = resolveTerminalConnectionBannerSpec(
            isSandbox = false,
            connectionState = ConnectionState.ERROR,
            disconnectReason = DisconnectReason.ABNORMAL_DROP,
            bannerMessage = "连接异常中断",
            bannerDismissed = false
        )
        assertNotNull(droppedBanner)
        assertFalse(droppedBanner!!.isReconnecting)
        assertTrue(droppedBanner.showRetry)
    }

    @Test
    fun `wake probe local write success still triggers reconnect on subsequent drop until cleared`() = runBlocking {
        val localTab = ShellSession(initialTitle = LOCAL_SANDBOX_TITLE, isSandbox = true)
        SshSessionManager.setSessionsForTest(listOf(localTab), activeId = localTab.id)

        var nowMs = 50_000L
        SshSessionManager.realtimeClockMs = { nowMs }
        val connectedGate = CountDownLatch(1)
        val delayedDropGate = CountDownLatch(1)
        val reconnectedGate = CountDownLatch(1)
        val probeCalls = AtomicInteger(0)
        val attempts = AtomicInteger(0)
        val dummyJsch = JSch().getSession("dev", "127.0.0.1", 2222)

        SshSessionManager.sessionLinkCheck = { true }
        SshSessionManager.sessionKeepAliveProber = {
            probeCalls.incrementAndGet()
            // Simulates JSch sendKeepAliveMsg() buffering locally without blocking for peer reply
            true
        }
        SshSessionManager.sshStreamExecutor = SshStreamExecutor { request ->
            val attempt = attempts.incrementAndGet()
            request.sessionObj.jschSession = dummyJsch
            request.sessionObj.updateState(ConnectionState.CONNECTED)
            if (attempt == 1) {
                connectedGate.countDown()
                assertTrue(delayedDropGate.await(3, TimeUnit.SECONDS))
                classifySshDisconnect(
                    SshDisconnectSnapshot(
                        manualDisconnect = request.sessionObj.manualDisconnectRequested,
                        caughtException = IOException("Connection timed out after wake probe")
                    )
                )
            } else {
                reconnectedGate.countDown()
                classifySshDisconnect(
                    SshDisconnectSnapshot(
                        manualDisconnect = request.sessionObj.manualDisconnectRequested,
                        caughtException = IOException("ETIMEDOUT")
                    )
                )
            }
        }

        val profile = HostProfile(id = "h-probe", alias = "nat-node", host = "10.0.0.40", username = "dev")
        val session = SshSessionManager.connectHost(fakeContext, profile, HostSecret())
        assertTrue(connectedGate.await(3, TimeUnit.SECONDS))

        // Background in POWER_SAVER (0ms interval), then return to foreground -> probe writes locally
        SshSessionManager.updateBackgroundKeepAlivePolicy(
            policy = SshBackgroundKeepAlivePolicy.POWER_SAVER,
            context = fakeContext
        )
        SshSessionManager.onAppForegroundChanged(fakeContext, inForeground = false)
        SshSessionManager.onAppForegroundChanged(fakeContext, inForeground = true)
        awaitCondition { probeCalls.get() == 1 }
        assertEquals(FOREGROUND_SERVER_ALIVE_INTERVAL_MS, dummyJsch.serverAliveInterval)

        // Now reader observes dead TCP link 500ms after wake -> auto-reconnect MUST trigger
        nowMs += 500L
        delayedDropGate.countDown()
        assertTrue(reconnectedGate.await(3, TimeUnit.SECONDS))
        awaitCondition { session.state.value == ConnectionState.ERROR && session.readerJob?.isActive != true }
        assertEquals(2, attempts.get())

        // Verify live inbound traffic disarms the wake probe window
        session.armWakeProbe(nowMs)
        assertTrue(session.consumeWakeProbeIfActive(nowMs))
        session.armWakeProbe(nowMs)
        session.clearWakeProbe()
        assertFalse(session.consumeWakeProbeIfActive(nowMs))
    }

    @Test
    fun `cancelling wake reconnect during retry delay finalizes state off CONNECTING`() = runBlocking {
        val localTab = ShellSession(initialTitle = LOCAL_SANDBOX_TITLE, isSandbox = true)
        SshSessionManager.setSessionsForTest(listOf(localTab), activeId = localTab.id)
        SshSessionManager.wakeReconnectRetryAttempts = 1
        SshSessionManager.wakeReconnectRetryDelayMs = 5_000L

        val firstAttemptFailed = CountDownLatch(1)
        val attempts = AtomicInteger(0)
        SshSessionManager.sshStreamExecutor = SshStreamExecutor { request ->
            attempts.incrementAndGet()
            val outcome = classifySshDisconnect(
                SshDisconnectSnapshot(
                    manualDisconnect = request.sessionObj.manualDisconnectRequested,
                    caughtException = IOException("Network unreachable")
                )
            )
            firstAttemptFailed.countDown()
            outcome
        }

        val profile = HostProfile(id = "h-cancel", alias = "cancel-node", host = "10.0.0.41", username = "dev")
        val session = ShellSession(initialTitle = profile.displayTitle, isSandbox = false, hostProfile = profile)
        session.setDisconnectBannerState(DisconnectReason.ABNORMAL_DROP, "连接异常中断", dismissed = false)
        session.updateState(ConnectionState.ERROR)
        SshSessionManager.setSessionsForTest(listOf(localTab, session), activeId = session.id)

        assertTrue(SshSessionManager.reconnectSession(fakeContext, session.id, isAutoWake = true))
        assertTrue(firstAttemptFailed.await(3, TimeUnit.SECONDS))
        // Now readerJob is suspended inside delay(5_000L); user presses Ctrl+C to abort connecting
        session.abortConnectingSshSession()
        awaitCondition { session.state.value == ConnectionState.DISCONNECTED && session.readerJob?.isActive != true }

        assertEquals(1, attempts.get())
        assertEquals(DisconnectReason.MANUAL_DISCONNECT, session.disconnectReason)
        assertFalse(session.canAutoReconnectOnWake)
        // Session is no longer stuck in CONNECTING and allows manual retry
        assertTrue(SshSessionManager.reconnectSession(fakeContext, session.id, isAutoWake = false))
        awaitCondition { attempts.get() == 2 && session.state.value == ConnectionState.ERROR }
    }

    @Test
    fun `concurrent automatic Ctrl D tab exits and connectHost serialize session list mutations`() = runBlocking {
        val localTab = ShellSession(initialTitle = LOCAL_SANDBOX_TITLE, isSandbox = true)
        SshSessionManager.setSessionsForTest(listOf(localTab), activeId = localTab.id)

        val releaseBothEof = CountDownLatch(1)
        val bothConnected = CountDownLatch(2)
        SshSessionManager.sshStreamExecutor = SshStreamExecutor { request ->
            request.sessionObj.updateState(ConnectionState.CONNECTED)
            bothConnected.countDown()
            assertTrue(releaseBothEof.await(3, TimeUnit.SECONDS))
            classifySshDisconnect(
                SshDisconnectSnapshot(
                    manualDisconnect = request.sessionObj.manualDisconnectRequested,
                    caughtException = null,
                    channelIsEof = true,
                    channelExitStatus = 0,
                    sshSessionConnected = true,
                    recentCtrlD = true
                )
            )
        }

        val s1 = SshSessionManager.connectHost(
            fakeContext,
            HostProfile(id = "c1", alias = "node-a", host = "10.0.0.51", username = "dev"),
            HostSecret()
        )
        val s2 = SshSessionManager.connectHost(
            fakeContext,
            HostProfile(id = "c2", alias = "node-b", host = "10.0.0.52", username = "dev"),
            HostSecret()
        )
        assertTrue(bothConnected.await(3, TimeUnit.SECONDS))

        // Switch executor before launching s3 concurrently with s1/s2 exiting
        val holdS3 = CountDownLatch(1)
        val s3Connected = CountDownLatch(1)
        SshSessionManager.sshStreamExecutor = SshStreamExecutor { request ->
            request.sessionObj.updateState(ConnectionState.CONNECTED)
            s3Connected.countDown()
            assertTrue(holdS3.await(3, TimeUnit.SECONDS))
            classifySshDisconnect(
                SshDisconnectSnapshot(
                    manualDisconnect = true,
                    caughtException = null
                )
            )
        }

        releaseBothEof.countDown()
        val s3 = SshSessionManager.connectHost(
            fakeContext,
            HostProfile(id = "c3", alias = "node-c", host = "10.0.0.53", username = "dev"),
            HostSecret()
        )
        assertTrue(s3Connected.await(3, TimeUnit.SECONDS))

        awaitCondition {
            val ids = SshSessionManager.sessions.value.map { it.id }
            !ids.contains(s1.id) && !ids.contains(s2.id)
        }
        assertEquals(listOf(localTab.id, s3.id), SshSessionManager.sessions.value.map { it.id })
        holdS3.countDown()
        awaitCondition { s3.state.value == ConnectionState.DISCONNECTED }
    }

    @Test
    fun `keepalive plan reapplies to newly activated session when lifecycle changes during CONNECTING`() = runBlocking {
        val localTab = ShellSession(initialTitle = LOCAL_SANDBOX_TITLE, isSandbox = true)
        SshSessionManager.setSessionsForTest(listOf(localTab), activeId = localTab.id)

        val jschSession = JSch().getSession("dev", "127.0.0.1", 2222)
        val connectingSession = ShellSession(
            initialTitle = "slow-connect",
            isSandbox = false,
            hostProfile = HostProfile(id = "h-conn", alias = "slow-connect", host = "10.0.0.60", username = "dev")
        )
        connectingSession.jschSession = jschSession
        connectingSession.updateState(ConnectionState.CONNECTING)
        SshSessionManager.setSessionsForTest(listOf(localTab, connectingSession), activeId = connectingSession.id)

        // Start with foreground 15s keepalive, then transition to POWER_SAVER in background while CONNECTING
        SshSessionManager.applyKeepAliveToSession(jschSession, SshSessionManager.currentKeepAlivePlan())
        assertEquals(FOREGROUND_SERVER_ALIVE_INTERVAL_MS, jschSession.serverAliveInterval)

        SshSessionManager.sessionLinkCheck = { true }
        SshSessionManager.updateBackgroundKeepAlivePolicy(
            policy = SshBackgroundKeepAlivePolicy.POWER_SAVER,
            context = fakeContext
        )
        SshSessionManager.onAppForegroundChanged(fakeContext, inForeground = false)
        awaitCondition { jschSession.serverAliveInterval == POWER_SAVER_BG_SERVER_ALIVE_INTERVAL_MS }

        // And once channel activates, returning to foreground updates the session back to 15s keepalive
        SshSessionManager.onAppForegroundChanged(fakeContext, inForeground = true)
        awaitCondition { jschSession.serverAliveInterval == FOREGROUND_SERVER_ALIVE_INTERVAL_MS }
    }

    @Test
    fun `multi byte payload containing 0x04 does not arm Ctrl D heuristic and blocked FGS falls back cleanly`() {
        val nowMs = 100_000L
        SshSessionManager.realtimeClockMs = { nowMs }
        val session = ShellSession(
            initialTitle = "node-paste",
            isSandbox = false,
            hostProfile = HostProfile(id = "h-paste", alias = "node-paste", host = "10.0.0.70", username = "dev")
        )
        session.realtimeClockMs = { nowMs }
        session.remoteOut = ByteArrayOutputStream()
        session.updateState(ConnectionState.CONNECTED)

        // Multi-byte paste/blob containing 0x04 must NOT arm Ctrl+D window
        session.sendBytes("hello\u0004world".toByteArray(Charsets.UTF_8))
        assertFalse(session.hasRecentCtrlD(nowMs))

        // Only an explicit single-byte 0x04 arms Ctrl+D exit heuristic
        session.sendBytes(byteArrayOf(CTRL_D_BYTE))
        assertTrue(session.hasRecentCtrlD(nowMs))

        // If FGS start is rejected on Android 12+ (start() returns false), connected sessions arm wake probe
        keepAliveController.startResult = false
        SshSessionManager.setSessionsForTest(listOf(session), activeId = session.id)
        SshSessionManager.onAppForegroundChanged(fakeContext, inForeground = false)
        assertEquals(listOf("start"), keepAliveController.snapshot())
        assertTrue(session.consumeWakeProbeIfActive(nowMs))
    }

    @Test
    fun `wake grace retry skips retry if reconnect had already established CONNECTED channel`() {
        val localTab = ShellSession(initialTitle = LOCAL_SANDBOX_TITLE, isSandbox = true)
        SshSessionManager.wakeReconnectRetryAttempts = 1
        SshSessionManager.wakeReconnectRetryDelayMs = 0L

        val attempts = AtomicInteger(0)
        SshSessionManager.sshStreamExecutor = SshStreamExecutor { request ->
            attempts.incrementAndGet()
            request.sessionObj.updateState(ConnectionState.CONNECTED)
            classifySshDisconnect(
                SshDisconnectSnapshot(
                    manualDisconnect = false,
                    caughtException = IOException("Connection reset later")
                )
            )
        }

        val profile = HostProfile(id = "h-est", alias = "est-node", host = "10.0.0.71", username = "dev")
        val session = ShellSession(initialTitle = profile.displayTitle, isSandbox = false, hostProfile = profile)
        session.setDisconnectBannerState(DisconnectReason.ABNORMAL_DROP, "dropped", dismissed = false)
        session.updateState(ConnectionState.ERROR)
        SshSessionManager.setSessionsForTest(listOf(localTab, session), activeId = session.id)

        assertTrue(SshSessionManager.reconnectSession(fakeContext, session.id, isAutoWake = true))
        awaitCondition { session.state.value == ConnectionState.ERROR && session.readerJob?.isActive != true }
        assertEquals(1, attempts.get())
    }

    @Test
    fun `session established via wake auto reconnect still honors wake probes on subsequent cycles`() {
        val localTab = ShellSession(initialTitle = LOCAL_SANDBOX_TITLE, isSandbox = true)
        var nowMs = 200_000L
        SshSessionManager.realtimeClockMs = { nowMs }
        SshSessionManager.sessionLinkCheck = { true }
        SshSessionManager.sessionKeepAliveProber = { true }

        val firstReconnectConnected = CountDownLatch(1)
        val firstReconnectDropGate = CountDownLatch(1)
        val secondReconnectStarted = CountDownLatch(1)
        val attempts = AtomicInteger(0)
        val dummyJsch = JSch().getSession("dev", "127.0.0.1", 2222)

        SshSessionManager.sshStreamExecutor = SshStreamExecutor { request ->
            val attempt = attempts.incrementAndGet()
            request.sessionObj.jschSession = dummyJsch
            request.sessionObj.updateState(ConnectionState.CONNECTED)
            if (attempt == 1) {
                firstReconnectConnected.countDown()
                assertTrue(firstReconnectDropGate.await(3, TimeUnit.SECONDS))
                classifySshDisconnect(
                    SshDisconnectSnapshot(
                        manualDisconnect = false,
                        caughtException = IOException("Dead NAT after second wake")
                    )
                )
            } else {
                secondReconnectStarted.countDown()
                classifySshDisconnect(
                    SshDisconnectSnapshot(
                        manualDisconnect = false,
                        caughtException = IOException("ETIMEDOUT")
                    )
                )
            }
        }

        val profile = HostProfile(id = "h-cycle2", alias = "cycle2", host = "10.0.0.72", username = "dev")
        val session = ShellSession(initialTitle = profile.displayTitle, isSandbox = false, hostProfile = profile)
        session.setDisconnectBannerState(DisconnectReason.ABNORMAL_DROP, "dropped", dismissed = false)
        session.updateState(ConnectionState.ERROR)
        SshSessionManager.setSessionsForTest(listOf(localTab, session), activeId = session.id)

        // First wake auto-reconnect establishes CONNECTED session
        assertTrue(SshSessionManager.reconnectSession(fakeContext, session.id, isAutoWake = true))
        assertTrue(firstReconnectConnected.await(3, TimeUnit.SECONDS))

        // Second background -> wake cycle arms wake probe, probe buffers locally, then reader drops
        SshSessionManager.onAppForegroundChanged(fakeContext, inForeground = false)
        SshSessionManager.onAppForegroundChanged(fakeContext, inForeground = true)
        awaitCondition { dummyJsch.serverAliveInterval == FOREGROUND_SERVER_ALIVE_INTERVAL_MS }

        nowMs += 300L
        firstReconnectDropGate.countDown()
        assertTrue(secondReconnectStarted.await(3, TimeUnit.SECONDS))
        awaitCondition { session.state.value == ConnectionState.ERROR && session.readerJob?.isActive != true }
        // Attempt 2 ran via wake-probe reconnect and did NOT loop into a 3rd attempt
        assertEquals(2, attempts.get())
    }

    @Test
    fun `wake probe returning false without throwing triggers immediate disconnect and auto reconnect`() {
        val localTab = ShellSession(initialTitle = LOCAL_SANDBOX_TITLE, isSandbox = true)
        SshSessionManager.setSessionsForTest(listOf(localTab), activeId = localTab.id)
        val connectedGate = CountDownLatch(1)
        val disconnectLatch = CountDownLatch(1)
        val reconnectedGate = CountDownLatch(1)
        val attempts = AtomicInteger(0)
        val dummyJsch = JSch().getSession("dev", "127.0.0.1", 2222)

        SshSessionManager.sessionLinkCheck = { true }
        SshSessionManager.sessionKeepAliveProber = { false }
        SshSessionManager.sessionDisconnector = { disconnectLatch.countDown() }
        SshSessionManager.sshStreamExecutor = SshStreamExecutor { request ->
            val attempt = attempts.incrementAndGet()
            request.sessionObj.jschSession = dummyJsch
            request.sessionObj.updateState(ConnectionState.CONNECTED)
            if (attempt == 1) {
                connectedGate.countDown()
                assertTrue(disconnectLatch.await(3, TimeUnit.SECONDS))
                classifySshDisconnect(
                    SshDisconnectSnapshot(
                        manualDisconnect = false,
                        caughtException = IOException("Proactive disconnect on dead probe")
                    )
                )
            } else {
                reconnectedGate.countDown()
                classifySshDisconnect(
                    SshDisconnectSnapshot(
                        manualDisconnect = false,
                        caughtException = IOException("ETIMEDOUT")
                    )
                )
            }
        }

        val profile = HostProfile(id = "h-false-probe", alias = "dead-link", host = "10.0.0.73", username = "dev")
        val session = SshSessionManager.connectHost(fakeContext, profile, HostSecret())
        assertTrue(connectedGate.await(3, TimeUnit.SECONDS))

        SshSessionManager.updateBackgroundKeepAlivePolicy(
            policy = SshBackgroundKeepAlivePolicy.POWER_SAVER,
            context = fakeContext
        )
        SshSessionManager.onAppForegroundChanged(fakeContext, inForeground = false)
        SshSessionManager.onAppForegroundChanged(fakeContext, inForeground = true)

        assertTrue(reconnectedGate.await(3, TimeUnit.SECONDS))
        awaitCondition { session.state.value == ConnectionState.ERROR && session.readerJob?.isActive != true }
        assertEquals(2, attempts.get())
    }

    @Test
    fun `keepalive service declares Android 14 and 15 onTimeout handlers and connectHost catches executor errors`() {
        assertNotNull(SshKeepAliveService::class.java.getMethod("onTimeout", Int::class.javaPrimitiveType))
        assertNotNull(
            SshKeepAliveService::class.java.getMethod(
                "onTimeout",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType
            )
        )

        SshSessionManager.sshStreamExecutor = SshStreamExecutor {
            throw IllegalStateException("Simulated unexpected crypto failure")
        }
        val profile = HostProfile(id = "h-err", alias = "err-host", host = "10.0.0.99", username = "dev")
        val session = SshSessionManager.connectHost(fakeContext, profile, HostSecret())

        awaitCondition { session.state.value == ConnectionState.ERROR && session.readerJob?.isActive != true }
        assertTrue(session.disconnectBannerMessage.value.orEmpty().contains("Simulated unexpected crypto failure"))
    }

    private fun awaitCondition(timeoutMs: Long = 3_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!predicate()) {
            if (System.currentTimeMillis() >= deadline) {
                throw AssertionError("Condition timed out after ${timeoutMs}ms")
            }
            Thread.sleep(15L)
        }
    }
}
