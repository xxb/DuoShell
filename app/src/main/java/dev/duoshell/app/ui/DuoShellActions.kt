/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.deck.T9SymbolCategory
import dev.duoshell.app.feedback.KeyFeedbackController
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DeckInputScenario
import dev.duoshell.app.settings.DeckLayoutStyle
import dev.duoshell.app.settings.DockToolAction
import dev.duoshell.app.settings.DualScreenMode
import dev.duoshell.app.settings.KeyboardMode
import dev.duoshell.app.settings.TheaterMatchup
import dev.duoshell.app.settings.TheaterRotationMode
import dev.duoshell.app.ssh.ShellSession
import dev.duoshell.app.ssh.SshSessionManager
import dev.duoshell.app.ui.components.FlickDirection
import dev.duoshell.app.ui.components.TheaterDeckSide
import dev.duoshell.app.ui.components.TheaterKeyImpulseKind
import dev.duoshell.app.ui.components.applySelectHerdrBoardTargetSettings
import dev.duoshell.app.ui.components.resolveSettingsRotationSelection

@Stable
internal data class DeckLayoutActions(
    val onSelectPrimaryBayModule: (DeckBayModule) -> Unit,
    val onSelectLeftSplitBayModule: (DeckBayModule) -> Unit,
    val onSelectDualScreenBayModule: (DeckBayModule) -> Unit = {},
    val onSelectPortraitBayModule: (DeckBayModule) -> Unit = {},
    val onSelectTheaterMatchup: (TheaterMatchup) -> Unit,
    val onSelectTheaterRotationMode: (TheaterRotationMode, TheaterMatchup?) -> Unit,
    val onApplySketchSceneToTheater: (String, (() -> Unit)?) -> Unit = { _, _ -> },
    val onSelectHerdrBoardTarget: (String, String) -> Unit = { _, _ -> },
    val onToggleLayoutLock: () -> Unit,
    val onCycleHandMode: () -> Unit,
    val onToggleScenarioT9: (DeckInputScenario) -> Unit = {},
    val onSelectKeyboardMode: (KeyboardMode) -> Unit = {},
    val onDismissIntegratedDuoImeRolloutHint: () -> Unit = {},
    val onToggleHapticFeedback: () -> Unit = {},
    val onToggleSoundFeedback: () -> Unit = {},
    val onSelectLayoutStyle: (DeckLayoutStyle) -> Unit = {},
    val onToggleAuxCollapsed: () -> Unit = {},
    val onTogglePinDockTool: (DockToolAction) -> Unit = {},
    val onTogglePortraitBayExpanded: () -> Unit = {},
    val onSetPortraitBayExpanded: (Boolean) -> Unit = {},
    val onToggleDualScreenBayExpanded: () -> Unit = {},
    val onSetDualScreenBayExpanded: (Boolean) -> Unit = {},
    val onToggleDualScreenMode: (Boolean) -> Unit = {},
    val onSwapDualScreenRole: () -> Unit = {},
    val onToggleDeckVisibility: () -> Unit = {},
    val onHideDeck: () -> Unit = {},
    val onShowDeck: () -> Unit = {},
    val onDockSingleScreenDeck: () -> Unit = {},
    val onSetSideRailCollapsed: (Boolean) -> Unit,
    val onAdjustBottomPadding: (Float, DeckViewportMetrics) -> Unit,
    val onDragKeypadHeight: (Float, DeckViewportMetrics) -> Unit,
    val onDragPortraitKeypadHeight: (Float, DeckViewportMetrics) -> Unit = { _, _ -> },
    val onDragLeftSplitWidth: (Float, Float) -> Unit,
    val onDragRightSplitWidth: (Float, Float) -> Unit,
    val onDragOneHandedWidth: (Float, Float) -> Unit,
    val onDragOneHandedSideRailWidth: (Float, Float) -> Unit
)

