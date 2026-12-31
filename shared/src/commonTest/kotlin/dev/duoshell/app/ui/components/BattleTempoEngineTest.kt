/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.settings.SettingsJson
import dev.duoshell.app.settings.TheaterMatchup
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BattleTempoEngineTest {

    @Test
    fun initialStateStartsInSTANDOFFWithCalmTempoAndZeroCombo() {
        val engine = BattleTempoEngine()
        val snap = engine.snapshot(nowMs = 1_000L)

        assertEquals(BattleIntensity.STANDOFF, snap.intensity)
        assertEquals(0, snap.updatesInWindow)
        assertEquals(0, snap.comboCount)
        assertEquals(0L, snap.boostRemainingMs)
        assertEquals(0L, snap.finisherRemainingMs)
        assertEquals(BATTLE_STANDOFF_TEMPO, snap.tempoMultiplier, 1e-5f)
    }

    @Test
    fun transitionsSTANDOFFToSKIRMISHToCLIMAXToFINISHERToSTANDOFFAcrossExactWindowBoundaries() {
        val engine = BattleTempoEngine()

        // 0 updates -> STANDOFF
        assertEquals(BattleIntensity.STANDOFF, engine.snapshot(0L).intensity)

        // 1..4 updates within 1_500ms -> SKIRMISH
        for (i in 1..4) {
            val snap = engine.recordTerminalUpdate(i * 100L)
            assertEquals(BattleIntensity.SKIRMISH, snap.intensity)
            assertEquals(i, snap.updatesInWindow)
            assertEquals(i, snap.comboCount)
        }

        // 5th update at 500ms -> CLIMAX
        val climax = engine.recordTerminalUpdate(500L)
        assertEquals(BattleIntensity.CLIMAX, climax.intensity)
        assertEquals(5, climax.updatesInWindow)
        assertEquals(5, climax.comboCount)

        // Just before first event (t=100) expires at 1_600ms -> still 5 updates -> CLIMAX
        val justBeforeFirstEvict = engine.snapshot(1_599L)
        assertEquals(BattleIntensity.CLIMAX, justBeforeFirstEvict.intensity)
        assertEquals(5, justBeforeFirstEvict.updatesInWindow)

        // At exact 1_600ms, t=100 evicts leaving 4 updates (200..500) -> SKIRMISH wind-down
        val afterFirstEvict = engine.snapshot(1_600L)
        assertEquals(BattleIntensity.SKIRMISH, afterFirstEvict.intensity)
        assertEquals(4, afterFirstEvict.updatesInWindow)
        assertEquals(5, afterFirstEvict.comboCount)

        // Just before last event (t=500) expires -> 1 update remaining -> SKIRMISH
        val beforeCalm = engine.snapshot(1_999L)
        assertEquals(BattleIntensity.SKIRMISH, beforeCalm.intensity)
        assertEquals(1, beforeCalm.updatesInWindow)

        // At 2_000ms window returns completely calm -> enters 1_200ms FINISHER pose
        val enterFinisher = engine.snapshot(2_000L)
        assertEquals(BattleIntensity.FINISHER, enterFinisher.intensity)
        assertEquals(0, enterFinisher.updatesInWindow)
        assertEquals(5, enterFinisher.comboCount)
        assertEquals(1_200L, enterFinisher.finisherRemainingMs)

        // 1ms before finisher expires -> still FINISHER
        val finisherTail = engine.snapshot(3_199L)
        assertEquals(BattleIntensity.FINISHER, finisherTail.intensity)
        assertEquals(1L, finisherTail.finisherRemainingMs)
        assertEquals(5, finisherTail.comboCount)

        // Exact finisher expiration (2_000 + 1_200 = 3_200ms) -> back to STANDOFF & combo reset
        val backToStandoff = engine.snapshot(3_200L)
        assertEquals(BattleIntensity.STANDOFF, backToStandoff.intensity)
        assertEquals(0, backToStandoff.updatesInWindow)
        assertEquals(0, backToStandoff.comboCount)
        assertEquals(0L, backToStandoff.finisherRemainingMs)
    }

    @Test
    fun skirmishWithoutReachingClimaxFallsDirectlyBackToSTANDOFFWithoutFINISHER() {
        val engine = BattleTempoEngine()

        engine.recordTerminalUpdate(100L)
        engine.recordTerminalUpdate(200L)
        val skirmish = engine.recordTerminalUpdate(300L)
        assertEquals(BattleIntensity.SKIRMISH, skirmish.intensity)
        assertEquals(3, skirmish.updatesInWindow)

        val calm = engine.snapshot(1_800L)
        assertEquals(BattleIntensity.STANDOFF, calm.intensity)
        assertEquals(0, calm.updatesInWindow)
        assertEquals(0, calm.comboCount)
        assertEquals(0L, calm.finisherRemainingMs)
    }

    @Test
    fun manualTapBoostTriggers2500msCLIMAXAccumulatesCombosAndSmoothlyEntersFINISHER() {
        val engine = BattleTempoEngine()

        val tap1 = engine.triggerTapBoost(1_000L)
        assertEquals(BattleIntensity.CLIMAX, tap1.intensity)
        assertEquals(1, tap1.comboCount)
        assertEquals(2_500L, tap1.boostRemainingMs)

        // Tap again 1s later -> combo increments and boost resets to full 2_500ms
        val tap2 = engine.triggerTapBoost(2_000L)
        assertEquals(BattleIntensity.CLIMAX, tap2.intensity)
        assertEquals(2, tap2.comboCount)
        assertEquals(2_500L, tap2.boostRemainingMs)

        val tap3 = engine.triggerTapBoost(3_000L)
        assertEquals(BattleIntensity.CLIMAX, tap3.intensity)
        assertEquals(3, tap3.comboCount)
        assertEquals(2_500L, tap3.boostRemainingMs)

        // 1ms before boost expires (5_499ms)
        val beforeExpire = engine.snapshot(5_499L)
        assertEquals(BattleIntensity.CLIMAX, beforeExpire.intensity)
        assertEquals(1L, beforeExpire.boostRemainingMs)
        assertEquals(0L, beforeExpire.finisherRemainingMs)
        assertEquals(3, beforeExpire.comboCount)

        // At exact 5_500ms -> enters FINISHER for 1_200ms while retaining combo=3
        val enterFinisher = engine.snapshot(5_500L)
        assertEquals(BattleIntensity.FINISHER, enterFinisher.intensity)
        assertEquals(0L, enterFinisher.boostRemainingMs)
        assertEquals(1_200L, enterFinisher.finisherRemainingMs)
        assertEquals(3, enterFinisher.comboCount)

        // Mid-finisher -> 600ms remaining
        val midFinisher = engine.snapshot(6_100L)
        assertEquals(BattleIntensity.FINISHER, midFinisher.intensity)
        assertEquals(600L, midFinisher.finisherRemainingMs)

        // Finisher expires at 6_700ms -> back to STANDOFF
        val standoff = engine.snapshot(6_700L)
        assertEquals(BattleIntensity.STANDOFF, standoff.intensity)
        assertEquals(0L, standoff.finisherRemainingMs)
        assertEquals(0, standoff.comboCount)
    }

    @Test
    fun jumpingDirectlyAcrossBoostAndFinisherBoundariesComputesDeterministicRemainingTime() {
        val engine = BattleTempoEngine()
        engine.triggerTapBoost(1_000L) // expires at 3_500L, finisher ends at 4_700L

        val jumpedFinisher = engine.snapshot(4_000L)
        assertEquals(BattleIntensity.FINISHER, jumpedFinisher.intensity)
        assertEquals(700L, jumpedFinisher.finisherRemainingMs)
        assertEquals(1, jumpedFinisher.comboCount)

        val jumpedStandoff = engine.snapshot(10_000L)
        assertEquals(BattleIntensity.STANDOFF, jumpedStandoff.intensity)
        assertEquals(0L, jumpedStandoff.finisherRemainingMs)
        assertEquals(0, jumpedStandoff.comboCount)
    }

    @Test
    fun newTerminalUpdateOrTapBoostInterruptsActiveFINISHERCleanly() {
        val engine = BattleTempoEngine()
        engine.triggerTapBoost(0L)

        // In FINISHER at 2_600ms
        val inFinisher = engine.snapshot(2_600L)
        assertEquals(BattleIntensity.FINISHER, inFinisher.intensity)

        // Single terminal output interrupts FINISHER into SKIRMISH
        val interrupted = engine.recordTerminalUpdate(2_700L)
        assertEquals(BattleIntensity.SKIRMISH, interrupted.intensity)
        assertEquals(0L, interrupted.finisherRemainingMs)
        assertEquals(2, interrupted.comboCount)

        // After SKIRMISH expires without hitting CLIMAX again, returns directly to STANDOFF
        val settled = engine.snapshot(4_200L)
        assertEquals(BattleIntensity.STANDOFF, settled.intensity)
        assertEquals(0L, settled.finisherRemainingMs)
        assertEquals(0, settled.comboCount)

        // Trigger CLIMAX again, enter FINISHER, then interrupt FINISHER via tap boost
        engine.triggerTapBoost(5_000L)
        assertEquals(BattleIntensity.FINISHER, engine.snapshot(7_600L).intensity)
        val reBoosted = engine.triggerTapBoost(7_700L)
        assertEquals(BattleIntensity.CLIMAX, reBoosted.intensity)
        assertEquals(2_500L, reBoosted.boostRemainingMs)
        assertEquals(0L, reBoosted.finisherRemainingMs)
        assertEquals(2, reBoosted.comboCount)
    }

    @Test
    fun tempoMultiplierPacingOrderAndFrameStepSafetyBoundsHandleExtremeInputs() {
        val engine = BattleTempoEngine()
        val standoff = engine.snapshot(0L)
        val skirmish = engine.recordTerminalUpdate(100L)

        // Flood 100 rapid updates at 200ms to stress CLIMAX ceiling
        var flood = skirmish
        for (i in 0 until 100) {
            flood = engine.recordTerminalUpdate(200L)
        }
        assertEquals(BattleIntensity.CLIMAX, flood.intensity)
        assertTrue(flood.tempoMultiplier.isFinite())
        assertTrue(flood.tempoMultiplier <= BATTLE_MAX_TEMPO)
        assertTrue(standoff.tempoMultiplier < skirmish.tempoMultiplier)
        assertTrue(skirmish.tempoMultiplier < flood.tempoMultiplier)

        val finisherStart = engine.snapshot(1_700L)
        val finisherLate = engine.snapshot(2_700L)
        assertEquals(BattleIntensity.FINISHER, finisherStart.intensity)
        assertEquals(BattleIntensity.FINISHER, finisherLate.intensity)
        assertTrue(finisherStart.tempoMultiplier >= finisherLate.tempoMultiplier)
        assertTrue(finisherLate.tempoMultiplier >= BATTLE_MIN_TEMPO)

        // Frame delta safety bounds (prevent OLED/background resume jump & NaN poisoning)
        assertEquals(0f, clampFrameDeltaSec(Float.NaN), 1e-6f)
        assertEquals(0f, clampFrameDeltaSec(Float.POSITIVE_INFINITY), 1e-6f)
        assertEquals(0f, clampFrameDeltaSec(Float.NEGATIVE_INFINITY), 1e-6f)
        assertEquals(0f, clampFrameDeltaSec(-0.5f), 1e-6f)
        assertEquals(0.016f, clampFrameDeltaSec(0.016f), 1e-6f)
        assertEquals(BATTLE_MAX_FRAME_DELTA_SEC, clampFrameDeltaSec(12.5f), 1e-6f)

        // Phase clock advancement & wrap safety
        val stepped = advanceBattlePhaseSec(currentPhaseSec = 1.0f, deltaSec = 10.0f, tempoMultiplier = 2.0f)
        assertEquals(1.0f + BATTLE_MAX_FRAME_DELTA_SEC * 2.0f, stepped, 1e-5f)
        val safeNaN = advanceBattlePhaseSec(currentPhaseSec = Float.NaN, deltaSec = 0.05f, tempoMultiplier = Float.NaN)
        assertTrue(safeNaN.isFinite() && safeNaN >= 0f)
        val wrapped = advanceBattlePhaseSec(
            currentPhaseSec = BATTLE_PHASE_WRAP_SEC - 0.01f,
            deltaSec = 0.1f,
            tempoMultiplier = 2.0f
        )
        assertTrue(wrapped >= 0f && wrapped < BATTLE_PHASE_WRAP_SEC)

        // Target frame intervals reflect ~25fps / ~45fps / 60fps arcade cadence
        assertEquals(40L, targetFrameIntervalMs(BattleIntensity.STANDOFF))
        assertEquals(20L, targetFrameIntervalMs(BattleIntensity.SKIRMISH))
        assertEquals(16L, targetFrameIntervalMs(BattleIntensity.CLIMAX))
        assertEquals(25L, targetFrameIntervalMs(BattleIntensity.FINISHER))
    }

    @Test
    fun handlesBackwardClockSkewLongMAXVALUEBoundariesAndViewportTiersSafely() {
        val engine = BattleTempoEngine()
        engine.recordTerminalUpdate(5_000L)
        // Backward timestamp should clamp monotonically and never produce negative windows
        val skewed = engine.snapshot(4_000L)
        assertEquals(BattleIntensity.SKIRMISH, skewed.intensity)
        assertEquals(1, skewed.updatesInWindow)

        // Near Long.MAX_VALUE must not overflow into negative deadlines
        engine.reset()
        val maxBoost = engine.triggerTapBoost(Long.MAX_VALUE - 500L)
        assertEquals(BattleIntensity.CLIMAX, maxBoost.intensity)
        assertEquals(500L, maxBoost.boostRemainingMs)

        // Responsive viewport tiers for 90dp short bay -> 280dp tall bay
        assertEquals(TheaterViewportTier.TINY_FALLBACK, resolveTheaterViewportTier(50f, 90f))
        assertEquals(TheaterViewportTier.TINY_FALLBACK, resolveTheaterViewportTier(160f, 35f))
        assertEquals(TheaterViewportTier.TINY_FALLBACK, resolveTheaterViewportTier(Float.NaN, 120f))
        assertEquals(TheaterViewportTier.COMPACT_BANNER, resolveTheaterViewportTier(160f, 65f))
        assertEquals(TheaterViewportTier.FULL_STAGE, resolveTheaterViewportTier(160f, 90f))
        assertEquals(TheaterViewportTier.FULL_STAGE, resolveTheaterViewportTier(240f, 280f))
    }

    @Test
    fun theaterMatchupEnumAndAppSettingsSerializationDefaultsAndResets() {
        assertEquals("⚔️ 关公战秦琼", TheaterMatchup.GUAN_YU_VS_QIN_QIONG.badgeLabel)
        assertEquals("⚡ 齐天战星侠", TheaterMatchup.WUKONG_VS_SUPERMAN.badgeLabel)
        assertEquals("🗡️ 赛博地牢", TheaterMatchup.CYBER_DUNGEON_ROGUE.badgeLabel)
        assertEquals("🫧 弹珠反应堆", TheaterMatchup.NEON_PACHINKO_REACTOR.badgeLabel)
        assertEquals("🚀 轨道防空阵", TheaterMatchup.ORBITAL_MISSILE_DEFENSE.badgeLabel)
        assertEquals("🐈 赛博黑客猫", TheaterMatchup.CYBER_BONGO_CAT.badgeLabel)
        assertEquals("🌿 风之丘列车", TheaterMatchup.GHIBLI_MEADOW_TRAIN.badgeLabel)
        assertEquals("🔥 暖炉小火灵", TheaterMatchup.CALCIFER_COZY_HEARTH.badgeLabel)
        assertEquals("🪄 星月法阵", TheaterMatchup.MAGICAL_STAR_CIRCLE.badgeLabel)
        assertEquals("🍵 雨夜读书少女", TheaterMatchup.LOFI_RAINY_STUDY.badgeLabel)
        assertEquals("🌸 云海樱花岛", TheaterMatchup.SKY_SAKURA_ISLAND.badgeLabel)
        assertEquals("🫧 物理涂鸦箱", TheaterMatchup.SKETCH_PHYSICS_SANDBOX.badgeLabel)
        assertEquals("🛶 寒江诗卷", TheaterMatchup.EINK_POETRY_SCROLL.badgeLabel)
        assertEquals("🎋 水墨枯山水", TheaterMatchup.EINK_ZEN_BAMBOO.badgeLabel)
        assertEquals("⏳ 翻页钟沙漏", TheaterMatchup.EINK_FLIP_HOURGLASS.badgeLabel)
        assertEquals("🌱 像素盆栽", TheaterMatchup.EINK_BONSAI_GROWTH.badgeLabel)
        assertEquals(TheaterMatchup.WUKONG_VS_SUPERMAN, TheaterMatchup.GUAN_YU_VS_QIN_QIONG.next())
        assertEquals(TheaterMatchup.CYBER_DUNGEON_ROGUE, TheaterMatchup.WUKONG_VS_SUPERMAN.next())
        assertEquals(TheaterMatchup.NEON_PACHINKO_REACTOR, TheaterMatchup.CYBER_DUNGEON_ROGUE.next())
        assertEquals(TheaterMatchup.ORBITAL_MISSILE_DEFENSE, TheaterMatchup.NEON_PACHINKO_REACTOR.next())
        assertEquals(TheaterMatchup.CYBER_BONGO_CAT, TheaterMatchup.ORBITAL_MISSILE_DEFENSE.next())
        assertEquals(TheaterMatchup.GHIBLI_MEADOW_TRAIN, TheaterMatchup.CYBER_BONGO_CAT.next())
        assertEquals(TheaterMatchup.CALCIFER_COZY_HEARTH, TheaterMatchup.GHIBLI_MEADOW_TRAIN.next())
        assertEquals(TheaterMatchup.MAGICAL_STAR_CIRCLE, TheaterMatchup.CALCIFER_COZY_HEARTH.next())
        assertEquals(TheaterMatchup.LOFI_RAINY_STUDY, TheaterMatchup.MAGICAL_STAR_CIRCLE.next())
        assertEquals(TheaterMatchup.SKY_SAKURA_ISLAND, TheaterMatchup.LOFI_RAINY_STUDY.next())
        assertEquals(TheaterMatchup.SKETCH_PHYSICS_SANDBOX, TheaterMatchup.SKY_SAKURA_ISLAND.next())
        assertEquals(TheaterMatchup.EINK_POETRY_SCROLL, TheaterMatchup.SKETCH_PHYSICS_SANDBOX.next())
        assertEquals(TheaterMatchup.EINK_ZEN_BAMBOO, TheaterMatchup.EINK_POETRY_SCROLL.next())
        assertEquals(TheaterMatchup.EINK_FLIP_HOURGLASS, TheaterMatchup.EINK_ZEN_BAMBOO.next())
        assertEquals(TheaterMatchup.EINK_BONSAI_GROWTH, TheaterMatchup.EINK_FLIP_HOURGLASS.next())
        assertEquals(TheaterMatchup.GUAN_YU_VS_QIN_QIONG, TheaterMatchup.EINK_BONSAI_GROWTH.next())

        val defaults = AppSettings()
        assertEquals(TheaterMatchup.GUAN_YU_VS_QIN_QIONG, defaults.theaterMatchup)
        assertEquals(TheaterMatchup.GUAN_YU_VS_QIN_QIONG, AppSettings.freshDefaults().theaterMatchup)

        val customized = defaults.copy(
            primaryBayModule = DeckBayModule.THEATER,
            theaterMatchup = TheaterMatchup.WUKONG_VS_SUPERMAN
        )
        val json = SettingsJson.encodeToString(AppSettings.serializer(), customized)
        val decoded = SettingsJson.decodeFromString<AppSettings>(json)
        assertEquals(DeckBayModule.THEATER, decoded.primaryBayModule)
        assertEquals(TheaterMatchup.WUKONG_VS_SUPERMAN, decoded.theaterMatchup)

        val reset = customized.resetDialogDefaults()
        assertEquals(TheaterMatchup.GUAN_YU_VS_QIN_QIONG, reset.theaterMatchup)
        assertEquals(DeckBayModule.WHITEBOARD, reset.primaryBayModule)

        val coerced = SettingsJson.decodeFromString<AppSettings>(
            """{"primaryBayModule":"THEATER","theaterMatchup":"UNKNOWN_DUEL"}"""
        )
        assertEquals(DeckBayModule.THEATER, coerced.primaryBayModule)
        assertEquals(TheaterMatchup.GUAN_YU_VS_QIN_QIONG, coerced.theaterMatchup)
    }

    @Test
    fun framePacerCapsCLIMAXAt60fpsOn90Hz120HzAnd144HzDisplaysWithoutLosingPhaseTime() {
        fun simulateSecond(
            vsyncStepNanos: Long,
            totalCallbacks: Int,
            intensity: BattleIntensity,
            tempo: Float
        ): Pair<Int, Float> {
            val pacer = BattleFramePacer()
            var phase = 0f
            var renders = 0
            var lastRenderNanos = Long.MIN_VALUE
            val targetNanos = targetFrameIntervalMs(intensity) * NANOS_PER_MS
            for (i in 0 until totalCallbacks) {
                val frameNanos = 1_000_000_000L + i * vsyncStepNanos
                val tick = pacer.tryAdvance(
                    frameNanos = frameNanos,
                    currentPhaseSec = phase,
                    intensity = intensity,
                    tempoMultiplier = tempo
                )
                if (tick.shouldRender) {
                    if (lastRenderNanos != Long.MIN_VALUE) {
                        assertTrue(
                            (frameNanos - lastRenderNanos) >= targetNanos,

                            "Render interval ${(frameNanos - lastRenderNanos)}ns below target ${targetNanos}ns"
                        )
                    }
                    lastRenderNanos = frameNanos
                    renders += 1
                } else {
                    assertEquals(0f, tick.deltaSec, 1e-6f)
                    assertEquals(phase, tick.nextPhaseSec, 1e-6f)
                }
                phase = tick.nextPhaseSec
            }
            return renders to phase
        }

        // 120Hz (8.333ms vsync) -> skips alternating callbacks, 60 renders over 1s (excl. t=0 -> 1s = 121 callbacks -> 61 renders / 60 intervals)
        val (renders120, phase120) = simulateSecond(
            vsyncStepNanos = 8_333_333L,
            totalCallbacks = 121,
            intensity = BattleIntensity.CLIMAX,
            tempo = 2.0f
        )
        assertEquals(61, renders120) // t=0 + 60 subsequent renders at 16.67ms cadence
        assertEquals(2.0f, phase120, 0.02f)

        // 90Hz (11.111ms vsync) -> skips every other callback, 45 intervals (46 renders incl t=0) <= 60fps
        val (renders90, phase90) = simulateSecond(
            vsyncStepNanos = 11_111_111L,
            totalCallbacks = 91,
            intensity = BattleIntensity.CLIMAX,
            tempo = 2.0f
        )
        assertEquals(46, renders90)
        assertEquals(2.0f, phase90, 0.02f)

        // 144Hz (6.944ms vsync) -> renders every 3rd vsync (20.83ms >= 16ms), <= 48fps
        val (renders144, phase144) = simulateSecond(
            vsyncStepNanos = 6_944_444L,
            totalCallbacks = 145,
            intensity = BattleIntensity.CLIMAX,
            tempo = 2.0f
        )
        assertEquals(49, renders144)
        assertEquals(2.0f, phase144, 0.05f)

        // SKIRMISH (20ms -> 25ms on 120Hz display, ~40fps) & STANDOFF (40ms -> 41.67ms on 120Hz display, ~24fps)
        val (rendersSkirmish, phaseSkirmish) = simulateSecond(
            vsyncStepNanos = 8_333_333L,
            totalCallbacks = 121,
            intensity = BattleIntensity.SKIRMISH,
            tempo = 1.0f
        )
        assertEquals(41, rendersSkirmish) // 25ms cadence -> 40 intervals/sec + t=0
        assertEquals(1.0f, phaseSkirmish, 0.02f)

        val (rendersStandoff, phaseStandoff) = simulateSecond(
            vsyncStepNanos = 8_333_333L,
            totalCallbacks = 121,
            intensity = BattleIntensity.STANDOFF,
            tempo = 1.0f
        )
        assertTrue(rendersStandoff in 24..26, "Expected ~24-25fps (24..26 renders incl t=0), got $rendersStandoff")
        assertTrue(phaseStandoff > 0.94f && phaseStandoff <= 1.02f)
    }

    @Test
    fun framePacerEnforcesPreWaitHeadroomFastTierUpgradesMonotonicSkewNegativeNanosAndResumeResets() {
        val pacer = BattleFramePacer()

        // First frame supports negative System.nanoTime() offsets and starts with zero delta
        val first = pacer.tryAdvance(
            frameNanos = -2_000_000_000L,
            currentPhaseSec = 1.5f,
            intensity = BattleIntensity.STANDOFF,
            tempoMultiplier = BATTLE_STANDOFF_TEMPO
        )
        assertTrue(first.shouldRender)
        assertEquals(0f, first.deltaSec, 1e-6f)
        assertEquals(1.5f, first.nextPhaseSec, 1e-6f)
        assertEquals(40L - BATTLE_FRAME_PREWAKE_HEADROOM_MS, first.nextPreWaitMs)

        // While in STANDOFF at +10ms, callback is skipped and preWait reports remaining minus headroom
        val earlyStandoff = pacer.tryAdvance(
            frameNanos = -1_990_000_000L,
            currentPhaseSec = first.nextPhaseSec,
            intensity = BattleIntensity.STANDOFF,
            tempoMultiplier = BATTLE_STANDOFF_TEMPO
        )
        assertFalse(earlyStandoff.shouldRender)
        assertEquals(40L - 10L - BATTLE_FRAME_PREWAKE_HEADROOM_MS, earlyStandoff.nextPreWaitMs)

        // Upgrading straight to CLIMAX at +12ms stays strictly >= 16ms gated, then commits at +18ms without losing the 18ms
        val tooSoonClimax = pacer.tryAdvance(
            frameNanos = -1_988_000_000L,
            currentPhaseSec = first.nextPhaseSec,
            intensity = BattleIntensity.CLIMAX,
            tempoMultiplier = 2.0f
        )
        assertFalse(tooSoonClimax.shouldRender)
        assertEquals(0L, tooSoonClimax.nextPreWaitMs)

        val upgradedClimax = pacer.tryAdvance(
            frameNanos = -1_982_000_000L,
            currentPhaseSec = first.nextPhaseSec,
            intensity = BattleIntensity.CLIMAX,
            tempoMultiplier = 2.0f
        )
        assertTrue(upgradedClimax.shouldRender)
        assertEquals(0.018f, upgradedClimax.deltaSec, 1e-6f)
        assertEquals(1.5f + 0.018f * 2.0f, upgradedClimax.nextPhaseSec, 1e-5f)
        assertEquals(0L, upgradedClimax.nextPreWaitMs)

        // Backward frame clock skew (-1_995ms < -1_982ms) clamps monotonically without losing subsequent +17ms
        val skewed = pacer.tryAdvance(
            frameNanos = -1_995_000_000L,
            currentPhaseSec = upgradedClimax.nextPhaseSec,
            intensity = BattleIntensity.CLIMAX,
            tempoMultiplier = 2.0f
        )
        assertFalse(skewed.shouldRender)

        val postSkewTooEarly = pacer.tryAdvance(
            // +8ms after -1_982ms
            frameNanos = -1_974_000_000L,
            currentPhaseSec = upgradedClimax.nextPhaseSec,
            intensity = BattleIntensity.CLIMAX,
            tempoMultiplier = 2.0f
        )
        assertFalse(postSkewTooEarly.shouldRender)

        val postSkewRender = pacer.tryAdvance(
            // +17ms after -1_982ms
            frameNanos = -1_965_000_000L,
            currentPhaseSec = upgradedClimax.nextPhaseSec,
            intensity = BattleIntensity.CLIMAX,
            tempoMultiplier = 2.0f
        )
        assertTrue(postSkewRender.shouldRender)
        assertEquals(0.017f, postSkewRender.deltaSec, 1e-6f)

        // Simulating OLED hibernation resume via reset(): even 600s later resumes with dt = 0f (no jump)
        pacer.reset()
        val resumed = pacer.tryAdvance(
            frameNanos = 600_000_000_000L,
            currentPhaseSec = postSkewRender.nextPhaseSec,
            intensity = BattleIntensity.SKIRMISH,
            tempoMultiplier = 1.0f
        )
        assertTrue(resumed.shouldRender)
        assertEquals(0f, resumed.deltaSec, 1e-6f)
        assertEquals(postSkewRender.nextPhaseSec, resumed.nextPhaseSec, 1e-6f)
        assertEquals(0L, resumed.nextPreWaitMs)

        // Un-reset transient stall (5s) clamps monotonically to BATTLE_MAX_FRAME_DELTA_SEC
        val stalled = pacer.tryAdvance(
            frameNanos = 605_000_000_000L,
            currentPhaseSec = resumed.nextPhaseSec,
            intensity = BattleIntensity.CLIMAX,
            tempoMultiplier = 1.5f
        )
        assertTrue(stalled.shouldRender)
        assertEquals(BATTLE_MAX_FRAME_DELTA_SEC, stalled.deltaSec, 1e-6f)
        assertEquals(
            resumed.nextPhaseSec + BATTLE_MAX_FRAME_DELTA_SEC * 1.5f,
            stalled.nextPhaseSec,
            1e-5f
        )
    }

    @Test
    fun frameCoordinatorGates240HzTerminalFloodOntoPacerGrantedFramesOn120HzDisplay() {
        val coordinator = BattleFrameCoordinator()
        var publishedState = coordinator.initialState(nowMs = 0L)
        coordinator.onActivate(nowMs = 0L)

        // Frame 0 commits immediately at activation (STANDOFF)
        val frame0 = coordinator.onFrame(
            frameNanos = 0L,
            nowMs = 0L,
            currentState = publishedState
        )
        assertTrue(frame0.published)
        assertEquals(BattleIntensity.STANDOFF, frame0.state.snapshot.intensity)
        assertEquals(40L - BATTLE_FRAME_PREWAKE_HEADROOM_MS, frame0.nextPreWaitMs)
        publishedState = frame0.state

        // Simulate 1s of 240Hz terminal updates (~every 4.16ms) interleaved with 120Hz vsyncs (8.333ms)
        var publishCount = 0
        var lastPublishedNanos = 0L
        var terminalTicks = 0
        var nextTerminalMs = 4.0
        var wakesFromCadenceSpeedup = 0
        for (vsyncIdx in 1..120) {
            val frameNanos = vsyncIdx * 8_333_333L
            val nowMsDouble = frameNanos / 1_000_000.0
            while (nextTerminalMs <= nowMsDouble) {
                terminalTicks += 1
                if (coordinator.recordTerminalUpdate(nextTerminalMs.toLong())) {
                    wakesFromCadenceSpeedup += 1
                }
                nextTerminalMs += 1_000.0 / 240.0
            }

            val decision = coordinator.onFrame(
                frameNanos = frameNanos,
                nowMs = nowMsDouble.toLong(),
                currentState = publishedState
            )
            if (decision.published) {
                assertTrue(
                    (frameNanos - lastPublishedNanos) >= 16L * NANOS_PER_MS,

                    "Published too early: ${frameNanos - lastPublishedNanos}ns"
                )
                lastPublishedNanos = frameNanos
                publishedState = decision.state
                publishCount += 1
                assertEquals(publishedState.phaseSec, publishedState.lastBurstPhaseSec, 1e-6f)
            } else {
                // Non-due vsync must never mutate published state
                assertEquals(publishedState, decision.state)
            }
        }

        // Terminal emitted 240 events; SKIRMISH defers the first transition until 5th tick (~20.8ms), so UI publishes 59 frames <= 60fps
        assertEquals(240, terminalTicks)
        assertEquals(59, publishCount)
        assertEquals(2, wakesFromCadenceSpeedup) // STANDOFF->SKIRMISH and SKIRMISH->CLIMAX
        assertEquals(BattleIntensity.CLIMAX, publishedState.snapshot.intensity)
        // Last two terminal ticks arrived after vsync #119 (991.67ms) while vsync #120 (1000ms) was gated
        assertEquals(238, publishedState.snapshot.comboCount)

        // Next granted frame (1020ms >= 991.67+16ms) flushes the buffered ticks (239..240) and triggers their burst
        val flushRemaining = coordinator.onFrame(
            frameNanos = 1_020_000_000L,
            nowMs = 1_020L,
            currentState = publishedState
        )
        assertTrue(flushRemaining.published)
        assertEquals(terminalTicks, flushRemaining.state.snapshot.comboCount)
        assertEquals(flushRemaining.state.phaseSec, flushRemaining.state.lastBurstPhaseSec, 1e-6f)

        // Subsequent quiet frame with no new bursts preserves lastBurstPhaseSec while phase advances
        val settledQuiet = coordinator.onFrame(
            frameNanos = 1_040_000_000L,
            nowMs = 1_040L,
            currentState = flushRemaining.state
        )
        assertTrue(settledQuiet.published)
        assertEquals(flushRemaining.state.lastBurstPhaseSec, settledQuiet.state.lastBurstPhaseSec, 1e-6f)
        assertTrue(settledQuiet.state.phaseSec > settledQuiet.state.lastBurstPhaseSec)
    }

    @Test
    fun frameCoordinatorHandlesTapBoostHibernationDeactivateAndWakeTapWithoutDroppingFirstFrame() {
        val coordinator = BattleFrameCoordinator()
        var publishedState = coordinator.initialState(nowMs = 1_000L)
        coordinator.onActivate(nowMs = 1_000L)

        // Initial STANDOFF frame at t=1_000ms
        val f0 = coordinator.onFrame(frameNanos = 10_000_000_000L, nowMs = 1_000L, currentState = publishedState)
        assertTrue(f0.published)
        publishedState = f0.state
        assertEquals(BattleIntensity.STANDOFF, publishedState.snapshot.intensity)

        // Tap boost at +5ms wakes STANDOFF sleep cleanly, yet still respects >=16ms gate until +17ms
        assertTrue(coordinator.triggerTapBoost(nowMs = 1_005L))
        val gatedAt8ms = coordinator.onFrame(
            frameNanos = 10_008_333_333L,
            nowMs = 1_008L,
            currentState = publishedState
        )
        assertFalse(gatedAt8ms.published)
        assertEquals(0L, gatedAt8ms.nextPreWaitMs)
        assertEquals(BattleIntensity.STANDOFF, gatedAt8ms.state.snapshot.intensity)

        val committedAt17ms = coordinator.onFrame(
            frameNanos = 10_017_000_000L,
            nowMs = 1_017L,
            currentState = publishedState
        )
        assertTrue(committedAt17ms.published)
        publishedState = committedAt17ms.state
        assertEquals(BattleIntensity.CLIMAX, publishedState.snapshot.intensity)
        assertEquals(1, publishedState.snapshot.comboCount)
        assertEquals(publishedState.phaseSec, publishedState.lastBurstPhaseSec, 1e-6f)

        // Subsequent tap during already-active CLIMAX increments combo without waking loop and waits for next >=16ms frame
        assertFalse(coordinator.triggerTapBoost(nowMs = 1_020L))
        val stillHeld = coordinator.onFrame(
            frameNanos = 10_025_000_000L,
            nowMs = 1_025L,
            currentState = publishedState
        )
        assertFalse(stillHeld.published)
        assertEquals(1, stillHeld.state.snapshot.comboCount)

        // Simulate TINY_FALLBACK / OLED Stage 2 deactivation, then a wake-tap 60s later before onActivate runs
        coordinator.onDeactivate()
        assertTrue(coordinator.triggerTapBoost(nowMs = 70_000L))
        coordinator.onActivate(nowMs = 70_000L)

        // First frame after activation immediately commits the wake-tap CLIMAX with zero dt jump
        val wokeFrame = coordinator.onFrame(
            frameNanos = 70_000_000_000L,
            nowMs = 70_000L,
            currentState = publishedState
        )
        assertTrue(wokeFrame.published)
        assertEquals(BattleIntensity.CLIMAX, wokeFrame.state.snapshot.intensity)
        assertEquals(1, wokeFrame.state.snapshot.comboCount)
        assertEquals(publishedState.phaseSec, wokeFrame.state.phaseSec, 1e-6f)
        assertEquals(wokeFrame.state.phaseSec, wokeFrame.state.lastBurstPhaseSec, 1e-6f)
    }

    @Test
    fun resolveStageMetricsReclaimsBottomSpaceAcrossSquareWideTallAndDegenerateSizes() {
        val square = resolveStageMetrics(240f, 240f)
        assertTrue(square.groundY / square.stageH >= 0.90f)
        assertTrue(square.minFootY < square.groundY - 25f)

        val wide = resolveStageMetrics(360f, 200f)
        assertTrue(wide.groundY / wide.stageH >= 0.90f)
        assertTrue(wide.stageW > wide.stageH)

        val tall = resolveStageMetrics(220f, 300f)
        assertTrue(tall.groundY / tall.stageH >= 0.90f)
        assertTrue(tall.stageH > tall.stageW)

        val short = resolveStageMetrics(240f, 90f)
        assertTrue(short.groundY / short.stageH >= 0.90f)

        val nanFallback = resolveStageMetrics(Float.NaN, 120f)
        assertTrue(nanFallback.scale > 0f && nanFallback.stageW.isFinite() && nanFallback.stageH.isFinite())
        val zeroFallback = resolveStageMetrics(0f, -10f)
        assertTrue(zeroFallback.scale > 0f && zeroFallback.groundY > zeroFallback.minFootY)
    }

    @Test
    fun emergentBoutSimulatorKeepsBothFightersInsideBoundsAndPreventsInfiniteAirJuggles() {
        val metricsList = listOf(
            resolveStageMetrics(240f, 240f),
            resolveStageMetrics(360f, 200f),
            resolveStageMetrics(220f, 300f),
            resolveStageMetrics(240f, 90f)
        )
        val seeds = listOf(1L, 42L, 2026L)
        val dt = 0.02f
        for (seed in seeds) {
            for (matchup in TheaterMatchup.entries) {
                for (intensity in BattleIntensity.entries) {
                    val sim = EmergentBoutSimulator(seed = seed)
                    val snap = BattleTempoSnapshot(
                        intensity = intensity,
                        updatesInWindow = if (intensity == BattleIntensity.CLIMAX) 6 else 2,
                        comboCount = 3,
                        boostRemainingMs = if (intensity == BattleIntensity.CLIMAX) 1_000L else 0L,
                        finisherRemainingMs = if (intensity == BattleIntensity.FINISHER) 600L else 0L,
                        tempoMultiplier = 1f
                    )
                    var consecutiveAirHitA = 0
                    var consecutiveAirHitB = 0
                    for (stepIdx in 1..800) {
                        val phaseSec = stepIdx * dt
                        val bout = sim.step(deltaSec = dt, snapshot = snap, phaseSec = phaseSec)
                        if (bout.heroA.move == FighterMove.HIT_AIRBORNE) {
                            consecutiveAirHitA++
                        } else {
                            consecutiveAirHitA = 0
                        }
                        if (bout.heroB.move == FighterMove.HIT_AIRBORNE) {
                            consecutiveAirHitB++
                        } else {
                            consecutiveAirHitB = 0
                        }
                        assertTrue(
                            consecutiveAirHitA <= 160,

                            "Infinite air juggle detected for heroA ($consecutiveAirHitA frames) seed=$seed $intensity"
                        )
                        assertTrue(
                            consecutiveAirHitB <= 160,

                            "Infinite air juggle detected for heroB ($consecutiveAirHitB frames) seed=$seed $intensity"
                        )
                        for (metrics in metricsList) {
                            val frame = projectBoutToStage(
                                bout = bout,
                                matchup = matchup,
                                snapshot = snap,
                                metrics = metrics,
                                timing = BoutProjectionTiming(phaseSec = phaseSec, impactPulse = 0.7f)
                            )
                            for (pose in listOf(frame.heroA, frame.heroB)) {
                                assertTrue(pose.x.isFinite() && pose.footY.isFinite())
                                assertTrue(pose.torsoLeanDeg.isFinite() && pose.bodySpinDeg.isFinite())
                                assertTrue(
                                    pose.x in (FIGHTER_SIDE_MARGIN - 1f)..(metrics.stageW - FIGHTER_SIDE_MARGIN + 1f),

                                    "x=${pose.x} out of bounds [${FIGHTER_SIDE_MARGIN - 1f}, ${metrics.stageW - FIGHTER_SIDE_MARGIN + 1f}] in $intensity"
                                )
                                assertTrue(
                                    pose.footY in (metrics.minFootY - 1f)..(metrics.groundY + 1f),

                                    "footY=${pose.footY} out of bounds [${metrics.minFootY - 1f}, ${metrics.groundY + 1f}] in $intensity"
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun emergentBoutSimulatorProducesNonRepeatingActionSequencesAndDivergesAcrossSeeds() {
        val skirmishSnap = BattleTempoSnapshot(
            intensity = BattleIntensity.SKIRMISH,
            updatesInWindow = 2,
            comboCount = 2,
            boostRemainingMs = 0L,
            finisherRemainingMs = 0L,
            tempoMultiplier = 1.2f
        )
        val dt = 0.02f
        val sim7 = EmergentBoutSimulator(seed = 7L)
        val sim99 = EmergentBoutSimulator(seed = 99L)
        var divergedFrames = 0
        for (i in 1..200) {
            val t = i * dt
            val b7 = sim7.step(dt, skirmishSnap, t)
            val b99 = sim99.step(dt, skirmishSnap, t)
            if (kotlin.math.abs(b7.heroA.arenaX - b99.heroA.arenaX) > 2f ||
                b7.heroA.action != b99.heroA.action ||
                b7.heroB.action != b99.heroB.action
            ) {
                divergedFrames++
            }
        }
        assertTrue(divergedFrames >= 20, "Expected distinct seeds to diverge, got divergedFrames=$divergedFrames")

        val longSim = EmergentBoutSimulator(seed = 42L)
        val trace = ArrayList<Pair<EmergentActionKind, EmergentActionKind>>(1800)
        for (i in 1..1800) {
            val b = longSim.step(dt, skirmishSnap, i * dt)
            trace.add(b.heroA.action to b.heroB.action)
        }
        val slices = (0 until 30).map { chunkIdx ->
            trace.subList(chunkIdx * 60, (chunkIdx + 1) * 60).toList()
        }
        assertTrue(
            slices.distinct().size >= 20,

            "Expected non-repeating 60-frame action slices, got ${slices.distinct().size}/30 distinct"
        )
    }

    @Test
    fun emergentBoutSimulatorProducesActiveFootworkCrossUpSideSwapsJumpsAerialBoutsVariedMovesAndClashes() {
        val metrics = resolveStageMetrics(280f, 220f)
        val skirmishSnap = BattleTempoSnapshot(
            intensity = BattleIntensity.SKIRMISH,
            updatesInWindow = 2,
            comboCount = 2,
            boostRemainingMs = 0L,
            finisherRemainingMs = 0L,
            tempoMultiplier = 1.2f
        )
        val climaxSnap = skirmishSnap.copy(
            intensity = BattleIntensity.CLIMAX,
            updatesInWindow = 6,
            boostRemainingMs = 1_000L
        )
        val standoffSnap = skirmishSnap.copy(
            intensity = BattleIntensity.STANDOFF,
            updatesInWindow = 0,
            comboCount = 0
        )
        val dt = 0.02f

        // STANDOFF still exhibits lively horizontal footsies (>20 units travel)
        val standoffSim = EmergentBoutSimulator(seed = 314L)
        var standoffMinX = Float.POSITIVE_INFINITY
        var standoffMaxX = Float.NEGATIVE_INFINITY
        for (i in 1..400) {
            val phaseSec = i * dt
            val bout = standoffSim.step(dt, standoffSnap, phaseSec)
            val f = projectBoutToStage(
                bout = bout,
                matchup = TheaterMatchup.GUAN_YU_VS_QIN_QIONG,
                snapshot = standoffSnap,
                metrics = metrics,
                timing = BoutProjectionTiming(phaseSec = phaseSec, impactPulse = 0f)
            )
            standoffMinX = minOf(standoffMinX, f.heroA.x)
            standoffMaxX = maxOf(standoffMaxX, f.heroA.x)
        }
        assertTrue(
            standoffMaxX - standoffMinX > 20f,

            "Expected standoff footsies span > 20f, got ${standoffMaxX - standoffMinX}"
        )

        // SKIRMISH & CLIMAX sweep full arena, jump high (>=42f lift), execute cross-ups, varied moves, and weapon/beam clashes
        for (snap in listOf(skirmishSnap, climaxSnap)) {
            val sim = EmergentBoutSimulator(seed = 2026L)
            var minAx = Float.POSITIVE_INFINITY
            var maxAx = Float.NEGATIVE_INFINITY
            var minAy = Float.POSITIVE_INFINITY
            var minBy = Float.POSITIVE_INFINITY
            var sawAirborneA = false
            var sawAirborneB = false
            var sawLeftSide = false
            var sawSwappedSide = false
            val movesA = mutableSetOf<FighterMove>()
            val movesB = mutableSetOf<FighterMove>()
            val clashes = mutableSetOf<ClashVisualKind>()

            for (i in 1..1250) {
                val phaseSec = i * dt
                val bout = sim.step(dt, snap, phaseSec)
                if (bout.clashKind != ClashVisualKind.NONE) {
                    clashes.add(bout.clashKind)
                }
                val f = projectBoutToStage(
                    bout = bout,
                    matchup = TheaterMatchup.GUAN_YU_VS_QIN_QIONG,
                    snapshot = snap,
                    metrics = metrics,
                    timing = BoutProjectionTiming(phaseSec = phaseSec, impactPulse = 0.8f)
                )
                minAx = minOf(minAx, f.heroA.x)
                maxAx = maxOf(maxAx, f.heroA.x)
                minAy = minOf(minAy, f.heroA.footY)
                minBy = minOf(minBy, f.heroB.footY)
                movesA.add(f.heroA.move)
                movesB.add(f.heroB.move)
                if (f.heroA.isAirborne) sawAirborneA = true
                if (f.heroB.isAirborne) sawAirborneB = true
                if (f.heroA.x < f.heroB.x - 10f && f.heroA.facing > 0f && f.heroB.facing < 0f) {
                    sawLeftSide = true
                }
                if (f.heroA.x > f.heroB.x + 10f && f.heroA.facing < 0f && f.heroB.facing > 0f) {
                    sawSwappedSide = true
                }
            }

            assertTrue(maxAx - minAx > metrics.stageW * 0.45f, "Expected wide horizontal sweep in ${snap.intensity}")
            assertTrue(sawAirborneA && sawAirborneB, "Expected both fighters airborne in ${snap.intensity}")
            assertTrue(minAy <= metrics.groundY - 42f, "Expected high jump/aerial height for A in ${snap.intensity}")
            assertTrue(minBy <= metrics.groundY - 42f, "Expected high jump/aerial height for B in ${snap.intensity}")
            assertTrue(sawLeftSide && sawSwappedSide, "Expected cross-up side swap in ${snap.intensity}")
            assertTrue(movesA.size >= 5, "Expected >=5 moves for heroA in ${snap.intensity}, got $movesA")
            assertTrue(movesB.size >= 5, "Expected >=5 moves for heroB in ${snap.intensity}, got $movesB")
            assertTrue(clashes.size >= 2, "Expected >=2 distinct ClashVisualKinds in ${snap.intensity}, got $clashes")
        }

        // FINISHER settles fighters cleanly down onto ground (without mid-air launch states)
        val finisherSim = EmergentBoutSimulator(seed = 555L)
        for (i in 1..150) {
            finisherSim.step(dt, climaxSnap, i * dt)
        }
        val finisherSnap = BattleTempoSnapshot(
            intensity = BattleIntensity.FINISHER,
            updatesInWindow = 0,
            comboCount = 5,
            boostRemainingMs = 0L,
            finisherRemainingMs = 0L,
            tempoMultiplier = 0.25f
        )
        lateinit var settled: BoutChoreographyFrame
        for (i in 1..90) {
            val phaseSec = 3.0f + i * dt
            val bout = finisherSim.step(dt, finisherSnap, phaseSec)
            settled = projectBoutToStage(
                bout = bout,
                matchup = TheaterMatchup.GUAN_YU_VS_QIN_QIONG,
                snapshot = finisherSnap,
                metrics = metrics,
                timing = BoutProjectionTiming(phaseSec = phaseSec, impactPulse = 0f)
            )
        }
        assertEquals(FighterMove.FINISHER_POSE, settled.heroA.move)
        assertFalse(settled.heroA.isAirborne)
        assertEquals(metrics.groundY, settled.heroA.footY, 0.5f)
        assertEquals(FighterMove.FINISHER_POSE, settled.heroB.move)
        assertFalse(settled.heroB.isAirborne)
        assertEquals(metrics.groundY, settled.heroB.footY, 0.5f)
    }

    @Test
    fun transformFighterPointMatchesMirrorAndSpinConventions() {
        val pivotX = 100f
        val pivotY = 100f

        // Identity
        val (ix, iy) = transformFighterPoint(110f, 80f, FighterTransform(pivotX, pivotY, mirrorX = false, spinDeg = 0f))
        assertEquals(110f, ix, 1e-4f)
        assertEquals(80f, iy, 1e-4f)

        // Horizontal mirror around pivotX
        val (mx, my) = transformFighterPoint(110f, 80f, FighterTransform(pivotX, pivotY, mirrorX = true, spinDeg = 0f))
        assertEquals(90f, mx, 1e-4f)
        assertEquals(80f, my, 1e-4f)

        // Forward 90-deg spin while unmirrored (clockwise)
        val (rx, ry) = transformFighterPoint(
            110f,
            80f,
            FighterTransform(pivotX, pivotY, mirrorX = false, spinDeg = 90f)
        )
        assertEquals(120f, rx, 1e-4f)
        assertEquals(110f, ry, 1e-4f)

        // Forward 90-deg spin while mirrored (symmetric counter-clockwise in world space)
        val (mrx, mry) = transformFighterPoint(
            110f,
            80f,
            FighterTransform(pivotX, pivotY, mirrorX = true, spinDeg = 90f)
        )
        assertEquals(80f, mrx, 1e-4f)
        assertEquals(110f, mry, 1e-4f)

        // 180-deg and 360-deg full somersault checks
        val (x180, y180) = transformFighterPoint(
            110f,
            80f,
            FighterTransform(pivotX, pivotY, mirrorX = false, spinDeg = 180f)
        )
        assertEquals(90f, x180, 1e-3f)
        assertEquals(120f, y180, 1e-3f)

        val (x360, y360) = transformFighterPoint(
            110f,
            80f,
            FighterTransform(pivotX, pivotY, mirrorX = true, spinDeg = 360f)
        )
        assertEquals(90f, x360, 1e-3f)
        assertEquals(80f, y360, 1e-3f)
    }

    @Test
    fun interruptedDefenderNeverLandsPhantomCounterHitAndHighAerialClashProjectsAboveFeet() {
        // Seed 78 regression: an interrupted attacker transitioning into HIT_LAUNCHED/HIT_STAGGER
        // on a step must never retaliate against the attacker on that same step.
        val skirmishSnap = BattleTempoSnapshot(
            intensity = BattleIntensity.SKIRMISH,
            updatesInWindow = 2,
            comboCount = 2,
            boostRemainingMs = 0L,
            finisherRemainingMs = 0L,
            tempoMultiplier = 1f
        )
        val sim78 = EmergentBoutSimulator(seed = 78L)
        var prevA = sim78.snapshot().heroA
        var prevB = sim78.snapshot().heroB
        val dt = 0.02f
        for (stepIdx in 1..20_000) {
            val bout = sim78.step(deltaSec = dt, snapshot = skirmishSnap, phaseSec = stepIdx * dt)
            val aNewlyHit = (
                bout.heroA.action == EmergentActionKind.HIT_LAUNCHED ||
                    bout.heroA.action == EmergentActionKind.HIT_STAGGER
                ) &&
                prevA.action != EmergentActionKind.HIT_LAUNCHED &&
                prevA.action != EmergentActionKind.HIT_STAGGER
            val bNewlyHit = (
                bout.heroB.action == EmergentActionKind.HIT_LAUNCHED ||
                    bout.heroB.action == EmergentActionKind.HIT_STAGGER
                ) &&
                prevB.action != EmergentActionKind.HIT_LAUNCHED &&
                prevB.action != EmergentActionKind.HIT_STAGGER
            assertFalse(
                aNewlyHit && bNewlyHit,

                "Mutual single-step hitstun regression at step=$stepIdx (A=${bout.heroA.action}, B=${bout.heroB.action})"
            )
            prevA = bout.heroA
            prevB = bout.heroB
        }

        // Clash projection regression: foot elevation is projected separately from silhouette contact height
        val tallMetrics = resolveStageMetrics(220f, 340f)
        val shortMetrics = resolveStageMetrics(280f, 180f)
        val baseBout = sim78.snapshot()
        val aerialBout = baseBout.copy(
            heroA = baseBout.heroA.copy(elev = 108f),
            heroB = baseBout.heroB.copy(elev = 108f),
            clashKind = ClashVisualKind.AIR_CLASH_BURST,
            clashArenaX = 130f,
            clashElev = 108f,
            clashContactOffset = 44f,
            clashPower = 0.9f
        )
        for (metrics in listOf(tallMetrics, shortMetrics)) {
            val frame = projectBoutToStage(
                bout = aerialBout,
                matchup = TheaterMatchup.GUAN_YU_VS_QIN_QIONG,
                snapshot = skirmishSnap,
                metrics = metrics,
                timing = BoutProjectionTiming(phaseSec = 0.5f, impactPulse = 0.8f)
            )
            assertTrue(
                frame.clashY <= frame.heroA.footY - 30f,

                "Expected aerial clash above feet on $metrics: clashY=${frame.clashY}, footYA=${frame.heroA.footY}"
            )
        }

        val groundedBout = aerialBout.copy(
            heroA = baseBout.heroA.copy(elev = 0f),
            heroB = baseBout.heroB.copy(elev = 0f),
            clashKind = ClashVisualKind.HEAVY_HIT_CROSS,
            clashElev = 0f,
            clashContactOffset = 44f
        )
        val groundedTall = projectBoutToStage(
            bout = groundedBout,
            matchup = TheaterMatchup.GUAN_YU_VS_QIN_QIONG,
            snapshot = skirmishSnap,
            metrics = tallMetrics,
            timing = BoutProjectionTiming(phaseSec = 0.5f, impactPulse = 0.8f)
        )
        val groundedShort = projectBoutToStage(
            bout = groundedBout,
            matchup = TheaterMatchup.GUAN_YU_VS_QIN_QIONG,
            snapshot = skirmishSnap,
            metrics = shortMetrics,
            timing = BoutProjectionTiming(phaseSec = 0.5f, impactPulse = 0.8f)
        )
        assertEquals(44f, tallMetrics.groundY - groundedTall.clashY, 0.5f)
        assertEquals(44f, shortMetrics.groundY - groundedShort.clashY, 0.5f)
    }
}
