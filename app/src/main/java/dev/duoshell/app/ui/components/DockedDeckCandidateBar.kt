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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoime.engine.lite.CandidateRowLayout
import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.ui.DeckCandidateActions
import dev.duoshell.app.ui.DeckKeyGridBindings
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity

/**
 * Routes pre-edit / ASCII-bypass state cleanly to either the expanded header, the single-row
 * 5-slot candidate strip, or the ASCII bypass chip inside a fixed single-row container.
 */
@Composable
internal fun DockedCandidateStripSlot(
    imeSnapshot: LiteEngineSnapshot,
    modifiers: ModifierIndicatorState,
    callbacks: DeckCandidateActions,
    modifier: Modifier = Modifier,
    extraBottomHitPadDp: androidx.compose.ui.unit.Dp = 0.dp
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

@Immutable
internal data class DeckKeypadImeOverlayConfig(
    val imeSnapshot: LiteEngineSnapshot,
    val t9ModeActive: Boolean,
    val rowHeightWeights: List<Float> = emptyList(),
    val showExpandedGrid: Boolean = true
)

/**
 * Shared keypad overlay rendering either the one-shot 4-row candidate grid, the highlighted
 * full-height T9 vertical Pinyin selector during composing, or the idle WeChat-style scrollable
 * symbol rail above the bottom-left symbol key.
 */
@Composable
internal fun BoxScope.DeckKeypadImeOverlay(
    config: DeckKeypadImeOverlayConfig,
    callbacks: DeckCandidateActions,
    gridBindings: DeckKeyGridBindings
) {
    val snap = config.imeSnapshot
    if (config.showExpandedGrid && snap.hasPreEdit && snap.isExpandedWindow) {
        CandidateExpandedFourRowGrid(
            imeSnapshot = snap,
            callbacks = callbacks,
            modifier = Modifier.matchParentSize()
        )
        return
    }
    if (!config.t9ModeActive) return
    val hasSyllables = snap.hasPreEdit &&
        (snap.lockedT9Syllables.isNotEmpty() || snap.t9SyllableOptions.isNotEmpty())
    BoxWithConstraints(modifier = Modifier.matchParentSize()) {
        val slot = resolveT9LeftColumnSlotDp(
            totalWidthDp = maxWidth.value,
            totalHeightDp = maxHeight.value,
            rowHeightWeights = config.rowHeightWeights,
            coverRowCount = if (hasSyllables) 4 else 3
        )
        if (slot.widthDp <= 0f || slot.heightDp <= 0f) return@BoxWithConstraints
        val slotModifier = Modifier
            .offset(x = slot.leftDp.dp, y = slot.topDp.dp)
            .width(slot.widthDp.dp)
            .height(slot.heightDp.dp)
        if (hasSyllables) {
            T9SyllableVerticalColumn(
                imeSnapshot = snap,
                onSelectSyllable = callbacks.onSelectSyllableFilter,
                onUnlockSyllablesFrom = callbacks.onUnlockSyllablesFrom,
                modifier = slotModifier
            )
        } else {
            T9LeftSymbolScrollColumn(
                bindings = gridBindings,
                modifier = slotModifier
            )
        }
    }
}

internal const val DOCKED_STRIP_OUTER_H_PAD_DP = 3f
internal const val DOCKED_STRIP_INNER_H_PAD_DP = 5f
internal const val DOCKED_STRIP_OUTER_V_PAD_DP = 2f
internal const val DOCKED_STRIP_INNER_V_PAD_DP = 2f

/**
 * Splits available vertical height around the visual docked candidate chips into top and bottom
 * invisible hit-padding bands so card margins, inter-row slack, and any extra downward overhang
 * become clickable without shifting the visual chips.
 */
internal fun resolveDockedCandidateVerticalHitPadsDp(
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
internal fun DockedCandidateSingleRowStrip(
    imeSnapshot: LiteEngineSnapshot,
    modifiers: ModifierIndicatorState,
    callbacks: DeckCandidateActions,
    modifier: Modifier = Modifier,
    extraBottomHitPadDp: androidx.compose.ui.unit.Dp = 0.dp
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
    extraBottomPadDp: androidx.compose.ui.unit.Dp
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
    preEditColor: androidx.compose.ui.graphics.Color,
    compactHeight: Boolean,
    pinyinStripHeightDp: androidx.compose.ui.unit.Dp,
    edgeHPadDp: androidx.compose.ui.unit.Dp,
    edgeVPadDp: androidx.compose.ui.unit.Dp,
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
    val stripRowHeightDp: androidx.compose.ui.unit.Dp,
    val typoScale: Float,
    val showNumberBadges: Boolean,
    val startEdgeHitPadDp: androidx.compose.ui.unit.Dp,
    val endEdgeHitPadDp: androidx.compose.ui.unit.Dp,
    val extraBottomOverhangDp: androidx.compose.ui.unit.Dp
)

@Composable
private fun RowScope.DockedSingleRowCandidateArea(
    imeSnapshot: LiteEngineSnapshot,
    themeStyle: CandidateBarThemeStyle,
    swipePaging: androidx.compose.runtime.State<SwipePagingSnapshot>,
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
    pillHeightDp: androidx.compose.ui.unit.Dp,
    startHitPadDp: androidx.compose.ui.unit.Dp,
    endHitPadDp: androidx.compose.ui.unit.Dp,
    extraBottomOverhangDp: androidx.compose.ui.unit.Dp,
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

/**
 * Compact header bar shown in place of [DockedCandidateSingleRowStrip] while the temporary 4-row
 * candidate grid covers the keypad area, exposing page controls, scheme/variant, backspace, collapse, and clear.
 */
@Composable
internal fun DockedCandidateExpandedHeader(
    imeSnapshot: LiteEngineSnapshot,
    modifiers: ModifierIndicatorState,
    callbacks: DeckCandidateActions,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val themeStyle = CandidateBarThemeStyle(
        visualTheme = LocalDeckVisualTheme.current,
        intensity = LocalNeonGlassIntensity.current
    )
    val palette = resolveCandidateBarCardPalette(themeStyle = themeStyle, isDragging = false)
    val touchSwallow = remember { MutableInteractionSource() }
    val pageLabel = "${imeSnapshot.candidatePage + 1}/${imeSnapshot.totalPages.coerceAtLeast(1)}"
    val schemeLabel = strings.localizeChineseBadge(modifiers.chineseBadge)
    val variantLabel = strings.variantChipLabel(imeSnapshot.variant)
    val collapseDesc = strings.deck.candidateCollapseContentDesc
    val backspaceDesc = strings.deck.candidateBackspaceContentDesc

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 3.dp, vertical = 2.dp)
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
            .clickable(interactionSource = touchSwallow, indication = null, onClick = {})
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        val compactWidth = maxWidth < 460.dp
        val pillHeightDp = (maxHeight - 4.dp).coerceIn(24.dp, 34.dp)
        val expandedPreEditScroll = rememberScrollState()
        LaunchedEffect(imeSnapshot.formattedPreEdit) {
            expandedPreEditScroll.scrollTo(expandedPreEditScroll.maxValue)
        }
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 4.dp)
                    .horizontalScroll(expandedPreEditScroll)
            ) {
                Text(
                    text = imeSnapshot.formattedPreEdit,
                    color = palette.preEditColor,
                    fontSize = if (compactWidth) 12.sp else 13.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = LocalCyberMonoFont.current,
                    maxLines = 1,
                    softWrap = false
                )
            }
            ExpandedHeaderActionPills(
                imeSnapshot = imeSnapshot,
                modifiers = modifiers,
                compactWidth = compactWidth,
                pillHeightDp = pillHeightDp,
                callbacks = callbacks
            )
        }
    }
}

