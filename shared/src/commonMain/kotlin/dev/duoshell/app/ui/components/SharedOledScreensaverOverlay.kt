/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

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
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import kotlinx.coroutines.delay

private val ScreensaverClockInk = Color(0xFFE6EAF0)
private val ScreensaverHeadlineInk = Color(0xFFD8E6F5)
private val ScreensaverCardSurface = Color(0xFF0B1018)
private val ScreensaverWakePillSurface = Color(0xFF121B28)

@androidx.compose.runtime.Immutable
data class ScreensaverDisplayState(
    val active: Boolean,
    val isUiStarted: Boolean
)

/**
 * Full-screen true-black (`#000000`) OLED pseudo-screensaver overlay shared across Android and iOS.
 */
@Composable
fun SharedOledScreensaverOverlay(
    displayState: ScreensaverDisplayState,
    session: ScreensaverSessionSnapshot,
    onWake: () -> Unit,
    modifier: Modifier = Modifier,
    config: ScreensaverOverlayConfig = ScreensaverOverlayConfig()
) {
    val active = displayState.active
    val isUiStarted = displayState.isUiStarted
    val isLoopActive = isScreensaverOverlayLoopActive(active = active, isUiStarted = isUiStarted)
    val targetBrightness = remember(config.screensaverWindowBrightness) {
        sanitizeScreensaverBrightness(config.screensaverWindowBrightness)
    }
    val currentActive by rememberUpdatedState(active)
    val currentOnWake by rememberUpdatedState(onWake)
    var absorbingWakeGesture by remember { mutableStateOf(false) }
    val wakeDispatched = remember { mutableStateOf(false) }
    var orbitStep by remember { mutableIntStateOf(0) }

    LaunchedEffect(active) { wakeDispatched.value = false }
    OledScreensaverBrightnessEffect(active = active, isForeground = isUiStarted, targetBrightness = targetBrightness)

    if (!active && !absorbingWakeGesture) return

    val windowInfo = LocalWindowInfo.current
    LaunchedEffect(windowInfo.isWindowFocused, active) {
        if (!windowInfo.isWindowFocused && !active) absorbingWakeGesture = false
    }
    DisposableEffect(Unit) {
        onDispose { absorbingWakeGesture = false }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .screensaverWakeShield(
                isActiveNow = { currentActive },
                isAbsorbing = { absorbingWakeGesture },
                setAbsorbing = { absorbingWakeGesture = it },
                wakeDispatched = wakeDispatched,
                onWake = { currentOnWake() }
            )
    ) {
        if (active) {
            ScreensaverActiveContent(
                isLoopActive = isLoopActive,
                session = session,
                config = config,
                orbitStep = orbitStep,
                onAdvanceOrbitStep = { orbitStep = nextScreensaverOrbitStep(orbitStep) }
            )
        }
    }
}

private fun Modifier.screensaverWakeShield(
    isActiveNow: () -> Boolean,
    isAbsorbing: () -> Boolean,
    setAbsorbing: (Boolean) -> Unit,
    wakeDispatched: androidx.compose.runtime.MutableState<Boolean>,
    onWake: () -> Unit
): Modifier = pointerInput(Unit) {
    try {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (isActiveNow()) {
                    event.changes.forEach { it.consume() }
                    if (event.changes.any { it.changedToDownIgnoreConsumed() } && !wakeDispatched.value) {
                        wakeDispatched.value = true
                        setAbsorbing(true)
                        onWake()
                    }
                    if (event.changes.none { it.pressed }) {
                        setAbsorbing(false)
                        wakeDispatched.value = false
                    }
                } else if (isAbsorbing()) {
                    val freshOrphaned = event.changes.isNotEmpty() &&
                        event.changes.all { it.changedToDownIgnoreConsumed() }
                    if (freshOrphaned) {
                        setAbsorbing(false)
                    } else {
                        event.changes.forEach { it.consume() }
                        if (event.changes.none { it.pressed }) setAbsorbing(false)
                    }
                }
            }
        }
    } finally {
        setAbsorbing(false)
    }
}

@Composable
private fun ScreensaverActiveContent(
    isLoopActive: Boolean,
    session: ScreensaverSessionSnapshot,
    config: ScreensaverOverlayConfig,
    orbitStep: Int,
    onAdvanceOrbitStep: () -> Unit
) {
    var nowRealtimeMs by remember { mutableLongStateOf(sampleScreensaverNowRealtimeMs()) }
    var clockText by remember { mutableStateOf(formatCurrentLocalClockHm()) }
    val safeRelocateIntervalMs = config.relocateIntervalMs.coerceAtLeast(1_000L)

    LaunchedEffect(isLoopActive, safeRelocateIntervalMs) {
        if (!isLoopActive) return@LaunchedEffect
        while (true) {
            delay(safeRelocateIntervalMs)
            onAdvanceOrbitStep()
        }
    }
    LaunchedEffect(isLoopActive) {
        if (!isLoopActive) return@LaunchedEffect
        while (true) {
            nowRealtimeMs = sampleScreensaverNowRealtimeMs()
            clockText = formatCurrentLocalClockHm()
            delay(1_000L)
        }
    }
    DisposableEffect(Unit) { onDispose(onAdvanceOrbitStep) }

    val strings = LocalAppStrings.current
    val statusLines = buildScreensaverStatusLines(
        input = ScreensaverStatusInput(
            clockText = clockText,
            sessionTitle = session.sessionTitle,
            connectionState = session.connectionState,
            lastTerminalOutputRealtimeMs = session.lastTerminalOutputRealtimeMs,
            nowRealtimeMs = nowRealtimeMs,
            activeOutputWindowMs = config.activeOutputWindowMs
        ),
        strings = strings
    )
    val hudModel = formatScreensaverHudModel(
        clockText = clockText,
        sessionTitle = session.sessionTitle,
        connectionState = session.connectionState,
        statusLines = statusLines,
        strings = strings
    )
    val colonPulseBright = (nowRealtimeMs / 1_000L) % 2L == 0L
    val (biasFracX, biasFracY) = screensaverPillBiasFraction(orbitStep)
    val pillAlignment = BiasAlignment(biasFracX * 2f - 1f, biasFracY * 2f - 1f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .safeDrawingPadding()
            .padding(SCREENSAVER_OVERLAY_EDGE_MARGIN_DP.dp)
    ) {
        OledScreensaverHudCard(hudModel = hudModel, pulseBright = colonPulseBright, Modifier.align(pillAlignment))
    }
}

@Composable
private fun OledScreensaverHudCard(hudModel: ScreensaverHudModel, pulseBright: Boolean, modifier: Modifier = Modifier) {
    val cardShape = RoundedCornerShape(18.dp)
    val colors = resolveScreensaverHudColors(hudModel.connectionState, hudModel.isOutputActive)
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
        OledScreensaverActiveBadgeRow(hudModel.activeBadgeText, colors, pulseBright)
        OledScreensaverClockDisplay(hudModel.clockText, pulseBright)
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
        OledScreensaverWakeHintPill(hudModel.wakeHintText, colors)
    }
}

@Composable
private fun OledScreensaverActiveBadgeRow(badgeText: String, colors: ScreensaverHudColors, pulseBright: Boolean) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(colors.accentColor.copy(alpha = 0.16f))
            .border(0.75.dp, colors.borderColor.copy(alpha = 0.78f), RoundedCornerShape(999.dp))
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
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = clockText.substring(0, colonIdx),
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
                text = clockText.substring(colonIdx + 1),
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
            .border(1.dp, colors.borderColor.copy(alpha = 0.60f), hintShape)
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
