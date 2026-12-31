/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import dev.duoime.core.sketch.SketchColorId
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.platform.DuoShellPlatformCapabilities
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.TheaterMatchup
import dev.duoshell.app.settings.TheaterRotationMode
import dev.duoshell.app.ui.components.SketchStatusCode
import dev.duoshell.app.ui.components.TheaterDeckSide
import dev.duoshell.app.ui.components.TheaterKeyImpulseKind
import dev.duoshell.app.ui.components.TheaterSignalBus
import dev.duoshell.app.ui.components.WhiteboardInputOwner
import dev.duoshell.app.ui.components.mapDuoColorIdToPhysicsColorIdx
import dev.duoshell.app.ui.components.resolveSupportedBayModule
import dev.duoshell.app.ui.components.resolveWhiteboardInputOwner
import dev.duoshell.app.ui.i18n.AppStringsEn
import dev.duoshell.app.ui.i18n.AppStringsZhCn
import dev.duoshell.app.ui.i18n.AppStringsZhTw
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class SharedPhase4BTheaterAndWhiteboardTest {
    @Test
    fun iosCapabilitiesEnableWhiteboardTheaterTelemetryAndLiveBoard() {
        val iosCaps = DuoShellPlatformCapabilities.IosDefault
        assertTrue(DeckBayModule.WHITEBOARD in iosCaps.supportedBayModules)
        assertTrue(DeckBayModule.THEATER in iosCaps.supportedBayModules)
        assertTrue(DeckBayModule.TELEMETRY in iosCaps.supportedBayModules)
        assertTrue(DeckBayModule.LIVE_BOARD in iosCaps.supportedBayModules)
        assertEquals(
            DeckBayModule.TELEMETRY,
            resolveSupportedBayModule(DeckBayModule.TELEMETRY, iosCaps, allowNone = true, DeckBayModule.WHITEBOARD)
        )
        assertEquals(
            DeckBayModule.THEATER,
            resolveSupportedBayModule(DeckBayModule.THEATER, iosCaps, allowNone = false, DeckBayModule.WHITEBOARD)
        )
    }

    @Test
    fun clipboardPngCopiedStatusIsLocalizedAcrossAllLanguages() {
        val en = AppStringsEn.sketchStatusMessage(SketchStatusCode.CLIPBOARD_PNG_COPIED)
        val cn = AppStringsZhCn.sketchStatusMessage(SketchStatusCode.CLIPBOARD_PNG_COPIED)
        val tw = AppStringsZhTw.sketchStatusMessage(SketchStatusCode.CLIPBOARD_PNG_COPIED)
        assertTrue(en.isNotBlank() && cn.isNotBlank() && tw.isNotBlank())
        assertNotEquals(en, cn)
        assertNotEquals(en, tw)
    }

    @Test
    fun applySketchSceneSwitchesWhiteboardSlotAndDisablesIncompatibleRotation() {
        val initial = AppSettings(
            handMode = DeckHandMode.SPLIT,
            primaryBayModule = DeckBayModule.WHITEBOARD,
            leftSplitBayModule = DeckBayModule.QUICK_SHELF,
            theaterRotationMode = TheaterRotationMode.EINK_INK
        )
        val updated = applySketchSceneToTheaterSettings(
            current = initial,
            sceneJson = """{"v":1}""",
            switchActiveWhiteboardSlot = true
        )
        assertEquals(TheaterMatchup.SKETCH_PHYSICS_SANDBOX, updated.theaterMatchup)
        assertEquals(TheaterRotationMode.OFF, updated.theaterRotationMode)
        assertEquals(DeckBayModule.THEATER, updated.primaryBayModule)
        assertEquals("""{"v":1}""", updated.sketchTheaterSceneJson)
    }

    @Test
    fun theaterSignalBusRoutesDisplayedOwnersAndControlImpulses() {
        val bus = TheaterSignalBus()
        val ownerA = Any()
        val ownerB = Any()
        bus.reportDisplayedMatchup(ownerA, TheaterMatchup.GUAN_YU_VS_QIN_QIONG)
        bus.reportDisplayedMatchup(ownerB, TheaterMatchup.EINK_ZEN_BAMBOO)
        assertEquals(TheaterMatchup.EINK_ZEN_BAMBOO, bus.displayedMatchup.value)
        bus.clearDisplayedMatchup(ownerB)
        assertEquals(TheaterMatchup.GUAN_YU_VS_QIN_QIONG, bus.displayedMatchup.value)

        bus.recordKeySpec(KeySpec(label = "ENT", action = "ENTER"))
        assertEquals(TheaterKeyImpulseKind.HEAVY_ENTER, bus.latestImpulse.value?.kind)
        bus.recordControlBytes(byteArrayOf(0x03))
        assertEquals(TheaterKeyImpulseKind.INTERRUPT_PARRY, bus.latestImpulse.value?.kind)
        assertEquals(TheaterDeckSide.LEFT, bus.latestImpulse.value?.side)
    }

    @Test
    fun duoImeFeedbackFilteringAndAlternatingTheaterStrikesWorkInCommonMain() {
        assertTrue(
            dev.duoshell.app.ime.duo.shouldRecordDuoImeTheaterStrike(
                dev.duoime.core.model.FeedbackKey(
                    dev.duoime.core.model.KeyAction.Enter,
                    "↵",
                    dev.duoime.core.model.FeedbackZone.ENTER
                ),
                isRepeat = false
            )
        )
        assertEquals(
            false,
            dev.duoshell.app.ime.duo.shouldRecordDuoImeTheaterStrike(
                dev.duoime.core.model.FeedbackKey(
                    dev.duoime.core.model.KeyAction.ClearPreedit,
                    "c",
                    dev.duoime.core.model.FeedbackZone.CANDIDATE
                ),
                isRepeat = false
            )
        )
        assertEquals(
            "SPECIAL:ENTER",
            dev.duoshell.app.ime.duo.feedbackKeyToDuoShellSpec(
                dev.duoime.core.model.FeedbackKey(
                    dev.duoime.core.model.KeyAction.Enter,
                    "",
                    dev.duoime.core.model.FeedbackZone.ENTER
                )
            ).action
        )

        val bus = TheaterSignalBus()
        bus.recordKeySpec(KeySpec(label = "ESC", action = "SPECIAL:ESCAPE"))
        assertEquals(TheaterKeyImpulseKind.INTERRUPT_PARRY, bus.latestImpulse.value?.kind)
        assertEquals(1L, bus.latestImpulse.value?.seq)

        bus.recordAlternatingStrike()
        val firstAlt = bus.latestImpulse.value
        assertEquals(2L, firstAlt?.seq)
        assertEquals(TheaterDeckSide.RIGHT, firstAlt?.side)

        bus.recordAlternatingStrike()
        val secondAlt = bus.latestImpulse.value
        assertEquals(3L, secondAlt?.seq)
        assertEquals(TheaterDeckSide.LEFT, secondAlt?.side)

        bus.recordKeySpec(KeySpec(label = "a", action = "CHAR:a"))
        val letterOne = bus.latestImpulse.value
        bus.recordKeySpec(KeySpec(label = "b", action = "CHAR:b"))
        val letterTwo = bus.latestImpulse.value
        assertEquals(4L, letterOne?.seq)
        assertEquals(5L, letterTwo?.seq)
        assertNotEquals(letterOne?.side, letterTwo?.side)
    }

    @Test
    fun whiteboardOwnershipAndColorMappingMatchContract() {
        assertEquals(WhiteboardInputOwner.FULLSCREEN_MODAL, resolveWhiteboardInputOwner(true, true))
        assertEquals(WhiteboardInputOwner.KEYBOARD_PANEL, resolveWhiteboardInputOwner(false, true))
        assertEquals(WhiteboardInputOwner.BAY_STRIP, resolveWhiteboardInputOwner(false, false))
        assertEquals(0, mapDuoColorIdToPhysicsColorIdx(SketchColorId.ACCENT_CYAN))
        assertEquals(1, mapDuoColorIdToPhysicsColorIdx(SketchColorId.ACCENT_RED))
        assertEquals(2, mapDuoColorIdToPhysicsColorIdx(SketchColorId.ACCENT_AMBER))
        assertEquals(3, mapDuoColorIdToPhysicsColorIdx(SketchColorId.INK_PRIMARY))
    }
}
