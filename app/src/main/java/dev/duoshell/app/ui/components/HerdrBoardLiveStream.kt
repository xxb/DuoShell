/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import dev.duoshell.app.ssh.HERDR_LIVE_COLOR_FRAME_INTERVAL_MS
import dev.duoshell.app.ssh.HERDR_LIVE_DEFAULT_COLS
import dev.duoshell.app.ssh.HERDR_LIVE_DEFAULT_ROWS
import dev.duoshell.app.ssh.HERDR_LIVE_EINK_FRAME_INTERVAL_MS
import dev.duoshell.terminal.TerminalEmulator
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private const val HERDR_LIVE_MIN_COLS = 20
private const val HERDR_LIVE_MAX_COLS = 400
private const val HERDR_LIVE_MIN_ROWS = 6
private const val HERDR_LIVE_MAX_ROWS = 200
private const val HERDR_LIVE_DEFAULT_RETRY_DELAY_MS = 1_500L
private const val HERDR_LIVE_DEFAULT_MAX_INITIAL_FAILURES = 2

enum class HerdrBoardViewMode {
    LIVE_TERMINAL,
    COMPACT_TEXT
}

enum class HerdrLiveStreamStatus {
    IDLE,
    CONNECTING,
    STREAMING,
    UNAVAILABLE
}

internal data class HerdrLiveStreamKey(
    val sessionId: String,
    val targetAddress: String
)

internal class HerdrLiveSessionHolder(
    val key: HerdrLiveStreamKey,
    val emulator: TerminalEmulator
)

internal data class HerdrLiveObserveConfig(
    val sessionId: String,
    val targetAddress: String,
    val cols: Int,
    val rows: Int,
    val retryDelayMs: Long = HERDR_LIVE_DEFAULT_RETRY_DELAY_MS,
    val maxInitialFailures: Int = HERDR_LIVE_DEFAULT_MAX_INITIAL_FAILURES
)

internal fun resolveEffectiveHerdrLiveDimensions(cols: Int, rows: Int): Pair<Int, Int> {
    val safeCols = if (cols > 0) cols.coerceIn(HERDR_LIVE_MIN_COLS, HERDR_LIVE_MAX_COLS) else HERDR_LIVE_DEFAULT_COLS
    val safeRows = if (rows > 0) rows.coerceIn(HERDR_LIVE_MIN_ROWS, HERDR_LIVE_MAX_ROWS) else HERDR_LIVE_DEFAULT_ROWS
    return safeCols to safeRows
}

internal fun resolveHerdrLiveFrameIntervalMs(isEinkTheme: Boolean): Long =
    if (isEinkTheme) HERDR_LIVE_EINK_FRAME_INTERVAL_MS else HERDR_LIVE_COLOR_FRAME_INTERVAL_MS

internal fun shouldRenderHerdrLiveTerminal(
    viewMode: HerdrBoardViewMode,
    streamStatus: HerdrLiveStreamStatus,
    hasFrame: Boolean,
    emulator: TerminalEmulator?
): Boolean = viewMode == HerdrBoardViewMode.LIVE_TERMINAL &&
    streamStatus != HerdrLiveStreamStatus.UNAVAILABLE &&
    hasFrame &&
    emulator != null

internal suspend fun runHerdrLiveObserveLoop(
    config: HerdrLiveObserveConfig,
    onStatusChanged: (HerdrLiveStreamStatus) -> Unit,
    onBytesReceived: (ByteArray, Int) -> Unit,
    streamObserve: suspend (cols: Int, rows: Int, onChunk: (ByteArray, Int) -> Unit) -> Result<Unit>
) {
    var consecutiveEmptyFailures = 0
    var markedUnavailable = false
    try {
        while (coroutineContext.isActive) {
            val attempt = runSingleObserveAttempt(config, onStatusChanged, onBytesReceived, streamObserve)
            if (!coroutineContext.isActive) break
            consecutiveEmptyFailures = if (!attempt.receivedAnyBytes && attempt.failed) {
                consecutiveEmptyFailures + 1
            } else {
                0
            }
            if (consecutiveEmptyFailures >= config.maxInitialFailures.coerceAtLeast(1)) {
                markedUnavailable = true
                onStatusChanged(HerdrLiveStreamStatus.UNAVAILABLE)
                return
            }
            onStatusChanged(HerdrLiveStreamStatus.CONNECTING)
            delay(config.retryDelayMs.coerceAtLeast(50L))
        }
    } catch (ce: CancellationException) {
        throw ce
    } finally {
        if (!markedUnavailable) {
            onStatusChanged(HerdrLiveStreamStatus.IDLE)
        }
    }
}

private data class ObserveAttemptOutcome(
    val receivedAnyBytes: Boolean,
    val failed: Boolean
)

private suspend fun runSingleObserveAttempt(
    config: HerdrLiveObserveConfig,
    onStatusChanged: (HerdrLiveStreamStatus) -> Unit,
    onBytesReceived: (ByteArray, Int) -> Unit,
    streamObserve: suspend (cols: Int, rows: Int, onChunk: (ByteArray, Int) -> Unit) -> Result<Unit>
): ObserveAttemptOutcome {
    onStatusChanged(HerdrLiveStreamStatus.CONNECTING)
    var receivedAny = false
    val result = streamObserve(config.cols, config.rows) { bytes, len ->
        if (len > 0) {
            if (!receivedAny) {
                receivedAny = true
                onStatusChanged(HerdrLiveStreamStatus.STREAMING)
            }
            onBytesReceived(bytes, len)
        }
    }
    return ObserveAttemptOutcome(receivedAnyBytes = receivedAny, failed = result.isFailure)
}
