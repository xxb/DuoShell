/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.components

internal object BookReaderTurnBuilder {
    fun selectRetainedAgentTurns(entries: List<ParsedBlockEntry>, maxTurn: Int): List<Pair<Int, BookTurn>> {
        val byTurn = entries.groupBy { it.turnIndex }
        val allCandidates = ArrayList<Pair<Int, BookTurn>>(maxTurn + 1)
        for (turnIdx in 0..maxTurn) {
            val turnEntries = byTurn[turnIdx].orEmpty()
            if (turnEntries.any { it.role != ParsedBlockRole.DIVIDER }) {
                allCandidates.add(turnIdx to buildSingleBookTurn(allCandidates.size + 1, turnEntries))
            }
        }
        val dialogueCandidates = allCandidates.filterNot { (_, turn) -> isNonDialogueSlashTurn(turn) }
        val deduplicated = collapseDuplicateRedrawTurns(dialogueCandidates)
        val effective = deduplicated.ifEmpty { allCandidates }
        return effective.takeLast(BookReaderConstants.MAX_COMPACT_AGENT_TURNS)
    }

    private fun collapseDuplicateRedrawTurns(candidates: List<Pair<Int, BookTurn>>): List<Pair<Int, BookTurn>> {
        if (candidates.size <= 1) return candidates
        return candidates.filterIndexed { i, candidate ->
            i == candidates.lastIndex || !isRedrawDuplicateOfNext(candidate.second, candidates[i + 1].second)
        }
    }

    private fun isRedrawDuplicateOfNext(cur: BookTurn, next: BookTurn): Boolean {
        val curKey = normalizedPromptKey(cur)
        val nextKey = if (curKey.isEmpty()) "" else normalizedPromptKey(next)
        val hasNoReadableReply = cur.bodyBlocks.isEmpty() && cur.progressSegments.isEmpty()
        val hasOnlyPrompt = hasNoReadableReply && cur.rawBlocks.none { it.isProcessBlock() }
        return curKey.isNotEmpty() && (
            (hasNoReadableReply && curKey == nextKey) ||
                (hasOnlyPrompt && nextKey.startsWith(curKey))
            )
    }

    private fun normalizedPromptKey(turn: BookTurn): String {
        if (turn.promptBlocks.isEmpty()) return ""
        val combined = turn.promptBlocks.joinToString(" ") { it.toPlainCopyText() }
        val stripped = BookReaderPatterns.USER_PROMPT_PREFIX_STRIP_REGEX.replaceFirst(combined, "")
        return stripped.trim().replace(Regex("""\s+"""), " ")
    }

    private fun isNonDialogueSlashTurn(turn: BookTurn): Boolean {
        val firstPrompt = turn.promptBlocks.firstOrNull()?.toPlainCopyText().orEmpty()
        val cleanPrompt = BookReaderPatterns.USER_PROMPT_PREFIX_STRIP_REGEX
            .replaceFirst(firstPrompt, "")
            .trim()
        val match = BookReaderPatterns.SLASH_COMMAND_TOKEN_REGEX.find(cleanPrompt)
        return match != null && (
            match.groupValues[1].lowercase() in BookReaderPatterns.NON_DIALOGUE_SLASH_COMMANDS ||
                (turn.bodyBlocks.isEmpty() && turn.progressSegments.isEmpty())
            )
    }

    private fun buildSingleBookTurn(turnNumber: Int, turnEntries: List<ParsedBlockEntry>): BookTurn {
        val rawBlocks = trimDividerBlocks(turnEntries.map { it.block })
        val promptBlocks = turnEntries
            .filter { it.role == ParsedBlockRole.USER_PROMPT }
            .map { it.block }
        val segments = mutableListOf<List<BookBlock>>()
        val current = mutableListOf<BookBlock>()
        for (entry in turnEntries) {
            if (entry.role != ParsedBlockRole.USER_PROMPT) {
                if (entry.role == ParsedBlockRole.PROCESS || entry.block.isProcessBlock()) {
                    flushSegmentIfNonEmpty(current, segments)
                } else {
                    current.add(entry.block)
                }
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
            val dupDivider = block is BookBlock.Divider && (out.isEmpty() || out.last() is BookBlock.Divider)
            if (!dupDivider) {
                out.add(block)
            }
        }
        while (out.isNotEmpty() && out.last() is BookBlock.Divider) {
            out.removeAt(out.lastIndex)
        }
        return out
    }
}
