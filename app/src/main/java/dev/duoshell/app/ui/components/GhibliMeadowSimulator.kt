/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

internal const val MAX_KONPEITO_CANDIES = 12
internal const val MAX_DANDELION_SEEDS = 10
internal const val SOOT_SPRITE_COUNT = 5

private const val DEFAULT_GHIBLI_SEED = 0x5E28A14C7D0396B1L
private const val TRAIN_DURATION_SEC = 5.4f
private const val RAINBOW_DURATION_SEC = 2.2f
private const val STARTLE_DURATION_SEC = 1.4f
private const val SKY_CYCLE_DURATION_SEC = 75f
private const val HOLD_CANDY_DURATION_SEC = 2.4f

internal enum class GhibliSkyPhase {
    DAYLIGHT_CUMULUS,
    SUNSET_AMBER,
    STARRY_FIREFLY
}

internal data class KonpeitoCandyPose(
    val x: Float,
    val y: Float,
    val hueIndex: Int,
    val bounceProgress: Float
)

internal data class DandelionSeedPose(
    val x: Float,
    val y: Float,
    val phase: Float,
    val scale: Float
)

internal data class SootSpritePose(
    val x: Float,
    val y: Float,
    val hopPhase: Float,
    val blinkClosed: Boolean,
    val holdingCandyHue: Int
)

internal data class GhibliMeadowSnapshot(
    val skyCyclePhase: Float = 0.08f,
    val skyPhase: GhibliSkyPhase = GhibliSkyPhase.DAYLIGHT_CUMULUS,
    val breezePhase: Float = 0f,
    val cloudScroll: Float = 0f,
    val trainActive: Boolean = false,
    val trainProgress: Float = 0f,
    val rainbowProgress: Float = 0f,
    val startleProgress: Float = 0f,
    val sootSprites: List<SootSpritePose> = emptyList(),
    val candies: List<KonpeitoCandyPose> = emptyList(),
    val seeds: List<DandelionSeedPose> = emptyList(),
    val candiesCaught: Int = 0,
    val trainsPassed: Int = 0
)

/**
 * Stateful pure-Kotlin simulation for the Ghibli Wind Hill & Sea Train theater cartridge.
 * Uses fixed-capacity primitive arrays so rapid typing produces zero per-frame allocations.
 */
internal class GhibliMeadowSimulator(seed: Long = DEFAULT_GHIBLI_SEED) {
    private val rng = SplitMix64Rng(seed)

    private val candyActive = BooleanArray(MAX_KONPEITO_CANDIES)
    private val candyX = FloatArray(MAX_KONPEITO_CANDIES)
    private val candyY = FloatArray(MAX_KONPEITO_CANDIES)
    private val candyVy = FloatArray(MAX_KONPEITO_CANDIES)
    private val candyHue = IntArray(MAX_KONPEITO_CANDIES)
    private val candyBounce = FloatArray(MAX_KONPEITO_CANDIES)
    private var candyCursor = 0

    private val seedX = FloatArray(MAX_DANDELION_SEEDS) { rng.nextRange(0.05f, 0.95f) }
    private val seedY = FloatArray(MAX_DANDELION_SEEDS) { rng.nextRange(0.18f, 0.72f) }
    private val seedPhase = FloatArray(MAX_DANDELION_SEEDS) { rng.nextRange(0f, 6.28f) }
    private val seedScale = FloatArray(MAX_DANDELION_SEEDS) { rng.nextRange(0.75f, 1.30f) }

    private val sootX = FloatArray(SOOT_SPRITE_COUNT) { 0.18f + it * 0.16f }
    private val sootTargetX = FloatArray(SOOT_SPRITE_COUNT) { 0.18f + it * 0.16f }
    private val sootHopPhase = FloatArray(SOOT_SPRITE_COUNT) { rng.nextRange(0f, 6.28f) }
    private val sootBlinkTimer = FloatArray(SOOT_SPRITE_COUNT) { rng.nextRange(0.4f, 3.2f) }
    private val sootHoldHue = IntArray(SOOT_SPRITE_COUNT) { -1 }
    private val sootHoldTimer = FloatArray(SOOT_SPRITE_COUNT)

    private var skyCyclePhase: Float = 0.08f
    private var breezePhase: Float = 0f
    private var cloudScroll: Float = 0f
    private var trainTimerSec: Float = 0f
    private var rainbowTimerSec: Float = 0f
    private var startleTimerSec: Float = 0f
    private var candiesCaught: Int = 0
    private var trainsPassed: Int = 0
    private var nextCandyLeft: Boolean = true

    fun currentSnapshot(): GhibliMeadowSnapshot = GhibliMeadowSnapshot(
        skyCyclePhase = skyCyclePhase,
        skyPhase = resolveSkyPhase(skyCyclePhase),
        breezePhase = breezePhase,
        cloudScroll = cloudScroll,
        trainActive = trainTimerSec > 0f,
        trainProgress = if (trainTimerSec > 0f) {
            (1f - trainTimerSec / TRAIN_DURATION_SEC).coerceIn(0f, 1f)
        } else {
            0f
        },
        rainbowProgress = (rainbowTimerSec / RAINBOW_DURATION_SEC).coerceIn(0f, 1f),
        startleProgress = (startleTimerSec / STARTLE_DURATION_SEC).coerceIn(0f, 1f),
        sootSprites = buildSootPoses(),
        candies = buildCandyPoses(),
        seeds = buildSeedPoses(),
        candiesCaught = candiesCaught,
        trainsPassed = trainsPassed
    )

