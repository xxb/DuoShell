/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ios

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import dev.duoime.embed.DuoImeKeyboard
import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.deck.DeckLayoutConfig
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.deck.T9SubPanel
import dev.duoshell.app.feedback.DeckKeyFeedbackPort
import dev.duoshell.app.feedback.LocalBandInstrumentConfig
import dev.duoshell.app.feedback.LocalKeySoundStyle
import dev.duoshell.app.ime.duo.IntegratedExtensionButtonRouter
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DeckInputScenario
import dev.duoshell.app.settings.IdleProtectionStage
import dev.duoshell.app.settings.KeyboardMode
import dev.duoshell.app.ssh.OutOfBandExecSession
import dev.duoshell.app.ui.DeckCandidateActions
import dev.duoshell.app.ui.DeckKeyGridBindings
import dev.duoshell.app.ui.DeckViewportMetrics
import dev.duoshell.app.ui.SharedClassicKeypadState
import dev.duoshell.app.ui.SharedDeckLiftStepperState
import dev.duoshell.app.ui.SharedLandscapeSplitLayout
import dev.duoshell.app.ui.SharedOneHandedColumnConfig
import dev.duoshell.app.ui.SharedOneHandedColumnSlots
import dev.duoshell.app.ui.SharedOneHandedDeckColumn
import dev.duoshell.app.ui.SharedOneHandedDeckRow
import dev.duoshell.app.ui.SharedOneHandedDeckSlots
import dev.duoshell.app.ui.SharedSplitColumnConfig
import dev.duoshell.app.ui.SharedSplitDeckColumn
import dev.duoshell.app.ui.SharedUpperAuxState
import dev.duoshell.app.ui.components.AuroraMotionState
import dev.duoshell.app.ui.components.HerdrBoardState
import dev.duoshell.app.ui.components.HostTelemetryState
import dev.duoshell.app.ui.components.LocalSideRailMotionSuppressed
import dev.duoshell.app.ui.components.LocalTheaterSignalBus
import dev.duoshell.app.ui.components.ModifierIndicatorState
import dev.duoshell.app.ui.components.OneHandedSideRail
import dev.duoshell.app.ui.components.TheaterSessionSource
import dev.duoshell.app.ui.components.VerticalDeckSplitter
import dev.duoshell.app.ui.components.WhiteboardInputOwner
import dev.duoshell.app.ui.components.WhiteboardSurfaceBindings
import dev.duoshell.app.ui.dock.SessionDockState
import dev.duoshell.app.ui.dock.SharedDockToolCallbacks
import dev.duoshell.app.ui.dock.SharedDockToolState
import dev.duoshell.app.ui.dock.SharedLeftDeckBottomDock
import dev.duoshell.app.ui.dock.SharedMergedDeckBottomDock
import dev.duoshell.app.ui.dock.SharedRightDeckBottomDock
import dev.duoshell.app.ui.resolveSplitAuxRows
import dev.duoshell.app.ui.resolveSplitKeypadRows
import dev.duoshell.app.ui.theme.isEink

@Stable
internal data class IosLiveBayBindings(
    val telemetryState: HostTelemetryState? = null,
    val herdrBoardState: HerdrBoardState? = null,
    val activeOobSession: OutOfBandExecSession? = null,
    val onExpandHerdrBoard: () -> Unit = {}
)

@Stable
internal data class IosDeckSharedPaneContext(
    val settings: AppSettings,
    val metrics: DeckViewportMetrics,
    val layoutConfig: DeckLayoutConfig?,
    val imeSnapshot: LiteEngineSnapshot,
    val modifiers: ModifierIndicatorState,
    val auroraMotion: AuroraMotionState,
    val effectiveKeyboardMode: KeyboardMode,
    val imeBindings: IosDuoImeEmbedBindings,
    val gridBindings: DeckKeyGridBindings,
    val candidateCallbacks: DeckCandidateActions,
    val sessionDockState: SessionDockState,
    val dockToolState: SharedDockToolState,
    val dockToolCallbacks: SharedDockToolCallbacks,
    val layoutActions: IosDeckLayoutActions,
    val feedbackPort: DeckKeyFeedbackPort,
    val extensionRouter: IntegratedExtensionButtonRouter,
    val onStrikeContact: () -> Unit,
    val onOpenSettings: () -> Unit,
    val quickShelfHistory: IosQuickShelfHistoryState,
    val quickShelfCallbacks: IosBayRuntimeCallbacks,
    val onMarkInteraction: () -> Unit,
    val portraitBoardActive: Boolean,
    val deckAlphaProvider: () -> Float = { 1f },
    val auroraSuppressed: Boolean = false,
    val whiteboardBindings: WhiteboardSurfaceBindings? = null,
    val whiteboardInputOwner: WhiteboardInputOwner = WhiteboardInputOwner.BAY_STRIP,
    val activeTheaterSession: TheaterSessionSource? = null,
    val protectionStage: IdleProtectionStage = IdleProtectionStage.ACTIVE,
    val isAppForeground: Boolean = true,
    val liveBay: IosLiveBayBindings = IosLiveBayBindings()
)

