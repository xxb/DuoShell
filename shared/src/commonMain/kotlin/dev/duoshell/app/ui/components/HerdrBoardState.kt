/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.duoshell.app.platform.MonotonicClock
import dev.duoshell.app.settings.IdleProtectionStage
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ssh.HERDR_BOARD_EINK_POLL_INTERVAL_MS
import dev.duoshell.app.ssh.HERDR_BOARD_LIVE_EINK_METADATA_POLL_INTERVAL_MS
import dev.duoshell.app.ssh.HERDR_BOARD_LIVE_METADATA_POLL_INTERVAL_MS
import dev.duoshell.app.ssh.HERDR_BOARD_POLL_INTERVAL_MS
import dev.duoshell.app.ssh.HerdrBoardErrorKind
import dev.duoshell.app.ssh.HerdrBoardException
import dev.duoshell.app.ssh.HerdrBoardSnapshot
import dev.duoshell.app.ssh.OutOfBandExecSession
import dev.duoshell.app.ssh.buildHerdrObserveCommand
import dev.duoshell.app.ssh.isOutOfBandTimeoutError
import dev.duoshell.app.ssh.isValidHerdrTarget
import dev.duoshell.app.ssh.sampleHerdrBoard
import dev.duoshell.app.ui.i18n.OverlayStrings
import dev.duoshell.terminal.TerminalEmulator
import dev.duoshell.terminal.TerminalPaletteRegistry
import dev.duoshell.terminal.TerminalPaletteSpec
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull

@Immutable
data class HerdrBoardStrings(
    val modalTitle: String = "📡 实时看板",
    val targetPickerFallback: String = "hc 会话",
    val sshNotConnected: String = "会话未连接",
    val sshConnecting: String = "正在连接 SSH...",
    val hcMissingTitle: String = "远端未安装 hc",
    val hcMissingHint: String = "需先安装 herdr-core (hc) 并确保在 PATH 中",
    val noLiveSessionsTitle: String = "暂无活跃 hc 会话",
    val noLiveSessionsHint: String = "在远端启动 hc run 后点 ↻ 刷新",
    val collecting: String = "📡 正在订阅 hc 会话...",
    val timeout: String = "采样超时",
    val readFailed: String = "读取失败",
    val closeLabel: String = "✕ 收起",
    val modeLiveLabel: String = "实况",
    val modeSummaryLabel: String = "摘要",
    val zoomResetLabel: String = "复原"
)

fun OverlayStrings.toHerdrBoardStrings(): HerdrBoardStrings = HerdrBoardStrings(
    modalTitle = herdrBoardModalTitle,
    targetPickerFallback = herdrBoardPickerFallback,
    sshNotConnected = herdrBoardSshNotConnected,
    sshConnecting = herdrBoardSshConnecting,
    hcMissingTitle = herdrBoardHcMissingTitle,
    hcMissingHint = herdrBoardHcMissingHint,
    noLiveSessionsTitle = herdrBoardNoLiveTitle,
    noLiveSessionsHint = herdrBoardNoLiveHint,
    collecting = herdrBoardCollecting,
    timeout = herdrBoardTimeout,
    readFailed = herdrBoardReadFailed,
    closeLabel = herdrBoardClose,
    modeLiveLabel = herdrBoardModeLive,
    modeSummaryLabel = herdrBoardModeSummary,
    zoomResetLabel = herdrBoardZoomReset
)

data class HerdrBoardError(
    val kind: HerdrBoardErrorKind,
    val message: String
)

@Immutable
data class HerdrBoardPollingConfig(
    val isLiveBoardSlotVisible: Boolean,
    val protectionStage: IdleProtectionStage,
    val configuredTarget: String = "",
    val configuredHint: String = "",
    val isEinkTheme: Boolean = false,
    val strings: HerdrBoardStrings = HerdrBoardStrings(),
    val terminalPaletteSpec: TerminalPaletteSpec = TerminalPaletteRegistry.CYBERDECK_DARK,
    val isUiStarted: Boolean = true
)

@Immutable
data class HerdrBoardPanelCallbacks(
    val onSelectTarget: (targetAddress: String, targetHint: String) -> Unit,
    val onRefresh: () -> Unit,
    val onExpandModal: () -> Unit,
    val onMarkInteraction: () -> Unit
)

