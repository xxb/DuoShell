/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import kotlin.math.PI
import kotlin.math.sin

internal const val MAX_SAKURA_PETALS = 22
internal const val MAX_SKY_LANTERNS = 10

private const val DEFAULT_SKY_SAKURA_SEED = 0x3F82B194C705E61DL
private const val WHALE_BREACH_DURATION_SEC = 1.90f
private const val WITCH_FLIGHT_DURATION_SEC = 3.20f
private const val LANTERN_FESTIVAL_DURATION_SEC = 2.40f
private const val SQUALL_DURATION_SEC = 1.35f
private const val PETAL_LIFETIME_SEC = 2.35f
private const val LANTERN_LIFETIME_SEC = 2.60f

internal enum class SkySakuraMood {
    DAWN_BREEZE,
    WHALE_BREACH,
    LANTERN_FESTIVAL,
    MISTY_SQUALL
}

internal data class FloatingPetalPose(
    val x: Float,
    val y: Float,
    val rotDeg: Float,
    val alpha: Float
)

internal data class SkyLanternPose(
    val x: Float,
    val y: Float,
    val alpha: Float,
    val scale: Float
)

internal data class SkySakuraSnapshot(
    val windmillAngleRad: Float = 0f,
    val cloudDrift: Float = 0f,
    val whaleX: Float = 0.22f,
    val whaleBreachProgress: Float = 0f,
    val witchActive: Boolean = false,
    val witchProgress: Float = 0f,
    val mood: SkySakuraMood = SkySakuraMood.DAWN_BREEZE,
    val lanternFestivalProgress: Float = 0f,
    val squallProgress: Float = 0f,
    val windmillRpmFactor: Float = 1f,
    val telemetryFeed: OrbitalTelemetryFeed = OrbitalTelemetryFeed(),
    val petals: List<FloatingPetalPose> = emptyList(),
    val lanterns: List<SkyLanternPose> = emptyList(),
    val petalsShaken: Int = 0,
    val breachesCount: Int = 0
)

/**
 * Stateful pure-Kotlin simulation for the Sky Sakura Floating Island theater cartridge.
 * Passively reads [OrbitalTelemetryFeed] to modulate windmill speed and cloud breeze.
 */
internal class SkySakuraSimulator(seed: Long = DEFAULT_SKY_SAKURA_SEED) {
    private val rng = SplitMix64Rng(seed)

    private val petalActive = BooleanArray(MAX_SAKURA_PETALS)
    private val petalX = FloatArray(MAX_SAKURA_PETALS)
    private val petalY = FloatArray(MAX_SAKURA_PETALS)
    private val petalVx = FloatArray(MAX_SAKURA_PETALS)
    private val petalVy = FloatArray(MAX_SAKURA_PETALS)
    private val petalRot = FloatArray(MAX_SAKURA_PETALS)
    private val petalTimer = FloatArray(MAX_SAKURA_PETALS)
    private var petalCursor = 0

    private val lanternActive = BooleanArray(MAX_SKY_LANTERNS)
    private val lanternX = FloatArray(MAX_SKY_LANTERNS)
    private val lanternY = FloatArray(MAX_SKY_LANTERNS)
    private val lanternVy = FloatArray(MAX_SKY_LANTERNS)
    private val lanternScale = FloatArray(MAX_SKY_LANTERNS)
    private val lanternTimer = FloatArray(MAX_SKY_LANTERNS)
    private var lanternCursor = 0

    private var windmillAngleRad: Float = 0f
    private var cloudDrift: Float = 0f
    private var whalePhase: Float = 0f
    private var whaleBreachTimerSec: Float = 0f
    private var witchTimerSec: Float = 0f
    private var witchCooldownSec: Float = 7.5f
    private var lanternFestivalTimerSec: Float = 0f
    private var squallTimerSec: Float = 0f
    private var gustBoostTimerSec: Float = 0f
    private var windmillRpmFactor: Float = 1f
    private var mood: SkySakuraMood = SkySakuraMood.DAWN_BREEZE
    private var telemetryFeed: OrbitalTelemetryFeed = OrbitalTelemetryFeed()
    private var petalsShaken: Int = 0
    private var breachesCount: Int = 0
    private var nextUpdateLeft: Boolean = true

    fun currentSnapshot(): SkySakuraSnapshot {
        val whaleT = (whalePhase / (PI * 2.0).toFloat()).coerceIn(0f, 1f)
        return SkySakuraSnapshot(
            windmillAngleRad = windmillAngleRad,
            cloudDrift = cloudDrift,
            whaleX = -0.14f + whaleT * 1.28f,
            whaleBreachProgress = (whaleBreachTimerSec / WHALE_BREACH_DURATION_SEC).coerceIn(0f, 1f),
            witchActive = witchTimerSec > 0f,
            witchProgress = if (witchTimerSec > 0f) {
                (1f - witchTimerSec / WITCH_FLIGHT_DURATION_SEC).coerceIn(0f, 1f)
            } else {
                0f
            },
            mood = mood,
            lanternFestivalProgress = (lanternFestivalTimerSec / LANTERN_FESTIVAL_DURATION_SEC).coerceIn(0f, 1f),
            squallProgress = (squallTimerSec / SQUALL_DURATION_SEC).coerceIn(0f, 1f),
            windmillRpmFactor = windmillRpmFactor,
            telemetryFeed = telemetryFeed,
            petals = buildPetalPoses(),
            lanterns = buildLanternPoses(),
            petalsShaken = petalsShaken,
            breachesCount = breachesCount
        )
    }

