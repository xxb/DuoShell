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

/**
 * Raw frame sample from the physical controller left analog stick and HAT D-pad axes.
 */
data class LeftStickSample(
    val axisX: Float,
    val axisY: Float,
    val hatX: Float = 0f,
    val hatY: Float = 0f,
    val flatX: Float = 0f,
    val flatY: Float = 0f
)

/**
 * Raw frame sample from the physical controller right analog stick (`Z`/`RZ` or `RX`/`RY`).
 */
data class RightStickSample(
    val axisX: Float,
    val axisY: Float,
    val hatX: Float = 0f,
    val hatY: Float = 0f,
    val flatX: Float = 0f,
    val flatY: Float = 0f
)

/**
 * Unified snapshot of analog controller axes (left stick, right stick, and analog triggers).
 */
data class ControllerMotionSample(
    val left: LeftStickSample,
    val right: RightStickSample,
    val lTrigger: Float = 0f,
    val rTrigger: Float = 0f
)

/**
 * Vertical terminal scroll burst generated from left-stick deflection.
 */
data class AnalogScrollStep(
    val scrollUp: Boolean,
    val steps: Int
)

/**
 * Discrete one-shot IME candidate panel action triggered by left-stick deflection
 * when pre-edit composition is active.
 */
enum class LeftStickCandidateAction {
    EXPAND,
    COLLAPSE,
    MOVE_LEFT,
    MOVE_RIGHT
}

/**
 * Outcome of processing a left-stick motion sample: whether the OS event should be consumed
 * (preventing synthetic DPAD synthesis), any immediate initial scroll step, and any one-shot
 * IME candidate expand/collapse action.
 */
data class LeftStickSampleResult(
    val consumeEvent: Boolean,
    val immediateStep: AnalogScrollStep?,
    val candidateAction: LeftStickCandidateAction? = null
)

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
 * Stateful deadzone, response curve, and frame-rate-independent scroll accumulator for the
 * physical handheld controller left analog stick (`AXIS_Y`).
 */
enum class LeftStickTmuxWindowDirection {
    PREVIOUS,
    NEXT
}

private enum class LeftStickAxisLock {
    NONE,
    VERTICAL_SCROLL,
    HORIZONTAL_TMUX
}

class GamepadLeftStickScrollState {
    private var activeAxisY: Float = 0f
    private var activeScrollUp: Boolean? = null
    private var wasStickEngaged: Boolean = false
    private var holdElapsedSec: Float = 0f
    private var stepAccumulator: Float = 0f
    private var axisLock: LeftStickAxisLock = LeftStickAxisLock.NONE
    private var activeHorizontalDir: LeftStickTmuxWindowDirection? = null
    private var horizontalHoldElapsedSec: Float = 0f
    private var horizontalFiredDuringHold: Boolean = false
    private var candidateFiredDuringHold: Boolean = false
    private var lastImeCandidateMode: Boolean = false
    private var snapbackCooldownUntilMs: Long = Long.MIN_VALUE
    private var lastAxisX: Float = 0f
    private var lastAxisY: Float = 0f

    val isScrolling: Boolean
        get() = activeScrollUp != null

    val hasActiveMotion: Boolean
        get() = isScrolling || (activeHorizontalDir != null && !horizontalFiredDuringHold)

