/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.graphics.Color
import dev.duoime.core.model.ChineseVariant
import dev.duoime.engine.lite.LiteBundledResources
import dev.duoshell.app.settings.AppLanguage
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.IdleProtectionStage
import dev.duoshell.app.settings.SettingsJson
import dev.duoshell.app.settings.TheaterMatchup
import dev.duoshell.app.settings.migrateLegacySettingsJson
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EinkTheaterTest {
    private fun activeVisibility(
        isVisible: Boolean = true,
        viewportTier: TheaterViewportTier = TheaterViewportTier.FULL_STAGE,
        protectionStage: IdleProtectionStage = IdleProtectionStage.ACTIVE,
        isLifecycleStarted: Boolean = true
    ) = TheaterPanelVisibility(
        isVisible = isVisible,
        viewportTier = viewportTier,
        protectionStage = protectionStage,
        isLifecycleStarted = isLifecycleStarted
    )

    @Test
    fun `poetry scroll reveals couplets discretely stamps seal and advances after extra steps`() {
        val sim = EinkPoetryScrollSimulator()
        val initial = sim.currentSnapshot()
        assertEquals(0, initial.poemIndex)
        assertEquals(0, initial.revealedChars)
        assertFalse(initial.isComplete)
        assertFalse(initial.sealStamped)

        // Idle step produces zero mutation (0 fps idle invariant)
        assertEquals(initial, sim.step())

        val firstPoemLen = EinkPoetryCatalog.poemAt(0).couplet.length
        sim.recordKeyImpulse(
            TheaterKeyImpulse(seq = 1L, side = TheaterDeckSide.LEFT, kind = TheaterKeyImpulseKind.TAP_STRIKE)
        )
        assertEquals(2, sim.currentSnapshot().revealedChars)
        assertEquals(1, sim.currentSnapshot().rippleStep)

        sim.recordKeyImpulse(
            TheaterKeyImpulse(seq = 2L, side = TheaterDeckSide.RIGHT, kind = TheaterKeyImpulseKind.LAYER_SHIFT)
        )
        assertEquals(4, sim.currentSnapshot().revealedChars)

        sim.recordTerminalUpdate()
        assertEquals(6, sim.currentSnapshot().revealedChars)

        // Heavy enter reveals +6 chars and completes poem 0 (12 chars) with seal stamp
        sim.recordKeyImpulse(
            TheaterKeyImpulse(seq = 3L, side = TheaterDeckSide.RIGHT, kind = TheaterKeyImpulseKind.HEAVY_ENTER)
        )
        val completed = sim.currentSnapshot()
        assertEquals(firstPoemLen, completed.revealedChars)
        assertTrue(completed.isComplete)
        assertTrue(completed.sealStamped)

        // 4 extra small steps keep poem 0 displayed; 5th extra step advances to poem 1
        repeat(EINK_POETRY_ADVANCE_EXTRA_STEPS - 1) {
            sim.recordKeyImpulse(
                TheaterKeyImpulse(seq = 10L + it, side = TheaterDeckSide.LEFT, kind = TheaterKeyImpulseKind.TAP_STRIKE)
            )
            assertEquals(0, sim.currentSnapshot().poemIndex)
            assertTrue(sim.currentSnapshot().isComplete)
        }
        sim.recordTerminalUpdate()
        val advanced = sim.currentSnapshot()
        assertEquals(1, advanced.poemIndex)
        assertEquals(0, advanced.revealedChars)
        assertFalse(advanced.isComplete)
        assertFalse(advanced.sealStamped)

        // Parry reveals full poem + seal immediately, and second parry advances to poem 2
        sim.recordKeyImpulse(
            TheaterKeyImpulse(seq = 20L, side = TheaterDeckSide.LEFT, kind = TheaterKeyImpulseKind.INTERRUPT_PARRY)
        )
        assertEquals(1, sim.currentSnapshot().poemIndex)
        assertEquals(EinkPoetryCatalog.poemAt(1).couplet.length, sim.currentSnapshot().revealedChars)
        assertTrue(sim.currentSnapshot().isComplete)
        assertTrue(sim.currentSnapshot().sealStamped)

        sim.triggerTapBoost()
        assertEquals(2, sim.currentSnapshot().poemIndex)
        assertEquals(0, sim.currentSnapshot().revealedChars)
        assertFalse(sim.currentSnapshot().isComplete)

        // Heavy enter when complete also advances cleanly
        sim.triggerTapBoost()
        assertTrue(sim.currentSnapshot().isComplete)
        sim.recordKeyImpulse(
            TheaterKeyImpulse(seq = 21L, side = TheaterDeckSide.RIGHT, kind = TheaterKeyImpulseKind.HEAVY_ENTER)
        )
        assertEquals(3, sim.currentSnapshot().poemIndex)
        assertEquals(0, sim.currentSnapshot().revealedChars)
    }

    @Test
    fun `poetry catalog supports traditional conversion english fallback and legacy migration`() {
        assertTrue(EinkPoetryCatalog.size in 20..24)
        val hanRegex = Regex("[\\u4e00-\\u9fff]")
        EinkPoetryCatalog.entries.forEach { entry ->
            assertTrue(entry.couplet.isNotBlank())
            assertTrue(entry.poet.isNotBlank())
            assertEquals(1, entry.seal.length)
            assertTrue(entry.englishCouplet.isNotBlank())
            assertTrue(entry.englishPoet.isNotBlank())
            assertFalse(hanRegex.containsMatchIn(entry.englishCouplet))
            assertFalse(hanRegex.containsMatchIn(entry.englishPoet))
        }

        val fullConverter = LiteBundledResources.defaultBundle().chineseConverter

        val simp = EinkPoetryCatalog.resolveDisplayPoem(0, AppLanguage.ZH_CN, ChineseVariant.SIMPLIFIED, fullConverter)
        assertEquals("孤舟蓑笠翁，独钓寒江雪。", simp.couplet)
        assertEquals("柳宗元", simp.poet)
        assertEquals("雪", simp.seal)
        assertFalse(simp.isTraditional)

        val tradByLang = EinkPoetryCatalog.resolveDisplayPoem(
            0,
            AppLanguage.ZH_TW,
            ChineseVariant.SIMPLIFIED,
            fullConverter
        )
        assertEquals("孤舟蓑笠翁，獨釣寒江雪。", tradByLang.couplet)
        assertTrue(tradByLang.isTraditional)

        val tradByVariant = EinkPoetryCatalog.resolveDisplayPoem(
            1,
            AppLanguage.ZH_CN,
            ChineseVariant.TRADITIONAL
        )
        assertEquals("行到水窮處，坐看雲起時。", tradByVariant.couplet)
        assertEquals("王維", tradByVariant.poet)
        assertEquals("禪", tradByVariant.seal)

        val englishPoem = EinkPoetryCatalog.resolveDisplayPoem(0, AppLanguage.EN, ChineseVariant.SIMPLIFIED)
        assertTrue(englishPoem.isEnglish)
        assertFalse(hanRegex.containsMatchIn(englishPoem.couplet))
        assertEquals("Liu Zongyuan", englishPoem.poet)

        val legacyJson = """{"primaryBayModule":"THEATER","theaterMatchup":"EINK_PIXEL_CAT"}"""
        val migrated = migrateLegacySettingsJson(legacyJson)
        val decoded = SettingsJson.decodeFromString<AppSettings>(migrated)
        assertEquals(TheaterMatchup.EINK_ZEN_BAMBOO, decoded.theaterMatchup)
    }

    @Test
    fun `zen bamboo advances sway leaves and sand ripples discretely and calms on parry`() {
        val sim = EinkZenBambooSimulator()
        val initial = sim.currentSnapshot()
        assertEquals(0, initial.swayStep)
        assertEquals(0, initial.ripplePhase)
        assertEquals(initial, sim.step())

        sim.recordKeyImpulse(
            TheaterKeyImpulse(seq = 1L, side = TheaterDeckSide.LEFT, kind = TheaterKeyImpulseKind.TAP_STRIKE)
        )
        assertEquals(1, sim.currentSnapshot().ripplePhase)
        assertEquals(1, sim.currentSnapshot().stepCount)

        sim.recordKeyImpulse(
            TheaterKeyImpulse(seq = 2L, side = TheaterDeckSide.RIGHT, kind = TheaterKeyImpulseKind.HEAVY_ENTER)
        )
        val gust = sim.currentSnapshot()
        assertTrue(gust.windGust)
        assertTrue(gust.swayStep > 0)
        assertTrue(gust.leafDensityTier >= 2)

        sim.recordKeyImpulse(
            TheaterKeyImpulse(seq = 3L, side = TheaterDeckSide.LEFT, kind = TheaterKeyImpulseKind.INTERRUPT_PARRY)
        )
        val calmed = sim.currentSnapshot()
        assertFalse(calmed.windGust)
        assertEquals(0, calmed.swayStep)
        assertEquals(0, calmed.ripplePhase)

        sim.triggerTapBoost()
        assertTrue(sim.currentSnapshot().windGust)
        assertEquals(4, sim.currentSnapshot().leafDensityTier)
    }

    @Test
    fun `flip hourglass updates digits strictly on minute boundaries and flips sand cycles`() {
        val sim = EinkFlipHourglassSimulator()
        assertFalse(sim.syncWallClock(12, 0))
        assertTrue(sim.syncWallClock(14, 37))
        assertEquals(14, sim.currentSnapshot().hour)
        assertEquals(37, sim.currentSnapshot().minute)
        assertEquals(1, sim.currentSnapshot().minuteChangeCount)

        // Same minute does not emit redundant state change
        assertFalse(sim.syncWallClock(14, 37))
        assertEquals(1, sim.currentSnapshot().minuteChangeCount)

        // Advance sand through full 8 ticks and trigger flip on tick 9
        repeat(MAX_EINK_HOURGLASS_TICKS) { idx ->
            sim.recordTerminalUpdate()
            assertEquals(idx + 1, sim.currentSnapshot().sandTicks)
            assertFalse(sim.currentSnapshot().hourglassFlipped)
        }
        sim.recordKeyImpulse(
            TheaterKeyImpulse(seq = 10L, side = TheaterDeckSide.LEFT, kind = TheaterKeyImpulseKind.TAP_STRIKE)
        )
        val flipped = sim.currentSnapshot()
        assertEquals(0, flipped.sandTicks)
        assertTrue(flipped.hourglassFlipped)
        assertEquals(1, flipped.flipCycleCount)

        sim.recordTerminalTone(TerminalToneHint.SUCCESS_SURGE)
        assertEquals(2, sim.currentSnapshot().sandTicks)
        sim.recordTerminalTone(TerminalToneHint.ERROR_SURGE)
        assertEquals(0, sim.currentSnapshot().sandTicks)
    }

    @Test
    fun `bonsai grows across all five discrete stages and wraps harvest cycles cleanly`() {
        val sim = EinkBonsaiGrowthSimulator()
        assertEquals(EinkBonsaiStage.SEED, sim.currentSnapshot().stage)
        assertEquals(0, sim.currentSnapshot().harvestCycles)

        val expectedStages = listOf(
            EinkBonsaiStage.SPROUT,
            EinkBonsaiStage.BRANCHES,
            EinkBonsaiStage.FOLIAGE,
            EinkBonsaiStage.BLOSSOM_FRUIT
        )
        for (expected in expectedStages) {
            repeat(EINK_BONSAI_STAGE_THRESHOLD) {
                sim.recordTerminalUpdate()
            }
            assertEquals(expected, sim.currentSnapshot().stage)
            assertEquals(0, sim.currentSnapshot().stageProgress)
        }

        // Two heavy impulses (2 * 2 = 4 ticks) finish BLOSSOM_FRUIT and start cycle 1 at SEED
        sim.triggerTapBoost()
        sim.recordKeyImpulse(
            TheaterKeyImpulse(seq = 1L, side = TheaterDeckSide.RIGHT, kind = TheaterKeyImpulseKind.HEAVY_ENTER)
        )
        val harvested = sim.currentSnapshot()
        assertEquals(EinkBonsaiStage.SEED, harvested.stage)
        assertEquals(1, harvested.harvestCycles)
        assertEquals(EINK_BONSAI_STAGE_THRESHOLD * 5, harvested.totalGrowthTicks)
    }

    @Test
    fun `terminal output throttle gates rapid stdout bursts and delivers one settled trailing step`() {
        val throttle = EinkDiscreteThrottle(cooldownMs = 1_500L)

        // Leading event fires immediately
        val first = throttle.onEvent(1_000L)
        assertTrue(first.emitImmediately)
        assertEquals(0L, first.scheduleDelayMs)

        // Rapid stdout within 1500ms cooldown does not fire immediately
        val burst1 = throttle.onEvent(1_100L)
        assertFalse(burst1.emitImmediately)
        assertEquals(1_400L, burst1.scheduleDelayMs)

        val burst2 = throttle.onEvent(1_800L)
        assertFalse(burst2.emitImmediately)
        assertEquals(700L, burst2.scheduleDelayMs)

        // Early wakeup before 2500ms returns positive remaining cooldown without consuming
        assertEquals(1L, throttle.tryConsumePending(2_499L))
        // At exact cooldown boundary, pending trailing step is consumed once
        assertEquals(0L, throttle.tryConsumePending(2_500L))
        assertEquals(-1L, throttle.tryConsumePending(2_600L))

        // After quiet gap >= 1500ms, next output fires immediately again
        val afterCalm = throttle.onEvent(4_500L)
        assertTrue(afterCalm.emitImmediately)
    }

    @Test
    fun `discrete driver steps active eink cartridge lazily and syncs wall clock minutes`() {
        val hub = TheaterCartridgeHub(seed = 9001L)
        val coordinator = BattleFrameCoordinator(cartridgeHub = hub)
        val driver = EinkDiscreteSteppingDriver(coordinator, hub)

        var state = coordinator.initialState(1_000L)
        state = driver.onActivate(
            nowMs = 1_000L,
            matchup = TheaterMatchup.EINK_POETRY_SCROLL,
            wallClock = EinkWallClockTime(hour = 9, minute = 41, msUntilNextMinute = 15_000L),
            currentState = state
        )

        val bambooBefore = state.cartridge.einkZenBamboo
        val bonsaiBefore = state.cartridge.einkBonsaiGrowth
        state = driver.onKeyImpulse(
            nowMs = 1_100L,
            impulse = TheaterKeyImpulse(seq = 1L, side = TheaterDeckSide.LEFT, kind = TheaterKeyImpulseKind.TAP_STRIKE),
            currentState = state
        )
        assertEquals(2, state.cartridge.einkPoetryScroll.revealedChars)
        assertEquals(bambooBefore, state.cartridge.einkZenBamboo)
        assertEquals(bonsaiBefore, state.cartridge.einkBonsaiGrowth)

        // Switching to flip hourglass immediately carries synced wall-clock hour/minute
        state = driver.onMatchupChanged(
            nowMs = 1_200L,
            matchup = TheaterMatchup.EINK_FLIP_HOURGLASS,
            wallClock = EinkWallClockTime(hour = 9, minute = 41, msUntilNextMinute = 10_000L),
            currentState = state
        )
        assertEquals(9, state.cartridge.einkFlipHourglass.hour)
        assertEquals(41, state.cartridge.einkFlipHourglass.minute)

        // Same minute returns null (zero redraw), next minute updates cleanly
        assertNull(driver.onMinuteTick(1_300L, 9, 41, state))
        val updated = driver.onMinuteTick(61_300L, 9, 42, state)
        assertNotNull(updated)
        assertEquals(42, updated!!.cartridge.einkFlipHourglass.minute)
    }

    @Test
    fun `rendering policy enforces zero continuous frames and strict monochrome palette for eink`() {
        val visible = activeVisibility()
        for (matchup in TheaterMatchup.entries) {
            val policyInEinkTheme = resolveTheaterRenderingPolicy(
                isEinkTheme = true,
                matchup = matchup,
                visibility = visible
            )
            assertTrue(policyInEinkTheme.useEinkStyle)
            assertFalse("EINK_MONOCHROME must keep continuous loop off for $matchup", policyInEinkTheme.shouldAnimate)
            assertTrue(policyInEinkTheme.shouldDiscreteStep)

            val policyInDarkTheme = resolveTheaterRenderingPolicy(
                isEinkTheme = false,
                matchup = matchup,
                visibility = visible
            )
            if (matchup.isEinkInk) {
                assertTrue(policyInDarkTheme.useEinkStyle)
                assertFalse("isEinkInk matchup $matchup must never run 25-60fps loop", policyInDarkTheme.shouldAnimate)
                assertTrue(policyInDarkTheme.shouldDiscreteStep)
            } else {
                assertFalse(policyInDarkTheme.useEinkStyle)
                assertTrue(policyInDarkTheme.shouldAnimate)
                assertFalse(policyInDarkTheme.shouldDiscreteStep)
            }
        }

        val hiddenPolicy = resolveTheaterRenderingPolicy(
            isEinkTheme = true,
            matchup = TheaterMatchup.EINK_POETRY_SCROLL,
            visibility = activeVisibility(isVisible = false)
        )
        assertFalse(hiddenPolicy.shouldAnimate)
        assertFalse(hiddenPolicy.shouldDiscreteStep)

        val tinyPolicy = resolveTheaterRenderingPolicy(
            isEinkTheme = true,
            matchup = TheaterMatchup.EINK_POETRY_SCROLL,
            visibility = activeVisibility(viewportTier = TheaterViewportTier.TINY_FALLBACK)
        )
        assertFalse(tinyPolicy.shouldDiscreteStep)

        val einkChip = resolveTheaterHudChipColors(
            isEinkStyle = true,
            darkFill = Color(0xFF0A1022).copy(alpha = 0.78f),
            darkBorder = Color(0xFF00E0FF).copy(alpha = 0.72f),
            darkText = Color(0xFFF3F8FF)
        )
        assertEquals(EinkMonochromeColors.PureWhite, einkChip.fill)
        assertEquals(EinkMonochromeColors.PureBlack, einkChip.border)
        assertEquals(EinkMonochromeColors.PureBlack, einkChip.text)
        assertEquals(1f, einkChip.fill.alpha, 0f)
        assertEquals(1f, einkChip.border.alpha, 0f)
        assertEquals(1f, einkChip.text.alpha, 0f)
    }
}
