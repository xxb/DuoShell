/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import dev.duoime.core.sketch.SketchColorId
import dev.duoime.core.sketch.SketchMode
import dev.duoime.core.sketch.SketchPoint as DuoSketchPoint
import dev.duoime.core.sketch.SketchShapeKind
import dev.duoime.core.sketch.SketchStroke as DuoSketchStroke
import dev.duoime.core.sketch.SketchTool
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SketchPhysicsSceneCodecTest {

    @Test
    fun `DuoIME SketchStroke bridge matches decoupled SketchPhysicsStrokeInput scene and JSON bit-for-bit`() {
        val aspect = 1.75f
        val rampPoints = listOf(
            DuoSketchPoint(0.10f, 0.30f),
            DuoSketchPoint(0.30f, 0.38f),
            DuoSketchPoint(0.55f, 0.45f)
        )
        val arrowPoints = listOf(
            DuoSketchPoint(0.85f, 0.25f),
            DuoSketchPoint(0.75f, 0.35f),
            DuoSketchPoint(0.62f, 0.48f)
        )
        val circlePoints = (0 until 48).map { i ->
            val theta = 2.0 * PI * i / 48.0
            DuoSketchPoint(
                x = 0.50f + 0.08f * cos(theta).toFloat(),
                y = 0.62f + 0.12f * sin(theta).toFloat()
            )
        }

        val duoStrokes = listOf(
            DuoSketchStroke(
                id = 1L,
                tool = SketchTool.PEN,
                colorId = SketchColorId.ACCENT_CYAN,
                points = rampPoints,
                originMode = SketchMode.WHITEBOARD
            ),
            DuoSketchStroke(
                id = 2L,
                tool = SketchTool.ARROW,
                colorId = SketchColorId.ACCENT_AMBER,
                points = arrowPoints,
                originMode = SketchMode.WHITEBOARD
            ),
            DuoSketchStroke(
                id = 3L,
                tool = SketchTool.PEN,
                colorId = SketchColorId.ACCENT_RED,
                points = circlePoints,
                shapeKind = SketchShapeKind.CIRCLE,
                originMode = SketchMode.WHITEBOARD
            )
        )
        val decoupledInputs = listOf(
            SketchPhysicsStrokeInput(
                points = rampPoints.map { SketchPhysicsPoint(it.x, it.y) },
                colorIdx = 0
            ),
            SketchPhysicsStrokeInput(
                points = arrowPoints.map { SketchPhysicsPoint(it.x, it.y) },
                colorIdx = 2,
                isArrow = true
            ),
            SketchPhysicsStrokeInput(
                points = circlePoints.map { SketchPhysicsPoint(it.x, it.y) },
                colorIdx = 1,
                isCircle = true
            )
        )

        val bridgedScene = buildSketchPhysicsScene(
            strokes = mapDuoStrokesToPhysicsInputs(duoStrokes),
            aspect = aspect
        )
        val decoupledScene = buildSketchPhysicsScene(strokes = decoupledInputs, aspect = aspect)

        assertEquals(decoupledScene, bridgedScene)
        assertEquals(encodeSketchPhysicsScene(decoupledScene), encodeSketchPhysicsScene(bridgedScene))
        assertEquals(1, bridgedScene.orbs.size)
        // Arrow collapses intermediate point to single endpoint segment; ramp has >=1 segment
        assertTrue(bridgedScene.segments.size >= 2)
    }

    @Test
    fun `decodes legacy Theater physics cartridge JSON with omitted defaults and unknown fields`() {
        val legacyCartridgeJson = """
            {
              "segments": [
                {"x0": 0.1, "y0": 0.28, "x1": 0.41, "y1": 0.46},
                {"x0": 0.9, "y0": 0.28, "x1": 0.59, "y1": 0.46, "colorIdx": 2, "legacyTag": "ramp"}
              ],
              "orbs": [
                {"cx": 0.36, "cy": 0.58, "r": 0.062, "colorIdx": 1}
              ],
              "unknownFutureField": 42
            }
        """.trimIndent()

        val decoded = decodeSketchPhysicsScene(legacyCartridgeJson)
        assertNotNull(decoded)
        decoded!!
        assertEquals(DEFAULT_SKETCH_ASPECT, decoded.aspect, 1e-5f)
        assertEquals(2, decoded.segments.size)
        assertEquals(0, decoded.segments[0].colorIdx)
        assertEquals(2, decoded.segments[1].colorIdx)
        assertEquals(1, decoded.orbs.size)
        assertEquals(0.36f, decoded.orbs[0].cx, 1e-5f)
        assertEquals(0.062f, decoded.orbs[0].r, 1e-5f)
        assertEquals(1, decoded.orbs[0].colorIdx)

        // Round-trip re-encode and load into SketchPhysicsSimulator cleanly
        val reencoded = encodeSketchPhysicsScene(decoded)
        val roundTripped = decodeSketchPhysicsScene(reencoded)
        assertEquals(decoded, roundTripped)

        val sim = SketchPhysicsSimulator(seed = 77L)
        sim.loadSceneJson(reencoded)
        val snap = sim.currentSnapshot()
        assertEquals(2, snap.segments.size)
        assertEquals(1, snap.orbs.size)
    }

    @Test
    fun `filters eraser strokes, non-finite points, and clamps out-of-range values safely`() {
        val inputs = listOf(
            SketchPhysicsStrokeInput(
                points = listOf(SketchPhysicsPoint(0.10f, 0.20f), SketchPhysicsPoint(0.90f, 0.20f)),
                colorIdx = 0,
                isEraser = true
            ),
            SketchPhysicsStrokeInput(
                points = listOf(
                    SketchPhysicsPoint(Float.NaN, 0.5f),
                    SketchPhysicsPoint(0.20f, 0.40f),
                    SketchPhysicsPoint(Float.POSITIVE_INFINITY, 0.5f),
                    SketchPhysicsPoint(0.80f, 0.45f)
                ),
                colorIdx = 99
            )
        )

        val scene = buildSketchPhysicsScene(strokes = inputs, aspect = Float.NaN)
        assertEquals(DEFAULT_SKETCH_ASPECT, scene.aspect, 1e-5f)
        assertEquals(1, scene.segments.size)
        assertEquals(3, scene.segments.single().colorIdx)
        assertEquals(0.20f, scene.segments.single().x0, 1e-3f)
        assertEquals(0.80f, scene.segments.single().x1, 1e-3f)
        assertTrue(scene.orbs.isEmpty())
    }

    @Test
    fun `decodeSketchPhysicsScene sanitizes malformed coordinates, degenerate geometry, and empty payloads`() {
        assertNull(decodeSketchPhysicsScene(""))
        assertNull(decodeSketchPhysicsScene("   "))
        assertNull(decodeSketchPhysicsScene("{corrupt"))
        assertNull(decodeSketchPhysicsScene("""{"aspect":1.6,"segments":[],"orbs":[]}"""))

        val dirtyJson = """
            {
              "aspect": -5.0,
              "segments": [
                {"x0": 0.5, "y0": 0.5, "x1": 0.5, "y1": 0.5, "colorIdx": 0},
                {"x0": -1.5, "y0": 2.5, "x1": 0.5, "y1": 0.5, "colorIdx": -7}
              ],
              "orbs": [
                {"cx": 0.5, "cy": 0.5, "r": 0.001, "colorIdx": 1},
                {"cx": -0.5, "cy": 1.5, "r": 0.9, "colorIdx": 8}
              ]
            }
        """.trimIndent()

        val decoded = decodeSketchPhysicsScene(dirtyJson)
        assertNotNull(decoded)
        decoded!!
        assertEquals(DEFAULT_SKETCH_ASPECT, decoded.aspect, 1e-5f)
        assertEquals(1, decoded.segments.size)
        assertEquals(-0.2f, decoded.segments[0].x0, 1e-5f)
        assertEquals(1.2f, decoded.segments[0].y0, 1e-5f)
        assertEquals(0, decoded.segments[0].colorIdx)
        assertEquals(1, decoded.orbs.size)
        assertEquals(0.02f, decoded.orbs[0].cx, 1e-5f)
        assertEquals(0.98f, decoded.orbs[0].cy, 1e-5f)
        assertEquals(0.25f, decoded.orbs[0].r, 1e-5f)
        assertEquals(3, decoded.orbs[0].colorIdx)
    }

    @Test
    fun `enforces orb, stroke, segment, and 8KB JSON caps on decoupled inputs`() {
        val circlePts = (0 until 24).map { i ->
            val theta = 2.0 * PI * i / 24.0
            SketchPhysicsPoint(0.50f + 0.05f * cos(theta).toFloat(), 0.50f + 0.08f * sin(theta).toFloat())
        }
        val manyOrbs = (0 until 32).map { idx ->
            SketchPhysicsStrokeInput(
                points = circlePts,
                colorIdx = idx % 4,
                isCircle = true
            )
        }
        val manyLines = (0 until 50).map { idx ->
            val y = 0.10f + (idx % 10) * 0.08f
            val pts = (0..15).map { p ->
                SketchPhysicsPoint(0.05f + 0.90f * (p / 15f), y + 0.02f * sin(p.toFloat()))
            }
            SketchPhysicsStrokeInput(points = pts, colorIdx = idx % 4)
        }

        val scene = buildSketchPhysicsScene(strokes = manyOrbs + manyLines, aspect = 1.6f)
        assertEquals(MAX_PHYSICS_SCENE_ORBS, scene.orbs.size)
        assertTrue(scene.segments.size <= MAX_PHYSICS_SCENE_SEGMENTS)

        val encoded = encodeSketchPhysicsScene(scene)
        assertTrue(encoded.toByteArray(Charsets.UTF_8).size <= MAX_PHYSICS_SCENE_JSON_BYTES)
        val decoded = decodeSketchPhysicsScene(encoded)
        assertNotNull(decoded)
        assertEquals(scene.orbs.size, decoded!!.orbs.size)
        assertEquals(scene.segments.size, decoded.segments.size)
    }
}
