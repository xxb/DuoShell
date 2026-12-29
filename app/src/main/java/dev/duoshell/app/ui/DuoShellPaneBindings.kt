/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import android.graphics.Typeface
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.deck.DeckLayoutConfig
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.deck.T9SymbolCategory
import dev.duoshell.app.feedback.BandInstrumentConfig
import dev.duoshell.app.feedback.KeyFeedbackController
import dev.duoshell.app.feedback.KeySoundStyle
import dev.duoshell.app.feedback.LocalBandInstrumentConfig
import dev.duoshell.app.feedback.LocalKeyFeedbackController
import dev.duoshell.app.feedback.LocalKeySoundStyle
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DeckProportionConstraints
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.settings.DockToolAction
import dev.duoshell.app.settings.IdleProtectionStage
import dev.duoshell.app.settings.TheaterMatchup
import dev.duoshell.app.ssh.ShellSession
import dev.duoshell.app.ui.components.DeckModuleBay
import dev.duoshell.app.ui.components.DeckModuleBayBindings
import dev.duoshell.app.ui.components.FlickDirection
import dev.duoshell.app.ui.components.HerdrBoardHostBindings
import dev.duoshell.app.ui.components.HostTelemetryState
import dev.duoshell.app.ui.components.KeyStrikeAnchorReport
import dev.duoshell.app.ui.components.LocalBayAllowsNone
import dev.duoshell.app.ui.components.LocalHerdrBoardHostBindings
import dev.duoshell.app.ui.components.LocalSketchHapticSettings
import dev.duoshell.app.ui.components.LocalSketchSendTrigger
import dev.duoshell.app.ui.components.LocalSketchTheaterSceneJson
import dev.duoshell.app.ui.components.LocalTheaterRotationBinding
import dev.duoshell.app.ui.components.LocalTheaterSignalBus
import dev.duoshell.app.ui.components.LocalTrackpadPointerBindings
import dev.duoshell.app.ui.components.ModifierIndicatorState
import dev.duoshell.app.ui.components.MultiTouchDeckGrid
import dev.duoshell.app.ui.components.MultiTouchKeySessionListener
import dev.duoshell.app.ui.components.QuickShelfEntry
import dev.duoshell.app.ui.components.SketchHapticSettings
import dev.duoshell.app.ui.components.TheaterRotationBinding
import dev.duoshell.app.ui.components.TheaterSignalBus
import dev.duoshell.app.ui.components.TrackpadPointerBindings
import dev.duoshell.app.ui.components.WhiteboardSurfaceBindings
import dev.duoshell.app.ui.components.liquidGlassPanel
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import dev.duoshell.app.ui.voice.VoiceHintKind
import dev.duoshell.terminal.TerminalPointerDragMode

