/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp

internal data class BookProseRenderModel(
    val calloutKind: BookCalloutKind,
    val showCalloutBar: Boolean,
    val isUserPrompt: Boolean,
    val isProcess: Boolean,
    val textStyle: TextStyle,
    val spanConfig: BookSpanRenderConfig,
    val displaySpans: List<BookTextSpan>
)

internal fun resolveProseBaseColor(
    block: BookBlock,
    isUserPrompt: Boolean,
    isProcess: Boolean,
    palette: BookReaderPalette
): Color = when {
    isProcess -> palette.processInk
    isUserPrompt -> if (palette.isEink) palette.ink else palette.secondaryInk
    block is BookBlock.Quote -> palette.secondaryInk
    else -> palette.ink
}

internal fun resolveProseCalloutKind(block: BookBlock, isProcess: Boolean, role: BookParagraphRole): BookCalloutKind =
    if (isProcess || role != BookParagraphRole.BODY) {
        BookCalloutKind.NONE
    } else {
        classifyBookCalloutKind(block)
    }

internal fun resolveProseWeights(isEink: Boolean, isEmphasizedRole: Boolean): Pair<FontWeight, FontWeight> {
    val bodyWeight = if (isEink) FontWeight.Medium else FontWeight.Normal
    val boldWeight = if (isEink) FontWeight.Bold else FontWeight.SemiBold
    val baseWeight = if (isEmphasizedRole) boldWeight else bodyWeight
    val spanBoldWeight = if (isEmphasizedRole) FontWeight.Bold else boldWeight
    return baseWeight to spanBoldWeight
}

internal fun resolveProseRenderModel(
    block: BookBlock,
    fontSizeSp: Float,
    monoFont: FontFamily,
    palette: BookReaderPalette
): BookProseRenderModel {
    val isProcess = block.isToolProcessBlock()
    val role = (block as? BookBlock.Paragraph)?.role ?: BookParagraphRole.BODY
    val isUserPrompt = role == BookParagraphRole.USER_PROMPT
    val isCommand = role == BookParagraphRole.COMMAND
    val calloutKind = resolveProseCalloutKind(block, isProcess, role)
    val showCalloutBar = calloutKind != BookCalloutKind.NONE &&
        block !is BookBlock.Quote &&
        (!palette.isEink || palette.kaleidoAccent)
    val (baseWeight, spanBoldWeight) = if (isProcess) {
        FontWeight.Normal to FontWeight.Medium
    } else {
        resolveProseWeights(palette.isEink, isUserPrompt || isCommand)
    }
    val baseColor = resolveProseBaseColor(block, isUserPrompt, isProcess, palette)
    val fontSize = when {
        isProcess -> resolveBookToolProcessFontSp(fontSizeSp)
        block is BookBlock.Quote -> (fontSizeSp - 0.5f).coerceAtLeast(14f)
        else -> fontSizeSp
    }
    val lineHeightMult = if (isProcess) {
        BOOK_TOOL_PROCESS_LINE_HEIGHT_MULT
    } else {
        resolveBookBodyLineHeightMult(fontSizeSp)
    }
    val fontStyle = if (isProcess) FontStyle.Italic else FontStyle.Normal
    val rawSpans = resolveProseBlockSpans(block)
    val displaySpans = if (isUserPrompt) stripUserPromptDisplayPrefix(rawSpans).ifEmpty { rawSpans } else rawSpans
    return BookProseRenderModel(
        calloutKind = calloutKind,
        showCalloutBar = showCalloutBar,
        isUserPrompt = isUserPrompt,
        isProcess = isProcess,
        textStyle = TextStyle(
            color = baseColor,
            fontSize = fontSize.sp,
            lineHeight = (fontSize * lineHeightMult).sp,
            fontWeight = baseWeight,
            fontStyle = fontStyle,
            fontFamily = if (isCommand) monoFont else FontFamily.SansSerif
        ),
        spanConfig = BookSpanRenderConfig(
            monoFont = monoFont,
            baseColor = baseColor,
            baseWeight = baseWeight,
            boldWeight = spanBoldWeight,
            fontStyle = fontStyle,
            isProcess = isProcess
        ),
        displaySpans = displaySpans
    )
}

internal fun resolveProseBlockSpans(block: BookBlock): List<BookTextSpan> = when (block) {
    is BookBlock.Paragraph -> block.spans
    is BookBlock.BulletItem -> block.spans
    is BookBlock.Quote -> block.spans
    else -> emptyList()
}

internal fun resolveProseBottomGapDp(block: BookBlock, fontSizeSp: Float): Dp = when {
    block.isToolProcessBlock() -> 0.35f.emDp(fontSizeSp)
    block is BookBlock.BulletItem -> 0.35f.emDp(fontSizeSp)
    block is BookBlock.Quote -> 0.65f.emDp(fontSizeSp)
    else -> 0.75f.emDp(fontSizeSp)
}
