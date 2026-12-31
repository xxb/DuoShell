/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.feedback.LocalDeckKeyFeedbackPort
import dev.duoshell.app.feedback.LocalKeyFeedbackController
import dev.duoshell.app.settings.KeyboardMode
import dev.duoshell.app.settings.resolveEffectiveKeyboardMode
import dev.duoshell.app.ui.components.BookReaderSpanSessionState
import dev.duoshell.app.ui.components.DeckQuickMenuCallbacks
import dev.duoshell.app.ui.components.DeckQuickMenuOverlay
import dev.duoshell.app.ui.components.EinkBookReaderDisplayState
import dev.duoshell.app.ui.components.EinkBookReaderHostModal
import dev.duoshell.app.ui.components.EinkBookReaderModalCallbacks
import dev.duoshell.app.ui.components.ExpandedHerdrBoardModal
import dev.duoshell.app.ui.components.ExpandedWhiteboardModal
import dev.duoshell.app.ui.components.FingerCloudCandidateBubble
import dev.duoshell.app.ui.components.FloatingCandidateBar
import dev.duoshell.app.ui.components.HerdrBoardModalCallbacks
import dev.duoshell.app.ui.components.LocalSketchHapticSettings
import dev.duoshell.app.ui.components.LocalSketchToTheaterAction
import dev.duoshell.app.ui.components.LocalTheaterDisplaySignalPort
import dev.duoshell.app.ui.components.LocalTheaterSignalBus
import dev.duoshell.app.ui.components.OledScreensaverOverlay
import dev.duoshell.app.ui.components.QuickMenuDualScreenState
import dev.duoshell.app.ui.components.RemoteFileDownloadDialog
import dev.duoshell.app.ui.components.SketchHapticSettings
import dev.duoshell.app.ui.components.SshRemoteSyncDialog
import dev.duoshell.app.ui.components.SshSyncHostImportContext
import dev.duoshell.app.ui.components.SshSyncTarget
import dev.duoshell.app.ui.components.WhiteboardSurfaceBindings
import dev.duoshell.app.ui.settings.SettingsViewportConfig

internal data class BookReaderSpanHostBinding(
    val dualScreenActive: Boolean = false,
    val isS5ProSecondary: Boolean = false,
    val spanState: BookReaderSpanSessionState? = null,
    val rawPrimaryDensity: Density? = null
)

@Suppress("LongParameterList")
@Composable
internal fun DuoShellDialogsAndOverlays(
    viewModel: DuoShellViewModel,
    uiState: DuoShellUiState,
    metrics: DeckViewportMetrics,
    actions: DuoShellActions,
    overlayDimModifier: Modifier,
    bookReaderSpanBinding: BookReaderSpanHostBinding = BookReaderSpanHostBinding(),
    remoteDownloadHost: RemoteDownloadHostBridge? = null
) {
    FloatingCandidateBarOverlay(
        uiState = uiState,
        metrics = metrics,
        candidateActions = actions.candidate,
        modifier = overlayDimModifier
    )

    FingerCloudCandidateOverlay(
        uiState = uiState,
        metrics = metrics,
        onSelectCandidate = actions.candidate.onSelectCandidate,
        modifier = overlayDimModifier
    )

    DuoShellModals(
        viewModel = viewModel,
        uiState = uiState,
        metrics = metrics,
        actions = actions,
        bookReaderSpanBinding = bookReaderSpanBinding
    )

    val downloadState = uiState.streams.remoteFileDownload
    if (downloadState != null) {
        RemoteFileDownloadModalHost(
            viewModel = viewModel,
            downloadState = downloadState,
            remoteDownloadHost = remoteDownloadHost
        )
    }

    val screensaver = uiState.screensaver
    OledScreensaverOverlay(
        active = screensaver.isScreensaverActive,
        activeSession = uiState.streams.activeSession,
        lastTerminalOutputRealtimeMs = screensaver.lastTerminalOutputRealtimeMs,
        onWake = {
            screensaver.dismissScreensaver()
            viewModel.onForegroundWake()
        },
        screensaverWindowBrightness = uiState.streams.settings.screensaverWindowBrightness
    )
}

internal fun shouldShowFloatingCandidateBar(
    metrics: DeckViewportMetrics,
    isSingleScreenOverlayActive: Boolean = false
): Boolean = !metrics.isDualScreenTerminalOnly &&
    !metrics.isDualScreenDeckOnly &&
    !metrics.isPortraitLayout &&
    !isSingleScreenOverlayActive

