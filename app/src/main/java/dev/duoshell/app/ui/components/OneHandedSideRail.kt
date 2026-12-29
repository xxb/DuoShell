/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import dev.duoshell.app.deck.DeckLayoutConfig
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.feedback.KeyFeedbackController
import dev.duoshell.app.feedback.LocalBandInstrumentConfig
import dev.duoshell.app.feedback.LocalKeyMotionSuppressed
import dev.duoshell.app.feedback.LocalKeySoundStyle
import dev.duoshell.app.platform.MonotonicClock
import dev.duoshell.app.settings.DeckProportionConstraints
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
import dev.duoshell.app.ui.theme.isPaperLike
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private const val SIDE_RAIL_AFTERGLOW_MS = 115
private const val SIDE_RAIL_DIVIDER_TOTAL_DP = 3f
private const val SIDE_RAIL_MIN_VISIBLE_SYMBOL_ROWS = 2

internal val LocalSideRailMotionSuppressed = compositionLocalOf { false }

internal data class SideRailLayoutMetrics(
    val buttonSideDp: Float,
    val keyGapDp: Float,
    val useWholeColumnScroll: Boolean,
    val fixedFontDp: Float,
    val collapseFontDp: Float,
    val symbolFontDp: Float
)

internal fun resolveSideRailLayoutMetrics(availWidthDp: Float, availHeightDp: Float): SideRailLayoutMetrics {
    val cleanWidth = if (availWidthDp.isFinite()) availWidthDp else 42f
    val cleanHeight = if (availHeightDp.isFinite()) availHeightDp else 600f
    val buttonSideDp = cleanWidth.coerceAtLeast(16f)
    val keyGapDp = if (cleanHeight < 430f) 3f else 4f
    val fixedPlusMinSymbolsCount = 4 + SIDE_RAIL_MIN_VISIBLE_SYMBOL_ROWS
    val splitScrollGapCount = 6 + (SIDE_RAIL_MIN_VISIBLE_SYMBOL_ROWS - 1)
    val minSplitScrollHeightDp =
        fixedPlusMinSymbolsCount * buttonSideDp +
            2f * SIDE_RAIL_DIVIDER_TOTAL_DP +
            splitScrollGapCount * keyGapDp
    val useWholeColumnScroll = cleanHeight < minSplitScrollHeightDp
    return SideRailLayoutMetrics(
        buttonSideDp = buttonSideDp,
        keyGapDp = keyGapDp,
        useWholeColumnScroll = useWholeColumnScroll,
        fixedFontDp = (buttonSideDp * 0.25f).coerceIn(9.5f, 14.5f),
        collapseFontDp = (buttonSideDp * 0.235f).coerceIn(9.0f, 13.5f),
        symbolFontDp = (buttonSideDp * 0.38f).coerceIn(14.0f, 22.0f)
    )
}

internal data class SideRailPressVisualMetrics(
    val scale: Float,
    val translationYDp: Float,
    val flashAlpha: Float,
    val rimStrokeDp: Float,
    val haloSpreadDp: Float,
    val haloAlpha: Float
)

internal fun resolveSideRailPressVisualMetrics(
    isPressed: Boolean,
    afterglowProgress: Float,
    isLiquidGlass: Boolean,
    intensity: Float,
    pulseMotionAllowed: Boolean = true
): SideRailPressVisualMetrics {
    val energy = when {
        !pulseMotionAllowed -> 0f
        isPressed -> 1f
        else -> afterglowProgress.coerceIn(0f, 1f)
    }
    if (energy <= 0.001f) {
        return SideRailPressVisualMetrics(
            scale = 1f,
            translationYDp = 0f,
            flashAlpha = 0f,
            rimStrokeDp = if (isLiquidGlass) 1.15f else 1.0f,
            haloSpreadDp = 0f,
            haloAlpha = 0f
        )
    }
    val safeIntensity = if (intensity.isFinite()) intensity.coerceIn(0f, 1f) else 0.8f
    return SideRailPressVisualMetrics(
        scale = 1f - 0.055f * energy,
        translationYDp = 1.2f * energy,
        flashAlpha = energy,
        rimStrokeDp = if (isLiquidGlass) 1.15f + 1.10f * energy else 1.0f + 0.85f * energy,
        haloSpreadDp = 5.5f * energy,
        haloAlpha = if (isLiquidGlass) {
            (0.42f + 0.26f * safeIntensity) * energy
        } else {
            0.46f * energy
        }
    )
}

