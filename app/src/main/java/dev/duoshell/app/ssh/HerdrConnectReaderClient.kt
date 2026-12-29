/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

internal const val HERDR_WIRE_KIND_DATA = 0
internal const val HERDR_WIRE_KIND_CREDIT = 1
internal const val HERDR_WIRE_KIND_CLOSE = 2
internal const val HERDR_WIRE_HEADER_BYTES = 9
internal const val HERDR_ATTACH_DEFAULT_COLS = 120
internal const val HERDR_ATTACH_DEFAULT_ROWS = 40
internal const val HERDR_ATTACH_IDLE_COMPLETE_MS = 220L
internal const val HERDR_ATTACH_EMPTY_IDLE_MS = 450L

private const val HERDR_ATTACH_MIN_COLS = 20
private const val HERDR_ATTACH_MAX_COLS = 400
private const val HERDR_ATTACH_MIN_ROWS = 6
private const val HERDR_ATTACH_MAX_ROWS = 200
private const val HERDR_ATTACH_MIN_LINES = 50
private const val HERDR_ATTACH_POLL_STEP_MS = 25L
private const val HERDR_ATTACH_CLOSE_GRACE_MS = 40L
private const val HERDR_MAX_HELLO_LINE_BYTES = 65_536
private const val HERDR_NANOS_PER_MILLI = 1_000_000L

private val herdrConnectJson = Json { ignoreUnknownKeys = true }

internal data class HerdrWireFrame(
    val channel: Int,
    val kind: Int,
    val payload: ByteArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is HerdrWireFrame) return false
        return channel == other.channel && kind == other.kind && payload.contentEquals(other.payload)
    }

    override fun hashCode(): Int {
        var result = channel
        result = 31 * result + kind
        result = 31 * result + payload.contentHashCode()
        return result
    }
}

internal data class HerdrStyledHistoryPayload(
    val ansiBytes: ByteArray,
    val cols: Int,
    val rows: Int,
    val title: String,
    val isAgent: Boolean?
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is HerdrStyledHistoryPayload) return false
        return cols == other.cols &&
            rows == other.rows &&
            title == other.title &&
            isAgent == other.isAgent &&
            ansiBytes.contentEquals(other.ansiBytes)
    }

    override fun hashCode(): Int {
        var result = ansiBytes.contentHashCode()
        result = 31 * result + cols
        result = 31 * result + rows
        result = 31 * result + title.hashCode()
        result = 31 * result + (isAgent?.hashCode() ?: 0)
        return result
    }
}

internal data class HerdrStyledFetchOptions(
    val lines: Int = HERDR_READER_DEFAULT_LINES,
    val timeoutMs: Long = HERDR_READER_SSH_TIMEOUT_MS,
    val idleCompleteMs: Long = HERDR_ATTACH_IDLE_COMPLETE_MS,
    val emptyIdleMs: Long = HERDR_ATTACH_EMPTY_IDLE_MS
)

private data class AttachResponseMeta(
    val streamChannel: Int,
    val cols: Int,
    val rows: Int,
    val title: String,
    val isAgent: Boolean?
)

private class HerdrAttachPumpState(
    val options: HerdrStyledFetchOptions,
    val maxBytes: Int,
    val target: String
) {
    val writeLock = Any()
    val streamChannel = AtomicInteger(-1)
    val attachDoneAtNanos = AtomicLong(0L)
    val lastDataAtNanos = AtomicLong(0L)
    val receivedBytes = AtomicInteger(0)
    val settledByIdle = AtomicBoolean(false)
    val output = ByteArrayOutputStream()
    var cols: Int = HERDR_ATTACH_DEFAULT_COLS
    var rows: Int = HERDR_ATTACH_DEFAULT_ROWS
    var title: String = target
    var isAgent: Boolean? = null
    var attachError: String? = null
}

/**
 * Encodes one framed `hc connect` transport frame: `[channel: u32 LE][kind: u8][len: u32 LE][payload]`.
 */
