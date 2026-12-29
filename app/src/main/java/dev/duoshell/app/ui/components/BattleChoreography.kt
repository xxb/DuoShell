/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import dev.duoshell.app.settings.TheaterMatchup
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sign
import kotlin.math.sin

internal const val MIN_STAGE_VIRTUAL_W = 236f
internal const val MIN_STAGE_VIRTUAL_H = 164f
internal const val STAGE_GROUND_CLEARANCE = 10f
internal const val FIGHTER_SIDE_MARGIN = 26f
internal const val FIGHTER_HEAD_CLEARANCE_Y = 88f

internal const val ARENA_WIDTH = 260f
internal const val MAX_AIR_ELEV = 108f

private const val MAX_SUBSTEP_SEC = 1f / 120f
private const val GRAVITY = 820f
private const val TRAIL_HISTORY_SLOTS = 8
private const val CHOREO_DEG_TO_RAD = (PI / 180.0).toFloat()

/**
 * Adaptive stage geometry that fills the theater panel without horizontal/vertical letterboxing
 * while anchoring the ground plane at ~94%-96% of panel height.
 */
internal data class StageMetrics(
    val scale: Float,
    val stageW: Float,
    val stageH: Float,
    val groundY: Float,
    val minFootY: Float
)

internal enum class FighterMove {
    IDLE_BOUNCE,
    STEP_DASH,
    BACKDASH_HOP,
    JUMP_STRIKE,
    SOMERSAULT_CROSSUP,
    LAUNCHER_ASCENT,
    AERIAL_RAVE,
    DIVING_SLAM,
    GUARD_SLIDE,
    HIT_AIRBORNE,
    WALL_REBOUND,
    SUPER_CLASH,
    FINISHER_POSE
}

internal enum class ClashVisualKind {
    NONE,
    PARRY_SPARK,
    HEAVY_HIT_CROSS,
    LAUNCHER_PILLAR,
    AIR_CLASH_BURST,
    GROUND_SLAM_WAVE,
    SUPER_BEAM_STRUGGLE
}

internal enum class EmergentActionKind(
    val startupSec: Float,
    val activeSec: Float,
    val recoverySec: Float,
    val isAttack: Boolean,
    val canPassThrough: Boolean,
    val isCancelableControlState: Boolean
) {
    NEUTRAL_BOUNCE(0.0f, 0.0f, 0.24f, isAttack = false, canPassThrough = false, isCancelableControlState = true),
    WALK_STEP(0.0f, 0.0f, 0.28f, isAttack = false, canPassThrough = false, isCancelableControlState = true),
    DASH_FORWARD(0.0f, 0.0f, 0.28f, isAttack = false, canPassThrough = false, isCancelableControlState = false),
    BACKDASH_HOP(0.0f, 0.0f, 0.34f, isAttack = false, canPassThrough = false, isCancelableControlState = false),
    JUMP_FORWARD(0.04f, 0.0f, 0.68f, isAttack = false, canPassThrough = true, isCancelableControlState = false),
    SOMERSAULT_CROSSUP(0.06f, 0.32f, 0.30f, isAttack = true, canPassThrough = true, isCancelableControlState = false),
    WALL_REBOUND(0.12f, 0.34f, 0.24f, isAttack = true, canPassThrough = true, isCancelableControlState = false),
    LIGHT_POKE(0.07f, 0.09f, 0.14f, isAttack = true, canPassThrough = false, isCancelableControlState = false),
    HEAVY_CLEAVE(0.11f, 0.11f, 0.20f, isAttack = true, canPassThrough = false, isCancelableControlState = false),
    SKY_LAUNCHER(0.09f, 0.16f, 0.26f, isAttack = true, canPassThrough = false, isCancelableControlState = false),
    AIR_FLURRY(0.05f, 0.14f, 0.14f, isAttack = true, canPassThrough = true, isCancelableControlState = false),
    DIVE_SLAM(0.07f, 0.44f, 0.16f, isAttack = true, canPassThrough = false, isCancelableControlState = false),
    GUARD_BRACE(0.0f, 0.0f, 0.26f, isAttack = false, canPassThrough = false, isCancelableControlState = false),
    HIT_STAGGER(0.0f, 0.0f, 0.26f, isAttack = false, canPassThrough = false, isCancelableControlState = false),
    HIT_LAUNCHED(0.0f, 0.0f, 0.62f, isAttack = false, canPassThrough = false, isCancelableControlState = false),
    AIR_TECH_RECOVER(0.0f, 0.0f, 0.40f, isAttack = false, canPassThrough = true, isCancelableControlState = false),
    SUPER_BLITZ(0.10f, 0.28f, 0.18f, isAttack = true, canPassThrough = true, isCancelableControlState = false),
    SUPER_BEAM_CLASH(0.10f, 0.56f, 0.18f, isAttack = true, canPassThrough = false, isCancelableControlState = false),
    FINISHER_SETTLE(0.0f, 0.0f, 0.60f, isAttack = false, canPassThrough = false, isCancelableControlState = true);

    val totalSec: Float get() = startupSec + activeSec + recoverySec
}

internal data class FighterSimState(
    val arenaX: Float,
    val elev: Float,
    val facing: Float,
    val move: FighterMove,
    val action: EmergentActionKind,
    val actionProgress: Float,
    val torsoLeanDeg: Float,
    val bodySpinDeg: Float,
    val crouchDepth: Float,
    val legStride: Float,
    val kneeLift: Float,
    val weaponAngleDeg: Float,
    val weaponThrust: Float,
    val afterimageCount: Int,
    val trailArenaDx: Float,
    val trailElevDy: Float,
    val dustIntensity: Float,
    val wallBounceSide: Int,
    val hitShakeX: Float
)

internal data class EmergentBoutSnapshot(
    val heroA: FighterSimState,
    val heroB: FighterSimState,
    val clashKind: ClashVisualKind,
    val clashArenaX: Float,
    val clashElev: Float,
    val clashPower: Float,
    val cameraShakeAmp: Float,
    val simTimeSec: Float,
    val clashContactOffset: Float = 42f
)

internal data class FighterPose(
    val x: Float,
    val footY: Float,
    val facing: Float,
    val isAirborne: Boolean,
    val move: FighterMove,
    val beatProgress: Float,
    val torsoLeanDeg: Float,
    val bodySpinDeg: Float,
    val crouchDepth: Float,
    val legStride: Float,
    val kneeLift: Float,
    val weaponAngleDeg: Float,
    val weaponThrust: Float,
    val afterimageCount: Int,
    val trailDx: Float,
    val trailDy: Float,
    val dustIntensity: Float,
    val wallBounceSide: Int,
    val hitShakeX: Float
)

internal data class BoutChoreographyFrame(
    val heroA: FighterPose,
    val heroB: FighterPose,
    val clashKind: ClashVisualKind,
    val clashX: Float,
    val clashY: Float,
    val clashPower: Float,
    val cameraShakeX: Float,
    val cameraShakeY: Float
)

internal class SplitMix64Rng(seed: Long) {
    private var state: Long = if (seed == 0L) 0x9E3779B97F4A7C15UL.toLong() else seed

    fun nextLong(): Long {
        state += 0x9E3779B97F4A7C15UL.toLong()
        var z = state
        z = (z xor (z ushr 30)) * 0xBF58476D1CE4E5B9UL.toLong()
        z = (z xor (z ushr 27)) * 0x94D049BB133111EBUL.toLong()
        return z xor (z ushr 31)
    }

    fun nextFloat(): Float = ((nextLong() ushr 40) and 0xFFFFFFL).toFloat() / 16_777_216f

    fun nextRange(min: Float, max: Float): Float = if (max <= min) min else min + (max - min) * nextFloat()

    fun chance(prob: Float): Boolean = nextFloat() < prob.coerceIn(0f, 1f)
}

/**
 * Real-time emergent 2D arcade fighting simulation driving autonomous fighters with 2D gravity,
 * startup/active/recovery frame data, hit-stop, weapon clashes, air juggling, air-tech recovery,
 * wall rebounds, cross-up vaults, and stochastic tactical utility selection.
 */
