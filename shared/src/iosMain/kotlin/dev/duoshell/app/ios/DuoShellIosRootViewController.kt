/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.window.ComposeUIViewController
import dev.duoime.core.model.QuickPin
import dev.duoime.core.sketch.SketchMode
import dev.duoime.embed.HostChrome
import dev.duoime.embed.PlatformLocale
import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoshell.app.ime.duo.DuoShellDuoThemeMapper
import dev.duoshell.app.ime.duo.DuoShellTerminalExtensionSpec
import dev.duoshell.app.ime.duo.DuoShellTerminalInputSink
import dev.duoshell.app.ime.duo.feedbackKeyToDuoShellSpec
import dev.duoshell.app.ime.duo.rememberIosDuoImeState
import dev.duoshell.app.ime.duo.shouldRecordDuoImeTheaterStrike
import dev.duoshell.app.platform.DuoShellPlatformCapabilities
import dev.duoshell.app.platform.LocalPlatformCapabilities
import dev.duoshell.app.platform.NSUserDefaultsSettingsStore
import dev.duoshell.app.platform.SettingsKeyValueStore
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.AppSettingsRepository
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.settings.KeyboardMode
import dev.duoshell.app.settings.resolveActiveInputScenario
import dev.duoshell.app.settings.resolveEffectiveKeyboardMode
import dev.duoshell.app.ui.DeckViewportMetrics
import dev.duoshell.app.ui.OledTerminalOutputSource
import dev.duoshell.app.ui.components.HerdrBoardState
import dev.duoshell.app.ui.components.HostTelemetryState
import dev.duoshell.app.ui.components.IntegratedKeyboardMountContext
import dev.duoshell.app.ui.components.ModifierIndicatorState
import dev.duoshell.app.ui.components.TheaterSessionSource
import dev.duoshell.app.ui.components.TheaterSignalBus
import dev.duoshell.app.ui.components.WhiteboardInputOwner
import dev.duoshell.app.ui.components.WhiteboardSurfaceBindings
import dev.duoshell.app.ui.components.applyActiveTerminalFontSizeUpdate
import dev.duoshell.app.ui.components.rememberAuroraMotionState
import dev.duoshell.app.ui.components.rememberSharedTerminalPointerController
import dev.duoshell.app.ui.components.resolveEffectiveTerminalFontSize
import dev.duoshell.app.ui.dock.SessionDockState
import dev.duoshell.app.ui.dock.SharedDockToolCallbacks
import dev.duoshell.app.ui.dock.SharedDockToolState
import dev.duoshell.app.ui.dock.rememberEffectiveBottomDockHeightDp
import dev.duoshell.app.ui.dock.rememberEffectiveDualScreenDockHeightsDp
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.i18n.rememberAppStrings
import dev.duoshell.app.ui.i18n.rememberSystemLanguageTag
import dev.duoshell.app.ui.i18n.resolveEffectivePlatformLocale
import dev.duoshell.app.ui.rememberDeckOverlayAnchorState
import dev.duoshell.app.ui.rememberSharedOledScreensaverState
import dev.duoshell.app.ui.resolveDeckViewportMetrics
import dev.duoshell.app.ui.resolveInlinePreEdit
import dev.duoshell.app.ui.theme.DuoShellTheme
import dev.duoshell.app.ui.theme.LocalChineseVariant
import dev.duoshell.app.ui.theme.LocalCyberMonoTypeface
import dev.duoshell.app.ui.theme.LocalEinkKaleidoAccent
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import dev.duoshell.terminal.LocalTerminalPalette
import dev.duoshell.terminal.TerminalPaletteRegistry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import platform.UIKit.UIPasteboard
import platform.UIKit.UIViewController

private val IOS_DUOIME_PINS = listOf(QuickPin.SKETCH, QuickPin.SCHEME_SWITCH)

/**
 * Swift-callable controller synchronizing physical hardware-keyboard presence (`GCKeyboard`) with
 * the Compose on-screen deck's auto-collapse state while preserving 1-tap manual override.
 */