    fun onSample(
        sample: LeftStickSample,
        enabled: Boolean,
        nowMs: Long = 0L,
        imeCandidateMode: Boolean = false,
        horizontalCandidateNav: Boolean = false
    ): LeftStickSampleResult {
        if (!enabled) {
            reset()
            return LeftStickSampleResult(consumeEvent = false, immediateStep = null)
        }
        lastImeCandidateMode = imeCandidateMode
        val hatActive = abs(sample.hatX) >= HAT_ACTIVE_THRESHOLD || abs(sample.hatY) >= HAT_ACTIVE_THRESHOLD
        lastAxisX = if (hatActive) 0f else sample.axisX.coerceIn(-1f, 1f)
        lastAxisY = if (hatActive) 0f else sample.axisY.coerceIn(-1f, 1f)
        val effectiveDeadY = maxOf(DEADZONE, abs(sample.flatY).coerceAtMost(0.45f))
        val effectiveDeadX = maxOf(DEADZONE, abs(sample.flatX).coerceAtMost(0.45f))
        val recenterY = maxOf(RECENTER_DEADZONE, effectiveDeadY - RECENTER_HYSTERESIS)
        val recenterX = maxOf(RECENTER_DEADZONE, effectiveDeadX - RECENTER_HYSTERESIS)
        val recentered = !hatActive && abs(sample.axisX) <= recenterX && abs(sample.axisY) <= recenterY
        val stickEngagedNow = !hatActive && (abs(sample.axisY) > effectiveDeadY || abs(sample.axisX) > effectiveDeadX)

        val useHorizontalCandidate = imeCandidateMode && horizontalCandidateNav
        updateCandidateHoldReset(
            hatActive = hatActive,
            sample = sample,
            recenterX = recenterX,
            recenterY = recenterY,
            includeHorizontal = useHorizontalCandidate
        )
        updateAxisLockOnSample(
            hatActive = hatActive,
            recentered = recentered,
            sample = sample,
            effectiveDeadY = effectiveDeadY,
            nowMs = nowMs
        )
        val (immediateStep, candidateAction) = processVerticalChannel(
            hatActive = hatActive,
            sample = sample,
            effectiveDeadY = effectiveDeadY,
            imeCandidateMode = imeCandidateMode,
            horizontalCandidateNav = useHorizontalCandidate
        )
        if (useHorizontalCandidate) {
            activeHorizontalDir = null
            horizontalHoldElapsedSec = 0f
        } else {
            updateHorizontalTmuxFromSample(hatActive = hatActive, sample = sample)
        }

        val consume = !hatActive && (stickEngagedNow || wasStickEngaged)
        wasStickEngaged = stickEngagedNow
        return LeftStickSampleResult(
            consumeEvent = consume,
            immediateStep = immediateStep,
            candidateAction = candidateAction
        )
    }

    private fun updateCandidateHoldReset(
        hatActive: Boolean,
        sample: LeftStickSample,
        recenterX: Float,
        recenterY: Float,
        includeHorizontal: Boolean
    ) {
        val cleared = hatActive ||
            (abs(sample.axisY) <= recenterY && (!includeHorizontal || abs(sample.axisX) <= recenterX))
        if (cleared) {
            candidateFiredDuringHold = false
        }
    }

    private fun updateAxisLockOnSample(
        hatActive: Boolean,
        recentered: Boolean,
        sample: LeftStickSample,
        effectiveDeadY: Float,
        nowMs: Long
    ) {
        if (hatActive || recentered) {
            onStickReleasedOrCentered(nowMs)
        } else {
            updateAxisLockFromSample(sample = sample, effectiveDeadY = effectiveDeadY, nowMs = nowMs)
        }
    }

    private fun processVerticalChannel(
        hatActive: Boolean,
        sample: LeftStickSample,
        effectiveDeadY: Float,
        imeCandidateMode: Boolean,
        horizontalCandidateNav: Boolean
    ): Pair<AnalogScrollStep?, LeftStickCandidateAction?> {
        if (imeCandidateMode) {
            clearVerticalScrollState()
            return null to resolveCandidateActionFromSample(
                hatActive = hatActive,
                sample = sample,
                horizontalCandidateNav = horizontalCandidateNav
            )
        }
        val step = updateVerticalScrollFromSample(
            hatActive = hatActive,
            axisY = sample.axisY,
            effectiveDeadY = effectiveDeadY
        )
        return step to null
    }

