/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import dev.duoshell.app.platform.MonotonicClock
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.settings.IdleProtectionStage
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ssh.DEFAULT_TELEMETRY_HISTORY_SIZE
import dev.duoshell.app.ssh.GpuTelemetry
import dev.duoshell.app.ssh.HostProfile
import dev.duoshell.app.ssh.HostTelemetrySnapshot
import dev.duoshell.app.ssh.HostTelemetryTracker
import dev.duoshell.app.ssh.LOCAL_ANDROID_SESSION_KEY
import dev.duoshell.app.ssh.LOCAL_TELEMETRY_POLL_INTERVAL_MS
import dev.duoshell.app.ssh.ShellSession
import dev.duoshell.app.ssh.TELEMETRY_POLL_INTERVAL_MS
import dev.duoshell.app.ssh.TelemetrySource
import dev.duoshell.app.ssh.formatLoadAverage
import dev.duoshell.app.ssh.formatMemoryGib
import dev.duoshell.app.ssh.formatMemoryRatioCompact
import dev.duoshell.app.ssh.formatTelemetryPercent
import dev.duoshell.app.ssh.formatTelemetryRate
import dev.duoshell.app.ssh.formatTelemetryRateCompact
import dev.duoshell.app.ssh.sampleLocalAndroidTelemetry
import dev.duoshell.app.ssh.sampleSessionTelemetry
import dev.duoshell.app.ui.i18n.AppStrings
import dev.duoshell.app.ui.i18n.AppStringsZhCn
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.DeckSurfaceTokens
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.ParchmentColors
import dev.duoshell.app.ui.theme.isEink
import dev.duoshell.app.ui.theme.isPaperLike
import dev.duoshell.app.ui.theme.isParchment
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import java.util.Locale
import java.util.concurrent.TimeoutException
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull

internal enum class TelemetryLayoutMode {
    ULTRA_COMPACT,
    COMPACT,
    STANDARD
}

internal fun resolveTelemetryLayoutMode(maxHeightDp: Float): TelemetryLayoutMode {
    if (!maxHeightDp.isFinite() || maxHeightDp < 76f) return TelemetryLayoutMode.ULTRA_COMPACT
    if (maxHeightDp < 136f) return TelemetryLayoutMode.COMPACT
    return TelemetryLayoutMode.STANDARD
}

/**
 * Pure OLED & lifecycle gating predicate: telemetry polling may run ONLY when a telemetry bay
 * slot is visibly mounted on screen, OLED burn-in protection is in [IdleProtectionStage.ACTIVE],
 * and the UI lifecycle is at least [Lifecycle.State.STARTED].
 */
internal fun isTelemetryPollingEnabled(
    isTelemetryVisible: Boolean,
    protectionStage: IdleProtectionStage,
    lifecycleState: Lifecycle.State
): Boolean = isTelemetryVisible &&
    protectionStage == IdleProtectionStage.ACTIVE &&
    lifecycleState.isAtLeast(Lifecycle.State.STARTED)

internal fun computeSparklinePoints(
    values: List<Float>,
    widthPx: Float,
    heightPx: Float,
    minCeiling: Float = 1f,
    fixedMax: Float? = null,
    maxSlots: Int = DEFAULT_TELEMETRY_HISTORY_SIZE
): List<Offset> {
    if (values.isEmpty() || widthPx <= 0f || heightPx <= 0f) return emptyList()
    val safeSlots = maxSlots.coerceAtLeast(2)
    val clipped = if (values.size > safeSlots) values.takeLast(safeSlots) else values
    val clean = clipped.map { if (it.isFinite() && it >= 0f) it else 0f }
    val ceiling = fixedMax?.takeIf { it.isFinite() && it > 0f }
        ?: maxOf(clean.maxOrNull() ?: 0f, minCeiling.coerceAtLeast(0.001f))

    val usableHeight = heightPx * 0.84f
    val bottomBaseline = heightPx * 0.92f
    val startSlot = safeSlots - clean.size
    return clean.mapIndexed { idx, value ->
        val slot = startSlot + idx
        val x = (slot.toFloat() / (safeSlots - 1).toFloat()) * widthPx
        val norm = (value / ceiling).coerceIn(0f, 1f)
        val y = bottomBaseline - norm * usableHeight
        Offset(x, y)
    }
}

internal fun formatTelemetryErrorMessage(
    error: Throwable,
    connectionState: ConnectionState?,
    strings: AppStrings = AppStringsZhCn
): String = when {
    error is TimeoutException -> strings.overlays.telemetryTimeout
    connectionState == ConnectionState.CONNECTING -> strings.overlays.telemetryConnectingSsh
    connectionState == ConnectionState.DISCONNECTED || connectionState == ConnectionState.ERROR ->
        strings.overlays.telemetryDisconnected
    else -> error.message?.trim()?.take(28)?.ifBlank { strings.overlays.telemetrySampleFailed }
        ?: strings.overlays.telemetrySampleFailed
}

enum class TelemetryTargetMode {
    REMOTE,
    LOCAL_ANDROID
}

internal data class TelemetryActiveTarget(
    val mode: TelemetryTargetMode,
    val sessionKey: String,
    val pollIntervalMs: Long,
    val showTargetToggle: Boolean
)

internal fun resolveTelemetryActiveTarget(
    activeSessionId: String?,
    sessionState: ConnectionState?,
    requestedMode: TelemetryTargetMode
): TelemetryActiveTarget {
    val isLocalSandbox = sessionState == ConnectionState.SANDBOX
    val effectiveMode = if (isLocalSandbox || requestedMode == TelemetryTargetMode.LOCAL_ANDROID) {
        TelemetryTargetMode.LOCAL_ANDROID
    } else {
        TelemetryTargetMode.REMOTE
    }
    val sessionKey = if (effectiveMode == TelemetryTargetMode.LOCAL_ANDROID) {
        LOCAL_ANDROID_SESSION_KEY
    } else {
        activeSessionId.orEmpty()
    }
    val intervalMs = if (effectiveMode == TelemetryTargetMode.LOCAL_ANDROID) {
        LOCAL_TELEMETRY_POLL_INTERVAL_MS
    } else {
        TELEMETRY_POLL_INTERVAL_MS
    }
    val showToggle = activeSessionId != null && !isLocalSandbox
    return TelemetryActiveTarget(
        mode = effectiveMode,
        sessionKey = sessionKey,
        pollIntervalMs = intervalMs,
        showTargetToggle = showToggle
    )
}

