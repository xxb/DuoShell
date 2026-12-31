/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ios

import dev.duoshell.app.platform.SharedLock
import dev.duoshell.app.platform.sharedSynchronized
import dev.duoshell.app.ssh.HostProfile
import dev.duoshell.app.ssh.HostSecret
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import platform.Foundation.NSData
import platform.Foundation.create
import platform.UIKit.UIImpactFeedbackGenerator
import platform.UIKit.UIImpactFeedbackStyle
import platform.posix.memcpy

/**
 * Converts a Kotlin [ByteArray] into Foundation [NSData] for efficient Swift interoperability.
 */
@OptIn(ExperimentalForeignApi::class)
fun byteArrayToNSData(bytes: ByteArray): NSData {
    if (bytes.isEmpty()) return NSData()
    return bytes.usePinned { pinned ->
        NSData.create(bytes = pinned.addressOf(0), length = bytes.size.toULong())
    }
}

/**
 * Converts Foundation [NSData] into a Kotlin [ByteArray] for efficient Swift interoperability.
 */
@OptIn(ExperimentalForeignApi::class)
fun nsDataToByteArray(data: NSData): ByteArray {
    val length = data.length.toInt()
    val src = data.bytes
    return if (length <= 0 || src == null) {
        ByteArray(0)
    } else {
        ByteArray(length).also { bytes ->
            bytes.usePinned { pinned ->
                memcpy(pinned.addressOf(0), src, data.length)
            }
        }
    }
}

/** Sends raw Foundation [NSData] bytes directly into [controller]. */
fun sendInputData(controller: IosDuoShellSessionController, data: NSData) {
    controller.sendInputBytes(nsDataToByteArray(data))
}

/** Returns true when the active terminal emulator has remote mouse-wheel tracking enabled. */
fun isRemoteWheelActive(controller: IosDuoShellSessionController): Boolean =
    controller.emulator.isRemoteMouseWheelActive()

/**
 * Scrolls the active terminal by [deltaLines] (`+` = up into history, `-` = down toward prompt).
 * Routes to remote SGR/X10 wheel or alternate-screen wheel packets via `encodeCenterWheelOrNull`
 * when active (e.g. tmux, neovim, btop, less), falling back to local primary-buffer scrollback.
 */
fun scrollTerminalLines(controller: IosDuoShellSessionController, deltaLines: Int) {
    if (deltaLines == 0) return
    val wheelPacket = controller.emulator.encodeCenterWheelOrNull(scrollUp = deltaLines > 0)
    if (wheelPacket != null) {
        val count = kotlin.math.abs(deltaLines).coerceAtMost(MAX_REMOTE_WHEEL_BURST)
        repeat(count) {
            controller.sendInputBytes(wheelPacket)
        }
    } else {
        controller.emulator.scrollBy(deltaLines)
    }
}

private const val MAX_REMOTE_WHEEL_BURST = 12

/** Strongly-typed Swift snapshot of latest persisted [HostProfile]s synced into [controller]. */
fun profilesSnapshot(controller: IosDuoShellSessionController): List<HostProfile> = controller.syncProfilesFromStore()

/** Strongly-typed Swift snapshot of the currently active [HostProfile], if any. */
fun activeProfileSnapshot(controller: IosDuoShellSessionController): HostProfile? = controller.activeProfile.value

/** Strongly-typed Swift snapshot of the current [IosSshConnectionState]. */
fun connectionStateSnapshot(controller: IosDuoShellSessionController): IosSshConnectionState =
    controller.connectionState.value

/** Cancellable handle returned by [observeSessionController] for SwiftUI lifecycle cleanup. */
interface IosBridgeSubscription {
    fun cancel()
}

/**
 * Reactively observes cross-window persisted profile revisions ([GlobalIosProfilesRevision]) and
 * window-local connection changes (`activeProfile`, `connectionState`) on the main dispatcher
 * without polling timers or redundant initial reloads.
 */
fun observeSessionController(
    controller: IosDuoShellSessionController,
    onProfilesChanged: () -> Unit,
    onConnectionChanged: () -> Unit
): IosBridgeSubscription {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    scope.launch {
        GlobalIosProfilesRevision.drop(1).collect {
            controller.syncProfilesFromStore()
            onProfilesChanged()
        }
    }
    scope.launch { controller.activeProfile.drop(1).collect { onConnectionChanged() } }
    scope.launch { controller.connectionState.drop(1).collect { onConnectionChanged() } }
    return object : IosBridgeSubscription {
        override fun cancel() {
            scope.cancel()
        }
    }
}

/**
 * Connection lifecycle states bridged between Swift SSH transports (SwiftNIO SSH) and Kotlin UI.
 */
