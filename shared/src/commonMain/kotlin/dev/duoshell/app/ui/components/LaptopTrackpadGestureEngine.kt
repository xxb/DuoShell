/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

data class TrackpadPointerSample(
    val id: Long,
    val xDp: Float,
    val yDp: Float
)

sealed interface TrackpadGestureAction {
    data class MovePointer(val dxDp: Float, val dyDp: Float) : TrackpadGestureAction
    data object PrimaryClick : TrackpadGestureAction
    data object SecondaryClick : TrackpadGestureAction
    data object BeginDrag : TrackpadGestureAction
    data class EndDrag(val cancel: Boolean) : TrackpadGestureAction
    data class VerticalScroll(val scrollUp: Boolean, val fastPage: Boolean) : TrackpadGestureAction
    data class HorizontalStep(val moveRight: Boolean) : TrackpadGestureAction
}

enum class TrackpadGesturePhase {
    IDLE,
    SINGLE_UNDECIDED,
    SINGLE_POTENTIAL_TAP_DRAG,
    SINGLE_POINTER_MOVING,
    SINGLE_TAP_DRAGGING,
    TWO_FINGER_UNDECIDED,
    TWO_FINGER_SCROLLING,
    TWO_FINGER_COOLDOWN
}

/**
 * Unified laptop-style touchpad state machine fusing:
 * - 1-finger relative cursor movement (with precision low-speed gain)
 * - 1-finger tap -> PrimaryClick
 * - 1-finger double-tap & drag (or tap-hold) -> BeginDrag / MovePointer / EndDrag
 * - 2-finger tap -> SecondaryClick
 * - 2-finger vertical/horizontal glide -> VerticalScroll / HorizontalStep with staggered-liftoff cooldown
 */
@Suppress("TooManyFunctions")
class LaptopTrackpadGestureEngine {
    var phase: TrackpadGesturePhase = TrackpadGesturePhase.IDLE
        private set

    private var activeId: Long = 0L
    private var downX: Float = 0f
    private var downY: Float = 0f
    private var prevX: Float = 0f
    private var prevY: Float = 0f
    private var downTimeMs: Long = 0L
    private var maxTravelFromDown: Float = 0f

    private var lastTapUpTimeMs: Long = Long.MIN_VALUE
    private var lastTapUpX: Float = 0f
    private var lastTapUpY: Float = 0f

    private var pairFirstId: Long = 0L
    private var pairSecondId: Long = 0L
    private var centroidDownX: Float = 0f
    private var centroidDownY: Float = 0f
    private var prevCentroidX: Float = 0f
    private var prevCentroidY: Float = 0f
    private var twoFingerDownTimeMs: Long = 0L
    private var twoFingerMaxTravel: Float = 0f
    private var twoFingerTapStillEligible: Boolean = false
    private var cooldownOriginX: Float = 0f
    private var cooldownOriginY: Float = 0f
    private var carryX: Float = 0f
    private var carryY: Float = 0f

    val isWaitingForHoldDrag: Boolean
        get() = phase == TrackpadGesturePhase.SINGLE_POTENTIAL_TAP_DRAG

    val remainingHoldTimeoutMs: Long
        get() = if (phase == TrackpadGesturePhase.SINGLE_POTENTIAL_TAP_DRAG) TAP_DRAG_HOLD_MS else 0L

    fun startGesture(
        pointers: List<TrackpadPointerSample>,
        eventTimeMs: Long,
        dragLockActive: Boolean
    ): List<TrackpadGestureAction> {
        when {
            pointers.isEmpty() -> Unit
            pointers.size >= 2 -> {
                lastTapUpTimeMs = Long.MIN_VALUE
                enterTwoFingerUndecided(pointers[0], pointers[1], eventTimeMs)
            }
            else -> beginSingleGesture(pointers[0], eventTimeMs, dragLockActive)
        }
        return emptyList()
    }

    private fun beginSingleGesture(p: TrackpadPointerSample, eventTimeMs: Long, dragLockActive: Boolean) {
        activeId = p.id
        downX = p.xDp
        downY = p.yDp
        prevX = p.xDp
        prevY = p.yDp
        downTimeMs = eventTimeMs
        maxTravelFromDown = 0f
        val inDoubleTapWindow = !dragLockActive &&
            lastTapUpTimeMs != Long.MIN_VALUE &&
            eventTimeMs >= lastTapUpTimeMs &&
            (eventTimeMs - lastTapUpTimeMs) <= DOUBLE_TAP_WINDOW_MS &&
            hypot(p.xDp - lastTapUpX, p.yDp - lastTapUpY) <= DOUBLE_TAP_SLOP_DP
        phase = if (inDoubleTapWindow) {
            TrackpadGesturePhase.SINGLE_POTENTIAL_TAP_DRAG
        } else {
            TrackpadGesturePhase.SINGLE_UNDECIDED
        }
    }

