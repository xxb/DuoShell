/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

private const val DROPLET_GRAVITY = 1.05f
internal const val DROPLET_RADIUS_NORM = 0.020f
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

internal fun SketchPhysicsSimulator.stepPhysicsSubstep(dt: Float) {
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

private fun SketchPhysicsSimulator.stepSingleDroplet(idx: Int, dt: Float, scaleX: Float, scaleY: Float) {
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

private fun SketchPhysicsSimulator.constrainChamberWalls(idx: Int) {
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

private fun SketchPhysicsSimulator.resolveSegmentCollisions(idx: Int, scaleX: Float, scaleY: Float) {
    val minClearance = DROPLET_RADIUS_NORM + SEGMENT_HALF_THICKNESS_NORM
    for (seg in activeScene.segments) {
        applySegmentContact(idx, seg, scaleX, scaleY, minClearance)
    }
}

private fun SketchPhysicsSimulator.applySegmentContact(
    idx: Int,
    seg: SketchPhysicsSegment,
    scaleX: Float,
    scaleY: Float,
    minClearance: Float
) {
    var bx = dropletX[idx] * scaleX
    var by = dropletY[idx] * scaleY
    val ax = seg.x0 * scaleX
    val ay = seg.y0 * scaleY
    val cx = seg.x1 * scaleX
    val cy = seg.y1 * scaleY
    val sdx = cx - ax
    val sdy = cy - ay
    val lenSq = sdx * sdx + sdy * sdy
    if (lenSq <= 1e-8f) return

    val t = (((bx - ax) * sdx + (by - ay) * sdy) / lenSq).coerceIn(0f, 1f)
    val closestX = ax + sdx * t
    val closestY = ay + sdy * t
    val dx = bx - closestX
    val dy = by - closestY
    val dist = hypot(dx, dy)
    if (dist >= minClearance) return

    val nx: Float
    val ny: Float
    if (dist > 1e-5f) {
        nx = dx / dist
        ny = dy / dist
    } else {
        val segLen = hypot(sdx, sdy)
        val candNx = -sdy / segLen
        val candNy = sdx / segLen
        val sign = if (candNy <= 0f) 1f else -1f
        nx = candNx * sign
        ny = candNy * sign
    }

    bx = closestX + nx * minClearance
    by = closestY + ny * minClearance
    dropletX[idx] = bx / scaleX
    dropletY[idx] = by / scaleY

    val vxVis = dropletVx[idx] * scaleX
    val vyVis = dropletVy[idx] * scaleY
    val vn = vxVis * nx + vyVis * ny
    if (vn < 0f) {
        val tx = -ny
        val ty = nx
        val vt = (vxVis * tx + vyVis * ty) * SEGMENT_TANGENT_FRICTION
        val restitution = if (abs(vn) < 0.08f) SEGMENT_SETTLE_RESTITUTION else SEGMENT_RESTITUTION
        val vnNew = -vn * restitution
        val clamped = clampSpeed(tx * vt + nx * vnNew, ty * vt + ny * vnNew)
        dropletVx[idx] = clamped.first / scaleX
        dropletVy[idx] = clamped.second / scaleY
        if (vn < -0.06f) {
            bounceCount += 1
        }
    }
}

private fun SketchPhysicsSimulator.resolveOrbCollisions(idx: Int, scaleX: Float, scaleY: Float) {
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
            val clamped = clampSpeed(tx * vt + nx * vnNew, ty * vt + ny * vnNew)
            dropletVx[idx] = clamped.first / scaleX
            dropletVy[idx] = clamped.second / scaleY
            orbHitRipples[o] = 1f
            bounceCount += 1
        }
    }
}

private fun clampSpeed(vxVis: Float, vyVis: Float): Pair<Float, Float> {
    val speed = hypot(vxVis, vyVis)
    return if (speed <= MAX_DROPLET_SPEED_VISUAL || speed <= 1e-6f) {
        vxVis to vyVis
    } else {
        val scale = MAX_DROPLET_SPEED_VISUAL / speed
        vxVis * scale to vyVis * scale
    }
}
