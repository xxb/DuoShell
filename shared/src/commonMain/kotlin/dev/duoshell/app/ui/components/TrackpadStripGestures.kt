/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputScope
import dev.duoshell.app.feedback.DeckKeyFeedbackPort
import dev.duoshell.app.platform.MonotonicClock
import kotlin.math.abs
import kotlinx.coroutines.withTimeoutOrNull

internal class TrackpadFeedbackEnv(
    val platformHaptic: HapticFeedback,
    val hapticEnabledProvider: () -> Boolean,
    val hapticStrengthProvider: () -> Int,
    val feedbackProvider: () -> DeckKeyFeedbackPort?
)

internal class TrackpadCallbackEnv(
    val pointerBindingsProvider: () -> TrackpadPointerBindings?,
    val legacyVerticalProvider: () -> (Boolean, Boolean) -> Unit,
    val horizontalProvider: () -> (Boolean) -> Unit
)

internal class TrackpadGestureDispatchEnv(
    val densityProvider: () -> Float,
    val feedback: TrackpadFeedbackEnv,
    val callbacks: TrackpadCallbackEnv,
    val onTouchesChanged: (List<Offset>) -> Unit
)

internal suspend fun PointerInputScope.runTrackpadSurfaceGestures(
    engine: LaptopTrackpadGestureEngine,
    env: TrackpadGestureDispatchEnv
) {
    val bindings = env.callbacks.pointerBindingsProvider()
    if (bindings == null) {
        runLegacyTrackpadScrollGesture(env)
        return
    }
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        down.consume()
        val safeDensity = env.densityProvider().coerceAtLeast(0.5f)
        env.onTouchesChanged(listOf(down.position))

        val downSample = TrackpadPointerSample(
            down.id.value,
            down.position.x / safeDensity,
            down.position.y / safeDensity
        )
        val dragLocked = env.callbacks.pointerBindingsProvider()?.pointerController?.dragLockActive == true
        val startActions = engine.startGesture(listOf(downSample), down.uptimeMillis, dragLocked)
        dispatchTrackpadActions(startActions, env)

        val potentialHoldStartMs = if (engine.isWaitingForHoldDrag) MonotonicClock.nowMs() else 0L
        try {
            processTrackpadSurfaceLoop(engine, env, potentialHoldStartMs)
        } finally {
            env.onTouchesChanged(emptyList())
            if (engine.phase != TrackpadGesturePhase.IDLE) {
                dispatchTrackpadActions(engine.cancelGesture(), env)
            }
        }
    }
}

private suspend fun AwaitPointerEventScope.processTrackpadSurfaceLoop(
    engine: LaptopTrackpadGestureEngine,
    env: TrackpadGestureDispatchEnv,
    initialHoldStartMs: Long
) {
    var holdStartMs = initialHoldStartMs
    var active = true
    while (active) {
        val (stillPressed, nextHoldStartMs) = stepTrackpadSurfaceEvent(engine, env, holdStartMs)
        holdStartMs = nextHoldStartMs
        active = stillPressed
    }
}

private suspend fun AwaitPointerEventScope.stepTrackpadSurfaceEvent(
    engine: LaptopTrackpadGestureEngine,
    env: TrackpadGestureDispatchEnv,
    potentialHoldStartMs: Long
): Pair<Boolean, Long> {
    val event = if (engine.isWaitingForHoldDrag) {
        val remaining = (
            LaptopTrackpadGestureEngine.TAP_DRAG_HOLD_MS -
                (MonotonicClock.nowMs() - potentialHoldStartMs)
            ).coerceAtLeast(1L)
        val timedEvent = withTimeoutOrNull(remaining) { awaitPointerEvent() }
        if (timedEvent == null) {
            dispatchTrackpadActions(engine.onHoldTimeout(), env)
            return true to potentialHoldStartMs
        }
        timedEvent
    } else {
        awaitPointerEvent()
    }

    val pressed = event.changes.filter { it.pressed }
    event.changes.forEach { it.consume() }
    env.onTouchesChanged(pressed.map { it.position })

    val safeDensity = env.densityProvider().coerceAtLeast(0.5f)
    val samples = pressed.map {
        TrackpadPointerSample(it.id.value, it.position.x / safeDensity, it.position.y / safeDensity)
    }
    val eventTimeMs = event.changes.maxOfOrNull { it.uptimeMillis } ?: MonotonicClock.nowMs()
    val dragLocked = env.callbacks.pointerBindingsProvider()?.pointerController?.dragLockActive == true
    val wasWaiting = engine.isWaitingForHoldDrag
    val actions = engine.updatePointers(samples, eventTimeMs, dragLocked)
    val nextHoldStartMs = if (!wasWaiting && engine.isWaitingForHoldDrag) {
        MonotonicClock.nowMs()
    } else {
        potentialHoldStartMs
    }
    dispatchTrackpadActions(actions, env)
    return pressed.isNotEmpty() to nextHoldStartMs
}

