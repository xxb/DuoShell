/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import android.graphics.Typeface
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.feedback.KeyFeedbackController
import dev.duoshell.app.feedback.LocalKeyFeedbackController
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.settings.DockToolAction
import dev.duoshell.app.settings.IdleProtectionStage
import dev.duoshell.app.settings.TheaterMatchup
import dev.duoshell.app.ssh.ShellSession
import dev.duoshell.app.ui.components.DeckModuleBay
import dev.duoshell.app.ui.components.DeckModuleBayBindings
import dev.duoshell.app.ui.components.HerdrBoardHostBindings
import dev.duoshell.app.ui.components.HostTelemetryState
import dev.duoshell.app.ui.components.LocalBayAllowsNone
import dev.duoshell.app.ui.components.LocalHerdrBoardHostBindings
import dev.duoshell.app.ui.components.LocalSketchHapticSettings
import dev.duoshell.app.ui.components.LocalSketchSendTrigger
import dev.duoshell.app.ui.components.LocalSketchTheaterSceneJson
import dev.duoshell.app.ui.components.LocalTheaterRotationBinding
import dev.duoshell.app.ui.components.LocalTheaterSignalBus
import dev.duoshell.app.ui.components.LocalTrackpadPointerBindings
import dev.duoshell.app.ui.components.ModifierIndicatorState
import dev.duoshell.app.ui.components.QuickShelfEntry
import dev.duoshell.app.ui.components.SketchHapticSettings
import dev.duoshell.app.ui.components.TheaterRotationBinding
import dev.duoshell.app.ui.components.TheaterSignalBus
import dev.duoshell.app.ui.components.TrackpadPointerBindings
import dev.duoshell.app.ui.components.WhiteboardSurfaceBindings
import dev.duoshell.app.ui.voice.VoiceHintKind
import dev.duoshell.terminal.TerminalPointerDragMode

private val UPPER_SIX_KEY_CLUSTER_HEIGHT = 104.dp
private val STREAMLINED_AUX_CLUSTER_HEIGHT = 50.dp

@Stable
internal data class DeckBayHostActions(
    val onMarkInteraction: () -> Unit,
    val hapticEnabled: Boolean,
    val hapticStrength: Int,
    val feedbackController: KeyFeedbackController,
    val onTrackpadVerticalStep: (Boolean, Boolean) -> Unit,
    val onTrackpadHorizontalStep: (Boolean) -> Unit,
    val whiteboard: WhiteboardSurfaceBindings,
    val telemetryState: HostTelemetryState,
    val activeSession: ShellSession?,
    val onTelemetryRefresh: () -> Unit,
    val quickShelfEntries: List<QuickShelfEntry>,
    val onQuickShelfTextCommand: (String, Boolean) -> Unit,
    val onQuickShelfControlBytes: (ByteArray) -> Unit,
    val onQuickShelfClearScreen: () -> Unit,
    val onQuickShelfInsertEntry: (String) -> Unit,
    val protectionStage: IdleProtectionStage,
    val theaterMatchup: TheaterMatchup,
    val onSelectTheaterMatchup: (TheaterMatchup) -> Unit,
    val theaterSignals: TheaterSignalBus = TheaterSignalBus(),
    val theaterRotation: TheaterRotationBinding = TheaterRotationBinding(),
    val sketchTheaterSceneJson: String = "",
    val onSketchSendToTheater: ((() -> Unit) -> Unit) = {},
    val herdrBoardBindings: HerdrBoardHostBindings? = null,
    val trackpadPointerBindings: TrackpadPointerBindings? = null
)

@Stable
internal data class DeckSessionDockBindings(
    val sessions: List<ShellSession>,
    val activeSession: ShellSession?,
    val dialogState: DuoShellDialogState,
    val hapticEnabled: Boolean,
    val onSelectSession: (String) -> Unit,
    val onCloseSession: (String) -> Unit
)

