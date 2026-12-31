/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import dev.duoshell.app.platform.DuoShellPlatformCapabilities
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ssh.HERDR_SECTION_GET
import dev.duoshell.app.ssh.HERDR_SECTION_READ
import dev.duoshell.app.ssh.HostProfile
import dev.duoshell.app.ssh.OutOfBandExecSession
import dev.duoshell.app.ui.components.BookContentKind
import dev.duoshell.app.ui.components.BookHorizontalSwipeInput
import dev.duoshell.app.ui.components.BookReaderAutoCopyTextToolbar
import dev.duoshell.app.ui.components.BookReaderKeyAction
import dev.duoshell.app.ui.components.BookReaderLoadCoordinator
import dev.duoshell.app.ui.components.BookReaderParser
import dev.duoshell.app.ui.components.HerdrReaderFocus
import dev.duoshell.app.ui.components.SharedBookReaderLoader
import dev.duoshell.app.ui.components.resolveBookReaderHorizontalSwipeAction
import dev.duoshell.app.ui.components.resolveBookReaderKeyAction
import dev.duoshell.app.ui.components.resolveBookReaderPalette
import dev.duoshell.app.ui.components.resolveBookTurnRenderPlan
import dev.duoshell.terminal.TerminalEmulator
import dev.duoshell.terminal.TerminalPaletteRegistry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class SharedPhase4DBookReaderTest {

    private class FakeOobSession(
        override val canRunOutOfBandExec: Boolean,
        private val execHandler: suspend (String, Long, Int) -> Result<String>
    ) : OutOfBandExecSession {
        override val id: String = "tab-1"
        override val title: String = "Remote"
        override val state: StateFlow<ConnectionState> = MutableStateFlow(ConnectionState.CONNECTED)
        override val hostProfileState: StateFlow<HostProfile?> = MutableStateFlow(null)
        override val titleState: StateFlow<String> = MutableStateFlow("Remote")
        override val activeTransportToken: Any? = if (canRunOutOfBandExec) this else null
        override val activeSourceTag: String? = if (canRunOutOfBandExec) "ssh:fake" else null

        override suspend fun execOutOfBand(command: String, timeoutMs: Long): Result<String> =
            execHandler(command, timeoutMs, 32 * 1024)

        override suspend fun execOutOfBand(command: String, timeoutMs: Long, maxOutputBytes: Int): Result<String> =
            execHandler(command, timeoutMs, maxOutputBytes)

        override suspend fun streamOutOfBandPty(
            command: String,
            cols: Int,
            rows: Int,
            onChunk: (ByteArray, Int) -> Unit
        ): Result<Unit> = Result.failure(UnsupportedOperationException())
    }

    @Test
    fun iosDefaultEnablesBookReaderCapability() {
        assertTrue(DuoShellPlatformCapabilities.IosDefault.supportsBookReader)
    }

    @Test
    fun extractFromEmulatorPreservesAsciiCjkAndAstralEmoji() {
        val emulator = TerminalEmulator(initialCols = 60, initialRows = 12)
        emulator.processText("## Summary\r\nHello 世界 🚀\r\n")
        val doc = BookReaderParser.extractFromEmulator(
            emulator = emulator,
            sessionTitle = "emoji-test",
            palette = TerminalPaletteRegistry.EINK_MONOCHROME
        )
        val plain = doc.toPlainText(hideProcess = false)
        assertTrue(plain.contains("Summary"))
        assertTrue(plain.contains("Hello 世界 🚀"), "Expected astral emoji preserved, got: $plain")
    }

    @Test
    fun loadForOutOfBandSessionUsesRemoteHerdrPayloadAndMaxOutputCap() = runTest {
        var observedMaxBytes = 0
        val session = FakeOobSession(canRunOutOfBandExec = true) { _, _, maxBytes ->
            observedMaxBytes = maxBytes
            Result.success(
                """
                $HERDR_SECTION_GET
                {"address":"t1","name":"agent-1","title":"Build","agent":"codex"}
                $HERDR_SECTION_READ
                {"text":"## Plan\nFinished step 1 cleanly."}
                """.trimIndent()
            )
        }
        val emulator = TerminalEmulator(initialCols = 40, initialRows = 10)
        emulator.processText("local-only-fallback")
        val doc = SharedBookReaderLoader.loadForOutOfBandSession(
            oobSession = session,
            emulator = emulator,
            focus = HerdrReaderFocus(terminal = "t1", session = "main"),
            fallbackTitle = "fallback",
            palette = TerminalPaletteRegistry.EINK_MONOCHROME
        )
        assertEquals("agent-1", doc.title)
        assertEquals("herdr-core", doc.sourceLabel)
        assertTrue(doc.toPlainText(hideProcess = false).contains("Finished step 1"))
        assertTrue(observedMaxBytes >= 1024 * 1024)
    }

    @Test
    fun loadForOutOfBandSessionFallsBackToLocalEmulatorOnFailure() = runTest {
        val session = FakeOobSession(canRunOutOfBandExec = true) { _, _, _ ->
            Result.failure(IllegalStateException("hc unavailable"))
        }
        val emulator = TerminalEmulator(initialCols = 40, initialRows = 10)
        emulator.processText("local-output-line")
        val doc = SharedBookReaderLoader.loadForOutOfBandSession(
            oobSession = session,
            emulator = emulator,
            focus = HerdrReaderFocus(terminal = "t1"),
            fallbackTitle = "local-tab",
            palette = TerminalPaletteRegistry.EINK_MONOCHROME
        )
        assertTrue(doc.toPlainText(hideProcess = false).contains("local-output-line"))
        assertFalse(doc.sourceLabel == "herdr-core")
    }

    @Test
    fun loadCoordinatorDropsStaleResultsAndDismissPreventsPublish() = runTest {
        val published = mutableListOf<String?>()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val coordinator = BookReaderLoadCoordinator(
            scope = this,
            mainDispatcher = dispatcher,
            workerDispatcher = dispatcher,
            onPublish = { published += it?.title }
        )
        coordinator.submit(
            loader = {
                delay(200)
                BookReaderParser.parsePlainText("old", title = "stale", contentKindHint = BookContentKind.TERMINAL)
            }
        )
        advanceTimeBy(50)
        coordinator.submit(
            loader = {
                delay(10)
                BookReaderParser.parsePlainText("new", title = "fresh", contentKindHint = BookContentKind.TERMINAL)
            }
        )
        advanceTimeBy(250)
        runCurrent()
        assertEquals(listOf<String?>("fresh"), published)

        coordinator.submit(
            loader = {
                delay(100)
                BookReaderParser.parsePlainText("after", title = "late", contentKindHint = BookContentKind.TERMINAL)
            }
        )
        coordinator.dismiss()
        advanceTimeBy(200)
        runCurrent()
        assertEquals(listOf<String?>("fresh", null), published)
    }

    @Test
    fun paletteNavigationSwipeTurnPlanAndAutoCopyToolbarWorkInCommonMain() = runTest {
        val eink = resolveBookReaderPalette(DeckVisualTheme.EINK_MONOCHROME, kaleidoAccent = false)
        assertTrue(eink.isEink)
        assertEquals(BookReaderKeyAction.PAGE_DOWN, resolveBookReaderKeyAction(Key.Spacebar))
        assertEquals(BookReaderKeyAction.DISMISS, resolveBookReaderKeyAction(Key.Escape))
        assertEquals(
            BookReaderKeyAction.PREV_TURN,
            resolveBookReaderHorizontalSwipeAction(
                BookHorizontalSwipeInput(
                    deltaX = 180f,
                    deltaY = 10f,
                    minSwipeDistancePx = 80f,
                    canSwitchTurns = true,
                    wasScrollingOnDown = false,
                    childConsumed = false
                )
            )
        )
        assertNull(
            resolveBookReaderHorizontalSwipeAction(
                BookHorizontalSwipeInput(
                    deltaX = 180f,
                    deltaY = 10f,
                    minSwipeDistancePx = 80f,
                    canSwitchTurns = false,
                    wasScrollingOnDown = false,
                    childConsumed = false
                )
            )
        )
        val doc = BookReaderParser.parsePlainText("hello world", title = "doc")
        val plan = resolveBookTurnRenderPlan(doc, hideProcess = false, selectedTurnIndex = 0, emptySet(), emptySet())
        assertNotNull(plan.viewportItems)

        var copiedCount = 0
        val toolbar = BookReaderAutoCopyTextToolbar(
            scope = this,
            debounceDelayMsProvider = { 100L },
            isScrollingProvider = { false }
        )
        toolbar.showMenu(Rect(0f, 0f, 10f, 10f), onCopyRequested = { copiedCount++ }, null, null, null)
        advanceTimeBy(150L)
        runCurrent()
        assertEquals(1, copiedCount)
    }
}
