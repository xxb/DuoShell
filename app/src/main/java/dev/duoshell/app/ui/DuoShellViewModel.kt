/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoshell.app.deck.DeckLayoutConfig
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.deck.MacroSpec
import dev.duoshell.app.deck.T9SymbolCategory
import dev.duoshell.app.settings.AppSettingsRepository
import dev.duoshell.app.settings.BackgroundPowerMode
import dev.duoshell.app.ssh.CredentialVault
import dev.duoshell.app.ssh.HerdrBoardSnapshot
import dev.duoshell.app.ssh.HostProfile
import dev.duoshell.app.ssh.HostSecret
import dev.duoshell.app.ssh.ShellSession
import dev.duoshell.app.ssh.SshBackgroundKeepAlivePolicy
import dev.duoshell.app.ui.components.BookDocument
import dev.duoshell.app.ui.components.EnglishBubbleUiState
import dev.duoshell.app.ui.components.FlickDirection
import dev.duoshell.app.ui.components.ModifierIndicatorState
import dev.duoshell.app.ui.components.QuickShelfEntry
import dev.duoshell.app.ui.components.QuickShelfEntryKind
import dev.duoshell.app.ui.components.QuickShelfLogic
import dev.duoshell.app.ui.components.ResolvedTerminalFontSize
import dev.duoshell.app.ui.components.applyActiveTerminalFontSizeUpdate
import dev.duoshell.app.ui.components.stepActiveTerminalFontSize
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

internal class ClipboardCopyCoordinator(
    private val dispatchOnMain: (() -> Unit) -> Unit,
    private val writeSystemClipboard: (String) -> Unit,
    private val isHiddenPromptActive: () -> Boolean,
    private val onRecordInShelf: (text: String, isHiddenPrompt: Boolean) -> Unit,
    private val onWarn: (message: String, error: Throwable?) -> Unit
) {
    fun copy(text: String, recordInShelf: Boolean = true) {
        val hiddenAtCall = runCatching { isHiddenPromptActive() }
            .onFailure { onWarn("Failed to check hidden prompt state before clipboard dispatch", it) }
            .getOrDefault(true)
        runCatching {
            dispatchOnMain {
                executeOnMainThread(
                    text = text,
                    recordInShelf = recordInShelf,
                    hiddenAtCall = hiddenAtCall
                )
            }
        }.onFailure { error ->
            onWarn("Failed to dispatch clipboard update to main thread (length=${text.length})", error)
        }
    }

    private fun executeOnMainThread(text: String, recordInShelf: Boolean, hiddenAtCall: Boolean) {
        runCatching {
            writeSystemClipboard(text)
        }.onFailure { error ->
            onWarn("ClipboardManager.setPrimaryClip failed (length=${text.length})", error)
        }
        if (!recordInShelf) return
        val hiddenAtMain = runCatching { isHiddenPromptActive() }
            .onFailure { onWarn("Failed to check hidden prompt state on main thread", it) }
            .getOrDefault(true)
        val isHiddenPrompt = hiddenAtCall || hiddenAtMain
        if (QuickShelfLogic.shouldRecordClipboardText(text, isPasswordPromptActive = isHiddenPrompt)) {
            runCatching {
                onRecordInShelf(text, isHiddenPrompt)
            }.onFailure { error ->
                onWarn("Failed to record clipboard item in QuickShelf (length=${text.length})", error)
            }
        }
    }
}

internal fun recordClipboardAndShelfFlows(
    recentClipboardItems: MutableStateFlow<List<String>>,
    quickShelfEntries: MutableStateFlow<List<QuickShelfEntry>>,
    text: String,
    isHiddenPrompt: Boolean
) {
    if (!QuickShelfLogic.shouldRecordClipboardText(text, isPasswordPromptActive = isHiddenPrompt)) {
        return
    }
    recentClipboardItems.update { existing ->
        QuickShelfLogic.recordClipboardText(
            existing = existing,
            text = text,
            isPasswordPromptActive = isHiddenPrompt
        )
    }
    quickShelfEntries.update { existing ->
        QuickShelfLogic.recordShelfEntry(
            existing = existing,
            text = text,
            kind = QuickShelfEntryKind.CLIPBOARD,
            isPasswordPromptActive = isHiddenPrompt
        )
    }
}

