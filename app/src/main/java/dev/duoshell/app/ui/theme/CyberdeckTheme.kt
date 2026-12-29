/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import dev.duoime.core.model.ChineseVariant
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckVisualTheme

object CyberColors {
    val VoidBg = Color(0xFF0D1117)

    // rootshell-inspired restrained cool dark charcoal keyboard surfaces
    val DeckBg = Color(0xFF1F2026)
    val CardBg = Color(0xFF26272F)
    val KeyBase = Color(0xFF3A3C45)
    val KeyFunction = Color(0xFF2B2D35)
    val KeyEnter = Color(0xFF2E3B4E)
    val KeyPressed = Color(0xFF565966)
    val KeySelected = Color(0xFFF2F4F7)
    val KeySelectedPressed = Color(0xFFDADEE6)
    val KeySelectedInk = Color(0xFF141518)
    val KeyShadow = Color(0xFF121318)
    val KeyBorder = Color(0xFF343640)
    val SplitterLocked = Color(0xFF2A2C34)
    val SplitterUnlocked = Color(0xFF00F59B)

    val NeonGreen = Color(0xFF00F59B)
    val NeonGreenDim = Color(0xFF0E4434)
    val CyberAmber = Color(0xFFFFB000)
    val CyberAmberDim = Color(0xFF4A3508)
    val CyberCyan = Color(0xFF39C5CF)
    val CyberCyanDim = Color(0xFF123E45)
    val DangerRed = Color(0xFFFF6B6B)
    val DangerRedDim = Color(0xFF491C21)

    val TextPrimary = Color(0xFFF3F5F8)
    val TextUtility = Color(0xFFD8DEE6)
    val TextSecondary = Color(0xFF949BA6)
    val TextMuted = Color(0xFF727A87)
}

/**
 * Palette tokens for the `rootshell`-inspired Neon + Liquid Glass theme:
 * - Signature dual neon accents: Synthwave Pink (`#FF38BC`) for character keys & Chinese IME,
 *   Electric Cyan (`#00E0FF`) for utility/navigation/modifier keys, and Electric Violet (`#8B2CF5`)
 *   for deep ambient aurora depth.
 * - Smoked refractive glass fills allow underlying ambient aurora blooms to softly tint keycaps
 *   without ever glaring or mimicking latched/selected states when idle.
 */
object NeonGlassColors {
    val NightVoid = Color(0xFF080711)
    val NightDeckTop = Color(0xFF0C0A1A)
    val NightDeckMid = Color(0xFF130D26)
    val NightDeckBottom = Color(0xFF0A1224)

    val NeonPink = Color(0xFFFF38BC)
    val NeonPinkSoft = Color(0xFFFF80D5)
    val NeonViolet = Color(0xFF8B2CF5)
    val NeonCyan = Color(0xFF00E0FF)
    val NeonCyanSoft = Color(0xFF8AF3FF)

    // Translucent smoked glass bodies (idle / pressed)
    val GlassCharBase = Color(0xFF2A1B44)
    val GlassCharPressed = Color(0xFF5A256E)
    val GlassUtilityBase = Color(0xFF141E35)
    val GlassUtilityPressed = Color(0xFF184563)
    val GlassEnterBase = Color(0xFF0F354D)
    val GlassEnterPressed = Color(0xFF165B7A)
    val GlassCard = Color(0xFF15122A)
    val GlassOverlay = Color(0xFF131026)

    // Luminous solid-glass plates ONLY for active/latched/locked states (WCAG > 7:1 ink contrast)
    val ActiveCyanPlate = Color(0xFF1CE8FF)
    val ActiveCyanPressed = Color(0xFF6CF2FF)
    val ActiveCyanInk = Color(0xFF05131E)

    val ActivePinkPlate = Color(0xFFFF72D8)
    val ActivePinkPressed = Color(0xFFFF96E3)
    val ActivePinkInk = Color(0xFF14031F)