internal fun isSideRailPulseMotionAllowed(
    animScale: Float,
    powerSaveMode: Boolean,
    lifecycleStarted: Boolean,
    motionSuppressed: Boolean
): Boolean {
    val finiteScale = if (animScale.isFinite()) animScale else 1f
    return lifecycleStarted && !motionSuppressed && !powerSaveMode && finiteScale > 0.01f
}

internal class SideRailCtrlCGuard(
    private val armWindowMs: Long = ARM_WINDOW_MS,
    private val streakWindowMs: Long = STREAK_WINDOW_MS
) {
    private var armedAtMs: Long = Long.MIN_VALUE
    private var lastFiredAtMs: Long = Long.MIN_VALUE

    fun isArmed(nowMs: Long): Boolean {
        val armedAt = armedAtMs
        if (armedAt == Long.MIN_VALUE) return false
        return nowMs >= armedAt && (nowMs - armedAt) < armWindowMs
    }

    fun remainingArmDelayMs(nowMs: Long): Long {
        val armedAt = armedAtMs
        if (armedAt == Long.MIN_VALUE) return 0L
        return (armedAt + armWindowMs - nowMs).coerceAtLeast(0L)
    }

    fun onCtrlCTap(nowMs: Long): Boolean {
        val lastFired = lastFiredAtMs
        val inStreak = lastFired != Long.MIN_VALUE &&
            nowMs >= lastFired &&
            (nowMs - lastFired) <= streakWindowMs
        if (inStreak || isArmed(nowMs)) {
            armedAtMs = Long.MIN_VALUE
            lastFiredAtMs = nowMs
            return true
        }
        lastFiredAtMs = Long.MIN_VALUE
        armedAtMs = nowMs
        return false
    }

    fun onCtrlCLongPress(nowMs: Long): Boolean {
        armedAtMs = Long.MIN_VALUE
        lastFiredAtMs = nowMs
        return true
    }

    fun disarm() {
        armedAtMs = Long.MIN_VALUE
        lastFiredAtMs = Long.MIN_VALUE
    }

    companion object {
        const val ARM_WINDOW_MS = 1_800L
        const val STREAK_WINDOW_MS = 1_500L
    }
}

internal fun applySideRailArmedOverride(
    base: ResolvedKeycapColors,
    visualTheme: DeckVisualTheme
): ResolvedKeycapColors = when (visualTheme) {
    DeckVisualTheme.EINK_MONOCHROME -> base.copy(
        fill = EinkMonochromeColors.PureBlack,
        border = EinkMonochromeColors.PureBlack,
        borderBottomRight = EinkMonochromeColors.PureBlack,
        glowColor = EinkMonochromeColors.PureBlack,
        glowAlpha = 0f,
        topSheenAlpha = 0f,
        mainText = EinkMonochromeColors.PureWhite,
        subText = EinkMonochromeColors.PressedSubInk,
        isSelected = true
    )
    DeckVisualTheme.PAPER_PARCHMENT -> base.copy(
        fill = Color(0xFF9E1C1C),
        border = Color(0xFF7A1212),
        borderBottomRight = Color(0xFF7A1212),
        glowColor = Color.Transparent,
        glowAlpha = 0f,
        topSheenAlpha = 0f,
        mainText = Color.White,
        subText = Color.White.copy(alpha = 0.88f),
        isSelected = true
    )
    DeckVisualTheme.CLASSIC_CHARCOAL -> base.copy(
        fill = Color(0xFF8C1D28),
        border = CyberColors.DangerRed,
        borderBottomRight = CyberColors.DangerRed,
        glowColor = CyberColors.DangerRed,
        glowAlpha = 0.45f,
        topSheenAlpha = 0.16f,
        mainText = Color(0xFFFFF5F5),
        subText = Color(0xFFFFD6D6),
        isSelected = true
    )
    DeckVisualTheme.NEON_LIQUID_GLASS -> base.copy(
        fill = Color(0xD98A1538),
        border = CyberColors.DangerRed,
        borderBottomRight = NeonGlassColors.NeonPink,
        glowColor = CyberColors.DangerRed,
        glowAlpha = 0.65f,
        topSheenAlpha = 0.22f,
        mainText = Color.White,
        subText = Color(0xFFFFDCE8),
        isSelected = true
    )
}