internal fun encodeHerdrWireFrame(channel: Int, kind: Int, payload: ByteArray = ByteArray(0)): ByteArray {
    val out = ByteArray(HERDR_WIRE_HEADER_BYTES + payload.size)
    writeU32Le(out, 0, channel)
    out[4] = (kind and 0xFF).toByte()
    writeU32Le(out, 5, payload.size)
    if (payload.isNotEmpty()) {
        System.arraycopy(payload, 0, out, HERDR_WIRE_HEADER_BYTES, payload.size)
    }
    return out
}

internal fun encodeHerdrCreditFrame(channel: Int, creditBytes: Int): ByteArray {
    val payload = ByteArray(4)
    writeU32Le(payload, 0, creditBytes.coerceAtLeast(0))
    return encodeHerdrWireFrame(channel, HERDR_WIRE_KIND_CREDIT, payload)
}

internal fun encodeHerdrCloseFrame(channel: Int): ByteArray = encodeHerdrWireFrame(channel, HERDR_WIRE_KIND_CLOSE)

/**
 * Reads a single `\n`-terminated UTF-8 line byte-by-byte without buffering past the newline so
 * subsequent framed binary headers remain intact on [input].
 */
internal fun readHerdrJsonLine(input: InputStream, maxBytes: Int = HERDR_MAX_HELLO_LINE_BYTES): String? {
    val buf = ByteArrayOutputStream()
    while (true) {
        val next = input.read()
        if (next < 0) {
            return if (buf.size() == 0) null else stripTrailingCr(buf.toString(Charsets.UTF_8.name()))
        }
        if (next == '\n'.code) {
            return stripTrailingCr(buf.toString(Charsets.UTF_8.name()))
        }
        if (buf.size() >= maxBytes) {
            throw IOException("hc connect handshake line exceeded $maxBytes bytes")
        }
        buf.write(next)
    }
}

/**
 * Reads one length-prefixed frame from [input]. Returns `null` on clean EOF before the 9-byte header.
 */
internal fun readHerdrWireFrame(
    input: InputStream,
    maxPayloadBytes: Int = HERDR_READER_MAX_OUTPUT_BYTES
): HerdrWireFrame? {
    val header = ByteArray(HERDR_WIRE_HEADER_BYTES)
    val firstRead = readAtMostOrEof(input, header)
    if (firstRead == 0) return null
    if (firstRead < HERDR_WIRE_HEADER_BYTES) {
        throw IOException("Truncated hc wire frame header ($firstRead/${HERDR_WIRE_HEADER_BYTES} bytes)")
    }
    val channel = readU32Le(header, 0)
    val kind = header[4].toInt() and 0xFF
    val length = readU32Le(header, 5)
    if (length < 0 || length > maxPayloadBytes) {
        throw IOException("Invalid hc wire frame length: $length")
    }
    val payload = ByteArray(length)
    if (length > 0 && !readExactBytes(input, payload, 0, length)) {
        throw IOException("Truncated hc wire frame payload (expected $length bytes)")
    }
    return HerdrWireFrame(channel = channel, kind = kind, payload = payload)
}

/**
 * Builds a fish-safe POSIX `/bin/sh -c '<inner>'` command launching `hc connect` on stdout/stdin.
 */
internal fun buildHerdrConnectCommand(session: String? = null): String {
    val cleanSession = normalizeValidatedHerdrSession(session)
    val inner = buildString {
        append("PATH=\"$HERDR_PATH_PREFIX\"; export PATH; ")
        if (cleanSession != null) {
            append("HC_SESSION=\"$cleanSession\"; export HC_SESSION; ")
        }
        append("command -v hc >/dev/null 2>&1 || exit 127; ")
        append("exec hc connect")
    }
    return "/bin/sh -c '$inner'"
}

/**
 * Fetches ANSI-styled terminal history over `herdr-core`'s official read-only `hc connect` ->
 * `terminal.attach(observe = true)` stream. Never modifies remote state or uses `hct`.
 */
