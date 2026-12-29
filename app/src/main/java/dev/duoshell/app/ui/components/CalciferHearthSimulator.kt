/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import kotlin.math.PI
import kotlin.math.sin

internal const val MAX_HEARTH_SPARKS = 16
internal const val MAX_SPARK_MORSELS = 8

private const val DEFAULT_CALCIFER_SEED = 0x6A39E147C208B53DL
private const val CHOMP_DURATION_SEC = 0.42f
private const val SKILLET_TOSS_DURATION_SEC = 1.15f
private const val PORTAL_SPIN_DURATION_SEC = 0.65f
private const val RADIANT_HEART_DURATION_SEC = 2.00f
private const val DAMP_BLUE_DURATION_SEC = 1.35f
private const val MORSEL_FLIGHT_DURATION_SEC = 0.48f
private const val SPARK_LIFETIME_SEC = 0.95f

internal enum class CastlePortalColor {
    EMERALD_MEADOW,
    SKY_HAVEN,
    ROSE_GARDEN,
    STAR_VOID;

    fun next(): CastlePortalColor = entries[(ordinal + 1) % entries.size]
}

internal enum class CalciferMood {
    COZY_CRACKLE,
    MUNCHING_SPARKS,
    SKILLET_FEAST,
    RADIANT_HEART,
    DAMP_POUT
}

internal data class HearthSparkPose(
    val x: Float,
    val y: Float,
    val progress: Float,
    val isHeart: Boolean
)

internal data class SparkMorselPose(
    val x: Float,
    val y: Float,
    val progress: Float
)

internal data class CalciferHearthSnapshot(
    val flamePhase: Float = 0f,
    val flameScale: Float = 1f,
    val portalColor: CastlePortalColor = CastlePortalColor.EMERALD_MEADOW,
    val portalSpinProgress: Float = 0f,
    val mood: CalciferMood = CalciferMood.COZY_CRACKLE,
    val chompProgress: Float = 0f,
    val skilletTossProgress: Float = 0f,
    val radiantHeartProgress: Float = 0f,
    val dampBlueProgress: Float = 0f,
    val blinkClosed: Boolean = false,
    val sparks: List<HearthSparkPose> = emptyList(),
    val morsels: List<SparkMorselPose> = emptyList(),
    val morselsEaten: Int = 0,
    val breakfastsCooked: Int = 0
)

/**
 * Stateful pure-Kotlin simulation for the Howl-inspired Calcifer Cozy Hearth theater cartridge.
 */
internal class CalciferHearthSimulator(seed: Long = DEFAULT_CALCIFER_SEED) {
    private val rng = SplitMix64Rng(seed)

    private val sparkActive = BooleanArray(MAX_HEARTH_SPARKS)
    private val sparkX = FloatArray(MAX_HEARTH_SPARKS)
    private val sparkY = FloatArray(MAX_HEARTH_SPARKS)
    private val sparkVx = FloatArray(MAX_HEARTH_SPARKS)
    private val sparkVy = FloatArray(MAX_HEARTH_SPARKS)
    private val sparkTimer = FloatArray(MAX_HEARTH_SPARKS)
    private val sparkHeart = BooleanArray(MAX_HEARTH_SPARKS)
    private var sparkCursor = 0

    private val morselActive = BooleanArray(MAX_SPARK_MORSELS)
    private val morselStartX = FloatArray(MAX_SPARK_MORSELS)
    private val morselStartY = FloatArray(MAX_SPARK_MORSELS)
    private val morselTimer = FloatArray(MAX_SPARK_MORSELS)
    private var morselCursor = 0

    private var flamePhase: Float = 0f
    private var flameScale: Float = 1f
    private var portalColor: CastlePortalColor = CastlePortalColor.EMERALD_MEADOW
    private var portalSpinTimer: Float = 0f
    private var mood: CalciferMood = CalciferMood.COZY_CRACKLE
    private var chompTimer: Float = 0f
    private var skilletTossTimer: Float = 0f
    private var radiantHeartTimer: Float = 0f
    private var dampBlueTimer: Float = 0f
    private var blinkCycleSec: Float = rng.nextRange(0f, 1.5f)
    private var morselsEaten: Int = 0
    private var breakfastsCooked: Int = 0
    private var ambientSparkAccum: Float = 0f
    private var nextMorselLeft: Boolean = true

