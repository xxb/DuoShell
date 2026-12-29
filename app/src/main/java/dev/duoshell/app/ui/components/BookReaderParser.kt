/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import dev.duoshell.terminal.AnsiPalette
import dev.duoshell.terminal.TerminalEmulator
import dev.duoshell.terminal.TerminalPaletteRegistry
import dev.duoshell.terminal.TerminalPaletteSpec
import dev.duoshell.terminal.TerminalRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class BookTextStyle {
    PLAIN,
    BOLD,
    MUTED,
    CODE
}

enum class BookCalloutKind {
    NONE,
    WARNING,
    ERROR
}

enum class BookDiffLineKind {
    ADD,
    REMOVE,
    HUNK,
    META
}

enum class BookContentKind {
    AGENT,
    TERMINAL
}

enum class BookParagraphRole {
    BODY,
    USER_PROMPT,
    COMMAND
}

data class BookTextSpan(
    val text: String,
    val style: BookTextStyle,
    val isItalic: Boolean = false
)

sealed interface BookBlock {
    val anchorLineIndex: Int

    data class Heading(
        override val anchorLineIndex: Int,
        val level: Int,
        val spans: List<BookTextSpan>,
        val isProcessOnly: Boolean = false,
        val isToolProcess: Boolean = isProcessOnly
    ) : BookBlock

    data class Paragraph(
        override val anchorLineIndex: Int,
        val spans: List<BookTextSpan>,
        val isProcessOnly: Boolean = false,
        val role: BookParagraphRole = BookParagraphRole.BODY,
        val isToolProcess: Boolean = isProcessOnly
    ) : BookBlock

    data class BulletItem(
        override val anchorLineIndex: Int,
        val marker: String,
        val spans: List<BookTextSpan>,
        val isProcessOnly: Boolean = false,
        val isToolProcess: Boolean = isProcessOnly
    ) : BookBlock

    data class Quote(
        override val anchorLineIndex: Int,
        val spans: List<BookTextSpan>,
        val isProcessOnly: Boolean = false,
        val isToolProcess: Boolean = isProcessOnly
    ) : BookBlock

    data class CodeBlock(
        override val anchorLineIndex: Int,
        val language: String,
        val lines: List<String>,
        val isProcessOnly: Boolean = false,
        val isToolProcess: Boolean = isProcessOnly
    ) : BookBlock

    data class Divider(
        override val anchorLineIndex: Int
    ) : BookBlock
}

fun BookBlock.isProcessBlock(): Boolean = when (this) {
    is BookBlock.Heading -> isProcessOnly
    is BookBlock.Paragraph -> isProcessOnly
    is BookBlock.BulletItem -> isProcessOnly
    is BookBlock.Quote -> isProcessOnly
    is BookBlock.CodeBlock -> isProcessOnly
    is BookBlock.Divider -> false
}

fun BookBlock.isToolProcessBlock(): Boolean = when (this) {
    is BookBlock.Heading -> isToolProcess
    is BookBlock.Paragraph -> isToolProcess
    is BookBlock.BulletItem -> isToolProcess
    is BookBlock.Quote -> isToolProcess
    is BookBlock.CodeBlock -> isToolProcess
    is BookBlock.Divider -> false
}

fun BookBlock.toPlainCopyText(): String = when (this) {
    is BookBlock.Heading -> "${"#".repeat(level.coerceIn(1, 4))} ${spans.joinToString("") { it.text }}"
    is BookBlock.Paragraph -> spans.joinToString("") { it.text }
    is BookBlock.BulletItem -> "$marker ${spans.joinToString("") { it.text }}"
    is BookBlock.Quote -> "> ${spans.joinToString("") { it.text }}"
    is BookBlock.CodeBlock -> buildString {
        append("```")
        if (language.isNotEmpty()) append(language)
        append('\n')
        lines.forEach { line ->
            append(line)
            append('\n')
        }
        append("```")
    }
    is BookBlock.Divider -> "---"
}

data class BookTurn(
    val turnNumber: Int,
    val promptBlocks: List<BookBlock>,
    val progressSegments: List<List<BookBlock>>,
    val bodyBlocks: List<BookBlock>,
    val rawBlocks: List<BookBlock>
) {
    val hasProgressSegments: Boolean
        get() = progressSegments.isNotEmpty()

    val progressSegmentCount: Int
        get() = progressSegments.size

    fun toCopyPlainText(hideProcess: Boolean, includeProgress: Boolean): String {
        val parts = if (!hideProcess) {
            rawBlocks
        } else {
            buildList {
                addAll(promptBlocks)
                if (includeProgress) {
                    for (seg in progressSegments) {
                        addAll(seg)
                    }
                }
                addAll(bodyBlocks)
            }
        }
        return parts.filterNot { it is BookBlock.Divider }.joinToString("\n\n") { it.toPlainCopyText() }
    }
}

data class BookDocument(
    val title: String,
    val sourceLabel: String,
    val blocks: List<BookBlock>,
    val initialAnchorBlockIndex: Int = 0,
    val contentKind: BookContentKind = BookContentKind.TERMINAL,
    val turns: List<BookTurn> = emptyList()
) {
    val hasProcessBlocks: Boolean
        get() = blocks.any { it.isProcessBlock() }

    val defaultCompactMode: Boolean
        get() = contentKind == BookContentKind.AGENT

    fun visibleBlockEntries(compactMode: Boolean): List<Pair<Int, BookBlock>> {
        val out = ArrayList<Pair<Int, BookBlock>>(blocks.size)
        for (idx in blocks.indices) {
            val block = blocks[idx]
            if (compactMode && block.isProcessBlock()) continue
            if (block is BookBlock.Divider && (out.isEmpty() || out.last().second is BookBlock.Divider)) {
                continue
            }
            out.add(idx to block)
        }
        while (out.isNotEmpty() && out.last().second is BookBlock.Divider) {
            out.removeAt(out.lastIndex)
        }
        return out
    }

    fun resolveVisibleAnchorIndex(visibleEntries: List<Pair<Int, BookBlock>>): Int {
        if (visibleEntries.isEmpty()) return 0
        val idx = visibleEntries.indexOfFirst { it.first >= initialAnchorBlockIndex }
        return if (idx >= 0) idx else visibleEntries.lastIndex
    }

    fun toPlainText(hideProcess: Boolean): String {
        val visible = visibleBlockEntries(compactMode = hideProcess)
        return visible.joinToString("\n\n") { it.second.toPlainCopyText() }
    }
}

internal object BookReaderConstants {
    const val MAX_TERMINAL_HISTORY_LINES = 600
    const val MAX_AGENT_HISTORY_LINES = 1200
    const val MAX_COMPACT_AGENT_TURNS = 3
}

private object BookReaderPatterns {
    const val MIN_PROSE_JOIN_DISPLAY_COLS = 34
    const val MAX_BOLD_STANDALONE_TITLE_LEN = 64
    const val MIN_STANDALONE_TITLE_LEN = 2

    val ANSI_ESCAPE_REGEX = Regex(
        """\u001B(?:\[[0-9;?]*[ -/]*[@-~]|\][^\u0007\u001B\u009C\r\n]*(?:\u0007|\u001B\\|\u009C)?|[PX^_][^\u0007\u001B\u009C]*(?:\u0007|\u001B\\|\u009C)|[ -/]+[@-~]|[@-Z\\-_])|\u009B[0-9;?]*[ -/]*[@-~]"""
    )
    val STRAY_CONTROL_CHAR_REGEX = Regex("""[\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F]""")

    val HEADING_REGEX = Regex("""^(#{1,4})\s+(.+)$""")
    val UNORDERED_LIST_REGEX = Regex("""^\s*([-*+•◦▸▹])\s+(.+)$""")
    val ORDERED_LIST_REGEX = Regex("""^\s*(\d{1,3}[.)])\s+(.+)$""")
    val FENCE_REGEX = Regex("""^\s*```([^\s`]*)\s*$""")
    val DIVIDER_REGEX = Regex("""^\s*([-_*─━═]{3,})\s*$""")
    val HUNK_HEADER_REGEX = Regex("""^@@\s+-\d+(?:,\d+)?\s+\+\d+(?:,\d+)?\s+@@.*$""")
    val LINE_NUMBERED_CODE_REGEX = Regex("""^\s*(\d+)\s*([|│:\t→])\s*(.*)$""")
    val CLOCK_TIMESTAMP_REGEX = Regex("""^\s*\d{1,2}:\d{2}(?::\d{2})?(?:\s|$|[.,])""")
    val PIPE_SEPARATOR_ROW_REGEX = Regex("""^\|?[\s|:\-─━┼┬┴├┤═]+\|?$""")
    val ALIGNED_TABLE_COL_REGEX = Regex("""(?:\S| \S)+""")

    val ERROR_CALLOUT_PREFIX_REGEX =
        Regex("""^(?:ERROR|FATAL|PANIC|CRITICAL|DANGER)\s*[:\]!]""", RegexOption.IGNORE_CASE)
    val WARNING_CALLOUT_PREFIX_REGEX =
        Regex("""^(?:WARNING|WARN|CAUTION)\s*[:\]!]""", RegexOption.IGNORE_CASE)
    val ERROR_CALLOUT_TOKENS = listOf("[!ERROR]", "[!CAUTION]", "[!DANGER]", "[!BUG]", "❌", "🚫", "🛑", "❗")
    val WARNING_CALLOUT_TOKENS = listOf("[!WARNING]", "[!IMPORTANT]", "⚠️", "⚠")

    val DIFF_META_PREFIXES = listOf(
        "diff --git ",
        "diff -u ",
        "index ",
        "new file ",
        "deleted file ",
        "rename ",
        "similarity ",
        "Binary files ",
        "\\ No newline"
    )

    val HCT_KNOWN_FOOTER_MARKERS = listOf(
        "剩余 ",
        "▼ BOT",
        "✓ Copied",
        " ✓ ",
        "Codex",
        "Claude",
        "Antigravity",
        "OpenCode",
        "Freebuff",
        " Cdx ",
        " Clau ",
        " OC ",
        " Agy ",
        " Fb "
    )

    val AGENT_USER_PREFIXES = listOf("❯ ", "› ")
    val AGENT_USER_WORD_REGEX = Regex("""^(?:You|User):(?:\s+.*|$)""", RegexOption.IGNORE_CASE)
    val AGENT_GT_PROMPT_REGEX = Regex("""^>\s+\S.*$""")
    val USER_PROMPT_PREFIX_STRIP_REGEX = Regex(
        """^\s*(?:❯\s+|›\s+|>\s+|(?:you|user):(?:\s+|$))""",
        RegexOption.IGNORE_CASE
    )
    val SLASH_COMMAND_TOKEN_REGEX = Regex("""^(/[a-z][a-z0-9_-]*)(?:\s|$)""", RegexOption.IGNORE_CASE)
    val NON_DIALOGUE_SLASH_COMMANDS = setOf(
        "/compact",
        "/clear",
        "/reset",
        "/new",
        "/help",
        "/status",
        "/model",
        "/models",
        "/cost",
        "/usage",
        "/context",
        "/doctor",
        "/config",
        "/settings",
        "/permissions",
        "/login",
        "/logout",
        "/mcp",
        "/memory",
        "/vim",
        "/theme",
        "/fast",
        "/effort",
        "/resume",
        "/quit",
        "/exit",
        "/export",
        "/bug",
        "/terminal-setup",
        "/add-dir",
        "/ide",
        "/release-notes",
        "/upgrade",
        "/copy",
        "/history",
        "/sessions",
        "/stats"
    )
    val AGENT_ASSISTANT_PREFIXES = listOf("● ", "✦ ")
    val AGENT_ASSISTANT_WORD_REGEX = Regex("""^Assistant:(?:\s+.*|$)""", RegexOption.IGNORE_CASE)
    val COMPACTED_BANNER_REGEX = Regex("""^[─━═\s]*Conversation compacted[─━═\s]*$""", RegexOption.IGNORE_CASE)
    val COMPACTED_NOTICE_REGEX = Regex(
        """^(?:✓\s*)?(?:Conversation compacted|Context compacted|Compacted conversation|Compacted\s*\().*$""",
        RegexOption.IGNORE_CASE
    )
    val RESUME_CMD_REGEX = Regex(
        """^(?:agy\s+--conversation=|claude\s+--resume\s+|codex\s+resume\s+)\S+\s*$""",
        RegexOption.IGNORE_CASE
    )
    val TRAILING_OHMYZSH_PROMPT_REGEX = Regex("""^➜\s+\S+(?:\s+git:\([^)]+\))?\s*$""")
    val AGENT_CHROME_STATUS_TOKENS = listOf(
        "Orchestrator",
        "Gemini ",
        "Claude ",
        "Codex ",
        "Opus ",
        "Sonnet ",
        "Haiku ",
        "Antigravity ",
        "Agy ",
        "会话 ",
        "會話 ",
        "auto ·",
        "xhigh",
        "% left",
        "context left"
    )
    const val MIN_PROMPT_ACCENT_CHROMA = 24
    val INLINE_CODE_INDEXED_COLORS = setOf(6, 12, 14)
    val BOLD_HEADING_FORBIDDEN_ENDINGS = setOf(',', ';', '，', '.', '。', '!', '！')
    const val MAX_BOLD_QUESTION_HEADING_LEN = 28
    val SENTENCE_TERMINATORS = setOf('。', '！', '？', '.', '!', '?', ':', '：')
    val NO_SPACE_WRAP_TRAILERS = setOf('-', '/', '_', '=', ':', '(', '[')

    val GUTTER_BAR_CHARS = setOf('┃', '▎', '▍', '▌', '▋', '▊', '▉', '▏')
    val NON_BRAILLE_SPINNER_CHARS = setOf(
        '◜', '◝', '◞', '◟', '◠', '◡', '◐', '◓', '◑', '◒', '◴', '◷', '◶', '◵', '✻'
    )

    val AGENT_MARKER_STRIP_PREFIXES = listOf(
        "● ", "○ ", "◇ ", "◈ ", "▸ ", "▾ ", "▹ ", "• ", "◦ ", "✽ ", "✢ ", "✻ ", "· ", "✦ ", "∴ "
    )
    val STYLED_PROCESS_MARKERS = listOf("● ", "○ ", "◈ ", "◇ ", "• ", "▸ ", "✦ ")
    val MUTED_TAIL_MARKERS = listOf("● ", "○ ", "◈ ", "• ")
    val STYLED_PROCESS_VERBS = listOf(
        "Used ",
        "Scheduling ",
        "Scheduled ",
        "Reading ",
        "Searching ",
        "Searched ",
        "Running ",
        "Ran ",
        "Editing ",
        "Edited ",
        "Updated ",
        "Writing ",
        "Wrote ",
        "Calling ",
        "Invoking ",
        "Launching ",
        "Subagent ",
        "Explored "
    )
    const val MAX_MUTED_TAIL_HEADER_CHARS = 32
    const val MIN_MUTED_TAIL_NON_SPACE_CHARS = 3

