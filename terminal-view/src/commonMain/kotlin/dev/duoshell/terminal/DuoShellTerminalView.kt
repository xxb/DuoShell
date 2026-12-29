/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.terminal

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot

internal enum class TerminalGestureMode {
    UNDECIDED,
    PENDING_HORIZONTAL_SCROLL,
    VERTICAL_SCROLLING,
    HORIZONTAL_SCROLLING,
    MOUSE_DRAGGING,
    LOCAL_SELECTING,
    PINCH_ZOOMING
}

internal enum class TerminalScrollAxis {
    VERTICAL,
    HORIZONTAL
}

/**
 * Stateful per-gesture horizontal scroll carry tracker:
 * - Discards stale sub-step carry when the finger pauses stationary (`> stalePauseMs` within
 *   `minActiveTravelPx`) so capacitive fingertip roll on liftoff never fires a late duplicate
 *   tab switch after viewing a newly selected `herdr-tui` tab.
 * - Commits intentional mid-gesture direction reversals once opposite travel reaches
 *   `reversalSlopPx` while folding tiny capacitive micro-wiggles back into exact net travel.
 * - Emits a signed step count clamped to `-MAX_HORIZONTAL_STEPS_PER_FRAME..MAX_HORIZONTAL_STEPS_PER_FRAME`
 *   (negative = ScrollRight / swipe left, positive = ScrollLeft / swipe right) per pointer frame.
 */
internal class HorizontalScrollTracker(
    reversalSlopPx: Float,
    minActiveTravelPx: Float,
    private val stalePauseMs: Long = TerminalTouchGeometry.HORIZONTAL_CARRY_STALE_MS
) {
    private val safeReversalSlopPx = reversalSlopPx.coerceAtLeast(1f)
    private val safeMinActiveTravelPx = minActiveTravelPx.coerceAtLeast(1f)

    var carryPx: Float = 0f
        private set
    private var pendingReversalPx: Float = 0f
    private var recentAnchorX: Float = 0f
    private var recentAnchorTimeMs: Long = Long.MIN_VALUE

    fun reset() {
        carryPx = 0f
        pendingReversalPx = 0f
        recentAnchorTimeMs = Long.MIN_VALUE
    }

    fun seedInitial(excessDx: Float, currentX: Float, eventTimeMs: Long, stepPx: Float): Int {
        carryPx = excessDx
        pendingReversalPx = 0f
        recentAnchorX = currentX
        recentAnchorTimeMs = eventTimeMs
        return consumeSteps(stepPx)
    }

    fun onMove(dx: Float, currentX: Float, eventTimeMs: Long, stepPx: Float): Int {
        if (recentAnchorTimeMs == Long.MIN_VALUE || eventTimeMs < recentAnchorTimeMs) {
            recentAnchorX = currentX
            recentAnchorTimeMs = eventTimeMs
        } else if (eventTimeMs - recentAnchorTimeMs > stalePauseMs) {
            // Finger paused within `safeMinActiveTravelPx` for longer than `stalePauseMs`:
            // drop pre-pause sub-step carry so liftoff roll cannot emit a delayed extra step.
            carryPx = 0f
            pendingReversalPx = 0f
            recentAnchorX = currentX
            recentAnchorTimeMs = eventTimeMs
        } else if (abs(currentX - recentAnchorX) >= safeMinActiveTravelPx) {
            recentAnchorX = currentX
            recentAnchorTimeMs = eventTimeMs
        }

        if (dx == 0f) return 0

        if (carryPx == 0f) {
            carryPx = dx
            pendingReversalPx = 0f
        } else if (pendingReversalPx != 0f || (carryPx > 0f && dx < 0f) || (carryPx < 0f && dx > 0f)) {
            pendingReversalPx += dx
            val resumedSameSign =
                (carryPx > 0f && pendingReversalPx >= 0f) || (carryPx < 0f && pendingReversalPx <= 0f)
            if (resumedSameSign) {
                carryPx += pendingReversalPx
                pendingReversalPx = 0f
            } else if (abs(pendingReversalPx) >= safeReversalSlopPx) {
                carryPx = pendingReversalPx
                pendingReversalPx = 0f
            } else {
                return 0
            }
        } else {
            carryPx += dx
        }

        return consumeSteps(stepPx)
    }

    private fun consumeSteps(stepPx: Float): Int {
        val safeStep = stepPx.coerceAtLeast(1f)
        val rawSteps = (carryPx / safeStep).toInt()
        if (rawSteps == 0) return 0
        carryPx -= rawSteps * safeStep
        return rawSteps.coerceIn(
            -TerminalTouchGeometry.MAX_HORIZONTAL_STEPS_PER_FRAME,
            TerminalTouchGeometry.MAX_HORIZONTAL_STEPS_PER_FRAME
        )
    }
}

internal data class TerminalCellGridGeometry(
    val padHorizontalPx: Float,
    val padVerticalPx: Float,
    val cellWidth: Float,
    val cellHeight: Float,
    val cols: Int,
    val rows: Int
)

internal object TerminalTouchGeometry {
    const val LONG_PRESS_DRAG_MS = 320L
    const val HORIZONTAL_CARRY_STALE_MS = 110L
    const val HORIZONTAL_ACTIVE_TRAVEL_DP = 3f
    const val HORIZONTAL_REVERSAL_SLOP_RATIO = 0.5f
    const val REMOTE_WHEEL_CELL_MULTIPLIER = 2.5f
    const val HORIZONTAL_AXIS_BIAS = 2.0f
    const val HORIZONTAL_COMMIT_SLOP_MULTIPLIER = 2.0f
    const val HORIZONTAL_COMMIT_MIN_DP = 18f
    const val HORIZONTAL_WHEEL_CELL_MULTIPLIER = 2.2f
    const val HORIZONTAL_WHEEL_MIN_DP = 15f
    const val HORIZONTAL_WHEEL_MAX_DP = 24f
    const val MAX_HORIZONTAL_STEPS_PER_FRAME = 4
    private const val CELL_HYSTERESIS_COL_RATIO = 0.18f
    internal const val CELL_HYSTERESIS_ROW_RATIO = 0.20f

    fun pixelToCell1Based(
        x: Float,
        y: Float,
        padHorizontalPx: Float,
        padVerticalPx: Float,
        cellWidth: Float,
        cellHeight: Float,
        cols: Int,
        rows: Int
    ): Pair<Int, Int> {
        val safeCols = cols.coerceAtLeast(1)
        val safeRows = rows.coerceAtLeast(1)
        val safeW = cellWidth.coerceAtLeast(1f)
        val safeH = cellHeight.coerceAtLeast(1f)
        val col1 = (floor((x - padHorizontalPx) / safeW).toInt() + 1).coerceIn(1, safeCols)
        val row1 = (floor((y - padVerticalPx) / safeH).toInt() + 1).coerceIn(1, safeRows)
        return col1 to row1
    }

    /**
     * Resolves 1-based `(col, row)` with axial deadband hysteresis around [prevCell] bounds so minor
     * fingertip tremor on a character seam cannot flip selection back and forth between cells.
     */
    fun resolveHysteresisCell1Based(
        x: Float,
        y: Float,
        prevCell: Pair<Int, Int>,
        grid: TerminalCellGridGeometry
    ): Pair<Int, Int> {
        val safeCols = grid.cols.coerceAtLeast(1)
        val safeRows = grid.rows.coerceAtLeast(1)
        val safeW = grid.cellWidth.coerceAtLeast(1f)
        val safeH = grid.cellHeight.coerceAtLeast(1f)
        val prevCol = prevCell.first.coerceIn(1, safeCols)
        val prevRow = prevCell.second.coerceIn(1, safeRows)

        val prevColLeft = grid.padHorizontalPx + (prevCol - 1) * safeW
        val colDeadband = safeW * CELL_HYSTERESIS_COL_RATIO
        val nextCol = if (x in (prevColLeft - colDeadband)..(prevColLeft + safeW + colDeadband)) {
            prevCol
        } else {
            (floor((x - grid.padHorizontalPx) / safeW).toInt() + 1).coerceIn(1, safeCols)
        }

        val prevRowTop = grid.padVerticalPx + (prevRow - 1) * safeH
        val rowDeadband = safeH * CELL_HYSTERESIS_ROW_RATIO
        val nextRow = if (y in (prevRowTop - rowDeadband)..(prevRowTop + safeH + rowDeadband)) {
            prevRow
        } else {
            (floor((y - grid.padVerticalPx) / safeH).toInt() + 1).coerceIn(1, safeRows)
        }
        return nextCol to nextRow
    }

    /**
     * Guards vertical & horizontal scroll swipes from hitting row 1 top tab/status bars in TUIs
     * such as `herdr-tui` or `tmux` (`status-position top`).
     */
    fun safeScrollRow1Based(row1Based: Int, totalRows: Int): Int {
        val safeRows = totalRows.coerceAtLeast(1)
        val minScrollRow = minOf(2, safeRows)
        return row1Based.coerceIn(minScrollRow, safeRows)
    }

    /**
     * Disambiguates initial finger travel past touchSlop into explicit vertical vs horizontal
     * scroll locks using a standard 2:1 slope ratio (`abs(dx) > abs(dy) * 2.0f`, `< 26.6°` from
     * horizontal), matching Android ViewPager2 / iOS directional scroll lock.
     */
    fun classifyScrollAxis(totalDx: Float, totalDy: Float): TerminalScrollAxis {
        return if (abs(totalDx) > abs(totalDy) * HORIZONTAL_AXIS_BIAS) {
            TerminalScrollAxis.HORIZONTAL
        } else {
            TerminalScrollAxis.VERTICAL
        }
    }

