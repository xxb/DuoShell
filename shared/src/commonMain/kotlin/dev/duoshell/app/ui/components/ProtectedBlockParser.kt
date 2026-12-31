/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

internal object ProtectedBlockParser {
    fun tryParseProtectedBlock(lines: List<Pair<Int, RawReaderLine>>, idx: Int): Pair<BookBlock.CodeBlock, Int>? {
        val text = lines[idx].second.plainText
        val fenceMatch = BookReaderPatterns.FENCE_REGEX.matchEntire(text)
        return when {
            fenceMatch != null -> consumeCodeFence(lines, idx, fenceMatch.groupValues[1])
            startsUnfencedDiffBlock(lines, idx) -> consumeUnfencedDiffBlock(lines, idx)
            startsTableBlock(lines, idx) -> consumeTableBlock(lines, idx)
            startsLineNumberedCodeBlock(lines, idx) -> consumeLineNumberedCodeBlock(lines, idx)
            else -> null
        }
    }

    private fun consumeCodeFence(
        lines: List<Pair<Int, RawReaderLine>>,
        startIdx: Int,
        language: String
    ): Pair<BookBlock.CodeBlock, Int> {
        val anchorIdx = lines[startIdx].first
        val codeLines = mutableListOf<String>()
        var cursor = startIdx + 1
        while (cursor < lines.size) {
            val text = lines[cursor].second.plainText
            val trimmed = text.trim()
            if (trimmed.length >= 3 && trimmed.all { it == '`' }) {
                cursor++
                break
            }
            codeLines.add(text)
            cursor++
        }
        val block = BookBlock.CodeBlock(
            anchorLineIndex = anchorIdx,
            language = language,
            lines = if (codeLines.isEmpty()) listOf("") else codeLines,
            isProcessOnly = false
        )
        return block to cursor
    }

    private fun startsUnfencedDiffBlock(lines: List<Pair<Int, RawReaderLine>>, idx: Int): Boolean {
        val text = lines[idx].second.plainText
        val trimmed = text.trim()
        return trimmed.startsWith("diff --git ") ||
            trimmed.startsWith("diff -u ") ||
            BookReaderPatterns.HUNK_HEADER_REGEX.matches(trimmed) ||
            (text.startsWith("--- ") && idx + 1 < lines.size && lines[idx + 1].second.plainText.startsWith("+++ "))
    }

    private fun consumeUnfencedDiffBlock(
        lines: List<Pair<Int, RawReaderLine>>,
        startIdx: Int
    ): Pair<BookBlock.CodeBlock, Int> {
        val anchorIdx = lines[startIdx].first
        val codeLines = mutableListOf<String>()
        var sawHunk = false
        var cursor = startIdx
        var active = true

        while (cursor < lines.size && active) {
            val text = lines[cursor].second.plainText
            val trimmed = text.trim()
            val blankAction = if (text.isBlank()) {
                BookReaderDiffHelpers.classifyBlankDiffAction(lines, cursor, sawHunk)
            } else {
                null
            }
            when {
                text.isBlank() && blankAction == null -> active = false
                text.isBlank() -> {
                    if (blankAction == BlankDiffAction.RESET_HUNK) sawHunk = false
                    codeLines.add("")
                    cursor++
                }
                else -> {
                    sawHunk = BookReaderDiffHelpers.nextDiffHunkState(trimmed, sawHunk)
                    if (!BookReaderDiffHelpers.isValidDiffBodyLine(text, trimmed, sawHunk)) {
                        active = false
                    } else {
                        codeLines.add(text)
                        cursor++
                    }
                }
            }
        }

        val block = BookBlock.CodeBlock(
            anchorLineIndex = anchorIdx,
            language = "diff",
            lines = if (codeLines.isEmpty()) listOf("") else codeLines,
            isProcessOnly = false
        )
        return block to cursor
    }

    private fun startsTableBlock(lines: List<Pair<Int, RawReaderLine>>, idx: Int): Boolean {
        val trimmed = lines[idx].second.plainText.trim()
        val nextLine = lines.getOrNull(idx + 1)?.second?.plainText
        return ReaderStylePredicates.isMarkdownPipeTableRow(trimmed) || (
            nextLine != null && (
                (trimmed.contains(" | ") && ReaderStylePredicates.isTableSeparatorRow(nextLine.trim())) ||
                    BookReaderTableHelpers.areConsecutiveAlignedTableRows(lines[idx].second.plainText, nextLine)
                )
            )
    }

    private fun consumeTableBlock(
        lines: List<Pair<Int, RawReaderLine>>,
        startIdx: Int
    ): Pair<BookBlock.CodeBlock, Int> {
        val anchorIdx = lines[startIdx].first
        val firstTrimmed = lines[startIdx].second.plainText.trim()
        val nextTrimmed = lines.getOrNull(startIdx + 1)?.second?.plainText?.trim().orEmpty()
        val isPipeMode = ReaderStylePredicates.isMarkdownPipeTableRow(firstTrimmed) ||
            ReaderStylePredicates.isTableSeparatorRow(nextTrimmed)
        val tableLines = mutableListOf<String>()
        var cursor = startIdx

        if (isPipeMode) {
            while (cursor < lines.size) {
                val raw = lines[cursor].second.plainText
                val trimmed = raw.trim()
                val validPipe = ReaderStylePredicates.isMarkdownPipeTableRow(trimmed) ||
                    ReaderStylePredicates.isTableSeparatorRow(trimmed) ||
                    trimmed.contains(" | ")
                if (!validPipe) break
                tableLines.add(raw)
                cursor++
            }
        } else {
            val anchorCols = BookReaderTableHelpers.extractAlignedColumns(lines[startIdx].second.plainText)
            tableLines.add(lines[startIdx].second.plainText)
            cursor++
            while (cursor < lines.size) {
                val raw = lines[cursor].second.plainText
                if (!BookReaderTableHelpers.matchesAlignedTableContinuation(raw, anchorCols)) break
                tableLines.add(raw)
                cursor++
            }
        }

        return BookBlock.CodeBlock(
            anchorLineIndex = anchorIdx,
            language = "table",
            lines = tableLines,
            isProcessOnly = false
        ) to cursor
    }

    private fun startsLineNumberedCodeBlock(lines: List<Pair<Int, RawReaderLine>>, idx: Int): Boolean =
        idx + 1 < lines.size &&
            ReaderStylePredicates.isLineNumberedCodeLine(lines[idx].second.plainText) &&
            ReaderStylePredicates.isLineNumberedCodeLine(lines[idx + 1].second.plainText)

    private fun consumeLineNumberedCodeBlock(
        lines: List<Pair<Int, RawReaderLine>>,
        startIdx: Int
    ): Pair<BookBlock.CodeBlock, Int> {
        val anchorIdx = lines[startIdx].first
        val codeLines = mutableListOf<String>()
        var cursor = startIdx
        while (cursor < lines.size) {
            val text = lines[cursor].second.plainText
            if (!ReaderStylePredicates.isLineNumberedCodeLine(text)) break
            codeLines.add(text)
            cursor++
        }
        return BookBlock.CodeBlock(
            anchorLineIndex = anchorIdx,
            language = "",
            lines = codeLines,
            isProcessOnly = false
        ) to cursor
    }
}
