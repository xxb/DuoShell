/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import dev.duoshell.app.platform.MonotonicClock
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

internal const val HERDR_BOARD_POLL_INTERVAL_MS = 3_500L
internal const val HERDR_BOARD_EINK_POLL_INTERVAL_MS = 6_000L
internal const val HERDR_BOARD_LIVE_METADATA_POLL_INTERVAL_MS = 10_000L
internal const val HERDR_BOARD_LIVE_EINK_METADATA_POLL_INTERVAL_MS = 12_000L
internal const val HERDR_LIVE_DEFAULT_COLS = 80
internal const val HERDR_LIVE_DEFAULT_ROWS = 24
internal const val HERDR_LIVE_EINK_FRAME_INTERVAL_MS = 1_500L
internal const val HERDR_LIVE_COLOR_FRAME_INTERVAL_MS = 33L
internal const val HERDR_BOARD_SSH_TIMEOUT_MS = 6_000L
internal const val HERDR_READER_DEFAULT_LINES = 1200
internal const val HERDR_READER_MAX_LINES = 2000
internal const val HERDR_READER_SSH_TIMEOUT_MS = 5_000L
internal const val HERDR_READER_MAX_OUTPUT_BYTES = MAX_OUT_OF_BAND_OUTPUT_BYTES

internal const val HERDR_SECTION_MISSING = "===HC_MISSING==="
internal const val HERDR_SECTION_LS = "===HC_LS==="
internal const val HERDR_SECTION_GET = "===HC_GET==="
internal const val HERDR_SECTION_READ_TARGET = "===HC_READ_TARGET==="
internal const val HERDR_SECTION_READ = "===HC_READ==="

private const val HERDR_READER_MIN_LINES = 50

internal const val HERDR_PATH_PREFIX =
    "\$HOME/.local/bin:\$HOME/.cargo/bin:/run/current-system/sw/bin:" +
        "\$HOME/.nix-profile/bin:/etc/profiles/per-user/\$(id -un 2>/dev/null || echo root)/bin:" +
        "/opt/homebrew/bin:/usr/local/bin:\$PATH"

internal val HERDR_TARGET_REGEX = Regex("^[A-Za-z0-9_./:-]{1,64}$")
internal val HERDR_SESSION_REGEX = Regex("^[A-Za-z0-9_.-]{1,64}$")

private val HERDR_DIVIDER_REGEX = Regex("^[-─═_=]{3,}$")
private val HERDR_TRAILING_DASHES_REGEX = Regex("""\s*-{3,}$""")
private val HERDR_MULTI_SPACE_REGEX = Regex(""" {3,}""")
private val HERDR_DEDUP_SPACE_REGEX = Regex("""[ \t]{2,}""")
private val HERDR_ANSI_REGEX = Regex("""\u001B(?:\[[0-9;?]*[ -/]*[@-~]|\][^\u0007\u001B]*(?:\u0007|\u001B\\))""")
private val HERDR_CLOCK_REGEX = Regex("""\b\d{2}:\d{2}:\d{2}\b""")
private val HERDR_POLL_COUNTER_REGEX = Regex("""#\d+""")
private val HERDR_SECONDS_REGEX = Regex("""\b\d+s\b""")
private val HERDR_ALERT_WORD_REGEX = Regex("""\b(?:ERROR|FATAL|PANIC|FAILED)\b""", RegexOption.IGNORE_CASE)

private val HERDR_ALERT_MARKERS = listOf("! 死循环", "! 永久卡死", "^ 卡住", "? 待批准")
private val HERDR_ACTIVE_MARKERS = listOf("* 正常", "* 运行", "working", "active")
private val HERDR_DONE_MARKERS = listOf("+ 完成", "done")
private val HERDR_PREFERRED_MARKERS = listOf("watch-progress", "watcher", "board")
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
private val HERDR_WHITESPACE_REGEX = Regex("\\s+")

private val herdrJson = Json { ignoreUnknownKeys = true }

data class HerdrTerminalEntry(
    val address: String,
    val name: String,
    val title: String,
    val cwd: String,
    val agent: String,
    val state: String,
    val status: String?,
    val fgName: String,
    val fgArgv: String = "",
    val reported: Boolean = false,
    val template: String = "",
    val statusApp: String = "",
    val statusState: String = "",
    val cols: Int = 0,
    val rows: Int = 0
)

