/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ime.duo

import dev.duoime.core.layout.KeyCodes
import dev.duoime.core.model.FeedbackKey
import dev.duoime.core.model.FeedbackZone
import dev.duoime.core.model.InputMode
import dev.duoime.core.model.KeyAction
import dev.duoime.core.model.Language
import dev.duoime.core.protocol.ExtensionActionType
import dev.duoime.core.protocol.ExtensionToolbarButton
import dev.duoime.embed.KeyboardController
import dev.duoime.embed.KeyboardControllerConfig
import dev.duoime.embed.KeyboardHostCallbacks
import dev.duoime.engine.lite.LiteInputEngine
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.ime.SinkLineTracker
import dev.duoshell.terminal.SpecialKey
import dev.duoshell.terminal.TerminalEmulator
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class IntegratedExtensionButtonRouterTest {
    @Test
    fun `S1 two-stage ESC clears active composing first and sends PTY ESC plus ENGLISH when idle`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val emulator = TerminalEmulator(initialCols = 80, initialRows = 24)
        val emitted = mutableListOf<ByteArray>()
        val forwardedButtons = mutableListOf<String>()
        var hasModifier = false
        val sink = DuoShellTerminalInputSink(
            emulatorProvider = { emulator },
            sendBytes = { emitted += it }
        )
        val controller = KeyboardController(
            scope = this,
            config = KeyboardControllerConfig(engineDispatcher = dispatcher, sinkDispatcher = dispatcher),
            engineFactory = { LiteInputEngine.createDefault() }
        )
        controller.attachSink(sink)
        controller.updateEditorContext(DuoShellTerminalExtensionSpec.buildEditorContext())
        controller.setLanguage(Language.CHINESE)
        advanceUntilIdle()

        val router = IntegratedExtensionButtonRouter(
            IntegratedExtensionRouterHooks(
                emulatorProvider = { emulator },
                hasActiveModifier = { hasModifier },
                isSelectionActive = { controller.isSelectionActive.value },
                dispatchGuardedKey = { code, onPass -> controller.dispatchGuardedKey(code, onPassThrough = onPass) },
                dispatchExtensionButton = { forwardedButtons += it.id },
                dispatchKeyAction = { controller.dispatchKeyAction(it) },
                sendTerminalKey = { code -> sink.sendKey(code, 0) },
                setLanguageEnglish = { controller.setLanguage(Language.ENGLISH) }
            )
        )
        val escButton = ExtensionToolbarButton(
            id = DuoShellTerminalExtensionSpec.BUTTON_ESC_ID,
            label = "ESC",
            actionType = ExtensionActionType.SEND_KEY,
            value = TerminalKeyCodeMap.KEYCODE_ESCAPE.toString()
        )

        // Stage 1: active composing absorbs ESC and stays Chinese
        controller.dispatchKeyAction(KeyAction.Engine(KeyCodes.keysymForChar('n')))
        controller.dispatchKeyAction(KeyAction.Engine(KeyCodes.keysymForChar('i')))
        advanceUntilIdle()
        assertTrue(controller.uiState.value.snapshot.isComposing)

        router.handleExtensionButton(escButton)
        advanceUntilIdle()
        assertFalse(controller.uiState.value.snapshot.isComposing)
        assertTrue(emitted.isEmpty())
        assertEquals(Language.CHINESE, controller.uiState.value.derived.effectiveLanguage)

        // Stage 2: idle ESC emits PTY 0x1B and switches to ENGLISH
        router.handleExtensionButton(escButton)
        advanceUntilIdle()
        assertEquals(1, emitted.size)
        assertArrayEquals(emulator.encodeSpecialKey(SpecialKey.ESCAPE), emitted.single())
        assertEquals(Language.ENGLISH, controller.uiState.value.derived.effectiveLanguage)

        // Modified ESC delegates directly through controller extension router (e.g. Ctrl+[)
        hasModifier = true
        router.handleExtensionButton(escButton)
        assertEquals(listOf("esc"), forwardedButtons)

        controller.close()
        advanceUntilIdle()
    }

    @Test
    fun `S1 tri-state PgUp and PgDn split candidate paging, local scrollback, and TUI passthrough with dynamic throttle`() {
        val emulator = TerminalEmulator(initialCols = 40, initialRows = 6, maxScrollback = 50)
        repeat(24) { idx -> emulator.processText("line-$idx\r\n") }

        var nowMs = 1_000L
        var selectionActive = false
        var hasModifier = false
        val guardedCalls = mutableListOf<Pair<Int, () -> Unit>>()
        val sentKeys = mutableListOf<Int>()
        val forwardedButtons = mutableListOf<String>()

        val router = IntegratedExtensionButtonRouter(
            hooks = IntegratedExtensionRouterHooks(
                emulatorProvider = { emulator },
                hasActiveModifier = { hasModifier },
                isSelectionActive = { selectionActive },
                dispatchGuardedKey = { code, onPass -> guardedCalls += code to onPass },
                dispatchExtensionButton = { forwardedButtons += it.id },
                dispatchKeyAction = {},
                sendTerminalKey = { sentKeys += it },
                setLanguageEnglish = {}
            ),
            clockMs = { nowMs }
        )
        val pgUp = ExtensionToolbarButton(
            id = DuoShellTerminalExtensionSpec.BUTTON_PGUP_ID,
            label = "PgUp",
            actionType = ExtensionActionType.SEND_KEY,
            value = TerminalKeyCodeMap.KEYCODE_PAGE_UP.toString(),
            repeatable = true
        )
        val pgDn = ExtensionToolbarButton(
            id = DuoShellTerminalExtensionSpec.BUTTON_PGDN_ID,
            label = "PgDn",
            actionType = ExtensionActionType.SEND_KEY,
            value = TerminalKeyCodeMap.KEYCODE_PAGE_DOWN.toString(),
            repeatable = true
        )

        // 1. Candidate selection active -> 180ms throttle
        selectionActive = true
        router.handleExtensionButton(pgDn)
        nowMs += 50L
        router.handleExtensionButton(pgDn)
        nowMs += 70L
        router.handleExtensionButton(pgDn)
        assertEquals(1, guardedCalls.size)
        nowMs += 60L // total +180ms from first dispatch
        router.handleExtensionButton(pgDn)
        assertEquals(2, guardedCalls.size)
        assertTrue(sentKeys.isEmpty())

        // 2. Normal shell idle -> local scrollback with 55ms throttle, direction change bypasses throttle
        selectionActive = false
        guardedCalls.clear()
        nowMs += 200L
        router.handleExtensionButton(pgUp)
        guardedCalls.last().second.invoke()
        assertTrue("Expected non-zero scrollback offset after local PgUp", emulator.scrollOffset > 0)
        assertTrue(sentKeys.isEmpty())

        nowMs += 20L
        router.handleExtensionButton(pgUp) // throttled < 55ms
        assertEquals(1, guardedCalls.size)
        nowMs += 35L // total +55ms
        router.handleExtensionButton(pgUp)
        assertEquals(2, guardedCalls.size)

        // Opposite direction fires immediately without waiting 55ms
        nowMs += 10L
        router.handleExtensionButton(pgDn)
        guardedCalls.last().second.invoke()
        assertEquals(3, guardedCalls.size)

        // 3. TUI screen active -> scrollToBottom + send PTY PageUp/PageDown
        emulator.processText("\u001B[?1049h")
        assertTrue(emulator.isTuiModeActive)
        nowMs += 100L
        router.handleExtensionButton(pgUp)
        guardedCalls.last().second.invoke()
        assertEquals(listOf(TerminalKeyCodeMap.KEYCODE_PAGE_UP), sentKeys)

        // 4. Modified PgUp delegates to controller
        hasModifier = true
        router.handleExtensionButton(pgUp)
        assertEquals(listOf("pgup"), forwardedButtons)
    }

    @Test
    fun `S3 OneHandedSideRail queues symbols and Ctrl chords in actor FIFO order without overtaking composing`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val emulator = TerminalEmulator(initialCols = 80, initialRows = 24)
            val emitted = mutableListOf<ByteArray>()
            val lineTracker = SinkLineTracker()
            val sink = DuoShellTerminalInputSink(
                emulatorProvider = { emulator },
                sendBytes = { emitted += it },
                lineTracker = lineTracker
            )
            val controller = KeyboardController(
                scope = this,
                config = KeyboardControllerConfig(engineDispatcher = dispatcher, sinkDispatcher = dispatcher),
                engineFactory = { LiteInputEngine.createDefault() },
                hostCallbacks = KeyboardHostCallbacks(
                    shouldStartAsciiLatch = { committedText ->
                        lineTracker.shouldStartAsciiLatchAfterCommit(emulator, committedText)
                    }
                )
            )
            controller.attachSink(sink)
            controller.updateEditorContext(DuoShellTerminalExtensionSpec.buildEditorContext())
            controller.setLanguage(Language.CHINESE)
            advanceUntilIdle()

            val router = IntegratedExtensionButtonRouter(
                IntegratedExtensionRouterHooks(
                    emulatorProvider = { emulator },
                    hasActiveModifier = { false },
                    isSelectionActive = { controller.isSelectionActive.value },
                    dispatchGuardedKey = { code, onPass ->
                        controller.dispatchGuardedKey(
                            code,
                            onPassThrough = onPass
                        )
                    },
                    dispatchExtensionButton = { controller.dispatchExtensionButton(it) },
                    dispatchKeyAction = { controller.dispatchKeyAction(it) },
                    sendTerminalKey = { code -> sink.sendKey(code, 0) },
                    setLanguageEnglish = { controller.setLanguage(Language.ENGLISH) }
                )
            )

            // Queue 'ni' and immediately tap SideRail '-' -> composing commits BEFORE '-' in FIFO order
            controller.dispatchKeyAction(KeyAction.Engine(KeyCodes.keysymForChar('n')))
            controller.dispatchKeyAction(KeyAction.Engine(KeyCodes.keysymForChar('i')))
            router.dispatchSideRailKey(KeySpec("-", action = "ASCII_SYMBOL:-"))
            advanceUntilIdle()
            val transcript = emitted.joinToString("") { it.toString(Charsets.UTF_8) }
            assertTrue("Expected flushed pinyin before '-': got $transcript", transcript.endsWith("-"))
            assertTrue(transcript.length > 1)

            // At fresh line start, SideRail '/' queues through controller and triggers S5 ASCII latch
            emitted.clear()
            lineTracker.resetToStart(emulator)
            router.dispatchSideRailKey(KeySpec("/", action = "ASCII_SYMBOL:/"))
            advanceUntilIdle()
            assertTrue(controller.uiState.value.asciiLatchActive)

            // SideRail ^C and ^A emit C0 bytes through FIFO channel
            emitted.clear()
            router.dispatchSideRailKey(KeySpec("^C", action = "CTRL_CHAR:c"))
            router.dispatchSideRailKey(KeySpec("^A", action = "CTRL_CHAR:a"))
            advanceUntilIdle()
            assertFalse(controller.uiState.value.asciiLatchActive)
            assertArrayEquals(byteArrayOf(0x03), emitted[0])
            assertArrayEquals(byteArrayOf(0x01), emitted[1])

            controller.close()
            advanceUntilIdle()
        }

    @Test
    fun `S6 theater strike helper filters repeats, candidates, and toolbar events`() {
        assertTrue(shouldRecordDuoImeTheaterStrike(FeedbackKey(KeyAction.Space, " ", FeedbackZone.LETTER), false))
        assertTrue(shouldRecordDuoImeTheaterStrike(FeedbackKey(KeyAction.Enter, "↵", FeedbackZone.ENTER), false))
        assertFalse(
            shouldRecordDuoImeTheaterStrike(FeedbackKey(KeyAction.Backspace, "⌫", FeedbackZone.BACKSPACE), true)
        )
        assertFalse(
            shouldRecordDuoImeTheaterStrike(
                FeedbackKey(KeyAction.Custom("cand"), "你", FeedbackZone.CANDIDATE),
                false
            )
        )
        assertFalse(
            shouldRecordDuoImeTheaterStrike(FeedbackKey(KeyAction.ClearPreedit, "ASCII", FeedbackZone.TOOLBAR), false)
        )
    }

    @Test
    fun `^B and ^C discard Chinese pre-edit while preserving Chinese and ⇧Tab flushes composition`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val emulator = TerminalEmulator(initialCols = 80, initialRows = 24)
        val emitted = mutableListOf<ByteArray>()
        val sink = DuoShellTerminalInputSink(
            emulatorProvider = { emulator },
            sendBytes = { emitted += it }
        )
        val controller = KeyboardController(
            scope = this,
            config = KeyboardControllerConfig(engineDispatcher = dispatcher, sinkDispatcher = dispatcher),
            engineFactory = { LiteInputEngine.createDefault() }
        )
        controller.attachSink(sink)
        controller.updateEditorContext(DuoShellTerminalExtensionSpec.buildEditorContext())
        controller.setLanguage(Language.CHINESE)
        advanceUntilIdle()

        val router = IntegratedExtensionButtonRouter(
            IntegratedExtensionRouterHooks(
                emulatorProvider = { emulator },
                hasActiveModifier = {
                    val st = controller.uiState.value
                    st.hostModifiers.anyActive || st.extensionModifiers.anyActive
                },
                isSelectionActive = { controller.isSelectionActive.value },
                dispatchGuardedKey = { code, onPass ->
                    controller.dispatchGuardedKey(code, onPassThrough = onPass)
                },
                dispatchExtensionButton = { controller.dispatchExtensionButton(it) },
                dispatchKeyAction = { controller.dispatchKeyAction(it) },
                sendTerminalKey = { code -> sink.sendKey(code, 0) },
                setLanguageEnglish = { controller.setLanguage(Language.ENGLISH) }
            )
        )
        val buttons = DuoShellTerminalExtensionSpec.buildEditorContext().extension!!.accessoryButtons
        val ctrlBBtn = buttons.first { it.id == DuoShellTerminalExtensionSpec.BUTTON_TMUX_PREFIX_ID }
        val tabBtn = buttons.first { it.id == DuoShellTerminalExtensionSpec.BUTTON_TAB_ID }
        val usageBtn = buttons.first { it.value == "/usage" }

        // 1) Tapping ^B while composing in Chinese discards pre-edit (zero commit leak), emits 0x02,
        //    transiently projects English QWERTY for the follow-up tmux command key, and restores
        //    Chinese composition immediately after that command key is sent.
        controller.dispatchKeyAction(KeyAction.Engine(KeyCodes.keysymForChar('n')))
        controller.dispatchKeyAction(KeyAction.Engine(KeyCodes.keysymForChar('i')))
        advanceUntilIdle()
        assertTrue(controller.uiState.value.snapshot.isComposing)
        emitted.clear()

        router.handleExtensionButton(ctrlBBtn)
        advanceUntilIdle()
        assertFalse(controller.uiState.value.snapshot.isComposing)
        assertEquals(Language.CHINESE, controller.uiState.value.derived.effectiveLanguage)
        assertEquals(InputMode.ENGLISH, controller.uiState.value.activeLayout.mode)
        assertEquals(1, emitted.size)
        assertArrayEquals(byteArrayOf(0x02), emitted.single())

        // Follow-up command key commits raw ASCII 'n' directly for tmux and exits transient English
        emitted.clear()
        controller.dispatchKeyAction(KeyAction.Engine(KeyCodes.keysymForChar('n')))
        advanceUntilIdle()
        assertFalse(controller.uiState.value.snapshot.isComposing)
        assertEquals(1, emitted.size)
        assertArrayEquals("n".toByteArray(Charsets.UTF_8), emitted.single())
        assertEquals(Language.CHINESE, controller.uiState.value.derived.effectiveLanguage)
        assertEquals(InputMode.PINYIN_26, controller.uiState.value.activeLayout.mode)

        // Subsequent key resumes Chinese composition cleanly
        emitted.clear()
        controller.dispatchKeyAction(KeyAction.Engine(KeyCodes.keysymForChar('n')))
        advanceUntilIdle()
        assertTrue(controller.uiState.value.snapshot.isComposing)
        assertEquals(Language.CHINESE, controller.uiState.value.derived.effectiveLanguage)

        // 2) Long-pressing Tab (non-chord Shift+Tab) flushes composition, emits ESC [ Z, and stays Chinese
        controller.dispatchKeyAction(KeyAction.Engine(KeyCodes.keysymForChar('i')))
        advanceUntilIdle()
        assertTrue(controller.uiState.value.snapshot.isComposing)
        emitted.clear()

        controller.dispatchExtensionButton(tabBtn, longPress = true)
        advanceUntilIdle()
        assertFalse(controller.uiState.value.snapshot.isComposing)
        assertEquals(Language.CHINESE, controller.uiState.value.derived.effectiveLanguage)
        assertEquals(2, emitted.size)
        assertArrayEquals(emulator.encodeSpecialKey(SpecialKey.TAB, shift = true), emitted.last())

        // 2b) Short-tap quick input inserts text only; long-press inserts text + Enter
        emitted.clear()
        router.handleExtensionButton(usageBtn)
        advanceUntilIdle()
        assertEquals(1, emitted.size)
        assertArrayEquals("/usage".toByteArray(Charsets.UTF_8), emitted.single())

        emitted.clear()
        controller.dispatchExtensionButton(usageBtn, longPress = true)
        advanceUntilIdle()
        assertEquals(2, emitted.size)
        assertArrayEquals("/usage".toByteArray(Charsets.UTF_8), emitted[0])
        assertArrayEquals(emulator.encodeSpecialKey(SpecialKey.ENTER), emitted[1])

        // 3) SideRail ^C while composing in Chinese discards pre-edit, emits 0x03, and preserves CHINESE
        controller.dispatchKeyAction(KeyAction.Engine(KeyCodes.keysymForChar('n')))
        controller.dispatchKeyAction(KeyAction.Engine(KeyCodes.keysymForChar('i')))
        advanceUntilIdle()
        assertTrue(controller.uiState.value.snapshot.isComposing)
        emitted.clear()

        router.dispatchSideRailKey(KeySpec("^C", action = "CTRL_CHAR:c"))
        advanceUntilIdle()
        assertFalse(controller.uiState.value.snapshot.isComposing)
        assertEquals(Language.CHINESE, controller.uiState.value.derived.effectiveLanguage)
        assertEquals(1, emitted.size)
        assertArrayEquals(byteArrayOf(0x03), emitted.single())

        controller.close()
        advanceUntilIdle()
    }
}