/**
 * Thin Activity-scoped facade delegating shared terminal, IME, settings, and session operations
 * to the process-scoped [DuoShellRuntime].
 */
@Suppress("TooManyFunctions")
class DuoShellViewModel(application: Application) : AndroidViewModel(application) {

    val runtime: DuoShellRuntime = DuoShellRuntime.getInstance(application)

    val settingsRepo: AppSettingsRepository
        get() = runtime.settingsRepo

    val credentialVault: CredentialVault
        get() = runtime.credentialVault

    val deckLayout: StateFlow<DeckLayoutConfig?>
        get() = runtime.deckLayout

    val imeSnapshot: StateFlow<LiteEngineSnapshot>
        get() = runtime.imeSnapshot

    val modifierState: StateFlow<ModifierIndicatorState>
        get() = runtime.modifierState

    val englishBubbleState: StateFlow<EnglishBubbleUiState>
        get() = runtime.englishBubbleState

    val recentUploadedPaths: StateFlow<List<String>>
        get() = runtime.recentUploadedPaths

    val recentClipboardItems: StateFlow<List<String>>
        get() = runtime.recentClipboardItems

    val quickShelfEntries: StateFlow<List<QuickShelfEntry>>
        get() = runtime.quickShelfEntries

    val bookReaderDocument: StateFlow<BookDocument?>
        get() = runtime.bookReaderDocument

    val bookReaderFontSizeSp: StateFlow<Float>
        get() = runtime.bookReaderFontSizeSp

    val bookReaderHideProcess: StateFlow<Boolean>
        get() = runtime.bookReaderHideProcess

    val bookReaderRefreshing: StateFlow<Boolean>
        get() = runtime.bookReaderRefreshing

    val bookReaderOpenGeneration: StateFlow<Long>
        get() = runtime.bookReaderOpenGeneration

    val stopVoiceRequests: SharedFlow<Unit>
        get() = runtime.stopVoiceRequests

    val remoteFileDownloadState: StateFlow<RemoteFileDownloadState?>
        get() = runtime.remoteFileDownloadState

    fun activeSession(): ShellSession? = runtime.activeSession()

    fun connectProfile(profile: HostProfile) = runtime.connectProfile(profile)

    fun saveAndConnectHost(profile: HostProfile, secret: HostSecret, connectNow: Boolean): Boolean =
        runtime.saveAndConnectHost(profile, secret, connectNow)

    fun onAppForegroundChanged(inForeground: Boolean) = runtime.onAppForegroundChanged(inForeground)

    fun onForegroundWake() = runtime.onForegroundWake()

    fun pasteFromClipboard() = runtime.pasteFromClipboard()

    fun copyToSystemClipboard(text: String, recordInShelf: Boolean = true) =
        runtime.copyToSystemClipboard(text, recordInShelf)

    fun openActiveTerminalBookReader() = runtime.openActiveTerminalBookReader()

    fun refreshActiveTerminalBookReader() = runtime.refreshActiveTerminalBookReader()

    fun dismissBookReader() = runtime.dismissBookReader()

    fun setBookReaderFontSizeSp(sizeSp: Float) = runtime.setBookReaderFontSizeSp(sizeSp)

    fun toggleBookReaderHideProcess() = runtime.toggleBookReaderHideProcess()

    fun onSketchUploaded(session: ShellSession, path: String) = runtime.onSketchUploaded(session, path)

    fun commitVoiceSpeech(speechText: String) = runtime.commitVoiceSpeech(speechText)

    fun triggerMacro(macro: MacroSpec) = runtime.triggerMacro(macro)

    fun toggleFnLayer() = runtime.toggleFnLayer()

