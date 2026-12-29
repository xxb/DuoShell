/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import com.jcraft.jsch.ChannelExec
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.UUID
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
import kotlinx.coroutines.withContext

internal const val MAX_UPLOAD_FILE_BYTES = 100L * 1024L * 1024L
internal const val DEFAULT_UPLOAD_INACTIVITY_TIMEOUT_MS = 30_000L
internal const val DEFAULT_UPLOAD_MAX_TOTAL_TIMEOUT_MS = 10L * 60L * 1000L
internal const val UPLOAD_STREAM_BUFFER_BYTES = 32 * 1024
internal const val MAX_SANDBOX_UPLOAD_CACHE_FILES = 20

private const val MAX_SAFE_FILENAME_LEN = 128
private const val MAX_SAFE_STEM_LEN = 48
private const val MAX_SAFE_TIMESTAMP_LEN = 24
private const val NANOS_PER_MILLISECOND = 1_000_000L

private val COMPOUND_ARCHIVE_EXTENSIONS = listOf(
    ".tar.gz",
    ".tar.bz2",
    ".tar.xz",
    ".tar.zst",
    ".tar.lz4"
)
private val SIMPLE_EXT_REGEX = Regex("^[A-Za-z0-9]{1,16}$")
private val COMMIT_TOKEN_REGEX = Regex("^[A-Za-z0-9]{16,64}$")
private val NON_SAFE_STEM_CHARS_REGEX = Regex("[^A-Za-z0-9_-]+")
private val OPAQUE_MIME_TYPES = setOf(
    "*/*",
    "application/octet-stream",
    "binary/octet-stream"
)
private val FALLBACK_MIME_EXTENSIONS = mapOf(
    "image/heic" to "heic",
    "image/heif" to "heif",
    "image/avif" to "avif",
    "image/webp" to "webp",
    "image/jpeg" to "jpg",
    "image/png" to "png",
    "application/pdf" to "pdf",
    "text/plain" to "txt",
    "text/markdown" to "md",
    "application/json" to "json",
    "text/yaml" to "yaml",
    "application/x-yaml" to "yaml",
    "application/zip" to "zip",
    "application/gzip" to "gz"
)

internal class UploadFileTooLargeException(val maxBytes: Long) :
    IllegalStateException("File exceeds maximum upload size ($maxBytes bytes)")

internal class UploadSourceReadException(message: String, cause: Throwable? = null) :
    IOException(message, cause)

internal class UploadSourcePermissionException(cause: Throwable? = null) :
    SecurityException("Missing file read permission", cause)

internal data class PickedFileMetadata(
    val displayName: String?,
    val mimeType: String?,
    val reportedSizeBytes: Long?
)

internal data class StreamExecOptions(
    val maxBytes: Long = MAX_UPLOAD_FILE_BYTES,
    val inactivityTimeoutMs: Long = DEFAULT_UPLOAD_INACTIVITY_TIMEOUT_MS,
    val maxTotalTimeoutMs: Long = DEFAULT_UPLOAD_MAX_TOTAL_TIMEOUT_MS,
    val maxOutputBytes: Int = DEFAULT_OUT_OF_BAND_OUTPUT_BYTES,
    val commitToken: String? = null
)

internal fun generateUploadCommitToken(): String = UUID.randomUUID().toString().replace("-", "")

internal fun resolveExtensionForMimeType(mimeType: String?): String? {
    val normalized = mimeType
        ?.substringBefore(';')
        ?.trim()
        ?.lowercase(Locale.US)
        ?.takeIf { it.isNotEmpty() }
        ?: return null
    if (normalized in OPAQUE_MIME_TYPES) return null

    val androidExt = runCatching {
        MimeTypeMap.getSingleton()?.getExtensionFromMimeType(normalized)
    }.getOrNull()
        ?.trim()
        ?.trimStart('.')
        ?.takeIf { SIMPLE_EXT_REGEX.matches(it) }
    if (androidExt != null) return androidExt

    return FALLBACK_MIME_EXTENSIONS[normalized]
        ?.takeIf { SIMPLE_EXT_REGEX.matches(it) }
}

