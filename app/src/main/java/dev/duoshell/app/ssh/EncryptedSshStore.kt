/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.InvalidKeyException
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Security
import java.util.UUID
import java.util.concurrent.locks.ReentrantLock
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.concurrent.withLock
import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

fun interface SecretKeyProvider {
    fun getOrCreateSecretKey(): SecretKey
}

interface SshVaultCipher {
    fun encrypt(plaintext: ByteArray, associatedData: ByteArray): ByteArray
    fun decrypt(ciphertextBlob: ByteArray, associatedData: ByteArray): ByteArray
}

/**
 * Hardware-backed Android Keystore 256-bit AES-GCM key provider dedicated to [EncryptedSshStore].
 */
class AndroidKeystoreSecretKeyProvider(
    private val alias: String = EncryptedSshStore.DEFAULT_KEYSTORE_ALIAS
) : SecretKeyProvider {
    private val keyLock = ReentrantLock()

    override fun getOrCreateSecretKey(): SecretKey = keyLock.withLock {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return@withLock existing.secretKey

        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(AES_KEY_BITS)
            .build()
        keyGen.init(spec)
        keyGen.generateKey()
    }

    private companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val AES_KEY_BITS = 256
    }
}

/**
 * Pure-JVM AES-256 secret key provider for unit tests and in-memory isolation checks.
 */
class InMemorySecretKeyProvider(
    private val secretKey: SecretKey = generateAes256Key()
) : SecretKeyProvider {

    init {
        secretKey.encoded?.let { encoded ->
            require(encoded.size == AES_256_KEY_BYTES) {
                "Expected 256-bit (32-byte) AES key, got ${encoded.size} bytes"
            }
        }
    }

    override fun getOrCreateSecretKey(): SecretKey = secretKey

    companion object {
        private const val AES_256_KEY_BITS = 256
        private const val AES_256_KEY_BYTES = 32

        fun generateAes256Key(): SecretKey =
            KeyGenerator.getInstance("AES").apply { init(AES_256_KEY_BITS) }.generateKey()
    }
}

/**
 * Selects a JCA `AES/GCM/NoPadding` [Cipher] compatible with [key] and initializes it.
 *
 * Opaque hardware-backed keys (`key.encoded == null`, such as `AndroidKeyStoreSecretKey`) are routed
 * away from `"BC"` (BouncyCastle throws `NullPointerException` inside `BaseBlockCipher.engineInit`
 * when `getEncoded()` is `null`) toward `AndroidKeyStoreBCWorkaround` or another non-BC provider.
 */
internal fun initAesGcmCipher(mode: Int, key: SecretKey, spec: GCMParameterSpec? = null): Cipher {
    fun initOn(cipher: Cipher): Cipher {
        if (spec != null) {
            cipher.init(mode, key, spec)
        } else {
            cipher.init(mode, key)
        }
        return cipher
    }

    if (key.encoded != null) {
        return initOn(Cipher.getInstance("AES/GCM/NoPadding"))
    }

    Security.getProvider("AndroidKeyStoreBCWorkaround")?.let { keystoreProvider ->
        runCatching {
            initOn(Cipher.getInstance("AES/GCM/NoPadding", keystoreProvider))
        }.getOrNull()?.let { return it }
    }

    val candidates = (
        Security.getProviders("Cipher.AES/GCM/NoPadding").orEmpty().toList() +
            Security.getProviders("Cipher.AES").orEmpty().toList()
        ).distinct()
    for (provider in candidates) {
        val isBouncyCastle = provider.name.equals("BC", ignoreCase = true) ||
            provider.javaClass.name.contains("bouncycastle", ignoreCase = true)
        if (isBouncyCastle || provider.name == "AndroidKeyStoreBCWorkaround") continue
        runCatching {
            initOn(Cipher.getInstance("AES/GCM/NoPadding", provider))
        }.getOrNull()?.let { return it }
    }

    throw InvalidKeyException("No JCA provider supports opaque hardware AES/GCM SecretKey")
}

/**
 * AES-256-GCM cipher with mandatory Associated Authenticated Data (AAD) binding.
 * Wire format: `[version=0x01][ivLen][iv...][ciphertext + 16-byte GCM tag]`.
 */
class AesGcmSshVaultCipher(
    private val keyProvider: SecretKeyProvider
) : SshVaultCipher {

    override fun encrypt(plaintext: ByteArray, associatedData: ByteArray): ByteArray {
        val cipher = initAesGcmCipher(Cipher.ENCRYPT_MODE, keyProvider.getOrCreateSecretKey())
        val iv = cipher.iv
        require(iv != null && iv.size in MIN_IV_BYTES..MAX_IV_BYTES) {
            "Unexpected GCM IV length: ${iv?.size ?: 0}"
        }
        cipher.updateAAD(associatedData)
        val encrypted = cipher.doFinal(plaintext)
        val out = ByteArray(HEADER_BYTES + iv.size + encrypted.size)
        out[0] = FORMAT_VERSION_V1
        out[1] = iv.size.toByte()
        iv.copyInto(out, destinationOffset = HEADER_BYTES)
        encrypted.copyInto(out, destinationOffset = HEADER_BYTES + iv.size)
        return out
    }

    override fun decrypt(ciphertextBlob: ByteArray, associatedData: ByteArray): ByteArray {
        if (ciphertextBlob.size < HEADER_BYTES + MIN_IV_BYTES + GCM_TAG_BYTES) {
            throw AEADBadTagException("Truncated encrypted vault blob")
        }
        if (ciphertextBlob[0] != FORMAT_VERSION_V1) {
            throw AEADBadTagException("Unsupported encrypted vault blob version")
        }
        val ivLen = ciphertextBlob[1].toInt() and UNSIGNED_BYTE_MASK
        val payloadOffset = HEADER_BYTES + ivLen
        if (ivLen !in MIN_IV_BYTES..MAX_IV_BYTES || ciphertextBlob.size < payloadOffset + GCM_TAG_BYTES) {
            throw AEADBadTagException("Corrupted encrypted vault blob header")
        }
        val iv = ciphertextBlob.copyOfRange(HEADER_BYTES, payloadOffset)
        val cipher = initAesGcmCipher(
            mode = Cipher.DECRYPT_MODE,
            key = keyProvider.getOrCreateSecretKey(),
            spec = GCMParameterSpec(GCM_TAG_BITS, iv)
        )
        cipher.updateAAD(associatedData)
        return cipher.doFinal(ciphertextBlob, payloadOffset, ciphertextBlob.size - payloadOffset)
    }

    private companion object {
        private const val FORMAT_VERSION_V1: Byte = 0x01
        private const val HEADER_BYTES = 2
        private const val MIN_IV_BYTES = 12
        private const val MAX_IV_BYTES = 16
        private const val GCM_TAG_BITS = 128
        private const val GCM_TAG_BYTES = 16
        private const val UNSIGNED_BYTE_MASK = 0xFF
    }
}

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

