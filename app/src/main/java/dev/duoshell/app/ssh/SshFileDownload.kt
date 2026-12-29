/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.SftpException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

internal const val DOWNLOAD_STREAM_BUFFER_BYTES = 32 * 1024
internal const val MAX_REMOTE_DOWNLOAD_PATH_BYTES = 4096
internal const val DEFAULT_DOWNLOAD_INSPECT_TIMEOUT_MS = 10_000L
internal const val DEFAULT_DOWNLOAD_CONNECT_TIMEOUT_MS = 10_000
internal const val DEFAULT_DOWNLOAD_INACTIVITY_TIMEOUT_MS = 30_000L
internal const val DEFAULT_DOWNLOAD_MAX_TOTAL_TIMEOUT_MS = 30L * 60L * 1000L

private const val PROGRESS_EMIT_BYTE_STEP = 128L * 1024L
private const val PROGRESS_EMIT_MIN_INTERVAL_MS = 100L
private const val NANOS_PER_MILLISECOND = 1_000_000L
private const val KIB_BYTES = 1024L
private const val MIB_BYTES = 1024L * 1024L
private const val GIB_BYTES = 1024L * 1024L * 1024L
private const val DOWNLOAD_WATCHDOG_MIN_MS = 100L

private val DOWNLOAD_MIME_BY_EXTENSION = mapOf(
    "pdf" to "application/pdf",
    "txt" to "text/plain",
    "log" to "text/plain",
    "md" to "text/markdown",
    "json" to "application/json",
    "csv" to "text/csv",
    "html" to "text/html",
    "htm" to "text/html",
    "xml" to "application/xml",
    "png" to "image/png",
    "jpg" to "image/jpeg",
    "jpeg" to "image/jpeg",
    "webp" to "image/webp",
    "gif" to "image/gif",
    "svg" to "image/svg+xml",
    "epub" to "application/epub+zip",
    "zip" to "application/zip",
    "gz" to "application/gzip",
    "tar" to "application/x-tar",
    "mp3" to "audio/mpeg",
    "mp4" to "video/mp4",
    "doc" to "application/msword",
    "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "xls" to "application/vnd.ms-excel",
    "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "ppt" to "application/vnd.ms-powerpoint",
    "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation"
)

enum class RemoteDownloadErrorKind {
    NOT_CONNECTED,
    INVALID_PATH,
    FILE_NOT_FOUND,
    PERMISSION_DENIED,
    NOT_REGULAR_FILE,
    SFTP_UNAVAILABLE,
    FILE_TOO_LARGE,
    TIMEOUT,
    WRITE_FAILED,
    TRANSFER_FAILED
}

internal class DownloadNotConnectedException(message: String = "SSH session is not connected") :
    IllegalStateException(message)

internal class DownloadInvalidPathException(message: String = "Invalid remote file path") :
    IllegalArgumentException(message)

internal class DownloadFileNotFoundException(message: String = "Remote file not found", cause: Throwable? = null) :
    IOException(message, cause)

internal class DownloadPermissionDeniedException(
    message: String = "Permission denied on remote file",
    cause: Throwable? = null
) : SecurityException(message, cause)

internal class DownloadNotRegularFileException(message: String = "Remote path is not a regular file") :
    IllegalStateException(message)

internal class DownloadSftpUnavailableException(
    message: String = "SFTP subsystem unavailable",
    cause: Throwable? = null
) : IOException(message, cause)

internal class DownloadDestinationWriteException(
    message: String = "Failed to write destination file",
    cause: Throwable? = null
) : IOException(message, cause)

internal class DownloadFileTooLargeException(val maxBytes: Long) :
    IllegalStateException("Remote file exceeds maximum allowed size ($maxBytes bytes)")

internal data class RemoteFileStat(
    val kind: RemoteEntryKind,
    val sizeBytes: Long,
    val isSymlink: Boolean = false
)

internal data class RemoteFileMetadata(
    val remotePath: String,
    val fileName: String,
    val sizeBytes: Long,
    val isSymlink: Boolean
)

internal data class RemoteFileDownloadResult(
    val remotePath: String,
    val bytesTransferred: Long
)

