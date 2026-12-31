/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.ParchmentColors
import dev.duoshell.app.ui.theme.themeSurfaceTokens

/**
 * Lockable vertical splitter between Left/Right Deck and Center Terminal.
 * When `unlocked == false`: renders an inert 1.dp hairline immune to accidental thumb touches.
 * When `unlocked == true`: expands into a tactile 12.dp drag rail dispatching live dp deltas.
 */
@Composable
fun VerticalDeckSplitter(unlocked: Boolean, onDragDeltaDp: (Float) -> Unit, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val visualTheme = LocalDeckVisualTheme.current
    val tokens = themeSurfaceTokens(visualTheme)
    val currentOnDrag by rememberUpdatedState(onDragDeltaDp)
    if (!unlocked) {
        Box(
            modifier = modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(tokens.splitterLocked)
        )
    } else {
        val activeColor = tokens.splitterUnlocked
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier
                .width(12.dp)
                .fillMaxHeight()
                .background(tokens.voidBg)
                .pointerInput(density) {
                    detectHorizontalDragGestures { change, dragAmountPx ->
                        change.consume()
                        val deltaDp = dragAmountPx / density.density
                        currentOnDrag(deltaDp)
                    }
                }
        ) {
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .fillMaxHeight()
                    .background(activeColor.copy(alpha = 0.45f))
            )
            Box(
                modifier = Modifier
                    .size(width = 6.dp, height = 56.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(activeColor)
            )
        }
    }
}

/**
 * Lockable horizontal splitter between Upper Auxiliary Zone and Lower Thumb Matrix.
 */
@Composable
fun HorizontalZoneSplitter(unlocked: Boolean, onDragDeltaDp: (Float) -> Unit, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val visualTheme = LocalDeckVisualTheme.current
    val tokens = themeSurfaceTokens(visualTheme)
    val currentOnDrag by rememberUpdatedState(onDragDeltaDp)
    if (!unlocked) {
        val hairlineColor = when (visualTheme) {
            DeckVisualTheme.NEON_LIQUID_GLASS -> NeonGlassColors.NeonPinkSoft.copy(alpha = 0.14f)
            DeckVisualTheme.CLASSIC_CHARCOAL -> CyberColors.SplitterLocked
            DeckVisualTheme.PAPER_PARCHMENT -> ParchmentColors.SplitterLocked
            DeckVisualTheme.EINK_MONOCHROME -> EinkMonochromeColors.PureBlack
        }
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(hairlineColor)
        )
    } else {
        val activeColor = when (visualTheme) {
            DeckVisualTheme.NEON_LIQUID_GLASS -> NeonGlassColors.NeonPink
            DeckVisualTheme.CLASSIC_CHARCOAL -> CyberColors.CyberAmber
            DeckVisualTheme.PAPER_PARCHMENT -> ParchmentColors.ImeAccent
            DeckVisualTheme.EINK_MONOCHROME -> EinkMonochromeColors.PureBlack
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier
                .fillMaxWidth()
                .height(12.dp)
                .background(tokens.voidBg)
                .pointerInput(density) {
                    detectVerticalDragGestures { change, dragAmountPx ->
                        change.consume()
                        val deltaDp = dragAmountPx / density.density
                        currentOnDrag(deltaDp)
                    }
                }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(activeColor.copy(alpha = 0.5f))
            )
            Box(
                modifier = Modifier
                    .size(width = 48.dp, height = 5.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(activeColor)
            )
        }
    }
}
