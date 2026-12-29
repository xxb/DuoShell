/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import android.content.Context
import android.util.Log
import com.jcraft.jsch.ChannelShell
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import java.io.InputStream
import java.net.Socket
import java.util.Properties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class ConnectionState {
    SANDBOX,
    CONNECTING,
    CONNECTED,
    DISCONNECTED,
    ERROR
}

enum class DisconnectReason {
    NONE,
    USER_EOF_EXIT,
    ABNORMAL_DROP,
    MANUAL_DISCONNECT
}

internal const val CTRL_D_BYTE: Byte = 0x04
internal const val CTRL_D_EXIT_WINDOW_MS = 5_000L
internal const val WAKE_PROBE_RECONNECT_WINDOW_MS = 75_000L
private const val CHANNEL_EXIT_STATUS_POLL_STEP_MS = 15L
private const val CHANNEL_EXIT_STATUS_MAX_WAIT_MS = 150L
internal const val DEFAULT_WAKE_RECONNECT_RETRY_ATTEMPTS = 1
internal const val DEFAULT_WAKE_RECONNECT_RETRY_DELAY_MS = 800L

internal data class SshDisconnectSnapshot(
    val manualDisconnect: Boolean,
    val caughtException: Throwable? = null,
    val channelIsEof: Boolean = false,
    val channelExitStatus: Int = -1,
    val sshSessionConnected: Boolean = false,
    val recentCtrlD: Boolean = false
)

internal data class SshDisconnectOutcome(
    val reason: DisconnectReason,
    val targetState: ConnectionState,
    val shouldAutoCloseTab: Boolean,
    val bannerMessage: String? = null
)

internal fun classifySshDisconnect(snapshot: SshDisconnectSnapshot): SshDisconnectOutcome {
    val err = snapshot.caughtException
    val hasCleanTransportEof = snapshot.sshSessionConnected &&
        snapshot.channelIsEof &&
        snapshot.channelExitStatus >= 0
    return when {
        snapshot.manualDisconnect -> SshDisconnectOutcome(
            reason = DisconnectReason.MANUAL_DISCONNECT,
            targetState = ConnectionState.DISCONNECTED,
            shouldAutoCloseTab = false,
            bannerMessage = "已手动断开连接"
        )
        err != null -> {
            val detail = err.message?.trim()?.takeIf { it.isNotEmpty() } ?: err.javaClass.simpleName
            SshDisconnectOutcome(
                reason = DisconnectReason.ABNORMAL_DROP,
                targetState = ConnectionState.ERROR,
                shouldAutoCloseTab = false,
                bannerMessage = "连接异常中断 ($detail)"
            )
        }
        !hasCleanTransportEof -> SshDisconnectOutcome(
            reason = DisconnectReason.ABNORMAL_DROP,
            targetState = ConnectionState.ERROR,
            shouldAutoCloseTab = false,
            bannerMessage = "连接意外断开，已保留最后画面"
        )
        snapshot.channelExitStatus == 0 || snapshot.recentCtrlD -> SshDisconnectOutcome(
            reason = DisconnectReason.USER_EOF_EXIT,
            targetState = ConnectionState.DISCONNECTED,
            shouldAutoCloseTab = true,
            bannerMessage = null
        )
        else -> SshDisconnectOutcome(
            reason = DisconnectReason.NONE,
            targetState = ConnectionState.ERROR,
            shouldAutoCloseTab = false,
            bannerMessage = "远端命令退出 (exit ${snapshot.channelExitStatus})"
        )
    }
}

internal enum class SshConnectMode {
    INITIAL,
    INLINE_SANDBOX,
    WAKE_AUTO_RECONNECT,
    MANUAL_RETRY;

    val isReconnect: Boolean
        get() = this == WAKE_AUTO_RECONNECT || this == MANUAL_RETRY

    val returnToLocalShellOnExit: Boolean
        get() = this == INLINE_SANDBOX

    val allowInteractivePrompts: Boolean
        get() = this != WAKE_AUTO_RECONNECT
}

internal data class SshConnectionRequest(
    val context: Context?,
    val sessionObj: ShellSession,
    val profile: HostProfile,
    val secret: HostSecret,
    val mode: SshConnectMode,
    val preconnectedSocketProvider: ((HostEndpoint) -> Socket?)? = null,
    val vaultIdentityPaths: List<String> = emptyList(),
    val sshVaultStore: EncryptedSshStore? = null
)

internal interface KeepAliveServiceController {
    fun start(context: Context): Boolean
    fun stop(context: Context)
}

