/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.ui.i18n.LocalAppStrings

private const val PROMPT_COLLAPSED_MAX_LINES = 3

internal class BookPromptExpandOverride(
    val expanded: Boolean,
    val onToggle: () -> Unit
)

@Composable
internal fun BookTurnPromptHeaderCard(
    item: BookViewportItem.PromptHeader,
    fontSizeSp: Float,
    monoFont: FontFamily,
    palette: BookReaderPalette,
    expandOverride: BookPromptExpandOverride? = null
) {
    val strings = LocalAppStrings.current
    var localExpanded by remember(item.promptText) { mutableStateOf(false) }
    val expanded = expandOverride?.expanded ?: localExpanded
    val toggleExpanded: () -> Unit = expandOverride?.onToggle ?: { localExpanded = !localExpanded }
    var hasOverflow by remember(item.promptText) { mutableStateOf(false) }
    val promptFontSp = (fontSizeSp * 0.90f).coerceIn(13f, 22f)
    val accentBar = if (palette.isEink) palette.ink else palette.accent
    val cardColor = if (palette.isEink) Color(0xFFF6F6F6) else palette.surface
    val spanConfig = remember(monoFont, palette) {
        BookSpanRenderConfig(
            monoFont = monoFont,
            baseColor = palette.secondaryInk,
            baseWeight = FontWeight.Medium,
            boldWeight = FontWeight.Bold,
            fontStyle = FontStyle.Normal,
            isProcess = false
        )
    }
    val annotated = remember(item.spans, palette, spanConfig) {
        spansToAnnotatedString(item.spans, palette, spanConfig)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp),
        shape = RoundedCornerShape(6.dp),
        color = cardColor,
        border = BorderStroke(if (palette.isEink) 1.dp else 0.5.dp, palette.border)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(accentBar)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                BasicText(
                    text = annotated,
                    style = TextStyle(
                        color = palette.secondaryInk,
                        fontSize = promptFontSp.sp,
                        lineHeight = (promptFontSp * 1.48f).sp,
                        fontWeight = FontWeight.Medium,
                        fontFamily = FontFamily.SansSerif
                    ),
                    maxLines = if (expanded) Int.MAX_VALUE else PROMPT_COLLAPSED_MAX_LINES,
                    overflow = TextOverflow.Ellipsis,
                    onTextLayout = { layout ->
                        if (!expanded && layout.hasVisualOverflow) {
                            hasOverflow = true
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                if (hasOverflow || expanded) {
                    DisableSelection {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (expanded) {
                                "▴ ${strings.overlays.readerPromptCollapse}"
                            } else {
                                "▾ ${strings.overlays.readerPromptExpand}"
                            },
                            color = palette.mutedInk,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = toggleExpanded
                                )
                                .padding(vertical = 2.dp, horizontal = 2.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun BookTurnProgressToggleRow(
    item: BookViewportItem.ProgressToggle,
    palette: BookReaderPalette,
    onToggle: () -> Unit
) {
    val strings = LocalAppStrings.current
    val label = if (item.expanded) {
        "▾ ${strings.overlays.readerCollapseProgressPrefix}${item.segmentCount}${strings.overlays.readerProgressCountSuffix}"
    } else {
        "▸ ${strings.overlays.readerExpandProgressPrefix}${item.segmentCount}${strings.overlays.readerProgressCountSuffix}"
    }
    DisableSelection {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp)
                .defaultMinSize(minHeight = 44.dp)
                .clip(RoundedCornerShape(6.dp))
                .clickable(onClick = onToggle),
            shape = RoundedCornerShape(6.dp),
            color = if (item.expanded) Color.Transparent else palette.surface,
            border = BorderStroke(1.dp, palette.border)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    color = palette.secondaryInk,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
internal fun BookTurnProgressBlockWrapper(palette: BookReaderPalette, content: @Composable () -> Unit) {
    val barColor = if (palette.isEink) palette.border else palette.divider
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
                .background(barColor)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Box(modifier = Modifier.weight(1f)) {
            content()
        }
    }
}

@Composable
internal fun BookTurnNoBodyCard(hasRawProcess: Boolean, palette: BookReaderPalette, onShowRaw: () -> Unit) {
    val strings = LocalAppStrings.current
    DisableSelection {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = strings.overlays.readerTurnNoBodyYet,
                color = palette.mutedInk,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium
            )
            if (hasRawProcess) {
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 44.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onShowRaw),
                    shape = RoundedCornerShape(6.dp),
                    color = palette.activePillBg
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = strings.overlays.readerShowProcess,
                            color = palette.activePillText,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}