    fun advanceHorizontalTmux(dtSeconds: Float): LeftStickTmuxWindowDirection? {
        val dir = activeHorizontalDir ?: return null
        if (horizontalFiredDuringHold || axisLock != LeftStickAxisLock.HORIZONTAL_TMUX) return null
        val safeDt = minOf(dtSeconds.coerceAtLeast(0f), MAX_DT_SECONDS)
        horizontalHoldElapsedSec += safeDt
        if (horizontalHoldElapsedSec < HORIZONTAL_HOLD_DELAY_SEC) return null
        horizontalFiredDuringHold = true
        activeHorizontalDir = null
        horizontalHoldElapsedSec = 0f
        return dir
    }

    fun buildRadarSnapshot(nowMs: Long): GamepadStickRadarSnapshot? {
        if (!wasStickEngaged || isScrolling || horizontalFiredDuringHold) return null
        if (lastImeCandidateMode && candidateFiredDuringHold) return null
        val (status, progress, target) = when {
            activeHorizontalDir != null -> Triple(
                StickRadarZoneStatus.DWELLING,
                (horizontalHoldElapsedSec / HORIZONTAL_HOLD_DELAY_SEC).coerceIn(0f, 1f),
                if (activeHorizontalDir == LeftStickTmuxWindowDirection.PREVIOUS) "^b p" else "^b n"
            )
            axisLock == LeftStickAxisLock.VERTICAL_SCROLL -> {
                val insideCandidateCone = lastImeCandidateMode &&
                    abs(lastAxisY) >= abs(lastAxisX) * VERTICAL_CONE_RATIO
                if (insideCandidateCone) {
                    Triple(StickRadarZoneStatus.OUT_OF_ZONE, 0f, "")
                } else {
                    Triple(StickRadarZoneStatus.AXIS_LOCKED_OUT, 0f, "")
                }
            }
            nowMs < snapbackCooldownUntilMs && abs(lastAxisX) >= HORIZONTAL_TRIGGER_THRESHOLD ->
                Triple(StickRadarZoneStatus.COOLDOWN, 0f, "")
            else -> Triple(StickRadarZoneStatus.OUT_OF_ZONE, 0f, "")
        }
        return GamepadStickRadarSnapshot(
            side = StickRadarSide.LEFT,
            axisX = lastAxisX,
            axisY = lastAxisY,
            status = status,
            dwellProgress = progress,
            targetLabel = target
        )
    }

    private fun onStickReleasedOrCentered(nowMs: Long) {
        if (horizontalFiredDuringHold) {
            snapbackCooldownUntilMs = nowMs + HORIZONTAL_SNAPBACK_COOLDOWN_MS
        }
        horizontalFiredDuringHold = false
        activeHorizontalDir = null
        horizontalHoldElapsedSec = 0f
        axisLock = LeftStickAxisLock.NONE
    }

    private fun updateAxisLockFromSample(sample: LeftStickSample, effectiveDeadY: Float, nowMs: Long) {
        if (axisLock != LeftStickAxisLock.NONE) return
        val absX = abs(sample.axisX)
        val absY = abs(sample.axisY)
        val verticalQualifies = absY > effectiveDeadY && absY >= absX * VERTICAL_CONE_RATIO
        val horizontalQualifies = nowMs >= snapbackCooldownUntilMs &&
            absX >= HORIZONTAL_TRIGGER_THRESHOLD &&
            absX >= absY * HORIZONTAL_CONE_RATIO
        when {
            verticalQualifies -> axisLock = LeftStickAxisLock.VERTICAL_SCROLL
            horizontalQualifies -> axisLock = LeftStickAxisLock.HORIZONTAL_TMUX
        }
    }

    private fun clearVerticalScrollState() {
        activeAxisY = 0f
        activeScrollUp = null
        holdElapsedSec = 0f
        stepAccumulator = 0f
    }