@Immutable
data class HerdrBoardModalCallbacks(
    val onSelectTarget: (targetAddress: String, targetHint: String) -> Unit,
    val onRefresh: () -> Unit,
    val onMarkInteraction: () -> Unit,
    val onDismiss: () -> Unit
)

data class HerdrLoopConfig(
    val boardState: HerdrBoardState,
    val sessionId: String,
    val sessionState: ConnectionState?,
    val configuredTarget: String,
    val isEinkTheme: Boolean,
    val pollIntervalMs: Long = resolveHerdrBoardPollIntervalMs(isEinkTheme),
    val strings: HerdrBoardStrings = HerdrBoardStrings(),
    val pollIntervalMsProvider: (() -> Long)? = null
)

/**
 * Pure visibility, OLED burn-in, and lifecycle gating predicate for `hc` polling:
 * polling runs ONLY when the live board bay or modal is visibly mounted, OLED protection is
 * [IdleProtectionStage.ACTIVE], and the UI host is started/foregrounded.
 */
fun isHerdrBoardPollingEnabled(
    isLiveBoardVisible: Boolean,
    protectionStage: IdleProtectionStage,
    isUiStarted: Boolean
): Boolean = isLiveBoardVisible && protectionStage == IdleProtectionStage.ACTIVE && isUiStarted

fun resolveHerdrBoardPollIntervalMs(isEinkTheme: Boolean): Long =
    if (isEinkTheme) HERDR_BOARD_EINK_POLL_INTERVAL_MS else HERDR_BOARD_POLL_INTERVAL_MS

fun formatHerdrError(
    error: Throwable,
    connectionState: ConnectionState?,
    strings: HerdrBoardStrings = HerdrBoardStrings()
): HerdrBoardError {
    if (error is HerdrBoardException) {
        val msg = when (error.kind) {
            HerdrBoardErrorKind.SSH_NOT_CONNECTED -> strings.sshNotConnected
            HerdrBoardErrorKind.SSH_CONNECTING -> strings.sshConnecting
            HerdrBoardErrorKind.HC_MISSING -> strings.hcMissingTitle
            HerdrBoardErrorKind.NO_LIVE_TERMINALS -> strings.noLiveSessionsTitle
            HerdrBoardErrorKind.TIMEOUT -> strings.timeout
            HerdrBoardErrorKind.READ_FAILED -> strings.readFailed
        }
        return HerdrBoardError(kind = error.kind, message = msg)
    }
    return when {
        isOutOfBandTimeoutError(error) -> HerdrBoardError(HerdrBoardErrorKind.TIMEOUT, strings.timeout)
        connectionState == ConnectionState.CONNECTING ->
            HerdrBoardError(HerdrBoardErrorKind.SSH_CONNECTING, strings.sshConnecting)
        connectionState != ConnectionState.CONNECTED ->
            HerdrBoardError(HerdrBoardErrorKind.SSH_NOT_CONNECTED, strings.sshNotConnected)
        else -> HerdrBoardError(
            kind = HerdrBoardErrorKind.READ_FAILED,
            message = error.message?.trim()?.take(28)?.ifBlank { strings.readFailed } ?: strings.readFailed
        )
    }
}

@Suppress("TooManyFunctions")
@Stable
class HerdrBoardState {
    var snapshots by mutableStateOf<Map<String, HerdrBoardSnapshot>>(emptyMap())
        internal set
    var errorsBySession by mutableStateOf<Map<String, HerdrBoardError>>(emptyMap())
        internal set
    var refreshingSessionId by mutableStateOf<String?>(null)
        internal set
    var visibleInstanceCount by mutableIntStateOf(0)
    var viewMode by mutableStateOf(HerdrBoardViewMode.LIVE_TERMINAL)
        internal set
    var liveStreamStatus by mutableStateOf(HerdrLiveStreamStatus.IDLE)
    var liveReconnectNonce by mutableIntStateOf(0)
        internal set
    var terminalPaletteSpec by mutableStateOf(TerminalPaletteRegistry.CYBERDECK_DARK)
        internal set

    val liveStreamHasFrameFlow = MutableStateFlow(false)
    val liveStreamHasFrame: Boolean get() = liveStreamHasFrameFlow.value

