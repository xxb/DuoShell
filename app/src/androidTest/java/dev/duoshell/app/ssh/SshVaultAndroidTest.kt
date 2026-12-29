/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import javax.crypto.AEADBadTagException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SshVaultAndroidTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val vaultDir get() = File(context.filesDir, EncryptedSshStore.DEFAULT_VAULT_DIR_NAME)

    @Before
    fun setUp() {
        SshSessionManager.resetForTest()
        cleanupTestArtifacts()
    }

    @After
    fun tearDown() {
        SshSessionManager.resetForTest()
        cleanupTestArtifacts()
    }

    private fun cleanupTestArtifacts() {
        File(context.filesDir, "known_hosts").delete()
        File(context.filesDir, "home").deleteRecursively()
        vaultDir.deleteRecursively()
    }

    @Test
    fun realKeystoreEncryptedStore_zeroPlaintextAcrossFilesAndCacheDirs_andDeletesLegacyKnownHosts() {
        val legacyKnownHosts = File(context.filesDir, "known_hosts")
        val hashedHostLine = "|1|YW5kcm9pZFRlc3Q=|aGFzaGVkSG9zdEtleQ== ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIAndroidTest"
        val uniqueHostMarker = "vault-only-secret-host.internal"
        val secretPrivateKeyMarker = "ANDROID_KEYSTORE_PRIVATE_KEY_MARKER_9911"
        legacyKnownHosts.writeText("$hashedHostLine\n$uniqueHostMarker ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIPlain\n")

        val store = EncryptedSshStore.open(context)
        val migration = SshSessionManager.migrateLegacyKnownHostsIfPresent(context.filesDir, store)
        assertNotNull(migration)
        assertTrue(migration!!.migrated)
        assertTrue(migration.deletedLegacyFile)
        assertFalse("Legacy plaintext known_hosts must be deleted", legacyKnownHosts.exists())

        val keyPem = "-----BEGIN OPENSSH PRIVATE KEY-----\n$secretPrivateKeyMarker\n-----END OPENSSH PRIVATE KEY-----\n"
        val pubLine = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIPublicKeyAndroidTest android-test"
        val configText = "Host secretbox\n    HostName $uniqueHostMarker\n    User vaultadmin\n"

        store.putBytes("id_ed25519", keyPem.toByteArray(Charsets.UTF_8))
        store.putBytes("id_ed25519.pub", pubLine.toByteArray(Charsets.UTF_8))
        store.putBytes("config", configText.toByteArray(Charsets.UTF_8))

        // Re-open with real Android Keystore alias to verify persistent hardware-backed decryption
        val reopened = EncryptedSshStore.open(context)
        assertEquals(keyPem, reopened.useBytes("id_ed25519") { String(it, Charsets.UTF_8) })
        assertEquals(configText, reopened.useBytes("config") { String(it, Charsets.UTF_8) })
        val migratedKh = reopened.useBytes("known_hosts") { String(it, Charsets.UTF_8) }
        assertTrue(migratedKh.contains(hashedHostLine))
        assertTrue(migratedKh.contains(uniqueHostMarker))

        // Verify AEAD AAD tampering detection against real AndroidKeyStore cipher
        val configMeta = requireNotNull(reopened.getMetadata("config"))
        val configBlob = File(File(vaultDir, "blobs"), configMeta.blobName).readBytes()
        val cipher = AesGcmSshVaultCipher(AndroidKeystoreSecretKeyProvider())
        var aadBlocked = false
        try {
            cipher.decrypt(configBlob, "wrong_path".toByteArray(Charsets.UTF_8))
        } catch (_: AEADBadTagException) {
            aadBlocked = true
        }
        assertTrue("Real AndroidKeyStore AEAD must reject swapped path AAD", aadBlocked)

        // Walk entire <filesDir> and <cacheDir>: zero plaintext keys, config hostnames, or known_hosts
        val forbiddenNeedles = listOf(
            "OPENSSH PRIVATE KEY",
            secretPrivateKeyMarker,
            uniqueHostMarker,
            "vaultadmin"
        )
        listOf(context.filesDir, context.cacheDir).forEach { root ->
            root.walkTopDown().filter { it.isFile }.forEach { file ->
                assertFalse("Plaintext known_hosts file must not exist: ${file.path}", file.name == "known_hosts")
                val rawBytes = file.readBytes()
                val text = String(rawBytes, Charsets.ISO_8859_1)
                for (needle in forbiddenNeedles) {
                    assertFalse("Plaintext '$needle' leaked in ${file.absolutePath}", text.contains(needle))
                }
            }
        }
    }

    @Test
    fun localShellHomeCdPersistenceAndChildShellIsolation() {
        val store = EncryptedSshStore.open(context)
        val secretKeyBody = "CHILD_PROC_CANNOT_CAT_PRIVATE_KEY_7733"
        store.putBytes(
            "id_ed25519",
            "-----BEGIN OPENSSH PRIVATE KEY-----\n$secretKeyBody\n-----END OPENSSH PRIVATE KEY-----\n".toByteArray()
        )
        store.putBytes("config", "Host hiddenhost\n    HostName 10.250.250.1\n".toByteArray())

        val session = ShellSession(initialTitle = "local", isSandbox = true).apply {
            bindLocalSandboxFilesDir(context.filesDir)
        }
        val expectedHome = File(context.filesDir, "home").canonicalFile

        // Verify echo $HOME returns <filesDir>/home
        session.sendText("echo \$HOME\n")
        waitForText(session, expectedHome.absolutePath)
        waitForLocalProcessExit(session)

        // Verify cd subdir persistence across commands & prompt update
        session.sendText("mkdir -p testdir && cd testdir\n")
        waitForLocalProcessExit(session)
        assertEquals(File(expectedHome, "testdir").canonicalFile, session.currentWorkingDir)
        assertTrue(session.localPrompt().contains("~/testdir"))

        session.sendText("pwd\n")
        waitForText(session, "${expectedHome.absolutePath}/testdir")
        waitForLocalProcessExit(session)

        // Verify cd ~/.ssh never creates plaintext ~/.ssh directory
        session.sendText("cd ~/.ssh\n")
        assertFalse(File(expectedHome, ".ssh").exists())

        // Verify regular external cd (e.g. /data/local/tmp or cacheDir) is not erroneously blocked
        val externalDir = context.cacheDir.canonicalFile
        session.sendText("cd ${externalDir.absolutePath}\n")
        assertEquals(externalDir, session.currentWorkingDir)

        // Verify /system/bin/sh child cannot read any plaintext key or hostname under filesDir
        session.sendText("cd ~\n")
        session.sendText(
            "ls -la ~; find ${context.filesDir.absolutePath} -type f; " +
                "cat ${context.filesDir.absolutePath}/ssh_vault/blobs/* 2>/dev/null; echo DONE_SCAN\n"
        )
        waitForText(session, "DONE_SCAN")
        waitForLocalProcessExit(session)
        val screen = session.emulator.activeBuffer.dumpVisibleText()
        assertFalse("Child shell must never see plaintext private key", screen.contains(secretKeyBody))
        assertFalse("Child shell must never see plaintext config host", screen.contains("10.250.250.1"))
    }

    private fun waitForLocalProcessExit(session: ShellSession) {
        val deadline = System.currentTimeMillis() + 5_000L
        while (session.localProcess != null && System.currentTimeMillis() < deadline) {
            Thread.sleep(25)
        }
        assertTrue("Local shell process timed out", session.localProcess == null)
    }

    private fun waitForText(session: ShellSession, expected: String) {
        val deadline = System.currentTimeMillis() + 5_000L
        while (!session.emulator.activeBuffer.dumpVisibleText().contains(expected) &&
            System.currentTimeMillis() < deadline
        ) {
            Thread.sleep(25)
        }
        assertTrue(
            "Expected terminal output containing '$expected', got:\n${session.emulator.activeBuffer.dumpVisibleText()}",
            session.emulator.activeBuffer.dumpVisibleText().contains(expected)
        )
    }
}
