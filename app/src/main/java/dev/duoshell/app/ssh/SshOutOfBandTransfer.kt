/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import android.content.Context
import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Properties
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val DEFAULT_OUT_OF_BAND_OUTPUT_BYTES = 32 * 1024
internal const val MAX_OUT_OF_BAND_OUTPUT_BYTES = 1024 * 1024
private const val MIN_OUT_OF_BAND_OUTPUT_BYTES = 1024
private const val OUT_OF_BAND_READ_CHUNK_BYTES = 8 * 1024
private const val OUT_OF_BAND_STDIN_CHUNK_BYTES = 8 * 1024
private const val MAX_SANDBOX_SKETCH_CACHE_FILES = 20
private const val MAX_RECENT_UPLOADED_PATHS = 5
private const val OBSERVE_DETACH_CTRL_BACKSLASH = 0x1C
private const val OBSERVE_MIN_COLS = 20
private const val OBSERVE_MAX_COLS = 400
private const val OBSERVE_MIN_ROWS = 6
private const val OBSERVE_MAX_ROWS = 200
private const val OBSERVE_CLOSE_WAIT_STEP_MS = 20L
private const val OBSERVE_CLOSE_WAIT_MAX_STEPS = 15

internal data class BidirectionalExecChannel(
    val stdout: InputStream,
    val stdin: OutputStream,
    val close: () -> Unit
)

internal fun rethrowIfFatal(error: Throwable) {
    when (error) {
        is CancellationException -> throw error
        is Error -> throw error
    }
}

internal fun sanitizeSketchFileStem(rawStem: String): String {
    val cleaned = rawStem
        .trim()
        .replace(Regex("[^A-Za-z0-9_-]+"), "_")
        .trim('_')
    return cleaned.take(64).trim('_').ifEmpty { "sketch" }
}

/**
 * Builds a POSIX `/bin/sh -c '<inner>'` upload command that works even when the remote account's
 * login shell is non-POSIX (such as `fish`): `<inner>` contains zero single quotes or backslashes
 * (because `fish` interprets `\'` and `\\` inside `'...'` while POSIX `sh` does not). The inner
 * script enforces `umask 077`, verifies directory ownership & `0700` permissions without following
 * symlinks (falling back to atomic `mktemp -d` if the shared path was pre-created untrusted/777),
 * writes the PNG with `0600` mode, and aborts on failure.
 */
internal fun buildRemoteSketchUploadCommand(rawStem: String): String =
    buildRemoteFileUploadCommand("${sanitizeSketchFileStem(rawStem)}.png")

internal fun drainOutOfBandStream(
    stream: InputStream,
    dest: ByteArrayOutputStream,
    limitBytes: Int,
    tmp: ByteArray
): Boolean {
    var readAny = false
    var canContinue = true
    while (canContinue) {
        val avail = runCatching { stream.available() }.getOrDefault(0)
        val n = if (avail > 0) {
            runCatching { stream.read(tmp, 0, minOf(tmp.size, avail)) }.getOrDefault(-1)
        } else {
            -1
        }
        if (n <= 0) {
            canContinue = false
        } else {
            readAny = true
            val remaining = limitBytes - dest.size()
            if (remaining > 0) {
                dest.write(tmp, 0, minOf(n, remaining))
            }
        }
    }
    return readAny
}

internal suspend fun <T> runOutOfBandInteractiveExecOnChannel(
    exec: ChannelExec,
    timeoutMs: Long = HERDR_READER_SSH_TIMEOUT_MS,
    block: suspend (BidirectionalExecChannel) -> Result<T>
): Result<T> = withContext(Dispatchers.IO) {
    val safeTimeoutMs = timeoutMs.coerceAtLeast(250L)
    val connectTimeoutMs = safeTimeoutMs.coerceAtMost(10_000L).toInt()
    coroutineScope {
        val timedOut = AtomicBoolean(false)
        val finishedNormally = AtomicBoolean(false)
        val scopeJob = coroutineContext[Job]
        val watchdogJob = OutOfBandExecSupport.launchWatchdog(this, exec, safeTimeoutMs, timedOut, finishedNormally)
        val cancelHandle = scopeJob?.invokeOnCompletion { cause ->
            if (cause != null) {
                runCatching { exec.disconnect() }
            }
        }
        try {
            val outcome = runCatching {
                ensureActive()
                exec.setPty(false)
                val stdoutStream = exec.inputStream
                val stdinStream = exec.outputStream
                exec.connect(connectTimeoutMs)
                ensureActive()

                val channel = BidirectionalExecChannel(
                    stdout = stdoutStream,
                    stdin = stdinStream,
                    close = {
                        runCatching { stdinStream.close() }
                        runCatching { exec.disconnect() }
                    }
                )
                val result = block(channel)
                finishedNormally.set(true)
                result
            }
            outcome.getOrElse { error ->
                rethrowIfFatal(error)
                OutOfBandExecSupport.classifyInteractiveExecFailure(
                    error = error,
                    timedOut = timedOut.get(),
                    scopeCancelled = scopeJob?.isCancelled == true,
                    safeTimeoutMs = safeTimeoutMs
                )
            }
        } finally {
            finishedNormally.set(true)
            cancelHandle?.dispose()
            watchdogJob.cancel()
            // Never disconnect `ssh` (`jschSession`); only close the transient exec channel
            runCatching { exec.disconnect() }
        }
    }
}