@Stable
internal data class DeckDockToolCallbacks(
    val onOpenHosts: () -> Unit,
    val onOpenSettings: () -> Unit,
    val onToggleVoice: () -> Unit,
    val onOpenBookReader: () -> Unit = {},
    val onCycleHandMode: () -> Unit,
    val onToggleLayoutLock: () -> Unit,
    val onEnterScreensaver: () -> Unit,
    val onOpenQuickMenu: () -> Unit = {},
    val onOpenSshSync: () -> Unit = {},
    val onHideKeyboard: (() -> Unit)? = null
)

@Stable
internal data class DeckDockToolState(
    val layoutUnlocked: Boolean,
    val voiceListening: Boolean,
    val voicePartial: String,
    val voiceHintKind: VoiceHintKind = VoiceHintKind.NONE,
    val isStreamlinedLayout: Boolean = false,
    val pinnedDockTools: List<DockToolAction> = emptyList(),
    val handMode: DeckHandMode = DeckHandMode.SPLIT,
    val activeSession: ShellSession? = null,
    val hideHandModeControls: Boolean = false
)

internal data class DeckLiftStepperState(
    val layoutUnlocked: Boolean,
    val bottomPaddingDp: Float,
    val onAdjustBottomPadding: (Float) -> Unit
)

internal data class DeckUpperAuxState(
    val auxRows: List<List<KeySpec>>,
    val modifiers: ModifierIndicatorState,
    val bayModule: DeckBayModule,
    val onSelectBayModule: (DeckBayModule) -> Unit,
    val liftStepper: DeckLiftStepperState? = null,
    val isStreamlinedLayout: Boolean = false,
    val auxCollapsed: Boolean = false,
    val onToggleAuxCollapsed: () -> Unit = {}
)

internal data class SplitDeckColumnState(
    val widthDp: Float,
    val effectiveKeypadHeightDp: Float,
    val effectiveBottomDockHeightDp: Float,
    val effectiveBottomPaddingDp: Float,
    val layoutUnlocked: Boolean,
    val visualTheme: DeckVisualTheme,
    val neonGlassIntensity: Float,
    val isStreamlinedLayout: Boolean = false,
    val auxCollapsed: Boolean = false,
    val pinnedDockTools: List<DockToolAction> = emptyList(),
    val handMode: DeckHandMode = DeckHandMode.SPLIT,
    val activeSession: ShellSession? = null,
    val auxRows: List<List<KeySpec>>,
    val keypadRows: List<List<KeySpec>>,
    val modifiers: ModifierIndicatorState,
    val bayModule: DeckBayModule,
    val onSelectBayModule: (DeckBayModule) -> Unit,
    val onToggleAuxCollapsed: () -> Unit = {},
    val onAdjustBottomPadding: (Float) -> Unit,
    val onDragKeypadHeight: (Float) -> Unit
)

internal data class LeftSplitDeckColumnDeps(
    val bayActions: DeckBayHostActions,
    val gridBindings: DeckKeyGridBindings,
    val sessionBindings: DeckSessionDockBindings
)

