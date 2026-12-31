/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

private data class ActionPoseParams(
    val torsoLeanDeg: Float,
    val bodySpinDeg: Float,
    val crouchDepth: Float,
    val legStride: Float,
    val kneeLift: Float,
    val weaponAngleDeg: Float,
    val weaponThrust: Float,
    val afterimageCount: Int
)

internal fun BoutSimContext.buildBoutSnapshot(): EmergentBoutSnapshot {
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

private fun BoutSimContext.buildFighterSimState(f: FighterRuntime): FighterSimState {
    val p = (f.actionElapsedSec / f.actionDurationSec.coerceAtLeast(0.05f)).coerceIn(0f, 1f)
    val (trailDx, trailElevDy) = f.delayedTrailOffset(slotsBack = 3)
    val inHitFreeze = hitStopSec > 0f && (f.action.isAttack || f.action in HIT_FREEZE_REACTIONS)
    val shake = if (inHitFreeze) sin(simTimeSec * 140f) * 2.2f else 0f
    val bounce = 0.5f + 0.5f * sin(simTimeSec * 8.2f + if (f === heroB) 1.5f else 0f)
    val pose = resolveActionPose(f, p, bounce, simTimeSec, isHeroA = f === heroA)
    val dust = if (f.dustTimerSec > 0f) (f.dustTimerSec / 0.16f).coerceIn(0f, 1f) * f.dustStrength else 0f

    return FighterSimState(
        arenaX = f.arenaX,
        elev = f.elev,
        facing = f.facing,
        move = mapToFighterMove(f),
        action = f.action,
        actionProgress = p,
        torsoLeanDeg = pose.torsoLeanDeg,
        bodySpinDeg = pose.bodySpinDeg,
        crouchDepth = pose.crouchDepth,
        legStride = pose.legStride,
        kneeLift = pose.kneeLift,
        weaponAngleDeg = pose.weaponAngleDeg,
        weaponThrust = pose.weaponThrust,
        afterimageCount = pose.afterimageCount,
        trailArenaDx = trailDx,
        trailElevDy = trailElevDy,
        dustIntensity = dust,
        wallBounceSide = if (f.wallBounceTimerSec > 0f) f.wallBounceSide else 0,
        hitShakeX = shake
    )
}

private val HIT_FREEZE_REACTIONS = setOf(
    EmergentActionKind.GUARD_BRACE,
    EmergentActionKind.HIT_STAGGER,
    EmergentActionKind.HIT_LAUNCHED
)

private fun resolveActionPose(
    f: FighterRuntime,
    p: Float,
    bounce: Float,
    simTimeSec: Float,
    isHeroA: Boolean
): ActionPoseParams = when (f.action) {
    EmergentActionKind.NEUTRAL_BOUNCE,
    EmergentActionKind.WALK_STEP,
    EmergentActionKind.DASH_FORWARD,
    EmergentActionKind.BACKDASH_HOP,
    EmergentActionKind.JUMP_FORWARD,
    EmergentActionKind.SOMERSAULT_CROSSUP,
    EmergentActionKind.WALL_REBOUND,
    EmergentActionKind.AIR_TECH_RECOVER -> resolveMobilityPose(f, p, bounce, simTimeSec)
    else -> resolveCombatPose(f, p, bounce, simTimeSec, isHeroA)
}

private fun resolveMobilityPose(f: FighterRuntime, p: Float, bounce: Float, simTimeSec: Float): ActionPoseParams =
    when (f.action) {
        EmergentActionKind.NEUTRAL_BOUNCE, EmergentActionKind.WALK_STEP -> ActionPoseParams(
            torsoLeanDeg = 4f + bounce * 4f,
            bodySpinDeg = 0f,
            crouchDepth = 0.16f + bounce * 0.18f,
            legStride = if (f.action == EmergentActionKind.WALK_STEP) 0.55f * sin(simTimeSec * 16f) else 0.42f,
            kneeLift = 0f,
            weaponAngleDeg = -56f + sin(simTimeSec * 5f) * 9f,
            weaponThrust = 0.15f,
            afterimageCount = 0
        )
        EmergentActionKind.DASH_FORWARD -> ActionPoseParams(22f, 0f, 0.42f, 0.92f, 0.12f, -42f + p * 34f, 0.85f, 2)
        EmergentActionKind.BACKDASH_HOP -> ActionPoseParams(
            torsoLeanDeg = -14f,
            bodySpinDeg = 0f,
            crouchDepth = 0.28f,
            legStride = -0.35f,
            kneeLift = 0.62f * sin(PI.toFloat() * p),
            weaponAngleDeg = -46f,
            weaponThrust = 0.25f,
            afterimageCount = 1
        )
        EmergentActionKind.JUMP_FORWARD -> ActionPoseParams(
            torsoLeanDeg = 16f,
            bodySpinDeg = 0f,
            crouchDepth = if (p < 0.14f) 0.55f else 0.18f,
            legStride = 0.45f,
            kneeLift = 0.78f * sin(PI.toFloat() * p),
            weaponAngleDeg = choreoLerp(-68f, 18f, p),
            weaponThrust = 0.6f,
            afterimageCount = if (f.elev > 14f) 1 else 0
        )
        else -> {
            val heldWall = f.action == EmergentActionKind.WALL_REBOUND && !f.wallKickedOff
            val spinFrac = if (heldWall) 0f else choreoSmoothStep(p)
            ActionPoseParams(
                torsoLeanDeg = 18f,
                bodySpinDeg = 360f * spinFrac * f.spinSign,
                crouchDepth = if (heldWall) 0.75f else 0.24f,
                legStride = -0.3f,
                kneeLift = 0.90f,
                weaponAngleDeg = -28f + 46f * p,
                weaponThrust = if (f.action == EmergentActionKind.AIR_TECH_RECOVER) 0.3f else 0.85f,
                afterimageCount = 2
            )
        }
    }

private fun resolveCombatPose(
    f: FighterRuntime,
    p: Float,
    bounce: Float,
    simTimeSec: Float,
    isHeroA: Boolean
): ActionPoseParams = when (f.action) {
    EmergentActionKind.LIGHT_POKE,
    EmergentActionKind.HEAVY_CLEAVE,
    EmergentActionKind.SKY_LAUNCHER,
    EmergentActionKind.AIR_FLURRY,
    EmergentActionKind.DIVE_SLAM -> resolveStrikePose(f, p)
    else -> resolveReactionAndSuperPose(f, p, bounce, simTimeSec, isHeroA)
}

private fun resolveStrikePose(f: FighterRuntime, p: Float): ActionPoseParams = when (f.action) {
    EmergentActionKind.LIGHT_POKE, EmergentActionKind.HEAVY_CLEAVE -> {
        val swing = sin(PI.toFloat() * p)
        val heavy = f.action == EmergentActionKind.HEAVY_CLEAVE
        ActionPoseParams(
            torsoLeanDeg = (if (heavy) 24f else 16f) * swing,
            bodySpinDeg = 0f,
            crouchDepth = 0.36f,
            legStride = (if (heavy) 0.95f else 0.7f) * swing,
            kneeLift = 0f,
            weaponAngleDeg = if (heavy) choreoLerp(-105f, 34f, p) else choreoLerp(-62f, 16f, p),
            weaponThrust = swing * if (heavy) 1.0f else 0.8f,
            afterimageCount = if (heavy) 2 else 1
        )
    }
    EmergentActionKind.SKY_LAUNCHER -> {
        val prep = p < 0.18f
        ActionPoseParams(
            torsoLeanDeg = 20f,
            bodySpinDeg = 0f,
            crouchDepth = if (prep) 0.78f else 0.18f,
            legStride = 0.72f,
            kneeLift = if (prep) 0f else 0.85f,
            weaponAngleDeg = choreoLerp(38f, -112f, p),
            weaponThrust = 1f,
            afterimageCount = if (prep) 0 else 3
        )
    }
    EmergentActionKind.AIR_FLURRY -> {
        val flurry = sin(p * PI.toFloat() * 3f)
        ActionPoseParams(22f, 0f, 0.2f, 0.75f * flurry, 0.8f, -22f + flurry * 64f, 0.95f, 2)
    }
    else -> ActionPoseParams(32f, 0f, 0.26f, 0.9f, 0.52f, choreoLerp(-86f, 36f, p), 1f, 3)
}

private fun resolveReactionAndSuperPose(
    f: FighterRuntime,
    p: Float,
    bounce: Float,
    simTimeSec: Float,
    isHeroA: Boolean
): ActionPoseParams = when (f.action) {
    EmergentActionKind.GUARD_BRACE, EmergentActionKind.HIT_STAGGER -> ActionPoseParams(
        torsoLeanDeg = -16f,
        bodySpinDeg = 0f,
        crouchDepth = 0.56f,
        legStride = 0.85f,
        kneeLift = 0f,
        weaponAngleDeg = if (f.action == EmergentActionKind.GUARD_BRACE) -46f else -95f,
        weaponThrust = 0.4f,
        afterimageCount = if (abs(f.vx) > 90f) 1 else 0
    )
    EmergentActionKind.HIT_LAUNCHED -> ActionPoseParams(-28f, -24f - p * 35f, 0.22f, -0.58f, 0.76f, -110f, 0.3f, 2)
    EmergentActionKind.SUPER_BLITZ, EmergentActionKind.SUPER_BEAM_CLASH -> ActionPoseParams(
        torsoLeanDeg = 22f,
        bodySpinDeg = 0f,
        crouchDepth = 0.34f,
        legStride = 0.85f,
        kneeLift = if (f.elev > 8f) 0.48f else 0f,
        weaponAngleDeg = -10f + sin(simTimeSec * 20f) * 16f,
        weaponThrust = 1f,
        afterimageCount = 3
    )
    else -> ActionPoseParams(
        torsoLeanDeg = -6f + 2f * bounce,
        bodySpinDeg = 0f,
        crouchDepth = 0.24f + 0.08f * bounce,
        legStride = 0.55f,
        kneeLift = 0f,
        weaponAngleDeg = if (isHeroA) -118f else -56f,
        weaponThrust = 0.2f,
        afterimageCount = 0
    )
}

private fun mapToFighterMove(f: FighterRuntime): FighterMove = when (f.action) {
    EmergentActionKind.NEUTRAL_BOUNCE, EmergentActionKind.WALK_STEP -> FighterMove.IDLE_BOUNCE
    EmergentActionKind.DASH_FORWARD,
    EmergentActionKind.LIGHT_POKE,
    EmergentActionKind.HEAVY_CLEAVE,
    EmergentActionKind.SUPER_BLITZ -> FighterMove.STEP_DASH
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
