/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import kotlin.math.abs
import kotlin.math.min

internal const val MAX_SKETCH_DROPLETS = 18
internal const val DEFAULT_DISCRETE_SUBSTEPS = 8

private const val DEFAULT_PHYSICS_SEED = 0x4C3D2E1F0A9B8C7DL
private const val PHYSICS_SUBSTEP_SEC = 0.012f
private const val DISCRETE_SUBSTEP_SEC = 0.022f
private const val INTERRUPT_UPWARD_IMPULSE = 0.55f

internal data class PhysicsDropletPose(
    val x: Float,
    val y: Float,
    val vx: Float,
    val vy: Float,
    val hueKind: Int,
    val ageSec: Float,
    val radiusNorm: Float = DROPLET_RADIUS_NORM
)

internal data class PhysicsBumperOrbPose(
    val cx: Float,
    val cy: Float,
    val r: Float,
    val colorIdx: Int = 0,
    val hitRipple: Float = 0f
)

internal data class PhysicsSegmentObstacle(
    val x0: Float,
    val y0: Float,
    val x1: Float,
    val y1: Float,
    val colorIdx: Int = 0
)

internal data class SketchPhysicsSnapshot(
    val droplets: List<PhysicsDropletPose> = emptyList(),
    val orbs: List<PhysicsBumperOrbPose> = emptyList(),
    val segments: List<PhysicsSegmentObstacle> = emptyList(),
    val shakeTicks: Int = 0,
    val stepCount: Int = 0,
    val droppedCount: Int = 0,
    val bounceCount: Int = 0
)

internal fun defaultStarterPhysicsScene(): SketchPhysicsScene = SketchPhysicsScene(
    aspect = DEFAULT_SKETCH_ASPECT,
    segments = listOf(
        SketchPhysicsSegment(0.10f, 0.28f, 0.41f, 0.46f, colorIdx = 0),
        SketchPhysicsSegment(0.90f, 0.28f, 0.59f, 0.46f, colorIdx = 0),
        SketchPhysicsSegment(0.18f, 0.70f, 0.44f, 0.79f, colorIdx = 2),
        SketchPhysicsSegment(0.82f, 0.70f, 0.56f, 0.79f, colorIdx = 2)
    ),
    orbs = listOf(
        SketchPhysicsOrb(cx = 0.36f, cy = 0.58f, r = 0.062f, colorIdx = 1),
        SketchPhysicsOrb(cx = 0.64f, cy = 0.58f, r = 0.062f, colorIdx = 3)
    )
)

/**
 * Fixed-capacity 2D physics doodle sandbox simulator driven by whiteboard segments & circle orbs.
 * Supports both continuous 25-60fps stepping and zero-idle-frame E-Ink discrete burst stepping.
 */
internal class SketchPhysicsSimulator(seed: Long = DEFAULT_PHYSICS_SEED) {
    internal val rng = SplitMix64Rng(seed)

    internal val dropletActive = BooleanArray(MAX_SKETCH_DROPLETS)
    internal val dropletX = FloatArray(MAX_SKETCH_DROPLETS)
    internal val dropletY = FloatArray(MAX_SKETCH_DROPLETS)
    internal val dropletVx = FloatArray(MAX_SKETCH_DROPLETS)
    internal val dropletVy = FloatArray(MAX_SKETCH_DROPLETS)
    internal val dropletHue = IntArray(MAX_SKETCH_DROPLETS)
    internal val dropletAgeSec = FloatArray(MAX_SKETCH_DROPLETS)
    internal val dropletStagnantSec = FloatArray(MAX_SKETCH_DROPLETS)

    internal var activeScene: SketchPhysicsScene = defaultStarterPhysicsScene()
    private var lastLoadedRawJson: String? = null
    internal var orbHitRipples: FloatArray = FloatArray(activeScene.orbs.size)

    internal var recycleCursor: Int = 0
    internal var shakeTicks: Int = 0
    private var stepCount: Int = 0
    internal var droppedCount: Int = 0
    internal var bounceCount: Int = 0
    internal var autoDropAccumulatorSec: Float = 0f