enum class IosSshConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR
}

/**
 * Cancellable handle controlling a single out-of-band SSH exec or observe PTY subchannel.
 */
interface IosOutOfBandStreamHandle {
    fun cancel()
}

/**
 * Swift-friendly bounded exec result avoiding boxed `KotlinBoolean` lambda arguments.
 */
data class IosOutOfBandExecResult(
    val output: String? = null,
    val errorMessage: String? = null,
    val timedOut: Boolean = false
)

/**
 * Swift-friendly close payload for streaming PTY subchannels avoiding boxed `KotlinInt` args.
 */
data class IosOutOfBandStreamClose(
    val exitCode: Int = -1,
    val errorMessage: String? = null
)

private object NoOpIosOutOfBandStreamHandle : IosOutOfBandStreamHandle {
    override fun cancel() = Unit
}

/**
 * Active SSH stream handle implemented by the native Swift transport layer (SwiftNIO SSH).
 */
interface IosSshConnectionHandle {
    fun sendBytes(bytes: ByteArray)

    fun resizePty(cols: Int, rows: Int)

    fun disconnect()

    fun execOutOfBand(
        command: String,
        timeoutMs: Long,
        maxOutputBytes: Int,
        onComplete: (IosOutOfBandExecResult) -> Unit
    ): IosOutOfBandStreamHandle {
        onComplete(IosOutOfBandExecResult(errorMessage = "Out-of-band SSH exec unavailable"))
        return NoOpIosOutOfBandStreamHandle
    }

    @Suppress("LongParameterList")
    fun streamOutOfBandPty(
        command: String,
        cols: Int,
        rows: Int,
        connectTimeoutMs: Int,
        onChunk: (ByteArray) -> Unit,
        onClosed: (IosOutOfBandStreamClose) -> Unit
    ): IosOutOfBandStreamHandle {
        onClosed(IosOutOfBandStreamClose(exitCode = -1, errorMessage = "Out-of-band PTY streaming unavailable"))
        return NoOpIosOutOfBandStreamHandle
    }
}

/**
 * Swift-implemented SSH transport factory exported in `DuoShellShared.framework`.
 */
interface IosSshTransportFactory {
    @Suppress("LongParameterList")
    fun connect(
        profile: HostProfile,
        secret: HostSecret?,
        initialCols: Int,
        initialRows: Int,
        onBytesReceived: (ByteArray) -> Unit,
        onStateChanged: (IosSshConnectionState, String?) -> Unit
    ): IosSshConnectionHandle
}

/**
 * Swift-implemented Apple Keychain secret store bridge exported in `DuoShellShared.framework`.
 */
interface IosCredentialStoreBridge {
    fun saveSecret(profileId: String, secret: HostSecret)

    fun loadSecret(profileId: String): HostSecret?

    fun deleteSecret(profileId: String)
}

/**
 * Thread-safe in-memory [IosCredentialStoreBridge] for iOS previews, simulator tests, and sandbox mode.
 */
class InMemoryIosCredentialStoreBridge : IosCredentialStoreBridge {
    private val lock = SharedLock()
    private val secrets = mutableMapOf<String, HostSecret>()

    override fun saveSecret(profileId: String, secret: HostSecret) {
        sharedSynchronized(lock) {
            secrets[profileId] = secret
        }
    }

    override fun loadSecret(profileId: String): HostSecret? = sharedSynchronized(lock) {
        secrets[profileId]
    }

    override fun deleteSecret(profileId: String) {
        sharedSynchronized(lock) {
            secrets.remove(profileId)
        }
    }
}

/**
 * Platform haptic/audio feedback hook for iOS deck and DuoIME keystrokes.
 */
interface IosHostFeedbackBridge {
    fun performKeyHaptic(strong: Boolean = false)

    fun performLongPressHaptic()
}

/**
 * Default UIKit [UIImpactFeedbackGenerator] implementation of [IosHostFeedbackBridge].
 */
class DefaultIosHostFeedbackBridge : IosHostFeedbackBridge {
    private val lightGenerator = UIImpactFeedbackGenerator(UIImpactFeedbackStyle.UIImpactFeedbackStyleLight)
    private val mediumGenerator = UIImpactFeedbackGenerator(UIImpactFeedbackStyle.UIImpactFeedbackStyleMedium)

    override fun performKeyHaptic(strong: Boolean) {
        val generator = if (strong) mediumGenerator else lightGenerator
        generator.prepare()
        generator.impactOccurred()
    }

    override fun performLongPressHaptic() {
        mediumGenerator.prepare()
        mediumGenerator.impactOccurred()
    }
}
