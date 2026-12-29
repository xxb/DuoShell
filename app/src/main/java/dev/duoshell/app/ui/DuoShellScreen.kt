/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import android.net.Uri
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.duoime.core.model.FeedbackZone
import dev.duoime.core.model.KeyboardPanel
import dev.duoime.core.model.Language
import dev.duoime.core.sketch.SketchMode
import dev.duoime.embed.KeyboardUiState
import dev.duoime.runtime.DuoImePostureKeys
import dev.duoime.ui.sketch.SketchHostAction
import dev.duoshell.app.display.DisplayDescriptor
import dev.duoshell.app.display.DualScreenPresentationEffect
import dev.duoshell.app.display.SecondaryDisplayState
import dev.duoshell.app.display.isKnownHybridEinkSecondaryDisplay
import dev.duoshell.app.display.isS5ProSecondaryDisplay
import dev.duoshell.app.display.isWirelessOrVirtualSecondaryDisplay
import dev.duoshell.app.display.rememberSecondaryDisplayState
import dev.duoshell.app.display.resolveDualScreenActive
import dev.duoshell.app.display.resolveEffectiveTerminalEinkProfile
import dev.duoshell.app.display.resolveSecondaryDisplayRotationDegrees
import dev.duoshell.app.display.resolveSecondaryDisplayVisualTheme
import dev.duoshell.app.display.resolveSecondaryScreensaverActive
import dev.duoshell.app.display.resolveSecondaryTerminalPaletteId
import dev.duoshell.app.feedback.LocalKeyMotionSuppressed
import dev.duoshell.app.ime.duo.DuoImeGamepadBridge
import dev.duoshell.app.ime.duo.DuoShellDuoImeHost
import dev.duoshell.app.ime.duo.DuoShellDuoImeUiBridge
import dev.duoshell.app.ime.duo.ExternalKeyboardHostEnv
import dev.duoshell.app.ime.duo.ExternalKeyboardTerminalCallbacks
import dev.duoshell.app.ime.duo.HardwareKeyboardHostBridge
import dev.duoshell.app.ime.duo.IntegratedDuoImeRolloutNotice
import dev.duoshell.app.ime.duo.IntegratedFeedbackQuickSwitch
import dev.duoshell.app.ime.duo.IntegratedHardwareKeyboardRouter
import dev.duoshell.app.ime.duo.KeyboardModeQuickSwitch
import dev.duoshell.app.ime.duo.LocalDuoShellDuoImeHost
import dev.duoshell.app.ime.duo.LocalIntegratedDuoImeRolloutNotice
import dev.duoshell.app.ime.duo.LocalIntegratedFeedbackQuickSwitch
import dev.duoshell.app.ime.duo.LocalIntegratedSketchHostChrome
import dev.duoshell.app.ime.duo.LocalIntegratedSketchHostStatus
import dev.duoshell.app.ime.duo.LocalIntegratedSwapScreenAction
import dev.duoshell.app.ime.duo.LocalKeyboardModeQuickSwitch
import dev.duoshell.app.ime.duo.SketchHostChromeHook
import dev.duoshell.app.ime.duo.feedbackKeyToDuoShellSpec
import dev.duoshell.app.ime.duo.isPhysicalQwertyKeyboardActive
import dev.duoshell.app.ime.duo.shouldRecordDuoImeTheaterStrike
import dev.duoshell.app.input.GamepadDangerActionGuard
import dev.duoshell.app.input.GamepadModifierState
import dev.duoshell.app.input.GamepadStickScrollBridge
import dev.duoshell.app.input.GamepadTerminalAction
import dev.duoshell.app.input.GuardedGamepadAction
import dev.duoshell.app.input.GuardedGamepadDecision
import dev.duoshell.app.input.LeftStickCandidateAction
import dev.duoshell.app.input.LeftStickTmuxWindowDirection
import dev.duoshell.app.input.RightStickModuleDirection
import dev.duoshell.app.input.isGamepadInputSource
import dev.duoshell.app.input.mapGamepadKeyEvent
import dev.duoshell.app.input.resolveGuardedGamepadAction
import dev.duoshell.app.input.shouldGamepadActionClearPasswordPromptTaint
import dev.duoshell.app.input.shouldGamepadActionSwitchImeToEnglish
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DeckProportionConstraints
import dev.duoshell.app.settings.DualScreenRole
import dev.duoshell.app.settings.KeyboardMode
import dev.duoshell.app.settings.resolveEffectiveKeyboardMode
import dev.duoshell.app.ssh.SshSessionManager
import dev.duoshell.app.ui.components.BookReaderSpanSecondaryHost
import dev.duoshell.app.ui.components.BookReaderSpanSessionState
import dev.duoshell.app.ui.components.BookSpanSecondarySpec
import dev.duoshell.app.ui.components.EinkBookReaderModalCallbacks
import dev.duoshell.app.ui.components.GamepadCompactPillOverlay
import dev.duoshell.app.ui.components.GamepadCompactPillPayload
import dev.duoshell.app.ui.components.GamepadFeedbackResolution
import dev.duoshell.app.ui.components.GamepadHudKind
import dev.duoshell.app.ui.components.GamepadHudOverlay
import dev.duoshell.app.ui.components.GamepadHudPayload
import dev.duoshell.app.ui.components.GamepadKeyFeedbackState
import dev.duoshell.app.ui.components.GamepadScrollPillLabels
import dev.duoshell.app.ui.components.GamepadStickRadarOverlay
import dev.duoshell.app.ui.components.IntegratedKeyboardMountContext
import dev.duoshell.app.ui.components.LocalGamepadKeyFeedback
import dev.duoshell.app.ui.components.LocalWhiteboardInputOwner
import dev.duoshell.app.ui.components.ReaderDisplayMetrics
import dev.duoshell.app.ui.components.SketchHapticSettings
import dev.duoshell.app.ui.components.VerticalDeckSplitter
import dev.duoshell.app.ui.components.WhiteboardInputOwner
import dev.duoshell.app.ui.components.isIntegratedKeyboardSurfaceMounted
import dev.duoshell.app.ui.components.rememberUnifiedShapeSnappedHandler
import dev.duoshell.app.ui.components.resolveGamepadVisualFeedback
import dev.duoshell.app.ui.components.resolveWhiteboardInputOwner
import dev.duoshell.app.ui.i18n.AppStrings
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.i18n.rememberAppStrings
import dev.duoshell.app.ui.theme.DuoShellTheme
import dev.duoshell.app.ui.theme.LocalChineseVariant
import dev.duoshell.app.ui.theme.LocalCyberMonoTypeface
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalEinkKaleidoAccent
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.isEink
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import dev.duoshell.terminal.TerminalPaletteRegistry
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine

@Composable
internal fun rememberEffectiveBottomDockHeightDp(): Float {
    val density = LocalDensity.current
    return maxOf(
        DeckProportionConstraints.BOTTOM_DOCK_HEIGHT_DP,
        with(density) { 30.sp.toDp().value + 48f }
    )
}

@Composable
internal fun rememberEffectiveDualScreenDockHeightsDp(): Pair<Float, Float> {
    val density = LocalDensity.current
    val singleRowDp = maxOf(
        DeckProportionConstraints.DUAL_SCREEN_SINGLE_ROW_DOCK_HEIGHT_DP,
        with(density) { 15.sp.toDp().value + 20f }
    )
    val twoRowDp = maxOf(
        DeckProportionConstraints.DUAL_SCREEN_TWO_ROW_DOCK_HEIGHT_DP,
        with(density) { 30.sp.toDp().value + 36f }
    )
    return singleRowDp to twoRowDp
}

internal fun resolveNextCloseArmedSessionId(
    currentArmedId: String?,
    targetSessionId: String,
    isSandbox: Boolean,
    isLongPress: Boolean
): String? {
    if (isSandbox || !isLongPress) return null
    return if (currentArmedId == targetSessionId) null else targetSessionId
}

@Stable
private class GamepadHudBannerState {
    var payload: GamepadHudPayload? by mutableStateOf(null)
    var seq: Long by mutableLongStateOf(0L)
        private set

    fun show(text: String, badge: String? = null, kind: GamepadHudKind = GamepadHudKind.INFO) {
        payload = GamepadHudPayload(message = text, badge = badge, kind = kind)
        seq++
    }

    fun clear() {
        payload = null
    }
}

/**
 * Activity-scoped host bridges supplied by `MainActivity` into [DuoShellScreen].
 */
data class DuoShellActivityHost(
    val onReassertImmersive: () -> Unit,
    val gamepadStickBridge: GamepadStickScrollBridge? = null,
    val hardwareKeyboardBridge: HardwareKeyboardHostBridge? = null,
    val duoImeHost: DuoShellDuoImeHost? = null,
    val onAllowSystemImeChanged: (Boolean) -> Unit = {},
    val onRelocateToDefaultDisplay: (Boolean) -> Unit = {},
    val onPickUploadFile: (((Uri) -> Unit) -> Boolean)? = null,
    val remoteDownloadHost: RemoteDownloadHostBridge? = null
)

private data class UnifiedWhiteboardHostState(
    val inputOwner: WhiteboardInputOwner = WhiteboardInputOwner.BAY_STRIP,
    val integratedSketchChrome: SketchHostChromeHook? = null
)

private data class PrimaryDualScreenFlags(
    val available: Boolean,
    val active: Boolean,
    val secondaryWireless: Boolean,
    val isActiveTerminalEink: Boolean,
    val secondaryPresentationEnabled: Boolean,
    val isS5ProSecondary: Boolean = false,
    val requiresHostRelocationToDefault: Boolean = false
)

private data class PrimaryHostConfig(
    val effectiveBottomDockHeightDp: Float,
    val dualScreenFlags: PrimaryDualScreenFlags,
    val gamepadStickBridge: GamepadStickScrollBridge?,
    val hardwareKeyboardBridge: HardwareKeyboardHostBridge? = null,
    val hudBanner: GamepadHudBannerState,
    val keyFeedback: GamepadKeyFeedbackState,
    val bookReaderSpanState: BookReaderSpanSessionState? = null,
    val duoImeHost: DuoShellDuoImeHost? = null,
    val onAllowSystemImeChanged: (Boolean) -> Unit = {},
    val onRelocateToDefaultDisplay: (Boolean) -> Unit = {},
    val whiteboardHost: UnifiedWhiteboardHostState = UnifiedWhiteboardHostState(),
    val remoteDownloadHost: RemoteDownloadHostBridge? = null
)

internal fun resolveIntegratedSwapScreenAction(
    dualScreenAvailable: Boolean,
    dualScreenActive: Boolean,
    onSwapRole: () -> Unit,
    onEnableDualScreen: () -> Unit
): (() -> Unit)? = when {
    !dualScreenAvailable -> null
    dualScreenActive -> onSwapRole
    else -> onEnableDualScreen
}

private fun buildGamepadScrollPillLabels(strings: AppStrings): GamepadScrollPillLabels = GamepadScrollPillLabels(
    scrollUp = strings.deck.gamepadPillScrollUp,
    scrollDown = strings.deck.gamepadPillScrollDown,
    pageUp = strings.deck.gamepadPillPageUp,
    pageDown = strings.deck.gamepadPillPageDown
)

