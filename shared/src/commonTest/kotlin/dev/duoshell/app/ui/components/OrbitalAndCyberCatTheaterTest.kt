/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import dev.duoshell.app.settings.TheaterMatchup
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OrbitalAndCyberCatTheaterTest {
    private fun makeTempo(intensity: BattleIntensity, combo: Int = 5): BattleTempoSnapshot = BattleTempoSnapshot(
        intensity = intensity,
        updatesInWindow = if (intensity == BattleIntensity.CLIMAX) 7 else 2,
        comboCount = combo,
        boostRemainingMs = 0L,
        finisherRemainingMs = 0L,
        tempoMultiplier = 1f
    )

    @Test
    fun orbitalDefenseEnforcesFixedCapacityAndInterceptsThreats() {
        val sim = OrbitalDefenseSimulator(seed = 101L)
        repeat(300) {
            sim.recordTerminalTone(TerminalToneHint.ERROR_SURGE)
            sim.recordTerminalUpdate()
        }
        val capped = sim.currentSnapshot()
        assertTrue(capped.threats.size <= MAX_ORBITAL_THREATS)
        assertTrue(capped.interceptors.size <= MAX_ORBITAL_INTERCEPTORS)
        assertTrue(capped.blasts.size <= MAX_ORBITAL_BLASTS)
        assertTrue(capped.threats.any { it.isHeavyMirv })

        val climax = makeTempo(BattleIntensity.CLIMAX)
        repeat(45) {
            if (it % 3 == 0) sim.triggerTapBoost()
            sim.step(0.10f, climax)
        }
        val afterBattle = sim.currentSnapshot()
        assertTrue(
            afterBattle.interceptCount > 0,
            "expected homing interceptors to destroy incoming threats"
        )

        sim.recordTerminalTone(TerminalToneHint.ERROR_SURGE)
        assertTrue(sim.currentSnapshot().threats.isNotEmpty())
        sim.recordKeyImpulse(
            TheaterKeyImpulse(
                seq = 1L,
                side = TheaterDeckSide.LEFT,
                kind = TheaterKeyImpulseKind.INTERRUPT_PARRY
            )
        )
        val postEmp = sim.currentSnapshot()
        assertTrue(postEmp.threats.isEmpty())
        assertTrue(postEmp.empWaveProgress > 0.9f)
    }

    @Test
    fun cyberBongoCatSynchronizesLeftRightPawsSlamsTonesAndRippleCap() {
        val sim = CyberCatSimulator(seed = 202L)
        sim.recordKeyImpulse(
            TheaterKeyImpulse(seq = 1L, side = TheaterDeckSide.LEFT, kind = TheaterKeyImpulseKind.TAP_STRIKE)
        )
        val leftSnap = sim.currentSnapshot()
        assertTrue(leftSnap.leftPawStrike > 0.9f)
        assertEquals(0f, leftSnap.rightPawStrike, 0.0001f)

        sim.recordKeyImpulse(
            TheaterKeyImpulse(seq = 2L, side = TheaterDeckSide.RIGHT, kind = TheaterKeyImpulseKind.TAP_STRIKE)
        )
        assertTrue(sim.currentSnapshot().rightPawStrike > 0.9f)

        sim.recordKeyImpulse(
            TheaterKeyImpulse(seq = 3L, side = TheaterDeckSide.RIGHT, kind = TheaterKeyImpulseKind.HEAVY_ENTER)
        )
        val slamSnap = sim.currentSnapshot()
        assertTrue(slamSnap.dualSlamProgress > 0.9f)
        assertEquals(CyberCatMood.OVERDRIVE_PURR, slamSnap.mood)

        sim.recordTerminalTone(TerminalToneHint.ERROR_SURGE)
        val alertSnap = sim.currentSnapshot()
        assertEquals(CyberCatMood.STARTLED_ALERT, alertSnap.mood)
        assertTrue(alertSnap.alertBristleProgress > 0.9f)

        sim.recordTerminalTone(TerminalToneHint.SUCCESS_SURGE)
        sim.recordTerminalUpdate()
        val smugSnap = sim.currentSnapshot()
        assertEquals(CyberCatMood.VICTORY_SMUG, smugSnap.mood)
        assertTrue(smugSnap.fishTreatProgress > 0.9f)

        sim.recordKeyImpulse(
            TheaterKeyImpulse(seq = 4L, side = TheaterDeckSide.LEFT, kind = TheaterKeyImpulseKind.TAP_STRIKE)
        )
        assertEquals(CyberCatMood.VICTORY_SMUG, sim.currentSnapshot().mood)

        repeat(300) {
            sim.recordKeyImpulse(
                TheaterKeyImpulse(
                    seq = 10L + it,
                    side = if (it % 2 == 0) TheaterDeckSide.LEFT else TheaterDeckSide.RIGHT,
                    kind = TheaterKeyImpulseKind.TAP_STRIKE
                )
            )
        }
        assertEquals(MAX_CAT_RIPPLES, sim.currentSnapshot().keyRipples.size)
    }

    @Test
    fun battleFrameCoordinatorLazilyStepsOrbitalAndCyberCat() {
        val coordinator = BattleFrameCoordinator(seed = 303L)
        var nowMs = 2_000L
        var frameNanos = 200_000_000L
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

        advanceOneFrame(TheaterMatchup.CYBER_BONGO_CAT)
        coordinator.setActiveMatchup(TheaterMatchup.CYBER_BONGO_CAT)
        val woke = coordinator.recordKeyImpulse(
            TheaterKeyImpulse(seq = 1L, side = TheaterDeckSide.LEFT, kind = TheaterKeyImpulseKind.TAP_STRIKE)
        )
        assertTrue(woke, "expected CYBER_BONGO_CAT TAP_STRIKE to wake STANDOFF pre-sleep")

        val orbitalBeforeCat = state.cartridge.orbital
        val dungeonBeforeCat = state.cartridge.dungeon
        advanceOneFrame(TheaterMatchup.CYBER_BONGO_CAT)
        assertEquals(orbitalBeforeCat, state.cartridge.orbital)
        assertEquals(dungeonBeforeCat, state.cartridge.dungeon)
        assertEquals(1, state.cartridge.cyberCat.totalTaps)

        coordinator.setActiveMatchup(TheaterMatchup.ORBITAL_MISSILE_DEFENSE)
        coordinator.updateOrbitalTelemetry(
            OrbitalTelemetryFeed(
                cpuRatio = 0.6f,
                memRatio = 0.5f,
                netRatio = 0.4f,
                gpuRatio = 0.8f,
                hasLiveTelemetry = true
            )
        )
        val catBeforeOrbital = state.cartridge.cyberCat
        val pachinkoBeforeOrbital = state.cartridge.pachinko
        advanceOneFrame(TheaterMatchup.ORBITAL_MISSILE_DEFENSE)
        assertEquals(catBeforeOrbital, state.cartridge.cyberCat)
        assertEquals(pachinkoBeforeOrbital, state.cartridge.pachinko)
        assertTrue(state.cartridge.orbital.telemetryFeed.hasLiveTelemetry)
        assertTrue(state.cartridge.orbital.radarSweepRad > 0f)
    }
}
