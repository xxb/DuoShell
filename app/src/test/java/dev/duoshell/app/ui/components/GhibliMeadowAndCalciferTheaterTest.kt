/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import dev.duoshell.app.settings.TheaterMatchup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GhibliMeadowAndCalciferTheaterTest {
    private fun makeTempo(intensity: BattleIntensity): BattleTempoSnapshot = BattleTempoSnapshot(
        intensity = intensity,
        updatesInWindow = if (intensity == BattleIntensity.CLIMAX) 6 else 1,
        comboCount = 2,
        boostRemainingMs = 0L,
        finisherRemainingMs = 0L,
        tempoMultiplier = 1f
    )

    @Test
    fun `ghibli meadow enforces candy capacity launches train and preserves rainbow and startle tones`() {
        val sim = GhibliMeadowSimulator(seed = 505L)
        repeat(60) {
            sim.recordKeyImpulse(
                TheaterKeyImpulse(
                    seq = it.toLong(),
                    side = if (it % 2 == 0) TheaterDeckSide.LEFT else TheaterDeckSide.RIGHT,
                    kind = TheaterKeyImpulseKind.TAP_STRIKE
                )
            )
        }
        assertTrue(sim.currentSnapshot().candies.size <= MAX_KONPEITO_CANDIES)

        sim.recordKeyImpulse(
            TheaterKeyImpulse(seq = 99L, side = TheaterDeckSide.RIGHT, kind = TheaterKeyImpulseKind.HEAVY_ENTER)
        )
        val trainSnap = sim.currentSnapshot()
        assertTrue(trainSnap.trainActive)
        assertEquals(1, trainSnap.trainsPassed)

        // Step long enough for soot sprites to catch falling candies and sky cycle to progress
        val calm = makeTempo(BattleIntensity.STANDOFF)
        repeat(60) {
            sim.step(0.10f, calm)
        }
        assertTrue(sim.currentSnapshot().candiesCaught > 0)

        // Replicate exact production sequence: recordTerminalTone -> recordTerminalUpdate
        sim.recordTerminalTone(TerminalToneHint.SUCCESS_SURGE)
        sim.recordTerminalUpdate()
        assertTrue(sim.currentSnapshot().rainbowProgress > 0.9f)

        sim.recordTerminalTone(TerminalToneHint.ERROR_SURGE)
        sim.recordTerminalUpdate()
        assertTrue(sim.currentSnapshot().startleProgress > 0.9f)

        // Advance long enough to verify sky phases progress through SUNSET_AMBER and STARRY_FIREFLY
        val phasesSeen = HashSet<GhibliSkyPhase>()
        repeat(450) {
            phasesSeen += sim.step(0.20f, calm).skyPhase
        }
        assertTrue(GhibliSkyPhase.DAYLIGHT_CUMULUS in phasesSeen)
        assertTrue(GhibliSkyPhase.SUNSET_AMBER in phasesSeen)
        assertTrue(GhibliSkyPhase.STARRY_FIREFLY in phasesSeen)
    }

    @Test
    fun `calcifer hearth reacts to morsels portal dial skillet feast and preserves terminal tone moods`() {
        val sim = CalciferHearthSimulator(seed = 606L)
        val initialPortal = sim.currentSnapshot().portalColor

        sim.recordKeyImpulse(
            TheaterKeyImpulse(seq = 1L, side = TheaterDeckSide.LEFT, kind = TheaterKeyImpulseKind.LAYER_SHIFT)
        )
        val rotated = sim.currentSnapshot()
        assertTrue(rotated.portalColor != initialPortal)
        assertTrue(rotated.portalSpinProgress > 0.9f)
        assertTrue(rotated.morsels.isNotEmpty())

        // Advance so morsel flies into Calcifer's mouth
        val active = makeTempo(BattleIntensity.SKIRMISH)
        repeat(10) { sim.step(0.10f, active) }
        assertEquals(1, sim.currentSnapshot().morselsEaten)

        sim.recordKeyImpulse(
            TheaterKeyImpulse(seq = 2L, side = TheaterDeckSide.RIGHT, kind = TheaterKeyImpulseKind.HEAVY_ENTER)
        )
        val feast = sim.currentSnapshot()
        assertEquals(CalciferMood.SKILLET_FEAST, feast.mood)
        assertEquals(1, feast.breakfastsCooked)
        assertTrue(feast.skilletTossProgress > 0.9f)

        // Production tone -> terminal update sequence preserves RADIANT_HEART and DAMP_POUT
        sim.recordTerminalTone(TerminalToneHint.SUCCESS_SURGE)
        sim.recordTerminalUpdate()
        assertEquals(CalciferMood.RADIANT_HEART, sim.currentSnapshot().mood)
        sim.recordKeyImpulse(
            TheaterKeyImpulse(seq = 3L, side = TheaterDeckSide.LEFT, kind = TheaterKeyImpulseKind.TAP_STRIKE)
        )
        assertEquals(CalciferMood.RADIANT_HEART, sim.currentSnapshot().mood)

        sim.recordTerminalTone(TerminalToneHint.ERROR_SURGE)
        sim.recordTerminalUpdate()
        assertEquals(CalciferMood.DAMP_POUT, sim.currentSnapshot().mood)
    }

    @Test
    fun `BattleFrameCoordinator wakes STANDOFF on key tap and steps only active cozy cartridge`() {
        val coordinator = BattleFrameCoordinator(seed = 707L)
        var nowMs = 3_000L
        var frameNanos = 300_000_000L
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
        advanceOneFrame(TheaterMatchup.GHIBLI_MEADOW_TRAIN)

        val wokeGhibli = coordinator.recordKeyImpulse(
            TheaterKeyImpulse(seq = 1L, side = TheaterDeckSide.LEFT, kind = TheaterKeyImpulseKind.TAP_STRIKE)
        )
        assertTrue(wokeGhibli)

        val calciferBeforeGhibli = state.cartridge.calciferHearth
        advanceOneFrame(TheaterMatchup.GHIBLI_MEADOW_TRAIN)
        assertEquals(calciferBeforeGhibli, state.cartridge.calciferHearth)
        assertTrue(state.cartridge.ghibliMeadow.candies.isNotEmpty())

        coordinator.setActiveMatchup(TheaterMatchup.CALCIFER_COZY_HEARTH)
        val wokeCalcifer = coordinator.recordKeyImpulse(
            TheaterKeyImpulse(seq = 2L, side = TheaterDeckSide.RIGHT, kind = TheaterKeyImpulseKind.TAP_STRIKE)
        )
        assertTrue(wokeCalcifer)
        val ghibliBeforeCalcifer = state.cartridge.ghibliMeadow
        advanceOneFrame(TheaterMatchup.CALCIFER_COZY_HEARTH)
        assertEquals(ghibliBeforeCalcifer, state.cartridge.ghibliMeadow)
        assertTrue(state.cartridge.calciferHearth.morsels.isNotEmpty())
    }
}
