/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ime.duo

import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DuoImeBoundaryAndLockstepScriptTest {

    private fun locateRepoScript(relativePath: String): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").canonicalFile
        while (dir != null) {
            val candidate = File(dir, relativePath)
            if (candidate.isFile) return candidate
            dir = dir.parentFile
        }
        throw IllegalStateException("Could not locate $relativePath from working directory")
    }

    private fun runCmd(workDir: File, env: Map<String, String> = emptyMap(), vararg cmd: String): Pair<Int, String> {
        val pb = ProcessBuilder(*cmd)
            .directory(workDir)
            .redirectErrorStream(true)
        pb.environment().apply {
            put("GIT_AUTHOR_NAME", "Test Bot")
            put("GIT_AUTHOR_EMAIL", "test@example.com")
            put("GIT_COMMITTER_NAME", "Test Bot")
            put("GIT_COMMITTER_EMAIL", "test@example.com")
            remove("REPO_ROOT")
            remove("GIT_DIR")
            remove("GIT_WORK_TREE")
            remove("GIT_CEILING_DIRECTORIES")
            putAll(env)
        }
        val proc = pb.start()
        val finished = proc.waitFor(20, TimeUnit.SECONDS)
        assertTrue("Process timed out: ${cmd.joinToString(" ")}", finished)
        val output = proc.inputStream.bufferedReader().readText()
        return proc.exitValue() to output
    }

    private fun writeFile(root: File, relativePath: String, content: String, executable: Boolean = false): File {
        return File(root, relativePath).apply {
            parentFile?.mkdirs()
            writeText(content)
            if (executable) {
                setExecutable(true)
            }
        }
    }

    private fun withMinimalBoundaryRepo(block: (repoDir: File) -> Unit) {
        val tempRoot = Files.createTempDirectory("duoshell-boundary-test-").toFile()
        val repoDir = File(tempRoot, "repo").apply { mkdirs() }
        try {
            val (initCode, _) = runCmd(repoDir, emptyMap(), "git", "init", "-b", "main")
            if (initCode != 0) {
                assertEquals(0, runCmd(repoDir, emptyMap(), "git", "init").first)
            }
            writeFile(
                repoDir,
                "gradle/libs.versions.toml",
                """
                [versions]
                duoime = "0.10.0"

                [libraries]
                duoime-runtime = { group = "dev.duoime", name = "duoime-runtime", version.ref = "duoime" }
                """.trimIndent() + "\n"
            )
            writeFile(
                repoDir,
                "settings.gradle.kts",
                "rootProject.name = \"DuoShell\"\ninclude(\":app\")\n"
            )
            writeFile(
                repoDir,
                "app/src/main/java/dev/duoshell/app/Host.kt",
                """
                package dev.duoshell.app

                // Comment mentioning KeyboardController( must not trigger false positive.
                /**
                 * KDoc mentioning KeyboardControllerConfig( must not trigger false positive.
                 */
                class Host {
                    fun create(runtime: Any): Any = runtime.toString()
                }
                """.trimIndent() + "\n"
            )
            writeFile(
                repoDir,
                "app/src/test/java/dev/duoshell/app/HostTest.kt",
                """
                package dev.duoshell.app

                class HostTest {
                    fun buildFake() = KeyboardController(KeyboardControllerConfig())
                }
                """.trimIndent() + "\n"
            )
            assertEquals(0, runCmd(repoDir, emptyMap(), "git", "add", ".").first)
            assertEquals(0, runCmd(repoDir, emptyMap(), "git", "commit", "-m", "chore: seed").first)
            block(repoDir)
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test
    fun `boundary script passes on single-entry runtime wiring and allows unit test fixtures`() {
        val script = locateRepoScript("scripts/check_duoime_boundary.sh")
        withMinimalBoundaryRepo { repoDir ->
            val (code, out) = runCmd(
                repoDir,
                mapOf("REPO_ROOT" to repoDir.absolutePath),
                "bash",
                script.absolutePath
            )
            assertEquals("Expected clean repo to pass boundary check: $out", 0, code)
            assertTrue(out.contains("boundary checks passed"))
        }
    }

    @Test
    fun `boundary script fails on direct KeyboardController or KeyboardControllerConfig instantiation in src main`() {
        val script = locateRepoScript("scripts/check_duoime_boundary.sh")
        withMinimalBoundaryRepo { repoDir ->
            writeFile(
                repoDir,
                "app/src/main/java/dev/duoshell/app/BadController.kt",
                "package dev.duoshell.app\nfun bad() = KeyboardController(scope = Unit)\n"
            )
            val (code1, out1) = runCmd(
                repoDir,
                mapOf("REPO_ROOT" to repoDir.absolutePath),
                "bash",
                script.absolutePath
            )
            assertNotEquals("Direct KeyboardController( must fail boundary check", 0, code1)
            assertTrue("Expected BadController.kt in error output: $out1", out1.contains("BadController.kt"))

            File(repoDir, "app/src/main/java/dev/duoshell/app/BadController.kt").delete()

            writeFile(
                repoDir,
                "app/src/main/java/dev/duoshell/app/BadConfig.kt",
                "package dev.duoshell.app\nfun badCfg() = dev.duoime.embed.KeyboardControllerConfig()\n"
            )
            val (code2, out2) = runCmd(
                repoDir,
                mapOf("REPO_ROOT" to repoDir.absolutePath),
                "bash",
                script.absolutePath
            )
            assertNotEquals("Direct KeyboardControllerConfig( must fail boundary check", 0, code2)
            assertTrue("Expected BadConfig.kt in error output: $out2", out2.contains("BadConfig.kt"))
        }
    }

    @Test
    fun `sync_device_duoime checks lockstep parity and auto-detects online vs offline flavor`() {
        val script = locateRepoScript("scripts/sync_device_duoime.sh")
        val tempRoot = Files.createTempDirectory("duoshell-lockstep-test-").toFile()
        try {
            val catalog = writeFile(
                tempRoot,
                "gradle/libs.versions.toml",
                "[versions]\nduoime = \"0.10.0\"\n"
            )
            val stateFile = writeFile(
                tempRoot,
                "device_version.txt",
                "0.10.0\n"
            )
            val permsFile = writeFile(
                tempRoot,
                "device_perms.txt",
                "android.permission.INTERNET\n"
            )
            val fakeAdb = writeFile(
                tempRoot,
                "bin/fake-adb",
                """
                #!/usr/bin/env bash
                set -euo pipefail
                if [[ "${'$'}{1:-}" == "connect" ]]; then
                    echo "connected to ${'$'}{2:-}"
                    exit 0
                fi
                if [[ "${'$'}{1:-}" == "-s" ]]; then
                    shift 2
                fi
                if [[ "${'$'}{1:-}" == "shell" && "${'$'}{2:-}" == "dumpsys" ]]; then
                    VER="${'$'}(cat "${stateFile.absolutePath}")"
                    PERMS="${'$'}(cat "${permsFile.absolutePath}")"
                    echo "Package [dev.duoime.app]"
                    if [[ -n "${'$'}VER" ]]; then
                        echo "    versionName=${'$'}VER"
                    fi
                    echo "    requested permissions:"
                    if [[ -n "${'$'}PERMS" ]]; then
                        echo "      ${'$'}PERMS"
                    fi
                    exit 0
                fi
                echo "unexpected adb args: ${'$'}*" >&2
                exit 9
                """.trimIndent() + "\n",
                executable = true
            )

            // 1. Matching version -> --check exits 0
            val (okCode, okOut) = runCmd(
                tempRoot,
                mapOf("ADB_BIN" to fakeAdb.absolutePath),
                "bash",
                script.absolutePath,
                "--check",
                "--device",
                "192.0.2.10:5555",
                "--catalog",
                catalog.absolutePath
            )
            assertEquals("Expected lockstep check to pass: $okOut", 0, okCode)
            assertTrue(okOut.contains("lockstep OK"))
            assertTrue(okOut.contains("(online)"))

            // 2. Skewed version -> --check fails and --install --dry-run preserves online variant
            stateFile.writeText("0.5.4\n")
            val (skewCode, skewOut) = runCmd(
                tempRoot,
                mapOf("ADB_BIN" to fakeAdb.absolutePath),
                "bash",
                script.absolutePath,
                "--check",
                "--device",
                "192.0.2.10:5555",
                "--catalog",
                catalog.absolutePath
            )
            assertNotEquals("Skewed version must fail --check", 0, skewCode)
            assertTrue(skewOut.contains("v0.5.4"))
            assertTrue(skewOut.contains("v0.10.0"))

            val (dryCode, dryOut) = runCmd(
                tempRoot,
                mapOf("ADB_BIN" to fakeAdb.absolutePath),
                "bash",
                script.absolutePath,
                "--install",
                "--dry-run",
                "--device",
                "192.0.2.10:5555",
                "--catalog",
                catalog.absolutePath
            )
            assertEquals("Dry-run install failed: $dryOut", 0, dryCode)
            assertTrue(dryOut.contains("DuoIME-v0.10.0-online-arm64-v8a.apk"))
            assertTrue(dryOut.contains("install -r"))

            // 3. Offline device (no INTERNET permission) auto-selects offline APK
            permsFile.writeText("")
            val (offDryCode, offDryOut) = runCmd(
                tempRoot,
                mapOf("ADB_BIN" to fakeAdb.absolutePath),
                "bash",
                script.absolutePath,
                "--install",
                "--dry-run",
                "--device",
                "192.0.2.10:5555",
                "--catalog",
                catalog.absolutePath
            )
            assertEquals("Offline dry-run failed: $offDryOut", 0, offDryCode)
            assertTrue(offDryOut.contains("DuoIME-v0.10.0-offline-arm64-v8a.apk"))
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun `sync_device_duoime installs in place after SHA-256 verification and rejects checksum tampering`() {
        val script = locateRepoScript("scripts/sync_device_duoime.sh")
        val tempRoot = Files.createTempDirectory("duoshell-lockstep-install-").toFile()
        try {
            val repoDir = File(tempRoot, "repo").apply { mkdirs() }
            val downloadDir = File(tempRoot, "downloads").apply { mkdirs() }
            val catalog = writeFile(
                repoDir,
                "gradle/libs.versions.toml",
                "[versions]\nduoime = \"0.10.0\"\n"
            )
            val stateFile = writeFile(tempRoot, "device_version.txt", "0.9.0\n")
            val adbLog = File(tempRoot, "adb.log")
            val fakeApkBytes = "fake-signed-duoime-apk-bytes".toByteArray()
            val goodSha = sha256Hex(fakeApkBytes)
            val shaOverrideFile = writeFile(tempRoot, "sha_override.txt", "$goodSha\n")

            val fakeGh = writeFile(
                tempRoot,
                "bin/fake-gh",
                """
                #!/usr/bin/env bash
                set -euo pipefail
                OUT_DIR=""
                while (( ${'$'}# > 0 )); do
                    if [[ "${'$'}1" == "--dir" ]]; then
                        shift
                        OUT_DIR="${'$'}1"
                    fi
                    shift
                done
                printf '%s' "fake-signed-duoime-apk-bytes" > "${'$'}OUT_DIR/DuoIME-v0.10.0-offline-arm64-v8a.apk"
                SHA="${'$'}(cat "${shaOverrideFile.absolutePath}")"
                printf '%s  %s\n' "${'$'}SHA" "DuoIME-v0.10.0-offline-arm64-v8a.apk" > "${'$'}OUT_DIR/SHA256SUMS.txt"
                """.trimIndent() + "\n",
                executable = true
            )
            val fakeAdb = writeFile(
                tempRoot,
                "bin/fake-adb",
                """
                #!/usr/bin/env bash
                set -euo pipefail
                echo "${'$'}*" >> "${adbLog.absolutePath}"
                if [[ "${'$'}{1:-}" == "connect" ]]; then
                    exit 0
                fi
                if [[ "${'$'}{1:-}" == "-s" ]]; then
                    shift 2
                fi
                if [[ "${'$'}{1:-}" == "shell" && "${'$'}{2:-}" == "dumpsys" ]]; then
                    echo "Package [dev.duoime.app]"
                    echo "    versionName=${'$'}(cat "${stateFile.absolutePath}")"
                    exit 0
                fi
                if [[ "${'$'}{1:-}" == "install" && "${'$'}{2:-}" == "-r" ]]; then
                    echo "0.10.0" > "${stateFile.absolutePath}"
                    echo "Success"
                    exit 0
                fi
                echo "unexpected adb args: ${'$'}*" >&2
                exit 9
                """.trimIndent() + "\n",
                executable = true
            )

            // 1. Tampered SHA-256 must fail before calling `adb install`
            shaOverrideFile.writeText("0".repeat(64) + "\n")
            val (badShaCode, badShaOut) = runCmd(
                tempRoot,
                mapOf(
                    "REPO_ROOT" to repoDir.absolutePath,
                    "DUOIME_RELEASE_DOWNLOAD_DIR" to downloadDir.absolutePath,
                    "ADB_BIN" to fakeAdb.absolutePath,
                    "GH_BIN" to fakeGh.absolutePath
                ),
                "bash",
                script.absolutePath,
                "--install",
                "--device",
                "192.0.2.10:5555",
                "--catalog",
                catalog.absolutePath
            )
            assertNotEquals("Tampered SHA-256 must fail", 0, badShaCode)
            assertTrue(badShaOut.contains("SHA-256 mismatch"))
            assertFalse(adbLog.readText().contains("install -r"))

            // 2. Valid SHA-256 upgrades in place (`install -r`, never `uninstall`) and re-verifies version
            shaOverrideFile.writeText("$goodSha\n")
            adbLog.writeText("")
            val (installCode, installOut) = runCmd(
                tempRoot,
                mapOf(
                    "REPO_ROOT" to repoDir.absolutePath,
                    "DUOIME_RELEASE_DOWNLOAD_DIR" to downloadDir.absolutePath,
                    "ADB_BIN" to fakeAdb.absolutePath,
                    "GH_BIN" to fakeGh.absolutePath
                ),
                "bash",
                script.absolutePath,
                "--install",
                "--device",
                "192.0.2.10:5555",
                "--catalog",
                catalog.absolutePath
            )
            assertEquals("Valid lockstep install failed: $installOut", 0, installCode)
            assertTrue(installOut.contains("lockstep upgrade complete"))
            val logContent = adbLog.readText()
            assertTrue("Expected in-place install -r: $logContent", logContent.contains("install -r"))
            assertFalse("Must never run adb uninstall: $logContent", logContent.contains("uninstall"))
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun `sync_device_duoime canonicalizes DOWNLOAD_DIR and enforces repo boundary before dry-run`() {
        val script = locateRepoScript("scripts/sync_device_duoime.sh")
        val tempRoot = Files.createTempDirectory("duoshell-lockstep-boundary-").toFile()
        try {
            val repoDir = File(tempRoot, "repo").apply { mkdirs() }
            val siblingDir = File(tempRoot, "sibling").apply { mkdirs() }
            val symlinkToRepo = File(tempRoot, "link-to-repo")
            Files.createSymbolicLink(symlinkToRepo.toPath(), repoDir.toPath())

            val catalog = writeFile(
                repoDir,
                "gradle/libs.versions.toml",
                "[versions]\nduoime = \"0.10.0\"\n"
            )
            val fakeAdb = writeFile(
                tempRoot,
                "bin/fake-adb",
                """
                #!/usr/bin/env bash
                set -euo pipefail
                if [[ "${'$'}{1:-}" == "connect" ]]; then
                    exit 0
                fi
                if [[ "${'$'}{1:-}" == "-s" ]]; then
                    shift 2
                fi
                if [[ "${'$'}{1:-}" == "shell" && "${'$'}{2:-}" == "dumpsys" ]]; then
                    echo "Package [dev.duoime.app]"
                    echo "    versionName=0.9.0"
                    exit 0
                fi
                exit 9
                """.trimIndent() + "\n",
                executable = true
            )

            // 1. Relative path inside repo (./tmp) rejected even with --dry-run
            val (relCode, relOut) = runCmd(
                repoDir,
                mapOf(
                    "REPO_ROOT" to repoDir.absolutePath,
                    "DUOIME_RELEASE_DOWNLOAD_DIR" to "./tmp",
                    "ADB_BIN" to fakeAdb.absolutePath
                ),
                "bash",
                script.absolutePath,
                "--install",
                "--dry-run",
                "--device",
                "192.0.2.10:5555",
                "--catalog",
                catalog.absolutePath
            )
            assertNotEquals("Relative inside-repo DOWNLOAD_DIR must fail: $relOut", 0, relCode)
            assertTrue(
                "Expected repo boundary error: $relOut",
                relOut.contains("Refusing to download APKs inside Git repository")
            )

            // 2. Parent-traversal path resolving inside repo (../repo/tmp) rejected even with --dry-run
            val (travCode, travOut) = runCmd(
                siblingDir,
                mapOf(
                    "REPO_ROOT" to repoDir.absolutePath,
                    "DUOIME_RELEASE_DOWNLOAD_DIR" to "../repo/tmp",
                    "ADB_BIN" to fakeAdb.absolutePath
                ),
                "bash",
                script.absolutePath,
                "--install",
                "--dry-run",
                "--device",
                "192.0.2.10:5555",
                "--catalog",
                catalog.absolutePath
            )
            assertNotEquals("Parent-traversal inside-repo DOWNLOAD_DIR must fail: $travOut", 0, travCode)
            assertTrue(
                "Expected repo boundary error: $travOut",
                travOut.contains("Refusing to download APKs inside Git repository")
            )

            // 3. Symlink resolving inside repo rejected even with --dry-run
            val (symCode, symOut) = runCmd(
                tempRoot,
                mapOf(
                    "REPO_ROOT" to repoDir.absolutePath,
                    "DUOIME_RELEASE_DOWNLOAD_DIR" to File(symlinkToRepo, "sub").absolutePath,
                    "ADB_BIN" to fakeAdb.absolutePath
                ),
                "bash",
                script.absolutePath,
                "--install",
                "--dry-run",
                "--device",
                "192.0.2.10:5555",
                "--catalog",
                catalog.absolutePath
            )
            assertNotEquals("Symlink inside-repo DOWNLOAD_DIR must fail: $symOut", 0, symCode)
            assertTrue(
                "Expected repo boundary error: $symOut",
                symOut.contains("Refusing to download APKs inside Git repository")
            )

            // 4. Relative path resolving outside repo (../downloads) succeeds in --dry-run
            val (okCode, okOut) = runCmd(
                repoDir,
                mapOf(
                    "REPO_ROOT" to repoDir.absolutePath,
                    "DUOIME_RELEASE_DOWNLOAD_DIR" to "../downloads",
                    "ADB_BIN" to fakeAdb.absolutePath
                ),
                "bash",
                script.absolutePath,
                "--install",
                "--dry-run",
                "--device",
                "192.0.2.10:5555",
                "--catalog",
                catalog.absolutePath
            )
            assertEquals("External relative DOWNLOAD_DIR must succeed: $okOut", 0, okCode)
            assertTrue(okOut.contains("[DRY-RUN]"))

            // 5. Omitting --device with no ADB_SERIAL and 0 connected devices fails cleanly
            val emptyAdb = writeFile(
                tempRoot,
                "bin/empty-adb",
                """
                #!/usr/bin/env bash
                set -euo pipefail
                if [[ "${'$'}{1:-}" == "devices" ]]; then
                    echo "List of devices attached"
                    exit 0
                fi
                exit 9
                """.trimIndent() + "\n",
                executable = true
            )
            val (noDevCode, noDevOut) = runCmd(
                repoDir,
                mapOf(
                    "REPO_ROOT" to repoDir.absolutePath,
                    "ADB_BIN" to emptyAdb.absolutePath
                ),
                "bash",
                script.absolutePath,
                "--check",
                "--catalog",
                catalog.absolutePath
            )
            assertNotEquals("Missing --device with 0 attached devices must fail", 0, noDevCode)
            assertTrue(
                "Expected clear missing-device message: $noDevOut",
                noDevOut.contains("Pass --device <adb-serial>")
            )
        } finally {
            tempRoot.deleteRecursively()
        }
    }
}
