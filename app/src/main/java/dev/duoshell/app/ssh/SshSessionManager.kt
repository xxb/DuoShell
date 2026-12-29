/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import android.content.Context
import android.util.Log
import com.jcraft.jsch.ChannelShell
import com.jcraft.jsch.Session
import dev.duoshell.terminal.TerminalEmulator
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.util.Collections
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

private const val RESET_FOR_TEST_JOIN_TIMEOUT_MS = 2_000L
internal const val MAX_OSC_TITLE_LENGTH = 64

/**
 * Strips ISO control characters and Unicode line/paragraph separators from an OSC 0/2 window title
 * and bounds it to [MAX_OSC_TITLE_LENGTH] UTF-16 code units without splitting surrogate pairs.
 */
internal fun sanitizeOscTitle(rawTitle: String): String {
    val cleaned = rawTitle
        .filterNot { it.isISOControl() || it == '\u2028' || it == '\u2029' }
        .trim()
    return when {
        cleaned.length <= MAX_OSC_TITLE_LENGTH -> cleaned
        else -> {
            val cut = cleaned.take(MAX_OSC_TITLE_LENGTH)
            if (cut.isNotEmpty() && Character.isHighSurrogate(cut.last())) cut.dropLast(1) else cut
        }
    }
}

class ShellSession(
    val id: String = UUID.randomUUID().toString(),
    initialTitle: String,
    val isSandbox: Boolean = false,
    hostProfile: HostProfile? = null,
    onClipboardCopy: ((String) -> Unit)? = null,
    onFileDownloadRequested: ((ShellSession, String) -> Unit)? = null
) {
    private val _hostProfileState = MutableStateFlow(hostProfile)
    val hostProfileState: StateFlow<HostProfile?> = _hostProfileState.asStateFlow()
    val hostProfile: HostProfile?
        get() = _hostProfileState.value

    private val _title = MutableStateFlow(initialTitle)
    val titleState: StateFlow<String> = _title.asStateFlow()
    val title: String get() = _title.value

    private val _oscTitle = MutableStateFlow("")
    val oscTitleState: StateFlow<String> = _oscTitle.asStateFlow()
    val oscTitle: String get() = _oscTitle.value

    private val _state = MutableStateFlow(if (isSandbox) ConnectionState.SANDBOX else ConnectionState.DISCONNECTED)
    val state: StateFlow<ConnectionState> = _state.asStateFlow()

    private val _dimensions = MutableStateFlow(100 to 32)
    val dimensions: StateFlow<Pair<Int, Int>> = _dimensions.asStateFlow()

    private val _recentUploadedPaths = MutableStateFlow<List<String>>(emptyList())
    val recentUploadedPaths: StateFlow<List<String>> = _recentUploadedPaths.asStateFlow()

    private val _disconnectReason = MutableStateFlow(DisconnectReason.NONE)
    val disconnectReasonState: StateFlow<DisconnectReason> = _disconnectReason.asStateFlow()
    val disconnectReason: DisconnectReason
        get() = _disconnectReason.value
    val lastDisconnectReason: DisconnectReason
        get() = _disconnectReason.value

    private val _disconnectBannerMessage = MutableStateFlow<String?>(null)
    val disconnectBannerMessage: StateFlow<String?> = _disconnectBannerMessage.asStateFlow()

    private val _disconnectBannerDismissed = MutableStateFlow(false)
    val disconnectBannerDismissed: StateFlow<Boolean> = _disconnectBannerDismissed.asStateFlow()

    private val _activeEndpoint = MutableStateFlow<String?>(null)
    val activeEndpoint: StateFlow<String?> = _activeEndpoint.asStateFlow()

    @Volatile internal var activeEndpointHost: String? = null

    private val activeProbeLock = Any()
    private var activeProbeSocket: Socket? = null
    private var activeProbeCanceller: (() -> Unit)? = null

    private val promptCoordinator = TerminalPromptCoordinator()

    internal val hiddenPromptActive: StateFlow<Boolean> = promptCoordinator.hiddenPromptActive

    internal val isHiddenPromptActive: Boolean
        get() = promptCoordinator.isHiddenPromptActive

    val emulator = TerminalEmulator(
        initialCols = 100,
        initialRows = 32,
        onWriteBack = { bytes -> sendBytes(bytes) },
        onTitleChanged = { newTitle ->
            _oscTitle.value = sanitizeOscTitle(newTitle)
        },
        onClipboardCopy = { text ->
            if (!isHiddenPromptActive) {
                onClipboardCopy?.invoke(text)
            }
        }
    )

    private val _herdrTerminalState = MutableStateFlow<String?>(null)
    val herdrTerminalState: StateFlow<String?> = _herdrTerminalState.asStateFlow()

    private val _herdrSessionState = MutableStateFlow<String?>(null)
    val herdrSessionState: StateFlow<String?> = _herdrSessionState.asStateFlow()

    val herdrTerminal: String?
        get() = _herdrTerminalState.value ?: emulator.getUserVar("herdr_terminal")?.trim()?.takeIf { it.isNotEmpty() }

    val herdrSession: String?
        get() = _herdrSessionState.value ?: emulator.getUserVar("herdr_session")?.trim()?.takeIf { it.isNotEmpty() }

    fun clearRemoteUserVars() {
        emulator.clearUserVars()
    }

    @Volatile private var transportRef: SshSessionConnection? = null

    @Volatile private var ptyChannelRef: SshPtyShellChannel? = null

    internal val activeTransportSession: SshSessionConnection?
        get() = transportRef

    val isRemoteTransportConnected: Boolean
        get() = transportRef?.isConnected == true

    val canStageRemoteSshSync: Boolean
        get() = state.value == ConnectionState.CONNECTED &&
            transportRef?.let { it.isConnected && it.supportsRemoteSshSync } == true

    val canRunOutOfBandExec: Boolean
        get() {
            val active = transportRef ?: return false
            val hasPlainExec = active.supportsOutOfBandExec || execOutOfBandOverrideForTest != null
            return state.value == ConnectionState.CONNECTED && active.isConnected && hasPlainExec
        }

    internal val canRunInteractiveOutOfBandExec: Boolean
        get() {
            val active = transportRef ?: return false
            val hasInteractiveExec = active.supportsOutOfBandExec || interactiveExecOverrideForTest != null
            return state.value == ConnectionState.CONNECTED && active.isConnected && hasInteractiveExec
        }

    internal var jschSession: Session?
        get() = (transportRef as? JschSshSessionConnection)?.session
        set(value) {
            val current = transportRef as? JschSshSessionConnection
            transportRef = when {
                value == null -> null
                current?.session === value -> current
                else -> JschSshSessionConnection(value)
            }
        }

    internal fun attachTransportSession(connection: SshSessionConnection?) {
        transportRef = connection
    }

    internal val activePtyChannel: SshPtyShellChannel?
        get() = ptyChannelRef

    internal var shellChannel: ChannelShell?
        get() = (ptyChannelRef as? JschPtyShellChannel)?.channel
        set(value) {
            val current = ptyChannelRef as? JschPtyShellChannel
            ptyChannelRef = when {
                value == null -> null
                current?.channel === value -> current
                else -> JschPtyShellChannel(value)
            }
        }

    @Volatile internal var remoteOut: OutputStream? = null

    @Volatile internal var readerJob: Job? = null

    @Volatile internal var connectingAbortedByUser: Boolean = false

    @Volatile internal var manualDisconnectRequested: Boolean = false

    @Volatile internal var lastCtrlDRealtimeMs: Long = 0L

    @Volatile private var wakeProbeDeadlineRealtimeMs: Long = 0L
    internal var realtimeClockMs: () -> Long = { System.nanoTime() / 1_000_000L }
    internal var lastWidthPx: Int = 1200
    internal var lastHeightPx: Int = 900

    private val ptyResizeLock = Any()
    private var desiredPtyGeometry: IntArray = intArrayOf(100, 32, 1200, 900)
    private var lastAppliedPtyGeometry: IntArray? = null
    private var ptyResizeSeq: Long = 0L

    internal var ptySizeApplierForTest: ((ChannelShell, Int, Int, Int, Int) -> Unit)? = null

    val canAutoReconnectOnWake: Boolean
        get() = !isSandbox &&
            hostProfile != null &&
            disconnectReason == DisconnectReason.ABNORMAL_DROP &&
            (state.value == ConnectionState.ERROR || state.value == ConnectionState.DISCONNECTED) &&
            !manualDisconnectRequested &&
            !connectingAbortedByUser

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val orderedWriteScope = CoroutineScope(
        SupervisorJob() +
            Dispatchers.IO.limitedParallelism(1) +
            createSshCoroutineExceptionHandler("orderedWrite")
    )

    private val sandboxController = LocalSandboxController(this, orderedWriteScope)

    internal val localProcess: Process?
        get() = sandboxController.localProcess

    internal val currentWorkingDir: File
        get() = sandboxController.currentWorkingDir

    internal val homeDirectory: File?
        get() = sandboxController.homeDirectory

    internal fun bindLocalSandboxFilesDir(filesDir: File?) {
        if (isSandbox) {
            sandboxController.bindFilesDir(filesDir)
        }
    }

    init {
        emulator.onUserVarChanged = { key, value ->
            val clean = value?.trim()?.takeIf { it.isNotEmpty() }
            when (key) {
                "herdr_terminal" -> _herdrTerminalState.value = clean
                "herdr_session" -> _herdrSessionState.value = clean
            }
        }
        emulator.onFileDownloadRequested = { remotePath ->
            if (state.value == ConnectionState.CONNECTED && !isHiddenPromptActive) {
                onFileDownloadRequested?.invoke(this, remotePath)
            }
        }
        if (isSandbox) {
            sandboxController.renderWelcome()
        }
    }

    internal fun updateTitle(next: String) {
        _title.value = next
    }

    internal fun clearOscTitle() {
        _oscTitle.value = ""
    }

    internal fun applyInlineSshProfile(profile: HostProfile) {
        _hostProfileState.value = profile
        _title.value = profile.displayTitle
        _oscTitle.value = ""
    }

    internal fun restoreLocalSandboxIdentity() {
        if (!isSandbox) return
        _hostProfileState.value = null
        _title.value = LOCAL_SANDBOX_TITLE
        _oscTitle.value = ""
        updateActiveEndpoint(null)
    }

    internal fun updateActiveEndpoint(endpoint: HostEndpoint?) {
        activeEndpointHost = endpoint?.host
        _activeEndpoint.value = endpoint?.label
    }

    internal fun registerActiveProbe(socket: Socket?, canceller: (() -> Unit)?) {
        val cancelImmediately = synchronized(activeProbeLock) {
            if (connectingAbortedByUser || manualDisconnectRequested) {
                true
            } else {
                activeProbeSocket = socket
                activeProbeCanceller = canceller
                false
            }
        }
        if (cancelImmediately) {
            runCatching { canceller?.invoke() }
            runCatching { socket?.close() }
        }
    }

    internal fun clearActiveProbe() {
        synchronized(activeProbeLock) {
            activeProbeSocket = null
            activeProbeCanceller = null
        }
    }

    internal fun cancelActiveProbe() {
        val (socket, canceller) = synchronized(activeProbeLock) {
            val pair = activeProbeSocket to activeProbeCanceller
            activeProbeSocket = null
            activeProbeCanceller = null
            pair
        }
        runCatching { canceller?.invoke() }
        runCatching { socket?.close() }
    }

    internal fun syncHostProfile(updatedProfile: HostProfile): Boolean {
        val current = _hostProfileState.value
        val canSync = current != null &&
            current.id == updatedProfile.id &&
            !(isSandbox && _state.value == ConnectionState.SANDBOX) &&
            current.hasSameEndpointAndUser(updatedProfile)
        return if (!canSync) {
            false
        } else {
            val mergedProfile = current!!.copy(
                alias = updatedProfile.alias,
                authMethod = updatedProfile.authMethod,
                startupCommand = updatedProfile.startupCommand,
                fallbackHosts = updatedProfile.fallbackHosts,
                vaultKeyPath = updatedProfile.vaultKeyPath
            )
            _hostProfileState.value = mergedProfile
            _title.value = mergedProfile.displayTitle
            true
        }
    }

    internal fun updateState(next: ConnectionState) {
        _state.value = next
        if (isSandbox && next == ConnectionState.SANDBOX) {
            restoreLocalSandboxIdentity()
            _disconnectReason.value = DisconnectReason.NONE
            _disconnectBannerMessage.value = null
            _disconnectBannerDismissed.value = false
        }
    }

    fun dismissDisconnectBanner() {
        _disconnectBannerDismissed.value = true
    }

    internal fun setDisconnectBannerState(reason: DisconnectReason, message: String?, dismissed: Boolean = false) {
        _disconnectReason.value = reason
        _disconnectBannerMessage.value = message
        _disconnectBannerDismissed.value = dismissed
    }

    internal fun markManualDisconnect() {
        manualDisconnectRequested = true
        connectingAbortedByUser = true
        clearWakeProbe()
    }

    internal fun armWakeProbe(nowRealtimeMs: Long = realtimeClockMs()) {
        wakeProbeDeadlineRealtimeMs = nowRealtimeMs + WAKE_PROBE_RECONNECT_WINDOW_MS
    }

    internal fun clearWakeProbe() {
        wakeProbeDeadlineRealtimeMs = 0L
    }

    internal fun consumeWakeProbeIfActive(nowRealtimeMs: Long = realtimeClockMs()): Boolean {
        val deadline = wakeProbeDeadlineRealtimeMs
        wakeProbeDeadlineRealtimeMs = 0L
        return deadline > 0L && nowRealtimeMs <= deadline
    }

    internal fun resetDisconnectTrackingForConnect(clearDisconnectReason: Boolean = true) {
        connectingAbortedByUser = false
        manualDisconnectRequested = false
        lastCtrlDRealtimeMs = 0L
        clearWakeProbe()
        clearActiveProbe()
        updateActiveEndpoint(null)
        _disconnectBannerDismissed.value = false
        if (clearDisconnectReason) {
            _disconnectReason.value = DisconnectReason.NONE
            _disconnectBannerMessage.value = null
        }
    }

    internal fun recordOutboundBytesMetadata(bytes: ByteArray) {
        if (bytes.size == 1 && bytes[0] == CTRL_D_BYTE) {
            lastCtrlDRealtimeMs = realtimeClockMs()
        }
    }

    internal fun hasRecentCtrlD(nowRealtimeMs: Long = realtimeClockMs()): Boolean {
        val ts = lastCtrlDRealtimeMs
        return ts > 0L && (nowRealtimeMs - ts) in 0L..CTRL_D_EXIT_WINDOW_MS
    }

    internal fun clearPendingConnectingInput() {
        promptCoordinator.clearPendingConnectingInput()
    }

    internal fun abortConnectingSshSession() {
        markManualDisconnect()
        cancelPendingOperations()
        cancelActiveProbe()
        val conn = transportRef
        SessionIoPool.scope.launch { runCatching { conn?.disconnect() } }
        readerJob?.cancel()
    }

    internal fun activateConnectedChannel(
        sshSession: Session,
        channel: ChannelShell,
        outputStream: OutputStream,
        startupCommand: String,
        micEnvExportCommand: String? = null
    ) {
        activateConnectedTransport(
            connection = JschSshSessionConnection(sshSession),
            ptyChannel = JschPtyShellChannel(channel),
            outputStream = outputStream,
            startupCommand = startupCommand,
            micEnvExportCommand = micEnvExportCommand
        )
    }

    internal fun activateConnectedTransport(
        connection: SshSessionConnection,
        ptyChannel: SshPtyShellChannel,
        outputStream: OutputStream,
        startupCommand: String,
        micEnvExportCommand: String? = null
    ) {
        promptCoordinator.withLockAndDrainPending { queuedInput ->
            this.transportRef = connection
            // Atomically publish `ptyChannelRef` and enqueue any catch-up resize under `ptyResizeLock`
            // so concurrent `notifyResize` calls cannot race ahead of an older activation snapshot.
            synchronized(ptyResizeLock) {
                this.ptyChannelRef = ptyChannel
                val curCols = desiredPtyGeometry[0]
                val curRows = desiredPtyGeometry[1]
                val curWidthPx = desiredPtyGeometry[2]
                val curHeightPx = desiredPtyGeometry[3]
                if (!matchesAppliedPtyGeometryLocked(curCols, curRows, curWidthPx, curHeightPx)) {
                    enqueuePtyResizeLocked(ptyChannel, curCols, curRows, curWidthPx, curHeightPx)
                }
            }
            // Enqueue micEnvExportCommand, startupCommand, and CONNECTING-phase typeahead BEFORE
            // publishing `@Volatile remoteOut` so concurrent `sendBytes` callers stay ordered.
            if (!micEnvExportCommand.isNullOrBlank()) {
                val payload = (micEnvExportCommand.trimEnd('\r', '\n') + "\r").toByteArray(Charsets.UTF_8)
                enqueueRemoteWrite(outputStream, payload)
            }
            if (startupCommand.isNotBlank()) {
                enqueueRemoteWrite(outputStream, (startupCommand.trim() + "\r").toByteArray(Charsets.UTF_8))
            }
            if (queuedInput.isNotEmpty()) {
                enqueueRemoteWrite(outputStream, queuedInput)
            }
            this.remoteOut = outputStream
            _disconnectReason.value = DisconnectReason.NONE
            _disconnectBannerMessage.value = null
            _disconnectBannerDismissed.value = false
            _state.value = ConnectionState.CONNECTED
        }
    }

    internal fun cancelPendingOperations() {
        promptCoordinator.cancelActiveAndClearPending()
        sandboxController.cancelActiveProcess()
    }

    /**
     * Prompts the user directly inside the terminal viewport (masked when `echoInput == false`)
     * and suspends on IO thread until user presses Enter (`\r` / `\n`) or cancels with `Ctrl+C`.
     * Consumes any queued `pendingConnectingInput` atomically under `promptLock` so multiline pastes
     * such as `username\npassword\n` never echo the password into the completed username prompt.
     */
    internal suspend fun promptInTerminal(promptText: String, echoInput: Boolean): String? =
        promptCoordinator.promptInTerminal(
            promptText = promptText,
            echoInput = echoInput,
            isAborted = { connectingAbortedByUser },
            onEmitText = emulator::processText,
            onAbortRequested = ::abortConnectingSshSession
        )

    fun sendText(text: String) {
        sendBytes(text.toByteArray(Charsets.UTF_8))
    }

    fun clearScreenAndScrollback() {
        emulator.clearScrollbackOnly()
        sendBytes(byteArrayOf(0x0C))
    }

    private fun enqueueRemoteWrite(out: OutputStream, payload: ByteArray) {
        orderedWriteScope.launch {
            runCatching {
                synchronized(out) {
                    out.write(payload)
                    out.flush()
                }
            }
        }
    }

    fun sendBytes(bytes: ByteArray) {
        if (bytes.isEmpty()) return
        val fastOut = if (promptCoordinator.isIdle()) remoteOut else null
        if (fastOut != null) {
            recordOutboundBytesMetadata(bytes)
            enqueueRemoteWrite(fastOut, bytes.copyOf())
        } else {
            dispatchStatefulInput(String(bytes, Charsets.UTF_8))
        }
    }

    private fun dispatchStatefulInput(text: String) {
        // Iterative state-aware routing across multiline clipboard pastes (O(N) time, O(1) stack depth)
        var index = 0
        var done = false
        while (index < text.length && !done) {
            val promptStep = promptCoordinator.consumeInputChunk(
                text = text,
                startIndex = index,
                isConnectingWithoutRemoteOut = { remoteOut == null && _state.value == ConnectionState.CONNECTING },
                onEmitText = emulator::processText,
                onAbortRequested = ::abortConnectingSshSession
            )
            val out = if (promptStep.handled) null else remoteOut
            val runningLocalNext = if (!promptStep.handled && out == null) {
                sandboxController.tryStepRunningProcessInput(text, index)
            } else {
                null
            }
            when {
                promptStep.handled -> index = promptStep.nextIndex
                out != null -> {
                    val payload = text.substring(index).toByteArray(Charsets.UTF_8)
                    recordOutboundBytesMetadata(payload)
                    enqueueRemoteWrite(out, payload)
                    done = true
                }
                runningLocalNext != null -> index = runningLocalNext
                isSandbox -> index = sandboxController.stepShellInput(text, index)
                else -> done = true
            }
        }
    }

    internal fun snapshotAndRecordInitialPtySize(): IntArray = synchronized(ptyResizeLock) {
        desiredPtyGeometry.copyOf().also { lastAppliedPtyGeometry = it }
    }

    internal fun recordInitialPtySize(cols: Int, rows: Int, widthPx: Int, heightPx: Int) {
        synchronized(ptyResizeLock) {
            lastAppliedPtyGeometry = intArrayOf(cols, rows, widthPx, heightPx)
        }
    }

    internal fun clearAppliedPtySize() {
        synchronized(ptyResizeLock) {
            ptyChannelRef = null
            lastAppliedPtyGeometry = null
        }
    }

    private fun matchesAppliedPtyGeometryLocked(cols: Int, rows: Int, widthPx: Int, heightPx: Int): Boolean {
        val last = lastAppliedPtyGeometry ?: return false
        return last[0] == cols && last[1] == rows && last[2] == widthPx && last[3] == heightPx
    }

    private fun enqueuePtyResizeLocked(channel: SshPtyShellChannel, cols: Int, rows: Int, widthPx: Int, heightPx: Int) {
        val seq = ++ptyResizeSeq
        orderedWriteScope.launch {
            runCatching {
                val testApplier = ptySizeApplierForTest
                if (ptyChannelRef !== channel) return@runCatching
                if (testApplier != null && channel is JschPtyShellChannel) {
                    testApplier(channel.channel, cols, rows, widthPx, heightPx)
                } else if (channel.isConnected) {
                    channel.setPtySize(cols, rows, widthPx, heightPx)
                } else {
                    return@runCatching
                }
                synchronized(ptyResizeLock) {
                    if (ptyChannelRef === channel && seq <= ptyResizeSeq) {
                        lastAppliedPtyGeometry = intArrayOf(cols, rows, widthPx, heightPx)
                    }
                }
            }
        }
    }

    fun notifyResize(cols: Int, rows: Int, widthPx: Int, heightPx: Int) {
        synchronized(ptyResizeLock) {
            lastWidthPx = widthPx
            lastHeightPx = heightPx
            desiredPtyGeometry = intArrayOf(cols, rows, widthPx, heightPx)
            _dimensions.value = cols to rows
            val ch = ptyChannelRef
            if (ch != null && (ch.isConnected || ptySizeApplierForTest != null)) {
                enqueuePtyResizeLocked(ch, cols, rows, widthPx, heightPx)
            }
        }
    }

    internal fun recordUploadedPath(path: String) {
        _recentUploadedPaths.value = prependRecentPath(_recentUploadedPaths.value, path)
    }

    internal var execOutOfBandOverrideForTest: (
        suspend (command: String, stdinBytes: ByteArray?, timeoutMs: Long, maxOutputBytes: Int) -> Result<String>
    )? = null

    internal var execOutOfBandStreamOverrideForTest: (
        suspend (command: String, stdinSource: InputStream, options: StreamExecOptions) -> Result<String>
    )? = null

    internal var streamOutOfBandPtyOverrideForTest: (
        suspend (command: String, cols: Int, rows: Int, onChunk: (ByteArray, Int) -> Unit) -> Result<Unit>
    )? = null

    internal var interactiveExecOverrideForTest: (
        suspend (
            command: String,
            timeoutMs: Long,
            block: suspend (BidirectionalExecChannel) -> Result<Any?>
        ) -> Result<Any?>
    )? = null

    internal var sftpDownloadTransportFactoryOverrideForTest: (() -> SftpDownloadTransport)? = null

    private val transferController = SessionTransferController(this)

    fun canUploadFiles(): Boolean = transferController.canUploadFiles()

    fun canDownloadRemoteFiles(): Boolean = transferController.canDownloadRemoteFiles()

    internal suspend fun inspectRemoteFileForDownload(
        remotePath: String,
        timeoutMs: Long = DEFAULT_DOWNLOAD_INSPECT_TIMEOUT_MS
    ): Result<RemoteFileMetadata> = transferController.inspectRemoteFileForDownload(remotePath, timeoutMs)

    internal suspend fun downloadRemoteFileStream(
        remotePath: String,
        openOutputStream: () -> OutputStream?,
        onCleanupPartialTarget: () -> Unit,
        options: DownloadStreamOptions = DownloadStreamOptions(),
        onProgress: (bytesTransferred: Long, totalBytes: Long?) -> Unit = { _, _ -> }
    ): Result<RemoteFileDownloadResult> = transferController.downloadRemoteFileStream(
        remotePath = remotePath,
        openOutputStream = openOutputStream,
        onCleanupPartialTarget = onCleanupPartialTarget,
        options = options,
        onProgress = onProgress
    )

    /**
     * Streams raw terminal output over a dedicated PTY `ChannelExec` (e.g., `hc attach --observe`)
     * without disturbing the interactive `ChannelShell`. Cancelling the coroutine sends
     * `Ctrl+\` (`0x1C`) and disconnects only this exec channel so the remote observer exits cleanly.
     */
    suspend fun streamOutOfBandPty(
        command: String,
        cols: Int = 80,
        rows: Int = 24,
        connectTimeoutMs: Int = 6_000,
        onChunk: (ByteArray, Int) -> Unit
    ): Result<Unit> = transferController.streamOutOfBandPty(
        command = command,
        cols = cols,
        rows = rows,
        connectTimeoutMs = connectTimeoutMs,
        onChunk = onChunk
    )

    /**
     * Opens a transient bidirectional non-PTY `ChannelExec` for framed binary protocols such as
     * `hc connect` without disturbing the interactive shell channel.
     */
    internal suspend fun <T> runOutOfBandInteractiveExec(
        command: String,
        timeoutMs: Long = HERDR_READER_SSH_TIMEOUT_MS,
        block: suspend (BidirectionalExecChannel) -> Result<T>
    ): Result<T> = transferController.runOutOfBandInteractiveExec(
        command = command,
        timeoutMs = timeoutMs,
        block = block
    )

    /**
     * Executes a bounded one-shot command on a dedicated `ChannelExec` without disturbing
     * the interactive `ChannelShell` or terminal screen buffer.
     */
    suspend fun execOutOfBand(
        command: String,
        stdinBytes: ByteArray? = null,
        timeoutMs: Long = 12_000L,
        maxOutputBytes: Int = DEFAULT_OUT_OF_BAND_OUTPUT_BYTES
    ): Result<String> = transferController.execOutOfBand(
        command = command,
        stdinBytes = stdinBytes,
        timeoutMs = timeoutMs,
        maxOutputBytes = maxOutputBytes
    )

    /**
     * Streams arbitrary raw file bytes over an out-of-band SSH `ChannelExec` when connected,
     * or writes into app cache in local sandbox mode without image decoding or full-file RAM buffering.
     */
    internal suspend fun uploadFileStream(
        context: Context,
        fileName: String,
        openInputStream: () -> InputStream?,
        reportedSizeBytes: Long? = null,
        options: StreamExecOptions = StreamExecOptions()
    ): Result<String> = transferController.uploadFileStream(
        context = context,
        fileName = fileName,
        openInputStream = openInputStream,
        reportedSizeBytes = reportedSizeBytes,
        options = options
    )

    /**
     * Uploads PNG bytes over an out-of-band SSH `ChannelExec` when connected (including inline
     * `ssh user@host` inside the local tab), or stores into app cache in local sandbox mode.
     */
    suspend fun uploadSketchPng(context: Context, pngBytes: ByteArray, fileStem: String): Result<String> =
        transferController.uploadSketchPng(context, pngBytes, fileStem)

    internal fun localPrompt(): String = sandboxController.localPrompt()
}

