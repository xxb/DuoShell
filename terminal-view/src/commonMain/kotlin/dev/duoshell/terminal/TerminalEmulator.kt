/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.terminal

import kotlin.concurrent.Volatile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class SpecialKey {
    ENTER,
    BACKSPACE,
    TAB,
    SHIFT_TAB,
    ESCAPE,
    UP,
    DOWN,
    LEFT,
    RIGHT,
    PAGE_UP,
    PAGE_DOWN,
    HOME,
    END,
    INSERT,
    DELETE,
    F1,
    F2,
    F3,
    F4,
    F5,
    F6,
    F7,
    F8,
    F9,
    F10,
    F11,
    F12
}

/**
 * Modifier key flags used by [TerminalEmulator] when encoding terminal key sequences.
 */
data class TerminalKeyModifiers(
    val shift: Boolean = false,
    val alt: Boolean = false,
    val ctrl: Boolean = false,
    val superMod: Boolean = false
) {
    val hasNonShift: Boolean
        get() = alt || ctrl || superMod

    val hasAny: Boolean
        get() = shift || hasNonShift
}

private fun stripWhitespace(raw: String): String = buildString(raw.length) {
    for (ch in raw) {
        if (!ch.isWhitespace()) append(ch)
    }
}

private fun isForbiddenDownloadPathChar(ch: Char): Boolean {
    return ch.isISOControl() ||
        ch == '\u2028' ||
        ch == '\u2029' ||
        ch in '\u202A'..'\u202E' ||
        ch in '\u2066'..'\u2069' ||
        ch == '\u200E' ||
        ch == '\u200F' ||
        ch == '\u061C'
}

/**
 * Decodes and validates a Base64-encoded UTF-8 remote absolute file path carried by
 * `OSC 777;duoshell;download;<base64-utf8-path>`.
 */
internal fun parseValidatedOscDownloadPath(rawBase64: String): String? {
    val cleaned = stripWhitespace(rawBase64)
    if (cleaned.isEmpty() || cleaned.length > TerminalEmulator.MAX_DOWNLOAD_PATH_BASE64_LEN) return null
    val bytes = decodeBase64Strict(cleaned) ?: return null
    if (bytes.isEmpty() || bytes.size > TerminalEmulator.MAX_DOWNLOAD_PATH_BYTES) return null

    val decoded = decodeUtf8StrictOrNull(bytes) ?: return null

    if (!decoded.startsWith('/') || decoded.endsWith('/')) return null
    if (decoded.any(::isForbiddenDownloadPathChar)) return null
    if (decoded.split('/').any { it == "." || it == ".." }) return null
    if (decoded.substringAfterLast('/').isBlank()) return null
    return decoded
}

/**
 * Pure Kotlin VT100 / xterm-256 / TrueColor / CJK terminal state machine.
 * Thread-safe: `processBytes(...)` can be called on an IO coroutine while Compose renders snapshots.
 */
