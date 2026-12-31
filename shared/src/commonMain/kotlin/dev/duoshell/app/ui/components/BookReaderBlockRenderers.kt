/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun BookViewportRowItem(
    item: BookViewportItem,
    isFirst: Boolean,
    renderStyle: BookBlockRenderStyle,
    callbacks: BookViewportCallbacks
) {
    val palette = renderStyle.palette
    when (item) {
        is BookViewportItem.PromptHeader -> BookTurnPromptHeaderCard(
            item = item,
            fontSizeSp = renderStyle.fontSizeSp,
            monoFont = renderStyle.monoFont,
            palette = palette,
            expandOverride = callbacks.promptExpandedOverride?.let { expanded ->
                callbacks.onTogglePromptExpanded?.let { onToggle ->
                    BookPromptExpandOverride(expanded = expanded, onToggle = onToggle)
                }
            }
        )
        is BookViewportItem.ProgressToggle -> BookTurnProgressToggleRow(
            item = item,
            palette = palette,
            onToggle = callbacks.onToggleProgress
        )
        is BookViewportItem.BlockItem -> if (item.isProgressSegment) {
            BookTurnProgressBlockWrapper(palette = palette) {
                BookReaderBlockItem(
                    blockKey = item.blockKey,
                    block = item.block,
                    isFirst = isFirst,
                    renderStyle = renderStyle
                )
            }
        } else {
            BookReaderBlockItem(
                blockKey = item.blockKey,
                block = item.block,
                isFirst = isFirst,
                renderStyle = renderStyle
            )
        }
        is BookViewportItem.TurnNoBodyNotice -> BookTurnNoBodyCard(
            hasRawProcess = item.hasRawProcess,
            palette = palette,
            onShowRaw = callbacks.onShowProcess
        )
    }
}

@Composable
private fun BookReaderBlockItem(blockKey: Int, block: BookBlock, isFirst: Boolean, renderStyle: BookBlockRenderStyle) {
    val fontSizeSp = renderStyle.fontSizeSp
    val monoFont = renderStyle.monoFont
    val palette = renderStyle.palette
    when (block) {
        is BookBlock.Divider -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 1.2f.emDp(fontSizeSp)),
                contentAlignment = Alignment.Center
            ) {
                DisableSelection {
                    BasicText(
                        text = "· · ·",
                        style = TextStyle(
                            color = palette.mutedInk,
                            fontSize = 14.sp,
                            fontFamily = FontFamily.SansSerif
                        )
                    )
                }
            }
        }
        is BookBlock.Heading -> {
            if (!isFirst) {
                val topGap = if (block.level <= 2) 1.6f.emDp(fontSizeSp) else 1.1f.emDp(fontSizeSp)
                Spacer(modifier = Modifier.height(topGap))
            }
            BookHeadingRow(
                block = block,
                fontSizeSp = fontSizeSp,
                monoFont = monoFont,
                palette = palette
            )
            Spacer(modifier = Modifier.height(0.45f.emDp(fontSizeSp)))
        }
        is BookBlock.CodeBlock -> {
            if (!isFirst) Spacer(modifier = Modifier.height(0.9f.emDp(fontSizeSp)))
            BookCodeBlockCard(
                blockKey = blockKey,
                block = block,
                renderStyle = renderStyle
            )
            Spacer(modifier = Modifier.height(0.9f.emDp(fontSizeSp)))
        }
        is BookBlock.Paragraph,
        is BookBlock.BulletItem,
        is BookBlock.Quote -> {
            if (!isFirst && block is BookBlock.Paragraph && block.role == BookParagraphRole.USER_PROMPT) {
                Spacer(modifier = Modifier.height(1.5f.emDp(fontSizeSp)))
            }
            BookProseBlockRow(
                block = block,
                fontSizeSp = fontSizeSp,
                monoFont = monoFont,
                palette = palette
            )
            Spacer(modifier = Modifier.height(resolveProseBottomGapDp(block, fontSizeSp)))
        }
    }
}

@Composable
private fun BookToolProcessWrapper(palette: BookReaderPalette, content: @Composable () -> Unit) {
    val hairlineColor = if (palette.isEink) palette.border else palette.divider
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp)
            .height(IntrinsicSize.Min)
    ) {
        Box(
            modifier = Modifier
                .width(1.5.dp)
                .fillMaxHeight()
                .background(hairlineColor)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Box(modifier = Modifier.weight(1f)) {
            content()
        }
    }
}