internal data class DownloadStreamOptions(
    val inactivityTimeoutMs: Long = DEFAULT_DOWNLOAD_INACTIVITY_TIMEOUT_MS,
    val maxTotalTimeoutMs: Long = DEFAULT_DOWNLOAD_MAX_TOTAL_TIMEOUT_MS,
    val connectTimeoutMs: Int = DEFAULT_DOWNLOAD_CONNECT_TIMEOUT_MS,
    val maxBytes: Long? = null
)

private data class DownloadStreamContext(
    val state: DownloadWatchdogState,
    val expectedSize: Long?,
    val maxBytes: Long?,
    val onProgress: (bytesTransferred: Long, totalBytes: Long?) -> Unit
)

private data class DownloadTransferSpec(
    val transport: SftpDownloadTransport,
    val validPath: String,
    val openOutputStream: () -> OutputStream?,
    val handles: DownloadTransferHandles,
    val options: DownloadStreamOptions
)

internal interface SftpDownloadTransport {
    fun connect(timeoutMs: Int)
    fun lstat(remotePath: String): RemoteFileStat
    fun stat(remotePath: String): RemoteFileStat
    fun openReadStream(remotePath: String): InputStream
    fun disconnect()
}

internal class JschSftpDownloadTransport(
    private val channel: ChannelSftp
) : SftpDownloadTransport {

    override fun connect(timeoutMs: Int) {
        channel.connect(timeoutMs)
    }

    override fun lstat(remotePath: String): RemoteFileStat {
        val attrs = channel.lstat(escapeJschSftpLiteralPath(remotePath))
        val kind = classifySftpAttrs(attrs)
        return RemoteFileStat(kind = kind, sizeBytes = attrs.size.coerceAtLeast(0L), isSymlink = attrs.isLink)
    }

    override fun stat(remotePath: String): RemoteFileStat {
        val attrs = channel.stat(escapeJschSftpLiteralPath(remotePath))
        val kind = classifySftpAttrs(attrs)
        return RemoteFileStat(kind = kind, sizeBytes = attrs.size.coerceAtLeast(0L), isSymlink = false)
    }

    override fun openReadStream(remotePath: String): InputStream = channel.get(escapeJschSftpLiteralPath(remotePath))

    override fun disconnect() {
        channel.disconnect()
    }
}

private fun isForbiddenDownloadChar(ch: Char): Boolean = ch.isISOControl() ||
    ch == '\u2028' ||
    ch == '\u2029' ||
    ch in '\u202A'..'\u202E' ||
    ch in '\u2066'..'\u2069' ||
    ch == '\u200E' ||
    ch == '\u200F' ||
    ch == '\u061C'

internal fun validateRemoteDownloadPath(rawPath: String): String? {
    if (rawPath.isEmpty()) return null
    val utf8ByteCount = rawPath.toByteArray(Charsets.UTF_8).size
    if (utf8ByteCount > MAX_REMOTE_DOWNLOAD_PATH_BYTES) return null
    if (!rawPath.startsWith('/') || rawPath.endsWith('/')) return null
    if (rawPath.any(::isForbiddenDownloadChar)) return null
    if (rawPath.split('/').any { it == "." || it == ".." }) return null
    if (rawPath.substringAfterLast('/').isBlank()) return null
    return rawPath
}

internal fun extractDownloadFileName(remotePath: String): String = remotePath
    .substringAfterLast('/')
    .replace('\\', '_')
    .trim()
    .ifBlank { "download" }

/**
 * Escapes JSch `ChannelSftp` glob metacharacters (`\`, `*`, `?`) so literal remote paths
 * containing those characters are never expanded or unquoted unexpectedly.
 */
internal fun escapeJschSftpLiteralPath(remotePath: String): String = buildString(remotePath.length) {
    for (ch in remotePath) {
        if (ch == '\\' || ch == '*' || ch == '?') {
            append('\\')
        }
        append(ch)
    }
}

private fun resolveAndroidMimeTypeFromExtension(ext: String): String? = runCatching {
    MimeTypeMap.getSingleton()?.getMimeTypeFromExtension(ext)
}.getOrNull()

internal fun resolveDownloadMimeType(
    fileName: String,
    platformResolver: (String) -> String? = ::resolveAndroidMimeTypeFromExtension
): String {
    val cleanName = fileName.trim()
    val dotIdx = cleanName.lastIndexOf('.')
    if (dotIdx < 0 || dotIdx >= cleanName.lastIndex) {
        return "application/octet-stream"
    }
    val ext = cleanName.substring(dotIdx + 1).lowercase(Locale.US)
    DOWNLOAD_MIME_BY_EXTENSION[ext]?.let { return it }
    val platformMime = platformResolver(ext)?.trim()?.takeIf { it.isNotEmpty() && it != "*/*" }
    return platformMime ?: "application/octet-stream"
}

