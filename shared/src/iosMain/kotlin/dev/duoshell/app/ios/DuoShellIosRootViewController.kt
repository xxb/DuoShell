/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package dev.duoshell.app.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.ComposeUIViewController
import dev.duoime.core.model.QuickPin
import dev.duoime.embed.HostChrome
import dev.duoime.embed.KeyboardHostCallbacks
import dev.duoime.embed.PlatformLocale
import dev.duoshell.app.ime.duo.DuoShellDuoThemeMapper
import dev.duoshell.app.ime.duo.DuoShellTerminalExtensionSpec
import dev.duoshell.app.ime.duo.DuoShellTerminalInputSink
import dev.duoshell.app.ime.duo.rememberIosDuoImeState
import dev.duoshell.app.platform.DuoShellPlatformCapabilities
import dev.duoshell.app.platform.LocalPlatformCapabilities
import dev.duoshell.app.platform.NSUserDefaultsSettingsStore
import dev.duoshell.app.platform.SettingsKeyValueStore
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.AppSettingsRepository
import dev.duoshell.app.settings.DeckProportionConstraints
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ssh.HostProfile
import dev.duoshell.app.ui.DuoShellViewportMode
import dev.duoshell.app.ui.components.AuroraMotionState
import dev.duoshell.app.ui.components.rememberAuroraMotionState
import dev.duoshell.app.ui.components.resolveTerminalConnectionBannerSpec
import dev.duoshell.app.ui.dock.rememberEffectiveBottomDockHeightDp
import dev.duoshell.app.ui.dock.resolveNextCloseArmedSessionId
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.i18n.rememberAppStrings
import dev.duoshell.app.ui.i18n.rememberSystemLanguageTag
import dev.duoshell.app.ui.i18n.resolveEffectivePlatformLocale
import dev.duoshell.app.ui.resolveDuoShellViewportMode
import dev.duoshell.app.ui.resolvePortraitIntegratedDuoImeHeightDp
import dev.duoshell.app.ui.theme.DuoShellTheme
import dev.duoshell.app.ui.theme.LocalChineseVariant
import dev.duoshell.app.ui.theme.LocalEinkKaleidoAccent
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import dev.duoshell.terminal.LocalTerminalPalette
import dev.duoshell.terminal.TerminalCursorAnchor
import dev.duoshell.terminal.TerminalPaletteRegistry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import platform.UIKit.UIImage
import platform.UIKit.UIPasteboard
import platform.UIKit.UIViewController

private const val UTI_PUBLIC_PNG = "public.png"
private val IOS_DUOIME_PINS = listOf(QuickPin.SKETCH, QuickPin.SCHEME_SWITCH)

/**
 * Swift-callable controller synchronizing physical hardware-keyboard presence (`GCKeyboard`) with
 * the Compose on-screen DuoIME deck's auto-collapse state while preserving 1-tap manual override.
 */
class IosDeckVisibilityController {
    private val _hardwareKeyboardAutoHide = MutableStateFlow(false)
    val hardwareKeyboardAutoHide: StateFlow<Boolean> = _hardwareKeyboardAutoHide

    fun setHardwareKeyboardAutoHide(autoHideActive: Boolean) {
        _hardwareKeyboardAutoHide.value = autoHideActive
    }
}

@Stable
internal class IosDeckVisibilityState {
    var preferOverlay by mutableStateOf(false)
    var overlayKeyboardVisible by mutableStateOf(true)
    var landscapeKeyboardVisible by mutableStateOf(true)
    var activeViewportMode by mutableStateOf(DuoShellViewportMode.PORTRAIT_SINGLE_SCREEN)
    private var savedPreAutoHideState: Triple<Boolean, Boolean, Boolean>? = null

    fun applyHardwareKeyboardAutoHide(autoHide: Boolean) {
        if (autoHide) {
            if (savedPreAutoHideState == null) {
                savedPreAutoHideState = Triple(preferOverlay, overlayKeyboardVisible, landscapeKeyboardVisible)
            }
            preferOverlay = true
            overlayKeyboardVisible = false
            landscapeKeyboardVisible = false
        } else {
            savedPreAutoHideState?.let { prev ->
                preferOverlay = prev.first
                overlayKeyboardVisible = prev.second
                landscapeKeyboardVisible = prev.third
                savedPreAutoHideState = null
            }
        }
    }

