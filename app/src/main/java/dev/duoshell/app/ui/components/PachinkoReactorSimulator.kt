/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

internal const val MAX_PACHINKO_BALLS = 24
internal const val PACHINKO_PEG_COUNT = 18

private const val DEFAULT_PACHINKO_SEED = 0x51B2C3D4E5F60718L
private const val PACHINKO_SUBSTEP_SEC = 0.016f
private const val PACHINKO_GRAVITY = 0.96f
private const val PACHINKO_PEG_RADIUS = 0.032f
private const val PACHINKO_CHAMBER_LEFT = 0.06f
private const val PACHINKO_CHAMBER_RIGHT = 0.94f
private const val PACHINKO_FLOOR_Y = 0.90f
private const val FLIPPER_KICK_DURATION_SEC = 0.24f
private const val OVERLOAD_FLASH_DURATION_SEC = 0.70f
private const val PEG_FLASH_DURATION_SEC = 0.28f

private val PEG_NORM_X = floatArrayOf(
    0.20f, 0.40f, 0.60f, 0.80f,
    0.13f, 0.31f, 0.50f, 0.69f, 0.87f,
    0.20f, 0.40f, 0.60f, 0.80f,
    0.13f, 0.31f, 0.50f, 0.69f, 0.87f
)

private val PEG_NORM_Y = floatArrayOf(
    0.24f, 0.24f, 0.24f, 0.24f,
    0.38f, 0.38f, 0.38f, 0.38f, 0.38f,
    0.52f, 0.52f, 0.52f, 0.52f,
    0.66f, 0.66f, 0.66f, 0.66f, 0.66f
)

internal fun pachinkoPegX(index: Int): Float = PEG_NORM_X[index.coerceIn(0, PACHINKO_PEG_COUNT - 1)]

internal fun pachinkoPegY(index: Int): Float = PEG_NORM_Y[index.coerceIn(0, PACHINKO_PEG_COUNT - 1)]

internal data class PachinkoBallPose(val x: Float, val y: Float, val hueKind: Int)

internal data class PachinkoReactorSnapshot(
    val balls: List<PachinkoBallPose> = emptyList(),
    val leftFlipperKick: Float = 0f,
    val rightFlipperKick: Float = 0f,
    val coreCharge: Float = 0f,
    val overloadFlash: Float = 0f,
    val totalScore: Int = 0,
    val lastHitPegIndex: Int = -1,
    val pegFlashProgress: Float = 0f
)

/**
 * Fixed-capacity 2D physics simulation for the Neon Pachinko Reactor cartridge.
 * Uses preallocated primitive arrays internally so simulation steps incur zero heap allocations.
 */
internal class PachinkoReactorSimulator(seed: Long = DEFAULT_PACHINKO_SEED) {
    private val rng = SplitMix64Rng(seed)

    private val ballActive = BooleanArray(MAX_PACHINKO_BALLS)
    private val ballX = FloatArray(MAX_PACHINKO_BALLS)
    private val ballY = FloatArray(MAX_PACHINKO_BALLS)
    private val ballVx = FloatArray(MAX_PACHINKO_BALLS)
    private val ballVy = FloatArray(MAX_PACHINKO_BALLS)
    private val ballHue = IntArray(MAX_PACHINKO_BALLS)

    private var recycleCursor: Int = 0
    private var leftFlipperTimerSec: Float = 0f
    private var rightFlipperTimerSec: Float = 0f
    private var coreCharge: Float = 0f
    private var overloadTimerSec: Float = 0f
    private var totalScore: Int = 0
    private var lastHitPegIndex: Int = -1
    private var pegFlashTimerSec: Float = 0f
    private var autoDropAccumulatorSec: Float = 0f

    fun currentSnapshot(): PachinkoReactorSnapshot {
        val activeBalls = ArrayList<PachinkoBallPose>(MAX_PACHINKO_BALLS)
        for (idx in 0 until MAX_PACHINKO_BALLS) {
            if (ballActive[idx]) {
                activeBalls += PachinkoBallPose(ballX[idx], ballY[idx], ballHue[idx])
            }
        }
        return PachinkoReactorSnapshot(
            balls = activeBalls,
            leftFlipperKick = (leftFlipperTimerSec / FLIPPER_KICK_DURATION_SEC).coerceIn(0f, 1f),
            rightFlipperKick = (rightFlipperTimerSec / FLIPPER_KICK_DURATION_SEC).coerceIn(0f, 1f),
            coreCharge = coreCharge,
            overloadFlash = (overloadTimerSec / OVERLOAD_FLASH_DURATION_SEC).coerceIn(0f, 1f),
            totalScore = totalScore,
            lastHitPegIndex = lastHitPegIndex,
            pegFlashProgress = (pegFlashTimerSec / PEG_FLASH_DURATION_SEC).coerceIn(0f, 1f)
        )
    }

