/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.SettingsJson
import dev.duoshell.app.settings.TheaterMatchup
import dev.duoshell.app.settings.TheaterRotationMode
import dev.duoshell.app.ui.applySketchSceneToTheaterSettings
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SketchShapeAndPhysicsTheaterTest {

    private fun makeTempo(intensity: BattleIntensity = BattleIntensity.SKIRMISH): BattleTempoSnapshot =
        BattleTempoSnapshot(
            intensity = intensity,
            updatesInWindow = if (intensity == BattleIntensity.CLIMAX) 6 else 2,
            comboCount = 2,
            boostRemainingMs = 0L,
            finisherRemainingMs = 0L,
            tempoMultiplier = 1f
        )

    @Test
    fun `physics scene builder enforces 64-stroke 48-segment 8KB caps and round-trips json`() {
        // Build 70 dense sinusoidal strokes -> capped to <=64 strokes, <=48 segments, < 8192 bytes
        val denseStrokes = (0 until 70).map { idx ->
            val yBase = 0.15f + (idx % 10) * 0.07f
            val pts = (0..25).map { p ->
                val x = 0.08f + (p / 25f) * 0.80f
                val y = yBase + 0.03f * sin(p * 0.6f).toFloat()
                SketchPhysicsPoint(x, y)
            }
            SketchPhysicsStrokeInput(points = pts, colorIdx = idx % 4)
        }
        val circleStroke = SketchPhysicsStrokeInput(
            points = (0..47).map { i ->
                val th = 2.0 * PI * i / 47.0
                SketchPhysicsPoint(0.50f + 0.06f * cos(th).toFloat(), 0.55f + 0.09f * sin(th).toFloat())
            },
            colorIdx = 1,
            isCircle = true
        )
        val combined = listOf(circleStroke) + denseStrokes

        val scene = buildSketchPhysicsScene(strokes = combined, aspect = 1.6f)
        assertEquals(1, scene.orbs.size)
        assertTrue(
            "Expected <= 48 segments, got ${scene.segments.size}",
            scene.segments.size <= MAX_PHYSICS_SCENE_SEGMENTS
        )

        val encoded = encodeSketchPhysicsScene(scene)
        assertTrue(
            "Expected encoded JSON < 8192 bytes, got ${encoded.toByteArray(Charsets.UTF_8).size}",
            encoded.toByteArray(Charsets.UTF_8).size <= MAX_PHYSICS_SCENE_JSON_BYTES
        )

        val decoded = decodeSketchPhysicsScene(encoded)
        assertNotNull(decoded)
        assertEquals(scene.orbs.size, decoded!!.orbs.size)
        assertEquals(scene.segments.size, decoded.segments.size)
        assertNull(decodeSketchPhysicsScene(""))
        assertNull(decodeSketchPhysicsScene("{not valid json"))
    }

    @Test
    fun `physics simulator loads default stage spawns left-right-enter-parry and bounces on segments & orbs`() {
        val sim = SketchPhysicsSimulator(seed = 42L)
        sim.loadSceneJson("")
        val starter = sim.currentSnapshot()
        assertTrue("Starter stage must have funnel segments", starter.segments.isNotEmpty())
        assertEquals(2, starter.orbs.size)

        // Left & right key taps spawn in expected upper halves
        sim.recordKeyImpulse(TheaterKeyImpulse(1L, TheaterDeckSide.LEFT, TheaterKeyImpulseKind.TAP_STRIKE))
        val leftDrop = sim.currentSnapshot().droplets.last()
        assertTrue("Expected left x in 0.14..0.44, got ${leftDrop.x}", leftDrop.x in 0.14f..0.44f)

        sim.recordKeyImpulse(TheaterKeyImpulse(2L, TheaterDeckSide.RIGHT, TheaterKeyImpulseKind.TAP_STRIKE))
        val rightDrop = sim.currentSnapshot().droplets.last()
        assertTrue("Expected right x in 0.56..0.86, got ${rightDrop.x}", rightDrop.x in 0.56f..0.86f)

        // HEAVY_ENTER spawns 4-droplet cascade
        val countBeforeEnter = sim.currentSnapshot().droppedCount
        sim.recordKeyImpulse(TheaterKeyImpulse(3L, TheaterDeckSide.RIGHT, TheaterKeyImpulseKind.HEAVY_ENTER))
        assertEquals(countBeforeEnter + 4, sim.currentSnapshot().droppedCount)

        // INTERRUPT_PARRY shakes droplets upward (vy decreases by 0.55f)
        val prevVy = sim.currentSnapshot().droplets.first().vy
        val prevShake = sim.currentSnapshot().shakeTicks
        sim.recordKeyImpulse(TheaterKeyImpulse(4L, TheaterDeckSide.LEFT, TheaterKeyImpulseKind.INTERRUPT_PARRY))
        assertEquals(prevShake + 1, sim.currentSnapshot().shakeTicks)
        assertEquals(prevVy - 0.55f, sim.currentSnapshot().droplets.first().vy, 0.001f)

        // Cap at MAX_SKETCH_DROPLETS (18) under heavy flood
        repeat(40) { sim.recordTerminalUpdate() }
        assertEquals(MAX_SKETCH_DROPLETS, sim.currentSnapshot().droplets.size)

        // Test elastic collision against a horizontal shelf + bumper orbs along cascade lanes
        val obstacleSim = SketchPhysicsSimulator(seed = 99L)
        obstacleSim.loadScene(
            SketchPhysicsScene(
                aspect = 1.6f,
                segments = listOf(SketchPhysicsSegment(0.05f, 0.50f, 0.95f, 0.50f)),
                orbs = listOf(
                    SketchPhysicsOrb(0.40f, 0.30f, 0.08f),
                    SketchPhysicsOrb(0.58f, 0.30f, 0.08f)
                )
            )
        )
        // Drop directly above orbs & shelf
        obstacleSim.recordKeyImpulse(TheaterKeyImpulse(1L, TheaterDeckSide.RIGHT, TheaterKeyImpulseKind.HEAVY_ENTER))
        var maxRipple = 0f
        repeat(60) {
            val snap = obstacleSim.step(0.03f, makeTempo())
            maxRipple = maxOf(maxRipple, snap.orbs.maxOfOrNull { it.hitRipple } ?: 0f)
        }
        val bouncedSnap = obstacleSim.currentSnapshot()
        assertTrue(
            "Expected droplets to bounce off segments/orbs, bounceCount=${bouncedSnap.bounceCount}",
            bouncedSnap.bounceCount > 0
        )
        assertTrue("Expected orb hitRipple > 0 when struck", maxRipple > 0f)
    }

    @Test
    fun `physics simulator evaporates stagnant droplets and advances deterministically in E-Ink discrete bursts`() {
        // Flat trapped cup floor at y=0.50 with side walls
        val cupScene = SketchPhysicsScene(
            aspect = 1.6f,
            segments = listOf(
                SketchPhysicsSegment(0.20f, 0.45f, 0.80f, 0.45f),
                SketchPhysicsSegment(0.20f, 0.20f, 0.20f, 0.45f),
                SketchPhysicsSegment(0.80f, 0.20f, 0.80f, 0.45f)
            )
        )
        val sim = SketchPhysicsSimulator(seed = 123L)
        sim.loadScene(cupScene)
        sim.recordKeyImpulse(TheaterKeyImpulse(1L, TheaterDeckSide.LEFT, TheaterKeyImpulseKind.TAP_STRIKE))
        assertEquals(1, sim.currentSnapshot().droplets.size)

        // E-Ink discrete burst advances stepCount & moves droplet down onto floor with 0 idle timers
        val initialY = sim.currentSnapshot().droplets.first().y
        val afterDiscrete = sim.runDiscreteImpulseStep(substeps = 8)
        assertEquals(1, afterDiscrete.stepCount)
        assertTrue("Droplet must fall during discrete burst", afterDiscrete.droplets.first().y > initialY)

        // Step ~11 seconds using discrete bursts (fall + bounce settle + ~6s stagnation evaporation)
        repeat(72) {
            sim.runDiscreteImpulseStep(substeps = 8, substepDt = 0.02f)
        }
        assertTrue(
            "Expected trapped stagnant droplet to evaporate after ~6s, remaining=${sim.currentSnapshot().droplets.size}",
            sim.currentSnapshot().droplets.isEmpty()
        )
    }

    @Test
    fun `AppSettings scene JSON persists compatibly and applySketchScene switches target slot and rotation`() {
        val legacyJson = """{"primaryBayModule":"WHITEBOARD","theaterMatchup":"GUAN_YU_VS_QIN_QIONG"}"""
        val decodedLegacy = SettingsJson.decodeFromString<AppSettings>(legacyJson)
        assertEquals("", decodedLegacy.sketchTheaterSceneJson)

        val circlePts = (0 until 48).map { idx ->
            val a = 2.0 * PI * idx / 48.0
            SketchPhysicsPoint(0.50f + 0.10f * cos(a).toFloat(), 0.50f + 0.16f * sin(a).toFloat())
        }
        val scene = buildSketchPhysicsScene(
            strokes = listOf(
                SketchPhysicsStrokeInput(
                    points = circlePts,
                    colorIdx = 0,
                    isCircle = true
                )
            ),
            aspect = 1.6f
        )
        assertEquals(1, scene.orbs.size)
        val encodedScene = encodeSketchPhysicsScene(scene)

        // Modal dispatch switches left split bay only when left split bay is effectively active
        val splitLeftSettings = AppSettings(
            handMode = DeckHandMode.SPLIT,
            leftSplitBayModule = DeckBayModule.WHITEBOARD,
            primaryBayModule = DeckBayModule.TELEMETRY,
            streamlinedDualBayEnabled = true,
            theaterRotationMode = TheaterRotationMode.CYBER_ARCADE
        )
        val updated = applySketchSceneToTheaterSettings(
            current = splitLeftSettings,
            sceneJson = encodedScene,
            switchActiveWhiteboardSlot = true
        )
        assertEquals(encodedScene, updated.sketchTheaterSceneJson)
        assertEquals(TheaterMatchup.SKETCH_PHYSICS_SANDBOX, updated.theaterMatchup)
        assertEquals(TheaterRotationMode.OFF, updated.theaterRotationMode)
        assertEquals(DeckBayModule.THEATER, updated.leftSplitBayModule)
        assertTrue(updated.streamlinedDualBayEnabled)
        assertEquals(DeckBayModule.TELEMETRY, updated.primaryBayModule)

        val hiddenLeftUpdated = applySketchSceneToTheaterSettings(
            current = splitLeftSettings.copy(streamlinedDualBayEnabled = false),
            sceneJson = encodedScene,
            switchActiveWhiteboardSlot = true
        )
        assertEquals(DeckBayModule.WHITEBOARD, hiddenLeftUpdated.leftSplitBayModule)
        assertEquals(DeckBayModule.THEATER, hiddenLeftUpdated.primaryBayModule)
    }

    @Test
    fun `BattleFrameCoordinator and EinkDiscreteSteppingDriver run SKETCH_PHYSICS_SANDBOX cleanly`() {
        val hub = TheaterCartridgeHub(seed = 505L)
        val coordinator = BattleFrameCoordinator(cartridgeHub = hub)
        val discreteDriver = EinkDiscreteSteppingDriver(coordinator, hub)

        val rampJson = encodeSketchPhysicsScene(
            SketchPhysicsScene(
                aspect = 1.6f,
                segments = listOf(SketchPhysicsSegment(0.15f, 0.55f, 0.85f, 0.65f, 0)),
                orbs = listOf(SketchPhysicsOrb(0.50f, 0.35f, 0.08f, 1))
            )
        )
        coordinator.updateSketchPhysicsScene(rampJson)
        coordinator.setActiveMatchup(TheaterMatchup.SKETCH_PHYSICS_SANDBOX)

        var state = coordinator.initialState(0L)
        assertEquals(1, state.cartridge.sketchPhysics.segments.size)
        assertEquals(1, state.cartridge.sketchPhysics.orbs.size)

        // Discrete E-Ink activation + key strike advances droplets without continuous animation loop
        state = discreteDriver.onActivate(
            nowMs = 1_000L,
            matchup = TheaterMatchup.SKETCH_PHYSICS_SANDBOX,
            wallClock = EinkWallClockTime(12, 0, 60_000L),
            currentState = state
        )
        state = discreteDriver.onKeyImpulse(
            nowMs = 1_100L,
            impulse = TheaterKeyImpulse(1L, TheaterDeckSide.LEFT, TheaterKeyImpulseKind.HEAVY_ENTER),
            currentState = state
        )
        assertTrue(state.cartridge.sketchPhysics.droplets.size >= 4)
        val stepAfterDiscrete = state.cartridge.sketchPhysics.stepCount
        assertTrue(stepAfterDiscrete >= 2)

        // Continuous animated frame advance (monotonic frameNanos after discrete steps)
        val frameDecision = coordinator.onFrame(
            frameNanos = 1_000_000_000L,
            nowMs = 1_200L,
            currentState = state,
            isDiscreteEink = false
        )
        assertTrue(frameDecision.published)
        assertEquals(stepAfterDiscrete + 1, frameDecision.state.cartridge.sketchPhysics.stepCount)
    }
}
