/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.components

import dev.duoshell.app.ssh.HostTelemetrySnapshot

fun HostTelemetrySnapshot?.toOrbitalFeed(): OrbitalTelemetryFeed {
    if (this == null) return OrbitalTelemetryFeed(hasLiveTelemetry = false)
    val cpu = safeUnitRatio(cpuPercent, 100f)
    val mem = safeUnitRatio(memory?.usedPercent, 100f)
    val net = safeUnitRatio(totalNetBytesPerSec?.toFloat(), 5_000_000f)
    val peakGpu = gpus.mapNotNull { it.utilizationPercent?.takeIf(Float::isFinite) }.maxOrNull()
    val gpu = safeUnitRatio(peakGpu, 100f)
    return OrbitalTelemetryFeed(
        cpuRatio = cpu,
        memRatio = mem,
        netRatio = net,
        gpuRatio = gpu,
        hasLiveTelemetry = true
    )
}

private fun safeUnitRatio(value: Float?, scale: Float): Float =
    if (value == null || !value.isFinite() || scale <= 0f) 0f else (value / scale).coerceIn(0f, 1f)
