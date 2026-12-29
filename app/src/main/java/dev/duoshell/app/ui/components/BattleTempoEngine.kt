/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import dev.duoshell.app.settings.TheaterMatchup
import kotlin.math.PI

enum class BattleIntensity {
    STANDOFF,
    SKIRMISH,
    CLIMAX,
    FINISHER
}

data class BattleTempoSnapshot(
    val intensity: BattleIntensity,
    val updatesInWindow: Int,
    val comboCount: Int,
    val boostRemainingMs: Long,
    val finisherRemainingMs: Long,
    val tempoMultiplier: Float
)

internal const val BATTLE_WINDOW_MS = 1_500L
internal const val BATTLE_SKIRMISH_THRESHOLD = 1
internal const val BATTLE_CLIMAX_THRESHOLD = 5
internal const val BATTLE_TAP_BOOST_DURATION_MS = 2_500L
internal const val BATTLE_FINISHER_DURATION_MS = 1_200L

internal const val BATTLE_STANDOFF_FRAME_INTERVAL_MS = 40L // ~24-25 fps
internal const val BATTLE_SKIRMISH_FRAME_INTERVAL_MS = 20L // ~40-48 fps on high-Hz, 30 fps on 60Hz
internal const val BATTLE_CLIMAX_FRAME_INTERVAL_MS = 16L // <= 60 fps
internal const val BATTLE_FINISHER_FRAME_INTERVAL_MS = 25L // ~40 fps
internal const val BATTLE_FRAME_PREWAKE_HEADROOM_MS = 12L
internal const val NANOS_PER_MS = 1_000_000L

internal const val BATTLE_STANDOFF_TEMPO = 0.72f
internal const val BATTLE_MIN_TEMPO = 0.25f
internal const val BATTLE_MAX_TEMPO = 2.60f
internal const val BATTLE_MAX_FRAME_DELTA_SEC = 0.10f
internal const val BATTLE_PHASE_WRAP_SEC = (PI * 200.0).toFloat()

internal data class BattleFrameTick(
    val shouldRender: Boolean,
    val deltaSec: Float,
    val nextPhaseSec: Float,
    val nextPreWaitMs: Long
)

internal fun safeMonotonicElapsed(now: Long, since: Long): Long {
    if (now <= since) return 0L
    if (since < 0L && now > Long.MAX_VALUE + since) return Long.MAX_VALUE
    return now - since
}

/**
 * Target frame pacing interval for the theater Canvas loop.
 * Lower intensity drops to ~25fps with pre-wait sleep to conserve power while keeping lively arcade footsies.
 */
internal fun targetFrameIntervalMs(intensity: BattleIntensity): Long = when (intensity) {
    BattleIntensity.STANDOFF -> BATTLE_STANDOFF_FRAME_INTERVAL_MS
    BattleIntensity.SKIRMISH -> BATTLE_SKIRMISH_FRAME_INTERVAL_MS
    BattleIntensity.CLIMAX -> BATTLE_CLIMAX_FRAME_INTERVAL_MS
    BattleIntensity.FINISHER -> BATTLE_FINISHER_FRAME_INTERVAL_MS
}

/**
 * Clamps frame delta seconds to `[0f, maxDeltaSec]` and guards against NaN/Infinity/negative spikes
 * (such as resuming from OLED screensaver or background hibernation).
 */
internal fun clampFrameDeltaSec(deltaSec: Float, maxDeltaSec: Float = BATTLE_MAX_FRAME_DELTA_SEC): Float {
    val safeMax = if (maxDeltaSec.isFinite() && maxDeltaSec > 0f) maxDeltaSec else BATTLE_MAX_FRAME_DELTA_SEC
    if (!deltaSec.isFinite() || deltaSec <= 0f) return 0f
    return deltaSec.coerceAtMost(safeMax)
}

/**
 * Advances the continuous animation phase clock deterministically without unbounded float drift.
 */
