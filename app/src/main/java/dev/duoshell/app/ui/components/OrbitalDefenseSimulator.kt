/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import dev.duoshell.app.ssh.HostTelemetrySnapshot
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.max

internal const val MAX_ORBITAL_THREATS = 16
internal const val MAX_ORBITAL_INTERCEPTORS = 12
internal const val MAX_ORBITAL_BLASTS = 14

private const val DEFAULT_ORBITAL_SEED = 0x4C81E2A93B076D15L
private const val DOME_TURRET_Y = 0.86f
private const val DOME_SHIELD_Y = 0.77f
private const val SHIELD_FLASH_DURATION_SEC = 0.55f
private const val EMP_WAVE_DURATION_SEC = 0.65f
private const val BLAST_DURATION_SEC = 0.45f
private const val INTERCEPT_DETONATION_RADIUS = 0.06f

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

internal data class OrbitalTelemetryFeed(
    val cpuRatio: Float = 0f,
    val memRatio: Float = 0f,
    val netRatio: Float = 0f,
    val gpuRatio: Float = 0f,
    val hasLiveTelemetry: Boolean = false
)

internal fun HostTelemetrySnapshot?.toOrbitalFeed(): OrbitalTelemetryFeed {
    if (this == null) return OrbitalTelemetryFeed(hasLiveTelemetry = false)
    val cpu = safeUnitRatio(cpuPercent, 100f)
    val mem = safeUnitRatio(memory?.usedPercent, 100f)
    val netFloat = totalNetBytesPerSec?.toFloat()
    val net = safeUnitRatio(netFloat, 5_000_000f)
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

private fun safeUnitRatio(value: Float?, scale: Float): Float {
    if (value == null || !value.isFinite() || scale <= 0f) return 0f
    return (value / scale).coerceIn(0f, 1f)
}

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
    private val rng = SplitMix64Rng(seed)

    private val threatActive = BooleanArray(MAX_ORBITAL_THREATS)
    private val threatX = FloatArray(MAX_ORBITAL_THREATS)
    private val threatY = FloatArray(MAX_ORBITAL_THREATS)
    private val threatVx = FloatArray(MAX_ORBITAL_THREATS)
    private val threatVy = FloatArray(MAX_ORBITAL_THREATS)
    private val threatTargetX = FloatArray(MAX_ORBITAL_THREATS)
    private val threatHeavy = BooleanArray(MAX_ORBITAL_THREATS)

    private val intActive = BooleanArray(MAX_ORBITAL_INTERCEPTORS)
    private val intStartX = FloatArray(MAX_ORBITAL_INTERCEPTORS)
    private val intStartY = FloatArray(MAX_ORBITAL_INTERCEPTORS)
    private val intX = FloatArray(MAX_ORBITAL_INTERCEPTORS)
    private val intY = FloatArray(MAX_ORBITAL_INTERCEPTORS)
    private val intVx = FloatArray(MAX_ORBITAL_INTERCEPTORS)
    private val intVy = FloatArray(MAX_ORBITAL_INTERCEPTORS)

    private val blastActive = BooleanArray(MAX_ORBITAL_BLASTS)
    private val blastX = FloatArray(MAX_ORBITAL_BLASTS)
    private val blastY = FloatArray(MAX_ORBITAL_BLASTS)
    private val blastTimer = FloatArray(MAX_ORBITAL_BLASTS)
    private val blastDomeHit = BooleanArray(MAX_ORBITAL_BLASTS)

    private var radarSweepRad: Float = 0f
    private var domeIntegrity: Float = 1f
    private var shieldFlashTimer: Float = 0f
    private var empWaveTimer: Float = 0f
    private var interceptCount: Int = 0
    private var spawnAccumulatorSec: Float = 0f
    private var telemetryFeed: OrbitalTelemetryFeed = OrbitalTelemetryFeed()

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

    private fun resolvePressure(intensity: BattleIntensity): Float {
        val base = when (intensity) {
            BattleIntensity.STANDOFF -> 0.18f
            BattleIntensity.SKIRMISH -> 0.48f
            BattleIntensity.CLIMAX -> 0.88f
            BattleIntensity.FINISHER -> 0.34f
        }
        if (!telemetryFeed.hasLiveTelemetry) return base
        val hostLoad = 0.45f * telemetryFeed.cpuRatio +
            0.30f * telemetryFeed.gpuRatio +
            0.25f * telemetryFeed.netRatio
        return (0.55f * hostLoad + 0.45f * base).coerceIn(0.12f, 1f)
    }

    private fun advanceTimersAndRadar(dt: Float, intensity: BattleIntensity) {
        shieldFlashTimer = (shieldFlashTimer - dt).coerceAtLeast(0f)
        empWaveTimer = (empWaveTimer - dt).coerceAtLeast(0f)
        domeIntegrity = (domeIntegrity + 0.025f * dt).coerceAtMost(1f)
        val spinSpeed = 1.6f + resolvePressure(intensity) * 2.8f
        radarSweepRad = (radarSweepRad + spinSpeed * dt) % (PI.toFloat() * 2f)
    }

    private fun maybeSpawnThreats(dt: Float, intensity: BattleIntensity) {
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

    private fun stepThreats(dt: Float) {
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

    private fun stepInterceptors(dt: Float) {
        for (i in 0 until MAX_ORBITAL_INTERCEPTORS) {
            if (!intActive[i]) continue
            val targetIdx = findNearestThreatIndex(intX[i], intY[i])
            if (targetIdx >= 0) {
                val dx = threatX[targetIdx] - intX[i]
                val dy = threatY[targetIdx] - intY[i]
                val dist = max(0.001f, hypot(dx, dy))
                val speed = 1.15f
                intVx[i] = (dx / dist) * speed
                intVy[i] = (dy / dist) * speed
                if (dist <= INTERCEPT_DETONATION_RADIUS) {
                    threatActive[targetIdx] = false
                    intActive[i] = false
                    interceptCount += 1
                    spawnBlast(threatX[targetIdx], threatY[targetIdx], isDomeHit = false)
                    continue
                }
            }
            intX[i] += intVx[i] * dt
            intY[i] += intVy[i] * dt
            if (intY[i] < 0.04f || intX[i] < 0.02f || intX[i] > 0.98f) {
                intActive[i] = false
            }
        }
    }

    private fun stepBlasts(dt: Float) {
        for (i in 0 until MAX_ORBITAL_BLASTS) {
            if (!blastActive[i]) continue
            blastTimer[i] -= dt
            if (blastTimer[i] <= 0f) {
                blastActive[i] = false
            }
        }
    }

    private fun launchSalvo() {
        launchInterceptor(turretX = 0.22f)
        launchInterceptor(turretX = 0.50f)
        launchInterceptor(turretX = 0.78f)
    }

    private fun triggerEmpSweep() {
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

    private fun spawnThreat(isHeavy: Boolean) {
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

    private fun launchInterceptor(turretX: Float) {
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

    private fun spawnBlast(x: Float, y: Float, isDomeHit: Boolean) {
        val slot = firstInactiveIndex(blastActive)
        val idx = if (slot >= 0) slot else 0
        blastActive[idx] = true
        blastX[idx] = x
        blastY[idx] = y
        blastTimer[idx] = BLAST_DURATION_SEC
        blastDomeHit[idx] = isDomeHit
    }

    private fun hasAnyActiveThreat(): Boolean {
        for (i in 0 until MAX_ORBITAL_THREATS) {
            if (threatActive[i]) return true
        }
        return false
    }

    private fun findNearestThreatIndex(x: Float, y: Float): Int {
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
}
