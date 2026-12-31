/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckProportionConstraints

internal const val SPLIT_UNLOCKED_SPLITTER_DP = 24f
internal const val SPLIT_LOCKED_SPLITTER_DP = 2f
internal const val SINGLE_UNLOCKED_SPLITTER_DP = 12f
internal const val SINGLE_LOCKED_SPLITTER_DP = 1f
const val STREAMLINED_KEYPAD_HEIGHT_SCALE = 5f / 6f
const val MAX_STORED_KEYPAD_HEIGHT_DP = 820f
const val PORTRAIT_STREAMLINED_AUX_HEIGHT_DP = 50f
const val PORTRAIT_CLASSIC_AUX_HEIGHT_DP = 86f
const val DUAL_SCREEN_HANDHELD_SHORT_EDGE_DP = 380f
const val DUAL_SCREEN_LARGE_PANEL_SHORT_EDGE_DP = 560f
private const val DUAL_SCREEN_LARGE_PANEL_MIN_PX = 1350f
private const val DUAL_SCREEN_LARGE_PANEL_MIN_BASE_DP = 600f

/**
 * Normalizes UI density for dedicated dual-screen lower decks so key heights, trackpad buttons,
 * and dock controls stay physically consistent even if the system changes logical display size/DPI.
 */
fun resolveDualScreenDeckDensity(
    containerWidthPx: Int,
    containerHeightPx: Int,
    baseDensity: Density,
    isLargePanel: Boolean = false
): Density {
    if (containerWidthPx <= 0 || containerHeightPx <= 0) return baseDensity
    val shortEdgePx = minOf(containerWidthPx, containerHeightPx).toFloat()
    val baseShortEdgeDp = shortEdgePx / baseDensity.density.coerceAtLeast(0.5f)
    val treatAsLarge = isLargePanel ||
        (shortEdgePx >= DUAL_SCREEN_LARGE_PANEL_MIN_PX && baseShortEdgeDp >= DUAL_SCREEN_LARGE_PANEL_MIN_BASE_DP)
    val targetShortEdgeDp = if (treatAsLarge) {
        DUAL_SCREEN_LARGE_PANEL_SHORT_EDGE_DP
    } else {
        DUAL_SCREEN_HANDHELD_SHORT_EDGE_DP
    }
    val normalizedDensity = (shortEdgePx / targetShortEdgeDp).coerceIn(1.0f, 5.0f)
    val clampedFontScale = baseDensity.fontScale.coerceIn(0.85f, 1.15f)
    return Density(density = normalizedDensity, fontScale = clampedFontScale)
}

fun resolveIsPortraitLayout(screenWidthDp: Float, screenHeightDp: Float): Boolean {
    val hasValidWidth = screenWidthDp.isFinite() && screenWidthDp > 0f
    val hasValidHeight = screenHeightDp.isFinite() && screenHeightDp > 0f
    if (!hasValidWidth || !hasValidHeight) return false
    return screenHeightDp > screenWidthDp * DeckProportionConstraints.PORTRAIT_ASPECT_THRESHOLD ||
        screenWidthDp < DeckProportionConstraints.MIN_SPLIT_LAYOUT_WIDTH_DP
}

fun resolveDesiredPortraitAuxGridDp(settings: AppSettings): Float = when {
    !settings.isStreamlinedLayout -> PORTRAIT_CLASSIC_AUX_HEIGHT_DP
    settings.streamlinedAuxCollapsed -> 0f
    else -> PORTRAIT_STREAMLINED_AUX_HEIGHT_DP
}

fun resolvePortraitBudget(
    settings: AppSettings,
    screenHeightDp: Float,
    effectiveBottomPaddingDp: Float,
    bottomDockHeightDp: Float
): DeckProportionConstraints.PortraitVerticalBudget = DeckProportionConstraints.resolvePortraitVerticalBudget(
    DeckProportionConstraints.PortraitBudgetRequest(
        screenHeightDp = screenHeightDp,
        bottomPaddingDp = effectiveBottomPaddingDp,
        bottomDockHeightDp = bottomDockHeightDp,
        desiredAuxGridHeightDp = resolveDesiredPortraitAuxGridDp(settings),
        wantBayExpanded = settings.portraitBayExpanded,
        layoutUnlocked = settings.layoutUnlocked
    )
)