internal object DefaultKeepAliveServiceController : KeepAliveServiceController {
    override fun start(context: Context): Boolean = SshKeepAliveService.start(context)
    override fun stop(context: Context) = SshKeepAliveService.stop(context)
}

internal fun interface SshStreamExecutor {
    fun execute(request: SshConnectionRequest): SshDisconnectOutcome
}

internal data class WakeReconnectGraceParams(
    val request: SshConnectionRequest,
    val executor: SshStreamExecutor,
    val retryAttempts: Int,
    val retryDelayMs: Long,
    val isAbortedOrRemoved: (ShellSession) -> Boolean
)

internal fun connectJschSessionWithFailover(
    request: SshConnectionRequest,
    keepAlivePlan: SshLifecycleKeepAlivePlan,
    probeConfig: Pair<Int, (HostEndpoint, SocketConnectConfig) -> EndpointProbeResult>,
    endpointConnector: (
        SshConnectionRequest,
        HostEndpoint,
        SshLifecycleKeepAlivePlan
    ) -> SingleEndpointConnectOutcome<Session> = SshStreamConnector::attemptSingleJschEndpoint
): Session {
    val sessionObj = request.sessionObj
    val candidates = resolveEndpointCandidates(request.profile)
    val (probeTimeoutMs, probeRunner) = probeConfig
    val isAborted = { sessionObj.manualDisconnectRequested || sessionObj.connectingAbortedByUser }
    val handoff = ProbeSocketHandoff(clearActiveProbe = sessionObj::clearActiveProbe)
    val socketConfig = SocketConnectConfig(
        timeoutMs = probeTimeoutMs,
        isAborted = isAborted,
        registerActiveProbe = sessionObj::registerActiveProbe,
        clearActiveProbe = sessionObj::clearActiveProbe,
        onSocketConnected = { endpoint, socket ->
            sessionObj.registerActiveProbe(socket, null)
            if (isAborted()) {
                sessionObj.clearActiveProbe()
                false
            } else {
                handoff.retain(endpoint, socket)
            }
        }
    )
    val requestWithSocket = request.copy(
        preconnectedSocketProvider = { ep -> handoff.consumeFor(ep.host, ep.port) }
    )

    val result = try {
        connectEndpointWithFailover(
            candidates = candidates,
            hooks = FailoverHooks(
                probe = { endpoint -> probeRunner(endpoint, socketConfig) },
                connectSingle = { endpoint ->
                    val outcome = endpointConnector(requestWithSocket, endpoint, keepAlivePlan)
                    handoff.closePending()
                    outcome
                },
                isAborted = isAborted,
                onTryingEndpoint = { index, endpoint, previousError ->
                    SshStreamConnector.reportFailoverAttemptProgress(request, index, endpoint, previousError)
                }
            )
        )
    } finally {
        handoff.closePending()
    }

    return SshStreamConnector.unwrapSessionFailoverResult(request, result)
}

/**
 * Coordinates disconnect classification helpers, wake-reconnect grace retries, keep-alive
 * application, and transport teardown for [SshSessionManager].
 */
internal object SshReconnectSupport {
    fun applyKeepAliveConfigToJschSession(sshSession: Session, plan: SshLifecycleKeepAlivePlan) {
        sshSession.setServerAliveCountMax(plan.serverAliveCountMax)
        sshSession.setServerAliveInterval(plan.serverAliveIntervalMs)
    }

    fun disconnectSessionTransportAsync(session: ShellSession) {
        session.markManualDisconnect()
        session.cancelPendingOperations()
        session.cancelActiveProbe()
        session.clearRemoteUserVars()
        session.readerJob?.cancel()
        val pty = session.activePtyChannel
        val conn = session.activeTransportSession
        SessionIoPool.scope.launch {
            runCatching { pty?.disconnect() }
            runCatching { conn?.disconnect() }
        }
    }

    fun disconnectAllRemoteSessions(snapshot: List<ShellSession>) {
        for (s in snapshot) {
            if (s.remoteOut != null || s.state.value == ConnectionState.CONNECTING || !s.isSandbox) {
                disconnectSessionTransportAsync(s)
                if (s.isSandbox) {
                    s.restoreLocalSandboxIdentity()
                    s.updateState(ConnectionState.SANDBOX)
                } else {
                    s.clearOscTitle()
                    s.setDisconnectBannerState(
                        reason = DisconnectReason.MANUAL_DISCONNECT,
                        message = "已手动断开连接",
                        dismissed = false
                    )
                    s.updateState(ConnectionState.DISCONNECTED)
                }
            }
        }
    }

