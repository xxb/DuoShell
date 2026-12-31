/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ios

import dev.duoshell.app.platform.InMemorySettingsKeyValueStore
import dev.duoshell.app.settings.AppSettingsRepository
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.ui.components.formatCurrentLocalClockHm
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class IosPhase4ABayAndScreensaverTest {
    @Test
    fun formatCurrentLocalClockHmProducesZeroPadded24HourTime() {
        val formatted = formatCurrentLocalClockHm()
        assertTrue(Regex("^\\d{2}:\\d{2}$").matches(formatted), "Unexpected clock format: $formatted")
    }

    @Test
    fun modalControllerTracksForegroundAndScreensaverPresentation() {
        val controller = IosModalHostController()
        assertTrue(controller.isAppForeground.value)
        assertFalse(controller.isModalPresented.value)

        controller.setAppForeground(false)
        assertFalse(controller.isAppForeground.value)
        controller.setAppForeground(true)
        assertTrue(controller.isAppForeground.value)

        controller.updateScreensaverActive(true)
        assertFalse(controller.isModalPresented.value)
        assertTrue(controller.isScreensaverActive)
        assertTrue(controller.notifyHardwareInteraction())
        assertEquals(1L, controller.hardwareInteractionSeq.value)
        assertFalse(controller.isScreensaverActive)
        assertFalse(controller.notifyHardwareInteraction())
        assertEquals(2L, controller.hardwareInteractionSeq.value)
        controller.updateScreensaverActive(false)
        assertFalse(controller.isModalPresented.value)
        assertFalse(controller.isScreensaverActive)
    }

    @Test
    fun deckLayoutActionsUpdateBayModulesAndPortraitDrawer() {
        val repo = AppSettingsRepository(store = InMemorySettingsKeyValueStore(), isEinkDevice = false)
        val controller = IosDuoShellSessionController(
            transportFactory = null,
            credentialStore = InMemoryIosCredentialStoreBridge(),
            profileStore = InMemorySettingsKeyValueStore()
        )
        val runtime = IosDeckInputRuntime(controller, repo, DefaultIosHostFeedbackBridge())
        val visibilityHost = IosDeckVisibilityHost()
        val actions = createIosDeckLayoutActions(repo, runtime, visibilityHost)

        actions.onSelectPrimaryBayModule(DeckBayModule.QUICK_SHELF)
        assertEquals(DeckBayModule.QUICK_SHELF, repo.settings.value.primaryBayModule)

        actions.onSelectLeftSplitBayModule(DeckBayModule.TRACKPAD)
        assertEquals(DeckBayModule.TRACKPAD, repo.settings.value.leftSplitBayModule)

        actions.onTogglePortraitBayExpanded()
        assertTrue(visibilityHost.state.portraitBoardActive)
        actions.onSelectPortraitBayModule(DeckBayModule.TRACKPAD)
        assertEquals(DeckBayModule.TRACKPAD, repo.settings.value.portraitBayModule)
        actions.onSetPortraitBayExpanded(false)
        assertFalse(visibilityHost.state.portraitBoardActive)

        runtime.dispose()
        controller.dispose()
    }
}
