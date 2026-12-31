/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DeckProportionConstraints
import dev.duoshell.app.settings.resolveActiveInputScenario
import dev.duoshell.app.ui.i18n.AppStrings
import kotlin.math.roundToInt

fun resolveDeckStretchSummary(
    settings: AppSettings,
    imeMode: LiteSchemaMode,
    fnActive: Boolean,
    metrics: DeckViewportMetrics,
    strings: AppStrings? = null
): String {
    val scenario = resolveActiveInputScenario(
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

fun adjustSplitLeftDeckWidth(current: AppSettings, deltaDp: Float, screenWidthDp: Float): AppSettings {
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

fun adjustSplitRightDeckWidth(current: AppSettings, deltaDp: Float, screenWidthDp: Float): AppSettings {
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

fun adjustOneHandedDeckWidth(current: AppSettings, deltaDp: Float, screenWidthDp: Float): AppSettings {
    val bounds = resolveOneHandedWidthMetrics(current, screenWidthDp)
    val nextW = (bounds.effectiveOneHandedWidthDp + deltaDp).coerceIn(
        DeckProportionConstraints.MIN_ONE_HANDED_DECK_WIDTH_DP,
        bounds.maxOneHandedWidthDp
    )
    return current.copy(oneHandedDeckWidthDp = nextW)
}

fun adjustOneHandedSideRailWidth(current: AppSettings, deltaDp: Float, screenWidthDp: Float): AppSettings {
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

fun applyOneHandedSideRailSplitterDrag(current: AppSettings, dxDp: Float, screenWidthDp: Float): AppSettings {
    val signedDeltaDp = when (current.handMode) {
        DeckHandMode.LEFT_ONE_HANDED -> -dxDp
        DeckHandMode.RIGHT_ONE_HANDED -> dxDp
        DeckHandMode.SPLIT -> 0f
    }
    if (signedDeltaDp == 0f) return current
    return adjustOneHandedSideRailWidth(current, signedDeltaDp, screenWidthDp)
}

fun adjustBottomPadding(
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

fun adjustKeypadHeight(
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

fun adjustPortraitKeypadHeight(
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