class IosDeckVisibilityController {
    private val _hardwareKeyboardAutoHide = MutableStateFlow(false)
    val hardwareKeyboardAutoHide: StateFlow<Boolean> = _hardwareKeyboardAutoHide

    fun setHardwareKeyboardAutoHide(autoHideActive: Boolean) {
        _hardwareKeyboardAutoHide.value = autoHideActive
    }
}

/**
 * Primary Swift-callable `UIViewController` entrypoint exported by `DuoShellShared.framework`.
 */
@Suppress("FunctionNaming", "ktlint:standard:function-naming", "LongParameterList")
fun DuoShellIosRootViewController(
    transportFactory: IosSshTransportFactory? = null,
    credentialStore: IosCredentialStoreBridge = InMemoryIosCredentialStoreBridge(),
    feedbackBridge: IosHostFeedbackBridge = DefaultIosHostFeedbackBridge(),
    settingsStore: SettingsKeyValueStore = NSUserDefaultsSettingsStore(),
    sessionController: IosDuoShellSessionController? = null,
    settingsRepo: AppSettingsRepository? = null,
    deckVisibilityController: IosDeckVisibilityController? = null,
    modalController: IosModalHostController? = null,
    hostModalBridge: IosHostModalBridge? = null
): UIViewController = ComposeUIViewController {
    val resolvedSettingsRepo = remember(settingsRepo, settingsStore) {
        settingsRepo ?: AppSettingsRepository(store = settingsStore, isEinkDevice = false)
    }
    val resolvedDeckVisibility = remember(deckVisibilityController) {
        deckVisibilityController ?: IosDeckVisibilityController()
    }
    val resolvedModalController = remember(modalController) {
        modalController ?: IosModalHostController()
    }
    val resolvedHostModalBridge = remember(hostModalBridge) {
        hostModalBridge ?: DefaultInMemoryIosHostModalBridge()
    }
    val ownsController = sessionController == null
    val resolvedController = remember(sessionController, transportFactory, credentialStore, settingsStore) {
        sessionController ?: IosDuoShellSessionController(
            transportFactory = transportFactory,
            credentialStore = credentialStore,
            profileStore = settingsStore
        )
    }
    DisposableEffect(resolvedController, ownsController) {
        onDispose {
            if (ownsController) resolvedController.dispose()
        }
    }
    DuoShellIosRootComposable(
        sessionController = resolvedController,
        settingsRepo = resolvedSettingsRepo,
        settingsStore = settingsStore,
        feedbackBridge = feedbackBridge,
        deckVisibilityController = resolvedDeckVisibility,
        modalController = resolvedModalController,
        hostModalBridge = resolvedHostModalBridge
    )
}

/**
 * Unified iOS Compose root consuming the exact same theme, i18n, split/one-handed/portrait/overlay
 * deck layouts, ortholinear thumb matrices, candidate bars, docks, quick menu, and modals as Android.
 */
