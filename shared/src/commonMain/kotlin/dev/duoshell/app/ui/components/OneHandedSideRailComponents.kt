/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.feedback.LocalKeyMotionSuppressed
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.ParchmentColors
import dev.duoshell.app.ui.theme.isEink
import dev.duoshell.app.ui.theme.isPaperLike
import kotlin.math.roundToInt

private const val SIDE_RAIL_AFTERGLOW_MS = 115

internal data class SideRailTypographySizes(
    val fixedFontSize: TextUnit,
    val collapseFontSize: TextUnit,
    val symbolFontSize: TextUnit
)

internal data class SideRailCallbacks(
    val onTapSpec: (KeySpec) -> Unit,
    val onArmFeedback: (KeySpec) -> Unit,
    val onCollapse: () -> Unit
)

internal data class SideRailKeyHandlers(
    val ctrlCArmed: Boolean,
    val onTapKey: (KeySpec) -> Unit,
    val onLongPressKey: (KeySpec) -> Unit,
    val onCollapse: () -> Unit
)

internal data class SideRailButtonConfig(
    val fontSize: TextUnit,
    val isArmed: Boolean = false,
    val onClick: () -> Unit,
    val onLongClick: (() -> Unit)? = null
)

internal data class SideRailScrollBodyConfig(
    val dockOnRightEdge: Boolean,
    val keyGap: Dp,
    val typography: SideRailTypographySizes,
    val topKeys: List<KeySpec>,
    val symbolKeys: List<KeySpec>,
    val primaryCount: Int,
    val bottomUtilityKey: KeySpec,
    val collapseSpec: KeySpec
)

@Composable
internal fun SideRailActionButtonItem(
    spec: KeySpec,
    modifiers: ModifierIndicatorState,
    fontSize: TextUnit,
    handlers: SideRailKeyHandlers
) {
    val isCtrlC = spec.action == "CTRL_CHAR:c"
    SideRailSpecKeyButton(
        spec = spec,
        modifiers = modifiers,
        config = SideRailButtonConfig(
            fontSize = fontSize,
            isArmed = isCtrlC && handlers.ctrlCArmed,
            onClick = { handlers.onTapKey(spec) },
            onLongClick = if (isCtrlC) {
                { handlers.onLongPressKey(spec) }
            } else {
                null
            }
        )
    )
}

@Composable
internal fun SideRailScrollThumb(scrollState: ScrollState, trackHeightPx: Int, modifier: Modifier = Modifier) {
    val maxScroll = scrollState.maxValue
    if (maxScroll <= 0 || trackHeightPx <= 16) return
    val density = LocalDensity.current
    val visualTheme = LocalDeckVisualTheme.current
    val thumbColor = when (visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS -> NeonGlassColors.NeonCyanSoft.copy(alpha = 0.60f)
        DeckVisualTheme.CLASSIC_CHARCOAL -> CyberColors.TextSecondary.copy(alpha = 0.45f)
        DeckVisualTheme.PAPER_PARCHMENT -> ParchmentColors.TextSecondary.copy(alpha = 0.45f)
        DeckVisualTheme.EINK_MONOCHROME -> EinkMonochromeColors.PureBlack
    }
    val thumbHeightPx = (trackHeightPx * 0.28f).roundToInt().coerceIn(14, trackHeightPx)
    val travelPx = (trackHeightPx - thumbHeightPx).coerceAtLeast(0)
    val thumbOffsetYPx = ((scrollState.value.toFloat() / maxScroll.toFloat()) * travelPx)
        .roundToInt()
        .coerceIn(0, travelPx)
    Box(
        modifier = modifier
            .offset { IntOffset(x = 0, y = thumbOffsetYPx) }
            .width(2.dp)
            .height(with(density) { thumbHeightPx.toDp() })
            .clip(RoundedCornerShape(1.dp))
            .background(thumbColor)
    )
}

@Composable
private fun rememberSideRailPulseMotionAllowed(): Boolean {
    val motionSuppressed = LocalSideRailMotionSuppressed.current || LocalKeyMotionSuppressed.current
    val (_, allowed) = rememberKeyPulseMotionAllowed(motionSuppressed = motionSuppressed)
    return allowed
}

