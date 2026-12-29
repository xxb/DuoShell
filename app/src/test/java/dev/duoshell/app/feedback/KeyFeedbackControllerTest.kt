/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.feedback

import android.os.Build
import android.os.VibrationEffect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyFeedbackControllerTest {

    @Test
    fun `motor tier selection rejects zero-duration HAL primitives like Pocket Duo`() {
        // Real Pocket Duo behavior: API 31+ reports primitives supported, but getPrimitiveDurations returns 0ms
        val pocketDuoProbe = HapticCapabilityProbe(
            sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
            supportsTickAndClickPrimitives = true,
            supportsLowTickPrimitive = true,
            minPrimitiveDurationMs = 0,
            hasAmplitudeControl = false
        )
        assertEquals(HapticMotorTier.DURATION_ONESHOT, HapticEffectPlanner.resolveMotorTier(pocketDuoProbe))

        // API 31+ reporting 0ms primitives with amplitude control falls back to AMPLITUDE_ONESHOT
        val brokenPrimWithAmp = pocketDuoProbe.copy(hasAmplitudeControl = true)
        assertEquals(HapticMotorTier.AMPLITUDE_ONESHOT, HapticEffectPlanner.resolveMotorTier(brokenPrimWithAmp))

        // Genuine API 31+ hardware with positive primitive durations selects PRIMITIVES_API31
        val genuinePrimitiveMotor = pocketDuoProbe.copy(minPrimitiveDurationMs = 12)
        assertEquals(HapticMotorTier.PRIMITIVES_API31, HapticEffectPlanner.resolveMotorTier(genuinePrimitiveMotor))

        // Pre-API 31 (API 30) skips primitives safely (no getPrimitiveDurations API) -> amplitude or duration
        val api30Amp = HapticCapabilityProbe(
            sdkInt = Build.VERSION_CODES.R,
            supportsTickAndClickPrimitives = true,
            supportsLowTickPrimitive = true,
            minPrimitiveDurationMs = 10,
            hasAmplitudeControl = true
        )
        assertEquals(HapticMotorTier.AMPLITUDE_ONESHOT, HapticEffectPlanner.resolveMotorTier(api30Amp))
    }

    @Test
    fun `all 3 motor tiers scale monotonically across stepless 1-100 range with ultra-light floors`() {
        for (profile in KeyFeedbackProfile.entries) {
            var prevDurOnly = 0L
            var prevAmpMs = 0L
            var prevAmp = 0
            var prevLowTickWeight = -1
            var prevLowTickScale = 0f
            var prevFallbackWeight = -1
            var prevFallbackScale = 0f
            for (strength in HapticEffectPlanner.MIN_ACTIVE_STRENGTH..HapticEffectPlanner.MAX_STRENGTH) {
                val durOnly = HapticEffectPlanner.resolveDurationOneShotMs(profile, strength)
                assertTrue("Duration-only must stay strictly positive at $strength%", durOnly >= 1L)
                assertTrue("Duration-only must not decrease for $profile at $strength%", durOnly >= prevDurOnly)
                prevDurOnly = durOnly

                val ampSpec = HapticEffectPlanner.resolveAmplitudeOneShotSpec(profile, strength)
                assertTrue("Amplitude duration must stay >= 1ms at $strength%", ampSpec.durationMs >= 1L)
                assertTrue(ampSpec.durationMs >= prevAmpMs)
                assertTrue(ampSpec.amplitude >= prevAmp && ampSpec.amplitude in 1..255)
                prevAmpMs = ampSpec.durationMs
                prevAmp = ampSpec.amplitude

                val primLowTick = HapticEffectPlanner.resolvePrimitiveSpec(
                    profile = profile,
                    strength = strength,
                    supportsLowTick = true
                )
                assertTrue(primLowTick.scale in 0.02f..1.0f)
                val lowWeight = primitiveWeight(primLowTick.primitiveId)
                assertTrue(lowWeight >= prevLowTickWeight)
                if (lowWeight == prevLowTickWeight) {
                    assertTrue(primLowTick.scale >= prevLowTickScale)
                }
                prevLowTickWeight = lowWeight
                prevLowTickScale = primLowTick.scale

                val primFallback = HapticEffectPlanner.resolvePrimitiveSpec(
                    profile = profile,
                    strength = strength,
                    supportsLowTick = false
                )
                assertTrue(primFallback.scale in 0.02f..1.0f)
                val fbWeight = primitiveWeight(primFallback.primitiveId)
                assertTrue(fbWeight >= prevFallbackWeight)
                if (fbWeight == prevFallbackWeight) {
                    assertTrue(primFallback.scale >= prevFallbackScale)
                }
                prevFallbackWeight = fbWeight
                prevFallbackScale = primFallback.scale
            }
        }

        // Duration-only floor reaches 1ms whisper, 2ms at 15% Night, <=10ms at 50% Medium, and 24/26/28ms peak
        assertEquals(1L, HapticEffectPlanner.resolveDurationOneShotMs(KeyFeedbackProfile.MODIFIER, 1))
        assertEquals(1L, HapticEffectPlanner.resolveDurationOneShotMs(KeyFeedbackProfile.ALPHA, 1))
        assertEquals(1L, HapticEffectPlanner.resolveDurationOneShotMs(KeyFeedbackProfile.STABILIZED, 1))
        assertEquals(2L, HapticEffectPlanner.resolveDurationOneShotMs(KeyFeedbackProfile.MODIFIER, 15))
        assertEquals(2L, HapticEffectPlanner.resolveDurationOneShotMs(KeyFeedbackProfile.ALPHA, 15))
        assertEquals(2L, HapticEffectPlanner.resolveDurationOneShotMs(KeyFeedbackProfile.STABILIZED, 15))
        assertTrue(HapticEffectPlanner.resolveDurationOneShotMs(KeyFeedbackProfile.STABILIZED, 50) <= 10L)
        assertEquals(24L, HapticEffectPlanner.resolveDurationOneShotMs(KeyFeedbackProfile.MODIFIER, 100))
        assertEquals(26L, HapticEffectPlanner.resolveDurationOneShotMs(KeyFeedbackProfile.ALPHA, 100))
        assertEquals(28L, HapticEffectPlanner.resolveDurationOneShotMs(KeyFeedbackProfile.STABILIZED, 100))

        // Amplitude-control tier starts at ultra-light 2-3ms / amp <= 8 and reaches 255 peak
        val ampWhisper = HapticEffectPlanner.resolveAmplitudeOneShotSpec(KeyFeedbackProfile.ALPHA, 1)
        assertTrue(ampWhisper.durationMs <= 3L && ampWhisper.amplitude <= 8)
        assertEquals(
            255,
            HapticEffectPlanner.resolveAmplitudeOneShotSpec(KeyFeedbackProfile.ALPHA, 100).amplitude
        )
        assertEquals(
            255,
            HapticEffectPlanner.resolveAmplitudeOneShotSpec(KeyFeedbackProfile.STABILIZED, 100).amplitude
        )

        // Primitives tier selects ultra-light LOW_TICK at 1% (<= 0.05f), falling back cleanly to ultra-light TICK
        val lowTickWhisper = HapticEffectPlanner.resolvePrimitiveSpec(
            profile = KeyFeedbackProfile.ALPHA,
            strength = 1,
            supportsLowTick = true
        )
        assertEquals(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, lowTickWhisper.primitiveId)
        assertTrue(lowTickWhisper.scale in 0.02f..0.05f)

        val fallbackTickWhisper = HapticEffectPlanner.resolvePrimitiveSpec(
            profile = KeyFeedbackProfile.ALPHA,
            strength = 1,
            supportsLowTick = false
        )
        assertEquals(VibrationEffect.Composition.PRIMITIVE_TICK, fallbackTickWhisper.primitiveId)
        assertTrue(fallbackTickWhisper.scale in 0.02f..0.05f)

        val alphaPeak = HapticEffectPlanner.resolvePrimitiveSpec(
            profile = KeyFeedbackProfile.ALPHA,
            strength = 100,
            supportsLowTick = true
        )
        assertEquals(VibrationEffect.Composition.PRIMITIVE_CLICK, alphaPeak.primitiveId)
        assertEquals(1.0f, alphaPeak.scale, 0.0001f)
    }

    @Test
    fun `softenSecondaryStrength attenuates repeat and trackpad ticks without muting active strength`() {
        assertEquals(0, HapticEffectPlanner.softenSecondaryStrength(0))
        assertEquals(1, HapticEffectPlanner.softenSecondaryStrength(1))
        assertEquals(11, HapticEffectPlanner.softenSecondaryStrength(15))
        assertEquals(35, HapticEffectPlanner.softenSecondaryStrength(50))
        assertEquals(70, HapticEffectPlanner.softenSecondaryStrength(100))
    }

    @Test
    fun `pure Kotlin haptic constants match Android SDK definitions`() {
        assertEquals(Build.VERSION_CODES.S, HapticEffectPlanner.MIN_PRIMITIVE_COMPOSITION_SDK_INT)
        assertEquals(VibrationEffect.Composition.PRIMITIVE_CLICK, HapticEffectPlanner.PRIMITIVE_ID_CLICK)
        assertEquals(VibrationEffect.Composition.PRIMITIVE_TICK, HapticEffectPlanner.PRIMITIVE_ID_TICK)
        assertEquals(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, HapticEffectPlanner.PRIMITIVE_ID_LOW_TICK)
    }

    @Test
    fun `KeyFeedbackController dispatches debounce, combo escalation, repeat softening, fallback tap, and release`() {
        var nowNs = 1_000_000_000L
        val haptics = mutableListOf<Pair<KeyFeedbackProfile, Int>>()
        var fallbackTaps = 0
        var hapticAvailable = true
        var hapticReleased = false
        val notes = mutableListOf<Triple<KeySoundStyle, KeySoundSlot, Pair<Float, Float>>>()
        var audioReleased = false
        lateinit var resolvedSample: (KeySoundStyle, KeySoundSlot) -> ShortArray

        val controller = KeyFeedbackController(
            hapticBackend = object : KeyHapticBackend {
                override fun trigger(profile: KeyFeedbackProfile, strength: Int): Boolean {
                    if (hapticReleased || !hapticAvailable) return false
                    haptics += profile to strength
                    return true
                }

                override fun performFallbackTap() {
                    fallbackTaps++
                }

                override fun release() {
                    hapticReleased = true
                }
            },
            audioBackendFactory = { resolver ->
                resolvedSample = resolver
                object : KeyAudioNoteBackend {
                    override fun enqueue(style: KeySoundStyle, slot: KeySoundSlot, gain: Float, rate: Float) {
                        notes += Triple(style, slot, gain to rate)
                    }

                    override fun release() {
                        audioReleased = true
                    }
                }
            },
            cacheDir = null,
            nanoClockNs = { nowNs },
            preloadAsync = false
        )

        val alphaKey = dev.duoshell.app.deck.KeySpec(label = "a", action = "a")
        val enterKey = dev.duoshell.app.deck.KeySpec(label = "Enter", action = "ENTER")

        controller.onKeyPress(
            spec = alphaKey,
            hapticEnabled = true,
            hapticStrength = 50,
            soundEnabled = true,
            soundVolume = 0.8f,
            soundStyle = KeySoundStyle.ARCADE_COMBO
        )
        // Immediate duplicate strike within minGapNs is debounced
        nowNs += 500_000L
        controller.onKeyPress(
            spec = alphaKey,
            hapticEnabled = true,
            hapticStrength = 50,
            soundEnabled = true,
            soundVolume = 0.8f,
            soundStyle = KeySoundStyle.ARCADE_COMBO
        )
        assertEquals(1, haptics.size)
        assertEquals(1, notes.size)
        assertEquals(1.0f, notes[0].third.second, 0.0001f)

        // Rapid follow-up within 220ms escalates combo pitch rate
        nowNs += 100_000_000L
        controller.onKeyPress(
            spec = alphaKey,
            hapticEnabled = true,
            hapticStrength = 50,
            soundEnabled = true,
            soundVolume = 0.8f,
            soundStyle = KeySoundStyle.ARCADE_COMBO
        )
        assertTrue(notes[1].third.second > notes[0].third.second)

        // Enter resets combo pitch back to 1.0f
        nowNs += 50_000_000L
        controller.onKeyPress(
            spec = enterKey,
            hapticEnabled = true,
            hapticStrength = 50,
            soundEnabled = true,
            soundVolume = 0.8f,
            soundStyle = KeySoundStyle.ARCADE_COMBO
        )
        assertEquals(1.0f, notes[2].third.second, 0.0001f)

        // Idle gap > 220ms + repeat softens haptic strength and attenuates gain
        nowNs += 300_000_000L
        controller.onKeyRepeat(
            spec = alphaKey,
            hapticEnabled = true,
            hapticStrength = 50,
            soundEnabled = true,
            soundVolume = 0.8f,
            soundStyle = KeySoundStyle.MECHANICAL
        )
        assertEquals(HapticEffectPlanner.softenSecondaryStrength(50), haptics.last().second)
        assertTrue(notes.last().third.first < 0.5f)

        // Preview invokes performFallbackTap when backend declines trigger
        hapticAvailable = false
        controller.previewHapticStrength(40)
        assertEquals(1, fallbackTaps)

        // Band mode preview cycles zones and in-memory PCM resolver works without cacheDir
        nowNs += 50_000_000L
        val beforePreview = notes.size
        controller.playPreview(style = KeySoundStyle.BAND_ENSEMBLE, volume = 0.7f, previewStep = 0)
        assertEquals(beforePreview + 1, notes.size)
        assertTrue(resolvedSample(KeySoundStyle.MECHANICAL, KeySoundSlot.ALPHA).isNotEmpty())

        // Release prevents subsequent triggers (sound, haptic, and fallback tap)
        controller.release()
        assertTrue(hapticReleased)
        assertTrue(audioReleased)
        val notesAfterRelease = notes.size
        val hapticsAfterRelease = haptics.size
        val fallbackTapsAfterRelease = fallbackTaps
        nowNs += 500_000_000L
        controller.onKeyPress(
            spec = alphaKey,
            hapticEnabled = true,
            hapticStrength = 60,
            soundEnabled = true,
            soundVolume = 0.8f
        )
        controller.previewHapticStrength(60)
        assertEquals(notesAfterRelease, notes.size)
        assertEquals(hapticsAfterRelease, haptics.size)
        assertEquals(fallbackTapsAfterRelease, fallbackTaps)
    }

    @Test
    fun `KeyFeedbackController skips fallback tap if release races with haptic backend trigger`() {
        var fallbackTaps = 0
        lateinit var controllerForKeyPress: KeyFeedbackController
        controllerForKeyPress = KeyFeedbackController(
            hapticBackend = object : KeyHapticBackend {
                override fun trigger(profile: KeyFeedbackProfile, strength: Int): Boolean {
                    controllerForKeyPress.release()
                    return false
                }

                override fun performFallbackTap() {
                    fallbackTaps++
                }

                override fun release() = Unit
            },
            audioBackendFactory = {
                object : KeyAudioNoteBackend {
                    override fun enqueue(style: KeySoundStyle, slot: KeySoundSlot, gain: Float, rate: Float) = Unit
                    override fun release() = Unit
                }
            },
            cacheDir = null,
            nanoClockNs = { 0L },
            preloadAsync = false
        )

        controllerForKeyPress.onKeyPress(
            spec = dev.duoshell.app.deck.KeySpec(label = "a", action = "a"),
            hapticEnabled = true,
            hapticStrength = 50,
            soundEnabled = false,
            soundVolume = 0f
        )
        assertEquals(0, fallbackTaps)

        lateinit var controllerForPreview: KeyFeedbackController
        controllerForPreview = KeyFeedbackController(
            hapticBackend = object : KeyHapticBackend {
                override fun trigger(profile: KeyFeedbackProfile, strength: Int): Boolean {
                    controllerForPreview.release()
                    return false
                }

                override fun performFallbackTap() {
                    fallbackTaps++
                }

                override fun release() = Unit
            },
            audioBackendFactory = {
                object : KeyAudioNoteBackend {
                    override fun enqueue(style: KeySoundStyle, slot: KeySoundSlot, gain: Float, rate: Float) = Unit
                    override fun release() = Unit
                }
            },
            cacheDir = null,
            nanoClockNs = { 0L },
            preloadAsync = false
        )

        controllerForPreview.previewHapticStrength(50)
        assertEquals(0, fallbackTaps)
    }

    @Test
    fun `PolyphonicVoiceEngine resamples and soft-limits concurrent loud voices without clipping`() {
        val engine = PolyphonicVoiceEngine(outputSampleRateHz = 48_000, sourceSampleRateHz = 44_100, maxVoices = 4)
        val loudWave = ShortArray(200) { 28_000 }
        repeat(4) {
            engine.noteOn(loudWave, gain = 1.0f, rate = 1.0f)
        }
        val out = ShortArray(64)
        val active = engine.mixFrames(out, out.size)
        assertTrue(active)
        assertTrue(out.all { it in 1..Short.MAX_VALUE })

        engine.clear()
        assertTrue(!engine.mixFrames(out, out.size))
        assertTrue(out.all { it == 0.toShort() })
    }

    private fun primitiveWeight(primitiveId: Int): Int = when (primitiveId) {
        VibrationEffect.Composition.PRIMITIVE_LOW_TICK -> 0
        VibrationEffect.Composition.PRIMITIVE_TICK -> 1
        else -> 2
    }
}
