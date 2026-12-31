/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import dev.duoshell.app.ui.i18n.OverlayStrings

private const val PROMPT_ITEM_KEY = -100
private const val PROGRESS_TOGGLE_ITEM_KEY = -200
private const val EMPTY_TURN_ITEM_KEY = -300

sealed interface BookViewportItem {
    val itemKey: Int

    data class PromptHeader(
        override val itemKey: Int,
        val turnNumber: Int,
        val totalTurns: Int,
        val promptText: String,
        val spans: List<BookTextSpan>
    ) : BookViewportItem

    data class ProgressToggle(
        override val itemKey: Int,
        val segmentCount: Int,
        val expanded: Boolean
    ) : BookViewportItem

    data class BlockItem(
        override val itemKey: Int,
        val blockKey: Int,
        val block: BookBlock,
        val isProgressSegment: Boolean = false
    ) : BookViewportItem

    data class TurnNoBodyNotice(
        override val itemKey: Int,
        val hasRawProcess: Boolean
    ) : BookViewportItem
}

data class BookTurnViewportBuildSpec(
    val turn: BookTurn,
    val turnPosition: Int,
    val totalTurns: Int,
    val hideProcess: Boolean,
    val progressExpanded: Boolean
)

data class BookTurnRenderPlan(
    val isPerTurnMode: Boolean,
    val safeTurnIndex: Int,
    val turnCount: Int,
    val activeTurn: BookTurn?,
    val progressExpanded: Boolean,
    val promptExpanded: Boolean,
    val viewportItems: List<BookViewportItem>,
    val anchorVisibleIndex: Int,
    val copySourceText: String
)

fun resolveBookTurnRenderPlan(
    document: BookDocument,
    hideProcess: Boolean,
    selectedTurnIndex: Int,
    expandedProgressTurns: Set<Int>,
    expandedPromptTurns: Set<Int>
): BookTurnRenderPlan {
    val isPerTurnMode = document.contentKind == BookContentKind.AGENT && document.turns.isNotEmpty()
    val safeTurnIndex = if (isPerTurnMode) {
        selectedTurnIndex.coerceIn(0, document.turns.lastIndex)
    } else {
        0
    }
    val activeTurn = if (isPerTurnMode) document.turns[safeTurnIndex] else null
    val progressExpanded = isPerTurnMode && safeTurnIndex in expandedProgressTurns
    val promptExpanded = isPerTurnMode && safeTurnIndex in expandedPromptTurns
    val flatEntries = if (isPerTurnMode) emptyList() else document.visibleBlockEntries(hideProcess)
    val viewportItems = if (activeTurn != null) {
        buildTurnViewportItems(
            BookTurnViewportBuildSpec(
                turn = activeTurn,
                turnPosition = safeTurnIndex,
                totalTurns = document.turns.size,
                hideProcess = hideProcess,
                progressExpanded = progressExpanded
            )
        )
    } else {
        buildFlatViewportItems(flatEntries)
    }
    val anchorVisibleIndex = if (isPerTurnMode) 0 else document.resolveVisibleAnchorIndex(flatEntries)
    val copySourceText = activeTurn?.toCopyPlainText(
        hideProcess = hideProcess,
        includeProgress = progressExpanded
    ) ?: document.toPlainText(hideProcess = hideProcess)
    return BookTurnRenderPlan(
        isPerTurnMode = isPerTurnMode,
        safeTurnIndex = safeTurnIndex,
        turnCount = document.turns.size,
        activeTurn = activeTurn,
        progressExpanded = progressExpanded,
        promptExpanded = promptExpanded,
        viewportItems = viewportItems,
        anchorVisibleIndex = anchorVisibleIndex,
        copySourceText = copySourceText
    )
}

/**
 * Builds the item list rendered inside the reader viewport for a single [BookTurn], guaranteeing
 * that scrolling, paging, and copying remain strictly isolated within that turn.
 */