@Serializable
data class SshVaultSnapshotInfo(
    val snapshotId: String,
    val reason: String,
    val createdAtMs: Long,
    val entryCount: Int
)

data class KnownHostsMergeResult(
    val totalLines: Int,
    val addedLines: Int
)

data class LegacyKnownHostsMigrationResult(
    val migrated: Boolean,
    val addedLines: Int,
    val deletedLegacyFile: Boolean
)

data class PrivateKeyImportResult(
    val metadata: SshVaultEntryMetadata,
    val deduplicated: Boolean
)

data class SshVaultBatchResult(
    val committedCount: Int,
    val removedCount: Int,
    val backupSnapshot: SshVaultSnapshotInfo? = null
)

sealed interface SshVaultBatchOp {
    data class Put(
        val logicalPath: String,
        val bytes: ByteArray,
        val kind: SshVaultEntryKind? = null
    ) : SshVaultBatchOp {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Put) return false
            return logicalPath == other.logicalPath &&
                kind == other.kind &&
                bytes.contentEquals(other.bytes)
        }

        override fun hashCode(): Int {
            var result = logicalPath.hashCode()
            result = 31 * result + bytes.contentHashCode()
            result = 31 * result + (kind?.hashCode() ?: 0)
            return result
        }
    }

    data class Remove(val logicalPath: String) : SshVaultBatchOp

    data class MergeKnownHosts(val incomingBytes: ByteArray) : SshVaultBatchOp {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is MergeKnownHosts) return false
            return incomingBytes.contentEquals(other.incomingBytes)
        }

        override fun hashCode(): Int = incomingBytes.contentHashCode()
    }
}

@Serializable
private data class VaultManifest(
    val version: Int = 1,
    val entries: List<SshVaultEntryMetadata> = emptyList()
)

@Serializable
private data class SnapshotManifest(
    val version: Int = 1,
    val info: SshVaultSnapshotInfo,
    val entries: List<SshVaultEntryMetadata> = emptyList()
)

private data class StagedEntry(
    val metadata: SshVaultEntryMetadata,
    val stagedFile: File
)

internal class KnownHostsMergePayload(
    val mergedBytes: ByteArray,
    val totalLines: Int,
    val addedLines: Int
)

/**
 * Full-ciphertext `.ssh` vault under `<filesDir>/ssh_vault/`.
 *
 * Every entry and manifest is encrypted with AES-256-GCM and bound via AEAD AAD to its
 * normalized logical path so ciphertext blobs cannot be swapped across entries or tampered with.
 */