    val THINKING_EXACT_REGEX = Regex("""^(?:Thought|Thinking)(?:$|\s*:|\s*\(|\.{3}|…|\s+for\b|\s+step\b).*""")
    val REASONING_EXACT_REGEX = Regex("""^Reasoning(?:$|(?:\s*:|\.{3}|…|\s+for\s+\d).*)""")
    val PREFIXED_THOUGHT_REGEX = Regex("""^(?:[▸▾○●◇]\s*(?:Thought|Thinking)\b|💭).*""")
    val TOOL_CALL_PAREN_REGEX = Regex(
        """^(?:Bash|Read|Edit|Write|Glob|Grep|MultiEdit|WebFetch|WebSearch|NotebookEdit|Task|Agent|TodoWrite|ApplyPatch|RunCommand)\("""
    )
    val MARKED_GENERIC_TOOL_CALL_REGEX = Regex(
        """^(?:●|○|◈|◇)\s+[A-Za-z][A-Za-z0-9_.-]{1,31}\((?:[^()]|\([^()]*\))*(?:\)|\.{3}|…)\s*$"""
    )
    val TOOL_ACTION_PREFIXES = listOf(
        "Reading ",
        "Searching ",
        "Scheduling ",
        "Running ",
        "Editing ",
        "Writing ",
        "Updating ",
        "Listing ",
        "Tool ",
        "Calling ",
        "Ran ",
        "Executed "
    )
    val EXPLORED_REGEX = Regex("""^Explored(?:\b|$).*""")
    val SPINNER_PHRASE_REGEX = Regex("""^(?:Working|Thinking|Generating|Scheduling)(?:\.{3}|…)$""")
    val SUBSTEP_PREFIXES = listOf("↳", "└ ", "├ ", "⎿")
    val MORE_ACTIONS_REGEX = Regex(
        """^(?:…|\.{3})\s*\d+\s+more\s+actions?(?:\s*\((?:[^()]|\([^()]*\))*\)){0,2}\s*(?:…|\.{3})?\s*$""",
        RegexOption.IGNORE_CASE
    )
    val COLLAPSED_SUMMARY_COUNT_REGEX = Regex(
        """^(?:…|\.{3})\s*\d+\s+more\s+(?:steps?|tools?|reads?|edits?|commands?|calls?|files?|search(?:es)?|messages?|items?)(?:\s*\((?:[^()]|\([^()]*\))*\)){0,2}\s*(?:…|\.{3})?\s*$""",
        RegexOption.IGNORE_CASE
    )
    val PLUS_LINES_REGEX = Regex(
        """^(?:(?:…|\.{3})\s*\+\d+\s+lines?\b.*|\(\+\d+\s+more\s+lines?\))$""",
        RegexOption.IGNORE_CASE
    )
    val EXPAND_HINT_SUFFIX_REGEX = Regex(
        """\((?:press\s+)?(?:(?:ctrl\+[a-z]|tab|enter)\s+to\s+(?:expand|collapse|toggle|view|show(?:\s+\S[^()]{0,39})?)|esc\s+to\s+(?:interrupt|cancel))\)\s*$""",
        RegexOption.IGNORE_CASE
    )
    val HINT_QUOTE_CHARS = setOf('"', '\'', '`', '“', '‘', '「', '『')
    val QUOTED_HINT_REGEX = Regex(
        """["'`“‘「『]\((?:press\s+)?(?:ctrl\+|tab|enter|esc\s+)""",
        RegexOption.IGNORE_CASE
    )
    private const val COUNTED_RUNTIME_TOOL_PREFIX =
        """^(?:Scheduled|Cancelled|Canceled|Spawned|Killed|Called|Invoked|Ran|Used)\s+\d+\s+(?:timers?|schedules?|commands?|tools?|agents?|subagents?|workers?|tasks?|calls?|skills?)"""
    val COUNTED_RUNTIME_TOOL_PREFIX_REGEX = Regex(
        """$COUNTED_RUNTIME_TOOL_PREFIX\b""",
        RegexOption.IGNORE_CASE
    )
    val AGENT_TIMER_OR_RUNTIME_TOOL_REGEX = Regex(
        """$COUNTED_RUNTIME_TOOL_PREFIX(?:\s*\((?:[^()]|\([^()]*\))*\)\s*\.?|\s*\((?:[^()]|\([^()]*\))*(?:\.{3}|…)\s*)?\.?\s*$""",
        RegexOption.IGNORE_CASE
    )
    val SHORT_COUNTED_FILE_TOOL_REGEX = Regex(
        """^(?:Read|Edited|Wrote|Created|Deleted|Listed|Searched|Fetched|Checked|Explored)\s+\d+\s+(?:files?|lines?|matches?|results?|directories|folders?|urls?|checks?)\s*(?:\([^)]*\))?\.?\s*$""",
        RegexOption.IGNORE_CASE
    )

    val BARE_SHELL_PROMPT_REGEX = Regex("""^\s{0,2}(?:\$|%|❯|λ)\s+\S.*$""")
    val USER_HOST_PROMPT_REGEX = Regex(
        """^[A-Za-z0-9_.-]+@[A-Za-z0-9_.-]+(?::[^\n]{0,60}[$%#❯λ]|\s+[^\n]{0,60}[$%❯λ])\s+\S.*$"""
    )
    val PATH_PROMPT_REGEX = Regex("""^(?:~|/|\./)[^\s]{0,80}\s+[$%❯λ]\s+\S.*$""")
    val BRACKET_PROMPT_REGEX = Regex(
        """^(?:\[[^\]\n]{1,60}\]\s*(?:[^\s]{0,60}\s+)?[$%#❯λ]|\([^)\n]{1,40}\)\s*(?:[^\s]{0,60}\s+)?[$%❯λ])\s+\S.*$"""
    )
}

private data class RawReaderLine(
    val inLive: Boolean,
    val runs: List<BookTextSpan>,
    val precededByHorizontalRule: Boolean = false,
    val uniformAccentFgToken: Int? = null,
    val strippedBoxEdge: Boolean = false
) {
    val plainText: String by lazy(LazyThreadSafetyMode.NONE) {
        runs.joinToString("") { it.text }
    }
}

private data class AgentStructuredResult(
    val blocks: List<BookBlock>,
    val anchorIndex: Int,
    val turns: List<BookTurn>
)

private data class CapturedRow(
    val inLive: Boolean,
    val wrapped: Boolean,
    val spans: List<BookTextSpan>,
    val touchesRightEdge: Boolean = false,
    val uniformAccentFgToken: Int? = null
) {
    val plainText: String by lazy(LazyThreadSafetyMode.NONE) {
        spans.joinToString("") { it.text }
    }
}

private data class EmulatorSnapshot(
    val rows: List<CapturedRow>,
    val cols: Int,
    val screenRows: Int,
    val looksLikeHct: Boolean
)

private enum class ParsedBlockRole {
    NORMAL,
    USER_PROMPT,
    ASSISTANT_MARKER,
    PROCESS,
    SHELL_COMMAND,
    DIVIDER
}

private data class ParsedBlockEntry(
    val block: BookBlock,
    val role: ParsedBlockRole,
    val turnIndex: Int = 0
)

private enum class BlankDiffAction {
    RESET_HUNK,
    KEEP_HUNK
}

private data class BuildDocumentSpec(
    val title: String,
    val sourceLabel: String,
    val anchorLineIndex: Int,
    val contentKind: BookContentKind,
    val hasLiveMarker: Boolean
)

object BookReaderParser {
    fun parsePlainText(
        rawText: String,
        title: String,
        sourceLabel: String = "herdr-core",
        contentKindHint: BookContentKind? = null,
        maxHistoryLines: Int = BookReaderConstants.MAX_TERMINAL_HISTORY_LINES
    ): BookDocument {
        val rawLines = PlainTextCleaner.preparePlainRawLines(
            rawText = rawText,
            contentKindHint = contentKindHint,
            maxHistoryLines = maxHistoryLines
        )
        val resolvedKind = contentKindHint ?: ReaderClassifierHelper.inferBookContentKind(rawLines)
        val cleanedLines = if (resolvedKind == BookContentKind.AGENT) {
            AgentTranscriptCleaner.stripAgentChromeAndBanners(rawLines)
        } else {
            rawLines
        }
        val cappedLines = PlainTextCleaner.capHistoryLines(
            rawLines = cleanedLines,
            resolvedKind = resolvedKind,
            contentKindHint = contentKindHint,
            requestedMaxLines = maxHistoryLines
        )
        return ReaderBlockParser.buildBookDocument(
            rawLines = cappedLines,
            spec = BuildDocumentSpec(
                title = title.ifBlank { "终端阅读" },
                sourceLabel = sourceLabel.ifBlank { "herdr-core" },
                anchorLineIndex = 0,
                contentKind = resolvedKind,
                hasLiveMarker = false
            )
        )
    }

    fun extractFromEmulator(
        emulator: TerminalEmulator,
        sessionTitle: String,
        palette: TerminalPaletteSpec = TerminalPaletteRegistry.EINK_MONOCHROME,
        contentKindHint: BookContentKind? = null
    ): BookDocument {
        val scanLimit = if (contentKindHint == BookContentKind.TERMINAL) {
            BookReaderConstants.MAX_TERMINAL_HISTORY_LINES
        } else {
            BookReaderConstants.MAX_AGENT_HISTORY_LINES
        }
        val snapshot = emulator.withLock {
            EmulatorCaptureHelper.captureEmulatorRows(this, palette, scanLimit)
        }
        return buildDocumentFromSnapshot(
            snapshot = snapshot,
            title = sessionTitle,
            sourceLabelOverride = null,
            contentKindHint = contentKindHint,
            hasLiveMarker = true
        )
    }

    /**
     * Parses raw ANSI bytes captured from a read-only `hc connect` -> `terminal.attach` stream
     * using an off-screen [TerminalEmulator]. Returns `null` if the stream enters alternate-screen
     * mode or yields no extractable content so callers can fall back to `hc read`.
     */
    fun parseStyledAnsiStream(
        ansiBytes: ByteArray,
        cols: Int,
        rows: Int,
        title: String,
        contentKindHint: BookContentKind? = null
    ): BookDocument? {
        if (ansiBytes.isEmpty()) return null
        val offscreen = TerminalEmulator(
            initialCols = cols.coerceIn(20, 400),
            initialRows = rows.coerceIn(6, 200),
            maxScrollback = 4000
        )
        offscreen.processBytes(ansiBytes, 0, ansiBytes.size)
        if (offscreen.isAlternateScreenActive) return null
        val snapshot = offscreen.withLock {
            EmulatorCaptureHelper.captureEmulatorRows(
                emulator = this,
                palette = TerminalPaletteRegistry.EINK_MONOCHROME,
                maxScanRows = BookReaderConstants.MAX_AGENT_HISTORY_LINES
            )
        }
        val doc = buildDocumentFromSnapshot(
            snapshot = snapshot,
            title = title,
            sourceLabelOverride = "herdr-core",
            contentKindHint = contentKindHint,
            hasLiveMarker = false
        )
        return doc.takeIf { it.blocks.isNotEmpty() }
    }

    private fun buildDocumentFromSnapshot(
        snapshot: EmulatorSnapshot,
        title: String,
        sourceLabelOverride: String?,
        contentKindHint: BookContentKind?,
        hasLiveMarker: Boolean
    ): BookDocument {
        val rawLines = EmulatorCaptureHelper.cleanPhysicalRows(snapshot)
        val resolvedKind = contentKindHint ?: ReaderClassifierHelper.inferBookContentKind(rawLines)
        val cleanedLines = if (resolvedKind == BookContentKind.AGENT) {
            AgentTranscriptCleaner.stripAgentChromeAndBanners(rawLines)
        } else {
            rawLines
        }
        val finalLines = if (
            resolvedKind == BookContentKind.TERMINAL &&
            cleanedLines.size > BookReaderConstants.MAX_TERMINAL_HISTORY_LINES
        ) {
            cleanedLines.takeLast(BookReaderConstants.MAX_TERMINAL_HISTORY_LINES)
        } else {
            cleanedLines
        }
        val firstLive = if (hasLiveMarker) {
            finalLines.indexOfFirst { it.inLive }.let { if (it < 0) 0 else it }
        } else {
            0
        }
        val sourceLabel = sourceLabelOverride ?: if (snapshot.looksLikeHct) {
            "终端屏幕提取 (已去框)"
        } else {
            "终端输出提取"
        }
        return ReaderBlockParser.buildBookDocument(
            rawLines = finalLines,
            spec = BuildDocumentSpec(
                title = title.ifBlank { "终端阅读" },
                sourceLabel = sourceLabel,
                anchorLineIndex = firstLive,
                contentKind = resolvedKind,
                hasLiveMarker = hasLiveMarker
            )
        )
    }
}

private object PlainTextCleaner {
    fun preparePlainRawLines(
        rawText: String,
        contentKindHint: BookContentKind?,
        maxHistoryLines: Int
    ): List<RawReaderLine> {
        if (rawText.isEmpty()) return emptyList()
        val stripped = stripAnsiSequences(rawText)
        val normalized = stripped.replace("\r\n", "\n").replace('\r', '\n')
        val splitLines = normalized.split('\n').dropLastWhile { it.isBlank() }
        if (splitLines.isEmpty()) return emptyList()

        val preCap = resolvePreScanLimit(contentKindHint, maxHistoryLines)
        val windowed = if (splitLines.size > preCap) splitLines.takeLast(preCap) else splitLines
        val cleanedChrome = stripOptionalHctChrome(windowed)
        return cleanPlainLinesPreservingFences(cleanedChrome)
    }

    fun capHistoryLines(
        rawLines: List<RawReaderLine>,
        resolvedKind: BookContentKind,
        contentKindHint: BookContentKind?,
        requestedMaxLines: Int
    ): List<RawReaderLine> {
        val effectiveLimit = resolveEffectiveMaxLines(resolvedKind, contentKindHint, requestedMaxLines)
        return if (rawLines.size > effectiveLimit) rawLines.takeLast(effectiveLimit) else rawLines
    }

    private fun resolvePreScanLimit(contentKindHint: BookContentKind?, requestedMaxLines: Int): Int = when {
        requestedMaxLines != BookReaderConstants.MAX_TERMINAL_HISTORY_LINES -> requestedMaxLines.coerceAtLeast(1)
        contentKindHint == BookContentKind.TERMINAL -> BookReaderConstants.MAX_TERMINAL_HISTORY_LINES
        else -> BookReaderConstants.MAX_AGENT_HISTORY_LINES
    }

    private fun resolveEffectiveMaxLines(
        resolvedKind: BookContentKind,
        contentKindHint: BookContentKind?,
        requestedMaxLines: Int
    ): Int = when {
        requestedMaxLines != BookReaderConstants.MAX_TERMINAL_HISTORY_LINES -> requestedMaxLines.coerceAtLeast(1)
        contentKindHint == BookContentKind.AGENT || resolvedKind == BookContentKind.AGENT ->
            BookReaderConstants.MAX_AGENT_HISTORY_LINES
        else -> BookReaderConstants.MAX_TERMINAL_HISTORY_LINES
    }

    private fun stripAnsiSequences(text: String): String {
        val noEscapes = BookReaderPatterns.ANSI_ESCAPE_REGEX.replace(text, "")
        return BookReaderPatterns.STRAY_CONTROL_CHAR_REGEX.replace(noEscapes, "")
    }

    private fun stripOptionalHctChrome(lines: List<String>): List<String> {
        val firstNonBlank = lines.indexOfFirst { it.isNotBlank() }
        if (firstNonBlank < 0) return lines
        val header = lines[firstNonBlank]
        val looksLikeHctHeader = header.contains('⏏') &&
            (header.contains("[ ? ]") || header.contains('╱') || header.contains('▾') || header.contains('▴'))
        if (!looksLikeHctHeader) return lines

        val lastNonBlank = lines.indexOfLast { it.isNotBlank() }
        val midRange = (lines.size / 2 - 1)..(lines.size / 2 + 1)
        val out = ArrayList<String>(lines.size)
        for ((idx, line) in lines.withIndex()) {
            if (idx == firstNonBlank) continue
            if (idx == lastNonBlank && EmulatorCaptureHelper.isLikelyHctBottomRow(line)) continue
            out.add(stripPlainHctEdgeTabs(line, isMidRow = idx in midRange))
        }
        return out
    }

    private fun stripPlainHctEdgeTabs(line: String, isMidRow: Boolean): String {
        var result = line
        if (result.startsWith("‹ ") || result.startsWith(" ‹")) {
            result = result.drop(2)
        } else if (isMidRow && result.startsWith("‹")) {
            result = result.drop(1)
        }
        if (result.endsWith(" ›") || result.endsWith("› ")) {
            result = result.dropLast(2).trimEnd()
        } else if (isMidRow && result.endsWith("›")) {
            result = result.dropLast(1).trimEnd()
        }
        return result
    }

    private data class FenceCleanState(
        var inFence: Boolean = false,
        var boxedFence: Boolean = false,
        var pendingHorizontalRule: Boolean = false
    )

    private fun cleanPlainLinesPreservingFences(lines: List<String>): List<RawReaderLine> {
        val out = ArrayList<RawReaderLine>(lines.size)
        val state = FenceCleanState()
        for (line in lines) {
            processPlainLine(line, state)?.let { out.add(it) }
        }
        return out
    }