internal data class HerdrReaderPayload(
    val title: String,
    val rawText: String,
    val isAgent: Boolean?
)

enum class HerdrLineTone {
    HEADER,
    ALERT,
    ACTIVE,
    DONE,
    MUTED,
    NORMAL
}

data class HerdrBoardLine(
    val text: String,
    val tone: HerdrLineTone
)

data class HerdrBoardSnapshot(
    val sessionId: String,
    val targetAddress: String,
    val targetHint: String,
    val targetLabel: String,
    val terminals: List<HerdrTerminalEntry>,
    val rawText: String,
    val compactLines: List<HerdrBoardLine>,
    val dedupKey: String,
    val sampledAtMs: Long,
    val targetCols: Int = 0,
    val targetRows: Int = 0
)

enum class HerdrBoardErrorKind {
    SSH_NOT_CONNECTED,
    SSH_CONNECTING,
    HC_MISSING,
    NO_LIVE_TERMINALS,
    TIMEOUT,
    READ_FAILED
}

class HerdrBoardException(
    val kind: HerdrBoardErrorKind,
    message: String,
    cause: Throwable? = null
) : IllegalStateException(message, cause)

internal fun isValidHerdrTarget(target: String): Boolean = !target.contains('\n') &&
    !target.contains('\r') &&
    HERDR_TARGET_REGEX.matches(target) &&
    !target.startsWith("-") &&
    !target.contains("..") &&
    target.split('/').none { it.isEmpty() || it == "." }

internal fun isValidHerdrSession(session: String): Boolean = !session.contains('\n') &&
    !session.contains('\r') &&
    HERDR_SESSION_REGEX.matches(session) &&
    !session.startsWith("-") &&
    session != "." &&
    session != ".."

/**
 * Builds a POSIX `/bin/sh -c '<inner>'` probe command compatible with POSIX and non-POSIX shells
 * (such as `fish`): `<inner>` intentionally contains zero single quotes (`'`) or backslashes (`\`).
 */
internal fun buildHerdrProbeCommand(target: String?): String {
    val validTarget = target?.takeIf(::isValidHerdrTarget)
    val inner = buildString {
        append("PATH=\"$HERDR_PATH_PREFIX\"; export PATH; ")
        append("command -v hc >/dev/null 2>&1 || { echo \"$HERDR_SECTION_MISSING\"; exit 0; }; ")
        append("echo \"$HERDR_SECTION_LS\"; hc ls --json 2>/dev/null || true")
        if (validTarget != null) {
            append("; echo \"$HERDR_SECTION_READ_TARGET\"; echo \"$validTarget\"")
            append("; echo \"$HERDR_SECTION_GET\"; hc get \"$validTarget\" --json 2>/dev/null || true")
            append("; echo \"$HERDR_SECTION_READ\"; hc read \"$validTarget\" --json 2>/dev/null || true")
        }
    }
    return "/bin/sh -c '$inner'"
}

internal fun buildHerdrReadCommand(target: String): String {
    require(isValidHerdrTarget(target)) { "Invalid hc target: $target" }
    val inner = buildString {
        append("PATH=\"$HERDR_PATH_PREFIX\"; export PATH; ")
        append("command -v hc >/dev/null 2>&1 || { echo \"$HERDR_SECTION_MISSING\"; exit 0; }; ")
        append("echo \"$HERDR_SECTION_READ_TARGET\"; echo \"$target\"; ")
        append("echo \"$HERDR_SECTION_GET\"; hc get \"$target\" --json 2>/dev/null || true; ")
        append("echo \"$HERDR_SECTION_READ\"; hc read \"$target\" --json 2>/dev/null || true")
    }
    return "/bin/sh -c '$inner'"
}

/**
 * Builds a fish-safe POSIX `/bin/sh -c '<inner>'` read-only observer command launching
 * `exec hc attach --observe "<target>"` under a TrueColor terminal environment.
 */
internal fun buildHerdrObserveCommand(target: String): String {
    require(isValidHerdrTarget(target)) { "Invalid hc target: $target" }
    val inner = buildString {
        append("PATH=\"$HERDR_PATH_PREFIX\"; export PATH; ")
        append("TERM=\"xterm-256color\"; export TERM; ")
        append("COLORTERM=\"truecolor\"; export COLORTERM; ")
        append("command -v hc >/dev/null 2>&1 || exit 127; ")
        append("exec hc attach --observe \"$target\"")
    }
    return "/bin/sh -c '$inner'"
}

