/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import dev.duoshell.app.deck.KeySpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal class DeckGridPointerDriver(
    private val scope: CoroutineScope,
    private val activeMap: HashMap<PointerId, ActivePointerSession>,
    private val visuals: DeckGridVisualCollections,
    private val feedbackProvider: () -> DeckGridPointerFeedbackState,
    private val configProvider: () -> DeckGridPointerConfig,
    private val callbacksProvider: () -> DeckGridPointerCallbacks
) {
    private val gestures = DeckGridGestureProcessor(scope, visuals)

    fun handleDown(change: PointerInputChange, cell: HitCell) {
        val pid = change.id
        val config = configProvider()
        val callbacks = callbacksProvider()
        val feedback = feedbackProvider()
        change.consume()
        markCellPressed(cell.id, config.motion.pulseMotionAllowed)
        commitOverlappingSessions(pid, callbacks)
        reportAnchorAndStrike(cell, change.position, config, callbacks)
        dispatchKeyPressFeedback(cell.spec, feedback)

        val session = ActivePointerSession(pid, cell, change.position).apply {
            isDeferred = cell.spec.defersPrimaryToTapRelease(
                swipeUpEnabled = config.motion.swipeUpEnabled,
                spacebarScrubEnabled = config.motion.spacebarScrubEnabled,
                isChinesePreEditMode = config.ime.isChinesePreEditMode
            )
        }
        val listener = callbacks.lifecycle.keySessionListener
        if (listener != null) listener.onKeyDown(cell.spec, session) else callbacks.lifecycle.onKeyDown(cell.spec)
        if (cell.spec.repeatable) {
            session.repeatJob = launchRepeatJob(session, cell)
        }
        activeMap[pid] = session
    }

    fun handleMove(change: PointerInputChange) {
        val session = activeMap[change.id] ?: return
        val config = configProvider()
        val callbacks = callbacksProvider()
        val feedback = feedbackProvider()
        change.consume()
        if (gestures.canHandleSpacebarScrub(session, config)) {
            gestures.processSpacebarScrub(session, change.position, config, callbacks, feedback)
        }
        gestures.processFlickMove(session, change.position, config, callbacks, feedback)
    }

    fun handleUpOrCancel(change: PointerInputChange) {
        val session = activeMap.remove(change.id) ?: return
        val config = configProvider()
        val callbacks = callbacksProvider()
        val wasCancelled = change.isConsumed || session.scrubbing
        change.consume()
        session.repeatJob?.cancel()
        val cellId = session.cell.id
        val lockedFlick = session.lockedFlick
        if (activeMap.values.none { it.cell.id == cellId }) {
            gestures.releaseCellVisuals(cellId, lockedFlick, wasCancelled, config)
        }
        if (activeMap.values.none { it.cell.id == cellId && it.scrubbing }) {
            visuals.scrubbingCellIds.remove(cellId)
        }
        dispatchReleaseCallbacks(session, lockedFlick, wasCancelled, callbacks)
    }

    fun cancelAllActiveSessions() {
        val lifecycle = callbacksProvider().lifecycle
        val listener = lifecycle.keySessionListener
        for (session in activeMap.values) {
            session.repeatJob?.cancel()
            if (listener != null) {
                listener.onKeyUp(session.cell.spec, true, session)
            } else {
                lifecycle.onKeyUp(session.cell.spec, true)
            }
        }
        activeMap.clear()
        visuals.pressedCellIds.clear()
        visuals.scrubbingCellIds.clear()
        visuals.strikePulses.clear()
        visuals.flickProgresses.clear()
        visuals.flickReleaseSprings.clear()
        visuals.eink.einkHoldTokens.clear()
        visuals.eink.einkLockedFlicks.clear()
    }

    private fun markCellPressed(cellId: Int, pulseMotionAllowed: Boolean) {
        if (!visuals.pressedCellIds.contains(cellId)) {
            visuals.pressedCellIds.add(cellId)
        }
        visuals.eink.einkHoldTokens.remove(cellId)
        visuals.eink.einkLockedFlicks.remove(cellId)
        visuals.flickReleaseSprings.remove(cellId)
        visuals.flickProgresses.remove(cellId)
        recordKeyStrikePulse(
            pulses = visuals.strikePulses,
            cellId = cellId,
            durationNs = KeyStrikePulsePhysics.STRIKE_PULSE_DURATION_NS,
            intensityBoost = 1.0f,
            motionAllowed = pulseMotionAllowed
        )
    }

    private fun commitOverlappingSessions(incomingPid: PointerId, callbacks: DeckGridPointerCallbacks) {
        for (existing in activeMap.values) {
            if (existing.pointerId != incomingPid) {
                commitOverlappingSession(existing, callbacks)
            }
        }
    }

    private fun reportAnchorAndStrike(
        cell: HitCell,
        position: Offset,
        config: DeckGridPointerConfig,
        callbacks: DeckGridPointerCallbacks
    ) {
        val clampedLocalX = position.x.coerceIn(cell.rect.left, cell.rect.right)
        val blendedLocalX = cell.rect.center.x * 0.65f + clampedLocalX * 0.35f
        val rootBase = config.canvasPosInRoot
        callbacks.flick.onKeyStrikeAnchor?.invoke(
            KeyStrikeAnchorReport(
                anchorRootX = rootBase.x + blendedLocalX,
                keyTopRootY = rootBase.y + cell.rect.top,
                keyBottomRootY = rootBase.y + cell.rect.bottom
            )
        )
        callbacks.flick.onStrikeContact?.invoke()
    }

    private fun dispatchKeyPressFeedback(spec: KeySpec, feedback: DeckGridPointerFeedbackState) {
        val port = feedback.feedbackPort
        if (port != null) {
            port.onKeyPress(
                spec = spec,
                hapticEnabled = feedback.haptic.enabled,
                hapticStrength = feedback.haptic.strength,
                soundEnabled = feedback.sound.enabled,
                soundVolume = feedback.sound.volume,
                soundStyle = feedback.sound.style,
                bandConfig = feedback.sound.bandConfig
            )
        } else if (feedback.haptic.enabled) {
            feedback.platformHaptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    private fun launchRepeatJob(session: ActivePointerSession, cell: HitCell) = scope.launch {
        delay(310L)
        while (isActive && canContinueRepeat(session)) {
            if (!session.flickPreviewActive) {
                session.repeatStarted = true
                val cfg = configProvider()
                val cb = callbacksProvider()
                val fb = feedbackProvider()
                cb.flick.onKeyStrikeAnchor?.invoke(
                    KeyStrikeAnchorReport(
                        anchorRootX = cfg.canvasPosInRoot.x + cell.rect.center.x,
                        keyTopRootY = cfg.canvasPosInRoot.y + cell.rect.top,
                        keyBottomRootY = cfg.canvasPosInRoot.y + cell.rect.bottom
                    )
                )
                fb.feedbackPort?.onKeyRepeat(
                    spec = cell.spec,
                    hapticEnabled = fb.haptic.enabled,
                    hapticStrength = fb.haptic.strength,
                    soundEnabled = fb.sound.enabled,
                    soundVolume = fb.sound.volume,
                    soundStyle = fb.sound.style,
                    bandConfig = fb.sound.bandConfig
                )
                val listener = cb.lifecycle.keySessionListener
                if (listener != null) {
                    listener.onKeyRepeat(cell.spec, session)
                } else {
                    cb.lifecycle.onKeyRepeat(cell.spec)
                }
            }
            delay(46L)
        }
    }

    private fun dispatchReleaseCallbacks(
        session: ActivePointerSession,
        lockedFlick: FlickDirection?,
        wasCancelled: Boolean,
        callbacks: DeckGridPointerCallbacks
    ) {
        val listener = callbacks.lifecycle.keySessionListener
        if (!wasCancelled && lockedFlick != null && !session.rolloverCommitted) {
            if (listener != null) {
                listener.onKeyFlick(session.cell.spec, lockedFlick, session)
                listener.onKeyUp(session.cell.spec, false, session)
            } else {
                callbacks.flick.onKeyFlick(session.cell.spec, lockedFlick)
                callbacks.lifecycle.onKeyUp(session.cell.spec, false)
            }
        } else if (listener != null) {
            listener.onKeyUp(session.cell.spec, wasCancelled, session)
        } else {
            callbacks.lifecycle.onKeyUp(session.cell.spec, wasCancelled)
        }
    }
}

private fun commitOverlappingSession(existing: ActivePointerSession, callbacks: DeckGridPointerCallbacks) {
    if (existing.cell.spec.action == "SPACE") {
        existing.rolloverCommitted = true
    }
    val existingLocked = existing.lockedFlick
    if (existingLocked != null && !existing.rolloverCommitted) {
        if (!existing.isDeferred) {
            val listener = callbacks.lifecycle.keySessionListener
            listener?.onKeyFlick(existing.cell.spec, existingLocked, existing)
                ?: callbacks.flick.onKeyFlick(existing.cell.spec, existingLocked)
        }
        existing.rolloverCommitted = true
    }
}

private fun canContinueRepeat(session: ActivePointerSession): Boolean =
    session.lockedFlick == null && !session.flickEverLocked && !session.scrubbing

@Composable
internal fun KeyStrikePulseEffect(
    strikePulses: SnapshotStateMap<Int, KeyStrikePulse>,
    flickReleaseSprings: SnapshotStateMap<Int, FlickSpringBack>,
    flickProgresses: SnapshotStateMap<Int, Float>,
    pulseMotionAllowed: Boolean
) {
    val hasActiveMotion = strikePulses.isNotEmpty() || flickReleaseSprings.isNotEmpty()
    val currentPulseMotionAllowed by rememberUpdatedState(pulseMotionAllowed)
    val currentPulseObserver by rememberUpdatedState(LocalKeyPulseCountObserver.current)
    LaunchedEffect(hasActiveMotion, pulseMotionAllowed) {
        if (!hasActiveMotion || !pulseMotionAllowed) {
            if (!pulseMotionAllowed) {
                strikePulses.clear()
                flickReleaseSprings.clear()
                flickProgresses.clear()
            }
            return@LaunchedEffect
        }
        var prevFrameNanos = -1L
        while ((strikePulses.isNotEmpty() || flickReleaseSprings.isNotEmpty()) && currentPulseMotionAllowed) {
            withFrameNanos { nowNanos ->
                val dtNs = if (prevFrameNanos < 0L) 0L else (nowNanos - prevFrameNanos).coerceAtLeast(0L)
                prevFrameNanos = nowNanos
                KeyStrikePulsePhysics.advancePulses(strikePulses, dtNs)
                KeyStrikePulsePhysics.advanceFlickSprings(flickReleaseSprings, flickProgresses, dtNs)
                currentPulseObserver?.invoke(strikePulses.size)
            }
        }
        if (!currentPulseMotionAllowed) {
            strikePulses.clear()
            flickReleaseSprings.clear()
            flickProgresses.clear()
        }
    }
}

@Suppress("LongParameterList")
@Composable
internal fun GamepadKeycapPulseEffect(
    gamepadFeedback: GamepadKeyFeedbackState?,
    hitCells: List<HitCell>,
    occluded: Boolean,
    occludedActions: Set<String>,
    gamepadPressedCellIds: MutableList<Int>,
    strikePulses: SnapshotStateMap<Int, KeyStrikePulse>,
    pulseMotionAllowed: Boolean
) {
    val seq = gamepadFeedback?.pulseSeq ?: 0L
    val currentHitCells by rememberUpdatedState(hitCells)
    val currentOccluded by rememberUpdatedState(occluded)
    val currentOccludedActions by rememberUpdatedState(occludedActions)
    val currentPulseMotionAllowed by rememberUpdatedState(pulseMotionAllowed)
    LaunchedEffect(gamepadFeedback, seq) {
        val action = gamepadFeedback?.pulsedAction
        val shouldSkip = seq == 0L || action == null || currentOccluded || action in currentOccludedActions
        if (shouldSkip) {
            gamepadPressedCellIds.clear()
            return@LaunchedEffect
        }
        val matchedIds = currentHitCells.filter { it.spec.action == action }.map { it.id }
        gamepadPressedCellIds.clear()
        if (matchedIds.isEmpty()) return@LaunchedEffect
        gamepadPressedCellIds.addAll(matchedIds)
        matchedIds.forEach { cellId ->
            recordKeyStrikePulse(strikePulses, cellId, 260_000_000L, 1.35f, currentPulseMotionAllowed)
        }
        delay(150L)
        gamepadPressedCellIds.removeAll(matchedIds.toSet())
    }
}
