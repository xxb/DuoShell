/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.TheaterMatchup
import dev.duoshell.app.settings.TheaterRotationMode
import dev.duoshell.app.settings.sanitizeTheaterRotationSeconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TheaterAutoRotationTest {
    @Test
    fun `rotation pools filter cozy anime vs cyber arcade and cycle cleanly`() {
        val cozyPool = TheaterRotationMode.COZY_ANIME.pool()
        assertTrue(cozyPool.isNotEmpty())
        assertTrue(cozyPool.all { it.isCozyAnime })
        assertTrue(TheaterMatchup.GHIBLI_MEADOW_TRAIN in cozyPool)
        assertTrue(TheaterMatchup.CALCIFER_COZY_HEARTH in cozyPool)
        assertTrue(TheaterMatchup.MAGICAL_STAR_CIRCLE in cozyPool)
        assertTrue(TheaterMatchup.LOFI_RAINY_STUDY in cozyPool)
        assertTrue(TheaterMatchup.SKY_SAKURA_ISLAND in cozyPool)
        assertTrue(TheaterMatchup.SKETCH_PHYSICS_SANDBOX in cozyPool)

        val cyberPool = TheaterRotationMode.CYBER_ARCADE.pool()
        assertTrue(cyberPool.isNotEmpty())
        assertTrue(cyberPool.all { it.styleGroup == dev.duoshell.app.settings.TheaterStyleGroup.CYBER_ARCADE })
        assertTrue(cyberPool.none { it.isCozyAnime })
        assertTrue(cyberPool.none { it.isEinkInk })
        assertTrue(TheaterMatchup.GUAN_YU_VS_QIN_QIONG in cyberPool)

        val einkPool = TheaterRotationMode.EINK_INK.pool()
        assertEquals(
            listOf(
                TheaterMatchup.EINK_POETRY_SCROLL,
                TheaterMatchup.EINK_ZEN_BAMBOO,
                TheaterMatchup.EINK_FLIP_HOURGLASS,
                TheaterMatchup.EINK_BONSAI_GROWTH
            ),
            einkPool
        )
        assertTrue(einkPool.all { it.isEinkInk })
        assertEquals(
            TheaterMatchup.EINK_POETRY_SCROLL,
            TheaterRotationMode.EINK_INK.nextInPool(TheaterMatchup.GUAN_YU_VS_QIN_QIONG)
        )
        assertEquals(
            TheaterMatchup.EINK_ZEN_BAMBOO,
            TheaterRotationMode.EINK_INK.nextInPool(TheaterMatchup.EINK_POETRY_SCROLL)
        )
        assertEquals(
            TheaterMatchup.EINK_FLIP_HOURGLASS,
            TheaterRotationMode.EINK_INK.nextInPool(TheaterMatchup.EINK_ZEN_BAMBOO)
        )
        assertEquals(
            TheaterMatchup.EINK_BONSAI_GROWTH,
            TheaterRotationMode.EINK_INK.nextInPool(TheaterMatchup.EINK_FLIP_HOURGLASS)
        )
        assertEquals(
            TheaterMatchup.EINK_POETRY_SCROLL,
            TheaterRotationMode.EINK_INK.nextInPool(TheaterMatchup.EINK_BONSAI_GROWTH)
        )

        assertEquals(TheaterMatchup.entries.size, TheaterRotationMode.ALL.pool().size)
        assertEquals(
            TheaterMatchup.GHIBLI_MEADOW_TRAIN,
            TheaterRotationMode.COZY_ANIME.nextInPool(TheaterMatchup.GUAN_YU_VS_QIN_QIONG)
        )
        assertEquals(
            TheaterMatchup.CALCIFER_COZY_HEARTH,
            TheaterRotationMode.COZY_ANIME.nextInPool(TheaterMatchup.GHIBLI_MEADOW_TRAIN)
        )
        assertEquals(
            TheaterMatchup.MAGICAL_STAR_CIRCLE,
            TheaterRotationMode.COZY_ANIME.nextInPool(TheaterMatchup.CALCIFER_COZY_HEARTH)
        )
        assertEquals(
            TheaterMatchup.LOFI_RAINY_STUDY,
            TheaterRotationMode.COZY_ANIME.nextInPool(TheaterMatchup.MAGICAL_STAR_CIRCLE)
        )
        assertEquals(
            TheaterMatchup.SKY_SAKURA_ISLAND,
            TheaterRotationMode.COZY_ANIME.nextInPool(TheaterMatchup.LOFI_RAINY_STUDY)
        )
        assertEquals(
            TheaterMatchup.SKETCH_PHYSICS_SANDBOX,
            TheaterRotationMode.COZY_ANIME.nextInPool(TheaterMatchup.SKY_SAKURA_ISLAND)
        )
        assertEquals(
            TheaterMatchup.GHIBLI_MEADOW_TRAIN,
            TheaterRotationMode.COZY_ANIME.nextInPool(TheaterMatchup.SKETCH_PHYSICS_SANDBOX)
        )

        assertEquals(90, sanitizeTheaterRotationSeconds(5))
        assertEquals(45, sanitizeTheaterRotationSeconds(45))
        assertEquals(90, sanitizeTheaterRotationSeconds(900))
    }

    @Test
    fun `auto rotator respects OFF mode and pauses cleanly across deactivation`() {
        val rotator = TheaterAutoRotator(TheaterMatchup.GUAN_YU_VS_QIN_QIONG)
        rotator.syncConfig(TheaterMatchup.GUAN_YU_VS_QIN_QIONG, TheaterRotationMode.OFF)
        rotator.onActivate(1_000L)
        for (i in 1..400) {
            val (m, veil) = rotator.onFrameStep(
                nowMs = 1_000L + i * 250L,
                mode = TheaterRotationMode.OFF,
                intervalSeconds = 45,
                isHighMoment = false
            )
            assertEquals(TheaterMatchup.GUAN_YU_VS_QIN_QIONG, m)
            assertEquals(0f, veil, 0.0001f)
        }

        // Switch to ALL with 15s interval and advance 10s, then deactivate for 1 hour -> must not skip ahead
        rotator.syncConfig(TheaterMatchup.GUAN_YU_VS_QIN_QIONG, TheaterRotationMode.ALL)
        var t = 200_000L
        rotator.onActivate(t)
        repeat(50) {
            t += 200L
            val (m, _) = rotator.onFrameStep(t, TheaterRotationMode.ALL, 15, isHighMoment = false)
            assertEquals(TheaterMatchup.GUAN_YU_VS_QIN_QIONG, m)
        }
        rotator.onDeactivate()
        t += 3_600_000L
        rotator.onActivate(t)
        val (resumed, _) = rotator.onFrameStep(t, TheaterRotationMode.ALL, 15, isHighMoment = false)
        assertEquals(TheaterMatchup.GUAN_YU_VS_QIN_QIONG, resumed)
    }

    @Test
    fun `climax guard defers switch during high moment up to grace limit then triggers crossfade veil`() {
        val rotator = TheaterAutoRotator(TheaterMatchup.GHIBLI_MEADOW_TRAIN)
        rotator.syncConfig(TheaterMatchup.GHIBLI_MEADOW_TRAIN, TheaterRotationMode.COZY_ANIME)
        var t = 10_000L
        rotator.onActivate(t)

        // Advance to 16s with climax active: must defer until Climax ends or 8s grace expires
        repeat(80) {
            t += 200L
            val (m, _) = rotator.onFrameStep(t, TheaterRotationMode.COZY_ANIME, 15, isHighMoment = true)
            assertEquals(TheaterMatchup.GHIBLI_MEADOW_TRAIN, m)
        }

        // Once high moment ends during grace window, switch immediately with veil = 1f
        t += 200L
        val (switched, veilStart) = rotator.onFrameStep(t, TheaterRotationMode.COZY_ANIME, 15, isHighMoment = false)
        assertEquals(TheaterMatchup.CALCIFER_COZY_HEARTH, switched)
        assertEquals(1f, veilStart, 0.0001f)

        // Veil decays to 0 over 0.60s
        repeat(4) {
            t += 200L
            rotator.onFrameStep(t, TheaterRotationMode.COZY_ANIME, 15, isHighMoment = false)
        }
        assertEquals(0f, rotator.veilProgress, 0.0001f)

        // Verify Climax Guard hard limit switches after MAX_CLIMAX_GUARD_SEC even if climax persists
        var stuckTime = t
        var rotatedByGraceCap = false
        repeat(150) {
            stuckTime += 200L
            val (m, _) = rotator.onFrameStep(stuckTime, TheaterRotationMode.COZY_ANIME, 15, isHighMoment = true)
            if (m != TheaterMatchup.CALCIFER_COZY_HEARTH) {
                rotatedByGraceCap = true
            }
        }
        assertTrue("Climax guard should expire after max grace period", rotatedByGraceCap)
    }

    @Test
    fun `selecting COZY_ANIME aligns out-of-pool matchup immediately and detects high moments`() {
        val rotator = TheaterAutoRotator(TheaterMatchup.GUAN_YU_VS_QIN_QIONG)
        val aligned = rotator.syncConfig(TheaterMatchup.GUAN_YU_VS_QIN_QIONG, TheaterRotationMode.COZY_ANIME)
        assertTrue(aligned.isCozyAnime)

        val standOffState = BattlePublishState(
            snapshot = BattleTempoSnapshot(BattleIntensity.STANDOFF, 0, 0, 0L, 0L, 0.72f),
            bout = EmergentBoutSimulator().snapshot()
        )
        assertFalse(isTheaterHighMoment(TheaterMatchup.GHIBLI_MEADOW_TRAIN, standOffState))

        val climaxState = standOffState.copy(
            snapshot = standOffState.snapshot.copy(intensity = BattleIntensity.CLIMAX)
        )
        assertTrue(isTheaterHighMoment(TheaterMatchup.GHIBLI_MEADOW_TRAIN, climaxState))

        val alignedEink = rotator.syncConfig(TheaterMatchup.GUAN_YU_VS_QIN_QIONG, TheaterRotationMode.EINK_INK)
        assertEquals(TheaterMatchup.EINK_POETRY_SCROLL, alignedEink)
        assertTrue(alignedEink.isEinkInk)
        assertFalse(isTheaterHighMoment(TheaterMatchup.EINK_POETRY_SCROLL, climaxState))
        assertFalse(isTheaterHighMoment(TheaterMatchup.EINK_ZEN_BAMBOO, climaxState))
        assertFalse(isTheaterHighMoment(TheaterMatchup.EINK_FLIP_HOURGLASS, climaxState))
        assertFalse(isTheaterHighMoment(TheaterMatchup.EINK_BONSAI_GROWTH, climaxState))
    }

    @Test
    fun `disabling active rotation pins live displayed matchup in settings and clears on owner dispose`() {
        val bus = TheaterSignalBus()
        val ownerA = Any()
        val ownerB = Any()
        bus.reportDisplayedMatchup(ownerA, TheaterMatchup.CALCIFER_COZY_HEARTH)
        assertEquals(TheaterMatchup.CALCIFER_COZY_HEARTH, bus.displayedMatchup.value)

        // Disposing ownerA falls back to surviving ownerB instead of clearing to null
        bus.reportDisplayedMatchup(ownerB, TheaterMatchup.GHIBLI_MEADOW_TRAIN)
        bus.reportDisplayedMatchup(ownerA, TheaterMatchup.CALCIFER_COZY_HEARTH)
        bus.clearDisplayedMatchup(ownerA)
        assertEquals(TheaterMatchup.GHIBLI_MEADOW_TRAIN, bus.displayedMatchup.value)

        // Switching owners & disposing stale owner must not clear newer owner's matchup
        bus.reportDisplayedMatchup(ownerB, TheaterMatchup.GHIBLI_MEADOW_TRAIN)
        bus.clearDisplayedMatchup(ownerA)
        assertEquals(TheaterMatchup.GHIBLI_MEADOW_TRAIN, bus.displayedMatchup.value)

        val rotatingSettings = AppSettings.freshDefaults().copy(
            theaterMatchup = TheaterMatchup.GUAN_YU_VS_QIN_QIONG,
            theaterRotationMode = TheaterRotationMode.COZY_ANIME
        )
        assertEquals(
            TheaterMatchup.GHIBLI_MEADOW_TRAIN,
            resolveSettingsHighlightedMatchup(rotatingSettings, bus.displayedMatchup.value)
        )

        val pinned = resolveSettingsRotationSelection(
            current = rotatingSettings,
            targetMode = TheaterRotationMode.OFF,
            liveDisplayedMatchup = bus.displayedMatchup.value
        )
        assertEquals(TheaterRotationMode.OFF, pinned.theaterRotationMode)
        assertEquals(TheaterMatchup.GHIBLI_MEADOW_TRAIN, pinned.theaterMatchup)

        // Explicit panel pin overrides any other panel's last-reported matchup on the shared bus
        val explicitPin = TheaterMatchup.CALCIFER_COZY_HEARTH
        val pinnedByPanel = resolveSettingsRotationSelection(
            current = rotatingSettings,
            targetMode = TheaterRotationMode.OFF,
            liveDisplayedMatchup = explicitPin
        )
        assertEquals(TheaterMatchup.CALCIFER_COZY_HEARTH, pinnedByPanel.theaterMatchup)

        // Switching between active pools or calling when already OFF leaves saved theaterMatchup intact
        val stayOriginal = resolveSettingsRotationSelection(
            current = rotatingSettings.copy(theaterRotationMode = TheaterRotationMode.OFF),
            targetMode = TheaterRotationMode.ALL,
            liveDisplayedMatchup = TheaterMatchup.CALCIFER_COZY_HEARTH
        )
        assertEquals(TheaterMatchup.GUAN_YU_VS_QIN_QIONG, stayOriginal.theaterMatchup)
        assertEquals(TheaterRotationMode.ALL, stayOriginal.theaterRotationMode)

        bus.clearDisplayedMatchup(ownerB)
        assertNull(bus.displayedMatchup.value)
    }

    @Test
    fun `mode change resets elapsed timer for in-pool scenes and manualJumpSeq snaps back to persisted anchor`() {
        val rotator = TheaterAutoRotator(TheaterMatchup.GHIBLI_MEADOW_TRAIN)
        rotator.syncConfig(TheaterMatchup.GHIBLI_MEADOW_TRAIN, TheaterRotationMode.ALL, manualJumpSeq = 0L)
        var t = 5_000L
        rotator.onActivate(t)

        // Accumulate 14s under 15s interval (just 1s short of rotating)
        repeat(70) {
            t += 200L
            rotator.onFrameStep(t, TheaterRotationMode.ALL, intervalSeconds = 15, isHighMoment = false)
        }
        assertEquals(TheaterMatchup.GHIBLI_MEADOW_TRAIN, rotator.currentMatchup)

        // Switching ALL -> COZY_ANIME while GHIBLI is already in-pool must reset timer so 2s later does not fire
        rotator.syncConfig(TheaterMatchup.GUAN_YU_VS_QIN_QIONG, TheaterRotationMode.COZY_ANIME, manualJumpSeq = 0L)
        repeat(10) {
            t += 200L
            val (cur, _) = rotator.onFrameStep(
                t,
                TheaterRotationMode.COZY_ANIME,
                intervalSeconds = 15,
                isHighMoment = false
            )
            assertEquals(TheaterMatchup.GHIBLI_MEADOW_TRAIN, cur)
        }

        // Advance past 15s so rotator auto-switches to CALCIFER
        repeat(70) {
            t += 200L
            rotator.onFrameStep(t, TheaterRotationMode.COZY_ANIME, intervalSeconds = 15, isHighMoment = false)
        }
        assertEquals(TheaterMatchup.CALCIFER_COZY_HEARTH, rotator.currentMatchup)

        // Switching back to ALL and re-tapping the already-persisted anchor via manualJumpSeq must jump back
        val jumped = rotator.syncConfig(
            configuredMatchup = TheaterMatchup.GUAN_YU_VS_QIN_QIONG,
            mode = TheaterRotationMode.ALL,
            manualJumpSeq = 1L,
            intervalSeconds = 180
        )
        assertEquals(TheaterMatchup.GUAN_YU_VS_QIN_QIONG, jumped)

        // Accumulate 60s under 180s interval, then change interval to 45s -> timer resets cleanly
        repeat(300) {
            t += 200L
            rotator.onFrameStep(t, TheaterRotationMode.ALL, intervalSeconds = 180, isHighMoment = false)
        }
        assertEquals(TheaterMatchup.GUAN_YU_VS_QIN_QIONG, rotator.currentMatchup)
        rotator.syncConfig(
            configuredMatchup = TheaterMatchup.GUAN_YU_VS_QIN_QIONG,
            mode = TheaterRotationMode.ALL,
            manualJumpSeq = 1L,
            intervalSeconds = 45
        )
        repeat(10) {
            t += 200L
            val (cur, _) = rotator.onFrameStep(t, TheaterRotationMode.ALL, intervalSeconds = 45, isHighMoment = false)
            assertEquals(TheaterMatchup.GUAN_YU_VS_QIN_QIONG, cur)
        }
    }
}