internal fun advanceBattlePhaseSec(currentPhaseSec: Float, deltaSec: Float, tempoMultiplier: Float): Float {
    val safePhase = if (currentPhaseSec.isFinite() && currentPhaseSec >= 0f) currentPhaseSec else 0f
    val safeDt = clampFrameDeltaSec(deltaSec)
    val safeTempo = if (tempoMultiplier.isFinite()) {
        tempoMultiplier.coerceIn(0f, BATTLE_MAX_TEMPO)
    } else {
        BATTLE_STANDOFF_TEMPO
    }
    val next = safePhase + safeDt * safeTempo
    return if (next >= BATTLE_PHASE_WRAP_SEC) next % BATTLE_PHASE_WRAP_SEC else next
}

internal fun resolveTempoMultiplier(
    intensity: BattleIntensity,
    updatesInWindow: Int,
    boostRemainingMs: Long,
    finisherRemainingMs: Long
): Float = when (intensity) {
    BattleIntensity.STANDOFF -> BATTLE_STANDOFF_TEMPO
    BattleIntensity.SKIRMISH -> {
        val extra = (updatesInWindow - BATTLE_SKIRMISH_THRESHOLD).coerceIn(0, 3)
        (1.18f + extra * 0.14f).coerceIn(BATTLE_MIN_TEMPO, BATTLE_MAX_TEMPO)
    }
    BattleIntensity.CLIMAX -> {
        val burstExtra = (updatesInWindow - BATTLE_CLIMAX_THRESHOLD).coerceAtLeast(0) * 0.08f
        val boostExtra = if (boostRemainingMs > 0L) 0.25f else 0f
        (1.90f + burstExtra + boostExtra).coerceIn(BATTLE_MIN_TEMPO, BATTLE_MAX_TEMPO)
    }
    BattleIntensity.FINISHER -> {
        val ratio = (finisherRemainingMs.toFloat() / BATTLE_FINISHER_DURATION_MS.toFloat()).coerceIn(0f, 1f)
        (BATTLE_MIN_TEMPO + 0.55f * ratio).coerceIn(BATTLE_MIN_TEMPO, BATTLE_MAX_TEMPO)
    }
}

/**
 * Deterministic pure-Kotlin state machine driving the Cyber Theater battle intensity from
 * terminal output render ticks and user tap boosts.
 *
 * All transitions depend solely on event history and the supplied `nowMs` timestamp so JVM unit
 * tests can exhaustively exercise every threshold and cooldown without Robolectric or sleeps.
 */