    private fun resolveCandidateActionFromSample(
        hatActive: Boolean,
        sample: LeftStickSample,
        horizontalCandidateNav: Boolean
    ): LeftStickCandidateAction? {
        if (hatActive || candidateFiredDuringHold) {
            return null
        }
        val absX = abs(sample.axisX)
        val absY = abs(sample.axisY)
        if (horizontalCandidateNav &&
            absX >= CANDIDATE_TRIGGER_THRESHOLD &&
            absX >= absY * VERTICAL_CONE_RATIO
        ) {
            candidateFiredDuringHold = true
            return if (sample.axisX < 0f) {
                LeftStickCandidateAction.MOVE_LEFT
            } else {
                LeftStickCandidateAction.MOVE_RIGHT
            }
        }
        if (axisLock == LeftStickAxisLock.HORIZONTAL_TMUX) {
            return null
        }
        if (absY < CANDIDATE_TRIGGER_THRESHOLD || absY < absX * VERTICAL_CONE_RATIO) {
            return null
        }
        candidateFiredDuringHold = true
        return if (sample.axisY > 0f) {
            LeftStickCandidateAction.EXPAND
        } else {
            LeftStickCandidateAction.COLLAPSE
        }
    }

    private fun updateVerticalScrollFromSample(
        hatActive: Boolean,
        axisY: Float,
        effectiveDeadY: Float
    ): AnalogScrollStep? {
        if (hatActive || axisLock != LeftStickAxisLock.VERTICAL_SCROLL || abs(axisY) <= effectiveDeadY) {
            clearVerticalScrollState()
            return null
        }
        val nextScrollUp = axisY < 0f
        activeAxisY = axisY.coerceIn(-1f, 1f)
        if (activeScrollUp == nextScrollUp) return null
        activeScrollUp = nextScrollUp
        holdElapsedSec = 0f
        stepAccumulator = 0f
        return AnalogScrollStep(scrollUp = nextScrollUp, steps = 1)
    }

    private fun updateHorizontalTmuxFromSample(hatActive: Boolean, sample: LeftStickSample) {
        val absX = abs(sample.axisX)
        val absY = abs(sample.axisY)
        val qualifies = !hatActive &&
            axisLock == LeftStickAxisLock.HORIZONTAL_TMUX &&
            !horizontalFiredDuringHold &&
            absX >= HORIZONTAL_TRIGGER_THRESHOLD &&
            absX >= absY * HORIZONTAL_CONE_RATIO
        if (!qualifies) {
            activeHorizontalDir = null
            horizontalHoldElapsedSec = 0f
            return
        }
        val nextDir = if (sample.axisX < 0f) {
            LeftStickTmuxWindowDirection.PREVIOUS
        } else {
            LeftStickTmuxWindowDirection.NEXT
        }
        if (activeHorizontalDir != nextDir) {
            activeHorizontalDir = nextDir
            horizontalHoldElapsedSec = 0f
        }
    }

    fun advance(dtSeconds: Float, remoteWheelActive: Boolean, l1Turbo: Boolean): AnalogScrollStep? {
        val scrollUp = activeScrollUp ?: return null
        val clampedDt = dtSeconds.coerceIn(0f, MAX_DT_SECONDS)
        if (clampedDt <= 0f) return null

        holdElapsedSec += clampedDt
        if (holdElapsedSec < INITIAL_HOLD_DELAY_SEC) return null

        val norm = ((abs(activeAxisY) - DEADZONE) / (1f - DEADZONE)).coerceIn(0f, 1f)
        val curve = norm * norm
        val baseRate = if (remoteWheelActive) {
            REMOTE_MIN_TICKS_PER_SEC + (REMOTE_MAX_TICKS_PER_SEC - REMOTE_MIN_TICKS_PER_SEC) * curve
        } else {
            LOCAL_MIN_LINES_PER_SEC + (LOCAL_MAX_LINES_PER_SEC - LOCAL_MIN_LINES_PER_SEC) * curve
        }
        val effectiveRate = if (l1Turbo) baseRate * L1_TURBO_MULTIPLIER else baseRate
        stepAccumulator += effectiveRate * clampedDt

        val wholeSteps = stepAccumulator.toInt()
        if (wholeSteps <= 0) return null
        stepAccumulator -= wholeSteps.toFloat()

        val maxBurst = if (remoteWheelActive) 2 else 6
        return AnalogScrollStep(scrollUp = scrollUp, steps = wholeSteps.coerceAtMost(maxBurst))
    }

