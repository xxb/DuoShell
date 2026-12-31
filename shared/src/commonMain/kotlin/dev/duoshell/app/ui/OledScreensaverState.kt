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
import dev.duoshell.app.platform.MonotonicClock
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DECK_DIM_ALPHA
import dev.duoshell.app.settings.DECK_DIM_TRANSITION_MS
import dev.duoshell.app.settings.DECK_WAKE_TRANSITION_MS
import dev.duoshell.app.settings.IdleProtectionStage
import dev.duoshell.app.settings.PIXEL_ORBIT_INTERVAL_MS
import dev.duoshell.app.settings.resolveIdleProtectionStage
import dev.duoshell.app.settings.resolvePixelOrbitOffsetPx
import dev.duoshell.app.ui.theme.isEink
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop

private const val IDLE_CHECK_TICK_MS = 1_000L
private const val PIXEL_ORBIT_STEP_COUNT = 12

@Stable
data class OledTerminalOutputSource(
    val sessionId: String? = null,
    val renderVersion: StateFlow<Long>? = null
)

internal data class OledScreensaverPolicy(
    val deckAutoDimSeconds: Int = 0,
    val oledScreensaverSeconds: Int = 0,
    val pixelOrbitEnabled: Boolean = false,
    val layoutUnlocked: Boolean = false,
    val visualThemeIsEink: Boolean = false,
    val modalOrVoiceActive: Boolean = false
)