    fun recordTerminalUpdate() {
        cloudScroll = (cloudScroll + 0.015f) % 1f
        breezePhase = (breezePhase + 0.25f) % (PI * 2.0).toFloat()
        if (rng.chance(0.32f)) {
            val side = if (nextCandyLeft) TheaterDeckSide.LEFT else TheaterDeckSide.RIGHT
            nextCandyLeft = !nextCandyLeft
            spawnKonpeitoCandy(side)
        }
    }

    fun triggerTapBoost() {
        launchSeaTrain()
        repeat(2) {
            spawnKonpeitoCandy(if (it == 0) TheaterDeckSide.LEFT else TheaterDeckSide.RIGHT)
        }
    }

    fun recordKeyImpulse(impulse: TheaterKeyImpulse) {
        when (impulse.kind) {
            TheaterKeyImpulseKind.HEAVY_ENTER -> {
                launchSeaTrain()
                spawnKonpeitoCandy(impulse.side)
            }
            TheaterKeyImpulseKind.INTERRUPT_PARRY -> scatterSootSprites()
            TheaterKeyImpulseKind.TAP_STRIKE,
            TheaterKeyImpulseKind.LAYER_SHIFT -> spawnKonpeitoCandy(impulse.side)
        }
    }

    fun recordTerminalTone(tone: TerminalToneHint) {
        when (tone) {
            TerminalToneHint.SUCCESS_SURGE -> {
                startleTimerSec = 0f
                rainbowTimerSec = RAINBOW_DURATION_SEC
            }
            TerminalToneHint.ERROR_SURGE -> {
                startleTimerSec = STARTLE_DURATION_SEC
                scatterSootSprites()
            }
            TerminalToneHint.NEUTRAL -> Unit
        }
    }

    fun step(deltaSec: Float, snapshot: BattleTempoSnapshot): GhibliMeadowSnapshot {
        if (!deltaSec.isFinite() || deltaSec <= 0f) return currentSnapshot()
        val dt = deltaSec.coerceIn(0f, 0.25f)

        val tempoMul = when (snapshot.intensity) {
            BattleIntensity.STANDOFF -> 0.85f
            BattleIntensity.SKIRMISH -> 1.35f
            BattleIntensity.CLIMAX -> 1.85f
            BattleIntensity.FINISHER -> 1.15f
        }
        skyCyclePhase = (skyCyclePhase + dt / SKY_CYCLE_DURATION_SEC) % 1f
        breezePhase = (breezePhase + dt * 2.4f * tempoMul) % (PI * 2.0).toFloat()
        cloudScroll = (cloudScroll + dt * 0.03f * tempoMul) % 1f

        rainbowTimerSec = (rainbowTimerSec - dt).coerceAtLeast(0f)
        startleTimerSec = (startleTimerSec - dt).coerceAtLeast(0f)
        stepTrain(dt)
        stepCandies(dt)
        stepSootSprites(dt, tempoMul)
        stepDandelionSeeds(dt, tempoMul)
        return currentSnapshot()
    }

    private fun resolveSkyPhase(cycle: Float): GhibliSkyPhase = when {
        cycle < 0.42f -> GhibliSkyPhase.DAYLIGHT_CUMULUS
        cycle < 0.72f -> GhibliSkyPhase.SUNSET_AMBER
        else -> GhibliSkyPhase.STARRY_FIREFLY
    }

    private fun launchSeaTrain() {
        if (trainTimerSec <= 0f) {
            trainsPassed += 1
        }
        trainTimerSec = TRAIN_DURATION_SEC
    }

    private fun spawnKonpeitoCandy(side: TheaterDeckSide) {
        val idx = candyCursor
        candyCursor = (candyCursor + 1) % MAX_KONPEITO_CANDIES
        candyActive[idx] = true
        candyX[idx] = if (side == TheaterDeckSide.LEFT) {
            rng.nextRange(0.14f, 0.46f)
        } else {
            rng.nextRange(0.54f, 0.86f)
        }
        candyY[idx] = rng.nextRange(0.16f, 0.28f)
        candyVy[idx] = rng.nextRange(0.28f, 0.42f)
        candyHue[idx] = (candyHue[idx] + idx + 1) % 5
        candyBounce[idx] = 0f
    }

    private fun scatterSootSprites() {
        for (i in 0 until SOOT_SPRITE_COUNT) {
            val baseX = 0.14f + i * 0.18f
            val dir = if (i % 2 == 0) -0.08f else 0.08f
            sootTargetX[i] = (baseX + dir).coerceIn(0.10f, 0.90f)
        }
    }

    private fun stepTrain(dt: Float) {
        if (trainTimerSec <= 0f) return
        trainTimerSec = (trainTimerSec - dt).coerceAtLeast(0f)
    }

