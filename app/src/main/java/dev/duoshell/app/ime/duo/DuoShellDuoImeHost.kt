/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ime.duo

import android.content.Context
import android.net.Uri
import dev.duoime.core.model.CandidateNavAction
import dev.duoime.core.model.FeedbackKey
import dev.duoime.core.model.FeedbackZone
import dev.duoime.core.model.FieldKind
import dev.duoime.core.model.GamepadKeymap
import dev.duoime.core.model.KeyboardPrefs
import dev.duoime.core.model.Language
import dev.duoime.core.protocol.ExtensionToolbarButton
import dev.duoime.core.sketch.SketchStatusCode as DuoSketchStatusCode
import dev.duoime.core.voice.VoicePanelState
import dev.duoime.core.voice.VoiceUiAction
import dev.duoime.embed.KeyboardController
import dev.duoime.embed.KeyboardHostCallbacks
import dev.duoime.runtime.DuoImeRuntime
import dev.duoime.runtime.DuoImeRuntimeConfig
import dev.duoime.runtime.KeyboardSessionConfig
import dev.duoime.runtime.PostureSchemeCoordinator
import dev.duoime.runtime.clipboard.ClipboardRecordingPolicy
import dev.duoime.runtime.clipboard.SystemClipboardMonitor
import dev.duoime.runtime.download.DuoImeModelDownloadCapabilities
import dev.duoime.runtime.engine.ActiveEngineRuntime
import dev.duoime.runtime.engine.ActiveEngineStatus
import dev.duoime.runtime.host.DuoImeHostBridges
import dev.duoime.runtime.settings.DuoImeSettings
import dev.duoime.runtime.sketch.SketchBackgroundImporter
import dev.duoime.runtime.voice.AndroidKeystoreSecretStore
import dev.duoime.runtime.voice.DefaultOfflineVoiceCapability
import dev.duoime.runtime.voice.DuoImeVoiceCapabilities
import dev.duoime.runtime.voice.VoiceImeSessionHelper
import dev.duoime.runtime.voice.VoiceSessionCallbacks
import dev.duoime.ui.sketch.SketchBoardState
import dev.duoshell.app.BuildConfig
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.ime.SinkLineTracker
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.terminal.TerminalEmulator
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Composable UI bridge attached while `DuoShellScreen` is mounted so DuoIME key feedback,
 * aurora strikes, idle reset, and settings navigation share DuoShell's single UI state.
 */
data class DuoShellDuoImeUiBridge(
    val onFeedbackKey: (key: FeedbackKey, isRepeat: Boolean) -> Unit,
    val onFlickArmed: (key: FeedbackKey) -> Unit = {},
    val onUserInteraction: () -> Unit,
    val onOpenSettings: () -> Unit
)

/**
 * Returns whether a DuoIME [FeedbackKey] event represents a real physical key strike for
 * `TheaterSignalBus` (excluding repeats, candidate selections, and toolbar taps).
 */
fun shouldRecordDuoImeTheaterStrike(key: FeedbackKey, isRepeat: Boolean): Boolean =
    !isRepeat && key.zone != FeedbackZone.CANDIDATE && key.zone != FeedbackZone.TOOLBAR

/**
 * Maps a DuoIME [FeedbackKey] into a synthetic DuoShell [KeySpec] so DuoShell's unified
 * `KeyFeedbackController` renders matching sound style, band zone, and haptics.
 */