/**
 * Builds a fish-safe POSIX `/bin/sh -c '<inner>'` command fetching `hc get` metadata and
 * `hc read` scrollback for [target], passing [session] via `HC_SESSION` environment export
 * (since `hc` does not accept `--session`).
 */
internal fun buildHerdrReaderFetchCommand(
    target: String,
    session: String? = null,
    lines: Int = HERDR_READER_DEFAULT_LINES
): String {
    require(isValidHerdrTarget(target)) { "Invalid hc target: $target" }
    val cleanSession = normalizeValidatedHerdrSession(session)
    val clampedLines = lines.coerceIn(HERDR_READER_MIN_LINES, HERDR_READER_MAX_LINES)
    val inner = buildString {
        append("PATH=\"$HERDR_PATH_PREFIX\"; export PATH; ")
        if (cleanSession != null) {
            append("HC_SESSION=\"$cleanSession\"; export HC_SESSION; ")
        }
        append("command -v hc >/dev/null 2>&1 || { echo \"$HERDR_SECTION_MISSING\"; exit 0; }; ")
        append("echo \"$HERDR_SECTION_GET\"; hc get \"$target\" --json 2>/dev/null || true; ")
        append("echo \"$HERDR_SECTION_READ\"; hc read \"$target\" --lines $clampedLines --json 2>/dev/null || true")
    }
    return "/bin/sh -c '$inner'"
}

internal fun parseHerdrTerminals(lsJson: String): List<HerdrTerminalEntry> {
    val trimmed = lsJson.trim()
    if (trimmed.isEmpty()) return emptyList()
    val root = runCatching { herdrJson.parseToJsonElement(trimmed) }.getOrNull() ?: return emptyList()
    val arr = (root as? JsonObject)?.get("terminals") as? JsonArray
        ?: (root as? JsonArray)
        ?: return emptyList()

    return arr.mapNotNull { el ->
        (el as? JsonObject)?.toHerdrTerminalEntry(requireLive = true)
    }
}

internal fun parseHerdrTerminalDetail(getJson: String): HerdrTerminalEntry? {
    val trimmed = getJson.trim()
    if (trimmed.isEmpty()) return null
    val root = runCatching { herdrJson.parseToJsonElement(trimmed) as? JsonObject }.getOrNull() ?: return null
    val targetObj = (root["terminal"] as? JsonObject) ?: root
    return targetObj.toHerdrTerminalEntry(requireLive = false)
}

internal fun isHerdrAgentTerminal(entry: HerdrTerminalEntry): Boolean {
    if (!entry.status.isNullOrBlank() ||
        entry.statusState.isNotBlank() ||
        entry.statusApp.isNotBlank() ||
        entry.reported
    ) {
        return true
    }

    val fgBase = executableBasenameLower(entry.fgName)
    if (fgBase in HERDR_KNOWN_AGENT_NAMES ||
        executableBasenameLower(entry.template) in HERDR_KNOWN_AGENT_NAMES ||
        executableBasenameLower(entry.agent) in HERDR_KNOWN_AGENT_NAMES
    ) {
        return true
    }

    return isRuntimeLauncher(fgBase) &&
        entry.fgArgv.isNotBlank() &&
        entry.fgArgv.trim().split(HERDR_WHITESPACE_REGEX).any(::tokenMatchesKnownAgent)
}

internal fun resolveHerdrTarget(
    terminals: List<HerdrTerminalEntry>,
    configuredTarget: String,
    hint: String
): HerdrTerminalEntry? {
    if (terminals.isEmpty()) return null
    val cleanTarget = configuredTarget.trim()
    if (cleanTarget.isNotEmpty()) {
        val exact = terminals.firstOrNull {
            it.address == cleanTarget || (it.name.isNotBlank() && it.name == cleanTarget)
        }
        if (exact != null) return exact
    }

    val cleanHint = hint.trim()
    if (cleanHint.isNotEmpty()) {
        matchHerdrTargetByHint(terminals, cleanHint)?.let { return it }
    }

    return terminals.firstOrNull(::isPreferredBoardEntry) ?: terminals.first()
}