class EncryptedSshStore(
    val vaultDir: File,
    internal val cipher: SshVaultCipher,
    private val clockMs: () -> Long = System::currentTimeMillis
) {
    val syncMutex: Mutex = Mutex()

    private val storeLock = ReentrantLock()
    private val blobsDir = File(vaultDir, BLOBS_DIR_NAME)
    private val stagingDir = File(vaultDir, STAGING_DIR_NAME)
    private val snapshotsDir = File(vaultDir, SNAPSHOTS_DIR_NAME)
    private val manifestFile = File(vaultDir, MANIFEST_FILE_NAME)

    internal var manifestCommitInterceptor: (() -> Unit)? = null
    internal var preCommitSyncHook: (() -> Unit)? = null

    init {
        cleanupStaleStaging()
    }

    fun listEntries(): List<SshVaultEntryMetadata> = storeLock.withLock {
        loadManifestLocked().entries.sortedBy { it.logicalPath }
    }

    fun listPrivateKeys(): List<SshVaultEntryMetadata> =
        listEntries().filter { it.kind == SshVaultEntryKind.PRIVATE_KEY }

    fun importPrivateKeyWithDedup(
        privateKeyBytes: ByteArray,
        preferredName: String? = null,
        fallbackSlug: String = "key",
        publicKeyAuthorizedLine: String? = null
    ): PrivateKeyImportResult {
        val normalized = normalizePrivateKeyPemBytes(privateKeyBytes)
        require(normalized.isNotEmpty()) { "Private key must not be blank" }
        val rawSha = sha256Hex(privateKeyBytes)
        val normSha = sha256Hex(normalized)
        return try {
            storeLock.withLock {
                val manifest = loadManifestLocked()
                val existingMatch = findMatchingPrivateKeyLocked(manifest, rawSha, normSha, normalized)
                if (existingMatch != null) {
                    writePublicKeyIfMissingLocked(existingMatch.logicalPath, publicKeyAuthorizedLine)
                    return@withLock PrivateKeyImportResult(metadata = existingMatch, deduplicated = true)
                }
                val existingPaths = manifest.entries.mapTo(HashSet()) { it.logicalPath }
                val targetPath = resolveNonCollidingPrivateKeyPath(preferredName, fallbackSlug, normSha, existingPaths)
                val created = putBytesInternalLocked(manifest, targetPath, normalized, SshVaultEntryKind.PRIVATE_KEY)
                writePublicKeyIfMissingLocked(targetPath, publicKeyAuthorizedLine)
                PrivateKeyImportResult(metadata = created, deduplicated = false)
            }
        } finally {
            normalized.fill(0)
        }
    }

    fun <T> withStoreLock(block: () -> T): T = storeLock.withLock(block)

    fun getMetadata(logicalPath: String): SshVaultEntryMetadata? {
        val normalized = validateLogicalPath(logicalPath)
        return storeLock.withLock {
            loadManifestLocked().entries.firstOrNull { it.logicalPath == normalized }
        }
    }

    fun exists(logicalPath: String): Boolean = getMetadata(logicalPath) != null

    fun readBytes(logicalPath: String): ByteArray? {
        val normalized = validateLogicalPath(logicalPath)
        return storeLock.withLock {
            readBytesLocked(normalized, loadManifestLocked())
        }
    }

    fun <T> useBytes(logicalPath: String, block: (ByteArray) -> T): T {
        val plain = readBytes(logicalPath)
            ?: throw FileNotFoundException("Entry not found in SSH vault: $logicalPath")
        return try {
            block(plain)
        } finally {
            plain.fill(0)
        }
    }

    fun <T> useBytesOrNull(logicalPath: String, block: (ByteArray) -> T): T? {
        val plain = readBytes(logicalPath) ?: return null
        return try {
            block(plain)
        } finally {
            plain.fill(0)
        }
    }

    fun <T> withDecryptedBytes(logicalPath: String, block: (ByteArray) -> T): T = useBytes(logicalPath, block)

    fun <T> withDecryptedBytesOrNull(logicalPath: String, block: (ByteArray) -> T): T? =
        useBytesOrNull(logicalPath, block)

    fun putBytes(
        logicalPath: String,
        plaintext: ByteArray,
        kind: SshVaultEntryKind = classifyVaultEntryKind(validateLogicalPath(logicalPath), plaintext)
    ): SshVaultEntryMetadata {
        val normalized = validateLogicalPath(logicalPath)
        val blobName = newBlobName()
        val metadata = buildMetadata(normalized, blobName, plaintext, kind, clockMs())
        val encryptedBlob = cipher.encrypt(plaintext, normalized.toByteArray(Charsets.UTF_8))

        return storeLock.withLock {
            ensureVaultDirsLocked()
            val targetBlobFile = File(blobsDir, blobName)
            writeBytesAtomically(targetBlobFile, encryptedBlob)
            val currentManifest = loadManifestLocked()
            val previous = currentManifest.entries.firstOrNull { it.logicalPath == normalized }
            val updatedEntries = currentManifest.entries.filterNot { it.logicalPath == normalized } + metadata
            try {
                saveManifestLocked(currentManifest.copy(entries = updatedEntries.sortedBy { it.logicalPath }))
            } catch (e: Throwable) {
                targetBlobFile.delete()
                throw e
            }
            if (previous != null && previous.blobName != blobName) {
                File(blobsDir, previous.blobName).delete()
            }
            metadata
        }
    }

    fun removeEntry(logicalPath: String): Boolean {
        val normalized = validateLogicalPath(logicalPath)
        return storeLock.withLock {
            val current = loadManifestLocked()
            val existing = current.entries.firstOrNull { it.logicalPath == normalized } ?: return@withLock false
            val remaining = current.entries.filterNot { it.logicalPath == normalized }
            saveManifestLocked(current.copy(entries = remaining))
            File(blobsDir, existing.blobName).delete()
            true
        }
    }

    fun clearAll(): Int = storeLock.withLock {
        val current = loadManifestLocked()
        val count = current.entries.size
        if (count == 0 && !manifestFile.exists()) return@withLock 0
        saveManifestLocked(VaultManifest())
        current.entries.forEach { File(blobsDir, it.blobName).delete() }
        count
    }

    fun appendOrMergeKnownHosts(incomingBytes: ByteArray): KnownHostsMergeResult = storeLock.withLock {
        val manifest = loadManifestLocked()
        val existingBytes = readBytesLocked(KNOWN_HOSTS_PATH, manifest)
        var mergePayload: KnownHostsMergePayload? = null
        try {
            mergePayload = mergeKnownHostsBytes(existingBytes, incomingBytes)
            val shouldWrite = existingBytes == null && mergePayload.mergedBytes.isNotEmpty() ||
                mergePayload.addedLines > 0
            if (shouldWrite) {
                putBytesInternalLocked(
                    manifest = manifest,
                    logicalPath = KNOWN_HOSTS_PATH,
                    plaintext = mergePayload.mergedBytes,
                    kind = SshVaultEntryKind.KNOWN_HOSTS
                )
            }
            KnownHostsMergeResult(totalLines = mergePayload.totalLines, addedLines = mergePayload.addedLines)
        } finally {
            existingBytes?.fill(0)
            mergePayload?.mergedBytes?.fill(0)
        }
    }

    fun migrateLegacyKnownHosts(legacyPlaintextFile: File): LegacyKnownHostsMigrationResult = storeLock.withLock {
        if (!legacyPlaintextFile.exists()) {
            return@withLock LegacyKnownHostsMigrationResult(
                migrated = false,
                addedLines = 0,
                deletedLegacyFile = false
            )
        }
        require(legacyPlaintextFile.isFile) { "Legacy known_hosts path is not a regular file" }
        val legacyBytes = legacyPlaintextFile.readBytes()
        val manifest = loadManifestLocked()
        val existingBytes = readBytesLocked(KNOWN_HOSTS_PATH, manifest)
        var mergePayload: KnownHostsMergePayload? = null
        try {
            mergePayload = mergeKnownHostsBytes(existingBytes, legacyBytes)
            if (mergePayload.addedLines > 0) {
                putBytesInternalLocked(
                    manifest = manifest,
                    logicalPath = KNOWN_HOSTS_PATH,
                    plaintext = mergePayload.mergedBytes,
                    kind = SshVaultEntryKind.KNOWN_HOSTS
                )
            }
            val deleted = securelyDeletePlaintextFile(legacyPlaintextFile)
            LegacyKnownHostsMigrationResult(
                migrated = true,
                addedLines = mergePayload.addedLines,
                deletedLegacyFile = deleted
            )
        } finally {
            legacyBytes.fill(0)
            existingBytes?.fill(0)
            mergePayload?.mergedBytes?.fill(0)
        }
    }

    fun createBackupSnapshot(reason: String = "manual"): SshVaultSnapshotInfo = storeLock.withLock {
        val manifest = loadManifestLocked()
        createBackupSnapshotLocked(manifest, reason)
    }

    fun listBackupSnapshots(): List<SshVaultSnapshotInfo> = storeLock.withLock {
        if (!snapshotsDir.isDirectory) return@withLock emptyList()
        val dirs = snapshotsDir.listFiles()?.filter { it.isDirectory }.orEmpty()
        dirs.mapNotNull { dir ->
            val snapFile = File(dir, SNAPSHOT_MANIFEST_FILE_NAME)
            if (!snapFile.isFile) return@mapNotNull null
            readSnapshotManifest(dir.name, snapFile).info
        }.sortedByDescending { it.createdAtMs }
    }

    fun restoreBackupSnapshot(snapshotId: String): Int {
        val validId = validateSnapshotId(snapshotId)
        return storeLock.withLock {
            val snapDir = File(snapshotsDir, validId)
            val snapFile = File(snapDir, SNAPSHOT_MANIFEST_FILE_NAME)
            if (!snapFile.isFile) throw FileNotFoundException("Backup snapshot not found: $validId")
            val snapManifest = readSnapshotManifest(validId, snapFile)
            val snapBlobsDir = File(snapDir, BLOBS_DIR_NAME)

            ensureVaultDirsLocked()
            val currentManifest = loadManifestLocked()
            val copiedBlobFiles = mutableListOf<File>()
            val restoredEntries = mutableListOf<SshVaultEntryMetadata>()
            try {
                for (entry in snapManifest.entries) {
                    val srcBlob = File(snapBlobsDir, entry.blobName)
                    if (!srcBlob.isFile) {
                        throw IOException("Missing snapshot blob for ${entry.logicalPath}")
                    }
                    val newBlob = newBlobName()
                    val dstBlob = File(blobsDir, newBlob)
                    writeBytesAtomically(dstBlob, srcBlob.readBytes())
                    copiedBlobFiles.add(dstBlob)
                    restoredEntries.add(entry.copy(blobName = newBlob))
                }
                saveManifestLocked(VaultManifest(entries = restoredEntries.sortedBy { it.logicalPath }))
            } catch (e: Throwable) {
                copiedBlobFiles.forEach { it.delete() }
                throw e
            }
            val newBlobNames = restoredEntries.map { it.blobName }.toSet()
            currentManifest.entries
                .filterNot { it.blobName in newBlobNames }
                .forEach { File(blobsDir, it.blobName).delete() }
            restoredEntries.size
        }
    }

    fun deleteBackupSnapshot(snapshotId: String): Boolean {
        val validId = validateSnapshotId(snapshotId)
        return storeLock.withLock {
            val snapDir = File(snapshotsDir, validId)
            if (!snapDir.exists()) false else snapDir.deleteRecursively()
        }
    }

    fun openStagingTransaction(): SshVaultStagingTransaction {
        val txId = UUID.randomUUID().toString()
        val txDir = File(stagingDir, txId)
        storeLock.withLock {
            if (!txDir.mkdirs() && !txDir.isDirectory) {
                throw IOException("Unable to create staging directory: ${txDir.absolutePath}")
            }
        }
        return SshVaultStagingTransaction(txDir)
    }

    fun <T> runStagingTransaction(block: (SshVaultStagingTransaction) -> T): T {
        val tx = openStagingTransaction()
        try {
            return block(tx)
        } catch (e: Throwable) {
            tx.rollback()
            throw e
        } finally {
            if (!tx.isFinished) {
                tx.rollback()
            }
        }
    }

    fun commitBatch(
        operations: List<SshVaultBatchOp>,
        createBackupBeforeOverwrite: Boolean = false,
        replaceAll: Boolean = false
    ): SshVaultBatchResult = runStagingTransaction { tx ->
        for (op in operations) {
            when (op) {
                is SshVaultBatchOp.Put -> {
                    val kind = op.kind ?: classifyVaultEntryKind(
                        validateLogicalPath(op.logicalPath),
                        op.bytes
                    )
                    tx.stagePut(op.logicalPath, op.bytes, kind)
                }
                is SshVaultBatchOp.Remove -> tx.stageRemove(op.logicalPath)
                is SshVaultBatchOp.MergeKnownHosts -> tx.stageMergeKnownHosts(op.incomingBytes)
            }
        }
        tx.commit(
            createBackupBeforeOverwrite = createBackupBeforeOverwrite,
            replaceAll = replaceAll
        )
    }

    inner class SshVaultStagingTransaction internal constructor(
        private val txDir: File
    ) {
        private val pendingPuts = linkedMapOf<String, StagedEntry>()
        private val pendingRemovals = linkedSetOf<String>()
        internal var isFinished: Boolean = false
            private set

        fun stagePut(
            logicalPath: String,
            plaintext: ByteArray,
            kind: SshVaultEntryKind = classifyVaultEntryKind(validateLogicalPath(logicalPath), plaintext)
        ): SshVaultEntryMetadata {
            check(!isFinished) { "Staging transaction is already finished" }
            val normalized = validateLogicalPath(logicalPath)
            val blobName = newBlobName()
            val stagedFile = File(txDir, blobName)
            val metadata = buildMetadata(normalized, blobName, plaintext, kind, clockMs())
            val ciphertext = cipher.encrypt(plaintext, normalized.toByteArray(Charsets.UTF_8))
            writeBytesAtomically(stagedFile, ciphertext)
            pendingRemovals.remove(normalized)
            pendingPuts.put(normalized, StagedEntry(metadata, stagedFile))?.stagedFile?.delete()
            return metadata
        }

        fun stageRemove(logicalPath: String) {
            check(!isFinished) { "Staging transaction is already finished" }
            val normalized = validateLogicalPath(logicalPath)
            pendingPuts.remove(normalized)?.stagedFile?.delete()
            pendingRemovals.add(normalized)
        }

        fun unstagePut(logicalPath: String): Boolean {
            check(!isFinished) { "Staging transaction is already finished" }
            val normalized = validateLogicalPath(logicalPath)
            val removed = pendingPuts.remove(normalized) ?: return false
            removed.stagedFile.delete()
            return true
        }

        fun listStagedPaths(): List<String> = pendingPuts.keys.toList()

        fun <T> useStagedBytesOrNull(logicalPath: String, block: (ByteArray) -> T): T? {
            check(!isFinished) { "Staging transaction is already finished" }
            val normalized = validateLogicalPath(logicalPath)
            val staged = pendingPuts[normalized] ?: return null
            val plain = cipher.decrypt(
                staged.stagedFile.readBytes(),
                normalized.toByteArray(Charsets.UTF_8)
            )
            return try {
                block(plain)
            } finally {
                plain.fill(0)
            }
        }

        fun stageMergeKnownHosts(incomingBytes: ByteArray): KnownHostsMergeResult {
            check(!isFinished) { "Staging transaction is already finished" }
            val existingStaged = pendingPuts[KNOWN_HOSTS_PATH]
            val baseBytes = if (existingStaged != null) {
                cipher.decrypt(existingStaged.stagedFile.readBytes(), KNOWN_HOSTS_PATH.toByteArray(Charsets.UTF_8))
            } else {
                readBytes(KNOWN_HOSTS_PATH)
            }
            var mergePayload: KnownHostsMergePayload? = null
            try {
                mergePayload = mergeKnownHostsBytes(baseBytes, incomingBytes)
                if (mergePayload.mergedBytes.isNotEmpty() || existingStaged != null) {
                    stagePut(KNOWN_HOSTS_PATH, mergePayload.mergedBytes, SshVaultEntryKind.KNOWN_HOSTS)
                }
                return KnownHostsMergeResult(
                    totalLines = mergePayload.totalLines,
                    addedLines = mergePayload.addedLines
                )
            } finally {
                baseBytes?.fill(0)
                mergePayload?.mergedBytes?.fill(0)
            }
        }

        fun commit(createBackupBeforeOverwrite: Boolean = false, replaceAll: Boolean = false): SshVaultBatchResult {
            return storeLock.withLock {
                check(!isFinished) { "Staging transaction is already finished" }
                ensureVaultDirsLocked()
                val currentManifest = loadManifestLocked()
                val snapshot = if (createBackupBeforeOverwrite && currentManifest.entries.isNotEmpty()) {
                    createBackupSnapshotLocked(currentManifest, reason = "pre-sync")
                } else {
                    null
                }
                val nextEntries = buildNextManifestEntries(currentManifest.entries, replaceAll)
                val movedBlobs = mutableListOf<File>()
                try {
                    for (staged in pendingPuts.values) {
                        val dest = File(blobsDir, staged.metadata.blobName)
                        moveFileAtomically(staged.stagedFile, dest)
                        movedBlobs.add(dest)
                    }
                    saveManifestLocked(VaultManifest(entries = nextEntries.sortedBy { it.logicalPath }))
                } catch (e: Throwable) {
                    movedBlobs.forEach { it.delete() }
                    txDir.deleteRecursively()
                    isFinished = true
                    throw e
                }

                val retainedBlobs = nextEntries.map { it.blobName }.toSet()
                currentManifest.entries
                    .filterNot { it.blobName in retainedBlobs }
                    .forEach { File(blobsDir, it.blobName).delete() }
                txDir.deleteRecursively()
                isFinished = true

                val removedCount = if (replaceAll) {
                    currentManifest.entries.count { it.logicalPath !in pendingPuts.keys }
                } else {
                    pendingRemovals.count { path -> currentManifest.entries.any { it.logicalPath == path } }
                }
                SshVaultBatchResult(
                    committedCount = pendingPuts.size,
                    removedCount = removedCount,
                    backupSnapshot = snapshot
                )
            }
        }

        fun rollback() {
            if (!isFinished) {
                txDir.deleteRecursively()
                isFinished = true
            }
        }

        private fun buildNextManifestEntries(
            existing: List<SshVaultEntryMetadata>,
            replaceAll: Boolean
        ): List<SshVaultEntryMetadata> {
            val baseMap = if (replaceAll) {
                linkedMapOf()
            } else {
                existing.associateByTo(linkedMapOf()) { it.logicalPath }
            }
            pendingRemovals.forEach { baseMap.remove(it) }
            pendingPuts.forEach { (path, staged) -> baseMap[path] = staged.metadata }
            return baseMap.values.toList()
        }
    }

    private fun cleanupStaleStaging() {
        storeLock.withLock {
            if (stagingDir.isDirectory) {
                stagingDir.listFiles()?.forEach { it.deleteRecursively() }
            }
        }
    }

    private fun ensureVaultDirsLocked() {
        if (!vaultDir.isDirectory && !vaultDir.mkdirs()) {
            throw IOException("Failed to create vault dir: ${vaultDir.absolutePath}")
        }
        if (!blobsDir.isDirectory && !blobsDir.mkdirs()) {
            throw IOException("Failed to create blobs dir: ${blobsDir.absolutePath}")
        }
    }

    private fun findMatchingPrivateKeyLocked(
        manifest: VaultManifest,
        rawSha: String,
        normSha: String,
        normalizedTarget: ByteArray
    ): SshVaultEntryMetadata? {
        val keys = manifest.entries.filter { it.kind == SshVaultEntryKind.PRIVATE_KEY }
        val fastMatch = keys.firstOrNull { it.sha256Hex == rawSha || it.sha256Hex == normSha }
        if (fastMatch != null) return fastMatch
        return keys.firstOrNull { entry ->
            matchesNormalizedPrivateKeyLocked(entry.logicalPath, manifest, normalizedTarget)
        }
    }

    private fun matchesNormalizedPrivateKeyLocked(
        logicalPath: String,
        manifest: VaultManifest,
        normalizedTarget: ByteArray
    ): Boolean {
        val existing = runCatching { readBytesLocked(logicalPath, manifest) }.getOrNull() ?: return false
        var existingNorm: ByteArray? = null
        return try {
            existingNorm = normalizePrivateKeyPemBytes(existing)
            existingNorm.contentEquals(normalizedTarget)
        } finally {
            existing.fill(0)
            existingNorm?.fill(0)
        }
    }

    private fun writePublicKeyIfMissingLocked(keyLogicalPath: String, publicKeyAuthorizedLine: String?) {
        if (publicKeyAuthorizedLine.isNullOrBlank()) return
        val pubPath = "$keyLogicalPath.pub"
        val current = loadManifestLocked()
        if (current.entries.any { it.logicalPath == pubPath }) return
        val pubBytes = "${publicKeyAuthorizedLine.trim()}\n".toByteArray(Charsets.UTF_8)
        try {
            putBytesInternalLocked(current, pubPath, pubBytes, SshVaultEntryKind.PUBLIC_KEY)
        } finally {
            pubBytes.fill(0)
        }
    }

    private fun readBytesLocked(normalizedPath: String, manifest: VaultManifest): ByteArray? {
        val entry = manifest.entries.firstOrNull { it.logicalPath == normalizedPath } ?: return null
        val blobFile = File(blobsDir, entry.blobName)
        if (!blobFile.isFile) {
            throw IOException("Missing ciphertext blob for $normalizedPath")
        }
        return cipher.decrypt(blobFile.readBytes(), normalizedPath.toByteArray(Charsets.UTF_8))
    }

    private fun putBytesInternalLocked(
        manifest: VaultManifest,
        logicalPath: String,
        plaintext: ByteArray,
        kind: SshVaultEntryKind
    ): SshVaultEntryMetadata {
        ensureVaultDirsLocked()
        val blobName = newBlobName()
        val metadata = buildMetadata(logicalPath, blobName, plaintext, kind, clockMs())
        val encrypted = cipher.encrypt(plaintext, logicalPath.toByteArray(Charsets.UTF_8))
        val targetFile = File(blobsDir, blobName)
        writeBytesAtomically(targetFile, encrypted)
        val previous = manifest.entries.firstOrNull { it.logicalPath == logicalPath }
        val updatedEntries = manifest.entries.filterNot { it.logicalPath == logicalPath } + metadata
        try {
            saveManifestLocked(manifest.copy(entries = updatedEntries.sortedBy { it.logicalPath }))
        } catch (e: Throwable) {
            targetFile.delete()
            throw e
        }
        if (previous != null && previous.blobName != blobName) {
            File(blobsDir, previous.blobName).delete()
        }
        return metadata
    }

    private fun loadManifestLocked(): VaultManifest {
        if (!manifestFile.isFile) return VaultManifest()
        val decrypted = cipher.decrypt(manifestFile.readBytes(), MANIFEST_AAD)
        return try {
            val raw = decrypted.toString(Charsets.UTF_8)
            json.decodeFromString<VaultManifest>(raw)
        } finally {
            decrypted.fill(0)
        }
    }

    private fun saveManifestLocked(manifest: VaultManifest) {
        ensureVaultDirsLocked()
        val plain = json.encodeToString(manifest).toByteArray(Charsets.UTF_8)
        val encrypted = try {
            cipher.encrypt(plain, MANIFEST_AAD)
        } finally {
            plain.fill(0)
        }
        val tmpFile = File(vaultDir, "$MANIFEST_FILE_NAME.tmp")
        writeBytesAtomically(tmpFile, encrypted)
        try {
            manifestCommitInterceptor?.invoke()
            moveFileAtomically(tmpFile, manifestFile)
        } catch (e: Throwable) {
            tmpFile.delete()
            throw e
        }
    }

    private fun createBackupSnapshotLocked(manifest: VaultManifest, reason: String): SshVaultSnapshotInfo {
        val now = clockMs()
        val snapshotId = "${now}_${UUID.randomUUID().toString().take(8)}"
        val snapDir = File(snapshotsDir, snapshotId)
        val snapBlobsDir = File(snapDir, BLOBS_DIR_NAME)
        if (!snapBlobsDir.mkdirs() && !snapBlobsDir.isDirectory) {
            throw IOException("Unable to create snapshot dir: ${snapDir.absolutePath}")
        }
        val copiedEntries = mutableListOf<SshVaultEntryMetadata>()
        try {
            for (entry in manifest.entries) {
                val src = File(blobsDir, entry.blobName)
                if (!src.isFile) {
                    throw IOException("Missing vault blob during backup: ${entry.logicalPath}")
                }
                val dst = File(snapBlobsDir, entry.blobName)
                writeBytesAtomically(dst, src.readBytes())
                copiedEntries.add(entry)
            }
            val info = SshVaultSnapshotInfo(
                snapshotId = snapshotId,
                reason = reason,
                createdAtMs = now,
                entryCount = copiedEntries.size
            )
            val snapManifest = SnapshotManifest(info = info, entries = copiedEntries)
            val snapPlain = json.encodeToString(snapManifest).toByteArray(Charsets.UTF_8)
            val snapEncrypted = try {
                cipher.encrypt(snapPlain, snapshotAad(snapshotId))
            } finally {
                snapPlain.fill(0)
            }
            writeBytesAtomically(File(snapDir, SNAPSHOT_MANIFEST_FILE_NAME), snapEncrypted)
            return info
        } catch (e: Throwable) {
            snapDir.deleteRecursively()
            throw e
        }
    }

    private fun readSnapshotManifest(snapshotId: String, snapFile: File): SnapshotManifest {
        val decrypted = cipher.decrypt(snapFile.readBytes(), snapshotAad(snapshotId))
        return try {
            json.decodeFromString<SnapshotManifest>(decrypted.toString(Charsets.UTF_8))
        } finally {
            decrypted.fill(0)
        }
    }

    private fun newBlobName(): String = "${UUID.randomUUID()}.enc"

    companion object {
        const val DEFAULT_KEYSTORE_ALIAS = "dev.duoshell.app.ssh_vault.v1"
        const val DEFAULT_VAULT_DIR_NAME = "ssh_vault"
        const val KNOWN_HOSTS_PATH = "known_hosts"
        const val DEFAULT_CONFIG_PATH = "config"

        private const val BLOBS_DIR_NAME = "blobs"
        private const val STAGING_DIR_NAME = "staging"
        private const val SNAPSHOTS_DIR_NAME = "snapshots"
        private const val MANIFEST_FILE_NAME = "manifest.enc"
        private const val SNAPSHOT_MANIFEST_FILE_NAME = "snapshot.enc"
        private const val MAX_LOGICAL_PATH_LENGTH = 512
        private const val MAX_PATH_SEGMENTS = 16

        private val MANIFEST_AAD = "__duoshell_ssh_vault_manifest_v1__".toByteArray(Charsets.UTF_8)
        private val SNAPSHOT_ID_REGEX = Regex("^[A-Za-z0-9_-]{1,96}$")
        private val json = Json { ignoreUnknownKeys = true }

        fun open(
            context: Context,
            keystoreAlias: String = DEFAULT_KEYSTORE_ALIAS,
            clockMs: () -> Long = System::currentTimeMillis
        ): EncryptedSshStore {
            val baseContext = context.applicationContext ?: context
            val vaultDir = File(baseContext.filesDir, DEFAULT_VAULT_DIR_NAME)
            val cipher = AesGcmSshVaultCipher(AndroidKeystoreSecretKeyProvider(keystoreAlias))
            return EncryptedSshStore(vaultDir = vaultDir, cipher = cipher, clockMs = clockMs)
        }

        fun validateLogicalPath(rawPath: String): String {
            require(rawPath.isNotEmpty() && rawPath.isNotBlank()) { "Vault entry path must not be blank" }
            require(rawPath.trim() == rawPath) { "Vault entry path must not have leading/trailing whitespace" }
            require(rawPath.length <= MAX_LOGICAL_PATH_LENGTH) { "Vault entry path exceeds max length" }
            require(!rawPath.contains('\\')) { "Vault entry path must not contain backslashes" }
            require(!rawPath.startsWith('/')) { "Vault entry path must be relative (no leading '/')" }
            require(!rawPath.endsWith('/')) { "Vault entry path must not end with '/'" }
            for (ch in rawPath) {
                require(!ch.isISOControl() && ch.code >= 0x20 && ch.code != 0x7F) {
                    "Vault entry path must not contain control characters"
                }
            }
            val segments = rawPath.split('/')
            require(segments.size <= MAX_PATH_SEGMENTS) { "Vault entry path nesting depth exceeded" }
            for (segment in segments) {
                require(segment.isNotEmpty() && segment != "." && segment != "..") {
                    "Vault entry path contains illegal segment '$segment'"
                }
            }
            return rawPath
        }

        /**
         * Normalizes user/config SSH asset references (such as `~/.ssh/id_ed25519`, `.ssh/config`,
         * or `./config.d/work.conf`) into a validated vault-relative logical path.
         * Returns `null` if the path points outside `.ssh` (e.g. `/etc/passwd`, `~/other`, `..`).
         */
        fun normalizeSshReferencePath(rawPath: String): String? {
            var trimmed = rawPath.trim()
            if (trimmed.isEmpty() || trimmed.contains('\\')) return null
            trimmed = stripSshRootPrefixes(trimmed)
            while (trimmed.startsWith("./")) {
                trimmed = trimmed.removePrefix("./")
            }
            if (trimmed.startsWith("~") || trimmed.startsWith("/")) return null
            return runCatching { validateLogicalPath(trimmed) }.getOrNull()
        }

        fun classifyVaultEntryKind(logicalPath: String, content: ByteArray? = null): SshVaultEntryKind = when {
            logicalPath == DEFAULT_CONFIG_PATH ||
                logicalPath.startsWith("config.d/") ||
                logicalPath.endsWith(".conf") -> SshVaultEntryKind.CONFIG
            logicalPath == KNOWN_HOSTS_PATH || logicalPath == "known_hosts.old" ->
                SshVaultEntryKind.KNOWN_HOSTS
            logicalPath == "authorized_keys" || logicalPath == "authorized_keys2" ->
                SshVaultEntryKind.AUTHORIZED_KEYS
            logicalPath.endsWith(".pub") -> SshVaultEntryKind.PUBLIC_KEY
            isPrivateKeyCandidate(logicalPath, content) -> SshVaultEntryKind.PRIVATE_KEY
            else -> SshVaultEntryKind.OTHER
        }

        private fun stripSshRootPrefixes(value: String): String {
            val prefixes = listOf("~/.ssh/", "\$HOME/.ssh/", "\${HOME}/.ssh/", ".ssh/")
            for (prefix in prefixes) {
                if (value.startsWith(prefix)) {
                    return value.removePrefix(prefix)
                }
            }
            return value
        }

        private fun isPrivateKeyCandidate(logicalPath: String, content: ByteArray?): Boolean {
            val baseName = logicalPath.substringAfterLast('/')
            if (baseName.startsWith("id_") && !baseName.endsWith(".pub")) return true
            if (baseName.endsWith(".pem") || baseName.endsWith(".key")) return true
            if (content == null || content.isEmpty()) return false
            val headerProbe = content.copyOfRange(0, minOf(content.size, 128)).toString(Charsets.US_ASCII)
            return headerProbe.contains("PRIVATE KEY")
        }

        private fun validateSnapshotId(snapshotId: String): String {
            require(SNAPSHOT_ID_REGEX.matches(snapshotId)) { "Invalid snapshot ID: $snapshotId" }
            return snapshotId
        }

        private fun snapshotAad(snapshotId: String): ByteArray =
            "__duoshell_ssh_vault_snapshot_v1__/$snapshotId".toByteArray(Charsets.UTF_8)
    }
}