@Composable
fun DuoShellScreen(viewModel: DuoShellViewModel, host: DuoShellActivityHost) {
    val secondaryDisplayState by rememberSecondaryDisplayState()
    val topologyDescriptor = secondaryDisplayState.descriptor
    val secondaryDescriptor = topologyDescriptor?.takeIf {
        !secondaryDisplayState.requiresHostRelocationToDefault && secondaryDisplayState.display != null
    }
    val currentSettings by viewModel.settingsRepo.settings.collectAsState()
    val wantsDualScreen = resolveDualScreenActive(
        settings = currentSettings,
        secondaryDisplay = topologyDescriptor
    )
    val dualScreenActive = wantsDualScreen && secondaryDescriptor != null
    BindDualScreenHostRelocationEffect(
        wantsDualScreen = wantsDualScreen,
        secondaryDisplayState = secondaryDisplayState,
        onRelocateToDefaultDisplay = host.onRelocateToDefaultDisplay
    )
    val uiState = rememberDuoShellUiState(
        viewModel = viewModel,
        onReassertImmersive = host.onReassertImmersive,
        dualScreenActive = dualScreenActive,
        duoImeHost = host.duoImeHost,
        onPickUploadFile = host.onPickUploadFile
    )
    BindDuoShellLifecycleEffects(viewModel = viewModel, uiState = uiState)
    val effectiveBottomDockHeightDp = rememberEffectiveBottomDockHeightDp()
    val actions = rememberDuoShellActions(
        viewModel = viewModel,
        uiState = uiState,
        onReassertImmersive = host.onReassertImmersive,
        dualScreenActive = dualScreenActive
    )
    val settings = uiState.streams.settings
    val appStrings = rememberAppStrings(settings.appLanguage)
    val whiteboardHost = rememberUnifiedWhiteboardHostState(
        uiState = uiState,
        actions = actions,
        duoImeHost = host.duoImeHost,
        dualScreenActive = dualScreenActive,
        appStrings = appStrings
    )
    val (hudBanner, keyFeedback) = rememberGamepadFeedbackStates()
    val bookReaderSpanState = remember { BookReaderSpanSessionState() }
    BindSecondaryReaderMetricsEffect(
        secondaryDescriptor = secondaryDescriptor,
        dualScreenActive = dualScreenActive,
        spanState = bookReaderSpanState
    )
    val bookReaderSpanActive = uiState.streams.bookReaderDocument != null &&
        dualScreenActive &&
        settings.bookReaderDualScreenSpan
    val isHybridEinkSecondary = secondaryDescriptor != null &&
        isKnownHybridEinkSecondaryDisplay(secondaryDescriptor)
    val effectiveTerminalEinkProfile = resolveEffectiveTerminalEinkProfile(
        settings = settings,
        dualScreenActive = dualScreenActive,
        isHybridEinkSecondary = isHybridEinkSecondary
    )
    BindDualScreenEffects(
        viewModel = viewModel,
        uiState = uiState,
        dualScreenActive = dualScreenActive,
        effectiveTerminalEinkProfile = effectiveTerminalEinkProfile
    )
    val dualScreenFlags = buildPrimaryDualScreenFlags(
        secondaryDisplayState = secondaryDisplayState,
        secondaryDescriptor = secondaryDescriptor,
        dualScreenActive = dualScreenActive,
        settings = settings,
        uiState = uiState,
        bookReaderSpanActive = bookReaderSpanActive,
        isActiveTerminalEink = effectiveTerminalEinkProfile.first
    )

    PrimaryDuoShellHost(
        viewModel = viewModel,
        uiState = uiState,
        actions = actions,
        config = PrimaryHostConfig(
            effectiveBottomDockHeightDp = effectiveBottomDockHeightDp,
            dualScreenFlags = dualScreenFlags,
            gamepadStickBridge = host.gamepadStickBridge,
            hardwareKeyboardBridge = host.hardwareKeyboardBridge,
            hudBanner = hudBanner,
            keyFeedback = keyFeedback,
            bookReaderSpanState = bookReaderSpanState,
            duoImeHost = host.duoImeHost,
            onAllowSystemImeChanged = host.onAllowSystemImeChanged,
            onRelocateToDefaultDisplay = host.onRelocateToDefaultDisplay,
            whiteboardHost = whiteboardHost,
            remoteDownloadHost = host.remoteDownloadHost
        )
    )

    SecondaryDisplayPresentationHost(
        uiState = uiState,
        actions = actions,
        config = SecondaryPresentationConfig(
            displayState = secondaryDisplayState,
            presentationEnabled = dualScreenFlags.secondaryPresentationEnabled,
            effectiveBottomDockHeightDp = effectiveBottomDockHeightDp,
            appStrings = appStrings,
            hudBanner = hudBanner,
            keyFeedback = keyFeedback,
            gamepadStickBridge = host.gamepadStickBridge,
            duoImeHost = host.duoImeHost,
            whiteboardHost = whiteboardHost,
            bookReaderSpanActive = bookReaderSpanActive,
            bookReaderSpanState = bookReaderSpanState,
            onMarkInteraction = uiState.screensaver::recordUserInteraction,
            onWakeScreensaver = {
                uiState.screensaver.dismissScreensaver()
                viewModel.onForegroundWake()
            }
        )
    )
}

@Suppress("LongParameterList")
private fun buildPrimaryDualScreenFlags(
    secondaryDisplayState: SecondaryDisplayState,
    secondaryDescriptor: DisplayDescriptor?,
    dualScreenActive: Boolean,
    settings: AppSettings,
    uiState: DuoShellUiState,
    bookReaderSpanActive: Boolean,
    isActiveTerminalEink: Boolean
): PrimaryDualScreenFlags {
    val topologyDescriptor = secondaryDisplayState.descriptor
    val secondaryPresentationEnabled = resolveSecondaryPresentationEnabled(
        dualScreenActive = dualScreenActive,
        role = settings.dualScreenRole,
        dualScreenDeckHidden = uiState.deckVisibility.dualScreenDeckHidden,
        systemImeModalOpen = uiState.dialogs.usesSystemIme ||
            (dualScreenActive && settings.keyboardMode == KeyboardMode.SYSTEM_IME),
        bookReaderSpanActive = bookReaderSpanActive
    )
    return PrimaryDualScreenFlags(
        available = topologyDescriptor != null,
        active = dualScreenActive,
        secondaryWireless = topologyDescriptor != null && isWirelessOrVirtualSecondaryDisplay(topologyDescriptor),
        isActiveTerminalEink = isActiveTerminalEink,
        secondaryPresentationEnabled = secondaryPresentationEnabled,
        isS5ProSecondary = secondaryDescriptor != null && isS5ProSecondaryDisplay(secondaryDescriptor),
        requiresHostRelocationToDefault = secondaryDisplayState.requiresHostRelocationToDefault
    )
}

@Composable
private fun BindDualScreenHostRelocationEffect(
    wantsDualScreen: Boolean,
    secondaryDisplayState: SecondaryDisplayState,
    onRelocateToDefaultDisplay: (Boolean) -> Unit
) {
    var lastWantsDualScreen by remember { mutableStateOf(wantsDualScreen) }
    LaunchedEffect(
        wantsDualScreen,
        secondaryDisplayState.requiresHostRelocationToDefault,
        secondaryDisplayState.primaryDisplayId
    ) {
        val toggledOnByUser = wantsDualScreen && !lastWantsDualScreen
        lastWantsDualScreen = wantsDualScreen
        if (wantsDualScreen && secondaryDisplayState.requiresHostRelocationToDefault) {
            onRelocateToDefaultDisplay(toggledOnByUser)
        }
    }
}

@Composable
private fun rememberIntegratedSwapScreenAction(
    dualScreenFlags: PrimaryDualScreenFlags,
    requiresHostRelocationToDefault: Boolean,
    actions: DuoShellActions,
    onRelocateToDefaultDisplay: (Boolean) -> Unit
): (() -> Unit)? = remember(
    dualScreenFlags.available,
    dualScreenFlags.active,
    dualScreenFlags.secondaryWireless,
    requiresHostRelocationToDefault,
    actions.layout,
    onRelocateToDefaultDisplay
) {
    resolveIntegratedSwapScreenAction(
        dualScreenAvailable = dualScreenFlags.available,
        dualScreenActive = dualScreenFlags.active,
        onSwapRole = actions.layout.onSwapDualScreenRole,
        onEnableDualScreen = {
            actions.layout.onToggleDualScreenMode(dualScreenFlags.secondaryWireless)
            if (requiresHostRelocationToDefault) {
                onRelocateToDefaultDisplay(true)
            }
        }
    )
}

@Composable
private fun rememberGamepadFeedbackStates(): Pair<GamepadHudBannerState, GamepadKeyFeedbackState> {
    val hudBanner = remember { GamepadHudBannerState() }
    LaunchedEffect(hudBanner.seq) {
        if (hudBanner.payload != null) {
            delay(1_500L)
            hudBanner.clear()
        }
    }
    val keyFeedback = remember { GamepadKeyFeedbackState() }
    LaunchedEffect(keyFeedback.transientSeq) {
        if (keyFeedback.transientPill != null) {
            delay(650L)
            keyFeedback.clearTransientPill()
        }
    }
    return hudBanner to keyFeedback
}

@Composable
private fun rememberIntegratedDuoImeRolloutNotice(
    uiState: DuoShellUiState,
    actions: DuoShellActions
): IntegratedDuoImeRolloutNotice {
    val visible = uiState.streams.settings.showIntegratedDuoImeRolloutHint &&
        !uiState.dialogs.hasOpenModal &&
        uiState.streams.remoteFileDownload == null
    return remember(visible, actions.layout) {
        IntegratedDuoImeRolloutNotice(
            visible = visible,
            onSwitchToClassic = { actions.layout.onSelectKeyboardMode(KeyboardMode.CLASSIC) },
            onDismiss = actions.layout.onDismissIntegratedDuoImeRolloutHint
        )
    }
}

@Composable
private fun rememberIntegratedFeedbackQuickSwitch(
    settings: AppSettings,
    actions: DuoShellActions
): IntegratedFeedbackQuickSwitch = remember(
    settings.hapticEnabled,
    settings.soundEnabled,
    actions.layout
) {
    IntegratedFeedbackQuickSwitch(
        hapticEnabled = settings.hapticEnabled,
        onToggleHaptic = actions.layout.onToggleHapticFeedback,
        soundEnabled = settings.soundEnabled,
        onToggleSound = actions.layout.onToggleSoundFeedback
    )
}

@Composable
private fun rememberUnifiedWhiteboardHostState(
    uiState: DuoShellUiState,
    actions: DuoShellActions,
    duoImeHost: DuoShellDuoImeHost?,
    dualScreenActive: Boolean,
    appStrings: AppStrings
): UnifiedWhiteboardHostState {
    val settings = uiState.streams.settings
    val sketch = uiState.sketch
    val configuration = LocalConfiguration.current
    val isPortraitLayout = resolveIsPortraitLayout(
        screenWidthDp = configuration.screenWidthDp.toFloat(),
        screenHeightDp = configuration.screenHeightDp.toFloat()
    )
    val isSingleScreenOverlay = uiState.deckVisibility.isSingleScreenOverlayActive(dualScreenActive)
    val effectiveKeyboardMode = resolveEffectiveKeyboardMode(
        requested = settings.keyboardMode,
        isDualScreen = dualScreenActive,
        isPortraitLayout = isPortraitLayout,
        isSingleScreenOverlay = isSingleScreenOverlay,
        handMode = settings.handMode
    )
    val integratedMounted = isIntegratedKeyboardSurfaceMounted(
        IntegratedKeyboardMountContext(
            isIntegratedDuoIme = effectiveKeyboardMode == KeyboardMode.INTEGRATED_DUOIME && duoImeHost != null,
            deckVisible = uiState.deckVisibility.isDeckVisible(dualScreenActive),
            dualScreenActive = dualScreenActive,
            isSingleScreenOverlay = isSingleScreenOverlay,
            isPortraitLayout = isPortraitLayout,
            dualScreenBoardActive = uiState.deckVisibility.dualScreenBoardActive,
            portraitBoardActive = uiState.deckVisibility.portraitBoardActive
        )
    )
    val emptyDuoUiFlow = remember { MutableStateFlow<KeyboardUiState?>(null) }
    val duoUiState by (duoImeHost?.controller?.uiState ?: emptyDuoUiFlow).collectAsState()
    val duoDerived = duoUiState?.derived
    val keyboardOnWhiteboard = integratedMounted &&
        duoDerived?.panel == KeyboardPanel.SKETCH &&
        duoDerived.sketchMode == SketchMode.WHITEBOARD
    val inputOwner = resolveWhiteboardInputOwner(
        modalOpen = uiState.dialogs.showExpandedWhiteboard,
        integratedKeyboardOnWhiteboard = keyboardOnWhiteboard
    )
    LaunchedEffect(inputOwner, sketch.boardState) {
        sketch.boardState.cancelActiveGesture()
    }

    val onShapeSnapped = rememberUnifiedShapeSnappedHandler(
        onMarkInteraction = uiState.screensaver::recordUserInteraction,
        feedbackController = uiState.feedbackController,
        hapticSettings = SketchHapticSettings(
            enabled = settings.hapticEnabled,
            strength = settings.hapticStrength
        )
    )
    val keyboardOwnsInput = inputOwner == WhiteboardInputOwner.KEYBOARD_PANEL
    val canEditKeyboard = keyboardOwnsInput && !sketch.isBusy
    val inWhiteboardMode = duoDerived?.sketchMode == SketchMode.WHITEBOARD
    val keyboardHostActions = if (inWhiteboardMode) {
        listOf(
            SketchHostAction(
                id = "kb_wb_file",
                label = appStrings.overlays.whiteboardPick,
                enabled = canEditKeyboard,
                onClick = {
                    if (canEditKeyboard) sketch.pickFile()
                }
            ),
            SketchHostAction(
                id = "kb_wb_theater",
                label = appStrings.overlays.whiteboardSendToTheater,
                enabled = canEditKeyboard,
                onClick = {
                    if (canEditKeyboard) {
                        sketch.sendToTheater { sceneJson ->
                            actions.layout.onApplySketchSceneToTheater(sceneJson, null)
                        }
                    }
                }
            ),
            SketchHostAction(
                id = "kb_wb_expand",
                label = "⛶",
                enabled = keyboardOwnsInput,
                contentDescription = appStrings.overlays.whiteboardExpandOpen,
                onClick = {
                    if (keyboardOwnsInput) sketch.expandModal()
                }
            )
        )
    } else {
        emptyList()
    }
    val chromeHook = SketchHostChromeHook(
        onPasteSketchBackground = {
            if (canEditKeyboard) sketch.pasteImage()
        },
        onPickSketchBackground = {
            if (canEditKeyboard) sketch.pickBackgroundPhoto()
        },
        sketchHostActions = keyboardHostActions,
        onSketchShapeSnapped = onShapeSnapped,
        onExportSketchPngBytes = { pngBytes ->
            if (canEditKeyboard) sketch.uploadPngBytes(pngBytes)
        },
        sketchInputEnabled = canEditKeyboard
    )
    return UnifiedWhiteboardHostState(
        inputOwner = inputOwner,
        integratedSketchChrome = chromeHook
    )
}