internal class EmergentBoutSimulator(
    seed: Long = 0x51A7F3C9D2041L
) {
    private class FighterRuntime(
        var arenaX: Float,
        var facing: Float
    ) {
        var elev: Float = 0f
        var vx: Float = 0f
        var vy: Float = 0f
        var action: EmergentActionKind = EmergentActionKind.NEUTRAL_BOUNCE
        var actionElapsedSec: Float = 0f
        var actionDurationSec: Float = 0.24f
        var actionHitConsumed: Boolean = false
        var actionCancelQueued: Boolean = false
        var walkDir: Float = 1f
        var spinSign: Float = 1f
        var airComboCount: Int = 0
        var juggleHitsTaken: Int = 0
        var airHitElapsedSec: Float = 0f
        var superGauge: Float = 0.25f
        var wallBounceSide: Int = 0
        var wallBounceTimerSec: Float = 0f
        var wallKickedOff: Boolean = false
        var dustTimerSec: Float = 0f
        var dustStrength: Float = 0f
        var guardBlockedHit: Boolean = false
        var trailIndex: Int = 0
        val trailX = FloatArray(TRAIL_HISTORY_SLOTS) { arenaX }
        val trailElev = FloatArray(TRAIL_HISTORY_SLOTS) { 0f }

        fun reset(startX: Float, startFacing: Float) {
            arenaX = startX
            elev = 0f
            vx = 0f
            vy = 0f
            facing = startFacing
            action = EmergentActionKind.NEUTRAL_BOUNCE
            actionElapsedSec = 0f
            actionDurationSec = 0.24f
            actionHitConsumed = false
            actionCancelQueued = false
            walkDir = startFacing
            spinSign = 1f
            airComboCount = 0
            juggleHitsTaken = 0
            airHitElapsedSec = 0f
            superGauge = 0.25f
            wallBounceSide = 0
            wallBounceTimerSec = 0f
            wallKickedOff = false
            dustTimerSec = 0f
            dustStrength = 0f
            guardBlockedHit = false
            trailIndex = 0
            for (i in 0 until TRAIL_HISTORY_SLOTS) {
                trailX[i] = startX
                trailElev[i] = 0f
            }
        }

        fun recordTrailPoint() {
            trailIndex = (trailIndex + 1) % TRAIL_HISTORY_SLOTS
            trailX[trailIndex] = arenaX
            trailElev[trailIndex] = elev
        }

        fun delayedTrailOffset(slotsBack: Int): Pair<Float, Float> {
            val idx = (trailIndex - slotsBack + TRAIL_HISTORY_SLOTS) % TRAIL_HISTORY_SLOTS
            val dx = (trailX[idx] - arenaX).coerceIn(-18f, 18f)
            val dy = (trailElev[idx] - elev).coerceIn(-16f, 16f)
            return dx to dy
        }
    }

    private var rng = SplitMix64Rng(seed)
    private val heroA = FighterRuntime(arenaX = 56f, facing = +1f)
    private val heroB = FighterRuntime(arenaX = ARENA_WIDTH - 56f, facing = -1f)

    private var simTimeSec: Float = 0f
    private var hitStopSec: Float = 0f
    private var clashKind: ClashVisualKind = ClashVisualKind.NONE
    private var clashArenaX: Float = ARENA_WIDTH * 0.5f
    private var clashElev: Float = 0f
    private var clashContactOffset: Float = 42f
    private var clashTimerSec: Float = 0f
    private var clashMaxDurationSec: Float = 0.25f
    private var cameraShakeAmp: Float = 0f
    private var cameraShakeTimerSec: Float = 0f
    private var impulsePending: Boolean = false
    private var wasFinisher: Boolean = false

    // Scratch candidate weights reused on every AI pick (zero heap allocation)
    private val candidateActions = Array(12) { EmergentActionKind.NEUTRAL_BOUNCE }
    private val candidateWeights = FloatArray(12)

    fun reset(newSeed: Long? = null) {
        if (newSeed != null) {
            rng = SplitMix64Rng(newSeed)
        }
        heroA.reset(startX = 56f, startFacing = +1f)
        heroB.reset(startX = ARENA_WIDTH - 56f, startFacing = -1f)
        simTimeSec = 0f
        hitStopSec = 0f
        clashKind = ClashVisualKind.NONE
        clashArenaX = ARENA_WIDTH * 0.5f
        clashElev = 0f
        clashContactOffset = 42f
        clashTimerSec = 0f
        cameraShakeAmp = 0f
        cameraShakeTimerSec = 0f
        impulsePending = false
        wasFinisher = false
    }

    fun notifyCombatImpulse(isTapBoost: Boolean) {
        val gaugeAdd = if (isTapBoost) 0.34f else 0.08f
        heroA.superGauge = (heroA.superGauge + gaugeAdd).coerceIn(0f, 1f)
        heroB.superGauge = (heroB.superGauge + gaugeAdd).coerceIn(0f, 1f)
        if (isTapBoost || heroA.action == EmergentActionKind.NEUTRAL_BOUNCE || heroB.action == EmergentActionKind.NEUTRAL_BOUNCE) {
            impulsePending = true
        }
    }

    fun applyHeavyStrikeImpulse(intensity: BattleIntensity) {
        heroA.superGauge = (heroA.superGauge + 0.38f).coerceIn(0f, 1f)
        heroB.superGauge = (heroB.superGauge + 0.38f).coerceIn(0f, 1f)
        impulsePending = true
        if (heroA.elev <= 4f && (heroA.action.isCancelableControlState || heroA.action == EmergentActionKind.LIGHT_POKE)) {
            startAction(heroA, heroB, EmergentActionKind.HEAVY_CLEAVE, intensity)
        }
        cameraShakeAmp = maxOf(cameraShakeAmp, 4.5f)
        cameraShakeTimerSec = maxOf(cameraShakeTimerSec, 0.14f)
    }

    fun applyExternalParry(intensity: BattleIntensity) {
        heroA.superGauge = (heroA.superGauge + 0.28f).coerceIn(0f, 1f)
        if (heroA.elev <= 6f) {
            startAction(heroA, heroB, EmergentActionKind.GUARD_BRACE, intensity)
        }
        if (heroB.elev <= 6f && heroB.action != EmergentActionKind.HIT_LAUNCHED) {
            startAction(heroB, heroA, EmergentActionKind.BACKDASH_HOP, intensity)
        }
        hitStopSec = maxOf(hitStopSec, 0.06f)
        triggerClashVfx(
            kind = ClashVisualKind.PARRY_SPARK,
            x = (heroA.arenaX + heroB.arenaX) * 0.5f,
            elev = minOf(heroA.elev, heroB.elev),
            contactOffset = 28f,
            duration = 0.22f,
            shake = 5.2f
        )
    }

    fun snapshot(): EmergentBoutSnapshot = buildSnapshot()

    fun step(deltaSec: Float, snapshot: BattleTempoSnapshot, phaseSec: Float): EmergentBoutSnapshot {
        val safeDt = if (deltaSec.isFinite() && deltaSec > 0f) {
            deltaSec.coerceAtMost(BATTLE_MAX_FRAME_DELTA_SEC)
        } else {
            0f
        }
        if (safeDt <= 0f) {
            if (snapshot.intensity == BattleIntensity.FINISHER && !wasFinisher) {
                enterFinisherState()
            }
            return buildSnapshot()
        }

        if (snapshot.intensity == BattleIntensity.FINISHER) {
            wasFinisher = true
            stepFinisher(safeDt, snapshot)
            return buildSnapshot()
        } else if (wasFinisher) {
            wasFinisher = false
            if (heroA.action == EmergentActionKind.FINISHER_SETTLE) {
                heroA.action = EmergentActionKind.NEUTRAL_BOUNCE
                heroA.actionElapsedSec = 0f
                heroA.actionDurationSec = 0.05f
            }
            if (heroB.action == EmergentActionKind.FINISHER_SETTLE) {
                heroB.action = EmergentActionKind.NEUTRAL_BOUNCE
                heroB.actionElapsedSec = 0f
                heroB.actionDurationSec = 0.05f
            }
        }

        var remaining = safeDt
        while (remaining > 1e-5f) {
            val dt = remaining.coerceAtMost(MAX_SUBSTEP_SEC)
            remaining -= dt
            stepSubframe(dt, snapshot.intensity, phaseSec)
        }
        heroA.recordTrailPoint()
        heroB.recordTrailPoint()
        return buildSnapshot()
    }

    private fun enterFinisherState() {
        hitStopSec = 0f
        heroA.action = EmergentActionKind.FINISHER_SETTLE
        heroA.actionElapsedSec = 0f
        heroA.actionDurationSec = 0.55f
        heroA.juggleHitsTaken = 0
        heroA.airHitElapsedSec = 0f
        heroA.wallBounceSide = 0
        heroB.action = EmergentActionKind.FINISHER_SETTLE
        heroB.actionElapsedSec = 0f
        heroB.actionDurationSec = 0.55f
        heroB.juggleHitsTaken = 0
        heroB.airHitElapsedSec = 0f
        heroB.wallBounceSide = 0
    }

    private fun stepFinisher(dt: Float, snapshot: BattleTempoSnapshot) {
        if (heroA.action != EmergentActionKind.FINISHER_SETTLE) enterFinisherState()
        simTimeSec += dt
        if (clashTimerSec > 0f) clashTimerSec = (clashTimerSec - dt).coerceAtLeast(0f)
        if (cameraShakeTimerSec > 0f) cameraShakeTimerSec = (cameraShakeTimerSec - dt).coerceAtLeast(0f)

        val ratio = (snapshot.finisherRemainingMs / BATTLE_FINISHER_DURATION_MS.toFloat()).coerceIn(0f, 1f)
        val settleRate = dt * (4.2f + (1f - ratio) * 4f)
        val targetAx = 58f
        val targetBx = ARENA_WIDTH - 58f

        for (i in 0..1) {
            val f = if (i == 0) heroA else heroB
            val targetX = if (i == 0) targetAx else targetBx
            f.arenaX = (f.arenaX + (targetX - f.arenaX) * settleRate).coerceIn(0f, ARENA_WIDTH)
            if (f.elev > 0f) {
                f.vy -= GRAVITY * dt
                f.elev = (f.elev + f.vy * dt).coerceAtLeast(0f)
                if (f.elev <= 0f) {
                    f.vy = 0f
                    f.dustTimerSec = 0.14f
                    f.dustStrength = 0.5f
                }
            }
            f.vx *= (1f - settleRate).coerceIn(0f, 1f)
            f.facing = if (i == 0) +1f else -1f
            f.actionElapsedSec += dt
            if (f.dustTimerSec > 0f) f.dustTimerSec = (f.dustTimerSec - dt).coerceAtLeast(0f)
        }
        heroA.recordTrailPoint()
        heroB.recordTrailPoint()
    }

    private fun stepSubframe(dt: Float, intensity: BattleIntensity, phaseSec: Float) {
        simTimeSec += dt
        if (clashTimerSec > 0f) {
            clashTimerSec = (clashTimerSec - dt).coerceAtLeast(0f)
            if (clashTimerSec == 0f) clashKind = ClashVisualKind.NONE
        }
        if (cameraShakeTimerSec > 0f) {
            cameraShakeTimerSec = (cameraShakeTimerSec - dt).coerceAtLeast(0f)
            if (cameraShakeTimerSec == 0f) cameraShakeAmp = 0f
        }

        // Hit-stop freeze holds positions and triggers micro-shake before snapping forward
        if (hitStopSec > 0f) {
            hitStopSec = (hitStopSec - dt).coerceAtLeast(0f)
            return
        }

        // Decay transient visual timers & accrue passive tension gauge during CLIMAX/SKIRMISH
        val passiveGain = when (intensity) {
            BattleIntensity.CLIMAX -> dt * 0.24f
            BattleIntensity.SKIRMISH -> dt * 0.10f
            else -> dt * 0.02f
        }
        heroA.superGauge = (heroA.superGauge + passiveGain).coerceIn(0f, 1f)
        heroB.superGauge = (heroB.superGauge + passiveGain).coerceIn(0f, 1f)

        // Break passive neutral immediately when a terminal burst or tap boost arrives
        if (impulsePending) {
            impulsePending = false
            if (heroA.action.isCancelableControlState) {
                pickAndStartNextAction(heroA, heroB, intensity, forceAggressive = true)
            }
            if (heroB.action.isCancelableControlState) {
                pickAndStartNextAction(heroB, heroA, intensity, forceAggressive = true)
            }
        }

        // 1. Decision & State Transition checks for both fighters
        updateFighterStateMachine(heroA, heroB, intensity)
        updateFighterStateMachine(heroB, heroA, intensity)

        // 2. Integrate 2D velocity, gravity, friction, and arena wall collisions
        integrateFighterPhysics(heroA, heroB, dt, intensity)
        integrateFighterPhysics(heroB, heroA, dt, intensity)

        // 3. Soft grounded pushbox separation unless crossing up or beaming
        val canPass = heroA.action.canPassThrough ||
            heroB.action.canPassThrough ||
            heroA.elev > 16f ||
            heroB.elev > 16f ||
            abs(heroA.elev - heroB.elev) > 16f
        if (!canPass) {
            val dx = heroB.arenaX - heroA.arenaX
            val minSep = 22f
            if (abs(dx) < minSep) {
                val pushDir = if (dx == 0f) -heroA.facing else sign(dx)
                val pushHalf = (minSep - abs(dx)) * 0.5f
                heroA.arenaX = (heroA.arenaX - pushDir * pushHalf).coerceIn(0f, ARENA_WIDTH)
                heroB.arenaX = (heroB.arenaX + pushDir * pushHalf).coerceIn(0f, ARENA_WIDTH)
            }
        }

        // 4. Resolve emergent weapon clashes, hits, guards, launches, and air-rave juggles
        resolveCombatInteractions(intensity, phaseSec)
    }

    private fun updateFighterStateMachine(self: FighterRuntime, opp: FighterRuntime, intensity: BattleIntensity) {
        if (self.action == EmergentActionKind.HIT_LAUNCHED) {
            if (self.juggleHitsTaken >= 3 || self.airHitElapsedSec >= 0.56f) {
                // Force clean Air Tech recovery so nobody is ever juggle-locked!
                startAction(self, opp, EmergentActionKind.AIR_TECH_RECOVER, intensity)
                return
            }
        }

        // Mid-dash auto-cancel into attack or cross-up when closing distance
        if (self.action == EmergentActionKind.DASH_FORWARD && !self.actionCancelQueued) {
            val dist = abs(opp.arenaX - self.arenaX)
            if (dist < 62f && self.actionElapsedSec > 0.08f) {
                self.actionCancelQueued = true
                pickAndStartNextAction(self, opp, intensity, forceAggressive = true)
                return
            }
        }

        // Mid-jump auto transition into jump-in dive or air flurry when near opponent!
        if (self.action == EmergentActionKind.JUMP_FORWARD && !self.actionCancelQueued && self.elev > 30f && self.vy < 140f) {
            val dist = abs(opp.arenaX - self.arenaX)
            if (dist < 82f) {
                self.actionCancelQueued = true
                val next = if (opp.elev > 28f || rng.chance(0.45f)) {
                    EmergentActionKind.AIR_FLURRY
                } else {
                    EmergentActionKind.DIVE_SLAM
                }
                startAction(self, opp, next, intensity)
                return
            }
        }

        // Cancel light poke into heavy / launcher / cross-up at start of recovery when active landed or aggressive
        if ((self.action == EmergentActionKind.LIGHT_POKE || self.action == EmergentActionKind.HEAVY_CLEAVE) &&
            !self.actionCancelQueued &&
            self.actionHitConsumed &&
            self.actionElapsedSec >= self.action.startupSec + self.action.activeSec
        ) {
            val cancelProb = when (intensity) {
                BattleIntensity.STANDOFF -> 0.25f
                BattleIntensity.SKIRMISH -> 0.68f
                BattleIntensity.CLIMAX -> 0.90f
                BattleIntensity.FINISHER -> 0f
            }
            if (rng.chance(cancelProb)) {
                self.actionCancelQueued = true
                val roll = rng.nextFloat()
                val followup = when {
                    self.action == EmergentActionKind.LIGHT_POKE && roll < 0.45f -> EmergentActionKind.HEAVY_CLEAVE
                    self.action == EmergentActionKind.LIGHT_POKE && roll < 0.85f -> EmergentActionKind.SKY_LAUNCHER
                    self.superGauge >= 0.65f && intensity == BattleIntensity.CLIMAX && roll < 0.35f -> EmergentActionKind.SUPER_BEAM_CLASH
                    else -> EmergentActionKind.SKY_LAUNCHER
                }
                startAction(self, opp, followup, intensity)
                return
            }
        }

        // Sky Launcher hit -> pursue into Aerial Rave!
        if (self.action == EmergentActionKind.SKY_LAUNCHER &&
            !self.actionCancelQueued &&
            self.actionHitConsumed &&
            self.elev > 30f
        ) {
            val chaseProb = if (intensity == BattleIntensity.CLIMAX) 0.86f else if (intensity == BattleIntensity.SKIRMISH) 0.72f else 0f
            if (rng.chance(chaseProb)) {
                self.actionCancelQueued = true
                startAction(self, opp, EmergentActionKind.AIR_FLURRY, intensity)
                return
            }
        }

        // Air Flurry chaining -> extra Air Flurry or Diving Slam finisher
        if (self.action == EmergentActionKind.AIR_FLURRY &&
            !self.actionCancelQueued &&
            self.actionElapsedSec >= self.action.startupSec + self.action.activeSec &&
            self.elev > 20f
        ) {
            self.actionCancelQueued = true
            val canChainMore = self.airComboCount < 2 &&
                (intensity == BattleIntensity.CLIMAX || (intensity == BattleIntensity.SKIRMISH && rng.chance(0.55f)))
            if (canChainMore && rng.chance(0.65f)) {
                startAction(self, opp, EmergentActionKind.AIR_FLURRY, intensity)
            } else {
                startAction(self, opp, EmergentActionKind.DIVE_SLAM, intensity)
            }
            return
        }

        // Reactive defense while in cancelable neutral/walk when opponent starts an attack nearby
        if (self.action.isCancelableControlState &&
            opp.action.isAttack &&
            opp.actionElapsedSec < opp.action.startupSec + 0.03f &&
            abs(opp.arenaX - self.arenaX) < 88f
        ) {
            val reactRate = when (intensity) {
                BattleIntensity.STANDOFF -> 0.55f
                BattleIntensity.SKIRMISH -> 0.68f
                BattleIntensity.CLIMAX -> 0.78f
                BattleIntensity.FINISHER -> 0f
            }
            if (rng.chance(reactRate)) {
                pickReactiveDefense(self, opp, intensity)
                return
            }
        }

        // Action duration completed -> pick next tactical move
        if (self.actionElapsedSec >= self.actionDurationSec) {
            pickAndStartNextAction(self, opp, intensity, forceAggressive = false)
        }
    }

    private fun integrateFighterPhysics(
        self: FighterRuntime,
        opp: FighterRuntime,
        dt: Float,
        intensity: BattleIntensity
    ) {
        self.actionElapsedSec += dt
        if (self.action == EmergentActionKind.HIT_LAUNCHED && self.elev > 0f) {
            self.airHitElapsedSec += dt
        }
        if (self.wallBounceTimerSec > 0f) {
            self.wallBounceTimerSec = (self.wallBounceTimerSec - dt).coerceAtLeast(0f)
            if (self.wallBounceTimerSec == 0f) self.wallBounceSide = 0
        }
        if (self.dustTimerSec > 0f) {
            self.dustTimerSec = (self.dustTimerSec - dt).coerceAtLeast(0f)
        }

        // Per-action kinematics adjustments
        when (self.action) {
            EmergentActionKind.NEUTRAL_BOUNCE -> {
                val dx = opp.arenaX - self.arenaX
                if (abs(dx) >= 6f) self.facing = sign(dx)
                val dist = abs(dx)
                if (dist > 118f) {
                    self.vx = self.facing * 52f
                } else if (dist < 42f) {
                    self.vx = -self.facing * 38f
                } else {
                    self.vx *= (1f - 10f * dt).coerceIn(0f, 1f)
                }
            }
            EmergentActionKind.WALK_STEP -> {
                val dx = opp.arenaX - self.arenaX
                if (abs(dx) >= 6f) self.facing = sign(dx)
                self.vx = self.walkDir * 78f
            }
            EmergentActionKind.DASH_FORWARD -> {
                self.vx = self.facing * 245f
            }
            EmergentActionKind.WALL_REBOUND -> {
                if (!self.wallKickedOff && self.actionElapsedSec >= self.action.startupSec) {
                    self.wallKickedOff = true
                    val kickDir = if (self.arenaX < ARENA_WIDTH * 0.5f) +1f else -1f
                    self.facing = kickDir
                    self.vx = kickDir * 265f
                    self.vy = 345f
                } else if (!self.wallKickedOff) {
                    self.vx = 0f
                    self.vy = 25f
                } else {
                    // Track facing once clearing past opponent in air
                    val dx = opp.arenaX - self.arenaX
                    if (abs(dx) >= 12f) self.facing = sign(dx)
                }
            }
            EmergentActionKind.SKY_LAUNCHER -> {
                if (!self.wallKickedOff && self.actionElapsedSec >= self.action.startupSec) {
                    self.wallKickedOff = true
                    self.vx = self.facing * 92f
                    self.vy = 340f
                    self.dustTimerSec = 0.16f
                    self.dustStrength = 0.95f
                } else if (!self.wallKickedOff) {
                    self.vx *= (1f - 12f * dt).coerceIn(0f, 1f)
                }
            }
            EmergentActionKind.SOMERSAULT_CROSSUP -> {
                val dx = opp.arenaX - self.arenaX
                if (abs(dx) >= 12f) self.facing = sign(dx)
            }
            EmergentActionKind.HEAVY_CLEAVE -> {
                if (self.actionElapsedSec < self.action.startupSec + self.action.activeSec) {
                    self.vx = self.facing * 145f
                } else {
                    self.vx *= (1f - 9f * dt).coerceIn(0f, 1f)
                }
            }
            EmergentActionKind.AIR_FLURRY -> {
                if (self.actionElapsedSec < self.action.startupSec + self.action.activeSec) {
                    // Mid-air hang buoyancy keeps aerial raves floating crisp & readable!
                    self.vy = maxOf(self.vy, 54f)
                    val dx = opp.arenaX - self.arenaX
                    if (abs(dx) > 38f) {
                        self.vx = sign(dx) * 120f
                    } else if (abs(dx) < 20f) {
                        self.vx *= 0.9f
                    }
                    if (abs(dx) >= 8f) self.facing = sign(dx)
                }
            }
            EmergentActionKind.DIVE_SLAM -> {
                if (self.actionElapsedSec >= self.action.startupSec && self.elev > 0f) {
                    self.vx = self.facing * 245f
                    self.vy = minOf(self.vy, -375f)
                }
            }
            EmergentActionKind.SUPER_BEAM_CLASH -> {
                val dx = opp.arenaX - self.arenaX
                if (abs(dx) >= 6f) self.facing = sign(dx)
                val targetElev = if (opp.action == EmergentActionKind.SUPER_BEAM_CLASH) 54f else 42f
                self.elev += (targetElev - self.elev) * (6f * dt).coerceAtMost(1f)
                self.vy = 0f
                val sep = abs(dx)
                if (sep < 110f) {
                    self.vx = -self.facing * 95f
                } else {
                    self.vx *= (1f - 8f * dt).coerceIn(0f, 1f)
                }
            }
            EmergentActionKind.GUARD_BRACE, EmergentActionKind.HIT_STAGGER -> {
                self.vx *= (1f - 7.5f * dt).coerceIn(0f, 1f)
            }
            else -> Unit
        }

        // Integrate horizontal position
        self.arenaX += self.vx * dt

        // Wall boundaries & elastic rebound / landing sparks
        if (self.arenaX < 0f) {
            self.arenaX = 0f
            if (self.action == EmergentActionKind.HIT_LAUNCHED || self.action == EmergentActionKind.HIT_STAGGER) {
                self.vx = abs(self.vx) * 0.45f
                self.wallBounceSide = -1
                self.wallBounceTimerSec = 0.16f
            } else {
                self.vx = 0f
            }
        } else if (self.arenaX > ARENA_WIDTH) {
            self.arenaX = ARENA_WIDTH
            if (self.action == EmergentActionKind.HIT_LAUNCHED || self.action == EmergentActionKind.HIT_STAGGER) {
                self.vx = -abs(self.vx) * 0.45f
                self.wallBounceSide = +1
                self.wallBounceTimerSec = 0.16f
            } else {
                self.vx = 0f
            }
        }

        // Integrate vertical position & gravity
        if (self.elev > 0f || self.vy > 0f) {
            if (self.action != EmergentActionKind.SUPER_BEAM_CLASH) {
                val gravityScale = when (self.action) {
                    EmergentActionKind.AIR_FLURRY -> 0.22f
                    EmergentActionKind.HIT_LAUNCHED -> 0.85f
                    else -> 1.0f
                }
                self.vy -= GRAVITY * gravityScale * dt
            }
            self.elev += self.vy * dt
            if (self.elev > MAX_AIR_ELEV) {
                self.elev = MAX_AIR_ELEV
                if (self.vy > 0f) self.vy = 0f
            }
            if (self.elev <= 0f) {
                val wasDiving = self.action == EmergentActionKind.DIVE_SLAM
                val wasLaunched = self.action == EmergentActionKind.HIT_LAUNCHED
                self.elev = 0f
                self.vy = 0f
                self.vx *= 0.45f
                self.airComboCount = 0
                self.juggleHitsTaken = 0
                self.airHitElapsedSec = 0f
                self.dustTimerSec = 0.16f
                self.dustStrength = if (wasDiving) 1.0f else 0.72f
                if (wasDiving) {
                    triggerClashVfx(
                        kind = ClashVisualKind.GROUND_SLAM_WAVE,
                        x = self.arenaX,
                        elev = 0f,
                        contactOffset = 4f,
                        duration = 0.28f,
                        shake = 1.8f
                    )
                    pickAndStartNextAction(self, opp, intensity, forceAggressive = false)
                } else if (wasLaunched ||
                    self.action == EmergentActionKind.BACKDASH_HOP ||
                    self.action == EmergentActionKind.JUMP_FORWARD ||
                    self.action == EmergentActionKind.SOMERSAULT_CROSSUP ||
                    self.action == EmergentActionKind.WALL_REBOUND ||
                    self.action == EmergentActionKind.AIR_TECH_RECOVER ||
                    self.action == EmergentActionKind.AIR_FLURRY
                ) {
                    val dx = opp.arenaX - self.arenaX
                    if (abs(dx) >= 4f) self.facing = sign(dx)
                    // Immediately continue flow cleanly upon landing
                    if (intensity == BattleIntensity.STANDOFF) {
                        startAction(self, opp, EmergentActionKind.NEUTRAL_BOUNCE, intensity)
                    } else {
                        pickAndStartNextAction(self, opp, intensity, forceAggressive = false)
                    }
                }
            }
        } else {
            // Ground friction
            val friction = if (self.action == EmergentActionKind.DASH_FORWARD) 2f else 9f
            self.vx *= (1f - friction * dt).coerceIn(0f, 1f)
        }
    }

    private fun resolveCombatInteractions(intensity: BattleIntensity, @Suppress("UNUSED_PARAMETER") phaseSec: Float) {
        val aActive = isInActiveFrames(heroA)
        val bActive = isInActiveFrames(heroB)
        val dx = abs(heroA.arenaX - heroB.arenaX)
        val dy = abs(heroA.elev - heroB.elev)
        val midX = (heroA.arenaX + heroB.arenaX) * 0.5f
        val midElev = ((heroA.elev + heroB.elev) * 0.5f).coerceIn(0f, MAX_AIR_ELEV)

        // Emergent Super Beam Clash mutual clash!
        if (heroA.action == EmergentActionKind.SUPER_BEAM_CLASH &&
            heroB.action == EmergentActionKind.SUPER_BEAM_CLASH
        ) {
            triggerClashVfx(
                kind = ClashVisualKind.SUPER_BEAM_STRUGGLE,
                x = midX + rng.nextRange(-6f, 6f),
                elev = midElev,
                contactOffset = 46f,
                duration = 0.22f,
                shake = 2.0f
            )
            return
        }

        // Emergent Weapon Clash when both fighters collide in active attack frames!
        if (aActive && bActive && !heroA.actionHitConsumed && !heroB.actionHitConsumed && dx < 62f && dy < 44f) {
            heroA.actionHitConsumed = true
            heroB.actionHitConsumed = true
            val dirAB = if (heroB.arenaX >= heroA.arenaX) +1f else -1f
            heroA.vx = -dirAB * 175f
            heroB.vx = +dirAB * 175f
            val clashType = if (heroA.elev > 22f || heroB.elev > 22f) {
                ClashVisualKind.AIR_CLASH_BURST
            } else {
                ClashVisualKind.PARRY_SPARK
            }
            triggerClashVfx(clashType, midX, midElev, contactOffset = 44f, duration = 0.26f, shake = 1.8f)
            hitStopSec = 0.060f
            // Open Clash-Cancel mindgame for one or both fighters!
            if (intensity != BattleIntensity.STANDOFF && rng.chance(0.55f)) {
                pickAndStartNextAction(heroA, heroB, intensity, forceAggressive = true)
            }
            if (intensity != BattleIntensity.STANDOFF && rng.chance(0.55f)) {
                pickAndStartNextAction(heroB, heroA, intensity, forceAggressive = true)
            }
            return
        }

        // Single-sided attack checks
        if (aActive && !heroA.actionHitConsumed) {
            checkSingleAttack(attacker = heroA, defender = heroB, intensity = intensity)
        }
        // Recompute heroB's active frames after heroA's resolution so an interrupted
        // defender (e.g. HIT_LAUNCHED/HIT_STAGGER/GUARD_BRACE) cannot retaliate.
        if (isInActiveFrames(heroB) && !heroB.actionHitConsumed) {
            checkSingleAttack(attacker = heroB, defender = heroA, intensity = intensity)
        }
    }

    private fun checkSingleAttack(attacker: FighterRuntime, defender: FighterRuntime, intensity: BattleIntensity) {
        if (!isInActiveFrames(attacker) || attacker.actionHitConsumed) {
            return
        }
        if (defender.action == EmergentActionKind.AIR_TECH_RECOVER ||
            defender.action == EmergentActionKind.BACKDASH_HOP && defender.actionElapsedSec < 0.14f
        ) {
            return // Invulnerable evade startup / air tech!
        }

        val reach = when (attacker.action) {
            EmergentActionKind.HEAVY_CLEAVE, EmergentActionKind.SUPER_BLITZ -> 74f
            EmergentActionKind.SKY_LAUNCHER -> 68f
            EmergentActionKind.AIR_FLURRY, EmergentActionKind.SOMERSAULT_CROSSUP, EmergentActionKind.WALL_REBOUND -> 66f
            EmergentActionKind.DIVE_SLAM -> 70f
            EmergentActionKind.SUPER_BEAM_CLASH -> 190f
            else -> 60f
        }
        val dx = defender.arenaX - attacker.arenaX
        val dy = abs(defender.elev - attacker.elev)
        val inFrontOrCross = if (attacker.action == EmergentActionKind.SOMERSAULT_CROSSUP ||
            attacker.action == EmergentActionKind.AIR_FLURRY ||
            attacker.action == EmergentActionKind.WALL_REBOUND
        ) {
            abs(dx) <= reach
        } else {
            dx * attacker.facing >= -16f && abs(dx) <= reach
        }
        val verticalWindow = if (attacker.action == EmergentActionKind.SKY_LAUNCHER ||
            attacker.action == EmergentActionKind.DIVE_SLAM ||
            attacker.action == EmergentActionKind.SUPER_BEAM_CLASH
        ) {
            64f
        } else {
            44f
        }
        if (!inFrontOrCross || dy > verticalWindow) return

        attacker.actionHitConsumed = true
        attacker.superGauge = (attacker.superGauge + 0.12f).coerceIn(0f, 1f)
        val pushDir = if (abs(dx) >= 4f) sign(dx) else attacker.facing
        val contactX = (attacker.arenaX + defender.arenaX) * 0.5f
        val contactElev = ((attacker.elev + defender.elev) * 0.5f).coerceIn(0f, MAX_AIR_ELEV)

        // Super Beam initiation triggers dramatic mutual beam clash when opponent can answer!
        if (attacker.action == EmergentActionKind.SUPER_BEAM_CLASH) {
            if (defender.action != EmergentActionKind.HIT_LAUNCHED &&
                defender.action != EmergentActionKind.SUPER_BEAM_CLASH
            ) {
                startAction(defender, attacker, EmergentActionKind.SUPER_BEAM_CLASH, intensity)
            }
            triggerClashVfx(
                kind = ClashVisualKind.SUPER_BEAM_STRUGGLE,
                x = contactX,
                elev = contactElev,
                contactOffset = 46f,
                duration = 0.25f,
                shake = 1.9f
            )
            return
        }

        // Did defender guard?
        val isGuarding = defender.action == EmergentActionKind.GUARD_BRACE ||
            (defender.action.isCancelableControlState && rng.chance(if (intensity == BattleIntensity.STANDOFF) 0.52f else 0.34f))
        if (isGuarding && defender.elev < 14f && attacker.action != EmergentActionKind.SKY_LAUNCHER) {
            if (defender.action != EmergentActionKind.GUARD_BRACE) {
                startAction(defender, attacker, EmergentActionKind.GUARD_BRACE, intensity)
            }
            defender.guardBlockedHit = true
            defender.vx = pushDir * 155f
            defender.dustTimerSec = 0.18f
            defender.dustStrength = 0.85f
            triggerClashVfx(
                kind = ClashVisualKind.PARRY_SPARK,
                x = contactX,
                elev = contactElev,
                contactOffset = 42f,
                duration = 0.22f,
                shake = 1.2f
            )
            hitStopSec = 0.042f
            // Parry Riposte chance!
            if (intensity != BattleIntensity.STANDOFF && rng.chance(0.42f)) {
                defender.actionDurationSec = defender.actionElapsedSec + 0.09f
            }
            return
        }

        // Clean hit landed!
        when (attacker.action) {
            EmergentActionKind.SKY_LAUNCHER -> {
                defender.facing = -pushDir
                defender.action = EmergentActionKind.HIT_LAUNCHED
                defender.actionElapsedSec = 0f
                defender.actionDurationSec = 0.62f
                defender.vx = pushDir * 68f
                defender.vy = 375f
                defender.elev = maxOf(defender.elev, 6f)
                defender.juggleHitsTaken += 1
                defender.airHitElapsedSec = 0f
                triggerClashVfx(
                    kind = ClashVisualKind.LAUNCHER_PILLAR,
                    x = attacker.arenaX + pushDir * 14f,
                    elev = attacker.elev,
                    contactOffset = 44f,
                    duration = 0.32f,
                    shake = 1.9f
                )
                hitStopSec = 0.068f
            }
            EmergentActionKind.AIR_FLURRY -> {
                attacker.airComboCount += 1
                if (defender.elev > 8f) {
                    defender.facing = -pushDir
                    defender.action = EmergentActionKind.HIT_LAUNCHED
                    defender.actionElapsedSec = 0f
                    defender.actionDurationSec = 0.52f
                    defender.vx = pushDir * 72f
                    defender.vy = maxOf(defender.vy, 175f)
                    defender.juggleHitsTaken += 1
                } else {
                    defender.action = EmergentActionKind.HIT_STAGGER
                    defender.actionElapsedSec = 0f
                    defender.actionDurationSec = 0.26f
                    defender.vx = pushDir * 135f
                }
                triggerClashVfx(
                    kind = ClashVisualKind.AIR_CLASH_BURST,
                    x = contactX,
                    elev = contactElev,
                    contactOffset = 44f,
                    duration = 0.28f,
                    shake = 1.7f
                )
                hitStopSec = 0.052f
            }
            EmergentActionKind.DIVE_SLAM, EmergentActionKind.HEAVY_CLEAVE, EmergentActionKind.SUPER_BLITZ -> {
                defender.facing = -pushDir
                if (defender.elev > 14f) {
                    defender.action = EmergentActionKind.HIT_LAUNCHED
                    defender.actionElapsedSec = 0f
                    defender.actionDurationSec = 0.55f
                    defender.vx = pushDir * 215f
                    defender.vy = if (attacker.action == EmergentActionKind.DIVE_SLAM) -240f else 220f
                    defender.juggleHitsTaken += 1
                } else {
                    defender.action = EmergentActionKind.HIT_STAGGER
                    defender.actionElapsedSec = 0f
                    defender.actionDurationSec = 0.30f
                    defender.vx = pushDir * 210f
                    defender.dustTimerSec = 0.18f
                    defender.dustStrength = 0.9f
                }
                triggerClashVfx(
                    kind = ClashVisualKind.HEAVY_HIT_CROSS,
                    x = contactX,
                    elev = contactElev,
                    contactOffset = 44f,
                    duration = 0.28f,
                    shake = 1.8f
                )
                hitStopSec = 0.062f
            }
            else -> {
                defender.facing = -pushDir
                if (defender.elev > 14f) {
                    defender.action = EmergentActionKind.HIT_LAUNCHED
                    defender.actionElapsedSec = 0f
                    defender.actionDurationSec = 0.45f
                    defender.vx = pushDir * 110f
                    defender.vy = maxOf(defender.vy, 145f)
                    defender.juggleHitsTaken += 1
                } else {
                    defender.action = EmergentActionKind.HIT_STAGGER
                    defender.actionElapsedSec = 0f
                    defender.actionDurationSec = 0.24f
                    defender.vx = pushDir * 115f
                }
                triggerClashVfx(
                    kind = ClashVisualKind.PARRY_SPARK,
                    x = contactX,
                    elev = contactElev,
                    contactOffset = 42f,
                    duration = 0.22f,
                    shake = 1.1f
                )
                hitStopSec = 0.042f
            }
        }
    }

    private fun triggerClashVfx(
        kind: ClashVisualKind,
        x: Float,
        elev: Float,
        contactOffset: Float,
        duration: Float,
        shake: Float
    ) {
        clashKind = kind
        clashArenaX = x.coerceIn(8f, ARENA_WIDTH - 8f)
        clashElev = elev.coerceIn(0f, MAX_AIR_ELEV)
        clashContactOffset = contactOffset.coerceIn(2f, 64f)
        clashTimerSec = duration
        clashMaxDurationSec = duration.coerceAtLeast(0.05f)
        cameraShakeAmp = maxOf(cameraShakeAmp, shake)
        cameraShakeTimerSec = maxOf(cameraShakeTimerSec, duration * 0.8f)
    }

    private fun isInActiveFrames(f: FighterRuntime): Boolean {
        if (!f.action.isAttack) return false
        val start = f.action.startupSec
        val end = start + f.action.activeSec
        return f.actionElapsedSec >= start && f.actionElapsedSec <= end
    }

    private fun pickReactiveDefense(self: FighterRuntime, opp: FighterRuntime, intensity: BattleIntensity) {
        val cornered = self.arenaX < 28f || self.arenaX > ARENA_WIDTH - 28f
        var n = 0
        fun add(act: EmergentActionKind, w: Float) {
            if (w > 0.01f && n < candidateActions.size) {
                candidateActions[n] = act
                candidateWeights[n] = w
                n += 1
            }
        }
        add(EmergentActionKind.GUARD_BRACE, if (intensity == BattleIntensity.STANDOFF) 3.0f else 2.2f)
        add(EmergentActionKind.BACKDASH_HOP, if (cornered) 0.4f else 2.0f)
        if (cornered) {
            add(EmergentActionKind.WALL_REBOUND, if (intensity == BattleIntensity.STANDOFF) 0.8f else 3.8f)
            add(EmergentActionKind.SOMERSAULT_CROSSUP, 2.4f)
        } else if (intensity != BattleIntensity.STANDOFF) {
            add(EmergentActionKind.SOMERSAULT_CROSSUP, 1.4f)
        }
        if (opp.elev > 24f && intensity != BattleIntensity.STANDOFF) {
            // Emergent Anti-Air Sky Launcher against jump-ins!
            add(EmergentActionKind.SKY_LAUNCHER, 2.6f)
        }
        val chosen = sampleWeightedCandidate(n)
        startAction(self, opp, chosen, intensity)
    }

    private fun pickAndStartNextAction(
        self: FighterRuntime,
        opp: FighterRuntime,
        intensity: BattleIntensity,
        forceAggressive: Boolean
    ) {
        // If airborne when selecting next move, pick aerial options or fall to tech
        if (self.elev > 22f) {
            val chosenAir = when {
                opp.elev > 20f && abs(opp.arenaX - self.arenaX) < 88f && self.airComboCount < 2 ->
                    EmergentActionKind.AIR_FLURRY
                rng.chance(0.65f) -> EmergentActionKind.DIVE_SLAM
                else -> EmergentActionKind.AIR_TECH_RECOVER
            }
            startAction(self, opp, chosenAir, intensity)
            return
        }

        val dx = opp.arenaX - self.arenaX
        val dist = abs(dx)
        val cornered = (self.arenaX < 28f && opp.arenaX > self.arenaX) ||
            (self.arenaX > ARENA_WIDTH - 28f && opp.arenaX < self.arenaX)
        val oppLaunched = opp.elev > 30f

        var n = 0
        fun add(act: EmergentActionKind, w: Float) {
            if (w > 0.01f && n < candidateActions.size) {
                candidateActions[n] = act
                candidateWeights[n] = w
                n += 1
            }
        }

        when (intensity) {
            BattleIntensity.STANDOFF -> {
                if (!forceAggressive) add(EmergentActionKind.NEUTRAL_BOUNCE, 1.8f)
                add(EmergentActionKind.WALK_STEP, 2.4f)
                add(EmergentActionKind.DASH_FORWARD, if (dist > 78f) 2.2f else 0.8f)
                add(EmergentActionKind.BACKDASH_HOP, if (dist < 75f && !cornered) 1.6f else 0.4f)
                add(EmergentActionKind.LIGHT_POKE, if (dist < 68f) 2.2f else 0.3f)
                add(EmergentActionKind.JUMP_FORWARD, if (dist in 50f..140f) 1.3f else 0.5f)
                if (cornered || dist in 42f..92f) {
                    add(EmergentActionKind.SOMERSAULT_CROSSUP, if (cornered) 1.5f else 0.7f)
                }
            }
            BattleIntensity.SKIRMISH -> {
                if (!forceAggressive) add(EmergentActionKind.NEUTRAL_BOUNCE, 0.25f)
                add(EmergentActionKind.WALK_STEP, if (dist > 60f) 0.7f else 0.3f)
                add(EmergentActionKind.DASH_FORWARD, if (dist > 64f) 3.0f else 0.8f)
                add(EmergentActionKind.BACKDASH_HOP, if (dist < 56f && !cornered) 1.1f else 0.35f)
                add(EmergentActionKind.JUMP_FORWARD, if (dist in 46f..145f) 2.1f else 0.7f)
                add(
                    EmergentActionKind.SOMERSAULT_CROSSUP,
                    if (cornered) 3.0f else if (dist in 35f..115f) 2.0f else 0.6f
                )
                if (cornered) add(EmergentActionKind.WALL_REBOUND, 3.4f)
                add(EmergentActionKind.LIGHT_POKE, if (dist < 66f) 2.4f else 0.2f)
                add(EmergentActionKind.HEAVY_CLEAVE, if (dist < 78f) 2.3f else 0.5f)
                add(EmergentActionKind.SKY_LAUNCHER, if (dist < 74f || oppLaunched) 2.6f else 0.4f)
            }
            BattleIntensity.CLIMAX -> {
                if (!forceAggressive) add(EmergentActionKind.NEUTRAL_BOUNCE, 0.08f)
                add(EmergentActionKind.DASH_FORWARD, if (dist > 58f) 3.4f else 0.7f)
                add(EmergentActionKind.JUMP_FORWARD, if (dist in 42f..150f) 2.2f else 0.8f)
                add(
                    EmergentActionKind.SOMERSAULT_CROSSUP,
                    if (cornered) 3.2f else if (dist in 32f..115f) 2.4f else 0.9f
                )
                if (cornered) add(EmergentActionKind.WALL_REBOUND, 3.8f)
                add(EmergentActionKind.LIGHT_POKE, if (dist < 66f) 2.0f else 0.2f)
                add(EmergentActionKind.HEAVY_CLEAVE, if (dist < 82f) 2.7f else 0.6f)
                add(EmergentActionKind.SKY_LAUNCHER, if (dist < 78f || oppLaunched) 3.2f else 0.6f)
                if (self.superGauge >= 0.65f) {
                    add(EmergentActionKind.SUPER_BLITZ, 2.2f)
                    add(EmergentActionKind.SUPER_BEAM_CLASH, if (dist >= 65f) 2.4f else 1.2f)
                }
            }
            BattleIntensity.FINISHER -> {
                add(EmergentActionKind.FINISHER_SETTLE, 1f)
            }
        }

        val chosen = sampleWeightedCandidate(n)
        startAction(self, opp, chosen, intensity)
    }

    private fun sampleWeightedCandidate(count: Int): EmergentActionKind {
        if (count <= 0) return EmergentActionKind.NEUTRAL_BOUNCE
        var sum = 0f
        for (i in 0 until count) {
            sum += candidateWeights[i]
        }
        if (sum <= 0f) return candidateActions[0]
        var pick = rng.nextFloat() * sum
        for (i in 0 until count) {
            pick -= candidateWeights[i]
            if (pick <= 0f) return candidateActions[i]
        }
        return candidateActions[count - 1]
    }

    private fun startAction(
        self: FighterRuntime,
        opp: FighterRuntime,
        action: EmergentActionKind,
        intensity: BattleIntensity
    ) {
        val dx = opp.arenaX - self.arenaX
        if (abs(dx) >= 4f) {
            self.facing = sign(dx)
        }
        self.action = action
        self.actionElapsedSec = 0f
        self.actionHitConsumed = false
        self.actionCancelQueued = false
        self.guardBlockedHit = false
        self.wallKickedOff = false

        when (action) {
            EmergentActionKind.NEUTRAL_BOUNCE -> {
                self.actionDurationSec = when (intensity) {
                    BattleIntensity.STANDOFF -> rng.nextRange(0.14f, 0.30f)
                    BattleIntensity.SKIRMISH -> rng.nextRange(0.06f, 0.16f)
                    BattleIntensity.CLIMAX -> rng.nextRange(0.04f, 0.09f)
                    BattleIntensity.FINISHER -> 0.50f
                }
            }
            EmergentActionKind.WALK_STEP -> {
                val dist = abs(dx)
                self.walkDir = when {
                    dist > 95f -> self.facing
                    dist < 52f -> -self.facing
                    rng.chance(0.55f) -> self.facing
                    else -> -self.facing
                }
                self.actionDurationSec = rng.nextRange(0.18f, 0.34f)
            }
            EmergentActionKind.DASH_FORWARD -> {
                self.vx = self.facing * 245f
                self.dustTimerSec = 0.14f
                self.dustStrength = 0.85f
                self.actionDurationSec = rng.nextRange(0.22f, 0.32f)
            }
            EmergentActionKind.BACKDASH_HOP -> {
                self.vx = -self.facing * 195f
                self.vy = 165f
                self.dustTimerSec = 0.14f
                self.dustStrength = 0.72f
                self.actionDurationSec = 0.36f
            }
            EmergentActionKind.JUMP_FORWARD -> {
                self.vx = self.facing * rng.nextRange(135f, 185f)
                self.vy = rng.nextRange(305f, 350f)
                self.dustTimerSec = 0.14f
                self.dustStrength = 0.75f
                self.actionDurationSec = 0.82f
            }
            EmergentActionKind.SOMERSAULT_CROSSUP -> {
                self.vx = self.facing * rng.nextRange(230f, 275f)
                self.vy = rng.nextRange(330f, 370f)
                self.spinSign = +1f
                self.dustTimerSec = 0.14f
                self.dustStrength = 0.85f
                self.actionDurationSec = 0.78f
            }
            EmergentActionKind.WALL_REBOUND -> {
                val nearLeft = self.arenaX < ARENA_WIDTH * 0.5f
                self.arenaX = if (nearLeft) 2f else ARENA_WIDTH - 2f
                self.wallBounceSide = if (nearLeft) -1 else +1
                self.wallBounceTimerSec = 0.24f
                self.wallKickedOff = false
                self.spinSign = +1f
                self.actionDurationSec = 0.74f
            }
            EmergentActionKind.LIGHT_POKE -> {
                self.vx = self.facing * 65f
                self.actionDurationSec = action.totalSec
            }
            EmergentActionKind.HEAVY_CLEAVE -> {
                self.vx = self.facing * 150f
                self.dustTimerSec = 0.12f
                self.dustStrength = 0.75f
                self.actionDurationSec = action.totalSec
            }
            EmergentActionKind.SKY_LAUNCHER -> {
                self.vx = self.facing * 40f
                self.actionDurationSec = action.totalSec
            }
            EmergentActionKind.AIR_FLURRY -> {
                self.vy = maxOf(self.vy, 95f)
                self.actionDurationSec = action.totalSec
            }
            EmergentActionKind.DIVE_SLAM -> {
                self.vx = self.facing * 240f
                self.vy = -370f
                self.actionDurationSec = action.totalSec
            }
            EmergentActionKind.GUARD_BRACE -> {
                self.actionDurationSec = rng.nextRange(0.22f, 0.30f)
            }
            EmergentActionKind.AIR_TECH_RECOVER -> {
                val awayDir = if (self.arenaX <= opp.arenaX) -1f else +1f
                self.vx = awayDir * 170f
                self.vy = 185f
                self.spinSign = -1f
                self.juggleHitsTaken = 0
                self.airHitElapsedSec = 0f
                self.actionDurationSec = 0.44f
            }
            EmergentActionKind.SUPER_BLITZ -> {
                self.superGauge = (self.superGauge - 0.5f).coerceAtLeast(0f)
                self.vx = self.facing * 305f
                self.vy = 105f
                self.dustTimerSec = 0.16f
                self.dustStrength = 1.0f
                self.actionDurationSec = action.totalSec
            }
            EmergentActionKind.SUPER_BEAM_CLASH -> {
                self.superGauge = (self.superGauge - 0.5f).coerceAtLeast(0f)
                self.actionDurationSec = action.totalSec
            }
            EmergentActionKind.HIT_STAGGER, EmergentActionKind.HIT_LAUNCHED, EmergentActionKind.FINISHER_SETTLE -> {
                self.actionDurationSec = action.totalSec
            }
        }
    }

    private fun buildSnapshot(): EmergentBoutSnapshot {
        val stateA = buildFighterSimState(heroA)
        val stateB = buildFighterSimState(heroB)
        val clashPower = if (clashTimerSec > 0f && clashKind != ClashVisualKind.NONE) {
            (clashTimerSec / clashMaxDurationSec).coerceIn(0f, 1f)
        } else {
            0f
        }
        return EmergentBoutSnapshot(
            heroA = stateA,
            heroB = stateB,
            clashKind = if (clashPower > 0.02f) clashKind else ClashVisualKind.NONE,
            clashArenaX = clashArenaX,
            clashElev = clashElev,
            clashPower = clashPower,
            cameraShakeAmp = if (cameraShakeTimerSec > 0f) cameraShakeAmp else 0f,
            simTimeSec = simTimeSec,
            clashContactOffset = clashContactOffset
        )
    }

    private fun buildFighterSimState(f: FighterRuntime): FighterSimState {
        val p = (f.actionElapsedSec / f.actionDurationSec.coerceAtLeast(0.05f)).coerceIn(0f, 1f)
        val (trailDx, trailElevDy) = f.delayedTrailOffset(slotsBack = 3)
        val inHitFreeze = hitStopSec > 0f && (
            f.action.isAttack ||
                f.action == EmergentActionKind.GUARD_BRACE ||
                f.action == EmergentActionKind.HIT_STAGGER ||
                f.action == EmergentActionKind.HIT_LAUNCHED
            )
        val shake = if (inHitFreeze) sin(simTimeSec * 140f) * 2.2f else 0f

        val move = mapToFighterMove(f)
        val bounce = 0.5f + 0.5f * sin(simTimeSec * 8.2f + if (f === heroB) 1.5f else 0f)

        val torsoLeanDeg: Float
        val bodySpinDeg: Float
        val crouchDepth: Float
        val legStride: Float
        val kneeLift: Float
        val weaponAngleDeg: Float
        val weaponThrust: Float
        val afterimageCount: Int

        when (f.action) {
            EmergentActionKind.NEUTRAL_BOUNCE, EmergentActionKind.WALK_STEP -> {
                torsoLeanDeg = 4f + bounce * 4f
                bodySpinDeg = 0f
                crouchDepth = 0.16f + bounce * 0.18f
                legStride = if (f.action == EmergentActionKind.WALK_STEP) 0.55f * sin(simTimeSec * 16f) else 0.42f
                kneeLift = 0f
                weaponAngleDeg = -56f + sin(simTimeSec * 5f) * 9f
                weaponThrust = 0.15f
                afterimageCount = 0
            }
            EmergentActionKind.DASH_FORWARD -> {
                torsoLeanDeg = 22f
                bodySpinDeg = 0f
                crouchDepth = 0.42f
                legStride = 0.92f
                kneeLift = 0.12f
                weaponAngleDeg = -42f + p * 34f
                weaponThrust = 0.85f
                afterimageCount = 2
            }
            EmergentActionKind.BACKDASH_HOP -> {
                torsoLeanDeg = -14f
                bodySpinDeg = 0f
                crouchDepth = 0.28f
                legStride = -0.35f
                kneeLift = 0.62f * sin(PI.toFloat() * p)
                weaponAngleDeg = -46f
                weaponThrust = 0.25f
                afterimageCount = 1
            }
            EmergentActionKind.JUMP_FORWARD -> {
                torsoLeanDeg = 16f
                bodySpinDeg = 0f
                crouchDepth = if (p < 0.14f) 0.55f else 0.18f
                legStride = 0.45f
                kneeLift = 0.78f * sin(PI.toFloat() * p)
                weaponAngleDeg = lerp(-68f, 18f, p)
                weaponThrust = 0.6f
                afterimageCount = if (f.elev > 14f) 1 else 0
            }
            EmergentActionKind.SOMERSAULT_CROSSUP, EmergentActionKind.WALL_REBOUND, EmergentActionKind.AIR_TECH_RECOVER -> {
                val spinFrac = if (f.action == EmergentActionKind.WALL_REBOUND && !f.wallKickedOff) {
                    0f
                } else {
                    smoothStep(
                        p
                    )
                }
                torsoLeanDeg = 18f
                bodySpinDeg = 360f * spinFrac * f.spinSign
                crouchDepth = if (f.action == EmergentActionKind.WALL_REBOUND && !f.wallKickedOff) 0.75f else 0.24f
                legStride = -0.3f
                kneeLift = 0.90f
                weaponAngleDeg = -28f + 46f * p
                weaponThrust = if (f.action == EmergentActionKind.AIR_TECH_RECOVER) 0.3f else 0.85f
                afterimageCount = 2
            }
            EmergentActionKind.LIGHT_POKE, EmergentActionKind.HEAVY_CLEAVE -> {
                val swing = sin(PI.toFloat() * p)
                val heavy = f.action == EmergentActionKind.HEAVY_CLEAVE
                torsoLeanDeg = (if (heavy) 24f else 16f) * swing
                bodySpinDeg = 0f
                crouchDepth = 0.36f
                legStride = (if (heavy) 0.95f else 0.7f) * swing
                kneeLift = 0f
                weaponAngleDeg = if (heavy) lerp(-105f, 34f, p) else lerp(-62f, 16f, p)
                weaponThrust = swing * if (heavy) 1.0f else 0.8f
                afterimageCount = if (heavy) 2 else 1
            }
            EmergentActionKind.SKY_LAUNCHER -> {
                val prep = p < 0.18f
                torsoLeanDeg = 20f
                bodySpinDeg = 0f
                crouchDepth = if (prep) 0.78f else 0.18f
                legStride = 0.72f
                kneeLift = if (prep) 0f else 0.85f
                weaponAngleDeg = lerp(38f, -112f, p)
                weaponThrust = 1f
                afterimageCount = if (prep) 0 else 3
            }
            EmergentActionKind.AIR_FLURRY -> {
                val flurry = sin(p * PI.toFloat() * 3f)
                torsoLeanDeg = 22f
                bodySpinDeg = 0f
                crouchDepth = 0.2f
                legStride = 0.75f * flurry
                kneeLift = 0.8f
                weaponAngleDeg = -22f + flurry * 64f
                weaponThrust = 0.95f
                afterimageCount = 2
            }
            EmergentActionKind.DIVE_SLAM -> {
                torsoLeanDeg = 32f
                bodySpinDeg = 0f
                crouchDepth = 0.26f
                legStride = 0.9f
                kneeLift = 0.52f
                weaponAngleDeg = lerp(-86f, 36f, p)
                weaponThrust = 1f
                afterimageCount = 3
            }
            EmergentActionKind.GUARD_BRACE, EmergentActionKind.HIT_STAGGER -> {
                torsoLeanDeg = -16f
                bodySpinDeg = 0f
                crouchDepth = 0.56f
                legStride = 0.85f
                kneeLift = 0f
                weaponAngleDeg = if (f.action == EmergentActionKind.GUARD_BRACE) -46f else -95f
                weaponThrust = 0.4f
                afterimageCount = if (abs(f.vx) > 90f) 1 else 0
            }
            EmergentActionKind.HIT_LAUNCHED -> {
                torsoLeanDeg = -28f
                bodySpinDeg = -24f - p * 35f
                crouchDepth = 0.22f
                legStride = -0.58f
                kneeLift = 0.76f
                weaponAngleDeg = -110f
                weaponThrust = 0.3f
                afterimageCount = 2
            }
            EmergentActionKind.SUPER_BLITZ, EmergentActionKind.SUPER_BEAM_CLASH -> {
                torsoLeanDeg = 22f
                bodySpinDeg = 0f
                crouchDepth = 0.34f
                legStride = 0.85f
                kneeLift = if (f.elev > 8f) 0.48f else 0f
                weaponAngleDeg = -10f + sin(simTimeSec * 20f) * 16f
                weaponThrust = 1f
                afterimageCount = 3
            }
            EmergentActionKind.FINISHER_SETTLE -> {
                torsoLeanDeg = -6f + 2f * bounce
                bodySpinDeg = 0f
                crouchDepth = 0.24f + 0.08f * bounce
                legStride = 0.55f
                kneeLift = 0f
                weaponAngleDeg = if (f === heroA) -118f else -56f
                weaponThrust = 0.2f
                afterimageCount = 0
            }
        }

        val dust = if (f.dustTimerSec > 0f) (f.dustTimerSec / 0.16f).coerceIn(0f, 1f) * f.dustStrength else 0f
        return FighterSimState(
            arenaX = f.arenaX,
            elev = f.elev,
            facing = f.facing,
            move = move,
            action = f.action,
            actionProgress = p,
            torsoLeanDeg = torsoLeanDeg,
            bodySpinDeg = bodySpinDeg,
            crouchDepth = crouchDepth,
            legStride = legStride,
            kneeLift = kneeLift,
            weaponAngleDeg = weaponAngleDeg,
            weaponThrust = weaponThrust,
            afterimageCount = afterimageCount,
            trailArenaDx = trailDx,
            trailElevDy = trailElevDy,
            dustIntensity = dust,
            wallBounceSide = if (f.wallBounceTimerSec > 0f) f.wallBounceSide else 0,
            hitShakeX = shake
        )
    }

    private fun mapToFighterMove(f: FighterRuntime): FighterMove = when (f.action) {
        EmergentActionKind.NEUTRAL_BOUNCE, EmergentActionKind.WALK_STEP -> FighterMove.IDLE_BOUNCE
        EmergentActionKind.DASH_FORWARD, EmergentActionKind.LIGHT_POKE, EmergentActionKind.HEAVY_CLEAVE, EmergentActionKind.SUPER_BLITZ -> FighterMove.STEP_DASH
        EmergentActionKind.BACKDASH_HOP, EmergentActionKind.AIR_TECH_RECOVER -> FighterMove.BACKDASH_HOP
        EmergentActionKind.JUMP_FORWARD -> FighterMove.JUMP_STRIKE
        EmergentActionKind.SOMERSAULT_CROSSUP -> FighterMove.SOMERSAULT_CROSSUP
        EmergentActionKind.WALL_REBOUND -> FighterMove.WALL_REBOUND
        EmergentActionKind.SKY_LAUNCHER -> FighterMove.LAUNCHER_ASCENT
        EmergentActionKind.AIR_FLURRY -> FighterMove.AERIAL_RAVE
        EmergentActionKind.DIVE_SLAM -> FighterMove.DIVING_SLAM
        EmergentActionKind.GUARD_BRACE, EmergentActionKind.HIT_STAGGER -> FighterMove.GUARD_SLIDE
        EmergentActionKind.HIT_LAUNCHED -> FighterMove.HIT_AIRBORNE
        EmergentActionKind.SUPER_BEAM_CLASH -> FighterMove.SUPER_CLASH
        EmergentActionKind.FINISHER_SETTLE -> FighterMove.FINISHER_POSE
    }
}

