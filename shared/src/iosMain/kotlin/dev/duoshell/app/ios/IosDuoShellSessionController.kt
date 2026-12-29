/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ios

import dev.duoshell.app.platform.InMemorySettingsKeyValueStore
import dev.duoshell.app.platform.SettingsKeyValueStore
import dev.duoshell.app.platform.SharedLock
import dev.duoshell.app.platform.sharedSynchronized
import dev.duoshell.app.ssh.HostProfile
import dev.duoshell.app.ssh.HostSecret
import dev.duoshell.terminal.TerminalEmulator
import dev.duoshell.terminal.WcWidth
import kotlin.concurrent.AtomicInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val KEY_IOS_HOST_PROFILES = "ios_host_profiles_v1"
private const val DEFAULT_INITIAL_COLS = 80
private const val DEFAULT_INITIAL_ROWS = 24
private const val SANDBOX_PROMPT = "\u001B[38;2;0;245;155mduoshell-ios\u001B[0m:\u001B[38;2;0;212;255m~\u001B[0m$ "
private const val SANDBOX_BANNER =
    "\u001B[1;36mDuoShell KMP (iOS)\u001B[0m — Unified Terminal + DuoIME Engine\r\n" +
        "Type \u001B[1mhelp\u001B[0m, \u001B[1mhosts\u001B[0m, or \u001B[1mclear\u001B[0m in local sandbox, or select a host to connect.\r\n"

private val IosProfilesJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

private val GlobalIosProfileStoreLock = SharedLock()
private val GlobalActiveIosControllers = mutableSetOf<IosDuoShellSessionController>()
internal val GlobalIosProfilesRevision = MutableStateFlow(0L)

/**
 * Thread-safe iOS session controller bridging [TerminalEmulator], persisted [HostProfile] entries,
 * a built-in local interactive sandbox when disconnected, and native Swift SSH transports via
 * [IosSshTransportFactory].
 */
