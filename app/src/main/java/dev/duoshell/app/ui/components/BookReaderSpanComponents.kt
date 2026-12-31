/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.settings.DualScreenRole
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private const val MIN_READER_DENSITY = 0.5f
private const val MIN_SPAN_COLUMN_DP = 240f
private const val MIN_SIDE_WING_CONTROLS_DP = 140f
private const val MIN_SPAN_PAGE_STEP_DP = 160f
private const val SPAN_PAGE_STEP_FRACTION = 0.90f
private const val SPAN_VERTICAL_STEP_FRACTION = 0.14f
private const val MIN_SPAN_VERTICAL_STEP_DP = 48f
private const val MAX_SPAN_VERTICAL_STEP_DP = 180f
private const val DIMENSION_CHANGE_EPSILON_DP = 0.5f
private const val HORIZONTAL_SCROLL_WING_FRACTION = 0.25f
private const val MIN_NON_SCROLL_WING_HEIGHT_DP = 480f

internal data class ReaderDisplayMetrics(
    val widthPx: Int,
    val heightPx: Int,
    val density: Float,
    val fontScale: Float = 1f,
    val xdpi: Float = 0f
)

internal data class DualScreenReaderGeometry(
    val topIsPrimary: Boolean,
    val primaryRenderDensity: Density,
    val secondaryRenderDensity: Density,
    val sharedColumnWidthDp: Float,
    val topWingEachSideDp: Float,
    val bottomWingEachSideDp: Float,
    val useSideWingControls: Boolean
)

internal fun resolveDualScreenReaderGeometry(
    primary: ReaderDisplayMetrics,
    secondary: ReaderDisplayMetrics,
    dualScreenRole: DualScreenRole,
    isS5ProSecondary: Boolean
): DualScreenReaderGeometry {
    val topIsPrimary = !(isS5ProSecondary && dualScreenRole == DualScreenRole.TERMINAL_ON_SECONDARY)
    val safePrimaryDensity = primary.density.coerceAtLeast(MIN_READER_DENSITY)
    val safeSecondaryDensity = secondary.density.coerceAtLeast(MIN_READER_DENSITY)
    val safeFontScale = primary.fontScale.coerceIn(0.8f, 1.5f)
    val primaryWidthDp = primary.widthPx / safePrimaryDensity
    val secondaryWidthDp = secondary.widthPx / safeSecondaryDensity
    val sharedColumnWidthDp = minOf(primaryWidthDp, secondaryWidthDp).coerceAtLeast(MIN_SPAN_COLUMN_DP)
    val topWidthDp = if (topIsPrimary) primaryWidthDp else secondaryWidthDp
    val bottomWidthDp = if (topIsPrimary) secondaryWidthDp else primaryWidthDp
    val topWingEachSideDp = ((topWidthDp - sharedColumnWidthDp) / 2f).coerceAtLeast(0f)
    val bottomWingEachSideDp = ((bottomWidthDp - sharedColumnWidthDp) / 2f).coerceAtLeast(0f)
    return DualScreenReaderGeometry(
        topIsPrimary = topIsPrimary,
        primaryRenderDensity = Density(safePrimaryDensity, safeFontScale),
        secondaryRenderDensity = Density(safeSecondaryDensity, safeFontScale),
        sharedColumnWidthDp = sharedColumnWidthDp,
        topWingEachSideDp = topWingEachSideDp,
        bottomWingEachSideDp = bottomWingEachSideDp,
        useSideWingControls = topWingEachSideDp >= MIN_SIDE_WING_CONTROLS_DP
    )
}

internal fun computeSpanMaxOffsetDp(
    contentHeightDp: Float,
    topViewportHeightDp: Float,
    bottomViewportHeightDp: Float,
    bottomClearanceDp: Float = 0f
): Float {
    val baseOverflow = contentHeightDp - (topViewportHeightDp + bottomViewportHeightDp)
    if (baseOverflow <= DIMENSION_CHANGE_EPSILON_DP) return 0f
    return baseOverflow + bottomClearanceDp.coerceAtLeast(0f)
}

internal fun computeSpanPageStepDp(topViewportHeightDp: Float, bottomViewportHeightDp: Float): Float =
    ((topViewportHeightDp + bottomViewportHeightDp) * SPAN_PAGE_STEP_FRACTION).coerceAtLeast(MIN_SPAN_PAGE_STEP_DP)

internal fun computeSpanVerticalStepDp(topViewportHeightDp: Float, bottomViewportHeightDp: Float): Float =
    ((topViewportHeightDp + bottomViewportHeightDp) * SPAN_VERTICAL_STEP_FRACTION)
        .coerceIn(MIN_SPAN_VERTICAL_STEP_DP, MAX_SPAN_VERTICAL_STEP_DP)

internal fun computeSpanScrollPercent(offsetDp: Float, maxOffsetDp: Float): Int {
    if (maxOffsetDp <= DIMENSION_CHANGE_EPSILON_DP) return 100
    if (offsetDp <= DIMENSION_CHANGE_EPSILON_DP) return 0
    return ((offsetDp / maxOffsetDp) * 100f).roundToInt().coerceIn(0, 100)
}

@Stable
internal class BookReaderSpanSessionState {
    var selectedTurnIndex by mutableIntStateOf(0)
    var expandedProgressTurns by mutableStateOf(emptySet<Int>())
    var expandedPromptTurns by mutableStateOf(emptySet<Int>())
    var offsetDp by mutableFloatStateOf(0f)
    var contentHeightDp by mutableFloatStateOf(0f)
    var topViewportHeightDp by mutableFloatStateOf(0f)
    var bottomViewportHeightDp by mutableFloatStateOf(0f)
    var floatingClearanceDp by mutableFloatStateOf(0f)
    var primaryMetrics by mutableStateOf<ReaderDisplayMetrics?>(null)
    var secondaryMetrics by mutableStateOf<ReaderDisplayMetrics?>(null)
    var copyFlashKind by mutableStateOf<BookCopyFlashKind?>(null)
    var copyFlashSeq by mutableIntStateOf(0)

    private var lastSyncedOpenGeneration: Long = -1L
    private var lastSyncedDocument: BookDocument? = null

    val maxOffsetDp: Float
        get() = computeSpanMaxOffsetDp(
            contentHeightDp = contentHeightDp,
            topViewportHeightDp = topViewportHeightDp,
            bottomViewportHeightDp = bottomViewportHeightDp,
            bottomClearanceDp = floatingClearanceDp
        )

    val canScrollBackward: Boolean
        get() = offsetDp > DIMENSION_CHANGE_EPSILON_DP

    val canScrollForward: Boolean
        get() = offsetDp < maxOffsetDp - DIMENSION_CHANGE_EPSILON_DP

    val scrollPercent: Int
        get() = computeSpanScrollPercent(offsetDp, maxOffsetDp)