fun feedbackKeyToDuoShellSpec(key: FeedbackKey): KeySpec = when (key.zone) {
    FeedbackZone.ENTER -> KeySpec(
        label = key.label.ifEmpty { "↵" },
        action = "SPECIAL:ENTER",
        style = "enter"
    )
    FeedbackZone.BACKSPACE -> KeySpec(
        label = key.label.ifEmpty { "⌫" },
        action = "SPECIAL:BACKSPACE",
        style = "fn"
    )
    FeedbackZone.SPACE -> KeySpec(label = " ", action = "CHAR: ", style = "alpha")
    FeedbackZone.DIGIT -> {
        val digit = key.label.ifEmpty { "0" }
        KeySpec(label = digit, action = "CHAR:$digit", style = "alpha")
    }
    FeedbackZone.SYMBOL -> {
        val symbol = key.label.ifEmpty { "." }
        KeySpec(label = symbol, action = "CHAR:$symbol", style = "symbol")
    }
    FeedbackZone.LETTER -> {
        val letter = key.label.ifEmpty { "a" }
        KeySpec(label = letter, action = "CHAR:$letter", style = "alpha")
    }
    FeedbackZone.ACTION,
    FeedbackZone.TOOLBAR,
    FeedbackZone.CANDIDATE -> KeySpec(
        label = key.label.ifEmpty { "fn" },
        action = "SPECIAL:TAB",
        style = "fn"
    )
}

/**
 * Callbacks bridging [DuoShellDuoImeHost] with DuoShell's live session, feedback, and UI shell.
 */
data class DuoShellDuoImeHostCallbacks(
    val emulatorProvider: () -> TerminalEmulator?,
    val sendTerminalBytes: (ByteArray) -> Unit,
    val onFeedbackKey: (key: FeedbackKey, isRepeat: Boolean) -> Unit,
    val onFlickArmed: (key: FeedbackKey) -> Unit = {},
    val onUserInteraction: () -> Unit,
    val onOpenSettings: () -> Unit = {}
)

/**
 * Ensures strictly paired `onInputSessionActive` / `onInputSessionIdle` transitions across
 * integrated panel visibility and host Activity foreground state, eliminating duplicate signals
 * on recomposition or redundant idle calls when backgrounding an already-inactive panel.
 */
internal class IntegratedSessionLifecycleGate(
    private val onActive: () -> Unit,
    private val onIdle: () -> Unit
) {
    private val lock = Any()
    private var panelActive: Boolean = false
    private var hostForeground: Boolean = true
    private var activeSignaled: Boolean = false

    fun onPanelActiveChanged(active: Boolean) {
        val transition = synchronized(lock) {
            panelActive = active
            computeTransitionLocked()
        }
        dispatch(transition)
    }

    fun onHostResume() {
        val transition = synchronized(lock) {
            hostForeground = true
            computeTransitionLocked()
        }
        dispatch(transition)
    }

    fun onHostStop() {
        val transition = synchronized(lock) {
            hostForeground = false
            computeTransitionLocked()
        }
        dispatch(transition)
    }

    private fun computeTransitionLocked(): Boolean? {
        val shouldBeActive = panelActive && hostForeground
        if (shouldBeActive == activeSignaled) return null
        activeSignaled = shouldBeActive
        return shouldBeActive
    }

    private fun dispatch(transition: Boolean?) {
        when (transition) {
            true -> onActive()
            false -> onIdle()
            null -> Unit
        }
    }
}

/**
 * `MainActivity`-scoped owner of DuoShell's [DuoImeRuntime], [KeyboardController],
 * [VoiceImeSessionHelper], [SystemClipboardMonitor], resumable model downloaders, and
 * [DuoShellTerminalInputSink].
 *
 * Lives for the full lifetime of `MainActivity` so dual-screen role swaps and `Presentation`
 * window recreations preserve live Rime/Lite state, active pre-edit, and in-flight downloads.
 *
 * **PR-3 Whiteboard Hook**: Supplying [externalWhiteboardBoard] isolates DuoIME's internal
 * handwriting scratchpad (`SketchMode.HANDWRITING`) from DuoShell's unified whiteboard
 * (`SketchMode.WHITEBOARD`) so session resets never wipe the user's whiteboard strokes.
 */
