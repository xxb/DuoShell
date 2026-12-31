/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import kotlinx.coroutines.CoroutineScope

@Composable
fun EinkBookReaderModal(
    document: BookDocument,
    display: EinkBookReaderDisplayState,
    callbacks: EinkBookReaderModalCallbacks
) {
    SharedEinkBookReaderModal(
        document = document,
        display = display,
        callbacks = callbacks
    )
}

@Composable
fun SharedEinkBookReaderModal(
    document: BookDocument,
    display: EinkBookReaderDisplayState,
    callbacks: EinkBookReaderModalCallbacks
) {
    val safeFontSp = display.fontSizeSp.coerceIn(BOOK_READER_MIN_FONT_SP, BOOK_READER_MAX_FONT_SP)
    val visualTheme = display.visualTheme ?: LocalDeckVisualTheme.current
    val kaleidoToggleVisible = visualTheme == DeckVisualTheme.EINK_MONOCHROME && display.kaleidoToggleVisible
    val effectiveKaleidoAccent = display.kaleidoAccent && kaleidoToggleVisible
    val palette = remember(visualTheme, effectiveKaleidoAccent) {
        resolveBookReaderPalette(visualTheme, effectiveKaleidoAccent)
    }
    val monoFont = LocalCyberMonoFont.current
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val horizontalScrollRegistry = remember { BookHorizontalScrollRegistry() }
    val copyFlash = rememberBookCopyFlashState(display.openGeneration)
    val selectionBridge = rememberBookSelectionBridge(
        isEink = palette.isEink,
        listState = listState,
        callbacks = callbacks,
        palette = palette,
        onCopyFlash = copyFlash.trigger
    )
    val turnState = rememberBookTurnViewportState(document, display) {
        callbacks.onMarkInteraction()
        selectionBridge.textToolbar.cancelPendingAutoCopy()
    }
    val scrollProgress = rememberBookScrollProgress(
        listState = listState,
        spec = BookScrollPositionSpec(
            document = document,
            openGeneration = display.openGeneration,
            totalItems = turnState.viewportItems.size,
            anchorVisibleIndex = turnState.anchorVisibleIndex,
            isPerTurnMode = turnState.isPerTurnMode,
            selectedTurnIndex = turnState.safeTurnIndex
        )
    )
    val headerState = buildModalHeaderUiState(
        document = document,
        fontSizeSp = safeFontSp,
        display = display,
        kaleidoAccent = effectiveKaleidoAccent,
        kaleidoToggleVisible = kaleidoToggleVisible,
        turnState = turnState,
        scrollProgress = scrollProgress,
        palette = palette
    )
    val copySourceText = remember(document, turnState.activeTurn, display.hideProcess, turnState.progressExpanded) {
        turnState.activeTurn?.toCopyPlainText(
            hideProcess = display.hideProcess,
            includeProgress = turnState.progressExpanded
        ) ?: document.toPlainText(hideProcess = display.hideProcess)
    }
    val headerCallbacks = buildBookHeaderCallbacks(
        callbacks = callbacks,
        fontSizeSp = headerState.fontSizeSp,
        copyText = copySourceText,
        onCancelPendingAutoCopy = selectionBridge.textToolbar::cancelPendingAutoCopy,
        onCopiedAllFlash = { copyFlash.trigger(BookCopyFlashKind.ALL) }
    )
    BookReaderSingleScreenDialog(
        runtime = BookSingleModalRuntime(
            document = document,
            display = display,
            turnState = turnState,
            progress = scrollProgress,
            listState = listState,
            callbacks = callbacks
        ),
        chrome = BookSingleDialogChrome(
            headerState = headerState,
            headerCallbacks = headerCallbacks,
            selectionBridge = selectionBridge,
            horizontalScrollRegistry = horizontalScrollRegistry,
            onDismiss = callbacks.onDismiss
        ),
        monoFont = monoFont,
        scope = coroutineScope,
        copyFlashKind = copyFlash.kind
    )
}