    fun handleUnexpectedSessionCoroutineError(
        context: Context,
        sessionObj: ShellSession,
        profile: HostProfile,
        mode: SshConnectMode,
        error: Throwable
    ) {
        runCatching { Log.e("SshSessionManager", "Unhandled SSH coroutine error ($mode)", error) }
        SshSessionManager.applyDisconnectOutcome(
            context = context,
            sessionObj = sessionObj,
            profile = profile,
            mode = mode,
            outcome = classifySshDisconnect(SshDisconnectSnapshot(manualDisconnect = false, caughtException = error))
        )
    }

    fun canAttemptReconnect(sessionObj: ShellSession, isAutoWake: Boolean): Boolean {
        val state = sessionObj.state.value
        val validManualState = state == ConnectionState.ERROR || state == ConnectionState.DISCONNECTED
        val modeAllows = if (isAutoWake) sessionObj.canAutoReconnectOnWake else validManualState
        return !sessionObj.isSandbox && modeAllows && sessionObj.readerJob?.isActive != true
    }

    fun resolveCancelledDisconnectOutcome(sessionObj: ShellSession, manualOnly: Boolean = false): SshDisconnectOutcome =
        if (manualOnly || sessionObj.manualDisconnectRequested || sessionObj.connectingAbortedByUser) {
            SshDisconnectOutcome(
                reason = DisconnectReason.MANUAL_DISCONNECT,
                targetState = ConnectionState.DISCONNECTED,
                shouldAutoCloseTab = false,
                bannerMessage = "已手动断开连接"
            )
        } else {
            SshDisconnectOutcome(
                reason = DisconnectReason.ABNORMAL_DROP,
                targetState = ConnectionState.ERROR,
                shouldAutoCloseTab = false,
                bannerMessage = "连接重连已中止"
            )
        }

    fun isRetryableWakeOutcome(outcome: SshDisconnectOutcome): Boolean {
        if (outcome.reason != DisconnectReason.ABNORMAL_DROP) return false
        val msg = outcome.bannerMessage.orEmpty()
        return !isAuthFailureMessage(msg) && !isHostKeyFailureMessage(msg)
    }

    fun applyInlineShellExitOutput(sessionObj: ShellSession, profile: HostProfile, outcome: SshDisconnectOutcome) {
        sessionObj.emulator.resetSessionModes()
        sessionObj.clearOscTitle()
        val targetHost = sessionObj.activeEndpointHost ?: profile.host
        if (outcome.reason == DisconnectReason.USER_EOF_EXIT) {
            sessionObj.emulator.processText(
                "\r\n\u001B[33mConnection to $targetHost closed.\u001B[0m\r\n"
            )
        } else if (outcome.reason == DisconnectReason.ABNORMAL_DROP) {
            val msg = outcome.bannerMessage ?: "Connection lost"
            sessionObj.emulator.processText(
                "\r\n\u001B[31mssh: $msg\u001B[0m\r\n"
            )
        }
    }

    suspend fun executeReconnectWithWakeGrace(params: WakeReconnectGraceParams): SshDisconnectOutcome {
        val sessionObj = params.request.sessionObj
        var outcome = params.executor.execute(params.request)
        var retriesRemaining = if (params.request.mode == SshConnectMode.WAKE_AUTO_RECONNECT) {
            params.retryAttempts.coerceAtLeast(0)
        } else {
            0
        }
        var abortedDuringGrace = false
        while (retriesRemaining > 0 && !abortedDuringGrace && shouldRetryWake(sessionObj, outcome, params)) {
            retriesRemaining--
            sessionObj.updateState(ConnectionState.CONNECTING)
            sessionObj.setDisconnectBannerState(
                reason = DisconnectReason.ABNORMAL_DROP,
                message = "等待网络就绪，正在重试 ${params.request.profile.displayTitle}...",
                dismissed = false
            )
            if (params.retryDelayMs > 0L) delay(params.retryDelayMs)
            if (params.isAbortedOrRemoved(sessionObj)) {
                abortedDuringGrace = true
            } else {
                outcome = params.executor.execute(params.request)
            }
        }
        return if (abortedDuringGrace || sessionObj.manualDisconnectRequested || sessionObj.connectingAbortedByUser) {
            resolveCancelledDisconnectOutcome(sessionObj, manualOnly = true)
        } else {
            outcome
        }
    }