@Suppress("LongParameterList")
@Composable
fun DuoShellIosRootComposable(
    sessionController: IosDuoShellSessionController,
    settingsRepo: AppSettingsRepository,
    settingsStore: SettingsKeyValueStore = remember { NSUserDefaultsSettingsStore() },
    feedbackBridge: IosHostFeedbackBridge = DefaultIosHostFeedbackBridge(),
    deckVisibilityController: IosDeckVisibilityController = remember { IosDeckVisibilityController() },
    modalController: IosModalHostController = remember { IosModalHostController() },
    hostModalBridge: IosHostModalBridge = remember { DefaultInMemoryIosHostModalBridge() }
) {
    val settings by settingsRepo.settings.collectAsState()
    val hwKeyboardAutoHide by deckVisibilityController.hardwareKeyboardAutoHide.collectAsState()
    val appStrings = rememberAppStrings(settings.appLanguage)
    val systemLanguageTag = rememberSystemLanguageTag()
    val uiLocale = remember(settings.appLanguage, systemLanguageTag) {
        resolveEffectivePlatformLocale(settings.appLanguage, systemLanguageTag)
    }
    val einkKaleidoAccent = settings.isKaleidoAccentActive()
    val paletteId = settings.effectiveTerminalPaletteId()
    val terminalPalette = remember(paletteId) { TerminalPaletteRegistry.specFor(paletteId) }
    val services = remember(
        sessionController,
        settingsRepo,
        settingsStore,
        feedbackBridge,
        modalController,
        hostModalBridge
    ) {
        IosRootServices(
            sessionController,
            settingsRepo,
            settingsStore,
            feedbackBridge,
            modalController,
            hostModalBridge
        )
    }

    DuoShellTheme(
        visualTheme = settings.visualTheme,
        neonGlassIntensity = settings.neonGlassIntensity
    ) {
        CompositionLocalProvider(
            LocalAppStrings provides appStrings,
            LocalPlatformCapabilities provides DuoShellPlatformCapabilities.IosDefault,
            LocalTerminalPalette provides terminalPalette,
            LocalChineseVariant provides settings.chineseVariant,
            LocalEinkKaleidoAccent provides einkKaleidoAccent
        ) {
            IosRootDeckContent(settings, hwKeyboardAutoHide, einkKaleidoAccent, uiLocale, services)
        }
    }
}