    /**
     * Minimum horizontal travel required before committing `HORIZONTAL_SCROLLING`
     * (`max(2 * touchSlopPx, 18dp)`), absorbing brief lateral thumb-pad roll on initial touchdown.
     */
    fun horizontalCommitSlopPx(touchSlopPx: Float, density: Float): Float {
        val safeDensity = density.coerceAtLeast(0.5f)
        val minCommitPx = HORIZONTAL_COMMIT_MIN_DP * safeDensity
        return (touchSlopPx.coerceAtLeast(0f) * HORIZONTAL_COMMIT_SLOP_MULTIPLIER).coerceAtLeast(minCommitPx)
    }

    /**
     * Two-stage scroll axis lock: vertical swipes lock immediately at `touchSlopPx`, whereas
     * shallow lateral movement stages in `PENDING_HORIZONTAL_SCROLL` until reaching
     * `horizCommitSlopPx` so vertical acceleration can still reclaim the gesture seamlessly.
     */
    fun resolveScrollLockTransition(
        totalDx: Float,
        totalDy: Float,
        touchSlopPx: Float,
        horizCommitSlopPx: Float
    ): TerminalGestureMode {
        if (hypot(totalDx, totalDy) <= touchSlopPx.coerceAtLeast(0f)) {
            return TerminalGestureMode.UNDECIDED
        }
        if (classifyScrollAxis(totalDx, totalDy) == TerminalScrollAxis.VERTICAL) {
            return TerminalGestureMode.VERTICAL_SCROLLING
        }
        return if (abs(totalDx) >= horizCommitSlopPx.coerceAtLeast(touchSlopPx)) {
            TerminalGestureMode.HORIZONTAL_SCROLLING
        } else {
            TerminalGestureMode.PENDING_HORIZONTAL_SCROLL
        }
    }

    /**
     * Evaluates the next lock state while already in `PENDING_HORIZONTAL_SCROLL` so a lateral
     * reversal passing near the origin (`abs(totalDy) <= touchSlopPx`) stays pending instead of
     * prematurely locking into `VERTICAL_SCROLLING`.
     */
    fun resolvePendingHorizontalTransition(
        totalDx: Float,
        totalDy: Float,
        touchSlopPx: Float,
        horizCommitSlopPx: Float
    ): TerminalGestureMode {
        if (shouldEscapeHorizontalToVertical(
                scrollStepDispatched = false,
                totalDx = totalDx,
                totalDy = totalDy,
                touchSlopPx = touchSlopPx
            )
        ) {
            return TerminalGestureMode.VERTICAL_SCROLLING
        }
        val commitPx = horizCommitSlopPx.coerceAtLeast(touchSlopPx)
        return if (classifyScrollAxis(totalDx, totalDy) == TerminalScrollAxis.HORIZONTAL && abs(totalDx) >= commitPx) {
            TerminalGestureMode.HORIZONTAL_SCROLLING
        } else {
            TerminalGestureMode.PENDING_HORIZONTAL_SCROLL
        }
    }

    /**
     * Allows escaping from `HORIZONTAL_SCROLLING` to `VERTICAL_SCROLLING` only when no horizontal
     * wheel packet has been dispatched yet, vertical travel exceeds `touchSlopPx`, and total travel
     * leaves the horizontal cone.
     */
    fun shouldEscapeHorizontalToVertical(
        scrollStepDispatched: Boolean,
        totalDx: Float,
        totalDy: Float,
        touchSlopPx: Float
    ): Boolean {
        if (scrollStepDispatched || abs(totalDy) <= touchSlopPx.coerceAtLeast(0f)) {
            return false
        }
        return classifyScrollAxis(totalDx, totalDy) == TerminalScrollAxis.VERTICAL
    }

    /**
     * Projects `touchSlopPx` onto the gesture vector `(primaryDeltaPx, crossDeltaPx)` and returns
     * the post-slop displacement along the primary axis so angled (~20°–39°) horizontal or vertical
     * flicks crossing the Euclidean slop circle never lose their initial excess to a full 1D subtraction.
     */
    fun axialPostSlopExcessPx(primaryDeltaPx: Float, crossDeltaPx: Float, touchSlopPx: Float): Float {
        val safeSlop = touchSlopPx.coerceAtLeast(0f)
        if (safeSlop == 0f || primaryDeltaPx == 0f) return primaryDeltaPx
        val distance = hypot(primaryDeltaPx, crossDeltaPx)
        if (distance <= safeSlop) return 0f
        val projectedSlop = safeSlop * (abs(primaryDeltaPx) / distance)
        return if (primaryDeltaPx > 0f) {
            (primaryDeltaPx - projectedSlop).coerceAtLeast(0f)
        } else {
            (primaryDeltaPx + projectedSlop).coerceAtMost(0f)
        }
    }

    /**
     * Preserves finger displacement beyond `touchSlopPx` on a 1D axis.
     */
    fun postSlopExcessPx(deltaPx: Float, touchSlopPx: Float): Float =
        axialPostSlopExcessPx(primaryDeltaPx = deltaPx, crossDeltaPx = 0f, touchSlopPx = touchSlopPx)

    /**
     * Promotes staggered two-finger pinch gestures to `PINCH_ZOOMING` even if the first finger
     * crossed `touchSlopPx` a frame early, provided no scroll/wheel step has been dispatched yet.
     */
    fun resolveMultiTouchMode(currentMode: TerminalGestureMode, scrollStepDispatched: Boolean): TerminalGestureMode {
        return when (currentMode) {
            TerminalGestureMode.UNDECIDED,
            TerminalGestureMode.PENDING_HORIZONTAL_SCROLL -> TerminalGestureMode.PINCH_ZOOMING
            TerminalGestureMode.VERTICAL_SCROLLING,
            TerminalGestureMode.HORIZONTAL_SCROLLING -> {
                if (!scrollStepDispatched) TerminalGestureMode.PINCH_ZOOMING else currentMode
            }
            TerminalGestureMode.MOUSE_DRAGGING,
            TerminalGestureMode.LOCAL_SELECTING,
            TerminalGestureMode.PINCH_ZOOMING -> currentMode
        }
    }

    /**
     * Damps remote SGR wheel packets (`2.5 * cellHeight`) because TUIs (`herdr-tui`, `tmux`, `vim`)
     * advance 3 lines per wheel packet, yielding natural ~1:1 physical finger tracking.
     */
    fun wheelStepDistancePx(cellHeight: Float, remoteMouseWheelActive: Boolean): Float {
        return if (remoteMouseWheelActive) {
            (cellHeight * REMOTE_WHEEL_CELL_MULTIPLIER).coerceAtLeast(34f)
        } else {
            cellHeight.coerceAtLeast(14f)
        }
    }

    /**
     * Standard cell-scaled horizontal SGR wheel step distance (`2.2 * cellWidth`, clamped to
     * `15dp..24dp`), matching vertical wheel granularity for smooth horizontal panning in TUIs
     * (`neovim`, `vim`, `htop`, `lazygit`) and natural multi-step swipe tab switches (`herdr-tui`).
     */
    fun horizontalWheelStepDistancePx(cellWidth: Float, density: Float): Float {
        val safeDensity = density.coerceAtLeast(0.5f)
        val minPx = HORIZONTAL_WHEEL_MIN_DP * safeDensity
        val maxPx = HORIZONTAL_WHEEL_MAX_DP * safeDensity
        return (cellWidth.coerceAtLeast(1f) * HORIZONTAL_WHEEL_CELL_MULTIPLIER).coerceIn(minPx, maxPx)
    }

    /**
     * Only enter long-press mouse-drag mode when a remote byte sink is bound, button-motion
     * mouse drag tracking (`?1002h` / `?1003h`) is enabled, and the initial press packet can be
     * encoded; otherwise keep the gesture eligible for local selection or normal scrollback.
     */
    fun canEnterLongPressMouseDrag(
        hasRemoteSink: Boolean,
        mouseDragTrackingMode: Boolean,
        pressSeq: ByteArray?
    ): Boolean = hasRemoteSink && mouseDragTrackingMode && pressSeq != null

    fun canEnterLongPressLocalSelection(hasLocalSelectionSupport: Boolean): Boolean = hasLocalSelectionSupport

    /**
     * Returns whether pointer release completes an uncancelled single-finger quick tap (as opposed
     * to a vertical/horizontal scroll, pinch zoom, or long-press drag/selection).
     */
    fun isQuickTapRelease(mode: TerminalGestureMode, gestureCancelled: Boolean): Boolean =
        mode == TerminalGestureMode.UNDECIDED && !gestureCancelled

    /**
     * Resolves clamped `[leftPx, rightPx]` bounds for the inline IME composition preview at `(cursorCol, cursorRow)`,
     * shifting left when near the right terminal margin so long phrases never clip outside the viewport.
     */
    fun resolveInlinePreEditHorizontalBounds(
        cursorLeftPx: Float,
        desiredWidthPx: Float,
        viewportWidthPx: Float,
        padHorizontalPx: Float
    ): Pair<Float, Float> {
        val minLeft = padHorizontalPx.coerceAtLeast(0f)
        val maxRight = (viewportWidthPx - minLeft).coerceAtLeast(minLeft + 8f)
        val maxAvailableW = (maxRight - minLeft).coerceAtLeast(8f)
        val clampedW = desiredWidthPx.coerceIn(8f, maxAvailableW)
        val maxLeft = (maxRight - clampedW).coerceAtLeast(minLeft)
        val left = cursorLeftPx.coerceIn(minLeft, maxLeft)
        return left to (left + clampedW)
    }
}

