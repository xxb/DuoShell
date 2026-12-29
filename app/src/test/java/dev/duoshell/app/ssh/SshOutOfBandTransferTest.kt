/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import android.content.ContextWrapper
import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.ChannelShell
import com.jcraft.jsch.JSch
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SshOutOfBandTransferTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `SessionTransferController rejects invalid download path and triggers partial cleanup`() = runTest {
        val session = ShellSession(initialTitle = "remote", isSandbox = false)
        session.updateState(ConnectionState.CONNECTED)
        val cleaned = AtomicBoolean(false)

        val result = session.downloadRemoteFileStream(
            remotePath = "../etc/passwd",
            openOutputStream = { ByteArrayOutputStream() },
            onCleanupPartialTarget = { cleaned.set(true) }
        )

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is DownloadInvalidPathException)
        assertTrue("Partial target cleanup must run on invalid path", cleaned.get())
    }

    @Test
    fun `SessionTransferController enforces connection state size cap and non-empty PNG for uploads`() = runTest {
        val cacheDir = tempFolder.newFolder("cache")
        val context = object : ContextWrapper(null) {
            override fun getCacheDir(): File = cacheDir
        }

        val disconnected = ShellSession(initialTitle = "remote", isSandbox = false)
        assertFalse(disconnected.canUploadFiles())
        assertFalse(disconnected.canDownloadRemoteFiles())
        assertTrue(
            disconnected.uploadFileStream(
                context = context,
                fileName = "test.bin",
                openInputStream = { ByteArrayInputStream(byteArrayOf(1, 2, 3)) }
            ).isFailure
        )
        assertTrue(disconnected.uploadSketchPng(context, byteArrayOf(1, 2, 3), "note").isFailure)

        val sandbox = ShellSession(initialTitle = "local", isSandbox = true)
        assertTrue(sandbox.canUploadFiles())
        assertFalse(sandbox.canDownloadRemoteFiles())

        val emptyPng = sandbox.uploadSketchPng(context, ByteArray(0), "empty")
        assertTrue(emptyPng.isFailure)
        assertTrue(emptyPng.exceptionOrNull() is IllegalArgumentException)

        val tooLarge = sandbox.uploadFileStream(
            context = context,
            fileName = "huge.bin",
            openInputStream = { ByteArrayInputStream(byteArrayOf(1)) },
            reportedSizeBytes = 1024L,
            options = StreamExecOptions(maxBytes = 512L)
        )
        assertTrue(tooLarge.isFailure)
        assertTrue(tooLarge.exceptionOrNull() is UploadFileTooLargeException)

        val savedSketch = sandbox.uploadSketchPng(context, byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47), "my sketch!")
        assertTrue(savedSketch.isSuccess)
        val sketchFile = File(savedSketch.getOrThrow())
        assertTrue(sketchFile.isFile)
        assertEquals("my_sketch.png", sketchFile.name)
        assertEquals(listOf(sketchFile.absolutePath), sandbox.recentUploadedPaths.value)
    }

    @Test
    fun `SshSyncStagingCoordinator fails cleanly when store is null or session is disconnected`() = runTest {
        val disconnected = ShellSession(initialTitle = "remote", isSandbox = false)
        val noStore = SshSyncStagingCoordinator.prepareSyncForActiveSession(null, disconnected)
        assertTrue(noStore.isFailure)
        assertTrue(noStore.exceptionOrNull()?.message?.contains("vault unavailable") == true)

        val context = ContextWrapper(null)
        val profile = HostProfile(alias = "prod", host = "10.0.0.1", port = 22, username = "ops")
        val noStoreProfile = SshSyncStagingCoordinator.prepareSyncForProfile(
            SshProfileSyncAuthRequest(
                context = context,
                store = null,
                existingConnected = null,
                profile = profile,
                secret = HostSecret(),
                promptCallback = { SshComposeAuthResponse.Cancelled }
            )
        )
        assertTrue(noStoreProfile.isFailure)
        assertTrue(noStoreProfile.exceptionOrNull()?.message?.contains("vault unavailable") == true)
    }

    @Test
    fun `rethrowIfFatal and upload-download paths propagate Error and CancellationException`() = runTest {
        try {
            rethrowIfFatal(AssertionError("boom"))
            fail("Expected AssertionError to propagate")
        } catch (expected: AssertionError) {
            assertEquals("boom", expected.message)
        }
        try {
            rethrowIfFatal(CancellationException("cancelled"))
            fail("Expected CancellationException to propagate")
        } catch (expected: CancellationException) {
            assertEquals("cancelled", expected.message)
        }
        // Non-fatal exceptions must not throw
        rethrowIfFatal(IllegalStateException("non-fatal"))

        val cacheDir = tempFolder.newFolder("fatal-cache")
        val context = object : ContextWrapper(null) {
            override fun getCacheDir(): File = cacheDir
        }
        val sandbox = ShellSession(initialTitle = "local", isSandbox = true)
        try {
            sandbox.uploadFileStream(
                context = context,
                fileName = "close-error.bin",
                openInputStream = {
                    object : InputStream() {
                        private var done = false
                        override fun read(): Int = if (done) {
                            -1
                        } else {
                            done = true
                            'x'.code
                        }
                        override fun close() {
                            throw AssertionError("fatal close error")
                        }
                    }
                }
            )
            fail("Expected AssertionError from InputStream.close() to propagate")
        } catch (expected: AssertionError) {
            assertEquals("fatal close error", expected.message)
        }

        val remote = ShellSession(initialTitle = "remote", isSandbox = false)
        remote.updateState(ConnectionState.CONNECTED)
        remote.sftpDownloadTransportFactoryOverrideForTest = {
            throw AssertionError("fatal factory error")
        }
        try {
            remote.inspectRemoteFileForDownload("/tmp/demo.txt")
            fail("Expected AssertionError from transport factory to propagate")
        } catch (expected: AssertionError) {
            assertEquals("fatal factory error", expected.message)
        }

        val fatalExec = object : ChannelExec() {
            override fun connect(connectTimeout: Int) {
                throw AssertionError("fatal channel error")
            }
        }
        try {
            execOutOfBandOnChannel(fatalExec)
            fail("Expected AssertionError from execOutOfBandOnChannel to propagate")
        } catch (expected: AssertionError) {
            assertEquals("fatal channel error", expected.message)
        }
        try {
            runOutOfBandInteractiveExecOnChannel(fatalExec) { Result.success("ok") }
            fail("Expected AssertionError from runOutOfBandInteractiveExecOnChannel to propagate")
        } catch (expected: AssertionError) {
            assertEquals("fatal channel error", expected.message)
        }
        try {
            streamOutOfBandPtyOnChannel(fatalExec) { _, _ -> }
            fail("Expected AssertionError from streamOutOfBandPtyOnChannel to propagate")
        } catch (expected: AssertionError) {
            assertEquals("fatal channel error", expected.message)
        }
    }

    @Test
    fun `activateConnectedChannel orders startupCommand before queued typeahead and concurrent sendBytes`() {
        val jsch = JSch()
        repeat(25) { iter ->
            val session = ShellSession(initialTitle = "remote-$iter", isSandbox = false)
            session.updateState(ConnectionState.CONNECTING)
            session.sendText("QUEUED\n")

            val captured = ByteArrayOutputStream()
            val liveWritten = CountDownLatch(1)
            val sink = object : OutputStream() {
                override fun write(b: Int) {
                    synchronized(captured) { captured.write(b) }
                }
                override fun write(b: ByteArray, off: Int, len: Int) {
                    synchronized(captured) {
                        captured.write(b, off, len)
                        if (captured.toString(Charsets.UTF_8.name()).contains("LIVE\n")) {
                            liveWritten.countDown()
                        }
                    }
                }
            }

            val startGate = CountDownLatch(1)
            val sender = Thread {
                startGate.await()
                session.sendText("LIVE\n")
            }.apply { start() }

            val jschSession = jsch.getSession("ops", "127.0.0.1", 22)
            val channel = ChannelShell::class.java.getDeclaredConstructor().apply {
                isAccessible = true
            }.newInstance()
            startGate.countDown()
            session.activateConnectedChannel(
                sshSession = jschSession,
                channel = channel,
                outputStream = sink,
                startupCommand = "STARTUP"
            )
            sender.join(2_000L)
            assertTrue("Expected LIVE bytes to flush on iteration $iter", liveWritten.await(2, TimeUnit.SECONDS))

            val transcript = synchronized(captured) { captured.toString(Charsets.UTF_8.name()) }
            assertEquals("STARTUP\rQUEUED\nLIVE\n", transcript)
        }
    }

    @Test
    fun `notifyResize serializes in FIFO order and catches up pre-connect resizes before startupCommand`() {
        val jsch = JSch()
        val session = ShellSession(initialTitle = "resize-order", isSandbox = false)
        val events = mutableListOf<String>()
        val allDone = CountDownLatch(4)

        session.ptySizeApplierForTest = { _, cols, rows, _, _ ->
            synchronized(events) {
                events.add("resize:${cols}x$rows")
            }
            allDone.countDown()
        }

        // Initial connect snapshot recorded at 100x32, then UI resizes to 90x19 before channel activates
        session.recordInitialPtySize(100, 32, 1200, 900)
        session.notifyResize(90, 19, 1080, 640)

        val sink = object : OutputStream() {
            override fun write(b: Int) {
                synchronized(events) { events.add("byte:$b") }
            }
            override fun write(b: ByteArray, off: Int, len: Int) {
                val text = String(b, off, len, Charsets.UTF_8)
                synchronized(events) { events.add("write:$text") }
                allDone.countDown()
            }
        }

        val jschSession = jsch.getSession("ops", "127.0.0.1", 22)
        val channel = ChannelShell::class.java.getDeclaredConstructor().apply {
            isAccessible = true
        }.newInstance()

        session.activateConnectedChannel(
            sshSession = jschSession,
            channel = channel,
            outputStream = sink,
            startupCommand = "hct"
        )
        // Rapid consecutive resizes must preserve FIFO ordering
        session.notifyResize(90, 17, 1080, 580)
        session.notifyResize(90, 19, 1080, 640)

        assertTrue("Expected ordered resize + startup writes", allDone.await(2, TimeUnit.SECONDS))
        val snapshot = synchronized(events) { events.toList() }
        assertEquals(
            listOf("resize:90x19", "write:hct\r", "resize:90x17", "resize:90x19"),
            snapshot
        )
    }

    @Test
    fun `concurrent notifyResize during activateConnectedChannel always ends on latest geometry`() {
        val jsch = JSch()
        repeat(25) { iter ->
            val session = ShellSession(initialTitle = "resize-race-$iter", isSandbox = false)
            val applied = mutableListOf<Pair<Int, Int>>()
            val drained = CountDownLatch(1)
            session.ptySizeApplierForTest = { _, cols, rows, _, _ ->
                synchronized(applied) {
                    applied.add(cols to rows)
                }
            }
            session.recordInitialPtySize(100, 32, 1200, 900)
            session.notifyResize(90, 19, 1080, 640)

            val startGate = CountDownLatch(1)
            val resizer = Thread {
                startGate.await()
                session.notifyResize(92, 21, 1104, 700)
            }.apply { start() }

            val jschSession = jsch.getSession("ops", "127.0.0.1", 22)
            val channel = ChannelShell::class.java.getDeclaredConstructor().apply {
                isAccessible = true
            }.newInstance()
            val sink = object : OutputStream() {
                override fun write(b: Int) = Unit
                override fun write(b: ByteArray, off: Int, len: Int) {
                    if (String(b, off, len, Charsets.UTF_8).contains("DONE")) {
                        drained.countDown()
                    }
                }
            }

            startGate.countDown()
            session.activateConnectedChannel(
                sshSession = jschSession,
                channel = channel,
                outputStream = sink,
                startupCommand = ""
            )
            resizer.join(2_000L)
            session.sendText("DONE")
            assertTrue("Expected ordered writer drain on iteration $iter", drained.await(2, TimeUnit.SECONDS))
            val last = synchronized(applied) { applied.last() }
            assertEquals("Stale activation snapshot must never overwrite 92x21", 92 to 21, last)
        }
    }
}