@Composable
private fun BindSecondaryReaderMetricsEffect(
    secondaryDescriptor: dev.duoshell.app.display.DisplayDescriptor?,
    dualScreenActive: Boolean,
    spanState: BookReaderSpanSessionState
) {
    val secondaryXdpiFallback = LocalContext.current.resources.displayMetrics.xdpi
    LaunchedEffect(secondaryDescriptor, dualScreenActive) {
        if (!dualScreenActive || secondaryDescriptor == null) {
            spanState.secondaryMetrics = null
        } else if (spanState.secondaryMetrics == null) {
            spanState.secondaryMetrics = ReaderDisplayMetrics(
                widthPx = secondaryDescriptor.widthPx,
                heightPx = secondaryDescriptor.heightPx,
                density = (secondaryDescriptor.densityDpi / 160f).coerceAtLeast(0.5f),
                xdpi = if (secondaryDescriptor.xdpi > 0f) secondaryDescriptor.xdpi else secondaryXdpiFallback
            )
        }
    }
}

@Composable
private fun BindDualScreenEffects(
    viewModel: DuoShellViewModel,
    uiState: DuoShellUiState,
    dualScreenActive: Boolean,
    effectiveTerminalEinkProfile: Pair<Boolean, Boolean>
) {
    val role = uiState.streams.settings.dualScreenRole
    LaunchedEffect(dualScreenActive, role) {
        uiState.anchors.fingerStrikeAnchor = null
    }
    LaunchedEffect(dualScreenActive, role, effectiveTerminalEinkProfile) {
        val overrideProfile = if (dualScreenActive && role == DualScreenRole.TERMINAL_ON_SECONDARY) {
            effectiveTerminalEinkProfile
        } else {
            null
        }
        viewModel.setEffectiveTerminalEinkOverride(overrideProfile)
    }
    DisposableEffect(viewModel) {
        onDispose {
            viewModel.setEffectiveTerminalEinkOverride(null)
        }
    }
}

private class RootGamepadState(
    val focusRequester: FocusRequester,
    val modifierState: GamepadModifierState,
    val dangerGuard: GamepadDangerActionGuard
) {
    var hasFocusInSubtree: Boolean = false
}

internal fun shouldRequestRootGamepadFocus(enabled: Boolean, blocked: Boolean, hasFocusInSubtree: Boolean): Boolean =
    enabled && !blocked && !hasFocusInSubtree

private fun isUiBlockedByModalOrScreensaver(uiState: DuoShellUiState): Boolean = uiState.dialogs.hasOpenModal ||
    uiState.streams.bookReaderDocument != null ||
    uiState.streams.remoteFileDownload != null ||
    uiState.screensaver.isScreensaverActive

@Composable
private fun rememberRootGamepadState(
    uiState: DuoShellUiState,
    enabled: Boolean,
    bridge: GamepadStickScrollBridge?,
    onClearHardwareCtrl: () -> Unit,
    onClearKeyFeedback: () -> Unit
): RootGamepadState {
    val blocked = isUiBlockedByModalOrScreensaver(uiState)
    val state = remember(bridge) {
        RootGamepadState(
            focusRequester = FocusRequester(),
            modifierState = bridge?.modifierState ?: GamepadModifierState(),
            dangerGuard = bridge?.dangerGuard ?: GamepadDangerActionGuard()
        )
    }
    LaunchedEffect(enabled, blocked) {
        state.modifierState.reset()
        state.dangerGuard.reset()
        onClearHardwareCtrl()
        onClearKeyFeedback()
        if (shouldRequestRootGamepadFocus(enabled, blocked, state.hasFocusInSubtree)) {
            runCatching { state.focusRequester.requestFocus() }
        }
    }
    return state
}

private val TMUX_PREV_WINDOW_BYTES = "\u0002p".toByteArray(Charsets.US_ASCII)
private val TMUX_NEXT_WINDOW_BYTES = "\u0002n".toByteArray(Charsets.US_ASCII)

private data class GamepadMotionFrameEnv(
    val gamepadState: RootGamepadState,
    val viewModel: DuoShellViewModel,
    val uiState: DuoShellUiState,
    val hudBanner: GamepadHudBannerState,
    val fontSizeHudPrefix: String,
    val keyFeedback: GamepadKeyFeedbackState,
    val actions: DuoShellActions,
    val metricsProvider: () -> DeckViewportMetrics,
    val stringsProvider: () -> AppStrings
)

private data class GamepadStickEffectHost(
    val config: PrimaryHostConfig,
    val enabled: Boolean,
    val gamepadState: RootGamepadState,
    val metrics: DeckViewportMetrics,
    val actions: DuoShellActions
)

private fun stepGamepadMotionFrame(activeBridge: GamepadStickScrollBridge, dtSec: Float, env: GamepadMotionFrameEnv) {
    val step = activeBridge.stickState.advance(
        dtSeconds = dtSec,
        remoteWheelActive = env.viewModel.isActiveTerminalRemoteWheel(),
        l1Turbo = activeBridge.l1Held || env.gamepadState.modifierState.l1Held
    )
    if (step != null) {
        env.uiState.screensaver.recordUserInteraction()
        env.viewModel.onAnalogStickScroll(step.scrollUp, step.steps)
    }
    activeBridge.stickState.advanceHorizontalTmux(dtSec)?.let { dir ->
        dispatchLeftStickTmuxSwitch(dir, env)
    }
    val fontDelta = activeBridge.rightStickState.advance(dtSec)
    if (fontDelta != 0) {
        env.uiState.screensaver.recordUserInteraction()
        val activeSession = env.uiState.streams.activeSession
        val resolved = env.viewModel.stepActiveTerminalFontSize(
            deltaSp = fontDelta.toFloat(),
            focusedHerdrTerminal = activeSession?.herdrTerminal,
            boardSnapshot = env.uiState.herdrBoard.snapshotFor(activeSession?.id)
        )
        env.hudBanner.show(
            text = "${env.fontSizeHudPrefix}${resolved.fontSizeSp.roundToInt()} sp",
            badge = if (resolved.isBoardLocked) "Aa📌" else "Aa",
            kind = GamepadHudKind.INFO
        )
    }
    activeBridge.rightStickState.advanceHorizontalModule(dtSec)?.let { dir ->
        dispatchRightStickModuleSwitch(dir, env)
    }
    activeBridge.isScrolling =
        activeBridge.stickState.hasActiveMotion || activeBridge.rightStickState.hasActiveMotion
    activeBridge.refreshRadar(SystemClock.uptimeMillis())
}

private fun dispatchLeftStickTmuxSwitch(dir: LeftStickTmuxWindowDirection, env: GamepadMotionFrameEnv) {
    env.uiState.screensaver.recordUserInteraction()
    env.gamepadState.dangerGuard.reset()
    val (badge, label, bytes) = when (dir) {
        LeftStickTmuxWindowDirection.PREVIOUS -> Triple("L←", "^b p", TMUX_PREV_WINDOW_BYTES)
        LeftStickTmuxWindowDirection.NEXT -> Triple("L→", "^b n", TMUX_NEXT_WINDOW_BYTES)
    }
    env.keyFeedback.apply(
        GamepadFeedbackResolution.CompactPill(
            GamepadCompactPillPayload(badge = badge, label = label, persistent = false)
        )
    )
    env.uiState.streams.activeSession?.let { session ->
        env.viewModel.onTerminalDirectInput(session, bytes)
    }
}

private data class LeftStickCandidateDispatchCtx(
    val viewModel: DuoShellViewModel,
    val uiState: DuoShellUiState,
    val config: PrimaryHostConfig,
    val strings: AppStrings,
    val isIntegratedDuoIme: Boolean
)

private fun dispatchLeftStickCandidateAction(action: LeftStickCandidateAction, ctx: LeftStickCandidateDispatchCtx) {
    val uiState = ctx.uiState
    val viewModel = ctx.viewModel
    val strings = ctx.strings
    uiState.screensaver.recordUserInteraction()
    val duoImeHost = ctx.config.duoImeHost
    val keyFeedback = ctx.config.keyFeedback
    if (ctx.isIntegratedDuoIme && duoImeHost != null) {
        val navAction = DuoImeGamepadBridge.mapLeftStickActionToCandidateNav(action)
        duoImeHost.dispatchNav(navAction)
        val (badge, label) = when (action) {
            LeftStickCandidateAction.EXPAND -> "L↓" to strings.deck.gamepadPillCandidateExpand
            LeftStickCandidateAction.COLLAPSE -> "L↑" to strings.deck.gamepadPillCandidateCollapse
            LeftStickCandidateAction.MOVE_LEFT -> "L←" to "◀"
            LeftStickCandidateAction.MOVE_RIGHT -> "L→" to "▶"
        }
        keyFeedback.apply(
            GamepadFeedbackResolution.CompactPill(
                GamepadCompactPillPayload(badge = badge, label = label, persistent = false)
            )
        )
        return
    }
    val isExpanded = viewModel.imeSnapshot.value.isExpandedWindow
    when (action) {
        LeftStickCandidateAction.EXPAND -> {
            if (!isExpanded && viewModel.toggleImeCandidateExpanded()) {
                keyFeedback.apply(
                    GamepadFeedbackResolution.CompactPill(
                        GamepadCompactPillPayload(
                            badge = "L↓",
                            label = strings.deck.gamepadPillCandidateExpand,
                            persistent = false
                        )
                    )
                )
            }
        }
        LeftStickCandidateAction.COLLAPSE -> {
            if (isExpanded) {
                viewModel.collapseImeCandidateExpanded()
                keyFeedback.apply(
                    GamepadFeedbackResolution.CompactPill(
                        GamepadCompactPillPayload(
                            badge = "L↑",
                            label = strings.deck.gamepadPillCandidateCollapse,
                            persistent = false
                        )
                    )
                )
            }
        }
        LeftStickCandidateAction.MOVE_LEFT,
        LeftStickCandidateAction.MOVE_RIGHT -> Unit
    }
}

private fun dispatchRightStickModuleSwitch(dir: RightStickModuleDirection, env: GamepadMotionFrameEnv) {
    val settings = env.uiState.streams.settings
    val slot = resolveActiveVisibleBaySlot(
        settings = settings,
        metrics = env.metricsProvider(),
        deckVisibility = env.uiState.deckVisibility
    ) ?: return
    val currentModule = when (slot) {
        ActiveVisibleBaySlot.DUAL_SCREEN -> settings.dualScreenBayModule
        ActiveVisibleBaySlot.PORTRAIT -> settings.portraitBayModule
        ActiveVisibleBaySlot.PRIMARY -> settings.primaryBayModule
        ActiveVisibleBaySlot.LEFT_SPLIT -> settings.effectiveLeftSplitBayModule()
    }
    val step = if (dir == RightStickModuleDirection.NEXT) 1 else -1
    val nextModule = cycleDeckBayModule(currentModule, step)
    if (nextModule == currentModule) return
    env.uiState.screensaver.recordUserInteraction()
    env.gamepadState.dangerGuard.reset()
    when (slot) {
        ActiveVisibleBaySlot.DUAL_SCREEN -> env.actions.layout.onSelectDualScreenBayModule(nextModule)
        ActiveVisibleBaySlot.PORTRAIT -> env.actions.layout.onSelectPortraitBayModule(nextModule)
        ActiveVisibleBaySlot.PRIMARY -> env.actions.layout.onSelectPrimaryBayModule(nextModule)
        ActiveVisibleBaySlot.LEFT_SPLIT -> env.actions.layout.onSelectLeftSplitBayModule(nextModule)
    }
    val badge = if (dir == RightStickModuleDirection.PREVIOUS) "R←" else "R→"
    val label = env.stringsProvider().deckBayModuleSwitcherChipLabel(nextModule)
    env.keyFeedback.apply(
        GamepadFeedbackResolution.CompactPill(
            GamepadCompactPillPayload(badge = badge, label = label, persistent = false)
        )
    )
}