    fun reset() {
        clearVerticalScrollState()
        wasStickEngaged = false
        axisLock = LeftStickAxisLock.NONE
        activeHorizontalDir = null
        horizontalHoldElapsedSec = 0f
        horizontalFiredDuringHold = false
        candidateFiredDuringHold = false
        lastImeCandidateMode = false
        snapbackCooldownUntilMs = Long.MIN_VALUE
        lastAxisX = 0f
        lastAxisY = 0f
    }

    companion object {
        const val DEADZONE = 0.22f
        const val RECENTER_DEADZONE = 0.18f
        const val RECENTER_HYSTERESIS = 0.04f
        const val CANDIDATE_TRIGGER_THRESHOLD = 0.55f
        const val HAT_ACTIVE_THRESHOLD = 0.50f
        const val VERTICAL_CONE_RATIO = 1.25f
        const val HORIZONTAL_TRIGGER_THRESHOLD = 0.68f
        const val HORIZONTAL_CONE_RATIO = 1.70f
        const val HORIZONTAL_HOLD_DELAY_SEC = 0.06f
        const val HORIZONTAL_SNAPBACK_COOLDOWN_MS = 160L
        const val INITIAL_HOLD_DELAY_SEC = 0.11f
        const val MAX_DT_SECONDS = 0.10f
        const val LOCAL_MIN_LINES_PER_SEC = 4.0f
        const val LOCAL_MAX_LINES_PER_SEC = 42.0f
        const val REMOTE_MIN_TICKS_PER_SEC = 2.5f
        const val REMOTE_MAX_TICKS_PER_SEC = 15.0f
        const val L1_TURBO_MULTIPLIER = 2.5f
    }
}

/**
 * Guidance telemetry emitted when either physical analog stick is pushed without yet triggering its target action.
 */
enum class StickRadarSide {
    LEFT,
    RIGHT
}

enum class StickRadarZoneStatus {
    OUT_OF_ZONE,
    DWELLING,
    AXIS_LOCKED_OUT,
    COOLDOWN
}

data class GamepadStickRadarSnapshot(
    val side: StickRadarSide,
    val axisX: Float,
    val axisY: Float,
    val status: StickRadarZoneStatus,
    val dwellProgress: Float = 0f,
    val targetLabel: String = ""
)

/**
 * Discrete one-shot Utility Board module cycling direction triggered by horizontal right-stick dwell.
 */
enum class RightStickModuleDirection {
    PREVIOUS,
    NEXT
}

private enum class RightStickAxisLock {
    NONE,
    VERTICAL_ZOOM,
    HORIZONTAL_MODULE
}

/**
 * Ergonomic right analog stick state binding `Z`/`RZ` or `RX`/`RY` vertical axis to stepped
 * terminal font size adjustment (`1sp` increments with soft release hysteresis) and optional
 * horizontal axis-locked Utility Board module cycling.
 */
class GamepadRightStickZoomState {
    private var zoomDirectionDelta: Int = 0
    private var holdElapsedSec: Float = 0f
    private var emittedFirstStep: Boolean = false
    private var repeatAccumulatorSec: Float = 0f
    private var wasStickEngaged: Boolean = false
    private var axisLock: RightStickAxisLock = RightStickAxisLock.NONE
    private var activeHorizontalDir: RightStickModuleDirection? = null
    private var horizontalHoldElapsedSec: Float = 0f
    private var horizontalFiredDuringHold: Boolean = false
    private var snapbackCooldownUntilMs: Long = Long.MIN_VALUE
    private var allowHorizontalModuleSwitchActive: Boolean = false
    private var lastAxisX: Float = 0f
    private var lastAxisY: Float = 0f

    val isZooming: Boolean
        get() = zoomDirectionDelta != 0

