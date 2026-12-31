/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.ui.i18n.LocalAppStrings

@Composable
fun BookReaderFooter(state: BookFooterUiState, callbacks: BookFooterCallbacks) {
    val strings = LocalAppStrings.current
    val palette = state.palette
    val progress = state.progress
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.toolbarBackground)
    ) {
        val isCompact = maxWidth < BOOK_COMPACT_FOOTER_DP.dp
        val buttonPadH = if (isCompact) 8.dp else 10.dp
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .padding(horizontal = if (isCompact) 4.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically
            ) {
                BookTextActionButton(
                    label = if (isCompact) "⤒" else strings.overlays.readerTopLabel,
                    palette = palette,
                    onClick = callbacks.onJumpTop,
                    style = BookActionButtonStyle(
                        enabled = progress.canScrollBackward,
                        horizontalPad = buttonPadH,
                        contentDescription = strings.overlays.readerTopLabel
                    )
                )
            }

            Box(
                modifier = Modifier.padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                BookFooterCenterStatus(
                    percent = progress.percent,
                    selectionCopyAvailable = state.selectionCopyAvailable,
                    copyFlashKind = state.copyFlashKind,
                    palette = palette,
                    onCopySelectionNow = callbacks.onCopySelectionNow
                )
            }

            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                BookTextActionButton(
                    label = if (isCompact) "⤓" else strings.overlays.readerJumpLatest,
                    palette = palette,
                    onClick = callbacks.onJumpLatest,
                    style = BookActionButtonStyle(
                        enabled = state.canJumpLatest,
                        textColor = if (palette.isEink) palette.ink else palette.accent,
                        fontWeight = if (palette.isEink && state.canJumpLatest) FontWeight.Bold else FontWeight.Medium,
                        horizontalPad = buttonPadH,
                        contentDescription = strings.overlays.readerJumpLatest
                    )
                )
            }
        }
    }
}

@Composable
private fun BookFooterCenterStatus(
    percent: Int,
    selectionCopyAvailable: Boolean,
    copyFlashKind: BookCopyFlashKind?,
    palette: BookReaderPalette,
    onCopySelectionNow: () -> Unit
) {
    val strings = LocalAppStrings.current
    if (selectionCopyAvailable) {
        val latestOnCopySelectionNow by rememberUpdatedState(onCopySelectionNow)
        Box(
            modifier = Modifier
                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    onClick(label = strings.overlays.readerCopySelection) {
                        latestOnCopySelectionNow()
                        true
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { latestOnCopySelectionNow() })
                },
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .height(30.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(palette.activePillBg)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = strings.overlays.readerCopySelection,
                    color = palette.activePillText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    } else {
        val (text, color, weight) = when (copyFlashKind) {
            BookCopyFlashKind.SELECTION -> Triple(
                strings.overlays.readerSelectionCopied,
                palette.accent,
                FontWeight.SemiBold
            )
            BookCopyFlashKind.ALL -> Triple(
                strings.overlays.readerCopied,
                palette.accent,
                FontWeight.SemiBold
            )
            null -> Triple(
                "$percent%",
                palette.mutedInk,
                FontWeight.Normal
            )
        }
        Text(
            text = text,
            color = color,
            fontSize = 13.sp,
            fontWeight = weight,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip
        )
    }
}

internal fun resolvePressedActionColors(
    pressed: Boolean,
    enabled: Boolean,
    normalFg: Color,
    palette: BookReaderPalette
): Pair<Color, Color> {
    val activePressed = pressed && enabled
    val bgColor = when {
        activePressed && palette.isEink -> palette.activePillBg
        activePressed -> palette.surface
        else -> Color.Transparent
    }
    val fgColor = when {
        !enabled -> palette.disabledInk
        activePressed && palette.isEink -> palette.activePillText
        else -> normalFg
    }
    return bgColor to fgColor
}

@Composable
fun BookTextActionButton(
    label: String,
    palette: BookReaderPalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: BookActionButtonStyle = BookActionButtonStyle()
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val (bgColor, fgColor) = resolvePressedActionColors(
        pressed = isPressed,
        enabled = style.enabled,
        normalFg = style.textColor ?: palette.ink,
        palette = palette
    )
    val semanticsModifier = if (style.contentDescription != null) {
        Modifier.semantics { contentDescription = style.contentDescription }
    } else {
        Modifier
    }
    Box(
        modifier = modifier
            .then(semanticsModifier)
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(bgColor)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = style.enabled,
                onClick = onClick
            )
            .padding(horizontal = style.horizontalPad),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = fgColor,
            fontSize = 14.sp,
            fontWeight = style.fontWeight,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
fun BookEmptyState(hasProcessBlocks: Boolean, palette: BookReaderPalette, onShowProcess: () -> Unit) {
    val strings = LocalAppStrings.current
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = if (hasProcessBlocks) {
                strings.overlays.readerEmptyHiddenProcess
            } else {
                strings.overlays.readerEmptyNoText
            },
            color = palette.mutedInk,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium
        )
        if (hasProcessBlocks) {
            Spacer(modifier = Modifier.height(14.dp))
            Surface(
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onShowProcess),
                shape = RoundedCornerShape(6.dp),
                color = palette.activePillBg
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = strings.overlays.readerShowProcess,
                        color = palette.activePillText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}
