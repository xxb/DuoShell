/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.runtime.snapshots.SnapshotStateMap
import kotlin.math.abs

data class FlickDragEvaluation(
    val previewDirection: FlickDirection?,
    val lockedDirection: FlickDirection?,
    val visualProgress: Float,
    val flickEverLocked: Boolean,
    val didNewlyLock: Boolean,
    val didUnlockFlick: Boolean
)

object FlickGesturePhysics {
    const val DEADZONE_DP = 6f
    const val COMMIT_THRESHOLD_DP = 22f
    const val CONE_RATIO = 1.15f
    const val KEY_HEIGHT_DEADZONE_RATIO = 0.14f
    const val KEY_HEIGHT_COMMIT_RATIO = 0.36f

    fun resolveEffectiveDeadzonePx(baseDeadzonePx: Float, keyHeightPx: Float): Float =
        maxOf(baseDeadzonePx, keyHeightPx * KEY_HEIGHT_DEADZONE_RATIO)

    fun resolveEffectiveThresholdPx(baseThresholdPx: Float, keyHeightPx: Float): Float =
        maxOf(baseThresholdPx, keyHeightPx * KEY_HEIGHT_COMMIT_RATIO)

    @Suppress("LongParameterList")
    fun evaluateMove(
        dxPx: Float,
        dyPx: Float,
        deadzonePx: Float,
        thresholdPx: Float,
        hasUpAction: Boolean,
        hasDownAction: Boolean,
        invertDirection: Boolean,
        currentLocked: FlickDirection?,
        flickEverLocked: Boolean
    ): FlickDragEvaluation {
        val absDx = abs(dxPx)
        val absDy = abs(dyPx)
        val effectiveUpDy = if (invertDirection) dyPx else -dyPx
        val rawDir = when {
            effectiveUpDy > 0f && hasUpAction -> FlickDirection.UP
            effectiveUpDy < 0f && hasDownAction -> FlickDirection.DOWN
            else -> null
        }
        val insideDeadzone = absDy <= deadzonePx
        val insideCone = absDy > absDx * CONE_RATIO
        return when {
            insideDeadzone -> FlickDragEvaluation(
                previewDirection = null,
                lockedDirection = null,
                visualProgress = 0f,
                flickEverLocked = flickEverLocked,
                didNewlyLock = false,
                didUnlockFlick = currentLocked != null
            )
            currentLocked != null -> evaluateLockedMove(
                currentLocked = currentLocked,
                effectiveUpDy = effectiveUpDy,
                rawDir = rawDir,
                absDy = absDy,
                deadzonePx = deadzonePx,
                thresholdPx = thresholdPx,
                insideCone = insideCone,
                flickEverLocked = flickEverLocked
            )
            rawDir == null || !insideCone -> FlickDragEvaluation(
                previewDirection = null,
                lockedDirection = null,
                visualProgress = 0f,
                flickEverLocked = flickEverLocked,
                didNewlyLock = false,
                didUnlockFlick = false
            )
            else -> evaluateUnlockedMove(rawDir, absDy, deadzonePx, thresholdPx, flickEverLocked)
        }
    }

    @Suppress("LongParameterList")
    private fun evaluateLockedMove(
        currentLocked: FlickDirection,
        effectiveUpDy: Float,
        rawDir: FlickDirection?,
        absDy: Float,
        deadzonePx: Float,
        thresholdPx: Float,
        insideCone: Boolean,
        flickEverLocked: Boolean
    ): FlickDragEvaluation {
        val crossedToOppositeSide =
            (currentLocked == FlickDirection.UP && effectiveUpDy < 0f) ||
                (currentLocked == FlickDirection.DOWN && effectiveUpDy > 0f)
        val signedProgress = if (rawDir != null && insideCone) {
            normalizedProgress(rawDir, absDy, deadzonePx, thresholdPx)
        } else {
            0f
        }
        return when {
            !crossedToOppositeSide -> FlickDragEvaluation(
                previewDirection = currentLocked,
                lockedDirection = currentLocked,
                visualProgress = if (currentLocked == FlickDirection.UP) 1f else -1f,
                flickEverLocked = true,
                didNewlyLock = false,
                didUnlockFlick = false
            )
            rawDir != null && absDy >= thresholdPx && insideCone -> FlickDragEvaluation(
                previewDirection = rawDir,
                lockedDirection = rawDir,
                visualProgress = if (rawDir == FlickDirection.UP) 1f else -1f,
                flickEverLocked = true,
                didNewlyLock = true,
                didUnlockFlick = false
            )
            else -> FlickDragEvaluation(
                previewDirection = if (insideCone) rawDir else null,
                lockedDirection = null,
                visualProgress = signedProgress,
                flickEverLocked = flickEverLocked,
                didNewlyLock = false,
                didUnlockFlick = true
            )
        }
    }