internal suspend fun fetchHerdrStyledHistory(
    target: String,
    session: String? = null,
    options: HerdrStyledFetchOptions = HerdrStyledFetchOptions(),
    runInteractive: suspend (
        command: String,
        timeoutMs: Long,
        block: suspend (BidirectionalExecChannel) -> Result<HerdrStyledHistoryPayload>
    ) -> Result<HerdrStyledHistoryPayload>
): Result<HerdrStyledHistoryPayload> {
    if (!isValidHerdrTarget(target)) {
        return Result.failure(IllegalArgumentException("Invalid hc target: $target"))
    }
    val cleanSession = runCatching { normalizeValidatedHerdrSession(session) }.getOrElse { err ->
        return Result.failure(err)
    }
    val command = buildHerdrConnectCommand(cleanSession)
    val clampedLines = options.lines.coerceIn(HERDR_ATTACH_MIN_LINES, HERDR_READER_MAX_LINES)
    return runInteractive(command, options.timeoutMs) { channel ->
        executeHerdrAttachHistoryExchange(
            channel = channel,
            target = target,
            lines = clampedLines,
            options = options
        )
    }
}

private suspend fun executeHerdrAttachHistoryExchange(
    channel: BidirectionalExecChannel,
    target: String,
    lines: Int,
    options: HerdrStyledFetchOptions
): Result<HerdrStyledHistoryPayload> = coroutineScope {
    val state = HerdrAttachPumpState(options = options, maxBytes = HERDR_READER_MAX_OUTPUT_BYTES, target = target)
    var idleWatcher: kotlinx.coroutines.Job? = null
    try {
        performHelloHandshake(channel)
        sendAttachRequest(channel, state, target, lines)
        idleWatcher = launch(Dispatchers.Default) {
            watchAttachIdleCompletion(channel, state)
        }
        drainAttachFrames(channel, state)
    } catch (ce: CancellationException) {
        throw ce
    } catch (e: IOException) {
        if (!state.settledByIdle.get()) {
            return@coroutineScope Result.failure(e)
        }
    } catch (e: Exception) {
        return@coroutineScope Result.failure(e)
    } finally {
        idleWatcher?.cancel()
        runCatching { channel.close() }
    }
    buildStyledHistoryResult(state)
}

private fun performHelloHandshake(channel: BidirectionalExecChannel) {
    val helloReq = buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", 1)
        put("method", "hello")
        put("params", buildJsonObject { put("framed", true) })
    }.toString() + "\n"
    channel.stdin.write(helloReq.toByteArray(Charsets.UTF_8))
    channel.stdin.flush()

    val line = readHerdrJsonLine(channel.stdout)
        ?: throw IOException("hc connect closed before hello response")
    val obj = herdrConnectJson.parseToJsonElement(line) as? JsonObject
        ?: throw IOException("Invalid hello JSON from hc connect")
    if (obj["error"] != null) {
        throw IllegalStateException("hc connect hello error: ${obj["error"]}")
    }
    if (obj["result"] == null) {
        throw IOException("hc connect hello missing result")
    }
}

private fun sendAttachRequest(
    channel: BidirectionalExecChannel,
    state: HerdrAttachPumpState,
    target: String,
    lines: Int
) {
    val attachReq = buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", 2)
        put("method", "terminal.attach")
        put(
            "params",
            buildJsonObject {
                put("terminal", target)
                put("cols", HERDR_ATTACH_DEFAULT_COLS)
                put("rows", HERDR_ATTACH_DEFAULT_ROWS)
                put("observe", true)
                put("history", lines)
            }
        )
    }.toString().toByteArray(Charsets.UTF_8)
    synchronized(state.writeLock) {
        channel.stdin.write(encodeHerdrWireFrame(channel = 0, kind = HERDR_WIRE_KIND_DATA, payload = attachReq))
        channel.stdin.flush()
    }
}

