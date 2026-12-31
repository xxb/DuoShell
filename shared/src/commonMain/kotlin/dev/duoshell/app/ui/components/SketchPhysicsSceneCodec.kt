/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal const val DEFAULT_SKETCH_ASPECT = 1.6f
internal const val MAX_PHYSICS_SCENE_STROKES = 64
internal const val MAX_PHYSICS_SCENE_SEGMENTS = 48
internal const val MAX_PHYSICS_SCENE_ORBS = 24
internal const val MAX_PHYSICS_SCENE_JSON_BYTES = 8192

data class SketchPhysicsPoint(
    val x: Float,
    val y: Float
)

data class SketchPhysicsStrokeInput(
    val points: List<SketchPhysicsPoint>,
    val colorIdx: Int = 0,
    val isCircle: Boolean = false,
    val isArrow: Boolean = false,
    val isEraser: Boolean = false
)

@Serializable
data class SketchPhysicsSegment(
    val x0: Float,
    val y0: Float,
    val x1: Float,
    val y1: Float,
    val colorIdx: Int = 0
)

@Serializable
data class SketchPhysicsOrb(
    val cx: Float,
    val cy: Float,
    val r: Float,
    val colorIdx: Int = 0
)

@Serializable
data class SketchPhysicsScene(
    val aspect: Float = DEFAULT_SKETCH_ASPECT,
    val segments: List<SketchPhysicsSegment> = emptyList(),
    val orbs: List<SketchPhysicsOrb> = emptyList()
)

val SketchSceneJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = false
    coerceInputValues = true
}

@JvmName("buildSketchPhysicsSceneFromInputs")
fun buildSketchPhysicsScene(
    strokes: List<SketchPhysicsStrokeInput>,
    aspect: Float = DEFAULT_SKETCH_ASPECT
): SketchPhysicsScene = PhysicsScenePacker.build(strokes, aspect)

fun encodeSketchPhysicsScene(scene: SketchPhysicsScene): String = PhysicsScenePacker.encodeBounded(scene)

fun decodeSketchPhysicsScene(rawJson: String): SketchPhysicsScene? {
    val parsed = if (rawJson.isBlank()) {
        null
    } else {
        runCatching { SketchSceneJson.decodeFromString<SketchPhysicsScene>(rawJson) }.getOrNull()
    }
    return parsed?.let { scene ->
        val safeAspect = sanitizeSketchSceneAspect(scene.aspect)
        val cleanSegments = scene.segments
            .asSequence()
            .filter {
                it.x0.isFinite() && it.y0.isFinite() && it.x1.isFinite() && it.y1.isFinite() &&
                    hypot(it.x1 - it.x0, it.y1 - it.y0) > 1e-4f
            }
            .take(MAX_PHYSICS_SCENE_SEGMENTS)
            .map {
                SketchPhysicsSegment(
                    x0 = it.x0.coerceIn(-0.2f, 1.2f),
                    y0 = it.y0.coerceIn(-0.2f, 1.2f),
                    x1 = it.x1.coerceIn(-0.2f, 1.2f),
                    y1 = it.y1.coerceIn(-0.2f, 1.2f),
                    colorIdx = it.colorIdx.coerceIn(0, 3)
                )
            }
            .toList()
        val cleanOrbs = scene.orbs
            .asSequence()
            .filter { it.cx.isFinite() && it.cy.isFinite() && it.r.isFinite() && it.r > 0.005f }
            .take(MAX_PHYSICS_SCENE_ORBS)
            .map {
                SketchPhysicsOrb(
                    cx = it.cx.coerceIn(0.02f, 0.98f),
                    cy = it.cy.coerceIn(0.02f, 0.98f),
                    r = it.r.coerceIn(0.02f, 0.25f),
                    colorIdx = it.colorIdx.coerceIn(0, 3)
                )
            }
            .toList()
        if (cleanSegments.isEmpty() && cleanOrbs.isEmpty()) {
            null
        } else {
            SketchPhysicsScene(aspect = safeAspect, segments = cleanSegments, orbs = cleanOrbs)
        }
    }
}