data class InlineImePreEdit(
    val primaryText: String,
    val formattedPinyin: String
)

data class TerminalCursorAnchor(
    val cursorLeftPx: Float,
    val cursorTopPx: Float,
    val cursorBottomPx: Float,
    val viewportWidthPx: Int,
    val viewportHeightPx: Int,
    val cursorCol: Int,
    val cursorRow: Int,
    val cols: Int,
    val rows: Int,
    val cursorVisible: Boolean,
    val scrolledUp: Boolean
)

internal data class TerminalCursorVisualGeometry(
    val cursorRow: Int,
    val topPx: Float,
    val heightPx: Float
)

internal fun resolveCursorVisualGeometry(
    layout: TerminalVisualRowLayout,
    cursorRow: Int
): TerminalCursorVisualGeometry = TerminalCursorVisualGeometry(
    cursorRow = cursorRow,
    topPx = layout.rowTopY(cursorRow),
    heightPx = layout.rowHeight(cursorRow)
)

internal data class InlineImePreEditVerticalMetrics(
    val topPx: Float,
    val bottomPx: Float,
    val rowHeightPx: Float,
    val heightScale: Float
)

internal fun resolveInlineImePreEditVerticalMetrics(
    cursorRow: Int,
    metrics: TerminalGridMetrics,
    visualLayout: TerminalVisualRowLayout?
): InlineImePreEditVerticalMetrics {
    val safeCellH = metrics.cellHeight.coerceAtLeast(1f)
    val topPx = visualLayout?.rowTopY(cursorRow) ?: (metrics.originY + cursorRow * safeCellH)
    val rowHeightPx = visualLayout?.rowHeight(cursorRow) ?: safeCellH
    val heightScale = (rowHeightPx / safeCellH).coerceIn(MIN_COMPACT_ROW_HEIGHT_SCALE, 1f)
    return InlineImePreEditVerticalMetrics(
        topPx = topPx,
        bottomPx = topPx + rowHeightPx,
        rowHeightPx = rowHeightPx,
        heightScale = heightScale
    )
}

private class TerminalVisualRowLayoutRef {
    var current: TerminalVisualRowLayout? = null
    var lastCursorGeometry: TerminalCursorVisualGeometry? = null

    fun record(
        layout: TerminalVisualRowLayout,
        cursorRow: Int,
        geometryState: MutableState<TerminalCursorVisualGeometry?>
    ) {
        current = layout
        val geom = resolveCursorVisualGeometry(layout, cursorRow)
        if (lastCursorGeometry != geom) {
            lastCursorGeometry = geom
            geometryState.value = geom
        }
    }
}

private data class TerminalAnchorLayout(
    val viewportWidthPx: Int,
    val viewportHeightPx: Int,
    val cellWidth: Float,
    val cellHeight: Float,
    val padHorizontalPx: Float,
    val padVerticalPx: Float
)

private class TerminalRenderResources(
    val backend: ScopedTerminalCanvasBackend,
    val magnifierScratch: TerminalMagnifierScratch
)

private class TerminalLayoutAccessors(
    val densityProvider: () -> Float,
    val fontSizeSpProvider: () -> Float,
    val cellWidthProvider: () -> Float,
    val cellHeightProvider: () -> Float,
    val padHorizontalProvider: () -> Float,
    val padVerticalProvider: () -> Float
)

private class TerminalTouchCallbacks(
    val onFontSizeChangeProvider: () -> ((Float) -> Unit)?,
    val onRemoteBytesProvider: () -> ((ByteArray) -> Unit)?,
    val onTapProvider: () -> (() -> Unit)?,
    val onLocalSelectionCopyProvider: () -> ((String) -> Unit)?,
    val onMagnifierTargetChanged: (TerminalMagnifierTarget?) -> Unit,
    val onStandaloneSelectionChanged: (TerminalLocalSelection?) -> Unit
)

private class TerminalTouchStateProviders(
    val pointerControllerProvider: () -> TerminalPointerController?,
    val isMonochromeProvider: () -> Boolean,
    val visualRowLayoutRefProvider: () -> TerminalVisualRowLayoutRef
)

private class TerminalTouchRuntimeEnv(
    val emulator: TerminalEmulator,
    val hostBridge: TerminalHostViewBridge,
    val layout: TerminalLayoutAccessors,
    val callbacks: TerminalTouchCallbacks,
    val stateProviders: TerminalTouchStateProviders
)

private class TerminalGestureHooks(
    val remoteSink: ((ByteArray) -> Unit)?,
    val localCopyCallback: ((String) -> Unit)?,
    val pointerController: TerminalPointerController?
)

private data class TerminalDownTouch(
    val cell: Pair<Int, Int>,
    val localRow0: Int
)

private class TerminalGestureState(
    firstDown: PointerInputChange,
    val touchSlopPx: Float,
    val density: Float,
    val downTimeMs: Long,
    downTouch: TerminalDownTouch,
    val hooks: TerminalGestureHooks
) {
    val downCell: Pair<Int, Int> = downTouch.cell
    val downLocalRow0: Int = downTouch.localRow0
    val downPos: Offset = firstDown.position
    var mode = TerminalGestureMode.UNDECIDED
    var gestureOriginPos = downPos
    var activePointerId: PointerId = firstDown.id
    var prevX = downPos.x
    var prevY = downPos.y
    var vertCarryPx = 0f
    val horizTracker = HorizontalScrollTracker(
        reversalSlopPx = touchSlopPx * TerminalTouchGeometry.HORIZONTAL_REVERSAL_SLOP_RATIO,
        minActiveTravelPx = TerminalTouchGeometry.HORIZONTAL_ACTIVE_TRAVEL_DP * density.coerceAtLeast(0.5f)
    )
    var scrollStepDispatched = false
    var lastDragCell = downCell
    var lastMagnifierPos = downPos
    var longPressAttempted = false
    var mousePressSent = false
    var mouseReleaseSent = false
    var localSelectionFinished = false
    var standaloneSelection: TerminalLocalSelection? = null
    var gestureCancelled = false
}

internal fun shouldComputeTerminalCursorAnchor(
    isLifecycleStarted: Boolean,
    viewportWidthPx: Int,
    viewportHeightPx: Int
): Boolean = isLifecycleStarted &&
    viewportWidthPx > 0 &&
    viewportHeightPx > 0

@Suppress("LongParameterList")
@Composable
private fun TerminalCursorAnchorEffect(
    emulator: TerminalEmulator,
    renderTick: Long,
    isLifecycleStarted: Boolean,
    layout: TerminalAnchorLayout,
    visualLayoutRef: TerminalVisualRowLayoutRef?,
    cursorVisualGeometryState: State<TerminalCursorVisualGeometry?>,
    onCursorAnchorChanged: ((TerminalCursorAnchor) -> Unit)?
) {
    val currentOnCursorAnchorChanged by rememberUpdatedState(onCursorAnchorChanged)
    val cursorVisualGeometry = cursorVisualGeometryState.value
    var lastPublishedAnchor by remember(emulator) { mutableStateOf<TerminalCursorAnchor?>(null) }
    val shouldCompute = shouldComputeTerminalCursorAnchor(
        isLifecycleStarted = isLifecycleStarted,
        viewportWidthPx = layout.viewportWidthPx,
        viewportHeightPx = layout.viewportHeightPx
    )

    LaunchedEffect(emulator, renderTick, shouldCompute, layout, cursorVisualGeometry) {
        if (!shouldCompute) return@LaunchedEffect
        val anchor = emulator.withLock {
            val visualLayout = visualLayoutRef?.current
            val matchedGeom = cursorVisualGeometry?.takeIf { it.cursorRow == cursorRow }
            val topPx = matchedGeom?.topPx
                ?: visualLayout?.rowTopY(cursorRow)
                ?: (layout.padVerticalPx + cursorRow * layout.cellHeight)
            val rowH = matchedGeom?.heightPx
                ?: visualLayout?.rowHeight(cursorRow)
                ?: layout.cellHeight
            TerminalCursorAnchor(
                cursorLeftPx = layout.padHorizontalPx + cursorCol * layout.cellWidth,
                cursorTopPx = topPx,
                cursorBottomPx = topPx + rowH,
                viewportWidthPx = layout.viewportWidthPx,
                viewportHeightPx = layout.viewportHeightPx,
                cursorCol = cursorCol,
                cursorRow = cursorRow,
                cols = cols,
                rows = rows,
                cursorVisible = cursorVisible,
                scrolledUp = scrollOffset > 0
            )
        }
        if (anchor != lastPublishedAnchor) {
            lastPublishedAnchor = anchor
            currentOnCursorAnchorChanged?.invoke(anchor)
        }
    }
}

/**
 * Pure Compose + Native Paint high-throughput terminal viewport.
 * - Never requests system SoftInput / IME focus (100% vertical height preserved at all times).
 * - Automatically computes `cols` & `rows` on every layout width/height or font-size change
 *   and invokes `onTerminalResize(cols, rows, widthPx, heightPx)` to dispatch PTY `SIGWINCH`.
 */
