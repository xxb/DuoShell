/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import com.jcraft.jsch.Identity
import com.jcraft.jsch.IdentityRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.JSchHostKeyException
import com.jcraft.jsch.Logger
import com.jcraft.jsch.Session
import com.jcraft.jsch.SocketFactory
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.BindException
import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NoRouteToHostException
import java.net.PortUnreachableException
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import java.util.Vector
import java.util.concurrent.Callable
import java.util.concurrent.CancellationException as JavaCancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.Future
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException

internal const val DEFAULT_SSH_PORT = 22
internal const val MIN_SSH_PORT = 1
internal const val MAX_SSH_PORT = 65_535
internal const val DEFAULT_TCP_PROBE_TIMEOUT_MS = 2_800
internal const val DEFAULT_JSCH_CONNECT_TIMEOUT_MS = 30_000
private const val DNS_POLL_SLICE_MS = 40L
private const val MAX_CAUSE_CHAIN_DEPTH = 16
private const val MAX_DNS_PROBE_THREADS = 6
private const val DNS_THREAD_KEEPALIVE_SEC = 30L

private val probeDnsExecutor = ThreadPoolExecutor(
    0,
    MAX_DNS_PROBE_THREADS,
    DNS_THREAD_KEEPALIVE_SEC,
    TimeUnit.SECONDS,
    SynchronousQueue()
) { runnable ->
    Thread(runnable, "duoshell-dns-probe").apply { isDaemon = true }
}

/**
 * Concrete `(host, port)` target resolved from a [HostProfile] primary or fallback entry.
 */
data class HostEndpoint(
    val host: String,
    val port: Int,
    val isPrimary: Boolean = false
) {
    val label: String
        get() = if (host.contains(':')) "[$host]:$port" else "$host:$port"
}

enum class EndpointErrorKind {
    EMPTY,
    WHITESPACE,
    CONTAINS_USER,
    INVALID_HOST_CHARS,
    IPV6_BRACKET_FORMAT,
    IPV6_INVALID_INNER,
    IPV6_PORT_FORMAT,
    INVALID_PORT_RANGE,
    IPV6_BRACKET_POSITION,
    EMPTY_HOST,
    MISSING_PORT_AFTER_COLON,
    GENERIC
}

sealed interface EndpointParseResult {
    data class Valid(
        val host: String,
        val explicitPort: Int?
    ) : EndpointParseResult {
        fun resolve(defaultPort: Int): HostEndpoint = HostEndpoint(
            host = host,
            port = explicitPort ?: defaultPort,
            isPrimary = false
        )

        fun normalizedSpec(): String = when {
            explicitPort != null && host.contains(':') -> "[$host]:$explicitPort"
            explicitPort != null -> "$host:$explicitPort"
            else -> host
        }
    }

    data class Invalid(
        val errorMessage: String,
        val errorKind: EndpointErrorKind = EndpointErrorKind.GENERIC
    ) : EndpointParseResult
}

sealed interface EndpointProbeResult {
    data object Reachable : EndpointProbeResult
    data class Unreachable(val reason: String, val cause: Throwable? = null) : EndpointProbeResult
    data object Aborted : EndpointProbeResult
}

data class EndpointAttemptError(
    val endpoint: HostEndpoint,
    val reason: String
)

sealed interface EndpointSelectionResult {
    data class Selected(
        val endpoint: HostEndpoint,
        val attempts: List<EndpointAttemptError> = emptyList()
    ) : EndpointSelectionResult

    data class AllUnreachable(val attempts: List<EndpointAttemptError>) : EndpointSelectionResult

    data class Aborted(val attempts: List<EndpointAttemptError> = emptyList()) : EndpointSelectionResult
}

internal enum class SshFailureKind {
    USER_ABORTED,
    AUTH_FAILURE,
    HOST_KEY_FAILURE,
    NETWORK_UNREACHABLE,
    OTHER_FAILURE
}