@Stable
internal data class DeckKeyInputActions(
    val onKeyDown: (KeySpec) -> Unit,
    val onKeyUp: (KeySpec, Boolean) -> Unit,
    val onKeyRepeat: (KeySpec) -> Unit,
    val onKeySwipeUpAdjust: (KeySpec) -> Unit,
    val onKeyFlickPreviewChanged: (KeySpec, FlickDirection?) -> Unit,
    val onKeyFlick: (KeySpec, FlickDirection) -> Unit,
    val onCancelDeferredKey: (KeySpec) -> Boolean,
    val onTrackpadVertical: (Boolean, Boolean) -> Unit,
    val onTrackpadHorizontal: (Boolean) -> Unit,
    val onTerminalFontSizeChange: (Float) -> Unit,
    val onTerminalDirectInput: (ShellSession, ByteArray) -> Unit,
    val onQuickShelfTextCommand: (String, Boolean) -> Unit,
    val onQuickShelfControlBytes: (ByteArray) -> Unit,
    val onQuickShelfClearScreen: () -> Unit,
    val onQuickShelfInsertEntry: (String) -> Unit,
    val onSelectT9SymbolCategory: (T9SymbolCategory) -> Unit = {},
    val onCopyTerminalText: (String) -> Unit = {}
)

@Stable
internal data class DeckCandidateActions(
    val onSaveNormalizedPosition: (Float, Float) -> Unit,
    val onToggleCursorFollow: () -> Unit,
    val onDisableCursorFollowOnDrag: () -> Unit,
    val onSelectCandidate: (Int) -> Unit,
    val onSelectSyllableFilter: (String?) -> Unit,
    val onUnlockSyllablesFrom: (Int) -> Unit,
    val onPrevPage: () -> Unit,
    val onNextPage: () -> Unit,
    val onToggleExpanded: () -> Unit = {},
    val onCollapseExpanded: () -> Unit = {},
    val onBackspacePreEdit: () -> Unit = {},
    val onToggleScheme: () -> Unit,
    val onToggleVariant: () -> Unit,
    val onClearPreEdit: () -> Unit,
    val onUpdateCandidateRowWidthBudget: (Float?, Float?) -> Unit = { _, _ -> }
)

@Stable
internal data class DeckBookReaderActions(
    val onOpenBookReader: () -> Unit = {},
    val onRefreshBookReader: () -> Unit = {},
    val onDismissBookReader: () -> Unit = {},
    val onChangeFontSize: (Float) -> Unit = {},
    val onToggleHideProcess: () -> Unit = {},
    val onToggleKaleidoAccent: () -> Unit = {},
    val onToggleDualScreenSpan: () -> Unit = {},
    val onCopyText: (String) -> Unit = {}
)

@Stable
internal data class DuoShellActions(
    val layout: DeckLayoutActions,
    val keyInput: DeckKeyInputActions,
    val candidate: DeckCandidateActions,
    val bookReader: DeckBookReaderActions = DeckBookReaderActions(),
    val onSelectSession: (String) -> Unit,
    val onCloseSession: (String) -> Unit,
    val onDismissHostDialog: () -> Unit,
    val onDismissSettingsDialog: () -> Unit,
    val onDismissExpandedWhiteboard: () -> Unit,
    val onDismissExpandedHerdrBoard: () -> Unit = {},
    val onDismissQuickMenu: () -> Unit = {},
    val onDismissActiveSshSync: () -> Unit = {}
)

@Composable
internal fun rememberDuoShellActions(
    viewModel: DuoShellViewModel,
    uiState: DuoShellUiState,
    onReassertImmersive: () -> Unit,
    dualScreenActive: Boolean = false
): DuoShellActions {
    val context = LocalContext.current
    val currentOnReassertImmersive by rememberUpdatedState(onReassertImmersive)
    val latestDualScreenActive by rememberUpdatedState(dualScreenActive)
    return remember(context, viewModel, uiState) {
        buildDuoShellActions(
            context = context,
            viewModel = viewModel,
            uiState = uiState,
            onReassertImmersive = { currentOnReassertImmersive() },
            dualScreenActiveProvider = { latestDualScreenActive }
        )
    }
}