@Suppress("LongParameterList")
@Composable
fun DuoShellTerminalView(
    emulator: TerminalEmulator,
    fontSizeSp: Float,
    typeface: PlatformTypeface? = defaultMonospaceTypeface(),
    inlinePreEdit: InlineImePreEdit? = null,
    onCursorAnchorChanged: ((TerminalCursorAnchor) -> Unit)? = null,
    onFontSizeChange: ((Float) -> Unit)? = null,
    onTerminalResize: (cols: Int, rows: Int, widthPx: Int, heightPx: Int) -> Unit,
    onRemoteBytes: ((ByteArray) -> Unit)? = null,
    onTap: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    pointerController: TerminalPointerController? = null,
    onLocalSelectionCopy: ((String) -> Unit)? = null,
    processRowFontScale: Float = DEFAULT_PROCESS_ROW_FONT_SCALE,
    isAgentSessionHint: Boolean? = null
) {
    val isLifecycleStarted = rememberTerminalLifecycleStarted()
    val palette = LocalTerminalPalette.current
    val renderTick by emulator.renderVersion.collectTerminalState()
    val einkRefreshTick by emulator.einkRefreshVersion.collectTerminalState()
    val density = LocalDensity.current
    val hostBridge = rememberTerminalHostViewBridge()

    var viewportWidthPx by remember { mutableIntStateOf(0) }
    var viewportHeightPx by remember { mutableIntStateOf(0) }
    val magnifierState = remember(emulator) { mutableStateOf<TerminalMagnifierTarget?>(null) }
    val standaloneSelectionState = remember(emulator) { mutableStateOf<TerminalLocalSelection?>(null) }
    val magnifierFlipState = remember(emulator) { booleanArrayOf(false) }

    val baseTypeface = typeface ?: defaultMonospaceTypeface()
    val renderRes = rememberRenderResources(baseTypeface)
    val textSizePx = with(density) { fontSizeSp.coerceIn(9f, 26f) * fontScale * this.density }
    val padHorizontalPx = with(density) { 6f * this.density }
    val padVerticalPx = with(density) { 4f * this.density }
    val gridMetrics = remember(renderRes.backend, textSizePx, padHorizontalPx, padVerticalPx) {
        measureInteractiveGridMetrics(renderRes.backend, textSizePx, padHorizontalPx, padVerticalPx)
    }

    val anchorLayout = TerminalAnchorLayout(
        viewportWidthPx = viewportWidthPx,
        viewportHeightPx = viewportHeightPx,
        cellWidth = gridMetrics.cellWidth,
        cellHeight = gridMetrics.cellHeight,
        padHorizontalPx = padHorizontalPx,
        padVerticalPx = padVerticalPx
    )
    syncTerminalViewportResize(emulator, anchorLayout, onTerminalResize)

    BindTerminalEffects(
        emulator = emulator,
        renderTick = renderTick,
        einkRefreshTick = einkRefreshTick,
        isMonochrome = palette.isMonochrome,
        hostBridge = hostBridge,
        gridMetrics = gridMetrics,
        pointerController = pointerController
    )

    val visualRowLayoutRef = remember(emulator) { TerminalVisualRowLayoutRef() }
    val cursorVisualGeometryState = remember(emulator) { mutableStateOf<TerminalCursorVisualGeometry?>(null) }
    val touchEnv = rememberTerminalTouchEnv(
        emulator = emulator,
        hostBridge = hostBridge,
        density = density.density,
        fontSizeSp = fontSizeSp,
        cellWidth = gridMetrics.cellWidth,
        cellHeight = gridMetrics.cellHeight,
        padHorizontalPx = padHorizontalPx,
        padVerticalPx = padVerticalPx,
        visualRowLayoutRef = visualRowLayoutRef,
        onFontSizeChange = onFontSizeChange,
        onRemoteBytes = onRemoteBytes,
        onTap = onTap,
        onLocalSelectionCopy = onLocalSelectionCopy,
        pointerController = pointerController,
        isMonochrome = palette.isMonochrome,
        onMagnifierTargetChanged = { target ->
            if (target == null) {
                magnifierFlipState[0] = false
            }
            magnifierState.value = target
        },
        onStandaloneSelectionChanged = { standaloneSelectionState.value = it }
    )

    TerminalCursorAnchorEffect(
        emulator = emulator,
        renderTick = renderTick,
        isLifecycleStarted = isLifecycleStarted,
        layout = anchorLayout,
        visualLayoutRef = visualRowLayoutRef,
        cursorVisualGeometryState = cursorVisualGeometryState,
        onCursorAnchorChanged = onCursorAnchorChanged
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(palette.defaultBg))
            .onSizeChanged { size ->
                if (size.width != viewportWidthPx || size.height != viewportHeightPx) {
                    viewportWidthPx = size.width
                    viewportHeightPx = size.height
                }
            }
            .pointerInput(emulator) {
                runTerminalTouchGestures(touchEnv)
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (renderTick < 0L) return@Canvas
            drawTerminalViewportCanvas(
                emulator = emulator,
                palette = palette,
                gridMetrics = gridMetrics,
                renderRes = renderRes,
                inlinePreEdit = inlinePreEdit,
                localSelection = pointerController?.localSelection ?: standaloneSelectionState.value,
                pointerController = pointerController,
                magnifierTarget = magnifierState.value,
                magnifierFlipState = magnifierFlipState,
                density = density.density,
                processRowFontScale = processRowFontScale,
                isAgentSessionHint = isAgentSessionHint,
                onVisualLayoutComputed = { layout, cursorRow ->
                    visualRowLayoutRef.record(layout, cursorRow, cursorVisualGeometryState)
                }
            )
        }
    }
}

private fun syncTerminalViewportResize(
    emulator: TerminalEmulator,
    layout: TerminalAnchorLayout,
    onTerminalResize: (cols: Int, rows: Int, widthPx: Int, heightPx: Int) -> Unit
) {
    if (layout.viewportWidthPx <= 0 || layout.viewportHeightPx <= 0) return
    val usableW = (layout.viewportWidthPx - layout.padHorizontalPx * 2f).coerceAtLeast(layout.cellWidth * 10f)
    val usableH = (layout.viewportHeightPx - layout.padVerticalPx * 2f).coerceAtLeast(layout.cellHeight * 4f)
    val computedCols = floor(usableW / layout.cellWidth).toInt().coerceAtLeast(10)
    val computedRows = floor(usableH / layout.cellHeight).toInt().coerceAtLeast(4)
    if (emulator.resize(computedCols, computedRows)) {
        onTerminalResize(computedCols, computedRows, layout.viewportWidthPx, layout.viewportHeightPx)
    }
}

@Suppress("LongParameterList")
@Composable
private fun BindTerminalEffects(
    emulator: TerminalEmulator,
    renderTick: Long,
    einkRefreshTick: Long,
    isMonochrome: Boolean,
    hostBridge: TerminalHostViewBridge,
    gridMetrics: TerminalGridMetrics,
    pointerController: TerminalPointerController?
) {
    LaunchedEffect(einkRefreshTick, isMonochrome) {
        if (einkRefreshTick > 0L && isMonochrome) {
            hostBridge.requestDisplayRefresh()
        }
    }
    LaunchedEffect(
        emulator,
        renderTick,
        gridMetrics.cellWidth,
        gridMetrics.cellHeight,
        pointerController
    ) {
        pointerController?.syncAltScreenMode(emulator.isUsingAltBuffer)
        pointerController?.updateViewportMetrics(
            cols = emulator.cols,
            rows = emulator.rows,
            cellWidth = gridMetrics.cellWidth,
            cellHeight = gridMetrics.cellHeight,
            scrollOffset = emulator.scrollOffset
        )
    }
}

@Composable
private fun rememberRenderResources(baseTypeface: PlatformTypeface): TerminalRenderResources {
    val backend = rememberScopedTerminalCanvasBackend(baseTypeface)
    val magnifierScratch = remember { TerminalMagnifierScratch() }
    return remember(backend) {
        TerminalRenderResources(backend = backend, magnifierScratch = magnifierScratch)
    }
}

