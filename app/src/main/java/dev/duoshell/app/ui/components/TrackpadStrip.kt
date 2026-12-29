/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.duoshell.app.feedback.KeyFeedbackController
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.ParchmentColors
import dev.duoshell.app.ui.theme.isEink
import dev.duoshell.app.ui.theme.isParchment
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import dev.duoshell.terminal.TerminalPointerController
import dev.duoshell.terminal.TerminalPointerDragMode
import kotlin.math.abs

@Stable
internal data class TrackpadPointerBindings(
    val pointerController: TerminalPointerController,
    val onMovePointer: (dxDp: Float, dyDp: Float) -> Unit,
    val onPrimaryClick: () -> Unit,
    val onSecondaryClick: () -> Unit,
    val onBeginDrag: (lock: Boolean) -> Unit,
    val onEndDrag: (cancel: Boolean, requireMovementForLocalCopy: Boolean) -> Unit,
    val onTwoFingerVerticalScroll: (scrollUp: Boolean, fastPage: Boolean) -> Unit
)

internal val LocalTrackpadPointerBindings = compositionLocalOf<TrackpadPointerBindings?> { null }

internal const val TRACKPAD_CLICK_BAR_MIN_HEIGHT_DP = 76f
private const val TRACKPAD_CLICK_BAR_HEIGHT_RATIO = 0.22f
private const val TRACKPAD_CLICK_BAR_MIN_BUTTON_DP = 34f
private const val TRACKPAD_CLICK_BAR_MAX_BUTTON_DP = 56f

internal fun resolveTrackpadClickBarHeightDp(containerHeightDp: Float): Float {
    if (!containerHeightDp.isFinite() || containerHeightDp < TRACKPAD_CLICK_BAR_MIN_HEIGHT_DP) return 0f
    return (containerHeightDp * TRACKPAD_CLICK_BAR_HEIGHT_RATIO)
        .coerceIn(TRACKPAD_CLICK_BAR_MIN_BUTTON_DP, TRACKPAD_CLICK_BAR_MAX_BUTTON_DP)
}

private class TrackpadFeedbackEnv(
    val view: View,
    val hapticEnabledProvider: () -> Boolean,
    val hapticStrengthProvider: () -> Int,
    val feedbackProvider: () -> KeyFeedbackController?
)

private class TrackpadCallbackEnv(
    val pointerBindingsProvider: () -> TrackpadPointerBindings?,
    val legacyVerticalProvider: () -> (Boolean, Boolean) -> Unit,
    val horizontalProvider: () -> (Boolean) -> Unit
)

private class TrackpadGestureDispatchEnv(
    val densityProvider: () -> Float,
    val feedback: TrackpadFeedbackEnv,
    val callbacks: TrackpadCallbackEnv,
    val onTouchesChanged: (List<Offset>) -> Unit
)

private data class TrackpadButtonPalette(
    val classicBg: Color,
    val classicBorder: Color,
    val glassBg: Color,
    val topRim: Color,
    val bottomRim: Color,
    val textColor: Color
)

/**
 * Unified laptop-style Cyberdeck Trackpad Strip:
 * - 1-finger glide moves the terminal virtual pointer continuously
 * - 1-finger tap clicks; 1-finger double-tap & drag (or hold) drag-selects
 * - 2-finger vertical/horizontal glide scrolls smoothly; 2-finger tap emits secondary click
 * - Slim bottom click bar provides Left / Hold-to-Drag and multi-stroke Select Lock
 */