@Composable
private fun FloatingCandidateBarOverlay(
    uiState: DuoShellUiState,
    metrics: DeckViewportMetrics,
    candidateActions: DeckCandidateActions,
    modifier: Modifier = Modifier
) {
    val dualActive = metrics.isDualScreenDeckOnly || metrics.isDualScreenTerminalOnly
    val isSingleScreenOverlayActive = uiState.deckVisibility.isSingleScreenOverlayActive(dualActive)
    val effectiveKeyboardMode = resolveEffectiveKeyboardMode(
        requested = uiState.streams.settings.keyboardMode,
        isDualScreen = dualActive,
        isPortraitLayout = metrics.isPortraitLayout,
        isSingleScreenOverlay = isSingleScreenOverlayActive,
        handMode = uiState.streams.settings.handMode
    )
    if (effectiveKeyboardMode != KeyboardMode.CLASSIC ||
        !shouldShowFloatingCandidateBar(metrics, isSingleScreenOverlayActive)
    ) {
        LaunchedEffect(Unit) {
            uiState.anchors.updateFloatingBarBounds(null)
        }
        return
    }
    val streams = uiState.streams
    val settings = streams.settings
    val anchors = uiState.anchors
    val terminalPaneWidthPx = when {
        anchors.terminalPaneWidthPx > 0 -> anchors.terminalPaneWidthPx
        else -> metrics.containerWidthPx
    }

    FloatingCandidateBar(
        imeSnapshot = streams.imeSnapshot,
        chineseBadge = streams.modifiers.chineseBadge,
        containerWidthPx = metrics.containerWidthPx,
        containerHeightPx = metrics.containerHeightPx,
        savedNormX = settings.candidateOverlayNormX,
        savedNormY = settings.candidateOverlayNormY,
        cursorFollowEnabled = settings.candidateCursorFollow,
        asciiBypassActive = streams.modifiers.asciiBypassActive,
        terminalCursorAnchor = anchors.terminalCursorAnchor,
        terminalPaneLeftPx = anchors.terminalPaneLeftPx,
        terminalPaneTopPx = anchors.terminalPaneTopPx,
        terminalPaneWidthPx = terminalPaneWidthPx,
        onSaveNormalizedPosition = candidateActions.onSaveNormalizedPosition,
        onToggleCursorFollow = candidateActions.onToggleCursorFollow,
        onDisableCursorFollowOnDrag = candidateActions.onDisableCursorFollowOnDrag,
        onSelectCandidate = candidateActions.onSelectCandidate,
        onSelectSyllableFilter = candidateActions.onSelectSyllableFilter,
        onUnlockSyllablesFrom = candidateActions.onUnlockSyllablesFrom,
        onPrevPage = candidateActions.onPrevPage,
        onNextPage = candidateActions.onNextPage,
        onToggleExpanded = candidateActions.onToggleExpanded,
        onBackspacePreEdit = candidateActions.onBackspacePreEdit,
        onToggleScheme = candidateActions.onToggleScheme,
        onToggleVariant = candidateActions.onToggleVariant,
        onClearPreEdit = candidateActions.onClearPreEdit,
        onUpdateCandidateRowWidthBudget = candidateActions.onUpdateCandidateRowWidthBudget,
        onBoundsChanged = anchors::updateFloatingBarBounds,
        modifier = modifier
    )
}

private fun resolveShouldShowFingerCloudBubble(
    streams: DuoShellStreamSnapshot,
    metrics: DeckViewportMetrics,
    isSingleScreenOverlayActive: Boolean
): Pair<Boolean, Boolean> {
    val settings = streams.settings
    val imeSnapshot = streams.imeSnapshot
    val isHiddenPromptActive = streams.activeSession?.isHiddenPromptActive == true
    val showChineseCloud = !metrics.isDualScreenDeckOnly &&
        !metrics.isPortraitLayout &&
        !isSingleScreenOverlayActive &&
        settings.thumbCandidateStripEnabled &&
        imeSnapshot.hasPreEdit
    val showEnglishCloud = !imeSnapshot.hasPreEdit &&
        imeSnapshot.mode == LiteSchemaMode.ENGLISH &&
        settings.englishKeyBubbleEnabled &&
        !isHiddenPromptActive &&
        streams.englishBubbleState.isVisible
    return showChineseCloud to showEnglishCloud
}

