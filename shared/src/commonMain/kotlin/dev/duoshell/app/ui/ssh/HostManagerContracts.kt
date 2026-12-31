/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.ssh

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ssh.GeneratedSshKeyPair
import dev.duoshell.app.ssh.HostProfile
import dev.duoshell.app.ssh.HostSecret
import dev.duoshell.app.ssh.OpenSshConfigParsePreview
import dev.duoshell.app.ssh.OpenSshImportMergeResult
import dev.duoshell.app.ssh.SshVaultEntryMetadata
import dev.duoshell.app.ssh.TrustedHostKeyEntry
import kotlinx.coroutines.flow.StateFlow

enum class HostPrivateKeyMode {
    VAULT_STORE,
    DIRECT_PEM_KEYCHAIN
}

@Stable
interface HostManagerVaultPort {
    suspend fun listPrivateKeys(): List<SshVaultEntryMetadata>

    suspend fun listAllEntries(): Result<List<SshVaultEntryMetadata>>

    suspend fun removeEntry(logicalPath: String): Result<Unit>

    suspend fun importPrivateKey(
        rawKeyText: String,
        preferredName: String?,
        fallbackSlug: String,
        publicKeyAuthorizedLine: String? = null
    ): Result<String>

    suspend fun generateKeyPair(): GeneratedSshKeyPair
}

@Stable
interface HostDirectKeyPort {
    fun generateEd25519KeyPair(comment: String): GeneratedSshKeyPair

    fun validatePrivateKeyPem(pem: String): String?
}

@Stable
interface HostTofuPort {
    val trustedHosts: StateFlow<List<TrustedHostKeyEntry>>

    fun resetTrustedHost(canonicalHostPort: String)
}

@Stable
interface OpenSshConfigImportPort {
    val supportsFilePicker: Boolean

    fun launchFilePicker(onResult: (configText: String?, errorMessage: String?) -> Unit)

    fun parseConfig(configText: String): OpenSshConfigParsePreview

    fun importSelectedProfiles(profiles: List<HostProfile>): OpenSshImportMergeResult
}

@Immutable
data class HostManagerActiveSessionInfo(
    val activeProfileId: String? = null,
    val connectionState: ConnectionState? = null,
    val onDisconnect: (() -> Unit)? = null
)

@Stable
data class HostManagerPlatformHooks(
    val privateKeyMode: HostPrivateKeyMode,
    val vaultPort: HostManagerVaultPort? = null,
    val directKeyPort: HostDirectKeyPort? = null,
    val tofuPort: HostTofuPort? = null,
    val openSshImportPort: OpenSshConfigImportPort? = null,
    val onCopyToClipboard: (String) -> Unit = {},
    val validateBeforeSave: ((HostProfile, HostSecret) -> String?)? = null,
    val onOpenRemoteSync: (() -> Unit)? = null,
    val onSaveHostDetailed: ((HostProfile, HostSecret, Boolean) -> String?)? = null,
    val supportsEndpointFailover: Boolean = true
)
