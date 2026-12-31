/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.terminal

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import kotlinx.coroutines.flow.StateFlow

actual typealias PlatformTypeface = android.graphics.Typeface

actual fun defaultMonospaceTypeface(): PlatformTypeface = android.graphics.Typeface.MONOSPACE

actual fun createPlatformTypefaceFromBytes(bytes: ByteArray, familyKey: String): PlatformTypeface? = null

@Composable
internal actual fun rememberScopedTerminalCanvasBackend(typeface: PlatformTypeface): ScopedTerminalCanvasBackend =
    remember(typeface) { AndroidTerminalCanvasBackend(typeface) }

@Composable
internal actual fun rememberTerminalHostViewBridge(): TerminalHostViewBridge {
    val view = LocalView.current
    return remember(view) { AndroidViewHostBridge(view) }
}

@Composable
internal actual fun rememberTerminalLifecycleStarted(): Boolean {
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateAsState()
    return lifecycleState.isAtLeast(Lifecycle.State.STARTED)
}

@Composable
internal actual fun <T> StateFlow<T>.collectTerminalState(): State<T> = collectAsStateWithLifecycle()

internal fun shouldComputeTerminalCursorAnchor(
    lifecycleState: Lifecycle.State,
    viewportWidthPx: Int,
    viewportHeightPx: Int
): Boolean = shouldComputeTerminalCursorAnchor(
    isLifecycleStarted = lifecycleState.isAtLeast(Lifecycle.State.STARTED),
    viewportWidthPx = viewportWidthPx,
    viewportHeightPx = viewportHeightPx
)
