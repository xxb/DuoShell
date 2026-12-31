/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import kotlin.math.hypot
import kotlin.math.max

internal const val MAX_ORBITAL_THREATS = 16
internal const val MAX_ORBITAL_INTERCEPTORS = 12
internal const val MAX_ORBITAL_BLASTS = 14

private const val DEFAULT_ORBITAL_SEED = 0x4C81E2A93B076D15L
private const val DOME_TURRET_Y = 0.86f
internal const val DOME_SHIELD_Y = 0.77f
internal const val SHIELD_FLASH_DURATION_SEC = 0.55f
private const val EMP_WAVE_DURATION_SEC = 0.65f
private const val BLAST_DURATION_SEC = 0.45f

internal data class OrbitalThreatPose(
    val x: Float,
    val y: Float,
    val targetX: Float,
    val isHeavyMirv: Boolean
)

internal data class OrbitalInterceptorPose(
    val startX: Float,
    val startY: Float,
    val x: Float,
    val y: Float
)

internal data class OrbitalBlastPose(
    val x: Float,
    val y: Float,
    val progress: Float,
    val isDomeHit: Boolean
)

data class OrbitalTelemetryFeed(
    val cpuRatio: Float = 0f,
    val memRatio: Float = 0f,
    val netRatio: Float = 0f,
    val gpuRatio: Float = 0f,
    val hasLiveTelemetry: Boolean = false
)

internal data class OrbitalDefenseSnapshot(
    val radarSweepRad: Float = 0f,
    val domeIntegrity: Float = 1f,
    val domeShieldFlash: Float = 0f,
    val empWaveProgress: Float = 0f,
    val threats: List<OrbitalThreatPose> = emptyList(),
    val interceptors: List<OrbitalInterceptorPose> = emptyList(),
    val blasts: List<OrbitalBlastPose> = emptyList(),
    val interceptCount: Int = 0,
    val telemetryFeed: OrbitalTelemetryFeed = OrbitalTelemetryFeed()
)

/**
 * Fixed-capacity orbital interception grid simulation synchronized with SSH terminal activity
 * and passively observed host telemetry metrics.
 */
internal class OrbitalDefenseSimulator(seed: Long = DEFAULT_ORBITAL_SEED) {
    internal val rng = SplitMix64Rng(seed)

    internal val threatActive = BooleanArray(MAX_ORBITAL_THREATS)
    internal val threatX = FloatArray(MAX_ORBITAL_THREATS)
    internal val threatY = FloatArray(MAX_ORBITAL_THREATS)
    internal val threatVx = FloatArray(MAX_ORBITAL_THREATS)
    internal val threatVy = FloatArray(MAX_ORBITAL_THREATS)
    internal val threatTargetX = FloatArray(MAX_ORBITAL_THREATS)
    internal val threatHeavy = BooleanArray(MAX_ORBITAL_THREATS)

    internal val intActive = BooleanArray(MAX_ORBITAL_INTERCEPTORS)
    internal val intStartX = FloatArray(MAX_ORBITAL_INTERCEPTORS)
    internal val intStartY = FloatArray(MAX_ORBITAL_INTERCEPTORS)
    internal val intX = FloatArray(MAX_ORBITAL_INTERCEPTORS)
    internal val intY = FloatArray(MAX_ORBITAL_INTERCEPTORS)
    internal val intVx = FloatArray(MAX_ORBITAL_INTERCEPTORS)
    internal val intVy = FloatArray(MAX_ORBITAL_INTERCEPTORS)

    internal val blastActive = BooleanArray(MAX_ORBITAL_BLASTS)
    internal val blastX = FloatArray(MAX_ORBITAL_BLASTS)
    internal val blastY = FloatArray(MAX_ORBITAL_BLASTS)
    internal val blastTimer = FloatArray(MAX_ORBITAL_BLASTS)
    internal val blastDomeHit = BooleanArray(MAX_ORBITAL_BLASTS)

