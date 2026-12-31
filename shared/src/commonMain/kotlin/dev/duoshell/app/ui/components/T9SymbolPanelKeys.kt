/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.deck.T9SymbolCategory
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.isEink
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val SYMBOL_GRID_COLUMNS = 4
private const val REPEAT_INITIAL_DELAY_MS = 310L
private const val REPEAT_INTERVAL_MS = 46L

@Suppress("LongParameterList")
@Composable
internal fun T9PanelBottomBar(
    showShiftToggle: Boolean,
    englishUppercase: Boolean,
    onToggleShift: () -> Unit,
    backSpec: KeySpec,
    numberSpec: KeySpec,
    spaceSpec: KeySpec,
    backspaceSpec: KeySpec,
    host: T9SymbolPanelThemeHost,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        T9PanelControlKey(
            spec = backSpec,
            isBackAccent = true,
            host = host,
            modifier = Modifier
                .weight(if (showShiftToggle) 0.95f else backSpec.weight)
                .fillMaxHeight()
        )
        if (showShiftToggle) {
            T9PanelShiftToggleKey(
                uppercase = englishUppercase,
                onToggle = onToggleShift,
                host = host,
                modifier = Modifier
                    .weight(0.85f)
                    .fillMaxHeight()
            )
        }
        T9PanelControlKey(
            spec = numberSpec,
            isBackAccent = false,
            host = host,
            modifier = Modifier
                .weight(numberSpec.weight)
                .fillMaxHeight()
        )
        T9PanelControlKey(
            spec = spaceSpec,
            isBackAccent = false,
            host = host,
            modifier = Modifier
                .weight(if (showShiftToggle) 1.25f else spaceSpec.weight)
                .fillMaxHeight()
        )
        T9PanelControlKey(
            spec = backspaceSpec,
            isBackAccent = false,
            host = host,
            modifier = Modifier
                .weight(if (showShiftToggle) 1.20f else backspaceSpec.weight)
                .fillMaxHeight()
        )
    }
}

@Composable
internal fun T9PanelShiftToggleKey(
    uppercase: Boolean,
    onToggle: () -> Unit,
    host: T9SymbolPanelThemeHost,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed = rememberEinkHeldPressedState(
        interactionSource = interactionSource,
        isEinkTheme = host.visualTheme.isEink
    )
    val colors = resolveShiftButtonColors(host.palette, uppercase = uppercase, isPressed = isPressed)
    val corner = if (host.visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS) 8.dp else 6.dp

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(corner))
            .liquidGlassPanel(
                visualTheme = host.visualTheme,
                intensity = host.intensity,
                cornerRadius = corner,
                classicFill = colors.fill,
                classicBorder = colors.border,
                glassFill = colors.fill,
                topLeftRim = colors.border,
                bottomRightRim = colors.border,
                topSheenAlpha = if (isPressed || uppercase) 0.30f else 0.12f
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    val b = host.bindings
                    b.feedbackController.onFlickOrSelect(
                        hapticEnabled = b.hapticEnabled,
                        hapticStrength = b.hapticStrength,
                        soundEnabled = b.soundEnabled,
                        soundVolume = b.soundVolume,
                        soundStyle = b.soundStyle,
                        spec = KeySpec(label = "⇧", action = "MOD_SHIFT", style = "modifier"),
                        bandConfig = b.bandConfig
                    )
                    b.onStrikeContact()
                    onToggle()
                }
            )
    ) {
        Text(
            text = "⇧",
            color = colors.textColor,
            fontSize = 17.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip
        )
    }
}