    private fun processPlainLine(line: String, state: FenceCleanState): RawReaderLine? {
        if (state.inFence) {
            return processPlainFenceBodyLine(line, state)
        }
        if (EmulatorCaptureHelper.isHorizontalBoxRule(line)) {
            state.pendingHorizontalRule = true
            return null
        }
        val cleanedMeta = EmulatorCaptureHelper.cleanLogicalSpansWithMeta(
            listOf(BookTextSpan(line, BookTextStyle.PLAIN))
        ) ?: return null
        val cleaned = cleanedMeta.runs
        val plain = cleaned.joinToString("") { it.text }
        if (BookReaderPatterns.FENCE_REGEX.matches(plain)) {
            state.inFence = true
            state.boxedFence = line.trimStart().firstOrNull() in listOf('│', '┃', '║')
        }
        val precededByRule = state.pendingHorizontalRule && plain.isNotBlank()
        if (plain.isNotBlank()) {
            state.pendingHorizontalRule = false
        }
        return RawReaderLine(
            inLive = false,
            runs = cleaned,
            precededByHorizontalRule = precededByRule,
            strippedBoxEdge = cleanedMeta.strippedBoxEdge
        )
    }

    private fun processPlainFenceBodyLine(line: String, state: FenceCleanState): RawReaderLine? {
        val runs = if (state.boxedFence) {
            EmulatorCaptureHelper.cleanLogicalSpans(listOf(BookTextSpan(line, BookTextStyle.PLAIN))) ?: return null
        } else {
            listOf(BookTextSpan(line.trimEnd(), BookTextStyle.PLAIN))
        }
        val trimmed = runs.joinToString("") { it.text }.trim()
        if (trimmed.length >= 3 && trimmed.all { it == '`' }) {
            state.inFence = false
            state.boxedFence = false
        }
        state.pendingHorizontalRule = false
        return RawReaderLine(inLive = false, runs = runs)
    }
}

private object EmulatorCaptureHelper {
    fun captureEmulatorRows(
        emulator: TerminalEmulator,
        palette: TerminalPaletteSpec,
        maxScanRows: Int
    ): EmulatorSnapshot {
        val buf = emulator.activeBuffer
        val sbSize = buf.scrollbackSize
        val screenRows = emulator.rows
        val cols = emulator.cols
        val totalAvailable = sbSize + screenRows
        val startOffset = (totalAvailable - maxScanRows).coerceAtLeast(0)

        val rowsOut = ArrayList<CapturedRow>(totalAvailable - startOffset)
        for (absIdx in startOffset until totalAvailable) {
            val isLive = absIdx >= sbSize
            val visibleIdx = if (isLive) absIdx - sbSize else 0
            val scrollOffset = if (isLive) 0 else sbSize - absIdx
            val rowObj = buf.getVisibleRow(visibleIdx, scrollOffset)
            val extracted = extractRowSpans(rowObj, cols, palette)
            rowsOut.add(
                CapturedRow(
                    inLive = isLive,
                    wrapped = rowObj.wrapped,
                    spans = extracted.spans,
                    touchesRightEdge = extracted.touchesRightEdge,
                    uniformAccentFgToken = extracted.uniformAccentFgToken
                )
            )
        }

        val firstLiveRowText = rowsOut.firstOrNull { it.inLive }?.plainText.orEmpty()
        val looksLikeHct = emulator.isAlternateScreenActive &&
            firstLiveRowText.contains('⏏') &&
            (
                firstLiveRowText.contains("[ ? ]") ||
                    firstLiveRowText.contains('▾') ||
                    firstLiveRowText.contains('▴') ||
                    firstLiveRowText.contains('╱') ||
                    firstLiveRowText.contains('?')
                )

        return EmulatorSnapshot(
            rows = rowsOut,
            cols = cols,
            screenRows = screenRows,
            looksLikeHct = looksLikeHct
        )
    }

    fun cleanPhysicalRows(snapshot: EmulatorSnapshot): List<RawReaderLine> {
        val filteredRows = stripHctChromeRows(snapshot)
        val joined = ArrayList<RawReaderLine>(filteredRows.size)
        val pending = PendingLogicalRow()
        var pendingHorizontalRule = false

        for (row in filteredRows) {
            pending.appendRow(row)
            if (!row.wrapped) {
                pendingHorizontalRule = flushPhysicalLogicalLine(
                    pending = pending,
                    pendingHorizontalRule = pendingHorizontalRule,
                    joined = joined
                )
                pending.reset()
            }
        }
        if (pending.spans.isNotEmpty()) {
            flushPhysicalLogicalLine(
                pending = pending,
                pendingHorizontalRule = pendingHorizontalRule,
                joined = joined
            )
        }
        return joined
    }

    private class PendingLogicalRow {
        val spans = mutableListOf<BookTextSpan>()
        var inLive = false
        var hasNonBlankRow = false
        var uniformAccentFgToken: Int? = null

        fun appendRow(row: CapturedRow) {
            if (spans.isEmpty() && row.inLive) {
                inLive = true
            } else if (row.inLive) {
                inLive = true
            }
            if (row.plainText.isNotBlank()) {
                if (!hasNonBlankRow) {
                    hasNonBlankRow = true
                    uniformAccentFgToken = row.uniformAccentFgToken
                } else if (uniformAccentFgToken != row.uniformAccentFgToken) {
                    uniformAccentFgToken = null
                }
            }
            for (span in row.spans) {
                appendMergedSpan(spans, span.text, span.style, span.isItalic)
            }
        }

        fun reset() {
            spans.clear()
            inLive = false
            hasNonBlankRow = false
            uniformAccentFgToken = null
        }
    }

    private fun flushPhysicalLogicalLine(
        pending: PendingLogicalRow,
        pendingHorizontalRule: Boolean,
        joined: MutableList<RawReaderLine>
    ): Boolean {
        val rawPlain = pending.spans.joinToString("") { it.text }
        if (isHorizontalBoxRule(rawPlain)) return true
        val cleanedMeta = cleanLogicalSpansWithMeta(pending.spans) ?: return pendingHorizontalRule
        val cleaned = cleanedMeta.runs
        val plain = cleaned.joinToString("") { it.text }
        val precededByRule = pendingHorizontalRule && plain.isNotBlank()
        joined.add(
            RawReaderLine(
                inLive = pending.inLive,
                runs = cleaned,
                precededByHorizontalRule = precededByRule,
                uniformAccentFgToken = if (plain.isNotBlank()) pending.uniformAccentFgToken else null,
                strippedBoxEdge = cleanedMeta.strippedBoxEdge
            )
        )
        return if (plain.isNotBlank()) false else pendingHorizontalRule
    }

    fun isHorizontalBoxRule(text: String): Boolean {
        val trimmed = text.trim()
        return trimmed.length >= 6 && trimmed.all { it == '─' || it == '━' || it == '═' || it.isWhitespace() } &&
            trimmed.count { it == '─' || it == '━' || it == '═' } >= 6
    }

    fun isLikelyHctBottomRow(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return true
        if (trimmed.all { it == '─' || it == '━' || it.isWhitespace() }) return true
        val padded = " $trimmed "
        return BookReaderPatterns.HCT_KNOWN_FOOTER_MARKERS.any { padded.contains(it) || trimmed.contains(it) } ||
            trimmed.any { it in '\u2581'..'\u2591' }
    }

    data class CleanedLogicalLine(
        val runs: List<BookTextSpan>,
        val strippedBoxEdge: Boolean
    )

    fun cleanLogicalSpans(raw: List<BookTextSpan>): List<BookTextSpan>? = cleanLogicalSpansWithMeta(raw)?.runs

    fun cleanLogicalSpansWithMeta(raw: List<BookTextSpan>): CleanedLogicalLine? {
        val mutable = raw.map { it.copy() }.toMutableList()
        trimTrailingSpanWhitespace(mutable)
        if (mutable.isEmpty()) return CleanedLogicalLine(emptyList(), strippedBoxEdge = false)

        val fullText = mutable.joinToString("") { it.text }
        val trimmed = fullText.trim()
        if (trimmed.isEmpty()) return CleanedLogicalLine(emptyList(), strippedBoxEdge = false)
        if (trimmed.all { it.isWhitespace() || it.code in 0x2500..0x257F }) {
            return null
        }

        val strippedEdge = stripBoxCardEdges(mutable, trimmed)
        val runs = if (mutable.all { it.text.isBlank() }) emptyList() else mutable
        return CleanedLogicalLine(runs = runs, strippedBoxEdge = strippedEdge)
    }

    private data class ExtractedRowData(
        val spans: List<BookTextSpan>,
        val touchesRightEdge: Boolean,
        val uniformAccentFgToken: Int?
    )

    private fun extractRowSpans(row: TerminalRow, cols: Int, palette: TerminalPaletteSpec): ExtractedRowData {
        val lastNonEmptyCol = findLastNonEmptyColumn(row, cols)
        if (lastNonEmptyCol < 0) {
            return ExtractedRowData(emptyList(), touchesRightEdge = false, uniformAccentFgToken = null)
        }

        val spans = mutableListOf<BookTextSpan>()
        val charBuf = CharArray(2)
        var accentInitialized = false
        var uniformAccent: Int? = null
        for (c in 0..lastNonEmptyCol) {
            val flag = row.flags[c].toInt()
            if ((flag and AnsiPalette.FLAG_WIDE_CONT) != 0) continue
            val cp = row.codePoints[c]
            val fgToken = row.fgColors[c]
            if (cp != 0 && cp != ' '.code) {
                val cellAccent = if (isPromptAccentFgToken(fgToken, flag, palette)) fgToken else null
                if (!accentInitialized) {
                    accentInitialized = true
                    uniformAccent = cellAccent
                } else if (uniformAccent != cellAccent) {
                    uniformAccent = null
                }
            }
            val glyphStr = decodeRowCellText(cp, charBuf)
            val style = resolveCellReaderStyle(fgToken, flag, palette)
            val isItalic = (flag and AnsiPalette.FLAG_ITALIC) != 0
            appendMergedSpan(spans, glyphStr, style, isItalic)
        }
        return ExtractedRowData(
            spans = spans,
            touchesRightEdge = lastNonEmptyCol == cols - 1,
            uniformAccentFgToken = uniformAccent
        )
    }

    private fun isPromptAccentFgToken(fgToken: Int, flag: Int, palette: TerminalPaletteSpec): Boolean {
        if ((flag and AnsiPalette.FLAG_INVERSE) != 0) return false
        if (AnsiPalette.isEinkMutedForeground(fgToken, flag, palette)) return false
        if (fgToken == AnsiPalette.SEMANTIC_DEFAULT_FG || fgToken == AnsiPalette.SEMANTIC_DEFAULT_BG) return false
        return when {
            AnsiPalette.isIndexedToken(fgToken) -> isAccentIndexedColor(AnsiPalette.indexedTokenIndex(fgToken))
            !AnsiPalette.isSemanticToken(fgToken) -> hasDistinctColorChroma(fgToken)
            else -> false
        }
    }

    private fun isAccentIndexedColor(idx: Int): Boolean {
        if (idx in setOf(0, 7, 8, 15) || idx >= 232) return false
        if (idx in 16..231) {
            val cube = idx - 16
            val r = cube / 36
            val g = (cube / 6) % 6
            val b = cube % 6
            if (r == g && g == b) return false
        }
        return true
    }

    private fun hasDistinctColorChroma(argb: Int): Boolean {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        return maxOf(r, g, b) - minOf(r, g, b) >= BookReaderPatterns.MIN_PROMPT_ACCENT_CHROMA
    }

    private fun findLastNonEmptyColumn(row: TerminalRow, cols: Int): Int {
        for (c in cols - 1 downTo 0) {
            val flag = row.flags[c].toInt()
            if ((flag and AnsiPalette.FLAG_WIDE_CONT) != 0) return c
            if (row.codePoints[c] != 0 && row.codePoints[c] != ' '.code) return c
        }
        return -1
    }

    private fun decodeRowCellText(cp: Int, charBuf: CharArray): String {
        if (cp == 0) return " "
        val safeCp = if (Character.isValidCodePoint(cp) && cp !in 0xD800..0xDFFF) cp else 0xFFFD
        val len = Character.toChars(safeCp, charBuf, 0)
        return String(charBuf, 0, len)
    }

    private fun resolveCellReaderStyle(fgToken: Int, flag: Int, palette: TerminalPaletteSpec): BookTextStyle {
        val isMuted = AnsiPalette.isEinkMutedForeground(
            fgToken = fgToken,
            flags = flag,
            palette = palette
        )
        return when {
            isMuted -> BookTextStyle.MUTED
            (flag and AnsiPalette.FLAG_BOLD) != 0 -> BookTextStyle.BOLD
            AnsiPalette.isIndexedToken(fgToken) &&
                AnsiPalette.indexedTokenIndex(fgToken) in BookReaderPatterns.INLINE_CODE_INDEXED_COLORS ->
                BookTextStyle.CODE
            else -> BookTextStyle.PLAIN
        }
    }

    private fun stripHctChromeRows(snapshot: EmulatorSnapshot): List<CapturedRow> {
        if (!snapshot.looksLikeHct) return snapshot.rows
        val liveIndices = snapshot.rows.indices.filter { snapshot.rows[it].inLive }
        if (liveIndices.isEmpty()) return snapshot.rows
        val topIdx = liveIndices.first()
        val bottomIdx = liveIndices.last()
        val midIdx = liveIndices[liveIndices.size / 2]
        val midRange = (midIdx - 1)..(midIdx + 1)
        val out = ArrayList<CapturedRow>(snapshot.rows.size)
        for ((idx, row) in snapshot.rows.withIndex()) {
            if (idx == topIdx) continue
            if (idx == bottomIdx && isLikelyHctBottomRow(row.plainText)) continue
            out.add(stripHctEdgePageTabSpans(row, isMidRow = idx in midRange))
        }
        return out
    }

    private fun stripHctEdgePageTabSpans(row: CapturedRow, isMidRow: Boolean): CapturedRow {
        val text = row.plainText
        val hasLeftSpaced = text.startsWith("‹ ") || text.startsWith(" ‹")
        val hasLeftFlush = isMidRow && text.startsWith("‹")
        val hasRightSpaced = text.endsWith(" ›") || text.endsWith("› ")
        val hasRightFlush = isMidRow && row.touchesRightEdge && text.endsWith("›")
        if (!hasLeftSpaced && !hasLeftFlush && !hasRightSpaced && !hasRightFlush) return row
        val mutable = row.spans.map { it.copy() }.toMutableList()
        if (hasLeftSpaced) {
            trimFrontChars(mutable, 2)
        } else if (hasLeftFlush) {
            trimFrontChars(mutable, 1)
        }
        if (hasRightSpaced) {
            trimBackChars(mutable, 2)
            trimTrailingSpanWhitespace(mutable)
        } else if (hasRightFlush) {
            trimBackChars(mutable, 1)
            trimTrailingSpanWhitespace(mutable)
        }
        return row.copy(spans = mutable)
    }

    private fun stripBoxCardEdges(mutable: MutableList<BookTextSpan>, trimmed: String): Boolean {
        val firstChar = trimmed.first()
        return when {
            firstChar in listOf('│', '┃', '║') -> {
                trimLeadingWhitespace(mutable)
                trimFrontChars(mutable, 1)
                if (mutable.firstOrNull()?.text?.startsWith(" ") == true) {
                    trimFrontChars(mutable, 1)
                }
                trimTrailingSpanWhitespace(mutable)
                val tail = mutable.lastOrNull()?.text.orEmpty()
                if (tail.endsWith("│") || tail.endsWith("┃") || tail.endsWith("║")) {
                    trimBackChars(mutable, 1)
                    trimTrailingSpanWhitespace(mutable)
                }
                true
            }
            firstChar in listOf('╭', '┌', '┏', '╔') && trimmed.last() in listOf('╮', '┐', '┓', '╗') -> {
                trimLeadingBoxRuleSpans(mutable)
                trimTrailingBoxRuleSpans(mutable)
                false
            }
            else -> false
        }
    }
}

private object AgentProcessStyleHelper {
    fun stripLeadingGutterBar(trimmed: String): String =
        if (trimmed.length >= 2 && trimmed[0] in BookReaderPatterns.GUTTER_BAR_CHARS && trimmed[1] == ' ') {
            trimmed.substring(2).trimStart()
        } else {
            trimmed
        }

