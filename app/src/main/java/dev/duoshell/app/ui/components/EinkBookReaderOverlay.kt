/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.settings.DualScreenRole
import dev.duoshell.app.ui.i18n.AppStrings
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private object BookCartaColors {
    val Paper = Color(0xFFFFFFFF)
    val Ink = Color(0xFF000000)
    val SecondaryInk = Color(0xFF262626)
    val Muted = Color(0xFF666666)
    val Surface = Color(0xFFEBEBEB)
    val SelectionBg = Color(0xFFC8C8C8)
    val Border = Color(0xFFCCCCCC)
    val Disabled = Color(0xFF999999)
}

internal object BookKaleidoColors {
    val Vermilion = Color(0xFF990000)
    val Navy = Color(0xFF003388)
    val Forest = Color(0xFF005522)
}

internal const val BOOK_READER_MIN_FONT_SP = 14f
internal const val BOOK_READER_MAX_FONT_SP = 36f
internal const val BOOK_READER_DEFAULT_FONT_SP = 18f
private const val BOOK_BODY_LINE_HEIGHT_MULT = 1.7f
private const val BOOK_HEADING_LINE_HEIGHT_MULT = 1.38f
private const val BOOK_CODE_LINE_HEIGHT_MULT = 1.48f
private const val BOOK_CODE_FONT_RATIO = 0.88f
private const val BOOK_MIN_CODE_FONT_SP = 12f
private const val BOOK_TOOL_PROCESS_FONT_RATIO = 0.84f
private const val BOOK_TOOL_PROCESS_LINE_HEIGHT_MULT = 1.45f
private const val BOOK_MIN_TOOL_PROCESS_FONT_SP = 12f
private const val BOOK_SPACING_BASE_CAP_SP = 26f
private const val BOOK_MEASURE_EM = 48f
private const val BOOK_MAX_TABLET_SIDE_PAD_DP = 72f
private const val BOOK_MAX_TABLET_SIDE_PAD_RATIO = 0.06f
private const val BOOK_COPY_FLASH_MS = 1_800L
private const val BOOK_PAGE_STEP_FRACTION = 0.88f
private const val BOOK_MIN_PAGE_STEP_PX = 120f
internal const val BOOK_SWIPE_MIN_DISTANCE_DP = 64f
internal const val BOOK_SWIPE_SLOP_MULT = 3f
private const val BOOK_SWIPE_AXIS_DOMINANCE = 1.5f
internal const val BOOK_FLOATING_PAGER_CLEARANCE_DP = 112f
private const val BOOK_COMPACT_FOOTER_DP = 460
private const val BOOK_OFFSET_PERCENT_UNIT_PX = 300f
private const val BOOK_MAX_OFFSET_FRACTION = 0.95f

private val USER_PROMPT_DISPLAY_PREFIX_REGEX =
    Regex("""^\s*(?:❯\s+|›\s+|>\s+|(?:you|user):(?:\s+|$))""", RegexOption.IGNORE_CASE)

@Immutable
internal data class BookReaderPalette(
    val isEink: Boolean,
    val useAnimations: Boolean,
    val kaleidoAccent: Boolean,
    val background: Color,
    val toolbarBackground: Color,
    val surface: Color,
    val ink: Color,
    val headingInk: Color,
    val secondaryInk: Color,
    val mutedInk: Color,
    val processInk: Color,
    val disabledInk: Color,
    val border: Color,
    val divider: Color,
    val toolbarBorder: Color,
    val activePillBg: Color,
    val activePillText: Color,
    val accent: Color,
    val warningAccent: Color,
    val errorAccent: Color,
    val inlineCodeBg: Color,
    val inlineCodeInk: Color,
    val diffAddBg: Color,
    val diffRemoveBg: Color,
    val diffAddInk: Color,
    val diffRemoveInk: Color,
    val diffHunkInk: Color,
    val selectionBg: Color
)

internal fun resolveBookReaderPalette(visualTheme: DeckVisualTheme, kaleidoAccent: Boolean): BookReaderPalette =
    if (visualTheme == DeckVisualTheme.EINK_MONOCHROME) {
        resolveEinkBookReaderPalette(kaleidoAccent)
    } else {
        resolveThemeBookReaderPalette(visualTheme)
    }

private fun resolveEinkBookReaderPalette(kaleidoAccent: Boolean): BookReaderPalette {
    val headingColor = if (kaleidoAccent) BookKaleidoColors.Vermilion else BookCartaColors.Ink
    return BookReaderPalette(
        isEink = true,
        useAnimations = false,
        kaleidoAccent = kaleidoAccent,
        background = BookCartaColors.Paper,
        toolbarBackground = BookCartaColors.Paper,
        surface = BookCartaColors.Surface,
        ink = BookCartaColors.Ink,
        headingInk = headingColor,
        secondaryInk = BookCartaColors.SecondaryInk,
        mutedInk = BookCartaColors.Muted,
        processInk = BookCartaColors.Muted,
        disabledInk = BookCartaColors.Disabled,
        border = BookCartaColors.Border,
        divider = BookCartaColors.Border,
        toolbarBorder = BookCartaColors.Ink,
        activePillBg = BookCartaColors.Ink,
        activePillText = BookCartaColors.Paper,
        accent = if (kaleidoAccent) BookKaleidoColors.Navy else BookCartaColors.Ink,
        warningAccent = if (kaleidoAccent) BookKaleidoColors.Vermilion else BookCartaColors.Ink,
        errorAccent = if (kaleidoAccent) BookKaleidoColors.Vermilion else BookCartaColors.Ink,
        inlineCodeBg = if (kaleidoAccent) BookCartaColors.Paper else BookCartaColors.Surface,
        inlineCodeInk = if (kaleidoAccent) BookKaleidoColors.Navy else BookCartaColors.Ink,
        diffAddBg = if (kaleidoAccent) BookCartaColors.Paper else BookCartaColors.Surface,
        diffRemoveBg = if (kaleidoAccent) BookCartaColors.Paper else BookCartaColors.Surface,
        diffAddInk = if (kaleidoAccent) BookKaleidoColors.Forest else BookCartaColors.Ink,
        diffRemoveInk = if (kaleidoAccent) BookKaleidoColors.Vermilion else BookCartaColors.Ink,
        diffHunkInk = if (kaleidoAccent) BookKaleidoColors.Navy else BookCartaColors.Ink,
        selectionBg = BookCartaColors.SelectionBg
    )
}

private fun resolveThemeBookReaderPalette(visualTheme: DeckVisualTheme): BookReaderPalette {
    val tokens = themeSurfaceTokens(visualTheme)
    val isParchment = visualTheme == DeckVisualTheme.PAPER_PARCHMENT
    val parchmentSurface = Color(0xFFE4DBC8)
    val background = if (isParchment) tokens.cardBg else tokens.voidBg
    val readableMutedInk = if (visualTheme == DeckVisualTheme.CLASSIC_CHARCOAL) {
        tokens.textSecondary
    } else {
        tokens.textMuted
    }
    val processInk = when (visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS -> readableMutedInk.copy(alpha = 0.80f)
        DeckVisualTheme.CLASSIC_CHARCOAL -> readableMutedInk.copy(alpha = 0.80f)
        DeckVisualTheme.PAPER_PARCHMENT -> readableMutedInk.copy(alpha = 0.93f)
        DeckVisualTheme.EINK_MONOCHROME -> BookCartaColors.Muted
    }
    val selectionBg = when (visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS -> Color(0xFF123E56)
        DeckVisualTheme.CLASSIC_CHARCOAL -> Color(0xFF10372C)
        DeckVisualTheme.PAPER_PARCHMENT -> Color(0xFFD2E5DC)
        DeckVisualTheme.EINK_MONOCHROME -> BookCartaColors.SelectionBg
    }
    return BookReaderPalette(
        isEink = false,
        useAnimations = true,
        kaleidoAccent = false,
        background = background,
        toolbarBackground = background,
        surface = if (isParchment) parchmentSurface else tokens.cardBg,
        ink = if (isParchment) tokens.textPrimary else tokens.textPrimary.copy(alpha = 0.87f),
        headingInk = tokens.textPrimary,
        secondaryInk = tokens.textSecondary,
        mutedInk = readableMutedInk,
        processInk = processInk,
        disabledInk = tokens.textMuted.copy(alpha = 0.5f),
        border = tokens.border,
        divider = tokens.divider,
        toolbarBorder = tokens.divider,
        activePillBg = tokens.selectedBg,
        activePillText = tokens.selectedText,
        accent = tokens.primaryAccent,
        warningAccent = tokens.warningAccent,
        errorAccent = tokens.dangerAccent,
        inlineCodeBg = if (isParchment) parchmentSurface else tokens.cardBg,
        inlineCodeInk = tokens.infoAccent,
        diffAddBg = tokens.successBg,
        diffRemoveBg = tokens.dangerBg,
        diffAddInk = tokens.successAccent,
        diffRemoveInk = tokens.dangerAccent,
        diffHunkInk = tokens.infoAccent,
        selectionBg = selectionBg
    )
}

internal enum class BookReaderKeyAction {
    PAGE_UP,
    PAGE_DOWN,
    SCROLL_UP,
    SCROLL_DOWN,
    SCROLL_LEFT,
    SCROLL_RIGHT,
    JUMP_TOP,
    JUMP_LATEST,
    PREV_TURN,
    NEXT_TURN,
    DISMISS
}

internal fun resolveBookBodyLineHeightMult(fontSizeSp: Float): Float =
    BOOK_BODY_LINE_HEIGHT_MULT - ((fontSizeSp - 24f).coerceIn(0f, 12f) / 12f) * 0.15f