internal suspend fun execOutOfBandOnChannel(
    exec: ChannelExec,
    stdinBytes: ByteArray? = null,
    timeoutMs: Long = 12_000L,
    maxOutputBytes: Int = DEFAULT_OUT_OF_BAND_OUTPUT_BYTES
): Result<String> = withContext(Dispatchers.IO) {
    val safeTimeoutMs = timeoutMs.coerceAtLeast(250L)
    val safeMaxStdoutBytes = maxOutputBytes.coerceIn(MIN_OUT_OF_BAND_OUTPUT_BYTES, MAX_OUT_OF_BAND_OUTPUT_BYTES)
    coroutineScope {
        val timedOut = AtomicBoolean(false)
        val finishedNormally = AtomicBoolean(false)
        val scopeJob = coroutineContext[Job]
        val watchdogJob = OutOfBandExecSupport.launchWatchdog(this, exec, safeTimeoutMs, timedOut, finishedNormally)
        try {
            val outcome = runCatching {
                OutOfBandExecSupport.executeChannelCommand(
                    ChannelExecRequest(
                        exec = exec,
                        stdinBytes = stdinBytes,
                        safeTimeoutMs = safeTimeoutMs,
                        safeMaxStdoutBytes = safeMaxStdoutBytes,
                        timedOut = timedOut,
                        finishedNormally = finishedNormally
                    )
                )
            }
            outcome.getOrElse { error ->
                rethrowIfFatal(error)
                OutOfBandExecSupport.classifyExecFailure(
                    error = error,
                    timedOut = timedOut.get(),
                    scopeCancelled = scopeJob?.isCancelled == true,
                    safeTimeoutMs = safeTimeoutMs
                )
            }
        } finally {
            finishedNormally.set(true)
            watchdogJob.cancel()
            // Never disconnect `ssh` (`jschSession`); only close the transient exec channel
            runCatching { exec.disconnect() }
        }
    }
}

internal suspend fun streamOutOfBandPtyOnChannel(
    exec: ChannelExec,
    connectTimeoutMs: Int = 6_000,
    onChunk: (ByteArray, Int) -> Unit
): Result<Unit> = withContext(Dispatchers.IO) {
    val safeTimeoutMs = connectTimeoutMs.coerceIn(500, 15_000)
    val detached = AtomicBoolean(false)
    var stdinStream: OutputStream? = null
    val scopeJob = coroutineContext[Job]
    val cancelHandle = scopeJob?.invokeOnCompletion { cause ->
        if (cause != null) {
            SessionIoPool.scope.launch {
                OutOfBandExecSupport.detachObserveChannel(exec, stdinStream, detached)
            }
        }
    }
    try {
        val outcome = runCatching {
            ensureActive()
            val stdoutStream = exec.inputStream
            stdinStream = exec.outputStream
            exec.connect(safeTimeoutMs)
            ensureActive()

            val buf = ByteArray(OUT_OF_BAND_READ_CHUNK_BYTES)
            while (currentCoroutineContext().isActive) {
                val readLen = stdoutStream.read(buf)
                if (readLen < 0) break
                if (readLen > 0) {
                    onChunk(buf, readLen)
                }
            }
            currentCoroutineContext().ensureActive()
            val exitCode = OutOfBandExecSupport.awaitClosedExitStatus(exec)
            if (exitCode == 0) {
                Result.success(Unit)
            } else {
                Result.failure(IllegalStateException("Observe stream exited with status $exitCode"))
            }
        }
        outcome.getOrElse { error ->
            rethrowIfFatal(error)
            if (scopeJob?.isCancelled == true) {
                throw CancellationException("Out-of-band PTY stream cancelled", error)
            }
            Result.failure(error)
        }
    } finally {
        cancelHandle?.dispose()
        OutOfBandExecSupport.detachObserveChannel(exec, stdinStream, detached)
    }
}

internal fun pruneSketchCache(dir: File, maxFiles: Int = MAX_SANDBOX_SKETCH_CACHE_FILES, keepFile: File? = null) {
    val safeMax = maxFiles.coerceAtLeast(1)
    val pngs = dir.listFiles { file ->
        file.isFile && file.name.endsWith(".png", ignoreCase = true)
    } ?: return
    if (pngs.size <= safeMax) return
    val candidates = pngs
        .filter { keepFile == null || it.absolutePath != keepFile.absolutePath }
        .sortedWith(compareBy<File> { it.lastModified() }.thenBy { it.name })
    val toDelete = (pngs.size - safeMax).coerceAtMost(candidates.size)
    for (i in 0 until toDelete) {
        runCatching { candidates[i].delete() }
    }
}

