/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.settings.DualScreenRole
import dev.duoshell.app.ui.i18n.AppStrings
import kotlinx.coroutines.delay

internal data class BookTurnSwitcherUiState(
    val isPerTurnMode: Boolean,
    val turnCount: Int,
    val selectedTurnIndex: Int,
    val palette: BookReaderPalette
)

data class BookHeaderUiState(
    val document: BookDocument,
    val fontSizeSp: Float,
    val hideProcess: Boolean,
    val kaleidoAccent: Boolean,
    val kaleidoToggleVisible: Boolean,
    val isRefreshing: Boolean,
    val canJumpLatest: Boolean,
    val isPerTurnMode: Boolean = false,
    val dualScreenSpanAvailable: Boolean = false,
    val dualScreenSpanEnabled: Boolean = false,
    val palette: BookReaderPalette
)

data class BookFooterUiState(
    val progress: BookScrollProgress,
    val canJumpLatest: Boolean,
    val copyFlashKind: BookCopyFlashKind?,
    val selectionCopyAvailable: Boolean,
    val palette: BookReaderPalette
)

data class BookActionButtonStyle(
    val enabled: Boolean = true,
    val textColor: Color? = null,
    val fontWeight: FontWeight = FontWeight.Medium,
    val horizontalPad: Dp = 10.dp,
    val contentDescription: String? = null
)

data class BookHeaderCallbacks(
    val onToggleHideProcess: () -> Unit,
    val onToggleKaleidoAccent: () -> Unit,
    val onToggleDualScreenSpan: () -> Unit = {},
    val onRefresh: () -> Unit,
    val onDecreaseFont: () -> Unit,
    val onIncreaseFont: () -> Unit,
    val onCopy: () -> Unit,
    val onDismiss: () -> Unit
)

data class BookFooterCallbacks(
    val onJumpTop: () -> Unit,
    val onJumpLatest: () -> Unit,
    val onCopySelectionNow: () -> Unit
)

data class BookBlockRenderStyle(
    val fontSizeSp: Float,
    val monoFont: FontFamily,
    val palette: BookReaderPalette,
    val horizontalScrollRegistry: BookHorizontalScrollRegistry
)

internal data class BookActionContext(
    val totalItems: Int,
    val anchorVisibleIndex: Int,
    val viewportWidthPx: Int,
    val viewportHeightPx: Int,
    val horizontalScrollRegistry: BookHorizontalScrollRegistry,
    val isPerTurnMode: Boolean = false,
    val selectedTurnIndex: Int = 0,
    val turnCount: Int = 0,
    val onSelectTurn: (Int) -> Unit = {}
)

internal data class BookScrollPositionSpec(
    val document: BookDocument,
    val openGeneration: Long,
    val totalItems: Int,
    val anchorVisibleIndex: Int,
    val isPerTurnMode: Boolean,
    val selectedTurnIndex: Int
)

data class BookSelectionBridge(
    val textToolbar: BookReaderAutoCopyTextToolbar,
    val clipboardManager: BookReaderSelectionClipboardManager,
    val selectionColors: TextSelectionColors,
    val uiSnapshot: BookSelectionUiSnapshot
)

class BookCopyFlashState(
    val kind: BookCopyFlashKind?,
    val trigger: (BookCopyFlashKind) -> Unit
)

internal data class BookViewportState(
    val document: BookDocument,
    val viewportItems: List<BookViewportItem>,
    val renderStyle: BookBlockRenderStyle,
    val selectionBridge: BookSelectionBridge,
    val canSwitchTurns: Boolean = false
)

data class BookViewportCallbacks(
    val onViewportSizeChanged: (Int, Int) -> Unit,
    val isUserScrolling: () -> Boolean,
    val isSelectionActive: () -> Boolean,
    val onTurnSwipeAction: (BookReaderKeyAction) -> Unit,
    val onPrevPage: () -> Unit = {},
    val onNextPage: () -> Unit = {},
    val onShowProcess: () -> Unit,
    val onToggleProgress: () -> Unit = {},
    val promptExpandedOverride: Boolean? = null,
    val onTogglePromptExpanded: (() -> Unit)? = null
)

internal data class BookModalBodyState(
    val openGeneration: Long,
    val headerState: BookHeaderUiState,
    val turnSwitcherState: BookTurnSwitcherUiState,
    val viewportState: BookViewportState,
    val footerState: BookFooterUiState,
    val selectionBridge: BookSelectionBridge,
    val headerCallbacks: BookHeaderCallbacks,
    val footerCallbacks: BookFooterCallbacks,
    val viewportCallbacks: BookViewportCallbacks,
    val onSelectTurn: (Int) -> Unit
)

data class EinkBookReaderDisplayState(
    val fontSizeSp: Float,
    val hideProcess: Boolean,
    val kaleidoAccent: Boolean = false,
    val kaleidoToggleVisible: Boolean = true,
    val visualTheme: DeckVisualTheme? = null,
    val isRefreshing: Boolean = false,
    val openGeneration: Long = 0L,
    val dualScreenSpanAvailable: Boolean = false,
    val dualScreenSpanEnabled: Boolean = false,
    val dualScreenRole: DualScreenRole = DualScreenRole.TERMINAL_ON_SECONDARY,
    val isS5ProSecondary: Boolean = false
)

data class EinkBookReaderModalCallbacks(
    val onChangeFontSize: (Float) -> Unit,
    val onToggleHideProcess: () -> Unit,
    val onToggleKaleidoAccent: () -> Unit = {},
    val onToggleDualScreenSpan: () -> Unit = {},
    val onCopyText: (String) -> Unit,
    val onMarkInteraction: () -> Unit,
    val onDismiss: () -> Unit,
    val onRefresh: () -> Unit = {}
)