    fun recordTerminalUpdate() {
        spawnBall(xNorm = rng.nextRange(0.28f, 0.72f), hueKind = 0)
    }

    fun triggerTapBoost() {
        leftFlipperTimerSec = FLIPPER_KICK_DURATION_SEC
        rightFlipperTimerSec = FLIPPER_KICK_DURATION_SEC
        kickLowerFlipper(isLeft = true)
        kickLowerFlipper(isLeft = false)
        spawnBall(xNorm = 0.36f, hueKind = 1)
        spawnBall(xNorm = 0.64f, hueKind = 1)
    }

    fun recordKeyImpulse(impulse: TheaterKeyImpulse) {
        when (impulse.kind) {
            TheaterKeyImpulseKind.HEAVY_ENTER -> {
                leftFlipperTimerSec = FLIPPER_KICK_DURATION_SEC
                rightFlipperTimerSec = FLIPPER_KICK_DURATION_SEC
                kickLowerFlipper(isLeft = true)
                kickLowerFlipper(isLeft = false)
                repeat(3) { idx ->
                    spawnBall(xNorm = 0.36f + idx * 0.14f, hueKind = 1)
                }
            }
            TheaterKeyImpulseKind.INTERRUPT_PARRY -> applyMagneticUpdraft()
            TheaterKeyImpulseKind.TAP_STRIKE,
            TheaterKeyImpulseKind.LAYER_SHIFT -> {
                if (impulse.side == TheaterDeckSide.LEFT) {
                    leftFlipperTimerSec = FLIPPER_KICK_DURATION_SEC
                    kickLowerFlipper(isLeft = true)
                    spawnBall(xNorm = rng.nextRange(0.18f, 0.48f), hueKind = 0)
                } else {
                    rightFlipperTimerSec = FLIPPER_KICK_DURATION_SEC
                    kickLowerFlipper(isLeft = false)
                    spawnBall(xNorm = rng.nextRange(0.52f, 0.82f), hueKind = 0)
                }
            }
        }
    }

    fun recordTerminalTone(tone: TerminalToneHint) {
        when (tone) {
            TerminalToneHint.ERROR_SURGE -> {
                spawnBall(xNorm = rng.nextRange(0.25f, 0.45f), hueKind = 2)
                spawnBall(xNorm = rng.nextRange(0.55f, 0.75f), hueKind = 2)
            }
            TerminalToneHint.SUCCESS_SURGE -> addCoreEnergy(0.25f)
            TerminalToneHint.NEUTRAL -> Unit
        }
    }

    fun step(deltaSec: Float, snapshot: BattleTempoSnapshot): PachinkoReactorSnapshot {
        if (!deltaSec.isFinite() || deltaSec <= 0f) return currentSnapshot()
        var remaining = deltaSec.coerceIn(0f, 0.25f)

        advanceTimers(remaining)
        maybeAutoSpawn(remaining, snapshot.intensity)
        while (remaining > 0.0005f) {
            val subDt = min(remaining, PACHINKO_SUBSTEP_SEC)
            stepPhysicsSubstep(subDt)
            remaining -= subDt
        }
        return currentSnapshot()
    }

    private fun advanceTimers(dt: Float) {
        leftFlipperTimerSec = (leftFlipperTimerSec - dt).coerceAtLeast(0f)
        rightFlipperTimerSec = (rightFlipperTimerSec - dt).coerceAtLeast(0f)
        overloadTimerSec = (overloadTimerSec - dt).coerceAtLeast(0f)
        pegFlashTimerSec = (pegFlashTimerSec - dt).coerceAtLeast(0f)
        if (pegFlashTimerSec == 0f) {
            lastHitPegIndex = -1
        }
    }

    private fun maybeAutoSpawn(dt: Float, intensity: BattleIntensity) {
        autoDropAccumulatorSec += dt
        val interval = when (intensity) {
            BattleIntensity.STANDOFF -> 0.90f
            BattleIntensity.SKIRMISH -> 0.42f
            BattleIntensity.CLIMAX -> 0.22f
            BattleIntensity.FINISHER -> 0.55f
        }
        if (autoDropAccumulatorSec >= interval) {
            autoDropAccumulatorSec -= interval
            val hue = if (intensity == BattleIntensity.CLIMAX) 1 else 0
            spawnBall(xNorm = rng.nextRange(0.22f, 0.78f), hueKind = hue)
        }
    }

