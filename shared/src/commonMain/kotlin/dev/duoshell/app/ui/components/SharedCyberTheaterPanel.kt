/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import dev.duoshell.app.platform.MonotonicClock
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.settings.TheaterMatchup
import dev.duoshell.app.settings.TheaterRotationMode
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.ParchmentColors
import dev.duoshell.app.ui.theme.isEink
import dev.duoshell.app.ui.theme.isParchment
import kotlinx.coroutines.flow.drop

private data class TheaterActiveEffectsArgs(
    val runtime: SharedTheaterRuntime,
    val policy: TheaterRenderingPolicy,
    val effectiveMatchup: TheaterMatchup,
    val activeSession: TheaterSessionSource?,
    val isEink: Boolean
)

@Composable
private fun BindTheaterActiveEffects(
    args: TheaterActiveEffectsArgs,
    clockMs: () -> Long,
    onMatchupAndVeil: (TheaterMatchup, Float) -> Unit
) {
    val rotationBinding = LocalTheaterRotationBinding.current
    val currentRotationBinding by rememberUpdatedState(rotationBinding)
    BindTheaterSignalEffects(
        args.runtime.coordinator,
        args.effectiveMatchup,
        args.policy.shouldAnimate,
        args.runtime.tempoWakeSignal
    )
    BindOrbitalTelemetryEffect(
        args.runtime.coordinator,
        args.effectiveMatchup,
        args.policy.shouldAnimate || args.policy.shouldDiscreteStep
    )
    BindDiscreteEinkEffects(
        args.runtime.discreteDriver,
        args.runtime.renderState,
        DiscreteEinkStepConfig(
            args.policy.shouldDiscreteStep,
            args.effectiveMatchup,
            args.activeSession,
            rotationBinding.mode,
            rotationBinding.intervalSeconds,
            clockMs,
            onAutoRotateInterval = {
                val next = args.runtime.rotator.onManualAdvance(currentRotationBinding.mode)
                val veil = if (args.isEink || next.isEinkInk) 0f else args.runtime.rotator.veilProgress
                args.runtime.renderState.value = args.runtime.discreteDriver.onMatchupChanged(
                    clockMs(),
                    next,
                    currentWallClockTime(),
                    args.runtime.renderState.value
                )
                onMatchupAndVeil(next, veil)
            }
        )
    )
    LaunchedEffect(args.activeSession?.sessionId, args.policy.shouldAnimate) {
        val session = if (args.policy.shouldAnimate) args.activeSession else null
        if (session == null) return@LaunchedEffect
        session.emulator.renderVersion.drop(1).collect {
            args.runtime.coordinator.recordTerminalTone(classifyTerminalRowTone(session.emulator))
            if (args.runtime.coordinator.recordTerminalUpdate(clockMs())) {
                args.runtime.tempoWakeSignal.trySend(Unit)
            }
        }
    }
    BindTheaterFrameLoopEffect(args.runtime, args.policy.shouldAnimate, args.isEink, clockMs, onMatchupAndVeil)
}

@Composable
private fun rememberSyncedRotationBinding(
    runtime: SharedTheaterRuntime,
    configuredMatchup: TheaterMatchup,
    effectiveMatchup: TheaterMatchup,
    callbacks: SharedCyberTheaterCallbacks,
    options: SharedCyberTheaterOptions
): TheaterRotationBinding {
    val rotationBinding = LocalTheaterRotationBinding.current
    val signalBus = LocalTheaterSignalBus.current
    val currentSignalBus by rememberUpdatedState(signalBus)
    val currentEffectiveMatchup by rememberUpdatedState(effectiveMatchup)
    val currentConfiguredMatchup by rememberUpdatedState(configuredMatchup)
    val currentCallbacks by rememberUpdatedState(callbacks)
    val currentOptions by rememberUpdatedState(options)
    val currentRotationBinding by rememberUpdatedState(rotationBinding)
    return remember(rotationBinding.mode, rotationBinding.intervalSeconds, runtime) {
        TheaterRotationBinding(
            mode = rotationBinding.mode,
            intervalSeconds = rotationBinding.intervalSeconds,
            onSelectMode = { nextMode ->
                currentCallbacks.onMarkInteraction()
                currentOptions.feedbackPort?.onTrackpadTick(
                    currentOptions.hapticEnabled,
                    currentOptions.hapticStrength
                )
                val displayedNow = currentEffectiveMatchup
                if (currentSignalBus == null &&
                    nextMode == TheaterRotationMode.OFF &&
                    displayedNow != currentConfiguredMatchup
                ) {
                    currentCallbacks.onSelectMatchup(displayedNow)
                }
                currentRotationBinding.onSelectModePinned(nextMode, displayedNow)
            }
        )
    }
}