internal fun mergeKnownHostsBytes(existingBytes: ByteArray?, incomingBytes: ByteArray): KnownHostsMergePayload {
    val lines = mutableListOf<String>()
    val seen = linkedSetOf<String>()

    fun collectLines(bytes: ByteArray?): Int {
        if (bytes == null || bytes.isEmpty()) return 0
        var added = 0
        val text = bytes.toString(Charsets.UTF_8)
        for (rawLine in text.split('\n')) {
            val line = rawLine.trimEnd('\r')
            if (line.isBlank()) continue
            if (seen.add(line)) {
                lines.add(line)
                added++
            }
        }
        return added
    }

    collectLines(existingBytes)
    val added = collectLines(incomingBytes)
    val mergedText = if (lines.isEmpty()) "" else lines.joinToString("\n") + "\n"
    return KnownHostsMergePayload(
        mergedBytes = mergedText.toByteArray(Charsets.UTF_8),
        totalLines = lines.size,
        addedLines = added
    )
}

private fun buildMetadata(
    logicalPath: String,
    blobName: String,
    plaintext: ByteArray,
    kind: SshVaultEntryKind,
    updatedAtMs: Long
): SshVaultEntryMetadata = SshVaultEntryMetadata(
    logicalPath = logicalPath,
    blobName = blobName,
    sha256Hex = sha256Hex(plaintext),
    kind = kind,
    updatedAtMs = updatedAtMs,
    sizeBytes = plaintext.size.toLong()
)