@Suppress("LongParameterList")
@Composable
private fun rememberTerminalTouchEnv(
    emulator: TerminalEmulator,
    hostBridge: TerminalHostViewBridge,
    density: Float,
    fontSizeSp: Float,
    cellWidth: Float,
    cellHeight: Float,
    padHorizontalPx: Float,
    padVerticalPx: Float,
    visualRowLayoutRef: TerminalVisualRowLayoutRef,
    onFontSizeChange: ((Float) -> Unit)?,
    onRemoteBytes: ((ByteArray) -> Unit)?,
    onTap: (() -> Unit)?,
    onLocalSelectionCopy: ((String) -> Unit)?,
    pointerController: TerminalPointerController?,
    isMonochrome: Boolean,
    onMagnifierTargetChanged: (TerminalMagnifierTarget?) -> Unit,
    onStandaloneSelectionChanged: (TerminalLocalSelection?) -> Unit
): TerminalTouchRuntimeEnv {
    val currentDensity by rememberUpdatedState(density)
    val currentFontSizeSp by rememberUpdatedState(fontSizeSp)
    val currentCellWidth by rememberUpdatedState(cellWidth)
    val currentCellHeight by rememberUpdatedState(cellHeight)
    val currentPadH by rememberUpdatedState(padHorizontalPx)
    val currentPadV by rememberUpdatedState(padVerticalPx)
    val currentOnFontSizeChange by rememberUpdatedState(onFontSizeChange)
    val currentOnRemoteBytes by rememberUpdatedState(onRemoteBytes)
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnLocalSelectionCopy by rememberUpdatedState(onLocalSelectionCopy)
    val currentPointerController by rememberUpdatedState(pointerController)
    val currentIsMonochrome by rememberUpdatedState(isMonochrome)
    val currentVisualRowLayoutRef by rememberUpdatedState(visualRowLayoutRef)

    return remember(emulator, hostBridge) {
        TerminalTouchRuntimeEnv(
            emulator = emulator,
            hostBridge = hostBridge,
            layout = TerminalLayoutAccessors(
                densityProvider = { currentDensity },
                fontSizeSpProvider = { currentFontSizeSp },
                cellWidthProvider = { currentCellWidth },
                cellHeightProvider = { currentCellHeight },
                padHorizontalProvider = { currentPadH },
                padVerticalProvider = { currentPadV }
            ),
            callbacks = TerminalTouchCallbacks(
                onFontSizeChangeProvider = { currentOnFontSizeChange },
                onRemoteBytesProvider = { currentOnRemoteBytes },
                onTapProvider = { currentOnTap },
                onLocalSelectionCopyProvider = { currentOnLocalSelectionCopy },
                onMagnifierTargetChanged = onMagnifierTargetChanged,
                onStandaloneSelectionChanged = onStandaloneSelectionChanged
            ),
            stateProviders = TerminalTouchStateProviders(
                pointerControllerProvider = { currentPointerController },
                isMonochromeProvider = { currentIsMonochrome },
                visualRowLayoutRefProvider = { currentVisualRowLayoutRef }
            )
        )
    }
}

internal fun measureInteractiveGridMetrics(
    backend: TerminalCanvasBackend,
    textSizePx: Float,
    padHorizontalPx: Float,
    padVerticalPx: Float
): TerminalGridMetrics {
    val fontMetrics = backend.fontMetrics(textSizePx, isMonochrome = false)
    val cellWidth = backend.measureMonospaceAdvance(textSizePx).coerceAtLeast(6f)
    val cellHeight = (fontMetrics.descent - fontMetrics.ascent + fontMetrics.leading + 2f).coerceAtLeast(10f)
    return TerminalGridMetrics(
        textSizePx = textSizePx,
        cellWidth = cellWidth,
        cellHeight = cellHeight,
        baselineOffset = -fontMetrics.ascent,
        originX = padHorizontalPx,
        originY = padVerticalPx
    )
}

private suspend fun PointerInputScope.runTerminalTouchGestures(env: TerminalTouchRuntimeEnv) {
    awaitEachGesture {
        val firstDown = awaitFirstDown(requireUnconsumed = true)
        val ptrCtrl = env.stateProviders.pointerControllerProvider()
        ptrCtrl?.hidePointerIfIdle()

        val downCell = resolveTouchCell1Based(
            x = firstDown.position.x,
            y = firstDown.position.y,
            env = env,
            allowScrollbackRow = false
        )
        val downLocalRow0 = resolveTouchCell1Based(
            x = firstDown.position.x,
            y = firstDown.position.y,
            env = env,
            allowScrollbackRow = true
        ).second - 1
        val state = TerminalGestureState(
            firstDown = firstDown,
            touchSlopPx = viewConfiguration.touchSlop.coerceAtLeast(16f),
            density = env.layout.densityProvider(),
            downTimeMs = TerminalMonotonicClock.nowMs(),
            downTouch = TerminalDownTouch(cell = downCell, localRow0 = downLocalRow0),
            hooks = TerminalGestureHooks(
                remoteSink = env.callbacks.onRemoteBytesProvider(),
                localCopyCallback = env.callbacks.onLocalSelectionCopyProvider(),
                pointerController = ptrCtrl
            )
        )

        try {
            processTerminalGestureLoop(state, env)
            finalizeTerminalGestureRelease(state, env)
        } finally {
            cleanupTerminalGestureState(state, env)
        }
    }
}

private suspend fun AwaitPointerEventScope.processTerminalGestureLoop(
    state: TerminalGestureState,
    env: TerminalTouchRuntimeEnv
) {
    while (true) {
        val event = awaitNextTerminalPointerEvent(state, env)
        if (event == null) {
            tryTriggerLongPressSelectionOrDrag(state, env)
            continue
        }
        val pressed = event.changes.filter { it.pressed }
        if (pressed.isEmpty()) {
            state.gestureCancelled = state.gestureCancelled || event.changes.any { it.isConsumed }
            return
        }
        if (state.mode == TerminalGestureMode.UNDECIDED && event.changes.any { it.isConsumed }) {
            state.gestureCancelled = true
            return
        }
        if (pressed.size >= 2) {
            handleTerminalMultiTouch(state, env, event, pressed)
            continue
        }
        handleTerminalSinglePointer(state, env, pressed)
    }
}

private suspend fun AwaitPointerEventScope.awaitNextTerminalPointerEvent(
    state: TerminalGestureState,
    env: TerminalTouchRuntimeEnv
): PointerEvent? {
    val supportsLongPress = (state.hooks.remoteSink != null && env.emulator.mouseDragTrackingMode) ||
        state.hooks.localCopyCallback != null
    val canArmLongPress = state.mode == TerminalGestureMode.UNDECIDED &&
        !state.longPressAttempted &&
        supportsLongPress
    if (!canArmLongPress) return awaitPointerEvent()
    val remaining = TerminalTouchGeometry.LONG_PRESS_DRAG_MS - (TerminalMonotonicClock.nowMs() - state.downTimeMs)
    return if (remaining <= 0L) null else withTimeoutOrNull(remaining) { awaitPointerEvent() }
}

private fun tryTriggerLongPressSelectionOrDrag(state: TerminalGestureState, env: TerminalTouchRuntimeEnv) {
    state.longPressAttempted = true
    if (state.mode != TerminalGestureMode.UNDECIDED) return

    val dragEnabled = env.emulator.mouseDragTrackingMode
    val remoteSink = state.hooks.remoteSink
    val pressSeq = if (dragEnabled && remoteSink != null) {
        env.emulator.encodeMousePressOrNull(state.downCell.first, state.downCell.second)
    } else {
        null
    }
    if (TerminalTouchGeometry.canEnterLongPressMouseDrag(
            hasRemoteSink = remoteSink != null,
            mouseDragTrackingMode = dragEnabled,
            pressSeq = pressSeq
        )
    ) {
        state.mode = TerminalGestureMode.MOUSE_DRAGGING
        env.hostBridge.performLongPressHaptic()
        remoteSink!!.invoke(pressSeq!!)
        state.mousePressSent = true
        state.lastMagnifierPos = state.downPos
        env.callbacks.onMagnifierTargetChanged(
            buildMagnifierTarget(
                col0 = state.downCell.first - 1,
                row0 = state.downCell.second - 1,
                pos = state.downPos,
                isMonochrome = env.stateProviders.isMonochromeProvider()
            )
        )
        return
    }
    if (TerminalTouchGeometry.canEnterLongPressLocalSelection(state.hooks.localCopyCallback != null)) {
        state.mode = TerminalGestureMode.LOCAL_SELECTING
        env.hostBridge.performLongPressHaptic()
        val col0 = state.downCell.first - 1
        val row0 = state.downLocalRow0
        state.lastDragCell = state.downCell.first to (row0 + 1)
        beginLocalTouchSelection(state, env, col0, row0)
        state.lastMagnifierPos = state.downPos
        env.callbacks.onMagnifierTargetChanged(
            buildMagnifierTarget(
                col0 = col0,
                row0 = row0,
                pos = state.downPos,
                isMonochrome = env.stateProviders.isMonochromeProvider()
            )
        )
    }
}

private fun buildMagnifierTarget(col0: Int, row0: Int, pos: Offset, isMonochrome: Boolean): TerminalMagnifierTarget =
    if (isMonochrome) {
        TerminalMagnifierTarget(focusCol0 = col0, focusRow0 = row0)
    } else {
        TerminalMagnifierTarget(focusCol0 = col0, focusRow0 = row0, focusXPx = pos.x, focusYPx = pos.y)
    }

private fun handleTerminalMultiTouch(
    state: TerminalGestureState,
    env: TerminalTouchRuntimeEnv,
    event: PointerEvent,
    pressed: List<PointerInputChange>
) {
    val onFontSizeChange = env.callbacks.onFontSizeChangeProvider()
    if (onFontSizeChange != null ||
        state.mode == TerminalGestureMode.UNDECIDED ||
        state.mode == TerminalGestureMode.PENDING_HORIZONTAL_SCROLL
    ) {
        state.mode = TerminalTouchGeometry.resolveMultiTouchMode(
            currentMode = state.mode,
            scrollStepDispatched = state.scrollStepDispatched
        )
    }
    val tracked = pressed.firstOrNull { it.id == state.activePointerId } ?: pressed[0]
    state.activePointerId = tracked.id
    state.gestureOriginPos = tracked.position
    state.prevX = tracked.position.x
    state.prevY = tracked.position.y
    state.vertCarryPx = 0f
    state.horizTracker.reset()
    if (state.mode == TerminalGestureMode.PINCH_ZOOMING && onFontSizeChange != null) {
        val zoom = event.calculateZoom()
        if (abs(zoom - 1f) > 0.015f) {
            onFontSizeChange((env.layout.fontSizeSpProvider() * zoom).coerceIn(10f, 24f))
            event.changes.forEach { it.consume() }
        }
    }
}

