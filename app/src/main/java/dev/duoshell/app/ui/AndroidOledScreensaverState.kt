/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import dev.duoshell.app.platform.MonotonicClock
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.ssh.ShellSession

internal fun isOledLifecycleStarted(lifecycleState: Lifecycle.State): Boolean =
    lifecycleState.isAtLeast(Lifecycle.State.STARTED)

@Composable
fun rememberOledScreensaverState(
    settings: AppSettings,
    modalOrVoiceActive: Boolean,
    activeSession: ShellSession?,
    clockMs: () -> Long = MonotonicClock::nowMs
): OledScreensaverState {
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateAsState()
    return rememberSharedOledScreensaverState(
        settings = settings,
        modalOrVoiceActive = modalOrVoiceActive,
        isUiStarted = isOledLifecycleStarted(lifecycleState),
        outputSource = OledTerminalOutputSource(
            sessionId = activeSession?.id,
            renderVersion = activeSession?.emulator?.renderVersion
        ),
        clockMs = clockMs
    )
}

@Composable
fun OledScreensaverEffects(
    state: OledScreensaverState,
    settings: AppSettings,
    modalOrVoiceActive: Boolean,
    activeSession: ShellSession?
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateAsState()
    SharedOledScreensaverEffects(
        state = state,
        settings = settings,
        modalOrVoiceActive = modalOrVoiceActive,
        isUiStarted = isOledLifecycleStarted(lifecycleState),
        outputSource = OledTerminalOutputSource(
            sessionId = activeSession?.id,
            renderVersion = activeSession?.emulator?.renderVersion
        )
    )
}
