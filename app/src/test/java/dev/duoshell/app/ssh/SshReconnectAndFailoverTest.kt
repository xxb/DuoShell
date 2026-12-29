/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SshReconnectAndFailoverTest {

    @Test
    fun `classifySshDisconnect covers manual, exception, unclean EOF, clean exit, Ctrl-D, and non-zero exit`() {
        val manual = classifySshDisconnect(SshDisconnectSnapshot(manualDisconnect = true))
        assertEquals(DisconnectReason.MANUAL_DISCONNECT, manual.reason)
        assertEquals(ConnectionState.DISCONNECTED, manual.targetState)
        assertFalse(manual.shouldAutoCloseTab)

        val err = classifySshDisconnect(
            SshDisconnectSnapshot(manualDisconnect = false, caughtException = IllegalStateException("reset by peer"))
        )
        assertEquals(DisconnectReason.ABNORMAL_DROP, err.reason)
        assertEquals(ConnectionState.ERROR, err.targetState)
        assertTrue(err.bannerMessage.orEmpty().contains("reset by peer"))

        val unclean = classifySshDisconnect(
            SshDisconnectSnapshot(
                manualDisconnect = false,
                channelIsEof = true,
                channelExitStatus = 0,
                sshSessionConnected = false
            )
        )
        assertEquals(DisconnectReason.ABNORMAL_DROP, unclean.reason)
        assertEquals(ConnectionState.ERROR, unclean.targetState)

        val cleanZero = classifySshDisconnect(
            SshDisconnectSnapshot(
                manualDisconnect = false,
                channelIsEof = true,
                channelExitStatus = 0,
                sshSessionConnected = true
            )
        )
        assertEquals(DisconnectReason.USER_EOF_EXIT, cleanZero.reason)
        assertTrue(cleanZero.shouldAutoCloseTab)
        assertNull(cleanZero.bannerMessage)

        val ctrlDNonZero = classifySshDisconnect(
            SshDisconnectSnapshot(
                manualDisconnect = false,
                channelIsEof = true,
                channelExitStatus = 130,
                sshSessionConnected = true,
                recentCtrlD = true
            )
        )
        assertEquals(DisconnectReason.USER_EOF_EXIT, ctrlDNonZero.reason)
        assertTrue(ctrlDNonZero.shouldAutoCloseTab)

        val nonZero = classifySshDisconnect(
            SshDisconnectSnapshot(
                manualDisconnect = false,
                channelIsEof = true,
                channelExitStatus = 42,
                sshSessionConnected = true,
                recentCtrlD = false
            )
        )
        assertEquals(DisconnectReason.NONE, nonZero.reason)
        assertEquals(ConnectionState.ERROR, nonZero.targetState)
        assertFalse(nonZero.shouldAutoCloseTab)
        assertTrue(nonZero.bannerMessage.orEmpty().contains("exit 42"))
    }

    @Test
    fun `executeReconnectWithWakeGrace retries transient abnormal drop and skips retry on auth failure`() = runTest {
        val profile = HostProfile(alias = "prod", host = "10.0.0.1", port = 22, username = "ops")
        val session = ShellSession(initialTitle = "prod", isSandbox = false, hostProfile = profile)

        // Transient network drop succeeds on second try
        val attempts = AtomicInteger(0)
        val transientResult = SshReconnectSupport.executeReconnectWithWakeGrace(
            WakeReconnectGraceParams(
                request = SshConnectionRequest(
                    context = null,
                    sessionObj = session,
                    profile = profile,
                    secret = HostSecret(),
                    mode = SshConnectMode.WAKE_AUTO_RECONNECT
                ),
                executor = SshStreamExecutor {
                    if (attempts.incrementAndGet() == 1) {
                        SshDisconnectOutcome(
                            reason = DisconnectReason.ABNORMAL_DROP,
                            targetState = ConnectionState.ERROR,
                            shouldAutoCloseTab = false,
                            bannerMessage = "连接异常中断 (Network is unreachable)"
                        )
                    } else {
                        SshDisconnectOutcome(
                            reason = DisconnectReason.USER_EOF_EXIT,
                            targetState = ConnectionState.DISCONNECTED,
                            shouldAutoCloseTab = true,
                            bannerMessage = null
                        )
                    }
                },
                retryAttempts = 2,
                retryDelayMs = 0L,
                isAbortedOrRemoved = { false }
            )
        )
        assertEquals(2, attempts.get())
        assertEquals(DisconnectReason.USER_EOF_EXIT, transientResult.reason)

        // Auth failure must NOT retry
        val authAttempts = AtomicInteger(0)
        val authResult = SshReconnectSupport.executeReconnectWithWakeGrace(
            WakeReconnectGraceParams(
                request = SshConnectionRequest(
                    context = null,
                    sessionObj = session,
                    profile = profile,
                    secret = HostSecret(),
                    mode = SshConnectMode.WAKE_AUTO_RECONNECT
                ),
                executor = SshStreamExecutor {
                    authAttempts.incrementAndGet()
                    SshDisconnectOutcome(
                        reason = DisconnectReason.ABNORMAL_DROP,
                        targetState = ConnectionState.ERROR,
                        shouldAutoCloseTab = false,
                        bannerMessage = "连接异常中断 (Auth fail)"
                    )
                },
                retryAttempts = 3,
                retryDelayMs = 0L,
                isAbortedOrRemoved = { false }
            )
        )
        assertEquals(1, authAttempts.get())
        assertEquals(DisconnectReason.ABNORMAL_DROP, authResult.reason)
    }

    @Test
    fun `executeJschStream propagates fatal JVM Error instead of wrapping into ABNORMAL_DROP`() {
        val profile = HostProfile(alias = "prod", host = "10.0.0.1", port = 22, username = "ops")
        val session = ShellSession(initialTitle = "prod", isSandbox = false, hostProfile = profile)
        val request = SshConnectionRequest(
            context = null,
            sessionObj = session,
            profile = profile,
            secret = HostSecret(),
            mode = SshConnectMode.INITIAL
        )

        try {
            SshStreamConnector.executeJschStream(
                request = request,
                keepAlivePlanProvider = {
                    resolveSshLifecycleKeepAlivePlan(
                        inForeground = true,
                        activeRemoteCount = 1,
                        config = SshKeepAliveConfig()
                    )
                },
                realtimeClockMs = { 0L },
                probeConfigProvider = {
                    1_000 to { _, _ -> EndpointProbeResult.Reachable }
                },
                endpointConnectorProvider = {
                    { _, _, _ -> throw AssertionError("fatal connector error") }
                }
            )
            fail("Expected AssertionError to propagate from executeJschStream")
        } catch (expected: AssertionError) {
            assertEquals("fatal connector error", expected.message)
        }
    }
}