private val UPPER_SIX_KEY_CLUSTER_HEIGHT = 104.dp
private val STREAMLINED_AUX_CLUSTER_HEIGHT = 50.dp
internal val DECK_BOTTOM_DOCK_HEIGHT = DeckProportionConstraints.BOTTOM_DOCK_HEIGHT_DP.dp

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
internal data class DeckKeyGridBindings(
    val typeface: Typeface?,
    val hapticEnabled: Boolean,
    val hapticStrength: Int,
    val soundEnabled: Boolean,
    val soundVolume: Float,
    val swipeUpEnabled: Boolean,
    val invertFlickDirection: Boolean = false,
    val chineseQwertySwipeDownEnglish: Boolean = false,
    val spacebarScrubEnabled: Boolean,
    val feedbackController: KeyFeedbackController,
    val keySessionListener: MultiTouchKeySessionListener,
    val onStrikeContact: () -> Unit,
    val onKeyStrikeAnchor: (KeyStrikeAnchorReport) -> Unit,
    val onKeyDown: (KeySpec) -> Unit,
    val onKeyUp: (KeySpec, Boolean) -> Unit,
    val onKeyRepeat: (KeySpec) -> Unit,
    val onKeySwipeUpAdjust: (KeySpec) -> Unit,
    val onKeyFlickPreviewChanged: (KeySpec, FlickDirection?) -> Unit = { _, _ -> },
    val onKeyFlick: (KeySpec, FlickDirection) -> Unit = { spec, dir ->
        if (dir == FlickDirection.UP) onKeySwipeUpAdjust(spec)
    },
    val onCancelDeferredKey: (KeySpec) -> Boolean,
    val onHorizontalStep: (Boolean) -> Unit,
    val soundStyle: KeySoundStyle = KeySoundStyle.MECHANICAL,
    val bandConfig: BandInstrumentConfig = BandInstrumentConfig(),
    val onSelectT9SymbolCategory: (T9SymbolCategory) -> Unit = {}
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

private fun resolveSplitKeypadRows(
    layoutConfig: DeckLayoutConfig?,
    streamlined: Boolean,
    isLeft: Boolean,
    fnActive: Boolean
): List<List<KeySpec>> {
    layoutConfig ?: return emptyList()
    val base = when {
        streamlined && isLeft -> layoutConfig.streamlinedLeftBase
        streamlined -> layoutConfig.streamlinedRightBase
        isLeft -> layoutConfig.leftBase
        else -> layoutConfig.rightBase
    }
    val fn = when {
        streamlined && isLeft -> layoutConfig.streamlinedLeftFn
        streamlined -> layoutConfig.streamlinedRightFn
        isLeft -> layoutConfig.resolvedLeftFn
        else -> layoutConfig.resolvedRightFn
    }
    return if (fnActive) fn else base
}

private fun resolveSplitAuxRows(
    layoutConfig: DeckLayoutConfig?,
    streamlined: Boolean,
    isLeft: Boolean
): List<List<KeySpec>> {
    layoutConfig ?: return emptyList()
    return when {
        streamlined && isLeft -> layoutConfig.streamlinedLeftAux
        streamlined -> layoutConfig.streamlinedRightAux
        isLeft -> layoutConfig.leftAux
        else -> layoutConfig.rightAux
    }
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

@Immutable
internal data class DeckGridLayoutOptions(
    val rowHeightWeights: List<Float> = emptyList(),
    val hiddenLeftColumnRowCount: Int = 0,
    val occludedActions: Set<String> = emptySet(),
    val occluded: Boolean = false
)

@Composable
internal fun BoundMultiTouchDeckGrid(
    rows: List<List<KeySpec>>,
    modifiers: ModifierIndicatorState,
    bindings: DeckKeyGridBindings,
    modifier: Modifier = Modifier,
    layoutOptions: DeckGridLayoutOptions = DeckGridLayoutOptions()
) {
    CompositionLocalProvider(
        LocalKeySoundStyle provides bindings.soundStyle,
        LocalBandInstrumentConfig provides bindings.bandConfig
    ) {
        MultiTouchDeckGrid(
            rows = rows,
            modifiers = modifiers,
            hapticEnabled = bindings.hapticEnabled,
            swipeUpEnabled = bindings.swipeUpEnabled,
            onKeyDown = bindings.onKeyDown,
            onKeyUp = bindings.onKeyUp,
            onKeyRepeat = bindings.onKeyRepeat,
            onKeySwipeUpAdjust = bindings.onKeySwipeUpAdjust,
            typeface = bindings.typeface,
            hapticStrength = bindings.hapticStrength,
            soundEnabled = bindings.soundEnabled,
            soundVolume = bindings.soundVolume,
            feedbackController = bindings.feedbackController,
            onStrikeContact = bindings.onStrikeContact,
            onKeyStrikeAnchor = bindings.onKeyStrikeAnchor,
            spacebarScrubEnabled = bindings.spacebarScrubEnabled,
            onCancelDeferredKey = bindings.onCancelDeferredKey,
            onHorizontalStep = bindings.onHorizontalStep,
            modifier = modifier,
            keySessionListener = bindings.keySessionListener,
            invertFlickDirection = bindings.invertFlickDirection,
            chineseQwertySwipeDownEnglish = bindings.chineseQwertySwipeDownEnglish,
            onKeyFlickPreviewChanged = bindings.onKeyFlickPreviewChanged,
            onKeyFlick = bindings.onKeyFlick,
            rowHeightWeights = layoutOptions.rowHeightWeights,
            hiddenLeftColumnRowCount = layoutOptions.hiddenLeftColumnRowCount,
            occludedActions = layoutOptions.occludedActions,
            occluded = layoutOptions.occluded
        )
    }
}

@Composable
internal fun DeckKeypadZone(
    rows: List<List<KeySpec>>,
    modifiers: ModifierIndicatorState,
    heightDp: Float,
    gridBindings: DeckKeyGridBindings,
    hiddenLeftColumnRowCount: Int = 0
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(heightDp.dp)
            .padding(horizontal = 2.dp, vertical = 2.dp)
    ) {
        BoundMultiTouchDeckGrid(
            rows = rows,
            modifiers = modifiers,
            bindings = gridBindings,
            layoutOptions = DeckGridLayoutOptions(hiddenLeftColumnRowCount = hiddenLeftColumnRowCount)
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

@Composable
private fun AuxStripToggleBar(collapsed: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val strings = LocalAppStrings.current
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val tokens = themeSurfaceTokens(visualTheme)
    val label = if (collapsed) strings.deck.auxStripRestore else strings.deck.auxStripCollapse
    val textColor = if (collapsed) tokens.selectedText else tokens.textSecondary
    val classicFill = if (collapsed) tokens.selectedBg else tokens.cardBg.copy(alpha = 0.72f)
    val classicBorder = if (tokens.isLight) tokens.border else Color.Transparent

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .liquidGlassPanel(
                visualTheme = visualTheme,
                intensity = intensity,
                cornerRadius = 6.dp,
                classicFill = classicFill,
                classicBorder = classicBorder,
                glassFill = NeonGlassColors.GlassCharPressed.copy(alpha = 0.44f),
                topLeftRim = NeonGlassColors.NeonCyan.copy(alpha = 0.35f),
                bottomRightRim = NeonGlassColors.NeonPinkSoft.copy(alpha = 0.25f),
                topSheenAlpha = 0.10f
            )
            .clickable(onClick = onToggle)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