    fun syncForDocument(openGeneration: Long, document: BookDocument) {
        val lastTurn = document.turns.lastIndex.coerceAtLeast(0)
        if (openGeneration != lastSyncedOpenGeneration) {
            lastSyncedOpenGeneration = openGeneration
            lastSyncedDocument = document
            selectedTurnIndex = lastTurn
            expandedProgressTurns = emptySet()
            expandedPromptTurns = emptySet()
            offsetDp = 0f
            return
        }
        if (lastSyncedDocument !== document) {
            lastSyncedDocument = document
            selectedTurnIndex = selectedTurnIndex.coerceIn(0, lastTurn)
        }
    }

    fun selectTurn(targetIndex: Int, turnCount: Int) {
        if (turnCount <= 0) return
        selectedTurnIndex = targetIndex.coerceIn(0, turnCount - 1)
        offsetDp = 0f
    }

    fun toggleProgressForTurn(turnIndex: Int) {
        expandedProgressTurns = if (turnIndex in expandedProgressTurns) {
            expandedProgressTurns - turnIndex
        } else {
            expandedProgressTurns + turnIndex
        }
    }

    fun togglePromptForTurn(turnIndex: Int) {
        expandedPromptTurns = if (turnIndex in expandedPromptTurns) {
            expandedPromptTurns - turnIndex
        } else {
            expandedPromptTurns + turnIndex
        }
    }

    fun scrollByDp(deltaDp: Float): Float {
        if (deltaDp == 0f) return 0f
        val prev = offsetDp
        val next = (prev + deltaDp).coerceIn(0f, maxOffsetDp)
        offsetDp = next
        return next - prev
    }

    fun stepPage(direction: Int) {
        val step = computeSpanPageStepDp(topViewportHeightDp, bottomViewportHeightDp)
        scrollByDp(step * direction)
    }

    fun stepVertical(direction: Int) {
        val step = computeSpanVerticalStepDp(topViewportHeightDp, bottomViewportHeightDp)
        scrollByDp(step * direction)
    }

    fun jumpToTop() {
        offsetDp = 0f
    }

    fun jumpToBottom() {
        offsetDp = maxOffsetDp
    }

    fun updateContentHeightDp(heightDp: Float) {
        if (heightDp < 0f || abs(contentHeightDp - heightDp) <= DIMENSION_CHANGE_EPSILON_DP) return
        contentHeightDp = heightDp
        clampOffsetToBounds()
    }

    fun updateTopViewportHeightDp(heightDp: Float) {
        if (heightDp < 0f || abs(topViewportHeightDp - heightDp) <= DIMENSION_CHANGE_EPSILON_DP) return
        topViewportHeightDp = heightDp
        clampOffsetToBounds()
    }

    fun updateBottomViewportHeightDp(heightDp: Float) {
        if (heightDp < 0f || abs(bottomViewportHeightDp - heightDp) <= DIMENSION_CHANGE_EPSILON_DP) return
        bottomViewportHeightDp = heightDp
        clampOffsetToBounds()
    }

    fun updateFloatingClearanceDp(clearanceDp: Float) {
        val safeClearance = clearanceDp.coerceAtLeast(0f)
        if (abs(floatingClearanceDp - safeClearance) <= DIMENSION_CHANGE_EPSILON_DP) return
        floatingClearanceDp = safeClearance
        clampOffsetToBounds()
    }

    fun triggerCopyFlash(kind: BookCopyFlashKind) {
        copyFlashKind = kind
        copyFlashSeq++
    }

    fun clearCopyFlash() {
        copyFlashKind = null
    }

    private fun clampOffsetToBounds() {
        val bound = maxOffsetDp
        if (offsetDp > bound) {
            offsetDp = bound
        }
    }
}

internal data class BookSpanPrimaryEnv(
    val document: BookDocument,
    val display: EinkBookReaderDisplayState,
    val spanState: BookReaderSpanSessionState,
    val rawPrimaryDensity: Density?,
    val monoFont: FontFamily
)

internal data class BookSpanPrimaryChrome(
    val headerState: BookHeaderUiState,
    val headerCallbacks: BookHeaderCallbacks,
    val selectionBridge: BookSelectionBridge,
    val horizontalScrollRegistry: BookHorizontalScrollRegistry,
    val onDismiss: () -> Unit,
    val onMarkInteraction: () -> Unit
)

internal data class BookSpanSecondarySpec(
    val document: BookDocument,
    val visualTheme: DeckVisualTheme,
    val kaleidoAccent: Boolean,
    val fontSizeSp: Float,
    val hideProcess: Boolean,
    val isRefreshing: Boolean,
    val openGeneration: Long,
    val dualScreenRole: DualScreenRole,
    val isS5ProSecondary: Boolean,
    val spanState: BookReaderSpanSessionState,
    val callbacks: EinkBookReaderModalCallbacks
)

private data class BookSpanSurfaceSpec(
    val document: BookDocument,
    val plan: BookTurnRenderPlan,
    val geometry: DualScreenReaderGeometry,
    val headerState: BookHeaderUiState,
    val headerCallbacks: BookHeaderCallbacks,
    val renderStyle: BookBlockRenderStyle,
    val spanState: BookReaderSpanSessionState,
    val selectionBridge: BookSelectionBridge?,
    val onMarkInteraction: () -> Unit,
    val onSelectTurn: (Int) -> Unit,
    val onToggleProgress: () -> Unit,
    val onTogglePrompt: () -> Unit,
    val onTurnSwipeAction: (BookReaderKeyAction) -> Unit
)

private data class BookSpanViewportSpec(
    val isTopSurface: Boolean,
    val enableTextSelection: Boolean,
    val columnWidthDp: Float,
    val document: BookDocument,
    val viewportItems: List<BookViewportItem>,
    val canSwitchTurns: Boolean,
    val renderStyle: BookBlockRenderStyle,
    val spanState: BookReaderSpanSessionState,
    val selectionBridge: BookSelectionBridge?,
    val onShowProcess: () -> Unit,
    val onToggleProgress: () -> Unit,
    val promptExpandedOverride: Boolean,
    val onTogglePrompt: () -> Unit,
    val onTurnSwipeAction: (BookReaderKeyAction) -> Unit,
    val onMarkInteraction: () -> Unit
)

