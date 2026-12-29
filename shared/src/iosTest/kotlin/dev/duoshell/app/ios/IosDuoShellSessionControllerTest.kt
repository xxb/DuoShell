/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ios

import dev.duoime.core.engine.EngineKeyEvent
import dev.duoime.core.model.KeyProcessResult
import dev.duoime.engine.lite.LiteInputEngine
import dev.duoshell.app.ime.duo.DuoShellTerminalInputSink
import dev.duoshell.app.platform.InMemorySettingsKeyValueStore
import dev.duoshell.app.platform.currentHostDeviceFingerprint
import dev.duoshell.app.ssh.HostProfile
import dev.duoshell.app.ssh.HostSecret
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class IosDuoShellSessionControllerTest {

    @Test
    fun localSandboxProfilesAndLiveTransportBridgeWorkOnIosSimulator() {
        val fingerprint = currentHostDeviceFingerprint()
        assertEquals("Apple", fingerprint.manufacturer)

        val sentPayloads = mutableListOf<String>()
        var resizedTo: Pair<Int, Int>? = null
        var disconnectedCount = 0
        var incomingCallback: ((ByteArray) -> Unit)? = null
        var stateCallback: ((IosSshConnectionState, String?) -> Unit)? = null

        val fakeFactory = object : IosSshTransportFactory {
            override fun connect(
                profile: HostProfile,
                secret: HostSecret?,
                initialCols: Int,
                initialRows: Int,
                onBytesReceived: (ByteArray) -> Unit,
                onStateChanged: (IosSshConnectionState, String?) -> Unit
            ): IosSshConnectionHandle {
                incomingCallback = onBytesReceived
                stateCallback = onStateChanged
                onStateChanged(IosSshConnectionState.CONNECTED, "Connected ${profile.alias}")
                return object : IosSshConnectionHandle {
                    override fun sendBytes(bytes: ByteArray) {
                        sentPayloads += bytes.decodeToString()
                    }

                    override fun resizePty(cols: Int, rows: Int) {
                        resizedTo = cols to rows
                    }

                    override fun disconnect() {
                        disconnectedCount++
                    }
                }
            }
        }

        val credStore = InMemoryIosCredentialStoreBridge()
        val profileStore = InMemorySettingsKeyValueStore()
        val controller = IosDuoShellSessionController(
            transportFactory = fakeFactory,
            credentialStore = credStore,
            profileStore = profileStore
        )

        // Escape sequences (arrow keys) must not leak literal "[A" into sandbox line buffer
        controller.sendInputBytes("\u001B[Ahe\u001B[Dlp\r".encodeToByteArray())
        assertTrue(controller.emulator.activeBuffer.dumpVisibleText().contains("Commands: help"))

        // Wide CJK & surrogate emoji backspace must delete full code point cleanly
        controller.sendInputBytes("你好🚀\u007F\u007F\r".encodeToByteArray())
        val afterWideBs = controller.emulator.activeBuffer.dumpVisibleText()
        assertTrue(afterWideBs.contains("echo: 你"))
        assertFalse(afterWideBs.contains("echo: 你好"))

        // Multi-line sandbox input executes all lines in sequence
        controller.sendInputBytes("help\recho_second\r".encodeToByteArray())
        val afterMultiLine = controller.emulator.activeBuffer.dumpVisibleText()
        assertTrue(afterMultiLine.contains("echo: echo_second"))

        val profile = HostProfile(alias = "devbox", host = "10.0.0.10", username = "alice")
        controller.upsertProfile(profile, HostSecret(password = "s3cr3t"))
        assertEquals(1, controller.profiles.value.size)
        assertEquals("s3cr3t", credStore.loadSecret(profile.id)?.password)

        controller.connect(profile)
        assertEquals(IosSshConnectionState.CONNECTED, controller.connectionState.value)

        controller.resizeTerminal(100, 32)
        assertEquals(100 to 32, resizedTo)

        controller.sendInputBytes("ls -la\r".encodeToByteArray())
        assertEquals("ls -la\r", sentPayloads.last())

        incomingCallback?.invoke("REMOTE_OK\r\n".encodeToByteArray())
        assertTrue(controller.emulator.activeBuffer.dumpVisibleText().contains("REMOTE_OK"))

        // Remote alt-screen mode (?1049h) must be cleared by resetSessionModes() on disconnect
        incomingCallback?.invoke("\u001B[?1049hREMOTE_TUI\r\n".encodeToByteArray())
        assertTrue(controller.emulator.isUsingAltBuffer)

        // Stale callbacks after disconnect must be ignored
        val staleIncoming = incomingCallback
        controller.disconnect()
        assertEquals(IosSshConnectionState.DISCONNECTED, controller.connectionState.value)
        assertFalse(controller.emulator.isUsingAltBuffer)
        assertEquals(1, disconnectedCount)
        staleIncoming?.invoke("STALE_DATA".encodeToByteArray())
        assertFalse(controller.emulator.activeBuffer.dumpVisibleText().contains("STALE_DATA"))

        // Synchronous ERROR during connect() must immediately disconnect the failed handle (no leak)
        var failedHandleDisposed = 0
        val failingController = IosDuoShellSessionController(
            transportFactory = object : IosSshTransportFactory {
                override fun connect(
                    profile: HostProfile,
                    secret: HostSecret?,
                    initialCols: Int,
                    initialRows: Int,
                    onBytesReceived: (ByteArray) -> Unit,
                    onStateChanged: (IosSshConnectionState, String?) -> Unit
                ): IosSshConnectionHandle {
                    onStateChanged(IosSshConnectionState.ERROR, "Auth failed")
                    return object : IosSshConnectionHandle {
                        override fun sendBytes(bytes: ByteArray) = Unit
                        override fun resizePty(cols: Int, rows: Int) = Unit
                        override fun disconnect() {
                            failedHandleDisposed++
                        }
                    }
                }
            }
        )
        failingController.connect(profile)
        assertEquals(IosSshConnectionState.ERROR, failingController.connectionState.value)
        assertEquals(1, failedHandleDisposed)
        failingController.dispose()

        // Synchronous exception thrown by transport factory must transition cleanly to ERROR (never strand in CONNECTING)
        val throwingController = IosDuoShellSessionController(
            transportFactory = object : IosSshTransportFactory {
                override fun connect(
                    profile: HostProfile,
                    secret: HostSecret?,
                    initialCols: Int,
                    initialRows: Int,
                    onBytesReceived: (ByteArray) -> Unit,
                    onStateChanged: (IosSshConnectionState, String?) -> Unit
                ): IosSshConnectionHandle = error("Keychain unavailable")
            }
        )
        throwingController.connect(profile)
        assertEquals(IosSshConnectionState.ERROR, throwingController.connectionState.value)
        assertEquals("Keychain unavailable", throwingController.statusMessage.value)
        throwingController.dispose()

        // Resizing while factory.connect() is in flight must replay latest dimensions when handle is adopted
        var replayedResize: Pair<Int, Int>? = null
        lateinit var midConnectController: IosDuoShellSessionController
        midConnectController = IosDuoShellSessionController(
            transportFactory = object : IosSshTransportFactory {
                override fun connect(
                    profile: HostProfile,
                    secret: HostSecret?,
                    initialCols: Int,
                    initialRows: Int,
                    onBytesReceived: (ByteArray) -> Unit,
                    onStateChanged: (IosSshConnectionState, String?) -> Unit
                ): IosSshConnectionHandle {
                    midConnectController.resizeTerminal(120, 40)
                    onStateChanged(IosSshConnectionState.CONNECTED, "Connected")
                    return object : IosSshConnectionHandle {
                        override fun sendBytes(bytes: ByteArray) = Unit
                        override fun resizePty(cols: Int, rows: Int) {
                            replayedResize = cols to rows
                        }
                        override fun disconnect() = Unit
                    }
                }
            }
        )
        midConnectController.connect(profile)
        assertEquals(120 to 40, replayedResize)
        midConnectController.dispose()

        // Multi-window profile persistence: two controllers sharing one store must merge & bump revision
        val sharedStore = InMemorySettingsKeyValueStore()
        val windowA = IosDuoShellSessionController(profileStore = sharedStore)
        val windowB = IosDuoShellSessionController(profileStore = sharedStore)
        val revBefore = GlobalIosProfilesRevision.value
        val hostA = HostProfile(alias = "win-a", host = "10.0.1.1", username = "a")
        val hostB = HostProfile(alias = "win-b", host = "10.0.1.2", username = "b")
        windowA.upsertProfile(hostA)
        windowB.upsertProfile(hostB)
        assertTrue(GlobalIosProfilesRevision.value >= revBefore + 2L)
        assertEquals(listOf(hostA.id, hostB.id), windowA.profiles.value.map { it.id })
        assertEquals(listOf(hostA.id, hostB.id), windowB.profiles.value.map { it.id })
        windowB.deleteProfile(hostA.id)
        assertEquals(listOf(hostB.id), windowA.profiles.value.map { it.id })
        windowA.dispose()
        windowB.dispose()

        // Dispose must be idempotent
        controller.dispose()
        controller.dispose()
        stateCallback?.invoke(IosSshConnectionState.CONNECTED, "ignored")
        assertEquals(IosSshConnectionState.DISCONNECTED, controller.connectionState.value)
    }

    @Test
    fun duoImeLiteEngineChineseTypingRoutesIntoIosTerminalEmulator() = runTest {
        val controller = IosDuoShellSessionController()
        val sink = DuoShellTerminalInputSink(
            emulatorProvider = { controller.emulator },
            sendBytes = { bytes -> controller.sendInputBytes(bytes) }
        )
        val engine = LiteInputEngine.createDefault()
        try {
            engine.selectSchema(LiteInputEngine.SCHEMA_PINYIN_26)
            for (ch in "nihao") {
                engine.onKey(EngineKeyEvent.fromChar(ch))
            }
            val snapshot = engine.state.value
            assertTrue(snapshot.candidates.isNotEmpty(), "Expected bundled iOS Pinyin candidates for 'nihao'")
            val target = snapshot.candidates.firstOrNull { it.text == "你好" } ?: snapshot.candidates.first()
            val committed = assertIs<KeyProcessResult.CommitText>(engine.selectCandidate(target.indexOnPage)).text
            sink.commitText(committed)
            assertTrue(
                controller.emulator.activeBuffer.dumpVisibleText().contains(committed),
                "Expected committed Chinese text '$committed' in iOS terminal buffer"
            )
        } finally {
            engine.close()
            controller.dispose()
        }
    }

    @Test
    fun multiTabIsolationUnreadOutputCloseAndDisposeAllTabs() {
        val handlesByHost = mutableMapOf<String, MutableList<Pair<String, (ByteArray) -> Unit>>>()
        val stateCallbacksByHost = mutableMapOf<String, (IosSshConnectionState, String?) -> Unit>()
        val sentByHost = mutableMapOf<String, MutableList<ByteArray>>()
        var closedHandles = 0
        val factory = object : IosSshTransportFactory {
            override fun connect(
                profile: HostProfile,
                secret: HostSecret?,
                initialCols: Int,
                initialRows: Int,
                onBytesReceived: (ByteArray) -> Unit,
                onStateChanged: (IosSshConnectionState, String?) -> Unit
            ): IosSshConnectionHandle {
                handlesByHost.getOrPut(profile.alias) { mutableListOf() }.add(profile.alias to onBytesReceived)
                stateCallbacksByHost[profile.alias] = onStateChanged
                onStateChanged(IosSshConnectionState.CONNECTED, profile.displayTitle)
                return object : IosSshConnectionHandle {
                    override fun sendBytes(bytes: ByteArray) {
                        sentByHost.getOrPut(profile.alias) { mutableListOf() }.add(bytes)
                    }
                    override fun resizePty(cols: Int, rows: Int) = Unit
                    override fun disconnect() {
                        closedHandles++
                    }
                }
            }
        }

        val controller = IosDuoShellSessionController(
            transportFactory = factory,
            profileStore = InMemorySettingsKeyValueStore()
        )
        assertEquals(1, controller.tabs.value.size)

        val hostA = HostProfile(alias = "host-a", host = "192.0.2.10", username = "alice")
        val hostB = HostProfile(alias = "host-b", host = "192.0.2.20", username = "bob")
        controller.connect(hostA)
        assertEquals(1, controller.tabs.value.size)
        val tabAId = controller.activeTabId.value
        val emuA = controller.emulator

        // Connecting host-b while host-a is active opens a new tab instead of tearing down host-a
        controller.connect(hostB)
        assertEquals(2, controller.tabs.value.size)
        val tabBId = controller.activeTabId.value
        val emuB = controller.emulator
        assertTrue(tabAId != tabBId)
        assertTrue(emuA !== emuB)

        // clearActiveTerminal on a live SSH tab sends Ctrl+L (0x0C) to the remote shell
        controller.clearActiveTerminal()
        assertEquals(1, sentByHost.getValue("host-b").size)
        assertEquals(0x0C.toByte(), sentByHost.getValue("host-b").single().single())

        // Incoming bytes on background tab A write into emuA and flag unread
        val deliverToA = handlesByHost.getValue("host-a").single().second
        deliverToA("BG-TOKEN-ALPHA\r\n".encodeToByteArray())
        assertTrue(controller.tabs.value.first { it.id == tabAId }.hasUnreadOutput)
        assertTrue(emuA.activeBuffer.dumpVisibleText().contains("BG-TOKEN-ALPHA"))
        assertTrue(!emuB.activeBuffer.dumpVisibleText().contains("BG-TOKEN-ALPHA"))

        // Switching back to tab A clears unread flag and restores activeEmulator
        controller.selectTab(tabAId)
        assertEquals(tabAId, controller.activeTabId.value)
        assertTrue(controller.emulator === emuA)
        assertTrue(!controller.tabs.value.first { it.id == tabAId }.hasUnreadOutput)

        // Background SSH error/disconnect on tab B flags unread on tab B
        stateCallbacksByHost.getValue("host-b").invoke(IosSshConnectionState.ERROR, "Connection reset")
        assertTrue(controller.tabs.value.first { it.id == tabBId }.hasUnreadOutput)

        // Local tab + clearActiveTerminal
        val localTabId = controller.createLocalTab("Scratch")
        assertEquals(3, controller.tabs.value.size)
        assertEquals(localTabId, controller.activeTabId.value)
        controller.sendInputBytes("hello-tab\r".encodeToByteArray())
        controller.clearActiveTerminal()

        // Closing background tab B (already errored/disconnected -> handle null) and tab A (still connected)
        controller.closeTab(tabBId)
        assertEquals(2, controller.tabs.value.size)
        assertEquals(0, closedHandles)

        // Closing active local tab switches back to tab A; closing tab A disconnects A's handle
        controller.closeActiveTab()
        controller.closeActiveTab()
        assertEquals(1, controller.tabs.value.size)
        assertEquals(IosSshConnectionState.DISCONNECTED, controller.connectionState.value)
        assertEquals(1, closedHandles)

        // Dispose disconnects all remaining connected tabs
        controller.connectInNewTab(hostA)
        controller.dispose()
        assertEquals(2, closedHandles)
    }

    @Test
    fun parsesOpenSshConfigAndDeduplicatesImport() {
        val sampleConfig = """
            Host *
                ServerAliveInterval 60

            Host devbox
                HostName 198.51.100.10
                User developer
                Port 2222
                IdentityFile ~/.ssh/id_ed25519

            Host jump-target
                HostName 203.0.113.5
                ProxyJump bastion
        """.trimIndent()

        val parsed = parseIosOpenSshConfig(sampleConfig)
        assertEquals(2, parsed.profiles.size)
        assertEquals("devbox", parsed.profiles[0].alias)
        assertEquals("198.51.100.10", parsed.profiles[0].host)
        assertEquals(2222, parsed.profiles[0].port)
        assertEquals("developer", parsed.profiles[0].username)
        assertTrue(parsed.warnings.any { it.contains("ProxyJump") })
        assertTrue(parsed.warnings.any { it.contains("IdentityFile") })

        val controller = IosDuoShellSessionController(profileStore = InMemorySettingsKeyValueStore())
        val first = importIosProfilesDeduplicated(controller, parsed.profiles)
        assertEquals(2, first.importedCount)
        assertEquals(0, first.skippedDuplicateCount)

        val second = importIosProfilesDeduplicated(controller, parsed.profiles)
        assertEquals(0, second.importedCount)
        assertEquals(2, second.skippedDuplicateCount)

        // Username case is preserved: distinct alias with 'Developer' on same host/port is distinct
        val upperUser = HostProfile(alias = "devbox-admin", host = "198.51.100.10", port = 2222, username = "Developer")
        val third = importIosProfilesDeduplicated(controller, listOf(upperUser))
        assertEquals(1, third.importedCount)
        assertEquals(0, third.skippedDuplicateCount)
        controller.dispose()
    }
}