private fun buildDuoShellActions(
    context: Context,
    viewModel: DuoShellViewModel,
    uiState: DuoShellUiState,
    onReassertImmersive: () -> Unit,
    dualScreenActiveProvider: () -> Boolean = { false }
): DuoShellActions = DuoShellActions(
    layout = buildDeckLayoutActions(viewModel, uiState, dualScreenActiveProvider),
    keyInput = buildDeckKeyInputActions(viewModel, uiState),
    candidate = buildDeckCandidateActions(viewModel, uiState),
    bookReader = DeckBookReaderActions(
        onOpenBookReader = {
            uiState.screensaver.recordUserInteraction()
            viewModel.openActiveTerminalBookReader()
        },
        onRefreshBookReader = viewModel::refreshActiveTerminalBookReader,
        onDismissBookReader = {
            viewModel.dismissBookReader()
            onReassertImmersive()
        },
        onChangeFontSize = viewModel::setBookReaderFontSizeSp,
        onToggleHideProcess = viewModel::toggleBookReaderHideProcess,
        onToggleKaleidoAccent = {
            uiState.screensaver.recordUserInteraction()
            viewModel.settingsRepo.update { current ->
                if (current.isEinkTerminalActive()) {
                    current.copy(einkColorAccentEnabled = !current.einkColorAccentEnabled)
                } else {
                    current
                }
            }
        },
        onToggleDualScreenSpan = {
            uiState.screensaver.recordUserInteraction()
            viewModel.settingsRepo.update { current ->
                current.copy(bookReaderDualScreenSpan = !current.bookReaderDualScreenSpan)
            }
        },
        onCopyText = { text -> viewModel.copyToSystemClipboard(text, recordInShelf = true) }
    ),
    onSelectSession = { SshSessionManager.selectSession(it) },
    onCloseSession = { SshSessionManager.closeSession(context, it) },
    onDismissHostDialog = {
        uiState.dialogs.dismissHostDialog()
        onReassertImmersive()
    },
    onDismissSettingsDialog = {
        uiState.dialogs.dismissSettingsDialog()
        onReassertImmersive()
    },
    onDismissExpandedWhiteboard = {
        uiState.dialogs.dismissExpandedWhiteboard()
        onReassertImmersive()
    },
    onDismissExpandedHerdrBoard = {
        uiState.dialogs.dismissExpandedHerdrBoard()
        onReassertImmersive()
    },
    onDismissQuickMenu = {
        uiState.dialogs.dismissQuickMenu()
        onReassertImmersive()
    },
    onDismissActiveSshSync = {
        uiState.dialogs.dismissActiveSshSync()
        onReassertImmersive()
    }
)

private fun toggleDeckVisibilityAction(
    viewModel: DuoShellViewModel,
    uiState: DuoShellUiState,
    dualScreenActiveProvider: () -> Boolean
) {
    uiState.screensaver.recordUserInteraction()
    if (uiState.deckVisibility.toggleDeckVisibility(dualScreenActiveProvider())) {
        viewModel.clearImePreEdit()
    }
}

private fun hideDeckAction(
    viewModel: DuoShellViewModel,
    uiState: DuoShellUiState,
    dualScreenActiveProvider: () -> Boolean
) {
    uiState.screensaver.recordUserInteraction()
    if (uiState.deckVisibility.hideDeck(dualScreenActiveProvider())) {
        viewModel.clearImePreEdit()
    }
}

private fun applyDeckLayoutLockAction(
    viewModel: DuoShellViewModel,
    uiState: DuoShellUiState,
    dualScreenActiveProvider: () -> Boolean
) {
    uiState.screensaver.recordUserInteraction()
    val shouldDockOverlay = !uiState.streams.settings.layoutUnlocked && !dualScreenActiveProvider()
    viewModel.settingsRepo.update { it.copy(layoutUnlocked = !it.layoutUnlocked) }
    if (shouldDockOverlay) {
        uiState.deckVisibility.dockSingleScreenDeck()
    }
}

private fun applySketchSceneAction(
    viewModel: DuoShellViewModel,
    uiState: DuoShellUiState,
    sceneJson: String,
    switchSlot: (() -> Unit)?
) {
    uiState.screensaver.recordUserInteraction()
    uiState.theaterSignals.notifyManualMatchupSelected()
    viewModel.settingsRepo.update { current ->
        applySketchSceneToTheaterSettings(current, sceneJson, switchSlot == null)
    }
    switchSlot?.invoke()
}

private fun toggleHapticFeedbackAction(viewModel: DuoShellViewModel, uiState: DuoShellUiState) {
    val wasEnabled = viewModel.settingsRepo.settings.value.hapticEnabled
    uiState.screensaver.recordUserInteraction()
    viewModel.settingsRepo.update { it.copy(hapticEnabled = !it.hapticEnabled) }
    val updated = viewModel.settingsRepo.settings.value
    if (!wasEnabled && updated.hapticEnabled && updated.hapticStrength > 0) {
        uiState.feedbackController.previewHapticStrength(updated.hapticStrength)
    }
}