internal fun formatDownloadByteSize(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    return when {
        safe < KIB_BYTES -> "$safe B"
        safe < MIB_BYTES -> String.format(Locale.US, "%.1f KiB", safe / KIB_BYTES.toDouble())
        safe < GIB_BYTES -> String.format(Locale.US, "%.1f MiB", safe / MIB_BYTES.toDouble())
        else -> String.format(Locale.US, "%.2f GiB", safe / GIB_BYTES.toDouble())
    }
}

internal fun deleteSafDocumentBestEffort(context: Context, uri: Uri): Boolean {
    val resolver = context.contentResolver
    val deletedViaDoc = runCatching {
        DocumentsContract.deleteDocument(resolver, uri)
    }.getOrDefault(false)
    if (deletedViaDoc) return true
    return runCatching {
        resolver.delete(uri, null, null) > 0
    }.getOrDefault(false)
}

internal fun classifyDownloadError(error: Throwable): RemoteDownloadErrorKind = when (error) {
    is DownloadNotConnectedException -> RemoteDownloadErrorKind.NOT_CONNECTED
    is DownloadInvalidPathException -> RemoteDownloadErrorKind.INVALID_PATH
    is DownloadFileNotFoundException -> RemoteDownloadErrorKind.FILE_NOT_FOUND
    is DownloadPermissionDeniedException -> RemoteDownloadErrorKind.PERMISSION_DENIED
    is DownloadNotRegularFileException -> RemoteDownloadErrorKind.NOT_REGULAR_FILE
    is DownloadSftpUnavailableException -> RemoteDownloadErrorKind.SFTP_UNAVAILABLE
    is DownloadDestinationWriteException -> RemoteDownloadErrorKind.WRITE_FAILED
    is DownloadFileTooLargeException -> RemoteDownloadErrorKind.FILE_TOO_LARGE
    is TimeoutException -> RemoteDownloadErrorKind.TIMEOUT
    is SftpException -> classifySftpExceptionKind(error)
    is JSchException -> RemoteDownloadErrorKind.SFTP_UNAVAILABLE
    else -> RemoteDownloadErrorKind.TRANSFER_FAILED
}

private fun classifySftpExceptionKind(error: SftpException): RemoteDownloadErrorKind = when (error.id) {
    ChannelSftp.SSH_FX_NO_SUCH_FILE -> RemoteDownloadErrorKind.FILE_NOT_FOUND
    ChannelSftp.SSH_FX_PERMISSION_DENIED -> RemoteDownloadErrorKind.PERMISSION_DENIED
    else -> RemoteDownloadErrorKind.TRANSFER_FAILED
}

private fun mapSftpOperationFailure(error: Throwable, remotePath: String): Throwable = when (error) {
    is SftpException -> when (error.id) {
        ChannelSftp.SSH_FX_NO_SUCH_FILE ->
            DownloadFileNotFoundException("Remote file not found: $remotePath", error)
        ChannelSftp.SSH_FX_PERMISSION_DENIED ->
            DownloadPermissionDeniedException("Permission denied: $remotePath", error)
        else -> error
    }
    else -> error
}

private fun resolveRegularRemoteFile(transport: SftpDownloadTransport, remotePath: String): RemoteFileMetadata {
    val lstatResult = try {
        transport.lstat(remotePath)
    } catch (e: SftpException) {
        throw mapSftpOperationFailure(e, remotePath)
    }
    val effectiveStat = when (lstatResult.kind) {
        RemoteEntryKind.REGULAR_FILE -> lstatResult
        RemoteEntryKind.SYMLINK -> {
            val targetStat = try {
                transport.stat(remotePath)
            } catch (e: SftpException) {
                throw mapSftpOperationFailure(e, remotePath)
            }
            if (targetStat.kind != RemoteEntryKind.REGULAR_FILE) {
                throw DownloadNotRegularFileException("Remote symlink target is not a regular file")
            }
            targetStat.copy(isSymlink = true)
        }
        RemoteEntryKind.DIRECTORY,
        RemoteEntryKind.SPECIAL -> throw DownloadNotRegularFileException("Remote path is not a regular file")
    }
    return RemoteFileMetadata(
        remotePath = remotePath,
        fileName = extractDownloadFileName(remotePath),
        sizeBytes = effectiveStat.sizeBytes.coerceAtLeast(0L),
        isSymlink = effectiveStat.isSymlink
    )
}

