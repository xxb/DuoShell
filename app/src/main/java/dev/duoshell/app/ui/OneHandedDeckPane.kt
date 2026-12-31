/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import android.graphics.Typeface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.deck.T9SubPanel
import dev.duoshell.app.feedback.LocalBandInstrumentConfig
import dev.duoshell.app.feedback.LocalKeySoundStyle
import dev.duoshell.app.ime.duo.IntegratedDuoImePanel
import dev.duoshell.app.ime.duo.LocalDuoShellDuoImeHost
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DeckInputScenario
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.settings.DockToolAction
import dev.duoshell.app.settings.KeyboardMode
import dev.duoshell.app.ssh.ShellSession
import dev.duoshell.app.ui.components.LocalSideRailMotionSuppressed
import dev.duoshell.app.ui.components.ModifierIndicatorState
import dev.duoshell.app.ui.components.OneHandedSideRail
import dev.duoshell.app.ui.theme.isEink

private data class MergedOneHandedColumnState(
    val handMode: DeckHandMode,
    val widthDp: Float,
    val effectiveKeypadHeightDp: Float,
    val bottomDockHeightDp: Float,
    val bottomPaddingDp: Float,
    val layoutUnlocked: Boolean,
    val visualTheme: DeckVisualTheme,
    val neonGlassIntensity: Float,
    val isStreamlinedLayout: Boolean = false,
    val auxCollapsed: Boolean = false,
    val pinnedDockTools: List<DockToolAction> = emptyList(),
    val activeSession: ShellSession? = null,
    val mergedAuxRows: List<List<KeySpec>>,
    val mergedKeypadRows: List<List<KeySpec>>,
    val showT9SymbolPanel: Boolean,
    val t9LeftRailActive: Boolean = false,
    val imeSnapshot: LiteEngineSnapshot = LiteEngineSnapshot(),
    val modifiers: ModifierIndicatorState,
    val primaryBayModule: DeckBayModule,
    val onSelectPrimaryBayModule: (DeckBayModule) -> Unit,
    val onToggleAuxCollapsed: () -> Unit = {},
    val onAdjustBottomPadding: (Float) -> Unit,
    val onDragKeypadHeight: (Float) -> Unit,
    val keyboardMode: KeyboardMode = KeyboardMode.INTEGRATED_DUOIME,
    val onOpenSettings: () -> Unit = {}
)

private data class MergedOneHandedColumnDeps(
    val voice: VoiceInputUiState,
    val bayActions: DeckBayHostActions,
    val gridBindings: DeckKeyGridBindings,
    val sessionBindings: DeckSessionDockBindings,
    val toolCallbacks: DeckDockToolCallbacks,
    val candidateCallbacks: DeckCandidateActions
)

@Composable
internal fun BoundMergedOneHandedDeckColumn(
    uiState: DuoShellUiState,
    metrics: DeckViewportMetrics,
    typeface: Typeface?,
    actions: DuoShellActions,
    modifier: Modifier = Modifier
) {
    val streams = uiState.streams
    val settings = streams.settings
    val layoutConfig = streams.layoutConfig
    val modifiers = streams.modifiers
    val scenario = if (settings.handMode == DeckHandMode.LEFT_ONE_HANDED) {
        DeckInputScenario.LEFT_ONE_HANDED
    } else {
        DeckInputScenario.RIGHT_ONE_HANDED
    }
    val oneHandedT9 = settings.isT9EnabledForScenario(scenario)
    val showT9SymbolPanel = oneHandedT9 &&
        streams.imeSnapshot.mode == LiteSchemaMode.T9_PINYIN &&
        !modifiers.fnActive &&
        modifiers.t9SubPanel == T9SubPanel.SYMBOL
    val mergedKeypadRows = layoutConfig?.resolveOneHandedKeypadRows(
        fnActive = modifiers.fnActive,
        imeMode = streams.imeSnapshot.mode,
        oneHandedChineseT9Enabled = oneHandedT9,
        t9SubPanel = modifiers.t9SubPanel,
        streamlined = settings.isStreamlinedLayout
    ).orEmpty()
    val mergedAuxRows = if (settings.isStreamlinedLayout) {
        layoutConfig?.streamlinedMergedAux
    } else {
        layoutConfig?.mergedAux
    }.orEmpty()

    MergedOneHandedDeckColumn(
        columnState = MergedOneHandedColumnState(
            handMode = settings.handMode,
            widthDp = metrics.effectiveOneHandedWidthDp,
            effectiveKeypadHeightDp = metrics.effectiveKeypadHeightDp,
            bottomDockHeightDp = metrics.effectiveBottomDockHeightDp,
            bottomPaddingDp = metrics.effectiveBottomPaddingDp,
            layoutUnlocked = settings.layoutUnlocked,
            visualTheme = settings.visualTheme,
            neonGlassIntensity = settings.neonGlassIntensity,
            isStreamlinedLayout = settings.isStreamlinedLayout,
            auxCollapsed = settings.streamlinedAuxCollapsed,
            pinnedDockTools = settings.pinnedDockTools,
            activeSession = streams.activeSession,
            mergedAuxRows = mergedAuxRows,
            mergedKeypadRows = mergedKeypadRows,
            showT9SymbolPanel = showT9SymbolPanel,
            t9LeftRailActive = oneHandedT9 &&
                streams.imeSnapshot.mode == LiteSchemaMode.T9_PINYIN &&
                !modifiers.fnActive &&
                modifiers.t9SubPanel == T9SubPanel.NONE,
            imeSnapshot = streams.imeSnapshot,
            modifiers = modifiers,
            primaryBayModule = settings.primaryBayModule,
            onSelectPrimaryBayModule = actions.layout.onSelectPrimaryBayModule,
            onToggleAuxCollapsed = actions.layout.onToggleAuxCollapsed,
            onAdjustBottomPadding = { delta -> actions.layout.onAdjustBottomPadding(delta, metrics) },
            onDragKeypadHeight = { dy -> actions.layout.onDragKeypadHeight(dy, metrics) },
            keyboardMode = settings.keyboardMode,
            onOpenSettings = uiState.dialogs::openSettingsDialog
        ),
        aurora = uiState.aurora,
        screensaver = uiState.screensaver,
        columnDeps = MergedOneHandedColumnDeps(
            voice = uiState.voice,
            bayActions = buildDeckBayHostActions(uiState, actions),
            gridBindings = buildDeckKeyGridBindings(uiState, actions, typeface),
            sessionBindings = buildDeckSessionDockBindings(uiState, actions),
            toolCallbacks = buildDeckToolCallbacks(uiState, actions),
            candidateCallbacks = actions.candidate
        ),
        modifier = modifier
    )
}