private fun toggleSoundFeedbackAction(viewModel: DuoShellViewModel, uiState: DuoShellUiState) {
    val wasEnabled = viewModel.settingsRepo.settings.value.soundEnabled
    uiState.screensaver.recordUserInteraction()
    viewModel.settingsRepo.update { it.copy(soundEnabled = !it.soundEnabled) }
    val updated = viewModel.settingsRepo.settings.value
    if (!wasEnabled && updated.soundEnabled) {
        uiState.feedbackController.playPreview(
            style = updated.soundStyle,
            volume = updated.soundVolume,
            bandConfig = updated.resolveBandInstrumentConfig()
        )
    }
}

private fun buildDeckLayoutActions(
    viewModel: DuoShellViewModel,
    uiState: DuoShellUiState,
    dualScreenActiveProvider: () -> Boolean = { false }
): DeckLayoutActions {
    val markInteraction = uiState.screensaver::recordUserInteraction
    val updateSettings = viewModel.settingsRepo::update
    fun markAndUpdate(block: (AppSettings) -> AppSettings) {
        markInteraction()
        updateSettings(block)
    }
    return DeckLayoutActions(
        onSelectPrimaryBayModule = { m -> markAndUpdate { selectPrimaryBayModuleSettings(it, m) } },
        onSelectDualScreenBayModule = { m -> markAndUpdate { selectDualScreenBayModuleSettings(it, m) } },
        onSelectPortraitBayModule = { m -> markAndUpdate { selectPortraitBayModuleSettings(it, m) } },
        onSelectLeftSplitBayModule = { m -> markAndUpdate { selectLeftSplitBayModuleSettings(it, m) } },
        onSelectTheaterMatchup = { matchup ->
            uiState.theaterSignals.notifyManualMatchupSelected()
            markAndUpdate { it.copy(theaterMatchup = matchup) }
        },
        onSelectTheaterRotationMode = { mode, explicitPin ->
            val liveDisplayed = explicitPin ?: uiState.theaterSignals.displayedMatchup.value
            markAndUpdate { current -> resolveSettingsRotationSelection(current, mode, liveDisplayed) }
        },
        onApplySketchSceneToTheater = { sceneJson, switchSlot ->
            applySketchSceneAction(viewModel, uiState, sceneJson, switchSlot)
        },
        onSelectHerdrBoardTarget = { target, hint ->
            val activeSession = uiState.streams.activeSession
            val focusedHerdr = activeSession?.herdrTerminal
            val boardSnapshot = uiState.herdrBoard.snapshotFor(activeSession?.id)
            markAndUpdate { current ->
                applySelectHerdrBoardTargetSettings(
                    current = current,
                    targetAddress = target,
                    targetHint = hint,
                    focusedHerdrTerminal = focusedHerdr,
                    currentBoardSnapshot = boardSnapshot
                )
            }
        },
        onToggleLayoutLock = { applyDeckLayoutLockAction(viewModel, uiState, dualScreenActiveProvider) },
        onCycleHandMode = { markAndUpdate { it.copy(handMode = it.handMode.nextCycle()) } },
        onToggleScenarioT9 = { scenario ->
            markInteraction()
            viewModel.toggleScenarioT9(scenario)
        },
        onSelectKeyboardMode = { mode ->
            markInteraction()
            viewModel.clearImePreEdit()
            updateSettings { selectKeyboardModeSettings(it, mode) }
        },
        onDismissIntegratedDuoImeRolloutHint = {
            markAndUpdate(::dismissIntegratedDuoImeRolloutHintSettings)
        },
        onToggleHapticFeedback = { toggleHapticFeedbackAction(viewModel, uiState) },
        onToggleSoundFeedback = { toggleSoundFeedbackAction(viewModel, uiState) },
        onSelectLayoutStyle = { style -> markAndUpdate { it.copy(deckLayoutStyle = style) } },
        onToggleAuxCollapsed = {
            markAndUpdate { it.copy(streamlinedAuxCollapsed = !it.streamlinedAuxCollapsed) }
        },
        onTogglePinDockTool = { tool -> markAndUpdate { it.togglePinnedDockTool(tool) } },
        onTogglePortraitBayExpanded = {
            markInteraction()
            uiState.deckVisibility.portraitBoardActive = !uiState.deckVisibility.portraitBoardActive
        },
        onSetPortraitBayExpanded = { expanded ->
            markInteraction()
            uiState.deckVisibility.portraitBoardActive = expanded
        },
        onToggleDualScreenBayExpanded = {
            markInteraction()
            uiState.deckVisibility.dualScreenBoardActive = !uiState.deckVisibility.dualScreenBoardActive
        },
        onSetDualScreenBayExpanded = { expanded ->
            markInteraction()
            uiState.deckVisibility.dualScreenBoardActive = expanded
        },
        onToggleDualScreenMode = { wireless ->
            markAndUpdate { toggleDualScreenModeSettings(it, wireless) }
        },
        onSwapDualScreenRole = {
            markAndUpdate(::swapDualScreenRoleSettings)
            uiState.deckVisibility.showDeck(dualScreenActive = true)
        },
        onToggleDeckVisibility = { toggleDeckVisibilityAction(viewModel, uiState, dualScreenActiveProvider) },
        onHideDeck = { hideDeckAction(viewModel, uiState, dualScreenActiveProvider) },
        onShowDeck = {
            markInteraction()
            uiState.deckVisibility.showDeck(dualScreenActiveProvider())
        },
        onDockSingleScreenDeck = {
            markInteraction()
            uiState.deckVisibility.dockSingleScreenDeck()
        },
        onSetSideRailCollapsed = { collapsed ->
            updateSettings { it.copy(oneHandedSideRailCollapsed = collapsed) }
        },
        onAdjustBottomPadding = { delta, metrics ->
            updateSettings {
                adjustBottomPadding(it, delta, metrics.screenHeightDp, metrics.effectiveBottomDockHeightDp)
            }
        },
        onDragKeypadHeight = { dy, metrics ->
            updateSettings {
                adjustKeypadHeight(it, dy, metrics.screenHeightDp, metrics.effectiveBottomDockHeightDp)
            }
        },
        onDragPortraitKeypadHeight = { dy, metrics ->
            updateSettings {
                adjustPortraitKeypadHeight(it, dy, metrics.screenHeightDp, metrics.effectiveBottomDockHeightDp)
            }
        },
        onDragLeftSplitWidth = { dx, w -> updateSettings { adjustSplitLeftDeckWidth(it, dx, w) } },
        onDragRightSplitWidth = { dx, w -> updateSettings { adjustSplitRightDeckWidth(it, -dx, w) } },
        onDragOneHandedWidth = { delta, w -> updateSettings { adjustOneHandedDeckWidth(it, delta, w) } },
        onDragOneHandedSideRailWidth = { dx, w ->
            updateSettings { applyOneHandedSideRailSplitterDrag(it, dx, w) }
        }
    )
}

