/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

internal fun expandInlineMarkdown(spans: List<BookTextSpan>, forcedStyle: BookTextStyle?): List<BookTextSpan> {
    val out = mutableListOf<BookTextSpan>()
    for (span in spans) {
        val baseStyle = forcedStyle ?: span.style
        if (span.style == BookTextStyle.MUTED || (forcedStyle == null && span.style == BookTextStyle.CODE)) {
            appendMergedSpan(out, span.text, span.style, span.isItalic)
            continue
        }
        parseInlineTokens(span.text, baseStyle, span.isItalic, out)
    }
    return out
}

internal fun parseInlineTokens(
    text: String,
    baseStyle: BookTextStyle,
    baseItalic: Boolean,
    out: MutableList<BookTextSpan>
) {
    var idx = 0
    val plainBuf = StringBuilder()
    fun flushPlain() {
        if (plainBuf.isNotEmpty()) {
            appendMergedSpan(out, plainBuf.toString(), baseStyle, baseItalic)
            plainBuf.setLength(0)
        }
    }

    while (idx < text.length) {
        val boldClose = if (text.startsWith("**", idx)) text.indexOf("**", idx + 2) else -1
        val codeClose = if (boldClose <= idx + 2 && text[idx] == '`') text.indexOf('`', idx + 1) else -1
        when {
            boldClose > idx + 2 -> {
                flushPlain()
                appendMergedSpan(out, text.substring(idx + 2, boldClose), BookTextStyle.BOLD, baseItalic)
                idx = boldClose + 2
            }
            codeClose > idx + 1 -> {
                flushPlain()
                appendMergedSpan(out, text.substring(idx + 1, codeClose), BookTextStyle.CODE, isItalic = false)
                idx = codeClose + 1
            }
            else -> {
                plainBuf.append(text[idx])
                idx++
            }
        }
    }
    flushPlain()
}

internal fun appendMergedSpan(
    spans: MutableList<BookTextSpan>,
    text: String,
    style: BookTextStyle,
    isItalic: Boolean = false
) {
    if (text.isEmpty()) return
    val last = spans.lastOrNull()
    if (last != null && last.style == style && last.isItalic == isItalic) {
        spans[spans.lastIndex] = last.copy(text = last.text + text)
    } else {
        spans.add(BookTextSpan(text = text, style = style, isItalic = isItalic))
    }
}

internal fun appendRuns(target: MutableList<BookTextSpan>, runs: List<BookTextSpan>) {
    for (span in runs) {
        appendMergedSpan(target, span.text, span.style, span.isItalic)
    }
}