private data class SideRailTypographySizes(
    val fixedFontSize: TextUnit,
    val collapseFontSize: TextUnit,
    val symbolFontSize: TextUnit
)

private data class SideRailCallbacks(
    val onTapSpec: (KeySpec) -> Unit,
    val onArmFeedback: (KeySpec) -> Unit,
    val onCollapse: () -> Unit
)

private data class SideRailKeyHandlers(
    val ctrlCArmed: Boolean,
    val onTapKey: (KeySpec) -> Unit,
    val onLongPressKey: (KeySpec) -> Unit,
    val onCollapse: () -> Unit
)

private data class SideRailButtonConfig(
    val fontSize: TextUnit,
    val isArmed: Boolean = false,
    val onClick: () -> Unit,
    val onLongClick: (() -> Unit)? = null
)

private data class SideRailScrollBodyConfig(
    val dockOnRightEdge: Boolean,
    val keyGap: Dp,
    val typography: SideRailTypographySizes,
    val topKeys: List<KeySpec>,
    val symbolKeys: List<KeySpec>,
    val primaryCount: Int,
    val bottomUtilityKey: KeySpec,
    val collapseSpec: KeySpec
)

/**
 * Opposite-edge hybrid stretchable Side Rail (`44dp..96dp` wide when expanded, `16dp` edge strip when collapsed)
 * for one-handed modes (`LEFT_ONE_HANDED` -> right screen edge; `RIGHT_ONE_HANDED` -> left screen edge):
 * - **Top Fixed Zone (2 keys)**: `ESC`, `^C` (2-tap or long-press mistouch guard).
 * - **Middle Vertically Scrollable Zone (32 ASCII symbols)**:
 *   - First-screen golden 10: `/`, `-`, `_`, `.`, `~`, `@`, `"`, `'`, `` ` ``, `|`
 *   - Scroll-down extended 22: `:`, `;`, `,`, `?`, `!`, `#`, `+`, `=`, `$`, `*`, `&`, `%`, `^`, `\`, `(`, `)`, `[`, `]`, `{`, `}`, `<`, `>`
 *   - All keys are single-tap direct emit (`swipeUpAction == ""`) and remain strict `1:1` squares across all widths.
 * - **Bottom Fixed Zone (2 keys)**: `^A` + `收起/展开` fold toggle.
 */
@Suppress("LongParameterList")
@Composable
fun OneHandedSideRail(
    dockOnRightEdge: Boolean,
    widthDp: Float,
    collapsed: Boolean,
    canExpand: Boolean = true,
    bottomPaddingDp: Float,
    modifiers: ModifierIndicatorState,
    hapticEnabled: Boolean,
    hapticStrength: Int,
    soundEnabled: Boolean,
    soundVolume: Float,
    feedbackController: KeyFeedbackController,
    auroraPhaseRad: Float,
    auroraEnergy: Float,
    onStrikeContact: () -> Unit,
    onKeyDown: (KeySpec) -> Unit,
    onKeyUp: (KeySpec, Boolean) -> Unit,
    onSetCollapsed: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    if (widthDp <= 0.5f) return

    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val soundStyle = LocalKeySoundStyle.current
    val bandConfig = LocalBandInstrumentConfig.current
    val effectiveCollapsed =
        collapsed || !canExpand || widthDp < DeckProportionConstraints.MIN_SIDE_RAIL_WIDTH_DP
    val borderColor = resolveSideRailCollapsedBorderColor(visualTheme)
    val fireFlick: (KeySpec) -> Unit = { spec ->
        feedbackController.onFlickOrSelect(
            hapticEnabled = hapticEnabled,
            hapticStrength = hapticStrength,
            soundEnabled = soundEnabled,
            soundVolume = soundVolume,
            soundStyle = soundStyle,
            spec = spec,
            bandConfig = bandConfig
        )
        onStrikeContact()
    }

    Row(
        modifier = modifier
            .width(widthDp.dp)
            .fillMaxHeight()
            .deckAuroraBackdrop(
                visualTheme = visualTheme,
                intensity = intensity,
                auroraPhaseRad = auroraPhaseRad,
                auroraEnergy = auroraEnergy,
                mirrorHorizontally = dockOnRightEdge
            )
    ) {
        if (effectiveCollapsed && dockOnRightEdge) {
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(borderColor)
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        ) {
            if (effectiveCollapsed) {
                val expandLabel = LocalAppStrings.current.sideRailExpandLabel(dockOnRightEdge)
                CollapsedSideRailStrip(
                    dockOnRightEdge = dockOnRightEdge,
                    bottomPaddingDp = bottomPaddingDp,
                    interactive = canExpand,
                    onExpand = {
                        fireFlick(KeySpec(expandLabel, action = "TOGGLE_SIDE_RAIL_EXPAND", style = "function"))
                        onSetCollapsed(false)
                    }
                )
            } else {
                val collapseLabel = LocalAppStrings.current.sideRailCollapseLabel(dockOnRightEdge)
                ExpandedSideRailContent(
                    dockOnRightEdge = dockOnRightEdge,
                    bottomPaddingDp = bottomPaddingDp,
                    modifiers = modifiers,
                    callbacks = SideRailCallbacks(
                        onTapSpec = { spec ->
                            feedbackController.onKeyPress(
                                spec = spec,
                                hapticEnabled = hapticEnabled,
                                hapticStrength = hapticStrength,
                                soundEnabled = soundEnabled,
                                soundVolume = soundVolume,
                                soundStyle = soundStyle,
                                bandConfig = bandConfig
                            )
                            onStrikeContact()
                            onKeyDown(spec)
                            onKeyUp(spec, false)
                        },
                        onArmFeedback = fireFlick,
                        onCollapse = {
                            fireFlick(KeySpec(collapseLabel, action = "TOGGLE_SIDE_RAIL_COLLAPSE", style = "function"))
                            onSetCollapsed(true)
                        }
                    )
                )
            }
        }

        if (effectiveCollapsed && !dockOnRightEdge) {
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(borderColor)
            )
        }
    }
}