    fun currentSnapshot(): CalciferHearthSnapshot = CalciferHearthSnapshot(
        flamePhase = flamePhase,
        flameScale = flameScale,
        portalColor = portalColor,
        portalSpinProgress = (portalSpinTimer / PORTAL_SPIN_DURATION_SEC).coerceIn(0f, 1f),
        mood = mood,
        chompProgress = (chompTimer / CHOMP_DURATION_SEC).coerceIn(0f, 1f),
        skilletTossProgress = (skilletTossTimer / SKILLET_TOSS_DURATION_SEC).coerceIn(0f, 1f),
        radiantHeartProgress = (radiantHeartTimer / RADIANT_HEART_DURATION_SEC).coerceIn(0f, 1f),
        dampBlueProgress = (dampBlueTimer / DAMP_BLUE_DURATION_SEC).coerceIn(0f, 1f),
        blinkClosed = blinkCycleSec > 3.45f && dampBlueTimer <= 0f,
        sparks = buildSparkPoses(),
        morsels = buildMorselPoses(),
        morselsEaten = morselsEaten,
        breakfastsCooked = breakfastsCooked
    )

    fun recordTerminalUpdate() {
        spawnSpark(isHeart = radiantHeartTimer > 0f)
        if (rng.chance(0.42f)) {
            val side = if (nextMorselLeft) TheaterDeckSide.LEFT else TheaterDeckSide.RIGHT
            nextMorselLeft = !nextMorselLeft
            tossSparkMorsel(side)
        }
        mood = resolvePreservedMood(CalciferMood.COZY_CRACKLE)
    }

    fun triggerTapBoost() {
        dampBlueTimer = 0f
        skilletTossTimer = SKILLET_TOSS_DURATION_SEC
        breakfastsCooked += 1
        mood = resolvePreservedMood(CalciferMood.SKILLET_FEAST)
        repeat(4) { spawnSpark(isHeart = radiantHeartTimer > 0f) }
    }

    fun recordKeyImpulse(impulse: TheaterKeyImpulse) {
        when (impulse.kind) {
            TheaterKeyImpulseKind.HEAVY_ENTER -> {
                dampBlueTimer = 0f
                skilletTossTimer = SKILLET_TOSS_DURATION_SEC
                breakfastsCooked += 1
                mood = resolvePreservedMood(CalciferMood.SKILLET_FEAST)
                repeat(3) { spawnSpark(isHeart = true) }
            }
            TheaterKeyImpulseKind.LAYER_SHIFT -> {
                portalColor = portalColor.next()
                portalSpinTimer = PORTAL_SPIN_DURATION_SEC
                tossSparkMorsel(impulse.side)
                mood = resolvePreservedMood(CalciferMood.MUNCHING_SPARKS)
            }
            TheaterKeyImpulseKind.INTERRUPT_PARRY -> {
                dampBlueTimer = 0f
                mood = resolvePreservedMood(CalciferMood.COZY_CRACKLE)
                repeat(2) { spawnSpark(isHeart = false) }
            }
            TheaterKeyImpulseKind.TAP_STRIKE -> {
                tossSparkMorsel(impulse.side)
                mood = resolvePreservedMood(CalciferMood.MUNCHING_SPARKS)
            }
        }
    }

    fun recordTerminalTone(tone: TerminalToneHint) {
        when (tone) {
            TerminalToneHint.SUCCESS_SURGE -> {
                dampBlueTimer = 0f
                radiantHeartTimer = RADIANT_HEART_DURATION_SEC
                mood = CalciferMood.RADIANT_HEART
                repeat(5) { spawnSpark(isHeart = true) }
            }
            TerminalToneHint.ERROR_SURGE -> {
                radiantHeartTimer = 0f
                dampBlueTimer = DAMP_BLUE_DURATION_SEC
                mood = CalciferMood.DAMP_POUT
            }
            TerminalToneHint.NEUTRAL -> Unit
        }
    }

    fun step(deltaSec: Float, snapshot: BattleTempoSnapshot): CalciferHearthSnapshot {
        if (!deltaSec.isFinite() || deltaSec <= 0f) return currentSnapshot()
        val dt = deltaSec.coerceIn(0f, 0.25f)

        chompTimer = (chompTimer - dt).coerceAtLeast(0f)
        skilletTossTimer = (skilletTossTimer - dt).coerceAtLeast(0f)
        portalSpinTimer = (portalSpinTimer - dt).coerceAtLeast(0f)
        radiantHeartTimer = (radiantHeartTimer - dt).coerceAtLeast(0f)
        dampBlueTimer = (dampBlueTimer - dt).coerceAtLeast(0f)

        val pace = when (snapshot.intensity) {
            BattleIntensity.STANDOFF -> 1.0f
            BattleIntensity.SKIRMISH -> 1.45f
            BattleIntensity.CLIMAX -> 2.15f
            BattleIntensity.FINISHER -> 1.25f
        }
        val twoPi = (PI * 2.0).toFloat()
        flamePhase = (flamePhase + dt * 6.2f * pace) % twoPi
        blinkCycleSec = (blinkCycleSec + dt) % 3.65f

        val baseScale = when {
            dampBlueTimer > 0f -> 0.56f
            skilletTossTimer > 0f -> 1.24f
            chompTimer > 0f -> 1.15f
            snapshot.intensity == BattleIntensity.CLIMAX -> 1.18f
            else -> 1.0f
        }
        flameScale += (baseScale - flameScale) * (dt * 8f).coerceIn(0f, 1f)

        ambientSparkAccum += dt * (1.8f * pace)
        if (ambientSparkAccum >= 1f) {
            ambientSparkAccum -= 1f
            spawnSpark(isHeart = radiantHeartTimer > 0f)
        }

        stepMorsels(dt)
        stepSparks(dt)
        settleMoodAfterTimers()
        return currentSnapshot()
    }

