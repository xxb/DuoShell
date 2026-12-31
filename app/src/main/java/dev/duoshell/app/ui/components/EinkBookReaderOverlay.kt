/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Density
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme

/**
 * Thin Android host wrapper dispatching single-screen reading to [SharedEinkBookReaderModal]
 * and dual-screen span reading to Android's [BookReaderSpanPrimaryModal].
 */
@Composable
internal fun EinkBookReaderHostModal(
    document: BookDocument,
    display: EinkBookReaderDisplayState,
    callbacks: EinkBookReaderModalCallbacks,
    spanState: BookReaderSpanSessionState?,
    rawPrimaryDensity: Density?
) {
    val activeSpanState = spanState?.takeIf { display.dualScreenSpanAvailable && display.dualScreenSpanEnabled }
    if (activeSpanState == null) {
        SharedEinkBookReaderModal(
            document = document,
            display = display,
            callbacks = callbacks
        )
        return
    }
    remember(display.openGeneration, document) {
        activeSpanState.syncForDocument(display.openGeneration, document)
        true
    }
    val safeFontSp = display.fontSizeSp.coerceIn(BOOK_READER_MIN_FONT_SP, BOOK_READER_MAX_FONT_SP)
    val visualTheme = display.visualTheme ?: LocalDeckVisualTheme.current
    val kaleidoToggleVisible = visualTheme == DeckVisualTheme.EINK_MONOCHROME && display.kaleidoToggleVisible
    val effectiveKaleidoAccent = display.kaleidoAccent && kaleidoToggleVisible
    val palette = remember(visualTheme, effectiveKaleidoAccent) {
        resolveBookReaderPalette(visualTheme, effectiveKaleidoAccent)
    }
    val monoFont = LocalCyberMonoFont.current
    val listState = rememberLazyListState()
    val horizontalScrollRegistry = remember { BookHorizontalScrollRegistry() }
    val copyFlash = rememberBookCopyFlashState(
        openGeneration = display.openGeneration,
        externalKind = activeSpanState.copyFlashKind,
        onExternalTrigger = activeSpanState::triggerCopyFlash
    )
    val selectionBridge = rememberBookSelectionBridge(
        isEink = palette.isEink,
        listState = listState,
        callbacks = callbacks,
        palette = palette,
        onCopyFlash = copyFlash.trigger
    )
    val plan = remember(
        document,
        display.hideProcess,
        activeSpanState.selectedTurnIndex,
        activeSpanState.expandedProgressTurns,
        activeSpanState.expandedPromptTurns
    ) {
        resolveBookTurnRenderPlan(
            document = document,
            hideProcess = display.hideProcess,
            selectedTurnIndex = activeSpanState.selectedTurnIndex,
            expandedProgressTurns = activeSpanState.expandedProgressTurns,
            expandedPromptTurns = activeSpanState.expandedPromptTurns
        )
    }
    val headerState = BookHeaderUiState(
        document = document,
        fontSizeSp = safeFontSp,
        hideProcess = display.hideProcess,
        kaleidoAccent = effectiveKaleidoAccent,
        kaleidoToggleVisible = kaleidoToggleVisible,
        isRefreshing = display.isRefreshing,
        canJumpLatest = canReaderJumpLatest(plan.viewportItems.size, activeSpanState.canScrollForward),
        isPerTurnMode = plan.isPerTurnMode,
        dualScreenSpanAvailable = display.dualScreenSpanAvailable,
        dualScreenSpanEnabled = display.dualScreenSpanEnabled,
        palette = palette
    )
    val headerCallbacks = buildBookHeaderCallbacks(
        callbacks = callbacks,
        fontSizeSp = headerState.fontSizeSp,
        copyText = plan.copySourceText,
        onCancelPendingAutoCopy = selectionBridge.textToolbar::cancelPendingAutoCopy,
        onCopiedAllFlash = { copyFlash.trigger(BookCopyFlashKind.ALL) }
    )
    BookReaderSpanPrimaryModal(
        spanEnv = BookSpanPrimaryEnv(
            document = document,
            display = display,
            spanState = activeSpanState,
            rawPrimaryDensity = rawPrimaryDensity,
            monoFont = monoFont
        ),
        chrome = BookSpanPrimaryChrome(
            headerState = headerState,
            headerCallbacks = headerCallbacks,
            selectionBridge = selectionBridge,
            horizontalScrollRegistry = horizontalScrollRegistry,
            onDismiss = callbacks.onDismiss,
            onMarkInteraction = callbacks.onMarkInteraction
        )
    )
}