    fun updateTelemetryFeed(feed: OrbitalTelemetryFeed) {
        telemetryFeed = feed
    }

    fun recordTerminalUpdate() {
        val side = if (nextUpdateLeft) TheaterDeckSide.LEFT else TheaterDeckSide.RIGHT
        nextUpdateLeft = !nextUpdateLeft
        gustBoostTimerSec = 0.55f
        if (rng.chance(0.42f)) {
            shakeSakuraPetal(side)
        }
        mood = resolvePreservedMood(SkySakuraMood.DAWN_BREEZE)
    }

    fun triggerTapBoost() {
        squallTimerSec = 0f
        launchWhaleBreachAndWitch()
    }

    fun recordKeyImpulse(impulse: TheaterKeyImpulse) {
        when (impulse.kind) {
            TheaterKeyImpulseKind.HEAVY_ENTER -> {
                squallTimerSec = 0f
                launchWhaleBreachAndWitch()
            }
            TheaterKeyImpulseKind.INTERRUPT_PARRY -> {
                squallTimerSec = 0f
                gustBoostTimerSec = 0.70f
                mood = resolvePreservedMood(SkySakuraMood.DAWN_BREEZE)
            }
            TheaterKeyImpulseKind.TAP_STRIKE,
            TheaterKeyImpulseKind.LAYER_SHIFT -> {
                gustBoostTimerSec = 0.50f
                shakeSakuraPetal(impulse.side)
                mood = resolvePreservedMood(SkySakuraMood.DAWN_BREEZE)
            }
        }
    }

    fun recordTerminalTone(tone: TerminalToneHint) {
        when (tone) {
            TerminalToneHint.SUCCESS_SURGE -> {
                squallTimerSec = 0f
                lanternFestivalTimerSec = LANTERN_FESTIVAL_DURATION_SEC
                mood = SkySakuraMood.LANTERN_FESTIVAL
                repeat(5) { spawnSkyLantern() }
            }
            TerminalToneHint.ERROR_SURGE -> {
                lanternFestivalTimerSec = 0f
                squallTimerSec = SQUALL_DURATION_SEC
                mood = SkySakuraMood.MISTY_SQUALL
            }
            TerminalToneHint.NEUTRAL -> Unit
        }
    }

    fun step(deltaSec: Float, snapshot: BattleTempoSnapshot): SkySakuraSnapshot {
        if (!deltaSec.isFinite() || deltaSec <= 0f) return currentSnapshot()
        val dt = deltaSec.coerceIn(0f, 0.25f)

        whaleBreachTimerSec = (whaleBreachTimerSec - dt).coerceAtLeast(0f)
        lanternFestivalTimerSec = (lanternFestivalTimerSec - dt).coerceAtLeast(0f)
        squallTimerSec = (squallTimerSec - dt).coerceAtLeast(0f)
        gustBoostTimerSec = (gustBoostTimerSec - dt).coerceAtLeast(0f)

        windmillRpmFactor = resolveWindmillRpm(snapshot.intensity)
        val twoPi = (PI * 2.0).toFloat()
        windmillAngleRad = (windmillAngleRad + dt * 1.45f * windmillRpmFactor) % twoPi
        cloudDrift = (cloudDrift + dt * 0.032f * windmillRpmFactor) % 1.25f
        whalePhase = (whalePhase + dt * 0.42f) % twoPi

        stepWitchFlight(dt)
        stepPetals(dt)
        stepLanterns(dt)
        mood = resolvePreservedMood(SkySakuraMood.DAWN_BREEZE)
        return currentSnapshot()
    }

    private fun resolveWindmillRpm(intensity: BattleIntensity): Float {
        val baseTempo = when (intensity) {
            BattleIntensity.STANDOFF -> 0.85f
            BattleIntensity.SKIRMISH -> 1.35f
            BattleIntensity.CLIMAX -> 2.10f
            BattleIntensity.FINISHER -> 1.10f
        }
        val telemetryBoost = if (telemetryFeed.hasLiveTelemetry) {
            telemetryFeed.cpuRatio * 0.90f + telemetryFeed.netRatio * 0.70f
        } else {
            0f
        }
        val gust = if (gustBoostTimerSec > 0f) 0.55f else 0f
        val squall = if (squallTimerSec > 0f) 0.45f else 0f
        return (baseTempo + telemetryBoost + gust + squall).coerceIn(0.6f, 4.0f)
    }