internal sealed interface SingleEndpointConnectOutcome<out T> {
    data class Connected<T>(val value: T, val endpoint: HostEndpoint) : SingleEndpointConnectOutcome<T>
    data class NetworkUnreachable(val reason: String, val error: Throwable) : SingleEndpointConnectOutcome<Nothing>
    data class NonRetryableFailure(
        val error: Throwable,
        val kind: SshFailureKind
    ) : SingleEndpointConnectOutcome<Nothing>
    data object Aborted : SingleEndpointConnectOutcome<Nothing>
}

internal sealed interface FailoverConnectResult<out T> {
    data class Connected<T>(
        val value: T,
        val endpoint: HostEndpoint,
        val skippedAttempts: List<EndpointAttemptError> = emptyList()
    ) : FailoverConnectResult<T>

    data class NonRetryableFailure(
        val error: Throwable,
        val kind: SshFailureKind,
        val endpoint: HostEndpoint
    ) : FailoverConnectResult<Nothing>

    data class AllUnreachable(val attempts: List<EndpointAttemptError>) : FailoverConnectResult<Nothing>
    data class Aborted(val attempts: List<EndpointAttemptError> = emptyList()) : FailoverConnectResult<Nothing>
}

internal class SshAllEndpointsUnreachableException(
    val attempts: List<EndpointAttemptError>
) : IOException(formatAllEndpointsUnreachableMessage(attempts))

internal data class SocketConnectConfig(
    val timeoutMs: Int = DEFAULT_TCP_PROBE_TIMEOUT_MS,
    val isAborted: () -> Boolean = { false },
    val registerActiveProbe: (Socket?, (() -> Unit)?) -> Unit = { _, _ -> },
    val clearActiveProbe: () -> Unit = {},
    val dnsResolver: (String) -> Array<InetAddress> = { host -> InetAddress.getAllByName(host) },
    val onSocketConnected: ((HostEndpoint, Socket) -> Boolean)? = null
)

internal class ProbeSocketHandoff(
    private val clearActiveProbe: () -> Unit = {}
) {
    private val slot = AtomicReference<Pair<HostEndpoint, Socket>?>(null)

    fun retain(endpoint: HostEndpoint, socket: Socket): Boolean {
        val prev = slot.getAndSet(endpoint to socket)
        if (prev != null && prev.second !== socket) {
            runCatching { prev.second.close() }
        }
        return true
    }

    fun consumeFor(host: String, port: Int): Socket? {
        val pair = slot.getAndSet(null) ?: return null
        val (endpoint, socket) = pair
        clearActiveProbe()
        val reusable = endpoint.host == host && endpoint.port == port && socket.isConnected && !socket.isClosed
        return if (reusable) {
            socket
        } else {
            runCatching { socket.close() }
            null
        }
    }

    fun closePending() {
        slot.getAndSet(null)?.let { (_, socket) ->
            clearActiveProbe()
            runCatching { socket.close() }
        }
    }
}

internal class FailoverHooks<T>(
    val probe: (HostEndpoint) -> EndpointProbeResult,
    val connectSingle: (HostEndpoint) -> SingleEndpointConnectOutcome<T>,
    val isAborted: () -> Boolean = { false },
    val onTryingEndpoint: (
        index: Int,
        endpoint: HostEndpoint,
        previousError: EndpointAttemptError?
    ) -> Unit = { _, _, _ -> }
)

internal class CancellableJschSocketFactory(
    private val config: SocketConnectConfig,
    private val preconnectedSocketProvider: ((String, Int) -> Socket?)? = null
) : SocketFactory {
    override fun createSocket(host: String, port: Int): Socket {
        val reused = preconnectedSocketProvider?.invoke(host, port)
        if (config.isAborted()) {
            runCatching { reused?.close() }
            throw SocketException("Connection aborted by user")
        }
        return reused ?: openCancellableTcpSocket(host, port, config)
    }

    override fun getInputStream(socket: Socket): InputStream = socket.getInputStream()

    override fun getOutputStream(socket: Socket): OutputStream = socket.getOutputStream()
}

internal fun validatePrimaryPort(portText: String): Int? {
    val trimmed = portText.trim()
    if (trimmed.isEmpty()) return DEFAULT_SSH_PORT
    return parseStrictPort(trimmed)
}

