/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.Window
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import dev.duoshell.app.platform.MonotonicClock
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ssh.ShellSession
import dev.duoshell.app.ui.i18n.AppStrings
import dev.duoshell.app.ui.i18n.AppStringsZhCn
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.delay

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
private val ScreensaverClockInk = Color(0xFFE6EAF0)
private val ScreensaverHeadlineInk = Color(0xFFD8E6F5)
private val ScreensaverCardSurface = Color(0xFF0B1018)
private val ScreensaverWakePillSurface = Color(0xFF121B28)

/**
 * Formatted two-line status payload rendered inside the low-luminance AOD pill.
 */
data class ScreensaverStatusLines(
    val primaryLine: String,
    val secondaryLine: String,
    val isOutputActive: Boolean
)

/**
 * High-visibility burn-in-safe HUD presentation model for the OLED screensaver card.
 */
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

internal data class ScreensaverHudColors(
    val accentColor: Color,
    val borderColor: Color,
    val activityTextColor: Color
)

/**
 * Unwraps nested [ContextWrapper] instances (such as Compose's `ContextThemeWrapper`)
 * to locate the host [Activity] owning the window.
 */
tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> {
        val next = baseContext
        if (next == null || next === this) null else next.findActivity()
    }
    else -> null
}

/**
 * Clamps hardware window override brightness to `[0.01f, 1.0f]`, recovering non-finite values.
 */
fun sanitizeScreensaverBrightness(brightness: Float): Float = if (brightness.isFinite()) {
    brightness.coerceIn(MIN_SCREENSAVER_WINDOW_BRIGHTNESS, MAX_SCREENSAVER_WINDOW_BRIGHTNESS)
} else {
    DEFAULT_SCREENSAVER_WINDOW_BRIGHTNESS
}

/**
 * Computes the 1-based radical inverse element in base [base] for low-discrepancy 2D orbit placement.
 */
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

/**
 * Maps an integer orbit [step] to bounded `(xFraction, yFraction)` coordinates within
 * `[SCREENSAVER_PILL_MIN_BIAS, SCREENSAVER_PILL_MAX_BIAS]` (`[0.12f, 0.88f]`) using a 2D Halton sequence
 * `(base 2, base 3)` so the AOD pill never hugs screen edges or repeats stationary spots.
 */
fun screensaverPillBiasFraction(step: Int): Pair<Float, Float> {
    val normalizedStep = if (step >= 0) {
        step
    } else {
        ((step % HALTON_INDEX_WRAP) + HALTON_INDEX_WRAP) % HALTON_INDEX_WRAP
    }
    val index = normalizedStep + 1
    val span = SCREENSAVER_PILL_MAX_BIAS - SCREENSAVER_PILL_MIN_BIAS
    val x = (SCREENSAVER_PILL_MIN_BIAS + halton(index, base = 2) * span)
        .coerceIn(SCREENSAVER_PILL_MIN_BIAS, SCREENSAVER_PILL_MAX_BIAS)
    val y = (SCREENSAVER_PILL_MIN_BIAS + halton(index, base = 3) * span)
        .coerceIn(SCREENSAVER_PILL_MIN_BIAS, SCREENSAVER_PILL_MAX_BIAS)
    return x to y
}

/**
 * Formats terminal quiet duration in compact human-readable segments (`0s`, `59s`, `1m`, `59m 59s`, `1h`, `1h 5m`).
 */
fun formatQuietDuration(quietMs: Long): String {
    val totalSeconds = quietMs.coerceAtLeast(0L) / 1_000L
    if (totalSeconds < 60L) {
        return "${totalSeconds}s"
    }
    if (totalSeconds < 3_600L) {
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return if (seconds == 0L) "${minutes}m" else "${minutes}m ${seconds}s"
    }
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds % 3_600L) / 60L
    return if (minutes == 0L) "${hours}h" else "${hours}h ${minutes}m"
}

