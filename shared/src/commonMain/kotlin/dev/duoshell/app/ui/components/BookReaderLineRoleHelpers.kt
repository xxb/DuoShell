/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.components

internal data class BlockScanContext(
    val isAgent: Boolean,
    val inProcessContinuation: Boolean,
    val promptCtx: PromptDetectContext,
    val firstNonBlankPos: Int
)

internal data class ProseMergeRule(
    val isAgent: Boolean,
    val firstRole: ParsedBlockRole,
    val promptCtx: PromptDetectContext,
    val allowNormalForUserPrompt: Boolean = false,
    val minContinuationIndent: Int = Int.MAX_VALUE
)

internal object BookReaderLineRoleClassifier {
    fun looksLikeStructuralLineStart(
        line: RawReaderLine,
        trimmed: String,
        isAgent: Boolean,
        promptCtx: PromptDetectContext
    ): Boolean {
        val hasPrefix = hasMarkdownStructuralPrefix(line, trimmed) ||
            hasModePromptStart(line, trimmed, isAgent, promptCtx)
        return hasPrefix || ReaderStylePredicates.isStandaloneBoldHeading(
            line.runs,
            trimmed,
            isLineProcessForKind(line, trimmed, isAgent, inProcessContinuation = false)
        )
    }

    fun classifyLineRole(
        line: RawReaderLine,
        trimmed: String,
        scanCtx: BlockScanContext,
        isFirstLine: Boolean
    ): ParsedBlockRole = if (scanCtx.isAgent) {
        when {
            ReaderPromptClassifier.isAgentUserPromptLine(line, trimmed, scanCtx.promptCtx, isFirstLine) ->
                ParsedBlockRole.USER_PROMPT
            isLineProcessForKind(
                line,
                trimmed,
                isAgent = true,
                inProcessContinuation = scanCtx.inProcessContinuation
            ) ->
                ParsedBlockRole.PROCESS
            ReaderPromptClassifier.isAgentAssistantMarkerLine(trimmed) -> ParsedBlockRole.ASSISTANT_MARKER
            else -> ParsedBlockRole.NORMAL
        }
    } else {
        when {
            ReaderPromptClassifier.isShellCommandPrompt(trimmed) -> ParsedBlockRole.SHELL_COMMAND
            ReaderStylePredicates.isLineMutedOnly(line.runs) -> ParsedBlockRole.PROCESS
            else -> ParsedBlockRole.NORMAL
        }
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

    private fun isDiffStartPrefix(trimmed: String): Boolean = trimmed.startsWith("diff --git ") ||
        trimmed.startsWith("diff -u ") ||
        BookReaderPatterns.HUNK_HEADER_REGEX.matches(trimmed)

    private fun hasModePromptStart(
        line: RawReaderLine,
        trimmed: String,
        isAgent: Boolean,
        promptCtx: PromptDetectContext
    ): Boolean = if (isAgent) {
        ReaderPromptClassifier.isAgentUserPromptLine(line, trimmed, promptCtx, isFirstLine = false) ||
            ReaderPromptClassifier.isAgentAssistantMarkerLine(trimmed)
    } else {
        ReaderPromptClassifier.isShellCommandPrompt(trimmed)
    }

    private fun isLineProcessForKind(
        line: RawReaderLine,
        trimmed: String,
        isAgent: Boolean,
        inProcessContinuation: Boolean
    ): Boolean = if (!isAgent) {
        ReaderStylePredicates.isLineMutedOnly(line.runs)
    } else {
        ReaderClassifierHelper.isAgentProcessLine(line.runs, trimmed, line.plainText) ||
            (inProcessContinuation && isIndentedContinuationLine(line.plainText, trimmed))
    }

    private fun isIndentedContinuationLine(rawText: String, trimmed: String): Boolean =
        (rawText.startsWith("  ") || rawText.startsWith("\t")) &&
            !ReaderClassifierHelper.isAgentUserPromptLine(trimmed) &&
            !ReaderClassifierHelper.isAgentAssistantMarkerLine(trimmed) &&
            !BookReaderPatterns.HEADING_REGEX.matches(trimmed)
}