internal fun parseStrictPort(portText: String): Int? {
    if (portText.isEmpty() || !portText.all { it in '0'..'9' }) return null
    return portText.toIntOrNull()?.takeIf { it in MIN_SSH_PORT..MAX_SSH_PORT }
}

internal fun parseEndpointSpec(rawSpec: String): EndpointParseResult {
    val trimmed = rawSpec.trim()
    val precheckError = validateEndpointPrecheck(trimmed)
    if (precheckError != null) {
        return precheckError
    }
    return if (trimmed.startsWith("[")) {
        parseBracketedIpv6Spec(trimmed)
    } else {
        parseUnbracketedSpec(trimmed)
    }
}

private fun validateEndpointPrecheck(trimmed: String): EndpointParseResult.Invalid? = when {
    trimmed.isEmpty() -> EndpointParseResult.Invalid("备用地址不能为空", EndpointErrorKind.EMPTY)
    trimmed.any { it.isWhitespace() } ->
        EndpointParseResult.Invalid("地址不能包含空白字符", EndpointErrorKind.WHITESPACE)
    trimmed.contains('@') ->
        EndpointParseResult.Invalid("请仅填写主机名或 IP，无需包含 user@", EndpointErrorKind.CONTAINS_USER)
    trimmed.contains('/') || trimmed.contains('\\') ->
        EndpointParseResult.Invalid("主机名或 IP 格式无效", EndpointErrorKind.INVALID_HOST_CHARS)
    else -> null
}

private fun parseBracketedIpv6Spec(spec: String): EndpointParseResult {
    val closeIdx = spec.indexOf(']')
    if (closeIdx <= 1) {
        return EndpointParseResult.Invalid("IPv6 方括号格式无效", EndpointErrorKind.IPV6_BRACKET_FORMAT)
    }
    val ipv6 = spec.substring(1, closeIdx)
    if (!ipv6.contains(':') || ipv6.contains('[')) {
        return EndpointParseResult.Invalid(
            "方括号内必须是有效的 IPv6 地址",
            EndpointErrorKind.IPV6_INVALID_INNER
        )
    }
    val rest = spec.substring(closeIdx + 1)
    if (rest.isEmpty()) {
        return EndpointParseResult.Valid(host = ipv6, explicitPort = null)
    }
    if (!rest.startsWith(":")) {
        return EndpointParseResult.Invalid(
            "IPv6 后仅支持 :port 端口格式",
            EndpointErrorKind.IPV6_PORT_FORMAT
        )
    }
    val port = parseStrictPort(rest.substring(1))
        ?: return EndpointParseResult.Invalid(
            "端口必须在 $MIN_SSH_PORT-$MAX_SSH_PORT 之间",
            EndpointErrorKind.INVALID_PORT_RANGE
        )
    return EndpointParseResult.Valid(host = ipv6, explicitPort = port)
}

private fun parseUnbracketedSpec(spec: String): EndpointParseResult {
    if (spec.contains('[') || spec.contains(']')) {
        return EndpointParseResult.Invalid("IPv6 括号位置无效", EndpointErrorKind.IPV6_BRACKET_POSITION)
    }
    val firstColon = spec.indexOf(':')
    val lastColon = spec.lastIndexOf(':')
    if (firstColon < 0) {
        return EndpointParseResult.Valid(host = spec, explicitPort = null)
    }
    if (firstColon != lastColon) {
        return EndpointParseResult.Valid(host = spec, explicitPort = null)
    }
    if (firstColon == 0) {
        return EndpointParseResult.Invalid("主机名或 IP 不能为空", EndpointErrorKind.EMPTY_HOST)
    }
    val hostPart = spec.substring(0, firstColon)
    val portPart = spec.substring(firstColon + 1)
    if (portPart.isEmpty()) {
        return EndpointParseResult.Invalid("冒号后缺少端口号", EndpointErrorKind.MISSING_PORT_AFTER_COLON)
    }
    val port = parseStrictPort(portPart)
        ?: return EndpointParseResult.Invalid(
            "端口必须在 $MIN_SSH_PORT-$MAX_SSH_PORT 之间",
            EndpointErrorKind.INVALID_PORT_RANGE
        )
    return EndpointParseResult.Valid(host = hostPart, explicitPort = port)
}