internal fun createSshCoroutineExceptionHandler(tag: String): CoroutineExceptionHandler =
    CoroutineExceptionHandler { _, throwable ->
        runCatching {
            Log.e("SshSessionManager", "Uncaught async coroutine error ($tag)", throwable)
        }
    }

internal object SessionIoPool {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + createSshCoroutineExceptionHandler("SessionIoPool"))
}

private fun cancelAndDrainSessionManagerJobsForTest(oldVaultJob: Job?, oldSessions: List<ShellSession>) {
    runBlocking {
        withTimeoutOrNull(RESET_FOR_TEST_JOIN_TIMEOUT_MS) {
            oldVaultJob?.cancelAndJoin()
            for (s in oldSessions) {
                s.manualDisconnectRequested = true
                s.connectingAbortedByUser = true
                s.readerJob?.cancelAndJoin()
            }
            val poolChildren = SessionIoPool.scope.coroutineContext[Job]?.children?.toList().orEmpty()
            for (child in poolChildren) {
                child.cancelAndJoin()
            }
        }
    }
}

object SshSessionManager {
    private val _sessions = MutableStateFlow<List<ShellSession>>(emptyList())
    val sessions: StateFlow<List<ShellSession>> = _sessions.asStateFlow()

    private val _activeSessionId = MutableStateFlow("")
    val activeSessionId: StateFlow<String> = _activeSessionId.asStateFlow()

