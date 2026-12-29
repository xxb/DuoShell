/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import dev.duoshell.app.platform.MonotonicClock
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DECK_DIM_ALPHA
import dev.duoshell.app.settings.DECK_DIM_TRANSITION_MS
import dev.duoshell.app.settings.DECK_WAKE_TRANSITION_MS
import dev.duoshell.app.settings.IdleProtectionStage
import dev.duoshell.app.settings.PIXEL_ORBIT_INTERVAL_MS
import dev.duoshell.app.settings.resolveIdleProtectionStage
import dev.duoshell.app.settings.resolvePixelOrbitOffsetPx
import dev.duoshell.app.ssh.ShellSession
import dev.duoshell.app.ui.theme.isEink
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop

private const val IDLE_CHECK_TICK_MS = 1_000L
private const val PIXEL_ORBIT_STEP_COUNT = 12

/**
 * Coordinates the 3-stage OLED burn-in protection lifecycle (pixel orbit, deck auto-dimming,
 * and true-black screensaver) plus terminal output freshness tracking.
 */
@Stable
class OledScreensaverState(
    private val clockMs: () -> Long = MonotonicClock::nowMs,
    initialSettings: AppSettings = AppSettings.freshDefaults(),
    initialModalOrVoiceActive: Boolean = false
) {
    var lastInteractionRealtimeMs by mutableLongStateOf(clockMs())
        internal set

    var idleCheckNowRealtimeMs by mutableLongStateOf(lastInteractionRealtimeMs)
        internal set

    var manualScreensaverActive by mutableStateOf(false)
        internal set

    var pixelOrbitStep by mutableIntStateOf(0)
        internal set

    var protectionStage by mutableStateOf(IdleProtectionStage.ACTIVE)
        private set

    var orbitOffsetPx by mutableStateOf(0f to 0f)
        private set

    internal var deckAlphaState: State<Float> = mutableFloatStateOf(1.0f)

    val deckAlpha: Float
        get() = deckAlphaState.value

    internal var terminalOutputRealtimeMsState: MutableState<Long?> = mutableStateOf(null)

    var lastTerminalOutputRealtimeMs: Long?
        get() = terminalOutputRealtimeMsState.value
        internal set(value) {
            terminalOutputRealtimeMsState.value = value
        }

    val isDeckDimmed: Boolean
        get() = protectionStage == IdleProtectionStage.DECK_DIMMED

    val isScreensaverActive: Boolean
        get() = protectionStage == IdleProtectionStage.SCREENSAVER

    val idleElapsedMs: Long
        get() = (idleCheckNowRealtimeMs - lastInteractionRealtimeMs).coerceAtLeast(0L)

    private var deckAutoDimSeconds: Int = initialSettings.deckAutoDimSeconds
    private var oledScreensaverSeconds: Int = initialSettings.oledScreensaverSeconds
    private var pixelOrbitEnabled: Boolean = initialSettings.pixelOrbitEnabled
    private var layoutUnlocked: Boolean = initialSettings.layoutUnlocked
    private var visualThemeIsEink: Boolean = initialSettings.visualTheme.isEink
    private var modalOrVoiceActive: Boolean = initialModalOrVoiceActive
    private var wasModalOrVoiceActive: Boolean = initialModalOrVoiceActive
    private var lastLifecycleStarted: Boolean? = null

    init {
        recomputeDerivedState()
    }

    fun recordUserInteraction() {
        val now = clockMs()
        lastInteractionRealtimeMs = now
        idleCheckNowRealtimeMs = now
        recomputeDerivedState()
    }

    /**
     * Re-baselines the idle clock whenever UI returns from background (`!wasStarted -> started`)
     * so returning after >N minutes away never flashes immediately into the black screensaver,
     * while preserving [manualScreensaverActive] if the user activated it manually.
     */
    fun onLifecycleStartedChanged(started: Boolean) {
        val wasStarted = lastLifecycleStarted
        lastLifecycleStarted = started
        if (wasStarted == false && started) {
            recordUserInteraction()
        }
    }

    fun activateManualScreensaver() {
        manualScreensaverActive = true
        recomputeDerivedState()
    }

    fun toggleManualScreensaver() {
        if (manualScreensaverActive || isScreensaverActive) {
            dismissScreensaver()
        } else {
            activateManualScreensaver()
        }
    }

    fun dismissScreensaver() {
        manualScreensaverActive = false
        recordUserInteraction()
    }

    fun tickIdleCheck() {
        idleCheckNowRealtimeMs = clockMs()
        recomputeDerivedState()
    }

    fun advancePixelOrbitStep() {
        pixelOrbitStep = (pixelOrbitStep + 1) % PIXEL_ORBIT_STEP_COUNT
        recomputeDerivedState()
    }

    fun onModalOrVoiceActiveChanged(active: Boolean) {
        if (active) {
            manualScreensaverActive = false
        } else if (wasModalOrVoiceActive) {
            recordUserInteraction()
        }
        wasModalOrVoiceActive = active
        recomputeDerivedState()
    }

    fun syncSettings(settings: AppSettings, modalOrVoiceActive: Boolean) {
        val nextIsEink = settings.visualTheme.isEink
        val unchanged = deckAutoDimSeconds == settings.deckAutoDimSeconds &&
            oledScreensaverSeconds == settings.oledScreensaverSeconds &&
            pixelOrbitEnabled == settings.pixelOrbitEnabled &&
            layoutUnlocked == settings.layoutUnlocked &&
            visualThemeIsEink == nextIsEink &&
            this.modalOrVoiceActive == modalOrVoiceActive
        if (unchanged) {
            return
        }
        deckAutoDimSeconds = settings.deckAutoDimSeconds
        oledScreensaverSeconds = settings.oledScreensaverSeconds
        pixelOrbitEnabled = settings.pixelOrbitEnabled
        layoutUnlocked = settings.layoutUnlocked
        visualThemeIsEink = nextIsEink
        this.modalOrVoiceActive = modalOrVoiceActive
        recomputeDerivedState()
    }

    internal fun resetTerminalOutputTimestamp() {
        lastTerminalOutputRealtimeMs = null
    }

    internal fun recordTerminalOutput() {
        lastTerminalOutputRealtimeMs = clockMs()
    }

    private fun recomputeDerivedState() {
        val nextStage = resolveIdleProtectionStage(
            idleElapsedMs = idleElapsedMs,
            manualScreensaverActive = manualScreensaverActive,
            deckAutoDimSeconds = if (visualThemeIsEink) 0 else deckAutoDimSeconds,
            oledScreensaverSeconds = if (visualThemeIsEink) 0 else oledScreensaverSeconds,
            modalOrVoiceActive = modalOrVoiceActive
        )
        protectionStage = nextStage
        orbitOffsetPx = resolvePixelOrbitOffsetPx(
            enabled = pixelOrbitEnabled && !visualThemeIsEink,
            layoutUnlocked = layoutUnlocked,
            screensaverActive = nextStage == IdleProtectionStage.SCREENSAVER,
            step = pixelOrbitStep
        )
    }
}