    internal var radarSweepRad: Float = 0f
    internal var domeIntegrity: Float = 1f
    internal var shieldFlashTimer: Float = 0f
    internal var empWaveTimer: Float = 0f
    internal var interceptCount: Int = 0
    internal var spawnAccumulatorSec: Float = 0f
    internal var telemetryFeed: OrbitalTelemetryFeed = OrbitalTelemetryFeed()

    fun updateTelemetryFeed(feed: OrbitalTelemetryFeed) {
        telemetryFeed = feed
    }

    fun currentSnapshot(): OrbitalDefenseSnapshot {
        val activeThreats = ArrayList<OrbitalThreatPose>(MAX_ORBITAL_THREATS)
        for (i in 0 until MAX_ORBITAL_THREATS) {
            if (threatActive[i]) {
                activeThreats += OrbitalThreatPose(threatX[i], threatY[i], threatTargetX[i], threatHeavy[i])
            }
        }
        val activeInterceptors = ArrayList<OrbitalInterceptorPose>(MAX_ORBITAL_INTERCEPTORS)
        for (i in 0 until MAX_ORBITAL_INTERCEPTORS) {
            if (intActive[i]) {
                activeInterceptors += OrbitalInterceptorPose(intStartX[i], intStartY[i], intX[i], intY[i])
            }
        }
        val activeBlasts = ArrayList<OrbitalBlastPose>(MAX_ORBITAL_BLASTS)
        for (i in 0 until MAX_ORBITAL_BLASTS) {
            if (blastActive[i]) {
                val p = (1f - blastTimer[i] / BLAST_DURATION_SEC).coerceIn(0f, 1f)
                activeBlasts += OrbitalBlastPose(blastX[i], blastY[i], p, blastDomeHit[i])
            }
        }
        return OrbitalDefenseSnapshot(
            radarSweepRad = radarSweepRad,
            domeIntegrity = domeIntegrity,
            domeShieldFlash = (shieldFlashTimer / SHIELD_FLASH_DURATION_SEC).coerceIn(0f, 1f),
            empWaveProgress = (empWaveTimer / EMP_WAVE_DURATION_SEC).coerceIn(0f, 1f),
            threats = activeThreats,
            interceptors = activeInterceptors,
            blasts = activeBlasts,
            interceptCount = interceptCount,
            telemetryFeed = telemetryFeed
        )
    }

    fun recordTerminalUpdate() {
        if (!hasAnyActiveThreat()) {
            spawnThreat(isHeavy = false)
        }
        launchInterceptor(turretX = 0.50f)
    }

    fun triggerTapBoost() {
        launchSalvo()
    }

    fun recordKeyImpulse(impulse: TheaterKeyImpulse) {
        when (impulse.kind) {
            TheaterKeyImpulseKind.HEAVY_ENTER -> launchSalvo()
            TheaterKeyImpulseKind.INTERRUPT_PARRY -> triggerEmpSweep()
            TheaterKeyImpulseKind.TAP_STRIKE,
            TheaterKeyImpulseKind.LAYER_SHIFT -> {
                val turretX = if (impulse.side == TheaterDeckSide.LEFT) 0.22f else 0.78f
                launchInterceptor(turretX = turretX)
            }
        }
    }

    fun recordTerminalTone(tone: TerminalToneHint) {
        when (tone) {
            TerminalToneHint.ERROR_SURGE -> {
                spawnThreat(isHeavy = true)
                spawnThreat(isHeavy = true)
            }
            TerminalToneHint.SUCCESS_SURGE -> {
                domeIntegrity = (domeIntegrity + 0.22f).coerceAtMost(1f)
                shieldFlashTimer = SHIELD_FLASH_DURATION_SEC
            }
            TerminalToneHint.NEUTRAL -> Unit
        }
    }

    fun step(deltaSec: Float, snapshot: BattleTempoSnapshot): OrbitalDefenseSnapshot {
        if (!deltaSec.isFinite() || deltaSec <= 0f) return currentSnapshot()
        val dt = deltaSec.coerceIn(0f, 0.25f)

        advanceTimersAndRadar(dt, snapshot.intensity)
        maybeSpawnThreats(dt, snapshot.intensity)
        stepThreats(dt)
        stepInterceptors(dt)
        stepBlasts(dt)
        return currentSnapshot()
    }
}