@Composable
private fun CollapsedSideRailStrip(
    dockOnRightEdge: Boolean,
    bottomPaddingDp: Float,
    interactive: Boolean,
    onExpand: () -> Unit
) {
    val density = LocalDensity.current
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val tokens = themeSurfaceTokens(visualTheme)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed = rememberEinkHeldPressedState(interactionSource, visualTheme.isEink)

    val baseAlphaScale = if (interactive) 1f else 0.55f
    val pillColor = when {
        visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS && interactive && isPressed -> Color.White
        visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS -> NeonGlassColors.NeonCyanSoft.copy(
            alpha = ((0.55f + 0.30f * intensity) * baseAlphaScale).coerceIn(0f, 0.92f)
        )
        interactive && isPressed -> tokens.textPrimary
        else -> tokens.textSecondary.copy(alpha = 0.85f * baseAlphaScale)
    }
    val chevronText = if (dockOnRightEdge) "‹" else "›"
    val chevronFontSize = with(density) { 14.dp.toSp() }
    val chevronLineHeight = with(density) { 15.dp.toSp() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (interactive) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = onExpand
                    )
                } else {
                    Modifier
                }
            )
            .padding(top = 8.dp, bottom = bottomPaddingDp.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.weight(1.25f))
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = chevronText,
                color = pillColor,
                fontSize = chevronFontSize,
                lineHeight = chevronLineHeight,
                fontWeight = FontWeight.Bold,
                fontFamily = LocalCyberMonoFont.current,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip
            )
            Box(
                modifier = Modifier
                    .size(width = 4.dp, height = 52.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(pillColor.copy(alpha = if (interactive && isPressed) 0.95f else 0.65f))
            )
            Text(
                text = chevronText,
                color = pillColor,
                fontSize = chevronFontSize,
                lineHeight = chevronLineHeight,
                fontWeight = FontWeight.Bold,
                fontFamily = LocalCyberMonoFont.current,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip
            )
        }
        Spacer(modifier = Modifier.weight(0.75f))
    }
}

