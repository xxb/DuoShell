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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import dev.duoshell.app.ssh.HostProfile
import dev.duoshell.app.ui.DuoShellViewportMode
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
@Suppress("LongMethod", "LongParameterList")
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
                sessionController = sessionController,
                settingsRepo = settingsRepo,
                feedbackBridge = feedbackBridge,
                onOpenHostManager = onOpenHostManager,
                onOpenSettings = onOpenSettings
            )
        }
    }
}

@Suppress("LongMethod", "LongParameterList", "CyclomaticComplexMethod")
@Composable
private fun IosRootDeckContent(
    settings: AppSettings,
    hwKeyboardAutoHide: Boolean,
    einkKaleidoAccent: Boolean,
    uiLocale: PlatformLocale,
    sessionController: IosDuoShellSessionController,
    settingsRepo: AppSettingsRepository,
    feedbackBridge: IosHostFeedbackBridge,
    onOpenHostManager: (() -> Unit)?,
    onOpenSettings: (() -> Unit)?
) {
    val connectionState by sessionController.connectionState.collectAsState()
    val statusMessage by sessionController.statusMessage.collectAsState()
    val activeProfile by sessionController.activeProfile.collectAsState()
    val tabs by sessionController.tabs.collectAsState()
    val activeEmulator by sessionController.activeEmulator.collectAsState()

    var preferOverlay by remember { mutableStateOf(false) }
    var overlayKeyboardVisible by remember { mutableStateOf(true) }
    var landscapeKeyboardVisible by remember { mutableStateOf(true) }
    var savedPreAutoHideState by remember { mutableStateOf<Triple<Boolean, Boolean, Boolean>?>(null) }
    var activeViewportMode by remember { mutableStateOf(DuoShellViewportMode.PORTRAIT_SINGLE_SCREEN) }
    var terminalCursorAnchor by remember { mutableStateOf<TerminalCursorAnchor?>(null) }
    var quickMenuOpen by remember { mutableStateOf(false) }
    var copiedBadgeSeq by remember { mutableLongStateOf(0L) }
    var closeArmedTabId by remember { mutableStateOf<String?>(null) }
    var bannerDismissedKey by remember { mutableStateOf<String?>(null) }
    var lastAttemptedProfile by remember { mutableStateOf<HostProfile?>(null) }
    var auroraStrikeSeq by remember { mutableIntStateOf(0) }

    LaunchedEffect(activeProfile) { if (activeProfile != null) lastAttemptedProfile = activeProfile }
    LaunchedEffect(activeEmulator) { terminalCursorAnchor = null }
    LaunchedEffect(hwKeyboardAutoHide) {
        if (hwKeyboardAutoHide) {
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

    val dismissActiveDeck: () -> Unit = {
        when (activeViewportMode) {
            DuoShellViewportMode.PORTRAIT_SINGLE_SCREEN -> {
                preferOverlay = true
                overlayKeyboardVisible = false
            }
            DuoShellViewportMode.SINGLE_SCREEN_OVERLAY -> overlayKeyboardVisible = false
            DuoShellViewportMode.LANDSCAPE_SPLIT_DECK -> landscapeKeyboardVisible = false
        }
    }
    val duoImeState = rememberIosDuoImeState(
        hostCallbacks = createIosKeyboardHostCallbacks(
            feedbackBridge = feedbackBridge,
            onKeyStrike = { auroraStrikeSeq += 1 },
            onDismiss = dismissActiveDeck
        )
    )
    LaunchedEffect(duoImeState, settings.imeQuickInputs) {
        duoImeState.controller.updateEditorContext(
            DuoShellTerminalExtensionSpec.buildEditorContext(quickInputs = settings.imeQuickInputs)
        )
    }

    val terminalSink = remember(sessionController) {
        DuoShellTerminalInputSink(
            emulatorProvider = { sessionController.emulator },
            sendBytes = { bytes -> sessionController.sendInputBytes(bytes) }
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
    val hostChrome = remember(settingsRepo, onOpenSettings, settings.hapticEnabled, settings.soundEnabled) {
        HostChrome(
            onOpenSettings = onOpenSettings,
            onDismiss = dismissActiveDeck,
            hapticEnabled = settings.hapticEnabled,
            onToggleHaptic = { enabled -> setIosHapticEnabled(settingsRepo, enabled) },
            soundEnabled = settings.soundEnabled,
            onToggleSound = { enabled -> setIosSoundEnabled(settingsRepo, enabled) },
            canUseClipboard = false,
            onExportSketchPngBytes = { pngBytes -> copyPngBytesToIosPasteboard(pngBytes) }
        )
    }
    val auroraMotion = rememberAuroraMotionState(settings.visualTheme, auroraStrikeSeq)
    val effectiveBottomDockHeightDp = rememberEffectiveBottomDockHeightDp()
    val mappedTabs = remember(tabs) { mapIosTabsToSessionItems(tabs) }
    val activeTab = tabs.firstOrNull { it.isActive }
    val (activeConnState, activeDisconnectReason) = mapIosConnectionState(
        state = connectionState,
        hasProfile = activeTab?.profileId != null
    )
    val bannerKey = "${activeTab?.id}|$connectionState|$statusMessage"
    val bannerSpec = resolveTerminalConnectionBannerSpec(
        isSandbox = activeTab?.profileId == null && connectionState != IosSshConnectionState.ERROR,
        connectionState = activeConnState,
        disconnectReason = activeDisconnectReason,
        bannerMessage = statusMessage,
        bannerDismissed = bannerDismissedKey == bannerKey,
        strings = LocalAppStrings.current
    )
    val viewportBindings = IosTerminalViewportBindings(
        sessionController = sessionController,
        activeEmulator = activeEmulator,
        fontSizeSp = settings.terminalFontSizeSp,
        copiedBadgeSeq = copiedBadgeSeq,
        connectionBannerSpec = bannerSpec,
        onSelectionCopied = { copiedBadgeSeq += 1L },
        onRetryConnection = {
            val target = activeProfile ?: lastAttemptedProfile
            if (target != null) {
                bannerDismissedKey = null
                sessionController.connect(target)
            } else {
                onOpenHostManager?.invoke()
            }
        },
        onDismissBanner = { bannerDismissedKey = bannerKey },
        onTapTerminal = {
            if (preferOverlay && !overlayKeyboardVisible && !hwKeyboardAutoHide) {
                overlayKeyboardVisible = true
            }
        },
        onFontSizeChange = { nextSp -> setIosTerminalFontSizeSp(settingsRepo, nextSp) },
        onCursorAnchorChanged = { anchor -> terminalCursorAnchor = anchor }
    )

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().background(themeSurfaceTokens(settings.visualTheme).voidBg)
    ) {
        val viewportMode = resolveDuoShellViewportMode(maxWidth.value, maxHeight.value, preferOverlay)
        SideEffect { activeViewportMode = viewportMode }
        val portraitImeHeightDp = resolvePortraitIntegratedDuoImeHeightDp(
            screenHeightDp = maxHeight.value,
            lowerContentHeightDp = DeckProportionConstraints.MIN_INTEGRATED_DUOIME_HEIGHT_DP,
            effectiveBottomPaddingDp = 0f,
            effectiveBottomDockHeightDp = effectiveBottomDockHeightDp
        )
        val deckVisible = when (viewportMode) {
            DuoShellViewportMode.PORTRAIT_SINGLE_SCREEN -> true
            DuoShellViewportMode.SINGLE_SCREEN_OVERLAY -> overlayKeyboardVisible
            DuoShellViewportMode.LANDSCAPE_SPLIT_DECK -> landscapeKeyboardVisible
        }
        val dockBindings = IosUnifiedDockBindings(
            settings = settings,
            tabs = mappedTabs,
            activeTabId = activeTab?.id,
            closeArmedTabId = closeArmedTabId,
            dockHeightDp = effectiveBottomDockHeightDp,
            onSelectTab = { tabId -> sessionController.selectTab(tabId) },
            onToggleCloseArm = { tabId, isSandbox, isLongPress ->
                closeArmedTabId = resolveNextCloseArmedSessionId(closeArmedTabId, tabId, isSandbox, isLongPress)
            },
            onCloseTab = { tabId -> sessionController.closeTab(tabId) },
            onClearCloseArm = { closeArmedTabId = null },
            onCreateTab = { sessionController.createLocalTab() },
            onOpenHosts = { onOpenHostManager?.invoke() },
            onOpenSettings = { onOpenSettings?.invoke() },
            onOpenQuickMenu = { quickMenuOpen = true },
            onHideKeyboard = if (deckVisible) dismissActiveDeck else null
        )
        val renderTerminal: @Composable (Modifier, Float, ((Int) -> Unit)?) -> Unit =
            { terminalMod, panPx, onTerminalHeightPx ->
                IosTerminalViewportPane(viewportBindings, panPx, onTerminalHeightPx, terminalMod)
            }

        when (viewportMode) {
            DuoShellViewportMode.PORTRAIT_SINGLE_SCREEN -> IosPortraitDeckPane(
                portraitImeHeightDp,
                auroraMotion,
                duoImeState,
                terminalSink,
                chromePolicy,
                hostChrome,
                dockBindings,
                renderTerminal
            )
            DuoShellViewportMode.SINGLE_SCREEN_OVERLAY -> IosOverlayDeckPane(
                overlayKeyboardVisible,
                {
                    if (hwKeyboardAutoHide) savedPreAutoHideState = null
                    overlayKeyboardVisible = !overlayKeyboardVisible
                },
                {
                    if (hwKeyboardAutoHide) savedPreAutoHideState = null
                    preferOverlay = false
                    overlayKeyboardVisible = true
                    landscapeKeyboardVisible = true
                },
                { quickMenuOpen = true },
                terminalCursorAnchor,
                portraitImeHeightDp,
                auroraMotion,
                duoImeState,
                terminalSink,
                chromePolicy,
                hostChrome,
                dockBindings,
                renderTerminal
            )
            DuoShellViewportMode.LANDSCAPE_SPLIT_DECK -> IosLandscapeSplitDeckPane(
                maxHeight.value,
                landscapeKeyboardVisible,
                {
                    if (hwKeyboardAutoHide) savedPreAutoHideState = null
                    landscapeKeyboardVisible = !landscapeKeyboardVisible
                },
                auroraMotion,
                duoImeState,
                terminalSink,
                chromePolicy,
                hostChrome,
                sessionController,
                feedbackBridge,
                dockBindings,
                renderTerminal
            )
        }

        if (quickMenuOpen) {
            IosRootQuickMenuOverlay(
                settings = settings,
                isTerminalEink = LocalTerminalPalette.current.isMonochrome,
                deckVisible = deckVisible,
                viewportMode = viewportMode,
                onToggleDeckVisibility = {
                    if (hwKeyboardAutoHide) savedPreAutoHideState = null
                    when (viewportMode) {
                        DuoShellViewportMode.PORTRAIT_SINGLE_SCREEN -> {
                            preferOverlay = true
                            overlayKeyboardVisible = false
                        }
                        DuoShellViewportMode.SINGLE_SCREEN_OVERLAY ->
                            overlayKeyboardVisible = !overlayKeyboardVisible
                        DuoShellViewportMode.LANDSCAPE_SPLIT_DECK ->
                            landscapeKeyboardVisible = !landscapeKeyboardVisible
                    }
                },
                onDockSingleScreenDeck = {
                    if (hwKeyboardAutoHide) savedPreAutoHideState = null
                    preferOverlay = false
                    overlayKeyboardVisible = true
                    landscapeKeyboardVisible = true
                },
                onOpenSettings = { onOpenSettings?.invoke() },
                onDismiss = { quickMenuOpen = false }
            )
        }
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
