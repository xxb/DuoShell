/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import dev.duoshell.app.settings.TheaterMatchup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MagicalStarAndLofiStudyTheaterTest {
    private fun makeTempo(intensity: BattleIntensity): BattleTempoSnapshot = BattleTempoSnapshot(
        intensity = intensity,
        updatesInWindow = if (intensity == BattleIntensity.CLIMAX) 6 else 1,
        comboCount = 2,
        boostRemainingMs = 0L,
        finisherRemainingMs = 0L,
        tempoMultiplier = 1f
    )

    @Test
    fun `magical star charges zodiac runes triggers release bloom and preserves tone moods`() {
        val sim = MagicalStarSimulator(seed = 808L)
        repeat(OUTER_RUNE_COUNT - 1) { i ->
            sim.recordKeyImpulse(
                TheaterKeyImpulse(
                    seq = i.toLong(),
                    side = if (i % 2 == 0) TheaterDeckSide.LEFT else TheaterDeckSide.RIGHT,
                    kind = TheaterKeyImpulseKind.TAP_STRIKE
                )
            )
        }
        assertEquals(OUTER_RUNE_COUNT - 1, sim.currentSnapshot().chargedRunes)
        assertEquals(0, sim.currentSnapshot().releasesCount)

        // 8th rune triggers automatic "Release!" blossom burst and resets rune mask
        sim.recordKeyImpulse(
            TheaterKeyImpulse(seq = 99L, side = TheaterDeckSide.RIGHT, kind = TheaterKeyImpulseKind.TAP_STRIKE)
        )
        val released = sim.currentSnapshot()
        assertEquals(1, released.releasesCount)
        assertEquals(0, released.chargedRunes)
        assertTrue(released.releasePulseProgress > 0.9f)
        assertTrue(released.blossoms.isNotEmpty())

        // Enforce fixed capacity on burst
        repeat(80) {
            sim.recordKeyImpulse(
                TheaterKeyImpulse(seq = 200L + it, side = TheaterDeckSide.LEFT, kind = TheaterKeyImpulseKind.TAP_STRIKE)
            )
        }
        assertTrue(sim.currentSnapshot().sparkles.size <= MAX_MAGIC_SPARKLES)
        assertTrue(sim.currentSnapshot().blossoms.size <= MAX_SAKURA_BLOSSOMS)

        // Production tone -> terminal update -> tap preserves CARD_BLESSED & SHIELD_WARD
        sim.recordTerminalTone(TerminalToneHint.SUCCESS_SURGE)
        sim.recordTerminalUpdate()
        assertEquals(MagicalStarMood.CARD_BLESSED, sim.currentSnapshot().mood)
        sim.recordKeyImpulse(
            TheaterKeyImpulse(seq = 500L, side = TheaterDeckSide.LEFT, kind = TheaterKeyImpulseKind.TAP_STRIKE)
        )
        assertEquals(MagicalStarMood.CARD_BLESSED, sim.currentSnapshot().mood)

        sim.recordTerminalTone(TerminalToneHint.ERROR_SURGE)
        sim.recordTerminalUpdate()
        assertEquals(MagicalStarMood.SHIELD_WARD, sim.currentSnapshot().mood)
    }

    @Test
    fun `lofi rainy study flips pages sips tea caps notes and preserves moon and ahoge tones`() {
        val sim = LofiStudySimulator(seed = 909L)
        val initialPen = sim.currentSnapshot().penProgress

        sim.recordKeyImpulse(
            TheaterKeyImpulse(seq = 1L, side = TheaterDeckSide.LEFT, kind = TheaterKeyImpulseKind.TAP_STRIKE)
        )
        assertTrue(sim.currentSnapshot().penProgress != initialPen)
        assertEquals(1, sim.currentSnapshot().notesFloated)

        sim.recordKeyImpulse(
            TheaterKeyImpulse(seq = 2L, side = TheaterDeckSide.LEFT, kind = TheaterKeyImpulseKind.LAYER_SHIFT)
        )
        assertEquals(1, sim.currentSnapshot().pagesTurned)
        assertTrue(sim.currentSnapshot().pageFlipProgress > 0.9f)

        sim.recordKeyImpulse(
            TheaterKeyImpulse(seq = 3L, side = TheaterDeckSide.RIGHT, kind = TheaterKeyImpulseKind.HEAVY_ENTER)
        )
        assertEquals(1, sim.currentSnapshot().teaSips)
        assertEquals(LofiStudyMood.TEA_SIPPING, sim.currentSnapshot().mood)

        repeat(40) {
            sim.recordKeyImpulse(
                TheaterKeyImpulse(seq = 50L + it, side = TheaterDeckSide.RIGHT, kind = TheaterKeyImpulseKind.TAP_STRIKE)
            )
        }
        assertTrue(sim.currentSnapshot().musicNotes.size <= MAX_MUSIC_NOTES)

        // Production tone -> terminal update sequence preserves STARRY_STRETCH and QUIZZICAL_AHOGE
        sim.recordTerminalTone(TerminalToneHint.SUCCESS_SURGE)
        sim.recordTerminalUpdate()
        assertEquals(LofiStudyMood.STARRY_STRETCH, sim.currentSnapshot().mood)
        assertTrue(sim.currentSnapshot().moonClearProgress > 0.9f)

        sim.recordTerminalTone(TerminalToneHint.ERROR_SURGE)
        sim.recordTerminalUpdate()
        assertEquals(LofiStudyMood.QUIZZICAL_AHOGE, sim.currentSnapshot().mood)
        assertTrue(sim.currentSnapshot().ahogeAlertProgress > 0.9f)

        val rainySnap = sim.step(0.05f, makeTempo(BattleIntensity.CLIMAX))
        assertTrue(rainySnap.rainStreaks.size <= MAX_RAIN_STREAKS)
    }

    @Test
    fun `BattleFrameCoordinator wakes STANDOFF on key tap and lazily steps magical star and lofi`() {
        val coordinator = BattleFrameCoordinator(seed = 1010L)
        var nowMs = 4_000L
        var frameNanos = 400_000_000L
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

        advanceOneFrame(TheaterMatchup.MAGICAL_STAR_CIRCLE)
        assertTrue(
            coordinator.recordKeyImpulse(
                TheaterKeyImpulse(seq = 1L, side = TheaterDeckSide.LEFT, kind = TheaterKeyImpulseKind.TAP_STRIKE)
            )
        )
        val lofiBeforeMagic = state.cartridge.lofiStudy
        advanceOneFrame(TheaterMatchup.MAGICAL_STAR_CIRCLE)
        assertEquals(lofiBeforeMagic, state.cartridge.lofiStudy)
        assertEquals(1, state.cartridge.magicalStar.runesChargedTotal)

        coordinator.setActiveMatchup(TheaterMatchup.LOFI_RAINY_STUDY)
        assertTrue(
            coordinator.recordKeyImpulse(
                TheaterKeyImpulse(seq = 2L, side = TheaterDeckSide.RIGHT, kind = TheaterKeyImpulseKind.TAP_STRIKE)
            )
        )
        val magicBeforeLofi = state.cartridge.magicalStar
        advanceOneFrame(TheaterMatchup.LOFI_RAINY_STUDY)
        assertEquals(magicBeforeLofi, state.cartridge.magicalStar)
        assertEquals(1, state.cartridge.lofiStudy.notesFloated)
    }
}
