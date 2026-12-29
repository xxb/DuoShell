/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import dev.duoshell.app.platform.MonotonicClock
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.settings.IdleProtectionStage
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ssh.HERDR_BOARD_EINK_POLL_INTERVAL_MS
import dev.duoshell.app.ssh.HERDR_BOARD_LIVE_EINK_METADATA_POLL_INTERVAL_MS
import dev.duoshell.app.ssh.HERDR_BOARD_LIVE_METADATA_POLL_INTERVAL_MS
import dev.duoshell.app.ssh.HERDR_BOARD_POLL_INTERVAL_MS
import dev.duoshell.app.ssh.HerdrBoardErrorKind
import dev.duoshell.app.ssh.HerdrBoardException
import dev.duoshell.app.ssh.HerdrBoardLine
import dev.duoshell.app.ssh.HerdrBoardSnapshot
import dev.duoshell.app.ssh.HerdrLineTone
import dev.duoshell.app.ssh.HerdrTerminalEntry
import dev.duoshell.app.ssh.ShellSession
import dev.duoshell.app.ssh.buildHerdrObserveCommand
import dev.duoshell.app.ssh.classifyHerdrLineTone
import dev.duoshell.app.ssh.computeHerdrTargetHint
import dev.duoshell.app.ssh.formatHerdrTargetLabel
import dev.duoshell.app.ssh.isValidHerdrTarget
import dev.duoshell.app.ssh.sampleHerdrBoard
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.i18n.OverlayStrings
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.DeckSurfaceTokens
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalCyberMonoTypeface
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.isEink
import dev.duoshell.app.ui.theme.isGlass
import dev.duoshell.app.ui.theme.isPaperLike
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import dev.duoshell.terminal.AutoFitReadOnlyTerminalView
import dev.duoshell.terminal.ReadOnlyTerminalConfig
import dev.duoshell.terminal.TerminalEmulator
import dev.duoshell.terminal.TerminalPaletteRegistry
import dev.duoshell.terminal.TerminalPaletteSpec
import java.util.concurrent.TimeoutException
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