private suspend fun watchAttachIdleCompletion(channel: BidirectionalExecChannel, state: HerdrAttachPumpState) {
    val dataIdleNanos = state.options.idleCompleteMs.coerceAtLeast(50L) * HERDR_NANOS_PER_MILLI
    val emptyIdleNanos = state.options.emptyIdleMs.coerceAtLeast(100L) * HERDR_NANOS_PER_MILLI
    while (currentCoroutineContext().isActive) {
        delay(HERDR_ATTACH_POLL_STEP_MS)
        val ch = state.streamChannel.get()
        if (ch < 0) continue
        val now = System.nanoTime()
        val hasBytes = state.receivedBytes.get() > 0
        val refTime = if (hasBytes) state.lastDataAtNanos.get() else state.attachDoneAtNanos.get()
        val threshold = if (hasBytes) dataIdleNanos else emptyIdleNanos
        if (now - refTime >= threshold) {
            if (state.settledByIdle.compareAndSet(false, true)) {
                sendCloseFrameSafely(channel, state, ch)
                delay(HERDR_ATTACH_CLOSE_GRACE_MS)
                channel.close()
            }
            return
        }
    }
}

private suspend fun drainAttachFrames(channel: BidirectionalExecChannel, state: HerdrAttachPumpState) {
    while (currentCoroutineContext().isActive) {
        val frame = readHerdrWireFrame(channel.stdout, state.maxBytes) ?: break
        currentCoroutineContext().ensureActive()
        val shouldContinue = processIncomingWireFrame(channel, state, frame)
        if (!shouldContinue) break
    }
}

private fun processIncomingWireFrame(
    channel: BidirectionalExecChannel,
    state: HerdrAttachPumpState,
    frame: HerdrWireFrame
): Boolean {
    if (frame.channel == 0 && frame.kind == HERDR_WIRE_KIND_DATA) {
        return handleControlChannelData(state, frame.payload)
    }
    val activeStream = state.streamChannel.get()
    if (activeStream < 0 || frame.channel != activeStream) return true
    return when (frame.kind) {
        HERDR_WIRE_KIND_DATA -> handleStreamDataFrame(channel, state, activeStream, frame.payload)
        HERDR_WIRE_KIND_CLOSE -> {
            state.settledByIdle.set(true)
            false
        }
        else -> true
    }
}

