/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import java.io.IOException
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AntigravityMicBridgeTest {

    private class FakePcmCapture(
        private val chunk: ByteArray,
        private val closeLatch: CountDownLatch = CountDownLatch(1)
    ) : PcmAudioCapture {
        val closeCount = AtomicInteger(0)
        private val closed = AtomicBoolean(false)

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (closed.get()) return -1
            val count = minOf(length, chunk.size)
            System.arraycopy(chunk, 0, buffer, offset, count)
            Thread.sleep(5)
            return count
        }

        override fun close() {
            if (closed.compareAndSet(false, true)) {
                closeCount.incrementAndGet()
                closeLatch.countDown()
            }
        }
    }

    private class FakeCaptureFactory(
        var permissionGranted: Boolean = true,
        private val chunk: ByteArray = byteArrayOf(0x11, 0x22, 0x33, 0x44)
    ) : PcmAudioCaptureFactory {
        val openCount = AtomicInteger(0)
        val captures = mutableListOf<FakePcmCapture>()
        var lastCloseLatch = CountDownLatch(1)

        override fun hasPermission(): Boolean = permissionGranted

        override fun open(): PcmAudioCapture {
            openCount.incrementAndGet()
            val latch = CountDownLatch(1)
            lastCloseLatch = latch
            return FakePcmCapture(chunk, latch).also { synchronized(captures) { captures.add(it) } }
        }
    }

    private class RecordingForwarder(var failOnAdd: Boolean = false) : SshReversePortForwarder {
        val added = mutableListOf<Pair<Int, Int>>()
        val removed = mutableListOf<Int>()

        override fun addForwarding(session: Session, remotePort: Int, localPort: Int) {
            if (failOnAdd) throw IOException("tcp forwarding disabled")
            synchronized(added) { added.add(remotePort to localPort) }
        }

        override fun removeForwarding(session: Session, remotePort: Int) {
            synchronized(removed) { removed.add(remotePort) }
        }
    }

    @Before
    fun setUp() {
        AntigravityMicBridge.resetForTest()
    }

    @After
    fun tearDown() {
        AntigravityMicBridge.resetForTest()
    }

    @Test
    fun serverLazilyStreamsRawPcmAndReleasesMicOnClientClose() {
        val sampleChunk = byteArrayOf(0x31, 0x5B, 0x72, 0x16)
        val factory = FakeCaptureFactory(permissionGranted = true, chunk = sampleChunk)
        val server = AntigravityMicServer(captureFactory = factory)
        try {
            val port = server.start()
            assertTrue(port > 0)
            assertEquals(AntigravityMicState.READY, server.state.value)
            assertEquals(0, factory.openCount.get())

            Socket(ANTIGRAVITY_MIC_LOOPBACK_HOST, port).use { client ->
                client.soTimeout = 2_000
                val received = ByteArray(sampleChunk.size)
                var offset = 0
                val input = client.getInputStream()
                while (offset < received.size) {
                    val n = input.read(received, offset, received.size - offset)
                    assertTrue("Unexpected EOF before receiving PCM chunk", n > 0)
                    offset += n
                }
                assertArrayEquals(sampleChunk, received)
                assertEquals(1, factory.openCount.get())
                assertEquals(AntigravityMicState.RECORDING, server.state.value)
            }

            assertTrue(
                "Capture should close promptly when remote client closes socket",
                factory.lastCloseLatch.await(2, TimeUnit.SECONDS)
            )
            waitUntilState(server, AntigravityMicState.READY)
            assertEquals(AntigravityMicState.READY, server.state.value)
        } finally {
            server.stop()
        }
        assertEquals(AntigravityMicState.DISABLED, server.state.value)
    }

    @Test
    fun serverReportsPermissionRequiredWithoutOpeningCapture() {
        val factory = FakeCaptureFactory(permissionGranted = false)
        val permissionCallbackFired = CountDownLatch(1)
        val server = AntigravityMicServer(
            captureFactory = factory,
            onPermissionRequired = { permissionCallbackFired.countDown() }
        )
        try {
            val port = server.start()
            Socket(ANTIGRAVITY_MIC_LOOPBACK_HOST, port).use { client ->
                client.soTimeout = 2_000
                assertEquals(-1, client.getInputStream().read())
            }
            assertTrue(permissionCallbackFired.await(2, TimeUnit.SECONDS))
            assertEquals(0, factory.openCount.get())
            assertEquals(AntigravityMicState.PERMISSION_REQUIRED, server.state.value)

            server.clearPermissionRequired()
            assertEquals(AntigravityMicState.READY, server.state.value)
        } finally {
            server.stop()
        }
    }

    @Test
    fun exportLinePreservesLeadingSpaceAndRespectsGuards() {
        val active = AntigravityMicAttachResult(
            forwarded = true,
            remotePort = 24713,
            autoExportEnv = true
        )
        assertEquals(
            " export ANTIGRAVITY_MIC=127.0.0.1:24713",
            buildAntigravityMicExportLine(active, existingStartupCommand = "")
        )
        assertEquals(
            " export ANTIGRAVITY_MIC=127.0.0.1:24713",
            buildAntigravityMicExportLine(active, existingStartupCommand = "tmux attach")
        )
        assertNull(
            buildAntigravityMicExportLine(
                active,
                existingStartupCommand = "ANTIGRAVITY_MIC=127.0.0.1:9999 agy"
            )
        )
        assertNull(
            buildAntigravityMicExportLine(
                active.copy(autoExportEnv = false),
                existingStartupCommand = ""
            )
        )
        assertNull(
            buildAntigravityMicExportLine(
                active.copy(forwarded = false),
                existingStartupCommand = ""
            )
        )
    }

    @Test
    fun bridgeAttachesForwardAndHandlesFailureGracefully() {
        val factory = FakeCaptureFactory(permissionGranted = true)
        val forwarder = RecordingForwarder(failOnAdd = false)
        AntigravityMicBridge.configureForTest(
            factory = factory,
            forwarder = forwarder,
            newConfig = AntigravityMicConfig(enabled = true, autoExportEnv = true)
        )

        val jschSession = JSch().getSession("alice", "workstation.local", 22)
        val hostKey = buildAntigravityHostKey("Workstation.Local", 22)

        val result = AntigravityMicBridge.attachToSshSession("sess-1", hostKey, jschSession)
        assertTrue(result.forwarded)
        assertEquals(ANTIGRAVITY_MIC_REMOTE_PORT, result.remotePort)
        assertEquals("127.0.0.1:24713", result.envValue)
        assertEquals(1, forwarder.added.size)
        assertEquals(ANTIGRAVITY_MIC_REMOTE_PORT, forwarder.added.first().first)
        assertTrue(forwarder.added.first().second > 0)

        AntigravityMicBridge.updateConfig(AntigravityMicConfig(enabled = false))
        assertEquals(AntigravityMicState.DISABLED, AntigravityMicBridge.state.value)

        val failingForwarder = RecordingForwarder(failOnAdd = true)
        AntigravityMicBridge.configureForTest(
            factory = factory,
            forwarder = failingForwarder,
            newConfig = AntigravityMicConfig(enabled = true, autoExportEnv = true)
        )
        val failedResult = AntigravityMicBridge.attachToSshSession("sess-2", hostKey, jschSession)
        assertFalse(failedResult.forwarded)
        assertNull(buildAntigravityMicExportLine(failedResult, ""))
    }

    @Test
    fun concurrentAttachSharesOneServerAndSeparatesFallbackPorts() {
        val factory = FakeCaptureFactory(permissionGranted = true)
        val forwarder = RecordingForwarder(failOnAdd = false)
        AntigravityMicBridge.configureForTest(
            factory = factory,
            forwarder = forwarder,
            newConfig = AntigravityMicConfig(enabled = true, autoExportEnv = true)
        )

        val s1 = JSch().getSession("alice", "gateway.local", 2201)
        val s2 = JSch().getSession("alice", "gateway.local", 2202)
        val startGate = CountDownLatch(1)
        val doneGate = CountDownLatch(2)
        val results = arrayOfNulls<AntigravityMicAttachResult>(2)

        listOf(Triple(0, "s1", s1), Triple(1, "s2", s2)).forEach { (idx, id, sess) ->
            Thread {
                startGate.await(2, TimeUnit.SECONDS)
                val key = buildAntigravityHostKey(sess.host, sess.port)
                results[idx] = AntigravityMicBridge.attachToSshSession(id, key, sess)
                doneGate.countDown()
            }.start()
        }
        startGate.countDown()
        assertTrue(doneGate.await(3, TimeUnit.SECONDS))
        assertTrue(results[0]?.forwarded == true)
        assertTrue(results[1]?.forwarded == true)
        assertEquals(2, forwarder.added.size)
        assertEquals(
            "Concurrent attaches must bind both tunnels to the exact same local mic server port",
            forwarder.added[0].second,
            forwarder.added[1].second
        )
    }

    @Test
    fun attachCompletedAfterDisableIsRejected() {
        val factory = FakeCaptureFactory(permissionGranted = true)
        val disablingForwarder = object : SshReversePortForwarder {
            val added = mutableListOf<Pair<Int, Int>>()
            override fun addForwarding(session: Session, remotePort: Int, localPort: Int) {
                added.add(remotePort to localPort)
                AntigravityMicBridge.updateConfig(AntigravityMicConfig(enabled = false))
            }

            override fun removeForwarding(session: Session, remotePort: Int) = Unit
        }
        AntigravityMicBridge.configureForTest(
            factory = factory,
            forwarder = disablingForwarder,
            newConfig = AntigravityMicConfig(enabled = true, autoExportEnv = true)
        )

        val session = JSch().getSession("alice", "workstation.local", 22)
        val hostKey = buildAntigravityHostKey("workstation.local", 22)
        val lateResult = AntigravityMicBridge.attachToSshSession("late-1", hostKey, session)
        assertFalse(lateResult.forwarded)
        assertEquals(AntigravityMicState.DISABLED, AntigravityMicBridge.state.value)
    }

    private fun waitUntilState(server: AntigravityMicServer, expected: AntigravityMicState) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
        while (System.nanoTime() < deadline) {
            if (server.state.value == expected) return
            Thread.sleep(10)
        }
    }
}