    private val _openHostManagerRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 16)
    val openHostManagerRequests: SharedFlow<Unit> = _openHostManagerRequests.asSharedFlow()

    var onClipboardCopy: ((String) -> Unit)? = null
    var onFileDownloadRequested: ((session: ShellSession, remotePath: String) -> Unit)? = null
    private var appContext: Context? = null
    private var credentialVaultStoreRef: HostCredentialVaultStore? = null
    private var observedVaultStore: HostCredentialVaultStore? = null
    private var vaultSyncJob: Job? = null

    @Volatile private var isAppInForeground: Boolean = true

    @Volatile private var keepAliveConfig: SshKeepAliveConfig = SshKeepAliveConfig()
    private val sessionListLock = Any()
    private val keepAliveSyncLock = Any()
    private val activeReconnectSessionIds = Collections.synchronizedSet(HashSet<String>())

    internal var realtimeClockMs: () -> Long = { System.nanoTime() / 1_000_000L }
    internal var keepAliveServiceController: KeepAliveServiceController = DefaultKeepAliveServiceController
    internal var sessionLinkCheck: (SshSessionConnection) -> Boolean = { it.isConnected }
    internal var sessionKeepAliveProber: (SshSessionConnection) -> Boolean = { conn ->
        conn.sendKeepAliveMsg()
        conn.isConnected
    }
    internal var sessionDisconnector: (SshSessionConnection) -> Unit = { it.disconnect() }
    internal var endpointProbeTimeoutMs: Int = DEFAULT_TCP_PROBE_TIMEOUT_MS
    internal var endpointProbeRunner: (HostEndpoint, SocketConnectConfig) -> EndpointProbeResult =
        { endpoint, config -> probeTcpEndpoint(endpoint, config) }
    internal var jschEndpointConnector: (
        SshConnectionRequest,
        HostEndpoint,
        SshLifecycleKeepAlivePlan
    ) -> SingleEndpointConnectOutcome<Session> = SshStreamConnector::attemptSingleJschEndpoint
    internal var sshStreamExecutor: SshStreamExecutor = SshStreamExecutor { request ->
        SshStreamConnector.executeJschStream(
            request = request,
            keepAlivePlanProvider = ::currentKeepAlivePlan,
            realtimeClockMs = realtimeClockMs,
            probeConfigProvider = { endpointProbeTimeoutMs to endpointProbeRunner },
            endpointConnectorProvider = { jschEndpointConnector }
        )
    }
    internal var wakeReconnectRetryAttempts: Int = DEFAULT_WAKE_RECONNECT_RETRY_ATTEMPTS
    internal var wakeReconnectRetryDelayMs: Long = DEFAULT_WAKE_RECONNECT_RETRY_DELAY_MS
    private val vaultCache = SshVaultStoreCache()
    internal var sshVaultStoreOverride: EncryptedSshStore? = null
    internal var savedProfilesProviderForTest: (() -> List<HostProfile>)? = null
    internal var savedSecretProviderForTest: ((String) -> HostSecret)? = null

    fun resolveVaultStore(context: Context? = null): EncryptedSshStore? =
        sshVaultStoreOverride ?: vaultCache.resolve(context ?: appContext)

    internal fun migrateLegacyKnownHostsIfPresent(
        filesDir: File?,
        store: EncryptedSshStore?
    ): LegacyKnownHostsMigrationResult? = InlineSshAndVaultCli.migrateLegacyKnownHostsFile(filesDir, store)

    fun bindCredentialVaultStore(vaultStore: HostCredentialVaultStore) {
        credentialVaultStoreRef = vaultStore
        if (observedVaultStore != vaultStore) {
            observedVaultStore = vaultStore
            bindProfilesFlow(vaultStore.profiles)
        }
    }

    internal fun currentSavedProfiles(): List<HostProfile> =
        savedProfilesProviderForTest?.invoke() ?: credentialVaultStoreRef?.profiles?.value.orEmpty()

    internal fun currentSavedSecret(profileId: String): HostSecret =
        savedSecretProviderForTest?.invoke(profileId) ?: credentialVaultStoreRef?.getSecret(profileId) ?: HostSecret()

    fun ensureInitialized(context: Context? = null, vault: CredentialVault? = null) {
        if (context != null) appContext = context.applicationContext
        if (vault != null) {
            bindCredentialVaultStore(vault.asHostCredentialVaultStore())
        }
        val effectiveCtx = appContext ?: context
        if (effectiveCtx != null) {
            AntigravityMicBridge.initialize(effectiveCtx)
        }
        val filesDir = safeFilesDir(effectiveCtx)
        val store = resolveVaultStore(effectiveCtx)
        if (vault != null && store != null) {
            runCatching { migrateLegacyPrivateKeys(vault, store) }
        }
        synchronized(sessionListLock) {
            ensureSandboxSessionInitializedLocked(
                sessionsFlow = _sessions,
                activeSessionIdFlow = _activeSessionId,
                filesDir = filesDir,
                onClipboardCopy = { onClipboardCopy?.invoke(it) },
                onFileDownloadRequested = { session, path -> onFileDownloadRequested?.invoke(session, path) }
            )
        }
    }

    internal fun bindProfilesFlow(profilesFlow: StateFlow<List<HostProfile>>): Job {
        vaultSyncJob?.cancel()
        val job = SessionIoPool.scope.launch {
            runCatching {
                profilesFlow.collect { profiles ->
                    syncUpdatedProfiles(profiles)
                }
            }.onFailure { err ->
                rethrowIfFatal(err)
                // Keep session manager resilient if profile collection terminates unexpectedly
            }
        }
        vaultSyncJob = job
        return job
    }

    internal fun syncUpdatedProfile(profile: HostProfile) {
        for (session in _sessions.value) {
            session.syncHostProfile(profile)
        }
    }

    internal fun syncUpdatedProfiles(profiles: List<HostProfile>) {
        if (profiles.isEmpty()) return
        val byId = profiles.associateBy { it.id }
        _sessions.value.forEach { session ->
            session.hostProfile?.id?.let(byId::get)?.let(session::syncHostProfile)
        }
    }

    internal fun setSessionsForTest(
        sessions: List<ShellSession>,
        activeId: String = sessions.firstOrNull()?.id.orEmpty()
    ) {
        synchronized(sessionListLock) {
            _sessions.value = sessions
            _activeSessionId.value = activeId
        }
    }

    internal fun resetForTest() {
        val oldVaultJob = vaultSyncJob
        vaultSyncJob = null
        val oldSessions = synchronized(sessionListLock) {
            val snapshot = _sessions.value
            _sessions.value = emptyList()
            _activeSessionId.value = ""
            snapshot
        }
        cancelAndDrainSessionManagerJobsForTest(oldVaultJob, oldSessions)
        credentialVaultStoreRef = null
        observedVaultStore = null
        appContext = null
        isAppInForeground = true
        keepAliveConfig = SshKeepAliveConfig()
        activeReconnectSessionIds.clear()
        realtimeClockMs = { System.nanoTime() / 1_000_000L }
        keepAliveServiceController = DefaultKeepAliveServiceController
        sessionLinkCheck = { it.isConnected }
        sessionKeepAliveProber = { conn ->
            conn.sendKeepAliveMsg()
            conn.isConnected
        }
        sessionDisconnector = { it.disconnect() }
        endpointProbeTimeoutMs = DEFAULT_TCP_PROBE_TIMEOUT_MS
        endpointProbeRunner = { endpoint, config -> probeTcpEndpoint(endpoint, config) }
        jschEndpointConnector = SshStreamConnector::attemptSingleJschEndpoint
        sshStreamExecutor = SshStreamExecutor { request ->
            SshStreamConnector.executeJschStream(
                request = request,
                keepAlivePlanProvider = ::currentKeepAlivePlan,
                realtimeClockMs = realtimeClockMs,
                probeConfigProvider = { endpointProbeTimeoutMs to endpointProbeRunner },
                endpointConnectorProvider = { jschEndpointConnector }
            )
        }
        wakeReconnectRetryAttempts = DEFAULT_WAKE_RECONNECT_RETRY_ATTEMPTS
        wakeReconnectRetryDelayMs = DEFAULT_WAKE_RECONNECT_RETRY_DELAY_MS
        sshVaultStoreOverride = null
        savedProfilesProviderForTest = null
        savedSecretProviderForTest = null
        onFileDownloadRequested = null
        AntigravityMicBridge.resetForTest()
        vaultCache.clear()
    }

    internal fun isAppInForegroundNow(): Boolean = isAppInForeground

    fun selectSession(sessionId: String) {
        synchronized(sessionListLock) {
            if (_sessions.value.any { it.id == sessionId }) {
                _activeSessionId.value = sessionId
            }
        }
    }

    fun currentKeepAlivePlan(): SshLifecycleKeepAlivePlan = resolveSshLifecycleKeepAlivePlan(
        inForeground = isAppInForeground,
        activeRemoteCount = activeRemoteCount(),
        config = keepAliveConfig
    )

    internal fun shouldRunKeepAliveService(): Boolean = currentKeepAlivePlan().shouldRunService

    fun onAppForegroundChanged(context: Context, inForeground: Boolean) {
        appContext = context.applicationContext
        val wasForeground = isAppInForeground
        val prevPlan = currentKeepAlivePlan()
        isAppInForeground = inForeground
        refreshServiceState(context)

        val shouldProbeOnWake = !wasForeground &&
            inForeground &&
            prevPlan.serverAliveIntervalMs != FOREGROUND_SERVER_ALIVE_INTERVAL_MS
        applyKeepAliveTimingToConnectedSessions(
            probeDeadLinks = shouldProbeOnWake,
            context = context
        )
    }

    fun updateBackgroundKeepAlivePolicy(
        policy: SshBackgroundKeepAlivePolicy,
        longKeepAliveTimeoutMs: Long = DEFAULT_LONG_KEEPALIVE_TIMEOUT_MS,
        context: Context? = null
    ) {
        if (context != null) {
            appContext = context.applicationContext
        }
        keepAliveConfig = SshKeepAliveConfig(
            policy = policy,
            longKeepAliveTimeoutMs = sanitizeLongKeepAliveTimeoutMs(longKeepAliveTimeoutMs)
        )
        val effectiveContext = context ?: appContext
        effectiveContext?.let { refreshServiceState(it) }
        applyKeepAliveTimingToConnectedSessions(
            probeDeadLinks = false,
            context = effectiveContext
        )
    }

    internal fun applyKeepAliveToConnection(connection: SshSessionConnection, plan: SshLifecycleKeepAlivePlan) {
        synchronized(keepAliveSyncLock) {
            connection.applyKeepAlive(plan.serverAliveIntervalMs, plan.serverAliveCountMax)
        }
    }

    internal fun applyKeepAliveToSession(sshSession: Session, plan: SshLifecycleKeepAlivePlan) {
        applyKeepAliveToConnection(JschSshSessionConnection(sshSession), plan)
    }

    internal fun syncChannelKeepAliveOnActivation(sshSession: Session) {
        synchronized(keepAliveSyncLock) {
            runCatching { SshReconnectSupport.applyKeepAliveConfigToJschSession(sshSession, currentKeepAlivePlan()) }
        }
    }

    private fun applyKeepAliveTimingToConnectedSessions(probeDeadLinks: Boolean, context: Context?) {
        val connectedSnapshot = synchronized(sessionListLock) {
            selectConnectedSessionsForKeepAlive(_sessions.value, sessionLinkCheck)
        }
        if (connectedSnapshot.isEmpty()) return

        SessionIoPool.scope.launch {
            for (session in connectedSnapshot) {
                syncSingleSessionKeepAlive(session, probeDeadLinks, context)
            }
        }
    }

    private suspend fun syncSingleSessionKeepAlive(session: ShellSession, probeDeadLinks: Boolean, context: Context?) {
        val activeConn = session.activeTransportSession ?: return
        val state = applyKeepAliveToLiveConnection(
            session = session,
            conn = activeConn,
            lock = keepAliveSyncLock,
            linkCheck = sessionLinkCheck,
            planProvider = ::currentKeepAlivePlan
        )
        if (!probeDeadLinks || session.isSandbox || state != ConnectionState.CONNECTED) return
        session.armWakeProbe(realtimeClockMs())
        val probeOk = runCatching { sessionKeepAliveProber(activeConn) }.getOrDefault(false)
        if (!probeOk && !session.manualDisconnectRequested && !session.connectingAbortedByUser) {
            session.clearWakeProbe()
            runCatching { sessionDisconnector(activeConn) }
            runCatching { session.readerJob?.join() }
            if (isAppInForeground && session.canAutoReconnectOnWake && context != null) {
                reconnectSession(context, session.id, isAutoWake = true)
            }
        }
    }

    internal fun runInlineSshInSession(sessionObj: ShellSession, request: SshCliRequest) {
        InlineSshAndVaultCli.launchInlineSandboxJob(appContext, sessionObj) {
            InlineSshAndVaultCli.executeInlineSshCoroutine(
                appContext,
                sessionObj,
                request,
                resolveVaultStore(appContext)
            )
        }
    }

    internal fun runSshVaultBuiltinCommand(sessionObj: ShellSession, cmd: String) {
        val ctx = appContext
        val store = resolveVaultStore(ctx)
        InlineSshAndVaultCli.dispatchSshVaultBuiltinCommand(ctx, sessionObj, store, cmd)
    }

    fun findActiveConnectedSshSession(profile: HostProfile? = null): ShellSession? =
        selectActiveConnectedSshSession(_sessions.value, _activeSessionId.value, profile)

    suspend fun prepareRemoteSshSyncForActiveSession(
        context: Context,
        sessionObj: ShellSession
    ): Result<PreparedSshSync> =
        SshSyncStagingCoordinator.prepareSyncForActiveSession(resolveVaultStore(context), sessionObj)

    suspend fun prepareRemoteSshSyncForProfile(
        context: Context,
        profile: HostProfile,
        secret: HostSecret,
        promptCallback: suspend (SshComposeAuthPrompt) -> SshComposeAuthResponse
    ): Result<PreparedSshSync> = SshSyncStagingCoordinator.prepareSyncForProfile(
        SshProfileSyncAuthRequest(
            context = context,
            store = resolveVaultStore(context),
            existingConnected = findActiveConnectedSshSession(profile)?.activeTransportSession,
            profile = profile,
            secret = secret,
            promptCallback = promptCallback
        )
    )

    internal fun refreshServiceStateIfNeeded(context: Context) {
        refreshServiceState(context)
    }

    fun connectHost(context: Context, profile: HostProfile, secret: HostSecret): ShellSession {
        appContext = context.applicationContext
        val sessionObj = ShellSession(
            initialTitle = profile.displayTitle,
            isSandbox = false,
            hostProfile = profile,
            onClipboardCopy = { onClipboardCopy?.invoke(it) },
            onFileDownloadRequested = { session, path -> onFileDownloadRequested?.invoke(session, path) }
        )
        sessionObj.realtimeClockMs = realtimeClockMs
        sessionObj.resetDisconnectTrackingForConnect()
        synchronized(sessionListLock) {
            _sessions.value = _sessions.value + sessionObj
            _activeSessionId.value = sessionObj.id
        }
        sessionObj.updateState(ConnectionState.CONNECTING)
        val initialTarget = resolveEndpointCandidates(profile).firstOrNull()?.label
            ?: "${profile.host}:${profile.port}"
        sessionObj.emulator.processText(
            "\u001B[36m[DuoShell] Connecting to ${profile.username}@$initialTarget ...\u001B[0m\r\n"
        )

        refreshServiceState(context)

        val job = SessionIoPool.scope.launch(start = CoroutineStart.LAZY) {
            try {
                runCatching {
                    SshKeyGenerator.ensureCryptoProvider()
                    val connRequest = SshConnectionRequest(
                        context = context,
                        sessionObj = sessionObj,
                        profile = profile,
                        secret = secret,
                        mode = SshConnectMode.INITIAL,
                        sshVaultStore = resolveVaultStore(context)
                    )
                    val outcome = sshStreamExecutor.execute(connRequest)
                    applyDisconnectOutcome(
                        context = context,
                        sessionObj = sessionObj,
                        profile = profile,
                        mode = SshConnectMode.INITIAL,
                        outcome = outcome
                    )
                }.onFailure { err ->
                    handleConnectionJobFailure(context, sessionObj, profile, SshConnectMode.INITIAL, err)
                }
            } finally {
                refreshServiceState(context)
            }
        }
        sessionObj.readerJob = job
        job.start()

        return sessionObj
    }

    fun reconnectAbnormalSessionsOnWake(context: Context): Int {
        appContext = context.applicationContext
        var triggered = 0
        val snapshot = synchronized(sessionListLock) { _sessions.value }
        for (session in snapshot) {
            if (session.canAutoReconnectOnWake && reconnectSession(context, session.id, isAutoWake = true)) {
                triggered++
            }
        }
        return triggered
    }

    fun reconnectSession(context: Context, sessionId: String, isAutoWake: Boolean = false): Boolean {
        appContext = context.applicationContext
        val sessionObj = synchronized(sessionListLock) { _sessions.value.find { it.id == sessionId } }
        val profile = sessionObj?.hostProfile
        val canStart = sessionObj != null &&
            profile != null &&
            SshReconnectSupport.canAttemptReconnect(sessionObj, isAutoWake) &&
            activeReconnectSessionIds.add(sessionId)
        if (!canStart) return false

        launchReconnectJob(context, sessionObj!!, profile!!, isAutoWake)
        return true
    }

    private fun launchReconnectJob(
        context: Context,
        sessionObj: ShellSession,
        profile: HostProfile,
        isAutoWake: Boolean
    ) {
        val sessionId = sessionObj.id
        sessionObj.realtimeClockMs = realtimeClockMs
        sessionObj.resetDisconnectTrackingForConnect(clearDisconnectReason = false)
        sessionObj.clearRemoteUserVars()
        sessionObj.setDisconnectBannerState(
            reason = if (isAutoWake) DisconnectReason.ABNORMAL_DROP else sessionObj.disconnectReason,
            message = "正在重连 ${profile.displayTitle}...",
            dismissed = false
        )
        sessionObj.updateState(ConnectionState.CONNECTING)
        refreshServiceState(context)

        val mode = if (isAutoWake) SshConnectMode.WAKE_AUTO_RECONNECT else SshConnectMode.MANUAL_RETRY

        val job = SessionIoPool.scope.launch(start = CoroutineStart.LAZY) {
            try {
                runCatching {
                    SshKeyGenerator.ensureCryptoProvider()
                    val secret = currentSavedSecret(profile.id)
                    val outcome = SshReconnectSupport.executeReconnectWithWakeGrace(
                        WakeReconnectGraceParams(
                            request = SshConnectionRequest(
                                context = context,
                                sessionObj = sessionObj,
                                profile = profile,
                                secret = secret,
                                mode = mode,
                                sshVaultStore = resolveVaultStore(context)
                            ),
                            executor = sshStreamExecutor,
                            retryAttempts = wakeReconnectRetryAttempts,
                            retryDelayMs = wakeReconnectRetryDelayMs,
                            isAbortedOrRemoved = ::isSessionAbortedOrRemoved
                        )
                    )
                    applyDisconnectOutcome(context, sessionObj, profile, mode, outcome)
                }.onFailure { err ->
                    handleConnectionJobFailure(context, sessionObj, profile, mode, err)
                }
            } finally {
                activeReconnectSessionIds.remove(sessionId)
                refreshServiceState(context)
            }
        }
        sessionObj.readerJob = job
        if (sessionObj.manualDisconnectRequested || sessionObj.connectingAbortedByUser) {
            job.cancel()
            activeReconnectSessionIds.remove(sessionId)
            finalizeCancelledConnectionIfStillConnecting(context, sessionObj, profile, mode)
            refreshServiceState(context)
        } else {
            job.start()
        }
    }

    private fun handleConnectionJobFailure(
        context: Context,
        sessionObj: ShellSession,
        profile: HostProfile,
        mode: SshConnectMode,
        error: Throwable
    ) {
        when (error) {
            is CancellationException -> {
                finalizeCancelledConnectionIfStillConnecting(context, sessionObj, profile, mode)
                throw error
            }
            is Error -> throw error
            else -> SshReconnectSupport.handleUnexpectedSessionCoroutineError(context, sessionObj, profile, mode, error)
        }
    }

    private fun finalizeCancelledConnectionIfStillConnecting(
        context: Context?,
        sessionObj: ShellSession,
        profile: HostProfile,
        mode: SshConnectMode
    ) {
        val existsInList = synchronized(sessionListLock) { _sessions.value.any { it.id == sessionObj.id } }
        if (!existsInList || sessionObj.state.value != ConnectionState.CONNECTING) return
        applyDisconnectOutcome(
            context = context,
            sessionObj = sessionObj,
            profile = profile,
            mode = mode,
            outcome = SshReconnectSupport.resolveCancelledDisconnectOutcome(sessionObj)
        )
    }

    private fun isSessionAbortedOrRemoved(sessionObj: ShellSession): Boolean {
        return sessionObj.manualDisconnectRequested ||
            sessionObj.connectingAbortedByUser ||
            synchronized(sessionListLock) { _sessions.value.none { it.id == sessionObj.id } }
    }

    internal fun applyDisconnectOutcome(
        context: Context?,
        sessionObj: ShellSession,
        profile: HostProfile,
        mode: SshConnectMode,
        outcome: SshDisconnectOutcome
    ) {
        when {
            mode.returnToLocalShellOnExit -> SshReconnectSupport.applyInlineShellExitOutput(
                sessionObj,
                profile,
                outcome
            )
            synchronized(sessionListLock) { _sessions.value.none { it.id == sessionObj.id } } -> Unit
            outcome.shouldAutoCloseTab && outcome.reason == DisconnectReason.USER_EOF_EXIT -> {
                sessionObj.emulator.resetSessionModes()
                sessionObj.clearOscTitle()
                sessionObj.setDisconnectBannerState(DisconnectReason.USER_EOF_EXIT, null, dismissed = true)
                removeClosedSession(context, sessionObj.id, emitHostManagerIfNoRemote = true)
            }
            else -> {
                // Preserve full terminal buffer (including alt buffer!) on abnormal drop, manual disconnect, or error exit.
                sessionObj.emulator.resetInputModesPreservingScreen()
                if (outcome.reason == DisconnectReason.MANUAL_DISCONNECT) {
                    sessionObj.clearOscTitle()
                }
                sessionObj.setDisconnectBannerState(outcome.reason, outcome.bannerMessage, dismissed = false)
                sessionObj.updateState(outcome.targetState)
                scheduleWakeProbeReconnectIfNeeded(context, sessionObj, outcome)
            }
        }
    }

    private fun scheduleWakeProbeReconnectIfNeeded(
        context: Context?,
        sessionObj: ShellSession,
        outcome: SshDisconnectOutcome
    ) {
        val appCtx = context ?: return
        val shouldAutoReconnect = outcome.reason == DisconnectReason.ABNORMAL_DROP &&
            sessionObj.consumeWakeProbeIfActive(realtimeClockMs()) &&
            isAppInForeground &&
            !sessionObj.manualDisconnectRequested &&
            !sessionObj.connectingAbortedByUser
        if (!shouldAutoReconnect) return
        val priorJob = sessionObj.readerJob
        SessionIoPool.scope.launch {
            runCatching { priorJob?.join() }
            if (isAppInForeground && sessionObj.canAutoReconnectOnWake) {
                reconnectSession(appCtx, sessionObj.id, isAutoWake = true)
            }
        }
    }

    fun closeSession(context: Context, sessionId: String) {
        val target = synchronized(sessionListLock) { _sessions.value.find { it.id == sessionId } } ?: return
        SshReconnectSupport.disconnectSessionTransportAsync(target)
        removeClosedSession(context, sessionId, emitHostManagerIfNoRemote = false)
    }

    private fun removeClosedSession(context: Context?, sessionId: String, emitHostManagerIfNoRemote: Boolean) {
        val shouldEmitHostManager = synchronized(sessionListLock) {
            val currentSessions = _sessions.value
            if (currentSessions.none { it.id == sessionId }) {
                false
            } else {
                val remaining = currentSessions.filterNot { it.id == sessionId }
                if (remaining.isEmpty()) {
                    val localTab = createLocalSandboxSession(
                        filesDir = safeFilesDir(context ?: appContext),
                        onClipboardCopy = { onClipboardCopy?.invoke(it) },
                        onFileDownloadRequested = { session, path -> onFileDownloadRequested?.invoke(session, path) }
                    )
                    _sessions.value = listOf(localTab)
                    _activeSessionId.value = localTab.id
                } else {
                    _sessions.value = remaining
                    if (_activeSessionId.value == sessionId) {
                        _activeSessionId.value = remaining.last().id
                    }
                }
                emitHostManagerIfNoRemote && _sessions.value.none { !it.isSandbox }
            }
        }
        context?.let { refreshServiceState(it) }
        if (shouldEmitHostManager) {
            _openHostManagerRequests.tryEmit(Unit)
        }
    }

    fun disconnectAllRemote(context: Context) {
        val snapshot = synchronized(sessionListLock) { _sessions.value.toList() }
        SshReconnectSupport.disconnectAllRemoteSessions(snapshot)
        keepAliveServiceController.stop(context)
    }

    fun activeRemoteCount(): Int = _sessions.value.count {
        it.state.value == ConnectionState.CONNECTED || it.state.value == ConnectionState.CONNECTING
    }

    private fun refreshServiceState(context: Context) {
        val plan = currentKeepAlivePlan()
        if (plan.shouldRunService && activeRemoteCount() > 0) {
            val started = keepAliveServiceController.start(context)
            if (!started) {
                val now = realtimeClockMs()
                synchronized(sessionListLock) {
                    _sessions.value.forEach { session ->
                        if (!session.isSandbox && session.state.value == ConnectionState.CONNECTED) {
                            session.armWakeProbe(now)
                        }
                    }
                }
            }
        } else {
            keepAliveServiceController.stop(context)
        }
    }
}

