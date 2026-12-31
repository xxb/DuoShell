/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

fun resolveBookBodyLineHeightMult(fontSizeSp: Float): Float =
    BOOK_BODY_LINE_HEIGHT_MULT - ((fontSizeSp - 24f).coerceIn(0f, 12f) / 12f) * 0.15f

fun resolveBookToolProcessFontSp(fontSizeSp: Float): Float =
    (fontSizeSp * BOOK_TOOL_PROCESS_FONT_RATIO).coerceAtLeast(BOOK_MIN_TOOL_PROCESS_FONT_SP)

fun computeReaderSidePaddingDp(availableDp: Float, fontSizeSp: Float): Float {
    val minPad = when {
        availableDp < 420f -> 16f
        availableDp < 600f -> 20f
        else -> 24f
    }
    if (availableDp < 600f) return minPad
    val measureDp = fontSizeSp * BOOK_MEASURE_EM
    val centeredPad = maxOf(minPad, (availableDp - measureDp) / 2f)
    val maxTabletPad = minOf(BOOK_MAX_TABLET_SIDE_PAD_DP, availableDp * BOOK_MAX_TABLET_SIDE_PAD_RATIO)
        .coerceAtLeast(minPad)
    return minOf(centeredPad, maxTabletPad)
}

fun resolveBulletMarkerWidthDp(isOrdered: Boolean, fontSizeSp: Float): Dp = if (isOrdered) {
    (fontSizeSp * 2.1f).coerceAtLeast(32f).dp
} else {
    (fontSizeSp * 1.2f).coerceAtLeast(20f).dp
}

fun stripUserPromptDisplayPrefix(spans: List<BookTextSpan>): List<BookTextSpan> {
    val fullText = if (spans.isEmpty()) "" else spans.joinToString("") { it.text }
    val match = if (fullText.isEmpty()) null else USER_PROMPT_DISPLAY_PREFIX_REGEX.find(fullText)
    return if (match == null) {
        spans
    } else {
        var remaining = match.value.length
        val out = ArrayList<BookTextSpan>(spans.size)
        for (span in spans) {
            if (remaining <= 0) {
                out.add(span)
            } else if (span.text.length <= remaining) {
                remaining -= span.text.length
            } else {
                out.add(span.copy(text = span.text.substring(remaining)))
                remaining = 0
            }
        }
        out
    }
}

internal fun Float.emDp(fontSizeSp: Float): Dp = (this * fontSizeSp.coerceAtMost(BOOK_SPACING_BASE_CAP_SP)).dp