internal data class ScreensaverStatusInput(
    val clockText: String,
    val sessionTitle: String?,
    val connectionState: ConnectionState?,
    val lastTerminalOutputRealtimeMs: Long?,
    val nowRealtimeMs: Long,
    val activeOutputWindowMs: Long = DEFAULT_ACTIVE_OUTPUT_WINDOW_MS
)

/**
 * Maps [ConnectionState] to a concise localized status label for the screensaver capsule.
 */
fun resolveConnectionStateLabel(state: ConnectionState, strings: AppStrings = AppStringsZhCn): String =
    strings.screensaverConnectionStateLabel(state)

/**
 * Samples the shared monotonic clock used by both `OledScreensaverState` and [OledScreensaverOverlay].
 */
internal fun sampleScreensaverNowRealtimeMs(): Long = MonotonicClock.nowMs()

/**
 * Returns true when terminal output arrived within `[0, activeOutputWindowMs)` relative to [nowRealtimeMs].
 */
fun isTerminalOutputActive(
    lastTerminalOutputRealtimeMs: Long?,
    nowRealtimeMs: Long,
    activeOutputWindowMs: Long = DEFAULT_ACTIVE_OUTPUT_WINDOW_MS
): Boolean {
    if (lastTerminalOutputRealtimeMs == null || activeOutputWindowMs <= 0L) return false
    val elapsedMs = nowRealtimeMs - lastTerminalOutputRealtimeMs
    return elapsedMs in 0L until activeOutputWindowMs
}

/**
 * Formats wall clock epoch milliseconds into `HH:mm`.
 */
fun formatClockHm(epochMillis: Long, timeZone: TimeZone = TimeZone.getDefault()): String {
    val calendar = Calendar.getInstance(timeZone)
    calendar.timeInMillis = epochMillis
    val hour = calendar.get(Calendar.HOUR_OF_DAY)
    val minute = calendar.get(Calendar.MINUTE)
    return String.format(Locale.US, "%02d:%02d", hour, minute)
}

/**
 * Formats the two-line status summary displayed by the wandering AOD capsule.
 */
fun formatScreensaverStatusLines(
    clockText: String,
    sessionTitle: String?,
    connectionState: ConnectionState?,
    lastTerminalOutputRealtimeMs: Long?,
    nowRealtimeMs: Long,
    activeOutputWindowMs: Long = DEFAULT_ACTIVE_OUTPUT_WINDOW_MS
): ScreensaverStatusLines = buildScreensaverStatusLines(
    input = ScreensaverStatusInput(
        clockText = clockText,
        sessionTitle = sessionTitle,
        connectionState = connectionState,
        lastTerminalOutputRealtimeMs = lastTerminalOutputRealtimeMs,
        nowRealtimeMs = nowRealtimeMs,
        activeOutputWindowMs = activeOutputWindowMs
    ),
    strings = AppStringsZhCn
)

internal fun buildScreensaverStatusLines(input: ScreensaverStatusInput, strings: AppStrings): ScreensaverStatusLines {
    val sessionTitle = input.sessionTitle
    val connectionState = input.connectionState
    if (sessionTitle == null || connectionState == null) {
        return ScreensaverStatusLines(
            primaryLine = "${input.clockText} · ${strings.overlays.screensaverNoSession}",
            secondaryLine = strings.overlays.screensaverNoSessionWake,
            isOutputActive = false
        )
    }

    val safeTitle = sessionTitle.ifBlank { strings.overlays.screensaverDefaultSession }
    val stateLabel = resolveConnectionStateLabel(connectionState, strings)
    val primaryLine = "${input.clockText} · $safeTitle ($stateLabel)"

    val outputActive = isTerminalOutputActive(
        lastTerminalOutputRealtimeMs = input.lastTerminalOutputRealtimeMs,
        nowRealtimeMs = input.nowRealtimeMs,
        activeOutputWindowMs = input.activeOutputWindowMs
    )

    val secondaryLine = when {
        outputActive -> strings.overlays.screensaverOutputActive
        input.lastTerminalOutputRealtimeMs == null -> strings.overlays.screensaverQuiet
        else -> {
            val quietMs = (input.nowRealtimeMs - input.lastTerminalOutputRealtimeMs).coerceAtLeast(0L)
            "${strings.overlays.screensaverQuietDurationPrefix}${formatQuietDuration(quietMs)}" +
                strings.overlays.screensaverWakeSuffix
        }
    }

    return ScreensaverStatusLines(
        primaryLine = primaryLine,
        secondaryLine = secondaryLine,
        isOutputActive = outputActive
    )
}

