/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import androidx.core.content.ContextCompat
import com.jcraft.jsch.Session
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private const val AGY_MIC_LOG_TAG = "AntigravityMicBridge"

internal const val ANTIGRAVITY_MIC_LOOPBACK_HOST = "127.0.0.1"
internal const val ANTIGRAVITY_MIC_REMOTE_PORT = 24713
internal const val ANTIGRAVITY_MIC_ENV_VAR = "ANTIGRAVITY_MIC"
internal const val ANTIGRAVITY_MIC_SAMPLE_RATE_HZ = 16_000
internal const val ANTIGRAVITY_MIC_CHUNK_BYTES = 1280
private const val ANTIGRAVITY_MIC_SERVER_BACKLOG = 4
private const val ANTIGRAVITY_MIC_MIN_BUFFER_MULTIPLIER = 2
private const val ANTIGRAVITY_MIC_MIN_CHUNK_BUFFERS = 4

enum class AntigravityMicState {
    DISABLED,
    READY,
    RECORDING,
    PERMISSION_REQUIRED
}

data class AntigravityMicConfig(
    val enabled: Boolean = true,
    val autoExportEnv: Boolean = true,
    val remotePort: Int = ANTIGRAVITY_MIC_REMOTE_PORT
)

internal data class AntigravityMicAttachResult(
    val forwarded: Boolean,
    val remotePort: Int = ANTIGRAVITY_MIC_REMOTE_PORT,
    val autoExportEnv: Boolean = false
) {
    val envValue: String
        get() = "$ANTIGRAVITY_MIC_LOOPBACK_HOST:$remotePort"
}

/**
 * Minimal blocking PCM capture contract matching Antigravity CLI's `agy mic-serve` wire format
 * (16 kHz, 16-bit signed little-endian mono raw PCM, zero header).
 */
internal interface PcmAudioCapture : AutoCloseable {
    fun read(buffer: ByteArray, offset: Int, length: Int): Int
}

internal interface PcmAudioCaptureFactory {
    fun hasPermission(): Boolean
    fun open(): PcmAudioCapture?
}

internal class AndroidPcmAudioCaptureFactory(
    private val context: Context
) : PcmAudioCaptureFactory {

    override fun hasPermission(): Boolean = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.RECORD_AUDIO
    ) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    override fun open(): PcmAudioCapture? {
        val minBuf = if (hasPermission()) {
            AudioRecord.getMinBufferSize(
                ANTIGRAVITY_MIC_SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
        } else {
            -1
        }
        val record = if (minBuf > 0) {
            val bufferSize = maxOf(
                minBuf * ANTIGRAVITY_MIC_MIN_BUFFER_MULTIPLIER,
                ANTIGRAVITY_MIC_CHUNK_BYTES * ANTIGRAVITY_MIC_MIN_CHUNK_BUFFERS
            )
            createAudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, bufferSize)
                ?: createAudioRecord(MediaRecorder.AudioSource.MIC, bufferSize)
        } else {
            null
        }
        return record?.let(::startAudioRecordCapture)
    }

    @SuppressLint("MissingPermission")
    private fun startAudioRecordCapture(record: AudioRecord): PcmAudioCapture? = runCatching {
        record.startRecording()
        if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
            AndroidPcmAudioCapture(record)
        } else {
            record.release()
            null
        }
    }.getOrElse { err ->
        runCatching { record.release() }
        runCatching { Log.w(AGY_MIC_LOG_TAG, "Failed to start AudioRecord", err) }
        null
    }

    @SuppressLint("MissingPermission")
    private fun createAudioRecord(source: Int, bufferSize: Int): AudioRecord? {
        val candidate = runCatching {
            AudioRecord(
                source,
                ANTIGRAVITY_MIC_SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize
            )
        }.getOrNull()
        val initialized = candidate != null && candidate.state == AudioRecord.STATE_INITIALIZED
        if (candidate != null && !initialized) {
            runCatching { candidate.release() }
        }
        return if (initialized) candidate else null
    }
}

private class AndroidPcmAudioCapture(
    private val record: AudioRecord
) : PcmAudioCapture {
    private val closed = AtomicBoolean(false)

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        if (closed.get()) -1 else record.read(buffer, offset, length)

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { record.stop() }
        runCatching { record.release() }
    }
}

