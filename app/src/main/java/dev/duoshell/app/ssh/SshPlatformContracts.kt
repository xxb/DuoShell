/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

const val DEFAULT_SSH_KEY_COMMENT: String = "duoshell-tablet"

/**
 * Cross-platform SSH keypair generation contract.
 */
interface SshKeyPairGenerator {
    fun generateKeyPair(comment: String = DEFAULT_SSH_KEY_COMMENT): GeneratedSshKeyPair
}

/**
 * Cross-platform credential store contract for saved SSH host profiles and secrets.
 */
interface HostCredentialVaultStore {
    val profiles: StateFlow<List<HostProfile>>

    fun saveHost(profile: HostProfile, secret: HostSecret): Boolean

    fun deleteHost(profileId: String)

    fun getSecret(profileId: String): HostSecret?
}

/**
 * Thread-safe in-memory [HostCredentialVaultStore] for unit tests and non-persistent hosts.
 */
class InMemoryHostCredentialVaultStore(
    initialProfiles: List<HostProfile> = emptyList(),
    initialSecrets: Map<String, HostSecret> = emptyMap()
) : HostCredentialVaultStore {
    private val lock = Any()
    private val _profiles = MutableStateFlow(initialProfiles.toList())
    override val profiles: StateFlow<List<HostProfile>> = _profiles.asStateFlow()
    private val secrets = initialSecrets.toMutableMap()

    override fun saveHost(profile: HostProfile, secret: HostSecret): Boolean {
        synchronized(lock) {
            val updated = _profiles.value.toMutableList().apply {
                val idx = indexOfFirst { it.id == profile.id }
                if (idx >= 0) set(idx, profile) else add(profile)
            }
            secrets[profile.id] = secret
            _profiles.value = updated
        }
        return true
    }

    override fun deleteHost(profileId: String) {
        synchronized(lock) {
            secrets.remove(profileId)
            _profiles.value = _profiles.value.filterNot { it.id == profileId }
        }
    }

    override fun getSecret(profileId: String): HostSecret? = synchronized(lock) { secrets[profileId] }
}

/**
 * Cross-platform interactive PTY shell channel contract.
 */
interface SshPtyShellChannel {
    val isConnected: Boolean

    fun setPtySize(cols: Int, rows: Int, widthPx: Int, heightPx: Int)

    fun disconnect()
}

/**
 * Cross-platform live SSH transport session contract decoupled from JSch types.
 */
internal interface SshSessionConnection {
    val isConnected: Boolean
    val remoteHost: String
    val remotePort: Int
    val remoteUserName: String
    val identityToken: Int

    fun applyKeepAlive(serverAliveIntervalMs: Int, serverAliveCountMax: Int)

    fun sendKeepAliveMsg()

    fun disconnect()

    val supportsOutOfBandExec: Boolean
        get() = false

    val supportsSftpDownload: Boolean
        get() = false

    val supportsRemoteSshSync: Boolean
        get() = false

    suspend fun execOutOfBand(
        command: String,
        stdinBytes: ByteArray? = null,
        timeoutMs: Long = 12_000L,
        maxOutputBytes: Int = DEFAULT_OUT_OF_BAND_OUTPUT_BYTES
    ): Result<String> = Result.failure(UnsupportedOperationException("Out-of-band exec unsupported by transport"))

    suspend fun <T> runOutOfBandInteractiveExec(
        command: String,
        timeoutMs: Long = HERDR_READER_SSH_TIMEOUT_MS,
        block: suspend (BidirectionalExecChannel) -> Result<T>
    ): Result<T> = Result.failure(
        UnsupportedOperationException("Interactive out-of-band exec unsupported by transport")
    )

    fun openSftpDownloadTransport(): Result<SftpDownloadTransport> =
        Result.failure(DownloadSftpUnavailableException("SFTP download unsupported by transport"))

    suspend fun stageRemoteSshSync(storage: SshSyncVaultStorage): Result<PreparedSshSync> =
        Result.failure(UnsupportedOperationException("Remote .ssh sync unsupported by transport"))
}