@Composable
private fun IosRootDeckContent(
    settings: AppSettings,
    hwKeyboardAutoHide: Boolean,
    einkKaleidoAccent: Boolean,
    uiLocale: PlatformLocale,
    services: IosRootServices
) {
    val visibilityHost = remember { IosDeckVisibilityHost() }
    val quickShelfHistory = remember { IosQuickShelfHistoryState() }
    val theaterSignals = remember { TheaterSignalBus() }
    val telemetryState = remember { HostTelemetryState() }
    val herdrBoardState = remember { HerdrBoardState() }
    val bookReaderHost = rememberIosBookReaderHostState(services.sessionController, services.settingsRepo)
    val isAppForeground by services.modalController.isAppForeground.collectAsState()
    val showHostManager by services.modalController.showHostManager.collectAsState()
    val showSettings by services.modalController.showSettings.collectAsState()
    val tabs by services.sessionController.tabs.collectAsState()
    val activeEmulator by services.sessionController.activeEmulator.collectAsState()
    val activeTabId = tabs.firstOrNull { it.isActive }?.id
    val terminalPointer = rememberSharedTerminalPointerController(activeTabId)
    val currentVisualTheme = rememberUpdatedState(settings.visualTheme)
    val currentSettings = rememberUpdatedState(settings)
    var auroraStrikeSeq by remember { mutableIntStateOf(0) }
    var quickMenuOpen by remember { mutableStateOf(false) }
    var expandedHerdrBoardOpen by remember { mutableStateOf(false) }
    var copiedBadgeSeq by remember { mutableLongStateOf(0L) }
    var einkRefreshSeq by remember { mutableLongStateOf(0L) }
    var bannerDismissedKey by remember { mutableStateOf<String?>(null) }
    var expandedWhiteboardOpenFlag by remember { mutableStateOf(false) }

    val anyModalOpen = quickMenuOpen || showHostManager || showSettings ||
        expandedWhiteboardOpenFlag || expandedHerdrBoardOpen || bookReaderHost.isOpen
    val screensaver = rememberSharedOledScreensaverState(
        settings = settings,
        modalOrVoiceActive = anyModalOpen,
        isUiStarted = isAppForeground,
        outputSource = OledTerminalOutputSource(activeTabId, activeEmulator.renderVersion)
    )
    val onMarkInteraction: () -> Unit = remember(screensaver) { { screensaver.recordUserInteraction() } }
    val onKeyStrike: () -> Unit = remember(onMarkInteraction) {
        {
            onMarkInteraction()
            if (currentVisualTheme.value == DeckVisualTheme.NEON_LIQUID_GLASS) auroraStrikeSeq += 1
        }
    }
    val onCopyTerminalText: (String) -> Unit = remember(quickShelfHistory, onMarkInteraction) {
        { copied ->
            onMarkInteraction()
            UIPasteboard.generalPasteboard.string = copied
            quickShelfHistory.recordClipboard(copied)
            copiedBadgeSeq += 1L
        }
    }
    val inputRuntime = rememberIosDeckInputRuntime(services, onMarkInteraction, theaterSignals)
    val bayCallbacks = rememberIosBayRuntimeCallbacks(inputRuntime, onMarkInteraction, theaterSignals)
    val layoutActions = remember(
        services.settingsRepo,
        inputRuntime,
        visibilityHost,
        theaterSignals,
        services.sessionController,
        herdrBoardState
    ) {
        createIosDeckLayoutActions(
            settingsRepo = services.settingsRepo,
            inputRuntime = inputRuntime,
            visibilityHost = visibilityHost,
            theaterSignals = theaterSignals,
            herdrTargetContextProvider = {
                services.sessionController.activeHerdrTerminal.value to
                    herdrBoardState.snapshotFor(services.sessionController.activeTabId.value)
            }
        )
    }
    val anchors = rememberDeckOverlayAnchorState(activeTabId, settings.handMode, onMarkInteraction)
    LaunchedEffect(hwKeyboardAutoHide) { visibilityHost.applyHardwareKeyboardAutoHide(hwKeyboardAutoHide) }
    val imeBindings = rememberIosDuoImeEmbedBindings(
        settings, einkKaleidoAccent, uiLocale, services, theaterSignals, onKeyStrike, onMarkInteraction,
        onToggleHaptic = { setIosHapticEnabled(services.settingsRepo, !currentSettings.value.hapticEnabled) },
        onToggleSound = { setIosSoundEnabled(services.settingsRepo, !currentSettings.value.soundEnabled) },
        onDismiss = { visibilityHost.hideDeck(hwKeyboardAutoHide) }
    )
    val whiteboardHost = rememberIosWhiteboardHostState(
        boardState = imeBindings.duoImeState.controller.whiteboardBoardState,
        settingsRepo = services.settingsRepo,
        theaterSignals = theaterSignals,
        onMarkInteraction = onMarkInteraction
    )
    expandedWhiteboardOpenFlag = whiteboardHost.expandedModalOpen
    BindIosModalScreensaverSync(
        services.modalController,
        quickMenuOpen,
        whiteboardHost.expandedModalOpen,
        expandedHerdrBoardOpen,
        screensaver,
        theaterSignals
    )
    val auroraMotion = rememberAuroraMotionState(settings.visualTheme, auroraStrikeSeq)
    IosRootDeckViewport(
        IosRootViewportState(
            settings, hwKeyboardAutoHide, isAppForeground, services, inputRuntime, layoutActions,
            visibilityHost, imeBindings, imeBindings.extensionRouter, anchors, auroraMotion, screensaver,
            terminalPointer, quickShelfHistory, bayCallbacks, theaterSignals, whiteboardHost,
            telemetryState, herdrBoardState, bookReaderHost, expandedHerdrBoardOpen,
            onExpandHerdrBoard = {
                onMarkInteraction()
                expandedHerdrBoardOpen = true
            },
            onCloseExpandedHerdrBoard = { expandedHerdrBoardOpen = false },
            onKeyStrike, onMarkInteraction,
            onOpenQuickMenu = {
                onMarkInteraction()
                quickMenuOpen = true
            },
            onCloseQuickMenu = { quickMenuOpen = false },
            quickMenuOpen, copiedBadgeSeq, einkRefreshSeq,
            onSelectionCopied = { copiedBadgeSeq += 1L },
            onCopyTerminalText,
            onTriggerEinkRefresh = { einkRefreshSeq += 1L },
            bannerDismissedKey,
            onDismissBanner = { bannerDismissedKey = it }
        )
    )
}

