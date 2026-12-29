/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.feedback

import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

enum class HapticMotorTier {
    PRIMITIVES_API31,
    AMPLITUDE_ONESHOT,
    DURATION_ONESHOT
}

data class HapticCapabilityProbe(
    val sdkInt: Int,
    val supportsTickAndClickPrimitives: Boolean,
    val supportsLowTickPrimitive: Boolean,
    val minPrimitiveDurationMs: Int,
    val hasAmplitudeControl: Boolean
)

data class HapticPrimitiveSpec(
    val primitiveId: Int,
    val scale: Float
)

data class HapticOneShotSpec(
    val durationMs: Long,
    val amplitude: Int
)

private data class ProfileTriplet<T>(
    val modifier: T,
    val alpha: T,
    val stabilized: T
) {
    fun forProfile(profile: KeyFeedbackProfile): T = when (profile) {
        KeyFeedbackProfile.MODIFIER -> modifier
        KeyFeedbackProfile.ALPHA -> alpha
        KeyFeedbackProfile.STABILIZED -> stabilized
    }
}

/**
 * Pure capability-tiered planner for stepless 0..100% key haptic feedback, isolating platform/OEM
 * quirks (such as motors that advertise 0ms primitive support or lack amplitude control and degrade
 * system predefined effects to loud 27ms pulses) from Binder/thread dispatch.
 */
object HapticEffectPlanner {
    const val MIN_PRIMITIVE_COMPOSITION_SDK_INT = 31
    const val PRIMITIVE_ID_CLICK = 1
    const val PRIMITIVE_ID_TICK = 7
    const val PRIMITIVE_ID_LOW_TICK = 8

    const val MIN_ACTIVE_STRENGTH = 1
    const val MAX_STRENGTH = 100
    const val DEFAULT_STRENGTH = 50

    private const val SECONDARY_STRENGTH_FACTOR = 0.70f
    private const val DURATION_CURVE_GAMMA = 1.65
    private const val DURATION_MIN_MS = 1.0
    private const val AMPLITUDE_CURVE_GAMMA = 1.65
    private const val MAX_AMPLITUDE = 255
    private const val MIN_PRIMITIVE_SCALE = 0.02f

    private const val LOW_TICK_BAND_MAX = 35
    private const val TICK_BAND_MAX = 60
    private const val NO_LOW_TICK_BAND_MAX = 55

    private val DURATION_MAX_MS = ProfileTriplet(
        modifier = 24.0,
        alpha = 26.0,
        stabilized = 28.0
    )

    private val AMP_MIN_MS = ProfileTriplet(
        modifier = 2.0,
        alpha = 2.0,
        stabilized = 3.0
    )

    private val AMP_MAX_MS = ProfileTriplet(
        modifier = 17.0,
        alpha = 20.0,
        stabilized = 24.0
    )

    private val AMP_MIN_LEVEL = ProfileTriplet(
        modifier = 4.0,
        alpha = 5.0,
        stabilized = 6.0
    )

    private val AMP_MAX_LEVEL = ProfileTriplet(
        modifier = 220.0,
        alpha = 255.0,
        stabilized = 255.0
    )

    private val LOW_TICK_SCALE_START = ProfileTriplet(0.025f, 0.03f, 0.04f)
    private val LOW_TICK_SCALE_END = ProfileTriplet(0.34f, 0.40f, 0.46f)
    private val TICK_SCALE_START = ProfileTriplet(0.32f, 0.38f, 0.44f)
    private val TICK_SCALE_END = ProfileTriplet(0.54f, 0.62f, 0.70f)
    private val CLICK_SCALE_START = ProfileTriplet(0.50f, 0.58f, 0.66f)
    private val CLICK_SCALE_END = ProfileTriplet(0.88f, 1.00f, 1.00f)

    private val FALLBACK_TICK_START = ProfileTriplet(0.025f, 0.03f, 0.04f)
    private val FALLBACK_TICK_END = ProfileTriplet(0.50f, 0.58f, 0.66f)
    private val FALLBACK_CLICK_START = ProfileTriplet(0.48f, 0.56f, 0.64f)
    private val FALLBACK_CLICK_END = ProfileTriplet(0.88f, 1.00f, 1.00f)

    fun clampActiveStrength(strength: Int): Int = strength.coerceIn(MIN_ACTIVE_STRENGTH, MAX_STRENGTH)

    fun softenSecondaryStrength(strength: Int): Int {
        val clean = strength.coerceIn(0, MAX_STRENGTH)
        if (clean <= 0) return 0
        return (clean * SECONDARY_STRENGTH_FACTOR).roundToInt().coerceAtLeast(MIN_ACTIVE_STRENGTH)
    }

    fun resolveMotorTier(probe: HapticCapabilityProbe): HapticMotorTier = when {
        probe.sdkInt >= MIN_PRIMITIVE_COMPOSITION_SDK_INT &&
            probe.supportsTickAndClickPrimitives &&
            probe.minPrimitiveDurationMs > 0 -> HapticMotorTier.PRIMITIVES_API31
        probe.hasAmplitudeControl -> HapticMotorTier.AMPLITUDE_ONESHOT
        else -> HapticMotorTier.DURATION_ONESHOT
    }

