/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import dev.duoshell.terminal.TerminalEmulator
import dev.duoshell.terminal.TerminalPointerController
import dev.duoshell.terminal.TerminalPointerDragMode
import kotlinx.coroutines.delay

@Stable
data class TrackpadPointerBindings(
    val pointerController: TerminalPointerController,
    val onMovePointer: (dxDp: Float, dyDp: Float) -> Unit,
    val onPrimaryClick: () -> Unit,
    val onSecondaryClick: () -> Unit,
    val onBeginDrag: (lock: Boolean) -> Unit,
    val onEndDrag: (cancel: Boolean, requireMovementForLocalCopy: Boolean) -> Unit,
    val onTwoFingerVerticalScroll: (scrollUp: Boolean, fastPage: Boolean) -> Unit
)

val LocalTrackpadPointerBindings = compositionLocalOf<TrackpadPointerBindings?> { null }

const val TRACKPAD_CLICK_BAR_MIN_HEIGHT_DP = 76f
private const val TRACKPAD_CLICK_BAR_HEIGHT_RATIO = 0.22f
private const val TRACKPAD_CLICK_BAR_MIN_BUTTON_DP = 34f
private const val TRACKPAD_CLICK_BAR_MAX_BUTTON_DP = 56f
private const val POINTER_IDLE_HIDE_DELAY_MS = 6_000L
private const val SELECTION_FLASH_HOLD_MS = 500L

@Composable
fun rememberSharedTerminalPointerController(activeSessionId: String?): TerminalPointerController {
    val terminalPointer = remember { TerminalPointerController() }
    LaunchedEffect(activeSessionId) {
        terminalPointer.onSessionChanged(activeSessionId)
    }
    LaunchedEffect(terminalPointer.lastPointerInteractionSeq, terminalPointer.dragMode) {
        if (terminalPointer.visible && terminalPointer.dragMode == TerminalPointerDragMode.NONE) {
            delay(POINTER_IDLE_HIDE_DELAY_MS)
            terminalPointer.hidePointerIfIdle()
        }
    }
    LaunchedEffect(terminalPointer.selectionFlashSeq) {
        if (terminalPointer.selectionFlashSeq > 0L && terminalPointer.dragMode == TerminalPointerDragMode.NONE) {
            delay(SELECTION_FLASH_HOLD_MS)
            terminalPointer.clearLocalSelection()
        }
    }
    return terminalPointer
}

fun resolveTrackpadClickBarHeightDp(containerHeightDp: Float): Float {
    if (!containerHeightDp.isFinite() || containerHeightDp < TRACKPAD_CLICK_BAR_MIN_HEIGHT_DP) return 0f
    return (containerHeightDp * TRACKPAD_CLICK_BAR_HEIGHT_RATIO)
        .coerceIn(TRACKPAD_CLICK_BAR_MIN_BUTTON_DP, TRACKPAD_CLICK_BAR_MAX_BUTTON_DP)
}

@Stable
data class TrackpadPointerTarget(
    val activeSessionIdProvider: () -> String?,
    val activeEmulatorProvider: () -> TerminalEmulator?
)

@Stable
data class TrackpadPointerHostCallbacks(
    val onMarkInteraction: () -> Unit,
    val onSendDirectInput: (ByteArray) -> Unit,
    val onCopyLocalText: (String) -> Unit,
    val onFallbackVerticalScroll: (scrollUp: Boolean, fastPage: Boolean) -> Unit
)

fun buildSharedTrackpadPointerBindings(
    pointerController: TerminalPointerController,
    target: TrackpadPointerTarget,
    callbacks: TrackpadPointerHostCallbacks
): TrackpadPointerBindings = TrackpadPointerBindings(
    pointerController = pointerController,
    onMovePointer = { dxDp, dyDp ->
        callbacks.onMarkInteraction()
        val sessionId = target.activeSessionIdProvider()
        val emulator = target.activeEmulatorProvider()
        if (emulator != null) {
            pointerController.moveByDp(dxDp, dyDp, emulator) { col1, row1 ->
                if (sessionId != null &&
                    pointerController.dragMode == TerminalPointerDragMode.REMOTE_MOUSE_DRAG &&
                    pointerController.isSameDragSession(sessionId)
                ) {
                    emulator.encodeMouseDragOrNull(col1, row1)?.let(callbacks.onSendDirectInput)
                }
            }
        }
    },
    onPrimaryClick = {
        callbacks.onMarkInteraction()
        val emulator = target.activeEmulatorProvider() ?: return@TrackpadPointerBindings
        pointerController.clickAtPointer(
            button = 0,
            emulator = emulator,
            sendRemoteBytes = callbacks.onSendDirectInput,
            onCopyLocalText = callbacks.onCopyLocalText
        )
    },
    onSecondaryClick = {
        callbacks.onMarkInteraction()
        val emulator = target.activeEmulatorProvider() ?: return@TrackpadPointerBindings
        pointerController.clickAtPointer(
            button = 2,
            emulator = emulator,
            sendRemoteBytes = callbacks.onSendDirectInput,
            onCopyLocalText = callbacks.onCopyLocalText
        )
    },
    onBeginDrag = { lock ->
        callbacks.onMarkInteraction()
        val sessionId = target.activeSessionIdProvider() ?: return@TrackpadPointerBindings
        val emulator = target.activeEmulatorProvider() ?: return@TrackpadPointerBindings
        pointerController.beginPointerDrag(
            sessionId = sessionId,
            emulator = emulator,
            sendRemoteBytes = callbacks.onSendDirectInput,
            lock = lock
        )
    },
    onEndDrag = { cancel, requireMovement ->
        callbacks.onMarkInteraction()
        val emulator = target.activeEmulatorProvider() ?: return@TrackpadPointerBindings
        pointerController.endPointerDrag(
            emulator = emulator,
            onCopyLocalText = callbacks.onCopyLocalText,
            cancel = cancel,
            requireMovementForLocalCopy = requireMovement
        )
    },
    onTwoFingerVerticalScroll = { scrollUp, fastPage ->
        callbacks.onMarkInteraction()
        val emulator = target.activeEmulatorProvider()
        val wheelSeq = if (!fastPage && emulator != null) {
            pointerController.encodePointerWheelOrNull(emulator, scrollUp)
        } else {
            null
        }
        if (wheelSeq != null) {
            callbacks.onSendDirectInput(wheelSeq)
        } else {
            callbacks.onFallbackVerticalScroll(scrollUp, fastPage)
        }
    }
)