private fun sha256Hex(bytes: ByteArray): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
    val chars = CharArray(digest.size * 2)
    val hex = "0123456789abcdef"
    for (i in digest.indices) {
        val v = digest[i].toInt() and 0xFF
        chars[i * 2] = hex[v ushr 4]
        chars[i * 2 + 1] = hex[v and 0x0F]
    }
    return String(chars)
}

private fun writeBytesAtomically(target: File, bytes: ByteArray) {
    val parent = target.parentFile
    if (parent != null && !parent.isDirectory && !parent.mkdirs()) {
        throw IOException("Unable to create parent directory: ${parent.absolutePath}")
    }
    val tmp = File(parent, ".${target.name}.${UUID.randomUUID()}.tmp")
    try {
        FileOutputStream(tmp).use { fos ->
            fos.write(bytes)
            fos.fd.sync()
        }
        moveFileAtomically(tmp, target)
    } catch (e: Throwable) {
        tmp.delete()
        throw e
    }
}

private fun moveFileAtomically(source: File, target: File) {
    try {
        Files.move(
            source.toPath(),
            target.toPath(),
            StandardCopyOption.REPLACE_EXISTING,
            StandardCopyOption.ATOMIC_MOVE
        )
    } catch (_: AtomicMoveNotSupportedException) {
        Files.move(
            source.toPath(),
            target.toPath(),
            StandardCopyOption.REPLACE_EXISTING
        )
    }
}