@Composable
internal fun BookReaderSpanPrimaryModal(spanEnv: BookSpanPrimaryEnv, chrome: BookSpanPrimaryChrome) {
    val spanState = spanEnv.spanState
    val display = spanEnv.display
    val palette = chrome.headerState.palette
    val selectionToolbar = chrome.selectionBridge.textToolbar
    val focusRequester = remember { FocusRequester() }
    val clearActiveSelection = {
        selectionToolbar.hide()
        runCatching { focusRequester.requestFocus() }
        Unit
    }
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }
    LaunchedEffect(display.openGeneration, display.hideProcess, spanState.selectedTurnIndex) {
        if (selectionToolbar.isSelectionActive) {
            clearActiveSelection()
        }
    }

    Dialog(
        onDismissRequest = {
            handleBookReaderDismissRequest(
                isSelectionActive = selectionToolbar.isSelectionActive,
                onClearSelection = clearActiveSelection,
                onDismiss = chrome.onDismiss
            )
        },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        val rawDensity = spanEnv.rawPrimaryDensity ?: LocalDensity.current
        val primaryXdpi = LocalContext.current.resources.displayMetrics.xdpi
        val coroutineScope = rememberCoroutineScope()
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val currentPrimaryMetrics = ReaderDisplayMetrics(
                widthPx = constraints.maxWidth.coerceAtLeast(1),
                heightPx = constraints.maxHeight.coerceAtLeast(1),
                density = rawDensity.density,
                fontScale = rawDensity.fontScale,
                xdpi = primaryXdpi
            )
            BookReaderSpanPrimaryDialogBody(
                spanEnv = spanEnv,
                chrome = chrome,
                primaryMetrics = currentPrimaryMetrics,
                coroutineScope = coroutineScope,
                clearActiveSelection = clearActiveSelection
            )
        }
    }
}

@Composable
private fun BookReaderSpanPrimaryDialogBody(
    spanEnv: BookSpanPrimaryEnv,
    chrome: BookSpanPrimaryChrome,
    primaryMetrics: ReaderDisplayMetrics,
    coroutineScope: CoroutineScope,
    clearActiveSelection: () -> Unit
) {
    val spanState = spanEnv.spanState
    val display = spanEnv.display
    val palette = chrome.headerState.palette
    val selectionToolbar = chrome.selectionBridge.textToolbar
    LaunchedEffect(primaryMetrics) {
        spanState.primaryMetrics = primaryMetrics
    }
    val effectiveSecondary = spanState.secondaryMetrics ?: primaryMetrics
    val geometry = remember(primaryMetrics, effectiveSecondary, display.dualScreenRole, display.isS5ProSecondary) {
        resolveDualScreenReaderGeometry(
            primary = primaryMetrics,
            secondary = effectiveSecondary,
            dualScreenRole = display.dualScreenRole,
            isS5ProSecondary = display.isS5ProSecondary
        )
    }
    val plan = remember(
        spanEnv.document,
        display.hideProcess,
        spanState.selectedTurnIndex,
        spanState.expandedProgressTurns,
        spanState.expandedPromptTurns
    ) {
        resolveBookTurnRenderPlan(
            document = spanEnv.document,
            hideProcess = display.hideProcess,
            selectedTurnIndex = spanState.selectedTurnIndex,
            expandedProgressTurns = spanState.expandedProgressTurns,
            expandedPromptTurns = spanState.expandedPromptTurns
        )
    }
    val keyCtx = SpanKeyDispatchContext(
        spanState = spanState,
        plan = plan,
        horizontalScroller = SpanHorizontalScroller(
            registry = chrome.horizontalScrollRegistry,
            scope = coroutineScope,
            useAnimations = palette.useAnimations,
            columnWidthPx = geometry.sharedColumnWidthDp * geometry.primaryRenderDensity.density
        ),
        onMarkInteraction = chrome.onMarkInteraction,
        onDismiss = chrome.onDismiss
    )
    val handleAction: (BookReaderKeyAction) -> Boolean = { action ->
        selectionToolbar.cancelPendingAutoCopy()
        dispatchSpanKeyAction(action, keyCtx)
    }
    val surfaceSpec = buildSpanSurfaceSpec(
        document = spanEnv.document,
        plan = plan,
        geometry = geometry,
        headerState = chrome.headerState,
        headerCallbacks = chrome.headerCallbacks,
        renderStyle = BookBlockRenderStyle(
            fontSizeSp = chrome.headerState.fontSizeSp,
            monoFont = spanEnv.monoFont,
            palette = palette,
            horizontalScrollRegistry = chrome.horizontalScrollRegistry
        ),
        spanState = spanState,
        selectionBridge = chrome.selectionBridge,
        onMarkInteraction = chrome.onMarkInteraction,
        onSelectTurn = { target ->
            chrome.onMarkInteraction()
            selectionToolbar.cancelPendingAutoCopy()
            spanState.selectTurn(target, plan.turnCount)
        },
        onTurnSwipeAction = { action -> handleAction(action) }
    )
    SpanPrimaryFocusableSurface(
        surfaceSpec = surfaceSpec,
        renderDensity = geometry.primaryRenderDensity,
        topIsPrimary = geometry.topIsPrimary,
        handlers = SpanPrimarySurfaceHandlers(
            isSelectionActive = { selectionToolbar.isSelectionActive },
            onClearSelection = clearActiveSelection,
            onKeyAction = handleAction,
            onDismiss = chrome.onDismiss
        )
    )
}

private class SpanPrimarySurfaceHandlers(
    val isSelectionActive: () -> Boolean,
    val onClearSelection: () -> Unit,
    val onKeyAction: (BookReaderKeyAction) -> Boolean,
    val onDismiss: () -> Unit
)

@Composable
private fun SpanPrimaryFocusableSurface(
    surfaceSpec: BookSpanSurfaceSpec,
    renderDensity: Density,
    topIsPrimary: Boolean,
    handlers: SpanPrimarySurfaceHandlers
) {
    val palette = surfaceSpec.headerState.palette
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }
    CompositionLocalProvider(LocalDensity provides renderDensity) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .focusRequester(focusRequester)
                .focusable()
                .onPreviewKeyEvent { keyEv ->
                    if (keyEv.type != KeyEventType.KeyDown) {
                        false
                    } else {
                        val action = resolveBookReaderKeyAction(keyEv.key) ?: return@onPreviewKeyEvent false
                        if (action == BookReaderKeyAction.DISMISS) {
                            handleBookReaderDismissRequest(
                                isSelectionActive = handlers.isSelectionActive(),
                                onClearSelection = handlers.onClearSelection,
                                onDismiss = handlers.onDismiss
                            )
                            true
                        } else {
                            handlers.onKeyAction(action)
                        }
                    }
                },
            color = palette.background
        ) {
            if (topIsPrimary) {
                BookReaderSpanTopSurface(spec = surfaceSpec, enableTextSelection = true)
            } else {
                BookReaderSpanBottomSurface(spec = surfaceSpec, enableTextSelection = true)
            }
        }
    }
}

