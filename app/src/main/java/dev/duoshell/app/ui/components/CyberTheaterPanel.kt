/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import dev.duoshell.app.feedback.KeyFeedbackController
import dev.duoshell.app.platform.MonotonicClock
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.settings.IdleProtectionStage
import dev.duoshell.app.settings.TheaterMatchup
import dev.duoshell.app.settings.TheaterRotationMode
import dev.duoshell.app.ssh.ShellSession
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.LocalChineseVariant
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalEinkKaleidoAccent
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.ParchmentColors
import dev.duoshell.app.ui.theme.isEink
import dev.duoshell.app.ui.theme.isParchment
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val DEG_TO_RAD = (PI / 180.0).toFloat()

private object TheaterColors {
    val Emerald = Color(0xFF00F59B)
    val EmeraldCore = Color(0xFFD8FFF2)
    val Cyan = Color(0xFF00E0FF)
    val CyberGold = Color(0xFFFFB000)
    val SolarAmber = Color(0xFFFFD54F)
    val GoldCore = Color(0xFFFFF8E1)
    val NeonPink = Color(0xFFFF38BC)
    val NeonPinkSoft = Color(0xFFFF80D5)
    val KryptonBlue = Color(0xFF19A8FF)
    val KryptonCore = Color(0xFFD9F5FF)
    val Scarlet = Color(0xFFFF1E4D)
    val ScarletBright = Color(0xFFFF6B81)
    val LaserCore = Color(0xFFFFEDF2)
    val ArenaVoidTop = Color(0xFF070814)
    val ArenaVoidBottom = Color(0xFF0E1328)
}

internal enum class TheaterViewportTier {
    TINY_FALLBACK,
    COMPACT_BANNER,
    FULL_STAGE
}

internal fun resolveTheaterViewportTier(maxWidthDp: Float, maxHeightDp: Float): TheaterViewportTier {
    if (!maxWidthDp.isFinite() || !maxHeightDp.isFinite()) {
        return TheaterViewportTier.TINY_FALLBACK
    }
    return when {
        maxWidthDp < 68f || maxHeightDp < 40f -> TheaterViewportTier.TINY_FALLBACK
        maxHeightDp < 76f -> TheaterViewportTier.COMPACT_BANNER
        else -> TheaterViewportTier.FULL_STAGE
    }
}

internal fun theaterIntensityLabel(intensity: BattleIntensity): String = when (intensity) {
    BattleIntensity.STANDOFF -> "STANDOFF"
    BattleIntensity.SKIRMISH -> "SKIRMISH"
    BattleIntensity.CLIMAX -> "CLIMAX"
    BattleIntensity.FINISHER -> "FINISHER"
}

internal fun theaterIntensityAccent(intensity: BattleIntensity): Color = when (intensity) {
    BattleIntensity.STANDOFF -> TheaterColors.Cyan
    BattleIntensity.SKIRMISH -> TheaterColors.CyberGold
    BattleIntensity.CLIMAX -> TheaterColors.NeonPink
    BattleIntensity.FINISHER -> TheaterColors.Emerald
}

private data class TheaterPaletteColors(
    val accent: Color,
    val leftTint: Color,
    val rightTint: Color
)

private val THEATER_PALETTE_COLORS: Map<TheaterMatchup, TheaterPaletteColors> = mapOf(
    TheaterMatchup.GUAN_YU_VS_QIN_QIONG to TheaterPaletteColors(
        accent = TheaterColors.Emerald,
        leftTint = TheaterColors.Emerald,
        rightTint = TheaterColors.CyberGold
    ),
    TheaterMatchup.WUKONG_VS_SUPERMAN to TheaterPaletteColors(
        accent = TheaterColors.NeonPink,
        leftTint = TheaterColors.CyberGold,
        rightTint = TheaterColors.Scarlet
    ),
    TheaterMatchup.CYBER_DUNGEON_ROGUE to TheaterPaletteColors(
        accent = TheaterColors.CyberGold,
        leftTint = TheaterColors.Emerald,
        rightTint = TheaterColors.Scarlet
    ),
    TheaterMatchup.NEON_PACHINKO_REACTOR to TheaterPaletteColors(
        accent = TheaterColors.Cyan,
        leftTint = TheaterColors.Cyan,
        rightTint = TheaterColors.NeonPink
    ),
    TheaterMatchup.ORBITAL_MISSILE_DEFENSE to TheaterPaletteColors(
        accent = TheaterColors.KryptonBlue,
        leftTint = TheaterColors.KryptonBlue,
        rightTint = TheaterColors.Emerald
    ),
    TheaterMatchup.CYBER_BONGO_CAT to TheaterPaletteColors(
        accent = TheaterColors.NeonPinkSoft,
        leftTint = TheaterColors.NeonPinkSoft,
        rightTint = TheaterColors.Cyan
    ),
    TheaterMatchup.GHIBLI_MEADOW_TRAIN to TheaterPaletteColors(
        accent = Color(0xFF7AE582),
        leftTint = Color(0xFF56B4E9),
        rightTint = Color(0xFF6BCB77)
    ),
    TheaterMatchup.CALCIFER_COZY_HEARTH to TheaterPaletteColors(
        accent = Color(0xFFFF8C42),
        leftTint = Color(0xFFFF5E3A),
        rightTint = Color(0xFFFFC145)
    ),
    TheaterMatchup.MAGICAL_STAR_CIRCLE to TheaterPaletteColors(
        accent = Color(0xFFFF8EC7),
        leftTint = Color(0xFFFF8EC7),
        rightTint = Color(0xFFFFDF73)
    ),
    TheaterMatchup.LOFI_RAINY_STUDY to TheaterPaletteColors(
        accent = Color(0xFF90CDF4),
        leftTint = Color(0xFF2E3D6B),
        rightTint = Color(0xFFF6BD60)
    ),
    TheaterMatchup.SKY_SAKURA_ISLAND to TheaterPaletteColors(
        accent = Color(0xFFFF9EBB),
        leftTint = Color(0xFF4CA9DF),
        rightTint = Color(0xFFFFB5B5)
    ),
    TheaterMatchup.SKETCH_PHYSICS_SANDBOX to TheaterPaletteColors(
        accent = Color(0xFF00E0FF),
        leftTint = Color(0xFF00E0FF),
        rightTint = Color(0xFFFF38BC)
    ),
    TheaterMatchup.EINK_POETRY_SCROLL to TheaterPaletteColors(
        accent = EinkMonochromeColors.PureBlack,
        leftTint = EinkMonochromeColors.PureBlack,
        rightTint = EinkMonochromeColors.PureBlack
    ),
    TheaterMatchup.EINK_ZEN_BAMBOO to TheaterPaletteColors(
        accent = EinkMonochromeColors.PureBlack,
        leftTint = EinkMonochromeColors.PureBlack,
        rightTint = EinkMonochromeColors.PureBlack
    ),
    TheaterMatchup.EINK_FLIP_HOURGLASS to TheaterPaletteColors(
        accent = EinkMonochromeColors.PureBlack,
        leftTint = EinkMonochromeColors.PureBlack,
        rightTint = EinkMonochromeColors.PureBlack
    ),
    TheaterMatchup.EINK_BONSAI_GROWTH to TheaterPaletteColors(
        accent = EinkMonochromeColors.PureBlack,
        leftTint = EinkMonochromeColors.PureBlack,
        rightTint = EinkMonochromeColors.PureBlack
    )
)

private fun matchupAccentColor(matchup: TheaterMatchup): Color =
    THEATER_PALETTE_COLORS[matchup]?.accent ?: TheaterColors.Cyan

private fun resolveMatchupBottomRim(matchup: TheaterMatchup): Color =
    if (matchup == TheaterMatchup.GUAN_YU_VS_QIN_QIONG) {
        TheaterColors.CyberGold.copy(alpha = 0.78f)
    } else {
        matchupAccentColor(matchup).copy(alpha = 0.82f)
    }

private val LocalArenaStageState = compositionLocalOf { ArenaStageState() }
private val LocalTheaterCartridgeState = compositionLocalOf { TheaterCartridgeState() }
private val LocalTheaterEinkStyle = compositionLocalOf { false }
internal val LocalSketchTheaterSceneJson = compositionLocalOf { "" }

private class TheaterVectorScratch {
    val pathA = Path()
    val pathB = Path()
    val pathC = Path()
    val pathD = Path()
    var stageState: ArenaStageState = ArenaStageState()
}

