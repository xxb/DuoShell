/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ios

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.duoime.core.model.KeyboardPanel
import dev.duoime.core.sketch.SketchMode
import dev.duoime.embed.HostChrome
import dev.duoime.embed.KeyboardUiState
import dev.duoime.ui.sketch.SketchBoardState as DuoSketchBoardState
import dev.duoime.ui.sketch.SketchHostAction
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.AppSettingsRepository
import dev.duoshell.app.ui.applySketchSceneToTheaterSettings
import dev.duoshell.app.ui.components.IntegratedKeyboardMountContext
import dev.duoshell.app.ui.components.SketchHostStatus
import dev.duoshell.app.ui.components.SketchStatusCode
import dev.duoshell.app.ui.components.TheaterRotationBinding
import dev.duoshell.app.ui.components.TheaterSignalBus
import dev.duoshell.app.ui.components.WhiteboardInputOwner
import dev.duoshell.app.ui.components.WhiteboardSurfaceBindings
import dev.duoshell.app.ui.components.buildPhysicsSceneFromDuoBoard
import dev.duoshell.app.ui.components.encodeSketchPhysicsScene
import dev.duoshell.app.ui.components.isIntegratedKeyboardSurfaceMounted
import dev.duoshell.app.ui.components.rememberUnifiedShapeSnappedHandler
import dev.duoshell.app.ui.components.resolveWhiteboardInputOwner
import dev.duoshell.app.ui.i18n.LocalAppStrings
import kotlinx.coroutines.delay

internal const val IOS_WHITEBOARD_STATUS_AUTO_CLEAR_MS = 2_600L

@Stable
internal class IosWhiteboardHostState(
    val boardState: DuoSketchBoardState,
    private val settingsRepo: AppSettingsRepository,
    private val theaterSignals: TheaterSignalBus,
    private val onMarkInteraction: () -> Unit
) {
    var expandedModalOpen by mutableStateOf(false)
    var hostStatus by mutableStateOf<SketchHostStatus?>(null)
        private set
    private var statusSeq: Long = 0L

    private fun showStatus(code: SketchStatusCode, fallbackMessage: String, isError: Boolean) {
        boardState.clearStatus()
        statusSeq += 1L
        hostStatus = SketchHostStatus(
            code = code,
            fallbackMessage = fallbackMessage,
            isError = isError,
            seq = statusSeq
        )
    }

    internal fun clearStatus() {
        hostStatus = null
    }

    fun clearBackground() {
        onMarkInteraction()
        if (!boardState.hasBackgroundImage) return
        boardState.setBackgroundBitmap(null)
        showStatus(SketchStatusCode.CLEARED_BACKGROUND, "Background cleared", isError = false)
    }

    fun exportPngBytes(pngBytes: ByteArray) {
        if (pngBytes.isEmpty()) return
        copyPngBytesToIosPasteboard(pngBytes)
        showStatus(SketchStatusCode.CLIPBOARD_PNG_COPIED, "PNG copied to clipboard", isError = false)
    }

    fun sendToTheater(switchSlot: (() -> Unit)? = null) {
        onMarkInteraction()
        val scene = buildPhysicsSceneFromDuoBoard(boardState)
        if (scene == null) {
            showStatus(SketchStatusCode.THEATER_SCENE_EMPTY, "Draw on the whiteboard first", isError = true)
            return
        }
        val sceneJson = encodeSketchPhysicsScene(scene)
        settingsRepo.update { current ->
            applySketchSceneToTheaterSettings(current, sceneJson, switchSlot == null)
        }
        switchSlot?.invoke()
        theaterSignals.notifyManualMatchupSelected()
        expandedModalOpen = false
        showStatus(SketchStatusCode.THEATER_SCENE_APPLIED, "Sent to Theater", isError = false)
    }

    fun toSurfaceBindings(): WhiteboardSurfaceBindings = WhiteboardSurfaceBindings(
        boardState = boardState,
        hostStatus = hostStatus,
        isBusy = false,
        onPasteImage = null,
        onPickBackgroundPhoto = null,
        onClearBackground = ::clearBackground,
        onPickFile = null,
        onExpandModal = {
            onMarkInteraction()
            expandedModalOpen = true
        },
        onExportPngBytes = ::exportPngBytes,
        onMarkInteraction = onMarkInteraction
    )
}