@Suppress("LongParameterList")
private fun buildSpanSurfaceSpec(
    document: BookDocument,
    plan: BookTurnRenderPlan,
    geometry: DualScreenReaderGeometry,
    headerState: BookHeaderUiState,
    headerCallbacks: BookHeaderCallbacks,
    renderStyle: BookBlockRenderStyle,
    spanState: BookReaderSpanSessionState,
    selectionBridge: BookSelectionBridge?,
    onMarkInteraction: () -> Unit,
    onSelectTurn: (Int) -> Unit,
    onTurnSwipeAction: (BookReaderKeyAction) -> Unit
): BookSpanSurfaceSpec = BookSpanSurfaceSpec(
    document = document,
    plan = plan,
    geometry = geometry,
    headerState = headerState,
    headerCallbacks = headerCallbacks,
    renderStyle = renderStyle,
    spanState = spanState,
    selectionBridge = selectionBridge,
    onMarkInteraction = onMarkInteraction,
    onSelectTurn = onSelectTurn,
    onToggleProgress = {
        onMarkInteraction()
        spanState.toggleProgressForTurn(plan.safeTurnIndex)
    },
    onTogglePrompt = {
        onMarkInteraction()
        spanState.togglePromptForTurn(plan.safeTurnIndex)
    },
    onTurnSwipeAction = onTurnSwipeAction
)

@Composable
internal fun BookReaderSpanSecondaryHost(spec: BookSpanSecondarySpec) {
    val spanState = spec.spanState
    remember(spec.openGeneration, spec.document) {
        spanState.syncForDocument(spec.openGeneration, spec.document)
        true
    }
    val safeFontSp = spec.fontSizeSp.coerceIn(BOOK_READER_MIN_FONT_SP, BOOK_READER_MAX_FONT_SP)
    val effectiveKaleido = spec.kaleidoAccent && spec.visualTheme == DeckVisualTheme.EINK_MONOCHROME
    val palette = remember(spec.visualTheme, effectiveKaleido) {
        resolveBookReaderPalette(spec.visualTheme, effectiveKaleido)
    }
    val rawDensity = LocalDensity.current
    val secondaryXdpi = LocalContext.current.resources.displayMetrics.xdpi

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
    ) {
        val currentSecondaryMetrics = ReaderDisplayMetrics(
            widthPx = constraints.maxWidth.coerceAtLeast(1),
            heightPx = constraints.maxHeight.coerceAtLeast(1),
            density = rawDensity.density,
            fontScale = rawDensity.fontScale,
            xdpi = secondaryXdpi
        )
        BookReaderSpanSecondaryBody(
            spec = spec,
            secondaryMetrics = currentSecondaryMetrics,
            palette = palette,
            safeFontSp = safeFontSp,
            effectiveKaleido = effectiveKaleido
        )
    }
}

@Composable
private fun BookReaderSpanSecondaryBody(
    spec: BookSpanSecondarySpec,
    secondaryMetrics: ReaderDisplayMetrics,
    palette: BookReaderPalette,
    safeFontSp: Float,
    effectiveKaleido: Boolean
) {
    val spanState = spec.spanState
    val monoFont = LocalCyberMonoFont.current
    val horizontalRegistry = remember { BookHorizontalScrollRegistry() }
    val copyFlash = rememberBookCopyFlashState(
        openGeneration = spec.openGeneration,
        externalKind = spanState.copyFlashKind,
        onExternalTrigger = spanState::triggerCopyFlash
    )
    LaunchedEffect(secondaryMetrics) {
        spanState.secondaryMetrics = secondaryMetrics
    }
    val effectivePrimary = spanState.primaryMetrics ?: secondaryMetrics
    val geometry = remember(effectivePrimary, secondaryMetrics, spec.dualScreenRole, spec.isS5ProSecondary) {
        resolveDualScreenReaderGeometry(
            primary = effectivePrimary,
            secondary = secondaryMetrics,
            dualScreenRole = spec.dualScreenRole,
            isS5ProSecondary = spec.isS5ProSecondary
        )
    }
    val plan = remember(
        spec.document,
        spec.hideProcess,
        spanState.selectedTurnIndex,
        spanState.expandedProgressTurns,
        spanState.expandedPromptTurns
    ) {
        resolveBookTurnRenderPlan(
            document = spec.document,
            hideProcess = spec.hideProcess,
            selectedTurnIndex = spanState.selectedTurnIndex,
            expandedProgressTurns = spanState.expandedProgressTurns,
            expandedPromptTurns = spanState.expandedPromptTurns
        )
    }
    val headerState = BookHeaderUiState(
        document = spec.document,
        fontSizeSp = safeFontSp,
        hideProcess = spec.hideProcess,
        kaleidoAccent = effectiveKaleido,
        kaleidoToggleVisible = spec.visualTheme == DeckVisualTheme.EINK_MONOCHROME,
        isRefreshing = spec.isRefreshing,
        canJumpLatest = canReaderJumpLatest(plan.viewportItems.size, spanState.canScrollForward),
        isPerTurnMode = plan.isPerTurnMode,
        dualScreenSpanAvailable = true,
        dualScreenSpanEnabled = true,
        palette = palette
    )
    val headerCallbacks = buildBookHeaderCallbacks(
        callbacks = spec.callbacks,
        fontSizeSp = safeFontSp,
        copyText = plan.copySourceText,
        onCancelPendingAutoCopy = {},
        onCopiedAllFlash = { copyFlash.trigger(BookCopyFlashKind.ALL) }
    )
    val surfaceSpec = buildSpanSurfaceSpec(
        document = spec.document,
        plan = plan,
        geometry = geometry,
        headerState = headerState,
        headerCallbacks = headerCallbacks,
        renderStyle = BookBlockRenderStyle(
            fontSizeSp = safeFontSp,
            monoFont = monoFont,
            palette = palette,
            horizontalScrollRegistry = horizontalRegistry
        ),
        spanState = spanState,
        selectionBridge = null,
        onMarkInteraction = spec.callbacks.onMarkInteraction,
        onSelectTurn = { target ->
            spec.callbacks.onMarkInteraction()
            spanState.selectTurn(target, plan.turnCount)
        },
        onTurnSwipeAction = { action ->
            when (action) {
                BookReaderKeyAction.PREV_TURN -> if (plan.isPerTurnMode && spanState.selectedTurnIndex > 0) {
                    spec.callbacks.onMarkInteraction()
                    spanState.selectTurn(spanState.selectedTurnIndex - 1, plan.turnCount)
                }
                BookReaderKeyAction.NEXT_TURN ->
                    if (plan.isPerTurnMode && spanState.selectedTurnIndex < plan.turnCount - 1) {
                        spec.callbacks.onMarkInteraction()
                        spanState.selectTurn(spanState.selectedTurnIndex + 1, plan.turnCount)
                    }
                else -> Unit
            }
        }
    )
    CompositionLocalProvider(LocalDensity provides geometry.secondaryRenderDensity) {
        if (geometry.topIsPrimary) {
            BookReaderSpanBottomSurface(spec = surfaceSpec, enableTextSelection = false)
        } else {
            BookReaderSpanTopSurface(spec = surfaceSpec, enableTextSelection = false)
        }
    }
}