    fun selectT9SymbolCategory(category: T9SymbolCategory) = runtime.selectT9SymbolCategory(category)

    fun selectImeCandidate(index: Int) = runtime.selectImeCandidate(index)

    fun nextImeCandidatePage(): Boolean = runtime.nextImeCandidatePage()

    fun prevImeCandidatePage(): Boolean = runtime.prevImeCandidatePage()

    fun toggleImeCandidateExpanded(): Boolean = runtime.toggleImeCandidateExpanded()

    fun collapseImeCandidateExpanded() = runtime.collapseImeCandidateExpanded()

    fun updateCandidateRowWidthBudget(collapsedMaxUnits: Float? = null, expandedMaxUnits: Float? = null) =
        runtime.updateCandidateRowWidthBudget(collapsedMaxUnits, expandedMaxUnits)

    fun backspaceImePreEdit(): Boolean = runtime.backspaceImePreEdit()

    fun setHardwareCtrlHeld(held: Boolean) = runtime.setHardwareCtrlHeld(held)

    fun handleGamepadImeAction(action: dev.duoshell.app.input.GamepadTerminalAction): Boolean =
        runtime.handleGamepadImeAction(action)

    fun switchImeToEnglishFromGamepad(clearPasswordPrompt: Boolean = false) =
        runtime.switchImeToEnglishFromGamepad(clearPasswordPrompt)

    fun stepTerminalFontSize(deltaSp: Float): Float {
        val currentSp = settingsRepo.settings.value.terminalFontSizeSp
        val nextSp = (currentSp + deltaSp).coerceIn(10f, 24f)
        if (kotlin.math.abs(nextSp - currentSp) >= 0.01f) {
            settingsRepo.update { cur ->
                cur.copy(terminalFontSizeSp = (cur.terminalFontSizeSp + deltaSp).coerceIn(10f, 24f))
            }
        }
        return nextSp
    }

    internal fun updateActiveTerminalFontSize(
        nextSp: Float,
        focusedHerdrTerminal: String?,
        boardSnapshot: HerdrBoardSnapshot?
    ): ResolvedTerminalFontSize {
        var resolved = ResolvedTerminalFontSize(nextSp.coerceIn(10f, 24f), isBoardLocked = false)
        settingsRepo.update { cur ->
            val (updated, effective) = applyActiveTerminalFontSizeUpdate(
                current = cur,
                nextSp = nextSp,
                focusedHerdrTerminal = focusedHerdrTerminal,
                boardSnapshot = boardSnapshot
            )
            resolved = effective
            updated
        }
        return resolved
    }

    internal fun stepActiveTerminalFontSize(
        deltaSp: Float,
        focusedHerdrTerminal: String?,
        boardSnapshot: HerdrBoardSnapshot?
    ): ResolvedTerminalFontSize {
        var resolved = ResolvedTerminalFontSize(settingsRepo.settings.value.terminalFontSizeSp, isBoardLocked = false)
        settingsRepo.update { cur ->
            val (updated, effective) = stepActiveTerminalFontSize(
                current = cur,
                deltaSp = deltaSp,
                focusedHerdrTerminal = focusedHerdrTerminal,
                boardSnapshot = boardSnapshot
            )
            resolved = effective
            updated
        }
        return resolved
    }

    fun clearImePreEdit() = runtime.clearImePreEdit()

    fun selectImeSyllableFilter(syllable: String?): Boolean = runtime.selectImeSyllableFilter(syllable)

    fun unlockImeSyllablesFrom(index: Int): Boolean = runtime.unlockImeSyllablesFrom(index)

    fun toggleChineseVariant() = runtime.toggleChineseVariant()

    fun toggleChineseScheme() = runtime.toggleChineseScheme()

    fun updateActiveInputScenario(scenario: dev.duoshell.app.settings.DeckInputScenario) =
        runtime.updateActiveInputScenario(scenario)

