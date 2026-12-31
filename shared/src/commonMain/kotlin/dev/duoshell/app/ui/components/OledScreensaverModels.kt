/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.components

import androidx.compose.runtime.Immutable
import dev.duoshell.app.platform.MonotonicClock
import dev.duoshell.app.ssh.ConnectionState

const val DEFAULT_SCREENSAVER_RELOCATE_INTERVAL_MS: Long = 25_000L
const val DEFAULT_ACTIVE_OUTPUT_WINDOW_MS: Long = 4_000L
const val DEFAULT_SCREENSAVER_WINDOW_BRIGHTNESS: Float = 0.15f
const val MIN_SCREENSAVER_WINDOW_BRIGHTNESS: Float = 0.01f
const val MAX_SCREENSAVER_WINDOW_BRIGHTNESS: Float = 1.0f
const val SCREENSAVER_PILL_MIN_BIAS: Float = 0.12f
const val SCREENSAVER_PILL_MAX_BIAS: Float = 0.88f
const val SCREENSAVER_OVERLAY_EDGE_MARGIN_DP: Float = 16f
const val SCREENSAVER_HUD_ACTIVE_BADGE: String = "DuoShell 运行中 · 未锁屏"
const val SCREENSAVER_HUD_WAKE_HINT: String = "轻触屏幕任意位置唤醒 · 请勿按电源键"

private const val HALTON_INDEX_WRAP: Int = 1_000_000

/** Formatted two-line status payload rendered inside the low-luminance AOD pill. */
@Immutable
data class ScreensaverStatusLines(
    val primaryLine: String,
    val secondaryLine: String,
    val isOutputActive: Boolean
)

/** High-visibility burn-in-safe HUD presentation model for the OLED screensaver card. */
@Immutable
data class ScreensaverHudModel(
    val clockText: String,
    val activeBadgeText: String,
    val sessionLine: String,
    val stateLabel: String,
    val activityLine: String,
    val wakeHintText: String,
    val isOutputActive: Boolean,
    val connectionState: ConnectionState?
)

@Immutable
data class ScreensaverSessionSnapshot(
    val sessionTitle: String? = null,
    val connectionState: ConnectionState? = null,
    val lastTerminalOutputRealtimeMs: Long? = null
)

@Immutable
data class ScreensaverOverlayConfig(
    val relocateIntervalMs: Long = DEFAULT_SCREENSAVER_RELOCATE_INTERVAL_MS,
    val activeOutputWindowMs: Long = DEFAULT_ACTIVE_OUTPUT_WINDOW_MS,
    val screensaverWindowBrightness: Float = DEFAULT_SCREENSAVER_WINDOW_BRIGHTNESS
)

data class ScreensaverStatusInput(
    val clockText: String,
    val sessionTitle: String?,
    val connectionState: ConnectionState?,
    val lastTerminalOutputRealtimeMs: Long?,
    val nowRealtimeMs: Long,
    val activeOutputWindowMs: Long = DEFAULT_ACTIVE_OUTPUT_WINDOW_MS
)

/** Clamps hardware window override brightness to `[0.01f, 1.0f]`, recovering non-finite values. */
fun sanitizeScreensaverBrightness(brightness: Float): Float = if (brightness.isFinite()) {
    brightness.coerceIn(MIN_SCREENSAVER_WINDOW_BRIGHTNESS, MAX_SCREENSAVER_WINDOW_BRIGHTNESS)
} else {
    DEFAULT_SCREENSAVER_WINDOW_BRIGHTNESS
}

/** Computes the 1-based radical inverse element in base [base] for low-discrepancy 2D orbit placement. */
fun halton(index: Int, base: Int): Float {
    require(base >= 2) { "Halton base must be >= 2, got $base" }
    if (index <= 0) return 0f
    var result = 0.0
    var f = 1.0
    var i = index
    while (i > 0) {
        f /= base.toDouble()
        result += f * (i % base)
        i /= base
    }
    return result.toFloat().coerceIn(0f, 1f)
}

/** Maps an integer orbit [step] to bounded `(xFraction, yFraction)` coordinates within `[0.12f, 0.88f]`. */
fun screensaverPillBiasFraction(step: Int): Pair<Float, Float> {
    val normalizedStep = if (step >= 0) step else ((step % HALTON_INDEX_WRAP) + HALTON_INDEX_WRAP) % HALTON_INDEX_WRAP
    val index = normalizedStep + 1
    val span = SCREENSAVER_PILL_MAX_BIAS - SCREENSAVER_PILL_MIN_BIAS
    val x = (SCREENSAVER_PILL_MIN_BIAS + halton(index, base = 2) * span)
        .coerceIn(SCREENSAVER_PILL_MIN_BIAS, SCREENSAVER_PILL_MAX_BIAS)
    val y = (SCREENSAVER_PILL_MIN_BIAS + halton(index, base = 3) * span)
        .coerceIn(SCREENSAVER_PILL_MIN_BIAS, SCREENSAVER_PILL_MAX_BIAS)
    return x to y
}

fun sampleScreensaverNowRealtimeMs(): Long = MonotonicClock.nowMs()

fun isTerminalOutputActive(
    lastTerminalOutputRealtimeMs: Long?,
    nowRealtimeMs: Long,
    activeOutputWindowMs: Long = DEFAULT_ACTIVE_OUTPUT_WINDOW_MS
): Boolean = lastTerminalOutputRealtimeMs != null &&
    activeOutputWindowMs > 0L &&
    (nowRealtimeMs - lastTerminalOutputRealtimeMs) in 0L until activeOutputWindowMs

fun isScreensaverOverlayLoopActive(active: Boolean, isUiStarted: Boolean): Boolean = active && isUiStarted

internal fun nextScreensaverOrbitStep(currentStep: Int): Int = if (currentStep == Int.MAX_VALUE) 0 else currentStep + 1

fun computeScreensaverCardTopLeftDp(
    containerWidthDp: Float,
    containerHeightDp: Float,
    cardWidthDp: Float,
    cardHeightDp: Float,
    orbitStep: Int
): Pair<Float, Float> {
    val (biasFracX, biasFracY) = screensaverPillBiasFraction(orbitStep)
    val margin = SCREENSAVER_OVERLAY_EDGE_MARGIN_DP
    val innerWidth = (containerWidthDp - margin * 2f).coerceAtLeast(0f)
    val innerHeight = (containerHeightDp - margin * 2f).coerceAtLeast(0f)
    val left = margin + (innerWidth - cardWidthDp.coerceIn(0f, innerWidth)) * biasFracX
    val top = margin + (innerHeight - cardHeightDp.coerceIn(0f, innerHeight)) * biasFracY
    return left to top
}