@Composable
private fun rememberBookScrollProgress(listState: LazyListState, spec: BookScrollPositionSpec): BookScrollProgress {
    LaunchedEffect(spec.openGeneration, spec.isPerTurnMode, spec.selectedTurnIndex) {
        if (spec.totalItems <= 0) return@LaunchedEffect
        val target = if (spec.isPerTurnMode) 0 else spec.anchorVisibleIndex.coerceIn(0, spec.totalItems - 1)
        listState.scrollToItem(target)
    }
    LaunchedEffect(spec.document, spec.totalItems) {
        if (spec.totalItems > 0 && listState.firstVisibleItemIndex >= spec.totalItems) {
            listState.scrollToItem(spec.totalItems - 1)
        }
    }
    val scrollProgress by remember(spec.totalItems) {
        derivedStateOf {
            BookScrollProgress(
                percent = computeReaderScrollPercent(
                    firstVisibleIndex = listState.firstVisibleItemIndex,
                    firstVisibleOffsetPx = listState.firstVisibleItemScrollOffset,
                    totalItems = spec.totalItems,
                    canScrollForward = listState.canScrollForward,
                    canScrollBackward = listState.canScrollBackward
                ),
                canScrollBackward = listState.canScrollBackward,
                canScrollForward = listState.canScrollForward
            )
        }
    }
    return scrollProgress
}

private data class BookTurnViewportState(
    val isPerTurnMode: Boolean,
    val safeTurnIndex: Int,
    val progressExpanded: Boolean,
    val promptExpandedOverride: Boolean?,
    val viewportItems: List<BookViewportItem>,
    val anchorVisibleIndex: Int,
    val activeTurn: BookTurn?,
    val selectTurn: (Int) -> Unit,
    val toggleProgress: () -> Unit,
    val togglePrompt: (() -> Unit)?
)

@Composable
private fun rememberBookTurnViewportState(
    document: BookDocument,
    display: EinkBookReaderDisplayState,
    onInteractionBeforeChange: () -> Unit
): BookTurnViewportState {
    var localSelectedTurnIndex by remember(display.openGeneration) {
        mutableIntStateOf(document.turns.lastIndex.coerceAtLeast(0))
    }
    var localExpandedProgressTurns by remember(display.openGeneration, document) {
        mutableStateOf(emptySet<Int>())
    }
    val plan = remember(document, display.hideProcess, localSelectedTurnIndex, localExpandedProgressTurns) {
        resolveBookTurnRenderPlan(
            document = document,
            hideProcess = display.hideProcess,
            selectedTurnIndex = localSelectedTurnIndex,
            expandedProgressTurns = localExpandedProgressTurns,
            expandedPromptTurns = emptySet()
        )
    }
    return BookTurnViewportState(
        isPerTurnMode = plan.isPerTurnMode,
        safeTurnIndex = plan.safeTurnIndex,
        progressExpanded = plan.progressExpanded,
        promptExpandedOverride = null,
        viewportItems = plan.viewportItems,
        anchorVisibleIndex = plan.anchorVisibleIndex,
        activeTurn = plan.activeTurn,
        selectTurn = { target ->
            if (plan.isPerTurnMode) {
                onInteractionBeforeChange()
                localSelectedTurnIndex = target.coerceIn(0, document.turns.lastIndex)
            }
        },
        toggleProgress = {
            onInteractionBeforeChange()
            localExpandedProgressTurns = if (plan.safeTurnIndex in localExpandedProgressTurns) {
                localExpandedProgressTurns - plan.safeTurnIndex
            } else {
                localExpandedProgressTurns + plan.safeTurnIndex
            }
        },
        togglePrompt = null
    )
}

private class BookSingleModalRuntime(
    val document: BookDocument,
    val display: EinkBookReaderDisplayState,
    val turnState: BookTurnViewportState,
    val progress: BookScrollProgress,
    val listState: LazyListState,
    val callbacks: EinkBookReaderModalCallbacks
)

private class BookSingleDialogChrome(
    val headerState: BookHeaderUiState,
    val headerCallbacks: BookHeaderCallbacks,
    val selectionBridge: BookSelectionBridge,
    val horizontalScrollRegistry: BookHorizontalScrollRegistry,
    val onDismiss: () -> Unit
)