private fun handleTheaterTapBoost(
    runtime: SharedTheaterRuntime,
    policy: TheaterRenderingPolicy,
    callbacks: SharedCyberTheaterCallbacks,
    options: SharedCyberTheaterOptions,
    nowMs: Long
) {
    callbacks.onMarkInteraction()
    options.feedbackPort?.onTrackpadTick(options.hapticEnabled, options.hapticStrength)
    if (policy.useEinkStyle && policy.shouldDiscreteStep) {
        runtime.renderState.value = runtime.discreteDriver.onTapBoost(nowMs, runtime.renderState.value)
    } else if (!policy.useEinkStyle && runtime.coordinator.triggerTapBoost(nowMs)) {
        runtime.tempoWakeSignal.trySend(Unit)
    }
}

private fun handleTheaterToggleMatchup(
    runtime: SharedTheaterRuntime,
    isEink: Boolean,
    mode: TheaterRotationMode,
    options: SharedCyberTheaterOptions,
    onAdvance: (TheaterMatchup, Float) -> Unit
) {
    options.feedbackPort?.onTrackpadTick(options.hapticEnabled, options.hapticStrength)
    val next = runtime.rotator.onManualAdvance(mode)
    val nextIsEink = isEink || next.isEinkInk
    runtime.coordinator.setActiveMatchup(next)
    if (nextIsEink) {
        runtime.renderState.value = runtime.discreteDriver.onMatchupChanged(
            options.clockMs(),
            next,
            currentWallClockTime(),
            runtime.renderState.value
        )
    }
    onAdvance(next, if (nextIsEink) 0f else runtime.rotator.veilProgress)
}

private fun Modifier.theaterPanelFrame(
    visualTheme: DeckVisualTheme,
    intensity: Float,
    useEinkStyle: Boolean,
    battleIntensity: BattleIntensity,
    effectiveMatchup: TheaterMatchup
): Modifier {
    val corner = if (visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS && !useEinkStyle) 10.dp else 8.dp
    return clip(RoundedCornerShape(corner)).liquidGlassPanel(
        visualTheme = if (useEinkStyle) DeckVisualTheme.EINK_MONOCHROME else visualTheme,
        intensity = intensity,
        cornerRadius = corner,
        classicFill = when {
            useEinkStyle -> EinkMonochromeColors.PureWhite
            visualTheme.isParchment -> ParchmentColors.PanelBg
            else -> CyberColors.CardBg
        },
        classicBorder = when {
            useEinkStyle -> EinkMonochromeColors.PureBlack
            battleIntensity == BattleIntensity.CLIMAX -> TheaterColors.NeonPink
            visualTheme.isParchment -> ParchmentColors.Border
            else -> CyberColors.KeyBorder
        },
        glassFill = NeonGlassColors.GlassUtilityBase.copy(alpha = 0.54f),
        topLeftRim = theaterIntensityAccent(battleIntensity).copy(
            alpha = (0.52f + 0.36f * intensity).coerceIn(0f, 0.92f)
        ),
        bottomRightRim = resolveMatchupBottomRim(effectiveMatchup),
        topSheenAlpha = if (battleIntensity == BattleIntensity.CLIMAX) 0.20f else 0.11f,
        strokeWidthDp = 1.2.dp
    )
}

private data class TheaterViewportArgs(
    val viewportTier: TheaterViewportTier,
    val renderState: BattlePublishState,
    val stageModel: TheaterStageRenderModel,
    val syncedRotationBinding: TheaterRotationBinding,
    val transitionVeil: Float,
    val useEinkStyle: Boolean
)