/**
 * Resolves full-bleed virtual stage dimensions for any panel aspect ratio.
 */
internal fun resolveStageMetrics(canvasWidthPx: Float, canvasHeightPx: Float): StageMetrics {
    if (!canvasWidthPx.isFinite() || !canvasHeightPx.isFinite() ||
        canvasWidthPx <= 1f || canvasHeightPx <= 1f
    ) {
        val fallbackGround = MIN_STAGE_VIRTUAL_H - STAGE_GROUND_CLEARANCE
        return StageMetrics(
            scale = 1f,
            stageW = MIN_STAGE_VIRTUAL_W,
            stageH = MIN_STAGE_VIRTUAL_H,
            groundY = fallbackGround,
            minFootY = FIGHTER_HEAD_CLEARANCE_Y.coerceAtMost(fallbackGround - 28f)
        )
    }
    val rawScale = minOf(
        canvasWidthPx / MIN_STAGE_VIRTUAL_W,
        canvasHeightPx / MIN_STAGE_VIRTUAL_H
    )
    val scale = if (rawScale.isFinite() && rawScale > 0.01f) rawScale else 1f
    val stageW = (canvasWidthPx / scale).coerceIn(MIN_STAGE_VIRTUAL_W, 480f)
    val stageH = (canvasHeightPx / scale).coerceIn(MIN_STAGE_VIRTUAL_H, 360f)
    val groundY = stageH - STAGE_GROUND_CLEARANCE
    val minFootY = FIGHTER_HEAD_CLEARANCE_Y.coerceAtMost(groundY - 28f)
    return StageMetrics(
        scale = scale,
        stageW = stageW,
        stageH = stageH,
        groundY = groundY,
        minFootY = minFootY
    )
}

