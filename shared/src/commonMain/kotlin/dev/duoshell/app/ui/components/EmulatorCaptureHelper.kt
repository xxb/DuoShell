/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import dev.duoshell.terminal.TerminalEmulator
import dev.duoshell.terminal.TerminalPaletteSpec

internal object EmulatorCaptureHelper {
    fun captureEmulatorRows(
        emulator: TerminalEmulator,
        palette: TerminalPaletteSpec,
        maxScanRows: Int
    ): EmulatorSnapshot {
        val buf = emulator.activeBuffer
        val sbSize = buf.scrollbackSize
        val screenRows = emulator.rows
        val cols = emulator.cols
        val totalAvailable = sbSize + screenRows
        val startOffset = (totalAvailable - maxScanRows).coerceAtLeast(0)

        val rowsOut = ArrayList<CapturedRow>(totalAvailable - startOffset)
        for (absIdx in startOffset until totalAvailable) {
            val isLive = absIdx >= sbSize
            val visibleIdx = if (isLive) absIdx - sbSize else 0
            val scrollOffset = if (isLive) 0 else sbSize - absIdx
            val rowObj = buf.getVisibleRow(visibleIdx, scrollOffset)
            val extracted = EmulatorRowExtractor.extractRowSpans(rowObj, cols, palette)
            rowsOut.add(
                CapturedRow(
                    inLive = isLive,
                    wrapped = rowObj.wrapped,
                    spans = extracted.spans,
                    touchesRightEdge = extracted.touchesRightEdge,
                    uniformAccentFgToken = extracted.uniformAccentFgToken
                )
            )
        }

        val firstLiveRowText = rowsOut.firstOrNull { it.inLive }?.plainText.orEmpty()
        val looksLikeHct = emulator.isAlternateScreenActive &&
            firstLiveRowText.contains('⏏') &&
            listOf("[ ? ]", "▾", "▴", "╱", "?").any { firstLiveRowText.contains(it) }

        return EmulatorSnapshot(
            rows = rowsOut,
            cols = cols,
            screenRows = screenRows,
            looksLikeHct = looksLikeHct
        )
    }

    fun cleanPhysicalRows(snapshot: EmulatorSnapshot): List<RawReaderLine> {
        val filteredRows = stripHctChromeRows(snapshot)
        val joined = ArrayList<RawReaderLine>(filteredRows.size)
        val pending = PendingLogicalRow()
        var pendingHorizontalRule = false

        for (row in filteredRows) {
            pending.appendRow(row)
            if (!row.wrapped) {
                pendingHorizontalRule = flushPhysicalLogicalLine(pending, pendingHorizontalRule, joined)
                pending.reset()
            }
        }
        if (pending.spans.isNotEmpty()) {
            flushPhysicalLogicalLine(pending, pendingHorizontalRule, joined)
        }
        return joined
    }

    private class PendingLogicalRow {
        val spans = mutableListOf<BookTextSpan>()
        var inLive = false
        var hasNonBlankRow = false
        var uniformAccentFgToken: Int? = null

        fun appendRow(row: CapturedRow) {
            if (row.inLive) inLive = true
            if (row.plainText.isNotBlank()) {
                if (!hasNonBlankRow) {
                    hasNonBlankRow = true
                    uniformAccentFgToken = row.uniformAccentFgToken
                } else if (uniformAccentFgToken != row.uniformAccentFgToken) {
                    uniformAccentFgToken = null
                }
            }
            for (span in row.spans) {
                appendMergedSpan(spans, span.text, span.style, span.isItalic)
            }
        }

        fun reset() {
            spans.clear()
            inLive = false
            hasNonBlankRow = false
            uniformAccentFgToken = null
        }
    }

    private fun flushPhysicalLogicalLine(
        pending: PendingLogicalRow,
        pendingHorizontalRule: Boolean,
        joined: MutableList<RawReaderLine>
    ): Boolean {
        val rawPlain = pending.spans.joinToString("") { it.text }
        return if (isHorizontalBoxRule(rawPlain)) {
            true
        } else {
            val cleanedMeta = cleanLogicalSpansWithMeta(pending.spans) ?: return pendingHorizontalRule
            val cleaned = cleanedMeta.runs
            val plain = cleaned.joinToString("") { it.text }
            joined.add(
                RawReaderLine(
                    inLive = pending.inLive,
                    runs = cleaned,
                    precededByHorizontalRule = pendingHorizontalRule && plain.isNotBlank(),
                    uniformAccentFgToken = if (plain.isNotBlank()) pending.uniformAccentFgToken else null,
                    strippedBoxEdge = cleanedMeta.strippedBoxEdge
                )
            )
            if (plain.isNotBlank()) false else pendingHorizontalRule
        }
    }

    fun isHorizontalBoxRule(text: String): Boolean {
        val trimmed = text.trim()
        return trimmed.length >= 6 &&
            trimmed.all { it == '─' || it == '━' || it == '═' || it.isWhitespace() } &&
            trimmed.count { it == '─' || it == '━' || it == '═' } >= 6
    }

