/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import android.graphics.Typeface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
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
import dev.duoshell.app.ui.components.TrackpadPointerHostCallbacks
import dev.duoshell.app.ui.components.TrackpadPointerTarget
import dev.duoshell.app.ui.components.WhiteboardSurfaceBindings
import dev.duoshell.app.ui.components.buildSharedTrackpadPointerBindings
import dev.duoshell.app.ui.voice.VoiceHintKind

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
    val activeSessionProvider = { uiState.streams.activeSession }
    return buildSharedTrackpadPointerBindings(
        pointerController = uiState.terminalPointer,
        target = TrackpadPointerTarget(
            activeSessionIdProvider = { activeSessionProvider()?.id },
            activeEmulatorProvider = { activeSessionProvider()?.emulator }
        ),
        callbacks = TrackpadPointerHostCallbacks(
            onMarkInteraction = uiState.screensaver::recordUserInteraction,
            onSendDirectInput = { bytes ->
                activeSessionProvider()?.let { session ->
                    actions.keyInput.onTerminalDirectInput(session, bytes)
                }
            },
            onCopyLocalText = actions.keyInput.onCopyTerminalText,
            onFallbackVerticalScroll = actions.keyInput.onTrackpadVertical
        )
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
    SharedUpperAuxPanelBody(
        auxState = SharedUpperAuxState(
            auxRows = auxState.auxRows,
            modifiers = auxState.modifiers,
            liftStepper = auxState.liftStepper?.let {
                SharedDeckLiftStepperState(
                    layoutUnlocked = it.layoutUnlocked,
                    bottomPaddingDp = it.bottomPaddingDp,
                    onAdjustBottomPadding = it.onAdjustBottomPadding
                )
            },
            isStreamlinedLayout = auxState.isStreamlinedLayout,
            auxCollapsed = auxState.auxCollapsed,
            onToggleAuxCollapsed = auxState.onToggleAuxCollapsed
        ),
        gridBindings = gridBindings,
        modifier = modifier,
        bayContent = { bayModifier ->
            BoundDeckModuleBay(
                module = auxState.bayModule,
                onSelectModule = auxState.onSelectBayModule,
                actions = bayActions,
                modifier = bayModifier
            )
        }
    )
}
