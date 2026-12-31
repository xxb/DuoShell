/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.feedback

import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.ios.IosHostFeedbackBridge
import dev.duoshell.app.platform.MonotonicClock
import dev.duoshell.app.platform.SharedLock
import dev.duoshell.app.platform.sharedSynchronized

/**
 * iOS implementation of [DeckKeyFeedbackPort] delegating key haptics to [IosHostFeedbackBridge]
 * with monotonic debounce intervals matching Android's `KeyFeedbackController`.
 */
class IosDeckKeyFeedbackPort(
    private val bridge: IosHostFeedbackBridge,
    private val nanoClockNs: () -> Long = MonotonicClock::nowNanos
) : DeckKeyFeedbackPort {
    private val lock = SharedLock()
    private var lastHapticNs: Long = Long.MIN_VALUE

    override fun onKeyPress(
        spec: KeySpec,
        hapticEnabled: Boolean,
        hapticStrength: Int,
        soundEnabled: Boolean,
        soundVolume: Float,
        soundStyle: KeySoundStyle,
        bandConfig: BandInstrumentConfig
    ) {
        if (!hapticEnabled || hapticStrength <= 0) return
        val strong = classifyKeyFeedbackProfile(spec) != KeyFeedbackProfile.ALPHA
        triggerDebounced(strong = strong, minGapNs = KEY_PRESS_GAP_NS)
    }

    override fun onFlickOrSelect(
        hapticEnabled: Boolean,
        hapticStrength: Int,
        soundEnabled: Boolean,
        soundVolume: Float,
        soundStyle: KeySoundStyle,
        spec: KeySpec?,
        effectiveAction: String?,
        bandConfig: BandInstrumentConfig
    ) {
        if (!hapticEnabled || hapticStrength <= 0) return
        triggerDebounced(strong = true, minGapNs = FLICK_SELECT_GAP_NS)
    }

    override fun onKeyRepeat(
        spec: KeySpec,
        hapticEnabled: Boolean,
        hapticStrength: Int,
        soundEnabled: Boolean,
        soundVolume: Float,
        soundStyle: KeySoundStyle,
        bandConfig: BandInstrumentConfig
    ) {
        if (!hapticEnabled || hapticStrength <= 0) return
        triggerDebounced(strong = false, minGapNs = KEY_REPEAT_GAP_NS)
    }

    override fun onTrackpadTick(hapticEnabled: Boolean, hapticStrength: Int) {
        if (!hapticEnabled || hapticStrength <= 0) return
        triggerDebounced(strong = false, minGapNs = TRACKPAD_TICK_GAP_NS)
    }

    override fun previewHapticStrength(strength: Int) {
        if (strength <= 0) return
        bridge.performKeyHaptic(strong = strength >= STRONG_HAPTIC_PREVIEW_THRESHOLD)
    }

    private fun triggerDebounced(strong: Boolean, minGapNs: Long) {
        val shouldFire = sharedSynchronized(lock) {
            val now = nanoClockNs()
            val prev = lastHapticNs
            if (prev != Long.MIN_VALUE && now - prev < minGapNs) {
                false
            } else {
                lastHapticNs = now
                true
            }
        }
        if (shouldFire) {
            bridge.performKeyHaptic(strong = strong)
        }
    }

    private companion object {
        const val KEY_PRESS_GAP_NS = 8_000_000L
        const val FLICK_SELECT_GAP_NS = 12_000_000L
        const val KEY_REPEAT_GAP_NS = 30_000_000L
        const val TRACKPAD_TICK_GAP_NS = 22_000_000L
        const val STRONG_HAPTIC_PREVIEW_THRESHOLD = 60
    }
}