internal fun OverlayStrings.toHerdrBoardStrings(): HerdrBoardStrings = HerdrBoardStrings(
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
    val terminalPaletteSpec: TerminalPaletteSpec = TerminalPaletteRegistry.CYBERDECK_DARK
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

/**
 * Pure visibility, OLED burn-in, and lifecycle gating predicate for `hc` polling:
 * polling runs ONLY when the live board bay or modal is visibly mounted, OLED protection is
 * [IdleProtectionStage.ACTIVE], and lifecycle is at least [Lifecycle.State.STARTED].
 */
internal fun isHerdrBoardPollingEnabled(
    isLiveBoardVisible: Boolean,
    protectionStage: IdleProtectionStage,
    lifecycleState: Lifecycle.State
): Boolean = isLiveBoardVisible &&
    protectionStage == IdleProtectionStage.ACTIVE &&
    lifecycleState.isAtLeast(Lifecycle.State.STARTED)

internal fun resolveHerdrBoardPollIntervalMs(isEinkTheme: Boolean): Long =
    if (isEinkTheme) HERDR_BOARD_EINK_POLL_INTERVAL_MS else HERDR_BOARD_POLL_INTERVAL_MS

internal fun formatHerdrError(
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
        error is TimeoutException -> HerdrBoardError(HerdrBoardErrorKind.TIMEOUT, strings.timeout)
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

@Stable
class HerdrBoardState {
    var snapshots by mutableStateOf<Map<String, HerdrBoardSnapshot>>(emptyMap())
        internal set
    var errorsBySession by mutableStateOf<Map<String, HerdrBoardError>>(emptyMap())
        internal set
    var refreshingSessionId by mutableStateOf<String?>(null)
        internal set
    var visibleInstanceCount by mutableIntStateOf(0)
        internal set
    var viewMode by mutableStateOf(HerdrBoardViewMode.LIVE_TERMINAL)
        internal set
    var liveStreamStatus by mutableStateOf(HerdrLiveStreamStatus.IDLE)
        internal set
    var liveReconnectNonce by mutableIntStateOf(0)
        internal set
    var terminalPaletteSpec by mutableStateOf(TerminalPaletteRegistry.CYBERDECK_DARK)
        internal set

    internal val liveStreamHasFrameFlow = MutableStateFlow(false)
    val liveStreamHasFrame: Boolean get() = liveStreamHasFrameFlow.value

    private val refreshChannel = Channel<Unit>(Channel.CONFLATED)
    private val resolvedReadCache = HashMap<String, Pair<String, String>>()
    private var liveHolder by mutableStateOf<HerdrLiveSessionHolder?>(null)

    fun snapshotFor(sessionId: String?): HerdrBoardSnapshot? = if (sessionId == null) null else snapshots[sessionId]

    fun errorFor(sessionId: String?): HerdrBoardError? = if (sessionId == null) null else errorsBySession[sessionId]

    fun liveEmulatorFor(sessionId: String?, targetAddress: String?): TerminalEmulator? {
        if (sessionId == null || targetAddress.isNullOrBlank()) return null
        val holder = liveHolder ?: return null
        return holder.emulator.takeIf { holder.key == HerdrLiveStreamKey(sessionId, targetAddress) }
    }

    internal fun acquireLiveEmulator(sessionId: String, targetAddress: String, cols: Int, rows: Int): TerminalEmulator {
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
        if (cached != null && cached.first == cleanConfigured) {
            return cached.second
        }
        return cleanConfigured
    }

    internal fun drainPendingRefresh() {
        while (refreshChannel.tryReceive().isSuccess) {
            // Drain stale wakeups before starting a fresh polling cycle
        }
    }

    internal suspend fun awaitNextRefreshTrigger(intervalMs: Long = HERDR_BOARD_POLL_INTERVAL_MS) {
        withTimeoutOrNull(intervalMs) {
            refreshChannel.receive()
        }
    }

    internal fun publishSuccess(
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

    internal fun publishError(sessionId: String, error: HerdrBoardError) {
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

internal data class HerdrLoopConfig(
    val boardState: HerdrBoardState,
    val sessionId: String,
    val sessionState: ConnectionState?,
    val configuredTarget: String,
    val isEinkTheme: Boolean,
    val pollIntervalMs: Long = resolveHerdrBoardPollIntervalMs(isEinkTheme),
    val strings: HerdrBoardStrings = HerdrBoardStrings(),
    val pollIntervalMsProvider: (() -> Long)? = null
)

internal suspend fun runHerdrBoardPollingLoop(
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

internal fun resolveActiveHerdrMetadataPollIntervalMs(boardState: HerdrBoardState, isEinkTheme: Boolean): Long = if (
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
        config.boardState.publishSuccess(
            sessionId = config.sessionId,
            next = snapshot,
            configuredTarget = config.configuredTarget,
            isEinkTheme = config.isEinkTheme
        )
    }.onFailure { err ->
        if (err is CancellationException) throw err
        config.boardState.publishError(
            sessionId = config.sessionId,
            error = formatHerdrError(err, config.sessionState, config.strings)
        )
    }
}

@Composable
fun HerdrBoardPollingEffect(
    boardState: HerdrBoardState,
    activeSession: ShellSession?,
    activeSessionIds: Set<String>,
    config: HerdrBoardPollingConfig
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateAsState()

    SideEffect {
        boardState.terminalPaletteSpec = config.terminalPaletteSpec
    }

    LaunchedEffect(activeSessionIds) {
        boardState.pruneClosedSessions(activeSessionIds)
    }

    DisposableEffect(boardState) {
        onDispose {
            boardState.refreshingSessionId = null
        }
    }

    val sessionId = activeSession?.id
    val sessionState = activeSession?.state?.collectAsState()?.value
    val shouldPoll = isHerdrBoardPollingEnabled(
        isLiveBoardVisible = config.isLiveBoardSlotVisible && boardState.visibleInstanceCount > 0,
        protectionStage = config.protectionStage,
        lifecycleState = lifecycleState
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

    HerdrLiveObserveEffect(
        boardState = boardState,
        activeSession = activeSession,
        sessionState = sessionState,
        shouldPoll = shouldPoll
    )
}

@Composable
private fun HerdrLiveObserveEffect(
    boardState: HerdrBoardState,
    activeSession: ShellSession?,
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

    val shouldStreamLive = shouldPoll &&
        sessionState == ConnectionState.CONNECTED &&
        boardState.viewMode == HerdrBoardViewMode.LIVE_TERMINAL &&
        boardState.liveStreamStatus != HerdrLiveStreamStatus.UNAVAILABLE &&
        targetAddress != null

    LaunchedEffect(
        shouldStreamLive,
        sessionId,
        targetAddress,
        resolvedCols,
        resolvedRows,
        boardState.liveReconnectNonce
    ) {
        val currentSession = activeSession
        if (!shouldStreamLive || currentSession == null || targetAddress == null) {
            if (boardState.liveStreamStatus != HerdrLiveStreamStatus.UNAVAILABLE) {
                boardState.liveStreamStatus = HerdrLiveStreamStatus.IDLE
            }
            return@LaunchedEffect
        }
        val activeSessionId = currentSession.id

        val emulator = boardState.acquireLiveEmulator(
            sessionId = activeSessionId,
            targetAddress = targetAddress,
            cols = resolvedCols,
            rows = resolvedRows
        )
        runHerdrLiveObserveLoop(
            config = HerdrLiveObserveConfig(
                sessionId = activeSessionId,
                targetAddress = targetAddress,
                cols = resolvedCols,
                rows = resolvedRows
            ),
            onStatusChanged = { status ->
                boardState.liveStreamStatus = status
            },
            onBytesReceived = { bytes, len ->
                emulator.processBytes(bytes, 0, len)
                if (!boardState.liveStreamHasFrameFlow.value) {
                    boardState.liveStreamHasFrameFlow.value = true
                }
            },
            streamObserve = { cols, rows, onChunk ->
                currentSession.streamOutOfBandPty(
                    command = buildHerdrObserveCommand(targetAddress),
                    cols = cols,
                    rows = rows,
                    onChunk = onChunk
                )
            }
        )
    }
}

@Composable
fun HerdrBoardPanel(
    boardState: HerdrBoardState,
    activeSession: ShellSession?,
    callbacks: HerdrBoardPanelCallbacks,
    modifier: Modifier = Modifier,
    strings: HerdrBoardStrings = LocalAppStrings.current.overlays.toHerdrBoardStrings()
) {
    DisposableEffect(boardState) {
        boardState.visibleInstanceCount += 1
        onDispose {
            boardState.visibleInstanceCount = (boardState.visibleInstanceCount - 1).coerceAtLeast(0)
        }
    }

    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val tokens = themeSurfaceTokens(visualTheme)
    val sessionId = activeSession?.id
    val connectionState = activeSession?.state?.collectAsState()?.value ?: ConnectionState.DISCONNECTED
    val snapshot = boardState.snapshotFor(sessionId)
    val error = boardState.errorFor(sessionId)
    val isRefreshing = sessionId != null && boardState.refreshingSessionId == sessionId
    val hasLiveFrame by boardState.liveStreamHasFrameFlow.collectAsState()
    val liveEmulator = boardState.liveEmulatorFor(sessionId, snapshot?.targetAddress)
    val shouldShowLive = shouldRenderHerdrLiveTerminal(
        viewMode = boardState.viewMode,
        streamStatus = boardState.liveStreamStatus,
        hasFrame = hasLiveFrame,
        emulator = liveEmulator
    )
    val effectivePalette = resolveEffectiveHerdrBoardPalette(visualTheme, boardState.terminalPaletteSpec)
    var showTargetPicker by remember { mutableStateOf(false) }

    BoxWithConstraints(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .liquidGlassPanel(
                visualTheme = visualTheme,
                intensity = intensity,
                cornerRadius = 8.dp,
                classicFill = if (visualTheme.isPaperLike) tokens.cardBg else CyberColors.VoidBg,
                classicBorder = tokens.border,
                glassFill = NeonGlassColors.NightDeckTop.copy(alpha = 0.84f),
                topLeftRim = NeonGlassColors.NeonCyanSoft.copy(alpha = 0.45f),
                bottomRightRim = NeonGlassColors.NeonPink.copy(alpha = 0.40f),
                topSheenAlpha = 0.08f
            )
            .padding(horizontal = 6.dp, vertical = 4.dp)
    ) {
        val compactHeight = maxHeight < 92.dp
        val hasAlert = snapshot?.compactLines?.any { it.tone == HerdrLineTone.ALERT } == true
        val dotColor = resolveStatusDotColor(connectionState, snapshot, error, hasAlert, tokens)

        HerdrBoardPanelBody(
            state = HerdrPanelBodyState(
                connectionState = connectionState,
                snapshot = snapshot,
                error = error,
                dotColor = dotColor,
                isRefreshing = isRefreshing,
                compactHeight = compactHeight,
                showTargetPicker = showTargetPicker,
                strings = strings,
                viewMode = boardState.viewMode,
                liveStreaming = boardState.liveStreamStatus == HerdrLiveStreamStatus.STREAMING,
                shouldShowLiveTerminal = shouldShowLive,
                liveEmulator = liveEmulator,
                effectivePalette = effectivePalette
            ),
            onSetPickerOpen = { showTargetPicker = it },
            onToggleViewMode = {
                callbacks.onMarkInteraction()
                boardState.toggleViewMode()
            },
            onSelectTarget = { entry ->
                callbacks.onMarkInteraction()
                showTargetPicker = false
                callbacks.onSelectTarget(entry.address, computeHerdrTargetHint(entry))
                boardState.requestImmediateRefresh()
            },
            callbacks = callbacks
        )
    }
}

private data class HerdrPanelBodyState(
    val connectionState: ConnectionState,
    val snapshot: HerdrBoardSnapshot?,
    val error: HerdrBoardError?,
    val dotColor: Color,
    val isRefreshing: Boolean,
    val compactHeight: Boolean,
    val showTargetPicker: Boolean,
    val strings: HerdrBoardStrings,
    val viewMode: HerdrBoardViewMode,
    val liveStreaming: Boolean,
    val shouldShowLiveTerminal: Boolean,
    val liveEmulator: TerminalEmulator?,
    val effectivePalette: TerminalPaletteSpec
)

@Composable
private fun HerdrBoardPanelBody(
    state: HerdrPanelBodyState,
    onSetPickerOpen: (Boolean) -> Unit,
    onToggleViewMode: () -> Unit,
    onSelectTarget: (HerdrTerminalEntry) -> Unit,
    callbacks: HerdrBoardPanelCallbacks
) {
    val snapshot = state.snapshot
    val error = state.error
    val selectorText = snapshot?.targetLabel ?: state.strings.targetPickerFallback
    val visualTheme = LocalDeckVisualTheme.current
    val tokens = themeSurfaceTokens(visualTheme)
    val monoTypeface = LocalCyberMonoTypeface.current

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            HerdrPanelHeader(
                props = HerdrPanelHeaderProps(
                    dotColor = state.dotColor,
                    selectorLabel = "📡 $selectorText ▾",
                    pickerOpen = state.showTargetPicker,
                    isRefreshing = state.isRefreshing,
                    hasPickerItems = snapshot != null && snapshot.terminals.isNotEmpty(),
                    viewMode = state.viewMode,
                    liveStreaming = state.liveStreaming
                ),
                onTogglePicker = {
                    callbacks.onMarkInteraction()
                    if (snapshot != null && snapshot.terminals.isNotEmpty()) {
                        onSetPickerOpen(!state.showTargetPicker)
                    }
                },
                onToggleViewMode = onToggleViewMode,
                onRefresh = {
                    callbacks.onMarkInteraction()
                    callbacks.onRefresh()
                },
                onExpand = {
                    callbacks.onMarkInteraction()
                    callbacks.onExpandModal()
                }
            )

            if (state.showTargetPicker && snapshot != null && snapshot.terminals.isNotEmpty()) {
                HerdrTargetSwitcherStrip(
                    terminals = snapshot.terminals,
                    selectedAddress = snapshot.targetAddress,
                    chipHeight = 20.dp,
                    onSelect = onSelectTarget
                )
            }

            HerdrBoardPanelContentArea(
                state = state,
                callbacks = callbacks,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            )
        }

        if (snapshot != null && error != null && !state.compactHeight && !state.shouldShowLiveTerminal) {
            HerdrRetryCapsule(
                message = error.message,
                onClick = {
                    callbacks.onMarkInteraction()
                    callbacks.onRefresh()
                },
                modifier = Modifier.align(Alignment.BottomEnd)
            )
        }
    }
}

@Composable
private fun HerdrBoardPanelContentArea(
    state: HerdrPanelBodyState,
    callbacks: HerdrBoardPanelCallbacks,
    modifier: Modifier = Modifier
) {
    val snapshot = state.snapshot
    val visualTheme = LocalDeckVisualTheme.current
    val tokens = themeSurfaceTokens(visualTheme)
    val monoTypeface = LocalCyberMonoTypeface.current

    if (snapshot == null) {
        HerdrEmptyOrErrorState(
            connectionState = state.connectionState,
            error = state.error,
            strings = state.strings,
            modifier = modifier
        )
        return
    }

    val liveEmulator = state.liveEmulator
    if (state.shouldShowLiveTerminal && liveEmulator != null) {
        val liveShape = RoundedCornerShape(6.dp)
        val borderColor = if (visualTheme.isEink) {
            EinkMonochromeColors.PureBlack
        } else {
            tokens.border.copy(alpha = 0.65f)
        }
        AutoFitReadOnlyTerminalView(
            emulator = liveEmulator,
            palette = state.effectivePalette,
            config = ReadOnlyTerminalConfig(
                typeface = monoTypeface,
                showCursor = false,
                minFrameIntervalMs = resolveHerdrLiveFrameIntervalMs(visualTheme.isEink),
                enablePinchZoomAndPan = false,
                zoomResetLabel = state.strings.zoomResetLabel
            ),
            onTap = {
                callbacks.onMarkInteraction()
                callbacks.onExpandModal()
            },
            modifier = modifier
                .clip(liveShape)
                .border(0.6.dp, borderColor, liveShape)
        )
        return
    }

    HerdrCompactLinesList(
        lines = snapshot.compactLines,
        compactSpacing = state.compactHeight,
        modifier = modifier
    )
}

@Composable
fun ExpandedHerdrBoardModal(
    boardState: HerdrBoardState,
    activeSession: ShellSession?,
    callbacks: HerdrBoardModalCallbacks,
    strings: HerdrBoardStrings = LocalAppStrings.current.overlays.toHerdrBoardStrings()
) {
    DisposableEffect(boardState) {
        boardState.visibleInstanceCount += 1
        onDispose {
            boardState.visibleInstanceCount = (boardState.visibleInstanceCount - 1).coerceAtLeast(0)
        }
    }

    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val tokens = themeSurfaceTokens(visualTheme)
    val sessionId = activeSession?.id
    val connectionState = activeSession?.state?.collectAsState()?.value ?: ConnectionState.DISCONNECTED
    val snapshot = boardState.snapshotFor(sessionId)
    val error = boardState.errorFor(sessionId)
    val isRefreshing = sessionId != null && boardState.refreshingSessionId == sessionId
    val hasLiveFrame by boardState.liveStreamHasFrameFlow.collectAsState()
    val liveEmulator = boardState.liveEmulatorFor(sessionId, snapshot?.targetAddress)
    val shouldShowLive = shouldRenderHerdrLiveTerminal(
        viewMode = boardState.viewMode,
        streamStatus = boardState.liveStreamStatus,
        hasFrame = hasLiveFrame,
        emulator = liveEmulator
    )
    val effectivePalette = resolveEffectiveHerdrBoardPalette(visualTheme, boardState.terminalPaletteSpec)
    val modeToggleLabel = if (boardState.viewMode == HerdrBoardViewMode.LIVE_TERMINAL) {
        "📺 ${strings.modeLiveLabel}"
    } else {
        "📝 ${strings.modeSummaryLabel}"
    }

    Dialog(
        onDismissRequest = callbacks.onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.90f),
            shape = RoundedCornerShape(14.dp),
            color = Color.Transparent,
            shadowElevation = if (visualTheme.isEink) 0.dp else 20.dp
        ) {
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .liquidGlassPanel(
                        visualTheme = visualTheme,
                        intensity = intensity,
                        cornerRadius = 14.dp,
                        classicFill = if (visualTheme.isEink) EinkMonochromeColors.PureWhite else tokens.panelBg,
                        classicBorder = tokens.border,
                        glassFill = NeonGlassColors.GlassOverlay.copy(alpha = 0.94f),
                        topLeftRim = NeonGlassColors.NeonCyanSoft.copy(alpha = 0.48f + 0.24f * intensity),
                        bottomRightRim = NeonGlassColors.NeonPink.copy(alpha = 0.34f + 0.24f * intensity),
                        topSheenAlpha = 0.12f,
                        ambientAuroraOverlay = !visualTheme.isEink,
                        strokeWidthDp = 1.25.dp
                    )
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HerdrModalHeader(
                    props = HerdrModalHeaderProps(
                        title = snapshot?.let { "${strings.modalTitle} · ${it.targetLabel}" } ?: strings.modalTitle,
                        isRefreshing = isRefreshing,
                        viewMode = boardState.viewMode,
                        modeToggleLabel = modeToggleLabel,
                        closeLabel = strings.closeLabel
                    ),
                    onToggleViewMode = {
                        callbacks.onMarkInteraction()
                        boardState.toggleViewMode()
                    },
                    onRefresh = {
                        callbacks.onMarkInteraction()
                        callbacks.onRefresh()
                    },
                    onDismiss = {
                        callbacks.onMarkInteraction()
                        callbacks.onDismiss()
                    }
                )

                if (snapshot != null && snapshot.terminals.isNotEmpty()) {
                    HerdrTargetSwitcherStrip(
                        terminals = snapshot.terminals,
                        selectedAddress = snapshot.targetAddress,
                        chipHeight = 26.dp,
                        onSelect = { entry ->
                            callbacks.onMarkInteraction()
                            callbacks.onSelectTarget(entry.address, computeHerdrTargetHint(entry))
                            boardState.requestImmediateRefresh()
                        }
                    )
                }

                HerdrModalBodyBox(
                    state = HerdrModalBodyState(
                        snapshot = snapshot,
                        connectionState = connectionState,
                        error = error,
                        strings = strings,
                        shouldShowLiveTerminal = shouldShowLive,
                        liveEmulator = liveEmulator,
                        effectivePalette = effectivePalette
                    ),
                    onRefresh = {
                        callbacks.onMarkInteraction()
                        callbacks.onRefresh()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            }
        }
    }
}

private data class HerdrPanelHeaderProps(
    val dotColor: Color,
    val selectorLabel: String,
    val pickerOpen: Boolean,
    val isRefreshing: Boolean,
    val hasPickerItems: Boolean,
    val viewMode: HerdrBoardViewMode,
    val liveStreaming: Boolean
)

private data class HerdrPanelHeaderColors(
    val chipBg: Color,
    val chipFg: Color,
    val modeTint: Color
)

private fun resolvePanelHeaderColors(
    props: HerdrPanelHeaderProps,
    visualTheme: DeckVisualTheme,
    tokens: DeckSurfaceTokens
): HerdrPanelHeaderColors {
    val isGlass = visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS
    val chipBg = when {
        props.pickerOpen && visualTheme.isEink -> EinkMonochromeColors.PureBlack
        props.pickerOpen -> tokens.selectedBg
        isGlass -> NeonGlassColors.GlassUtilityBase.copy(alpha = 0.72f)
        else -> tokens.keyFn
    }
    val chipFg = when {
        props.pickerOpen && visualTheme.isEink -> EinkMonochromeColors.PureWhite
        props.pickerOpen -> tokens.selectedText
        else -> tokens.textPrimary
    }
    val isLiveMode = props.viewMode == HerdrBoardViewMode.LIVE_TERMINAL
    val modeTint = when {
        isLiveMode && props.liveStreaming -> tokens.successAccent
        isLiveMode -> tokens.primaryAccent
        else -> tokens.textSecondary
    }
    return HerdrPanelHeaderColors(chipBg = chipBg, chipFg = chipFg, modeTint = modeTint)
}

@Composable
private fun HerdrPanelHeader(
    props: HerdrPanelHeaderProps,
    onTogglePicker: () -> Unit,
    onToggleViewMode: () -> Unit,
    onRefresh: () -> Unit,
    onExpand: () -> Unit
) {
    val density = LocalDensity.current
    val visualTheme = LocalDeckVisualTheme.current
    val tokens = themeSurfaceTokens(visualTheme)
    val colors = resolvePanelHeaderColors(props, visualTheme, tokens)
    val isLiveMode = props.viewMode == HerdrBoardViewMode.LIVE_TERMINAL

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(props.dotColor)
        )
        Box(
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier
                .weight(1f)
                .height(19.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(colors.chipBg)
                .border(0.8.dp, tokens.border, RoundedCornerShape(5.dp))
                .clickable(enabled = props.hasPickerItems, onClick = onTogglePicker)
                .padding(horizontal = 5.dp)
        ) {
            Text(
                text = props.selectorLabel,
                color = colors.chipFg,
                fontSize = with(density) { 9.dp.toSp() },
                lineHeight = with(density) { 10.5.dp.toSp() },
                fontWeight = FontWeight.SemiBold,
                fontFamily = LocalCyberMonoFont.current,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        HerdrIconPill(
            label = if (isLiveMode) "📺" else "📝",
            tint = colors.modeTint,
            onClick = onToggleViewMode
        )
        HerdrIconPill(
            label = if (props.isRefreshing) "⏳" else "↻",
            tint = if (props.isRefreshing) tokens.warningAccent else tokens.textSecondary,
            onClick = onRefresh
        )
        HerdrIconPill(
            label = "⛶",
            tint = tokens.textSecondary,
            onClick = onExpand
        )
    }
}

@Composable
private fun HerdrIconPill(label: String, tint: Color, onClick: () -> Unit, height: Dp = 19.dp) {
    val density = LocalDensity.current
    val visualTheme = LocalDeckVisualTheme.current
    val tokens = themeSurfaceTokens(visualTheme)
    val bg = when {
        visualTheme.isEink -> EinkMonochromeColors.PureWhite
        visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS -> NeonGlassColors.GlassUtilityBase.copy(alpha = 0.72f)
        else -> tokens.keyFn
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .height(height)
            .clip(RoundedCornerShape(5.dp))
            .background(bg)
            .border(0.8.dp, tokens.border, RoundedCornerShape(5.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 5.dp)
    ) {
        Text(
            text = label,
            color = if (visualTheme.isEink) EinkMonochromeColors.PureBlack else tint,
            fontSize = with(density) { 9.5.dp.toSp() },
            lineHeight = with(density) { 11.dp.toSp() },
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun HerdrTargetSwitcherStrip(
    terminals: List<HerdrTerminalEntry>,
    selectedAddress: String,
    chipHeight: Dp,
    onSelect: (HerdrTerminalEntry) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (entry in terminals) {
            HerdrTargetChip(
                label = formatHerdrTargetLabel(entry),
                selected = entry.address == selectedAddress,
                chipHeight = chipHeight,
                onClick = { onSelect(entry) }
            )
        }
    }
}

@Composable
private fun HerdrTargetChip(label: String, selected: Boolean, chipHeight: Dp, onClick: () -> Unit) {
    val density = LocalDensity.current
    val visualTheme = LocalDeckVisualTheme.current
    val tokens = themeSurfaceTokens(visualTheme)
    val (bg, fg, borderColor) = resolveTargetChipColors(selected, visualTheme, tokens)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .height(chipHeight)
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .border(if (visualTheme.isEink) 1.dp else 0.8.dp, borderColor, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp)
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = with(density) { (chipHeight * 0.44f).toSp() },
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            softWrap = false
        )
    }
}

private fun resolveTargetChipColors(
    selected: Boolean,
    visualTheme: DeckVisualTheme,
    tokens: DeckSurfaceTokens
): Triple<Color, Color, Color> = when {
    visualTheme.isEink && selected -> Triple(
        EinkMonochromeColors.PureBlack,
        EinkMonochromeColors.PureWhite,
        EinkMonochromeColors.PureBlack
    )
    visualTheme.isEink -> Triple(
        EinkMonochromeColors.PureWhite,
        EinkMonochromeColors.PureBlack,
        EinkMonochromeColors.PureBlack
    )
    visualTheme.isGlass && selected -> Triple(
        NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.90f),
        NeonGlassColors.ActiveCyanInk,
        tokens.border
    )
    visualTheme.isGlass -> Triple(
        NeonGlassColors.GlassUtilityBase.copy(alpha = 0.62f),
        tokens.textSecondary,
        tokens.border
    )
    selected -> Triple(tokens.selectedBg, tokens.selectedText, tokens.border)
    else -> Triple(tokens.keyFn, tokens.textSecondary, tokens.border)
}

@Composable
private fun HerdrCompactLinesList(lines: List<HerdrBoardLine>, compactSpacing: Boolean, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(if (compactSpacing) 1.dp else 2.dp)
    ) {
        for (line in lines) {
            HerdrStyledLineRow(
                line = line,
                fontSizeDp = 8.5f,
                softWrap = true
            )
        }
    }
}

@Composable
private fun HerdrStyledLineRow(line: HerdrBoardLine, fontSizeDp: Float, softWrap: Boolean) {
    val density = LocalDensity.current
    val visualTheme = LocalDeckVisualTheme.current
    val tokens = themeSurfaceTokens(visualTheme)
    val isEink = visualTheme.isEink
    val fontSp = with(density) { fontSizeDp.dp.toSp() }
    val lineHeightSp = with(density) { (fontSizeDp + 2.5f).dp.toSp() }

    if (line.tone == HerdrLineTone.ALERT) {
        HerdrAlertLineRow(
            text = line.text,
            fontSizeDp = fontSizeDp,
            softWrap = softWrap
        )
        return
    }

    val fg = resolveHerdrLineToneColor(line.tone, visualTheme, tokens)
    val weight = when (line.tone) {
        HerdrLineTone.HEADER -> FontWeight.Bold
        HerdrLineTone.ACTIVE -> FontWeight.SemiBold
        else -> FontWeight.Normal
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = line.text,
            color = fg,
            fontSize = fontSp,
            lineHeight = lineHeightSp,
            fontWeight = weight,
            fontFamily = LocalCyberMonoFont.current,
            softWrap = softWrap
        )
        if (line.tone == HerdrLineTone.HEADER) {
            HorizontalDivider(
                thickness = if (isEink) 1.dp else 0.6.dp,
                color = if (isEink) EinkMonochromeColors.PureBlack else tokens.divider,
                modifier = Modifier.padding(top = 1.5.dp)
            )
        }
    }
}

@Composable
private fun HerdrAlertLineRow(text: String, fontSizeDp: Float, softWrap: Boolean) {
    val density = LocalDensity.current
    val visualTheme = LocalDeckVisualTheme.current
    val tokens = themeSurfaceTokens(visualTheme)
    val isEink = visualTheme.isEink
    val alertBg = if (isEink) EinkMonochromeColors.PureWhite else tokens.dangerBg.copy(alpha = 0.72f)
    val alertBorder = if (isEink) EinkMonochromeColors.PureBlack else tokens.dangerAccent
    val alertFg = if (isEink) EinkMonochromeColors.PureBlack else tokens.dangerAccent

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(4.dp))
            .background(alertBg)
            .border(if (isEink) 1.dp else 0.8.dp, alertBorder, RoundedCornerShape(4.dp))
            .padding(horizontal = 4.dp, vertical = 1.5.dp)
    ) {
        Text(
            text = "[!] $text",
            color = alertFg,
            fontSize = with(density) { fontSizeDp.dp.toSp() },
            lineHeight = with(density) { (fontSizeDp + 2.5f).dp.toSp() },
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current,
            softWrap = softWrap
        )
    }
}