@Composable
private fun BindTheaterSignalEffects(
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
private fun BindOrbitalTelemetryEffect(
    coordinator: BattleFrameCoordinator,
    matchup: TheaterMatchup,
    sessionId: String?,
    shouldAnimate: Boolean
) {
    val usesTelemetry = matchup == TheaterMatchup.ORBITAL_MISSILE_DEFENSE ||
        matchup == TheaterMatchup.SKY_SAKURA_ISLAND
    val telemetryState = LocalTheaterTelemetryState.current
    val latestSnapshot = if (shouldAnimate && usesTelemetry) {
        telemetryState?.snapshotFor(sessionId)
    } else {
        null
    }
    LaunchedEffect(coordinator, shouldAnimate, matchup, latestSnapshot) {
        if (shouldAnimate && usesTelemetry) {
            coordinator.updateOrbitalTelemetry(latestSnapshot.toOrbitalFeed())
        }
    }
}

private data class DiscreteEinkStepConfig(
    val shouldDiscreteStep: Boolean,
    val effectiveMatchup: TheaterMatchup,
    val activeSession: ShellSession?,
    val rotationMode: TheaterRotationMode,
    val intervalSeconds: Int,
    val clockMs: () -> Long,
    val onAutoRotateInterval: () -> Unit
)

private suspend fun kotlinx.coroutines.CoroutineScope.runEinkTrailingWait(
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
    session: ShellSession,
    clockMs: () -> Long,
    onStep: (TerminalToneHint) -> Unit
) {
    val throttle = EinkDiscreteThrottle(cooldownMs = EINK_TERMINAL_THROTTLE_MS)
    var trailingJob: Job? = null
    kotlinx.coroutines.coroutineScope {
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
private fun BindDiscreteEinkEffects(
    driver: EinkDiscreteSteppingDriver,
    renderState: androidx.compose.runtime.MutableState<BattlePublishState>,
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
            renderState.value = driver.onKeyImpulse(
                nowMs = config.clockMs(),
                impulse = impulse,
                currentState = renderState.value
            )
        }
    }

    LaunchedEffect(config.activeSession?.id, config.shouldDiscreteStep) {
        val session = config.activeSession
        if (!config.shouldDiscreteStep || session == null) return@LaunchedEffect
        collectEinkTerminalOutputs(session, config.clockMs) { tone ->
            renderState.value = driver.onTerminalUpdate(
                nowMs = config.clockMs(),
                tone = tone,
                currentState = renderState.value
            )
        }
    }

    LaunchedEffect(config.shouldDiscreteStep, config.effectiveMatchup) {
        if (!config.shouldDiscreteStep || config.effectiveMatchup != TheaterMatchup.EINK_FLIP_HOURGLASS) {
            return@LaunchedEffect
        }
        while (isActive) {
            val wallNow = currentWallClockTime()
            driver.onMinuteTick(
                nowMs = config.clockMs(),
                hour = wallNow.hour,
                minute = wallNow.minute,
                currentState = renderState.value
            )?.let { updated -> renderState.value = updated }
            delay(wallNow.msUntilNextMinute)
        }
    }

    LaunchedEffect(
        config.shouldDiscreteStep,
        config.rotationMode,
        config.intervalSeconds,
        config.effectiveMatchup
    ) {
        if (!config.shouldDiscreteStep) return@LaunchedEffect
        val pool = config.rotationMode.pool()
        if (config.rotationMode == TheaterRotationMode.OFF || pool.size <= 1) return@LaunchedEffect
        val waitMs = dev.duoshell.app.settings.sanitizeTheaterRotationSeconds(config.intervalSeconds) * 1_000L
        delay(waitMs)
        config.onAutoRotateInterval()
    }
}

/**
 * 0-KB pure Jetpack Compose Canvas arcade fighter easter-egg theater synchronized with active
 * SSH terminal render cadence (`renderVersion`) and tap-boost combos.
 *
 * Strictly halts animation and render-event collection (0 fps, 0 CPU/GPU wakeups) whenever:
 * - the panel is hidden / collapsed,
 * - OLED protection leaves [IdleProtectionStage.ACTIVE], or
 * - [LocalLifecycleOwner] drops below [Lifecycle.State.STARTED].
 */
@Composable
fun CyberTheaterPanel(
    activeSession: ShellSession?,
    protectionStage: IdleProtectionStage,
    matchup: TheaterMatchup,
    onSelectMatchup: (TheaterMatchup) -> Unit,
    onMarkInteraction: () -> Unit,
    modifier: Modifier = Modifier,
    isVisible: Boolean = true,
    hapticEnabled: Boolean = true,
    hapticStrength: Int = AppSettings.DEFAULT_HAPTIC_STRENGTH,
    feedbackController: KeyFeedbackController? = null,
    clockMs: () -> Long = MonotonicClock::nowMs
) {
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val isGlass = visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS
    val isParchment = visualTheme.isParchment
    val isEink = visualTheme.isEink

    val initSeed = remember { MonotonicClock.nowNanos() }
    val cartridgeHub = remember { TheaterCartridgeHub(seed = initSeed xor 0x52E81A9C3F046D73L) }
    val coordinator = remember {
        BattleFrameCoordinator(
            boutSimulator = EmergentBoutSimulator(seed = initSeed),
            stageEvolution = BattleStageEvolution(seed = initSeed xor 0x6B4591D37E2A5C0BL),
            cartridgeHub = cartridgeHub
        )
    }
    val discreteDriver = remember { EinkDiscreteSteppingDriver(coordinator, cartridgeHub) }
    val tempoWakeSignal = remember { Channel<Unit>(Channel.CONFLATED) }
    val renderStateState = remember { mutableStateOf(coordinator.initialState(clockMs())) }
    var renderState by renderStateState
    val snapshot = renderState.snapshot
    val boutSnapshot = renderState.bout
    val battlePhaseSec = renderState.phaseSec
    val lastBurstPhaseSec = renderState.lastBurstPhaseSec

    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateAsState()
    val currentClockMs by rememberUpdatedState(clockMs)
    val currentOnMarkInteraction by rememberUpdatedState(onMarkInteraction)
    val currentFeedback by rememberUpdatedState(feedbackController)
    val currentHapticEnabled by rememberUpdatedState(hapticEnabled)
    val currentHapticStrength by rememberUpdatedState(hapticStrength)
    val rotationBinding = LocalTheaterRotationBinding.current
    val currentRotationBinding by rememberUpdatedState(rotationBinding)
    val rotator = remember { TheaterAutoRotator(initialMatchup = matchup) }
    val signalBus = LocalTheaterSignalBus.current
    val panelToken = remember { Any() }
    val manualJumpSeq = signalBus?.manualJumpSeq?.collectAsState()?.value ?: 0L
    var effectiveMatchup by remember { mutableStateOf(matchup) }
    var transitionVeil by remember { mutableStateOf(0f) }
    var previousIsEink by remember { mutableStateOf(isEink) }

    val useEinkStyle = isEink || effectiveMatchup.isEinkInk
    val corner = if (isGlass && !useEinkStyle) 10.dp else 8.dp
    val panelVisualTheme = if (useEinkStyle) DeckVisualTheme.EINK_MONOCHROME else visualTheme
    val sketchTheaterSceneJson = LocalSketchTheaterSceneJson.current

    LaunchedEffect(coordinator, sketchTheaterSceneJson) {
        coordinator.updateSketchPhysicsScene(sketchTheaterSceneJson)
        val syncedSnapshot = cartridgeHub.currentSketchPhysicsSnapshot()
        if (renderState.cartridge.sketchPhysics != syncedSnapshot) {
            renderState = renderState.copy(
                cartridge = renderState.cartridge.copy(sketchPhysics = syncedSnapshot)
            )
        }
    }

    LaunchedEffect(isEink) {
        if (!previousIsEink &&
            isEink &&
            matchup == TheaterMatchup.GUAN_YU_VS_QIN_QIONG &&
            rotationBinding.mode == TheaterRotationMode.OFF
        ) {
            onSelectMatchup(TheaterMatchup.EINK_POETRY_SCROLL)
        }
        previousIsEink = isEink
    }

    LaunchedEffect(matchup, rotationBinding.mode, rotationBinding.intervalSeconds, manualJumpSeq, isEink) {
        val synced = rotator.syncConfig(
            configuredMatchup = matchup,
            mode = rotationBinding.mode,
            manualJumpSeq = manualJumpSeq,
            intervalSeconds = rotationBinding.intervalSeconds
        )
        effectiveMatchup = synced
        val nextIsEink = isEink || synced.isEinkInk
        transitionVeil = if (nextIsEink) 0f else rotator.veilProgress
        coordinator.setActiveMatchup(synced)
        if (nextIsEink) {
            renderState = discreteDriver.onMatchupChanged(
                nowMs = currentClockMs(),
                matchup = synced,
                wallClock = currentWallClockTime(),
                currentState = renderState
            )
        }
    }
    LaunchedEffect(signalBus, effectiveMatchup) {
        signalBus?.reportDisplayedMatchup(panelToken, effectiveMatchup)
    }
    DisposableEffect(signalBus, panelToken) {
        onDispose {
            signalBus?.clearDisplayedMatchup(panelToken)
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(corner))
            .liquidGlassPanel(
                visualTheme = panelVisualTheme,
                intensity = intensity,
                cornerRadius = corner,
                classicFill = when {
                    useEinkStyle -> EinkMonochromeColors.PureWhite
                    isParchment -> ParchmentColors.PanelBg
                    else -> CyberColors.CardBg
                },
                classicBorder = when {
                    useEinkStyle -> EinkMonochromeColors.PureBlack
                    snapshot.intensity == BattleIntensity.CLIMAX -> TheaterColors.NeonPink
                    isParchment -> ParchmentColors.Border
                    else -> CyberColors.KeyBorder
                },
                glassFill = NeonGlassColors.GlassUtilityBase.copy(alpha = 0.54f),
                topLeftRim = theaterIntensityAccent(snapshot.intensity).copy(
                    alpha = (0.52f + 0.36f * intensity).coerceIn(0f, 0.92f)
                ),
                bottomRightRim = resolveMatchupBottomRim(effectiveMatchup),
                topSheenAlpha = if (snapshot.intensity == BattleIntensity.CLIMAX) 0.20f else 0.11f,
                strokeWidthDp = 1.2.dp
            )
    ) {
        val viewportTier = resolveTheaterViewportTier(
            maxWidthDp = maxWidth.value,
            maxHeightDp = maxHeight.value
        )
        val policy = resolveTheaterRenderingPolicy(
            isEinkTheme = isEink,
            matchup = effectiveMatchup,
            visibility = TheaterPanelVisibility(
                isVisible = isVisible,
                viewportTier = viewportTier,
                protectionStage = protectionStage,
                isLifecycleStarted = lifecycleState.isAtLeast(Lifecycle.State.STARTED)
            )
        )
        val shouldAnimate = policy.shouldAnimate
        val shouldDiscreteStep = policy.shouldDiscreteStep

        BindTheaterSignalEffects(
            coordinator = coordinator,
            matchup = effectiveMatchup,
            shouldAnimate = shouldAnimate,
            wakeSignal = tempoWakeSignal
        )
        BindOrbitalTelemetryEffect(
            coordinator = coordinator,
            matchup = effectiveMatchup,
            sessionId = activeSession?.id,
            shouldAnimate = shouldAnimate || shouldDiscreteStep
        )
        BindDiscreteEinkEffects(
            driver = discreteDriver,
            renderState = renderStateState,
            config = DiscreteEinkStepConfig(
                shouldDiscreteStep = shouldDiscreteStep,
                effectiveMatchup = effectiveMatchup,
                activeSession = activeSession,
                rotationMode = rotationBinding.mode,
                intervalSeconds = rotationBinding.intervalSeconds,
                clockMs = currentClockMs,
                onAutoRotateInterval = {
                    val next = rotator.onManualAdvance(currentRotationBinding.mode)
                    effectiveMatchup = next
                    transitionVeil = if (isEink || next.isEinkInk) 0f else rotator.veilProgress
                    renderState = discreteDriver.onMatchupChanged(
                        nowMs = currentClockMs(),
                        matchup = next,
                        wallClock = currentWallClockTime(),
                        currentState = renderState
                    )
                }
            )
        )

        // Terminal output stream -> non-Compose tempo engine (UI publishes solely on pacer-granted frames)
        LaunchedEffect(activeSession?.id, shouldAnimate) {
            if (!shouldAnimate) return@LaunchedEffect
            val session = activeSession ?: return@LaunchedEffect
            session.emulator.renderVersion.drop(1).collect {
                coordinator.recordTerminalTone(classifyTerminalRowTone(session.emulator))
                if (coordinator.recordTerminalUpdate(currentClockMs())) {
                    tempoWakeSignal.trySend(Unit)
                }
            }
        }

        // Frame pacing loop (~25fps STANDOFF, ~45fps SKIRMISH, ~40fps FINISHER, <=60fps CLIMAX, 0fps sleeping)
        LaunchedEffect(shouldAnimate) {
            if (!shouldAnimate) {
                coordinator.onDeactivate()
                rotator.onDeactivate()
                return@LaunchedEffect
            }
            val startMs = currentClockMs()
            coordinator.onActivate(startMs)
            rotator.onActivate(startMs)
            while (isActive) {
                while (tempoWakeSignal.tryReceive().isSuccess) {
                    // Drain already-queued wakeups before awaiting the next frame vsync.
                }
                var nextSleepMs = 0L
                withFrameNanos { frameNanos ->
                    val frameMs = currentClockMs()
                    val decision = coordinator.onFrame(
                        frameNanos = frameNanos,
                        nowMs = frameMs,
                        currentState = renderState
                    )
                    if (decision.published) {
                        val binding = currentRotationBinding
                        val (nextMatchup, nextVeil) = rotator.onFrameStep(
                            nowMs = frameMs,
                            mode = binding.mode,
                            intervalSeconds = binding.intervalSeconds,
                            isHighMoment = isTheaterHighMoment(effectiveMatchup, decision.state)
                        )
                        if (nextMatchup != effectiveMatchup) {
                            coordinator.setActiveMatchup(nextMatchup)
                            effectiveMatchup = nextMatchup
                        }
                        transitionVeil = if (isEink || nextMatchup.isEinkInk) 0f else nextVeil
                        renderState = decision.state
                    }
                    nextSleepMs = decision.nextPreWaitMs
                }
                if (nextSleepMs > 0L) {
                    withTimeoutOrNull(nextSleepMs) {
                        tempoWakeSignal.receive()
                    }
                }
            }
        }

        val triggerBoost: () -> Unit = {
            currentOnMarkInteraction()
            currentFeedback?.onTrackpadTick(currentHapticEnabled, currentHapticStrength)
            if (policy.useEinkStyle) {
                if (policy.shouldDiscreteStep) {
                    renderState = discreteDriver.onTapBoost(currentClockMs(), renderState)
                }
            } else if (coordinator.triggerTapBoost(currentClockMs())) {
                tempoWakeSignal.trySend(Unit)
            }
        }

        val toggleMatchup: () -> Unit = {
            currentOnMarkInteraction()
            currentFeedback?.onTrackpadTick(currentHapticEnabled, currentHapticStrength)
            val next = rotator.onManualAdvance(currentRotationBinding.mode)
            effectiveMatchup = next
            val nextIsEink = isEink || next.isEinkInk
            transitionVeil = if (nextIsEink) 0f else rotator.veilProgress
            coordinator.setActiveMatchup(next)
            if (nextIsEink) {
                renderState = discreteDriver.onMatchupChanged(
                    nowMs = currentClockMs(),
                    matchup = next,
                    wallClock = currentWallClockTime(),
                    currentState = renderState
                )
            }
            onSelectMatchup(next)
        }

        val currentSignalBus by rememberUpdatedState(signalBus)
        val currentEffectiveMatchup by rememberUpdatedState(effectiveMatchup)
        val currentConfiguredMatchup by rememberUpdatedState(matchup)
        val currentOnSelectMatchup by rememberUpdatedState(onSelectMatchup)
        val syncedRotationBinding = remember(rotationBinding.mode, rotationBinding.intervalSeconds) {
            TheaterRotationBinding(
                mode = rotationBinding.mode,
                intervalSeconds = rotationBinding.intervalSeconds,
                onSelectMode = { nextMode ->
                    currentOnMarkInteraction()
                    currentFeedback?.onTrackpadTick(currentHapticEnabled, currentHapticStrength)
                    val displayedNow = currentEffectiveMatchup
                    if (currentSignalBus == null &&
                        nextMode == TheaterRotationMode.OFF &&
                        displayedNow != currentConfiguredMatchup
                    ) {
                        currentOnSelectMatchup(displayedNow)
                    }
                    currentRotationBinding.onSelectModePinned(nextMode, displayedNow)
                }
            )
        }

        when (viewportTier) {
            TheaterViewportTier.TINY_FALLBACK -> {
                TheaterTinyFallback(modifier = Modifier.fillMaxSize())
            }
            TheaterViewportTier.COMPACT_BANNER -> {
                CompositionLocalProvider(
                    LocalTheaterRotationBinding provides syncedRotationBinding,
                    LocalTheaterEinkStyle provides useEinkStyle
                ) {
                    TheaterCompactBanner(
                        matchup = effectiveMatchup,
                        snapshot = snapshot,
                        battlePhaseSec = battlePhaseSec,
                        onToggleMatchup = toggleMatchup,
                        onTapBoost = triggerBoost,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            TheaterViewportTier.FULL_STAGE -> {
                CompositionLocalProvider(
                    LocalArenaStageState provides renderState.stage,
                    LocalTheaterCartridgeState provides renderState.cartridge,
                    LocalTheaterRotationBinding provides syncedRotationBinding,
                    LocalTheaterTransitionVeil provides transitionVeil,
                    LocalTheaterEinkStyle provides useEinkStyle
                ) {
                    TheaterFullStage(
                        matchup = effectiveMatchup,
                        snapshot = snapshot,
                        boutSnapshot = boutSnapshot,
                        battlePhaseSec = battlePhaseSec,
                        lastBurstPhaseSec = lastBurstPhaseSec,
                        isNarrowWidth = maxWidth < 210.dp,
                        onToggleMatchup = toggleMatchup,
                        onTapBoost = triggerBoost,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}

@Composable
private fun TheaterTinyFallback(modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
    ) {
        Text(
            text = "🎭",
            fontSize = with(density) { 12.dp.toSp() },
            maxLines = 1
        )
    }
}

@Composable
private fun TheaterCompactBanner(
    matchup: TheaterMatchup,
    snapshot: BattleTempoSnapshot,
    battlePhaseSec: Float,
    onToggleMatchup: () -> Unit,
    onTapBoost: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isEinkVisuals = LocalTheaterEinkStyle.current || LocalDeckVisualTheme.current.isEink || matchup.isEinkInk
    Box(
        modifier = modifier
            .clipToBounds()
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onTapBoost
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (isEinkVisuals) {
                drawRect(color = EinkMonochromeColors.PureWhite)
            } else {
                drawTheaterAmbientBackground(
                    matchup = matchup,
                    intensity = snapshot.intensity,
                    phaseSec = battlePhaseSec,
                    isCompactBanner = true
                )
            }
        }
        val rotationBinding = LocalTheaterRotationBinding.current
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp, vertical = 4.dp)
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            MatchupCapsuleChip(
                matchup = matchup,
                onClick = onToggleMatchup
            )
            RotationModeCapsuleChip(
                mode = rotationBinding.mode,
                compactOnly = true,
                onClick = { rotationBinding.onSelectMode(rotationBinding.mode.nextMode()) },
                isEinkStyle = isEinkVisuals
            )
            IntensityBadgeChip(intensity = snapshot.intensity)
            if (snapshot.comboCount > 0) {
                ComboPulseBadge(
                    comboCount = snapshot.comboCount,
                    intensity = snapshot.intensity,
                    phaseSec = battlePhaseSec,
                    compactText = true
                )
            }
        }
    }
}

@Composable
private fun TheaterFullStage(
    matchup: TheaterMatchup,
    snapshot: BattleTempoSnapshot,
    boutSnapshot: EmergentBoutSnapshot,
    battlePhaseSec: Float,
    lastBurstPhaseSec: Float,
    isNarrowWidth: Boolean,
    onToggleMatchup: () -> Unit,
    onTapBoost: () -> Unit,
    modifier: Modifier = Modifier
) {
    val stageState = LocalArenaStageState.current
    val cartridgeState = LocalTheaterCartridgeState.current
    val rotationBinding = LocalTheaterRotationBinding.current
    val transitionVeil = LocalTheaterTransitionVeil.current
    val isEinkVisuals = LocalTheaterEinkStyle.current || LocalDeckVisualTheme.current.isEink || matchup.isEinkInk
    val scratch = remember { TheaterVectorScratch() }
    scratch.stageState = stageState
    val tapInteraction = remember { MutableInteractionSource() }

    // Full-bleed stage with floating top HUD so characters and aerial arcs fill 100% of height
    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .clickable(
                interactionSource = tapInteraction,
                indication = null,
                onClick = onTapBoost
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (isEinkVisuals) {
                drawRect(color = EinkMonochromeColors.PureWhite)
            } else {
                drawTheaterAmbientBackground(
                    matchup = matchup,
                    intensity = snapshot.intensity,
                    phaseSec = battlePhaseSec,
                    isCompactBanner = false
                )
            }
            if (matchup.isArcadeFighter) {
                drawEvolvedStageBackdrop(
                    stageState = scratch.stageState,
                    intensity = snapshot.intensity,
                    phaseSec = battlePhaseSec,
                    scratchPath = scratch.pathA
                )
                drawScaledArenaStage(
                    matchup = matchup,
                    snapshot = snapshot,
                    boutSnapshot = boutSnapshot,
                    phaseSec = battlePhaseSec,
                    lastBurstPhaseSec = lastBurstPhaseSec,
                    scratch = scratch
                )
                drawPostureTugOfWarBar(
                    stageState = scratch.stageState,
                    matchup = matchup,
                    phaseSec = battlePhaseSec
                )
            } else if (matchup == TheaterMatchup.SKETCH_PHYSICS_SANDBOX) {
                drawSketchPhysicsStage(
                    snapshot = cartridgeState.sketchPhysics,
                    isEinkStyle = isEinkVisuals,
                    phaseSec = battlePhaseSec,
                    scratchPath = scratch.pathA
                )
            } else {
                drawCartridgeArenaStage(
                    matchup = matchup,
                    cartridge = cartridgeState,
                    intensity = snapshot.intensity,
                    phaseSec = battlePhaseSec,
                    scratchPath = scratch.pathA
                )
            }
            if (!isEinkVisuals) {
                drawTheaterTransitionVeil(
                    veilProgress = transitionVeil,
                    accent = matchupAccentColor(matchup)
                )
            }
        }

        if (matchup == TheaterMatchup.EINK_POETRY_SCROLL) {
            EinkPoetryScrollOverlay(
                scroll = cartridgeState.einkPoetryScroll,
                isNarrowWidth = isNarrowWidth,
                modifier = Modifier.align(Alignment.TopStart)
            )
        }

        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 5.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                MatchupCapsuleChip(
                    matchup = matchup,
                    onClick = onToggleMatchup,
                    modifier = Modifier.weight(1f, fill = false)
                )
                RotationModeCapsuleChip(
                    mode = rotationBinding.mode,
                    compactOnly = isNarrowWidth,
                    onClick = { rotationBinding.onSelectMode(rotationBinding.mode.nextMode()) },
                    isEinkStyle = isEinkVisuals
                )
            }
            if (snapshot.comboCount > 0) {
                ComboPulseBadge(
                    comboCount = snapshot.comboCount,
                    intensity = snapshot.intensity,
                    phaseSec = battlePhaseSec,
                    compactText = isNarrowWidth
                )
            }
            IntensityBadgeChip(intensity = snapshot.intensity)
        }
    }
}

private val EINK_KALEIDO_SEAL_RED = Color(0xFFB8332A)

@Composable
private fun EinkPoetryScrollOverlay(
    scroll: EinkPoetryScrollSnapshot,
    isNarrowWidth: Boolean,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val appLanguage = LocalAppStrings.current.effectiveLanguage
    val chineseVariant = LocalChineseVariant.current
    val isKaleidoAccent = LocalEinkKaleidoAccent.current
    val monoFont = LocalCyberMonoFont.current
    val poem = remember(scroll.poemIndex, appLanguage, chineseVariant) {
        EinkPoetryCatalog.resolveDisplayPoem(
            index = scroll.poemIndex,
            appLanguage = appLanguage,
            chineseVariant = chineseVariant
        )
    }
    val revealedText = remember(poem, scroll.poemIndex, scroll.revealedChars, scroll.isComplete) {
        resolveRevealedPoetryText(poem, scroll)
    }
    val sealColor = if (isKaleidoAccent) EINK_KALEIDO_SEAL_RED else EinkMonochromeColors.PureBlack
    val compactTypography = isNarrowWidth || poem.isEnglish
    val verseSizeSp = with(density) { (if (compactTypography) 10.dp else 11.5.dp).toSp() }
    val verseLineHeightSp = with(density) { (if (compactTypography) 13.dp else 15.dp).toSp() }

    Column(
        modifier = modifier
            .fillMaxWidth(if (isNarrowWidth) 0.78f else 0.72f)
            .padding(start = 8.dp, end = 6.dp, top = 27.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        if (revealedText.isNotEmpty()) {
            Text(
                text = revealedText,
                color = EinkMonochromeColors.PureBlack,
                fontFamily = monoFont,
                fontWeight = FontWeight.Medium,
                fontSize = verseSizeSp,
                lineHeight = verseLineHeightSp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "— ${poem.poet}",
                color = EinkMonochromeColors.PureBlack,
                fontFamily = monoFont,
                fontSize = with(density) { 8.5.dp.toSp() },
                lineHeight = with(density) { 10.5.dp.toSp() },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (scroll.sealStamped) {
                EinkPoetrySealStamp(seal = poem.seal, sealColor = sealColor)
            }
        }
    }
}

@Composable
private fun EinkPoetrySealStamp(seal: String, sealColor: Color) {
    val density = LocalDensity.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .background(EinkMonochromeColors.PureWhite, RoundedCornerShape(2.dp))
            .border(1.2.dp, sealColor, RoundedCornerShape(2.dp))
            .padding(horizontal = 4.dp, vertical = 1.dp)
    ) {
        Text(
            text = seal,
            color = sealColor,
            fontFamily = LocalCyberMonoFont.current,
            fontWeight = FontWeight.Bold,
            fontSize = with(density) { 8.5.dp.toSp() },
            lineHeight = with(density) { 10.dp.toSp() },
            maxLines = 1
        )
    }
}

private fun resolveRevealedPoetryText(poem: ResolvedEinkPoem, scroll: EinkPoetryScrollSnapshot): String {
    if (scroll.isComplete) return poem.couplet
    if (scroll.revealedChars <= 0) return ""
    if (!poem.isEnglish) {
        return poem.couplet.take(scroll.revealedChars.coerceIn(0, poem.couplet.length))
    }
    val baseLen = EinkPoetryCatalog.poemAt(scroll.poemIndex).couplet.length.coerceAtLeast(1)
    val targetLen = ((scroll.revealedChars.toFloat() / baseLen) * poem.couplet.length)
        .roundToInt()
        .coerceIn(0, poem.couplet.length)
    return poem.couplet.take(targetLen)
}

@Composable
private fun MatchupCapsuleChip(matchup: TheaterMatchup, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val accent = matchupAccentColor(matchup)
    val isEinkStyle = LocalTheaterEinkStyle.current || LocalDeckVisualTheme.current.isEink || matchup.isEinkInk
    val chipColors = resolveTheaterHudChipColors(
        isEinkStyle = isEinkStyle,
        darkFill = Color(0xFF0A1022).copy(alpha = 0.78f),
        darkBorder = accent.copy(alpha = 0.72f),
        darkText = Color(0xFFF3F8FF)
    )
    val borderWidth = if (isEinkStyle) 1.dp else 0.85.dp
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(20.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(chipColors.fill)
            .border(borderWidth, chipColors.border, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp)
    ) {
        Text(
            text = LocalAppStrings.current.theaterMatchupLabel(matchup),
            color = chipColors.text,
            fontSize = with(density) { 8.5.dp.toSp() },
            lineHeight = with(density) { 10.dp.toSp() },
            fontWeight = FontWeight.SemiBold,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun IntensityBadgeChip(intensity: BattleIntensity, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val accent = theaterIntensityAccent(intensity)
    val bgAlpha = if (intensity == BattleIntensity.CLIMAX) 0.28f else 0.16f
    val isEinkStyle = LocalTheaterEinkStyle.current || LocalDeckVisualTheme.current.isEink
    val chipColors = resolveTheaterHudChipColors(
        isEinkStyle = isEinkStyle,
        darkFill = accent.copy(alpha = bgAlpha),
        darkBorder = accent.copy(alpha = 0.78f),
        darkText = accent
    )
    val borderWidth = if (isEinkStyle) 1.dp else 0.8.dp
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(19.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(chipColors.fill)
            .border(borderWidth, chipColors.border, RoundedCornerShape(5.dp))
            .padding(horizontal = 5.dp)
    ) {
        Text(
            text = LocalAppStrings.current.theaterIntensityLabel(intensity),
            color = chipColors.text,
            fontSize = with(density) { 8.dp.toSp() },
            lineHeight = with(density) { 9.5.dp.toSp() },
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun ComboPulseBadge(
    comboCount: Int,
    intensity: BattleIntensity,
    phaseSec: Float,
    compactText: Boolean,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val isEinkStyle = LocalTheaterEinkStyle.current || LocalDeckVisualTheme.current.isEink
    val pulse = if (!isEinkStyle && intensity == BattleIntensity.CLIMAX) {
        0.5f + 0.5f * abs(sin(phaseSec * 7.5f))
    } else {
        0.25f
    }
    val accent = if (intensity == BattleIntensity.CLIMAX) {
        TheaterColors.SolarAmber
    } else {
        TheaterColors.Cyan
    }
    val chipColors = resolveTheaterHudChipColors(
        isEinkStyle = isEinkStyle,
        darkFill = accent.copy(alpha = 0.14f + 0.18f * pulse),
        darkBorder = accent.copy(alpha = 0.65f + 0.3f * pulse),
        darkText = TheaterColors.GoldCore
    )
    val borderWidth = if (isEinkStyle) 1.dp else 0.8.dp
    val strings = LocalAppStrings.current
    val text = if (compactText) "×$comboCount" else "${strings.deck.theaterComboPrefix}$comboCount"
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(19.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(chipColors.fill)
            .border(borderWidth, chipColors.border, RoundedCornerShape(5.dp))
            .padding(horizontal = 5.dp)
    ) {
        Text(
            text = text,
            color = chipColors.text,
            fontSize = with(density) { 8.dp.toSp() },
            lineHeight = with(density) { 9.5.dp.toSp() },
            fontWeight = FontWeight.ExtraBold,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            softWrap = false
        )
    }
}

// ==================== PURE COMPOSE CANVAS RENDERER ====================

private fun DrawScope.drawTheaterAmbientBackground(
    matchup: TheaterMatchup,
    intensity: BattleIntensity,
    phaseSec: Float,
    isCompactBanner: Boolean
) {
    if (size.width <= 1f || size.height <= 1f) return

    val palette = THEATER_PALETTE_COLORS[matchup]
    val leftTint = palette?.leftTint ?: TheaterColors.Cyan
    val rightTint = palette?.rightTint ?: TheaterColors.Emerald
    val energyAlpha = when (intensity) {
        BattleIntensity.STANDOFF -> 0.11f
        BattleIntensity.SKIRMISH -> 0.19f
        BattleIntensity.CLIMAX -> 0.30f + 0.08f * sin(phaseSec * 9f)
        BattleIntensity.FINISHER -> 0.22f
    }.coerceIn(0.05f, 0.42f)

    // Deep night void backdrop filling 100% of stage height
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(TheaterColors.ArenaVoidTop, TheaterColors.ArenaVoidBottom)
        )
    )

    // Dual opposing fighter rim glows
    drawRect(
        brush = Brush.horizontalGradient(
            colors = listOf(
                leftTint.copy(alpha = energyAlpha * 0.72f),
                Color.Transparent,
                rightTint.copy(alpha = energyAlpha * 0.72f)
            )
        )
    )

    if (isCompactBanner) {
        val beamY = size.height * 0.82f
        val midX = size.width * (0.5f + 0.08f * sin(phaseSec * 4.5f))
        drawLine(
            color = leftTint.copy(alpha = 0.65f),
            start = Offset(0f, beamY),
            end = Offset(midX, beamY),
            strokeWidth = 2.2f
        )
        drawLine(
            color = rightTint.copy(alpha = 0.65f),
            start = Offset(midX, beamY),
            end = Offset(size.width, beamY),
            strokeWidth = 2.2f
        )
        drawCircle(
            color = TheaterColors.GoldCore.copy(alpha = energyAlpha * 2f),
            radius = if (intensity == BattleIntensity.CLIMAX) 8f else 4f,
            center = Offset(midX, beamY)
        )
        return
    }

    // Dynamic arcade action speed streaks in upper & mid stage
    if (intensity == BattleIntensity.SKIRMISH || intensity == BattleIntensity.CLIMAX) {
        val isClimax = intensity == BattleIntensity.CLIMAX
        val streakCount = if (isClimax) 8 else 4
        val streakAlpha = if (isClimax) 0.14f else 0.07f
        val scroll = (phaseSec * (if (isClimax) 180f else 110f)) % size.width.coerceAtLeast(1f)
        for (i in 0 until streakCount) {
            val x = ((i * size.width / streakCount.toFloat()) + scroll) % size.width
            val y = size.height * (0.14f + (i % 4) * 0.19f)
            drawLine(
                color = Color.White.copy(alpha = streakAlpha),
                start = Offset(x, y),
                end = Offset(x - size.width * 0.15f, y + 5f),
                strokeWidth = if (isClimax) 1.3f else 0.9f,
                cap = StrokeCap.Round
            )
        }
    }
}

private fun DrawScope.drawScaledArenaStage(
    matchup: TheaterMatchup,
    snapshot: BattleTempoSnapshot,
    boutSnapshot: EmergentBoutSnapshot,
    phaseSec: Float,
    lastBurstPhaseSec: Float,
    scratch: TheaterVectorScratch
) {
    if (size.width <= 1f || size.height <= 1f) return
    val metrics = resolveStageMetrics(size.width, size.height)
    val scale = metrics.scale
    if (!scale.isFinite() || scale <= 0f) return

    val impactPulse = computeImpactPulse(snapshot.intensity, phaseSec, lastBurstPhaseSec)
    val bout = projectBoutToStage(
        bout = boutSnapshot,
        matchup = matchup,
        snapshot = snapshot,
        phaseSec = phaseSec,
        metrics = metrics,
        impactPulse = impactPulse
    )

    val offsetX = (size.width - metrics.stageW * scale) * 0.5f + bout.cameraShakeX * scale
    val offsetY = (size.height - metrics.stageH * scale) * 0.5f + bout.cameraShakeY * scale

    withTransform({
        translate(left = offsetX, top = offsetY)
        scale(scaleX = scale, scaleY = scale, pivot = Offset.Zero)
    }) {
        drawStageGroundLine(
            metrics = metrics,
            intensity = snapshot.intensity
        )
        drawStagePreHeroEffects(
            stageState = scratch.stageState,
            metrics = metrics,
            bout = bout,
            phaseSec = phaseSec,
            scratchPath = scratch.pathD
        )
        when (matchup) {
            TheaterMatchup.GUAN_YU_VS_QIN_QIONG -> drawGuanYuVsQinQiong(
                bout = bout,
                metrics = metrics,
                snapshot = snapshot,
                phaseSec = phaseSec,
                scratch = scratch
            )
            TheaterMatchup.WUKONG_VS_SUPERMAN -> drawWukongVsSuperman(
                bout = bout,
                metrics = metrics,
                snapshot = snapshot,
                phaseSec = phaseSec,
                scratch = scratch
            )
            else -> Unit
        }
        drawStagePostHeroEffects(
            stageState = scratch.stageState,
            metrics = metrics,
            bout = bout,
            phaseSec = phaseSec,
            scratchPath = scratch.pathD
        )
    }
}

private fun DrawScope.drawStageGroundLine(metrics: StageMetrics, intensity: BattleIntensity) {
    val lineAlpha = when (intensity) {
        BattleIntensity.STANDOFF -> 0.24f
        BattleIntensity.SKIRMISH -> 0.34f
        BattleIntensity.CLIMAX -> 0.48f
        BattleIntensity.FINISHER -> 0.30f
    }
    val y = metrics.groundY
    drawLine(
        brush = Brush.horizontalGradient(
            colors = listOf(
                Color.Transparent,
                TheaterColors.Cyan.copy(alpha = lineAlpha),
                TheaterColors.Cyan.copy(alpha = lineAlpha),
                Color.Transparent
            )
        ),
        start = Offset(4f, y),
        end = Offset(metrics.stageW - 4f, y),
        strokeWidth = 1.2f,
        cap = StrokeCap.Round
    )
    // Tiny center arena mark & wall boundary corner ticks (zero vertical waste)
    val midX = metrics.stageW * 0.5f
    drawLine(
        color = TheaterColors.Cyan.copy(alpha = lineAlpha * 0.9f),
        start = Offset(midX - 6f, y),
        end = Offset(midX + 6f, y),
        strokeWidth = 2.0f,
        cap = StrokeCap.Round
    )
    drawLine(
        color = TheaterColors.Cyan.copy(alpha = lineAlpha * 0.65f),
        start = Offset(2f, y - 12f),
        end = Offset(2f, y),
        strokeWidth = 1.1f,
        cap = StrokeCap.Round
    )
    drawLine(
        color = TheaterColors.Cyan.copy(alpha = lineAlpha * 0.65f),
        start = Offset(metrics.stageW - 2f, y - 12f),
        end = Offset(metrics.stageW - 2f, y),
        strokeWidth = 1.1f,
        cap = StrokeCap.Round
    )
}

// ==================== MATCHUP 1: 关公战秦琼 (GUAN YU VS QIN QIONG) ====================

private fun DrawScope.drawGuanYuVsQinQiong(
    bout: BoutChoreographyFrame,
    metrics: StageMetrics,
    snapshot: BattleTempoSnapshot,
    phaseSec: Float,
    scratch: TheaterVectorScratch
) {
    val guan = bout.heroA
    val qin = bout.heroB
    val intensity = snapshot.intensity

    // Ground footwork dust & wall-rebound ripples
    drawFighterMobilityFeedback(guan, metrics, TheaterColors.Emerald, phaseSec)
    drawFighterMobilityFeedback(qin, metrics, TheaterColors.CyberGold, phaseSec)

    // 2D trajectory-aligned afterimages
    drawGuanYuAfterimages(guan, phaseSec, scratch)
    drawQinQiongAfterimages(qin, phaseSec, scratch)

    // Primary heroes
    val guanTip = drawGuanYuSilhouette(
        pose = guan,
        phaseSec = phaseSec,
        alphaScale = 1f,
        scratch = scratch
    )
    val qinMaceAnchor = drawQinQiongSilhouette(
        pose = qin,
        phaseSec = phaseSec,
        alphaScale = 1f,
        scratch = scratch
    )

    // Crescent Dragon Slash Arcs (青龙偃月刀月牙斩光弧)
    val showGuanSlash = guan.move == FighterMove.STEP_DASH ||
        guan.move == FighterMove.JUMP_STRIKE ||
        guan.move == FighterMove.LAUNCHER_ASCENT ||
        guan.move == FighterMove.AERIAL_RAVE ||
        guan.move == FighterMove.DIVING_SLAM ||
        guan.move == FighterMove.SOMERSAULT_CROSSUP ||
        guan.move == FighterMove.SUPER_CLASH
    if (showGuanSlash) {
        val arcCount = if (intensity == BattleIntensity.CLIMAX || guan.move == FighterMove.SUPER_CLASH) 3 else 1
        for (i in 0 until arcCount) {
            val arcRadius = 32f + i * 9f
            val arcCenter = Offset(
                guan.x + guan.facing * (24f + i * 5f),
                guan.footY - 48f - i * 4f
            )
            val baseAngle = if (guan.facing > 0f) -66f else 114f
            val sweepOsc = sin(phaseSec * 9.5f + i * 1.1f) * 20f
            val arcAlpha = if (intensity == BattleIntensity.CLIMAX) (0.85f - i * 0.22f) else 0.56f
            drawArc(
                color = TheaterColors.Cyan.copy(alpha = arcAlpha * 0.30f),
                startAngle = baseAngle + sweepOsc,
                sweepAngle = 118f,
                useCenter = false,
                topLeft = Offset(arcCenter.x - arcRadius, arcCenter.y - arcRadius),
                size = Size(arcRadius * 2f, arcRadius * 2f),
                style = Stroke(width = 8f - i * 1.4f, cap = StrokeCap.Round)
            )
            drawArc(
                color = TheaterColors.Emerald.copy(alpha = arcAlpha),
                startAngle = baseAngle + sweepOsc,
                sweepAngle = 118f,
                useCenter = false,
                topLeft = Offset(arcCenter.x - arcRadius, arcCenter.y - arcRadius),
                size = Size(arcRadius * 2f, arcRadius * 2f),
                style = Stroke(width = 3.0f, cap = StrokeCap.Round)
            )
            drawArc(
                color = TheaterColors.EmeraldCore.copy(alpha = arcAlpha * 0.9f),
                startAngle = baseAngle + sweepOsc + 14f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset(arcCenter.x - arcRadius, arcCenter.y - arcRadius),
                size = Size(arcRadius * 2f, arcRadius * 2f),
                style = Stroke(width = 1.2f, cap = StrokeCap.Round)
            )
        }
    }

    // Qin Qiong Dual-Mace Electric Guard Shield when defending / rebounding / super-clashing
    val showQinShield = qin.move == FighterMove.GUARD_SLIDE ||
        qin.move == FighterMove.AERIAL_RAVE ||
        qin.move == FighterMove.SUPER_CLASH ||
        qin.move == FighterMove.FINISHER_POSE
    if (showQinShield) {
        val finisherFade = if (intensity == BattleIntensity.FINISHER) {
            (snapshot.finisherRemainingMs / BATTLE_FINISHER_DURATION_MS.toFloat()).coerceIn(0f, 1f)
        } else {
            1f
        }
        val shieldRadius = (if (intensity == BattleIntensity.CLIMAX) 28f else 22f) *
            (0.85f + 0.18f * abs(sin(phaseSec * 12f))) * finisherFade
        val shieldAlpha = (if (intensity == BattleIntensity.CLIMAX) 0.86f else 0.56f) * finisherFade
        if (shieldRadius > 3f && shieldAlpha > 0.05f) {
            val sx = qin.x + qin.facing * 22f
            val sy = qin.footY - 46f
            scratch.pathA.reset()
            scratch.pathA.moveTo(sx, sy - shieldRadius)
            scratch.pathA.lineTo(sx + qin.facing * shieldRadius * 0.78f, sy)
            scratch.pathA.lineTo(sx, sy + shieldRadius)
            scratch.pathA.lineTo(sx - qin.facing * shieldRadius * 0.45f, sy)
            scratch.pathA.close()
            drawNeonPath(
                path = scratch.pathA,
                glowColor = TheaterColors.CyberGold,
                coreColor = TheaterColors.GoldCore,
                strokeWidth = 2.1f,
                alphaScale = shieldAlpha
            )
        }
    }

    // Super Clash Lightning bridge
    if (bout.clashKind == ClashVisualKind.SUPER_BEAM_STRUGGLE) {
        drawNeonLine(
            start = guanTip,
            end = Offset(bout.clashX, bout.clashY),
            glowColor = TheaterColors.Emerald,
            coreColor = TheaterColors.EmeraldCore,
            strokeWidth = 4.2f,
            alphaScale = 0.92f
        )
        drawNeonLine(
            start = qinMaceAnchor,
            end = Offset(bout.clashX, bout.clashY),
            glowColor = TheaterColors.CyberGold,
            coreColor = TheaterColors.GoldCore,
            strokeWidth = 4.2f,
            alphaScale = 0.92f
        )
    }

    drawArcadeClashVfx(
        bout = bout,
        metrics = metrics,
        colorA = TheaterColors.Emerald,
        colorB = TheaterColors.CyberGold,
        phaseSec = phaseSec,
        lightningPath = scratch.pathB
    )
}

private fun DrawScope.drawGuanYuAfterimages(pose: FighterPose, phaseSec: Float, scratch: TheaterVectorScratch) {
    val count = pose.afterimageCount
    if (count <= 0) return
    for (i in count downTo 1) {
        val alpha = (0.38f - i * 0.09f).coerceAtLeast(0.10f)
        val ghostPose = pose.copy(
            x = pose.x + pose.trailDx * i,
            footY = pose.footY + pose.trailDy * i,
            hitShakeX = 0f
        )
        drawGuanYuSilhouette(
            pose = ghostPose,
            phaseSec = phaseSec - i * 0.048f,
            alphaScale = alpha,
            scratch = scratch
        )
    }
}

private fun DrawScope.drawQinQiongAfterimages(pose: FighterPose, phaseSec: Float, scratch: TheaterVectorScratch) {
    val count = pose.afterimageCount
    if (count <= 0) return
    for (i in count downTo 1) {
        val alpha = (0.38f - i * 0.09f).coerceAtLeast(0.10f)
        val ghostPose = pose.copy(
            x = pose.x + pose.trailDx * i,
            footY = pose.footY + pose.trailDy * i,
            hitShakeX = 0f
        )
        drawQinQiongSilhouette(
            pose = ghostPose,
            phaseSec = phaseSec - i * 0.048f,
            alphaScale = alpha,
            scratch = scratch
        )
    }
}

/**
 * Draws articulated Guan Yu in canonical right-facing local space mirrored by [pose.facing]
 * and spun by [pose.bodySpinDeg]/[pose.torsoLeanDeg]. Returns world-space crescent blade tip.
 */
private fun DrawScope.drawGuanYuSilhouette(
    pose: FighterPose,
    phaseSec: Float,
    alphaScale: Float,
    scratch: TheaterVectorScratch
): Offset {
    val cx = pose.x + pose.hitShakeX
    val footY = pose.footY
    val drop = pose.crouchDepth * 9f + pose.kneeLift * 5f
    val hipY = footY - 33f + drop
    val shoulderY = hipY - 32f
    val headY = shoulderY - 14f
    val mirrorX = pose.facing < 0f
    val worldSpin = if (mirrorX) -pose.bodySpinDeg else pose.bodySpinDeg
    val waistPivot = Offset(cx, hipY)

    // Hand & Crescent Blade geometry in right-facing upper-body local space (pivoted at waistPivot)
    val bladeAngleRad = pose.weaponAngleDeg * DEG_TO_RAD
    val thrust = pose.weaponThrust * 8f
    val handLocal = Offset(
        cx + 15f + cos(bladeAngleRad) * 4f + thrust,
        shoulderY + 8f + sin(bladeAngleRad) * 5f
    )
    val dirX = cos(bladeAngleRad)
    val dirY = sin(bladeAngleRad)
    val perpX = -dirY
    val perpY = dirX
    val pommel = Offset(handLocal.x - dirX * 26f, handLocal.y - dirY * 26f)
    val collar = Offset(handLocal.x + dirX * (28f + thrust * 0.5f), handLocal.y + dirY * (28f + thrust * 0.5f))
    val tipLocal = Offset(collar.x + dirX * 24f + perpX * 4f, collar.y + dirY * 24f + perpY * 4f)
    val belly = Offset(collar.x + dirX * 14f - perpX * 12f, collar.y + dirY * 14f - perpY * 12f)

    withTransform({
        rotate(degrees = worldSpin, pivot = waistPivot)
        if (mirrorX) scale(scaleX = -1f, scaleY = 1f, pivot = waistPivot)
    }) {
        // Articulated Martial Legs (grounded stride OR airborne knee tuck)
        val stride = pose.legStride
        val lift = pose.kneeLift
        val frontKnee = Offset(cx + 11f + stride * 6f, hipY + 15f - lift * 9f)
        val frontFoot = Offset(cx + 12f + stride * 10f, footY - lift * 14f)
        val backKnee = Offset(cx - 10f - stride * 4f, hipY + 16f - lift * 5f)
        val backFoot = Offset(cx - 12f - stride * 9f, footY - lift * 8f)

        drawNeonLine(
            waistPivot + Offset(-3f, 0f),
            backKnee,
            TheaterColors.Emerald,
            TheaterColors.EmeraldCore,
            4.0f,
            alphaScale
        )
        drawNeonLine(backKnee, backFoot, TheaterColors.Emerald, TheaterColors.EmeraldCore, 3.6f, alphaScale)
        drawNeonLine(
            waistPivot + Offset(4f, 0f),
            frontKnee,
            TheaterColors.Cyan,
            TheaterColors.EmeraldCore,
            4.0f,
            alphaScale
        )
        drawNeonLine(frontKnee, frontFoot, TheaterColors.Cyan, TheaterColors.EmeraldCore, 3.6f, alphaScale)

        // Upper body & Crescent Blade lean together around waistPivot
        withTransform({
            rotate(degrees = pose.torsoLeanDeg, pivot = waistPivot)
        }) {
            // Armored Torso & Robe Hem
            scratch.pathA.reset()
            scratch.pathA.moveTo(cx - 10f, shoulderY)
            scratch.pathA.lineTo(cx + 12f, shoulderY + 1f)
            scratch.pathA.lineTo(cx + 9f, hipY + 2f)
            scratch.pathA.lineTo(cx - 11f, hipY + 3f)
            scratch.pathA.close()
            drawPath(scratch.pathA, color = TheaterColors.Emerald.copy(alpha = 0.18f * alphaScale))
            drawNeonPath(scratch.pathA, TheaterColors.Emerald, TheaterColors.EmeraldCore, 2.3f, alphaScale)

            // Cyber Tiger-Crest Helmet & Plume (虎头战盔冠缨)
            drawCircle(
                color = TheaterColors.Cyan.copy(alpha = 0.25f * alphaScale),
                radius = 9.8f,
                center = Offset(cx + 2f, headY)
            )
            drawCircle(
                color = TheaterColors.Cyan.copy(alpha = 0.92f * alphaScale),
                radius = 8.0f,
                center = Offset(cx + 2f, headY),
                style = Stroke(width = 1.9f)
            )
            scratch.pathB.reset()
            scratch.pathB.moveTo(cx - 5f, headY - 5f)
            scratch.pathB.lineTo(cx + 3f, headY - 13f)
            scratch.pathB.lineTo(cx + 10f, headY - 4f)
            drawNeonPath(scratch.pathB, TheaterColors.Cyan, TheaterColors.EmeraldCore, 2.0f, alphaScale)

            // Glowing eye visor
            drawLine(
                color = TheaterColors.EmeraldCore.copy(alpha = 0.95f * alphaScale),
                start = Offset(cx + 4f, headY - 1f),
                end = Offset(cx + 9.5f, headY - 1.5f),
                strokeWidth = 2.1f,
                cap = StrokeCap.Round
            )

            // Flowing Helmet Plume Ribbon
            val plumeWave = sin(phaseSec * 6.4f) * 5f
            val drag = (pose.torsoLeanDeg * 0.45f).coerceIn(-12f, 16f)
            scratch.pathC.reset()
            scratch.pathC.moveTo(cx + 1f, headY - 12f)
            scratch.pathC.cubicTo(
                cx - 16f - drag * 0.4f,
                headY - 21f + plumeWave,
                cx - 30f - drag * 0.8f,
                headY - 6f - plumeWave,
                cx - 42f - drag,
                headY - 12f + plumeWave * 0.8f
            )
            drawNeonPath(scratch.pathC, TheaterColors.Cyan, TheaterColors.EmeraldCore, 1.9f, alphaScale * 0.9f)

            // Flowing Emerald/Cyan Neon Long Beard Ribbons (长髯)
            val beardStart = Offset(cx + 7f, headY + 5f)
            for (strand in 0 until 3) {
                val wave = sin(phaseSec * 4.8f + strand * 0.95f) * (3.2f + strand * 1.2f)
                val trailBack = -4f - strand * 2.5f - drag * 0.65f
                scratch.pathD.reset()
                scratch.pathD.moveTo(beardStart.x, beardStart.y)
                scratch.pathD.cubicTo(
                    beardStart.x + 3f + trailBack * 0.25f,
                    beardStart.y + 13f + wave * 0.5f,
                    beardStart.x + trailBack * 0.7f,
                    beardStart.y + 24f - wave,
                    beardStart.x + trailBack - 3f,
                    beardStart.y + 34f + strand * 2.5f + wave * 0.7f
                )
                val beardColor = if (strand % 2 == 0) TheaterColors.Emerald else TheaterColors.Cyan
                drawNeonPath(
                    scratch.pathD,
                    beardColor,
                    TheaterColors.EmeraldCore,
                    1.7f - strand * 0.2f,
                    alphaScale * 0.92f
                )
            }

            // Arms
            drawNeonLine(
                Offset(cx + 10f, shoulderY + 2f),
                handLocal,
                TheaterColors.Emerald,
                TheaterColors.EmeraldCore,
                3.0f,
                alphaScale
            )
            if (pose.move == FighterMove.FINISHER_POSE) {
                drawNeonLine(
                    Offset(cx - 7f, shoulderY + 3f),
                    Offset(cx + 4f, headY + 14f),
                    TheaterColors.Cyan,
                    TheaterColors.EmeraldCore,
                    2.7f,
                    alphaScale
                )
            } else {
                drawNeonLine(
                    Offset(cx - 7f, shoulderY + 3f),
                    handLocal - Offset(8f, -2f),
                    TheaterColors.Cyan,
                    TheaterColors.EmeraldCore,
                    2.7f,
                    alphaScale
                )
            }

            // Green Dragon Crescent Blade
            drawNeonLine(pommel, collar, TheaterColors.Emerald, TheaterColors.EmeraldCore, 2.5f, alphaScale)
            drawCircle(
                color = TheaterColors.Cyan.copy(alpha = 0.9f * alphaScale),
                radius = 3.4f,
                center = collar
            )
            scratch.pathA.reset()
            scratch.pathA.moveTo(collar.x, collar.y)
            scratch.pathA.quadraticTo(belly.x, belly.y, tipLocal.x, tipLocal.y)
            scratch.pathA.quadraticTo(
                collar.x + dirX * 14f + perpX * 3.5f,
                collar.y + dirY * 14f + perpY * 3.5f,
                collar.x,
                collar.y
            )
            drawPath(scratch.pathA, color = TheaterColors.Cyan.copy(alpha = 0.34f * alphaScale))
            drawNeonPath(scratch.pathA, TheaterColors.Cyan, TheaterColors.EmeraldCore, 2.2f, alphaScale)
        }
    }

    val (wx, wy) = transformFighterPoint(
        localX = tipLocal.x,
        localY = tipLocal.y,
        pivotX = cx,
        pivotY = hipY,
        mirrorX = mirrorX,
        spinDeg = pose.torsoLeanDeg + pose.bodySpinDeg
    )
    return Offset(wx, wy)
}

/**
 * Draws articulated Qin Qiong in canonical right-facing local space mirrored by [pose.facing]
 * and spun by [pose.bodySpinDeg]/[pose.torsoLeanDeg]. Returns world-space primary mace tip.
 */
private fun DrawScope.drawQinQiongSilhouette(
    pose: FighterPose,
    phaseSec: Float,
    alphaScale: Float,
    scratch: TheaterVectorScratch
): Offset {
    val cx = pose.x + pose.hitShakeX
    val footY = pose.footY
    val drop = pose.crouchDepth * 9f + pose.kneeLift * 5f
    val hipY = footY - 32f + drop
    val shoulderY = hipY - 32f
    val headY = shoulderY - 14f
    val mirrorX = pose.facing < 0f
    val worldSpin = if (mirrorX) -pose.bodySpinDeg else pose.bodySpinDeg
    val waistPivot = Offset(cx, hipY)

    val thrust = pose.weaponThrust * 7f
    val mace1Angle = pose.weaponAngleDeg
    val mace2Angle = if (pose.move == FighterMove.GUARD_SLIDE) {
        pose.weaponAngleDeg + 78f
    } else if (pose.move == FighterMove.FINISHER_POSE) {
        pose.weaponAngleDeg - 64f
    } else {
        pose.weaponAngleDeg - 26f + sin(phaseSec * 14f) * 16f
    }
    val leadHand = Offset(cx + 16f + thrust, shoulderY + 6f)
    val offHand = Offset(cx - 7f + thrust * 0.4f, shoulderY + 10f)
    val leadMaceRad = mace1Angle * DEG_TO_RAD
    val leadTipLocal = Offset(
        leadHand.x + cos(leadMaceRad) * 32f,
        leadHand.y + sin(leadMaceRad) * 32f
    )

    withTransform({
        rotate(degrees = worldSpin, pivot = waistPivot)
        if (mirrorX) scale(scaleX = -1f, scaleY = 1f, pivot = waistPivot)
    }) {
        // Articulated Tiger-Step Legs
        val stride = pose.legStride
        val lift = pose.kneeLift
        val frontKnee = Offset(cx + 12f + stride * 6f, hipY + 14f - lift * 9f)
        val frontFoot = Offset(cx + 13f + stride * 10f, footY - lift * 13f)
        val backKnee = Offset(cx - 10f - stride * 4f, hipY + 15f - lift * 5f)
        val backFoot = Offset(cx - 12f - stride * 9f, footY - lift * 8f)

        drawNeonLine(
            waistPivot + Offset(-3f, 0f),
            backKnee,
            TheaterColors.CyberGold,
            TheaterColors.GoldCore,
            4.0f,
            alphaScale
        )
        drawNeonLine(backKnee, backFoot, TheaterColors.CyberGold, TheaterColors.GoldCore, 3.6f, alphaScale)
        drawNeonLine(
            waistPivot + Offset(4f, 0f),
            frontKnee,
            TheaterColors.SolarAmber,
            TheaterColors.GoldCore,
            4.0f,
            alphaScale
        )
        drawNeonLine(frontKnee, frontFoot, TheaterColors.SolarAmber, TheaterColors.GoldCore, 3.6f, alphaScale)

        withTransform({
            rotate(degrees = pose.torsoLeanDeg, pivot = waistPivot)
        }) {
            // Plated Torso Armor
            scratch.pathA.reset()
            scratch.pathA.moveTo(cx - 11f, shoulderY)
            scratch.pathA.lineTo(cx + 12f, shoulderY + 1f)
            scratch.pathA.lineTo(cx + 9f, hipY + 2f)
            scratch.pathA.lineTo(cx - 10f, hipY + 2f)
            scratch.pathA.close()
            drawPath(scratch.pathA, color = TheaterColors.CyberGold.copy(alpha = 0.20f * alphaScale))
            drawNeonPath(scratch.pathA, TheaterColors.CyberGold, TheaterColors.GoldCore, 2.3f, alphaScale)

            // Helmet & Gold Winged Crest
            drawCircle(
                color = TheaterColors.CyberGold.copy(alpha = 0.25f * alphaScale),
                radius = 9.5f,
                center = Offset(cx + 2f, headY)
            )
            drawCircle(
                color = TheaterColors.SolarAmber.copy(alpha = 0.92f * alphaScale),
                radius = 7.8f,
                center = Offset(cx + 2f, headY),
                style = Stroke(width = 1.9f)
            )
            scratch.pathB.reset()
            scratch.pathB.moveTo(cx - 6f, headY - 6f)
            scratch.pathB.lineTo(cx + 2f, headY - 13f)
            scratch.pathB.lineTo(cx + 9f, headY - 5f)
            drawNeonPath(scratch.pathB, TheaterColors.SolarAmber, TheaterColors.GoldCore, 1.9f, alphaScale)

            // Flowing Scarlet/Amber Battle Sash behind helmet
            val sashWave = sin(phaseSec * 6.8f) * 4f
            scratch.pathC.reset()
            scratch.pathC.moveTo(cx - 3f, headY - 9f)
            scratch.pathC.quadraticTo(
                cx - 20f,
                headY - 12f + sashWave,
                cx - 32f,
                headY - 2f - sashWave
            )
            drawNeonPath(scratch.pathC, TheaterColors.CyberGold, TheaterColors.GoldCore, 1.8f, alphaScale * 0.85f)

            // Glowing amber visor
            drawLine(
                color = TheaterColors.GoldCore.copy(alpha = 0.95f * alphaScale),
                start = Offset(cx + 4f, headY - 1f),
                end = Offset(cx + 9.5f, headY - 1.5f),
                strokeWidth = 2.1f,
                cap = StrokeCap.Round
            )

            // Arms & Dual Fluted Golden Maces (瓦面金装双锏)
            drawNeonLine(
                Offset(cx + 10f, shoulderY + 2f),
                leadHand,
                TheaterColors.SolarAmber,
                TheaterColors.GoldCore,
                2.9f,
                alphaScale
            )
            drawNeonLine(
                Offset(cx - 9f, shoulderY + 2f),
                offHand,
                TheaterColors.CyberGold,
                TheaterColors.GoldCore,
                2.9f,
                alphaScale
            )

            drawGoldenMace(origin = leadHand, angleDeg = mace1Angle, length = 32f, alphaScale = alphaScale)
            drawGoldenMace(origin = offHand, angleDeg = mace2Angle, length = 30f, alphaScale = alphaScale)
        }
    }

    val (wx, wy) = transformFighterPoint(
        localX = leadTipLocal.x,
        localY = leadTipLocal.y,
        pivotX = cx,
        pivotY = hipY,
        mirrorX = mirrorX,
        spinDeg = pose.torsoLeanDeg + pose.bodySpinDeg
    )
    return Offset(wx, wy)
}

private fun DrawScope.drawGoldenMace(origin: Offset, angleDeg: Float, length: Float, alphaScale: Float) {
    val rad = angleDeg * DEG_TO_RAD
    val dx = cos(rad)
    val dy = sin(rad)
    val tip = Offset(origin.x + dx * length, origin.y + dy * length)
    val guard = Offset(origin.x + dx * 6f, origin.y + dy * 6f)

    drawNeonLine(origin, tip, TheaterColors.CyberGold, TheaterColors.GoldCore, 2.7f, alphaScale)
    drawLine(
        color = TheaterColors.GoldCore.copy(alpha = 0.9f * alphaScale),
        start = Offset(guard.x - dy * 4.5f, guard.y + dx * 4.5f),
        end = Offset(guard.x + dy * 4.5f, guard.y - dx * 4.5f),
        strokeWidth = 2.1f,
        cap = StrokeCap.Round
    )
    for (seg in 1..4) {
        val frac = 0.24f + seg * 0.17f
        val node = Offset(origin.x + dx * length * frac, origin.y + dy * length * frac)
        drawCircle(
            color = TheaterColors.GoldCore.copy(alpha = 0.92f * alphaScale),
            radius = 1.5f,
            center = node
        )
    }
}

// ==================== MATCHUP 2: 孙悟空大战超人 (WUKONG VS SUPERMAN) ====================

private fun DrawScope.drawWukongVsSuperman(
    bout: BoutChoreographyFrame,
    metrics: StageMetrics,
    snapshot: BattleTempoSnapshot,
    phaseSec: Float,
    scratch: TheaterVectorScratch
) {
    val wukong = bout.heroA
    val superman = bout.heroB
    val intensity = snapshot.intensity

    drawFighterMobilityFeedback(wukong, metrics, TheaterColors.CyberGold, phaseSec)
    drawFighterMobilityFeedback(superman, metrics, TheaterColors.KryptonBlue, phaseSec)

    // Somersault Cloud dynamically beneath Wukong when riding / airborne / dashing
    drawSomersaultCloud(
        pose = wukong,
        groundY = metrics.groundY,
        phaseSec = phaseSec,
        intensity = intensity,
        scratch = scratch
    )

    // 2D trajectory-aligned afterimages
    drawWukongAfterimages(wukong, intensity, phaseSec, scratch)
    drawSupermanAfterimages(superman, intensity, phaseSec, scratch)

    val staffImpactPoint = drawWukongSilhouette(
        pose = wukong,
        phaseSec = phaseSec,
        intensity = intensity,
        alphaScale = 1f,
        drawStaffBeam = true,
        scratch = scratch
    )
    val eyeOrigin = drawSupermanSilhouette(
        pose = superman,
        phaseSec = phaseSec,
        intensity = intensity,
        alphaScale = 1f,
        scratch = scratch
    )

    // Twin heat-vision laser attacks during SUPER_CLASH, SKIRMISH dives/lashes, & peak AIR_CLASH_BURST
    if (bout.clashKind == ClashVisualKind.SUPER_BEAM_STRUGGLE) {
        val beamClashPoint = Offset(bout.clashX, bout.clashY)
        drawNeonLine(
            start = staffImpactPoint,
            end = beamClashPoint,
            glowColor = TheaterColors.NeonPink,
            coreColor = TheaterColors.GoldCore,
            strokeWidth = 6.0f,
            alphaScale = 0.96f
        )
        drawNeonLine(
            start = staffImpactPoint,
            end = beamClashPoint,
            glowColor = TheaterColors.CyberGold,
            coreColor = Color.White,
            strokeWidth = 3.0f,
            alphaScale = 0.98f
        )
        drawTwinHeatVisionBeams(
            eyeOrigin = eyeOrigin,
            target = beamClashPoint,
            phaseSec = phaseSec,
            beamThickness = 3.2f,
            alpha = 0.96f
        )
    } else if (bout.clashKind == ClashVisualKind.PARRY_SPARK ||
        bout.clashKind == ClashVisualKind.AIR_CLASH_BURST
    ) {
        val pulseOn = sin(phaseSec * 6.5f) > -0.25f || intensity == BattleIntensity.CLIMAX
        if (pulseOn) {
            drawTwinHeatVisionBeams(
                eyeOrigin = eyeOrigin,
                target = Offset(bout.clashX, bout.clashY),
                phaseSec = phaseSec,
                beamThickness = if (intensity == BattleIntensity.CLIMAX) 2.6f else 2.0f,
                alpha = 0.80f
            )
        }
    }

    drawArcadeClashVfx(
        bout = bout,
        metrics = metrics,
        colorA = TheaterColors.NeonPink,
        colorB = TheaterColors.Scarlet,
        phaseSec = phaseSec,
        lightningPath = scratch.pathB
    )
}

private fun DrawScope.drawWukongAfterimages(
    pose: FighterPose,
    intensity: BattleIntensity,
    phaseSec: Float,
    scratch: TheaterVectorScratch
) {
    val count = pose.afterimageCount
    if (count <= 0) return
    for (i in count downTo 1) {
        val alpha = (0.42f - i * 0.10f).coerceAtLeast(0.10f)
        val ghostPose = pose.copy(
            x = pose.x + pose.trailDx * i,
            footY = pose.footY + pose.trailDy * i,
            hitShakeX = 0f
        )
        drawWukongSilhouette(
            pose = ghostPose,
            phaseSec = phaseSec - i * 0.048f,
            intensity = intensity,
            alphaScale = alpha,
            drawStaffBeam = false,
            scratch = scratch
        )
    }
}

private fun DrawScope.drawSupermanAfterimages(
    pose: FighterPose,
    intensity: BattleIntensity,
    phaseSec: Float,
    scratch: TheaterVectorScratch
) {
    val count = pose.afterimageCount
    if (count <= 0) return
    for (i in count downTo 1) {
        val alpha = (0.38f - i * 0.09f).coerceAtLeast(0.10f)
        val ghostPose = pose.copy(
            x = pose.x + pose.trailDx * i,
            footY = pose.footY + pose.trailDy * i,
            hitShakeX = 0f
        )
        drawSupermanSilhouette(
            pose = ghostPose,
            phaseSec = phaseSec - i * 0.048f,
            intensity = intensity,
            alphaScale = alpha,
            scratch = scratch
        )
    }
}

private fun DrawScope.drawSomersaultCloud(
    pose: FighterPose,
    groundY: Float,
    phaseSec: Float,
    intensity: BattleIntensity,
    scratch: TheaterVectorScratch
) {
    if (pose.move == FighterMove.HIT_AIRBORNE) return
    val centerX = pose.x + pose.hitShakeX
    val centerY = (pose.footY + 3f).coerceAtMost(groundY - 2f)
    val speed = if (intensity == BattleIntensity.CLIMAX) 8f else 3.5f
    val drift = sin(phaseSec * speed) * 2.5f
    val puffScale = if (intensity == BattleIntensity.CLIMAX) 1.15f else 0.92f
    val cloudAlpha = if (pose.isAirborne || pose.move == FighterMove.STEP_DASH) 0.92f else 0.72f

    // Stepping cloud afterimage puffs opposite horizontal travel
    val dirBack = if (abs(pose.trailDx) > 1f) kotlin.math.sign(pose.trailDx) else -pose.facing
    if (pose.afterimageCount > 0 || pose.isAirborne) {
        for (i in 1..2) {
            val trailX = centerX + dirBack * (i * 15f) - drift * 0.4f
            val trailY = centerY + pose.trailDy * i * 0.5f
            val trailAlpha = (0.30f - i * 0.09f) * cloudAlpha
            drawOval(
                color = TheaterColors.CyberGold.copy(alpha = trailAlpha),
                topLeft = Offset(trailX - 11f, trailY - 3f),
                size = Size(22f, 7f)
            )
        }
    }

    scratch.pathA.reset()
    val w = 23f * puffScale
    scratch.pathA.moveTo(centerX - w, centerY + 3f)
    scratch.pathA.cubicTo(centerX - w - 4f, centerY - 8f, centerX - 10f, centerY - 12f, centerX - 3f, centerY - 6f)
    scratch.pathA.cubicTo(centerX, centerY - 13f, centerX + 11f, centerY - 12f, centerX + 13f, centerY - 5f)
    scratch.pathA.cubicTo(
        centerX + w + 4f,
        centerY - 8f,
        centerX + w + 3f,
        centerY + 3f,
        centerX + w - 4f,
        centerY + 3f
    )
    scratch.pathA.close()
    drawPath(scratch.pathA, color = TheaterColors.CyberGold.copy(alpha = 0.20f * cloudAlpha))
    drawNeonPath(scratch.pathA, TheaterColors.SolarAmber, TheaterColors.GoldCore, 1.9f, 0.85f * cloudAlpha)
}

/**
 * Draws articulated Sun Wukong in canonical right-facing local space mirrored by [pose.facing]
 * and spun by [pose.bodySpinDeg]/[pose.torsoLeanDeg]. Returns world-space Ruyi Jingu Bang tip.
 */
private fun DrawScope.drawWukongSilhouette(
    pose: FighterPose,
    phaseSec: Float,
    intensity: BattleIntensity,
    alphaScale: Float,
    drawStaffBeam: Boolean,
    scratch: TheaterVectorScratch
): Offset {
    val cx = pose.x + pose.hitShakeX
    val footY = pose.footY
    val drop = pose.crouchDepth * 7f + pose.kneeLift * 4f
    val hipY = footY - 26f + drop
    val shoulderY = hipY - 24f
    val headY = shoulderY - 12f
    val mirrorX = pose.facing < 0f
    val worldSpin = if (mirrorX) -pose.bodySpinDeg else pose.bodySpinDeg
    val waistPivot = Offset(cx, hipY)

    val grip = Offset(cx + 13f + pose.weaponThrust * 6f, shoulderY + 6f)
    val baseLen = when (intensity) {
        BattleIntensity.STANDOFF -> 24f + pose.weaponThrust * 10f
        BattleIntensity.SKIRMISH -> 30f + pose.weaponThrust * 12f + 6f * abs(sin(phaseSec * 6f))
        BattleIntensity.CLIMAX -> 36f + pose.weaponThrust * 16f + 10f * abs(sin(phaseSec * 9.5f))
        BattleIntensity.FINISHER -> 28f
    }
    val staffAngleRad = if (pose.move == FighterMove.FINISHER_POSE) {
        -86f * DEG_TO_RAD
    } else if (pose.move == FighterMove.AERIAL_RAVE) {
        (pose.weaponAngleDeg + sin(phaseSec * 22f) * 35f) * DEG_TO_RAD
    } else {
        pose.weaponAngleDeg * DEG_TO_RAD
    }
    val sx = cos(staffAngleRad)
    val sy = sin(staffAngleRad)
    val endA = Offset(grip.x - sx * baseLen, grip.y - sy * baseLen)
    val endB = Offset(grip.x + sx * baseLen, grip.y + sy * baseLen)

    withTransform({
        rotate(degrees = worldSpin, pivot = waistPivot)
        if (mirrorX) scale(scaleX = -1f, scaleY = 1f, pivot = waistPivot)
    }) {
        // Agile Articulated Legs
        val stride = pose.legStride
        val lift = pose.kneeLift
        val frontKnee = Offset(cx + 10f + stride * 5f, hipY + 11f - lift * 7f)
        val frontFoot = Offset(cx + 10f + stride * 8f, footY - 2f - lift * 12f)
        val backKnee = Offset(cx - 9f - stride * 3f, hipY + 13f - lift * 5f)
        val backFoot = Offset(cx - 9f - stride * 7f, footY - lift * 7f)

        drawNeonLine(
            waistPivot + Offset(-3f, 0f),
            backKnee,
            TheaterColors.CyberGold,
            TheaterColors.GoldCore,
            3.4f,
            alphaScale
        )
        drawNeonLine(backKnee, backFoot, TheaterColors.CyberGold, TheaterColors.GoldCore, 3.0f, alphaScale)
        drawNeonLine(
            waistPivot + Offset(3f, 0f),
            frontKnee,
            TheaterColors.NeonPink,
            TheaterColors.GoldCore,
            3.4f,
            alphaScale
        )
        drawNeonLine(frontKnee, frontFoot, TheaterColors.NeonPink, TheaterColors.GoldCore, 3.0f, alphaScale)

        withTransform({
            rotate(degrees = pose.torsoLeanDeg, pivot = waistPivot)
        }) {
            // Coiled agile monkey tail
            val tailWave = sin(phaseSec * 6.5f) * 5f
            scratch.pathB.reset()
            scratch.pathB.moveTo(cx - 4f, hipY + 2f)
            scratch.pathB.cubicTo(
                cx - 22f,
                hipY + 4f + tailWave,
                cx - 30f,
                hipY - 16f - tailWave,
                cx - 19f,
                hipY - 22f + tailWave * 0.6f
            )
            drawNeonPath(scratch.pathB, TheaterColors.CyberGold, TheaterColors.GoldCore, 1.9f, alphaScale * 0.9f)

            // Armored vest torso
            scratch.pathA.reset()
            scratch.pathA.moveTo(cx - 9f, shoulderY)
            scratch.pathA.lineTo(cx + 10f, shoulderY + 1f)
            scratch.pathA.lineTo(cx + 7f, hipY + 2f)
            scratch.pathA.lineTo(cx - 8f, hipY + 2f)
            scratch.pathA.close()
            drawPath(scratch.pathA, color = TheaterColors.NeonPink.copy(alpha = 0.22f * alphaScale))
            drawNeonPath(scratch.pathA, TheaterColors.CyberGold, TheaterColors.GoldCore, 2.1f, alphaScale)

            // Head + Golden Circlet (紧箍)
            drawCircle(
                color = TheaterColors.CyberGold.copy(alpha = 0.25f * alphaScale),
                radius = 8.2f,
                center = Offset(cx + 2f, headY)
            )
            drawCircle(
                color = TheaterColors.SolarAmber.copy(alpha = 0.92f * alphaScale),
                radius = 6.8f,
                center = Offset(cx + 2f, headY),
                style = Stroke(width = 1.8f)
            )
            drawLine(
                color = TheaterColors.GoldCore.copy(alpha = 0.95f * alphaScale),
                start = Offset(cx + 3f, headY - 1f),
                end = Offset(cx + 8.5f, headY - 1.5f),
                strokeWidth = 2.0f,
                cap = StrokeCap.Round
            )

            // Twin Long Pheasant-Feather Plumes (双雉鸡翎长羽)
            val featherAmp = when (intensity) {
                BattleIntensity.STANDOFF -> 5f
                BattleIntensity.SKIRMISH -> 9f
                BattleIntensity.CLIMAX -> 12f
                BattleIntensity.FINISHER -> 5f
            }
            val drag = (pose.torsoLeanDeg * 0.4f).coerceIn(-10f, 14f)
            val featherWave1 = sin(phaseSec * 5.6f) * featherAmp
            val featherWave2 = cos(phaseSec * 5.1f) * featherAmp
            val crownOrigin = Offset(cx, headY - 7f)

            scratch.pathC.reset()
            scratch.pathC.moveTo(crownOrigin.x, crownOrigin.y)
            scratch.pathC.cubicTo(
                crownOrigin.x - 16f - drag * 0.4f,
                crownOrigin.y - 22f + featherWave1,
                crownOrigin.x - 34f - drag * 0.7f,
                crownOrigin.y - 10f - featherWave1,
                crownOrigin.x - 50f - drag,
                crownOrigin.y - 24f + featherWave1 * 0.7f
            )
            drawNeonPath(scratch.pathC, TheaterColors.CyberGold, TheaterColors.GoldCore, 2.0f, alphaScale)

            scratch.pathD.reset()
            scratch.pathD.moveTo(crownOrigin.x + 2f, crownOrigin.y)
            scratch.pathD.cubicTo(
                crownOrigin.x - 10f - drag * 0.4f,
                crownOrigin.y - 16f - featherWave2,
                crownOrigin.x - 28f - drag * 0.7f,
                crownOrigin.y + 2f + featherWave2,
                crownOrigin.x - 44f - drag,
                crownOrigin.y - 9f - featherWave2 * 0.7f
            )
            drawNeonPath(scratch.pathD, TheaterColors.NeonPink, TheaterColors.NeonPinkSoft, 1.9f, alphaScale)

            // Arms
            drawNeonLine(
                Offset(cx + 8f, shoulderY + 2f),
                grip,
                TheaterColors.CyberGold,
                TheaterColors.GoldCore,
                2.7f,
                alphaScale
            )
            if (pose.move == FighterMove.FINISHER_POSE) {
                drawNeonLine(
                    Offset(cx - 6f, shoulderY + 3f),
                    Offset(cx + 6f, headY - 5f),
                    TheaterColors.NeonPink,
                    TheaterColors.GoldCore,
                    2.5f,
                    alphaScale
                )
            } else {
                drawNeonLine(
                    Offset(cx - 6f, shoulderY + 3f),
                    grip - Offset(8f, -3f),
                    TheaterColors.NeonPink,
                    TheaterColors.GoldCore,
                    2.5f,
                    alphaScale
                )
            }

            // Extendable Ruyi Jingu Bang
            val bandLen = (baseLen * 0.24f).coerceAtLeast(6f)
            val innerA = Offset(endA.x + sx * bandLen, endA.y + sy * bandLen)
            val innerB = Offset(endB.x - sx * bandLen, endB.y - sy * bandLen)
            drawNeonLine(innerA, innerB, TheaterColors.NeonPink, TheaterColors.NeonPinkSoft, 3.0f, alphaScale)
            drawNeonLine(endA, innerA, TheaterColors.CyberGold, TheaterColors.GoldCore, 3.6f, alphaScale)
            drawNeonLine(innerB, endB, TheaterColors.CyberGold, TheaterColors.GoldCore, 3.6f, alphaScale)

            if (drawStaffBeam && (pose.move == FighterMove.AERIAL_RAVE || pose.move == FighterMove.STEP_DASH || intensity == BattleIntensity.CLIMAX)) {
                drawCircle(
                    color = TheaterColors.NeonPink.copy(
                        alpha = if (intensity == BattleIntensity.CLIMAX) 0.24f else 0.14f
                    ),
                    radius = baseLen * 0.70f,
                    center = grip,
                    style = Stroke(width = 1.9f)
                )
            }
        }
    }

    val (wx, wy) = transformFighterPoint(
        localX = endB.x,
        localY = endB.y,
        pivotX = cx,
        pivotY = hipY,
        mirrorX = mirrorX,
        spinDeg = pose.torsoLeanDeg + pose.bodySpinDeg
    )
    return Offset(wx, wy)
}

/**
 * Draws articulated Superman in canonical right-facing local space mirrored by [pose.facing]
 * and spun by [pose.bodySpinDeg]/[pose.torsoLeanDeg]. Returns world-space heat-vision eye origin.
 */
private fun DrawScope.drawSupermanSilhouette(
    pose: FighterPose,
    phaseSec: Float,
    intensity: BattleIntensity,
    alphaScale: Float,
    scratch: TheaterVectorScratch
): Offset {
    val cx = pose.x + pose.hitShakeX
    val footY = pose.footY
    val drop = pose.crouchDepth * 7f + pose.kneeLift * 4f
    val hipY = footY - 30f + drop
    val shoulderY = hipY - 26f
    val headY = shoulderY - 13f
    val mirrorX = pose.facing < 0f
    val worldSpin = if (mirrorX) -pose.bodySpinDeg else pose.bodySpinDeg
    val waistPivot = Offset(cx, hipY)
    val eyeLocal = Offset(cx + 7.5f, headY - 1f)

    withTransform({
        rotate(degrees = worldSpin, pivot = waistPivot)
        if (mirrorX) scale(scaleX = -1f, scaleY = 1f, pivot = waistPivot)
    }) {
        // Articulated Kryptonian Flight / Kick Legs
        val stride = pose.legStride
        val lift = pose.kneeLift
        val frontKnee = Offset(cx + 10f + stride * 6f, hipY + 13f - lift * 8f)
        val frontFoot = Offset(cx + 12f + stride * 10f, footY - lift * 13f)
        val backKnee = Offset(cx - 10f - stride * 4f, hipY + 15f - lift * 5f)
        val backFoot = Offset(cx - 16f - stride * 8f, footY - 2f - lift * 7f)

        drawNeonLine(
            waistPivot + Offset(-3f, 0f),
            backKnee,
            TheaterColors.KryptonBlue,
            TheaterColors.KryptonCore,
            3.8f,
            alphaScale
        )
        drawNeonLine(backKnee, backFoot, TheaterColors.KryptonBlue, TheaterColors.KryptonCore, 3.3f, alphaScale)
        drawNeonLine(
            waistPivot + Offset(4f, 0f),
            frontKnee,
            TheaterColors.KryptonBlue,
            TheaterColors.KryptonCore,
            3.8f,
            alphaScale
        )
        drawNeonLine(frontKnee, frontFoot, TheaterColors.KryptonBlue, TheaterColors.KryptonCore, 3.3f, alphaScale)

        withTransform({
            rotate(degrees = pose.torsoLeanDeg, pivot = waistPivot)
        }) {
            // Billowing Scarlet Vector Cape (trailing cleanly behind -x)
            val capeWhip = when (intensity) {
                BattleIntensity.STANDOFF -> 5f
                BattleIntensity.SKIRMISH -> 10f
                BattleIntensity.CLIMAX -> 14f
                BattleIntensity.FINISHER -> 6f
            }
            val waveA = sin(phaseSec * (if (intensity == BattleIntensity.CLIMAX) 11f else 5.2f)) * capeWhip
            val waveB = cos(phaseSec * (if (intensity == BattleIntensity.CLIMAX) 9.5f else 4.4f)) * capeWhip
            val capeReach = 46f + (pose.torsoLeanDeg * 0.45f).coerceAtLeast(0f) + abs(waveA) * 0.35f
            val capeEndX = cx - capeReach

            scratch.pathA.reset()
            scratch.pathA.moveTo(cx - 2f, shoulderY - 1f)
            scratch.pathA.cubicTo(
                cx - 18f,
                shoulderY - 13f + waveA * 0.5f,
                cx - 34f,
                shoulderY - 2f - waveB,
                capeEndX,
                shoulderY + 6f + waveA
            )
            scratch.pathA.cubicTo(
                cx - 36f,
                hipY + 12f + waveB * 0.7f,
                cx - 20f,
                hipY + 15f - waveA * 0.5f,
                cx - 5f,
                hipY + 3f
            )
            scratch.pathA.close()
            drawPath(scratch.pathA, color = TheaterColors.Scarlet.copy(alpha = 0.36f * alphaScale))
            drawNeonPath(scratch.pathA, TheaterColors.Scarlet, TheaterColors.ScarletBright, 2.1f, alphaScale)

            // Broad muscular chest & glowing diamond crest
            scratch.pathB.reset()
            scratch.pathB.moveTo(cx - 11f, shoulderY)
            scratch.pathB.lineTo(cx + 12f, shoulderY + 1f)
            scratch.pathB.lineTo(cx + 7f, hipY)
            scratch.pathB.lineTo(cx - 8f, hipY)
            scratch.pathB.close()
            drawPath(scratch.pathB, color = TheaterColors.KryptonBlue.copy(alpha = 0.28f * alphaScale))
            drawNeonPath(scratch.pathB, TheaterColors.KryptonBlue, TheaterColors.KryptonCore, 2.2f, alphaScale)

            // Chest crest (scarlet-gold diamond)
            scratch.pathC.reset()
            scratch.pathC.moveTo(cx + 1f, shoulderY + 6f)
            scratch.pathC.lineTo(cx + 7f, shoulderY + 6f)
            scratch.pathC.lineTo(cx + 9f, shoulderY + 9f)
            scratch.pathC.lineTo(cx + 4f, shoulderY + 14f)
            scratch.pathC.lineTo(cx - 1f, shoulderY + 9f)
            scratch.pathC.close()
            drawNeonPath(scratch.pathC, TheaterColors.Scarlet, TheaterColors.CyberGold, 1.4f, alphaScale)

            // Punch / Dive / Hero Arms driven by weaponAngleDeg & weaponThrust
            if (pose.move == FighterMove.FINISHER_POSE) {
                drawNeonLine(
                    Offset(cx - 8f, shoulderY + 3f),
                    Offset(cx + 5f, shoulderY + 12f),
                    TheaterColors.KryptonBlue,
                    TheaterColors.KryptonCore,
                    3.0f,
                    alphaScale
                )
                drawNeonLine(
                    Offset(cx + 9f, shoulderY + 3f),
                    Offset(cx - 3f, shoulderY + 12f),
                    TheaterColors.KryptonBlue,
                    TheaterColors.KryptonCore,
                    3.0f,
                    alphaScale
                )
            } else {
                val punchRad = pose.weaponAngleDeg * DEG_TO_RAD
                val punchReach = 16f + pose.weaponThrust * 10f
                val leadFist = Offset(
                    cx + 6f + cos(punchRad) * punchReach,
                    shoulderY + 5f + sin(punchRad) * punchReach * 0.65f
                )
                drawNeonLine(
                    Offset(cx + 8f, shoulderY + 3f),
                    leadFist,
                    TheaterColors.KryptonBlue,
                    TheaterColors.KryptonCore,
                    3.1f,
                    alphaScale
                )
                drawNeonLine(
                    Offset(cx - 8f, shoulderY + 3f),
                    Offset(cx - 14f + pose.weaponThrust * 12f, shoulderY + 13f),
                    TheaterColors.KryptonBlue,
                    TheaterColors.KryptonCore,
                    3.0f,
                    alphaScale
                )
            }

            // Head & Glowing Crimson Eyes
            drawCircle(
                color = TheaterColors.KryptonBlue.copy(alpha = 0.25f * alphaScale),
                radius = 8.4f,
                center = Offset(cx + 2f, headY)
            )
            drawCircle(
                color = TheaterColors.KryptonBlue.copy(alpha = 0.94f * alphaScale),
                radius = 6.9f,
                center = Offset(cx + 2f, headY),
                style = Stroke(width = 1.9f)
            )
            val eyeGlowRadius = if (intensity == BattleIntensity.CLIMAX) 4.2f else 2.6f
            drawCircle(
                color = TheaterColors.Scarlet.copy(
                    alpha = (if (intensity == BattleIntensity.STANDOFF) 0.45f else 0.90f) * alphaScale
                ),
                radius = eyeGlowRadius,
                center = eyeLocal
            )
            drawCircle(
                color = TheaterColors.LaserCore.copy(alpha = 0.95f * alphaScale),
                radius = 1.4f,
                center = eyeLocal
            )
        }
    }

    val (wx, wy) = transformFighterPoint(
        localX = eyeLocal.x,
        localY = eyeLocal.y,
        pivotX = cx,
        pivotY = hipY,
        mirrorX = mirrorX,
        spinDeg = pose.torsoLeanDeg + pose.bodySpinDeg
    )
    return Offset(wx, wy)
}

private fun DrawScope.drawTwinHeatVisionBeams(
    eyeOrigin: Offset,
    target: Offset,
    phaseSec: Float,
    beamThickness: Float,
    alpha: Float
) {
    val shimmer = 0.85f + 0.15f * sin(phaseSec * 24f)
    for (eyeIdx in 0..1) {
        val beamStart = if (eyeIdx == 0) {
            Offset(eyeOrigin.x - 1.5f, eyeOrigin.y - 2.2f)
        } else {
            Offset(eyeOrigin.x + 1.5f, eyeOrigin.y + 1.8f)
        }
        drawLine(
            color = TheaterColors.Scarlet.copy(alpha = alpha * 0.34f * shimmer),
            start = beamStart,
            end = target,
            strokeWidth = beamThickness * 3.0f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = TheaterColors.ScarletBright.copy(alpha = alpha * 0.86f),
            start = beamStart,
            end = target,
            strokeWidth = beamThickness * 1.4f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = TheaterColors.LaserCore.copy(alpha = alpha * 0.96f),
            start = beamStart,
            end = target,
            strokeWidth = beamThickness * 0.65f,
            cap = StrokeCap.Round
        )
    }
}

// ==================== ARCADE MOBILITY & IMPACT VFX PRIMITIVES ====================

private fun DrawScope.drawFighterMobilityFeedback(
    pose: FighterPose,
    metrics: StageMetrics,
    accent: Color,
    phaseSec: Float
) {
    if (pose.dustIntensity > 0.05f) {
        drawGroundFootworkDust(
            x = pose.x,
            groundY = metrics.groundY,
            facing = pose.facing,
            intensity = pose.dustIntensity,
            color = accent,
            phaseSec = phaseSec
        )
    }
    if (pose.wallBounceSide != 0) {
        drawWallReboundRipple(
            side = pose.wallBounceSide,
            contactY = pose.footY - 22f,
            stageW = metrics.stageW,
            color = accent,
            phaseSec = phaseSec
        )
    }
}

private fun DrawScope.drawGroundFootworkDust(
    x: Float,
    groundY: Float,
    facing: Float,
    intensity: Float,
    color: Color,
    phaseSec: Float
) {
    val a = intensity.coerceIn(0f, 1f) * 0.72f
    val back = -facing
    for (i in 0 until 3) {
        val frac = (i + 1) / 3f
        val len = 10f + frac * 14f * intensity
        val lift = 3f + frac * 9f + sin(phaseSec * 22f + i) * 1.5f
        drawLine(
            color = color.copy(alpha = a * (1.1f - frac * 0.4f)),
            start = Offset(x, groundY - 1f),
            end = Offset(x + back * len, groundY - lift),
            strokeWidth = 2.0f - frac * 0.6f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = Color.White.copy(alpha = a * 0.55f),
            start = Offset(x, groundY - 1f),
            end = Offset(x + facing * (6f + i * 3f), groundY - lift * 0.55f),
            strokeWidth = 1.3f,
            cap = StrokeCap.Round
        )
    }
}

private fun DrawScope.drawWallReboundRipple(side: Int, contactY: Float, stageW: Float, color: Color, phaseSec: Float) {
    val wallX = if (side < 0) 2.5f else stageW - 2.5f
    val dir = if (side < 0) 1f else -1f
    val pulse = 0.7f + 0.3f * sin(phaseSec * 24f)
    for (ring in 0..1) {
        val r = 10f + ring * 10f
        drawArc(
            color = color.copy(alpha = (0.78f - ring * 0.28f) * pulse),
            startAngle = if (side < 0) -75f else 105f,
            sweepAngle = 150f,
            useCenter = false,
            topLeft = Offset(wallX - r, contactY - r),
            size = Size(r * 2f, r * 2f),
            style = Stroke(width = 2.4f - ring * 0.8f, cap = StrokeCap.Round)
        )
    }
    drawCircle(
        color = Color.White.copy(alpha = 0.85f * pulse),
        radius = 4f,
        center = Offset(wallX + dir * 2f, contactY)
    )
}

private fun DrawScope.drawArcadeClashVfx(
    bout: BoutChoreographyFrame,
    metrics: StageMetrics,
    colorA: Color,
    colorB: Color,
    phaseSec: Float,
    lightningPath: Path
) {
    if (bout.clashKind == ClashVisualKind.NONE || bout.clashPower <= 0.04f) return
    val center = Offset(bout.clashX, bout.clashY)
    val power = bout.clashPower

    when (bout.clashKind) {
        ClashVisualKind.PARRY_SPARK -> {
            drawClashSparks(center, phaseSec, 8, 22f, colorA, colorB, power)
        }
        ClashVisualKind.HEAVY_HIT_CROSS -> {
            drawClashSparks(center, phaseSec, 14, 34f, colorA, colorB, power)
            val span = 18f + 16f * power
            drawNeonLine(
                start = Offset(center.x - span, center.y - span * 0.72f),
                end = Offset(center.x + span, center.y + span * 0.72f),
                glowColor = colorA,
                coreColor = Color.White,
                strokeWidth = 2.6f,
                alphaScale = power
            )
            drawNeonLine(
                start = Offset(center.x - span, center.y + span * 0.72f),
                end = Offset(center.x + span, center.y - span * 0.72f),
                glowColor = colorB,
                coreColor = Color.White,
                strokeWidth = 2.6f,
                alphaScale = power
            )
        }
        ClashVisualKind.LAUNCHER_PILLAR -> {
            drawClashSparks(center, phaseSec, 12, 32f, colorA, colorB, power)
            drawNeonLine(
                start = Offset(bout.clashX, metrics.groundY),
                end = Offset(bout.clashX, metrics.minFootY - 40f),
                glowColor = colorA,
                coreColor = TheaterColors.GoldCore,
                strokeWidth = 3.8f,
                alphaScale = power * 0.85f
            )
            drawNeonLine(
                start = Offset(bout.clashX - 7f, metrics.groundY - 4f),
                end = Offset(bout.clashX - 7f, metrics.minFootY - 22f),
                glowColor = colorB,
                coreColor = Color.White,
                strokeWidth = 1.8f,
                alphaScale = power * 0.65f
            )
        }
        ClashVisualKind.AIR_CLASH_BURST, ClashVisualKind.SUPER_BEAM_STRUGGLE -> {
            drawClashSparks(center, phaseSec, 18, 46f, colorA, colorB, power)
            val boltCount = if (bout.clashKind == ClashVisualKind.SUPER_BEAM_STRUGGLE) 5 else 3
            for (bolt in 0 until boltCount) {
                val angle = (bolt * (360f / boltCount) + phaseSec * 210f) * DEG_TO_RAD
                val endX = center.x + cos(angle) * (32f + (bolt % 2) * 14f)
                val endY = center.y + sin(angle) * (24f + (bolt % 2) * 10f)
                drawZigzagLightning(
                    start = center,
                    end = Offset(endX, endY),
                    seed = phaseSec * 16f + bolt * 3.1f,
                    segments = 5,
                    jitter = 6f,
                    glowColor = if (bolt % 2 == 0) colorA else colorB,
                    coreColor = TheaterColors.GoldCore,
                    alpha = 0.90f * power,
                    path = lightningPath
                )
            }
        }
        ClashVisualKind.GROUND_SLAM_WAVE -> {
            val slamCenter = Offset(bout.clashX.coerceIn(18f, metrics.stageW - 18f), metrics.groundY - 2f)
            val waveW = 28f + 42f * (1f - power * 0.5f)
            drawOval(
                color = colorB.copy(alpha = 0.72f * power),
                topLeft = Offset(slamCenter.x - waveW, metrics.groundY - 7f),
                size = Size(waveW * 2f, 10f),
                style = Stroke(width = 2.4f)
            )
            drawClashSparks(slamCenter, phaseSec, 12, 30f, colorB, Color.White, power)
        }
        ClashVisualKind.NONE -> Unit
    }
}

// ==================== SHARED VECTOR GLOW & PARTICLE PRIMITIVES ====================

private fun computeImpactPulse(intensity: BattleIntensity, phaseSec: Float, lastBurstPhaseSec: Float): Float {
    val sinceBurst = (phaseSec - lastBurstPhaseSec).coerceAtLeast(0f)
    val manualFlash = if (sinceBurst < 0.45f) (1f - sinceBurst / 0.45f) else 0f
    return when (intensity) {
        BattleIntensity.CLIMAX -> maxOf(0.55f + 0.45f * abs(sin(phaseSec * 10f)), manualFlash)
        BattleIntensity.SKIRMISH -> maxOf(0.25f + 0.25f * abs(sin(phaseSec * 5f)), manualFlash)
        else -> manualFlash * 0.4f
    }.coerceIn(0f, 1f)
}

private fun DrawScope.drawNeonLine(
    start: Offset,
    end: Offset,
    glowColor: Color,
    coreColor: Color,
    strokeWidth: Float,
    alphaScale: Float
) {
    val a = alphaScale.coerceIn(0f, 1f)
    if (a <= 0.01f) return
    drawLine(
        color = glowColor.copy(alpha = 0.22f * a),
        start = start,
        end = end,
        strokeWidth = strokeWidth * 2.8f,
        cap = StrokeCap.Round
    )
    drawLine(
        color = glowColor.copy(alpha = 0.68f * a),
        start = start,
        end = end,
        strokeWidth = strokeWidth * 1.35f,
        cap = StrokeCap.Round
    )
    drawLine(
        color = coreColor.copy(alpha = 0.94f * a),
        start = start,
        end = end,
        strokeWidth = strokeWidth * 0.58f,
        cap = StrokeCap.Round
    )
}

private fun DrawScope.drawNeonPath(
    path: Path,
    glowColor: Color,
    coreColor: Color,
    strokeWidth: Float,
    alphaScale: Float
) {
    val a = alphaScale.coerceIn(0f, 1f)
    if (a <= 0.01f) return
    drawPath(
        path = path,
        color = glowColor.copy(alpha = 0.22f * a),
        style = Stroke(width = strokeWidth * 2.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    drawPath(
        path = path,
        color = glowColor.copy(alpha = 0.72f * a),
        style = Stroke(width = strokeWidth * 1.35f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    drawPath(
        path = path,
        color = coreColor.copy(alpha = 0.94f * a),
        style = Stroke(width = strokeWidth * 0.55f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

private fun DrawScope.drawZigzagLightning(
    start: Offset,
    end: Offset,
    seed: Float,
    segments: Int,
    jitter: Float,
    glowColor: Color,
    coreColor: Color,
    alpha: Float,
    path: Path
) {
    val count = segments.coerceAtLeast(2)
    val dx = end.x - start.x
    val dy = end.y - start.y
    val len = hypot(dx, dy).coerceAtLeast(1f)
    val nx = -dy / len
    val ny = dx / len

    path.reset()
    path.moveTo(start.x, start.y)
    for (i in 1 until count) {
        val t = i.toFloat() / count.toFloat()
        val offsetMag = sin(seed + i * 2.37f) * jitter
        path.lineTo(
            start.x + dx * t + nx * offsetMag,
            start.y + dy * t + ny * offsetMag
        )
    }
    path.lineTo(end.x, end.y)
    drawNeonPath(path, glowColor, coreColor, 1.8f, alpha)
}

private fun DrawScope.drawClashSparks(
    center: Offset,
    phaseSec: Float,
    sparkCount: Int,
    maxRadius: Float,
    colorA: Color,
    colorB: Color,
    impactPulse: Float
) {
    val pulseRadius = (8f + maxRadius * 0.45f) * (0.65f + 0.55f * impactPulse)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.78f * impactPulse),
                colorA.copy(alpha = 0.45f * impactPulse),
                Color.Transparent
            ),
            center = center,
            radius = pulseRadius.coerceAtLeast(4f)
        ),
        radius = pulseRadius,
        center = center
    )

    val waveT = (phaseSec * 2.4f) % 1f
    val ringR = 6f + maxRadius * waveT
    drawCircle(
        color = colorB.copy(alpha = (1f - waveT) * 0.65f),
        radius = ringR,
        center = center,
        style = Stroke(width = 2.2f * (1f - waveT) + 0.6f)
    )

    for (i in 0 until sparkCount) {
        val baseAngle = (i * (360f / sparkCount.toFloat()) + phaseSec * 68f) * DEG_TO_RAD
        val life = ((phaseSec * 2.8f + i * 0.19f) % 1f)
        val rStart = 5f + maxRadius * life * 0.68f
        val rEnd = rStart + 6f + (i % 3) * 3f
        val c = if (i % 2 == 0) colorA else colorB
        val sparkAlpha = (1f - life).coerceIn(0f, 1f) * 0.92f
        drawLine(
            color = c.copy(alpha = sparkAlpha),
            start = Offset(center.x + cos(baseAngle) * rStart, center.y + sin(baseAngle) * rStart),
            end = Offset(center.x + cos(baseAngle) * rEnd, center.y + sin(baseAngle) * rEnd),
            strokeWidth = 1.9f,
            cap = StrokeCap.Round
        )
    }
}