@Stable
class HostTelemetryState {
    val tracker = HostTelemetryTracker()

    var targetMode by mutableStateOf(TelemetryTargetMode.REMOTE)
    var snapshots by mutableStateOf<Map<String, HostTelemetrySnapshot>>(emptyMap())
        internal set
    var errorsBySession by mutableStateOf<Map<String, String>>(emptyMap())
        internal set
    var refreshingSessionId by mutableStateOf<String?>(null)
        internal set
    var visibleInstanceCount by mutableIntStateOf(0)
        internal set

    private val refreshChannel = Channel<Unit>(Channel.CONFLATED)

    fun snapshotFor(sessionId: String?): HostTelemetrySnapshot? = if (sessionId == null) null else snapshots[sessionId]

    fun errorFor(sessionId: String?): String? = if (sessionId == null) null else errorsBySession[sessionId]

    fun requestImmediateRefresh() {
        refreshChannel.trySend(Unit)
    }

    internal fun drainPendingRefresh() {
        while (refreshChannel.tryReceive().isSuccess) {
            // Drain any stale queued wake signal before starting a fresh polling loop
        }
    }

    internal suspend fun awaitNextRefreshTrigger(intervalMs: Long = TELEMETRY_POLL_INTERVAL_MS) {
        withTimeoutOrNull(intervalMs) {
            refreshChannel.receive()
        }
    }

    internal fun publishSuccess(sessionId: String, snapshot: HostTelemetrySnapshot) {
        snapshots = snapshots + (sessionId to snapshot)
        if (errorsBySession.containsKey(sessionId)) {
            errorsBySession = errorsBySession - sessionId
        }
    }

    internal fun publishError(sessionId: String, message: String, clearMismatchedSandboxSnapshot: Boolean = false) {
        if (clearMismatchedSandboxSnapshot) {
            val existing = snapshots[sessionId]
            if (existing?.source == TelemetrySource.LOCAL_SANDBOX) {
                snapshots = snapshots - sessionId
            }
        }
        errorsBySession = errorsBySession + (sessionId to message)
    }

    internal fun pruneClosedSessions(activeSessionIds: Set<String>) {
        val retainedIds = activeSessionIds + LOCAL_ANDROID_SESSION_KEY
        tracker.pruneSessions(retainedIds)
        if (snapshots.keys.any { it !in retainedIds }) {
            snapshots = snapshots.filterKeys { it in retainedIds }
        }
        if (errorsBySession.keys.any { it !in retainedIds }) {
            errorsBySession = errorsBySession.filterKeys { it in retainedIds }
        }
    }
}

private data class TelemetryPollingConfig(
    val telemetryState: HostTelemetryState,
    val sessionId: String,
    val sessionState: ConnectionState?,
    val pollIntervalMs: Long,
    val strings: AppStrings
)

internal suspend fun runTelemetryPollingLoop(
    telemetryState: HostTelemetryState,
    sessionId: String,
    sessionState: ConnectionState?,
    sampleTelemetry: suspend () -> Result<HostTelemetrySnapshot>,
    pollIntervalMs: Long = TELEMETRY_POLL_INTERVAL_MS
) {
    runTelemetryPollingLoopWithStrings(
        config = TelemetryPollingConfig(
            telemetryState = telemetryState,
            sessionId = sessionId,
            sessionState = sessionState,
            pollIntervalMs = pollIntervalMs,
            strings = AppStringsZhCn
        ),
        sampleTelemetry = sampleTelemetry
    )
}

private suspend fun runTelemetryPollingLoopWithStrings(
    config: TelemetryPollingConfig,
    sampleTelemetry: suspend () -> Result<HostTelemetrySnapshot>
) {
    config.telemetryState.drainPendingRefresh()
    try {
        while (coroutineContext.isActive) {
            runSingleTelemetrySample(
                config = config,
                sampleTelemetry = sampleTelemetry
            )
            config.telemetryState.awaitNextRefreshTrigger(config.pollIntervalMs)
        }
    } finally {
        if (config.telemetryState.refreshingSessionId == config.sessionId) {
            config.telemetryState.refreshingSessionId = null
        }
    }
}

private suspend fun runSingleTelemetrySample(
    config: TelemetryPollingConfig,
    sampleTelemetry: suspend () -> Result<HostTelemetrySnapshot>
) {
    config.telemetryState.refreshingSessionId = config.sessionId
    val result = try {
        sampleTelemetry()
    } finally {
        if (config.telemetryState.refreshingSessionId == config.sessionId) {
            config.telemetryState.refreshingSessionId = null
        }
    }
    coroutineContext.ensureActive()
    result.onSuccess { snapshot ->
        config.telemetryState.publishSuccess(config.sessionId, snapshot)
    }.onFailure { err ->
        if (err is CancellationException) throw err
        config.telemetryState.publishError(
            sessionId = config.sessionId,
            message = formatTelemetryErrorMessage(err, config.sessionState, config.strings),
            clearMismatchedSandboxSnapshot = false
        )
    }
}