internal fun Modifier.iosDeckDim(ctx: IosDeckSharedPaneContext): Modifier =
    graphicsLayer { alpha = ctx.deckAlphaProvider() }

internal fun IosDeckSharedPaneContext.effectiveAuroraEnergy(): Float = if (auroraSuppressed) 0f else auroraMotion.energy

/**
 * Full-parity iOS two-handed `6×5` split ortholinear thumb deck mirroring Android's
 * `TwoHandedSplitDeckLayout` via [SharedLandscapeSplitLayout] and [SharedSplitDeckColumn].
 * Reads `auroraMotion` strictly inside leaf wing composables so 60fps decay never recomposes
 * the center terminal viewport.
 */
@Composable
internal fun IosTwoHandedSplitDeckPane(
    ctx: IosDeckSharedPaneContext,
    renderTerminal: @Composable (Modifier, Float, ((Int) -> Unit)?) -> Unit
) {
    val settings = ctx.settings
    val metrics = ctx.metrics
    SharedLandscapeSplitLayout(
        leftDeckContent = { IosSplitLeftWing(ctx) },
        leftSplitterContent = {
            VerticalDeckSplitter(
                unlocked = settings.layoutUnlocked,
                onDragDeltaDp = { dx -> ctx.layoutActions.onDragLeftSplitWidth(dx, metrics.screenWidthDp) },
                modifier = Modifier.iosDeckDim(ctx)
            )
        },
        centerTerminalContent = { terminalModifier ->
            renderTerminal(terminalModifier, 0f, null)
        },
        rightSplitterContent = {
            VerticalDeckSplitter(
                unlocked = settings.layoutUnlocked,
                onDragDeltaDp = { dx -> ctx.layoutActions.onDragRightSplitWidth(dx, metrics.screenWidthDp) },
                modifier = Modifier.iosDeckDim(ctx)
            )
        },
        rightDeckContent = { IosSplitRightWing(ctx) }
    )
}

@Composable
private fun IosSplitLeftWing(ctx: IosDeckSharedPaneContext) {
    val settings = ctx.settings
    val metrics = ctx.metrics
    val streamlined = settings.isStreamlinedLayout
    val leftConfig = SharedSplitColumnConfig(
        widthDp = metrics.effectiveLeftWidthDp,
        keypadHeightDp = metrics.effectiveKeypadHeightDp,
        bottomDockHeightDp = metrics.effectiveBottomDockHeightDp,
        bottomPaddingDp = metrics.effectiveBottomPaddingDp,
        layoutUnlocked = settings.layoutUnlocked,
        visualTheme = settings.visualTheme,
        neonGlassIntensity = settings.neonGlassIntensity,
        auroraPhaseRad = ctx.auroraMotion.phaseRad,
        auroraEnergy = ctx.effectiveAuroraEnergy(),
        mirrorHorizontally = false,
        auxState = SharedUpperAuxState(
            auxRows = resolveSplitAuxRows(ctx.layoutConfig, streamlined, isLeft = true),
            modifiers = ctx.modifiers,
            liftStepper = SharedDeckLiftStepperState(
                layoutUnlocked = settings.layoutUnlocked,
                bottomPaddingDp = metrics.effectiveBottomPaddingDp,
                onAdjustBottomPadding = { delta -> ctx.layoutActions.onAdjustBottomPadding(delta, metrics) }
            ),
            isStreamlinedLayout = streamlined,
            auxCollapsed = settings.streamlinedAuxCollapsed,
            onToggleAuxCollapsed = ctx.layoutActions.onToggleAuxCollapsed
        ),
        keypadRows = resolveSplitKeypadRows(ctx.layoutConfig, streamlined, isLeft = true, ctx.modifiers.fnActive),
        onDragKeypadHeight = { dy -> ctx.layoutActions.onDragKeypadHeight(dy, metrics) }
    )
    SharedSplitDeckColumn(
        config = leftConfig,
        gridBindings = ctx.gridBindings,
        modifier = Modifier.iosDeckDim(ctx),
        bayContent = { bayModifier ->
            IosDeckModuleBay(
                module = settings.effectiveLeftSplitBayModule(),
                onSelectModule = ctx.layoutActions.onSelectLeftSplitBayModule,
                ctx = ctx,
                defaultFallbackModule = DeckBayModule.QUICK_SHELF,
                modifier = bayModifier
            )
        },
        bottomDockContent = {
            SharedLeftDeckBottomDock(
                sessionDockState = ctx.sessionDockState,
                onOpenHosts = ctx.dockToolCallbacks.onOpenHosts,
                dockHeight = metrics.effectiveBottomDockHeightDp.dp
            )
        }
    )
}