private fun securelyDeletePlaintextFile(file: File): Boolean {
    if (!file.exists()) return true
    runCatching {
        val len = file.length().coerceIn(0L, 4L * 1024L * 1024L).toInt()
        if (len > 0) {
            FileOutputStream(file).use { fos ->
                fos.write(ByteArray(len))
                fos.fd.sync()
            }
        }
    }
    return file.delete()
}

internal fun normalizePrivateKeyPemBytes(rawBytes: ByteArray): ByteArray {
    var start = 0
    var end = rawBytes.size
    while (start < end && isAsciiPemWhitespace(rawBytes[start])) start++
    while (end > start && isAsciiPemWhitespace(rawBytes[end - 1])) end--
    if (start >= end) return ByteArray(0)
    val scratch = ByteArray(end - start)
    return try {
        val outLen = copyNormalizedLineEndings(rawBytes, start, end, scratch)
        scratch.copyOf(outLen)
    } finally {
        scratch.fill(0)
    }
}

private fun copyNormalizedLineEndings(rawBytes: ByteArray, start: Int, end: Int, scratch: ByteArray): Int {
    var outLen = 0
    var i = start
    while (i < end) {
        val b = rawBytes[i]
        if (b == '\r'.code.toByte()) {
            scratch[outLen++] = '\n'.code.toByte()
            if (i + 1 < end && rawBytes[i + 1] == '\n'.code.toByte()) i++
        } else {
            scratch[outLen++] = b
        }
        i++
    }
    return outLen
}

