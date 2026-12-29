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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.deck.T9SymbolCategory
import dev.duoshell.app.feedback.LocalBandInstrumentConfig
import dev.duoshell.app.feedback.LocalKeySoundStyle
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.DeckKeyGridBindings
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.ParchmentColors
import dev.duoshell.app.ui.theme.isEink
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val SYMBOL_GRID_COLUMNS = 4
private const val REPEAT_INITIAL_DELAY_MS = 310L
private const val REPEAT_INTERVAL_MS = 46L

@Immutable
internal data class T9SymbolPanelPalette(
    val containerFill: Color,
    val containerBorder: Color,
    val categoryIdleFill: Color,
    val categoryIdleBorder: Color,
    val categoryIdleText: Color,
    val categoryActiveFill: Color,
    val categoryActiveBorder: Color,
    val categoryActiveText: Color,
    val symbolIdleFill: Color,
    val symbolIdleBorder: Color,
    val symbolIdleBottomBorder: Color,
    val symbolIdleText: Color,
    val symbolPressedFill: Color,
    val symbolPressedBorder: Color,
    val symbolPressedText: Color,
    val backFill: Color,
    val backBorder: Color,
    val backText: Color,
    val backPressedFill: Color,
    val backPressedBorder: Color,
    val backPressedText: Color,
    val utilityFill: Color,
    val utilityBorder: Color,
    val utilityText: Color,
    val utilityPressedFill: Color,
    val utilityPressedBorder: Color,
    val utilityPressedText: Color
)

internal fun resolveT9SymbolPanelPalette(
    visualTheme: DeckVisualTheme,
    neonGlassIntensity: Float = AppSettings.DEFAULT_NEON_GLASS_INTENSITY
): T9SymbolPanelPalette {
    val k = AppSettings.sanitizeNeonGlassIntensity(neonGlassIntensity)
    return when (visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS -> resolveGlassT9SymbolPanelPalette(k)
        DeckVisualTheme.CLASSIC_CHARCOAL -> resolveCharcoalT9SymbolPanelPalette()
        DeckVisualTheme.PAPER_PARCHMENT -> resolveParchmentT9SymbolPanelPalette()
        DeckVisualTheme.EINK_MONOCHROME -> resolveEinkT9SymbolPanelPalette()
    }
}

private fun resolveGlassT9SymbolPanelPalette(k: Float): T9SymbolPanelPalette = T9SymbolPanelPalette(
    containerFill = NeonGlassColors.GlassCard.copy(alpha = 0.62f),
    containerBorder = NeonGlassColors.NeonCyanSoft.copy(alpha = 0.28f + 0.16f * k),
    categoryIdleFill = NeonGlassColors.GlassUtilityBase.copy(alpha = 0.56f),
    categoryIdleBorder = NeonGlassColors.NeonCyan.copy(alpha = 0.28f + 0.18f * k),
    categoryIdleText = NeonGlassColors.InkUtility,
    categoryActiveFill = NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.94f),
    categoryActiveBorder = Color(0xFFE8FDFF),
    categoryActiveText = NeonGlassColors.ActiveCyanInk,
    symbolIdleFill = NeonGlassColors.GlassCharBase.copy(alpha = 0.58f + 0.08f * k),
    symbolIdleBorder = Color(0xFFFF72D4).copy(alpha = 0.54f + 0.28f * k),
    symbolIdleBottomBorder = NeonGlassColors.NeonPink.copy(alpha = 0.46f + 0.30f * k),
    symbolIdleText = NeonGlassColors.InkChar,
    symbolPressedFill = NeonGlassColors.GlassCharPressed.copy(alpha = 0.90f),
    symbolPressedBorder = Color(0xFFFFF0FC),
    symbolPressedText = Color.White,
    backFill = NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.92f),
    backBorder = Color(0xFFE8FDFF),
    backText = NeonGlassColors.ActiveCyanInk,
    backPressedFill = NeonGlassColors.ActiveCyanPressed,
    backPressedBorder = Color.White,
    backPressedText = NeonGlassColors.ActiveCyanInk,
    utilityFill = NeonGlassColors.GlassUtilityBase.copy(alpha = 0.58f + 0.08f * k),
    utilityBorder = Color(0xFF66F2FF).copy(alpha = 0.52f + 0.30f * k),
    utilityText = NeonGlassColors.InkUtility,
    utilityPressedFill = NeonGlassColors.GlassUtilityPressed.copy(alpha = 0.90f),
    utilityPressedBorder = Color(0xFFF0FEFF),
    utilityPressedText = Color.White
)

