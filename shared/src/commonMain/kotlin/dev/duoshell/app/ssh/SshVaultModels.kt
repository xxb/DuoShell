/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

@Serializable
enum class SshVaultEntryKind {
    CONFIG,
    PRIVATE_KEY,
    PUBLIC_KEY,
    KNOWN_HOSTS,
    AUTHORIZED_KEYS,
    OTHER
}

@Serializable
data class SshVaultEntryMetadata(
    val logicalPath: String,
    val blobName: String,
    val sha256Hex: String,
    val kind: SshVaultEntryKind,
    val updatedAtMs: Long,
    val sizeBytes: Long
)

@Immutable
data class TrustedHostKeyEntry(
    val canonicalHostPort: String,
    val fingerprint: String
)

@Immutable
data class GeneratedSshKeyPair(
    val publicKeyAuthorizedLine: String,
    val privateKeyPem: String,
    val fingerprintSha256: String = ""
)

@Immutable
data class OpenSshConfigParsePreview(
    val profiles: List<HostProfile>,
    val warnings: List<String>
)

@Immutable
data class OpenSshImportMergeResult(
    val importedCount: Int,
    val skippedDuplicateCount: Int
)

const val MAX_OPENSSH_CONFIG_BYTES = 256 * 1024
private const val DEFAULT_FALLBACK_SSH_USER = "root"

/**
 * Parses an OpenSSH `~/.ssh/config` document via `:shared`'s single-source [OpenSshConfigParser]
 * and maps concrete host blocks into [HostProfile] candidates with actionable warnings.
 */
fun parseOpenSshConfigPreview(configText: String): OpenSshConfigParsePreview {
    val entries = if (configText.isBlank()) {
        emptyList()
    } else {
        OpenSshConfigParser.parse(configText).listImportableHostEntries()
    }
    if (entries.isEmpty()) {
        val message = if (configText.isBlank()) {
            "SSH config text is empty."
        } else {
            "No concrete Host entries found (wildcard-only Host blocks are skipped)."
        }
        return OpenSshConfigParsePreview(profiles = emptyList(), warnings = listOf(message))
    }

    val profiles = mutableListOf<HostProfile>()
    val warnings = mutableListOf<String>()
    var identityFileCount = 0

    for (entry in entries) {
        val safePort = entry.port.takeIf { it in MIN_SSH_PORT..MAX_SSH_PORT } ?: DEFAULT_SSH_PORT
        val resolvedUser = entry.user?.trim()?.takeIf { it.isNotEmpty() }
        if (resolvedUser == null) {
            warnings += "${entry.alias}: missing User directive (defaulted to '$DEFAULT_FALLBACK_SSH_USER')."
        }
        val identityPath = entry.primaryIdentityFile?.trim()?.takeIf { it.isNotEmpty() }
        if (identityPath != null) {
            identityFileCount++
        }
        if (entry.hasUnsupportedJumpOptions) {
            warnings += "${entry.alias}: ProxyJump/ProxyCommand is not yet supported on direct SSH."
        }
        profiles += HostProfile(
            alias = entry.alias,
            host = entry.hostName,
            port = safePort,
            username = resolvedUser ?: DEFAULT_FALLBACK_SSH_USER,
            authMethod = if (identityPath != null) AuthMethod.PRIVATE_KEY else AuthMethod.PASSWORD,
            vaultKeyPath = identityPath
        )
    }

    if (identityFileCount > 0) {
        warnings += "$identityFileCount host(s) reference IdentityFile paths; import or generate their Ed25519 key after import."
    }

    return OpenSshConfigParsePreview(profiles = profiles, warnings = warnings)
}
