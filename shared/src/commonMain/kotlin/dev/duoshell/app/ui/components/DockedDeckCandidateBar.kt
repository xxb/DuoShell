/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoime.engine.lite.CandidateRowLayout
import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.ui.DeckCandidateActions
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity

const val DOCKED_STRIP_OUTER_H_PAD_DP = 3f
const val DOCKED_STRIP_INNER_H_PAD_DP = 5f
const val DOCKED_STRIP_OUTER_V_PAD_DP = 2f
const val DOCKED_STRIP_INNER_V_PAD_DP = 2f

/**
 * Routes pre-edit / ASCII-bypass state cleanly to either the expanded header, the single-row
 * 5-slot candidate strip, or the ASCII bypass chip inside a fixed single-row container.
 */
@Composable
fun DockedCandidateStripSlot(
    imeSnapshot: LiteEngineSnapshot,
    modifiers: ModifierIndicatorState,
    callbacks: DeckCandidateActions,
    modifier: Modifier = Modifier,
    extraBottomHitPadDp: Dp = 0.dp
) {
    if (!imeSnapshot.hasPreEdit && !modifiers.asciiBypassActive) return
    if (!imeSnapshot.hasPreEdit) {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.CenterStart
        ) {
            DockedAsciiBypassIndicatorChip(
                chineseBadge = modifiers.chineseBadge,
                compactHeight = true,
                onCancel = callbacks.onClearPreEdit
            )
        }
        return
    }
    if (imeSnapshot.isExpandedWindow) {
        DockedCandidateExpandedHeader(
            imeSnapshot = imeSnapshot,
            modifiers = modifiers,
            callbacks = callbacks,
            modifier = modifier
        )
    } else {
        DockedCandidateSingleRowStrip(
            imeSnapshot = imeSnapshot,
            modifiers = modifiers,
            callbacks = callbacks,
            modifier = modifier,
            extraBottomHitPadDp = extraBottomHitPadDp
        )
    }
}

/**
 * Splits available vertical height around the visual docked candidate chips into top and bottom
 * invisible hit-padding bands so card margins, inter-row slack, and any extra downward overhang
 * become clickable without shifting the visual chips.
 */
fun resolveDockedCandidateVerticalHitPadsDp(
    availableHeightDp: Float,
    visualRowHeightDp: Float,
    baseBottomInsetDp: Float = DOCKED_STRIP_OUTER_V_PAD_DP + DOCKED_STRIP_INNER_V_PAD_DP,
    extraBottomOverhangDp: Float = 0f
): Pair<Float, Float> {
    val totalSlack = (availableHeightDp - visualRowHeightDp).coerceAtLeast(0f)
    if (totalSlack <= 0f) return 0f to 0f
    val reservedBottom = (baseBottomInsetDp.coerceAtLeast(0f) + extraBottomOverhangDp.coerceAtLeast(0f))
        .coerceAtMost(totalSlack)
    val remainingSlack = (totalSlack - reservedBottom).coerceAtLeast(0f)
    val topPad = remainingSlack * 0.5f
    val bottomPad = reservedBottom + (remainingSlack - topPad)
    return topPad to bottomPad
}

/**
 * Single-row 5-candidate IME strip occupying a single aux/control row height (~48dp)
 * so directional arrow keys below it remain 100% uncovered and clickable.
 */
