/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.theme.themeSurfaceTokens

private object BookCartaColors {
    val Paper = Color(0xFFFFFFFF)
    val Ink = Color(0xFF000000)
    val SecondaryInk = Color(0xFF262626)
    val Muted = Color(0xFF666666)
    val Surface = Color(0xFFEBEBEB)
    val SelectionBg = Color(0xFFC8C8C8)
    val Border = Color(0xFFCCCCCC)
    val Disabled = Color(0xFF999999)
}

object BookKaleidoColors {
    val Vermilion = Color(0xFF990000)
    val Navy = Color(0xFF003388)
    val Forest = Color(0xFF005522)
}

const val BOOK_READER_MIN_FONT_SP = 14f
const val BOOK_READER_MAX_FONT_SP = 36f
const val BOOK_READER_DEFAULT_FONT_SP = 18f
internal const val BOOK_BODY_LINE_HEIGHT_MULT = 1.7f
internal const val BOOK_HEADING_LINE_HEIGHT_MULT = 1.38f
internal const val BOOK_CODE_LINE_HEIGHT_MULT = 1.48f
internal const val BOOK_CODE_FONT_RATIO = 0.88f
internal const val BOOK_MIN_CODE_FONT_SP = 12f
internal const val BOOK_TOOL_PROCESS_FONT_RATIO = 0.84f
internal const val BOOK_TOOL_PROCESS_LINE_HEIGHT_MULT = 1.45f
internal const val BOOK_MIN_TOOL_PROCESS_FONT_SP = 12f
internal const val BOOK_SPACING_BASE_CAP_SP = 26f
internal const val BOOK_MEASURE_EM = 48f
internal const val BOOK_MAX_TABLET_SIDE_PAD_DP = 72f
internal const val BOOK_MAX_TABLET_SIDE_PAD_RATIO = 0.06f
internal const val BOOK_COPY_FLASH_MS = 1_800L
internal const val BOOK_PAGE_STEP_FRACTION = 0.88f
internal const val BOOK_MIN_PAGE_STEP_PX = 120f
const val BOOK_SWIPE_MIN_DISTANCE_DP = 64f
const val BOOK_SWIPE_SLOP_MULT = 3f
internal const val BOOK_SWIPE_AXIS_DOMINANCE = 1.5f
const val BOOK_FLOATING_PAGER_CLEARANCE_DP = 112f
internal const val BOOK_COMPACT_FOOTER_DP = 460
internal const val BOOK_OFFSET_PERCENT_UNIT_PX = 300f
internal const val BOOK_MAX_OFFSET_FRACTION = 0.95f

internal val USER_PROMPT_DISPLAY_PREFIX_REGEX =
    Regex("""^\s*(?:❯\s+|›\s+|>\s+|(?:you|user):(?:\s+|$))""", RegexOption.IGNORE_CASE)

@Immutable
data class BookReaderPalette(
    val isEink: Boolean,
    val useAnimations: Boolean,
    val kaleidoAccent: Boolean,
    val background: Color,
    val toolbarBackground: Color,
    val surface: Color,
    val ink: Color,
    val headingInk: Color,
    val secondaryInk: Color,
    val mutedInk: Color,
    val processInk: Color,
    val disabledInk: Color,
    val border: Color,
    val divider: Color,
    val toolbarBorder: Color,
    val activePillBg: Color,
    val activePillText: Color,
    val accent: Color,
    val warningAccent: Color,
    val errorAccent: Color,
    val inlineCodeBg: Color,
    val inlineCodeInk: Color,
    val diffAddBg: Color,
    val diffRemoveBg: Color,
    val diffAddInk: Color,
    val diffRemoveInk: Color,
    val diffHunkInk: Color,
    val selectionBg: Color
)

fun resolveBookReaderPalette(visualTheme: DeckVisualTheme, kaleidoAccent: Boolean): BookReaderPalette =
    if (visualTheme == DeckVisualTheme.EINK_MONOCHROME) {
        resolveEinkBookReaderPalette(kaleidoAccent)
    } else {
        resolveThemeBookReaderPalette(visualTheme)
    }

private fun resolveEinkBookReaderPalette(kaleidoAccent: Boolean): BookReaderPalette {
    val headingColor = if (kaleidoAccent) BookKaleidoColors.Vermilion else BookCartaColors.Ink
    return BookReaderPalette(
        isEink = true,
        useAnimations = false,
        kaleidoAccent = kaleidoAccent,
        background = BookCartaColors.Paper,
        toolbarBackground = BookCartaColors.Paper,
        surface = BookCartaColors.Surface,
        ink = BookCartaColors.Ink,
        headingInk = headingColor,
        secondaryInk = BookCartaColors.SecondaryInk,
        mutedInk = BookCartaColors.Muted,
        processInk = BookCartaColors.Muted,
        disabledInk = BookCartaColors.Disabled,
        border = BookCartaColors.Border,
        divider = BookCartaColors.Border,
        toolbarBorder = BookCartaColors.Ink,
        activePillBg = BookCartaColors.Ink,
        activePillText = BookCartaColors.Paper,
        accent = if (kaleidoAccent) BookKaleidoColors.Navy else BookCartaColors.Ink,
        warningAccent = if (kaleidoAccent) BookKaleidoColors.Vermilion else BookCartaColors.Ink,
        errorAccent = if (kaleidoAccent) BookKaleidoColors.Vermilion else BookCartaColors.Ink,
        inlineCodeBg = if (kaleidoAccent) BookCartaColors.Paper else BookCartaColors.Surface,
        inlineCodeInk = if (kaleidoAccent) BookKaleidoColors.Navy else BookCartaColors.Ink,
        diffAddBg = if (kaleidoAccent) BookCartaColors.Paper else BookCartaColors.Surface,
        diffRemoveBg = if (kaleidoAccent) BookCartaColors.Paper else BookCartaColors.Surface,
        diffAddInk = if (kaleidoAccent) BookKaleidoColors.Forest else BookCartaColors.Ink,
        diffRemoveInk = if (kaleidoAccent) BookKaleidoColors.Vermilion else BookCartaColors.Ink,
        diffHunkInk = if (kaleidoAccent) BookKaleidoColors.Navy else BookCartaColors.Ink,
        selectionBg = BookCartaColors.SelectionBg
    )
}

