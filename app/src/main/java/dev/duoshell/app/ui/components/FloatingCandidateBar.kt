/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoime.engine.lite.CandidateRowLayout
import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.ParchmentColors
import dev.duoshell.terminal.TerminalCursorAnchor
import kotlin.math.abs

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

@Immutable
private data class CandidateBarDimensions(
    val marginPx: Int,
    val cursorVerticalGapPx: Int,
    val targetPillWidthDp: Dp,
    val swipePageThresholdPx: Float,
    val initialWidthPx: Int,
    val initialHeightPx: Int,
    val layoutMetrics: CandidateBarLayoutMetrics
)

@Immutable
private data class CandidateBarPlacementInputs(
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
private data class CandidateBarPagingInfo(
    val hasPrev: Boolean,
    val hasNext: Boolean,
    val pageLabel: String
)

@Immutable
private data class CandidateBarContentModel(
    val imeSnapshot: LiteEngineSnapshot,
    val chineseBadge: String,
    val cursorFollowEnabled: Boolean,
    val paging: CandidateBarPagingInfo,
    val isExpanded: Boolean,
    val rowSlots: List<List<CandidateCellSlot>>,
    val gridWidthDp: Float
)

@Immutable
private data class CandidateBarCallbacks(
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
private class CandidateBarDragHostState(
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

private fun Modifier.candidateBarDragGesture(host: CandidateBarDragHostState): Modifier = this.pointerInput(Unit) {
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

@Immutable
internal data class CandidateBarCardPalette(
    val cardCorner: Dp,
    val shadowElevation: Dp,
    val classicFill: Color,
    val classicBorder: Color,
    val glassFill: Color,
    val topLeftRim: Color,
    val bottomRightRim: Color,
    val handleClassicFill: Color,
    val handleClassicBorder: Color,
    val handleGlassFill: Color,
    val handleTopLeftRim: Color,
    val handleBottomRightRim: Color,
    val gripInkColor: Color,
    val preEditColor: Color,
    val pageLabelColor: Color,
    val clearButtonColor: Color
)

internal fun resolveCandidateBarCardPalette(
    themeStyle: CandidateBarThemeStyle,
    isDragging: Boolean
): CandidateBarCardPalette = when (themeStyle.visualTheme) {
    DeckVisualTheme.NEON_LIQUID_GLASS -> resolveGlassCandidateBarCardPalette(themeStyle.intensity, isDragging)
    DeckVisualTheme.CLASSIC_CHARCOAL -> resolveCharcoalCandidateBarCardPalette(isDragging)
    DeckVisualTheme.PAPER_PARCHMENT -> resolveParchmentCandidateBarCardPalette(isDragging)
    DeckVisualTheme.EINK_MONOCHROME -> resolveEinkCandidateBarCardPalette(isDragging)
}

private fun resolveGlassCandidateBarCardPalette(intensity: Float, isDragging: Boolean): CandidateBarCardPalette =
    CandidateBarCardPalette(
        cardCorner = 16.dp,
        shadowElevation = 16.dp,
        classicFill = CyberColors.DeckBg.copy(alpha = 0.96f),
        classicBorder = Color(0xFF4A4D58),
        glassFill = NeonGlassColors.GlassOverlay.copy(alpha = 0.88f),
        topLeftRim = if (isDragging) {
            Color.White
        } else {
            Color(0xFF7AF5FF).copy(alpha = (0.62f + 0.34f * intensity).coerceIn(0f, 0.96f))
        },
        bottomRightRim = if (isDragging) {
            NeonGlassColors.NeonPink
        } else {
            NeonGlassColors.NeonPink.copy(alpha = (0.52f + 0.36f * intensity).coerceIn(0f, 0.92f))
        },
        handleClassicFill = CyberColors.KeyFunction,
        handleClassicBorder = Color.Transparent,
        handleGlassFill = if (isDragging) {
            NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.90f)
        } else {
            NeonGlassColors.GlassUtilityBase.copy(alpha = 0.62f)
        },
        handleTopLeftRim = if (isDragging) Color.White else NeonGlassColors.NeonCyanSoft.copy(alpha = 0.34f),
        handleBottomRightRim = NeonGlassColors.NeonCyan.copy(alpha = 0.22f),
        gripInkColor = if (isDragging) NeonGlassColors.ActiveCyanInk else NeonGlassColors.InkUtility,
        preEditColor = NeonGlassColors.NeonCyanSoft,
        pageLabelColor = NeonGlassColors.InkUtilitySub,
        clearButtonColor = CyberColors.DangerRed
    )

private fun resolveCharcoalCandidateBarCardPalette(isDragging: Boolean): CandidateBarCardPalette =
    CandidateBarCardPalette(
        cardCorner = 14.dp,
        shadowElevation = 12.dp,
        classicFill = CyberColors.DeckBg.copy(alpha = 0.96f),
        classicBorder = if (isDragging) CyberColors.KeySelected else Color(0xFF4A4D58),
        glassFill = NeonGlassColors.GlassOverlay.copy(alpha = 0.88f),
        topLeftRim = Color.White,
        bottomRightRim = NeonGlassColors.NeonPink,
        handleClassicFill = if (isDragging) CyberColors.KeySelected else CyberColors.KeyFunction,
        handleClassicBorder = Color.Transparent,
        handleGlassFill = NeonGlassColors.GlassUtilityBase,
        handleTopLeftRim = Color.White,
        handleBottomRightRim = NeonGlassColors.NeonCyan,
        gripInkColor = if (isDragging) CyberColors.KeySelectedInk else CyberColors.TextSecondary,
        preEditColor = CyberColors.CyberAmber,
        pageLabelColor = CyberColors.TextSecondary,
        clearButtonColor = CyberColors.DangerRed
    )

private fun resolveParchmentCandidateBarCardPalette(isDragging: Boolean): CandidateBarCardPalette =
    CandidateBarCardPalette(
        cardCorner = 14.dp,
        shadowElevation = 10.dp,
        classicFill = ParchmentColors.PanelBg.copy(alpha = 0.98f),
        classicBorder = if (isDragging) ParchmentColors.ActiveAccent else ParchmentColors.Border,
        glassFill = ParchmentColors.PanelBg,
        topLeftRim = ParchmentColors.Border,
        bottomRightRim = ParchmentColors.Border,
        handleClassicFill = if (isDragging) ParchmentColors.ActiveAccent else ParchmentColors.KeyFn,
        handleClassicBorder = if (isDragging) ParchmentColors.ActiveAccentPressed else ParchmentColors.Border,
        handleGlassFill = ParchmentColors.KeyFn,
        handleTopLeftRim = ParchmentColors.Border,
        handleBottomRightRim = ParchmentColors.Border,
        gripInkColor = if (isDragging) ParchmentColors.ActiveText else ParchmentColors.TextSecondary,
        preEditColor = ParchmentColors.ImeAccent,
        pageLabelColor = ParchmentColors.TextSecondary,
        clearButtonColor = ParchmentColors.DangerRed
    )

private fun resolveEinkCandidateBarCardPalette(isDragging: Boolean): CandidateBarCardPalette = CandidateBarCardPalette(
    cardCorner = 12.dp,
    shadowElevation = 0.dp,
    classicFill = EinkMonochromeColors.PureWhite,
    classicBorder = EinkMonochromeColors.PureBlack,
    glassFill = EinkMonochromeColors.PureWhite,
    topLeftRim = EinkMonochromeColors.PureBlack,
    bottomRightRim = EinkMonochromeColors.PureBlack,
    handleClassicFill = if (isDragging) EinkMonochromeColors.PureBlack else EinkMonochromeColors.KeyFn,
    handleClassicBorder = EinkMonochromeColors.PureBlack,
    handleGlassFill = EinkMonochromeColors.KeyFn,
    handleTopLeftRim = EinkMonochromeColors.PureBlack,
    handleBottomRightRim = EinkMonochromeColors.PureBlack,
    gripInkColor = if (isDragging) EinkMonochromeColors.PureWhite else EinkMonochromeColors.PureBlack,
    preEditColor = EinkMonochromeColors.PureBlack,
    pageLabelColor = EinkMonochromeColors.SubInk,
    clearButtonColor = EinkMonochromeColors.PureBlack
)

@Composable
private fun CandidateBarBodyCard(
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

internal data class SwipePagingSnapshot(
    val hasPrev: Boolean,
    val hasNext: Boolean,
    val thresholdPx: Float,
    val onPrev: () -> Unit,
    val onNext: () -> Unit
)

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

internal fun Modifier.candidateGridHorizontalPageSwipe(latestSwipePaging: State<SwipePagingSnapshot>): Modifier =
    this.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var pagedInGesture = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val tracked = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                if (!pagedInGesture && tracked != null) {
                    val dx = tracked.position.x - down.position.x
                    val dy = tracked.position.y - down.position.y
                    val snapshot = latestSwipePaging.value
                    if (tryTriggerSwipePage(dx, dy, snapshot)) {
                        pagedInGesture = true
                    }
                }
                if (pagedInGesture) {
                    for (change in event.changes) {
                        change.consume()
                    }
                }
                if (event.changes.none { it.pressed }) break
            }
        }
    }

private fun tryTriggerSwipePage(dx: Float, dy: Float, snapshot: SwipePagingSnapshot): Boolean {
    if (abs(dx) < snapshot.thresholdPx || abs(dx) <= abs(dy) * 1.2f) return false
    return when {
        dx <= -snapshot.thresholdPx && snapshot.hasNext -> {
            snapshot.onNext()
            true
        }
        dx >= snapshot.thresholdPx && snapshot.hasPrev -> {
            snapshot.onPrev()
            true
        }
        else -> false
    }
}
