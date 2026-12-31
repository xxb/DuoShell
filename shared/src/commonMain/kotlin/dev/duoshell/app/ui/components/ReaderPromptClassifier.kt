/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

internal object ReaderPromptClassifier {
    fun buildPromptDetectContext(lines: List<Pair<Int, RawReaderLine>>): PromptDetectContext {
        var hasExplicitNonGt = false
        var hasStyledGt = false
        for (idx in lines.indices) {
            val line = lines[idx].second
            if (!ReaderStylePredicates.isLineMutedOnly(line.runs)) {
                val trimmed = line.plainText.trim()
                if (hasPromptSafeIndent(line.plainText) && isExplicitAgentUserPrefix(trimmed)) {
                    hasExplicitNonGt = true
                } else if (isColumnZeroGtLine(line, trimmed) &&
                    !isMarkdownCalloutQuote(trimmed) &&
                    isStyledPromptLine(line)
                ) {
                    hasStyledGt = true
                }
            }
        }
        return PromptDetectContext(hasExplicitNonGtPrompts = hasExplicitNonGt, hasStyledGtPrompts = hasStyledGt)
    }

    fun isExplicitAgentUserPrefix(trimmed: String): Boolean =
        BookReaderPatterns.AGENT_USER_PREFIXES.any { trimmed.startsWith(it) } ||
            BookReaderPatterns.AGENT_USER_WORD_REGEX.matches(trimmed)

    fun hasPromptSafeIndent(rawText: String): Boolean = !rawText.startsWith("  ") && !rawText.startsWith("\t")

    fun isStyledPromptLine(line: RawReaderLine): Boolean = !ReaderStylePredicates.isLineMutedOnly(line.runs) &&
        (line.uniformAccentFgToken != null || isLineBoldOnly(line.runs))

    fun isAgentUserPromptLine(
        line: RawReaderLine,
        trimmed: String,
        context: PromptDetectContext,
        isFirstLine: Boolean
    ): Boolean {
        val explicit = !ReaderStylePredicates.isLineMutedOnly(line.runs) &&
            hasPromptSafeIndent(line.plainText) &&
            isExplicitAgentUserPrefix(trimmed)
        val gtCandidate = !ReaderStylePredicates.isLineMutedOnly(line.runs) &&
            isColumnZeroGtLine(line, trimmed) &&
            (!isMarkdownCalloutQuote(trimmed) || isStyledPromptLine(line))
        val gtMatched = gtCandidate && if (context.hasStyledGtPrompts) {
            isStyledPromptLine(line)
        } else {
            line.precededByHorizontalRule || (!context.hasExplicitNonGtPrompts && isFirstLine)
        }
        return explicit || gtMatched
    }

    fun isLineBoldOnly(runs: List<BookTextSpan>): Boolean {
        val nonBlank = runs.filter { it.text.isNotBlank() }
        return nonBlank.isNotEmpty() && nonBlank.all { it.style == BookTextStyle.BOLD }
    }

    fun isAgentAssistantMarkerLine(trimmed: String): Boolean =
        BookReaderPatterns.AGENT_ASSISTANT_PREFIXES.any { trimmed.startsWith(it) } ||
            BookReaderPatterns.AGENT_ASSISTANT_WORD_REGEX.matches(trimmed)

    fun isShellCommandPrompt(trimmed: String): Boolean = trimmed.isNotEmpty() && !trimmed.startsWith("#") && (
        BookReaderPatterns.BARE_SHELL_PROMPT_REGEX.matches(trimmed) ||
            BookReaderPatterns.USER_HOST_PROMPT_REGEX.matches(trimmed) ||
            BookReaderPatterns.PATH_PROMPT_REGEX.matches(trimmed) ||
            BookReaderPatterns.BRACKET_PROMPT_REGEX.matches(trimmed)
        )

    private fun isColumnZeroGtLine(line: RawReaderLine, trimmed: String): Boolean = !line.strippedBoxEdge &&
        line.plainText.startsWith("> ") &&
        BookReaderPatterns.AGENT_GT_PROMPT_REGEX.matches(trimmed)

    private fun isMarkdownCalloutQuote(trimmed: String): Boolean =
        trimmed.startsWith("> [!", ignoreCase = true) || trimmed.startsWith("> >")
}