    fun updatePointers(
        pointers: List<TrackpadPointerSample>,
        eventTimeMs: Long,
        dragLockActive: Boolean
    ): List<TrackpadGestureAction> = if (pointers.isEmpty()) {
        handleAllPointersUp(eventTimeMs, dragLockActive)
    } else {
        when (phase) {
            TrackpadGesturePhase.IDLE -> startGesture(pointers, eventTimeMs, dragLockActive)
            TrackpadGesturePhase.SINGLE_UNDECIDED,
            TrackpadGesturePhase.SINGLE_POTENTIAL_TAP_DRAG,
            TrackpadGesturePhase.SINGLE_POINTER_MOVING -> handleSinglePhaseUpdate(pointers, eventTimeMs)
            TrackpadGesturePhase.SINGLE_TAP_DRAGGING -> handleDraggingPhaseUpdate(pointers)
            TrackpadGesturePhase.TWO_FINGER_UNDECIDED,
            TrackpadGesturePhase.TWO_FINGER_SCROLLING -> handleTwoFingerPhaseUpdate(pointers)
            TrackpadGesturePhase.TWO_FINGER_COOLDOWN -> handleCooldownPhaseUpdate(pointers)
        }
    }

    fun onHoldTimeout(): List<TrackpadGestureAction> {
        if (phase != TrackpadGesturePhase.SINGLE_POTENTIAL_TAP_DRAG) return emptyList()
        lastTapUpTimeMs = Long.MIN_VALUE
        phase = TrackpadGesturePhase.SINGLE_TAP_DRAGGING
        return listOf(TrackpadGestureAction.BeginDrag)
    }

    fun cancelGesture(): List<TrackpadGestureAction> {
        val wasDragging = phase == TrackpadGesturePhase.SINGLE_TAP_DRAGGING
        resetTransientState()
        lastTapUpTimeMs = Long.MIN_VALUE
        return if (wasDragging) listOf(TrackpadGestureAction.EndDrag(cancel = true)) else emptyList()
    }

    private fun handleSinglePhaseUpdate(
        pointers: List<TrackpadPointerSample>,
        eventTimeMs: Long
    ): List<TrackpadGestureAction> {
        if (pointers.size >= 2) {
            lastTapUpTimeMs = Long.MIN_VALUE
            enterTwoFingerUndecided(pointers[0], pointers[1], eventTimeMs)
            return emptyList()
        }
        val p = findOrAdoptActivePointer(pointers)
        val dx = p.xDp - prevX
        val dy = p.yDp - prevY
        prevX = p.xDp
        prevY = p.yDp

        val dist = hypot(p.xDp - downX, p.yDp - downY)
        maxTravelFromDown = max(maxTravelFromDown, dist)

        return when (phase) {
            TrackpadGesturePhase.SINGLE_UNDECIDED -> {
                if (dist > POINTER_MOVE_SLOP_DP) {
                    lastTapUpTimeMs = Long.MIN_VALUE
                    phase = TrackpadGesturePhase.SINGLE_POINTER_MOVING
                    emitMoveDelta(p.xDp - downX, p.yDp - downY)
                } else {
                    emptyList()
                }
            }
            TrackpadGesturePhase.SINGLE_POTENTIAL_TAP_DRAG -> {
                if (dist > POINTER_MOVE_SLOP_DP) {
                    lastTapUpTimeMs = Long.MIN_VALUE
                    phase = TrackpadGesturePhase.SINGLE_TAP_DRAGGING
                    buildList {
                        add(TrackpadGestureAction.BeginDrag)
                        if (p.xDp - downX != 0f || p.yDp - downY != 0f) {
                            add(TrackpadGestureAction.MovePointer(p.xDp - downX, p.yDp - downY))
                        }
                    }
                } else {
                    emptyList()
                }
            }
            TrackpadGesturePhase.SINGLE_POINTER_MOVING -> emitMoveDelta(dx, dy)
            else -> emptyList()
        }
    }

    private fun handleDraggingPhaseUpdate(pointers: List<TrackpadPointerSample>): List<TrackpadGestureAction> {
        val p = findOrAdoptActivePointer(pointers)
        val dx = p.xDp - prevX
        val dy = p.yDp - prevY
        prevX = p.xDp
        prevY = p.yDp
        return emitMoveDelta(dx, dy)
    }

