/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import kotlin.math.abs
import kotlin.math.sign

private val LANDING_RECOVERY_ACTIONS = setOf(
    EmergentActionKind.HIT_LAUNCHED,
    EmergentActionKind.BACKDASH_HOP,
    EmergentActionKind.JUMP_FORWARD,
    EmergentActionKind.SOMERSAULT_CROSSUP,
    EmergentActionKind.WALL_REBOUND,
    EmergentActionKind.AIR_TECH_RECOVER,
    EmergentActionKind.AIR_FLURRY
)

internal fun BoutSimContext.integrateFighterPhysics(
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
    applyActionKinematics(self, opp, dt)
    self.arenaX += self.vx * dt
    clampArenaWall(self)
    integrateVerticalOrFriction(self, opp, dt, intensity)
}

private fun applyActionKinematics(self: FighterRuntime, opp: FighterRuntime, dt: Float) {
    val dx = opp.arenaX - self.arenaX
    when (self.action) {
        EmergentActionKind.NEUTRAL_BOUNCE,
        EmergentActionKind.WALK_STEP,
        EmergentActionKind.DASH_FORWARD,
        EmergentActionKind.HEAVY_CLEAVE,
        EmergentActionKind.GUARD_BRACE,
        EmergentActionKind.HIT_STAGGER -> applyGroundKinematics(self, dx, dt)
        else -> applyAirAndSpecialKinematics(self, opp, dx, dt)
    }
}

private fun applyGroundKinematics(self: FighterRuntime, dx: Float, dt: Float) {
    when (self.action) {
        EmergentActionKind.NEUTRAL_BOUNCE -> {
            if (abs(dx) >= 6f) self.facing = sign(dx)
            val dist = abs(dx)
            self.vx = when {
                dist > 118f -> self.facing * 52f
                dist < 42f -> -self.facing * 38f
                else -> self.vx * (1f - 10f * dt).coerceIn(0f, 1f)
            }
        }
        EmergentActionKind.WALK_STEP -> {
            if (abs(dx) >= 6f) self.facing = sign(dx)
            self.vx = self.walkDir * 78f
        }
        EmergentActionKind.DASH_FORWARD -> self.vx = self.facing * 245f
        EmergentActionKind.HEAVY_CLEAVE -> {
            val active = self.actionElapsedSec < self.action.startupSec + self.action.activeSec
            self.vx = if (active) self.facing * 145f else self.vx * (1f - 9f * dt).coerceIn(0f, 1f)
        }
        EmergentActionKind.GUARD_BRACE, EmergentActionKind.HIT_STAGGER -> {
            self.vx *= (1f - 7.5f * dt).coerceIn(0f, 1f)
        }
        else -> Unit
    }
}

private fun applyAirAndSpecialKinematics(self: FighterRuntime, opp: FighterRuntime, dx: Float, dt: Float) {
    when (self.action) {
        EmergentActionKind.WALL_REBOUND -> applyWallReboundKinematics(self, dx)
        EmergentActionKind.SKY_LAUNCHER -> applyLauncherKinematics(self, dt)
        EmergentActionKind.SOMERSAULT_CROSSUP -> if (abs(dx) >= 12f) self.facing = sign(dx)
        EmergentActionKind.AIR_FLURRY -> applyAirFlurryKinematics(self, dx)
        EmergentActionKind.DIVE_SLAM -> {
            if (self.actionElapsedSec >= self.action.startupSec && self.elev > 0f) {
                self.vx = self.facing * 245f
                self.vy = minOf(self.vy, -375f)
            }
        }
        EmergentActionKind.SUPER_BEAM_CLASH -> {
            if (abs(dx) >= 6f) self.facing = sign(dx)
            val targetElev = if (opp.action == EmergentActionKind.SUPER_BEAM_CLASH) 54f else 42f
            self.elev += (targetElev - self.elev) * (6f * dt).coerceAtMost(1f)
            self.vy = 0f
            self.vx = if (abs(dx) < 110f) -self.facing * 95f else self.vx * (1f - 8f * dt).coerceIn(0f, 1f)
        }
        else -> Unit
    }
}