internal fun sanitizeSketchSceneAspect(rawAspect: Float): Float = if (rawAspect.isFinite() && rawAspect > 0.05f) {
    rawAspect.coerceIn(0.25f, 4.0f)
} else {
    DEFAULT_SKETCH_ASPECT
}

private fun isFinitePhysicsPoint(pt: SketchPhysicsPoint): Boolean = pt.x.isFinite() && pt.y.isFinite()

internal object PhysicsScenePacker {
    fun build(strokes: List<SketchPhysicsStrokeInput>, aspect: Float): SketchPhysicsScene {
        val safeAspect = sanitizeSketchSceneAspect(aspect)
        val validStrokes = strokes
            .asSequence()
            .filter { !it.isEraser && it.points.any(::isFinitePhysicsPoint) }
            .take(MAX_PHYSICS_SCENE_STROKES)
            .toList()
        if (validStrokes.isEmpty()) return SketchPhysicsScene(aspect = safeAspect)

        val orbs = ArrayList<SketchPhysicsOrb>()
        val segmentStrokes = ArrayList<Pair<Int, List<SketchPhysicsPoint>>>()
        val minDimNorm = min(safeAspect, 1f)

        for (stroke in validStrokes) {
            val clean = stroke.points.filter(::isFinitePhysicsPoint)
            if (clean.isEmpty()) continue
            val colorIdx = stroke.colorIdx.coerceIn(0, 3)
            if (stroke.isCircle && clean.size >= 3) {
                val orb = extractOrb(clean, safeAspect, minDimNorm, colorIdx)
                if (orb != null && orbs.size < MAX_PHYSICS_SCENE_ORBS) {
                    orbs.add(orb)
                }
            } else {
                val effective = if (stroke.isArrow && clean.size >= 2) {
                    listOf(clean.first(), clean.last())
                } else {
                    clean
                }
                if (effective.size >= 2) {
                    segmentStrokes.add(colorIdx to effective)
                }
            }
        }

        val segments = compressToSegmentBudget(segmentStrokes, MAX_PHYSICS_SCENE_SEGMENTS)
        return SketchPhysicsScene(
            aspect = quantize(safeAspect),
            segments = segments,
            orbs = orbs
        )
    }

    fun encodeBounded(scene: SketchPhysicsScene): String {
        var current = scene.copy(
            segments = scene.segments.take(MAX_PHYSICS_SCENE_SEGMENTS),
            orbs = scene.orbs.take(MAX_PHYSICS_SCENE_ORBS)
        )
        var encoded = SketchSceneJson.encodeToString(current)
        while (encoded.encodeToByteArray().size > MAX_PHYSICS_SCENE_JSON_BYTES &&
            (current.segments.isNotEmpty() || current.orbs.isNotEmpty())
        ) {
            current = if (current.segments.size > 1) {
                current.copy(segments = current.segments.dropLast(current.segments.size / 4 + 1))
            } else if (current.orbs.size > 1) {
                current.copy(orbs = current.orbs.dropLast(1))
            } else {
                break
            }
            encoded = SketchSceneJson.encodeToString(current)
        }
        return encoded
    }

    private fun extractOrb(
        clean: List<SketchPhysicsPoint>,
        safeAspect: Float,
        minDimNorm: Float,
        colorIdx: Int
    ): SketchPhysicsOrb? {
        val minX = clean.minOf { it.x }
        val maxX = clean.maxOf { it.x }
        val minY = clean.minOf { it.y }
        val maxY = clean.maxOf { it.y }
        val cx = ((minX + maxX) * 0.5f).coerceIn(0.03f, 0.97f)
        val cy = ((minY + maxY) * 0.5f).coerceIn(0.03f, 0.97f)
        val rxVisual = (maxX - minX) * 0.5f * safeAspect
        val ryVisual = (maxY - minY) * 0.5f
        val r = (((rxVisual + ryVisual) * 0.5f) / minDimNorm).coerceIn(0.025f, 0.24f)
        if (!r.isFinite() || r <= 0.01f) return null
        return SketchPhysicsOrb(
            cx = quantize(cx),
            cy = quantize(cy),
            r = quantize(r),
            colorIdx = colorIdx
        )
    }