@Composable
fun TelemetryPollingEffect(
    telemetryState: HostTelemetryState,
    activeSession: ShellSession?,
    activeSessionIds: Set<String>,
    isTelemetrySlotVisible: Boolean,
    protectionStage: IdleProtectionStage
) {
    val strings = LocalAppStrings.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateAsState()

    LaunchedEffect(activeSessionIds) {
        telemetryState.pruneClosedSessions(activeSessionIds)
    }

    DisposableEffect(telemetryState) {
        onDispose {
            telemetryState.refreshingSessionId = null
        }
    }

    val sessionId = activeSession?.id
    val sessionState = if (activeSession != null) {
        activeSession.state.collectAsState().value
    } else {
        null
    }

    val shouldPoll = isTelemetryPollingEnabled(
        isTelemetryVisible = isTelemetrySlotVisible && telemetryState.visibleInstanceCount > 0,
        protectionStage = protectionStage,
        lifecycleState = lifecycleState
    )
    val activeTarget = resolveTelemetryActiveTarget(
        activeSessionId = sessionId,
        sessionState = sessionState,
        requestedMode = telemetryState.targetMode
    )
    val effectSessionState = if (activeTarget.mode == TelemetryTargetMode.LOCAL_ANDROID) {
        ConnectionState.SANDBOX
    } else {
        sessionState
    }

    LaunchedEffect(shouldPoll, activeTarget.mode, activeTarget.sessionKey, effectSessionState, strings) {
        if (!shouldPoll) {
            telemetryState.refreshingSessionId = null
            return@LaunchedEffect
        }
        if (activeTarget.mode == TelemetryTargetMode.LOCAL_ANDROID) {
            runTelemetryPollingLoopWithStrings(
                config = TelemetryPollingConfig(
                    telemetryState = telemetryState,
                    sessionId = LOCAL_ANDROID_SESSION_KEY,
                    sessionState = ConnectionState.SANDBOX,
                    pollIntervalMs = LOCAL_TELEMETRY_POLL_INTERVAL_MS,
                    strings = strings
                ),
                sampleTelemetry = {
                    sampleLocalAndroidTelemetry(
                        context = context,
                        tracker = telemetryState.tracker,
                        monotonicNowMs = MonotonicClock.nowMs()
                    )
                }
            )
            return@LaunchedEffect
        }
        if (activeSession == null) {
            telemetryState.refreshingSessionId = null
            return@LaunchedEffect
        }
        if (sessionState != ConnectionState.CONNECTED) {
            telemetryState.refreshingSessionId = null
            val msg = if (sessionState == ConnectionState.CONNECTING) {
                strings.overlays.telemetryConnectingSsh
            } else {
                strings.overlays.telemetryNotConnected
            }
            telemetryState.publishError(
                sessionId = activeSession.id,
                message = msg,
                clearMismatchedSandboxSnapshot = sessionState == ConnectionState.CONNECTING
            )
            return@LaunchedEffect
        }

        runTelemetryPollingLoopWithStrings(
            config = TelemetryPollingConfig(
                telemetryState = telemetryState,
                sessionId = activeSession.id,
                sessionState = sessionState,
                pollIntervalMs = TELEMETRY_POLL_INTERVAL_MS,
                strings = strings
            ),
            sampleTelemetry = {
                sampleSessionTelemetry(
                    context = context,
                    session = activeSession,
                    tracker = telemetryState.tracker,
                    monotonicNowMs = MonotonicClock.nowMs()
                )
            }
        )
    }
}

/**
 * Resolves the HostTelemetryPanel header target title from the live host identity rather than
 * dynamic OSC 0/2 terminal titles or stale telemetry snapshots after profile alias edits.
 */
internal fun resolveTelemetryPanelTargetTitle(
    connectionState: ConnectionState,
    activeProfile: HostProfile?,
    sessionTitle: String,
    snapshotHostLabel: String?,
    localLabel: String = "LOCAL"
): String {
    if (connectionState == ConnectionState.SANDBOX) return localLabel
    return activeProfile?.displayTitle?.takeIf { it.isNotBlank() }
        ?: sessionTitle.takeIf { it.isNotBlank() }
        ?: snapshotHostLabel?.takeIf { it.isNotBlank() }
        ?: "SSH"
}

@Composable
private fun rememberTelemetrySessionIdentity(activeSession: ShellSession?): Pair<HostProfile?, String> {
    val strings = LocalAppStrings.current
    if (activeSession == null) return null to strings.deck.sessionLocalFallback
    val activeProfile by activeSession.hostProfileState.collectAsState()
    val sessionTitle by activeSession.titleState.collectAsState()
    return activeProfile to sessionTitle
}

private data class TelemetryBodyColors(
    val cpuAccent: Color,
    val netAccent: Color,
    val gpuAccent: Color,
    val inkPrimary: Color,
    val inkSub: Color,
    val trackColor: Color
)

private data class TelemetryHeaderModel(
    val dotColor: Color,
    val title: String,
    val isRefreshing: Boolean,
    val inkPrimary: Color,
    val inkSub: Color,
    val isGlass: Boolean,
    val showTargetToggle: Boolean,
    val targetMode: TelemetryTargetMode
)

private data class TelemetryTogglePillStyle(
    val isGlass: Boolean,
    val btnBg: Color,
    val btnBorder: Color,
    val inkSub: Color
)

