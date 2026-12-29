/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import android.content.Context
import android.content.ContextWrapper
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.KeyPair
import com.jcraft.jsch.Logger
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.net.ConnectException
import java.net.InetAddress
import java.net.NoRouteToHostException
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SshEndpointFailoverTest {

    private class FakeAppContext : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this
    }

    private class RecordingKeepAliveController : KeepAliveServiceController {
        val events = mutableListOf<String>()

        override fun start(context: Context): Boolean {
            synchronized(events) { events.add("start") }
            return true
        }

        override fun stop(context: Context) {
            synchronized(events) { events.add("stop") }
        }
    }

    private val json = Json { ignoreUnknownKeys = true }
    private lateinit var keepAliveController: RecordingKeepAliveController

    @Before
    fun setUp() {
        SshSessionManager.resetForTest()
        keepAliveController = RecordingKeepAliveController()
        SshSessionManager.keepAliveServiceController = keepAliveController
    }

    @After
    fun tearDown() {
        SshSessionManager.resetForTest()
    }

    @Test
    fun `legacy HostProfile json without fallbackHosts deserializes with empty list`() {
        val legacyJson = """
            [
              {
                "id": "legacy-1",
                "alias": "Home-Box",
                "host": "192.168.1.50",
                "port": 22,
                "username": "alice",
                "authMethod": "PRIVATE_KEY",
                "startupCommand": "tmux attach"
              }
            ]
        """.trimIndent()

        val decoded = json.decodeFromString<List<HostProfile>>(legacyJson)
        assertEquals(1, decoded.size)
        val profile = decoded.first()
        assertEquals("legacy-1", profile.id)
        assertEquals("Home-Box", profile.alias)
        assertEquals("192.168.1.50", profile.host)
        assertEquals(22, profile.port)
        assertEquals("alice", profile.username)
        assertEquals(AuthMethod.PRIVATE_KEY, profile.authMethod)
        assertEquals("tmux attach", profile.startupCommand)
        assertEquals(emptyList<String>(), profile.fallbackHosts)
        assertEquals("Home-Box", profile.displayTitle)
    }

    @Test
    fun `HostProfile fallbackHosts round-trips through json preserving order`() {
        val original = HostProfile(
            id = "multi-net-1",
            alias = "",
            host = "192.168.1.50",
            port = 22,
            username = "dev",
            fallbackHosts = listOf("100.64.0.12", "home.example.com:2222", "[2001:db8::1]:2200")
        )
        val encoded = json.encodeToString(listOf(original))
        val decoded = json.decodeFromString<List<HostProfile>>(encoded).single()
        assertEquals(original.fallbackHosts, decoded.fallbackHosts)
        assertEquals("dev@192.168.1.50", decoded.displayTitle)
    }

    @Test
    fun `parseEndpointSpec handles ipv4 domain host-port bracketed ipv6 and bare ipv6`() {
        val ipv4 = parseEndpointSpec(" 100.64.0.12 ") as EndpointParseResult.Valid
        assertEquals("100.64.0.12", ipv4.host)
        assertNull(ipv4.explicitPort)
        assertEquals("100.64.0.12", ipv4.normalizedSpec())

        val hostPort = parseEndpointSpec("home.example.com:2222") as EndpointParseResult.Valid
        assertEquals("home.example.com", hostPort.host)
        assertEquals(2222, hostPort.explicitPort)
        assertEquals("home.example.com:2222", hostPort.normalizedSpec())

        val ipv6WithPort = parseEndpointSpec("[2001:db8::1]:2200") as EndpointParseResult.Valid
        assertEquals("2001:db8::1", ipv6WithPort.host)
        assertEquals(2200, ipv6WithPort.explicitPort)
        assertEquals("[2001:db8::1]:2200", ipv6WithPort.normalizedSpec())

        val ipv6BracketOnly = parseEndpointSpec("[::1]") as EndpointParseResult.Valid
        assertEquals("::1", ipv6BracketOnly.host)
        assertNull(ipv6BracketOnly.explicitPort)
        assertEquals("::1", ipv6BracketOnly.normalizedSpec())

        val bareIpv6 = parseEndpointSpec("2001:db8::1") as EndpointParseResult.Valid
        assertEquals("2001:db8::1", bareIpv6.host)
        assertNull(bareIpv6.explicitPort)

        val bareLoopbackV6 = parseEndpointSpec("::1") as EndpointParseResult.Valid
        assertEquals("::1", bareLoopbackV6.host)
        assertNull(bareLoopbackV6.explicitPort)

        val scopedIpv6 = parseEndpointSpec("fe80::1%eth0") as EndpointParseResult.Valid
        assertEquals("fe80::1%eth0", scopedIpv6.host)
        assertNull(scopedIpv6.explicitPort)
    }

    @Test
    fun `parseEndpointSpec and validatePrimaryPort reject invalid ports and malformed specs`() {
        assertEquals(22, validatePrimaryPort(""))
        assertEquals(2222, validatePrimaryPort("2222"))
        assertNull(validatePrimaryPort("0"))
        assertNull(validatePrimaryPort("65536"))
        assertNull(validatePrimaryPort("abc"))

        val invalidInputs = listOf(
            "",
            "   ",
            ":2222",
            "example.com:",
            "example.com:0",
            "example.com:65536",
            "example.com:abc",
            "example.com:-1",
            "[2001:db8::1]:0",
            "[2001:db8::1]:70000",
            "[]",
            "[::1",
            "::1]",
            "[not-ipv6]:22",
            "user@100.64.0.12",
            "host name",
            "https://example.com"
        )
        for (bad in invalidInputs) {
            assertTrue("Expected '$bad' to be invalid", parseEndpointSpec(bad) is EndpointParseResult.Invalid)
        }
    }

    @Test
    fun `resolveEndpointCandidates inherits primary port preserves order and deduplicates`() {
        val profile = HostProfile(
            alias = "Workstation",
            host = "DevBox.Local",
            port = 2200,
            username = "dev",
            fallbackHosts = listOf(
                "",
                "devbox.local",
                "192.168.1.50",
                "192.168.1.50:2200",
                "192.168.1.50:22",
                "[2001:db8::1]:2222",
                "2001:db8::1",
                "[2001:db8::1]",
                "invalid:99999",
                "devbox.ts.net"
            )
        )

        val candidates = resolveEndpointCandidates(profile)
        assertEquals(
            listOf(
                HostEndpoint("DevBox.Local", 2200, isPrimary = true),
                HostEndpoint("192.168.1.50", 2200, isPrimary = false),
                HostEndpoint("192.168.1.50", 22, isPrimary = false),
                HostEndpoint("2001:db8::1", 2222, isPrimary = false),
                HostEndpoint("2001:db8::1", 2200, isPrimary = false),
                HostEndpoint("devbox.ts.net", 2200, isPrimary = false)
            ),
            candidates
        )
    }

    @Test
    fun `selectEndpoint skips closed primary hits reachable fallback1 and never touches fallback2`() {
        val closedPort = allocateUnusedPort()
        val fallback1Accepted = AtomicInteger(0)
        val fallback2Accepted = AtomicInteger(0)

        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { fallback1Sock ->
            ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { fallback2Sock ->
                val accept1Thread = startSingleAcceptCounter(fallback1Sock, fallback1Accepted)
                val accept2Thread = startSingleAcceptCounter(fallback2Sock, fallback2Accepted)

                val profile = HostProfile(
                    alias = "Node",
                    host = "127.0.0.1",
                    port = closedPort,
                    username = "dev",
                    fallbackHosts = listOf(
                        "127.0.0.1:${fallback1Sock.localPort}",
                        "127.0.0.1:${fallback2Sock.localPort}"
                    )
                )
                val candidates = resolveEndpointCandidates(profile)
                val probed = mutableListOf<HostEndpoint>()

                val selection = selectEndpoint(
                    candidates = candidates,
                    probe = { endpoint ->
                        probed.add(endpoint)
                        probeTcpEndpoint(endpoint, SocketConnectConfig(timeoutMs = 1_500))
                    }
                )

                assertTrue(selection is EndpointSelectionResult.Selected)
                val selected = selection as EndpointSelectionResult.Selected
                assertEquals(fallback1Sock.localPort, selected.endpoint.port)
                assertFalse(selected.endpoint.isPrimary)
                assertEquals(1, selected.attempts.size)
                assertEquals(closedPort, selected.attempts.single().endpoint.port)
                assertEquals(
                    listOf(candidates[0], candidates[1]),
                    probed
                )

                accept1Thread.join(1_000L)
                fallback2Sock.close()
                accept2Thread.join(500L)
                assertEquals(1, fallback1Accepted.get())
                assertEquals(0, fallback2Accepted.get())
            }
        }
    }

    @Test
    fun `selectEndpoint uses reachable primary directly without probing fallbacks`() {
        val primaryAccepted = AtomicInteger(0)
        val fallbackAccepted = AtomicInteger(0)

        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { primarySock ->
            ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { fallbackSock ->
                val primaryAccept = startSingleAcceptCounter(primarySock, primaryAccepted)
                val fallbackAccept = startSingleAcceptCounter(fallbackSock, fallbackAccepted)

                val profile = HostProfile(
                    alias = "Node",
                    host = "127.0.0.1",
                    port = primarySock.localPort,
                    username = "dev",
                    fallbackHosts = listOf("127.0.0.1:${fallbackSock.localPort}")
                )
                val candidates = resolveEndpointCandidates(profile)
                val probed = mutableListOf<HostEndpoint>()

                val selection = selectEndpoint(
                    candidates = candidates,
                    probe = { endpoint ->
                        probed.add(endpoint)
                        probeTcpEndpoint(endpoint, SocketConnectConfig(timeoutMs = 1_500))
                    }
                )

                assertTrue(selection is EndpointSelectionResult.Selected)
                val selected = selection as EndpointSelectionResult.Selected
                assertEquals(primarySock.localPort, selected.endpoint.port)
                assertTrue(selected.endpoint.isPrimary)
                assertTrue(selected.attempts.isEmpty())
                assertEquals(listOf(candidates[0]), probed)

                primaryAccept.join(1_000L)
                fallbackSock.close()
                fallbackAccept.join(500L)
                assertEquals(1, primaryAccepted.get())
                assertEquals(0, fallbackAccepted.get())
            }
        }
    }

    @Test
    fun `connectEndpointWithFailover never retries fallbacks on auth or host-key failure`() {
        val candidates = listOf(
            HostEndpoint("192.168.1.50", 22, isPrimary = true),
            HostEndpoint("100.64.0.12", 2222, isPrimary = false),
            HostEndpoint("backup.example.com", 22, isPrimary = false)
        )

        val authAttemptedEndpoints = mutableListOf<HostEndpoint>()
        val authResult = connectEndpointWithFailover(
            candidates = candidates,
            hooks = FailoverHooks(
                probe = { EndpointProbeResult.Reachable },
                connectSingle = { ep ->
                    authAttemptedEndpoints.add(ep)
                    val err = JSchException("Auth fail")
                    SingleEndpointConnectOutcome.NonRetryableFailure(
                        err,
                        classifySshConnectFailure(err, isAborted = false, authAttempted = true)
                    )
                }
            )
        )
        assertTrue(authResult is FailoverConnectResult.NonRetryableFailure)
        assertEquals(SshFailureKind.AUTH_FAILURE, (authResult as FailoverConnectResult.NonRetryableFailure).kind)
        assertEquals(listOf(candidates[0]), authAttemptedEndpoints)

        val hostKeyAttemptedEndpoints = mutableListOf<HostEndpoint>()
        val hostKeyResult = connectEndpointWithFailover(
            candidates = candidates,
            hooks = FailoverHooks(
                probe = { EndpointProbeResult.Reachable },
                connectSingle = { ep ->
                    hostKeyAttemptedEndpoints.add(ep)
                    val err = JSchException("HostKey has been changed: 192.168.1.50")
                    SingleEndpointConnectOutcome.NonRetryableFailure(
                        err,
                        classifySshConnectFailure(err, isAborted = false)
                    )
                }
            )
        )
        assertTrue(hostKeyResult is FailoverConnectResult.NonRetryableFailure)
        assertEquals(
            SshFailureKind.HOST_KEY_FAILURE,
            (hostKeyResult as FailoverConnectResult.NonRetryableFailure).kind
        )
        assertEquals(listOf(candidates[0]), hostKeyAttemptedEndpoints)
    }

    @Test
    fun `connectEndpointWithFailover falls forward on pre-auth network errors after probe succeeds`() {
        val candidates = listOf(
            HostEndpoint("192.168.1.50", 22, isPrimary = true),
            HostEndpoint("100.64.0.12", 2222, isPrimary = false),
            HostEndpoint("unused.example.com", 22, isPrimary = false)
        )

        val attempts = mutableListOf<HostEndpoint>()
        val result = connectEndpointWithFailover(
            candidates = candidates,
            hooks = FailoverHooks(
                probe = { EndpointProbeResult.Reachable },
                connectSingle = { ep ->
                    attempts.add(ep)
                    if (ep.isPrimary) {
                        val netErr = JSchException(
                            "timeout: socket is not established",
                            SocketTimeoutException("connect timed out")
                        )
                        SingleEndpointConnectOutcome.NetworkUnreachable(
                            summarizeEndpointError(netErr),
                            netErr
                        )
                    } else {
                        SingleEndpointConnectOutcome.Connected("session-ok", ep)
                    }
                }
            )
        )

        assertTrue(result is FailoverConnectResult.Connected)
        val connected = result as FailoverConnectResult.Connected
        assertEquals(candidates[1], connected.endpoint)
        assertEquals(listOf(candidates[0], candidates[1]), attempts)
        assertEquals(1, connected.skippedAttempts.size)
    }

    @Test
    fun `classifySshConnectFailure protects auth and host-key while allowing pre-auth network failover`() {
        assertEquals(SshFailureKind.AUTH_FAILURE, classifySshConnectFailure(JSchException("Auth fail"), false))
        assertEquals(
            SshFailureKind.AUTH_FAILURE,
            classifySshConnectFailure(JSchException("Auth cancel"), false)
        )
        assertEquals(
            SshFailureKind.AUTH_FAILURE,
            classifySshConnectFailure(JSchException("USERAUTH fail"), false)
        )
        assertEquals(
            SshFailureKind.HOST_KEY_FAILURE,
            classifySshConnectFailure(JSchException("HostKey has been changed"), false)
        )
        assertEquals(
            SshFailureKind.HOST_KEY_FAILURE,
            classifySshConnectFailure(JSchException("UnknownHostKey: 10.0.0.1"), false)
        )
        assertEquals(
            SshFailureKind.HOST_KEY_FAILURE,
            classifySshConnectFailure(JSchException("WARNING: REMOTE HOST IDENTIFICATION HAS CHANGED!"), false)
        )
        assertEquals(
            SshFailureKind.HOST_KEY_FAILURE,
            classifySshConnectFailure(JSchException("reject HostKey: 10.0.0.1"), false)
        )
        assertEquals(
            SshFailureKind.NETWORK_UNREACHABLE,
            classifySshConnectFailure(JSchException("refused", ConnectException("Connection refused")), false)
        )
        assertEquals(
            SshFailureKind.NETWORK_UNREACHABLE,
            classifySshConnectFailure(JSchException("route", NoRouteToHostException("No route to host")), false)
        )
        assertEquals(
            SshFailureKind.NETWORK_UNREACHABLE,
            classifySshConnectFailure(JSchException("dns", UnknownHostException("bad.invalid")), false)
        )
        assertEquals(
            SshFailureKind.NETWORK_UNREACHABLE,
            classifySshConnectFailure(
                JSchException("eof", EOFException("End of IO Stream")),
                isAborted = false,
                authAttempted = false
            )
        )
        assertEquals(
            SshFailureKind.OTHER_FAILURE,
            classifySshConnectFailure(
                JSchException("eof", EOFException("End of IO Stream")),
                isAborted = false,
                authAttempted = true
            )
        )
        assertEquals(
            SshFailureKind.NETWORK_UNREACHABLE,
            classifySshConnectFailure(
                JSchException("timeout", SocketTimeoutException("Read timed out")),
                isAborted = false,
                authAttempted = false
            )
        )
        assertEquals(
            SshFailureKind.OTHER_FAILURE,
            classifySshConnectFailure(
                JSchException("timeout", SocketTimeoutException("Read timed out")),
                isAborted = false,
                authAttempted = true
            )
        )
        assertEquals(
            SshFailureKind.OTHER_FAILURE,
            classifySshConnectFailure(
                ConnectException("Connection reset during auth"),
                isAborted = false,
                authAttempted = true
            )
        )
        assertEquals(
            SshFailureKind.USER_ABORTED,
            classifySshConnectFailure(SocketException("Socket closed"), isAborted = true)
        )
    }

    @Test
    fun `connectEndpointWithFailover stops without fallback on SocketTimeoutException after auth started`() {
        val candidates = listOf(
            HostEndpoint("192.168.1.50", 22, isPrimary = true),
            HostEndpoint("100.64.0.12", 2222, isPrimary = false)
        )
        val probed = mutableListOf<HostEndpoint>()
        val attempted = mutableListOf<HostEndpoint>()

        val result = connectEndpointWithFailover(
            candidates = candidates,
            hooks = FailoverHooks(
                probe = { ep ->
                    probed.add(ep)
                    EndpointProbeResult.Reachable
                },
                connectSingle = { ep ->
                    attempted.add(ep)
                    val err = JSchException("timeout", SocketTimeoutException("Read timed out"))
                    SingleEndpointConnectOutcome.NonRetryableFailure(
                        err,
                        classifySshConnectFailure(err, isAborted = false, authAttempted = true)
                    )
                }
            )
        )

        assertTrue(result is FailoverConnectResult.NonRetryableFailure)
        assertEquals(SshFailureKind.OTHER_FAILURE, (result as FailoverConnectResult.NonRetryableFailure).kind)
        assertEquals(listOf(candidates[0]), probed)
        assertEquals(listOf(candidates[0]), attempted)
    }

    @Test
    fun `probeTcpEndpoint cancels immediately when user aborts during hung DNS or connect`() {
        val session = ShellSession(initialTitle = "Node", isSandbox = false)
        session.updateState(ConnectionState.CONNECTING)
        val dnsEntered = CountDownLatch(1)
        val dnsRelease = CountDownLatch(1)

        val endpoint = HostEndpoint("slow-dns.invalid", 22, isPrimary = true)
        val startNs = System.nanoTime()
        val cancellerThread = Thread {
            dnsEntered.await(1_000L, TimeUnit.MILLISECONDS)
            session.abortConnectingSshSession()
        }
        cancellerThread.start()

        val result = probeTcpEndpoint(
            endpoint = endpoint,
            config = SocketConnectConfig(
                timeoutMs = 5_000,
                isAborted = { session.connectingAbortedByUser },
                registerActiveProbe = session::registerActiveProbe,
                clearActiveProbe = session::clearActiveProbe,
                dnsResolver = {
                    dnsEntered.countDown()
                    try {
                        dnsRelease.await(5_000L, TimeUnit.MILLISECONDS)
                    } catch (_: InterruptedException) {
                        // Cancelled promptly
                    }
                    emptyArray()
                }
            )
        )

        val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs)
        cancellerThread.join(1_000L)
        dnsRelease.countDown()

        assertEquals(EndpointProbeResult.Aborted, result)
        assertTrue("Expected fast abort (<1500ms), took ${elapsedMs}ms", elapsedMs < 1_500L)
    }

    @Test
    fun `connectHost transitions to ERROR and stops keep-alive when all endpoints are unreachable`() {
        SshSessionManager.endpointProbeTimeoutMs = 500
        val closedPort1 = allocateUnusedPort()
        val closedPort2 = allocateUnusedPort()

        val profile = HostProfile(
            id = "fail-all-1",
            alias = "Multi-Fail",
            host = "127.0.0.1",
            port = closedPort1,
            username = "dev",
            fallbackHosts = listOf("127.0.0.1:$closedPort2")
        )

        val session = SshSessionManager.connectHost(FakeAppContext(), profile, HostSecret())
        val deadline = System.currentTimeMillis() + 5_000L
        while (session.state.value == ConnectionState.CONNECTING && System.currentTimeMillis() < deadline) {
            Thread.sleep(20L)
        }

        assertEquals(ConnectionState.ERROR, session.state.value)
        assertEquals("Multi-Fail", session.titleState.value)
        assertNull(session.activeEndpoint.value)
        val banner = session.disconnectBannerMessage.value.orEmpty()
        assertTrue("Expected both failed ports in banner, got: $banner", banner.contains(":$closedPort1"))
        assertTrue("Expected both failed ports in banner, got: $banner", banner.contains(":$closedPort2"))
        val terminalText = session.emulator.activeBuffer.dumpVisibleText()
        assertTrue(
            "Expected aggregated failure log in terminal:\n$terminalText",
            terminalText.contains("All endpoints unreachable")
        )
        assertTrue(
            "KeepAliveService stop should be called on final error",
            keepAliveController.events.lastOrNull() == "stop"
        )
    }

    @Test
    fun `connectHost aborts cleanly on Ctrl-C without retrying fallback endpoints`() {
        val probedEndpoints = mutableListOf<HostEndpoint>()
        val probeBlocked = CountDownLatch(1)
        val releaseProbe = CountDownLatch(1)

        SshSessionManager.endpointProbeRunner = { ep, config ->
            probedEndpoints.add(ep)
            probeBlocked.countDown()
            val deadline = System.currentTimeMillis() + 3_000L
            while (!config.isAborted() && System.currentTimeMillis() < deadline) {
                Thread.sleep(15L)
            }
            releaseProbe.countDown()
            if (config.isAborted()) EndpointProbeResult.Aborted else EndpointProbeResult.Unreachable("timeout")
        }

        val profile = HostProfile(
            id = "ctrl-c-1",
            alias = "Cancel-Test",
            host = "10.0.0.10",
            port = 22,
            username = "dev",
            fallbackHosts = listOf("100.64.0.12:2222", "backup.example.com")
        )

        val session = SshSessionManager.connectHost(FakeAppContext(), profile, HostSecret())
        assertTrue(probeBlocked.await(2_000L, TimeUnit.MILLISECONDS))
        session.sendText("\u0003")

        val deadline = System.currentTimeMillis() + 3_000L
        while (session.state.value == ConnectionState.CONNECTING && System.currentTimeMillis() < deadline) {
            Thread.sleep(15L)
        }

        assertEquals(ConnectionState.DISCONNECTED, session.state.value)
        assertEquals(DisconnectReason.MANUAL_DISCONNECT, session.disconnectReason)
        assertEquals(listOf(HostEndpoint("10.0.0.10", 22, isPrimary = true)), probedEndpoints)
    }

    @Test
    fun `inline ssh and syncHostProfile preserve and update fallbackHosts`() {
        val saved = HostProfile(
            id = "h-inline-1",
            alias = "GPU-Cluster",
            host = "192.168.10.5",
            port = 2222,
            username = "ml",
            authMethod = AuthMethod.PRIVATE_KEY,
            startupCommand = "tmux a",
            fallbackHosts = listOf("100.64.0.8", "gpu.example.com:2200")
        )

        val (matchedPrimary, effectivePrimary) = resolveInlineSshProfile(
            request = SshCliRequest(host = "192.168.10.5", port = 2222, username = "ml"),
            resolvedUser = "ml",
            savedProfiles = listOf(saved)
        )
        assertEquals(saved.id, matchedPrimary?.id)
        assertEquals(saved.fallbackHosts, effectivePrimary.fallbackHosts)

        val (matchedFallback, effectiveFallback) = resolveInlineSshProfile(
            request = SshCliRequest(host = "gpu.example.com", port = 2200, username = "ml"),
            resolvedUser = "ml",
            savedProfiles = listOf(saved)
        )
        assertEquals(saved.id, matchedFallback?.id)
        assertEquals("GPU-Cluster", effectiveFallback.alias)
        assertEquals(AuthMethod.PRIVATE_KEY, effectiveFallback.authMethod)

        val session = ShellSession(initialTitle = saved.displayTitle, isSandbox = false, hostProfile = saved)
        val updated = saved.copy(
            alias = "GPU-Renamed",
            fallbackHosts = listOf("gpu.example.com:2200", "100.64.0.8")
        )
        assertTrue(session.syncHostProfile(updated))
        assertEquals(listOf("gpu.example.com:2200", "100.64.0.8"), session.hostProfile?.fallbackHosts)
        assertEquals("GPU-Renamed", session.titleState.value)
    }

    @Test
    fun `UI list helpers reorder deduplicate and normalize fallback host entries`() {
        val initial = listOf("100.64.0.12", "home.example.com:2222", "10.0.0.2")
        val movedUp = moveFallbackHost(initial, index = 2, delta = -1)
        assertEquals(listOf("100.64.0.12", "10.0.0.2", "home.example.com:2222"), movedUp)
        val movedDown = moveFallbackHost(movedUp, index = 0, delta = 1)
        assertEquals(listOf("10.0.0.2", "100.64.0.12", "home.example.com:2222"), movedDown)
        assertEquals(movedDown, moveFallbackHost(movedDown, index = 0, delta = -1))

        assertTrue(
            isDuplicateFallbackEntry(
                rawEntry = "192.168.1.50:22",
                primaryHost = "192.168.1.50",
                primaryPort = 22,
                previousEntries = emptyList()
            )
        )
        assertTrue(
            isDuplicateFallbackEntry(
                rawEntry = "[2001:db8::1]",
                primaryHost = "192.168.1.50",
                primaryPort = 22,
                previousEntries = listOf("2001:db8::1")
            )
        )
        assertFalse(
            isDuplicateFallbackEntry(
                rawEntry = "192.168.1.50:2222",
                primaryHost = "192.168.1.50",
                primaryPort = 22,
                previousEntries = emptyList()
            )
        )

        assertEquals(
            listOf("100.64.0.12", "home.example.com:2222", "[2001:db8::1]:2200", "2001:db8::2"),
            normalizeSavedFallbackHosts(
                listOf(" 100.64.0.12 ", " home.example.com:2222", "[2001:db8::1]:2200", "[2001:db8::2]")
            )
        )
    }

    @Test
    fun `abortConnectingSshSession immediately closes registered probe Socket`() {
        val session = ShellSession(initialTitle = "Node", isSandbox = false)
        session.updateState(ConnectionState.CONNECTING)
        val probeSocket = Socket()
        val cancellerInvoked = AtomicBoolean(false)

        session.registerActiveProbe(probeSocket) { cancellerInvoked.set(true) }
        assertFalse(probeSocket.isClosed)

        session.abortConnectingSshSession()

        assertTrue(session.connectingAbortedByUser)
        assertTrue("Active probe socket should be closed immediately on abort", probeSocket.isClosed)
        assertTrue("Active probe canceller should run on abort", cancellerInvoked.get())

        val lateSocket = Socket()
        session.registerActiveProbe(lateSocket, null)
        assertTrue("Late-registered probe socket after abort must close immediately", lateSocket.isClosed)
    }

    @Test
    fun `reconnectSession uses live-synced fallbackHosts on wake auto-reconnect`() {
        val initialProfile = HostProfile(
            id = "wake-multi-1",
            alias = "Field-Box",
            host = "192.168.1.50",
            port = 22,
            username = "dev",
            fallbackHosts = listOf("100.64.0.12")
        )
        val session = ShellSession(
            initialTitle = initialProfile.displayTitle,
            isSandbox = false,
            hostProfile = initialProfile
        )
        session.setDisconnectBannerState(DisconnectReason.ABNORMAL_DROP, "连接意外断开")
        session.updateState(ConnectionState.ERROR)
        SshSessionManager.setSessionsForTest(listOf(session))

        val updatedProfile = initialProfile.copy(
            fallbackHosts = listOf("100.64.0.12", "field.example.com:2222")
        )
        SshSessionManager.syncUpdatedProfile(updatedProfile)

        val reconnectedWithFallbacks = mutableListOf<List<HostEndpoint>>()
        val done = CountDownLatch(1)
        SshSessionManager.wakeReconnectRetryAttempts = 0
        SshSessionManager.sshStreamExecutor = SshStreamExecutor { request ->
            reconnectedWithFallbacks.add(resolveEndpointCandidates(request.profile))
            done.countDown()
            SshDisconnectOutcome(
                reason = DisconnectReason.ABNORMAL_DROP,
                targetState = ConnectionState.ERROR,
                shouldAutoCloseTab = false,
                bannerMessage = "All endpoints unreachable"
            )
        }

        assertTrue(SshSessionManager.reconnectSession(FakeAppContext(), session.id, isAutoWake = true))
        assertTrue(done.await(2_000L, TimeUnit.MILLISECONDS))
        val finishDeadline = System.currentTimeMillis() + 2_000L
        while (session.readerJob?.isActive == true && System.currentTimeMillis() < finishDeadline) {
            Thread.sleep(10L)
        }

        assertEquals(
            listOf(
                listOf(
                    HostEndpoint("192.168.1.50", 22, isPrimary = true),
                    HostEndpoint("100.64.0.12", 22, isPrimary = false),
                    HostEndpoint("field.example.com", 2222, isPrimary = false)
                )
            ),
            reconnectedWithFallbacks
        )
    }

    @Test
    fun `connectJschSessionWithFailover sets activeEndpoint on fallback and preserves titleState`() {
        val closedPort = allocateUnusedPort()
        val fallback1Accepted = AtomicInteger(0)
        val fallback2Accepted = AtomicInteger(0)

        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { fallback1Sock ->
            ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { fallback2Sock ->
                val accept1 = startSingleAcceptCounter(fallback1Sock, fallback1Accepted)
                val accept2 = startSingleAcceptCounter(fallback2Sock, fallback2Accepted)

                val profile = HostProfile(
                    id = "jsch-failover-1",
                    alias = "Lab-Cluster",
                    host = "127.0.0.1",
                    port = closedPort,
                    username = "dev",
                    fallbackHosts = listOf(
                        "127.0.0.1:${fallback1Sock.localPort}",
                        "127.0.0.1:${fallback2Sock.localPort}"
                    )
                )
                val session = ShellSession(
                    initialTitle = profile.displayTitle,
                    isSandbox = false,
                    hostProfile = profile
                )
                session.updateState(ConnectionState.CONNECTING)
                val req = SshConnectionRequest(
                    context = null,
                    sessionObj = session,
                    profile = profile,
                    secret = HostSecret(),
                    mode = SshConnectMode.INITIAL
                )

                val connectedJsch = connectJschSessionWithFailover(
                    request = req,
                    keepAlivePlan = SshSessionManager.currentKeepAlivePlan(),
                    probeConfig = 1_500 to { ep, cfg -> probeTcpEndpoint(ep, cfg) },
                    endpointConnector = { r, ep, _ ->
                        val jschSess = JSch().getSession(r.profile.username, ep.host, ep.port)
                        SingleEndpointConnectOutcome.Connected(jschSess, ep)
                    }
                )

                assertEquals("127.0.0.1", connectedJsch.host)
                assertEquals(fallback1Sock.localPort, connectedJsch.port)
                assertEquals("127.0.0.1:${fallback1Sock.localPort}", session.activeEndpoint.value)
                assertEquals("Lab-Cluster", session.titleState.value)
                val termOut = session.emulator.activeBuffer.dumpVisibleText()
                assertTrue("Expected fallback switch log in terminal:\n$termOut", termOut.contains("trying fallback"))
                assertTrue(
                    "Expected connected via fallback log in terminal:\n$termOut",
                    termOut.contains("Connected via fallback 127.0.0.1:${fallback1Sock.localPort}")
                )

                accept1.join(1_000L)
                fallback2Sock.close()
                accept2.join(500L)
                assertEquals(1, fallback1Accepted.get())
                assertEquals(0, fallback2Accepted.get())
            }
        }
    }

    @Test
    fun `connectHost stops immediately on auth failure without probing fallback sockets`() {
        val primaryAccepted = AtomicInteger(0)
        val fallbackAccepted = AtomicInteger(0)
        val connectorCalls = mutableListOf<HostEndpoint>()

        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { primarySock ->
            ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { fallbackSock ->
                val acceptPrimary = startSingleAcceptCounter(primarySock, primaryAccepted)
                val acceptFallback = startSingleAcceptCounter(fallbackSock, fallbackAccepted)

                SshSessionManager.endpointProbeTimeoutMs = 1_500
                SshSessionManager.jschEndpointConnector = { _, ep, _ ->
                    connectorCalls.add(ep)
                    val err = JSchException("Auth fail")
                    SingleEndpointConnectOutcome.NonRetryableFailure(
                        err,
                        classifySshConnectFailure(err, isAborted = false, authAttempted = true)
                    )
                }

                val profile = HostProfile(
                    id = "auth-stop-1",
                    alias = "Auth-Guard",
                    host = "127.0.0.1",
                    port = primarySock.localPort,
                    username = "ops",
                    fallbackHosts = listOf("127.0.0.1:${fallbackSock.localPort}")
                )

                val session = SshSessionManager.connectHost(FakeAppContext(), profile, HostSecret())
                val deadline = System.currentTimeMillis() + 3_000L
                while (session.state.value == ConnectionState.CONNECTING && System.currentTimeMillis() < deadline) {
                    Thread.sleep(15L)
                }

                assertEquals(ConnectionState.ERROR, session.state.value)
                assertEquals(1, connectorCalls.size)
                assertEquals(primarySock.localPort, connectorCalls.single().port)
                assertNull(session.activeEndpoint.value)

                acceptPrimary.join(1_000L)
                fallbackSock.close()
                acceptFallback.join(500L)
                assertEquals(1, primaryAccepted.get())
                assertEquals(0, fallbackAccepted.get())
            }
        }
    }

    @Test
    fun `connectJschSessionWithFailover reuses connected probe socket without opening a second connection`() {
        val closedPort = allocateUnusedPort()
        val fallbackAccepted = AtomicInteger(0)

        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { fallbackSock ->
            val acceptThread = Thread {
                runCatching {
                    fallbackSock.accept().use { acceptedSocket ->
                        fallbackAccepted.incrementAndGet()
                        acceptedSocket.getOutputStream().write("HELLO".toByteArray())
                        acceptedSocket.getOutputStream().flush()
                    }
                }
            }.apply {
                isDaemon = true
                start()
            }

            val profile = HostProfile(
                id = "reuse-sock-1",
                alias = "SingleConn-Server",
                host = "127.0.0.1",
                port = closedPort,
                username = "dev",
                fallbackHosts = listOf("127.0.0.1:${fallbackSock.localPort}")
            )
            val session = ShellSession(
                initialTitle = profile.displayTitle,
                isSandbox = false,
                hostProfile = profile
            )
            session.updateState(ConnectionState.CONNECTING)
            val req = SshConnectionRequest(
                context = null,
                sessionObj = session,
                profile = profile,
                secret = HostSecret(),
                mode = SshConnectMode.INITIAL
            )

            var handedOffBanner = ""
            connectJschSessionWithFailover(
                request = req,
                keepAlivePlan = SshSessionManager.currentKeepAlivePlan(),
                probeConfig = 1_500 to { ep, cfg -> probeTcpEndpoint(ep, cfg) },
                endpointConnector = { r, ep, _ ->
                    val factory = CancellableJschSocketFactory(
                        config = SocketConnectConfig(timeoutMs = 1_500),
                        preconnectedSocketProvider = { h, p ->
                            r.preconnectedSocketProvider?.invoke(HostEndpoint(h, p))
                        }
                    )
                    factory.createSocket(ep.host, ep.port).use { reusedSocket ->
                        assertTrue(reusedSocket.isConnected)
                        assertEquals(fallbackSock.localPort, reusedSocket.port)
                        val buf = ByteArray(5)
                        val read = reusedSocket.getInputStream().read(buf)
                        handedOffBanner = String(buf, 0, read.coerceAtLeast(0))
                    }
                    SingleEndpointConnectOutcome.Connected(JSch().getSession("dev", ep.host, ep.port), ep)
                }
            )

            acceptThread.join(1_000L)
            assertEquals("HELLO", handedOffBanner)
            assertEquals(1, fallbackAccepted.get())
        }
    }

    @Test
    fun `publickey and non-interactive auth tracking stops failover without UserInfo prompts`() {
        SshKeyGenerator.ensureCryptoProvider()
        val jsch = JSch()
        val keyPair = KeyPair.genKeyPair(jsch, KeyPair.RSA, 2048)
        val prvOut = ByteArrayOutputStream()
        keyPair.writePrivateKey(prvOut)
        jsch.addIdentity("unencrypted-test", prvOut.toByteArray(), null, null)

        val profile = HostProfile(
            id = "pk-auth-track-1",
            alias = "PK-Node",
            host = "192.168.1.50",
            port = 22,
            username = "ops",
            authMethod = AuthMethod.PRIVATE_KEY,
            fallbackHosts = listOf("100.64.0.12:2222")
        )
        val session = ShellSession(initialTitle = profile.displayTitle, isSandbox = false, hostProfile = profile)
        val userInfo = TerminalJschUserInfo(
            sessionObj = session,
            userAtHost = "ops@192.168.1.50",
            initialPassphrase = "",
            allowInteractivePrompts = false
        )
        val jschSession = jsch.getSession(profile.username, profile.host, profile.port)
        attachJschAuthTrackingHooks(jsch, jschSession) { userInfo.markAuthAttempted() }

        jschSession.logger.log(Logger.INFO, "Connection established")
        jschSession.logger.log(Logger.INFO, "SSH_MSG_NEWKEYS received")
        assertFalse(userInfo.authAttempted)
        assertEquals(
            SshFailureKind.NETWORK_UNREACHABLE,
            classifySshConnectFailure(
                JSchException("kex timeout", SocketTimeoutException("Read timed out")),
                isAborted = false,
                authAttempted = userInfo.authAttempted
            )
        )

        val wrappedRepo = wrapIdentityRepositoryForAuthTracking(jsch.identityRepository) {
            userInfo.markAuthAttempted()
        }
        val wrappedIdentity = wrappedRepo.identities.first()
        val pubBlob = wrappedIdentity.publicKeyBlob
        assertTrue(pubBlob != null && pubBlob.isNotEmpty())
        assertTrue("Public-key blob access must mark authAttempted without prompts", userInfo.authAttempted)

        val loggerAuthUserInfo = TerminalJschUserInfo(
            sessionObj = session,
            userAtHost = "ops@192.168.1.50",
            allowInteractivePrompts = false
        )
        val loggerSession = jsch.getSession(profile.username, profile.host, profile.port)
        attachJschAuthTrackingHooks(jsch, loggerSession) { loggerAuthUserInfo.markAuthAttempted() }
        loggerSession.logger.log(Logger.INFO, "Next authentication method: publickey")
        assertTrue("Userauth logger transition must mark authAttempted", loggerAuthUserInfo.authAttempted)

        val candidates = resolveEndpointCandidates(profile)
        val attempted = mutableListOf<HostEndpoint>()
        val result = connectEndpointWithFailover(
            candidates = candidates,
            hooks = FailoverHooks(
                probe = { EndpointProbeResult.Reachable },
                connectSingle = { ep ->
                    attempted.add(ep)
                    val err = JSchException("read timeout", SocketTimeoutException("Read timed out"))
                    val kind = classifySshConnectFailure(err, isAborted = false, authAttempted = userInfo.authAttempted)
                    SingleEndpointConnectOutcome.NonRetryableFailure(err, kind)
                }
            )
        )
        assertTrue(result is FailoverConnectResult.NonRetryableFailure)
        assertEquals(SshFailureKind.OTHER_FAILURE, (result as FailoverConnectResult.NonRetryableFailure).kind)
        assertEquals(listOf(candidates[0]), attempted)
    }

    private fun allocateUnusedPort(): Int = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }

    private fun startSingleAcceptCounter(server: ServerSocket, counter: AtomicInteger): Thread = Thread {
        runCatching {
            server.accept().use {
                counter.incrementAndGet()
            }
        }
    }.apply {
        isDaemon = true
        start()
    }
}
