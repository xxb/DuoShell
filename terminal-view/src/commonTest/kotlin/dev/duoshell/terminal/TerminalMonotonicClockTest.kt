/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.terminal

import kotlin.test.Test
import kotlin.test.assertTrue

class TerminalMonotonicClockTest {

    @Test
    fun `nowMs is strictly positive from startup and monotonically non decreasing`() {
        val first = TerminalMonotonicClock.nowMs()
        val second = TerminalMonotonicClock.nowMs()
        val third = TerminalMonotonicClock.nowMs()
        assertTrue(first > 0L, "Expected positive startup timestamp, got $first")
        assertTrue(second >= first, "Expected monotonic non-decreasing timestamps: $first -> $second")
        assertTrue(third >= second, "Expected monotonic non-decreasing timestamps: $second -> $third")
    }
}