internal fun selectKeyboardModeSettings(current: AppSettings, mode: KeyboardMode): AppSettings = current.copy(
    keyboardMode = mode,
    integratedDuoImeDefaultMigrated = true,
    showIntegratedDuoImeRolloutHint = false
)

internal fun dismissIntegratedDuoImeRolloutHintSettings(current: AppSettings): AppSettings = current.copy(
    integratedDuoImeDefaultMigrated = true,
    showIntegratedDuoImeRolloutHint = false
)

internal fun selectPrimaryBayModuleSettings(current: AppSettings, module: DeckBayModule): AppSettings = current.copy(
    primaryBayModule = module,
    trackpadEnabled = module != DeckBayModule.NONE,
    deckBayMigrated = true
)

internal fun selectDualScreenBayModuleSettings(current: AppSettings, module: DeckBayModule): AppSettings = current.copy(
    dualScreenBayModule = AppSettings.sanitizeNonNoneBoardModule(module),
    boardModuleMigrated = true
)

internal fun selectPortraitBayModuleSettings(current: AppSettings, module: DeckBayModule): AppSettings = current.copy(
    portraitBayModule = AppSettings.sanitizeNonNoneBoardModule(module),
    boardModuleMigrated = true
)

internal fun selectLeftSplitBayModuleSettings(current: AppSettings, module: DeckBayModule): AppSettings = current.copy(
    leftSplitBayModule = module,
    streamlinedDualBayEnabled = module != DeckBayModule.NONE,
    deckBayMigrated = true,
    telemetryDefaultApplied = true
)

internal fun togglePortraitBayExpandedSettings(current: AppSettings): AppSettings =
    if (!current.portraitBayExpanded && current.primaryBayModule == DeckBayModule.NONE) {
        current.copy(
            portraitBayExpanded = true,
            primaryBayModule = DeckBayModule.WHITEBOARD,
            trackpadEnabled = true,
            deckBayMigrated = true
        )
    } else {
        current.copy(portraitBayExpanded = !current.portraitBayExpanded)
    }

