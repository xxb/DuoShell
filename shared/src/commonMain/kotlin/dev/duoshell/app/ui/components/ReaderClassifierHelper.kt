/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

internal object ReaderClassifierHelper {
    fun inferBookContentKind(lines: List<RawReaderLine>): BookContentKind {
        val activeLines = extractUnfencedTrimmedLines(lines)
        val hasStrong = activeLines.any {
            isStrongAgentSignal(it) || BookReaderPatterns.AGENT_USER_WORD_REGEX.matches(it)
        }
        val moderateTools = activeLines.count(::isModerateAgentToolLine)
        val hasShellPrompts = activeLines.any {
            isShellCommandPrompt(it) && !it.startsWith("❯ ") && !it.startsWith("› ")
        }
        return if (hasStrong || (moderateTools >= 2 && !hasShellPrompts)) {
            BookContentKind.AGENT
        } else {
            BookContentKind.TERMINAL
        }
    }

    fun isAgentChromeStatusLine(trimmed: String): Boolean = trimmed.contains(" · ") &&
        BookReaderPatterns.AGENT_CHROME_STATUS_TOKENS.any { trimmed.contains(it, ignoreCase = true) }

    fun isStrongAgentSignal(trimmed: String): Boolean {
        val content = AgentProcessStyleHelper.stripLeadingGutterBar(trimmed)
        val stripped = ReaderStylePredicates.stripLeadingAgentMarker(content)
        return isAgentAssistantMarkerLine(content) ||
            isAgentChromeStatusLine(content) ||
            BookReaderPatterns.COMPACTED_BANNER_REGEX.matches(content) ||
            BookReaderPatterns.RESUME_CMD_REGEX.matches(content) ||
            ReaderStylePredicates.isStrongAgentProcessPattern(content, stripped)
    }

    fun isModerateAgentToolLine(trimmed: String): Boolean {
        val content = AgentProcessStyleHelper.stripLeadingGutterBar(trimmed)
        val stripped = ReaderStylePredicates.stripLeadingAgentMarker(content)
        val directMatch = AgentProcessStyleHelper.hasUnquotedProcessHint(content) ||
            AgentProcessStyleHelper.isLeadingNonBrailleSpinnerLine(content) ||
            matchesModerateToolRegex(content, stripped)
        val blockedByRuntime = BookReaderPatterns.COUNTED_RUNTIME_TOOL_PREFIX_REGEX.containsMatchIn(stripped)
        return directMatch || (
            !blockedByRuntime && BookReaderPatterns.TOOL_ACTION_PREFIXES.any { stripped.startsWith(it) }
            )
    }

    private fun matchesModerateToolRegex(content: String, stripped: String): Boolean =
        BookReaderPatterns.COLLAPSED_SUMMARY_COUNT_REGEX.matches(stripped) ||
            BookReaderPatterns.MARKED_GENERIC_TOOL_CALL_REGEX.matches(content) ||
            listOf(
                BookReaderPatterns.AGENT_TIMER_OR_RUNTIME_TOOL_REGEX,
                BookReaderPatterns.SHORT_COUNTED_FILE_TOOL_REGEX,
                BookReaderPatterns.EXPLORED_REGEX
            ).any { it.matches(stripped) }

    fun isAgentProcessLine(runs: List<BookTextSpan>, trimmed: String, rawText: String = trimmed): Boolean {
        val content = AgentProcessStyleHelper.stripLeadingGutterBar(trimmed)
        val stripped = ReaderStylePredicates.stripLeadingAgentMarker(content)
        return when {
            ReaderStylePredicates.isLineNumberedCodeLine(content) -> false
            ReaderStylePredicates.isLineMutedOnly(runs) -> true
            ReaderPromptClassifier.hasPromptSafeIndent(rawText) &&
                ReaderPromptClassifier.isExplicitAgentUserPrefix(content) -> false
            AgentProcessStyleHelper.isStyledTerminalProcessLine(runs, rawText, content) -> true
            else -> ReaderStylePredicates.isStrongAgentProcessPattern(content, stripped) ||
                isModerateAgentToolLine(content)
        }
    }

    fun isAgentUserPromptLine(
        line: RawReaderLine,
        trimmed: String,
        context: PromptDetectContext,
        isFirstLine: Boolean
    ): Boolean = ReaderPromptClassifier.isAgentUserPromptLine(line, trimmed, context, isFirstLine)

    fun isAgentUserPromptLine(trimmed: String): Boolean = ReaderPromptClassifier.isExplicitAgentUserPrefix(trimmed)

    fun isAgentAssistantMarkerLine(trimmed: String): Boolean =
        ReaderPromptClassifier.isAgentAssistantMarkerLine(trimmed)

    fun isShellCommandPrompt(trimmed: String): Boolean = ReaderPromptClassifier.isShellCommandPrompt(trimmed)
}

private fun extractUnfencedTrimmedLines(lines: List<RawReaderLine>): List<String> {
    val out = ArrayList<String>(lines.size)
    var inFence = false
    for (line in lines) {
        val text = line.plainText
        val trimmed = text.trim()
        when {
            trimmed.isEmpty() -> Unit
            inFence -> if (trimmed.length >= 3 && trimmed.all { it == '`' }) inFence = false
            BookReaderPatterns.FENCE_REGEX.matches(text) -> inFence = true
            else -> out.add(trimmed)
        }
    }
    return out
}