@Composable
private fun rememberIosDeckInputRuntime(
    services: IosRootServices,
    onMarkInteraction: () -> Unit,
    theaterSignals: TheaterSignalBus
): IosDeckInputRuntime {
    val inputRuntime = remember(
        services.sessionController,
        services.settingsRepo,
        services.feedbackBridge,
        onMarkInteraction,
        theaterSignals
    ) {
        IosDeckInputRuntime(
            sessionController = services.sessionController,
            settingsRepo = services.settingsRepo,
            feedbackBridge = services.feedbackBridge,
            config = IosDeckInputRuntimeConfig(
                onMarkInteraction = onMarkInteraction,
                onRecordKeyImpulse = theaterSignals::recordKeySpec
            )
        )
    }
    DisposableEffect(inputRuntime) {
        inputRuntime.start()
        onDispose { inputRuntime.dispose() }
    }
    return inputRuntime
}

@Composable
private fun IosRootDeckViewport(state: IosRootViewportState) {
    val settings = state.settings
    val isOverlayActive = state.visibilityHost.isSingleScreenOverlayActive()
    val rootModifier = Modifier
        .fillMaxSize()
        .let { base -> if (isOverlayActive) base else base.windowInsetsPadding(WindowInsets.safeDrawing) }
        .onGloballyPositioned { coords -> state.anchors.updateRootPosition(coords.positionInRoot(), coords.size.width) }

    Box(modifier = Modifier.fillMaxSize().background(themeSurfaceTokens(settings.visualTheme).voidBg)) {
        BoxWithConstraints(modifier = rootModifier) {
            val dockHeightDp = rememberEffectiveBottomDockHeightDp()
            val (singleDockDp, twoRowDockDp) = rememberEffectiveDualScreenDockHeightsDp()
            val metrics = resolveDeckViewportMetrics(
                settings,
                maxWidth.value,
                maxHeight.value,
                IntSize(constraints.maxWidth, constraints.maxHeight),
                dockHeightDp,
                singleDockDp,
                twoRowDockDp
            )
            IosRootDeckViewportBody(state, metrics, isOverlayActive)
        }
    }
}

