/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import dev.duoshell.app.platform.randomUuidString
import kotlinx.serialization.Serializable

@Serializable
enum class AuthMethod {
    PASSWORD,
    PRIVATE_KEY
}

data class RemoteHostConfigFields(
    val alias: String,
    val host: String,
    val port: Int,
    val username: String,
    val authMethod: AuthMethod,
    val vaultKeyPath: String?
)

@Serializable
data class HostProfile(
    val id: String = randomUuidString(),
    val alias: String,
    val host: String,
    val port: Int = 22,
    val username: String,
    val authMethod: AuthMethod = AuthMethod.PASSWORD,
    val startupCommand: String = "",
    val fallbackHosts: List<String> = emptyList(),
    val vaultKeyPath: String? = null
) {
    val displayTitle: String
        get() = alias.ifBlank { "$username@$host" }

    /**
     * Updates connection fields sourced from a remote `.ssh/config` entry while preserving [id]
     * and all device-local preferences (such as [startupCommand], [fallbackHosts], and any future
     * phone-specific fields added to [HostProfile]).
     */
    fun mergeFromRemoteConfig(fields: RemoteHostConfigFields): HostProfile = copy(
        alias = fields.alias,
        host = fields.host,
        port = fields.port,
        username = fields.username,
        authMethod = fields.authMethod,
        vaultKeyPath = fields.vaultKeyPath
    )
}

data class HostSecret(
    val password: String = "",
    val privateKeyPem: String = "",
    val passphrase: String = ""
)