    val hasActiveMotion: Boolean
        get() = isZooming || (activeHorizontalDir != null && !horizontalFiredDuringHold)

    fun onSample(
        sample: RightStickSample,
        enabled: Boolean,
        allowHorizontalModuleSwitch: Boolean = false,
        nowMs: Long = 0L
    ): Boolean {
        if (!enabled) {
            reset()
            return false
        }
        allowHorizontalModuleSwitchActive = allowHorizontalModuleSwitch
        val hatActive = abs(sample.hatX) >= HAT_ACTIVE_THRESHOLD || abs(sample.hatY) >= HAT_ACTIVE_THRESHOLD
        val consumeDeadY = maxOf(ENGAGE_CONSUME_DEADZONE, abs(sample.flatY).coerceAtMost(0.45f))
        val consumeDeadX = maxOf(ENGAGE_CONSUME_DEADZONE, abs(sample.flatX).coerceAtMost(0.45f))
        val recenterY = maxOf(RECENTER_DEADZONE, consumeDeadY - RECENTER_HYSTERESIS)
        val recenterX = maxOf(RECENTER_DEADZONE, consumeDeadX - RECENTER_HYSTERESIS)
        val recentered = !hatActive && abs(sample.axisX) <= recenterX && abs(sample.axisY) <= recenterY
        val stickEngagedNow = !hatActive && (abs(sample.axisY) > consumeDeadY || abs(sample.axisX) > consumeDeadX)
        lastAxisX = if (hatActive) 0f else sample.axisX.coerceIn(-1f, 1f)
        lastAxisY = if (hatActive) 0f else sample.axisY.coerceIn(-1f, 1f)

        updateAxisLockState(
            hatActive = hatActive,
            recentered = recentered,
            sample = sample,
            allowHorizontalModuleSwitch = allowHorizontalModuleSwitch,
            nowMs = nowMs
        )
        updateZoomDirectionState(hatActive = hatActive, sample = sample)
        updateHorizontalModuleFromSample(
            hatActive = hatActive,
            sample = sample,
            allowHorizontalModuleSwitch = allowHorizontalModuleSwitch
        )

        val consume = !hatActive && (stickEngagedNow || wasStickEngaged)
        wasStickEngaged = stickEngagedNow
        return consume
    }

    private fun updateAxisLockState(
        hatActive: Boolean,
        recentered: Boolean,
        sample: RightStickSample,
        allowHorizontalModuleSwitch: Boolean,
        nowMs: Long
    ) {
        if (hatActive || recentered) {
            onStickReleasedOrCentered(nowMs)
        } else {
            updateAxisLockFromSample(
                sample = sample,
                allowHorizontalModuleSwitch = allowHorizontalModuleSwitch,
                nowMs = nowMs
            )
        }
    }

    private fun updateZoomDirectionState(hatActive: Boolean, sample: RightStickSample) {
        val nextDelta = if (axisLock == RightStickAxisLock.HORIZONTAL_MODULE) {
            0
        } else {
            resolveZoomDelta(sample, hatActive)
        }
        if (nextDelta != zoomDirectionDelta) {
            zoomDirectionDelta = nextDelta
            holdElapsedSec = 0f
            emittedFirstStep = false
            repeatAccumulatorSec = 0f
        }
    }

    private fun onStickReleasedOrCentered(nowMs: Long) {
        if (horizontalFiredDuringHold) {
            snapbackCooldownUntilMs = nowMs + HORIZONTAL_SNAPBACK_COOLDOWN_MS
        }
        horizontalFiredDuringHold = false
        activeHorizontalDir = null
        horizontalHoldElapsedSec = 0f
        axisLock = RightStickAxisLock.NONE
    }

