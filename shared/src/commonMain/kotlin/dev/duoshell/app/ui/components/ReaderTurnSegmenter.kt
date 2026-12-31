/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

internal object ReaderTurnSegmenter {
    fun structureAgentEntries(entries: List<ParsedBlockEntry>): AgentStructuredResult {
        if (entries.isEmpty()) return AgentStructuredResult(emptyList(), 0, emptyList())
        val hasUserPrompts = entries.any { it.role == ParsedBlockRole.USER_PROMPT }
        val segmented = buildSegmentedAgentEntries(entries, hasUserPrompts)
        val maxTurn = segmented.maxOf { it.turnIndex }
        val retainedCandidates = BookReaderTurnBuilder.selectRetainedAgentTurns(segmented, maxTurn)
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
            when (entry.role) {
                ParsedBlockRole.DIVIDER -> appendDividerIfNeeded(outBlocks, entry.block.anchorLineIndex)
                ParsedBlockRole.SHELL_COMMAND -> {
                    if (sawContent) appendDividerIfNeeded(outBlocks, entry.block.anchorLineIndex)
                    lastCommandBlockIdx = outBlocks.size
                    outBlocks.add(entry.block)
                    sawContent = true
                }
                else -> {
                    outBlocks.add(entry.block)
                    sawContent = true
                }
            }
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
    ): Int = if (!hasLiveMarker) {
        lastCommandBlockIdx ?: 0
    } else {
        val idx = outBlocks.indexOfFirst { it.anchorLineIndex >= anchorLineIndex }
        when {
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
            } else {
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
            if (entry.turnIndex == latestTurn && entry.role != ParsedBlockRole.DIVIDER) {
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
