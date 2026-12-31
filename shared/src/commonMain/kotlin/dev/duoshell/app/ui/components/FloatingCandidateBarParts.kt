/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.terminal.TerminalCursorAnchor

@Immutable
internal data class CandidateBarDimensions(
    val marginPx: Int,
    val cursorVerticalGapPx: Int,
    val targetPillWidthDp: Dp,
    val swipePageThresholdPx: Float,
    val initialWidthPx: Int,
    val initialHeightPx: Int,
    val layoutMetrics: CandidateBarLayoutMetrics
)

@Immutable
internal data class CandidateBarPlacementInputs(
    val activeCursorAnchor: TerminalCursorAnchor?,
    val paneLeftPx: Int,
    val paneTopPx: Int,
    val paneWidthPx: Int,
    val savedNormX: Float,
    val savedNormY: Float,
    val containerWidthPx: Int,
    val containerHeightPx: Int,
    val marginPx: Int,
    val verticalGapPx: Int,
    val cursorFollowEnabled: Boolean,
    val onSaveNormalizedPosition: (Float, Float) -> Unit,
    val onDisableCursorFollowOnDrag: () -> Unit
)

@Immutable
internal data class CandidateBarPagingInfo(
    val hasPrev: Boolean,
    val hasNext: Boolean,
    val pageLabel: String
)

@Immutable
internal data class CandidateBarContentModel(
    val imeSnapshot: LiteEngineSnapshot,
    val chineseBadge: String,
    val cursorFollowEnabled: Boolean,
    val paging: CandidateBarPagingInfo,
    val isExpanded: Boolean,
    val rowSlots: List<List<CandidateCellSlot>>,
    val gridWidthDp: Float
)

@Immutable
internal data class CandidateBarCallbacks(
    val onToggleCursorFollow: () -> Unit,
    val onSelectCandidate: (Int) -> Unit,
    val onSelectSyllableFilter: (String?) -> Unit,
    val onUnlockSyllablesFrom: (Int) -> Unit,
    val onPrevPage: () -> Unit,
    val onNextPage: () -> Unit,
    val onToggleExpanded: () -> Unit,
    val onBackspacePreEdit: () -> Unit,
    val onToggleScheme: () -> Unit,
    val onToggleVariant: () -> Unit,
    val onClearPreEdit: () -> Unit
)

@Stable
internal class CandidateBarDragHostState(
    initialWidthPx: Int,
    initialHeightPx: Int
) {
    var pillWidthPx by mutableIntStateOf(initialWidthPx)
    var pillHeightPx by mutableIntStateOf(initialHeightPx)
    var isDragging by mutableStateOf(false)
    var dragX by mutableFloatStateOf(0f)
    var dragY by mutableFloatStateOf(0f)
    var latestInputs by mutableStateOf<CandidateBarPlacementInputs?>(null)
    var latestDisplayOffset by mutableStateOf(IntOffset.Zero)
}

internal fun Modifier.candidateBarDragGesture(host: CandidateBarDragHostState): Modifier = this.pointerInput(Unit) {
    detectDragGestures(
        onDragStart = {
            host.dragX = host.latestDisplayOffset.x.toFloat()
            host.dragY = host.latestDisplayOffset.y.toFloat()
            host.isDragging = true
        },
        onDragEnd = {
            host.isDragging = false
            val inputs = host.latestInputs ?: return@detectDragGestures
            val (nx, ny) = FloatingCandidatePlacement.normalizeOffset(
                xPx = host.dragX,
                yPx = host.dragY,
                containerWidthPx = inputs.containerWidthPx,
                containerHeightPx = inputs.containerHeightPx,
                pillWidthPx = host.pillWidthPx,
                pillHeightPx = host.pillHeightPx,
                marginPx = inputs.marginPx
            )
            inputs.onSaveNormalizedPosition(nx, ny)
            if (FloatingCandidatePlacement.shouldPinOnManualDrag(inputs.cursorFollowEnabled)) {
                inputs.onDisableCursorFollowOnDrag()
            }
        },
        onDragCancel = {
            host.isDragging = false
        },
        onDrag = { change, dragAmount ->
            change.consume()
            val inputs = host.latestInputs ?: return@detectDragGestures
            val curMaxX = (inputs.containerWidthPx - host.pillWidthPx - inputs.marginPx)
                .coerceAtLeast(inputs.marginPx)
                .toFloat()
            val curMaxY = (inputs.containerHeightPx - host.pillHeightPx - inputs.marginPx)
                .coerceAtLeast(inputs.marginPx)
                .toFloat()
            host.dragX = (host.dragX + dragAmount.x).coerceIn(inputs.marginPx.toFloat(), curMaxX)
            host.dragY = (host.dragY + dragAmount.y).coerceIn(inputs.marginPx.toFloat(), curMaxY)
        }
    )
}

