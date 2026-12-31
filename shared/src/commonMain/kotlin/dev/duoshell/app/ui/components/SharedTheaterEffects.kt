/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import dev.duoshell.app.settings.TheaterMatchup
import dev.duoshell.app.settings.TheaterRotationMode
import dev.duoshell.app.settings.sanitizeTheaterRotationSeconds
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.isEink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal class SharedTheaterRuntime(
    initSeed: Long,
    initialMatchup: TheaterMatchup,
    initialMs: Long
) {
    val cartridgeHub = TheaterCartridgeHub(seed = initSeed xor 0x52E81A9C3F046D73L)
    val coordinator = BattleFrameCoordinator(
        boutSimulator = EmergentBoutSimulator(seed = initSeed),
        stageEvolution = BattleStageEvolution(seed = initSeed xor 0x6B4591D37E2A5C0BL),
        cartridgeHub = cartridgeHub
    )
    val discreteDriver = EinkDiscreteSteppingDriver(coordinator, cartridgeHub)
    val tempoWakeSignal = Channel<Unit>(Channel.CONFLATED)
    val renderState = mutableStateOf(coordinator.initialState(initialMs))
    val rotator = TheaterAutoRotator(initialMatchup = initialMatchup)
    val panelToken = Any()
}

internal data class DiscreteEinkStepConfig(
    val shouldDiscreteStep: Boolean,
    val effectiveMatchup: TheaterMatchup,
    val activeSession: TheaterSessionSource?,
    val rotationMode: TheaterRotationMode,
    val intervalSeconds: Int,
    val clockMs: () -> Long,
    val onAutoRotateInterval: () -> Unit
)

@Composable
internal fun BindTheaterSignalEffects(
    coordinator: BattleFrameCoordinator,
    matchup: TheaterMatchup,
    shouldAnimate: Boolean,
    wakeSignal: Channel<Unit>
) {
    LaunchedEffect(coordinator, matchup) {
        coordinator.setActiveMatchup(matchup)
    }
    val signalBus = LocalTheaterSignalBus.current
    LaunchedEffect(signalBus, shouldAnimate) {
        if (!shouldAnimate || signalBus == null) return@LaunchedEffect
        signalBus.impulses.collect { impulse ->
            if (coordinator.recordKeyImpulse(impulse)) {
                wakeSignal.trySend(Unit)
            }
        }
    }
}

@Composable
internal fun BindOrbitalTelemetryEffect(
    coordinator: BattleFrameCoordinator,
    matchup: TheaterMatchup,
    shouldCollect: Boolean
) {
    val usesTelemetry = matchup == TheaterMatchup.ORBITAL_MISSILE_DEFENSE ||
        matchup == TheaterMatchup.SKY_SAKURA_ISLAND
    val telemetryProvider = LocalOrbitalTelemetryFeed.current
    val feed = if (shouldCollect && usesTelemetry) telemetryProvider() else null
    LaunchedEffect(coordinator, shouldCollect, matchup, feed) {
        if (shouldCollect && usesTelemetry && feed != null) {
            coordinator.updateOrbitalTelemetry(feed)
        }
    }
}

private suspend fun CoroutineScope.runEinkTrailingWait(
    throttle: EinkDiscreteThrottle,
    initialDelayMs: Long,
    clockMs: () -> Long,
    onEmit: () -> Unit
) {
    var waitMs = initialDelayMs
    while (waitMs > 0L && isActive) {
        delay(waitMs)
        val check = throttle.tryConsumePending(clockMs())
        if (check == 0L) {
            onEmit()
            return
        }
        waitMs = check
    }
}

private suspend fun collectEinkTerminalOutputs(
    session: TheaterSessionSource,
    clockMs: () -> Long,
    onStep: (TerminalToneHint) -> Unit
) {
    val throttle = EinkDiscreteThrottle(cooldownMs = EINK_TERMINAL_THROTTLE_MS)
    var trailingJob: Job? = null
    coroutineScope {
        session.emulator.renderVersion.drop(1).collect {
            val decision = throttle.onEvent(clockMs())
            if (decision.emitImmediately) {
                trailingJob?.cancel()
                trailingJob = null
                onStep(classifyTerminalRowTone(session.emulator))
            } else if (decision.scheduleDelayMs > 0L && trailingJob?.isActive != true) {
                trailingJob = launch {
                    runEinkTrailingWait(throttle, decision.scheduleDelayMs, clockMs) {
                        onStep(classifyTerminalRowTone(session.emulator))
                    }
                }
            }
        }
    }
}

