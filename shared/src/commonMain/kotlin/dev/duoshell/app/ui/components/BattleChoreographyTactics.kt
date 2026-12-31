/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import kotlin.math.abs

internal fun BoutSimContext.pickReactiveDefense(self: FighterRuntime, opp: FighterRuntime, intensity: BattleIntensity) {
    val cornered = self.arenaX < 28f || self.arenaX > ARENA_WIDTH - 28f
    var count = 0
    count = addCandidate(count, EmergentActionKind.GUARD_BRACE, if (intensity == BattleIntensity.STANDOFF) 3.0f else 2.2f)
    count = addCandidate(count, EmergentActionKind.BACKDASH_HOP, if (cornered) 0.4f else 2.0f)
    if (cornered) {
        count = addCandidate(
            count,
            EmergentActionKind.WALL_REBOUND,
            if (intensity == BattleIntensity.STANDOFF) 0.8f else 3.8f
        )
        count = addCandidate(count, EmergentActionKind.SOMERSAULT_CROSSUP, 2.4f)
    } else if (intensity != BattleIntensity.STANDOFF) {
        count = addCandidate(count, EmergentActionKind.SOMERSAULT_CROSSUP, 1.4f)
    }
    if (opp.elev > 24f && intensity != BattleIntensity.STANDOFF) {
        count = addCandidate(count, EmergentActionKind.SKY_LAUNCHER, 2.6f)
    }
    startAction(self, opp, sampleWeightedCandidate(count), intensity)
}

internal fun BoutSimContext.pickAndStartNextAction(
    self: FighterRuntime,
    opp: FighterRuntime,
    intensity: BattleIntensity,
    forceAggressive: Boolean
) {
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
    val dist = abs(opp.arenaX - self.arenaX)
    val cornered = (self.arenaX < 28f && opp.arenaX > self.arenaX) ||
        (self.arenaX > ARENA_WIDTH - 28f && opp.arenaX < self.arenaX)
    val oppLaunched = opp.elev > 30f
    val count = when (intensity) {
        BattleIntensity.STANDOFF -> populateStandoffCandidates(dist, cornered, forceAggressive)
        BattleIntensity.SKIRMISH -> populateSkirmishCandidates(dist, cornered, oppLaunched, forceAggressive)
        BattleIntensity.CLIMAX -> populateClimaxCandidates(
            self.superGauge,
            dist,
            cornered,
            oppLaunched,
            forceAggressive
        )
        BattleIntensity.FINISHER -> addCandidate(0, EmergentActionKind.FINISHER_SETTLE, 1f)
    }
    startAction(self, opp, sampleWeightedCandidate(count), intensity)
}

private fun BoutSimContext.addCandidate(count: Int, act: EmergentActionKind, weight: Float): Int {
    if (weight <= 0.01f || count >= candidateActions.size) return count
    candidateActions[count] = act
    candidateWeights[count] = weight
    return count + 1
}

private fun BoutSimContext.populateStandoffCandidates(dist: Float, cornered: Boolean, forceAggressive: Boolean): Int {
    var n = 0
    if (!forceAggressive) n = addCandidate(n, EmergentActionKind.NEUTRAL_BOUNCE, 1.8f)
    n = addCandidate(n, EmergentActionKind.WALK_STEP, 2.4f)
    n = addCandidate(n, EmergentActionKind.DASH_FORWARD, if (dist > 78f) 2.2f else 0.8f)
    n = addCandidate(n, EmergentActionKind.BACKDASH_HOP, if (dist < 75f && !cornered) 1.6f else 0.4f)
    n = addCandidate(n, EmergentActionKind.LIGHT_POKE, if (dist < 68f) 2.2f else 0.3f)
    n = addCandidate(n, EmergentActionKind.JUMP_FORWARD, if (dist in 50f..140f) 1.3f else 0.5f)
    if (cornered || dist in 42f..92f) {
        n = addCandidate(n, EmergentActionKind.SOMERSAULT_CROSSUP, if (cornered) 1.5f else 0.7f)
    }
    return n
}