    private val refreshChannel = Channel<Unit>(Channel.CONFLATED)
    private val resolvedReadCache = HashMap<String, Pair<String, String>>()
    private var liveHolder by mutableStateOf<HerdrLiveSessionHolder?>(null)

    fun snapshotFor(sessionId: String?): HerdrBoardSnapshot? = if (sessionId == null) null else snapshots[sessionId]

    fun errorFor(sessionId: String?): HerdrBoardError? = if (sessionId == null) null else errorsBySession[sessionId]

    fun liveEmulatorFor(sessionId: String?, targetAddress: String?): TerminalEmulator? {
        val holder = liveHolder
        val matches = sessionId != null &&
            !targetAddress.isNullOrBlank() &&
            holder != null &&
            holder.key == HerdrLiveStreamKey(sessionId, targetAddress)
        return if (matches) holder.emulator else null
    }

    fun acquireLiveEmulator(sessionId: String, targetAddress: String, cols: Int, rows: Int): TerminalEmulator {
        val (safeCols, safeRows) = resolveEffectiveHerdrLiveDimensions(cols, rows)
        val key = HerdrLiveStreamKey(sessionId, targetAddress)
        val existing = liveHolder
        if (existing != null && existing.key == key) {
            if (existing.emulator.cols != safeCols || existing.emulator.rows != safeRows) {
                existing.emulator.resize(safeCols, safeRows)
            }
            return existing.emulator
        }
        val created = TerminalEmulator(initialCols = safeCols, initialRows = safeRows, maxScrollback = 200)
        liveStreamHasFrameFlow.value = false
        liveHolder = HerdrLiveSessionHolder(key, created)
        return created
    }

    fun toggleViewMode() {
        viewMode = if (viewMode == HerdrBoardViewMode.LIVE_TERMINAL) {
            HerdrBoardViewMode.COMPACT_TEXT
        } else {
            if (liveStreamStatus == HerdrLiveStreamStatus.UNAVAILABLE) {
                liveStreamStatus = HerdrLiveStreamStatus.IDLE
            }
            liveReconnectNonce += 1
            HerdrBoardViewMode.LIVE_TERMINAL
        }
    }

    fun requestImmediateRefresh() {
        if (viewMode == HerdrBoardViewMode.LIVE_TERMINAL && liveStreamStatus == HerdrLiveStreamStatus.UNAVAILABLE) {
            liveStreamStatus = HerdrLiveStreamStatus.IDLE
            liveReconnectNonce += 1
        }
        refreshChannel.trySend(Unit)
    }

    internal fun resolveProbeReadTarget(sessionId: String, configuredTarget: String): String {
        val cleanConfigured = configuredTarget.trim()
        val cached = resolvedReadCache[sessionId]
        return if (cached != null && cached.first == cleanConfigured) cached.second else cleanConfigured
    }

    internal fun drainPendingRefresh() {
        while (refreshChannel.tryReceive().isSuccess) {
            // Drain stale wakeups before starting a fresh polling cycle
        }
    }

    internal suspend fun awaitNextRefreshTrigger(intervalMs: Long = HERDR_BOARD_POLL_INTERVAL_MS) {
        withTimeoutOrNull(intervalMs) { refreshChannel.receive() }
    }

    fun publishSuccess(
        sessionId: String,
        next: HerdrBoardSnapshot,
        configuredTarget: String = next.targetAddress,
        isEinkTheme: Boolean = false
    ) {
        resolvedReadCache[sessionId] = configuredTarget.trim() to next.targetAddress
        val prev = snapshots[sessionId]
        val skipEinkChurn = isEinkTheme &&
            prev != null &&
            prev.targetAddress == next.targetAddress &&
            prev.dedupKey == next.dedupKey &&
            prev.targetCols == next.targetCols &&
            prev.targetRows == next.targetRows
        if (!skipEinkChurn) {
            snapshots = snapshots + (sessionId to next)
        }
        if (errorsBySession.containsKey(sessionId)) {
            errorsBySession = errorsBySession - sessionId
        }
    }

