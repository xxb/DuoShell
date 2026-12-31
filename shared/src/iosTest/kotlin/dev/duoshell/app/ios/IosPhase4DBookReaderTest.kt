/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ios

import dev.duoshell.app.platform.InMemorySettingsKeyValueStore
import dev.duoshell.app.settings.AppSettingsRepository
import dev.duoshell.app.ssh.AuthMethod
import dev.duoshell.app.ssh.HERDR_READER_MAX_OUTPUT_BYTES
import dev.duoshell.app.ssh.HERDR_SECTION_GET
import dev.duoshell.app.ssh.HERDR_SECTION_READ
import dev.duoshell.app.ssh.HostProfile
import dev.duoshell.app.ssh.HostSecret
import dev.duoshell.app.ui.components.BOOK_READER_MAX_FONT_SP
import dev.duoshell.app.ui.components.BOOK_READER_MIN_FONT_SP
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class IosPhase4DBookReaderTest {

    private fun sampleProfile(): HostProfile = HostProfile(
        id = "p1",
        alias = "Dev Box",
        host = "example.com",
        port = 22,
        username = "alice",
        authMethod = AuthMethod.PASSWORD
    )

    private class FakeBookReaderHandle(
        private val onExec: (command: String, timeoutMs: Long, maxOutputBytes: Int) -> IosOutOfBandExecResult
    ) : IosSshConnectionHandle {
        var lastMaxOutputBytes: Int = 0
        var lastCommand: String? = null

        override fun sendBytes(bytes: ByteArray) = Unit
        override fun resizePty(cols: Int, rows: Int) = Unit
        override fun disconnect() = Unit

        override fun execOutOfBand(
            command: String,
            timeoutMs: Long,
            maxOutputBytes: Int,
            onComplete: (IosOutOfBandExecResult) -> Unit
        ): IosOutOfBandStreamHandle {
            lastCommand = command
            lastMaxOutputBytes = maxOutputBytes
            onComplete(onExec(command, timeoutMs, maxOutputBytes))
            return object : IosOutOfBandStreamHandle {
                override fun cancel() = Unit
            }
        }
    }

    @Test
    fun controllerTracksWindowTitleHerdrTerminalAndSessionForBookReaderSource() {
        val controller = IosDuoShellSessionController()
        // Base64 of "t42" is "dDQy", base64 of "main_s" is "bWFpbl9z"
        controller.emulator.processText(
            "\u001B]0;Agent Build\u0007" +
                "\u001B]1337;SetUserVar=herdr_terminal=dDQy\u0007" +
                "\u001B]1337;SetUserVar=herdr_session=bWFpbl9z\u0007"
        )
        val source = controller.activeBookReaderSource()
        assertEquals("Agent Build", source.title)
        assertEquals("t42", source.herdrFocus?.terminal)
        assertEquals("main_s", source.herdrFocus?.session)
        controller.dispose()
    }

    @Test
    fun iosBookReaderHostLoadsRemotePayloadWithFullByteCapRefreshAndLocalFallback() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val handle = FakeBookReaderHandle { _, _, _ ->
            IosOutOfBandExecResult(
                output = """
                    $HERDR_SECTION_GET
                    {"address":"t7","name":"codex-pane","title":"Codex","agent":"codex"}
                    $HERDR_SECTION_READ
                    {"text":"## Answer\nRemote reader body loaded."}
                """.trimIndent(),
                errorMessage = null,
                timedOut = false
            )
        }
        val factory = object : IosSshTransportFactory {
            override fun connect(
                profile: HostProfile,
                secret: HostSecret?,
                initialCols: Int,
                initialRows: Int,
                onBytesReceived: (ByteArray) -> Unit,
                onStateChanged: (IosSshConnectionState, String?) -> Unit
            ): IosSshConnectionHandle {
                onStateChanged(IosSshConnectionState.CONNECTED, "Connected")
                return handle
            }
        }
        val controller = IosDuoShellSessionController(transportFactory = factory)
        val settingsRepo = AppSettingsRepository(store = InMemorySettingsKeyValueStore(), isEinkDevice = false)
        val host = IosBookReaderHostState(
            sessionController = controller,
            settingsRepo = settingsRepo,
            scope = backgroundScope,
            mainDispatcher = dispatcher,
            workerDispatcher = dispatcher
        )
        controller.connect(sampleProfile())
        controller.emulator.processText("\u001B]1337;SetUserVar=herdr_terminal=dDc=\u0007")

        host.open()
        advanceUntilIdle()
        assertNotNull(host.document)
        assertEquals("codex-pane", host.document?.title)
        assertEquals(HERDR_READER_MAX_OUTPUT_BYTES, handle.lastMaxOutputBytes)
        assertEquals(1L, host.openGeneration)
        assertTrue(host.isOpen)

        host.toggleHideProcess()
        val prevHide = host.hideProcess
        host.refresh()
        advanceUntilIdle()
        assertEquals(1L, host.openGeneration)
        assertEquals(prevHide, host.hideProcess)
        assertFalse(host.isRefreshing)

        host.setFontSizeSp(1f)
        assertEquals(BOOK_READER_MIN_FONT_SP, host.fontSizeSp)
        host.setFontSizeSp(200f)
        assertEquals(BOOK_READER_MAX_FONT_SP, host.fontSizeSp)

        host.dismiss()
        advanceUntilIdle()
        assertNull(host.document)
        assertFalse(host.isOpen)

        // Sandbox fallback when disconnected
        controller.disconnect()
        controller.emulator.processText("sandbox-readable-output\r\n")
        host.open()
        advanceUntilIdle()
        assertNotNull(host.document)
        assertTrue(host.document!!.toPlainText(hideProcess = false).contains("sandbox-readable-output"))
        controller.dispose()
    }

    @Test
    fun modalHostControllerTracksBookReaderOpenAndClearsOnDismissAll() {
        val modal = IosModalHostController()
        assertFalse(modal.isModalPresented.value)
        modal.bookReaderOpen = true
        assertTrue(modal.bookReaderOpen)
        assertTrue(modal.isModalPresented.value)
        modal.dismissAll()
        assertFalse(modal.bookReaderOpen)
        assertFalse(modal.isModalPresented.value)
    }
}
