/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ios

import dev.duoshell.app.platform.InMemorySettingsKeyValueStore
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.AppSettingsRepository
import dev.duoshell.app.ssh.AuthMethod
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ssh.HerdrBoardSnapshot
import dev.duoshell.app.ssh.HerdrTerminalEntry
import dev.duoshell.app.ssh.HostProfile
import dev.duoshell.app.ssh.HostSecret
import dev.duoshell.app.ssh.HostTelemetryTracker
import dev.duoshell.app.ssh.OutOfBandTimeoutException
import dev.duoshell.app.ssh.sampleRemoteTelemetry
import dev.duoshell.app.ui.components.applyActiveTerminalFontSizeUpdate
import dev.duoshell.app.ui.components.stepActiveTerminalFontSize
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking

private class FakeOobConnectionHandle : IosSshConnectionHandle {
    var execCancelled = false
    var ptyCancelled = false
    var pendingExecCallback: ((IosOutOfBandExecResult) -> Unit)? = null
    var pendingPtyChunk: ((ByteArray) -> Unit)? = null
    var pendingPtyClosed: ((IosOutOfBandStreamClose) -> Unit)? = null
    var nextExecResult: IosOutOfBandExecResult? = null
    var onExecInvoked: (() -> Unit)? = null

    override fun sendBytes(bytes: ByteArray) = Unit
    override fun resizePty(cols: Int, rows: Int) = Unit
    override fun disconnect() = Unit

    override fun execOutOfBand(
        command: String,
        timeoutMs: Long,
        maxOutputBytes: Int,
        onComplete: (IosOutOfBandExecResult) -> Unit
    ): IosOutOfBandStreamHandle {
        onExecInvoked?.invoke()
        val immediate = nextExecResult
        if (immediate != null) {
            onComplete(immediate)
        } else {
            pendingExecCallback = onComplete
        }
        return object : IosOutOfBandStreamHandle {
            override fun cancel() {
                execCancelled = true
            }
        }
    }

    override fun streamOutOfBandPty(
        command: String,
        cols: Int,
        rows: Int,
        connectTimeoutMs: Int,
        onChunk: (ByteArray) -> Unit,
        onClosed: (IosOutOfBandStreamClose) -> Unit
    ): IosOutOfBandStreamHandle {
        pendingPtyChunk = onChunk
        pendingPtyClosed = onClosed
        return object : IosOutOfBandStreamHandle {
            override fun cancel() {
                ptyCancelled = true
            }
        }
    }
}

private class FakeOobTransportFactory : IosSshTransportFactory {
    val handles = mutableListOf<FakeOobConnectionHandle>()
    val stateCallbacks = mutableListOf<(IosSshConnectionState, String?) -> Unit>()

    override fun connect(
        profile: HostProfile,
        secret: HostSecret?,
        initialCols: Int,
        initialRows: Int,
        onBytesReceived: (ByteArray) -> Unit,
        onStateChanged: (IosSshConnectionState, String?) -> Unit
    ): IosSshConnectionHandle = FakeOobConnectionHandle().also {
        handles.add(it)
        stateCallbacks.add(onStateChanged)
        onStateChanged(IosSshConnectionState.CONNECTED, null)
    }
}

private fun sampleProfile(): HostProfile = HostProfile(
    id = "p-oob-1",
    alias = "devbox",
    host = "192.0.2.10",
    port = 22,
    username = "dev",
    authMethod = AuthMethod.PASSWORD
)

class IosPhase4CTelemetryAndLiveBoardTest {
    @Test
    fun activeOutOfBandSessionExecSuccessTimeoutCancelAndPtyChunksWork() = runBlocking {
        val factory = FakeOobTransportFactory()
        val controller = IosDuoShellSessionController(
            transportFactory = factory,
            credentialStore = InMemoryIosCredentialStoreBridge(),
            profileStore = InMemorySettingsKeyValueStore()
        )
        try {
            controller.connect(sampleProfile())
            val handle = factory.handles.last()
            val oob = controller.activeOutOfBandSession.value
            assertEquals(ConnectionState.CONNECTED, oob.state.value)
            assertTrue(oob.canRunOutOfBandExec)

            handle.nextExecResult = IosOutOfBandExecResult(output = "ok")
            assertEquals("ok", oob.execOutOfBand("echo ok", 1_000L).getOrThrow())

            handle.nextExecResult = IosOutOfBandExecResult(errorMessage = "boom", timedOut = true)
            assertTrue(oob.execOutOfBand("sleep 5", 500L).exceptionOrNull() is OutOfBandTimeoutException)

            handle.nextExecResult = null
            val pendingExec = async { oob.execOutOfBand("pending", 1_000L) }
            while (handle.pendingExecCallback == null) {
                kotlinx.coroutines.yield()
            }
            pendingExec.cancel()
            assertTrue(handle.execCancelled)

            val received = mutableListOf<Byte>()
            val pendingPty = async {
                oob.streamOutOfBandPty("hc attach --observe t1", 80, 24) { bytes, len ->
                    for (i in 0 until len) received.add(bytes[i])
                }
            }
            while (handle.pendingPtyChunk == null) {
                kotlinx.coroutines.yield()
            }
            handle.pendingPtyChunk?.invoke(byteArrayOf(65, 66))
            assertEquals(listOf<Byte>(65, 66), received)
            pendingPty.cancel()
            assertTrue(handle.ptyCancelled)
        } finally {
            controller.dispose()
        }
    }

