/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

internal fun trimLeadingBoxRuleSpans(spans: MutableList<BookTextSpan>) {
    while (spans.isNotEmpty()) {
        val first = spans[0]
        val stripped = first.text.trimStart { it.isWhitespace() || it.code in 0x2500..0x257F }
        if (stripped.isEmpty()) {
            spans.removeAt(0)
        } else {
            spans[0] = first.copy(text = stripped)
            break
        }
    }
}

internal fun trimTrailingBoxRuleSpans(spans: MutableList<BookTextSpan>) {
    while (spans.isNotEmpty()) {
        val last = spans.last()
        val stripped = last.text.trimEnd { it.isWhitespace() || it.code in 0x2500..0x257F }
        if (stripped.isEmpty()) {
            spans.removeAt(spans.lastIndex)
        } else {
            spans[spans.lastIndex] = last.copy(text = stripped)
            break
        }
    }
}

internal fun dropPrefixChars(spans: List<BookTextSpan>, count: Int): List<BookTextSpan> {
    if (count <= 0) return spans
    var remaining = count
    val out = ArrayList<BookTextSpan>(spans.size)
    for (span in spans) {
        if (remaining <= 0) {
            out.add(span)
            continue
        }
        if (span.text.length <= remaining) {
            remaining -= span.text.length
        } else {
            out.add(span.copy(text = span.text.substring(remaining)))
            remaining = 0
        }
    }
    return out
}

internal fun stripLeadingAssistantMarker(spans: MutableList<BookTextSpan>) {
    val combined = spans.joinToString("") { it.text }
    val leadingWs = combined.indexOfFirst { !it.isWhitespace() }.let { if (it < 0) return else it }
    val matchedPrefix = BookReaderPatterns.AGENT_ASSISTANT_PREFIXES.firstOrNull {
        combined.startsWith(it, startIndex = leadingWs)
    } ?: return
    trimFrontChars(spans, leadingWs + matchedPrefix.length)
    trimLeadingWhitespace(spans)
}

internal fun trimLeadingWhitespace(spans: MutableList<BookTextSpan>) {
    while (spans.isNotEmpty()) {
        val first = spans[0]
        val stripped = first.text.trimStart()
        if (stripped.isEmpty()) {
            spans.removeAt(0)
        } else {
            spans[0] = first.copy(text = stripped)
            break
        }
    }
}

internal fun trimTrailingSpanWhitespace(spans: MutableList<BookTextSpan>) {
    while (spans.isNotEmpty()) {
        val last = spans.last()
        val stripped = last.text.trimEnd()
        if (stripped.isEmpty()) {
            spans.removeAt(spans.lastIndex)
        } else {
            spans[spans.lastIndex] = last.copy(text = stripped)
            break
        }
    }
}

internal fun trimFrontChars(spans: MutableList<BookTextSpan>, count: Int) {
    var remaining = count
    while (spans.isNotEmpty() && remaining > 0) {
        val first = spans[0]
        if (first.text.length <= remaining) {
            remaining -= first.text.length
            spans.removeAt(0)
        } else {
            spans[0] = first.copy(text = first.text.substring(remaining))
            remaining = 0
        }
    }
}

internal fun trimBackChars(spans: MutableList<BookTextSpan>, count: Int) {
    var remaining = count
    while (spans.isNotEmpty() && remaining > 0) {
        val last = spans.last()
        if (last.text.length <= remaining) {
            remaining -= last.text.length
            spans.removeAt(spans.lastIndex)
        } else {
            spans[spans.lastIndex] = last.copy(text = last.text.dropLast(remaining))
            remaining = 0
        }
    }
}
