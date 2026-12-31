/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")
@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package dev.duoshell.app.ios

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import dev.duoime.core.model.FeedbackKey
import dev.duoime.embed.KeyboardHostCallbacks
import dev.duoshell.app.feedback.LocalDeckKeyFeedbackPort
import dev.duoshell.app.feedback.LocalKeyMotionSuppressed
import dev.duoshell.app.ime.duo.IntegratedExtensionButtonRouter
import dev.duoshell.app.ime.duo.KeyboardModeQuickSwitch
import dev.duoshell.app.ime.duo.LocalKeyboardModeQuickSwitch
import dev.duoshell.app.platform.SettingsKeyValueStore
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.AppSettingsRepository
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DeckInputScenario
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ssh.HostProfile
import dev.duoshell.app.ssh.OutOfBandExecSession
import dev.duoshell.app.ui.DeckOverlayAnchorState
import dev.duoshell.app.ui.OledScreensaverState
import dev.duoshell.app.ui.components.AuroraMotionState
import dev.duoshell.app.ui.components.EnglishBubbleUiState
import dev.duoshell.app.ui.components.ExpandedWhiteboardModal
import dev.duoshell.app.ui.components.HerdrBoardModalCallbacks
import dev.duoshell.app.ui.components.HerdrBoardPollingConfig
import dev.duoshell.app.ui.components.HerdrBoardState
import dev.duoshell.app.ui.components.HostTelemetryState
import dev.duoshell.app.ui.components.LocalOrbitalTelemetryFeed
import dev.duoshell.app.ui.components.LocalSketchHapticSettings
import dev.duoshell.app.ui.components.LocalSketchSendTrigger
import dev.duoshell.app.ui.components.LocalSketchTheaterSceneJson
import dev.duoshell.app.ui.components.LocalSketchToTheaterAction
import dev.duoshell.app.ui.components.LocalTheaterDisplaySignalPort
import dev.duoshell.app.ui.components.LocalTheaterRotationBinding
import dev.duoshell.app.ui.components.LocalTheaterSignalBus
import dev.duoshell.app.ui.components.LocalTrackpadPointerBindings
import dev.duoshell.app.ui.components.LocalWhiteboardInputOwner
import dev.duoshell.app.ui.components.ScreensaverDisplayState
import dev.duoshell.app.ui.components.ScreensaverOverlayConfig
import dev.duoshell.app.ui.components.ScreensaverSessionSnapshot
import dev.duoshell.app.ui.components.SharedExpandedHerdrBoardModal
import dev.duoshell.app.ui.components.SharedHerdrBoardPollingEffect
import dev.duoshell.app.ui.components.SharedOledScreensaverOverlay
import dev.duoshell.app.ui.components.SharedTelemetryPollingEffect
import dev.duoshell.app.ui.components.SketchHapticSettings
import dev.duoshell.app.ui.components.TelemetryPollingRequest
import dev.duoshell.app.ui.components.TheaterSignalBus
import dev.duoshell.app.ui.components.applyActiveTerminalFontSizeUpdate
import dev.duoshell.app.ui.components.resolveTerminalConnectionBannerSpec
import dev.duoshell.app.ui.components.stepActiveTerminalFontSize
import dev.duoshell.app.ui.components.toHerdrBoardStrings
import dev.duoshell.app.ui.components.toOrbitalFeed
import dev.duoshell.app.ui.dock.SessionDockState
import dev.duoshell.app.ui.dock.resolveNextCloseArmedSessionId
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.isLiveBoardSlotVisible
import dev.duoshell.app.ui.isTelemetrySlotVisible
import dev.duoshell.app.ui.theme.isEink
import dev.duoshell.terminal.InlineImePreEdit
import dev.duoshell.terminal.LocalTerminalPalette
import dev.duoshell.terminal.TerminalCursorAnchor
import dev.duoshell.terminal.TerminalPaletteRegistry
import dev.duoshell.terminal.TerminalPointerController
import kotlinx.coroutines.flow.drop
import platform.UIKit.UIImage
import platform.UIKit.UIPasteboard