    private fun stepCandies(dt: Float) {
        for (i in 0 until MAX_KONPEITO_CANDIES) {
            if (!candyActive[i]) continue
            candyY[i] += candyVy[i] * dt
            candyVy[i] += 0.45f * dt
            val groundY = resolveHillSurfaceY(candyX[i])
            if (candyY[i] >= groundY) {
                candyY[i] = groundY
                candyBounce[i] = (candyBounce[i] + dt * 2.2f).coerceAtMost(1f)
            }
            if (candyBounce[i] >= 1f && !tryClaimCandyBySoot(i)) {
                candyActive[i] = false
            }
        }
    }

    private fun tryClaimCandyBySoot(candyIdx: Int): Boolean {
        var nearestIdx = -1
        var bestDist = 0.22f
        for (s in 0 until SOOT_SPRITE_COUNT) {
            val dist = abs(sootX[s] - candyX[candyIdx])
            if (dist < bestDist) {
                bestDist = dist
                nearestIdx = s
            }
        }
        if (nearestIdx < 0) return false
        candyActive[candyIdx] = false
        sootHoldHue[nearestIdx] = candyHue[candyIdx]
        sootHoldTimer[nearestIdx] = HOLD_CANDY_DURATION_SEC
        candiesCaught += 1
        return true
    }

    private fun stepSootSprites(dt: Float, tempoMul: Float) {
        val twoPi = (PI * 2.0).toFloat()
        for (i in 0 until SOOT_SPRITE_COUNT) {
            sootHopPhase[i] = (sootHopPhase[i] + dt * 4.2f * tempoMul) % twoPi
            sootBlinkTimer[i] = (sootBlinkTimer[i] + dt) % 3.5f
            if (sootHoldTimer[i] > 0f) {
                sootHoldTimer[i] = (sootHoldTimer[i] - dt).coerceAtLeast(0f)
                if (sootHoldTimer[i] <= 0f) {
                    sootHoldHue[i] = -1
                }
            }
            updateSootTarget(i)
            val stepMove = (sootTargetX[i] - sootX[i]) * (dt * 3.8f).coerceIn(0f, 1f)
            sootX[i] = (sootX[i] + stepMove).coerceIn(0.08f, 0.92f)
        }
    }

    private fun updateSootTarget(spriteIndex: Int) {
        var bestCandyDist = 0.32f
        var bestCandyX = -1f
        for (c in 0 until MAX_KONPEITO_CANDIES) {
            if (!candyActive[c]) continue
            val d = abs(candyX[c] - sootX[spriteIndex])
            if (d < bestCandyDist) {
                bestCandyDist = d
                bestCandyX = candyX[c]
            }
        }
        sootTargetX[spriteIndex] = if (bestCandyX >= 0f) {
            bestCandyX
        } else {
            (0.18f + spriteIndex * 0.16f + sin(breezePhase * 0.4f + spriteIndex) * 0.04f)
                .coerceIn(0.10f, 0.90f)
        }
    }

    private fun stepDandelionSeeds(dt: Float, tempoMul: Float) {
        val twoPi = (PI * 2.0).toFloat()
        for (i in 0 until MAX_DANDELION_SEEDS) {
            seedPhase[i] = (seedPhase[i] + dt * 1.9f * tempoMul) % twoPi
            seedX[i] += dt * 0.075f * tempoMul
            seedY[i] -= dt * 0.018f * tempoMul + sin(seedPhase[i]) * dt * 0.025f
            if (seedX[i] > 1.04f || seedY[i] < 0.06f) {
                seedX[i] = -0.04f
                seedY[i] = rng.nextRange(0.24f, 0.72f)
            }
        }
    }

    private fun resolveHillSurfaceY(normX: Float): Float = 0.80f - sin(normX * PI).toFloat() * 0.06f

    private fun buildSootPoses(): List<SootSpritePose> = List(SOOT_SPRITE_COUNT) { i ->
        val ground = resolveHillSurfaceY(sootX[i])
        val hopOffset = abs(sin(sootHopPhase[i])) * 0.04f
        SootSpritePose(
            x = sootX[i],
            y = ground - hopOffset,
            hopPhase = sootHopPhase[i],
            blinkClosed = sootBlinkTimer[i] > 3.32f && startleTimerSec <= 0f,
            holdingCandyHue = sootHoldHue[i]
        )
    }

    private fun buildCandyPoses(): List<KonpeitoCandyPose> = buildList(MAX_KONPEITO_CANDIES) {
        for (i in 0 until MAX_KONPEITO_CANDIES) {
            if (!candyActive[i]) continue
            add(
                KonpeitoCandyPose(
                    x = candyX[i],
                    y = candyY[i],
                    hueIndex = candyHue[i],
                    bounceProgress = candyBounce[i]
                )
            )
        }
    }

    private fun buildSeedPoses(): List<DandelionSeedPose> = List(MAX_DANDELION_SEEDS) { i ->
        DandelionSeedPose(
            x = seedX[i],
            y = seedY[i],
            phase = seedPhase[i],
            scale = seedScale[i]
        )
    }
}