/**
 * Localhost-only TCP server compatible with Antigravity CLI's `ANTIGRAVITY_MIC` / `agy mic-serve`.
 *
 * Audio capture is strictly lazy: [PcmAudioCaptureFactory.open] is called only while an inbound
 * TCP client (forwarded from remote `agy /record`) is connected, and released immediately on EOF.
 */
internal class AntigravityMicServer(
    private val captureFactory: PcmAudioCaptureFactory,
    private val onPermissionRequired: () -> Unit = {}
) {
    private val lock = Any()
    private val clientSequence = AtomicLong(0L)
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private var activeClientSocket: Socket? = null
    private var activeClientToken: Long = 0L

    private val _state = MutableStateFlow(AntigravityMicState.DISABLED)
    val state: StateFlow<AntigravityMicState> = _state.asStateFlow()

    val localPort: Int
        get() = synchronized(lock) { serverSocket?.localPort ?: -1 }

    val isRunning: Boolean
        get() = synchronized(lock) { serverSocket?.let { !it.isClosed } == true }

    fun start(): Int = synchronized(lock) {
        val existing = serverSocket?.takeIf { !it.isClosed }
        if (existing != null) {
            existing.localPort
        } else {
            val socket = ServerSocket(
                0,
                ANTIGRAVITY_MIC_SERVER_BACKLOG,
                InetAddress.getByName(ANTIGRAVITY_MIC_LOOPBACK_HOST)
            )
            serverSocket = socket
            _state.value = AntigravityMicState.READY
            acceptThread = Thread({ acceptLoop(socket) }, "DuoShell-AgyMicAccept").apply {
                isDaemon = true
                start()
            }
            socket.localPort
        }
    }

    fun clearPermissionRequired() {
        synchronized(lock) {
            if (_state.value == AntigravityMicState.PERMISSION_REQUIRED) {
                _state.value = if (serverSocket?.isClosed == false) {
                    AntigravityMicState.READY
                } else {
                    AntigravityMicState.DISABLED
                }
            }
        }
    }

    fun stop() {
        val socketToClose: ServerSocket?
        val clientToClose: Socket?
        synchronized(lock) {
            socketToClose = serverSocket
            clientToClose = activeClientSocket
            serverSocket = null
            activeClientSocket = null
            acceptThread = null
            _state.value = AntigravityMicState.DISABLED
        }
        runCatching { clientToClose?.close() }
        runCatching { socketToClose?.close() }
    }

    private fun acceptLoop(server: ServerSocket) {
        while (!server.isClosed) {
            val client = try {
                server.accept()
            } catch (_: IOException) {
                break
            }
            handleIncomingClient(client)
        }
    }

    private fun handleIncomingClient(client: Socket) {
        runCatching { client.tcpNoDelay = true }
        val token = clientSequence.incrementAndGet()
        val registered = registerIncomingClient(client, token)
        if (!registered) {
            runCatching { client.close() }
            return
        }
        startCaptureForClient(client, token)
    }

    private fun registerIncomingClient(client: Socket, token: Long): Boolean {
        var accepted = false
        var previousClient: Socket? = null
        synchronized(lock) {
            if (serverSocket?.isClosed == false) {
                previousClient = activeClientSocket
                activeClientSocket = client
                activeClientToken = token
                accepted = true
            }
        }
        runCatching { previousClient?.close() }
        return accepted
    }

    private fun startCaptureForClient(client: Socket, token: Long) {
        if (!captureFactory.hasPermission()) {
            finishClient(client, token, nextState = AntigravityMicState.PERMISSION_REQUIRED)
            onPermissionRequired()
            return
        }
        val capture = captureFactory.open()
        if (capture == null) {
            finishClient(client, token, nextState = AntigravityMicState.READY)
            return
        }
        synchronized(lock) {
            if (activeClientToken == token && serverSocket?.isClosed == false) {
                _state.value = AntigravityMicState.RECORDING
            }
        }
        Thread({ streamClient(client, capture, token) }, "DuoShell-AgyMicStream-$token").apply {
            isDaemon = true
            start()
        }
    }

    private fun streamClient(client: Socket, capture: PcmAudioCapture, token: Long) {
        val eofWatcher = Thread({ watchClientEof(client) }, "DuoShell-AgyMicEof-$token").apply {
            isDaemon = true
            start()
        }
        try {
            val out = client.getOutputStream()
            val buffer = ByteArray(ANTIGRAVITY_MIC_CHUNK_BYTES)
            while (!client.isClosed) {
                val readCount = capture.read(buffer, 0, buffer.size)
                if (readCount <= 0) break
                out.write(buffer, 0, readCount)
                out.flush()
            }
        } catch (_: IOException) {
            // Remote `agy /record` closed the forwarded socket or SSH link dropped.
        } finally {
            runCatching { capture.close() }
            finishClient(client, token, nextState = AntigravityMicState.READY)
            eofWatcher.interrupt()
        }
    }

    private fun watchClientEof(client: Socket) {
        val drain = ByteArray(64)
        try {
            val input = client.getInputStream()
            while (!client.isClosed) {
                if (input.read(drain) < 0) break
            }
        } catch (_: IOException) {
            // Expected when client socket closes from streaming side.
        } finally {
            runCatching { client.close() }
        }
    }

    private fun finishClient(client: Socket, token: Long, nextState: AntigravityMicState) {
        runCatching { client.close() }
        synchronized(lock) {
            if (activeClientToken == token) {
                activeClientSocket = null
                _state.value = if (serverSocket?.isClosed == false) {
                    nextState
                } else {
                    AntigravityMicState.DISABLED
                }
            }
        }
    }
}