internal fun normalizePrimaryHost(rawHost: String): String {
    val trimmed = rawHost.trim()
    if (trimmed.startsWith("[") && trimmed.endsWith("]") && trimmed.length > 2) {
        val inner = trimmed.substring(1, trimmed.length - 1)
        if (inner.contains(':')) return inner
    }
    return trimmed
}

/**
 * Resolves ordered, deduplicated connection candidates starting strictly with `(profile.host, profile.port)`,
 * followed by valid normalized entries from [HostProfile.fallbackHosts] inheriting [profile.port] when omitted.
 */
fun resolveEndpointCandidates(profile: HostProfile): List<HostEndpoint> {
    val primaryHost = normalizePrimaryHost(profile.host)
    if (primaryHost.isEmpty()) return emptyList()
    val primaryPort = profile.port.takeIf { it in MIN_SSH_PORT..MAX_SSH_PORT } ?: DEFAULT_SSH_PORT

    val candidates = mutableListOf<HostEndpoint>()
    val seen = HashSet<Pair<String, Int>>()
    val primaryEndpoint = HostEndpoint(host = primaryHost, port = primaryPort, isPrimary = true)
    candidates.add(primaryEndpoint)
    seen.add(primaryHost.lowercase(Locale.ROOT) to primaryPort)

    for (rawEntry in profile.fallbackHosts) {
        val parsed = parseEndpointSpec(rawEntry) as? EndpointParseResult.Valid ?: continue
        val resolved = parsed.resolve(primaryPort)
        val key = resolved.host.lowercase(Locale.ROOT) to resolved.port
        if (seen.add(key)) {
            candidates.add(resolved)
        }
    }
    return candidates
}

/**
 * Pure sequential `primary -> fallback` endpoint selector without concurrent Happy-Eyeballs racing.
 */
fun selectEndpoint(
    candidates: List<HostEndpoint>,
    probe: (HostEndpoint) -> EndpointProbeResult,
    isAborted: () -> Boolean = { false },
    onTryingEndpoint: (
        index: Int,
        endpoint: HostEndpoint,
        previousError: EndpointAttemptError?
    ) -> Unit = { _, _, _ -> }
): EndpointSelectionResult {
    if (candidates.isEmpty()) {
        return EndpointSelectionResult.AllUnreachable(emptyList())
    }
    return when (
        val outcome = connectMultipleCandidatesSequentially(
            candidates = candidates,
            hooks = FailoverHooks(
                probe = probe,
                connectSingle = { endpoint -> SingleEndpointConnectOutcome.Connected(endpoint, endpoint) },
                isAborted = isAborted,
                onTryingEndpoint = onTryingEndpoint
            )
        )
    ) {
        is FailoverConnectResult.Connected -> EndpointSelectionResult.Selected(
            endpoint = outcome.endpoint,
            attempts = outcome.skippedAttempts
        )
        is FailoverConnectResult.Aborted -> EndpointSelectionResult.Aborted(outcome.attempts)
        is FailoverConnectResult.AllUnreachable -> EndpointSelectionResult.AllUnreachable(outcome.attempts)
        is FailoverConnectResult.NonRetryableFailure -> EndpointSelectionResult.AllUnreachable(emptyList())
    }
}

internal fun <T> connectEndpointWithFailover(
    candidates: List<HostEndpoint>,
    hooks: FailoverHooks<T>
): FailoverConnectResult<T> {
    if (candidates.isEmpty()) {
        return FailoverConnectResult.AllUnreachable(emptyList())
    }
    if (candidates.size == 1) {
        return connectSingleCandidateDirectly(candidates[0], hooks)
    }
    return connectMultipleCandidatesSequentially(candidates, hooks)
}