@Suppress("LongParameterList")
@Composable
fun TrackpadStrip(
    hapticEnabled: Boolean,
    onVerticalScrollStep: (scrollUp: Boolean, fastPage: Boolean) -> Unit,
    onHorizontalStep: (moveRight: Boolean) -> Unit,
    hapticStrength: Int = AppSettings.DEFAULT_HAPTIC_STRENGTH,
    feedbackController: KeyFeedbackController? = null,
    modifier: Modifier = Modifier
) {
    val pointerBindings = LocalTrackpadPointerBindings.current
    val view = LocalView.current
    val density = LocalDensity.current.density
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current

    val currentHaptic by rememberUpdatedState(hapticEnabled)
    val currentStrength by rememberUpdatedState(hapticStrength)
    val currentFeedback by rememberUpdatedState(feedbackController)
    val currentBindings by rememberUpdatedState(pointerBindings)
    val currentVertical by rememberUpdatedState(onVerticalScrollStep)
    val currentHorizontal by rememberUpdatedState(onHorizontalStep)
    val currentDensity by rememberUpdatedState(density)

    var activeTouches by remember { mutableStateOf<List<Offset>>(emptyList()) }
    val engine = remember { LaptopTrackpadGestureEngine() }

    val pointerController = pointerBindings?.pointerController
    DisposableEffect(pointerController) {
        onDispose {
            if (pointerController != null && pointerController.dragMode != TerminalPointerDragMode.NONE) {
                currentBindings?.onEndDrag(true, true)
            }
        }
    }

    val env = remember(view) {
        TrackpadGestureDispatchEnv(
            densityProvider = { currentDensity },
            feedback = TrackpadFeedbackEnv(
                view = view,
                hapticEnabledProvider = { currentHaptic },
                hapticStrengthProvider = { currentStrength },
                feedbackProvider = { currentFeedback }
            ),
            callbacks = TrackpadCallbackEnv(
                pointerBindingsProvider = { currentBindings },
                legacyVerticalProvider = { currentVertical },
                horizontalProvider = { currentHorizontal }
            ),
            onTouchesChanged = { activeTouches = it }
        )
    }

    val dragMode = pointerBindings?.pointerController?.dragMode ?: TerminalPointerDragMode.NONE
    val dragLockActive = pointerBindings?.pointerController?.dragLockActive == true
    val isSelecting = dragMode != TerminalPointerDragMode.NONE || dragLockActive

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val localBindings = pointerBindings
        val clickBarHeightDp = resolveTrackpadClickBarHeightDp(maxHeight.value)
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            TrackpadTouchSurface(
                visualTheme = visualTheme,
                intensity = intensity,
                activeTouches = activeTouches,
                isSelecting = isSelecting,
                engine = engine,
                env = env,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            )
            if (clickBarHeightDp > 0f && localBindings != null) {
                TrackpadSlimClickBar(
                    dragLockActive = dragLockActive,
                    bindings = localBindings,
                    barHeight = clickBarHeightDp.dp,
                    onTickHaptic = {
                        triggerTrackpadHaptic(
                            view = view,
                            feedbackController = currentFeedback,
                            hapticEnabled = currentHaptic,
                            hapticStrength = currentStrength
                        )
                    }
                )
            }
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun TrackpadTouchSurface(
    visualTheme: DeckVisualTheme,
    intensity: Float,
    activeTouches: List<Offset>,
    isSelecting: Boolean,
    engine: LaptopTrackpadGestureEngine,
    env: TrackpadGestureDispatchEnv,
    modifier: Modifier = Modifier
) {
    val isGlass = visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS
    val tokens = themeSurfaceTokens(visualTheme)
    val corner = if (isGlass) 10.dp else 8.dp
    val touched = activeTouches.isNotEmpty()
    val highlighted = touched || isSelecting

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(corner))
            .liquidGlassPanel(
                visualTheme = visualTheme,
                intensity = intensity,
                cornerRadius = corner,
                classicFill = tokens.cardBg,
                classicBorder = if (highlighted) tokens.primaryAccent else tokens.border,
                glassFill = if (highlighted) {
                    NeonGlassColors.GlassUtilityPressed.copy(alpha = 0.56f)
                } else {
                    NeonGlassColors.GlassUtilityBase.copy(alpha = 0.46f)
                },
                topLeftRim = if (highlighted) {
                    Color(0xFFE4FDFF).copy(alpha = 0.96f)
                } else {
                    Color(0xFF66F2FF).copy(alpha = (0.48f + 0.34f * intensity).coerceIn(0f, 0.88f))
                },
                bottomRightRim = if (highlighted) {
                    NeonGlassColors.NeonPink.copy(alpha = 0.90f)
                } else {
                    NeonGlassColors.NeonCyan.copy(alpha = (0.40f + 0.34f * intensity).coerceIn(0f, 0.82f))
                },
                topSheenAlpha = if (highlighted) 0.20f else 0.11f,
                strokeWidthDp = if (isSelecting && visualTheme.isEink) 2.dp else 1.25.dp
            )
            .pointerInput(engine) {
                runTrackpadSurfaceGestures(engine, env)
            }
    ) {
        TrackpadSurfaceCanvas(
            visualTheme = visualTheme,
            activeTouches = activeTouches
        )
        TrackpadSurfaceHeaderRow(
            visualTheme = visualTheme,
            isSelecting = isSelecting
        )
    }
}

