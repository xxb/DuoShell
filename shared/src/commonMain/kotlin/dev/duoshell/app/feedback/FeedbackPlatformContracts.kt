/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.feedback

/**
 * Cross-platform key haptic feedback backend decoupled from Android `Vibrator`/`View`.
 */
interface KeyHapticBackend {
    fun trigger(profile: KeyFeedbackProfile, strength: Int): Boolean

    fun performFallbackTap() = Unit

    fun release() = Unit
}

object NoOpKeyHapticBackend : KeyHapticBackend {
    override fun trigger(profile: KeyFeedbackProfile, strength: Int): Boolean = false
}

/**
 * Cross-platform low-latency key acoustic note backend decoupled from Android `AudioTrack`.
 */
interface KeyAudioNoteBackend {
    fun enqueue(style: KeySoundStyle, slot: KeySoundSlot, gain: Float, rate: Float)

    fun release() = Unit
}

object NoOpKeyAudioNoteBackend : KeyAudioNoteBackend {
    override fun enqueue(style: KeySoundStyle, slot: KeySoundSlot, gain: Float, rate: Float) = Unit
}