@Composable
private fun BookHeadingRow(
    block: BookBlock.Heading,
    fontSizeSp: Float,
    monoFont: FontFamily,
    palette: BookReaderPalette
) {
    val isTool = block.isToolProcess
    val headingSp = if (isTool) {
        (fontSizeSp * 0.88f).coerceAtLeast(BOOK_MIN_TOOL_PROCESS_FONT_SP)
    } else {
        when (block.level) {
            1 -> fontSizeSp * 1.30f
            2 -> fontSizeSp * 1.18f
            else -> fontSizeSp * 1.09f
        }
    }
    val headingWeight = when {
        isTool -> FontWeight.Medium
        block.level <= 2 -> FontWeight.Bold
        palette.isEink -> FontWeight.Bold
        else -> FontWeight.SemiBold
    }
    val headingStyle = if (isTool) FontStyle.Italic else FontStyle.Normal
    val headingColor = if (isTool) palette.processInk else palette.headingInk
    val lineMult = if (isTool) BOOK_TOOL_PROCESS_LINE_HEIGHT_MULT else BOOK_HEADING_LINE_HEIGHT_MULT
    val style = TextStyle(
        color = headingColor,
        fontSize = headingSp.sp,
        lineHeight = (headingSp * lineMult).sp,
        fontWeight = headingWeight,
        fontStyle = headingStyle,
        fontFamily = FontFamily.SansSerif
    )
    val spanConfig = remember(monoFont, headingColor, headingWeight, headingStyle, isTool) {
        BookSpanRenderConfig(
            monoFont = monoFont,
            baseColor = headingColor,
            baseWeight = headingWeight,
            boldWeight = headingWeight,
            fontStyle = headingStyle,
            isProcess = isTool
        )
    }
    val annotated = remember(block.spans, palette, spanConfig) {
        spansToAnnotatedString(block.spans, palette, spanConfig)
    }
    if (isTool) {
        BookToolProcessWrapper(palette = palette) {
            BasicText(text = annotated, style = style, modifier = Modifier.fillMaxWidth())
        }
    } else {
        BasicText(text = annotated, style = style, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun BookProseBlockRow(block: BookBlock, fontSizeSp: Float, monoFont: FontFamily, palette: BookReaderPalette) {
    val model = remember(block, fontSizeSp, monoFont, palette) {
        resolveProseRenderModel(block, fontSizeSp, monoFont, palette)
    }
    val annotated = remember(model.displaySpans, palette, model.spanConfig) {
        spansToAnnotatedString(model.displaySpans, palette, model.spanConfig)
    }

    val renderContent: @Composable () -> Unit = {
        when (block) {
            is BookBlock.BulletItem -> BookBulletRow(
                block = block,
                annotated = annotated,
                style = model.textStyle,
                fontSizeSp = fontSizeSp,
                palette = palette
            )
            is BookBlock.Quote -> BookQuoteRow(
                block = block,
                annotated = annotated,
                style = model.textStyle,
                calloutKind = model.calloutKind,
                palette = palette
            )
            else -> if (model.isUserPrompt) {
                BookUserPromptRow(
                    annotated = annotated,
                    style = model.textStyle,
                    isProcess = model.isProcess,
                    palette = palette
                )
            } else {
                BasicText(text = annotated, style = model.textStyle, modifier = Modifier.fillMaxWidth())
            }
        }
    }

    when {
        model.showCalloutBar -> BookCalloutBarWrapper(
            calloutKind = model.calloutKind,
            palette = palette,
            content = renderContent
        )
        model.isProcess && block !is BookBlock.Quote -> BookToolProcessWrapper(
            palette = palette,
            content = renderContent
        )
        else -> Box(modifier = Modifier.fillMaxWidth()) {
            renderContent()
        }
    }
}

@Composable
private fun BookCalloutBarWrapper(
    calloutKind: BookCalloutKind,
    palette: BookReaderPalette,
    content: @Composable () -> Unit
) {
    val barColor = if (calloutKind == BookCalloutKind.ERROR) palette.errorAccent else palette.warningAccent
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
    ) {
        Box(
            modifier = Modifier
                .width(2.dp)
                .fillMaxHeight()
                .background(barColor)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Box(modifier = Modifier.weight(1f)) {
            content()
        }
    }
}

@Composable
private fun BookUserPromptRow(
    annotated: AnnotatedString,
    style: TextStyle,
    isProcess: Boolean,
    palette: BookReaderPalette
) {
    val barColor = when {
        isProcess -> palette.processInk
        palette.isEink -> palette.ink
        else -> palette.mutedInk
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
    ) {
        Box(
            modifier = Modifier
                .width(2.dp)
                .fillMaxHeight()
                .background(barColor)
        )
        Spacer(modifier = Modifier.width(10.dp))
        BasicText(
            text = annotated,
            style = style,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun BookBulletRow(
    block: BookBlock.BulletItem,
    annotated: AnnotatedString,
    style: TextStyle,
    fontSizeSp: Float,
    palette: BookReaderPalette
) {
    val isOrdered = block.marker.firstOrNull()?.isDigit() == true
    val isTool = block.isToolProcess
    val markerFontSp = if (isTool) resolveBookToolProcessFontSp(fontSizeSp) else fontSizeSp
    val markerLineMult = if (isTool) {
        BOOK_TOOL_PROCESS_LINE_HEIGHT_MULT
    } else {
        resolveBookBodyLineHeightMult(fontSizeSp)
    }
    val markerColor = if (isTool) palette.processInk else palette.secondaryInk
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        DisableSelection {
            BasicText(
                text = block.marker,
                style = TextStyle(
                    color = markerColor,
                    fontSize = markerFontSp.sp,
                    lineHeight = (markerFontSp * markerLineMult).sp,
                    fontWeight = FontWeight.Normal,
                    fontStyle = if (isTool) FontStyle.Italic else FontStyle.Normal,
                    fontFamily = FontFamily.SansSerif,
                    textAlign = if (isOrdered) TextAlign.End else TextAlign.Start
                ),
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.width(resolveBulletMarkerWidthDp(isOrdered, markerFontSp))
            )
        }
        if (isOrdered) {
            Spacer(modifier = Modifier.width(6.dp))
        }
        BasicText(
            text = annotated,
            style = style,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun BookQuoteRow(
    block: BookBlock.Quote,
    annotated: AnnotatedString,
    style: TextStyle,
    calloutKind: BookCalloutKind,
    palette: BookReaderPalette
) {
    val barColor = when {
        block.isToolProcess -> palette.processInk
        palette.isEink && !palette.kaleidoAccent -> palette.ink
        calloutKind == BookCalloutKind.ERROR -> palette.errorAccent
        calloutKind == BookCalloutKind.WARNING -> palette.warningAccent
        else -> palette.accent
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
    ) {
        Box(
            modifier = Modifier
                .width(2.dp)
                .fillMaxHeight()
                .background(barColor)
        )
        Spacer(modifier = Modifier.width(12.dp))
        BasicText(
            text = annotated,
            style = style,
            modifier = Modifier.weight(1f)
        )
    }
}