@Composable
internal fun OneHandedSideRailSlot(
    dockOnRightEdge: Boolean,
    uiState: DuoShellUiState,
    metrics: DeckViewportMetrics,
    actions: DuoShellActions,
    modifier: Modifier = Modifier
) {
    if (metrics.effectiveSideRailWidthDp <= 0f) return
    val streams = uiState.streams
    val settings = streams.settings
    val aurora = uiState.aurora
    val screensaver = uiState.screensaver
    val duoImeHost = LocalDuoShellDuoImeHost.current
    val useIntegratedDuoIme = settings.keyboardMode == KeyboardMode.INTEGRATED_DUOIME && duoImeHost != null
    val motionSuppressed = settings.visualTheme.isEink ||
        screensaver.isDeckDimmed ||
        screensaver.isScreensaverActive
    val effectiveAuroraEnergy = aurora.effectiveEnergy(suppressed = motionSuppressed)
    val railOnKeyDown: (KeySpec) -> Unit = if (useIntegratedDuoIme) {
        { spec ->
            screensaver.recordUserInteraction()
            if (spec.action == "SPECIAL:ESCAPE" && uiState.terminalPointer.dragLockActive) {
                uiState.terminalPointer.cancelActiveDrag()
            } else {
                uiState.terminalPointer.onKeyboardTyping()
            }
            uiState.theaterSignals.recordKeySpec(spec)
            duoImeHost.dispatchSideRailKey(spec)
        }
    } else {
        actions.keyInput.onKeyDown
    }
    val railOnKeyUp: (KeySpec, Boolean) -> Unit = if (useIntegratedDuoIme) {
        { _, _ -> screensaver.recordUserInteraction() }
    } else {
        actions.keyInput.onKeyUp
    }
    CompositionLocalProvider(
        LocalSideRailMotionSuppressed provides motionSuppressed,
        LocalKeySoundStyle provides settings.soundStyle,
        LocalBandInstrumentConfig provides settings.resolveBandInstrumentConfig()
    ) {
        OneHandedSideRail(
            dockOnRightEdge = dockOnRightEdge,
            widthDp = metrics.effectiveSideRailWidthDp,
            collapsed = settings.oneHandedSideRailCollapsed,
            canExpand = metrics.canExpandSideRail,
            bottomPaddingDp = metrics.effectiveBottomPaddingDp,
            modifiers = streams.modifiers,
            hapticEnabled = settings.hapticEnabled,
            hapticStrength = settings.hapticStrength,
            soundEnabled = settings.soundEnabled,
            soundVolume = settings.soundVolume,
            feedbackController = uiState.feedbackController,
            auroraPhaseRad = aurora.phaseRad,
            auroraEnergy = effectiveAuroraEnergy,
            onStrikeContact = aurora::strike,
            onKeyDown = railOnKeyDown,
            onKeyUp = railOnKeyUp,
            onSetCollapsed = actions.layout.onSetSideRailCollapsed,
            modifier = modifier
        )
    }
}

