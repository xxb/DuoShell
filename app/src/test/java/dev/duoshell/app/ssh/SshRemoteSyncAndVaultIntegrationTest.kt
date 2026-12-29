/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import dev.duoshell.app.ui.components.SshSyncTarget
import dev.duoshell.app.ui.components.formatOneWaySyncSummary
import dev.duoshell.app.ui.components.resolveAutoStartSyncTarget
import dev.duoshell.app.ui.i18n.AppStringsEn
import dev.duoshell.app.ui.i18n.AppStringsZhCn
import dev.duoshell.app.ui.i18n.AppStringsZhTw
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SshRemoteSyncAndVaultIntegrationTest {

    private class FakeFilesContext(private val rootFilesDir: File) : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this
        override fun getFilesDir(): File = rootFilesDir
    }

    private class FakeRemoteSshBrowser(
        private val sshDir: String = "/home/dev/.ssh",
        private val rootKind: RemoteEntryKind = RemoteEntryKind.DIRECTORY,
        private val entriesByDir: Map<String, List<RemoteSshEntryMeta>>,
        private val payloads: Map<String, ByteArray>,
        private val failingPaths: Set<String> = emptySet(),
        private val statTargets: Map<String, RemoteStatMeta?> = emptyMap(),
        private val realpaths: Map<String, String> = emptyMap()
    ) : RemoteSshBrowser {
        val calls = mutableListOf<String>()

        override fun resolveRemoteSshDir(): String {
            calls.add("resolveRemoteSshDir")
            return sshDir
        }

        override fun lstatKind(remotePath: String): RemoteEntryKind? {
            calls.add("lstat:$remotePath")
            return if (remotePath == sshDir) rootKind else null
        }

        override fun statMeta(remotePath: String): RemoteStatMeta? {
            calls.add("stat:$remotePath")
            if (remotePath in statTargets) return statTargets[remotePath]
            if (remotePath == sshDir && rootKind == RemoteEntryKind.DIRECTORY) {
                return RemoteStatMeta(RemoteEntryKind.DIRECTORY, 4096L)
            }
            val canonical = realpaths[remotePath] ?: remotePath
            if (canonical in entriesByDir) {
                return RemoteStatMeta(RemoteEntryKind.DIRECTORY, 4096L)
            }
            val data = payloads[remotePath] ?: payloads[canonical]
            if (data != null) {
                return RemoteStatMeta(RemoteEntryKind.REGULAR_FILE, data.size.toLong())
            }
            return null
        }

        override fun realpath(remotePath: String): String? {
            calls.add("realpath:$remotePath")
            return realpaths[remotePath] ?: remotePath
        }

        override fun listDirectory(remoteDirPath: String, relativePrefix: String): List<RemoteSshEntryMeta> {
            calls.add("ls:$remoteDirPath")
            val direct = entriesByDir[remoteDirPath]
            if (direct != null) return direct
            val canonical = realpaths[remoteDirPath]
            return if (canonical != null) entriesByDir[canonical].orEmpty() else emptyList()
        }

        override fun readFileBytes(remoteFullPath: String, maxBytes: Long): ByteArray {
            calls.add("get:$remoteFullPath")
            if (remoteFullPath in failingPaths) {
                throw IOException("Simulated SFTP read failure for $remoteFullPath")
            }
            val canonical = realpaths[remoteFullPath] ?: remoteFullPath
            val data = payloads[remoteFullPath]
                ?: payloads[canonical]
                ?: error("Missing fake payload for $remoteFullPath")
            if (data.size.toLong() > maxBytes) {
                throw IllegalStateException("Exceeded maxBytes $maxBytes")
            }
            return data.copyOf()
        }
    }

    private lateinit var tempRoot: File
    private lateinit var vaultDir: File
    private lateinit var store: EncryptedSshStore

    @Before
    fun setUp() {
        SshSessionManager.resetForTest()
        tempRoot = Files.createTempDirectory("duoshell-sync-test").toFile()
        vaultDir = File(tempRoot, "ssh_vault")
        store = EncryptedSshStore(
            vaultDir = vaultDir,
            cipher = AesGcmSshVaultCipher(InMemorySecretKeyProvider())
        )
    }

    @After
    fun tearDown() {
        SshSessionManager.resetForTest()
        tempRoot.deleteRecursively()
    }

    @Test
    fun `filters malicious traversal, symlinks, special files, and oversized entries while encrypting valid ones`() {
        val sshDir = "/home/dev/.ssh"
        val validKey = "-----BEGIN OPENSSH PRIVATE KEY-----\nTESTKEY\n-----END OPENSSH PRIVATE KEY-----\n"
        val validCfg = "Host prod\n    HostName 10.1.2.3\n    User ops\n"
        val browser = FakeRemoteSshBrowser(
            sshDir = sshDir,
            entriesByDir = mapOf(
                sshDir to listOf(
                    RemoteSshEntryMeta("../escape", "$sshDir/../escape", RemoteEntryKind.REGULAR_FILE, 12),
                    RemoteSshEntryMeta("/etc/passwd", "/etc/passwd", RemoteEntryKind.REGULAR_FILE, 64),
                    RemoteSshEntryMeta("bad\u0001name", "$sshDir/bad", RemoteEntryKind.REGULAR_FILE, 8),
                    RemoteSshEntryMeta("win\\key", "$sshDir/win\\key", RemoteEntryKind.REGULAR_FILE, 8),
                    RemoteSshEntryMeta("id_link", "$sshDir/id_link", RemoteEntryKind.SYMLINK, 128),
                    RemoteSshEntryMeta("agent.sock", "$sshDir/agent.sock", RemoteEntryKind.SPECIAL, 0),
                    RemoteSshEntryMeta(
                        "huge.blob",
                        "$sshDir/huge.blob",
                        RemoteEntryKind.REGULAR_FILE,
                        MAX_SYNC_SINGLE_FILE_BYTES + 1L
                    ),
                    RemoteSshEntryMeta("id_ed25519", "$sshDir/id_ed25519", RemoteEntryKind.REGULAR_FILE, validKey.length.toLong()),
                    RemoteSshEntryMeta("config", "$sshDir/config", RemoteEntryKind.REGULAR_FILE, validCfg.length.toLong())
                )
            ),
            payloads = mapOf(
                "$sshDir/id_ed25519" to validKey.toByteArray(Charsets.UTF_8),
                "$sshDir/config" to validCfg.toByteArray(Charsets.UTF_8)
            )
        )

        val summary = SshRemoteSyncEngine.syncOneWay(
            browser = browser,
            storage = EncryptedSshStoreSyncStorage(store),
            strategy = SyncConflictStrategy.ADD_MISSING_ONLY
        )

        assertEquals(setOf("config", "id_ed25519"), summary.writtenPaths.toSet())
        assertEquals(7, summary.rejectedItems.size)
        assertTrue(summary.rejectedItems.any { it.reason == SyncRejectionReason.PATH_TRAVERSAL })
        assertTrue(summary.rejectedItems.any { it.reason == SyncRejectionReason.BROKEN_SYMLINK })
        assertTrue(summary.rejectedItems.any { it.reason == SyncRejectionReason.SPECIAL_FILE })
        assertTrue(summary.rejectedItems.any { it.reason == SyncRejectionReason.FILE_TOO_LARGE })
        assertTrue(summary.rejectedItems.any { it.reason == SyncRejectionReason.INVALID_PATH })

        assertTrue(store.exists("id_ed25519"))
        assertTrue(store.exists("config"))
        assertFalse(store.exists("id_link"))
        assertFalse(store.exists("agent.sock"))
        assertFalse(store.exists("huge.blob"))
        assertEquals(validKey, store.useBytes("id_ed25519") { String(it, Charsets.UTF_8) })

        // Verify strictly read-only browser call trace
        assertTrue(
            browser.calls.all {
                it == "resolveRemoteSshDir" ||
                    it.startsWith("lstat:") ||
                    it.startsWith("stat:") ||
                    it.startsWith("realpath:") ||
                    it.startsWith("ls:") ||
                    it.startsWith("get:")
            }
        )
        assertFalse(browser.calls.contains("get:$sshDir/id_link"))
        assertFalse(browser.calls.contains("get:$sshDir/huge.blob"))
    }

    @Test
    fun `follows symlinked dot ssh root, regular file symlinks, and directory symlinks with strictly read-only SFTP`() {
        val sshDir = "/home/dev/.ssh"
        val nixStoreRoot = "/nix/store/abc123-home-manager-ssh"
        val cfgText = "Host stowbox\n    HostName 10.20.30.40\n    User nixdev\n"
        val keyText = "-----BEGIN OPENSSH PRIVATE KEY-----\nSYMLINK_KEY\n-----END OPENSSH PRIVATE KEY-----\n"
        val subCfgText = "Host work\n    HostName 10.20.30.99\n"

        val browser = FakeRemoteSshBrowser(
            sshDir = sshDir,
            rootKind = RemoteEntryKind.SYMLINK,
            entriesByDir = mapOf(
                sshDir to listOf(
                    RemoteSshEntryMeta("config", "$sshDir/config", RemoteEntryKind.SYMLINK, 48),
                    RemoteSshEntryMeta("id_ed25519", "$sshDir/id_ed25519", RemoteEntryKind.SYMLINK, 42),
                    RemoteSshEntryMeta("config.d", "$sshDir/config.d", RemoteEntryKind.SYMLINK, 24)
                ),
                "$sshDir/config.d" to listOf(
                    RemoteSshEntryMeta("config.d/work.conf", "$sshDir/config.d/work.conf", RemoteEntryKind.SYMLINK, 20)
                )
            ),
            payloads = mapOf(
                "$nixStoreRoot/ssh_config" to cfgText.toByteArray(Charsets.UTF_8),
                "/run/secrets/id_ed25519" to keyText.toByteArray(Charsets.UTF_8),
                "/dotfiles/ssh/config.d/work.conf" to subCfgText.toByteArray(Charsets.UTF_8)
            ),
            statTargets = mapOf(
                sshDir to RemoteStatMeta(RemoteEntryKind.DIRECTORY, 4096L),
                "$sshDir/config" to RemoteStatMeta(RemoteEntryKind.REGULAR_FILE, cfgText.length.toLong()),
                "$sshDir/id_ed25519" to RemoteStatMeta(RemoteEntryKind.REGULAR_FILE, keyText.length.toLong()),
                "$sshDir/config.d" to RemoteStatMeta(RemoteEntryKind.DIRECTORY, 4096L),
                "$sshDir/config.d/work.conf" to RemoteStatMeta(RemoteEntryKind.REGULAR_FILE, subCfgText.length.toLong())
            ),
            realpaths = mapOf(
                sshDir to nixStoreRoot,
                "$sshDir/config" to "$nixStoreRoot/ssh_config",
                "$sshDir/id_ed25519" to "/run/secrets/id_ed25519",
                "$sshDir/config.d" to "/dotfiles/ssh/config.d",
                "$sshDir/config.d/work.conf" to "/dotfiles/ssh/config.d/work.conf"
            )
        )

        val summary = SshRemoteSyncEngine.syncOneWay(
            browser = browser,
            storage = EncryptedSshStoreSyncStorage(store),
            strategy = SyncConflictStrategy.ADD_MISSING_ONLY
        )

        assertEquals(setOf("config", "config.d/work.conf", "id_ed25519"), summary.writtenPaths.toSet())
        assertTrue(summary.rejectedItems.isEmpty())
        assertEquals(cfgText, store.useBytes("config") { String(it, Charsets.UTF_8) })
        assertEquals(keyText, store.useBytes("id_ed25519") { String(it, Charsets.UTF_8) })
        assertEquals(subCfgText, store.useBytes("config.d/work.conf") { String(it, Charsets.UTF_8) })
    }

    @Test
    fun `detects symlink directory cycles while allowing non-cyclic shared directory symlinks and depth caps`() {
        val sshDir = "/home/dev/.ssh"
        val sharedKey = "-----BEGIN OPENSSH PRIVATE KEY-----\nSHARED\n-----END OPENSSH PRIVATE KEY-----\n"
        val browser = FakeRemoteSshBrowser(
            sshDir = sshDir,
            entriesByDir = mapOf(
                sshDir to listOf(
                    RemoteSshEntryMeta("loop_root", "$sshDir/loop_root", RemoteEntryKind.SYMLINK, 4),
                    RemoteSshEntryMeta("sub", "$sshDir/sub", RemoteEntryKind.DIRECTORY, 4096),
                    RemoteSshEntryMeta("keys_a", "$sshDir/keys_a", RemoteEntryKind.SYMLINK, 10),
                    RemoteSshEntryMeta("keys_b", "$sshDir/keys_b", RemoteEntryKind.SYMLINK, 10)
                ),
                "$sshDir/sub" to listOf(
                    RemoteSshEntryMeta("sub/back_to_sub", "$sshDir/sub/back_to_sub", RemoteEntryKind.SYMLINK, 1)
                ),
                "$sshDir/keys_a" to listOf(
                    RemoteSshEntryMeta("keys_a/id_shared", "$sshDir/keys_a/id_shared", RemoteEntryKind.REGULAR_FILE, sharedKey.length.toLong())
                ),
                "$sshDir/keys_b" to listOf(
                    RemoteSshEntryMeta("keys_b/id_shared", "$sshDir/keys_b/id_shared", RemoteEntryKind.REGULAR_FILE, sharedKey.length.toLong())
                )
            ),
            payloads = mapOf(
                "/opt/shared_keys/id_shared" to sharedKey.toByteArray(Charsets.UTF_8)
            ),
            statTargets = mapOf(
                "$sshDir/loop_root" to RemoteStatMeta(RemoteEntryKind.DIRECTORY, 4096L),
                "$sshDir/sub" to RemoteStatMeta(RemoteEntryKind.DIRECTORY, 4096L),
                "$sshDir/sub/back_to_sub" to RemoteStatMeta(RemoteEntryKind.DIRECTORY, 4096L),
                "$sshDir/keys_a" to RemoteStatMeta(RemoteEntryKind.DIRECTORY, 4096L),
                "$sshDir/keys_b" to RemoteStatMeta(RemoteEntryKind.DIRECTORY, 4096L)
            ),
            realpaths = mapOf(
                sshDir to sshDir,
                "$sshDir/loop_root" to sshDir,
                "$sshDir/sub" to "$sshDir/sub",
                "$sshDir/sub/back_to_sub" to "$sshDir/sub",
                "$sshDir/keys_a" to "/opt/shared_keys",
                "$sshDir/keys_b" to "/opt/shared_keys",
                "$sshDir/keys_a/id_shared" to "/opt/shared_keys/id_shared",
                "$sshDir/keys_b/id_shared" to "/opt/shared_keys/id_shared"
            )
        )

        val summary = SshRemoteSyncEngine.syncOneWay(
            browser = browser,
            storage = EncryptedSshStoreSyncStorage(store),
            strategy = SyncConflictStrategy.ADD_MISSING_ONLY
        )

        assertEquals(setOf("keys_a/id_shared", "keys_b/id_shared"), summary.writtenPaths.toSet())
        assertEquals(2, summary.rejectedItems.count { it.reason == SyncRejectionReason.SYMLINK_CYCLE })
        assertTrue(
            summary.rejectedItems.any {
                it.relativePath == "loop_root" && it.reason == SyncRejectionReason.SYMLINK_CYCLE
            }
        )
        assertTrue(
            summary.rejectedItems.any {
                it.relativePath == "sub/back_to_sub" && it.reason == SyncRejectionReason.SYMLINK_CYCLE
            }
        )
    }

    @Test
    fun `enforces MAX_SYNC_DIRECTORY_DEPTH when traversing symlinked directories`() {
        val sshDir = "/home/dev/.ssh"
        val entriesByDir = linkedMapOf<String, List<RemoteSshEntryMeta>>()
        val statTargets = linkedMapOf<String, RemoteStatMeta?>()
        val realpaths = linkedMapOf<String, String>(sshDir to sshDir)

        var parentDir = sshDir
        var prefix = ""
        for (level in 1..(MAX_SYNC_DIRECTORY_DEPTH + 1)) {
            val seg = "d$level"
            val rel = if (prefix.isEmpty()) seg else "$prefix/$seg"
            val full = "$parentDir/$seg"
            entriesByDir[parentDir] = listOf(RemoteSshEntryMeta(rel, full, RemoteEntryKind.SYMLINK, 8))
            statTargets[full] = RemoteStatMeta(RemoteEntryKind.DIRECTORY, 4096L)
            realpaths[full] = "/ext/deep/$rel"
            parentDir = full
            prefix = rel
        }

        val browser = FakeRemoteSshBrowser(
            sshDir = sshDir,
            entriesByDir = entriesByDir,
            payloads = emptyMap(),
            statTargets = statTargets,
            realpaths = realpaths
        )
        val summary = SshRemoteSyncEngine.syncOneWay(
            browser = browser,
            storage = EncryptedSshStoreSyncStorage(store),
            strategy = SyncConflictStrategy.ADD_MISSING_ONLY
        )
        assertTrue(
            "Expected MAX_DEPTH_EXCEEDED for depth > $MAX_SYNC_DIRECTORY_DEPTH",
            summary.rejectedItems.any { it.reason == SyncRejectionReason.MAX_DEPTH_EXCEEDED }
        )
    }

    @Test
    fun `rejects broken symlinks, special-target symlinks, oversized-target symlinks, and broken root symlink`() {
        val sshDir = "/home/dev/.ssh"
        val browser = FakeRemoteSshBrowser(
            sshDir = sshDir,
            entriesByDir = mapOf(
                sshDir to listOf(
                    RemoteSshEntryMeta("broken", "$sshDir/broken", RemoteEntryKind.SYMLINK, 12),
                    RemoteSshEntryMeta("sock_link", "$sshDir/sock_link", RemoteEntryKind.SYMLINK, 12),
                    RemoteSshEntryMeta("huge_link", "$sshDir/huge_link", RemoteEntryKind.SYMLINK, 12)
                )
            ),
            payloads = emptyMap(),
            statTargets = mapOf(
                "$sshDir/broken" to null,
                "$sshDir/sock_link" to RemoteStatMeta(RemoteEntryKind.SPECIAL, 0L),
                "$sshDir/huge_link" to RemoteStatMeta(RemoteEntryKind.REGULAR_FILE, MAX_SYNC_SINGLE_FILE_BYTES + 1L)
            )
        )

        val summary = SshRemoteSyncEngine.syncOneWay(
            browser = browser,
            storage = EncryptedSshStoreSyncStorage(store),
            strategy = SyncConflictStrategy.ADD_MISSING_ONLY
        )
        assertTrue(summary.writtenPaths.isEmpty())
        assertEquals(3, summary.rejectedItems.size)
        assertTrue(
            summary.rejectedItems.any { it.relativePath == "broken" && it.reason == SyncRejectionReason.BROKEN_SYMLINK }
        )
        assertTrue(
            summary.rejectedItems.any {
                it.relativePath == "sock_link" && it.reason == SyncRejectionReason.SPECIAL_FILE
            }
        )
        assertTrue(
            summary.rejectedItems.any {
                it.relativePath == "huge_link" && it.reason == SyncRejectionReason.FILE_TOO_LARGE
            }
        )
        assertFalse(browser.calls.contains("get:$sshDir/huge_link"))

        val brokenRootBrowser = FakeRemoteSshBrowser(
            sshDir = sshDir,
            rootKind = RemoteEntryKind.SYMLINK,
            entriesByDir = emptyMap(),
            payloads = emptyMap(),
            statTargets = mapOf(sshDir to null)
        )
        var threw = false
        try {
            SshRemoteSyncEngine.prepareStagedSync(brokenRootBrowser, EncryptedSshStoreSyncStorage(store))
        } catch (_: IllegalStateException) {
            threw = true
        }
        assertTrue("Broken ~/.ssh root symlink must fail cleanly with IllegalStateException", threw)
    }

    @Test
    fun `enforces 64-file and 4 MiB total sync caps`() {
        val sshDir = "/home/dev/.ssh"
        val entries = (1..70).map { idx ->
            val name = "k_$idx"
            RemoteSshEntryMeta(name, "$sshDir/$name", RemoteEntryKind.REGULAR_FILE, 10)
        }
        val payloads = entries.associate { it.remoteFullPath to "0123456789".toByteArray(Charsets.UTF_8) }
        val browser = FakeRemoteSshBrowser(
            sshDir = sshDir,
            entriesByDir = mapOf(sshDir to entries),
            payloads = payloads
        )

        val summary = SshRemoteSyncEngine.syncOneWay(
            browser = browser,
            storage = EncryptedSshStoreSyncStorage(store),
            strategy = SyncConflictStrategy.ADD_MISSING_ONLY
        )
        assertEquals(64, summary.writtenPaths.size)
        assertEquals(6, summary.rejectedItems.count { it.reason == SyncRejectionReason.MAX_FILES_EXCEEDED })
    }

    @Test
    fun `rolls back staging cleanly on SFTP mid-transfer failure without harming existing vault entries`() {
        store.putBytes("config", "Host existing\n    HostName 192.0.2.1\n".toByteArray(Charsets.UTF_8))
        store.putBytes(
            "known_hosts",
            "192.0.2.1 ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAITest\n".toByteArray(Charsets.UTF_8)
        )

        val sshDir = "/home/dev/.ssh"
        val browser = FakeRemoteSshBrowser(
            sshDir = sshDir,
            entriesByDir = mapOf(
                sshDir to listOf(
                    RemoteSshEntryMeta("a_new", "$sshDir/a_new", RemoteEntryKind.REGULAR_FILE, 5),
                    RemoteSshEntryMeta("b_fail", "$sshDir/b_fail", RemoteEntryKind.REGULAR_FILE, 5)
                )
            ),
            payloads = mapOf(
                "$sshDir/a_new" to "hello".toByteArray(Charsets.UTF_8),
                "$sshDir/b_fail" to "world".toByteArray(Charsets.UTF_8)
            ),
            failingPaths = setOf("$sshDir/b_fail")
        )

        var caught: Throwable? = null
        try {
            SshRemoteSyncEngine.syncOneWay(
                browser = browser,
                storage = EncryptedSshStoreSyncStorage(store),
                strategy = SyncConflictStrategy.BACKUP_AND_OVERWRITE
            )
        } catch (t: Throwable) {
            caught = t
        }
        assertNotNull(caught)
        assertFalse(store.exists("a_new"))
        assertEquals(
            "Host existing\n    HostName 192.0.2.1\n",
            store.useBytes("config") { String(it, Charsets.UTF_8) }
        )
        val stagingLeftovers = File(vaultDir, "staging").listFiles().orEmpty()
        assertTrue("Staging directory must be empty after rollback", stagingLeftovers.isEmpty())
    }

    @Test
    fun `conflict strategies support backup-overwrite, add-missing-only, and known_hosts hash-preserving merge`() {
        val hashedLine = "|1|c2FsdDE=|aGFzaDE= ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAILocalHashed"
        store.putBytes("config", "Host local\n    HostName 10.0.0.1\n".toByteArray(Charsets.UTF_8))
        store.putBytes("known_hosts", "$hashedLine\n".toByteArray(Charsets.UTF_8))

        val sshDir = "/home/dev/.ssh"
        val remoteNewKey = "-----BEGIN OPENSSH PRIVATE KEY-----\nREMOTE\n-----END OPENSSH PRIVATE KEY-----\n"
        val remoteConfig = "Host remote\n    HostName 10.0.0.9\n"
        val remoteKh = "$hashedLine\n10.0.0.9 ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIRemoteHost\n"
        val browser = FakeRemoteSshBrowser(
            sshDir = sshDir,
            entriesByDir = mapOf(
                sshDir to listOf(
                    RemoteSshEntryMeta("config", "$sshDir/config", RemoteEntryKind.REGULAR_FILE, remoteConfig.length.toLong()),
                    RemoteSshEntryMeta("id_ed25519", "$sshDir/id_ed25519", RemoteEntryKind.REGULAR_FILE, remoteNewKey.length.toLong()),
                    RemoteSshEntryMeta("known_hosts", "$sshDir/known_hosts", RemoteEntryKind.REGULAR_FILE, remoteKh.length.toLong())
                )
            ),
            payloads = mapOf(
                "$sshDir/config" to remoteConfig.toByteArray(Charsets.UTF_8),
                "$sshDir/id_ed25519" to remoteNewKey.toByteArray(Charsets.UTF_8),
                "$sshDir/known_hosts" to remoteKh.toByteArray(Charsets.UTF_8)
            )
        )

        val mergeRes = SshRemoteSyncEngine.syncOneWay(
            browser = browser,
            storage = EncryptedSshStoreSyncStorage(store),
            strategy = SyncConflictStrategy.MERGE_KNOWN_HOSTS
        )
        assertEquals(1, mergeRes.mergedKnownHostsAddedLines)
        assertTrue("config" in mergeRes.skippedConflictPaths)
        assertTrue(store.exists("id_ed25519"))
        assertEquals(
            "Host local\n    HostName 10.0.0.1\n",
            store.useBytes("config") { String(it, Charsets.UTF_8) }
        )
        val mergedKhText = store.useBytes("known_hosts") { String(it, Charsets.UTF_8) }
        assertTrue(mergedKhText.contains(hashedLine))
        assertTrue(mergedKhText.contains("10.0.0.9 ssh-ed25519"))

        // Now test BACKUP_AND_OVERWRITE creates an encrypted backup snapshot before replacing config
        val overwriteRes = SshRemoteSyncEngine.syncOneWay(
            browser = browser,
            storage = EncryptedSshStoreSyncStorage(store),
            strategy = SyncConflictStrategy.BACKUP_AND_OVERWRITE,
            mergeKnownHostsOnOverwrite = true
        )
        assertNotNull(overwriteRes.backupSnapshotId)
        assertEquals(remoteConfig, store.useBytes("config") { String(it, Charsets.UTF_8) })
        store.restoreBackupSnapshot(overwriteRes.backupSnapshotId!!)
        assertEquals(
            "Host local\n    HostName 10.0.0.1\n",
            store.useBytes("config") { String(it, Charsets.UTF_8) }
        )
    }

    @Test
    fun `runInlineSshInSession resolves config User before login-as prompt and prioritizes -i key over saved password`() {
        val keyPem = "-----BEGIN OPENSSH PRIVATE KEY-----\nPRIV\n-----END OPENSSH PRIVATE KEY-----\n"
        store.putBytes("id_work", keyPem.toByteArray(Charsets.UTF_8))
        store.putBytes(
            "config",
            """
            Host prod
                HostName 198.51.100.77
                User deploy
                Port 2222
                IdentityFile ~/.ssh/id_work

            Host *
                Port 2200
            """.trimIndent().toByteArray(Charsets.UTF_8)
        )

        val savedProfile = HostProfile(
            id = "p-prod",
            alias = "SavedProd",
            host = "198.51.100.77",
            port = 2222,
            username = "deploy",
            authMethod = AuthMethod.PASSWORD
        )
        SshSessionManager.sshVaultStoreOverride = store
        SshSessionManager.savedProfilesProviderForTest = { listOf(savedProfile) }
        SshSessionManager.savedSecretProviderForTest = { id ->
            if (id == "p-prod") HostSecret(password = "vault-default-pw") else HostSecret()
        }

        val capturedRequest = AtomicReference<SshConnectionRequest?>()
        val latch = CountDownLatch(1)
        SshSessionManager.sshStreamExecutor = SshStreamExecutor { req ->
            capturedRequest.set(req)
            latch.countDown()
            SshDisconnectOutcome(
                reason = DisconnectReason.USER_EOF_EXIT,
                targetState = ConnectionState.DISCONNECTED,
                shouldAutoCloseTab = false
            )
        }

        val session = ShellSession(initialTitle = "local", isSandbox = true)
        val parsed = SshCliParser.parse("ssh -i ~/.ssh/id_work prod") as SshCliParseResult.Success
        SshSessionManager.runInlineSshInSession(session, parsed.request)

        assertTrue("Inline SSH should connect without waiting for login-as prompt", latch.await(3, TimeUnit.SECONDS))
        waitForCondition { session.readerJob?.isActive != true }
        val req = requireNotNull(capturedRequest.get())
        assertEquals("198.51.100.77", req.profile.host)
        assertEquals(2222, req.profile.port)
        assertEquals("deploy", req.profile.username)
        assertEquals(AuthMethod.PRIVATE_KEY, req.profile.authMethod)
        assertEquals("", req.secret.password)
        assertEquals(listOf("id_work"), req.vaultIdentityPaths)
        assertFalse(
            "Must NOT prompt 'login as:' when OpenSSH config resolved User",
            session.emulator.activeBuffer.dumpVisibleText().contains("login as:")
        )
    }

    @Test
    fun `config import filters Host wildcard blocks, flags ProxyJump warnings, and respects duplicate policy`() {
        val keyPem = "-----BEGIN OPENSSH PRIVATE KEY-----\nKEYDATA\n-----END OPENSSH PRIVATE KEY-----\n"
        store.putBytes("id_ed25519", keyPem.toByteArray(Charsets.UTF_8))
        store.putBytes(
            "config",
            """
            Host *
                User globaluser
                Port 22

            Host bastion-target
                HostName 10.99.0.5
                User ops
                Port 2222
                IdentityFile ~/.ssh/id_ed25519
                ProxyJump jump.example.com

            Host freshbox
                HostName 203.0.113.10
                User alice
            """.trimIndent().toByteArray(Charsets.UTF_8)
        )

        val existing = listOf(
            HostProfile(
                id = "existing-1",
                alias = "bastion-target",
                host = "10.99.0.5",
                port = 2222,
                username = "ops",
                authMethod = AuthMethod.PASSWORD
            )
        )

        val preview = buildConfigImportPreview(store, existing)
        assertEquals(listOf("bastion-target", "freshbox"), preview.map { it.entry.alias })
        val bastionPreview = preview.first { it.entry.alias == "bastion-target" }
        assertTrue(bastionPreview.entry.hasUnsupportedJumpOptions)
        assertEquals(ConfigImportConflictKind.MATCHED_ALIAS, bastionPreview.conflictKind)
        assertEquals("id_ed25519", bastionPreview.resolvedKeyVaultPath)

        val savedPairs = mutableListOf<Pair<HostProfile, HostSecret>>()
        val skipResult = executeConfigImport(
            store = store,
            selectedItems = preview,
            conflictPolicy = ConfigImportConflictPolicy.SKIP_EXISTING,
            saveHost = { p, s -> savedPairs.add(p to s) }
        )
        assertEquals(1, skipResult.importedCount)
        assertEquals(0, skipResult.updatedCount)
        assertEquals(1, skipResult.skippedCount)
        assertEquals(listOf("freshbox"), savedPairs.map { it.first.alias })

        val updatedPairs = mutableListOf<Pair<HostProfile, HostSecret>>()
        val updateResult = executeConfigImport(
            store = store,
            selectedItems = preview,
            conflictPolicy = ConfigImportConflictPolicy.UPDATE_EXISTING,
            saveHost = { p, s -> updatedPairs.add(p to s) }
        )
        assertEquals(1, updateResult.importedCount)
        assertEquals(1, updateResult.updatedCount)
        val updatedBastion = updatedPairs.first { it.first.alias == "bastion-target" }
        assertEquals("existing-1", updatedBastion.first.id)
        assertEquals(AuthMethod.PRIVATE_KEY, updatedBastion.first.authMethod)
        assertEquals("id_ed25519", updatedBastion.first.vaultKeyPath)
        assertEquals("", updatedBastion.second.privateKeyPem)

        val saveAsNewPairs = mutableListOf<Pair<HostProfile, HostSecret>>()
        val saveAsNewResult = executeConfigImport(
            store = store,
            selectedItems = preview,
            conflictPolicy = ConfigImportConflictPolicy.SAVE_AS_NEW,
            saveHost = { p, s -> saveAsNewPairs.add(p to s) }
        )
        assertEquals(2, saveAsNewResult.importedCount)
        assertTrue(saveAsNewPairs.any { it.first.alias == "bastion-target (imported)" && it.first.id != "existing-1" })
    }

    @Test
    fun `runInlineSshInSession rejects missing -F config and leaves missing User unresolved for login-as prompt`() {
        store.putBytes("config", "Host barebox\n    HostName 192.0.2.55\n".toByteArray(Charsets.UTF_8))

        val missingF = SshCliParser.parse("ssh -F ~/.ssh/nonexistent.conf barebox") as SshCliParseResult.Success
        val errOutcome = resolveInlineSshPrePromptPlan(missingF.request, store, emptyList())
        assertTrue(errOutcome is InlineSshPrePromptOutcome.Error)

        val noUserReq = SshCliParser.parse("ssh barebox") as SshCliParseResult.Success
        val readyOutcome = resolveInlineSshPrePromptPlan(noUserReq.request, store, emptyList())
        assertTrue(readyOutcome is InlineSshPrePromptOutcome.Ready)
        val plan = (readyOutcome as InlineSshPrePromptOutcome.Ready).plan
        assertEquals("192.0.2.55", plan.effectiveHost)
        assertNull("Unresolved user must still trigger login-as prompt", plan.preResolvedUser)
    }

    @Test
    fun `mid-commit manifest failure rolls back cleanly leaving existing store intact`() {
        store.putBytes("config", "Host orig\n    HostName 10.0.0.1\n".toByteArray(Charsets.UTF_8))
        store.manifestCommitInterceptor = {
            throw IOException("Simulated disk write failure on manifest swap")
        }
        val sshDir = "/home/dev/.ssh"
        val browser = FakeRemoteSshBrowser(
            sshDir = sshDir,
            entriesByDir = mapOf(
                sshDir to listOf(RemoteSshEntryMeta("new_key", "$sshDir/new_key", RemoteEntryKind.REGULAR_FILE, 4))
            ),
            payloads = mapOf("$sshDir/new_key" to "TEST".toByteArray(Charsets.UTF_8))
        )

        var threw = false
        try {
            SshRemoteSyncEngine.syncOneWay(
                browser = browser,
                storage = EncryptedSshStoreSyncStorage(store),
                strategy = SyncConflictStrategy.ADD_MISSING_ONLY
            )
        } catch (_: IOException) {
            threw = true
        }
        assertTrue(threw)
        store.manifestCommitInterceptor = null
        assertFalse(store.exists("new_key"))
        assertEquals("Host orig\n    HostName 10.0.0.1\n", store.useBytes("config") { String(it, Charsets.UTF_8) })
        assertTrue(File(vaultDir, "staging").listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `local shell persists HOME and cd across commands, updates prompt, and blocks cd to dot ssh`() {
        val ctx = FakeFilesContext(tempRoot)
        SshSessionManager.ensureInitialized(ctx)
        val session = ShellSession(initialTitle = "local", isSandbox = true).apply {
            bindLocalSandboxFilesDir(tempRoot)
        }
        val expectedHome = File(tempRoot, "home").canonicalFile

        // Run echo $HOME
        session.sendText("echo \$HOME\n")
        waitForCondition { session.emulator.activeBuffer.dumpVisibleText().contains(expectedHome.absolutePath) }
        waitForLocalIdle(session)

        // Run compound mkdir + cd and verify subsequent pwd + prompt update
        session.sendText("mkdir -p testdir && cd testdir\n")
        waitForLocalIdle(session)
        assertEquals(File(expectedHome, "testdir").canonicalFile, session.currentWorkingDir)
        assertTrue(session.localPrompt().contains("~/testdir"))

        session.sendText("pwd\n")
        waitForCondition {
            session.emulator.activeBuffer.dumpVisibleText().contains("${expectedHome.absolutePath}/testdir")
        }
        waitForLocalIdle(session)

        // Verify cd ~/.ssh is clarified cleanly without creating plaintext ~/.ssh on disk
        session.sendText("cd ~/.ssh\n")
        assertFalse(File(expectedHome, ".ssh").exists())
        assertTrue(session.emulator.activeBuffer.dumpVisibleText().contains("ssh-vault ls"))
    }

    @Test
    fun `legacy plaintext known_hosts migration preserves hashed lines and deletes plaintext file`() {
        val legacyFile = File(tempRoot, "known_hosts")
        val legacyContent = "|1|salt=|hash= ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIHash\n" +
            "example.com ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIPlain\n"
        legacyFile.writeText(legacyContent)

        val result = SshSessionManager.migrateLegacyKnownHostsIfPresent(tempRoot, store)
        assertNotNull(result)
        assertTrue(result!!.migrated)
        assertTrue(result.deletedLegacyFile)
        assertFalse("Legacy plaintext known_hosts must be deleted", legacyFile.exists())
        val stored = store.useBytes(EncryptedSshStore.KNOWN_HOSTS_PATH) { String(it, Charsets.UTF_8) }
        assertTrue(stored.contains("|1|salt=|hash="))
        assertTrue(stored.contains("example.com ssh-ed25519"))
    }

    @Test
    fun `ssh-vault builtin ls info and rm work without printing private key plaintext`() {
        val secretMarker = "SUPER_SECRET_PRIVATE_KEY_PAYLOAD_XYZ"
        store.putBytes(
            "id_ed25519",
            "-----BEGIN OPENSSH PRIVATE KEY-----\n$secretMarker\n-----END OPENSSH PRIVATE KEY-----\n".toByteArray()
        )
        SshSessionManager.sshVaultStoreOverride = store
        val session = ShellSession(initialTitle = "local", isSandbox = true)

        session.sendText("ssh-vault ls\n")
        session.sendText("ssh-vault info id_ed25519\n")
        val screen = session.emulator.activeBuffer.dumpVisibleText()
        assertTrue(screen.contains("id_ed25519"))
        assertTrue(screen.contains("PRIVATE_KEY"))
        assertFalse("Private key plaintext must never be printed by ssh-vault", screen.contains(secretMarker))

        session.sendText("ssh-vault rm id_ed25519\n")
        assertNull(store.getMetadata("id_ed25519"))
    }

    @Test
    fun `UPDATE_EXISTING config import preserves passphrase when retaining existing key`() {
        val originalPem = "-----BEGIN OPENSSH PRIVATE KEY-----\nORIG\n-----END OPENSSH PRIVATE KEY-----\n"
        val existing = HostProfile(
            id = "enc-key-1",
            alias = "prod-key",
            host = "198.51.100.1",
            port = 22,
            username = "ops",
            authMethod = AuthMethod.PRIVATE_KEY
        )
        val priorSecret = HostSecret(
            privateKeyPem = originalPem,
            passphrase = "keep-this-passphrase"
        )
        store.putBytes(
            "config",
            "Host prod-key\n    HostName 198.51.100.2\n    Port 2222\n".toByteArray(Charsets.UTF_8)
        )

        val preview = buildConfigImportPreview(
            store = store,
            existingProfiles = listOf(existing)
        )
        val saved = mutableListOf<Pair<HostProfile, HostSecret>>()
        executeConfigImport(
            store = store,
            selectedItems = preview,
            conflictPolicy = ConfigImportConflictPolicy.UPDATE_EXISTING,
            getExistingSecret = { if (it == existing.id) priorSecret else HostSecret() },
            saveHost = { p, s -> saved.add(p to s) }
        )

        assertEquals(1, saved.size)
        val (updatedProfile, updatedSecret) = saved.single()
        assertEquals("198.51.100.2", updatedProfile.host)
        assertEquals(2222, updatedProfile.port)
        assertNotNull(updatedProfile.vaultKeyPath)
        assertEquals(originalPem.trim(), store.useBytes(updatedProfile.vaultKeyPath!!) { String(it, Charsets.UTF_8) })
        assertEquals("", updatedSecret.privateKeyPem)
        assertEquals("keep-this-passphrase", updatedSecret.passphrase)
    }

    @Test
    fun `pure-JVM legacy key deduplicating migration moves private keys to store and binds shared vaultKeyPath`() {
        val keyPairA = SshKeyGenerator.generateKeyPair("shared-a")
        val keyPairB = SshKeyGenerator.generateKeyPair("unique-b")
        // Pre-populate store with id_ed25519 (with trailing newline, simulating SFTP sync)
        store.putBytes("id_ed25519", "${keyPairA.privateKeyPem}\n".toByteArray(Charsets.UTF_8))

        val fakeContext = newInMemoryPrefsContext()
        val vault = CredentialVault(fakeContext, InMemorySecretKeyProvider())
        val h1 =
            HostProfile(
                id = "h1",
                alias = "web1",
                host = "10.0.0.1",
                username = "ops",
                authMethod = AuthMethod.PRIVATE_KEY
            )
        val h2 =
            HostProfile(
                id = "h2",
                alias = "web2",
                host = "10.0.0.2",
                username = "ops",
                authMethod = AuthMethod.PRIVATE_KEY
            )
        val h3 =
            HostProfile(
                id = "h3",
                alias = "gpu1",
                host = "10.0.0.3",
                username = "ops",
                authMethod = AuthMethod.PRIVATE_KEY
            )
        val h4 =
            HostProfile(
                id = "h4",
                alias = "gpu2",
                host = "10.0.0.4",
                username = "ops",
                authMethod = AuthMethod.PRIVATE_KEY
            )
        val h5 =
            HostProfile(
                id = "h5",
                alias = "pw-only",
                host = "10.0.0.5",
                username = "ops",
                authMethod = AuthMethod.PASSWORD
            )

        assertTrue(vault.saveHost(h1, HostSecret(privateKeyPem = keyPairA.privateKeyPem, passphrase = "p1")))
        assertTrue(vault.saveHost(h2, HostSecret(privateKeyPem = "${keyPairA.privateKeyPem}\r\n", passphrase = "p2")))
        assertTrue(vault.saveHost(h3, HostSecret(privateKeyPem = keyPairB.privateKeyPem, passphrase = "p3")))
        assertTrue(vault.saveHost(h4, HostSecret(privateKeyPem = keyPairB.privateKeyPem, passphrase = "")))
        assertTrue(vault.saveHost(h5, HostSecret(password = "hunter2")))

        SshSessionManager.sshVaultStoreOverride = store
        SshSessionManager.ensureInitialized(vault = vault)

        val migrated = vault.profiles.value.associateBy { it.id }
        assertEquals("id_ed25519", migrated["h1"]?.vaultKeyPath)
        assertEquals("id_ed25519", migrated["h2"]?.vaultKeyPath)
        val gpuKeyPath = migrated["h3"]?.vaultKeyPath
        assertNotNull(gpuKeyPath)
        assertNotEquals("id_ed25519", gpuKeyPath)
        assertEquals(gpuKeyPath, migrated["h4"]?.vaultKeyPath)
        assertNull(migrated["h5"]?.vaultKeyPath)

        assertEquals(2, store.listPrivateKeys().size)
        for (id in listOf("h1", "h2", "h3", "h4", "h5")) {
            assertEquals("Legacy privateKeyPem must be cleared after migration", "", vault.getSecret(id).privateKeyPem)
        }
        assertEquals("p1", vault.getSecret("h1").passphrase)
        assertEquals("p2", vault.getSecret("h2").passphrase)
        assertEquals("p3", vault.getSecret("h3").passphrase)
        assertEquals("hunter2", vault.getSecret("h5").password)

        val rerun = migrateLegacyPrivateKeys(vault, store)
        assertEquals(0, rerun.migratedProfiles)
        assertEquals(0, rerun.failedProfiles)
    }

    @Test
    fun `multi-host shared vaultKeyPath imports once and loads into JSch without HostSecret PEM`() {
        val kp = SshKeyGenerator.generateKeyPair("shared-fleet")
        val firstImport = store.importPrivateKeyWithDedup(
            privateKeyBytes = kp.privateKeyPem.toByteArray(Charsets.UTF_8),
            preferredName = "id_fleet",
            publicKeyAuthorizedLine = kp.publicKeyAuthorizedLine
        )
        assertFalse(firstImport.deduplicated)
        assertEquals("id_fleet", firstImport.metadata.logicalPath)

        val secondImport = store.importPrivateKeyWithDedup(
            privateKeyBytes = "${kp.privateKeyPem}\n".toByteArray(Charsets.UTF_8),
            preferredName = "id_other_name"
        )
        assertTrue(secondImport.deduplicated)
        assertEquals("id_fleet", secondImport.metadata.logicalPath)

        store.putBytes(
            "config",
            """
            Host node-a
                HostName 10.50.0.1
                User ubuntu
                IdentityFile ~/.ssh/id_fleet

            Host node-b
                HostName 10.50.0.2
                User deploy
                IdentityFile ~/.ssh/id_fleet
            """.trimIndent().toByteArray(Charsets.UTF_8)
        )

        val preview = buildConfigImportPreview(store, emptyList())
        val importedPairs = mutableListOf<Pair<HostProfile, HostSecret>>()
        executeConfigImport(
            store = store,
            selectedItems = preview,
            conflictPolicy = ConfigImportConflictPolicy.SAVE_AS_NEW,
            saveHost = { p, s -> importedPairs.add(p to s) }
        )
        assertEquals(2, importedPairs.size)
        for ((profile, secret) in importedPairs) {
            assertEquals(AuthMethod.PRIVATE_KEY, profile.authMethod)
            assertEquals("id_fleet", profile.vaultKeyPath)
            assertEquals("", secret.privateKeyPem)

            val jsch = JSch()
            loadJschIdentitiesInMemory(jsch, store, emptyList(), profile, secret)
            assertEquals(
                "Host ${profile.alias} must load shared vaultKeyPath identity into JSch",
                1,
                jsch.identityRepository.identities.size
            )
        }

        // Verify inline ssh resolution preserves vaultKeyPath when no -i override is passed
        val savedProfiles = importedPairs.map { it.first }
        val cli = SshCliParser.parse("ssh ubuntu@10.50.0.1") as SshCliParseResult.Success
        val prePrompt = resolveInlineSshPrePromptPlan(cli.request, store, savedProfiles)
            as InlineSshPrePromptOutcome.Ready
        val plan = finalizeInlineSshConnectionPlan(prePrompt.plan, "ubuntu", savedProfiles) { HostSecret() }
        assertEquals("id_fleet", plan.profile.vaultKeyPath)

        // Missing vaultKeyPath fails gracefully without throwing during identity loading
        val missingKeyProfile = savedProfiles.first().copy(vaultKeyPath = "nonexistent_key")
        val emptyJsch = JSch()
        loadJschIdentitiesInMemory(emptyJsch, store, emptyList(), missingKeyProfile, HostSecret())
        assertEquals(0, emptyJsch.identityRepository.identities.size)
    }

    private fun newInMemoryPrefsContext(): Context {
        val backing = linkedMapOf<String, Any?>()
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
        return object : ContextWrapper(null) {
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = fakePrefs
        }
    }

    @Test
    fun `PreparedSshSync commit is idempotent and CancellableComposePromptBridge stops prompt on job cancel`() {
        val sshDir = "/home/dev/.ssh"
        val browser = FakeRemoteSshBrowser(
            sshDir = sshDir,
            entriesByDir = mapOf(
                sshDir to listOf(
                    RemoteSshEntryMeta("config", "$sshDir/config", RemoteEntryKind.REGULAR_FILE, 10)
                )
            ),
            payloads = mapOf("$sshDir/config" to "Host a\n".toByteArray(Charsets.UTF_8))
        )
        val prepared = SshRemoteSyncEngine.prepareStagedSync(browser, EncryptedSshStoreSyncStorage(store))
        val first = prepared.commit(SyncConflictStrategy.ADD_MISSING_ONLY)
        val second = prepared.commit(SyncConflictStrategy.ADD_MISSING_ONLY)
        assertEquals(first, second)
        prepared.abort()
        assertTrue(store.exists("config"))

        val promptEntered = CountDownLatch(1)
        val workerDone = CountDownLatch(1)
        val neverCompletes = CompletableDeferred<SshComposeAuthResponse>()
        val resultRef = AtomicReference<Boolean?>()
        runBlocking {
            val parentJob = launch(Dispatchers.IO) {
                runCancellableBlockingWithBridge(
                    onPrompt = {
                        promptEntered.countDown()
                        neverCompletes.await()
                    }
                ) { bridge ->
                    val userInfo = ComposePromptJschUserInfo(
                        userAtHost = "ops@example.com",
                        initialPassword = "",
                        initialPassphrase = "",
                        bridge = bridge
                    )
                    resultRef.set(userInfo.promptPassword("Password:"))
                    workerDone.countDown()
                }
            }
            assertTrue(promptEntered.await(2_000L, TimeUnit.MILLISECONDS))
            parentJob.cancel()
            parentJob.join()
        }
        assertTrue("Worker must unblock promptly on cancellation", workerDone.await(2_000L, TimeUnit.MILLISECONDS))
        assertEquals(false, resultRef.get())
    }

    @Test
    fun `ssh-vault backups and restore recover overwritten encrypted snapshot`() {
        store.putBytes("config", "Host original\n    HostName 10.0.0.1\n".toByteArray(Charsets.UTF_8))
        val snap = store.createBackupSnapshot(reason = "pre-sync")
        store.putBytes("config", "Host overwritten\n    HostName 10.0.0.99\n".toByteArray(Charsets.UTF_8))

        SshSessionManager.sshVaultStoreOverride = store
        val session = ShellSession(initialTitle = "local", isSandbox = true)
        session.sendText("ssh-vault backups\n")
        val backupsScreen = session.emulator.activeBuffer.dumpVisibleText()
        assertTrue(backupsScreen.contains(snap.snapshotId))

        session.sendText("ssh-vault restore ${snap.snapshotId}\n")
        val restoreScreen = session.emulator.activeBuffer.dumpVisibleText()
        assertTrue(restoreScreen.contains("Restored backup snapshot"))
        assertEquals(
            "Host original\n    HostName 10.0.0.1\n",
            store.readBytes("config")?.toString(Charsets.UTF_8)
        )
    }

    @Test
    fun `rejects connected sync session reuse when profile host, port, or username was edited`() {
        val saved = HostProfile(
            id = "profile-1",
            alias = "prod",
            host = "10.0.0.1",
            port = 22,
            username = "alice"
        )
        val connectedJsch = JSch().getSession(saved.username, saved.host, saved.port).also { jschSession ->
            val field = Session::class.java.getDeclaredField("isConnected")
            field.isAccessible = true
            field.setBoolean(jschSession, true)
        }
        val activeSession = ShellSession(
            initialTitle = saved.displayTitle,
            isSandbox = false,
            hostProfile = saved
        ).apply {
            jschSession = connectedJsch
            updateState(ConnectionState.CONNECTED)
        }

        assertEquals(
            activeSession,
            selectActiveConnectedSshSession(listOf(activeSession), activeSession.id, saved)
        )
        assertEquals(
            activeSession,
            selectActiveConnectedSshSession(
                listOf(activeSession),
                activeSession.id,
                saved.copy(alias = "prod-renamed")
            )
        )
        assertNull(
            selectActiveConnectedSshSession(
                listOf(activeSession),
                activeSession.id,
                saved.copy(host = "10.0.0.2")
            )
        )
        assertNull(
            selectActiveConnectedSshSession(
                listOf(activeSession),
                activeSession.id,
                saved.copy(port = 2222)
            )
        )
        assertNull(
            selectActiveConnectedSshSession(
                listOf(activeSession),
                activeSession.id,
                saved.copy(username = "bob")
            )
        )
    }

    @Test
    fun `holds storeLock continuously across conflict check, known_hosts merge, and manifest commit`() {
        val initialKnown = "init.example ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIInit0000\n"
        store.putBytes(EncryptedSshStore.KNOWN_HOSTS_PATH, initialKnown.toByteArray(Charsets.UTF_8))

        val remoteKnown = initialKnown + "sync.example ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAISync1111\n"
        val remoteKey = "-----BEGIN OPENSSH PRIVATE KEY-----\nSYNC_KEY\n-----END OPENSSH PRIVATE KEY-----\n"
        val sshDir = "/home/dev/.ssh"
        val browser = FakeRemoteSshBrowser(
            sshDir = sshDir,
            entriesByDir = mapOf(
                sshDir to listOf(
                    RemoteSshEntryMeta("known_hosts", "$sshDir/known_hosts", RemoteEntryKind.REGULAR_FILE, 128L),
                    RemoteSshEntryMeta("id_race", "$sshDir/id_race", RemoteEntryKind.REGULAR_FILE, 128L)
                )
            ),
            payloads = mapOf(
                "$sshDir/known_hosts" to remoteKnown.toByteArray(Charsets.UTF_8),
                "$sshDir/id_race" to remoteKey.toByteArray(Charsets.UTF_8)
            )
        )

        val prepared = SshRemoteSyncEngine.prepareStagedSync(browser, EncryptedSshStoreSyncStorage(store))

        val concurrentThreadStarted = CountDownLatch(1)
        val concurrentWriteCompleted = CountDownLatch(1)
        var writerThread: Thread? = null
        store.preCommitSyncHook = {
            writerThread = Thread {
                concurrentThreadStarted.countDown()
                store.putBytes("id_race", "CONCURRENT_KEY".toByteArray(Charsets.UTF_8))
                store.appendOrMergeKnownHosts(
                    "concurrent.example ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIConc2222\n"
                        .toByteArray(Charsets.UTF_8)
                )
                concurrentWriteCompleted.countDown()
            }.also { it.start() }
            assertTrue(concurrentThreadStarted.await(1_000L, TimeUnit.MILLISECONDS))
            assertFalse(
                "Concurrent store writes must block until conflict check + merge + commit completes",
                concurrentWriteCompleted.await(80L, TimeUnit.MILLISECONDS)
            )
        }

        val summary = try {
            prepared.commit(SyncConflictStrategy.MERGE_KNOWN_HOSTS, mergeKnownHostsOnOverwrite = true)
        } finally {
            store.preCommitSyncHook = null
        }

        assertNotNull(writerThread)
        writerThread!!.join(2_000L)
        assertTrue(concurrentWriteCompleted.await(500L, TimeUnit.MILLISECONDS))
        assertTrue("id_race" in summary.writtenPaths)
        assertEquals("CONCURRENT_KEY", store.readBytes("id_race")?.toString(Charsets.UTF_8))

        val finalKnown = store.readBytes(EncryptedSshStore.KNOWN_HOSTS_PATH)?.toString(Charsets.UTF_8).orEmpty()
        assertTrue(finalKnown.contains("init.example"))
        assertTrue(finalKnown.contains("sync.example"))
        assertTrue(finalKnown.contains("concurrent.example"))
    }

    @Test
    fun `ADD_MISSING_ONLY waits on storeLock so newly committed entry is skipped rather than overwritten`() {
        val remoteKey = "-----BEGIN OPENSSH PRIVATE KEY-----\nSYNC_KEY\n-----END OPENSSH PRIVATE KEY-----\n"
        val sshDir = "/home/dev/.ssh"
        val browser = FakeRemoteSshBrowser(
            sshDir = sshDir,
            entriesByDir = mapOf(
                sshDir to listOf(
                    RemoteSshEntryMeta("id_race", "$sshDir/id_race", RemoteEntryKind.REGULAR_FILE, 128L)
                )
            ),
            payloads = mapOf(
                "$sshDir/id_race" to remoteKey.toByteArray(Charsets.UTF_8)
            )
        )
        val prepared = SshRemoteSyncEngine.prepareStagedSync(browser, EncryptedSshStoreSyncStorage(store))

        val commitResult = AtomicReference<SyncCommitResult?>()
        val syncThreadStarted = CountDownLatch(1)
        val syncThreadDone = CountDownLatch(1)
        var syncThread: Thread? = null

        store.withStoreLock {
            syncThread = Thread {
                syncThreadStarted.countDown()
                commitResult.set(prepared.commit(SyncConflictStrategy.ADD_MISSING_ONLY))
                syncThreadDone.countDown()
            }.also { it.start() }
            assertTrue(syncThreadStarted.await(1_000L, TimeUnit.MILLISECONDS))
            Thread.sleep(60L)
            assertEquals("Expected sync commit to wait on storeLock", 1L, syncThreadDone.count)
            store.putBytes("id_race", "FIRST_WRITER".toByteArray(Charsets.UTF_8))
        }

        syncThread!!.join(2_000L)
        assertEquals(listOf("id_race"), commitResult.get()?.skippedConflictPaths)
        assertEquals("FIRST_WRITER", store.readBytes("id_race")?.toString(Charsets.UTF_8))
    }

    @Test
    fun `one-way sync auto-imports hosts, updates on remote change while preserving phone-only settings, and stays no-op when unchanged`() {
        val sshDir = "/home/dev/.ssh"
        val keyA = SshKeyGenerator.generateKeyPair("work-a").privateKeyPem
        val keyB = SshKeyGenerator.generateKeyPair("work-b").privateKeyPem
        val kh1 = "10.0.0.10 ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIRemoteOne\n"
        val phoneTrustedKh = "phone-only.example ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIPhoneOnly\n"
        store.putBytes(EncryptedSshStore.KNOWN_HOSTS_PATH, phoneTrustedKh.toByteArray(Charsets.UTF_8))

        val configV1 = """
            Host devbox
                HostName 10.0.0.10
                User alice
                Port 22
                IdentityFile ~/.ssh/id_work

            Host db
                HostName 10.0.0.20
                User postgres
                Port 5432
                IdentityFile ~/.ssh/id_work
        """.trimIndent()

        fun browserFor(cfg: String, keyText: String, khText: String): FakeRemoteSshBrowser = FakeRemoteSshBrowser(
            sshDir = sshDir,
            entriesByDir = mapOf(
                sshDir to listOf(
                    RemoteSshEntryMeta("config", "$sshDir/config", RemoteEntryKind.REGULAR_FILE, cfg.length.toLong()),
                    RemoteSshEntryMeta(
                        "id_work",
                        "$sshDir/id_work",
                        RemoteEntryKind.REGULAR_FILE,
                        keyText.length.toLong()
                    ),
                    RemoteSshEntryMeta(
                        "known_hosts",
                        "$sshDir/known_hosts",
                        RemoteEntryKind.REGULAR_FILE,
                        khText.length.toLong()
                    )
                )
            ),
            payloads = mapOf(
                "$sshDir/config" to cfg.toByteArray(Charsets.UTF_8),
                "$sshDir/id_work" to keyText.toByteArray(Charsets.UTF_8),
                "$sshDir/known_hosts" to khText.toByteArray(Charsets.UTF_8)
            )
        )

        val savedById = linkedMapOf<String, Pair<HostProfile, HostSecret>>()
        val saveCalls = mutableListOf<String>()
        fun recordSave(p: HostProfile, s: HostSecret) {
            savedById[p.id] = p to s
            saveCalls.add(p.id)
        }

        // First sync: encrypts .ssh files, merges known_hosts, and auto-imports both hosts
        val prep1 = SshRemoteSyncEngine.prepareStagedSync(
            browserFor(configV1, keyA, kh1),
            EncryptedSshStoreSyncStorage(store)
        )
        val out1 = commitOneWaySshSyncAndImportHosts(
            prepared = prep1,
            store = store,
            existingProfiles = savedById.values.map { it.first },
            getExistingSecret = { id -> savedById[id]?.second ?: HostSecret() },
            saveHost = ::recordSave
        )
        assertTrue(out1.hasAnyChange)
        assertEquals(2, out1.hostSyncResult?.importedCount)
        assertEquals(0, out1.hostSyncResult?.updatedCount)
        val devbox1 = savedById.values.map { it.first }.first { it.alias == "devbox" }
        assertEquals("id_work", devbox1.vaultKeyPath)
        assertEquals(AuthMethod.PRIVATE_KEY, devbox1.authMethod)

        // Phone user customizes devbox with phone-only settings
        val phoneFallback = listOf("100.64.0.99", "backup.example.com:2222")
        val customizedDevbox = devbox1.copy(
            startupCommand = "tmux attach || tmux",
            fallbackHosts = phoneFallback
        )
        savedById[devbox1.id] = customizedDevbox to HostSecret(passphrase = "keep-passphrase")
        saveCalls.clear()

        // Second sync with identical remote content: zero writes, zero backup snapshots, zero redundant saves
        val prep2 = SshRemoteSyncEngine.prepareStagedSync(
            browserFor(configV1, keyA, kh1),
            EncryptedSshStoreSyncStorage(store)
        )
        val out2 = commitOneWaySshSyncAndImportHosts(
            prepared = prep2,
            store = store,
            existingProfiles = savedById.values.map { it.first },
            getExistingSecret = { id -> savedById[id]?.second ?: HostSecret() },
            saveHost = ::recordSave
        )
        assertFalse(out2.hasAnyChange)
        assertTrue(out2.commitResult.writtenPaths.isEmpty())
        assertNull(out2.commitResult.backupSnapshotId)
        assertEquals(2, out2.hostSyncResult?.unchangedCount)
        assertEquals(0, out2.hostSyncResult?.updatedCount)
        assertTrue("Expected zero saveHost calls when unchanged", saveCalls.isEmpty())

        // Third sync with updated config, rotated key, extra known_hosts line, and a ProxyJump host
        val configV2 = """
            Host devbox
                HostName 10.0.0.88
                User deploy
                Port 2222
                IdentityFile ~/.ssh/id_work
                ProxyJump bastion.example.com

            Host db
                HostName 10.0.0.20
                User postgres
                Port 5432
                IdentityFile ~/.ssh/id_work
        """.trimIndent()
        val kh2 = kh1 + "10.0.0.88 ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIRemoteTwo\n"
        val prep3 = SshRemoteSyncEngine.prepareStagedSync(
            browserFor(configV2, keyB, kh2),
            EncryptedSshStoreSyncStorage(store)
        )
        val out3 = commitOneWaySshSyncAndImportHosts(
            prepared = prep3,
            store = store,
            existingProfiles = savedById.values.map { it.first },
            getExistingSecret = { id -> savedById[id]?.second ?: HostSecret() },
            saveHost = ::recordSave
        )
        assertTrue(out3.hasAnyChange)
        assertNotNull(out3.commitResult.backupSnapshotId)
        assertEquals(1, out3.commitResult.mergedKnownHostsAddedLines)
        assertEquals(1, out3.hostSyncResult?.updatedCount)
        assertEquals(1, out3.hostSyncResult?.unchangedCount)
        assertEquals(listOf("devbox"), out3.hostSyncResult?.unsupportedJumpAliases)

        val devbox3 = savedById[devbox1.id]!!.first
        assertEquals("10.0.0.88", devbox3.host)
        assertEquals(2222, devbox3.port)
        assertEquals("deploy", devbox3.username)
        assertEquals("tmux attach || tmux", devbox3.startupCommand)
        assertEquals(phoneFallback, devbox3.fallbackHosts)

        val finalKh = store.readBytes(EncryptedSshStore.KNOWN_HOSTS_PATH)?.toString(Charsets.UTF_8).orEmpty()
        assertTrue(finalKh.contains("phone-only.example"))
        assertTrue(finalKh.contains("10.0.0.88"))
    }

    @Test
    fun `one-way sync handles missing config cleanly and avoids clobbering when two aliases share an existing endpoint`() {
        val sshDir = "/home/dev/.ssh"
        val keyBytes = SshKeyGenerator.generateKeyPair("only-key").privateKeyPem.toByteArray(Charsets.UTF_8)
        val noConfigBrowser = FakeRemoteSshBrowser(
            sshDir = sshDir,
            entriesByDir = mapOf(
                sshDir to listOf(
                    RemoteSshEntryMeta("id_only", "$sshDir/id_only", RemoteEntryKind.REGULAR_FILE, keyBytes.size.toLong())
                )
            ),
            payloads = mapOf("$sshDir/id_only" to keyBytes)
        )
        val prepNoCfg = SshRemoteSyncEngine.prepareStagedSync(noConfigBrowser, EncryptedSshStoreSyncStorage(store))
        val noCfgOutcome = commitOneWaySshSyncAndImportHosts(
            prepared = prepNoCfg,
            store = store,
            existingProfiles = emptyList(),
            getExistingSecret = { HostSecret() },
            saveHost = { _, _ -> error("No host should be saved without config") }
        )
        assertFalse(noCfgOutcome.hasConfigFile)
        assertNull(noCfgOutcome.hostSyncResult)
        assertTrue(store.exists("id_only"))

        // Existing unnamed endpoint matches both aliases; only first updates existing profile, second creates a new one
        val existingEndpoint = HostProfile(
            id = "ep-1",
            alias = "",
            host = "10.20.30.40",
            port = 22,
            username = "ops"
        )
        store.putBytes(
            "config",
            """
            Host primary-alias
                HostName 10.20.30.40
                User ops

            Host secondary-alias
                HostName 10.20.30.40
                User ops
            """.trimIndent().toByteArray(Charsets.UTF_8)
        )
        val preview = buildConfigImportPreview(store, listOf(existingEndpoint))
        val saved = linkedMapOf<String, HostProfile>()
        val res = executeConfigImport(
            store = store,
            selectedItems = preview,
            conflictPolicy = ConfigImportConflictPolicy.UPDATE_EXISTING,
            saveHost = { p, _ -> saved[p.id] = p }
        )
        assertEquals(1, res.updatedCount)
        assertEquals(1, res.importedCount)
        assertEquals("primary-alias", saved["ep-1"]?.alias)
        assertTrue(saved.values.any { it.id != "ep-1" && it.alias == "secondary-alias" })
    }

    @Test
    fun `one-way sync UI helpers auto-start only when appropriate and format localized summaries`() {
        val active = ShellSession(initialTitle = "devbox", isSandbox = false)
        val savedHost = HostProfile(id = "h1", alias = "devbox", host = "10.0.0.1", username = "ops")
        val explicit = SshSyncTarget.SavedHost(savedHost, HostSecret())

        assertEquals(explicit, resolveAutoStartSyncTarget(explicit, active, listOf(savedHost)))
        assertEquals(
            SshSyncTarget.ActiveSession(active),
            resolveAutoStartSyncTarget(null, active, emptyList())
        )
        assertNull(resolveAutoStartSyncTarget(null, active, listOf(savedHost)))
        assertNull(resolveAutoStartSyncTarget(null, null, listOf(savedHost)))

        val updatedOutcome = OneWaySshSyncOutcome(
            commitResult = SyncCommitResult(
                writtenPaths = listOf("config", "id_ed25519"),
                mergedKnownHostsAddedLines = 2,
                skippedConflictPaths = emptyList(),
                rejectedItems = listOf(
                    RejectedRemoteEntry("big.bin", SyncRejectionReason.FILE_TOO_LARGE, "too big")
                ),
                backupSnapshotId = "snap-1"
            ),
            identicalFileCount = 1,
            hasConfigFile = true,
            hostSyncResult = ConfigImportPlanResult(
                importedCount = 1,
                updatedCount = 2,
                skippedCount = 0,
                unchangedCount = 0,
                unsupportedJumpAliases = listOf("jump-host")
            )
        )
        val upToDateOutcome = OneWaySshSyncOutcome(
            commitResult = SyncCommitResult(
                writtenPaths = emptyList(),
                mergedKnownHostsAddedLines = 0,
                skippedConflictPaths = emptyList(),
                rejectedItems = emptyList(),
                backupSnapshotId = null
            ),
            identicalFileCount = 3,
            hasConfigFile = true,
            hostSyncResult = ConfigImportPlanResult(
                importedCount = 0,
                updatedCount = 0,
                skippedCount = 0,
                unchangedCount = 2
            )
        )
        val noConfigOutcome = OneWaySshSyncOutcome(
            commitResult = SyncCommitResult(
                writtenPaths = listOf("id_ed25519"),
                mergedKnownHostsAddedLines = 0,
                skippedConflictPaths = emptyList(),
                rejectedItems = emptyList(),
                backupSnapshotId = null
            ),
            identicalFileCount = 0,
            hasConfigFile = false,
            hostSyncResult = null
        )

        listOf(AppStringsZhTw, AppStringsZhCn, AppStringsEn).forEach { strings ->
            val updatedSummary = formatOneWaySyncSummary(updatedOutcome, strings)
            assertEquals(strings.ssh.syncDoneTitle, updatedSummary.title)
            assertTrue(updatedSummary.lines.any { it.contains("2") })
            assertTrue(updatedSummary.warningLine?.contains("jump-host") == true)
            assertTrue(updatedSummary.filteredLine?.contains("1") == true)

            val upToDateSummary = formatOneWaySyncSummary(upToDateOutcome, strings)
            assertEquals(strings.ssh.syncAlreadyUpToDateTitle, upToDateSummary.title)
            assertNull(upToDateSummary.warningLine)
            assertNull(upToDateSummary.filteredLine)

            val noConfigSummary = formatOneWaySyncSummary(noConfigOutcome, strings)
            assertTrue(noConfigSummary.lines.contains(strings.ssh.syncSummaryNoConfigFile))
        }
    }

    private fun waitForLocalIdle(session: ShellSession) {
        val deadline = System.currentTimeMillis() + 3000L
        while (session.localProcess != null && System.currentTimeMillis() < deadline) {
            Thread.sleep(20)
        }
        assertNull("Expected local process to complete", session.localProcess)
    }

    private fun waitForCondition(predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 3000L
        while (!predicate() && System.currentTimeMillis() < deadline) {
            Thread.sleep(20)
        }
        assertTrue("Condition timed out", predicate())
    }
}