@Composable
private fun BindGamepadStickScrollEffect(
    host: GamepadStickEffectHost,
    viewModel: DuoShellViewModel,
    uiState: DuoShellUiState
) {
    val config = host.config
    val enabled = host.enabled
    val gamepadState = host.gamepadState
    val activeBridge = config.gamepadStickBridge ?: return
    val appStrings = LocalAppStrings.current
    val latestStrings by rememberUpdatedState(appStrings)
    val latestMetrics by rememberUpdatedState(host.metrics)
    val latestActions by rememberUpdatedState(host.actions)
    val scrollLabels = buildGamepadScrollPillLabels(appStrings)
    val radarEnabled = uiState.streams.settings.gamepadStickRadarEnabled
    val effectiveEnabled = enabled && !isUiBlockedByModalOrScreensaver(uiState)
    val duoImeHost = config.duoImeHost
    val fallbackSelectionFlow = remember { MutableStateFlow(false) }
    val duoSelectionActive by (duoImeHost?.isSelectionActive ?: fallbackSelectionFlow).collectAsState()
    val effectiveKeyboardMode = resolveEffectiveKeyboardMode(
        requested = uiState.streams.settings.keyboardMode,
        isDualScreen = config.dualScreenFlags.active,
        isPortraitLayout = host.metrics.isPortraitLayout,
        isSingleScreenOverlay = uiState.deckVisibility.isSingleScreenOverlayActive(config.dualScreenFlags.active),
        handMode = uiState.streams.settings.handMode
    )
    val isIntegratedDuoIme = effectiveKeyboardMode == KeyboardMode.INTEGRATED_DUOIME && duoImeHost != null
    val imeCandidateMode = if (isIntegratedDuoIme) {
        duoSelectionActive
    } else {
        uiState.streams.imeSnapshot.hasPreEdit
    }
    val activeBaySlot = resolveActiveVisibleBaySlot(
        settings = uiState.streams.settings,
        metrics = host.metrics,
        deckVisibility = uiState.deckVisibility
    )
    val allowRightStickModuleSwitch = activeBaySlot != null
    LaunchedEffect(
        activeBridge,
        effectiveEnabled,
        radarEnabled,
        imeCandidateMode,
        isIntegratedDuoIme,
        allowRightStickModuleSwitch,
        appStrings
    ) {
        activeBridge.enabled = effectiveEnabled
        activeBridge.radarEnabled = radarEnabled
        activeBridge.imeCandidateMode = imeCandidateMode
        activeBridge.horizontalCandidateNav = isIntegratedDuoIme
        activeBridge.allowRightStickModuleSwitch = allowRightStickModuleSwitch
        if (!radarEnabled) {
            activeBridge.activeRadar = null
        }
        activeBridge.onRecordInteraction = uiState.screensaver::recordUserInteraction
        activeBridge.onHardwareCtrlChanged = { held ->
            viewModel.setHardwareCtrlHeld(held)
            duoImeHost?.setHardwareCtrl(held)
        }
        activeBridge.onCandidateAction = { candidateAction ->
            dispatchLeftStickCandidateAction(
                action = candidateAction,
                ctx = LeftStickCandidateDispatchCtx(
                    viewModel = viewModel,
                    uiState = uiState,
                    config = config,
                    strings = latestStrings,
                    isIntegratedDuoIme = isIntegratedDuoIme
                )
            )
        }
        activeBridge.onTriggerScroll = { scrollUp, fastPage ->
            activeBridge.dangerGuard.reset()
            config.keyFeedback.apply(
                resolveGamepadVisualFeedback(
                    action = GamepadTerminalAction.ScrollTerminal(scrollUp, fastPage),
                    isActionVisible = config.keyFeedback::isActionVisible,
                    scrollLabels = scrollLabels
                )
            )
            viewModel.onTrackpadVertical(scrollUp, fastPage)
        }
        if (!effectiveEnabled) {
            activeBridge.reset()
            config.keyFeedback.clearAll()
        }
    }
    DisposableEffect(activeBridge) {
        onDispose {
            activeBridge.reset()
            config.keyFeedback.clearAll()
        }
    }
    BindGamepadMotionFrameLoop(
        activeBridge = activeBridge,
        effectiveEnabled = effectiveEnabled,
        motionEnv = GamepadMotionFrameEnv(
            gamepadState = gamepadState,
            viewModel = viewModel,
            uiState = uiState,
            hudBanner = config.hudBanner,
            fontSizeHudPrefix = appStrings.deck.gamepadFontSizeHudPrefix,
            keyFeedback = config.keyFeedback,
            actions = latestActions,
            metricsProvider = { latestMetrics },
            stringsProvider = { latestStrings }
        )
    )
}

@Composable
private fun BindGamepadMotionFrameLoop(
    activeBridge: GamepadStickScrollBridge,
    effectiveEnabled: Boolean,
    motionEnv: GamepadMotionFrameEnv
) {
    LaunchedEffect(activeBridge, effectiveEnabled, activeBridge.isScrolling) {
        if (!effectiveEnabled || !activeBridge.isScrolling) return@LaunchedEffect
        var prevFrameNanos = -1L
        while (
            activeBridge.enabled &&
            (activeBridge.stickState.hasActiveMotion || activeBridge.rightStickState.hasActiveMotion)
        ) {
            withFrameNanos { nowNanos ->
                val dtSec = if (prevFrameNanos < 0L) {
                    0f
                } else {
                    (nowNanos - prevFrameNanos).coerceAtLeast(0L) / 1_000_000_000f
                }
                prevFrameNanos = nowNanos
                stepGamepadMotionFrame(activeBridge, dtSec, motionEnv)
            }
        }
    }
}

private data class NormalizedDeckHostViewport(
    val density: Density,
    val widthDp: Float,
    val heightDp: Float
)

private fun BoxWithConstraintsScope.resolveNormalizedDeckHostViewport(
    normalize: Boolean,
    baseDensity: Density,
    isLargePanel: Boolean = false
): NormalizedDeckHostViewport {
    val effectiveDensity = if (normalize) {
        resolveDualScreenDeckDensity(
            containerWidthPx = constraints.maxWidth,
            containerHeightPx = constraints.maxHeight,
            baseDensity = baseDensity,
            isLargePanel = isLargePanel
        )
    } else {
        baseDensity
    }
    val safeDensity = effectiveDensity.density.coerceAtLeast(0.5f)
    val widthDp = if (constraints.maxWidth > 0) constraints.maxWidth / safeDensity else maxWidth.value
    val heightDp = if (constraints.maxHeight > 0) constraints.maxHeight / safeDensity else maxHeight.value
    return NormalizedDeckHostViewport(
        density = effectiveDensity,
        widthDp = widthDp,
        heightDp = heightDp
    )
}

@Composable
private fun PrimaryDuoShellHost(
    viewModel: DuoShellViewModel,
    uiState: DuoShellUiState,
    actions: DuoShellActions,
    config: PrimaryHostConfig
) {
    val effectiveBottomDockHeightDp = config.effectiveBottomDockHeightDp
    val dualScreenFlags = config.dualScreenFlags
    val settings = uiState.streams.settings
    val tokens = themeSurfaceTokens(settings.visualTheme)
    val cleanIntensity = AppSettings.sanitizeNeonGlassIntensity(settings.neonGlassIntensity)
    val appStrings = rememberAppStrings(settings.appLanguage)
    val (deckOrbitDimModifier, overlayDimModifier) = rememberDeckDimModifiers(uiState.screensaver)
    val gamepadState = rememberRootGamepadState(
        uiState = uiState,
        enabled = settings.gamepadTerminalShortcutsEnabled,
        bridge = config.gamepadStickBridge,
        onClearHardwareCtrl = {
            viewModel.setHardwareCtrlHeld(false)
            config.duoImeHost?.setHardwareCtrl(false)
        },
        onClearKeyFeedback = config.keyFeedback::clearAll
    )
    BindDuoImeHostUiBridge(
        duoImeHost = config.duoImeHost,
        uiState = uiState,
        dangerGuard = gamepadState.dangerGuard
    )
    val isDualScreenDeckOnly = dualScreenFlags.active &&
        settings.dualScreenRole == DualScreenRole.TERMINAL_ON_SECONDARY
    val isDualScreenTerminalOnly = dualScreenFlags.active &&
        settings.dualScreenRole == DualScreenRole.TERMINAL_ON_PRIMARY
    val rawPrimaryDensity = LocalDensity.current
    val modeQuickSwitch = remember(settings.keyboardMode, actions.layout) {
        KeyboardModeQuickSwitch(
            activeMode = settings.keyboardMode,
            onSelectMode = actions.layout.onSelectKeyboardMode
        )
    }
    val rolloutNotice = rememberIntegratedDuoImeRolloutNotice(uiState = uiState, actions = actions)
    val feedbackQuickSwitch = rememberIntegratedFeedbackQuickSwitch(settings = settings, actions = actions)
    val integratedSwapScreenAction = rememberIntegratedSwapScreenAction(
        dualScreenFlags = dualScreenFlags,
        requiresHostRelocationToDefault = dualScreenFlags.requiresHostRelocationToDefault,
        actions = actions,
        onRelocateToDefaultDisplay = config.onRelocateToDefaultDisplay
    )
    LaunchedEffect(config.duoImeHost, settings.imeQuickInputs) {
        config.duoImeHost?.updateQuickInputs(settings.imeQuickInputs)
    }

    // Core Triptych Fullscreen Layout: Left Deck | Center Terminal (>= 1/3 width, 100% height) | Right Deck
    CompositionLocalProvider(
        LocalAppStrings provides appStrings,
        LocalDeckVisualTheme provides settings.visualTheme,
        LocalNeonGlassIntensity provides cleanIntensity,
        LocalChineseVariant provides settings.chineseVariant,
        LocalEinkKaleidoAccent provides settings.isKaleidoAccentActive(),
        LocalGamepadKeyFeedback provides config.keyFeedback,
        LocalDuoShellDuoImeHost provides config.duoImeHost,
        LocalKeyboardModeQuickSwitch provides modeQuickSwitch,
        LocalIntegratedDuoImeRolloutNotice provides rolloutNotice,
        LocalIntegratedFeedbackQuickSwitch provides feedbackQuickSwitch,
        LocalIntegratedSwapScreenAction provides integratedSwapScreenAction,
        LocalWhiteboardInputOwner provides config.whiteboardHost.inputOwner,
        LocalIntegratedSketchHostChrome provides config.whiteboardHost.integratedSketchChrome,
        LocalIntegratedSketchHostStatus provides uiState.sketch.hostStatus
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(tokens.voidBg)
                .deckRootInteractionModifiers(
                    screensaver = uiState.screensaver,
                    anchors = uiState.anchors,
                    onWakeScreensaver = {
                        uiState.screensaver.dismissScreensaver()
                        viewModel.onForegroundWake()
                    }
                )
        ) {
            val hostViewport = resolveNormalizedDeckHostViewport(
                normalize = isDualScreenDeckOnly,
                baseDensity = LocalDensity.current,
                isLargePanel = false
            )
            CompositionLocalProvider(LocalDensity provides hostViewport.density) {
                PrimaryHostViewportBody(
                    viewModel = viewModel,
                    uiState = uiState,
                    actions = actions,
                    config = config,
                    viewportEnv = PrimaryHostViewportEnv(
                        gamepadState = gamepadState,
                        hostViewport = hostViewport,
                        containerSizePx = IntSize(constraints.maxWidth, constraints.maxHeight),
                        isDualScreenDeckOnly = isDualScreenDeckOnly,
                        isDualScreenTerminalOnly = isDualScreenTerminalOnly,
                        rawPrimaryDensity = rawPrimaryDensity,
                        deckOrbitDimModifier = deckOrbitDimModifier,
                        overlayDimModifier = overlayDimModifier,
                        appStrings = appStrings
                    )
                )
            }
        }
    }
}

private data class PrimaryHostViewportEnv(
    val gamepadState: RootGamepadState,
    val hostViewport: NormalizedDeckHostViewport,
    val containerSizePx: IntSize,
    val isDualScreenDeckOnly: Boolean,
    val isDualScreenTerminalOnly: Boolean,
    val rawPrimaryDensity: Density,
    val deckOrbitDimModifier: Modifier,
    val overlayDimModifier: Modifier,
    val appStrings: AppStrings
)