class IosDuoShellSessionController(
    private val transportFactory: IosSshTransportFactory? = null,
    private val credentialStore: IosCredentialStoreBridge = InMemoryIosCredentialStoreBridge(),
    private val profileStore: SettingsKeyValueStore = InMemorySettingsKeyValueStore()
) {
    private val lock = SharedLock()
    private val terminalIoLock = SharedLock()
    private val resizeLock = SharedLock()
    private val disposed = AtomicInt(0)
    private val localLineBuffer = StringBuilder()

    private var activeHandle: IosSshConnectionHandle? = null
    private var currentCols: Int = DEFAULT_INITIAL_COLS
    private var currentRows: Int = DEFAULT_INITIAL_ROWS
    private var connectionEpoch: Long = 0L

    private val _connectionState = MutableStateFlow(IosSshConnectionState.DISCONNECTED)
    val connectionState: StateFlow<IosSshConnectionState> = _connectionState.asStateFlow()

    private val _statusMessage = MutableStateFlow("Local Sandbox")
    val statusMessage: StateFlow<String> = _statusMessage.asStateFlow()

    private val _profiles = MutableStateFlow(
        sharedSynchronized(GlobalIosProfileStoreLock) { loadIosProfiles(profileStore) }
    )
    val profiles: StateFlow<List<HostProfile>> = _profiles.asStateFlow()

    private val _activeProfile = MutableStateFlow<HostProfile?>(null)
    val activeProfile: StateFlow<HostProfile?> = _activeProfile.asStateFlow()

    val emulator: TerminalEmulator = TerminalEmulator(
        initialCols = DEFAULT_INITIAL_COLS,
        initialRows = DEFAULT_INITIAL_ROWS,
        onWriteBack = { bytes -> sendInputBytes(bytes) }
    )

    init {
        sharedSynchronized(GlobalIosProfileStoreLock) {
            GlobalActiveIosControllers.add(this)
        }
        emulator.processText(SANDBOX_BANNER + SANDBOX_PROMPT)
    }

    fun syncProfilesFromStore(): List<HostProfile> = sharedSynchronized(GlobalIosProfileStoreLock) {
        val latest = loadIosProfiles(profileStore)
        _profiles.value = latest
        latest
    }

    fun upsertProfile(profile: HostProfile, secret: HostSecret? = null) {
        if (disposed.value != 0) return
        sharedSynchronized(GlobalIosProfileStoreLock) {
            val current = loadIosProfiles(profileStore).toMutableList()
            val idx = current.indexOfFirst { it.id == profile.id }
            if (idx >= 0) current[idx] = profile else current.add(profile)
            val updated = current.toList()
            saveIosProfiles(profileStore, updated)
            for (peer in GlobalActiveIosControllers) {
                if (peer.profileStore === profileStore) {
                    peer._profiles.value = updated
                }
            }
            GlobalIosProfilesRevision.value += 1L
        }
        if (secret != null) {
            credentialStore.saveSecret(profile.id, secret)
        }
    }

    fun deleteProfile(profileId: String) {
        if (disposed.value != 0) return
        sharedSynchronized(GlobalIosProfileStoreLock) {
            val filtered = loadIosProfiles(profileStore).filterNot { it.id == profileId }
            saveIosProfiles(profileStore, filtered)
            for (peer in GlobalActiveIosControllers) {
                if (peer.profileStore === profileStore) {
                    peer._profiles.value = filtered
                }
            }
            GlobalIosProfilesRevision.value += 1L
        }
        val shouldDisconnect = sharedSynchronized(lock) { _activeProfile.value?.id == profileId }
        credentialStore.deleteSecret(profileId)
        if (shouldDisconnect) {
            disconnect()
        }
    }

    fun connect(profile: HostProfile) {
        if (disposed.value != 0) return
        val factory = transportFactory
        if (factory == null) {
            sharedSynchronized(terminalIoLock) {
                sharedSynchronized(lock) {
                    connectionEpoch++
                    _connectionState.value = IosSshConnectionState.ERROR
                    _statusMessage.value = "SSH transport unavailable"
                }
                emulator.processText(
                    "\r\n\u001B[31mNo SSH transport configured for ${profile.displayTitle}.\u001B[0m\r\n$SANDBOX_PROMPT"
                )
            }
            return
        }

        val previousHandle: IosSshConnectionHandle?
        val cols: Int
        val rows: Int
        val epoch: Long
        sharedSynchronized(terminalIoLock) {
            sharedSynchronized(lock) {
                previousHandle = activeHandle
                activeHandle = null
                connectionEpoch++
                epoch = connectionEpoch
                cols = currentCols
                rows = currentRows
                localLineBuffer.clear()
                _activeProfile.value = profile
                _connectionState.value = IosSshConnectionState.CONNECTING
                _statusMessage.value = "Connecting to ${profile.displayTitle}..."
            }
            emulator.resetSessionModes()
            emulator.processText(
                "\r\n\u001B[33mConnecting to ${profile.username}@${profile.host}:${profile.port}...\u001B[0m\r\n"
            )
        }
        previousHandle?.disconnect()

        runCatching {
            val secret = credentialStore.loadSecret(profile.id)
            val canStart = sharedSynchronized(lock) { disposed.value == 0 && connectionEpoch == epoch }
            if (!canStart) {
                null
            } else {
                factory.connect(
                    profile = profile,
                    secret = secret,
                    initialCols = cols,
                    initialRows = rows,
                    onBytesReceived = { bytes ->
                        sharedSynchronized(terminalIoLock) {
                            if (isIosEpochActive(lock, disposed) { connectionEpoch == epoch }) {
                                emulator.processBytes(bytes)
                            }
                        }
                    },
                    onStateChanged = { state, message ->
                        handleTransportStateChange(epoch, profile, state, message)
                    }
                )
            }
        }.onSuccess { handle ->
            if (handle != null) {
                adoptConnectedHandle(
                    handle = handle,
                    resizeLock = resizeLock,
                    stateLock = lock,
                    initialCols = cols,
                    initialRows = rows,
                    installIfActive = {
                        if (disposed.value == 0 && connectionEpoch == epoch) {
                            activeHandle = handle
                            currentCols to currentRows
                        } else {
                            null
                        }
                    }
                )
            }
        }.onFailure { err ->
            handleTransportStateChange(epoch, profile, IosSshConnectionState.ERROR, err.message ?: "Connect failed")
        }
    }

    fun disconnect() {
        val handleToClose = sharedSynchronized(terminalIoLock) {
            val prev = sharedSynchronized(lock) {
                connectionEpoch++
                val existing = activeHandle
                activeHandle = null
                localLineBuffer.clear()
                _activeProfile.value = null
                _connectionState.value = IosSshConnectionState.DISCONNECTED
                _statusMessage.value = "Local Sandbox"
                existing
            }
            if (disposed.value == 0) {
                emulator.resetSessionModes()
                emulator.processText("\r\n\u001B[90m[Disconnected]\u001B[0m\r\n$SANDBOX_PROMPT")
            }
            prev
        }
        handleToClose?.disconnect()
    }

    fun resizeTerminal(cols: Int, rows: Int) {
        if (disposed.value != 0) return
        val safeCols = cols.coerceAtLeast(1)
        val safeRows = rows.coerceAtLeast(1)
        sharedSynchronized(resizeLock) {
            emulator.resize(safeCols, safeRows)
            val handle = sharedSynchronized(lock) {
                currentCols = safeCols
                currentRows = safeRows
                activeHandle
            }
            handle?.resizePty(safeCols, safeRows)
        }
    }

    fun sendInputBytes(bytes: ByteArray) {
        if (disposed.value != 0 || bytes.isEmpty()) return
        val (state, liveHandle) = sharedSynchronized(lock) {
            _connectionState.value to activeHandle
        }
        when {
            state == IosSshConnectionState.CONNECTED && liveHandle != null -> liveHandle.sendBytes(bytes)
            state == IosSshConnectionState.CONNECTING || state == IosSshConnectionState.CONNECTED -> return
            else -> processSandboxInput(bytes)
        }
    }

    fun dispose() {
        if (disposed.compareAndSet(0, 1)) {
            sharedSynchronized(GlobalIosProfileStoreLock) {
                GlobalActiveIosControllers.remove(this)
            }
            val handleToClose = sharedSynchronized(terminalIoLock) {
                sharedSynchronized(lock) {
                    connectionEpoch++
                    val prev = activeHandle
                    activeHandle = null
                    localLineBuffer.clear()
                    prev
                }
            }
            emulator.onWriteBack = null
            handleToClose?.disconnect()
        }
    }

    private fun handleTransportStateChange(
        epoch: Long,
        profile: HostProfile,
        state: IosSshConnectionState,
        message: String?
    ) {
        sharedSynchronized(terminalIoLock) {
            val terminalFailure = sharedSynchronized(lock) {
                if (disposed.value != 0 || connectionEpoch != epoch) return
                _connectionState.value = state
                _statusMessage.value = message?.takeIf { it.isNotBlank() } ?: when (state) {
                    IosSshConnectionState.CONNECTED -> profile.displayTitle
                    IosSshConnectionState.CONNECTING -> "Connecting to ${profile.displayTitle}..."
                    IosSshConnectionState.DISCONNECTED -> "Local Sandbox"
                    IosSshConnectionState.ERROR -> "Connection error"
                }
                if (state == IosSshConnectionState.DISCONNECTED || state == IosSshConnectionState.ERROR) {
                    connectionEpoch++
                    activeHandle = null
                    _activeProfile.value = null
                    true
                } else {
                    false
                }
            }
            if (terminalFailure) {
                emulator.resetSessionModes()
                val label = message ?: state.name
                emulator.processText("\r\n\u001B[31m[$label]\u001B[0m\r\n$SANDBOX_PROMPT")
            }
        }
    }

    private fun processSandboxInput(bytes: ByteArray) {
        val text = bytes.decodeToString()
        val pendingCommands = mutableListOf<String>()
        val echoOut = StringBuilder()
        sharedSynchronized(lock) {
            var i = 0
            while (i < text.length) {
                val ch = text[i]
                when {
                    ch == '\u001B' -> i = skipAnsiEscapeSequence(text, i)
                    ch == '\r' || ch == '\n' -> {
                        pendingCommands += localLineBuffer.toString().trim()
                        localLineBuffer.clear()
                        echoOut.append("\r\n")
                        i++
                    }
                    ch == '\u007F' || ch == '\b' -> {
                        appendWideBackspaceLocked(localLineBuffer, echoOut)
                        i++
                    }
                    ch == '\u0003' -> {
                        localLineBuffer.clear()
                        echoOut.append("^C\r\n").append(SANDBOX_PROMPT)
                        i++
                    }
                    ch >= ' ' -> {
                        localLineBuffer.append(ch)
                        echoOut.append(ch)
                        i++
                    }
                    else -> i++
                }
            }
        }
        if (echoOut.isNotEmpty()) {
            emulator.processText(echoOut.toString())
        }
        for (cmd in pendingCommands) {
            dispatchIosSandboxCommand(
                command = cmd,
                profiles = _profiles.value,
                emulator = emulator,
                onConnect = ::connect
            )
        }
    }
}

