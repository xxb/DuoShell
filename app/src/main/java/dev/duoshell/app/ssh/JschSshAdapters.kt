/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.ChannelShell
import com.jcraft.jsch.Session
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * JSch [ChannelShell] adapter implementing [SshPtyShellChannel].
 */
internal class JschPtyShellChannel(
    val channel: ChannelShell
) : SshPtyShellChannel {
    override val isConnected: Boolean
        get() = channel.isConnected

    override fun setPtySize(cols: Int, rows: Int, widthPx: Int, heightPx: Int) {
        channel.setPtySize(cols, rows, widthPx, heightPx)
    }

    override fun disconnect() {
        channel.disconnect()
    }
}

/**
 * JSch [Session] adapter implementing [SshSessionConnection] including out-of-band exec, SFTP,
 * and remote `.ssh` sync capabilities.
 */
internal class JschSshSessionConnection(
    val session: Session
) : SshSessionConnection {
    override val isConnected: Boolean
        get() = session.isConnected

    override val remoteHost: String
        get() = session.host.orEmpty()

    override val remotePort: Int
        get() = session.port

    override val remoteUserName: String
        get() = session.userName.orEmpty()

    override val identityToken: Int
        get() = System.identityHashCode(session)

    override val supportsOutOfBandExec: Boolean
        get() = true

    override val supportsSftpDownload: Boolean
        get() = true

    override val supportsRemoteSshSync: Boolean
        get() = true

    override fun applyKeepAlive(serverAliveIntervalMs: Int, serverAliveCountMax: Int) {
        session.setServerAliveCountMax(serverAliveCountMax)
        session.setServerAliveInterval(serverAliveIntervalMs)
    }

    override fun sendKeepAliveMsg() {
        session.sendKeepAliveMsg()
    }

    override fun disconnect() {
        session.disconnect()
    }

    override suspend fun execOutOfBand(
        command: String,
        stdinBytes: ByteArray?,
        timeoutMs: Long,
        maxOutputBytes: Int
    ): Result<String> = OutOfBandExecSupport.openExecChannel(session).fold(
        onSuccess = { exec ->
            exec.setCommand(command)
            if (stdinBytes == null) {
                exec.setInputStream(null)
            }
            execOutOfBandOnChannel(
                exec = exec,
                stdinBytes = stdinBytes,
                timeoutMs = timeoutMs,
                maxOutputBytes = maxOutputBytes
            )
        },
        onFailure = { Result.failure(it) }
    )

    override suspend fun <T> runOutOfBandInteractiveExec(
        command: String,
        timeoutMs: Long,
        block: suspend (BidirectionalExecChannel) -> Result<T>
    ): Result<T> = OutOfBandExecSupport.openExecChannel(session).fold(
        onSuccess = { exec ->
            exec.setCommand(command)
            runOutOfBandInteractiveExecOnChannel(
                exec = exec,
                timeoutMs = timeoutMs,
                block = block
            )
        },
        onFailure = { Result.failure(it) }
    )

    override fun openSftpDownloadTransport(): Result<SftpDownloadTransport> = runCatching {
        val ch = session.openChannel("sftp") as? ChannelSftp
            ?: throw DownloadSftpUnavailableException("Failed to open SFTP channel")
        JschSftpDownloadTransport(ch)
    }.onFailure(::rethrowIfFatal).fold(
        onSuccess = { Result.success(it) },
        onFailure = { err ->
            val mapped = err as? DownloadSftpUnavailableException
                ?: DownloadSftpUnavailableException("Failed to open SFTP channel", err)
            Result.failure(mapped)
        }
    )

    override suspend fun stageRemoteSshSync(storage: SshSyncVaultStorage): Result<PreparedSshSync> =
        withContext(Dispatchers.IO) {
            runCatching { SshSyncStagingCoordinator.stageSftpFromConnectedJschSession(session, storage) }
                .onFailure(::rethrowIfFatal)
        }
}

/**
 * Adapts Android Keystore-backed [CredentialVault] to [HostCredentialVaultStore].
 * Identity equality is keyed on the wrapped [vault] instance so repeated `ensureInitialized`
 * calls do not cancel and rebind `vaultSyncJob`.
 */
class CredentialVaultHostStoreAdapter(
    val vault: CredentialVault
) : HostCredentialVaultStore {
    override val profiles = vault.profiles

    override fun saveHost(profile: HostProfile, secret: HostSecret): Boolean = vault.saveHost(profile, secret)

    override fun deleteHost(profileId: String) {
        vault.deleteHost(profileId)
    }

    override fun getSecret(profileId: String): HostSecret? = vault.getSecret(profileId)

    override fun equals(other: Any?): Boolean =
        this === other || (other is CredentialVaultHostStoreAdapter && vault === other.vault)

    override fun hashCode(): Int = System.identityHashCode(vault)
}

/**
 * Wraps this [CredentialVault] as a [HostCredentialVaultStore].
 */
fun CredentialVault.asHostCredentialVaultStore(): HostCredentialVaultStore = CredentialVaultHostStoreAdapter(this)