@Composable
private fun BookReaderSingleScreenDialog(
    runtime: BookSingleModalRuntime,
    chrome: BookSingleDialogChrome,
    monoFont: FontFamily,
    scope: CoroutineScope,
    copyFlashKind: BookCopyFlashKind?
) {
    var viewportWidthPx by remember { mutableIntStateOf(640) }
    var viewportHeightPx by remember { mutableIntStateOf(640) }
    val palette = chrome.headerState.palette
    val navigator = rememberReaderNavigator(
        listState = runtime.listState,
        coroutineScope = scope,
        callbacks = runtime.callbacks,
        palette = palette
    )
    val turnState = runtime.turnState
    val actionContext = BookActionContext(
        totalItems = turnState.viewportItems.size,
        anchorVisibleIndex = turnState.anchorVisibleIndex,
        viewportWidthPx = viewportWidthPx,
        viewportHeightPx = viewportHeightPx,
        horizontalScrollRegistry = chrome.horizontalScrollRegistry,
        isPerTurnMode = turnState.isPerTurnMode,
        selectedTurnIndex = turnState.safeTurnIndex,
        turnCount = runtime.document.turns.size,
        onSelectTurn = turnState.selectTurn
    )
    val handleAction: (BookReaderKeyAction) -> Boolean = { action ->
        chrome.selectionBridge.textToolbar.cancelPendingAutoCopy()
        dispatchBookReaderAction(action, navigator, actionContext)
    }
    val renderStyle = BookBlockRenderStyle(
        fontSizeSp = chrome.headerState.fontSizeSp,
        monoFont = monoFont,
        palette = palette,
        horizontalScrollRegistry = chrome.horizontalScrollRegistry
    )
    val bodyState = assembleBookModalBodyState(
        openGeneration = runtime.display.openGeneration,
        headerState = chrome.headerState,
        turnState = turnState,
        selectionBridge = chrome.selectionBridge,
        spec = BookModalBodyAssemblySpec(
            renderStyle = renderStyle,
            progress = runtime.progress,
            copyFlashKind = copyFlashKind,
            headerCallbacks = chrome.headerCallbacks,
            handleAction = handleAction,
            scrollRuntime = BookModalScrollRuntime(
                listState = runtime.listState,
                navigator = navigator,
                onViewportSizeChanged = { width, height ->
                    viewportWidthPx = width
                    viewportHeightPx = height
                }
            )
        )
    )
    BookReaderModalDialog(
        listState = runtime.listState,
        bodyState = bodyState,
        onKeyAction = handleAction,
        onDismiss = chrome.onDismiss
    )
}

@Suppress("LongParameterList")
private fun buildModalHeaderUiState(
    document: BookDocument,
    fontSizeSp: Float,
    display: EinkBookReaderDisplayState,
    kaleidoAccent: Boolean,
    kaleidoToggleVisible: Boolean,
    turnState: BookTurnViewportState,
    scrollProgress: BookScrollProgress,
    palette: BookReaderPalette
): BookHeaderUiState = BookHeaderUiState(
    document = document,
    fontSizeSp = fontSizeSp,
    hideProcess = display.hideProcess,
    kaleidoAccent = kaleidoAccent,
    kaleidoToggleVisible = kaleidoToggleVisible,
    isRefreshing = display.isRefreshing,
    canJumpLatest = canReaderJumpLatest(turnState.viewportItems.size, scrollProgress.canScrollForward),
    isPerTurnMode = turnState.isPerTurnMode,
    dualScreenSpanAvailable = display.dualScreenSpanAvailable,
    dualScreenSpanEnabled = display.dualScreenSpanEnabled,
    palette = palette
)

private class BookModalScrollRuntime(
    val listState: LazyListState,
    val navigator: BookReaderNavigator,
    val onViewportSizeChanged: (Int, Int) -> Unit
)

private class BookModalBodyAssemblySpec(
    val renderStyle: BookBlockRenderStyle,
    val progress: BookScrollProgress,
    val copyFlashKind: BookCopyFlashKind?,
    val headerCallbacks: BookHeaderCallbacks,
    val handleAction: (BookReaderKeyAction) -> Boolean,
    val scrollRuntime: BookModalScrollRuntime
)