internal fun prependRecentPath(
    existing: List<String>,
    newPath: String,
    maxCount: Int = MAX_RECENT_UPLOADED_PATHS
): List<String> {
    val clean = newPath.trim()
    return if (clean.isEmpty()) {
        existing
    } else {
        (listOf(clean) + existing.filterNot { it == clean }).take(maxCount.coerceAtLeast(1))
    }
}

internal class ChannelExecRequest(
    val exec: ChannelExec,
    val stdinBytes: ByteArray?,
    val safeTimeoutMs: Long,
    val safeMaxStdoutBytes: Int,
    val timedOut: AtomicBoolean,
    val finishedNormally: AtomicBoolean
) {
    val connectTimeoutMs: Int = safeTimeoutMs.coerceAtMost(10_000L).toInt()
}

internal object OutOfBandExecSupport {
    fun launchWatchdog(
        scope: CoroutineScope,
        exec: ChannelExec,
        safeTimeoutMs: Long,
        timedOut: AtomicBoolean,
        finishedNormally: AtomicBoolean
    ): Job = scope.launch(
        context = Dispatchers.Default,
        start = CoroutineStart.UNDISPATCHED
    ) {
        try {
            delay(safeTimeoutMs)
            timedOut.set(true)
            runCatching { exec.disconnect() }
        } catch (e: CancellationException) {
            if (!finishedNormally.get()) {
                runCatching { exec.disconnect() }
            }
            throw e
        }
    }

    suspend fun executeChannelCommand(req: ChannelExecRequest): Result<String> {
        val exec = req.exec
        currentCoroutineContext().ensureActive()
        val stdoutStream = exec.inputStream
        val stderrStream = exec.errStream
        val stdinStream = if (req.stdinBytes != null) exec.outputStream else null
        exec.connect(req.connectTimeoutMs)
        currentCoroutineContext().ensureActive()

        if (req.stdinBytes != null && stdinStream != null) {
            writeStdin(stdinStream, req.stdinBytes, req.timedOut, req.safeTimeoutMs)
        }
        currentCoroutineContext().ensureActive()

        val outputs = if (req.timedOut.get()) {
            null
        } else {
            collectOutput(exec, stdoutStream, stderrStream, req.safeMaxStdoutBytes, req.timedOut)
        }
        return if (outputs == null) {
            Result.failure(TimeoutException("Out-of-band SSH command timed out after ${req.safeTimeoutMs}ms"))
        } else {
            val (stdoutStr, stderrStr) = outputs
            val exitCode = exec.exitStatus
            req.finishedNormally.set(true)
            if (exitCode == 0) {
                Result.success(stdoutStr)
            } else {
                val detail = stderrStr.ifBlank { "Remote command exited with status $exitCode" }
                Result.failure(IllegalStateException(detail))
            }
        }
    }

    suspend fun writeStdin(
        stdinStream: OutputStream,
        stdinBytes: ByteArray,
        timedOut: AtomicBoolean,
        safeTimeoutMs: Long
    ) {
        try {
            var offset = 0
            while (offset < stdinBytes.size) {
                if (timedOut.get()) {
                    throw TimeoutException("Out-of-band SSH stdin write timed out after ${safeTimeoutMs}ms")
                }
                currentCoroutineContext().ensureActive()
                val chunkLen = minOf(OUT_OF_BAND_STDIN_CHUNK_BYTES, stdinBytes.size - offset)
                stdinStream.write(stdinBytes, offset, chunkLen)
                offset += chunkLen
            }
            if (stdinBytes.isNotEmpty()) {
                stdinStream.flush()
            }
        } finally {
            // Close immediately so remote `cat` receives EOF and exits cleanly
            runCatching { stdinStream.close() }
        }
    }

    suspend fun collectOutput(
        exec: ChannelExec,
        stdoutStream: InputStream,
        stderrStream: InputStream,
        maxStdoutBytes: Int,
        timedOut: AtomicBoolean
    ): Pair<String, String>? {
        val stdoutBuf = ByteArrayOutputStream()
        val stderrBuf = ByteArrayOutputStream()
        val tmp = ByteArray(OUT_OF_BAND_READ_CHUNK_BYTES)
        var completed = false

        while (!timedOut.get() && !completed) {
            val readOut = drainOutOfBandStream(stdoutStream, stdoutBuf, maxStdoutBytes, tmp)
            val readErr = drainOutOfBandStream(stderrStream, stderrBuf, DEFAULT_OUT_OF_BAND_OUTPUT_BYTES, tmp)
            if (timedOut.get()) break
            currentCoroutineContext().ensureActive()
            if (exec.isClosed) {
                drainOutOfBandStream(stdoutStream, stdoutBuf, maxStdoutBytes, tmp)
                drainOutOfBandStream(stderrStream, stderrBuf, DEFAULT_OUT_OF_BAND_OUTPUT_BYTES, tmp)
                completed = true
            } else if (!readOut && !readErr) {
                delay(20L)
            }
        }
        return if (timedOut.get()) {
            null
        } else {
            stdoutBuf.toString(Charsets.UTF_8.name()) to stderrBuf.toString(Charsets.UTF_8.name()).trim()
        }
    }