internal fun buildAntigravityMicExportLine(
    attachResult: AntigravityMicAttachResult,
    existingStartupCommand: String
): String? {
    val shouldExport = attachResult.forwarded &&
        attachResult.autoExportEnv &&
        !existingStartupCommand.contains(ANTIGRAVITY_MIC_ENV_VAR)
    return if (shouldExport) " export $ANTIGRAVITY_MIC_ENV_VAR=${attachResult.envValue}" else null
}

internal fun buildAntigravityHostKey(host: String, port: Int): String = "${host.trim().lowercase()}:$port"

internal interface SshReversePortForwarder {
    fun addForwarding(session: Session, remotePort: Int, localPort: Int)
    fun removeForwarding(session: Session, remotePort: Int)
}

private object DefaultJschReversePortForwarder : SshReversePortForwarder {
    override fun addForwarding(session: Session, remotePort: Int, localPort: Int) {
        session.setPortForwardingR(
            ANTIGRAVITY_MIC_LOOPBACK_HOST,
            remotePort,
            ANTIGRAVITY_MIC_LOOPBACK_HOST,
            localPort
        )
    }

    override fun removeForwarding(session: Session, remotePort: Int) {
        session.delPortForwardingR(ANTIGRAVITY_MIC_LOOPBACK_HOST, remotePort)
    }
}

private data class ForwardOwnership(
    val sessionId: String,
    val sshSession: Session,
    val remotePort: Int
)

private fun ForwardOwnership?.isReusableFor(remotePort: Int): Boolean =
    this != null && sshSession.isConnected && this.remotePort == remotePort

private fun resolveSessionHostKey(session: ShellSession): String? {
    val ssh = session.jschSession
    val host = ssh?.host?.takeIf { it.isNotBlank() } ?: session.activeEndpointHost ?: session.hostProfile?.host
    val port = ssh?.port?.takeIf { it > 0 } ?: session.hostProfile?.port
    return if (ssh != null && host != null && port != null) buildAntigravityHostKey(host, port) else null
}

private fun isConnectedRemoteSession(session: ShellSession): Boolean = session.jschSession?.isConnected == true

private fun findSuccessorSessionForHost(
    remainingSessions: List<ShellSession>,
    excludedSessionId: String,
    hostKey: String
): ShellSession? = remainingSessions.firstOrNull { candidate ->
    candidate.id != excludedSessionId &&
        isConnectedRemoteSession(candidate) &&
        resolveSessionHostKey(candidate) == hostKey
}

private fun isGenerationValid(
    config: AntigravityMicConfig,
    currentGen: Long,
    expectedGen: Long,
    server: AntigravityMicServer?
): Boolean = config.enabled && currentGen == expectedGen && server?.isRunning == true

private fun tryAddForwarding(
    forwarder: SshReversePortForwarder,
    hostKey: String,
    sshSession: Session,
    remotePort: Int,
    localPort: Int
): Boolean = runCatching {
    forwarder.addForwarding(sshSession, remotePort, localPort)
    true
}.getOrElse { err ->
    runCatching {
        Log.w(
            AGY_MIC_LOG_TAG,
            "Reverse mic port forwarding skipped for $hostKey:$remotePort (${err.message})"
        )
    }
    false
}

