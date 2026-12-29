/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.terminal

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.floor
import kotlin.math.hypot

enum class TerminalPointerDragMode {
    NONE,
    REMOTE_MOUSE_DRAG,
    LOCAL_SELECTING
}

/**
 * Laptop-calibrated velocity-adaptive pointer kinematics with isotropic cell-aspect vertical scaling.
 */
object TerminalPointerKinematics {
    private const val SLOW_SPEED_THRESHOLD_DP = 3f
    private const val FAST_SPEED_THRESHOLD_DP = 18f
    private const val BASE_GAIN = 0.085f
    private const val MID_GAIN = 0.21f
    private const val MAX_GAIN = 0.32f
    private const val MIN_CELL_ASPECT = 0.30f
    private const val MAX_CELL_ASPECT = 0.85f

    fun computeCellDelta(dxDp: Float, dyDp: Float, cellAspectRatio: Float): Pair<Float, Float> {
        val speedDp = hypot(dxDp, dyDp)
        val gain = when {
            speedDp <= SLOW_SPEED_THRESHOLD_DP -> BASE_GAIN
            speedDp <= FAST_SPEED_THRESHOLD_DP -> {
                val t = (speedDp - SLOW_SPEED_THRESHOLD_DP) / (FAST_SPEED_THRESHOLD_DP - SLOW_SPEED_THRESHOLD_DP)
                BASE_GAIN + t * (MID_GAIN - BASE_GAIN)
            }
            else -> {
                val t = (speedDp - FAST_SPEED_THRESHOLD_DP) / 24f
                (MID_GAIN + t * (MAX_GAIN - MID_GAIN)).coerceAtMost(MAX_GAIN)
            }
        }
        val aspect = cellAspectRatio.coerceIn(MIN_CELL_ASPECT, MAX_CELL_ASPECT)
        return (dxDp * gain) to (dyDp * gain * aspect)
    }
}

/**
 * Shared virtual pointer and terminal selection state shared across single-screen and dual-screen
 * terminal viewports and the unified laptop-style trackpad.
 */
@Stable
class TerminalPointerController {
    var visible: Boolean by mutableStateOf(false)
        private set

    var subCellCol: Float by mutableFloatStateOf(0f)
        private set

    var subCellRow: Float by mutableFloatStateOf(0f)
        private set

    var snappedCol: Int by mutableIntStateOf(0)
        private set

    var snappedRow: Int by mutableIntStateOf(0)
        private set

    var dragMode: TerminalPointerDragMode by mutableStateOf(TerminalPointerDragMode.NONE)
        private set

    var dragLockActive: Boolean by mutableStateOf(false)
        private set

    var localSelection: TerminalLocalSelection? by mutableStateOf(null)
        private set

    var lastPointerInteractionSeq: Long by mutableLongStateOf(0L)
        private set

    var copiedBadgeSeq: Long by mutableLongStateOf(0L)
        private set

    var selectionFlashSeq: Long by mutableLongStateOf(0L)
        private set

    private var initialized = false
    private var cellAspectRatio = 0.50f
    private var lastKnownCols = 0
    private var lastKnownRows = 0
    private var lastScrollOffset = 0
    private var lastUsingAltBuffer = false
    private var dragCellAccum = 0f
    private var dragMovedSinceStart = false
    private var activeDragOriginSessionId: String? = null
    private var activeDragReleaseAction: (() -> Unit)? = null
    private var activeTapFallbackAction: (() -> Unit)? = null

    fun syncAltScreenMode(isUsingAltBuffer: Boolean) {
        if (isUsingAltBuffer == lastUsingAltBuffer) return
        lastUsingAltBuffer = isUsingAltBuffer
        if (dragMode == TerminalPointerDragMode.LOCAL_SELECTING) {
            dragMode = TerminalPointerDragMode.NONE
            dragLockActive = false
            dragCellAccum = 0f
            dragMovedSinceStart = false
            activeDragOriginSessionId = null
            activeTapFallbackAction = null
        }
        localSelection = null
    }

    fun updateViewportMetrics(cols: Int, rows: Int, cellWidth: Float, cellHeight: Float, scrollOffset: Int) {
        if (cellWidth > 0f && cellHeight > 0f) {
            cellAspectRatio = (cellWidth / cellHeight).coerceIn(0.30f, 0.85f)
        }
        if (cols <= 0 || rows <= 0) return

        val hadKnownDimensions = lastKnownCols > 0 && lastKnownRows > 0
        val dimensionsChanged = hadKnownDimensions && (cols != lastKnownCols || rows != lastKnownRows)
        val scrollChanged = scrollOffset != lastScrollOffset
        lastKnownCols = cols
        lastKnownRows = rows
        lastScrollOffset = scrollOffset

        if (dimensionsChanged) {
            if (initialized) {
                clampCoordinates(cols, rows)
            }
            if (dragMode == TerminalPointerDragMode.LOCAL_SELECTING) {
                dragMode = TerminalPointerDragMode.NONE
                dragLockActive = false
                activeTapFallbackAction = null
            }
            localSelection = null
        } else if (scrollChanged && dragMode != TerminalPointerDragMode.LOCAL_SELECTING) {
            localSelection = null
        }
    }