@Composable
private fun TrackpadSurfaceCanvas(visualTheme: DeckVisualTheme, activeTouches: List<Offset>) {
    val isGlass = visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS
    Canvas(modifier = Modifier.fillMaxSize()) {
        val cols = 8
        val spacingX = size.width / (cols + 1)
        val tickColor = when {
            isGlass -> NeonGlassColors.NeonCyanSoft.copy(alpha = 0.16f)
            visualTheme.isEink -> EinkMonochromeColors.SubInk
            visualTheme.isParchment -> ParchmentColors.Border.copy(alpha = 0.72f)
            else -> CyberColors.KeyBorder.copy(alpha = 0.45f)
        }
        for (i in 1..cols) {
            val x = spacingX * i
            drawLine(
                color = tickColor,
                start = Offset(x, size.height * 0.24f),
                end = Offset(x, size.height * 0.76f),
                strokeWidth = 1.1f
            )
        }
        for (pos in activeTouches) {
            val center = Offset(pos.x.coerceIn(0f, size.width), pos.y.coerceIn(0f, size.height))
            if (isGlass) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.42f),
                            NeonGlassColors.NeonCyan.copy(alpha = 0.34f),
                            NeonGlassColors.NeonPink.copy(alpha = 0.16f),
                            Color.Transparent
                        ),
                        center = center,
                        radius = 34f
                    ),
                    radius = 34f,
                    center = center
                )
            } else {
                val touchGlow = when {
                    visualTheme.isEink -> EinkMonochromeColors.KeyEnter
                    visualTheme.isParchment -> ParchmentColors.ActiveAccent.copy(alpha = 0.24f)
                    else -> CyberColors.CyberCyan.copy(alpha = 0.28f)
                }
                drawCircle(color = touchGlow, radius = 22f, center = center)
            }
        }
    }
}

@Composable
private fun TrackpadSurfaceHeaderRow(visualTheme: DeckVisualTheme, isSelecting: Boolean) {
    val strings = LocalAppStrings.current
    val density = LocalDensity.current
    val tokens = themeSurfaceTokens(visualTheme)
    val labelColor = when {
        visualTheme.isEink -> EinkMonochromeColors.PureBlack
        visualTheme.isParchment -> ParchmentColors.TextSecondary
        else -> tokens.textMuted
    }
    val hintColor = if (isSelecting && !visualTheme.isEink) tokens.primaryAccent else labelColor
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = strings.deck.trackpadTitle,
            color = labelColor,
            fontSize = with(density) { 10.dp.toSp() },
            lineHeight = with(density) { 12.dp.toSp() },
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            softWrap = false
        )
        Text(
            text = if (isSelecting) strings.deck.trackpadSelectingHint else strings.deck.trackpadHint,
            color = hintColor,
            fontSize = with(density) { 9.5.dp.toSp() },
            lineHeight = with(density) { 11.5.dp.toSp() },
            fontWeight = if (isSelecting) FontWeight.SemiBold else FontWeight.Normal,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TrackpadSlimClickBar(
    dragLockActive: Boolean,
    bindings: TrackpadPointerBindings,
    barHeight: Dp,
    onTickHaptic: () -> Unit
) {
    val strings = LocalAppStrings.current
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val currentBindings by rememberUpdatedState(bindings)
    val currentOnTickHaptic by rememberUpdatedState(onTickHaptic)
    var leftButtonHeld by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(barHeight),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        TrackpadClickBarButton(
            label = strings.deck.trackpadLeftClickButton,
            active = leftButtonHeld,
            barHeight = barHeight,
            visualTheme = visualTheme,
            intensity = intensity,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        leftButtonHeld = true
                        currentOnTickHaptic()
                        currentBindings.onBeginDrag(false)
                        var completedNormally = false
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val stillPressed = event.changes.any { it.pressed }
                                event.changes.forEach { it.consume() }
                                if (!stillPressed) {
                                    completedNormally = true
                                    break
                                }
                            }
                        } finally {
                            leftButtonHeld = false
                            currentBindings.onEndDrag(!completedNormally, true)
                        }
                    }
                }
        )

        TrackpadClickBarButton(
            label = if (dragLockActive) strings.deck.trackpadSelectFinishButton else strings.deck.trackpadSelectLockButton,
            active = dragLockActive,
            barHeight = barHeight,
            visualTheme = visualTheme,
            intensity = intensity,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    currentOnTickHaptic()
                    if (currentBindings.pointerController.dragLockActive) {
                        currentBindings.onEndDrag(false, false)
                    } else {
                        currentBindings.onBeginDrag(true)
                    }
                }
        )
    }
}

