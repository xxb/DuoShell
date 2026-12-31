/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import dev.duoime.engine.lite.CandidateRowLayout
import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.terminal.TerminalCursorAnchor

/**
 * Smart-hiding, cursor-following (or free-dragging) Chinese candidate overlay over the center terminal:
 * - Renders ONLY when [imeSnapshot.hasPreEdit] is true (0% terminal occlusion when idle or typing English).
 * - Automatically follows the live terminal cursor when [cursorFollowEnabled] is active and the terminal
 *   cursor is visible at live bottom, flipping above the cursor line near the bottom edge; falls back to
 *   user-draggable normalized anchor (`savedNormX`, `savedNormY`) when pinned or when TUI hides cursor.
 * - Fixed 2-row × 5-column (`10`-candidate) display with adaptive compact height clamping on short
 *   landscape panes so the bar never overflows the viewport or covers the active cursor line.
 */
@Suppress("LongParameterList")
@Composable
fun FloatingCandidateBar(
    imeSnapshot: LiteEngineSnapshot,
    chineseBadge: String,
    containerWidthPx: Int,
    containerHeightPx: Int,
    savedNormX: Float,
    savedNormY: Float,
    cursorFollowEnabled: Boolean = true,
    asciiBypassActive: Boolean = false,
    @Suppress("UNUSED_PARAMETER") compactSingleRow: Boolean = false,
    terminalCursorAnchor: TerminalCursorAnchor? = null,
    terminalPaneLeftPx: Int = 0,
    terminalPaneTopPx: Int = 0,
    terminalPaneWidthPx: Int = containerWidthPx,
    onSaveNormalizedPosition: (Float, Float) -> Unit,
    onToggleCursorFollow: () -> Unit = {},
    onDisableCursorFollowOnDrag: () -> Unit = {},
    onSelectCandidate: (Int) -> Unit,
    onSelectSyllableFilter: (String?) -> Unit = {},
    onUnlockSyllablesFrom: (Int) -> Unit = {},
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
    onToggleExpanded: () -> Unit = {},
    onBackspacePreEdit: () -> Unit = {},
    onToggleScheme: () -> Unit,
    onToggleVariant: () -> Unit,
    onClearPreEdit: () -> Unit,
    onUpdateCandidateRowWidthBudget: (Float?, Float?) -> Unit = { _, _ -> },
    onBoundsChanged: ((IntRect?) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val currentOnBoundsChanged by rememberUpdatedState(onBoundsChanged)
    if (!imeSnapshot.hasPreEdit && !asciiBypassActive) {
        LaunchedEffect(Unit) {
            currentOnBoundsChanged?.invoke(null)
        }
        return
    }
    DisposableEffect(Unit) {
        onDispose {
            currentOnBoundsChanged?.invoke(null)
        }
    }

    val themeStyle = CandidateBarThemeStyle(
        visualTheme = LocalDeckVisualTheme.current,
        intensity = LocalNeonGlassIntensity.current
    )
    val activeCursorAnchor = terminalCursorAnchor?.takeIf {
        cursorFollowEnabled && it.cursorVisible && !it.scrolledUp
    }
    val hasT9Syllables =
        imeSnapshot.lockedT9Syllables.isNotEmpty() || imeSnapshot.t9SyllableOptions.isNotEmpty()
    val dims = rememberCandidateBarDimensions(
        containerWidthPx = containerWidthPx,
        containerHeightPx = containerHeightPx,
        activeCursorAnchor = activeCursorAnchor,
        paneTopPx = terminalPaneTopPx,
        hasT9Syllables = hasT9Syllables,
        rowCount = imeSnapshot.windowRows
    )
    val dragHost = rememberCandidateBarDragHost(
        dims = dims,
        placementInputs = CandidateBarPlacementInputs(
            activeCursorAnchor = activeCursorAnchor,
            paneLeftPx = terminalPaneLeftPx,
            paneTopPx = terminalPaneTopPx,
            paneWidthPx = terminalPaneWidthPx,
            savedNormX = savedNormX,
            savedNormY = savedNormY,
            containerWidthPx = containerWidthPx,
            containerHeightPx = containerHeightPx,
            marginPx = dims.marginPx,
            verticalGapPx = dims.cursorVerticalGapPx,
            cursorFollowEnabled = cursorFollowEnabled,
            onSaveNormalizedPosition = onSaveNormalizedPosition,
            onDisableCursorFollowOnDrag = onDisableCursorFollowOnDrag
        ),
        onBoundsChanged = { rect -> currentOnBoundsChanged?.invoke(rect) }
    )
    val gridWidthDp = (dims.targetPillWidthDp.value - 20f).coerceAtLeast(180f)
    val fontScale = LocalDensity.current.fontScale
    val maxRowUnits = CandidateRowLayout.resolveMaxRowUnits(
        availableWidthDp = gridWidthDp,
        typographyScale = dims.layoutMetrics.typographyScale,
        fontScale = fontScale
    )
    LaunchedEffect(maxRowUnits, imeSnapshot.isExpandedWindow) {
        if (imeSnapshot.isExpandedWindow) {
            onUpdateCandidateRowWidthBudget(null, maxRowUnits)
        } else {
            onUpdateCandidateRowWidthBudget(maxRowUnits, null)
        }
    }
    val contentModel = rememberCandidateBarContentModel(
        imeSnapshot = imeSnapshot,
        chineseBadge = chineseBadge,
        cursorFollowEnabled = cursorFollowEnabled,
        gridWidthDp = gridWidthDp,
        typographyScale = dims.layoutMetrics.typographyScale,
        fontScale = fontScale
    )
    val callbacks = CandidateBarCallbacks(
        onToggleCursorFollow = onToggleCursorFollow,
        onSelectCandidate = onSelectCandidate,
        onSelectSyllableFilter = onSelectSyllableFilter,
        onUnlockSyllablesFrom = onUnlockSyllablesFrom,
        onPrevPage = onPrevPage,
        onNextPage = onNextPage,
        onToggleExpanded = onToggleExpanded,
        onBackspacePreEdit = onBackspacePreEdit,
        onToggleScheme = onToggleScheme,
        onToggleVariant = onToggleVariant,
        onClearPreEdit = onClearPreEdit
    )
    val cardPalette = resolveCandidateBarCardPalette(themeStyle = themeStyle, isDragging = dragHost.isDragging)

    if (!imeSnapshot.hasPreEdit && asciiBypassActive) {
        Surface(
            modifier = modifier.candidateBarPositionedLayout(dragHost),
            shape = RoundedCornerShape(10.dp),
            color = Color.Transparent,
            shadowElevation = cardPalette.shadowElevation
        ) {
            DockedAsciiBypassIndicatorChip(
                chineseBadge = chineseBadge,
                compactHeight = false,
                onCancel = onClearPreEdit
            )
        }
        return
    }

    Surface(
        modifier = modifier
            .candidateBarPositionedLayout(dragHost)
            .width(dims.targetPillWidthDp),
        shape = RoundedCornerShape(cardPalette.cardCorner),
        color = Color.Transparent,
        shadowElevation = cardPalette.shadowElevation
    ) {
        CandidateBarBodyCard(
            contentModel = contentModel,
            callbacks = callbacks,
            dragHost = dragHost,
            dims = dims,
            themeStyle = themeStyle
        )
    }
}

@Suppress("LongParameterList")
@Composable
private fun rememberCandidateBarDimensions(
    containerWidthPx: Int,
    containerHeightPx: Int,
    activeCursorAnchor: TerminalCursorAnchor?,
    paneTopPx: Int,
    hasT9Syllables: Boolean,
    rowCount: Int = 1
): CandidateBarDimensions {
    val density = LocalDensity.current
    return remember(
        density,
        containerWidthPx,
        containerHeightPx,
        activeCursorAnchor,
        paneTopPx,
        hasT9Syllables,
        rowCount
    ) {
        with(density) {
            val marginPx = 10.dp.roundToPx()
            val cursorVerticalGapPx = 6.dp.roundToPx()
            val availableWidthDp = (containerWidthPx - marginPx * 2).coerceAtLeast(220).toDp()
            val targetPillWidthDp = (containerWidthPx * 0.56f).toDp()
                .coerceIn(390.dp, 640.dp)
                .coerceAtMost(availableWidthDp)
            val layoutMetrics = FloatingCandidatePlacement.resolveCandidateBarLayoutMetrics(
                containerHeightPx = containerHeightPx,
                density = density.density,
                activeCursorAnchor = activeCursorAnchor,
                paneTopPx = paneTopPx,
                marginPx = marginPx,
                verticalGapPx = cursorVerticalGapPx,
                hasT9Syllables = hasT9Syllables,
                rowCount = rowCount
            )
            CandidateBarDimensions(
                marginPx = marginPx,
                cursorVerticalGapPx = cursorVerticalGapPx,
                targetPillWidthDp = targetPillWidthDp,
                swipePageThresholdPx = 40.dp.toPx(),
                initialWidthPx = 480.dp.roundToPx(),
                initialHeightPx = layoutMetrics.estimatedTotalHeightDp.dp.roundToPx(),
                layoutMetrics = layoutMetrics
            )
        }
    }
}

@Composable
private fun rememberCandidateBarDragHost(
    dims: CandidateBarDimensions,
    placementInputs: CandidateBarPlacementInputs,
    onBoundsChanged: (IntRect) -> Unit
): CandidateBarDragHostState {
    val host = remember {
        CandidateBarDragHostState(
            initialWidthPx = dims.initialWidthPx,
            initialHeightPx = dims.initialHeightPx
        )
    }
    host.latestInputs = placementInputs

    val displayOffset = FloatingCandidatePlacement.resolveDisplayOffsetPx(
        isDragging = host.isDragging,
        dragX = host.dragX,
        dragY = host.dragY,
        activeCursorAnchor = placementInputs.activeCursorAnchor,
        paneLeftPx = placementInputs.paneLeftPx,
        paneTopPx = placementInputs.paneTopPx,
        paneWidthPx = placementInputs.paneWidthPx,
        savedNormX = placementInputs.savedNormX,
        savedNormY = placementInputs.savedNormY,
        containerWidthPx = placementInputs.containerWidthPx,
        containerHeightPx = placementInputs.containerHeightPx,
        pillWidthPx = host.pillWidthPx,
        pillHeightPx = host.pillHeightPx,
        marginPx = placementInputs.marginPx,
        verticalGapPx = placementInputs.verticalGapPx
    )
    host.latestDisplayOffset = displayOffset

    LaunchedEffect(displayOffset, host.isDragging) {
        if (!host.isDragging) {
            host.dragX = displayOffset.x.toFloat()
            host.dragY = displayOffset.y.toFloat()
        }
    }
    val currentOnBoundsChanged by rememberUpdatedState(onBoundsChanged)
    LaunchedEffect(displayOffset, host.pillWidthPx, host.pillHeightPx) {
        currentOnBoundsChanged(
            IntRect(
                left = displayOffset.x,
                top = displayOffset.y,
                right = displayOffset.x + host.pillWidthPx,
                bottom = displayOffset.y + host.pillHeightPx
            )
        )
    }
    return host
}

@Suppress("LongParameterList")
@Composable
private fun rememberCandidateBarContentModel(
    imeSnapshot: LiteEngineSnapshot,
    chineseBadge: String,
    cursorFollowEnabled: Boolean,
    gridWidthDp: Float,
    typographyScale: Float,
    fontScale: Float
): CandidateBarContentModel {
    val isExpanded = imeSnapshot.isExpandedWindow
    val showBadges = imeSnapshot.mode != LiteSchemaMode.T9_PINYIN
    val rowSlots = remember(imeSnapshot, isExpanded, gridWidthDp, typographyScale, fontScale, showBadges) {
        if (isExpanded) {
            CandidatePageGrid.buildExpandedFourRowSlots(
                snapshot = imeSnapshot,
                availableWidthDp = gridWidthDp,
                typographyScale = typographyScale,
                fontScale = fontScale,
                showBadges = showBadges
            )
        } else {
            listOf(
                CandidatePageGrid.buildSingleRowSlots(
                    snapshot = imeSnapshot,
                    availableWidthDp = gridWidthDp,
                    typographyScale = typographyScale,
                    fontScale = fontScale,
                    showBadges = showBadges
                )
            )
        }
    }
    val pageLabel = "${imeSnapshot.candidatePage + 1}/${imeSnapshot.totalPages.coerceAtLeast(1)}"
    return CandidateBarContentModel(
        imeSnapshot = imeSnapshot,
        chineseBadge = chineseBadge,
        cursorFollowEnabled = cursorFollowEnabled,
        paging = CandidateBarPagingInfo(
            hasPrev = imeSnapshot.hasPrevPage,
            hasNext = imeSnapshot.hasNextPage,
            pageLabel = pageLabel
        ),
        isExpanded = isExpanded,
        rowSlots = rowSlots,
        gridWidthDp = gridWidthDp
    )
}

private fun Modifier.candidateBarPositionedLayout(host: CandidateBarDragHostState): Modifier = this.layout {
        measurable,
        constraints
    ->
    val placeable = measurable.measure(constraints)
    val w = placeable.width
    val h = placeable.height
    if (w > 0 && host.pillWidthPx != w) host.pillWidthPx = w
    if (h > 0 && host.pillHeightPx != h) host.pillHeightPx = h
    layout(w, h) {
        val inputs = host.latestInputs
        if (inputs != null) {
            val liveOffset = FloatingCandidatePlacement.resolveDisplayOffsetPx(
                isDragging = host.isDragging,
                dragX = host.dragX,
                dragY = host.dragY,
                activeCursorAnchor = inputs.activeCursorAnchor,
                paneLeftPx = inputs.paneLeftPx,
                paneTopPx = inputs.paneTopPx,
                paneWidthPx = inputs.paneWidthPx,
                savedNormX = inputs.savedNormX,
                savedNormY = inputs.savedNormY,
                containerWidthPx = inputs.containerWidthPx,
                containerHeightPx = inputs.containerHeightPx,
                pillWidthPx = if (w > 0) w else host.pillWidthPx,
                pillHeightPx = if (h > 0) h else host.pillHeightPx,
                marginPx = inputs.marginPx,
                verticalGapPx = inputs.verticalGapPx
            )
            placeable.placeWithLayer(liveOffset.x, liveOffset.y)
        } else {
            placeable.placeWithLayer(0, 0)
        }
    }
}