@Composable
fun HostTelemetryPanel(
    telemetryState: HostTelemetryState,
    activeSession: ShellSession?,
    onRefresh: () -> Unit,
    onMarkInteraction: () -> Unit,
    modifier: Modifier = Modifier
) {
    DisposableEffect(telemetryState) {
        telemetryState.visibleInstanceCount += 1
        onDispose {
            telemetryState.visibleInstanceCount = (telemetryState.visibleInstanceCount - 1).coerceAtLeast(0)
        }
    }

    val strings = LocalAppStrings.current
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val isGlass = visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS
    val tokens = themeSurfaceTokens(visualTheme)
    val density = LocalDensity.current

    val sessionId = activeSession?.id
    val (activeProfile, sessionTitle) = rememberTelemetrySessionIdentity(activeSession)
    val connectionState = if (activeSession != null) {
        activeSession.state.collectAsState().value
    } else {
        ConnectionState.DISCONNECTED
    }

    val activeTarget = resolveTelemetryActiveTarget(
        activeSessionId = sessionId,
        sessionState = if (activeSession != null) connectionState else null,
        requestedMode = telemetryState.targetMode
    )
    val displayKey = activeTarget.sessionKey.ifEmpty { null }
    val snapshot = telemetryState.snapshotFor(displayKey)
    val error = telemetryState.errorFor(displayKey)
    val isRefreshing = displayKey != null && telemetryState.refreshingSessionId == displayKey
    val effectiveConnState = if (activeTarget.mode == TelemetryTargetMode.LOCAL_ANDROID) {
        ConnectionState.SANDBOX
    } else {
        connectionState
    }

    val colors = TelemetryBodyColors(
        cpuAccent = if (isGlass) NeonGlassColors.NeonCyan else tokens.primaryAccent,
        netAccent = if (isGlass) NeonGlassColors.NeonPink else tokens.infoAccent,
        gpuAccent = if (isGlass) NeonGlassColors.NeonViolet else tokens.warningAccent,
        inkPrimary = tokens.textPrimary,
        inkSub = if (visualTheme.isPaperLike) tokens.textSecondary else tokens.textMuted,
        trackColor = when {
            isGlass -> NeonGlassColors.GlassUtilityBase.copy(alpha = 0.72f)
            visualTheme.isEink -> EinkMonochromeColors.KeyFn
            visualTheme.isParchment -> ParchmentColors.KeyFn
            else -> CyberColors.CardBg
        }
    )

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
        val layoutMode = resolveTelemetryLayoutMode(maxHeight.value)
        val narrowWidth = maxWidth < 192.dp
        val tightStandard = maxHeight < 164.dp
        val statusDotColor = resolveTelemetryStatusDotColor(
            effectiveConnState = effectiveConnState,
            error = error,
            snapshot = snapshot,
            tokens = tokens
        )
        val targetTitle = resolveTelemetryPanelTargetTitle(
            connectionState = effectiveConnState,
            activeProfile = activeProfile,
            sessionTitle = sessionTitle,
            snapshotHostLabel = snapshot?.hostLabel,
            localLabel = strings.overlays.telemetryLocalTitle
        )
        val loadStr = formatLoadAverage(
            snapshot?.loadAverage,
            includeAll = !narrowWidth && layoutMode == TelemetryLayoutMode.STANDARD
        )
        val headerTitle = if (snapshot?.loadAverage != null) "$targetTitle · L $loadStr" else targetTitle

        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(
                    if (tightStandard || layoutMode != TelemetryLayoutMode.STANDARD) 2.dp else 4.dp
                )
            ) {
                TelemetryHeaderRow(
                    model = TelemetryHeaderModel(
                        dotColor = statusDotColor,
                        title = headerTitle,
                        isRefreshing = isRefreshing,
                        inkPrimary = colors.inkPrimary,
                        inkSub = colors.inkSub,
                        isGlass = isGlass,
                        showTargetToggle = activeTarget.showTargetToggle,
                        targetMode = activeTarget.mode
                    ),
                    onClickRefresh = {
                        onMarkInteraction()
                        onRefresh()
                    },
                    onSelectTargetMode = { nextMode ->
                        onMarkInteraction()
                        telemetryState.targetMode = nextMode
                    }
                )

                if (snapshot == null) {
                    TelemetryEmptyPlaceholder(
                        effectiveConnState = effectiveConnState,
                        error = error,
                        inkSub = colors.inkSub,
                        fontSizeSp = with(density) { 9.5.dp.toSp() },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    )
                } else {
                    when (layoutMode) {
                        TelemetryLayoutMode.ULTRA_COMPACT -> {
                            TelemetryUltraCompactBody(snapshot = snapshot, colors = colors)
                        }
                        TelemetryLayoutMode.COMPACT -> {
                            TelemetryCompactBody(snapshot = snapshot, narrowWidth = narrowWidth, colors = colors)
                        }
                        TelemetryLayoutMode.STANDARD -> {
                            TelemetryStandardBody(
                                snapshot = snapshot,
                                narrowWidth = narrowWidth,
                                tightStandard = tightStandard,
                                colors = colors,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                            )
                        }
                    }
                }
            }

            if (snapshot != null && error != null && layoutMode != TelemetryLayoutMode.ULTRA_COMPACT) {
                TelemetryErrorCapsule(
                    message = error,
                    isGlass = isGlass,
                    onClick = {
                        onMarkInteraction()
                        onRefresh()
                    },
                    modifier = Modifier.align(Alignment.BottomEnd)
                )
            }
        }
    }
}

private fun resolveTelemetryStatusDotColor(
    effectiveConnState: ConnectionState,
    error: String?,
    snapshot: HostTelemetrySnapshot?,
    tokens: DeckSurfaceTokens
): Color = when {
    effectiveConnState == ConnectionState.CONNECTING -> tokens.warningAccent
    effectiveConnState == ConnectionState.DISCONNECTED || effectiveConnState == ConnectionState.ERROR ->
        tokens.dangerAccent
    error != null -> tokens.warningAccent
    snapshot != null && snapshot.source == TelemetrySource.LOCAL_SANDBOX -> tokens.infoAccent
    snapshot != null -> tokens.successAccent
    else -> tokens.warningAccent
}

