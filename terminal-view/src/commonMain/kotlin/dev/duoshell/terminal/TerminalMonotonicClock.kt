/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.terminal

import kotlin.time.TimeSource

private const val MONOTONIC_BASE_OFFSET_MS = 1_000_000L
private const val MONOTONIC_BASE_OFFSET_NS = MONOTONIC_BASE_OFFSET_MS * 1_000_000L

/**
 * Pure-Kotlin monotonic clock for `:terminal-view` relative interval and timeout measurements.
 * Uses a positive base offset so timestamps are strictly `> 0L` from startup, preserving
 * sentinel checks such as `lastEmitMs > 0L`.
 */
internal object TerminalMonotonicClock {
    private val origin = TimeSource.Monotonic.markNow()

    fun nowMs(): Long = MONOTONIC_BASE_OFFSET_MS + origin.elapsedNow().inWholeMilliseconds

    fun nowNanos(): Long = MONOTONIC_BASE_OFFSET_NS + origin.elapsedNow().inWholeNanoseconds
}
