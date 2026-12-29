/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import android.content.ContextWrapper
import android.content.SharedPreferences
import java.io.File
import java.io.IOException
import java.security.InvalidKeyException
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKey
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EncryptedSshStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun newStore(clock: () -> Long = { 1_700_000_000_000L }): EncryptedSshStore {
        val vaultDir = File(tempFolder.root, "ssh_vault")
        val cipher = AesGcmSshVaultCipher(InMemorySecretKeyProvider())
        return EncryptedSshStore(vaultDir = vaultDir, cipher = cipher, clockMs = clock)
    }

    @Test
    fun `round trip encrypts entries with zero plaintext leakage on disk`() {
        val store = newStore()
        val privateKey = """
            -----BEGIN OPENSSH PRIVATE KEY-----
            b3BlbnNzaC1rZXktdjEAAAAABG5vbmUAAAAEbm9uZQAAAAAAAAABAAAAMwAAAAtzc2gtZW
            -----END OPENSSH PRIVATE KEY-----
        """.trimIndent().toByteArray(Charsets.UTF_8)
        val configBytes = """
            Host prod-db
                HostName 10.42.0.99
                User deploy
                IdentityFile ~/.ssh/id_ed25519
        """.trimIndent().toByteArray(Charsets.UTF_8)

        val metaKey = store.putBytes("id_ed25519", privateKey)
        val metaCfg = store.putBytes("config", configBytes)
        val metaSub = store.putBytes("config.d/work.conf", "User corp\n".toByteArray(Charsets.UTF_8))

        assertEquals(SshVaultEntryKind.PRIVATE_KEY, metaKey.kind)
        assertEquals(SshVaultEntryKind.CONFIG, metaCfg.kind)
        assertEquals(SshVaultEntryKind.CONFIG, metaSub.kind)
        assertEquals(privateKey.size.toLong(), metaKey.sizeBytes)
        assertTrue(store.exists("id_ed25519"))
        assertEquals(listOf("config", "config.d/work.conf", "id_ed25519"), store.listEntries().map { it.logicalPath })

        assertArrayEquals(privateKey, store.readBytes("id_ed25519"))
        assertArrayEquals(configBytes, store.readBytes("config"))

        // Verify all files on disk are ciphertext and reveal neither secrets nor logical paths
        val allVaultFiles = store.vaultDir.walkTopDown().filter { it.isFile }.toList()
        assertTrue(allVaultFiles.isNotEmpty())
        for (file in allVaultFiles) {
            val raw = file.readBytes()
            val text = raw.toString(Charsets.UTF_8)
            assertFalse("Plaintext private key header leaked in ${file.name}", text.contains("OPENSSH PRIVATE KEY"))
            assertFalse("Plaintext HostName leaked in ${file.name}", text.contains("10.42.0.99"))
            assertFalse("Logical path leaked in filename ${file.name}", file.name.contains("id_ed25519"))
            assertFalse("Logical path leaked in filename ${file.name}", file.name.contains("work.conf"))
        }

        // Verify randomized IV produces distinct ciphertexts for identical plaintext
        val cipher = AesGcmSshVaultCipher(InMemorySecretKeyProvider())
        val ct1 = cipher.encrypt("same-secret".toByteArray(), "config".toByteArray())
        val ct2 = cipher.encrypt("same-secret".toByteArray(), "config".toByteArray())
        assertFalse(ct1.contentEquals(ct2))
    }

    @Test
    fun `swapping ciphertext blobs across logical paths or tampering throws AEADBadTagException`() {
        val store = newStore()
        store.putBytes("config", "Host a\n".toByteArray())
        store.putBytes("id_ed25519", "secret-key-material".toByteArray())

        val cfgMeta = store.getMetadata("config")!!
        val keyMeta = store.getMetadata("id_ed25519")!!
        val blobsDir = File(store.vaultDir, "blobs")
        val cfgBlob = File(blobsDir, cfgMeta.blobName)
        val keyBlob = File(blobsDir, keyMeta.blobName)

        // Swap ciphertext files on disk while leaving manifest untouched
        val cfgBytes = cfgBlob.readBytes()
        val keyBytes = keyBlob.readBytes()
        cfgBlob.writeBytes(keyBytes)
        keyBlob.writeBytes(cfgBytes)

        assertThrows(AEADBadTagException::class.java) {
            store.readBytes("config")
        }
        assertThrows(AEADBadTagException::class.java) {
            store.readBytes("id_ed25519")
        }

        // Restore swapped files and flip 1 bit in ciphertext payload
        cfgBlob.writeBytes(cfgBytes)
        keyBlob.writeBytes(keyBytes)
        val tampered = keyBytes.copyOf()
        tampered[tampered.lastIndex] = (tampered[tampered.lastIndex].toInt() xor 0x01).toByte()
        keyBlob.writeBytes(tampered)

        assertThrows(AEADBadTagException::class.java) {
            store.readBytes("id_ed25519")
        }

        // Tamper manifest.enc directly -> throws AEADBadTagException
        val manifestFile = File(store.vaultDir, "manifest.enc")
        val manifestBytes = manifestFile.readBytes()
        manifestBytes[manifestBytes.lastIndex] = (manifestBytes[manifestBytes.lastIndex].toInt() xor 0xFF).toByte()
        manifestFile.writeBytes(manifestBytes)

        assertThrows(AEADBadTagException::class.java) {
            store.listEntries()
        }
    }

    @Test
    fun `strict path validation rejects traversal absolute backslashes and control chars`() {
        val store = newStore()
        val invalidPaths = listOf(
            "",
            "   ",
            ".",
            "..",
            "../etc/passwd",
            "config.d/../secret",
            "/etc/passwd",
            "/config",
            "config/",
            "config.d//work.conf",
            "./config",
            "config.d\\work.conf",
            "bad\u0000name",
            "bad\nname",
            " leading-space"
        )
        for (bad in invalidPaths) {
            assertThrows("Expected rejection for '$bad'", IllegalArgumentException::class.java) {
                store.putBytes(bad, "x".toByteArray())
            }
            assertThrows("Expected read rejection for '$bad'", IllegalArgumentException::class.java) {
                store.readBytes(bad)
            }
        }

        // Reference normalizer converts ~/.ssh and .ssh paths safely, rejecting escapes
        assertEquals("id_ed25519", EncryptedSshStore.normalizeSshReferencePath("~/.ssh/id_ed25519"))
        assertEquals("config.d/work.conf", EncryptedSshStore.normalizeSshReferencePath(".ssh/config.d/work.conf"))
        assertEquals("id_rsa", EncryptedSshStore.normalizeSshReferencePath("./id_rsa"))
        assertEquals("config", EncryptedSshStore.normalizeSshReferencePath("config"))
        assertNull(EncryptedSshStore.normalizeSshReferencePath("/etc/passwd"))
        assertNull(EncryptedSshStore.normalizeSshReferencePath("/sdcard/config"))
        assertNull(EncryptedSshStore.normalizeSshReferencePath("~/.ssh/../id_ed25519"))
        assertNull(EncryptedSshStore.normalizeSshReferencePath("~/Desktop/key"))
        assertNull(EncryptedSshStore.normalizeSshReferencePath("~other/.ssh/id_ed25519"))
    }

    @Test
    fun `withDecryptedBytes zeroes buffer in finally on normal return and exception`() {
        val store = newStore()
        val secret = "PRIVATE-KEY-BYTES-12345".toByteArray(Charsets.UTF_8)
        store.putBytes("id_ed25519", secret)

        lateinit var capturedRef: ByteArray
        val lengthSeen = store.withDecryptedBytes("id_ed25519") { bytes ->
            capturedRef = bytes
            assertArrayEquals(secret, bytes)
            bytes.size
        }
        assertEquals(secret.size, lengthSeen)
        assertTrue("Buffer must be zeroed after block returns", capturedRef.all { it == 0.toByte() })

        lateinit var exceptionRef: ByteArray
        assertThrows(IllegalStateException::class.java) {
            store.useBytes("id_ed25519") { bytes ->
                exceptionRef = bytes
                assertArrayEquals(secret, bytes)
                throw IllegalStateException("boom")
            }
        }
        assertTrue("Buffer must be zeroed even when block throws", exceptionRef.all { it == 0.toByte() })
        assertNull(store.useBytesOrNull("missing_key") { it.size })
    }

    @Test
    fun `staging transaction rolls back cleanly on failure and leaves existing vault intact`() {
        val store = newStore()
        store.putBytes("config", "Host original\n  HostName 1.2.3.4\n".toByteArray())
        store.putBytes("id_ed25519", "original-key".toByteArray())

        // 1. Failure mid-staging before commit
        assertThrows(RuntimeException::class.java) {
            store.runStagingTransaction { tx ->
                tx.stagePut("config", "Host broken\n".toByteArray())
                tx.stagePut("new_key", "new-key".toByteArray())
                throw RuntimeException("Simulated SFTP mid-transfer failure")
            }
        }
        assertEquals("Host original\n  HostName 1.2.3.4\n", store.readBytes("config")?.toString(Charsets.UTF_8))
        assertFalse(store.exists("new_key"))
        val stagingDir = File(store.vaultDir, "staging")
        assertTrue(stagingDir.listFiles().orEmpty().isEmpty())

        // 2. Failure right at manifest commit after blobs moved
        val blobsBefore = File(store.vaultDir, "blobs").list()?.toSet().orEmpty()
        store.manifestCommitInterceptor = { throw IOException("Simulated disk full at manifest commit") }
        assertThrows(IOException::class.java) {
            store.commitBatch(
                listOf(
                    SshVaultBatchOp.Put("config", "Host replaced\n".toByteArray()),
                    SshVaultBatchOp.Put("extra", "extra".toByteArray()),
                    SshVaultBatchOp.Remove("id_ed25519")
                )
            )
        }
        store.manifestCommitInterceptor = null

        assertEquals("Host original\n  HostName 1.2.3.4\n", store.readBytes("config")?.toString(Charsets.UTF_8))
        assertEquals("original-key", store.readBytes("id_ed25519")?.toString(Charsets.UTF_8))
        assertFalse(store.exists("extra"))
        val blobsAfter = File(store.vaultDir, "blobs").list()?.toSet().orEmpty()
        assertEquals("No orphan blobs should remain after commit rollback", blobsBefore, blobsAfter)
        assertTrue(stagingDir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `encrypted backup snapshot stores ciphertext and restores overwritten entries`() {
        var now = 1000L
        val store = newStore(clock = { now++ })
        store.putBytes("config", "Host old\n  User olduser\n".toByteArray())
        store.putBytes("id_ed25519", "old-private-key".toByteArray())

        val result = store.commitBatch(
            operations = listOf(
                SshVaultBatchOp.Put("config", "Host new\n  User newuser\n".toByteArray()),
                SshVaultBatchOp.Remove("id_ed25519"),
                SshVaultBatchOp.Put("id_rsa", "new-rsa-key".toByteArray())
            ),
            createBackupBeforeOverwrite = true
        )

        val snapshot = result.backupSnapshot
        assertNotNull(snapshot)
        assertEquals(2, snapshot!!.entryCount)
        assertEquals("Host new\n  User newuser\n", store.readBytes("config")?.toString(Charsets.UTF_8))
        assertFalse(store.exists("id_ed25519"))
        assertTrue(store.exists("id_rsa"))

        // Verify snapshot folder contains zero plaintext
        val snapDir = File(store.vaultDir, "snapshots/${snapshot.snapshotId}")
        for (file in snapDir.walkTopDown().filter { it.isFile }) {
            val content = file.readBytes().toString(Charsets.UTF_8)
            assertFalse(content.contains("old-private-key"))
            assertFalse(content.contains("olduser"))
        }

        val restoredCount = store.restoreBackupSnapshot(snapshot.snapshotId)
        assertEquals(2, restoredCount)
        assertEquals("Host old\n  User olduser\n", store.readBytes("config")?.toString(Charsets.UTF_8))
        assertEquals("old-private-key", store.readBytes("id_ed25519")?.toString(Charsets.UTF_8))
        assertFalse(store.exists("id_rsa"))
    }

    @Test
    fun `known_hosts exact-line merge preserves hashed entries and migrates legacy file`() {
        val store = newStore()
        val hashedEntry = "|1|S5Qx8m1aQk8z7P9rT2vU4w==|9K8b7c6d5e4f3g2h1i0jklmno= ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIHash"
        val certEntry = "@cert-authority *.example.com ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAICert"
        val plainEntry = "192.0.2.10 ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIPlain"

        val legacyFile = File(tempFolder.root, "known_hosts")
        legacyFile.writeText("$hashedEntry\n$certEntry\n\n$hashedEntry\n")

        val migration = store.migrateLegacyKnownHosts(legacyFile)
        assertTrue(migration.migrated)
        assertEquals(2, migration.addedLines)
        assertTrue(migration.deletedLegacyFile)
        assertFalse("Legacy plaintext known_hosts must be deleted", legacyFile.exists())

        val mergeResult = store.appendOrMergeKnownHosts(
            "$hashedEntry\r\n$plainEntry\r\n$certEntry\r\n".toByteArray(Charsets.UTF_8)
        )
        assertEquals(1, mergeResult.addedLines)
        assertEquals(3, mergeResult.totalLines)

        val storedLines = store.readBytes(EncryptedSshStore.KNOWN_HOSTS_PATH)!!
            .toString(Charsets.UTF_8)
            .trimEnd('\n')
            .split('\n')
        assertEquals(listOf(hashedEntry, certEntry, plainEntry), storedLines)
    }

    @Test
    fun `staging transaction supports inspecting and unstaging entries with zeroing before commit`() {
        val store = newStore()
        store.putBytes("config", "Host existing\n".toByteArray())

        store.runStagingTransaction { tx ->
            tx.stagePut("config", "Host new\n".toByteArray())
            tx.stagePut("id_ed25519", "staged-secret".toByteArray())
            assertEquals(listOf("config", "id_ed25519"), tx.listStagedPaths())

            lateinit var stagedBuf: ByteArray
            val len = tx.useStagedBytesOrNull("id_ed25519") { bytes ->
                stagedBuf = bytes
                assertEquals("staged-secret", bytes.toString(Charsets.UTF_8))
                bytes.size
            }
            assertEquals("staged-secret".length, len)
            assertTrue(stagedBuf.all { it == 0.toByte() })

            // Unstage "config" (e.g. ADD_MISSING_ONLY decision after preview)
            assertTrue(tx.unstagePut("config"))
            assertFalse(tx.unstagePut("missing"))
            assertEquals(listOf("id_ed25519"), tx.listStagedPaths())
            tx.commit()
        }

        assertEquals("Host existing\n", store.readBytes("config")?.toString(Charsets.UTF_8))
        assertEquals("staged-secret", store.readBytes("id_ed25519")?.toString(Charsets.UTF_8))
    }

    @Test
    fun `concurrent store reads and writes remain consistent`() {
        val store = newStore()
        val pool = Executors.newFixedThreadPool(4)
        try {
            val tasks = (1..16).map { idx ->
                Callable {
                    val path = "config.d/host_$idx.conf"
                    val payload = "Host h$idx\n  User u$idx\n".toByteArray()
                    store.putBytes(path, payload)
                    val readBack = store.readBytes(path)
                    assertNotNull(readBack)
                    assertNotEquals(0, readBack!!.size)
                    assertArrayEquals(payload, readBack)
                }
            }
            pool.invokeAll(tasks).forEach { it.get() }
            assertEquals(16, store.listEntries().size)
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `opaque hardware SecretKey skips BouncyCastle without NPE and vault cipher works after ensureCryptoProvider`() {
        SshKeyGenerator.ensureCryptoProvider()

        val opaqueHardwareKey = object : SecretKey {
            override fun getAlgorithm(): String = "AES"
            override fun getFormat(): String? = null
            override fun getEncoded(): ByteArray? = null
        }

        // BouncyCastle must never be called for an opaque key (`encoded == null`):
        // instead of throwing NullPointerException inside BC BaseBlockCipher, initAesGcmCipher
        // rejects unsupported JVM providers cleanly with checked InvalidKeyException.
        assertThrows(InvalidKeyException::class.java) {
            initAesGcmCipher(Cipher.ENCRYPT_MODE, opaqueHardwareKey)
        }

        val cipher = AesGcmSshVaultCipher(InMemorySecretKeyProvider())
        val plain = "duoshell-vault-secret".toByteArray(Charsets.UTF_8)
        val aad = "id_ed25519".toByteArray(Charsets.UTF_8)
        val encrypted = cipher.encrypt(plain, aad)
        assertArrayEquals(plain, cipher.decrypt(encrypted, aad))
    }

    @Test
    fun `credential vault saveHost returns false and preserves existing profiles and secrets on keystore failure`() {
        val existingProfile = HostProfile(id = "existing-1", alias = "prod", host = "10.0.0.1", username = "deploy")
        val initialProfilesJson = Json.encodeToString(listOf(existingProfile))
        val backing = linkedMapOf<String, Any?>(
            "host_profiles_v1" to initialProfilesJson,
            "secret_existing-1" to "preserved-iv:preserved-ct"
        )
        val fakePrefs = object : SharedPreferences {
            override fun getAll(): MutableMap<String, *> = HashMap(backing)
            override fun getString(key: String?, defValue: String?): String? = (backing[key] as? String) ?: defValue
            override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = defValues
            override fun getInt(key: String?, defValue: Int): Int = defValue
            override fun getLong(key: String?, defValue: Long): Long = defValue
            override fun getFloat(key: String?, defValue: Float): Float = defValue
            override fun getBoolean(key: String?, defValue: Boolean): Boolean = defValue
            override fun contains(key: String?): Boolean = backing.containsKey(key)
            override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
                private val pending = linkedMapOf<String, Any?>()
                private val removals = linkedSetOf<String>()
                private var clearAll = false

                override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply {
                    if (key != null) pending[key] = value
                }
                override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = this
                override fun putInt(key: String?, value: Int): SharedPreferences.Editor = this
                override fun putLong(key: String?, value: Long): SharedPreferences.Editor = this
                override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = this
                override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = this
                override fun remove(key: String?): SharedPreferences.Editor = apply {
                    if (key != null) removals.add(key)
                }
                override fun clear(): SharedPreferences.Editor = apply { clearAll = true }
                override fun commit(): Boolean {
                    apply()
                    return true
                }
                override fun apply() {
                    if (clearAll) backing.clear()
                    removals.forEach { backing.remove(it) }
                    backing.putAll(pending)
                }
            }
            override fun registerOnSharedPreferenceChangeListener(
                listener: SharedPreferences.OnSharedPreferenceChangeListener?
            ) = Unit
            override fun unregisterOnSharedPreferenceChangeListener(
                listener: SharedPreferences.OnSharedPreferenceChangeListener?
            ) = Unit
        }
        val fakeContext = object : ContextWrapper(null) {
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = fakePrefs
        }

        val vault = CredentialVault(fakeContext)
        assertEquals(listOf(existingProfile), vault.profiles.value)

        // AndroidKeyStore is absent on JVM -> encryption fails; saveHost must return false
        // and leave existing profiles and secret blobs intact.
        val draftProfile = HostProfile(id = "existing-1", alias = "edited", host = "10.0.0.2", username = "root")
        val saved = vault.saveHost(draftProfile, HostSecret(password = "new-pass"))
        assertFalse(saved)
        assertEquals(listOf(existingProfile), vault.profiles.value)
        assertEquals(initialProfilesJson, backing["host_profiles_v1"])
        assertEquals("preserved-iv:preserved-ct", backing["secret_existing-1"])
    }

    @Test
    fun `importPrivateKeyWithDedup reuses matching SHA-256 and never overwrites distinct key at same preferredName`() {
        val store = newStore()
        val keyA = SshKeyGenerator.generateKeyPair("key-a")
        val keyB = SshKeyGenerator.generateKeyPair("key-b")

        val resA1 = store.importPrivateKeyWithDedup(
            privateKeyBytes = keyA.privateKeyPem.toByteArray(Charsets.UTF_8),
            preferredName = "work"
        )
        assertFalse(resA1.deduplicated)
        assertEquals("keys/work.key", resA1.metadata.logicalPath)
        assertEquals(SshVaultEntryKind.PRIVATE_KEY, resA1.metadata.kind)

        // Same key with whitespace/CRLF still deduplicates to keys/work.key
        val resA2 = store.importPrivateKeyWithDedup(
            privateKeyBytes = "  ${keyA.privateKeyPem}\r\n".toByteArray(Charsets.UTF_8),
            preferredName = "other_name"
        )
        assertTrue(resA2.deduplicated)
        assertEquals("keys/work.key", resA2.metadata.logicalPath)

        // Different key requesting the same preferredName gets a non-colliding path
        val resB = store.importPrivateKeyWithDedup(
            privateKeyBytes = keyB.privateKeyPem.toByteArray(Charsets.UTF_8),
            preferredName = "work"
        )
        assertFalse(resB.deduplicated)
        assertNotEquals("keys/work.key", resB.metadata.logicalPath)
        assertEquals(2, store.listPrivateKeys().size)
        assertEquals(keyA.privateKeyPem, store.useBytes("keys/work.key") { String(it, Charsets.UTF_8) })
        assertEquals(keyB.privateKeyPem, store.useBytes(resB.metadata.logicalPath) { String(it, Charsets.UTF_8) })
    }

    @Test
    fun `HostProfile deserializes legacy JSON without vaultKeyPath cleanly`() {
        val legacyJson = """
            [{"id":"h1","alias":"old","host":"10.0.0.1","port":22,"username":"ops","authMethod":"PRIVATE_KEY"}]
        """.trimIndent()
        val decoded = Json.decodeFromString<List<HostProfile>>(legacyJson)
        assertEquals(1, decoded.size)
        assertNull(decoded.single().vaultKeyPath)
        assertEquals(AuthMethod.PRIVATE_KEY, decoded.single().authMethod)
    }
}