internal fun toggleDualScreenBayExpandedSettings(current: AppSettings): AppSettings =
    if (!current.dualScreenBayExpanded && current.primaryBayModule == DeckBayModule.NONE) {
        current.copy(
            dualScreenBayExpanded = true,
            primaryBayModule = DeckBayModule.WHITEBOARD,
            trackpadEnabled = true,
            deckBayMigrated = true
        )
    } else {
        current.copy(dualScreenBayExpanded = !current.dualScreenBayExpanded)
    }

private fun buildDeckKeyInputActions(viewModel: DuoShellViewModel, uiState: DuoShellUiState): DeckKeyInputActions {
    val markInteraction = uiState.screensaver::recordUserInteraction
    return DeckKeyInputActions(
        onKeyDown = { spec ->
            markInteraction()
            if (spec.action == "SPECIAL:ESCAPE" && uiState.terminalPointer.dragLockActive) {
                uiState.terminalPointer.cancelActiveDrag()
            } else {
                uiState.terminalPointer.onKeyboardTyping()
            }
            uiState.theaterSignals.recordKeySpec(spec)
            viewModel.onKeyDown(spec)
        },
        onKeyUp = { spec, cancelled ->
            markInteraction()
            viewModel.onKeyUp(spec, cancelled)
        },
        onKeyRepeat = { spec ->
            markInteraction()
            viewModel.onKeyRepeat(spec)
        },
        onKeySwipeUpAdjust = { spec ->
            markInteraction()
            viewModel.onKeySwipeUpAdjust(spec)
        },
        onKeyFlickPreviewChanged = { spec, dir ->
            viewModel.onKeyFlickPreviewChanged(spec, dir)
        },
        onKeyFlick = { spec, dir ->
            markInteraction()
            uiState.terminalPointer.onKeyboardTyping()
            viewModel.onKeyFlick(spec, dir)
        },
        onCancelDeferredKey = { spec -> viewModel.cancelPendingDeferredKey(spec) },
        onTrackpadVertical = { scrollUp, fastPage ->
            markInteraction()
            viewModel.onTrackpadVertical(scrollUp, fastPage)
        },
        onTrackpadHorizontal = { moveRight ->
            markInteraction()
            viewModel.onTrackpadHorizontal(moveRight)
        },
        onTerminalFontSizeChange = { nextSp ->
            val activeSession = uiState.streams.activeSession
            val focusedHerdr = activeSession?.herdrTerminal
            val boardSnapshot = uiState.herdrBoard.snapshotFor(activeSession?.id)
            viewModel.updateActiveTerminalFontSize(
                nextSp = nextSp,
                focusedHerdrTerminal = focusedHerdr,
                boardSnapshot = boardSnapshot
            )
        },
        onTerminalDirectInput = { session, bytes ->
            markInteraction()
            viewModel.onTerminalDirectInput(session, bytes)
        },
        onQuickShelfTextCommand = { text, pressEnter ->
            markInteraction()
            uiState.terminalPointer.onKeyboardTyping()
            uiState.theaterSignals.emit(
                TheaterDeckSide.RIGHT,
                if (pressEnter) TheaterKeyImpulseKind.HEAVY_ENTER else TheaterKeyImpulseKind.TAP_STRIKE
            )
            uiState.streams.activeSession?.emulator?.let { emu ->
                val emittedText = if (pressEnter) "$text\r" else text
                uiState.duoImeHost?.onExternalTerminalText(emu, emittedText)
            }
            viewModel.injectQuickShelfText(text, pressEnter)
        },
        onQuickShelfControlBytes = { bytes ->
            markInteraction()
            uiState.theaterSignals.recordControlBytes(bytes)
            uiState.streams.activeSession?.emulator?.let { emu ->
                uiState.duoImeHost?.onExternalTerminalBytes(emu, bytes)
            }
            viewModel.sendQuickShelfControlBytes(bytes)
        },
        onQuickShelfClearScreen = {
            markInteraction()
            viewModel.clearActiveTerminalScreen()
        },
        onQuickShelfInsertEntry = { text ->
            markInteraction()
            uiState.streams.activeSession?.emulator?.let { emu ->
                uiState.duoImeHost?.onExternalTerminalText(emu, text)
            }
            viewModel.injectQuickShelfText(text, pressEnter = false)
        },
        onSelectT9SymbolCategory = { category ->
            markInteraction()
            viewModel.selectT9SymbolCategory(category)
        },
        onCopyTerminalText = { text ->
            markInteraction()
            viewModel.copyToSystemClipboard(text, recordInShelf = true)
        }
    )
}