    private fun updateAxisLockFromSample(sample: RightStickSample, allowHorizontalModuleSwitch: Boolean, nowMs: Long) {
        if (axisLock != RightStickAxisLock.NONE) return
        val verticalDelta = resolveZoomDelta(sample, hatActive = false)
        val absX = abs(sample.axisX)
        val absY = abs(sample.axisY)
        val horizontalQualifies = allowHorizontalModuleSwitch &&
            nowMs >= snapbackCooldownUntilMs &&
            absX >= HORIZONTAL_TRIGGER_THRESHOLD &&
            absX >= absY * HORIZONTAL_CONE_RATIO
        when {
            verticalDelta != 0 -> axisLock = RightStickAxisLock.VERTICAL_ZOOM
            horizontalQualifies -> axisLock = RightStickAxisLock.HORIZONTAL_MODULE
        }
    }

    private fun resolveZoomDelta(sample: RightStickSample, hatActive: Boolean): Int {
        if (hatActive) return 0
        val enterDeadY = maxOf(DEADZONE, abs(sample.flatY).coerceAtMost(0.65f))
        val keepDeadY = maxOf(RELEASE_DEADZONE, enterDeadY - RELEASE_HYSTERESIS)
        val activeThresholdY = if (zoomDirectionDelta != 0) keepDeadY else enterDeadY
        val inVerticalCone = abs(sample.axisY) > activeThresholdY &&
            abs(sample.axisY) >= abs(sample.axisX) * VERTICAL_CONE_RATIO
        return if (inVerticalCone) (if (sample.axisY < 0f) 1 else -1) else 0
    }

    private fun updateHorizontalModuleFromSample(
        hatActive: Boolean,
        sample: RightStickSample,
        allowHorizontalModuleSwitch: Boolean
    ) {
        val absX = abs(sample.axisX)
        val absY = abs(sample.axisY)
        val qualifies = allowHorizontalModuleSwitch &&
            !hatActive &&
            axisLock == RightStickAxisLock.HORIZONTAL_MODULE &&
            !horizontalFiredDuringHold &&
            absX >= HORIZONTAL_TRIGGER_THRESHOLD &&
            absX >= absY * HORIZONTAL_CONE_RATIO
        if (!qualifies) {
            activeHorizontalDir = null
            horizontalHoldElapsedSec = 0f
            return
        }
        val nextDir = if (sample.axisX < 0f) {
            RightStickModuleDirection.PREVIOUS
        } else {
            RightStickModuleDirection.NEXT
        }
        if (activeHorizontalDir != nextDir) {
            activeHorizontalDir = nextDir
            horizontalHoldElapsedSec = 0f
        }
    }

    fun advance(dtSeconds: Float): Int {
        val dir = zoomDirectionDelta
        if (dir == 0) return 0
        val clampedDt = dtSeconds.coerceIn(0f, MAX_DT_SECONDS)
        if (clampedDt <= 0f) return 0

        if (!emittedFirstStep) {
            holdElapsedSec += clampedDt
            if (holdElapsedSec < INITIAL_HOLD_DELAY_SEC) return 0
            emittedFirstStep = true
            repeatAccumulatorSec = 0f
            return dir
        }

        repeatAccumulatorSec += clampedDt
        if (repeatAccumulatorSec >= REPEAT_INTERVAL_SEC) {
            repeatAccumulatorSec -= REPEAT_INTERVAL_SEC
            return dir
        }
        return 0
    }

    fun advanceHorizontalModule(dtSeconds: Float): RightStickModuleDirection? {
        val dir = activeHorizontalDir ?: return null
        if (horizontalFiredDuringHold || axisLock != RightStickAxisLock.HORIZONTAL_MODULE) return null
        val safeDt = minOf(dtSeconds.coerceAtLeast(0f), MAX_DT_SECONDS)
        horizontalHoldElapsedSec += safeDt
        if (horizontalHoldElapsedSec < HORIZONTAL_HOLD_DELAY_SEC) return null
        horizontalFiredDuringHold = true
        activeHorizontalDir = null
        horizontalHoldElapsedSec = 0f
        return dir
    }