    fun <T> classifyInteractiveExecFailure(
        error: Throwable,
        timedOut: Boolean,
        scopeCancelled: Boolean,
        safeTimeoutMs: Long
    ): Result<T> = when {
        timedOut -> Result.failure(
            TimeoutException("Out-of-band interactive SSH command timed out after ${safeTimeoutMs}ms")
        )
        scopeCancelled -> throw CancellationException("Out-of-band interactive SSH command cancelled", error)
        else -> Result.failure(error)
    }

    fun classifyExecFailure(
        error: Throwable,
        timedOut: Boolean,
        scopeCancelled: Boolean,
        safeTimeoutMs: Long
    ): Result<String> = when {
        timedOut -> Result.failure(TimeoutException("Out-of-band SSH command timed out after ${safeTimeoutMs}ms"))
        scopeCancelled -> throw CancellationException("Out-of-band SSH command cancelled", error)
        else -> Result.failure(error)
    }

    fun detachObserveChannel(exec: ChannelExec, stdinStream: OutputStream?, detached: AtomicBoolean) {
        if (!detached.compareAndSet(false, true)) return
        runCatching {
            stdinStream?.write(OBSERVE_DETACH_CTRL_BACKSLASH)
            stdinStream?.flush()
        }
        runCatching { stdinStream?.close() }
        runCatching { exec.disconnect() }
    }

    suspend fun awaitClosedExitStatus(exec: ChannelExec): Int {
        var steps = 0
        while (!exec.isClosed && steps < OBSERVE_CLOSE_WAIT_MAX_STEPS) {
            delay(OBSERVE_CLOSE_WAIT_STEP_MS)
            steps++
        }
        return exec.exitStatus
    }

    fun openConnectedExecChannel(session: ShellSession, notConnectedMessage: String): Result<ChannelExec> {
        val ssh = session.jschSession
        return if (session.state.value != ConnectionState.CONNECTED || ssh == null || !ssh.isConnected) {
            Result.failure(IllegalStateException(notConnectedMessage))
        } else {
            openExecChannel(ssh)
        }
    }

    fun openExecChannel(ssh: Session): Result<ChannelExec> = runCatching {
        ssh.openChannel("exec") as? ChannelExec
            ?: error("Failed to open SSH exec channel")
    }.onFailure(::rethrowIfFatal)
}

/**
 * Coordinates out-of-band SSH channel execution (`ChannelExec`, PTY observe streams), SFTP file
 * downloads, and raw/sketch file uploads on behalf of a [ShellSession] without disturbing the
 * interactive `ChannelShell`.
 */
