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
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.duoshell.app.platform.MonotonicClock
import dev.duoshell.app.settings.IdleProtectionStage
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ssh.HostTelemetrySnapshot
import dev.duoshell.app.ssh.HostTelemetryTracker
import dev.duoshell.app.ssh.LOCAL_ANDROID_SESSION_KEY
import dev.duoshell.app.ssh.LOCAL_TELEMETRY_POLL_INTERVAL_MS
import dev.duoshell.app.ssh.OutOfBandExecSession
import dev.duoshell.app.ssh.TELEMETRY_POLL_INTERVAL_MS
import dev.duoshell.app.ssh.TelemetrySource
import dev.duoshell.app.ssh.sampleRemoteTelemetry
import dev.duoshell.app.ui.i18n.AppStrings
import dev.duoshell.app.ui.i18n.AppStringsZhCn
import dev.duoshell.app.ui.i18n.LocalAppStrings
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Pure OLED & lifecycle gating predicate: telemetry polling may run ONLY when a telemetry bay
 * slot is visibly mounted on screen, OLED burn-in protection is in [IdleProtectionStage.ACTIVE],
 * and the UI host is started/foregrounded.
 */
fun isTelemetryPollingEnabled(
    isTelemetryVisible: Boolean,
    protectionStage: IdleProtectionStage,
    isUiStarted: Boolean
): Boolean = isTelemetryVisible && protectionStage == IdleProtectionStage.ACTIVE && isUiStarted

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

    fun publishSuccess(sessionId: String, snapshot: HostTelemetrySnapshot) {
        snapshots = snapshots + (sessionId to snapshot)
        if (errorsBySession.containsKey(sessionId)) {
            errorsBySession = errorsBySession - sessionId
        }
    }

    fun publishError(sessionId: String, message: String, clearMismatchedSandboxSnapshot: Boolean = false) {
        if (clearMismatchedSandboxSnapshot && snapshots[sessionId]?.source == TelemetrySource.LOCAL_SANDBOX) {
            snapshots = snapshots - sessionId
        }
        errorsBySession = errorsBySession + (sessionId to message)
    }

    fun pruneClosedSessions(activeSessionIds: Set<String>) {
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

@Immutable
data class TelemetryPollingRequest(
    val activeSession: OutOfBandExecSession?,
    val activeSessionIds: Set<String>,
    val isTelemetrySlotVisible: Boolean,
    val protectionStage: IdleProtectionStage,
    val isUiStarted: Boolean,
    val supportsLocalTelemetry: Boolean = false
)

internal data class TelemetryPollingConfig(
    val telemetryState: HostTelemetryState,
    val sessionId: String,
    val sessionState: ConnectionState?,
    val pollIntervalMs: Long,
    val strings: AppStrings
)

suspend fun runTelemetryPollingLoop(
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

internal suspend fun runTelemetryPollingLoopWithStrings(
    config: TelemetryPollingConfig,
    sampleTelemetry: suspend () -> Result<HostTelemetrySnapshot>
) {
    config.telemetryState.drainPendingRefresh()
    try {
        while (coroutineContext.isActive) {
            runSingleTelemetrySample(config, sampleTelemetry)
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
fun SharedTelemetryPollingEffect(
    telemetryState: HostTelemetryState,
    request: TelemetryPollingRequest,
    sampleLocalTelemetry: (suspend () -> Result<HostTelemetrySnapshot>)? = null,
    sampleRemoteOverride: (suspend (OutOfBandExecSession) -> Result<HostTelemetrySnapshot>)? = null
) {
    val strings = LocalAppStrings.current
    LaunchedEffect(request.activeSessionIds) {
        telemetryState.pruneClosedSessions(request.activeSessionIds)
    }
    DisposableEffect(telemetryState) {
        onDispose { telemetryState.refreshingSessionId = null }
    }

    val activeSession = request.activeSession
    val sessionState = activeSession?.state?.collectAsState()?.value
    val shouldPoll = isTelemetryPollingEnabled(
        isTelemetryVisible = request.isTelemetrySlotVisible && telemetryState.visibleInstanceCount > 0,
        protectionStage = request.protectionStage,
        isUiStarted = request.isUiStarted
    )
    val requestedMode = if (request.supportsLocalTelemetry && sampleLocalTelemetry != null) {
        telemetryState.targetMode
    } else {
        TelemetryTargetMode.REMOTE
    }
    val activeTarget = resolveTelemetryActiveTarget(
        activeSessionId = activeSession?.id,
        sessionState = if (request.supportsLocalTelemetry) sessionState else ConnectionState.CONNECTED,
        requestedMode = requestedMode
    )
    val effectiveMode = if (request.supportsLocalTelemetry && sampleLocalTelemetry != null) {
        activeTarget.mode
    } else {
        TelemetryTargetMode.REMOTE
    }
    val effectConnState = if (effectiveMode == TelemetryTargetMode.LOCAL_ANDROID) {
        ConnectionState.SANDBOX
    } else {
        sessionState
    }

    LaunchedEffect(shouldPoll, effectiveMode, activeTarget.sessionKey, effectConnState, strings) {
        if (!shouldPoll) {
            telemetryState.refreshingSessionId = null
            return@LaunchedEffect
        }
        if (effectiveMode == TelemetryTargetMode.LOCAL_ANDROID && sampleLocalTelemetry != null) {
            runTelemetryPollingLoopWithStrings(
                config = TelemetryPollingConfig(
                    telemetryState = telemetryState,
                    sessionId = LOCAL_ANDROID_SESSION_KEY,
                    sessionState = ConnectionState.SANDBOX,
                    pollIntervalMs = LOCAL_TELEMETRY_POLL_INTERVAL_MS,
                    strings = strings
                ),
                sampleTelemetry = sampleLocalTelemetry
            )
            return@LaunchedEffect
        }
        driveRemoteTelemetryEffect(telemetryState, activeSession, sessionState, strings, sampleRemoteOverride)
    }
}

private suspend fun driveRemoteTelemetryEffect(
    telemetryState: HostTelemetryState,
    activeSession: OutOfBandExecSession?,
    sessionState: ConnectionState?,
    strings: AppStrings,
    sampleRemoteOverride: (suspend (OutOfBandExecSession) -> Result<HostTelemetrySnapshot>)?
) {
    if (activeSession == null) {
        telemetryState.refreshingSessionId = null
        return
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
        return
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
            if (sampleRemoteOverride != null) {
                sampleRemoteOverride(activeSession)
            } else {
                sampleRemoteTelemetry(activeSession, telemetryState.tracker, MonotonicClock.nowMs())
            }
        }
    )
}
