/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import dev.duoshell.app.settings.TheaterMatchup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SkySakuraTheaterTest {
    private fun makeTempo(intensity: BattleIntensity): BattleTempoSnapshot = BattleTempoSnapshot(
        intensity = intensity,
        updatesInWindow = if (intensity == BattleIntensity.CLIMAX) 6 else 1,
        comboCount = 2,
        boostRemainingMs = 0L,
        finisherRemainingMs = 0L,
        tempoMultiplier = 1f
    )

    @Test
    fun `sky sakura shakes petals launches whale breach and witch and preserves tone moods`() {
        val sim = SkySakuraSimulator(seed = 1111L)
        repeat(60) {
            sim.recordKeyImpulse(
                TheaterKeyImpulse(
                    seq = it.toLong(),
                    side = if (it % 2 == 0) TheaterDeckSide.LEFT else TheaterDeckSide.RIGHT,
                    kind = TheaterKeyImpulseKind.TAP_STRIKE
                )
            )
        }
        assertTrue(sim.currentSnapshot().petals.size <= MAX_SAKURA_PETALS)
        assertEquals(60, sim.currentSnapshot().petalsShaken)

        sim.recordKeyImpulse(
            TheaterKeyImpulse(seq = 99L, side = TheaterDeckSide.RIGHT, kind = TheaterKeyImpulseKind.HEAVY_ENTER)
        )
        val breachSnap = sim.currentSnapshot()
        assertEquals(SkySakuraMood.WHALE_BREACH, breachSnap.mood)
        assertTrue(breachSnap.whaleBreachProgress > 0.9f)
        assertTrue(breachSnap.witchActive)
        assertEquals(1, breachSnap.breachesCount)

        // Production tone -> terminal update -> tap preserves LANTERN_FESTIVAL and MISTY_SQUALL
        sim.recordTerminalTone(TerminalToneHint.SUCCESS_SURGE)
        sim.recordTerminalUpdate()
        val festivalSnap = sim.currentSnapshot()
        assertEquals(SkySakuraMood.LANTERN_FESTIVAL, festivalSnap.mood)
        assertTrue(festivalSnap.lanternFestivalProgress > 0.9f)
        assertTrue(festivalSnap.lanterns.isNotEmpty())
        assertTrue(festivalSnap.lanterns.size <= MAX_SKY_LANTERNS)

        sim.recordKeyImpulse(
            TheaterKeyImpulse(seq = 100L, side = TheaterDeckSide.LEFT, kind = TheaterKeyImpulseKind.TAP_STRIKE)
        )
        assertEquals(SkySakuraMood.LANTERN_FESTIVAL, sim.currentSnapshot().mood)

        sim.recordTerminalTone(TerminalToneHint.ERROR_SURGE)
        sim.recordTerminalUpdate()
        assertEquals(SkySakuraMood.MISTY_SQUALL, sim.currentSnapshot().mood)
        assertTrue(sim.currentSnapshot().squallProgress > 0.9f)
    }

    @Test
    fun `passive telemetry breeze boosts windmill RPM and falls back cleanly offline`() {
        val sim = SkySakuraSimulator(seed = 1212L)
        val calm = makeTempo(BattleIntensity.STANDOFF)
        val offlineSnap = sim.step(0.10f, calm)
        assertFalse(offlineSnap.telemetryFeed.hasLiveTelemetry)

        sim.updateTelemetryFeed(
            OrbitalTelemetryFeed(
                cpuRatio = 0.85f,
                memRatio = 0.60f,
                netRatio = 0.70f,
                gpuRatio = 0.40f,
                hasLiveTelemetry = true
            )
        )
        val boostedSnap = sim.step(0.10f, calm)
        assertTrue(boostedSnap.telemetryFeed.hasLiveTelemetry)
        assertTrue(boostedSnap.windmillRpmFactor > offlineSnap.windmillRpmFactor)
        assertTrue(boostedSnap.cloudDrift in 0f..1.25f)
        assertTrue(boostedSnap.whaleX in -0.15f..1.15f)
    }

    @Test
    fun `BattleFrameCoordinator binds telemetry and lazily steps SKY_SAKURA_ISLAND`() {
        val coordinator = BattleFrameCoordinator(seed = 1313L)
        var nowMs = 5_000L
        var frameNanos = 500_000_000L
        var state = coordinator.initialState(nowMs)
        coordinator.onActivate(nowMs)

        fun advanceOneFrame(matchup: TheaterMatchup) {
            coordinator.setActiveMatchup(matchup)
            frameNanos += 50_000_000L
            nowMs += 50L
            val decision = coordinator.onFrame(frameNanos, nowMs, state)
            assertTrue(decision.published)
            state = decision.state
        }

        // Prime frame 0
        advanceOneFrame(TheaterMatchup.SKY_SAKURA_ISLAND)

        assertTrue(
            coordinator.recordKeyImpulse(
                TheaterKeyImpulse(seq = 1L, side = TheaterDeckSide.LEFT, kind = TheaterKeyImpulseKind.TAP_STRIKE)
            )
        )
        coordinator.updateOrbitalTelemetry(
            OrbitalTelemetryFeed(
                cpuRatio = 0.9f,
                memRatio = 0.5f,
                netRatio = 0.8f,
                gpuRatio = 0.6f,
                hasLiveTelemetry = true
            )
        )
        val magicBeforeSky = state.cartridge.magicalStar
        val lofiBeforeSky = state.cartridge.lofiStudy
        advanceOneFrame(TheaterMatchup.SKY_SAKURA_ISLAND)
        assertEquals(magicBeforeSky, state.cartridge.magicalStar)
        assertEquals(lofiBeforeSky, state.cartridge.lofiStudy)
        assertTrue(state.cartridge.skySakura.telemetryFeed.hasLiveTelemetry)
        assertEquals(1, state.cartridge.skySakura.petalsShaken)
        assertTrue(state.cartridge.skySakura.windmillAngleRad > 0f)
    }
}