internal class SessionTransferController(
    private val session: ShellSession
) {
    fun canUploadFiles(): Boolean {
        val current = session.state.value
        val ssh = session.jschSession
        return current == ConnectionState.SANDBOX ||
            (
                current == ConnectionState.CONNECTED &&
                    (
                        (ssh != null && ssh.isConnected) ||
                            session.execOutOfBandStreamOverrideForTest != null
                        )
                )
    }

    fun canDownloadRemoteFiles(): Boolean {
        val isConnectedState = session.state.value == ConnectionState.CONNECTED
        val active = session.activeTransportSession
        return isConnectedState &&
            (
                (active != null && active.isConnected && active.supportsSftpDownload) ||
                    session.sftpDownloadTransportFactoryOverrideForTest != null
                )
    }

    suspend fun inspectRemoteFileForDownload(
        remotePath: String,
        timeoutMs: Long = DEFAULT_DOWNLOAD_INSPECT_TIMEOUT_MS
    ): Result<RemoteFileMetadata> = withContext(Dispatchers.IO) {
        if (validateRemoteDownloadPath(remotePath) == null) {
            Result.failure(DownloadInvalidPathException())
        } else {
            openSftpDownloadTransport().fold(
                onSuccess = { transport ->
                    inspectRemoteFileOnTransport(
                        transport = transport,
                        remotePath = remotePath,
                        timeoutMs = timeoutMs
                    )
                },
                onFailure = { Result.failure(it) }
            )
        }
    }

    suspend fun downloadRemoteFileStream(
        remotePath: String,
        openOutputStream: () -> OutputStream?,
        onCleanupPartialTarget: () -> Unit,
        options: DownloadStreamOptions = DownloadStreamOptions(),
        onProgress: (bytesTransferred: Long, totalBytes: Long?) -> Unit = { _, _ -> }
    ): Result<RemoteFileDownloadResult> = withContext(Dispatchers.IO) {
        if (validateRemoteDownloadPath(remotePath) == null) {
            runCatching { onCleanupPartialTarget() }
            Result.failure(DownloadInvalidPathException())
        } else {
            openSftpDownloadTransport().fold(
                onSuccess = { transport ->
                    downloadRemoteFileOnTransport(
                        transport = transport,
                        remotePath = remotePath,
                        openOutputStream = openOutputStream,
                        onCleanupPartialTarget = onCleanupPartialTarget,
                        options = options,
                        onProgress = onProgress
                    )
                },
                onFailure = { err ->
                    runCatching { onCleanupPartialTarget() }
                    Result.failure(err)
                }
            )
        }
    }

    suspend fun streamOutOfBandPty(
        command: String,
        cols: Int = 80,
        rows: Int = 24,
        connectTimeoutMs: Int = 6_000,
        onChunk: (ByteArray, Int) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val safeCols = cols.coerceIn(OBSERVE_MIN_COLS, OBSERVE_MAX_COLS)
        val safeRows = rows.coerceIn(OBSERVE_MIN_ROWS, OBSERVE_MAX_ROWS)
        val override = session.streamOutOfBandPtyOverrideForTest
        when {
            session.state.value != ConnectionState.CONNECTED ->
                Result.failure(IllegalStateException("SSH session is not connected"))
            override != null -> override(command, safeCols, safeRows, onChunk)
            else -> OutOfBandExecSupport.openConnectedExecChannel(session, "SSH session is not connected").fold(
                onSuccess = { exec ->
                    exec.setCommand(command)
                    exec.setPty(true)
                    exec.setPtyType("xterm-256color", safeCols, safeRows, 0, 0)
                    streamOutOfBandPtyOnChannel(
                        exec = exec,
                        connectTimeoutMs = connectTimeoutMs,
                        onChunk = onChunk
                    )
                },
                onFailure = { Result.failure(it) }
            )
        }
    }

    @Suppress("UNCHECKED_CAST")
    suspend fun <T> runOutOfBandInteractiveExec(
        command: String,
        timeoutMs: Long = HERDR_READER_SSH_TIMEOUT_MS,
        block: suspend (BidirectionalExecChannel) -> Result<T>
    ): Result<T> = withContext(Dispatchers.IO) {
        val interactiveOverride = session.interactiveExecOverrideForTest
        val active = session.activeTransportSession
        when {
            session.state.value != ConnectionState.CONNECTED || active == null || !active.isConnected ->
                Result.failure(IllegalStateException("SSH session is not connected"))
            interactiveOverride != null -> interactiveOverride(command, timeoutMs) { ch ->
                block(ch) as Result<Any?>
            } as Result<T>
            session.execOutOfBandOverrideForTest != null -> Result.failure(
                IllegalStateException("Interactive exec skipped under plain exec test override")
            )
            else -> active.runOutOfBandInteractiveExec(
                command = command,
                timeoutMs = timeoutMs,
                block = block
            )
        }
    }

    suspend fun execOutOfBand(
        command: String,
        stdinBytes: ByteArray? = null,
        timeoutMs: Long = 12_000L,
        maxOutputBytes: Int = DEFAULT_OUT_OF_BAND_OUTPUT_BYTES
    ): Result<String> = withContext(Dispatchers.IO) {
        val active = session.activeTransportSession
        val override = session.execOutOfBandOverrideForTest
        when {
            session.state.value != ConnectionState.CONNECTED || active == null || !active.isConnected ->
                Result.failure(IllegalStateException("SSH session is not connected"))
            override != null -> override(command, stdinBytes, timeoutMs, maxOutputBytes)
            else -> active.execOutOfBand(
                command = command,
                stdinBytes = stdinBytes,
                timeoutMs = timeoutMs,
                maxOutputBytes = maxOutputBytes
            )
        }
    }

    suspend fun uploadFileStream(
        context: Context,
        fileName: String,
        openInputStream: () -> InputStream?,
        reportedSizeBytes: Long? = null,
        options: StreamExecOptions = StreamExecOptions()
    ): Result<String> {
        val ssh = session.jschSession
        val isSshConnected = session.state.value == ConnectionState.CONNECTED &&
            ((ssh != null && ssh.isConnected) || session.execOutOfBandStreamOverrideForTest != null)
        val isSandboxSession = session.state.value == ConnectionState.SANDBOX
        return when {
            !isSshConnected && !isSandboxSession ->
                Result.failure(IllegalStateException("当前会话未连接，无法上传"))
            reportedSizeBytes != null && reportedSizeBytes > options.maxBytes ->
                Result.failure(UploadFileTooLargeException(options.maxBytes))
            else -> {
                val safeFileName = sanitizeUploadFileName(fileName)
                withContext(Dispatchers.IO) {
                    UploadStreamSupport.executeUploadWithSafeStream(
                        UploadStreamRequest(
                            session = session,
                            context = context,
                            safeFileName = safeFileName,
                            isSshConnected = isSshConnected,
                            options = options
                        ),
                        openInputStream = openInputStream
                    )
                }
            }
        }
    }

    suspend fun uploadSketchPng(context: Context, pngBytes: ByteArray, fileStem: String): Result<String> {
        val safeStem = sanitizeSketchFileStem(fileStem)
        return when {
            pngBytes.isEmpty() -> Result.failure(IllegalArgumentException("Empty PNG payload"))
            session.canRunOutOfBandExec -> {
                val remoteCmd = buildRemoteSketchUploadCommand(safeStem)
                execOutOfBand(command = remoteCmd, stdinBytes = pngBytes)
                    .map { it.trim() }
                    .mapCatching { path ->
                        check(path.isNotBlank()) { "Remote upload returned empty file path" }
                        session.recordUploadedPath(path)
                        path
                    }
            }
            session.state.value == ConnectionState.SANDBOX -> withContext(Dispatchers.IO) {
                runCatching {
                    val sketchesDir = File(context.cacheDir, "sketches")
                    if (!sketchesDir.exists()) {
                        sketchesDir.mkdirs()
                    }
                    val outFile = File(sketchesDir, "$safeStem.png")
                    outFile.writeBytes(pngBytes)
                    pruneSketchCache(sketchesDir, maxFiles = MAX_SANDBOX_SKETCH_CACHE_FILES, keepFile = outFile)
                    val path = outFile.absolutePath
                    session.recordUploadedPath(path)
                    path
                }.onFailure(::rethrowIfFatal)
            }
            else -> Result.failure(IllegalStateException("当前会话未连接，无法上传"))
        }
    }

    private fun openSftpDownloadTransport(): Result<SftpDownloadTransport> {
        val factoryOverride = session.sftpDownloadTransportFactoryOverrideForTest
        val active = session.activeTransportSession
        return when {
            !canDownloadRemoteFiles() -> Result.failure(DownloadNotConnectedException())
            factoryOverride != null -> runCatching { factoryOverride() }.onFailure(::rethrowIfFatal)
            active == null || !active.isConnected -> Result.failure(DownloadNotConnectedException())
            else -> active.openSftpDownloadTransport()
        }
    }
}