private fun matchHerdrTargetByHint(terminals: List<HerdrTerminalEntry>, cleanHint: String): HerdrTerminalEntry? {
    val exactHint = terminals.firstOrNull {
        it.name.equals(cleanHint, ignoreCase = true) ||
            it.title.equals(cleanHint, ignoreCase = true) ||
            cwdBasename(it.cwd).equals(cleanHint, ignoreCase = true)
    }
    if (exactHint != null) return exactHint

    return terminals.firstOrNull {
        it.name.contains(cleanHint, ignoreCase = true) ||
            it.title.contains(cleanHint, ignoreCase = true) ||
            cwdBasename(it.cwd).contains(cleanHint, ignoreCase = true) ||
            it.fgArgv.contains(cleanHint, ignoreCase = true)
    }
}

internal fun computeHerdrTargetHint(entry: HerdrTerminalEntry): String = when {
    entry.name.isNotBlank() -> entry.name.trim()
    entry.title.isNotBlank() -> entry.title.trim()
    entry.fgArgv.isNotBlank() -> entry.fgArgv.trim()
    else -> cwdBasename(entry.cwd)
}

internal fun formatHerdrTargetLabel(entry: HerdrTerminalEntry): String {
    val descriptor = when {
        entry.name.isNotBlank() -> entry.name.trim()
        else -> extractWatchOrCmdLabel(entry.title, entry.fgArgv)
            ?: entry.fgName.takeIf { it.isNotBlank() }
            ?: cwdBasename(entry.cwd).takeIf { it.isNotBlank() }
            ?: entry.agent.takeIf { it.isNotBlank() }
    }?.take(24)
    return if (!descriptor.isNullOrBlank() && descriptor != entry.address) {
        "${entry.address} · $descriptor"
    } else {
        entry.address
    }
}