private fun resolveThemeBookReaderPalette(visualTheme: DeckVisualTheme): BookReaderPalette {
    val tokens = themeSurfaceTokens(visualTheme)
    val isParchment = visualTheme == DeckVisualTheme.PAPER_PARCHMENT
    val parchmentSurface = Color(0xFFE4DBC8)
    val background = if (isParchment) tokens.cardBg else tokens.voidBg
    val readableMutedInk = if (visualTheme == DeckVisualTheme.CLASSIC_CHARCOAL) {
        tokens.textSecondary
    } else {
        tokens.textMuted
    }
    val processInk = when (visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS -> readableMutedInk.copy(alpha = 0.80f)
        DeckVisualTheme.CLASSIC_CHARCOAL -> readableMutedInk.copy(alpha = 0.80f)
        DeckVisualTheme.PAPER_PARCHMENT -> readableMutedInk.copy(alpha = 0.93f)
        DeckVisualTheme.EINK_MONOCHROME -> BookCartaColors.Muted
    }
    val selectionBg = when (visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS -> Color(0xFF123E56)
        DeckVisualTheme.CLASSIC_CHARCOAL -> Color(0xFF10372C)
        DeckVisualTheme.PAPER_PARCHMENT -> Color(0xFFD2E5DC)
        DeckVisualTheme.EINK_MONOCHROME -> BookCartaColors.SelectionBg
    }
    return BookReaderPalette(
        isEink = false,
        useAnimations = true,
        kaleidoAccent = false,
        background = background,
        toolbarBackground = background,
        surface = if (isParchment) parchmentSurface else tokens.cardBg,
        ink = if (isParchment) tokens.textPrimary else tokens.textPrimary.copy(alpha = 0.87f),
        headingInk = tokens.textPrimary,
        secondaryInk = tokens.textSecondary,
        mutedInk = readableMutedInk,
        processInk = processInk,
        disabledInk = tokens.textMuted.copy(alpha = 0.5f),
        border = tokens.border,
        divider = tokens.divider,
        toolbarBorder = tokens.divider,
        activePillBg = tokens.selectedBg,
        activePillText = tokens.selectedText,
        accent = tokens.primaryAccent,
        warningAccent = tokens.warningAccent,
        errorAccent = tokens.dangerAccent,
        inlineCodeBg = if (isParchment) parchmentSurface else tokens.cardBg,
        inlineCodeInk = tokens.infoAccent,
        diffAddBg = tokens.successBg,
        diffRemoveBg = tokens.dangerBg,
        diffAddInk = tokens.successAccent,
        diffRemoveInk = tokens.dangerAccent,
        diffHunkInk = tokens.infoAccent,
        selectionBg = selectionBg
    )
}

data class BookSpanRenderConfig(
    val monoFont: FontFamily,
    val baseColor: Color,
    val baseWeight: FontWeight,
    val boldWeight: FontWeight,
    val fontStyle: FontStyle = FontStyle.Normal,
    val isProcess: Boolean
)

fun resolveBookSpanStyle(span: BookTextSpan, palette: BookReaderPalette, config: BookSpanRenderConfig): SpanStyle {
    val effectiveFontStyle = if (span.isItalic) FontStyle.Italic else config.fontStyle
    if (span.style == BookTextStyle.CODE) {
        return resolveCodeSpanStyle(palette, config, effectiveFontStyle)
    }
    val resolvedColor = when (span.style) {
        BookTextStyle.MUTED -> if (config.isProcess) palette.processInk else palette.mutedInk
        else -> if (config.isProcess) palette.processInk else config.baseColor
    }
    val weight = when (span.style) {
        BookTextStyle.BOLD -> config.boldWeight
        BookTextStyle.MUTED -> FontWeight.Normal
        else -> config.baseWeight
    }
    return SpanStyle(fontWeight = weight, fontStyle = effectiveFontStyle, color = resolvedColor)
}

private fun resolveCodeSpanStyle(
    palette: BookReaderPalette,
    config: BookSpanRenderConfig,
    effectiveFontStyle: FontStyle
): SpanStyle {
    val isKaleidoNormal = palette.kaleidoAccent && !config.isProcess
    val transparentBg = config.isProcess || (palette.isEink && palette.kaleidoAccent)
    return SpanStyle(
        fontFamily = config.monoFont,
        fontWeight = if (isKaleidoNormal) FontWeight.SemiBold else FontWeight.Medium,
        fontStyle = effectiveFontStyle,
        color = if (config.isProcess) palette.processInk else palette.inlineCodeInk,
        background = if (transparentBg) Color.Transparent else palette.inlineCodeBg
    )
}

internal fun spansToAnnotatedString(
    spans: List<BookTextSpan>,
    palette: BookReaderPalette,
    config: BookSpanRenderConfig
): AnnotatedString = buildAnnotatedString {
    for (span in spans) {
        pushStyle(resolveBookSpanStyle(span, palette, config))
        append(span.text)
        pop()
    }
}