    fun moveByDp(
        dxDp: Float,
        dyDp: Float,
        emulator: TerminalEmulator,
        onDragCellChanged: (col1Based: Int, row1Based: Int) -> Unit = { _, _ -> }
    ) {
        moveByDp(dxDp, dyDp, emulator.cols, emulator.rows, onDragCellChanged)
        if (dragMode == TerminalPointerDragMode.LOCAL_SELECTING) {
            val focusLogical = emulator.withLock {
                activeBuffer.viewportRowToLogicalRow(snappedRow, scrollOffset)
            }
            val cur = localSelection
            if (cur == null ||
                cur.focusCol != snappedCol ||
                cur.focusRow != snappedRow ||
                cur.focusLogicalRow != focusLogical
            ) {
                localSelection = cur?.copy(
                    focusCol = snappedCol,
                    focusRow = snappedRow,
                    focusLogicalRow = focusLogical
                ) ?: TerminalLocalSelection(
                    anchorCol = snappedCol,
                    anchorRow = snappedRow,
                    focusCol = snappedCol,
                    focusRow = snappedRow,
                    anchorLogicalRow = focusLogical,
                    focusLogicalRow = focusLogical
                )
            }
        }
    }

    fun moveByDp(
        dxDp: Float,
        dyDp: Float,
        cols: Int,
        rows: Int,
        onDragCellChanged: (col1Based: Int, row1Based: Int) -> Unit = { _, _ -> }
    ) {
        wakePointer(cols, rows)
        val (dCol, dRow) = TerminalPointerKinematics.computeCellDelta(dxDp, dyDp, cellAspectRatio)
        val safeCols = cols.coerceAtLeast(1)
        val safeRows = rows.coerceAtLeast(1)
        subCellCol = (subCellCol + dCol).coerceIn(0f, safeCols - COORD_MAX_EPSILON)
        subCellRow = (subCellRow + dRow).coerceIn(0f, safeRows - COORD_MAX_EPSILON)

        val nextCol = floor(subCellCol).toInt().coerceIn(0, safeCols - 1)
        val nextRow = floor(subCellRow).toInt().coerceIn(0, safeRows - 1)
        val cellChanged = nextCol != snappedCol || nextRow != snappedRow
        snappedCol = nextCol
        snappedRow = nextRow

        if (dragMode != TerminalPointerDragMode.NONE) {
            dragCellAccum += hypot(dCol, dRow)
            if (cellChanged || dragCellAccum >= MIN_DRAG_ACCUM_CELLS) {
                dragMovedSinceStart = true
            }
            if (dragMode == TerminalPointerDragMode.LOCAL_SELECTING && (cellChanged || localSelection == null)) {
                localSelection = localSelection?.copy(focusCol = nextCol, focusRow = nextRow)
                    ?: TerminalLocalSelection(nextCol, nextRow, nextCol, nextRow)
            }
            if (cellChanged) {
                onDragCellChanged(nextCol + 1, nextRow + 1)
            }
        }
    }

    fun beginPointerDrag(
        sessionId: String?,
        emulator: TerminalEmulator,
        sendRemoteBytes: ((ByteArray) -> Unit)?,
        lock: Boolean
    ) {
        if (dragMode != TerminalPointerDragMode.NONE) {
            cancelActiveDrag()
        }
        wakePointer(emulator.cols, emulator.rows)
        if (lastKnownCols <= 0 || lastKnownRows <= 0) {
            lastKnownCols = emulator.cols
            lastKnownRows = emulator.rows
            lastScrollOffset = emulator.scrollOffset
        }
        dragCellAccum = 0f
        dragMovedSinceStart = false
        dragLockActive = lock
        activeDragOriginSessionId = sessionId

        val col1 = snappedCol + 1
        val row1 = snappedRow + 1
        val pressSeq = if (emulator.mouseDragTrackingMode && sendRemoteBytes != null) {
            emulator.encodeMousePressOrNull(col1, row1)
        } else {
            null
        }
        if (pressSeq != null && sendRemoteBytes != null) {
            localSelection = null
            activeTapFallbackAction = null
            sendRemoteBytes(pressSeq)
            activeDragReleaseAction = {
                emulator.encodeMouseReleaseOrNull(snappedCol + 1, snappedRow + 1)?.let(sendRemoteBytes)
            }
            dragMode = TerminalPointerDragMode.REMOTE_MOUSE_DRAG
        } else {
            activeDragReleaseAction = null
            activeTapFallbackAction = if (!lock && emulator.mouseTrackingMode && sendRemoteBytes != null) {
                {
                    val clickCol1 = snappedCol + 1
                    val clickRow1 = snappedRow + 1
                    val press = emulator.encodeMousePressOrNull(clickCol1, clickRow1, button = 0)
                    val release = emulator.encodeMouseReleaseOrNull(clickCol1, clickRow1, button = 0)
                    if (press != null && release != null) {
                        sendRemoteBytes(press)
                        sendRemoteBytes(release)
                    }
                }
            } else {
                null
            }
            val anchorLogical = emulator.withLock {
                activeBuffer.viewportRowToLogicalRow(snappedRow, scrollOffset)
            }
            dragMode = TerminalPointerDragMode.LOCAL_SELECTING
            localSelection = TerminalLocalSelection(
                anchorCol = snappedCol,
                anchorRow = snappedRow,
                focusCol = snappedCol,
                focusRow = snappedRow,
                anchorLogicalRow = anchorLogical,
                focusLogicalRow = anchorLogical
            )
        }
    }

