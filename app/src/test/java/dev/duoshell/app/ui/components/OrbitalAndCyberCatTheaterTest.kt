/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import dev.duoshell.app.settings.TheaterMatchup
import dev.duoshell.app.ssh.GpuTelemetry
import dev.duoshell.app.ssh.HostTelemetrySnapshot
import dev.duoshell.app.ssh.MemoryStats
import dev.duoshell.app.ssh.TelemetrySource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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
    fun `orbital defense enforces fixed capacity and intercepts threats`() {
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
            "expected homing interceptors to destroy incoming threats",
            afterBattle.interceptCount > 0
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
    fun `passive telemetry mapping extracts host ratios and falls back safely on null`() {
        val nullFeed = (null as HostTelemetrySnapshot?).toOrbitalFeed()
        assertFalse(nullFeed.hasLiveTelemetry)
        assertEquals(0f, nullFeed.cpuRatio, 0.0001f)

        val liveSnap = HostTelemetrySnapshot(
            sessionId = "s-1",
            source = TelemetrySource.REMOTE_LINUX,
            osName = "Linux",
            hostLabel = "node-a",
            cpuPercent = 75f,
            loadAverage = null,
            memory = MemoryStats(usedBytes = 80L, totalBytes = 100L, availableBytes = 20L),
            rxBytesPerSec = 2_000_000.0,
            txBytesPerSec = 500_000.0,
            disk = null,
            gpus = listOf(
                GpuTelemetry(0, utilizationPercent = 90f, null, null, null),
                GpuTelemetry(1, utilizationPercent = 40f, null, null, null)
            ),
            cpuHistory = emptyList(),
            netHistoryBytesPerSec = emptyList(),
            sampledAtMs = 1_000L
        )
        val liveFeed = liveSnap.toOrbitalFeed()
        assertTrue(liveFeed.hasLiveTelemetry)
        assertEquals(0.75f, liveFeed.cpuRatio, 0.0001f)
        assertEquals(0.80f, liveFeed.memRatio, 0.0001f)
        assertEquals(0.50f, liveFeed.netRatio, 0.0001f)
        assertEquals(0.90f, liveFeed.gpuRatio, 0.0001f)
    }

    @Test
    fun `cyber bongo cat synchronizes left right paws slams tones and ripple cap`() {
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
        // Replicate exact production sequence in CyberTheaterPanel: tone immediately followed by terminal update
        sim.recordTerminalUpdate()
        val smugSnap = sim.currentSnapshot()
        assertEquals(CyberCatMood.VICTORY_SMUG, smugSnap.mood)
        assertTrue(smugSnap.fishTreatProgress > 0.9f)

        // Verify key strikes also preserve VICTORY_SMUG while fish reward timer is active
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
    fun `BattleFrameCoordinator lazily steps orbital and cyber cat without advancing inactive cartridges`() {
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

        // Prime baseline frame
        advanceOneFrame(TheaterMatchup.CYBER_BONGO_CAT)

        // Immediate wake check for CYBER_BONGO_CAT left/right tap during STANDOFF
        coordinator.setActiveMatchup(TheaterMatchup.CYBER_BONGO_CAT)
        val woke = coordinator.recordKeyImpulse(
            TheaterKeyImpulse(seq = 1L, side = TheaterDeckSide.LEFT, kind = TheaterKeyImpulseKind.TAP_STRIKE)
        )
        assertTrue("expected CYBER_BONGO_CAT TAP_STRIKE to wake STANDOFF pre-sleep", woke)

        val orbitalBeforeCat = state.cartridge.orbital
        val dungeonBeforeCat = state.cartridge.dungeon
        advanceOneFrame(TheaterMatchup.CYBER_BONGO_CAT)
        assertEquals(orbitalBeforeCat, state.cartridge.orbital)
        assertEquals(dungeonBeforeCat, state.cartridge.dungeon)
        assertEquals(1, state.cartridge.cyberCat.totalTaps)

        // Step ORBITAL_MISSILE_DEFENSE with passive telemetry injection: other cartridges stay frozen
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
