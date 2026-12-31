/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.deck.T9SymbolCategory
import dev.duoshell.app.feedback.LocalBandInstrumentConfig
import dev.duoshell.app.feedback.LocalKeySoundStyle
import dev.duoshell.app.ui.DeckKeyGridBindings
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity

@Composable
fun BoundT9SymbolPanel(
    activeCategory: T9SymbolCategory,
    heightDp: Float?,
    gridBindings: DeckKeyGridBindings,
    modifier: Modifier = Modifier
) {
    val sizedModifier = modifier
        .fillMaxWidth()
        .let { if (heightDp != null) it.height(heightDp.dp) else it }
        .padding(horizontal = 4.dp, vertical = 4.dp)
    CompositionLocalProvider(
        LocalKeySoundStyle provides gridBindings.soundStyle,
        LocalBandInstrumentConfig provides gridBindings.bandConfig
    ) {
        T9SymbolPanel(
            activeCategory = activeCategory,
            bindings = gridBindings,
            modifier = sizedModifier
        )
    }
}

@Composable
fun T9SymbolPanel(activeCategory: T9SymbolCategory, bindings: DeckKeyGridBindings, modifier: Modifier = Modifier) {
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val palette = remember(visualTheme, intensity) {
        resolveT9SymbolPanelPalette(visualTheme = visualTheme, neonGlassIntensity = intensity)
    }
    val host = remember(palette, visualTheme, intensity, bindings) {
        T9SymbolPanelThemeHost(
            palette = palette,
            visualTheme = visualTheme,
            intensity = intensity,
            bindings = bindings
        )
    }
    val strings = LocalAppStrings.current
    val backSpec = remember(strings.deck.keyBack) {
        KeySpec(label = strings.deck.keyBack, action = "CLOSE_T9_SUBPANEL", style = "layer", weight = 1.0f)
    }
    val numberSpec = remember {
        KeySpec(label = "123", action = "OPEN_T9_NUMBER_PANEL", style = "layer", weight = 0.75f)
    }
    val spaceSpec = remember {
        KeySpec(label = "␣", action = "SPACE", style = "space", repeatable = true, weight = 1.50f)
    }
    val backspaceSpec = remember {
        KeySpec(label = "⌫", action = "BACKSPACE", style = "function", repeatable = true, weight = 1.75f)
    }

    var englishUppercase by remember { mutableStateOf(false) }

    BoxWithConstraints(modifier = modifier) {
        val bottomBarHeight = (maxHeight * 0.22f).coerceIn(38.dp, 50.dp)
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                T9SymbolCategoryRail(
                    activeCategory = activeCategory,
                    host = host,
                    modifier = Modifier
                        .width(74.dp)
                        .fillMaxHeight()
                )

                T9SymbolCellGrid(
                    category = activeCategory,
                    englishUppercase = englishUppercase,
                    host = host,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
            }

            T9PanelBottomBar(
                showShiftToggle = activeCategory == T9SymbolCategory.ENGLISH,
                englishUppercase = englishUppercase,
                onToggleShift = { englishUppercase = !englishUppercase },
                backSpec = backSpec,
                numberSpec = numberSpec,
                spaceSpec = spaceSpec,
                backspaceSpec = backspaceSpec,
                host = host,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(bottomBarHeight)
            )
        }
    }
}
