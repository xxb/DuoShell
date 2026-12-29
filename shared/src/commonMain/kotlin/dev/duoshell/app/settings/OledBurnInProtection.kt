/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.settings

/** Interval between deterministic 1-step Stage 1 pixel-orbit shifts (90 seconds). */
const val PIXEL_ORBIT_INTERVAL_MS: Long = 90_000L

/** Opacity target for thumb-deck controls during Stage 2 idle dimming (15% luminance). */
const val DECK_DIM_ALPHA: Float = 0.15f

/** Smooth fade-down transition duration when entering Stage 2 deck dimming. */
const val DECK_DIM_TRANSITION_MS: Int = 600

/** Snappy wake-up transition duration when returning to full brightness on touch/key input. */
const val DECK_WAKE_TRANSITION_MS: Int = 120

const val DEFAULT_PIXEL_ORBIT_ENABLED: Boolean = true
const val DEFAULT_DECK_AUTO_DIM_SECONDS: Int = 60
const val DEFAULT_OLED_SCREENSAVER_SECONDS: Int = 180

/** Preset timeout choices (in seconds) for Stage 2 keyboard auto-dim; 0 disables auto-dim. */
val PIXEL_ORBIT_OPTIONS_IDLE_DIM: List<Int> = listOf(0, 30, 60, 120, 300)

/** Preset timeout choices (in seconds) for Stage 3 pure-black OLED screensaver; 0 disables auto-screensaver. */
val OLED_SCREENSAVER_OPTIONS_SECONDS: List<Int> = listOf(0, 60, 180, 300, 600)

/**
 * Deterministic 12-point perimeter ring within ±2f px so thumb decks and side-rail
 * slowly orbit sub-keycap margins without ever shifting layout bounds or terminal PTY size.
 */
private val PIXEL_ORBIT_RING_PX: List<Pair<Float, Float>> = listOf(
    0f to -2f,
    1f to -2f,
    2f to -1f,
    2f to 0f,
    2f to 1f,
    1f to 2f,
    0f to 2f,
    -1f to 2f,
    -2f to 1f,
    -2f to 0f,
    -2f to -1f,
    -1f to -2f
)

/** Three-stage OLED burn-in & idle protection state. */
enum class IdleProtectionStage {
    ACTIVE,
    DECK_DIMMED,
    SCREENSAVER
}

/** Clamps illegal negative idle timeout thresholds to 0 (disabled). */
fun sanitizeIdleTimeoutSeconds(seconds: Int): Int = seconds.coerceAtLeast(0)

/**
 * Resolves the Stage 1 pixel-orbit translation offset `(dx, dy)` in px.
 * Returns `(0f, 0f)` whenever pixel orbit is disabled, layout splitters are unlocked,
 * or the full-screen OLED screensaver is active.
 */
fun resolvePixelOrbitOffsetPx(
    enabled: Boolean,
    layoutUnlocked: Boolean,
    screensaverActive: Boolean,
    step: Int
): Pair<Float, Float> {
    if (!enabled || layoutUnlocked || screensaverActive) {
        return 0f to 0f
    }
    return PIXEL_ORBIT_RING_PX[step.mod(PIXEL_ORBIT_RING_PX.size)]
}

/**
 * Resolves the active idle-protection stage with strict safety precedence:
 * 1. Active modals or voice recognition always force [IdleProtectionStage.ACTIVE].
 * 2. Manual screensaver activation enters [IdleProtectionStage.SCREENSAVER].
 * 3. Automatic screensaver timeout takes precedence over deck auto-dim if shorter or equal.
 * 4. Deck auto-dim timeout enters [IdleProtectionStage.DECK_DIMMED].
 * 5. Otherwise remains [IdleProtectionStage.ACTIVE] (0 disables a timed stage).
 */
fun resolveIdleProtectionStage(
    idleElapsedMs: Long,
    manualScreensaverActive: Boolean,
    deckAutoDimSeconds: Int,
    oledScreensaverSeconds: Int,
    modalOrVoiceActive: Boolean
): IdleProtectionStage {
    if (modalOrVoiceActive) {
        return IdleProtectionStage.ACTIVE
    }
    if (manualScreensaverActive) {
        return IdleProtectionStage.SCREENSAVER
    }
    val elapsedMs = idleElapsedMs.coerceAtLeast(0L)
    val cleanScreensaverSeconds = sanitizeIdleTimeoutSeconds(oledScreensaverSeconds)
    if (cleanScreensaverSeconds > 0 && elapsedMs >= cleanScreensaverSeconds.toLong() * 1000L) {
        return IdleProtectionStage.SCREENSAVER
    }
    val cleanAutoDimSeconds = sanitizeIdleTimeoutSeconds(deckAutoDimSeconds)
    if (cleanAutoDimSeconds > 0 && elapsedMs >= cleanAutoDimSeconds.toLong() * 1000L) {
        return IdleProtectionStage.DECK_DIMMED
    }
    return IdleProtectionStage.ACTIVE
}

/** Formats preset labels for the idle deck auto-dim chip group (`0=关闭, 30s, 60s, 2m, 5m`). */
fun formatDeckAutoDimOptionLabel(seconds: Int, offLabel: String = "关闭"): String {
    val clean = sanitizeIdleTimeoutSeconds(seconds)
    return when {
        clean == 0 -> offLabel
        clean <= 60 || clean % 60 != 0 -> "${clean}s"
        else -> "${clean / 60}m"
    }
}

/** Formats preset labels for the auto OLED screensaver chip group (`0=关闭, 1m, 3m, 5m, 10m`). */
fun formatOledScreensaverOptionLabel(seconds: Int, offLabel: String = "关闭"): String {
    val clean = sanitizeIdleTimeoutSeconds(seconds)
    return when {
        clean == 0 -> offLabel
        clean < 60 || clean % 60 != 0 -> "${clean}s"
        else -> "${clean / 60}m"
    }
}