    @Test
    fun sampleRemoteTelemetryRejectsStaleTransportToken() = runBlocking {
        val factory = FakeOobTransportFactory()
        val controller = IosDuoShellSessionController(
            transportFactory = factory,
            credentialStore = InMemoryIosCredentialStoreBridge(),
            profileStore = InMemorySettingsKeyValueStore()
        )
        try {
            controller.connect(sampleProfile())
            val firstHandle = factory.handles.last()
            val oob = controller.activeOutOfBandSession.value
            firstHandle.onExecInvoked = {
                // Reconnect on the same tab so its transport token swaps mid-flight while staying CONNECTED.
                controller.disconnect()
                controller.connect(sampleProfile())
            }
            firstHandle.nextExecResult = IosOutOfBandExecResult(
                output = "===OS===\nLinux\n===PROC_LOADAVG===\n0.50 0.25 0.10\n"
            )
            val result = sampleRemoteTelemetry(oob, HostTelemetryTracker(), monotonicNowMs = 1_000L)
            assertTrue(result.isFailure)
        } finally {
            controller.dispose()
        }
    }

    @Test
    fun tracksHerdrTerminalOscVarModalStateAndFontLockLayoutAction() {
        val store = InMemorySettingsKeyValueStore()
        val settingsRepo = AppSettingsRepository(store = store, isEinkDevice = false)
        val controller = IosDuoShellSessionController(
            transportFactory = null,
            credentialStore = InMemoryIosCredentialStoreBridge(),
            profileStore = store
        )
        val runtime = IosDeckInputRuntime(controller, settingsRepo, DefaultIosHostFeedbackBridge())
        val modals = IosModalHostController()
        try {
            controller.emulator.processText("\u001B]1337;SetUserVar=herdr_terminal=dDE=\u0007")
            assertEquals("t1", controller.activeHerdrTerminal.value)

            val snap = HerdrBoardSnapshot(
                sessionId = controller.activeTabId.value,
                targetAddress = "t1",
                targetHint = "watch",
                targetLabel = "t1 · watch",
                terminals = listOf(HerdrTerminalEntry("t1", "watch", "", "", "", "live", null, "sh")),
                rawText = "ok",
                compactLines = emptyList(),
                dedupKey = "ok",
                sampledAtMs = 1_000L
            )
            val actions = createIosDeckLayoutActions(
                settingsRepo = settingsRepo,
                inputRuntime = runtime,
                herdrTargetContextProvider = { controller.activeHerdrTerminal.value to snap }
            )
            actions.onSelectHerdrBoardTarget("t1", "watch")
            assertEquals("t1", settingsRepo.settings.value.herdrBoardTarget)
            assertTrue(settingsRepo.settings.value.herdrBoardLockedFontSizeSp > 0f)

            controller.closeActiveTab()
            assertNull(controller.activeHerdrTerminal.value)

            modals.expandedHerdrBoardOpen = true
            assertTrue(modals.isModalPresented.value)
            modals.dismissAll()
            assertFalse(modals.expandedHerdrBoardOpen)
            assertFalse(modals.isModalPresented.value)
        } finally {
            runtime.dispose()
            controller.dispose()
        }
    }

    @Test
    fun adjustAndResetFontSizeRespectFontLockHandlersAndFallback() {
        val repo = AppSettingsRepository(store = InMemorySettingsKeyValueStore(), isEinkDevice = false)
        val defaultSp = AppSettings().terminalFontSizeSp
        val modals = IosModalHostController()

        // Without handlers registered, falls back to updating global terminalFontSizeSp.
        adjustIosTerminalFontSize(repo, deltaSp = 2f, modalController = modals)
        assertEquals(defaultSp + 2f, repo.settings.value.terminalFontSizeSp)
        resetIosTerminalFontSize(repo, modalController = modals)
        assertEquals(defaultSp, repo.settings.value.terminalFontSizeSp)

        // With Herdr font-lock active and handlers registered, mutates locked size without changing global size.
        val snap = HerdrBoardSnapshot(
            sessionId = "s1",
            targetAddress = "t1",
            targetHint = "watch",
            targetLabel = "t1 · watch",
            terminals = listOf(HerdrTerminalEntry("t1", "watch", "", "", "", "live", null, "sh")),
            rawText = "ok",
            compactLines = emptyList(),
            dedupKey = "ok",
            sampledAtMs = 1_000L
        )
        repo.update {
            it.copy(
                terminalFontSizeSp = 15f,
                herdrBoardTarget = "t1",
                herdrBoardLockedFontSizeSp = 18f
            )
        }
        modals.activeFontStepHandler = { deltaSp ->
            repo.update { current -> stepActiveTerminalFontSize(current, deltaSp, "t1", snap).first }
        }
        modals.activeFontSetHandler = { nextSp ->
            repo.update { current -> applyActiveTerminalFontSizeUpdate(current, nextSp, "t1", snap).first }
        }

        adjustIosTerminalFontSize(repo, deltaSp = 1f, modalController = modals)
        assertEquals(19f, repo.settings.value.herdrBoardLockedFontSizeSp)
        assertEquals(15f, repo.settings.value.terminalFontSizeSp)

        resetIosTerminalFontSize(repo, modalController = modals)
        assertEquals(defaultSp, repo.settings.value.herdrBoardLockedFontSizeSp)
        assertEquals(15f, repo.settings.value.terminalFontSizeSp)
    }
}
