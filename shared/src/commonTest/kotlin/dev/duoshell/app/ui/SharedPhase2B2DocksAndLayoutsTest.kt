/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import dev.duoime.core.model.KeyAction
import dev.duoime.core.protocol.ExtensionActionType
import dev.duoime.core.protocol.ExtensionToolbarButton
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.ime.duo.DuoShellTerminalExtensionSpec
import dev.duoshell.app.ime.duo.IntegratedExtensionButtonRouter
import dev.duoshell.app.ime.duo.IntegratedExtensionRouterHooks
import dev.duoshell.app.ime.duo.TerminalKeyCodeMap
import dev.duoshell.app.platform.DuoShellPlatformCapabilities
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.settings.DockToolAction
import dev.duoshell.app.ui.dock.DockButtonStyleEnv
import dev.duoshell.app.ui.dock.SharedDockToolCallbacks
import dev.duoshell.app.ui.dock.SharedDockToolState
import dev.duoshell.app.ui.dock.buildMergedDockButtonSpecs
import dev.duoshell.app.ui.dock.buildRightDockButtonSpecs
import dev.duoshell.app.ui.dock.buildStreamlinedDockButtonSpecs
import dev.duoshell.app.ui.i18n.AppStringsEn
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import dev.duoshell.terminal.TerminalEmulator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private class Phase2B2RecordingSink : DeckTerminalSink {
    override val emulator = TerminalEmulator(initialCols = 80, initialRows = 24)
    val sent = mutableListOf<ByteArray>()

    override fun sendBytes(bytes: ByteArray) {
        sent += bytes.copyOf()
    }

    override fun clearScreenAndScrollback() = Unit

    fun sentUtf8(): String = sent.joinToString("") { it.decodeToString() }
}

class SharedPhase2B2DocksAndLayoutsTest {
    @Test
    fun extensionRouterDispatchesSideRailKeysAndThrottlesPageTurns() {
        val emulator = TerminalEmulator(initialCols = 80, initialRows = 24)
        val actions = mutableListOf<KeyAction>()
        val terminalKeys = mutableListOf<Int>()
        var englishResets = 0
        var nowMs = 1_000L
        var selectionActive = false

        val router = IntegratedExtensionButtonRouter(
            hooks = IntegratedExtensionRouterHooks(
                emulatorProvider = { emulator },
                hasActiveModifier = { false },
                isSelectionActive = { selectionActive },
                dispatchGuardedKey = { _, onPassThrough -> onPassThrough() },
                dispatchExtensionButton = {},
                dispatchKeyAction = { actions += it },
                sendTerminalKey = { terminalKeys += it },
                setLanguageEnglish = { englishResets++ }
            ),
            clockMs = { nowMs }
        )

        router.dispatchSideRailKey(KeySpec("/", action = "ASCII_SYMBOL:/"))
        router.dispatchSideRailKey(KeySpec("^C", action = "CTRL_CHAR:c"))
        router.dispatchSideRailKey(KeySpec("ESC", action = "SPECIAL:ESCAPE"))

        assertEquals(KeyAction.Text("/"), actions[0])
        assertEquals(
            KeyAction.Code(TerminalKeyCodeMap.KEYCODE_A + 2, TerminalKeyCodeMap.META_CTRL_ON),
            actions[1]
        )
        assertEquals(listOf(TerminalKeyCodeMap.KEYCODE_ESCAPE), terminalKeys)
        assertEquals(1, englishResets)

        val pgUp = ExtensionToolbarButton(
            id = DuoShellTerminalExtensionSpec.BUTTON_PGUP_ID,
            label = "PgUp",
            actionType = ExtensionActionType.SEND_KEY,
            value = TerminalKeyCodeMap.KEYCODE_PAGE_UP.toString()
        )
        // Enter alt-buffer/TUI mode so idle page turn emits key events.
        emulator.processText("\u001B[?1049h")
        router.handleExtensionButton(pgUp)
        nowMs += 20L
        router.handleExtensionButton(pgUp)
        assertEquals(2, terminalKeys.size) // second call throttled (< 55ms)

        nowMs += 60L
        router.handleExtensionButton(pgUp)
        assertEquals(3, terminalKeys.size)

        selectionActive = true
        nowMs += 100L
        router.handleExtensionButton(pgUp)
        assertEquals(3, terminalKeys.size) // throttled (< 180ms when selection active)

        nowMs += 100L
        router.handleExtensionButton(pgUp)
        assertEquals(4, terminalKeys.size)
    }

    @Test
    fun keySessionListenerForwardsKeyEventsAndPressTokens() {
        val sink = Phase2B2RecordingSink()
        val marks = mutableListOf<Unit>()
        val impulses = mutableListOf<String>()
        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { null },
            preferredChineseSchemeProvider = { LiteSchemaMode.QUANPIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { _, _ -> }
        )
        val listener = createDeckKeySessionListener(
            dispatcher = dispatcher,
            onMarkInteraction = { marks += Unit },
            onRecordKeyImpulse = { impulses += it.action }
        )
        val token = Any()
        val keyA = KeySpec("a", action = "CHAR:a")
        listener.onKeyDown(keyA, token)
        listener.onKeyUp(keyA, cancelled = false, pressToken = token)

        assertEquals("a", sink.sentUtf8())
        assertEquals(listOf("CHAR:a"), impulses)
        assertEquals(2, marks.size)
    }

    @Test
    fun iosDockSpecsExposeHandModeAndLayoutLockWhileGatingAndroidOnlyTools() {
        val tokens = themeSurfaceTokens(DeckVisualTheme.CLASSIC_CHARCOAL)
        val env = DockButtonStyleEnv(
            tokens = tokens,
            strings = AppStringsEn,
            capabilities = DuoShellPlatformCapabilities.IosDefault
        )
        val callbacks = SharedDockToolCallbacks(
            onOpenHosts = {},
            onOpenSettings = {},
            onHideKeyboard = {}
        )
        val toolState = SharedDockToolState(
            layoutUnlocked = true,
            isStreamlinedLayout = true,
            pinnedDockTools = listOf(
                DockToolAction.HAND_MODE,
                DockToolAction.LAYOUT_LOCK,
                DockToolAction.SCREENSAVER,
                DockToolAction.SSH_SYNC,
                DockToolAction.SETTINGS
            ),
            handMode = DeckHandMode.SPLIT
        )

        val streamlined = buildStreamlinedDockButtonSpecs(false, toolState, callbacks, env).map { it.label }
        assertTrue(AppStringsEn.deck.dockOneHandedToggle in streamlined)
        assertTrue("🔓" in streamlined)
        assertTrue("⚙" in streamlined)
        assertTrue("⌄" in streamlined)
        assertTrue("≡" in streamlined)
        assertFalse("📖" in streamlined)
        assertFalse("🎙" in streamlined)
        assertFalse("🌙" in streamlined)
        assertFalse("⇅" in streamlined)

        val classicRight = buildRightDockButtonSpecs(false, toolState, callbacks, env).map { it.label }
        assertTrue(AppStringsEn.deck.dockOneHandedToggle in classicRight)
        assertTrue("🔓" in classicRight)
        assertFalse("📖" in classicRight)
        assertFalse("🎙" in classicRight)
        assertFalse("🌙" in classicRight)

        val merged = buildMergedDockButtonSpecs(DeckHandMode.LEFT_ONE_HANDED, false, toolState, callbacks, env)
            .map { it.label }
        assertTrue(AppStringsEn.dockMergedHandToggleLabel(DeckHandMode.LEFT_ONE_HANDED) in merged)
        assertTrue("🔓" in merged)
        assertFalse("🌙" in merged)
    }
}