    fun dismissActiveDeck() {
        when (activeViewportMode) {
            DuoShellViewportMode.PORTRAIT_SINGLE_SCREEN -> {
                preferOverlay = true
                overlayKeyboardVisible = false
            }
            DuoShellViewportMode.SINGLE_SCREEN_OVERLAY -> overlayKeyboardVisible = false
            DuoShellViewportMode.LANDSCAPE_SPLIT_DECK -> landscapeKeyboardVisible = false
        }
    }

    fun toggleOverlayKeyboard(hwKeyboardAutoHide: Boolean) {
        if (hwKeyboardAutoHide) savedPreAutoHideState = null
        overlayKeyboardVisible = !overlayKeyboardVisible
    }

    fun toggleLandscapeKeyboard(hwKeyboardAutoHide: Boolean) {
        if (hwKeyboardAutoHide) savedPreAutoHideState = null
        landscapeKeyboardVisible = !landscapeKeyboardVisible
    }

    fun dockOverlayBack(hwKeyboardAutoHide: Boolean) {
        if (hwKeyboardAutoHide) savedPreAutoHideState = null
        preferOverlay = false
        overlayKeyboardVisible = true
        landscapeKeyboardVisible = true
    }

    fun toggleDeckVisibility(viewportMode: DuoShellViewportMode, hwKeyboardAutoHide: Boolean) {
        if (hwKeyboardAutoHide) savedPreAutoHideState = null
        when (viewportMode) {
            DuoShellViewportMode.PORTRAIT_SINGLE_SCREEN -> {
                preferOverlay = true
                overlayKeyboardVisible = false
            }
            DuoShellViewportMode.SINGLE_SCREEN_OVERLAY -> overlayKeyboardVisible = !overlayKeyboardVisible
            DuoShellViewportMode.LANDSCAPE_SPLIT_DECK -> landscapeKeyboardVisible = !landscapeKeyboardVisible
        }
    }

    fun isDeckVisible(viewportMode: DuoShellViewportMode): Boolean = when (viewportMode) {
        DuoShellViewportMode.PORTRAIT_SINGLE_SCREEN -> true
        DuoShellViewportMode.SINGLE_SCREEN_OVERLAY -> overlayKeyboardVisible
        DuoShellViewportMode.LANDSCAPE_SPLIT_DECK -> landscapeKeyboardVisible
    }

    fun onTerminalTap(hwKeyboardAutoHide: Boolean) {
        if (preferOverlay && !overlayKeyboardVisible && !hwKeyboardAutoHide) {
            overlayKeyboardVisible = true
        }
    }
}

private data class IosRootServices(
    val sessionController: IosDuoShellSessionController,
    val settingsRepo: AppSettingsRepository,
    val feedbackBridge: IosHostFeedbackBridge,
    val onOpenHostManager: (() -> Unit)?,
    val onOpenSettings: (() -> Unit)?
)

/**
 * Primary Swift-callable `UIViewController` entrypoint exported by `DuoShellShared.framework`.
 * Renders the single-source Compose theme, bundled Maple Mono NF CN font, i18n strings, unified
 * bottom thumb dock, overlay pills, quick menu, `:terminal-view`, and `dev.duoime:duoime-embed`.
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
    onOpenHostManager: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null
): UIViewController = ComposeUIViewController {
    val resolvedSettingsRepo = remember(settingsRepo, settingsStore) {
        settingsRepo ?: AppSettingsRepository(store = settingsStore, isEinkDevice = false)
    }
    val resolvedDeckVisibility = remember(deckVisibilityController) {
        deckVisibilityController ?: IosDeckVisibilityController()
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
        feedbackBridge = feedbackBridge,
        deckVisibilityController = resolvedDeckVisibility,
        onOpenHostManager = onOpenHostManager,
        onOpenSettings = onOpenSettings
    )
}

/**
 * Unified iOS Compose root consuming the single-source theme, i18n, layout shells, bottom dock,
 * overlay controls, and quick menu shared with Android.
 */
