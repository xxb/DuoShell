/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import dev.duoshell.app.settings.DeckVisualTheme
import kotlin.math.PI
import kotlin.math.exp

/**
 * Pure coasting physics for the ambient Neon Aurora backdrop:
 * - Typing imparts gentle momentum (`strikeVelocity`), causing the soft cyan/pink/violet
 *   aurora blooms behind the liquid glass keycaps to drift and shimmer.
 * - Velocity decays exponentially (`exp(-DECAY_RATE * dt)`) and snaps cleanly to `0f`
 *   below [STOP_VELOCITY_THRESHOLD] so **zero animation frames run when idle**.
 */
object AuroraDriftPhysics {
    const val TWO_PI = (PI * 2.0).toFloat()
    const val STRIKE_IMPULSE = 1.25f
    const val MAX_VELOCITY = 4.0f
    const val DECAY_RATE = 2.35f
    const val STOP_VELOCITY_THRESHOLD = 0.02f
    const val MAX_DT_SEC = 1f / 15f

    data class DriftStep(
        val phaseRad: Float,
        val velocity: Float
    ) {
        val isMoving: Boolean get() = velocity > 0f
        val normalizedEnergy: Float get() = (velocity / MAX_VELOCITY).coerceIn(0f, 1f)
    }

    fun strikeVelocity(currentVelocity: Float): Float {
        val safeCur = if (currentVelocity.isFinite() && currentVelocity > 0f) currentVelocity else 0f
        return (safeCur + STRIKE_IMPULSE).coerceAtMost(MAX_VELOCITY)
    }

    fun step(phaseRad: Float, velocity: Float, dtSec: Float): DriftStep {
        val safePhase = if (phaseRad.isFinite()) phaseRad else 0f
        val safeVel = if (velocity.isFinite() && velocity > 0f) velocity.coerceAtMost(MAX_VELOCITY) else 0f
        if (safeVel <= STOP_VELOCITY_THRESHOLD) {
            return DriftStep(phaseRad = normalizePhase(safePhase), velocity = 0f)
        }
        val clampedDt = if (dtSec.isFinite()) dtSec.coerceIn(0f, MAX_DT_SEC) else 0f
        val nextPhase = normalizePhase(safePhase + safeVel * clampedDt)
        val decayed = safeVel * exp(-DECAY_RATE * clampedDt)
        val nextVel = if (decayed <= STOP_VELOCITY_THRESHOLD) 0f else decayed
        return DriftStep(phaseRad = nextPhase, velocity = nextVel)
    }

    private fun normalizePhase(rad: Float): Float {
        var r = rad % TWO_PI
        if (r < 0f) r += TWO_PI
        return r
    }
}

@Stable
class AuroraMotionState(
    initialPhase: Float = 0.65f
) {
    var phaseRad by mutableFloatStateOf(initialPhase)
    var energy by mutableFloatStateOf(0f)
    var velocity by mutableFloatStateOf(0f)

    fun applyStrike() {
        velocity = AuroraDriftPhysics.strikeVelocity(velocity)
        energy = (velocity / AuroraDriftPhysics.MAX_VELOCITY).coerceIn(0f, 1f)
    }

    fun settle() {
        velocity = 0f
        energy = 0f
    }
}

suspend fun runAuroraDecayLoop(
    state: AuroraMotionState,
    canContinue: () -> Boolean,
    applyInitialStrike: Boolean = true,
    awaitFrameNanos: suspend ((Long) -> Boolean) -> Boolean = { block -> withFrameNanos(block) }
) {
    if (!canContinue()) {
        state.settle()
        return
    }
    if (applyInitialStrike) {
        state.applyStrike()
    }

    try {
        var prevNanos = -1L
        while (state.velocity > AuroraDriftPhysics.STOP_VELOCITY_THRESHOLD && canContinue()) {
            val shouldStop = awaitFrameNanos { nowNanos ->
                if (!canContinue()) {
                    state.settle()
                    true
                } else {
                    val dtSec = if (prevNanos < 0L) {
                        0f
                    } else {
                        ((nowNanos - prevNanos).coerceAtLeast(0L)) / 1_000_000_000f
                    }
                    prevNanos = nowNanos
                    val next = AuroraDriftPhysics.step(state.phaseRad, state.velocity, dtSec)
                    state.phaseRad = next.phaseRad
                    state.velocity = next.velocity
                    state.energy = next.normalizedEnergy
                    !next.isMoving
                }
            }
            if (shouldStop) break
        }
    } finally {
        state.settle()
    }
}

@Composable
fun rememberAuroraMotionState(visualTheme: DeckVisualTheme, strikeSeq: Int): AuroraMotionState {
    val (isUiStarted, canContinue) = rememberAmbientMotionPolicy()
    val state = remember { AuroraMotionState() }
    var lastHandledStrikeSeq by remember { mutableIntStateOf(0) }

    LaunchedEffect(visualTheme, strikeSeq, isUiStarted) {
        if (!isUiStarted || visualTheme != DeckVisualTheme.NEON_LIQUID_GLASS) {
            state.settle()
            if (strikeSeq > lastHandledStrikeSeq) {
                lastHandledStrikeSeq = strikeSeq
            }
            return@LaunchedEffect
        }
        if (strikeSeq <= 0 || strikeSeq <= lastHandledStrikeSeq) return@LaunchedEffect
        lastHandledStrikeSeq = strikeSeq
        if (canContinue()) {
            state.applyStrike()
        } else {
            state.settle()
        }
    }

    val isMoving = state.velocity > AuroraDriftPhysics.STOP_VELOCITY_THRESHOLD
    LaunchedEffect(visualTheme, isUiStarted, isMoving) {
        if (!isUiStarted || visualTheme != DeckVisualTheme.NEON_LIQUID_GLASS) {
            state.settle()
            return@LaunchedEffect
        }
        if (!isMoving) return@LaunchedEffect
        if (!canContinue()) {
            state.settle()
            return@LaunchedEffect
        }
        runAuroraDecayLoop(
            state = state,
            canContinue = canContinue,
            applyInitialStrike = false
        )
    }
    return state
}