@Composable
private fun IosRootDeckViewportBody(
    state: IosRootViewportState,
    metrics: DeckViewportMetrics,
    isOverlayActive: Boolean
) {
    val settings = state.settings
    val services = state.services
    val layoutConfig = rememberIosDeckLayoutConfig()
    val imeSnapshot by state.inputRuntime.imeSnapshot.collectAsState()
    val modifiers by state.inputRuntime.modifierState.collectAsState()
    val englishBubbleState by state.inputRuntime.englishBubbleState.collectAsState()
    val duoUiState by state.imeBindings.duoImeState.controller.uiState.collectAsState()
    val tabs by services.sessionController.tabs.collectAsState()
    val activeEmulator by services.sessionController.activeEmulator.collectAsState()
    val activeOobSession by services.sessionController.activeOutOfBandSession.collectAsState()
    val activeHerdrTerminal by services.sessionController.activeHerdrTerminal.collectAsState()
    val activeTabId = tabs.firstOrNull { it.isActive }?.id

    IosLiveBayPollingEffects(
        state = state,
        activeOobSession = activeOobSession,
        activeSessionIds = tabs.mapTo(mutableSetOf()) { it.id },
        isPortraitLayout = metrics.isPortraitLayout
    )
    val activeScenario = resolveActiveInputScenario(false, metrics.isPortraitLayout, settings.handMode)
    LaunchedEffect(activeScenario) { state.inputRuntime.updateActiveInputScenario(activeScenario) }
    val effectiveKeyboardMode = resolveEffectiveKeyboardMode(
        normalizeIosKeyboardMode(settings.keyboardMode),
        isDualScreen = false,
        isPortraitLayout = metrics.isPortraitLayout,
        isSingleScreenOverlay = isOverlayActive,
        handMode = settings.handMode
    )
    val inputOwner = resolveIosWhiteboardInputOwner(
        IntegratedKeyboardMountContext(
            isIntegratedDuoIme = effectiveKeyboardMode == KeyboardMode.INTEGRATED_DUOIME,
            deckVisible = state.visibilityHost.isDeckVisible(),
            dualScreenActive = false,
            isSingleScreenOverlay = isOverlayActive,
            isPortraitLayout = metrics.isPortraitLayout,
            dualScreenBoardActive = false,
            portraitBoardActive = state.visibilityHost.state.portraitBoardActive
        ),
        duoUiState,
        state.whiteboardHost.expandedModalOpen
    )
    LaunchedEffect(inputOwner, state.whiteboardHost.boardState) {
        state.whiteboardHost.boardState.cancelActiveGesture()
    }
    val effectiveHostChrome = rememberIosEffectiveHostChrome(
        baseChrome = state.imeBindings.hostChrome,
        whiteboardHost = state.whiteboardHost,
        inputOwner = inputOwner,
        inWhiteboardMode = duoUiState.derived.sketchMode == SketchMode.WHITEBOARD,
        onMarkInteraction = state.onMarkInteraction
    )
    val effectiveImeBindings = remember(state.imeBindings, effectiveHostChrome) {
        state.imeBindings.copy(hostChrome = effectiveHostChrome)
    }
    val whiteboardBindings = remember(state.whiteboardHost, state.whiteboardHost.hostStatus) {
        state.whiteboardHost.toSurfaceBindings()
    }
    val theaterSession = remember(activeTabId, activeEmulator) {
        activeTabId?.let { TheaterSessionSource(sessionId = it, emulator = activeEmulator) }
    }
    val liveBay = remember(state.telemetryState, state.herdrBoardState, activeOobSession, state.onExpandHerdrBoard) {
        IosLiveBayBindings(state.telemetryState, state.herdrBoardState, activeOobSession, state.onExpandHerdrBoard)
    }
    val inlinePreEdit = if (effectiveKeyboardMode == KeyboardMode.CLASSIC) {
        resolveInlinePreEdit(settings.candidateCursorFollow, imeSnapshot)
    } else {
        null
    }
    val sessionDockState = rememberIosSessionDockState(
        tabs,
        activeTabId,
        settings.hapticEnabled,
        services.sessionController
    )
    val ctx = rememberIosPaneContext(
        state, metrics, layoutConfig, imeSnapshot, modifiers, effectiveKeyboardMode, effectiveImeBindings,
        whiteboardBindings, inputOwner, theaterSession, liveBay, sessionDockState
    )
    val effectiveFontSize = resolveEffectiveTerminalFontSize(
        settings,
        activeHerdrTerminal,
        state.herdrBoardState.snapshotFor(activeTabId)
    ).fontSizeSp
    val viewportBindings = rememberIosViewportBindings(
        services, effectiveFontSize, settings.agentProcessFontScale, state.pointerController,
        state.copiedBadgeSeq, state.einkRefreshSeq, state.bannerDismissedKey, state.hwKeyboardAutoHide,
        inlinePreEdit, state.visibilityHost, state.onSelectionCopied, state.onCopyTerminalText,
        state.onMarkInteraction, state.onTriggerEinkRefresh, state.onDismissBanner,
        { it?.let(state.anchors::updateTerminalCursorAnchor) },
        state.anchors::updateTerminalPaneBounds,
        onSelectFontSize = { nextSp ->
            val focused = services.sessionController.activeHerdrTerminal.value
            val boardSnap = state.herdrBoardState.snapshotFor(services.sessionController.activeTabId.value)
            services.settingsRepo.update { current ->
                applyActiveTerminalFontSizeUpdate(current, nextSp, focused, boardSnap).first
            }
        }
    )
    IosRootDeckOverlayLayer(state, ctx, viewportBindings, englishBubbleState, activeScenario)
}

