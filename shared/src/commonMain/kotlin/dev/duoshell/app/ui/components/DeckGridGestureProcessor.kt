/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.runtime.Stable
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.feedback.BandInstrumentConfig
import dev.duoshell.app.feedback.DeckKeyFeedbackPort
import dev.duoshell.app.feedback.KeySoundStyle
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Stable
internal data class DeckGridHapticConfig(
    val enabled: Boolean,
    val strength: Int
)

@Stable
internal data class DeckGridSoundConfig(
    val enabled: Boolean,
    val volume: Float,
    val style: KeySoundStyle,
    val bandConfig: BandInstrumentConfig
)

@Stable
internal class DeckGridPointerFeedbackState(
    val haptic: DeckGridHapticConfig,
    val sound: DeckGridSoundConfig,
    val feedbackPort: DeckKeyFeedbackPort?,
    val platformHaptics: HapticFeedback
)

@Stable
internal data class DeckGridGestureThresholds(
    val deadzonePx: Float,
    val swipeThresholdPx: Float,
    val scrubThresholdPx: Float
)

@Stable
internal data class DeckGridImeContext(
    val isChineseQwertyMode: Boolean,
    val chineseQwertySwipeDownEnglish: Boolean,
    val isChinesePreEditMode: Boolean,
    val hasChinesePreEdit: Boolean
)

@Stable
internal data class DeckGridMotionFlags(
    val swipeUpEnabled: Boolean,
    val invertFlickDirection: Boolean,
    val spacebarScrubEnabled: Boolean,
    val pulseMotionAllowed: Boolean,
    val einkFeedbackAllowed: Boolean
)

@Stable
internal class DeckGridPointerConfig(
    val thresholds: DeckGridGestureThresholds,
    val ime: DeckGridImeContext,
    val motion: DeckGridMotionFlags,
    val canvasPosInRoot: Offset
)

@Stable
internal data class DeckGridKeyLifecycleCallbacks(
    val onKeyDown: (KeySpec) -> Unit,
    val onKeyUp: (KeySpec, Boolean) -> Unit,
    val onKeyRepeat: (KeySpec) -> Unit,
    val onCancelDeferredKey: (KeySpec) -> Boolean,
    val keySessionListener: MultiTouchKeySessionListener?
)

@Stable
internal data class DeckGridFlickCallbacks(
    val onKeyFlickPreviewChanged: (KeySpec, FlickDirection?) -> Unit,
    val onKeyFlick: (KeySpec, FlickDirection) -> Unit,
    val onHorizontalStep: (Boolean) -> Unit,
    val onStrikeContact: (() -> Unit)?,
    val onKeyStrikeAnchor: ((KeyStrikeAnchorReport) -> Unit)?
)

@Stable
internal class DeckGridPointerCallbacks(
    val lifecycle: DeckGridKeyLifecycleCallbacks,
    val flick: DeckGridFlickCallbacks
)

internal class DeckGridEinkVisualState(
    val einkHoldTokens: SnapshotStateMap<Int, Int>,
    val einkLockedFlicks: SnapshotStateMap<Int, FlickDirection>,
    val nextEinkHoldToken: () -> Int
)

internal class DeckGridVisualCollections(
    val pressedCellIds: MutableList<Int>,
    val scrubbingCellIds: MutableList<Int>,
    val strikePulses: SnapshotStateMap<Int, KeyStrikePulse>,
    val flickProgresses: SnapshotStateMap<Int, Float>,
    val flickReleaseSprings: SnapshotStateMap<Int, FlickSpringBack>,
    val eink: DeckGridEinkVisualState
)

/**
 * Handles spacebar cursor scrub, bidirectional flick tracking, visual updates, and release cleanup
 * for [DeckGridPointerDriver].
 */