    fun isSameDragSession(sessionId: String?): Boolean = activeDragOriginSessionId == sessionId

    fun endPointerDrag(
        emulator: TerminalEmulator,
        onCopyLocalText: (String) -> Unit,
        cancel: Boolean = false,
        requireMovementForLocalCopy: Boolean = false
    ) {
        val mode = dragMode
        if (mode == TerminalPointerDragMode.NONE) return
        val moved = dragMovedSinceStart
        val selection = localSelection
        val releaseAction = activeDragReleaseAction
        val tapFallback = activeTapFallbackAction

        dragMode = TerminalPointerDragMode.NONE
        dragLockActive = false
        dragCellAccum = 0f
        dragMovedSinceStart = false
        activeDragReleaseAction = null
        activeTapFallbackAction = null
        activeDragOriginSessionId = null
        lastPointerInteractionSeq++

        when (mode) {
            TerminalPointerDragMode.REMOTE_MOUSE_DRAG -> releaseAction?.invoke()
            TerminalPointerDragMode.LOCAL_SELECTING -> {
                if (!cancel && requireMovementForLocalCopy && !moved && tapFallback != null) {
                    localSelection = null
                    tapFallback.invoke()
                } else {
                    finishLocalSelectionExtraction(
                        emulator = emulator,
                        selection = selection,
                        skipCopy = cancel || (requireMovementForLocalCopy && !moved),
                        onCopyLocalText = onCopyLocalText
                    )
                }
            }
            TerminalPointerDragMode.NONE -> Unit
        }
    }

    fun clickAtPointer(
        button: Int,
        emulator: TerminalEmulator,
        sendRemoteBytes: ((ByteArray) -> Unit)?,
        onCopyLocalText: (String) -> Unit
    ) {
        if (dragLockActive && button == 0 && dragMode != TerminalPointerDragMode.NONE) {
            endPointerDrag(
                emulator = emulator,
                onCopyLocalText = onCopyLocalText,
                cancel = false,
                requireMovementForLocalCopy = false
            )
            return
        }
        wakePointer(emulator.cols, emulator.rows)
        localSelection = null
        if (sendRemoteBytes != null && emulator.mouseTrackingMode) {
            val col1 = snappedCol + 1
            val row1 = snappedRow + 1
            val press = emulator.encodeMousePressOrNull(col1, row1, button = button)
            val release = emulator.encodeMouseReleaseOrNull(col1, row1, button = button)
            if (press != null && release != null) {
                sendRemoteBytes(press)
                sendRemoteBytes(release)
            }
        }
    }

    fun startDirectFingerLocalSelection(col0: Int, row0: Int, cols: Int, rows: Int, logicalRow: Long? = null) {
        if (dragMode != TerminalPointerDragMode.NONE) {
            cancelActiveDrag()
        }
        visible = false
        if (lastKnownCols <= 0 || lastKnownRows <= 0) {
            lastKnownCols = cols
            lastKnownRows = rows
        }
        val safeCol = col0.coerceIn(0, (cols - 1).coerceAtLeast(0))
        val safeRow = row0.coerceIn(0, (rows - 1).coerceAtLeast(0))
        dragMode = TerminalPointerDragMode.LOCAL_SELECTING
        dragLockActive = false
        localSelection = TerminalLocalSelection(
            anchorCol = safeCol,
            anchorRow = safeRow,
            focusCol = safeCol,
            focusRow = safeRow,
            anchorLogicalRow = logicalRow,
            focusLogicalRow = logicalRow
        )
    }

