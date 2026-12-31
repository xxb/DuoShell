/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ssh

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

internal fun cwdBasename(cwd: String): String =
    cwd.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\').trim()

internal fun extractWatchOrCmdLabel(title: String, fgArgv: String): String? {
    val combined = listOf(title, fgArgv).filter { it.isNotBlank() }.joinToString(" ").trim()
    return when {
        combined.isEmpty() -> null
        combined.contains("watch-progress", ignoreCase = true) -> "watch-progress"
        else -> title.trim().takeIf { it.isNotEmpty() }
    }
}

fun computeHerdrTargetHint(entry: HerdrTerminalEntry): String = when {
    entry.name.isNotBlank() -> entry.name.trim()
    entry.title.isNotBlank() -> entry.title.trim()
    entry.fgArgv.isNotBlank() -> entry.fgArgv.trim()
    else -> cwdBasename(entry.cwd)
}

fun formatHerdrTargetLabel(entry: HerdrTerminalEntry): String {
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

internal fun stripHerdrAnsi(text: String): String =
    HERDR_ANSI_REGEX.replace(text, "").replace("\r\n", "\n").replace('\r', '\n')

fun compactHerdrScreenLines(rawText: String): List<HerdrBoardLine> {
    if (rawText.isBlank()) return emptyList()
    val lines = mutableListOf<HerdrBoardLine>()
    for (rawLine in rawText.lineSequence()) {
        val stripped = HERDR_ANSI_REGEX.replace(rawLine, "").trim()
        if (stripped.isEmpty() || HERDR_DIVIDER_REGEX.matches(stripped) || isHerdrFooterHintLine(stripped)) {
            continue
        }
        val withoutTailDashes = HERDR_TRAILING_DASHES_REGEX.replace(stripped, "").trim()
        if (withoutTailDashes.isNotEmpty()) {
            val collapsed = HERDR_MULTI_SPACE_REGEX.replace(withoutTailDashes, " · ")
            lines.add(HerdrBoardLine(text = collapsed, tone = classifyHerdrLineTone(collapsed)))
        }
    }
    return lines
}

fun classifyHerdrLineTone(line: String): HerdrLineTone {
    val trimmed = line.trim()
    val isHeader = trimmed.contains("AGENT WATCHER", ignoreCase = true) ||
        (trimmed.contains("异常") && trimmed.contains("pane", ignoreCase = true))
    val isAlert = HERDR_ALERT_MARKERS.any { trimmed.contains(it) } || HERDR_ALERT_WORD_REGEX.containsMatchIn(trimmed)
    val isActive = HERDR_ACTIVE_MARKERS.any { trimmed.contains(it, ignoreCase = true) }
    val isDone = HERDR_DONE_MARKERS.any { trimmed.contains(it, ignoreCase = true) }
    val isMuted = trimmed.contains("--- 近期事件") ||
        trimmed.contains("- 空闲") ||
        trimmed.contains("--") ||
        trimmed.startsWith("状态")
    return when {
        trimmed.isEmpty() -> HerdrLineTone.NORMAL
        isHeader -> HerdrLineTone.HEADER
        isAlert -> HerdrLineTone.ALERT
        isActive -> HerdrLineTone.ACTIVE
        isDone -> HerdrLineTone.DONE
        isMuted -> HerdrLineTone.MUTED
        else -> HerdrLineTone.NORMAL
    }
}

fun normalizeForEinkDedup(rawText: String): String {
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

private fun isHerdrFooterHintLine(line: String): Boolean {
    if (line.contains("q/Ctrl-C", ignoreCase = true)) return true
    return line.contains("退出") &&
        (line.contains("滚屏") || line.contains("Up/Down", ignoreCase = true) || line.contains("轮询"))
}