class TerminalEmulator(
    initialCols: Int = 80,
    initialRows: Int = 24,
    maxScrollback: Int = 4000,
    var onWriteBack: ((ByteArray) -> Unit)? = null,
    var onTitleChanged: ((String) -> Unit)? = null,
    var onClipboardCopy: ((String) -> Unit)? = null,
    var onBell: (() -> Unit)? = null
) {
    private val lock = TerminalLock()
    private val userVars = LinkedHashMap<String, String>()
    private var pendingUserVarEvents: MutableList<Pair<String, String?>>? = null
    private var pendingDownloadRequest: String? = null

    @Volatile
    var onUserVarChanged: ((key: String, value: String?) -> Unit)? = null

    @Volatile
    var onFileDownloadRequested: ((remotePath: String) -> Unit)? = null

    private val primaryBuffer = TerminalScreenBuffer(initialCols, initialRows, maxScrollback)
    private val altBuffer = TerminalScreenBuffer(initialCols, initialRows, maxScrollback = 0)

    @Volatile
    private var usingAltBuffer: Boolean = false

    val isUsingAltBuffer: Boolean
        get() = usingAltBuffer

    val isAlternateScreenActive: Boolean
        get() = usingAltBuffer

    val isTuiModeActive: Boolean
        get() = usingAltBuffer || applicationCursorKeys || mouseTrackingMode

    val activeBuffer: TerminalScreenBuffer
        get() = if (usingAltBuffer) altBuffer else primaryBuffer

    @Volatile
    var cols: Int = initialCols
        private set

    @Volatile
    var rows: Int = initialRows
        private set

    var cursorRow: Int = 0
        private set
    var cursorCol: Int = 0
        private set

    private var wrapPending: Boolean = false
    private var topMargin: Int = 0
    private var bottomMargin: Int = initialRows - 1

    // Current SGR state
    private val sgrState = SgrStyleState()
    private var currentFg: Int
        get() = sgrState.fg
        set(value) {
            sgrState.fg = value
        }
    private var currentBg: Int
        get() = sgrState.bg
        set(value) {
            sgrState.bg = value
        }
    private var currentUnderline: Int
        get() = sgrState.underline
        set(value) {
            sgrState.underline = value
        }
    private var currentFlags: Int
        get() = sgrState.flags
        set(value) {
            sgrState.flags = value
        }

    // Saved cursor state (separate for primary & alt buffers per xterm ?1049h spec)
    private data class SavedCursor(
        var row: Int = 0,
        var col: Int = 0,
        var fg: Int = AnsiPalette.SEMANTIC_DEFAULT_FG,
        var bg: Int = AnsiPalette.SEMANTIC_DEFAULT_BG,
        var underline: Int = AnsiPalette.SEMANTIC_DEFAULT_UNDERLINE,
        var flags: Int = 0,
        var wrapPending: Boolean = false
    )
    private val savedPrimary = SavedCursor()
    private val savedAlt = SavedCursor()

    // DEC Private Modes
    @Volatile
    var cursorVisible: Boolean = true
        private set

    @Volatile
    var autoWrapMode: Boolean = true
        private set

    @Volatile
    var applicationCursorKeys: Boolean = false
        private set

    @Volatile
    var bracketedPasteMode: Boolean = false
        private set

    @Volatile
    private var mouseMode1000: Boolean = false

    @Volatile
    private var mouseMode1002: Boolean = false

    @Volatile
    private var mouseMode1003: Boolean = false
    val mouseTrackingMode: Boolean
        get() = mouseMode1000 || mouseMode1002 || mouseMode1003
    val mouseDragTrackingMode: Boolean
        get() = mouseMode1002 || mouseMode1003

    @Volatile
    var sgrMouseMode: Boolean = false
        private set

    private val mainKittyKeyboardStack = ArrayDeque<Int>()
    private var mainKittyKeyboardFlags: Int = 0
    private val altKittyKeyboardStack = ArrayDeque<Int>()
    private var altKittyKeyboardFlags: Int = 0

    @Volatile
    var kittyKeyboardFlags: Int = 0
        private set

    @Volatile
    var modifyOtherKeysMode: Int = 0
        private set

    var windowTitle: String = ""
        private set

    // User scrollback viewport offset (0 = live bottom)
    var scrollOffset: Int = 0
        private set

    // Monotonically increasing render frame version observed by Compose Canvas
    private val _renderVersion = MutableStateFlow(0L)
    val renderVersion: StateFlow<Long> = _renderVersion.asStateFlow()

    // Explicit E-Ink clean redraw / refresh signal requested by remote tools via OSC 777
    private val _einkRefreshVersion = MutableStateFlow(0L)
    val einkRefreshVersion: StateFlow<Long> = _einkRefreshVersion.asStateFlow()

    // Streaming UTF-8 decoder state
    private var utf8CodePoint: Int = 0
    private var utf8RemainingBytes: Int = 0
    private var utf8MinCodePoint: Int = 0

    // Escape sequence parser state
    private enum class ParseState {
        GROUND,
        ESC,
        CSI,
        OSC,
        OSC_ESC,
        DCS,
        DCS_ESC,
        IGNORE_CHARSET
    }

    private class DcsPassthroughState {
        var parseState: ParseState = ParseState.GROUND
        var oscBuf: StringBuilder = StringBuilder(256)
        var oscOverflowed: Boolean = false
        var utf8CodePoint: Int = 0
        var utf8RemainingBytes: Int = 0
        var utf8MinCodePoint: Int = 0
        var expectTmux: Boolean = false

        fun reset() {
            parseState = ParseState.GROUND
            oscBuf.setLength(0)
            oscOverflowed = false
            utf8CodePoint = 0
            utf8RemainingBytes = 0
            utf8MinCodePoint = 0
            expectTmux = false
        }
    }

    private var parseState: ParseState = ParseState.GROUND
    private val csiBuf = StringBuilder(64)
    private var oscBuf = StringBuilder(256)
    private var oscOverflowed: Boolean = false
    private val dcsBuf = StringBuilder(256)
    private var dcsOverflowed: Boolean = false
    private var dcsPassthroughDepth: Int = 0
    private val dcsPassthroughStates = Array(MAX_DCS_PASSTHROUGH_DEPTH) { DcsPassthroughState() }
    private var synchronizedOutputActive: Boolean = false
    private var synchronizedOutputHolding: Boolean = false
    private var synchronizedOutputHoldStartNanos: Long = 0L
    private var syncTimeoutTimer: TerminalCancellableTimer? = null
    private var syncTimeoutGeneration: Long = 0L

    companion object {
        private const val MAX_OSC_BUF_LEN = 8192
        private const val SYNC_OUTPUT_MAX_HOLD_NANOS = 80_000_000L
        private const val NANOS_PER_MILLI = 1_000_000L
        private const val MAX_OSC52_BUF_LEN = 262_144
        private const val MAX_DCS_BUF_LEN = 262_144
        private const val MAX_DCS_PASSTHROUGH_DEPTH = 4
        private const val MAX_UNICODE_CODE_POINT = 0x10FFFF
        private const val TMUX_DCS_PREFIX = "tmux;"
        private const val MAX_USER_VAR_COUNT = 64
        private const val MAX_USER_VAR_VALUE_LEN = 4096
        private const val OSC1337_SET_USER_VAR_PREFIX = "SetUserVar="
        private val USER_VAR_KEY_REGEX = Regex("^[A-Za-z0-9_.-]{1,64}$")
        internal const val MAX_DOWNLOAD_PATH_BYTES = 4096
        internal const val MAX_DOWNLOAD_PATH_BASE64_LEN = 5464
        private const val KITTY_FLAG_DISAMBIGUATE = 1
        private const val KITTY_FLAG_REPORT_ALTERNATE_KEYS = 4
        private const val KITTY_SUPPORTED_MASK = KITTY_FLAG_DISAMBIGUATE or KITTY_FLAG_REPORT_ALTERNATE_KEYS
        private const val MAX_KITTY_STACK_DEPTH = 32
        private val MODIFIED_SPECIAL_KEY_PARTS: Map<SpecialKey, Pair<String, String>> = mapOf(
            SpecialKey.UP to ("\u001B[1;" to "A"),
            SpecialKey.DOWN to ("\u001B[1;" to "B"),
            SpecialKey.RIGHT to ("\u001B[1;" to "C"),
            SpecialKey.LEFT to ("\u001B[1;" to "D"),
            SpecialKey.HOME to ("\u001B[1;" to "H"),
            SpecialKey.END to ("\u001B[1;" to "F"),
            SpecialKey.INSERT to ("\u001B[2;" to "~"),
            SpecialKey.DELETE to ("\u001B[3;" to "~"),
            SpecialKey.PAGE_UP to ("\u001B[5;" to "~"),
            SpecialKey.PAGE_DOWN to ("\u001B[6;" to "~"),
            SpecialKey.F1 to ("\u001B[1;" to "P"),
            SpecialKey.F2 to ("\u001B[1;" to "Q"),
            SpecialKey.F3 to ("\u001B[1;" to "R"),
            SpecialKey.F4 to ("\u001B[1;" to "S"),
            SpecialKey.F5 to ("\u001B[15;" to "~"),
            SpecialKey.F6 to ("\u001B[17;" to "~"),
            SpecialKey.F7 to ("\u001B[18;" to "~"),
            SpecialKey.F8 to ("\u001B[19;" to "~"),
            SpecialKey.F9 to ("\u001B[20;" to "~"),
            SpecialKey.F10 to ("\u001B[21;" to "~"),
            SpecialKey.F11 to ("\u001B[23;" to "~"),
            SpecialKey.F12 to ("\u001B[24;" to "~"),
            SpecialKey.ENTER to ("\u001B[13;" to "u"),
            SpecialKey.TAB to ("\u001B[9;" to "u"),
            SpecialKey.SHIFT_TAB to ("\u001B[9;" to "u"),
            SpecialKey.BACKSPACE to ("\u001B[127;" to "u"),
            SpecialKey.ESCAPE to ("\u001B[27;" to "u")
        )
        private val KITTY_DISAMBIGUATE_UNMODIFIED_SPECIAL_KEYS: Map<SpecialKey, String> = mapOf(
            SpecialKey.ESCAPE to "\u001B[27u",
            SpecialKey.UP to "\u001B[A",
            SpecialKey.DOWN to "\u001B[B",
            SpecialKey.RIGHT to "\u001B[C",
            SpecialKey.LEFT to "\u001B[D",
            SpecialKey.HOME to "\u001B[H",
            SpecialKey.END to "\u001B[F",
            SpecialKey.F1 to "\u001B[P",
            SpecialKey.F2 to "\u001B[Q",
            SpecialKey.F3 to "\u001B[R",
            SpecialKey.F4 to "\u001B[S"
        )
        private val LEGACY_ALT_SPECIAL_KEYS: Map<SpecialKey, String> = mapOf(
            SpecialKey.ENTER to "\u001B\r",
            SpecialKey.BACKSPACE to "\u001B\u007F"
        )
    }

    fun <T> withLock(block: TerminalEmulator.() -> T): T = terminalSynchronized(lock) { this.block() }

    fun getUserVar(name: String): String? = terminalSynchronized(lock) { userVars[name] }

    fun userVarsSnapshot(): Map<String, String> = terminalSynchronized(lock) { userVars.toMap() }

    fun clearUserVars() {
        val clearedKeys = terminalSynchronized(lock) { clearUserVarsLocked() }
        notifyUserVarsCleared(clearedKeys)
    }

    private fun clearUserVarsLocked(): List<String> {
        if (userVars.isEmpty()) return emptyList()
        val clearedKeys = userVars.keys.toList()
        userVars.clear()
        return clearedKeys
    }

    private fun notifyUserVarsCleared(clearedKeys: List<String>) {
        if (clearedKeys.isEmpty()) return
        val callback = onUserVarChanged ?: return
        for (key in clearedKeys) {
            callback.invoke(key, null)
        }
    }

    private fun enqueueUserVarEventLocked(key: String, value: String?) {
        val queue = pendingUserVarEvents ?: mutableListOf<Pair<String, String?>>().also {
            pendingUserVarEvents = it
        }
        queue.add(key to value)
    }

    private fun enqueueUserVarsClearedLocked(clearedKeys: List<String>) {
        if (clearedKeys.isEmpty()) return
        for (key in clearedKeys) {
            enqueueUserVarEventLocked(key, null)
        }
    }

    private fun drainPendingUserVarEventsLocked(): List<Pair<String, String?>>? {
        val drained = pendingUserVarEvents ?: return null
        pendingUserVarEvents = null
        return drained
    }

    private fun dispatchUserVarEvents(events: List<Pair<String, String?>>?) {
        if (events.isNullOrEmpty()) return
        val callback = onUserVarChanged ?: return
        for ((key, value) in events) {
            callback.invoke(key, value)
        }
    }

    /**
     * Thread-safe snapshot of plain text immediately preceding the cursor, optionally walking back
     * across soft-wrapped rows and including the final cell when [wrapPending] is active.
     */
    fun textBeforeCursorOnCurrentLine(maxColumns: Int = 128, includeWrappedLines: Boolean = false): String {
        return terminalSynchronized(lock) {
            val limit = maxColumns.coerceAtLeast(1)
            val sb = StringBuilder()
            var rowIdx = cursorRow
            var colEnd = (if (wrapPending) cursorCol + 1 else cursorCol).coerceIn(0, cols)
            while (rowIdx >= 0 && sb.length < limit) {
                val row = activeBuffer.getScreenRow(rowIdx)
                val startCol = if (includeWrappedLines) 0 else (colEnd - (limit - sb.length)).coerceAtLeast(0)
                sb.insert(0, readScreenRowSlice(row, startCol, colEnd))
                if (!includeWrappedLines) break
                val prevRowIdx = rowIdx - 1
                if (prevRowIdx < 0 || !activeBuffer.getScreenRow(prevRowIdx).wrapped) break
                rowIdx = prevRowIdx
                colEnd = cols
            }
            if (sb.length > limit) sb.substring(sb.length - limit) else sb.toString()
        }
    }

    private fun readScreenRowSlice(row: TerminalRow, startCol: Int, colEnd: Int): String {
        val chunk = StringBuilder((colEnd - startCol).coerceAtLeast(0))
        for (c in startCol until colEnd) {
            if ((row.flags[c].toInt() and AnsiPalette.FLAG_WIDE_CONT) != 0) continue
            val cp = row.codePoints[c]
            chunk.appendUnicodeCodePoint(if (cp == 0) ' '.code else sanitizeCodePoint(cp))
        }
        return chunk.toString()
    }

    private fun sanitizeCodePoint(cp: Int): Int =
        if (isValidUnicodeCodePoint(cp) && cp !in 0xD800..0xDFFF) cp else 0xFFFD

    private fun invalidate() {
        _renderVersion.value = _renderVersion.value + 1L
    }

    fun scrollBy(deltaLines: Int) {
        terminalSynchronized(lock) {
            if (usingAltBuffer) return
            scrollOffset = (scrollOffset + deltaLines).coerceIn(0, primaryBuffer.scrollbackSize)
            invalidate()
        }
    }

    fun scrollToBottom() {
        terminalSynchronized(lock) {
            if (scrollOffset != 0) {
                scrollOffset = 0
                invalidate()
            }
        }
    }

    fun clearScrollbackOnly() {
        terminalSynchronized(lock) {
            primaryBuffer.clearScrollback()
            scrollOffset = 0
            invalidate()
        }
    }

    /**
     * Restores DEC private modes, scroll margins, alternate screen buffer, SGR colors, and parser state
     * back to clean defaults when an SSH session terminates so a local shell does not inherit stale remote modes
     * (such as `?2004h` bracketed paste, `?1049h` alternate buffer, or `?1000h` mouse tracking).
     */
    fun resetSessionModes() {
        val clearedKeys = terminalSynchronized(lock) {
            if (usingAltBuffer) {
                switchAltBuffer(toAlt = false, saveRestoreCursor = true)
            }
            resetInputAndParserModesLocked()
            val cleared = clearUserVarsLocked()
            autoWrapMode = true
            topMargin = 0
            bottomMargin = rows - 1
            resetAttributes()
            invalidate()
            cleared
        }
        notifyUserVarsCleared(clearedKeys)
    }

    /**
     * Resets interactive input/mouse/parser modes and restores cursor visibility while keeping
     * the active screen buffer (including alternate buffer), scrollback, and cursor coordinates intact.
     * Used on abnormal SSH drops so full-screen TUI frames remain readable for inspection and wake-reconnect.
     */
    fun resetInputModesPreservingScreen() {
        val clearedKeys = terminalSynchronized(lock) {
            resetInputAndParserModesLocked()
            val cleared = clearUserVarsLocked()
            invalidate()
            cleared
        }
        notifyUserVarsCleared(clearedKeys)
    }

    private fun resetInputAndParserModesLocked() {
        applicationCursorKeys = false
        cursorVisible = true
        mouseMode1000 = false
        mouseMode1002 = false
        mouseMode1003 = false
        sgrMouseMode = false
        bracketedPasteMode = false
        resetParserState()
    }

    private fun resetParserState() {
        parseState = ParseState.GROUND
        utf8RemainingBytes = 0
        utf8CodePoint = 0
        utf8MinCodePoint = 0
        csiBuf.setLength(0)
        oscBuf.setLength(0)
        oscOverflowed = false
        dcsBuf.setLength(0)
        dcsOverflowed = false
        pendingDownloadRequest = null
        for (state in dcsPassthroughStates) {
            state.reset()
        }
    }

    fun resize(newCols: Int, newRows: Int): Boolean {
        val c = newCols.coerceAtLeast(10)
        val r = newRows.coerceAtLeast(4)
        terminalSynchronized(lock) {
            if (c == cols && r == rows) return false
            val oldPrimaryRow = if (!usingAltBuffer) cursorRow else savedPrimary.row
            val updatedPrimaryCursor = primaryBuffer.resize(c, r, oldPrimaryRow)
            val updatedAltCursor = altBuffer.resizeTopAnchored(c, r, if (usingAltBuffer) cursorRow else savedAlt.row)

            cols = c
            rows = r
            cursorRow = if (usingAltBuffer) {
                updatedAltCursor
            } else {
                updatedPrimaryCursor.coerceIn(0, r - 1)
            }
            savedPrimary.row = savedPrimary.row.coerceIn(0, r - 1)
            savedPrimary.col = savedPrimary.col.coerceIn(0, c - 1)
            savedAlt.row = savedAlt.row.coerceIn(0, r - 1)
            savedAlt.col = savedAlt.col.coerceIn(0, c - 1)
            cursorCol = cursorCol.coerceIn(0, c - 1)
            wrapPending = false
            topMargin = 0
            bottomMargin = r - 1
            scrollOffset = scrollOffset.coerceIn(0, primaryBuffer.scrollbackSize)
            invalidate()
            return true
        }
    }

    fun processText(text: String) {
        processBytes(text.encodeToByteArray())
    }

    fun processBytes(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size - offset) {
        if (length <= 0) return
        var pendingEvents: List<Pair<String, String?>>? = null
        var pendingDownload: String? = null
        terminalSynchronized(lock) {
            try {
                val end = (offset + length).coerceAtMost(bytes.size)
                for (i in offset until end) {
                    val b = bytes[i].toInt() and 0xFF
                    feedByte(b)
                }
                // Auto-snap to bottom on fresh output unless user deliberately scrolled far up
                if (scrollOffset == 0) {
                    scrollOffset = 0
                }
                invalidateIfReadyLocked()
            } finally {
                pendingEvents = drainPendingUserVarEventsLocked()
                pendingDownload = pendingDownloadRequest
                pendingDownloadRequest = null
            }
        }
        dispatchUserVarEvents(pendingEvents)
        pendingDownload?.let { onFileDownloadRequested?.invoke(it) }
    }

    private fun invalidateIfReadyLocked() {
        if (!synchronizedOutputActive) {
            synchronizedOutputHolding = false
            cancelSyncTimeoutLocked()
            invalidate()
            return
        }
        val elapsedNanos = TerminalMonotonicClock.nowNanos() - synchronizedOutputHoldStartNanos
        if (elapsedNanos >= SYNC_OUTPUT_MAX_HOLD_NANOS) {
            synchronizedOutputActive = false
            synchronizedOutputHolding = false
            cancelSyncTimeoutLocked()
            invalidate()
        } else {
            scheduleSyncTimeoutLocked(elapsedNanos)
        }
    }

    private fun setSynchronizedOutput(enable: Boolean) {
        if (enable) {
            if (!synchronizedOutputHolding) {
                synchronizedOutputHoldStartNanos = TerminalMonotonicClock.nowNanos()
                synchronizedOutputHolding = true
            }
            synchronizedOutputActive = true
        } else {
            synchronizedOutputActive = false
        }
    }

    private fun scheduleSyncTimeoutLocked(elapsedNanos: Long) {
        if (syncTimeoutTimer != null) return
        val remainingMs = ((SYNC_OUTPUT_MAX_HOLD_NANOS - elapsedNanos) / NANOS_PER_MILLI).coerceAtLeast(1L)
        val generation = syncTimeoutGeneration
        syncTimeoutTimer = scheduleTerminalTimeout(remainingMs) {
            releaseSynchronizedOutputIfExpired(generation)
        }
    }

    private fun cancelSyncTimeoutLocked() {
        syncTimeoutGeneration++
        syncTimeoutTimer?.cancel()
        syncTimeoutTimer = null
    }

    private fun releaseSynchronizedOutputIfExpired(generation: Long) {
        terminalSynchronized(lock) {
            if (generation != syncTimeoutGeneration || !synchronizedOutputActive) return@terminalSynchronized
            val elapsedNanos = TerminalMonotonicClock.nowNanos() - synchronizedOutputHoldStartNanos
            if (elapsedNanos < SYNC_OUTPUT_MAX_HOLD_NANOS) {
                val remainingMs = ((SYNC_OUTPUT_MAX_HOLD_NANOS - elapsedNanos) / NANOS_PER_MILLI).coerceAtLeast(1L)
                syncTimeoutTimer = scheduleTerminalTimeout(remainingMs) {
                    releaseSynchronizedOutputIfExpired(generation)
                }
                return@terminalSynchronized
            }
            syncTimeoutTimer = null
            syncTimeoutGeneration++
            synchronizedOutputActive = false
            synchronizedOutputHolding = false
            invalidate()
        }
    }

    private fun feedByte(b: Int) {
        // Handle multi-byte UTF-8 continuation when in GROUND, OSC, or DCS
        if (utf8RemainingBytes > 0) {
            if ((b and 0xC0) == 0x80) {
                utf8CodePoint = (utf8CodePoint shl 6) or (b and 0x3F)
                utf8RemainingBytes--
                if (utf8RemainingBytes == 0) {
                    val cp = utf8CodePoint
                    val minCp = utf8MinCodePoint
                    utf8CodePoint = 0
                    utf8MinCodePoint = 0
                    val valid = cp in minCp..MAX_UNICODE_CODE_POINT && cp !in 0xD800..0xDFFF
                    dispatchCodePoint(if (valid) cp else 0xFFFD)
                }
                return
            }
            // Malformed continuation: emit replacement char for truncated sequence and re-process current byte
            utf8RemainingBytes = 0
            utf8CodePoint = 0
            utf8MinCodePoint = 0
            dispatchCodePoint(0xFFFD)
        }

        if (b >= 0x80 && acceptsUtf8OrC1St()) {
            handleHighByte(b)
            return
        }

        dispatchCodePoint(b)
    }

    private fun acceptsUtf8OrC1St(): Boolean =
        parseState == ParseState.GROUND || parseState == ParseState.OSC || parseState == ParseState.DCS

    private fun handleHighByte(b: Int) {
        if (b == 0x9C && (parseState == ParseState.OSC || parseState == ParseState.DCS)) {
            // 8-bit C1 ST (String Terminator) terminates OSC / DCS when not part of a UTF-8 sequence
            dispatchCodePoint(b)
            return
        }
        when (b) {
            in 0xC2..0xDF -> {
                utf8CodePoint = b and 0x1F
                utf8RemainingBytes = 1
                utf8MinCodePoint = 0x80
            }
            in 0xE0..0xEF -> {
                utf8CodePoint = b and 0x0F
                utf8RemainingBytes = 2
                utf8MinCodePoint = 0x800
            }
            in 0xF0..0xF4 -> {
                utf8CodePoint = b and 0x07
                utf8RemainingBytes = 3
                utf8MinCodePoint = 0x10000
            }
            else -> dispatchCodePoint(0xFFFD)
        }
    }

    private fun isControlStringState(): Boolean = parseState == ParseState.OSC ||
        parseState == ParseState.OSC_ESC ||
        parseState == ParseState.DCS ||
        parseState == ParseState.DCS_ESC

    private fun dispatchCodePoint(cp: Int) {
        if (cp == 0x00) return
        // CAN (0x18) / SUB (0x1A) abort active escape/control sequences immediately
        if (cp == 0x18 || cp == 0x1A) {
            resetParserState()
            return
        }

        // C0 controls executed immediately even inside ESC/CSI (per VT100 spec), except inside OSC/DCS
        if (!isControlStringState()) {
            when (cp) {
                0x07 -> {
                    onBell?.invoke()
                    return
                }
                0x08 -> { // BS
                    wrapPending = false
                    if (cursorCol > 0) cursorCol--
                    return
                }
                0x09 -> { // HT (Tab)
                    wrapPending = false
                    cursorCol = ((cursorCol / 8) + 1) * 8
                    if (cursorCol >= cols) cursorCol = cols - 1
                    return
                }
                0x0A, 0x0B, 0x0C -> { // LF, VT, FF
                    lineFeed()
                    return
                }
                0x0D -> { // CR
                    wrapPending = false
                    cursorCol = 0
                    return
                }
                0x0E, 0x0F -> return // SO / SI charset shifts
                0x1B -> { // ESC
                    parseState = ParseState.ESC
                    return
                }
            }
        }

        when (parseState) {
            ParseState.GROUND -> putGraphicChar(cp)
            ParseState.ESC -> handleEsc(cp)
            ParseState.IGNORE_CHARSET -> parseState = ParseState.GROUND
            ParseState.CSI -> handleCsiChar(cp)
            ParseState.OSC -> handleOscChar(cp)
            ParseState.OSC_ESC -> handleOscEscChar(cp)
            ParseState.DCS -> handleDcsChar(cp)
            ParseState.DCS_ESC -> handleDcsEscChar(cp)
        }
    }

    private fun putGraphicChar(cp: Int) {
        val w = WcWidth.width(cp)
        if (w <= 0) return

        if (wrapPending && autoWrapMode) {
            activeBuffer.getScreenRow(cursorRow).wrapped = true
            cursorCol = 0
            lineFeed()
            wrapPending = false
        }

        // If wide CJK char hits the very last column (cols - 1), wrap before printing!
        if (w == 2 && cursorCol == cols - 1) {
            activeBuffer.setCell(
                row = cursorRow,
                col = cursorCol,
                codePoint = ' '.code,
                width = 1,
                fg = currentFg,
                bg = currentBg,
                styleFlags = currentFlags or AnsiPalette.FLAG_WIDE_WRAP_PAD
            )
            if (autoWrapMode) {
                activeBuffer.getScreenRow(cursorRow).wrapped = true
                cursorCol = 0
                lineFeed()
            } else {
                return
            }
        }

        activeBuffer.setCell(cursorRow, cursorCol, cp, w, currentFg, currentBg, currentFlags, currentUnderline)
        if (cursorCol + w >= cols) {
            cursorCol = (cols - 1).coerceAtLeast(0)
            wrapPending = autoWrapMode
        } else {
            cursorCol += w
            wrapPending = false
        }
    }

    private fun lineFeed() {
        wrapPending = false
        if (cursorRow == bottomMargin) {
            activeBuffer.scrollUp(
                topMargin = topMargin,
                bottomMargin = bottomMargin,
                count = 1,
                fg = currentFg,
                bg = currentBg,
                recordScrollback = !usingAltBuffer
            )
        } else if (cursorRow < rows - 1) {
            cursorRow++
        }
    }

    private fun reverseIndex() {
        wrapPending = false
        if (cursorRow == topMargin) {
            activeBuffer.scrollDown(topMargin, bottomMargin, 1, currentFg, currentBg)
        } else if (cursorRow > 0) {
            cursorRow--
        }
    }

    private fun handleEsc(cp: Int) {
        when (cp.toChar()) {
            '[' -> {
                csiBuf.setLength(0)
                parseState = ParseState.CSI
            }
            ']' -> {
                oscBuf.setLength(0)
                oscOverflowed = false
                parseState = ParseState.OSC
            }
            'P' -> {
                dcsBuf.setLength(0)
                dcsOverflowed = false
                parseState = ParseState.DCS
            }
            '(', ')', '*', '+' -> {
                parseState = ParseState.IGNORE_CHARSET
            }
            '7' -> {
                saveCursor(if (usingAltBuffer) savedAlt else savedPrimary)
                parseState = ParseState.GROUND
            }
            '8' -> {
                restoreCursor(if (usingAltBuffer) savedAlt else savedPrimary)
                parseState = ParseState.GROUND
            }
            'D' -> {
                lineFeed()
                parseState = ParseState.GROUND
            }
            'E' -> {
                cursorCol = 0
                lineFeed()
                parseState = ParseState.GROUND
            }
            'M' -> {
                reverseIndex()
                parseState = ParseState.GROUND
            }
            'c' -> {
                enqueueUserVarsClearedLocked(fullResetLocked())
                parseState = ParseState.GROUND
            }
            else -> parseState = ParseState.GROUND
        }
    }

    private fun handleCsiChar(cp: Int) {
        if (cp in 0x40..0x7E) {
            executeCsi(csiBuf.toString(), cp.toChar())
            parseState = ParseState.GROUND
        } else if (csiBuf.length < 128) {
            csiBuf.append(cp.toChar())
        } else {
            parseState = ParseState.GROUND
        }
    }

    private fun handleOscChar(cp: Int) {
        when (cp) {
            0x07, 0x9C -> { // BEL or 8-bit ST terminates OSC
                parseState = ParseState.GROUND
                finishOsc()
            }
            0x1B -> { // ESC \ (ST) terminates OSC
                parseState = ParseState.OSC_ESC
            }
            else -> appendOscCodePoint(cp)
        }
    }

    private fun handleOscEscChar(cp: Int) {
        when (cp) {
            '\\'.code -> {
                parseState = ParseState.GROUND
                finishOsc()
            }
            0x1B -> {
                oscBuf.setLength(0)
                oscOverflowed = false
                parseState = ParseState.ESC
            }
            else -> {
                oscBuf.setLength(0)
                oscOverflowed = false
                parseState = ParseState.GROUND
            }
        }
    }

    private fun appendOscCodePoint(cp: Int) {
        if (oscOverflowed) return
        val safeCp = sanitizeCodePoint(cp)
        val maxLen = if (oscBuf.startsWith("52;")) {
            MAX_OSC52_BUF_LEN
        } else {
            MAX_OSC_BUF_LEN
        }
        val charCount = unicodeCharCount(safeCp)
        if (oscBuf.length + charCount > maxLen) {
            oscOverflowed = true
            oscBuf.setLength(0)
            return
        }
        oscBuf.appendUnicodeCodePoint(safeCp)
    }

    private fun finishOsc() {
        val overflowed = oscOverflowed
        oscOverflowed = false
        val raw = oscBuf.toString()
        oscBuf.setLength(0)
        if (overflowed) return

        val semi = raw.indexOf(';')
        if (semi <= 0) return
        val code = raw.substring(0, semi).toIntOrNull() ?: return
        val payload = raw.substring(semi + 1)
        when (code) {
            0, 2 -> {
                windowTitle = payload
                onTitleChanged?.invoke(payload)
            }
            52 -> handleOsc52Payload(payload)
            777 -> handleOsc777Payload(payload)
            1337 -> handleOsc1337Payload(payload)
        }
    }

    private fun handleOsc777Payload(payload: String) {
        if (!payload.startsWith("duoshell;")) return
        val rest = payload.substring("duoshell;".length)
        val semi = rest.indexOf(';')
        val command = if (semi >= 0) rest.substring(0, semi) else rest
        when (command) {
            "eink-refresh" -> _einkRefreshVersion.value += 1L
            "download" -> {
                if (semi < 0) return
                val remotePath = parseValidatedOscDownloadPath(rest.substring(semi + 1)) ?: return
                if (pendingDownloadRequest == null) {
                    pendingDownloadRequest = remotePath
                }
            }
        }
    }

    private fun handleOsc1337Payload(payload: String) {
        if (!payload.startsWith(OSC1337_SET_USER_VAR_PREFIX)) return
        val assignment = payload.substring(OSC1337_SET_USER_VAR_PREFIX.length)
        val eq = assignment.indexOf('=')
        if (eq <= 0) return

        val key = assignment.substring(0, eq)
        if (!USER_VAR_KEY_REGEX.matches(key)) return

        val cleanedB64 = stripWhitespace(assignment.substring(eq + 1))
        if (cleanedB64.isEmpty()) {
            userVars.remove(key)
            enqueueUserVarEventLocked(key, null)
            return
        }

        val decodedValue = decodeBase64Utf8OrNull(cleanedB64) ?: return
        if (decodedValue.isEmpty()) {
            userVars.remove(key)
            enqueueUserVarEventLocked(key, null)
            return
        }
        if (decodedValue.length > MAX_USER_VAR_VALUE_LEN) return
        if (!userVars.containsKey(key) && userVars.size >= MAX_USER_VAR_COUNT) return

        userVars[key] = decodedValue
        enqueueUserVarEventLocked(key, decodedValue)
    }

    private fun handleOsc52Payload(payload: String) {
        val secondSemi = payload.indexOf(';')
        val b64Raw = if (secondSemi >= 0) payload.substring(secondSemi + 1) else payload
        val cleaned = stripWhitespace(b64Raw)
        if (cleaned == "?") return
        if (cleaned.isEmpty()) {
            onClipboardCopy?.invoke("")
            return
        }
        val decoded = decodeBase64Utf8OrNull(cleaned) ?: return
        onClipboardCopy?.invoke(decoded)
    }

    private fun decodeBase64Utf8OrNull(cleanedB64: String): String? {
        val bytes = decodeBase64Strict(cleanedB64) ?: return null
        // Deliberately preserves lenient UTF-8 U+FFFD replacement (matching JVM String(bytes, UTF_8))
        // for OSC 52/1337 compatibility, distinct from strict UTF-8 rejection in parseValidatedOscDownloadPath.
        return bytes.decodeToString()
    }

    private fun handleDcsChar(cp: Int) {
        when (cp) {
            0x1B -> parseState = ParseState.DCS_ESC
            0x9C -> {
                parseState = ParseState.GROUND
                finishDcs()
            }
            else -> appendDcsCodePoint(cp)
        }
    }

    private fun handleDcsEscChar(cp: Int) {
        if (cp == '\\'.code) {
            parseState = ParseState.GROUND
            finishDcs()
            return
        }
        if (cp == 0x1B && !dcsBuf.startsWith(TMUX_DCS_PREFIX)) {
            appendDcsCodePoint(0x1B)
            return
        }
        parseState = ParseState.DCS
        appendDcsCodePoint(0x1B)
        if (cp == 0x9C) {
            parseState = ParseState.GROUND
            finishDcs()
        } else {
            appendDcsCodePoint(cp)
        }
    }

    private fun appendDcsCodePoint(cp: Int) {
        if (dcsOverflowed) return
        val safeCp = sanitizeCodePoint(cp)
        val charCount = unicodeCharCount(safeCp)
        if (dcsBuf.length + charCount > MAX_DCS_BUF_LEN) {
            dcsOverflowed = true
            dcsBuf.setLength(0)
            return
        }
        dcsBuf.appendUnicodeCodePoint(safeCp)
    }

    private fun resolveDcsPassthroughStream(raw: String, state: DcsPassthroughState): String? {
        val continuing = state.parseState != ParseState.GROUND
        if (raw.startsWith(TMUX_DCS_PREFIX)) {
            val body = unwrapTmuxDcsPayload(raw)
            if (!continuing || body.startsWith("\u001B]")) {
                state.reset()
                state.expectTmux = true
            } else if (!state.expectTmux) {
                return null
            }
            return body
        }
        if (
            raw.startsWith("\u001B]52;") ||
            raw.startsWith("\u001B]777;") ||
            raw.startsWith("\u001B]1337;")
        ) {
            state.reset()
            state.expectTmux = false
            return raw
        }
        return if (continuing && !state.expectTmux) raw else null
    }

    private fun finishDcs() {
        val overflowed = dcsOverflowed
        dcsOverflowed = false
        val raw = dcsBuf.toString()
        dcsBuf.setLength(0)
        if (overflowed || dcsPassthroughDepth >= MAX_DCS_PASSTHROUGH_DEPTH) return

        val state = dcsPassthroughStates[dcsPassthroughDepth]
        val unwrapped = resolveDcsPassthroughStream(raw, state)
        if (unwrapped.isNullOrEmpty()) return

        val bytes = unwrapped.encodeToByteArray()
        val savedParseState = parseState
        val savedOscBuf = oscBuf
        val savedOscOverflowed = oscOverflowed
        val savedUtf8CodePoint = utf8CodePoint
        val savedUtf8Remaining = utf8RemainingBytes
        val savedUtf8Min = utf8MinCodePoint

        dcsPassthroughDepth++
        try {
            parseState = state.parseState
            oscBuf = state.oscBuf
            oscOverflowed = state.oscOverflowed
            utf8CodePoint = state.utf8CodePoint
            utf8RemainingBytes = state.utf8RemainingBytes
            utf8MinCodePoint = state.utf8MinCodePoint
            for (b in bytes) {
                feedByte(b.toInt() and 0xFF)
            }
        } finally {
            state.parseState = parseState
            state.oscBuf = oscBuf
            state.oscOverflowed = oscOverflowed
            state.utf8CodePoint = utf8CodePoint
            state.utf8RemainingBytes = utf8RemainingBytes
            state.utf8MinCodePoint = utf8MinCodePoint
            if (state.parseState != ParseState.OSC && state.parseState != ParseState.OSC_ESC) {
                state.reset()
            }
            dcsPassthroughDepth--
            parseState = savedParseState
            oscBuf = savedOscBuf
            oscOverflowed = savedOscOverflowed
            utf8CodePoint = savedUtf8CodePoint
            utf8RemainingBytes = savedUtf8Remaining
            utf8MinCodePoint = savedUtf8Min
        }
    }

    private fun unwrapTmuxDcsPayload(raw: String): String {
        val inner = raw.substring(TMUX_DCS_PREFIX.length)
        if (!inner.contains('\u001B')) return inner
        val out = StringBuilder(inner.length)
        var i = 0
        while (i < inner.length) {
            val ch = inner[i]
            if (ch == '\u001B' && i + 1 < inner.length && inner[i + 1] == '\u001B') {
                out.append('\u001B')
                i += 2
            } else {
                out.append(ch)
                i++
            }
        }
        return out.toString()
    }

    private fun executeCsi(paramsRaw: String, finalChar: Char) {
        val prefix = paramsRaw.firstOrNull()?.takeIf { it == '?' || it == '>' || it == '<' || it == '=' }
        val clean = if (prefix != null) paramsRaw.substring(1) else paramsRaw
        val params = if (clean.isEmpty()) {
            emptyList()
        } else {
            clean.split(';').map { part ->
                // Normalize colon subparameters like 4:3 -> 4 if needed, except in SGR handled separately
                part.substringBefore(':').toIntOrNull() ?: 0
            }
        }
        fun p(idx: Int, default: Int): Int = params.getOrNull(idx)?.let { if (it == 0) default else it } ?: default

        if (handlePrefixedCsi(prefix, params, finalChar)) {
            return
        }

        when (finalChar) {
            'A' -> { // CUU Up
                wrapPending = false
                val minRow = if (cursorRow >= topMargin) topMargin else 0
                cursorRow = (cursorRow - p(0, 1)).coerceAtLeast(minRow)
            }
            'B' -> { // CUD Down
                wrapPending = false
                val maxRow = if (cursorRow <= bottomMargin) bottomMargin else rows - 1
                cursorRow = (cursorRow + p(0, 1)).coerceAtMost(maxRow)
            }
            'C' -> { // CUF Forward
                wrapPending = false
                cursorCol = (cursorCol + p(0, 1)).coerceAtMost(cols - 1)
            }
            'D' -> { // CUB Back
                wrapPending = false
                cursorCol = (cursorCol - p(0, 1)).coerceAtLeast(0)
            }
            'E' -> { // CNL Next Line
                wrapPending = false
                cursorCol = 0
                cursorRow = (cursorRow + p(0, 1)).coerceAtMost(rows - 1)
            }
            'F' -> { // CPL Prev Line
                wrapPending = false
                cursorCol = 0
                cursorRow = (cursorRow - p(0, 1)).coerceAtLeast(0)
            }
            'G', '`' -> { // CHA Cursor Horizontal Absolute (1-based)
                wrapPending = false
                cursorCol = (p(0, 1) - 1).coerceIn(0, cols - 1)
            }
            'H', 'f' -> { // CUP Cursor Position (1-based row;col)
                wrapPending = false
                cursorRow = (p(0, 1) - 1).coerceIn(0, rows - 1)
                cursorCol = (p(1, 1) - 1).coerceIn(0, cols - 1)
            }
            'd' -> { // VPA Line Position Absolute (1-based)
                wrapPending = false
                cursorRow = (p(0, 1) - 1).coerceIn(0, rows - 1)
            }
            'J' -> { // ED Erase in Display
                wrapPending = false
                val mode = params.getOrElse(0) { 0 }
                when (mode) {
                    0 -> {
                        activeBuffer.getScreenRow(cursorRow).clearRange(cursorCol, cols, currentFg, currentBg)
                        for (r in cursorRow + 1 until rows) {
                            activeBuffer.getScreenRow(r).clear(currentFg, currentBg)
                        }
                    }
                    1 -> {
                        for (r in 0 until cursorRow) {
                            activeBuffer.getScreenRow(r).clear(currentFg, currentBg)
                        }
                        activeBuffer.getScreenRow(cursorRow).clearRange(0, cursorCol + 1, currentFg, currentBg)
                    }
                    2 -> activeBuffer.clearScreen(currentFg, currentBg)
                    3 -> {
                        activeBuffer.clearScreen(currentFg, currentBg)
                        activeBuffer.clearScrollback()
                        scrollOffset = 0
                    }
                }
            }
            'K' -> { // EL Erase in Line
                wrapPending = false
                val mode = params.getOrElse(0) { 0 }
                val rowObj = activeBuffer.getScreenRow(cursorRow)
                when (mode) {
                    0 -> rowObj.clearRange(cursorCol, cols, currentFg, currentBg)
                    1 -> rowObj.clearRange(0, cursorCol + 1, currentFg, currentBg)
                    2 -> rowObj.clear(currentFg, currentBg)
                }
            }
            'X' -> { // ECH Erase Characters
                wrapPending = false
                val n = p(0, 1)
                activeBuffer.getScreenRow(cursorRow).clearRange(cursorCol, cursorCol + n, currentFg, currentBg)
            }
            '@' -> { // ICH Insert Blank Characters
                wrapPending = false
                activeBuffer.insertChars(cursorRow, cursorCol, p(0, 1), currentFg, currentBg)
            }
            'P' -> { // DCH Delete Characters
                wrapPending = false
                activeBuffer.deleteChars(cursorRow, cursorCol, p(0, 1), currentFg, currentBg)
            }
            'L' -> { // IL Insert Lines
                wrapPending = false
                if (cursorRow in topMargin..bottomMargin) {
                    activeBuffer.scrollDown(cursorRow, bottomMargin, p(0, 1), currentFg, currentBg)
                }
            }
            'M' -> { // DL Delete Lines
                wrapPending = false
                if (cursorRow in topMargin..bottomMargin) {
                    activeBuffer.scrollUp(
                        cursorRow,
                        bottomMargin,
                        p(0, 1),
                        currentFg,
                        currentBg,
                        recordScrollback = false
                    )
                }
            }
            'S' -> { // SU Scroll Up
                activeBuffer.scrollUp(topMargin, bottomMargin, p(0, 1), currentFg, currentBg, recordScrollback = false)
            }
            'T' -> { // SD Scroll Down
                activeBuffer.scrollDown(topMargin, bottomMargin, p(0, 1), currentFg, currentBg)
            }
            'r' -> { // DECSTBM Set Top and Bottom Margins
                val top = (p(0, 1) - 1).coerceIn(0, rows - 1)
                val bot = (p(1, rows) - 1).coerceIn(0, rows - 1)
                if (top < bot) {
                    topMargin = top
                    bottomMargin = bot
                    cursorRow = 0
                    cursorCol = 0
                    wrapPending = false
                }
            }
            's' -> saveCursor(if (usingAltBuffer) savedAlt else savedPrimary)
            'u' -> restoreCursor(if (usingAltBuffer) savedAlt else savedPrimary)
            'm' -> handleSgr(clean)
            'n' -> { // DSR Device Status Report (used by Claude Code / fish / agy!)
                when (params.getOrElse(0) { 0 }) {
                    5 -> onWriteBack?.invoke("\u001B[0n".encodeToByteArray())
                    6 -> {
                        val r = cursorRow + 1
                        val c = cursorCol + 1
                        onWriteBack?.invoke("\u001B[$r;${c}R".encodeToByteArray())
                    }
                }
            }
            'c' -> { // Primary DA
                onWriteBack?.invoke("\u001B[?1;2c".encodeToByteArray())
            }
        }
    }

    private fun setDecPrivateMode(mode: Int, enable: Boolean) {
        when (mode) {
            1 -> applicationCursorKeys = enable
            7 -> autoWrapMode = enable
            25 -> cursorVisible = enable
            47, 1047 -> switchAltBuffer(enable, saveRestoreCursor = false)
            1049 -> switchAltBuffer(enable, saveRestoreCursor = true)
            1000 -> mouseMode1000 = enable
            1002 -> mouseMode1002 = enable
            1003 -> mouseMode1003 = enable
            1006 -> sgrMouseMode = enable
            2004 -> bracketedPasteMode = enable
            2026 -> setSynchronizedOutput(enable)
        }
    }

    private fun switchAltBuffer(toAlt: Boolean, saveRestoreCursor: Boolean) {
        if (toAlt && !usingAltBuffer) {
            if (saveRestoreCursor) saveCursor(savedPrimary)
            usingAltBuffer = true
            altBuffer.clearScreen(AnsiPalette.SEMANTIC_DEFAULT_FG, AnsiPalette.SEMANTIC_DEFAULT_BG)
            cursorRow = 0
            cursorCol = 0
            wrapPending = false
            topMargin = 0
            bottomMargin = rows - 1
            scrollOffset = 0
            altKittyKeyboardStack.clear()
            altKittyKeyboardFlags = 0
            syncActiveKittyFlagsLocked()
        } else if (!toAlt && usingAltBuffer) {
            usingAltBuffer = false
            syncActiveKittyFlagsLocked()
            topMargin = 0
            bottomMargin = rows - 1
            if (saveRestoreCursor) {
                restoreCursor(savedPrimary)
            } else {
                cursorRow = cursorRow.coerceIn(0, rows - 1)
                cursorCol = cursorCol.coerceIn(0, cols - 1)
            }
        }
    }

    private fun handleSgr(cleanParams: String) {
        TerminalSgrParser.apply(cleanParams, sgrState)
    }

    private fun resetAttributes() {
        sgrState.reset()
    }

    private fun saveCursor(slot: SavedCursor) {
        slot.row = cursorRow
        slot.col = cursorCol
        slot.fg = currentFg
        slot.bg = currentBg
        slot.underline = currentUnderline
        slot.flags = currentFlags
        slot.wrapPending = wrapPending
    }

    private fun restoreCursor(slot: SavedCursor) {
        cursorRow = slot.row.coerceIn(0, rows - 1)
        cursorCol = slot.col.coerceIn(0, cols - 1)
        currentFg = slot.fg
        currentBg = slot.bg
        currentUnderline = slot.underline
        currentFlags = slot.flags
        wrapPending = slot.wrapPending
    }

    fun fullReset() {
        val clearedKeys = terminalSynchronized(lock) { fullResetLocked() }
        notifyUserVarsCleared(clearedKeys)
    }

    private fun fullResetLocked(): List<String> {
        usingAltBuffer = false
        primaryBuffer.clearScreen()
        altBuffer.clearScreen()
        cursorRow = 0
        cursorCol = 0
        wrapPending = false
        topMargin = 0
        bottomMargin = rows - 1
        resetAttributes()
        cursorVisible = true
        autoWrapMode = true
        applicationCursorKeys = false
        bracketedPasteMode = false
        mouseMode1000 = false
        mouseMode1002 = false
        mouseMode1003 = false
        sgrMouseMode = false
        mainKittyKeyboardStack.clear()
        mainKittyKeyboardFlags = 0
        altKittyKeyboardStack.clear()
        altKittyKeyboardFlags = 0
        syncActiveKittyFlagsLocked()
        modifyOtherKeysMode = 0
        synchronizedOutputActive = false
        synchronizedOutputHolding = false
        synchronizedOutputHoldStartNanos = 0L
        cancelSyncTimeoutLocked()
        scrollOffset = 0
        resetParserState()
        val cleared = clearUserVarsLocked()
        invalidate()
        return cleared
    }

    fun encodeSpecialKey(
        key: SpecialKey,
        shift: Boolean = false,
        alt: Boolean = false,
        ctrl: Boolean = false,
        superMod: Boolean = false
    ): ByteArray {
        val effectiveShift = shift || key == SpecialKey.SHIFT_TAB
        val modifiers = TerminalKeyModifiers(shift = effectiveShift, alt = alt, ctrl = ctrl, superMod = superMod)
        val kittyDisambiguate: Boolean
        val mokMode: Int
        val appCur: Boolean
        terminalSynchronized(lock) {
            kittyDisambiguate = (currentKittyFlagsLocked() and KITTY_FLAG_DISAMBIGUATE) != 0
            mokMode = modifyOtherKeysMode
            appCur = applicationCursorKeys
        }
        if (effectiveShift || modifiers.hasNonShift) {
            return encodeModifiedSpecialKey(key, modifiers, kittyDisambiguate, mokMode)
        }
        val seq = (if (kittyDisambiguate) KITTY_DISAMBIGUATE_UNMODIFIED_SPECIAL_KEYS[key] else null) ?: when (key) {
            SpecialKey.ENTER -> "\r"
            SpecialKey.BACKSPACE -> "\u007F"
            SpecialKey.TAB -> "\t"
            SpecialKey.SHIFT_TAB -> "\u001B[Z"
            SpecialKey.ESCAPE -> "\u001B"
            SpecialKey.UP -> if (appCur) "\u001BOA" else "\u001B[A"
            SpecialKey.DOWN -> if (appCur) "\u001BOB" else "\u001B[B"
            SpecialKey.RIGHT -> if (appCur) "\u001BOC" else "\u001B[C"
            SpecialKey.LEFT -> if (appCur) "\u001BOD" else "\u001B[D"
            SpecialKey.HOME -> if (appCur) "\u001BOH" else "\u001B[H"
            SpecialKey.END -> if (appCur) "\u001BOF" else "\u001B[F"
            SpecialKey.INSERT -> "\u001B[2~"
            SpecialKey.DELETE -> "\u001B[3~"
            SpecialKey.PAGE_UP -> "\u001B[5~"
            SpecialKey.PAGE_DOWN -> "\u001B[6~"
            SpecialKey.F1 -> "\u001BOP"
            SpecialKey.F2 -> "\u001BOQ"
            SpecialKey.F3 -> "\u001BOR"
            SpecialKey.F4 -> "\u001BOS"
            SpecialKey.F5 -> "\u001B[15~"
            SpecialKey.F6 -> "\u001B[17~"
            SpecialKey.F7 -> "\u001B[18~"
            SpecialKey.F8 -> "\u001B[19~"
            SpecialKey.F9 -> "\u001B[20~"
            SpecialKey.F10 -> "\u001B[21~"
            SpecialKey.F11 -> "\u001B[23~"
            SpecialKey.F12 -> "\u001B[24~"
        }
        return seq.encodeToByteArray()
    }

    private fun encodeModifiedSpecialKey(
        key: SpecialKey,
        modifiers: TerminalKeyModifiers,
        kittyDisambiguate: Boolean,
        mokMode: Int
    ): ByteArray {
        val modParam = csiModifierParam(
            shift = modifiers.shift,
            alt = modifiers.alt,
            ctrl = modifiers.ctrl,
            superMod = modifiers.superMod
        )
        val seq = resolveLegacyOrMokSpecialKeySeq(key, modifiers, kittyDisambiguate, mokMode, modParam)
            ?: csiModifiedSpecialKeySeq(key, modParam)
        return seq.encodeToByteArray()
    }

    private fun resolveLegacyOrMokSpecialKeySeq(
        key: SpecialKey,
        modifiers: TerminalKeyModifiers,
        kittyDisambiguate: Boolean,
        mokMode: Int,
        modParam: Int
    ): String? {
        val isShiftOnlyTab = (key == SpecialKey.TAB || key == SpecialKey.SHIFT_TAB) &&
            modifiers == TerminalKeyModifiers(shift = true)
        val mokCode = resolveMokSpecialCode(key, kittyDisambiguate, mokMode, isShiftOnlyTab)
        val legacyAlt = !kittyDisambiguate && modifiers == TerminalKeyModifiers(alt = true)
        return when {
            mokCode != null -> "\u001B[27;$modParam;$mokCode~"
            isShiftOnlyTab -> "\u001B[Z"
            legacyAlt -> LEGACY_ALT_SPECIAL_KEYS[key]
            else -> null
        }
    }

    private fun resolveMokSpecialCode(
        key: SpecialKey,
        kittyDisambiguate: Boolean,
        mokMode: Int,
        isShiftOnlyTab: Boolean
    ): Int? {
        if (kittyDisambiguate) return null
        val applies = mokMode >= 2 || (mokMode == 1 && !isShiftOnlyTab)
        return if (applies) modifyOtherKeysSpecialCode(key) else null
    }

    private fun modifyOtherKeysSpecialCode(key: SpecialKey): Int? = when (key) {
        SpecialKey.ENTER -> 13
        SpecialKey.TAB, SpecialKey.SHIFT_TAB -> 9
        SpecialKey.BACKSPACE -> 127
        SpecialKey.ESCAPE -> 27
        else -> null
    }

    private fun csiModifiedSpecialKeySeq(key: SpecialKey, modParam: Int): String {
        val (prefix, suffix) = MODIFIED_SPECIAL_KEY_PARTS.getValue(key)
        return "$prefix$modParam$suffix"
    }

    fun encodeCsiUCodePoint(
        codePoint: Int,
        shift: Boolean = false,
        alt: Boolean = false,
        ctrl: Boolean = false,
        superMod: Boolean = false
    ): ByteArray {
        val modParam = csiModifierParam(shift = shift, alt = alt, ctrl = ctrl, superMod = superMod)
        return "\u001B[$codePoint;${modParam}u".encodeToByteArray()
    }

    /**
     * Encodes a printable key chord according to the currently negotiated Kitty keyboard protocol
     * flags or xterm `modifyOtherKeys` mode. Returns `null` when legacy byte encoding should apply.
     */
    fun encodeModifiedPrintableKey(
        baseCodePoint: Int,
        shiftedCodePoint: Int? = null,
        modifiers: TerminalKeyModifiers
    ): ByteArray? {
        if (!modifiers.hasAny) return null
        val normalizedBase = if (baseCodePoint in 'A'.code..'Z'.code) {
            baseCodePoint + ('a'.code - 'A'.code)
        } else {
            baseCodePoint
        }
        val kittyFlags: Int
        val mokMode: Int
        terminalSynchronized(lock) {
            kittyFlags = currentKittyFlagsLocked()
            mokMode = modifyOtherKeysMode
        }
        val kittyDisambiguate = (kittyFlags and KITTY_FLAG_DISAMBIGUATE) != 0
        val mokApplies = mokMode >= 2 || (mokMode == 1 && modifiers.hasNonShift)
        return when {
            kittyDisambiguate -> if (modifiers.hasNonShift) {
                encodeKittyPrintableKey(normalizedBase, shiftedCodePoint, kittyFlags, modifiers)
            } else {
                null
            }
            mokApplies -> encodeModifyOtherKey(normalizedBase, shiftedCodePoint, mokMode, modifiers)
            else -> null
        }
    }

    private fun encodeKittyPrintableKey(
        normalizedBase: Int,
        shiftedCodePoint: Int?,
        kittyFlags: Int,
        modifiers: TerminalKeyModifiers
    ): ByteArray {
        val effectiveShift = modifiers.shift || (shiftedCodePoint != null && shiftedCodePoint != normalizedBase)
        val effectiveModParam = csiModifierParam(
            shift = effectiveShift,
            alt = modifiers.alt,
            ctrl = modifiers.ctrl,
            superMod = modifiers.superMod
        )
        val includeAlternate = effectiveShift &&
            (kittyFlags and KITTY_FLAG_REPORT_ALTERNATE_KEYS) != 0 &&
            shiftedCodePoint != null &&
            shiftedCodePoint != normalizedBase
        val keyField = if (includeAlternate) "$normalizedBase:$shiftedCodePoint" else "$normalizedBase"
        return "\u001B[$keyField;${effectiveModParam}u".encodeToByteArray()
    }

    private fun encodeModifyOtherKey(
        normalizedBase: Int,
        shiftedCodePoint: Int?,
        mokMode: Int,
        modifiers: TerminalKeyModifiers
    ): ByteArray? {
        val effectiveCode = shiftedCodePoint ?: normalizedBase
        if (mokMode == 1 && hasUnambiguousLegacyModifiedEncoding(effectiveCode, modifiers)) {
            return null
        }
        val modParam = csiModifierParam(
            shift = modifiers.shift,
            alt = modifiers.alt,
            ctrl = modifiers.ctrl,
            superMod = modifiers.superMod
        )
        return "\u001B[27;$modParam;$effectiveCode~".encodeToByteArray()
    }

    private fun hasUnambiguousLegacyModifiedEncoding(effectiveCode: Int, modifiers: TerminalKeyModifiers): Boolean {
        // Under modifyOtherKeys=1, ordinary Ctrl+a..z stays C0 while Alt+key and shifted/symbol chords use CSI 27;mod;code~.
        return modifiers == TerminalKeyModifiers(ctrl = true) && effectiveCode in 'a'.code..'z'.code
    }

    private fun handlePrefixedCsi(prefix: Char?, params: List<Int>, finalChar: Char): Boolean = when (prefix) {
        '?' -> {
            handlePrivateCsiLocked(params, finalChar)
            true
        }
        '>' -> {
            handleGtCsiLocked(params, finalChar)
            true
        }
        '<' -> {
            if (finalChar == 'u') popKittyFlagsLocked(params.getOrNull(0) ?: 1)
            true
        }
        '=' -> {
            if (finalChar == 'u') {
                setKittyFlagsLocked(params.getOrNull(0) ?: 0, params.getOrNull(1) ?: 1)
            }
            true
        }
        else -> false
    }

    private fun handlePrivateCsiLocked(params: List<Int>, finalChar: Char) {
        when (finalChar) {
            'h', 'l' -> {
                val enable = finalChar == 'h'
                for (mode in params) {
                    setDecPrivateMode(mode, enable)
                }
            }
            'u' -> onWriteBack?.invoke("\u001B[?${currentKittyFlagsLocked()}u".encodeToByteArray())
            'm' -> if (params.getOrNull(0) == 4) {
                onWriteBack?.invoke("\u001B[>4;${modifyOtherKeysMode}m".encodeToByteArray())
            }
        }
    }

    private fun handleGtCsiLocked(params: List<Int>, finalChar: Char) {
        when (finalChar) {
            'c' -> onWriteBack?.invoke("\u001B[>0;115;0c".encodeToByteArray())
            'u' -> pushKittyFlagsLocked(params.getOrNull(0) ?: 0)
            'm' -> when {
                params.isEmpty() -> modifyOtherKeysMode = 0
                params[0] == 4 -> modifyOtherKeysMode = (params.getOrNull(1) ?: 0).coerceIn(0, 2)
            }
        }
    }

    private fun currentKittyStackLocked(): ArrayDeque<Int> =
        if (usingAltBuffer) altKittyKeyboardStack else mainKittyKeyboardStack

    private fun currentKittyFlagsLocked(): Int = if (usingAltBuffer) altKittyKeyboardFlags else mainKittyKeyboardFlags

    private fun writeCurrentKittyFlagsLocked(flags: Int) {
        val clamped = flags and KITTY_SUPPORTED_MASK
        if (usingAltBuffer) {
            altKittyKeyboardFlags = clamped
        } else {
            mainKittyKeyboardFlags = clamped
        }
        kittyKeyboardFlags = clamped
    }

    private fun syncActiveKittyFlagsLocked() {
        kittyKeyboardFlags = currentKittyFlagsLocked()
    }

    private fun pushKittyFlagsLocked(flags: Int) {
        val stack = currentKittyStackLocked()
        if (stack.size >= MAX_KITTY_STACK_DEPTH) {
            stack.removeFirst()
        }
        stack.addLast(currentKittyFlagsLocked())
        writeCurrentKittyFlagsLocked(flags)
    }

    private fun popKittyFlagsLocked(rawCount: Int) {
        val stack = currentKittyStackLocked()
        val count = rawCount.coerceAtLeast(1)
        if (count > stack.size) {
            stack.clear()
            writeCurrentKittyFlagsLocked(0)
        } else {
            var restored = 0
            repeat(count) {
                restored = stack.removeLast()
            }
            writeCurrentKittyFlagsLocked(restored)
        }
    }

    private fun setKittyFlagsLocked(flags: Int, mode: Int) {
        val masked = flags and KITTY_SUPPORTED_MASK
        val current = currentKittyFlagsLocked()
        val next = when (mode) {
            2 -> current or masked
            3 -> current and masked.inv()
            else -> masked
        }
        writeCurrentKittyFlagsLocked(next)
    }

    private fun csiModifierParam(shift: Boolean, alt: Boolean, ctrl: Boolean, superMod: Boolean): Int = 1 +
        (if (shift) 1 else 0) +
        (if (alt) 2 else 0) +
        (if (ctrl) 4 else 0) +
        (if (superMod) 8 else 0)

    fun encodePaste(text: String): ByteArray {
        val bracketed = terminalSynchronized(lock) { bracketedPasteMode }
        val normalized = text.replace("\r\n", "\n")
        return if (bracketed) {
            ("\u001B[200~$normalized\u001B[201~").encodeToByteArray()
        } else {
            normalized.encodeToByteArray()
        }
    }

    fun isRemoteMouseWheelActive(col1Based: Int = 1, row1Based: Int = 2): Boolean = terminalSynchronized(lock) {
        val c = col1Based.coerceIn(1, cols.coerceAtLeast(1))
        val r = row1Based.coerceIn(1, rows.coerceAtLeast(1))
        mouseTrackingMode && (sgrMouseMode || (c <= 223 && r <= 223))
    }

    /**
     * Encode mouse wheel scroll targeted at the center of the active terminal viewport
     * (never hitting row 1 top tab/status bars in TUIs such as `herdr-tui` or `tmux`).
     */
    fun encodeCenterWheelOrNull(scrollUp: Boolean): ByteArray? {
        terminalSynchronized(lock) {
            val safeCols = cols.coerceAtLeast(1)
            val safeRows = rows.coerceAtLeast(1)
            val centerCol = ((safeCols + 1) / 2).coerceIn(1, safeCols)
            val centerRow = ((safeRows + 1) / 2).coerceIn(minOf(2, safeRows), safeRows)
            return encodeWheelOrNull(scrollUp = scrollUp, col1Based = centerCol, row1Based = centerRow)
        }
    }

    /**
     * Encode horizontal mouse wheel scroll (`button 66` = ScrollLeft, `button 67` = ScrollRight)
     * targeted at the center of the active terminal viewport (`row >= 2`).
     */
    fun encodeCenterHorizontalWheelOrNull(scrollLeft: Boolean): ByteArray? {
        terminalSynchronized(lock) {
            val safeCols = cols.coerceAtLeast(1)
            val safeRows = rows.coerceAtLeast(1)
            val centerCol = ((safeCols + 1) / 2).coerceIn(1, safeCols)
            val centerRow = ((safeRows + 1) / 2).coerceIn(minOf(2, safeRows), safeRows)
            return encodeHorizontalWheelOrNull(
                scrollLeft = scrollLeft,
                col1Based = centerCol,
                row1Based = centerRow
            )
        }
    }

    /**
     * Encode horizontal mouse wheel scroll (`button 66` = ScrollLeft, `button 67` = ScrollRight)
     * when a remote TUI (`herdr-tui`, `tmux`, `zellij`, `neovim`, `vim`) enables mouse reporting.
     * Returns null when mouse tracking is off so horizontal swipes never inject stray bytes or
     * cursor keys into plain shells (`bash`, `zsh`, `fish`) or non-mouse CLI apps (`claude`, `less`).
     */
    fun encodeHorizontalWheelOrNull(scrollLeft: Boolean): ByteArray? = encodeCenterHorizontalWheelOrNull(scrollLeft)

    fun encodeHorizontalWheelOrNull(scrollLeft: Boolean, col1Based: Int, row1Based: Int): ByteArray? {
        terminalSynchronized(lock) {
            if (!mouseTrackingMode) return null
            val c = col1Based.coerceIn(1, cols.coerceAtLeast(1))
            val r = row1Based.coerceIn(1, rows.coerceAtLeast(1))
            val btn = if (scrollLeft) 66 else 67
            if (sgrMouseMode) {
                return "\u001B[<$btn;$c;${r}M".encodeToByteArray()
            }
            if (c <= 223 && r <= 223) {
                return byteArrayOf(
                    0x1B,
                    '['.code.toByte(),
                    'M'.code.toByte(),
                    (32 + btn).toByte(),
                    (32 + c).toByte(),
                    (32 + r).toByte()
                )
            }
            return null
        }
    }

    /**
     * Encode mouse wheel scroll when remote TUI (herdr-tui / tmux / vim / Claude Code) enables mouse reporting;
     * returns null when local scrollback should handle scrolling instead.
     * Calling without explicit coordinates targets the viewport center rather than `(1, 1)`.
     */
    fun encodeWheelOrNull(scrollUp: Boolean): ByteArray? = encodeCenterWheelOrNull(scrollUp)

    fun encodeWheelOrNull(scrollUp: Boolean, col1Based: Int, row1Based: Int): ByteArray? {
        terminalSynchronized(lock) {
            val c = col1Based.coerceIn(1, cols.coerceAtLeast(1))
            val r = row1Based.coerceIn(1, rows.coerceAtLeast(1))
            if (mouseTrackingMode) {
                val btn = if (scrollUp) 64 else 65
                if (sgrMouseMode) {
                    return "\u001B[<$btn;$c;${r}M".encodeToByteArray()
                }
                if (c <= 223 && r <= 223) {
                    return byteArrayOf(
                        0x1B,
                        '['.code.toByte(),
                        'M'.code.toByte(),
                        (32 + btn).toByte(),
                        (32 + c).toByte(),
                        (32 + r).toByte()
                    )
                }
            }
            if (usingAltBuffer) {
                // In alt-screen apps without mouse tracking (e.g. less), send Up/Down arrow
                return encodeSpecialKey(if (scrollUp) SpecialKey.UP else SpecialKey.DOWN)
            }
            return null
        }
    }

    fun encodeMousePressOrNull(col1Based: Int, row1Based: Int, button: Int = 0): ByteArray? {
        terminalSynchronized(lock) {
            if (!mouseTrackingMode) return null
            val c = col1Based.coerceIn(1, cols.coerceAtLeast(1))
            val r = row1Based.coerceIn(1, rows.coerceAtLeast(1))
            return if (sgrMouseMode) {
                "\u001B[<$button;$c;${r}M".encodeToByteArray()
            } else if (c <= 223 && r <= 223) {
                byteArrayOf(
                    0x1B,
                    '['.code.toByte(),
                    'M'.code.toByte(),
                    (32 + button).toByte(),
                    (32 + c).toByte(),
                    (32 + r).toByte()
                )
            } else {
                null
            }
        }
    }

    fun encodeMouseDragOrNull(col1Based: Int, row1Based: Int, button: Int = 0): ByteArray? {
        terminalSynchronized(lock) {
            if (!mouseDragTrackingMode) return null
            val c = col1Based.coerceIn(1, cols.coerceAtLeast(1))
            val r = row1Based.coerceIn(1, rows.coerceAtLeast(1))
            val cb = 32 + button
            return if (sgrMouseMode) {
                "\u001B[<$cb;$c;${r}M".encodeToByteArray()
            } else if (c <= 223 && r <= 223) {
                byteArrayOf(
                    0x1B,
                    '['.code.toByte(),
                    'M'.code.toByte(),
                    (32 + cb).toByte(),
                    (32 + c).toByte(),
                    (32 + r).toByte()
                )
            } else {
                null
            }
        }
    }

    fun encodeMouseReleaseOrNull(col1Based: Int, row1Based: Int, button: Int = 0): ByteArray? {
        terminalSynchronized(lock) {
            if (!mouseTrackingMode) return null
            val c = col1Based.coerceIn(1, cols.coerceAtLeast(1))
            val r = row1Based.coerceIn(1, rows.coerceAtLeast(1))
            return if (sgrMouseMode) {
                "\u001B[<$button;$c;${r}m".encodeToByteArray()
            } else {
                val x10Col = c.coerceAtMost(223)
                val x10Row = r.coerceAtMost(223)
                byteArrayOf(
                    0x1B,
                    '['.code.toByte(),
                    'M'.code.toByte(),
                    (32 + 3).toByte(),
                    (32 + x10Col).toByte(),
                    (32 + x10Row).toByte()
                )
            }
        }
    }
}