private const val UTI_PUBLIC_PNG = "public.png"

internal data class IosRootServices(
    val sessionController: IosDuoShellSessionController,
    val settingsRepo: AppSettingsRepository,
    val settingsStore: SettingsKeyValueStore,
    val feedbackBridge: IosHostFeedbackBridge,
    val modalController: IosModalHostController,
    val hostModalBridge: IosHostModalBridge
)

internal data class IosRootViewportState(
    val settings: AppSettings,
    val hwKeyboardAutoHide: Boolean,
    val isAppForeground: Boolean,
    val services: IosRootServices,
    val inputRuntime: IosDeckInputRuntime,
    val layoutActions: IosDeckLayoutActions,
    val visibilityHost: IosDeckVisibilityHost,
    val imeBindings: IosDuoImeEmbedBindings,
    val extensionRouter: IntegratedExtensionButtonRouter,
    val anchors: DeckOverlayAnchorState,
    val auroraMotion: AuroraMotionState,
    val screensaver: OledScreensaverState,
    val pointerController: TerminalPointerController,
    val quickShelfHistory: IosQuickShelfHistoryState,
    val bayCallbacks: IosBayRuntimeCallbacks,
    val theaterSignals: TheaterSignalBus,
    val whiteboardHost: IosWhiteboardHostState,
    val telemetryState: HostTelemetryState,
    val herdrBoardState: HerdrBoardState,
    val bookReaderHost: IosBookReaderHostState,
    val expandedHerdrBoardOpen: Boolean,
    val onExpandHerdrBoard: () -> Unit,
    val onCloseExpandedHerdrBoard: () -> Unit,
    val onKeyStrike: () -> Unit,
    val onMarkInteraction: () -> Unit,
    val onOpenQuickMenu: () -> Unit,
    val onCloseQuickMenu: () -> Unit,
    val quickMenuOpen: Boolean,
    val copiedBadgeSeq: Long,
    val einkRefreshSeq: Long,
    val onSelectionCopied: () -> Unit,
    val onCopyTerminalText: (String) -> Unit,
    val onTriggerEinkRefresh: () -> Unit,
    val bannerDismissedKey: String?,
    val onDismissBanner: (String?) -> Unit
)

@Composable
internal fun rememberIosSessionDockState(
    tabs: List<IosSessionTabSnapshot>,
    activeTabId: String?,
    hapticEnabled: Boolean,
    sessionController: IosDuoShellSessionController
): SessionDockState {
    var closeArmedTabId by remember { mutableStateOf<String?>(null) }
    val mappedTabs = remember(tabs) { mapIosTabsToSessionItems(tabs) }
    return remember(mappedTabs, activeTabId, closeArmedTabId, hapticEnabled, sessionController) {
        SessionDockState(
            tabs = mappedTabs,
            activeTabId = activeTabId,
            closeArmedTabId = closeArmedTabId,
            hapticEnabled = hapticEnabled,
            onSelectTab = sessionController::selectTab,
            onToggleCloseArm = { id, isSandbox, isLongPress ->
                closeArmedTabId = resolveNextCloseArmedSessionId(closeArmedTabId, id, isSandbox, isLongPress)
            },
            onCloseTab = sessionController::closeTab,
            onClearCloseArm = { closeArmedTabId = null },
            onCreateTab = { sessionController.createLocalTab() }
        )
    }
}