private fun handleControlChannelData(state: HerdrAttachPumpState, payload: ByteArray): Boolean {
    val text = payload.toString(Charsets.UTF_8).trim()
    if (text.isEmpty()) return true
    val obj = runCatching { herdrConnectJson.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return true
    val id = (obj["id"] as? JsonPrimitive)?.intOrNull ?: return true
    if (id != 2) return true

    val errorEl = obj["error"]
    if (errorEl != null) {
        state.attachError = errorEl.toString()
        return false
    }
    val meta = parseAttachResponseMeta(obj["result"] as? JsonObject, state.target)
    if (meta == null) {
        state.attachError = "Missing channel in terminal.attach result"
        return false
    }
    state.cols = meta.cols
    state.rows = meta.rows
    state.title = meta.title
    state.isAgent = meta.isAgent
    val now = System.nanoTime()
    state.attachDoneAtNanos.set(now)
    state.lastDataAtNanos.compareAndSet(0L, now)
    state.streamChannel.set(meta.streamChannel)
    return true
}

private fun handleStreamDataFrame(
    channel: BidirectionalExecChannel,
    state: HerdrAttachPumpState,
    streamChannel: Int,
    payload: ByteArray
): Boolean {
    if (payload.isEmpty()) return true
    val remaining = state.maxBytes - state.output.size()
    if (remaining > 0) {
        val count = minOf(payload.size, remaining)
        state.output.write(payload, 0, count)
        state.receivedBytes.addAndGet(count)
        state.lastDataAtNanos.set(System.nanoTime())
    }
    sendCreditFrameSafely(channel, state, streamChannel, payload.size)
    if (state.output.size() >= state.maxBytes) {
        state.settledByIdle.set(true)
        sendCloseFrameSafely(channel, state, streamChannel)
        return false
    }
    return true
}

private fun parseAttachResponseMeta(resultObj: JsonObject?, target: String): AttachResponseMeta? {
    resultObj ?: return null
    val channelId = (resultObj["channel"] as? JsonPrimitive)?.intOrNull ?: return null
    val terminalObj = resultObj["terminal"] as? JsonObject
    val cols = (terminalObj?.get("cols") as? JsonPrimitive)?.intOrNull
        ?.coerceIn(HERDR_ATTACH_MIN_COLS, HERDR_ATTACH_MAX_COLS)
        ?: HERDR_ATTACH_DEFAULT_COLS
    val rows = (terminalObj?.get("rows") as? JsonPrimitive)?.intOrNull
        ?.coerceIn(HERDR_ATTACH_MIN_ROWS, HERDR_ATTACH_MAX_ROWS)
        ?: HERDR_ATTACH_DEFAULT_ROWS
    val detail = terminalObj?.let { parseHerdrTerminalDetail(it.toString()) }
    val title = detail?.name?.takeIf { it.isNotBlank() }
        ?: detail?.title?.takeIf { it.isNotBlank() }
        ?: detail?.address?.takeIf { it.isNotBlank() }
        ?: target
    val isAgent = detail?.let(::isHerdrAgentTerminal)
    return AttachResponseMeta(
        streamChannel = channelId,
        cols = cols,
        rows = rows,
        title = title,
        isAgent = isAgent
    )
}

private fun buildStyledHistoryResult(state: HerdrAttachPumpState): Result<HerdrStyledHistoryPayload> {
    val err = state.attachError
    if (err != null) {
        return Result.failure(IllegalStateException("terminal.attach failed: $err"))
    }
    if (state.streamChannel.get() < 0 || state.output.size() == 0) {
        return Result.failure(IllegalStateException("No terminal history received from hc connect"))
    }
    return Result.success(
        HerdrStyledHistoryPayload(
            ansiBytes = state.output.toByteArray(),
            cols = state.cols,
            rows = state.rows,
            title = state.title,
            isAgent = state.isAgent
        )
    )
}

private fun sendCreditFrameSafely(
    channel: BidirectionalExecChannel,
    state: HerdrAttachPumpState,
    streamChannel: Int,
    creditBytes: Int
) {
    if (creditBytes <= 0) return
    runCatching {
        synchronized(state.writeLock) {
            channel.stdin.write(encodeHerdrCreditFrame(streamChannel, creditBytes))
            channel.stdin.flush()
        }
    }
}

private fun sendCloseFrameSafely(channel: BidirectionalExecChannel, state: HerdrAttachPumpState, streamChannel: Int) {
    runCatching {
        synchronized(state.writeLock) {
            channel.stdin.write(encodeHerdrCloseFrame(streamChannel))
            channel.stdin.flush()
        }
    }
}

private fun stripTrailingCr(line: String): String = if (line.endsWith('\r')) line.dropLast(1) else line

private fun writeU32Le(buf: ByteArray, offset: Int, value: Int) {
    buf[offset] = (value and 0xFF).toByte()
    buf[offset + 1] = ((value ushr 8) and 0xFF).toByte()
    buf[offset + 2] = ((value ushr 16) and 0xFF).toByte()
    buf[offset + 3] = ((value ushr 24) and 0xFF).toByte()
}

private fun readU32Le(buf: ByteArray, offset: Int): Int = (buf[offset].toInt() and 0xFF) or
    ((buf[offset + 1].toInt() and 0xFF) shl 8) or
    ((buf[offset + 2].toInt() and 0xFF) shl 16) or
    ((buf[offset + 3].toInt() and 0xFF) shl 24)

private fun readAtMostOrEof(input: InputStream, dest: ByteArray): Int {
    var total = 0
    while (total < dest.size) {
        val n = input.read(dest, total, dest.size - total)
        if (n < 0) break
        total += n
    }
    return total
}

private fun readExactBytes(input: InputStream, dest: ByteArray, offset: Int, length: Int): Boolean {
    var total = 0
    while (total < length) {
        val n = input.read(dest, offset + total, length - total)
        if (n < 0) return false
        total += n
    }
    return true
}