private fun handleTerminalSinglePointer(
    state: TerminalGestureState,
    env: TerminalTouchRuntimeEnv,
    pressed: List<PointerInputChange>
) {
    val primary = pressed.firstOrNull { it.id == state.activePointerId } ?: pressed[0]
    val curPos = primary.position
    if (primary.id != state.activePointerId) {
        state.activePointerId = primary.id
        state.gestureOriginPos = curPos
        state.prevX = curPos.x
        state.prevY = curPos.y
        state.vertCarryPx = 0f
        state.horizTracker.reset()
    }

    when (state.mode) {
        TerminalGestureMode.UNDECIDED,
        TerminalGestureMode.PENDING_HORIZONTAL_SCROLL -> {
            if (advanceTerminalPreLockMode(state, env, curPos, primary.uptimeMillis)) {
                primary.consume()
            }
        }
        TerminalGestureMode.VERTICAL_SCROLLING -> {
            val dy = curPos.y - state.prevY
            state.prevX = curPos.x
            state.prevY = curPos.y
            state.vertCarryPx += dy
            if (dispatchTerminalVerticalSteps(state, env)) {
                primary.consume()
            }
        }
        TerminalGestureMode.HORIZONTAL_SCROLLING -> {
            handleTerminalHorizontalMove(state, env, curPos, primary.uptimeMillis)
            primary.consume()
        }
        TerminalGestureMode.MOUSE_DRAGGING -> {
            handleTerminalMouseDragMove(state, env, curPos)
            primary.consume()
        }
        TerminalGestureMode.LOCAL_SELECTING -> {
            handleTerminalLocalSelectMove(state, env, curPos)
            primary.consume()
        }
        TerminalGestureMode.PINCH_ZOOMING -> Unit
    }
}

private fun advanceTerminalPreLockMode(
    state: TerminalGestureState,
    env: TerminalTouchRuntimeEnv,
    curPos: Offset,
    eventTimeMs: Long
): Boolean {
    val totalDx = curPos.x - state.gestureOriginPos.x
    val totalDy = curPos.y - state.gestureOriginPos.y
    val horizCommitPx = TerminalTouchGeometry.horizontalCommitSlopPx(state.touchSlopPx, state.density)
    val nextMode = if (state.mode == TerminalGestureMode.PENDING_HORIZONTAL_SCROLL) {
        TerminalTouchGeometry.resolvePendingHorizontalTransition(
            totalDx = totalDx,
            totalDy = totalDy,
            touchSlopPx = state.touchSlopPx,
            horizCommitSlopPx = horizCommitPx
        )
    } else {
        TerminalTouchGeometry.resolveScrollLockTransition(
            totalDx = totalDx,
            totalDy = totalDy,
            touchSlopPx = state.touchSlopPx,
            horizCommitSlopPx = horizCommitPx
        )
    }
    if (nextMode == state.mode) {
        state.prevX = curPos.x
        state.prevY = curPos.y
        return state.mode != TerminalGestureMode.UNDECIDED
    }
    state.mode = nextMode
    state.prevX = curPos.x
    state.prevY = curPos.y
    when (nextMode) {
        TerminalGestureMode.HORIZONTAL_SCROLLING -> {
            val stepPx = TerminalTouchGeometry.horizontalWheelStepDistancePx(
                cellWidth = env.layout.cellWidthProvider(),
                density = state.density
            )
            val excessDx = TerminalTouchGeometry.axialPostSlopExcessPx(totalDx, totalDy, state.touchSlopPx)
            val steps = state.horizTracker.seedInitial(excessDx, curPos.x, eventTimeMs, stepPx)
            emitTerminalHorizontalSteps(state, env, steps)
        }
        TerminalGestureMode.VERTICAL_SCROLLING -> {
            state.vertCarryPx = TerminalTouchGeometry.axialPostSlopExcessPx(totalDy, totalDx, state.touchSlopPx)
            dispatchTerminalVerticalSteps(state, env)
        }
        else -> Unit
    }
    return true
}

private fun handleTerminalHorizontalMove(
    state: TerminalGestureState,
    env: TerminalTouchRuntimeEnv,
    curPos: Offset,
    eventTimeMs: Long
) {
    val totalDx = curPos.x - state.gestureOriginPos.x
    val totalDy = curPos.y - state.gestureOriginPos.y
    if (TerminalTouchGeometry.shouldEscapeHorizontalToVertical(
            scrollStepDispatched = state.scrollStepDispatched,
            totalDx = totalDx,
            totalDy = totalDy,
            touchSlopPx = state.touchSlopPx
        )
    ) {
        state.mode = TerminalGestureMode.VERTICAL_SCROLLING
        state.prevX = curPos.x
        state.prevY = curPos.y
        state.horizTracker.reset()
        state.vertCarryPx = TerminalTouchGeometry.axialPostSlopExcessPx(totalDy, totalDx, state.touchSlopPx)
        dispatchTerminalVerticalSteps(state, env)
        return
    }
    val dx = curPos.x - state.prevX
    state.prevX = curPos.x
    state.prevY = curPos.y
    val stepPx = TerminalTouchGeometry.horizontalWheelStepDistancePx(env.layout.cellWidthProvider(), state.density)
    val steps = state.horizTracker.onMove(dx, curPos.x, eventTimeMs, stepPx)
    emitTerminalHorizontalSteps(state, env, steps)
}

private fun dispatchTerminalVerticalSteps(state: TerminalGestureState, env: TerminalTouchRuntimeEnv): Boolean {
    val safeRow = TerminalTouchGeometry.safeScrollRow1Based(state.downCell.second, env.emulator.rows)
    val remoteWheel = env.emulator.isRemoteMouseWheelActive(state.downCell.first, safeRow)
    val stepPx = TerminalTouchGeometry.wheelStepDistancePx(env.layout.cellHeightProvider(), remoteWheel)
    val steps = (state.vertCarryPx / stepPx).toInt()
    if (steps == 0) return false
    state.vertCarryPx -= steps * stepPx
    val scrollUp = steps > 0
    val wheelSeq = env.emulator.encodeWheelOrNull(scrollUp, state.downCell.first, safeRow)
    val remoteSink = state.hooks.remoteSink
    if (wheelSeq != null && remoteSink != null) {
        val maxBurst = if (remoteWheel) 2 else 5
        repeat(abs(steps).coerceAtMost(maxBurst)) {
            remoteSink.invoke(wheelSeq)
        }
    } else {
        env.emulator.scrollBy(steps)
    }
    state.scrollStepDispatched = true
    return true
}

private fun emitTerminalHorizontalSteps(
    state: TerminalGestureState,
    env: TerminalTouchRuntimeEnv,
    steps: Int
): Boolean {
    if (steps == 0) return false
    val safeRow = TerminalTouchGeometry.safeScrollRow1Based(state.downCell.second, env.emulator.rows)
    val wheelSeq = env.emulator.encodeHorizontalWheelOrNull(steps > 0, state.downCell.first, safeRow)
    val remoteSink = state.hooks.remoteSink
    if (wheelSeq != null && remoteSink != null) {
        repeat(abs(steps)) {
            remoteSink.invoke(wheelSeq)
        }
        state.scrollStepDispatched = true
        return true
    }
    return false
}

private fun buildTouchCellGridGeometry(env: TerminalTouchRuntimeEnv): TerminalCellGridGeometry =
    TerminalCellGridGeometry(
        padHorizontalPx = env.layout.padHorizontalProvider(),
        padVerticalPx = env.layout.padVerticalProvider(),
        cellWidth = env.layout.cellWidthProvider(),
        cellHeight = env.layout.cellHeightProvider(),
        cols = env.emulator.cols,
        rows = env.emulator.rows
    )

private fun maybeRefreshMagnifierOnMove(
    state: TerminalGestureState,
    env: TerminalTouchRuntimeEnv,
    curCell: Pair<Int, Int>,
    curPos: Offset,
    cellChanged: Boolean
) {
    val isMono = env.stateProviders.isMonochromeProvider()
    val movedEnough = !isMono &&
        hypot(curPos.x - state.lastMagnifierPos.x, curPos.y - state.lastMagnifierPos.y) >= 1.2f
    if (cellChanged || movedEnough) {
        state.lastMagnifierPos = curPos
        env.callbacks.onMagnifierTargetChanged(
            buildMagnifierTarget(
                col0 = curCell.first - 1,
                row0 = curCell.second - 1,
                pos = curPos,
                isMonochrome = isMono
            )
        )
    }
}

private fun resolveTouchCell1Based(
    x: Float,
    y: Float,
    env: TerminalTouchRuntimeEnv,
    allowScrollbackRow: Boolean
): Pair<Int, Int> {
    val base = TerminalTouchGeometry.pixelToCell1Based(
        x = x,
        y = y,
        padHorizontalPx = env.layout.padHorizontalProvider(),
        padVerticalPx = env.layout.padVerticalProvider(),
        cellWidth = env.layout.cellWidthProvider(),
        cellHeight = env.layout.cellHeightProvider(),
        cols = env.emulator.cols,
        rows = env.emulator.rows
    )
    val visualLayout = env.stateProviders.visualRowLayoutRefProvider().current?.takeIf { it.hasCompressedHeights }
        ?: return base
    val row0 = if (allowScrollbackRow) {
        visualLayout.yToViewportRow(y)
    } else {
        visualLayout.yToClampedViewportRow0(y)
    }
    return base.first to (row0 + 1)
}

