/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.settings.TheaterMatchup
import dev.duoshell.terminal.TerminalEmulator
import dev.duoshell.terminal.TerminalPaletteId
import dev.duoshell.terminal.TerminalPaletteRegistry
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BattleStageEvolutionTest {

    private fun tempo(intensity: BattleIntensity, combo: Int = 3): BattleTempoSnapshot = BattleTempoSnapshot(
        intensity = intensity,
        updatesInWindow = combo,
        comboCount = combo,
        boostRemainingMs = if (intensity == BattleIntensity.CLIMAX) 1200L else 0L,
        finisherRemainingMs = if (intensity == BattleIntensity.FINISHER) 900L else 0L,
        tempoMultiplier = if (intensity == BattleIntensity.CLIMAX) 2f else 1f
    )

    @Test
    fun `posture ko triggers slow-mo then increments round and cycles all four backdrops`() {
        val evolution = BattleStageEvolution(seed = 42L)
        val sim = EmergentBoutSimulator(seed = 42L)
        val baseBout = sim.snapshot()
        val hitRightBout = baseBout.copy(
            heroB = baseBout.heroB.copy(action = EmergentActionKind.HIT_STAGGER)
        )
        val expectedThemes = listOf(
            ArenaBackdropTheme.NEON_ROOFTOP,
            ArenaBackdropTheme.BAMBOO_STORM,
            ArenaBackdropTheme.CLOUD_PALACE,
            ArenaBackdropTheme.MAGMA_FORGE,
            ArenaBackdropTheme.NEON_ROOFTOP
        )

        var state = evolution.currentStageState()
        for (roundIdx in 0 until 4) {
            assertEquals(roundIdx + 1, state.roundNumber)
            assertEquals(expectedThemes[roundIdx], state.backdrop)

            var steps = 0
            while (state.koFlashProgress <= 0f && steps < 40) {
                state = evolution.step(deltaSec = 0.08f, snapshot = tempo(BattleIntensity.CLIMAX), bout = hitRightBout)
                steps += 1
            }
            assertTrue("Expected K.O. in round ${roundIdx + 1}", state.koFlashProgress > 0f)
            assertEquals(1, state.koWinnerSide)
            assertEquals(0.022f, resolveEffectiveSimDelta(0.1f, state), 1e-5f)

            var koSteps = 0
            while (state.koFlashProgress > 0f && koSteps < 20) {
                state = evolution.step(deltaSec = 0.1f, snapshot = tempo(BattleIntensity.STANDOFF), bout = baseBout)
                koSteps += 1
            }
            assertEquals(0f, state.koFlashProgress, 1e-5f)
            assertEquals(0f, state.postureBalance, 1e-5f)
            assertEquals(0.1f, resolveEffectiveSimDelta(0.1f, state), 1e-5f)
        }
        assertEquals(5, state.roundNumber)
        assertEquals(expectedThemes[4], state.backdrop)
    }

    @Test
    fun `signal bus classifies enter parry fn tap bytes and strike sides`() {
        val bus = TheaterSignalBus()

        bus.recordKeySpec(KeySpec(label = "Enter", action = "ENTER"), normalizedX = 0.82f)
        val enterImpulse = bus.latestImpulse.value
        assertNotNull(enterImpulse)
        assertEquals(TheaterKeyImpulseKind.HEAVY_ENTER, enterImpulse!!.kind)
        assertEquals(TheaterDeckSide.RIGHT, enterImpulse.side)

        bus.recordKeySpec(KeySpec(label = "Ret", action = "SPECIAL:ENTER"), normalizedX = 0.15f)
        assertEquals(TheaterKeyImpulseKind.HEAVY_ENTER, bus.latestImpulse.value?.kind)
        assertEquals(TheaterDeckSide.LEFT, bus.latestImpulse.value?.side)

        bus.recordKeySpec(KeySpec(label = "^C", action = "CTRL_CHAR:c"), normalizedX = 0.25f)
        assertEquals(TheaterKeyImpulseKind.INTERRUPT_PARRY, bus.latestImpulse.value?.kind)
        assertEquals(TheaterDeckSide.LEFT, bus.latestImpulse.value?.side)

        bus.recordKeySpec(KeySpec(label = "Esc", action = "SPECIAL:ESCAPE"))
        assertEquals(TheaterKeyImpulseKind.INTERRUPT_PARRY, bus.latestImpulse.value?.kind)

        bus.recordKeySpec(KeySpec(label = "Fn", action = "TOGGLE_FN"))
        assertEquals(TheaterKeyImpulseKind.LAYER_SHIFT, bus.latestImpulse.value?.kind)

        bus.recordKeySpec(KeySpec(label = "A", action = "CHAR:a"), normalizedX = 0.1f)
        assertEquals(TheaterKeyImpulseKind.TAP_STRIKE, bus.latestImpulse.value?.kind)
        assertEquals(TheaterDeckSide.LEFT, bus.latestImpulse.value?.side)

        bus.recordKeySpec(KeySpec(label = "L", action = "CHAR:l"), normalizedX = 0.9f)
        assertEquals(TheaterDeckSide.RIGHT, bus.latestImpulse.value?.side)

        bus.recordControlBytes(byteArrayOf(0x03))
        assertEquals(TheaterKeyImpulseKind.INTERRUPT_PARRY, bus.latestImpulse.value?.kind)

        bus.recordControlBytes(byteArrayOf(0x1B))
        assertEquals(TheaterKeyImpulseKind.INTERRUPT_PARRY, bus.latestImpulse.value?.kind)

        bus.recordControlBytes(byteArrayOf(0x0D))
        assertEquals(TheaterKeyImpulseKind.HEAVY_ENTER, bus.latestImpulse.value?.kind)
    }

    @Test
    fun `classifyTerminalRowTone detects ansi red green and plain text on TerminalEmulator`() {
        assertEquals(TerminalPaletteId.GRUVBOX_DARK, TerminalPaletteRegistry.defaultSpec.id)

        val errorTerm = TerminalEmulator(initialCols = 40, initialRows = 6)
        errorTerm.processText("\u001b[31mERROR: build failed\u001b[0m")
        assertEquals(TerminalToneHint.ERROR_SURGE, classifyTerminalRowTone(errorTerm))

        val successTerm = TerminalEmulator(initialCols = 40, initialRows = 6)
        successTerm.processText("\u001b[32mPASS ok\u001b[0m")
        assertEquals(TerminalToneHint.SUCCESS_SURGE, classifyTerminalRowTone(successTerm))

        val yellowTerm = TerminalEmulator(initialCols = 40, initialRows = 6)
        yellowTerm.processText("\u001b[33mWARN: retry scheduled\u001b[0m")
        assertEquals(TerminalToneHint.NEUTRAL, classifyTerminalRowTone(yellowTerm))

        val cyanTerm = TerminalEmulator(initialCols = 40, initialRows = 6)
        cyanTerm.processText("\u001b[36mINFO: stream active\u001b[0m")
        assertEquals(TerminalToneHint.NEUTRAL, classifyTerminalRowTone(cyanTerm))

        val neutralTerm = TerminalEmulator(initialCols = 40, initialRows = 6)
        neutralTerm.processText("plain status line")
        assertEquals(TerminalToneHint.NEUTRAL, classifyTerminalRowTone(neutralTerm))
    }

    @Test
    fun `signature specials isolate by matchup and clear when incompatible matchup selected`() {
        val evolution = BattleStageEvolution(seed = 101L)
        val sim = EmergentBoutSimulator(seed = 101L)
        val superBout = sim.snapshot().copy(
            heroA = sim.snapshot().heroA.copy(action = EmergentActionKind.SUPER_BLITZ)
        )

        evolution.setMatchup(TheaterMatchup.GUAN_YU_VS_QIN_QIONG)
        var guanState = evolution.step(0.05f, tempo(BattleIntensity.CLIMAX), superBout)
        assertTrue(
            guanState.signatureSpecial == SignatureSpecialKind.GREEN_DRAGON_WAVE ||
                guanState.signatureSpecial == SignatureSpecialKind.GOLDEN_MACE_THUNDER
        )

        evolution.setMatchup(TheaterMatchup.WUKONG_VS_SUPERMAN)
        assertEquals(SignatureSpecialKind.NONE, evolution.currentStageState().signatureSpecial)

        // Advance cooldown then re-trigger Wukong vs Superman special
        repeat(60) {
            guanState = evolution.step(0.05f, tempo(BattleIntensity.STANDOFF), sim.snapshot())
        }
        val dcState = evolution.step(0.05f, tempo(BattleIntensity.CLIMAX), superBout)
        assertTrue(
            dcState.signatureSpecial == SignatureSpecialKind.PHANTOM_CLONE_RUSH ||
                dcState.signatureSpecial == SignatureSpecialKind.ORBITAL_HEAT_SWEEP
        )
    }

    @Test
    fun `deterministic stepping triggers rare easter egg within finite bounds`() {
        val evolution = BattleStageEvolution(seed = 777L)
        val baseBout = EmergentBoutSimulator(seed = 777L).snapshot()
        var triggeredKind: RareEasterEggKind? = null

        for (stepIdx in 0 until 320) {
            val state = evolution.step(0.5f, tempo(BattleIntensity.STANDOFF), baseBout)
            assertTrue(state.easterEggProgress in 0f..1f)
            assertTrue(state.easterEggProgress.isFinite())
            if (state.easterEgg != RareEasterEggKind.NONE && triggeredKind == null) {
                triggeredKind = state.easterEgg
            }
        }
        assertNotNull("Expected deterministic rare easter egg within 160s sim window", triggeredKind)
    }

    @Test
    fun `coordinator wakes standoff on heavy enter or parry without changing combo count or gating`() {
        val coordinator = BattleFrameCoordinator(seed = 2026L)
        var published = coordinator.initialState(nowMs = 1_000L)
        coordinator.onActivate(nowMs = 1_000L)

        val first = coordinator.onFrame(1_000_000_000L, 1_000L, published)
        assertTrue(first.published)
        published = first.state
        assertEquals(0, published.snapshot.comboCount)

        assertFalse(
            coordinator.recordKeyImpulse(
                TheaterKeyImpulse(seq = 1L, side = TheaterDeckSide.LEFT, kind = TheaterKeyImpulseKind.TAP_STRIKE)
            )
        )
        assertTrue(
            coordinator.recordKeyImpulse(
                TheaterKeyImpulse(seq = 2L, side = TheaterDeckSide.RIGHT, kind = TheaterKeyImpulseKind.HEAVY_ENTER)
            )
        )

        // Gated vsync at +8ms still returns identical published state
        val gated = coordinator.onFrame(1_008_000_000L, 1_008L, published)
        assertFalse(gated.published)
        assertEquals(published, gated.state)

        // Granted STANDOFF frame after 40ms reflects stage buildup while terminal comboCount stays 0
        val afterEnter = coordinator.onFrame(1_045_000_000L, 1_045L, published)
        assertTrue(afterEnter.published)
        assertEquals(0, afterEnter.state.snapshot.comboCount)
        assertTrue(afterEnter.state.stage.postureBalance > 0f)
        assertTrue(afterEnter.state.stage.aiWaitCharge > 0f)

        assertTrue(
            coordinator.recordKeyImpulse(
                TheaterKeyImpulse(seq = 3L, side = TheaterDeckSide.LEFT, kind = TheaterKeyImpulseKind.INTERRUPT_PARRY)
            )
        )
        val afterParry = coordinator.onFrame(1_090_000_000L, 1_090L, afterEnter.state)
        assertTrue(afterParry.published)
        assertEquals(0, afterParry.state.snapshot.comboCount)
        assertTrue(afterParry.state.stage.parryFlashProgress > 0f)
    }

    @Test
    fun `signal bus preserves synchronous multi-key bursts without conflation`() = runBlocking {
        val bus = TheaterSignalBus()
        val captured = mutableListOf<TheaterKeyImpulse>()
        val collectorJob = launch(start = CoroutineStart.UNDISPATCHED) {
            bus.impulses.take(3).toList(captured)
        }

        bus.recordKeySpec(KeySpec(label = "Enter", action = "ENTER"), normalizedX = 0.85f)
        bus.recordKeySpec(KeySpec(label = "^C", action = "CTRL_CHAR:c"), normalizedX = 0.15f)
        bus.recordKeySpec(KeySpec(label = "Space", action = "SPACE"), normalizedX = 0.65f)
        collectorJob.join()

        assertEquals(
            listOf(
                TheaterKeyImpulseKind.HEAVY_ENTER,
                TheaterKeyImpulseKind.INTERRUPT_PARRY,
                TheaterKeyImpulseKind.TAP_STRIKE
            ),
            captured.map { it.kind }
        )
    }

    @Test
    fun `input-driven posture saturation triggers ko before neutral decay`() {
        val evolution = BattleStageEvolution(seed = 88L)
        val neutralBout = EmergentBoutSimulator(seed = 88L).snapshot()

        repeat(24) { idx ->
            evolution.recordKeyImpulse(
                TheaterKeyImpulse(
                    seq = idx + 1L,
                    side = TheaterDeckSide.LEFT,
                    kind = TheaterKeyImpulseKind.TAP_STRIKE
                )
            )
        }
        assertEquals(1f, evolution.currentStageState().postureBalance, 1e-5f)

        // Next step in NEUTRAL/STANDOFF must trigger K.O. instead of silently decaying to 0.9984f
        val koState = evolution.step(
            deltaSec = 0.04f,
            snapshot = tempo(BattleIntensity.STANDOFF, combo = 0),
            bout = neutralBout
        )
        assertTrue(koState.koFlashProgress > 0f)
        assertEquals(1, koState.koWinnerSide)
    }
}