    fun toggleScenarioT9(scenario: dev.duoshell.app.settings.DeckInputScenario) = runtime.toggleScenarioT9(scenario)

    fun onKeyDown(spec: KeySpec, pressToken: Any? = null) = runtime.onKeyDown(spec, pressToken)

    fun onKeyUp(spec: KeySpec, cancelled: Boolean = false, pressToken: Any? = null) =
        runtime.onKeyUp(spec, cancelled, pressToken)

    fun onKeyRepeat(spec: KeySpec, pressToken: Any? = null) = runtime.onKeyRepeat(spec, pressToken)

    fun onKeySwipeUpAdjust(spec: KeySpec, pressToken: Any? = null) = runtime.onKeySwipeUpAdjust(spec, pressToken)

    fun onKeyFlickPreviewChanged(spec: KeySpec, direction: FlickDirection?, pressToken: Any? = null) =
        runtime.onKeyFlickPreviewChanged(spec, direction, pressToken)

    fun onKeyFlick(spec: KeySpec, direction: FlickDirection, pressToken: Any? = null) =
        runtime.onKeyFlick(spec, direction, pressToken)

    fun onTrackpadVertical(scrollUp: Boolean, fastPage: Boolean) = runtime.onTrackpadVertical(scrollUp, fastPage)

    fun isActiveTerminalRemoteWheel(): Boolean = runtime.isActiveTerminalRemoteWheel()

    fun onAnalogStickScroll(scrollUp: Boolean, steps: Int) = runtime.onAnalogStickScroll(scrollUp, steps)

    fun onTrackpadHorizontal(moveRight: Boolean) = runtime.onTrackpadHorizontal(moveRight)

    fun cancelPendingDeferredKey(spec: KeySpec, pressToken: Any? = null): Boolean =
        runtime.cancelPendingDeferredKey(spec, pressToken)

    fun injectQuickShelfText(text: String, pressEnter: Boolean = false) = runtime.injectQuickShelfText(text, pressEnter)

    fun sendQuickShelfControlBytes(bytes: ByteArray) = runtime.sendQuickShelfControlBytes(bytes)

    fun clearActiveTerminalScreen() = runtime.clearActiveTerminalScreen()

    fun onTerminalDirectInput(session: ShellSession, bytes: ByteArray) = runtime.onTerminalDirectInput(session, bytes)

    fun setEffectiveTerminalEinkOverride(profile: Pair<Boolean, Boolean>?) =
        runtime.setEffectiveTerminalEinkOverride(profile)

    fun beginRemoteDownloadSavePicker(requestId: Long): CreateDocumentRequest? =
        runtime.beginRemoteDownloadSavePicker(requestId)

    fun onRemoteDownloadPickerLaunchFailed(requestId: Long) = runtime.onRemoteDownloadPickerLaunchFailed(requestId)

    fun onRemoteDownloadDestinationPicked(requestId: Long, uri: Uri?) =
        runtime.onRemoteDownloadDestinationPicked(requestId, uri)

    fun cleanupOrphanedDownloadUri(uri: Uri) = runtime.cleanupOrphanedDownloadUri(uri)

    fun retryRemoteDownloadInspect(requestId: Long) = runtime.retryRemoteDownloadInspect(requestId)

    fun onRemoteDownloadOpenResult(requestId: Long, opened: Boolean) =
        runtime.onRemoteDownloadOpenResult(requestId, opened)

    fun cancelOrDismissRemoteDownload() = runtime.cancelOrDismissRemoteDownload()
}

internal fun BackgroundPowerMode.toSshKeepAlivePolicy(): SshBackgroundKeepAlivePolicy = when (this) {
    BackgroundPowerMode.BALANCED -> SshBackgroundKeepAlivePolicy.BALANCED
    BackgroundPowerMode.POWER_SAVER -> SshBackgroundKeepAlivePolicy.POWER_SAVER
    BackgroundPowerMode.LONG_KEEPALIVE -> SshBackgroundKeepAlivePolicy.LONG_KEEPALIVE
}