    fun publishError(sessionId: String, error: HerdrBoardError) {
        val clearSnapshot = error.kind == HerdrBoardErrorKind.HC_MISSING ||
            error.kind == HerdrBoardErrorKind.NO_LIVE_TERMINALS ||
            error.kind == HerdrBoardErrorKind.SSH_NOT_CONNECTED ||
            error.kind == HerdrBoardErrorKind.SSH_CONNECTING
        if (clearSnapshot && snapshots.containsKey(sessionId)) {
            snapshots = snapshots - sessionId
            resolvedReadCache.remove(sessionId)
            if (liveHolder?.key?.sessionId == sessionId) {
                liveHolder = null
                liveStreamHasFrameFlow.value = false
                liveStreamStatus = HerdrLiveStreamStatus.IDLE
            }
        }
        errorsBySession = errorsBySession + (sessionId to error)
    }

    fun pruneClosedSessions(activeSessionIds: Set<String>) {
        resolvedReadCache.keys.retainAll(activeSessionIds)
        if (snapshots.keys.any { it !in activeSessionIds }) {
            snapshots = snapshots.filterKeys { it in activeSessionIds }
        }
        if (errorsBySession.keys.any { it !in activeSessionIds }) {
            errorsBySession = errorsBySession.filterKeys { it in activeSessionIds }
        }
        if (liveHolder != null && liveHolder?.key?.sessionId !in activeSessionIds) {
            liveHolder = null
            liveStreamHasFrameFlow.value = false
            liveStreamStatus = HerdrLiveStreamStatus.IDLE
        }
    }
}

suspend fun runHerdrBoardPollingLoop(
    config: HerdrLoopConfig,
    sampleBoard: suspend (probeTarget: String) -> Result<HerdrBoardSnapshot>
) {
    config.boardState.drainPendingRefresh()
    try {
        while (coroutineContext.isActive) {
            runSingleHerdrSample(config, sampleBoard)
            val waitMs = config.pollIntervalMsProvider?.invoke() ?: config.pollIntervalMs
            config.boardState.awaitNextRefreshTrigger(waitMs)
        }
    } finally {
        if (config.boardState.refreshingSessionId == config.sessionId) {
            config.boardState.refreshingSessionId = null
        }
    }
}

fun resolveActiveHerdrMetadataPollIntervalMs(boardState: HerdrBoardState, isEinkTheme: Boolean): Long = if (
    boardState.viewMode == HerdrBoardViewMode.LIVE_TERMINAL &&
    boardState.liveStreamStatus == HerdrLiveStreamStatus.STREAMING
) {
    if (isEinkTheme) HERDR_BOARD_LIVE_EINK_METADATA_POLL_INTERVAL_MS else HERDR_BOARD_LIVE_METADATA_POLL_INTERVAL_MS
} else {
    resolveHerdrBoardPollIntervalMs(isEinkTheme)
}

private suspend fun runSingleHerdrSample(
    config: HerdrLoopConfig,
    sampleBoard: suspend (probeTarget: String) -> Result<HerdrBoardSnapshot>
) {
    config.boardState.refreshingSessionId = config.sessionId
    val probeTarget = config.boardState.resolveProbeReadTarget(config.sessionId, config.configuredTarget)
    val result = try {
        sampleBoard(probeTarget)
    } finally {
        if (config.boardState.refreshingSessionId == config.sessionId) {
            config.boardState.refreshingSessionId = null
        }
    }
    coroutineContext.ensureActive()
    result.onSuccess { snapshot ->
        config.boardState.publishSuccess(config.sessionId, snapshot, config.configuredTarget, config.isEinkTheme)
    }.onFailure { err ->
        if (err is CancellationException) throw err
        config.boardState.publishError(config.sessionId, formatHerdrError(err, config.sessionState, config.strings))
    }
}

