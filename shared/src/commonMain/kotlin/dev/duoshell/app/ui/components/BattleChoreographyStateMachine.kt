/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import kotlin.math.abs

internal fun BoutSimContext.updateFighterStateMachine(
    self: FighterRuntime,
    opp: FighterRuntime,
    intensity: BattleIntensity
) {
    val transitioned = tryForceAirTech(self, opp, intensity) ||
        tryDashOrJumpCancel(self, opp, intensity) ||
        tryAttackFollowupCancel(self, opp, intensity) ||
        tryReactiveDefense(self, opp, intensity)
    if (!transitioned && self.actionElapsedSec >= self.actionDurationSec) {
        pickAndStartNextAction(self, opp, intensity, forceAggressive = false)
    }
}

private fun BoutSimContext.tryForceAirTech(
    self: FighterRuntime,
    opp: FighterRuntime,
    intensity: BattleIntensity
): Boolean {
    val needsTech = self.action == EmergentActionKind.HIT_LAUNCHED &&
        (self.juggleHitsTaken >= 3 || self.airHitElapsedSec >= 0.56f)
    if (needsTech) {
        startAction(self, opp, EmergentActionKind.AIR_TECH_RECOVER, intensity)
    }
    return needsTech
}

private fun BoutSimContext.tryDashOrJumpCancel(
    self: FighterRuntime,
    opp: FighterRuntime,
    intensity: BattleIntensity
): Boolean {
    val dist = abs(opp.arenaX - self.arenaX)
    val dashCancel = !self.actionCancelQueued &&
        self.action == EmergentActionKind.DASH_FORWARD &&
        dist < 62f &&
        self.actionElapsedSec > 0.08f
    val jumpCancel = !self.actionCancelQueued &&
        self.action == EmergentActionKind.JUMP_FORWARD &&
        self.elev > 30f &&
        self.vy < 140f &&
        dist < 82f
    when {
        dashCancel -> {
            self.actionCancelQueued = true
            pickAndStartNextAction(self, opp, intensity, forceAggressive = true)
        }
        jumpCancel -> {
            self.actionCancelQueued = true
            val next = if (opp.elev > 28f || rng.chance(0.45f)) {
                EmergentActionKind.AIR_FLURRY
            } else {
                EmergentActionKind.DIVE_SLAM
            }
            startAction(self, opp, next, intensity)
        }
    }
    return dashCancel || jumpCancel
}

private fun BoutSimContext.tryAttackFollowupCancel(
    self: FighterRuntime,
    opp: FighterRuntime,
    intensity: BattleIntensity
): Boolean {
    if (self.actionCancelQueued) return false
    return tryGroundAttackCancel(self, opp, intensity) ||
        tryLauncherChase(self, opp, intensity) ||
        tryAirFlurryChain(self, opp, intensity)
}

private fun BoutSimContext.tryGroundAttackCancel(
    self: FighterRuntime,
    opp: FighterRuntime,
    intensity: BattleIntensity
): Boolean {
    val eligible = (self.action == EmergentActionKind.LIGHT_POKE || self.action == EmergentActionKind.HEAVY_CLEAVE) &&
        self.actionHitConsumed &&
        self.actionElapsedSec >= self.action.startupSec + self.action.activeSec
    val cancelProb = when (intensity) {
        BattleIntensity.STANDOFF -> 0.25f
        BattleIntensity.SKIRMISH -> 0.68f
        BattleIntensity.CLIMAX -> 0.90f
        BattleIntensity.FINISHER -> 0f
    }
    val handled = eligible && rng.chance(cancelProb)
    if (handled) {
        self.actionCancelQueued = true
        val followup = pickGroundCancelFollowup(self, intensity, rng.nextFloat())
        startAction(self, opp, followup, intensity)
    }
    return handled
}

private fun pickGroundCancelFollowup(
    self: FighterRuntime,
    intensity: BattleIntensity,
    roll: Float
): EmergentActionKind = when {
    self.action == EmergentActionKind.LIGHT_POKE && roll < 0.45f -> EmergentActionKind.HEAVY_CLEAVE
    self.action == EmergentActionKind.LIGHT_POKE && roll < 0.85f -> EmergentActionKind.SKY_LAUNCHER
    self.superGauge >= 0.65f && intensity == BattleIntensity.CLIMAX && roll < 0.35f ->
        EmergentActionKind.SUPER_BEAM_CLASH
    else -> EmergentActionKind.SKY_LAUNCHER
}

private fun BoutSimContext.tryLauncherChase(
    self: FighterRuntime,
    opp: FighterRuntime,
    intensity: BattleIntensity
): Boolean {
    if (self.action != EmergentActionKind.SKY_LAUNCHER || !self.actionHitConsumed || self.elev <= 30f) {
        return false
    }
    val chaseProb = when (intensity) {
        BattleIntensity.CLIMAX -> 0.86f
        BattleIntensity.SKIRMISH -> 0.72f
        else -> 0f
    }
    val shouldChase = rng.chance(chaseProb)
    if (shouldChase) {
        self.actionCancelQueued = true
        startAction(self, opp, EmergentActionKind.AIR_FLURRY, intensity)
    }
    return shouldChase
}

private fun BoutSimContext.tryAirFlurryChain(
    self: FighterRuntime,
    opp: FighterRuntime,
    intensity: BattleIntensity
): Boolean {
    val ready = self.action == EmergentActionKind.AIR_FLURRY &&
        self.actionElapsedSec >= self.action.startupSec + self.action.activeSec &&
        self.elev > 20f
    if (!ready) return false
    self.actionCancelQueued = true
    val canChainMore = self.airComboCount < 2 &&
        (intensity == BattleIntensity.CLIMAX || (intensity == BattleIntensity.SKIRMISH && rng.chance(0.55f)))
    val next = if (canChainMore && rng.chance(0.65f)) EmergentActionKind.AIR_FLURRY else EmergentActionKind.DIVE_SLAM
    startAction(self, opp, next, intensity)
    return true
}

private fun BoutSimContext.tryReactiveDefense(
    self: FighterRuntime,
    opp: FighterRuntime,
    intensity: BattleIntensity
): Boolean {
    val threatened = self.action.isCancelableControlState &&
        opp.action.isAttack &&
        opp.actionElapsedSec < opp.action.startupSec + 0.03f &&
        abs(opp.arenaX - self.arenaX) < 88f
    if (!threatened) return false
    val reactRate = when (intensity) {
        BattleIntensity.STANDOFF -> 0.55f
        BattleIntensity.SKIRMISH -> 0.68f
        BattleIntensity.CLIMAX -> 0.78f
        BattleIntensity.FINISHER -> 0f
    }
    val react = rng.chance(reactRate)
    if (react) {
        pickReactiveDefense(self, opp, intensity)
    }
    return react
}
