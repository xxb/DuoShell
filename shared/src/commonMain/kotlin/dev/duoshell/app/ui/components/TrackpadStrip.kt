/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.components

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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.duoshell.app.feedback.DeckKeyFeedbackPort
import dev.duoshell.app.feedback.LocalDeckKeyFeedbackPort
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
import dev.duoshell.terminal.TerminalPointerDragMode

private data class TrackpadButtonPalette(
    val classicBg: Color,
    val classicBorder: Color,
    val glassBg: Color,
    val topRim: Color,
    val bottomRim: Color,
    val textColor: Color
)

/**
 * Unified laptop-style Cyberdeck Trackpad Strip shared across Android and iOS:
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
    feedbackController: DeckKeyFeedbackPort? = LocalDeckKeyFeedbackPort.current,
    modifier: Modifier = Modifier
) {
    val pointerBindings = LocalTrackpadPointerBindings.current
    val platformHaptic = LocalHapticFeedback.current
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

    val env = remember(platformHaptic) {
        TrackpadGestureDispatchEnv(
            densityProvider = { currentDensity },
            feedback = TrackpadFeedbackEnv(
                platformHaptic = platformHaptic,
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
                modifier = Modifier.weight(1f).fillMaxWidth()
            )
            if (clickBarHeightDp > 0f && localBindings != null) {
                TrackpadSlimClickBar(
                    dragLockActive = dragLockActive,
                    bindings = localBindings,
                    barHeight = clickBarHeightDp.dp,
                    onTickHaptic = { triggerTrackpadHaptic(env.feedback) }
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
    val highlighted = activeTouches.isNotEmpty() || isSelecting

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
        TrackpadSurfaceCanvas(visualTheme = visualTheme, activeTouches = activeTouches)
        TrackpadSurfaceHeaderRow(visualTheme = visualTheme, isSelecting = isSelecting)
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
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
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
        modifier = Modifier.fillMaxWidth().height(barHeight),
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