@Composable
internal fun rememberIosWhiteboardHostState(
    boardState: DuoSketchBoardState,
    settingsRepo: AppSettingsRepository,
    theaterSignals: TheaterSignalBus,
    onMarkInteraction: () -> Unit
): IosWhiteboardHostState {
    val state = remember(boardState, settingsRepo, theaterSignals, onMarkInteraction) {
        IosWhiteboardHostState(
            boardState = boardState,
            settingsRepo = settingsRepo,
            theaterSignals = theaterSignals,
            onMarkInteraction = onMarkInteraction
        )
    }
    LaunchedEffect(state.hostStatus?.seq) {
        if (state.hostStatus != null) {
            delay(IOS_WHITEBOARD_STATUS_AUTO_CLEAR_MS)
            state.clearStatus()
        }
    }
    return state
}

@Composable
internal fun rememberIosTheaterRotationBinding(
    settings: AppSettings,
    layoutActions: IosDeckLayoutActions
): TheaterRotationBinding = remember(
    settings.theaterRotationMode,
    settings.theaterRotationSeconds,
    layoutActions
) {
    TheaterRotationBinding(
        mode = settings.theaterRotationMode,
        intervalSeconds = settings.theaterRotationSeconds,
        onSelectMode = { mode -> layoutActions.onSelectTheaterRotationMode(mode, null) },
        onSelectModePinned = { mode, displayed -> layoutActions.onSelectTheaterRotationMode(mode, displayed) }
    )
}

internal fun resolveIosWhiteboardInputOwner(
    ctx: IntegratedKeyboardMountContext,
    duoUiState: KeyboardUiState?,
    modalOpen: Boolean
): WhiteboardInputOwner {
    val derived = duoUiState?.derived
    val keyboardOnWhiteboard = isIntegratedKeyboardSurfaceMounted(ctx) &&
        derived?.panel == KeyboardPanel.SKETCH &&
        derived.sketchMode == SketchMode.WHITEBOARD
    return resolveWhiteboardInputOwner(
        modalOpen = modalOpen,
        integratedKeyboardOnWhiteboard = keyboardOnWhiteboard
    )
}

@Composable
internal fun rememberIosEffectiveHostChrome(
    baseChrome: HostChrome,
    whiteboardHost: IosWhiteboardHostState,
    inputOwner: WhiteboardInputOwner,
    inWhiteboardMode: Boolean,
    onMarkInteraction: () -> Unit
): HostChrome {
    val strings = LocalAppStrings.current
    val onShapeSnapped = rememberUnifiedShapeSnappedHandler(onMarkInteraction = onMarkInteraction)
    val keyboardOwnsInput = inputOwner == WhiteboardInputOwner.KEYBOARD_PANEL
    val hostActions = remember(inWhiteboardMode, keyboardOwnsInput, whiteboardHost, strings) {
        if (inWhiteboardMode) {
            listOf(
                SketchHostAction(
                    id = "kb_wb_theater",
                    label = strings.overlays.whiteboardSendToTheater,
                    enabled = keyboardOwnsInput,
                    onClick = {
                        if (keyboardOwnsInput) whiteboardHost.sendToTheater(null)
                    }
                ),
                SketchHostAction(
                    id = "kb_wb_expand",
                    label = "⛶",
                    enabled = keyboardOwnsInput,
                    contentDescription = strings.overlays.whiteboardExpandOpen,
                    onClick = {
                        if (keyboardOwnsInput) {
                            onMarkInteraction()
                            whiteboardHost.expandedModalOpen = true
                        }
                    }
                )
            )
        } else {
            emptyList()
        }
    }
    return remember(baseChrome, hostActions, onShapeSnapped, keyboardOwnsInput, whiteboardHost) {
        baseChrome.copy(
            sketchHostActions = hostActions,
            onSketchShapeSnapped = onShapeSnapped,
            onExportSketchPngBytes = { pngBytes ->
                if (keyboardOwnsInput) whiteboardHost.exportPngBytes(pngBytes)
            },
            sketchInputEnabled = keyboardOwnsInput
        )
    }
}
