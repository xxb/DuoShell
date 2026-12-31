/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ssh

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

private val HERDR_KNOWN_AGENT_NAMES = setOf(
    "claude",
    "codex",
    "opencode",
    "aider",
    "gemini",
    "agy",
    "antigravity",
    "copilot",
    "cursor-agent",
    "goose",
    "amp",
    "cline",
    "droid",
    "kimi",
    "qwen",
    "freebuff",
    "pi"
)
private val HERDR_RUNTIME_LAUNCHERS = setOf(
    "node",
    "nodejs",
    "bun",
    "deno",
    "npx",
    "pnpx",
    "bunx",
    "uv",
    "uvx",
    "tsx",
    "ruby",
    "env"
)
private val HERDR_SCRIPT_EXTENSIONS = setOf("js", "mjs", "cjs", "ts", "mts", "py", "rb", "sh")
private val HERDR_PREFERRED_MARKERS = listOf("watch-progress", "watcher", "board")
private val HERDR_WHITESPACE_REGEX = Regex("\\s+")

private data class HerdrStatusInfo(
    val status: String?,
    val statusApp: String,
    val statusState: String
)

internal fun JsonObject.toHerdrTerminalEntry(requireLive: Boolean): HerdrTerminalEntry? {
    val state = stringOrNull("state").orEmpty()
    val address = stringOrNull("address")?.trim().orEmpty()
    val skip = (requireLive && !state.equals("live", ignoreCase = true)) ||
        address.isEmpty() ||
        !isValidHerdrTarget(address)
    if (skip) return null
    val fgObj = this["foreground"] as? JsonObject
    val fgArgv = fgObj?.stringArrayJoined("argv").orEmpty().ifBlank { stringArrayJoined("argv") }
    val statusInfo = extractStatusInfo()
    return HerdrTerminalEntry(
        address = address,
        name = stringOrNull("name").orEmpty(),
        title = stringOrNull("title").orEmpty(),
        cwd = stringOrNull("cwd").orEmpty(),
        agent = stringOrNull("agent").orEmpty(),
        state = state,
        status = statusInfo.status,
        fgName = fgObj?.stringOrNull("name").orEmpty(),
        fgArgv = fgArgv,
        reported = (this["reported"] as? JsonPrimitive)?.booleanOrNull ?: false,
        template = stringOrNull("template")?.trim().orEmpty(),
        statusApp = statusInfo.statusApp,
        statusState = statusInfo.statusState,
        cols = (this["cols"] as? JsonPrimitive)?.intOrNull?.coerceIn(0, 1000) ?: 0,
        rows = (this["rows"] as? JsonPrimitive)?.intOrNull?.coerceIn(0, 1000) ?: 0
    )
}

fun isHerdrAgentTerminal(entry: HerdrTerminalEntry): Boolean {
    val reportedAgent = !entry.status.isNullOrBlank() ||
        entry.statusState.isNotBlank() ||
        entry.statusApp.isNotBlank() ||
        entry.reported
    val fgBase = executableBasenameLower(entry.fgName)
    val directMatch = fgBase in HERDR_KNOWN_AGENT_NAMES ||
        executableBasenameLower(entry.template) in HERDR_KNOWN_AGENT_NAMES ||
        executableBasenameLower(entry.agent) in HERDR_KNOWN_AGENT_NAMES
    val launcherMatch = isRuntimeLauncher(fgBase) &&
        entry.fgArgv.isNotBlank() &&
        entry.fgArgv.trim().split(HERDR_WHITESPACE_REGEX).any(::tokenMatchesKnownAgent)
    return reportedAgent || directMatch || launcherMatch
}

internal fun executableBasenameLower(raw: String): String =
    raw.trim().trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\').lowercase()

private fun isRuntimeLauncher(fgBase: String): Boolean = fgBase.isEmpty() ||
    fgBase in HERDR_RUNTIME_LAUNCHERS ||
    fgBase == "python" ||
    fgBase.startsWith("python3") ||
    fgBase.startsWith("python2")

private fun tokenMatchesKnownAgent(token: String): Boolean {
    if (token.startsWith("-")) return false
    val base = executableBasenameLower(token)
    val dotIdx = base.lastIndexOf('.')
    val scriptBaseMatch = dotIdx > 0 &&
        base.substring(dotIdx + 1) in HERDR_SCRIPT_EXTENSIONS &&
        base.substring(0, dotIdx) in HERDR_KNOWN_AGENT_NAMES
    return base in HERDR_KNOWN_AGENT_NAMES || scriptBaseMatch
}

internal fun isPreferredBoardEntry(entry: HerdrTerminalEntry): Boolean = HERDR_PREFERRED_MARKERS.any { marker ->
    entry.name.contains(marker, ignoreCase = true) ||
        entry.title.contains(marker, ignoreCase = true) ||
        entry.fgArgv.contains(marker, ignoreCase = true)
}

private fun JsonObject.stringOrNull(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

private fun JsonObject.stringArrayJoined(key: String): String {
    val arr = this[key] as? JsonArray ?: return stringOrNull(key).orEmpty()
    return arr.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.contentOrNull }
        .joinToString(" ")
}

private fun JsonObject.extractStatusInfo(): HerdrStatusInfo {
    val raw = this["status"]
    return when (raw) {
        is JsonPrimitive -> HerdrStatusInfo(
            status = raw.takeIf { it.isString }?.contentOrNull?.trim()
                ?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) },
            statusApp = "",
            statusState = ""
        )
        is JsonObject -> HerdrStatusInfo(
            status = listOf("kind", "state", "text", "msg", "app").firstNotNullOfOrNull { key ->
                raw.stringOrNull(key)?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
            },
            statusApp = raw.stringOrNull("app")?.trim().orEmpty(),
            statusState = raw.stringOrNull("state")?.trim().orEmpty()
        )
        is JsonNull, null -> HerdrStatusInfo(null, "", "")
        else -> HerdrStatusInfo(null, "", "")
    }
}