private fun removeForwardBestEffort(forwarder: SshReversePortForwarder, session: Session, remotePort: Int) {
    runCatching {
        if (session.isConnected) {
            forwarder.removeForwarding(session, remotePort)
        }
    }
}

/**
 * Coordinates one shared loopback [AntigravityMicServer] with SSH reverse port forwards across
 * all live [ShellSession]s, including multi-tab host sharing and automatic handover on disconnect.
 */
object AntigravityMicBridge {
    private val lock = Any()
    private val hostLocks = ConcurrentHashMap<String, Any>()
    private val hostOwners = LinkedHashMap<String, ForwardOwnership>()
    private val sessionHostKeys = LinkedHashMap<String, String>()

    @Volatile
    private var config = AntigravityMicConfig()

    @Volatile
    private var captureFactory: PcmAudioCaptureFactory? = null

    @Volatile
    private var server: AntigravityMicServer? = null

    private var serverGeneration: Long = 0L
    private var serverStateJob: Job? = null

    @Volatile
    internal var reversePortForwarder: SshReversePortForwarder = DefaultJschReversePortForwarder

    @Volatile
    var onPermissionRequired: (() -> Unit)? = null

    private val _state = MutableStateFlow(AntigravityMicState.DISABLED)
    val state: StateFlow<AntigravityMicState> = _state.asStateFlow()

    internal fun initialize(context: Context) {
        synchronized(lock) {
            if (captureFactory == null) {
                captureFactory = AndroidPcmAudioCaptureFactory(context.applicationContext)
            }
        }
    }

    fun updateConfigAsync(newConfig: AntigravityMicConfig) {
        val snapshot = SshSessionManager.sessions.value
        SessionIoPool.scope.launch {
            updateConfig(newConfig = newConfig, connectedSessions = snapshot)
        }
    }

    internal fun updateConfig(newConfig: AntigravityMicConfig, connectedSessions: List<ShellSession> = emptyList()) {
        val toDetach: List<Pair<String, ForwardOwnership>>
        synchronized(lock) {
            config = newConfig
            if (!newConfig.enabled) {
                toDetach = hostOwners.entries.map { it.key to it.value }
                sessionHostKeys.clear()
                stopServerLocked()
            } else {
                toDetach = emptyList()
            }
        }
        toDetach.forEach { (hostKey, owner) ->
            val hostLock = hostLocks.computeIfAbsent(hostKey) { Any() }
            synchronized(hostLock) {
                synchronized(lock) {
                    if (hostOwners[hostKey] === owner) hostOwners.remove(hostKey)
                }
                removeForwardBestEffort(reversePortForwarder, owner.sshSession, owner.remotePort)
            }
        }
        if (newConfig.enabled) {
            connectedSessions.forEach { session ->
                val ssh = session.jschSession
                val hostKey = resolveSessionHostKey(session)
                if (ssh != null && hostKey != null && isConnectedRemoteSession(session)) {
                    attachToSshSession(session.id, hostKey, ssh)
                }
            }
        }
    }

    fun notifyPermissionGranted() {
        val currentServer = synchronized(lock) { server }
        currentServer?.clearPermissionRequired()
        _state.value = currentServer?.state?.value ?: AntigravityMicState.DISABLED
    }

    internal fun attachToSshSession(
        sessionId: String,
        hostKey: String,
        sshSession: Session
    ): AntigravityMicAttachResult {
        val activeConfig = config
        val started = if (activeConfig.enabled) ensureServerStarted() else null
        if (started == null) {
            return AntigravityMicAttachResult(forwarded = false, remotePort = activeConfig.remotePort)
        }
        val (localPort, generation) = started
        val remotePort = activeConfig.remotePort
        val hostLock = hostLocks.computeIfAbsent(hostKey) { Any() }
        val forwarded = synchronized(hostLock) {
            val (stillValid, alreadyActive) = synchronized(lock) {
                val valid = isGenerationValid(config, serverGeneration, generation, server)
                if (valid) sessionHostKeys[sessionId] = hostKey
                valid to (valid && hostOwners[hostKey].isReusableFor(remotePort))
            }
            when {
                !stillValid -> false
                alreadyActive -> true
                !tryAddForwarding(reversePortForwarder, hostKey, sshSession, remotePort, localPort) -> false
                else -> {
                    val committed = synchronized(lock) {
                        val valid = isGenerationValid(config, serverGeneration, generation, server)
                        if (valid) {
                            hostOwners[hostKey] = ForwardOwnership(sessionId, sshSession, remotePort)
                        } else {
                            sessionHostKeys.remove(sessionId)
                        }
                        valid
                    }
                    if (!committed) removeForwardBestEffort(reversePortForwarder, sshSession, remotePort)
                    committed
                }
            }
        }
        return AntigravityMicAttachResult(
            forwarded = forwarded,
            remotePort = remotePort,
            autoExportEnv = activeConfig.autoExportEnv
        )
    }

