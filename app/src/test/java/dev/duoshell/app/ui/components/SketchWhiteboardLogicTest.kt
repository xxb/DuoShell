/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import com.jcraft.jsch.ChannelExec
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.ssh.buildRemoteSketchUploadCommand
import dev.duoshell.app.ssh.execOutOfBandOnChannel
import dev.duoshell.app.ssh.prependRecentPath
import dev.duoshell.app.ssh.pruneSketchCache
import dev.duoshell.app.ssh.sanitizeSketchFileStem
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SketchWhiteboardLogicTest {

    @Test
    fun sanitizeSketchFileStemEnforcesSafeCharactersAndFallback() {
        val allowedPattern = Regex("^[A-Za-z0-9_-]+$")

        val samples = listOf(
            "sketch_20261115-1600",
            "../../etc/passwd; rm -rf /",
            "  my screenshot (1).png \n\t ",
            "\$(whoami)`id`",
            "",
            "---",
            "..."
        )
        for (raw in samples) {
            val clean = sanitizeSketchFileStem(raw)
            assertTrue("Expected safe stem for '$raw' but got '$clean'", allowedPattern.matches(clean))
            assertFalse("Must not contain path traversal or dots: '$clean'", clean.contains(".."))
            assertFalse("Must not contain slash: '$clean'", clean.contains('/'))
        }

        assertEquals("sketch_20261115-1600", sanitizeSketchFileStem("sketch_20261115-1600"))
        assertEquals("sketch", sanitizeSketchFileStem(""))
        assertEquals("sketch", sanitizeSketchFileStem("///..."))

        val veryLong = "a".repeat(120)
        val truncated = sanitizeSketchFileStem(veryLong)
        assertTrue(truncated.length in 1..64)
        assertTrue(allowedPattern.matches(truncated))
    }

    @Test
    fun pruneSketchCacheRetainsNewestUpToLimitAndPreservesKeepFile() {
        val tempDir = Files.createTempDirectory("sketch_cache_test").toFile()
        try {
            val files = (1..25).map { idx ->
                val f = File(tempDir, "sketch_${idx.toString().padStart(2, '0')}.png")
                f.writeBytes(byteArrayOf(idx.toByte()))
                f.setLastModified(idx * 1_000L)
                f
            }
            val oldestFile = files.first()
            pruneSketchCache(tempDir, maxFiles = 20, keepFile = oldestFile)

            val remaining = tempDir.listFiles()?.map { it.name }?.toSet().orEmpty()
            assertEquals(20, remaining.size)
            assertTrue("keepFile must be retained", remaining.contains(oldestFile.name))
            // With oldest kept plus newest 19 (07..25), 02..06 should have been evicted.
            assertFalse(remaining.contains("sketch_02.png"))
            assertFalse(remaining.contains("sketch_06.png"))
            assertTrue(remaining.contains("sketch_07.png"))
            assertTrue(remaining.contains("sketch_25.png"))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun prependRecentPathDeduplicatesAndCapsAtFive() {
        var paths = emptyList<String>()
        for (i in 1..7) {
            paths = prependRecentPath(paths, "/tmp/duoshell_1000/sketch_$i.png", maxCount = 5)
        }
        assertEquals(
            listOf(
                "/tmp/duoshell_1000/sketch_7.png",
                "/tmp/duoshell_1000/sketch_6.png",
                "/tmp/duoshell_1000/sketch_5.png",
                "/tmp/duoshell_1000/sketch_4.png",
                "/tmp/duoshell_1000/sketch_3.png"
            ),
            paths
        )

        val reordered = prependRecentPath(paths, "/tmp/duoshell_1000/sketch_4.png", maxCount = 5)
        assertEquals("/tmp/duoshell_1000/sketch_4.png", reordered.first())
        assertEquals(5, reordered.size)
        assertEquals(5, reordered.distinct().size)
    }

    @Test
    fun resolveDeckBayRenderModePreventsNegativeOrCrampedLayoutCrashes() {
        assertEquals(DeckBayRenderMode.SPACER, resolveDeckBayRenderMode(0f, 150f))
        assertEquals(DeckBayRenderMode.SPACER, resolveDeckBayRenderMode(18f, 150f))
        assertEquals(DeckBayRenderMode.SPACER, resolveDeckBayRenderMode(80f, 40f))
        assertEquals(DeckBayRenderMode.SPACER, resolveDeckBayRenderMode(Float.NaN, 150f))

        assertEquals(DeckBayRenderMode.COMPACT_ROW, resolveDeckBayRenderMode(22f, 140f))
        assertEquals(DeckBayRenderMode.COMPACT_ROW, resolveDeckBayRenderMode(51.9f, 140f))

        assertEquals(DeckBayRenderMode.FULL, resolveDeckBayRenderMode(52f, 140f))
        assertEquals(DeckBayRenderMode.FULL, resolveDeckBayRenderMode(180f, 160f))
    }

    @Test
    fun visibleDeckBayModulesExposesDirectTabsAcrossModes() {
        val exclusiveModules = visibleDeckBayModules(allowNone = false)
        assertFalse(DeckBayModule.NONE in exclusiveModules)
        assertEquals(DeckBayModule.entries.size - 1, exclusiveModules.size)

        val nullableModules = visibleDeckBayModules(allowNone = true)
        assertEquals(DeckBayModule.entries, nullableModules)
        assertEquals(DeckBayModule.NONE, nullableModules.last())
    }

    @Test
    fun buildRemoteSketchUploadCommandEnforcesPrivatePermissions() {
        val stem = "unit_test_${System.nanoTime()}"
        val cmd = buildRemoteSketchUploadCommand(stem)

        assertTrue(cmd.startsWith("/bin/sh -c '") && cmd.endsWith("'"))
        val inner = cmd.removePrefix("/bin/sh -c '").removeSuffix("'")
        assertFalse("Inner script must not contain single quotes for fish compatibility", inner.contains('\''))
        assertFalse("Inner script must not contain backslashes for fish compatibility", inner.contains('\\'))

        assertTrue(cmd.contains("umask 077"))
        assertTrue(cmd.contains("! -L \"\$d\""))
        assertTrue(cmd.contains("-O \"\$d\""))
        assertTrue(cmd.contains("mktemp -d"))
        assertTrue(cmd.contains("chmod 600 \"\$f\""))
        assertTrue(cmd.contains("printf %s \"\$f\""))
        assertFalse(cmd.contains("mkdir -p \"\$d\" && chmod 700 \"\$d\" 2>/dev/null;"))

        val shells = listOf("/bin/sh", "/usr/bin/fish").filter { File(it).canExecute() }
        for ((idx, shellPath) in shells.withIndex()) {
            val shellStem = "${stem}_$idx"
            val shellCmd = buildRemoteSketchUploadCommand(shellStem)
            val payload = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)
            val proc = ProcessBuilder(shellPath, "-c", shellCmd).start()
            proc.outputStream.use { it.write(payload) }
            val stdout = proc.inputStream.bufferedReader().readText().trim()
            val stderr = proc.errorStream.bufferedReader().readText().trim()
            val exitCode = proc.waitFor()
            assertEquals("Upload script via $shellPath failed with stderr: $stderr", 0, exitCode)
            assertTrue(stdout.endsWith("/$shellStem.png"))
            val createdFile = File(stdout)
            try {
                assertTrue(createdFile.exists())
                assertTrue(payload.contentEquals(createdFile.readBytes()))
                val filePerms = Files.getPosixFilePermissions(createdFile.toPath())
                assertEquals(
                    setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
                    filePerms
                )
                val dirPerms = Files.getPosixFilePermissions(createdFile.parentFile!!.toPath())
                assertEquals(
                    setOf(
                        PosixFilePermission.OWNER_READ,
                        PosixFilePermission.OWNER_WRITE,
                        PosixFilePermission.OWNER_EXECUTE
                    ),
                    dirPerms
                )
            } finally {
                createdFile.delete()
                val parent = createdFile.parentFile
                if (parent != null && parent.listFiles()?.isEmpty() == true) {
                    parent.delete()
                }
            }
        }
    }

    @Test
    fun execOutOfBandBlockingWriteHonorsTimeoutAndCancellation() = runBlocking {
        // 1. Timeout during blocked stdin write must disconnect channel and fail with TimeoutException
        val timeoutExec = BlockingWriteFakeChannelExec()
        val timeoutResult = execOutOfBandOnChannel(
            exec = timeoutExec,
            stdinBytes = ByteArray(32) { 1 },
            timeoutMs = 250L
        )
        assertTrue(timeoutResult.isFailure)
        assertTrue(
            "Expected TimeoutException but got ${timeoutResult.exceptionOrNull()}",
            timeoutResult.exceptionOrNull() is TimeoutException
        )
        assertTrue(timeoutExec.disconnectedLatch.await(1, TimeUnit.SECONDS))

        // 2. Cancelling coroutine during blocked stdin write must immediately disconnect channel
        val cancelExec = BlockingWriteFakeChannelExec()
        val job = launch(Dispatchers.Default) {
            execOutOfBandOnChannel(
                exec = cancelExec,
                stdinBytes = ByteArray(32) { 2 },
                timeoutMs = 30_000L
            )
        }
        assertTrue("Expected stdin write to start", cancelExec.writeEntered.await(2, TimeUnit.SECONDS))
        job.cancel()
        assertTrue(
            "Cancelling must immediately disconnect blocked ChannelExec",
            cancelExec.disconnectedLatch.await(2, TimeUnit.SECONDS)
        )
        job.join()
        assertTrue(job.isCancelled)

        // 3. Normal write closes stdin before polling stdout & returns exit code 0 output
        val successExec = SuccessFakeChannelExec(stdoutText = "/tmp/duoshell_1000/ok.png")
        val okResult = execOutOfBandOnChannel(
            exec = successExec,
            stdinBytes = byteArrayOf(1, 2, 3, 4),
            timeoutMs = 2_000L
        )
        assertTrue(okResult.isSuccess)
        assertEquals("/tmp/duoshell_1000/ok.png", okResult.getOrNull())
        assertTrue(successExec.stdinClosed)
        assertTrue(successExec.disconnected)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), successExec.receivedStdin.toByteArray())
    }

    private fun assertArrayEquals(expected: ByteArray, actual: ByteArray) {
        assertTrue(
            "Expected ${expected.contentToString()} but got ${actual.contentToString()}",
            expected.contentEquals(actual)
        )
    }

    private class BlockingWriteFakeChannelExec : ChannelExec() {
        val writeEntered = CountDownLatch(1)
        val disconnectedLatch = CountDownLatch(1)

        @Volatile
        private var closed = false
        private val emptyOut = ByteArrayInputStream(ByteArray(0))
        private val emptyErr = ByteArrayInputStream(ByteArray(0))

        override fun connect(connectTimeout: Int) {}

        override fun getInputStream(): InputStream = emptyOut

        override fun getErrStream(): InputStream = emptyErr

        override fun getOutputStream(): OutputStream = object : OutputStream() {
            override fun write(b: Int) {
                writeEntered.countDown()
                disconnectedLatch.await()
                throw IOException("Channel disconnected")
            }

            override fun write(b: ByteArray, off: Int, len: Int) {
                writeEntered.countDown()
                disconnectedLatch.await()
                throw IOException("Channel disconnected")
            }
        }

        override fun isClosed(): Boolean = closed

        override fun getExitStatus(): Int = -1

        override fun disconnect() {
            closed = true
            disconnectedLatch.countDown()
        }
    }

    private class SuccessFakeChannelExec(stdoutText: String) : ChannelExec() {
        val receivedStdin = ByteArrayOutputStream()

        @Volatile
        var stdinClosed = false

        @Volatile
        var disconnected = false
        private val outStream = ByteArrayInputStream(stdoutText.toByteArray(Charsets.UTF_8))
        private val errStream = ByteArrayInputStream(ByteArray(0))

        override fun connect(connectTimeout: Int) {}

        override fun getInputStream(): InputStream = outStream

        override fun getErrStream(): InputStream = errStream

        override fun getOutputStream(): OutputStream = object : OutputStream() {
            override fun write(b: Int) {
                receivedStdin.write(b)
            }

            override fun write(b: ByteArray, off: Int, len: Int) {
                receivedStdin.write(b, off, len)
            }

            override fun close() {
                stdinClosed = true
            }
        }

        override fun isClosed(): Boolean = stdinClosed && outStream.available() == 0

        override fun getExitStatus(): Int = 0

        override fun disconnect() {
            disconnected = true
        }
    }
}