private fun selectConnectedSessionsForKeepAlive(
    sessions: List<ShellSession>,
    linkCheck: (SshSessionConnection) -> Boolean
): List<ShellSession> = sessions.filter { session ->
    val state = session.state.value
    val isLiveLink = session.activeTransportSession?.let(linkCheck) == true
    isLiveLink && (state == ConnectionState.CONNECTED || state == ConnectionState.CONNECTING)
}

private fun applyKeepAliveToLiveConnection(
    session: ShellSession,
    conn: SshSessionConnection,
    lock: Any,
    linkCheck: (SshSessionConnection) -> Boolean,
    planProvider: () -> SshLifecycleKeepAlivePlan
): ConnectionState? = synchronized(lock) {
    val curState = session.state.value
    val isLiveState = curState == ConnectionState.CONNECTED || curState == ConnectionState.CONNECTING
    if (!isLiveState || !linkCheck(conn)) {
        null
    } else {
        val plan = planProvider()
        runCatching { conn.applyKeepAlive(plan.serverAliveIntervalMs, plan.serverAliveCountMax) }
        curState
    }
}

private fun createLocalSandboxSession(
    filesDir: File?,
    onClipboardCopy: (String) -> Unit,
    onFileDownloadRequested: (ShellSession, String) -> Unit
): ShellSession = ShellSession(
    initialTitle = LOCAL_SANDBOX_TITLE,
    isSandbox = true,
    onClipboardCopy = onClipboardCopy,
    onFileDownloadRequested = onFileDownloadRequested
).apply {
    bindLocalSandboxFilesDir(filesDir)
}