private inline fun isIosEpochActive(
    lock: SharedLock,
    disposed: AtomicInt,
    crossinline predicate: () -> Boolean
): Boolean = sharedSynchronized(lock) { disposed.value == 0 && predicate() }

@Suppress("LongParameterList")
private fun adoptConnectedHandle(
    handle: IosSshConnectionHandle,
    resizeLock: SharedLock,
    stateLock: SharedLock,
    initialCols: Int,
    initialRows: Int,
    installIfActive: () -> Pair<Int, Int>?
) {
    var stale = false
    sharedSynchronized(resizeLock) {
        val currentDims = sharedSynchronized(stateLock) { installIfActive() }
        if (currentDims == null) {
            stale = true
        } else if (currentDims.first != initialCols || currentDims.second != initialRows) {
            handle.resizePty(currentDims.first, currentDims.second)
        }
    }
    if (stale) {
        handle.disconnect()
    }
}

private fun skipAnsiEscapeSequence(text: String, escIndex: Int): Int {
    val next = escIndex + 1
    if (next >= text.length) return next
    return when (text[next]) {
        '[' -> {
            var j = next + 1
            while (j < text.length && text[j].code !in 0x40..0x7E) j++
            if (j < text.length) j + 1 else text.length
        }
        'O' -> (next + 2).coerceAtMost(text.length)
        else -> next
    }
}