    private fun handleTwoFingerPhaseUpdate(pointers: List<TrackpadPointerSample>): List<TrackpadGestureAction> {
        val first = if (pointers.size >= 2) pointers.firstOrNull { it.id == pairFirstId } else null
        val second = if (pointers.size >= 2) pointers.firstOrNull { it.id == pairSecondId } else null
        return if (first == null || second == null) {
            val tapEligible = pointers.size < 2 && phase == TrackpadGesturePhase.TWO_FINGER_UNDECIDED
            enterTwoFingerCooldown(pointers[0], tapEligible)
            emptyList()
        } else {
            advanceTwoFingerCentroid(first, second)
        }
    }

    private fun enterTwoFingerCooldown(remaining: TrackpadPointerSample, tapEligible: Boolean) {
        twoFingerTapStillEligible = tapEligible
        cooldownOriginX = remaining.xDp
        cooldownOriginY = remaining.yDp
        phase = TrackpadGesturePhase.TWO_FINGER_COOLDOWN
    }

    private fun advanceTwoFingerCentroid(
        first: TrackpadPointerSample,
        second: TrackpadPointerSample
    ): List<TrackpadGestureAction> {
        val cx = (first.xDp + second.xDp) * 0.5f
        val cy = (first.yDp + second.yDp) * 0.5f
        val dx = cx - prevCentroidX
        val dy = cy - prevCentroidY
        prevCentroidX = cx
        prevCentroidY = cy
        val totalDist = hypot(cx - centroidDownX, cy - centroidDownY)
        twoFingerMaxTravel = max(twoFingerMaxTravel, totalDist)
        return when {
            phase == TrackpadGesturePhase.TWO_FINGER_UNDECIDED && totalDist <= POINTER_MOVE_SLOP_DP -> emptyList()
            phase == TrackpadGesturePhase.TWO_FINGER_UNDECIDED -> {
                phase = TrackpadGesturePhase.TWO_FINGER_SCROLLING
                twoFingerTapStillEligible = false
                lastTapUpTimeMs = Long.MIN_VALUE
                consumeTwoFingerScrollDelta(cx - centroidDownX, cy - centroidDownY)
            }
            else -> consumeTwoFingerScrollDelta(dx, dy)
        }
    }

    private fun handleCooldownPhaseUpdate(pointers: List<TrackpadPointerSample>): List<TrackpadGestureAction> {
        if (pointers.size >= 2) {
            twoFingerTapStillEligible = false
            return emptyList()
        }
        val p = pointers[0]
        val moved = hypot(p.xDp - cooldownOriginX, p.yDp - cooldownOriginY)
        if (moved > TAP_SLOP_DP) {
            twoFingerTapStillEligible = false
        }
        return emptyList()
    }

    private fun handleAllPointersUp(eventTimeMs: Long, dragLockActive: Boolean): List<TrackpadGestureAction> {
        val actions = when (phase) {
            TrackpadGesturePhase.SINGLE_UNDECIDED -> resolveSingleUndecidedUp(eventTimeMs, dragLockActive)
            TrackpadGesturePhase.SINGLE_POTENTIAL_TAP_DRAG -> resolvePotentialTapDragUp(eventTimeMs)
            TrackpadGesturePhase.SINGLE_TAP_DRAGGING -> {
                lastTapUpTimeMs = Long.MIN_VALUE
                listOf(TrackpadGestureAction.EndDrag(cancel = false))
            }
            TrackpadGesturePhase.TWO_FINGER_UNDECIDED -> resolveTwoFingerUp(eventTimeMs, eligible = true)
            TrackpadGesturePhase.TWO_FINGER_COOLDOWN -> resolveTwoFingerUp(eventTimeMs, twoFingerTapStillEligible)
            TrackpadGesturePhase.IDLE,
            TrackpadGesturePhase.SINGLE_POINTER_MOVING,
            TrackpadGesturePhase.TWO_FINGER_SCROLLING -> emptyList()
        }
        resetTransientState()
        return actions
    }

    private fun resolveSingleUndecidedUp(eventTimeMs: Long, dragLockActive: Boolean): List<TrackpadGestureAction> {
        val isTap = (eventTimeMs - downTimeMs) <= TAP_TIMEOUT_MS && maxTravelFromDown <= TAP_SLOP_DP
        if (!isTap) {
            lastTapUpTimeMs = Long.MIN_VALUE
            return emptyList()
        }
        if (!dragLockActive) {
            lastTapUpTimeMs = eventTimeMs
            lastTapUpX = downX
            lastTapUpY = downY
        } else {
            lastTapUpTimeMs = Long.MIN_VALUE
        }
        return listOf(TrackpadGestureAction.PrimaryClick)
    }