private fun <T> connectSingleCandidateDirectly(
    onlyEndpoint: HostEndpoint,
    hooks: FailoverHooks<T>
): FailoverConnectResult<T> {
    if (hooks.isAborted()) return FailoverConnectResult.Aborted()
    hooks.onTryingEndpoint(0, onlyEndpoint, null)
    return when (val outcome = hooks.connectSingle(onlyEndpoint)) {
        is SingleEndpointConnectOutcome.Connected -> FailoverConnectResult.Connected(
            value = outcome.value,
            endpoint = outcome.endpoint
        )
        is SingleEndpointConnectOutcome.Aborted -> FailoverConnectResult.Aborted()
        is SingleEndpointConnectOutcome.NonRetryableFailure -> FailoverConnectResult.NonRetryableFailure(
            error = outcome.error,
            kind = outcome.kind,
            endpoint = onlyEndpoint
        )
        is SingleEndpointConnectOutcome.NetworkUnreachable -> FailoverConnectResult.AllUnreachable(
            attempts = listOf(EndpointAttemptError(onlyEndpoint, outcome.reason))
        )
    }
}

private fun <T> connectMultipleCandidatesSequentially(
    candidates: List<HostEndpoint>,
    hooks: FailoverHooks<T>
): FailoverConnectResult<T> {
    val failures = mutableListOf<EndpointAttemptError>()
    for ((index, candidate) in candidates.withIndex()) {
        if (hooks.isAborted()) return FailoverConnectResult.Aborted(failures.toList())
        hooks.onTryingEndpoint(index, candidate, failures.lastOrNull())

        when (val probeResult = hooks.probe(candidate)) {
            is EndpointProbeResult.Aborted -> return FailoverConnectResult.Aborted(failures.toList())
            is EndpointProbeResult.Unreachable -> {
                failures.add(EndpointAttemptError(candidate, probeResult.reason))
                if (hooks.isAborted()) return FailoverConnectResult.Aborted(failures.toList())
                continue
            }
            is EndpointProbeResult.Reachable -> Unit
        }

        if (hooks.isAborted()) return FailoverConnectResult.Aborted(failures.toList())
        when (val connectOutcome = hooks.connectSingle(candidate)) {
            is SingleEndpointConnectOutcome.Connected -> return FailoverConnectResult.Connected(
                value = connectOutcome.value,
                endpoint = connectOutcome.endpoint,
                skippedAttempts = failures.toList()
            )
            is SingleEndpointConnectOutcome.Aborted -> return FailoverConnectResult.Aborted(failures.toList())
            is SingleEndpointConnectOutcome.NonRetryableFailure -> return FailoverConnectResult.NonRetryableFailure(
                error = connectOutcome.error,
                kind = connectOutcome.kind,
                endpoint = candidate
            )
            is SingleEndpointConnectOutcome.NetworkUnreachable -> {
                failures.add(EndpointAttemptError(candidate, connectOutcome.reason))
            }
        }
    }
    return FailoverConnectResult.AllUnreachable(failures.toList())
}

internal fun probeTcpEndpoint(
    endpoint: HostEndpoint,
    config: SocketConnectConfig = SocketConnectConfig()
): EndpointProbeResult {
    if (config.isAborted()) return EndpointProbeResult.Aborted
    return try {
        val socket = openCancellableTcpSocket(endpoint.host, endpoint.port, config)
        if (config.isAborted()) {
            runCatching { socket.close() }
            return EndpointProbeResult.Aborted
        }
        val retained = config.onSocketConnected?.invoke(endpoint, socket) == true
        if (!retained) {
            runCatching { socket.close() }
        }
        EndpointProbeResult.Reachable
    } catch (e: Throwable) {
        if (config.isAborted()) {
            EndpointProbeResult.Aborted
        } else {
            EndpointProbeResult.Unreachable(
                reason = summarizeEndpointError(e, config.timeoutMs),
                cause = e
            )
        }
    }
}

internal fun openCancellableTcpSocket(host: String, port: Int, config: SocketConnectConfig): Socket {
    if (config.isAborted()) {
        throw SocketException("Connection aborted by user")
    }
    val safeTimeoutMs = config.timeoutMs.coerceAtLeast(1)
    val deadlineNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(safeTimeoutMs.toLong())
    val addresses = resolveHostAddressesWithTimeout(host, deadlineNs, config)
    return connectTcpAddresses(addresses, port, deadlineNs, config)
}