internal fun parseHerdrReadText(readJson: String): String? {
    val trimmed = readJson.trim()
    if (trimmed.isEmpty()) return null
    val obj = runCatching { herdrJson.parseToJsonElement(trimmed) as? JsonObject }.getOrNull() ?: return null
    val text = (obj["text"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull ?: return null
    return HERDR_ANSI_REGEX.replace(text, "")
        .replace("\r\n", "\n")
        .replace('\r', '\n')
}

internal fun compactHerdrScreenLines(rawText: String): List<HerdrBoardLine> {
    if (rawText.isBlank()) return emptyList()
    val lines = mutableListOf<HerdrBoardLine>()
    for (rawLine in rawText.lineSequence()) {
        val stripped = HERDR_ANSI_REGEX.replace(rawLine, "").trim()
        if (stripped.isEmpty()) continue
        if (HERDR_DIVIDER_REGEX.matches(stripped)) continue
        if (isHerdrFooterHintLine(stripped)) continue

        val withoutTailDashes = HERDR_TRAILING_DASHES_REGEX.replace(stripped, "").trim()
        if (withoutTailDashes.isEmpty()) continue
        val collapsed = HERDR_MULTI_SPACE_REGEX.replace(withoutTailDashes, " · ")
        lines.add(HerdrBoardLine(text = collapsed, tone = classifyHerdrLineTone(collapsed)))
    }
    return lines
}

internal fun classifyHerdrLineTone(line: String): HerdrLineTone {
    val trimmed = line.trim()
    if (trimmed.isEmpty()) return HerdrLineTone.NORMAL
    val isHeader = trimmed.contains("AGENT WATCHER", ignoreCase = true) ||
        (trimmed.contains("异常") && trimmed.contains("pane", ignoreCase = true))
    if (isHeader) return HerdrLineTone.HEADER
    if (HERDR_ALERT_MARKERS.any { trimmed.contains(it) } || HERDR_ALERT_WORD_REGEX.containsMatchIn(trimmed)) {
        return HerdrLineTone.ALERT
    }
    if (HERDR_ACTIVE_MARKERS.any { trimmed.contains(it, ignoreCase = true) }) {
        return HerdrLineTone.ACTIVE
    }
    if (HERDR_DONE_MARKERS.any { trimmed.contains(it, ignoreCase = true) }) {
        return HerdrLineTone.DONE
    }
    val isMuted = trimmed.contains("--- 近期事件") ||
        trimmed.contains("- 空闲") ||
        trimmed.contains("--") ||
        trimmed.startsWith("状态")
    return if (isMuted) HerdrLineTone.MUTED else HerdrLineTone.NORMAL
}

internal fun normalizeForEinkDedup(rawText: String): String {
    if (rawText.isBlank()) return ""
    return rawText.lineSequence()
        .map { rawLine ->
            val stripped = HERDR_ANSI_REGEX.replace(rawLine, "").trim()
            val masked = HERDR_CLOCK_REGEX.replace(stripped, "<TIME>")
                .let { HERDR_POLL_COUNTER_REGEX.replace(it, "#<N>") }
                .let { HERDR_SECONDS_REGEX.replace(it, "<SEC>") }
            HERDR_DEDUP_SPACE_REGEX.replace(masked, " ")
        }
        .filter { it.isNotEmpty() }
        .joinToString("\n")
}

internal data class HerdrProbeRequest(
    val sessionId: String,
    val configuredTarget: String,
    val configuredHint: String,
    val sampledAtMs: Long,
    val probeTargetOverride: String? = null
)

internal suspend fun probeHerdrBoard(
    sessionId: String,
    configuredTarget: String,
    configuredHint: String,
    sampledAtMs: Long,
    execCommand: suspend (String) -> Result<String>
): Result<HerdrBoardSnapshot> = probeHerdrBoard(
    request = HerdrProbeRequest(
        sessionId = sessionId,
        configuredTarget = configuredTarget,
        configuredHint = configuredHint,
        sampledAtMs = sampledAtMs
    ),
    execCommand = execCommand
)

internal suspend fun probeHerdrBoard(
    request: HerdrProbeRequest,
    execCommand: suspend (String) -> Result<String>
): Result<HerdrBoardSnapshot> {
    val requestedTarget = (request.probeTargetOverride ?: request.configuredTarget)
        .trim()
        .takeIf(::isValidHerdrTarget)
    val probeResult = execCommand(buildHerdrProbeCommand(requestedTarget))
    val probeOutput = probeResult.getOrElse { err ->
        return Result.failure(err)
    }

    val sections = splitTelemetrySections(probeOutput)
    if (sections.containsKey(HERDR_SECTION_MISSING)) {
        return Result.failure(HerdrBoardException(HerdrBoardErrorKind.HC_MISSING, "hc command not found"))
    }
    val lsJson = sections[HERDR_SECTION_LS].orEmpty().trim()
    if (lsJson.isBlank() || (!lsJson.startsWith("{") && !lsJson.startsWith("["))) {
        return Result.failure(HerdrBoardException(HerdrBoardErrorKind.READ_FAILED, "Invalid hc ls output"))
    }
    val terminals = parseHerdrTerminals(lsJson)
    val resolved = resolveHerdrTarget(
        terminals = terminals,
        configuredTarget = request.configuredTarget,
        hint = request.configuredHint
    ) ?: return Result.failure(HerdrBoardException(HerdrBoardErrorKind.NO_LIVE_TERMINALS, "No live hc terminals"))

    val screen = fetchHerdrResolvedScreen(sections, resolved, execCommand).getOrElse { err ->
        return Result.failure(err)
    }
    val targetCols = screen.detailEntry?.cols?.takeIf { it > 0 } ?: resolved.cols
    val targetRows = screen.detailEntry?.rows?.takeIf { it > 0 } ?: resolved.rows

    return Result.success(
        HerdrBoardSnapshot(
            sessionId = request.sessionId,
            targetAddress = resolved.address,
            targetHint = computeHerdrTargetHint(resolved),
            targetLabel = formatHerdrTargetLabel(resolved),
            terminals = terminals,
            rawText = screen.rawText,
            compactLines = compactHerdrScreenLines(screen.rawText),
            dedupKey = normalizeForEinkDedup(screen.rawText),
            sampledAtMs = request.sampledAtMs,
            targetCols = targetCols,
            targetRows = targetRows
        )
    )
}

private data class HerdrResolvedScreen(
    val rawText: String,
    val detailEntry: HerdrTerminalEntry?
)

private suspend fun fetchHerdrResolvedScreen(
    probeSections: Map<String, String>,
    resolved: HerdrTerminalEntry,
    execCommand: suspend (String) -> Result<String>
): Result<HerdrResolvedScreen> {
    val firstReadTarget = probeSections[HERDR_SECTION_READ_TARGET]?.trim().orEmpty()
    val firstReadMatches = firstReadTarget == resolved.address ||
        (resolved.name.isNotBlank() && firstReadTarget == resolved.name)
    if (firstReadMatches) {
        val initialText = probeSections[HERDR_SECTION_READ]?.let(::parseHerdrReadText)
        if (initialText != null) {
            return Result.success(
                HerdrResolvedScreen(
                    rawText = initialText,
                    detailEntry = probeSections[HERDR_SECTION_GET]?.let(::parseHerdrTerminalDetail)
                )
            )
        }
    }

    val followUpOutput = execCommand(buildHerdrReadCommand(resolved.address)).getOrElse { err ->
        return Result.failure(err)
    }
    val followSections = splitTelemetrySections(followUpOutput)
    if (followSections.containsKey(HERDR_SECTION_MISSING)) {
        return Result.failure(HerdrBoardException(HerdrBoardErrorKind.HC_MISSING, "hc command not found"))
    }
    val followText = followSections[HERDR_SECTION_READ]?.let(::parseHerdrReadText)
        ?: return Result.failure(
            HerdrBoardException(HerdrBoardErrorKind.READ_FAILED, "Failed to read hc terminal ${resolved.address}")
        )
    return Result.success(
        HerdrResolvedScreen(
            rawText = followText,
            detailEntry = followSections[HERDR_SECTION_GET]?.let(::parseHerdrTerminalDetail)
        )
    )
}

internal suspend fun sampleHerdrBoard(
    session: ShellSession,
    configuredTarget: String,
    configuredHint: String,
    monotonicNowMs: Long = MonotonicClock.nowMs(),
    probeTargetOverride: String? = null
): Result<HerdrBoardSnapshot> {
    val connState = session.state.value
    val activeSsh = session.activeTransportSession
    return when {
        session.canRunOutOfBandExec && activeSsh != null -> {
            probeHerdrBoard(
                request = HerdrProbeRequest(
                    sessionId = session.id,
                    configuredTarget = configuredTarget,
                    configuredHint = configuredHint,
                    sampledAtMs = monotonicNowMs,
                    probeTargetOverride = probeTargetOverride
                )
            ) { command ->
                session.execOutOfBand(command = command, timeoutMs = HERDR_BOARD_SSH_TIMEOUT_MS).map { out ->
                    check(
                        session.activeTransportSession === activeSsh && session.state.value == ConnectionState.CONNECTED
                    ) {
                        "SSH session state changed"
                    }
                    out
                }
            }
        }
        connState == ConnectionState.CONNECTING -> {
            Result.failure(HerdrBoardException(HerdrBoardErrorKind.SSH_CONNECTING, "Connecting SSH..."))
        }
        else -> {
            Result.failure(HerdrBoardException(HerdrBoardErrorKind.SSH_NOT_CONNECTED, "SSH not connected"))
        }
    }
}

internal suspend fun fetchHerdrReaderPayload(
    target: String,
    session: String? = null,
    lines: Int = HERDR_READER_DEFAULT_LINES,
    execCommand: suspend (String) -> Result<String>
): Result<HerdrReaderPayload> {
    if (!isValidHerdrTarget(target)) {
        return Result.failure(IllegalArgumentException("Invalid hc target: $target"))
    }
    val cleanSession = runCatching { normalizeValidatedHerdrSession(session) }.getOrElse { err ->
        return Result.failure(err)
    }

    val command = buildHerdrReaderFetchCommand(target = target, session = cleanSession, lines = lines)
    val rawOutput = try {
        execCommand(command).getOrElse { err ->
            if (err is CancellationException) throw err
            return Result.failure(err)
        }
    } catch (ce: CancellationException) {
        throw ce
    } catch (err: Throwable) {
        return Result.failure(err)
    }

    val sections = splitTelemetrySections(rawOutput)
    if (sections.containsKey(HERDR_SECTION_MISSING)) {
        return Result.failure(HerdrBoardException(HerdrBoardErrorKind.HC_MISSING, "hc command not found"))
    }
    val readJson = sections[HERDR_SECTION_READ].orEmpty()
    val rawText = parseHerdrReadText(readJson)
    if (rawText.isNullOrBlank()) {
        return Result.failure(
            HerdrBoardException(HerdrBoardErrorKind.READ_FAILED, "Failed to read hc terminal $target")
        )
    }

    val entry = sections[HERDR_SECTION_GET]?.let(::parseHerdrTerminalDetail)
    val isAgent = entry?.let(::isHerdrAgentTerminal)
    val title = if (entry != null) {
        entry.name.trim().ifBlank { entry.title.trim() }.ifBlank { entry.address }
    } else {
        target
    }

    return Result.success(
        HerdrReaderPayload(
            title = title,
            rawText = rawText,
            isAgent = isAgent
        )
    )
}

private data class HerdrStatusInfo(
    val status: String?,
    val statusApp: String,
    val statusState: String
)

private fun JsonObject.toHerdrTerminalEntry(requireLive: Boolean): HerdrTerminalEntry? {
    val state = stringOrNull("state").orEmpty()
    if (requireLive && !state.equals("live", ignoreCase = true)) return null
    val address = stringOrNull("address")?.trim().orEmpty()
    if (address.isEmpty() || !isValidHerdrTarget(address)) return null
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

internal fun normalizeValidatedHerdrSession(session: String?): String? {
    if (session == null || session.isBlank()) return null
    require(!session.contains('\n') && !session.contains('\r')) { "Invalid hc session: $session" }
    val trimmed = session.trim()
    require(isValidHerdrSession(trimmed)) { "Invalid hc session: $session" }
    return trimmed
}

private fun executableBasenameLower(raw: String): String =
    raw.trim().trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\').lowercase()

private fun isRuntimeLauncher(fgBase: String): Boolean = fgBase.isEmpty() ||
    fgBase in HERDR_RUNTIME_LAUNCHERS ||
    fgBase == "python" ||
    fgBase.startsWith("python3") ||
    fgBase.startsWith("python2")

private fun tokenMatchesKnownAgent(token: String): Boolean {
    if (token.startsWith("-")) return false
    val base = executableBasenameLower(token)
    if (base in HERDR_KNOWN_AGENT_NAMES) return true
    val dotIdx = base.lastIndexOf('.')
    if (dotIdx > 0 && base.substring(dotIdx + 1) in HERDR_SCRIPT_EXTENSIONS) {
        return base.substring(0, dotIdx) in HERDR_KNOWN_AGENT_NAMES
    }
    return false
}

private fun cwdBasename(cwd: String): String =
    cwd.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\').trim()

private fun isPreferredBoardEntry(entry: HerdrTerminalEntry): Boolean = HERDR_PREFERRED_MARKERS.any { marker ->
    entry.name.contains(marker, ignoreCase = true) ||
        entry.title.contains(marker, ignoreCase = true) ||
        entry.fgArgv.contains(marker, ignoreCase = true)
}

private fun isHerdrFooterHintLine(line: String): Boolean {
    if (line.contains("q/Ctrl-C", ignoreCase = true)) return true
    return line.contains("退出") &&
        (line.contains("滚屏") || line.contains("Up/Down", ignoreCase = true) || line.contains("轮询"))
}

private fun extractWatchOrCmdLabel(title: String, fgArgv: String): String? {
    val combined = listOf(title, fgArgv).filter { it.isNotBlank() }.joinToString(" ").trim()
    if (combined.isEmpty()) return null
    if (combined.contains("watch-progress", ignoreCase = true)) return "watch-progress"
    val cleanTitle = title.trim()
    return cleanTitle.takeIf { it.isNotEmpty() }
}

private fun JsonObject.stringOrNull(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

private fun JsonObject.stringArrayJoined(key: String): String {
    val arr = this[key] as? JsonArray ?: return stringOrNull(key).orEmpty()
    return arr.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.contentOrNull }
        .joinToString(" ")
}

private fun JsonObject.extractStatusInfo(): HerdrStatusInfo {
    val raw = this["status"] ?: return HerdrStatusInfo(null, "", "")
    if (raw is JsonNull) return HerdrStatusInfo(null, "", "")
    if (raw is JsonPrimitive) {
        val text = raw.takeIf { it.isString }
            ?.contentOrNull
            ?.trim()
            ?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
        return HerdrStatusInfo(status = text, statusApp = "", statusState = "")
    }
    if (raw is JsonObject) {
        val summary = listOf("kind", "state", "text", "msg", "app")
            .firstNotNullOfOrNull { key ->
                raw.stringOrNull(key)?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
            }
        return HerdrStatusInfo(
            status = summary,
            statusApp = raw.stringOrNull("app")?.trim().orEmpty(),
            statusState = raw.stringOrNull("state")?.trim().orEmpty()
        )
    }
    return HerdrStatusInfo(null, "", "")
}