class DuoShellDuoImeHost(
    context: Context,
    hostBridges: DuoImeHostBridges,
    private val callbacks: DuoShellDuoImeHostCallbacks,
    externalWhiteboardBoard: SketchBoardState? = null,
    initialQuickInputs: List<String> = AppSettings.DEFAULT_IME_QUICK_INPUTS
) : AutoCloseable {
    private val appContext: Context = context.applicationContext ?: context
    private val hostScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val engineExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "duoshell-duoime-engine").apply { isDaemon = true }
    }
    private val engineDispatcher = engineExecutor.asCoroutineDispatcher()
    private val closed = AtomicBoolean(false)
    private val migrationAttempted = AtomicBoolean(false)

    private lateinit var runtimeBacking: DuoImeRuntime
    private val secretStore = AndroidKeystoreSecretStore(appContext)
    private val onlineVoiceCapability = DuoShellOnlineVoiceCapability(secretStore)
    private val handwritingDownloader = DuoShellHandwritingDownloadCoordinator(
        appContext = appContext,
        scope = hostScope,
        workspaceProvider = { runtimeBacking.handwritingWorkspace }
    )
    private val voiceDownloader = DuoShellVoiceDownloadCoordinator(
        appContext = appContext,
        scope = hostScope,
        workspaceProvider = { runtimeBacking.voiceWorkspace }
    )

    val runtime: DuoImeRuntime = DuoImeRuntime(
        context = appContext,
        scope = hostScope,
        config = DuoImeRuntimeConfig(
            distributionVersion = BuildConfig.VERSION_NAME,
            hostBridges = hostBridges,
            voiceCapabilities = DuoImeVoiceCapabilities(
                offlineCapability = DefaultOfflineVoiceCapability(appContext),
                onlineCapability = onlineVoiceCapability
            ),
            modelDownloadCapabilities = DuoImeModelDownloadCapabilities(
                handwritingDownloader = handwritingDownloader,
                voiceDownloader = voiceDownloader
            )
        )
    ).also { runtimeBacking = it }

    private val _settings = MutableStateFlow(runtime.settingsStore.load())
    val settings: StateFlow<DuoImeSettings> = _settings.asStateFlow()

    private val modifierLock = Any()
    private var l1Held: Boolean = false
    private var softCtrlLatched: Boolean = false
    private var softCtrlLocked: Boolean = false
    private var quickInputs: List<String> = AppSettings.sanitizeImeQuickInputs(initialQuickInputs)
    private var lastAppliedEngineBackend = _settings.value.engineBackend
    private var lastAppliedCustomSchemaId = _settings.value.customRimeSchemaId

    @Volatile
    private var inputViewActive: Boolean = false

    @Volatile
    private var activeEditorSessionToken: Long = 1L

    @Volatile
    private var uiBridge: DuoShellDuoImeUiBridge? = null

    private val sessionLifecycleGate = IntegratedSessionLifecycleGate(
        onActive = { if (!closed.get()) runtime.onInputSessionActive() },
        onIdle = { if (!closed.get()) runtime.onInputSessionIdle() }
    )

    private val lineTracker = SinkLineTracker()
    private val passwordPromptCoordinator = IntegratedPasswordPromptCoordinator(
        onResetController = { controller.reset() },
        onSwitchToEnglish = { controller.setLanguage(Language.ENGLISH) },
        onSyncPasswordContext = { syncHostModifiersAndToolbar() }
    )

    val sink: DuoShellTerminalInputSink = DuoShellTerminalInputSink(
        emulatorProvider = callbacks.emulatorProvider,
        sendBytes = callbacks.sendTerminalBytes,
        onHostCommand = { action, _ ->
            if (action == DuoShellTerminalExtensionSpec.CMD_TOGGLE_CTRL) {
                toggleSoftCtrl()
                true
            } else {
                false
            }
        },
        onCtrlKeyDispatched = ::consumeOneShotSoftCtrl,
        onUserActivity = ::notifyUserInteraction,
        lineTracker = lineTracker,
        onBytesEmitted = passwordPromptCoordinator::onTerminalInputBytes
    )

    val controller: KeyboardController = runtime.createKeyboardController(
        scope = hostScope,
        sessionConfig = KeyboardSessionConfig(
            initialSettings = _settings.value,
            engineDispatcher = engineDispatcher,
            sinkDispatcher = Dispatchers.Main.immediate,
            initialOverlayMode = false,
            hostCallbacks = createHostCallbacks(),
            autoAttach = true,
            externalWhiteboardBoard = externalWhiteboardBoard,
            gamepadKeymap = GamepadKeymap.NONE
        )
    )

    private val postureCoordinator: PostureSchemeCoordinator = runtime.createPostureCoordinator(
        controller = controller
    )

    private val extensionRouter = IntegratedExtensionButtonRouter(
        IntegratedExtensionRouterHooks(
            emulatorProvider = callbacks.emulatorProvider,
            hasActiveModifier = {
                val st = controller.uiState.value
                st.hostModifiers.anyActive || st.extensionModifiers.anyActive
            },
            isSelectionActive = { controller.isSelectionActive.value },
            dispatchGuardedKey = { keyCode, onPassThrough ->
                controller.dispatchGuardedKey(keyCode, onPassThrough = onPassThrough)
            },
            dispatchExtensionButton = { controller.dispatchExtensionButton(it) },
            dispatchKeyAction = { controller.dispatchKeyAction(it) },
            sendTerminalKey = { keyCode -> sink.sendKey(keyCode, 0) },
            setLanguageEnglish = { controller.setLanguage(Language.ENGLISH) }
        )
    )

    val voiceHelper: VoiceImeSessionHelper = runtime.createVoiceSessionHelper(
        scope = hostScope,
        controller = controller,
        callbacks = VoiceSessionCallbacks(
            settingsProvider = { _settings.value },
            editorContextProvider = { controller.uiState.value.editorContext },
            currentEditorSessionProvider = { activeEditorSessionToken },
            isInputViewActiveProvider = { inputViewActive },
            s2tTransform = runtime.s2tTransform
        ),
        autoAttach = true
    )

    val clipboardMonitor: SystemClipboardMonitor = runtime.createClipboardMonitor {
        if (!inputViewActive) {
            null
        } else {
            val currentSettings = _settings.value
            val uiState = controller.uiState.value
            ClipboardRecordingPolicy(
                recordingEnabled = currentSettings.clipboardEnabled,
                isIncognito = uiState.derived.effectiveIncognito,
                isPasswordField = uiState.constraints.kind == FieldKind.PASSWORD
            )
        }
    }

    val isSelectionActive: StateFlow<Boolean>
        get() = controller.isSelectionActive

    val voiceState: StateFlow<VoicePanelState>
        get() = voiceHelper.state

    val engineStatus: StateFlow<ActiveEngineStatus>
        get() = runtime.engineStatus

    val whiteboardBoardState: SketchBoardState
        get() = controller.whiteboardBoardState

    val hardwareTarget: IntegratedDuoHardwareTarget = DuoShellDuoHardwareTarget(this)

    private val settingsObserver: AutoCloseable

    init {
        controller.attachSink(sink)
        controller.updateEditorContext(
            DuoShellTerminalExtensionSpec.buildEditorContext(
                ctrlState = resolveCtrlVisualState(),
                passwordTainted = passwordPromptCoordinator.isPasswordTainted,
                quickInputs = currentQuickInputs()
            )
        )
        voiceHelper.start()
        clipboardMonitor.start()
        settingsObserver = runtime.settingsStore.observe { updated ->
            applyObservedSettings(updated)
        }
        startCollectors()
    }

    fun setIntegratedPanelActive(active: Boolean) {
        val changed = inputViewActive != active
        inputViewActive = active
        if (active) {
            if (changed) {
                activeEditorSessionToken += 1L
            }
            sessionLifecycleGate.onPanelActiveChanged(true)
            voiceHelper.onInputViewActive()
            clipboardMonitor.syncCurrentPrimaryClip()
        } else if (changed) {
            voiceHelper.abortActiveSession(clearUndo = false)
            clearSoftCtrlModifiers()
            sessionLifecycleGate.onPanelActiveChanged(false)
        }
    }

    fun updateGeneralSettings(updated: DuoImeSettings) {
        if (closed.get()) return
        val saved = runtime.settingsStore.saveGeneralSettingsPreservingKeyboardPrefs(updated)
        applyObservedSettings(saved)
    }

    fun updateQuickInputs(updated: List<String>) {
        if (closed.get()) return
        val clean = AppSettings.sanitizeImeQuickInputs(updated)
        val changed = synchronized(modifierLock) {
            if (quickInputs == clean) {
                false
            } else {
                quickInputs = clean
                true
            }
        }
        if (changed) {
            syncHostModifiersAndToolbar()
        }
    }

    fun setHardwareCtrl(held: Boolean) {
        val shouldUpdate = synchronized(modifierLock) {
            if (l1Held == held) {
                false
            } else {
                l1Held = held
                true
            }
        }
        if (shouldUpdate) {
            syncHostModifiersAndToolbar()
        }
    }

    fun toggleSoftCtrl() {
        synchronized(modifierLock) {
            when {
                softCtrlLocked -> {
                    softCtrlLocked = false
                    softCtrlLatched = false
                }
                softCtrlLatched -> {
                    softCtrlLatched = false
                    softCtrlLocked = true
                }
                else -> {
                    softCtrlLatched = true
                    softCtrlLocked = false
                }
            }
        }
        syncHostModifiersAndToolbar()
    }

    fun clearSoftCtrlModifiers() {
        val hadSoft = synchronized(modifierLock) {
            val changed = softCtrlLatched || softCtrlLocked
            softCtrlLatched = false
            softCtrlLocked = false
            changed
        }
        if (hadSoft) {
            syncHostModifiersAndToolbar()
        }
    }

    fun attachUiBridge(bridge: DuoShellDuoImeUiBridge?) {
        uiBridge = bridge
    }

    fun openHostSettings() {
        uiBridge?.onOpenSettings?.invoke() ?: callbacks.onOpenSettings()
    }

    fun loadSketchBackgroundPhoto(uri: Uri) {
        if (closed.get()) return
        hostScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                SketchBackgroundImporter.decodeBoundedSoftwareBitmap(appContext, uri)
            }
            if (closed.get()) return@launch
            if (bitmap != null) {
                whiteboardBoardState.setBackgroundBitmap(bitmap)
                whiteboardBoardState.showStatus(DuoSketchStatusCode.BG_IMPORTED)
            } else {
                whiteboardBoardState.showStatus(DuoSketchStatusCode.BG_LOAD_FAILED, isError = true)
            }
        }
    }

    fun handleExtensionButton(button: ExtensionToolbarButton) {
        notifyUserInteraction()
        extensionRouter.handleExtensionButton(button)
    }

    fun dispatchSideRailKey(spec: KeySpec) {
        notifyUserInteraction()
        extensionRouter.dispatchSideRailKey(spec)
    }

    fun handleExtensionButtonLongPress(button: ExtensionToolbarButton) {
        notifyUserInteraction()
        controller.dispatchExtensionButton(button, longPress = true)
    }

    fun onVoiceUiAction(action: VoiceUiAction) {
        notifyUserInteraction()
        voiceHelper.onUiAction(action)
    }

    fun dispatchNav(action: CandidateNavAction, onPassThrough: () -> Unit = {}) {
        controller.dispatchNav(action, onPassThrough)
    }

    fun setLanguage(language: Language) {
        controller.setLanguage(language)
    }

    fun setActivePosture(postureKey: String) {
        if (closed.get()) return
        postureCoordinator.onPostureChanged(postureKey)
    }

    fun onActiveTerminalSessionChanged(emulator: TerminalEmulator?, forceHiddenPrompt: Boolean = false) {
        lineTracker.resetToStart(emulator)
        passwordPromptCoordinator.onSessionChanged(emulator, forceHiddenPrompt = forceHiddenPrompt)
    }

    fun onActiveEmulatorRendered(emulator: TerminalEmulator?, forceHiddenPrompt: Boolean = false) {
        passwordPromptCoordinator.onEmulatorRendered(emulator, forceHiddenPrompt = forceHiddenPrompt)
    }

    fun onExternalTerminalText(emulator: TerminalEmulator?, text: String) {
        if (text.isEmpty()) return
        lineTracker.recordText(emulator, text)
        passwordPromptCoordinator.onTerminalInputBytes(text.toByteArray(Charsets.UTF_8))
    }

    fun onExternalTerminalBytes(emulator: TerminalEmulator?, bytes: ByteArray) {
        lineTracker.recordRawBytes(emulator, bytes)
        passwordPromptCoordinator.onTerminalInputBytes(bytes)
    }

    internal fun isEffectiveCtrlHeld(): Boolean = synchronized(modifierLock) {
        l1Held || softCtrlLatched || softCtrlLocked
    }

    internal fun recordHardwarePassThroughKey(
        emulator: TerminalEmulator?,
        keyCode: Int,
        unicodeChar: Int,
        effectiveMetaState: Int,
        bytes: ByteArray
    ) {
        sink.recordKeyOnLineTracker(
            emulator = emulator,
            keyCode = keyCode,
            metaState = effectiveMetaState,
            encodedBytes = bytes,
            explicitPrintableText = resolvePrintableCodePointText(unicodeChar)
        )
        passwordPromptCoordinator.onTerminalInputBytes(bytes)
        if ((effectiveMetaState and TerminalKeyCodeMap.META_CTRL_ON) != 0) {
            consumeOneShotSoftCtrl()
        }
    }

    fun clearPasswordPromptProtection() {
        passwordPromptCoordinator.clear()
    }

    fun onHostResume() {
        sessionLifecycleGate.onHostResume()
        if (inputViewActive) {
            voiceHelper.onInputViewActive()
            clipboardMonitor.syncCurrentPrimaryClip()
        }
    }

    fun onHostStop() {
        sessionLifecycleGate.onHostStop()
    }

    fun onTrimMemory(level: Int) {
        voiceHelper.onTrimMemory(level)
    }

    fun onLowMemory() {
        voiceHelper.onLowMemory()
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { settingsObserver.close() }
        runCatching { clipboardMonitor.close() }
        runCatching { voiceHelper.close() }
        runCatching { runtime.detachVoiceHelper(voiceHelper) }
        runCatching { runtime.detachController(controller) }
        runCatching { controller.close() }
        runCatching { handwritingDownloader.close() }
        runCatching { voiceDownloader.close() }
        runCatching { runtime.close() }
        hostScope.cancel()
        engineExecutor.shutdown()
    }

    private fun createHostCallbacks(): KeyboardHostCallbacks = KeyboardHostCallbacks(
        onPrefsChanged = ::syncLocalSettingsFlowPrefs,
        onFeedbackKey = { key ->
            notifyUserInteraction()
            dispatchFeedbackKey(key, isRepeat = false)
        },
        onRepeatFeedbackKey = { key ->
            notifyUserInteraction()
            dispatchFeedbackKey(key, isRepeat = true)
        },
        onFlickArmed = { key ->
            notifyUserInteraction()
            dispatchFlickArmed(key)
        },
        shouldStartAsciiLatch = { committedText ->
            lineTracker.shouldStartAsciiLatchAfterCommit(callbacks.emulatorProvider(), committedText)
        }
    )

    private fun syncLocalSettingsFlowPrefs(updatedPrefs: KeyboardPrefs) {
        if (closed.get()) return
        val current = _settings.value
        if (current.toKeyboardPrefs() != updatedPrefs) {
            _settings.value = current.withKeyboardPrefs(updatedPrefs)
        }
    }

    private fun startCollectors() {
        hostScope.launch {
            controller.uiState.collect { uiState ->
                runtime.engineSessionFactory.syncUiState(uiState)
            }
        }
        hostScope.launch {
            combine(runtime.clipboardStore.entries, _settings) { entries, curSettings ->
                entries to curSettings.clipboardEnabled
            }.collect { (entries, recordingEnabled) ->
                controller.updateClipboardState(entries, recordingEnabled)
            }
        }
        hostScope.launch {
            runtime.engineStatus.collect { status ->
                if (status.activeRuntime == ActiveEngineRuntime.RIME &&
                    migrationAttempted.compareAndSet(false, true)
                ) {
                    launchUserDictMigration(status.activeRuntime)
                }
            }
        }
    }

    private fun launchUserDictMigration(activeRuntime: ActiveEngineRuntime) {
        hostScope.launch(Dispatchers.IO) {
            val sourceFile = File(appContext.filesDir, RimeUserDictMigrator.SOURCE_FILE_NAME)
            val markerFile = File(appContext.filesDir, RimeUserDictMigrator.MARKER_FILE_NAME)
            val outcome = RimeUserDictMigrator.migrateIfNeeded(
                sourceFile = sourceFile,
                markerFile = markerFile,
                activeRuntime = activeRuntime,
                importEntries = { entries -> runtime.importRimeUserDictEntries(entries) }
            )
            if (outcome is RimeMigrationOutcome.SkippedNotRime) {
                migrationAttempted.set(false)
            }
        }
    }

    private fun applyObservedSettings(updated: DuoImeSettings) {
        val previous = _settings.value
        _settings.value = updated
        if (updated.toKeyboardPrefs() != previous.toKeyboardPrefs()) {
            controller.updatePrefs(updated.toKeyboardPrefs())
        }
        val backendOrSchemaChanged = updated.engineBackend != lastAppliedEngineBackend ||
            updated.customRimeSchemaId != lastAppliedCustomSchemaId
        if (backendOrSchemaChanged) {
            lastAppliedEngineBackend = updated.engineBackend
            lastAppliedCustomSchemaId = updated.customRimeSchemaId
            runtime.reloadEngine(controller, updated)
        }
        voiceHelper.onSettingsUpdated()
    }

    private fun consumeOneShotSoftCtrl() {
        val consumed = synchronized(modifierLock) {
            if (!l1Held && softCtrlLatched && !softCtrlLocked) {
                softCtrlLatched = false
                true
            } else {
                false
            }
        }
        if (consumed) {
            syncHostModifiersAndToolbar()
        }
    }

    private fun syncHostModifiersAndToolbar() {
        val (ctrlEffective, visualState, inputs) = synchronized(modifierLock) {
            val effective = l1Held || softCtrlLatched || softCtrlLocked
            Triple(effective, resolveCtrlVisualStateLocked(), quickInputs)
        }
        controller.setHostModifiers(ctrl = ctrlEffective)
        controller.updateEditorContext(
            DuoShellTerminalExtensionSpec.buildEditorContext(
                ctrlState = visualState,
                passwordTainted = passwordPromptCoordinator.isPasswordTainted,
                quickInputs = inputs
            ),
            restarting = true
        )
    }

    private fun currentQuickInputs(): List<String> = synchronized(modifierLock) { quickInputs }

    private fun notifyUserInteraction() {
        uiBridge?.onUserInteraction?.invoke()
        callbacks.onUserInteraction()
    }

    private fun dispatchFeedbackKey(key: FeedbackKey, isRepeat: Boolean) {
        val bridge = uiBridge
        if (bridge != null) {
            bridge.onFeedbackKey(key, isRepeat)
        } else {
            callbacks.onFeedbackKey(key, isRepeat)
        }
    }

    private fun dispatchFlickArmed(key: FeedbackKey) {
        val bridge = uiBridge
        if (bridge != null) {
            bridge.onFlickArmed(key)
        } else {
            callbacks.onFlickArmed(key)
        }
    }

    private fun resolveCtrlVisualState(): DuoShellTerminalExtensionSpec.SoftCtrlVisualState =
        synchronized(modifierLock) { resolveCtrlVisualStateLocked() }

    private fun resolveCtrlVisualStateLocked(): DuoShellTerminalExtensionSpec.SoftCtrlVisualState = when {
        l1Held -> DuoShellTerminalExtensionSpec.SoftCtrlVisualState.HARDWARE_HELD
        softCtrlLocked -> DuoShellTerminalExtensionSpec.SoftCtrlVisualState.LOCKED
        softCtrlLatched -> DuoShellTerminalExtensionSpec.SoftCtrlVisualState.LATCHED
        else -> DuoShellTerminalExtensionSpec.SoftCtrlVisualState.OFF
    }
}