private fun OrbitalDefenseSimulator.launchSalvo() {
    launchInterceptor(turretX = 0.22f)
    launchInterceptor(turretX = 0.50f)
    launchInterceptor(turretX = 0.78f)
}

private fun OrbitalDefenseSimulator.triggerEmpSweep() {
    empWaveTimer = EMP_WAVE_DURATION_SEC
    shieldFlashTimer = SHIELD_FLASH_DURATION_SEC
    domeIntegrity = (domeIntegrity + 0.14f).coerceAtMost(1f)
    for (i in 0 until MAX_ORBITAL_THREATS) {
        if (!threatActive[i]) continue
        threatActive[i] = false
        interceptCount += 1
        spawnBlast(threatX[i], threatY[i], isDomeHit = false)
    }
}

internal fun OrbitalDefenseSimulator.spawnThreat(isHeavy: Boolean) {
    val slot = firstInactiveIndex(threatActive)
    if (slot < 0) return
    val startX = rng.nextRange(0.10f, 0.90f)
    val destX = rng.nextRange(0.20f, 0.80f)
    val speedY = rng.nextRange(0.20f, 0.34f) * if (isHeavy) 1.25f else 1f
    val travelSec = max(0.8f, (DOME_SHIELD_Y - 0.08f) / speedY)
    threatActive[slot] = true
    threatX[slot] = startX
    threatY[slot] = 0.08f
    threatVx[slot] = (destX - startX) / travelSec
    threatVy[slot] = speedY
    threatTargetX[slot] = destX
    threatHeavy[slot] = isHeavy
}

internal fun OrbitalDefenseSimulator.launchInterceptor(turretX: Float) {
    val slot = firstInactiveIndex(intActive)
    if (slot < 0) return
    intActive[slot] = true
    intStartX[slot] = turretX
    intStartY[slot] = DOME_TURRET_Y
    intX[slot] = turretX
    intY[slot] = DOME_TURRET_Y
    val targetIdx = findNearestThreatIndex(turretX, DOME_TURRET_Y)
    if (targetIdx >= 0) {
        val dx = threatX[targetIdx] - turretX
        val dy = threatY[targetIdx] - DOME_TURRET_Y
        val dist = max(0.001f, hypot(dx, dy))
        intVx[slot] = (dx / dist) * 1.15f
        intVy[slot] = (dy / dist) * 1.15f
    } else {
        intVx[slot] = rng.nextRange(-0.20f, 0.20f)
        intVy[slot] = -1.05f
    }
}

internal fun OrbitalDefenseSimulator.spawnBlast(x: Float, y: Float, isDomeHit: Boolean) {
    val slot = firstInactiveIndex(blastActive)
    val idx = if (slot >= 0) slot else 0
    blastActive[idx] = true
    blastX[idx] = x
    blastY[idx] = y
    blastTimer[idx] = BLAST_DURATION_SEC
    blastDomeHit[idx] = isDomeHit
}

private fun OrbitalDefenseSimulator.hasAnyActiveThreat(): Boolean {
    for (i in 0 until MAX_ORBITAL_THREATS) {
        if (threatActive[i]) return true
    }
    return false
}

internal fun OrbitalDefenseSimulator.findNearestThreatIndex(x: Float, y: Float): Int {
    var best = -1
    var bestDist = Float.MAX_VALUE
    for (i in 0 until MAX_ORBITAL_THREATS) {
        if (!threatActive[i]) continue
        val d = hypot(threatX[i] - x, threatY[i] - y)
        if (d < bestDist) {
            bestDist = d
            best = i
        }
    }
    return best
}

private fun firstInactiveIndex(flags: BooleanArray): Int {
    for (i in flags.indices) {
        if (!flags[i]) return i
    }
    return -1
}