    internal fun detachFromSshSession(
        sessionId: String,
        sshSession: Session?,
        remainingSessions: List<ShellSession> = emptyList()
    ) {
        val hostKey = synchronized(lock) { sessionHostKeys[sessionId] }
        var releasedHostKey: String? = null
        if (hostKey != null) {
            val hostLock = hostLocks.computeIfAbsent(hostKey) { Any() }
            synchronized(hostLock) {
                val removedOwner = synchronized(lock) {
                    sessionHostKeys.remove(sessionId)
                    if (hostOwners[hostKey]?.sessionId == sessionId) {
                        releasedHostKey = hostKey
                        hostOwners.remove(hostKey)
                    } else {
                        null
                    }
                }
                removedOwner?.let { owner ->
                    removeForwardBestEffort(reversePortForwarder, sshSession ?: owner.sshSession, owner.remotePort)
                }
            }
        }
        val successor = releasedHostKey
            ?.takeIf { config.enabled }
            ?.let { findSuccessorSessionForHost(remainingSessions, sessionId, it) }
        val handedOver = if (releasedHostKey != null && successor?.jschSession != null) {
            attachToSshSession(successor.id, releasedHostKey!!, successor.jschSession!!).forwarded
        } else {
            false
        }
        if (!handedOver && remainingSessions.none(::isConnectedRemoteSession)) {
            synchronized(lock) {
                if (hostOwners.isEmpty()) stopServerLocked()
            }
        }
    }

    internal fun configureForTest(
        factory: PcmAudioCaptureFactory?,
        forwarder: SshReversePortForwarder = DefaultJschReversePortForwarder,
        newConfig: AntigravityMicConfig = AntigravityMicConfig()
    ) {
        synchronized(lock) {
            stopServerLocked()
            hostOwners.clear()
            sessionHostKeys.clear()
            hostLocks.clear()
            captureFactory = factory
            reversePortForwarder = forwarder
            config = newConfig
            onPermissionRequired = null
            _state.value = AntigravityMicState.DISABLED
        }
    }

    internal fun resetForTest() {
        configureForTest(factory = null)
    }

    private fun ensureServerStarted(): Pair<Int, Long>? = synchronized(lock) {
        val existing = server
        val factory = captureFactory
        when {
            !config.enabled -> null
            existing != null && existing.isRunning -> existing.localPort to serverGeneration
            factory != null -> {
                val target = AntigravityMicServer(
                    captureFactory = factory,
                    onPermissionRequired = {
                        _state.value = server?.state?.value ?: AntigravityMicState.PERMISSION_REQUIRED
                        onPermissionRequired?.invoke()
                    }
                )
                runCatching {
                    val port = target.start()
                    serverGeneration += 1L
                    server = target
                    serverStateJob?.cancel()
                    serverStateJob = SessionIoPool.scope.launch {
                        target.state.collect { next ->
                            val isCurrent = synchronized(lock) { server === target }
                            if (isCurrent) _state.value = next
                        }
                    }
                    _state.value = target.state.value
                    port to serverGeneration
                }.getOrElse { err ->
                    runCatching { target.stop() }
                    runCatching { Log.w(AGY_MIC_LOG_TAG, "Failed to start local Antigravity mic server", err) }
                    null
                }
            }
            else -> null
        }
    }

    private fun stopServerLocked() {
        serverGeneration += 1L
        serverStateJob?.cancel()
        serverStateJob = null
        val current = server
        server = null
        runCatching { current?.stop() }
        _state.value = AntigravityMicState.DISABLED
    }
}
