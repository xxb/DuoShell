/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import kotlin.math.PI

internal const val MAX_CAT_RIPPLES = 10

private const val PAW_STRIKE_DURATION_SEC = 0.16f
private const val DUAL_SLAM_DURATION_SEC = 0.28f
private const val EAR_TWITCH_DURATION_SEC = 0.32f
private const val ALERT_BRISTLE_DURATION_SEC = 1.25f
private const val FISH_TREAT_DURATION_SEC = 1.40f
private const val RIPPLE_DURATION_SEC = 0.42f

internal enum class CyberCatMood {
    CHILL_BLINK,
    FOCUSED_HACK,
    OVERDRIVE_PURR,
    STARTLED_ALERT,
    VICTORY_SMUG
}

internal data class CyberCatRipple(
    val side: TheaterDeckSide,
    val progress: Float,
    val isHeavy: Boolean
)

internal data class CyberCatSnapshot(
    val leftPawStrike: Float = 0f,
    val rightPawStrike: Float = 0f,
    val dualSlamProgress: Float = 0f,
    val headBobPhase: Float = 0f,
    val tailWagPhase: Float = 0f,
    val earTwitchProgress: Float = 0f,
    val blinkClosed: Boolean = false,
    val visorMatrixScroll: Float = 0f,
    val mood: CyberCatMood = CyberCatMood.CHILL_BLINK,
    val alertBristleProgress: Float = 0f,
    val fishTreatProgress: Float = 0f,
    val keyRipples: List<CyberCatRipple> = emptyList(),
    val totalTaps: Int = 0
)

/**
 * Stateful animation simulation for the Cyber Bongo Cat cartridge.
 * Synchronizes left/right paw slaps with physical thumb key strikes via [TheaterSignalBus].
 */
internal class CyberCatSimulator(seed: Long = 0x2F64B8D17A395E41L) {
    private val rng = SplitMix64Rng(seed)

    private val rippleActive = BooleanArray(MAX_CAT_RIPPLES)
    private val rippleSide = Array(MAX_CAT_RIPPLES) { TheaterDeckSide.LEFT }
    private val rippleTimer = FloatArray(MAX_CAT_RIPPLES)
    private val rippleHeavy = BooleanArray(MAX_CAT_RIPPLES)

    private var rippleCursor: Int = 0
    private var leftPawTimer: Float = 0f
    private var rightPawTimer: Float = 0f
    private var dualSlamTimer: Float = 0f
    private var earTwitchTimer: Float = 0f
    private var alertTimer: Float = 0f
    private var fishTimer: Float = 0f
    private var headBobPhase: Float = 0f
    private var tailWagPhase: Float = 0f
    private var blinkCycleSec: Float = rng.nextRange(0f, 1.5f)
    private var visorMatrixScroll: Float = 0f
    private var mood: CyberCatMood = CyberCatMood.CHILL_BLINK
    private var nextAutoLeft: Boolean = true
    private var totalTaps: Int = 0

    fun currentSnapshot(): CyberCatSnapshot {
        val activeRipples = ArrayList<CyberCatRipple>(MAX_CAT_RIPPLES)
        for (i in 0 until MAX_CAT_RIPPLES) {
            if (rippleActive[i]) {
                val p = (1f - rippleTimer[i] / RIPPLE_DURATION_SEC).coerceIn(0f, 1f)
                activeRipples += CyberCatRipple(rippleSide[i], p, rippleHeavy[i])
            }
        }
        return CyberCatSnapshot(
            leftPawStrike = (leftPawTimer / PAW_STRIKE_DURATION_SEC).coerceIn(0f, 1f),
            rightPawStrike = (rightPawTimer / PAW_STRIKE_DURATION_SEC).coerceIn(0f, 1f),
            dualSlamProgress = (dualSlamTimer / DUAL_SLAM_DURATION_SEC).coerceIn(0f, 1f),
            headBobPhase = headBobPhase,
            tailWagPhase = tailWagPhase,
            earTwitchProgress = (earTwitchTimer / EAR_TWITCH_DURATION_SEC).coerceIn(0f, 1f),
            blinkClosed = blinkCycleSec > 3.44f && alertTimer <= 0f,
            visorMatrixScroll = visorMatrixScroll,
            mood = mood,
            alertBristleProgress = (alertTimer / ALERT_BRISTLE_DURATION_SEC).coerceIn(0f, 1f),
            fishTreatProgress = (fishTimer / FISH_TREAT_DURATION_SEC).coerceIn(0f, 1f),
            keyRipples = activeRipples,
            totalTaps = totalTaps
        )
    }

    fun recordTerminalUpdate() {
        visorMatrixScroll = (visorMatrixScroll + 0.14f) % 1f
        if (leftPawTimer <= 0.02f && rightPawTimer <= 0.02f) {
            val side = if (nextAutoLeft) TheaterDeckSide.LEFT else TheaterDeckSide.RIGHT
            nextAutoLeft = !nextAutoLeft
            if (side == TheaterDeckSide.LEFT) {
                leftPawTimer = PAW_STRIKE_DURATION_SEC * 0.72f
            } else {
                rightPawTimer = PAW_STRIKE_DURATION_SEC * 0.72f
            }
            totalTaps += 1
            spawnRipple(side, isHeavy = false)
            mood = resolveActiveMoodAfterStrike()
        }
    }