@Composable
private fun TelemetryEmptyPlaceholder(
    effectiveConnState: ConnectionState,
    error: String?,
    inkSub: Color,
    fontSizeSp: androidx.compose.ui.unit.TextUnit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        val placeholder = when {
            error != null -> if (effectiveConnState == ConnectionState.CONNECTED) "⚠ $error" else "○ $error"
            effectiveConnState == ConnectionState.CONNECTING -> "⏳ ${strings.overlays.telemetryConnectingSsh}"
            else -> strings.overlays.telemetryCollecting
        }
        Text(
            text = placeholder,
            color = inkSub,
            fontSize = fontSizeSp,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TelemetryHeaderRow(
    model: TelemetryHeaderModel,
    onClickRefresh: () -> Unit,
    onSelectTargetMode: (TelemetryTargetMode) -> Unit
) {
    val density = LocalDensity.current
    val visualTheme = LocalDeckVisualTheme.current
    val tokens = themeSurfaceTokens(visualTheme)
    val btnBg = if (model.isGlass) {
        NeonGlassColors.GlassUtilityBase.copy(alpha = 0.72f)
    } else {
        tokens.keyFn
    }
    val btnBorder = if (model.isGlass) {
        NeonGlassColors.NeonCyanSoft.copy(alpha = 0.35f)
    } else {
        tokens.border
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(model.dotColor)
        )
        Text(
            text = model.title,
            color = model.inkPrimary,
            fontSize = with(density) { 9.5.dp.toSp() },
            lineHeight = with(density) { 11.dp.toSp() },
            fontWeight = FontWeight.SemiBold,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (model.showTargetToggle) {
            TelemetryTargetTogglePill(
                selectedMode = model.targetMode,
                style = TelemetryTogglePillStyle(
                    isGlass = model.isGlass,
                    btnBg = btnBg,
                    btnBorder = btnBorder,
                    inkSub = model.inkSub
                ),
                onSelectMode = onSelectTargetMode
            )
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .height(18.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(btnBg)
                .border(0.7.dp, btnBorder, RoundedCornerShape(5.dp))
                .clickable(onClick = onClickRefresh)
                .padding(horizontal = 5.dp)
        ) {
            Text(
                text = if (model.isRefreshing) "⏳" else "↻",
                color = if (model.isRefreshing) tokens.warningAccent else model.inkSub,
                fontSize = with(density) { 9.5.dp.toSp() },
                lineHeight = with(density) { 11.dp.toSp() },
                fontFamily = LocalCyberMonoFont.current,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun TelemetryTargetTogglePill(
    selectedMode: TelemetryTargetMode,
    style: TelemetryTogglePillStyle,
    onSelectMode: (TelemetryTargetMode) -> Unit
) {
    val strings = LocalAppStrings.current
    val density = LocalDensity.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val activeBg = if (style.isGlass) {
        NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.85f)
    } else {
        tokens.selectedBg
    }
    val activeFg = if (style.isGlass) {
        NeonGlassColors.ActiveCyanInk
    } else {
        tokens.selectedText
    }
    Row(
        modifier = Modifier
            .height(18.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(style.btnBg)
            .border(0.7.dp, style.btnBorder, RoundedCornerShape(5.dp)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val options = listOf(
            TelemetryTargetMode.REMOTE to strings.overlays.telemetryTargetRemote,
            TelemetryTargetMode.LOCAL_ANDROID to strings.overlays.telemetryTargetLocal
        )
        for ((mode, label) in options) {
            val active = selectedMode == mode
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxHeight()
                    .background(if (active) activeBg else Color.Transparent)
                    .clickable { onSelectMode(mode) }
                    .padding(horizontal = 4.dp)
            ) {
                Text(
                    text = label,
                    color = if (active) activeFg else style.inkSub,
                    fontSize = with(density) { 8.5.dp.toSp() },
                    lineHeight = with(density) { 10.dp.toSp() },
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    fontFamily = LocalCyberMonoFont.current,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

internal fun resolveStandardCpuTemperatureLabel(cpuTemperatureC: Float?): String? =
    cpuTemperatureC?.let { "${it.roundToInt()}°C" }

private fun resolveBatterySegment(batteryPercent: Int?, fallbackTempC: Float?): String? = when {
    batteryPercent != null && fallbackTempC != null ->
        "🔋$batteryPercent% ${fallbackTempC.roundToInt()}°C"
    batteryPercent != null ->
        "🔋$batteryPercent%"
    fallbackTempC != null ->
        "BAT ${fallbackTempC.roundToInt()}°C"
    else -> null
}

internal fun resolveCompactTrailingBatteryAndDiskLabel(snapshot: HostTelemetrySnapshot): String {
    val diskPct = formatTelemetryPercent(snapshot.disk?.usedPercent)
    val fallbackTemp = if (snapshot.cpuTemperatureC == null) snapshot.batteryTemperatureC else null
    val batterySegment = resolveBatterySegment(snapshot.batteryPercent, fallbackTemp)
    return if (batterySegment != null) "$batterySegment · DSK $diskPct" else "DSK $diskPct"
}

internal data class UltraCompactDisplayModel(
    val leadText: String,
    val showBatteryLead: Boolean,
    val leadTempText: String?,
    val leadTempC: Float?,
    val summaryText: String
)

internal fun resolveUltraCompactDisplayModel(snapshot: HostTelemetrySnapshot): UltraCompactDisplayModel {
    val memStr = snapshot.memory?.let { formatTelemetryPercent(it.usedPercent) } ?: "—"
    val rxStr = formatTelemetryRateCompact(snapshot.rxBytesPerSec)
    val txStr = formatTelemetryRateCompact(snapshot.txBytesPerSec)
    val gpuSuffix = snapshot.gpus.firstOrNull()?.utilizationPercent?.let {
        " GPU ${formatTelemetryPercent(it)}"
    }.orEmpty()
    val showBatteryLead = snapshot.source == TelemetrySource.LOCAL_SANDBOX &&
        snapshot.cpuPercent == null &&
        snapshot.batteryPercent != null
    val leadText: String
    val leadTempText: String?
    val leadTempC: Float?
    val prefix: String
    if (showBatteryLead) {
        leadText = "🔋${snapshot.batteryPercent}%"
        if (snapshot.cpuTemperatureC == null && snapshot.batteryTemperatureC != null) {
            leadTempC = snapshot.batteryTemperatureC
            leadTempText = "🌡${snapshot.batteryTemperatureC.roundToInt()}°C"
            prefix = ""
        } else {
            leadTempC = null
            leadTempText = null
            prefix = snapshot.cpuTemperatureC?.let { "CPU ${it.roundToInt()}°C · " }.orEmpty()
        }
    } else {
        leadText = "CPU ${formatTelemetryPercent(snapshot.cpuPercent)}"
        leadTempC = snapshot.cpuTemperatureC
        leadTempText = resolveStandardCpuTemperatureLabel(snapshot.cpuTemperatureC)
        val fallbackTemp = if (snapshot.cpuTemperatureC == null) snapshot.batteryTemperatureC else null
        prefix = resolveBatterySegment(snapshot.batteryPercent, fallbackTemp)?.let { "$it · " }.orEmpty()
    }
    return UltraCompactDisplayModel(
        leadText = leadText,
        showBatteryLead = showBatteryLead,
        leadTempText = leadTempText,
        leadTempC = leadTempC,
        summaryText = "${prefix}RAM $memStr · ↓$rxStr ↑$txStr$gpuSuffix"
    )
}

@Composable
private fun TelemetryUltraCompactBody(snapshot: HostTelemetrySnapshot, colors: TelemetryBodyColors) {
    val density = LocalDensity.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val model = resolveUltraCompactDisplayModel(snapshot)
    val leadColor = if (model.showBatteryLead) {
        resolveBatteryColor(snapshot.batteryPercent, colors.cpuAccent, tokens)
    } else {
        colors.cpuAccent
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = model.leadText,
            color = leadColor,
            fontSize = with(density) { 9.dp.toSp() },
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            softWrap = false
        )
        if (model.leadTempText != null && model.leadTempC != null) {
            Text(
                text = model.leadTempText,
                color = resolveTemperatureColor(model.leadTempC, colors.cpuAccent, tokens),
                fontSize = with(density) { 8.5.dp.toSp() },
                fontWeight = FontWeight.SemiBold,
                fontFamily = LocalCyberMonoFont.current,
                maxLines = 1,
                softWrap = false
            )
        }
        Text(
            text = model.summaryText,
            color = if (snapshot.gpus.isNotEmpty()) colors.inkPrimary else colors.inkSub,
            fontSize = with(density) { 8.5.dp.toSp() },
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

private fun formatTelemetryRateForWidth(bytesPerSec: Double?, narrowWidth: Boolean): String =
    if (narrowWidth) formatTelemetryRateCompact(bytesPerSec) else formatTelemetryRate(bytesPerSec)

@Composable
private fun TelemetryCompactBody(snapshot: HostTelemetrySnapshot, narrowWidth: Boolean, colors: TelemetryBodyColors) {
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val density = LocalDensity.current
    val cpuStr = formatTelemetryPercent(snapshot.cpuPercent)
    val cpuTempLabel = resolveStandardCpuTemperatureLabel(snapshot.cpuTemperatureC)
    val cpuTempC = snapshot.cpuTemperatureC

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        // Row 1: CPU + CPU Temp (never battery fallback) + inline sparkline
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "CPU $cpuStr",
                color = colors.cpuAccent,
                fontSize = with(density) { 9.dp.toSp() },
                fontWeight = FontWeight.Bold,
                fontFamily = LocalCyberMonoFont.current,
                maxLines = 1,
                softWrap = false
            )
            if (cpuTempLabel != null && cpuTempC != null) {
                Text(
                    text = cpuTempLabel,
                    color = resolveTemperatureColor(cpuTempC, colors.cpuAccent, tokens),
                    fontSize = with(density) { 8.5.dp.toSp() },
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = LocalCyberMonoFont.current,
                    maxLines = 1,
                    softWrap = false
                )
            }
            TelemetrySparkline(
                values = snapshot.cpuHistory,
                strokeColor = colors.cpuAccent,
                trackColor = colors.trackColor,
                fixedMax = 100f,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
        }

        // Row 2: MEM progress bar
        val mem = snapshot.memory
        val memLabel = formatUsageRatioLabel(mem?.usedBytes, mem?.totalBytes, mem?.usedPercent, narrowWidth)
        TelemetryProgressRow(
            label = "MEM",
            valueText = memLabel,
            percent = mem?.usedPercent ?: 0f,
            hasData = mem != null,
            accentColor = resolveThresholdColor(mem?.usedPercent, colors.cpuAccent, tokens),
            inkPrimary = colors.inkPrimary,
            inkSub = colors.inkSub,
            trackColor = colors.trackColor,
            barHeight = 3.dp
        )

        // Row 3: NET + GPU or BAT/DSK
        TelemetryCompactFooterRow(snapshot = snapshot, narrowWidth = narrowWidth, colors = colors)
    }
}

@Composable
private fun TelemetryCompactFooterRow(
    snapshot: HostTelemetrySnapshot,
    narrowWidth: Boolean,
    colors: TelemetryBodyColors
) {
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val density = LocalDensity.current
    val rxStr = formatTelemetryRateForWidth(snapshot.rxBytesPerSec, narrowWidth)
    val txStr = formatTelemetryRateForWidth(snapshot.txBytesPerSec, narrowWidth)
    val primaryGpu = snapshot.gpus.firstOrNull()
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = "↓$rxStr ↑$txStr",
            color = colors.netAccent,
            fontSize = with(density) { 8.5.dp.toSp() },
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (primaryGpu != null) {
            Text(
                text = "GPU ${formatTelemetryPercent(primaryGpu.utilizationPercent)}",
                color = colors.gpuAccent,
                fontSize = with(density) { 8.5.dp.toSp() },
                fontWeight = FontWeight.Bold,
                fontFamily = LocalCyberMonoFont.current,
                maxLines = 1,
                softWrap = false
            )
        } else {
            val trailingColor = when {
                snapshot.batteryPercent != null ->
                    resolveBatteryColor(snapshot.batteryPercent, colors.inkPrimary, tokens)
                snapshot.cpuTemperatureC == null && snapshot.batteryTemperatureC != null ->
                    resolveTemperatureColor(snapshot.batteryTemperatureC, colors.inkPrimary, tokens)
                else -> colors.inkSub
            }
            Text(
                text = resolveCompactTrailingBatteryAndDiskLabel(snapshot),
                color = trailingColor,
                fontSize = with(density) { 8.5.dp.toSp() },
                fontFamily = LocalCyberMonoFont.current,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

private fun formatUsageRatioLabel(
    usedBytes: Long?,
    totalBytes: Long?,
    usedPercent: Float?,
    narrowWidth: Boolean
): String {
    if (usedBytes == null || totalBytes == null || usedPercent == null) return "—"
    return if (narrowWidth) {
        "${formatMemoryRatioCompact(usedBytes, totalBytes)} (${formatTelemetryPercent(usedPercent)})"
    } else {
        "${formatMemoryGib(usedBytes)} / ${formatMemoryGib(totalBytes)} (${formatTelemetryPercent(usedPercent)})"
    }
}

@Composable
private fun TelemetryStandardBody(
    snapshot: HostTelemetrySnapshot,
    narrowWidth: Boolean,
    tightStandard: Boolean,
    colors: TelemetryBodyColors,
    modifier: Modifier = Modifier
) {
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val sparkHeight = if (tightStandard) 18.dp else 24.dp
    val barHeight = if (tightStandard) 3.5.dp else 4.5.dp
    val rowGap = if (tightStandard) 2.dp else 4.dp

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(rowGap)
    ) {
        TelemetryStandardCpuRow(
            snapshot = snapshot,
            narrowWidth = narrowWidth,
            sparkHeight = sparkHeight,
            colors = colors
        )
        TelemetryStandardNetRow(
            snapshot = snapshot,
            narrowWidth = narrowWidth,
            sparkHeight = sparkHeight,
            colors = colors
        )

        val mem = snapshot.memory
        TelemetryProgressRow(
            label = "MEM",
            valueText = formatUsageRatioLabel(mem?.usedBytes, mem?.totalBytes, mem?.usedPercent, narrowWidth),
            percent = mem?.usedPercent ?: 0f,
            hasData = mem != null,
            accentColor = resolveThresholdColor(mem?.usedPercent, colors.cpuAccent, tokens),
            inkPrimary = colors.inkPrimary,
            inkSub = colors.inkSub,
            trackColor = colors.trackColor,
            barHeight = barHeight
        )

        val disk = snapshot.disk
        TelemetryProgressRow(
            label = "DSK /",
            valueText = formatUsageRatioLabel(disk?.usedBytes, disk?.totalBytes, disk?.usedPercent, narrowWidth),
            percent = disk?.usedPercent ?: 0f,
            hasData = disk != null,
            accentColor = resolveThresholdColor(disk?.usedPercent, tokens.infoAccent, tokens),
            inkPrimary = colors.inkPrimary,
            inkSub = colors.inkSub,
            trackColor = colors.trackColor,
            barHeight = barHeight
        )

        val primaryGpu = snapshot.gpus.firstOrNull()
        if (primaryGpu != null) {
            TelemetryGpuRow(
                gpus = snapshot.gpus,
                primary = primaryGpu,
                narrowWidth = narrowWidth,
                gpuAccent = colors.gpuAccent,
                inkPrimary = colors.inkPrimary,
                inkSub = colors.inkSub,
                trackColor = colors.trackColor,
                barHeight = barHeight
            )
        } else if (snapshot.batteryPercent != null || snapshot.batteryTemperatureC != null) {
            TelemetryBatteryRow(
                batteryPercent = snapshot.batteryPercent,
                batteryTemperatureC = snapshot.batteryTemperatureC,
                colors = colors,
                barHeight = barHeight
            )
        }
    }
}

@Composable
private fun TelemetryStandardCpuRow(
    snapshot: HostTelemetrySnapshot,
    narrowWidth: Boolean,
    sparkHeight: Dp,
    colors: TelemetryBodyColors
) {
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val density = LocalDensity.current
    val cpuTempLabel = resolveStandardCpuTemperatureLabel(snapshot.cpuTemperatureC)
    val cpuTempC = snapshot.cpuTemperatureC

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(sparkHeight),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Column(
            modifier = Modifier.width(if (narrowWidth) 58.dp else 72.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = "CPU",
                    color = colors.inkSub,
                    fontSize = with(density) { 8.dp.toSp() },
                    lineHeight = with(density) { 9.dp.toSp() },
                    fontFamily = LocalCyberMonoFont.current,
                    maxLines = 1
                )
                if (cpuTempLabel != null && cpuTempC != null) {
                    Text(
                        text = cpuTempLabel,
                        color = resolveTemperatureColor(cpuTempC, colors.cpuAccent, tokens),
                        fontSize = with(density) { 8.dp.toSp() },
                        lineHeight = with(density) { 9.dp.toSp() },
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = LocalCyberMonoFont.current,
                        maxLines = 1
                    )
                }
            }
            Text(
                text = formatTelemetryPercent(snapshot.cpuPercent),
                color = resolveThresholdColor(snapshot.cpuPercent, colors.cpuAccent, tokens),
                fontSize = with(density) { 10.dp.toSp() },
                lineHeight = with(density) { 11.dp.toSp() },
                fontWeight = FontWeight.Bold,
                fontFamily = LocalCyberMonoFont.current,
                maxLines = 1
            )
        }
        TelemetrySparkline(
            values = snapshot.cpuHistory,
            strokeColor = colors.cpuAccent,
            trackColor = colors.trackColor,
            fixedMax = 100f,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        )
    }
}

@Composable
private fun TelemetryStandardNetRow(
    snapshot: HostTelemetrySnapshot,
    narrowWidth: Boolean,
    sparkHeight: Dp,
    colors: TelemetryBodyColors
) {
    val density = LocalDensity.current
    val rxText = if (narrowWidth) {
        formatTelemetryRateCompact(snapshot.rxBytesPerSec)
    } else {
        formatTelemetryRate(snapshot.rxBytesPerSec)
    }
    val txText = if (narrowWidth) {
        formatTelemetryRateCompact(snapshot.txBytesPerSec)
    } else {
        formatTelemetryRate(snapshot.txBytesPerSec)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(sparkHeight),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Column(
            modifier = Modifier.width(if (narrowWidth) 66.dp else 94.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = "↓$rxText",
                color = colors.netAccent,
                fontSize = with(density) { 8.5.dp.toSp() },
                lineHeight = with(density) { 9.5.dp.toSp() },
                fontWeight = FontWeight.SemiBold,
                fontFamily = LocalCyberMonoFont.current,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "↑$txText",
                color = colors.inkSub,
                fontSize = with(density) { 8.5.dp.toSp() },
                lineHeight = with(density) { 9.5.dp.toSp() },
                fontFamily = LocalCyberMonoFont.current,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        TelemetrySparkline(
            values = snapshot.netHistoryBytesPerSec.map { it.toFloat() },
            strokeColor = colors.netAccent,
            trackColor = colors.trackColor,
            minCeiling = 1024f,
            fixedMax = null,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        )
    }
}

@Composable
private fun TelemetryBatteryRow(
    batteryPercent: Int?,
    batteryTemperatureC: Float?,
    colors: TelemetryBodyColors,
    barHeight: Dp
) {
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val label = if (batteryTemperatureC != null) {
        "🔋 BAT · 🌡${batteryTemperatureC.roundToInt()}°C"
    } else {
        "🔋 BAT"
    }
    val accent = when {
        batteryPercent != null -> resolveBatteryColor(batteryPercent, tokens.successAccent, tokens)
        batteryTemperatureC != null -> resolveTemperatureColor(batteryTemperatureC, tokens.successAccent, tokens)
        else -> tokens.successAccent
    }
    TelemetryProgressRow(
        label = label,
        valueText = batteryPercent?.let { "$it%" } ?: "—",
        percent = batteryPercent?.toFloat() ?: 0f,
        hasData = batteryPercent != null,
        accentColor = accent,
        inkPrimary = colors.inkPrimary,
        inkSub = colors.inkSub,
        trackColor = colors.trackColor,
        barHeight = barHeight
    )
}

@Composable
private fun TelemetryGpuRow(
    gpus: List<GpuTelemetry>,
    primary: GpuTelemetry,
    narrowWidth: Boolean,
    gpuAccent: Color,
    inkPrimary: Color,
    inkSub: Color,
    trackColor: Color,
    barHeight: Dp
) {
    val label = buildString {
        append(if (gpus.size > 1) "GPU×${gpus.size}" else "GPU")
        primary.temperatureC?.let { temp ->
            append(" ${temp.roundToInt()}°C")
        }
    }
    val vramText = if (primary.memoryUsedMiB != null && primary.memoryTotalMiB != null) {
        val usedGib = primary.memoryUsedMiB / 1024.0
        val totalGib = primary.memoryTotalMiB / 1024.0
        if (narrowWidth) {
            String.format(Locale.US, "%.1f/%.0fG", usedGib, totalGib)
        } else {
            String.format(Locale.US, "%.1f / %.1f GiB", usedGib, totalGib)
        }
    } else {
        "—"
    }
    val valueText = "${formatTelemetryPercent(primary.utilizationPercent)} · $vramText"
    val barPercent = primary.memoryUsedPercent ?: primary.utilizationPercent ?: 0f
    val hasBar = primary.memoryUsedPercent != null || primary.utilizationPercent != null

    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    TelemetryProgressRow(
        label = label,
        valueText = valueText,
        percent = barPercent,
        hasData = hasBar,
        accentColor = resolveThresholdColor(primary.utilizationPercent ?: barPercent, gpuAccent, tokens),
        inkPrimary = inkPrimary,
        inkSub = inkSub,
        trackColor = trackColor,
        barHeight = barHeight
    )
}

@Composable
private fun TelemetryProgressRow(
    label: String,
    valueText: String,
    percent: Float,
    hasData: Boolean,
    accentColor: Color,
    inkPrimary: Color,
    inkSub: Color,
    trackColor: Color,
    barHeight: Dp
) {
    val density = LocalDensity.current
    val fraction = if (hasData && percent.isFinite()) (percent / 100f).coerceIn(0f, 1f) else 0f
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                color = inkSub,
                fontSize = with(density) { 8.5.dp.toSp() },
                lineHeight = with(density) { 10.dp.toSp() },
                fontWeight = FontWeight.Medium,
                fontFamily = LocalCyberMonoFont.current,
                maxLines = 1,
                softWrap = false
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = valueText,
                color = if (hasData) inkPrimary else inkSub,
                fontSize = with(density) { 8.5.dp.toSp() },
                lineHeight = with(density) { 10.dp.toSp() },
                fontFamily = LocalCyberMonoFont.current,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(barHeight)
                .clip(RoundedCornerShape(999.dp))
                .background(trackColor)
        ) {
            if (fraction > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(999.dp))
                        .background(accentColor)
                )
            }
        }
    }
}

@Composable
private fun TelemetrySparkline(
    values: List<Float>,
    strokeColor: Color,
    trackColor: Color,
    minCeiling: Float = 1f,
    fixedMax: Float? = null,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(trackColor.copy(alpha = 0.55f))
            .padding(horizontal = 3.dp, vertical = 2.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val baselineY = size.height * 0.92f
            drawLine(
                color = strokeColor.copy(alpha = 0.20f),
                start = Offset(0f, baselineY),
                end = Offset(size.width, baselineY),
                strokeWidth = 1f
            )

            val pts = computeSparklinePoints(
                values = values,
                widthPx = size.width,
                heightPx = size.height,
                minCeiling = minCeiling,
                fixedMax = fixedMax
            )
            if (pts.isEmpty()) return@Canvas

            if (pts.size == 1) {
                val p = pts.first()
                drawCircle(color = strokeColor, radius = 2.6f, center = p)
                return@Canvas
            }

            val strokePath = Path().apply {
                moveTo(pts.first().x, pts.first().y)
                for (i in 1 until pts.size) {
                    lineTo(pts[i].x, pts[i].y)
                }
            }
            val fillPath = Path().apply {
                moveTo(pts.first().x, baselineY)
                for (p in pts) {
                    lineTo(p.x, p.y)
                }
                lineTo(pts.last().x, baselineY)
                close()
            }
            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        strokeColor.copy(alpha = 0.30f),
                        strokeColor.copy(alpha = 0.02f)
                    )
                )
            )
            drawPath(
                path = strokePath,
                color = strokeColor,
                style = Stroke(
                    width = 2.0f,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )
            val tail = pts.last()
            drawCircle(color = strokeColor.copy(alpha = 0.36f), radius = 4.2f, center = tail)
            drawCircle(color = strokeColor, radius = 2.2f, center = tail)
        }
    }
}

@Composable
private fun TelemetryErrorCapsule(
    message: String,
    isGlass: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val bg = when {
        isGlass -> NeonGlassColors.GlassOverlay.copy(alpha = 0.88f)
        tokens.isLight -> tokens.warningBg
        else -> CyberColors.DangerRedDim.copy(alpha = 0.90f)
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .border(0.8.dp, tokens.warningAccent.copy(alpha = 0.85f), RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = "⚠ $message",
            color = tokens.warningAccent,
            fontSize = with(density) { 8.5.dp.toSp() },
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun resolveThresholdColor(percent: Float?, normalColor: Color, tokens: DeckSurfaceTokens): Color {
    if (percent == null || !percent.isFinite()) return normalColor
    return when {
        percent >= 88f -> tokens.dangerAccent
        percent >= 72f -> tokens.warningAccent
        else -> normalColor
    }
}

internal fun resolveTemperatureColor(tempC: Float?, normalColor: Color, tokens: DeckSurfaceTokens): Color {
    if (tempC == null || !tempC.isFinite()) return normalColor
    return when {
        tempC >= 85f -> tokens.dangerAccent
        tempC >= 72f -> tokens.warningAccent
        else -> normalColor
    }
}

internal fun resolveBatteryColor(percent: Int?, normalColor: Color, tokens: DeckSurfaceTokens): Color {
    if (percent == null) return normalColor
    return when {
        percent <= 15 -> tokens.dangerAccent
        percent <= 25 -> tokens.warningAccent
        else -> normalColor
    }
}