private fun splitRawNameAndExtension(rawBaseName: String): Pair<String, String> {
    val trimmed = rawBaseName.trim()
    if (trimmed.isEmpty()) return "" to ""

    val lower = trimmed.lowercase(Locale.US)
    for (compound in COMPOUND_ARCHIVE_EXTENSIONS) {
        if (lower.endsWith(compound)) {
            val idx = trimmed.length - compound.length
            return if (idx == 0) {
                "" to trimmed
            } else {
                trimmed.substring(0, idx) to trimmed.substring(idx)
            }
        }
    }

    val dotIdx = trimmed.lastIndexOf('.')
    if (dotIdx > 0 && dotIdx < trimmed.lastIndex) {
        val candidateExt = trimmed.substring(dotIdx + 1)
        if (SIMPLE_EXT_REGEX.matches(candidateExt)) {
            return trimmed.substring(0, dotIdx) to ".$candidateExt"
        }
    }
    return trimmed to ""
}

private fun cleanStemToken(rawStem: String, maxLen: Int): String = rawStem
    .replace(NON_SAFE_STEM_CHARS_REGEX, "_")
    .trim { it == '_' || it == '-' }
    .take(maxLen)
    .trim { it == '_' || it == '-' }

internal fun sanitizeUploadFileName(rawFileName: String): String {
    val baseName = rawFileName
        .substringAfterLast('/')
        .substringAfterLast('\\')
        .trim()
    val (rawStem, safeExt) = splitRawNameAndExtension(baseName)
    val maxStemLen = (MAX_SAFE_FILENAME_LEN - safeExt.length).coerceAtLeast(1)
    val cleanStem = cleanStemToken(rawStem, maxStemLen).ifEmpty { "file" }
    return "$cleanStem$safeExt"
}

internal fun buildSafeUploadFileName(
    rawDisplayName: String?,
    mimeType: String?,
    timestampSuffix: String,
    mimeExtensionResolver: (String?) -> String? = ::resolveExtensionForMimeType
): String {
    val baseName = rawDisplayName
        .orEmpty()
        .substringAfterLast('/')
        .substringAfterLast('\\')
        .trim()
    val (rawStem, existingExt) = splitRawNameAndExtension(baseName)
    val finalExt = if (existingExt.isNotEmpty()) {
        existingExt
    } else {
        mimeExtensionResolver(mimeType)
            ?.trim()
            ?.trimStart('.')
            ?.takeIf { SIMPLE_EXT_REGEX.matches(it) }
            ?.let { ".$it" }
            .orEmpty()
    }
    val cleanStem = cleanStemToken(rawStem, MAX_SAFE_STEM_LEN).ifEmpty { "file" }
    val safeTimestamp = cleanStemToken(timestampSuffix, MAX_SAFE_TIMESTAMP_LEN)
    val combined = if (safeTimestamp.isNotEmpty()) {
        "${cleanStem}_$safeTimestamp$finalExt"
    } else {
        "$cleanStem$finalExt"
    }
    return sanitizeUploadFileName(combined)
}

/**
 * Builds a POSIX `/bin/sh -c '<inner>'` upload command safe for non-POSIX login shells (e.g. `fish`),
 * enforcing `umask 077`, private `0700` directory checks without symlink following, and `0600` mode.
 * When [commitToken] is provided, the remote script verifies and strips the trailing commit token
 * before publishing the staged file so truncated transfers never produce a partial destination file.
 */