@Composable
private fun SharedTheaterViewport(args: TheaterViewportArgs, onToggleMatchup: () -> Unit, onTapBoost: () -> Unit) {
    when (args.viewportTier) {
        TheaterViewportTier.TINY_FALLBACK -> TheaterTinyFallback(Modifier.fillMaxSize())
        TheaterViewportTier.COMPACT_BANNER -> CompositionLocalProvider(
            LocalTheaterRotationBinding provides args.syncedRotationBinding,
            LocalTheaterEinkStyle provides args.useEinkStyle
        ) {
            TheaterCompactBanner(args.stageModel, onToggleMatchup, onTapBoost, Modifier.fillMaxSize())
        }
        TheaterViewportTier.FULL_STAGE -> CompositionLocalProvider(
            LocalArenaStageState provides args.renderState.stage,
            LocalTheaterCartridgeState provides args.renderState.cartridge,
            LocalTheaterRotationBinding provides args.syncedRotationBinding,
            LocalTheaterTransitionVeil provides args.transitionVeil,
            LocalTheaterEinkStyle provides args.useEinkStyle
        ) {
            TheaterFullStage(args.stageModel, onToggleMatchup, onTapBoost, Modifier.fillMaxSize())
        }
    }
}

/**
 * Pure Compose Multiplatform Cyber Theater panel synchronized with terminal render cadence and
 * deck key impulses across Android and iOS.
 */
@Composable
fun SharedCyberTheaterPanel(
    state: SharedCyberTheaterState,
    callbacks: SharedCyberTheaterCallbacks,
    options: SharedCyberTheaterOptions = SharedCyberTheaterOptions(),
    modifier: Modifier = Modifier
) {
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val isEink = visualTheme.isEink
    val runtime = remember { SharedTheaterRuntime(MonotonicClock.nowNanos(), state.matchup, options.clockMs()) }
    val renderState = runtime.renderState.value
    val currentClockMs by rememberUpdatedState(options.clockMs)
    val currentCallbacks by rememberUpdatedState(callbacks)
    val currentOptions by rememberUpdatedState(options)
    val currentRotationBinding by rememberUpdatedState(LocalTheaterRotationBinding.current)
    val signalBus = LocalTheaterSignalBus.current
    var effectiveMatchup by remember { mutableStateOf(state.matchup) }
    var transitionVeil by remember { mutableStateOf(0f) }
    val useEinkStyle = isEink || effectiveMatchup.isEinkInk

    BindTheaterConfigSyncEffects(runtime, state.matchup, callbacks.onSelectMatchup, currentClockMs) { synced, veil ->
        effectiveMatchup = synced
        transitionVeil = veil
    }
    LaunchedEffect(signalBus, effectiveMatchup) {
        signalBus?.reportDisplayedMatchup(runtime.panelToken, effectiveMatchup)
    }
    DisposableEffect(signalBus, runtime.panelToken) {
        onDispose { signalBus?.clearDisplayedMatchup(runtime.panelToken) }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .theaterPanelFrame(visualTheme, intensity, useEinkStyle, renderState.snapshot.intensity, effectiveMatchup)
    ) {
        val viewportTier = resolveTheaterViewportTier(maxWidth.value, maxHeight.value)
        val policy = resolveTheaterRenderingPolicy(
            isEinkTheme = isEink,
            matchup = effectiveMatchup,
            visibility = TheaterPanelVisibility(
                options.isVisible,
                viewportTier,
                state.protectionStage,
                options.isLifecycleStarted
            )
        )
        BindTheaterActiveEffects(
            args = TheaterActiveEffectsArgs(runtime, policy, effectiveMatchup, state.activeSession, isEink),
            clockMs = currentClockMs,
            onMatchupAndVeil = { nextMatchup, nextVeil ->
                effectiveMatchup = nextMatchup
                transitionVeil = nextVeil
            }
        )
        val syncedRotation =
            rememberSyncedRotationBinding(runtime, state.matchup, effectiveMatchup, currentCallbacks, currentOptions)
        val stageModel = TheaterStageRenderModel(
            effectiveMatchup,
            renderState.snapshot,
            renderState.bout,
            renderState.phaseSec,
            renderState.lastBurstPhaseSec,
            maxWidth < 210.dp
        )
        SharedTheaterViewport(
            args = TheaterViewportArgs(
                viewportTier,
                renderState,
                stageModel,
                syncedRotation,
                transitionVeil,
                useEinkStyle
            ),
            onToggleMatchup = {
                currentCallbacks.onMarkInteraction()
                handleTheaterToggleMatchup(runtime, isEink, currentRotationBinding.mode, currentOptions) { next, veil ->
                    effectiveMatchup = next
                    transitionVeil = veil
                    currentCallbacks.onSelectMatchup(next)
                }
            },
            onTapBoost = { handleTheaterTapBoost(runtime, policy, currentCallbacks, currentOptions, currentClockMs()) }
        )
    }
}
