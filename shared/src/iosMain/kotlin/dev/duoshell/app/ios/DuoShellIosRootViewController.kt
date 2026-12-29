/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.ComposeUIViewController
import dev.duoime.embed.ChromePolicy
import dev.duoime.embed.KeyboardHostCallbacks
import dev.duoime.embed.rememberDuoImeState
import dev.duoime.ui.theme.DuoThemePreset
import dev.duoshell.app.ime.duo.DuoShellTerminalExtensionSpec
import dev.duoshell.app.ime.duo.DuoShellTerminalInputSink
import dev.duoshell.app.platform.NSUserDefaultsSettingsStore
import dev.duoshell.app.platform.SettingsKeyValueStore
import dev.duoshell.app.settings.AppSettingsRepository
import dev.duoshell.app.settings.DeckProportionConstraints
import dev.duoshell.app.ui.DuoShellViewportMode
import dev.duoshell.app.ui.resolveDuoShellViewportMode
import dev.duoshell.app.ui.resolvePortraitIntegratedDuoImeHeightDp
import dev.duoshell.terminal.LocalTerminalPalette
import dev.duoshell.terminal.TerminalCursorAnchor
import dev.duoshell.terminal.TerminalPaletteRegistry
import dev.duoshell.terminal.TerminalPaletteSpec
import dev.duoshell.terminal.defaultMonospaceTypeface
import platform.UIKit.UIViewController

private val IosSurfaceBg = Color(0xFF0B0E14)

/**
 * Primary Swift-callable `UIViewController` entrypoint exported by `DuoShellShared.framework`.
 * Renders the single-source portrait, landscape split, and overlay layout shells paired with
 * `:terminal-view` and `dev.duoime:duoime-embed`.
 */
@Suppress("FunctionNaming", "ktlint:standard:function-naming", "LongParameterList")
fun DuoShellIosRootViewController(
    transportFactory: IosSshTransportFactory? = null,
    credentialStore: IosCredentialStoreBridge = InMemoryIosCredentialStoreBridge(),
    feedbackBridge: IosHostFeedbackBridge = DefaultIosHostFeedbackBridge(),
    settingsStore: SettingsKeyValueStore = NSUserDefaultsSettingsStore(),
    sessionController: IosDuoShellSessionController? = null,
    settingsRepo: AppSettingsRepository? = null,
    onOpenHostManager: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null
): UIViewController = ComposeUIViewController {
    val resolvedSettingsRepo = remember(settingsRepo, settingsStore) {
        settingsRepo ?: AppSettingsRepository(store = settingsStore, isEinkDevice = false)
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
            if (ownsController) {
                resolvedController.dispose()
            }
        }
    }
    DuoShellIosRootComposable(
        sessionController = resolvedController,
        settingsRepo = resolvedSettingsRepo,
        feedbackBridge = feedbackBridge,
        onOpenHostManager = onOpenHostManager,
        onOpenSettings = onOpenSettings
    )
}

/**
 * Unified iOS Compose root consuming the exact same layout shells and [DeckProportionConstraints]
 * as Android.
 */
