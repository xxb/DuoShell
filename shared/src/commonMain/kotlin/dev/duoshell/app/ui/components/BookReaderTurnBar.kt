/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import dev.duoshell.app.ui.i18n.LocalAppStrings

@Composable
fun BookTurnSwitcherBar(
    turnCount: Int,
    selectedTurnIndex: Int,
    palette: BookReaderPalette,
    onSelectTurn: (Int) -> Unit
) {
    if (turnCount <= 1) return
    val strings = LocalAppStrings.current
    val iconColor = if (palette.isEink) palette.ink else palette.mutedInk
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.toolbarBackground)
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .defaultMinSize(minHeight = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        BookTurnStepArrowButton(
            pointingRight = false,
            enabled = selectedTurnIndex > 0,
            contentDescription = strings.overlays.readerPrevTurn,
            palette = palette,
            onClick = { onSelectTurn(resolveBookTurnStepIndex(selectedTurnIndex, -1, turnCount)) }
        )

        DisableSelection {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BookChatBubbleIcon(
                    color = iconColor,
                    modifier = Modifier.size(16.dp)
                )
                BookTurnDotTrack(
                    turnCount = turnCount,
                    selectedTurnIndex = selectedTurnIndex,
                    palette = palette,
                    onSelectTurn = onSelectTurn
                )
            }
        }

        BookTurnStepArrowButton(
            pointingRight = true,
            enabled = selectedTurnIndex < turnCount - 1,
            contentDescription = strings.overlays.readerNextTurn,
            palette = palette,
            onClick = { onSelectTurn(resolveBookTurnStepIndex(selectedTurnIndex, 1, turnCount)) }
        )
    }
}

/** Crisp monochrome vector chat bubble used to mark the turn pager without text clutter. */
@Composable
fun BookChatBubbleIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeWidth = 1.6.dp.toPx()
        val bubblePath = Path().apply {
            moveTo(0.24f * w, 0.14f * h)
            lineTo(0.76f * w, 0.14f * h)
            quadraticTo(0.90f * w, 0.14f * h, 0.90f * w, 0.28f * h)
            lineTo(0.90f * w, 0.56f * h)
            quadraticTo(0.90f * w, 0.70f * h, 0.76f * w, 0.70f * h)
            lineTo(0.38f * w, 0.70f * h)
            lineTo(0.16f * w, 0.86f * h)
            lineTo(0.20f * w, 0.68f * h)
            quadraticTo(0.10f * w, 0.65f * h, 0.10f * w, 0.54f * h)
            lineTo(0.10f * w, 0.28f * h)
            quadraticTo(0.10f * w, 0.14f * h, 0.24f * w, 0.14f * h)
            close()
        }
        drawPath(
            path = bubblePath,
            color = color,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawLine(
            color = color,
            start = Offset(0.30f * w, 0.35f * h),
            end = Offset(0.70f * w, 0.35f * h),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )
        drawLine(
            color = color,
            start = Offset(0.30f * w, 0.50f * h),
            end = Offset(0.58f * w, 0.50f * h),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )
    }
}

/** Crisp vector triangle arrow preventing platform emoji substitution or font baseline drift. */
@Composable
fun BookTurnArrowIcon(pointingRight: Boolean, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            if (pointingRight) {
                moveTo(0.24f * w, 0.14f * h)
                lineTo(0.80f * w, 0.50f * h)
                lineTo(0.24f * w, 0.86f * h)
            } else {
                moveTo(0.76f * w, 0.14f * h)
                lineTo(0.20f * w, 0.50f * h)
                lineTo(0.76f * w, 0.86f * h)
            }
            close()
        }
        drawPath(path = path, color = color)
    }
}

/** Crisp vertical triangle arrow for up/down page controls across E-Ink and OLED/LCD themes. */
@Composable
fun BookPageArrowIcon(pointingDown: Boolean, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            if (pointingDown) {
                moveTo(0.14f * w, 0.24f * h)
                lineTo(0.86f * w, 0.24f * h)
                lineTo(0.50f * w, 0.80f * h)
            } else {
                moveTo(0.14f * w, 0.76f * h)
                lineTo(0.86f * w, 0.76f * h)
                lineTo(0.50f * w, 0.20f * h)
            }
            close()
        }
        drawPath(path = path, color = color)
    }
}

@Composable
fun BookTurnDotTrack(
    turnCount: Int,
    selectedTurnIndex: Int,
    palette: BookReaderPalette,
    onSelectTurn: (Int) -> Unit,
    dotHitSize: DpSize = DpSize(36.dp, 48.dp)
) {
    val strings = LocalAppStrings.current
    val inactiveStrokeColor = if (palette.isEink) palette.ink else palette.mutedInk
    Row(
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (idx in 0 until turnCount) {
            val isSelected = idx == selectedTurnIndex
            val dotLabel = resolveBookTurnChipLabel(
                turnIndex = idx,
                turnCount = turnCount,
                overlays = strings.overlays,
                compact = false
            )
            Box(
                modifier = Modifier
                    .size(dotHitSize)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Tab,
                        onClick = { onSelectTurn(idx) }
                    )
                    .semantics {
                        contentDescription = dotLabel
                        selected = isSelected
                    },
                contentAlignment = Alignment.Center
            ) {
                if (isSelected) {
                    Box(
                        modifier = Modifier
                            .size(width = 22.dp, height = 8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(palette.activePillBg)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .border(width = 1.6.dp, color = inactiveStrokeColor, shape = CircleShape)
                    )
                }
            }
        }
    }
}

@Composable
private fun BookTurnStepArrowButton(
    pointingRight: Boolean,
    enabled: Boolean,
    contentDescription: String,
    palette: BookReaderPalette,
    onClick: () -> Unit
) {
    DisableSelection {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(6.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    enabled = enabled,
                    onClick = onClick
                )
                .semantics { this.contentDescription = contentDescription },
            contentAlignment = Alignment.Center
        ) {
            BookTurnArrowIcon(
                pointingRight = pointingRight,
                color = if (enabled) palette.ink else palette.disabledInk,
                modifier = Modifier.size(12.dp)
            )
        }
    }
}
