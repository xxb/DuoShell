/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.duoime.engine.lite.CandidateRowLayout
import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.ui.DeckCandidateActions
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity

/**
 * Dynamically scales the top T9 syllable strip height inside the 4-row expanded candidate panel so
 * syllable pills remain comfortable to tap when vertical space permits.
 */
internal fun resolveExpandedSyllableChipHeightDp(containerHeightDp: Float): Float = when {
    !containerHeightDp.isFinite() || containerHeightDp >= 240f -> 44f
    containerHeightDp >= 190f -> 40f
    else -> 36f
}

/**
 * Temporary 4-row × 5-column expanded candidate overlay rendered directly over the main keypad
 * when the user taps `▾`, allowing 20 candidates per page while keeping aux arrows unobstructed.
 */
@Composable
internal fun CandidateExpandedFourRowGrid(
    imeSnapshot: LiteEngineSnapshot,
    callbacks: DeckCandidateActions,
    modifier: Modifier = Modifier
) {
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val themeStyle = CandidateBarThemeStyle(visualTheme = visualTheme, intensity = intensity)
    val palette = resolveCandidateBarCardPalette(themeStyle = themeStyle, isDragging = false)
    val showNumberBadges = imeSnapshot.mode != LiteSchemaMode.T9_PINYIN
    val hasT9Syllables =
        imeSnapshot.lockedT9Syllables.isNotEmpty() || imeSnapshot.t9SyllableOptions.isNotEmpty()
    val touchSwallow = remember { MutableInteractionSource() }
    val density = LocalDensity.current
    val swipeThresholdPx = with(density) { 40.dp.toPx() }
    val latestSwipePaging = rememberUpdatedState(
        SwipePagingSnapshot(
            hasPrev = imeSnapshot.hasPrevPage,
            hasNext = imeSnapshot.hasNextPage,
            thresholdPx = swipeThresholdPx,
            onPrev = callbacks.onPrevPage,
            onNext = callbacks.onNextPage
        )
    )

    val edgeHPadDp = 9.dp
    val edgeVPadDp = 7.dp
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clickable(interactionSource = touchSwallow, indication = null, onClick = {})
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .padding(horizontal = 3.dp, vertical = 2.dp)
                .clip(RoundedCornerShape(palette.cardCorner))
                .liquidGlassPanel(
                    visualTheme = themeStyle.visualTheme,
                    intensity = themeStyle.intensity,
                    cornerRadius = palette.cardCorner,
                    classicFill = palette.classicFill,
                    classicBorder = palette.classicBorder,
                    glassFill = palette.glassFill,
                    topLeftRim = palette.topLeftRim,
                    bottomRightRim = palette.bottomRightRim,
                    topSheenAlpha = 0.14f,
                    ambientAuroraOverlay = themeStyle.isGlass,
                    strokeWidthDp = 1.25.dp
                )
        )
        val innerHeightDp = (maxHeight.value - edgeVPadDp.value * 2f).coerceAtLeast(1f)
        val syllableChipHeightDp = resolveExpandedSyllableChipHeightDp(innerHeightDp).dp
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            if (hasT9Syllables) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = edgeHPadDp, end = edgeHPadDp, top = edgeVPadDp, bottom = 2.5.dp)
                ) {
                    T9SyllableFilterRow(
                        state = T9SyllableFilterState(
                            lockedSyllables = imeSnapshot.lockedT9Syllables,
                            nextSyllables = imeSnapshot.t9SyllableOptions,
                            chipHeightDp = syllableChipHeightDp
                        ),
                        themeStyle = themeStyle,
                        onUnlockSyllablesFrom = callbacks.onUnlockSyllablesFrom,
                        onSelectSyllable = callbacks.onSelectSyllableFilter
                    )
                }
            }
            ExpandedFourRowCandidateBody(
                imeSnapshot = imeSnapshot,
                showNumberBadges = showNumberBadges,
                hasT9Syllables = hasT9Syllables,
                edgeHPadDp = edgeHPadDp,
                edgeVPadDp = edgeVPadDp,
                themeStyle = themeStyle,
                swipePaging = latestSwipePaging,
                callbacks = callbacks,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            )
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun ExpandedFourRowCandidateBody(
    imeSnapshot: LiteEngineSnapshot,
    showNumberBadges: Boolean,
    hasT9Syllables: Boolean,
    edgeHPadDp: androidx.compose.ui.unit.Dp,
    edgeVPadDp: androidx.compose.ui.unit.Dp,
    themeStyle: CandidateBarThemeStyle,
    swipePaging: androidx.compose.runtime.State<SwipePagingSnapshot>,
    callbacks: DeckCandidateActions,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(
        modifier = modifier.candidateGridHorizontalPageSwipe(swipePaging)
    ) {
        val gridWidthDp = (maxWidth.value - edgeHPadDp.value * 2f).coerceAtLeast(1f)
        val fontScale = LocalDensity.current.fontScale
        val rowGapDp = 4.dp
        val halfRowGapDp = rowGapDp * 0.5f
        val topOuterPadDp = if (hasT9Syllables) 2.5.dp else edgeVPadDp
        val rowCount = CandidatePageGrid.EXPANDED_WINDOW_ROWS
        val usableHeightDp = (
            maxHeight - topOuterPadDp - edgeVPadDp - rowGapDp * (rowCount - 1)
            ).coerceAtLeast(24.dp * rowCount)
        val rowHeightDp = (usableHeightDp / rowCount).coerceIn(24.dp, 54.dp)
        val scale = if (rowHeightDp < 36.dp) 0.80f else 0.92f
        val expandedMaxUnits = CandidateRowLayout.resolveMaxRowUnits(
            availableWidthDp = gridWidthDp,
            typographyScale = scale,
            fontScale = fontScale
        )
        LaunchedEffect(expandedMaxUnits) {
            callbacks.onUpdateCandidateRowWidthBudget(null, expandedMaxUnits)
        }
        val fourRows = remember(imeSnapshot, gridWidthDp, scale, fontScale, showNumberBadges) {
            CandidatePageGrid.buildExpandedFourRowSlots(
                snapshot = imeSnapshot,
                availableWidthDp = gridWidthDp,
                typographyScale = scale,
                fontScale = fontScale,
                showBadges = showNumberBadges
            )
        }
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(0.dp, Alignment.CenterVertically)
        ) {
            val lastRowIdx = fourRows.lastIndex
            fourRows.forEachIndexed { rowIdx, slots ->
                val rowStyle = CandidateRowStyle(
                    showNumberBadges = showNumberBadges,
                    rowHeightDp = rowHeightDp,
                    typographyScale = scale,
                    topHitPadDp = if (rowIdx == 0) topOuterPadDp else halfRowGapDp,
                    bottomHitPadDp = if (rowIdx == lastRowIdx) edgeVPadDp else halfRowGapDp,
                    startEdgeHitPadDp = edgeHPadDp,
                    endEdgeHitPadDp = edgeHPadDp,
                    availableRowWidthDp = gridWidthDp
                )
                CandidateRowView(
                    slots = slots,
                    themeStyle = themeStyle,
                    rowStyle = rowStyle,
                    onSelectCandidate = callbacks.onSelectCandidate
                )
            }
        }
    }
}