@Composable
internal fun IosRootDeckOverlayLayer(
    state: IosRootViewportState,
    ctx: IosDeckSharedPaneContext,
    viewportBindings: IosTerminalViewportBindings,
    englishBubbleState: EnglishBubbleUiState,
    activeScenario: DeckInputScenario
) {
    val isOverlayActive = state.visibilityHost.isSingleScreenOverlayActive()
    val deckVisible = state.visibilityHost.isDeckVisible()
    val trackpadPointerBindings = rememberIosTrackpadPointerBindings(
        pointerController = state.pointerController,
        services = state.services,
        inputRuntime = state.inputRuntime,
        onMarkInteraction = state.onMarkInteraction,
        onCopyLocalText = state.onCopyTerminalText
    )
    val modeQuickSwitch = remember(ctx.effectiveKeyboardMode, state.layoutActions) {
        KeyboardModeQuickSwitch(
            activeMode = ctx.effectiveKeyboardMode,
            onSelectMode = state.layoutActions.onSelectKeyboardMode
        )
    }
    val rotationBinding = rememberIosTheaterRotationBinding(ctx.settings, state.layoutActions)
    val sketchSendTrigger: ((() -> Unit) -> Unit) = remember(state.whiteboardHost) {
        { switchSlot -> state.whiteboardHost.sendToTheater(switchSlot) }
    }
    val activeOobSession = ctx.liveBay.activeOobSession
    val orbitalTelemetryFeedProvider = remember(state.telemetryState, activeOobSession?.id) {
        { state.telemetryState.snapshotFor(activeOobSession?.id).toOrbitalFeed() }
    }
    CompositionLocalProvider(
        LocalKeyMotionSuppressed provides ctx.settings.visualTheme.isEink,
        LocalDeckKeyFeedbackPort provides state.inputRuntime.feedbackPort,
        LocalTrackpadPointerBindings provides trackpadPointerBindings,
        LocalKeyboardModeQuickSwitch provides modeQuickSwitch,
        LocalTheaterSignalBus provides state.theaterSignals,
        LocalTheaterDisplaySignalPort provides state.theaterSignals,
        LocalTheaterRotationBinding provides rotationBinding,
        LocalOrbitalTelemetryFeed provides orbitalTelemetryFeedProvider,
        LocalSketchTheaterSceneJson provides ctx.settings.sketchTheaterSceneJson,
        LocalSketchHapticSettings provides SketchHapticSettings(
            enabled = ctx.settings.hapticEnabled,
            strength = ctx.settings.hapticStrength
        ),
        LocalSketchSendTrigger provides sketchSendTrigger,
        LocalWhiteboardInputOwner provides ctx.whiteboardInputOwner
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val (orbitX, orbitY) = state.screensaver.orbitOffsetPx
                    translationX = orbitX
                    translationY = orbitY
                }
        ) {
            IosActiveDeckHost(
                ctx,
                viewportBindings,
                state.anchors,
                state.visibilityHost,
                state.hwKeyboardAutoHide,
                state.onOpenQuickMenu
            )
            IosCandidateOverlays(ctx, state.anchors, englishBubbleState, deckVisible, isOverlayActive)
        }
        IosExpandedOverlayModals(state, ctx, activeOobSession, deckVisible, isOverlayActive, activeScenario)
    }
}