class BattleTempoEngine(
    private val maxStoredTimestamps: Int = 512
) {
    private val updateTimestamps = ArrayDeque<Long>()
    private var lastEventMs: Long? = null
    private var lastObservedMs: Long = Long.MIN_VALUE
    private var boostUntilMs: Long = Long.MIN_VALUE
    private var finisherUntilMs: Long = Long.MIN_VALUE
    private var climaxPendingFinisher: Boolean = false
    private var comboCount: Int = 0

    fun reset() {
        updateTimestamps.clear()
        lastEventMs = null
        lastObservedMs = Long.MIN_VALUE
        boostUntilMs = Long.MIN_VALUE
        finisherUntilMs = Long.MIN_VALUE
        climaxPendingFinisher = false
        comboCount = 0
    }

    fun recordTerminalUpdate(nowMs: Long): BattleTempoSnapshot {
        val monotonicNow = resolveMonotonicNow(nowMs)
        settle(monotonicNow)
        // New terminal activity interrupts any ongoing finisher pose to re-engage immediately.
        finisherUntilMs = Long.MIN_VALUE
        val cap = maxStoredTimestamps.coerceAtLeast(BATTLE_CLIMAX_THRESHOLD)
        while (updateTimestamps.size >= cap) {
            updateTimestamps.removeFirst()
        }
        updateTimestamps.addLast(monotonicNow)
        lastEventMs = monotonicNow
        comboCount += 1
        if (updateTimestamps.size >= BATTLE_CLIMAX_THRESHOLD) {
            climaxPendingFinisher = true
        }
        return buildSnapshot(monotonicNow)
    }

    fun triggerTapBoost(nowMs: Long): BattleTempoSnapshot {
        val monotonicNow = resolveMonotonicNow(nowMs)
        settle(monotonicNow)
        finisherUntilMs = Long.MIN_VALUE
        boostUntilMs = safeAddMs(monotonicNow, BATTLE_TAP_BOOST_DURATION_MS)
        climaxPendingFinisher = true
        comboCount += 1
        return buildSnapshot(monotonicNow)
    }

    fun snapshot(nowMs: Long): BattleTempoSnapshot {
        val monotonicNow = resolveMonotonicNow(nowMs)
        settle(monotonicNow)
        return buildSnapshot(monotonicNow)
    }

    private fun resolveMonotonicNow(rawNowMs: Long): Long =
        if (lastObservedMs == Long.MIN_VALUE) rawNowMs else maxOf(rawNowMs, lastObservedMs)

    private fun settle(nowMs: Long) {
        lastObservedMs = nowMs
        while (updateTimestamps.isNotEmpty() && isExpiredFromWindow(updateTimestamps.first(), nowMs)) {
            updateTimestamps.removeFirst()
        }

        val isWindowCalm = updateTimestamps.isEmpty() && nowMs >= boostUntilMs
        if (isWindowCalm && climaxPendingFinisher) {
            val lastUpdateExpiryMs = lastEventMs?.let { safeAddMs(it, BATTLE_WINDOW_MS) } ?: Long.MIN_VALUE
            val calmAtMs = maxOf(lastUpdateExpiryMs, boostUntilMs)
            finisherUntilMs = safeAddMs(calmAtMs, BATTLE_FINISHER_DURATION_MS)
            climaxPendingFinisher = false
        }

        if (isWindowCalm && nowMs >= finisherUntilMs) {
            finisherUntilMs = Long.MIN_VALUE
            comboCount = 0
        }
    }

    private fun buildSnapshot(nowMs: Long): BattleTempoSnapshot {
        val updates = updateTimestamps.size
        val boostRemaining = if (boostUntilMs > nowMs) safeRemainingMs(boostUntilMs, nowMs) else 0L
        val finisherRemaining = if (finisherUntilMs > nowMs) safeRemainingMs(finisherUntilMs, nowMs) else 0L
        val intensity = when {
            updates >= BATTLE_CLIMAX_THRESHOLD || boostRemaining > 0L -> BattleIntensity.CLIMAX
            updates >= BATTLE_SKIRMISH_THRESHOLD -> BattleIntensity.SKIRMISH
            finisherRemaining > 0L -> BattleIntensity.FINISHER
            else -> BattleIntensity.STANDOFF
        }
        return BattleTempoSnapshot(
            intensity = intensity,
            updatesInWindow = updates,
            comboCount = comboCount,
            boostRemainingMs = boostRemaining,
            finisherRemainingMs = finisherRemaining,
            tempoMultiplier = resolveTempoMultiplier(
                intensity = intensity,
                updatesInWindow = updates,
                boostRemainingMs = boostRemaining,
                finisherRemainingMs = finisherRemaining
            )
        )
    }

    private fun isExpiredFromWindow(timestampMs: Long, nowMs: Long): Boolean =
        safeMonotonicElapsed(nowMs, timestampMs) >= BATTLE_WINDOW_MS

    private fun safeAddMs(baseMs: Long, deltaMs: Long): Long {
        if (deltaMs <= 0L) return baseMs
        return if (baseMs > Long.MAX_VALUE - deltaMs) Long.MAX_VALUE else baseMs + deltaMs
    }

    private fun safeRemainingMs(untilMs: Long, nowMs: Long): Long = safeMonotonicElapsed(untilMs, nowMs)
}

/**
 * Monotonic elapsed-time frame pacer for high-refresh-rate displays (90Hz / 120Hz / 144Hz+).
 *
 * Ensures [CyberTheaterPanel] never triggers Canvas/state updates faster than the target cadence
 * for the active [BattleIntensity] (`>= 16ms` / <=60fps for [BattleIntensity.CLIMAX],
 * `>= 20ms` / ~40-50fps for [BattleIntensity.SKIRMISH], `>= 25ms` / ~40fps for
 * [BattleIntensity.FINISHER], and `>= 40ms` / ~25fps for [BattleIntensity.STANDOFF]), preserves full
 * elapsed phase accumulation across skipped vsyncs, and clamps monotonically across hibernation resumes
 * or clock skew.
 */