fun buildTurnViewportItems(spec: BookTurnViewportBuildSpec): List<BookViewportItem> {
    val turn = spec.turn
    if (!spec.hideProcess) {
        return turn.rawBlocks.mapIndexed { idx, block ->
            BookViewportItem.BlockItem(
                itemKey = idx,
                blockKey = idx,
                block = block,
                isProgressSegment = false
            )
        }
    }

    val out = mutableListOf<BookViewportItem>()
    var nextKey = 0

    buildCombinedPromptSpans(turn.promptBlocks)?.let { (promptText, promptSpans) ->
        out.add(
            BookViewportItem.PromptHeader(
                itemKey = PROMPT_ITEM_KEY,
                turnNumber = spec.turnPosition + 1,
                totalTurns = spec.totalTurns,
                promptText = promptText,
                spans = promptSpans
            )
        )
    }

    if (turn.hasProgressSegments) {
        out.add(
            BookViewportItem.ProgressToggle(
                itemKey = PROGRESS_TOGGLE_ITEM_KEY,
                segmentCount = turn.progressSegmentCount,
                expanded = spec.progressExpanded
            )
        )
        if (spec.progressExpanded) {
            nextKey = appendExpandedProgressSegments(out, turn, nextKey)
        }
    }

    for (block in turn.bodyBlocks) {
        out.add(
            BookViewportItem.BlockItem(
                itemKey = nextKey,
                blockKey = nextKey,
                block = block,
                isProgressSegment = false
            )
        )
        nextKey++
    }

    if (turn.bodyBlocks.isEmpty() && !turn.hasProgressSegments) {
        out.add(
            BookViewportItem.TurnNoBodyNotice(
                itemKey = EMPTY_TURN_ITEM_KEY,
                hasRawProcess = turn.rawBlocks.any { it.isProcessBlock() }
            )
        )
    }
    return out
}

internal fun buildFlatViewportItems(entries: List<Pair<Int, BookBlock>>): List<BookViewportItem> =
    entries.map { (blockKey, block) ->
        BookViewportItem.BlockItem(
            itemKey = blockKey,
            blockKey = blockKey,
            block = block,
            isProgressSegment = false
        )
    }

private fun appendExpandedProgressSegments(out: MutableList<BookViewportItem>, turn: BookTurn, startKey: Int): Int {
    var nextKey = startKey
    turn.progressSegments.forEachIndexed { segIdx, segment ->
        if (segIdx > 0) {
            out.add(
                BookViewportItem.BlockItem(
                    itemKey = nextKey,
                    blockKey = nextKey,
                    block = BookBlock.Divider(nextKey),
                    isProgressSegment = true
                )
            )
            nextKey++
        }
        for (block in segment) {
            out.add(
                BookViewportItem.BlockItem(
                    itemKey = nextKey,
                    blockKey = nextKey,
                    block = block,
                    isProgressSegment = true
                )
            )
            nextKey++
        }
    }
    if (turn.bodyBlocks.isNotEmpty()) {
        out.add(
            BookViewportItem.BlockItem(
                itemKey = nextKey,
                blockKey = nextKey,
                block = BookBlock.Divider(nextKey),
                isProgressSegment = false
            )
        )
        nextKey++
    }
    return nextKey
}

private fun buildCombinedPromptSpans(promptBlocks: List<BookBlock>): Pair<String, List<BookTextSpan>>? =
    if (promptBlocks.isEmpty()) {
        null
    } else {
        val merged = mutableListOf<BookTextSpan>()
        promptBlocks.forEachIndexed { index, block ->
            val rawSpans = when (block) {
                is BookBlock.Paragraph -> block.spans
                else -> listOf(BookTextSpan(block.toPlainCopyText(), BookTextStyle.PLAIN))
            }
            val cleanSpans = stripUserPromptDisplayPrefix(rawSpans).ifEmpty { rawSpans }
            if (index > 0 && merged.isNotEmpty()) {
                merged.add(BookTextSpan("\n", BookTextStyle.PLAIN))
            }
            merged.addAll(cleanSpans)
        }
        val plain = merged.joinToString("") { it.text }.trim()
        if (plain.isEmpty()) null else plain to merged
    }

fun resolveBookTurnChipLabel(
    turnIndex: Int,
    turnCount: Int,
    overlays: OverlayStrings,
    compact: Boolean = false
): String {
    val distanceFromLatest = (turnCount - 1 - turnIndex).coerceAtLeast(0)
    return when (distanceFromLatest) {
        0 -> overlays.readerTurnLatest
        1 -> if (compact) "-1" else overlays.readerTurnPrevious
        2 -> if (compact) "-2" else overlays.readerTurnEarlier
        else -> "-$distanceFromLatest"
    }
}

fun resolveBookTurnStepIndex(currentIndex: Int, delta: Int, turnCount: Int): Int {
    if (turnCount <= 0) return 0
    return (currentIndex + delta).coerceIn(0, turnCount - 1)
}