@Composable
internal fun T9SymbolCategoryRail(
    activeCategory: T9SymbolCategory,
    host: T9SymbolPanelThemeHost,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val railScroll = rememberScrollState()
    val palette = host.palette
    val corner = if (host.visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS) 8.dp else 6.dp
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(corner))
            .background(palette.containerFill)
            .border(1.dp, palette.containerBorder, RoundedCornerShape(corner))
            .verticalScroll(railScroll)
            .padding(3.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        for (cat in T9SymbolCategory.entries) {
            val selected = cat == activeCategory
            val catLabel = strings.t9CategoryLabel(cat)
            val fill = if (selected) palette.categoryActiveFill else palette.categoryIdleFill
            val border = if (selected) palette.categoryActiveBorder else palette.categoryIdleBorder
            val textColor = if (selected) palette.categoryActiveText else palette.categoryIdleText
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(30.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .liquidGlassPanel(
                        visualTheme = host.visualTheme,
                        intensity = host.intensity,
                        cornerRadius = 6.dp,
                        classicFill = fill,
                        classicBorder = border,
                        glassFill = fill,
                        topLeftRim = border,
                        bottomRightRim = border,
                        topSheenAlpha = if (selected) 0.24f else 0.08f
                    )
                    .clickable {
                        val b = host.bindings
                        b.feedbackController.onFlickOrSelect(
                            hapticEnabled = b.hapticEnabled,
                            hapticStrength = b.hapticStrength,
                            soundEnabled = b.soundEnabled,
                            soundVolume = b.soundVolume,
                            soundStyle = b.soundStyle,
                            spec = KeySpec(label = catLabel, action = "CLOSE_T9_SUBPANEL", style = "layer"),
                            bandConfig = b.bandConfig
                        )
                        b.onStrikeContact()
                        b.onSelectT9SymbolCategory(cat)
                    }
                    .padding(horizontal = 4.dp)
            ) {
                Text(
                    text = catLabel,
                    color = textColor,
                    fontSize = 11.sp,
                    lineHeight = 13.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    fontFamily = LocalCyberMonoFont.current,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
internal fun T9SymbolCellGrid(
    category: T9SymbolCategory,
    englishUppercase: Boolean,
    host: T9SymbolPanelThemeHost,
    modifier: Modifier = Modifier
) {
    val gridScroll = rememberScrollState()
    LaunchedEffect(category) {
        gridScroll.scrollTo(0)
    }
    val symbols = remember(category, englishUppercase) {
        resolveT9CategorySymbols(category = category, englishUppercase = englishUppercase)
    }
    val chunkedRows = remember(symbols) {
        symbols.chunked(SYMBOL_GRID_COLUMNS)
    }
    val palette = host.palette
    val corner = if (host.visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS) 8.dp else 6.dp
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(corner))
            .background(palette.containerFill)
            .border(1.dp, palette.containerBorder, RoundedCornerShape(corner))
            .verticalScroll(gridScroll)
            .padding(2.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        for (rowSymbols in chunkedRows) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                for (sym in rowSymbols) {
                    T9SymbolCellButton(
                        symbol = sym,
                        host = host,
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                    )
                }
                val remainder = SYMBOL_GRID_COLUMNS - rowSymbols.size
                repeat(remainder) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
internal fun T9SymbolCellButton(symbol: String, host: T9SymbolPanelThemeHost, modifier: Modifier = Modifier) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed = rememberEinkHeldPressedState(
        interactionSource = interactionSource,
        isEinkTheme = host.visualTheme.isEink
    )
    val spec = remember(symbol) {
        buildT9PanelSymbolKeySpec(symbol)
    }
    val palette = host.palette
    val fill = if (isPressed) palette.symbolPressedFill else palette.symbolIdleFill
    val topRim = if (isPressed) palette.symbolPressedBorder else palette.symbolIdleBorder
    val botRim = if (isPressed) palette.symbolPressedBorder else palette.symbolIdleBottomBorder
    val textColor = if (isPressed) palette.symbolPressedText else palette.symbolIdleText
    val corner = if (host.visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS) 7.dp else 6.dp

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    dispatchPanelKeyPress(host.bindings, spec)
                    host.bindings.onKeyUp(spec, false)
                }
            )
            .padding(2.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(corner))
                .liquidGlassPanel(
                    visualTheme = host.visualTheme,
                    intensity = host.intensity,
                    cornerRadius = corner,
                    classicFill = fill,
                    classicBorder = topRim,
                    glassFill = fill,
                    topLeftRim = topRim,
                    bottomRightRim = botRim,
                    topSheenAlpha = if (isPressed) 0.28f else 0.10f
                )
        ) {
            Text(
                text = symbol,
                color = textColor,
                fontSize = if (symbol.length >= 2) 13.5.sp else 16.5.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = LocalCyberMonoFont.current,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun T9PanelControlKey(
    spec: KeySpec,
    isBackAccent: Boolean,
    host: T9SymbolPanelThemeHost,
    modifier: Modifier = Modifier
) {
    if (!spec.repeatable) {
        T9PanelTapControlKey(
            spec = spec,
            isBackAccent = isBackAccent,
            host = host,
            modifier = modifier
        )
    } else {
        T9PanelRepeatableControlKey(
            spec = spec,
            host = host,
            modifier = modifier
        )
    }
}

@Composable
internal fun T9PanelTapControlKey(
    spec: KeySpec,
    isBackAccent: Boolean,
    host: T9SymbolPanelThemeHost,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed = rememberEinkHeldPressedState(
        interactionSource = interactionSource,
        isEinkTheme = host.visualTheme.isEink
    )
    val colors = resolveControlButtonColors(host.palette, isBackAccent = isBackAccent, isPressed = isPressed)
    val corner = if (host.visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS) 8.dp else 6.dp

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(corner))
            .liquidGlassPanel(
                visualTheme = host.visualTheme,
                intensity = host.intensity,
                cornerRadius = corner,
                classicFill = colors.fill,
                classicBorder = colors.border,
                glassFill = colors.fill,
                topLeftRim = colors.border,
                bottomRightRim = colors.border,
                topSheenAlpha = if (isPressed) 0.30f else 0.12f
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    dispatchPanelKeyPress(host.bindings, spec)
                    host.bindings.onKeyUp(spec, false)
                }
            )
    ) {
        Text(
            text = spec.label,
            color = colors.textColor,
            fontSize = if (spec.label.length >= 2) 13.sp else 17.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip
        )
    }
}

@Composable
internal fun T9PanelRepeatableControlKey(spec: KeySpec, host: T9SymbolPanelThemeHost, modifier: Modifier = Modifier) {
    var isPressed by remember { mutableStateOf(false) }
    val currentBindings by rememberUpdatedState(host.bindings)
    val currentSpec by rememberUpdatedState(spec)
    val scope = rememberCoroutineScope()

    DisposableEffect(spec.action) {
        onDispose {
            if (isPressed) {
                currentBindings.onKeyUp(currentSpec, true)
            }
        }
    }

    val colors = resolveControlButtonColors(host.palette, isBackAccent = false, isPressed = isPressed)
    val corner = if (host.visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS) 8.dp else 6.dp

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(corner))
            .liquidGlassPanel(
                visualTheme = host.visualTheme,
                intensity = host.intensity,
                cornerRadius = corner,
                classicFill = colors.fill,
                classicBorder = colors.border,
                glassFill = colors.fill,
                topLeftRim = colors.border,
                bottomRightRim = colors.border,
                topSheenAlpha = if (isPressed) 0.30f else 0.12f
            )
            .semantics(mergeDescendants = true) {
                onClick {
                    dispatchPanelKeyPress(currentBindings, currentSpec)
                    currentBindings.onKeyUp(currentSpec, false)
                    true
                }
            }
            .pointerInput(spec.action) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    isPressed = true
                    dispatchPanelKeyPress(currentBindings, currentSpec)
                    val repeatJob = scope.launch {
                        delay(REPEAT_INITIAL_DELAY_MS)
                        while (isActive) {
                            val repB = currentBindings
                            val repS = currentSpec
                            repB.feedbackController.onKeyRepeat(
                                spec = repS,
                                hapticEnabled = repB.hapticEnabled,
                                hapticStrength = repB.hapticStrength,
                                soundEnabled = repB.soundEnabled,
                                soundVolume = repB.soundVolume,
                                soundStyle = repB.soundStyle,
                                bandConfig = repB.bandConfig
                            )
                            repB.onKeyRepeat(repS)
                            delay(REPEAT_INTERVAL_MS)
                        }
                    }
                    val up = waitForUpOrCancellation()
                    repeatJob.cancel()
                    isPressed = false
                    currentBindings.onKeyUp(currentSpec, up == null)
                }
            }
    ) {
        Text(
            text = spec.label,
            color = colors.textColor,
            fontSize = if (spec.label.length >= 2) 13.sp else 17.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip
        )
    }
}
