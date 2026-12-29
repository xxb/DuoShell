/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import android.content.ContextWrapper
import com.jcraft.jsch.ChannelExec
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
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SshFileUploadTest {

    @Test
    fun buildSafeUploadFileNameAndSanitizePreserveExtensionsAndStripUnsafeChars() {
        val ts = "20261122_091500_123"
        val strictSafeNamePattern = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$")

        // Standard and compound extensions
        assertEquals("report_20261122_091500_123.pdf", buildSafeUploadFileName("report.pdf", null, ts))
        assertEquals("IMG_001_20261122_091500_123.HEIC", buildSafeUploadFileName("IMG_001.HEIC", null, ts))
        assertEquals("bundle_20261122_091500_123.zip", buildSafeUploadFileName("bundle.zip", null, ts))
        assertEquals("config_20261122_091500_123.json", buildSafeUploadFileName("config.json", null, ts))
        assertEquals("track_20261122_091500_123.mp3", buildSafeUploadFileName("track.mp3", null, ts))
        assertEquals("app-release_20261122_091500_123.apk", buildSafeUploadFileName("app-release.apk", null, ts))
        assertEquals("src_20261122_091500_123.tar.gz", buildSafeUploadFileName("src.tar.gz", null, ts))
        assertEquals("dist_20261122_091500_123.tar.xz", buildSafeUploadFileName("dist.tar.xz", null, ts))
        assertEquals("logs_20261122_091500_123.tar.bz2", buildSafeUploadFileName("logs.tar.bz2", null, ts))
        assertEquals("snap_20261122_091500_123.tar.zst", buildSafeUploadFileName("snap.tar.zst", null, ts))

        // Non-ASCII, extensionless, dotfiles
        assertEquals("file_20261122_091500_123.pdf", buildSafeUploadFileName("设计稿.pdf", null, ts))
        assertEquals("Makefile_20261122_091500_123", buildSafeUploadFileName("Makefile", null, ts))
        val dotfileResult = buildSafeUploadFileName(".bashrc", null, ts)
        assertFalse("Must not stay hidden dotfile: $dotfileResult", dotfileResult.startsWith("."))
        assertEquals("bashrc_20261122_091500_123", dotfileResult)

        // MIME fallback (explicit resolver + built-in fallback map + never inventing .bin)
        assertEquals(
            "10000123_20261122_091500_123.pdf",
            buildSafeUploadFileName("10000123", "application/pdf", ts)
        )
        assertEquals(
            "file_20261122_091500_123.heic",
            buildSafeUploadFileName(null, "image/heic", ts)
        )
        assertEquals(
            "blob_20261122_091500_123",
            buildSafeUploadFileName("blob", "application/octet-stream", ts)
        )
        assertNull(resolveExtensionForMimeType("application/octet-stream"))
        assertNull(resolveExtensionForMimeType("*/*"))

        // Malicious or oversized raw names
        val hostileNames = listOf(
            "../../etc/passwd",
            "a'b\"\$(rm -rf /);`id`.txt",
            "-rf.txt",
            "a..b.txt",
            "---.txt",
            ".tar.gz",
            "..tar.gz",
            "a".repeat(200) + ".tar.gz",
            ""
        )
        for (raw in hostileNames) {
            val clean = sanitizeUploadFileName(raw)
            assertTrue("Expected safe filename for '$raw' but got '$clean'", strictSafeNamePattern.matches(clean))
            assertFalse("Must not contain '..': '$clean'", clean.contains(".."))
            assertFalse("Must not start with '.': '$clean'", clean.startsWith('.'))
            assertFalse("Must not start with '-': '$clean'", clean.startsWith('-'))
        }
        assertEquals("passwd", sanitizeUploadFileName("../../etc/passwd"))
        assertEquals("rf.txt", sanitizeUploadFileName("-rf.txt"))
        assertEquals("a_b.txt", sanitizeUploadFileName("a..b.txt"))
        assertEquals("file.tar.gz", sanitizeUploadFileName(".tar.gz"))
    }

    @Test
    fun buildRemoteFileUploadCommandSupportsArbitraryBinaryAndEmptyFilesWithPrivatePerms() {
        val unique = System.nanoTime()
        val sampleNames = listOf(
            "spec_$unique.pdf" to byteArrayOf(0x25, 0x50, 0x44, 0x46, 0x00, 0xFF.toByte(), 0x1B, 0x0A),
            "pkg_$unique.tar.gz" to byteArrayOf(0x1F, 0x8B.toByte(), 0x08, 0x00, 0x7F, 0xFE.toByte()),
            "Makefile_$unique" to byteArrayOf(0x00, 0x01, 0x02, 0x7E),
            "empty_$unique.txt" to ByteArray(0)
        )

        val shells = listOf("/bin/sh", "/usr/bin/fish").filter { File(it).canExecute() }
        assertTrue("Expected /bin/sh to be available for upload script verification", shells.contains("/bin/sh"))
        var verifiedUploadDir: File? = null

        for ((rawName, payload) in sampleNames) {
            val cmd = buildRemoteFileUploadCommand(rawName)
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

            for ((shellIdx, shellPath) in shells.withIndex()) {
                val perShellName = "${shellIdx}_$rawName"
                val shellCmd = buildRemoteFileUploadCommand(perShellName)
                val proc = ProcessBuilder(shellPath, "-c", shellCmd).start()
                proc.outputStream.use { it.write(payload) }
                val stdout = proc.inputStream.bufferedReader().readText().trim()
                val stderr = proc.errorStream.bufferedReader().readText().trim()
                val exitCode = proc.waitFor()
                assertEquals("Upload script via $shellPath failed with stderr: $stderr", 0, exitCode)
                assertTrue("Expected path ending in /$perShellName, got $stdout", stdout.endsWith("/$perShellName"))
                val createdFile = File(stdout)
                if (verifiedUploadDir == null) {
                    verifiedUploadDir = createdFile.parentFile
                }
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

        // Verify commit-token staging: succeeds with stripped token (binary + empty) and rejects truncated EOF
        val tok = "0123456789abcdef0123456789abcdef"
        val tokenSamples = listOf(
            "committed_bin_$unique.pdf" to byteArrayOf(0x00, 0xFF.toByte(), 0x1B, 0x0A),
            "committed_empty_$unique.txt" to ByteArray(0)
        )
        for ((tokenName, rawPayload) in tokenSamples) {
            val tokCmd = buildRemoteFileUploadCommand(tokenName, commitToken = tok)
            val tokInner = tokCmd.removePrefix("/bin/sh -c '").removeSuffix("'")
            assertFalse("Commit-token script must not contain single quotes", tokInner.contains('\''))
            assertFalse("Commit-token script must not contain backslashes", tokInner.contains('\\'))

            for ((shellIdx, shellPath) in shells.withIndex()) {
                val perShellTokName = "tok_${shellIdx}_$tokenName"
                val perShellTokCmd = buildRemoteFileUploadCommand(perShellTokName, commitToken = tok)
                val proc = ProcessBuilder(shellPath, "-c", perShellTokCmd).start()
                proc.outputStream.use { out ->
                    out.write(rawPayload)
                    out.write(tok.toByteArray(Charsets.US_ASCII))
                }
                val stdout = proc.inputStream.bufferedReader().readText().trim()
                val stderr = proc.errorStream.bufferedReader().readText().trim()
                val exitCode = proc.waitFor()
                assertEquals("Commit-token upload via $shellPath failed: $stderr", 0, exitCode)
                assertTrue(stdout.endsWith("/$perShellTokName"))
                val outFile = File(stdout)
                if (verifiedUploadDir == null) {
                    verifiedUploadDir = outFile.parentFile
                }
                try {
                    assertTrue(outFile.exists())
                    assertTrue(
                        "Expected exact payload after stripping commit token",
                        rawPayload.contentEquals(outFile.readBytes())
                    )
                    assertEquals(
                        setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
                        Files.getPosixFilePermissions(outFile.toPath())
                    )
                } finally {
                    outFile.delete()
                }
            }
        }

        val truncatedName = "truncated_eof_$unique.bin"
        val truncatedCmd = buildRemoteFileUploadCommand(truncatedName, commitToken = tok)
        val truncatedProc = ProcessBuilder("/bin/sh", "-c", truncatedCmd).start()
        truncatedProc.outputStream.use { it.write("partial-prefix-without-token".toByteArray(Charsets.US_ASCII)) }
        val truncatedStdout = truncatedProc.inputStream.bufferedReader().readText().trim()
        val truncatedExit = truncatedProc.waitFor()
        assertTrue("Expected non-zero exit when EOF arrives without commit token", truncatedExit != 0)
        assertEquals("", truncatedStdout)
        verifiedUploadDir?.takeIf { it.exists() }?.let { dir ->
            assertFalse("Truncated file without commit token must not be published", File(dir, truncatedName).exists())
            val leftovers = dir.listFiles { f -> f.name.startsWith(".part_") }?.toList().orEmpty()
            assertTrue("Staging temp files must be cleaned up: $leftovers", leftovers.isEmpty())
        }

        // Verify failed remote write leaves neither final file nor .part_* staging file
        val failName = "failed_partial_$unique.bin"
        val failCmd = buildRemoteFileUploadCommand(failName)
        val failProc = ProcessBuilder("/bin/sh", "-c", "ulimit -f 1 && $failCmd").start()
        failProc.outputStream.use { it.write(ByteArray(8192) { 0x42 }) }
        val failStdout = failProc.inputStream.bufferedReader().readText().trim()
        val failExit = failProc.waitFor()
        assertTrue("Expected non-zero exit when ulimit -f 1 aborts write", failExit != 0)
        assertEquals("", failStdout)
        verifiedUploadDir?.takeIf { it.exists() }?.let { dir ->
            assertFalse("Partial target must not exist", File(dir, failName).exists())
            val leftovers = dir.listFiles { f -> f.name.startsWith(".part_") }?.toList().orEmpty()
            assertTrue("Staging temp files must be cleaned up: $leftovers", leftovers.isEmpty())
        }
    }

    @Test
    fun execOutOfBandStreamOnChannelStreamsMultiChunkAndEnforcesLimitsAndTimeouts() = runBlocking {
        // 1. Multi-chunk (> 64 KiB) raw binary payload streams identically and closes stdin
        val largePayload = ByteArray(100 * 1024 + 37) { idx -> ((idx * 31) and 0xFF).toByte() }
        val successExec = RecordingStreamFakeChannelExec(stdoutText = "/tmp/duoshell_1000/archive.tar.gz")
        val okResult = execOutOfBandStreamOnChannel(
            exec = successExec,
            stdinSource = ByteArrayInputStream(largePayload),
            options = StreamExecOptions(maxBytes = 256L * 1024L, inactivityTimeoutMs = 3_000L)
        )
        assertTrue("Expected success but got ${okResult.exceptionOrNull()}", okResult.isSuccess)
        assertEquals("/tmp/duoshell_1000/archive.tar.gz", okResult.getOrNull())
        assertTrue(successExec.stdinClosed)
        assertTrue(successExec.disconnected)
        assertTrue(largePayload.contentEquals(successExec.receivedStdin.toByteArray()))

        // 2. Exceeding maxBytes mid-stream disconnects channel and returns UploadFileTooLargeException
        val overLimitPayload = ByteArray(48 * 1024) { 0x5A }
        val overLimitExec = RecordingStreamFakeChannelExec(stdoutText = "/tmp/duoshell_1000/never.bin")
        val tooLargeRes = execOutOfBandStreamOnChannel(
            exec = overLimitExec,
            stdinSource = ByteArrayInputStream(overLimitPayload),
            options = StreamExecOptions(maxBytes = 16L * 1024L, inactivityTimeoutMs = 3_000L)
        )
        assertTrue(tooLargeRes.isFailure)
        assertTrue(
            "Expected UploadFileTooLargeException but got ${tooLargeRes.exceptionOrNull()}",
            tooLargeRes.exceptionOrNull() is UploadFileTooLargeException
        )
        assertTrue(overLimitExec.disconnected)

        // 3. Distinguishes local read IOException and SecurityException from SSH failures
        val readFailExec = RecordingStreamFakeChannelExec(stdoutText = "")
        val readFailStream = object : InputStream() {
            override fun read(): Int = throw IOException("disk vanished")
            override fun read(b: ByteArray, off: Int, len: Int): Int = throw IOException("disk vanished")
        }
        val readFailRes = execOutOfBandStreamOnChannel(
            exec = readFailExec,
            stdinSource = readFailStream,
            options = StreamExecOptions(inactivityTimeoutMs = 2_000L)
        )
        assertTrue(readFailRes.exceptionOrNull() is UploadSourceReadException)

        // Partial prefix followed by source IOException must disconnect before closing stdin and never emit commitToken
        val commitTok = "abcdef0123456789abcdef0123456789"
        val commitExec = RecordingStreamFakeChannelExec(stdoutText = "/tmp/duoshell_1000/ok.bin")
        val commitPayload = byteArrayOf(0x11, 0x22, 0x33)
        val commitRes = execOutOfBandStreamOnChannel(
            exec = commitExec,
            stdinSource = ByteArrayInputStream(commitPayload),
            options = StreamExecOptions(inactivityTimeoutMs = 2_000L, commitToken = commitTok)
        )
        assertTrue(commitRes.isSuccess)
        assertTrue(
            (commitPayload + commitTok.toByteArray(Charsets.US_ASCII)).contentEquals(
                commitExec.receivedStdin.toByteArray()
            )
        )

        val partialFailExec = RecordingStreamFakeChannelExec(stdoutText = "")
        val partialFailSource = object : InputStream() {
            var deliveredPrefix = false
            override fun read(): Int = -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (!deliveredPrefix) {
                    deliveredPrefix = true
                    b[off] = 0x55
                    b[off + 1] = 0x66
                    return 2
                }
                throw IOException("mid-stream failure")
            }
        }
        val partialFailRes = execOutOfBandStreamOnChannel(
            exec = partialFailExec,
            stdinSource = partialFailSource,
            options = StreamExecOptions(inactivityTimeoutMs = 2_000L, commitToken = commitTok)
        )
        assertTrue(partialFailRes.exceptionOrNull() is UploadSourceReadException)
        assertTrue(partialFailExec.disconnected)
        assertFalse(
            "Mid-stream failure must not write commit token",
            partialFailExec.receivedStdin.toString(Charsets.US_ASCII.name()).contains(commitTok)
        )

        val permFailExec = RecordingStreamFakeChannelExec(stdoutText = "")
        val permFailStream = object : InputStream() {
            override fun read(): Int = throw SecurityException("permission revoked")
            override fun read(b: ByteArray, off: Int, len: Int): Int = throw SecurityException("permission revoked")
        }
        val permFailRes = execOutOfBandStreamOnChannel(
            exec = permFailExec,
            stdinSource = permFailStream,
            options = StreamExecOptions(inactivityTimeoutMs = 2_000L)
        )
        assertTrue(permFailRes.exceptionOrNull() is UploadSourcePermissionException)

        // 4. Inactivity timeout disconnects blocked write and fails with TimeoutException
        val timeoutExec = BlockingWriteStreamFakeChannelExec()
        val timeoutRes = execOutOfBandStreamOnChannel(
            exec = timeoutExec,
            stdinSource = ByteArrayInputStream(byteArrayOf(1, 2, 3, 4)),
            options = StreamExecOptions(inactivityTimeoutMs = 250L, maxTotalTimeoutMs = 5_000L)
        )
        assertTrue(timeoutRes.isFailure)
        assertTrue(
            "Expected TimeoutException but got ${timeoutRes.exceptionOrNull()}",
            timeoutRes.exceptionOrNull() is TimeoutException
        )
        assertTrue(timeoutExec.disconnectedLatch.await(1, TimeUnit.SECONDS))

        // 5. Steady transfer spanning longer than one inactivity window succeeds via activity refresh
        val steadyExec = RecordingStreamFakeChannelExec(stdoutText = "/tmp/duoshell_1000/steady.bin")
        val steadyChunks = 4
        val chunkSize = 8
        val steadyInput = object : InputStream() {
            var remaining = steadyChunks
            override fun read(): Int = -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (remaining <= 0) return -1
                Thread.sleep(110L)
                remaining--
                val count = minOf(chunkSize, len)
                for (i in 0 until count) {
                    b[off + i] = (remaining + 1).toByte()
                }
                return count
            }
        }
        val steadyRes = execOutOfBandStreamOnChannel(
            exec = steadyExec,
            stdinSource = steadyInput,
            options = StreamExecOptions(inactivityTimeoutMs = 300L, maxTotalTimeoutMs = 5_000L)
        )
        assertTrue("Steady upload should refresh watchdog: ${steadyRes.exceptionOrNull()}", steadyRes.isSuccess)
        assertEquals(steadyChunks * chunkSize, steadyExec.receivedStdin.size())

        // 6. Coroutine cancellation during blocked write immediately disconnects channel
        val cancelExec = BlockingWriteStreamFakeChannelExec()
        val job = launch(Dispatchers.Default) {
            execOutOfBandStreamOnChannel(
                exec = cancelExec,
                stdinSource = ByteArrayInputStream(byteArrayOf(7, 8, 9)),
                options = StreamExecOptions(inactivityTimeoutMs = 30_000L, maxTotalTimeoutMs = 60_000L)
            )
        }
        assertTrue("Expected write to start", cancelExec.writeEntered.await(2, TimeUnit.SECONDS))
        job.cancel()
        assertTrue(
            "Cancelling must immediately disconnect blocked ChannelExec",
            cancelExec.disconnectedLatch.await(2, TimeUnit.SECONDS)
        )
        job.join()
        assertTrue(job.isCancelled)
    }

    @Test
    fun writeStreamToSandboxFileAndPruneUploadCacheHandleMixedTypesAndCleanup() {
        val tempDir = Files.createTempDirectory("upload_cache_test").toFile()
        try {
            val payload = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x00, 0x7F)
            val saved = writeStreamToSandboxFile(
                uploadsDir = tempDir,
                safeFileName = "bundle.zip",
                input = ByteArrayInputStream(payload),
                maxBytes = 1024L
            )
            assertTrue(saved.exists())
            assertTrue(payload.contentEquals(saved.readBytes()))

            // Exceeding maxBytes must clean up partial file
            var threwTooLarge = false
            try {
                writeStreamToSandboxFile(
                    uploadsDir = tempDir,
                    safeFileName = "too_big.bin",
                    input = ByteArrayInputStream(ByteArray(2048) { 1 }),
                    maxBytes = 512L
                )
            } catch (_: UploadFileTooLargeException) {
                threwTooLarge = true
            }
            assertTrue(threwTooLarge)
            assertFalse("Partial too-large file must be deleted", File(tempDir, "too_big.bin").exists())

            // Source read error must clean up partial file
            var threwReadErr = false
            val failingInput = object : InputStream() {
                var first = true
                override fun read(): Int = -1
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (first) {
                        first = false
                        b[off] = 1
                        return 1
                    }
                    throw IOException("stream aborted")
                }
            }
            try {
                writeStreamToSandboxFile(
                    uploadsDir = tempDir,
                    safeFileName = "broken.pdf",
                    input = failingInput,
                    maxBytes = 1024L
                )
            } catch (_: UploadSourceReadException) {
                threwReadErr = true
            }
            assertTrue(threwReadErr)
            assertFalse("Partial broken file must be deleted", File(tempDir, "broken.pdf").exists())

            // pruneUploadCache handles mixed extensions and preserves keepFile
            val mixedNames = listOf(
                "doc_01.pdf",
                "note_02.txt",
                "pkg_03.tar.gz",
                "Makefile_04",
                "clip_05.heic",
                "data_06.json"
            )
            val created = mixedNames.mapIndexed { idx, name ->
                File(tempDir, name).apply {
                    writeBytes(byteArrayOf(idx.toByte()))
                    setLastModified((idx + 1) * 1_000L)
                }
            }
            val keepFile = saved.apply { setLastModified(500L) }
            pruneUploadCache(tempDir, maxFiles = 3, keepFile = keepFile)

            val remaining = tempDir.listFiles()?.map { it.name }?.toSet().orEmpty()
            assertEquals(3, remaining.size)
            assertTrue("keepFile must be retained", remaining.contains(keepFile.name))
            assertTrue(remaining.contains("clip_05.heic"))
            assertTrue(remaining.contains("data_06.json"))
            assertFalse(remaining.contains(created.first().name))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun shellSessionUploadFileStreamValidatesStateSizeAndRecordsUploadedPath() = runBlocking {
        val tempCacheDir = Files.createTempDirectory("session_upload_test").toFile()
        val fakeContext = object : ContextWrapper(null) {
            override fun getCacheDir(): File = tempCacheDir
        }
        try {
            // 1. Disconnected remote session fails before opening stream
            val profile = HostProfile(id = "h1", alias = "box", host = "192.0.2.10", username = "dev")
            val disconnected = ShellSession(initialTitle = "box", isSandbox = false, hostProfile = profile)
            assertFalse(disconnected.canUploadFiles())
            var openedDisconnected = false
            val discRes = disconnected.uploadFileStream(
                context = fakeContext,
                fileName = "doc.pdf",
                openInputStream = {
                    openedDisconnected = true
                    ByteArrayInputStream(byteArrayOf(1, 2, 3))
                }
            )
            assertTrue(discRes.isFailure)
            assertFalse("Stream must not be opened when disconnected", openedDisconnected)

            // 2. Reported size above maxBytes rejects before opening stream
            val connected = ShellSession(initialTitle = "box", isSandbox = false, hostProfile = profile)
            connected.updateState(ConnectionState.CONNECTED)
            var capturedCmd = ""
            var capturedBytes = ByteArray(0)
            var capturedOptions: StreamExecOptions? = null
            connected.execOutOfBandStreamOverrideForTest = { command, stdinSource, options ->
                capturedCmd = command
                capturedBytes = stdinSource.readBytes()
                capturedOptions = options
                Result.success("/tmp/duoshell_1000/spec.pdf\n")
            }
            assertTrue(connected.canUploadFiles())

            var openedOversized = false
            val overSizeRes = connected.uploadFileStream(
                context = fakeContext,
                fileName = "huge.bin",
                openInputStream = {
                    openedOversized = true
                    ByteArrayInputStream(byteArrayOf(1))
                },
                reportedSizeBytes = 2048L,
                options = StreamExecOptions(maxBytes = 1024L)
            )
            assertTrue(overSizeRes.exceptionOrNull() is UploadFileTooLargeException)
            assertFalse("Stream must not be opened when reportedSizeBytes exceeds limit", openedOversized)

            // 3. Connected session streams raw PDF payload & records uploaded path
            val pdfBytes = "%PDF-1.7\nraw-binary-\u0000".toByteArray(Charsets.ISO_8859_1)
            val remoteRes = connected.uploadFileStream(
                context = fakeContext,
                fileName = "spec.pdf",
                openInputStream = { ByteArrayInputStream(pdfBytes) },
                reportedSizeBytes = pdfBytes.size.toLong()
            )
            assertTrue("Expected remote upload success: ${remoteRes.exceptionOrNull()}", remoteRes.isSuccess)
            assertEquals("/tmp/duoshell_1000/spec.pdf", remoteRes.getOrNull())
            assertTrue(capturedCmd.contains("spec.pdf"))
            val token = capturedOptions?.commitToken.orEmpty()
            assertEquals(32, token.length)
            assertTrue("Remote command must embed per-upload commit token", capturedCmd.contains(token))
            assertTrue(pdfBytes.contentEquals(capturedBytes))
            assertEquals(listOf("/tmp/duoshell_1000/spec.pdf"), connected.recentUploadedPaths.value)

            // 4. Sandbox session writes raw file to cacheDir/uploads & records path
            val sandbox = ShellSession(initialTitle = "local", isSandbox = true)
            assertTrue(sandbox.canUploadFiles())
            val logBytes = "line1\nline2\n".toByteArray(Charsets.UTF_8)
            val sandboxRes = sandbox.uploadFileStream(
                context = fakeContext,
                fileName = "kernel.log",
                openInputStream = { ByteArrayInputStream(logBytes) }
            )
            assertTrue(sandboxRes.isSuccess)
            val sandboxPath = sandboxRes.getOrNull()!!
            val sandboxFile = File(sandboxPath)
            assertTrue(sandboxFile.exists())
            assertEquals("uploads", sandboxFile.parentFile?.name)
            assertTrue(logBytes.contentEquals(sandboxFile.readBytes()))
            assertEquals(listOf(sandboxPath), sandbox.recentUploadedPaths.value)
        } finally {
            tempCacheDir.deleteRecursively()
        }
    }

    @Test
    fun execOutOfBandStreamOnChannelUnblocksAndClosesStalledSourceOnTimeoutAndCancellation() = runBlocking {
        // 1. Stalled source read unblocks on inactivity timeout, disconnects exec, and closes source
        val stalledTimeoutSource = StalledReadInputStream()
        val timeoutExec = RecordingStreamFakeChannelExec(stdoutText = "/tmp/duoshell_1000/never.bin")
        try {
            val timeoutRes = withTimeout(2_000L) {
                execOutOfBandStreamOnChannel(
                    exec = timeoutExec,
                    stdinSource = stalledTimeoutSource,
                    options = StreamExecOptions(inactivityTimeoutMs = 250L, maxTotalTimeoutMs = 2_000L)
                )
            }
            assertTrue(timeoutRes.isFailure)
            assertTrue(
                "Expected TimeoutException but got ${timeoutRes.exceptionOrNull()}",
                timeoutRes.exceptionOrNull() is TimeoutException
            )
            assertTrue("Timeout must close stalled source", stalledTimeoutSource.closedLatch.await(1, TimeUnit.SECONDS))
            assertTrue(timeoutExec.disconnected)
        } finally {
            stalledTimeoutSource.releaseLatch.countDown()
        }

        // 2. Cancelling coroutine during stalled source read immediately unblocks, disconnects exec, and closes source
        val stalledCancelSource = StalledReadInputStream()
        val cancelExec = RecordingStreamFakeChannelExec(stdoutText = "/tmp/duoshell_1000/never.bin")
        try {
            val job = launch(Dispatchers.Default) {
                execOutOfBandStreamOnChannel(
                    exec = cancelExec,
                    stdinSource = stalledCancelSource,
                    options = StreamExecOptions(inactivityTimeoutMs = 30_000L, maxTotalTimeoutMs = 60_000L)
                )
            }
            assertTrue("Expected stalled read to start", stalledCancelSource.readEntered.await(2, TimeUnit.SECONDS))
            job.cancel()
            withTimeout(2_000L) {
                job.join()
            }
            assertTrue(job.isCancelled)
            assertTrue("Cancel must close stalled source", stalledCancelSource.closedLatch.await(1, TimeUnit.SECONDS))
            assertTrue(cancelExec.disconnected)
        } finally {
            stalledCancelSource.releaseLatch.countDown()
        }
    }

    @Test
    fun shellSessionUploadFileStreamHandlesSourceCloseFailureGracefully() = runBlocking {
        val tempCacheDir = Files.createTempDirectory("session_close_fail_test").toFile()
        val fakeContext = object : ContextWrapper(null) {
            override fun getCacheDir(): File = tempCacheDir
        }
        try {
            val profile = HostProfile(id = "h2", alias = "box", host = "192.0.2.20", username = "dev")

            // 1. Remote upload succeeds, then source close() throws IOException -> returns Result.failure without recording path
            val connected = ShellSession(initialTitle = "box", isSandbox = false, hostProfile = profile)
            connected.updateState(ConnectionState.CONNECTED)
            connected.execOutOfBandStreamOverrideForTest = { _, stdinSource, _ ->
                stdinSource.readBytes()
                Result.success("/tmp/duoshell_1000/data.bin")
            }
            val remoteCloseFailRes = connected.uploadFileStream(
                context = fakeContext,
                fileName = "data.bin",
                openInputStream = { ThrowOnCloseInputStream(byteArrayOf(1, 2, 3)) }
            )
            assertTrue(remoteCloseFailRes.isFailure)
            assertTrue(
                "Expected UploadSourceReadException but got ${remoteCloseFailRes.exceptionOrNull()}",
                remoteCloseFailRes.exceptionOrNull() is UploadSourceReadException
            )
            assertTrue("Failed close must not record uploaded path", connected.recentUploadedPaths.value.isEmpty())

            // 2. Remote upload already fails with TimeoutException, and source close() also throws IOException -> keeps TimeoutException
            connected.execOutOfBandStreamOverrideForTest = { _, _, _ ->
                Result.failure(TimeoutException("remote timeout"))
            }
            val maskedFailureRes = connected.uploadFileStream(
                context = fakeContext,
                fileName = "data.bin",
                openInputStream = { ThrowOnCloseInputStream(byteArrayOf(1, 2, 3)) }
            )
            assertTrue(maskedFailureRes.isFailure)
            assertTrue(
                "Original TimeoutException must be preserved, got ${maskedFailureRes.exceptionOrNull()}",
                maskedFailureRes.exceptionOrNull() is TimeoutException
            )

            // 3. Sandbox upload where source close() throws IOException -> returns Result.failure gracefully
            val sandbox = ShellSession(initialTitle = "local", isSandbox = true)
            val sandboxCloseFailRes = sandbox.uploadFileStream(
                context = fakeContext,
                fileName = "note.txt",
                openInputStream = { ThrowOnCloseInputStream("hello".toByteArray()) }
            )
            assertTrue(sandboxCloseFailRes.isFailure)
            assertTrue(sandboxCloseFailRes.exceptionOrNull() is UploadSourceReadException)
            assertTrue(sandbox.recentUploadedPaths.value.isEmpty())

            // 4. Sandbox stalled read times out promptly, closes source, and removes partial file
            val stalledSandboxSource = StalledReadInputStream()
            try {
                val sandboxTimeoutRes = withTimeout(2_000L) {
                    sandbox.uploadFileStream(
                        context = fakeContext,
                        fileName = "stalled.bin",
                        openInputStream = { stalledSandboxSource },
                        options = StreamExecOptions(inactivityTimeoutMs = 250L, maxTotalTimeoutMs = 2_000L)
                    )
                }
                assertTrue(sandboxTimeoutRes.isFailure)
                assertTrue(sandboxTimeoutRes.exceptionOrNull() is TimeoutException)
                assertTrue(stalledSandboxSource.closedLatch.await(1, TimeUnit.SECONDS))
                assertFalse(File(File(tempCacheDir, "uploads"), "stalled.bin").exists())
            } finally {
                stalledSandboxSource.releaseLatch.countDown()
            }
        } finally {
            tempCacheDir.deleteRecursively()
        }
    }

    private class StalledReadInputStream : InputStream() {
        val readEntered = CountDownLatch(1)
        val closedLatch = CountDownLatch(1)
        val releaseLatch = CountDownLatch(1)

        override fun read(): Int {
            readEntered.countDown()
            releaseLatch.await(5, TimeUnit.SECONDS)
            return -1
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            readEntered.countDown()
            releaseLatch.await(5, TimeUnit.SECONDS)
            return -1
        }

        override fun close() {
            closedLatch.countDown()
        }
    }

    private class ThrowOnCloseInputStream(bytes: ByteArray) : ByteArrayInputStream(bytes) {
        override fun close() {
            throw IOException("close failed")
        }
    }

    private class BlockingWriteStreamFakeChannelExec : ChannelExec() {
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

    private class RecordingStreamFakeChannelExec(stdoutText: String) : ChannelExec() {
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
