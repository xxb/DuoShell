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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.duoshell.app.ui.i18n.LocalAppStrings

fun shouldShowFloatingPageControls(canScrollBackward: Boolean, canScrollForward: Boolean): Boolean =
    canScrollBackward || canScrollForward

data class BookFloatingPagePillColors(
    val containerBg: Color,
    val pressedBg: Color,
    val borderColor: Color,
    val dividerColor: Color,
    val enabledIconColor: Color,
    val pressedIconColor: Color,
    val disabledIconColor: Color
)

fun resolveBookFloatingPagePillColors(palette: BookReaderPalette): BookFloatingPagePillColors = if (palette.isEink) {
    BookFloatingPagePillColors(
        containerBg = palette.background,
        pressedBg = palette.activePillBg,
        borderColor = palette.border,
        dividerColor = palette.divider,
        enabledIconColor = palette.ink,
        pressedIconColor = palette.activePillText,
        disabledIconColor = palette.disabledInk
    )
} else {
    BookFloatingPagePillColors(
        containerBg = palette.surface.copy(alpha = 0.62f),
        pressedBg = palette.surface.copy(alpha = 0.86f),
        borderColor = palette.border.copy(alpha = 0.55f),
        dividerColor = palette.divider.copy(alpha = 0.45f),
        enabledIconColor = palette.ink.copy(alpha = 0.78f),
        pressedIconColor = palette.ink,
        disabledIconColor = palette.disabledInk.copy(alpha = 0.38f)
    )
}

data class BookFloatingPageControlsState(
    val canScrollBackward: Boolean,
    val canScrollForward: Boolean,
    val palette: BookReaderPalette,
    val onPrevPage: () -> Unit,
    val onNextPage: () -> Unit
)

/** Mirrored bottom-corner ▲/▼ paging pills that auto-hide on non-scrollable turns. */
@Composable
fun BookFloatingPageArrowsOverlay(state: BookFloatingPageControlsState, modifier: Modifier = Modifier) {
    if (!shouldShowFloatingPageControls(state.canScrollBackward, state.canScrollForward)) return
    val colors = remember(state.palette) { resolveBookFloatingPagePillColors(state.palette) }
    Box(modifier = modifier.fillMaxSize()) {
        BookFloatingPagePill(
            state = state,
            colors = colors,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 8.dp, bottom = 12.dp)
        )
        BookFloatingPagePill(
            state = state,
            colors = colors,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 8.dp, bottom = 12.dp)
        )
    }
}

@Composable
private fun BookFloatingPagePill(
    state: BookFloatingPageControlsState,
    colors: BookFloatingPagePillColors,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val palette = state.palette
    val borderWidth = if (palette.isEink) 1.dp else 0.75.dp
    val dividerThickness = if (palette.isEink) 1.dp else 0.5.dp
    DisableSelection {
        Surface(
            modifier = modifier,
            shape = RoundedCornerShape(12.dp),
            color = colors.containerBg,
            border = BorderStroke(borderWidth, colors.borderColor),
            shadowElevation = 0.dp
        ) {
            Column(modifier = Modifier.width(44.dp)) {
                BookFloatingPageHalfButton(
                    pointingDown = false,
                    enabled = state.canScrollBackward,
                    contentDescription = strings.overlays.readerPrevPage,
                    colors = colors,
                    onClick = state.onPrevPage
                )
                HorizontalDivider(thickness = dividerThickness, color = colors.dividerColor)
                BookFloatingPageHalfButton(
                    pointingDown = true,
                    enabled = state.canScrollForward,
                    contentDescription = strings.overlays.readerNextPage,
                    colors = colors,
                    onClick = state.onNextPage
                )
            }
        }
    }
}

@Composable
private fun BookFloatingPageHalfButton(
    pointingDown: Boolean,
    enabled: Boolean,
    contentDescription: String,
    colors: BookFloatingPagePillColors,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val activePressed = isPressed && enabled
    val bgColor = if (activePressed) colors.pressedBg else Color.Transparent
    val iconColor = when {
        !enabled -> colors.disabledIconColor
        activePressed -> colors.pressedIconColor
        else -> colors.enabledIconColor
    }
    Box(
        modifier = Modifier
            .size(width = 44.dp, height = 46.dp)
            .background(bgColor)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick
            )
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center
    ) {
        BookPageArrowIcon(
            pointingDown = pointingDown,
            color = iconColor,
            modifier = Modifier.size(13.dp)
        )
    }
}