private fun resolveCharcoalT9SymbolPanelPalette(): T9SymbolPanelPalette = T9SymbolPanelPalette(
    containerFill = CyberColors.DeckBg,
    containerBorder = CyberColors.KeyBorder,
    categoryIdleFill = CyberColors.KeyFunction,
    categoryIdleBorder = CyberColors.KeyBorder,
    categoryIdleText = CyberColors.TextUtility,
    categoryActiveFill = CyberColors.KeySelected,
    categoryActiveBorder = CyberColors.KeySelected,
    categoryActiveText = CyberColors.KeySelectedInk,
    symbolIdleFill = CyberColors.KeyBase,
    symbolIdleBorder = Color(0xFF474A55),
    symbolIdleBottomBorder = Color(0xFF474A55),
    symbolIdleText = CyberColors.TextPrimary,
    symbolPressedFill = CyberColors.KeyPressed,
    symbolPressedBorder = CyberColors.CyberCyan,
    symbolPressedText = Color.White,
    backFill = CyberColors.CyberCyanDim,
    backBorder = CyberColors.CyberCyan,
    backText = CyberColors.TextPrimary,
    backPressedFill = CyberColors.CyberCyan,
    backPressedBorder = Color(0xFFB8F3FF),
    backPressedText = CyberColors.VoidBg,
    utilityFill = CyberColors.KeyFunction,
    utilityBorder = CyberColors.KeyBorder,
    utilityText = CyberColors.TextUtility,
    utilityPressedFill = CyberColors.KeyPressed,
    utilityPressedBorder = CyberColors.CyberCyan,
    utilityPressedText = Color.White
)

private fun resolveParchmentT9SymbolPanelPalette(): T9SymbolPanelPalette = T9SymbolPanelPalette(
    containerFill = ParchmentColors.PanelBg,
    containerBorder = ParchmentColors.Border,
    categoryIdleFill = ParchmentColors.KeyFn,
    categoryIdleBorder = ParchmentColors.Border,
    categoryIdleText = ParchmentColors.TextPrimary,
    categoryActiveFill = ParchmentColors.ActiveAccent,
    categoryActiveBorder = ParchmentColors.ActiveAccentPressed,
    categoryActiveText = ParchmentColors.ActiveText,
    symbolIdleFill = ParchmentColors.KeyBase,
    symbolIdleBorder = ParchmentColors.Border,
    symbolIdleBottomBorder = ParchmentColors.Border,
    symbolIdleText = ParchmentColors.TextPrimary,
    symbolPressedFill = ParchmentColors.KeyPressed,
    symbolPressedBorder = ParchmentColors.ActiveAccent,
    symbolPressedText = ParchmentColors.TextPrimary,
    backFill = ParchmentColors.ActiveAccent,
    backBorder = ParchmentColors.ActiveAccentPressed,
    backText = ParchmentColors.ActiveText,
    backPressedFill = ParchmentColors.ActiveAccentPressed,
    backPressedBorder = ParchmentColors.ActiveAccentPressed,
    backPressedText = ParchmentColors.ActiveText,
    utilityFill = ParchmentColors.KeyFn,
    utilityBorder = ParchmentColors.Border,
    utilityText = ParchmentColors.TextPrimary,
    utilityPressedFill = ParchmentColors.KeyPressed,
    utilityPressedBorder = ParchmentColors.ActiveAccent,
    utilityPressedText = ParchmentColors.TextPrimary
)

private fun resolveEinkT9SymbolPanelPalette(): T9SymbolPanelPalette = T9SymbolPanelPalette(
    containerFill = EinkMonochromeColors.PureWhite,
    containerBorder = EinkMonochromeColors.PureBlack,
    categoryIdleFill = EinkMonochromeColors.KeyFn,
    categoryIdleBorder = EinkMonochromeColors.PureBlack,
    categoryIdleText = EinkMonochromeColors.PureBlack,
    categoryActiveFill = EinkMonochromeColors.PureBlack,
    categoryActiveBorder = EinkMonochromeColors.PureBlack,
    categoryActiveText = EinkMonochromeColors.PureWhite,
    symbolIdleFill = EinkMonochromeColors.PureWhite,
    symbolIdleBorder = EinkMonochromeColors.PureBlack,
    symbolIdleBottomBorder = EinkMonochromeColors.PureBlack,
    symbolIdleText = EinkMonochromeColors.PureBlack,
    symbolPressedFill = EinkMonochromeColors.KeyPressed,
    symbolPressedBorder = EinkMonochromeColors.PressedBorder,
    symbolPressedText = EinkMonochromeColors.PureWhite,
    backFill = EinkMonochromeColors.PureBlack,
    backBorder = EinkMonochromeColors.PureBlack,
    backText = EinkMonochromeColors.PureWhite,
    backPressedFill = EinkMonochromeColors.PureWhite,
    backPressedBorder = EinkMonochromeColors.PureBlack,
    backPressedText = EinkMonochromeColors.PureBlack,
    utilityFill = EinkMonochromeColors.KeyFn,
    utilityBorder = EinkMonochromeColors.PureBlack,
    utilityText = EinkMonochromeColors.PureBlack,
    utilityPressedFill = EinkMonochromeColors.KeyPressed,
    utilityPressedBorder = EinkMonochromeColors.PressedBorder,
    utilityPressedText = EinkMonochromeColors.PureWhite
)

