/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

internal fun DrawScope.drawDiffLineDecorations(
    layout: TextLayoutResult,
    diffLineKinds: List<Pair<IntRange, BookDiffLineKind>>,
    palette: BookReaderPalette
) {
    val barWidthPx = 2.5.dp.toPx()
    val barX = -6.dp.toPx()
    val bgStartX = -8.dp.toPx()
    val bgWidth = (size.width + 8.dp.toPx()).coerceAtLeast(1f)

    for (lineIdx in 0 until layout.lineCount) {
        val kind = resolveDiffLineKindAt(layout.getLineStart(lineIdx), diffLineKinds) ?: continue
        val top = layout.getLineTop(lineIdx)
        val height = (layout.getLineBottom(lineIdx) - top).coerceAtLeast(1f)
        if (!palette.isEink) {
            val bgColor = when (kind) {
                BookDiffLineKind.ADD -> palette.diffAddBg
                BookDiffLineKind.REMOVE -> palette.diffRemoveBg
                else -> Color.Transparent
            }
            if (bgColor != Color.Transparent) {
                drawRect(color = bgColor, topLeft = Offset(bgStartX, top), size = Size(bgWidth, height))
            }
        }
        val barColor = when (kind) {
            BookDiffLineKind.ADD -> palette.diffAddInk
            BookDiffLineKind.REMOVE -> palette.diffRemoveInk
            BookDiffLineKind.HUNK -> palette.diffHunkInk
            BookDiffLineKind.META -> null
        }
        if (barColor != null) {
            drawRect(color = barColor, topLeft = Offset(barX, top), size = Size(barWidthPx, height))
        }
    }
}

internal fun buildCodeBlockAnnotatedText(
    lines: List<String>,
    highlightDiff: Boolean,
    palette: BookReaderPalette
): Pair<AnnotatedString, List<Pair<IntRange, BookDiffLineKind>>> {
    if (!highlightDiff) {
        return AnnotatedString(lines.joinToString("\n")) to emptyList()
    }
    val lineKinds = ArrayList<Pair<IntRange, BookDiffLineKind>>(lines.size)
    val annotated = buildAnnotatedString {
        var offset = 0
        var inHunk = false
        lines.forEachIndexed { idx, line ->
            if (idx > 0) {
                append('\n')
                offset++
            }
            val kind = classifyDiffLineKind(line)
            val isFileHeader = isDiffFileHeaderLine(lines, idx, line, inHunk)
            inHunk = nextAnnotatedHunkState(kind, line, isFileHeader, inHunk)
            val end = offset + line.length
            if (kind != null) {
                lineKinds.add((offset until end) to kind)
            }
            appendDiffAnnotatedLine(line, kind, isFileHeader, palette)
            offset = end
        }
    }
    return annotated to lineKinds
}

internal fun isDiffFileHeaderLine(lines: List<String>, idx: Int, line: String, inHunk: Boolean): Boolean {
    val isMinusHdr = line.startsWith("--- ")
    val isPlusHdr = line.startsWith("+++ ")
    val matchesHeader = isMinusHdr || isPlusHdr
    return matchesHeader && when {
        !inHunk -> true
        isMinusHdr -> lines.getOrNull(idx + 1)?.startsWith("+++ ") == true
        else -> idx > 0 && lines[idx - 1].startsWith("--- ")
    }
}

internal fun nextAnnotatedHunkState(
    kind: BookDiffLineKind?,
    line: String,
    isFileHeader: Boolean,
    inHunk: Boolean
): Boolean = when {
    kind == BookDiffLineKind.HUNK -> true
    isFileHeader -> false
    kind == BookDiffLineKind.META &&
        (line.trimStart().startsWith("diff --git ") || line.trimStart().startsWith("diff -u ")) -> false
    else -> inHunk
}

internal fun AnnotatedString.Builder.appendDiffAnnotatedLine(
    line: String,
    kind: BookDiffLineKind?,
    isFileHeader: Boolean,
    palette: BookReaderPalette
) {
    when (kind) {
        BookDiffLineKind.ADD -> {
            val markerEnd = diffSignMarkerEnd(line, "+++", isFileHeader)
            appendColoredPrefix(line, markerEnd, palette.diffAddInk, palette.ink)
        }
        BookDiffLineKind.REMOVE -> {
            val markerEnd = diffSignMarkerEnd(line, "---", isFileHeader)
            appendColoredPrefix(line, markerEnd, palette.diffRemoveInk, palette.ink)
        }
        BookDiffLineKind.HUNK -> {
            val closeAt = line.indexOf(" @@", startIndex = 3)
            val markerEnd = if (closeAt >= 0) closeAt + 3 else line.length
            appendColoredPrefix(line, markerEnd, palette.diffHunkInk, palette.ink)
        }
        BookDiffLineKind.META -> {
            pushStyle(SpanStyle(color = palette.mutedInk, fontWeight = FontWeight.SemiBold))
            append(line)
            pop()
        }
        null -> append(line)
    }
}

internal fun diffSignMarkerEnd(line: String, triplePrefix: String, isFileHeader: Boolean): Int {
    val len = if (isFileHeader && line.trimStart().startsWith("$triplePrefix ")) {
        line.indexOf(triplePrefix) + 3
    } else {
        1
    }
    return len.coerceAtMost(line.length)
}

internal fun AnnotatedString.Builder.appendColoredPrefix(
    line: String,
    markerEnd: Int,
    accentColor: Color,
    bodyInk: Color
) {
    pushStyle(SpanStyle(color = accentColor, fontWeight = FontWeight.Bold))
    append(line.substring(0, markerEnd))
    pop()
    if (markerEnd < line.length) {
        pushStyle(SpanStyle(color = bodyInk))
        append(line.substring(markerEnd))
        pop()
    }
}

internal fun resolveDiffLineKindAt(
    charOffset: Int,
    diffLineKinds: List<Pair<IntRange, BookDiffLineKind>>
): BookDiffLineKind? = diffLineKinds.firstOrNull { (range, _) -> charOffset in range.first..range.last }?.second