internal fun buildRemoteFileUploadCommand(rawFileName: String, commitToken: String? = null): String {
    if (commitToken != null) {
        require(COMMIT_TOKEN_REGEX.matches(commitToken)) { "Invalid upload commit token" }
    }
    val safeFileName = sanitizeUploadFileName(rawFileName)
    val inner = buildString {
        append("umask 077 || exit 1; ")
        append("u=\$(id -u 2>/dev/null || echo user); ")
        append("d=\"/tmp/duoshell_\$u\"; ")
        append("ok=0; ")
        append("if [ ! -e \"\$d\" ] && [ ! -L \"\$d\" ] && mkdir \"\$d\" 2>/dev/null; then ")
        append("chmod 700 \"\$d\" 2>/dev/null && [ -d \"\$d\" ] && [ ! -L \"\$d\" ] && [ -O \"\$d\" ] && ")
        append("case \"\$(LC_ALL=C ls -ld \"\$d\" 2>/dev/null)\" in drwx------*) ok=1 ;; esac; ")
        append("elif [ -d \"\$d\" ] && [ ! -L \"\$d\" ] && [ -O \"\$d\" ] && chmod 700 \"\$d\" 2>/dev/null; then ")
        append("case \"\$(LC_ALL=C ls -ld \"\$d\" 2>/dev/null)\" in drwx------*) ok=1 ;; esac; ")
        append("fi; ")
        append("if [ \"\$ok\" -ne 1 ]; then ")
        append("d=\$(mktemp -d \"/tmp/duoshell_\${u}_XXXXXX\" 2>/dev/null) || d=\"\"; ")
        append(
            "if [ -n \"\$d\" ] && [ -d \"\$d\" ] && [ ! -L \"\$d\" ] && [ -O \"\$d\" ] && chmod 700 \"\$d\" 2>/dev/null; then "
        )
        append("case \"\$(LC_ALL=C ls -ld \"\$d\" 2>/dev/null)\" in drwx------*) ok=1 ;; esac; ")
        append("fi; ")
        append("fi; ")
        append("if [ \"\$ok\" -ne 1 ]; then ")
        append("echo \"Refusing upload: cannot secure private 0700 directory\" >&2; exit 1; ")
        append("fi; ")
        append("f=\"\$d/$safeFileName\"; ")
        append("t=\$(mktemp \"\$d/.part_XXXXXX\" 2>/dev/null) || t=\"\$d/.part_\$\$\"; ")
        if (commitToken == null) {
            append("trap \"rm -f \$t 2>/dev/null\" HUP INT TERM EXIT; ")
            append(
                "if cat > \"\$t\" && chmod 600 \"\$t\" && rm -f \"\$f\" 2>/dev/null && " +
                    "mv -f \"\$t\" \"\$f\" && chmod 600 \"\$f\"; then "
            )
            append("printf %s \"\$f\"; ")
            append("else rm -f \"\$t\" 2>/dev/null; exit 1; fi")
        } else {
            val tokenLen = commitToken.length
            append("trap \"rm -f \$t \$t.cut 2>/dev/null\" HUP INT TERM EXIT; ")
            append(
                "if cat > \"\$t\" && sz=\$(wc -c < \"\$t\") && set -- \$sz && sz=\$1 && " +
                    "[ -n \"\$sz\" ] && [ \"\$sz\" -ge $tokenLen ] && " +
                    "[ \"\$(tail -c $tokenLen \"\$t\")\" = \"$commitToken\" ] && " +
                    "n=\$((sz - $tokenLen)) && " +
                    "{ if [ \"\$n\" -eq 0 ]; then : > \"\$t\"; " +
                    "elif truncate -s \"\$n\" \"\$t\" 2>/dev/null; then :; " +
                    "else head -c \"\$n\" \"\$t\" > \"\$t.cut\" && mv -f \"\$t.cut\" \"\$t\"; fi; } && " +
                    "chmod 600 \"\$t\" && rm -f \"\$f\" 2>/dev/null && mv -f \"\$t\" \"\$f\" && chmod 600 \"\$f\"; then "
            )
            append("printf %s \"\$f\"; ")
            append("else rm -f \"\$t\" \"\$t.cut\" 2>/dev/null; exit 1; fi")
        }
    }
    return "/bin/sh -c '$inner'"
}

internal suspend fun resolvePickedFileMetadata(context: Context, uri: Uri): PickedFileMetadata =
    withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val mimeType = runCatching { resolver.getType(uri) }.getOrNull()
        var displayName: String? = null
        var reportedSize: Long? = null

        runCatching {
            resolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameCol = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameCol >= 0 && !cursor.isNull(nameCol)) {
                        displayName = cursor.getString(nameCol)?.takeIf { it.isNotBlank() }
                    }
                    val sizeCol = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeCol >= 0 && !cursor.isNull(sizeCol)) {
                        val rawSize = cursor.getLong(sizeCol)
                        if (rawSize >= 0L) {
                            reportedSize = rawSize
                        }
                    }
                }
            }
        }

        if (displayName == null) {
            displayName = uri.lastPathSegment
                ?.substringAfterLast('/')
                ?.substringAfterLast(':')
                ?.takeIf { it.isNotBlank() }
        }
        if (reportedSize == null && uri.scheme.equals("file", ignoreCase = true)) {
            reportedSize = uri.path
                ?.let(::File)
                ?.takeIf { it.isFile }
                ?.length()
        }

        PickedFileMetadata(
            displayName = displayName,
            mimeType = mimeType,
            reportedSizeBytes = reportedSize
        )
    }