private fun dispatchTrackpadActions(actions: List<TrackpadGestureAction>, env: TrackpadGestureDispatchEnv) {
    if (actions.isEmpty()) return
    val bindings = env.callbacks.pointerBindingsProvider()
    val feedback = env.feedback

    for (action in actions) {
        when (action) {
            is TrackpadGestureAction.MovePointer -> bindings?.onMovePointer?.invoke(action.dxDp, action.dyDp)
            TrackpadGestureAction.PrimaryClick -> {
                triggerTrackpadHaptic(feedback)
                bindings?.onPrimaryClick?.invoke()
            }
            TrackpadGestureAction.SecondaryClick -> {
                triggerTrackpadHaptic(feedback)
                bindings?.onSecondaryClick?.invoke()
            }
            TrackpadGestureAction.BeginDrag -> {
                triggerTrackpadHaptic(feedback)
                bindings?.onBeginDrag?.invoke(false)
            }
            is TrackpadGestureAction.EndDrag -> bindings?.onEndDrag?.invoke(action.cancel, false)
            is TrackpadGestureAction.VerticalScroll -> {
                triggerTrackpadHaptic(feedback)
                if (bindings != null) {
                    bindings.onTwoFingerVerticalScroll(action.scrollUp, action.fastPage)
                } else {
                    env.callbacks.legacyVerticalProvider().invoke(action.scrollUp, action.fastPage)
                }
            }
            is TrackpadGestureAction.HorizontalStep -> {
                triggerTrackpadHaptic(feedback)
                env.callbacks.horizontalProvider().invoke(action.moveRight)
            }
        }
    }
}

private suspend fun PointerInputScope.runLegacyTrackpadScrollGesture(env: TrackpadGestureDispatchEnv) {
    val safeDensity = env.densityProvider().coerceAtLeast(0.5f)
    val vStepPx = 26f * safeDensity
    val hStepPx = 22f * safeDensity
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        down.consume()
        env.onTouchesChanged(listOf(down.position))
        var prev = down.position
        var carryY = 0f
        var carryX = 0f
        try {
            do {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.pressed }
                if (change != null) {
                    change.consume()
                    val delta = change.position - prev
                    prev = change.position
                    env.onTouchesChanged(listOf(change.position))
                    if (abs(delta.y) >= abs(delta.x)) {
                        carryY += delta.y
                        val steps = (carryY / vStepPx).toInt()
                        if (steps != 0) {
                            carryY -= steps * vStepPx
                            triggerTrackpadHaptic(env.feedback)
                            env.callbacks.legacyVerticalProvider().invoke(steps > 0, abs(delta.y) > vStepPx * 2.8f)
                        }
                    } else {
                        carryX += delta.x
                        val steps = (carryX / hStepPx).toInt()
                        if (steps != 0) {
                            carryX -= steps * hStepPx
                            triggerTrackpadHaptic(env.feedback)
                            env.callbacks.horizontalProvider().invoke(steps > 0)
                        }
                    }
                }
            } while (event.changes.any { it.pressed })
        } finally {
            env.onTouchesChanged(emptyList())
        }
    }
}

internal fun triggerTrackpadHaptic(feedback: TrackpadFeedbackEnv) {
    val hapticEnabled = feedback.hapticEnabledProvider()
    val port = feedback.feedbackProvider()
    if (port != null) {
        port.onTrackpadTick(hapticEnabled, feedback.hapticStrengthProvider())
    } else if (hapticEnabled) {
        feedback.platformHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }
}