@Composable
private fun IosSplitRightWing(ctx: IosDeckSharedPaneContext) {
    val settings = ctx.settings
    val metrics = ctx.metrics
    val streamlined = settings.isStreamlinedLayout
    val rightConfig = SharedSplitColumnConfig(
        widthDp = metrics.effectiveRightWidthDp,
        keypadHeightDp = metrics.effectiveKeypadHeightDp,
        bottomDockHeightDp = metrics.effectiveBottomDockHeightDp,
        bottomPaddingDp = metrics.effectiveBottomPaddingDp,
        layoutUnlocked = settings.layoutUnlocked,
        visualTheme = settings.visualTheme,
        neonGlassIntensity = settings.neonGlassIntensity,
        auroraPhaseRad = ctx.auroraMotion.phaseRad,
        auroraEnergy = ctx.effectiveAuroraEnergy(),
        mirrorHorizontally = true,
        auxState = SharedUpperAuxState(
            auxRows = resolveSplitAuxRows(ctx.layoutConfig, streamlined, isLeft = false),
            modifiers = ctx.modifiers,
            isStreamlinedLayout = streamlined,
            auxCollapsed = settings.streamlinedAuxCollapsed,
            onToggleAuxCollapsed = ctx.layoutActions.onToggleAuxCollapsed
        ),
        keypadRows = resolveSplitKeypadRows(ctx.layoutConfig, streamlined, isLeft = false, ctx.modifiers.fnActive),
        onDragKeypadHeight = { dy -> ctx.layoutActions.onDragKeypadHeight(dy, metrics) }
    )
    SharedSplitDeckColumn(
        config = rightConfig,
        gridBindings = ctx.gridBindings,
        modifier = Modifier.iosDeckDim(ctx),
        bayContent = { bayModifier ->
            IosDeckModuleBay(
                module = settings.primaryBayModule,
                onSelectModule = ctx.layoutActions.onSelectPrimaryBayModule,
                ctx = ctx,
                defaultFallbackModule = DeckBayModule.WHITEBOARD,
                modifier = bayModifier
            )
        },
        bottomDockContent = {
            SharedRightDeckBottomDock(
                dockToolState = ctx.dockToolState.copy(hideHandModeControls = false),
                toolCallbacks = ctx.dockToolCallbacks,
                dockHeight = metrics.effectiveBottomDockHeightDp.dp
            )
        }
    )
}

/**
 * Full-parity iOS one-handed deck mirroring Android's `OneHandedDeckLayout` with merged
 * `10×6`/T9/DuoIME column, draggable splitter, center terminal, and collapsible [OneHandedSideRail].
 */