internal fun buildDeckBayHostActions(uiState: DuoShellUiState, actions: DuoShellActions): DeckBayHostActions {
    val streams = uiState.streams
    val settings = streams.settings
    val sketch = uiState.sketch
    return DeckBayHostActions(
        onMarkInteraction = uiState.screensaver::recordUserInteraction,
        hapticEnabled = settings.hapticEnabled,
        hapticStrength = settings.hapticStrength,
        feedbackController = uiState.feedbackController,
        onTrackpadVerticalStep = actions.keyInput.onTrackpadVertical,
        onTrackpadHorizontalStep = actions.keyInput.onTrackpadHorizontal,
        whiteboard = WhiteboardSurfaceBindings(
            boardState = sketch.boardState,
            hostStatus = sketch.hostStatus,
            isBusy = sketch.isBusy,
            onPasteImage = sketch::pasteImage,
            onPickBackgroundPhoto = sketch::pickBackgroundPhoto,
            onClearBackground = sketch::clearBackgroundImage,
            onPickFile = sketch::pickFile,
            onExpandModal = sketch::expandModal,
            onExportPngBytes = sketch::uploadPngBytes,
            onMarkInteraction = uiState.screensaver::recordUserInteraction
        ),
        telemetryState = uiState.telemetry,
        activeSession = streams.activeSession,
        onTelemetryRefresh = { uiState.telemetry.requestImmediateRefresh() },
        quickShelfEntries = streams.quickShelfEntries,
        onQuickShelfTextCommand = actions.keyInput.onQuickShelfTextCommand,
        onQuickShelfControlBytes = actions.keyInput.onQuickShelfControlBytes,
        onQuickShelfClearScreen = actions.keyInput.onQuickShelfClearScreen,
        onQuickShelfInsertEntry = actions.keyInput.onQuickShelfInsertEntry,
        protectionStage = uiState.screensaver.protectionStage,
        theaterMatchup = settings.theaterMatchup,
        onSelectTheaterMatchup = actions.layout.onSelectTheaterMatchup,
        theaterSignals = uiState.theaterSignals,
        theaterRotation = TheaterRotationBinding(
            mode = settings.theaterRotationMode,
            intervalSeconds = settings.theaterRotationSeconds,
            onSelectMode = { mode -> actions.layout.onSelectTheaterRotationMode(mode, null) },
            onSelectModePinned = actions.layout.onSelectTheaterRotationMode
        ),
        sketchTheaterSceneJson = settings.sketchTheaterSceneJson,
        onSketchSendToTheater = { switchSlot ->
            sketch.sendToTheater { sceneJson ->
                actions.layout.onApplySketchSceneToTheater(sceneJson, switchSlot)
            }
        },
        herdrBoardBindings = HerdrBoardHostBindings(
            boardState = uiState.herdrBoard,
            onSelectTarget = actions.layout.onSelectHerdrBoardTarget,
            onRefresh = { uiState.herdrBoard.requestImmediateRefresh() },
            onExpandModal = {
                uiState.screensaver.recordUserInteraction()
                uiState.dialogs.openExpandedHerdrBoard()
            }
        ),
        trackpadPointerBindings = buildTrackpadPointerBindings(uiState, actions)
    )
}

private fun buildTrackpadPointerBindings(uiState: DuoShellUiState, actions: DuoShellActions): TrackpadPointerBindings {
    val pointer = uiState.terminalPointer
    val activeSessionProvider = { uiState.streams.activeSession }
    return TrackpadPointerBindings(
        pointerController = pointer,
        onMovePointer = { dxDp, dyDp ->
            uiState.screensaver.recordUserInteraction()
            val session = activeSessionProvider()
            val emulator = session?.emulator
            if (emulator != null) {
                pointer.moveByDp(dxDp, dyDp, emulator) { col1, row1 ->
                    if (pointer.dragMode == TerminalPointerDragMode.REMOTE_MOUSE_DRAG &&
                        pointer.isSameDragSession(session.id)
                    ) {
                        emulator.encodeMouseDragOrNull(col1, row1)?.let { bytes ->
                            actions.keyInput.onTerminalDirectInput(session, bytes)
                        }
                    }
                }
            }
        },
        onPrimaryClick = {
            uiState.screensaver.recordUserInteraction()
            val session = activeSessionProvider() ?: return@TrackpadPointerBindings
            pointer.clickAtPointer(
                button = 0,
                emulator = session.emulator,
                sendRemoteBytes = { bytes -> actions.keyInput.onTerminalDirectInput(session, bytes) },
                onCopyLocalText = actions.keyInput.onCopyTerminalText
            )
        },
        onSecondaryClick = {
            uiState.screensaver.recordUserInteraction()
            val session = activeSessionProvider() ?: return@TrackpadPointerBindings
            pointer.clickAtPointer(
                button = 2,
                emulator = session.emulator,
                sendRemoteBytes = { bytes -> actions.keyInput.onTerminalDirectInput(session, bytes) },
                onCopyLocalText = actions.keyInput.onCopyTerminalText
            )
        },
        onBeginDrag = { lock ->
            uiState.screensaver.recordUserInteraction()
            val session = activeSessionProvider() ?: return@TrackpadPointerBindings
            pointer.beginPointerDrag(
                sessionId = session.id,
                emulator = session.emulator,
                sendRemoteBytes = { bytes -> actions.keyInput.onTerminalDirectInput(session, bytes) },
                lock = lock
            )
        },
        onEndDrag = { cancel, requireMovement ->
            uiState.screensaver.recordUserInteraction()
            val session = activeSessionProvider() ?: return@TrackpadPointerBindings
            pointer.endPointerDrag(
                emulator = session.emulator,
                onCopyLocalText = actions.keyInput.onCopyTerminalText,
                cancel = cancel,
                requireMovementForLocalCopy = requireMovement
            )
        },
        onTwoFingerVerticalScroll = { scrollUp, fastPage ->
            uiState.screensaver.recordUserInteraction()
            val session = activeSessionProvider()
            val wheelSeq = if (!fastPage && session != null) {
                pointer.encodePointerWheelOrNull(session.emulator, scrollUp)
            } else {
                null
            }
            if (wheelSeq != null && session != null) {
                actions.keyInput.onTerminalDirectInput(session, wheelSeq)
            } else {
                actions.keyInput.onTrackpadVertical(scrollUp, fastPage)
            }
        }
    )
}