@Suppress("MagicNumber")
private fun appendWideBackspaceLocked(buffer: StringBuilder, echoOut: StringBuilder) {
    if (buffer.isEmpty()) return
    val lastIdx = buffer.length - 1
    val last = buffer[lastIdx]
    val (removeCount, codePoint) = if (last.isLowSurrogate() && lastIdx > 0 && buffer[lastIdx - 1].isHighSurrogate()) {
        val high = buffer[lastIdx - 1].code
        val cp = 0x10000 + ((high - 0xD800) shl 10) + (last.code - 0xDC00)
        2 to cp
    } else {
        1 to last.code
    }
    buffer.deleteRange(buffer.length - removeCount, buffer.length)
    val cols = WcWidth.width(codePoint).coerceAtLeast(1)
    repeat(cols) { echoOut.append("\b \b") }
}

private fun dispatchIosSandboxCommand(
    command: String,
    profiles: List<HostProfile>,
    emulator: TerminalEmulator,
    onConnect: (HostProfile) -> Unit
) {
    when {
        command.isEmpty() -> emulator.processText(SANDBOX_PROMPT)
        command == "clear" -> emulator.processText("\u001B[2J\u001B[H$SANDBOX_PROMPT")
        command == "help" -> emulator.processText(
            "Commands: help, hosts, clear, connect <alias>\r\n" +
                "DuoIME Chinese/English/Emoji typing routes directly through DuoShellTerminalInputSink.\r\n" +
                SANDBOX_PROMPT
        )
        command == "hosts" -> {
            val body = if (profiles.isEmpty()) {
                "No saved hosts yet.\r\n"
            } else {
                profiles.joinToString("\r\n", postfix = "\r\n") {
                    " - ${it.displayTitle} (${it.username}@${it.host}:${it.port})"
                }
            }
            emulator.processText(body + SANDBOX_PROMPT)
        }
        command.startsWith("connect ") -> {
            val target = command.removePrefix("connect ").trim()
            val match = profiles.firstOrNull {
                it.alias.equals(target, ignoreCase = true) || it.host.equals(target, ignoreCase = true)
            }
            if (match != null) {
                onConnect(match)
            } else {
                emulator.processText("Host not found: $target\r\n$SANDBOX_PROMPT")
            }
        }
        else -> emulator.processText("echo: $command\r\n$SANDBOX_PROMPT")
    }
}

private fun loadIosProfiles(store: SettingsKeyValueStore): List<HostProfile> {
    val raw = store.getString(KEY_IOS_HOST_PROFILES) ?: return emptyList()
    return runCatching { IosProfilesJson.decodeFromString<List<HostProfile>>(raw) }.getOrDefault(emptyList())
}

private fun saveIosProfiles(store: SettingsKeyValueStore, items: List<HostProfile>) {
    store.putString(KEY_IOS_HOST_PROFILES, IosProfilesJson.encodeToString(items))
}