private fun resolveHerdrLineToneColor(
    tone: HerdrLineTone,
    visualTheme: DeckVisualTheme,
    tokens: DeckSurfaceTokens
): Color {
    val isEink = visualTheme.isEink
    val isGlass = visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS
    return when (tone) {
        HerdrLineTone.HEADER -> when {
            isEink -> EinkMonochromeColors.PureBlack
            isGlass -> NeonGlassColors.NeonCyan
            else -> tokens.primaryAccent
        }
        HerdrLineTone.ACTIVE -> if (isEink) EinkMonochromeColors.PureBlack else tokens.successAccent
        HerdrLineTone.DONE -> if (isEink) EinkMonochromeColors.SubInk else tokens.infoAccent
        HerdrLineTone.MUTED -> if (isEink) EinkMonochromeColors.SubInk else tokens.textMuted
        HerdrLineTone.NORMAL,
        HerdrLineTone.ALERT -> if (isEink) EinkMonochromeColors.PureBlack else tokens.textPrimary
    }
}

@Composable
private fun HerdrEmptyOrErrorState(
    connectionState: ConnectionState,
    error: HerdrBoardError?,
    strings: HerdrBoardStrings,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val visualTheme = LocalDeckVisualTheme.current
    val tokens = themeSurfaceTokens(visualTheme)
    val mainFg = if (visualTheme.isEink) EinkMonochromeColors.PureBlack else tokens.textPrimary
    val subFg = if (visualTheme.isEink) EinkMonochromeColors.SubInk else tokens.textMuted

    val (headline, hint) = resolveEmptyHeadlineAndHint(connectionState, error, strings)
    Column(
        modifier = modifier.padding(horizontal = 6.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = headline,
            color = mainFg,
            fontSize = with(density) { 9.5.dp.toSp() },
            fontWeight = FontWeight.SemiBold,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (hint != null) {
            Text(
                text = hint,
                color = subFg,
                fontSize = with(density) { 8.dp.toSp() },
                fontFamily = LocalCyberMonoFont.current,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun resolveEmptyHeadlineAndHint(
    connectionState: ConnectionState,
    error: HerdrBoardError?,
    strings: HerdrBoardStrings
): Pair<String, String?> = when {
    error?.kind == HerdrBoardErrorKind.HC_MISSING -> "⚠ ${strings.hcMissingTitle}" to strings.hcMissingHint
    error?.kind == HerdrBoardErrorKind.NO_LIVE_TERMINALS ->
        "○ ${strings.noLiveSessionsTitle}" to strings.noLiveSessionsHint
    error != null -> {
        val prefix = if (connectionState == ConnectionState.CONNECTED) "⚠ " else "○ "
        "$prefix${error.message}" to null
    }
    connectionState == ConnectionState.CONNECTING -> "⏳ ${strings.sshConnecting}" to null
    connectionState != ConnectionState.CONNECTED -> "○ ${strings.sshNotConnected}" to null
    else -> strings.collecting to null
}

@Composable
private fun HerdrRetryCapsule(message: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val visualTheme = LocalDeckVisualTheme.current
    val tokens = themeSurfaceTokens(visualTheme)
    val bg = if (visualTheme.isEink) EinkMonochromeColors.PureWhite else tokens.warningBg
    val border = if (visualTheme.isEink) EinkMonochromeColors.PureBlack else tokens.warningAccent
    val fg = if (visualTheme.isEink) EinkMonochromeColors.PureBlack else tokens.warningAccent

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .border(if (visualTheme.isEink) 1.dp else 0.8.dp, border, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = "⚠ $message",
            color = fg,
            fontSize = with(density) { 8.5.dp.toSp() },
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private data class HerdrModalHeaderProps(
    val title: String,
    val isRefreshing: Boolean,
    val viewMode: HerdrBoardViewMode,
    val modeToggleLabel: String,
    val closeLabel: String
)

@Composable
private fun HerdrModalHeader(
    props: HerdrModalHeaderProps,
    onToggleViewMode: () -> Unit,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit
) {
    val density = LocalDensity.current
    val visualTheme = LocalDeckVisualTheme.current
    val tokens = themeSurfaceTokens(visualTheme)
    val titleColor = when {
        visualTheme.isEink -> EinkMonochromeColors.PureBlack
        visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS -> NeonGlassColors.NeonCyan
        else -> tokens.primaryAccent
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = props.title,
            color = titleColor,
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current,
            fontSize = with(density) { 13.dp.toSp() },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp)
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HerdrIconPill(
                label = props.modeToggleLabel,
                tint = if (props.viewMode == HerdrBoardViewMode.LIVE_TERMINAL) {
                    tokens.primaryAccent
                } else {
                    tokens.textPrimary
                },
                height = 26.dp,
                onClick = onToggleViewMode
            )
            HerdrIconPill(
                label = if (props.isRefreshing) "⏳" else "↻",
                tint = if (props.isRefreshing) tokens.warningAccent else tokens.textPrimary,
                height = 26.dp,
                onClick = onRefresh
            )
            HerdrIconPill(
                label = props.closeLabel,
                tint = tokens.textPrimary,
                height = 26.dp,
                onClick = onDismiss
            )
        }
    }
}

private data class HerdrModalBodyState(
    val snapshot: HerdrBoardSnapshot?,
    val connectionState: ConnectionState,
    val error: HerdrBoardError?,
    val strings: HerdrBoardStrings,
    val shouldShowLiveTerminal: Boolean,
    val liveEmulator: TerminalEmulator?,
    val effectivePalette: TerminalPaletteSpec
)

@Composable
private fun HerdrModalBodyBox(state: HerdrModalBodyState, onRefresh: () -> Unit, modifier: Modifier = Modifier) {
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val tokens = themeSurfaceTokens(visualTheme)
    val fill = when {
        visualTheme.isEink -> EinkMonochromeColors.PureWhite
        visualTheme.isPaperLike -> tokens.keyBase
        else -> CyberColors.VoidBg
    }
    val snapshot = state.snapshot
    val error = state.error

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .liquidGlassPanel(
                visualTheme = visualTheme,
                intensity = intensity,
                cornerRadius = 10.dp,
                classicFill = fill,
                classicBorder = if (visualTheme.isEink) EinkMonochromeColors.PureBlack else tokens.border,
                glassFill = NeonGlassColors.NightDeckTop.copy(alpha = 0.88f),
                topLeftRim = NeonGlassColors.NeonCyanSoft.copy(alpha = 0.48f),
                bottomRightRim = NeonGlassColors.NeonPink.copy(alpha = 0.42f),
                topSheenAlpha = 0.08f,
                strokeWidthDp = 1.dp
            )
            .padding(if (state.shouldShowLiveTerminal) 4.dp else 10.dp)
    ) {
        if (snapshot == null) {
            HerdrEmptyOrErrorState(
                connectionState = state.connectionState,
                error = error,
                strings = state.strings,
                modifier = Modifier.fillMaxSize()
            )
        } else if (state.shouldShowLiveTerminal && state.liveEmulator != null) {
            AutoFitReadOnlyTerminalView(
                emulator = state.liveEmulator,
                palette = state.effectivePalette,
                config = ReadOnlyTerminalConfig(
                    typeface = LocalCyberMonoTypeface.current,
                    showCursor = false,
                    minFrameIntervalMs = resolveHerdrLiveFrameIntervalMs(visualTheme.isEink),
                    enablePinchZoomAndPan = true,
                    zoomResetLabel = state.strings.zoomResetLabel
                ),
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(8.dp))
            )
            if (error != null) {
                HerdrRetryCapsule(
                    message = error.message,
                    onClick = onRefresh,
                    modifier = Modifier.align(Alignment.TopEnd)
                )
            }
        } else {
            val rawLines = remember(snapshot.rawText) {
                snapshot.rawText.lineSequence().toList()
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .horizontalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                for (rawLine in rawLines) {
                    val trimmed = rawLine.trimEnd()
                    if (trimmed.isEmpty()) continue
                    HerdrStyledLineRow(
                        line = HerdrBoardLine(
                            text = trimmed,
                            tone = classifyHerdrLineTone(trimmed)
                        ),
                        fontSizeDp = 11.5f,
                        softWrap = false
                    )
                }
            }
            if (error != null) {
                HerdrRetryCapsule(
                    message = error.message,
                    onClick = onRefresh,
                    modifier = Modifier.align(Alignment.BottomEnd)
                )
            }
        }
    }
}

private fun resolveEffectiveHerdrBoardPalette(
    visualTheme: DeckVisualTheme,
    configured: TerminalPaletteSpec
): TerminalPaletteSpec = if (visualTheme.isEink && !configured.isMonochrome) {
    TerminalPaletteRegistry.EINK_MONOCHROME
} else {
    configured
}

private fun resolveStatusDotColor(
    connectionState: ConnectionState,
    snapshot: HerdrBoardSnapshot?,
    error: HerdrBoardError?,
    hasAlert: Boolean,
    tokens: DeckSurfaceTokens
): Color = when {
    connectionState == ConnectionState.CONNECTING -> tokens.warningAccent
    connectionState != ConnectionState.CONNECTED -> tokens.dangerAccent
    hasAlert -> tokens.dangerAccent
    error != null -> tokens.warningAccent
    snapshot != null -> tokens.successAccent
    else -> tokens.warningAccent
}