@Composable
private fun PrimaryHostViewportBody(
    viewModel: DuoShellViewModel,
    uiState: DuoShellUiState,
    actions: DuoShellActions,
    config: PrimaryHostConfig,
    viewportEnv: PrimaryHostViewportEnv
) {
    val settings = uiState.streams.settings
    val dualScreenFlags = config.dualScreenFlags
    val gamepadState = viewportEnv.gamepadState
    val (dualScreenSingleRowDockHeightDp, dualScreenTwoRowDockHeightDp) =
        rememberEffectiveDualScreenDockHeightsDp()
    val metrics = resolveDeckViewportMetrics(
        settings = settings,
        screenWidthDp = viewportEnv.hostViewport.widthDp,
        screenHeightDp = viewportEnv.hostViewport.heightDp,
        containerSizePx = viewportEnv.containerSizePx,
        bottomDockHeightDp = config.effectiveBottomDockHeightDp,
        dualScreenSingleRowDockHeightDp = dualScreenSingleRowDockHeightDp,
        dualScreenTwoRowDockHeightDp = dualScreenTwoRowDockHeightDp
    ).copy(
        dualScreenAvailable = dualScreenFlags.available,
        isDualScreenDeckOnly = viewportEnv.isDualScreenDeckOnly,
        isDualScreenTerminalOnly = viewportEnv.isDualScreenTerminalOnly,
        isDualScreenSecondaryWireless = dualScreenFlags.secondaryWireless,
        isActiveTerminalEink = dualScreenFlags.isActiveTerminalEink
    )
    val effectiveKeyboardMode = resolveEffectiveKeyboardMode(
        requested = settings.keyboardMode,
        isDualScreen = dualScreenFlags.active,
        isPortraitLayout = metrics.isPortraitLayout,
        isSingleScreenOverlay = uiState.deckVisibility.isSingleScreenOverlayActive(dualScreenFlags.active),
        handMode = settings.handMode
    )
    val isIntegratedDuoIme = effectiveKeyboardMode == KeyboardMode.INTEGRATED_DUOIME &&
        config.duoImeHost != null
    val allowSoftIme = effectiveKeyboardMode == KeyboardMode.SYSTEM_IME ||
        uiState.dialogs.usesSystemIme
    BindPrimaryImeAndHardwareKeyboardEffects(
        config = config,
        viewModel = viewModel,
        uiState = uiState,
        metrics = metrics,
        actions = actions,
        dangerGuard = gamepadState.dangerGuard,
        effectiveKeyboardMode = effectiveKeyboardMode,
        isIntegratedDuoIme = isIntegratedDuoIme
    )
    LaunchedEffect(allowSoftIme) {
        config.onAllowSystemImeChanged(allowSoftIme)
    }

    BindPrimaryScenarioEffects(
        viewModel = viewModel,
        uiState = uiState,
        metrics = metrics,
        actions = actions
    )
    BindGamepadStickScrollEffect(
        host = GamepadStickEffectHost(
            config = config,
            enabled = settings.gamepadTerminalShortcutsEnabled,
            gamepadState = gamepadState,
            metrics = metrics,
            actions = actions
        ),
        viewModel = viewModel,
        uiState = uiState
    )

    val dispatchEnv = GamepadDispatchEnv(
        viewModel = viewModel,
        uiState = uiState,
        actions = actions,
        dangerGuard = gamepadState.dangerGuard,
        hudBanner = config.hudBanner,
        keyFeedback = config.keyFeedback,
        strings = viewportEnv.appStrings,
        scrollLabels = buildGamepadScrollPillLabels(viewportEnv.appStrings),
        duoImeHost = config.duoImeHost,
        isIntegratedDuoIme = isIntegratedDuoIme
    )
    val preImeGamepadHandler: (KeyEvent) -> Boolean = { nativeEvent ->
        handlePreImeGamepadKeyEvent(
            native = nativeEvent,
            enabled = settings.gamepadTerminalShortcutsEnabled,
            gamepadState = gamepadState,
            dispatchEnv = dispatchEnv,
            stickScrollBridge = config.gamepadStickBridge
        )
    }

    Box(
        modifier = Modifier.primaryHostGamepadModifier(
            enabled = settings.gamepadTerminalShortcutsEnabled,
            gamepadState = gamepadState,
            dispatchEnv = dispatchEnv,
            stickScrollBridge = config.gamepadStickBridge
        )
    ) {
        PrimaryDuoShellOverlays(
            viewModel = viewModel,
            uiState = uiState,
            metrics = metrics,
            actions = actions,
            config = config,
            isDualScreenDeckOnly = viewportEnv.isDualScreenDeckOnly,
            isDualScreenTerminalOnly = viewportEnv.isDualScreenTerminalOnly,
            dualScreenFlags = dualScreenFlags,
            rawPrimaryDensity = viewportEnv.rawPrimaryDensity,
            deckOrbitDimModifier = viewportEnv.deckOrbitDimModifier,
            overlayDimModifier = viewportEnv.overlayDimModifier,
            effectiveKeyboardMode = effectiveKeyboardMode,
            onGamepadPreImeKey = preImeGamepadHandler
        )
    }
}

@Suppress("LongParameterList")
@Composable
private fun BindPrimaryImeAndHardwareKeyboardEffects(
    config: PrimaryHostConfig,
    viewModel: DuoShellViewModel,
    uiState: DuoShellUiState,
    metrics: DeckViewportMetrics,
    actions: DuoShellActions,
    dangerGuard: GamepadDangerActionGuard,
    effectiveKeyboardMode: KeyboardMode,
    isIntegratedDuoIme: Boolean
) {
    val dualScreenActive = config.dualScreenFlags.active
    val isSingleScreenOverlay = uiState.deckVisibility.isSingleScreenOverlayActive(dualScreenActive)
    val deckVisible = uiState.deckVisibility.isDeckVisible(dualScreenActive)
    val integratedPanelVisible = isIntegratedDuoIme && deckVisible && !uiState.dialogs.hasOpenModal
    val activeDuoImePostureKey = DuoImePostureKeys.resolve(
        isOverlay = isSingleScreenOverlay,
        isPortrait = metrics.isPortraitLayout,
        isDualScreen = dualScreenActive,
        isHardwareKeyboard = isPhysicalQwertyKeyboardActive(LocalConfiguration.current)
    )
    val integratedKeyboardMounted = isIntegratedKeyboardSurfaceMounted(
        IntegratedKeyboardMountContext(
            isIntegratedDuoIme = isIntegratedDuoIme,
            deckVisible = deckVisible,
            dualScreenActive = dualScreenActive,
            isSingleScreenOverlay = isSingleScreenOverlay,
            isPortraitLayout = metrics.isPortraitLayout,
            dualScreenBoardActive = uiState.deckVisibility.dualScreenBoardActive,
            portraitBoardActive = uiState.deckVisibility.portraitBoardActive
        )
    )
    BindIntegratedDuoImeEffects(
        duoImeHost = config.duoImeHost,
        integratedPanelVisible = integratedPanelVisible,
        isIntegratedDuoIme = isIntegratedDuoIme,
        activePostureKey = activeDuoImePostureKey,
        activeSession = uiState.streams.activeSession
    )
    BindHardwareKeyboardBridgeEffect(
        binding = HardwareKeyboardBridgeBinding(
            bridge = config.hardwareKeyboardBridge,
            duoImeHost = config.duoImeHost,
            viewModel = viewModel,
            uiState = uiState,
            actions = actions,
            dangerGuard = dangerGuard,
            effectiveKeyboardMode = effectiveKeyboardMode,
            integratedSurfaceMounted = integratedKeyboardMounted && !uiState.dialogs.hasOpenModal
        )
    )
}

@Composable
private fun BindIntegratedDuoImeEffects(
    duoImeHost: DuoShellDuoImeHost?,
    integratedPanelVisible: Boolean,
    isIntegratedDuoIme: Boolean,
    activePostureKey: String,
    activeSession: dev.duoshell.app.ssh.ShellSession?
) {
    LaunchedEffect(duoImeHost, integratedPanelVisible) {
        duoImeHost?.setIntegratedPanelActive(integratedPanelVisible)
    }
    LaunchedEffect(duoImeHost, activePostureKey, isIntegratedDuoIme) {
        if (isIntegratedDuoIme) {
            duoImeHost?.setActivePosture(activePostureKey)
        }
    }
    val activeEmulator = activeSession?.emulator
    LaunchedEffect(duoImeHost, activeSession, activeEmulator, isIntegratedDuoIme) {
        val host = duoImeHost ?: return@LaunchedEffect
        if (!isIntegratedDuoIme) return@LaunchedEffect
        host.onActiveTerminalSessionChanged(
            emulator = activeEmulator,
            forceHiddenPrompt = activeSession?.isHiddenPromptActive == true
        )
        if (activeSession != null && activeEmulator != null) {
            combine(activeEmulator.renderVersion, activeSession.hiddenPromptActive) { _, hidden ->
                hidden
            }.collect { hidden ->
                host.onActiveEmulatorRendered(activeEmulator, forceHiddenPrompt = hidden)
            }
        }
    }
}

private data class HardwareKeyboardBridgeBinding(
    val bridge: HardwareKeyboardHostBridge?,
    val duoImeHost: DuoShellDuoImeHost?,
    val viewModel: DuoShellViewModel,
    val uiState: DuoShellUiState,
    val actions: DuoShellActions,
    val dangerGuard: GamepadDangerActionGuard,
    val effectiveKeyboardMode: KeyboardMode,
    val integratedSurfaceMounted: Boolean
)