@Composable
internal fun FingerCloudCandidateOverlay(
    uiState: DuoShellUiState,
    metrics: DeckViewportMetrics,
    onSelectCandidate: (Int) -> Unit,
    modifier: Modifier = Modifier,
    avoidFloatingBar: Boolean = true
) {
    val dualActive = metrics.isDualScreenDeckOnly || metrics.isDualScreenTerminalOnly
    val deckVisible = uiState.deckVisibility.isDeckVisible(dualActive)
    val isSingleScreenOverlayActive = uiState.deckVisibility.isSingleScreenOverlayActive(dualActive)
    val effectiveKeyboardMode = resolveEffectiveKeyboardMode(
        requested = uiState.streams.settings.keyboardMode,
        isDualScreen = dualActive,
        isPortraitLayout = metrics.isPortraitLayout,
        isSingleScreenOverlay = isSingleScreenOverlayActive,
        handMode = uiState.streams.settings.handMode
    )
    if (effectiveKeyboardMode != KeyboardMode.CLASSIC || metrics.isDualScreenTerminalOnly || !deckVisible) return
    val streams = uiState.streams
    val settings = streams.settings
    val (showChineseCloud, showEnglishCloud) = resolveShouldShowFingerCloudBubble(
        streams = streams,
        metrics = metrics,
        isSingleScreenOverlayActive = uiState.deckVisibility.isSingleScreenOverlayActive(dualActive)
    )
    if (!showChineseCloud && !showEnglishCloud) return
    val isHiddenPromptActive = streams.activeSession?.isHiddenPromptActive == true

    val density = LocalDensity.current
    val anchors = uiState.anchors
    val geometry = resolveFingerCloudGeometry(
        settings = settings,
        anchors = anchors,
        metrics = metrics,
        density = density
    )

    FingerCloudCandidateBubble(
        imeSnapshot = streams.imeSnapshot,
        anchor = geometry.anchor,
        containerWidthPx = metrics.containerWidthPx,
        containerHeightPx = metrics.containerHeightPx,
        maxBubbleWidthDp = geometry.maxBubbleWidthDp,
        onSelectCandidate = onSelectCandidate,
        terminalPaneLeftPx = geometry.terminalPaneLeftPx,
        terminalPaneWidthPx = geometry.terminalPaneWidthPx,
        keypadTopYPx = geometry.keypadTopYPx,
        bottomClearancePx = geometry.bottomClearancePx,
        avoidBounds = if (avoidFloatingBar) anchors.floatingBarBounds else null,
        modifier = modifier,
        englishBubbleState = streams.englishBubbleState,
        englishBubbleEnabled = settings.englishKeyBubbleEnabled && !isHiddenPromptActive,
        stackedVerticalDeck = geometry.stackedVerticalDeck
    )
}

