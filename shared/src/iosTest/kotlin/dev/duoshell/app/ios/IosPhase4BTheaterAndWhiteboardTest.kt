/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ios

import dev.duoime.core.model.FeedbackKey
import dev.duoime.core.model.FeedbackZone
import dev.duoime.core.model.KeyAction
import dev.duoshell.app.ime.duo.feedbackKeyToDuoShellSpec
import dev.duoshell.app.ime.duo.shouldRecordDuoImeTheaterStrike
import dev.duoshell.app.platform.InMemorySettingsKeyValueStore
import dev.duoshell.app.settings.AppSettingsRepository
import dev.duoshell.app.settings.TheaterMatchup
import dev.duoshell.app.settings.TheaterRotationMode
import dev.duoshell.app.ui.components.IntegratedKeyboardMountContext
import dev.duoshell.app.ui.components.TheaterDeckSide
import dev.duoshell.app.ui.components.TheaterKeyImpulseKind
import dev.duoshell.app.ui.components.TheaterSignalBus
import dev.duoshell.app.ui.components.WhiteboardInputOwner
import dev.duoshell.app.ui.components.currentWallClockTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class IosPhase4BTheaterAndWhiteboardTest {
    @Test
    fun nsCalendarWallClockReturnsBoundedTimeAndDelay() {
        val now = currentWallClockTime()
        assertTrue(now.hour in 0..23)
        assertTrue(now.minute in 0..59)
        assertTrue(now.msUntilNextMinute in 1L..60_000L)
    }

    @Test
    fun modalHostControllerTracksExpandedWhiteboardAndClearsOnDismissAll() {
        val controller = IosModalHostController()
        assertFalse(controller.isModalPresented.value)
        controller.expandedWhiteboardOpen = true
        assertTrue(controller.isModalPresented.value)
        assertTrue(controller.expandedWhiteboardOpen)
        controller.dismissAll()
        assertFalse(controller.expandedWhiteboardOpen)
        assertFalse(controller.isModalPresented.value)
    }

    @Test
    fun layoutActionsUpdateTheaterMatchupAndPinRotationSelection() {
        val store = InMemorySettingsKeyValueStore()
        val settingsRepo = AppSettingsRepository(store = store, isEinkDevice = false)
        val signals = TheaterSignalBus()
        val controller = IosDuoShellSessionController(
            transportFactory = null,
            credentialStore = InMemoryIosCredentialStoreBridge(),
            profileStore = store
        )
        val runtime = IosDeckInputRuntime(
            sessionController = controller,
            settingsRepo = settingsRepo,
            feedbackBridge = DefaultIosHostFeedbackBridge()
        )
        try {
            val actions = createIosDeckLayoutActions(settingsRepo, runtime, theaterSignals = signals)

            actions.onSelectTheaterMatchup(TheaterMatchup.CYBER_BONGO_CAT)
            assertEquals(TheaterMatchup.CYBER_BONGO_CAT, settingsRepo.settings.value.theaterMatchup)
            assertEquals(1L, signals.manualJumpSeq.value)

            actions.onSelectTheaterRotationMode(TheaterRotationMode.ALL, null)
            assertEquals(TheaterRotationMode.ALL, settingsRepo.settings.value.theaterRotationMode)

            actions.onSelectTheaterRotationMode(TheaterRotationMode.OFF, TheaterMatchup.SKY_SAKURA_ISLAND)
            assertEquals(TheaterRotationMode.OFF, settingsRepo.settings.value.theaterRotationMode)
            assertEquals(TheaterMatchup.SKY_SAKURA_ISLAND, settingsRepo.settings.value.theaterMatchup)
        } finally {
            runtime.dispose()
            controller.dispose()
        }
    }

    @Test
    fun keyboardHostCallbacksFilterZonesAndClassifyTheaterImpulses() {
        val signals = TheaterSignalBus()
        val callbacks = createIosKeyboardHostCallbacks(
            feedbackBridge = DefaultIosHostFeedbackBridge(),
            onKeyStrike = {},
            onDismiss = {},
            onFeedbackKeyTap = { key ->
                if (shouldRecordDuoImeTheaterStrike(key, isRepeat = false)) {
                    signals.recordKeySpec(feedbackKeyToDuoShellSpec(key))
                }
            }
        )
        callbacks.onFeedbackKey(FeedbackKey(KeyAction.ClearPreedit, "CAND", FeedbackZone.CANDIDATE))
        callbacks.onFeedbackKey(FeedbackKey(KeyAction.ClearPreedit, "BAR", FeedbackZone.TOOLBAR))
        assertEquals(null, signals.latestImpulse.value)

        callbacks.onFeedbackKey(FeedbackKey(KeyAction.Letter('a'), "a", FeedbackZone.LETTER))
        val first = signals.latestImpulse.value
        assertEquals(TheaterKeyImpulseKind.TAP_STRIKE, first?.kind)
        assertEquals(TheaterDeckSide.LEFT, first?.side)

        callbacks.onFeedbackKey(FeedbackKey(KeyAction.Letter('b'), "b", FeedbackZone.LETTER))
        val second = signals.latestImpulse.value
        assertEquals(TheaterKeyImpulseKind.TAP_STRIKE, second?.kind)
        assertEquals(TheaterDeckSide.RIGHT, second?.side)

        callbacks.onFeedbackKey(FeedbackKey(KeyAction.Enter, "↵", FeedbackZone.ENTER))
        val enter = signals.latestImpulse.value
        assertEquals(TheaterKeyImpulseKind.HEAVY_ENTER, enter?.kind)
        val seqAfterEnter = enter?.seq

        callbacks.onRepeatFeedbackKey(FeedbackKey(KeyAction.Backspace, "⌫", FeedbackZone.BACKSPACE))
        assertEquals(seqAfterEnter, signals.latestImpulse.value?.seq)
    }

    @Test
    fun resolveIosWhiteboardInputOwnerRespectsModalAndFallback() {
        val ctx = IntegratedKeyboardMountContext(
            isIntegratedDuoIme = true,
            deckVisible = true,
            dualScreenActive = false,
            isSingleScreenOverlay = false,
            isPortraitLayout = false,
            dualScreenBoardActive = false,
            portraitBoardActive = false
        )
        assertEquals(
            WhiteboardInputOwner.FULLSCREEN_MODAL,
            resolveIosWhiteboardInputOwner(ctx, duoUiState = null, modalOpen = true)
        )
        assertEquals(
            WhiteboardInputOwner.BAY_STRIP,
            resolveIosWhiteboardInputOwner(ctx, duoUiState = null, modalOpen = false)
        )
    }
}
