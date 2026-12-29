/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import android.content.Context
import android.util.Log
import java.util.Base64
import java.util.concurrent.locks.ReentrantLock
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import kotlin.concurrent.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
private data class SecretPayload(
    val password: String = "",
    val privateKeyPem: String = "",
    val passphrase: String = ""
)

data class LegacyPrivateKeyMigrationResult(
    val scannedProfiles: Int,
    val migratedProfiles: Int,
    val deduplicatedKeys: Int,
    val newVaultKeysCreated: Int,
    val failedProfiles: Int
)

/**
 * Hardware-backed Android Keystore AES-256-GCM vault for SSH credentials & host profiles.
 * Zero plaintext passwords or private keys ever touch SharedPreferences on disk.
 */
class CredentialVault internal constructor(
    context: Context,
    private val masterKeyProvider: SecretKeyProvider
) {
    constructor(context: Context) : this(
        context = context,
        masterKeyProvider = AndroidKeystoreSecretKeyProvider(KEYSTORE_ALIAS)
    )

    private val prefs = context.getSharedPreferences("duoshell_vault", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val vaultLock = ReentrantLock()
    private val migrationLock = ReentrantLock()

    private val _profiles = MutableStateFlow(loadProfiles())
    val profiles: StateFlow<List<HostProfile>> = _profiles.asStateFlow()

    private fun loadProfiles(): List<HostProfile> {
        val raw = prefs.getString(KEY_PROFILES, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<HostProfile>>(raw) }.getOrDefault(emptyList())
    }

    fun saveHost(profile: HostProfile, secret: HostSecret): Boolean = vaultLock.withLock {
        val updated = _profiles.value.toMutableList().apply {
            val idx = indexOfFirst { it.id == profile.id }
            if (idx >= 0) set(idx, profile) else add(profile)
        }
        val payload = json.encodeToString(
            SecretPayload(
                password = secret.password,
                privateKeyPem = secret.privateKeyPem,
                passphrase = secret.passphrase
            )
        )
        val encrypted = runCatching { encrypt(payload) }
            .onFailure { err ->
                runCatching { Log.e("CredentialVault", "Failed to encrypt host secret for ${profile.id}", err) }
            }
            .getOrNull()
        if (encrypted == null) {
            // Preserve the shared master key and existing host records instead of deleting
            // KEYSTORE_ALIAS or mutating prefs when Keystore encryption fails.
            return@withLock false
        }
        _profiles.value = updated
        prefs.edit()
            .putString(KEY_PROFILES, json.encodeToString(updated))
            .putString(secretKeyName(profile.id), encrypted)
            .apply()
        true
    }

    fun deleteHost(profileId: String) = vaultLock.withLock {
        val updated = _profiles.value.filterNot { it.id == profileId }
        _profiles.value = updated
        prefs.edit()
            .putString(KEY_PROFILES, json.encodeToString(updated))
            .remove(secretKeyName(profileId))
            .apply()
    }

    fun getSecret(profileId: String): HostSecret = vaultLock.withLock {
        val blob = prefs.getString(secretKeyName(profileId), null) ?: return HostSecret()
        val decrypted = runCatching { decrypt(blob) }.getOrNull() ?: return HostSecret()
        val parsed = runCatching { json.decodeFromString<SecretPayload>(decrypted) }.getOrNull()
            ?: return HostSecret()
        return HostSecret(
            password = parsed.password,
            privateKeyPem = parsed.privateKeyPem,
            passphrase = parsed.passphrase
        )
    }

    /**
     * Migrates any legacy per-host `privateKeyPem` secrets into [store] with SHA-256 deduplication,
     * links each host's `vaultKeyPath` to the shared vault entry, and clears `privateKeyPem` from
     * [CredentialVault] so zero duplicate plaintext private keys remain per host.
     */
    internal fun migrateLegacyPrivateKeys(store: EncryptedSshStore): LegacyPrivateKeyMigrationResult =
        migrationLock.withLock {
            val snapshot = _profiles.value
            var migrated = 0
            var deduplicated = 0
            var newCreated = 0
            var failed = 0
            for (profile in snapshot) {
                val secret = getSecret(profile.id)
                if (secret.privateKeyPem.isBlank()) continue
                val pemBytes = secret.privateKeyPem.toByteArray(Charsets.UTF_8)
                val importResult = try {
                    store.importPrivateKeyWithDedup(
                        privateKeyBytes = pemBytes,
                        fallbackSlug = profile.alias.ifBlank { profile.host }
                    )
                } finally {
                    pemBytes.fill(0)
                }
                val updatedProfile = profile.copy(vaultKeyPath = importResult.metadata.logicalPath)
                val clearedSecret = secret.copy(privateKeyPem = "")
                if (saveHost(updatedProfile, clearedSecret)) {
                    migrated++
                    if (importResult.deduplicated) deduplicated++ else newCreated++
                } else {
                    failed++
                }
            }
            LegacyPrivateKeyMigrationResult(
                scannedProfiles = snapshot.size,
                migratedProfiles = migrated,
                deduplicatedKeys = deduplicated,
                newVaultKeysCreated = newCreated,
                failedProfiles = failed
            )
        }

    private fun secretKeyName(id: String): String = "secret_$id"

    private fun encrypt(plainText: String): String {
        val cipher = initAesGcmCipher(Cipher.ENCRYPT_MODE, masterKeyProvider.getOrCreateSecretKey())
        val iv = cipher.iv
        val cipherBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val ivB64 = Base64.getEncoder().encodeToString(iv)
        val ctB64 = Base64.getEncoder().encodeToString(cipherBytes)
        return "$ivB64:$ctB64"
    }

    private fun decrypt(encoded: String): String {
        val sep = encoded.indexOf(':')
        require(sep > 0) { "Malformed encrypted blob" }
        val iv = Base64.getDecoder().decode(encoded.substring(0, sep).trim())
        val ct = Base64.getDecoder().decode(encoded.substring(sep + 1).trim())
        val cipher = initAesGcmCipher(
            mode = Cipher.DECRYPT_MODE,
            key = masterKeyProvider.getOrCreateSecretKey(),
            spec = GCMParameterSpec(128, iv)
        )
        return String(cipher.doFinal(ct), Charsets.UTF_8)
    }

    companion object {
        private const val KEYSTORE_ALIAS = "dev.duoshell.app.vault.v1"
        private const val KEY_PROFILES = "host_profiles_v1"
    }
}

internal fun migrateLegacyPrivateKeys(
    vault: CredentialVault,
    store: EncryptedSshStore
): LegacyPrivateKeyMigrationResult = vault.migrateLegacyPrivateKeys(store)
