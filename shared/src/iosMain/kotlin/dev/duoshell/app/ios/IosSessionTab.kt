/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ios

import dev.duoshell.app.platform.SharedLock
import dev.duoshell.app.platform.sharedSynchronized
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ssh.HostProfile
import dev.duoshell.terminal.TerminalEmulator
import dev.duoshell.terminal.WcWidth
import kotlinx.coroutines.flow.MutableStateFlow

internal const val DEFAULT_IOS_TAB_COLS = 80
internal const val DEFAULT_IOS_TAB_ROWS = 24
internal const val IOS_SANDBOX_PROMPT = "\u001B[38;2;0;245;155mduoshell-ios\u001B[0m:\u001B[38;2;0;212;255m~\u001B[0m$ "
internal const val IOS_SANDBOX_BANNER =
    "\u001B[1;36mDuoShell KMP (iOS)\u001B[0m — Unified Terminal + DuoIME Engine\r\n" +
        "Type \u001B[1mhelp\u001B[0m, \u001B[1mhosts\u001B[0m, or \u001B[1mclear\u001B[0m in local sandbox, or select a host to connect.\r\n"

/**
 * Immutable UI snapshot describing one concurrent terminal tab inside an iOS window.
 */
data class IosSessionTabSnapshot(
    val id: String,
    val title: String,
    val profileId: String?,
    val connectionState: IosSshConnectionState,
    val isActive: Boolean,
    val hasUnreadOutput: Boolean
)

/**
 * Per-tab mutable session state owning an isolated [TerminalEmulator], per-tab locks
 * (`terminalIoLock`, `resizeLock`), local sandbox line buffer, and active SSH handle/epoch.
 *
 * Lock hierarchy (strictly cycle-free):
 * - `tab.terminalIoLock` -> controller `lock` (never reversed)
 * - `tab.resizeLock` -> controller `lock` (never reversed)
 * - `GlobalIosProfileStoreLock` is disjoint from all controller and tab locks.
 */
internal class IosTerminalTabState(
    val id: String,
    initialTitle: String,
    initialCols: Int,
    initialRows: Int,
    onWriteBack: (ByteArray) -> Unit,
    onHerdrUserVarChanged: (key: String, value: String?) -> Unit = { _, _ -> }
) {
    val terminalIoLock = SharedLock()
    val resizeLock = SharedLock()
    val localLineBuffer = StringBuilder()

    val mappedConnectionState = MutableStateFlow(ConnectionState.SANDBOX)
    val hostProfileFlow = MutableStateFlow<HostProfile?>(null)
    val titleFlow = MutableStateFlow(initialTitle)

    val emulator: TerminalEmulator = TerminalEmulator(
        initialCols = initialCols,
        initialRows = initialRows,
        onWriteBack = onWriteBack
    ).apply {
        onUserVarChanged = { key, value ->
            val clean = value?.trim()?.takeIf { it.isNotEmpty() }
            if (key == "herdr_terminal" || key == "herdr_session") {
                onHerdrUserVarChanged(key, clean)
            }
        }
    }

    // Guarded by controller.lock:
    var title: String = initialTitle
    var statusMessage: String = initialTitle
    var profile: HostProfile? = null
    var connectionState: IosSshConnectionState = IosSshConnectionState.DISCONNECTED
    var handle: IosSshConnectionHandle? = null
    var herdrTerminal: String? = null
    var herdrSession: String? = null
    var epoch: Long = 0L
    var hasUnreadOutput: Boolean = false
    var closed: Boolean = false

    init {
        emulator.processText(IOS_SANDBOX_BANNER + IOS_SANDBOX_PROMPT)
    }

    fun toSnapshot(isActive: Boolean): IosSessionTabSnapshot = IosSessionTabSnapshot(
        id = id,
        title = title,
        profileId = profile?.id,
        connectionState = connectionState,
        isActive = isActive,
        hasUnreadOutput = hasUnreadOutput
    )
}

internal fun skipAnsiEscapeSequence(text: String, escIndex: Int): Int {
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
internal fun appendWideBackspaceLocked(buffer: StringBuilder, echoOut: StringBuilder) {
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

internal fun processTabSandboxInput(
    tab: IosTerminalTabState,
    stateLock: SharedLock,
    bytes: ByteArray,
    profilesProvider: () -> List<HostProfile>,
    onConnect: (HostProfile) -> Unit
) {
    val text = bytes.decodeToString()
    val pendingCommands = mutableListOf<String>()
    val echoOut = StringBuilder()
    sharedSynchronized(stateLock) {
        if (tab.closed) return
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            when {
                ch == '\u001B' -> i = skipAnsiEscapeSequence(text, i)
                ch == '\r' || ch == '\n' -> {
                    pendingCommands += tab.localLineBuffer.toString().trim()
                    tab.localLineBuffer.clear()
                    echoOut.append("\r\n")
                    i++
                }
                ch == '\u007F' || ch == '\b' -> {
                    appendWideBackspaceLocked(tab.localLineBuffer, echoOut)
                    i++
                }
                ch == '\u0003' -> {
                    tab.localLineBuffer.clear()
                    echoOut.append("^C\r\n").append(IOS_SANDBOX_PROMPT)
                    i++
                }
                ch >= ' ' -> {
                    tab.localLineBuffer.append(ch)
                    echoOut.append(ch)
                    i++
                }
                else -> i++
            }
        }
    }
    if (echoOut.isNotEmpty()) {
        sharedSynchronized(tab.terminalIoLock) {
            tab.emulator.processText(echoOut.toString())
        }
    }
    for (cmd in pendingCommands) {
        dispatchIosSandboxCommand(
            command = cmd,
            profiles = profilesProvider(),
            tab = tab,
            onConnect = onConnect
        )
    }
}

private fun dispatchIosSandboxCommand(
    command: String,
    profiles: List<HostProfile>,
    tab: IosTerminalTabState,
    onConnect: (HostProfile) -> Unit
) {
    val output: String? = when {
        command.isEmpty() -> IOS_SANDBOX_PROMPT
        command == "clear" -> "\u001B[2J\u001B[H$IOS_SANDBOX_PROMPT"
        command == "help" ->
            "Commands: help, hosts, clear, connect <alias>\r\n" +
                "DuoIME Chinese/English/Emoji typing routes directly through DuoShellTerminalInputSink.\r\n" +
                IOS_SANDBOX_PROMPT
        command == "hosts" -> {
            val body = if (profiles.isEmpty()) {
                "No saved hosts yet.\r\n"
            } else {
                profiles.joinToString("\r\n", postfix = "\r\n") {
                    " - ${it.displayTitle} (${it.username}@${it.host}:${it.port})"
                }
            }
            body + IOS_SANDBOX_PROMPT
        }
        command.startsWith("connect ") -> {
            val target = command.removePrefix("connect ").trim()
            val match = profiles.firstOrNull {
                it.alias.equals(target, ignoreCase = true) ||
                    it.host.equals(target, ignoreCase = true) ||
                    it.displayTitle.equals(target, ignoreCase = true)
            }
            if (match != null) {
                onConnect(match)
                null
            } else {
                "Host '$target' not found.\r\n$IOS_SANDBOX_PROMPT"
            }
        }
        else -> "echo: $command\r\n$IOS_SANDBOX_PROMPT"
    }
    if (output != null) {
        sharedSynchronized(tab.terminalIoLock) {
            tab.emulator.processText(output)
        }
    }
}