@Composable
private fun ExpandedSideRailContent(
    dockOnRightEdge: Boolean,
    bottomPaddingDp: Float,
    modifiers: ModifierIndicatorState,
    callbacks: SideRailCallbacks
) {
    val density = LocalDensity.current
    val topKeys = remember { DeckLayoutConfig.buildOneHandedSideRailTopKeys() }
    val symbolKeys = remember { DeckLayoutConfig.buildOneHandedSideRailSymbolKeys() }
    val primaryCount = DeckLayoutConfig.SIDE_RAIL_PRIMARY_SYMBOLS.size
    val bottomUtilityKey = remember { DeckLayoutConfig.buildOneHandedSideRailBottomUtilityKey() }
    val collapseLabel = LocalAppStrings.current.sideRailCollapseLabel(dockOnRightEdge)
    val collapseSpec = remember(collapseLabel) {
        KeySpec(label = collapseLabel, action = "TOGGLE_SIDE_RAIL_COLLAPSE", style = "function")
    }
    val scrollState = rememberScrollState()
    val guard = remember { SideRailCtrlCGuard() }
    var guardVersion by remember { mutableIntStateOf(0) }
    val ctrlCArmed = guard.isArmed(MonotonicClock.nowMs())
    LaunchedEffect(guardVersion, ctrlCArmed) {
        if (ctrlCArmed) {
            val remainingMs = guard.remainingArmDelayMs(MonotonicClock.nowMs())
            if (remainingMs > 0L) {
                delay(remainingMs)
            }
            guardVersion++
        }
    }
    val handlers = SideRailKeyHandlers(
        ctrlCArmed = ctrlCArmed,
        onTapKey = { spec ->
            if (spec.action == "CTRL_CHAR:c") {
                val shouldFire = guard.onCtrlCTap(MonotonicClock.nowMs())
                guardVersion++
                if (shouldFire) callbacks.onTapSpec(spec) else callbacks.onArmFeedback(spec)
            } else {
                guard.disarm()
                guardVersion++
                callbacks.onTapSpec(spec)
            }
        },
        onLongPressKey = { spec ->
            if (spec.action == "CTRL_CHAR:c") {
                guard.onCtrlCLongPress(MonotonicClock.nowMs())
                guardVersion++
                callbacks.onTapSpec(spec)
            }
        },
        onCollapse = {
            guard.disarm()
            guardVersion++
            callbacks.onCollapse()
        }
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 6.dp, bottom = bottomPaddingDp.dp, start = 3.dp, end = 3.dp)
    ) {
        val layoutMetrics = resolveSideRailLayoutMetrics(
            availWidthDp = maxWidth.value,
            availHeightDp = maxHeight.value
        )
        val keyGap = layoutMetrics.keyGapDp.dp
        val typography = SideRailTypographySizes(
            fixedFontSize = with(density) { layoutMetrics.fixedFontDp.dp.toSp() },
            collapseFontSize = with(density) { layoutMetrics.collapseFontDp.dp.toSp() },
            symbolFontSize = with(density) { layoutMetrics.symbolFontDp.dp.toSp() }
        )

        val bodyConfig = SideRailScrollBodyConfig(
            dockOnRightEdge = dockOnRightEdge,
            keyGap = keyGap,
            typography = typography,
            topKeys = topKeys,
            symbolKeys = symbolKeys,
            primaryCount = primaryCount,
            bottomUtilityKey = bottomUtilityKey,
            collapseSpec = collapseSpec
        )
        if (!layoutMetrics.useWholeColumnScroll) {
            SideRailSplitScrollBody(
                config = bodyConfig,
                modifiers = modifiers,
                scrollState = scrollState,
                handlers = handlers
            )
        } else {
            SideRailUnifiedScrollBody(
                config = bodyConfig,
                modifiers = modifiers,
                scrollState = scrollState,
                handlers = handlers
            )
        }
    }
}

@Composable
private fun SideRailSplitScrollBody(
    config: SideRailScrollBodyConfig,
    modifiers: ModifierIndicatorState,
    scrollState: ScrollState,
    handlers: SideRailKeyHandlers
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(config.keyGap)
    ) {
        for (spec in config.topKeys) {
            SideRailActionButtonItem(
                spec = spec,
                modifiers = modifiers,
                fontSize = config.typography.fixedFontSize,
                handlers = handlers
            )
        }

        SideRailZoneDivider()

        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            val trackHeightPx = constraints.maxHeight
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(config.keyGap)
            ) {
                config.symbolKeys.forEachIndexed { idx, spec ->
                    if (idx == config.primaryCount) {
                        SideRailExtendedSectionTick()
                    }
                    SideRailActionButtonItem(
                        spec = spec,
                        modifiers = modifiers,
                        fontSize = config.typography.symbolFontSize,
                        handlers = handlers
                    )
                }
            }

            SideRailScrollThumb(
                scrollState = scrollState,
                trackHeightPx = trackHeightPx,
                modifier = Modifier.align(if (config.dockOnRightEdge) Alignment.TopEnd else Alignment.TopStart)
            )
        }

        SideRailZoneDivider()

        SideRailActionButtonItem(
            spec = config.bottomUtilityKey,
            modifiers = modifiers,
            fontSize = config.typography.fixedFontSize,
            handlers = handlers
        )

        SideRailSpecKeyButton(
            spec = config.collapseSpec,
            modifiers = modifiers,
            config = SideRailButtonConfig(
                fontSize = config.typography.collapseFontSize,
                onClick = handlers.onCollapse
            )
        )
    }
}