@Composable
fun DockedCandidateSingleRowStrip(
    imeSnapshot: LiteEngineSnapshot,
    modifiers: ModifierIndicatorState,
    callbacks: DeckCandidateActions,
    modifier: Modifier = Modifier,
    extraBottomHitPadDp: Dp = 0.dp
) {
    val asciiBypassActive = modifiers.asciiBypassActive
    val chineseBadge = modifiers.chineseBadge
    if (!imeSnapshot.hasPreEdit && !asciiBypassActive) return
    if (!imeSnapshot.hasPreEdit && asciiBypassActive) {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.CenterStart
        ) {
            DockedAsciiBypassIndicatorChip(
                chineseBadge = chineseBadge,
                compactHeight = true,
                onCancel = callbacks.onClearPreEdit
            )
        }
        return
    }

    val themeStyle = CandidateBarThemeStyle(
        visualTheme = LocalDeckVisualTheme.current,
        intensity = LocalNeonGlassIntensity.current
    )
    val palette = resolveCandidateBarCardPalette(themeStyle = themeStyle, isDragging = false)
    val showNumberBadges = imeSnapshot.mode != LiteSchemaMode.T9_PINYIN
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
    val edgeHPadDp = (DOCKED_STRIP_OUTER_H_PAD_DP + DOCKED_STRIP_INNER_H_PAD_DP).dp
    val edgeVPadDp = (DOCKED_STRIP_OUTER_V_PAD_DP + DOCKED_STRIP_INNER_V_PAD_DP).dp
    val safeExtraBottomDp = extraBottomHitPadDp.coerceAtLeast(0.dp)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clickable(interactionSource = touchSwallow, indication = null, onClick = {})
    ) {
        DockedSingleRowCardBackdrop(
            themeStyle = themeStyle,
            palette = palette,
            extraBottomPadDp = safeExtraBottomDp
        )
        val innerWidthDp = (maxWidth - edgeHPadDp * 2).coerceAtLeast(1.dp)
        val innerHeightDp = (maxHeight - edgeVPadDp * 2 - safeExtraBottomDp).coerceAtLeast(1.dp)
        val compactWidth = innerWidthDp < 460.dp
        val compactHeight = innerHeightDp < 54.dp
        val pinyinStripHeightDp = if (compactHeight) 14.dp else 18.dp
        val stripRowHeightDp = (innerHeightDp - pinyinStripHeightDp - 5.dp).coerceIn(26.dp, 40.dp)
        val pillHeightDp = stripRowHeightDp.coerceIn(24.dp, 36.dp)
        val typoScale = if (compactWidth) 0.78f else 0.88f
        val halfActionGapDp = (if (compactWidth) 3.dp else 5.dp) * 0.5f
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            DockedSingleRowPinyinHeader(
                formattedPreEdit = imeSnapshot.formattedPreEdit,
                preEditColor = palette.preEditColor,
                compactHeight = compactHeight,
                pinyinStripHeightDp = pinyinStripHeightDp,
                edgeHPadDp = edgeHPadDp,
                edgeVPadDp = edgeVPadDp,
                onToggleExpanded = callbacks.onToggleExpanded
            )
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                DockedSingleRowCandidateArea(
                    imeSnapshot = imeSnapshot,
                    themeStyle = themeStyle,
                    swipePaging = latestSwipePaging,
                    areaSpec = SingleRowCandidateAreaSpec(
                        stripRowHeightDp = stripRowHeightDp,
                        typoScale = typoScale,
                        showNumberBadges = showNumberBadges,
                        startEdgeHitPadDp = edgeHPadDp,
                        endEdgeHitPadDp = halfActionGapDp,
                        extraBottomOverhangDp = safeExtraBottomDp
                    ),
                    callbacks = callbacks
                )
                SingleRowStripActions(
                    compactWidth = compactWidth,
                    pillHeightDp = pillHeightDp,
                    startHitPadDp = halfActionGapDp,
                    endHitPadDp = edgeHPadDp,
                    extraBottomOverhangDp = safeExtraBottomDp,
                    themeStyle = themeStyle,
                    callbacks = callbacks
                )
            }
        }
    }
}

@Composable
private fun BoxScope.DockedSingleRowCardBackdrop(
    themeStyle: CandidateBarThemeStyle,
    palette: CandidateBarCardPalette,
    extraBottomPadDp: Dp
) {
    Box(
        modifier = Modifier
            .matchParentSize()
            .padding(
                start = DOCKED_STRIP_OUTER_H_PAD_DP.dp,
                end = DOCKED_STRIP_OUTER_H_PAD_DP.dp,
                top = DOCKED_STRIP_OUTER_V_PAD_DP.dp,
                bottom = DOCKED_STRIP_OUTER_V_PAD_DP.dp + extraBottomPadDp
            )
            .clip(RoundedCornerShape(10.dp))
            .liquidGlassPanel(
                visualTheme = themeStyle.visualTheme,
                intensity = themeStyle.intensity,
                cornerRadius = 10.dp,
                classicFill = palette.classicFill,
                classicBorder = palette.classicBorder,
                glassFill = palette.glassFill,
                topLeftRim = palette.topLeftRim,
                bottomRightRim = palette.bottomRightRim,
                topSheenAlpha = 0.14f,
                ambientAuroraOverlay = themeStyle.isGlass,
                strokeWidthDp = 1.1.dp
            )
    )
}