@Suppress("LongParameterList")
@Composable
private fun rememberIosPaneContext(
    state: IosRootViewportState,
    metrics: DeckViewportMetrics,
    layoutConfig: dev.duoshell.app.deck.DeckLayoutConfig?,
    imeSnapshot: LiteEngineSnapshot,
    modifiers: ModifierIndicatorState,
    effectiveKeyboardMode: KeyboardMode,
    effectiveImeBindings: IosDuoImeEmbedBindings,
    whiteboardBindings: WhiteboardSurfaceBindings,
    whiteboardInputOwner: WhiteboardInputOwner,
    theaterSession: TheaterSessionSource?,
    liveBay: IosLiveBayBindings,
    sessionDockState: SessionDockState
): IosDeckSharedPaneContext {
    val settings = state.settings
    val services = state.services
    val inputRuntime = state.inputRuntime
    val monoTypeface = LocalCyberMonoTypeface.current
    val deckVisible = state.visibilityHost.isDeckVisible()
    val portraitBoardActive = state.visibilityHost.state.portraitBoardActive
    val auroraSuppressed = state.screensaver.isDeckDimmed || state.screensaver.isScreensaverActive
    val deckAlphaProvider: () -> Float = remember(state.screensaver) { { state.screensaver.deckAlpha } }
    val onOpenSettings: () -> Unit = remember(services.modalController, state.onMarkInteraction) {
        {
            state.onMarkInteraction()
            services.modalController.openSettings()
        }
    }
    val onOpenHosts: () -> Unit = remember(services.modalController, state.onMarkInteraction) {
        {
            state.onMarkInteraction()
            services.modalController.openHostManager()
        }
    }
    val onEnterScreensaver: () -> Unit = remember(state.screensaver) {
        { state.screensaver.activateManualScreensaver() }
    }
    val gridBindings = remember(inputRuntime, settings, monoTypeface, state.anchors, state.onKeyStrike) {
        inputRuntime.buildGridBindings(settings, monoTypeface, state.onKeyStrike, state.anchors::reportKeyStrikeAnchor)
    }
    val candidateCallbacks = remember(inputRuntime, services.settingsRepo) {
        inputRuntime.buildCandidateActions(services.settingsRepo::update)
    }
    val toolCallbacks = remember(
        state.layoutActions,
        state.visibilityHost,
        state.hwKeyboardAutoHide,
        state.bookReaderHost,
        state.onMarkInteraction,
        deckVisible,
        onOpenHosts,
        onOpenSettings,
        onEnterScreensaver
    ) {
        SharedDockToolCallbacks(
            onOpenHosts = onOpenHosts,
            onOpenSettings = onOpenSettings,
            onCycleHandMode = state.layoutActions.onCycleHandMode,
            onToggleLayoutLock = state.layoutActions.onToggleLayoutLock,
            onEnterScreensaver = onEnterScreensaver,
            onOpenQuickMenu = state.onOpenQuickMenu,
            onOpenBookReader = {
                state.onMarkInteraction()
                state.bookReaderHost.open()
            },
            onHideKeyboard = if (deckVisible) ({ state.visibilityHost.hideDeck(state.hwKeyboardAutoHide) }) else null
        )
    }
    val dockToolState = remember(
        settings.layoutUnlocked,
        settings.isStreamlinedLayout,
        settings.pinnedDockTools,
        settings.handMode
    ) {
        SharedDockToolState(
            layoutUnlocked = settings.layoutUnlocked,
            isStreamlinedLayout = settings.isStreamlinedLayout,
            pinnedDockTools = settings.pinnedDockTools,
            handMode = settings.handMode
        )
    }
    return remember(
        settings, metrics, layoutConfig, imeSnapshot, modifiers, state.auroraMotion,
        effectiveKeyboardMode, effectiveImeBindings, gridBindings, candidateCallbacks,
        sessionDockState, dockToolState, toolCallbacks, state.layoutActions,
        inputRuntime.feedbackPort, state.extensionRouter, state.onKeyStrike, onOpenSettings,
        state.quickShelfHistory, state.bayCallbacks, state.onMarkInteraction, portraitBoardActive,
        deckAlphaProvider, auroraSuppressed, whiteboardBindings, whiteboardInputOwner,
        theaterSession, state.screensaver.protectionStage, state.isAppForeground, liveBay
    ) {
        IosDeckSharedPaneContext(
            settings, metrics, layoutConfig, imeSnapshot, modifiers, state.auroraMotion,
            effectiveKeyboardMode, effectiveImeBindings, gridBindings, candidateCallbacks,
            sessionDockState, dockToolState, toolCallbacks, state.layoutActions,
            inputRuntime.feedbackPort, state.extensionRouter, state.onKeyStrike, onOpenSettings,
            state.quickShelfHistory, state.bayCallbacks, state.onMarkInteraction, portraitBoardActive,
            deckAlphaProvider, auroraSuppressed, whiteboardBindings, whiteboardInputOwner,
            theaterSession, state.screensaver.protectionStage, state.isAppForeground, liveBay
        )
    }
}