    fun updateDirectFingerLocalSelection(col0: Int, row0: Int, cols: Int, rows: Int, logicalRow: Long? = null) {
        if (dragMode != TerminalPointerDragMode.LOCAL_SELECTING) return
        val safeCol = col0.coerceIn(0, (cols - 1).coerceAtLeast(0))
        val safeRow = row0.coerceIn(0, (rows - 1).coerceAtLeast(0))
        localSelection = localSelection?.copy(
            focusCol = safeCol,
            focusRow = safeRow,
            focusLogicalRow = logicalRow
        ) ?: TerminalLocalSelection(
            anchorCol = safeCol,
            anchorRow = safeRow,
            focusCol = safeCol,
            focusRow = safeRow,
            anchorLogicalRow = logicalRow,
            focusLogicalRow = logicalRow
        )
    }

    fun finishDirectFingerLocalSelection(
        emulator: TerminalEmulator,
        onCopyLocalText: (String) -> Unit,
        cancel: Boolean = false
    ) {
        if (dragMode != TerminalPointerDragMode.LOCAL_SELECTING) {
            if (cancel) localSelection = null
            return
        }
        val selection = localSelection
        dragMode = TerminalPointerDragMode.NONE
        dragLockActive = false
        finishLocalSelectionExtraction(
            emulator = emulator,
            selection = selection,
            skipCopy = cancel,
            onCopyLocalText = onCopyLocalText
        )
    }

    fun clearLocalSelection() {
        if (dragMode != TerminalPointerDragMode.LOCAL_SELECTING) {
            localSelection = null
        }
    }

    fun cancelActiveDrag() {
        val releaseAction = activeDragReleaseAction
        dragMode = TerminalPointerDragMode.NONE
        dragLockActive = false
        dragCellAccum = 0f
        dragMovedSinceStart = false
        activeDragReleaseAction = null
        activeTapFallbackAction = null
        activeDragOriginSessionId = null
        localSelection = null
        releaseAction?.invoke()
    }

    fun hidePointerIfIdle() {
        if (dragMode == TerminalPointerDragMode.NONE) {
            visible = false
        }
    }

    fun onKeyboardTyping() {
        if (dragMode == TerminalPointerDragMode.NONE) {
            visible = false
        }
    }

    fun onSessionChanged(newSessionId: String?) {
        if (activeDragOriginSessionId != newSessionId) {
            cancelActiveDrag()
        }
        localSelection = null
        lastKnownCols = 0
        lastKnownRows = 0
        lastScrollOffset = 0
        lastUsingAltBuffer = false
    }

    /**
     * Encodes a remote mouse wheel event targeting the current virtual pointer column and a
     * safe scroll row (`>= 2`) so row-1 TUI tabs are never accidentally scrolled.
     */
    fun encodePointerWheelOrNull(emulator: TerminalEmulator, scrollUp: Boolean): ByteArray? {
        if (!visible || !emulator.mouseTrackingMode) return null
        val col1 = (snappedCol + 1).coerceIn(1, emulator.cols.coerceAtLeast(1))
        val row1 = TerminalTouchGeometry.safeScrollRow1Based(
            row1Based = snappedRow + 1,
            totalRows = emulator.rows
        )
        return emulator.encodeWheelOrNull(scrollUp = scrollUp, col1Based = col1, row1Based = row1)
    }

    private fun wakePointer(cols: Int, rows: Int) {
        val safeCols = cols.coerceAtLeast(1)
        val safeRows = rows.coerceAtLeast(1)
        if (!initialized) {
            subCellCol = safeCols * 0.5f
            subCellRow = safeRows * 0.5f
            initialized = true
        }
        clampCoordinates(safeCols, safeRows)
        visible = true
        lastPointerInteractionSeq++
    }

    private fun clampCoordinates(cols: Int, rows: Int) {
        val safeCols = cols.coerceAtLeast(1)
        val safeRows = rows.coerceAtLeast(1)
        subCellCol = subCellCol.coerceIn(0f, safeCols - COORD_MAX_EPSILON)
        subCellRow = subCellRow.coerceIn(0f, safeRows - COORD_MAX_EPSILON)
        snappedCol = floor(subCellCol).toInt().coerceIn(0, safeCols - 1)
        snappedRow = floor(subCellRow).toInt().coerceIn(0, safeRows - 1)
    }

    private fun finishLocalSelectionExtraction(
        emulator: TerminalEmulator,
        selection: TerminalLocalSelection?,
        skipCopy: Boolean,
        onCopyLocalText: (String) -> Unit
    ) {
        if (skipCopy || selection == null) {
            localSelection = null
            return
        }
        val extracted = emulator.extractSelectionText(selection)
        if (extracted.isNotEmpty()) {
            onCopyLocalText(extracted)
            copiedBadgeSeq++
            selectionFlashSeq++
        } else {
            localSelection = null
        }
    }

    companion object {
        private const val COORD_MAX_EPSILON = 0.01f
        private const val MIN_DRAG_ACCUM_CELLS = 0.35f
    }
}