private class SpanHorizontalScroller(
    val registry: BookHorizontalScrollRegistry,
    val scope: CoroutineScope,
    val useAnimations: Boolean,
    val columnWidthPx: Float
)

private class SpanKeyDispatchContext(
    val spanState: BookReaderSpanSessionState,
    val plan: BookTurnRenderPlan,
    val horizontalScroller: SpanHorizontalScroller,
    val onMarkInteraction: () -> Unit,
    val onDismiss: () -> Unit
)

private fun dispatchSpanKeyAction(action: BookReaderKeyAction, ctx: SpanKeyDispatchContext): Boolean {
    ctx.onMarkInteraction()
    return when (action) {
        BookReaderKeyAction.PREV_TURN -> dispatchSpanTurnStep(-1, ctx)
        BookReaderKeyAction.NEXT_TURN -> dispatchSpanTurnStep(1, ctx)
        BookReaderKeyAction.SCROLL_LEFT -> scrollSpanHorizontal(-1, ctx)
        BookReaderKeyAction.SCROLL_RIGHT -> scrollSpanHorizontal(1, ctx)
        BookReaderKeyAction.DISMISS -> {
            ctx.onDismiss()
            true
        }
        else -> dispatchSpanVerticalAction(action, ctx.spanState)
    }
}

private fun dispatchSpanVerticalAction(action: BookReaderKeyAction, spanState: BookReaderSpanSessionState): Boolean =
    when (action) {
        BookReaderKeyAction.PAGE_UP -> {
            spanState.stepPage(-1)
            true
        }
        BookReaderKeyAction.PAGE_DOWN -> {
            spanState.stepPage(1)
            true
        }
        BookReaderKeyAction.SCROLL_UP -> {
            spanState.stepVertical(-1)
            true
        }
        BookReaderKeyAction.SCROLL_DOWN -> {
            spanState.stepVertical(1)
            true
        }
        BookReaderKeyAction.JUMP_TOP -> {
            spanState.jumpToTop()
            true
        }
        BookReaderKeyAction.JUMP_LATEST -> {
            spanState.jumpToBottom()
            true
        }
        else -> false
    }

private fun dispatchSpanTurnStep(delta: Int, ctx: SpanKeyDispatchContext): Boolean {
    if (!ctx.plan.isPerTurnMode) return false
    val target = ctx.spanState.selectedTurnIndex + delta
    if (target !in 0 until ctx.plan.turnCount) return false
    ctx.spanState.selectTurn(target, ctx.plan.turnCount)
    return true
}

private fun scrollSpanHorizontal(direction: Int, ctx: SpanKeyDispatchContext): Boolean {
    val scroller = ctx.horizontalScroller
    val candidateKeys = ctx.plan.viewportItems.mapNotNull { (it as? BookViewportItem.BlockItem)?.blockKey }
    val target = scroller.registry.resolveTarget(candidateKeys) ?: return false
    val deltaPx = (scroller.columnWidthPx * HORIZONTAL_SCROLL_WING_FRACTION).coerceIn(64f, 240f) * direction
    scroller.scope.launch {
        if (scroller.useAnimations) {
            target.animateScrollBy(deltaPx)
        } else {
            target.scrollBy(deltaPx)
        }
    }
    return true
}

@Composable
private fun BookReaderSpanTopSurface(spec: BookSpanSurfaceSpec, enableTextSelection: Boolean) {
    val palette = spec.headerState.palette
    val dividerThickness = if (palette.isEink) 1.dp else 0.5.dp
    val viewportSpec =
        buildSpanViewportSpec(spec = spec, isTopSurface = true, enableTextSelection = enableTextSelection)
    val safeTopEdgeModifier = Modifier
        .fillMaxSize()
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))

    if (spec.geometry.useSideWingControls) {
        Row(modifier = safeTopEdgeModifier.background(palette.background)) {
            BookSpanLeftWingControls(
                spec = spec,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start))
            )
            VerticalDivider(thickness = dividerThickness, color = palette.divider)
            BookReaderSpanViewport(
                spec = viewportSpec,
                modifier = Modifier
                    .width(spec.geometry.sharedColumnWidthDp.dp)
                    .fillMaxHeight()
            )
            VerticalDivider(thickness = dividerThickness, color = palette.divider)
            BookSpanRightWingControls(
                spec = spec,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.End))
            )
        }
    } else {
        Column(
            modifier = safeTopEdgeModifier
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .background(palette.background)
        ) {
            BookReaderHeader(state = spec.headerState, callbacks = spec.headerCallbacks)
            HorizontalDivider(thickness = dividerThickness, color = palette.toolbarBorder)
            if (spec.plan.isPerTurnMode && spec.plan.turnCount > 1) {
                BookTurnSwitcherBar(
                    turnCount = spec.plan.turnCount,
                    selectedTurnIndex = spec.plan.safeTurnIndex,
                    palette = palette,
                    onSelectTurn = spec.onSelectTurn
                )
                HorizontalDivider(thickness = dividerThickness, color = palette.toolbarBorder)
            }
            BookReaderSpanViewport(
                spec = viewportSpec,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            )
        }
    }
}

@Composable
private fun BookReaderSpanBottomSurface(spec: BookSpanSurfaceSpec, enableTextSelection: Boolean) {
    val palette = spec.headerState.palette
    val spanState = spec.spanState
    val dividerThickness = if (palette.isEink) 1.dp else 0.5.dp
    val viewportSpec =
        buildSpanViewportSpec(spec = spec, isTopSurface = false, enableTextSelection = enableTextSelection)
    DisposableEffect(spanState) {
        spanState.updateFloatingClearanceDp(BOOK_FLOATING_PAGER_CLEARANCE_DP)
        onDispose {
            spanState.updateFloatingClearanceDp(0f)
        }
    }
    val floatingControlsState = BookFloatingPageControlsState(
        canScrollBackward = spanState.canScrollBackward,
        canScrollForward = spanState.canScrollForward,
        palette = palette,
        onPrevPage = {
            spec.onMarkInteraction()
            spanState.stepPage(-1)
        },
        onNextPage = {
            spec.onMarkInteraction()
            spanState.stepPage(1)
        }
    )

    if (spec.geometry.useSideWingControls) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.background)
        ) {
            BookReaderSpanViewport(
                spec = viewportSpec,
                modifier = Modifier.fillMaxSize()
            )
            BookFloatingPageArrowsOverlay(
                state = floatingControlsState,
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                    )
            )
        }
    } else {
        val footerState = BookFooterUiState(
            progress = BookScrollProgress(
                percent = spanState.scrollPercent,
                canScrollBackward = spanState.canScrollBackward,
                canScrollForward = spanState.canScrollForward
            ),
            canJumpLatest = spanState.canScrollForward,
            copyFlashKind = spanState.copyFlashKind,
            selectionCopyAvailable = spec.selectionBridge?.uiSnapshot?.canCopy == true,
            palette = palette
        )
        val footerCallbacks = BookFooterCallbacks(
            onJumpTop = {
                spec.onMarkInteraction()
                spanState.jumpToTop()
            },
            onJumpLatest = {
                spec.onMarkInteraction()
                spanState.jumpToBottom()
            },
            onCopySelectionNow = {
                spec.selectionBridge?.textToolbar?.triggerPendingCopy()
            }
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.background)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                BookReaderSpanViewport(
                    spec = viewportSpec,
                    modifier = Modifier.fillMaxSize()
                )
                BookFloatingPageArrowsOverlay(
                    state = floatingControlsState,
                    modifier = Modifier.fillMaxSize()
                )
            }
            HorizontalDivider(thickness = dividerThickness, color = palette.toolbarBorder)
            BookReaderFooter(state = footerState, callbacks = footerCallbacks)
        }
    }
}