private fun buildDeckCandidateActions(viewModel: DuoShellViewModel, uiState: DuoShellUiState): DeckCandidateActions {
    val markInteraction = uiState.screensaver::recordUserInteraction
    val playFeedback = {
        playCandidateFlickFeedback(uiState.streams.settings, uiState.feedbackController)
    }
    return DeckCandidateActions(
        onSaveNormalizedPosition = { nx, ny ->
            markInteraction()
            viewModel.settingsRepo.update {
                it.copy(candidateOverlayNormX = nx, candidateOverlayNormY = ny)
            }
        },
        onToggleCursorFollow = {
            markInteraction()
            playFeedback()
            viewModel.settingsRepo.update { it.copy(candidateCursorFollow = !it.candidateCursorFollow) }
        },
        onDisableCursorFollowOnDrag = {
            markInteraction()
            viewModel.settingsRepo.update { it.copy(candidateCursorFollow = false) }
        },
        onSelectCandidate = { idx ->
            markInteraction()
            playFeedback()
            viewModel.selectImeCandidate(idx)
        },
        onSelectSyllableFilter = { syl ->
            markInteraction()
            if (viewModel.selectImeSyllableFilter(syl)) {
                playFeedback()
            }
        },
        onUnlockSyllablesFrom = { index ->
            markInteraction()
            if (viewModel.unlockImeSyllablesFrom(index)) {
                playFeedback()
            }
        },
        onPrevPage = {
            markInteraction()
            if (viewModel.prevImeCandidatePage()) {
                playFeedback()
            }
        },
        onNextPage = {
            markInteraction()
            if (viewModel.nextImeCandidatePage()) {
                playFeedback()
            }
        },
        onToggleExpanded = {
            markInteraction()
            if (viewModel.toggleImeCandidateExpanded()) {
                playFeedback()
            }
        },
        onCollapseExpanded = {
            viewModel.collapseImeCandidateExpanded()
        },
        onBackspacePreEdit = {
            markInteraction()
            if (viewModel.backspaceImePreEdit()) {
                playFeedback()
            }
        },
        onToggleScheme = {
            markInteraction()
            playFeedback()
            viewModel.toggleChineseScheme()
        },
        onToggleVariant = {
            markInteraction()
            playFeedback()
            viewModel.toggleChineseVariant()
        },
        onClearPreEdit = {
            markInteraction()
            playFeedback()
            viewModel.clearImePreEdit()
        },
        onUpdateCandidateRowWidthBudget = { collapsed, expanded ->
            viewModel.updateCandidateRowWidthBudget(collapsed, expanded)
        }
    )
}

private fun playCandidateFlickFeedback(settings: AppSettings, feedbackController: KeyFeedbackController) {
    feedbackController.onFlickOrSelect(
        hapticEnabled = settings.hapticEnabled,
        hapticStrength = settings.hapticStrength,
        soundEnabled = settings.soundEnabled,
        soundVolume = settings.soundVolume,
        soundStyle = settings.soundStyle,
        bandConfig = settings.resolveBandInstrumentConfig()
    )
}

internal fun applySketchSceneToTheaterSettings(
    current: AppSettings,
    sceneJson: String,
    switchActiveWhiteboardSlot: Boolean
): AppSettings {
    val safeRotationMode = if (
        current.theaterRotationMode != TheaterRotationMode.OFF &&
        TheaterMatchup.SKETCH_PHYSICS_SANDBOX !in current.theaterRotationMode.pool()
    ) {
        TheaterRotationMode.OFF
    } else {
        current.theaterRotationMode
    }
    val base = current.copy(
        sketchTheaterSceneJson = sceneJson,
        theaterMatchup = TheaterMatchup.SKETCH_PHYSICS_SANDBOX,
        theaterRotationMode = safeRotationMode,
        deckBayMigrated = true
    )
    if (!switchActiveWhiteboardSlot) return base
    return when {
        base.handMode == DeckHandMode.SPLIT &&
            base.effectiveLeftSplitBayModule() == DeckBayModule.WHITEBOARD &&
            base.primaryBayModule != DeckBayModule.WHITEBOARD -> {
            base.copy(
                leftSplitBayModule = DeckBayModule.THEATER,
                streamlinedDualBayEnabled = true
            )
        }
        base.primaryBayModule == DeckBayModule.WHITEBOARD -> {
            base.copy(primaryBayModule = DeckBayModule.THEATER)
        }
        base.handMode == DeckHandMode.SPLIT &&
            base.effectiveLeftSplitBayModule() == DeckBayModule.WHITEBOARD -> {
            base.copy(
                leftSplitBayModule = DeckBayModule.THEATER,
                streamlinedDualBayEnabled = true
            )
        }
        else -> base.copy(primaryBayModule = DeckBayModule.THEATER)
    }
}

