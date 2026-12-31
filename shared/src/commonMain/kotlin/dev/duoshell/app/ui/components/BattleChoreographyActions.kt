/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import kotlin.math.abs
import kotlin.math.sign

internal fun BoutSimContext.startAction(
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
    initActionKinematics(self, opp, action, intensity, dx)
}

private fun BoutSimContext.initActionKinematics(
    self: FighterRuntime,
    opp: FighterRuntime,
    action: EmergentActionKind,
    intensity: BattleIntensity,
    dx: Float
) {
    when (action) {
        EmergentActionKind.NEUTRAL_BOUNCE,
        EmergentActionKind.WALK_STEP,
        EmergentActionKind.DASH_FORWARD,
        EmergentActionKind.BACKDASH_HOP,
        EmergentActionKind.JUMP_FORWARD,
        EmergentActionKind.SOMERSAULT_CROSSUP,
        EmergentActionKind.WALL_REBOUND,
        EmergentActionKind.GUARD_BRACE,
        EmergentActionKind.AIR_TECH_RECOVER -> initMovementAction(self, opp, action, intensity, dx)
        else -> initCombatAction(self, action)
    }
}

private fun BoutSimContext.initMovementAction(
    self: FighterRuntime,
    opp: FighterRuntime,
    action: EmergentActionKind,
    intensity: BattleIntensity,
    dx: Float
) {
    when (action) {
        EmergentActionKind.JUMP_FORWARD,
        EmergentActionKind.SOMERSAULT_CROSSUP,
        EmergentActionKind.WALL_REBOUND,
        EmergentActionKind.AIR_TECH_RECOVER -> initAerialMovementAction(self, opp, action)
        else -> initGroundedMovementAction(self, action, intensity, dx)
    }
}

private fun BoutSimContext.initGroundedMovementAction(
    self: FighterRuntime,
    action: EmergentActionKind,
    intensity: BattleIntensity,
    dx: Float
) {
    when (action) {
        EmergentActionKind.NEUTRAL_BOUNCE -> self.actionDurationSec = neutralBounceDuration(intensity)
        EmergentActionKind.WALK_STEP -> {
            self.walkDir = walkStepDirection(self.facing, abs(dx))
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
        EmergentActionKind.GUARD_BRACE -> self.actionDurationSec = rng.nextRange(0.22f, 0.30f)
        else -> Unit
    }
}

private fun BoutSimContext.neutralBounceDuration(intensity: BattleIntensity): Float = when (intensity) {
    BattleIntensity.STANDOFF -> rng.nextRange(0.14f, 0.30f)
    BattleIntensity.SKIRMISH -> rng.nextRange(0.06f, 0.16f)
    BattleIntensity.CLIMAX -> rng.nextRange(0.04f, 0.09f)
    BattleIntensity.FINISHER -> 0.50f
}

private fun BoutSimContext.walkStepDirection(facing: Float, dist: Float): Float = when {
    dist > 95f -> facing
    dist < 52f -> -facing
    rng.chance(0.55f) -> facing
    else -> -facing
}

private fun BoutSimContext.initAerialMovementAction(
    self: FighterRuntime,
    opp: FighterRuntime,
    action: EmergentActionKind
) {
    when (action) {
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
        EmergentActionKind.AIR_TECH_RECOVER -> {
            val awayDir = if (self.arenaX <= opp.arenaX) -1f else +1f
            self.vx = awayDir * 170f
            self.vy = 185f
            self.spinSign = -1f
            self.juggleHitsTaken = 0
            self.airHitElapsedSec = 0f
            self.actionDurationSec = 0.44f
        }
        else -> Unit
    }
}

private fun initCombatAction(self: FighterRuntime, action: EmergentActionKind) {
    when (action) {
        EmergentActionKind.LIGHT_POKE -> self.vx = self.facing * 65f
        EmergentActionKind.HEAVY_CLEAVE -> {
            self.vx = self.facing * 150f
            self.dustTimerSec = 0.12f
            self.dustStrength = 0.75f
        }
        EmergentActionKind.SKY_LAUNCHER -> self.vx = self.facing * 40f
        EmergentActionKind.AIR_FLURRY -> self.vy = maxOf(self.vy, 95f)
        EmergentActionKind.DIVE_SLAM -> {
            self.vx = self.facing * 240f
            self.vy = -370f
        }
        EmergentActionKind.SUPER_BLITZ -> {
            self.superGauge = (self.superGauge - 0.5f).coerceAtLeast(0f)
            self.vx = self.facing * 305f
            self.vy = 105f
            self.dustTimerSec = 0.16f
            self.dustStrength = 1.0f
        }
        EmergentActionKind.SUPER_BEAM_CLASH -> self.superGauge = (self.superGauge - 0.5f).coerceAtLeast(0f)
        else -> Unit
    }
    self.actionDurationSec = action.totalSec
}