@Composable
fun DuoShellIosRootComposable(
    sessionController: IosDuoShellSessionController,
    settingsRepo: AppSettingsRepository,
    feedbackBridge: IosHostFeedbackBridge = DefaultIosHostFeedbackBridge(),
    onOpenHostManager: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null
) {
    val settings by settingsRepo.settings.collectAsState()
    val connectionState by sessionController.connectionState.collectAsState()
    val statusMessage by sessionController.statusMessage.collectAsState()
    val profiles by sessionController.profiles.collectAsState()

    var preferOverlay by remember { mutableStateOf(false) }
    var overlayKeyboardVisible by remember { mutableStateOf(true) }
    var landscapeKeyboardVisible by remember { mutableStateOf(true) }
    var activeViewportMode by remember { mutableStateOf(DuoShellViewportMode.PORTRAIT_SINGLE_SCREEN) }
    var terminalCursorAnchor by remember { mutableStateOf<TerminalCursorAnchor?>(null) }

    val duoImeState = rememberDuoImeState(
        hostCallbacks = createIosKeyboardHostCallbacks(feedbackBridge) {
            when (activeViewportMode) {
                DuoShellViewportMode.PORTRAIT_SINGLE_SCREEN -> {
                    preferOverlay = true
                    overlayKeyboardVisible = false
                }
                DuoShellViewportMode.SINGLE_SCREEN_OVERLAY -> overlayKeyboardVisible = false
                DuoShellViewportMode.LANDSCAPE_SPLIT_DECK -> landscapeKeyboardVisible = false
            }
        }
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
    val monoTypeface = remember { defaultMonospaceTypeface() }
    val paletteId = settings.effectiveTerminalPaletteId()
    val terminalPalette = remember(paletteId) { TerminalPaletteRegistry.specFor(paletteId) }
    val chromePolicy = remember(terminalPalette) { resolveIosChromePolicy(terminalPalette) }

    CompositionLocalProvider(LocalTerminalPalette provides terminalPalette) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize().background(IosSurfaceBg)) {
            val widthDp = maxWidth.value
            val heightDp = maxHeight.value
            val viewportMode = resolveDuoShellViewportMode(widthDp, heightDp, preferOverlay)
            SideEffect { activeViewportMode = viewportMode }
            val portraitImeHeightDp = resolvePortraitIntegratedDuoImeHeightDp(
                screenHeightDp = heightDp,
                lowerContentHeightDp = DeckProportionConstraints.MIN_INTEGRATED_DUOIME_HEIGHT_DP,
                effectiveBottomPaddingDp = 0f,
                effectiveBottomDockHeightDp = IOS_TOP_STATUS_BAR_HEIGHT_DP
            )

            val renderTerminal: @Composable (Modifier, Float, ((Int) -> Unit)?) -> Unit =
                { terminalMod, panPx, onTerminalHeightPx ->
                    IosTerminalColumn(
                        sessionController = sessionController,
                        connectionState = connectionState,
                        statusMessage = statusMessage,
                        profiles = profiles,
                        fontSizeSp = settings.terminalFontSizeSp,
                        monoTypeface = monoTypeface,
                        preferOverlay = preferOverlay,
                        panPx = panPx,
                        onToggleOverlay = {
                            preferOverlay = !preferOverlay
                            if (preferOverlay) overlayKeyboardVisible = true
                        },
                        onTapTerminal = {
                            if (preferOverlay && !overlayKeyboardVisible) overlayKeyboardVisible = true
                        },
                        onFontSizeChange = { nextSp -> setIosTerminalFontSizeSp(settingsRepo, nextSp) },
                        onCursorAnchorChanged = { anchor -> terminalCursorAnchor = anchor },
                        onOpenHostManager = onOpenHostManager,
                        onOpenSettings = onOpenSettings,
                        onTerminalHeightPx = onTerminalHeightPx,
                        modifier = terminalMod
                    )
                }

            when (viewportMode) {
                DuoShellViewportMode.PORTRAIT_SINGLE_SCREEN -> IosPortraitDeckView(
                    portraitImeHeightDp = portraitImeHeightDp,
                    duoImeState = duoImeState,
                    terminalSink = terminalSink,
                    chromePolicy = chromePolicy,
                    renderTerminal = renderTerminal
                )
                DuoShellViewportMode.SINGLE_SCREEN_OVERLAY -> IosOverlayDeckView(
                    overlayKeyboardVisible = overlayKeyboardVisible,
                    onToggleOverlayKeyboard = { overlayKeyboardVisible = !overlayKeyboardVisible },
                    cursorAnchor = terminalCursorAnchor,
                    portraitImeHeightDp = portraitImeHeightDp,
                    duoImeState = duoImeState,
                    terminalSink = terminalSink,
                    chromePolicy = chromePolicy,
                    renderTerminal = renderTerminal
                )
                DuoShellViewportMode.LANDSCAPE_SPLIT_DECK -> IosLandscapeSplitDeckView(
                    heightDp = heightDp,
                    landscapeKeyboardVisible = landscapeKeyboardVisible,
                    onToggleLandscapeKeyboard = { landscapeKeyboardVisible = !landscapeKeyboardVisible },
                    duoImeState = duoImeState,
                    terminalSink = terminalSink,
                    chromePolicy = chromePolicy,
                    sessionController = sessionController,
                    feedbackBridge = feedbackBridge,
                    renderTerminal = renderTerminal
                )
            }
        }
    }
}

private fun resolveIosChromePolicy(palette: TerminalPaletteSpec): ChromePolicy {
    val preset = when {
        palette.isMonochrome -> DuoThemePreset.EINK
        palette.isLight -> DuoThemePreset.LIGHT
        else -> DuoThemePreset.DARK
    }
    return ChromePolicy.EMBED_DEFAULT.copy(themePreset = preset)
}

private fun createIosKeyboardHostCallbacks(
    feedbackBridge: IosHostFeedbackBridge,
    onDismiss: () -> Unit
): KeyboardHostCallbacks = KeyboardHostCallbacks(
    onDismissRequested = onDismiss,
    onFeedbackKey = { feedbackBridge.performKeyHaptic(strong = false) },
    onRepeatFeedbackKey = { feedbackBridge.performKeyHaptic(strong = false) },
    onFlickArmed = { feedbackBridge.performKeyHaptic(strong = true) }
)
