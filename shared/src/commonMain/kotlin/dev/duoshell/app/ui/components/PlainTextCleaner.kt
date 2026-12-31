/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

internal object PlainTextCleaner {
    fun preparePlainRawLines(
        rawText: String,
        contentKindHint: BookContentKind?,
        maxHistoryLines: Int
    ): List<RawReaderLine> {
        val splitLines = if (rawText.isEmpty()) {
            emptyList()
        } else {
            stripAnsiSequences(rawText)
                .replace("\r\n", "\n")
                .replace('\r', '\n')
                .split('\n')
                .dropLastWhile { it.isBlank() }
        }
        if (splitLines.isEmpty()) return emptyList()
        val preCap = resolvePreScanLimit(contentKindHint, maxHistoryLines)
        val windowed = if (splitLines.size > preCap) splitLines.takeLast(preCap) else splitLines
        val cleanedChrome = stripOptionalHctChrome(windowed)
        return cleanPlainLinesPreservingFences(cleanedChrome)
    }

    fun capHistoryLines(
        rawLines: List<RawReaderLine>,
        resolvedKind: BookContentKind,
        contentKindHint: BookContentKind?,
        requestedMaxLines: Int
    ): List<RawReaderLine> {
        val effectiveLimit = resolveEffectiveMaxLines(resolvedKind, contentKindHint, requestedMaxLines)
        return if (rawLines.size > effectiveLimit) rawLines.takeLast(effectiveLimit) else rawLines
    }

    private fun resolvePreScanLimit(contentKindHint: BookContentKind?, requestedMaxLines: Int): Int = when {
        requestedMaxLines != BookReaderConstants.MAX_TERMINAL_HISTORY_LINES -> requestedMaxLines.coerceAtLeast(1)
        contentKindHint == BookContentKind.TERMINAL -> BookReaderConstants.MAX_TERMINAL_HISTORY_LINES
        else -> BookReaderConstants.MAX_AGENT_HISTORY_LINES
    }

    private fun resolveEffectiveMaxLines(
        resolvedKind: BookContentKind,
        contentKindHint: BookContentKind?,
        requestedMaxLines: Int
    ): Int = when {
        requestedMaxLines != BookReaderConstants.MAX_TERMINAL_HISTORY_LINES -> requestedMaxLines.coerceAtLeast(1)
        contentKindHint == BookContentKind.AGENT || resolvedKind == BookContentKind.AGENT ->
            BookReaderConstants.MAX_AGENT_HISTORY_LINES
        else -> BookReaderConstants.MAX_TERMINAL_HISTORY_LINES
    }

    private fun stripAnsiSequences(text: String): String {
        val noEscapes = BookReaderPatterns.ANSI_ESCAPE_REGEX.replace(text, "")
        return BookReaderPatterns.STRAY_CONTROL_CHAR_REGEX.replace(noEscapes, "")
    }

    private fun stripOptionalHctChrome(lines: List<String>): List<String> {
        val firstNonBlank = lines.indexOfFirst { it.isNotBlank() }
        val header = lines.getOrNull(firstNonBlank).orEmpty()
        val looksLikeHctHeader = firstNonBlank >= 0 &&
            header.contains('⏏') &&
            (header.contains("[ ? ]") || header.contains('╱') || header.contains('▾') || header.contains('▴'))
        if (!looksLikeHctHeader) return lines

        val lastNonBlank = lines.indexOfLast { it.isNotBlank() }
        val midRange = (lines.size / 2 - 1)..(lines.size / 2 + 1)
        return lines.mapIndexedNotNull { idx, line ->
            val skip = idx == firstNonBlank || (idx == lastNonBlank && EmulatorCaptureHelper.isLikelyHctBottomRow(line))
            if (skip) null else stripPlainHctEdgeTabs(line, isMidRow = idx in midRange)
        }
    }

    private fun stripPlainHctEdgeTabs(line: String, isMidRow: Boolean): String {
        var result = line
        if (result.startsWith("‹ ") || result.startsWith(" ‹")) {
            result = result.drop(2)
        } else if (isMidRow && result.startsWith("‹")) {
            result = result.drop(1)
        }
        if (result.endsWith(" ›") || result.endsWith("› ")) {
            result = result.dropLast(2).trimEnd()
        } else if (isMidRow && result.endsWith("›")) {
            result = result.dropLast(1).trimEnd()
        }
        return result
    }

    private data class FenceCleanState(
        var inFence: Boolean = false,
        var boxedFence: Boolean = false,
        var pendingHorizontalRule: Boolean = false
    )

    private fun cleanPlainLinesPreservingFences(lines: List<String>): List<RawReaderLine> {
        val out = ArrayList<RawReaderLine>(lines.size)
        val state = FenceCleanState()
        for (line in lines) {
            processPlainLine(line, state)?.let { out.add(it) }
        }
        return out
    }

    private fun processPlainLine(line: String, state: FenceCleanState): RawReaderLine? = when {
        state.inFence -> processPlainFenceBodyLine(line, state)
        EmulatorCaptureHelper.isHorizontalBoxRule(line) -> {
            state.pendingHorizontalRule = true
            null
        }
        else -> EmulatorCaptureHelper.cleanLogicalSpansWithMeta(
            listOf(BookTextSpan(line, BookTextStyle.PLAIN))
        )?.let { cleanedMeta ->
            val cleaned = cleanedMeta.runs
            val plain = cleaned.joinToString("") { it.text }
            if (BookReaderPatterns.FENCE_REGEX.matches(plain)) {
                state.inFence = true
                state.boxedFence = line.trimStart().firstOrNull() in listOf('│', '┃', '║')
            }
            val precededByRule = state.pendingHorizontalRule && plain.isNotBlank()
            if (plain.isNotBlank()) {
                state.pendingHorizontalRule = false
            }
            RawReaderLine(
                inLive = false,
                runs = cleaned,
                precededByHorizontalRule = precededByRule,
                strippedBoxEdge = cleanedMeta.strippedBoxEdge
            )
        }
    }

    private fun processPlainFenceBodyLine(line: String, state: FenceCleanState): RawReaderLine? {
        val runs = if (state.boxedFence) {
            EmulatorCaptureHelper.cleanLogicalSpans(listOf(BookTextSpan(line, BookTextStyle.PLAIN))) ?: return null
        } else {
            listOf(BookTextSpan(line.trimEnd(), BookTextStyle.PLAIN))
        }
        val trimmed = runs.joinToString("") { it.text }.trim()
        if (trimmed.length >= 3 && trimmed.all { it == '`' }) {
            state.inFence = false
            state.boxedFence = false
        }
        state.pendingHorizontalRule = false
        return RawReaderLine(inLive = false, runs = runs)
    }
}