private fun buildSpanViewportSpec(
    spec: BookSpanSurfaceSpec,
    isTopSurface: Boolean,
    enableTextSelection: Boolean
): BookSpanViewportSpec = BookSpanViewportSpec(
    isTopSurface = isTopSurface,
    enableTextSelection = enableTextSelection,
    columnWidthDp = spec.geometry.sharedColumnWidthDp,
    document = spec.document,
    viewportItems = spec.plan.viewportItems,
    canSwitchTurns = spec.plan.isPerTurnMode && spec.plan.turnCount > 1,
    renderStyle = spec.renderStyle,
    spanState = spec.spanState,
    selectionBridge = spec.selectionBridge,
    onShowProcess = spec.headerCallbacks.onToggleHideProcess,
    onToggleProgress = spec.onToggleProgress,
    promptExpandedOverride = spec.plan.promptExpanded,
    onTogglePrompt = spec.onTogglePrompt,
    onTurnSwipeAction = spec.onTurnSwipeAction,
    onMarkInteraction = spec.onMarkInteraction
)

@Composable
private fun BookSpanWingContainer(
    palette: BookReaderPalette,
    modifier: Modifier = Modifier,
    topContent: @Composable ColumnScope.() -> Unit,
    bottomContent: @Composable ColumnScope.() -> Unit
) {
    DisableSelection {
        BoxWithConstraints(modifier = modifier.background(palette.toolbarBackground)) {
            if (maxHeight >= MIN_NON_SCROLL_WING_HEIGHT_DP.dp) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 10.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    topContent()
                    Spacer(modifier = Modifier.weight(1f))
                    bottomContent()
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    topContent()
                    bottomContent()
                }
            }
        }
    }
}

