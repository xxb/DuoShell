/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

internal const val MIN_STAGE_VIRTUAL_W = 236f
internal const val MIN_STAGE_VIRTUAL_H = 164f
internal const val STAGE_GROUND_CLEARANCE = 10f
internal const val FIGHTER_SIDE_MARGIN = 26f
internal const val FIGHTER_HEAD_CLEARANCE_Y = 88f

internal const val ARENA_WIDTH = 260f
internal const val MAX_AIR_ELEV = 108f

internal const val MAX_SUBSTEP_SEC = 1f / 120f
internal const val GRAVITY = 820f
internal const val TRAIL_HISTORY_SLOTS = 8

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

internal data class FighterTransform(
    val pivotX: Float,
    val pivotY: Float,
    val mirrorX: Boolean,
    val spinDeg: Float
)

internal data class BoutProjectionTiming(
    val phaseSec: Float,
    val impactPulse: Float
)

internal data class ClashVfxSpec(
    val kind: ClashVisualKind,
    val x: Float,
    val elev: Float,
    val contactOffset: Float,
    val duration: Float,
    val shake: Float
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
