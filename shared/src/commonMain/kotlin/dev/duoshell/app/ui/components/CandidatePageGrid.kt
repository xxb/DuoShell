/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import dev.duoime.engine.lite.CandidateRowLayout
import dev.duoime.engine.lite.LiteCandidate
import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoime.engine.lite.LiteSchemaMode

/**
 * Pure layout model mapping an [LiteEngineSnapshot] page into a `2 rows × 5 columns` grid
 * directly aligned with the split number row (`Row 1: 1 2 3 4 5`, `Row 2: 6 7 8 9 0`),
 * plus compact 1-row selection and symmetric lightweight floating bubble projection.
 */
object CandidatePageGrid {
    const val COLS_PER_ROW = 5
    const val EXPANDED_WINDOW_ROWS = 4
    const val SLOTS_PER_PAGE = 5
    const val DEFAULT_BUBBLE_MAX_SLOTS = 3
    const val CLOUD_BUBBLE_MAX_SLOTS = 2
    const val T9_SYLLABLE_CHIP_HEIGHT_DP = 38f
    const val T9_SYLLABLE_CHIP_MIN_WIDTH_DP = 48f
    const val T9_SYLLABLE_CHIP_FONT_SP = 15f
    const val T9_SYLLABLE_CHIP_HORIZ_PADDING_DP = 14f
    const val T9_SYLLABLE_CHIP_SPACING_DP = 8f

    fun badgeForSlot(slot: Int): String = "${(slot % COLS_PER_ROW) + 1}"

    @Suppress("LongParameterList")
    fun buildSingleRowSlots(
        snapshot: LiteEngineSnapshot,
        availableWidthDp: Float = Float.POSITIVE_INFINITY,
        typographyScale: Float = 1f,
        fontScale: Float = 1f,
        showBadges: Boolean = snapshot.mode != LiteSchemaMode.T9_PINYIN
    ): List<CandidateCellSlot> {
        val candidates = snapshot.candidates
        return when {
            snapshot.rowRanges.isEmpty() && !availableWidthDp.isFinite() -> {
                val rowIndex = if (candidates.isEmpty()) {
                    0
                } else {
                    snapshot.highlightedIndex.coerceIn(0, candidates.lastIndex) / COLS_PER_ROW
                }
                buildFixedRowSlots(
                    candidates = candidates,
                    rowStart = rowIndex * COLS_PER_ROW,
                    highlightedIndex = snapshot.highlightedIndex,
                    includeBadges = true
                )
            }
            candidates.isEmpty() -> buildFixedRowSlots(
                candidates = emptyList(),
                rowStart = 0,
                highlightedIndex = snapshot.highlightedIndex,
                includeBadges = showBadges
            )
            else -> {
                val maxRowUnits = CandidateRowLayout.resolveMaxRowUnits(
                    availableWidthDp = availableWidthDp,
                    typographyScale = typographyScale,
                    fontScale = fontScale
                )
                val rows = snapshot.rowRanges.ifEmpty {
                    CandidateRowLayout.packRows(
                        candidates = candidates,
                        maxRowUnits = maxRowUnits,
                        showBadges = showBadges
                    )
                }
                val clampedHighlight = snapshot.highlightedIndex.coerceIn(0, candidates.lastIndex)
                val rowIndex = rows.indexOfFirst { clampedHighlight in it }.coerceAtLeast(0)
                buildDynamicRowSlots(
                    candidates = candidates,
                    range = rows[rowIndex],
                    highlightedIndex = snapshot.highlightedIndex,
                    includeBadges = true,
                    measureBadges = showBadges,
                    maxRowUnits = maxRowUnits
                )
            }
        }
    }

    @Suppress("LongParameterList")
    fun buildExpandedFourRowSlots(
        snapshot: LiteEngineSnapshot,
        availableWidthDp: Float = Float.POSITIVE_INFINITY,
        typographyScale: Float = 1f,
        fontScale: Float = 1f,
        showBadges: Boolean = snapshot.mode != LiteSchemaMode.T9_PINYIN
    ): List<List<CandidateCellSlot>> {
        val candidates = snapshot.candidates
        return when {
            snapshot.rowRanges.isEmpty() && !availableWidthDp.isFinite() -> {
                val highlighted = snapshot.highlightedIndex
                val pageStart = snapshot.pageStartIndex
                val activeRowInPage = if (candidates.isEmpty()) {
                    0
                } else {
                    ((highlighted.coerceIn(0, candidates.lastIndex) - pageStart) / COLS_PER_ROW)
                        .coerceIn(0, EXPANDED_WINDOW_ROWS - 1)
                }
                List(EXPANDED_WINDOW_ROWS) { rowOffset ->
                    buildFixedRowSlots(
                        candidates = candidates,
                        rowStart = pageStart + rowOffset * COLS_PER_ROW,
                        highlightedIndex = highlighted,
                        includeBadges = rowOffset == activeRowInPage
                    )
                }
            }
            candidates.isEmpty() -> List(EXPANDED_WINDOW_ROWS) { emptyFixedRow() }
            else -> {
                val maxRowUnits = CandidateRowLayout.resolveMaxRowUnits(
                    availableWidthDp = availableWidthDp,
                    typographyScale = typographyScale,
                    fontScale = fontScale
                )
                val rows = snapshot.rowRanges.ifEmpty {
                    CandidateRowLayout.packRows(
                        candidates = candidates,
                        maxRowUnits = maxRowUnits,
                        showBadges = showBadges
                    )
                }
                val clampedHighlight = snapshot.highlightedIndex.coerceIn(0, candidates.lastIndex)
                val globalActiveRow = rows.indexOfFirst { clampedHighlight in it }.coerceAtLeast(0)
                val pageStartRow = (globalActiveRow / EXPANDED_WINDOW_ROWS) * EXPANDED_WINDOW_ROWS
                List(EXPANDED_WINDOW_ROWS) { rowOffset ->
                    val targetRowIdx = pageStartRow + rowOffset
                    val range = rows.getOrNull(targetRowIdx)
                    if (range != null) {
                        buildDynamicRowSlots(
                            candidates = candidates,
                            range = range,
                            highlightedIndex = snapshot.highlightedIndex,
                            includeBadges = targetRowIdx == globalActiveRow,
                            measureBadges = showBadges,
                            maxRowUnits = maxRowUnits
                        )
                    } else {
                        emptyFixedRow()
                    }
                }
            }
        }
    }

