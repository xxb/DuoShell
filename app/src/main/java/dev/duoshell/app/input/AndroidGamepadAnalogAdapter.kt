/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.input

import android.view.InputDevice
import android.view.MotionEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs

fun isJoystickInputSource(source: Int): Boolean =
    (source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK

fun extractLeftStickSample(event: MotionEvent): LeftStickSample {
    val device = event.device
    val flatX = device?.getMotionRange(MotionEvent.AXIS_X, event.source)?.flat ?: 0f
    val flatY = device?.getMotionRange(MotionEvent.AXIS_Y, event.source)?.flat ?: 0f
    return LeftStickSample(
        axisX = event.getAxisValue(MotionEvent.AXIS_X),
        axisY = event.getAxisValue(MotionEvent.AXIS_Y),
        hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X),
        hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y),
        flatX = flatX,
        flatY = flatY
    )
}

fun extractControllerMotionSample(event: MotionEvent): ControllerMotionSample {
    val left = extractLeftStickSample(event)
    val device = event.device
    val rawZ = event.getAxisValue(MotionEvent.AXIS_Z)
    val rawRx = event.getAxisValue(MotionEvent.AXIS_RX)
    val (rightX, flatRx) = if (abs(rawZ) >= abs(rawRx)) {
        rawZ to (device?.getMotionRange(MotionEvent.AXIS_Z, event.source)?.flat ?: 0f)
    } else {
        rawRx to (device?.getMotionRange(MotionEvent.AXIS_RX, event.source)?.flat ?: 0f)
    }
    val rawRz = event.getAxisValue(MotionEvent.AXIS_RZ)
    val rawRy = event.getAxisValue(MotionEvent.AXIS_RY)
    val (rightY, flatRy) = if (abs(rawRz) >= abs(rawRy)) {
        rawRz to (device?.getMotionRange(MotionEvent.AXIS_RZ, event.source)?.flat ?: 0f)
    } else {
        rawRy to (device?.getMotionRange(MotionEvent.AXIS_RY, event.source)?.flat ?: 0f)
    }
    val lTrig = maxOf(
        event.getAxisValue(MotionEvent.AXIS_LTRIGGER),
        event.getAxisValue(MotionEvent.AXIS_BRAKE)
    ).coerceIn(0f, 1f)
    val rTrig = maxOf(
        event.getAxisValue(MotionEvent.AXIS_RTRIGGER),
        event.getAxisValue(MotionEvent.AXIS_GAS)
    ).coerceIn(0f, 1f)
    return ControllerMotionSample(
        left = left,
        right = RightStickSample(
            axisX = rightX,
            axisY = rightY,
            hatX = left.hatX,
            hatY = left.hatY,
            flatX = flatRx,
            flatY = flatRy
        ),
        lTrigger = lTrig,
        rTrigger = rTrig
    )
}

/**
 * Coordinates Activity `dispatchGenericMotionEvent` and key events with Compose state and IME/terminal dispatch.
 */
class GamepadStickScrollBridge {
    val stickState = GamepadLeftStickScrollState()
    val rightStickState = GamepadRightStickZoomState()
    val modifierState = GamepadModifierState()
    val dangerGuard = GamepadDangerActionGuard()

    @Volatile
    var enabled: Boolean = false

    @Volatile
    var radarEnabled: Boolean = true

    @Volatile
    var l1Held: Boolean = false

    @Volatile
    var imeCandidateMode: Boolean = false

    @Volatile
    var horizontalCandidateNav: Boolean = false

    @Volatile
    var allowRightStickModuleSwitch: Boolean = false

    var isScrolling: Boolean by mutableStateOf(false)

    var activeRadar: GamepadStickRadarSnapshot? by mutableStateOf(null)

    @Volatile
    var onRecordInteraction: (() -> Unit)? = null

    @Volatile
    var onHardwareCtrlChanged: ((Boolean) -> Unit)? = null

    @Volatile
    var onTriggerScroll: ((scrollUp: Boolean, fastPage: Boolean) -> Unit)? = null

    @Volatile
    var onCandidateAction: ((LeftStickCandidateAction) -> Unit)? = null

    fun refreshRadar(nowMs: Long) {
        activeRadar = if (!enabled || !radarEnabled) {
            null
        } else {
            stickState.buildRadarSnapshot(nowMs) ?: rightStickState.buildRadarSnapshot(nowMs)
        }
    }

    fun reset() {
        stickState.reset()
        rightStickState.reset()
        modifierState.reset()
        dangerGuard.reset()
        l1Held = false
        isScrolling = false
        activeRadar = null
        onHardwareCtrlChanged?.invoke(false)
    }
}
