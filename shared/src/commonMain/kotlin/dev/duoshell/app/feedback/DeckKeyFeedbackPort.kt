/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.feedback

import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import dev.duoshell.app.deck.KeySpec

val LocalKeySoundStyle = staticCompositionLocalOf { KeySoundStyle.MECHANICAL }
val LocalBandInstrumentConfig = staticCompositionLocalOf { BandInstrumentConfig() }
val LocalKeyMotionSuppressed = compositionLocalOf { false }
val LocalDeckKeyFeedbackPort = staticCompositionLocalOf<DeckKeyFeedbackPort?> { null }

/**
 * Classifies a [KeySpec] into a tactile feedback profile shared across Android and iOS.
 */
fun classifyKeyFeedbackProfile(spec: KeySpec): KeyFeedbackProfile = when (spec.action) {
    "SPACE", "ENTER", "BACKSPACE", "SOFT_NEWLINE" -> KeyFeedbackProfile.STABILIZED
    "TOGGLE_FN", "TOGGLE_L1", "LAYER_L1",
    "MOD_SHIFT", "MOD_CTRL", "MOD_ALT", "MOD_SUPER",
    "TOGGLE_LANG", "CYCLE_CN_SCHEME", "TOGGLE_CN_VARIANT", "CLEAR_PREEDIT",
    "OPEN_T9_SYMBOL_PANEL", "OPEN_T9_NUMBER_PANEL", "CLOSE_T9_SUBPANEL" -> KeyFeedbackProfile.MODIFIER
    else -> KeyFeedbackProfile.ALPHA
}

/**
 * Cross-platform tactile & acoustic feedback port consumed by shared ortholinear deck widgets.
 */
@Stable
interface DeckKeyFeedbackPort {
    @Suppress("LongParameterList")
    fun onKeyPress(
        spec: KeySpec,
        hapticEnabled: Boolean,
        hapticStrength: Int,
        soundEnabled: Boolean,
        soundVolume: Float,
        soundStyle: KeySoundStyle = KeySoundStyle.MECHANICAL,
        bandConfig: BandInstrumentConfig = BandInstrumentConfig()
    )

    @Suppress("LongParameterList")
    fun onFlickOrSelect(
        hapticEnabled: Boolean,
        hapticStrength: Int,
        soundEnabled: Boolean,
        soundVolume: Float,
        soundStyle: KeySoundStyle = KeySoundStyle.MECHANICAL,
        spec: KeySpec? = null,
        effectiveAction: String? = null,
        bandConfig: BandInstrumentConfig = BandInstrumentConfig()
    )

    @Suppress("LongParameterList")
    fun onKeyRepeat(
        spec: KeySpec,
        hapticEnabled: Boolean,
        hapticStrength: Int,
        soundEnabled: Boolean,
        soundVolume: Float,
        soundStyle: KeySoundStyle = KeySoundStyle.MECHANICAL,
        bandConfig: BandInstrumentConfig = BandInstrumentConfig()
    )

    fun onTrackpadTick(hapticEnabled: Boolean, hapticStrength: Int) = Unit

    fun previewHapticStrength(strength: Int) = Unit

    fun playSoundPreview(
        style: KeySoundStyle,
        volume: Float,
        bandConfig: BandInstrumentConfig = BandInstrumentConfig(),
        previewStep: Int = 0
    ) = Unit
}

object NoOpDeckKeyFeedbackPort : DeckKeyFeedbackPort {
    override fun onKeyPress(
        spec: KeySpec,
        hapticEnabled: Boolean,
        hapticStrength: Int,
        soundEnabled: Boolean,
        soundVolume: Float,
        soundStyle: KeySoundStyle,
        bandConfig: BandInstrumentConfig
    ) = Unit

    override fun onFlickOrSelect(
        hapticEnabled: Boolean,
        hapticStrength: Int,
        soundEnabled: Boolean,
        soundVolume: Float,
        soundStyle: KeySoundStyle,
        spec: KeySpec?,
        effectiveAction: String?,
        bandConfig: BandInstrumentConfig
    ) = Unit

    override fun onKeyRepeat(
        spec: KeySpec,
        hapticEnabled: Boolean,
        hapticStrength: Int,
        soundEnabled: Boolean,
        soundVolume: Float,
        soundStyle: KeySoundStyle,
        bandConfig: BandInstrumentConfig
    ) = Unit
}