    private fun emptyFixedRow(): List<CandidateCellSlot> = buildFixedRowSlots(
        candidates = emptyList(),
        rowStart = 0,
        highlightedIndex = -1,
        includeBadges = false
    )

    @Suppress("LongParameterList")
    private fun buildDynamicRowSlots(
        candidates: List<LiteCandidate>,
        range: IntRange,
        highlightedIndex: Int,
        includeBadges: Boolean,
        measureBadges: Boolean,
        maxRowUnits: Float
    ): List<CandidateCellSlot> {
        val isFinalRow = range.last >= candidates.lastIndex
        val slots = ArrayList<CandidateCellSlot>(COLS_PER_ROW)
        var usedUnits = 0f
        var slotIdx = 0
        for (globalIdx in range) {
            val cand = candidates[globalIdx]
            val cellUnits = CandidateRowLayout.measureCandidateCellUnits(
                text = cand.text,
                showBadge = measureBadges
            )
            usedUnits += cellUnits
            slots.add(
                CandidateCellSlot(
                    slot = slotIdx,
                    badge = if (includeBadges) "${slotIdx + 1}" else "",
                    globalIndex = globalIdx,
                    candidate = cand,
                    isPagePrimary = globalIdx == highlightedIndex,
                    widthWeight = cellUnits
                )
            )
            slotIdx++
        }
        if (isFinalRow && slots.size < COLS_PER_ROW && maxRowUnits > 0f) {
            val emptyUnit = CandidateRowLayout.measureCandidateCellUnits("一", measureBadges)
            while (slots.size < COLS_PER_ROW && usedUnits + emptyUnit * 0.8f <= maxRowUnits) {
                usedUnits += emptyUnit
                slots.add(
                    CandidateCellSlot(
                        slot = slots.size,
                        badge = "",
                        globalIndex = null,
                        candidate = null,
                        isPagePrimary = false,
                        widthWeight = emptyUnit
                    )
                )
            }
        }
        return slots
    }

    private fun buildFixedRowSlots(
        candidates: List<LiteCandidate>,
        rowStart: Int,
        highlightedIndex: Int,
        includeBadges: Boolean
    ): List<CandidateCellSlot> = List(COLS_PER_ROW) { col ->
        val globalIdx = rowStart + col
        val cand = candidates.getOrNull(globalIdx)
        val validIdx = if (cand != null) globalIdx else null
        val isPrimary = validIdx != null && validIdx == highlightedIndex
        CandidateCellSlot(
            slot = col,
            badge = if (includeBadges) "${col + 1}" else "",
            globalIndex = validIdx,
            candidate = cand,
            isPagePrimary = isPrimary,
            widthWeight = 1f
        )
    }

    fun selectCompactVisibleRow(snapshot: LiteEngineSnapshot): List<CandidateCellSlot> = buildSingleRowSlots(snapshot)

    /**
     * Selects up to [maxCount] (default 3: highlighted primary + 2 runner-ups) from the active
     * 5-slot sub-page row so Left Deck, Center Terminal, and Right Deck display synchronized
     * top candidates, sliding smoothly if horizontal arrow highlight moves to slot 4 or 5.
     */
    fun selectBubbleSlots(
        snapshot: LiteEngineSnapshot,
        maxCount: Int = DEFAULT_BUBBLE_MAX_SLOTS
    ): List<CandidateCellSlot> {
        val safeMax = maxCount.coerceAtLeast(1)
        val nonNull = selectCompactVisibleRow(snapshot).filter {
            it.candidate != null && it.globalIndex != null
        }
        if (nonNull.size <= safeMax) return nonNull
        val primaryPos = nonNull.indexOfFirst { it.isPagePrimary }.coerceAtLeast(0)
        val start = if (primaryPos < safeMax) {
            0
        } else {
            (primaryPos - safeMax + 1).coerceAtMost(nonNull.size - safeMax)
        }
        return nonNull.subList(start, start + safeMax)
    }

    /**
     * Keeps the active tail syllables visible inside compact side bubbles when typing long sentences
     * (e.g. `"qing'bang'wo'xiu'fu"` -> `"…wo'xiu'fu"`), preventing Pinyin from crowding out candidates.
     */
    fun compactTailPreEdit(formattedPreEdit: String, maxChars: Int): String {
        val safeMax = maxChars.coerceAtLeast(4)
        if (formattedPreEdit.length <= safeMax) return formattedPreEdit
        val tail = formattedPreEdit.takeLast(safeMax - 1).trimStart('\'')
        return "…$tail"
    }
}