    fun isLeadingNonBrailleSpinnerLine(content: String): Boolean {
        if (content.length < 3) return false
        if (content[0] !in BookReaderPatterns.NON_BRAILLE_SPINNER_CHARS) return false
        if (!content[1].isWhitespace()) return false
        val rest = content.substring(2).trimStart()
        return rest.any { it.isLetter() }
    }

    fun hasUnquotedProcessHint(content: String): Boolean {
        if (BookReaderPatterns.QUOTED_HINT_REGEX.containsMatchIn(content)) {
            return false
        }
        val match = BookReaderPatterns.EXPAND_HINT_SUFFIX_REGEX.find(content) ?: return false
        return match.range.first == 0 || content[match.range.first - 1] !in BookReaderPatterns.HINT_QUOTE_CHARS
    }

    fun isLineItalicOnly(runs: List<BookTextSpan>): Boolean {
        val nonBlank = runs.filter { it.text.isNotBlank() }
        return nonBlank.isNotEmpty() && nonBlank.all { it.isItalic }
    }

    fun isStyledTerminalProcessLine(runs: List<BookTextSpan>, rawText: String, content: String): Boolean =
        hasMutedParentheticalTail(runs, rawText) ||
            hasMutedArgumentTail(runs, rawText) ||
            isItalicMarkedProcessLine(runs, content)

    private fun hasMutedArgumentTail(runs: List<BookTextSpan>, rawText: String): Boolean {
        var idx = skipWhitespace(rawText, 0)
        if (idx + 1 < rawText.length &&
            rawText[idx] in BookReaderPatterns.GUTTER_BAR_CHARS &&
            rawText[idx + 1] == ' '
        ) {
            idx = skipWhitespace(rawText, idx + 2)
        }
        val marker = listOf("● ", "○ ", "◈ ").firstOrNull { rawText.startsWith(it, startIndex = idx) } ?: return false
        val verbStart = skipWhitespace(rawText, idx + marker.length)
        val verb = BookReaderPatterns.STYLED_PROCESS_VERBS.firstOrNull { rawText.startsWith(it, startIndex = verbStart) }
            ?: return false
        val argStart = skipWhitespace(rawText, verbStart + verb.length)
        if (argStart >= rawText.length) return false
        return hasMutedTailFrom(runs, argStart)
    }

    private fun isItalicMarkedProcessLine(runs: List<BookTextSpan>, content: String): Boolean {
        if (!isLineItalicOnly(runs)) return false
        val marker = BookReaderPatterns.STYLED_PROCESS_MARKERS.firstOrNull { content.startsWith(it) }
            ?: return false
        val afterMarker = content.substring(marker.length).trimStart()
        return BookReaderPatterns.THINKING_EXACT_REGEX.matches(afterMarker) ||
            BookReaderPatterns.REASONING_EXACT_REGEX.matches(afterMarker) ||
            BookReaderPatterns.STYLED_PROCESS_VERBS.any { verb -> afterMarker.startsWith(verb) }
    }

    private fun hasMutedParentheticalTail(runs: List<BookTextSpan>, rawText: String): Boolean {
        var idx = skipWhitespace(rawText, 0)
        if (idx + 1 < rawText.length &&
            rawText[idx] in BookReaderPatterns.GUTTER_BAR_CHARS &&
            rawText[idx + 1] == ' '
        ) {
            idx = skipWhitespace(rawText, idx + 2)
        }
        val marker = BookReaderPatterns.MUTED_TAIL_MARKERS.firstOrNull {
            rawText.startsWith(it, startIndex = idx)
        } ?: return false
        val bodyStart = skipWhitespace(rawText, idx + marker.length)
        if (bodyStart >= rawText.length) return false
        val allowBulletTail = marker != "• " ||
            BookReaderPatterns.STYLED_PROCESS_VERBS.any { verb -> rawText.startsWith(verb, startIndex = bodyStart) }
        if (!allowBulletTail) return false
        val relParen = rawText.indexOf(" (", startIndex = bodyStart)
        if (relParen < 0) return false
        val headerLen = relParen - bodyStart
        if (headerLen !in 1..BookReaderPatterns.MAX_MUTED_TAIL_HEADER_CHARS) return false
        return hasMutedTailFrom(runs, relParen + 1)
    }

    private fun skipWhitespace(text: String, startIndex: Int): Int {
        var idx = startIndex
        while (idx < text.length && text[idx].isWhitespace()) idx++
        return idx
    }

    private fun hasMutedTailFrom(runs: List<BookTextSpan>, parenStart: Int): Boolean {
        var offset = 0
        var mutedNonSpaceCount = 0
        for (span in runs) {
            val spanEnd = offset + span.text.length
            if (spanEnd <= parenStart) {
                offset = spanEnd
                continue
            }
            val localStart = (parenStart - offset).coerceAtLeast(0)
            val nonSpace = countNonSpaceChars(span.text, localStart)
            if (nonSpace > 0 && span.style != BookTextStyle.MUTED) return false
            mutedNonSpaceCount += nonSpace
            offset = spanEnd
        }
        return mutedNonSpaceCount >= BookReaderPatterns.MIN_MUTED_TAIL_NON_SPACE_CHARS
    }

    private fun countNonSpaceChars(text: String, startIndex: Int): Int {
        var count = 0
        for (i in startIndex until text.length) {
            if (!text[i].isWhitespace()) count++
        }
        return count
    }
}

private object AgentTranscriptCleaner {
    fun stripAgentChromeAndBanners(lines: List<RawReaderLine>): List<RawReaderLine> {
        if (lines.isEmpty()) return lines
        val fencedMask = computeFencedMask(lines)
        val withoutBanners = ArrayList<RawReaderLine>(lines.size)
        for (i in lines.indices) {
            val line = lines[i]
            val trimmed = line.plainText.trim()
            if (!fencedMask[i] && isInBodyNonContentBanner(trimmed)) {
                continue
            }
            withoutBanners.add(line)
        }
        val trimmedMask = computeFencedMask(withoutBanners)
        var end = withoutBanners.size
        while (end > 0) {
            val idx = end - 1
            if (trimmedMask[idx]) break
            val trimmed = withoutBanners[idx].plainText.trim()
            if (!isTrailingAgentChrome(trimmed)) break
            end--
        }
        return if (end == withoutBanners.size) withoutBanners else withoutBanners.subList(0, end)
    }

    private fun computeFencedMask(lines: List<RawReaderLine>): BooleanArray {
        val mask = BooleanArray(lines.size)
        var inFence = false
        for (i in lines.indices) {
            val text = lines[i].plainText
            val trimmed = text.trim()
            if (inFence) {
                mask[i] = true
                if (trimmed.length >= 3 && trimmed.all { it == '`' }) {
                    inFence = false
                }
            } else if (BookReaderPatterns.FENCE_REGEX.matches(text)) {
                mask[i] = true
                inFence = true
            }
        }
        return mask
    }

    private fun isInBodyNonContentBanner(trimmed: String): Boolean =
        BookReaderPatterns.COMPACTED_BANNER_REGEX.matches(trimmed) ||
            BookReaderPatterns.COMPACTED_NOTICE_REGEX.matches(trimmed) ||
            trimmed.equals("Resume with -c (or command below):", ignoreCase = true) ||
            trimmed.equals("Resume with -c:", ignoreCase = true) ||
            BookReaderPatterns.RESUME_CMD_REGEX.matches(trimmed)

    private fun isTrailingAgentChrome(trimmed: String): Boolean {
        if (trimmed.isEmpty()) return true
        if (trimmed in setOf(">", "❯", "›")) return true
        if (trimmed.startsWith("? for shortcuts", ignoreCase = true)) return true
        if (trimmed.contains("shift+tab", ignoreCase = true) ||
            trimmed.contains("esc to cancel", ignoreCase = true) ||
            trimmed.contains("esc to interrupt", ignoreCase = true) ||
            trimmed.startsWith("accept edits on", ignoreCase = true) ||
            trimmed.startsWith("bypass permissions", ignoreCase = true) ||
            trimmed.startsWith("plan mode on", ignoreCase = true)
        ) {
            return true
        }
        if (ReaderClassifierHelper.isAgentChromeStatusLine(trimmed)) {
            return true
        }
        return BookReaderPatterns.TRAILING_OHMYZSH_PROMPT_REGEX.matches(trimmed) ||
            isTrailingExitShellPrompt(trimmed)
    }

    private fun isTrailingExitShellPrompt(trimmed: String): Boolean {
        if (trimmed.startsWith("❯ ") || trimmed.startsWith("› ")) return false
        return BookReaderPatterns.USER_HOST_PROMPT_REGEX.matches(trimmed) ||
            BookReaderPatterns.PATH_PROMPT_REGEX.matches(trimmed) ||
            BookReaderPatterns.BRACKET_PROMPT_REGEX.matches(trimmed)
    }
}

private data class PromptDetectContext(
    val hasExplicitNonGtPrompts: Boolean,
    val hasStyledGtPrompts: Boolean
)

private object ReaderClassifierHelper {
    fun inferBookContentKind(lines: List<RawReaderLine>): BookContentKind {
        val activeLines = extractUnfencedTrimmedLines(lines)
        if (activeLines.any { isStrongAgentSignal(it) || isExplicitUserRoleLine(it) }) {
            return BookContentKind.AGENT
        }
        val moderateTools = activeLines.count(::isModerateAgentToolLine)
        val hasShellPrompts = activeLines.any(::isNonAmbiguousShellPrompt)
        return if (moderateTools >= 2 && !hasShellPrompts) BookContentKind.AGENT else BookContentKind.TERMINAL
    }

    private fun extractUnfencedTrimmedLines(lines: List<RawReaderLine>): List<String> {
        val out = ArrayList<String>(lines.size)
        var inFence = false
        for (line in lines) {
            val text = line.plainText
            val trimmed = text.trim()
            if (trimmed.isEmpty()) continue
            if (inFence) {
                if (isClosingFence(trimmed)) inFence = false
            } else if (BookReaderPatterns.FENCE_REGEX.matches(text)) {
                inFence = true
            } else {
                out.add(trimmed)
            }
        }
        return out
    }

    private fun isClosingFence(trimmed: String): Boolean = trimmed.length >= 3 && trimmed.all { it == '`' }

    private fun isNonAmbiguousShellPrompt(trimmed: String): Boolean =
        isShellCommandPrompt(trimmed) && !trimmed.startsWith("❯ ") && !trimmed.startsWith("› ")

    private fun isExplicitUserRoleLine(trimmed: String): Boolean =
        BookReaderPatterns.AGENT_USER_WORD_REGEX.matches(trimmed)

    fun isAgentChromeStatusLine(trimmed: String): Boolean = trimmed.contains(" · ") &&
        BookReaderPatterns.AGENT_CHROME_STATUS_TOKENS.any { trimmed.contains(it, ignoreCase = true) }

    fun isStrongAgentSignal(trimmed: String): Boolean {
        val content = AgentProcessStyleHelper.stripLeadingGutterBar(trimmed)
        if (isAgentAssistantMarkerLine(content) || isAgentChromeStatusLine(content)) return true
        if (BookReaderPatterns.COMPACTED_BANNER_REGEX.matches(content) ||
            BookReaderPatterns.RESUME_CMD_REGEX.matches(content)
        ) {
            return true
        }
        val stripped = stripLeadingAgentMarker(content)
        return isStrongAgentProcessPattern(content, stripped)
    }

    fun isModerateAgentToolLine(trimmed: String): Boolean {
        val content = AgentProcessStyleHelper.stripLeadingGutterBar(trimmed)
        val stripped = stripLeadingAgentMarker(content)
        if (AgentProcessStyleHelper.hasUnquotedProcessHint(content) ||
            AgentProcessStyleHelper.isLeadingNonBrailleSpinnerLine(content) ||
            BookReaderPatterns.COLLAPSED_SUMMARY_COUNT_REGEX.matches(stripped) ||
            BookReaderPatterns.MARKED_GENERIC_TOOL_CALL_REGEX.matches(content) ||
            BookReaderPatterns.AGENT_TIMER_OR_RUNTIME_TOOL_REGEX.matches(stripped) ||
            BookReaderPatterns.SHORT_COUNTED_FILE_TOOL_REGEX.matches(stripped) ||
            BookReaderPatterns.EXPLORED_REGEX.matches(stripped)
        ) {
            return true
        }
        if (BookReaderPatterns.COUNTED_RUNTIME_TOOL_PREFIX_REGEX.containsMatchIn(stripped)) {
            return false
        }
        return BookReaderPatterns.TOOL_ACTION_PREFIXES.any { stripped.startsWith(it) }
    }

    fun buildPromptDetectContext(lines: List<Pair<Int, RawReaderLine>>): PromptDetectContext {
        var hasExplicitNonGt = false
        var hasStyledGt = false
        for (idx in lines.indices) {
            val line = lines[idx].second
            if (isLineMutedOnly(line.runs)) continue
            val trimmed = line.plainText.trim()
            if (hasPromptSafeIndent(line.plainText) && isExplicitAgentUserPrefix(trimmed)) {
                hasExplicitNonGt = true
            } else if (isColumnZeroGtLine(line, trimmed) && !isMarkdownCalloutQuote(trimmed) && isStyledPromptLine(line)) {
                hasStyledGt = true
            }
        }
        return PromptDetectContext(hasExplicitNonGtPrompts = hasExplicitNonGt, hasStyledGtPrompts = hasStyledGt)
    }

    fun isExplicitAgentUserPrefix(trimmed: String): Boolean =
        BookReaderPatterns.AGENT_USER_PREFIXES.any { trimmed.startsWith(it) } ||
            BookReaderPatterns.AGENT_USER_WORD_REGEX.matches(trimmed)

    fun hasPromptSafeIndent(rawText: String): Boolean = !rawText.startsWith("  ") && !rawText.startsWith("\t")

    fun isStyledPromptLine(line: RawReaderLine): Boolean =
        !isLineMutedOnly(line.runs) && (line.uniformAccentFgToken != null || isLineBoldOnly(line.runs))

    fun isAgentUserPromptLine(
        line: RawReaderLine,
        trimmed: String,
        context: PromptDetectContext,
        isFirstLine: Boolean
    ): Boolean {
        if (isLineMutedOnly(line.runs)) return false
        if (hasPromptSafeIndent(line.plainText) && isExplicitAgentUserPrefix(trimmed)) return true
        if (!isColumnZeroGtLine(line, trimmed)) return false
        if (isMarkdownCalloutQuote(trimmed) && !isStyledPromptLine(line)) return false
        if (context.hasStyledGtPrompts) return isStyledPromptLine(line)
        return line.precededByHorizontalRule || (!context.hasExplicitNonGtPrompts && isFirstLine)
    }

    fun isAgentUserPromptLine(trimmed: String): Boolean = isExplicitAgentUserPrefix(trimmed)

    private fun isColumnZeroGtLine(line: RawReaderLine, trimmed: String): Boolean = !line.strippedBoxEdge &&
        line.plainText.startsWith("> ") &&
        BookReaderPatterns.AGENT_GT_PROMPT_REGEX.matches(trimmed)

    private fun isMarkdownCalloutQuote(trimmed: String): Boolean =
        trimmed.startsWith("> [!", ignoreCase = true) || trimmed.startsWith("> >")

    fun isLineBoldOnly(runs: List<BookTextSpan>): Boolean {
        val nonBlank = runs.filter { it.text.isNotBlank() }
        return nonBlank.isNotEmpty() && nonBlank.all { it.style == BookTextStyle.BOLD }
    }

    fun isAgentAssistantMarkerLine(trimmed: String): Boolean =
        BookReaderPatterns.AGENT_ASSISTANT_PREFIXES.any { trimmed.startsWith(it) } ||
            BookReaderPatterns.AGENT_ASSISTANT_WORD_REGEX.matches(trimmed)

    fun isAgentProcessLine(runs: List<BookTextSpan>, trimmed: String, rawText: String = trimmed): Boolean {
        val content = AgentProcessStyleHelper.stripLeadingGutterBar(trimmed)
        if (isLineNumberedCodeLine(content)) return false
        if (isLineMutedOnly(runs)) return true
        if (hasPromptSafeIndent(rawText) && isAgentUserPromptLine(content)) return false
        if (AgentProcessStyleHelper.isStyledTerminalProcessLine(runs, rawText, content)) return true
        val stripped = stripLeadingAgentMarker(content)
        return isStrongAgentProcessPattern(content, stripped) || isModerateAgentToolLine(content)
    }

