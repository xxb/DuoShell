/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ime.duo

import dev.duoime.engine.rime.RimeUserDictEntry
import dev.duoime.engine.rime.RimeUserDictFormat
import dev.duoime.engine.rime.RimeUserDictImportResult
import dev.duoime.runtime.engine.ActiveEngineRuntime
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

sealed interface RimeMigrationOutcome {
    data object AlreadyMigrated : RimeMigrationOutcome
    data object SkippedNotRime : RimeMigrationOutcome
    data object NoSourceData : RimeMigrationOutcome
    data class Migrated(val importedCount: Int, val skippedInvalidCount: Int) : RimeMigrationOutcome
    data class Failed(val detail: String) : RimeMigrationOutcome
}

@Serializable
internal data class LegacyLearnedEntryJson(
    val pinyinKey: String = "",
    val word: String = "",
    val count: Int = 1
)

/**
 * One-time, read-only migrator from DuoShell's legacy `user_pinyin_freq.json`
 * (`UserLearningStore` file owned exclusively by `DuoShellRuntime` for Classic/Split mode) into
 * DuoIME's Rime user dictionary via [dev.duoime.runtime.DuoImeRuntime.importRimeUserDictEntries].
 *
 * Invariants:
 * - Never writes to or deletes `user_pinyin_freq.json`.
 * - Runs only when [ActiveEngineRuntime.RIME] is active; skips without writing the marker while
 *   starting or on Lite fallback so migration automatically runs once Rime initializes.
 * - Filters every entry through [RimeUserDictFormat.validateEntry] so one malformed legacy row
 *   cannot reject the whole batch (`INVALID_ENTRIES`).
 * - Writes the completion marker atomically only on [RimeUserDictImportResult.Success] (or when no
 *   valid entries exist to migrate).
 */
object RimeUserDictMigrator {
    const val SOURCE_FILE_NAME: String = "user_pinyin_freq.json"
    const val MARKER_FILE_NAME: String = "duoime_rime_userdict_migrated.marker"

    private val lenientJson = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    suspend fun migrateIfNeeded(
        sourceFile: File,
        markerFile: File,
        activeRuntime: ActiveEngineRuntime,
        importEntries: suspend (List<RimeUserDictEntry>) -> RimeUserDictImportResult
    ): RimeMigrationOutcome {
        if (markerFile.isFile) return RimeMigrationOutcome.AlreadyMigrated
        if (activeRuntime != ActiveEngineRuntime.RIME) return RimeMigrationOutcome.SkippedNotRime
        if (!sourceFile.isFile) {
            writeMarkerAtomic(markerFile, "empty:no-source")
            return RimeMigrationOutcome.NoSourceData
        }

        val rawJson = runCatching { sourceFile.readText(Charsets.UTF_8) }.getOrNull()
            ?: return RimeMigrationOutcome.Failed("unreadable-source")
        if (rawJson.isBlank()) {
            writeMarkerAtomic(markerFile, "empty:blank")
            return RimeMigrationOutcome.NoSourceData
        }

        val parsed = runCatching { lenientJson.decodeFromString<List<LegacyLearnedEntryJson>>(rawJson) }
            .getOrElse { return RimeMigrationOutcome.Failed("malformed-json:${it.message.orEmpty()}") }

        val (validEntries, skippedInvalid) = sanitizeEntries(parsed)
        if (validEntries.isEmpty()) {
            writeMarkerAtomic(markerFile, "empty:no-valid-entries")
            return RimeMigrationOutcome.NoSourceData
        }

        return when (val result = importEntries(validEntries)) {
            is RimeUserDictImportResult.Success -> {
                writeMarkerAtomic(markerFile, "imported:${result.importedEntries}")
                RimeMigrationOutcome.Migrated(
                    importedCount = result.importedEntries,
                    skippedInvalidCount = skippedInvalid
                )
            }
            is RimeUserDictImportResult.Failure -> RimeMigrationOutcome.Failed(
                "${result.reason.name}:${result.detail}"
            )
        }
    }

    internal fun sanitizeEntries(raw: List<LegacyLearnedEntryJson>): Pair<List<RimeUserDictEntry>, Int> {
        val merged = LinkedHashMap<Pair<String, String>, Int>()
        var skippedInvalid = 0
        for (item in raw) {
            val code = item.pinyinKey.trim().lowercase()
            val text = item.word.trim()
            val weight = item.count.coerceAtLeast(1)
            val candidate = RimeUserDictEntry(text = text, code = code, weight = weight)
            if (RimeUserDictFormat.validateEntry(candidate) != null) {
                skippedInvalid++
                continue
            }
            val key = text to code
            val existing = merged[key]
            merged[key] = if (existing == null) weight else maxOf(existing, weight)
        }
        val entries = merged.entries.map { (key, weight) ->
            RimeUserDictEntry(text = key.first, code = key.second, weight = weight)
        }
        return entries to skippedInvalid
    }

    private fun writeMarkerAtomic(markerFile: File, content: String) {
        runCatching {
            markerFile.parentFile?.mkdirs()
            val tmp = File(markerFile.parentFile, "${markerFile.name}.tmp")
            tmp.writeText(content, Charsets.UTF_8)
            if (!tmp.renameTo(markerFile)) {
                markerFile.writeText(content, Charsets.UTF_8)
                tmp.delete()
            }
        }
    }
}
