/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import kotlin.math.abs
import kotlin.math.sign

private data class AttackContact(
    val pushDir: Float,
    val x: Float,
    val elev: Float
)

private val CROSSUP_REACH_ACTIONS = setOf(
    EmergentActionKind.SOMERSAULT_CROSSUP,
    EmergentActionKind.AIR_FLURRY,
    EmergentActionKind.WALL_REBOUND
)

private val TALL_HITBOX_ACTIONS = setOf(
    EmergentActionKind.SKY_LAUNCHER,
    EmergentActionKind.DIVE_SLAM,
    EmergentActionKind.SUPER_BEAM_CLASH
)

internal fun BoutSimContext.resolveCombatInteractions(intensity: BattleIntensity) {
    val aActive = isInActiveFrames(heroA)
    val bActive = isInActiveFrames(heroB)
    val dx = abs(heroA.arenaX - heroB.arenaX)
    val dy = abs(heroA.elev - heroB.elev)
    val midX = (heroA.arenaX + heroB.arenaX) * 0.5f
    val midElev = ((heroA.elev + heroB.elev) * 0.5f).coerceIn(0f, MAX_AIR_ELEV)

    if (heroA.action == EmergentActionKind.SUPER_BEAM_CLASH &&
        heroB.action == EmergentActionKind.SUPER_BEAM_CLASH
    ) {
        triggerClashVfx(
            ClashVfxSpec(
                ClashVisualKind.SUPER_BEAM_STRUGGLE,
                midX + rng.nextRange(-6f, 6f),
                midElev,
                46f,
                0.22f,
                2.0f
            )
        )
        return
    }
    val bothActive = aActive && bActive
    val neitherConsumed = !heroA.actionHitConsumed && !heroB.actionHitConsumed
    val inClashBox = dx < 62f && dy < 44f
    if (bothActive && neitherConsumed && inClashBox) {
        resolveMutualWeaponClash(intensity, midX, midElev)
        return
    }
    if (aActive && !heroA.actionHitConsumed) checkSingleAttack(heroA, heroB, intensity)
    if (isInActiveFrames(heroB) && !heroB.actionHitConsumed) checkSingleAttack(heroB, heroA, intensity)
}

private fun BoutSimContext.resolveMutualWeaponClash(intensity: BattleIntensity, midX: Float, midElev: Float) {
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
    triggerClashVfx(ClashVfxSpec(clashType, midX, midElev, 44f, 0.26f, 1.8f))
    hitStopSec = 0.060f
    if (intensity != BattleIntensity.STANDOFF && rng.chance(0.55f)) {
        pickAndStartNextAction(heroA, heroB, intensity, forceAggressive = true)
    }
    if (intensity != BattleIntensity.STANDOFF && rng.chance(0.55f)) {
        pickAndStartNextAction(heroB, heroA, intensity, forceAggressive = true)
    }
}

private fun BoutSimContext.checkSingleAttack(
    attacker: FighterRuntime,
    defender: FighterRuntime,
    intensity: BattleIntensity
) {
    val invulnerable = defender.action == EmergentActionKind.AIR_TECH_RECOVER ||
        (defender.action == EmergentActionKind.BACKDASH_HOP && defender.actionElapsedSec < 0.14f)
    if (!isInActiveFrames(attacker) || attacker.actionHitConsumed || invulnerable) return
    if (!isAttackWithinRange(attacker, defender)) return

    attacker.actionHitConsumed = true
    attacker.superGauge = (attacker.superGauge + 0.12f).coerceIn(0f, 1f)
    val dx = defender.arenaX - attacker.arenaX
    val contact = AttackContact(
        pushDir = if (abs(dx) >= 4f) sign(dx) else attacker.facing,
        x = (attacker.arenaX + defender.arenaX) * 0.5f,
        elev = ((attacker.elev + defender.elev) * 0.5f).coerceIn(0f, MAX_AIR_ELEV)
    )
    if (attacker.action == EmergentActionKind.SUPER_BEAM_CLASH) {
        handleSuperBeamContact(attacker, defender, intensity, contact)
    } else if (!tryGuardBlock(attacker, defender, intensity, contact)) {
        applyCleanHit(attacker, defender, contact)
    }
}

private fun isAttackWithinRange(attacker: FighterRuntime, defender: FighterRuntime): Boolean {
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
    val inFrontOrCross = if (attacker.action in CROSSUP_REACH_ACTIONS) {
        abs(dx) <= reach
    } else {
        dx * attacker.facing >= -16f && abs(dx) <= reach
    }
    val verticalWindow = if (attacker.action in TALL_HITBOX_ACTIONS) 64f else 44f
    return inFrontOrCross && dy <= verticalWindow
}

private fun BoutSimContext.handleSuperBeamContact(
    attacker: FighterRuntime,
    defender: FighterRuntime,
    intensity: BattleIntensity,
    contact: AttackContact
) {
    if (defender.action != EmergentActionKind.HIT_LAUNCHED &&
        defender.action != EmergentActionKind.SUPER_BEAM_CLASH
    ) {
        startAction(defender, attacker, EmergentActionKind.SUPER_BEAM_CLASH, intensity)
    }
    triggerClashVfx(ClashVfxSpec(ClashVisualKind.SUPER_BEAM_STRUGGLE, contact.x, contact.elev, 46f, 0.25f, 1.9f))
}