fun resolvePortraitRenderedKeypadBounds(
    settings: AppSettings,
    screenHeightDp: Float,
    effectiveBottomPaddingDp: Float,
    bottomDockHeightDp: Float
): Pair<Float, Float> {
    val scale = resolveKeypadHeightScale(settings)
    val budget = resolvePortraitBudget(
        settings = settings,
        screenHeightDp = screenHeightDp,
        effectiveBottomPaddingDp = effectiveBottomPaddingDp,
        bottomDockHeightDp = bottomDockHeightDp
    )
    val maxRendered = minOf(budget.maxKeypadHeightDp, MAX_STORED_KEYPAD_HEIGHT_DP * scale)
    val minRendered = minOf(DeckProportionConstraints.MIN_PORTRAIT_KEYPAD_HEIGHT_DP * scale, maxRendered)
    return minRendered to maxRendered
}

fun resolveKeypadHeightScale(settings: AppSettings): Float = if (settings.isStreamlinedLayout) {
    STREAMLINED_KEYPAD_HEIGHT_SCALE
} else {
    1f
}

fun resolveRenderedKeypadBounds(
    settings: AppSettings,
    screenHeightDp: Float,
    effectiveBottomPaddingDp: Float,
    bottomDockHeightDp: Float
): Pair<Float, Float> {
    val scale = resolveKeypadHeightScale(settings)
    val viewportMax = DeckProportionConstraints.maxKeypadHeightDp(
        screenHeightDp = screenHeightDp,
        bottomPaddingDp = effectiveBottomPaddingDp,
        bottomDockHeightDp = bottomDockHeightDp
    )
    val maxRendered = minOf(viewportMax, MAX_STORED_KEYPAD_HEIGHT_DP * scale)
    val minRendered = minOf(DeckProportionConstraints.MIN_KEYPAD_HEIGHT_DP * scale, maxRendered)
    return minRendered to maxRendered
}

@Immutable
data class OneHandedWidthMetrics(
    val singleSplitterDp: Float,
    val expandedSplitterTotalDp: Float,
    val canExpandSideRail: Boolean,
    val effectiveSideRailWidthDp: Float,
    val isSideRailExpanded: Boolean,
    val oneHandedSplitterTotalDp: Float,
    val effectiveOneHandedWidthDp: Float,
    val maxOneHandedWidthDp: Float,
    val maxSideRailWidthDp: Float
)

@Immutable
data class DeckViewportMetrics(
    val screenWidthDp: Float,
    val screenHeightDp: Float,
    val containerWidthPx: Int,
    val containerHeightPx: Int,
    val splitterTotalDp: Float,
    val singleSplitterDp: Float,
    val effectiveLeftWidthDp: Float,
    val effectiveRightWidthDp: Float,
    val effectiveSideRailWidthDp: Float,
    val canExpandSideRail: Boolean,
    val effectiveOneHandedWidthDp: Float,
    val effectiveBottomDockHeightDp: Float,
    val effectiveBottomPaddingDp: Float,
    val effectiveKeypadHeightDp: Float,
    val isSideRailExpanded: Boolean = false,
    val oneHandedSplitterTotalDp: Float = singleSplitterDp,
    val isStreamlinedLayout: Boolean = false,
    val isPortraitLayout: Boolean = false,
    val portraitKeypadHeightDp: Float = 0f,
    val portraitBayHeightDp: Float = 0f,
    val portraitAuxOverheadDp: Float = 0f,
    val portraitAuxGridHeightDp: Float = 0f,
    val portraitShowStepper: Boolean = false,
    val dualScreenAvailable: Boolean = false,
    val isDualScreenDeckOnly: Boolean = false,
    val isDualScreenTerminalOnly: Boolean = false,
    val isDualScreenSecondaryWireless: Boolean = false,
    val isActiveTerminalEink: Boolean = false,
    val dualScreenSingleRowDock: Boolean = true,
    val dualScreenDockHeightDp: Float = DeckProportionConstraints.DUAL_SCREEN_SINGLE_ROW_DOCK_HEIGHT_DP,
    val dualScreenBayHeightDp: Float = 0f,
    val dualScreenAuxHeightDp: Float = 0f,
    val dualScreenKeypadHeightDp: Float = 0f,
    val dualScreenKeypadFillsRemaining: Boolean = true
)