    private fun isStrongAgentProcessPattern(trimmed: String, stripped: String): Boolean =
        isThinkingOrSpinnerPattern(trimmed, stripped) ||
            BookReaderPatterns.TOOL_CALL_PAREN_REGEX.containsMatchIn(stripped) ||
            BookReaderPatterns.SUBSTEP_PREFIXES.any { trimmed.startsWith(it) } ||
            BookReaderPatterns.MORE_ACTIONS_REGEX.matches(stripped) ||
            BookReaderPatterns.PLUS_LINES_REGEX.matches(stripped)

    private fun isThinkingOrSpinnerPattern(trimmed: String, stripped: String): Boolean =
        BookReaderPatterns.THINKING_EXACT_REGEX.matches(stripped) ||
            BookReaderPatterns.REASONING_EXACT_REGEX.matches(stripped) ||
            BookReaderPatterns.PREFIXED_THOUGHT_REGEX.matches(trimmed) ||
            BookReaderPatterns.SPINNER_PHRASE_REGEX.matches(stripped) ||
            isBrailleSpinnerLine(trimmed)

    fun isTerminalMutedProcessLine(runs: List<BookTextSpan>): Boolean = isLineMutedOnly(runs)

    fun isLineMutedOnly(runs: List<BookTextSpan>): Boolean {
        val nonBlank = runs.filter { it.text.isNotBlank() }
        return nonBlank.isNotEmpty() && nonBlank.all { it.style == BookTextStyle.MUTED }
    }

    fun isShellCommandPrompt(trimmed: String): Boolean {
        if (trimmed.isEmpty() || trimmed.startsWith("#")) return false
        return BookReaderPatterns.BARE_SHELL_PROMPT_REGEX.matches(trimmed) ||
            BookReaderPatterns.USER_HOST_PROMPT_REGEX.matches(trimmed) ||
            BookReaderPatterns.PATH_PROMPT_REGEX.matches(trimmed) ||
            BookReaderPatterns.BRACKET_PROMPT_REGEX.matches(trimmed)
    }

    fun isLineNumberedCodeLine(rawLine: String): Boolean {
        val match = BookReaderPatterns.LINE_NUMBERED_CODE_REGEX.matchEntire(rawLine) ?: return false
        val sep = match.groupValues[2]
        if (sep == ":" && BookReaderPatterns.CLOCK_TIMESTAMP_REGEX.matches(rawLine)) {
            return false
        }
        return true
    }

    fun isMarkdownPipeTableRow(trimmed: String): Boolean {
        if (!trimmed.startsWith("|")) return false
        return trimmed.count { it == '|' } >= 2
    }

    fun isTableSeparatorRow(trimmed: String): Boolean {
        return trimmed.contains('|') &&
            (trimmed.contains("---") || trimmed.contains("───")) &&
            BookReaderPatterns.PIPE_SEPARATOR_ROW_REGEX.matches(trimmed)
    }

    fun isStandaloneBoldHeading(runs: List<BookTextSpan>, trimmed: String, isMutedLine: Boolean): Boolean {
        if (isMutedLine) return false
        if (trimmed.length !in BookReaderPatterns.MIN_STANDALONE_TITLE_LEN..BookReaderPatterns.MAX_BOLD_STANDALONE_TITLE_LEN) {
            return false
        }
        if (isShellCommandPrompt(trimmed) || isAgentUserPromptLine(trimmed) || isAgentAssistantMarkerLine(trimmed)) {
            return false
        }
        val nonBlank = runs.filter { it.text.isNotBlank() }
        if (nonBlank.isEmpty() || nonBlank.any { it.style != BookTextStyle.BOLD }) return false
        val lastChar = trimmed.lastOrNull() ?: return true
        if (lastChar in BookReaderPatterns.BOLD_HEADING_FORBIDDEN_ENDINGS) return false
        if (lastChar == '?' || lastChar == '？') {
            return trimmed.length <= BookReaderPatterns.MAX_BOLD_QUESTION_HEADING_LEN
        }
        return true
    }

    private fun isBrailleSpinnerLine(trimmed: String): Boolean {
        val first = trimmed.firstOrNull() ?: return false
        return first in '\u2801'..'\u28FF'
    }

    private fun stripLeadingAgentMarker(trimmed: String): String {
        for (prefix in BookReaderPatterns.AGENT_MARKER_STRIP_PREFIXES) {
            if (trimmed.startsWith(prefix)) {
                return trimmed.substring(prefix.length).trimStart()
            }
        }
        return trimmed
    }
}

private object ReaderBlockParser {
    fun buildBookDocument(rawLines: List<RawReaderLine>, spec: BuildDocumentSpec): BookDocument {
        val collapsed = collapseBlankLines(rawLines)
        val parsedEntries = parseLogicalLinesToEntries(collapsed, spec.contentKind)
        return if (spec.contentKind == BookContentKind.AGENT) {
            val structured = ReaderTurnSegmenter.structureAgentEntries(parsedEntries)
            BookDocument(
                title = spec.title,
                sourceLabel = spec.sourceLabel,
                blocks = structured.blocks,
                initialAnchorBlockIndex = structured.anchorIndex,
                contentKind = spec.contentKind,
                turns = structured.turns
            )
        } else {
            val (blocks, targetBlock) = ReaderTurnSegmenter.structureTerminalEntries(
                entries = parsedEntries,
                anchorLineIndex = spec.anchorLineIndex,
                hasLiveMarker = spec.hasLiveMarker
            )
            BookDocument(
                title = spec.title,
                sourceLabel = spec.sourceLabel,
                blocks = blocks,
                initialAnchorBlockIndex = targetBlock,
                contentKind = spec.contentKind
            )
        }
    }

    private fun collapseBlankLines(lines: List<RawReaderLine>): List<Pair<Int, RawReaderLine>> {
        val out = ArrayList<Pair<Int, RawReaderLine>>(lines.size)
        var prevBlank = true
        for ((idx, line) in lines.withIndex()) {
            val blank = line.plainText.isBlank()
            if (blank && prevBlank) continue
            prevBlank = blank
            out.add(idx to line)
        }
        while (out.lastOrNull()?.second?.plainText?.isBlank() == true) {
            out.removeAt(out.lastIndex)
        }
        return out
    }

    private data class BlockScanContext(
        val isAgent: Boolean,
        val inProcessContinuation: Boolean,
        val promptCtx: PromptDetectContext,
        val firstNonBlankPos: Int
    )

    private data class ProseMergeRule(
        val isAgent: Boolean,
        val firstRole: ParsedBlockRole,
        val promptCtx: PromptDetectContext,
        val allowNormalForUserPrompt: Boolean = false,
        val minContinuationIndent: Int = Int.MAX_VALUE
    )

    private fun parseLogicalLinesToEntries(
        lines: List<Pair<Int, RawReaderLine>>,
        contentKind: BookContentKind
    ): List<ParsedBlockEntry> {
        val entries = mutableListOf<ParsedBlockEntry>()
        val isAgent = contentKind == BookContentKind.AGENT
        val promptCtx = if (isAgent) {
            ReaderClassifierHelper.buildPromptDetectContext(lines)
        } else {
            PromptDetectContext(hasExplicitNonGtPrompts = false, hasStyledGtPrompts = false)
        }
        val firstNonBlankPos = lines.indexOfFirst { it.second.plainText.isNotBlank() }
        var idx = 0
        var inProcessContinuation = false

        while (idx < lines.size) {
            val (lineIdx, line) = lines[idx]
            val text = line.plainText
            val trimmed = text.trim()
            if (trimmed.isEmpty()) {
                inProcessContinuation = false
                idx++
                continue
            }

            val codeOrTable = ProtectedBlockParser.tryParseProtectedBlock(lines, idx)
            if (codeOrTable != null) {
                entries.add(ParsedBlockEntry(block = codeOrTable.first, role = ParsedBlockRole.NORMAL))
                inProcessContinuation = false
                idx = codeOrTable.second
                continue
            }

            if (BookReaderPatterns.DIVIDER_REGEX.matches(text)) {
                entries.add(ParsedBlockEntry(block = BookBlock.Divider(lineIdx), role = ParsedBlockRole.DIVIDER))
                inProcessContinuation = false
                idx++
                continue
            }

            val scanCtx = BlockScanContext(
                isAgent = isAgent,
                inProcessContinuation = inProcessContinuation,
                promptCtx = promptCtx,
                firstNonBlankPos = firstNonBlankPos
            )
            val parsed = tryParseStructuredOrBulletEntry(lines, idx, scanCtx)
                ?: consumeParagraphEntry(lines, idx, scanCtx)
            entries.add(parsed.first)
            inProcessContinuation = parsed.first.role == ParsedBlockRole.PROCESS
            idx = parsed.second
        }
        return entries
    }

    private fun tryParseStructuredOrBulletEntry(
        lines: List<Pair<Int, RawReaderLine>>,
        startIdx: Int,
        scanCtx: BlockScanContext
    ): Pair<ParsedBlockEntry, Int>? {
        val (lineIdx, line) = lines[startIdx]
        val text = line.plainText
        val trimmed = text.trim()
        val role = classifyLineRole(
            line = line,
            trimmed = trimmed,
            scanCtx = scanCtx,
            isFirstLine = startIdx == scanCtx.firstNonBlankPos
        )
        val isProcess = role == ParsedBlockRole.PROCESS

        if (role == ParsedBlockRole.USER_PROMPT) {
            return consumeUserPromptEntry(lines, startIdx, scanCtx)
        }
        if (role == ParsedBlockRole.SHELL_COMMAND) {
            val entry = ParsedBlockEntry(
                block = BookBlock.Paragraph(
                    anchorLineIndex = lineIdx,
                    spans = expandInlineMarkdown(line.runs, null),
                    isProcessOnly = false,
                    role = BookParagraphRole.COMMAND
                ),
                role = role
            )
            return entry to (startIdx + 1)
        }

        val headingMatch = BookReaderPatterns.HEADING_REGEX.matchEntire(trimmed)
        if (headingMatch != null) {
            val level = headingMatch.groupValues[1].length
            val prefixLen = text.indexOf('#') + level + 1
            val stripped = dropPrefixChars(line.runs, prefixLen).toMutableList().also { trimLeadingWhitespace(it) }
            val entry = ParsedBlockEntry(
                block = BookBlock.Heading(
                    anchorLineIndex = lineIdx,
                    level = level,
                    spans = expandInlineMarkdown(stripped, BookTextStyle.BOLD),
                    isProcessOnly = isProcess
                ),
                role = role
            )
            return entry to (startIdx + 1)
        }

        if (trimmed.startsWith("> ")) {
            val gtIdx = text.indexOf('>')
            val stripped = dropPrefixChars(line.runs, gtIdx + 2).toMutableList().also { trimLeadingWhitespace(it) }
            val entry = ParsedBlockEntry(
                block = BookBlock.Quote(
                    anchorLineIndex = lineIdx,
                    spans = expandInlineMarkdown(stripped, null),
                    isProcessOnly = isProcess
                ),
                role = role
            )
            return entry to (startIdx + 1)
        }

        val listMatch = BookReaderPatterns.UNORDERED_LIST_REGEX.matchEntire(text)
            ?: BookReaderPatterns.ORDERED_LIST_REGEX.matchEntire(text)
        if (listMatch != null) {
            return consumeBulletEntry(lines, startIdx, listMatch.groupValues[1], role, scanCtx)
        }

        if (ReaderClassifierHelper.isStandaloneBoldHeading(line.runs, trimmed, isProcess)) {
            val cleanHeading = line.runs.toMutableList().also { trimLeadingWhitespace(it) }
            val entry = ParsedBlockEntry(
                block = BookBlock.Heading(
                    anchorLineIndex = lineIdx,
                    level = 3,
                    spans = expandInlineMarkdown(cleanHeading, BookTextStyle.BOLD),
                    isProcessOnly = false
                ),
                role = role
            )
            return entry to (startIdx + 1)
        }
        return null
    }

    private fun consumeUserPromptEntry(
        lines: List<Pair<Int, RawReaderLine>>,
        startIdx: Int,
        scanCtx: BlockScanContext
    ): Pair<ParsedBlockEntry, Int> {
        val anchorIdx = lines[startIdx].first
        val firstLine = lines[startIdx].second
        val mergedRuns = firstLine.runs.toMutableList()
        if (scanCtx.isAgent) {
            trimLeadingWhitespace(mergedRuns)
        }
        val nextIdx = mergeUserPromptContinuationLines(lines, startIdx, mergedRuns, scanCtx)
        val entry = ParsedBlockEntry(
            block = BookBlock.Paragraph(
                anchorLineIndex = anchorIdx,
                spans = expandInlineMarkdown(mergedRuns, null),
                isProcessOnly = false,
                role = BookParagraphRole.USER_PROMPT
            ),
            role = ParsedBlockRole.USER_PROMPT
        )
        return entry to nextIdx
    }

    private fun mergeUserPromptContinuationLines(
        lines: List<Pair<Int, RawReaderLine>>,
        startIdx: Int,
        mergedRuns: MutableList<BookTextSpan>,
        scanCtx: BlockScanContext
    ): Int {
        val firstLine = lines[startIdx].second
        val accentFg = firstLine.uniformAccentFgToken
        val boldOnly = ReaderClassifierHelper.isLineBoldOnly(firstLine.runs)
        if (!scanCtx.isAgent || (accentFg == null && !boldOnly)) {
            val rule = ProseMergeRule(
                isAgent = scanCtx.isAgent,
                firstRole = ParsedBlockRole.USER_PROMPT,
                promptCtx = scanCtx.promptCtx,
                allowNormalForUserPrompt = true
            )
            return mergeContinuationLines(lines, startIdx, mergedRuns, rule, isProcess = false)
        }
        return mergeStyledUserPromptLines(lines, startIdx, mergedRuns, scanCtx, accentFg)
    }

    private fun mergeStyledUserPromptLines(
        lines: List<Pair<Int, RawReaderLine>>,
        startIdx: Int,
        mergedRuns: MutableList<BookTextSpan>,
        scanCtx: BlockScanContext,
        accentFg: Int?
    ): Int {
        var cursor = startIdx + 1
        var prevLine = lines[startIdx].second
        while (cursor < lines.size) {
            val candidate = lines[cursor].second
            val trimmed = candidate.plainText.trim()
            if (trimmed.isEmpty()) {
                val bridged = tryBridgeStyledPromptBlankLine(lines, cursor, accentFg, scanCtx) ?: break
                appendMergedSpan(mergedRuns, "\n\n", BookTextStyle.PLAIN)
                appendRuns(mergedRuns, bridged.runs.toMutableList().also { trimLeadingWhitespace(it) })
                prevLine = bridged
                cursor += 2
                continue
            }
            if (!canMergeStyledPromptLine(candidate, trimmed, accentFg, scanCtx)) break
            appendStyledPromptSeparator(mergedRuns, prevLine.plainText.trim(), trimmed)
            appendRuns(mergedRuns, candidate.runs.toMutableList().also { trimLeadingWhitespace(it) })
            prevLine = candidate
            cursor++
        }
        return cursor
    }

    private fun tryBridgeStyledPromptBlankLine(
        lines: List<Pair<Int, RawReaderLine>>,
        blankIdx: Int,
        accentFg: Int?,
        scanCtx: BlockScanContext
    ): RawReaderLine? {
        if (accentFg == null || blankIdx + 1 >= lines.size) return null
        val next = lines[blankIdx + 1].second
        val nextTrimmed = next.plainText.trim()
        if (nextTrimmed.isEmpty() || next.precededByHorizontalRule) return null
        return next.takeIf { canMergeStyledPromptLine(it, nextTrimmed, accentFg, scanCtx) }
    }