@Composable
private fun SideRailUnifiedScrollBody(
    config: SideRailScrollBodyConfig,
    modifiers: ModifierIndicatorState,
    scrollState: ScrollState,
    handlers: SideRailKeyHandlers
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val trackHeightPx = constraints.maxHeight
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(config.keyGap)
        ) {
            for (spec in config.topKeys) {
                SideRailActionButtonItem(
                    spec = spec,
                    modifiers = modifiers,
                    fontSize = config.typography.fixedFontSize,
                    handlers = handlers
                )
            }

            SideRailZoneDivider()

            config.symbolKeys.forEachIndexed { idx, spec ->
                if (idx == config.primaryCount) {
                    SideRailExtendedSectionTick()
                }
                SideRailActionButtonItem(
                    spec = spec,
                    modifiers = modifiers,
                    fontSize = config.typography.symbolFontSize,
                    handlers = handlers
                )
            }

            SideRailZoneDivider()

            SideRailActionButtonItem(
                spec = config.bottomUtilityKey,
                modifiers = modifiers,
                fontSize = config.typography.fixedFontSize,
                handlers = handlers
            )

            SideRailSpecKeyButton(
                spec = config.collapseSpec,
                modifiers = modifiers,
                config = SideRailButtonConfig(
                    fontSize = config.typography.collapseFontSize,
                    onClick = handlers.onCollapse
                )
            )
        }

        SideRailScrollThumb(
            scrollState = scrollState,
            trackHeightPx = trackHeightPx,
            modifier = Modifier.align(if (config.dockOnRightEdge) Alignment.TopEnd else Alignment.TopStart)
        )
    }
}