@Composable
fun SharedHerdrBoardPollingEffect(
    boardState: HerdrBoardState,
    activeSession: OutOfBandExecSession?,
    activeSessionIds: Set<String>,
    config: HerdrBoardPollingConfig
) {
    SideEffect { boardState.terminalPaletteSpec = config.terminalPaletteSpec }
    LaunchedEffect(activeSessionIds) { boardState.pruneClosedSessions(activeSessionIds) }
    DisposableEffect(boardState) {
        onDispose { boardState.refreshingSessionId = null }
    }

    val sessionId = activeSession?.id
    val sessionState = activeSession?.state?.collectAsState()?.value
    val shouldPoll = isHerdrBoardPollingEnabled(
        isLiveBoardVisible = config.isLiveBoardSlotVisible && boardState.visibleInstanceCount > 0,
        protectionStage = config.protectionStage,
        isUiStarted = config.isUiStarted
    )

    LaunchedEffect(
        shouldPoll,
        sessionId,
        sessionState,
        config.configuredTarget,
        config.configuredHint,
        config.isEinkTheme,
        config.strings
    ) {
        if (!shouldPoll || activeSession == null) {
            boardState.refreshingSessionId = null
            return@LaunchedEffect
        }
        if (sessionState != ConnectionState.CONNECTED) {
            boardState.refreshingSessionId = null
            val kind = if (sessionState == ConnectionState.CONNECTING) {
                HerdrBoardErrorKind.SSH_CONNECTING
            } else {
                HerdrBoardErrorKind.SSH_NOT_CONNECTED
            }
            val msg = if (kind == HerdrBoardErrorKind.SSH_CONNECTING) {
                config.strings.sshConnecting
            } else {
                config.strings.sshNotConnected
            }
            boardState.publishError(activeSession.id, HerdrBoardError(kind, msg))
            return@LaunchedEffect
        }
        val loopConfig = HerdrLoopConfig(
            boardState = boardState,
            sessionId = activeSession.id,
            sessionState = sessionState,
            configuredTarget = config.configuredTarget,
            isEinkTheme = config.isEinkTheme,
            strings = config.strings,
            pollIntervalMsProvider = { resolveActiveHerdrMetadataPollIntervalMs(boardState, config.isEinkTheme) }
        )
        runHerdrBoardPollingLoop(loopConfig) { probeTarget ->
            sampleHerdrBoard(
                session = activeSession,
                configuredTarget = config.configuredTarget,
                configuredHint = config.configuredHint,
                monotonicNowMs = MonotonicClock.nowMs(),
                probeTargetOverride = probeTarget.ifBlank { null }
            )
        }
    }
    HerdrLiveObserveEffect(boardState, activeSession, sessionState, shouldPoll)
}

@Composable
private fun HerdrLiveObserveEffect(
    boardState: HerdrBoardState,
    activeSession: OutOfBandExecSession?,
    sessionState: ConnectionState?,
    shouldPoll: Boolean
) {
    val sessionId = activeSession?.id
    val snapshot = boardState.snapshotFor(sessionId)
    val targetAddress = snapshot?.targetAddress?.takeIf(::isValidHerdrTarget)
    val (resolvedCols, resolvedRows) = resolveEffectiveHerdrLiveDimensions(
        cols = snapshot?.targetCols ?: 0,
        rows = snapshot?.targetRows ?: 0
    )
    LaunchedEffect(sessionId, targetAddress) {
        if (boardState.liveStreamStatus == HerdrLiveStreamStatus.UNAVAILABLE) {
            boardState.liveStreamStatus = HerdrLiveStreamStatus.IDLE
        }
    }
    val canStreamLive = shouldPoll &&
        sessionState == ConnectionState.CONNECTED &&
        boardState.viewMode == HerdrBoardViewMode.LIVE_TERMINAL &&
        boardState.liveStreamStatus != HerdrLiveStreamStatus.UNAVAILABLE &&
        activeSession != null &&
        targetAddress != null
    LaunchedEffect(
        canStreamLive,
        sessionId,
        targetAddress,
        resolvedCols,
        resolvedRows,
        boardState.liveReconnectNonce
    ) {
        if (!canStreamLive) {
            if (boardState.liveStreamStatus != HerdrLiveStreamStatus.UNAVAILABLE) {
                boardState.liveStreamStatus = HerdrLiveStreamStatus.IDLE
            }
            return@LaunchedEffect
        }
        val emulator = boardState.acquireLiveEmulator(activeSession.id, targetAddress, resolvedCols, resolvedRows)
        runHerdrLiveObserveLoop(
            config = HerdrLiveObserveConfig(activeSession.id, targetAddress, resolvedCols, resolvedRows),
            onStatusChanged = { boardState.liveStreamStatus = it },
            onBytesReceived = { bytes, len ->
                emulator.processBytes(bytes, 0, len)
                if (!boardState.liveStreamHasFrameFlow.value) {
                    boardState.liveStreamHasFrameFlow.value = true
                }
            },
            streamObserve = { cols, rows, onChunk ->
                activeSession.streamOutOfBandPty(buildHerdrObserveCommand(targetAddress), cols, rows, onChunk)
            }
        )
    }
}
