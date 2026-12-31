/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private data class BookCodeBlockSpec(
    val showDiffHighlights: Boolean,
    val cardBg: Color,
    val textColor: Color,
    val codeSp: Float,
    val showLanguageTag: Boolean,
    val codePadding: PaddingValues
)

private fun resolveBookCodeBlockSpec(
    block: BookBlock.CodeBlock,
    fontSizeSp: Float,
    palette: BookReaderPalette
): BookCodeBlockSpec {
    val isDiff = isDiffCodeBlock(block.language, block.lines)
    val showDiffHighlights = isDiff && (!palette.isEink || palette.kaleidoAccent)
    val cardBg = if (palette.isEink && showDiffHighlights) palette.background else palette.surface
    val showLanguageTag = block.language.isNotEmpty() && !block.language.equals("table", ignoreCase = true)
    val codePadding = if (showLanguageTag) {
        PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 10.dp)
    } else {
        PaddingValues(horizontal = 12.dp, vertical = 10.dp)
    }
    return BookCodeBlockSpec(
        showDiffHighlights = showDiffHighlights,
        cardBg = cardBg,
        textColor = palette.ink,
        codeSp = (fontSizeSp * BOOK_CODE_FONT_RATIO).coerceAtLeast(BOOK_MIN_CODE_FONT_SP),
        showLanguageTag = showLanguageTag,
        codePadding = codePadding
    )
}

@Composable
internal fun BookCodeBlockCard(blockKey: Int, block: BookBlock.CodeBlock, renderStyle: BookBlockRenderStyle) {
    val fontSizeSp = renderStyle.fontSizeSp
    val monoFont = renderStyle.monoFont
    val palette = renderStyle.palette
    val codeScrollState = rememberScrollState()
    DisposableEffect(renderStyle.horizontalScrollRegistry, blockKey, codeScrollState) {
        renderStyle.horizontalScrollRegistry.register(blockKey, codeScrollState)
        onDispose {
            renderStyle.horizontalScrollRegistry.unregister(blockKey, codeScrollState)
        }
    }
    LaunchedEffect(codeScrollState.isScrollInProgress) {
        if (codeScrollState.isScrollInProgress) {
            renderStyle.horizontalScrollRegistry.markActive(blockKey)
        }
    }
    val spec = remember(block.language, block.lines, fontSizeSp, palette) {
        resolveBookCodeBlockSpec(block, fontSizeSp, palette)
    }
    val style = TextStyle(
        color = spec.textColor,
        fontSize = spec.codeSp.sp,
        lineHeight = (spec.codeSp * BOOK_CODE_LINE_HEIGHT_MULT).sp,
        fontWeight = FontWeight.Normal,
        fontFamily = monoFont
    )
    val (annotated, diffLineKinds) = remember(block.lines, spec.showDiffHighlights, palette) {
        buildCodeBlockAnnotatedText(
            lines = block.lines,
            highlightDiff = spec.showDiffHighlights,
            palette = palette
        )
    }
    var codeTextLayout by remember(annotated) { mutableStateOf<TextLayoutResult?>(null) }
    val shape = RoundedCornerShape(4.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(spec.cardBg, shape)
    ) {
        if (spec.showLanguageTag) {
            BookCodeLanguageTagRow(language = block.language, palette = palette)
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(codeScrollState, enabled = codeScrollState.maxValue > 0)
                .padding(spec.codePadding)
        ) {
            BasicText(
                text = annotated,
                style = style,
                softWrap = false,
                onTextLayout = { layout -> if (spec.showDiffHighlights) codeTextLayout = layout },
                modifier = Modifier
                    .padding(start = if (spec.showDiffHighlights) 8.dp else 0.dp)
                    .drawBehind {
                        val layout = codeTextLayout
                        if (spec.showDiffHighlights && layout != null) {
                            drawDiffLineDecorations(layout, diffLineKinds, palette)
                        }
                    }
            )
        }
    }
}

@Composable
private fun BookCodeLanguageTagRow(language: String, palette: BookReaderPalette) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 7.dp),
        horizontalArrangement = Arrangement.End
    ) {
        DisableSelection {
            BasicText(
                text = language,
                style = TextStyle(
                    color = palette.mutedInk,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = FontFamily.SansSerif
                ),
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
