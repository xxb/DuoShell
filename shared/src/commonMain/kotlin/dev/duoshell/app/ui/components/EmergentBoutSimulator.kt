/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import kotlin.math.abs
import kotlin.math.sign

/**
 * Real-time emergent 2D arcade fighting simulation driving autonomous fighters with 2D gravity,
 * startup/active/recovery frame data, hit-stop, weapon clashes, air juggling, air-tech recovery,
 * wall rebounds, cross-up vaults, and stochastic tactical utility selection.
 */
internal class EmergentBoutSimulator(
    seed: Long = 0x51A7F3C9D2041L
) {
    private val ctx = BoutSimContext(seed)

    fun reset(newSeed: Long? = null) {
        ctx.reset(newSeed)
    }

    fun notifyCombatImpulse(isTapBoost: Boolean) {
        val gaugeAdd = if (isTapBoost) 0.34f else 0.08f
        ctx.heroA.superGauge = (ctx.heroA.superGauge + gaugeAdd).coerceIn(0f, 1f)
        ctx.heroB.superGauge = (ctx.heroB.superGauge + gaugeAdd).coerceIn(0f, 1f)
        val inNeutral = ctx.heroA.action == EmergentActionKind.NEUTRAL_BOUNCE ||
            ctx.heroB.action == EmergentActionKind.NEUTRAL_BOUNCE
        if (isTapBoost || inNeutral) {
            ctx.impulsePending = true
        }
    }

    fun applyHeavyStrikeImpulse(intensity: BattleIntensity) {
        ctx.heroA.superGauge = (ctx.heroA.superGauge + 0.38f).coerceIn(0f, 1f)
        ctx.heroB.superGauge = (ctx.heroB.superGauge + 0.38f).coerceIn(0f, 1f)
        ctx.impulsePending = true
        val canCleave = ctx.heroA.elev <= 4f &&
            (ctx.heroA.action.isCancelableControlState || ctx.heroA.action == EmergentActionKind.LIGHT_POKE)
        if (canCleave) {
            ctx.startAction(ctx.heroA, ctx.heroB, EmergentActionKind.HEAVY_CLEAVE, intensity)
        }
        ctx.cameraShakeAmp = maxOf(ctx.cameraShakeAmp, 4.5f)
        ctx.cameraShakeTimerSec = maxOf(ctx.cameraShakeTimerSec, 0.14f)
    }

    fun applyExternalParry(intensity: BattleIntensity) {
        ctx.heroA.superGauge = (ctx.heroA.superGauge + 0.28f).coerceIn(0f, 1f)
        if (ctx.heroA.elev <= 6f) {
            ctx.startAction(ctx.heroA, ctx.heroB, EmergentActionKind.GUARD_BRACE, intensity)
        }
        if (ctx.heroB.elev <= 6f && ctx.heroB.action != EmergentActionKind.HIT_LAUNCHED) {
            ctx.startAction(ctx.heroB, ctx.heroA, EmergentActionKind.BACKDASH_HOP, intensity)
        }
        ctx.hitStopSec = maxOf(ctx.hitStopSec, 0.06f)
        ctx.triggerClashVfx(
            ClashVfxSpec(
                kind = ClashVisualKind.PARRY_SPARK,
                x = (ctx.heroA.arenaX + ctx.heroB.arenaX) * 0.5f,
                elev = minOf(ctx.heroA.elev, ctx.heroB.elev),
                contactOffset = 28f,
                duration = 0.22f,
                shake = 5.2f
            )
        )
    }

    fun snapshot(): EmergentBoutSnapshot = ctx.buildBoutSnapshot()

    fun step(
        deltaSec: Float,
        snapshot: BattleTempoSnapshot,
        @Suppress(
            "UNUSED_PARAMETER"
        ) phaseSec: Float
    ): EmergentBoutSnapshot {
        val safeDt = if (deltaSec.isFinite() && deltaSec > 0f) {
            deltaSec.coerceAtMost(BATTLE_MAX_FRAME_DELTA_SEC)
        } else {
            0f
        }
        if (safeDt <= 0f) {
            if (snapshot.intensity == BattleIntensity.FINISHER && !ctx.wasFinisher) {
                ctx.enterFinisherState()
            }
        } else if (snapshot.intensity == BattleIntensity.FINISHER) {
            ctx.wasFinisher = true
            ctx.stepFinisher(safeDt, snapshot)
        } else {
            ctx.clearFinisherIfNeeded()
            stepContinuous(safeDt, snapshot.intensity)
        }
        return ctx.buildBoutSnapshot()
    }

    private fun stepContinuous(safeDt: Float, intensity: BattleIntensity) {
        var remaining = safeDt
        while (remaining > 1e-5f) {
            val dt = remaining.coerceAtMost(MAX_SUBSTEP_SEC)
            remaining -= dt
            stepSubframe(dt, intensity)
        }
        ctx.heroA.recordTrailPoint()
        ctx.heroB.recordTrailPoint()
    }

    private fun stepSubframe(dt: Float, intensity: BattleIntensity) {
        ctx.simTimeSec += dt
        if (ctx.clashTimerSec > 0f) {
            ctx.clashTimerSec = (ctx.clashTimerSec - dt).coerceAtLeast(0f)
            if (ctx.clashTimerSec == 0f) ctx.clashKind = ClashVisualKind.NONE
        }
        if (ctx.cameraShakeTimerSec > 0f) {
            ctx.cameraShakeTimerSec = (ctx.cameraShakeTimerSec - dt).coerceAtLeast(0f)
            if (ctx.cameraShakeTimerSec == 0f) ctx.cameraShakeAmp = 0f
        }
        if (ctx.hitStopSec > 0f) {
            ctx.hitStopSec = (ctx.hitStopSec - dt).coerceAtLeast(0f)
            return
        }
        val passiveGain = when (intensity) {
            BattleIntensity.CLIMAX -> dt * 0.24f
            BattleIntensity.SKIRMISH -> dt * 0.10f
            else -> dt * 0.02f
        }
        ctx.heroA.superGauge = (ctx.heroA.superGauge + passiveGain).coerceIn(0f, 1f)
        ctx.heroB.superGauge = (ctx.heroB.superGauge + passiveGain).coerceIn(0f, 1f)
        consumePendingImpulse(intensity)
        ctx.updateFighterStateMachine(ctx.heroA, ctx.heroB, intensity)
        ctx.updateFighterStateMachine(ctx.heroB, ctx.heroA, intensity)
        ctx.integrateFighterPhysics(ctx.heroA, ctx.heroB, dt, intensity)
        ctx.integrateFighterPhysics(ctx.heroB, ctx.heroA, dt, intensity)
        separatePushboxes()
        ctx.resolveCombatInteractions(intensity)
    }

    private fun consumePendingImpulse(intensity: BattleIntensity) {
        if (!ctx.impulsePending) return
        ctx.impulsePending = false
        if (ctx.heroA.action.isCancelableControlState) {
            ctx.pickAndStartNextAction(ctx.heroA, ctx.heroB, intensity, forceAggressive = true)
        }
        if (ctx.heroB.action.isCancelableControlState) {
            ctx.pickAndStartNextAction(ctx.heroB, ctx.heroA, intensity, forceAggressive = true)
        }
    }

    private fun separatePushboxes() {
        val heroA = ctx.heroA
        val heroB = ctx.heroB
        val airborneOrPass = heroA.action.canPassThrough || heroB.action.canPassThrough ||
            heroA.elev > 16f || heroB.elev > 16f
        if (airborneOrPass || abs(heroA.elev - heroB.elev) > 16f) return
        val dx = heroB.arenaX - heroA.arenaX
        val minSep = 22f
        if (abs(dx) < minSep) {
            val pushDir = if (dx == 0f) -heroA.facing else sign(dx)
            val pushHalf = (minSep - abs(dx)) * 0.5f
            heroA.arenaX = (heroA.arenaX - pushDir * pushHalf).coerceIn(0f, ARENA_WIDTH)
            heroB.arenaX = (heroB.arenaX + pushDir * pushHalf).coerceIn(0f, ARENA_WIDTH)
        }
    }
}
