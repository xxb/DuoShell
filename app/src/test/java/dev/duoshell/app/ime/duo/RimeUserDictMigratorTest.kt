/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ime.duo

import dev.duoime.engine.rime.RimeUserDictEntry
import dev.duoime.engine.rime.RimeUserDictImportFailureReason
import dev.duoime.engine.rime.RimeUserDictImportResult
import dev.duoime.runtime.engine.ActiveEngineRuntime
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RimeUserDictMigratorTest {
    @Test
    fun skipsWithoutWritingMarkerWhenActiveRuntimeIsNotRime() = runTest {
        val dir = Files.createTempDirectory("rime-mig-lite").toFile()
        try {
            val source = File(dir, RimeUserDictMigrator.SOURCE_FILE_NAME).apply {
                writeText("""[{"pinyinKey":"ni hao","word":"你好","count":5}]""")
            }
            val marker = File(dir, RimeUserDictMigrator.MARKER_FILE_NAME)
            var called = false

            val liteOutcome = RimeUserDictMigrator.migrateIfNeeded(
                sourceFile = source,
                markerFile = marker,
                activeRuntime = ActiveEngineRuntime.LITE,
                importEntries = {
                    called = true
                    RimeUserDictImportResult.Success("duoime_pinyin", it.size)
                }
            )
            assertEquals(RimeMigrationOutcome.SkippedNotRime, liteOutcome)
            assertFalse(called)
            assertFalse(marker.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun migratesValidEntriesFiltersMalformedPreservesSourceFileAndWritesMarkerOnce() = runTest {
        val dir = Files.createTempDirectory("rime-mig-ok").toFile()
        try {
            val rawJson = """
                [
                  {"pinyinKey":"ni hao","word":"你好","count":3},
                  {"pinyinKey":"ni hao","word":"你好","count":9},
                  {"pinyinKey":"bad\tcode","word":"无效","count":2},
                  {"pinyinKey":"   ","word":"空码","count":1},
                  {"pinyinKey":"zhong wen","word":"中文","count":0}
                ]
            """.trimIndent()
            val source = File(dir, RimeUserDictMigrator.SOURCE_FILE_NAME).apply {
                writeText(rawJson)
            }
            val marker = File(dir, RimeUserDictMigrator.MARKER_FILE_NAME)
            val imported = mutableListOf<RimeUserDictEntry>()

            val first = RimeUserDictMigrator.migrateIfNeeded(
                sourceFile = source,
                markerFile = marker,
                activeRuntime = ActiveEngineRuntime.RIME,
                importEntries = { entries ->
                    imported.addAll(entries)
                    RimeUserDictImportResult.Success("duoime_pinyin", entries.size)
                }
            )
            assertEquals(RimeMigrationOutcome.Migrated(importedCount = 2, skippedInvalidCount = 2), first)
            assertEquals(
                listOf(
                    RimeUserDictEntry(text = "你好", code = "ni hao", weight = 9),
                    RimeUserDictEntry(text = "中文", code = "zhong wen", weight = 1)
                ),
                imported
            )
            assertTrue(marker.isFile)
            assertEquals(rawJson, source.readText())

            // Second run must short-circuit via marker
            var secondCalled = false
            val second = RimeUserDictMigrator.migrateIfNeeded(
                sourceFile = source,
                markerFile = marker,
                activeRuntime = ActiveEngineRuntime.RIME,
                importEntries = {
                    secondCalled = true
                    RimeUserDictImportResult.Success("duoime_pinyin", 0)
                }
            )
            assertEquals(RimeMigrationOutcome.AlreadyMigrated, second)
            assertFalse(secondCalled)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun doesNotWriteMarkerWhenRimeImportFails() = runTest {
        val dir = Files.createTempDirectory("rime-mig-fail").toFile()
        try {
            val source = File(dir, RimeUserDictMigrator.SOURCE_FILE_NAME).apply {
                writeText("""[{"pinyinKey":"ce shi","word":"测试","count":2}]""")
            }
            val marker = File(dir, RimeUserDictMigrator.MARKER_FILE_NAME)

            val outcome = RimeUserDictMigrator.migrateIfNeeded(
                sourceFile = source,
                markerFile = marker,
                activeRuntime = ActiveEngineRuntime.RIME,
                importEntries = {
                    RimeUserDictImportResult.Failure(
                        reason = RimeUserDictImportFailureReason.WORKSPACE_BUSY,
                        detail = "busy"
                    )
                }
            )
            assertTrue(outcome is RimeMigrationOutcome.Failed)
            assertFalse(marker.exists())
        } finally {
            dir.deleteRecursively()
        }
    }
}