private object DownloadIoPool {
    private val exceptionHandler = CoroutineExceptionHandler { _, _ -> }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)
}

private class DownloadWatchdogState(
    nowNanos: Long = System.nanoTime()
) {
    val timedOut = AtomicBoolean(false)
    val cancelled = AtomicBoolean(false)
    val settled = AtomicBoolean(false)
    val lastActivityNanos = AtomicLong(nowNanos)
    val startedNanos: Long = nowNanos
}

private class DownloadTransferHandles(
    private val transport: SftpDownloadTransport,
    private val onCleanupPartialTarget: () -> Unit
) {
    @Volatile
    var remoteInput: InputStream? = null

    @Volatile
    var destOutput: OutputStream? = null

    private val cleanedUp = AtomicBoolean(false)

    fun closeStreamsAndDisconnect() {
        // Disconnect channel first so JSch SFTP InputStream.close() cannot block on an unresponsive server.
        runCatching { transport.disconnect() }
        runCatching { remoteInput?.close() }
        runCatching { destOutput?.close() }
    }

    fun cleanupPartialTargetOnce() {
        closeStreamsAndDisconnect()
        if (cleanedUp.compareAndSet(false, true)) {
            runCatching { onCleanupPartialTarget() }
        }
    }
}

private fun launchDownloadWatchdog(
    inactivityTimeoutMs: Long,
    maxTotalTimeoutMs: Long,
    state: DownloadWatchdogState,
    onTimeoutTriggered: () -> Unit
): Job = DownloadIoPool.scope.launch(
    context = Dispatchers.IO,
    start = CoroutineStart.UNDISPATCHED
) {
    val pollDelayMs = (inactivityTimeoutMs / 4L).coerceIn(20L, 250L)
    while (!state.settled.get()) {
        delay(pollDelayMs)
        val now = System.nanoTime()
        val idleMs = (now - state.lastActivityNanos.get()) / NANOS_PER_MILLISECOND
        val totalMs = (now - state.startedNanos) / NANOS_PER_MILLISECOND
        if (idleMs >= inactivityTimeoutMs || totalMs >= maxTotalTimeoutMs) {
            if (state.settled.compareAndSet(false, true)) {
                state.timedOut.set(true)
                onTimeoutTriggered()
            }
            return@launch
        }
    }
}

private suspend fun <T> runWatchedDownloadIo(
    inactivityTimeoutMs: Long,
    maxTotalTimeoutMs: Long,
    onAbortAndCleanup: () -> Unit,
    onLateCleanup: () -> Unit,
    block: (DownloadWatchdogState) -> Result<T>
): Result<T> {
    val safeInactivityMs = inactivityTimeoutMs.coerceAtLeast(DOWNLOAD_WATCHDOG_MIN_MS)
    val safeMaxTotalMs = maxTotalTimeoutMs.coerceAtLeast(safeInactivityMs)
    currentCoroutineContext().ensureActive()

    val state = DownloadWatchdogState()
    val outcome = CompletableDeferred<Result<T>>()
    val watchdogJob = launchDownloadWatchdog(
        inactivityTimeoutMs = safeInactivityMs,
        maxTotalTimeoutMs = safeMaxTotalMs,
        state = state,
        onTimeoutTriggered = {
            onAbortAndCleanup()
            outcome.complete(Result.failure(TimeoutException("Out-of-band SSH download timed out")))
        }
    )
    val ioJob = DownloadIoPool.scope.launch {
        try {
            val result = block(state)
            if (state.settled.compareAndSet(false, true)) {
                outcome.complete(result)
            } else {
                onLateCleanup()
            }
        } catch (e: CancellationException) {
            onLateCleanup()
            if (state.settled.compareAndSet(false, true)) {
                outcome.cancel(e)
            }
            throw e
        } catch (t: Throwable) {
            onLateCleanup()
            if (state.settled.compareAndSet(false, true)) {
                outcome.complete(Result.failure(t))
            }
        }
    }
    try {
        return outcome.await()
    } catch (e: CancellationException) {
        if (state.settled.compareAndSet(false, true)) {
            state.cancelled.set(true)
            onAbortAndCleanup()
        }
        ioJob.cancel()
        throw e
    } finally {
        state.settled.set(true)
        watchdogJob.cancel()
        if (state.timedOut.get() || state.cancelled.get()) {
            ioJob.cancel()
        }
    }
}