private fun resolveHostAddressesWithTimeout(
    host: String,
    deadlineNs: Long,
    config: SocketConnectConfig
): Array<InetAddress> {
    val future = try {
        probeDnsExecutor.submit(Callable { config.dnsResolver(host) })
    } catch (e: RejectedExecutionException) {
        throw SocketTimeoutException("DNS resolver busy").apply { initCause(e) }
    }
    config.registerActiveProbe(null) { future.cancel(true) }
    try {
        while (true) {
            if (config.isAborted()) {
                future.cancel(true)
                throw SocketException("Connection aborted by user")
            }
            val remainingMs = remainingMillis(deadlineNs)
            if (remainingMs <= 0L) {
                future.cancel(true)
                throw SocketTimeoutException("DNS lookup timed out")
            }
            val resolved = awaitDnsFutureStep(host, future, minOf(DNS_POLL_SLICE_MS, remainingMs))
            if (resolved != null) return resolved
        }
    } finally {
        config.clearActiveProbe()
    }
}

private fun awaitDnsFutureStep(host: String, future: Future<Array<InetAddress>>, stepMs: Long): Array<InetAddress>? =
    try {
        val addrs = future.get(stepMs, TimeUnit.MILLISECONDS)
        if (addrs.isEmpty()) throw UnknownHostException(host)
        addrs
    } catch (_: TimeoutException) {
        null
    } catch (e: JavaCancellationException) {
        throw SocketException("Connection aborted by user").apply { initCause(e) }
    } catch (e: ExecutionException) {
        throw (e.cause as? IOException) ?: UnknownHostException(host).apply { initCause(e.cause) }
    }

private fun connectTcpAddresses(
    addresses: Array<InetAddress>,
    port: Int,
    deadlineNs: Long,
    config: SocketConnectConfig
): Socket {
    var lastError: Throwable? = null
    for (address in addresses) {
        if (config.isAborted()) {
            throw SocketException("Connection aborted by user")
        }
        val remainingMs = remainingMillis(deadlineNs).toInt()
        if (remainingMs <= 0) {
            throw (lastError as? SocketTimeoutException) ?: SocketTimeoutException("Connect timed out")
        }
        val attempt = tryConnectSingleAddress(address, port, remainingMs, config)
        if (attempt.isSuccess) {
            return attempt.getOrThrow()
        }
        lastError = attempt.exceptionOrNull()
    }
    throw (lastError as? IOException) ?: IOException(lastError?.message ?: "Connection failed", lastError)
}

private fun tryConnectSingleAddress(
    address: InetAddress,
    port: Int,
    timeoutMs: Int,
    config: SocketConnectConfig
): Result<Socket> {
    val socket = Socket()
    config.registerActiveProbe(socket, null)
    return try {
        if (config.isAborted()) {
            runCatching { socket.close() }
            throw SocketException("Connection aborted by user")
        }
        socket.connect(InetSocketAddress(address, port), timeoutMs)
        config.clearActiveProbe()
        Result.success(socket)
    } catch (e: Throwable) {
        config.clearActiveProbe()
        runCatching { socket.close() }
        if (config.isAborted()) {
            throw SocketException("Connection aborted by user").apply { initCause(e) }
        }
        Result.failure(e)
    }
}

private fun remainingMillis(deadlineNs: Long): Long = TimeUnit.NANOSECONDS.toMillis(deadlineNs - System.nanoTime())

internal fun classifySshConnectFailure(
    error: Throwable,
    isAborted: Boolean,
    authAttempted: Boolean = false
): SshFailureKind {
    if (isAborted) return SshFailureKind.USER_ABORTED
    val chain = collectCauseChain(error)
    if (chain.any { it is CancellationException || it is JavaCancellationException }) {
        return SshFailureKind.USER_ABORTED
    }
    if (chain.any(::isHostKeyFailureThrowable)) {
        return SshFailureKind.HOST_KEY_FAILURE
    }
    if (chain.any(::isAuthFailureThrowable)) {
        return SshFailureKind.AUTH_FAILURE
    }
    if (authAttempted) {
        return SshFailureKind.OTHER_FAILURE
    }
    val hasNetworkFailure = chain.any { isHardNetworkUnreachableException(it) || it is IOException }
    if (hasNetworkFailure || hasPreAuthTimeoutMessage(chain)) {
        return SshFailureKind.NETWORK_UNREACHABLE
    }
    return SshFailureKind.OTHER_FAILURE
}