internal fun buildDeckKeyGridBindings(
    uiState: DuoShellUiState,
    actions: DuoShellActions,
    typeface: Typeface?
): DeckKeyGridBindings {
    val settings = uiState.streams.settings
    return DeckKeyGridBindings(
        typeface = typeface,
        hapticEnabled = settings.hapticEnabled,
        hapticStrength = settings.hapticStrength,
        soundEnabled = settings.soundEnabled,
        soundVolume = settings.soundVolume,
        soundStyle = settings.soundStyle,
        bandConfig = settings.resolveBandInstrumentConfig(),
        swipeUpEnabled = settings.swipeUpEnabled,
        invertFlickDirection = settings.invertFlickDirection,
        chineseQwertySwipeDownEnglish = settings.chineseQwertySwipeDownEnglish,
        spacebarScrubEnabled = settings.spacebarCursorScrubEnabled,
        feedbackController = uiState.feedbackController,
        keySessionListener = uiState.keySessionListener,
        onStrikeContact = uiState.aurora::strike,
        onKeyStrikeAnchor = uiState.anchors::reportKeyStrikeAnchor,
        onKeyDown = actions.keyInput.onKeyDown,
        onKeyUp = actions.keyInput.onKeyUp,
        onKeyRepeat = actions.keyInput.onKeyRepeat,
        onKeySwipeUpAdjust = actions.keyInput.onKeySwipeUpAdjust,
        onKeyFlickPreviewChanged = actions.keyInput.onKeyFlickPreviewChanged,
        onKeyFlick = actions.keyInput.onKeyFlick,
        onCancelDeferredKey = actions.keyInput.onCancelDeferredKey,
        onHorizontalStep = actions.keyInput.onTrackpadHorizontal,
        onSelectT9SymbolCategory = actions.keyInput.onSelectT9SymbolCategory
    )
}

internal fun buildDeckToolCallbacks(uiState: DuoShellUiState, actions: DuoShellActions): DeckDockToolCallbacks =
    DeckDockToolCallbacks(
        onOpenHosts = uiState.dialogs::openHostDialog,
        onOpenSettings = uiState.dialogs::openSettingsDialog,
        onToggleVoice = uiState.voice::toggleOrRequestPermission,
        onOpenBookReader = actions.bookReader.onOpenBookReader,
        onCycleHandMode = actions.layout.onCycleHandMode,
        onToggleLayoutLock = actions.layout.onToggleLayoutLock,
        onEnterScreensaver = uiState::enterScreensaver,
        onOpenQuickMenu = uiState.dialogs::openQuickMenu,
        onOpenSshSync = uiState.dialogs::openActiveSshSync,
        onHideKeyboard = actions.layout.onHideDeck
    )

