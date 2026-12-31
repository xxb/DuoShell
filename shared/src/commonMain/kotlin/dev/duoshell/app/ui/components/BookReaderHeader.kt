/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import dev.duoshell.app.ui.i18n.LocalAppStrings
import kotlin.math.roundToInt

@Composable
fun BookReaderHeader(state: BookHeaderUiState, callbacks: BookHeaderCallbacks) {
    val strings = LocalAppStrings.current
    val palette = state.palette
    val displayTitle = resolveBookReaderDisplayTitle(state.document.title, strings.overlays.readerDefaultTitle)
    var moreMenuOpen by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val popupOffsetY = remember(density) { with(density) { 48.dp.roundToPx() } }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .background(palette.toolbarBackground)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = displayTitle,
            color = palette.ink,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp)
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (state.dualScreenSpanAvailable) {
                BookSpanTogglePill(
                    spanEnabled = state.dualScreenSpanEnabled,
                    palette = palette,
                    onClick = callbacks.onToggleDualScreenSpan
                )
            }
            if (state.document.hasProcessBlocks || state.hideProcess) {
                BookCompactRawSegmentedControl(
                    hideProcess = state.hideProcess,
                    palette = palette,
                    onToggleHideProcess = callbacks.onToggleHideProcess
                )
            }
            BookTextActionButton(
                label = "↻",
                palette = palette,
                onClick = callbacks.onRefresh,
                modifier = Modifier.size(48.dp),
                style = BookActionButtonStyle(
                    enabled = !state.isRefreshing,
                    horizontalPad = 0.dp,
                    contentDescription = if (state.isRefreshing) {
                        strings.overlays.readerRefreshing
                    } else {
                        strings.overlays.readerRefresh
                    }
                )
            )
            Box {
                BookTextActionButton(
                    label = "⋯",
                    palette = palette,
                    onClick = { moreMenuOpen = !moreMenuOpen },
                    modifier = Modifier.size(48.dp),
                    style = BookActionButtonStyle(
                        horizontalPad = 0.dp,
                        contentDescription = strings.overlays.readerMoreSettings
                    )
                )
                if (moreMenuOpen) {
                    Popup(
                        alignment = Alignment.TopEnd,
                        offset = IntOffset(0, popupOffsetY),
                        onDismissRequest = { moreMenuOpen = false },
                        properties = PopupProperties(focusable = true)
                    ) {
                        BookReaderMorePopupPanel(
                            state = state,
                            callbacks = callbacks,
                            onClosePopup = { moreMenuOpen = false }
                        )
                    }
                }
            }
            BookTextActionButton(
                label = "✕",
                palette = palette,
                onClick = callbacks.onDismiss,
                modifier = Modifier.size(48.dp),
                style = BookActionButtonStyle(
                    horizontalPad = 0.dp,
                    contentDescription = strings.common.close
                )
            )
        }
    }
}