private class UploadStreamRequest(
    val session: ShellSession,
    val context: Context,
    val safeFileName: String,
    val isSshConnected: Boolean,
    val options: StreamExecOptions
)

private object UploadStreamSupport {
    private fun openSafeUploadStream(openInputStream: () -> InputStream?): Result<InputStream> = try {
        val stream = openInputStream()
        if (stream != null) {
            Result.success(stream)
        } else {
            Result.failure(UploadSourceReadException("无法读取所选文件"))
        }
    } catch (e: SecurityException) {
        Result.failure(UploadSourcePermissionException(e))
    } catch (e: UploadSourceReadException) {
        Result.failure(e)
    } catch (e: IOException) {
        Result.failure(UploadSourceReadException("无法读取所选文件", e))
    }

    private suspend fun executeRemoteUploadStream(
        session: ShellSession,
        safeFileName: String,
        input: InputStream,
        options: StreamExecOptions
    ): Result<String> {
        val commitToken = options.commitToken ?: generateUploadCommitToken()
        val effectiveOptions = if (options.commitToken != null) options else options.copy(commitToken = commitToken)
        val remoteCmd = buildRemoteFileUploadCommand(safeFileName, commitToken = commitToken)
        val override = session.execOutOfBandStreamOverrideForTest
        val ssh = session.jschSession
        return when {
            override != null -> override(remoteCmd, input, effectiveOptions)
            ssh == null || session.state.value != ConnectionState.CONNECTED || !ssh.isConnected ->
                Result.failure(IllegalStateException("当前会话未连接，无法上传"))
            else -> runCatching {
                ssh.openChannel("exec") as? ChannelExec ?: error("Failed to open SSH exec channel")
            }.onFailure(::rethrowIfFatal).fold(
                onSuccess = { exec ->
                    exec.setCommand(remoteCmd)
                    execOutOfBandStreamOnChannel(exec = exec, stdinSource = input, options = effectiveOptions)
                },
                onFailure = { Result.failure(it) }
            )
        }
    }

    private fun closeSourceSafely(stream: InputStream): Throwable? = runCatching {
        stream.close()
    }.exceptionOrNull()?.let { err ->
        rethrowIfFatal(err)
        when (err) {
            is SecurityException -> UploadSourcePermissionException(err)
            is IOException -> UploadSourceReadException("无法读取所选文件", err)
            else -> UploadSourceReadException("无法读取所选文件", err)
        }
    }

    private suspend fun performUploadOnStream(req: UploadStreamRequest, stream: InputStream): Result<String> = try {
        if (req.isSshConnected) {
            executeRemoteUploadStream(req.session, req.safeFileName, stream, req.options).map { it.trim() }
        } else {
            uploadStreamToSandboxWithWatchdog(
                uploadsDir = File(req.context.cacheDir, "uploads"),
                safeFileName = req.safeFileName,
                input = stream,
                options = req.options
            )
        }
    } catch (e: UploadSourcePermissionException) {
        Result.failure(e)
    } catch (e: UploadSourceReadException) {
        Result.failure(e)
    } catch (e: UploadFileTooLargeException) {
        Result.failure(e)
    }