internal fun buildDeckSessionDockBindings(uiState: DuoShellUiState, actions: DuoShellActions): DeckSessionDockBindings {
    val streams = uiState.streams
    return DeckSessionDockBindings(
        sessions = streams.sessions,
        activeSession = streams.activeSession,
        dialogState = uiState.dialogs,
        hapticEnabled = streams.settings.hapticEnabled,
        onSelectSession = actions.onSelectSession,
        onCloseSession = actions.onCloseSession
    )
}

internal fun buildSplitColumnState(
    uiState: DuoShellUiState,
    metrics: DeckViewportMetrics,
    actions: DuoShellActions,
    isLeft: Boolean
): SplitDeckColumnState {
    val streams = uiState.streams
    val settings = streams.settings
    val layoutConfig = streams.layoutConfig
    val modifiers = streams.modifiers
    val streamlined = settings.isStreamlinedLayout
    val keypadRows = resolveSplitKeypadRows(
        layoutConfig = layoutConfig,
        streamlined = streamlined,
        isLeft = isLeft,
        fnActive = modifiers.fnActive
    )
    val auxRows = resolveSplitAuxRows(
        layoutConfig = layoutConfig,
        streamlined = streamlined,
        isLeft = isLeft
    )
    return SplitDeckColumnState(
        widthDp = if (isLeft) metrics.effectiveLeftWidthDp else metrics.effectiveRightWidthDp,
        effectiveKeypadHeightDp = metrics.effectiveKeypadHeightDp,
        effectiveBottomDockHeightDp = metrics.effectiveBottomDockHeightDp,
        effectiveBottomPaddingDp = metrics.effectiveBottomPaddingDp,
        layoutUnlocked = settings.layoutUnlocked,
        visualTheme = settings.visualTheme,
        neonGlassIntensity = settings.neonGlassIntensity,
        isStreamlinedLayout = streamlined,
        auxCollapsed = settings.streamlinedAuxCollapsed,
        pinnedDockTools = settings.pinnedDockTools,
        handMode = settings.handMode,
        activeSession = streams.activeSession,
        auxRows = auxRows,
        keypadRows = keypadRows,
        modifiers = modifiers,
        bayModule = if (isLeft) settings.effectiveLeftSplitBayModule() else settings.primaryBayModule,
        onSelectBayModule = if (isLeft) {
            actions.layout.onSelectLeftSplitBayModule
        } else {
            actions.layout.onSelectPrimaryBayModule
        },
        onToggleAuxCollapsed = actions.layout.onToggleAuxCollapsed,
        onAdjustBottomPadding = { delta -> actions.layout.onAdjustBottomPadding(delta, metrics) },
        onDragKeypadHeight = { dy -> actions.layout.onDragKeypadHeight(dy, metrics) }
    )
}

