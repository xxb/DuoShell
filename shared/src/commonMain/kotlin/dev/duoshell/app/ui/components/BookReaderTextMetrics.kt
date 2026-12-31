/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

fun classifyBookCalloutKind(block: BookBlock): BookCalloutKind {
    val spans = when (block) {
        is BookBlock.Paragraph -> block.spans
        is BookBlock.Quote -> block.spans
        is BookBlock.BulletItem -> block.spans
        else -> emptyList()
    }
    val text = spans.joinToString("") { it.text }.trimStart()
    val upper = text.uppercase()
    return when {
        text.isEmpty() -> BookCalloutKind.NONE
        BookReaderPatterns.ERROR_CALLOUT_TOKENS.any { token ->
            text.startsWith(token) || upper.startsWith(token)
        } || BookReaderPatterns.ERROR_CALLOUT_PREFIX_REGEX.containsMatchIn(text) -> BookCalloutKind.ERROR
        BookReaderPatterns.WARNING_CALLOUT_TOKENS.any { token ->
            text.startsWith(token) || upper.startsWith(token)
        } || BookReaderPatterns.WARNING_CALLOUT_PREFIX_REGEX.containsMatchIn(text) -> BookCalloutKind.WARNING
        else -> BookCalloutKind.NONE
    }
}

fun isDiffCodeBlock(language: String, lines: List<String>): Boolean = when {
    language.equals("diff", ignoreCase = true) || language.equals("patch", ignoreCase = true) -> true
    language.isNotBlank() -> false
    else -> lines.indices.any { idx ->
        val line = lines[idx]
        val t = line.trim()
        t.startsWith("diff --git ") ||
            t.startsWith("diff -u ") ||
            BookReaderPatterns.HUNK_HEADER_REGEX.matches(t) ||
            (line.startsWith("--- ") && lines.getOrNull(idx + 1)?.startsWith("+++ ") == true)
    }
}

fun classifyDiffLineKind(line: String): BookDiffLineKind? {
    val trimmed = line.trimStart()
    return when {
        trimmed.isEmpty() -> null
        BookReaderPatterns.DIFF_META_PREFIXES.any { trimmed.startsWith(it) } -> BookDiffLineKind.META
        BookReaderPatterns.HUNK_HEADER_REGEX.matches(trimmed) -> BookDiffLineKind.HUNK
        line.startsWith("+") || trimmed.startsWith("+++ ") -> BookDiffLineKind.ADD
        line.startsWith("-") || trimmed.startsWith("--- ") -> BookDiffLineKind.REMOVE
        else -> null
    }
}

internal fun displayColumnWidth(text: String): Int {
    var cols = 0
    for (ch in text) {
        cols += if (ch.code >= 0x2E80) 2 else 1
    }
    return cols
}

internal fun shouldJoinProseLines(prevTrimmed: String, nextTrimmed: String): Boolean {
    val lastChar = prevTrimmed.lastOrNull()
    val stopChars = listOf('。', '！', '？', '.', '!', '?', ':', '：')
    return lastChar != null &&
        displayColumnWidth(prevTrimmed) >= BookReaderPatterns.MIN_PROSE_JOIN_DISPLAY_COLS &&
        lastChar !in stopChars &&
        nextTrimmed.isNotEmpty()
}

internal fun needsSpaceJoin(prevTrimmed: String, nextTrimmed: String): Boolean {
    val prevLast = prevTrimmed.lastOrNull()
    val nextFirst = nextTrimmed.firstOrNull()
    val hasBoundary = prevLast != null && nextFirst != null
    val isCjk = hasBoundary && (prevLast.code >= 0x2E80 || nextFirst.code >= 0x2E80)
    val attachedTrailer = hasBoundary &&
        prevLast in BookReaderPatterns.NO_SPACE_WRAP_TRAILERS &&
        prevTrimmed.getOrNull(prevTrimmed.length - 2)?.let { !it.isWhitespace() } == true
    return hasBoundary && !isCjk && !attachedTrailer
}

internal fun encodeUnicodeCodePoint(cp: Int, charBuf: CharArray): Int {
    val safeCp = if (cp in 0..0x10FFFF && cp !in 0xD800..0xDFFF) cp else 0xFFFD
    return if (safeCp <= 0xFFFF) {
        charBuf[0] = safeCp.toChar()
        1
    } else {
        val offset = safeCp - 0x10000
        charBuf[0] = (0xD800 + (offset ushr 10)).toChar()
        charBuf[1] = (0xDC00 + (offset and 0x3FF)).toChar()
        2
    }
}
