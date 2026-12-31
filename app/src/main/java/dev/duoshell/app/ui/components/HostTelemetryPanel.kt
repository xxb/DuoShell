/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import dev.duoshell.app.platform.MonotonicClock
import dev.duoshell.app.settings.IdleProtectionStage
import dev.duoshell.app.ssh.ShellSession
import dev.duoshell.app.ssh.asOutOfBandExecSession
import dev.duoshell.app.ssh.sampleLocalAndroidTelemetry
import dev.duoshell.app.ssh.sampleSessionTelemetry

/**
 * Android lifecycle overload delegating to shared [isTelemetryPollingEnabled].
 */
internal fun isTelemetryPollingEnabled(
    isTelemetryVisible: Boolean,
    protectionStage: IdleProtectionStage,
    lifecycleState: Lifecycle.State
): Boolean = isTelemetryPollingEnabled(
    isTelemetryVisible = isTelemetryVisible,
    protectionStage = protectionStage,
    isUiStarted = lifecycleState.isAtLeast(Lifecycle.State.STARTED)
)

@Composable
fun TelemetryPollingEffect(
    telemetryState: HostTelemetryState,
    activeSession: ShellSession?,
    activeSessionIds: Set<String>,
    isTelemetrySlotVisible: Boolean,
    protectionStage: IdleProtectionStage
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateAsState()
    val oobSession = remember(activeSession) { activeSession?.asOutOfBandExecSession() }
    SharedTelemetryPollingEffect(
        telemetryState = telemetryState,
        request = TelemetryPollingRequest(
            activeSession = oobSession,
            activeSessionIds = activeSessionIds,
            isTelemetrySlotVisible = isTelemetrySlotVisible,
            protectionStage = protectionStage,
            isUiStarted = lifecycleState.isAtLeast(Lifecycle.State.STARTED),
            supportsLocalTelemetry = true
        ),
        sampleLocalTelemetry = {
            sampleLocalAndroidTelemetry(
                context = context,
                tracker = telemetryState.tracker,
                monotonicNowMs = MonotonicClock.nowMs()
            )
        },
        sampleRemoteOverride = activeSession?.let { shellSession ->
            {
                sampleSessionTelemetry(
                    context = context,
                    session = shellSession,
                    tracker = telemetryState.tracker,
                    monotonicNowMs = MonotonicClock.nowMs()
                )
            }
        }
    )
}

@Composable
fun HostTelemetryPanel(
    telemetryState: HostTelemetryState,
    activeSession: ShellSession?,
    onRefresh: () -> Unit,
    onMarkInteraction: () -> Unit,
    modifier: Modifier = Modifier
) {
    val oobSession = remember(activeSession) { activeSession?.asOutOfBandExecSession() }
    SharedHostTelemetryPanel(
        telemetryState = telemetryState,
        activeSession = oobSession,
        onRefresh = onRefresh,
        onMarkInteraction = onMarkInteraction,
        modifier = modifier,
        supportsLocalTelemetry = true
    )
}
