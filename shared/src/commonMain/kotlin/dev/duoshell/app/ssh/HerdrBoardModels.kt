/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ssh

const val HERDR_BOARD_POLL_INTERVAL_MS = 3_500L
const val HERDR_BOARD_EINK_POLL_INTERVAL_MS = 6_000L
const val HERDR_BOARD_LIVE_METADATA_POLL_INTERVAL_MS = 10_000L
const val HERDR_BOARD_LIVE_EINK_METADATA_POLL_INTERVAL_MS = 12_000L
const val HERDR_LIVE_DEFAULT_COLS = 80
const val HERDR_LIVE_DEFAULT_ROWS = 24
const val HERDR_LIVE_EINK_FRAME_INTERVAL_MS = 1_500L
const val HERDR_LIVE_COLOR_FRAME_INTERVAL_MS = 33L
const val HERDR_BOARD_SSH_TIMEOUT_MS = 6_000L
const val HERDR_READER_DEFAULT_LINES = 1200
const val HERDR_READER_MAX_LINES = 2000
const val HERDR_READER_SSH_TIMEOUT_MS = 5_000L
const val HERDR_READER_MAX_OUTPUT_BYTES = MAX_OUT_OF_BAND_OUTPUT_BYTES

const val HERDR_SECTION_MISSING = "===HC_MISSING==="
const val HERDR_SECTION_LS = "===HC_LS==="
const val HERDR_SECTION_GET = "===HC_GET==="
const val HERDR_SECTION_READ_TARGET = "===HC_READ_TARGET==="
const val HERDR_SECTION_READ = "===HC_READ==="

private const val HERDR_READER_MIN_LINES = 50

const val HERDR_PATH_PREFIX =
    "\$HOME/.local/bin:\$HOME/.cargo/bin:/run/current-system/sw/bin:" +
        "\$HOME/.nix-profile/bin:/etc/profiles/per-user/\$(id -un 2>/dev/null || echo root)/bin:" +
        "/opt/homebrew/bin:/usr/local/bin:\$PATH"

val HERDR_TARGET_REGEX = Regex("^[A-Za-z0-9_./:-]{1,64}$")
val HERDR_SESSION_REGEX = Regex("^[A-Za-z0-9_.-]{1,64}$")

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

data class HerdrReaderPayload(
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

data class HerdrProbeRequest(
    val sessionId: String,
    val configuredTarget: String,
    val configuredHint: String,
    val sampledAtMs: Long,
    val probeTargetOverride: String? = null
)

fun isValidHerdrTarget(target: String): Boolean = !target.contains('\n') &&
    !target.contains('\r') &&
    HERDR_TARGET_REGEX.matches(target) &&
    !target.startsWith("-") &&
    !target.contains("..") &&
    target.split('/').none { it.isEmpty() || it == "." }

fun isValidHerdrSession(session: String): Boolean = !session.contains('\n') &&
    !session.contains('\r') &&
    HERDR_SESSION_REGEX.matches(session) &&
    !session.startsWith("-") &&
    session != "." &&
    session != ".."

fun normalizeValidatedHerdrSession(session: String?): String? {
    if (session == null || session.isBlank()) return null
    require(!session.contains('\n') && !session.contains('\r')) { "Invalid hc session: $session" }
    val trimmed = session.trim()
    require(isValidHerdrSession(trimmed)) { "Invalid hc session: $session" }
    return trimmed
}

/**
 * Builds a POSIX `/bin/sh -c '<inner>'` probe command compatible with POSIX and non-POSIX shells
 * (such as `fish`): `<inner>` intentionally contains zero single quotes (`'`) or backslashes (`\`).
 */
fun buildHerdrProbeCommand(target: String?): String {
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

fun buildHerdrReadCommand(target: String): String {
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
fun buildHerdrObserveCommand(target: String): String {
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
fun buildHerdrReaderFetchCommand(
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