    // Crisp legible inks over smoked glass
    val InkChar = Color(0xFFFFF4FC)
    val InkCharSub = Color(0xFFD9C0E8)
    val InkUtility = Color(0xFFDCF6FF)
    val InkUtilitySub = Color(0xFF8CB6CF)
    val GlassShadow = Color(0xFF04030A)
}

/**
 * Warm book-paper / parchment eye-care light palette tokens for [DeckVisualTheme.PAPER_PARCHMENT].
 * All ink-on-surface pairs meet >= 4.9:1 WCAG AA contrast without harsh blue glare or neon halos.
 */
object ParchmentColors {
    val VoidBg = Color(0xFFEAE2D2)
    val PanelBg = Color(0xFFEFE8D9)
    val CardBg = Color(0xFFF6F1E6)
    val KeyBase = Color(0xFFFAF6EC)
    val KeyFn = Color(0xFFE4DBC8)
    val KeyEnter = Color(0xFFD7E3DC)
    val KeyPressed = Color(0xFFD5C9B0)
    val KeyShadow = Color(0xFFCBBFA6)
    val ActiveAccent = Color(0xFF1D5B4C)
    val ActiveAccentPressed = Color(0xFF16473B)
    val ActiveText = Color(0xFFFAF6EC)
    val ImeAccent = Color(0xFF9A4320)
    val ImeAccentPressed = Color(0xFF7F3518)
    val Border = Color(0xFFC9BEA6)
    val BorderStrong = Color(0xFFA99B80)
    val EnterBorder = Color(0xFFA4B8AB)
    val TextPrimary = Color(0xFF2B2520)
    val TextSecondary = Color(0xFF62594E)
    val TextMuted = Color(0xFF6B6256)
    val SuccessGreen = Color(0xFF1D5B4C)
    val SuccessGreenBg = Color(0xFFDCEBE4)
    val TealAccent = Color(0xFF145D66)
    val TealAccentBg = Color(0xFFDDECEB)
    val AmberAccent = Color(0xFF7D4E00)
    val AmberAccentBg = Color(0xFFF3E6CC)
    val DangerRed = Color(0xFFA62B2B)
    val DangerRedBg = Color(0xFFF4DCD9)
    val SplitterLocked = Color(0xFFC9BEA6)
    val SplitterUnlocked = Color(0xFF1D5B4C)
}

/**
 * Strict pure grayscale (`R == G == B`, `alpha == 1f`) high-contrast palette for
 * [DeckVisualTheme.EINK_MONOCHROME], unlocking 300 PPI monochrome clarity on Kaleido Plus / Carta
 * E-Ink displays without color-filter spatial dithering or intermediate animation frames.
 */
object EinkMonochromeColors {
    val PureWhite = Color(0xFFFFFFFF)
    val PureBlack = Color(0xFF000000)
    val KeyFn = Color(0xFFEBEBEB)
    val KeyEnter = Color(0xFFDCDCDC)
    val KeyPressed = Color(0xFF000000)
    val ActivePressed = Color(0xFFFFFFFF)
    val PressedBorder = Color(0xFF000000)
    val SubInk = Color(0xFF262626)
    val MutedInk = Color(0xFF424242)
    val PressedSubInk = Color(0xFFFFFFFF)
    val SubtleSurface = Color(0xFFF2F2F2)
    val DisabledBorder = Color(0xFF757575)
}

val DeckVisualTheme.isParchment: Boolean
    get() = this == DeckVisualTheme.PAPER_PARCHMENT

val DeckVisualTheme.isPaperLike: Boolean
    get() = isParchment || isEink

val DeckVisualTheme.isGlass: Boolean
    get() = this == DeckVisualTheme.NEON_LIQUID_GLASS