@Composable
fun BookSpanTogglePill(
    spanEnabled: Boolean,
    palette: BookReaderPalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val label = if (spanEnabled) strings.overlays.readerSpanDualScreen else strings.overlays.readerSingleScreen
    val bgColor = if (spanEnabled) palette.activePillBg else Color.Transparent
    val fgColor = if (spanEnabled) palette.activePillText else palette.ink
    val border = if (spanEnabled) null else BorderStroke(1.dp, if (palette.isEink) palette.ink else palette.border)
    Box(
        modifier = modifier
            .padding(end = 4.dp)
            .defaultMinSize(minHeight = 48.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.height(32.dp),
            shape = RoundedCornerShape(6.dp),
            color = bgColor,
            border = border
        ) {
            Box(
                modifier = Modifier.padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    color = fgColor,
                    fontSize = 12.sp,
                    fontWeight = if (spanEnabled) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
fun BookCompactRawSegmentedControl(hideProcess: Boolean, palette: BookReaderPalette, onToggleHideProcess: () -> Unit) {
    val strings = LocalAppStrings.current
    val borderColor = if (palette.isEink) palette.ink else palette.border
    val leftShape = RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp)
    val rightShape = RoundedCornerShape(topEnd = 6.dp, bottomEnd = 6.dp)

    Row(
        modifier = Modifier
            .padding(end = 2.dp)
            .defaultMinSize(minHeight = 48.dp)
            .drawWithContent {
                drawContent()
                val capsuleHeight = 32.dp.toPx()
                val top = (size.height - capsuleHeight) / 2f
                val strokePx = 1.dp.toPx()
                val radius = 6.dp.toPx()
                drawRoundRect(
                    color = borderColor,
                    topLeft = Offset(strokePx / 2f, top + strokePx / 2f),
                    size = Size(size.width - strokePx, capsuleHeight - strokePx),
                    cornerRadius = CornerRadius(radius, radius),
                    style = Stroke(width = strokePx)
                )
            },
        verticalAlignment = Alignment.CenterVertically
    ) {
        BookSegmentHalf(
            label = strings.overlays.readerCompactLabel,
            active = hideProcess,
            shape = leftShape,
            palette = palette,
            onClick = { if (!hideProcess) onToggleHideProcess() }
        )
        BookSegmentHalf(
            label = strings.overlays.readerRawLabel,
            active = !hideProcess,
            shape = rightShape,
            palette = palette,
            onClick = { if (hideProcess) onToggleHideProcess() }
        )
    }
}

@Composable
private fun BookSegmentHalf(
    label: String,
    active: Boolean,
    shape: RoundedCornerShape,
    palette: BookReaderPalette,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .defaultMinSize(minHeight = 48.dp)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .height(32.dp)
                .clip(shape)
                .background(if (active) palette.activePillBg else Color.Transparent)
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = if (active) palette.activePillText else palette.ink,
                fontSize = 12.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun BookReaderMorePopupPanel(
    state: BookHeaderUiState,
    callbacks: BookHeaderCallbacks,
    onClosePopup: () -> Unit
) {
    val strings = LocalAppStrings.current
    val palette = state.palette
    val popupBorder = if (palette.isEink) palette.ink else palette.border
    val displaySource = resolveBookSourceDisplayLabel(state.document.sourceLabel, strings)
        .ifBlank { strings.common.none }

    Surface(
        modifier = Modifier.width(248.dp),
        shape = RoundedCornerShape(8.dp),
        color = palette.background,
        border = BorderStroke(1.dp, popupBorder),
        shadowElevation = if (palette.isEink) 0.dp else 6.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .padding(start = 14.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.overlays.readerFontSizeLabel,
                    color = palette.ink,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
                BookTextActionButton(
                    label = "A−",
                    palette = palette,
                    onClick = callbacks.onDecreaseFont,
                    modifier = Modifier.size(48.dp),
                    style = BookActionButtonStyle(
                        enabled = state.fontSizeSp > BOOK_READER_MIN_FONT_SP,
                        horizontalPad = 0.dp
                    )
                )
                Text(
                    text = "${state.fontSizeSp.roundToInt()}",
                    color = palette.ink,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                BookTextActionButton(
                    label = "A+",
                    palette = palette,
                    onClick = callbacks.onIncreaseFont,
                    modifier = Modifier.size(48.dp),
                    style = BookActionButtonStyle(
                        enabled = state.fontSizeSp < BOOK_READER_MAX_FONT_SP,
                        horizontalPad = 0.dp
                    )
                )
            }

            BookPopupMenuRow(
                label = if (state.isPerTurnMode) {
                    strings.overlays.readerCopyTurn
                } else {
                    strings.overlays.readerCopyAll
                },
                trailingText = null,
                trailingColor = palette.mutedInk,
                palette = palette,
                onClick = {
                    callbacks.onCopy()
                    onClosePopup()
                }
            )

            if (state.kaleidoToggleVisible) {
                BookPopupMenuRow(
                    label = strings.overlays.readerKaleidoLabel,
                    trailingText = if (state.kaleidoAccent) {
                        strings.overlays.readerToggleOn
                    } else {
                        strings.overlays.readerToggleOff
                    },
                    trailingColor = if (state.kaleidoAccent) BookKaleidoColors.Vermilion else palette.mutedInk,
                    palette = palette,
                    onClick = callbacks.onToggleKaleidoAccent
                )
            }

            HorizontalDivider(thickness = if (palette.isEink) 1.dp else 0.5.dp, color = palette.divider)
            Text(
                text = "${strings.overlays.readerSourcePrefix}$displaySource",
                color = palette.mutedInk,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            )
        }
    }
}

@Composable
private fun BookPopupMenuRow(
    label: String,
    trailingText: String?,
    trailingColor: Color,
    palette: BookReaderPalette,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val (bgColor, fgColor) = resolvePressedActionColors(
        pressed = isPressed,
        enabled = true,
        normalFg = palette.ink,
        palette = palette
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .background(bgColor)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = fgColor,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )
        if (trailingText != null) {
            Text(
                text = trailingText,
                color = if (isPressed && palette.isEink) fgColor else trailingColor,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
