/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ios

import androidx.compose.runtime.Stable
import dev.duoime.core.model.Language
import dev.duoime.embed.DuoImeState
import dev.duoime.engine.lite.EnglishLexicon
import dev.duoime.engine.lite.LiteBundledResources
import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoime.engine.lite.LiteLocalEngine
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoime.engine.lite.LocalChineseInputEngine
import dev.duoshell.app.feedback.DeckKeyFeedbackPort
import dev.duoshell.app.feedback.IosDeckKeyFeedbackPort
import dev.duoshell.app.ime.duo.DuoShellTerminalInputSink
import dev.duoshell.app.ime.duo.IntegratedExtensionButtonRouter
import dev.duoshell.app.ime.duo.IntegratedExtensionRouterHooks
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.AppSettingsRepository
import dev.duoshell.app.settings.DeckInputScenario
import dev.duoshell.app.settings.KeyboardMode
import dev.duoshell.app.settings.supportsT9
import dev.duoshell.app.ui.DeckCandidateActions
import dev.duoshell.app.ui.DeckKeyActionDispatcher
import dev.duoshell.app.ui.DeckKeyGridBindings
import dev.duoshell.app.ui.DeckTerminalSink
import dev.duoshell.app.ui.components.EnglishBubbleUiState
import dev.duoshell.app.ui.components.KeyStrikeAnchorReport
import dev.duoshell.app.ui.components.ModifierIndicatorState
import dev.duoshell.app.ui.components.MultiTouchKeySessionListener
import dev.duoshell.app.ui.createDeckKeySessionListener
import dev.duoshell.terminal.PlatformTypeface
import dev.duoshell.terminal.TerminalEmulator
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import platform.UIKit.UIPasteboard

/**
 * Normalizes persisted [KeyboardMode] values on iOS where system-IME bar mode is unavailable.
 */
internal fun normalizeIosKeyboardMode(mode: KeyboardMode): KeyboardMode =
    if (mode == KeyboardMode.SYSTEM_IME) KeyboardMode.INTEGRATED_DUOIME else mode

internal class IosSessionTerminalSink(
    private val sessionController: IosDuoShellSessionController
) : DeckTerminalSink {
    override val emulator: TerminalEmulator
        get() = sessionController.emulator

    override fun sendBytes(bytes: ByteArray) {
        sessionController.sendInputBytes(bytes)
    }

    override fun clearScreenAndScrollback() {
        sessionController.clearActiveTerminal()
    }
}

internal data class IosDeckInputRuntimeConfig(
    val clipboardTextProvider: () -> String? = { UIPasteboard.generalPasteboard.string },
    val engineFactory: (AppSettings, DeckInputScenario) -> Pair<LiteLocalEngine, EnglishLexicon?> =
        ::createDefaultIosLocalEngine,
    val onMarkInteraction: () -> Unit = {},
    val onRecordKeyImpulse: (dev.duoshell.app.deck.KeySpec) -> Unit = {}
)

/**
 * Thread-safe iOS runtime owning the classic/T9 ortholinear [DeckKeyActionDispatcher],
 * [LocalChineseInputEngine], clipboard paste routing, and feedback port — mirroring Android's
 * `DuoShellRuntime` without Android framework dependencies.
 */
