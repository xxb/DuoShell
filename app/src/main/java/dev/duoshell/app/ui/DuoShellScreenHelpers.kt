/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DeckProportionConstraints
import dev.duoshell.app.ui.components.FingerStrikeAnchor
import dev.duoshell.app.ui.i18n.AppStrings
import dev.duoshell.terminal.InlineImePreEdit
import kotlin.math.roundToInt

private const val SPLIT_UNLOCKED_SPLITTER_DP = 24f
private const val SPLIT_LOCKED_SPLITTER_DP = 2f
private const val SINGLE_UNLOCKED_SPLITTER_DP = 12f
private const val SINGLE_LOCKED_SPLITTER_DP = 1f
internal const val STREAMLINED_KEYPAD_HEIGHT_SCALE = 5f / 6f
internal const val MAX_STORED_KEYPAD_HEIGHT_DP = 820f
internal const val PORTRAIT_STREAMLINED_AUX_HEIGHT_DP = 50f
internal const val PORTRAIT_CLASSIC_AUX_HEIGHT_DP = 86f
internal const val DUAL_SCREEN_HANDHELD_SHORT_EDGE_DP = 380f
internal const val DUAL_SCREEN_LARGE_PANEL_SHORT_EDGE_DP = 560f
private const val DUAL_SCREEN_LARGE_PANEL_MIN_PX = 1350f
private const val DUAL_SCREEN_LARGE_PANEL_MIN_BASE_DP = 600f

/**
 * Normalizes UI density for dedicated dual-screen lower decks so key heights, trackpad buttons,
 * and dock controls stay physically consistent even if the system changes logical display size/DPI
 * (e.g., 720p vs 960p on handheld dual-AMOLED panels).
 */
