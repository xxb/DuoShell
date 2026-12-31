/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.input.pointer.PointerInputScope
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

class BookHorizontalScrollRegistry {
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

    fun resolveTarget(visibleKeys: List<Int>): ScrollState? = if (visibleKeys.isEmpty() || states.isEmpty()) {
        null
    } else {
        val overflowKeys = states.filterValues { it.maxValue > 0 }.keys
        selectHorizontalScrollTargetKey(
            visibleKeys = visibleKeys,
            overflowKeys = overflowKeys,
            preferredKey = preferredKey
        )?.let { states[it] }
    }
}

internal class BookReaderNavigator(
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

internal fun computeTailOverflowPx(listState: LazyListState): Float {
    val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull() ?: return 0f
    return ((lastVisible.offset + lastVisible.size) - listState.layoutInfo.viewportEndOffset)
        .coerceAtLeast(0)
        .toFloat()
}

@Composable
internal fun rememberReaderNavigator(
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

suspend fun PointerInputScope.handleBookReaderHorizontalTurnSwipe(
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
        var tracking = true

        while (tracking) {
            val ev = awaitPointerEvent()
            if (isSelectionActiveProvider()) {
                selectionSeen = true
            }
            if (ev.changes.any { it.isConsumed } || ev.changes.size > 1) {
                childConsumed = true
            }
            val cur = ev.changes.firstOrNull { it.id == down.id }
            if (cur == null) {
                tracking = false
            } else {
                lastX = cur.position.x
                maxAbsDy = maxOf(maxAbsDy, abs(cur.position.y - startY))
                if (!cur.pressed) {
                    releasedCleanly = !cur.isConsumed
                    tracking = false
                }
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

internal fun dispatchBookReaderAction(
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
    val target = context.selectedTurnIndex + delta
    val canStep = context.isPerTurnMode && target in 0 until context.turnCount
    if (canStep) {
        context.onSelectTurn(target)
    }
    return canStep
}