@Immutable
data class DeckSurfaceTokens(
    val visualTheme: DeckVisualTheme,
    val isLight: Boolean,
    val voidBg: Color,
    val deckBg: Color,
    val panelBg: Color,
    val cardBg: Color,
    val keyBase: Color,
    val keyFn: Color,
    val keyPressed: Color,
    val border: Color,
    val borderStrong: Color,
    val divider: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val textUtility: Color,
    val primaryAccent: Color,
    val onPrimaryAccent: Color,
    val secondaryAccent: Color,
    val onSecondaryAccent: Color,
    val infoAccent: Color,
    val infoBg: Color,
    val successAccent: Color,
    val successBg: Color,
    val warningAccent: Color,
    val warningBg: Color,
    val dangerAccent: Color,
    val dangerBg: Color,
    val selectedBg: Color,
    val selectedText: Color,
    val splitterLocked: Color,
    val splitterUnlocked: Color
)

private val ClassicCharcoalSurfaceTokens = DeckSurfaceTokens(
    visualTheme = DeckVisualTheme.CLASSIC_CHARCOAL,
    isLight = false,
    voidBg = CyberColors.VoidBg,
    deckBg = CyberColors.DeckBg,
    panelBg = CyberColors.DeckBg,
    cardBg = CyberColors.CardBg,
    keyBase = CyberColors.KeyBase,
    keyFn = CyberColors.KeyFunction,
    keyPressed = CyberColors.KeyPressed,
    border = CyberColors.KeyBorder,
    borderStrong = Color(0xFF5A5E6C),
    divider = CyberColors.KeyBorder.copy(alpha = 0.65f),
    textPrimary = CyberColors.TextPrimary,
    textSecondary = CyberColors.TextSecondary,
    textMuted = CyberColors.TextMuted,
    textUtility = CyberColors.TextUtility,
    primaryAccent = CyberColors.NeonGreen,
    onPrimaryAccent = CyberColors.VoidBg,
    secondaryAccent = CyberColors.CyberAmber,
    onSecondaryAccent = CyberColors.VoidBg,
    infoAccent = CyberColors.CyberCyan,
    infoBg = CyberColors.CyberCyanDim,
    successAccent = CyberColors.NeonGreen,
    successBg = CyberColors.NeonGreenDim,
    warningAccent = CyberColors.CyberAmber,
    warningBg = CyberColors.CyberAmberDim,
    dangerAccent = CyberColors.DangerRed,
    dangerBg = CyberColors.DangerRedDim,
    selectedBg = CyberColors.KeySelected,
    selectedText = CyberColors.KeySelectedInk,
    splitterLocked = CyberColors.SplitterLocked,
    splitterUnlocked = CyberColors.SplitterUnlocked
)

private val NeonGlassSurfaceTokens = DeckSurfaceTokens(
    visualTheme = DeckVisualTheme.NEON_LIQUID_GLASS,
    isLight = false,
    voidBg = CyberColors.VoidBg,
    deckBg = NeonGlassColors.NightDeckMid,
    panelBg = NeonGlassColors.GlassCard,
    cardBg = NeonGlassColors.GlassUtilityBase,
    keyBase = NeonGlassColors.GlassCharBase,
    keyFn = NeonGlassColors.GlassUtilityBase,
    keyPressed = NeonGlassColors.GlassCharPressed,
    border = NeonGlassColors.NeonCyanSoft.copy(alpha = 0.36f),
    borderStrong = NeonGlassColors.NeonCyan,
    divider = NeonGlassColors.NeonCyan.copy(alpha = 0.28f),
    textPrimary = NeonGlassColors.InkChar,
    textSecondary = NeonGlassColors.InkUtilitySub,
    textMuted = NeonGlassColors.InkUtilitySub,
    textUtility = NeonGlassColors.InkUtility,
    primaryAccent = NeonGlassColors.NeonCyan,
    onPrimaryAccent = NeonGlassColors.ActiveCyanInk,
    secondaryAccent = NeonGlassColors.NeonPinkSoft,
    onSecondaryAccent = NeonGlassColors.ActivePinkInk,
    infoAccent = NeonGlassColors.NeonCyanSoft,
    infoBg = NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.25f),
    successAccent = CyberColors.NeonGreen,
    successBg = CyberColors.NeonGreenDim,
    warningAccent = CyberColors.CyberAmber,
    warningBg = NeonGlassColors.GlassCharPressed.copy(alpha = 0.56f),
    dangerAccent = CyberColors.DangerRed,
    dangerBg = CyberColors.DangerRedDim,
    selectedBg = NeonGlassColors.ActiveCyanPlate,
    selectedText = NeonGlassColors.ActiveCyanInk,
    splitterLocked = NeonGlassColors.NeonCyanSoft.copy(alpha = 0.16f),
    splitterUnlocked = NeonGlassColors.NeonCyan
)