private fun ensureSandboxSessionInitializedLocked(
    sessionsFlow: MutableStateFlow<List<ShellSession>>,
    activeSessionIdFlow: MutableStateFlow<String>,
    filesDir: File?,
    onClipboardCopy: (String) -> Unit,
    onFileDownloadRequested: (ShellSession, String) -> Unit
) {
    if (sessionsFlow.value.isEmpty()) {
        val localTab = createLocalSandboxSession(filesDir, onClipboardCopy, onFileDownloadRequested)
        sessionsFlow.value = listOf(localTab)
        activeSessionIdFlow.value = localTab.id
    } else if (filesDir != null) {
        sessionsFlow.value.filter { it.isSandbox }.forEach { it.bindLocalSandboxFilesDir(filesDir) }
    }
}

private fun HostProfile.hasSameEndpointAndUser(other: HostProfile): Boolean =
    host.equals(other.host, ignoreCase = true) &&
        port == other.port &&
        username == other.username

internal fun selectActiveConnectedSshSession(
    sessions: List<ShellSession>,
    activeId: String,
    profile: HostProfile?
): ShellSession? {
    if (profile != null) {
        return sessions.firstOrNull { s ->
            val sessionProfile = s.hostProfile
            s.state.value == ConnectionState.CONNECTED &&
                s.isRemoteTransportConnected &&
                sessionProfile != null &&
                sessionProfile.id == profile.id &&
                sessionProfile.hasSameEndpointAndUser(profile)
        }
    }
    return sessions.firstOrNull {
        it.id == activeId &&
            it.state.value == ConnectionState.CONNECTED &&
            it.isRemoteTransportConnected
    } ?: sessions.firstOrNull {
        it.state.value == ConnectionState.CONNECTED &&
            it.isRemoteTransportConnected
    }
}