@Suppress("LongParameterList")
@Composable
fun DuoShellIosRootComposable(
    sessionController: IosDuoShellSessionController,
    settingsRepo: AppSettingsRepository,
    feedbackBridge: IosHostFeedbackBridge = DefaultIosHostFeedbackBridge(),
    deckVisibilityController: IosDeckVisibilityController = remember { IosDeckVisibilityController() },
    onOpenHostManager: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null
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
    val services = remember(sessionController, settingsRepo, feedbackBridge, onOpenHostManager, onOpenSettings) {
        IosRootServices(sessionController, settingsRepo, feedbackBridge, onOpenHostManager, onOpenSettings)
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
            IosRootDeckContent(
                settings = settings,
                hwKeyboardAutoHide = hwKeyboardAutoHide,
                einkKaleidoAccent = einkKaleidoAccent,
                uiLocale = uiLocale,
                services = services
            )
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
    val visibility = remember { IosDeckVisibilityState() }
    val currentVisualTheme = rememberUpdatedState(settings.visualTheme)
    val currentSettings = rememberUpdatedState(settings)
    var auroraStrikeSeq by remember { mutableIntStateOf(0) }
    var terminalCursorAnchor by remember { mutableStateOf<TerminalCursorAnchor?>(null) }
    var quickMenuOpen by remember { mutableStateOf(false) }
    var copiedBadgeSeq by remember { mutableLongStateOf(0L) }
    var einkRefreshSeq by remember { mutableLongStateOf(0L) }
    var closeArmedTabId by remember { mutableStateOf<String?>(null) }
    var bannerDismissedKey by remember { mutableStateOf<String?>(null) }

    val activeEmulator by services.sessionController.activeEmulator.collectAsState()
    LaunchedEffect(activeEmulator) { terminalCursorAnchor = null }
    LaunchedEffect(hwKeyboardAutoHide) { visibility.applyHardwareKeyboardAutoHide(hwKeyboardAutoHide) }

    val imeBindings = rememberIosDuoImeEmbedBindings(
        settings = settings,
        einkKaleidoAccent = einkKaleidoAccent,
        uiLocale = uiLocale,
        services = services,
        onKeyStrike = {
            if (currentVisualTheme.value == DeckVisualTheme.NEON_LIQUID_GLASS) {
                auroraStrikeSeq += 1
            }
        },
        onToggleHaptic = { setIosHapticEnabled(services.settingsRepo, !currentSettings.value.hapticEnabled) },
        onToggleSound = { setIosSoundEnabled(services.settingsRepo, !currentSettings.value.soundEnabled) },
        onDismiss = visibility::dismissActiveDeck
    )
    val auroraMotion = rememberAuroraMotionState(settings.visualTheme, auroraStrikeSeq)
    val viewportBindings = rememberIosViewportBindings(
        services = services,
        fontSizeSp = settings.terminalFontSizeSp,
        copiedBadgeSeq = copiedBadgeSeq,
        einkRefreshSeq = einkRefreshSeq,
        bannerDismissedKey = bannerDismissedKey,
        hwKeyboardAutoHide = hwKeyboardAutoHide,
        visibility = visibility,
        onSelectionCopied = { copiedBadgeSeq += 1L },
        onTriggerEinkRefresh = { einkRefreshSeq += 1L },
        onDismissBanner = { bannerDismissedKey = it },
        onCursorAnchorChanged = { terminalCursorAnchor = it }
    )
    val effectiveDockHeightDp = rememberEffectiveBottomDockHeightDp()
    val tabs by services.sessionController.tabs.collectAsState()
    val mappedTabs = remember(tabs) { mapIosTabsToSessionItems(tabs) }
    val activeTabId = tabs.firstOrNull { it.isActive }?.id

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().background(themeSurfaceTokens(settings.visualTheme).voidBg)
    ) {
        val viewportMode = resolveDuoShellViewportMode(maxWidth.value, maxHeight.value, visibility.preferOverlay)
        SideEffect { visibility.activeViewportMode = viewportMode }
        val portraitImeHeightDp = resolvePortraitIntegratedDuoImeHeightDp(
            screenHeightDp = maxHeight.value,
            lowerContentHeightDp = DeckProportionConstraints.MIN_INTEGRATED_DUOIME_HEIGHT_DP,
            effectiveBottomPaddingDp = 0f,
            effectiveBottomDockHeightDp = effectiveDockHeightDp
        )
        val deckVisible = visibility.isDeckVisible(viewportMode)
        val dockBindings =
            remember(settings, mappedTabs, activeTabId, closeArmedTabId, effectiveDockHeightDp, deckVisible, services) {
                IosUnifiedDockBindings(
                    settings = settings,
                    tabs = mappedTabs,
                    activeTabId = activeTabId,
                    closeArmedTabId = closeArmedTabId,
                    dockHeightDp = effectiveDockHeightDp,
                    onSelectTab = services.sessionController::selectTab,
                    onToggleCloseArm = { tabId, isSandbox, isLongPress ->
                        closeArmedTabId = resolveNextCloseArmedSessionId(closeArmedTabId, tabId, isSandbox, isLongPress)
                    },
                    onCloseTab = services.sessionController::closeTab,
                    onClearCloseArm = { closeArmedTabId = null },
                    onCreateTab = { services.sessionController.createLocalTab() },
                    onOpenHosts = { services.onOpenHostManager?.invoke() },
                    onOpenSettings = { services.onOpenSettings?.invoke() },
                    onOpenQuickMenu = { quickMenuOpen = true },
                    onHideKeyboard = if (deckVisible) visibility::dismissActiveDeck else null
                )
            }
        IosActiveViewportLayout(
            viewportMode = viewportMode,
            maxHeightDp = maxHeight.value,
            portraitImeHeightDp = portraitImeHeightDp,
            hwKeyboardAutoHide = hwKeyboardAutoHide,
            cursorAnchor = terminalCursorAnchor,
            visibility = visibility,
            auroraMotion = auroraMotion,
            imeBindings = imeBindings,
            viewportBindings = viewportBindings,
            dockBindings = dockBindings,
            services = services,
            onOpenQuickMenu = { quickMenuOpen = true }
        )
        if (quickMenuOpen) {
            IosRootQuickMenuOverlay(
                state = IosQuickMenuHostState(
                    settings,
                    LocalTerminalPalette.current.isMonochrome,
                    deckVisible,
                    viewportMode
                ),
                actions = IosQuickMenuActions(
                    onToggleDeckVisibility = { visibility.toggleDeckVisibility(viewportMode, hwKeyboardAutoHide) },
                    onDockSingleScreenDeck = { visibility.dockOverlayBack(hwKeyboardAutoHide) },
                    onTriggerEinkRefresh = { einkRefreshSeq += 1L },
                    onOpenSettings = { services.onOpenSettings?.invoke() },
                    onDismiss = { quickMenuOpen = false }
                )
            )
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun rememberIosDuoImeEmbedBindings(
    settings: AppSettings,
    einkKaleidoAccent: Boolean,
    uiLocale: PlatformLocale,
    services: IosRootServices,
    onKeyStrike: () -> Unit,
    onToggleHaptic: () -> Unit,
    onToggleSound: () -> Unit,
    onDismiss: () -> Unit
): IosDuoImeEmbedBindings {
    val duoImeState = rememberIosDuoImeState(
        hostCallbacks = createIosKeyboardHostCallbacks(services.feedbackBridge, onKeyStrike, onDismiss)
    )
    LaunchedEffect(duoImeState, settings.imeQuickInputs) {
        duoImeState.controller.updateEditorContext(
            DuoShellTerminalExtensionSpec.buildEditorContext(quickInputs = settings.imeQuickInputs)
        )
    }
    val terminalSink = remember(services.sessionController) {
        DuoShellTerminalInputSink(
            emulatorProvider = { services.sessionController.emulator },
            sendBytes = { bytes -> services.sessionController.sendInputBytes(bytes) }
        )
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
    val hostChrome = remember(services.onOpenSettings, settings.hapticEnabled, settings.soundEnabled, onDismiss) {
        HostChrome(
            onOpenSettings = services.onOpenSettings,
            onDismiss = onDismiss,
            hapticEnabled = settings.hapticEnabled,
            onToggleHaptic = onToggleHaptic,
            soundEnabled = settings.soundEnabled,
            onToggleSound = onToggleSound,
            canUseClipboard = false,
            onExportSketchPngBytes = ::copyPngBytesToIosPasteboard
        )
    }
    return remember(duoImeState, terminalSink, chromePolicy, hostChrome) {
        IosDuoImeEmbedBindings(duoImeState, terminalSink, chromePolicy, hostChrome)
    }
}

@Suppress("LongParameterList")
@Composable
private fun rememberIosViewportBindings(
    services: IosRootServices,
    fontSizeSp: Float,
    copiedBadgeSeq: Long,
    einkRefreshSeq: Long,
    bannerDismissedKey: String?,
    hwKeyboardAutoHide: Boolean,
    visibility: IosDeckVisibilityState,
    onSelectionCopied: () -> Unit,
    onTriggerEinkRefresh: () -> Unit,
    onDismissBanner: (String?) -> Unit,
    onCursorAnchorChanged: (TerminalCursorAnchor?) -> Unit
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

    return remember(services, activeEmulator, fontSizeSp, copiedBadgeSeq, einkRefreshSeq, bannerSpec) {
        IosTerminalViewportBindings(
            sessionController = services.sessionController,
            activeEmulator = activeEmulator,
            fontSizeSp = fontSizeSp,
            copiedBadgeSeq = copiedBadgeSeq,
            einkRefreshSeq = einkRefreshSeq,
            connectionBannerSpec = bannerSpec,
            onSelectionCopied = onSelectionCopied,
            onTriggerEinkRefresh = onTriggerEinkRefresh,
            onRetryConnection = {
                val target = currentActiveProfile.value ?: currentActiveTabId.value?.let { lastAttemptedByTab[it] }
                if (target != null) {
                    onDismissBanner(null)
                    services.sessionController.connect(target)
                } else {
                    services.onOpenHostManager?.invoke()
                }
            },
            onDismissBanner = { onDismissBanner(currentBannerKey.value) },
            onTapTerminal = { visibility.onTerminalTap(currentAutoHide.value) },
            onFontSizeChange = { nextSp -> setIosTerminalFontSizeSp(services.settingsRepo, nextSp) },
            onCursorAnchorChanged = onCursorAnchorChanged
        )
    }
}

@Suppress("LongParameterList")
@Composable
private fun IosActiveViewportLayout(
    viewportMode: DuoShellViewportMode,
    maxHeightDp: Float,
    portraitImeHeightDp: Float,
    hwKeyboardAutoHide: Boolean,
    cursorAnchor: TerminalCursorAnchor?,
    visibility: IosDeckVisibilityState,
    auroraMotion: AuroraMotionState,
    imeBindings: IosDuoImeEmbedBindings,
    viewportBindings: IosTerminalViewportBindings,
    dockBindings: IosUnifiedDockBindings,
    services: IosRootServices,
    onOpenQuickMenu: () -> Unit
) {
    val renderTerminal: @Composable (Modifier, Float, ((Int) -> Unit)?) -> Unit =
        { terminalMod, panPx, onTerminalHeightPx ->
            IosTerminalViewportPane(viewportBindings, panPx, onTerminalHeightPx, terminalMod)
        }
    when (viewportMode) {
        DuoShellViewportMode.PORTRAIT_SINGLE_SCREEN -> IosPortraitDeckPane(
            portraitImeHeightDp = portraitImeHeightDp,
            auroraMotion = auroraMotion,
            imeBindings = imeBindings,
            dockBindings = dockBindings,
            renderTerminal = renderTerminal
        )
        DuoShellViewportMode.SINGLE_SCREEN_OVERLAY -> IosOverlayDeckPane(
            overlayKeyboardVisible = visibility.overlayKeyboardVisible,
            onToggleOverlayKeyboard = { visibility.toggleOverlayKeyboard(hwKeyboardAutoHide) },
            onDockOverlayBack = { visibility.dockOverlayBack(hwKeyboardAutoHide) },
            onOpenQuickMenu = onOpenQuickMenu,
            cursorAnchor = cursorAnchor,
            portraitImeHeightDp = portraitImeHeightDp,
            auroraMotion = auroraMotion,
            imeBindings = imeBindings,
            dockBindings = dockBindings,
            renderTerminal = renderTerminal
        )
        DuoShellViewportMode.LANDSCAPE_SPLIT_DECK -> IosLandscapeSplitDeckPane(
            heightDp = maxHeightDp,
            landscapeKeyboardVisible = visibility.landscapeKeyboardVisible,
            onToggleLandscapeKeyboard = { visibility.toggleLandscapeKeyboard(hwKeyboardAutoHide) },
            auroraMotion = auroraMotion,
            imeBindings = imeBindings,
            sessionController = services.sessionController,
            feedbackBridge = services.feedbackBridge,
            dockBindings = dockBindings,
            renderTerminal = renderTerminal
        )
    }
}

private fun copyPngBytesToIosPasteboard(pngBytes: ByteArray) {
    if (pngBytes.isEmpty()) return
    val nsData = byteArrayToNSData(pngBytes)
    val uiImage = UIImage.imageWithData(nsData)
    if (uiImage != null) {
        UIPasteboard.generalPasteboard.image = uiImage
    } else {
        UIPasteboard.generalPasteboard.setData(nsData, forPasteboardType = UTI_PUBLIC_PNG)
    }
}

private fun createIosKeyboardHostCallbacks(
    feedbackBridge: IosHostFeedbackBridge,
    onKeyStrike: () -> Unit,
    onDismiss: () -> Unit
): KeyboardHostCallbacks = KeyboardHostCallbacks(
    onDismissRequested = onDismiss,
    onFeedbackKey = {
        onKeyStrike()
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