private fun isAsciiPemWhitespace(b: Byte): Boolean =
    b == ' '.code.toByte() || b == '\t'.code.toByte() || b == '\n'.code.toByte() || b == '\r'.code.toByte()

private fun resolveNonCollidingPrivateKeyPath(
    preferredName: String?,
    fallbackSlug: String,
    sha256Hex: String,
    existingPaths: Set<String>
): String {
    val shortHash = sha256Hex.take(8)
    val baseCandidate = buildBasePrivateKeyPath(preferredName, fallbackSlug, shortHash)
    if (baseCandidate !in existingPaths) return baseCandidate

    val hashedCandidate = insertSuffixBeforeExtension(baseCandidate, "_$shortHash")
    if (hashedCandidate !in existingPaths) return hashedCandidate

    var idx = 2
    while (true) {
        val numbered = insertSuffixBeforeExtension(baseCandidate, "_${shortHash}_$idx")
        if (numbered !in existingPaths) return numbered
        idx++
    }
}

private fun buildBasePrivateKeyPath(preferredName: String?, fallbackSlug: String, shortHash: String): String {
    val rawPref = preferredName?.trim().orEmpty()
    if (rawPref.isEmpty()) {
        return "keys/${sanitizeKeySlug(fallbackSlug)}_$shortHash.key"
    }
    val normalized = EncryptedSshStore.normalizeSshReferencePath(rawPref)
    if (normalized != null && isPrivateKeyLogicalName(normalized)) {
        return normalized
    }
    return "keys/${sanitizeKeySlug(rawPref)}.key"
}

private fun isPrivateKeyLogicalName(logicalPath: String): Boolean {
    val baseName = logicalPath.substringAfterLast('/')
    return (baseName.startsWith("id_") && !baseName.endsWith(".pub")) ||
        baseName.endsWith(".pem") ||
        baseName.endsWith(".key")
}

private fun insertSuffixBeforeExtension(path: String, suffix: String): String {
    val slashIdx = path.lastIndexOf('/')
    val dotIdx = path.lastIndexOf('.')
    return if (dotIdx > slashIdx + 1) {
        path.substring(0, dotIdx) + suffix + path.substring(dotIdx)
    } else {
        path + suffix
    }
}

private fun sanitizeKeySlug(raw: String): String {
    val cleaned = raw.trim()
        .replace(Regex("[^A-Za-z0-9._-]+"), "_")
        .trim('_', '.')
        .take(48)
        .trim('_', '.')
    return cleaned.ifEmpty { "key" }
}