private val PaperParchmentSurfaceTokens = DeckSurfaceTokens(
    visualTheme = DeckVisualTheme.PAPER_PARCHMENT,
    isLight = true,
    voidBg = ParchmentColors.VoidBg,
    deckBg = ParchmentColors.PanelBg,
    panelBg = ParchmentColors.PanelBg,
    cardBg = ParchmentColors.CardBg,
    keyBase = ParchmentColors.KeyBase,
    keyFn = ParchmentColors.KeyFn,
    keyPressed = ParchmentColors.KeyPressed,
    border = ParchmentColors.Border,
    borderStrong = ParchmentColors.BorderStrong,
    divider = ParchmentColors.Border.copy(alpha = 0.85f),
    textPrimary = ParchmentColors.TextPrimary,
    textSecondary = ParchmentColors.TextSecondary,
    textMuted = ParchmentColors.TextMuted,
    textUtility = ParchmentColors.TextPrimary,
    primaryAccent = ParchmentColors.ActiveAccent,
    onPrimaryAccent = ParchmentColors.ActiveText,
    secondaryAccent = ParchmentColors.ImeAccent,
    onSecondaryAccent = ParchmentColors.ActiveText,
    infoAccent = ParchmentColors.TealAccent,
    infoBg = ParchmentColors.TealAccentBg,
    successAccent = ParchmentColors.SuccessGreen,
    successBg = ParchmentColors.SuccessGreenBg,
    warningAccent = ParchmentColors.AmberAccent,
    warningBg = ParchmentColors.AmberAccentBg,
    dangerAccent = ParchmentColors.DangerRed,
    dangerBg = ParchmentColors.DangerRedBg,
    selectedBg = ParchmentColors.ActiveAccent,
    selectedText = ParchmentColors.ActiveText,
    splitterLocked = ParchmentColors.SplitterLocked,
    splitterUnlocked = ParchmentColors.SplitterUnlocked
)

private val EinkMonochromeSurfaceTokens = DeckSurfaceTokens(
    visualTheme = DeckVisualTheme.EINK_MONOCHROME,
    isLight = true,
    voidBg = EinkMonochromeColors.PureWhite,
    deckBg = EinkMonochromeColors.PureWhite,
    panelBg = EinkMonochromeColors.PureWhite,
    cardBg = EinkMonochromeColors.PureWhite,
    keyBase = EinkMonochromeColors.PureWhite,
    keyFn = EinkMonochromeColors.KeyFn,
    keyPressed = EinkMonochromeColors.KeyPressed,
    border = EinkMonochromeColors.PureBlack,
    borderStrong = EinkMonochromeColors.PureBlack,
    divider = EinkMonochromeColors.PureBlack,
    textPrimary = EinkMonochromeColors.PureBlack,
    textSecondary = EinkMonochromeColors.SubInk,
    textMuted = EinkMonochromeColors.MutedInk,
    textUtility = EinkMonochromeColors.PureBlack,
    primaryAccent = EinkMonochromeColors.PureBlack,
    onPrimaryAccent = EinkMonochromeColors.PureWhite,
    secondaryAccent = EinkMonochromeColors.PureBlack,
    onSecondaryAccent = EinkMonochromeColors.PureWhite,
    infoAccent = EinkMonochromeColors.PureBlack,
    infoBg = EinkMonochromeColors.SubtleSurface,
    successAccent = EinkMonochromeColors.PureBlack,
    successBg = EinkMonochromeColors.SubtleSurface,
    warningAccent = EinkMonochromeColors.PureBlack,
    warningBg = EinkMonochromeColors.SubtleSurface,
    dangerAccent = EinkMonochromeColors.PureBlack,
    dangerBg = EinkMonochromeColors.SubtleSurface,
    selectedBg = EinkMonochromeColors.PureBlack,
    selectedText = EinkMonochromeColors.PureWhite,
    splitterLocked = EinkMonochromeColors.PureBlack,
    splitterUnlocked = EinkMonochromeColors.PureBlack
)