internal fun resolveDualScreenDeckDensity(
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

internal fun resolveIsPortraitLayout(screenWidthDp: Float, screenHeightDp: Float): Boolean {
    val hasValidWidth = screenWidthDp.isFinite() && screenWidthDp > 0f
    val hasValidHeight = screenHeightDp.isFinite() && screenHeightDp > 0f
    if (!hasValidWidth || !hasValidHeight) return false
    return screenHeightDp > screenWidthDp * DeckProportionConstraints.PORTRAIT_ASPECT_THRESHOLD ||
        screenWidthDp < DeckProportionConstraints.MIN_SPLIT_LAYOUT_WIDTH_DP
}

internal fun resolveDesiredPortraitAuxGridDp(settings: AppSettings): Float = when {
    !settings.isStreamlinedLayout -> PORTRAIT_CLASSIC_AUX_HEIGHT_DP
    settings.streamlinedAuxCollapsed -> 0f
    else -> PORTRAIT_STREAMLINED_AUX_HEIGHT_DP
}

internal fun resolvePortraitBudget(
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

internal fun resolvePortraitRenderedKeypadBounds(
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

internal fun resolveKeypadHeightScale(settings: AppSettings): Float = if (settings.isStreamlinedLayout) {
    STREAMLINED_KEYPAD_HEIGHT_SCALE
} else {
    1f
}

internal fun resolveRenderedKeypadBounds(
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
internal data class OneHandedWidthMetrics(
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
internal data class DeckViewportMetrics(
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

internal fun resolveOneHandedWidthMetrics(settings: AppSettings, screenWidthDp: Float): OneHandedWidthMetrics {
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
internal fun resolveDeckViewportMetrics(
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

internal fun resolveDeckStretchSummary(
    settings: AppSettings,
    imeMode: LiteSchemaMode,
    fnActive: Boolean,
    metrics: DeckViewportMetrics,
    strings: AppStrings? = null
): String {
    val scenario = dev.duoshell.app.settings.resolveActiveInputScenario(
        isDualScreenDeck = metrics.isDualScreenDeckOnly || metrics.isDualScreenTerminalOnly,
        isPortraitLayout = metrics.isPortraitLayout,
        handMode = settings.handMode
    )
    val oneHandedGridLabel = resolveOneHandedGridLabel(
        settings = settings,
        imeMode = imeMode,
        fnActive = fnActive,
        t9EnabledForScenario = settings.isT9EnabledForScenario(scenario),
        strings = strings
    )
    if (metrics.isPortraitLayout) {
        val portraitPrefix = strings?.deck?.stretchPortraitPrefix ?: "Portrait"
        return "$portraitPrefix $oneHandedGridLabel ${metrics.portraitKeypadHeightDp.toInt()}dp"
    }
    val railPrefix = strings?.deck?.stretchRailPrefix ?: "Rail"
    val railSummarySuffix = if (metrics.effectiveSideRailWidthDp > 0f) {
        " + $railPrefix ${metrics.effectiveSideRailWidthDp.roundToInt()}dp"
    } else {
        ""
    }
    return when (settings.handMode) {
        DeckHandMode.SPLIT -> {
            val splitPrefix = strings?.deck?.stretchSplitPrefix ?: "Deck"
            "$splitPrefix ${metrics.effectiveLeftWidthDp.toInt()}/${metrics.effectiveRightWidthDp.toInt()}dp"
        }
        DeckHandMode.LEFT_ONE_HANDED -> {
            val leftPrefix = strings?.deck?.stretchLeftPrefix ?: "Left"
            "$leftPrefix $oneHandedGridLabel ${metrics.effectiveOneHandedWidthDp.toInt()}dp$railSummarySuffix"
        }
        DeckHandMode.RIGHT_ONE_HANDED -> {
            val rightPrefix = strings?.deck?.stretchRightPrefix ?: "Right"
            "$rightPrefix $oneHandedGridLabel ${metrics.effectiveOneHandedWidthDp.toInt()}dp$railSummarySuffix"
        }
    }
}

private fun resolveOneHandedGridLabel(
    settings: AppSettings,
    imeMode: LiteSchemaMode,
    fnActive: Boolean,
    t9EnabledForScenario: Boolean,
    strings: AppStrings?
): String {
    val isOneHandedT9Active = t9EnabledForScenario &&
        imeMode == LiteSchemaMode.T9_PINYIN &&
        !fnActive
    if (isOneHandedT9Active) {
        val t9Badge = strings?.deck?.chineseBadgeT9 ?: "T9"
        return "$t9Badge 5×4"
    }
    val rowCount = if (settings.isStreamlinedLayout) 5 else 6
    return "10×$rowCount"
}

internal fun resolveInlinePreEdit(candidateCursorFollow: Boolean, imeSnapshot: LiteEngineSnapshot): InlineImePreEdit? {
    if (!candidateCursorFollow || !imeSnapshot.hasPreEdit) return null
    return InlineImePreEdit(
        primaryText = imeSnapshot.highlightedCandidate?.text.orEmpty(),
        formattedPinyin = imeSnapshot.formattedPreEdit
    )
}

internal fun adjustSplitLeftDeckWidth(current: AppSettings, deltaDp: Float, screenWidthDp: Float): AppSettings {
    val splitW = if (current.layoutUnlocked) SPLIT_UNLOCKED_SPLITTER_DP else SPLIT_LOCKED_SPLITTER_DP
    val (curLeft, curRight) = DeckProportionConstraints.resolveEffectiveWidths(
        leftWidthDp = current.leftDeckWidthDp,
        rightWidthDp = current.rightDeckWidthDp,
        symmetric = current.symmetricDeckWidths,
        screenWidthDp = screenWidthDp,
        splitterTotalWidthDp = splitW
    )
    val maxLeft = DeckProportionConstraints.maxLeftDeckWidthDp(
        screenWidthDp = screenWidthDp,
        currentRightWidthDp = curRight,
        symmetric = current.symmetricDeckWidths,
        splitterTotalWidthDp = splitW
    )
    val nextLeft = (curLeft + deltaDp).coerceIn(DeckProportionConstraints.MIN_DECK_WIDTH_DP, maxLeft)
    return current.copy(
        leftDeckWidthDp = nextLeft,
        rightDeckWidthDp = if (current.symmetricDeckWidths) nextLeft else curRight
    )
}

internal fun adjustSplitRightDeckWidth(current: AppSettings, deltaDp: Float, screenWidthDp: Float): AppSettings {
    val splitW = if (current.layoutUnlocked) SPLIT_UNLOCKED_SPLITTER_DP else SPLIT_LOCKED_SPLITTER_DP
    val (curLeft, curRight) = DeckProportionConstraints.resolveEffectiveWidths(
        leftWidthDp = current.leftDeckWidthDp,
        rightWidthDp = current.rightDeckWidthDp,
        symmetric = current.symmetricDeckWidths,
        screenWidthDp = screenWidthDp,
        splitterTotalWidthDp = splitW
    )
    val maxRight = DeckProportionConstraints.maxRightDeckWidthDp(
        screenWidthDp = screenWidthDp,
        currentLeftWidthDp = curLeft,
        symmetric = current.symmetricDeckWidths,
        splitterTotalWidthDp = splitW
    )
    val nextRight = (curRight + deltaDp).coerceIn(DeckProportionConstraints.MIN_DECK_WIDTH_DP, maxRight)
    return current.copy(
        rightDeckWidthDp = nextRight,
        leftDeckWidthDp = if (current.symmetricDeckWidths) nextRight else curLeft
    )
}

internal fun adjustOneHandedDeckWidth(current: AppSettings, deltaDp: Float, screenWidthDp: Float): AppSettings {
    val bounds = resolveOneHandedWidthMetrics(current, screenWidthDp)
    val nextW = (bounds.effectiveOneHandedWidthDp + deltaDp).coerceIn(
        DeckProportionConstraints.MIN_ONE_HANDED_DECK_WIDTH_DP,
        bounds.maxOneHandedWidthDp
    )
    return current.copy(oneHandedDeckWidthDp = nextW)
}

internal fun adjustOneHandedSideRailWidth(current: AppSettings, deltaDp: Float, screenWidthDp: Float): AppSettings {
    val bounds = resolveOneHandedWidthMetrics(current, screenWidthDp)
    if (!bounds.isSideRailExpanded) return current
    val nextRailW = DeckProportionConstraints.adjustOneHandedSideRailWidth(
        currentWidthDp = bounds.effectiveSideRailWidthDp,
        deltaDp = deltaDp,
        screenWidthDp = screenWidthDp,
        splitterWidthDp = bounds.expandedSplitterTotalDp,
        currentOneHandedDeckWidthDp = bounds.effectiveOneHandedWidthDp
    )
    return current.copy(oneHandedSideRailWidthDp = nextRailW)
}

internal fun applyOneHandedSideRailSplitterDrag(current: AppSettings, dxDp: Float, screenWidthDp: Float): AppSettings {
    val signedDeltaDp = when (current.handMode) {
        DeckHandMode.LEFT_ONE_HANDED -> -dxDp
        DeckHandMode.RIGHT_ONE_HANDED -> dxDp
        DeckHandMode.SPLIT -> 0f
    }
    if (signedDeltaDp == 0f) return current
    return adjustOneHandedSideRailWidth(current, signedDeltaDp, screenWidthDp)
}

internal fun adjustBottomPadding(
    current: AppSettings,
    deltaDp: Float,
    screenHeightDp: Float,
    bottomDockHeightDp: Float
): AppSettings {
    val baseLift = DeckProportionConstraints.resolveEffectiveBottomPaddingDp(
        bottomPaddingDp = current.bottomPaddingDp,
        screenHeightDp = screenHeightDp,
        bottomDockHeightDp = bottomDockHeightDp
    )
    val nextLift = DeckProportionConstraints.resolveEffectiveBottomPaddingDp(
        bottomPaddingDp = baseLift + deltaDp,
        screenHeightDp = screenHeightDp,
        bottomDockHeightDp = bottomDockHeightDp
    )
    return current.copy(bottomPaddingDp = nextLift)
}

internal fun adjustKeypadHeight(
    current: AppSettings,
    deltaDyDp: Float,
    screenHeightDp: Float,
    bottomDockHeightDp: Float
): AppSettings {
    val effectiveBottomPaddingDp = DeckProportionConstraints.resolveEffectiveBottomPaddingDp(
        bottomPaddingDp = current.bottomPaddingDp,
        screenHeightDp = screenHeightDp,
        bottomDockHeightDp = bottomDockHeightDp
    )
    val scale = resolveKeypadHeightScale(current)
    val (minRenderedH, maxRenderedH) = resolveRenderedKeypadBounds(
        settings = current,
        screenHeightDp = screenHeightDp,
        effectiveBottomPaddingDp = effectiveBottomPaddingDp,
        bottomDockHeightDp = bottomDockHeightDp
    )
    val curRenderedH = (current.keypadHeightDp * scale).coerceIn(minRenderedH, maxRenderedH)
    val nextRenderedH = (curRenderedH - deltaDyDp).coerceIn(minRenderedH, maxRenderedH)
    val nextStoredH = (nextRenderedH / scale)
        .coerceIn(DeckProportionConstraints.MIN_KEYPAD_HEIGHT_DP, MAX_STORED_KEYPAD_HEIGHT_DP)
    return current.copy(keypadHeightDp = nextStoredH)
}

internal fun adjustPortraitKeypadHeight(
    current: AppSettings,
    deltaDyDp: Float,
    screenHeightDp: Float,
    bottomDockHeightDp: Float
): AppSettings {
    val effectiveBottomPaddingDp = DeckProportionConstraints.resolveEffectiveBottomPaddingDp(
        bottomPaddingDp = current.bottomPaddingDp,
        screenHeightDp = screenHeightDp,
        bottomDockHeightDp = bottomDockHeightDp
    )
    val scale = resolveKeypadHeightScale(current)
    val (minRenderedH, maxRenderedH) = resolvePortraitRenderedKeypadBounds(
        settings = current,
        screenHeightDp = screenHeightDp,
        effectiveBottomPaddingDp = effectiveBottomPaddingDp,
        bottomDockHeightDp = bottomDockHeightDp
    )
    val curRenderedH = (current.portraitKeypadHeightDp * scale).coerceIn(minRenderedH, maxRenderedH)
    val nextRenderedH = (curRenderedH - deltaDyDp).coerceIn(minRenderedH, maxRenderedH)
    val nextStoredH = (nextRenderedH / scale)
        .coerceIn(DeckProportionConstraints.MIN_PORTRAIT_KEYPAD_HEIGHT_DP, MAX_STORED_KEYPAD_HEIGHT_DP)
    return current.copy(portraitKeypadHeightDp = nextStoredH)
}

internal data class FingerCloudGeometry(
    val anchor: FingerStrikeAnchor,
    val terminalPaneLeftPx: Int,
    val terminalPaneWidthPx: Int,
    val keypadTopYPx: Int,
    val bottomClearancePx: Int,
    val maxBubbleWidthDp: Float,
    val stackedVerticalDeck: Boolean = false
)

private fun resolvePortraitDeckStackHeightDp(metrics: DeckViewportMetrics): Float {
    val stepperDp = if (metrics.portraitShowStepper) DeckProportionConstraints.PORTRAIT_STEPPER_HEIGHT_DP else 0f
    return metrics.portraitKeypadHeightDp +
        metrics.portraitAuxOverheadDp +
        metrics.portraitBayHeightDp +
        stepperDp
}

internal fun resolveFingerCloudGeometry(
    settings: AppSettings,
    anchors: DeckOverlayAnchorState,
    metrics: DeckViewportMetrics,
    density: Density
): FingerCloudGeometry {
    val (terminalLeftPx, terminalWidthPx) = resolveCloudTerminalBoundsPx(
        settings = settings,
        anchors = anchors,
        metrics = metrics,
        density = density
    )
    val bottomClearancePx = with(density) {
        val clearanceDp = if (metrics.isDualScreenDeckOnly) {
            metrics.dualScreenDockHeightDp + 6f
        } else {
            metrics.effectiveBottomPaddingDp + metrics.effectiveBottomDockHeightDp + 6f
        }
        clearanceDp.dp.roundToPx()
    }
    val useStackedDeck = metrics.isPortraitLayout || metrics.isDualScreenDeckOnly
    val activeKeypadHeightDp = when {
        metrics.isDualScreenDeckOnly -> metrics.dualScreenKeypadHeightDp + metrics.dualScreenAuxHeightDp
        metrics.isPortraitLayout -> resolvePortraitDeckStackHeightDp(metrics)
        else -> metrics.effectiveKeypadHeightDp
    }
    val keypadTopYPx = (
        metrics.containerHeightPx - bottomClearancePx -
            with(density) { activeKeypadHeightDp.dp.roundToPx() }
        ).coerceAtLeast(0)
    val terminalSpanDp = with(density) { terminalWidthPx.toDp().value }
    val maxBubbleWidthDp = if (useStackedDeck) {
        (metrics.screenWidthDp * 0.72f).coerceIn(180f, 320f)
    } else {
        minOf(
            (metrics.screenWidthDp * 0.32f).coerceIn(168f, 260f),
            (terminalSpanDp - 20f).coerceAtLeast(156f)
        )
    }
    val resolvedAnchor = anchors.fingerStrikeAnchor ?: resolveFallbackStrikeAnchor(
        settings = settings,
        anchors = anchors,
        metrics = metrics,
        density = density
    )
    return FingerCloudGeometry(
        anchor = resolvedAnchor,
        terminalPaneLeftPx = terminalLeftPx,
        terminalPaneWidthPx = terminalWidthPx,
        keypadTopYPx = keypadTopYPx,
        bottomClearancePx = bottomClearancePx,
        maxBubbleWidthDp = maxBubbleWidthDp,
        stackedVerticalDeck = useStackedDeck
    )
}

private fun resolveCloudTerminalBoundsPx(
    settings: AppSettings,
    anchors: DeckOverlayAnchorState,
    metrics: DeckViewportMetrics,
    density: Density
): Pair<Int, Int> {
    if (metrics.isPortraitLayout || metrics.isDualScreenDeckOnly) {
        return 0 to metrics.containerWidthPx
    }
    if (anchors.terminalPaneWidthPx > 0) {
        return anchors.terminalPaneLeftPx to anchors.terminalPaneWidthPx
    }
    val leftPx = with(density) {
        when (settings.handMode) {
            DeckHandMode.SPLIT -> (metrics.effectiveLeftWidthDp + metrics.splitterTotalDp * 0.5f).dp.roundToPx()
            DeckHandMode.LEFT_ONE_HANDED -> (metrics.effectiveOneHandedWidthDp + metrics.singleSplitterDp).dp.roundToPx()
            DeckHandMode.RIGHT_ONE_HANDED -> {
                val railSplitterOffsetDp = if (metrics.isSideRailExpanded) metrics.singleSplitterDp else 0f
                (metrics.effectiveSideRailWidthDp + railSplitterOffsetDp).dp.roundToPx()
            }
        }
    }
    val widthPx = with(density) {
        when (settings.handMode) {
            DeckHandMode.SPLIT ->
                (
                    metrics.screenWidthDp -
                        metrics.effectiveLeftWidthDp -
                        metrics.effectiveRightWidthDp -
                        metrics.splitterTotalDp
                    ).coerceAtLeast(120f).dp.roundToPx()
            DeckHandMode.LEFT_ONE_HANDED, DeckHandMode.RIGHT_ONE_HANDED ->
                (
                    metrics.screenWidthDp -
                        metrics.effectiveOneHandedWidthDp -
                        metrics.oneHandedSplitterTotalDp -
                        metrics.effectiveSideRailWidthDp
                    ).coerceAtLeast(120f).dp.roundToPx()
        }
    }
    return leftPx to widthPx
}

private fun resolveFallbackStrikeAnchor(
    settings: AppSettings,
    anchors: DeckOverlayAnchorState,
    metrics: DeckViewportMetrics,
    density: Density
): FingerStrikeAnchor {
    val fallbackX = with(density) {
        if (metrics.isPortraitLayout || metrics.isDualScreenDeckOnly) {
            metrics.containerWidthPx * 0.5f
        } else {
            when (settings.handMode) {
                DeckHandMode.RIGHT_ONE_HANDED ->
                    metrics.containerWidthPx - (metrics.effectiveOneHandedWidthDp * 0.5f).dp.toPx()
                DeckHandMode.LEFT_ONE_HANDED ->
                    (metrics.effectiveOneHandedWidthDp * 0.5f).dp.toPx()
                DeckHandMode.SPLIT ->
                    (metrics.effectiveLeftWidthDp * 0.55f).dp.toPx()
            }
        }
    }
    val fallbackKeyTopY = with(density) {
        val liftFromBottomDp = when {
            metrics.isDualScreenDeckOnly ->
                metrics.dualScreenDockHeightDp + metrics.dualScreenKeypadHeightDp * 0.65f
            metrics.isPortraitLayout ->
                metrics.effectiveBottomPaddingDp +
                    metrics.effectiveBottomDockHeightDp +
                    resolvePortraitDeckStackHeightDp(metrics)
            else ->
                metrics.effectiveBottomPaddingDp +
                    metrics.effectiveBottomDockHeightDp +
                    metrics.effectiveKeypadHeightDp * 0.65f
        }
        (metrics.containerHeightPx - liftFromBottomDp.dp.toPx()).coerceAtLeast(80f)
    }
    val fallbackKeyHeightPx = with(density) { 46.dp.toPx() }
    return FingerStrikeAnchor(
        anchorXPx = fallbackX,
        keyTopYPx = fallbackKeyTopY,
        keyBottomYPx = fallbackKeyTopY + fallbackKeyHeightPx,
        strikeSeq = anchors.strikeCounter
    )
}