internal class DeckGridGestureProcessor(
    private val scope: CoroutineScope,
    private val visuals: DeckGridVisualCollections
) {
    fun canHandleSpacebarScrub(session: ActivePointerSession, config: DeckGridPointerConfig): Boolean {
        val isUncommittedSpace = session.cell.spec.action == "SPACE" &&
            config.motion.spacebarScrubEnabled &&
            !session.rolloverCommitted &&
            !session.repeatStarted
        return isUncommittedSpace &&
            !session.flickPreviewActive &&
            session.lockedFlick == null &&
            !session.flickEverLocked
    }

    fun processSpacebarScrub(
        session: ActivePointerSession,
        position: Offset,
        config: DeckGridPointerConfig,
        callbacks: DeckGridPointerCallbacks,
        feedback: DeckGridPointerFeedbackState
    ) {
        if (!session.scrubbing) {
            tryBeginSpacebarScrub(session, position, config.thresholds.scrubThresholdPx, callbacks)
        }
        if (session.scrubbing) {
            emitScrubSteps(session, position.x, config.thresholds.scrubThresholdPx, callbacks, feedback)
        }
    }

    private fun tryBeginSpacebarScrub(
        session: ActivePointerSession,
        position: Offset,
        scrubThresholdPx: Float,
        callbacks: DeckGridPointerCallbacks
    ) {
        val dx = position.x - session.downPos.x
        val dy = position.y - session.downPos.y
        if (abs(dx) < scrubThresholdPx || abs(dx) <= abs(dy) * 1.3f) return
        session.repeatJob?.cancel()
        val cancelledDeferred = callbacks.lifecycle.keySessionListener
            ?.cancelPendingDeferredKey(session.cell.spec, session)
            ?: callbacks.lifecycle.onCancelDeferredKey(session.cell.spec)
        if (!cancelledDeferred) {
            session.rolloverCommitted = true
            return
        }
        session.scrubbing = true
        session.scrubAnchorX = session.downPos.x
        if (!visuals.scrubbingCellIds.contains(session.cell.id)) {
            visuals.scrubbingCellIds.add(session.cell.id)
        }
    }

    private fun emitScrubSteps(
        session: ActivePointerSession,
        posX: Float,
        thresholdPx: Float,
        callbacks: DeckGridPointerCallbacks,
        feedback: DeckGridPointerFeedbackState
    ) {
        var deltaX = posX - session.scrubAnchorX
        while (abs(deltaX) >= thresholdPx) {
            val forward = deltaX > 0f
            session.scrubAnchorX += if (forward) thresholdPx else -thresholdPx
            deltaX += if (forward) -thresholdPx else thresholdPx
            val port = feedback.feedbackPort
            if (port != null) {
                port.onTrackpadTick(feedback.haptic.enabled, feedback.haptic.strength)
            } else if (feedback.haptic.enabled) {
                feedback.platformHaptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            callbacks.flick.onHorizontalStep(forward)
        }
    }

    fun processFlickMove(
        session: ActivePointerSession,
        position: Offset,
        config: DeckGridPointerConfig,
        callbacks: DeckGridPointerCallbacks,
        feedback: DeckGridPointerFeedbackState
    ) {
        val spec = session.cell.spec
        val effectiveDownAction = spec.effectiveSwipeDownAction(
            isChineseQwertyMode = config.ime.isChineseQwertyMode,
            chineseSwipeDownEnglishEnabled = config.ime.chineseQwertySwipeDownEnglish,
            hasChinesePreEdit = config.ime.hasChinesePreEdit
        )
        val canFlick = spec.swipeUpAction.isNotEmpty() || effectiveDownAction.isNotEmpty()
        val eligible = config.motion.swipeUpEnabled && !session.scrubbing && !session.repeatStarted &&
            !session.rolloverCommitted && canFlick
        if (!eligible) return

        val keyHeightPx = session.cell.rect.height
        val eval = FlickGesturePhysics.evaluateMove(
            dxPx = position.x - session.downPos.x,
            dyPx = position.y - session.downPos.y,
            deadzonePx = FlickGesturePhysics.resolveEffectiveDeadzonePx(config.thresholds.deadzonePx, keyHeightPx),
            thresholdPx = FlickGesturePhysics.resolveEffectiveThresholdPx(
                config.thresholds.swipeThresholdPx,
                keyHeightPx
            ),
            hasUpAction = spec.swipeUpAction.isNotEmpty(),
            hasDownAction = effectiveDownAction.isNotEmpty(),
            invertDirection = config.motion.invertFlickDirection,
            currentLocked = session.lockedFlick,
            flickEverLocked = session.flickEverLocked
        )
        session.flickPreviewActive = eval.previewDirection != null
        session.lockedFlick = eval.lockedDirection
        session.flickEverLocked = eval.flickEverLocked
        updateFlickVisualState(session.cell.id, eval, config)
        notifyFlickLockTransition(session, eval, effectiveDownAction, config, callbacks, feedback)
    }

    private fun updateFlickVisualState(cellId: Int, eval: FlickDragEvaluation, config: DeckGridPointerConfig) {
        if (config.motion.pulseMotionAllowed) {
            if (abs(eval.visualProgress) > 0.001f) {
                visuals.flickProgresses[cellId] = eval.visualProgress
            } else {
                visuals.flickProgresses.remove(cellId)
            }
            visuals.eink.einkLockedFlicks.remove(cellId)
            return
        }
        if (visuals.flickProgresses.isNotEmpty()) visuals.flickProgresses.clear()
        val binaryDir = if (config.motion.einkFeedbackAllowed) {
            resolveBinaryEinkFlickDirection(eval.lockedDirection, eval.visualProgress)
        } else {
            null
        }
        if (binaryDir != null) {
            visuals.eink.einkLockedFlicks[cellId] = binaryDir
        } else {
            visuals.eink.einkLockedFlicks.remove(cellId)
        }
    }

    @Suppress("LongParameterList")
    private fun notifyFlickLockTransition(
        session: ActivePointerSession,
        eval: FlickDragEvaluation,
        effectiveDownAction: String,
        config: DeckGridPointerConfig,
        callbacks: DeckGridPointerCallbacks,
        feedback: DeckGridPointerFeedbackState
    ) {
        val spec = session.cell.spec
        val listener = callbacks.lifecycle.keySessionListener
        if (eval.didNewlyLock) {
            session.repeatJob?.cancel()
            recordKeyStrikePulse(
                pulses = visuals.strikePulses,
                cellId = session.cell.id,
                durationNs = KeyStrikePulsePhysics.SWIPE_UP_PULSE_DURATION_NS,
                intensityBoost = 1.25f,
                motionAllowed = config.motion.pulseMotionAllowed
            )
            emitFlickFeedback(spec, eval.lockedDirection, effectiveDownAction, feedback)
            listener?.onKeyFlickPreviewChanged(spec, eval.lockedDirection, session)
                ?: callbacks.flick.onKeyFlickPreviewChanged(spec, eval.lockedDirection)
        } else if (eval.didUnlockFlick) {
            listener?.onKeyFlickPreviewChanged(spec, null, session)
                ?: callbacks.flick.onKeyFlickPreviewChanged(spec, null)
        }
    }

    private fun emitFlickFeedback(
        spec: KeySpec,
        lockedDirection: FlickDirection?,
        effectiveDownAction: String,
        feedback: DeckGridPointerFeedbackState
    ) {
        val port = feedback.feedbackPort
        if (port != null) {
            val effectiveAction = if (lockedDirection == FlickDirection.DOWN) effectiveDownAction else spec.swipeUpAction
            port.onFlickOrSelect(
                hapticEnabled = feedback.haptic.enabled,
                hapticStrength = feedback.haptic.strength,
                soundEnabled = feedback.sound.enabled,
                soundVolume = feedback.sound.volume,
                soundStyle = feedback.sound.style,
                spec = spec,
                effectiveAction = effectiveAction,
                bandConfig = feedback.sound.bandConfig
            )
        } else if (feedback.haptic.enabled) {
            feedback.platformHaptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    fun releaseCellVisuals(
        cellId: Int,
        lockedFlick: FlickDirection?,
        wasCancelled: Boolean,
        config: DeckGridPointerConfig
    ) {
        visuals.pressedCellIds.remove(cellId)
        startFlickSpringBackIfNeeded(
            cellId,
            visuals.flickProgresses,
            visuals.flickReleaseSprings,
            config.motion.pulseMotionAllowed
        )
        if (wasCancelled) {
            visuals.eink.einkHoldTokens.remove(cellId)
            visuals.eink.einkLockedFlicks.remove(cellId)
            return
        }
        recordKeyStrikePulse(
            pulses = visuals.strikePulses,
            cellId = cellId,
            durationNs = KeyStrikePulsePhysics.RELEASE_PULSE_DURATION_NS,
            intensityBoost = 0.92f,
            motionAllowed = config.motion.pulseMotionAllowed
        )
        if (!config.motion.einkFeedbackAllowed) {
            visuals.eink.einkLockedFlicks.remove(cellId)
            return
        }
        if (lockedFlick != null) {
            visuals.eink.einkLockedFlicks[cellId] = lockedFlick
        } else {
            visuals.eink.einkLockedFlicks.remove(cellId)
        }
        val holdToken = beginEinkHoldToken(visuals.eink.einkHoldTokens, cellId, visuals.eink.nextEinkHoldToken())
        scope.launch {
            delay(EINK_KEY_HOLD_DURATION_MS)
            finishEinkHoldToken(visuals.eink.einkHoldTokens, cellId, holdToken, visuals.eink.einkLockedFlicks)
        }
    }
}

private fun startFlickSpringBackIfNeeded(
    cellId: Int,
    flickProgresses: SnapshotStateMap<Int, Float>,
    flickReleaseSprings: SnapshotStateMap<Int, FlickSpringBack>,
    motionAllowed: Boolean
) {
    val cur = flickProgresses[cellId] ?: return
    if (!motionAllowed || abs(cur) <= 0.02f) {
        flickReleaseSprings.remove(cellId)
        flickProgresses.remove(cellId)
        return
    }
    flickReleaseSprings[cellId] = FlickSpringBack(startProgress = cur)
}