internal enum class ActiveVisibleBaySlot {
    DUAL_SCREEN,
    PORTRAIT,
    PRIMARY,
    LEFT_SPLIT
}

internal val CYCLABLE_BAY_MODULES: List<DeckBayModule> = listOf(
    DeckBayModule.WHITEBOARD,
    DeckBayModule.TELEMETRY,
    DeckBayModule.LIVE_BOARD,
    DeckBayModule.TRACKPAD,
    DeckBayModule.QUICK_SHELF,
    DeckBayModule.THEATER
)

internal fun cycleDeckBayModule(current: DeckBayModule, step: Int): DeckBayModule {
    if (CYCLABLE_BAY_MODULES.isEmpty()) return current
    val size = CYCLABLE_BAY_MODULES.size
    val currentIdx = CYCLABLE_BAY_MODULES.indexOf(current)
    if (currentIdx < 0) {
        return if (step >= 0) CYCLABLE_BAY_MODULES.first() else CYCLABLE_BAY_MODULES.last()
    }
    val nextIdx = ((currentIdx + step) % size + size) % size
    return CYCLABLE_BAY_MODULES[nextIdx]
}

internal fun resolveActiveVisibleBaySlot(
    settings: AppSettings,
    metrics: DeckViewportMetrics,
    deckVisibility: DeckVisibilityState
): ActiveVisibleBaySlot? {
    // In TERMINAL_ON_PRIMARY (isDualScreenTerminalOnly), SecondaryDisplayPresentationHost renders
    // DualScreenDeckControllerLayout + DualScreenUtilityBoardBody on the secondary display, while
    // primary MainActivity still owns all gamepad input (Presentation windows use FLAG_NOT_FOCUSABLE).
    val dualScreenActive = metrics.isDualScreenDeckOnly || metrics.isDualScreenTerminalOnly
    if (!deckVisibility.isDeckVisible(dualScreenActive) ||
        deckVisibility.isSingleScreenOverlayActive(dualScreenActive)
    ) {
        return null
    }
    return when {
        dualScreenActive ->
            if (deckVisibility.dualScreenBoardActive) ActiveVisibleBaySlot.DUAL_SCREEN else null
        metrics.isPortraitLayout ->
            if (deckVisibility.portraitBoardActive) ActiveVisibleBaySlot.PORTRAIT else null
        settings.handMode == DeckHandMode.SPLIT -> when {
            settings.primaryBayModule != DeckBayModule.NONE -> ActiveVisibleBaySlot.PRIMARY
            settings.effectiveLeftSplitBayModule() != DeckBayModule.NONE -> ActiveVisibleBaySlot.LEFT_SPLIT
            else -> null
        }
        else ->
            if (settings.primaryBayModule != DeckBayModule.NONE) ActiveVisibleBaySlot.PRIMARY else null
    }
}

internal fun toggleDualScreenModeSettings(current: AppSettings, isSecondaryWireless: Boolean = false): AppSettings {
    val nextMode = if (isSecondaryWireless) {
        when (current.dualScreenMode) {
            DualScreenMode.ON -> DualScreenMode.OFF
            DualScreenMode.AUTO,
            DualScreenMode.OFF -> DualScreenMode.ON
        }
    } else {
        when (current.dualScreenMode) {
            DualScreenMode.OFF -> DualScreenMode.AUTO
            DualScreenMode.AUTO,
            DualScreenMode.ON -> DualScreenMode.OFF
        }
    }
    return current.copy(dualScreenMode = nextMode)
}

internal fun swapDualScreenRoleSettings(current: AppSettings): AppSettings =
    current.copy(dualScreenRole = current.dualScreenRole.toggled())