private fun hasPreAuthTimeoutMessage(chain: List<Throwable>): Boolean = chain.any {
    it is JSchException && it.message?.contains("timeout: socket is not established", ignoreCase = true) == true
}

private fun collectCauseChain(error: Throwable): List<Throwable> {
    val result = ArrayList<Throwable>(4)
    val visited = HashSet<Throwable>()
    var current: Throwable? = error
    while (current != null && result.size < MAX_CAUSE_CHAIN_DEPTH && visited.add(current)) {
        result.add(current)
        current = current.cause
    }
    return result
}

private fun isHardNetworkUnreachableException(error: Throwable): Boolean = error is UnknownHostException ||
    error is ConnectException ||
    error is SocketTimeoutException ||
    error is NoRouteToHostException ||
    error is PortUnreachableException ||
    error is BindException

internal fun isHostKeyFailureThrowable(error: Throwable): Boolean {
    if (error is JSchHostKeyException) return true
    return isHostKeyFailureMessage(error.message.orEmpty())
}

internal fun isAuthFailureThrowable(error: Throwable): Boolean {
    val simpleName = error.javaClass.simpleName
    if (simpleName == "JSchAuthCancelException" || simpleName == "JSchPartialAuthException") {
        return true
    }
    return isAuthFailureMessage(error.message.orEmpty())
}

internal fun isHostKeyFailureMessage(message: String): Boolean = message.contains("HostKey", ignoreCase = true) ||
    message.contains("reject HostKey", ignoreCase = true) ||
    message.contains("UnknownHostKey", ignoreCase = true) ||
    message.contains("HOST IDENTIFICATION HAS CHANGED", ignoreCase = true)

internal fun isAuthFailureMessage(message: String): Boolean = message.contains("Auth fail", ignoreCase = true) ||
    message.contains("Auth cancel", ignoreCase = true) ||
    message.contains("USERAUTH fail", ignoreCase = true) ||
    message.contains("Too many authentication failures", ignoreCase = true)

internal fun summarizeEndpointError(error: Throwable?, timeoutMs: Int? = null): String {
    if (error == null) return "unreachable"
    val chain = collectCauseChain(error)
    val deepest = chain.lastOrNull() ?: error
    return when {
        chain.any { it is SocketTimeoutException } -> {
            val msPart = timeoutMs?.let { " (${it}ms)" }.orEmpty()
            "timeout$msPart"
        }
        chain.any { it is UnknownHostException } -> "DNS lookup failed"
        chain.any { it is ConnectException } -> "connection refused"
        chain.any { it is NoRouteToHostException } -> "no route to host"
        else -> deepest.message?.trim()?.takeIf { it.isNotEmpty() } ?: deepest.javaClass.simpleName
    }
}

internal fun formatAllEndpointsUnreachableMessage(attempts: List<EndpointAttemptError>): String {
    if (attempts.isEmpty()) return "No valid SSH endpoints configured"
    val summary = attempts.joinToString("; ") { "${it.endpoint.label} ${it.reason}" }
    return "All endpoints unreachable: $summary"
}

internal fun moveFallbackHost(entries: List<String>, index: Int, delta: Int): List<String> {
    val target = index + delta
    if (index !in entries.indices || target !in entries.indices || index == target) return entries
    return entries.toMutableList().apply {
        val item = removeAt(index)
        add(target, item)
    }
}

internal fun isDuplicateFallbackEntry(
    rawEntry: String,
    primaryHost: String,
    primaryPort: Int,
    previousEntries: List<String>
): Boolean {
    val parsed = parseEndpointSpec(rawEntry) as? EndpointParseResult.Valid ?: return false
    val candidate = parsed.resolve(primaryPort)
    val key = candidate.host.lowercase(Locale.ROOT) to candidate.port
    val cleanPrimary = normalizePrimaryHost(primaryHost)
    if (cleanPrimary.isNotEmpty() && (cleanPrimary.lowercase(Locale.ROOT) to primaryPort) == key) {
        return true
    }
    return previousEntries.any { prevRaw ->
        val prevParsed = parseEndpointSpec(prevRaw) as? EndpointParseResult.Valid ?: return@any false
        val prevResolved = prevParsed.resolve(primaryPort)
        (prevResolved.host.lowercase(Locale.ROOT) to prevResolved.port) == key
    }
}