fun themeSurfaceTokens(visualTheme: DeckVisualTheme): DeckSurfaceTokens = when (visualTheme) {
    DeckVisualTheme.NEON_LIQUID_GLASS -> NeonGlassSurfaceTokens
    DeckVisualTheme.CLASSIC_CHARCOAL -> ClassicCharcoalSurfaceTokens
    DeckVisualTheme.PAPER_PARCHMENT -> PaperParchmentSurfaceTokens
    DeckVisualTheme.EINK_MONOCHROME -> EinkMonochromeSurfaceTokens
}

val LocalDeckVisualTheme = staticCompositionLocalOf { DeckVisualTheme.NEON_LIQUID_GLASS }
val LocalNeonGlassIntensity = compositionLocalOf { AppSettings.DEFAULT_NEON_GLASS_INTENSITY }
val LocalChineseVariant = staticCompositionLocalOf { ChineseVariant.SIMPLIFIED }
val LocalEinkKaleidoAccent = staticCompositionLocalOf { false }

private val ClassicCharcoalColorScheme = darkColorScheme(
    primary = CyberColors.NeonGreen,
    onPrimary = CyberColors.VoidBg,
    secondary = CyberColors.CyberAmber,
    onSecondary = CyberColors.VoidBg,
    tertiary = CyberColors.CyberCyan,
    background = CyberColors.VoidBg,
    onBackground = CyberColors.TextPrimary,
    surface = CyberColors.DeckBg,
    onSurface = CyberColors.TextPrimary,
    surfaceVariant = CyberColors.CardBg,
    onSurfaceVariant = CyberColors.TextSecondary,
    error = CyberColors.DangerRed
)

private val NeonLiquidGlassColorScheme = darkColorScheme(
    primary = NeonGlassColors.NeonCyan,
    onPrimary = NeonGlassColors.ActiveCyanInk,
    secondary = NeonGlassColors.NeonPink,
    onSecondary = NeonGlassColors.ActivePinkInk,
    tertiary = NeonGlassColors.NeonViolet,
    background = CyberColors.VoidBg,
    onBackground = NeonGlassColors.InkChar,
    surface = NeonGlassColors.GlassCard,
    onSurface = NeonGlassColors.InkChar,
    surfaceVariant = Color(0xFF211A3A),
    onSurfaceVariant = NeonGlassColors.InkUtilitySub,
    error = CyberColors.DangerRed
)