internal suspend fun inspectRemoteFileOnTransport(
    transport: SftpDownloadTransport,
    remotePath: String,
    timeoutMs: Long = DEFAULT_DOWNLOAD_INSPECT_TIMEOUT_MS
): Result<RemoteFileMetadata> {
    val validPath = validateRemoteDownloadPath(remotePath)
    if (validPath == null) {
        runCatching { transport.disconnect() }
        return Result.failure(DownloadInvalidPathException())
    }
    val connectTimeoutMs = timeoutMs.coerceIn(
        DOWNLOAD_WATCHDOG_MIN_MS,
        DEFAULT_DOWNLOAD_CONNECT_TIMEOUT_MS.toLong()
    ).toInt()
    val closeTransport = {
        runCatching { transport.disconnect() }
        Unit
    }
    return runWatchedDownloadIo(
        inactivityTimeoutMs = timeoutMs,
        maxTotalTimeoutMs = timeoutMs,
        onAbortAndCleanup = closeTransport,
        onLateCleanup = closeTransport
    ) { state ->
        try {
            transport.connect(connectTimeoutMs)
            state.lastActivityNanos.set(System.nanoTime())
            val metadata = resolveRegularRemoteFile(transport, validPath)
            state.lastActivityNanos.set(System.nanoTime())
            Result.success(metadata)
        } catch (e: Exception) {
            Result.failure(
                if (state.timedOut.get()) {
                    TimeoutException(
                        "Inspect remote file timed out"
                    )
                } else {
                    mapSftpOperationFailure(e, validPath)
                }
            )
        } finally {
            runCatching { transport.disconnect() }
        }
    }
}

private fun ensureDownloadActive(state: DownloadWatchdogState) {
    if (state.timedOut.get() || state.cancelled.get()) {
        throw TimeoutException("Out-of-band SSH download aborted")
    }
}

private fun writeDestinationChunk(output: OutputStream, buffer: ByteArray, length: Int) {
    try {
        output.write(buffer, 0, length)
    } catch (e: IOException) {
        throw DownloadDestinationWriteException("Failed to write destination file", e)
    }
}

private fun flushDestinationOutput(output: OutputStream) {
    try {
        output.flush()
    } catch (e: IOException) {
        throw DownloadDestinationWriteException("Failed to flush destination file", e)
    }
}

private fun streamRemoteToDestination(input: InputStream, output: OutputStream, ctx: DownloadStreamContext): Long {
    val buffer = ByteArray(DOWNLOAD_STREAM_BUFFER_BYTES)
    var totalRead = 0L
    var lastProgressBytes = 0L
    var lastProgressNanos = System.nanoTime()
    var emittedAny = false

    while (true) {
        ensureDownloadActive(ctx.state)
        val n = input.read(buffer)
        if (n < 0) break
        if (n == 0) continue

        val maxBytes = ctx.maxBytes
        if (maxBytes != null && totalRead + n > maxBytes) {
            throw DownloadFileTooLargeException(maxBytes)
        }
        writeDestinationChunk(output, buffer, n)
        totalRead += n
        val nowNanos = System.nanoTime()
        ctx.state.lastActivityNanos.set(nowNanos)
        val elapsedMs = (nowNanos - lastProgressNanos) / NANOS_PER_MILLISECOND
        if (!emittedAny ||
            totalRead - lastProgressBytes >= PROGRESS_EMIT_BYTE_STEP ||
            elapsedMs >= PROGRESS_EMIT_MIN_INTERVAL_MS
        ) {
            emittedAny = true
            lastProgressBytes = totalRead
            lastProgressNanos = nowNanos
            ctx.onProgress(totalRead, ctx.expectedSize)
        }
    }
    ensureDownloadActive(ctx.state)
    flushDestinationOutput(output)
    ctx.onProgress(totalRead, ctx.expectedSize)
    return totalRead
}