    fun loadSceneJson(rawJson: String) {
        if (rawJson == lastLoadedRawJson) return
        lastLoadedRawJson = rawJson
        val decoded = decodeSketchPhysicsScene(rawJson) ?: defaultStarterPhysicsScene()
        loadScene(decoded)
    }

    fun loadScene(scene: SketchPhysicsScene) {
        val normalized = if (scene.segments.isEmpty() && scene.orbs.isEmpty()) {
            defaultStarterPhysicsScene()
        } else {
            scene
        }
        activeScene = normalized
        orbHitRipples = FloatArray(normalized.orbs.size)
        clearDroplets()
    }

    fun currentSnapshot(): SketchPhysicsSnapshot {
        val activeDroplets = ArrayList<PhysicsDropletPose>(MAX_SKETCH_DROPLETS)
        for (i in 0 until MAX_SKETCH_DROPLETS) {
            if (dropletActive[i]) {
                activeDroplets.add(
                    PhysicsDropletPose(
                        x = dropletX[i],
                        y = dropletY[i],
                        vx = dropletVx[i],
                        vy = dropletVy[i],
                        hueKind = dropletHue[i],
                        ageSec = dropletAgeSec[i]
                    )
                )
            }
        }
        val orbs = activeScene.orbs.mapIndexed { idx, orb ->
            PhysicsBumperOrbPose(
                cx = orb.cx,
                cy = orb.cy,
                r = orb.r,
                colorIdx = orb.colorIdx,
                hitRipple = orbHitRipples.getOrElse(idx) { 0f }
            )
        }
        val segments = activeScene.segments.map { seg ->
            PhysicsSegmentObstacle(
                x0 = seg.x0,
                y0 = seg.y0,
                x1 = seg.x1,
                y1 = seg.y1,
                colorIdx = seg.colorIdx
            )
        }
        return SketchPhysicsSnapshot(
            droplets = activeDroplets,
            orbs = orbs,
            segments = segments,
            shakeTicks = shakeTicks,
            stepCount = stepCount,
            droppedCount = droppedCount,
            bounceCount = bounceCount
        )
    }

    fun recordKeyImpulse(impulse: TheaterKeyImpulse) {
        when (impulse.kind) {
            TheaterKeyImpulseKind.HEAVY_ENTER -> {
                repeat(4) { idx ->
                    val x = (0.22f + idx * 0.18f + rng.nextRange(-0.03f, 0.03f)).coerceIn(0.14f, 0.86f)
                    spawnDroplet(xNorm = x, hueKind = 1)
                }
            }
            TheaterKeyImpulseKind.INTERRUPT_PARRY -> applyUpwardShake()
            TheaterKeyImpulseKind.TAP_STRIKE,
            TheaterKeyImpulseKind.LAYER_SHIFT -> {
                val x = if (impulse.side == TheaterDeckSide.LEFT) {
                    rng.nextRange(0.14f, 0.44f)
                } else {
                    rng.nextRange(0.56f, 0.86f)
                }
                spawnDroplet(xNorm = x, hueKind = 0)
            }
        }
    }

    fun recordTerminalUpdate() {
        spawnDroplet(xNorm = rng.nextRange(0.20f, 0.80f), hueKind = 0)
        applyGentleBounceEnergy()
    }

    fun triggerTapBoost() {
        spawnDroplet(xNorm = 0.34f, hueKind = 2)
        spawnDroplet(xNorm = 0.66f, hueKind = 2)
        for (i in 0 until MAX_SKETCH_DROPLETS) {
            if (dropletActive[i]) {
                dropletVy[i] -= 0.28f
                dropletStagnantSec[i] = 0f
            }
        }
        shakeTicks += 1
    }

    fun recordTerminalTone(tone: TerminalToneHint) {
        when (tone) {
            TerminalToneHint.ERROR_SURGE -> {
                spawnDroplet(xNorm = rng.nextRange(0.24f, 0.76f), hueKind = 3)
                applyGentleBounceEnergy()
            }
            TerminalToneHint.SUCCESS_SURGE -> {
                spawnDroplet(xNorm = rng.nextRange(0.24f, 0.76f), hueKind = 2)
            }
            TerminalToneHint.NEUTRAL -> Unit
        }
    }

