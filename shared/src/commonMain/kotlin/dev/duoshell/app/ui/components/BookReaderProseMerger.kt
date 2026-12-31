/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

internal object BookReaderProseMerger {
    fun mergeUserPromptContinuationLines(
        lines: List<Pair<Int, RawReaderLine>>,
        startIdx: Int,
        mergedRuns: MutableList<BookTextSpan>,
        scanCtx: BlockScanContext
    ): Int {
        val firstLine = lines[startIdx].second
        val accentFg = firstLine.uniformAccentFgToken
        val boldOnly = ReaderPromptClassifier.isLineBoldOnly(firstLine.runs)
        return if (!scanCtx.isAgent || (accentFg == null && !boldOnly)) {
            val rule = ProseMergeRule(
                isAgent = scanCtx.isAgent,
                firstRole = ParsedBlockRole.USER_PROMPT,
                promptCtx = scanCtx.promptCtx,
                allowNormalForUserPrompt = true
            )
            mergeContinuationLines(lines, startIdx, mergedRuns, rule, isProcess = false)
        } else {
            mergeStyledUserPromptLines(lines, startIdx, mergedRuns, scanCtx, accentFg)
        }
    }

    fun mergeContinuationLines(
        lines: List<Pair<Int, RawReaderLine>>,
        startIdx: Int,
        mergedRuns: MutableList<BookTextSpan>,
        rule: ProseMergeRule,
        isProcess: Boolean
    ): Int {
        var hasWideLine = displayColumnWidth(lines[startIdx].second.plainText.trim()) >=
            BookReaderPatterns.MIN_PROSE_JOIN_DISPLAY_COLS
        var cursor = startIdx + 1
        var merging = true
        while (cursor < lines.size && merging) {
            val candidate = lines[cursor].second
            val trimmed = candidate.plainText.trim()
            val prevText = lines[cursor - 1].second.plainText.trimEnd()
            val canContinue = ProtectedBlockParser.tryParseProtectedBlock(lines, cursor) == null &&
                canMergeContinuationLine(candidate, trimmed, prevText, hasWideLine, rule)
            if (!canContinue) {
                merging = false
            } else {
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
        }
        return cursor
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
        var merging = true
        while (cursor < lines.size && merging) {
            val candidate = lines[cursor].second
            val trimmed = candidate.plainText.trim()
            if (trimmed.isEmpty()) {
                val bridged = tryBridgeStyledPromptBlankLine(lines, cursor, accentFg, scanCtx)
                if (bridged == null) {
                    merging = false
                } else {
                    appendMergedSpan(mergedRuns, "\n\n", BookTextStyle.PLAIN)
                    appendRuns(mergedRuns, bridged.runs.toMutableList().also { trimLeadingWhitespace(it) })
                    prevLine = bridged
                    cursor += 2
                }
            } else if (!canMergeStyledPromptLine(candidate, trimmed, accentFg, scanCtx)) {
                merging = false
            } else {
                appendStyledPromptSeparator(mergedRuns, prevLine.plainText.trim(), trimmed)
                appendRuns(mergedRuns, candidate.runs.toMutableList().also { trimLeadingWhitespace(it) })
                prevLine = candidate
                cursor++
            }
        }
        return cursor
    }

    private fun tryBridgeStyledPromptBlankLine(
        lines: List<Pair<Int, RawReaderLine>>,
        blankIdx: Int,
        accentFg: Int?,
        scanCtx: BlockScanContext
    ): RawReaderLine? {
        val next = if (accentFg != null && blankIdx + 1 < lines.size) lines[blankIdx + 1].second else null
        val nextTrimmed = next?.plainText?.trim().orEmpty()
        return if (next == null || nextTrimmed.isEmpty() || next.precededByHorizontalRule) {
            null
        } else {
            next.takeIf { canMergeStyledPromptLine(it, nextTrimmed, accentFg, scanCtx) }
        }
    }

    private fun canMergeStyledPromptLine(
        candidate: RawReaderLine,
        trimmed: String,
        accentFg: Int?,
        scanCtx: BlockScanContext
    ): Boolean {
        val blocked = candidate.precededByHorizontalRule ||
            BookReaderPatterns.FENCE_REGEX.matches(candidate.plainText) ||
            BookReaderPatterns.DIVIDER_REGEX.matches(candidate.plainText) ||
            ReaderStylePredicates.isLineMutedOnly(candidate.runs) ||
            ReaderPromptClassifier.isAgentUserPromptLine(candidate, trimmed, scanCtx.promptCtx, isFirstLine = false) ||
            ReaderClassifierHelper.isAgentProcessLine(candidate.runs, trimmed, candidate.plainText)
        return !blocked && if (accentFg != null) {
            candidate.uniformAccentFgToken == accentFg
        } else {
            ReaderPromptClassifier.isLineBoldOnly(candidate.runs) &&
                !BookReaderLineRoleClassifier.looksLikeStructuralLineStart(
                    candidate,
                    trimmed,
                    scanCtx.isAgent,
                    scanCtx.promptCtx
                )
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

    private fun canMergeContinuationLine(
        candidate: RawReaderLine,
        trimmed: String,
        prevText: String,
        hasWideLine: Boolean,
        rule: ProseMergeRule
    ): Boolean {
        val prevTrimmedStart = prevText.trimStart()
        val blockedPrefix = prevTrimmedStart.startsWith("|") ||
            prevTrimmedStart.startsWith("├") ||
            prevTrimmedStart.startsWith("└")
        val blockedSyntax = trimmed.isEmpty() ||
            BookReaderPatterns.FENCE_REGEX.matches(candidate.plainText) ||
            BookReaderPatterns.DIVIDER_REGEX.matches(candidate.plainText) ||
            BookReaderLineRoleClassifier.looksLikeStructuralLineStart(candidate, trimmed, rule.isAgent, rule.promptCtx)
        return !blockedPrefix &&
            !blockedSyntax &&
            matchesContinuationRole(candidate, trimmed, rule) &&
            matchesWrapGeometry(candidate, trimmed, prevText, hasWideLine, rule)
    }

    private fun matchesContinuationRole(candidate: RawReaderLine, trimmed: String, rule: ProseMergeRule): Boolean {
        val candidateScanCtx = BlockScanContext(
            isAgent = rule.isAgent,
            inProcessContinuation = false,
            promptCtx = rule.promptCtx,
            firstNonBlankPos = -1
        )
        val candidateRole = BookReaderLineRoleClassifier.classifyLineRole(
            candidate,
            trimmed,
            candidateScanCtx,
            isFirstLine = false
        )
        val processMismatch = (candidateRole == ParsedBlockRole.PROCESS) != (rule.firstRole == ParsedBlockRole.PROCESS)
        val agentProcess = rule.isAgent &&
            candidateRole == ParsedBlockRole.PROCESS &&
            ReaderClassifierHelper.isAgentProcessLine(candidate.runs, trimmed, candidate.plainText)
        return if (rule.allowNormalForUserPrompt) {
            candidateRole == ParsedBlockRole.NORMAL
        } else {
            !processMismatch &&
                !agentProcess &&
                candidateRole != ParsedBlockRole.ASSISTANT_MARKER &&
                candidateRole != ParsedBlockRole.USER_PROMPT
        }
    }

    private fun matchesWrapGeometry(
        candidate: RawReaderLine,
        trimmed: String,
        prevText: String,
        hasWideLine: Boolean,
        rule: ProseMergeRule
    ): Boolean {
        val prevTrimmed = prevText.trimEnd()
        val lastChar = prevTrimmed.lastOrNull()
        val candidateIndent = candidate.plainText.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
        return lastChar != null &&
            lastChar !in BookReaderPatterns.SENTENCE_TERMINATORS && (
                shouldJoinProseLines(prevTrimmed, trimmed) ||
                    candidateIndent >= rule.minContinuationIndent ||
                    (rule.isAgent && hasWideLine)
                )
    }
}
