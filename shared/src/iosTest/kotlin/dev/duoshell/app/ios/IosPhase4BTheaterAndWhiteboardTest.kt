/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ios

import dev.duoshell.app.platform.InMemorySettingsStore
import dev.duoshell.app.settings.AppSettingsRepository
import dev.duoshell.app.settings.TheaterMatchup
import dev.duoshell.app.settings.TheaterRotationMode
import dev.duoshell.app.ui.components.IntegratedKeyboardMountContext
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
        val store = InMemorySettingsStore()
        val settingsRepo = AppSettingsRepository(store = store, isEinkDevice = false)
        val signals = TheaterSignalBus()
        val runtime = IosDeckInputRuntime(
            sessionController = IosDuoShellSessionController(
                transportFactory = null,
                credentialStore = InMemoryIosCredentialStoreBridge(),
                profileStore = store
            ),
            settingsRepo = settingsRepo,
            feedbackBridge = DefaultIosHostFeedbackBridge()
        )
        val actions = createIosDeckLayoutActions(settingsRepo, runtime, theaterSignals = signals)

        actions.onSelectTheaterMatchup(TheaterMatchup.CYBER_BONGO_CAT)
        assertEquals(TheaterMatchup.CYBER_BONGO_CAT, settingsRepo.settings.value.theaterMatchup)
        assertEquals(1L, signals.manualJumpSeq.value)

        actions.onSelectTheaterRotationMode(TheaterRotationMode.ALL, null)
        assertEquals(TheaterRotationMode.ALL, settingsRepo.settings.value.theaterRotationMode)

        actions.onSelectTheaterRotationMode(TheaterRotationMode.OFF, TheaterMatchup.SKY_SAKURA_ISLAND)
        assertEquals(TheaterRotationMode.OFF, settingsRepo.settings.value.theaterRotationMode)
        assertEquals(TheaterMatchup.SKY_SAKURA_ISLAND, settingsRepo.settings.value.theaterMatchup)
        runtime.dispose()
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