@Composable
private fun ExpandedHeaderActionPills(
    imeSnapshot: LiteEngineSnapshot,
    modifiers: ModifierIndicatorState,
    compactWidth: Boolean,
    pillHeightDp: androidx.compose.ui.unit.Dp,
    callbacks: DeckCandidateActions
) {
    val strings = LocalAppStrings.current
    val themeStyle = CandidateBarThemeStyle(
        visualTheme = LocalDeckVisualTheme.current,
        intensity = LocalNeonGlassIntensity.current
    )
    val palette = resolveCandidateBarCardPalette(themeStyle = themeStyle, isDragging = false)
    val pageLabel = "${imeSnapshot.candidatePage + 1}/${imeSnapshot.totalPages.coerceAtLeast(1)}"
    val schemeLabel = strings.localizeChineseBadge(modifiers.chineseBadge)
    val variantLabel = strings.variantChipLabel(imeSnapshot.variant)
    val collapseDesc = strings.deck.candidateCollapseContentDesc
    val backspaceDesc = strings.deck.candidateBackspaceContentDesc
    Row(
        horizontalArrangement = Arrangement.spacedBy(if (compactWidth) 4.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = pageLabel,
            color = palette.pageLabelColor,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            fontFamily = LocalCyberMonoFont.current,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
        if (!compactWidth) {
            HeaderControlPill(
                label = schemeLabel,
                themeStyle = themeStyle,
                pillHeightDp = pillHeightDp,
                onClick = callbacks.onToggleScheme
            )
            HeaderControlPill(
                label = variantLabel,
                themeStyle = themeStyle,
                pillHeightDp = pillHeightDp,
                onClick = callbacks.onToggleVariant
            )
        }
        Box(modifier = Modifier.semantics { contentDescription = backspaceDesc }) {
            HeaderControlPill(
                label = "⌫",
                themeStyle = themeStyle,
                pillStyle = HeaderControlPillStyle(
                    minWidthDp = 38.dp,
                    fontSizeSp = 14.sp,
                    horizontalPaddingDp = 8.dp,
                    onLongClick = callbacks.onClearPreEdit
                ),
                pillHeightDp = pillHeightDp,
                onClick = callbacks.onBackspacePreEdit
            )
        }
        Box(modifier = Modifier.semantics { contentDescription = collapseDesc }) {
            HeaderControlPill(
                label = "▴",
                themeStyle = themeStyle,
                pillStyle = HeaderControlPillStyle(
                    highlighted = true,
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

@Composable
internal fun DockedAsciiBypassIndicatorChip(
    chineseBadge: String,
    compactHeight: Boolean,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val themeStyle = CandidateBarThemeStyle(visualTheme = visualTheme, intensity = intensity)
    val palette = resolveCandidateBarCardPalette(themeStyle = themeStyle, isDragging = false)
    val localizedBadge = strings.localizeChineseBadge(chineseBadge)
    val label = if (localizedBadge.isNotBlank()) "ASCII · $localizedBadge ✕" else "ASCII ✕"
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .padding(top = 2.dp)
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
                strokeWidthDp = 1.dp
            )
            .clickable(onClick = onCancel)
            .padding(horizontal = 10.dp, vertical = if (compactHeight) 3.dp else 4.dp)
    ) {
        Text(
            text = label,
            color = palette.preEditColor,
            fontSize = if (compactHeight) 11.sp else 12.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1
        )
    }
}