@Composable
internal fun IosOneHandedDeckPane(
    ctx: IosDeckSharedPaneContext,
    renderTerminal: @Composable (Modifier, Float, ((Int) -> Unit)?) -> Unit
) {
    val settings = ctx.settings
    val metrics = ctx.metrics
    val isLeftHanded = settings.handMode == DeckHandMode.LEFT_ONE_HANDED
    val splitterSign = if (isLeftHanded) 1f else -1f
    val useIntegratedDuoIme = ctx.effectiveKeyboardMode == KeyboardMode.INTEGRATED_DUOIME

    SharedOneHandedDeckRow(
        isLeftHanded = isLeftHanded,
        isSideRailExpanded = metrics.isSideRailExpanded,
        slots = SharedOneHandedDeckSlots(
            mergedColumnContent = { IosOneHandedMergedWing(ctx, isLeftHanded, useIntegratedDuoIme) },
            mainSplitterContent = {
                VerticalDeckSplitter(
                    unlocked = settings.layoutUnlocked,
                    onDragDeltaDp = { dx ->
                        ctx.layoutActions.onDragOneHandedWidth(dx * splitterSign, metrics.screenWidthDp)
                    },
                    modifier = Modifier.iosDeckDim(ctx)
                )
            },
            centerTerminalContent = {
                renderTerminal(Modifier.weight(1f).fillMaxHeight(), 0f, null)
            },
            railSplitterContent = {
                VerticalDeckSplitter(
                    unlocked = settings.layoutUnlocked,
                    onDragDeltaDp = { dx ->
                        ctx.layoutActions.onDragOneHandedSideRailWidth(dx, metrics.screenWidthDp)
                    },
                    modifier = Modifier.iosDeckDim(ctx)
                )
            },
            sideRailContent = { dockOnRightEdge ->
                IosOneHandedSideRailSlot(dockOnRightEdge, ctx, useIntegratedDuoIme)
            }
        )
    )
}

@Composable
private fun IosOneHandedMergedWing(ctx: IosDeckSharedPaneContext, isLeftHanded: Boolean, useIntegratedDuoIme: Boolean) {
    val settings = ctx.settings
    val metrics = ctx.metrics
    val scenario = if (isLeftHanded) DeckInputScenario.LEFT_ONE_HANDED else DeckInputScenario.RIGHT_ONE_HANDED
    val oneHandedT9 = settings.isT9EnabledForScenario(scenario)
    val mergedAuxRows = if (settings.isStreamlinedLayout) {
        ctx.layoutConfig?.streamlinedMergedAux
    } else {
        ctx.layoutConfig?.mergedAux
    }.orEmpty()
    val mergedKeypadRows = ctx.layoutConfig?.resolveOneHandedKeypadRows(
        fnActive = ctx.modifiers.fnActive,
        imeMode = ctx.imeSnapshot.mode,
        oneHandedChineseT9Enabled = oneHandedT9,
        t9SubPanel = ctx.modifiers.t9SubPanel,
        streamlined = settings.isStreamlinedLayout
    ).orEmpty()
    val t9Active = oneHandedT9 && ctx.imeSnapshot.mode == LiteSchemaMode.T9_PINYIN && !ctx.modifiers.fnActive
    val columnConfig = SharedOneHandedColumnConfig(
        handMode = settings.handMode,
        widthDp = metrics.effectiveOneHandedWidthDp,
        keypadHeightDp = metrics.effectiveKeypadHeightDp,
        bottomDockHeightDp = metrics.effectiveBottomDockHeightDp,
        bottomPaddingDp = metrics.effectiveBottomPaddingDp,
        layoutUnlocked = settings.layoutUnlocked,
        visualTheme = settings.visualTheme,
        neonGlassIntensity = settings.neonGlassIntensity,
        auroraPhaseRad = ctx.auroraMotion.phaseRad,
        auroraEnergy = ctx.effectiveAuroraEnergy(),
        useIntegratedDuoIme = useIntegratedDuoIme,
        auxState = SharedUpperAuxState(
            auxRows = mergedAuxRows,
            modifiers = ctx.modifiers,
            liftStepper = SharedDeckLiftStepperState(
                layoutUnlocked = settings.layoutUnlocked,
                bottomPaddingDp = metrics.effectiveBottomPaddingDp,
                onAdjustBottomPadding = { delta -> ctx.layoutActions.onAdjustBottomPadding(delta, metrics) }
            ),
            isStreamlinedLayout = settings.isStreamlinedLayout,
            auxCollapsed = settings.streamlinedAuxCollapsed,
            onToggleAuxCollapsed = ctx.layoutActions.onToggleAuxCollapsed
        ),
        keypadState = SharedClassicKeypadState(
            keypadRows = mergedKeypadRows,
            modifiers = ctx.modifiers,
            imeSnapshot = ctx.imeSnapshot,
            showT9SymbolPanel = t9Active && ctx.modifiers.t9SubPanel == T9SubPanel.SYMBOL,
            t9ModeActive = t9Active && ctx.modifiers.t9SubPanel == T9SubPanel.NONE
        ),
        onDragKeypadHeight = { dy -> ctx.layoutActions.onDragKeypadHeight(dy, metrics) }
    )
    SharedOneHandedDeckColumn(
        config = columnConfig,
        gridBindings = ctx.gridBindings,
        candidateCallbacks = ctx.candidateCallbacks,
        modifier = Modifier.iosDeckDim(ctx),
        slots = SharedOneHandedColumnSlots(
            bayContent = { bayModifier ->
                IosDeckModuleBay(
                    module = settings.primaryBayModule,
                    onSelectModule = ctx.layoutActions.onSelectPrimaryBayModule,
                    ctx = ctx,
                    defaultFallbackModule = DeckBayModule.WHITEBOARD,
                    modifier = bayModifier
                )
            },
            integratedDuoImeContent = { panelModifier ->
                DuoImeKeyboard(
                    state = ctx.imeBindings.duoImeState,
                    sink = ctx.imeBindings.terminalSink,
                    chromePolicy = ctx.imeBindings.chromePolicy,
                    hostChrome = ctx.imeBindings.hostChrome,
                    modifier = panelModifier
                )
            },
            bottomDockContent = {
                SharedMergedDeckBottomDock(
                    handMode = settings.handMode,
                    sessionDockState = ctx.sessionDockState,
                    dockToolState = ctx.dockToolState.copy(hideHandModeControls = false),
                    toolCallbacks = ctx.dockToolCallbacks,
                    dockHeight = metrics.effectiveBottomDockHeightDp.dp
                )
            }
        )
    )
}

