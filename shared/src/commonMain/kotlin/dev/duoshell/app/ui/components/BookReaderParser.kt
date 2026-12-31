/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import dev.duoshell.app.platform.SharedLock
import dev.duoshell.app.platform.sharedSynchronized
import dev.duoshell.terminal.TerminalEmulator
import dev.duoshell.terminal.TerminalPaletteRegistry
import dev.duoshell.terminal.TerminalPaletteSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object BookReaderParser {
    fun parsePlainText(
        rawText: String,
        title: String,
        sourceLabel: String = "herdr-core",
        contentKindHint: BookContentKind? = null,
        maxHistoryLines: Int = BookReaderConstants.MAX_TERMINAL_HISTORY_LINES
    ): BookDocument {
        val rawLines = PlainTextCleaner.preparePlainRawLines(
            rawText = rawText,
            contentKindHint = contentKindHint,
            maxHistoryLines = maxHistoryLines
        )
        val resolvedKind = contentKindHint ?: ReaderClassifierHelper.inferBookContentKind(rawLines)
        val cleanedLines = if (resolvedKind == BookContentKind.AGENT) {
            AgentTranscriptCleaner.stripAgentChromeAndBanners(rawLines)
        } else {
            rawLines
        }
        val cappedLines = PlainTextCleaner.capHistoryLines(
            rawLines = cleanedLines,
            resolvedKind = resolvedKind,
            contentKindHint = contentKindHint,
            requestedMaxLines = maxHistoryLines
        )
        return ReaderBlockParser.buildBookDocument(
            rawLines = cappedLines,
            spec = BuildDocumentSpec(
                title = title.ifBlank { "终端阅读" },
                sourceLabel = sourceLabel.ifBlank { "herdr-core" },
                anchorLineIndex = 0,
                contentKind = resolvedKind,
                hasLiveMarker = false
            )
        )
    }

    fun extractFromEmulator(
        emulator: TerminalEmulator,
        sessionTitle: String,
        palette: TerminalPaletteSpec = TerminalPaletteRegistry.EINK_MONOCHROME,
        contentKindHint: BookContentKind? = null
    ): BookDocument {
        val scanLimit = if (contentKindHint == BookContentKind.TERMINAL) {
            BookReaderConstants.MAX_TERMINAL_HISTORY_LINES
        } else {
            BookReaderConstants.MAX_AGENT_HISTORY_LINES
        }
        val snapshot = emulator.withLock {
            EmulatorCaptureHelper.captureEmulatorRows(this, palette, scanLimit)
        }
        return buildDocumentFromSnapshot(
            snapshot = snapshot,
            title = sessionTitle,
            sourceLabelOverride = null,
            contentKindHint = contentKindHint,
            hasLiveMarker = true
        )
    }

    /**
     * Parses raw ANSI bytes captured from a read-only `hc connect` -> `terminal.attach` stream
     * using an off-screen [TerminalEmulator]. Returns `null` if the stream enters alternate-screen
     * mode or yields no extractable content so callers can fall back to `hc read`.
     */
    fun parseStyledAnsiStream(
        ansiBytes: ByteArray,
        cols: Int,
        rows: Int,
        title: String,
        contentKindHint: BookContentKind? = null
    ): BookDocument? {
        if (ansiBytes.isEmpty()) return null
        val offscreen = TerminalEmulator(
            initialCols = cols.coerceIn(20, 400),
            initialRows = rows.coerceIn(6, 200),
            maxScrollback = 4000
        )
        offscreen.processBytes(ansiBytes, 0, ansiBytes.size)
        return if (offscreen.isAlternateScreenActive) {
            null
        } else {
            val snapshot = offscreen.withLock {
                EmulatorCaptureHelper.captureEmulatorRows(
                    emulator = this,
                    palette = TerminalPaletteRegistry.EINK_MONOCHROME,
                    maxScanRows = BookReaderConstants.MAX_AGENT_HISTORY_LINES
                )
            }
            buildDocumentFromSnapshot(
                snapshot = snapshot,
                title = title,
                sourceLabelOverride = "herdr-core",
                contentKindHint = contentKindHint,
                hasLiveMarker = false
            ).takeIf { it.blocks.isNotEmpty() }
        }
    }

    private fun buildDocumentFromSnapshot(
        snapshot: EmulatorSnapshot,
        title: String,
        sourceLabelOverride: String?,
        contentKindHint: BookContentKind?,
        hasLiveMarker: Boolean
    ): BookDocument {
        val rawLines = EmulatorCaptureHelper.cleanPhysicalRows(snapshot)
        val resolvedKind = contentKindHint ?: ReaderClassifierHelper.inferBookContentKind(rawLines)
        val cleanedLines = if (resolvedKind == BookContentKind.AGENT) {
            AgentTranscriptCleaner.stripAgentChromeAndBanners(rawLines)
        } else {
            rawLines
        }
        val finalLines = if (
            resolvedKind == BookContentKind.TERMINAL &&
            cleanedLines.size > BookReaderConstants.MAX_TERMINAL_HISTORY_LINES
        ) {
            cleanedLines.takeLast(BookReaderConstants.MAX_TERMINAL_HISTORY_LINES)
        } else {
            cleanedLines
        }
        val firstLive = if (hasLiveMarker) {
            finalLines.indexOfFirst { it.inLive }.let { if (it < 0) 0 else it }
        } else {
            0
        }
        val sourceLabel = sourceLabelOverride ?: if (snapshot.looksLikeHct) {
            "终端屏幕提取 (已去框)"
        } else {
            "终端输出提取"
        }
        return ReaderBlockParser.buildBookDocument(
            rawLines = finalLines,
            spec = BuildDocumentSpec(
                title = title.ifBlank { "终端阅读" },
                sourceLabel = sourceLabel,
                anchorLineIndex = firstLive,
                contentKind = resolvedKind,
                hasLiveMarker = hasLiveMarker
            )
        )
    }
}

