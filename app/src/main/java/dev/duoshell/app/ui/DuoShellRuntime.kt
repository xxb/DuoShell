/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import dev.duoime.engine.lite.EnglishLexicon
import dev.duoime.engine.lite.LiteBundledResources
import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoime.engine.lite.LiteLocalEngine
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoime.engine.lite.LocalChineseInputEngine
import dev.duoime.engine.lite.UserLearningStore
import dev.duoshell.app.deck.DeckLayoutConfig
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.deck.MacroSpec
import dev.duoshell.app.deck.T9SymbolCategory
import dev.duoshell.app.platform.asDeckAssetTextReader
import dev.duoshell.app.settings.AppSettingsRepository
import dev.duoshell.app.settings.DeckInputScenario
import dev.duoshell.app.settings.resolveActiveInputScenario
import dev.duoshell.app.settings.supportsT9
import dev.duoshell.app.ssh.AntigravityMicBridge
import dev.duoshell.app.ssh.AntigravityMicConfig
import dev.duoshell.app.ssh.CredentialVault
import dev.duoshell.app.ssh.HostProfile
import dev.duoshell.app.ssh.HostSecret
import dev.duoshell.app.ssh.ShellSession
import dev.duoshell.app.ssh.SshSessionManager
import dev.duoshell.app.ssh.TerminalEnvProfileStore
import dev.duoshell.app.ssh.deleteSafDocumentBestEffort
import dev.duoshell.app.ssh.prependRecentPath
import dev.duoshell.app.ui.components.BOOK_READER_DEFAULT_FONT_SP
import dev.duoshell.app.ui.components.BOOK_READER_MAX_FONT_SP
import dev.duoshell.app.ui.components.BOOK_READER_MIN_FONT_SP
import dev.duoshell.app.ui.components.BookDocument
import dev.duoshell.app.ui.components.BookReaderLoadCoordinator
import dev.duoshell.app.ui.components.BookReaderLoader
import dev.duoshell.app.ui.components.EinkPoetryCatalog
import dev.duoshell.app.ui.components.EnglishBubbleUiState
import dev.duoshell.app.ui.components.FlickDirection
import dev.duoshell.app.ui.components.ModifierIndicatorState
import dev.duoshell.app.ui.components.QuickShelfEntry
import dev.duoshell.app.ui.components.QuickShelfEntryKind
import dev.duoshell.app.ui.components.QuickShelfLogic
import dev.duoshell.terminal.TerminalEmulator
import dev.duoshell.terminal.TerminalPaletteRegistry
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val RUNTIME_CLIPBOARD_LOG_TAG = "DuoShellClipboard"

/**
 * Process-scoped runtime owning shared settings, credentials, offline IME engine, modifier state,
 * terminal reader state, quick shelf, and input dispatching across configuration changes and displays.
 */
@Suppress("TooManyFunctions")
class DuoShellRuntime internal constructor(private val app: Application) {

    private val runtimeScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val settingsRepo = AppSettingsRepository(app)
    val credentialVault = CredentialVault(app)

    private val _deckLayout = MutableStateFlow<DeckLayoutConfig?>(null)
    val deckLayout: StateFlow<DeckLayoutConfig?> = _deckLayout.asStateFlow()

    private val _imeSnapshot = MutableStateFlow(LiteEngineSnapshot())
    val imeSnapshot: StateFlow<LiteEngineSnapshot> = _imeSnapshot.asStateFlow()

    private val _modifierState = MutableStateFlow(ModifierIndicatorState())
    val modifierState: StateFlow<ModifierIndicatorState> = _modifierState.asStateFlow()

    private val _englishBubbleState = MutableStateFlow(EnglishBubbleUiState())
    val englishBubbleState: StateFlow<EnglishBubbleUiState> = _englishBubbleState.asStateFlow()

    private val _recentUploadedPaths = MutableStateFlow<List<String>>(emptyList())
    val recentUploadedPaths: StateFlow<List<String>> = _recentUploadedPaths.asStateFlow()

    private val _recentClipboardItems = MutableStateFlow<List<String>>(emptyList())
    val recentClipboardItems: StateFlow<List<String>> = _recentClipboardItems.asStateFlow()

    private val _quickShelfEntries = MutableStateFlow<List<QuickShelfEntry>>(emptyList())
    val quickShelfEntries: StateFlow<List<QuickShelfEntry>> = _quickShelfEntries.asStateFlow()