internal class BattleFramePacer {
    private var hasRenderedFrame: Boolean = false
    private var hasObservedFrame: Boolean = false
    private var lastRenderedFrameNanos: Long = 0L
    private var lastObservedFrameNanos: Long = 0L

    fun reset() {
        hasRenderedFrame = false
        hasObservedFrame = false
        lastRenderedFrameNanos = 0L
        lastObservedFrameNanos = 0L
    }

    fun isFrameDue(frameNanos: Long, intensity: BattleIntensity): Boolean {
        val monotonicNanos = resolveMonotonicNanos(frameNanos)
        if (!hasRenderedFrame) return true
        val targetIntervalNanos = targetFrameIntervalMs(intensity) * NANOS_PER_MS
        return safeMonotonicElapsed(monotonicNanos, lastRenderedFrameNanos) >= targetIntervalNanos
    }

    fun preWaitMs(frameNanos: Long, intensity: BattleIntensity): Long {
        val monotonicNanos = resolveMonotonicNanos(frameNanos)
        val intervalMs = targetFrameIntervalMs(intensity)
        if (intervalMs < 25L || !hasRenderedFrame) return 0L
        val elapsedMs = safeMonotonicElapsed(monotonicNanos, lastRenderedFrameNanos) / NANOS_PER_MS
        val remainingMs = (intervalMs - elapsedMs).coerceAtLeast(0L)
        return (remainingMs - BATTLE_FRAME_PREWAKE_HEADROOM_MS).coerceAtLeast(0L)
    }

    fun commitFrame(
        frameNanos: Long,
        currentPhaseSec: Float,
        intensity: BattleIntensity,
        tempoMultiplier: Float
    ): BattleFrameTick {
        val monotonicNanos = resolveMonotonicNanos(frameNanos)
        val deltaSec = if (!hasRenderedFrame) {
            0f
        } else {
            val elapsedNanos = safeMonotonicElapsed(monotonicNanos, lastRenderedFrameNanos)
            clampFrameDeltaSec(elapsedNanos / 1_000_000_000f)
        }
        hasRenderedFrame = true
        lastRenderedFrameNanos = monotonicNanos
        val nextPhaseSec = advanceBattlePhaseSec(
            currentPhaseSec = currentPhaseSec,
            deltaSec = deltaSec,
            tempoMultiplier = tempoMultiplier
        )
        val intervalMs = targetFrameIntervalMs(intensity)
        val nextPreWaitMs = if (intervalMs >= 25L) {
            (intervalMs - BATTLE_FRAME_PREWAKE_HEADROOM_MS).coerceAtLeast(0L)
        } else {
            0L
        }
        return BattleFrameTick(
            shouldRender = true,
            deltaSec = deltaSec,
            nextPhaseSec = nextPhaseSec,
            nextPreWaitMs = nextPreWaitMs
        )
    }

    fun tryAdvance(
        frameNanos: Long,
        currentPhaseSec: Float,
        intensity: BattleIntensity,
        tempoMultiplier: Float
    ): BattleFrameTick {
        if (!isFrameDue(frameNanos, intensity)) {
            val safePhase = if (currentPhaseSec.isFinite() && currentPhaseSec >= 0f) currentPhaseSec else 0f
            return BattleFrameTick(
                shouldRender = false,
                deltaSec = 0f,
                nextPhaseSec = safePhase,
                nextPreWaitMs = preWaitMs(frameNanos, intensity)
            )
        }
        return commitFrame(
            frameNanos = frameNanos,
            currentPhaseSec = currentPhaseSec,
            intensity = intensity,
            tempoMultiplier = tempoMultiplier
        )
    }

    private fun resolveMonotonicNanos(rawFrameNanos: Long): Long {
        val monotonic = if (!hasObservedFrame) {
            rawFrameNanos
        } else {
            maxOf(rawFrameNanos, lastObservedFrameNanos)
        }
        hasObservedFrame = true
        lastObservedFrameNanos = monotonic
        return monotonic
    }
}