private fun readSourceChunk(stdinSource: InputStream, buffer: ByteArray): Int = try {
    stdinSource.read(buffer)
} catch (e: SecurityException) {
    throw UploadSourcePermissionException(e)
} catch (e: IOException) {
    throw UploadSourceReadException("无法读取所选文件", e)
}

private object UploadIoPool {
    private val exceptionHandler = CoroutineExceptionHandler { _, _ -> }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)
}

private suspend fun ensureUploadActive(state: StreamWatchdogState) {
    if (state.timedOut.get() || state.cancelled.get()) {
        throw TimeoutException("Out-of-band SSH stream upload timed out")
    }
    currentCoroutineContext().ensureActive()
}

private fun flushStreamWithCommitToken(
    stdinStream: OutputStream,
    totalBytes: Long,
    commitToken: String?,
    state: StreamWatchdogState
) {
    if (commitToken != null) {
        stdinStream.write(commitToken.toByteArray(Charsets.US_ASCII))
        state.lastActivityNanos.set(System.nanoTime())
    }
    if (totalBytes > 0L || commitToken != null) {
        stdinStream.flush()
    }
}

private suspend fun writeOutOfBandStream(
    exec: ChannelExec,
    stdinStream: OutputStream,
    stdinSource: InputStream,
    options: StreamExecOptions,
    state: StreamWatchdogState
) {
    val maxBytes = options.maxBytes.coerceAtLeast(1L)
    val buffer = ByteArray(UPLOAD_STREAM_BUFFER_BYTES)
    var totalBytes = 0L
    var writeSucceeded = false
    try {
        while (true) {
            ensureUploadActive(state)
            val n = readSourceChunk(stdinSource, buffer)
            if (n < 0) break
            if (n == 0) continue

            if (totalBytes + n > maxBytes) {
                state.sizeLimitExceeded.set(true)
                runCatching { exec.disconnect() }
                throw UploadFileTooLargeException(maxBytes)
            }
            totalBytes += n
            stdinStream.write(buffer, 0, n)
            state.lastActivityNanos.set(System.nanoTime())
        }
        ensureUploadActive(state)
        flushStreamWithCommitToken(stdinStream, totalBytes, options.commitToken, state)
        writeSucceeded = true
    } finally {
        if (!writeSucceeded) {
            runCatching { exec.disconnect() }
        }
        // Always close stdin so remote `cat` receives EOF and exits cleanly even for 0-byte files.
        runCatching { stdinStream.close() }
    }
}

private class StreamWatchdogState(
    nowNanos: Long = System.nanoTime()
) {
    val timedOut = AtomicBoolean(false)
    val cancelled = AtomicBoolean(false)
    val settled = AtomicBoolean(false)
    val sizeLimitExceeded = AtomicBoolean(false)
    val lastActivityNanos = AtomicLong(nowNanos)
    val startedNanos: Long = nowNanos
}

private fun launchActivityWatchdog(
    inactivityTimeoutMs: Long,
    maxTotalTimeoutMs: Long,
    state: StreamWatchdogState,
    onAbort: () -> Unit,
    onTimeout: () -> Unit
): Job = UploadIoPool.scope.launch(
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
                onAbort()
                onTimeout()
            }
            return@launch
        }
    }
}

private suspend fun collectOutOfBandStreamOutput(
    exec: ChannelExec,
    stdoutStream: InputStream,
    stderrStream: InputStream,
    maxStdoutBytes: Int,
    state: StreamWatchdogState
): Pair<String, String>? {
    val stdoutBuf = ByteArrayOutputStream()
    val stderrBuf = ByteArrayOutputStream()
    val tmp = ByteArray(UPLOAD_STREAM_BUFFER_BYTES)

    while (true) {
        val readOut = drainOutOfBandStream(stdoutStream, stdoutBuf, maxStdoutBytes, tmp)
        val readErr = drainOutOfBandStream(stderrStream, stderrBuf, DEFAULT_OUT_OF_BAND_OUTPUT_BYTES, tmp)
        if (readOut || readErr) {
            state.lastActivityNanos.set(System.nanoTime())
        }
        if (state.timedOut.get() || state.cancelled.get()) return null
        currentCoroutineContext().ensureActive()
        if (exec.isClosed) {
            drainOutOfBandStream(stdoutStream, stdoutBuf, maxStdoutBytes, tmp)
            drainOutOfBandStream(stderrStream, stderrBuf, DEFAULT_OUT_OF_BAND_OUTPUT_BYTES, tmp)
            break
        }
        if (!readOut && !readErr) {
            delay(20L)
        }
    }
    return stdoutBuf.toString(Charsets.UTF_8.name()) to stderrBuf.toString(Charsets.UTF_8.name()).trim()
}

