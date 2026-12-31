/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

internal object BookReaderPatterns {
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