    private val _bookReaderDocument = MutableStateFlow<BookDocument?>(null)
    val bookReaderDocument: StateFlow<BookDocument?> = _bookReaderDocument.asStateFlow()

    private val _bookReaderFontSizeSp = MutableStateFlow(BOOK_READER_DEFAULT_FONT_SP)
    val bookReaderFontSizeSp: StateFlow<Float> = _bookReaderFontSizeSp.asStateFlow()

    private val _bookReaderHideProcess = MutableStateFlow(false)
    val bookReaderHideProcess: StateFlow<Boolean> = _bookReaderHideProcess.asStateFlow()

    private val _bookReaderRefreshing = MutableStateFlow(false)
    val bookReaderRefreshing: StateFlow<Boolean> = _bookReaderRefreshing.asStateFlow()

    private val secondaryTerminalEinkOverride = MutableStateFlow<Pair<Boolean, Boolean>?>(null)

    private val _bookReaderOpenGeneration = MutableStateFlow(0L)
    val bookReaderOpenGeneration: StateFlow<Long> = _bookReaderOpenGeneration.asStateFlow()

    private val bookReaderStateLock = Any()
    private var bookReaderOpSeq = 0L
    private var pendingFreshOpenSeq = 0L
    private var pendingRefreshSeq = 0L

    private val bookReaderCoordinator = BookReaderLoadCoordinator(
        scope = runtimeScope,
        onPublish = ::publishBookReaderDocument
    )

    private val _stopVoiceRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val stopVoiceRequests: SharedFlow<Unit> = _stopVoiceRequests.asSharedFlow()

    private val remoteFileDownloadCoordinator = RemoteFileDownloadCoordinator(
        scope = runtimeScope,
        deps = RemoteFileDownloadDeps(
            activeSessionIdProvider = { SshSessionManager.activeSessionId.value },
            isAppInForegroundProvider = SshSessionManager::isAppInForegroundNow,
            sessionByIdProvider = { id -> SshSessionManager.sessions.value.find { it.id == id } },
            openOutputStream = { target ->
                (target as? SafUriTarget)?.uri?.let { app.contentResolver.openOutputStream(it) }
            },
            deletePartialTarget = { target ->
                val uri = (target as? SafUriTarget)?.uri
                uri != null && deleteSafDocumentBestEffort(app, uri)
            }
        )
    )
    val remoteFileDownloadState: StateFlow<RemoteFileDownloadState?> = remoteFileDownloadCoordinator.state

    private var inputEngine: LiteLocalEngine? = null

    @Volatile
    private var englishLexicon: EnglishLexicon? = null