private suspend fun <T> runWatchedUploadIo(
    inactivityTimeoutMs: Long,
    maxTotalTimeoutMs: Long,
    onAbort: () -> Unit,
    onLateCleanup: () -> Unit = {},
    block: suspend (StreamWatchdogState) -> Result<T>
): Result<T> {
    val safeInactivityMs = inactivityTimeoutMs.coerceAtLeast(250L)
    val safeMaxTotalMs = maxTotalTimeoutMs.coerceAtLeast(safeInactivityMs)
    currentCoroutineContext().ensureActive()

    val state = StreamWatchdogState()
    val outcome = CompletableDeferred<Result<T>>()
    val watchdogJob = launchActivityWatchdog(
        inactivityTimeoutMs = safeInactivityMs,
        maxTotalTimeoutMs = safeMaxTotalMs,
        state = state,
        onAbort = onAbort,
        onTimeout = {
            outcome.complete(Result.failure(TimeoutException("Out-of-band SSH stream upload timed out")))
        }
    )
    val ioJob = UploadIoPool.scope.launch {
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
            if (state.settled.compareAndSet(false, true)) {
                outcome.complete(Result.failure(t))
            } else {
                onLateCleanup()
            }
        }
    }
    try {
        return outcome.await()
    } catch (e: CancellationException) {
        if (state.settled.compareAndSet(false, true)) {
            state.cancelled.set(true)
            onAbort()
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

private fun mapExecStreamException(e: Exception, state: StreamWatchdogState, safeMaxBytes: Long): Result<String> =
    when {
        state.sizeLimitExceeded.get() -> Result.failure(UploadFileTooLargeException(safeMaxBytes))
        state.timedOut.get() -> Result.failure(TimeoutException("Out-of-band SSH stream upload timed out"))
        e is UploadFileTooLargeException -> Result.failure(e)
        e is UploadSourcePermissionException -> Result.failure(e)
        e is UploadSourceReadException -> Result.failure(e)
        else -> Result.failure(e)
    }

private suspend fun runExecUploadIo(
    exec: ChannelExec,
    stdinSource: InputStream,
    options: StreamExecOptions,
    state: StreamWatchdogState
): Result<String> {
    val safeInactivityMs = options.inactivityTimeoutMs.coerceAtLeast(250L)
    val safeMaxBytes = options.maxBytes.coerceAtLeast(1L)
    val connectTimeoutMs = safeInactivityMs.coerceAtMost(10_000L).toInt()
    val safeMaxStdoutBytes = options.maxOutputBytes.coerceIn(1024, MAX_OUT_OF_BAND_OUTPUT_BYTES)
    try {
        val stdoutStream = exec.inputStream
        val stderrStream = exec.errStream
        val stdinStream = exec.outputStream
        exec.connect(connectTimeoutMs)
        currentCoroutineContext().ensureActive()

        writeOutOfBandStream(exec, stdinStream, stdinSource, options, state)
        currentCoroutineContext().ensureActive()

        val outputs = if (state.timedOut.get() || state.cancelled.get()) {
            null
        } else {
            collectOutOfBandStreamOutput(exec, stdoutStream, stderrStream, safeMaxStdoutBytes, state)
        }
        if (outputs == null) {
            return Result.failure(TimeoutException("Out-of-band SSH stream upload timed out"))
        }
        val (stdoutStr, stderrStr) = outputs
        val exitCode = exec.exitStatus
        return if (exitCode == 0) {
            Result.success(stdoutStr)
        } else {
            val detail = stderrStr.ifBlank { "Remote command exited with status $exitCode" }
            Result.failure(IllegalStateException(detail))
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        return mapExecStreamException(e, state, safeMaxBytes)
    } finally {
        runCatching { exec.disconnect() }
    }
}

internal suspend fun execOutOfBandStreamOnChannel(
    exec: ChannelExec,
    stdinSource: InputStream,
    options: StreamExecOptions = StreamExecOptions()
): Result<String> {
    val releaseResources = {
        runCatching { exec.disconnect() }
        runCatching { stdinSource.close() }
        Unit
    }
    return runWatchedUploadIo(
        inactivityTimeoutMs = options.inactivityTimeoutMs,
        maxTotalTimeoutMs = options.maxTotalTimeoutMs,
        onAbort = releaseResources
    ) { state ->
        runExecUploadIo(exec, stdinSource, options, state)
    }
}

private fun copyBoundedStream(input: InputStream, output: OutputStream, maxBytes: Long, onProgress: () -> Unit = {}) {
    val buffer = ByteArray(UPLOAD_STREAM_BUFFER_BYTES)
    var totalBytes = 0L
    while (true) {
        val n = readSourceChunk(input, buffer)
        if (n < 0) break
        if (n == 0) continue
        if (totalBytes + n > maxBytes) {
            throw UploadFileTooLargeException(maxBytes)
        }
        totalBytes += n
        output.write(buffer, 0, n)
        onProgress()
    }
    output.flush()
}

internal fun writeStreamToSandboxFile(
    uploadsDir: File,
    safeFileName: String,
    input: InputStream,
    maxBytes: Long = MAX_UPLOAD_FILE_BYTES,
    onProgress: () -> Unit = {}
): File {
    if (!uploadsDir.exists()) {
        uploadsDir.mkdirs()
    }
    val outFile = File(uploadsDir, sanitizeUploadFileName(safeFileName))
    val safeMaxBytes = maxBytes.coerceAtLeast(1L)
    try {
        FileOutputStream(outFile).use { output ->
            copyBoundedStream(input, output, safeMaxBytes, onProgress)
        }
        return outFile
    } catch (t: Throwable) {
        runCatching { outFile.delete() }
        throw t
    }
}

internal suspend fun uploadStreamToSandboxWithWatchdog(
    uploadsDir: File,
    safeFileName: String,
    input: InputStream,
    options: StreamExecOptions = StreamExecOptions()
): Result<String> {
    val cleanName = sanitizeUploadFileName(safeFileName)
    val outFile = File(uploadsDir, cleanName)
    val releaseResources = {
        runCatching { input.close() }
        runCatching { outFile.delete() }
        Unit
    }
    return runWatchedUploadIo(
        inactivityTimeoutMs = options.inactivityTimeoutMs,
        maxTotalTimeoutMs = options.maxTotalTimeoutMs,
        onAbort = releaseResources,
        onLateCleanup = { runCatching { outFile.delete() } }
    ) { state ->
        try {
            val saved = writeStreamToSandboxFile(
                uploadsDir = uploadsDir,
                safeFileName = cleanName,
                input = input,
                maxBytes = options.maxBytes,
                onProgress = {
                    if (state.timedOut.get() || state.cancelled.get()) {
                        throw CancellationException("Sandbox upload aborted")
                    }
                    state.lastActivityNanos.set(System.nanoTime())
                }
            )
            pruneUploadCache(uploadsDir, keepFile = saved)
            Result.success(saved.absolutePath)
        } catch (e: CancellationException) {
            runCatching { outFile.delete() }
            throw e
        } catch (e: Exception) {
            runCatching { outFile.delete() }
            val mapped = if (state.timedOut.get()) {
                TimeoutException("Out-of-band SSH stream upload timed out")
            } else {
                e
            }
            Result.failure(mapped)
        }
    }
}

internal fun pruneUploadCache(dir: File, maxFiles: Int = MAX_SANDBOX_UPLOAD_CACHE_FILES, keepFile: File? = null) {
    val safeMax = maxFiles.coerceAtLeast(1)
    val files = dir.listFiles { file -> file.isFile } ?: return
    if (files.size <= safeMax) return
    val candidates = files
        .filter { keepFile == null || it.absolutePath != keepFile.absolutePath }
        .sortedWith(compareBy<File> { it.lastModified() }.thenBy { it.name })
    val toDelete = (files.size - safeMax).coerceAtMost(candidates.size)
    for (i in 0 until toDelete) {
        runCatching { candidates[i].delete() }
    }
}