    private fun shouldRetryWake(
        sessionObj: ShellSession,
        outcome: SshDisconnectOutcome,
        params: WakeReconnectGraceParams
    ): Boolean = !params.isAbortedOrRemoved(sessionObj) &&
        sessionObj.state.value != ConnectionState.CONNECTED &&
        isRetryableWakeOutcome(outcome)
}

/**
 * Connects JSch SSH sessions with multi-endpoint failover, configures shell PTY channels, and
 * streams remote stdout/stderr into [ShellSession.emulator].
 */
internal object SshStreamConnector {
    fun executeJschStream(
        request: SshConnectionRequest,
        keepAlivePlanProvider: () -> SshLifecycleKeepAlivePlan,
        realtimeClockMs: () -> Long,
        probeConfigProvider: () -> Pair<Int, (HostEndpoint, SocketConnectConfig) -> EndpointProbeResult>,
        endpointConnectorProvider: () -> (
            SshConnectionRequest,
            HostEndpoint,
            SshLifecycleKeepAlivePlan
        ) -> SingleEndpointConnectOutcome<Session>
    ): SshDisconnectOutcome {
        val sessionObj = request.sessionObj
        var caughtException: Throwable? = null
        var sshSession: Session? = null
        var channel: ChannelShell? = null
        var earlyManualOutcome: SshDisconnectOutcome? = null

        try {
            val streamOutcome = runCatching {
                val connected = connectJschSessionWithFailover(
                    request = request,
                    keepAlivePlan = keepAlivePlanProvider(),
                    probeConfig = probeConfigProvider(),
                    endpointConnector = endpointConnectorProvider()
                )
                sshSession = connected
                if (sessionObj.manualDisconnectRequested || sessionObj.connectingAbortedByUser) {
                    runCatching { connected.disconnect() }
                    earlyManualOutcome = classifySshDisconnect(SshDisconnectSnapshot(manualDisconnect = true))
                } else {
                    channel = openAndStreamShellChannel(connected, request)
                }
            }
            streamOutcome.exceptionOrNull()?.let { err ->
                if (err is Error) throw err
                val isManualCancel = err is CancellationException &&
                    (sessionObj.manualDisconnectRequested || sessionObj.connectingAbortedByUser)
                if (!isManualCancel) {
                    caughtException = err
                }
            }
        } finally {
            sessionObj.remoteOut = null
            sessionObj.clearPendingConnectingInput()
        }

        val outcome = earlyManualOutcome ?: classifySshDisconnect(
            SshDisconnectSnapshot(
                manualDisconnect = sessionObj.manualDisconnectRequested || sessionObj.connectingAbortedByUser,
                caughtException = caughtException,
                channelIsEof = channel?.isEOF == true,
                channelExitStatus = channel?.exitStatus ?: -1,
                sshSessionConnected = sshSession?.isConnected == true,
                recentCtrlD = sessionObj.hasRecentCtrlD(realtimeClockMs())
            )
        )

        AntigravityMicBridge.detachFromSshSession(
            sessionId = sessionObj.id,
            sshSession = sshSession,
            remainingSessions = SshSessionManager.sessions.value
        )
        runCatching { channel?.disconnect() }
        runCatching { sshSession?.disconnect() }
        sessionObj.shellChannel = null
        sessionObj.jschSession = null
        sessionObj.clearAppliedPtySize()
        return outcome
    }

    fun attemptSingleJschEndpoint(
        request: SshConnectionRequest,
        endpoint: HostEndpoint,
        keepAlivePlan: SshLifecycleKeepAlivePlan
    ): SingleEndpointConnectOutcome<Session> {
        val sessionObj = request.sessionObj
        val profile = request.profile
        val secret = request.secret
        val userInfo = TerminalJschUserInfo(
            sessionObj = sessionObj,
            userAtHost = "${profile.username}@${endpoint.host}",
            initialPassword = if (profile.authMethod == AuthMethod.PASSWORD) secret.password else "",
            initialPassphrase = if (profile.authMethod == AuthMethod.PRIVATE_KEY) secret.passphrase else "",
            allowInteractivePrompts = request.mode.allowInteractivePrompts
        )
        return runCatching {
            val sshSession = buildAndConnectJschSession(request, endpoint, keepAlivePlan, userInfo)
            if (sessionObj.manualDisconnectRequested || sessionObj.connectingAbortedByUser) {
                runCatching { sshSession.disconnect() }
                sessionObj.jschSession = null
                SingleEndpointConnectOutcome.Aborted
            } else {
                SingleEndpointConnectOutcome.Connected(sshSession, endpoint)
            }
        }.getOrElse { err ->
            runCatching { sessionObj.jschSession?.disconnect() }
            sessionObj.jschSession = null
            if (err is Error) throw err
            val aborted = sessionObj.manualDisconnectRequested || sessionObj.connectingAbortedByUser
            when (
                val kind = classifySshConnectFailure(
                    err,
                    isAborted = aborted,
                    authAttempted = userInfo.authAttempted
                )
            ) {
                SshFailureKind.USER_ABORTED -> SingleEndpointConnectOutcome.Aborted
                SshFailureKind.NETWORK_UNREACHABLE ->
                    SingleEndpointConnectOutcome.NetworkUnreachable(summarizeEndpointError(err), err)
                SshFailureKind.AUTH_FAILURE,
                SshFailureKind.HOST_KEY_FAILURE,
                SshFailureKind.OTHER_FAILURE ->
                    SingleEndpointConnectOutcome.NonRetryableFailure(err, kind)
            }
        }
    }

