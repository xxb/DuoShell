/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import dev.duoshell.app.platform.DuoShellPlatformCapabilities
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.settings.IdleProtectionStage
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ui.components.DeckBayRenderMode
import dev.duoshell.app.ui.components.LaptopTrackpadGestureEngine
import dev.duoshell.app.ui.components.QuickShelfEntryKind
import dev.duoshell.app.ui.components.QuickShelfLogic
import dev.duoshell.app.ui.components.ScreensaverStatusInput
import dev.duoshell.app.ui.components.TrackpadGestureAction
import dev.duoshell.app.ui.components.TrackpadPointerSample
import dev.duoshell.app.ui.components.buildScreensaverStatusLines
import dev.duoshell.app.ui.components.formatQuietDuration
import dev.duoshell.app.ui.components.halton
import dev.duoshell.app.ui.components.resolveDeckBayRenderMode
import dev.duoshell.app.ui.components.resolveSupportedBayModule
import dev.duoshell.app.ui.components.sanitizeScreensaverBrightness
import dev.duoshell.app.ui.components.supportedDeckBayModules
import dev.duoshell.app.ui.i18n.AppStringsEn
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SharedPhase4AModuleBayAndOledTest {
    @Test
    fun bayCapabilityFilteringAndRenderModesMatchContract() {
        val iosCaps = DuoShellPlatformCapabilities.IosDefault
        assertEquals(
            listOf(
                DeckBayModule.WHITEBOARD,
                DeckBayModule.TRACKPAD,
                DeckBayModule.QUICK_SHELF,
                DeckBayModule.THEATER,
                DeckBayModule.NONE
            ),
            supportedDeckBayModules(iosCaps, allowNone = true)
        )
        assertEquals(
            listOf(
                DeckBayModule.WHITEBOARD,
                DeckBayModule.TRACKPAD,
                DeckBayModule.QUICK_SHELF,
                DeckBayModule.THEATER
            ),
            supportedDeckBayModules(iosCaps, allowNone = false)
        )
        assertEquals(
            DeckBayModule.WHITEBOARD,
            resolveSupportedBayModule(DeckBayModule.WHITEBOARD, iosCaps, allowNone = true)
        )
        assertEquals(
            DeckBayModule.THEATER,
            resolveSupportedBayModule(DeckBayModule.THEATER, iosCaps, allowNone = true)
        )
        assertEquals(
            DeckBayModule.QUICK_SHELF,
            resolveSupportedBayModule(
                requested = DeckBayModule.TELEMETRY,
                capabilities = iosCaps,
                allowNone = true,
                fallback = DeckBayModule.QUICK_SHELF
            )
        )
        assertEquals(
            DeckBayModule.WHITEBOARD,
            resolveSupportedBayModule(
                requested = DeckBayModule.LIVE_BOARD,
                capabilities = iosCaps,
                allowNone = true,
                fallback = DeckBayModule.WHITEBOARD
            )
        )
        assertEquals(DeckBayModule.NONE, resolveSupportedBayModule(DeckBayModule.NONE, iosCaps, allowNone = true))
        assertEquals(DeckBayModule.TRACKPAD, resolveSupportedBayModule(DeckBayModule.NONE, iosCaps, allowNone = false))
        assertEquals(DeckBayRenderMode.SPACER, resolveDeckBayRenderMode(18f, 120f))
        assertEquals(DeckBayRenderMode.COMPACT_ROW, resolveDeckBayRenderMode(36f, 120f))
        assertEquals(DeckBayRenderMode.FULL, resolveDeckBayRenderMode(120f, 120f))
    }

    @Test
    fun trackpadGestureEngineSupportsTapMoveAndTwoFingerClick() {
        val engine = LaptopTrackpadGestureEngine()
        assertTrue(engine.startGesture(listOf(TrackpadPointerSample(1L, 10f, 10f)), 100L, false).isEmpty())
        assertEquals(listOf(TrackpadGestureAction.PrimaryClick), engine.updatePointers(emptyList(), 180L, false))

        engine.startGesture(listOf(TrackpadPointerSample(1L, 0f, 0f), TrackpadPointerSample(2L, 20f, 0f)), 300L, false)
        assertEquals(listOf(TrackpadGestureAction.SecondaryClick), engine.updatePointers(emptyList(), 380L, false))
    }

    @Test
    fun quickShelfLogicFiltersPasswordsAndFormatsPaths() {
        assertFalse(QuickShelfLogic.shouldRecordClipboardText("secret", isPasswordPromptActive = true))
        assertTrue(QuickShelfLogic.shouldRecordClipboardText("ls -la", isPasswordPromptActive = false))
        assertEquals(
            "…/config.yaml",
            QuickShelfLogic.formatEntryPreview(
                "/very/long/directory/structure/that/exceeds/limit/config.yaml",
                QuickShelfEntryKind.PATH,
                24
            )
        )
        val entries = QuickShelfLogic.recordShelfEntry(emptyList(), "  /tmp/a.txt ", QuickShelfEntryKind.PATH)
        assertEquals(1, entries.size)
        assertEquals("/tmp/a.txt", entries[0].text)
    }

    @Test
    fun oledScreensaverStateAndModelsWorkInCommonMain() {
        var nowMs = 1_000L
        val settings = AppSettings(deckAutoDimSeconds = 10, oledScreensaverSeconds = 20)
        val state = OledScreensaverState(clockMs = { nowMs }, initialSettings = settings)
        assertEquals(IdleProtectionStage.ACTIVE, state.protectionStage)
        nowMs = 12_000L
        state.tickIdleCheck()
        assertEquals(IdleProtectionStage.DECK_DIMMED, state.protectionStage)
        nowMs = 22_000L
        state.tickIdleCheck()
        assertEquals(IdleProtectionStage.SCREENSAVER, state.protectionStage)
        state.dismissScreensaver()
        assertEquals(IdleProtectionStage.ACTIVE, state.protectionStage)

        assertEquals(0.5f, halton(1, 2))
        assertEquals("0s", formatQuietDuration(0L))
        assertEquals("1m", formatQuietDuration(60_000L))
        assertEquals("1h 5m", formatQuietDuration(3_900_000L))
        assertEquals(0.15f, sanitizeScreensaverBrightness(Float.NaN))
        val lines = buildScreensaverStatusLines(
            ScreensaverStatusInput("09:30", "devbox", ConnectionState.CONNECTED, 1_000L, 2_000L),
            AppStringsEn
        )
        assertTrue(lines.isOutputActive)
        assertTrue(lines.primaryLine.contains("devbox"))
    }
}