private fun assembleBookModalBodyState(
    openGeneration: Long,
    headerState: BookHeaderUiState,
    turnState: BookTurnViewportState,
    selectionBridge: BookSelectionBridge,
    spec: BookModalBodyAssemblySpec
): BookModalBodyState {
    val palette = headerState.palette
    val turnCount = headerState.document.turns.size
    return BookModalBodyState(
        openGeneration = openGeneration,
        headerState = headerState,
        turnSwitcherState = BookTurnSwitcherUiState(
            isPerTurnMode = turnState.isPerTurnMode,
            turnCount = turnCount,
            selectedTurnIndex = turnState.safeTurnIndex,
            palette = palette
        ),
        viewportState = BookViewportState(
            document = headerState.document,
            viewportItems = turnState.viewportItems,
            renderStyle = spec.renderStyle,
            selectionBridge = selectionBridge,
            canSwitchTurns = turnState.isPerTurnMode && turnCount > 1
        ),
        footerState = BookFooterUiState(
            progress = spec.progress,
            canJumpLatest = headerState.canJumpLatest,
            copyFlashKind = spec.copyFlashKind,
            selectionCopyAvailable = selectionBridge.uiSnapshot.canCopy,
            palette = palette
        ),
        selectionBridge = selectionBridge,
        headerCallbacks = spec.headerCallbacks,
        footerCallbacks = BookFooterCallbacks(
            onJumpTop = { spec.handleAction(BookReaderKeyAction.JUMP_TOP) },
            onJumpLatest = { spec.handleAction(BookReaderKeyAction.JUMP_LATEST) },
            onCopySelectionNow = { selectionBridge.textToolbar.triggerPendingCopy() }
        ),
        viewportCallbacks = BookViewportCallbacks(
            onViewportSizeChanged = spec.scrollRuntime.onViewportSizeChanged,
            isUserScrolling = {
                isUserFlingScrolling(
                    spec.scrollRuntime.listState.isScrollInProgress,
                    spec.scrollRuntime.navigator.isProgrammaticScrolling
                )
            },
            isSelectionActive = { selectionBridge.textToolbar.isSelectionActive },
            onTurnSwipeAction = { action -> spec.handleAction(action) },
            onPrevPage = { spec.handleAction(BookReaderKeyAction.PAGE_UP) },
            onNextPage = { spec.handleAction(BookReaderKeyAction.PAGE_DOWN) },
            onShowProcess = spec.headerCallbacks.onToggleHideProcess,
            onToggleProgress = turnState.toggleProgress,
            promptExpandedOverride = turnState.promptExpandedOverride,
            onTogglePromptExpanded = turnState.togglePrompt
        ),
        onSelectTurn = turnState.selectTurn
    )
}

@Composable
private fun BookReaderModalDialog(
    listState: LazyListState,
    bodyState: BookModalBodyState,
    onKeyAction: (BookReaderKeyAction) -> Boolean,
    onDismiss: () -> Unit
) {
    val focusRequester = remember { FocusRequester() }
    val palette = bodyState.headerState.palette
    val selectionToolbar = bodyState.selectionBridge.textToolbar
    val clearActiveSelection = {
        selectionToolbar.hide()
        runCatching { focusRequester.requestFocus() }
        Unit
    }
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }
    LaunchedEffect(
        bodyState.openGeneration,
        bodyState.headerState.hideProcess,
        bodyState.turnSwitcherState.selectedTurnIndex
    ) {
        if (selectionToolbar.isSelectionActive) {
            clearActiveSelection()
        }
    }

    Dialog(
        onDismissRequest = {
            handleBookReaderDismissRequest(
                isSelectionActive = selectionToolbar.isSelectionActive,
                onClearSelection = clearActiveSelection,
                onDismiss = onDismiss
            )
        },
        properties = bookReaderDialogProperties()
    ) {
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
                                isSelectionActive = selectionToolbar.isSelectionActive,
                                onClearSelection = clearActiveSelection,
                                onDismiss = onDismiss
                            )
                            true
                        } else {
                            onKeyAction(action)
                        }
                    }
                },
            color = palette.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
            ) {
                val barDividerThickness = if (palette.isEink) 1.dp else 0.5.dp
                BookReaderHeader(
                    state = bodyState.headerState,
                    callbacks = bodyState.headerCallbacks
                )
                HorizontalDivider(thickness = barDividerThickness, color = palette.toolbarBorder)
                if (bodyState.turnSwitcherState.isPerTurnMode && bodyState.turnSwitcherState.turnCount > 1) {
                    BookTurnSwitcherBar(
                        turnCount = bodyState.turnSwitcherState.turnCount,
                        selectedTurnIndex = bodyState.turnSwitcherState.selectedTurnIndex,
                        palette = palette,
                        onSelectTurn = bodyState.onSelectTurn
                    )
                    HorizontalDivider(thickness = barDividerThickness, color = palette.toolbarBorder)
                }
                BookReaderViewport(
                    state = bodyState.viewportState,
                    listState = listState,
                    callbacks = bodyState.viewportCallbacks,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
                HorizontalDivider(thickness = barDividerThickness, color = palette.toolbarBorder)
                BookReaderFooter(
                    state = bodyState.footerState,
                    callbacks = bodyState.footerCallbacks
                )
            }
        }
    }
}