@Composable
private fun BindHardwareKeyboardBridgeEffect(binding: HardwareKeyboardBridgeBinding) {
    val bridge = binding.bridge ?: return
    val latestBinding by rememberUpdatedState(binding)
    val router = remember(bridge) {
        IntegratedHardwareKeyboardRouter(
            duoTargetProvider = { latestBinding.duoImeHost?.hardwareTarget },
            terminalCallbacks = object : ExternalKeyboardTerminalCallbacks {
                override fun activeEmulator() = latestBinding.uiState.streams.activeSession?.emulator

                override fun sendActiveSessionBytes(bytes: ByteArray) {
                    val session = latestBinding.uiState.streams.activeSession ?: return
                    latestBinding.actions.keyInput.onTerminalDirectInput(session, bytes)
                }

                override fun onWakeScreensaver() {
                    latestBinding.uiState.screensaver.dismissScreensaver()
                    latestBinding.viewModel.onForegroundWake()
                }

                override fun onUserInteraction() {
                    latestBinding.uiState.screensaver.recordUserInteraction()
                    latestBinding.dangerGuard.reset()
                }

                override fun onKeyboardTyping(isPlainEscape: Boolean) {
                    val pointer = latestBinding.uiState.terminalPointer
                    if (isPlainEscape && pointer.dragLockActive) {
                        pointer.cancelActiveDrag()
                    } else {
                        pointer.onKeyboardTyping()
                    }
                }

                override fun hasClassicPreEdit(): Boolean = latestBinding.uiState.streams.imeSnapshot.hasPreEdit

                override fun onClearClassicPreEdit() {
                    latestBinding.actions.candidate.onClearPreEdit()
                }
            }
        )
    }

    var wasMounted by remember(router) { mutableStateOf(binding.integratedSurfaceMounted) }
    LaunchedEffect(router, binding.integratedSurfaceMounted) {
        if (wasMounted && !binding.integratedSurfaceMounted) {
            router.onIntegratedSurfaceDeactivated()
        }
        wasMounted = binding.integratedSurfaceMounted
    }

    val activeSessionId = binding.uiState.streams.activeSession?.id
    var lastSessionId by remember(router) { mutableStateOf(activeSessionId) }
    LaunchedEffect(router, activeSessionId) {
        if (lastSessionId != activeSessionId) {
            lastSessionId = activeSessionId
            router.onSessionChanged()
        }
    }

    DisposableEffect(bridge, router) {
        bridge.bind(router) {
            val current = latestBinding
            val blockedByModal = current.uiState.dialogs.hasOpenModal ||
                current.uiState.streams.bookReaderDocument != null ||
                current.uiState.streams.remoteFileDownload != null
            ExternalKeyboardHostEnv(
                screensaverActive = current.uiState.screensaver.isScreensaverActive,
                blockedByModal = blockedByModal,
                effectiveKeyboardMode = current.effectiveKeyboardMode,
                integratedSurfaceMounted = current.integratedSurfaceMounted
            )
        }
        onDispose {
            bridge.unbind(router)
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun BoxScope.PrimaryDuoShellOverlays(
    viewModel: DuoShellViewModel,
    uiState: DuoShellUiState,
    metrics: DeckViewportMetrics,
    actions: DuoShellActions,
    config: PrimaryHostConfig,
    isDualScreenDeckOnly: Boolean,
    isDualScreenTerminalOnly: Boolean,
    dualScreenFlags: PrimaryDualScreenFlags,
    rawPrimaryDensity: Density,
    deckOrbitDimModifier: Modifier,
    overlayDimModifier: Modifier,
    effectiveKeyboardMode: KeyboardMode = KeyboardMode.INTEGRATED_DUOIME,
    onGamepadPreImeKey: (KeyEvent) -> Boolean = { false }
) {
    val settings = uiState.streams.settings
    DuoShellPaneHost(
        uiState = uiState,
        metrics = metrics,
        actions = actions,
        deckOrbitDimModifier = deckOrbitDimModifier,
        effectiveKeyboardMode = effectiveKeyboardMode,
        onGamepadPreImeKey = onGamepadPreImeKey
    )

    DuoShellDialogsAndOverlays(
        viewModel = viewModel,
        uiState = uiState,
        metrics = metrics,
        actions = actions,
        overlayDimModifier = overlayDimModifier,
        bookReaderSpanBinding = BookReaderSpanHostBinding(
            dualScreenActive = dualScreenFlags.active,
            isS5ProSecondary = dualScreenFlags.isS5ProSecondary,
            spanState = config.bookReaderSpanState,
            rawPrimaryDensity = rawPrimaryDensity
        ),
        remoteDownloadHost = config.remoteDownloadHost
    )

    if (!isDualScreenTerminalOnly || !dualScreenFlags.secondaryPresentationEnabled) {
        GamepadCompactPillOverlay(
            payload = config.keyFeedback.activePill,
            modifier = Modifier.matchParentSize()
        )
    }

    if (!isDualScreenDeckOnly &&
        settings.gamepadTerminalShortcutsEnabled &&
        settings.gamepadStickRadarEnabled
    ) {
        GamepadStickRadarOverlay(
            snapshot = config.gamepadStickBridge?.activeRadar,
            modifier = Modifier.matchParentSize()
        )
    }

    GamepadHudOverlay(
        payload = config.hudBanner.payload,
        showBackdropScrim = !isDualScreenDeckOnly,
        modifier = Modifier.matchParentSize()
    )
}

@Composable
private fun BindPrimaryScenarioEffects(
    viewModel: DuoShellViewModel,
    uiState: DuoShellUiState,
    metrics: DeckViewportMetrics,
    actions: DuoShellActions
) {
    val settings = uiState.streams.settings
    val activeScenario = dev.duoshell.app.settings.resolveActiveInputScenario(
        isDualScreenDeck = metrics.isDualScreenDeckOnly || metrics.isDualScreenTerminalOnly,
        isPortraitLayout = metrics.isPortraitLayout,
        handMode = settings.handMode
    )
    LaunchedEffect(activeScenario) {
        viewModel.updateActiveInputScenario(activeScenario)
    }
    LaunchedEffect(
        metrics.isDualScreenDeckOnly,
        metrics.isPortraitLayout,
        settings.handMode,
        settings.dualScreenBayExpanded,
        settings.portraitBayExpanded,
        uiState.deckVisibility.dualScreenBoardActive,
        uiState.deckVisibility.portraitBoardActive
    ) {
        actions.candidate.onCollapseExpanded()
    }
}

@Composable
private fun BindDuoShellLifecycleEffects(viewModel: DuoShellViewModel, uiState: DuoShellUiState) {
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(uiState.dialogs) {
        SshSessionManager.openHostManagerRequests.collect {
            uiState.dialogs.openHostDialog()
        }
    }
    LaunchedEffect(viewModel, uiState.voice) {
        viewModel.stopVoiceRequests.collect {
            uiState.voice.stopListening()
        }
    }
    DisposableEffect(lifecycleOwner, uiState.voice) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                uiState.voice.stopListening()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
}

private fun Modifier.deckRootInteractionModifiers(
    screensaver: OledScreensaverState,
    anchors: DeckOverlayAnchorState,
    onWakeScreensaver: () -> Unit
): Modifier = this
    .pointerInput(screensaver) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val hasInteraction = event.type == PointerEventType.Scroll ||
                    event.changes.any { it.pressed || it.changedToDownIgnoreConsumed() }
                if (hasInteraction && !screensaver.isScreensaverActive) {
                    screensaver.recordUserInteraction()
                }
            }
        }
    }
    .onPreviewKeyEvent { keyEvent ->
        if (screensaver.isScreensaverActive) {
            if (keyEvent.type == KeyEventType.KeyDown) {
                onWakeScreensaver()
            }
            true
        } else {
            screensaver.recordUserInteraction()
            false
        }
    }
    .onGloballyPositioned { coords ->
        anchors.updateRootPosition(coords.positionInRoot(), coords.size.width)
    }

private fun Modifier.gamepadTerminalKeyHandler(
    enabled: Boolean,
    blockedByModalOrScreensaver: Boolean,
    modifierState: GamepadModifierState,
    stickScrollBridge: GamepadStickScrollBridge?,
    onAction: (GamepadTerminalAction) -> Unit
): Modifier = onPreviewKeyEvent { keyEvent ->
    if (!enabled || blockedByModalOrScreensaver) return@onPreviewKeyEvent false
    val isKeyDown = keyEvent.type == KeyEventType.KeyDown
    val isKeyUp = keyEvent.type == KeyEventType.KeyUp
    if (!isKeyDown && !isKeyUp) return@onPreviewKeyEvent false
    val native = keyEvent.nativeKeyEvent
    if (!isGamepadInputSource(native.source)) return@onPreviewKeyEvent false
    val action = mapGamepadKeyEvent(
        keyCode = native.keyCode,
        isKeyDown = isKeyDown,
        repeatCount = native.repeatCount,
        modifierState = modifierState
    ) ?: return@onPreviewKeyEvent false
    stickScrollBridge?.l1Held = modifierState.l1Held
    if (action != GamepadTerminalAction.ConsumedNoOp) {
        onAction(action)
    }
    true
}

private data class GamepadDispatchEnv(
    val viewModel: DuoShellViewModel,
    val uiState: DuoShellUiState,
    val actions: DuoShellActions,
    val dangerGuard: GamepadDangerActionGuard,
    val hudBanner: GamepadHudBannerState,
    val keyFeedback: GamepadKeyFeedbackState,
    val strings: AppStrings,
    val scrollLabels: GamepadScrollPillLabels,
    val duoImeHost: DuoShellDuoImeHost? = null,
    val isIntegratedDuoIme: Boolean = false
)

private fun handlePreImeGamepadKeyEvent(
    native: KeyEvent,
    enabled: Boolean,
    gamepadState: RootGamepadState,
    dispatchEnv: GamepadDispatchEnv,
    stickScrollBridge: GamepadStickScrollBridge?
): Boolean {
    if (!enabled || isUiBlockedByModalOrScreensaver(dispatchEnv.uiState)) return false
    val isKeyDown = native.action == KeyEvent.ACTION_DOWN
    val isKeyUp = native.action == KeyEvent.ACTION_UP
    if (!isKeyDown && !isKeyUp) return false
    if (!isGamepadInputSource(native.source)) return false
    val action = mapGamepadKeyEvent(
        keyCode = native.keyCode,
        isKeyDown = isKeyDown,
        repeatCount = native.repeatCount,
        modifierState = gamepadState.modifierState
    ) ?: return false
    stickScrollBridge?.l1Held = gamepadState.modifierState.l1Held
    if (action != GamepadTerminalAction.ConsumedNoOp) {
        dispatchGamepadTerminalAction(action = action, env = dispatchEnv)
    }
    return true
}

@Composable
private fun BindDuoImeHostUiBridge(
    duoImeHost: DuoShellDuoImeHost?,
    uiState: DuoShellUiState,
    dangerGuard: GamepadDangerActionGuard
) {
    val host = duoImeHost ?: return
    val latestSettings by rememberUpdatedState(uiState.streams.settings)
    DisposableEffect(host, uiState, dangerGuard) {
        host.attachUiBridge(
            DuoShellDuoImeUiBridge(
                onFeedbackKey = { key, isRepeat ->
                    dangerGuard.reset()
                    val s = latestSettings
                    val spec = feedbackKeyToDuoShellSpec(key)
                    if (key.zone == FeedbackZone.CANDIDATE) {
                        uiState.feedbackController.onFlickOrSelect(
                            hapticEnabled = s.hapticEnabled,
                            hapticStrength = s.hapticStrength,
                            soundEnabled = s.soundEnabled,
                            soundVolume = s.soundVolume,
                            soundStyle = s.soundStyle,
                            spec = spec,
                            bandConfig = s.resolveBandInstrumentConfig()
                        )
                    } else if (isRepeat) {
                        uiState.feedbackController.onKeyRepeat(
                            spec = spec,
                            hapticEnabled = s.hapticEnabled,
                            hapticStrength = s.hapticStrength,
                            soundEnabled = s.soundEnabled,
                            soundVolume = s.soundVolume,
                            soundStyle = s.soundStyle,
                            bandConfig = s.resolveBandInstrumentConfig()
                        )
                    } else {
                        uiState.feedbackController.onKeyPress(
                            spec = spec,
                            hapticEnabled = s.hapticEnabled,
                            hapticStrength = s.hapticStrength,
                            soundEnabled = s.soundEnabled,
                            soundVolume = s.soundVolume,
                            soundStyle = s.soundStyle,
                            bandConfig = s.resolveBandInstrumentConfig()
                        )
                    }
                    uiState.aurora.strike()
                    if (shouldRecordDuoImeTheaterStrike(key, isRepeat)) {
                        uiState.theaterSignals.recordKeySpec(spec)
                    }
                },
                onFlickArmed = { key ->
                    val s = latestSettings
                    uiState.feedbackController.onFlickOrSelect(
                        hapticEnabled = s.hapticEnabled,
                        hapticStrength = s.hapticStrength,
                        soundEnabled = s.soundEnabled,
                        soundVolume = s.soundVolume,
                        soundStyle = s.soundStyle,
                        spec = feedbackKeyToDuoShellSpec(key),
                        bandConfig = s.resolveBandInstrumentConfig()
                    )
                },
                onUserInteraction = uiState.screensaver::recordUserInteraction,
                onOpenSettings = uiState.dialogs::openSettingsDialog
            )
        )
        onDispose {
            host.attachUiBridge(null)
        }
    }
}

private fun Modifier.primaryHostGamepadModifier(
    enabled: Boolean,
    gamepadState: RootGamepadState,
    dispatchEnv: GamepadDispatchEnv,
    stickScrollBridge: GamepadStickScrollBridge?
): Modifier = this
    .fillMaxSize()
    .gamepadTerminalKeyHandler(
        enabled = enabled,
        blockedByModalOrScreensaver = isUiBlockedByModalOrScreensaver(dispatchEnv.uiState),
        modifierState = gamepadState.modifierState,
        stickScrollBridge = stickScrollBridge,
        onAction = { action -> dispatchGamepadTerminalAction(action = action, env = dispatchEnv) }
    )
    .onFocusChanged { focusState ->
        gamepadState.hasFocusInSubtree = focusState.hasFocus
    }
    .focusRequester(gamepadState.focusRequester)
    .focusable(enabled = enabled)

private fun checkGamepadDangerGuard(action: GamepadTerminalAction, env: GamepadDispatchEnv): Boolean {
    val guardedAction = resolveGuardedGamepadAction(action)
    if (guardedAction == null) {
        env.dangerGuard.reset()
        return true
    }
    return when (env.dangerGuard.evaluate(guardedAction, SystemClock.uptimeMillis())) {
        is GuardedGamepadDecision.Armed -> {
            val (hint, badge) = when (guardedAction) {
                GuardedGamepadAction.ESCAPE -> env.strings.deck.gamepadArmEscHint to "ESC"
                GuardedGamepadAction.CTRL_C -> env.strings.deck.gamepadArmCtrlCHint to "Ctrl+C"
                GuardedGamepadAction.CTRL_D -> env.strings.deck.gamepadArmCtrlDHint to "Ctrl+D"
            }
            env.hudBanner.show(
                text = hint,
                badge = badge,
                kind = GamepadHudKind.DANGER_ARM
            )
            false
        }
        GuardedGamepadDecision.Allow -> {
            env.hudBanner.clear()
            true
        }
    }
}

private fun dispatchGamepadTerminalAction(action: GamepadTerminalAction, env: GamepadDispatchEnv) {
    env.uiState.screensaver.recordUserInteraction()
    if (action is GamepadTerminalAction.SetHardwareCtrl) {
        env.viewModel.setHardwareCtrlHeld(action.held)
        env.duoImeHost?.setHardwareCtrl(action.held)
        env.keyFeedback.apply(
            resolveGamepadVisualFeedback(
                action = action,
                isActionVisible = env.keyFeedback::isActionVisible,
                scrollLabels = env.scrollLabels
            )
        )
        return
    }
    if (env.isIntegratedDuoIme && env.duoImeHost != null) {
        DuoImeGamepadBridge.dispatchAction(
            action = action,
            selectionActiveHint = env.duoImeHost.isSelectionActive.value,
            dispatchNav = env.duoImeHost::dispatchNav,
            onSelectionActiveFeedback = {
                env.dangerGuard.reset()
                env.keyFeedback.apply(
                    resolveGamepadVisualFeedback(
                        action = action,
                        isActionVisible = env.keyFeedback::isActionVisible,
                        scrollLabels = env.scrollLabels
                    )
                )
            },
            onTerminalPassThrough = {
                executeGamepadTerminalPassThrough(action = action, env = env)
            }
        )
        return
    }
    if (env.viewModel.handleGamepadImeAction(action)) {
        env.keyFeedback.apply(
            resolveGamepadVisualFeedback(
                action = action,
                isActionVisible = env.keyFeedback::isActionVisible,
                scrollLabels = env.scrollLabels
            )
        )
        return
    }
    executeGamepadTerminalPassThrough(action = action, env = env)
}