internal fun resolveBookToolProcessFontSp(fontSizeSp: Float): Float =
    (fontSizeSp * BOOK_TOOL_PROCESS_FONT_RATIO).coerceAtLeast(BOOK_MIN_TOOL_PROCESS_FONT_SP)

internal fun computeReaderSidePaddingDp(availableDp: Float, fontSizeSp: Float): Float {
    val minPad = when {
        availableDp < 420f -> 16f
        availableDp < 600f -> 20f
        else -> 24f
    }
    if (availableDp < 600f) return minPad
    val measureDp = fontSizeSp * BOOK_MEASURE_EM
    val centeredPad = maxOf(minPad, (availableDp - measureDp) / 2f)
    val maxTabletPad = minOf(BOOK_MAX_TABLET_SIDE_PAD_DP, availableDp * BOOK_MAX_TABLET_SIDE_PAD_RATIO)
        .coerceAtLeast(minPad)
    return minOf(centeredPad, maxTabletPad)
}

internal fun resolveBulletMarkerWidthDp(isOrdered: Boolean, fontSizeSp: Float): Dp = if (isOrdered) {
    (fontSizeSp * 2.1f).coerceAtLeast(32f).dp
} else {
    (fontSizeSp * 1.2f).coerceAtLeast(20f).dp
}

internal fun stripUserPromptDisplayPrefix(spans: List<BookTextSpan>): List<BookTextSpan> {
    if (spans.isEmpty()) return spans
    val fullText = spans.joinToString("") { it.text }
    val match = USER_PROMPT_DISPLAY_PREFIX_REGEX.find(fullText) ?: return spans
    var remaining = match.value.length
    val out = ArrayList<BookTextSpan>(spans.size)
    for (span in spans) {
        if (remaining <= 0) {
            out.add(span)
        } else if (span.text.length <= remaining) {
            remaining -= span.text.length
        } else {
            out.add(span.copy(text = span.text.substring(remaining)))
            remaining = 0
        }
    }
    return out
}

internal fun computeReaderPageStepPx(viewportHeightPx: Int): Float =
    (viewportHeightPx * BOOK_PAGE_STEP_FRACTION).coerceAtLeast(BOOK_MIN_PAGE_STEP_PX)

internal fun computeReaderVerticalScrollStepPx(viewportHeightPx: Int): Float =
    (viewportHeightPx * 0.18f).coerceIn(48f, 180f)

internal fun computeReaderHorizontalScrollStepPx(viewportWidthPx: Int): Float =
    (viewportWidthPx * 0.25f).coerceIn(64f, 240f)

internal fun selectHorizontalScrollTargetKey(visibleKeys: List<Int>, overflowKeys: Set<Int>, preferredKey: Int?): Int? {
    if (preferredKey != null && preferredKey in overflowKeys && preferredKey in visibleKeys) {
        return preferredKey
    }
    return visibleKeys.firstOrNull { it in overflowKeys }
}

internal fun resolveBookReaderKeyAction(key: Key): BookReaderKeyAction? = when (key) {
    Key.PageUp -> BookReaderKeyAction.PAGE_UP
    Key.PageDown, Key.Spacebar -> BookReaderKeyAction.PAGE_DOWN
    Key.DirectionUp -> BookReaderKeyAction.SCROLL_UP
    Key.DirectionDown -> BookReaderKeyAction.SCROLL_DOWN
    Key.DirectionLeft -> BookReaderKeyAction.SCROLL_LEFT
    Key.DirectionRight -> BookReaderKeyAction.SCROLL_RIGHT
    Key.LeftBracket -> BookReaderKeyAction.PREV_TURN
    Key.RightBracket -> BookReaderKeyAction.NEXT_TURN
    Key.MoveHome -> BookReaderKeyAction.JUMP_TOP
    Key.MoveEnd -> BookReaderKeyAction.JUMP_LATEST
    Key.Escape, Key.Back -> BookReaderKeyAction.DISMISS
    else -> null
}

internal data class BookHorizontalSwipeInput(
    val deltaX: Float,
    val deltaY: Float,
    val minSwipeDistancePx: Float,
    val canSwitchTurns: Boolean,
    val wasScrollingOnDown: Boolean,
    val childConsumed: Boolean,
    val hadActiveSelection: Boolean = false
)

internal fun resolveBookReaderHorizontalSwipeAction(input: BookHorizontalSwipeInput): BookReaderKeyAction? {
    if (!input.canSwitchTurns || input.wasScrollingOnDown || input.childConsumed || input.hadActiveSelection) {
        return null
    }
    val absDx = abs(input.deltaX)
    val absDy = abs(input.deltaY)
    if (absDx < input.minSwipeDistancePx || absDx < absDy * BOOK_SWIPE_AXIS_DOMINANCE) {
        return null
    }
    return if (input.deltaX > 0f) BookReaderKeyAction.PREV_TURN else BookReaderKeyAction.NEXT_TURN
}

internal fun isUserFlingScrolling(isScrollInProgress: Boolean, isProgrammaticScrolling: Boolean): Boolean =
    isScrollInProgress && !isProgrammaticScrolling

internal fun computeReaderScrollPercent(
    firstVisibleIndex: Int,
    firstVisibleOffsetPx: Int,
    totalItems: Int,
    canScrollForward: Boolean,
    canScrollBackward: Boolean
): Int {
    if (totalItems <= 0) return 0
    if (!canScrollForward) return 100
    val safeIndex = firstVisibleIndex.coerceIn(0, totalItems - 1)
    val safeOffset = firstVisibleOffsetPx.coerceAtLeast(0)
    if (!canScrollBackward && safeIndex == 0 && safeOffset == 0) return 0
    val offsetFraction = (safeOffset / BOOK_OFFSET_PERCENT_UNIT_PX).coerceIn(0f, BOOK_MAX_OFFSET_FRACTION)
    val rawPercent = (((safeIndex + offsetFraction) / totalItems.toFloat()) * 100f).roundToInt()
    return rawPercent.coerceIn(1, 99)
}

internal object EinkZeroFlingBehavior : FlingBehavior {
    override suspend fun ScrollScope.performFling(initialVelocity: Float): Float = 0f
}

internal data class BookScrollProgress(
    val percent: Int,
    val canScrollBackward: Boolean,
    val canScrollForward: Boolean
)

internal data class BookTurnSwitcherUiState(
    val isPerTurnMode: Boolean,
    val turnCount: Int,
    val selectedTurnIndex: Int,
    val palette: BookReaderPalette
)