    private fun canMergeStyledPromptLine(
        candidate: RawReaderLine,
        trimmed: String,
        accentFg: Int?,
        scanCtx: BlockScanContext
    ): Boolean {
        if (candidate.precededByHorizontalRule ||
            BookReaderPatterns.FENCE_REGEX.matches(candidate.plainText) ||
            BookReaderPatterns.DIVIDER_REGEX.matches(candidate.plainText)
        ) {
            return false
        }
        if (ReaderClassifierHelper.isLineMutedOnly(candidate.runs) ||
            ReaderClassifierHelper.isAgentUserPromptLine(candidate, trimmed, scanCtx.promptCtx, isFirstLine = false) ||
            ReaderClassifierHelper.isAgentProcessLine(candidate.runs, trimmed, candidate.plainText)
        ) {
            return false
        }
        return if (accentFg != null) {
            candidate.uniformAccentFgToken == accentFg
        } else {
            ReaderClassifierHelper.isLineBoldOnly(candidate.runs) &&
                !looksLikeStructuralLineStart(candidate, trimmed, scanCtx.isAgent, scanCtx.promptCtx)
        }
    }

    private fun appendStyledPromptSeparator(
        mergedRuns: MutableList<BookTextSpan>,
        prevTrimmed: String,
        nextTrimmed: String
    ) {
        val lastChar = prevTrimmed.lastOrNull()
        val isHardBreak = lastChar in BookReaderPatterns.SENTENCE_TERMINATORS ||
            displayColumnWidth(prevTrimmed) < BookReaderPatterns.MIN_PROSE_JOIN_DISPLAY_COLS
        if (isHardBreak) {
            appendMergedSpan(mergedRuns, "\n", BookTextStyle.PLAIN)
        } else if (needsSpaceJoin(prevTrimmed, nextTrimmed)) {
            appendMergedSpan(mergedRuns, " ", BookTextStyle.PLAIN)
        }
    }

    private fun consumeBulletEntry(
        lines: List<Pair<Int, RawReaderLine>>,
        startIdx: Int,
        markerRaw: String,
        role: ParsedBlockRole,
        scanCtx: BlockScanContext
    ): Pair<ParsedBlockEntry, Int> {
        val (anchorIdx, firstLine) = lines[startIdx]
        val text = firstLine.plainText
        val isProcess = role == ParsedBlockRole.PROCESS
        val bodyStart = text.indexOf(markerRaw) + markerRaw.length + 1
        val mergedRuns = dropPrefixChars(firstLine.runs, bodyStart).toMutableList().also { trimLeadingWhitespace(it) }
        val marker = if (markerRaw in listOf("-", "*", "+")) "•" else markerRaw
        val markerLeadIndent = text.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
        val rule = ProseMergeRule(
            isAgent = scanCtx.isAgent,
            firstRole = role,
            promptCtx = scanCtx.promptCtx,
            minContinuationIndent = markerLeadIndent + 2
        )
        val nextIdx = mergeContinuationLines(lines, startIdx, mergedRuns, rule, isProcess = isProcess)
        val entry = ParsedBlockEntry(
            block = BookBlock.BulletItem(
                anchorLineIndex = anchorIdx,
                marker = marker,
                spans = expandInlineMarkdown(mergedRuns, null),
                isProcessOnly = isProcess
            ),
            role = role
        )
        return entry to nextIdx
    }

    private fun consumeParagraphEntry(
        lines: List<Pair<Int, RawReaderLine>>,
        startIdx: Int,
        scanCtx: BlockScanContext
    ): Pair<ParsedBlockEntry, Int> {
        val anchorIdx = lines[startIdx].first
        val firstLine = lines[startIdx].second
        val firstTrimmed = firstLine.plainText.trim()
        val firstRole = classifyLineRole(
            line = firstLine,
            trimmed = firstTrimmed,
            scanCtx = scanCtx,
            isFirstLine = startIdx == scanCtx.firstNonBlankPos
        )
        val firstProcess = firstRole == ParsedBlockRole.PROCESS

        val mergedRuns = mutableListOf<BookTextSpan>()
        appendRuns(mergedRuns, firstLine.runs)
        val rule = ProseMergeRule(
            isAgent = scanCtx.isAgent,
            firstRole = firstRole,
            promptCtx = scanCtx.promptCtx
        )
        val cursor = mergeContinuationLines(lines, startIdx, mergedRuns, rule, isProcess = firstProcess)

        if (firstRole == ParsedBlockRole.ASSISTANT_MARKER) {
            stripLeadingAssistantMarker(mergedRuns)
        } else if (scanCtx.isAgent && !firstProcess) {
            trimLeadingWhitespace(mergedRuns)
        }
        val entry = ParsedBlockEntry(
            block = BookBlock.Paragraph(
                anchorLineIndex = anchorIdx,
                spans = expandInlineMarkdown(mergedRuns, null),
                isProcessOnly = firstProcess
            ),
            role = firstRole
        )
        return entry to cursor
    }

    private fun mergeContinuationLines(
        lines: List<Pair<Int, RawReaderLine>>,
        startIdx: Int,
        mergedRuns: MutableList<BookTextSpan>,
        rule: ProseMergeRule,
        isProcess: Boolean
    ): Int {
        var hasWideLine = displayColumnWidth(lines[startIdx].second.plainText.trim()) >=
            BookReaderPatterns.MIN_PROSE_JOIN_DISPLAY_COLS
        var cursor = startIdx + 1
        while (cursor < lines.size) {
            if (ProtectedBlockParser.tryParseProtectedBlock(lines, cursor) != null) break
            val candidate = lines[cursor].second
            val trimmed = candidate.plainText.trim()
            val prevText = lines[cursor - 1].second.plainText.trimEnd()
            if (!canMergeContinuationLine(candidate, trimmed, prevText, hasWideLine, rule)) break

            if (needsSpaceJoin(prevText.trim(), trimmed)) {
                appendMergedSpan(mergedRuns, " ", if (isProcess) BookTextStyle.MUTED else BookTextStyle.PLAIN)
            }
            val leadWs = candidate.plainText.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
            appendRuns(mergedRuns, dropPrefixChars(candidate.runs, leadWs))
            if (displayColumnWidth(trimmed) >= BookReaderPatterns.MIN_PROSE_JOIN_DISPLAY_COLS) {
                hasWideLine = true
            }
            cursor++
        }
        return cursor
    }

    private fun canMergeContinuationLine(
        candidate: RawReaderLine,
        trimmed: String,
        prevText: String,
        hasWideLine: Boolean,
        rule: ProseMergeRule
    ): Boolean {
        if (trimmed.isEmpty() || looksLikeStructuralLineStart(candidate, trimmed, rule.isAgent, rule.promptCtx)) {
            return false
        }
        if (prevText.trimStart().startsWith("|") ||
            prevText.trimStart().startsWith("├") ||
            prevText.trimStart().startsWith("└")
        ) {
            return false
        }
        if (BookReaderPatterns.FENCE_REGEX.matches(candidate.plainText) ||
            BookReaderPatterns.DIVIDER_REGEX.matches(candidate.plainText)
        ) {
            return false
        }
        if (!matchesContinuationRole(candidate, trimmed, rule)) return false
        return matchesWrapGeometry(candidate, trimmed, prevText, hasWideLine, rule)
    }

    private fun matchesContinuationRole(candidate: RawReaderLine, trimmed: String, rule: ProseMergeRule): Boolean {
        val candidateScanCtx = BlockScanContext(
            isAgent = rule.isAgent,
            inProcessContinuation = false,
            promptCtx = rule.promptCtx,
            firstNonBlankPos = -1
        )
        val candidateRole = classifyLineRole(candidate, trimmed, candidateScanCtx, isFirstLine = false)
        if (rule.allowNormalForUserPrompt) {
            return candidateRole == ParsedBlockRole.NORMAL
        }
        if ((candidateRole == ParsedBlockRole.PROCESS) != (rule.firstRole == ParsedBlockRole.PROCESS)) return false
        if (rule.isAgent && candidateRole == ParsedBlockRole.PROCESS &&
            ReaderClassifierHelper.isAgentProcessLine(candidate.runs, trimmed, candidate.plainText)
        ) {
            return false
        }
        return candidateRole != ParsedBlockRole.ASSISTANT_MARKER && candidateRole != ParsedBlockRole.USER_PROMPT
    }

    private fun matchesWrapGeometry(
        candidate: RawReaderLine,
        trimmed: String,
        prevText: String,
        hasWideLine: Boolean,
        rule: ProseMergeRule
    ): Boolean {
        val prevTrimmed = prevText.trimEnd()
        val lastChar = prevTrimmed.lastOrNull() ?: return false
        if (lastChar in BookReaderPatterns.SENTENCE_TERMINATORS) return false
        if (shouldJoinProseLines(prevTrimmed, trimmed)) return true
        val candidateIndent = candidate.plainText.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
        if (candidateIndent >= rule.minContinuationIndent) return true
        return rule.isAgent && hasWideLine
    }

    private fun looksLikeStructuralLineStart(
        line: RawReaderLine,
        trimmed: String,
        isAgent: Boolean,
        promptCtx: PromptDetectContext
    ): Boolean {
        if (hasMarkdownStructuralPrefix(line, trimmed)) return true
        if (hasModePromptStart(line, trimmed, isAgent, promptCtx)) return true
        val muted = isLineProcessForKind(line, trimmed, isAgent, inProcessContinuation = false)
        return ReaderClassifierHelper.isStandaloneBoldHeading(line.runs, trimmed, muted)
    }

    private fun hasMarkdownStructuralPrefix(line: RawReaderLine, trimmed: String): Boolean =
        BookReaderPatterns.HEADING_REGEX.matches(trimmed) ||
            trimmed.startsWith("> ") ||
            trimmed.startsWith("|") ||
            trimmed.startsWith("├") ||
            trimmed.startsWith("└") ||
            isDiffStartPrefix(trimmed) ||
            BookReaderPatterns.UNORDERED_LIST_REGEX.matches(line.plainText) ||
            BookReaderPatterns.ORDERED_LIST_REGEX.matches(line.plainText)

    private fun isDiffStartPrefix(trimmed: String): Boolean {
        return trimmed.startsWith("diff --git ") ||
            trimmed.startsWith("diff -u ") ||
            BookReaderPatterns.HUNK_HEADER_REGEX.matches(trimmed)
    }

    private fun hasModePromptStart(
        line: RawReaderLine,
        trimmed: String,
        isAgent: Boolean,
        promptCtx: PromptDetectContext
    ): Boolean = if (isAgent) {
        ReaderClassifierHelper.isAgentUserPromptLine(line, trimmed, promptCtx, isFirstLine = false) ||
            ReaderClassifierHelper.isAgentAssistantMarkerLine(trimmed)
    } else {
        ReaderClassifierHelper.isShellCommandPrompt(trimmed)
    }

    private fun classifyLineRole(
        line: RawReaderLine,
        trimmed: String,
        scanCtx: BlockScanContext,
        isFirstLine: Boolean
    ): ParsedBlockRole {
        if (scanCtx.isAgent) {
            if (ReaderClassifierHelper.isAgentUserPromptLine(line, trimmed, scanCtx.promptCtx, isFirstLine)) {
                return ParsedBlockRole.USER_PROMPT
            }
            if (isLineProcessForKind(
                    line = line,
                    trimmed = trimmed,
                    isAgent = true,
                    inProcessContinuation = scanCtx.inProcessContinuation
                )
            ) {
                return ParsedBlockRole.PROCESS
            }
            if (ReaderClassifierHelper.isAgentAssistantMarkerLine(trimmed)) return ParsedBlockRole.ASSISTANT_MARKER
            return ParsedBlockRole.NORMAL
        }
        if (ReaderClassifierHelper.isShellCommandPrompt(trimmed)) return ParsedBlockRole.SHELL_COMMAND
        if (ReaderClassifierHelper.isTerminalMutedProcessLine(line.runs)) return ParsedBlockRole.PROCESS
        return ParsedBlockRole.NORMAL
    }

    private fun isLineProcessForKind(
        line: RawReaderLine,
        trimmed: String,
        isAgent: Boolean,
        inProcessContinuation: Boolean
    ): Boolean {
        if (!isAgent) return ReaderClassifierHelper.isTerminalMutedProcessLine(line.runs)
        if (ReaderClassifierHelper.isAgentProcessLine(line.runs, trimmed, line.plainText)) return true
        return inProcessContinuation && isIndentedContinuationLine(line.plainText, trimmed)
    }

    private fun isIndentedContinuationLine(rawText: String, trimmed: String): Boolean {
        if (!rawText.startsWith("  ") && !rawText.startsWith("\t")) return false
        return !ReaderClassifierHelper.isAgentUserPromptLine(trimmed) &&
            !ReaderClassifierHelper.isAgentAssistantMarkerLine(trimmed) &&
            !BookReaderPatterns.HEADING_REGEX.matches(trimmed)
    }
}

private object ProtectedBlockParser {
    fun tryParseProtectedBlock(lines: List<Pair<Int, RawReaderLine>>, idx: Int): Pair<BookBlock.CodeBlock, Int>? {
        val text = lines[idx].second.plainText
        val fenceMatch = BookReaderPatterns.FENCE_REGEX.matchEntire(text)
        if (fenceMatch != null) {
            return consumeCodeFence(lines, idx, fenceMatch.groupValues[1])
        }
        if (startsUnfencedDiffBlock(lines, idx)) {
            return consumeUnfencedDiffBlock(lines, idx)
        }
        if (startsTableBlock(lines, idx)) {
            return consumeTableBlock(lines, idx)
        }
        if (startsLineNumberedCodeBlock(lines, idx)) {
            return consumeLineNumberedCodeBlock(lines, idx)
        }
        return null
    }

    private fun consumeCodeFence(
        lines: List<Pair<Int, RawReaderLine>>,
        startIdx: Int,
        language: String
    ): Pair<BookBlock.CodeBlock, Int> {
        val anchorIdx = lines[startIdx].first
        val codeLines = mutableListOf<String>()
        var cursor = startIdx + 1
        while (cursor < lines.size) {
            val text = lines[cursor].second.plainText
            val trimmed = text.trim()
            if (trimmed.length >= 3 && trimmed.all { it == '`' }) {
                cursor++
                break
            }
            codeLines.add(text)
            cursor++
        }
        val block = BookBlock.CodeBlock(
            anchorLineIndex = anchorIdx,
            language = language,
            lines = if (codeLines.isEmpty()) listOf("") else codeLines,
            isProcessOnly = false
        )
        return block to cursor
    }

    private fun startsUnfencedDiffBlock(lines: List<Pair<Int, RawReaderLine>>, idx: Int): Boolean {
        val text = lines[idx].second.plainText
        val trimmed = text.trim()
        if (trimmed.startsWith("diff --git ") || trimmed.startsWith("diff -u ")) return true
        if (BookReaderPatterns.HUNK_HEADER_REGEX.matches(trimmed)) return true
        return text.startsWith("--- ") &&
            idx + 1 < lines.size &&
            lines[idx + 1].second.plainText.startsWith("+++ ")
    }

    private fun consumeUnfencedDiffBlock(
        lines: List<Pair<Int, RawReaderLine>>,
        startIdx: Int
    ): Pair<BookBlock.CodeBlock, Int> {
        val anchorIdx = lines[startIdx].first
        val codeLines = mutableListOf<String>()
        var sawHunk = false
        var cursor = startIdx

        while (cursor < lines.size) {
            val text = lines[cursor].second.plainText
            val trimmed = text.trim()
            if (text.isBlank()) {
                val blankAction = classifyBlankDiffAction(lines, cursor, sawHunk) ?: break
                if (blankAction == BlankDiffAction.RESET_HUNK) {
                    sawHunk = false
                }
                codeLines.add("")
                cursor++
                continue
            }
            sawHunk = nextDiffHunkState(trimmed, sawHunk)
            if (!isValidDiffBodyLine(text, trimmed, sawHunk)) break
            codeLines.add(text)
            cursor++
        }

        val block = BookBlock.CodeBlock(
            anchorLineIndex = anchorIdx,
            language = "diff",
            lines = if (codeLines.isEmpty()) listOf("") else codeLines,
            isProcessOnly = false
        )
        return block to cursor
    }

    private fun startsTableBlock(lines: List<Pair<Int, RawReaderLine>>, idx: Int): Boolean {
        val trimmed = lines[idx].second.plainText.trim()
        if (ReaderClassifierHelper.isMarkdownPipeTableRow(trimmed)) return true
        if (idx + 1 >= lines.size) return false
        val nextTrimmed = lines[idx + 1].second.plainText.trim()
        if (trimmed.contains(" | ") && ReaderClassifierHelper.isTableSeparatorRow(nextTrimmed)) {
            return true
        }
        return areConsecutiveAlignedTableRows(lines[idx].second.plainText, lines[idx + 1].second.plainText)
    }

