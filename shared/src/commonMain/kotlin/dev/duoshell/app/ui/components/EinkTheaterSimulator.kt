/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.graphics.Color
import dev.duoshell.app.settings.IdleProtectionStage
import dev.duoshell.app.settings.TheaterMatchup
import dev.duoshell.app.ui.theme.EinkMonochromeColors

internal const val EINK_TERMINAL_THROTTLE_MS = 1_500L
internal const val MAX_EINK_HOURGLASS_TICKS = 8
internal const val EINK_BONSAI_STAGE_THRESHOLD = 4
internal const val EINK_POETRY_ADVANCE_EXTRA_STEPS = 5
internal const val EINK_DISCRETE_FRAME_NANOS_STEP = 100_000_000L

internal data class TheaterPanelVisibility(
    val isVisible: Boolean,
    val viewportTier: TheaterViewportTier,
    val protectionStage: IdleProtectionStage,
    val isLifecycleStarted: Boolean
)

internal data class TheaterRenderingPolicy(
    val useEinkStyle: Boolean,
    val shouldAnimate: Boolean,
    val shouldDiscreteStep: Boolean
)

internal fun resolveTheaterRenderingPolicy(
    isEinkTheme: Boolean,
    matchup: TheaterMatchup,
    visibility: TheaterPanelVisibility
): TheaterRenderingPolicy {
    val useEinkStyle = isEinkTheme || matchup.isEinkInk
    val panelActive = visibility.isVisible &&
        visibility.viewportTier != TheaterViewportTier.TINY_FALLBACK &&
        visibility.protectionStage == IdleProtectionStage.ACTIVE &&
        visibility.isLifecycleStarted
    return TheaterRenderingPolicy(
        useEinkStyle = useEinkStyle,
        shouldAnimate = panelActive && !useEinkStyle,
        shouldDiscreteStep = panelActive && useEinkStyle
    )
}

internal data class TheaterHudChipColors(
    val fill: Color,
    val border: Color,
    val text: Color
)

internal fun resolveTheaterHudChipColors(
    isEinkStyle: Boolean,
    darkFill: Color,
    darkBorder: Color,
    darkText: Color
): TheaterHudChipColors = if (isEinkStyle) {
    TheaterHudChipColors(
        fill = EinkMonochromeColors.PureWhite,
        border = EinkMonochromeColors.PureBlack,
        text = EinkMonochromeColors.PureBlack
    )
} else {
    TheaterHudChipColors(
        fill = darkFill,
        border = darkBorder,
        text = darkText
    )
}

internal data class EinkThrottleDecision(
    val emitImmediately: Boolean,
    val scheduleDelayMs: Long
)

/**
 * Leading + trailing edge cooldown gate for E-Ink terminal output stepping.
 * Prevents high-frequency E-Ink screen flashing during rapid stdout bursts while
 * still delivering one final settled step after output finishes.
 */
internal class EinkDiscreteThrottle(
    private val cooldownMs: Long = EINK_TERMINAL_THROTTLE_MS
) {
    private var lastEmitMs: Long? = null
    private var pending: Boolean = false

    fun reset() {
        lastEmitMs = null
        pending = false
    }

    fun onEvent(nowMs: Long): EinkThrottleDecision {
        val last = lastEmitMs
        val elapsed = if (last == null) cooldownMs else safeMonotonicElapsed(nowMs, last)
        return if (elapsed >= cooldownMs) {
            lastEmitMs = nowMs
            pending = false
            EinkThrottleDecision(emitImmediately = true, scheduleDelayMs = 0L)
        } else {
            pending = true
            EinkThrottleDecision(
                emitImmediately = false,
                scheduleDelayMs = (cooldownMs - elapsed).coerceAtLeast(1L)
            )
        }
    }

    /**
     * Returns `-1L` when nothing is pending, `0L` when consumed cleanly, or `> 0L`
     * remaining milliseconds when woken slightly early by timer jitter.
     */
    fun tryConsumePending(nowMs: Long): Long {
        val last = lastEmitMs
        val elapsed = if (last == null) cooldownMs else safeMonotonicElapsed(nowMs, last)
        return when {
            !pending -> -1L
            elapsed < cooldownMs -> (cooldownMs - elapsed).coerceAtLeast(1L)
            else -> {
                pending = false
                lastEmitMs = nowMs
                0L
            }
        }
    }
}

