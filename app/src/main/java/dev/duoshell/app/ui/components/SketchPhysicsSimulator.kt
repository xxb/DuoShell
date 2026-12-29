/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

internal const val MAX_SKETCH_DROPLETS = 18
internal const val DEFAULT_DISCRETE_SUBSTEPS = 8

private const val DEFAULT_PHYSICS_SEED = 0x4C3D2E1F0A9B8C7DL
private const val PHYSICS_SUBSTEP_SEC = 0.012f
private const val DISCRETE_SUBSTEP_SEC = 0.022f
private const val DROPLET_GRAVITY = 1.05f
private const val DROPLET_RADIUS_NORM = 0.020f
private const val SEGMENT_HALF_THICKNESS_NORM = 0.008f
private const val SEGMENT_RESTITUTION = 0.66f
private const val SEGMENT_SETTLE_RESTITUTION = 0.25f
private const val SEGMENT_TANGENT_FRICTION = 0.96f
private const val ORB_BUMPER_RESTITUTION = 1.05f
private const val ORB_MIN_KICK_SPEED = 0.42f
private const val MAX_DROPLET_SPEED_VISUAL = 1.65f
private const val STAGNATION_SPEED_THRESHOLD = 0.06f
private const val STAGNATION_EVAPORATE_SEC = 6.0f
private const val MAX_DROPLET_AGE_SEC = 18.0f
private const val ORB_RIPPLE_DECAY_RATE = 2.6f
private const val CHAMBER_LEFT_X = 0.02f
private const val CHAMBER_RIGHT_X = 0.98f
private const val CHAMBER_TOP_Y = 0.02f
private const val CHAMBER_EXIT_Y = 1.04f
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
    private val rng = SplitMix64Rng(seed)

    private val dropletActive = BooleanArray(MAX_SKETCH_DROPLETS)
    private val dropletX = FloatArray(MAX_SKETCH_DROPLETS)
    private val dropletY = FloatArray(MAX_SKETCH_DROPLETS)
    private val dropletVx = FloatArray(MAX_SKETCH_DROPLETS)
    private val dropletVy = FloatArray(MAX_SKETCH_DROPLETS)
    private val dropletHue = IntArray(MAX_SKETCH_DROPLETS)
    private val dropletAgeSec = FloatArray(MAX_SKETCH_DROPLETS)
    private val dropletStagnantSec = FloatArray(MAX_SKETCH_DROPLETS)

    private var activeScene: SketchPhysicsScene = defaultStarterPhysicsScene()
    private var lastLoadedRawJson: String? = null
    private var orbHitRipples: FloatArray = FloatArray(activeScene.orbs.size)

    private var recycleCursor: Int = 0
    private var shakeTicks: Int = 0
    private var stepCount: Int = 0
    private var droppedCount: Int = 0
    private var bounceCount: Int = 0
    private var autoDropAccumulatorSec: Float = 0f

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

    private fun applyUpwardShake() {
        shakeTicks += 1
        for (i in 0 until MAX_SKETCH_DROPLETS) {
            if (!dropletActive[i]) continue
            dropletVy[i] -= INTERRUPT_UPWARD_IMPULSE
            dropletVx[i] += rng.nextRange(-0.18f, 0.18f)
            dropletStagnantSec[i] = 0f
        }
    }

    private fun applyGentleBounceEnergy() {
        for (i in 0 until MAX_SKETCH_DROPLETS) {
            if (!dropletActive[i]) continue
            if (abs(dropletVx[i]) + abs(dropletVy[i]) < 0.25f) {
                dropletVy[i] -= 0.14f
                dropletVx[i] += rng.nextRange(-0.08f, 0.08f)
            }
        }
    }

    private fun maybeAutoSpawn(dt: Float, intensity: BattleIntensity) {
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

    private fun stepPhysicsSubstep(dt: Float) {
        for (o in orbHitRipples.indices) {
            if (orbHitRipples[o] > 0f) {
                orbHitRipples[o] = (orbHitRipples[o] - dt * ORB_RIPPLE_DECAY_RATE).coerceAtLeast(0f)
            }
        }

        val aspect = activeScene.aspect.coerceIn(0.25f, 4.0f)
        val scaleX = if (aspect >= 1f) aspect else 1f
        val scaleY = if (aspect >= 1f) 1f else 1f / aspect

        for (i in 0 until MAX_SKETCH_DROPLETS) {
            if (!dropletActive[i]) continue
            stepSingleDroplet(i, dt, scaleX, scaleY)
        }
    }

    private fun stepSingleDroplet(idx: Int, dt: Float, scaleX: Float, scaleY: Float) {
        dropletVy[idx] += DROPLET_GRAVITY * dt
        dropletX[idx] += dropletVx[idx] * dt
        dropletY[idx] += dropletVy[idx] * dt
        dropletAgeSec[idx] += dt

        constrainChamberWalls(idx)
        resolveSegmentCollisions(idx, scaleX, scaleY)
        resolveOrbCollisions(idx, scaleX, scaleY)

        if (dropletY[idx] > CHAMBER_EXIT_Y) {
            dropletActive[idx] = false
            return
        }

        val speedVis = hypot(dropletVx[idx] * scaleX, dropletVy[idx] * scaleY)
        if (speedVis < STAGNATION_SPEED_THRESHOLD) {
            dropletStagnantSec[idx] += dt
        } else {
            dropletStagnantSec[idx] = (dropletStagnantSec[idx] - dt * 2f).coerceAtLeast(0f)
        }
        if (dropletStagnantSec[idx] >= STAGNATION_EVAPORATE_SEC || dropletAgeSec[idx] >= MAX_DROPLET_AGE_SEC) {
            dropletActive[idx] = false
        }
    }

    private fun constrainChamberWalls(idx: Int) {
        if (dropletX[idx] < CHAMBER_LEFT_X) {
            dropletX[idx] = CHAMBER_LEFT_X
            dropletVx[idx] = abs(dropletVx[idx]) * 0.72f
        } else if (dropletX[idx] > CHAMBER_RIGHT_X) {
            dropletX[idx] = CHAMBER_RIGHT_X
            dropletVx[idx] = -abs(dropletVx[idx]) * 0.72f
        }
        if (dropletY[idx] < CHAMBER_TOP_Y) {
            dropletY[idx] = CHAMBER_TOP_Y
            dropletVy[idx] = abs(dropletVy[idx]) * 0.55f
        }
    }

    private fun resolveSegmentCollisions(idx: Int, scaleX: Float, scaleY: Float) {
        val minClearance = DROPLET_RADIUS_NORM + SEGMENT_HALF_THICKNESS_NORM
        for (seg in activeScene.segments) {
            var bx = dropletX[idx] * scaleX
            var by = dropletY[idx] * scaleY
            val ax = seg.x0 * scaleX
            val ay = seg.y0 * scaleY
            val cx = seg.x1 * scaleX
            val cy = seg.y1 * scaleY
            val sdx = cx - ax
            val sdy = cy - ay
            val lenSq = sdx * sdx + sdy * sdy
            if (lenSq <= 1e-8f) continue

            val t = (((bx - ax) * sdx + (by - ay) * sdy) / lenSq).coerceIn(0f, 1f)
            val closestX = ax + sdx * t
            val closestY = ay + sdy * t
            val dx = bx - closestX
            val dy = by - closestY
            val dist = hypot(dx, dy)
            if (dist >= minClearance) continue

            val nx: Float
            val ny: Float
            if (dist > 1e-5f) {
                nx = dx / dist
                ny = dy / dist
            } else {
                val segLen = hypot(sdx, sdy)
                val candNx = -sdy / segLen
                val candNy = sdx / segLen
                if (candNy <= 0f) {
                    nx = candNx
                    ny = candNy
                } else {
                    nx = -candNx
                    ny = -candNy
                }
            }

            bx = closestX + nx * minClearance
            by = closestY + ny * minClearance
            dropletX[idx] = bx / scaleX
            dropletY[idx] = by / scaleY

            var vxVis = dropletVx[idx] * scaleX
            var vyVis = dropletVy[idx] * scaleY
            val vn = vxVis * nx + vyVis * ny
            if (vn < 0f) {
                val tx = -ny
                val ty = nx
                val vt = (vxVis * tx + vyVis * ty) * SEGMENT_TANGENT_FRICTION
                val restitution = if (abs(vn) < 0.08f) SEGMENT_SETTLE_RESTITUTION else SEGMENT_RESTITUTION
                val vnNew = -vn * restitution
                vxVis = tx * vt + nx * vnNew
                vyVis = ty * vt + ny * vnNew
                val clamped = clampSpeed(vxVis, vyVis)
                dropletVx[idx] = clamped.first / scaleX
                dropletVy[idx] = clamped.second / scaleY
                if (vn < -0.06f) {
                    bounceCount += 1
                }
            }
        }
    }

    private fun resolveOrbCollisions(idx: Int, scaleX: Float, scaleY: Float) {
        val orbs = activeScene.orbs
        for (o in orbs.indices) {
            val orb = orbs[o]
            val ocx = orb.cx * scaleX
            val ocy = orb.cy * scaleY
            val minDist = DROPLET_RADIUS_NORM + orb.r
            val dx = dropletX[idx] * scaleX - ocx
            val dy = dropletY[idx] * scaleY - ocy
            val dist = hypot(dx, dy)
            if (dist >= minDist) continue

            val nx = if (dist > 1e-5f) dx / dist else 0f
            val ny = if (dist > 1e-5f) dy / dist else -1f
            dropletX[idx] = (ocx + nx * minDist) / scaleX
            dropletY[idx] = (ocy + ny * minDist) / scaleY

            val vxVis = dropletVx[idx] * scaleX
            val vyVis = dropletVy[idx] * scaleY
            val vn = vxVis * nx + vyVis * ny
            if (vn < 0f) {
                val tx = -ny
                val ty = nx
                val vt = vxVis * tx + vyVis * ty
                val vnNew = max(ORB_MIN_KICK_SPEED, -vn * ORB_BUMPER_RESTITUTION)
                val nextVx = tx * vt + nx * vnNew
                val nextVy = ty * vt + ny * vnNew
                val clamped = clampSpeed(nextVx, nextVy)
                dropletVx[idx] = clamped.first / scaleX
                dropletVy[idx] = clamped.second / scaleY
                orbHitRipples[o] = 1f
                bounceCount += 1
            }
        }
    }

    private fun clampSpeed(vxVis: Float, vyVis: Float): Pair<Float, Float> {
        val speed = hypot(vxVis, vyVis)
        if (speed <= MAX_DROPLET_SPEED_VISUAL || speed <= 1e-6f) {
            return vxVis to vyVis
        }
        val scale = MAX_DROPLET_SPEED_VISUAL / speed
        return vxVis * scale to vyVis * scale
    }

    private fun spawnDroplet(xNorm: Float, hueKind: Int) {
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
}