fun resolveOneHandedWidthMetrics(settings: AppSettings, screenWidthDp: Float): OneHandedWidthMetrics {
    val singleSplitterDp = if (settings.layoutUnlocked) SINGLE_UNLOCKED_SPLITTER_DP else SINGLE_LOCKED_SPLITTER_DP
    val expandedSplitterTotalDp = singleSplitterDp * 2f
    val canExpandSideRail = DeckProportionConstraints.canExpandOneHandedSideRail(
        screenWidthDp = screenWidthDp,
        splitterWidthDp = expandedSplitterTotalDp,
        desiredWidthDp = settings.oneHandedSideRailWidthDp
    )
    val effectiveSideRailWidthDp = DeckProportionConstraints.resolveOneHandedSideRailWidthDp(
        enabled = settings.oneHandedSideRailEnabled,
        collapsed = settings.oneHandedSideRailCollapsed,
        screenWidthDp = screenWidthDp,
        splitterWidthDp = expandedSplitterTotalDp,
        desiredWidthDp = settings.oneHandedSideRailWidthDp
    )
    val isSideRailExpanded = settings.oneHandedSideRailEnabled &&
        !settings.oneHandedSideRailCollapsed &&
        canExpandSideRail &&
        effectiveSideRailWidthDp >= DeckProportionConstraints.MIN_SIDE_RAIL_WIDTH_DP
    val oneHandedSplitterTotalDp = if (isSideRailExpanded) expandedSplitterTotalDp else singleSplitterDp
    val effectiveOneHandedWidthDp = DeckProportionConstraints.resolveOneHandedWidth(
        widthDp = settings.oneHandedDeckWidthDp,
        screenWidthDp = screenWidthDp,
        splitterWidthDp = oneHandedSplitterTotalDp,
        sideRailWidthDp = effectiveSideRailWidthDp
    )
    val maxOneHandedWidthDp = DeckProportionConstraints.maxOneHandedDeckWidthDp(
        screenWidthDp = screenWidthDp,
        splitterWidthDp = oneHandedSplitterTotalDp,
        sideRailWidthDp = effectiveSideRailWidthDp
    )
    val maxSideRailWidthDp = DeckProportionConstraints.maxOneHandedSideRailWidthDp(
        screenWidthDp = screenWidthDp,
        splitterWidthDp = expandedSplitterTotalDp,
        currentOneHandedDeckWidthDp = effectiveOneHandedWidthDp
    )
    return OneHandedWidthMetrics(
        singleSplitterDp = singleSplitterDp,
        expandedSplitterTotalDp = expandedSplitterTotalDp,
        canExpandSideRail = canExpandSideRail,
        effectiveSideRailWidthDp = effectiveSideRailWidthDp,
        isSideRailExpanded = isSideRailExpanded,
        oneHandedSplitterTotalDp = oneHandedSplitterTotalDp,
        effectiveOneHandedWidthDp = effectiveOneHandedWidthDp,
        maxOneHandedWidthDp = maxOneHandedWidthDp,
        maxSideRailWidthDp = maxSideRailWidthDp
    )
}