    private fun resolvePreservedMood(fallback: SkySakuraMood): SkySakuraMood = when {
        squallTimerSec > 0f -> SkySakuraMood.MISTY_SQUALL
        lanternFestivalTimerSec > 0f -> SkySakuraMood.LANTERN_FESTIVAL
        whaleBreachTimerSec > 0f -> SkySakuraMood.WHALE_BREACH
        else -> fallback
    }

    private fun launchWhaleBreachAndWitch() {
        whaleBreachTimerSec = WHALE_BREACH_DURATION_SEC
        breachesCount += 1
        witchCooldownSec = rng.nextRange(9f, 16f)
        if (witchTimerSec <= 0f) {
            witchTimerSec = WITCH_FLIGHT_DURATION_SEC
        }
        mood = resolvePreservedMood(SkySakuraMood.WHALE_BREACH)
        repeat(4) {
            shakeSakuraPetal(if (it % 2 == 0) TheaterDeckSide.LEFT else TheaterDeckSide.RIGHT)
        }
    }

    private fun shakeSakuraPetal(side: TheaterDeckSide) {
        val idx = petalCursor
        petalCursor = (petalCursor + 1) % MAX_SAKURA_PETALS
        petalActive[idx] = true
        petalX[idx] = if (side == TheaterDeckSide.LEFT) {
            rng.nextRange(0.24f, 0.44f)
        } else {
            rng.nextRange(0.45f, 0.66f)
        }
        petalY[idx] = rng.nextRange(0.24f, 0.42f)
        petalVx[idx] = rng.nextRange(0.08f, 0.22f)
        petalVy[idx] = rng.nextRange(0.10f, 0.24f)
        petalRot[idx] = rng.nextRange(0f, 360f)
        petalTimer[idx] = PETAL_LIFETIME_SEC
        petalsShaken += 1
    }

    private fun spawnSkyLantern() {
        val idx = lanternCursor
        lanternCursor = (lanternCursor + 1) % MAX_SKY_LANTERNS
        lanternActive[idx] = true
        lanternX[idx] = rng.nextRange(0.14f, 0.86f)
        lanternY[idx] = rng.nextRange(0.56f, 0.78f)
        lanternVy[idx] = -rng.nextRange(0.14f, 0.26f)
        lanternScale[idx] = rng.nextRange(0.8f, 1.3f)
        lanternTimer[idx] = LANTERN_LIFETIME_SEC
    }

    private fun stepWitchFlight(dt: Float) {
        if (witchTimerSec > 0f) {
            witchTimerSec = (witchTimerSec - dt).coerceAtLeast(0f)
            return
        }
        witchCooldownSec -= dt
        if (witchCooldownSec <= 0f) {
            witchCooldownSec = rng.nextRange(9f, 16f)
            witchTimerSec = WITCH_FLIGHT_DURATION_SEC
        }
    }

    private fun stepPetals(dt: Float) {
        for (i in 0 until MAX_SAKURA_PETALS) {
            if (!petalActive[i]) continue
            petalTimer[i] = (petalTimer[i] - dt).coerceAtLeast(0f)
            if (petalTimer[i] <= 0f) {
                petalActive[i] = false
                continue
            }
            petalX[i] = (petalX[i] + petalVx[i] * windmillRpmFactor * dt).coerceIn(0.02f, 0.98f)
            petalY[i] = (petalY[i] + petalVy[i] * dt + sin(windmillAngleRad + i) * 0.02f * dt).coerceIn(0.04f, 0.96f)
            petalRot[i] = (petalRot[i] + dt * 110f) % 360f
        }
    }

    private fun stepLanterns(dt: Float) {
        for (i in 0 until MAX_SKY_LANTERNS) {
            if (!lanternActive[i]) continue
            lanternTimer[i] = (lanternTimer[i] - dt).coerceAtLeast(0f)
            if (lanternTimer[i] <= 0f) {
                lanternActive[i] = false
                continue
            }
            lanternY[i] = (lanternY[i] + lanternVy[i] * dt).coerceIn(0.04f, 0.96f)
        }
    }

    private fun buildPetalPoses(): List<FloatingPetalPose> = buildList(MAX_SAKURA_PETALS) {
        for (i in 0 until MAX_SAKURA_PETALS) {
            if (!petalActive[i]) continue
            val alpha = (petalTimer[i] / PETAL_LIFETIME_SEC).coerceIn(0f, 1f)
            add(FloatingPetalPose(petalX[i], petalY[i], petalRot[i], alpha))
        }
    }

    private fun buildLanternPoses(): List<SkyLanternPose> = buildList(MAX_SKY_LANTERNS) {
        for (i in 0 until MAX_SKY_LANTERNS) {
            if (!lanternActive[i]) continue
            val alpha = (lanternTimer[i] / LANTERN_LIFETIME_SEC).coerceIn(0f, 1f)
            add(SkyLanternPose(lanternX[i], lanternY[i], alpha, lanternScale[i]))
        }
    }
}