/**
 * Pure-KMP coordinator for the 3-stage OLED burn-in protection lifecycle (pixel orbit, deck
 * auto-dimming, and true-black screensaver) plus terminal output freshness tracking.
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
        internal set
    var orbitOffsetPx by mutableStateOf(0f to 0f)
        internal set
    internal var deckAlphaState: State<Float> = mutableFloatStateOf(1.0f)
    internal var terminalOutputRealtimeMsState: MutableState<Long?> = mutableStateOf(null)
    internal var policy = OledScreensaverPolicy(
        deckAutoDimSeconds = initialSettings.deckAutoDimSeconds,
        oledScreensaverSeconds = initialSettings.oledScreensaverSeconds,
        pixelOrbitEnabled = initialSettings.pixelOrbitEnabled,
        layoutUnlocked = initialSettings.layoutUnlocked,
        visualThemeIsEink = initialSettings.visualTheme.isEink,
        modalOrVoiceActive = initialModalOrVoiceActive
    )
    private var wasModalOrVoiceActive: Boolean = initialModalOrVoiceActive
    private var lastLifecycleStarted: Boolean? = null

    val deckAlpha: Float
        get() = deckAlphaState.value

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

    init {
        recomputeDerived()
    }

    fun recordUserInteraction() {
        val now = clockMs()
        lastInteractionRealtimeMs = now
        idleCheckNowRealtimeMs = now
        recomputeDerived()
    }

    fun onLifecycleStartedChanged(started: Boolean) {
        val wasStarted = lastLifecycleStarted
        lastLifecycleStarted = started
        if (wasStarted == false && started) {
            recordUserInteraction()
        }
    }

    fun activateManualScreensaver() {
        manualScreensaverActive = true
        recomputeDerived()
    }

    fun toggleManualScreensaver() {
        if (manualScreensaverActive || isScreensaverActive) dismissScreensaver() else activateManualScreensaver()
    }

    fun dismissScreensaver() {
        manualScreensaverActive = false
        recordUserInteraction()
    }

    fun tickIdleCheck() {
        idleCheckNowRealtimeMs = clockMs()
        recomputeDerived()
    }

    fun advancePixelOrbitStep() {
        pixelOrbitStep = (pixelOrbitStep + 1) % PIXEL_ORBIT_STEP_COUNT
        recomputeDerived()
    }

    fun onModalOrVoiceActiveChanged(active: Boolean) {
        if (active) {
            manualScreensaverActive = false
        } else if (wasModalOrVoiceActive) {
            recordUserInteraction()
        }
        wasModalOrVoiceActive = active
        recomputeDerived()
    }

    fun syncSettings(settings: AppSettings, modalOrVoiceActive: Boolean) {
        val next = OledScreensaverPolicy(
            deckAutoDimSeconds = settings.deckAutoDimSeconds,
            oledScreensaverSeconds = settings.oledScreensaverSeconds,
            pixelOrbitEnabled = settings.pixelOrbitEnabled,
            layoutUnlocked = settings.layoutUnlocked,
            visualThemeIsEink = settings.visualTheme.isEink,
            modalOrVoiceActive = modalOrVoiceActive
        )
        if (next == policy) return
        policy = next
        recomputeDerived()
    }

    fun recordTerminalOutput() {
        lastTerminalOutputRealtimeMs = clockMs()
    }
}

private fun OledScreensaverState.recomputeDerived() {
    val cfg = policy
    val nextStage = resolveIdleProtectionStage(
        idleElapsedMs = idleElapsedMs,
        manualScreensaverActive = manualScreensaverActive,
        deckAutoDimSeconds = if (cfg.visualThemeIsEink) 0 else cfg.deckAutoDimSeconds,
        oledScreensaverSeconds = if (cfg.visualThemeIsEink) 0 else cfg.oledScreensaverSeconds,
        modalOrVoiceActive = cfg.modalOrVoiceActive
    )
    protectionStage = nextStage
    orbitOffsetPx = resolvePixelOrbitOffsetPx(
        enabled = cfg.pixelOrbitEnabled && !cfg.visualThemeIsEink,
        layoutUnlocked = cfg.layoutUnlocked,
        screensaverActive = nextStage == IdleProtectionStage.SCREENSAVER,
        step = pixelOrbitStep
    )
}

@Composable
fun rememberSharedOledScreensaverState(
    settings: AppSettings,
    modalOrVoiceActive: Boolean,
    isUiStarted: Boolean,
    outputSource: OledTerminalOutputSource = OledTerminalOutputSource(),
    clockMs: () -> Long = MonotonicClock::nowMs
): OledScreensaverState {
    val state = remember {
        OledScreensaverState(
            clockMs = clockMs,
            initialSettings = settings,
            initialModalOrVoiceActive = modalOrVoiceActive
        )
    }
    SharedOledScreensaverEffects(
        state = state,
        settings = settings,
        modalOrVoiceActive = modalOrVoiceActive,
        isUiStarted = isUiStarted,
        outputSource = outputSource
    )
    return state
}

fun isOledIdleTimerActive(
    isUiStarted: Boolean,
    isScreensaverActive: Boolean,
    modalOrVoiceActive: Boolean,
    settings: AppSettings
): Boolean = isUiStarted &&
    !isScreensaverActive &&
    !modalOrVoiceActive &&
    !settings.visualTheme.isEink &&
    (settings.deckAutoDimSeconds > 0 || settings.oledScreensaverSeconds > 0)

fun isOledPixelOrbitLoopActive(isUiStarted: Boolean, isScreensaverActive: Boolean, settings: AppSettings): Boolean =
    isUiStarted &&
        settings.pixelOrbitEnabled &&
        !settings.visualTheme.isEink &&
        !settings.layoutUnlocked &&
        !isScreensaverActive

@Composable
fun SharedOledScreensaverEffects(
    state: OledScreensaverState,
    settings: AppSettings,
    modalOrVoiceActive: Boolean,
    isUiStarted: Boolean,
    outputSource: OledTerminalOutputSource
) {
    state.syncSettings(settings = settings, modalOrVoiceActive = modalOrVoiceActive)
    state.terminalOutputRealtimeMsState = remember(outputSource.sessionId) { mutableStateOf<Long?>(null) }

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

    LaunchedEffect(isUiStarted) { state.onLifecycleStartedChanged(isUiStarted) }
    LaunchedEffect(modalOrVoiceActive) { state.onModalOrVoiceActiveChanged(modalOrVoiceActive) }

    val idleTimerActive = isOledIdleTimerActive(isUiStarted, isScreensaverActive, modalOrVoiceActive, settings)
    LaunchedEffect(idleTimerActive) {
        if (!idleTimerActive) return@LaunchedEffect
        state.onLifecycleStartedChanged(true)
        while (true) {
            state.tickIdleCheck()
            delay(IDLE_CHECK_TICK_MS)
        }
    }

    val pixelOrbitActive = isOledPixelOrbitLoopActive(isUiStarted, isScreensaverActive, settings)
    LaunchedEffect(pixelOrbitActive) {
        if (!pixelOrbitActive) return@LaunchedEffect
        while (true) {
            delay(PIXEL_ORBIT_INTERVAL_MS)
            state.advancePixelOrbitStep()
        }
    }

    LaunchedEffect(outputSource.sessionId) { state.lastTerminalOutputRealtimeMs = null }
    LaunchedEffect(outputSource.sessionId, outputSource.renderVersion, isUiStarted) {
        if (!isUiStarted) return@LaunchedEffect
        val flow = outputSource.renderVersion ?: return@LaunchedEffect
        flow.drop(1).collect { state.recordTerminalOutput() }
    }
}