    fun buildRadarSnapshot(nowMs: Long = 0L): GamepadStickRadarSnapshot? {
        if (!wasStickEngaged || emittedFirstStep || horizontalFiredDuringHold) return null
        val (status, progress, target) = resolveRadarState(nowMs)
        return GamepadStickRadarSnapshot(
            side = StickRadarSide.RIGHT,
            axisX = lastAxisX,
            axisY = lastAxisY,
            status = status,
            dwellProgress = progress,
            targetLabel = target
        )
    }

    private fun resolveRadarState(nowMs: Long): Triple<StickRadarZoneStatus, Float, String> {
        activeHorizontalDir?.let { dir ->
            val progress = (horizontalHoldElapsedSec / HORIZONTAL_HOLD_DELAY_SEC).coerceIn(0f, 1f)
            val label = if (dir == RightStickModuleDirection.PREVIOUS) "R←" else "R→"
            return Triple(StickRadarZoneStatus.DWELLING, progress, label)
        }
        if (zoomDirectionDelta != 0) {
            val progress = (holdElapsedSec / INITIAL_HOLD_DELAY_SEC).coerceIn(0f, 1f)
            val label = if (zoomDirectionDelta > 0) "Aa+" else "Aa-"
            return Triple(StickRadarZoneStatus.DWELLING, progress, label)
        }
        if (isRightAxisLockedOut()) {
            return Triple(StickRadarZoneStatus.AXIS_LOCKED_OUT, 0f, "")
        }
        if (isHorizontalCooldownActive(nowMs)) {
            return Triple(StickRadarZoneStatus.COOLDOWN, 0f, "")
        }
        return Triple(StickRadarZoneStatus.OUT_OF_ZONE, 0f, "")
    }

    private fun isRightAxisLockedOut(): Boolean {
        val horizontalBlocked = axisLock == RightStickAxisLock.VERTICAL_ZOOM &&
            allowHorizontalModuleSwitchActive &&
            abs(lastAxisX) >= HORIZONTAL_TRIGGER_THRESHOLD
        val verticalBlocked = axisLock == RightStickAxisLock.HORIZONTAL_MODULE &&
            abs(lastAxisY) > DEADZONE
        return horizontalBlocked || verticalBlocked
    }

    private fun isHorizontalCooldownActive(nowMs: Long): Boolean = allowHorizontalModuleSwitchActive &&
        nowMs < snapbackCooldownUntilMs &&
        abs(lastAxisX) >= HORIZONTAL_TRIGGER_THRESHOLD

    fun reset() {
        zoomDirectionDelta = 0
        holdElapsedSec = 0f
        emittedFirstStep = false
        repeatAccumulatorSec = 0f
        wasStickEngaged = false
        axisLock = RightStickAxisLock.NONE
        activeHorizontalDir = null
        horizontalHoldElapsedSec = 0f
        horizontalFiredDuringHold = false
        snapbackCooldownUntilMs = Long.MIN_VALUE
        allowHorizontalModuleSwitchActive = false
        lastAxisX = 0f
        lastAxisY = 0f
    }

    companion object {
        const val DEADZONE = 0.48f
        const val RELEASE_DEADZONE = 0.36f
        const val RELEASE_HYSTERESIS = 0.12f
        const val VERTICAL_CONE_RATIO = 1.08f
        const val ENGAGE_CONSUME_DEADZONE = 0.22f
        const val RECENTER_DEADZONE = 0.18f
        const val RECENTER_HYSTERESIS = 0.04f
        const val HORIZONTAL_TRIGGER_THRESHOLD = 0.68f
        const val HORIZONTAL_CONE_RATIO = 1.70f
        const val HORIZONTAL_HOLD_DELAY_SEC = 0.06f
        const val HORIZONTAL_SNAPBACK_COOLDOWN_MS = 160L
        const val HAT_ACTIVE_THRESHOLD = 0.50f
        const val INITIAL_HOLD_DELAY_SEC = 0.055f
        const val REPEAT_INTERVAL_SEC = 0.22f
        const val MAX_DT_SECONDS = 0.10f
    }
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