@Suppress("LongParameterList")
@Composable
private fun IosExpandedOverlayModals(
    state: IosRootViewportState,
    ctx: IosDeckSharedPaneContext,
    activeOobSession: OutOfBandExecSession?,
    deckVisible: Boolean,
    isOverlayActive: Boolean,
    activeScenario: DeckInputScenario
) {
    if (state.quickMenuOpen) {
        IosRootQuickMenuOverlay(
            state = IosQuickMenuHostState(
                ctx.settings,
                LocalTerminalPalette.current.isMonochrome,
                deckVisible,
                isOverlayActive,
                activeScenario
            ),
            actions = IosQuickMenuActions(
                layoutActions = state.layoutActions,
                onToggleDeckVisibility = { state.visibilityHost.toggleDeckVisibility(state.hwKeyboardAutoHide) },
                onDockSingleScreenDeck = { state.visibilityHost.dockSingleScreenDeck(state.hwKeyboardAutoHide) },
                onTriggerEinkRefresh = state.onTriggerEinkRefresh,
                onEnterScreensaver = {
                    state.onCloseQuickMenu()
                    state.screensaver.activateManualScreensaver()
                },
                onOpenSettings = ctx.onOpenSettings,
                onDismiss = state.onCloseQuickMenu
            )
        )
    }
    if (state.whiteboardHost.expandedModalOpen) {
        val wbBindings = ctx.whiteboardBindings ?: state.whiteboardHost.toSurfaceBindings()
        val sendToTheater: () -> Unit = remember(state.whiteboardHost) {
            { state.whiteboardHost.sendToTheater(null) }
        }
        CompositionLocalProvider(LocalSketchToTheaterAction provides sendToTheater) {
            ExpandedWhiteboardModal(
                bindings = wbBindings,
                onDismiss = { state.whiteboardHost.expandedModalOpen = false }
            )
        }
    }
    if (state.expandedHerdrBoardOpen) {
        SharedExpandedHerdrBoardModal(
            boardState = state.herdrBoardState,
            activeSession = activeOobSession,
            callbacks = HerdrBoardModalCallbacks(
                onSelectTarget = state.layoutActions.onSelectHerdrBoardTarget,
                onRefresh = state.herdrBoardState::requestImmediateRefresh,
                onMarkInteraction = state.onMarkInteraction,
                onDismiss = state.onCloseExpandedHerdrBoard
            )
        )
    }
    IosBookReaderModalSlot(
        bookReaderHost = state.bookReaderHost,
        settings = state.settings,
        settingsRepo = state.services.settingsRepo,
        modalController = state.services.modalController,
        onCopyText = { copied ->
            state.onMarkInteraction()
            UIPasteboard.generalPasteboard.string = copied
            state.quickShelfHistory.recordClipboard(copied)
        },
        onMarkInteraction = state.onMarkInteraction
    )
    IosUnifiedModalsHost(settings = state.settings, metrics = ctx.metrics, services = state.services)
    IosScreensaverOverlaySlot(state)
}

@Composable
private fun IosScreensaverOverlaySlot(state: IosRootViewportState) {
    val active = state.screensaver.isScreensaverActive
    val tabs by state.services.sessionController.tabs.collectAsState()
    val connectionState by state.services.sessionController.connectionState.collectAsState()
    val activeTab = tabs.firstOrNull { it.isActive }
    val (mappedState, _) = mapIosConnectionState(connectionState, hasProfile = activeTab?.profileId != null)
    val snapshot = if (active) {
        ScreensaverSessionSnapshot(
            sessionTitle = activeTab?.title,
            connectionState = mappedState,
            lastTerminalOutputRealtimeMs = state.screensaver.lastTerminalOutputRealtimeMs
        )
    } else {
        ScreensaverSessionSnapshot()
    }
    val onWake: () -> Unit = remember(state.screensaver) { { state.screensaver.dismissScreensaver() } }
    SharedOledScreensaverOverlay(
        displayState = ScreensaverDisplayState(
            active = active,
            isUiStarted = state.isAppForeground
        ),
        session = snapshot,
        onWake = onWake,
        config = ScreensaverOverlayConfig(
            screensaverWindowBrightness = state.settings.screensaverWindowBrightness
        )
    )
}