private fun BoutSimContext.populateSkirmishCandidates(
    dist: Float,
    cornered: Boolean,
    oppLaunched: Boolean,
    forceAggressive: Boolean
): Int {
    var n = 0
    if (!forceAggressive) n = addCandidate(n, EmergentActionKind.NEUTRAL_BOUNCE, 0.25f)
    n = addCandidate(n, EmergentActionKind.WALK_STEP, if (dist > 60f) 0.7f else 0.3f)
    n = addCandidate(n, EmergentActionKind.DASH_FORWARD, if (dist > 64f) 3.0f else 0.8f)
    n = addCandidate(n, EmergentActionKind.BACKDASH_HOP, if (dist < 56f && !cornered) 1.1f else 0.35f)
    n = addCandidate(n, EmergentActionKind.JUMP_FORWARD, if (dist in 46f..145f) 2.1f else 0.7f)
    n = addCandidate(
        n,
        EmergentActionKind.SOMERSAULT_CROSSUP,
        if (cornered) 3.0f else if (dist in 35f..115f) 2.0f else 0.6f
    )
    if (cornered) n = addCandidate(n, EmergentActionKind.WALL_REBOUND, 3.4f)
    n = addCandidate(n, EmergentActionKind.LIGHT_POKE, if (dist < 66f) 2.4f else 0.2f)
    n = addCandidate(n, EmergentActionKind.HEAVY_CLEAVE, if (dist < 78f) 2.3f else 0.5f)
    return addCandidate(n, EmergentActionKind.SKY_LAUNCHER, if (dist < 74f || oppLaunched) 2.6f else 0.4f)
}

private fun BoutSimContext.populateClimaxCandidates(
    superGauge: Float,
    dist: Float,
    cornered: Boolean,
    oppLaunched: Boolean,
    forceAggressive: Boolean
): Int {
    var n = 0
    if (!forceAggressive) n = addCandidate(n, EmergentActionKind.NEUTRAL_BOUNCE, 0.08f)
    n = addCandidate(n, EmergentActionKind.DASH_FORWARD, if (dist > 58f) 3.4f else 0.7f)
    n = addCandidate(n, EmergentActionKind.JUMP_FORWARD, if (dist in 42f..150f) 2.2f else 0.8f)
    n = addCandidate(
        n,
        EmergentActionKind.SOMERSAULT_CROSSUP,
        if (cornered) 3.2f else if (dist in 32f..115f) 2.4f else 0.9f
    )
    if (cornered) n = addCandidate(n, EmergentActionKind.WALL_REBOUND, 3.8f)
    n = addCandidate(n, EmergentActionKind.LIGHT_POKE, if (dist < 66f) 2.0f else 0.2f)
    n = addCandidate(n, EmergentActionKind.HEAVY_CLEAVE, if (dist < 82f) 2.7f else 0.6f)
    n = addCandidate(n, EmergentActionKind.SKY_LAUNCHER, if (dist < 78f || oppLaunched) 3.2f else 0.6f)
    if (superGauge >= 0.65f) {
        n = addCandidate(n, EmergentActionKind.SUPER_BLITZ, 2.2f)
        n = addCandidate(n, EmergentActionKind.SUPER_BEAM_CLASH, if (dist >= 65f) 2.4f else 1.2f)
    }
    return n
}

private fun BoutSimContext.sampleWeightedCandidate(count: Int): EmergentActionKind {
    val sum = if (count <= 0) 0f else (0 until count).sumOf { candidateWeights[it].toDouble() }.toFloat()
    return when {
        count <= 0 -> EmergentActionKind.NEUTRAL_BOUNCE
        sum <= 0f -> candidateActions[0]
        else -> {
            var pick = rng.nextFloat() * sum
            var chosen = candidateActions[count - 1]
            for (i in 0 until count) {
                pick -= candidateWeights[i]
                if (pick <= 0f) {
                    chosen = candidateActions[i]
                    break
                }
            }
            chosen
        }
    }
}