/**
 * Transforms a right-facing local anchor point into world stage coordinates using the exact same
 * horizontal mirror + rotation convention used by Canvas `withTransform`.
 */
internal fun transformFighterPoint(
    localX: Float,
    localY: Float,
    pivotX: Float,
    pivotY: Float,
    mirrorX: Boolean,
    spinDeg: Float
): Pair<Float, Float> {
    val dx = if (mirrorX) -(localX - pivotX) else (localX - pivotX)
    val dy = localY - pivotY
    val worldDeg = if (mirrorX) -spinDeg else spinDeg
    val rad = worldDeg * CHOREO_DEG_TO_RAD
    val c = cos(rad)
    val s = sin(rad)
    val rx = pivotX + dx * c - dy * s
    val ry = pivotY + dx * s + dy * c
    return rx to ry
}

/**
 * Projects an immutable canonical [EmergentBoutSnapshot] onto responsive [StageMetrics] with
 * matchup flight hover flavor while keeping both fighters strictly within stage margins.
 */
internal fun projectBoutToStage(
    bout: EmergentBoutSnapshot,
    matchup: TheaterMatchup,
    snapshot: BattleTempoSnapshot,
    phaseSec: Float,
    metrics: StageMetrics,
    impactPulse: Float
): BoutChoreographyFrame {
    val minX = FIGHTER_SIDE_MARGIN.coerceAtMost(metrics.stageW * 0.45f)
    val maxX = (metrics.stageW - minX).coerceAtLeast(minX + 1f)
    val usableW = (maxX - minX).coerceAtLeast(1f)
    val maxStageElev = (metrics.groundY - metrics.minFootY).coerceAtLeast(28f)
    val xScale = usableW / ARENA_WIDTH
    val yScale = maxStageElev / MAX_AIR_ELEV

    fun mapX(arenaX: Float): Float = (minX + (arenaX / ARENA_WIDTH).coerceIn(0f, 1f) * usableW).coerceIn(minX, maxX)

    val hoverBiasB = computeHoverBias(matchup, snapshot.intensity, phaseSec, bout.heroB.elev / MAX_AIR_ELEV)
    val hoverBiasA = computeWukongCloudHoverBias(matchup, snapshot.intensity, phaseSec, bout.heroA.elev / MAX_AIR_ELEV)

    val footYA = (metrics.groundY - (bout.heroA.elev / MAX_AIR_ELEV).coerceIn(0f, 1f) * maxStageElev - hoverBiasA)
        .coerceIn(metrics.minFootY, metrics.groundY)
    val footYB = (metrics.groundY - (bout.heroB.elev / MAX_AIR_ELEV).coerceIn(0f, 1f) * maxStageElev - hoverBiasB)
        .coerceIn(metrics.minFootY, metrics.groundY)

    val poseA = bout.heroA.toFighterPose(
        x = mapX(bout.heroA.arenaX),
        footY = footYA,
        groundY = metrics.groundY,
        xScale = xScale,
        yScale = yScale
    )
    val poseB = bout.heroB.toFighterPose(
        x = mapX(bout.heroB.arenaX),
        footY = footYB,
        groundY = metrics.groundY,
        xScale = xScale,
        yScale = yScale
    )

    val clashX = mapX(bout.clashArenaX)
    val clashFootY = metrics.groundY - (bout.clashElev / MAX_AIR_ELEV).coerceIn(0f, 1f) * maxStageElev
    val clashY = (clashFootY - bout.clashContactOffset)
        .coerceIn(12f, (metrics.groundY - 4f).coerceAtLeast(12f))
    val shakePhase = if (phaseSec.isFinite()) phaseSec else 0f
    val shakeAmp = bout.cameraShakeAmp
    val shakeX = shakeAmp * sin(shakePhase * 52f)
    val shakeY = shakeAmp * cos(shakePhase * 47f)

    val pulseBoost = if (impactPulse.isFinite()) impactPulse.coerceIn(0f, 1f) * 0.35f else 0f
    val clashPower = maxOf(
        bout.clashPower,
        if (bout.clashKind != ClashVisualKind.NONE) pulseBoost else 0f
    ).coerceIn(0f, 1f)

    return BoutChoreographyFrame(
        heroA = poseA,
        heroB = poseB,
        clashKind = bout.clashKind,
        clashX = clashX,
        clashY = clashY,
        clashPower = clashPower,
        cameraShakeX = shakeX,
        cameraShakeY = shakeY
    )
}