@Suppress("LongParameterList")
@Composable
private fun IosActiveDeckHost(
    ctx: IosDeckSharedPaneContext,
    viewportBindings: IosTerminalViewportBindings,
    anchors: DeckOverlayAnchorState,
    visibilityHost: IosDeckVisibilityHost,
    hwKeyboardAutoHide: Boolean,
    onOpenQuickMenu: () -> Unit
) {
    val renderTerminal: @Composable (Modifier, Float, ((Int) -> Unit)?) -> Unit =
        { terminalMod, panPx, onTerminalHeightPx ->
            IosTerminalViewportPane(viewportBindings, panPx, onTerminalHeightPx, terminalMod)
        }
    when {
        visibilityHost.isSingleScreenOverlayActive() -> IosOverlayDeckPane(
            overlayKeyboardVisible = visibilityHost.state.singleScreenOverlayVisible,
            cursorAnchor = anchors.terminalCursorAnchor,
            ctx = ctx,
            actions = IosOverlayPaneActions(
                onToggleOverlayKeyboard = { visibilityHost.toggleDeckVisibility(hwKeyboardAutoHide) },
                onDockOverlayBack = { visibilityHost.dockSingleScreenDeck(hwKeyboardAutoHide) },
                onOpenQuickMenu = onOpenQuickMenu
            ),
            renderTerminal = renderTerminal
        )
        ctx.metrics.isPortraitLayout -> IosPortraitDeckPane(ctx, renderTerminal)
        ctx.settings.handMode == DeckHandMode.SPLIT -> IosTwoHandedSplitDeckPane(ctx, renderTerminal)
        else -> IosOneHandedDeckPane(ctx, renderTerminal)
    }
}

@Suppress("LongParameterList")
@Composable
internal fun rememberIosViewportBindings(
    services: IosRootServices,
    fontSizeSp: Float,
    processRowFontScale: Float,
    pointerController: TerminalPointerController,
    copiedBadgeSeq: Long,
    einkRefreshSeq: Long,
    bannerDismissedKey: String?,
    hwKeyboardAutoHide: Boolean,
    inlinePreEdit: InlineImePreEdit?,
    visibilityHost: IosDeckVisibilityHost,
    onSelectionCopied: () -> Unit,
    onLocalSelectionCopy: (String) -> Unit,
    onMarkInteraction: () -> Unit,
    onTriggerEinkRefresh: () -> Unit,
    onDismissBanner: (String?) -> Unit,
    onCursorAnchorChanged: (TerminalCursorAnchor?) -> Unit,
    onTerminalPaneBoundsChanged: (Offset, Int) -> Unit,
    onSelectFontSize: ((Float) -> Unit)? = null
): IosTerminalViewportBindings {
    val connectionState by services.sessionController.connectionState.collectAsState()
    val statusMessage by services.sessionController.statusMessage.collectAsState()
    val activeProfile by services.sessionController.activeProfile.collectAsState()
    val tabs by services.sessionController.tabs.collectAsState()
    val activeEmulator by services.sessionController.activeEmulator.collectAsState()
    val activeTab = tabs.firstOrNull { it.isActive }
    val activeTabId = activeTab?.id
    val lastAttemptedByTab = remember { mutableStateMapOf<String, HostProfile>() }

    LaunchedEffect(activeTabId, activeProfile) {
        val profile = activeProfile
        if (activeTabId != null && profile != null) {
            lastAttemptedByTab[activeTabId] = profile
        }
    }
    LaunchedEffect(tabs) {
        val liveIds = tabs.mapTo(mutableSetOf()) { it.id }
        lastAttemptedByTab.keys.retainAll(liveIds)
    }

    val (activeConnState, activeDisconnectReason) = mapIosConnectionState(
        state = connectionState,
        hasProfile = activeTab?.profileId != null
    )
    val bannerKey = "$activeTabId|$connectionState|$statusMessage"
    val bannerSpec = resolveTerminalConnectionBannerSpec(
        isSandbox = activeTab?.profileId == null && connectionState != IosSshConnectionState.ERROR,
        connectionState = activeConnState,
        disconnectReason = activeDisconnectReason,
        bannerMessage = statusMessage,
        bannerDismissed = bannerDismissedKey == bannerKey,
        strings = LocalAppStrings.current
    )
    val currentAutoHide = rememberUpdatedState(hwKeyboardAutoHide)
    val currentBannerKey = rememberUpdatedState(bannerKey)
    val currentActiveTabId = rememberUpdatedState(activeTabId)
    val currentActiveProfile = rememberUpdatedState(activeProfile)
    val currentOnSelectFontSize = rememberUpdatedState(onSelectFontSize)

    return remember(
        services,
        activeEmulator,
        fontSizeSp,
        processRowFontScale,
        pointerController,
        copiedBadgeSeq,
        einkRefreshSeq,
        bannerSpec,
        inlinePreEdit,
        onLocalSelectionCopy,
        onMarkInteraction
    ) {
        IosTerminalViewportBindings(
            sessionController = services.sessionController,
            activeEmulator = activeEmulator,
            fontSizeSp = fontSizeSp,
            processRowFontScale = processRowFontScale,
            pointerController = pointerController,
            copiedBadgeSeq = copiedBadgeSeq,
            einkRefreshSeq = einkRefreshSeq,
            connectionBannerSpec = bannerSpec,
            inlinePreEdit = inlinePreEdit,
            onSelectionCopied = onSelectionCopied,
            onLocalSelectionCopy = onLocalSelectionCopy,
            onTriggerEinkRefresh = onTriggerEinkRefresh,
            onRetryConnection = {
                onMarkInteraction()
                val target = currentActiveProfile.value ?: currentActiveTabId.value?.let { lastAttemptedByTab[it] }
                if (target != null) {
                    onDismissBanner(null)
                    services.sessionController.connect(target)
                } else {
                    services.modalController.openHostManager()
                }
            },
            onDismissBanner = {
                onMarkInteraction()
                onDismissBanner(currentBannerKey.value)
            },
            onTapTerminal = {
                onMarkInteraction()
                visibilityHost.onTerminalTap(currentAutoHide.value)
            },
            onFontSizeChange = { nextSp ->
                onMarkInteraction()
                val override = currentOnSelectFontSize.value
                if (override != null) {
                    override(nextSp)
                } else {
                    setIosTerminalFontSizeSp(services.settingsRepo, nextSp)
                }
            },
            onCursorAnchorChanged = onCursorAnchorChanged,
            onTerminalPaneBoundsChanged = onTerminalPaneBoundsChanged
        )
    }
}

