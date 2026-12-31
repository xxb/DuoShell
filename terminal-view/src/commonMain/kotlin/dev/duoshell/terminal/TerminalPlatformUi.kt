/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.terminal

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.graphics.Canvas
import kotlinx.coroutines.flow.StateFlow

/**
 * Cross-platform terminal typeface (`android.graphics.Typeface` on Android via `actual typealias`
 * for zero call-site changes; Skia `org.jetbrains.skia.Typeface` pair wrapper on Apple/iOS).
 */
expect class PlatformTypeface

/**
 * Returns the platform default monospace [PlatformTypeface].
 */
expect fun defaultMonospaceTypeface(): PlatformTypeface

/**
 * Loads a custom [PlatformTypeface] from raw TTF/OTF [bytes] (used on Apple/iOS to load the
 * bundled `MapleMono-NF-CN` font via Skia). Returns `null` when unsupported or invalid.
 */
expect fun createPlatformTypefaceFromBytes(bytes: ByteArray, familyKey: String): PlatformTypeface?

internal interface ScopedTerminalCanvasBackend : TerminalCanvasBackend {
    fun drawOnComposeCanvas(canvas: Canvas, block: (TerminalCanvasBackend) -> Unit)

    fun close()
}

@Composable
internal expect fun rememberScopedTerminalCanvasBackend(typeface: PlatformTypeface): ScopedTerminalCanvasBackend

@Composable
internal expect fun rememberTerminalHostViewBridge(): TerminalHostViewBridge

@Composable
internal expect fun rememberTerminalLifecycleStarted(): Boolean

@Composable
internal expect fun <T> StateFlow<T>.collectTerminalState(): State<T>