@Composable
private fun DuoShellModals(
    viewModel: DuoShellViewModel,
    uiState: DuoShellUiState,
    metrics: DeckViewportMetrics,
    actions: DuoShellActions,
    bookReaderSpanBinding: BookReaderSpanHostBinding
) {
    val dialogs = uiState.dialogs
    val streams = uiState.streams
    val sketch = uiState.sketch

    if (dialogs.showHostDialog) {
        HostManagerDialog(
            profiles = streams.savedProfiles,
            getSecret = viewModel.credentialVault::getSecret,
            onConnectExisting = viewModel::connectProfile,
            onSaveHost = viewModel::saveAndConnectHost,
            onDeleteHost = viewModel.credentialVault::deleteHost,
            onDismiss = actions.onDismissHostDialog
        )
    }

    if (dialogs.showSettingsDialog) {
        val dualActive = metrics.isDualScreenDeckOnly || metrics.isDualScreenTerminalOnly
        CompositionLocalProvider(
            LocalTheaterSignalBus provides uiState.theaterSignals,
            LocalTheaterDisplaySignalPort provides uiState.theaterSignals,
            LocalKeyFeedbackController provides uiState.feedbackController,
            LocalDeckKeyFeedbackPort provides uiState.feedbackController
        ) {
            SettingsDialog(
                settings = streams.settings,
                viewport = SettingsViewportConfig(
                    screenWidthDp = metrics.screenWidthDp,
                    screenHeightDp = metrics.screenHeightDp,
                    dualScreenActive = dualActive,
                    dualScreenAvailable = metrics.dualScreenAvailable
                ),
                onUpdate = viewModel.settingsRepo::update,
                onDismiss = actions.onDismissSettingsDialog
            )
        }
    }

    if (dialogs.showExpandedWhiteboard) {
        val sendFromModal: () -> Unit = {
            val applied = sketch.sendToTheater { sceneJson ->
                actions.layout.onApplySketchSceneToTheater(sceneJson, null)
            }
            if (applied) {
                actions.onDismissExpandedWhiteboard()
            }
        }
        CompositionLocalProvider(
            LocalKeyFeedbackController provides uiState.feedbackController,
            LocalSketchHapticSettings provides SketchHapticSettings(
                enabled = streams.settings.hapticEnabled,
                strength = streams.settings.hapticStrength
            ),
            LocalSketchToTheaterAction provides sendFromModal
        ) {
            ExpandedWhiteboardModal(
                bindings = WhiteboardSurfaceBindings(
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
                onDismiss = actions.onDismissExpandedWhiteboard
            )
        }
    }

    if (dialogs.showExpandedHerdrBoard) {
        ExpandedHerdrBoardModal(
            boardState = uiState.herdrBoard,
            activeSession = streams.activeSession,
            callbacks = HerdrBoardModalCallbacks(
                onSelectTarget = actions.layout.onSelectHerdrBoardTarget,
                onRefresh = { uiState.herdrBoard.requestImmediateRefresh() },
                onMarkInteraction = uiState.screensaver::recordUserInteraction,
                onDismiss = actions.onDismissExpandedHerdrBoard
            )
        )
    }

    BookReaderModalIfOpen(
        uiState = uiState,
        streams = streams,
        actions = actions,
        bookReaderSpanBinding = bookReaderSpanBinding
    )

    DeckQuickMenuAndSyncModals(
        viewModel = viewModel,
        uiState = uiState,
        streams = streams,
        metrics = metrics,
        actions = actions
    )
}

@Composable
private fun BookReaderModalIfOpen(
    uiState: DuoShellUiState,
    streams: DuoShellStreamSnapshot,
    actions: DuoShellActions,
    bookReaderSpanBinding: BookReaderSpanHostBinding
) {
    val bookDoc = streams.bookReaderDocument ?: return
    EinkBookReaderHostModal(
        document = bookDoc,
        display = EinkBookReaderDisplayState(
            fontSizeSp = streams.bookReaderFontSizeSp,
            hideProcess = streams.bookReaderHideProcess,
            kaleidoAccent = streams.settings.isKaleidoAccentActive(),
            kaleidoToggleVisible = streams.settings.isEinkTerminalActive(),
            visualTheme = streams.settings.visualTheme,
            isRefreshing = streams.bookReaderRefreshing,
            openGeneration = streams.bookReaderOpenGeneration,
            dualScreenSpanAvailable = bookReaderSpanBinding.dualScreenActive,
            dualScreenSpanEnabled = streams.settings.bookReaderDualScreenSpan,
            dualScreenRole = streams.settings.dualScreenRole,
            isS5ProSecondary = bookReaderSpanBinding.isS5ProSecondary
        ),
        callbacks = EinkBookReaderModalCallbacks(
            onChangeFontSize = actions.bookReader.onChangeFontSize,
            onToggleHideProcess = actions.bookReader.onToggleHideProcess,
            onToggleKaleidoAccent = actions.bookReader.onToggleKaleidoAccent,
            onToggleDualScreenSpan = actions.bookReader.onToggleDualScreenSpan,
            onCopyText = actions.bookReader.onCopyText,
            onMarkInteraction = uiState.screensaver::recordUserInteraction,
            onDismiss = actions.bookReader.onDismissBookReader,
            onRefresh = actions.bookReader.onRefreshBookReader
        ),
        spanState = bookReaderSpanBinding.spanState,
        rawPrimaryDensity = bookReaderSpanBinding.rawPrimaryDensity
    )
}

@Composable
private fun RemoteFileDownloadModalHost(
    viewModel: DuoShellViewModel,
    downloadState: RemoteFileDownloadState,
    remoteDownloadHost: RemoteDownloadHostBridge?
) {
    RemoteFileDownloadDialog(
        state = downloadState,
        onConfirmSave = {
            val request = viewModel.beginRemoteDownloadSavePicker(downloadState.requestId)
            if (request != null) {
                val launched = remoteDownloadHost?.onCreateDocument?.invoke(
                    downloadState.requestId,
                    request
                ) == true
                if (!launched) {
                    viewModel.onRemoteDownloadPickerLaunchFailed(downloadState.requestId)
                }
            }
        },
        onRetryInspect = {
            viewModel.retryRemoteDownloadInspect(downloadState.requestId)
        },
        onOpenNow = {
            val completed = downloadState.phase as? RemoteFileDownloadPhase.Completed
            val targetUri = (completed?.destination as? SafUriTarget)?.uri
            if (targetUri != null) {
                val opened = remoteDownloadHost?.onOpenDocument?.invoke(
                    targetUri,
                    downloadState.mimeType
                ) == true
                viewModel.onRemoteDownloadOpenResult(downloadState.requestId, opened)
            }
        },
        onCancelOrDismiss = {
            viewModel.cancelOrDismissRemoteDownload()
        }
    )
}

@Composable
private fun DeckQuickMenuAndSyncModals(
    viewModel: DuoShellViewModel,
    uiState: DuoShellUiState,
    streams: DuoShellStreamSnapshot,
    metrics: DeckViewportMetrics,
    actions: DuoShellActions
) {
    val dialogs = uiState.dialogs
    val activeSession = streams.activeSession
    if (dialogs.showActiveSshSync && activeSession != null) {
        SshRemoteSyncDialog(
            initialTarget = SshSyncTarget.ActiveSession(activeSession),
            activeConnectedSession = activeSession,
            hostImportContext = SshSyncHostImportContext(
                existingProfiles = streams.savedProfiles,
                getSecret = viewModel.credentialVault::getSecret,
                onSaveHost = viewModel::saveAndConnectHost
            ),
            onDismiss = actions.onDismissActiveSshSync
        )
    }

    if (dialogs.showQuickMenu) {
        val sshSyncAvailable = rememberSshSyncAvailable(activeSession)
        val isSecondaryWireless = metrics.isDualScreenSecondaryWireless
        val dualActive = metrics.isDualScreenDeckOnly || metrics.isDualScreenTerminalOnly
        val activeScenario = dev.duoshell.app.settings.resolveActiveInputScenario(
            isDualScreenDeck = dualActive,
            isPortraitLayout = metrics.isPortraitLayout,
            handMode = streams.settings.handMode
        )
        val callbacks = remember(uiState, actions, isSecondaryWireless, activeScenario) {
            DeckQuickMenuCallbacks(
                onSelectLayoutStyle = actions.layout.onSelectLayoutStyle,
                onToggleAuxCollapsed = actions.layout.onToggleAuxCollapsed,
                onTogglePinTool = actions.layout.onTogglePinDockTool,
                onToggleDualScreenMode = {
                    actions.layout.onToggleDualScreenMode(isSecondaryWireless)
                },
                onSwapDualScreenRole = actions.layout.onSwapDualScreenRole,
                onToggleDeckVisibility = actions.layout.onToggleDeckVisibility,
                onDockSingleScreenDeck = actions.layout.onDockSingleScreenDeck,
                onTriggerEinkRefresh = uiState::requestEinkFullRefresh,
                onToggleScenarioT9 = { actions.layout.onToggleScenarioT9(activeScenario) },
                onSelectKeyboardMode = actions.layout.onSelectKeyboardMode,
                onToggleLayoutLock = actions.layout.onToggleLayoutLock,
                onCycleHandMode = actions.layout.onCycleHandMode,
                onEnterScreensaver = uiState::enterScreensaver,
                onOpenSshSync = uiState.dialogs::openActiveSshSync,
                onOpenSettings = uiState.dialogs::openSettingsDialog,
                onDismiss = actions.onDismissQuickMenu
            )
        }
        DeckQuickMenuOverlay(
            settings = streams.settings,
            sshSyncAvailable = sshSyncAvailable,
            dualScreen = QuickMenuDualScreenState(
                available = metrics.dualScreenAvailable,
                active = dualActive,
                activeTerminalEink = metrics.isActiveTerminalEink,
                deckVisible = uiState.deckVisibility.isDeckVisible(dualActive),
                singleScreenOverlayActive = uiState.deckVisibility.isSingleScreenOverlayActive(dualActive),
                activeScenario = activeScenario
            ),
            callbacks = callbacks
        )
    }
}