    fun step(deltaSec: Float, snapshot: BattleTempoSnapshot): SketchPhysicsSnapshot {
        if (!deltaSec.isFinite() || deltaSec <= 0f) return currentSnapshot()
        var remaining = deltaSec.coerceIn(0f, 0.25f)
        maybeAutoSpawn(remaining, snapshot.intensity)
        while (remaining > 0.0005f) {
            val subDt = min(remaining, PHYSICS_SUBSTEP_SEC)
            stepPhysicsSubstep(subDt)
            remaining -= subDt
        }
        stepCount += 1
        return currentSnapshot()
    }

    fun runDiscreteImpulseStep(
        substeps: Int = DEFAULT_DISCRETE_SUBSTEPS,
        substepDt: Float = DISCRETE_SUBSTEP_SEC
    ): SketchPhysicsSnapshot {
        val count = substeps.coerceIn(1, 24)
        val safeDt = substepDt.coerceIn(0.004f, 0.04f)
        repeat(count) {
            stepPhysicsSubstep(safeDt)
        }
        stepCount += 1
        return currentSnapshot()
    }

    private fun clearDroplets() {
        for (i in 0 until MAX_SKETCH_DROPLETS) {
            dropletActive[i] = false
        }
        recycleCursor = 0
        autoDropAccumulatorSec = 0f
    }
}

private fun SketchPhysicsSimulator.applyUpwardShake() {
    shakeTicks += 1
    for (i in 0 until MAX_SKETCH_DROPLETS) {
        if (!dropletActive[i]) continue
        dropletVy[i] -= INTERRUPT_UPWARD_IMPULSE
        dropletVx[i] += rng.nextRange(-0.18f, 0.18f)
        dropletStagnantSec[i] = 0f
    }
}

private fun SketchPhysicsSimulator.applyGentleBounceEnergy() {
    for (i in 0 until MAX_SKETCH_DROPLETS) {
        if (!dropletActive[i]) continue
        if (abs(dropletVx[i]) + abs(dropletVy[i]) < 0.25f) {
            dropletVy[i] -= 0.14f
            dropletVx[i] += rng.nextRange(-0.08f, 0.08f)
        }
    }
}

private fun SketchPhysicsSimulator.maybeAutoSpawn(dt: Float, intensity: BattleIntensity) {
    autoDropAccumulatorSec += dt
    val interval = when (intensity) {
        BattleIntensity.STANDOFF -> 1.35f
        BattleIntensity.SKIRMISH -> 0.55f
        BattleIntensity.CLIMAX -> 0.26f
        BattleIntensity.FINISHER -> 0.85f
    }
    if (autoDropAccumulatorSec >= interval) {
        autoDropAccumulatorSec -= interval
        val activeCount = dropletActive.count { it }
        if (intensity != BattleIntensity.STANDOFF || activeCount < 5) {
            val hue = if (intensity == BattleIntensity.CLIMAX) 1 else 0
            spawnDroplet(xNorm = rng.nextRange(0.20f, 0.80f), hueKind = hue)
        }
    }
}

private fun SketchPhysicsSimulator.spawnDroplet(xNorm: Float, hueKind: Int) {
    var slot = -1
    for (i in 0 until MAX_SKETCH_DROPLETS) {
        if (!dropletActive[i]) {
            slot = i
            break
        }
    }
    if (slot < 0) {
        slot = recycleCursor
        recycleCursor = (recycleCursor + 1) % MAX_SKETCH_DROPLETS
    }
    dropletActive[slot] = true
    dropletX[slot] = xNorm.coerceIn(0.08f, 0.92f)
    dropletY[slot] = 0.08f
    dropletVx[slot] = rng.nextRange(-0.07f, 0.07f)
    dropletVy[slot] = rng.nextRange(0.02f, 0.09f)
    dropletHue[slot] = hueKind
    dropletAgeSec[slot] = 0f
    dropletStagnantSec[slot] = 0f
    droppedCount += 1
}
