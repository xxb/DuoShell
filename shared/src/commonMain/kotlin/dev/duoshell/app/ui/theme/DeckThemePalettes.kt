/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.theme

import androidx.compose.ui.graphics.Color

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
 * Warm book-paper / parchment eye-care light palette tokens for Paper Parchment theme.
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
 * E-Ink Monochrome, unlocking 300 PPI monochrome clarity on Kaleido Plus / Carta E-Ink displays.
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