@Composable
fun rememberBookSelectionBridge(
    isEink: Boolean,
    listState: LazyListState,
    callbacks: EinkBookReaderModalCallbacks,
    palette: BookReaderPalette,
    onCopyFlash: (BookCopyFlashKind) -> Unit
): BookSelectionBridge {
    val coroutineScope = rememberCoroutineScope()
    val latestIsEink by rememberUpdatedState(isEink)
    val latestCallbacks by rememberUpdatedState(callbacks)
    val latestOnCopyFlash by rememberUpdatedState(onCopyFlash)
    var uiSnapshot by remember { mutableStateOf(BookSelectionUiSnapshot()) }
    val textToolbar = remember(coroutineScope, listState) {
        BookReaderAutoCopyTextToolbar(
            scope = coroutineScope,
            debounceDelayMsProvider = { resolveBookSelectionDebounceMs(latestIsEink) },
            isScrollingProvider = { listState.isScrollInProgress },
            onStateChanged = { uiSnapshot = it }
        )
    }
    DisposableEffect(textToolbar) {
        onDispose { textToolbar.cancelPendingAutoCopy() }
    }
    val hostClipboard = LocalClipboardManager.current
    val clipboardManager = remember(hostClipboard, textToolbar) {
        BookReaderSelectionClipboardManager(
            delegate = hostClipboard,
            onCopySelectedText = { text ->
                textToolbar.consumePendingAutoCopy()
                latestCallbacks.onMarkInteraction()
                latestCallbacks.onCopyText(text)
                latestOnCopyFlash(BookCopyFlashKind.SELECTION)
            }
        )
    }
    val selectionColors = remember(palette) {
        resolveBookReaderSelectionColors(palette)
    }
    return BookSelectionBridge(
        textToolbar = textToolbar,
        clipboardManager = clipboardManager,
        selectionColors = selectionColors,
        uiSnapshot = uiSnapshot
    )
}

@Composable
fun buildBookHeaderCallbacks(
    callbacks: EinkBookReaderModalCallbacks,
    fontSizeSp: Float,
    copyText: String,
    onCancelPendingAutoCopy: () -> Unit,
    onCopiedAllFlash: () -> Unit
): BookHeaderCallbacks = BookHeaderCallbacks(
    onToggleHideProcess = {
        callbacks.onMarkInteraction()
        onCancelPendingAutoCopy()
        callbacks.onToggleHideProcess()
    },
    onToggleKaleidoAccent = {
        callbacks.onMarkInteraction()
        callbacks.onToggleKaleidoAccent()
    },
    onToggleDualScreenSpan = {
        callbacks.onMarkInteraction()
        onCancelPendingAutoCopy()
        callbacks.onToggleDualScreenSpan()
    },
    onRefresh = {
        callbacks.onMarkInteraction()
        onCancelPendingAutoCopy()
        callbacks.onRefresh()
    },
    onDecreaseFont = {
        callbacks.onMarkInteraction()
        onCancelPendingAutoCopy()
        callbacks.onChangeFontSize((fontSizeSp - 2f).coerceAtLeast(BOOK_READER_MIN_FONT_SP))
    },
    onIncreaseFont = {
        callbacks.onMarkInteraction()
        onCancelPendingAutoCopy()
        callbacks.onChangeFontSize((fontSizeSp + 2f).coerceAtMost(BOOK_READER_MAX_FONT_SP))
    },
    onCopy = {
        callbacks.onMarkInteraction()
        onCancelPendingAutoCopy()
        if (copyText.isNotEmpty()) {
            callbacks.onCopyText(copyText)
            onCopiedAllFlash()
        }
    },
    onDismiss = callbacks.onDismiss
)

fun resolveBookReaderDisplayTitle(title: String, defaultTitle: String): String =
    if (title.isBlank() || title == "终端阅读" || title == "阅读视图") defaultTitle else title

fun resolveBookSourceDisplayLabel(rawSource: String, strings: AppStrings): String = when (rawSource) {
    "herdr-core" -> strings.overlays.readerSourceHerdr
    "hct 语义提取" -> strings.overlays.readerSourceHctJson
    "终端屏幕提取 (已去框)" -> strings.overlays.readerSourceHctScreen
    "终端输出提取" -> strings.overlays.readerSourceTerminal
    else -> rawSource
}

@Composable
fun rememberBookCopyFlashState(
    openGeneration: Long,
    externalKind: BookCopyFlashKind? = null,
    onExternalTrigger: ((BookCopyFlashKind) -> Unit)? = null
): BookCopyFlashState {
    var localKind by remember(openGeneration) { mutableStateOf<BookCopyFlashKind?>(null) }
    var flashSeq by remember(openGeneration) { mutableIntStateOf(0) }
    val activeKind = if (onExternalTrigger != null) externalKind else localKind
    LaunchedEffect(flashSeq, activeKind, onExternalTrigger) {
        if (activeKind != null && onExternalTrigger == null) {
            delay(BOOK_COPY_FLASH_MS)
            localKind = null
        }
    }
    return remember(onExternalTrigger, activeKind) {
        BookCopyFlashState(
            kind = activeKind,
            trigger = { kind ->
                if (onExternalTrigger != null) {
                    onExternalTrigger(kind)
                } else {
                    localKind = kind
                    flashSeq += 1
                }
            }
        )
    }
}
