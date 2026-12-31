/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ssh

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

private val herdrJson = Json { ignoreUnknownKeys = true }

fun parseHerdrTerminals(lsJson: String): List<HerdrTerminalEntry> {
    val trimmed = lsJson.trim()
    val root = if (trimmed.isNotEmpty()) runCatching { herdrJson.parseToJsonElement(trimmed) }.getOrNull() else null
    val arr = (root as? JsonObject)?.get("terminals") as? JsonArray ?: (root as? JsonArray) ?: return emptyList()
    return arr.mapNotNull { el -> (el as? JsonObject)?.toHerdrTerminalEntry(requireLive = true) }
}

fun parseHerdrTerminalDetail(getJson: String): HerdrTerminalEntry? {
    val trimmed = getJson.trim()
    val root = if (trimmed.isNotEmpty()) {
        runCatching { herdrJson.parseToJsonElement(trimmed) as? JsonObject }.getOrNull()
    } else {
        null
    }
    val targetObj = (root?.get("terminal") as? JsonObject) ?: root ?: return null
    return targetObj.toHerdrTerminalEntry(requireLive = false)
}

fun resolveHerdrTarget(
    terminals: List<HerdrTerminalEntry>,
    configuredTarget: String,
    hint: String
): HerdrTerminalEntry? {
    if (terminals.isEmpty()) return null
    val cleanTarget = configuredTarget.trim()
    val exact = if (cleanTarget.isNotEmpty()) {
        terminals.firstOrNull { it.address == cleanTarget || (it.name.isNotBlank() && it.name == cleanTarget) }
    } else {
        null
    }
    val cleanHint = hint.trim()
    val hinted = if (cleanHint.isNotEmpty()) matchHerdrTargetByHint(terminals, cleanHint) else null
    return exact ?: hinted ?: terminals.firstOrNull(::isPreferredBoardEntry) ?: terminals.first()
}

private fun matchHerdrTargetByHint(terminals: List<HerdrTerminalEntry>, cleanHint: String): HerdrTerminalEntry? {
    val exactHint = terminals.firstOrNull {
        it.name.equals(cleanHint, ignoreCase = true) ||
            it.title.equals(cleanHint, ignoreCase = true) ||
            cwdBasename(it.cwd).equals(cleanHint, ignoreCase = true)
    }
    return exactHint ?: terminals.firstOrNull {
        it.name.contains(cleanHint, ignoreCase = true) ||
            it.title.contains(cleanHint, ignoreCase = true) ||
            cwdBasename(it.cwd).contains(cleanHint, ignoreCase = true) ||
            it.fgArgv.contains(cleanHint, ignoreCase = true)
    }
}

fun parseHerdrReadText(readJson: String): String? {
    val trimmed = readJson.trim()
    val obj = if (trimmed.isNotEmpty()) {
        runCatching { herdrJson.parseToJsonElement(trimmed) as? JsonObject }.getOrNull()
    } else {
        null
    }
    val text = (obj?.get("text") as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull ?: return null
    return stripHerdrAnsi(text)
}