private fun resolveHysteresisTouchCell1Based(
    x: Float,
    y: Float,
    prevCell: Pair<Int, Int>,
    env: TerminalTouchRuntimeEnv,
    allowScrollbackRow: Boolean
): Pair<Int, Int> {
    val grid = buildTouchCellGridGeometry(env)
    val visualLayout = env.stateProviders.visualRowLayoutRefProvider().current?.takeIf { it.hasCompressedHeights }
        ?: return TerminalTouchGeometry.resolveHysteresisCell1Based(x, y, prevCell, grid)
    val colCell = TerminalTouchGeometry.resolveHysteresisCell1Based(
        x = x,
        y = y,
        prevCell = prevCell.first to prevCell.second.coerceIn(1, grid.rows.coerceAtLeast(1)),
        grid = grid
    )
    val rawRow0 = visualLayout.resolveHysteresisViewportRow(
        y = y,
        prevViewportRow = prevCell.second - 1,
        deadbandRatio = TerminalTouchGeometry.CELL_HYSTERESIS_ROW_RATIO
    )
    val row0 = if (allowScrollbackRow) rawRow0 else rawRow0.coerceIn(0, (grid.rows - 1).coerceAtLeast(0))
    return colCell.first to (row0 + 1)
}

private fun handleTerminalMouseDragMove(state: TerminalGestureState, env: TerminalTouchRuntimeEnv, curPos: Offset) {
    val curCell = resolveHysteresisTouchCell1Based(
        x = curPos.x,
        y = curPos.y,
        prevCell = state.lastDragCell,
        env = env,
        allowScrollbackRow = false
    )
    val cellChanged = curCell != state.lastDragCell
    if (cellChanged) {
        state.lastDragCell = curCell
        val remoteSink = state.hooks.remoteSink
        if (state.mousePressSent && remoteSink != null) {
            env.emulator.encodeMouseDragOrNull(curCell.first, curCell.second)?.let(remoteSink)
        }
    }
    maybeRefreshMagnifierOnMove(state, env, curCell, curPos, cellChanged)
}

private fun handleTerminalLocalSelectMove(state: TerminalGestureState, env: TerminalTouchRuntimeEnv, curPos: Offset) {
    val curCell = resolveHysteresisTouchCell1Based(
        x = curPos.x,
        y = curPos.y,
        prevCell = state.lastDragCell,
        env = env,
        allowScrollbackRow = true
    )
    val cellChanged = curCell != state.lastDragCell
    if (cellChanged) {
        state.lastDragCell = curCell
        val col0 = curCell.first - 1
        val row0 = curCell.second - 1
        updateLocalTouchSelection(state, env, col0, row0)
    }
    maybeRefreshMagnifierOnMove(state, env, curCell, curPos, cellChanged)
}

private fun beginLocalTouchSelection(state: TerminalGestureState, env: TerminalTouchRuntimeEnv, col0: Int, row0: Int) {
    val ptr = state.hooks.pointerController
    val logicalRow = env.emulator.withLock { activeBuffer.viewportRowToLogicalRow(row0, scrollOffset) }
    if (ptr != null) {
        ptr.startDirectFingerLocalSelection(col0, row0, env.emulator.cols, env.emulator.rows, logicalRow)
    } else {
        val sel = TerminalLocalSelection(col0, row0, col0, row0, logicalRow, logicalRow)
        state.standaloneSelection = sel
        env.callbacks.onStandaloneSelectionChanged(sel)
    }
}

private fun updateLocalTouchSelection(state: TerminalGestureState, env: TerminalTouchRuntimeEnv, col0: Int, row0: Int) {
    val ptr = state.hooks.pointerController
    val logicalRow = env.emulator.withLock { activeBuffer.viewportRowToLogicalRow(row0, scrollOffset) }
    if (ptr != null) {
        ptr.updateDirectFingerLocalSelection(col0, row0, env.emulator.cols, env.emulator.rows, logicalRow)
    } else {
        val next = state.standaloneSelection?.copy(
            focusCol = col0,
            focusRow = row0,
            focusLogicalRow = logicalRow
        ) ?: TerminalLocalSelection(col0, row0, col0, row0, logicalRow, logicalRow)
        state.standaloneSelection = next
        env.callbacks.onStandaloneSelectionChanged(next)
    }
}

private fun finishLocalTouchSelection(state: TerminalGestureState, env: TerminalTouchRuntimeEnv, cancel: Boolean) {
    state.localSelectionFinished = true
    val ptr = state.hooks.pointerController
    val copyCb = state.hooks.localCopyCallback
    if (ptr != null) {
        ptr.finishDirectFingerLocalSelection(
            emulator = env.emulator,
            onCopyLocalText = { text -> copyCb?.invoke(text) },
            cancel = cancel
        )
    } else {
        val sel = state.standaloneSelection
        state.standaloneSelection = null
        env.callbacks.onStandaloneSelectionChanged(null)
        if (!cancel && sel != null && copyCb != null) {
            val extracted = env.emulator.extractSelectionText(sel)
            if (extracted.isNotEmpty()) {
                copyCb(extracted)
            }
        }
    }
}

private fun finalizeTerminalGestureRelease(state: TerminalGestureState, env: TerminalTouchRuntimeEnv) {
    val remoteSink = state.hooks.remoteSink
    if (TerminalTouchGeometry.isQuickTapRelease(state.mode, state.gestureCancelled)) {
        state.hooks.pointerController?.clearLocalSelection()
        env.callbacks.onStandaloneSelectionChanged(null)
        if (remoteSink != null) {
            val pressSeq = env.emulator.encodeMousePressOrNull(state.downCell.first, state.downCell.second)
            val releaseSeq = env.emulator.encodeMouseReleaseOrNull(state.downCell.first, state.downCell.second)
            if (pressSeq != null && releaseSeq != null) {
                remoteSink.invoke(pressSeq)
                remoteSink.invoke(releaseSeq)
            }
        }
        env.callbacks.onTapProvider()?.invoke()
    } else if (state.mode == TerminalGestureMode.MOUSE_DRAGGING && state.mousePressSent && !state.mouseReleaseSent) {
        env.emulator.encodeMouseReleaseOrNull(state.lastDragCell.first, state.lastDragCell.second)?.let { relSeq ->
            remoteSink?.invoke(relSeq)
        }
        state.mouseReleaseSent = true
    } else if (state.mode == TerminalGestureMode.LOCAL_SELECTING && !state.localSelectionFinished) {
        finishLocalTouchSelection(state, env, cancel = state.gestureCancelled)
    }
}

private fun cleanupTerminalGestureState(state: TerminalGestureState, env: TerminalTouchRuntimeEnv) {
    env.callbacks.onMagnifierTargetChanged(null)
    if (state.mousePressSent && !state.mouseReleaseSent) {
        env.emulator.encodeMouseReleaseOrNull(state.lastDragCell.first, state.lastDragCell.second)?.let { relSeq ->
            state.hooks.remoteSink?.invoke(relSeq)
        }
        state.mouseReleaseSent = true
    }
    if (state.mode == TerminalGestureMode.LOCAL_SELECTING && !state.localSelectionFinished) {
        finishLocalTouchSelection(state, env, cancel = true)
    }
}

private class PointerRenderSnapshot(
    val subCol: Float,
    val subRow: Float,
    val snappedCol: Int,
    val snappedRow: Int,
    val isDragging: Boolean
)

private class TerminalViewportOverlayState(
    val inlinePreEdit: InlineImePreEdit?,
    val localSelection: TerminalLocalSelection?,
    val pointerSnapshot: PointerRenderSnapshot?,
    val magnifierTarget: TerminalMagnifierTarget?
)

private class TerminalViewportRenderEnv(
    val palette: TerminalPaletteSpec,
    val gridMetrics: TerminalGridMetrics,
    val renderRes: TerminalRenderResources,
    val density: Float,
    val magnifierFlipState: BooleanArray
)

private fun resolvePointerRenderSnapshot(
    pointerController: TerminalPointerController?,
    isMono: Boolean
): PointerRenderSnapshot? {
    if (pointerController == null || !pointerController.visible) return null
    val snappedCol = pointerController.snappedCol
    val snappedRow = pointerController.snappedRow
    val subCol = if (isMono) snappedCol.toFloat() else pointerController.subCellCol
    val subRow = if (isMono) snappedRow.toFloat() else pointerController.subCellRow
    return PointerRenderSnapshot(
        subCol = subCol,
        subRow = subRow,
        snappedCol = snappedCol,
        snappedRow = snappedRow,
        isDragging = pointerController.dragMode != TerminalPointerDragMode.NONE
    )
}

