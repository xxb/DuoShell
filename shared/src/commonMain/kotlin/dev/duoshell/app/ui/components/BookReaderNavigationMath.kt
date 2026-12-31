/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.ui.input.key.Key
import kotlin.math.abs
import kotlin.math.roundToInt

enum class BookReaderKeyAction {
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

fun computeReaderPageStepPx(viewportHeightPx: Int): Float =
    (viewportHeightPx * BOOK_PAGE_STEP_FRACTION).coerceAtLeast(BOOK_MIN_PAGE_STEP_PX)

fun computeReaderVerticalScrollStepPx(viewportHeightPx: Int): Float = (viewportHeightPx * 0.18f).coerceIn(48f, 180f)

fun computeReaderHorizontalScrollStepPx(viewportWidthPx: Int): Float = (viewportWidthPx * 0.25f).coerceIn(64f, 240f)

fun selectHorizontalScrollTargetKey(visibleKeys: List<Int>, overflowKeys: Set<Int>, preferredKey: Int?): Int? {
    if (preferredKey != null && preferredKey in overflowKeys && preferredKey in visibleKeys) {
        return preferredKey
    }
    return visibleKeys.firstOrNull { it in overflowKeys }
}

fun resolveBookReaderKeyAction(key: Key): BookReaderKeyAction? = when (key) {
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
    Key.Escape -> BookReaderKeyAction.DISMISS
    else -> if (isBookReaderPlatformDismissKey(key)) BookReaderKeyAction.DISMISS else null
}

data class BookHorizontalSwipeInput(
    val deltaX: Float,
    val deltaY: Float,
    val minSwipeDistancePx: Float,
    val canSwitchTurns: Boolean,
    val wasScrollingOnDown: Boolean,
    val childConsumed: Boolean,
    val hadActiveSelection: Boolean = false
)

fun resolveBookReaderHorizontalSwipeAction(input: BookHorizontalSwipeInput): BookReaderKeyAction? {
    val blocked = !input.canSwitchTurns || input.wasScrollingOnDown
    val consumed = input.childConsumed || input.hadActiveSelection
    val absDx = abs(input.deltaX)
    val absDy = abs(input.deltaY)
    val tooShort = absDx < input.minSwipeDistancePx || absDx < absDy * BOOK_SWIPE_AXIS_DOMINANCE
    return when {
        blocked || consumed || tooShort -> null
        input.deltaX > 0f -> BookReaderKeyAction.PREV_TURN
        else -> BookReaderKeyAction.NEXT_TURN
    }
}

fun isUserFlingScrolling(isScrollInProgress: Boolean, isProgrammaticScrolling: Boolean): Boolean =
    isScrollInProgress && !isProgrammaticScrolling

fun computeReaderScrollPercent(
    firstVisibleIndex: Int,
    firstVisibleOffsetPx: Int,
    totalItems: Int,
    canScrollForward: Boolean,
    canScrollBackward: Boolean
): Int = when {
    totalItems <= 0 -> 0
    !canScrollForward -> 100
    else -> {
        val safeIndex = firstVisibleIndex.coerceIn(0, totalItems - 1)
        val safeOffset = firstVisibleOffsetPx.coerceAtLeast(0)
        if (!canScrollBackward && safeIndex == 0 && safeOffset == 0) {
            0
        } else {
            val offsetFraction = (safeOffset / BOOK_OFFSET_PERCENT_UNIT_PX).coerceIn(0f, BOOK_MAX_OFFSET_FRACTION)
            (((safeIndex + offsetFraction) / totalItems.toFloat()) * 100f).roundToInt().coerceIn(1, 99)
        }
    }
}

object EinkZeroFlingBehavior : FlingBehavior {
    override suspend fun ScrollScope.performFling(initialVelocity: Float): Float = 0f
}

data class BookScrollProgress(
    val percent: Int,
    val canScrollBackward: Boolean,
    val canScrollForward: Boolean
)

fun canReaderJumpLatest(totalItems: Int, canScrollForward: Boolean): Boolean = totalItems > 0 && canScrollForward