private fun resolveTrackpadButtonPalette(
    active: Boolean,
    visualTheme: DeckVisualTheme,
    intensity: Float
): TrackpadButtonPalette {
    val isGlass = visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS
    val (classicBg, classicBorder, textColor) = resolveTrackpadClassicColors(active, isGlass, visualTheme)
    val (glassBg, topRim, bottomRim) = resolveTrackpadGlassRims(active, intensity)
    return TrackpadButtonPalette(classicBg, classicBorder, glassBg, topRim, bottomRim, textColor)
}

private fun resolveTrackpadClassicColors(
    active: Boolean,
    isGlass: Boolean,
    visualTheme: DeckVisualTheme
): Triple<Color, Color, Color> {
    if (visualTheme.isEink) {
        return if (active) {
            Triple(
                EinkMonochromeColors.PureBlack,
                EinkMonochromeColors.PureBlack,
                EinkMonochromeColors.PureWhite
            )
        } else {
            Triple(
                EinkMonochromeColors.PureWhite,
                EinkMonochromeColors.PureBlack,
                EinkMonochromeColors.PureBlack
            )
        }
    }
    val tokens = themeSurfaceTokens(visualTheme)
    val bg = if (active) tokens.selectedBg else tokens.keyFn
    val border = if (active) tokens.selectedBg else tokens.border
    val text = when {
        isGlass && active -> NeonGlassColors.ActiveCyanInk
        active -> tokens.selectedText
        else -> tokens.textSecondary
    }
    return Triple(bg, border, text)
}

private fun resolveTrackpadGlassRims(active: Boolean, intensity: Float): Triple<Color, Color, Color> {
    if (active) {
        return Triple(
            NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.90f),
            Color(0xFFE8FDFF),
            NeonGlassColors.NeonPink.copy(alpha = 0.84f)
        )
    }
    val clamped = intensity.coerceIn(0f, 1f)
    return Triple(
        NeonGlassColors.GlassUtilityBase.copy(alpha = 0.50f),
        Color(0xFF66F2FF).copy(alpha = (0.42f + 0.30f * clamped).coerceIn(0f, 0.80f)),
        NeonGlassColors.NeonCyan.copy(alpha = (0.34f + 0.30f * clamped).coerceIn(0f, 0.74f))
    )
}