/**
 * Formats the structured high-visibility HUD card model from [ScreensaverStatusLines].
 */
fun formatScreensaverHudModel(
    clockText: String,
    sessionTitle: String?,
    connectionState: ConnectionState?,
    statusLines: ScreensaverStatusLines,
    strings: AppStrings = AppStringsZhCn
): ScreensaverHudModel {
    val stateLabel = if (connectionState != null) {
        resolveConnectionStateLabel(connectionState, strings)
    } else {
        strings.overlays.screensaverIdleLabel
    }
    val sessionLine = if (sessionTitle == null || connectionState == null) {
        strings.overlays.screensaverNoSession
    } else {
        val safeTitle = sessionTitle.ifBlank { strings.overlays.screensaverDefaultSession }
        "$safeTitle · $stateLabel"
    }
    val activityLine = statusLines.secondaryLine
        .removeSuffix(strings.overlays.screensaverWakeSuffix)
        .trim()
    return ScreensaverHudModel(
        clockText = clockText,
        activeBadgeText = strings.overlays.screensaverActiveBadge,
        sessionLine = sessionLine,
        stateLabel = stateLabel,
        activityLine = activityLine,
        wakeHintText = strings.overlays.screensaverWakeHint,
        isOutputActive = statusLines.isOutputActive,
        connectionState = connectionState
    )
}

internal fun isScreensaverOverlayLoopActive(active: Boolean, lifecycleState: Lifecycle.State): Boolean =
    active && lifecycleState.isAtLeast(Lifecycle.State.STARTED)

internal fun nextScreensaverOrbitStep(currentStep: Int): Int = if (currentStep == Int.MAX_VALUE) 0 else currentStep + 1

internal fun computeScreensaverCardTopLeftDp(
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
    val clampedCardWidth = cardWidthDp.coerceIn(0f, innerWidth)
    val clampedCardHeight = cardHeightDp.coerceIn(0f, innerHeight)
    val left = margin + (innerWidth - clampedCardWidth) * biasFracX
    val top = margin + (innerHeight - clampedCardHeight) * biasFracY
    return left to top
}

internal fun resolveScreensaverHudColors(
    connectionState: ConnectionState?,
    isOutputActive: Boolean
): ScreensaverHudColors = when {
    isOutputActive -> ScreensaverHudColors(
        accentColor = Color(0xFF2EC4D6),
        borderColor = Color(0xFF2EC4D6),
        activityTextColor = Color(0xFF7BE3F0)
    )
    connectionState == ConnectionState.CONNECTED -> ScreensaverHudColors(
        accentColor = Color(0xFF2D9B78),
        borderColor = Color(0xFF2D9B78),
        activityTextColor = Color(0xFF6FE0B8)
    )
    connectionState == ConnectionState.CONNECTING -> ScreensaverHudColors(
        accentColor = Color(0xFFE0A42B),
        borderColor = Color(0xFFD99B26),
        activityTextColor = Color(0xFFF4CA64)
    )
    connectionState == ConnectionState.SANDBOX -> ScreensaverHudColors(
        accentColor = Color(0xFF4CA8CC),
        borderColor = Color(0xFF3E8FAD),
        activityTextColor = Color(0xFF8BD0EA)
    )
    connectionState == ConnectionState.ERROR -> ScreensaverHudColors(
        accentColor = Color(0xFFD96B75),
        borderColor = Color(0xFFD96B75),
        activityTextColor = Color(0xFFF29CA3)
    )
    else -> ScreensaverHudColors(
        accentColor = Color(0xFF6C85A3),
        borderColor = Color(0xFF4B627D),
        activityTextColor = Color(0xFFA2B6CE)
    )
}

