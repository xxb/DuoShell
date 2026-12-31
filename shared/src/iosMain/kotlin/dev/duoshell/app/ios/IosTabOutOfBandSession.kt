/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ios

import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ssh.DEFAULT_OUT_OF_BAND_OUTPUT_BYTES
import dev.duoshell.app.ssh.HostProfile
import dev.duoshell.app.ssh.MAX_OUT_OF_BAND_OUTPUT_BYTES
import dev.duoshell.app.ssh.OutOfBandExecSession
import dev.duoshell.app.ssh.OutOfBandTimeoutException
import kotlin.concurrent.AtomicInt
import kotlin.coroutines.resume
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine

private const val DEFAULT_OBSERVE_CONNECT_TIMEOUT_MS = 6_000
private const val MIN_OUT_OF_BAND_OUTPUT_BYTES = 1024

/**
 * Per-tab iOS adapter exposing [IosDuoShellSessionController]'s SwiftNIO SSH out-of-band
 * subchannels as a pure-KMP [OutOfBandExecSession].
 */
internal class IosTabOutOfBandSession(
    private val controller: IosDuoShellSessionController,
    private val tab: IosTerminalTabState
) : OutOfBandExecSession {
    override val id: String
        get() = tab.id

    override val title: String
        get() = tab.titleFlow.value

    override val state: StateFlow<ConnectionState>
        get() = tab.mappedConnectionState

    override val hostProfileState: StateFlow<HostProfile?>
        get() = tab.hostProfileFlow

    override val titleState: StateFlow<String>
        get() = tab.titleFlow

    override val canRunOutOfBandExec: Boolean
        get() = controller.canRunOutOfBandExec(tab)

    override val activeTransportToken: Any?
        get() = controller.activeHandleFor(tab)

    override val activeSourceTag: String?
        get() = controller.activeSourceTagFor(tab)

    override suspend fun execOutOfBand(command: String, timeoutMs: Long): Result<String> = execOutOfBand(
        command = command,
        timeoutMs = timeoutMs,
        maxOutputBytes = DEFAULT_OUT_OF_BAND_OUTPUT_BYTES
    )

    override suspend fun execOutOfBand(command: String, timeoutMs: Long, maxOutputBytes: Int): Result<String> {
        val handle = controller.activeHandleFor(tab)
            ?: return Result.failure(IllegalStateException("SSH session not connected"))
        val safeTimeoutMs = timeoutMs.coerceAtLeast(250L)
        val safeMaxBytes = maxOutputBytes.coerceIn(MIN_OUT_OF_BAND_OUTPUT_BYTES, MAX_OUT_OF_BAND_OUTPUT_BYTES)
        return suspendCancellableCoroutine { cont ->
            val resumed = AtomicInt(0)
            val streamHandle = handle.execOutOfBand(
                command = command,
                timeoutMs = safeTimeoutMs,
                maxOutputBytes = safeMaxBytes
            ) { execResult ->
                if (resumed.compareAndSet(0, 1) && cont.isActive) {
                    val outcome = when {
                        execResult.timedOut -> Result.failure(
                            OutOfBandTimeoutException(
                                execResult.errorMessage ?: "Out-of-band SSH command timed out after ${safeTimeoutMs}ms"
                            )
                        )
                        execResult.output != null -> Result.success(execResult.output)
                        else -> Result.failure(
                            IllegalStateException(execResult.errorMessage ?: "Out-of-band SSH command failed")
                        )
                    }
                    cont.resume(outcome)
                }
            }
            cont.invokeOnCancellation {
                resumed.compareAndSet(0, 1)
                streamHandle.cancel()
            }
        }
    }

    override suspend fun streamOutOfBandPty(
        command: String,
        cols: Int,
        rows: Int,
        onChunk: (ByteArray, Int) -> Unit
    ): Result<Unit> {
        val handle = controller.activeHandleFor(tab)
            ?: return Result.failure(IllegalStateException("SSH session not connected"))
        return suspendCancellableCoroutine { cont ->
            val resumed = AtomicInt(0)
            val streamHandle = handle.streamOutOfBandPty(
                command = command,
                cols = cols,
                rows = rows,
                connectTimeoutMs = DEFAULT_OBSERVE_CONNECT_TIMEOUT_MS,
                onChunk = { bytes ->
                    if (bytes.isNotEmpty() && cont.isActive && resumed.value == 0) {
                        onChunk(bytes, bytes.size)
                    }
                },
                onClosed = { closeInfo ->
                    if (resumed.compareAndSet(0, 1) && cont.isActive) {
                        val outcome = if (closeInfo.exitCode == 0 && closeInfo.errorMessage == null) {
                            Result.success(Unit)
                        } else {
                            Result.failure(
                                IllegalStateException(
                                    closeInfo.errorMessage ?: "Observe stream exited with status ${closeInfo.exitCode}"
                                )
                            )
                        }
                        cont.resume(outcome)
                    }
                }
            )
            cont.invokeOnCancellation {
                resumed.compareAndSet(0, 1)
                streamHandle.cancel()
            }
        }
    }
}
