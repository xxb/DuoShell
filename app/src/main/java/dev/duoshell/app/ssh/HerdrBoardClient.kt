/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import dev.duoshell.app.platform.MonotonicClock

/**
 * Thin Android wrapper adapting [ShellSession] to shared KMP [sampleHerdrBoard].
 */
internal suspend fun sampleHerdrBoard(
    session: ShellSession,
    configuredTarget: String,
    configuredHint: String,
    monotonicNowMs: Long = MonotonicClock.nowMs(),
    probeTargetOverride: String? = null
): Result<HerdrBoardSnapshot> = sampleHerdrBoard(
    session = session.asOutOfBandExecSession(),
    configuredTarget = configuredTarget,
    configuredHint = configuredHint,
    monotonicNowMs = monotonicNowMs,
    probeTargetOverride = probeTargetOverride
)