@Composable
private fun rememberSideRailButtonAfterglow(isPressed: Boolean, tapPulseSeq: Int, pulseMotionAllowed: Boolean): Float {
    val afterglowAnim = remember { Animatable(0f) }
    var wasPressed by remember { mutableStateOf(false) }
    var handledTapPulseSeq by remember { mutableIntStateOf(0) }

    LaunchedEffect(isPressed, tapPulseSeq, pulseMotionAllowed) {
        if (isPressed) {
            wasPressed = pulseMotionAllowed
            handledTapPulseSeq = tapPulseSeq
            if (pulseMotionAllowed) {
                afterglowAnim.snapTo(
                    1f
                )
            } else if (afterglowAnim.value != 0f) afterglowAnim.snapTo(0f)
            return@LaunchedEffect
        }
        val hasPendingRelease = wasPressed || tapPulseSeq > handledTapPulseSeq
        wasPressed = false
        handledTapPulseSeq = tapPulseSeq
        if (!hasPendingRelease || !pulseMotionAllowed) {
            if (afterglowAnim.value != 0f) afterglowAnim.snapTo(0f)
            return@LaunchedEffect
        }
        afterglowAnim.snapTo(1f)
        afterglowAnim.animateTo(
            targetValue = 0f,
            animationSpec = tween(durationMillis = SIDE_RAIL_AFTERGLOW_MS, easing = FastOutSlowInEasing)
        )
    }
    return afterglowAnim.value
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SideRailSpecKeyButton(spec: KeySpec, modifiers: ModifierIndicatorState, config: SideRailButtonConfig) {
    val density = LocalDensity.current
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val isGlass = visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS
    val isFlatPaper = visualTheme.isPaperLike
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed = rememberEinkHeldPressedState(interactionSource, visualTheme.isEink)
    val pulseMotionAllowed = rememberSideRailPulseMotionAllowed()
    var tapPulseSeq by remember { mutableIntStateOf(0) }
    val afterglow = rememberSideRailButtonAfterglow(isPressed, tapPulseSeq, pulseMotionAllowed)
    val pressMetrics = resolveSideRailPressVisualMetrics(
        isPressed = isPressed,
        afterglowProgress = afterglow,
        isLiquidGlass = isGlass,
        intensity = intensity,
        pulseMotionAllowed = pulseMotionAllowed
    )
    val baseColors = resolveKeycapColors(
        spec = spec,
        isPressed = isPressed || (pulseMotionAllowed && afterglow > 0.35f),
        modifiers = modifiers,
        visualTheme = visualTheme,
        neonGlassIntensity = intensity
    )
    val colors = if (config.isArmed) applySideRailArmedOverride(baseColors, visualTheme) else baseColors
    val cornerRadius = if (isGlass) 8.dp else 6.dp
    val burstAccent = resolveSideRailBurstAccent(spec, visualTheme, colors)
    val clickModifier = if (config.onLongClick != null) {
        Modifier.combinedClickable(
            interactionSource = interactionSource,
            indication = null,
            onClick = {
                tapPulseSeq++
                config.onClick()
            },
            onLongClick = {
                tapPulseSeq++
                config.onLongClick.invoke()
            }
        )
    } else {
        Modifier.clickable(
            interactionSource = interactionSource,
            indication = null,
            onClick = {
                tapPulseSeq++
                config.onClick()
            }
        )
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .graphicsLayer {
                scaleX = pressMetrics.scale
                scaleY = pressMetrics.scale
                translationY = with(density) { pressMetrics.translationYDp.dp.toPx() }
            }
            .then(
                if (isFlatPaper) Modifier else Modifier.sideRailOuterPulseHalo(pressMetrics, cornerRadius, burstAccent)
            )
            .clip(RoundedCornerShape(cornerRadius))
            .liquidGlassPanel(
                visualTheme = visualTheme,
                intensity = intensity,
                cornerRadius = cornerRadius,
                classicFill = colors.fill,
                classicBorder = colors.border,
                glassFill = colors.fill,
                topLeftRim = colors.border,
                bottomRightRim = colors.borderBottomRight,
                topSheenAlpha = colors.topSheenAlpha,
                strokeWidthDp = pressMetrics.rimStrokeDp.dp
            )
            .then(
                if (isFlatPaper) {
                    Modifier
                } else {
                    Modifier.sideRailInnerPressFlash(pressMetrics, cornerRadius, isGlass, burstAccent)
                }
            )
            .then(clickModifier)
    ) {
        Text(
            text = if (config.isArmed) "^C?" else spec.label,
            color = colors.mainText,
            fontSize = config.fontSize,
            lineHeight = config.fontSize,
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip
        )
    }
}

private fun Modifier.sideRailOuterPulseHalo(
    pressMetrics: SideRailPressVisualMetrics,
    cornerRadius: Dp,
    burstAccent: Color
): Modifier = drawBehind {
    if (pressMetrics.haloAlpha <= 0.005f) return@drawBehind
    val cornerPx = cornerRadius.toPx()
    val widePx = pressMetrics.haloSpreadDp.dp.toPx()
    val tightPx = (pressMetrics.haloSpreadDp * 0.44f).dp.toPx()
    drawRoundRect(
        color = burstAccent.copy(alpha = (pressMetrics.haloAlpha * 0.34f).coerceIn(0f, 1f)),
        topLeft = Offset(-widePx, -widePx),
        size = Size(size.width + widePx * 2f, size.height + widePx * 2f),
        cornerRadius = CornerRadius(cornerPx + widePx)
    )
    drawRoundRect(
        color = burstAccent.copy(alpha = (pressMetrics.haloAlpha * 0.72f).coerceIn(0f, 1f)),
        topLeft = Offset(-tightPx, -tightPx),
        size = Size(size.width + tightPx * 2f, size.height + tightPx * 2f),
        cornerRadius = CornerRadius(cornerPx + tightPx)
    )
}

private fun Modifier.sideRailInnerPressFlash(
    pressMetrics: SideRailPressVisualMetrics,
    cornerRadius: Dp,
    isGlass: Boolean,
    burstAccent: Color
): Modifier = drawBehind {
    if (pressMetrics.flashAlpha <= 0.005f) return@drawBehind
    val flash = pressMetrics.flashAlpha
    val cornerPx = cornerRadius.toPx()
    val topFlashH = (size.height * 0.36f).coerceAtLeast(1f)
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = (0.28f * flash).coerceIn(0f, 0.32f)),
                burstAccent.copy(alpha = (0.12f * flash).coerceIn(0f, 0.16f)),
                Color.Transparent
            ),
            startY = 0f,
            endY = topFlashH
        ),
        topLeft = Offset.Zero,
        size = Size(size.width, topFlashH)
    )
    val rimPx = pressMetrics.rimStrokeDp.dp.toPx()
    val burstRimColor = if (isGlass) {
        lerp(burstAccent, Color.White, 0.45f).copy(alpha = (0.94f * flash).coerceIn(0f, 1f))
    } else {
        Color(0xFFD8F8FF).copy(alpha = (0.92f * flash).coerceIn(0f, 1f))
    }
    drawRoundRect(
        color = burstRimColor,
        topLeft = Offset(rimPx * 0.5f, rimPx * 0.5f),
        size = Size((size.width - rimPx).coerceAtLeast(1f), (size.height - rimPx).coerceAtLeast(1f)),
        cornerRadius = CornerRadius(cornerPx),
        style = Stroke(width = rimPx)
    )
}

private fun resolveSideRailBurstAccent(
    spec: KeySpec,
    visualTheme: DeckVisualTheme,
    colors: ResolvedKeycapColors
): Color = when {
    visualTheme == DeckVisualTheme.EINK_MONOCHROME -> EinkMonochromeColors.PureBlack
    visualTheme == DeckVisualTheme.PAPER_PARCHMENT -> ParchmentColors.ActiveAccent
    visualTheme == DeckVisualTheme.CLASSIC_CHARCOAL -> CyberColors.CyberCyan
    colors.isSelected -> colors.glowColor
    spec.style == "function" || spec.style == "modifier" -> NeonGlassColors.NeonCyan
    else -> NeonGlassColors.NeonPink
}
