/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.settings

import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SemVerScriptTest {

    private fun locateSemVerScript(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").canonicalFile
        while (dir != null) {
            val candidate = File(dir, ".github/scripts/semver.sh")
            if (candidate.isFile) return candidate
            dir = dir.parentFile
        }
        throw IllegalStateException("Could not locate .github/scripts/semver.sh from working directory")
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
            remove("GITHUB_OUTPUT")
            remove("GITHUB_REF_TYPE")
            remove("GITHUB_REF_NAME")
            remove("INPUT_RELEASE_AS")
            putAll(env)
        }
        val proc = pb.start()
        val finished = proc.waitFor(15, TimeUnit.SECONDS)
        assertTrue("Process timed out: ${cmd.joinToString(" ")}", finished)
        val output = proc.inputStream.bufferedReader().readText()
        return proc.exitValue() to output
    }

    private fun parseOutputs(stdout: String): Map<String, String> {
        return stdout.lineSequence()
            .map { it.trim() }
            .filter { it.contains('=') && !it.startsWith("ERROR:") }
            .mapNotNull { line ->
                val idx = line.indexOf('=')
                if (idx > 0) line.substring(0, idx) to line.substring(idx + 1) else null
            }
            .toMap()
    }

    private fun withTempGitRepo(block: (File) -> Unit) {
        val repoDir = Files.createTempDirectory("duoshell-semver-test-").toFile()
        try {
            val (initCode, initOut) = runCmd(repoDir, emptyMap(), "git", "init", "-b", "main")
            if (initCode != 0) {
                // Fallback for older git versions without `init -b`
                assertEquals(initOut, 0, runCmd(repoDir, emptyMap(), "git", "init").first)
            }
            block(repoDir)
        } finally {
            repoDir.deleteRecursively()
        }
    }

    private fun commitEmpty(repoDir: File, message: String) {
        val (code, out) = runCmd(repoDir, emptyMap(), "git", "commit", "--allow-empty", "-m", message)
        assertEquals("git commit failed: $out", 0, code)
    }

    @Test
    fun initialRepoWithFeatBumpsBaselineTo0_2_0() {
        val script = locateSemVerScript()
        withTempGitRepo { repo ->
            commitEmpty(repo, "chore: initial bootstrap")
            commitEmpty(repo, "feat(ime): clickable cloud candidate bubble")

            val (code, out) = runCmd(
                repo,
                mapOf("GITHUB_REF_TYPE" to "branch", "GITHUB_REF_NAME" to "main"),
                "bash",
                script.absolutePath
            )
            assertEquals("semver.sh failed: $out", 0, code)
            val kv = parseOutputs(out)
            assertEquals("true", kv["should_release"])
            assertEquals("false", kv["tag_already_exists"])
            assertEquals("0.2.0", kv["version_name"])
            assertEquals("v0.2.0", kv["tag_name"])
            assertEquals("200000", kv["version_code"])
            assertEquals("", kv["prev_tag"])
            assertEquals("true", kv["is_latest"])
        }
    }

    @Test
    fun docsAndCiOnlyCommitsSkipRelease() {
        val script = locateSemVerScript()
        withTempGitRepo { repo ->
            commitEmpty(repo, "feat: initial release")
            assertEquals(0, runCmd(repo, emptyMap(), "git", "tag", "-a", "v0.2.0", "-m", "v0.2.0").first)

            commitEmpty(repo, "docs: update README")
            commitEmpty(repo, "ci: tweak caching")
            commitEmpty(repo, "test(ime): add unit test")

            val (code, out) = runCmd(
                repo,
                mapOf("GITHUB_REF_TYPE" to "branch", "GITHUB_REF_NAME" to "main"),
                "bash",
                script.absolutePath
            )
            assertEquals("semver.sh failed: $out", 0, code)
            val kv = parseOutputs(out)
            assertEquals("false", kv["should_release"])
        }
    }

    @Test
    fun fixFeatAndBreakingProgressStrictlyMonotonically() {
        val script = locateSemVerScript()
        withTempGitRepo { repo ->
            commitEmpty(repo, "feat: base")
            assertEquals(0, runCmd(repo, emptyMap(), "git", "tag", "-a", "v0.2.0", "-m", "v0.2.0").first)

            // 1. fix -> 0.2.1 (200100)
            commitEmpty(repo, "fix(ssh): handle socket timeout")
            val (_, out1) = runCmd(repo, emptyMap(), "bash", script.absolutePath)
            val kv1 = parseOutputs(out1)
            assertEquals("0.2.1", kv1["version_name"])
            assertEquals("200100", kv1["version_code"])
            assertEquals("v0.2.0", kv1["prev_tag"])
            assertEquals(0, runCmd(repo, emptyMap(), "git", "tag", "-a", "v0.2.1", "-m", "v0.2.1").first)

            // 2. feat -> 0.3.0 (300000)
            commitEmpty(repo, "feat(deck): custom swipe symbols")
            val (_, out2) = runCmd(repo, emptyMap(), "bash", script.absolutePath)
            val kv2 = parseOutputs(out2)
            assertEquals("0.3.0", kv2["version_name"])
            assertEquals("300000", kv2["version_code"])
            assertEquals("v0.2.1", kv2["prev_tag"])
            assertEquals(0, runCmd(repo, emptyMap(), "git", "tag", "-a", "v0.3.0", "-m", "v0.3.0").first)

            // 3. breaking change (`feat!:`) -> 1.0.0 (100000000)
            commitEmpty(repo, "feat(api)!: stabilize v1 profile schema")
            val (_, out3) = runCmd(repo, emptyMap(), "bash", script.absolutePath)
            val kv3 = parseOutputs(out3)
            assertEquals("1.0.0", kv3["version_name"])
            assertEquals("100000000", kv3["version_code"])
            assertEquals("v0.3.0", kv3["prev_tag"])

            assertTrue(kv1["version_code"]!!.toInt() < kv2["version_code"]!!.toInt())
            assertTrue(kv2["version_code"]!!.toInt() < kv3["version_code"]!!.toInt())
        }
    }

    @Test
    fun tagTriggerAndWorkflowDispatchValidation() {
        val script = locateSemVerScript()
        withTempGitRepo { repo ->
            commitEmpty(repo, "feat: base")
            assertEquals(0, runCmd(repo, emptyMap(), "git", "tag", "-a", "v0.4.0", "-m", "v0.4.0").first)

            // Tag push mode on v0.4.0
            val (tagCode, tagOut) = runCmd(
                repo,
                mapOf("GITHUB_REF_TYPE" to "tag", "GITHUB_REF_NAME" to "v0.4.0"),
                "bash",
                script.absolutePath
            )
            assertEquals(0, tagCode)
            val tagKv = parseOutputs(tagOut)
            assertEquals("true", tagKv["should_release"])
            assertEquals("true", tagKv["tag_already_exists"])
            assertEquals("0.4.0", tagKv["version_name"])
            assertEquals("400000", tagKv["version_code"])

            // Non-release pre-release tag should be skipped cleanly
            val (rcCode, rcOut) = runCmd(
                repo,
                mapOf("GITHUB_REF_TYPE" to "tag", "GITHUB_REF_NAME" to "v0.5.0-rc.1"),
                "bash",
                script.absolutePath
            )
            assertEquals(0, rcCode)
            assertEquals("false", parseOutputs(rcOut)["should_release"])

            // Explicit downgrade via workflow_dispatch must fail fast
            commitEmpty(repo, "chore: manual trigger")
            val (downCode, _) = runCmd(
                repo,
                mapOf("INPUT_RELEASE_AS" to "0.3.0"),
                "bash",
                script.absolutePath
            )
            assertNotEquals("Downgrade version should be rejected", 0, downCode)

            // Explicit upgrade via workflow_dispatch succeeds
            val (upCode, upOut) = runCmd(
                repo,
                mapOf("INPUT_RELEASE_AS" to "1.2.3"),
                "bash",
                script.absolutePath
            )
            assertEquals("Explicit upgrade failed: $upOut", 0, upCode)
            val upKv = parseOutputs(upOut)
            assertEquals("1.2.3", upKv["version_name"])
            assertEquals("100200300", upKv["version_code"])
            assertFalse(upKv["tag_already_exists"].toBoolean())
        }
    }

    @Test
    fun staleBranchCommitBehindLatestTagSkipsRelease() {
        val script = locateSemVerScript()
        withTempGitRepo { repo ->
            commitEmpty(repo, "feat: initial v0.2.0")
            assertEquals(0, runCmd(repo, emptyMap(), "git", "tag", "-a", "v0.2.0", "-m", "v0.2.0").first)

            // Older untagged fix commit (simulating a failed CI run that gets re-run later)
            commitEmpty(repo, "fix(ssh): first fix")
            val staleSha = runCmd(repo, emptyMap(), "git", "rev-parse", "HEAD").second.trim()

            // Newer fix commit already released as v0.2.1
            commitEmpty(repo, "fix(ssh): second fix")
            assertEquals(0, runCmd(repo, emptyMap(), "git", "tag", "-a", "v0.2.1", "-m", "v0.2.1").first)

            // Checkout the older untagged commit and simulate re-running main branch release
            assertEquals(0, runCmd(repo, emptyMap(), "git", "checkout", "--detach", staleSha).first)

            val (code, out) = runCmd(
                repo,
                mapOf("GITHUB_REF_TYPE" to "branch", "GITHUB_REF_NAME" to "main"),
                "bash",
                script.absolutePath
            )
            assertEquals("semver.sh failed: $out", 0, code)
            val kv = parseOutputs(out)
            assertEquals("false", kv["should_release"])

            // Manual workflow_dispatch on a stale commit must also be rejected
            val (dispatchCode, _) = runCmd(
                repo,
                mapOf("GITHUB_REF_TYPE" to "branch", "GITHUB_REF_NAME" to "main", "INPUT_RELEASE_AS" to "patch"),
                "bash",
                script.absolutePath
            )
            assertNotEquals("workflow_dispatch on stale commit should fail", 0, dispatchCode)
        }
    }
}