    private fun resolvePreservedMood(fallback: CalciferMood): CalciferMood = when {
        dampBlueTimer > 0f -> CalciferMood.DAMP_POUT
        radiantHeartTimer > 0f -> CalciferMood.RADIANT_HEART
        skilletTossTimer > 0f -> CalciferMood.SKILLET_FEAST
        else -> fallback
    }

    private fun settleMoodAfterTimers() {
        if (dampBlueTimer > 0f) {
            mood = CalciferMood.DAMP_POUT
        } else if (radiantHeartTimer > 0f) {
            mood = CalciferMood.RADIANT_HEART
        } else if (skilletTossTimer > 0f) {
            mood = CalciferMood.SKILLET_FEAST
        } else if (chompTimer > 0f) {
            mood = CalciferMood.MUNCHING_SPARKS
        } else {
            mood = CalciferMood.COZY_CRACKLE
        }
    }

    private fun tossSparkMorsel(side: TheaterDeckSide) {
        val idx = morselCursor
        morselCursor = (morselCursor + 1) % MAX_SPARK_MORSELS
        morselActive[idx] = true
        morselStartX[idx] = if (side == TheaterDeckSide.LEFT) {
            rng.nextRange(0.14f, 0.28f)
        } else {
            rng.nextRange(0.72f, 0.86f)
        }
        morselStartY[idx] = rng.nextRange(0.74f, 0.86f)
        morselTimer[idx] = MORSEL_FLIGHT_DURATION_SEC
    }

    private fun spawnSpark(isHeart: Boolean) {
        val idx = sparkCursor
        sparkCursor = (sparkCursor + 1) % MAX_HEARTH_SPARKS
        sparkActive[idx] = true
        sparkX[idx] = rng.nextRange(0.42f, 0.58f)
        sparkY[idx] = rng.nextRange(0.46f, 0.62f)
        sparkVx[idx] = rng.nextRange(-0.12f, 0.12f)
        sparkVy[idx] = -rng.nextRange(0.28f, 0.54f)
        sparkTimer[idx] = SPARK_LIFETIME_SEC
        sparkHeart[idx] = isHeart
    }

    private fun stepMorsels(dt: Float) {
        for (i in 0 until MAX_SPARK_MORSELS) {
            if (!morselActive[i]) continue
            morselTimer[i] = (morselTimer[i] - dt).coerceAtLeast(0f)
            if (morselTimer[i] <= 0f) {
                morselActive[i] = false
                chompTimer = CHOMP_DURATION_SEC
                morselsEaten += 1
                spawnSpark(isHeart = radiantHeartTimer > 0f)
            }
        }
    }

    private fun stepSparks(dt: Float) {
        for (i in 0 until MAX_HEARTH_SPARKS) {
            if (!sparkActive[i]) continue
            sparkTimer[i] = (sparkTimer[i] - dt).coerceAtLeast(0f)
            if (sparkTimer[i] <= 0f) {
                sparkActive[i] = false
                continue
            }
            sparkX[i] = (sparkX[i] + sparkVx[i] * dt).coerceIn(0.10f, 0.90f)
            sparkY[i] = (sparkY[i] + sparkVy[i] * dt).coerceIn(0.08f, 0.90f)
        }
    }

    private fun buildMorselPoses(): List<SparkMorselPose> = buildList(MAX_SPARK_MORSELS) {
        for (i in 0 until MAX_SPARK_MORSELS) {
            if (!morselActive[i]) continue
            val t = (1f - morselTimer[i] / MORSEL_FLIGHT_DURATION_SEC).coerceIn(0f, 1f)
            val arc = sin(t * PI).toFloat() * 0.18f
            val x = morselStartX[i] + (0.50f - morselStartX[i]) * t
            val y = morselStartY[i] + (0.58f - morselStartY[i]) * t - arc
            add(SparkMorselPose(x = x, y = y, progress = t))
        }
    }

    private fun buildSparkPoses(): List<HearthSparkPose> = buildList(MAX_HEARTH_SPARKS) {
        for (i in 0 until MAX_HEARTH_SPARKS) {
            if (!sparkActive[i]) continue
            val p = (1f - sparkTimer[i] / SPARK_LIFETIME_SEC).coerceIn(0f, 1f)
            add(HearthSparkPose(x = sparkX[i], y = sparkY[i], progress = p, isHeart = sparkHeart[i]))
        }
    }
}