    private fun consumeTableBlock(
        lines: List<Pair<Int, RawReaderLine>>,
        startIdx: Int
    ): Pair<BookBlock.CodeBlock, Int> {
        val anchorIdx = lines[startIdx].first
        val firstTrimmed = lines[startIdx].second.plainText.trim()
        val isPipeMode = ReaderClassifierHelper.isMarkdownPipeTableRow(firstTrimmed) ||
            (
                startIdx + 1 < lines.size &&
                    ReaderClassifierHelper.isTableSeparatorRow(lines[startIdx + 1].second.plainText.trim())
                )
        val tableLines = mutableListOf<String>()
        var cursor = startIdx

        if (isPipeMode) {
            while (cursor < lines.size) {
                val raw = lines[cursor].second.plainText
                val trimmed = raw.trim()
                val validPipe = ReaderClassifierHelper.isMarkdownPipeTableRow(trimmed) ||
                    ReaderClassifierHelper.isTableSeparatorRow(trimmed) ||
                    trimmed.contains(" | ")
                if (!validPipe) break
                tableLines.add(raw)
                cursor++
            }
        } else {
            val anchorCols = extractAlignedColumns(lines[startIdx].second.plainText)
            tableLines.add(lines[startIdx].second.plainText)
            cursor++
            while (cursor < lines.size) {
                val raw = lines[cursor].second.plainText
                if (!matchesAlignedTableContinuation(raw, anchorCols)) break
                tableLines.add(raw)
                cursor++
            }
        }

        return BookBlock.CodeBlock(
            anchorLineIndex = anchorIdx,
            language = "table",
            lines = tableLines,
            isProcessOnly = false
        ) to cursor
    }

    private fun startsLineNumberedCodeBlock(lines: List<Pair<Int, RawReaderLine>>, idx: Int): Boolean {
        if (idx + 1 >= lines.size) return false
        return ReaderClassifierHelper.isLineNumberedCodeLine(lines[idx].second.plainText) &&
            ReaderClassifierHelper.isLineNumberedCodeLine(lines[idx + 1].second.plainText)
    }

    private fun consumeLineNumberedCodeBlock(
        lines: List<Pair<Int, RawReaderLine>>,
        startIdx: Int
    ): Pair<BookBlock.CodeBlock, Int> {
        val anchorIdx = lines[startIdx].first
        val codeLines = mutableListOf<String>()
        var cursor = startIdx
        while (cursor < lines.size) {
            val text = lines[cursor].second.plainText
            if (!ReaderClassifierHelper.isLineNumberedCodeLine(text)) break
            codeLines.add(text)
            cursor++
        }
        return BookBlock.CodeBlock(
            anchorLineIndex = anchorIdx,
            language = "",
            lines = codeLines,
            isProcessOnly = false
        ) to cursor
    }

    private fun areConsecutiveAlignedTableRows(lineA: String, lineB: String): Boolean {
        if (!isAlignedTableCandidateLine(lineA) || !isAlignedTableCandidateLine(lineB)) return false
        val colsA = extractAlignedColumns(lineA)
        val colsB = extractAlignedColumns(lineB)
        if (colsA.size >= 3 && colsB.size >= 3) return true
        if (colsA.size == 2 && colsB.size == 2) {
            val gapA = colsA[1].first - (colsA[0].first + colsA[0].second.length)
            val gapB = colsB[1].first - (colsB[0].first + colsB[0].second.length)
            val colAligned = kotlin.math.abs(colsA[1].first - colsB[1].first) <= 2
            return gapA >= 3 && gapB >= 3 && colAligned &&
                (displayColumnWidth(lineA.trim()) >= 20 || displayColumnWidth(lineB.trim()) >= 20)
        }
        return false
    }

    private fun matchesAlignedTableContinuation(rawLine: String, anchorCols: List<Pair<Int, String>>): Boolean {
        val trimmed = rawLine.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed.all { it == '-' || it == '─' || it == '=' || it.isWhitespace() }) {
            return trimmed.contains("--")
        }
        if (!isAlignedTableCandidateLine(rawLine)) return false
        val cols = extractAlignedColumns(rawLine)
        if (anchorCols.size >= 3) return cols.size >= 2 && (cols.size >= 3 || cols[1].first >= anchorCols[1].first - 2)
        return cols.size == 2 && kotlin.math.abs(cols[1].first - anchorCols[1].first) <= 2
    }

    private fun isAlignedTableCandidateLine(rawLine: String): Boolean {
        val trimmed = rawLine.trim()
        if (trimmed.isEmpty()) return false
        if (matchesExcludedTableSyntax(rawLine, trimmed)) return false
        return !ReaderClassifierHelper.isShellCommandPrompt(trimmed) &&
            !ReaderClassifierHelper.isAgentUserPromptLine(trimmed) &&
            !ReaderClassifierHelper.isAgentAssistantMarkerLine(trimmed)
    }

    private fun matchesExcludedTableSyntax(rawLine: String, trimmed: String): Boolean =
        BookReaderPatterns.HEADING_REGEX.matches(trimmed) ||
            trimmed.startsWith("> ") ||
            trimmed.startsWith("|") ||
            BookReaderPatterns.UNORDERED_LIST_REGEX.matches(rawLine) ||
            BookReaderPatterns.ORDERED_LIST_REGEX.matches(rawLine) ||
            BookReaderPatterns.FENCE_REGEX.matches(rawLine) ||
            BookReaderPatterns.DIVIDER_REGEX.matches(rawLine) ||
            ReaderClassifierHelper.isLineNumberedCodeLine(rawLine) ||
            isDiffHeaderOrMetaLine(rawLine)

    private fun extractAlignedColumns(line: String): List<Pair<Int, String>> {
        val trimmedEnd = line.trimEnd()
        if (trimmedEnd.isBlank()) return emptyList()
        return BookReaderPatterns.ALIGNED_TABLE_COL_REGEX.findAll(trimmedEnd)
            .map { it.range.first to it.value }
            .toList()
    }

    private fun isDiffHeaderOrMetaLine(text: String): Boolean {
        val trimmed = text.trim()
        return text.startsWith("--- ") ||
            text.startsWith("+++ ") ||
            BookReaderPatterns.HUNK_HEADER_REGEX.matches(trimmed) ||
            BookReaderPatterns.DIFF_META_PREFIXES.any { trimmed.startsWith(it) }
    }

    private fun classifyBlankDiffAction(
        lines: List<Pair<Int, RawReaderLine>>,
        cursor: Int,
        sawHunk: Boolean
    ): BlankDiffAction? {
        var nextIdx = cursor + 1
        while (nextIdx < lines.size && lines[nextIdx].second.plainText.isBlank()) {
            nextIdx++
        }
        val nextText = lines.getOrNull(nextIdx)?.second?.plainText ?: return null
        if (isDiffHeaderOrMetaLine(nextText)) return BlankDiffAction.RESET_HUNK
        if (!sawHunk) return null
        return if (continuesUnfencedHunkAfterBlank(lines, nextIdx)) BlankDiffAction.KEEP_HUNK else null
    }

    private fun continuesUnfencedHunkAfterBlank(lines: List<Pair<Int, RawReaderLine>>, startIdx: Int): Boolean {
        val first = lines[startIdx].second.plainText
        if (isStrictDiffChangeLine(first)) return true
        if (!first.startsWith(" ")) return false
        var scan = startIdx + 1
        while (scan < lines.size) {
            val t = lines[scan].second.plainText
            if (isDiffHeaderOrMetaLine(t) || isStrictDiffChangeLine(t)) return true
            if (t.isNotBlank() && (!hasDiffLinePrefix(t) || isMarkdownBullet(t))) return false
            scan++
        }
        return false
    }

    private fun isMarkdownBullet(text: String): Boolean = BookReaderPatterns.UNORDERED_LIST_REGEX.matches(text)

    private fun isStrictDiffChangeLine(text: String): Boolean =
        (text.startsWith("+") || text.startsWith("-")) && !isMarkdownBullet(text)

    private fun nextDiffHunkState(trimmed: String, sawHunk: Boolean): Boolean = when {
        trimmed.startsWith("diff --git ") || trimmed.startsWith("diff -u ") -> false
        BookReaderPatterns.HUNK_HEADER_REGEX.matches(trimmed) -> true
        else -> sawHunk
    }

    private fun isValidDiffBodyLine(text: String, trimmed: String, sawHunk: Boolean): Boolean =
        isDiffHeaderOrMetaLine(text) ||
            BookReaderPatterns.HUNK_HEADER_REGEX.matches(trimmed) ||
            (sawHunk && hasDiffLinePrefix(text))

    private fun hasDiffLinePrefix(text: String): Boolean =
        text.startsWith("+") || text.startsWith("-") || text.startsWith(" ")
}

private object ReaderTurnSegmenter {
    fun structureAgentEntries(entries: List<ParsedBlockEntry>): AgentStructuredResult {
        if (entries.isEmpty()) return AgentStructuredResult(emptyList(), 0, emptyList())
        val hasUserPrompts = entries.any { it.role == ParsedBlockRole.USER_PROMPT }
        val segmented = buildSegmentedAgentEntries(entries, hasUserPrompts)
        val maxTurn = segmented.maxOf { it.turnIndex }
        val retainedCandidates = selectRetainedAgentTurns(segmented, maxTurn)
        val retainedTurnIds = retainedCandidates.mapTo(HashSet(retainedCandidates.size)) { it.first }

        val finalEntries = segmented.map { entry ->
            if (entry.turnIndex !in retainedTurnIds && entry.role != ParsedBlockRole.DIVIDER) {
                entry.copy(block = withCompactHidden(entry.block))
            } else {
                entry
            }
        }
        val blocks = finalEntries.map { it.block }
        val anchorTurn = retainedCandidates.lastOrNull()?.first ?: maxTurn
        val anchorIdx = findLatestReplyAnchor(finalEntries, anchorTurn)
        val turns = retainedCandidates.mapIndexed { idx, (_, turn) ->
            turn.copy(turnNumber = idx + 1)
        }
        return AgentStructuredResult(blocks = blocks, anchorIndex = anchorIdx, turns = turns)
    }

    private fun selectRetainedAgentTurns(entries: List<ParsedBlockEntry>, maxTurn: Int): List<Pair<Int, BookTurn>> {
        val byTurn = entries.groupBy { it.turnIndex }
        val allCandidates = ArrayList<Pair<Int, BookTurn>>(maxTurn + 1)
        for (turnIdx in 0..maxTurn) {
            val turnEntries = byTurn[turnIdx].orEmpty()
            if (turnEntries.none { it.role != ParsedBlockRole.DIVIDER }) continue
            allCandidates.add(turnIdx to buildSingleBookTurn(allCandidates.size + 1, turnEntries))
        }
        val dialogueCandidates = allCandidates.filterNot { (_, turn) -> isNonDialogueSlashTurn(turn) }
        val deduplicated = collapseDuplicateRedrawTurns(dialogueCandidates)
        val effective = deduplicated.ifEmpty { allCandidates }
        return effective.takeLast(BookReaderConstants.MAX_COMPACT_AGENT_TURNS)
    }

    private fun collapseDuplicateRedrawTurns(candidates: List<Pair<Int, BookTurn>>): List<Pair<Int, BookTurn>> {
        if (candidates.size <= 1) return candidates
        val out = ArrayList<Pair<Int, BookTurn>>(candidates.size)
        for (i in candidates.indices) {
            if (i < candidates.lastIndex && isRedrawDuplicateOfNext(candidates[i].second, candidates[i + 1].second)) {
                continue
            }
            out.add(candidates[i])
        }
        return out
    }

    private fun isRedrawDuplicateOfNext(cur: BookTurn, next: BookTurn): Boolean {
        val curKey = normalizedPromptKey(cur)
        if (curKey.isEmpty()) return false
        val nextKey = normalizedPromptKey(next)
        val hasNoReadableReply = cur.bodyBlocks.isEmpty() && cur.progressSegments.isEmpty()
        if (hasNoReadableReply && curKey == nextKey) return true
        val hasOnlyPrompt = hasNoReadableReply && cur.rawBlocks.none { it.isProcessBlock() }
        return hasOnlyPrompt && nextKey.startsWith(curKey)
    }

    private fun normalizedPromptKey(turn: BookTurn): String {
        if (turn.promptBlocks.isEmpty()) return ""
        val combined = turn.promptBlocks.joinToString(" ") { it.toPlainCopyText() }
        val stripped = BookReaderPatterns.USER_PROMPT_PREFIX_STRIP_REGEX.replaceFirst(combined, "")
        return stripped.trim().replace(Regex("""\s+"""), " ")
    }

    private fun isNonDialogueSlashTurn(turn: BookTurn): Boolean {
        val firstPrompt = turn.promptBlocks.firstOrNull()?.toPlainCopyText() ?: return false
        val cleanPrompt = BookReaderPatterns.USER_PROMPT_PREFIX_STRIP_REGEX
            .replaceFirst(firstPrompt, "")
            .trim()
        val match = BookReaderPatterns.SLASH_COMMAND_TOKEN_REGEX.find(cleanPrompt) ?: return false
        val command = match.groupValues[1].lowercase()
        if (command in BookReaderPatterns.NON_DIALOGUE_SLASH_COMMANDS) return true
        return turn.bodyBlocks.isEmpty() && turn.progressSegments.isEmpty()
    }

    private fun buildSingleBookTurn(turnNumber: Int, turnEntries: List<ParsedBlockEntry>): BookTurn {
        val rawBlocks = trimDividerBlocks(turnEntries.map { it.block })
        val promptBlocks = turnEntries
            .filter { it.role == ParsedBlockRole.USER_PROMPT }
            .map { it.block }
        val segments = mutableListOf<List<BookBlock>>()
        val current = mutableListOf<BookBlock>()
        for (entry in turnEntries) {
            if (entry.role == ParsedBlockRole.USER_PROMPT) continue
            if (entry.role == ParsedBlockRole.PROCESS || entry.block.isProcessBlock()) {
                flushSegmentIfNonEmpty(current, segments)
            } else {
                current.add(entry.block)
            }
        }
        flushSegmentIfNonEmpty(current, segments)
        val progressSegments = if (segments.size >= 2) segments.dropLast(1) else emptyList()
        val bodyBlocks = segments.lastOrNull().orEmpty()
        return BookTurn(
            turnNumber = turnNumber,
            promptBlocks = promptBlocks,
            progressSegments = progressSegments,
            bodyBlocks = bodyBlocks,
            rawBlocks = rawBlocks
        )
    }

    private fun flushSegmentIfNonEmpty(current: MutableList<BookBlock>, segments: MutableList<List<BookBlock>>) {
        if (current.isEmpty()) return
        val cleaned = trimDividerBlocks(current)
        if (cleaned.isNotEmpty()) {
            segments.add(cleaned)
        }
        current.clear()
    }

    private fun trimDividerBlocks(blocks: List<BookBlock>): List<BookBlock> {
        val out = ArrayList<BookBlock>(blocks.size)
        for (block in blocks) {
            if (block is BookBlock.Divider && (out.isEmpty() || out.last() is BookBlock.Divider)) {
                continue
            }
            out.add(block)
        }
        while (out.isNotEmpty() && out.last() is BookBlock.Divider) {
            out.removeAt(out.lastIndex)
        }
        return out
    }

    fun structureTerminalEntries(
        entries: List<ParsedBlockEntry>,
        anchorLineIndex: Int,
        hasLiveMarker: Boolean
    ): Pair<List<BookBlock>, Int> {
        if (entries.isEmpty()) return emptyList<BookBlock>() to 0
        val outBlocks = mutableListOf<BookBlock>()
        var lastCommandBlockIdx: Int? = null
        var sawContent = false

        for (entry in entries) {
            if (entry.role == ParsedBlockRole.DIVIDER) {
                appendDividerIfNeeded(outBlocks, entry.block.anchorLineIndex)
                continue
            }
            if (entry.role == ParsedBlockRole.SHELL_COMMAND) {
                if (sawContent) appendDividerIfNeeded(outBlocks, entry.block.anchorLineIndex)
                lastCommandBlockIdx = outBlocks.size
            }
            outBlocks.add(entry.block)
            sawContent = true
        }

        val anchorIdx = resolveTerminalAnchorIndex(outBlocks, anchorLineIndex, hasLiveMarker, lastCommandBlockIdx)
        return outBlocks to anchorIdx
    }

