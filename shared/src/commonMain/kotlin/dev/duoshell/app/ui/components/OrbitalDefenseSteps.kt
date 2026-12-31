/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.max

private const val INTERCEPT_DETONATION_RADIUS = 0.06f

private fun OrbitalDefenseSimulator.resolvePressure(intensity: BattleIntensity): Float {
    val base = when (intensity) {
        BattleIntensity.STANDOFF -> 0.18f
        BattleIntensity.SKIRMISH -> 0.48f
        BattleIntensity.CLIMAX -> 0.88f
        BattleIntensity.FINISHER -> 0.34f
    }
    return if (!telemetryFeed.hasLiveTelemetry) {
        base
    } else {
        val hostLoad = 0.45f * telemetryFeed.cpuRatio +
            0.30f * telemetryFeed.gpuRatio +
            0.25f * telemetryFeed.netRatio
        (0.55f * hostLoad + 0.45f * base).coerceIn(0.12f, 1f)
    }
}

internal fun OrbitalDefenseSimulator.advanceTimersAndRadar(dt: Float, intensity: BattleIntensity) {
    shieldFlashTimer = (shieldFlashTimer - dt).coerceAtLeast(0f)
    empWaveTimer = (empWaveTimer - dt).coerceAtLeast(0f)
    domeIntegrity = (domeIntegrity + 0.025f * dt).coerceAtMost(1f)
    val spinSpeed = 1.6f + resolvePressure(intensity) * 2.8f
    radarSweepRad = (radarSweepRad + spinSpeed * dt) % (PI.toFloat() * 2f)
}

internal fun OrbitalDefenseSimulator.maybeSpawnThreats(dt: Float, intensity: BattleIntensity) {
    val pressure = resolvePressure(intensity)
    val interval = 0.96f - pressure * 0.68f
    spawnAccumulatorSec += dt
    if (spawnAccumulatorSec >= interval) {
        spawnAccumulatorSec -= interval
        val heavy = pressure > 0.72f && rng.nextFloat() < 0.35f
        spawnThreat(isHeavy = heavy)
        if (intensity == BattleIntensity.CLIMAX || telemetryFeed.netRatio > 0.65f) {
            launchInterceptor(turretX = if (rng.nextFloat() < 0.5f) 0.22f else 0.78f)
        }
    }
}

internal fun OrbitalDefenseSimulator.stepThreats(dt: Float) {
    for (i in 0 until MAX_ORBITAL_THREATS) {
        if (!threatActive[i]) continue
        threatX[i] = (threatX[i] + threatVx[i] * dt).coerceIn(0.05f, 0.95f)
        threatY[i] += threatVy[i] * dt
        if (threatY[i] >= DOME_SHIELD_Y) {
            threatActive[i] = false
            spawnBlast(threatX[i], DOME_SHIELD_Y, isDomeHit = true)
            val damage = if (threatHeavy[i]) 0.11f else 0.05f
            domeIntegrity = (domeIntegrity - damage).coerceAtLeast(0.25f)
            shieldFlashTimer = SHIELD_FLASH_DURATION_SEC
        }
    }
}

internal fun OrbitalDefenseSimulator.stepInterceptors(dt: Float) {
    for (i in 0 until MAX_ORBITAL_INTERCEPTORS) {
        if (intActive[i]) {
            stepSingleInterceptor(i, dt)
        }
    }
}

private fun OrbitalDefenseSimulator.stepSingleInterceptor(i: Int, dt: Float) {
    val targetIdx = findNearestThreatIndex(intX[i], intY[i])
    if (targetIdx >= 0) {
        val dx = threatX[targetIdx] - intX[i]
        val dy = threatY[targetIdx] - intY[i]
        val dist = max(0.001f, hypot(dx, dy))
        intVx[i] = (dx / dist) * 1.15f
        intVy[i] = (dy / dist) * 1.15f
        if (dist <= INTERCEPT_DETONATION_RADIUS) {
            threatActive[targetIdx] = false
            intActive[i] = false
            interceptCount += 1
            spawnBlast(threatX[targetIdx], threatY[targetIdx], isDomeHit = false)
            return
        }
    }
    intX[i] += intVx[i] * dt
    intY[i] += intVy[i] * dt
    if (intY[i] < 0.04f || intX[i] < 0.02f || intX[i] > 0.98f) {
        intActive[i] = false
    }
}

internal fun OrbitalDefenseSimulator.stepBlasts(dt: Float) {
    for (i in 0 until MAX_ORBITAL_BLASTS) {
        if (!blastActive[i]) continue
        blastTimer[i] -= dt
        if (blastTimer[i] <= 0f) {
            blastActive[i] = false
        }
    }
}
