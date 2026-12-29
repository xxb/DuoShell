/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ime.duo

import dev.duoime.core.layout.KeyCodes
import dev.duoime.core.model.InputMode
import dev.duoime.core.model.KeyAction
import dev.duoime.core.model.Language
import dev.duoime.embed.KeyboardController
import dev.duoime.embed.KeyboardControllerConfig
import dev.duoime.embed.KeyboardHostCallbacks
import dev.duoime.engine.lite.LiteInputEngine
import dev.duoshell.app.ime.SinkLineTracker
import dev.duoshell.terminal.TerminalEmulator
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class IntegratedTerminalCoordinatorsTest {
    @Test
    fun `password prompt coordinator enforces strict reset-english-incognito order and exit behavior`() {
        val events = mutableListOf<String>()
        val coordinator = IntegratedPasswordPromptCoordinator(
            onResetController = { events += "reset" },
            onSwitchToEnglish = { events += "setLanguage:ENGLISH" },
            onSyncPasswordContext = { tainted -> events += "syncContext:$tainted" }
        )

        val promptEmu = TerminalEmulator(initialCols = 80, initialRows = 24)
        val existingPromptEmu = TerminalEmulator(initialCols = 80, initialRows = 24).apply {
            processText("Password: ")
        }

        // Normal shell prompt does nothing
        promptEmu.processText("xxb@host:~$ ")
        coordinator.onEmulatorRendered(promptEmu)
        assertFalse(coordinator.isPasswordTainted)
        assertTrue(events.isEmpty())

        // Remote password prompt transitions false -> true in strict order
        promptEmu.processText("\r\n[sudo] password for xxb: ")
        coordinator.onEmulatorRendered(promptEmu)
        assertTrue(coordinator.isPasswordTainted)
        assertEquals(listOf("reset", "setLanguage:ENGLISH", "syncContext:true"), events)

        // Repeated render on same prompt does not reset or force language back (#80 input-first)
        events.clear()
        promptEmu.processText(" ")
        coordinator.onEmulatorRendered(promptEmu)
        assertTrue(coordinator.isPasswordTainted)
        assertTrue(events.isEmpty())

        // Enter / NL / ^C / ^D clear taint and sync incognito=false without forcing Chinese back
        coordinator.onTerminalInputBytes(byteArrayOf('\r'.code.toByte()))
        assertFalse(coordinator.isPasswordTainted)
        assertEquals(listOf("syncContext:false"), events)

        // Switching directly into a session already displaying a password prompt arms protection immediately
        events.clear()
        coordinator.onSessionChanged(existingPromptEmu)
        assertTrue(coordinator.isPasswordTainted)
        assertEquals(listOf("reset", "setLanguage:ENGLISH", "syncContext:true"), events)

        // Re-invoking onSessionChanged on the same already-tainted session must NOT re-fire ENTER
        events.clear()
        coordinator.onSessionChanged(existingPromptEmu)
        assertTrue(coordinator.isPasswordTainted)
        assertTrue(events.isEmpty())

        // Switching directly from one tainted session to another tainted session DOES emit ENTER
        val secondPromptEmu = TerminalEmulator(initialCols = 80, initialRows = 24).apply {
            processText("Passphrase: ")
        }
        events.clear()
        coordinator.onSessionChanged(secondPromptEmu)
        assertTrue(coordinator.isPasswordTainted)
        assertEquals(listOf("reset", "setLanguage:ENGLISH", "syncContext:true"), events)

        // Switching to a fresh non-prompt session disarms protection cleanly
        events.clear()
        coordinator.onSessionChanged(TerminalEmulator(initialCols = 80, initialRows = 24))
        assertFalse(coordinator.isPasswordTainted)
        assertEquals(listOf("syncContext:false"), events)

        // Explicit forceHiddenPrompt arms and disarms incognito even for generic non-English prompt labels
        val genericHiddenEmu = TerminalEmulator(initialCols = 80, initialRows = 24).apply {
            processText("Response: ")
        }
        events.clear()
        coordinator.onEmulatorRendered(genericHiddenEmu, forceHiddenPrompt = true)
        assertTrue(coordinator.isPasswordTainted)
        assertEquals(listOf("reset", "setLanguage:ENGLISH", "syncContext:true"), events)

        events.clear()
        coordinator.onSessionChanged(genericHiddenEmu, forceHiddenPrompt = true)
        assertTrue(coordinator.isPasswordTainted)
        assertTrue(events.isEmpty())

        events.clear()
        coordinator.onEmulatorRendered(genericHiddenEmu, forceHiddenPrompt = false)
        assertFalse(coordinator.isPasswordTainted)
        assertEquals(listOf("syncContext:false"), events)

        events.clear()
        coordinator.onSessionChanged(genericHiddenEmu, forceHiddenPrompt = true)
        assertTrue(coordinator.isPasswordTainted)
        assertEquals(listOf("reset", "setLanguage:ENGLISH", "syncContext:true"), events)
    }

    @Test
    fun `DuoIME controller + DuoShellTerminalInputSink + SinkLineTracker latch line-start slash and post-space at`() =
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

            // 1. Line-start '/' triggers ASCII latch and commits '/compact ' cleanly while preserving CHINESE/PINYIN_26
            controller.dispatchKeyAction(KeyAction.Text("/"))
            advanceUntilIdle()
            assertTrue(controller.uiState.value.asciiLatchActive)
            assertEquals(Language.CHINESE, controller.uiState.value.derived.effectiveLanguage)
            assertEquals(InputMode.PINYIN_26, controller.uiState.value.activeLayout.mode)

            for (ch in "compact") {
                controller.dispatchKeyAction(KeyAction.Engine(KeyCodes.keysymForChar(ch)))
            }
            controller.dispatchKeyAction(KeyAction.Space)
            advanceUntilIdle()
            assertFalse(controller.uiState.value.asciiLatchActive)
            assertTrue(emitted.joinToString("") { it.toString(Charsets.UTF_8) }.endsWith("/compact "))

            // 2. Mid-line '/' after committed Chinese characters does NOT start ASCII latch
            emitted.clear()
            lineTracker.resetToStart(emulator)
            controller.dispatchKeyAction(KeyAction.Text("你好"))
            controller.dispatchKeyAction(KeyAction.Text("/"))
            advanceUntilIdle()
            assertFalse(controller.uiState.value.asciiLatchActive)

            // 3. Post-whitespace '@' starts latch, survives Tab & Backspace, clears on Space
            controller.dispatchKeyAction(KeyAction.Space)
            controller.dispatchKeyAction(KeyAction.Text("@"))
            advanceUntilIdle()
            assertTrue(controller.uiState.value.asciiLatchActive)

            for (ch in "src/foo.kt") {
                if (ch == '/' || ch == '.') {
                    controller.dispatchKeyAction(KeyAction.Text(ch.toString()))
                } else {
                    controller.dispatchKeyAction(KeyAction.Engine(KeyCodes.keysymForChar(ch)))
                }
            }
            controller.dispatchKeyAction(KeyAction.Code(TerminalKeyCodeMap.KEYCODE_TAB))
            controller.dispatchKeyAction(KeyAction.Backspace)
            advanceUntilIdle()
            assertTrue(controller.uiState.value.asciiLatchActive)

            controller.dispatchKeyAction(KeyAction.Space)
            advanceUntilIdle()
            assertFalse(controller.uiState.value.asciiLatchActive)

            controller.close()
            advanceUntilIdle()
        }

    @Test
    fun `integrated session lifecycle gate emits strictly balanced active and idle signals`() {
        val events = mutableListOf<String>()
        val gate = IntegratedSessionLifecycleGate(
            onActive = { events += "active" },
            onIdle = { events += "idle" }
        )

        // Stopping before panel ever became active must not emit unmatched idle
        gate.onHostStop()
        assertTrue(events.isEmpty())

        // Resuming while panel is still inactive emits nothing
        gate.onHostResume()
        assertTrue(events.isEmpty())

        // Panel activates -> single active; repeated recomposition calls do not duplicate
        gate.onPanelActiveChanged(true)
        gate.onPanelActiveChanged(true)
        assertEquals(listOf("active"), events)

        // App stops while panel is active -> single idle; panel closing afterwards does not double-idle
        gate.onHostStop()
        gate.onPanelActiveChanged(false)
        assertEquals(listOf("active", "idle"), events)

        // App resumes with panel still closed -> stays idle; panel opens -> active; panel closes -> idle
        gate.onHostResume()
        assertEquals(listOf("active", "idle"), events)
        gate.onPanelActiveChanged(true)
        gate.onPanelActiveChanged(false)
        gate.onHostStop()
        assertEquals(listOf("active", "idle", "active", "idle"), events)

        // Panel opens while backgrounded does not signal active until host resumes
        gate.onPanelActiveChanged(true)
        assertEquals(listOf("active", "idle", "active", "idle"), events)
        gate.onHostResume()
        assertEquals(listOf("active", "idle", "active", "idle", "active"), events)
    }
}