@Composable
fun rememberOledScreensaverState(
    settings: AppSettings,
    modalOrVoiceActive: Boolean,
    activeSession: ShellSession?,
    clockMs: () -> Long = MonotonicClock::nowMs
): OledScreensaverState {
    val state = remember {
        OledScreensaverState(
            clockMs = clockMs,
            initialSettings = settings,
            initialModalOrVoiceActive = modalOrVoiceActive
        )
    }
    OledScreensaverEffects(
        state = state,
        settings = settings,
        modalOrVoiceActive = modalOrVoiceActive,
        activeSession = activeSession
    )
    return state
}

internal fun isOledLifecycleStarted(lifecycleState: Lifecycle.State): Boolean =
    lifecycleState.isAtLeast(Lifecycle.State.STARTED)

internal fun isOledIdleTimerActive(
    isUiStarted: Boolean,
    isScreensaverActive: Boolean,
    modalOrVoiceActive: Boolean,
    settings: AppSettings
): Boolean = isUiStarted &&
    !isScreensaverActive &&
    !modalOrVoiceActive &&
    !settings.visualTheme.isEink &&
    (settings.deckAutoDimSeconds > 0 || settings.oledScreensaverSeconds > 0)

internal fun isOledPixelOrbitLoopActive(
    isUiStarted: Boolean,
    isScreensaverActive: Boolean,
    settings: AppSettings
): Boolean = isUiStarted &&
    settings.pixelOrbitEnabled &&
    !settings.visualTheme.isEink &&
    !settings.layoutUnlocked &&
    !isScreensaverActive

@Composable
internal fun OledScreensaverEffects(
    state: OledScreensaverState,
    settings: AppSettings,
    modalOrVoiceActive: Boolean,
    activeSession: ShellSession?
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateAsState()
    val isUiStarted = isOledLifecycleStarted(lifecycleState)

    state.syncSettings(settings = settings, modalOrVoiceActive = modalOrVoiceActive)
    state.terminalOutputRealtimeMsState = remember(activeSession?.id) {
        mutableStateOf<Long?>(null)
    }

    val isDeckDimmed = state.isDeckDimmed
    val isScreensaverActive = state.isScreensaverActive
    val isEink = settings.visualTheme.isEink
    state.deckAlphaState = animateFloatAsState(
        targetValue = if (isDeckDimmed) DECK_DIM_ALPHA else 1.0f,
        animationSpec = tween(
            durationMillis = when {
                isEink -> 0
                isDeckDimmed -> DECK_DIM_TRANSITION_MS
                else -> DECK_WAKE_TRANSITION_MS
            }
        ),
        label = "oled_deck_dim_alpha"
    )

    LaunchedEffect(isUiStarted) {
        state.onLifecycleStartedChanged(isUiStarted)
    }

    LaunchedEffect(modalOrVoiceActive) {
        state.onModalOrVoiceActiveChanged(modalOrVoiceActive)
    }

    val idleTimerActive = isOledIdleTimerActive(
        isUiStarted = isUiStarted,
        isScreensaverActive = isScreensaverActive,
        modalOrVoiceActive = modalOrVoiceActive,
        settings = settings
    )
    LaunchedEffect(idleTimerActive) {
        if (!idleTimerActive) return@LaunchedEffect
        state.onLifecycleStartedChanged(true)
        while (true) {
            state.tickIdleCheck()
            delay(IDLE_CHECK_TICK_MS)
        }
    }

    val pixelOrbitActive = isOledPixelOrbitLoopActive(
        isUiStarted = isUiStarted,
        isScreensaverActive = isScreensaverActive,
        settings = settings
    )
    LaunchedEffect(pixelOrbitActive) {
        if (!pixelOrbitActive) return@LaunchedEffect
        while (true) {
            delay(PIXEL_ORBIT_INTERVAL_MS)
            state.advancePixelOrbitStep()
        }
    }

    LaunchedEffect(activeSession?.id) {
        state.resetTerminalOutputTimestamp()
    }

    LaunchedEffect(activeSession?.id, isUiStarted) {
        if (!isUiStarted) return@LaunchedEffect
        val session = activeSession ?: return@LaunchedEffect
        session.emulator.renderVersion.drop(1).collect {
            state.recordTerminalOutput()
        }
    }
}