    suspend fun executeUploadWithSafeStream(
        req: UploadStreamRequest,
        openInputStream: () -> InputStream?
    ): Result<String> {
        val stream = openSafeUploadStream(openInputStream).getOrElse { return Result.failure(it) }
        var closeFailure: Throwable? = null
        val uploadResult = try {
            performUploadOnStream(req, stream)
        } finally {
            closeFailure = closeSourceSafely(stream)
        }
        val resolved = if (uploadResult.isSuccess && closeFailure != null) {
            Result.failure(closeFailure)
        } else {
            uploadResult
        }
        return resolved.mapCatching { path ->
            check(path.isNotBlank()) { "Remote upload returned empty file path" }
            req.session.recordUploadedPath(path)
            path
        }
    }
}

internal class SshProfileSyncAuthRequest(
    val context: Context,
    val store: EncryptedSshStore?,
    val existingConnected: SshSessionConnection?,
    val profile: HostProfile,
    val secret: HostSecret,
    val promptCallback: suspend (SshComposeAuthPrompt) -> SshComposeAuthResponse
)

private data class LightweightSftpState(
    val userInfo: ComposePromptJschUserInfo,
    val handoff: ProbeSocketHandoff,
    val bridge: CancellableComposePromptBridge
)

private data class LightweightSftpConnectParams(
    val context: Context,
    val profile: HostProfile,
    val secret: HostSecret,
    val store: EncryptedSshStore,
    val endpoint: HostEndpoint,
    val state: LightweightSftpState
)

/**
 * Stages read-only remote `.ssh` SFTP sync snapshots either over an already-connected [SshSessionConnection]
 * or via a lightweight, cancellable auth-prompted SFTP connection with endpoint failover.
 */
internal object SshSyncStagingCoordinator {
    suspend fun prepareSyncForActiveSession(
        store: EncryptedSshStore?,
        sessionObj: ShellSession
    ): Result<PreparedSshSync> = withContext(Dispatchers.IO) {
        val active = sessionObj.activeTransportSession
        when {
            store == null -> Result.failure(IllegalStateException("Encrypted SSH vault unavailable"))
            !sessionObj.canStageRemoteSshSync || active == null ->
                Result.failure(IllegalStateException("SSH session is not connected"))
            else -> active.stageRemoteSshSync(EncryptedSshStoreSyncStorage(store))
        }
    }

    suspend fun prepareSyncForProfile(req: SshProfileSyncAuthRequest): Result<PreparedSshSync> {
        val store = req.store
        val existingConnected = req.existingConnected
        return when {
            store == null -> Result.failure(IllegalStateException("Encrypted SSH vault unavailable"))
            existingConnected != null && existingConnected.isConnected && existingConnected.supportsRemoteSshSync ->
                withContext(Dispatchers.IO) {
                    existingConnected.stageRemoteSshSync(EncryptedSshStoreSyncStorage(store))
                }
            else -> runCatching {
                runCancellableBlockingWithBridge(req.promptCallback) { bridge ->
                    stageSftpViaLightweightAuth(req = req, store = store, bridge = bridge)
                }
            }.onFailure(::rethrowIfFatal)
        }
    }

    internal fun stageSftpFromConnectedJschSession(sshSession: Session, storage: SshSyncVaultStorage): PreparedSshSync {
        val ch = sshSession.openChannel("sftp") as ChannelSftp
        return try {
            ch.connect(DEFAULT_SFTP_CONNECT_TIMEOUT_MS)
            SshRemoteSyncEngine.prepareStagedSync(
                browser = JschChannelSftpBrowser(ch),
                storage = storage
            )
        } finally {
            runCatching { ch.disconnect() }
        }
    }

    private fun stageSftpFromConnectedJschSession(sshSession: Session, store: EncryptedSshStore): PreparedSshSync =
        stageSftpFromConnectedJschSession(sshSession, EncryptedSshStoreSyncStorage(store))