internal fun copyPngBytesToIosPasteboard(pngBytes: ByteArray) {
    if (pngBytes.isEmpty()) return
    val nsData = byteArrayToNSData(pngBytes)
    val uiImage = UIImage.imageWithData(nsData)
    if (uiImage != null) {
        UIPasteboard.generalPasteboard.image = uiImage
    } else {
        UIPasteboard.generalPasteboard.setData(nsData, forPasteboardType = UTI_PUBLIC_PNG)
    }
}

internal fun createIosKeyboardHostCallbacks(
    feedbackBridge: IosHostFeedbackBridge,
    onKeyStrike: () -> Unit,
    onDismiss: () -> Unit,
    onFeedbackKeyTap: (FeedbackKey) -> Unit = {}
): KeyboardHostCallbacks = KeyboardHostCallbacks(
    onDismissRequested = onDismiss,
    onFeedbackKey = { key ->
        onKeyStrike()
        onFeedbackKeyTap(key)
        feedbackBridge.performKeyHaptic(strong = false)
    },
    onRepeatFeedbackKey = {
        onKeyStrike()
        feedbackBridge.performKeyHaptic(strong = false)
    },
    onFlickArmed = {
        onKeyStrike()
        feedbackBridge.performKeyHaptic(strong = true)
    }
)