@Suppress("LongParameterList")
@Composable
private fun TrackpadClickBarButton(
    label: String,
    active: Boolean,
    barHeight: Dp,
    visualTheme: DeckVisualTheme,
    intensity: Float,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val palette = resolveTrackpadButtonPalette(active, visualTheme, intensity)
    val fontSizeDp = (barHeight.value * 0.27f).coerceIn(10.5f, 14f).dp
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .liquidGlassPanel(
                visualTheme = visualTheme,
                intensity = intensity,
                cornerRadius = 9.dp,
                classicFill = palette.classicBg,
                classicBorder = palette.classicBorder,
                glassFill = palette.glassBg,
                topLeftRim = palette.topRim,
                bottomRightRim = palette.bottomRim,
                topSheenAlpha = if (active) 0.22f else 0.10f,
                strokeWidthDp = if (visualTheme.isEink && active) 2.dp else 1.dp
            )
            .padding(horizontal = 8.dp)
    ) {
        Text(
            text = label,
            color = palette.textColor,
            fontSize = with(density) { fontSizeDp.toSp() },
            lineHeight = with(density) { (fontSizeDp + 2.dp).toSp() },
            fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private suspend fun PointerInputScope.runTrackpadSurfaceGestures(
    engine: LaptopTrackpadGestureEngine,
    env: TrackpadGestureDispatchEnv
) {
    val bindings = env.callbacks.pointerBindingsProvider()
    if (bindings == null) {
        runLegacyTrackpadScrollGesture(env)
        return
    }
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        down.consume()
        val safeDensity = env.densityProvider().coerceAtLeast(0.5f)
        env.onTouchesChanged(listOf(down.position))

        val downSample =
            TrackpadPointerSample(down.id.value, down.position.x / safeDensity, down.position.y / safeDensity)
        val dragLocked = env.callbacks.pointerBindingsProvider()?.pointerController?.dragLockActive == true
        val startActions = engine.startGesture(listOf(downSample), down.uptimeMillis, dragLocked)
        dispatchTrackpadActions(startActions, env)

        val potentialHoldStartMs = if (engine.isWaitingForHoldDrag) SystemClock.uptimeMillis() else 0L
        try {
            processTrackpadSurfaceLoop(engine, env, potentialHoldStartMs)
        } finally {
            env.onTouchesChanged(emptyList())
            if (engine.phase != TrackpadGesturePhase.IDLE) {
                dispatchTrackpadActions(engine.cancelGesture(), env)
            }
        }
    }
}

private suspend fun AwaitPointerEventScope.processTrackpadSurfaceLoop(
    engine: LaptopTrackpadGestureEngine,
    env: TrackpadGestureDispatchEnv,
    initialHoldStartMs: Long
) {
    var potentialHoldStartMs = initialHoldStartMs
    while (true) {
        val event = if (engine.isWaitingForHoldDrag) {
            val remaining = (
                LaptopTrackpadGestureEngine.TAP_DRAG_HOLD_MS -
                    (SystemClock.uptimeMillis() - potentialHoldStartMs)
                ).coerceAtLeast(1L)
            val timedEvent = withTimeoutOrNull(remaining) { awaitPointerEvent() }
            if (timedEvent == null) {
                dispatchTrackpadActions(engine.onHoldTimeout(), env)
                continue
            }
            timedEvent
        } else {
            awaitPointerEvent()
        }

        val pressed = event.changes.filter { it.pressed }
        event.changes.forEach { it.consume() }
        env.onTouchesChanged(pressed.map { it.position })

        val safeDensity = env.densityProvider().coerceAtLeast(0.5f)
        val samples = pressed.map {
            TrackpadPointerSample(it.id.value, it.position.x / safeDensity, it.position.y / safeDensity)
        }
        val eventTimeMs = event.changes.maxOfOrNull { it.uptimeMillis } ?: SystemClock.uptimeMillis()
        val dragLocked = env.callbacks.pointerBindingsProvider()?.pointerController?.dragLockActive == true
        val wasWaiting = engine.isWaitingForHoldDrag
        val actions = engine.updatePointers(samples, eventTimeMs, dragLocked)
        if (!wasWaiting && engine.isWaitingForHoldDrag) {
            potentialHoldStartMs = SystemClock.uptimeMillis()
        }
        dispatchTrackpadActions(actions, env)
        if (pressed.isEmpty()) break
    }
}

private fun dispatchTrackpadActions(actions: List<TrackpadGestureAction>, env: TrackpadGestureDispatchEnv) {
    if (actions.isEmpty()) return
    val bindings = env.callbacks.pointerBindingsProvider()
    val hapticEnabled = env.feedback.hapticEnabledProvider()
    val hapticStrength = env.feedback.hapticStrengthProvider()
    val feedback = env.feedback.feedbackProvider()

    for (action in actions) {
        when (action) {
            is TrackpadGestureAction.MovePointer -> bindings?.onMovePointer?.invoke(action.dxDp, action.dyDp)
            TrackpadGestureAction.PrimaryClick -> {
                triggerTrackpadHaptic(env.feedback.view, feedback, hapticEnabled, hapticStrength)
                bindings?.onPrimaryClick?.invoke()
            }
            TrackpadGestureAction.SecondaryClick -> {
                triggerTrackpadHaptic(env.feedback.view, feedback, hapticEnabled, hapticStrength)
                bindings?.onSecondaryClick?.invoke()
            }
            TrackpadGestureAction.BeginDrag -> {
                triggerTrackpadHaptic(env.feedback.view, feedback, hapticEnabled, hapticStrength)
                bindings?.onBeginDrag?.invoke(false)
            }
            is TrackpadGestureAction.EndDrag -> bindings?.onEndDrag?.invoke(action.cancel, false)
            is TrackpadGestureAction.VerticalScroll -> {
                triggerTrackpadHaptic(env.feedback.view, feedback, hapticEnabled, hapticStrength)
                if (bindings != null) {
                    bindings.onTwoFingerVerticalScroll(action.scrollUp, action.fastPage)
                } else {
                    env.callbacks.legacyVerticalProvider().invoke(action.scrollUp, action.fastPage)
                }
            }
            is TrackpadGestureAction.HorizontalStep -> {
                triggerTrackpadHaptic(env.feedback.view, feedback, hapticEnabled, hapticStrength)
                env.callbacks.horizontalProvider().invoke(action.moveRight)
            }
        }
    }
}

private suspend fun PointerInputScope.runLegacyTrackpadScrollGesture(env: TrackpadGestureDispatchEnv) {
    val safeDensity = env.densityProvider().coerceAtLeast(0.5f)
    val vStepPx = 26f * safeDensity
    val hStepPx = 22f * safeDensity
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        down.consume()
        env.onTouchesChanged(listOf(down.position))
        var prev = down.position
        var carryY = 0f
        var carryX = 0f
        try {
            do {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.pressed }
                if (change != null) {
                    change.consume()
                    val delta = change.position - prev
                    prev = change.position
                    env.onTouchesChanged(listOf(change.position))
                    if (abs(delta.y) >= abs(delta.x)) {
                        carryY += delta.y
                        val steps = (carryY / vStepPx).toInt()
                        if (steps != 0) {
                            carryY -= steps * vStepPx
                            triggerTrackpadHaptic(
                                env.feedback.view,
                                env.feedback.feedbackProvider(),
                                env.feedback.hapticEnabledProvider(),
                                env.feedback.hapticStrengthProvider()
                            )
                            env.callbacks.legacyVerticalProvider().invoke(steps > 0, abs(delta.y) > vStepPx * 2.8f)
                        }
                    } else {
                        carryX += delta.x
                        val steps = (carryX / hStepPx).toInt()
                        if (steps != 0) {
                            carryX -= steps * hStepPx
                            triggerTrackpadHaptic(
                                env.feedback.view,
                                env.feedback.feedbackProvider(),
                                env.feedback.hapticEnabledProvider(),
                                env.feedback.hapticStrengthProvider()
                            )
                            env.callbacks.horizontalProvider().invoke(steps > 0)
                        }
                    }
                }
            } while (event.changes.any { it.pressed })
        } finally {
            env.onTouchesChanged(emptyList())
        }
    }
}

private fun triggerTrackpadHaptic(
    view: View,
    feedbackController: KeyFeedbackController?,
    hapticEnabled: Boolean,
    hapticStrength: Int
) {
    if (feedbackController != null) {
        feedbackController.onTrackpadTick(hapticEnabled, hapticStrength)
    } else if (hapticEnabled) {
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }
}