// ==================== 1. 🛶 E-INK POETRY SCROLL (寒江诗卷) ====================

internal data class EinkPoetryScrollSnapshot(
    val poemIndex: Int = 0,
    val revealedChars: Int = 0,
    val isComplete: Boolean = false,
    val sealStamped: Boolean = false,
    val boatDriftStep: Int = 0,
    val birdStep: Int = 0,
    val rippleStep: Int = 0
)

/**
 * Discrete event-driven simulator for the minimalist E-Ink river poetry scroll.
 * Strictly zero idle timers: verses reveal and scenery shifts only on key strikes,
 * tap boosts, or throttled terminal updates.
 */
internal class EinkPoetryScrollSimulator {
    private var poemIndex: Int = 0
    private var revealedChars: Int = 0
    private var isComplete: Boolean = false
    private var sealStamped: Boolean = false
    private var extraStepsAfterComplete: Int = 0
    private var boatDriftStep: Int = 0
    private var birdStep: Int = 0
    private var rippleStep: Int = 0
    private var stepCounter: Int = 0

    fun currentSnapshot(): EinkPoetryScrollSnapshot = EinkPoetryScrollSnapshot(
        poemIndex = poemIndex,
        revealedChars = revealedChars,
        isComplete = isComplete,
        sealStamped = sealStamped,
        boatDriftStep = boatDriftStep,
        birdStep = birdStep,
        rippleStep = rippleStep
    )

    fun recordKeyImpulse(impulse: TheaterKeyImpulse) {
        when (impulse.kind) {
            TheaterKeyImpulseKind.HEAVY_ENTER -> {
                advanceScenery(strong = true)
                if (isComplete) {
                    advanceToNextPoem()
                } else {
                    revealBy(6)
                }
            }
            TheaterKeyImpulseKind.INTERRUPT_PARRY -> {
                advanceScenery(strong = true)
                if (isComplete) {
                    advanceToNextPoem()
                } else {
                    revealBy(EinkPoetryCatalog.poemAt(poemIndex).couplet.length)
                }
            }
            TheaterKeyImpulseKind.TAP_STRIKE,
            TheaterKeyImpulseKind.LAYER_SHIFT -> {
                advanceSmallStep()
            }
        }
    }

    fun triggerTapBoost() {
        advanceScenery(strong = true)
        if (isComplete) {
            advanceToNextPoem()
        } else {
            revealBy(EinkPoetryCatalog.poemAt(poemIndex).couplet.length)
        }
    }

    fun recordTerminalUpdate() {
        advanceSmallStep()
    }

    fun recordTerminalTone(tone: TerminalToneHint) {
        when (tone) {
            TerminalToneHint.SUCCESS_SURGE -> {
                if (!isComplete) {
                    revealBy(2)
                }
            }
            TerminalToneHint.ERROR_SURGE -> {
                birdStep = (birdStep + 1) % 4
            }
            TerminalToneHint.NEUTRAL -> Unit
        }
    }

    fun step(): EinkPoetryScrollSnapshot = currentSnapshot()

    private fun advanceSmallStep() {
        advanceScenery(strong = false)
        if (isComplete) {
            extraStepsAfterComplete += 1
            if (extraStepsAfterComplete >= EINK_POETRY_ADVANCE_EXTRA_STEPS) {
                advanceToNextPoem()
            }
        } else {
            revealBy(2)
        }
    }

    private fun revealBy(delta: Int) {
        val total = EinkPoetryCatalog.poemAt(poemIndex).couplet.length
        revealedChars = (revealedChars + delta).coerceAtMost(total)
        if (revealedChars >= total) {
            isComplete = true
            sealStamped = true
            extraStepsAfterComplete = 0
        }
    }

    private fun advanceToNextPoem() {
        poemIndex = (poemIndex + 1) % EinkPoetryCatalog.size
        revealedChars = 0
        isComplete = false
        sealStamped = false
        extraStepsAfterComplete = 0
    }

    private fun advanceScenery(strong: Boolean) {
        stepCounter += 1
        rippleStep = (rippleStep + 1) % 4
        if (strong || stepCounter % 2 == 0) {
            boatDriftStep = (boatDriftStep + 1) % 6
        }
        if (strong || stepCounter % 3 == 0) {
            birdStep = (birdStep + 1) % 4
        }
    }
}

