/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DeckProportionConstraints
import dev.duoshell.app.ui.components.FingerStrikeAnchor
import dev.duoshell.terminal.InlineImePreEdit

@Immutable
data class FingerCloudGeometry(
    val anchor: FingerStrikeAnchor,
    val terminalPaneLeftPx: Int,
    val terminalPaneWidthPx: Int,
    val keypadTopYPx: Int,
    val bottomClearancePx: Int,
    val maxBubbleWidthDp: Float,
    val stackedVerticalDeck: Boolean = false
)

fun resolveInlinePreEdit(candidateCursorFollow: Boolean, imeSnapshot: LiteEngineSnapshot): InlineImePreEdit? {
    if (!candidateCursorFollow || !imeSnapshot.hasPreEdit) return null
    return InlineImePreEdit(
        primaryText = imeSnapshot.highlightedCandidate?.text.orEmpty(),
        formattedPinyin = imeSnapshot.formattedPreEdit
    )
}

private fun resolvePortraitDeckStackHeightDp(metrics: DeckViewportMetrics): Float {
    val stepperDp = if (metrics.portraitShowStepper) DeckProportionConstraints.PORTRAIT_STEPPER_HEIGHT_DP else 0f
    return metrics.portraitKeypadHeightDp +
        metrics.portraitAuxOverheadDp +
        metrics.portraitBayHeightDp +
        stepperDp
}

fun resolveFingerCloudGeometry(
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
): Pair<Int, Int> = when {
    metrics.isPortraitLayout || metrics.isDualScreenDeckOnly -> 0 to metrics.containerWidthPx
    anchors.terminalPaneWidthPx > 0 -> anchors.terminalPaneLeftPx to anchors.terminalPaneWidthPx
    else -> computeFallbackCloudTerminalBoundsPx(settings, metrics, density)
}

private fun computeFallbackCloudTerminalBoundsPx(
    settings: AppSettings,
    metrics: DeckViewportMetrics,
    density: Density
): Pair<Int, Int> {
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