@Composable
internal fun IosLiveBayPollingEffects(
    state: IosRootViewportState,
    activeOobSession: OutOfBandExecSession?,
    activeSessionIds: Set<String>,
    isPortraitLayout: Boolean
) {
    val settings = state.settings
    val deckVisible = state.visibilityHost.isDeckVisible()
    val boardActive = state.visibilityHost.state.portraitBoardActive
    val services = state.services
    val herdrBoardState = state.herdrBoardState
    DisposableEffect(services.modalController, services.settingsRepo, services.sessionController, herdrBoardState) {
        val stepHandler: (Float) -> Unit = { deltaSp ->
            val focused = services.sessionController.activeHerdrTerminal.value
            val snap = herdrBoardState.snapshotFor(services.sessionController.activeTabId.value)
            services.settingsRepo.update { current ->
                stepActiveTerminalFontSize(current, deltaSp, focused, snap).first
            }
        }
        val setHandler: (Float) -> Unit = { nextSp ->
            val focused = services.sessionController.activeHerdrTerminal.value
            val snap = herdrBoardState.snapshotFor(services.sessionController.activeTabId.value)
            services.settingsRepo.update { current ->
                applyActiveTerminalFontSizeUpdate(current, nextSp, focused, snap).first
            }
        }
        services.modalController.activeFontStepHandler = stepHandler
        services.modalController.activeFontSetHandler = setHandler
        onDispose {
            if (services.modalController.activeFontStepHandler === stepHandler) {
                services.modalController.activeFontStepHandler = null
            }
            if (services.modalController.activeFontSetHandler === setHandler) {
                services.modalController.activeFontSetHandler = null
            }
        }
    }
    SharedTelemetryPollingEffect(
        telemetryState = state.telemetryState,
        request = TelemetryPollingRequest(
            activeSession = activeOobSession,
            activeSessionIds = activeSessionIds,
            isTelemetrySlotVisible = isTelemetrySlotVisible(
                settings = settings,
                isPortraitLayout = isPortraitLayout,
                dualScreenActive = false,
                deckVisible = deckVisible,
                boardActive = boardActive
            ),
            protectionStage = state.screensaver.protectionStage,
            isUiStarted = state.isAppForeground,
            supportsLocalTelemetry = false
        )
    )
    SharedHerdrBoardPollingEffect(
        boardState = state.herdrBoardState,
        activeSession = activeOobSession,
        activeSessionIds = activeSessionIds,
        config = HerdrBoardPollingConfig(
            isLiveBoardSlotVisible = isLiveBoardSlotVisible(
                settings = settings,
                isPortraitLayout = isPortraitLayout,
                dualScreenActive = false,
                deckVisible = deckVisible,
                boardActive = boardActive
            ) || state.expandedHerdrBoardOpen,
            protectionStage = state.screensaver.protectionStage,
            configuredTarget = settings.herdrBoardTarget,
            configuredHint = settings.herdrBoardHint,
            isEinkTheme = settings.visualTheme == DeckVisualTheme.EINK_MONOCHROME,
            strings = LocalAppStrings.current.overlays.toHerdrBoardStrings(),
            terminalPaletteSpec = TerminalPaletteRegistry.specFor(settings.effectiveTerminalPaletteId()),
            isUiStarted = state.isAppForeground
        )
    )
}

@Suppress("LongParameterList")
@Composable
internal fun BindIosModalScreensaverSync(
    modalController: IosModalHostController,
    quickMenuOpen: Boolean,
    expandedWhiteboardOpen: Boolean,
    expandedHerdrBoardOpen: Boolean,
    screensaver: OledScreensaverState,
    theaterSignals: TheaterSignalBus
) {
    LaunchedEffect(quickMenuOpen, modalController) {
        modalController.updateQuickMenuOpen(quickMenuOpen)
    }
    LaunchedEffect(expandedWhiteboardOpen, modalController) {
        modalController.expandedWhiteboardOpen = expandedWhiteboardOpen
    }
    LaunchedEffect(expandedHerdrBoardOpen, modalController) {
        modalController.expandedHerdrBoardOpen = expandedHerdrBoardOpen
    }
    LaunchedEffect(screensaver.isScreensaverActive, modalController) {
        modalController.updateScreensaverActive(screensaver.isScreensaverActive)
    }
    LaunchedEffect(modalController, screensaver, theaterSignals) {
        modalController.hardwareInteractionSeq.drop(1).collect {
            val wasScreensaver = screensaver.isScreensaverActive
            screensaver.dismissScreensaver()
            if (!wasScreensaver) {
                theaterSignals.recordAlternatingStrike()
            }
        }
    }
}