    private fun appendDividerIfNeeded(outBlocks: MutableList<BookBlock>, anchorLineIndex: Int) {
        if (outBlocks.isNotEmpty() && outBlocks.last() !is BookBlock.Divider) {
            outBlocks.add(BookBlock.Divider(anchorLineIndex = anchorLineIndex))
        }
    }

    private fun resolveTerminalAnchorIndex(
        outBlocks: List<BookBlock>,
        anchorLineIndex: Int,
        hasLiveMarker: Boolean,
        lastCommandBlockIdx: Int?
    ): Int {
        if (!hasLiveMarker) return lastCommandBlockIdx ?: 0
        val idx = outBlocks.indexOfFirst { it.anchorLineIndex >= anchorLineIndex }
        return when {
            idx >= 0 -> idx
            anchorLineIndex > 0 && outBlocks.isNotEmpty() -> outBlocks.lastIndex
            else -> 0
        }
    }

    private fun buildSegmentedAgentEntries(
        entries: List<ParsedBlockEntry>,
        hasUserPrompts: Boolean
    ): List<ParsedBlockEntry> {
        val out = mutableListOf<ParsedBlockEntry>()
        var currentTurn = 0
        var sawTurnContent = false
        var sawAssistantReply = false

        for (entry in entries) {
            if (entry.role == ParsedBlockRole.DIVIDER) {
                appendEntryDividerIfNeeded(out, entry.block.anchorLineIndex, currentTurn)
                continue
            }
            if (shouldStartNewAgentTurn(entry.role, hasUserPrompts, sawTurnContent, sawAssistantReply)) {
                currentTurn++
                appendEntryDividerIfNeeded(out, entry.block.anchorLineIndex, currentTurn)
                sawAssistantReply = false
            }
            out.add(entry.copy(turnIndex = currentTurn))
            sawTurnContent = true
            if (!hasUserPrompts && isNonProcessAssistantRole(entry.role)) {
                sawAssistantReply = true
            }
        }
        return out
    }

    private fun shouldStartNewAgentTurn(
        role: ParsedBlockRole,
        hasUserPrompts: Boolean,
        sawTurnContent: Boolean,
        sawAssistantReply: Boolean
    ): Boolean = if (hasUserPrompts) {
        role == ParsedBlockRole.USER_PROMPT && sawTurnContent
    } else {
        role == ParsedBlockRole.ASSISTANT_MARKER && sawAssistantReply
    }

    private fun isNonProcessAssistantRole(role: ParsedBlockRole): Boolean =
        role == ParsedBlockRole.ASSISTANT_MARKER || role == ParsedBlockRole.NORMAL

    private fun appendEntryDividerIfNeeded(out: MutableList<ParsedBlockEntry>, anchorLineIndex: Int, turnIndex: Int) {
        if (out.isNotEmpty() && out.last().role != ParsedBlockRole.DIVIDER) {
            out.add(
                ParsedBlockEntry(
                    block = BookBlock.Divider(anchorLineIndex = anchorLineIndex),
                    role = ParsedBlockRole.DIVIDER,
                    turnIndex = turnIndex
                )
            )
        }
    }

    private fun findLatestReplyAnchor(entries: List<ParsedBlockEntry>, latestTurn: Int): Int {
        var latestTurnStartIdx = 0
        var firstFoundTurn = false
        var latestReplyIdx: Int? = null
        var prevRoleInTurn: ParsedBlockRole? = null

        for ((idx, entry) in entries.withIndex()) {
            if (entry.turnIndex != latestTurn || entry.role == ParsedBlockRole.DIVIDER) continue
            if (!firstFoundTurn) {
                latestTurnStartIdx = idx
                firstFoundTurn = true
            }
            val isReplyContent = !entry.block.isProcessBlock() && entry.role != ParsedBlockRole.USER_PROMPT
            val prevWasContent = prevRoleInTurn == ParsedBlockRole.ASSISTANT_MARKER ||
                prevRoleInTurn == ParsedBlockRole.NORMAL
            if (isReplyContent && !prevWasContent) {
                latestReplyIdx = idx
            }
            prevRoleInTurn = entry.role
        }
        return latestReplyIdx ?: latestTurnStartIdx
    }

    private fun withCompactHidden(block: BookBlock): BookBlock = when (block) {
        is BookBlock.Heading -> block.copy(isProcessOnly = true)
        is BookBlock.Paragraph -> block.copy(isProcessOnly = true)
        is BookBlock.BulletItem -> block.copy(isProcessOnly = true)
        is BookBlock.Quote -> block.copy(isProcessOnly = true)
        is BookBlock.CodeBlock -> block.copy(isProcessOnly = true)
        is BookBlock.Divider -> block
    }
}

fun classifyBookCalloutKind(block: BookBlock): BookCalloutKind {
    val spans = when (block) {
        is BookBlock.Paragraph -> block.spans
        is BookBlock.Quote -> block.spans
        is BookBlock.BulletItem -> block.spans
        else -> return BookCalloutKind.NONE
    }
    val text = spans.joinToString("") { it.text }.trimStart()
    if (text.isEmpty()) return BookCalloutKind.NONE
    val upper = text.uppercase()
    if (BookReaderPatterns.ERROR_CALLOUT_TOKENS.any { token ->
            text.startsWith(token) || upper.startsWith(token)
        } || BookReaderPatterns.ERROR_CALLOUT_PREFIX_REGEX.containsMatchIn(text)
    ) {
        return BookCalloutKind.ERROR
    }
    if (BookReaderPatterns.WARNING_CALLOUT_TOKENS.any { token ->
            text.startsWith(token) || upper.startsWith(token)
        } || BookReaderPatterns.WARNING_CALLOUT_PREFIX_REGEX.containsMatchIn(text)
    ) {
        return BookCalloutKind.WARNING
    }
    return BookCalloutKind.NONE
}

fun isDiffCodeBlock(language: String, lines: List<String>): Boolean {
    if (language.equals("diff", ignoreCase = true) || language.equals("patch", ignoreCase = true)) {
        return true
    }
    if (language.isNotBlank()) return false
    return lines.indices.any { idx ->
        val line = lines[idx]
        val t = line.trim()
        t.startsWith("diff --git ") ||
            t.startsWith("diff -u ") ||
            BookReaderPatterns.HUNK_HEADER_REGEX.matches(t) ||
            (line.startsWith("--- ") && lines.getOrNull(idx + 1)?.startsWith("+++ ") == true)
    }
}

fun classifyDiffLineKind(line: String): BookDiffLineKind? {
    val trimmed = line.trimStart()
    if (trimmed.isEmpty()) return null
    if (BookReaderPatterns.DIFF_META_PREFIXES.any { trimmed.startsWith(it) }) {
        return BookDiffLineKind.META
    }
    if (BookReaderPatterns.HUNK_HEADER_REGEX.matches(trimmed)) {
        return BookDiffLineKind.HUNK
    }
    if (line.startsWith("+") || trimmed.startsWith("+++ ")) {
        return BookDiffLineKind.ADD
    }
    if (line.startsWith("-") || trimmed.startsWith("--- ")) {
        return BookDiffLineKind.REMOVE
    }
    return null
}

private fun displayColumnWidth(text: String): Int {
    var cols = 0
    for (ch in text) {
        cols += if (ch.code >= 0x2E80) 2 else 1
    }
    return cols
}

private fun shouldJoinProseLines(prevTrimmed: String, nextTrimmed: String): Boolean {
    if (displayColumnWidth(prevTrimmed) < BookReaderPatterns.MIN_PROSE_JOIN_DISPLAY_COLS) return false
    val lastChar = prevTrimmed.lastOrNull() ?: return false
    if (lastChar in listOf('。', '！', '？', '.', '!', '?', ':', '：')) return false
    return nextTrimmed.isNotEmpty()
}

private fun needsSpaceJoin(prevTrimmed: String, nextTrimmed: String): Boolean {
    val prevLast = prevTrimmed.lastOrNull() ?: return false
    val nextFirst = nextTrimmed.firstOrNull() ?: return false
    if (prevLast.code >= 0x2E80 || nextFirst.code >= 0x2E80) return false
    if (prevLast in BookReaderPatterns.NO_SPACE_WRAP_TRAILERS) {
        val beforeLast = prevTrimmed.getOrNull(prevTrimmed.length - 2)
        if (beforeLast != null && !beforeLast.isWhitespace()) return false
    }
    return true
}

private fun trimLeadingBoxRuleSpans(spans: MutableList<BookTextSpan>) {
    while (spans.isNotEmpty()) {
        val first = spans[0]
        val stripped = first.text.trimStart { it.isWhitespace() || it.code in 0x2500..0x257F }
        if (stripped.isEmpty()) {
            spans.removeAt(0)
        } else {
            spans[0] = first.copy(text = stripped)
            break
        }
    }
}

private fun trimTrailingBoxRuleSpans(spans: MutableList<BookTextSpan>) {
    while (spans.isNotEmpty()) {
        val last = spans.last()
        val stripped = last.text.trimEnd { it.isWhitespace() || it.code in 0x2500..0x257F }
        if (stripped.isEmpty()) {
            spans.removeAt(spans.lastIndex)
        } else {
            spans[spans.lastIndex] = last.copy(text = stripped)
            break
        }
    }
}

private fun expandInlineMarkdown(spans: List<BookTextSpan>, forcedStyle: BookTextStyle?): List<BookTextSpan> {
    val out = mutableListOf<BookTextSpan>()
    for (span in spans) {
        val baseStyle = forcedStyle ?: span.style
        if (span.style == BookTextStyle.MUTED || (forcedStyle == null && span.style == BookTextStyle.CODE)) {
            appendMergedSpan(out, span.text, span.style, span.isItalic)
            continue
        }
        parseInlineTokens(span.text, baseStyle, span.isItalic, out)
    }
    return out
}

private fun parseInlineTokens(
    text: String,
    baseStyle: BookTextStyle,
    baseItalic: Boolean,
    out: MutableList<BookTextSpan>
) {
    var idx = 0
    val plainBuf = StringBuilder()
    fun flushPlain() {
        if (plainBuf.isNotEmpty()) {
            appendMergedSpan(out, plainBuf.toString(), baseStyle, baseItalic)
            plainBuf.setLength(0)
        }
    }

    while (idx < text.length) {
        if (text.startsWith("**", idx)) {
            val close = text.indexOf("**", idx + 2)
            if (close > idx + 2) {
                flushPlain()
                appendMergedSpan(out, text.substring(idx + 2, close), BookTextStyle.BOLD, baseItalic)
                idx = close + 2
                continue
            }
        }
        if (text[idx] == '`') {
            val close = text.indexOf('`', idx + 1)
            if (close > idx + 1) {
                flushPlain()
                appendMergedSpan(out, text.substring(idx + 1, close), BookTextStyle.CODE, isItalic = false)
                idx = close + 1
                continue
            }
        }
        plainBuf.append(text[idx])
        idx++
    }
    flushPlain()
}

private fun appendMergedSpan(
    spans: MutableList<BookTextSpan>,
    text: String,
    style: BookTextStyle,
    isItalic: Boolean = false
) {
    if (text.isEmpty()) return
    val last = spans.lastOrNull()
    if (last != null && last.style == style && last.isItalic == isItalic) {
        spans[spans.lastIndex] = last.copy(text = last.text + text)
    } else {
        spans.add(BookTextSpan(text = text, style = style, isItalic = isItalic))
    }
}

private fun appendRuns(target: MutableList<BookTextSpan>, runs: List<BookTextSpan>) {
    for (span in runs) {
        appendMergedSpan(target, span.text, span.style, span.isItalic)
    }
}

private fun dropPrefixChars(spans: List<BookTextSpan>, count: Int): List<BookTextSpan> {
    if (count <= 0) return spans
    var remaining = count
    val out = ArrayList<BookTextSpan>(spans.size)
    for (span in spans) {
        if (remaining <= 0) {
            out.add(span)
            continue
        }
        if (span.text.length <= remaining) {
            remaining -= span.text.length
        } else {
            out.add(span.copy(text = span.text.substring(remaining)))
            remaining = 0
        }
    }
    return out
}

private fun stripLeadingAssistantMarker(spans: MutableList<BookTextSpan>) {
    val combined = spans.joinToString("") { it.text }
    val leadingWs = combined.indexOfFirst { !it.isWhitespace() }.let { if (it < 0) return else it }
    val matchedPrefix = BookReaderPatterns.AGENT_ASSISTANT_PREFIXES.firstOrNull {
        combined.startsWith(it, startIndex = leadingWs)
    } ?: return
    trimFrontChars(spans, leadingWs + matchedPrefix.length)
    trimLeadingWhitespace(spans)
}

private fun trimLeadingWhitespace(spans: MutableList<BookTextSpan>) {
    while (spans.isNotEmpty()) {
        val first = spans[0]
        val stripped = first.text.trimStart()
        if (stripped.isEmpty()) {
            spans.removeAt(0)
        } else {
            spans[0] = first.copy(text = stripped)
            break
        }
    }
}

private fun trimTrailingSpanWhitespace(spans: MutableList<BookTextSpan>) {
    while (spans.isNotEmpty()) {
        val last = spans.last()
        val stripped = last.text.trimEnd()
        if (stripped.isEmpty()) {
            spans.removeAt(spans.lastIndex)
        } else {
            spans[spans.lastIndex] = last.copy(text = stripped)
            break
        }
    }
}

private fun trimFrontChars(spans: MutableList<BookTextSpan>, count: Int) {
    var remaining = count
    while (spans.isNotEmpty() && remaining > 0) {
        val first = spans[0]
        if (first.text.length <= remaining) {
            remaining -= first.text.length
            spans.removeAt(0)
        } else {
            spans[0] = first.copy(text = first.text.substring(remaining))
            remaining = 0
        }
    }
}

private fun trimBackChars(spans: MutableList<BookTextSpan>, count: Int) {
    var remaining = count
    while (spans.isNotEmpty() && remaining > 0) {
        val last = spans.last()
        if (last.text.length <= remaining) {
            remaining -= last.text.length
            spans.removeAt(spans.lastIndex)
        } else {
            spans[spans.lastIndex] = last.copy(text = last.text.dropLast(remaining))
            remaining = 0
        }
    }
}

/**
 * Coordinates thread-safe Book Reader extraction / remote payload loading across IO callbacks and
 * the Main UI thread, guaranteeing stale loads or dismissed modals never resurrect out of order.
 */
internal class BookReaderLoadCoordinator(
    private val scope: CoroutineScope,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val workerDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val onPublish: (BookDocument?) -> Unit
) {
    private val lock = Any()
    private var requestSeq = 0L
    private var activeJob: Job? = null

    fun submit(loader: suspend () -> BookDocument?, canPublish: () -> Boolean = { true }) {
        val seq: Long
        val prevJob: Job?
        synchronized(lock) {
            seq = ++requestSeq
            prevJob = activeJob
            activeJob = null
        }
        prevJob?.cancel()
        val job = scope.launch(mainDispatcher) {
            if (synchronized(lock) { seq != requestSeq }) return@launch
            val doc = runCatching {
                withContext(workerDispatcher) { loader() }
            }.getOrElse { error ->
                if (error is CancellationException) throw error
                null
            }
            if (doc != null && canPublish() && synchronized(lock) { seq == requestSeq }) {
                onPublish(doc)
            }
        }
        val cancelLate = synchronized(lock) {
            if (seq == requestSeq) {
                activeJob = job
                false
            } else {
                true
            }
        }
        if (cancelLate) {
            job.cancel()
        }
    }

    fun dismiss() {
        val seq: Long
        val prevJob: Job?
        synchronized(lock) {
            seq = ++requestSeq
            prevJob = activeJob
            activeJob = null
        }
        prevJob?.cancel()
        val job = scope.launch(mainDispatcher) {
            if (synchronized(lock) { seq == requestSeq }) {
                onPublish(null)
            }
        }
        val cancelLate = synchronized(lock) {
            if (seq == requestSeq) {
                activeJob = job
                false
            } else {
                true
            }
        }
        if (cancelLate) {
            job.cancel()
        }
    }
}