@Composable
private fun MergedOneHandedDeckColumn(
    columnState: MergedOneHandedColumnState,
    aurora: AuroraStrikeState,
    screensaver: OledScreensaverState,
    columnDeps: MergedOneHandedColumnDeps,
    modifier: Modifier = Modifier
) {
    val effectiveAuroraEnergy = aurora.effectiveEnergy(
        suppressed = screensaver.isDeckDimmed || screensaver.isScreensaverActive
    )
    val voice = columnDeps.voice
    val duoImeHost = LocalDuoShellDuoImeHost.current
    val useIntegratedDuoIme = columnState.keyboardMode == KeyboardMode.INTEGRATED_DUOIME && duoImeHost != null
    SharedOneHandedDeckColumn(
        config = SharedOneHandedColumnConfig(
            handMode = columnState.handMode,
            widthDp = columnState.widthDp,
            keypadHeightDp = columnState.effectiveKeypadHeightDp,
            bottomDockHeightDp = columnState.bottomDockHeightDp,
            bottomPaddingDp = columnState.bottomPaddingDp,
            layoutUnlocked = columnState.layoutUnlocked,
            visualTheme = columnState.visualTheme,
            neonGlassIntensity = columnState.neonGlassIntensity,
            auroraPhaseRad = aurora.phaseRad,
            auroraEnergy = effectiveAuroraEnergy,
            useIntegratedDuoIme = useIntegratedDuoIme,
            auxState = SharedUpperAuxState(
                auxRows = columnState.mergedAuxRows,
                modifiers = columnState.modifiers,
                liftStepper = SharedDeckLiftStepperState(
                    layoutUnlocked = columnState.layoutUnlocked,
                    bottomPaddingDp = columnState.bottomPaddingDp,
                    onAdjustBottomPadding = columnState.onAdjustBottomPadding
                ),
                isStreamlinedLayout = columnState.isStreamlinedLayout,
                auxCollapsed = columnState.auxCollapsed,
                onToggleAuxCollapsed = columnState.onToggleAuxCollapsed
            ),
            keypadState = SharedClassicKeypadState(
                keypadRows = columnState.mergedKeypadRows,
                modifiers = columnState.modifiers,
                imeSnapshot = columnState.imeSnapshot,
                showT9SymbolPanel = columnState.showT9SymbolPanel,
                t9ModeActive = columnState.t9LeftRailActive
            ),
            onDragKeypadHeight = columnState.onDragKeypadHeight
        ),
        gridBindings = columnDeps.gridBindings,
        candidateCallbacks = columnDeps.candidateCallbacks,
        modifier = modifier,
        slots = SharedOneHandedColumnSlots(
            bayContent = { bayModifier ->
                BoundDeckModuleBay(
                    module = columnState.primaryBayModule,
                    onSelectModule = columnState.onSelectPrimaryBayModule,
                    actions = columnDeps.bayActions,
                    modifier = bayModifier
                )
            },
            integratedDuoImeContent = { panelModifier ->
                if (duoImeHost != null) {
                    IntegratedDuoImePanel(
                        host = duoImeHost,
                        modifier = panelModifier,
                        onOpenSettings = columnState.onOpenSettings
                    )
                }
            },
            bottomDockContent = {
                MergedDeckBottomDock(
                    handMode = columnState.handMode,
                    sessionBindings = columnDeps.sessionBindings,
                    dockState = DeckDockToolState(
                        layoutUnlocked = columnState.layoutUnlocked,
                        voiceListening = voice.isListening,
                        voicePartial = voice.partialText,
                        voiceHintKind = voice.hintKind,
                        isStreamlinedLayout = columnState.isStreamlinedLayout,
                        pinnedDockTools = columnState.pinnedDockTools,
                        handMode = columnState.handMode,
                        activeSession = columnState.activeSession
                    ),
                    toolCallbacks = columnDeps.toolCallbacks,
                    dockHeight = columnState.bottomDockHeightDp.dp
                )
            }
        )
    )
}

@Composable
internal fun MergedDeckBottomDock(
    handMode: DeckHandMode,
    sessionBindings: DeckSessionDockBindings,
    dockState: DeckDockToolState,
    toolCallbacks: DeckDockToolCallbacks,
    dockHeight: Dp = DECK_BOTTOM_DOCK_HEIGHT
) {
    val observeSshSync = dockState.isStreamlinedLayout && DockToolAction.SSH_SYNC in dockState.pinnedDockTools
    val sshSyncConnected = if (observeSshSync) {
        rememberSshSyncAvailable(dockState.activeSession)
    } else {
        false
    }
    dev.duoshell.app.ui.dock.SharedMergedDeckBottomDock(
        handMode = handMode,
        sessionDockState = rememberSessionDockState(sessionBindings),
        dockToolState = dockState.toShared(sshSyncAvailable = sshSyncConnected),
        toolCallbacks = toolCallbacks.toShared(),
        dockHeight = dockHeight
    )
}
