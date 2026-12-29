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

class DungeonAndPachinkoTheaterTest {
    private fun makeTempo(intensity: BattleIntensity, combo: Int = 6): BattleTempoSnapshot = BattleTempoSnapshot(
        intensity = intensity,
        updatesInWindow = if (intensity == BattleIntensity.CLIMAX) 8 else 2,
        comboCount = combo,
        boostRemainingMs = 0L,
        finisherRemainingMs = 0L,
        tempoMultiplier = 1f
    )

    @Test
    fun `dungeon rogue clears encounters spawns boss on 5th kill and descends floors`() {
        val sim = DungeonRogueSimulator(seed = 42L)
        val initial = sim.currentSnapshot()
        assertEquals(1, initial.depthFloor)
        assertEquals(0, initial.slainCount)

        // Repeated heavy Enter strikes + steps clear 5 encounters including 5th-wave BOSS_CORE -> floor 2
        val climax = makeTempo(BattleIntensity.CLIMAX, combo = 12)
        var sawBoss = false
        var sawLoot = false
        var seq = 0L
        repeat(60) {
            sim.recordKeyImpulse(
                TheaterKeyImpulse(
                    seq = ++seq,
                    side = TheaterDeckSide.RIGHT,
                    kind = TheaterKeyImpulseKind.HEAVY_ENTER
                )
            )
            val snap = sim.step(0.18f, climax)
            if (snap.encounterKind == DungeonEncounterKind.BOSS_CORE) sawBoss = true
            if (snap.encounterKind == DungeonEncounterKind.LOOT_CACHE) sawLoot = true
            sim.step(0.95f, climax)
        }

        val progressed = sim.currentSnapshot()
        assertTrue("expected cleared hostile waves to drop LOOT_CACHE", sawLoot)
        assertTrue("expected 5th encounter to spawn BOSS_CORE", sawBoss)
        assertTrue("expected >= 5 slain enemies, got ${progressed.slainCount}", progressed.slainCount >= 5)
        assertTrue(
            "expected floor descent >= 2 after boss kill, got ${progressed.depthFloor}",
            progressed.depthFloor >= 2
        )
    }

    @Test
    fun `dungeon rogue reacts to error surge with ambush and interrupt parry with shield`() {
        val sim = DungeonRogueSimulator(seed = 99L)
        sim.recordTerminalTone(TerminalToneHint.ERROR_SURGE)
        val ambushed = sim.currentSnapshot()
        assertEquals(DungeonEncounterKind.AMBUSH_ALERT, ambushed.encounterKind)
        assertTrue(ambushed.ambushFlash > 0.9f)

        sim.recordKeyImpulse(
            TheaterKeyImpulse(
                seq = 1L,
                side = TheaterDeckSide.LEFT,
                kind = TheaterKeyImpulseKind.INTERRUPT_PARRY
            )
        )
        val shielded = sim.currentSnapshot()
        assertTrue(shielded.shieldReflectProgress > 0.9f)
        assertEquals(0f, shielded.ambushFlash, 0.0001f)
        assertTrue(shielded.encounterHpRatio < 1f)

        // Two heavy Enter strikes clear remaining 0.60 HP -> LOOT_CACHE, then 1.00s drains loot timer -> PATROL_STRIDE
        repeat(2) {
            sim.recordKeyImpulse(
                TheaterKeyImpulse(
                    seq = 10L + it,
                    side = TheaterDeckSide.RIGHT,
                    kind = TheaterKeyImpulseKind.HEAVY_ENTER
                )
            )
        }
        assertEquals(DungeonEncounterKind.LOOT_CACHE, sim.currentSnapshot().encounterKind)
        val tempo = makeTempo(BattleIntensity.SKIRMISH)
        repeat(4) { sim.step(0.25f, tempo) }
        assertEquals(DungeonEncounterKind.PATROL_STRIDE, sim.currentSnapshot().encounterKind)
        sim.recordTerminalTone(TerminalToneHint.SUCCESS_SURGE)
        assertEquals(DungeonEncounterKind.LOOT_CACHE, sim.currentSnapshot().encounterKind)
    }

    @Test
    fun `pachinko reactor caps active balls at MAX_PACHINKO_BALLS under 500 spawns`() {
        val sim = PachinkoReactorSimulator(seed = 1234L)
        repeat(500) {
            sim.recordTerminalUpdate()
        }
        val capped = sim.currentSnapshot()
        assertEquals(MAX_PACHINKO_BALLS, capped.balls.size)
        assertTrue(capped.balls.all { it.x.isFinite() && it.y.isFinite() })
    }

