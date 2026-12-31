/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

internal object ReaderStylePredicates {
    fun isStrongAgentProcessPattern(trimmed: String, stripped: String): Boolean =
        isThinkingOrSpinnerPattern(trimmed, stripped) ||
            BookReaderPatterns.TOOL_CALL_PAREN_REGEX.containsMatchIn(stripped) ||
            BookReaderPatterns.SUBSTEP_PREFIXES.any { trimmed.startsWith(it) } ||
            BookReaderPatterns.MORE_ACTIONS_REGEX.matches(stripped) ||
            BookReaderPatterns.PLUS_LINES_REGEX.matches(stripped)

    fun isThinkingOrSpinnerPattern(trimmed: String, stripped: String): Boolean =
        BookReaderPatterns.THINKING_EXACT_REGEX.matches(stripped) ||
            BookReaderPatterns.REASONING_EXACT_REGEX.matches(stripped) ||
            BookReaderPatterns.PREFIXED_THOUGHT_REGEX.matches(trimmed) ||
            BookReaderPatterns.SPINNER_PHRASE_REGEX.matches(stripped) ||
            isBrailleSpinnerLine(trimmed)

    fun isLineMutedOnly(runs: List<BookTextSpan>): Boolean {
        val nonBlank = runs.filter { it.text.isNotBlank() }
        return nonBlank.isNotEmpty() && nonBlank.all { it.style == BookTextStyle.MUTED }
    }

    fun isBrailleSpinnerLine(trimmed: String): Boolean = trimmed.firstOrNull()?.let { it in '\u2801'..'\u28FF' } == true

    fun stripLeadingAgentMarker(trimmed: String): String = BookReaderPatterns.AGENT_MARKER_STRIP_PREFIXES
        .firstOrNull { trimmed.startsWith(it) }
        ?.let { trimmed.substring(it.length).trimStart() }
        ?: trimmed

    fun isMarkdownPipeTableRow(trimmed: String): Boolean = trimmed.startsWith("|") && trimmed.count { it == '|' } >= 2

    fun isTableSeparatorRow(trimmed: String): Boolean = trimmed.contains('|') &&
        (trimmed.contains("---") || trimmed.contains("───")) &&
        BookReaderPatterns.PIPE_SEPARATOR_ROW_REGEX.matches(trimmed)

    fun isStandaloneBoldHeading(runs: List<BookTextSpan>, trimmed: String, isMutedLine: Boolean): Boolean {
        val lenOk = trimmed.length in
            BookReaderPatterns.MIN_STANDALONE_TITLE_LEN..BookReaderPatterns.MAX_BOLD_STANDALONE_TITLE_LEN
        val notSpecialLine = !ReaderPromptClassifier.isShellCommandPrompt(trimmed) &&
            !ReaderPromptClassifier.isExplicitAgentUserPrefix(trimmed) &&
            !ReaderPromptClassifier.isAgentAssistantMarkerLine(trimmed)
        val nonBlank = runs.filter { it.text.isNotBlank() }
        val allBold = nonBlank.isNotEmpty() && nonBlank.all { it.style == BookTextStyle.BOLD }
        val lastChar = trimmed.lastOrNull()
        val endingOk = lastChar == null || (
            lastChar !in BookReaderPatterns.BOLD_HEADING_FORBIDDEN_ENDINGS && (
                (lastChar != '?' && lastChar != '？') ||
                    trimmed.length <= BookReaderPatterns.MAX_BOLD_QUESTION_HEADING_LEN
                )
            )
        return !isMutedLine && lenOk && notSpecialLine && allBold && endingOk
    }

    fun isLineNumberedCodeLine(rawLine: String): Boolean {
        val match = BookReaderPatterns.LINE_NUMBERED_CODE_REGEX.matchEntire(rawLine)
        return match != null && (
            match.groupValues[2] != ":" || !BookReaderPatterns.CLOCK_TIMESTAMP_REGEX.matches(rawLine)
            )
    }
}