@Composable
internal fun BindDiscreteEinkEffects(
    driver: EinkDiscreteSteppingDriver,
    renderState: MutableState<BattlePublishState>,
    config: DiscreteEinkStepConfig
) {
    LaunchedEffect(config.shouldDiscreteStep, config.effectiveMatchup) {
        if (!config.shouldDiscreteStep) {
            driver.onDeactivate()
            return@LaunchedEffect
        }
        renderState.value = driver.onActivate(
            nowMs = config.clockMs(),
            matchup = config.effectiveMatchup,
            wallClock = currentWallClockTime(),
            currentState = renderState.value
        )
    }
    val signalBus = LocalTheaterSignalBus.current
    LaunchedEffect(signalBus, config.shouldDiscreteStep) {
        if (!config.shouldDiscreteStep || signalBus == null) return@LaunchedEffect
        signalBus.impulses.collect { impulse ->
            renderState.value = driver.onKeyImpulse(config.clockMs(), impulse, renderState.value)
        }
    }
    LaunchedEffect(config.activeSession?.sessionId, config.shouldDiscreteStep) {
        val session = config.activeSession
        if (!config.shouldDiscreteStep || session == null) return@LaunchedEffect
        collectEinkTerminalOutputs(session, config.clockMs) { tone ->
            renderState.value = driver.onTerminalUpdate(config.clockMs(), tone, renderState.value)
        }
    }
    LaunchedEffect(config.shouldDiscreteStep, config.effectiveMatchup) {
        if (!config.shouldDiscreteStep || config.effectiveMatchup != TheaterMatchup.EINK_FLIP_HOURGLASS) {
            return@LaunchedEffect
        }
        while (isActive) {
            val wallNow = currentWallClockTime()
            driver.onMinuteTick(config.clockMs(), wallNow.hour, wallNow.minute, renderState.value)
                ?.let { renderState.value = it }
            delay(wallNow.msUntilNextMinute)
        }
    }
    LaunchedEffect(config.shouldDiscreteStep, config.rotationMode, config.intervalSeconds, config.effectiveMatchup) {
        if (!config.shouldDiscreteStep) return@LaunchedEffect
        val pool = config.rotationMode.pool()
        if (config.rotationMode == TheaterRotationMode.OFF || pool.size <= 1) return@LaunchedEffect
        delay(sanitizeTheaterRotationSeconds(config.intervalSeconds) * 1_000L)
        config.onAutoRotateInterval()
    }
}