private fun executeGamepadTerminalPassThrough(action: GamepadTerminalAction, env: GamepadDispatchEnv) {
    if (!checkGamepadDangerGuard(action, env)) return
    if (shouldGamepadActionSwitchImeToEnglish(action)) {
        if (env.isIntegratedDuoIme) {
            env.duoImeHost?.setLanguage(Language.ENGLISH)
            if (shouldGamepadActionClearPasswordPromptTaint(action)) {
                env.duoImeHost?.clearPasswordPromptProtection()
            }
        }
        env.viewModel.switchImeToEnglishFromGamepad(
            clearPasswordPrompt = shouldGamepadActionClearPasswordPromptTaint(action)
        )
    }
    env.keyFeedback.apply(
        resolveGamepadVisualFeedback(
            action = action,
            isActionVisible = env.keyFeedback::isActionVisible,
            scrollLabels = env.scrollLabels
        )
    )
    when (action) {
        is GamepadTerminalAction.SendSpecialKey -> env.uiState.streams.activeSession?.let { session ->
            updatePointerOnGamepadAction(action, env.uiState.terminalPointer)
            dispatchGamepadSessionBytes(session, env, session.emulator.encodeSpecialKey(action.key))
        }
        is GamepadTerminalAction.SendSequence -> env.uiState.streams.activeSession?.let { session ->
            env.uiState.terminalPointer.onKeyboardTyping()
            dispatchGamepadSessionBytes(session, env, action.sequence.toByteArray(Charsets.UTF_8))
        }
        is GamepadTerminalAction.ScrollTerminal ->
            env.viewModel.onTrackpadVertical(action.scrollUp, action.fastPage)
        is GamepadTerminalAction.SetHardwareCtrl -> Unit
        GamepadTerminalAction.ToggleQuickMenu -> env.uiState.dialogs.openQuickMenu()
        GamepadTerminalAction.TriggerSecondaryContextAction -> env.actions.layout.onToggleDeckVisibility()
        GamepadTerminalAction.ConsumedNoOp -> Unit
    }
}

private fun dispatchGamepadSessionBytes(
    session: dev.duoshell.app.ssh.ShellSession,
    env: GamepadDispatchEnv,
    bytes: ByteArray
) {
    if (env.isIntegratedDuoIme) {
        env.duoImeHost?.onExternalTerminalBytes(session.emulator, bytes)
    }
    env.actions.keyInput.onTerminalDirectInput(session, bytes)
}

private fun updatePointerOnGamepadAction(
    action: GamepadTerminalAction.SendSpecialKey,
    pointer: dev.duoshell.terminal.TerminalPointerController
) {
    if (action.key == dev.duoshell.terminal.SpecialKey.ESCAPE && pointer.dragLockActive) {
        pointer.cancelActiveDrag()
    } else {
        pointer.onKeyboardTyping()
    }
}

@Composable
private fun rememberDeckDimModifiers(screensaver: OledScreensaverState): Pair<Modifier, Modifier> =
    remember(screensaver) {
        val deckOrbitDimModifier = Modifier.graphicsLayer {
            val (orbitX, orbitY) = screensaver.orbitOffsetPx
            translationX = orbitX
            translationY = orbitY
            alpha = screensaver.deckAlpha
        }
        val overlayDimModifier = Modifier.graphicsLayer {
            alpha = screensaver.deckAlpha
        }
        deckOrbitDimModifier to overlayDimModifier
    }

private data class SecondaryPresentationConfig(
    val displayState: SecondaryDisplayState,
    val presentationEnabled: Boolean,
    val effectiveBottomDockHeightDp: Float,
    val appStrings: AppStrings,
    val hudBanner: GamepadHudBannerState,
    val keyFeedback: GamepadKeyFeedbackState,
    val gamepadStickBridge: GamepadStickScrollBridge?,
    val duoImeHost: DuoShellDuoImeHost? = null,
    val whiteboardHost: UnifiedWhiteboardHostState = UnifiedWhiteboardHostState(),
    val bookReaderSpanActive: Boolean = false,
    val bookReaderSpanState: BookReaderSpanSessionState? = null,
    val onMarkInteraction: () -> Unit = {},
    val onWakeScreensaver: () -> Unit
)

private fun Modifier.secondaryDisplayInteractionObserver(screensaver: OledScreensaverState): Modifier =
    pointerInput(screensaver) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val hasInteraction = event.type == PointerEventType.Scroll ||
                    event.changes.any { it.pressed || it.changedToDownIgnoreConsumed() }
                if (hasInteraction && !screensaver.isScreensaverActive) {
                    screensaver.recordUserInteraction()
                }
            }
        }
    }

/**
 * Renders the secondary-display [Presentation] tree. Interactive modals (Settings, Host Manager,
 * Quick Menu, Whiteboard, Book Reader) remain hosted on the primary Activity window because Android
 * [Presentation] windows are configured with `FLAG_NOT_FOCUSABLE`, while deck-scoped overlays
 * ([FingerCloudCandidateOverlay] and [SecondaryOledScreensaverBlackout]) follow this secondary tree.
 */
@Composable
private fun SecondaryDisplayPresentationHost(
    uiState: DuoShellUiState,
    actions: DuoShellActions,
    config: SecondaryPresentationConfig
) {
    val settings = uiState.streams.settings
    val descriptor = config.displayState.descriptor?.takeIf { config.displayState.display != null }
    val dualScreenActive = resolveDualScreenActive(settings, descriptor)
    val isHybridEinkSecondary = descriptor != null && isKnownHybridEinkSecondaryDisplay(descriptor)
    val secondaryVisualTheme = resolveSecondaryDisplayVisualTheme(settings, isHybridEinkSecondary)
    val secondaryPaletteSpec = TerminalPaletteRegistry.specFor(
        resolveSecondaryTerminalPaletteId(settings, isHybridEinkSecondary)
    )
    val secondaryTokens = themeSurfaceTokens(secondaryVisualTheme)
    val cleanIntensity = AppSettings.sanitizeNeonGlassIntensity(settings.neonGlassIntensity)
    val secondaryMotionSuppressed = secondaryVisualTheme.isEink ||
        uiState.screensaver.isDeckDimmed ||
        uiState.screensaver.isScreensaverActive
    val (orbitDimModifier, overlayDimModifier) = rememberDeckDimModifiers(uiState.screensaver)
    val secondaryOrbitDimModifier = if (secondaryVisualTheme.isEink) Modifier else orbitDimModifier
    val secondaryOverlayDimModifier = if (secondaryVisualTheme.isEink) Modifier else overlayDimModifier
    val secondaryScreensaverActive = resolveSecondaryScreensaverActive(
        secondaryVisualTheme = secondaryVisualTheme,
        isScreensaverActive = uiState.screensaver.isScreensaverActive
    )

    DualScreenPresentationEffect(
        enabled = config.presentationEnabled,
        targetDisplay = config.displayState.display,
        contentRotationDegrees = resolveSecondaryDisplayRotationDegrees(descriptor, settings.dualScreenRole),
        backgroundColorArgb = secondaryTokens.voidBg.toArgb()
    ) {
        DuoShellTheme(
            visualTheme = secondaryVisualTheme,
            neonGlassIntensity = cleanIntensity
        ) {
            val secondaryModeSwitch = remember(settings.keyboardMode, actions.layout) {
                KeyboardModeQuickSwitch(
                    activeMode = settings.keyboardMode,
                    onSelectMode = actions.layout.onSelectKeyboardMode
                )
            }
            val secondaryRolloutNotice = rememberIntegratedDuoImeRolloutNotice(
                uiState = uiState,
                actions = actions
            )
            val secondaryFeedbackQuickSwitch = rememberIntegratedFeedbackQuickSwitch(
                settings = settings,
                actions = actions
            )
            CompositionLocalProvider(
                LocalAppStrings provides config.appStrings,
                LocalDeckVisualTheme provides secondaryVisualTheme,
                LocalNeonGlassIntensity provides cleanIntensity,
                LocalChineseVariant provides settings.chineseVariant,
                LocalEinkKaleidoAccent provides (
                    secondaryVisualTheme.isEink && settings.einkColorAccentEnabled
                    ),
                LocalKeyMotionSuppressed provides secondaryMotionSuppressed,
                LocalGamepadKeyFeedback provides config.keyFeedback,
                LocalDuoShellDuoImeHost provides config.duoImeHost,
                LocalKeyboardModeQuickSwitch provides secondaryModeSwitch,
                LocalIntegratedDuoImeRolloutNotice provides secondaryRolloutNotice,
                LocalIntegratedFeedbackQuickSwitch provides secondaryFeedbackQuickSwitch,
                LocalIntegratedSwapScreenAction provides actions.layout.onSwapDualScreenRole,
                LocalWhiteboardInputOwner provides config.whiteboardHost.inputOwner,
                LocalIntegratedSketchHostChrome provides config.whiteboardHost.integratedSketchChrome,
                LocalIntegratedSketchHostStatus provides uiState.sketch.hostStatus
            ) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(secondaryTokens.voidBg)
                        .secondaryDisplayInteractionObserver(uiState.screensaver)
                ) {
                    val isS5ProSecondary = descriptor != null && isS5ProSecondaryDisplay(descriptor)
                    val activeBookDoc = uiState.streams.bookReaderDocument
                    if (config.bookReaderSpanActive &&
                        activeBookDoc != null &&
                        config.bookReaderSpanState != null
                    ) {
                        SecondaryBookReaderSpanContent(
                            uiState = uiState,
                            actions = actions,
                            config = config,
                            secondaryVisualTheme = secondaryVisualTheme,
                            env = SecondaryBookSpanEnv(
                                activeBookDoc = activeBookDoc,
                                isHybridEinkSecondary = isHybridEinkSecondary,
                                isS5ProSecondary = isS5ProSecondary,
                                spanState = config.bookReaderSpanState,
                                secondaryScreensaverActive = secondaryScreensaverActive
                            )
                        )
                    } else {
                        SecondaryStandardDeckOrTerminalHost(
                            uiState = uiState,
                            actions = actions,
                            config = config,
                            env = SecondaryStandardHostEnv(
                                isS5ProSecondary = isS5ProSecondary,
                                dualScreenActive = dualScreenActive,
                                secondaryPaletteSpec = secondaryPaletteSpec,
                                secondaryOrbitDimModifier = secondaryOrbitDimModifier,
                                secondaryOverlayDimModifier = secondaryOverlayDimModifier,
                                secondaryScreensaverActive = secondaryScreensaverActive
                            )
                        )
                    }
                }
            }
        }
    }
}

private class SecondaryBookSpanEnv(
    val activeBookDoc: dev.duoshell.app.ui.components.BookDocument,
    val isHybridEinkSecondary: Boolean,
    val isS5ProSecondary: Boolean,
    val spanState: BookReaderSpanSessionState,
    val secondaryScreensaverActive: Boolean
)

@Composable
private fun SecondaryBookReaderSpanContent(
    uiState: DuoShellUiState,
    actions: DuoShellActions,
    config: SecondaryPresentationConfig,
    secondaryVisualTheme: dev.duoshell.app.settings.DeckVisualTheme,
    env: SecondaryBookSpanEnv
) {
    val settings = uiState.streams.settings
    val spanVisualTheme = if (env.isHybridEinkSecondary) secondaryVisualTheme else settings.visualTheme
    val spanKaleido = if (env.isHybridEinkSecondary) {
        secondaryVisualTheme.isEink && settings.einkColorAccentEnabled
    } else {
        settings.isKaleidoAccentActive()
    }
    BookReaderSpanSecondaryHost(
        spec = BookSpanSecondarySpec(
            document = env.activeBookDoc,
            visualTheme = spanVisualTheme,
            kaleidoAccent = spanKaleido,
            fontSizeSp = uiState.streams.bookReaderFontSizeSp,
            hideProcess = uiState.streams.bookReaderHideProcess,
            isRefreshing = uiState.streams.bookReaderRefreshing,
            openGeneration = uiState.streams.bookReaderOpenGeneration,
            dualScreenRole = settings.dualScreenRole,
            isS5ProSecondary = env.isS5ProSecondary,
            spanState = env.spanState,
            callbacks = EinkBookReaderModalCallbacks(
                onChangeFontSize = actions.bookReader.onChangeFontSize,
                onToggleHideProcess = actions.bookReader.onToggleHideProcess,
                onToggleKaleidoAccent = actions.bookReader.onToggleKaleidoAccent,
                onToggleDualScreenSpan = actions.bookReader.onToggleDualScreenSpan,
                onCopyText = actions.bookReader.onCopyText,
                onMarkInteraction = config.onMarkInteraction,
                onDismiss = actions.bookReader.onDismissBookReader,
                onRefresh = actions.bookReader.onRefreshBookReader
            )
        )
    )
    SecondaryOledScreensaverBlackout(
        active = env.secondaryScreensaverActive,
        onWake = config.onWakeScreensaver
    )
}