@Suppress("LongParameterList")
fun resolveDeckViewportMetrics(
    settings: AppSettings,
    screenWidthDp: Float,
    screenHeightDp: Float,
    containerSizePx: IntSize,
    bottomDockHeightDp: Float,
    dualScreenSingleRowDockHeightDp: Float = DeckProportionConstraints.DUAL_SCREEN_SINGLE_ROW_DOCK_HEIGHT_DP,
    dualScreenTwoRowDockHeightDp: Float = DeckProportionConstraints.DUAL_SCREEN_TWO_ROW_DOCK_HEIGHT_DP
): DeckViewportMetrics {
    val splitterTotalDp = if (settings.layoutUnlocked) SPLIT_UNLOCKED_SPLITTER_DP else SPLIT_LOCKED_SPLITTER_DP
    val (effectiveLeftWidthDp, effectiveRightWidthDp) = DeckProportionConstraints.resolveEffectiveWidths(
        leftWidthDp = settings.leftDeckWidthDp,
        rightWidthDp = settings.rightDeckWidthDp,
        symmetric = settings.symmetricDeckWidths,
        screenWidthDp = screenWidthDp,
        splitterTotalWidthDp = splitterTotalDp
    )
    val oneHandedMetrics = resolveOneHandedWidthMetrics(settings, screenWidthDp)
    val effectiveBottomPaddingDp = DeckProportionConstraints.resolveEffectiveBottomPaddingDp(
        bottomPaddingDp = settings.bottomPaddingDp,
        screenHeightDp = screenHeightDp,
        bottomDockHeightDp = bottomDockHeightDp
    )
    val keypadScale = resolveKeypadHeightScale(settings)
    val (minKeypadHeightDp, maxKeypadHeightDp) = resolveRenderedKeypadBounds(
        settings = settings,
        screenHeightDp = screenHeightDp,
        effectiveBottomPaddingDp = effectiveBottomPaddingDp,
        bottomDockHeightDp = bottomDockHeightDp
    )
    val effectiveKeypadHeightDp = (settings.keypadHeightDp * keypadScale)
        .coerceIn(minKeypadHeightDp, maxKeypadHeightDp)
    val isPortraitLayout = resolveIsPortraitLayout(screenWidthDp, screenHeightDp)
    val portraitBudget = resolvePortraitBudget(
        settings = settings,
        screenHeightDp = screenHeightDp,
        effectiveBottomPaddingDp = effectiveBottomPaddingDp,
        bottomDockHeightDp = bottomDockHeightDp
    )
    val portraitMaxKeypadDp = minOf(portraitBudget.maxKeypadHeightDp, MAX_STORED_KEYPAD_HEIGHT_DP * keypadScale)
    val portraitMinKeypadDp = minOf(
        DeckProportionConstraints.MIN_PORTRAIT_KEYPAD_HEIGHT_DP * keypadScale,
        portraitMaxKeypadDp
    )
    val portraitKeypadHeightDp = (settings.portraitKeypadHeightDp * keypadScale)
        .coerceIn(portraitMinKeypadDp, portraitMaxKeypadDp)
    val dualScreenBudget = DeckProportionConstraints.resolveDualScreenDeckBudget(
        DeckProportionConstraints.DualScreenDeckBudgetRequest(
            screenWidthDp = screenWidthDp,
            screenHeightDp = screenHeightDp,
            isStreamlinedLayout = settings.isStreamlinedLayout,
            auxCollapsed = settings.streamlinedAuxCollapsed,
            wantBayExpanded = settings.dualScreenBayExpanded,
            pinnedDockToolCount = settings.pinnedDockTools.distinct().size,
            singleRowDockHeightDp = dualScreenSingleRowDockHeightDp,
            twoRowDockHeightDp = dualScreenTwoRowDockHeightDp,
            rowHeightPreset = settings.dualScreenRowHeightPreset
        )
    )

    return DeckViewportMetrics(
        screenWidthDp = screenWidthDp,
        screenHeightDp = screenHeightDp,
        containerWidthPx = containerSizePx.width,
        containerHeightPx = containerSizePx.height,
        splitterTotalDp = splitterTotalDp,
        singleSplitterDp = oneHandedMetrics.singleSplitterDp,
        effectiveLeftWidthDp = effectiveLeftWidthDp,
        effectiveRightWidthDp = effectiveRightWidthDp,
        effectiveSideRailWidthDp = oneHandedMetrics.effectiveSideRailWidthDp,
        canExpandSideRail = oneHandedMetrics.canExpandSideRail,
        effectiveOneHandedWidthDp = oneHandedMetrics.effectiveOneHandedWidthDp,
        effectiveBottomDockHeightDp = bottomDockHeightDp,
        effectiveBottomPaddingDp = effectiveBottomPaddingDp,
        effectiveKeypadHeightDp = effectiveKeypadHeightDp,
        isSideRailExpanded = oneHandedMetrics.isSideRailExpanded,
        oneHandedSplitterTotalDp = oneHandedMetrics.oneHandedSplitterTotalDp,
        isStreamlinedLayout = settings.isStreamlinedLayout,
        isPortraitLayout = isPortraitLayout,
        portraitKeypadHeightDp = portraitKeypadHeightDp,
        portraitBayHeightDp = portraitBudget.effectiveBayHeightDp,
        portraitAuxOverheadDp =
        DeckProportionConstraints.PORTRAIT_CONTROL_STRIP_HEIGHT_DP + portraitBudget.effectiveAuxGridHeightDp,
        portraitAuxGridHeightDp = portraitBudget.effectiveAuxGridHeightDp,
        portraitShowStepper = portraitBudget.showStepper,
        dualScreenSingleRowDock = dualScreenBudget.useSingleRowDock,
        dualScreenDockHeightDp = dualScreenBudget.effectiveDockHeightDp,
        dualScreenBayHeightDp = dualScreenBudget.effectiveBayHeightDp,
        dualScreenAuxHeightDp = dualScreenBudget.effectiveAuxHeightDp,
        dualScreenKeypadHeightDp = dualScreenBudget.effectiveKeypadHeightDp,
        dualScreenKeypadFillsRemaining = dualScreenBudget.keypadFillsRemaining
    )
}