@Composable
private fun BookReaderViewport(
    state: BookViewportState,
    listState: LazyListState,
    callbacks: BookViewportCallbacks,
    modifier: Modifier = Modifier
) {
    val latestTurnSwipeAction by rememberUpdatedState(callbacks.onTurnSwipeAction)
    val latestCanSwitchTurns by rememberUpdatedState(state.canSwitchTurns)
    val latestIsUserScrolling by rememberUpdatedState(callbacks.isUserScrolling)
    val latestIsSelectionActive by rememberUpdatedState(callbacks.isSelectionActive)
    val palette = state.renderStyle.palette
    val flingBehavior = if (palette.useAnimations) {
        ScrollableDefaults.flingBehavior()
    } else {
        EinkZeroFlingBehavior
    }

    BoxWithConstraints(
        modifier = modifier.background(palette.background)
    ) {
        val horizontalPadDp = computeReaderSidePaddingDp(maxWidth.value, state.renderStyle.fontSizeSp).dp
        val verticalPadDp = 16.dp
        var viewportHeightPx by remember { mutableIntStateOf(0) }
        var hasOverflowForContent by remember(state.viewportItems, state.renderStyle.fontSizeSp, viewportHeightPx) {
            mutableStateOf(false)
        }
        LaunchedEffect(
            listState.canScrollBackward,
            listState.canScrollForward,
            state.viewportItems,
            state.renderStyle.fontSizeSp,
            viewportHeightPx
        ) {
            if (listState.canScrollBackward || listState.canScrollForward) {
                hasOverflowForContent = true
            }
        }
        val bottomPadDp = if (hasOverflowForContent) BOOK_FLOATING_PAGER_CLEARANCE_DP.dp else verticalPadDp

        Box(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { size ->
                    if (size.width > 0 && size.height > 0) {
                        viewportHeightPx = size.height
                        callbacks.onViewportSizeChanged(size.width, size.height)
                    }
                }
                .pointerInput(listState) {
                    handleBookReaderHorizontalTurnSwipe(
                        minSwipeDistancePx = maxOf(
                            BOOK_SWIPE_MIN_DISTANCE_DP.dp.toPx(),
                            viewConfiguration.touchSlop * BOOK_SWIPE_SLOP_MULT
                        ),
                        canSwitchTurnsProvider = { latestCanSwitchTurns },
                        isScrollingProvider = { latestIsUserScrolling() },
                        isSelectionActiveProvider = { latestIsSelectionActive() },
                        onTurnSwipeAction = { action -> latestTurnSwipeAction(action) }
                    )
                }
        ) {
            if (state.viewportItems.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = horizontalPadDp, vertical = verticalPadDp)
                ) {
                    BookEmptyState(
                        hasProcessBlocks = state.document.hasProcessBlocks,
                        palette = palette,
                        onShowProcess = callbacks.onShowProcess
                    )
                }
            } else {
                CompositionLocalProvider(
                    LocalTextToolbar provides state.selectionBridge.textToolbar,
                    LocalClipboardManager provides state.selectionBridge.clipboardManager,
                    LocalTextSelectionColors provides state.selectionBridge.selectionColors
                ) {
                    SelectionContainer(modifier = Modifier.fillMaxSize()) {
                        LazyColumn(
                            state = listState,
                            flingBehavior = flingBehavior,
                            contentPadding = PaddingValues(
                                start = horizontalPadDp,
                                end = horizontalPadDp,
                                top = verticalPadDp,
                                bottom = bottomPadDp
                            ),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            itemsIndexed(
                                items = state.viewportItems,
                                key = { _, item -> item.itemKey }
                            ) { index, item ->
                                BookViewportRowItem(
                                    item = item,
                                    isFirst = index == 0,
                                    renderStyle = state.renderStyle,
                                    callbacks = callbacks
                                )
                            }
                        }
                    }
                }
            }
        }

        if (hasOverflowForContent) {
            BookFloatingPageArrowsOverlay(
                state = BookFloatingPageControlsState(
                    canScrollBackward = listState.canScrollBackward,
                    canScrollForward = listState.canScrollForward,
                    palette = palette,
                    onPrevPage = callbacks.onPrevPage,
                    onNextPage = callbacks.onNextPage
                )
            )
        }
    }
}