@Stable
internal class IosDeckInputRuntime(
    private val sessionController: IosDuoShellSessionController,
    private val settingsRepo: AppSettingsRepository,
    feedbackBridge: IosHostFeedbackBridge,
    config: IosDeckInputRuntimeConfig = IosDeckInputRuntimeConfig()
) {
    private val clipboardTextProvider: () -> String? = config.clipboardTextProvider
    private val engineFactory: (AppSettings, DeckInputScenario) -> Pair<LiteLocalEngine, EnglishLexicon?> =
        config.engineFactory
    private val onMarkInteraction: () -> Unit = config.onMarkInteraction
    private val onRecordKeyImpulse: (dev.duoshell.app.deck.KeySpec) -> Unit = config.onRecordKeyImpulse
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    internal val terminalSink = IosSessionTerminalSink(sessionController)
    val feedbackPort: DeckKeyFeedbackPort = IosDeckKeyFeedbackPort(feedbackBridge)

    @Volatile
    private var inputEngine: LiteLocalEngine? = null

    @Volatile
    private var englishLexicon: EnglishLexicon? = null

    @Volatile
    private var activeInputScenario: DeckInputScenario = DeckInputScenario.SPLIT

    private val _imeSnapshot = MutableStateFlow(LiteEngineSnapshot())
    val imeSnapshot: StateFlow<LiteEngineSnapshot> = _imeSnapshot.asStateFlow()

    private val _modifierState = MutableStateFlow(ModifierIndicatorState())
    val modifierState: StateFlow<ModifierIndicatorState> = _modifierState.asStateFlow()

    private val _englishBubbleState = MutableStateFlow(EnglishBubbleUiState())
    val englishBubbleState: StateFlow<EnglishBubbleUiState> = _englishBubbleState.asStateFlow()

    val dispatcher: DeckKeyActionDispatcher = DeckKeyActionDispatcher(
        activeSinkProvider = { terminalSink },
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

    val keySessionListener: MultiTouchKeySessionListener = createDeckKeySessionListener(
        dispatcher = dispatcher,
        onMarkInteraction = onMarkInteraction,
        onRecordKeyImpulse = onRecordKeyImpulse
    )

    init {
        dispatcher.englishLexiconProvider = { englishLexicon }
        dispatcher.englishKeyBubbleEnabledProvider = { settingsRepo.settings.value.englishKeyBubbleEnabled }
        dispatcher.englishAutocorrectEnabledProvider = { settingsRepo.settings.value.englishAutocorrectEnabled }
        dispatcher.isHiddenPromptActiveProvider = { false }
        dispatcher.onEnglishBubbleStateChanged = { next ->
            _englishBubbleState.value = next
        }
    }

    fun start() {
        scope.launch {
            val initialSettings = settingsRepo.settings.value
            val initialScenario = activeInputScenario
            val loaded = withContext(Dispatchers.Default) {
                runCatching { engineFactory(initialSettings, initialScenario) }.getOrNull()
            }
            if (loaded != null) {
                englishLexicon = loaded.second
                inputEngine = loaded.first
                syncEngineWithSettings(settingsRepo.settings.value)
            }
            settingsRepo.settings.collect { latest ->
                syncEngineWithSettings(latest)
            }
        }
        scope.launch {
            sessionController.activeEmulator.collectLatest { emulator ->
                dispatcher.onActiveSessionChanged()
                emulator.renderVersion.drop(1).collect {
                    dispatcher.onActiveEmulatorRendered(emulator)
                }
            }
        }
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

    fun toggleChineseVariant() {
        dispatcher.flushPendingDeferredTaps()
        val eng = inputEngine ?: return
        val next = eng.toggleChineseVariant()
        settingsRepo.update { it.copy(chineseVariant = next) }
        dispatcher.resetLanguageLayerState()
    }

    fun pasteFromClipboard() {
        dispatcher.flushPendingDeferredTaps()
        dispatcher.resetAsciiTokenBypass()
        val text = clipboardTextProvider()
        if (!text.isNullOrEmpty()) {
            dispatcher.injectExternalPaste(terminalSink, text)
        } else {
            inputEngine?.clearPreEdit()
            dispatcher.syncState()
        }
    }

    fun dispose() {
        scope.cancel()
        inputEngine = null
        englishLexicon = null
    }

    private fun syncEngineWithSettings(settings: AppSettings) {
        val eng = inputEngine ?: return
        eng.setChineseVariant(settings.chineseVariant)
        eng.setCompactSingleRowPaging(false)
        val prevMode = eng.snapshot.mode
        val targetChineseMode = settings.effectiveChineseInputMode(activeInputScenario)
        if (prevMode != LiteSchemaMode.ENGLISH && prevMode != targetChineseMode) {
            eng.setMode(targetChineseMode)
            dispatcher.resetLanguageLayerState()
        } else {
            dispatcher.syncState()
        }
    }
}

internal fun createDefaultIosLocalEngine(
    settings: AppSettings,
    scenario: DeckInputScenario
): Pair<LiteLocalEngine, EnglishLexicon?> {
    val bundle = LiteBundledResources.defaultBundle()
    val engine = LocalChineseInputEngine(
        dictionary = bundle.pinyinDictionary,
        converter = bundle.chineseConverter,
        learningStore = SharedIosUserLearningStore.store,
        initialMode = LiteSchemaMode.ENGLISH,
        initialVariant = settings.chineseVariant,
        defaultChineseMode = settings.effectiveChineseInputMode(scenario),
        initialCompactSingleRowPaging = false,
        englishLexicon = bundle.englishLexicon
    )
    return engine to bundle.englishLexicon
}

internal fun IosDeckInputRuntime.buildGridBindings(
    settings: AppSettings,
    typeface: PlatformTypeface?,
    onStrikeContact: () -> Unit,
    onKeyStrikeAnchor: (KeyStrikeAnchorReport) -> Unit
): DeckKeyGridBindings = DeckKeyGridBindings(
    typeface = typeface,
    hapticEnabled = settings.hapticEnabled,
    hapticStrength = settings.hapticStrength,
    soundEnabled = settings.soundEnabled,
    soundVolume = settings.soundVolume,
    swipeUpEnabled = settings.swipeUpEnabled,
    invertFlickDirection = settings.invertFlickDirection,
    chineseQwertySwipeDownEnglish = settings.chineseQwertySwipeDownEnglish,
    spacebarScrubEnabled = settings.spacebarCursorScrubEnabled,
    feedbackController = feedbackPort,
    keySessionListener = keySessionListener,
    onStrikeContact = onStrikeContact,
    onKeyStrikeAnchor = onKeyStrikeAnchor,
    onKeyDown = { spec -> dispatcher.onKeyDown(spec) },
    onKeyUp = { spec, cancelled -> dispatcher.onKeyUp(spec, cancelled) },
    onKeyRepeat = { spec -> dispatcher.onKeyRepeat(spec) },
    onKeySwipeUpAdjust = { spec -> dispatcher.onKeySwipeUpAdjust(spec) },
    onKeyFlickPreviewChanged = { spec, dir -> dispatcher.onKeyFlickPreviewChanged(spec, dir) },
    onKeyFlick = { spec, dir -> dispatcher.onKeyFlick(spec, dir) },
    onCancelDeferredKey = { spec -> dispatcher.cancelPendingDeferredKey(spec) },
    onHorizontalStep = dispatcher::onTrackpadHorizontal,
    soundStyle = settings.soundStyle,
    bandConfig = settings.resolveBandInstrumentConfig(),
    onSelectT9SymbolCategory = dispatcher::selectT9SymbolCategory
)

internal fun IosDeckInputRuntime.buildCandidateActions(
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit
): DeckCandidateActions = DeckCandidateActions(
    onSaveNormalizedPosition = { normX, normY ->
        onUpdateSettings { it.copy(candidateOverlayNormX = normX, candidateOverlayNormY = normY) }
    },
    onToggleCursorFollow = {
        onUpdateSettings { it.copy(candidateCursorFollow = !it.candidateCursorFollow) }
    },
    onDisableCursorFollowOnDrag = {
        onUpdateSettings { it.copy(candidateCursorFollow = false) }
    },
    onSelectCandidate = dispatcher::selectImeCandidate,
    onSelectSyllableFilter = { dispatcher.selectImeSyllableFilter(it) },
    onUnlockSyllablesFrom = { dispatcher.unlockImeSyllablesFrom(it) },
    onPrevPage = { dispatcher.prevImeCandidatePage() },
    onNextPage = { dispatcher.nextImeCandidatePage() },
    onToggleExpanded = { dispatcher.toggleImeCandidateExpanded() },
    onCollapseExpanded = dispatcher::collapseImeCandidateExpanded,
    onBackspacePreEdit = { dispatcher.backspaceImePreEdit() },
    onToggleScheme = ::toggleChineseScheme,
    onToggleVariant = ::toggleChineseVariant,
    onClearPreEdit = dispatcher::clearPreEdit,
    onUpdateCandidateRowWidthBudget = dispatcher::updateCandidateRowWidthBudget
)

internal fun createIosIntegratedExtensionRouter(
    duoImeState: DuoImeState,
    sessionController: IosDuoShellSessionController,
    terminalSink: DuoShellTerminalInputSink
): IntegratedExtensionButtonRouter {
    val controller = duoImeState.controller
    return IntegratedExtensionButtonRouter(
        IntegratedExtensionRouterHooks(
            emulatorProvider = { sessionController.emulator },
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
            sendTerminalKey = { keyCode -> terminalSink.sendKey(keyCode, 0) },
            setLanguageEnglish = { controller.setLanguage(Language.ENGLISH) }
        )
    )
}
