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

class CleanWorktreesScriptTest {

    private fun locateCleanWorktreesScript(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").canonicalFile
        while (dir != null) {
            val candidate = File(dir, "scripts/clean_worktrees.sh")
            if (candidate.isFile) return candidate
            dir = dir.parentFile
        }
        throw IllegalStateException("Could not locate scripts/clean_worktrees.sh from working directory")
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

    private fun withTempRepo(block: (tempRoot: File, repoDir: File) -> Unit) {
        val tempRoot = Files.createTempDirectory("duoshell-clean-wt-test-").toFile()
        val repoDir = File(tempRoot, "repo").apply { mkdirs() }
        try {
            val (initCode, initOut) = runCmd(repoDir, emptyMap(), "git", "init", "-b", "main")
            if (initCode != 0) {
                val (fallbackCode, fallbackOut) = runCmd(repoDir, emptyMap(), "git", "init")
                assertEquals("git init failed: $fallbackOut", 0, fallbackCode)
                val (symCode, symOut) = runCmd(repoDir, emptyMap(), "git", "symbolic-ref", "HEAD", "refs/heads/main")
                assertEquals("git symbolic-ref failed: $symOut", 0, symCode)
                assertTrue(initOut.isNotEmpty() || fallbackCode == 0)
            }

            File(repoDir, ".gitignore").writeText(".worktrees/\n.gradle/\n.kotlin/\n**/build/\n")
            File(repoDir, "README.md").writeText("# Test Repo\n")
            assertEquals(0, runCmd(repoDir, emptyMap(), "git", "add", ".gitignore", "README.md").first)
            val (commitCode, commitOut) = runCmd(repoDir, emptyMap(), "git", "commit", "-m", "chore: initial commit")
            assertEquals("initial commit failed: $commitOut", 0, commitCode)

            block(tempRoot, repoDir)
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    private fun writeTestFile(root: File, relativePath: String, content: String): File {
        return File(root, relativePath).apply {
            parentFile?.mkdirs()
            writeText(content)
        }
    }

    @Test
    fun cacheOnlyOrphanKeptUnderDryRunAndDeletedUnderApply() {
        val script = locateCleanWorktreesScript()
        withTempRepo { _, repoDir ->
            val old1 = File(repoDir, ".worktrees/old-1")
            val cacheFile = File(old1, ".gradle/cache.bin").apply {
                parentFile?.mkdirs()
                writeBytes(byteArrayOf(1, 2, 3, 4))
            }
            val nestedBuildFile = writeTestFile(old1, "app/build/outputs/apk/debug/app.apk", "dummy")
            val emptyDir = File(old1, "empty-subdir").apply { mkdirs() }
            assertTrue(cacheFile.isFile)
            assertTrue(nestedBuildFile.isFile)
            assertTrue(emptyDir.isDirectory)

            // Default invocation (implicit --dry-run) must keep everything.
            val (defaultCode, defaultOut) = runCmd(repoDir, emptyMap(), "bash", script.absolutePath)
            assertEquals("Default dry-run failed: $defaultOut", 0, defaultCode)
            assertTrue("Expected old-1 to remain under default dry-run", old1.exists())
            assertTrue("Expected planned removal in output: $defaultOut", defaultOut.contains("DRY-RUN"))

            // Explicit --dry-run via --root must keep everything.
            val (dryCode, dryOut) = runCmd(
                requireNotNull(script.parentFile),
                emptyMap(),
                "bash",
                script.absolutePath,
                "--dry-run",
                "--root",
                repoDir.absolutePath
            )
            assertEquals("Explicit dry-run failed: $dryOut", 0, dryCode)
            assertTrue("Expected old-1 to remain under --dry-run", old1.exists())

            // --apply removes cache-only orphan directory.
            val (applyCode, applyOut) = runCmd(
                repoDir,
                emptyMap(),
                "bash",
                script.absolutePath,
                "--apply"
            )
            assertEquals("--apply failed: $applyOut", 0, applyCode)
            assertFalse("Expected cache-only orphan old-1 to be deleted under --apply", old1.exists())
        }
    }

    @Test
    fun orphanContainingNonCacheFileIsPreservedUnderApplyWhileCacheOrphanIsDeleted() {
        val script = locateCleanWorktreesScript()
        withTempRepo { _, repoDir ->
            val old1 = File(repoDir, ".worktrees/old-1")
            writeTestFile(old1, ".gradle/cache.bin", "cache")

            val old2 = File(repoDir, ".worktrees/old-2")
            val uncommitted = writeTestFile(old2, "Uncommitted.kt", "class Uncommitted\n")
            writeTestFile(old2, ".gradle/cache.bin", "cache")

            val (dryCode, dryOut) = runCmd(
                repoDir,
                emptyMap(),
                "bash",
                script.absolutePath,
                "--dry-run"
            )
            assertNotEquals("Dry-run should flag preserved dirty orphan with non-zero exit", 0, dryCode)
            assertTrue("Expected old-1 to remain under --dry-run", old1.exists())
            assertTrue("Expected old-2 to remain under --dry-run", old2.exists())
            assertTrue("Expected warning naming old-2: $dryOut", dryOut.contains("old-2"))
            assertTrue("Expected warning naming Uncommitted.kt: $dryOut", dryOut.contains("Uncommitted.kt"))

            val (applyCode, applyOut) = runCmd(
                repoDir,
                emptyMap(),
                "bash",
                script.absolutePath,
                "--apply"
            )
            assertNotEquals("--apply should flag preserved dirty orphan with non-zero exit", 0, applyCode)
            assertFalse("Cache-only old-1 should still be cleaned despite old-2 warning", old1.exists())
            assertTrue("Orphan old-2 with Uncommitted.kt must be preserved under --apply", old2.exists())
            assertTrue("Uncommitted.kt must still exist under --apply", uncommitted.isFile)
            assertTrue("Expected warning naming old-2: $applyOut", applyOut.contains("old-2"))
            assertTrue("Expected warning naming Uncommitted.kt: $applyOut", applyOut.contains("Uncommitted.kt"))
        }
    }

    @Test
    fun activeDirtyRegisteredWorktreeIsPreservedUnderApply() {
        val script = locateCleanWorktreesScript()
        withTempRepo { tempRoot, repoDir ->
            val dirtyUntrackedWt = File(repoDir, ".worktrees/wt-dirty-untracked")
            val (wt1Code, wt1Out) = runCmd(
                repoDir,
                emptyMap(),
                "git",
                "worktree",
                "add",
                "-b",
                "feat/dirty-untracked",
                dirtyUntrackedWt.absolutePath,
                "main"
            )
            assertEquals("Failed creating dirty untracked worktree: $wt1Out", 0, wt1Code)
            val untrackedFile = File(dirtyUntrackedWt, "Scratch.kt").apply {
                writeText("fun scratch() = 1\n")
            }

            val dirtyModifiedWt = File(tempRoot, "wt-dirty-modified")
            val (wt2Code, wt2Out) = runCmd(
                repoDir,
                emptyMap(),
                "git",
                "worktree",
                "add",
                "-b",
                "feat/dirty-modified",
                dirtyModifiedWt.absolutePath,
                "main"
            )
            assertEquals("Failed creating dirty modified worktree: $wt2Out", 0, wt2Code)
            File(dirtyModifiedWt, "README.md").writeText("# Modified locally\n")

            val (applyCode, applyOut) = runCmd(
                repoDir,
                emptyMap(),
                "bash",
                script.absolutePath,
                "--apply"
            )
            assertEquals("Active dirty worktrees should be cleanly kept (exit 0): $applyOut", 0, applyCode)
            assertTrue("Dirty untracked worktree must be preserved", dirtyUntrackedWt.isDirectory)
            assertTrue("Untracked file in dirty worktree must be preserved", untrackedFile.isFile)
            assertTrue("Dirty modified worktree must be preserved", dirtyModifiedWt.isDirectory)

            val (_, listOut) = runCmd(repoDir, emptyMap(), "git", "worktree", "list", "--porcelain")
            assertTrue(
                "Dirty untracked worktree must remain registered: $listOut",
                listOut.contains("wt-dirty-untracked")
            )
            assertTrue(
                "Dirty modified worktree must remain registered: $listOut",
                listOut.contains("wt-dirty-modified")
            )
        }
    }

    @Test
    fun cleanMergedWorktreeIsRemovedWhileCleanUnmergedAndLockedWorktreesAreKept() {
        val script = locateCleanWorktreesScript()
        withTempRepo { tempRoot, repoDir ->
            // 1. Create a feature branch, commit on it, and merge it into main.
            assertEquals(0, runCmd(repoDir, emptyMap(), "git", "checkout", "-b", "feat/merged").first)
            File(repoDir, "Merged.kt").writeText("object Merged\n")
            assertEquals(0, runCmd(repoDir, emptyMap(), "git", "add", "Merged.kt").first)
            assertEquals(0, runCmd(repoDir, emptyMap(), "git", "commit", "-m", "feat: merged work").first)
            assertEquals(0, runCmd(repoDir, emptyMap(), "git", "checkout", "main").first)
            assertEquals(
                0,
                runCmd(repoDir, emptyMap(), "git", "merge", "--no-ff", "feat/merged", "-m", "Merge feat/merged").first
            )

            val mergedWt = File(repoDir, ".worktrees/wt-merged")
            val (wtMergedCode, wtMergedOut) = runCmd(
                repoDir,
                emptyMap(),
                "git",
                "worktree",
                "add",
                mergedWt.absolutePath,
                "feat/merged"
            )
            assertEquals("Failed creating merged worktree: $wtMergedOut", 0, wtMergedCode)
            // Also verify ignored gradle cache inside clean merged worktree doesn't block cleanup.
            writeTestFile(mergedWt, ".gradle/cache.bin", "ignored-cache")

            // 2. Create a clean locked worktree pointing to merged commit -> must be preserved.
            val lockedWt = File(tempRoot, "wt-locked")
            assertEquals(
                0,
                runCmd(
                    repoDir,
                    emptyMap(),
                    "git",
                    "worktree",
                    "add",
                    "--detach",
                    lockedWt.absolutePath,
                    "feat/merged"
                ).first
            )
            assertEquals(0, runCmd(repoDir, emptyMap(), "git", "worktree", "lock", lockedWt.absolutePath).first)

            // 3. Create a clean unmerged worktree ahead of main -> must be preserved.
            val unmergedWt = File(tempRoot, "wt-unmerged")
            assertEquals(
                0,
                runCmd(repoDir, emptyMap(), "git", "worktree", "add", "-b", "feat/unmerged", unmergedWt.absolutePath, "main").first
            )
            File(unmergedWt, "Ahead.kt").writeText("object Ahead\n")
            assertEquals(0, runCmd(unmergedWt, emptyMap(), "git", "add", "Ahead.kt").first)
            assertEquals(0, runCmd(unmergedWt, emptyMap(), "git", "commit", "-m", "feat: unmerged commit").first)

            // Dry-run must keep all three worktrees.
            val (dryCode, dryOut) = runCmd(
                repoDir,
                emptyMap(),
                "bash",
                script.absolutePath,
                "--dry-run"
            )
            assertEquals("Dry-run failed: $dryOut", 0, dryCode)
            assertTrue("Merged worktree must remain on --dry-run", mergedWt.isDirectory)
            assertTrue("Locked worktree must remain on --dry-run", lockedWt.isDirectory)
            assertTrue("Unmerged worktree must remain on --dry-run", unmergedWt.isDirectory)

            // Apply using REPO_ROOT env discovery from outside repoDir.
            val (applyCode, applyOut) = runCmd(
                tempRoot,
                mapOf("REPO_ROOT" to repoDir.absolutePath),
                "bash",
                script.absolutePath,
                "--apply"
            )
            assertEquals("--apply failed: $applyOut", 0, applyCode)
            assertFalse("Clean merged worktree must be removed under --apply", mergedWt.exists())
            assertTrue("Locked worktree must be preserved under --apply", lockedWt.isDirectory)
            assertTrue("Unmerged worktree must be preserved under --apply", unmergedWt.isDirectory)

            val (_, listOut) = runCmd(repoDir, emptyMap(), "git", "worktree", "list", "--porcelain")
            assertFalse("Merged worktree should be unregistered: $listOut", listOut.contains("wt-merged"))
            assertTrue("Locked worktree should stay registered: $listOut", listOut.contains("wt-locked"))
            assertTrue("Unmerged worktree should stay registered: $listOut", listOut.contains("wt-unmerged"))
        }
    }

    @Test
    fun orphanWithNestedGitRepoBeneathCacheDirIsPreservedUnderApply() {
        val script = locateCleanWorktreesScript()
        withTempRepo { _, repoDir ->
            val orphanDir = File(repoDir, ".worktrees/old-nested-git")
            val nestedRepo = File(orphanDir, "build/precious").apply { mkdirs() }
            val (initCode, initOut) = runCmd(nestedRepo, emptyMap(), "git", "init")
            assertEquals("Nested git init failed: $initOut", 0, initCode)
            val sourceFile = writeTestFile(nestedRepo, "Source.kt", "class Precious\n")

            val (applyCode, applyOut) = runCmd(
                repoDir,
                emptyMap(),
                "bash",
                script.absolutePath,
                "--apply"
            )
            assertNotEquals("Nested .git under build/ must be flagged with non-zero exit", 0, applyCode)
            assertTrue("Orphan containing nested .git under build/ must be preserved", orphanDir.isDirectory)
            assertTrue("Nested .git directory must be preserved", File(nestedRepo, ".git").exists())
            assertTrue("Nested Source.kt must be preserved", sourceFile.isFile)
            assertTrue("Expected warning naming old-nested-git: $applyOut", applyOut.contains("old-nested-git"))
            assertTrue("Expected warning naming .git: $applyOut", applyOut.contains(".git"))
        }
    }

    @Test
    fun dirtyRegisteredWorktreeWithShowUntrackedFilesNoIsPreservedUnderApply() {
        val script = locateCleanWorktreesScript()
        withTempRepo { _, repoDir ->
            val (cfgCode, cfgOut) = runCmd(repoDir, emptyMap(), "git", "config", "status.showUntrackedFiles", "no")
            assertEquals("git config failed: $cfgOut", 0, cfgCode)

            val wtDir = File(repoDir, ".worktrees/wt-hidden-untracked")
            val (wtCode, wtOut) = runCmd(
                repoDir,
                emptyMap(),
                "git",
                "worktree",
                "add",
                "-b",
                "feat/hidden-untracked",
                wtDir.absolutePath,
                "main"
            )
            assertEquals("Failed creating worktree: $wtOut", 0, wtCode)
            val scratchFile = writeTestFile(wtDir, "Scratch.kt", "fun keepMe() = 42\n")

            val (applyCode, applyOut) = runCmd(
                repoDir,
                emptyMap(),
                "bash",
                script.absolutePath,
                "--apply"
            )
            assertEquals("Dirty worktree should be cleanly preserved (exit 0): $applyOut", 0, applyCode)
            assertTrue(
                "Worktree with untracked file must be preserved even with showUntrackedFiles=no",
                wtDir.isDirectory
            )
            assertTrue("Untracked Scratch.kt must be preserved", scratchFile.isFile)

            val (_, listOut) = runCmd(repoDir, emptyMap(), "git", "worktree", "list", "--porcelain")
            assertTrue("Dirty worktree must stay registered: $listOut", listOut.contains("wt-hidden-untracked"))
        }
    }

    @Test
    fun cleanMergedWorktreeContainingNestedRegisteredWorktreeIsPreservedUnderApply() {
        val script = locateCleanWorktreesScript()
        withTempRepo { _, repoDir ->
            val outerWt = File(repoDir, ".worktrees/outer")
            val (outerCode, outerOut) = runCmd(
                repoDir,
                emptyMap(),
                "git",
                "worktree",
                "add",
                "-b",
                "feat/outer",
                outerWt.absolutePath,
                "main"
            )
            assertEquals("Failed creating outer worktree: $outerOut", 0, outerCode)

            val innerWt = File(outerWt, ".worktrees/inner")
            val (innerCode, innerOut) = runCmd(
                repoDir,
                emptyMap(),
                "git",
                "worktree",
                "add",
                "-b",
                "feat/inner",
                innerWt.absolutePath,
                "main"
            )
            assertEquals("Failed creating inner worktree: $innerOut", 0, innerCode)
            assertEquals(0, runCmd(repoDir, emptyMap(), "git", "worktree", "lock", innerWt.absolutePath).first)
            val scratchFile = writeTestFile(innerWt, "Scratch.kt", "fun keepNested() = true\n")

            val (applyCode, applyOut) = runCmd(
                repoDir,
                emptyMap(),
                "bash",
                script.absolutePath,
                "--apply"
            )
            assertEquals("Nested worktrees should be preserved safely (exit 0): $applyOut", 0, applyCode)
            assertTrue("Outer worktree containing nested worktree must be preserved", outerWt.isDirectory)
            assertTrue("Inner locked worktree must be preserved", innerWt.isDirectory)
            assertTrue("Scratch.kt in inner worktree must be preserved", scratchFile.isFile)

            val (_, listOut) = runCmd(repoDir, emptyMap(), "git", "worktree", "list", "--porcelain")
            assertTrue("Outer worktree must stay registered: $listOut", listOut.contains("outer"))
            assertTrue("Inner worktree must stay registered: $listOut", listOut.contains("inner"))
        }
    }
}