    private fun stepPhysicsSubstep(dt: Float) {
        for (i in 0 until MAX_PACHINKO_BALLS) {
            if (!ballActive[i]) continue
            ballVy[i] += PACHINKO_GRAVITY * dt
            ballX[i] += ballVx[i] * dt
            ballY[i] += ballVy[i] * dt
            constrainChamberWalls(i)
            resolvePegBounces(i)
            resolveGateCapture(i)
        }
    }

    private fun constrainChamberWalls(idx: Int) {
        if (ballX[idx] < PACHINKO_CHAMBER_LEFT) {
            ballX[idx] = PACHINKO_CHAMBER_LEFT
            ballVx[idx] = kotlin.math.abs(ballVx[idx]) * 0.78f
        } else if (ballX[idx] > PACHINKO_CHAMBER_RIGHT) {
            ballX[idx] = PACHINKO_CHAMBER_RIGHT
            ballVx[idx] = -kotlin.math.abs(ballVx[idx]) * 0.78f
        }
        if (ballY[idx] < 0.08f) {
            ballY[idx] = 0.08f
            ballVy[idx] = kotlin.math.abs(ballVy[idx]) * 0.6f
        }
    }

    private fun resolvePegBounces(idx: Int) {
        val bx = ballX[idx]
        val by = ballY[idx]
        for (p in 0 until PACHINKO_PEG_COUNT) {
            val dx = bx - PEG_NORM_X[p]
            val dy = by - PEG_NORM_Y[p]
            val dist = hypot(dx, dy)
            if (dist < PACHINKO_PEG_RADIUS && dist > 0.0001f) {
                val nx = dx / dist
                val ny = dy / dist
                ballX[idx] = PEG_NORM_X[p] + nx * PACHINKO_PEG_RADIUS
                ballY[idx] = PEG_NORM_Y[p] + ny * PACHINKO_PEG_RADIUS
                val dot = ballVx[idx] * nx + ballVy[idx] * ny
                if (dot < 0f) {
                    ballVx[idx] = (ballVx[idx] - 1.72f * dot * nx) + rng.nextRange(-0.08f, 0.08f)
                    ballVy[idx] = max(-0.55f, (ballVy[idx] - 1.72f * dot * ny))
                }
                lastHitPegIndex = p
                pegFlashTimerSec = PEG_FLASH_DURATION_SEC
                break
            }
        }
    }

    private fun resolveGateCapture(idx: Int) {
        if (ballY[idx] < PACHINKO_FLOOR_Y) return
        val gate = (((ballX[idx] - PACHINKO_CHAMBER_LEFT) / (PACHINKO_CHAMBER_RIGHT - PACHINKO_CHAMBER_LEFT)) * 5f)
            .toInt()
            .coerceIn(0, 4)
        ballActive[idx] = false
        when (gate) {
            2 -> {
                totalScore += 50
                addCoreEnergy(0.34f)
            }
            1, 3 -> {
                totalScore += 25
                addCoreEnergy(0.18f)
            }
            else -> {
                totalScore += 10
                addCoreEnergy(0.10f)
            }
        }
    }

    private fun addCoreEnergy(delta: Float) {
        coreCharge += delta
        if (coreCharge >= 1f) {
            coreCharge = 0f
            overloadTimerSec = OVERLOAD_FLASH_DURATION_SEC
            for (i in 0..4) {
                spawnBall(xNorm = 0.24f + i * 0.13f, hueKind = 1)
            }
        }
    }

    private fun kickLowerFlipper(isLeft: Boolean) {
        for (i in 0 until MAX_PACHINKO_BALLS) {
            if (!ballActive[i] || ballY[i] < 0.62f) continue
            val onSide = if (isLeft) ballX[i] <= 0.54f else ballX[i] >= 0.46f
            if (onSide) {
                ballVy[i] = -0.72f
                ballVx[i] += if (isLeft) 0.24f else -0.24f
            }
        }
    }

    private fun applyMagneticUpdraft() {
        for (i in 0 until MAX_PACHINKO_BALLS) {
            if (!ballActive[i]) continue
            ballVy[i] = min(ballVy[i], -0.45f)
        }
    }

    private fun spawnBall(xNorm: Float, hueKind: Int) {
        var slot = -1
        for (i in 0 until MAX_PACHINKO_BALLS) {
            if (!ballActive[i]) {
                slot = i
                break
            }
        }
        if (slot < 0) {
            slot = recycleCursor
            recycleCursor = (recycleCursor + 1) % MAX_PACHINKO_BALLS
        }
        ballActive[slot] = true
        ballX[slot] = xNorm.coerceIn(0.10f, 0.90f)
        ballY[slot] = 0.11f
        ballVx[slot] = rng.nextRange(-0.18f, 0.18f)
        ballVy[slot] = rng.nextRange(0.05f, 0.18f)
        ballHue[slot] = hueKind
    }
}