    private fun stageSftpViaLightweightAuth(
        req: SshProfileSyncAuthRequest,
        store: EncryptedSshStore,
        bridge: CancellableComposePromptBridge
    ): PreparedSshSync {
        SshKeyGenerator.ensureCryptoProvider()
        val profile = req.profile
        val secret = req.secret
        val candidates = resolveEndpointCandidates(profile)
        val handoff = ProbeSocketHandoff(clearActiveProbe = bridge::clearProbe)
        val socketConfig = SocketConnectConfig(
            timeoutMs = SshSessionManager.endpointProbeTimeoutMs,
            isAborted = bridge::isAborted,
            registerActiveProbe = bridge::registerProbe,
            clearActiveProbe = bridge::clearProbe,
            onSocketConnected = { ep, sock ->
                bridge.registerProbe(sock, null)
                if (bridge.isAborted()) {
                    bridge.clearProbe()
                    false
                } else {
                    handoff.retain(ep, sock)
                }
            }
        )
        val userInfo = ComposePromptJschUserInfo(
            userAtHost = "${profile.username}@${profile.host}",
            initialPassword = if (profile.authMethod == AuthMethod.PASSWORD) secret.password else "",
            initialPassphrase = if (profile.authMethod == AuthMethod.PRIVATE_KEY) secret.passphrase else "",
            bridge = bridge
        )
        val state = LightweightSftpState(userInfo = userInfo, handoff = handoff, bridge = bridge)

        var sshSession: Session? = null
        try {
            val result = connectEndpointWithFailover(
                candidates = candidates,
                hooks = FailoverHooks(
                    probe = { ep -> SshSessionManager.endpointProbeRunner(ep, socketConfig) },
                    connectSingle = { ep ->
                        attemptLightweightSftpEndpoint(
                            LightweightSftpConnectParams(
                                context = req.context,
                                profile = profile,
                                secret = secret,
                                store = store,
                                endpoint = ep,
                                state = state
                            )
                        )
                    },
                    isAborted = bridge::isAborted
                )
            )
            sshSession = unwrapFailoverSession(result)
            return stageSftpFromConnectedJschSession(sshSession, store)
        } finally {
            handoff.closePending()
            bridge.close()
            userInfo.clearSecrets()
            runCatching { sshSession?.disconnect() }
        }
    }

    private fun unwrapFailoverSession(result: FailoverConnectResult<Session>): Session = when (result) {
        is FailoverConnectResult.Connected -> result.value
        is FailoverConnectResult.NonRetryableFailure -> throw result.error
        is FailoverConnectResult.AllUnreachable -> throw SshAllEndpointsUnreachableException(result.attempts)
        is FailoverConnectResult.Aborted -> throw CancellationException("SFTP sync cancelled")
    }

    private fun attemptLightweightSftpEndpoint(
        params: LightweightSftpConnectParams
    ): SingleEndpointConnectOutcome<Session> {
        val bridge = params.state.bridge
        val handoff = params.state.handoff
        val userInfo = params.state.userInfo
        if (bridge.isAborted()) return SingleEndpointConnectOutcome.Aborted
        val jsch = JSch()
        configureJschKnownHostsInMemory(jsch, params.context, params.store)
        loadJschIdentitiesInMemory(jsch, params.store, emptyList(), params.profile, params.secret)
        var session: Session? = null
        return runCatching {
            val created = jsch.getSession(params.profile.username, params.endpoint.host, params.endpoint.port)
            session = created
            bridge.attachSession(created)
            created.userInfo = userInfo
            attachJschAuthTrackingHooks(jsch, created) { userInfo.markAuthAttempted() }
            created.setSocketFactory(
                CancellableJschSocketFactory(
                    config = SocketConnectConfig(
                        timeoutMs = DEFAULT_JSCH_CONNECT_TIMEOUT_MS,
                        isAborted = bridge::isAborted,
                        registerActiveProbe = bridge::registerProbe,
                        clearActiveProbe = bridge::clearProbe
                    ),
                    preconnectedSocketProvider = { h, p -> handoff.consumeFor(h, p) }
                )
            )
            created.setConfig(
                Properties().apply {
                    put("StrictHostKeyChecking", "accept-new")
                    put("PreferredAuthentications", "publickey,keyboard-interactive,password")
                }
            )
            created.connect(DEFAULT_JSCH_CONNECT_TIMEOUT_MS)
            handoff.closePending()
            if (bridge.isAborted()) {
                runCatching { created.disconnect() }
                bridge.attachSession(null)
                SingleEndpointConnectOutcome.Aborted
            } else {
                SingleEndpointConnectOutcome.Connected(created, params.endpoint)
            }
        }.getOrElse { err ->
            handoff.closePending()
            runCatching { session?.disconnect() }
            bridge.attachSession(null)
            if (err is Error) throw err
            classifyEndpointFailure(err, bridge.isAborted(), userInfo.authAttempted)
        }
    }

    private fun classifyEndpointFailure(
        error: Throwable,
        isAborted: Boolean,
        authAttempted: Boolean
    ): SingleEndpointConnectOutcome<Session> = when (
        val kind = classifySshConnectFailure(error, isAborted = isAborted, authAttempted = authAttempted)
    ) {
        SshFailureKind.USER_ABORTED -> SingleEndpointConnectOutcome.Aborted
        SshFailureKind.NETWORK_UNREACHABLE ->
            SingleEndpointConnectOutcome.NetworkUnreachable(summarizeEndpointError(error), error)
        SshFailureKind.AUTH_FAILURE,
        SshFailureKind.HOST_KEY_FAILURE,
        SshFailureKind.OTHER_FAILURE -> SingleEndpointConnectOutcome.NonRetryableFailure(error, kind)
    }
}