private fun applyWindowScreenBrightness(window: Window, brightness: Float) {
    val attrs = window.attributes
    attrs.screenBrightness = brightness
    window.attributes = attrs
}

/**
 * Full-screen true-black (`#000000`) OLED pseudo-screensaver overlay with:
 * 1. Activity Window hardware brightness override (configurable preset defaulting to `0.15f`
 *    while active, strictly restored to [WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE] on
 *    wake or disposal, never touching user brightness while initially inactive).
 * 2. Zero-misclick wake shield (`absorbingWakeGesture`): hides black visuals at `0ms` on the
 *    initial `Down`, while transparently swallowing remaining `Move`/`Up`/`Cancel` events until
 *    every finger lifts so waking never triggers underlying terminal/deck actions.
 * 3. High-visibility burn-in-safe HUD card positioned on a 25s 2D Halton sequence across all
 *    four quadrants, with its 1s clock and 25s orbit ticks gated on [Lifecycle.State.STARTED].
 */
@Composable
fun OledScreensaverOverlay(
    active: Boolean,
    activeSession: ShellSession?,
    lastTerminalOutputRealtimeMs: Long?,
    onWake: () -> Unit,
    modifier: Modifier = Modifier,
    relocateIntervalMs: Long = DEFAULT_SCREENSAVER_RELOCATE_INTERVAL_MS,
    activeOutputWindowMs: Long = DEFAULT_ACTIVE_OUTPUT_WINDOW_MS,
    screensaverWindowBrightness: Float = DEFAULT_SCREENSAVER_WINDOW_BRIGHTNESS
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateAsState()
    val isLoopActive = isScreensaverOverlayLoopActive(
        active = active,
        lifecycleState = lifecycleState
    )
    val targetBrightness = remember(screensaverWindowBrightness) {
        sanitizeScreensaverBrightness(screensaverWindowBrightness)
    }

    val currentActive by rememberUpdatedState(active)
    val currentOnWake by rememberUpdatedState(onWake)
    var absorbingWakeGesture by remember { mutableStateOf(false) }
    val wakeDispatched = remember { mutableStateOf(false) }
    var hasAppliedScreensaverBrightness by remember { mutableStateOf(false) }
    var orbitStep by remember { mutableIntStateOf(0) }

    LaunchedEffect(active) {
        wakeDispatched.value = false
    }

    // Brightness invariant: never override on initial active=false, apply [targetBrightness] when
    // active=true, and strictly restore BRIGHTNESS_OVERRIDE_NONE on active=false AND onDispose.
    DisposableEffect(activity, active) {
        val window = activity?.window
        if (active && window != null) {
            applyWindowScreenBrightness(window, targetBrightness)
            hasAppliedScreensaverBrightness = true
        } else if (!active && hasAppliedScreensaverBrightness && window != null) {
            applyWindowScreenBrightness(window, WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
            hasAppliedScreensaverBrightness = false
        }
        onDispose {
            if (active && window != null) {
                applyWindowScreenBrightness(window, WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
                hasAppliedScreensaverBrightness = false
            }
        }
    }

    LaunchedEffect(activity, active, targetBrightness) {
        val window = activity?.window
        if (active && window != null && hasAppliedScreensaverBrightness) {
            applyWindowScreenBrightness(window, targetBrightness)
        }
    }

    if (active || absorbingWakeGesture) {
        val windowInfo = LocalWindowInfo.current
        LaunchedEffect(windowInfo.isWindowFocused, active) {
            if (!windowInfo.isWindowFocused && !active) {
                absorbingWakeGesture = false
            }
        }
        DisposableEffect(Unit) {
            onDispose {
                absorbingWakeGesture = false
            }
        }

        Box(
            modifier = modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    try {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val isActiveNow = currentActive
                                if (isActiveNow) {
                                    event.changes.forEach { it.consume() }
                                    val hasNewDown = event.changes.any { it.changedToDownIgnoreConsumed() }
                                    if (hasNewDown && !wakeDispatched.value) {
                                        wakeDispatched.value = true
                                        absorbingWakeGesture = true
                                        currentOnWake()
                                    }
                                    if (event.changes.none { it.pressed }) {
                                        absorbingWakeGesture = false
                                        wakeDispatched.value = false
                                    }
                                } else if (absorbingWakeGesture) {
                                    val isFreshOrphanedGesture =
                                        event.changes.isNotEmpty() &&
                                            event.changes.all { it.changedToDownIgnoreConsumed() }
                                    if (isFreshOrphanedGesture) {
                                        absorbingWakeGesture = false
                                    } else {
                                        event.changes.forEach { it.consume() }
                                        if (event.changes.none { it.pressed }) {
                                            absorbingWakeGesture = false
                                        }
                                    }
                                }
                            }
                        }
                    } finally {
                        absorbingWakeGesture = false
                    }
                }
        ) {
            if (active) {
                var nowRealtimeMs by remember(active) { mutableLongStateOf(sampleScreensaverNowRealtimeMs()) }
                var nowWallMs by remember(active) { mutableLongStateOf(System.currentTimeMillis()) }

                val safeRelocateIntervalMs = relocateIntervalMs.coerceAtLeast(1_000L)
                LaunchedEffect(isLoopActive, safeRelocateIntervalMs) {
                    if (!isLoopActive) return@LaunchedEffect
                    while (true) {
                        delay(safeRelocateIntervalMs)
                        orbitStep = nextScreensaverOrbitStep(orbitStep)
                    }
                }
                LaunchedEffect(isLoopActive) {
                    if (!isLoopActive) return@LaunchedEffect
                    while (true) {
                        nowRealtimeMs = sampleScreensaverNowRealtimeMs()
                        nowWallMs = System.currentTimeMillis()
                        delay(1_000L)
                    }
                }
                DisposableEffect(Unit) {
                    onDispose {
                        orbitStep = nextScreensaverOrbitStep(orbitStep)
                    }
                }

                val sessionTitle = if (activeSession != null) {
                    val title by activeSession.titleState.collectAsStateWithLifecycle()
                    title
                } else {
                    null
                }
                val sessionState = if (activeSession != null) {
                    val st by activeSession.state.collectAsStateWithLifecycle()
                    st
                } else {
                    null
                }

                val strings = LocalAppStrings.current
                val clockText = formatClockHm(nowWallMs)
                val statusLines = buildScreensaverStatusLines(
                    input = ScreensaverStatusInput(
                        clockText = clockText,
                        sessionTitle = sessionTitle,
                        connectionState = sessionState,
                        lastTerminalOutputRealtimeMs = lastTerminalOutputRealtimeMs,
                        nowRealtimeMs = nowRealtimeMs,
                        activeOutputWindowMs = activeOutputWindowMs
                    ),
                    strings = strings
                )
                val hudModel = formatScreensaverHudModel(
                    clockText = clockText,
                    sessionTitle = sessionTitle,
                    connectionState = sessionState,
                    statusLines = statusLines,
                    strings = strings
                )
                val colonPulseBright = (nowRealtimeMs / 1_000L) % 2L == 0L
                val (biasFracX, biasFracY) = screensaverPillBiasFraction(orbitStep)
                val pillAlignment = BiasAlignment(
                    horizontalBias = biasFracX * 2f - 1f,
                    verticalBias = biasFracY * 2f - 1f
                )

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                        .safeDrawingPadding()
                        .padding(SCREENSAVER_OVERLAY_EDGE_MARGIN_DP.dp)
                ) {
                    OledScreensaverHudCard(
                        hudModel = hudModel,
                        pulseBright = colonPulseBright,
                        modifier = Modifier.align(pillAlignment)
                    )
                }
            }
        }
    }
}