private class SecondaryStandardHostEnv(
    val isS5ProSecondary: Boolean,
    val dualScreenActive: Boolean,
    val secondaryPaletteSpec: dev.duoshell.terminal.TerminalPaletteSpec,
    val secondaryOrbitDimModifier: Modifier,
    val secondaryOverlayDimModifier: Modifier,
    val secondaryScreensaverActive: Boolean
)

@Composable
private fun BoxWithConstraintsScope.SecondaryStandardDeckOrTerminalHost(
    uiState: DuoShellUiState,
    actions: DuoShellActions,
    config: SecondaryPresentationConfig,
    env: SecondaryStandardHostEnv
) {
    val settings = uiState.streams.settings
    val isSecondaryDeckOnly = settings.dualScreenRole == DualScreenRole.TERMINAL_ON_PRIMARY
    val hostViewport = resolveNormalizedDeckHostViewport(
        normalize = isSecondaryDeckOnly,
        baseDensity = LocalDensity.current,
        isLargePanel = env.isS5ProSecondary
    )
    CompositionLocalProvider(LocalDensity provides hostViewport.density) {
        val (dualScreenSingleRowDockHeightDp, dualScreenTwoRowDockHeightDp) =
            rememberEffectiveDualScreenDockHeightsDp()
        val secondaryMetrics = resolveDeckViewportMetrics(
            settings = settings,
            screenWidthDp = hostViewport.widthDp,
            screenHeightDp = hostViewport.heightDp,
            containerSizePx = IntSize(constraints.maxWidth, constraints.maxHeight),
            bottomDockHeightDp = config.effectiveBottomDockHeightDp,
            dualScreenSingleRowDockHeightDp = dualScreenSingleRowDockHeightDp,
            dualScreenTwoRowDockHeightDp = dualScreenTwoRowDockHeightDp
        ).copy(
            dualScreenAvailable = true,
            isDualScreenDeckOnly = isSecondaryDeckOnly,
            isDualScreenTerminalOnly = settings.dualScreenRole == DualScreenRole.TERMINAL_ON_SECONDARY
        )
        if (settings.dualScreenRole == DualScreenRole.TERMINAL_ON_SECONDARY) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(env.secondaryOverlayDimModifier)
            ) {
                DualScreenTerminalDisplayLayout(
                    uiState = uiState,
                    metrics = secondaryMetrics,
                    actions = actions,
                    overridePaletteSpec = env.secondaryPaletteSpec,
                    showOverlayControls = shouldShowDualScreenTerminalControls(
                        dualScreenActive = env.dualScreenActive,
                        role = settings.dualScreenRole
                    )
                )
            }
        } else {
            DualScreenDeckControllerLayout(
                uiState = uiState,
                metrics = secondaryMetrics,
                actions = actions,
                deckOrbitDimModifier = env.secondaryOrbitDimModifier
            )
            FingerCloudCandidateOverlay(
                uiState = uiState,
                metrics = secondaryMetrics,
                onSelectCandidate = actions.candidate.onSelectCandidate,
                modifier = env.secondaryOverlayDimModifier,
                avoidFloatingBar = false
            )
        }
        SecondaryDisplayOverlays(
            settings = settings,
            secondaryMetrics = secondaryMetrics,
            config = config,
            secondaryScreensaverActive = env.secondaryScreensaverActive
        )
    }
}

@Composable
private fun BoxScope.SecondaryDisplayOverlays(
    settings: AppSettings,
    secondaryMetrics: DeckViewportMetrics,
    config: SecondaryPresentationConfig,
    secondaryScreensaverActive: Boolean
) {
    if (secondaryMetrics.isDualScreenDeckOnly) {
        GamepadCompactPillOverlay(
            payload = config.keyFeedback.activePill,
            modifier = Modifier.matchParentSize()
        )
    } else if (settings.gamepadTerminalShortcutsEnabled && settings.gamepadStickRadarEnabled) {
        GamepadStickRadarOverlay(
            snapshot = config.gamepadStickBridge?.activeRadar,
            modifier = Modifier.matchParentSize()
        )
    }
    GamepadHudOverlay(
        payload = config.hudBanner.payload,
        showBackdropScrim = !secondaryMetrics.isDualScreenDeckOnly,
        modifier = Modifier.matchParentSize()
    )
    SecondaryOledScreensaverBlackout(
        active = secondaryScreensaverActive,
        onWake = config.onWakeScreensaver
    )
}

@Suppress("LongParameterList")
@Composable
private fun DuoShellPaneHost(
    uiState: DuoShellUiState,
    metrics: DeckViewportMetrics,
    actions: DuoShellActions,
    deckOrbitDimModifier: Modifier,
    effectiveKeyboardMode: KeyboardMode = KeyboardMode.INTEGRATED_DUOIME,
    onGamepadPreImeKey: (KeyEvent) -> Boolean = { false }
) {
    val motionSuppressed = uiState.streams.settings.visualTheme.isEink ||
        uiState.screensaver.isDeckDimmed ||
        uiState.screensaver.isScreensaverActive
    CompositionLocalProvider(LocalKeyMotionSuppressed provides motionSuppressed) {
        when {
            effectiveKeyboardMode == KeyboardMode.SYSTEM_IME -> SystemImeHostPane(
                uiState = uiState,
                metrics = metrics,
                actions = actions,
                onGamepadPreImeKey = onGamepadPreImeKey
            )
            metrics.isDualScreenDeckOnly && uiState.deckVisibility.dualScreenDeckHidden ->
                DualScreenHiddenDeckWakeSurface(
                    uiState = uiState,
                    actions = actions
                )
            metrics.isDualScreenDeckOnly -> DualScreenDeckControllerLayout(
                uiState = uiState,
                metrics = metrics,
                actions = actions,
                deckOrbitDimModifier = deckOrbitDimModifier
            )
            metrics.isDualScreenTerminalOnly -> DualScreenTerminalDisplayLayout(
                uiState = uiState,
                metrics = metrics,
                actions = actions,
                showOverlayControls = shouldShowDualScreenTerminalControls(
                    dualScreenActive = true,
                    role = uiState.streams.settings.dualScreenRole
                )
            )
            uiState.deckVisibility.isSingleScreenOverlayActive(dualScreenActive = false) ->
                SingleScreenOverlayHost(
                    uiState = uiState,
                    metrics = metrics,
                    actions = actions,
                    deckOrbitDimModifier = deckOrbitDimModifier
                )
            metrics.isPortraitLayout -> PortraitDeckLayout(
                uiState = uiState,
                metrics = metrics,
                actions = actions,
                deckOrbitDimModifier = deckOrbitDimModifier
            )
            else -> when (uiState.streams.settings.handMode) {
                DeckHandMode.SPLIT -> TwoHandedSplitDeckLayout(
                    uiState = uiState,
                    metrics = metrics,
                    actions = actions,
                    deckOrbitDimModifier = deckOrbitDimModifier
                )
                DeckHandMode.LEFT_ONE_HANDED,
                DeckHandMode.RIGHT_ONE_HANDED -> Row(modifier = Modifier.fillMaxSize()) {
                    OneHandedDeckLayout(
                        uiState = uiState,
                        metrics = metrics,
                        actions = actions,
                        deckOrbitDimModifier = deckOrbitDimModifier
                    )
                }
            }
        }
    }
}

@Composable
private fun TwoHandedSplitDeckLayout(
    uiState: DuoShellUiState,
    metrics: DeckViewportMetrics,
    actions: DuoShellActions,
    deckOrbitDimModifier: Modifier
) {
    val monoTypeface = LocalCyberMonoTypeface.current
    val layoutUnlocked = uiState.streams.settings.layoutUnlocked
    val bayActions = buildDeckBayHostActions(uiState, actions)
    val gridBindings = buildDeckKeyGridBindings(uiState, actions, monoTypeface)

    SharedLandscapeSplitLayout(
        leftDeckContent = {
            LeftSplitDeckColumn(
                columnState = buildSplitColumnState(uiState, metrics, actions, isLeft = true),
                aurora = uiState.aurora,
                screensaver = uiState.screensaver,
                columnDeps = LeftSplitDeckColumnDeps(
                    bayActions = bayActions,
                    gridBindings = gridBindings,
                    sessionBindings = buildDeckSessionDockBindings(uiState, actions)
                ),
                deckOrbitDimModifier = deckOrbitDimModifier
            )
        },
        leftSplitterContent = {
            VerticalDeckSplitter(
                unlocked = layoutUnlocked,
                onDragDeltaDp = { dx -> actions.layout.onDragLeftSplitWidth(dx, metrics.screenWidthDp) },
                modifier = deckOrbitDimModifier
            )
        },
        centerTerminalContent = { terminalModifier ->
            BoundCenterTerminalPane(
                uiState = uiState,
                metrics = metrics,
                typeface = monoTypeface,
                actions = actions,
                modifier = terminalModifier
            )
        },
        rightSplitterContent = {
            VerticalDeckSplitter(
                unlocked = layoutUnlocked,
                onDragDeltaDp = { dx -> actions.layout.onDragRightSplitWidth(dx, metrics.screenWidthDp) },
                modifier = deckOrbitDimModifier
            )
        },
        rightDeckContent = {
            RightSplitDeckColumn(
                columnState = buildSplitColumnState(uiState, metrics, actions, isLeft = false),
                aurora = uiState.aurora,
                screensaver = uiState.screensaver,
                columnDeps = RightSplitDeckColumnDeps(
                    voice = uiState.voice,
                    bayActions = bayActions,
                    gridBindings = gridBindings,
                    toolCallbacks = buildDeckToolCallbacks(uiState, actions)
                ),
                deckOrbitDimModifier = deckOrbitDimModifier
            )
        }
    )
}

@Composable
private fun RowScope.OneHandedDeckLayout(
    uiState: DuoShellUiState,
    metrics: DeckViewportMetrics,
    actions: DuoShellActions,
    deckOrbitDimModifier: Modifier
) {
    val monoTypeface = LocalCyberMonoTypeface.current
    val settings = uiState.streams.settings
    val isLeftHanded = settings.handMode == DeckHandMode.LEFT_ONE_HANDED
    val splitterSign = if (isLeftHanded) 1f else -1f
    val mergedColumn = @Composable {
        BoundMergedOneHandedDeckColumn(
            uiState = uiState,
            metrics = metrics,
            typeface = monoTypeface,
            actions = actions,
            modifier = deckOrbitDimModifier
        )
    }
    val splitter = @Composable {
        VerticalDeckSplitter(
            unlocked = settings.layoutUnlocked,
            onDragDeltaDp = { dx -> actions.layout.onDragOneHandedWidth(dx * splitterSign, metrics.screenWidthDp) },
            modifier = deckOrbitDimModifier
        )
    }
    val centerTerminal = @Composable {
        BoundCenterTerminalPane(
            uiState = uiState,
            metrics = metrics,
            typeface = monoTypeface,
            actions = actions,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        )
    }
    val sideRail = @Composable { dockOnRightEdge: Boolean ->
        OneHandedSideRailSlot(
            dockOnRightEdge = dockOnRightEdge,
            uiState = uiState,
            metrics = metrics,
            actions = actions,
            modifier = deckOrbitDimModifier
        )
    }
    val railSplitter = @Composable {
        VerticalDeckSplitter(
            unlocked = settings.layoutUnlocked,
            onDragDeltaDp = { dx ->
                actions.layout.onDragOneHandedSideRailWidth(dx, metrics.screenWidthDp)
            },
            modifier = deckOrbitDimModifier
        )
    }

    if (isLeftHanded) {
        mergedColumn()
        splitter()
        centerTerminal()
        if (metrics.isSideRailExpanded) {
            railSplitter()
        }
        sideRail(true)
    } else {
        sideRail(false)
        if (metrics.isSideRailExpanded) {
            railSplitter()
        }
        centerTerminal()
        splitter()
        mergedColumn()
    }
}
