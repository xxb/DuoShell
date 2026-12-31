/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ssh

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.StateFlow

/**
 * Pure-KMP session port decoupling shared telemetry and Herdr live-board polling/UI from
 * platform SSH implementations (`ShellSession` on Android, `IosDuoShellSessionController` on iOS).
 */
@Immutable
interface OutOfBandExecSession {
    val id: String
    val title: String
    val state: StateFlow<ConnectionState>
    val hostProfileState: StateFlow<HostProfile?>
    val titleState: StateFlow<String>
    val canRunOutOfBandExec: Boolean
    val activeTransportToken: Any?
    val activeSourceTag: String?

    suspend fun execOutOfBand(command: String, timeoutMs: Long): Result<String>

    suspend fun execOutOfBand(command: String, timeoutMs: Long, maxOutputBytes: Int): Result<String> =
        execOutOfBand(command = command, timeoutMs = timeoutMs)

    suspend fun streamOutOfBandPty(
        command: String,
        cols: Int,
        rows: Int,
        onChunk: (ByteArray, Int) -> Unit
    ): Result<Unit>
}

fun buildSshSourceTag(userName: String?, host: String?, port: Int, identityHash: Int): String =
    "ssh:${userName.orEmpty()}@${host.orEmpty()}:$port#$identityHash"