    fun reportFailoverAttemptProgress(
        request: SshConnectionRequest,
        index: Int,
        endpoint: HostEndpoint,
        previousError: EndpointAttemptError?
    ) {
        val sessionObj = request.sessionObj
        if (request.mode.isReconnect) {
            val roleLabel = if (endpoint.isPrimary) "主地址" else "备用"
            val verb = if (previousError != null) "正在切换重连" else "正在重连"
            sessionObj.setDisconnectBannerState(
                reason = if (request.mode == SshConnectMode.WAKE_AUTO_RECONNECT) {
                    DisconnectReason.ABNORMAL_DROP
                } else {
                    sessionObj.disconnectReason
                },
                message = "$verb ${request.profile.displayTitle} ($roleLabel ${endpoint.label})...",
                dismissed = false
            )
            return
        }
        if (index > 0 && previousError != null) {
            val prevRole = if (previousError.endpoint.isPrimary) "Primary" else "Fallback"
            sessionObj.emulator.processText(
                "\u001B[33m[DuoShell] $prevRole ${previousError.endpoint.label} unreachable " +
                    "(${previousError.reason}), trying fallback ${endpoint.label} ...\u001B[0m\r\n"
            )
        }
    }

    fun unwrapSessionFailoverResult(request: SshConnectionRequest, result: FailoverConnectResult<Session>): Session =
        when (result) {
            is FailoverConnectResult.Connected -> {
                request.sessionObj.updateActiveEndpoint(result.endpoint)
                if (!request.mode.isReconnect && !result.endpoint.isPrimary) {
                    request.sessionObj.emulator.processText(
                        "\u001B[32m[DuoShell] Connected via fallback ${result.endpoint.label}\u001B[0m\r\n"
                    )
                }
                result.value
            }
            is FailoverConnectResult.Aborted -> throw CancellationException("Connection aborted by user")
            is FailoverConnectResult.NonRetryableFailure -> throw result.error
            is FailoverConnectResult.AllUnreachable -> throwAllUnreachable(request, result.attempts)
        }

    private fun throwAllUnreachable(request: SshConnectionRequest, attempts: List<EndpointAttemptError>): Nothing {
        val failure = SshAllEndpointsUnreachableException(attempts)
        if (!request.mode.isReconnect) {
            request.sessionObj.emulator.processText(
                "\r\n\u001B[31m[DuoShell] ${failure.message}\u001B[0m\r\n"
            )
        }
        throw failure
    }