@Composable
private fun SideRailActionButtonItem(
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
private fun SideRailScrollThumb(scrollState: ScrollState, trackHeightPx: Int, modifier: Modifier = Modifier) {
    val maxScroll = scrollState.maxValue
    if (maxScroll <= 0 || trackHeightPx <= 24) return
    val density = LocalDensity.current
    val visualTheme = LocalDeckVisualTheme.current
    val thumbColor = when (visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS -> NeonGlassColors.NeonPinkSoft.copy(alpha = 0.42f)
        DeckVisualTheme.CLASSIC_CHARCOAL -> CyberColors.TextMuted.copy(alpha = 0.45f)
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
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateAsState()
    val motionSuppressed = LocalSideRailMotionSuppressed.current || LocalKeyMotionSuppressed.current
    val lifecycleStarted = lifecycleState.isAtLeast(Lifecycle.State.STARTED)
    val animScale = readAnimatorDurationScale(context)
    val powerSaveMode = (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)
        ?.isPowerSaveMode == true
    return isSideRailPulseMotionAllowed(
        animScale = animScale,
        powerSaveMode = powerSaveMode,
        lifecycleStarted = lifecycleStarted,
        motionSuppressed = motionSuppressed
    )
}

private fun readAnimatorDurationScale(context: Context): Float = runCatching {
    Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f
    )
}.getOrDefault(1f)

@Composable
private fun rememberSideRailButtonAfterglow(isPressed: Boolean, tapPulseSeq: Int, pulseMotionAllowed: Boolean): Float {
    val afterglowAnim = remember { Animatable(0f) }
    var wasPressed by remember { mutableStateOf(false) }
    var handledTapPulseSeq by remember { mutableIntStateOf(0) }

    LaunchedEffect(isPressed, tapPulseSeq, pulseMotionAllowed) {
        if (isPressed) {
            if (!pulseMotionAllowed) {
                wasPressed = false
                handledTapPulseSeq = tapPulseSeq
                if (afterglowAnim.value != 0f) afterglowAnim.snapTo(0f)
                return@LaunchedEffect
            }
            wasPressed = true
            handledTapPulseSeq = tapPulseSeq
            afterglowAnim.snapTo(1f)
            return@LaunchedEffect
        }
        val hasPendingRelease = wasPressed || tapPulseSeq > handledTapPulseSeq
        wasPressed = false
        handledTapPulseSeq = tapPulseSeq
        if (!hasPendingRelease) {
            if (afterglowAnim.value != 0f) afterglowAnim.snapTo(0f)
            return@LaunchedEffect
        }
        if (!pulseMotionAllowed) {
            afterglowAnim.snapTo(0f)
            return@LaunchedEffect
        }
        afterglowAnim.snapTo(1f)
        afterglowAnim.animateTo(
            targetValue = 0f,
            animationSpec = tween(
                durationMillis = SIDE_RAIL_AFTERGLOW_MS,
                easing = FastOutSlowInEasing
            )
        )
    }
    return afterglowAnim.value
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SideRailSpecKeyButton(spec: KeySpec, modifiers: ModifierIndicatorState, config: SideRailButtonConfig) {
    val density = LocalDensity.current
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val isGlass = visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS
    val isFlatPaper = visualTheme.isPaperLike
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed = rememberEinkHeldPressedState(interactionSource, visualTheme.isEink)
    val pulseMotionAllowed = rememberSideRailPulseMotionAllowed()
    var tapPulseSeq by remember { mutableIntStateOf(0) }
    val afterglow = rememberSideRailButtonAfterglow(
        isPressed = isPressed,
        tapPulseSeq = tapPulseSeq,
        pulseMotionAllowed = pulseMotionAllowed
    )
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
    val burstAccent = resolveSideRailBurstAccent(spec = spec, visualTheme = visualTheme, colors = colors)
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
                if (isFlatPaper) {
                    Modifier
                } else {
                    Modifier.sideRailOuterPulseHalo(
                        pressMetrics = pressMetrics,
                        cornerRadius = cornerRadius,
                        burstAccent = burstAccent
                    )
                }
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
                    Modifier.sideRailInnerPressFlash(
                        pressMetrics = pressMetrics,
                        cornerRadius = cornerRadius,
                        isGlass = isGlass,
                        burstAccent = burstAccent
                    )
                }
            )
            .then(clickModifier)
    ) {
        val displayLabel = if (config.isArmed) "^C?" else spec.label
        Text(
            text = displayLabel,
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
        size = Size(
            (size.width - rimPx).coerceAtLeast(1f),
            (size.height - rimPx).coerceAtLeast(1f)
        ),
        cornerRadius = CornerRadius(cornerPx),
        style = Stroke(width = rimPx)
    )
}

private fun resolveSideRailCollapsedBorderColor(visualTheme: DeckVisualTheme): Color = when (visualTheme) {
    DeckVisualTheme.NEON_LIQUID_GLASS -> NeonGlassColors.NeonCyanSoft.copy(alpha = 0.18f)
    DeckVisualTheme.CLASSIC_CHARCOAL -> CyberColors.SplitterLocked
    DeckVisualTheme.PAPER_PARCHMENT -> ParchmentColors.SplitterLocked
    DeckVisualTheme.EINK_MONOCHROME -> EinkMonochromeColors.PureBlack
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

@Composable
private fun SideRailZoneDivider() {
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val lineColor = when (visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS ->
            NeonGlassColors.NeonCyan.copy(alpha = (0.20f + 0.16f * intensity).coerceIn(0f, 0.40f))
        DeckVisualTheme.CLASSIC_CHARCOAL -> CyberColors.KeyBorder.copy(alpha = 0.70f)
        DeckVisualTheme.PAPER_PARCHMENT -> ParchmentColors.Border.copy(alpha = 0.85f)
        DeckVisualTheme.EINK_MONOCHROME -> EinkMonochromeColors.PureBlack
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 3.dp, vertical = 1.dp)
            .height(1.dp)
            .background(lineColor)
    )
}

@Composable
private fun SideRailExtendedSectionTick() {
    val visualTheme = LocalDeckVisualTheme.current
    val dotColor = when (visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS -> NeonGlassColors.NeonPinkSoft.copy(alpha = 0.36f)
        DeckVisualTheme.CLASSIC_CHARCOAL -> CyberColors.TextMuted.copy(alpha = 0.38f)
        DeckVisualTheme.PAPER_PARCHMENT -> ParchmentColors.TextSecondary.copy(alpha = 0.42f)
        DeckVisualTheme.EINK_MONOCHROME -> EinkMonochromeColors.PureBlack
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .height(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(width = 14.dp, height = 2.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(dotColor)
        )
    }
}