internal data class BattlePublishState(
    val snapshot: BattleTempoSnapshot,
    val bout: EmergentBoutSnapshot,
    val phaseSec: Float = 0f,
    val lastBurstPhaseSec: Float = -10f,
    val stage: ArenaStageState = ArenaStageState(),
    val cartridge: TheaterCartridgeState = TheaterCartridgeState()
)

internal data class BattleFrameDecision(
    val published: Boolean,
    val nextPreWaitMs: Long,
    val state: BattlePublishState
)

private const val DEFAULT_STAGE_SEED_SALT = 0x6B4591D37E2A5C0BL
private const val DEFAULT_CARTRIDGE_SEED_SALT = 0x52E81A9C3F046D73L

/**
 * Coordinates [BattleTempoEngine], [BattleFramePacer], and [EmergentBoutSimulator] so terminal
 * output ticks and tap boosts update non-Compose engine state only, while observable Compose UI
 * state ([BattlePublishState]) is published exclusively when [BattleFramePacer] grants a frame.
 */
internal class BattleFrameCoordinator(
    private val engine: BattleTempoEngine = BattleTempoEngine(),
    private val pacer: BattleFramePacer = BattleFramePacer(),
    private val boutSimulator: EmergentBoutSimulator = EmergentBoutSimulator(),
    private val stageEvolution: BattleStageEvolution = BattleStageEvolution(),
    private val cartridgeHub: TheaterCartridgeHub = TheaterCartridgeHub()
) {
    constructor(seed: Long) : this(
        boutSimulator = EmergentBoutSimulator(seed = seed),
        stageEvolution = BattleStageEvolution(seed = seed xor DEFAULT_STAGE_SEED_SALT),
        cartridgeHub = TheaterCartridgeHub(seed = seed xor DEFAULT_CARTRIDGE_SEED_SALT)
    )

    private var liveIntensity: BattleIntensity = BattleIntensity.STANDOFF
    private var pendingBurst: Boolean = false
    private var activeMatchup: TheaterMatchup = TheaterMatchup.GUAN_YU_VS_QIN_QIONG

    fun initialState(nowMs: Long): BattlePublishState {
        val snap = engine.snapshot(nowMs)
        liveIntensity = snap.intensity
        return BattlePublishState(
            snapshot = snap,
            bout = boutSimulator.snapshot(),
            stage = stageEvolution.currentStageState(),
            cartridge = cartridgeHub.initialState()
        )
    }

    fun onDeactivate() {
        pacer.reset()
        pendingBurst = false
        liveIntensity = BattleIntensity.STANDOFF
    }

    fun onActivate(nowMs: Long) {
        pacer.reset()
        liveIntensity = engine.snapshot(nowMs).intensity
    }

    fun recordTerminalUpdate(nowMs: Long): Boolean = applyExternalEvent(isTapBoost = false) {
        engine.recordTerminalUpdate(nowMs)
    }

    fun triggerTapBoost(nowMs: Long): Boolean = applyExternalEvent(isTapBoost = true) {
        engine.triggerTapBoost(nowMs)
    }

    fun setActiveMatchup(matchup: TheaterMatchup) {
        activeMatchup = matchup
        stageEvolution.setMatchup(matchup)
    }

    fun updateOrbitalTelemetry(feed: OrbitalTelemetryFeed) {
        cartridgeHub.updateOrbitalTelemetry(feed)
    }

    fun updateSketchPhysicsScene(sceneJson: String) {
        cartridgeHub.updateSketchPhysicsScene(sceneJson)
    }

    fun recordTerminalTone(tone: TerminalToneHint) {
        if (activeMatchup.isArcadeFighter) {
            stageEvolution.recordTerminalTone(tone)
        } else {
            cartridgeHub.recordTerminalTone(activeMatchup, tone)
        }
    }

    fun recordKeyImpulse(impulse: TheaterKeyImpulse): Boolean {
        if (!activeMatchup.isArcadeFighter) {
            val wakes = cartridgeHub.recordKeyImpulse(activeMatchup, impulse)
            if (wakes) {
                pendingBurst = true
            }
            return liveIntensity == BattleIntensity.STANDOFF && wakes
        }
        stageEvolution.recordKeyImpulse(impulse)
        return when (impulse.kind) {
            TheaterKeyImpulseKind.HEAVY_ENTER -> {
                boutSimulator.applyHeavyStrikeImpulse(liveIntensity)
                pendingBurst = true
                liveIntensity == BattleIntensity.STANDOFF
            }
            TheaterKeyImpulseKind.INTERRUPT_PARRY -> {
                boutSimulator.applyExternalParry(liveIntensity)
                pendingBurst = true
                liveIntensity == BattleIntensity.STANDOFF
            }
            TheaterKeyImpulseKind.TAP_STRIKE,
            TheaterKeyImpulseKind.LAYER_SHIFT -> {
                boutSimulator.notifyCombatImpulse(isTapBoost = false)
                false
            }
        }
    }

    fun onFrame(
        frameNanos: Long,
        nowMs: Long,
        currentState: BattlePublishState,
        isDiscreteEink: Boolean = false
    ): BattleFrameDecision {
        val gateIntensity = liveIntensity
        if (!pacer.isFrameDue(frameNanos, gateIntensity)) {
            return BattleFrameDecision(
                published = false,
                nextPreWaitMs = pacer.preWaitMs(frameNanos, gateIntensity),
                state = currentState
            )
        }
        val settled = engine.snapshot(nowMs)
        liveIntensity = settled.intensity
        val tick = pacer.commitFrame(
            frameNanos = frameNanos,
            currentPhaseSec = currentState.phaseSec,
            intensity = settled.intensity,
            tempoMultiplier = settled.tempoMultiplier
        )
        val simDt = (tick.deltaSec * if (settled.intensity == BattleIntensity.CLIMAX) 1.15f else 1.0f)
            .coerceAtMost(BATTLE_MAX_FRAME_DELTA_SEC)
        val nextBout: EmergentBoutSnapshot
        val nextStage: ArenaStageState
        val nextCartridge: TheaterCartridgeState
        if (activeMatchup.isArcadeFighter) {
            val effectiveSimDt = resolveEffectiveSimDelta(simDt, stageEvolution.currentStageState())
            nextBout = boutSimulator.step(
                deltaSec = effectiveSimDt,
                snapshot = settled,
                phaseSec = tick.nextPhaseSec
            )
            nextStage = stageEvolution.step(
                deltaSec = simDt,
                snapshot = settled,
                bout = nextBout
            )
            nextCartridge = currentState.cartridge
        } else {
            nextBout = currentState.bout
            nextStage = currentState.stage
            nextCartridge = cartridgeHub.stepActive(
                matchup = activeMatchup,
                deltaSec = simDt,
                snapshot = settled,
                current = currentState.cartridge,
                isDiscreteEink = isDiscreteEink
            )
        }
        val nextBurstPhaseSec = if (pendingBurst) {
            pendingBurst = false
            tick.nextPhaseSec
        } else {
            currentState.lastBurstPhaseSec
        }
        return BattleFrameDecision(
            published = true,
            nextPreWaitMs = tick.nextPreWaitMs,
            state = BattlePublishState(
                snapshot = settled,
                bout = nextBout,
                phaseSec = tick.nextPhaseSec,
                lastBurstPhaseSec = nextBurstPhaseSec,
                stage = nextStage,
                cartridge = nextCartridge
            )
        )
    }

    private fun applyExternalEvent(isTapBoost: Boolean, block: () -> BattleTempoSnapshot): Boolean {
        val previousLive = liveIntensity
        val nextSnapshot = block()
        liveIntensity = nextSnapshot.intensity
        pendingBurst = true
        if (activeMatchup.isArcadeFighter) {
            boutSimulator.notifyCombatImpulse(isTapBoost = isTapBoost)
        } else if (isTapBoost) {
            cartridgeHub.triggerTapBoost(activeMatchup)
        } else {
            cartridgeHub.recordTerminalUpdate(activeMatchup)
        }
        return targetFrameIntervalMs(nextSnapshot.intensity) < targetFrameIntervalMs(previousLive)
    }
}