    fun resolvePrimitiveSpec(
        profile: KeyFeedbackProfile,
        strength: Int,
        supportsLowTick: Boolean
    ): HapticPrimitiveSpec {
        val clean = clampActiveStrength(strength)
        val band = if (supportsLowTick) {
            resolveLowTickTierBand(clean)
        } else {
            resolveFallbackTierBand(clean)
        }
        val scale = lerp(band.start.forProfile(profile), band.end.forProfile(profile), band.fraction)
            .coerceIn(MIN_PRIMITIVE_SCALE, 1.0f)
        return HapticPrimitiveSpec(primitiveId = band.primitiveId, scale = scale)
    }

    fun resolveAmplitudeOneShotSpec(profile: KeyFeedbackProfile, strength: Int): HapticOneShotSpec {
        val curved = normalizedStrength(strength).pow(AMPLITUDE_CURVE_GAMMA)
        val minMs = AMP_MIN_MS.forProfile(profile)
        val maxMs = AMP_MAX_MS.forProfile(profile)
        val minAmp = AMP_MIN_LEVEL.forProfile(profile)
        val maxAmp = AMP_MAX_LEVEL.forProfile(profile)
        val durationMs = (minMs + (maxMs - minMs) * curved).roundToLong().coerceAtLeast(1L)
        val amplitude = (minAmp + (maxAmp - minAmp) * curved).roundToInt().coerceIn(1, MAX_AMPLITUDE)
        return HapticOneShotSpec(durationMs = durationMs, amplitude = amplitude)
    }

    fun resolveDurationOneShotMs(profile: KeyFeedbackProfile, strength: Int): Long {
        val curved = normalizedStrength(strength).pow(DURATION_CURVE_GAMMA)
        val maxMs = DURATION_MAX_MS.forProfile(profile)
        return (DURATION_MIN_MS + (maxMs - DURATION_MIN_MS) * curved).roundToLong().coerceAtLeast(1L)
    }

    private fun normalizedStrength(strength: Int): Double =
        (clampActiveStrength(strength) - MIN_ACTIVE_STRENGTH).toDouble() /
            (MAX_STRENGTH - MIN_ACTIVE_STRENGTH).toDouble()

    private fun resolveLowTickTierBand(strength: Int): PrimitiveBand {
        val lowTickStart = MIN_ACTIVE_STRENGTH
        val tickStart = LOW_TICK_BAND_MAX + 1
        val clickStart = TICK_BAND_MAX + 1
        return when {
            strength <= LOW_TICK_BAND_MAX -> PrimitiveBand(
                primitiveId = PRIMITIVE_ID_LOW_TICK,
                start = LOW_TICK_SCALE_START,
                end = LOW_TICK_SCALE_END,
                fraction = bandFraction(strength, lowTickStart, LOW_TICK_BAND_MAX)
            )
            strength <= TICK_BAND_MAX -> PrimitiveBand(
                primitiveId = PRIMITIVE_ID_TICK,
                start = TICK_SCALE_START,
                end = TICK_SCALE_END,
                fraction = bandFraction(strength, tickStart, TICK_BAND_MAX)
            )
            else -> PrimitiveBand(
                primitiveId = PRIMITIVE_ID_CLICK,
                start = CLICK_SCALE_START,
                end = CLICK_SCALE_END,
                fraction = bandFraction(strength, clickStart, MAX_STRENGTH)
            )
        }
    }

    private fun resolveFallbackTierBand(strength: Int): PrimitiveBand {
        val tickStart = MIN_ACTIVE_STRENGTH
        val clickStart = NO_LOW_TICK_BAND_MAX + 1
        return if (strength <= NO_LOW_TICK_BAND_MAX) {
            PrimitiveBand(
                primitiveId = PRIMITIVE_ID_TICK,
                start = FALLBACK_TICK_START,
                end = FALLBACK_TICK_END,
                fraction = bandFraction(strength, tickStart, NO_LOW_TICK_BAND_MAX)
            )
        } else {
            PrimitiveBand(
                primitiveId = PRIMITIVE_ID_CLICK,
                start = FALLBACK_CLICK_START,
                end = FALLBACK_CLICK_END,
                fraction = bandFraction(strength, clickStart, MAX_STRENGTH)
            )
        }
    }

    private fun bandFraction(value: Int, minVal: Int, maxVal: Int): Float =
        ((value - minVal).toFloat() / (maxVal - minVal).toFloat()).coerceIn(0f, 1f)

    private fun lerp(start: Float, end: Float, fraction: Float): Float = start + (end - start) * fraction

    private data class PrimitiveBand(
        val primitiveId: Int,
        val start: ProfileTriplet<Float>,
        val end: ProfileTriplet<Float>,
        val fraction: Float
    )
}
