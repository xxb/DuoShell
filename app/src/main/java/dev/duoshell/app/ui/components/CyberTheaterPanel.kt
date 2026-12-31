/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import dev.duoshell.app.feedback.KeyFeedbackController
import dev.duoshell.app.platform.MonotonicClock
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.IdleProtectionStage
import dev.duoshell.app.settings.TheaterMatchup
import dev.duoshell.app.ssh.ShellSession

val LocalTheaterTelemetryState = compositionLocalOf<HostTelemetryState?> { null }

/**
 * Thin Android host wrapper bridging [LocalLifecycleOwner], [ShellSession], and
 * [LocalTheaterTelemetryState] into the shared Compose Multiplatform [SharedCyberTheaterPanel].
 */
@Composable
fun CyberTheaterPanel(
    activeSession: ShellSession?,
    protectionStage: IdleProtectionStage,
    matchup: TheaterMatchup,
    onSelectMatchup: (TheaterMatchup) -> Unit,
    onMarkInteraction: () -> Unit,
    modifier: Modifier = Modifier,
    isVisible: Boolean = true,
    hapticEnabled: Boolean = true,
    hapticStrength: Int = AppSettings.DEFAULT_HAPTIC_STRENGTH,
    feedbackController: KeyFeedbackController? = null,
    clockMs: () -> Long = MonotonicClock::nowMs
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateAsState()
    val telemetryState = LocalTheaterTelemetryState.current
    val sessionSource = remember(activeSession?.id, activeSession?.emulator) {
        activeSession?.let { TheaterSessionSource(sessionId = it.id, emulator = it.emulator) }
    }
    val telemetryFeedProvider = remember(telemetryState, activeSession?.id) {
        { telemetryState?.snapshotFor(activeSession?.id).toOrbitalFeed() }
    }
    CompositionLocalProvider(LocalOrbitalTelemetryFeed provides telemetryFeedProvider) {
        SharedCyberTheaterPanel(
            state = SharedCyberTheaterState(
                activeSession = sessionSource,
                protectionStage = protectionStage,
                matchup = matchup
            ),
            callbacks = SharedCyberTheaterCallbacks(
                onSelectMatchup = onSelectMatchup,
                onMarkInteraction = onMarkInteraction
            ),
            options = SharedCyberTheaterOptions(
                isVisible = isVisible,
                isLifecycleStarted = lifecycleState.isAtLeast(Lifecycle.State.STARTED),
                hapticEnabled = hapticEnabled,
                hapticStrength = hapticStrength,
                feedbackPort = feedbackController,
                clockMs = clockMs
            ),
            modifier = modifier
        )
    }
}
