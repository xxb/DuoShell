/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.components

import kotlin.math.abs

internal object BookReaderTableHelpers {
    fun areConsecutiveAlignedTableRows(lineA: String, lineB: String): Boolean {
        val candidatesOk = isAlignedTableCandidateLine(lineA) && isAlignedTableCandidateLine(lineB)
        val colsA = if (candidatesOk) extractAlignedColumns(lineA) else emptyList()
        val colsB = if (candidatesOk) extractAlignedColumns(lineB) else emptyList()
        return when {
            colsA.size >= 3 && colsB.size >= 3 -> true
            colsA.size == 2 && colsB.size == 2 -> hasTwoColumnAlignment(lineA, lineB, colsA, colsB)
            else -> false
        }
    }

    private fun hasTwoColumnAlignment(
        lineA: String,
        lineB: String,
        colsA: List<Pair<Int, String>>,
        colsB: List<Pair<Int, String>>
    ): Boolean {
        val gapA = colsA[1].first - (colsA[0].first + colsA[0].second.length)
        val gapB = colsB[1].first - (colsB[0].first + colsB[0].second.length)
        val colAligned = abs(colsA[1].first - colsB[1].first) <= 2
        val wideEnough = displayColumnWidth(lineA.trim()) >= 20 || displayColumnWidth(lineB.trim()) >= 20
        return gapA >= 3 && gapB >= 3 && colAligned && wideEnough
    }

    fun matchesAlignedTableContinuation(rawLine: String, anchorCols: List<Pair<Int, String>>): Boolean {
        val trimmed = rawLine.trim()
        val isSeparator = isAlignedTableSeparator(trimmed)
        val cols = if (!isSeparator && trimmed.isNotEmpty() && isAlignedTableCandidateLine(rawLine)) {
            extractAlignedColumns(rawLine)
        } else {
            emptyList()
        }
        return isSeparator || when {
            anchorCols.size >= 3 -> cols.size >= 3 || (cols.size == 2 && cols[1].first >= anchorCols[1].first - 2)
            else -> cols.size == 2 && abs(cols[1].first - anchorCols[1].first) <= 2
        }
    }

    private fun isAlignedTableSeparator(trimmed: String): Boolean = trimmed.isNotEmpty() &&
        trimmed.all { it == '-' || it == '─' || it == '=' || it.isWhitespace() } &&
        trimmed.contains("--")

    fun extractAlignedColumns(line: String): List<Pair<Int, String>> {
        val trimmedEnd = line.trimEnd()
        return if (trimmedEnd.isBlank()) {
            emptyList()
        } else {
            BookReaderPatterns.ALIGNED_TABLE_COL_REGEX.findAll(trimmedEnd)
                .map { it.range.first to it.value }
                .toList()
        }
    }

    private fun isAlignedTableCandidateLine(rawLine: String): Boolean {
        val trimmed = rawLine.trim()
        val excluded = trimmed.isEmpty() || matchesExcludedTableSyntax(rawLine, trimmed)
        return !excluded &&
            !ReaderClassifierHelper.isShellCommandPrompt(trimmed) &&
            !ReaderClassifierHelper.isAgentUserPromptLine(trimmed) &&
            !ReaderClassifierHelper.isAgentAssistantMarkerLine(trimmed)
    }

    private fun matchesExcludedTableSyntax(rawLine: String, trimmed: String): Boolean =
        BookReaderPatterns.HEADING_REGEX.matches(trimmed) ||
            trimmed.startsWith("> ") ||
            trimmed.startsWith("|") ||
            BookReaderPatterns.UNORDERED_LIST_REGEX.matches(rawLine) ||
            BookReaderPatterns.ORDERED_LIST_REGEX.matches(rawLine) ||
            BookReaderPatterns.FENCE_REGEX.matches(rawLine) ||
            BookReaderPatterns.DIVIDER_REGEX.matches(rawLine) ||
            ReaderStylePredicates.isLineNumberedCodeLine(rawLine) ||
            BookReaderDiffHelpers.isDiffHeaderOrMetaLine(rawLine)
}

internal object BookReaderDiffHelpers {
    fun isDiffHeaderOrMetaLine(text: String): Boolean {
        val trimmed = text.trim()
        return text.startsWith("--- ") ||
            text.startsWith("+++ ") ||
            BookReaderPatterns.HUNK_HEADER_REGEX.matches(trimmed) ||
            BookReaderPatterns.DIFF_META_PREFIXES.any { trimmed.startsWith(it) }
    }

    fun classifyBlankDiffAction(
        lines: List<Pair<Int, RawReaderLine>>,
        cursor: Int,
        sawHunk: Boolean
    ): BlankDiffAction? {
        var nextIdx = cursor + 1
        while (nextIdx < lines.size && lines[nextIdx].second.plainText.isBlank()) {
            nextIdx++
        }
        val nextText = lines.getOrNull(nextIdx)?.second?.plainText
        return when {
            nextText == null -> null
            isDiffHeaderOrMetaLine(nextText) -> BlankDiffAction.RESET_HUNK
            sawHunk && continuesUnfencedHunkAfterBlank(lines, nextIdx) -> BlankDiffAction.KEEP_HUNK
            else -> null
        }
    }

    private fun continuesUnfencedHunkAfterBlank(lines: List<Pair<Int, RawReaderLine>>, startIdx: Int): Boolean {
        val first = lines[startIdx].second.plainText
        return when {
            isStrictDiffChangeLine(first) -> true
            !first.startsWith(" ") -> false
            else -> scanHunkContinuation(lines, startIdx + 1)
        }
    }

    private fun scanHunkContinuation(lines: List<Pair<Int, RawReaderLine>>, fromIdx: Int): Boolean {
        var scan = fromIdx
        var result: Boolean? = null
        while (scan < lines.size && result == null) {
            val t = lines[scan].second.plainText
            result = when {
                isDiffHeaderOrMetaLine(t) || isStrictDiffChangeLine(t) -> true
                t.isNotBlank() && (!hasDiffLinePrefix(t) || isMarkdownBullet(t)) -> false
                else -> null
            }
            scan++
        }
        return result == true
    }

    private fun isMarkdownBullet(text: String): Boolean = BookReaderPatterns.UNORDERED_LIST_REGEX.matches(text)

    private fun isStrictDiffChangeLine(text: String): Boolean =
        (text.startsWith("+") || text.startsWith("-")) && !isMarkdownBullet(text)

    fun nextDiffHunkState(trimmed: String, sawHunk: Boolean): Boolean = when {
        trimmed.startsWith("diff --git ") || trimmed.startsWith("diff -u ") -> false
        BookReaderPatterns.HUNK_HEADER_REGEX.matches(trimmed) -> true
        else -> sawHunk
    }

    fun isValidDiffBodyLine(text: String, trimmed: String, sawHunk: Boolean): Boolean = isDiffHeaderOrMetaLine(text) ||
        BookReaderPatterns.HUNK_HEADER_REGEX.matches(trimmed) ||
        (sawHunk && hasDiffLinePrefix(text))

    private fun hasDiffLinePrefix(text: String): Boolean =
        text.startsWith("+") || text.startsWith("-") || text.startsWith(" ")
}