@Composable
internal fun BoundDeckModuleBay(
    module: DeckBayModule,
    onSelectModule: (DeckBayModule) -> Unit,
    actions: DeckBayHostActions,
    modifier: Modifier = Modifier,
    allowNone: Boolean = true
) {
    CompositionLocalProvider(
        LocalTheaterSignalBus provides actions.theaterSignals,
        LocalTheaterRotationBinding provides actions.theaterRotation,
        LocalSketchTheaterSceneJson provides actions.sketchTheaterSceneJson,
        LocalKeyFeedbackController provides actions.feedbackController,
        LocalSketchHapticSettings provides SketchHapticSettings(
            enabled = actions.hapticEnabled,
            strength = actions.hapticStrength
        ),
        LocalSketchSendTrigger provides actions.onSketchSendToTheater,
        LocalHerdrBoardHostBindings provides actions.herdrBoardBindings,
        LocalTrackpadPointerBindings provides actions.trackpadPointerBindings,
        LocalBayAllowsNone provides allowNone
    ) {
        DeckModuleBay(
            module = module,
            onSelectModule = onSelectModule,
            bindings = DeckModuleBayBindings(
                onMarkInteraction = actions.onMarkInteraction,
                hapticEnabled = actions.hapticEnabled,
                hapticStrength = actions.hapticStrength,
                feedbackController = actions.feedbackController,
                onTrackpadVerticalStep = actions.onTrackpadVerticalStep,
                onTrackpadHorizontalStep = actions.onTrackpadHorizontalStep,
                whiteboard = actions.whiteboard,
                telemetryState = actions.telemetryState,
                activeSession = actions.activeSession,
                onTelemetryRefresh = actions.onTelemetryRefresh,
                quickShelfEntries = actions.quickShelfEntries,
                onQuickShelfTextCommand = actions.onQuickShelfTextCommand,
                onQuickShelfControlBytes = actions.onQuickShelfControlBytes,
                onQuickShelfClearScreen = actions.onQuickShelfClearScreen,
                onQuickShelfInsertEntry = actions.onQuickShelfInsertEntry,
                protectionStage = actions.protectionStage,
                theaterMatchup = actions.theaterMatchup,
                onSelectTheaterMatchup = actions.onSelectTheaterMatchup
            ),
            modifier = modifier
        )
    }
}

@Composable
internal fun DeckUpperAuxPanelBody(
    auxState: DeckUpperAuxState,
    bayActions: DeckBayHostActions,
    gridBindings: DeckKeyGridBindings,
    modifier: Modifier = Modifier
) {
    val liftStepper = auxState.liftStepper
    if (liftStepper != null) {
        BoxWithConstraints(modifier = modifier) {
            val showStepper = liftStepper.layoutUnlocked && maxHeight >= 136.dp
            DeckUpperAuxColumnContent(
                auxState = auxState,
                showStepper = showStepper,
                bayActions = bayActions,
                gridBindings = gridBindings,
                modifier = Modifier.fillMaxSize()
            )
        }
    } else {
        DeckUpperAuxColumnContent(
            auxState = auxState,
            showStepper = false,
            bayActions = bayActions,
            gridBindings = gridBindings,
            modifier = modifier
        )
    }
}

@Composable
private fun DeckUpperAuxColumnContent(
    auxState: DeckUpperAuxState,
    showStepper: Boolean,
    bayActions: DeckBayHostActions,
    gridBindings: DeckKeyGridBindings,
    modifier: Modifier = Modifier
) {
    val liftStepper = auxState.liftStepper
    Column(
        modifier = modifier.padding(top = 6.dp, bottom = 2.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        BoundDeckModuleBay(
            module = auxState.bayModule,
            onSelectModule = auxState.onSelectBayModule,
            actions = bayActions,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 6.dp)
        )

        if (showStepper && liftStepper != null) {
            BottomOffsetStepperPill(
                bottomPaddingDp = liftStepper.bottomPaddingDp,
                onAdjustBottomPadding = liftStepper.onAdjustBottomPadding,
                modifier = Modifier.padding(horizontal = 6.dp)
            )
        }

        if (auxState.isStreamlinedLayout) {
            AuxStripToggleBar(
                collapsed = auxState.auxCollapsed,
                onToggle = auxState.onToggleAuxCollapsed,
                modifier = Modifier.padding(horizontal = 6.dp)
            )
        }

        if (!auxState.isStreamlinedLayout || !auxState.auxCollapsed) {
            val auxHeight = if (auxState.isStreamlinedLayout) {
                STREAMLINED_AUX_CLUSTER_HEIGHT
            } else {
                UPPER_SIX_KEY_CLUSTER_HEIGHT
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(auxHeight)
                    .padding(horizontal = 2.dp)
            ) {
                BoundMultiTouchDeckGrid(
                    rows = auxState.auxRows,
                    modifiers = auxState.modifiers,
                    bindings = gridBindings
                )
            }
        }
    }
}