@Composable
internal fun BindTheaterFrameLoopEffect(
    runtime: SharedTheaterRuntime,
    shouldAnimate: Boolean,
    isEink: Boolean,
    clockMs: () -> Long,
    onFrameMatchupAndVeil: (TheaterMatchup, Float) -> Unit
) {
    val currentClockMs by rememberUpdatedState(clockMs)
    val currentRotationBinding by rememberUpdatedState(LocalTheaterRotationBinding.current)
    val currentOnFrame by rememberUpdatedState(onFrameMatchupAndVeil)
    var effectiveMatchupCache by remember { mutableStateOf(runtime.rotator.currentMatchup) }
    effectiveMatchupCache = runtime.rotator.currentMatchup

    LaunchedEffect(shouldAnimate) {
        if (!shouldAnimate) {
            runtime.coordinator.onDeactivate()
            runtime.rotator.onDeactivate()
            return@LaunchedEffect
        }
        val startMs = currentClockMs()
        runtime.coordinator.onActivate(startMs)
        runtime.rotator.onActivate(startMs)
        while (isActive) {
            while (runtime.tempoWakeSignal.tryReceive().isSuccess) {
                // Drain queued wakeups before awaiting vsync.
            }
            var nextSleepMs = 0L
            withFrameNanos { frameNanos ->
                val frameMs = currentClockMs()
                val decision = runtime.coordinator.onFrame(frameNanos, frameMs, runtime.renderState.value)
                if (decision.published) {
                    val binding = currentRotationBinding
                    val (nextMatchup, nextVeil) = runtime.rotator.onFrameStep(
                        nowMs = frameMs,
                        mode = binding.mode,
                        intervalSeconds = binding.intervalSeconds,
                        isHighMoment = isTheaterHighMoment(effectiveMatchupCache, decision.state)
                    )
                    if (nextMatchup != effectiveMatchupCache) {
                        runtime.coordinator.setActiveMatchup(nextMatchup)
                        effectiveMatchupCache = nextMatchup
                    }
                    currentOnFrame(nextMatchup, if (isEink || nextMatchup.isEinkInk) 0f else nextVeil)
                    runtime.renderState.value = decision.state
                }
                nextSleepMs = decision.nextPreWaitMs
            }
            if (nextSleepMs > 0L) {
                withTimeoutOrNull(nextSleepMs) { runtime.tempoWakeSignal.receive() }
            }
        }
    }
}

@Composable
internal fun BindTheaterConfigSyncEffects(
    runtime: SharedTheaterRuntime,
    configuredMatchup: TheaterMatchup,
    onSelectMatchup: (TheaterMatchup) -> Unit,
    clockMs: () -> Long,
    onSynced: (TheaterMatchup, Float) -> Unit
) {
    val isEink = LocalDeckVisualTheme.current.isEink
    val rotationBinding = LocalTheaterRotationBinding.current
    val signalBus = LocalTheaterSignalBus.current
    val manualJumpSeq = signalBus?.manualJumpSeq?.collectAsState()?.value ?: 0L
    val sketchSceneJson = LocalSketchTheaterSceneJson.current
    val currentClockMs by rememberUpdatedState(clockMs)
    val currentOnSelect by rememberUpdatedState(onSelectMatchup)
    val currentOnSynced by rememberUpdatedState(onSynced)
    var previousIsEink by remember { mutableStateOf(isEink) }

    LaunchedEffect(runtime.coordinator, sketchSceneJson) {
        runtime.coordinator.updateSketchPhysicsScene(sketchSceneJson)
        val syncedSnapshot = runtime.cartridgeHub.currentSketchPhysicsSnapshot()
        if (runtime.renderState.value.cartridge.sketchPhysics != syncedSnapshot) {
            runtime.renderState.value = runtime.renderState.value.copy(
                cartridge = runtime.renderState.value.cartridge.copy(sketchPhysics = syncedSnapshot)
            )
        }
    }
    LaunchedEffect(isEink) {
        val switchedIntoEink = !previousIsEink && isEink
        val atDefaultStatic = configuredMatchup == TheaterMatchup.GUAN_YU_VS_QIN_QIONG &&
            rotationBinding.mode == TheaterRotationMode.OFF
        if (switchedIntoEink && atDefaultStatic) {
            currentOnSelect(TheaterMatchup.EINK_POETRY_SCROLL)
        }
        previousIsEink = isEink
    }
    LaunchedEffect(configuredMatchup, rotationBinding.mode, rotationBinding.intervalSeconds, manualJumpSeq, isEink) {
        val synced = runtime.rotator.syncConfig(
            configuredMatchup = configuredMatchup,
            mode = rotationBinding.mode,
            manualJumpSeq = manualJumpSeq,
            intervalSeconds = rotationBinding.intervalSeconds
        )
        val nextIsEink = isEink || synced.isEinkInk
        runtime.coordinator.setActiveMatchup(synced)
        if (nextIsEink) {
            runtime.renderState.value = runtime.discreteDriver.onMatchupChanged(
                currentClockMs(),
                synced,
                currentWallClockTime(),
                runtime.renderState.value
            )
        }
        currentOnSynced(synced, if (nextIsEink) 0f else runtime.rotator.veilProgress)
    }
}