private fun applyWallReboundKinematics(self: FighterRuntime, dx: Float) {
    if (!self.wallKickedOff && self.actionElapsedSec >= self.action.startupSec) {
        self.wallKickedOff = true
        val kickDir = if (self.arenaX < ARENA_WIDTH * 0.5f) +1f else -1f
        self.facing = kickDir
        self.vx = kickDir * 265f
        self.vy = 345f
    } else if (!self.wallKickedOff) {
        self.vx = 0f
        self.vy = 25f
    } else if (abs(dx) >= 12f) {
        self.facing = sign(dx)
    }
}

private fun applyLauncherKinematics(self: FighterRuntime, dt: Float) {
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

private fun applyAirFlurryKinematics(self: FighterRuntime, dx: Float) {
    if (self.actionElapsedSec >= self.action.startupSec + self.action.activeSec) return
    self.vy = maxOf(self.vy, 54f)
    when {
        abs(dx) > 38f -> self.vx = sign(dx) * 120f
        abs(dx) < 20f -> self.vx *= 0.9f
    }
    if (abs(dx) >= 8f) self.facing = sign(dx)
}

private fun clampArenaWall(self: FighterRuntime) {
    val reboundable = self.action == EmergentActionKind.HIT_LAUNCHED || self.action == EmergentActionKind.HIT_STAGGER
    if (self.arenaX < 0f) {
        self.arenaX = 0f
        self.vx = if (reboundable) abs(self.vx) * 0.45f else 0f
        if (reboundable) {
            self.wallBounceSide = -1
            self.wallBounceTimerSec = 0.16f
        }
    } else if (self.arenaX > ARENA_WIDTH) {
        self.arenaX = ARENA_WIDTH
        self.vx = if (reboundable) -abs(self.vx) * 0.45f else 0f
        if (reboundable) {
            self.wallBounceSide = +1
            self.wallBounceTimerSec = 0.16f
        }
    }
}

private fun BoutSimContext.integrateVerticalOrFriction(
    self: FighterRuntime,
    opp: FighterRuntime,
    dt: Float,
    intensity: BattleIntensity
) {
    if (self.elev <= 0f && self.vy <= 0f) {
        val friction = if (self.action == EmergentActionKind.DASH_FORWARD) 2f else 9f
        self.vx *= (1f - friction * dt).coerceIn(0f, 1f)
        return
    }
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
        handleLanding(self, opp, intensity)
    }
}

private fun BoutSimContext.handleLanding(self: FighterRuntime, opp: FighterRuntime, intensity: BattleIntensity) {
    val landingAction = self.action
    val wasDiving = landingAction == EmergentActionKind.DIVE_SLAM
    self.elev = 0f
    self.vy = 0f
    self.vx *= 0.45f
    self.airComboCount = 0
    self.juggleHitsTaken = 0
    self.airHitElapsedSec = 0f
    self.dustTimerSec = 0.16f
    self.dustStrength = if (wasDiving) 1.0f else 0.72f
    if (wasDiving) {
        triggerClashVfx(ClashVfxSpec(ClashVisualKind.GROUND_SLAM_WAVE, self.arenaX, 0f, 4f, 0.28f, 1.8f))
        pickAndStartNextAction(self, opp, intensity, forceAggressive = false)
    } else if (landingAction in LANDING_RECOVERY_ACTIONS) {
        val dx = opp.arenaX - self.arenaX
        if (abs(dx) >= 4f) self.facing = sign(dx)
        if (intensity == BattleIntensity.STANDOFF) {
            startAction(self, opp, EmergentActionKind.NEUTRAL_BOUNCE, intensity)
        } else {
            pickAndStartNextAction(self, opp, intensity, forceAggressive = false)
        }
    }
}