/**
 * Coordinates thread-safe Book Reader extraction / remote payload loading across IO callbacks and
 * the Main UI thread, guaranteeing stale loads or dismissed modals never resurrect out of order.
 */
class BookReaderLoadCoordinator(
    private val scope: CoroutineScope,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val workerDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val onPublish: (BookDocument?) -> Unit
) {
    private val lock = SharedLock()
    private var requestSeq = 0L
    private var activeJob: Job? = null

    fun submit(loader: suspend () -> BookDocument?, canPublish: () -> Boolean = { true }) {
        val seq: Long
        val prevJob: Job?
        sharedSynchronized(lock) {
            seq = ++requestSeq
            prevJob = activeJob
            activeJob = null
        }
        prevJob?.cancel()
        val job = scope.launch(mainDispatcher) {
            if (sharedSynchronized(lock) { seq != requestSeq }) return@launch
            val doc = runCatching {
                withContext(workerDispatcher) { loader() }
            }.getOrElse { error ->
                if (error is CancellationException) throw error
                null
            }
            if (doc != null && canPublish() && sharedSynchronized(lock) { seq == requestSeq }) {
                onPublish(doc)
            }
        }
        val cancelLate = sharedSynchronized(lock) {
            if (seq == requestSeq) {
                activeJob = job
                false
            } else {
                true
            }
        }
        if (cancelLate) {
            job.cancel()
        }
    }

    fun dismiss() {
        val seq: Long
        val prevJob: Job?
        sharedSynchronized(lock) {
            seq = ++requestSeq
            prevJob = activeJob
            activeJob = null
        }
        prevJob?.cancel()
        val job = scope.launch(mainDispatcher) {
            if (sharedSynchronized(lock) { seq == requestSeq }) {
                onPublish(null)
            }
        }
        val cancelLate = sharedSynchronized(lock) {
            if (seq == requestSeq) {
                activeJob = job
                false
            } else {
                true
            }
        }
        if (cancelLate) {
            job.cancel()
        }
    }
}