// ==================== 2. 🎋 E-INK ZEN BAMBOO & KARESANSUI ====================

internal data class EinkZenBambooSnapshot(
    val swayStep: Int = 0,
    val leafDensityTier: Int = 1,
    val ripplePhase: Int = 0,
    val windGust: Boolean = false,
    val calmStonePose: Int = 0,
    val stepCount: Int = 0
)

internal class EinkZenBambooSimulator {
    private var swayStep: Int = 0
    private var leafDensityTier: Int = 1
    private var ripplePhase: Int = 0
    private var windGust: Boolean = false
    private var calmStonePose: Int = 0
    private var stepCount: Int = 0

    fun currentSnapshot(): EinkZenBambooSnapshot = EinkZenBambooSnapshot(
        swayStep = swayStep,
        leafDensityTier = leafDensityTier,
        ripplePhase = ripplePhase,
        windGust = windGust,
        calmStonePose = calmStonePose,
        stepCount = stepCount
    )

    fun recordKeyImpulse(impulse: TheaterKeyImpulse) {
        stepCount += 1
        when (impulse.kind) {
            TheaterKeyImpulseKind.HEAVY_ENTER -> {
                windGust = true
                swayStep = (swayStep + 1) % 4
                ripplePhase = (ripplePhase + 1) % 4
                leafDensityTier = (leafDensityTier % 4) + 1
            }
            TheaterKeyImpulseKind.INTERRUPT_PARRY -> {
                windGust = false
                swayStep = 0
                ripplePhase = 0
                calmStonePose = (calmStonePose + 1) % 2
            }
            TheaterKeyImpulseKind.TAP_STRIKE,
            TheaterKeyImpulseKind.LAYER_SHIFT -> {
                windGust = false
                ripplePhase = (ripplePhase + 1) % 4
                if (stepCount % 2 == 0) {
                    swayStep = (swayStep + 1) % 4
                }
                if (stepCount % 4 == 0) {
                    leafDensityTier = (leafDensityTier % 4) + 1
                }
            }
        }
    }

    fun triggerTapBoost() {
        stepCount += 1
        windGust = true
        swayStep = (swayStep + 1) % 4
        ripplePhase = (ripplePhase + 1) % 4
        leafDensityTier = 4
    }

    fun recordTerminalUpdate() {
        stepCount += 1
        windGust = false
        ripplePhase = (ripplePhase + 1) % 4
        swayStep = (swayStep + 1) % 4
    }

    fun recordTerminalTone(tone: TerminalToneHint) {
        when (tone) {
            TerminalToneHint.ERROR_SURGE -> {
                windGust = true
                swayStep = 3
            }
            TerminalToneHint.SUCCESS_SURGE -> {
                windGust = false
                swayStep = 1
                leafDensityTier = 4
            }
            TerminalToneHint.NEUTRAL -> Unit
        }
    }

    fun step(): EinkZenBambooSnapshot = currentSnapshot()
}

// ==================== 3. ⏳ E-INK FLIP CLOCK & HOURGLASS ====================

internal data class EinkFlipHourglassSnapshot(
    val hour: Int = 12,
    val minute: Int = 0,
    val sandTicks: Int = 0,
    val hourglassFlipped: Boolean = false,
    val flipCycleCount: Int = 0,
    val minuteChangeCount: Int = 0
)

internal class EinkFlipHourglassSimulator {
    private var hour: Int = 12
    private var minute: Int = 0
    private var sandTicks: Int = 0
    private var hourglassFlipped: Boolean = false
    private var flipCycleCount: Int = 0
    private var minuteChangeCount: Int = 0

    fun currentSnapshot(): EinkFlipHourglassSnapshot = EinkFlipHourglassSnapshot(
        hour = hour,
        minute = minute,
        sandTicks = sandTicks,
        hourglassFlipped = hourglassFlipped,
        flipCycleCount = flipCycleCount,
        minuteChangeCount = minuteChangeCount
    )

    fun syncWallClock(newHour: Int, newMinute: Int): Boolean {
        val cleanHour = ((newHour % 24) + 24) % 24
        val cleanMinute = ((newMinute % 60) + 60) % 60
        if (cleanHour == hour && cleanMinute == minute) {
            return false
        }
        hour = cleanHour
        minute = cleanMinute
        minuteChangeCount += 1
        return true
    }