internal fun normalizeSavedFallbackHosts(entries: List<String>): List<String> = entries.mapNotNull { raw ->
    (parseEndpointSpec(raw) as? EndpointParseResult.Valid)?.normalizedSpec()
}

internal fun isAuthPhaseLogMessage(message: String?): Boolean {
    if (message.isNullOrEmpty()) return false
    return message.startsWith("Authentications that can continue:") ||
        message.startsWith("Next authentication method:") ||
        message.startsWith("Authentication succeeded")
}

internal fun wrapIdentityRepositoryForAuthTracking(
    delegate: IdentityRepository,
    onAuthStarted: () -> Unit
): IdentityRepository = AuthTrackingIdentityRepository(delegate, onAuthStarted)

internal fun attachJschAuthTrackingHooks(jsch: JSch, sshSession: Session, onAuthStarted: () -> Unit) {
    val delegateLogger = JSch.getLogger()
    sshSession.setLogger(AuthPhaseTrackingLogger(delegateLogger, onAuthStarted))
    jsch.identityRepository?.let { repo ->
        sshSession.setIdentityRepository(wrapIdentityRepositoryForAuthTracking(repo, onAuthStarted))
    }
}

private class AuthPhaseTrackingLogger(
    private val delegate: Logger?,
    private val onAuthStarted: () -> Unit
) : Logger {
    override fun isEnabled(level: Int): Boolean = level == Logger.INFO || (delegate?.isEnabled(level) == true)

    override fun log(level: Int, message: String?) {
        if (isAuthPhaseLogMessage(message)) {
            onAuthStarted()
        }
        if (delegate?.isEnabled(level) == true) {
            delegate.log(level, message)
        }
    }

    override fun log(level: Int, message: String?, cause: Throwable?) {
        if (isAuthPhaseLogMessage(message)) {
            onAuthStarted()
        }
        if (delegate?.isEnabled(level) == true) {
            delegate.log(level, message, cause)
        }
    }
}

private class AuthTrackingIdentityRepository(
    private val delegate: IdentityRepository,
    private val onAuthStarted: () -> Unit
) : IdentityRepository {
    override fun getName(): String = delegate.name

    override fun getStatus(): Int = delegate.status

    override fun getIdentities(): Vector<Identity> {
        val wrapped = Vector<Identity>()
        for (identity in delegate.identities) {
            if (identity != null) {
                wrapped.add(AuthTrackingIdentity(identity, onAuthStarted))
            }
        }
        return wrapped
    }

    override fun add(identity: ByteArray?): Boolean = delegate.add(identity)

    override fun remove(blob: ByteArray?): Boolean = delegate.remove(blob)

    override fun removeAll() = delegate.removeAll()
}

private class AuthTrackingIdentity(
    private val delegate: Identity,
    private val onAuthStarted: () -> Unit
) : Identity {
    override fun setPassphrase(passphrase: ByteArray?): Boolean {
        onAuthStarted()
        return delegate.setPassphrase(passphrase)
    }

    override fun getPublicKeyBlob(): ByteArray? {
        onAuthStarted()
        return delegate.publicKeyBlob
    }

    override fun getSignature(data: ByteArray?): ByteArray? {
        onAuthStarted()
        return delegate.getSignature(data)
    }

    override fun getSignature(data: ByteArray?, alg: String?): ByteArray? {
        onAuthStarted()
        return delegate.getSignature(data, alg)
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun decrypt(): Boolean {
        onAuthStarted()
        return delegate.decrypt()
    }

    override fun getAlgName(): String = delegate.algName

    override fun getName(): String = delegate.name

    override fun isEncrypted(): Boolean = delegate.isEncrypted

    override fun clear() = delegate.clear()
}
