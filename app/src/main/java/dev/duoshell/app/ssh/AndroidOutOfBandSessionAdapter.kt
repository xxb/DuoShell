/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ssh

import kotlinx.coroutines.flow.StateFlow

/**
 * Adapts Android's [ShellSession] to the shared pure-KMP [OutOfBandExecSession] port so
 * telemetry and Herdr live-board polling/UI share a single implementation with iOS.
 */
internal fun ShellSession.asOutOfBandExecSession(): OutOfBandExecSession = ShellSessionOutOfBandAdapter(this)

private class ShellSessionOutOfBandAdapter(
    private val session: ShellSession
) : OutOfBandExecSession {
    override val id: String
        get() = session.id

    override val title: String
        get() = session.title

    override val state: StateFlow<ConnectionState>
        get() = session.state

    override val hostProfileState: StateFlow<HostProfile?>
        get() = session.hostProfileState

    override val titleState: StateFlow<String>
        get() = session.titleState

    override val canRunOutOfBandExec: Boolean
        get() = session.canRunOutOfBandExec

    override val activeTransportToken: Any?
        get() = session.activeTransportSession

    override val activeSourceTag: String?
        get() = session.activeTransportSession?.let(::buildSshSourceTag)

    override suspend fun execOutOfBand(command: String, timeoutMs: Long): Result<String> =
        session.execOutOfBand(command = command, timeoutMs = timeoutMs)

    override suspend fun execOutOfBand(command: String, timeoutMs: Long, maxOutputBytes: Int): Result<String> =
        session.execOutOfBand(command = command, timeoutMs = timeoutMs, maxOutputBytes = maxOutputBytes)

    override suspend fun streamOutOfBandPty(
        command: String,
        cols: Int,
        rows: Int,
        onChunk: (ByteArray, Int) -> Unit
    ): Result<Unit> = session.streamOutOfBandPty(
        command = command,
        cols = cols,
        rows = rows,
        onChunk = onChunk
    )
}