private fun FighterSimState.toFighterPose(
    x: Float,
    footY: Float,
    groundY: Float,
    xScale: Float,
    yScale: Float
): FighterPose = FighterPose(
    x = x,
    footY = footY,
    facing = if (facing >= 0f) 1f else -1f,
    isAirborne = footY < groundY - 2.5f,
    move = move,
    beatProgress = actionProgress,
    torsoLeanDeg = torsoLeanDeg,
    bodySpinDeg = bodySpinDeg,
    crouchDepth = crouchDepth,
    legStride = legStride,
    kneeLift = kneeLift,
    weaponAngleDeg = weaponAngleDeg,
    weaponThrust = weaponThrust,
    afterimageCount = afterimageCount,
    trailDx = (trailArenaDx * xScale).coerceIn(-16f, 16f),
    trailDy = (-trailElevDy * yScale).coerceIn(-14f, 14f),
    dustIntensity = dustIntensity,
    wallBounceSide = wallBounceSide,
    hitShakeX = hitShakeX
)

private fun computeHoverBias(
    matchup: TheaterMatchup,
    intensity: BattleIntensity,
    phaseSec: Float,
    rawElevFrac: Float
): Float {
    if (matchup != TheaterMatchup.WUKONG_VS_SUPERMAN) return 0f
    val baseHover = when (intensity) {
        BattleIntensity.STANDOFF -> 12f + 2.5f * sin(phaseSec * 2.8f)
        BattleIntensity.SKIRMISH -> 15f + 2.5f * sin(phaseSec * 4.5f)
        BattleIntensity.CLIMAX -> 18f + 3f * sin(phaseSec * 7.2f)
        BattleIntensity.FINISHER -> 4f
    }
    return baseHover * (1f - rawElevFrac.coerceIn(0f, 1f))
}

private fun computeWukongCloudHoverBias(
    matchup: TheaterMatchup,
    intensity: BattleIntensity,
    phaseSec: Float,
    rawElevFrac: Float
): Float {
    if (matchup != TheaterMatchup.WUKONG_VS_SUPERMAN) return 0f
    if (intensity == BattleIntensity.FINISHER) return 2f
    val base = when (intensity) {
        BattleIntensity.STANDOFF -> 4f + 1.5f * sin(phaseSec * 3.1f)
        else -> 6f + 2f * sin(phaseSec * 5.2f)
    }
    return base * (1f - rawElevFrac.coerceIn(0f, 1f))
}

private fun smoothStep(t: Float): Float {
    val c = t.coerceIn(0f, 1f)
    return c * c * (3f - 2f * c)
}

private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t.coerceIn(0f, 1f)