    fun isLikelyHctBottomRow(text: String): Boolean {
        val trimmed = text.trim()
        val padded = " $trimmed "
        return trimmed.isEmpty() ||
            trimmed.all { it == '─' || it == '━' || it.isWhitespace() } ||
            BookReaderPatterns.HCT_KNOWN_FOOTER_MARKERS.any { padded.contains(it) || trimmed.contains(it) } ||
            trimmed.any { it in '\u2581'..'\u2591' }
    }

    data class CleanedLogicalLine(
        val runs: List<BookTextSpan>,
        val strippedBoxEdge: Boolean
    )

    fun cleanLogicalSpans(raw: List<BookTextSpan>): List<BookTextSpan>? = cleanLogicalSpansWithMeta(raw)?.runs

    fun cleanLogicalSpansWithMeta(raw: List<BookTextSpan>): CleanedLogicalLine? {
        val mutable = raw.map { it.copy() }.toMutableList()
        trimTrailingSpanWhitespace(mutable)
        val trimmed = if (mutable.isEmpty()) "" else mutable.joinToString("") { it.text }.trim()
        return when {
            trimmed.isEmpty() -> CleanedLogicalLine(emptyList(), strippedBoxEdge = false)
            trimmed.all { it.isWhitespace() || it.code in 0x2500..0x257F } -> null
            else -> {
                val strippedEdge = stripBoxCardEdges(mutable, trimmed)
                val runs = if (mutable.all { it.text.isBlank() }) emptyList() else mutable
                CleanedLogicalLine(runs = runs, strippedBoxEdge = strippedEdge)
            }
        }
    }

    private fun stripHctChromeRows(snapshot: EmulatorSnapshot): List<CapturedRow> {
        val liveIndices = if (snapshot.looksLikeHct) {
            snapshot.rows.indices.filter { snapshot.rows[it].inLive }
        } else {
            emptyList()
        }
        return if (liveIndices.isEmpty()) {
            snapshot.rows
        } else {
            val topIdx = liveIndices.first()
            val bottomIdx = liveIndices.last()
            val midIdx = liveIndices[liveIndices.size / 2]
            val midRange = (midIdx - 1)..(midIdx + 1)
            snapshot.rows.mapIndexedNotNull { idx, row ->
                val skip = idx == topIdx || (idx == bottomIdx && isLikelyHctBottomRow(row.plainText))
                if (skip) null else stripHctEdgePageTabSpans(row, isMidRow = idx in midRange)
            }
        }
    }

    private fun stripHctEdgePageTabSpans(row: CapturedRow, isMidRow: Boolean): CapturedRow {
        val text = row.plainText
        val hasLeftSpaced = text.startsWith("‹ ") || text.startsWith(" ‹")
        val hasLeftFlush = isMidRow && text.startsWith("‹")
        val hasRightSpaced = text.endsWith(" ›") || text.endsWith("› ")
        val hasRightFlush = isMidRow && row.touchesRightEdge && text.endsWith("›")
        val hasAnyLeft = hasLeftSpaced || hasLeftFlush
        val hasAnyRight = hasRightSpaced || hasRightFlush
        if (!hasAnyLeft && !hasAnyRight) return row
        val mutable = row.spans.map { it.copy() }.toMutableList()
        if (hasLeftSpaced) {
            trimFrontChars(mutable, 2)
        } else if (hasLeftFlush) {
            trimFrontChars(mutable, 1)
        }
        if (hasRightSpaced) {
            trimBackChars(mutable, 2)
            trimTrailingSpanWhitespace(mutable)
        } else if (hasRightFlush) {
            trimBackChars(mutable, 1)
            trimTrailingSpanWhitespace(mutable)
        }
        return row.copy(spans = mutable)
    }

    private fun stripBoxCardEdges(mutable: MutableList<BookTextSpan>, trimmed: String): Boolean {
        val firstChar = trimmed.first()
        return when {
            firstChar in listOf('│', '┃', '║') -> {
                trimLeadingWhitespace(mutable)
                trimFrontChars(mutable, 1)
                if (mutable.firstOrNull()?.text?.startsWith(" ") == true) {
                    trimFrontChars(mutable, 1)
                }
                trimTrailingSpanWhitespace(mutable)
                val tail = mutable.lastOrNull()?.text.orEmpty()
                if (tail.endsWith("│") || tail.endsWith("┃") || tail.endsWith("║")) {
                    trimBackChars(mutable, 1)
                    trimTrailingSpanWhitespace(mutable)
                }
                true
            }
            firstChar in listOf('╭', '┌', '┏', '╔') && trimmed.last() in listOf('╮', '┐', '┓', '╗') -> {
                trimLeadingBoxRuleSpans(mutable)
                trimTrailingBoxRuleSpans(mutable)
                false
            }
            else -> false
        }
    }
}