internal data class BookHeaderUiState(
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

internal data class BookFooterUiState(
    val progress: BookScrollProgress,
    val canJumpLatest: Boolean,
    val copyFlashKind: BookCopyFlashKind?,
    val selectionCopyAvailable: Boolean,
    val palette: BookReaderPalette
)

internal data class BookActionButtonStyle(
    val enabled: Boolean = true,
    val textColor: Color? = null,
    val fontWeight: FontWeight = FontWeight.Medium,
    val horizontalPad: Dp = 10.dp,
    val contentDescription: String? = null
)

internal data class BookSpanRenderConfig(
    val monoFont: FontFamily,
    val baseColor: Color,
    val baseWeight: FontWeight,
    val boldWeight: FontWeight,
    val fontStyle: FontStyle = FontStyle.Normal,
    val isProcess: Boolean
)

internal data class BookHeaderCallbacks(
    val onToggleHideProcess: () -> Unit,
    val onToggleKaleidoAccent: () -> Unit,
    val onToggleDualScreenSpan: () -> Unit = {},
    val onRefresh: () -> Unit,
    val onDecreaseFont: () -> Unit,
    val onIncreaseFont: () -> Unit,
    val onCopy: () -> Unit,
    val onDismiss: () -> Unit
)

internal data class BookFooterCallbacks(
    val onJumpTop: () -> Unit,
    val onJumpLatest: () -> Unit,
    val onCopySelectionNow: () -> Unit
)

internal class BookHorizontalScrollRegistry {
    private val states = LinkedHashMap<Int, ScrollState>()
    private var preferredKey: Int? = null

    fun register(blockKey: Int, state: ScrollState) {
        states[blockKey] = state
    }

    fun unregister(blockKey: Int, state: ScrollState) {
        if (states[blockKey] === state) {
            states.remove(blockKey)
            if (preferredKey == blockKey) {
                preferredKey = null
            }
        }
    }

    fun markActive(blockKey: Int) {
        preferredKey = blockKey
    }

    fun resolveTarget(visibleKeys: List<Int>): ScrollState? {
        if (visibleKeys.isEmpty() || states.isEmpty()) return null
        val overflowKeys = states.filterValues { it.maxValue > 0 }.keys
        val chosenKey = selectHorizontalScrollTargetKey(
            visibleKeys = visibleKeys,
            overflowKeys = overflowKeys,
            preferredKey = preferredKey
        ) ?: return null
        return states[chosenKey]
    }
}

internal data class BookBlockRenderStyle(
    val fontSizeSp: Float,
    val monoFont: FontFamily,
    val palette: BookReaderPalette,
    val horizontalScrollRegistry: BookHorizontalScrollRegistry
)

private data class BookActionContext(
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

private data class BookScrollPositionSpec(
    val document: BookDocument,
    val openGeneration: Long,
    val totalItems: Int,
    val anchorVisibleIndex: Int,
    val isPerTurnMode: Boolean,
    val selectedTurnIndex: Int
)

internal data class BookSelectionBridge(
    val textToolbar: BookReaderAutoCopyTextToolbar,
    val clipboardManager: BookReaderSelectionClipboardManager,
    val selectionColors: TextSelectionColors,
    val uiSnapshot: BookSelectionUiSnapshot
)

internal class BookCopyFlashState(
    val kind: BookCopyFlashKind?,
    val trigger: (BookCopyFlashKind) -> Unit
)

private data class BookViewportState(
    val document: BookDocument,
    val viewportItems: List<BookViewportItem>,
    val renderStyle: BookBlockRenderStyle,
    val selectionBridge: BookSelectionBridge,
    val canSwitchTurns: Boolean = false
)

internal data class BookViewportCallbacks(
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

private data class BookModalBodyState(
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
internal fun rememberBookCopyFlashState(
    openGeneration: Long,
    sharedSpanState: BookReaderSpanSessionState? = null
): BookCopyFlashState {
    var localKind by remember(openGeneration) { mutableStateOf<BookCopyFlashKind?>(null) }
    var localSeq by remember(openGeneration) { mutableIntStateOf(0) }
    val activeSeq = sharedSpanState?.copyFlashSeq ?: localSeq
    val activeKind = if (sharedSpanState != null) sharedSpanState.copyFlashKind else localKind
    LaunchedEffect(activeSeq) {
        if (activeSeq > 0) {
            delay(BOOK_COPY_FLASH_MS)
            if (sharedSpanState != null) {
                sharedSpanState.clearCopyFlash()
            } else {
                localKind = null
            }
        }
    }
    return BookCopyFlashState(
        kind = activeKind,
        trigger = { kind ->
            if (sharedSpanState != null) {
                sharedSpanState.triggerCopyFlash(kind)
            } else {
                localKind = kind
                localSeq++
            }
        }
    )
}

@Composable
internal fun rememberBookSelectionBridge(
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
    spanState: BookReaderSpanSessionState?,
    onInteractionBeforeChange: () -> Unit
): BookTurnViewportState {
    var localSelectedTurnIndex by remember(display.openGeneration) {
        mutableIntStateOf(document.turns.lastIndex.coerceAtLeast(0))
    }
    var localExpandedProgressTurns by remember(display.openGeneration, document) {
        mutableStateOf(emptySet<Int>())
    }
    val selectedTurn = spanState?.selectedTurnIndex ?: localSelectedTurnIndex
    val expandedProgress = spanState?.expandedProgressTurns ?: localExpandedProgressTurns
    val expandedPrompts = spanState?.expandedPromptTurns ?: emptySet()
    val plan = remember(document, display.hideProcess, selectedTurn, expandedProgress, expandedPrompts) {
        resolveBookTurnRenderPlan(
            document = document,
            hideProcess = display.hideProcess,
            selectedTurnIndex = selectedTurn,
            expandedProgressTurns = expandedProgress,
            expandedPromptTurns = expandedPrompts
        )
    }
    return BookTurnViewportState(
        isPerTurnMode = plan.isPerTurnMode,
        safeTurnIndex = plan.safeTurnIndex,
        progressExpanded = plan.progressExpanded,
        promptExpandedOverride = if (spanState != null) plan.promptExpanded else null,
        viewportItems = plan.viewportItems,
        anchorVisibleIndex = plan.anchorVisibleIndex,
        activeTurn = plan.activeTurn,
        selectTurn = { target ->
            if (plan.isPerTurnMode) {
                onInteractionBeforeChange()
                if (spanState != null) {
                    spanState.selectTurn(target, document.turns.size)
                } else {
                    localSelectedTurnIndex = target.coerceIn(0, document.turns.lastIndex)
                }
            }
        },
        toggleProgress = {
            onInteractionBeforeChange()
            if (spanState != null) {
                spanState.toggleProgressForTurn(plan.safeTurnIndex)
            } else {
                localExpandedProgressTurns = if (plan.safeTurnIndex in localExpandedProgressTurns) {
                    localExpandedProgressTurns - plan.safeTurnIndex
                } else {
                    localExpandedProgressTurns + plan.safeTurnIndex
                }
            }
        },
        togglePrompt = spanState?.let { shared ->
            {
                onInteractionBeforeChange()
                shared.togglePromptForTurn(plan.safeTurnIndex)
            }
        }
    )
}

@Composable
fun EinkBookReaderModal(
    document: BookDocument,
    display: EinkBookReaderDisplayState,
    callbacks: EinkBookReaderModalCallbacks
) {
    EinkBookReaderModalImpl(
        document = document,
        display = display,
        callbacks = callbacks,
        spanState = null,
        rawPrimaryDensity = null
    )
}

@Composable
internal fun EinkBookReaderHostModal(
    document: BookDocument,
    display: EinkBookReaderDisplayState,
    callbacks: EinkBookReaderModalCallbacks,
    spanState: BookReaderSpanSessionState?,
    rawPrimaryDensity: Density?
) {
    EinkBookReaderModalImpl(
        document = document,
        display = display,
        callbacks = callbacks,
        spanState = spanState,
        rawPrimaryDensity = rawPrimaryDensity
    )
}

@Composable
private fun EinkBookReaderModalImpl(
    document: BookDocument,
    display: EinkBookReaderDisplayState,
    callbacks: EinkBookReaderModalCallbacks,
    spanState: BookReaderSpanSessionState?,
    rawPrimaryDensity: Density?
) {
    if (spanState != null) {
        remember(display.openGeneration, document) {
            spanState.syncForDocument(display.openGeneration, document)
            true
        }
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
    val coroutineScope = rememberCoroutineScope()
    val horizontalScrollRegistry = remember { BookHorizontalScrollRegistry() }
    val copyFlash = rememberBookCopyFlashState(display.openGeneration, spanState)
    val selectionBridge = rememberBookSelectionBridge(
        isEink = palette.isEink,
        listState = listState,
        callbacks = callbacks,
        palette = palette,
        onCopyFlash = copyFlash.trigger
    )
    val turnState = rememberBookTurnViewportState(document, display, spanState) {
        callbacks.onMarkInteraction()
        selectionBridge.textToolbar.cancelPendingAutoCopy()
    }
    val activeSpanState = spanState?.takeIf { display.dualScreenSpanAvailable && display.dualScreenSpanEnabled }
    val spanModeActive = activeSpanState != null
    val scrollProgress = resolveBookModalScrollProgress(
        spanModeActive = spanModeActive,
        spanState = activeSpanState,
        listState = listState,
        positionSpec = BookScrollPositionSpec(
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
    val chrome = BookSpanPrimaryChrome(
        headerState = headerState,
        headerCallbacks = headerCallbacks,
        selectionBridge = selectionBridge,
        horizontalScrollRegistry = horizontalScrollRegistry,
        onDismiss = callbacks.onDismiss,
        onMarkInteraction = callbacks.onMarkInteraction
    )
    if (activeSpanState != null) {
        BookReaderSpanPrimaryModal(
            spanEnv = BookSpanPrimaryEnv(
                document = document,
                display = display,
                spanState = activeSpanState,
                rawPrimaryDensity = rawPrimaryDensity,
                monoFont = monoFont
            ),
            chrome = chrome
        )
        return
    }
    BookReaderSingleScreenDialog(
        runtime = BookSingleModalRuntime(
            document = document,
            display = display,
            turnState = turnState,
            progress = scrollProgress,
            listState = listState,
            callbacks = callbacks
        ),
        chrome = chrome,
        monoFont = monoFont,
        scope = coroutineScope,
        copyFlashKind = copyFlash.kind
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

@Composable
private fun BookReaderSingleScreenDialog(
    runtime: BookSingleModalRuntime,
    chrome: BookSpanPrimaryChrome,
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

@Composable
private fun resolveBookModalScrollProgress(
    spanModeActive: Boolean,
    spanState: BookReaderSpanSessionState?,
    listState: LazyListState,
    positionSpec: BookScrollPositionSpec
): BookScrollProgress = if (spanModeActive && spanState != null) {
    BookScrollProgress(
        percent = spanState.scrollPercent,
        canScrollBackward = spanState.canScrollBackward,
        canScrollForward = spanState.canScrollForward
    )
} else {
    rememberBookScrollProgress(listState = listState, spec = positionSpec)
}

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

internal fun canReaderJumpLatest(totalItems: Int, canScrollForward: Boolean): Boolean =
    totalItems > 0 && canScrollForward

private fun dispatchBookReaderAction(
    action: BookReaderKeyAction,
    navigator: BookReaderNavigator,
    context: BookActionContext
): Boolean = when (action) {
    BookReaderKeyAction.PAGE_UP -> {
        navigator.stepPage(-1, context.viewportHeightPx)
        true
    }
    BookReaderKeyAction.PAGE_DOWN -> {
        navigator.stepPage(1, context.viewportHeightPx)
        true
    }
    BookReaderKeyAction.SCROLL_UP -> {
        navigator.scrollVertical(-1, context.viewportHeightPx)
        true
    }
    BookReaderKeyAction.SCROLL_DOWN -> {
        navigator.scrollVertical(1, context.viewportHeightPx)
        true
    }
    BookReaderKeyAction.SCROLL_LEFT -> navigator.scrollHorizontal(
        direction = -1,
        viewportWidthPx = context.viewportWidthPx,
        registry = context.horizontalScrollRegistry
    )
    BookReaderKeyAction.SCROLL_RIGHT -> navigator.scrollHorizontal(
        direction = 1,
        viewportWidthPx = context.viewportWidthPx,
        registry = context.horizontalScrollRegistry
    )
    BookReaderKeyAction.JUMP_TOP -> {
        navigator.jumpToTop(context.totalItems)
        true
    }
    BookReaderKeyAction.JUMP_LATEST -> {
        navigator.jumpToLatest(context.totalItems, context.anchorVisibleIndex)
        true
    }
    BookReaderKeyAction.PREV_TURN -> dispatchTurnStepAction(-1, context)
    BookReaderKeyAction.NEXT_TURN -> dispatchTurnStepAction(1, context)
    BookReaderKeyAction.DISMISS -> {
        navigator.dismiss()
        true
    }
}

private fun dispatchTurnStepAction(delta: Int, context: BookActionContext): Boolean {
    if (!context.isPerTurnMode) return false
    val target = context.selectedTurnIndex + delta
    if (target !in 0 until context.turnCount) return false
    context.onSelectTurn(target)
    return true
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
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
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

private class BookReaderNavigator(
    private val listState: LazyListState,
    private val scope: CoroutineScope,
    private val callbacks: EinkBookReaderModalCallbacks,
    private val useAnimations: Boolean
) {
    private var programmaticScrollDepth = 0

    val isProgrammaticScrolling: Boolean
        get() = programmaticScrollDepth > 0

    private fun launchListScroll(block: suspend () -> Unit) {
        scope.launch {
            programmaticScrollDepth++
            try {
                block()
            } finally {
                programmaticScrollDepth = (programmaticScrollDepth - 1).coerceAtLeast(0)
            }
        }
    }

    fun stepPage(direction: Int, viewportHeightPx: Int) {
        callbacks.onMarkInteraction()
        val delta = computeReaderPageStepPx(viewportHeightPx) * direction
        launchListScroll {
            if (useAnimations) {
                listState.animateScrollBy(delta)
            } else {
                listState.scrollBy(delta)
            }
        }
    }

    fun scrollVertical(direction: Int, viewportHeightPx: Int) {
        callbacks.onMarkInteraction()
        val delta = computeReaderVerticalScrollStepPx(viewportHeightPx) * direction
        launchListScroll {
            if (useAnimations) {
                listState.animateScrollBy(delta)
            } else {
                listState.scrollBy(delta)
            }
        }
    }

    fun scrollHorizontal(direction: Int, viewportWidthPx: Int, registry: BookHorizontalScrollRegistry): Boolean {
        val visibleKeys = listState.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? Int }
        val target = registry.resolveTarget(visibleKeys) ?: return false
        callbacks.onMarkInteraction()
        val delta = computeReaderHorizontalScrollStepPx(viewportWidthPx) * direction
        scope.launch {
            if (useAnimations) {
                target.animateScrollBy(delta)
            } else {
                target.scrollBy(delta)
            }
        }
        return true
    }

    fun jumpToTop(totalItems: Int) {
        callbacks.onMarkInteraction()
        if (totalItems <= 0) return
        launchListScroll {
            if (useAnimations) {
                listState.animateScrollToItem(0)
            } else {
                listState.scrollToItem(0)
            }
        }
    }

    fun jumpToLatest(totalItems: Int, anchorVisibleIndex: Int) {
        callbacks.onMarkInteraction()
        if (totalItems <= 0) return
        val lastIdx = (totalItems - 1).coerceAtLeast(0)
        val targetIdx = if (anchorVisibleIndex > 0 && listState.firstVisibleItemIndex < anchorVisibleIndex) {
            anchorVisibleIndex
        } else {
            lastIdx
        }
        launchListScroll {
            if (useAnimations) {
                listState.animateScrollToItem(targetIdx)
            } else {
                listState.scrollToItem(targetIdx)
            }
            if (targetIdx != lastIdx) return@launchListScroll
            val tailOverflow = computeTailOverflowPx(listState)
            if (tailOverflow <= 0f) return@launchListScroll
            if (useAnimations) {
                listState.animateScrollBy(tailOverflow)
            } else {
                listState.scrollBy(tailOverflow)
            }
        }
    }
    fun dismiss() {
        callbacks.onDismiss()
    }
}

private fun computeTailOverflowPx(listState: LazyListState): Float {
    val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull() ?: return 0f
    return ((lastVisible.offset + lastVisible.size) - listState.layoutInfo.viewportEndOffset)
        .coerceAtLeast(0)
        .toFloat()
}

@Composable
private fun rememberReaderNavigator(
    listState: LazyListState,
    coroutineScope: CoroutineScope,
    callbacks: EinkBookReaderModalCallbacks,
    palette: BookReaderPalette
): BookReaderNavigator = remember(listState, coroutineScope, callbacks, palette.useAnimations) {
    BookReaderNavigator(
        listState = listState,
        scope = coroutineScope,
        callbacks = callbacks,
        useAnimations = palette.useAnimations
    )
}

internal fun buildBookHeaderCallbacks(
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

internal suspend fun PointerInputScope.handleBookReaderHorizontalTurnSwipe(
    minSwipeDistancePx: Float,
    canSwitchTurnsProvider: () -> Boolean,
    isScrollingProvider: () -> Boolean,
    isSelectionActiveProvider: () -> Boolean,
    onTurnSwipeAction: (BookReaderKeyAction) -> Unit
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val wasScrollingOnDown = isScrollingProvider()
        var selectionSeen = isSelectionActiveProvider()
        val startX = down.position.x
        val startY = down.position.y
        var lastX = startX
        var maxAbsDy = 0f
        var childConsumed = down.isConsumed
        var releasedCleanly = false

        while (true) {
            val ev = awaitPointerEvent()
            if (isSelectionActiveProvider()) {
                selectionSeen = true
            }
            if (ev.changes.any { it.isConsumed } || ev.changes.size > 1) {
                childConsumed = true
            }
            val cur = ev.changes.firstOrNull { it.id == down.id } ?: break
            lastX = cur.position.x
            maxAbsDy = maxOf(maxAbsDy, abs(cur.position.y - startY))
            if (!cur.pressed) {
                releasedCleanly = !cur.isConsumed
                break
            }
        }
        if (!releasedCleanly) return@awaitEachGesture
        if (isSelectionActiveProvider()) {
            selectionSeen = true
        }

        val action = resolveBookReaderHorizontalSwipeAction(
            BookHorizontalSwipeInput(
                deltaX = lastX - startX,
                deltaY = maxAbsDy,
                minSwipeDistancePx = minSwipeDistancePx,
                canSwitchTurns = canSwitchTurnsProvider(),
                wasScrollingOnDown = wasScrollingOnDown,
                childConsumed = childConsumed,
                hadActiveSelection = selectionSeen
            )
        )
        if (action != null) {
            onTurnSwipeAction(action)
        }
    }
}

internal fun resolveBookReaderDisplayTitle(title: String, defaultTitle: String): String =
    if (title.isBlank() || title == "终端阅读" || title == "阅读视图") defaultTitle else title

internal fun resolveBookSourceDisplayLabel(rawSource: String, strings: AppStrings): String = when (rawSource) {
    "herdr-core" -> strings.overlays.readerSourceHerdr
    "hct 语义提取" -> strings.overlays.readerSourceHctJson
    "终端屏幕提取 (已去框)" -> strings.overlays.readerSourceHctScreen
    "终端输出提取" -> strings.overlays.readerSourceTerminal
    else -> rawSource
}

@Composable
internal fun BookReaderHeader(state: BookHeaderUiState, callbacks: BookHeaderCallbacks) {
    val strings = LocalAppStrings.current
    val palette = state.palette
    val displayTitle = resolveBookReaderDisplayTitle(state.document.title, strings.overlays.readerDefaultTitle)
    var moreMenuOpen by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val popupOffsetY = remember(density) { with(density) { 48.dp.roundToPx() } }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .background(palette.toolbarBackground)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = displayTitle,
            color = palette.ink,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp)
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (state.dualScreenSpanAvailable) {
                BookSpanTogglePill(
                    spanEnabled = state.dualScreenSpanEnabled,
                    palette = palette,
                    onClick = callbacks.onToggleDualScreenSpan
                )
            }
            if (state.document.hasProcessBlocks || state.hideProcess) {
                BookCompactRawSegmentedControl(
                    hideProcess = state.hideProcess,
                    palette = palette,
                    onToggleHideProcess = callbacks.onToggleHideProcess
                )
            }
            BookTextActionButton(
                label = "↻",
                palette = palette,
                onClick = callbacks.onRefresh,
                modifier = Modifier.size(48.dp),
                style = BookActionButtonStyle(
                    enabled = !state.isRefreshing,
                    horizontalPad = 0.dp,
                    contentDescription = if (state.isRefreshing) {
                        strings.overlays.readerRefreshing
                    } else {
                        strings.overlays.readerRefresh
                    }
                )
            )
            Box {
                BookTextActionButton(
                    label = "⋯",
                    palette = palette,
                    onClick = { moreMenuOpen = !moreMenuOpen },
                    modifier = Modifier.size(48.dp),
                    style = BookActionButtonStyle(
                        horizontalPad = 0.dp,
                        contentDescription = strings.overlays.readerMoreSettings
                    )
                )
                if (moreMenuOpen) {
                    Popup(
                        alignment = Alignment.TopEnd,
                        offset = IntOffset(0, popupOffsetY),
                        onDismissRequest = { moreMenuOpen = false },
                        properties = PopupProperties(focusable = true)
                    ) {
                        BookReaderMorePopupPanel(
                            state = state,
                            callbacks = callbacks,
                            onClosePopup = { moreMenuOpen = false }
                        )
                    }
                }
            }
            BookTextActionButton(
                label = "✕",
                palette = palette,
                onClick = callbacks.onDismiss,
                modifier = Modifier.size(48.dp),
                style = BookActionButtonStyle(
                    horizontalPad = 0.dp,
                    contentDescription = strings.common.close
                )
            )
        }
    }
}

@Composable
internal fun BookSpanTogglePill(
    spanEnabled: Boolean,
    palette: BookReaderPalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val label = if (spanEnabled) strings.overlays.readerSpanDualScreen else strings.overlays.readerSingleScreen
    val bgColor = if (spanEnabled) palette.activePillBg else Color.Transparent
    val fgColor = if (spanEnabled) palette.activePillText else palette.ink
    val border = if (spanEnabled) null else BorderStroke(1.dp, if (palette.isEink) palette.ink else palette.border)
    Box(
        modifier = modifier
            .padding(end = 4.dp)
            .defaultMinSize(minHeight = 48.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.height(32.dp),
            shape = RoundedCornerShape(6.dp),
            color = bgColor,
            border = border
        ) {
            Box(
                modifier = Modifier.padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    color = fgColor,
                    fontSize = 12.sp,
                    fontWeight = if (spanEnabled) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
internal fun BookCompactRawSegmentedControl(
    hideProcess: Boolean,
    palette: BookReaderPalette,
    onToggleHideProcess: () -> Unit
) {
    val strings = LocalAppStrings.current
    val borderColor = if (palette.isEink) palette.ink else palette.border
    val leftShape = RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp)
    val rightShape = RoundedCornerShape(topEnd = 6.dp, bottomEnd = 6.dp)

    Row(
        modifier = Modifier
            .padding(end = 2.dp)
            .defaultMinSize(minHeight = 48.dp)
            .drawWithContent {
                drawContent()
                val capsuleHeight = 32.dp.toPx()
                val top = (size.height - capsuleHeight) / 2f
                val strokePx = 1.dp.toPx()
                val radius = 6.dp.toPx()
                drawRoundRect(
                    color = borderColor,
                    topLeft = Offset(strokePx / 2f, top + strokePx / 2f),
                    size = Size(size.width - strokePx, capsuleHeight - strokePx),
                    cornerRadius = CornerRadius(radius, radius),
                    style = Stroke(width = strokePx)
                )
            },
        verticalAlignment = Alignment.CenterVertically
    ) {
        BookSegmentHalf(
            label = strings.overlays.readerCompactLabel,
            active = hideProcess,
            shape = leftShape,
            palette = palette,
            onClick = { if (!hideProcess) onToggleHideProcess() }
        )
        BookSegmentHalf(
            label = strings.overlays.readerRawLabel,
            active = !hideProcess,
            shape = rightShape,
            palette = palette,
            onClick = { if (hideProcess) onToggleHideProcess() }
        )
    }
}

@Composable
private fun BookSegmentHalf(
    label: String,
    active: Boolean,
    shape: RoundedCornerShape,
    palette: BookReaderPalette,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .defaultMinSize(minHeight = 48.dp)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .height(32.dp)
                .clip(shape)
                .background(if (active) palette.activePillBg else Color.Transparent)
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = if (active) palette.activePillText else palette.ink,
                fontSize = 12.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun BookReaderMorePopupPanel(
    state: BookHeaderUiState,
    callbacks: BookHeaderCallbacks,
    onClosePopup: () -> Unit
) {
    val strings = LocalAppStrings.current
    val palette = state.palette
    val popupBorder = if (palette.isEink) palette.ink else palette.border
    val displaySource = resolveBookSourceDisplayLabel(state.document.sourceLabel, strings)
        .ifBlank { strings.common.none }

    Surface(
        modifier = Modifier.width(248.dp),
        shape = RoundedCornerShape(8.dp),
        color = palette.background,
        border = BorderStroke(1.dp, popupBorder),
        shadowElevation = if (palette.isEink) 0.dp else 6.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .padding(start = 14.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.overlays.readerFontSizeLabel,
                    color = palette.ink,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
                BookTextActionButton(
                    label = "A−",
                    palette = palette,
                    onClick = callbacks.onDecreaseFont,
                    modifier = Modifier.size(48.dp),
                    style = BookActionButtonStyle(
                        enabled = state.fontSizeSp > BOOK_READER_MIN_FONT_SP,
                        horizontalPad = 0.dp
                    )
                )
                Text(
                    text = "${state.fontSizeSp.roundToInt()}",
                    color = palette.ink,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                BookTextActionButton(
                    label = "A+",
                    palette = palette,
                    onClick = callbacks.onIncreaseFont,
                    modifier = Modifier.size(48.dp),
                    style = BookActionButtonStyle(
                        enabled = state.fontSizeSp < BOOK_READER_MAX_FONT_SP,
                        horizontalPad = 0.dp
                    )
                )
            }

            BookPopupMenuRow(
                label = if (state.isPerTurnMode) {
                    strings.overlays.readerCopyTurn
                } else {
                    strings.overlays.readerCopyAll
                },
                trailingText = null,
                trailingColor = palette.mutedInk,
                palette = palette,
                onClick = {
                    callbacks.onCopy()
                    onClosePopup()
                }
            )

            if (state.kaleidoToggleVisible) {
                BookPopupMenuRow(
                    label = strings.overlays.readerKaleidoLabel,
                    trailingText = if (state.kaleidoAccent) {
                        strings.overlays.readerToggleOn
                    } else {
                        strings.overlays.readerToggleOff
                    },
                    trailingColor = if (state.kaleidoAccent) BookKaleidoColors.Vermilion else palette.mutedInk,
                    palette = palette,
                    onClick = callbacks.onToggleKaleidoAccent
                )
            }

            HorizontalDivider(thickness = if (palette.isEink) 1.dp else 0.5.dp, color = palette.divider)
            Text(
                text = "${strings.overlays.readerSourcePrefix}$displaySource",
                color = palette.mutedInk,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            )
        }
    }
}

@Composable
private fun BookPopupMenuRow(
    label: String,
    trailingText: String?,
    trailingColor: Color,
    palette: BookReaderPalette,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val (bgColor, fgColor) = resolvePressedActionColors(
        pressed = isPressed,
        enabled = true,
        normalFg = palette.ink,
        palette = palette
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .background(bgColor)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = fgColor,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )
        if (trailingText != null) {
            Text(
                text = trailingText,
                color = if (isPressed && palette.isEink) fgColor else trailingColor,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
internal fun BookReaderFooter(state: BookFooterUiState, callbacks: BookFooterCallbacks) {
    val strings = LocalAppStrings.current
    val palette = state.palette
    val progress = state.progress
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.toolbarBackground)
    ) {
        val isCompact = maxWidth < BOOK_COMPACT_FOOTER_DP.dp
        val buttonPadH = if (isCompact) 8.dp else 10.dp
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .padding(horizontal = if (isCompact) 4.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically
            ) {
                BookTextActionButton(
                    label = if (isCompact) "⤒" else strings.overlays.readerTopLabel,
                    palette = palette,
                    onClick = callbacks.onJumpTop,
                    style = BookActionButtonStyle(
                        enabled = progress.canScrollBackward,
                        horizontalPad = buttonPadH,
                        contentDescription = strings.overlays.readerTopLabel
                    )
                )
            }

            Box(
                modifier = Modifier.padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                BookFooterCenterStatus(
                    percent = progress.percent,
                    selectionCopyAvailable = state.selectionCopyAvailable,
                    copyFlashKind = state.copyFlashKind,
                    palette = palette,
                    onCopySelectionNow = callbacks.onCopySelectionNow
                )
            }

            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                BookTextActionButton(
                    label = if (isCompact) "⤓" else strings.overlays.readerJumpLatest,
                    palette = palette,
                    onClick = callbacks.onJumpLatest,
                    style = BookActionButtonStyle(
                        enabled = state.canJumpLatest,
                        textColor = if (palette.isEink) palette.ink else palette.accent,
                        fontWeight = if (palette.isEink && state.canJumpLatest) FontWeight.Bold else FontWeight.Medium,
                        horizontalPad = buttonPadH,
                        contentDescription = strings.overlays.readerJumpLatest
                    )
                )
            }
        }
    }
}

@Composable
private fun BookFooterCenterStatus(
    percent: Int,
    selectionCopyAvailable: Boolean,
    copyFlashKind: BookCopyFlashKind?,
    palette: BookReaderPalette,
    onCopySelectionNow: () -> Unit
) {
    val strings = LocalAppStrings.current
    if (selectionCopyAvailable) {
        val latestOnCopySelectionNow by rememberUpdatedState(onCopySelectionNow)
        Box(
            modifier = Modifier
                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    onClick(label = strings.overlays.readerCopySelection) {
                        latestOnCopySelectionNow()
                        true
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { latestOnCopySelectionNow() })
                },
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .height(30.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(palette.activePillBg)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = strings.overlays.readerCopySelection,
                    color = palette.activePillText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    } else {
        val (text, color, weight) = when (copyFlashKind) {
            BookCopyFlashKind.SELECTION -> Triple(
                strings.overlays.readerSelectionCopied,
                palette.accent,
                FontWeight.SemiBold
            )
            BookCopyFlashKind.ALL -> Triple(
                strings.overlays.readerCopied,
                palette.accent,
                FontWeight.SemiBold
            )
            null -> Triple(
                "$percent%",
                palette.mutedInk,
                FontWeight.Normal
            )
        }
        Text(
            text = text,
            color = color,
            fontSize = 13.sp,
            fontWeight = weight,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip
        )
    }
}

private fun resolvePressedActionColors(
    pressed: Boolean,
    enabled: Boolean,
    normalFg: Color,
    palette: BookReaderPalette
): Pair<Color, Color> {
    val activePressed = pressed && enabled
    val bgColor = when {
        activePressed && palette.isEink -> palette.activePillBg
        activePressed -> palette.surface
        else -> Color.Transparent
    }
    val fgColor = when {
        !enabled -> palette.disabledInk
        activePressed && palette.isEink -> palette.activePillText
        else -> normalFg
    }
    return bgColor to fgColor
}

@Composable
internal fun BookTextActionButton(
    label: String,
    palette: BookReaderPalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: BookActionButtonStyle = BookActionButtonStyle()
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val (bgColor, fgColor) = resolvePressedActionColors(
        pressed = isPressed,
        enabled = style.enabled,
        normalFg = style.textColor ?: palette.ink,
        palette = palette
    )
    val semanticsModifier = if (style.contentDescription != null) {
        Modifier.semantics { contentDescription = style.contentDescription }
    } else {
        Modifier
    }
    Box(
        modifier = modifier
            .then(semanticsModifier)
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(bgColor)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = style.enabled,
                onClick = onClick
            )
            .padding(horizontal = style.horizontalPad),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = fgColor,
            fontSize = 14.sp,
            fontWeight = style.fontWeight,
            maxLines = 1,
            softWrap = false
        )
    }
}

private fun Float.emDp(fontSizeSp: Float): Dp = (this * fontSizeSp.coerceAtMost(BOOK_SPACING_BASE_CAP_SP)).dp

@Composable
internal fun BookViewportRowItem(
    item: BookViewportItem,
    isFirst: Boolean,
    renderStyle: BookBlockRenderStyle,
    callbacks: BookViewportCallbacks
) {
    val palette = renderStyle.palette
    when (item) {
        is BookViewportItem.PromptHeader -> BookTurnPromptHeaderCard(
            item = item,
            fontSizeSp = renderStyle.fontSizeSp,
            monoFont = renderStyle.monoFont,
            palette = palette,
            expandOverride = callbacks.promptExpandedOverride?.let { expanded ->
                callbacks.onTogglePromptExpanded?.let { onToggle ->
                    BookPromptExpandOverride(expanded = expanded, onToggle = onToggle)
                }
            }
        )
        is BookViewportItem.ProgressToggle -> BookTurnProgressToggleRow(
            item = item,
            palette = palette,
            onToggle = callbacks.onToggleProgress
        )
        is BookViewportItem.BlockItem -> if (item.isProgressSegment) {
            BookTurnProgressBlockWrapper(palette = palette) {
                BookReaderBlockItem(
                    blockKey = item.blockKey,
                    block = item.block,
                    isFirst = isFirst,
                    renderStyle = renderStyle
                )
            }
        } else {
            BookReaderBlockItem(
                blockKey = item.blockKey,
                block = item.block,
                isFirst = isFirst,
                renderStyle = renderStyle
            )
        }
        is BookViewportItem.TurnNoBodyNotice -> BookTurnNoBodyCard(
            hasRawProcess = item.hasRawProcess,
            palette = palette,
            onShowRaw = callbacks.onShowProcess
        )
    }
}

@Composable
private fun BookReaderBlockItem(blockKey: Int, block: BookBlock, isFirst: Boolean, renderStyle: BookBlockRenderStyle) {
    val fontSizeSp = renderStyle.fontSizeSp
    val monoFont = renderStyle.monoFont
    val palette = renderStyle.palette
    when (block) {
        is BookBlock.Divider -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 1.2f.emDp(fontSizeSp)),
                contentAlignment = Alignment.Center
            ) {
                DisableSelection {
                    BasicText(
                        text = "· · ·",
                        style = TextStyle(
                            color = palette.mutedInk,
                            fontSize = 14.sp,
                            fontFamily = FontFamily.SansSerif
                        )
                    )
                }
            }
        }
        is BookBlock.Heading -> {
            if (!isFirst) {
                val topGap = if (block.level <= 2) 1.6f.emDp(fontSizeSp) else 1.1f.emDp(fontSizeSp)
                Spacer(modifier = Modifier.height(topGap))
            }
            BookHeadingRow(
                block = block,
                fontSizeSp = fontSizeSp,
                monoFont = monoFont,
                palette = palette
            )
            Spacer(modifier = Modifier.height(0.45f.emDp(fontSizeSp)))
        }
        is BookBlock.CodeBlock -> {
            if (!isFirst) Spacer(modifier = Modifier.height(0.9f.emDp(fontSizeSp)))
            BookCodeBlockCard(
                blockKey = blockKey,
                block = block,
                renderStyle = renderStyle
            )
            Spacer(modifier = Modifier.height(0.9f.emDp(fontSizeSp)))
        }
        is BookBlock.Paragraph,
        is BookBlock.BulletItem,
        is BookBlock.Quote -> {
            if (!isFirst && block is BookBlock.Paragraph && block.role == BookParagraphRole.USER_PROMPT) {
                Spacer(modifier = Modifier.height(1.5f.emDp(fontSizeSp)))
            }
            BookProseBlockRow(
                block = block,
                fontSizeSp = fontSizeSp,
                monoFont = monoFont,
                palette = palette
            )
            Spacer(modifier = Modifier.height(resolveProseBottomGapDp(block, fontSizeSp)))
        }
    }
}

@Composable
private fun BookToolProcessWrapper(palette: BookReaderPalette, content: @Composable () -> Unit) {
    val hairlineColor = if (palette.isEink) palette.border else palette.divider
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp)
            .height(IntrinsicSize.Min)
    ) {
        Box(
            modifier = Modifier
                .width(1.5.dp)
                .fillMaxHeight()
                .background(hairlineColor)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Box(modifier = Modifier.weight(1f)) {
            content()
        }
    }
}

@Composable
private fun BookHeadingRow(
    block: BookBlock.Heading,
    fontSizeSp: Float,
    monoFont: FontFamily,
    palette: BookReaderPalette
) {
    val isTool = block.isToolProcess
    val headingSp = if (isTool) {
        (fontSizeSp * 0.88f).coerceAtLeast(BOOK_MIN_TOOL_PROCESS_FONT_SP)
    } else {
        when (block.level) {
            1 -> fontSizeSp * 1.30f
            2 -> fontSizeSp * 1.18f
            else -> fontSizeSp * 1.09f
        }
    }
    val headingWeight = when {
        isTool -> FontWeight.Medium
        block.level <= 2 -> FontWeight.Bold
        palette.isEink -> FontWeight.Bold
        else -> FontWeight.SemiBold
    }
    val headingStyle = if (isTool) FontStyle.Italic else FontStyle.Normal
    val headingColor = if (isTool) palette.processInk else palette.headingInk
    val lineMult = if (isTool) BOOK_TOOL_PROCESS_LINE_HEIGHT_MULT else BOOK_HEADING_LINE_HEIGHT_MULT
    val style = TextStyle(
        color = headingColor,
        fontSize = headingSp.sp,
        lineHeight = (headingSp * lineMult).sp,
        fontWeight = headingWeight,
        fontStyle = headingStyle,
        fontFamily = FontFamily.SansSerif
    )
    val spanConfig = remember(monoFont, headingColor, headingWeight, headingStyle, isTool) {
        BookSpanRenderConfig(
            monoFont = monoFont,
            baseColor = headingColor,
            baseWeight = headingWeight,
            boldWeight = headingWeight,
            fontStyle = headingStyle,
            isProcess = isTool
        )
    }
    val annotated = remember(block.spans, palette, spanConfig) {
        spansToAnnotatedString(block.spans, palette, spanConfig)
    }
    if (isTool) {
        BookToolProcessWrapper(palette = palette) {
            BasicText(text = annotated, style = style, modifier = Modifier.fillMaxWidth())
        }
    } else {
        BasicText(text = annotated, style = style, modifier = Modifier.fillMaxWidth())
    }
}

private data class BookProseRenderModel(
    val calloutKind: BookCalloutKind,
    val showCalloutBar: Boolean,
    val isUserPrompt: Boolean,
    val isProcess: Boolean,
    val textStyle: TextStyle,
    val spanConfig: BookSpanRenderConfig,
    val displaySpans: List<BookTextSpan>
)

private fun resolveProseBaseColor(
    block: BookBlock,
    isUserPrompt: Boolean,
    isProcess: Boolean,
    palette: BookReaderPalette
): Color = when {
    isProcess -> palette.processInk
    isUserPrompt -> if (palette.isEink) palette.ink else palette.secondaryInk
    block is BookBlock.Quote -> palette.secondaryInk
    else -> palette.ink
}

private fun resolveProseCalloutKind(block: BookBlock, isProcess: Boolean, role: BookParagraphRole): BookCalloutKind =
    if (isProcess || role != BookParagraphRole.BODY) {
        BookCalloutKind.NONE
    } else {
        classifyBookCalloutKind(block)
    }

private fun resolveProseWeights(isEink: Boolean, isEmphasizedRole: Boolean): Pair<FontWeight, FontWeight> {
    val bodyWeight = if (isEink) FontWeight.Medium else FontWeight.Normal
    val boldWeight = if (isEink) FontWeight.Bold else FontWeight.SemiBold
    val baseWeight = if (isEmphasizedRole) boldWeight else bodyWeight
    val spanBoldWeight = if (isEmphasizedRole) FontWeight.Bold else boldWeight
    return baseWeight to spanBoldWeight
}

private fun resolveProseRenderModel(
    block: BookBlock,
    fontSizeSp: Float,
    monoFont: FontFamily,
    palette: BookReaderPalette
): BookProseRenderModel {
    val isProcess = block.isToolProcessBlock()
    val role = (block as? BookBlock.Paragraph)?.role ?: BookParagraphRole.BODY
    val isUserPrompt = role == BookParagraphRole.USER_PROMPT
    val isCommand = role == BookParagraphRole.COMMAND
    val calloutKind = resolveProseCalloutKind(block, isProcess, role)
    val showCalloutBar = calloutKind != BookCalloutKind.NONE &&
        block !is BookBlock.Quote &&
        (!palette.isEink || palette.kaleidoAccent)
    val (baseWeight, spanBoldWeight) = if (isProcess) {
        FontWeight.Normal to FontWeight.Medium
    } else {
        resolveProseWeights(palette.isEink, isUserPrompt || isCommand)
    }
    val baseColor = resolveProseBaseColor(block, isUserPrompt, isProcess, palette)
    val fontSize = when {
        isProcess -> resolveBookToolProcessFontSp(fontSizeSp)
        block is BookBlock.Quote -> (fontSizeSp - 0.5f).coerceAtLeast(14f)
        else -> fontSizeSp
    }
    val lineHeightMult = if (isProcess) {
        BOOK_TOOL_PROCESS_LINE_HEIGHT_MULT
    } else {
        resolveBookBodyLineHeightMult(fontSizeSp)
    }
    val fontStyle = if (isProcess) FontStyle.Italic else FontStyle.Normal
    val rawSpans = resolveProseBlockSpans(block)
    val displaySpans = if (isUserPrompt) stripUserPromptDisplayPrefix(rawSpans).ifEmpty { rawSpans } else rawSpans
    return BookProseRenderModel(
        calloutKind = calloutKind,
        showCalloutBar = showCalloutBar,
        isUserPrompt = isUserPrompt,
        isProcess = isProcess,
        textStyle = TextStyle(
            color = baseColor,
            fontSize = fontSize.sp,
            lineHeight = (fontSize * lineHeightMult).sp,
            fontWeight = baseWeight,
            fontStyle = fontStyle,
            fontFamily = if (isCommand) monoFont else FontFamily.SansSerif
        ),
        spanConfig = BookSpanRenderConfig(
            monoFont = monoFont,
            baseColor = baseColor,
            baseWeight = baseWeight,
            boldWeight = spanBoldWeight,
            fontStyle = fontStyle,
            isProcess = isProcess
        ),
        displaySpans = displaySpans
    )
}

@Composable
private fun BookProseBlockRow(block: BookBlock, fontSizeSp: Float, monoFont: FontFamily, palette: BookReaderPalette) {
    val model = remember(block, fontSizeSp, monoFont, palette) {
        resolveProseRenderModel(block, fontSizeSp, monoFont, palette)
    }
    val annotated = remember(model.displaySpans, palette, model.spanConfig) {
        spansToAnnotatedString(model.displaySpans, palette, model.spanConfig)
    }

    val renderContent: @Composable () -> Unit = {
        when (block) {
            is BookBlock.BulletItem -> BookBulletRow(
                block = block,
                annotated = annotated,
                style = model.textStyle,
                fontSizeSp = fontSizeSp,
                palette = palette
            )
            is BookBlock.Quote -> BookQuoteRow(
                block = block,
                annotated = annotated,
                style = model.textStyle,
                calloutKind = model.calloutKind,
                palette = palette
            )
            else -> if (model.isUserPrompt) {
                BookUserPromptRow(
                    annotated = annotated,
                    style = model.textStyle,
                    isProcess = model.isProcess,
                    palette = palette
                )
            } else {
                BasicText(text = annotated, style = model.textStyle, modifier = Modifier.fillMaxWidth())
            }
        }
    }

    when {
        model.showCalloutBar -> BookCalloutBarWrapper(
            calloutKind = model.calloutKind,
            palette = palette,
            content = renderContent
        )
        model.isProcess && block !is BookBlock.Quote -> BookToolProcessWrapper(
            palette = palette,
            content = renderContent
        )
        else -> Box(modifier = Modifier.fillMaxWidth()) {
            renderContent()
        }
    }
}

@Composable
private fun BookCalloutBarWrapper(
    calloutKind: BookCalloutKind,
    palette: BookReaderPalette,
    content: @Composable () -> Unit
) {
    val barColor = if (calloutKind == BookCalloutKind.ERROR) palette.errorAccent else palette.warningAccent
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
    ) {
        Box(
            modifier = Modifier
                .width(2.dp)
                .fillMaxHeight()
                .background(barColor)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Box(modifier = Modifier.weight(1f)) {
            content()
        }
    }
}

@Composable
private fun BookUserPromptRow(
    annotated: AnnotatedString,
    style: TextStyle,
    isProcess: Boolean,
    palette: BookReaderPalette
) {
    val barColor = when {
        isProcess -> palette.processInk
        palette.isEink -> palette.ink
        else -> palette.mutedInk
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
    ) {
        Box(
            modifier = Modifier
                .width(2.dp)
                .fillMaxHeight()
                .background(barColor)
        )
        Spacer(modifier = Modifier.width(10.dp))
        BasicText(
            text = annotated,
            style = style,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun BookBulletRow(
    block: BookBlock.BulletItem,
    annotated: AnnotatedString,
    style: TextStyle,
    fontSizeSp: Float,
    palette: BookReaderPalette
) {
    val isOrdered = block.marker.firstOrNull()?.isDigit() == true
    val isTool = block.isToolProcess
    val markerFontSp = if (isTool) resolveBookToolProcessFontSp(fontSizeSp) else fontSizeSp
    val markerLineMult = if (isTool) {
        BOOK_TOOL_PROCESS_LINE_HEIGHT_MULT
    } else {
        resolveBookBodyLineHeightMult(fontSizeSp)
    }
    val markerColor = if (isTool) palette.processInk else palette.secondaryInk
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        DisableSelection {
            BasicText(
                text = block.marker,
                style = TextStyle(
                    color = markerColor,
                    fontSize = markerFontSp.sp,
                    lineHeight = (markerFontSp * markerLineMult).sp,
                    fontWeight = FontWeight.Normal,
                    fontStyle = if (isTool) FontStyle.Italic else FontStyle.Normal,
                    fontFamily = FontFamily.SansSerif,
                    textAlign = if (isOrdered) TextAlign.End else TextAlign.Start
                ),
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.width(resolveBulletMarkerWidthDp(isOrdered, markerFontSp))
            )
        }
        if (isOrdered) {
            Spacer(modifier = Modifier.width(6.dp))
        }
        BasicText(
            text = annotated,
            style = style,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun BookQuoteRow(
    block: BookBlock.Quote,
    annotated: AnnotatedString,
    style: TextStyle,
    calloutKind: BookCalloutKind,
    palette: BookReaderPalette
) {
    val barColor = when {
        block.isToolProcess -> palette.processInk
        palette.isEink && !palette.kaleidoAccent -> palette.ink
        calloutKind == BookCalloutKind.ERROR -> palette.errorAccent
        calloutKind == BookCalloutKind.WARNING -> palette.warningAccent
        else -> palette.accent
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
    ) {
        Box(
            modifier = Modifier
                .width(2.dp)
                .fillMaxHeight()
                .background(barColor)
        )
        Spacer(modifier = Modifier.width(12.dp))
        BasicText(
            text = annotated,
            style = style,
            modifier = Modifier.weight(1f)
        )
    }
}

private data class BookCodeBlockSpec(
    val showDiffHighlights: Boolean,
    val cardBg: Color,
    val textColor: Color,
    val codeSp: Float,
    val showLanguageTag: Boolean,
    val codePadding: PaddingValues
)

private fun resolveBookCodeBlockSpec(
    block: BookBlock.CodeBlock,
    fontSizeSp: Float,
    palette: BookReaderPalette
): BookCodeBlockSpec {
    val isDiff = isDiffCodeBlock(block.language, block.lines)
    val showDiffHighlights = isDiff && (!palette.isEink || palette.kaleidoAccent)
    val cardBg = if (palette.isEink && showDiffHighlights) palette.background else palette.surface
    val showLanguageTag = block.language.isNotEmpty() && !block.language.equals("table", ignoreCase = true)
    val codePadding = if (showLanguageTag) {
        PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 10.dp)
    } else {
        PaddingValues(horizontal = 12.dp, vertical = 10.dp)
    }
    return BookCodeBlockSpec(
        showDiffHighlights = showDiffHighlights,
        cardBg = cardBg,
        textColor = palette.ink,
        codeSp = (fontSizeSp * BOOK_CODE_FONT_RATIO).coerceAtLeast(BOOK_MIN_CODE_FONT_SP),
        showLanguageTag = showLanguageTag,
        codePadding = codePadding
    )
}

@Composable
private fun BookCodeBlockCard(blockKey: Int, block: BookBlock.CodeBlock, renderStyle: BookBlockRenderStyle) {
    val fontSizeSp = renderStyle.fontSizeSp
    val monoFont = renderStyle.monoFont
    val palette = renderStyle.palette
    val codeScrollState = rememberScrollState()
    DisposableEffect(renderStyle.horizontalScrollRegistry, blockKey, codeScrollState) {
        renderStyle.horizontalScrollRegistry.register(blockKey, codeScrollState)
        onDispose {
            renderStyle.horizontalScrollRegistry.unregister(blockKey, codeScrollState)
        }
    }
    LaunchedEffect(codeScrollState.isScrollInProgress) {
        if (codeScrollState.isScrollInProgress) {
            renderStyle.horizontalScrollRegistry.markActive(blockKey)
        }
    }
    val spec = remember(block.language, block.lines, fontSizeSp, palette) {
        resolveBookCodeBlockSpec(block, fontSizeSp, palette)
    }
    val style = TextStyle(
        color = spec.textColor,
        fontSize = spec.codeSp.sp,
        lineHeight = (spec.codeSp * BOOK_CODE_LINE_HEIGHT_MULT).sp,
        fontWeight = FontWeight.Normal,
        fontFamily = monoFont
    )
    val (annotated, diffLineKinds) = remember(block.lines, spec.showDiffHighlights, palette) {
        buildCodeBlockAnnotatedText(
            lines = block.lines,
            highlightDiff = spec.showDiffHighlights,
            palette = palette
        )
    }
    var codeTextLayout by remember(annotated) { mutableStateOf<TextLayoutResult?>(null) }
    val shape = RoundedCornerShape(4.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(spec.cardBg, shape)
    ) {
        if (spec.showLanguageTag) {
            BookCodeLanguageTagRow(language = block.language, palette = palette)
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(codeScrollState, enabled = codeScrollState.maxValue > 0)
                .padding(spec.codePadding)
        ) {
            BasicText(
                text = annotated,
                style = style,
                softWrap = false,
                onTextLayout = { layout -> if (spec.showDiffHighlights) codeTextLayout = layout },
                modifier = Modifier
                    .padding(start = if (spec.showDiffHighlights) 8.dp else 0.dp)
                    .drawBehind {
                        val layout = codeTextLayout
                        if (spec.showDiffHighlights && layout != null) {
                            drawDiffLineDecorations(layout, diffLineKinds, palette)
                        }
                    }
            )
        }
    }
}

@Composable
private fun BookCodeLanguageTagRow(language: String, palette: BookReaderPalette) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 7.dp),
        horizontalArrangement = Arrangement.End
    ) {
        DisableSelection {
            BasicText(
                text = language,
                style = TextStyle(
                    color = palette.mutedInk,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = FontFamily.SansSerif
                ),
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

private fun DrawScope.drawDiffLineDecorations(
    layout: TextLayoutResult,
    diffLineKinds: List<Pair<IntRange, BookDiffLineKind>>,
    palette: BookReaderPalette
) {
    val barWidthPx = 2.5.dp.toPx()
    val barX = -6.dp.toPx()
    val bgStartX = -8.dp.toPx()
    val bgWidth = (size.width + 8.dp.toPx()).coerceAtLeast(1f)

    for (lineIdx in 0 until layout.lineCount) {
        val kind = resolveDiffLineKindAt(layout.getLineStart(lineIdx), diffLineKinds) ?: continue
        val top = layout.getLineTop(lineIdx)
        val height = (layout.getLineBottom(lineIdx) - top).coerceAtLeast(1f)
        if (!palette.isEink) {
            val bgColor = when (kind) {
                BookDiffLineKind.ADD -> palette.diffAddBg
                BookDiffLineKind.REMOVE -> palette.diffRemoveBg
                else -> Color.Transparent
            }
            if (bgColor != Color.Transparent) {
                drawRect(color = bgColor, topLeft = Offset(bgStartX, top), size = Size(bgWidth, height))
            }
        }
        val barColor = when (kind) {
            BookDiffLineKind.ADD -> palette.diffAddInk
            BookDiffLineKind.REMOVE -> palette.diffRemoveInk
            BookDiffLineKind.HUNK -> palette.diffHunkInk
            BookDiffLineKind.META -> null
        }
        if (barColor != null) {
            drawRect(color = barColor, topLeft = Offset(barX, top), size = Size(barWidthPx, height))
        }
    }
}

private fun buildCodeBlockAnnotatedText(
    lines: List<String>,
    highlightDiff: Boolean,
    palette: BookReaderPalette
): Pair<AnnotatedString, List<Pair<IntRange, BookDiffLineKind>>> {
    if (!highlightDiff) {
        return AnnotatedString(lines.joinToString("\n")) to emptyList()
    }
    val lineKinds = ArrayList<Pair<IntRange, BookDiffLineKind>>(lines.size)
    val annotated = buildAnnotatedString {
        var offset = 0
        var inHunk = false
        lines.forEachIndexed { idx, line ->
            if (idx > 0) {
                append('\n')
                offset++
            }
            val kind = classifyDiffLineKind(line)
            val isFileHeader = isDiffFileHeaderLine(lines, idx, line, inHunk)
            inHunk = nextAnnotatedHunkState(kind, line, isFileHeader, inHunk)
            val end = offset + line.length
            if (kind != null) {
                lineKinds.add((offset until end) to kind)
            }
            appendDiffAnnotatedLine(line, kind, isFileHeader, palette)
            offset = end
        }
    }
    return annotated to lineKinds
}

private fun isDiffFileHeaderLine(lines: List<String>, idx: Int, line: String, inHunk: Boolean): Boolean {
    val isMinusHdr = line.startsWith("--- ")
    val isPlusHdr = line.startsWith("+++ ")
    if (!isMinusHdr && !isPlusHdr) return false
    if (!inHunk) return true
    return if (isMinusHdr) {
        lines.getOrNull(idx + 1)?.startsWith("+++ ") == true
    } else {
        idx > 0 && lines[idx - 1].startsWith("--- ")
    }
}

private fun nextAnnotatedHunkState(
    kind: BookDiffLineKind?,
    line: String,
    isFileHeader: Boolean,
    inHunk: Boolean
): Boolean = when {
    kind == BookDiffLineKind.HUNK -> true
    isFileHeader -> false
    kind == BookDiffLineKind.META &&
        (line.trimStart().startsWith("diff --git ") || line.trimStart().startsWith("diff -u ")) -> false
    else -> inHunk
}

private fun AnnotatedString.Builder.appendDiffAnnotatedLine(
    line: String,
    kind: BookDiffLineKind?,
    isFileHeader: Boolean,
    palette: BookReaderPalette
) {
    when (kind) {
        BookDiffLineKind.ADD -> {
            val markerEnd = diffSignMarkerEnd(line, "+++", isFileHeader)
            appendColoredPrefix(line, markerEnd, palette.diffAddInk, palette.ink)
        }
        BookDiffLineKind.REMOVE -> {
            val markerEnd = diffSignMarkerEnd(line, "---", isFileHeader)
            appendColoredPrefix(line, markerEnd, palette.diffRemoveInk, palette.ink)
        }
        BookDiffLineKind.HUNK -> {
            val closeAt = line.indexOf(" @@", startIndex = 3)
            val markerEnd = if (closeAt >= 0) closeAt + 3 else line.length
            appendColoredPrefix(line, markerEnd, palette.diffHunkInk, palette.ink)
        }
        BookDiffLineKind.META -> {
            pushStyle(SpanStyle(color = palette.mutedInk, fontWeight = FontWeight.SemiBold))
            append(line)
            pop()
        }
        null -> append(line)
    }
}

private fun diffSignMarkerEnd(line: String, triplePrefix: String, isFileHeader: Boolean): Int {
    val len = if (isFileHeader && line.trimStart().startsWith("$triplePrefix ")) {
        line.indexOf(triplePrefix) + 3
    } else {
        1
    }
    return len.coerceAtMost(line.length)
}

private fun AnnotatedString.Builder.appendColoredPrefix(
    line: String,
    markerEnd: Int,
    accentColor: Color,
    bodyInk: Color
) {
    pushStyle(SpanStyle(color = accentColor, fontWeight = FontWeight.Bold))
    append(line.substring(0, markerEnd))
    pop()
    if (markerEnd < line.length) {
        pushStyle(SpanStyle(color = bodyInk))
        append(line.substring(markerEnd))
        pop()
    }
}

private fun resolveDiffLineKindAt(
    charOffset: Int,
    diffLineKinds: List<Pair<IntRange, BookDiffLineKind>>
): BookDiffLineKind? = diffLineKinds.firstOrNull { (range, _) -> charOffset in range.first..range.last }?.second

private fun resolveProseBlockSpans(block: BookBlock): List<BookTextSpan> = when (block) {
    is BookBlock.Paragraph -> block.spans
    is BookBlock.BulletItem -> block.spans
    is BookBlock.Quote -> block.spans
    else -> emptyList()
}

private fun resolveProseBottomGapDp(block: BookBlock, fontSizeSp: Float): Dp = when {
    block.isToolProcessBlock() -> 0.35f.emDp(fontSizeSp)
    block is BookBlock.BulletItem -> 0.35f.emDp(fontSizeSp)
    block is BookBlock.Quote -> 0.65f.emDp(fontSizeSp)
    else -> 0.75f.emDp(fontSizeSp)
}

internal fun resolveBookSpanStyle(
    span: BookTextSpan,
    palette: BookReaderPalette,
    config: BookSpanRenderConfig
): SpanStyle {
    val effectiveFontStyle = if (span.isItalic) FontStyle.Italic else config.fontStyle
    if (span.style == BookTextStyle.CODE) {
        return resolveCodeSpanStyle(palette, config, effectiveFontStyle)
    }
    val resolvedColor = when (span.style) {
        BookTextStyle.MUTED -> if (config.isProcess) palette.processInk else palette.mutedInk
        else -> if (config.isProcess) palette.processInk else config.baseColor
    }
    val weight = when (span.style) {
        BookTextStyle.BOLD -> config.boldWeight
        BookTextStyle.MUTED -> FontWeight.Normal
        else -> config.baseWeight
    }
    return SpanStyle(fontWeight = weight, fontStyle = effectiveFontStyle, color = resolvedColor)
}

private fun resolveCodeSpanStyle(
    palette: BookReaderPalette,
    config: BookSpanRenderConfig,
    effectiveFontStyle: FontStyle
): SpanStyle {
    val isKaleidoNormal = palette.kaleidoAccent && !config.isProcess
    val transparentBg = config.isProcess || (palette.isEink && palette.kaleidoAccent)
    return SpanStyle(
        fontFamily = config.monoFont,
        fontWeight = if (isKaleidoNormal) FontWeight.SemiBold else FontWeight.Medium,
        fontStyle = effectiveFontStyle,
        color = if (config.isProcess) palette.processInk else palette.inlineCodeInk,
        background = if (transparentBg) Color.Transparent else palette.inlineCodeBg
    )
}

internal fun spansToAnnotatedString(
    spans: List<BookTextSpan>,
    palette: BookReaderPalette,
    config: BookSpanRenderConfig
): AnnotatedString = buildAnnotatedString {
    for (span in spans) {
        pushStyle(resolveBookSpanStyle(span, palette, config))
        append(span.text)
        pop()
    }
}

@Composable
internal fun BookEmptyState(hasProcessBlocks: Boolean, palette: BookReaderPalette, onShowProcess: () -> Unit) {
    val strings = LocalAppStrings.current
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = if (hasProcessBlocks) {
                strings.overlays.readerEmptyHiddenProcess
            } else {
                strings.overlays.readerEmptyNoText
            },
            color = palette.mutedInk,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium
        )
        if (hasProcessBlocks) {
            Spacer(modifier = Modifier.height(14.dp))
            Surface(
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onShowProcess),
                shape = RoundedCornerShape(6.dp),
                color = palette.activePillBg
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = strings.overlays.readerShowProcess,
                        color = palette.activePillText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}