private fun openDownloadStreams(
    transport: SftpDownloadTransport,
    validPath: String,
    openOutputStream: () -> OutputStream?,
    handles: DownloadTransferHandles
): Pair<InputStream, OutputStream> {
    val input = try {
        transport.openReadStream(validPath)
    } catch (e: SftpException) {
        throw mapSftpOperationFailure(e, validPath)
    }
    handles.remoteInput = input
    val output = try {
        openOutputStream() ?: throw DownloadDestinationWriteException("Unable to open destination file")
    } catch (e: SecurityException) {
        throw DownloadDestinationWriteException("Destination write permission denied", e)
    } catch (e: IOException) {
        throw DownloadDestinationWriteException("Unable to open destination file", e)
    }
    handles.destOutput = output
    return input to output
}

private fun executeDownloadTransfer(
    spec: DownloadTransferSpec,
    state: DownloadWatchdogState,
    onProgress: (Long, Long?) -> Unit
): Result<RemoteFileDownloadResult> {
    var transferSucceeded = false
    try {
        val connectMs = spec.options.connectTimeoutMs.coerceIn(
            DOWNLOAD_WATCHDOG_MIN_MS.toInt(),
            DEFAULT_DOWNLOAD_CONNECT_TIMEOUT_MS
        )
        spec.transport.connect(connectMs)
        state.lastActivityNanos.set(System.nanoTime())

        val metadata = resolveRegularRemoteFile(spec.transport, spec.validPath)
        val maxBytes = spec.options.maxBytes
        if (maxBytes != null && metadata.sizeBytes > maxBytes) {
            throw DownloadFileTooLargeException(maxBytes)
        }
        state.lastActivityNanos.set(System.nanoTime())
        onProgress(0L, metadata.sizeBytes)

        val (input, output) = openDownloadStreams(
            spec.transport,
            spec.validPath,
            spec.openOutputStream,
            spec.handles
        )
        state.lastActivityNanos.set(System.nanoTime())

        val bytesTransferred = streamRemoteToDestination(
            input = input,
            output = output,
            ctx = DownloadStreamContext(
                state = state,
                expectedSize = metadata.sizeBytes,
                maxBytes = maxBytes,
                onProgress = onProgress
            )
        )
        try {
            output.close()
        } catch (e: IOException) {
            throw DownloadDestinationWriteException("Failed to finalize destination file", e)
        }
        if (state.timedOut.get() || state.cancelled.get()) {
            throw TimeoutException("Out-of-band SSH download timed out")
        }
        transferSucceeded = true
        return Result.success(
            RemoteFileDownloadResult(remotePath = spec.validPath, bytesTransferred = bytesTransferred)
        )
    } catch (e: Exception) {
        spec.handles.cleanupPartialTargetOnce()
        val mapped = if (state.timedOut.get()) {
            TimeoutException("Out-of-band SSH download timed out")
        } else {
            mapSftpOperationFailure(e, spec.validPath)
        }
        return Result.failure(mapped)
    } finally {
        if (transferSucceeded) {
            runCatching { spec.handles.remoteInput?.close() }
            runCatching { spec.transport.disconnect() }
        } else {
            spec.handles.cleanupPartialTargetOnce()
        }
    }
}

@Suppress("LongParameterList")
internal suspend fun downloadRemoteFileOnTransport(
    transport: SftpDownloadTransport,
    remotePath: String,
    openOutputStream: () -> OutputStream?,
    onCleanupPartialTarget: () -> Unit,
    options: DownloadStreamOptions = DownloadStreamOptions(),
    onProgress: (bytesTransferred: Long, totalBytes: Long?) -> Unit = { _, _ -> }
): Result<RemoteFileDownloadResult> {
    val handles = DownloadTransferHandles(transport, onCleanupPartialTarget)
    val validPath = validateRemoteDownloadPath(remotePath)
    if (validPath == null) {
        handles.cleanupPartialTargetOnce()
        return Result.failure(DownloadInvalidPathException())
    }
    val spec = DownloadTransferSpec(
        transport = transport,
        validPath = validPath,
        openOutputStream = openOutputStream,
        handles = handles,
        options = options
    )
    return runWatchedDownloadIo(
        inactivityTimeoutMs = options.inactivityTimeoutMs,
        maxTotalTimeoutMs = options.maxTotalTimeoutMs,
        onAbortAndCleanup = { handles.cleanupPartialTargetOnce() },
        onLateCleanup = { handles.cleanupPartialTargetOnce() }
    ) { state ->
        executeDownloadTransfer(
            spec = spec,
            state = state,
            onProgress = onProgress
        )
    }
}