    fun recordKeyImpulse(impulse: TheaterKeyImpulse) {
        when (impulse.kind) {
            TheaterKeyImpulseKind.HEAVY_ENTER -> advanceSandTicks(steps = 2)
            TheaterKeyImpulseKind.INTERRUPT_PARRY -> flipHourglassNow()
            TheaterKeyImpulseKind.TAP_STRIKE,
            TheaterKeyImpulseKind.LAYER_SHIFT -> advanceSandTicks(steps = 1)
        }
    }

    fun triggerTapBoost() {
        advanceSandTicks(steps = 2)
    }

    fun recordTerminalUpdate() {
        advanceSandTicks(steps = 1)
    }

    fun recordTerminalTone(tone: TerminalToneHint) {
        when (tone) {
            TerminalToneHint.SUCCESS_SURGE -> advanceSandTicks(steps = 2)
            TerminalToneHint.ERROR_SURGE -> sandTicks = 0
            TerminalToneHint.NEUTRAL -> Unit
        }
    }

    fun step(): EinkFlipHourglassSnapshot = currentSnapshot()

    private fun advanceSandTicks(steps: Int) {
        repeat(steps.coerceAtLeast(1)) {
            if (sandTicks >= MAX_EINK_HOURGLASS_TICKS) {
                sandTicks = 0
                hourglassFlipped = !hourglassFlipped
                flipCycleCount += 1
            } else {
                sandTicks += 1
            }
        }
    }

    private fun flipHourglassNow() {
        sandTicks = 0
        hourglassFlipped = !hourglassFlipped
        flipCycleCount += 1
    }
}

// ==================== 4. 🌱 E-INK PIXEL BONSAI GROWTH ====================

internal enum class EinkBonsaiStage(val stepIndex: Int) {
    SEED(0),
    SPROUT(1),
    BRANCHES(2),
    FOLIAGE(3),
    BLOSSOM_FRUIT(4);

    fun next(): EinkBonsaiStage = entries[(ordinal + 1) % entries.size]
}

internal data class EinkBonsaiSnapshot(
    val stage: EinkBonsaiStage = EinkBonsaiStage.SEED,
    val stageProgress: Int = 0,
    val stageThreshold: Int = EINK_BONSAI_STAGE_THRESHOLD,
    val harvestCycles: Int = 0,
    val totalGrowthTicks: Int = 0,
    val leafVariant: Int = 0
)

internal class EinkBonsaiGrowthSimulator {
    private var stage: EinkBonsaiStage = EinkBonsaiStage.SEED
    private var stageProgress: Int = 0
    private var harvestCycles: Int = 0
    private var totalGrowthTicks: Int = 0
    private var leafVariant: Int = 0

    fun currentSnapshot(): EinkBonsaiSnapshot = EinkBonsaiSnapshot(
        stage = stage,
        stageProgress = stageProgress,
        stageThreshold = EINK_BONSAI_STAGE_THRESHOLD,
        harvestCycles = harvestCycles,
        totalGrowthTicks = totalGrowthTicks,
        leafVariant = leafVariant
    )

    fun recordKeyImpulse(impulse: TheaterKeyImpulse) {
        when (impulse.kind) {
            TheaterKeyImpulseKind.HEAVY_ENTER -> advanceGrowth(ticks = 2)
            TheaterKeyImpulseKind.INTERRUPT_PARRY -> {
                leafVariant = (leafVariant + 1) % 2
                advanceGrowth(ticks = 1)
            }
            TheaterKeyImpulseKind.TAP_STRIKE,
            TheaterKeyImpulseKind.LAYER_SHIFT -> advanceGrowth(ticks = 1)
        }
    }

    fun triggerTapBoost() {
        advanceGrowth(ticks = 2)
    }

    fun recordTerminalUpdate() {
        advanceGrowth(ticks = 1)
    }

    fun recordTerminalTone(tone: TerminalToneHint) {
        when (tone) {
            TerminalToneHint.SUCCESS_SURGE -> advanceGrowth(ticks = 2)
            TerminalToneHint.ERROR_SURGE -> leafVariant = (leafVariant + 1) % 2
            TerminalToneHint.NEUTRAL -> Unit
        }
    }