    private fun compressToSegmentBudget(
        rawStrokes: List<Pair<Int, List<SketchPhysicsPoint>>>,
        maxSegments: Int
    ): List<SketchPhysicsSegment> {
        if (rawStrokes.isEmpty()) return emptyList()
        var tolerance = 0.010f
        var simplified = simplifyAll(rawStrokes, tolerance)
        var totalSegs = simplified.sumOf { (it.second.size - 1).coerceAtLeast(0) }
        while (totalSegs > maxSegments && tolerance < 0.16f) {
            tolerance *= 1.45f
            simplified = simplifyAll(rawStrokes, tolerance)
            totalSegs = simplified.sumOf { (it.second.size - 1).coerceAtLeast(0) }
        }
        val out = ArrayList<SketchPhysicsSegment>(min(totalSegs, maxSegments))
        var strokeIdx = 0
        while (strokeIdx < simplified.size && out.size < maxSegments) {
            val (colorIdx, pts) = simplified[strokeIdx]
            var i = 0
            while (i < pts.lastIndex && out.size < maxSegments) {
                val a = pts[i]
                val b = pts[i + 1]
                if (hypot(b.x - a.x, b.y - a.y) >= 0.005f) {
                    out.add(
                        SketchPhysicsSegment(
                            x0 = quantize(a.x.coerceIn(-0.15f, 1.15f)),
                            y0 = quantize(a.y.coerceIn(-0.15f, 1.15f)),
                            x1 = quantize(b.x.coerceIn(-0.15f, 1.15f)),
                            y1 = quantize(b.y.coerceIn(-0.15f, 1.15f)),
                            colorIdx = colorIdx
                        )
                    )
                }
                i++
            }
            strokeIdx++
        }
        return out
    }

    private fun simplifyAll(
        rawStrokes: List<Pair<Int, List<SketchPhysicsPoint>>>,
        tolerance: Float
    ): List<Pair<Int, List<SketchPhysicsPoint>>> = rawStrokes.map { (colorIdx, pts) ->
        colorIdx to simplifyOpenPolyline(pts, tolerance)
    }

    private fun quantize(value: Float): Float = (value * 1000f).roundToInt() / 1000f
}

private fun simplifyOpenPolyline(points: List<SketchPhysicsPoint>, epsilon: Float): List<SketchPhysicsPoint> {
    if (points.size <= 2) return points
    val keep = BooleanArray(points.size)
    keep[0] = true
    keep[points.lastIndex] = true
    val stack = ArrayDeque<Pair<Int, Int>>()
    stack.addLast(0 to points.lastIndex)
    while (stack.isNotEmpty()) {
        val (start, end) = stack.removeLast()
        if (end - start <= 1) continue
        val a = points[start]
        val b = points[end]
        var maxDist = -1f
        var bestIdx = -1
        for (i in start + 1 until end) {
            val d = pointToPhysicsSegmentDist(points[i], a, b)
            if (d > maxDist) {
                maxDist = d
                bestIdx = i
            }
        }
        if (bestIdx > start && maxDist > epsilon) {
            keep[bestIdx] = true
            stack.addLast(start to bestIdx)
            stack.addLast(bestIdx to end)
        }
    }
    return points.indices.filter { keep[it] }.map { points[it] }
}

private fun pointToPhysicsSegmentDist(p: SketchPhysicsPoint, a: SketchPhysicsPoint, b: SketchPhysicsPoint): Float {
    val dx = b.x - a.x
    val dy = b.y - a.y
    val lenSq = dx * dx + dy * dy
    if (lenSq <= 1e-10f) return hypot(p.x - a.x, p.y - a.y)
    val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / lenSq).coerceIn(0f, 1f)
    return hypot(p.x - (a.x + dx * t), p.y - (a.y + dy * t))
}