    fun triggerTapBoost() {
        mood = CyberCatMood.OVERDRIVE_PURR
        dualSlamTimer = DUAL_SLAM_DURATION_SEC
        leftPawTimer = PAW_STRIKE_DURATION_SEC
        rightPawTimer = PAW_STRIKE_DURATION_SEC
        fishTimer = FISH_TREAT_DURATION_SEC
        totalTaps += 2
        spawnRipple(TheaterDeckSide.LEFT, isHeavy = true)
        spawnRipple(TheaterDeckSide.RIGHT, isHeavy = true)
    }

    fun recordKeyImpulse(impulse: TheaterKeyImpulse) {
        when (impulse.kind) {
            TheaterKeyImpulseKind.HEAVY_ENTER -> {
                totalTaps += 1
                dualSlamTimer = DUAL_SLAM_DURATION_SEC
                leftPawTimer = PAW_STRIKE_DURATION_SEC
                rightPawTimer = PAW_STRIKE_DURATION_SEC
                spawnRipple(TheaterDeckSide.LEFT, isHeavy = true)
                spawnRipple(TheaterDeckSide.RIGHT, isHeavy = true)
                mood = CyberCatMood.OVERDRIVE_PURR
            }
            TheaterKeyImpulseKind.INTERRUPT_PARRY -> {
                earTwitchTimer = EAR_TWITCH_DURATION_SEC
                alertTimer = 0f
                mood = CyberCatMood.FOCUSED_HACK
            }
            TheaterKeyImpulseKind.TAP_STRIKE,
            TheaterKeyImpulseKind.LAYER_SHIFT -> {
                totalTaps += 1
                if (impulse.side == TheaterDeckSide.LEFT) {
                    leftPawTimer = PAW_STRIKE_DURATION_SEC
                } else {
                    rightPawTimer = PAW_STRIKE_DURATION_SEC
                }
                spawnRipple(impulse.side, isHeavy = false)
                mood = resolveActiveMoodAfterStrike()
            }
        }
    }

    fun recordTerminalTone(tone: TerminalToneHint) {
        when (tone) {
            TerminalToneHint.ERROR_SURGE -> {
                mood = CyberCatMood.STARTLED_ALERT
                alertTimer = ALERT_BRISTLE_DURATION_SEC
                earTwitchTimer = EAR_TWITCH_DURATION_SEC
            }
            TerminalToneHint.SUCCESS_SURGE -> {
                alertTimer = 0f
                mood = CyberCatMood.VICTORY_SMUG
                fishTimer = FISH_TREAT_DURATION_SEC
            }
            TerminalToneHint.NEUTRAL -> Unit
        }
    }

    private fun resolveActiveMoodAfterStrike(): CyberCatMood = when {
        alertTimer > 0f -> CyberCatMood.STARTLED_ALERT
        fishTimer > 0f && mood == CyberCatMood.VICTORY_SMUG -> CyberCatMood.VICTORY_SMUG
        else -> CyberCatMood.FOCUSED_HACK
    }

    fun step(deltaSec: Float, snapshot: BattleTempoSnapshot): CyberCatSnapshot {
        if (!deltaSec.isFinite() || deltaSec <= 0f) return currentSnapshot()
        val dt = deltaSec.coerceIn(0f, 0.25f)

        leftPawTimer = (leftPawTimer - dt).coerceAtLeast(0f)
        rightPawTimer = (rightPawTimer - dt).coerceAtLeast(0f)
        dualSlamTimer = (dualSlamTimer - dt).coerceAtLeast(0f)
        earTwitchTimer = (earTwitchTimer - dt).coerceAtLeast(0f)
        alertTimer = (alertTimer - dt).coerceAtLeast(0f)
        fishTimer = (fishTimer - dt).coerceAtLeast(0f)

        val twoPi = (PI * 2.0).toFloat()
        val rhythmRate = when (snapshot.intensity) {
            BattleIntensity.STANDOFF -> 2.1f
            BattleIntensity.SKIRMISH -> 4.5f
            BattleIntensity.CLIMAX -> 7.8f
            BattleIntensity.FINISHER -> 3.4f
        }
        headBobPhase = (headBobPhase + dt * rhythmRate) % twoPi
        tailWagPhase = (tailWagPhase + dt * (rhythmRate * 0.78f)) % twoPi
        blinkCycleSec = (blinkCycleSec + dt) % 3.6f
        visorMatrixScroll = (visorMatrixScroll + dt * 0.45f) % 1f

        val isIdleTimersClear = alertTimer <= 0f && fishTimer <= 0f
        val hasNoActivePawAction = dualSlamTimer <= 0f && leftPawTimer <= 0f && rightPawTimer <= 0f
        if (snapshot.intensity == BattleIntensity.STANDOFF && isIdleTimersClear && hasNoActivePawAction) {
            mood = CyberCatMood.CHILL_BLINK
        }

        stepRipples(dt)
        return currentSnapshot()
    }

    private fun stepRipples(dt: Float) {
        for (i in 0 until MAX_CAT_RIPPLES) {
            if (!rippleActive[i]) continue
            rippleTimer[i] -= dt
            if (rippleTimer[i] <= 0f) {
                rippleActive[i] = false
            }
        }
    }

    private fun spawnRipple(side: TheaterDeckSide, isHeavy: Boolean) {
        val idx = rippleCursor
        rippleCursor = (rippleCursor + 1) % MAX_CAT_RIPPLES
        rippleActive[idx] = true
        rippleSide[idx] = side
        rippleTimer[idx] = RIPPLE_DURATION_SEC
        rippleHeavy[idx] = isHeavy
    }
}