    private fun resolvePotentialTapDragUp(eventTimeMs: Long): List<TrackpadGestureAction> {
        lastTapUpTimeMs = Long.MIN_VALUE
        val isTap = (eventTimeMs - downTimeMs) <= TAP_TIMEOUT_MS && maxTravelFromDown <= TAP_SLOP_DP
        return if (isTap) listOf(TrackpadGestureAction.PrimaryClick) else emptyList()
    }

    private fun resolveTwoFingerUp(eventTimeMs: Long, eligible: Boolean): List<TrackpadGestureAction> {
        lastTapUpTimeMs = Long.MIN_VALUE
        val isTap = eligible &&
            (eventTimeMs - twoFingerDownTimeMs) <= TAP_TIMEOUT_MS &&
            twoFingerMaxTravel <= TAP_SLOP_DP
        return if (isTap) listOf(TrackpadGestureAction.SecondaryClick) else emptyList()
    }

    private fun enterTwoFingerUndecided(p0: TrackpadPointerSample, p1: TrackpadPointerSample, eventTimeMs: Long) {
        phase = TrackpadGesturePhase.TWO_FINGER_UNDECIDED
        pairFirstId = p0.id
        pairSecondId = p1.id
        val cx = (p0.xDp + p1.xDp) * 0.5f
        val cy = (p0.yDp + p1.yDp) * 0.5f
        centroidDownX = cx
        centroidDownY = cy
        prevCentroidX = cx
        prevCentroidY = cy
        twoFingerDownTimeMs = eventTimeMs
        twoFingerMaxTravel = 0f
        twoFingerTapStillEligible = true
        carryX = 0f
        carryY = 0f
    }

    private fun findOrAdoptActivePointer(pointers: List<TrackpadPointerSample>): TrackpadPointerSample {
        val exact = pointers.firstOrNull { it.id == activeId }
        if (exact != null) return exact
        val adopted = pointers[0]
        activeId = adopted.id
        prevX = adopted.xDp
        prevY = adopted.yDp
        return adopted
    }

    private fun consumeTwoFingerScrollDelta(dx: Float, dy: Float): List<TrackpadGestureAction> {
        if (dx == 0f && dy == 0f) return emptyList()
        return if (abs(dy) >= abs(dx)) {
            carryY += dy
            val steps = (carryY / TWO_FINGER_V_STEP_DP).toInt()
            if (steps == 0) {
                emptyList()
            } else {
                carryY -= steps * TWO_FINGER_V_STEP_DP
                val fast = abs(dy) > TWO_FINGER_V_STEP_DP * FAST_PAGE_VEL_MULT
                val scrollUp = steps > 0
                List(abs(steps).coerceAtMost(MAX_SCROLL_STEPS_PER_FRAME)) {
                    TrackpadGestureAction.VerticalScroll(scrollUp = scrollUp, fastPage = fast)
                }
            }
        } else {
            carryX += dx
            val steps = (carryX / TWO_FINGER_H_STEP_DP).toInt()
            if (steps == 0) {
                emptyList()
            } else {
                carryX -= steps * TWO_FINGER_H_STEP_DP
                val moveRight = steps > 0
                List(abs(steps).coerceAtMost(MAX_SCROLL_STEPS_PER_FRAME)) {
                    TrackpadGestureAction.HorizontalStep(moveRight = moveRight)
                }
            }
        }
    }

    private fun emitMoveDelta(dx: Float, dy: Float): List<TrackpadGestureAction> =
        if (dx == 0f && dy == 0f) emptyList() else listOf(TrackpadGestureAction.MovePointer(dx, dy))

    private fun resetTransientState() {
        phase = TrackpadGesturePhase.IDLE
        twoFingerTapStillEligible = false
        carryX = 0f
        carryY = 0f
    }

    companion object {
        const val TAP_TIMEOUT_MS = 240L
        const val DOUBLE_TAP_WINDOW_MS = 280L
        const val TAP_DRAG_HOLD_MS = 220L
        const val POINTER_MOVE_SLOP_DP = 4f
        const val TAP_SLOP_DP = 10f
        const val DOUBLE_TAP_SLOP_DP = 32f
        const val TWO_FINGER_V_STEP_DP = 22f
        const val TWO_FINGER_H_STEP_DP = 22f
        const val FAST_PAGE_VEL_MULT = 2.8f
        private const val MAX_SCROLL_STEPS_PER_FRAME = 4
    }
}
