/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.feedback

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

enum class KeyFeedbackProfile {
    ALPHA,
    STABILIZED,
    MODIFIER
}

/**
 * Acoustic voice slots separating tactile keycap impacts, multi-root melody registers,
 * chord confirmations, and drum kit voices.
 */
enum class KeySoundSlot {
    ALPHA,
    STABILIZED,
    ENTER_HEAVY,
    MODIFIER,
    NOTE_C3,
    NOTE_G3,
    NOTE_D4,
    NOTE_A4,
    NOTE_E5,
    ENTER_CHORD,
    MODIFIER_LIGHT,
    DRUM_RIMSHOT
}

/**
 * User-selectable synthesized keycap and musical instrument styles persisted in
 * [dev.duoshell.app.settings.AppSettings].
 */
@Serializable
enum class KeySoundStyle(
    val displayLabel: String,
    val isMusical: Boolean = false,
    val isMelodyInstrument: Boolean = false
) {
    MECHANICAL("经典机械轴"),
    ARCADE_COMBO("街机连击"),
    RETRO_8BIT("8-Bit 复古"),
    SCIFI_SYNTH("科幻合成"),
    GRAND_PIANO("三角钢琴", isMusical = true, isMelodyInstrument = true),
    GUZHENG("国风古筝", isMusical = true, isMelodyInstrument = true),
    KALIMBA_MUSIC_BOX("八音盒·拇指琴", isMusical = true, isMelodyInstrument = true),
    MARIMBA_HANDPAN("马林巴·空灵鼓", isMusical = true, isMelodyInstrument = true),
    JAZZ_RHODES("爵士电钢", isMusical = true, isMelodyInstrument = true),
    HARP_NYLON("竖琴·古典吉他", isMusical = true, isMelodyInstrument = true),
    BRONZE_CHIME_JADE("编钟·玉磬", isMusical = true, isMelodyInstrument = true),
    ACOUSTIC_DRUM_KIT("原声架子鼓", isMusical = true, isMelodyInstrument = false),
    BAND_ENSEMBLE("乐队混搭", isMusical = true, isMelodyInstrument = false);

    val isBandMode: Boolean
        get() = this == BAND_ENSEMBLE

    val isTactile: Boolean
        get() = !isMusical
}

/**
 * Functional key zones used by [KeySoundStyle.BAND_ENSEMBLE] to route different key categories
 * to distinct instruments.
 */
@Serializable
enum class KeyInstrumentZone(val displayLabel: String) {
    LETTER("字母 / 拼音"),
    NUMBER("数字键"),
    SYMBOL("标点 / 符号"),
    FUNCTION("功能 / 大键")
}

/**
 * Sanitizes a zone instrument selection so [KeySoundStyle.BAND_ENSEMBLE] can never recurse onto itself.
 */
fun sanitizeBandZoneInstrument(style: KeySoundStyle, fallback: KeySoundStyle): KeySoundStyle =
    if (style == KeySoundStyle.BAND_ENSEMBLE) {
        if (fallback == KeySoundStyle.BAND_ENSEMBLE) KeySoundStyle.GRAND_PIANO else fallback
    } else {
        style
    }

/**
 * Per-zone instrument routing configuration for [KeySoundStyle.BAND_ENSEMBLE].
 */
@Immutable
data class BandInstrumentConfig(
    val letterInstrument: KeySoundStyle = KeySoundStyle.GRAND_PIANO,
    val numberInstrument: KeySoundStyle = KeySoundStyle.KALIMBA_MUSIC_BOX,
    val symbolInstrument: KeySoundStyle = KeySoundStyle.GUZHENG,
    val functionInstrument: KeySoundStyle = KeySoundStyle.ACOUSTIC_DRUM_KIT
) {
    fun sanitized(): BandInstrumentConfig = BandInstrumentConfig(
        letterInstrument = sanitizeBandZoneInstrument(letterInstrument, KeySoundStyle.GRAND_PIANO),
        numberInstrument = sanitizeBandZoneInstrument(numberInstrument, KeySoundStyle.KALIMBA_MUSIC_BOX),
        symbolInstrument = sanitizeBandZoneInstrument(symbolInstrument, KeySoundStyle.GUZHENG),
        functionInstrument = sanitizeBandZoneInstrument(functionInstrument, KeySoundStyle.ACOUSTIC_DRUM_KIT)
    )

    fun styleFor(zone: KeyInstrumentZone): KeySoundStyle = when (zone) {
        KeyInstrumentZone.LETTER -> sanitizeBandZoneInstrument(letterInstrument, KeySoundStyle.GRAND_PIANO)
        KeyInstrumentZone.NUMBER -> sanitizeBandZoneInstrument(numberInstrument, KeySoundStyle.KALIMBA_MUSIC_BOX)
        KeyInstrumentZone.SYMBOL -> sanitizeBandZoneInstrument(symbolInstrument, KeySoundStyle.GUZHENG)
        KeyInstrumentZone.FUNCTION -> sanitizeBandZoneInstrument(functionInstrument, KeySoundStyle.ACOUSTIC_DRUM_KIT)
    }
}

/**
 * Harmonic scale family assigned to each melody instrument.
 */
enum class KeyMusicalScale(
    val semitoneOffsets: IntArray,
    val maxDegreeIndex: Int
) {
    PENTATONIC(intArrayOf(0, 2, 4, 7, 9), maxDegreeIndex = 13),
    MAJOR(intArrayOf(0, 2, 4, 5, 7, 9, 11), maxDegreeIndex = 18)
}

/**
 * Deterministic pitch resolution selecting the nearest pre-synthesized root slot and playback rate.
 */
data class KeyPitchSelection(
    val degreeIndex: Int,
    val midiNote: Int,
    val slot: KeySoundSlot,
    val rate: Float
)

/**
 * Pure-Kotlin trigger resolution combining band zone routing, slot choice, and pitch rate.
 */
data class ResolvedSoundTrigger(
    val style: KeySoundStyle,
    val zone: KeyInstrumentZone,
    val slot: KeySoundSlot,
    val rate: Float,
    val midiNote: Int?,
    val degreeIndex: Int?
)

internal fun classifySoundSlotForKeyAction(action: String): KeySoundSlot = when (action) {
    "ENTER" -> KeySoundSlot.ENTER_HEAVY
    "SPACE", "BACKSPACE", "SOFT_NEWLINE" -> KeySoundSlot.STABILIZED
    "TOGGLE_FN", "TOGGLE_L1", "LAYER_L1",
    "MOD_SHIFT", "MOD_CTRL", "MOD_ALT", "MOD_SUPER",
    "TOGGLE_LANG", "CYCLE_CN_SCHEME", "TOGGLE_CN_VARIANT", "CLEAR_PREEDIT",
    "OPEN_T9_SYMBOL_PANEL", "OPEN_T9_NUMBER_PANEL", "CLOSE_T9_SUBPANEL" -> KeySoundSlot.MODIFIER
    else -> KeySoundSlot.ALPHA
}

internal const val KEY_SOUND_SAMPLE_RATE_HZ = 44_100
internal const val KEY_SOUND_MIN_MUSICAL_DURATION_MS = 160
internal const val KEY_SOUND_MAX_MUSICAL_DURATION_MS = 360
