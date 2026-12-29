/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.SftpException
import dev.duoshell.app.ui.DownloadTargetRef
import dev.duoshell.app.ui.RemoteFileDownloadCoordinator
import dev.duoshell.app.ui.RemoteFileDownloadDeps
import dev.duoshell.app.ui.RemoteFileDownloadPhase
import dev.duoshell.app.ui.isRetryableDownloadFailure
import dev.duoshell.terminal.TerminalEmulator
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.util.Base64
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SshFileDownloadTest {

    private data class FileDownloadTarget(val file: File) : DownloadTargetRef

    @Test
    fun pathValidationFilenameExtractionMimeResolutionByteFormattingAndJschEscaping() {
        // Valid UTF-8 paths (Chinese, spaces, double dots inside filename)
        assertEquals("/tmp/报告 2026..v2.pdf", validateRemoteDownloadPath("/tmp/报告 2026..v2.pdf"))
        assertEquals("报告 2026..v2.pdf", extractDownloadFileName("/tmp/报告 2026..v2.pdf"))
        assertEquals("file\\name", extractDownloadFileName("/tmp/file\\name").replace('_', '\\'))
        assertEquals("a_b.pdf", extractDownloadFileName("/tmp/a\\b.pdf"))

        // Rejected invalid/hostile paths
        assertNull(validateRemoteDownloadPath(""))
        assertNull(validateRemoteDownloadPath("relative/doc.pdf"))
        assertNull(validateRemoteDownloadPath("/"))
        assertNull(validateRemoteDownloadPath("/tmp/"))
        assertNull(validateRemoteDownloadPath("/tmp/../etc/passwd"))
        assertNull(validateRemoteDownloadPath("/tmp/./doc.pdf"))
        assertNull(validateRemoteDownloadPath("/tmp/   "))
        assertNull(validateRemoteDownloadPath("/tmp/bad\u0000.pdf"))
        assertNull(validateRemoteDownloadPath("/tmp/bad\n.pdf"))
        assertNull(validateRemoteDownloadPath("/tmp/rtlo\u202E.pdf"))
        assertNull(validateRemoteDownloadPath("/tmp/" + "a".repeat(4092)))

        // MIME type resolution (with null platform resolver to verify built-in map independently)
        assertEquals("application/pdf", resolveDownloadMimeType("论文.PDF") { null })
        assertEquals("image/png", resolveDownloadMimeType("shot.png") { null })
        assertEquals("application/epub+zip", resolveDownloadMimeType("book.epub") { null })
        assertEquals("text/markdown", resolveDownloadMimeType("README.md") { null })
        assertEquals("application/octet-stream", resolveDownloadMimeType("Makefile") { null })
        assertEquals("application/octet-stream", resolveDownloadMimeType("blob.unknownext") { null })
        assertEquals("application/x-custom", resolveDownloadMimeType("data.custom") { "application/x-custom" })

        // Byte size formatting
        assertEquals("0 B", formatDownloadByteSize(0L))
        assertEquals("512 B", formatDownloadByteSize(512L))
        assertEquals("1.5 KiB", formatDownloadByteSize(1536L))
        assertEquals("12.0 MiB", formatDownloadByteSize(12L * 1024L * 1024L))
        assertEquals("1.25 GiB", formatDownloadByteSize((1.25 * 1024 * 1024 * 1024).toLong()))

        // JSch glob metacharacter escaping
        assertEquals(
            "/Users/xxb/我的 文档/report\\*\\[1\\]\\?\\\\final.pdf".replace("\\[", "[").replace("\\]", "]"),
            escapeJschSftpLiteralPath("/Users/xxb/我的 文档/report*[1]?\\final.pdf")
        )
    }

    @Test
    fun inspectRemoteFileOnTransportHandlesRegularSymlinkNonRegularErrorsAndTimeout() = runBlocking {
        // 1. Regular file returns exact size
        val regTransport = FakeSftpDownloadTransport(
            lstatHandler = { RemoteFileStat(RemoteEntryKind.REGULAR_FILE, 123_456L) }
        )
        val regRes = inspectRemoteFileOnTransport(regTransport, "/data/报告.pdf")
        assertTrue(regRes.isSuccess)
        assertEquals(123_456L, regRes.getOrThrow().sizeBytes)
        assertFalse(regRes.getOrThrow().isSymlink)
        assertTrue(regTransport.disconnected)

        // 2. Symlink to regular file resolves via stat()
        val symTransport = FakeSftpDownloadTransport(
            lstatHandler = { RemoteFileStat(RemoteEntryKind.SYMLINK, 12L, isSymlink = true) },
            statHandler = { RemoteFileStat(RemoteEntryKind.REGULAR_FILE, 987_654L) }
        )
        val symRes = inspectRemoteFileOnTransport(symTransport, "/data/link.pdf")
        assertTrue(symRes.isSuccess)
        assertEquals(987_654L, symRes.getOrThrow().sizeBytes)
        assertTrue(symRes.getOrThrow().isSymlink)

        // 3. Directory, FIFO/special, and symlink->directory rejected
        for (kind in listOf(RemoteEntryKind.DIRECTORY, RemoteEntryKind.SPECIAL)) {
            val nonReg = FakeSftpDownloadTransport(lstatHandler = { RemoteFileStat(kind, 0L) })
            val res = inspectRemoteFileOnTransport(nonReg, "/data/item")
            assertTrue(res.exceptionOrNull() is DownloadNotRegularFileException)
        }
        val symDir = FakeSftpDownloadTransport(
            lstatHandler = { RemoteFileStat(RemoteEntryKind.SYMLINK, 4L, isSymlink = true) },
            statHandler = { RemoteFileStat(RemoteEntryKind.DIRECTORY, 0L) }
        )
        val symDirRes = inspectRemoteFileOnTransport(symDir, "/data/dirlink")
        assertTrue(symDirRes.exceptionOrNull() is DownloadNotRegularFileException)

        // 4. Missing file and permission denied classification
        val missing = FakeSftpDownloadTransport(
            lstatHandler = { throw SftpException(ChannelSftp.SSH_FX_NO_SUCH_FILE, "no such file") }
        )
        assertEquals(
            RemoteDownloadErrorKind.FILE_NOT_FOUND,
            classifyDownloadError(inspectRemoteFileOnTransport(missing, "/missing.pdf").exceptionOrNull()!!)
        )

        val denied = FakeSftpDownloadTransport(
            lstatHandler = { throw SftpException(ChannelSftp.SSH_FX_PERMISSION_DENIED, "permission denied") }
        )
        assertEquals(
            RemoteDownloadErrorKind.PERMISSION_DENIED,
            classifyDownloadError(inspectRemoteFileOnTransport(denied, "/secret.pdf").exceptionOrNull()!!)
        )

        // 5. Stalled inspect times out and disconnects transport
        val blockLatch = CountDownLatch(1)
        val stalledInspect = FakeSftpDownloadTransport(
            lstatHandler = {
                blockLatch.await(5, TimeUnit.SECONDS)
                RemoteFileStat(RemoteEntryKind.REGULAR_FILE, 10L)
            }
        )
        try {
            val timeoutRes = withTimeout(2_000L) {
                inspectRemoteFileOnTransport(stalledInspect, "/slow.pdf", timeoutMs = 150L)
            }
            assertTrue(timeoutRes.exceptionOrNull() is TimeoutException)
            assertTrue(stalledInspect.disconnected)
        } finally {
            blockLatch.countDown()
        }
    }

    @Test
    fun invalidRemotePathDisconnectsTransportAndCleansUpTargetWithoutOpeningSftp() = runBlocking {
        // 1. inspectRemoteFileOnTransport disconnects transport without connecting on invalid path
        for (badPath in listOf("relative/bad.pdf", "/tmp/../etc/passwd")) {
            val lstatCalls = AtomicInteger(0)
            val transport = FakeSftpDownloadTransport(
                lstatHandler = {
                    lstatCalls.incrementAndGet()
                    RemoteFileStat(RemoteEntryKind.REGULAR_FILE, 10L)
                }
            )
            val res = inspectRemoteFileOnTransport(transport, badPath)
            assertTrue(res.exceptionOrNull() is DownloadInvalidPathException)
            assertTrue("Transport must disconnect on invalid path", transport.disconnected)
            assertEquals(0, lstatCalls.get())
        }

        // 2. downloadRemoteFileOnTransport disconnects transport and cleans up partial target once
        val outputOpened = AtomicInteger(0)
        val cleanupCalls = AtomicInteger(0)
        val dlTransport = FakeSftpDownloadTransport(
            lstatHandler = { RemoteFileStat(RemoteEntryKind.REGULAR_FILE, 0L) }
        )
        val dlRes = downloadRemoteFileOnTransport(
            transport = dlTransport,
            remotePath = "relative/bad.pdf",
            openOutputStream = {
                outputOpened.incrementAndGet()
                null
            },
            onCleanupPartialTarget = { cleanupCalls.incrementAndGet() }
        )
        assertTrue(dlRes.exceptionOrNull() is DownloadInvalidPathException)
        assertTrue("Transport must disconnect on invalid download path", dlTransport.disconnected)
        assertEquals(1, cleanupCalls.get())
        assertEquals(0, outputOpened.get())

        // 3. ShellSession entrypoints reject invalid path BEFORE opening SFTP transport
        val session = ShellSession(id = "invalid-path-test", initialTitle = "test", isSandbox = false)
        val transportOpens = AtomicInteger(0)
        session.sftpDownloadTransportFactoryOverrideForTest = {
            transportOpens.incrementAndGet()
            FakeSftpDownloadTransport(
                lstatHandler = { RemoteFileStat(RemoteEntryKind.REGULAR_FILE, 0L) }
            )
        }
        val inspectRes = session.inspectRemoteFileForDownload("relative/bad.pdf")
        assertTrue(inspectRes.exceptionOrNull() is DownloadInvalidPathException)
        assertEquals(0, transportOpens.get())

        val sessionCleanupCalls = AtomicInteger(0)
        val streamRes = session.downloadRemoteFileStream(
            remotePath = "/tmp/../etc/passwd",
            openOutputStream = { null },
            onCleanupPartialTarget = { sessionCleanupCalls.incrementAndGet() }
        )
        assertTrue(streamRes.exceptionOrNull() is DownloadInvalidPathException)
        assertEquals(1, sessionCleanupCalls.get())
        assertEquals(0, transportOpens.get())
    }

    @Test
    fun downloadRemoteFileOnTransportStreamsMultiChunkEmptyAndCleansPartialOnCancelTimeoutWriteFail() = runBlocking {
        val tempDir = Files.createTempDirectory("ssh_dl_test").toFile()
        try {
            // 1. Multi-chunk (>256 KiB across 32 KiB chunks) byte-exact streaming
            val payload = ByteArray(300 * 1024 + 137) { idx -> (idx * 31 + 7).toByte() }
            val outFile = File(tempDir, "large_报告.pdf")
            val cleanupCalls = AtomicInteger(0)
            val progressPoints = mutableListOf<Pair<Long, Long?>>()
            val okTransport = FakeSftpDownloadTransport(
                lstatHandler = { RemoteFileStat(RemoteEntryKind.REGULAR_FILE, payload.size.toLong()) },
                streamFactory = { ChunkedByteArrayInputStream(payload, maxChunk = 19_000) }
            )
            val okRes = downloadRemoteFileOnTransport(
                transport = okTransport,
                remotePath = "/remote/large_报告.pdf",
                openOutputStream = { FileOutputStream(outFile) },
                onCleanupPartialTarget = {
                    cleanupCalls.incrementAndGet()
                    outFile.delete()
                },
                onProgress = { transferred, total -> progressPoints.add(transferred to total) }
            )
            assertTrue("Expected download success: ${okRes.exceptionOrNull()}", okRes.isSuccess)
            assertEquals(payload.size.toLong(), okRes.getOrThrow().bytesTransferred)
            assertTrue(payload.contentEquals(outFile.readBytes()))
            assertEquals(0, cleanupCalls.get())
            assertTrue(progressPoints.isNotEmpty())
            assertEquals(payload.size.toLong(), progressPoints.last().first)
            assertTrue(okTransport.disconnected)

            // 2. 0-byte regular file succeeds
            val emptyFile = File(tempDir, "empty.txt")
            val emptyTransport = FakeSftpDownloadTransport(
                lstatHandler = { RemoteFileStat(RemoteEntryKind.REGULAR_FILE, 0L) },
                streamFactory = { ByteArrayInputStream(ByteArray(0)) }
            )
            val emptyRes = downloadRemoteFileOnTransport(
                transport = emptyTransport,
                remotePath = "/remote/empty.txt",
                openOutputStream = { FileOutputStream(emptyFile) },
                onCleanupPartialTarget = { emptyFile.delete() }
            )
            assertTrue(emptyRes.isSuccess)
            assertEquals(0L, emptyFile.length())

            // 3. Stalled read times out, disconnects channel BEFORE closing input/output, and removes partial file
            val timeoutEvents = Collections.synchronizedList(mutableListOf<String>())
            val stalledTimeout = StalledDownloadInputStream(
                firstChunk = byteArrayOf(1, 2, 3, 4),
                onClose = { timeoutEvents.add("inputClose") }
            )
            val partialTimeoutFile = File(tempDir, "partial_timeout.pdf")
            val outClosedBeforeCleanup = AtomicBoolean(false)
            val streamClosedFlag = AtomicBoolean(false)
            val timeoutTransport = FakeSftpDownloadTransport(
                lstatHandler = { RemoteFileStat(RemoteEntryKind.REGULAR_FILE, 4096L) },
                streamFactory = { stalledTimeout },
                onDisconnect = { timeoutEvents.add("disconnect") }
            )
            try {
                val timeoutRes = withTimeout(2_000L) {
                    downloadRemoteFileOnTransport(
                        transport = timeoutTransport,
                        remotePath = "/remote/partial_timeout.pdf",
                        openOutputStream = {
                            TrackingOutputStream(FileOutputStream(partialTimeoutFile), streamClosedFlag) {
                                timeoutEvents.add("outputClose")
                            }
                        },
                        onCleanupPartialTarget = {
                            timeoutEvents.add("cleanup")
                            outClosedBeforeCleanup.set(streamClosedFlag.get())
                            partialTimeoutFile.delete()
                        },
                        options = DownloadStreamOptions(inactivityTimeoutMs = 150L, maxTotalTimeoutMs = 2_000L)
                    )
                }
                assertTrue(timeoutRes.exceptionOrNull() is TimeoutException)
                assertTrue("OutputStream must close before cleanup", outClosedBeforeCleanup.get())
                assertEquals(
                    listOf("disconnect", "inputClose", "outputClose", "cleanup"),
                    timeoutEvents
                )
                assertFalse("Partial timeout file must be removed", partialTimeoutFile.exists())
                assertTrue(timeoutTransport.disconnected)
            } finally {
                stalledTimeout.releaseLatch.countDown()
            }

            // 4. Active cancellation mid-stream disconnects transport, closes output stream, and deletes partial file
            val stalledCancel = StalledDownloadInputStream(firstChunk = byteArrayOf(5, 6, 7, 8))
            val partialCancelFile = File(tempDir, "partial_cancel.pdf")
            val cancelClosedFlag = AtomicBoolean(false)
            val cancelClosedBeforeCleanup = AtomicBoolean(false)
            val cancelTransport = FakeSftpDownloadTransport(
                lstatHandler = { RemoteFileStat(RemoteEntryKind.REGULAR_FILE, 4096L) },
                streamFactory = { stalledCancel }
            )
            try {
                val job = launch(Dispatchers.Default) {
                    downloadRemoteFileOnTransport(
                        transport = cancelTransport,
                        remotePath = "/remote/partial_cancel.pdf",
                        openOutputStream = {
                            TrackingOutputStream(FileOutputStream(partialCancelFile), cancelClosedFlag)
                        },
                        onCleanupPartialTarget = {
                            cancelClosedBeforeCleanup.set(cancelClosedFlag.get())
                            partialCancelFile.delete()
                        },
                        options = DownloadStreamOptions(inactivityTimeoutMs = 30_000L, maxTotalTimeoutMs = 60_000L)
                    )
                }
                assertTrue(stalledCancel.secondReadEntered.await(2, TimeUnit.SECONDS))
                job.cancel()
                withTimeout(2_000L) { job.join() }
                assertTrue(job.isCancelled)
                assertTrue("OutputStream must close before cleanup on cancel", cancelClosedBeforeCleanup.get())
                assertFalse("Partial cancelled file must be removed", partialCancelFile.exists())
                assertTrue(cancelTransport.disconnected)
            } finally {
                stalledCancel.releaseLatch.countDown()
            }

            // 5. Destination write failure cleans up partial file
            val writeFailFile = File(tempDir, "write_fail.pdf")
            val writeFailTransport = FakeSftpDownloadTransport(
                lstatHandler = { RemoteFileStat(RemoteEntryKind.REGULAR_FILE, 100L) },
                streamFactory = { ByteArrayInputStream(ByteArray(100)) }
            )
            val writeFailRes = downloadRemoteFileOnTransport(
                transport = writeFailTransport,
                remotePath = "/remote/write_fail.pdf",
                openOutputStream = {
                    val backing = FileOutputStream(writeFailFile)
                    object : OutputStream() {
                        override fun write(b: Int) = throw IOException("Disk full")
                        override fun write(b: ByteArray, off: Int, len: Int) = throw IOException("Disk full")
                        override fun close() = backing.close()
                    }
                },
                onCleanupPartialTarget = { writeFailFile.delete() }
            )
            assertTrue(writeFailRes.exceptionOrNull() is DownloadDestinationWriteException)
            assertFalse("Partial file must be deleted on write failure", writeFailFile.exists())
            // 6. Oversized file maps to non-retryable FILE_TOO_LARGE
            val tooLargeTransport = FakeSftpDownloadTransport(
                lstatHandler = { RemoteFileStat(RemoteEntryKind.REGULAR_FILE, 2048L) }
            )
            val tooLargeFile = File(tempDir, "too_large.pdf")
            val tooLargeRes = downloadRemoteFileOnTransport(
                transport = tooLargeTransport,
                remotePath = "/remote/too_large.pdf",
                openOutputStream = { FileOutputStream(tooLargeFile) },
                onCleanupPartialTarget = { tooLargeFile.delete() },
                options = DownloadStreamOptions(maxBytes = 1024L)
            )
            val tooLargeErr = tooLargeRes.exceptionOrNull()
            assertTrue(tooLargeErr is DownloadFileTooLargeException)
            val tooLargeKind = classifyDownloadError(tooLargeErr!!)
            assertEquals(RemoteDownloadErrorKind.FILE_TOO_LARGE, tooLargeKind)
            assertFalse(isRetryableDownloadFailure(tooLargeKind))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun shellSessionEnforcesConnectionStateHiddenPromptAndStreamsViaTransportOverride() = runBlocking {
        val signaled = mutableListOf<String>()
        val path = "/Users/xxb/我的 文档/spec.pdf"
        val b64 = Base64.getEncoder().encodeToString(path.toByteArray(Charsets.UTF_8))
        val osc = "\u001B]777;duoshell;download;$b64\u0007"

        // 1. Sandbox and non-connected sessions ignore OSC 777 download signals and refuse SFTP calls
        val sandbox = ShellSession(
            initialTitle = "local",
            isSandbox = true,
            onFileDownloadRequested = { _, p -> signaled.add(p) }
        )
        sandbox.emulator.processText(osc)
        assertFalse(sandbox.canDownloadRemoteFiles())
        assertTrue(sandbox.inspectRemoteFileForDownload(path).exceptionOrNull() is DownloadNotConnectedException)

        val profile = HostProfile(id = "h1", alias = "mac", host = "192.0.2.10", username = "xxb")
        val remote = ShellSession(
            initialTitle = "mac",
            isSandbox = false,
            hostProfile = profile,
            onFileDownloadRequested = { _, p -> signaled.add(p) }
        )
        for (st in listOf(ConnectionState.DISCONNECTED, ConnectionState.CONNECTING, ConnectionState.ERROR)) {
            remote.updateState(st)
            remote.emulator.processText(osc)
            assertFalse(remote.canDownloadRemoteFiles())
        }
        assertTrue(signaled.isEmpty())

        // 2. Connected session with hidden prompt active suppresses OSC 777 download signal
        remote.updateState(ConnectionState.CONNECTED)
        val payload = "%PDF-1.7\n你好世界".toByteArray(Charsets.UTF_8)
        remote.sftpDownloadTransportFactoryOverrideForTest = {
            FakeSftpDownloadTransport(
                lstatHandler = { RemoteFileStat(RemoteEntryKind.REGULAR_FILE, payload.size.toLong()) },
                streamFactory = { ByteArrayInputStream(payload) }
            )
        }
        assertTrue(remote.canDownloadRemoteFiles())

        val promptJob = launch(Dispatchers.Default) {
            remote.promptInTerminal("Password: ", echoInput = false)
        }
        withTimeout(2_000L) {
            while (!remote.isHiddenPromptActive) {
                delay(10L)
            }
        }
        remote.emulator.processText(osc)
        assertTrue("Hidden prompt must suppress download signals", signaled.isEmpty())
        remote.sendBytes("\r".toByteArray(Charsets.US_ASCII))
        withTimeout(2_000L) { promptJob.join() }

        // 3. Connected session delivers signal and streams via SFTP transport
        remote.emulator.processText(osc)
        assertEquals(listOf(path), signaled)

        val tempDir = Files.createTempDirectory("session_dl_test").toFile()
        try {
            val outFile = File(tempDir, "spec.pdf")
            val dlRes = remote.downloadRemoteFileStream(
                remotePath = path,
                openOutputStream = { FileOutputStream(outFile) },
                onCleanupPartialTarget = { outFile.delete() }
            )
            assertTrue(dlRes.isSuccess)
            assertTrue(payload.contentEquals(outFile.readBytes()))

            // 4. Transport setup failure (disconnected or factory error) still invokes partial target cleanup
            val orphanFile = File(tempDir, "orphan_setup_fail.pdf").apply { writeBytes(byteArrayOf()) }
            assertTrue(orphanFile.exists())
            remote.sftpDownloadTransportFactoryOverrideForTest = {
                throw DownloadSftpUnavailableException("SFTP channel open failed")
            }
            val setupFailRes = remote.downloadRemoteFileStream(
                remotePath = path,
                openOutputStream = { FileOutputStream(orphanFile) },
                onCleanupPartialTarget = { orphanFile.delete() }
            )
            assertTrue(setupFailRes.exceptionOrNull() is DownloadSftpUnavailableException)
            assertFalse("Orphan destination must be deleted when transport setup fails", orphanFile.exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun coordinatorEnforcesConfirmationSingleFlightCooldownAndLifecycle() = runBlocking {
        val tempDir = Files.createTempDirectory("coord_dl_test").toFile()
        val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val profile = HostProfile(id = "h1", alias = "mac", host = "192.0.2.10", username = "xxb")
            val activeSession = ShellSession(initialTitle = "mac", isSandbox = false, hostProfile = profile)
            val bgSession = ShellSession(initialTitle = "other", isSandbox = false, hostProfile = profile)
            activeSession.updateState(ConnectionState.CONNECTED)
            bgSession.updateState(ConnectionState.CONNECTED)

            val pdfBytes = ("%PDF-1.7\n" + "内容".repeat(4096)).toByteArray(Charsets.UTF_8)
            activeSession.sftpDownloadTransportFactoryOverrideForTest = {
                FakeSftpDownloadTransport(
                    lstatHandler = { RemoteFileStat(RemoteEntryKind.REGULAR_FILE, pdfBytes.size.toLong()) },
                    streamFactory = { ChunkedByteArrayInputStream(pdfBytes, maxChunk = 16_384) }
                )
            }
            bgSession.sftpDownloadTransportFactoryOverrideForTest = {
                FakeSftpDownloadTransport(
                    lstatHandler = { RemoteFileStat(RemoteEntryKind.REGULAR_FILE, 10L) },
                    streamFactory = { ByteArrayInputStream(ByteArray(10)) }
                )
            }

            var foreground = true
            var activeId = activeSession.id
            val fakeClock = AtomicLong(10_000L)
            val sessionsById = mapOf(activeSession.id to activeSession, bgSession.id to bgSession)
            val coordinator = RemoteFileDownloadCoordinator(
                scope = testScope,
                deps = RemoteFileDownloadDeps(
                    activeSessionIdProvider = { activeId },
                    isAppInForegroundProvider = { foreground },
                    sessionByIdProvider = { sessionsById[it] },
                    openOutputStream = { ref -> FileOutputStream((ref as FileDownloadTarget).file) },
                    deletePartialTarget = { ref -> (ref as FileDownloadTarget).file.delete() },
                    clockMs = { fakeClock.get() },
                    dismissCooldownMs = 1_500L
                )
            )

            // 1. Background app & background session signals are ignored
            foreground = false
            coordinator.onRemoteDownloadSignal(activeSession, "/tmp/ignored.pdf")
            assertNull(coordinator.state.value)
            foreground = true
            coordinator.onRemoteDownloadSignal(bgSession, "/tmp/bg.pdf")
            assertNull(coordinator.state.value)

            // 2. Active signal triggers inspection -> awaiting confirmation (zero download before user confirms)
            val remotePath = "/Users/xxb/文档/季度 报告.pdf"
            coordinator.onRemoteDownloadSignal(activeSession, remotePath)
            withTimeout(2_000L) {
                while (true) {
                    val phase = coordinator.state.value?.phase as? RemoteFileDownloadPhase.AwaitingConfirmation
                    if (phase != null && !phase.inspectingMetadata) break
                    delay(10L)
                }
            }
            val pending = coordinator.state.value!!
            assertEquals("季度 报告.pdf", pending.fileName)
            assertEquals("application/pdf", pending.mimeType)
            val awaiting = pending.phase as RemoteFileDownloadPhase.AwaitingConfirmation
            assertEquals(pdfBytes.size.toLong(), awaiting.fileSizeBytes)

            // 3. Single-flight gate: burst signal does NOT overwrite pending dialog and increments suppressedBurstCount
            coordinator.onRemoteDownloadSignal(activeSession, "/Users/xxb/other.pdf")
            assertEquals(remotePath, coordinator.state.value?.remotePath)
            assertEquals(1, coordinator.state.value?.suppressedBurstCount)

            // 4. SAF cancel (null destination) returns to AwaitingConfirmation cleanly
            val createReq = coordinator.beginSavePicker(pending.requestId)
            assertNotNull(createReq)
            assertEquals("季度 报告.pdf", createReq!!.fileName)
            assertEquals("application/pdf", createReq.mimeType)
            coordinator.onSaveDestinationPicked(pending.requestId, null)
            val afterCancel = coordinator.state.value?.phase as RemoteFileDownloadPhase.AwaitingConfirmation
            assertFalse(afterCancel.awaitingSavePicker)

            // 5. Confirm destination -> streams exact bytes -> Completed -> Open fail keeps dialog, Open ok dismisses
            val saveReq = coordinator.beginSavePicker(pending.requestId)
            assertNotNull(saveReq)
            val destTarget = FileDownloadTarget(File(tempDir, "季度 报告.pdf"))
            coordinator.onSaveDestinationPicked(pending.requestId, destTarget)
            withTimeout(2_000L) {
                while (coordinator.state.value?.phase !is RemoteFileDownloadPhase.Completed) {
                    delay(10L)
                }
            }
            val completed = coordinator.state.value!!.phase as RemoteFileDownloadPhase.Completed
            assertEquals(pdfBytes.size.toLong(), completed.bytesTransferred)
            assertTrue(pdfBytes.contentEquals(destTarget.file.readBytes()))

            coordinator.onOpenDocumentResult(pending.requestId, opened = false)
            assertTrue((coordinator.state.value!!.phase as RemoteFileDownloadPhase.Completed).openFailed)
            coordinator.onOpenDocumentResult(pending.requestId, opened = true)
            assertNull(coordinator.state.value)

            // 6. Post-dismiss cooldown blocks immediate burst, then re-opens after clock advances; stale pick cleans up
            coordinator.cancelOrDismiss()
            coordinator.onRemoteDownloadSignal(activeSession, "/tmp/spam.pdf")
            assertNull(coordinator.state.value)
            fakeClock.addAndGet(2_000L)
            coordinator.onRemoteDownloadSignal(activeSession, "/tmp/second.pdf")
            assertNotNull(coordinator.state.value)
            val staleId = coordinator.state.value!!.requestId
            coordinator.cancelOrDismiss()
            val staleFile = File(tempDir, "orphaned.pdf").apply { writeBytes(byteArrayOf()) }
            assertTrue(staleFile.exists())
            coordinator.onSaveDestinationPicked(staleId, FileDownloadTarget(staleFile))
            withTimeout(2_000L) {
                while (staleFile.exists()) {
                    delay(10L)
                }
            }
        } finally {
            testScope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun dsGetScriptEmitsValidOsc777DirectlyAndInsideTmuxOrScreenAndRejectsNonRegularFiles() {
        val scriptFile = resolveSdGetScriptFile()
        assertTrue("Expected executable scripts/ds-get at ${scriptFile.absolutePath}", scriptFile.isFile)

        val tempDir = Files.createTempDirectory("sd_get_test").toFile()
        try {
            val subDir = File(tempDir, "中文 目录").apply { mkdirs() }
            val pdfFile = File(subDir, "测试 报告.pdf").apply {
                writeBytes("%PDF-1.4\n".toByteArray(Charsets.UTF_8))
            }
            val expectedCanonical = pdfFile.canonicalPath

            val modes = listOf(
                emptyMap<String, String>(),
                mapOf("TMUX" to "/tmp/tmux-1000/default,1,0"),
                mapOf("STY" to "1234.pts-0.host")
            )
            for (extraEnv in modes) {
                val pb = ProcessBuilder("/bin/sh", scriptFile.absolutePath, pdfFile.absolutePath)
                pb.environment().remove("TMUX")
                pb.environment().remove("STY")
                pb.environment().putAll(extraEnv)
                val proc = pb.start()
                val stdoutBytes = proc.inputStream.readBytes()
                val stderrText = proc.errorStream.bufferedReader().readText()
                val exit = proc.waitFor()
                assertEquals("ds-get failed for env=$extraEnv stderr=$stderrText", 0, exit)

                val received = mutableListOf<String>()
                val term = TerminalEmulator(initialCols = 40, initialRows = 4)
                term.onFileDownloadRequested = { received.add(it) }
                term.processBytes(stdoutBytes)
                assertEquals("Expected decoded canonical path for env=$extraEnv", listOf(expectedCanonical), received)
            }

            // Directory, missing file, and filename ending with trailing newline must exit non-zero without output
            val siblingNormal = File(subDir, "report.pdf").apply { writeBytes(byteArrayOf(1)) }
            val trailingNewlineFile = File(subDir, "report.pdf\n").apply { writeBytes(byteArrayOf(2)) }
            assertTrue(siblingNormal.exists())
            assertTrue(trailingNewlineFile.exists())
            for (badArg in listOf(
                subDir.absolutePath,
                File(subDir, "missing.pdf").absolutePath,
                trailingNewlineFile.absolutePath
            )) {
                val proc = ProcessBuilder("/bin/sh", scriptFile.absolutePath, badArg).start()
                val out = proc.inputStream.readBytes()
                val exit = proc.waitFor()
                assertTrue("Expected non-zero exit for $badArg", exit != 0)
                assertEquals(0, out.size)
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun resolveSdGetScriptFile(): File {
        val candidates = listOf(
            File("scripts/ds-get"),
            File("../scripts/ds-get")
        )
        return candidates.firstOrNull { it.isFile } ?: candidates.first()
    }

    private class FakeSftpDownloadTransport(
        private val lstatHandler: (String) -> RemoteFileStat,
        private val statHandler: (String) -> RemoteFileStat = lstatHandler,
        private val streamFactory: (String) -> InputStream = { ByteArrayInputStream(ByteArray(0)) },
        private val onDisconnect: () -> Unit = {}
    ) : SftpDownloadTransport {
        @Volatile
        var disconnected = false

        override fun connect(timeoutMs: Int) = Unit

        override fun lstat(remotePath: String): RemoteFileStat = lstatHandler(remotePath)

        override fun stat(remotePath: String): RemoteFileStat = statHandler(remotePath)

        override fun openReadStream(remotePath: String): InputStream = streamFactory(remotePath)

        override fun disconnect() {
            disconnected = true
            onDisconnect()
        }
    }

    private class ChunkedByteArrayInputStream(
        private val data: ByteArray,
        private val maxChunk: Int
    ) : InputStream() {
        private var pos = 0

        override fun read(): Int = if (pos < data.size) data[pos++].toInt() and 0xFF else -1

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (pos >= data.size) return -1
            val count = minOf(len, maxChunk, data.size - pos)
            System.arraycopy(data, pos, b, off, count)
            pos += count
            return count
        }
    }

    private class StalledDownloadInputStream(
        private val firstChunk: ByteArray,
        private val onClose: () -> Unit = {}
    ) : InputStream() {
        private var sentFirst = false
        val secondReadEntered = CountDownLatch(1)
        val releaseLatch = CountDownLatch(1)

        override fun read(): Int {
            val single = ByteArray(1)
            val n = read(single, 0, 1)
            return if (n < 0) -1 else single[0].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (!sentFirst) {
                sentFirst = true
                val n = minOf(len, firstChunk.size)
                System.arraycopy(firstChunk, 0, b, off, n)
                return n
            }
            secondReadEntered.countDown()
            releaseLatch.await(5, TimeUnit.SECONDS)
            return -1
        }

        override fun close() {
            onClose()
        }
    }

    private class TrackingOutputStream(
        private val delegate: OutputStream,
        private val closedFlag: AtomicBoolean,
        private val onClose: () -> Unit = {}
    ) : OutputStream() {
        override fun write(b: Int) = delegate.write(b)

        override fun write(b: ByteArray, off: Int, len: Int) = delegate.write(b, off, len)

        override fun flush() = delegate.flush()

        override fun close() {
            delegate.close()
            closedFlag.set(true)
            onClose()
        }
    }
}