    fun step(): EinkBonsaiSnapshot = currentSnapshot()

    private fun advanceGrowth(ticks: Int) {
        repeat(ticks.coerceAtLeast(1)) {
            totalGrowthTicks += 1
            leafVariant = totalGrowthTicks % 2
            stageProgress += 1
            if (stageProgress >= EINK_BONSAI_STAGE_THRESHOLD) {
                stageProgress = 0
                val wasFullBloom = stage == EinkBonsaiStage.BLOSSOM_FRUIT
                stage = stage.next()
                if (wasFullBloom) {
                    harvestCycles += 1
                }
            }
        }
    }
}

// ==================== DISCRETE E-INK STEPPING DRIVER ====================

/**
 * Drives [BattleFrameCoordinator] strictly on discrete user/terminal/clock/rotation events
 * so E-Ink theaters consume zero idle frames (`withFrameNanos` remains completely off).
 */
internal class EinkDiscreteSteppingDriver(
    private val coordinator: BattleFrameCoordinator,
    private val cartridgeHub: TheaterCartridgeHub
) {
    private var syntheticFrameNanos: Long = EINK_DISCRETE_FRAME_NANOS_STEP
    private var primed: Boolean = false

    fun onActivate(
        nowMs: Long,
        matchup: TheaterMatchup,
        wallClock: EinkWallClockTime,
        currentState: BattlePublishState
    ): BattlePublishState {
        coordinator.onActivate(nowMs)
        coordinator.setActiveMatchup(matchup)
        cartridgeHub.syncEinkWallClock(wallClock.hour, wallClock.minute)
        primed = true
        return commitDiscreteFrame(nowMs, currentState)
    }

    fun onDeactivate() {
        primed = false
        coordinator.onDeactivate()
    }

    fun onKeyImpulse(nowMs: Long, impulse: TheaterKeyImpulse, currentState: BattlePublishState): BattlePublishState {
        ensurePrimed(nowMs, currentState)
        coordinator.recordKeyImpulse(impulse)
        return commitDiscreteFrame(nowMs, currentState)
    }

    fun onTapBoost(nowMs: Long, currentState: BattlePublishState): BattlePublishState {
        ensurePrimed(nowMs, currentState)
        coordinator.triggerTapBoost(nowMs)
        return commitDiscreteFrame(nowMs, currentState)
    }

    fun onTerminalUpdate(nowMs: Long, tone: TerminalToneHint, currentState: BattlePublishState): BattlePublishState {
        ensurePrimed(nowMs, currentState)
        coordinator.recordTerminalTone(tone)
        coordinator.recordTerminalUpdate(nowMs)
        return commitDiscreteFrame(nowMs, currentState)
    }

    fun onMinuteTick(nowMs: Long, hour: Int, minute: Int, currentState: BattlePublishState): BattlePublishState? {
        if (!cartridgeHub.syncEinkWallClock(hour, minute)) {
            return null
        }
        ensurePrimed(nowMs, currentState)
        return commitDiscreteFrame(nowMs, currentState)
    }

    fun onMatchupChanged(
        nowMs: Long,
        matchup: TheaterMatchup,
        wallClock: EinkWallClockTime,
        currentState: BattlePublishState
    ): BattlePublishState {
        coordinator.setActiveMatchup(matchup)
        cartridgeHub.syncEinkWallClock(wallClock.hour, wallClock.minute)
        ensurePrimed(nowMs, currentState)
        return commitDiscreteFrame(nowMs, currentState)
    }

    private fun ensurePrimed(nowMs: Long, currentState: BattlePublishState) {
        if (!primed) {
            coordinator.onActivate(nowMs)
            syntheticFrameNanos += EINK_DISCRETE_FRAME_NANOS_STEP
            coordinator.onFrame(syntheticFrameNanos, nowMs, currentState)
            primed = true
        }
    }

    private fun commitDiscreteFrame(nowMs: Long, currentState: BattlePublishState): BattlePublishState {
        syntheticFrameNanos += EINK_DISCRETE_FRAME_NANOS_STEP
        val decision = coordinator.onFrame(
            frameNanos = syntheticFrameNanos,
            nowMs = nowMs,
            currentState = currentState,
            isDiscreteEink = true
        )
        return decision.state
    }
}