@Composable
private fun BookSpanLeftWingControls(spec: BookSpanSurfaceSpec, modifier: Modifier = Modifier) {
    val strings = LocalAppStrings.current
    val palette = spec.headerState.palette
    val displayTitle = resolveBookReaderDisplayTitle(spec.document.title, strings.overlays.readerDefaultTitle)
    val displaySource = resolveBookSourceDisplayLabel(spec.document.sourceLabel, strings).ifBlank {
        strings.common.none
    }

    BookSpanWingContainer(
        palette = palette,
        modifier = modifier,
        topContent = {
            Text(
                text = displayTitle,
                color = palette.ink,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            if (spec.plan.isPerTurnMode && spec.plan.turnCount > 1) {
                HorizontalDivider(color = palette.divider)
                BookSpanWingTurnPager(
                    turnCount = spec.plan.turnCount,
                    selectedTurnIndex = spec.plan.safeTurnIndex,
                    palette = palette,
                    onSelectTurn = spec.onSelectTurn
                )
            }

            HorizontalDivider(color = palette.divider)

            if (spec.document.hasProcessBlocks || spec.headerState.hideProcess) {
                BookCompactRawSegmentedControl(
                    hideProcess = spec.headerState.hideProcess,
                    palette = palette,
                    onToggleHideProcess = spec.headerCallbacks.onToggleHideProcess
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                BookTextActionButton(
                    label = "A−",
                    palette = palette,
                    onClick = spec.headerCallbacks.onDecreaseFont,
                    modifier = Modifier.size(48.dp),
                    style = BookActionButtonStyle(
                        enabled = spec.headerState.fontSizeSp > BOOK_READER_MIN_FONT_SP,
                        horizontalPad = 0.dp
                    )
                )
                Text(
                    text = "${spec.headerState.fontSizeSp.roundToInt()}",
                    color = palette.ink,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                BookTextActionButton(
                    label = "A+",
                    palette = palette,
                    onClick = spec.headerCallbacks.onIncreaseFont,
                    modifier = Modifier.size(48.dp),
                    style = BookActionButtonStyle(
                        enabled = spec.headerState.fontSizeSp < BOOK_READER_MAX_FONT_SP,
                        horizontalPad = 0.dp
                    )
                )
            }

            BookSpanTogglePill(
                spanEnabled = true,
                palette = palette,
                onClick = spec.headerCallbacks.onToggleDualScreenSpan
            )
        },
        bottomContent = {
            Text(
                text = "${strings.overlays.readerSourcePrefix}$displaySource",
                color = palette.mutedInk,
                fontSize = 11.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    )
}

@Composable
private fun BookSpanRightWingControls(spec: BookSpanSurfaceSpec, modifier: Modifier = Modifier) {
    val strings = LocalAppStrings.current
    val palette = spec.headerState.palette
    val spanState = spec.spanState
    val copyLabel = if (spec.plan.isPerTurnMode) strings.overlays.readerCopyTurn else strings.overlays.readerCopyAll
    val statusText = when (spanState.copyFlashKind) {
        BookCopyFlashKind.SELECTION -> strings.overlays.readerSelectionCopied
        BookCopyFlashKind.ALL -> strings.overlays.readerCopied
        null -> "${spanState.scrollPercent}%"
    }
    val statusColor = if (spanState.copyFlashKind != null) palette.accent else palette.ink

    BookSpanWingContainer(
        palette = palette,
        modifier = modifier,
        topContent = {
            BookSpanRightWingHeaderAndCopy(spec = spec, copyLabel = copyLabel)
        },
        bottomContent = {
            BookSpanRightWingNavigation(
                spec = spec,
                statusText = statusText,
                statusColor = statusColor
            )
        }
    )
}

@Composable
private fun BookSpanRightWingHeaderAndCopy(spec: BookSpanSurfaceSpec, copyLabel: String) {
    val strings = LocalAppStrings.current
    val palette = spec.headerState.palette
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        BookTextActionButton(
            label = "↻",
            palette = palette,
            onClick = spec.headerCallbacks.onRefresh,
            modifier = Modifier.size(48.dp),
            style = BookActionButtonStyle(
                enabled = !spec.headerState.isRefreshing,
                horizontalPad = 0.dp,
                contentDescription = strings.overlays.readerRefresh
            )
        )
        BookTextActionButton(
            label = "✕",
            palette = palette,
            onClick = spec.headerCallbacks.onDismiss,
            modifier = Modifier.size(48.dp),
            style = BookActionButtonStyle(
                horizontalPad = 0.dp,
                contentDescription = strings.common.close
            )
        )
    }

    HorizontalDivider(color = palette.divider)

    if (spec.selectionBridge?.uiSnapshot?.canCopy == true) {
        WingFullActionButton(
            label = strings.overlays.readerCopySelection,
            visual = WingButtonVisual(emphasized = true, enabled = true, palette = palette),
            onClick = { spec.selectionBridge.textToolbar.triggerPendingCopy() }
        )
    } else {
        WingFullActionButton(
            label = copyLabel,
            visual = WingButtonVisual(emphasized = false, enabled = true, palette = palette),
            onClick = spec.headerCallbacks.onCopy
        )
    }

    if (spec.headerState.kaleidoToggleVisible) {
        val kaleidoSuffix = if (spec.headerState.kaleidoAccent) {
            strings.overlays.readerToggleOn
        } else {
            strings.overlays.readerToggleOff
        }
        WingFullActionButton(
            label = "${strings.overlays.readerKaleidoLabel}: $kaleidoSuffix",
            visual = WingButtonVisual(emphasized = spec.headerState.kaleidoAccent, enabled = true, palette = palette),
            onClick = spec.headerCallbacks.onToggleKaleidoAccent
        )
    }
}

@Composable
private fun ColumnScope.BookSpanRightWingNavigation(spec: BookSpanSurfaceSpec, statusText: String, statusColor: Color) {
    val strings = LocalAppStrings.current
    val palette = spec.headerState.palette
    val spanState = spec.spanState

    Text(
        text = statusText,
        color = statusColor,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.align(Alignment.CenterHorizontally)
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        WingFullActionButton(
            label = "⤒",
            visual = WingButtonVisual(emphasized = false, enabled = spanState.canScrollBackward, palette = palette),
            onClick = {
                spec.onMarkInteraction()
                spanState.jumpToTop()
            },
            modifier = Modifier.weight(1f)
        )
        WingFullActionButton(
            label = "⤓",
            visual = WingButtonVisual(emphasized = false, enabled = spanState.canScrollForward, palette = palette),
            onClick = {
                spec.onMarkInteraction()
                spanState.jumpToBottom()
            },
            modifier = Modifier.weight(1f)
        )
    }

    WingPageStepButton(
        pointingDown = false,
        visual = WingButtonVisual(emphasized = false, enabled = spanState.canScrollBackward, palette = palette),
        contentDescription = strings.overlays.readerPrevPage,
        onClick = {
            spec.onMarkInteraction()
            spanState.stepPage(-1)
        }
    )
    WingPageStepButton(
        pointingDown = true,
        visual = WingButtonVisual(emphasized = true, enabled = spanState.canScrollForward, palette = palette),
        contentDescription = strings.overlays.readerNextPage,
        onClick = {
            spec.onMarkInteraction()
            spanState.stepPage(1)
        }
    )
}

@Composable
private fun BookSpanWingTurnPager(
    turnCount: Int,
    selectedTurnIndex: Int,
    palette: BookReaderPalette,
    onSelectTurn: (Int) -> Unit
) {
    val strings = LocalAppStrings.current
    val iconColor = if (palette.isEink) palette.ink else palette.mutedInk
    DisableSelection {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BookChatBubbleIcon(
                    color = iconColor,
                    modifier = Modifier.size(15.dp)
                )
                BookTurnDotTrack(
                    turnCount = turnCount,
                    selectedTurnIndex = selectedTurnIndex,
                    palette = palette,
                    onSelectTurn = onSelectTurn,
                    dotHitSize = DpSize(30.dp, 36.dp)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                WingTurnStepButton(
                    pointingRight = false,
                    visual = WingButtonVisual(
                        emphasized = false,
                        enabled = selectedTurnIndex > 0,
                        palette = palette
                    ),
                    contentDescription = strings.overlays.readerPrevTurn,
                    onClick = { onSelectTurn(resolveBookTurnStepIndex(selectedTurnIndex, -1, turnCount)) },
                    modifier = Modifier.weight(1f)
                )
                WingTurnStepButton(
                    pointingRight = true,
                    visual = WingButtonVisual(
                        emphasized = false,
                        enabled = selectedTurnIndex < turnCount - 1,
                        palette = palette
                    ),
                    contentDescription = strings.overlays.readerNextTurn,
                    onClick = { onSelectTurn(resolveBookTurnStepIndex(selectedTurnIndex, 1, turnCount)) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun WingTurnStepButton(
    pointingRight: Boolean,
    visual: WingButtonVisual,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    WingActionSurface(
        visual = visual,
        contentDescription = contentDescription,
        onClick = onClick,
        modifier = modifier
    ) { fgColor ->
        Box(contentAlignment = Alignment.Center) {
            BookTurnArrowIcon(
                pointingRight = pointingRight,
                color = fgColor,
                modifier = Modifier.size(12.dp)
            )
        }
    }
}

@Composable
private fun WingPageStepButton(
    pointingDown: Boolean,
    visual: WingButtonVisual,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    WingActionSurface(
        visual = visual,
        contentDescription = contentDescription,
        onClick = onClick,
        modifier = modifier
    ) { fgColor ->
        Box(contentAlignment = Alignment.Center) {
            BookPageArrowIcon(
                pointingDown = pointingDown,
                color = fgColor,
                modifier = Modifier.size(13.dp)
            )
        }
    }
}

private class WingButtonVisual(
    val emphasized: Boolean,
    val enabled: Boolean,
    val palette: BookReaderPalette
)

@Composable
private fun WingActionSurface(
    visual: WingButtonVisual,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (fgColor: Color) -> Unit
) {
    val palette = visual.palette
    val emphasized = visual.emphasized
    val enabled = visual.enabled
    val bgColor = when {
        !enabled -> Color.Transparent
        emphasized -> palette.activePillBg
        else -> palette.surface
    }
    val fgColor = when {
        !enabled -> palette.disabledInk
        emphasized -> palette.activePillText
        else -> palette.ink
    }
    val border = if (emphasized && enabled) null else BorderStroke(1.dp, palette.border)
    val semanticsModifier = if (contentDescription != null) {
        Modifier.semantics { this.contentDescription = contentDescription }
    } else {
        Modifier
    }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 44.dp)
            .clip(RoundedCornerShape(6.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled,
                onClick = onClick
            )
            .then(semanticsModifier),
        shape = RoundedCornerShape(6.dp),
        color = bgColor,
        border = border
    ) {
        content(fgColor)
    }
}

@Composable
private fun WingFullActionButton(
    label: String,
    visual: WingButtonVisual,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    WingActionSurface(
        visual = visual,
        contentDescription = null,
        onClick = onClick,
        modifier = modifier
    ) { fgColor ->
        Box(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = fgColor,
                fontSize = 13.sp,
                fontWeight = if (visual.emphasized && visual.enabled) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun BookReaderSpanViewport(spec: BookSpanViewportSpec, modifier: Modifier = Modifier) {
    val spanState = spec.spanState
    val palette = spec.renderStyle.palette
    val density = LocalDensity.current.density.coerceAtLeast(MIN_READER_DENSITY)
    val latestTurnSwipeAction by rememberUpdatedState(spec.onTurnSwipeAction)
    val latestCanSwitchTurns by rememberUpdatedState(spec.canSwitchTurns)
    val latestMarkInteraction by rememberUpdatedState(spec.onMarkInteraction)
    val flingBehavior = if (palette.useAnimations) ScrollableDefaults.flingBehavior() else EinkZeroFlingBehavior
    val scrollableState = rememberScrollableState { deltaPx ->
        latestMarkInteraction()
        val wantedDp = -deltaPx / density
        val consumedDp = spanState.scrollByDp(wantedDp)
        -consumedDp * density
    }
    val isSelectionActiveProvider: () -> Boolean = if (spec.enableTextSelection && spec.selectionBridge != null) {
        { spec.selectionBridge.textToolbar.isSelectionActive }
    } else {
        { false }
    }
    val viewportCallbacks = remember(spec) {
        BookViewportCallbacks(
            onViewportSizeChanged = { _, _ -> },
            isUserScrolling = { scrollableState.isScrollInProgress },
            isSelectionActive = isSelectionActiveProvider,
            onTurnSwipeAction = spec.onTurnSwipeAction,
            onShowProcess = spec.onShowProcess,
            onToggleProgress = spec.onToggleProgress,
            promptExpandedOverride = spec.promptExpandedOverride,
            onTogglePromptExpanded = spec.onTogglePrompt
        )
    }

    Box(
        modifier = modifier
            .onSizeChanged { size ->
                val heightDp = size.height / density
                if (spec.isTopSurface) {
                    spanState.updateTopViewportHeightDp(heightDp)
                } else {
                    spanState.updateBottomViewportHeightDp(heightDp)
                }
            }
            .pointerInput(scrollableState, spec.isTopSurface, spec.enableTextSelection) {
                handleBookReaderHorizontalTurnSwipe(
                    minSwipeDistancePx = maxOf(
                        BOOK_SWIPE_MIN_DISTANCE_DP.dp.toPx(),
                        viewConfiguration.touchSlop * BOOK_SWIPE_SLOP_MULT
                    ),
                    canSwitchTurnsProvider = { latestCanSwitchTurns },
                    isScrollingProvider = { scrollableState.isScrollInProgress },
                    isSelectionActiveProvider = isSelectionActiveProvider,
                    onTurnSwipeAction = { action -> latestTurnSwipeAction(action) }
                )
            }
            .scrollable(
                state = scrollableState,
                orientation = Orientation.Vertical,
                enabled = spanState.maxOffsetDp > DIMENSION_CHANGE_EPSILON_DP,
                flingBehavior = flingBehavior
            )
    ) {
        BookSpanViewportBody(
            spec = spec,
            density = density,
            viewportCallbacks = viewportCallbacks
        )
    }
}

@Composable
private fun BoxScope.BookSpanViewportBody(
    spec: BookSpanViewportSpec,
    density: Float,
    viewportCallbacks: BookViewportCallbacks
) {
    val palette = spec.renderStyle.palette
    val sidePad = computeReaderSidePaddingDp(spec.columnWidthDp, spec.renderStyle.fontSizeSp).dp
    if (spec.viewportItems.isEmpty()) {
        if (spec.isTopSurface) {
            Box(
                modifier = Modifier
                    .width(spec.columnWidthDp.dp)
                    .fillMaxHeight()
                    .align(Alignment.Center)
                    .padding(horizontal = sidePad, vertical = 16.dp)
            ) {
                BookEmptyState(
                    hasProcessBlocks = spec.document.hasProcessBlocks,
                    palette = palette,
                    onShowProcess = spec.onShowProcess
                )
            }
        }
        return
    }
    val spanState = spec.spanState
    val canvasContent: @Composable () -> Unit = {
        BookSpanSyncedCanvas(
            scrollOffsetDpProvider = {
                if (spec.isTopSurface) spanState.offsetDp else spanState.offsetDp + spanState.topViewportHeightDp
            },
            modifier = Modifier.fillMaxSize()
        ) {
            Column(
                modifier = Modifier
                    .width(spec.columnWidthDp.dp)
                    .onSizeChanged { size ->
                        if (spec.isTopSurface) spanState.updateContentHeightDp(size.height / density)
                    }
                    .padding(horizontal = sidePad)
                    .padding(top = 16.dp, bottom = 20.dp)
            ) {
                spec.viewportItems.forEachIndexed { index, item ->
                    BookViewportRowItem(
                        item = item,
                        isFirst = index == 0,
                        renderStyle = spec.renderStyle,
                        callbacks = viewportCallbacks
                    )
                }
            }
        }
    }
    if (spec.enableTextSelection && spec.selectionBridge != null) {
        CompositionLocalProvider(
            LocalTextToolbar provides spec.selectionBridge.textToolbar,
            LocalClipboardManager provides spec.selectionBridge.clipboardManager,
            LocalTextSelectionColors provides spec.selectionBridge.selectionColors
        ) {
            SelectionContainer(modifier = Modifier.fillMaxSize()) {
                canvasContent()
            }
        }
    } else {
        canvasContent()
    }
}

@Composable
private fun BookSpanSyncedCanvas(
    scrollOffsetDpProvider: () -> Float,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Layout(
        content = content,
        modifier = modifier.clipToBounds()
    ) { measurables, constraints ->
        val childConstraints = constraints.copy(
            minWidth = 0,
            minHeight = 0,
            maxHeight = Constraints.Infinity
        )
        val placeable = measurables.firstOrNull()?.measure(childConstraints)
        layout(constraints.maxWidth, constraints.maxHeight) {
            if (placeable != null) {
                val scrollPx = (scrollOffsetDpProvider() * density).roundToInt()
                val x = ((constraints.maxWidth - placeable.width) / 2).coerceAtLeast(0)
                placeable.placeRelative(x = x, y = -scrollPx)
            }
        }
    }
}