@Composable
private fun IosOneHandedSideRailSlot(
    dockOnRightEdge: Boolean,
    ctx: IosDeckSharedPaneContext,
    useIntegratedDuoIme: Boolean
) {
    val metrics = ctx.metrics
    if (metrics.effectiveSideRailWidthDp <= 0f) return
    val settings = ctx.settings
    val theaterSignals = LocalTheaterSignalBus.current
    val railOnKeyDown: (KeySpec) -> Unit = if (useIntegratedDuoIme) {
        { spec ->
            theaterSignals?.recordKeySpec(spec)
            ctx.extensionRouter.dispatchSideRailKey(spec)
        }
    } else {
        ctx.gridBindings.onKeyDown
    }
    val railOnKeyUp: (KeySpec, Boolean) -> Unit = if (useIntegratedDuoIme) {
        { _, _ -> }
    } else {
        ctx.gridBindings.onKeyUp
    }
    CompositionLocalProvider(
        LocalSideRailMotionSuppressed provides settings.visualTheme.isEink,
        LocalKeySoundStyle provides settings.soundStyle,
        LocalBandInstrumentConfig provides settings.resolveBandInstrumentConfig()
    ) {
        OneHandedSideRail(
            dockOnRightEdge = dockOnRightEdge,
            widthDp = metrics.effectiveSideRailWidthDp,
            collapsed = settings.oneHandedSideRailCollapsed,
            canExpand = metrics.canExpandSideRail,
            bottomPaddingDp = metrics.effectiveBottomPaddingDp,
            modifiers = ctx.modifiers,
            hapticEnabled = settings.hapticEnabled,
            hapticStrength = settings.hapticStrength,
            soundEnabled = settings.soundEnabled,
            soundVolume = settings.soundVolume,
            feedbackController = ctx.feedbackPort,
            auroraPhaseRad = ctx.auroraMotion.phaseRad,
            auroraEnergy = ctx.effectiveAuroraEnergy(),
            onStrikeContact = ctx.onStrikeContact,
            onKeyDown = railOnKeyDown,
            onKeyUp = railOnKeyUp,
            onSetCollapsed = ctx.layoutActions.onSetSideRailCollapsed,
            modifier = Modifier.iosDeckDim(ctx)
        )
    }
}