val PaperParchmentColorScheme = lightColorScheme(
    primary = ParchmentColors.ActiveAccent,
    onPrimary = ParchmentColors.ActiveText,
    primaryContainer = ParchmentColors.SuccessGreenBg,
    onPrimaryContainer = ParchmentColors.ActiveAccent,
    secondary = ParchmentColors.ImeAccent,
    onSecondary = ParchmentColors.ActiveText,
    secondaryContainer = ParchmentColors.KeyEnter,
    onSecondaryContainer = ParchmentColors.TextPrimary,
    tertiary = ParchmentColors.TealAccent,
    onTertiary = ParchmentColors.ActiveText,
    tertiaryContainer = ParchmentColors.TealAccentBg,
    onTertiaryContainer = ParchmentColors.TealAccent,
    background = ParchmentColors.VoidBg,
    onBackground = ParchmentColors.TextPrimary,
    surface = ParchmentColors.PanelBg,
    onSurface = ParchmentColors.TextPrimary,
    surfaceVariant = ParchmentColors.CardBg,
    onSurfaceVariant = ParchmentColors.TextSecondary,
    outline = ParchmentColors.BorderStrong,
    outlineVariant = ParchmentColors.Border,
    error = ParchmentColors.DangerRed,
    onError = ParchmentColors.ActiveText,
    errorContainer = ParchmentColors.DangerRedBg,
    onErrorContainer = ParchmentColors.DangerRed
)

val EinkMonochromeColorScheme = lightColorScheme(
    primary = EinkMonochromeColors.PureBlack,
    onPrimary = EinkMonochromeColors.PureWhite,
    primaryContainer = EinkMonochromeColors.KeyFn,
    onPrimaryContainer = EinkMonochromeColors.PureBlack,
    secondary = EinkMonochromeColors.SubInk,
    onSecondary = EinkMonochromeColors.PureWhite,
    secondaryContainer = EinkMonochromeColors.KeyEnter,
    onSecondaryContainer = EinkMonochromeColors.PureBlack,
    tertiary = EinkMonochromeColors.SubInk,
    onTertiary = EinkMonochromeColors.PureWhite,
    tertiaryContainer = EinkMonochromeColors.SubtleSurface,
    onTertiaryContainer = EinkMonochromeColors.PureBlack,
    background = EinkMonochromeColors.PureWhite,
    onBackground = EinkMonochromeColors.PureBlack,
    surface = EinkMonochromeColors.PureWhite,
    onSurface = EinkMonochromeColors.PureBlack,
    surfaceVariant = EinkMonochromeColors.SubtleSurface,
    onSurfaceVariant = EinkMonochromeColors.SubInk,
    outline = EinkMonochromeColors.PureBlack,
    outlineVariant = EinkMonochromeColors.MutedInk,
    error = EinkMonochromeColors.PureBlack,
    onError = EinkMonochromeColors.PureWhite,
    errorContainer = EinkMonochromeColors.SubtleSurface,
    onErrorContainer = EinkMonochromeColors.PureBlack
)

@Composable
fun DuoShellTheme(
    visualTheme: DeckVisualTheme = DeckVisualTheme.NEON_LIQUID_GLASS,
    neonGlassIntensity: Float = AppSettings.DEFAULT_NEON_GLASS_INTENSITY,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    LaunchedEffect(context) {
        CyberFonts.ensureLoaded(context)
    }
    val monoTypeface by CyberFonts.monoTypeface.collectAsState()
    val monoFontFamily = remember(monoTypeface) {
        CyberFonts.toComposeFontFamily(monoTypeface)
    }
    val cyberTypography = remember(monoFontFamily) {
        buildCyberdeckTypography(monoFontFamily)
    }
    val cleanIntensity = AppSettings.sanitizeNeonGlassIntensity(neonGlassIntensity)
    val colorScheme = when (visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS -> NeonLiquidGlassColorScheme
        DeckVisualTheme.CLASSIC_CHARCOAL -> ClassicCharcoalColorScheme
        DeckVisualTheme.PAPER_PARCHMENT -> PaperParchmentColorScheme
        DeckVisualTheme.EINK_MONOCHROME -> EinkMonochromeColorScheme
    }

    CompositionLocalProvider(
        LocalCyberMonoTypeface provides monoTypeface,
        LocalCyberMonoFont provides monoFontFamily,
        LocalDeckVisualTheme provides visualTheme,
        LocalNeonGlassIntensity provides cleanIntensity
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = cyberTypography,
            content = content
        )
    }
}
