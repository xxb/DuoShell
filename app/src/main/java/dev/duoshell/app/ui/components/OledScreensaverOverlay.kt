/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import dev.duoshell.app.ssh.ShellSession
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Unwraps nested [ContextWrapper] instances (such as Compose's `ContextThemeWrapper`)
 * to locate the host [Activity] owning the window.
 */
tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> {
        val next = baseContext
        if (next == null || next === this) null else next.findActivity()
    }
    else -> null
}

/**
 * Formats wall clock epoch milliseconds into `HH:mm`.
 */
fun formatClockHm(epochMillis: Long, timeZone: TimeZone = TimeZone.getDefault()): String {
    val calendar = Calendar.getInstance(timeZone)
    calendar.timeInMillis = epochMillis
    val hour = calendar.get(Calendar.HOUR_OF_DAY)
    val minute = calendar.get(Calendar.MINUTE)
    return String.format(Locale.US, "%02d:%02d", hour, minute)
}

internal fun isScreensaverOverlayLoopActive(active: Boolean, lifecycleState: Lifecycle.State): Boolean =
    isScreensaverOverlayLoopActive(active = active, isUiStarted = lifecycleState.isAtLeast(Lifecycle.State.STARTED))

/**
 * Thin Android wrapper collecting lifecycle-aware session flows and delegating rendering,
 * wake shield, orbit pacing, and brightness control to [SharedOledScreensaverOverlay].
 */
@Suppress("LongParameterList")
@Composable
fun OledScreensaverOverlay(
    active: Boolean,
    activeSession: ShellSession?,
    lastTerminalOutputRealtimeMs: Long?,
    onWake: () -> Unit,
    modifier: Modifier = Modifier,
    relocateIntervalMs: Long = DEFAULT_SCREENSAVER_RELOCATE_INTERVAL_MS,
    activeOutputWindowMs: Long = DEFAULT_ACTIVE_OUTPUT_WINDOW_MS,
    screensaverWindowBrightness: Float = DEFAULT_SCREENSAVER_WINDOW_BRIGHTNESS
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateAsState()
    val sessionTitle = if (active && activeSession != null) {
        val title by activeSession.titleState.collectAsStateWithLifecycle()
        title
    } else {
        null
    }
    val sessionState = if (active && activeSession != null) {
        val state by activeSession.state.collectAsStateWithLifecycle()
        state
    } else {
        null
    }
    SharedOledScreensaverOverlay(
        displayState = ScreensaverDisplayState(
            active = active,
            isUiStarted = lifecycleState.isAtLeast(Lifecycle.State.STARTED)
        ),
        session = ScreensaverSessionSnapshot(
            sessionTitle = sessionTitle,
            connectionState = sessionState,
            lastTerminalOutputRealtimeMs = lastTerminalOutputRealtimeMs
        ),
        onWake = onWake,
        modifier = modifier,
        config = ScreensaverOverlayConfig(
            relocateIntervalMs = relocateIntervalMs,
            activeOutputWindowMs = activeOutputWindowMs,
            screensaverWindowBrightness = screensaverWindowBrightness
        )
    )
}