    @Test
    fun `pachinko reactor responds to left right flippers gravity scoring and overload`() {
        val sim = PachinkoReactorSimulator(seed = 777L)
        sim.recordKeyImpulse(
            TheaterKeyImpulse(seq = 1L, side = TheaterDeckSide.LEFT, kind = TheaterKeyImpulseKind.TAP_STRIKE)
        )
        val leftSnap = sim.currentSnapshot()
        assertTrue(leftSnap.leftFlipperKick > 0.9f)
        assertEquals(0f, leftSnap.rightFlipperKick, 0.0001f)

        sim.recordKeyImpulse(
            TheaterKeyImpulse(seq = 2L, side = TheaterDeckSide.RIGHT, kind = TheaterKeyImpulseKind.TAP_STRIKE)
        )
        val rightSnap = sim.currentSnapshot()
        assertTrue(rightSnap.rightFlipperKick > 0.9f)

        val climax = makeTempo(BattleIntensity.CLIMAX, combo = 10)
        var sawOverload = false
        var sawPegFlash = false
        repeat(60) {
            if (it % 4 == 0) {
                sim.triggerTapBoost()
            }
            val snap = sim.step(0.18f, climax)
            if (snap.overloadFlash > 0f) sawOverload = true
            if (snap.pegFlashProgress > 0f) sawPegFlash = true
        }
        val settled = sim.currentSnapshot()
        assertTrue("expected gravity + gate captures to accumulate score", settled.totalScore > 0)
        assertTrue("expected falling balls to strike pegs", sawPegFlash)
        assertTrue("expected reactor core to charge/overload", sawOverload || settled.coreCharge > 0f)
    }

    @Test
    fun `BattleFrameCoordinator lazily steps strictly the active matchup cartridge`() {
        val coordinator = BattleFrameCoordinator(seed = 2026L)
        var nowMs = 1_000L
        var frameNanos = 100_000_000L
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

        // Prime first vsync baseline frame (BattleFramePacer deltaSec == 0f on first rendered frame)
        advanceOneFrame(TheaterMatchup.CYBER_DUNGEON_ROGUE)

        // Step CYBER_DUNGEON_ROGUE: fighter bout/stage remain untouched while dungeon advances
        coordinator.setActiveMatchup(TheaterMatchup.CYBER_DUNGEON_ROGUE)
        coordinator.recordTerminalUpdate(nowMs)
        val boutBeforeDungeon = state.bout
        val stageBeforeDungeon = state.stage
        val pachinkoBeforeDungeon = state.cartridge.pachinko
        advanceOneFrame(TheaterMatchup.CYBER_DUNGEON_ROGUE)
        assertEquals(boutBeforeDungeon, state.bout)
        assertEquals(stageBeforeDungeon, state.stage)
        assertEquals(pachinkoBeforeDungeon, state.cartridge.pachinko)
        assertTrue(state.cartridge.dungeon.corridorScroll > 0f)

        // Step NEON_PACHINKO_REACTOR: fighter + dungeon stay frozen while pachinko steps
        coordinator.setActiveMatchup(TheaterMatchup.NEON_PACHINKO_REACTOR)
        coordinator.recordKeyImpulse(
            TheaterKeyImpulse(seq = 1L, side = TheaterDeckSide.LEFT, kind = TheaterKeyImpulseKind.HEAVY_ENTER)
        )
        val dungeonBeforePachinko = state.cartridge.dungeon
        advanceOneFrame(TheaterMatchup.NEON_PACHINKO_REACTOR)
        assertEquals(boutBeforeDungeon, state.bout)
        assertEquals(stageBeforeDungeon, state.stage)
        assertEquals(dungeonBeforePachinko, state.cartridge.dungeon)
        assertFalse(state.cartridge.pachinko.balls.isEmpty())

        // Step GUAN_YU_VS_QIN_QIONG: cartridge snapshots stay frozen while stage steps
        val cartridgeBeforeFighter = state.cartridge
        advanceOneFrame(TheaterMatchup.GUAN_YU_VS_QIN_QIONG)
        assertEquals(cartridgeBeforeFighter, state.cartridge)
    }
}