@Composable
internal fun BoundT9SymbolPanel(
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

@Immutable
private data class T9SymbolPanelThemeHost(
    val palette: T9SymbolPanelPalette,
    val visualTheme: DeckVisualTheme,
    val intensity: Float,
    val bindings: DeckKeyGridBindings
)

@Immutable
private data class T9PanelButtonColors(
    val fill: Color,
    val border: Color,
    val textColor: Color
)

internal fun resolveT9CategorySymbols(category: T9SymbolCategory, englishUppercase: Boolean = false): List<String> =
    if (category == T9SymbolCategory.ENGLISH && englishUppercase) {
        category.symbols.map { it.uppercase() }
    } else {
        category.symbols
    }

internal fun buildT9PanelSymbolKeySpec(symbol: String): KeySpec = KeySpec(
    label = symbol,
    action = "ASCII_SYMBOL:$symbol",
    style = "alpha"
)

private fun resolveShiftButtonColors(
    palette: T9SymbolPanelPalette,
    uppercase: Boolean,
    isPressed: Boolean
): T9PanelButtonColors = when {
    isPressed -> T9PanelButtonColors(
        fill = palette.utilityPressedFill,
        border = palette.utilityPressedBorder,
        textColor = palette.utilityPressedText
    )
    uppercase -> T9PanelButtonColors(
        fill = palette.categoryActiveFill,
        border = palette.categoryActiveBorder,
        textColor = palette.categoryActiveText
    )
    else -> T9PanelButtonColors(
        fill = palette.utilityFill,
        border = palette.utilityBorder,
        textColor = palette.utilityText
    )
}

private fun resolveControlButtonColors(
    palette: T9SymbolPanelPalette,
    isBackAccent: Boolean,
    isPressed: Boolean
): T9PanelButtonColors = when {
    isBackAccent && isPressed -> T9PanelButtonColors(
        fill = palette.backPressedFill,
        border = palette.backPressedBorder,
        textColor = palette.backPressedText
    )
    isBackAccent -> T9PanelButtonColors(
        fill = palette.backFill,
        border = palette.backBorder,
        textColor = palette.backText
    )
    isPressed -> T9PanelButtonColors(
        fill = palette.utilityPressedFill,
        border = palette.utilityPressedBorder,
        textColor = palette.utilityPressedText
    )
    else -> T9PanelButtonColors(
        fill = palette.utilityFill,
        border = palette.utilityBorder,
        textColor = palette.utilityText
    )
}

private fun dispatchPanelKeyPress(bindings: DeckKeyGridBindings, spec: KeySpec) {
    bindings.feedbackController.onKeyPress(
        spec = spec,
        hapticEnabled = bindings.hapticEnabled,
        hapticStrength = bindings.hapticStrength,
        soundEnabled = bindings.soundEnabled,
        soundVolume = bindings.soundVolume,
        soundStyle = bindings.soundStyle,
        bandConfig = bindings.bandConfig
    )
    bindings.onStrikeContact()
    bindings.onKeyDown(spec)
}

@Composable
internal fun T9SymbolPanel(
    activeCategory: T9SymbolCategory,
    bindings: DeckKeyGridBindings,
    modifier: Modifier = Modifier
) {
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

@Suppress("LongParameterList")
@Composable
private fun T9PanelBottomBar(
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
private fun T9PanelShiftToggleKey(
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
private fun T9SymbolCategoryRail(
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
private fun T9SymbolCellGrid(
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
private fun T9SymbolCellButton(symbol: String, host: T9SymbolPanelThemeHost, modifier: Modifier = Modifier) {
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
private fun T9PanelControlKey(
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
private fun T9PanelTapControlKey(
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
private fun T9PanelRepeatableControlKey(spec: KeySpec, host: T9SymbolPanelThemeHost, modifier: Modifier = Modifier) {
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
