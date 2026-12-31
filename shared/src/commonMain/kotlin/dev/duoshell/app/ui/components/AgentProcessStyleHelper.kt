/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

internal object AgentProcessStyleHelper {
    fun stripLeadingGutterBar(trimmed: String): String =
        if (trimmed.length >= 2 && trimmed[0] in BookReaderPatterns.GUTTER_BAR_CHARS && trimmed[1] == ' ') {
            trimmed.substring(2).trimStart()
        } else {
            trimmed
        }

    fun isLeadingNonBrailleSpinnerLine(content: String): Boolean = content.length >= 3 &&
        content[0] in BookReaderPatterns.NON_BRAILLE_SPINNER_CHARS &&
        content[1].isWhitespace() &&
        content.substring(2).trimStart().any { it.isLetter() }

    fun hasUnquotedProcessHint(content: String): Boolean {
        val match = if (BookReaderPatterns.QUOTED_HINT_REGEX.containsMatchIn(content)) {
            null
        } else {
            BookReaderPatterns.EXPAND_HINT_SUFFIX_REGEX.find(content)
        }
        return match != null && (
            match.range.first == 0 || content[match.range.first - 1] !in BookReaderPatterns.HINT_QUOTE_CHARS
            )
    }

    fun isLineItalicOnly(runs: List<BookTextSpan>): Boolean {
        val nonBlank = runs.filter { it.text.isNotBlank() }
        return nonBlank.isNotEmpty() && nonBlank.all { it.isItalic }
    }

    fun isStyledTerminalProcessLine(runs: List<BookTextSpan>, rawText: String, content: String): Boolean =
        hasMutedParentheticalTail(runs, rawText) ||
            hasMutedArgumentTail(runs, rawText) ||
            isItalicMarkedProcessLine(runs, content)

    private fun hasMutedArgumentTail(runs: List<BookTextSpan>, rawText: String): Boolean {
        val idx = skipGutterAndWhitespace(rawText)
        val marker = listOf("● ", "○ ", "◈ ").firstOrNull { rawText.startsWith(it, startIndex = idx) }
        val verbStart = marker?.let { skipWhitespace(rawText, idx + it.length) } ?: rawText.length
        val verb = BookReaderPatterns.STYLED_PROCESS_VERBS.firstOrNull {
            rawText.startsWith(it, startIndex = verbStart)
        }
        val argStart = verb?.let { skipWhitespace(rawText, verbStart + it.length) } ?: rawText.length
        return argStart < rawText.length && hasMutedTailFrom(runs, argStart)
    }

    private fun isItalicMarkedProcessLine(runs: List<BookTextSpan>, content: String): Boolean {
        val marker = if (isLineItalicOnly(runs)) {
            BookReaderPatterns.STYLED_PROCESS_MARKERS.firstOrNull { content.startsWith(it) }
        } else {
            null
        }
        return marker != null && run {
            val afterMarker = content.substring(marker.length).trimStart()
            BookReaderPatterns.THINKING_EXACT_REGEX.matches(afterMarker) ||
                BookReaderPatterns.REASONING_EXACT_REGEX.matches(afterMarker) ||
                BookReaderPatterns.STYLED_PROCESS_VERBS.any { verb -> afterMarker.startsWith(verb) }
        }
    }

    private fun hasMutedParentheticalTail(runs: List<BookTextSpan>, rawText: String): Boolean {
        val idx = skipGutterAndWhitespace(rawText)
        val marker = BookReaderPatterns.MUTED_TAIL_MARKERS.firstOrNull {
            rawText.startsWith(it, startIndex = idx)
        } ?: return false
        val bodyStart = skipWhitespace(rawText, idx + marker.length)
        val allowBulletTail = bodyStart < rawText.length && (
            marker != "• " ||
                BookReaderPatterns.STYLED_PROCESS_VERBS.any { verb -> rawText.startsWith(verb, startIndex = bodyStart) }
            )
        val relParen = if (allowBulletTail) rawText.indexOf(" (", startIndex = bodyStart) else -1
        val headerLen = if (relParen >= 0) relParen - bodyStart else -1
        return headerLen in 1..BookReaderPatterns.MAX_MUTED_TAIL_HEADER_CHARS &&
            hasMutedTailFrom(runs, relParen + 1)
    }
}

private fun skipGutterAndWhitespace(rawText: String): Int {
    val start = skipWhitespace(rawText, 0)
    return if (start + 1 < rawText.length &&
        rawText[start] in BookReaderPatterns.GUTTER_BAR_CHARS &&
        rawText[start + 1] == ' '
    ) {
        skipWhitespace(rawText, start + 2)
    } else {
        start
    }
}

private fun skipWhitespace(text: String, startIndex: Int): Int {
    var idx = startIndex
    while (idx < text.length && text[idx].isWhitespace()) idx++
    return idx
}

private fun hasMutedTailFrom(runs: List<BookTextSpan>, parenStart: Int): Boolean {
    var offset = 0
    var mutedNonSpaceCount = 0
    var valid = true
    for (span in runs) {
        val spanEnd = offset + span.text.length
        if (spanEnd > parenStart) {
            val localStart = (parenStart - offset).coerceAtLeast(0)
            val nonSpace = (localStart until span.text.length).count { !span.text[it].isWhitespace() }
            if (nonSpace > 0 && span.style != BookTextStyle.MUTED) {
                valid = false
                break
            }
            mutedNonSpaceCount += nonSpace
        }
        offset = spanEnd
    }
    return valid && mutedNonSpaceCount >= BookReaderPatterns.MIN_MUTED_TAIL_NON_SPACE_CHARS
}