@Suppress("LongParameterList")
@Composable
private fun DockedSingleRowPinyinHeader(
    formattedPreEdit: String,
    preEditColor: Color,
    compactHeight: Boolean,
    pinyinStripHeightDp: Dp,
    edgeHPadDp: Dp,
    edgeVPadDp: Dp,
    onToggleExpanded: () -> Unit
) {
    val preEditScroll = rememberScrollState()
    LaunchedEffect(formattedPreEdit) {
        preEditScroll.scrollTo(preEditScroll.maxValue)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggleExpanded)
            .padding(start = edgeHPadDp, end = edgeHPadDp, top = edgeVPadDp)
            .height(pinyinStripHeightDp)
            .horizontalScroll(preEditScroll)
            .padding(horizontal = 2.dp)
    ) {
        Text(
            text = formattedPreEdit,
            color = preEditColor,
            fontSize = if (compactHeight) 10.5.sp else 12.sp,
            lineHeight = if (compactHeight) 12.sp else 14.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Immutable
private data class SingleRowCandidateAreaSpec(
    val stripRowHeightDp: Dp,
    val typoScale: Float,
    val showNumberBadges: Boolean,
    val startEdgeHitPadDp: Dp,
    val endEdgeHitPadDp: Dp,
    val extraBottomOverhangDp: Dp
)

@Composable
private fun RowScope.DockedSingleRowCandidateArea(
    imeSnapshot: LiteEngineSnapshot,
    themeStyle: CandidateBarThemeStyle,
    swipePaging: State<SwipePagingSnapshot>,
    areaSpec: SingleRowCandidateAreaSpec,
    callbacks: DeckCandidateActions
) {
    BoxWithConstraints(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .candidateGridHorizontalPageSwipe(swipePaging),
        contentAlignment = Alignment.Center
    ) {
        val candAreaWidthDp = (
            maxWidth.value - areaSpec.startEdgeHitPadDp.value - areaSpec.endEdgeHitPadDp.value
            ).coerceAtLeast(1f)
        val fontScale = LocalDensity.current.fontScale
        val maxRowUnits = CandidateRowLayout.resolveMaxRowUnits(
            availableWidthDp = candAreaWidthDp,
            typographyScale = areaSpec.typoScale,
            fontScale = fontScale
        )
        LaunchedEffect(maxRowUnits) {
            callbacks.onUpdateCandidateRowWidthBudget(maxRowUnits, null)
        }
        val slots = remember(
            imeSnapshot,
            candAreaWidthDp,
            areaSpec.typoScale,
            fontScale,
            areaSpec.showNumberBadges
        ) {
            CandidatePageGrid.buildSingleRowSlots(
                snapshot = imeSnapshot,
                availableWidthDp = candAreaWidthDp,
                typographyScale = areaSpec.typoScale,
                fontScale = fontScale,
                showBadges = areaSpec.showNumberBadges
            )
        }
        val effectiveVisualHeightDp = areaSpec.stripRowHeightDp.value.coerceAtMost(maxHeight.value)
        val (topHitPad, bottomHitPad) = resolveDockedCandidateVerticalHitPadsDp(
            availableHeightDp = maxHeight.value,
            visualRowHeightDp = effectiveVisualHeightDp,
            extraBottomOverhangDp = areaSpec.extraBottomOverhangDp.value
        )
        val rowStyle = CandidateRowStyle(
            showNumberBadges = areaSpec.showNumberBadges,
            rowHeightDp = effectiveVisualHeightDp.dp,
            typographyScale = areaSpec.typoScale,
            topHitPadDp = topHitPad.dp,
            bottomHitPadDp = bottomHitPad.dp,
            startEdgeHitPadDp = areaSpec.startEdgeHitPadDp,
            endEdgeHitPadDp = areaSpec.endEdgeHitPadDp,
            availableRowWidthDp = candAreaWidthDp
        )
        CandidateRowView(
            slots = slots,
            themeStyle = themeStyle,
            rowStyle = rowStyle,
            onSelectCandidate = callbacks.onSelectCandidate
        )
    }
}

@Suppress("LongParameterList")
@Composable
private fun SingleRowStripActions(
    compactWidth: Boolean,
    pillHeightDp: Dp,
    startHitPadDp: Dp,
    endHitPadDp: Dp,
    extraBottomOverhangDp: Dp,
    themeStyle: CandidateBarThemeStyle,
    callbacks: DeckCandidateActions
) {
    val expandDesc = LocalAppStrings.current.deck.candidateExpandContentDesc
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxHeight()
            .clickable(onClick = callbacks.onToggleExpanded)
            .semantics { contentDescription = expandDesc }
    ) {
        val (topHitPad, bottomHitPad) = resolveDockedCandidateVerticalHitPadsDp(
            availableHeightDp = maxHeight.value,
            visualRowHeightDp = pillHeightDp.value.coerceAtMost(maxHeight.value),
            extraBottomOverhangDp = extraBottomOverhangDp.value
        )
        Box(
            modifier = Modifier.padding(
                start = startHitPadDp,
                end = endHitPadDp,
                top = topHitPad.dp,
                bottom = bottomHitPad.dp
            )
        ) {
            HeaderControlPill(
                label = "▾",
                themeStyle = themeStyle,
                pillStyle = HeaderControlPillStyle(
                    subtleHighlight = true,
                    minWidthDp = if (compactWidth) 46.dp else 54.dp,
                    fontSizeSp = 18.sp,
                    horizontalPaddingDp = 12.dp
                ),
                pillHeightDp = pillHeightDp,
                onClick = callbacks.onToggleExpanded
            )
        }
    }
}