private fun BoutSimContext.tryGuardBlock(
    attacker: FighterRuntime,
    defender: FighterRuntime,
    intensity: BattleIntensity,
    contact: AttackContact
): Boolean {
    val autoGuardChance = if (intensity == BattleIntensity.STANDOFF) 0.52f else 0.34f
    val isGuarding = defender.action == EmergentActionKind.GUARD_BRACE ||
        (defender.action.isCancelableControlState && rng.chance(autoGuardChance))
    val canBlock = isGuarding && defender.elev < 14f && attacker.action != EmergentActionKind.SKY_LAUNCHER
    if (!canBlock) return false

    if (defender.action != EmergentActionKind.GUARD_BRACE) {
        startAction(defender, attacker, EmergentActionKind.GUARD_BRACE, intensity)
    }
    defender.guardBlockedHit = true
    defender.vx = contact.pushDir * 155f
    defender.dustTimerSec = 0.18f
    defender.dustStrength = 0.85f
    triggerClashVfx(ClashVfxSpec(ClashVisualKind.PARRY_SPARK, contact.x, contact.elev, 42f, 0.22f, 1.2f))
    hitStopSec = 0.042f
    if (intensity != BattleIntensity.STANDOFF && rng.chance(0.42f)) {
        defender.actionDurationSec = defender.actionElapsedSec + 0.09f
    }
    return true
}

private fun BoutSimContext.applyCleanHit(attacker: FighterRuntime, defender: FighterRuntime, contact: AttackContact) {
    when (attacker.action) {
        EmergentActionKind.SKY_LAUNCHER -> {
            launchDefender(defender, contact.pushDir, duration = 0.62f, vx = 68f, vy = 375f)
            defender.elev = maxOf(defender.elev, 6f)
            defender.airHitElapsedSec = 0f
            triggerClashVfx(
                ClashVfxSpec(
                    ClashVisualKind.LAUNCHER_PILLAR,
                    attacker.arenaX + contact.pushDir * 14f,
                    attacker.elev,
                    44f,
                    0.32f,
                    1.9f
                )
            )
            hitStopSec = 0.068f
        }
        EmergentActionKind.AIR_FLURRY -> {
            attacker.airComboCount += 1
            if (defender.elev > 8f) {
                launchDefender(defender, contact.pushDir, duration = 0.52f, vx = 72f, vy = maxOf(defender.vy, 175f))
            } else {
                staggerDefender(defender, contact.pushDir, duration = 0.26f, vx = 135f)
            }
            triggerClashVfx(ClashVfxSpec(ClashVisualKind.AIR_CLASH_BURST, contact.x, contact.elev, 44f, 0.28f, 1.7f))
            hitStopSec = 0.052f
        }
        EmergentActionKind.DIVE_SLAM, EmergentActionKind.HEAVY_CLEAVE, EmergentActionKind.SUPER_BLITZ -> {
            if (defender.elev > 14f) {
                val vy = if (attacker.action == EmergentActionKind.DIVE_SLAM) -240f else 220f
                launchDefender(defender, contact.pushDir, duration = 0.55f, vx = 215f, vy = vy)
            } else {
                staggerDefender(defender, contact.pushDir, duration = 0.30f, vx = 210f)
                defender.dustTimerSec = 0.18f
                defender.dustStrength = 0.9f
            }
            triggerClashVfx(ClashVfxSpec(ClashVisualKind.HEAVY_HIT_CROSS, contact.x, contact.elev, 44f, 0.28f, 1.8f))
            hitStopSec = 0.062f
        }
        else -> {
            if (defender.elev > 14f) {
                launchDefender(defender, contact.pushDir, duration = 0.45f, vx = 110f, vy = maxOf(defender.vy, 145f))
            } else {
                staggerDefender(defender, contact.pushDir, duration = 0.24f, vx = 115f)
            }
            triggerClashVfx(ClashVfxSpec(ClashVisualKind.PARRY_SPARK, contact.x, contact.elev, 42f, 0.22f, 1.1f))
            hitStopSec = 0.042f
        }
    }
}

private fun launchDefender(defender: FighterRuntime, pushDir: Float, duration: Float, vx: Float, vy: Float) {
    defender.facing = -pushDir
    defender.action = EmergentActionKind.HIT_LAUNCHED
    defender.actionElapsedSec = 0f
    defender.actionDurationSec = duration
    defender.vx = pushDir * vx
    defender.vy = vy
    defender.juggleHitsTaken += 1
}

private fun staggerDefender(defender: FighterRuntime, pushDir: Float, duration: Float, vx: Float) {
    defender.facing = -pushDir
    defender.action = EmergentActionKind.HIT_STAGGER
    defender.actionElapsedSec = 0f
    defender.actionDurationSec = duration
    defender.vx = pushDir * vx
}

private fun isInActiveFrames(f: FighterRuntime): Boolean {
    if (!f.action.isAttack) return false
    val start = f.action.startupSec
    return f.actionElapsedSec >= start && f.actionElapsedSec <= start + f.action.activeSec
}
