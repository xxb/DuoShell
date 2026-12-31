/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")
@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package dev.duoshell.app.ios

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import dev.duoime.embed.KeyboardHostCallbacks
import dev.duoshell.app.feedback.LocalKeyMotionSuppressed
import dev.duoshell.app.ime.duo.IntegratedExtensionButtonRouter
import dev.duoshell.app.platform.SettingsKeyValueStore
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.AppSettingsRepository
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DeckInputScenario
import dev.duoshell.app.ssh.HostProfile
import dev.duoshell.app.ui.DeckOverlayAnchorState
import dev.duoshell.app.ui.components.AuroraMotionState
import dev.duoshell.app.ui.components.EnglishBubbleUiState
import dev.duoshell.app.ui.components.resolveTerminalConnectionBannerSpec
import dev.duoshell.app.ui.dock.SessionDockState
import dev.duoshell.app.ui.dock.resolveNextCloseArmedSessionId
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.isEink
import dev.duoshell.terminal.InlineImePreEdit
import dev.duoshell.terminal.LocalTerminalPalette
import dev.duoshell.terminal.TerminalCursorAnchor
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
    val services: IosRootServices,
    val inputRuntime: IosDeckInputRuntime,
    val layoutActions: IosDeckLayoutActions,
    val visibilityHost: IosDeckVisibilityHost,
    val imeBindings: IosDuoImeEmbedBindings,
    val extensionRouter: IntegratedExtensionButtonRouter,
    val anchors: DeckOverlayAnchorState,
    val auroraMotion: AuroraMotionState,
    val onKeyStrike: () -> Unit,
    val onOpenQuickMenu: () -> Unit,
    val onCloseQuickMenu: () -> Unit,
    val quickMenuOpen: Boolean,
    val copiedBadgeSeq: Long,
    val einkRefreshSeq: Long,
    val onSelectionCopied: () -> Unit,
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
    CompositionLocalProvider(
        LocalKeyMotionSuppressed provides ctx.settings.visualTheme.isEink,
        dev.duoshell.app.feedback.LocalDeckKeyFeedbackPort provides state.inputRuntime.feedbackPort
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
                    onOpenSettings = ctx.onOpenSettings,
                    onDismiss = state.onCloseQuickMenu
                )
            )
        }
        IosUnifiedModalsHost(
            settings = state.settings,
            metrics = ctx.metrics,
            services = state.services
        )
    }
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
    copiedBadgeSeq: Long,
    einkRefreshSeq: Long,
    bannerDismissedKey: String?,
    hwKeyboardAutoHide: Boolean,
    inlinePreEdit: InlineImePreEdit?,
    visibilityHost: IosDeckVisibilityHost,
    onSelectionCopied: () -> Unit,
    onTriggerEinkRefresh: () -> Unit,
    onDismissBanner: (String?) -> Unit,
    onCursorAnchorChanged: (TerminalCursorAnchor?) -> Unit,
    onTerminalPaneBoundsChanged: (Offset, Int) -> Unit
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

    return remember(
        services,
        activeEmulator,
        fontSizeSp,
        processRowFontScale,
        copiedBadgeSeq,
        einkRefreshSeq,
        bannerSpec,
        inlinePreEdit
    ) {
        IosTerminalViewportBindings(
            sessionController = services.sessionController,
            activeEmulator = activeEmulator,
            fontSizeSp = fontSizeSp,
            processRowFontScale = processRowFontScale,
            copiedBadgeSeq = copiedBadgeSeq,
            einkRefreshSeq = einkRefreshSeq,
            connectionBannerSpec = bannerSpec,
            inlinePreEdit = inlinePreEdit,
            onSelectionCopied = onSelectionCopied,
            onTriggerEinkRefresh = onTriggerEinkRefresh,
            onRetryConnection = {
                val target = currentActiveProfile.value ?: currentActiveTabId.value?.let { lastAttemptedByTab[it] }
                if (target != null) {
                    onDismissBanner(null)
                    services.sessionController.connect(target)
                } else {
                    services.modalController.openHostManager()
                }
            },
            onDismissBanner = { onDismissBanner(currentBannerKey.value) },
            onTapTerminal = { visibilityHost.onTerminalTap(currentAutoHide.value) },
            onFontSizeChange = { nextSp -> setIosTerminalFontSizeSp(services.settingsRepo, nextSp) },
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
