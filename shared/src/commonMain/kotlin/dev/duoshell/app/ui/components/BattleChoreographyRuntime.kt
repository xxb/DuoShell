/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

internal class FighterRuntime(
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

internal class BoutSimContext(seed: Long) {
    var rng: SplitMix64Rng = SplitMix64Rng(seed)
    val heroA = FighterRuntime(arenaX = 56f, facing = +1f)
    val heroB = FighterRuntime(arenaX = ARENA_WIDTH - 56f, facing = -1f)

    var simTimeSec: Float = 0f
    var hitStopSec: Float = 0f
    var clashKind: ClashVisualKind = ClashVisualKind.NONE
    var clashArenaX: Float = ARENA_WIDTH * 0.5f
    var clashElev: Float = 0f
    var clashContactOffset: Float = 42f
    var clashTimerSec: Float = 0f
    var clashMaxDurationSec: Float = 0.25f
    var cameraShakeAmp: Float = 0f
    var cameraShakeTimerSec: Float = 0f
    var impulsePending: Boolean = false
    var wasFinisher: Boolean = false

    val candidateActions = Array(12) { EmergentActionKind.NEUTRAL_BOUNCE }
    val candidateWeights = FloatArray(12)

    fun reset(newSeed: Long?) {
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

    fun triggerClashVfx(spec: ClashVfxSpec) {
        clashKind = spec.kind
        clashArenaX = spec.x.coerceIn(8f, ARENA_WIDTH - 8f)
        clashElev = spec.elev.coerceIn(0f, MAX_AIR_ELEV)
        clashContactOffset = spec.contactOffset.coerceIn(2f, 64f)
        clashTimerSec = spec.duration
        clashMaxDurationSec = spec.duration.coerceAtLeast(0.05f)
        cameraShakeAmp = maxOf(cameraShakeAmp, spec.shake)
        cameraShakeTimerSec = maxOf(cameraShakeTimerSec, spec.duration * 0.8f)
    }

    fun clearFinisherIfNeeded() {
        if (!wasFinisher) return
        wasFinisher = false
        for (f in arrayOf(heroA, heroB)) {
            if (f.action == EmergentActionKind.FINISHER_SETTLE) {
                f.action = EmergentActionKind.NEUTRAL_BOUNCE
                f.actionElapsedSec = 0f
                f.actionDurationSec = 0.05f
            }
        }
    }

    fun enterFinisherState() {
        hitStopSec = 0f
        resetFighterForFinisher(heroA)
        resetFighterForFinisher(heroB)
    }

    fun stepFinisher(dt: Float, snapshot: BattleTempoSnapshot) {
        if (heroA.action != EmergentActionKind.FINISHER_SETTLE) enterFinisherState()
        simTimeSec += dt
        if (clashTimerSec > 0f) clashTimerSec = (clashTimerSec - dt).coerceAtLeast(0f)
        if (cameraShakeTimerSec > 0f) cameraShakeTimerSec = (cameraShakeTimerSec - dt).coerceAtLeast(0f)

        val ratio = (snapshot.finisherRemainingMs / BATTLE_FINISHER_DURATION_MS.toFloat()).coerceIn(0f, 1f)
        val settleRate = dt * (4.2f + (1f - ratio) * 4f)
        settleFighter(heroA, targetX = 58f, targetFacing = +1f, settleRate = settleRate, dt = dt)
        settleFighter(heroB, targetX = ARENA_WIDTH - 58f, targetFacing = -1f, settleRate = settleRate, dt = dt)
        heroA.recordTrailPoint()
        heroB.recordTrailPoint()
    }
}

private fun resetFighterForFinisher(f: FighterRuntime) {
    f.action = EmergentActionKind.FINISHER_SETTLE
    f.actionElapsedSec = 0f
    f.actionDurationSec = 0.55f
    f.juggleHitsTaken = 0
    f.airHitElapsedSec = 0f
    f.wallBounceSide = 0
}

private fun settleFighter(f: FighterRuntime, targetX: Float, targetFacing: Float, settleRate: Float, dt: Float) {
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
    f.facing = targetFacing
    f.actionElapsedSec += dt
    if (f.dustTimerSec > 0f) f.dustTimerSec = (f.dustTimerSec - dt).coerceAtLeast(0f)
}