    private fun evaluateUnlockedMove(
        rawDir: FlickDirection,
        absDy: Float,
        deadzonePx: Float,
        thresholdPx: Float,
        flickEverLocked: Boolean
    ): FlickDragEvaluation = if (absDy >= thresholdPx) {
        FlickDragEvaluation(
            previewDirection = rawDir,
            lockedDirection = rawDir,
            visualProgress = if (rawDir == FlickDirection.UP) 1f else -1f,
            flickEverLocked = true,
            didNewlyLock = true,
            didUnlockFlick = false
        )
    } else {
        FlickDragEvaluation(
            previewDirection = rawDir,
            lockedDirection = null,
            visualProgress = normalizedProgress(rawDir, absDy, deadzonePx, thresholdPx),
            flickEverLocked = flickEverLocked,
            didNewlyLock = false,
            didUnlockFlick = false
        )
    }

    private fun normalizedProgress(dir: FlickDirection, absDy: Float, deadzonePx: Float, thresholdPx: Float): Float {
        val denom = (thresholdPx - deadzonePx).coerceAtLeast(1f)
        val norm = ((absDy - deadzonePx) / denom).coerceIn(0f, 1f)
        return if (dir == FlickDirection.UP) norm else -norm
    }
}

data class FlickSpringBack(
    val startProgress: Float,
    val elapsedNs: Long = 0L,
    val durationNs: Long = KeyStrikePulsePhysics.FLICK_SPRING_DURATION_NS
) {
    val currentProgress: Float
        get() {
            val t = if (durationNs <= 0L) 1f else (elapsedNs.toFloat() / durationNs.toFloat()).coerceIn(0f, 1f)
            val ease = (1f - t) * (1f - t)
            return startProgress * ease
        }
}

data class KeyStrikePulse(
    val elapsedNs: Long = 0L,
    val durationNs: Long = KeyStrikePulsePhysics.STRIKE_PULSE_DURATION_NS,
    val intensityBoost: Float = 1.0f
) {
    val progress: Float
        get() = if (durationNs <= 0L) 1f else (elapsedNs.toFloat() / durationNs.toFloat()).coerceIn(0f, 1f)

    val decay: Float
        get() = (1f - progress).let { it * it }
}

object KeyStrikePulsePhysics {
    const val STRIKE_PULSE_DURATION_NS = 120_000_000L
    const val RELEASE_PULSE_DURATION_NS = 115_000_000L
    const val SWIPE_UP_PULSE_DURATION_NS = 140_000_000L
    const val FLICK_SPRING_DURATION_NS = 110_000_000L
    const val MAX_STEP_NS = 50_000_000L
    const val PRESSED_SCALE = 0.945f
    const val PRESSED_TRAVEL_DP = 1.35f

    fun advancePulses(pulses: MutableMap<Int, KeyStrikePulse>, dtNs: Long): Boolean {
        if (pulses.isEmpty()) return false
        val safeDt = dtNs.coerceIn(0L, MAX_STEP_NS)
        val cellIds = pulses.keys.toIntArray()
        for (cellId in cellIds) {
            val pulse = pulses[cellId] ?: continue
            val nextElapsed = pulse.elapsedNs + safeDt
            if (nextElapsed >= pulse.durationNs) {
                pulses.remove(cellId)
            } else if (nextElapsed != pulse.elapsedNs) {
                pulses[cellId] = pulse.copy(elapsedNs = nextElapsed)
            }
        }
        return pulses.isNotEmpty()
    }

    fun advanceFlickSprings(
        springs: MutableMap<Int, FlickSpringBack>,
        progresses: MutableMap<Int, Float>,
        dtNs: Long
    ): Boolean {
        if (springs.isEmpty()) return false
        val safeDt = dtNs.coerceIn(0L, MAX_STEP_NS)
        val cellIds = springs.keys.toIntArray()
        for (cellId in cellIds) {
            val spring = springs[cellId] ?: continue
            val nextElapsed = spring.elapsedNs + safeDt
            if (nextElapsed >= spring.durationNs) {
                springs.remove(cellId)
                progresses.remove(cellId)
            } else {
                val updated = spring.copy(elapsedNs = nextElapsed)
                springs[cellId] = updated
                progresses[cellId] = updated.currentProgress
            }
        }
        return springs.isNotEmpty()
    }
}

internal fun recordKeyStrikePulse(
    pulses: SnapshotStateMap<Int, KeyStrikePulse>,
    cellId: Int,
    durationNs: Long,
    intensityBoost: Float,
    motionAllowed: Boolean
) {
    if (!motionAllowed) {
        if (pulses.isNotEmpty()) {
            pulses.clear()
        }
        return
    }
    pulses[cellId] = KeyStrikePulse(
        elapsedNs = 0L,
        durationNs = durationNs,
        intensityBoost = intensityBoost
    )
}