@Suppress("LongParameterList")
@Composable
private fun rememberIosDuoImeEmbedBindings(
    settings: AppSettings,
    einkKaleidoAccent: Boolean,
    uiLocale: PlatformLocale,
    services: IosRootServices,
    theaterSignals: TheaterSignalBus,
    onKeyStrike: () -> Unit,
    onMarkInteraction: () -> Unit,
    onToggleHaptic: () -> Unit,
    onToggleSound: () -> Unit,
    onDismiss: () -> Unit
): IosDuoImeEmbedBindings {
    val duoImeState = rememberIosDuoImeState(
        hostCallbacks = createIosKeyboardHostCallbacks(
            feedbackBridge = services.feedbackBridge,
            onKeyStrike = onKeyStrike,
            onDismiss = onDismiss,
            onFeedbackKeyTap = { key ->
                if (shouldRecordDuoImeTheaterStrike(key, isRepeat = false)) {
                    theaterSignals.recordKeySpec(feedbackKeyToDuoShellSpec(key))
                }
            }
        )
    )
    LaunchedEffect(duoImeState, settings.imeQuickInputs) {
        duoImeState.controller.updateEditorContext(
            DuoShellTerminalExtensionSpec.buildEditorContext(quickInputs = settings.imeQuickInputs)
        )
    }
    val terminalSink = remember(services.sessionController, onMarkInteraction) {
        DuoShellTerminalInputSink(
            emulatorProvider = { services.sessionController.emulator },
            sendBytes = { bytes -> services.sessionController.sendInputBytes(bytes) },
            onUserActivity = onMarkInteraction
        )
    }
    val extensionRouter = remember(duoImeState, services.sessionController, terminalSink) {
        createIosIntegratedExtensionRouter(duoImeState, services.sessionController, terminalSink)
    }
    val chromePolicy = remember(settings.visualTheme, einkKaleidoAccent, settings.neonGlassIntensity, uiLocale) {
        DuoShellDuoThemeMapper.buildChromePolicy(
            visualTheme = settings.visualTheme,
            einkKaleidoAccent = einkKaleidoAccent,
            neonGlassIntensity = settings.neonGlassIntensity,
            uiLocale = uiLocale,
            pins = IOS_DUOIME_PINS
        )
    }
    val onOpenSettings: () -> Unit = remember(services.modalController) {
        { services.modalController.openSettings() }
    }
    val hostChrome = remember(
        duoImeState,
        extensionRouter,
        onOpenSettings,
        settings.hapticEnabled,
        settings.soundEnabled,
        onDismiss
    ) {
        HostChrome(
            onOpenSettings = onOpenSettings,
            onDismiss = onDismiss,
            onExtensionButton = extensionRouter::handleExtensionButton,
            onExtensionButtonLongPress = { button ->
                duoImeState.controller.dispatchExtensionButton(button, longPress = true)
            },
            hapticEnabled = settings.hapticEnabled,
            onToggleHaptic = onToggleHaptic,
            soundEnabled = settings.soundEnabled,
            onToggleSound = onToggleSound,
            canUseClipboard = false,
            onExportSketchPngBytes = ::copyPngBytesToIosPasteboard
        )
    }
    return remember(duoImeState, terminalSink, chromePolicy, hostChrome, extensionRouter) {
        IosDuoImeEmbedBindings(duoImeState, terminalSink, chromePolicy, hostChrome, extensionRouter)
    }
}
