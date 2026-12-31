/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import dev.duoshell.app.deck.DeckLayoutConfig
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.feedback.DeckKeyFeedbackPort
import dev.duoshell.app.feedback.LocalBandInstrumentConfig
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
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import kotlinx.coroutines.delay

/**
 * Opposite-edge hybrid stretchable Side Rail shared across Android and iOS one-handed modes.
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
    feedbackController: DeckKeyFeedbackPort,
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
            Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(borderColor))
        }
        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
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
            Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(borderColor))
        }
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
            if (remainingMs > 0L) delay(remainingMs)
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
        val layoutMetrics = resolveSideRailLayoutMetrics(maxWidth.value, maxHeight.value)
        val bodyConfig = SideRailScrollBodyConfig(
            dockOnRightEdge = dockOnRightEdge,
            keyGap = layoutMetrics.keyGapDp.dp,
            typography = SideRailTypographySizes(
                fixedFontSize = with(density) { layoutMetrics.fixedFontDp.dp.toSp() },
                collapseFontSize = with(density) { layoutMetrics.collapseFontDp.dp.toSp() },
                symbolFontSize = with(density) { layoutMetrics.symbolFontDp.dp.toSp() }
            ),
            topKeys = topKeys,
            symbolKeys = symbolKeys,
            primaryCount = primaryCount,
            bottomUtilityKey = bottomUtilityKey,
            collapseSpec = collapseSpec
        )
        if (!layoutMetrics.useWholeColumnScroll) {
            SideRailSplitScrollBody(bodyConfig, modifiers, scrollState, handlers)
        } else {
            SideRailUnifiedScrollBody(bodyConfig, modifiers, scrollState, handlers)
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
    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(config.keyGap)) {
        for (spec in config.topKeys) {
            SideRailActionButtonItem(spec, modifiers, config.typography.fixedFontSize, handlers)
        }
        SideRailZoneDivider()
        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val trackHeightPx = constraints.maxHeight
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(config.keyGap)
            ) {
                config.symbolKeys.forEachIndexed { idx, spec ->
                    if (idx == config.primaryCount) SideRailExtendedSectionTick()
                    SideRailActionButtonItem(spec, modifiers, config.typography.symbolFontSize, handlers)
                }
            }
            SideRailScrollThumb(
                scrollState = scrollState,
                trackHeightPx = trackHeightPx,
                modifier = Modifier.align(if (config.dockOnRightEdge) Alignment.TopEnd else Alignment.TopStart)
            )
        }
        SideRailZoneDivider()
        SideRailActionButtonItem(config.bottomUtilityKey, modifiers, config.typography.fixedFontSize, handlers)
        SideRailSpecKeyButton(
            spec = config.collapseSpec,
            modifiers = modifiers,
            config = SideRailButtonConfig(config.typography.collapseFontSize, onClick = handlers.onCollapse)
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
            modifier = Modifier.fillMaxSize().verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(config.keyGap)
        ) {
            for (spec in config.topKeys) {
                SideRailActionButtonItem(spec, modifiers, config.typography.fixedFontSize, handlers)
            }
            SideRailZoneDivider()
            config.symbolKeys.forEachIndexed { idx, spec ->
                if (idx == config.primaryCount) SideRailExtendedSectionTick()
                SideRailActionButtonItem(spec, modifiers, config.typography.symbolFontSize, handlers)
            }
            SideRailZoneDivider()
            SideRailActionButtonItem(config.bottomUtilityKey, modifiers, config.typography.fixedFontSize, handlers)
            SideRailSpecKeyButton(
                spec = config.collapseSpec,
                modifiers = modifiers,
                config = SideRailButtonConfig(config.typography.collapseFontSize, onClick = handlers.onCollapse)
            )
        }
        SideRailScrollThumb(
            scrollState = scrollState,
            trackHeightPx = trackHeightPx,
            modifier = Modifier.align(if (config.dockOnRightEdge) Alignment.TopEnd else Alignment.TopStart)
        )
    }
}

private fun resolveSideRailCollapsedBorderColor(visualTheme: DeckVisualTheme): Color = when (visualTheme) {
    DeckVisualTheme.NEON_LIQUID_GLASS -> NeonGlassColors.NeonCyanSoft.copy(alpha = 0.18f)
    DeckVisualTheme.CLASSIC_CHARCOAL -> CyberColors.SplitterLocked
    DeckVisualTheme.PAPER_PARCHMENT -> ParchmentColors.SplitterLocked
    DeckVisualTheme.EINK_MONOCHROME -> EinkMonochromeColors.PureBlack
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
    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxWidth().height(4.dp)) {
        Box(modifier = Modifier.size(width = 14.dp, height = 2.dp).clip(RoundedCornerShape(1.dp)).background(dotColor))
    }
}

@Composable
internal fun CollapsedSideRailStrip(
    dockOnRightEdge: Boolean,
    bottomPaddingDp: Float,
    interactive: Boolean,
    onExpand: () -> Unit
) {
    val density = LocalDensity.current
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed = rememberEinkHeldPressedState(interactionSource, visualTheme.isEink)
    val pillColor = resolveCollapsedPillColor(visualTheme, intensity, interactive, isPressed)
    val chevronText = if (dockOnRightEdge) "‹" else "›"
    val chevronFontSize = with(density) { 14.dp.toSp() }
    val chevronLineHeight = with(density) { 15.dp.toSp() }
    val clickMod = if (interactive) {
        Modifier.clickable(interactionSource = interactionSource, indication = null, onClick = onExpand)
    } else {
        Modifier
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(clickMod)
            .padding(top = 8.dp, bottom = bottomPaddingDp.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.weight(1.25f))
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CollapsedChevron(chevronText, pillColor, chevronFontSize, chevronLineHeight)
            Box(
                modifier = Modifier
                    .size(width = 4.dp, height = 52.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(pillColor.copy(alpha = if (interactive && isPressed) 0.95f else 0.65f))
            )
            CollapsedChevron(chevronText, pillColor, chevronFontSize, chevronLineHeight)
        }
        Spacer(modifier = Modifier.weight(0.75f))
    }
}

@Composable
private fun CollapsedChevron(text: String, color: Color, fontSize: TextUnit, lineHeight: TextUnit) {
    Text(
        text = text,
        color = color,
        fontSize = fontSize,
        lineHeight = lineHeight,
        fontWeight = FontWeight.Bold,
        fontFamily = LocalCyberMonoFont.current,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip
    )
}

@Composable
private fun resolveCollapsedPillColor(
    visualTheme: DeckVisualTheme,
    intensity: Float,
    interactive: Boolean,
    isPressed: Boolean
): Color {
    val tokens = themeSurfaceTokens(visualTheme)
    val baseAlphaScale = if (interactive) 1f else 0.55f
    return when {
        visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS && interactive && isPressed -> Color.White
        visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS -> NeonGlassColors.NeonCyanSoft.copy(
            alpha = ((0.55f + 0.30f * intensity) * baseAlphaScale).coerceIn(0f, 0.92f)
        )
        interactive && isPressed -> tokens.textPrimary
        else -> tokens.textSecondary.copy(alpha = 0.85f * baseAlphaScale)
    }
}