@Composable
private fun OledScreensaverHudCard(hudModel: ScreensaverHudModel, pulseBright: Boolean, modifier: Modifier = Modifier) {
    val cardShape = RoundedCornerShape(18.dp)
    val colors = resolveScreensaverHudColors(
        connectionState = hudModel.connectionState,
        isOutputActive = hudModel.isOutputActive
    )
    val monoFont = LocalCyberMonoFont.current

    Column(
        modifier = modifier
            .widthIn(min = 248.dp, max = 400.dp)
            .clip(cardShape)
            .background(ScreensaverCardSurface)
            .border(width = 1.25.dp, color = colors.borderColor, shape = cardShape)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OledScreensaverActiveBadgeRow(
            badgeText = hudModel.activeBadgeText,
            colors = colors,
            pulseBright = pulseBright
        )
        OledScreensaverClockDisplay(
            clockText = hudModel.clockText,
            pulseBright = pulseBright
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = hudModel.sessionLine,
                color = ScreensaverHeadlineInk,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = monoFont,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = hudModel.activityLine,
                color = colors.activityTextColor,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.Medium,
                fontFamily = monoFont,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        OledScreensaverWakeHintPill(
            wakeHintText = hudModel.wakeHintText,
            colors = colors
        )
    }
}

@Composable
private fun OledScreensaverActiveBadgeRow(badgeText: String, colors: ScreensaverHudColors, pulseBright: Boolean) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(colors.accentColor.copy(alpha = 0.16f))
            .border(
                width = 0.75.dp,
                color = colors.borderColor.copy(alpha = 0.78f),
                shape = RoundedCornerShape(999.dp)
            )
            .padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(colors.accentColor.copy(alpha = if (pulseBright) 1f else 0.42f))
        )
        Text(
            text = badgeText,
            color = ScreensaverClockInk,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun OledScreensaverClockDisplay(clockText: String, pulseBright: Boolean) {
    val monoFont = LocalCyberMonoFont.current
    val colonIdx = clockText.indexOf(':')
    if (colonIdx > 0 && colonIdx < clockText.lastIndex) {
        val hourPart = clockText.substring(0, colonIdx)
        val minutePart = clockText.substring(colonIdx + 1)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = hourPart,
                color = ScreensaverClockInk,
                fontSize = 30.sp,
                lineHeight = 34.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = monoFont
            )
            Text(
                text = ":",
                color = ScreensaverClockInk.copy(alpha = if (pulseBright) 1f else 0.38f),
                fontSize = 30.sp,
                lineHeight = 34.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = monoFont
            )
            Text(
                text = minutePart,
                color = ScreensaverClockInk,
                fontSize = 30.sp,
                lineHeight = 34.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = monoFont
            )
        }
    } else {
        Text(
            text = clockText,
            color = ScreensaverClockInk,
            fontSize = 30.sp,
            lineHeight = 34.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = monoFont,
            maxLines = 1
        )
    }
}

@Composable
private fun OledScreensaverWakeHintPill(wakeHintText: String, colors: ScreensaverHudColors) {
    val hintShape = RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier
            .clip(hintShape)
            .background(ScreensaverWakePillSurface)
            .border(width = 1.dp, color = colors.borderColor.copy(alpha = 0.60f), shape = hintShape)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "◎",
            color = colors.accentColor,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current
        )
        Text(
            text = wakeHintText,
            color = ScreensaverClockInk,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