@Composable
internal fun CandidateBarBodyCard(
    contentModel: CandidateBarContentModel,
    callbacks: CandidateBarCallbacks,
    dragHost: CandidateBarDragHostState,
    dims: CandidateBarDimensions,
    themeStyle: CandidateBarThemeStyle
) {
    val isDragging = dragHost.isDragging
    val cardPalette = resolveCandidateBarCardPalette(themeStyle = themeStyle, isDragging = isDragging)
    val layoutMetrics = dims.layoutMetrics
    val headerHeightDp = layoutMetrics.headerHeightDp.dp
    val cardHorizontalPadDp = 10.dp
    val halfSectionGapDp = (layoutMetrics.sectionGapDp * 0.5f).dp
    val hasT9Syllables = contentModel.imeSnapshot.lockedT9Syllables.isNotEmpty() ||
        contentModel.imeSnapshot.t9SyllableOptions.isNotEmpty()
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(cardPalette.cardCorner))
            .liquidGlassPanel(
                visualTheme = themeStyle.visualTheme,
                intensity = themeStyle.intensity,
                cornerRadius = cardPalette.cardCorner,
                classicFill = cardPalette.classicFill,
                classicBorder = cardPalette.classicBorder,
                glassFill = cardPalette.glassFill,
                topLeftRim = cardPalette.topLeftRim,
                bottomRightRim = cardPalette.bottomRightRim,
                topSheenAlpha = 0.16f,
                ambientAuroraOverlay = themeStyle.isGlass,
                strokeWidthDp = 1.35.dp
            )
            .padding(top = layoutMetrics.cardVerticalPaddingDp.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        // Top Header Row: Drag Handle + Pre-edit Pinyin + Follow/Page/Scheme/Script/Clear controls
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = cardHorizontalPadDp,
                    end = cardHorizontalPadDp,
                    bottom = if (hasT9Syllables) layoutMetrics.sectionGapDp.dp else halfSectionGapDp
                ),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CandidateBarDragHandle(
                formattedPreEdit = contentModel.imeSnapshot.formattedPreEdit,
                dragHost = dragHost,
                themeStyle = themeStyle,
                handleHeightDp = headerHeightDp
            )
            CandidateBarHeaderActions(
                contentModel = contentModel,
                callbacks = callbacks,
                themeStyle = themeStyle,
                pillHeightDp = headerHeightDp
            )
        }

        if (hasT9Syllables) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = cardHorizontalPadDp,
                        end = cardHorizontalPadDp,
                        bottom = halfSectionGapDp
                    )
            ) {
                T9SyllableFilterRow(
                    state = T9SyllableFilterState(
                        lockedSyllables = contentModel.imeSnapshot.lockedT9Syllables,
                        nextSyllables = contentModel.imeSnapshot.t9SyllableOptions,
                        chipHeightDp = layoutMetrics.t9ChipHeightDp.dp
                    ),
                    themeStyle = themeStyle,
                    onUnlockSyllablesFrom = callbacks.onUnlockSyllablesFrom,
                    onSelectSyllable = callbacks.onSelectSyllableFilter
                )
            }
        }

        CandidateBarGridSection(
            contentModel = contentModel,
            dims = dims,
            themeStyle = themeStyle,
            callbacks = callbacks
        )
    }
}