@Suppress("LongParameterList")
private fun DrawScope.drawTerminalViewportCanvas(
    emulator: TerminalEmulator,
    palette: TerminalPaletteSpec,
    gridMetrics: TerminalGridMetrics,
    renderRes: TerminalRenderResources,
    inlinePreEdit: InlineImePreEdit?,
    localSelection: TerminalLocalSelection?,
    pointerController: TerminalPointerController?,
    magnifierTarget: TerminalMagnifierTarget?,
    magnifierFlipState: BooleanArray,
    density: Float,
    processRowFontScale: Float,
    isAgentSessionHint: Boolean?,
    onVisualLayoutComputed: (TerminalVisualRowLayout, Int) -> Unit
) {
    val overlayState = TerminalViewportOverlayState(
        inlinePreEdit = inlinePreEdit,
        localSelection = localSelection,
        pointerSnapshot = resolvePointerRenderSnapshot(pointerController, palette.isMonochrome),
        magnifierTarget = magnifierTarget
    )
    val renderEnv = TerminalViewportRenderEnv(
        palette = palette,
        gridMetrics = gridMetrics,
        renderRes = renderRes,
        density = density,
        magnifierFlipState = magnifierFlipState
    )

    drawIntoCanvas { canvas ->
        renderEnv.renderRes.backend.drawOnComposeCanvas(canvas) { backend ->
            emulator.withLock {
                var latestVisualLayout: TerminalVisualRowLayout? = null
                drawTerminalBufferCells(
                    backend = backend,
                    emulator = this,
                    drawCtx = TerminalCellDrawContext(
                        palette = palette,
                        metrics = gridMetrics,
                        drawCursor = true,
                        drawDiffGutter = palette.isKaleidoAccent,
                        localSelection = localSelection,
                        processRowFontScale = processRowFontScale,
                        isAgentSessionHint = isAgentSessionHint,
                        onVisualLayoutComputed = { layout ->
                            latestVisualLayout = layout
                            onVisualLayoutComputed(layout, cursorRow)
                        }
                    )
                )
                drawTerminalViewportOverlays(
                    backend = backend,
                    emulator = this,
                    viewportSize = size,
                    overlayState = overlayState,
                    renderEnv = renderEnv,
                    visualLayout = latestVisualLayout
                )
            }
        }
    }
}

@Suppress("LongParameterList")
private fun drawTerminalViewportOverlays(
    backend: TerminalCanvasBackend,
    emulator: TerminalEmulator,
    viewportSize: Size,
    overlayState: TerminalViewportOverlayState,
    renderEnv: TerminalViewportRenderEnv,
    visualLayout: TerminalVisualRowLayout?
) {
    val palette = renderEnv.palette
    val gridMetrics = renderEnv.gridMetrics
    val renderRes = renderEnv.renderRes
    val inlinePreEdit = overlayState.inlinePreEdit
    if (inlinePreEdit != null && emulator.scrollOffset == 0 && emulator.cursorVisible) {
        drawInlineImePreEditOverlay(
            backend = backend,
            emulator = emulator,
            inlinePreEdit = inlinePreEdit,
            palette = palette,
            metrics = gridMetrics,
            viewportWidthPx = viewportSize.width,
            visualLayout = visualLayout
        )
    }
    if (emulator.scrollOffset > 0 && emulator.activeBuffer.scrollbackSize > 0) {
        drawTerminalScrollbarPill(
            backend = backend,
            emulator = emulator,
            palette = palette,
            viewportSize = viewportSize
        )
    }
    overlayState.pointerSnapshot?.let { ptr ->
        drawTerminalVirtualPointer(
            backend = backend,
            emulator = emulator,
            spec = TerminalPointerDrawSpec(
                palette = palette,
                metrics = gridMetrics,
                pointerCol = ptr.subCol,
                pointerRow = ptr.subRow,
                snappedCol0 = ptr.snappedCol,
                snappedRow0 = ptr.snappedRow,
                isDragging = ptr.isDragging,
                density = renderEnv.density,
                visualLayout = visualLayout
            )
        )
    }
    val target = overlayState.magnifierTarget
    if (target == null) {
        renderEnv.magnifierFlipState[0] = false
        return
    }
    val layout = resolveTerminalMagnifierLayout(
        TerminalMagnifierInput(
            focusCol0 = target.focusCol0,
            focusRow0 = target.focusRow0,
            viewportWidthPx = viewportSize.width,
            viewportHeightPx = viewportSize.height,
            cellWidth = gridMetrics.cellWidth,
            cellHeight = gridMetrics.cellHeight,
            padHorizontalPx = gridMetrics.originX,
            padVerticalPx = gridMetrics.originY,
            density = renderEnv.density,
            cols = emulator.cols,
            rows = emulator.rows,
            focusXPx = target.focusXPx,
            focusYPx = target.focusYPx,
            previouslyFlippedBelow = renderEnv.magnifierFlipState[0],
            visualLayout = visualLayout
        )
    )
    renderEnv.magnifierFlipState[0] = layout.flippedBelow
    drawTerminalMagnifier(
        backend = backend,
        emulator = emulator,
        ctx = TerminalMagnifierDrawContext(
            layout = layout,
            palette = palette,
            baseMetrics = gridMetrics,
            density = renderEnv.density,
            localSelection = overlayState.localSelection,
            scratch = renderRes.magnifierScratch,
            visualLayout = visualLayout
        )
    )
}

@Suppress("LongParameterList")
private fun drawInlineImePreEditOverlay(
    backend: TerminalCanvasBackend,
    emulator: TerminalEmulator,
    inlinePreEdit: InlineImePreEdit,
    palette: TerminalPaletteSpec,
    metrics: TerminalGridMetrics,
    viewportWidthPx: Float,
    visualLayout: TerminalVisualRowLayout? = null
) {
    val mainWord = inlinePreEdit.primaryText.ifEmpty { inlinePreEdit.formattedPinyin }
    if (mainWord.isEmpty()) return
    val subPinyin = if (
        inlinePreEdit.primaryText.isNotEmpty() &&
        inlinePreEdit.formattedPinyin.isNotEmpty() &&
        inlinePreEdit.primaryText != inlinePreEdit.formattedPinyin
    ) {
        " · ${inlinePreEdit.formattedPinyin}"
    } else {
        ""
    }
    val vert = resolveInlineImePreEditVerticalMetrics(emulator.cursorRow, metrics, visualLayout)
    val pillTextSizePx = metrics.textSizePx * vert.heightScale
    val inlinePadH = (metrics.cellWidth * 0.48f).coerceAtLeast(5f)
    val mainW = backend.measureText(mainWord, pillTextSizePx, fakeBold = true)

    val subSizePx = (pillTextSizePx * 0.82f).coerceAtLeast(10f)
    val subW = if (subPinyin.isNotEmpty()) {
        backend.measureText(subPinyin, subSizePx, fakeBold = false)
    } else {
        0f
    }

    val desiredW = mainW + subW + inlinePadH * 2f
    val curLeft = metrics.originX + emulator.cursorCol * metrics.cellWidth
    val curTop = vert.topPx
    val curBot = vert.bottomPx
    val (pillLeft, pillRight) = TerminalTouchGeometry.resolveInlinePreEditHorizontalBounds(
        cursorLeftPx = curLeft,
        desiredWidthPx = desiredW,
        viewportWidthPx = viewportWidthPx,
        padHorizontalPx = metrics.originX
    )
    val cornerR = (vert.rowHeightPx * 0.22f).coerceIn(3f, 8f)
    val imeColors = palette.imePreview

    backend.save()
    backend.clipRect(pillLeft - 1f, curTop - 2f, pillRight + 1f, curBot + 3f)

    backend.fillRoundRect(pillLeft, curTop - 1f, pillRight, curBot + 1f, cornerR, cornerR, imeColors.background)
    backend.strokeRoundRect(pillLeft, curTop - 1f, pillRight, curBot + 1f, cornerR, cornerR, imeColors.border, 1.4f)

    val underlineH = (vert.rowHeightPx * 0.10f).coerceIn(2f, 3.5f)
    backend.fillRect(
        pillLeft + cornerR * 0.5f,
        curBot + 1f - underlineH,
        pillRight - cornerR * 0.5f,
        curBot + 1f,
        imeColors.underline
    )

    val textBaselineY = curTop + metrics.baselineOffset * vert.heightScale
    backend.drawText(mainWord, pillLeft + inlinePadH, textBaselineY, pillTextSizePx, imeColors.primaryText, true)

    if (subPinyin.isNotEmpty()) {
        backend.drawText(
            subPinyin,
            pillLeft + inlinePadH + mainW,
            textBaselineY,
            subSizePx,
            imeColors.secondaryText,
            false
        )
    }

    backend.resetBaseTextStyle(metrics.textSizePx, palette.isMonochrome)
    backend.restore()
}

private fun drawTerminalScrollbarPill(
    backend: TerminalCanvasBackend,
    emulator: TerminalEmulator,
    palette: TerminalPaletteSpec,
    viewportSize: Size
) {
    val viewportWidthPx = viewportSize.width
    val viewportHeightPx = viewportSize.height
    val buf = emulator.activeBuffer
    val rowsCount = emulator.rows
    val totalLines = (buf.scrollbackSize + rowsCount).toFloat()
    val thumbRatio = (rowsCount / totalLines).coerceIn(0.06f, 1f)
    val thumbH = viewportHeightPx * thumbRatio
    val progress = 1f - (emulator.scrollOffset.toFloat() / buf.scrollbackSize.toFloat())
    val thumbY = (viewportHeightPx - thumbH) * progress
    backend.fillRoundRect(
        left = viewportWidthPx - 6f,
        top = thumbY,
        right = viewportWidthPx - 2f,
        bottom = thumbY + thumbH,
        rx = 3f,
        ry = 3f,
        colorArgb = palette.scrollbarColor,
        alphaOverride = if (palette.isMonochrome) 255 else 180
    )
}