    @Volatile
    private var activeInputScenario: DeckInputScenario = resolveActiveInputScenario(
        isDualScreenDeck = false,
        isPortraitLayout = false,
        handMode = settingsRepo.settings.value.handMode
    )

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    private val clipboardCopyCoordinator = ClipboardCopyCoordinator(
        dispatchOnMain = ::dispatchToMainThread,
        writeSystemClipboard = { text ->
            val cm = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("DuoShell", text))
        },
        isHiddenPromptActive = { activeSession()?.isHiddenPromptActive == true },
        onRecordInShelf = { text, isHiddenPrompt ->
            recordClipboardAndShelfFlows(
                recentClipboardItems = _recentClipboardItems,
                quickShelfEntries = _quickShelfEntries,
                text = text,
                isHiddenPrompt = isHiddenPrompt
            )
        },
        onWarn = { message, error ->
            Log.w(RUNTIME_CLIPBOARD_LOG_TAG, message, error)
        }
    )

    private val dispatcher = DeckKeyActionDispatcher(
        activeSinkProvider = { activeSession()?.let(::SessionSinkAdapter) },
        inputEngineProvider = { inputEngine },
        preferredChineseSchemeProvider = {
            settingsRepo.settings.value.effectiveChineseInputMode(activeInputScenario)
        },
        swipeUpEnabledProvider = { settingsRepo.settings.value.swipeUpEnabled },
        onToggleChineseScheme = ::toggleChineseScheme,
        onPasteClipboard = ::pasteFromClipboard,
        onStatePublished = { snap, mods ->
            _imeSnapshot.value = snap
            _modifierState.value = mods
        },
        spacebarScrubEnabledProvider = { settingsRepo.settings.value.spacebarCursorScrubEnabled },
        onToggleChineseVariant = ::toggleChineseVariant,
        oneHandedT9EligibleProvider = {
            settingsRepo.settings.value.isT9EnabledForScenario(activeInputScenario)
        },
        chineseQwertySwipeDownEnglishProvider = {
            settingsRepo.settings.value.chineseQwertySwipeDownEnglish
        }
    )

    init {
        configureDispatcherCallbacks()
        val initialSettings = settingsRepo.settings.value
        TerminalEnvProfileStore.update(
            isEink = initialSettings.isEinkTerminalActive(),
            isKaleidoAccent = initialSettings.isKaleidoAccentActive()
        )
        SshSessionManager.ensureInitialized(app, credentialVault)
        AntigravityMicBridge.updateConfigAsync(
            AntigravityMicConfig(
                enabled = initialSettings.remoteMicForwardingEnabled,
                autoExportEnv = initialSettings.remoteMicAutoExportEnv
            )
        )
        startSettingsObservers()
        startActiveSessionObserver()
        loadAssetsAndInputEngine()
    }

    private fun configureDispatcherCallbacks() {
        dispatcher.englishLexiconProvider = { englishLexicon }
        dispatcher.englishKeyBubbleEnabledProvider = { settingsRepo.settings.value.englishKeyBubbleEnabled }
        dispatcher.englishAutocorrectEnabledProvider = { settingsRepo.settings.value.englishAutocorrectEnabled }
        dispatcher.isHiddenPromptActiveProvider = { activeSession()?.isHiddenPromptActive == true }
        dispatcher.onEnglishBubbleStateChanged = { next ->
            _englishBubbleState.value = next
        }
        SshSessionManager.onClipboardCopy = { text ->
            runCatching {
                copyToSystemClipboard(text, recordInShelf = true)
            }.onFailure { error ->
                Log.w(RUNTIME_CLIPBOARD_LOG_TAG, "Unhandled error in clipboard copy callback (length=${text.length})", error)
            }
        }
        SshSessionManager.onFileDownloadRequested = { session, remotePath ->
            remoteFileDownloadCoordinator.onRemoteDownloadSignal(session, remotePath)
        }
    }

    private fun startSettingsObservers() {
        runtimeScope.launch {
            combine(
                settingsRepo.settings.map { s -> s.isEinkTerminalActive() to s.isKaleidoAccentActive() },
                secondaryTerminalEinkOverride
            ) { baseProfile, overrideProfile ->
                overrideProfile ?: baseProfile
            }
                .distinctUntilChanged()
                .collect { (isEink, isKaleido) ->
                    TerminalEnvProfileStore.update(isEink = isEink, isKaleidoAccent = isKaleido)
                }
        }
        runtimeScope.launch {
            settingsRepo.settings
                .map { s -> s.backgroundPowerMode.toSshKeepAlivePolicy() to s.resolveLongKeepAliveTimeoutMs() }
                .distinctUntilChanged()
                .collect { (policy, timeoutMs) ->
                    SshSessionManager.updateBackgroundKeepAlivePolicy(
                        policy = policy,
                        longKeepAliveTimeoutMs = timeoutMs,
                        context = app
                    )
                }
        }
        runtimeScope.launch {
            settingsRepo.settings
                .map { s ->
                    AntigravityMicConfig(
                        enabled = s.remoteMicForwardingEnabled,
                        autoExportEnv = s.remoteMicAutoExportEnv
                    )
                }
                .distinctUntilChanged()
                .collect { micConfig ->
                    AntigravityMicBridge.updateConfigAsync(micConfig)
                }
        }
    }

    private fun startActiveSessionObserver() {
        runtimeScope.launch {
            combine(
                SshSessionManager.activeSessionId,
                SshSessionManager.sessions
            ) { id, list ->
                list.find { it.id == id } ?: list.firstOrNull()
            }.distinctUntilChanged { a, b ->
                a?.id == b?.id && a?.emulator === b?.emulator
            }.collectLatest { session ->
                dispatcher.onActiveSessionChanged()
                session?.emulator?.renderVersion?.drop(1)?.collect {
                    dispatcher.onActiveEmulatorRendered(session.emulator)
                }
            }
        }
    }

    private fun loadAssetsAndInputEngine() {
        runtimeScope.launch {
            val layout = withContext(Dispatchers.IO) {
                DeckLayoutConfig.load(app.asDeckAssetTextReader())
            }
            _deckLayout.value = layout

            val currentSettings = settingsRepo.settings.value
            val (engine, loadedEnglishLexicon) = withContext(Dispatchers.IO) {
                val bundle = LiteBundledResources.defaultBundle()
                EinkPoetryCatalog.installConverter(bundle.chineseConverter)
                val learnFile = File(app.filesDir, "user_pinyin_freq.json")
                val learnStore = UserLearningStore(learnFile, Dispatchers.IO.asExecutor())
                val chineseEngine = LocalChineseInputEngine(
                    dictionary = bundle.pinyinDictionary,
                    converter = bundle.chineseConverter,
                    learningStore = learnStore,
                    initialMode = LiteSchemaMode.ENGLISH,
                    initialVariant = currentSettings.chineseVariant,
                    defaultChineseMode = currentSettings.effectiveChineseInputMode(activeInputScenario),
                    initialCompactSingleRowPaging = false,
                    englishLexicon = bundle.englishLexicon
                )
                chineseEngine to bundle.englishLexicon
            }
            englishLexicon = loadedEnglishLexicon
            inputEngine = engine
            dispatcher.syncState()

            settingsRepo.settings.collect { s ->
                val eng = inputEngine ?: return@collect
                eng.setChineseVariant(s.chineseVariant)
                eng.setCompactSingleRowPaging(false)
                val prevMode = eng.snapshot.mode
                val targetChineseMode = s.effectiveChineseInputMode(activeInputScenario)
                if (prevMode != LiteSchemaMode.ENGLISH && prevMode != targetChineseMode) {
                    eng.setMode(targetChineseMode)
                    dispatcher.resetLanguageLayerState()
                } else {
                    dispatcher.syncState()
                }
            }
        }
    }

    private fun publishBookReaderDocument(doc: BookDocument?) {
        if (doc != null) {
            val shouldInitCompact = synchronized(bookReaderStateLock) {
                val isFresh = pendingFreshOpenSeq != 0L && pendingFreshOpenSeq == bookReaderOpSeq
                pendingFreshOpenSeq = 0L
                pendingRefreshSeq = 0L
                isFresh
            }
            if (shouldInitCompact) {
                _bookReaderHideProcess.value = doc.defaultCompactMode
                _bookReaderOpenGeneration.value += 1L
            }
        } else {
            synchronized(bookReaderStateLock) {
                pendingFreshOpenSeq = 0L
                pendingRefreshSeq = 0L
            }
        }
        _bookReaderRefreshing.value = false
        _bookReaderDocument.value = doc
    }

    fun activeSession(): ShellSession? {
        val id = SshSessionManager.activeSessionId.value
        return SshSessionManager.sessions.value.find { it.id == id }
            ?: SshSessionManager.sessions.value.firstOrNull()
    }

    fun connectProfile(profile: HostProfile) {
        val secret = credentialVault.getSecret(profile.id)
        SshSessionManager.connectHost(app, profile, secret)
    }

    fun saveAndConnectHost(profile: HostProfile, secret: HostSecret, connectNow: Boolean): Boolean {
        if (!credentialVault.saveHost(profile, secret)) {
            return false
        }
        if (connectNow) {
            SshSessionManager.connectHost(app, profile, secret)
        }
        return true
    }

    fun onAppForegroundChanged(inForeground: Boolean) {
        SshSessionManager.onAppForegroundChanged(app, inForeground)
        if (inForeground) {
            SshSessionManager.reconnectAbnormalSessionsOnWake(app)
        } else {
            _stopVoiceRequests.tryEmit(Unit)
        }
    }

    fun onForegroundWake() {
        SshSessionManager.reconnectAbnormalSessionsOnWake(app)
    }

    fun pasteFromClipboard() {
        dispatcher.flushPendingDeferredTaps()
        dispatcher.resetAsciiTokenBypass()
        val cm = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = cm.primaryClip?.getItemAt(0)?.coerceToText(app)?.toString()
        if (!text.isNullOrEmpty()) {
            val session = activeSession()
            if (session != null) {
                dispatcher.injectExternalPaste(SessionSinkAdapter(session), text)
            } else {
                inputEngine?.clearPreEdit()
                dispatcher.syncState()
            }
        }
    }

    private fun dispatchToMainThread(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            val posted = mainHandler.post(action)
            if (!posted) {
                Log.w(RUNTIME_CLIPBOARD_LOG_TAG, "Main thread handler rejected clipboard copy task")
            }
        }
    }

    fun copyToSystemClipboard(text: String, recordInShelf: Boolean = true) {
        clipboardCopyCoordinator.copy(text = text, recordInShelf = recordInShelf)
    }

    fun openActiveTerminalBookReader() {
        submitBookReaderLoad(isFreshOpen = true)
    }

    fun refreshActiveTerminalBookReader() {
        submitBookReaderLoad(isFreshOpen = false)
    }

    fun dismissBookReader() {
        synchronized(bookReaderStateLock) {
            ++bookReaderOpSeq
            pendingFreshOpenSeq = 0L
            pendingRefreshSeq = 0L
        }
        _bookReaderRefreshing.value = false
        bookReaderCoordinator.dismiss()
    }

    fun setBookReaderFontSizeSp(sizeSp: Float) {
        _bookReaderFontSizeSp.value = sizeSp.coerceIn(BOOK_READER_MIN_FONT_SP, BOOK_READER_MAX_FONT_SP)
    }

    fun toggleBookReaderHideProcess() {
        _bookReaderHideProcess.update { !it }
    }

    private fun submitBookReaderLoad(isFreshOpen: Boolean) {
        val session = activeSession() ?: return
        if (session.isHiddenPromptActive) return
        val palette = TerminalPaletteRegistry.specFor(settingsRepo.settings.value.effectiveTerminalPaletteId())
        val opSeq = synchronized(bookReaderStateLock) {
            val seq = ++bookReaderOpSeq
            if (isFreshOpen) {
                pendingFreshOpenSeq = seq
                pendingRefreshSeq = 0L
            } else {
                pendingFreshOpenSeq = 0L
                pendingRefreshSeq = seq
            }
            seq
        }
        _bookReaderRefreshing.value = !isFreshOpen
        bookReaderCoordinator.submit(
            loader = {
                try {
                    BookReaderLoader.loadForSession(session, palette)
                } catch (ce: CancellationException) {
                    clearPendingRefreshIfMatches(opSeq)
                    throw ce
                } catch (t: Throwable) {
                    clearPendingRefreshIfMatches(opSeq)
                    throw t
                }
            },
            canPublish = {
                val allowed = activeSession()?.id == session.id && !session.isHiddenPromptActive
                if (!allowed) {
                    clearPendingRefreshIfMatches(opSeq)
                }
                allowed
            }
        )
    }

    private fun clearPendingRefreshIfMatches(opSeq: Long) {
        val cleared = synchronized(bookReaderStateLock) {
            if (pendingRefreshSeq == opSeq) {
                pendingRefreshSeq = 0L
                true
            } else {
                false
            }
        }
        if (cleared) {
            _bookReaderRefreshing.value = false
        }
    }

    fun onSketchUploaded(session: ShellSession, path: String) {
        _recentUploadedPaths.value = prependRecentPath(_recentUploadedPaths.value, path)
        _quickShelfEntries.value = QuickShelfLogic.recordShelfEntry(
            existing = _quickShelfEntries.value,
            text = path,
            kind = QuickShelfEntryKind.PATH,
            isPasswordPromptActive = false
        )
        copyToSystemClipboard(path, recordInShelf = false)
        val pasted = "$path "
        if (activeSession()?.id == session.id) {
            dispatcher.injectExternalPaste(SessionSinkAdapter(session), pasted)
        } else {
            session.sendBytes(session.emulator.encodePaste(pasted))
        }
    }

    fun commitVoiceSpeech(speechText: String) {
        if (speechText.isBlank()) return
        dispatcher.flushPendingDeferredTaps()
        dispatcher.resetAsciiTokenBypass()
        dispatcher.resetEnglishAssist()
        activeSession()?.let { session ->
            session.sendText(speechText)
            dispatcher.onExternalTextSent(SessionSinkAdapter(session), speechText)
        }
    }

    fun triggerMacro(macro: MacroSpec) = dispatcher.triggerMacro(macro)

    fun toggleFnLayer() = dispatcher.toggleFnLayer()

    fun selectT9SymbolCategory(category: T9SymbolCategory) = dispatcher.selectT9SymbolCategory(category)

    fun selectImeCandidate(index: Int) = dispatcher.selectImeCandidate(index)

    fun nextImeCandidatePage(): Boolean = dispatcher.nextImeCandidatePage()

    fun prevImeCandidatePage(): Boolean = dispatcher.prevImeCandidatePage()

    fun toggleImeCandidateExpanded(): Boolean = dispatcher.toggleImeCandidateExpanded()

    fun collapseImeCandidateExpanded() = dispatcher.collapseImeCandidateExpanded()

    fun updateCandidateRowWidthBudget(collapsedMaxUnits: Float? = null, expandedMaxUnits: Float? = null) =
        dispatcher.updateCandidateRowWidthBudget(collapsedMaxUnits, expandedMaxUnits)

    fun backspaceImePreEdit(): Boolean = dispatcher.backspaceImePreEdit()

    fun setHardwareCtrlHeld(held: Boolean) = dispatcher.setHardwareCtrlHeld(held)

    fun handleGamepadImeAction(action: dev.duoshell.app.input.GamepadTerminalAction): Boolean =
        dispatcher.handleGamepadImeAction(action)

    fun switchImeToEnglishFromGamepad(clearPasswordPrompt: Boolean = false) =
        dispatcher.switchImeToEnglishFromGamepad(clearPasswordPrompt)

    fun clearImePreEdit() = dispatcher.clearPreEdit()

    fun selectImeSyllableFilter(syllable: String?): Boolean = dispatcher.selectImeSyllableFilter(syllable)

    fun unlockImeSyllablesFrom(index: Int): Boolean = dispatcher.unlockImeSyllablesFrom(index)

    fun toggleChineseVariant() {
        dispatcher.flushPendingDeferredTaps()
        val eng = inputEngine ?: return
        val next = eng.toggleChineseVariant()
        settingsRepo.update { it.copy(chineseVariant = next) }
        dispatcher.resetLanguageLayerState()
    }

    fun updateActiveInputScenario(scenario: DeckInputScenario) {
        if (activeInputScenario == scenario) return
        activeInputScenario = scenario
        val eng = inputEngine ?: return
        if (eng.snapshot.mode != LiteSchemaMode.ENGLISH) {
            eng.setMode(settingsRepo.settings.value.effectiveChineseInputMode(scenario))
            dispatcher.resetLanguageLayerState()
        } else {
            dispatcher.syncState()
        }
    }

    fun toggleScenarioT9(scenario: DeckInputScenario) {
        if (!scenario.supportsT9) return
        dispatcher.flushPendingDeferredTaps()
        val cur = settingsRepo.settings.value
        val nextT9 = !cur.isT9EnabledForScenario(scenario)
        settingsRepo.update { it.withT9EnabledForScenario(scenario, nextT9) }
        val eng = inputEngine ?: return
        if (scenario == activeInputScenario && eng.snapshot.mode != LiteSchemaMode.ENGLISH) {
            eng.setMode(settingsRepo.settings.value.effectiveChineseInputMode(scenario))
            dispatcher.resetLanguageLayerState()
        } else {
            dispatcher.syncState()
        }
    }

    fun toggleChineseScheme() {
        dispatcher.flushPendingDeferredTaps()
        val scenario = activeInputScenario
        val cur = settingsRepo.settings.value
        if (scenario.supportsT9) {
            val nextT9 = !cur.isT9EnabledForScenario(scenario)
            settingsRepo.update { it.withT9EnabledForScenario(scenario, nextT9) }
        } else {
            val nextScheme = if (cur.preferredChineseScheme == LiteSchemaMode.QUANPIN) {
                LiteSchemaMode.XIAOHE_SHUANGPIN
            } else {
                LiteSchemaMode.QUANPIN
            }
            settingsRepo.update { it.copy(preferredChineseScheme = nextScheme) }
        }
        val eng = inputEngine ?: return
        eng.setMode(settingsRepo.settings.value.effectiveChineseInputMode(scenario))
        dispatcher.resetLanguageLayerState()
    }

    fun onKeyDown(spec: KeySpec, pressToken: Any? = null) = dispatcher.onKeyDown(spec, pressToken)

    fun onKeyUp(spec: KeySpec, cancelled: Boolean = false, pressToken: Any? = null) =
        dispatcher.onKeyUp(spec, cancelled, pressToken)

    fun onKeyRepeat(spec: KeySpec, pressToken: Any? = null) = dispatcher.onKeyRepeat(spec, pressToken)

    fun onKeySwipeUpAdjust(spec: KeySpec, pressToken: Any? = null) = dispatcher.onKeySwipeUpAdjust(spec, pressToken)

    fun onKeyFlickPreviewChanged(spec: KeySpec, direction: FlickDirection?, pressToken: Any? = null) =
        dispatcher.onKeyFlickPreviewChanged(spec, direction, pressToken)

    fun onKeyFlick(spec: KeySpec, direction: FlickDirection, pressToken: Any? = null) =
        dispatcher.onKeyFlick(spec, direction, pressToken)

    fun onTrackpadVertical(scrollUp: Boolean, fastPage: Boolean) = dispatcher.onTrackpadVertical(scrollUp, fastPage)

    fun isActiveTerminalRemoteWheel(): Boolean = dispatcher.isActiveTerminalRemoteWheel()

    fun onAnalogStickScroll(scrollUp: Boolean, steps: Int) = dispatcher.onAnalogStickScroll(scrollUp, steps)

    fun onTrackpadHorizontal(moveRight: Boolean) = dispatcher.onTrackpadHorizontal(moveRight)

    fun cancelPendingDeferredKey(spec: KeySpec, pressToken: Any? = null): Boolean =
        dispatcher.cancelPendingDeferredKey(spec, pressToken)

    fun injectQuickShelfText(text: String, pressEnter: Boolean = false) {
        val session = activeSession() ?: return
        dispatcher.injectQuickCommand(SessionSinkAdapter(session), text, pressEnter)
    }

    fun sendQuickShelfControlBytes(bytes: ByteArray) {
        val session = activeSession() ?: return
        dispatcher.sendQuickControlBytes(SessionSinkAdapter(session), bytes)
    }

    fun clearActiveTerminalScreen() {
        dispatcher.clearActiveTerminalScreen()
    }

    fun onTerminalDirectInput(session: ShellSession, bytes: ByteArray) {
        dispatcher.onTerminalDirectInput(SessionSinkAdapter(session), bytes)
    }

    fun setEffectiveTerminalEinkOverride(profile: Pair<Boolean, Boolean>?) {
        secondaryTerminalEinkOverride.value = profile
    }

    fun beginRemoteDownloadSavePicker(requestId: Long): CreateDocumentRequest? =
        remoteFileDownloadCoordinator.beginSavePicker(requestId)

    fun onRemoteDownloadPickerLaunchFailed(requestId: Long) =
        remoteFileDownloadCoordinator.onSavePickerLaunchFailed(requestId)

    fun onRemoteDownloadDestinationPicked(requestId: Long, uri: Uri?) =
        remoteFileDownloadCoordinator.onSaveDestinationPicked(requestId, uri?.let(::SafUriTarget))

    fun cleanupOrphanedDownloadUri(uri: Uri) = remoteFileDownloadCoordinator.cleanupOrphanedTarget(SafUriTarget(uri))

    fun retryRemoteDownloadInspect(requestId: Long) = remoteFileDownloadCoordinator.retryInspect(requestId)

    fun onRemoteDownloadOpenResult(requestId: Long, opened: Boolean) =
        remoteFileDownloadCoordinator.onOpenDocumentResult(requestId, opened)

    fun cancelOrDismissRemoteDownload() = remoteFileDownloadCoordinator.cancelOrDismiss()

    private class SessionSinkAdapter(private val session: ShellSession) : DeckTerminalSink {
        override val emulator: TerminalEmulator
            get() = session.emulator

        override fun sendBytes(bytes: ByteArray) {
            session.sendBytes(bytes)
        }

        override fun sendText(text: String) {
            session.sendText(text)
        }

        override fun clearScreenAndScrollback() {
            session.clearScreenAndScrollback()
        }
    }

    companion object {
        @Volatile
        private var instance: DuoShellRuntime? = null

        fun getInstance(application: Application): DuoShellRuntime {
            val appContext = application.applicationContext as? Application ?: application
            return instance ?: synchronized(this) {
                instance ?: DuoShellRuntime(appContext).also { instance = it }
            }
        }
    }
}