@Composable
private fun RowScope.CandidateBarDragHandle(
    formattedPreEdit: String,
    dragHost: CandidateBarDragHostState,
    themeStyle: CandidateBarThemeStyle,
    handleHeightDp: Dp = 26.dp
) {
    val cardPalette = resolveCandidateBarCardPalette(themeStyle = themeStyle, isDragging = dragHost.isDragging)
    Row(
        modifier = Modifier
            .weight(1f)
            .candidateBarDragGesture(dragHost)
            .padding(end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .height(handleHeightDp)
                .clip(RoundedCornerShape(6.dp))
                .liquidGlassPanel(
                    visualTheme = themeStyle.visualTheme,
                    intensity = themeStyle.intensity,
                    cornerRadius = 6.dp,
                    classicFill = cardPalette.handleClassicFill,
                    classicBorder = cardPalette.handleClassicBorder,
                    glassFill = cardPalette.handleGlassFill,
                    topLeftRim = cardPalette.handleTopLeftRim,
                    bottomRightRim = cardPalette.handleBottomRightRim,
                    topSheenAlpha = 0.14f
                )
                .padding(horizontal = 5.dp)
        ) {
            Text(
                text = "⋮⋮",
                color = cardPalette.gripInkColor,
                fontSize = 12.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = LocalCyberMonoFont.current
            )
        }
        val preEditScroll = rememberScrollState()
        LaunchedEffect(formattedPreEdit) {
            preEditScroll.scrollTo(preEditScroll.maxValue)
        }
        Box(
            modifier = Modifier
                .weight(1f, fill = false)
                .horizontalScroll(preEditScroll)
        ) {
            Text(
                text = formattedPreEdit,
                color = cardPalette.preEditColor,
                fontSize = 16.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = LocalCyberMonoFont.current,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun CandidateBarHeaderActions(
    contentModel: CandidateBarContentModel,
    callbacks: CandidateBarCallbacks,
    themeStyle: CandidateBarThemeStyle,
    pillHeightDp: Dp = 26.dp
) {
    val paging = contentModel.paging
    val cardPalette = resolveCandidateBarCardPalette(themeStyle = themeStyle, isDragging = false)
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HeaderControlPill(
            label = if (contentModel.cursorFollowEnabled) "🎯" else "📌",
            themeStyle = themeStyle,
            pillStyle = HeaderControlPillStyle(highlighted = contentModel.cursorFollowEnabled),
            pillHeightDp = pillHeightDp,
            onClick = callbacks.onToggleCursorFollow
        )
        Text(
            text = paging.pageLabel,
            color = cardPalette.pageLabelColor,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            fontFamily = LocalCyberMonoFont.current,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
        val strings = LocalAppStrings.current
        if (contentModel.isExpanded) {
            HeaderControlPill(
                label = "⌫",
                themeStyle = themeStyle,
                pillStyle = HeaderControlPillStyle(onLongClick = callbacks.onClearPreEdit),
                pillHeightDp = pillHeightDp,
                onClick = callbacks.onBackspacePreEdit
            )
        }
        HeaderControlPill(
            label = if (contentModel.isExpanded) "▴" else "▾",
            themeStyle = themeStyle,
            pillStyle = HeaderControlPillStyle(
                highlighted = contentModel.isExpanded,
                subtleHighlight = !contentModel.isExpanded,
                minWidthDp = 42.dp,
                fontSizeSp = 15.sp,
                horizontalPaddingDp = 10.dp
            ),
            pillHeightDp = pillHeightDp,
            onClick = callbacks.onToggleExpanded
        )
        HeaderControlPill(
            label = strings.localizeChineseBadge(contentModel.chineseBadge),
            themeStyle = themeStyle,
            pillHeightDp = pillHeightDp,
            onClick = callbacks.onToggleScheme
        )
        HeaderControlPill(
            label = strings.variantChipLabel(contentModel.imeSnapshot.variant),
            themeStyle = themeStyle,
            pillHeightDp = pillHeightDp,
            onClick = callbacks.onToggleVariant
        )
    }
}

@Composable
private fun CandidateBarGridSection(
    contentModel: CandidateBarContentModel,
    dims: CandidateBarDimensions,
    themeStyle: CandidateBarThemeStyle,
    callbacks: CandidateBarCallbacks
) {
    // 1-row (5 slots) by default or 4-row (20 slots) on expansion; hide number badges in T9 mode
    val showNumberBadges = contentModel.imeSnapshot.mode != LiteSchemaMode.T9_PINYIN
    val layoutMetrics = dims.layoutMetrics
    val halfRowGap = (layoutMetrics.rowGapDp * 0.5f).dp
    val halfSectionGap = (layoutMetrics.sectionGapDp * 0.5f).dp
    val cardEdgeHPad = 10.dp
    val cardBottomPad = layoutMetrics.cardVerticalPaddingDp.dp
    val latestSwipePaging = rememberUpdatedState(
        SwipePagingSnapshot(
            hasPrev = contentModel.paging.hasPrev,
            hasNext = contentModel.paging.hasNext,
            thresholdPx = dims.swipePageThresholdPx,
            onPrev = callbacks.onPrevPage,
            onNext = callbacks.onNextPage
        )
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .candidateGridHorizontalPageSwipe(latestSwipePaging),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        val lastRowIdx = contentModel.rowSlots.lastIndex
        contentModel.rowSlots.forEachIndexed { rowIdx, slots ->
            val style = CandidateRowStyle(
                showNumberBadges = showNumberBadges,
                rowHeightDp = layoutMetrics.rowHeightDp.dp,
                typographyScale = layoutMetrics.typographyScale,
                topHitPadDp = if (rowIdx == 0) halfSectionGap else halfRowGap,
                bottomHitPadDp = if (rowIdx == lastRowIdx) cardBottomPad else halfRowGap,
                startEdgeHitPadDp = cardEdgeHPad,
                endEdgeHitPadDp = cardEdgeHPad,
                availableRowWidthDp = contentModel.gridWidthDp
            )
            CandidateRowView(
                slots = slots,
                themeStyle = themeStyle,
                rowStyle = style,
                onSelectCandidate = callbacks.onSelectCandidate
            )
        }
    }
}