    private fun openAndStreamShellChannel(sshSession: Session, request: SshConnectionRequest): ChannelShell {
        val sessionObj = request.sessionObj
        val hostKey = buildAntigravityHostKey(
            host = sshSession.host?.takeIf { it.isNotBlank() } ?: sessionObj.activeEndpointHost ?: request.profile.host,
            port = sshSession.port.takeIf { it > 0 } ?: request.profile.port
        )
        val micAttach = AntigravityMicBridge.attachToSshSession(
            sessionId = sessionObj.id,
            hostKey = hostKey,
            sshSession = sshSession
        )
        val shell = sshSession.openChannel("shell") as ChannelShell
        val initPty = sessionObj.snapshotAndRecordInitialPtySize()
        shell.setPtyType("xterm-256color", initPty[0], initPty[1], initPty[2], initPty[3])
        shell.setEnv("COLORTERM", "truecolor")
        TerminalEnvProfileStore.current().toEnvVars().forEach { (key, value) ->
            shell.setEnv(key, value)
        }
        if (micAttach.forwarded) {
            shell.setEnv(ANTIGRAVITY_MIC_ENV_VAR, micAttach.envValue)
        }

        val inputStream = shell.inputStream
        val outputStream = shell.outputStream
        shell.connect(10_000)

        if (request.mode.isReconnect) {
            sessionObj.emulator.resetSessionModes()
        }
        sessionObj.activateConnectedChannel(
            sshSession = sshSession,
            channel = shell,
            outputStream = outputStream,
            startupCommand = request.profile.startupCommand,
            micEnvExportCommand = buildAntigravityMicExportLine(
                attachResult = micAttach,
                existingStartupCommand = request.profile.startupCommand
            )
        )
        SshSessionManager.syncChannelKeepAliveOnActivation(sshSession)

        streamChannelInput(inputStream, shell, sessionObj)
        awaitChannelExitStatusIfConnected(sshSession, shell)
        return shell
    }

    private fun buildAndConnectJschSession(
        request: SshConnectionRequest,
        endpoint: HostEndpoint,
        keepAlivePlan: SshLifecycleKeepAlivePlan,
        userInfo: TerminalJschUserInfo
    ): Session {
        val context = request.context
        val sessionObj = request.sessionObj
        val profile = request.profile
        val secret = request.secret
        val store = request.sshVaultStore ?: SshSessionManager.resolveVaultStore(context)

        val jsch = JSch()
        configureJschKnownHostsInMemory(jsch, context, store)
        loadJschIdentitiesInMemory(jsch, store, request.vaultIdentityPaths, profile, secret)

        val sshSession = jsch.getSession(profile.username, endpoint.host, endpoint.port)
        sessionObj.jschSession = sshSession
        // Route all password/passphrase access through `TerminalJschUserInfo` (never `sshSession.setPassword`)
        // so Ctrl+C during an earlier prompt (`keyboard-interactive` / host-key check) immediately blocks
        // JSch from falling back to password auth or auto-submitting a saved password.
        sshSession.userInfo = userInfo
        attachJschAuthTrackingHooks(jsch, sshSession) {
            userInfo.markAuthAttempted()
        }
        sshSession.setSocketFactory(
            CancellableJschSocketFactory(
                config = SocketConnectConfig(
                    timeoutMs = DEFAULT_JSCH_CONNECT_TIMEOUT_MS,
                    isAborted = { sessionObj.manualDisconnectRequested || sessionObj.connectingAbortedByUser },
                    registerActiveProbe = sessionObj::registerActiveProbe,
                    clearActiveProbe = sessionObj::clearActiveProbe
                ),
                preconnectedSocketProvider = { host, port ->
                    request.preconnectedSocketProvider?.invoke(HostEndpoint(host, port))
                }
            )
        )

        val strictPolicy = if (store != null || context != null) "accept-new" else "ask"
        val config = Properties().apply {
            put("StrictHostKeyChecking", strictPolicy)
            put("PreferredAuthentications", "publickey,keyboard-interactive,password")
        }
        sshSession.setConfig(config)
        SshReconnectSupport.applyKeepAliveConfigToJschSession(sshSession, keepAlivePlan)
        sshSession.connect(DEFAULT_JSCH_CONNECT_TIMEOUT_MS)
        return sshSession
    }

    private fun streamChannelInput(inputStream: InputStream, channel: ChannelShell, sessionObj: ShellSession) {
        val buf = ByteArray(8192)
        while (channel.isConnected) {
            val n = inputStream.read(buf)
            if (n < 0) break
            if (n > 0) {
                sessionObj.clearWakeProbe()
                sessionObj.emulator.processBytes(buf, 0, n)
            }
        }
    }

    private fun awaitChannelExitStatusIfConnected(sshSession: Session, channel: ChannelShell) {
        var waitedMs = 0L
        while (isWaitingForChannelExitStatus(sshSession, channel, waitedMs)) {
            runCatching { Thread.sleep(CHANNEL_EXIT_STATUS_POLL_STEP_MS) }
            waitedMs += CHANNEL_EXIT_STATUS_POLL_STEP_MS
        }
    }

    private fun isWaitingForChannelExitStatus(sshSession: Session, channel: ChannelShell, waitedMs: Long): Boolean =
        sshSession.isConnected &&
            !channel.isClosed &&
            channel.exitStatus < 0 &&
            waitedMs < CHANNEL_EXIT_STATUS_MAX_WAIT_MS
}
