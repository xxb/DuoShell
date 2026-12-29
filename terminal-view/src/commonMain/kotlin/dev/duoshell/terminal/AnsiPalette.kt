/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.terminal

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Built-in hot-swappable terminal color schemes, including warm paper / daylight book-paper
 * eye-care light themes and dark developer palettes.
 */
enum class TerminalPaletteId {
    CYBERDECK_DARK,
    BOOK_PAPER_WARM,
    BOOK_PAPER_IVORY,
    GRUVBOX_LIGHT,
    SOLARIZED_LIGHT,
    EVERFOREST_LIGHT,
    CATPPUCCIN_LATTE,
    ROSE_PINE_DAWN,
    GITHUB_LIGHT,
    EINK_MONOCHROME,
    EINK_KALEIDO,
    NORD_FROST,
    GRUVBOX_DARK,
    TOKYO_NIGHT,
    AMBER_PHOSPHOR
}

/**
 * Core non-indexed surface, ink, cursor, and scrollbar colors for a [TerminalPaletteSpec].
 */
@Immutable
data class TerminalCoreColors(
    val defaultBg: Int,
    val defaultFg: Int,
    val cursorColor: Int,
    val cursorTextColor: Int,
    val scrollbarColor: Int
)

/**
 * Theme-matched colors for the inline Chinese IME composition capsule drawn at the live cursor.
 */
@Immutable
data class TerminalImePreviewPalette(
    val background: Int,
    val border: Int,
    val underline: Int,
    val primaryText: Int,
    val secondaryText: Int
)

/**
 * Complete resolved terminal color specification used during Canvas rendering.
 * `ansi16` defines indices `0..15`; `colors256` holds the full `0..255` lookup table.
 */
@Immutable
class TerminalPaletteSpec(
    val id: TerminalPaletteId,
    val displayName: String,
    val isLight: Boolean,
    val coreColors: TerminalCoreColors,
    ansi16: IntArray
) {
    val ansi16: IntArray = ansi16.copyOf(ANSI_16_COUNT)
    val isKaleidoAccent: Boolean = id == TerminalPaletteId.EINK_KALEIDO
    val isMonochrome: Boolean = id == TerminalPaletteId.EINK_MONOCHROME || isKaleidoAccent

    val defaultBg: Int get() = coreColors.defaultBg
    val defaultFg: Int get() = coreColors.defaultFg
    val cursorColor: Int get() = coreColors.cursorColor
    val cursor: Int get() = coreColors.cursorColor
    val cursorTextColor: Int get() = coreColors.cursorTextColor
    val scrollbarColor: Int get() = coreColors.scrollbarColor
    val cursorAlpha: Int = AnsiPalette.cursorAlphaFor(id)
    val imePreview: TerminalImePreviewPalette = AnsiPalette.imePreviewFor(id, isLight, coreColors)
    val colors256: IntArray = AnsiPalette.buildColors256(this.ansi16, coreColors.defaultBg, isLight, isMonochrome)

    fun colorForIndex(index: Int): Int = colors256[index.coerceIn(0, 255)]

    fun resolveToken(token: Int): Int = AnsiPalette.resolveToken(token, this)

    companion object {
        private const val ANSI_16_COUNT = 16
    }
}

/**
 * Registry of all built-in [TerminalPaletteSpec] definitions.
 */
object TerminalPaletteRegistry {
    val CYBERDECK_DARK: TerminalPaletteSpec = TerminalPaletteSpec(
        id = TerminalPaletteId.CYBERDECK_DARK,
        displayName = "Cyberdeck Dark",
        isLight = false,
        coreColors = TerminalCoreColors(
            defaultBg = AnsiPalette.DEFAULT_BG,
            defaultFg = AnsiPalette.DEFAULT_FG,
            cursorColor = AnsiPalette.CURSOR_COLOR,
            cursorTextColor = AnsiPalette.DEFAULT_BG,
            scrollbarColor = AnsiPalette.CURSOR_COLOR
        ),
        ansi16 = AnsiPalette.COLORS_256.copyOfRange(0, 16)
    )

    val BOOK_PAPER_WARM: TerminalPaletteSpec = TerminalPaletteSpec(
        id = TerminalPaletteId.BOOK_PAPER_WARM,
        displayName = "Daolin Cream Paper",
        isLight = true,
        coreColors = TerminalCoreColors(
            defaultBg = 0xFFF0DFB8.toInt(),
            defaultFg = 0xFF261E16.toInt(),
            cursorColor = 0xFF185243.toInt(),
            cursorTextColor = 0xFFF0DFB8.toInt(),
            scrollbarColor = 0xFF185243.toInt()
        ),
        ansi16 = intArrayOf(
            0xFF261E16.toInt(),
            0xFFA82622.toInt(),
            0xFF1F6335.toInt(),
            0xFF824F00.toInt(),
            0xFF1B518F.toInt(),
            0xFF733282.toInt(),
            0xFF0E656B.toInt(),
            0xFF4A4236.toInt(),
            0xFF5E5345.toInt(),
            0xFF8E1C19.toInt(),
            0xFF174F29.toInt(),
            0xFF6D4100.toInt(),
            0xFF143F73.toInt(),
            0xFF5D256B.toInt(),
            0xFF0A5156.toInt(),
            0xFF19130D.toInt()
        )
    )

    val BOOK_PAPER_IVORY: TerminalPaletteSpec = TerminalPaletteSpec(
        id = TerminalPaletteId.BOOK_PAPER_IVORY,
        displayName = "Aged Parchment Map",
        isLight = true,
        coreColors = TerminalCoreColors(
            defaultBg = 0xFFE5CCA0.toInt(),
            defaultFg = 0xFF1F160E.toInt(),
            cursorColor = 0xFF782311.toInt(),
            cursorTextColor = 0xFFF3E4C6.toInt(),
            scrollbarColor = 0xFF782311.toInt()
        ),
        ansi16 = intArrayOf(
            0xFF1F160E.toInt(),
            0xFF99201B.toInt(),
            0xFF1D582C.toInt(),
            0xFF734400.toInt(),
            0xFF17477D.toInt(),
            0xFF672973.toInt(),
            0xFF0B585E.toInt(),
            0xFF423629.toInt(),
            0xFF544535.toInt(),
            0xFF7E1713.toInt(),
            0xFF144420.toInt(),
            0xFF5E3600.toInt(),
            0xFF103663.toInt(),
            0xFF521E5C.toInt(),
            0xFF07454A.toInt(),
            0xFF140E08.toInt()
        )
    )

    val GRUVBOX_LIGHT: TerminalPaletteSpec = TerminalPaletteSpec(
        id = TerminalPaletteId.GRUVBOX_LIGHT,
        displayName = "Gruvbox Light",
        isLight = true,
        coreColors = TerminalCoreColors(
            defaultBg = 0xFFFBF1C7.toInt(),
            defaultFg = 0xFF3C3836.toInt(),
            cursorColor = 0xFF9D0006.toInt(),
            cursorTextColor = 0xFFFBF1C7.toInt(),
            scrollbarColor = 0xFF9D0006.toInt()
        ),
        ansi16 = intArrayOf(
            0xFF3C3836.toInt(),
            0xFF9D0006.toInt(),
            0xFF686309.toInt(),
            0xFF8F5A08.toInt(),
            0xFF076678.toInt(),
            0xFF8F3F71.toInt(),
            0xFF3B7050.toInt(),
            0xFF504945.toInt(),
            0xFF665C54.toInt(),
            0xFFB81812.toInt(),
            0xFF575306.toInt(),
            0xFF7A4B04.toInt(),
            0xFF055463.toInt(),
            0xFF78325E.toInt(),
            0xFF2F5C41.toInt(),
            0xFF282828.toInt()
        )
    )

    val SOLARIZED_LIGHT: TerminalPaletteSpec = TerminalPaletteSpec(
        id = TerminalPaletteId.SOLARIZED_LIGHT,
        displayName = "Solarized Light",
        isLight = true,
        coreColors = TerminalCoreColors(
            defaultBg = 0xFFFDF6E3.toInt(),
            defaultFg = 0xFF073642.toInt(),
            cursorColor = 0xFF126096.toInt(),
            cursorTextColor = 0xFFFDF6E3.toInt(),
            scrollbarColor = 0xFF126096.toInt()
        ),
        ansi16 = intArrayOf(
            0xFF073642.toInt(),
            0xFFC22724.toInt(),
            0xFF5B6B00.toInt(),
            0xFF876400.toInt(),
            0xFF1668A3.toInt(),
            0xFFB5226A.toInt(),
            0xFF12736C.toInt(),
            0xFF43575C.toInt(),
            0xFF56686C.toInt(),
            0xFFAD3C0E.toInt(),
            0xFF4B5900.toInt(),
            0xFF735400.toInt(),
            0xFF0F5385.toInt(),
            0xFF941956.toInt(),
            0xFF0B5D57.toInt(),
            0xFF002B36.toInt()
        )
    )

    val EVERFOREST_LIGHT: TerminalPaletteSpec = TerminalPaletteSpec(
        id = TerminalPaletteId.EVERFOREST_LIGHT,
        displayName = "Everforest Light",
        isLight = true,
        coreColors = TerminalCoreColors(
            defaultBg = 0xFFF3EAD3.toInt(),
            defaultFg = 0xFF2A363B.toInt(),
            cursorColor = 0xFF1F5A41.toInt(),
            cursorTextColor = 0xFFF3EAD3.toInt(),
            scrollbarColor = 0xFF1F5A41.toInt()
        ),
        ansi16 = intArrayOf(
            0xFF2A363B.toInt(),
            0xFFB5363C.toInt(),
            0xFF4F6920.toInt(),
            0xFF855C0B.toInt(),
            0xFF236278.toInt(),
            0xFF853F67.toInt(),
            0xFF1F694D.toInt(),
            0xFF485458.toInt(),
            0xFF5A666A.toInt(),
            0xFF99282E.toInt(),
            0xFF3E5417.toInt(),
            0xFF6F4C06.toInt(),
            0xFF194F61.toInt(),
            0xFF6E3054.toInt(),
            0xFF16543D.toInt(),
            0xFF1E262A.toInt()
        )
    )

    val CATPPUCCIN_LATTE: TerminalPaletteSpec = TerminalPaletteSpec(
        id = TerminalPaletteId.CATPPUCCIN_LATTE,
        displayName = "Catppuccin Latte",
        isLight = true,
        coreColors = TerminalCoreColors(
            defaultBg = 0xFFEFF1F5.toInt(),
            defaultFg = 0xFF2E3244.toInt(),
            cursorColor = 0xFF6D34AD.toInt(),
            cursorTextColor = 0xFFEFF1F5.toInt(),
            scrollbarColor = 0xFF6D34AD.toInt()
        ),
        ansi16 = intArrayOf(
            0xFF2E3244.toInt(),
            0xFFBA0D32.toInt(),
            0xFF2B7320.toInt(),
            0xFF915809.toInt(),
            0xFF1652C9.toInt(),
            0xFF7331B8.toInt(),
            0xFF116B73.toInt(),
            0xFF4A4E63.toInt(),
            0xFF5A5F75.toInt(),
            0xFFA6192E.toInt(),
            0xFF1F5C16.toInt(),
            0xFF7A4805.toInt(),
            0xFF0F42A8.toInt(),
            0xFF5E249C.toInt(),
            0xFF0B575E.toInt(),
            0xFF1C1F2B.toInt()
        )
    )

    val ROSE_PINE_DAWN: TerminalPaletteSpec = TerminalPaletteSpec(
        id = TerminalPaletteId.ROSE_PINE_DAWN,
        displayName = "Rosé Pine Dawn",
        isLight = true,
        coreColors = TerminalCoreColors(
            defaultBg = 0xFFFAF4ED.toInt(),
            defaultFg = 0xFF28233A.toInt(),
            cursorColor = 0xFF99354B.toInt(),
            cursorTextColor = 0xFFFAF4ED.toInt(),
            scrollbarColor = 0xFF99354B.toInt()
        ),
        ansi16 = intArrayOf(
            0xFF28233A.toInt(),
            0xFFA8394F.toInt(),
            0xFF336947.toInt(),
            0xFF9C590C.toInt(),
            0xFF314E82.toInt(),
            0xFF704E8A.toInt(),
            0xFF206C75.toInt(),
            0xFF4D4666.toInt(),
            0xFF615B7D.toInt(),
            0xFF8E2B3F.toInt(),
            0xFF265236.toInt(),
            0xFF824807.toInt(),
            0xFF253C69.toInt(),
            0xFF5C3E73.toInt(),
            0xFF16565E.toInt(),
            0xFF1B1729.toInt()
        )
    )

    val GITHUB_LIGHT: TerminalPaletteSpec = TerminalPaletteSpec(
        id = TerminalPaletteId.GITHUB_LIGHT,
        displayName = "GitHub Light",
        isLight = true,
        coreColors = TerminalCoreColors(
            defaultBg = 0xFFF6F8FA.toInt(),
            defaultFg = 0xFF1F2328.toInt(),
            cursorColor = 0xFF075CC2.toInt(),
            cursorTextColor = 0xFFF6F8FA.toInt(),
            scrollbarColor = 0xFF075CC2.toInt()
        ),
        ansi16 = intArrayOf(
            0xFF1F2328.toInt(),
            0xFFC21D29.toInt(),
            0xFF116329.toInt(),
            0xFF7A4D00.toInt(),
            0xFF085EC4.toInt(),
            0xFF6E3EC4.toInt(),
            0xFF136D75.toInt(),
            0xFF49515A.toInt(),
            0xFF59616B.toInt(),
            0xFF9E141F.toInt(),
            0xFF0B4E1E.toInt(),
            0xFF633E00.toInt(),
            0xFF054B9E.toInt(),
            0xFF592DA6.toInt(),
            0xFF0D575E.toInt(),
            0xFF0E1114.toInt()
        )
    )

    val NORD_FROST: TerminalPaletteSpec = TerminalPaletteSpec(
        id = TerminalPaletteId.NORD_FROST,
        displayName = "Nord Frost",
        isLight = false,
        coreColors = TerminalCoreColors(
            defaultBg = 0xFF2E3440.toInt(),
            defaultFg = 0xFFD8DEE9.toInt(),
            cursorColor = 0xFF88C0D0.toInt(),
            cursorTextColor = 0xFF2E3440.toInt(),
            scrollbarColor = 0xFF88C0D0.toInt()
        ),
        ansi16 = intArrayOf(
            0xFF3B4252.toInt(),
            0xFFEA8690.toInt(),
            0xFFA3BE8C.toInt(),
            0xFFEBCB8B.toInt(),
            0xFF81A1C1.toInt(),
            0xFFC498BC.toInt(),
            0xFF88C0D0.toInt(),
            0xFFE5E9F0.toInt(),
            0xFF4C566A.toInt(),
            0xFFF29BA4.toInt(),
            0xFFB5CF9E.toInt(),
            0xFFF3D79F.toInt(),
            0xFF95B4D4.toInt(),
            0xFFD5AAD0.toInt(),
            0xFF8FBCBB.toInt(),
            0xFFECEFF4.toInt()
        )
    )

    val GRUVBOX_DARK: TerminalPaletteSpec = TerminalPaletteSpec(
        id = TerminalPaletteId.GRUVBOX_DARK,
        displayName = "Gruvbox Dark",
        isLight = false,
        coreColors = TerminalCoreColors(
            defaultBg = 0xFF1D2021.toInt(),
            defaultFg = 0xFFEBDBB2.toInt(),
            cursorColor = 0xFFFABD2F.toInt(),
            cursorTextColor = 0xFF1D2021.toInt(),
            scrollbarColor = 0xFFFABD2F.toInt()
        ),
        ansi16 = intArrayOf(
            0xFF282828.toInt(),
            0xFFFB4934.toInt(),
            0xFFB8BB26.toInt(),
            0xFFFABD2F.toInt(),
            0xFF83A598.toInt(),
            0xFFD3869B.toInt(),
            0xFF8EC07C.toInt(),
            0xFFD5C4A1.toInt(),
            0xFF968778.toInt(),
            0xFFFF6E57.toInt(),
            0xFFC5C838.toInt(),
            0xFFFFD04A.toInt(),
            0xFF95B9AB.toInt(),
            0xFFE29BB0.toInt(),
            0xFF9FD18F.toInt(),
            0xFFFBF1C7.toInt()
        )
    )

    val TOKYO_NIGHT: TerminalPaletteSpec = TerminalPaletteSpec(
        id = TerminalPaletteId.TOKYO_NIGHT,
        displayName = "Tokyo Night",
        isLight = false,
        coreColors = TerminalCoreColors(
            defaultBg = 0xFF1A1B26.toInt(),
            defaultFg = 0xFFC0CAF5.toInt(),
            cursorColor = 0xFF7AA2F7.toInt(),
            cursorTextColor = 0xFF1A1B26.toInt(),
            scrollbarColor = 0xFF7AA2F7.toInt()
        ),
        ansi16 = intArrayOf(
            0xFF15161E.toInt(),
            0xFFF7768E.toInt(),
            0xFF9ECE6A.toInt(),
            0xFFE0AF68.toInt(),
            0xFF7AA2F7.toInt(),
            0xFFBB9AF7.toInt(),
            0xFF7DCFFF.toInt(),
            0xFFA9B1D6.toInt(),
            0xFF414868.toInt(),
            0xFFFF8DA3.toInt(),
            0xFFB1DF7E.toInt(),
            0xFFECC07E.toInt(),
            0xFF92B5FF.toInt(),
            0xFFCCAFFF.toInt(),
            0xFF94DCFF.toInt(),
            0xFFC0CAF5.toInt()
        )
    )

    val AMBER_PHOSPHOR: TerminalPaletteSpec = TerminalPaletteSpec(
        id = TerminalPaletteId.AMBER_PHOSPHOR,
        displayName = "Amber Phosphor",
        isLight = false,
        coreColors = TerminalCoreColors(
            defaultBg = 0xFF14100A.toInt(),
            defaultFg = 0xFFFFB84D.toInt(),
            cursorColor = 0xFFFFD166.toInt(),
            cursorTextColor = 0xFF14100A.toInt(),
            scrollbarColor = 0xFFFFD166.toInt()
        ),
        ansi16 = intArrayOf(
            0xFF241C10.toInt(),
            0xFFFF6B4A.toInt(),
            0xFFA8D96C.toInt(),
            0xFFFFB02E.toInt(),
            0xFF78B8D6.toInt(),
            0xFFE08CD0.toInt(),
            0xFF6CD4C4.toInt(),
            0xFFF0C27B.toInt(),
            0xFF6E5A42.toInt(),
            0xFFFF8A70.toInt(),
            0xFFBCE687.toInt(),
            0xFFFFCC66.toInt(),
            0xFF96CEF0.toInt(),
            0xFFEEAAE0.toInt(),
            0xFF8CE6D8.toInt(),
            0xFFFFE2A8.toInt()
        )
    )

    val EINK_MONOCHROME: TerminalPaletteSpec = TerminalPaletteSpec(
        id = TerminalPaletteId.EINK_MONOCHROME,
        displayName = "E-Ink Crisp Monochrome",
        isLight = true,
        coreColors = TerminalCoreColors(
            defaultBg = 0xFFFFFFFF.toInt(),
            defaultFg = 0xFF000000.toInt(),
            cursorColor = 0xFF000000.toInt(),
            cursorTextColor = 0xFFFFFFFF.toInt(),
            scrollbarColor = 0xFF000000.toInt()
        ),
        ansi16 = intArrayOf(
            0xFF000000.toInt(),
            0xFF1C1C1C.toInt(),
            0xFF262626.toInt(),
            0xFF303030.toInt(),
            0xFF141414.toInt(),
            0xFF2B2B2B.toInt(),
            0xFF363636.toInt(),
            0xFF4D4D4D.toInt(),
            0xFF595959.toInt(),
            0xFF101010.toInt(),
            0xFF212121.toInt(),
            0xFF2E2E2E.toInt(),
            0xFF181818.toInt(),
            0xFF242424.toInt(),
            0xFF3B3B3B.toInt(),
            0xFF080808.toInt()
        )
    )

    val EINK_KALEIDO: TerminalPaletteSpec = TerminalPaletteSpec(
        id = TerminalPaletteId.EINK_KALEIDO,
        displayName = "E-Ink Kaleido Overprint",
        isLight = true,
        coreColors = EINK_MONOCHROME.coreColors,
        ansi16 = EINK_MONOCHROME.ansi16
    )

    val defaultSpec: TerminalPaletteSpec = GRUVBOX_DARK

    val allSpecs: List<TerminalPaletteSpec> = listOf(
        CYBERDECK_DARK,
        BOOK_PAPER_WARM,
        BOOK_PAPER_IVORY,
        GRUVBOX_LIGHT,
        SOLARIZED_LIGHT,
        EVERFOREST_LIGHT,
        CATPPUCCIN_LATTE,
        ROSE_PINE_DAWN,
        GITHUB_LIGHT,
        EINK_MONOCHROME,
        EINK_KALEIDO,
        NORD_FROST,
        GRUVBOX_DARK,
        TOKYO_NIGHT,
        AMBER_PHOSPHOR
    )

    private val specsById: Map<TerminalPaletteId, TerminalPaletteSpec> = allSpecs.associateBy { it.id }

    fun specFor(id: TerminalPaletteId): TerminalPaletteSpec = specsById.getValue(id)
}

val LocalTerminalPalette = staticCompositionLocalOf {
    TerminalPaletteRegistry.specFor(TerminalPaletteId.GRUVBOX_DARK)
}

/**
 * Semantic cell-color token encoding and xterm-256 / 24-bit TrueColor ARGB resolution utilities.
 *
 * High byte `0xFF` denotes literal 24-bit TrueColor ARGB (`0xFFRRGGBB`), while non-`0xFF` high
 * bytes encode palette-independent semantic tokens (`SEMANTIC_DEFAULT_FG`, `SEMANTIC_DEFAULT_BG`,
 * and `SEMANTIC_INDEXED_BASE + 0..255`) so active screen and scrollback re-theme instantaneously.
 */
object AnsiPalette {
    const val DEFAULT_BG: Int = 0xFF0D1117.toInt()
    const val DEFAULT_FG: Int = 0xFFE6EDF3.toInt()
    const val CURSOR_COLOR: Int = 0xFF00F59B.toInt()

    const val FLAG_BOLD: Int = 1 shl 0
    const val FLAG_DIM: Int = 1 shl 1
    const val FLAG_ITALIC: Int = 1 shl 2
    const val FLAG_UNDERLINE: Int = 1 shl 3
    const val FLAG_INVERSE: Int = 1 shl 4
    const val FLAG_STRIKETHROUGH: Int = 1 shl 5
    const val FLAG_WIDE_CONT: Int = 1 shl 6
    const val FLAG_WIDE_WRAP_PAD: Int = 1 shl 7

    const val SEMANTIC_DEFAULT_FG: Int = 0x01000000
    const val SEMANTIC_DEFAULT_BG: Int = 0x02000000
    const val SEMANTIC_INDEXED_BASE: Int = 0x03000000
    const val SEMANTIC_DEFAULT_UNDERLINE: Int = 0x04000000

    const val EINK_KALEIDO_RED: Int = 0xFF990000.toInt()
    const val EINK_KALEIDO_GREEN: Int = 0xFF005522.toInt()
    const val EINK_KALEIDO_BLUE: Int = 0xFF003388.toInt()

    private const val TAG_MASK: Int = 0xFF000000.toInt()
    private const val TRUE_COLOR_TAG: Int = 0xFF000000.toInt()
    private const val CLASSIC_CURSOR_ALPHA: Int = 200
    private const val ENHANCED_CURSOR_ALPHA: Int = 224
    private const val LIGHT_IME_CAPSULE_LIFT_ALPHA: Int = 36
    private const val DARK_DIM_FG_WEIGHT: Float = 0.61f
    private const val LIGHT_DIM_FG_WEIGHT: Float = 0.72f
    private const val MIN_CUBE_PAPER_CONTRAST: Double = 3.2
    private const val MIN_EXPLICIT_BG_CONTRAST: Double = 3.5
    private const val MIN_STD_FALLBACK_CONTRAST: Double = 4.0
    private const val MONOCHROME_MIN_FG_CONTRAST: Double = 4.5
    private const val MONOCHROME_BODY_MIN_FG_CONTRAST: Double = 9.0
    private const val EINK_MUTED_MAX_CHROMA: Int = 42
    private const val EINK_MUTED_LUMA_MIN: Int = 70
    private const val EINK_MUTED_LUMA_MAX: Int = 180
    private const val EINK_ANSI_BRIGHT_BLACK: Int = 8
    private const val EINK_GRAY_RAMP_MUTED_START: Int = 238
    private const val EINK_GRAY_RAMP_MUTED_END: Int = 249
    private const val EINK_CUBE_START: Int = 16
    private const val EINK_LIGHT_PAPER_LUM_THRESHOLD: Double = 0.5
    private const val LUMA_WEIGHT_R: Int = 299
    private const val LUMA_WEIGHT_G: Int = 587
    private const val LUMA_WEIGHT_B: Int = 114
    private const val LUMA_DIVISOR: Int = 1000

    val COLORS_256: IntArray = IntArray(256).apply {
        // 0..7 Standard Cyberdeck ANSI colors
        this[0] = 0xFF161B22.toInt() // Black
        this[1] = 0xFFFF7B72.toInt() // Red
        this[2] = 0xFF3FB950.toInt() // Green
        this[3] = 0xFFD29922.toInt() // Amber/Yellow
        this[4] = 0xFF58A6FF.toInt() // Blue
        this[5] = 0xFFBC8CFF.toInt() // Magenta
        this[6] = 0xFF39C5CF.toInt() // Cyan
        this[7] = 0xFFB1BAC4.toInt() // White

        // 8..15 Bright ANSI colors
        this[8] = 0xFF484F58.toInt() // Bright Black
        this[9] = 0xFFFFA198.toInt() // Bright Red
        this[10] = 0xFF56D364.toInt() // Bright Neon Green
        this[11] = 0xFFE3B341.toInt() // Bright Amber
        this[12] = 0xFF79C0FF.toInt() // Bright Blue
        this[13] = 0xFFD2A8FF.toInt() // Bright Magenta
        this[14] = 0xFF56D4DD.toInt() // Bright Cyan
        this[15] = 0xFFF0F6FC.toInt() // Bright White

        // 16..231 6x6x6 Color Cube
        val steps = intArrayOf(0x00, 0x5F, 0x87, 0xAF, 0xD7, 0xFF)
        var idx = 16
        for (r in 0 until 6) {
            for (g in 0 until 6) {
                for (b in 0 until 6) {
                    this[idx++] = (0xFF shl 24) or (steps[r] shl 16) or (steps[g] shl 8) or steps[b]
                }
            }
        }

        // 232..255 24-step Grayscale ramp
        for (i in 0 until 24) {
            val v = 8 + i * 10
            this[232 + i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
    }

    fun packRgb(r: Int, g: Int, b: Int): Int =
        TRUE_COLOR_TAG or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    fun indexedColorToken(index: Int): Int = SEMANTIC_INDEXED_BASE or index.coerceIn(0, 255)

    fun isSemanticToken(colorOrToken: Int): Boolean = (colorOrToken and TAG_MASK) != TRUE_COLOR_TAG

    fun isDefaultFgToken(colorOrToken: Int): Boolean = colorOrToken == SEMANTIC_DEFAULT_FG

    fun isDefaultBgToken(colorOrToken: Int): Boolean = colorOrToken == SEMANTIC_DEFAULT_BG

    fun isDefaultUnderlineToken(colorOrToken: Int): Boolean = colorOrToken == SEMANTIC_DEFAULT_UNDERLINE

    fun isIndexedToken(colorOrToken: Int): Boolean = (colorOrToken and TAG_MASK) == SEMANTIC_INDEXED_BASE

    fun indexedTokenIndex(colorOrToken: Int): Int = colorOrToken and 0xFF

    fun resolveToken(token: Int, palette: TerminalPaletteSpec = TerminalPaletteRegistry.defaultSpec): Int = when {
        token == SEMANTIC_DEFAULT_FG -> palette.defaultFg
        token == SEMANTIC_DEFAULT_BG -> palette.defaultBg
        isIndexedToken(token) -> palette.colors256[token and 0xFF]
        !isSemanticToken(token) -> if (palette.isMonochrome) toMonochromeArgb(token) else token
        else -> palette.defaultFg
    }

    fun resolveForegroundColor(token: Int, palette: TerminalPaletteSpec = TerminalPaletteRegistry.defaultSpec): Int =
        resolveToken(token, palette)

    fun resolveBackgroundColor(token: Int, palette: TerminalPaletteSpec = TerminalPaletteRegistry.defaultSpec): Int =
        resolveToken(token, palette)

    fun isCellBackgroundDefault(bgToken: Int, fgToken: Int, flags: Int): Boolean {
        val effectiveToken = if ((flags and FLAG_INVERSE) != 0) fgToken else bgToken
        return effectiveToken == SEMANTIC_DEFAULT_BG
    }

    fun resolveCellBackgroundColor(
        fgToken: Int,
        bgToken: Int,
        flags: Int,
        palette: TerminalPaletteSpec = TerminalPaletteRegistry.defaultSpec
    ): Int {
        val effectiveToken = if ((flags and FLAG_INVERSE) != 0) fgToken else bgToken
        return resolveBackgroundColor(effectiveToken, palette)
    }

    fun resolveCellForegroundColor(
        fgToken: Int,
        bgToken: Int,
        flags: Int,
        isAtCursor: Boolean,
        palette: TerminalPaletteSpec = TerminalPaletteRegistry.defaultSpec
    ): Int {
        if (isAtCursor) return palette.cursorTextColor
        val inverse = (flags and FLAG_INVERSE) != 0
        val effectiveFgToken = if (inverse) bgToken else fgToken
        val effectiveBgToken = if (inverse) fgToken else bgToken
        var resolvedFg = resolveForegroundColor(effectiveFgToken, palette)
        val monoClamp = palette.isMonochrome && effectiveFgToken != effectiveBgToken
        val resolvedBg = if (monoClamp || (flags and FLAG_DIM) != 0) {
            resolveBackgroundColor(effectiveBgToken, palette)
        } else {
            0
        }
        if (isKaleidoPassThroughForeground(effectiveFgToken, flags, resolvedBg, palette)) {
            return effectiveFgToken
        }
        if (monoClamp) {
            val targetContrast = resolveMonochromeTargetContrast(effectiveFgToken, flags, resolvedBg, palette)
            resolvedFg = clampMonochromeContrast(resolvedFg, resolvedBg, targetContrast)
        }
        if ((flags and FLAG_DIM) == 0) return resolvedFg
        val dimmed = blendDimColor(resolvedFg, resolvedBg, palette.isLight)
        return if (monoClamp) {
            clampMonochromeContrast(dimmed, resolvedBg, MONOCHROME_MIN_FG_CONTRAST)
        } else {
            dimmed
        }
    }

    /**
     * Resolves a cell's foreground ARGB for Canvas rendering, protecting semantic text against
     * low-contrast explicit backgrounds (e.g. `htop` black-on-teal or white-on-blue on light paper)
     * and applying a hue-preserving minimum contrast floor to TrueColor glyphs on colored light
     * themes while leaving dark-theme TrueColor, already-legible light colors, and block-element
     * pixel graphics untouched.
     */
    fun resolveRenderedCellForeground(
        row: TerminalRow,
        col: Int,
        isAtCursor: Boolean,
        palette: TerminalPaletteSpec
    ): Int {
        if (isAtCursor) return palette.cursorTextColor
        val flags = row.flags[col].toInt()
        val inverse = (flags and FLAG_INVERSE) != 0
        val fgToken = if (inverse) row.bgColors[col] else row.fgColors[col]
        val bgToken = if (inverse) row.fgColors[col] else row.bgColors[col]
        val resolvedBg = resolveBackgroundColor(bgToken, palette)
        if (isKaleidoPassThroughForeground(fgToken, flags, resolvedBg, palette)) {
            return fgToken
        }
        val protectGlyph = fgToken != bgToken && !isBlockElement(row.codePoints[col])
        var resolvedFg = if (protectGlyph) {
            resolveProtectedCellForeground(fgToken, bgToken, flags, resolvedBg, palette)
        } else {
            resolveForegroundColor(fgToken, palette)
        }
        if ((flags and FLAG_DIM) != 0) {
            resolvedFg = applyDimContrast(resolvedFg, fgToken, resolvedBg, protectGlyph, palette)
        }
        return resolvedFg
    }

    /**
     * Resolves a cell's underline ARGB for Canvas rendering.
     * Falls back to [resolvedCellFg] when no explicit SGR 58 underline color is set or when the
     * cursor overlays the cell; otherwise applies the same palette/contrast protection used for
     * foreground ink against the cell's effective background.
     */
    fun resolveRenderedCellUnderlineColor(
        row: TerminalRow,
        col: Int,
        resolvedCellFg: Int,
        isAtCursor: Boolean,
        palette: TerminalPaletteSpec
    ): Int {
        val ulToken = row.underlineColors[col]
        if (isAtCursor || ulToken == SEMANTIC_DEFAULT_UNDERLINE) return resolvedCellFg
        val flags = row.flags[col].toInt()
        val inverse = (flags and FLAG_INVERSE) != 0
        val bgToken = if (inverse) row.fgColors[col] else row.bgColors[col]
        val resolvedBg = resolveBackgroundColor(bgToken, palette)
        val base = if (isKaleidoPassThroughForeground(ulToken, flags, resolvedBg, palette)) {
            ulToken
        } else {
            resolveProtectedCellForeground(ulToken, bgToken, flags, resolvedBg, palette)
        }
        return if ((flags and FLAG_DIM) != 0 && !isKaleidoPassThroughForeground(ulToken, flags, resolvedBg, palette)) {
            applyDimContrast(base, ulToken, resolvedBg, protectGlyph = true, palette = palette)
        } else {
            base
        }
    }

    private fun shouldGuardLightTrueColor(fgToken: Int, protectGlyph: Boolean, palette: TerminalPaletteSpec): Boolean =
        protectGlyph && palette.isLight && !palette.isMonochrome && !isSemanticToken(fgToken)

    private fun resolveProtectedCellForeground(
        fgToken: Int,
        bgToken: Int,
        flags: Int,
        resolvedBg: Int,
        palette: TerminalPaletteSpec
    ): Int {
        var resolvedFg = resolveForegroundColor(fgToken, palette)
        if (!palette.isMonochrome && bgToken != SEMANTIC_DEFAULT_BG) {
            resolvedFg = ensureContrastOnExplicitBg(resolvedFg, resolvedBg, fgToken, palette)
        }
        if (shouldGuardLightTrueColor(fgToken, protectGlyph = true, palette = palette)) {
            resolvedFg = LightThemeContrastGuard.ensureNormalContrast(resolvedFg, resolvedBg)
        }
        if (palette.isMonochrome) {
            val targetContrast = resolveMonochromeTargetContrast(fgToken, flags, resolvedBg, palette)
            resolvedFg = clampMonochromeContrast(resolvedFg, resolvedBg, targetContrast)
        }
        return resolvedFg
    }

    private fun applyDimContrast(
        fgArgb: Int,
        fgToken: Int,
        resolvedBg: Int,
        protectGlyph: Boolean,
        palette: TerminalPaletteSpec
    ): Int {
        val dimmed = blendDimColor(fgArgb, resolvedBg, palette.isLight)
        return when {
            palette.isMonochrome && protectGlyph ->
                clampMonochromeContrast(dimmed, resolvedBg, MONOCHROME_MIN_FG_CONTRAST)
            shouldGuardLightTrueColor(fgToken, protectGlyph, palette) ->
                LightThemeContrastGuard.ensureDimContrast(dimmed, resolvedBg)
            else -> dimmed
        }
    }

    internal fun isKaleidoAccentInkRgb(argb: Int): Boolean =
        argb == EINK_KALEIDO_RED || argb == EINK_KALEIDO_GREEN || argb == EINK_KALEIDO_BLUE

    private fun isKaleidoPassThroughForeground(
        fgToken: Int,
        flags: Int,
        resolvedBg: Int,
        palette: TerminalPaletteSpec
    ): Boolean = palette.isKaleidoAccent &&
        (flags and (FLAG_INVERSE or FLAG_DIM)) == 0 &&
        !isSemanticToken(fgToken) &&
        isKaleidoAccentInkRgb(fgToken) &&
        relativeLuminance(resolvedBg) > EINK_LIGHT_PAPER_LUM_THRESHOLD

    fun isEinkMutedForeground(
        fgToken: Int,
        flags: Int,
        palette: TerminalPaletteSpec = TerminalPaletteRegistry.EINK_MONOCHROME
    ): Boolean {
        if ((flags and FLAG_DIM) != 0) return true
        if ((flags and FLAG_BOLD) != 0) return false
        if (fgToken == SEMANTIC_DEFAULT_FG || fgToken == SEMANTIC_DEFAULT_BG) return false
        val rawRgb = when {
            isIndexedToken(fgToken) -> {
                val idx = indexedTokenIndex(fgToken)
                val isExplicitMutedIdx =
                    idx == EINK_ANSI_BRIGHT_BLACK ||
                        idx in EINK_GRAY_RAMP_MUTED_START..EINK_GRAY_RAMP_MUTED_END
                if (isExplicitMutedIdx) {
                    return true
                }
                palette.colors256[idx]
            }
            !isSemanticToken(fgToken) -> fgToken
            else -> return false
        }
        return isNeutralMidGrayRgb(rawRgb)
    }

    private fun isNeutralMidGrayRgb(argb: Int): Boolean {
        val r = channelR(argb)
        val g = channelG(argb)
        val b = channelB(argb)
        val luma = (LUMA_WEIGHT_R * r + LUMA_WEIGHT_G * g + LUMA_WEIGHT_B * b) / LUMA_DIVISOR
        val chroma = maxOf(r, g, b) - minOf(r, g, b)
        return chroma <= EINK_MUTED_MAX_CHROMA && luma in EINK_MUTED_LUMA_MIN..EINK_MUTED_LUMA_MAX
    }

    private fun resolveMonochromeTargetContrast(
        fgToken: Int,
        flags: Int,
        resolvedBg: Int,
        palette: TerminalPaletteSpec
    ): Double {
        val isDarkTextCandidate = !isEinkMutedForeground(fgToken, flags, palette) &&
            (!isIndexedToken(fgToken) || indexedTokenIndex(fgToken) >= EINK_CUBE_START) &&
            relativeLuminance(resolvedBg) > EINK_LIGHT_PAPER_LUM_THRESHOLD
        return if (isDarkTextCandidate) {
            MONOCHROME_BODY_MIN_FG_CONTRAST
        } else {
            MONOCHROME_MIN_FG_CONTRAST
        }
    }

    fun blendDimColor(fgArgb: Int, bgArgb: Int, isLight: Boolean): Int {
        val fgWeight = if (isLight) LIGHT_DIM_FG_WEIGHT else DARK_DIM_FG_WEIGHT
        return compositeOver(fgArgb, bgArgb, (fgWeight * 255f).roundToInt().coerceIn(0, 255))
    }

    fun compositeOver(foregroundArgb: Int, backgroundArgb: Int, alpha: Int = 255): Int {
        val t = alpha.coerceIn(0, 255) / 255f
        val r = (channelR(foregroundArgb) * t + channelR(backgroundArgb) * (1f - t)).roundToInt().coerceIn(0, 255)
        val g = (channelG(foregroundArgb) * t + channelG(backgroundArgb) * (1f - t)).roundToInt().coerceIn(0, 255)
        val b = (channelB(foregroundArgb) * t + channelB(backgroundArgb) * (1f - t)).roundToInt().coerceIn(0, 255)
        return packRgb(r, g, b)
    }

    fun relativeLuminance(argb: Int): Double {
        val r = linearizeChannel(channelR(argb))
        val g = linearizeChannel(channelG(argb))
        val b = linearizeChannel(channelB(argb))
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    fun contrastRatio(foregroundArgb: Int, backgroundArgb: Int): Double {
        val l1 = relativeLuminance(foregroundArgb)
        val l2 = relativeLuminance(backgroundArgb)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }

    internal fun cursorAlphaFor(id: TerminalPaletteId): Int = when (id) {
        TerminalPaletteId.EINK_MONOCHROME,
        TerminalPaletteId.EINK_KALEIDO -> 255
        TerminalPaletteId.CYBERDECK_DARK -> CLASSIC_CURSOR_ALPHA
        else -> ENHANCED_CURSOR_ALPHA
    }

    internal fun imePreviewFor(
        id: TerminalPaletteId,
        isLight: Boolean,
        coreColors: TerminalCoreColors
    ): TerminalImePreviewPalette = when {
        id == TerminalPaletteId.EINK_MONOCHROME ||
            id == TerminalPaletteId.EINK_KALEIDO -> TerminalImePreviewPalette(
            background = 0xFFFFFFFF.toInt(),
            border = 0xFF000000.toInt(),
            underline = 0xFF000000.toInt(),
            primaryText = 0xFF000000.toInt(),
            secondaryText = 0xFF262626.toInt()
        )
        isLight -> {
            val liftedBg = compositeOver(0xFFFFFFFF.toInt(), coreColors.defaultBg, LIGHT_IME_CAPSULE_LIFT_ALPHA)
            TerminalImePreviewPalette(
                background = (0xF5 shl 24) or (liftedBg and 0x00FFFFFF),
                border = (0xCC shl 24) or (coreColors.cursorColor and 0x00FFFFFF),
                underline = coreColors.cursorColor,
                primaryText = coreColors.defaultFg,
                secondaryText = coreColors.cursorColor
            )
        }
        id == TerminalPaletteId.CYBERDECK_DARK -> TerminalImePreviewPalette(
            background = 0xF0081624.toInt(),
            border = 0xAA38F3FF.toInt(),
            underline = 0xFF00F0FF.toInt(),
            primaryText = 0xFFF2FEFF.toInt(),
            secondaryText = 0xFF7AF5FF.toInt()
        )
        else -> TerminalImePreviewPalette(
            background = (0xF2 shl 24) or (coreColors.defaultBg and 0x00FFFFFF),
            border = (0xBB shl 24) or (coreColors.cursorColor and 0x00FFFFFF),
            underline = coreColors.cursorColor,
            primaryText = coreColors.defaultFg,
            secondaryText = coreColors.cursorColor
        )
    }

    fun toMonochromeArgb(argb: Int): Int {
        val r = channelR(argb)
        val g = channelG(argb)
        val b = channelB(argb)
        if (r == g && g == b) return packRgb(r, r, r)
        val gray = delinearizeChannel(relativeLuminance(argb))
        return packRgb(gray, gray, gray)
    }

    fun clampMonochromeContrast(fgArgb: Int, bgArgb: Int, minContrast: Double = MONOCHROME_MIN_FG_CONTRAST): Int {
        val monoFg = toMonochromeArgb(fgArgb)
        val monoBg = toMonochromeArgb(bgArgb)
        if (contrastRatio(monoFg, monoBg) >= minContrast) return monoFg

        val blackContrast = contrastRatio(0xFF000000.toInt(), monoBg)
        val whiteContrast = contrastRatio(0xFFFFFFFF.toInt(), monoBg)
        val anchorGray = if (blackContrast >= whiteContrast) 0 else 255
        val anchorArgb = packRgb(anchorGray, anchorGray, anchorGray)
        if (max(blackContrast, whiteContrast) < minContrast) return anchorArgb

        val fgGray = channelR(monoFg)
        var lo = 0f
        var hi = 1f
        repeat(12) {
            val mid = (lo + hi) * 0.5f
            val candGray = (anchorGray + (fgGray - anchorGray) * mid).roundToInt().coerceIn(0, 255)
            val candArgb = packRgb(candGray, candGray, candGray)
            if (contrastRatio(candArgb, monoBg) >= minContrast) {
                lo = mid
            } else {
                hi = mid
            }
        }
        val bestGray = (anchorGray + (fgGray - anchorGray) * lo).roundToInt().coerceIn(0, 255)
        val bestArgb = packRgb(bestGray, bestGray, bestGray)
        return if (contrastRatio(bestArgb, monoBg) >= minContrast) bestArgb else anchorArgb
    }

    internal fun buildColors256(
        ansi16: IntArray,
        defaultBg: Int,
        isLight: Boolean,
        isMonochrome: Boolean = false
    ): IntArray {
        val out = IntArray(256)
        for (i in 0 until 16) {
            out[i] = ansi16[i]
        }
        if (isMonochrome) {
            for (i in 16 until 256) {
                out[i] = toMonochromeArgb(COLORS_256[i])
            }
            return out
        }
        if (!isLight) {
            for (i in 16 until 256) {
                out[i] = COLORS_256[i]
            }
            return out
        }
        for (i in 16 until 232) {
            out[i] = darkenForLightPaper(COLORS_256[i], defaultBg, MIN_CUBE_PAPER_CONTRAST)
        }
        val lightEnd = darkenForLightPaper(packRgb(138, 128, 116), defaultBg, MIN_CUBE_PAPER_CONTRAST)
        val endR = channelR(lightEnd)
        val endG = channelG(lightEnd)
        val endB = channelB(lightEnd)
        for (step in 0 until 24) {
            val t = step / 23f
            val r = (30f + t * (endR - 30)).roundToInt()
            val g = (26f + t * (endG - 26)).roundToInt()
            val b = (22f + t * (endB - 22)).roundToInt()
            out[232 + step] = darkenForLightPaper(packRgb(r, g, b), defaultBg, MIN_CUBE_PAPER_CONTRAST)
        }
        return out
    }

    private fun ensureContrastOnExplicitBg(fgArgb: Int, bgArgb: Int, fgToken: Int, palette: TerminalPaletteSpec): Int {
        if (!isSemanticToken(fgToken) || contrastRatio(fgArgb, bgArgb) >= MIN_EXPLICIT_BG_CONTRAST) {
            return fgArgb
        }
        if (isIndexedToken(fgToken)) {
            val idx = indexedTokenIndex(fgToken)
            if (idx >= 16) {
                val standardColor = COLORS_256[idx]
                if (contrastRatio(standardColor, bgArgb) >= MIN_STD_FALLBACK_CONTRAST) {
                    return standardColor
                }
            }
        }
        val fgContrast = contrastRatio(palette.defaultFg, bgArgb)
        val bgContrast = contrastRatio(palette.defaultBg, bgArgb)
        return if (fgContrast >= bgContrast) palette.defaultFg else palette.defaultBg
    }

    private fun darkenForLightPaper(argb: Int, paperBg: Int, minContrast: Double): Int {
        if (contrastRatio(argb, paperBg) >= minContrast) return argb
        val inkR = 35
        val inkG = 30
        val inkB = 26
        val srcR = channelR(argb)
        val srcG = channelG(argb)
        val srcB = channelB(argb)
        var lo = 0f
        var hi = 1f
        repeat(16) {
            val mid = (lo + hi) * 0.5f
            val cand = packRgb(
                (inkR + (srcR - inkR) * mid).roundToInt(),
                (inkG + (srcG - inkG) * mid).roundToInt(),
                (inkB + (srcB - inkB) * mid).roundToInt()
            )
            if (contrastRatio(cand, paperBg) >= minContrast) {
                lo = mid
            } else {
                hi = mid
            }
        }
        return packRgb(
            (inkR + (srcR - inkR) * lo).roundToInt(),
            (inkG + (srcG - inkG) * lo).roundToInt(),
            (inkB + (srcB - inkB) * lo).roundToInt()
        )
    }

    private fun isBlockElement(cp: Int): Boolean = cp in 0x2580..0x259F

    internal fun channelR(argb: Int): Int = (argb ushr 16) and 0xFF

    internal fun channelG(argb: Int): Int = (argb ushr 8) and 0xFF

    internal fun channelB(argb: Int): Int = argb and 0xFF

    private fun linearizeChannel(channel: Int): Double {
        val s = channel / 255.0
        return if (s <= 0.04045) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
    }

    private fun delinearizeChannel(linear: Double): Int {
        val c = linear.coerceIn(0.0, 1.0)
        val s = if (c <= 0.0031308) c * 12.92 else 1.055 * c.pow(1.0 / 2.4) - 0.055
        return (s * 255.0).roundToInt().coerceIn(0, 255)
    }

    internal fun rawRgbForDiffToken(token: Int): Int? = when {
        isIndexedToken(token) -> COLORS_256[indexedTokenIndex(token)]
        !isSemanticToken(token) -> token
        else -> null
    }
}

enum class EinkDiffKind(val kaleidoColor: Int) {
    ADD(AnsiPalette.EINK_KALEIDO_GREEN),
    REMOVE(AnsiPalette.EINK_KALEIDO_RED),
    HUNK(AnsiPalette.EINK_KALEIDO_BLUE)
}

data class EinkDiffRowHighlight(
    val kind: EinkDiffKind,
    val markerStartCol: Int,
    val markerEndColExcl: Int,
    val sideBarCol: Int? = null,
    val drawSideBorder: Boolean = false
) {
    fun isMarkerCol(col: Int): Boolean = col in markerStartCol until markerEndColExcl || col == sideBarCol
}

/**
 * Classifies visible diff rows for Kaleido Color E-Ink overprint mode while keeping
 * diff body code strictly neutral monochrome on #FFFFFF paper.
 */
object EinkDiffMarkerDetector {
    private enum class DiffHue {
        RED,
        GREEN,
        BLUE_CYAN
    }

    private data class PrefixScan(
        val contentCol: Int,
        val coloredBar: Pair<Int, DiffHue>?
    )

    private data class DiffLineState(
        var inDiffContext: Boolean = false,
        var inUncoloredHunk: Boolean = false,
        var hunkBaseCol: Int? = null
    )

    private const val FG_RED_MIN: Int = 85
    private const val FG_RED_G_DELTA: Int = 32
    private const val FG_RED_B_DELTA: Int = 24
    private const val FG_GREEN_MIN: Int = 75
    private const val FG_GREEN_R_DELTA: Int = 28
    private const val FG_GREEN_B_DELTA: Int = 18
    private const val FG_BLUE_MIN: Int = 85
    private const val FG_BLUE_R_DELTA: Int = 25
    private const val BG_RED_MIN: Int = 32
    private const val BG_RED_G_DELTA: Int = 14
    private const val BG_RED_B_DELTA: Int = 12
    private const val BG_RED_STRONG_DELTA: Int = 16
    private const val BG_RED_BLUE_SLOP: Int = 6
    private const val BG_GREEN_MIN: Int = 30
    private const val BG_GREEN_R_DELTA: Int = 12
    private const val BG_GREEN_B_DELTA: Int = 6
    private const val BG_BLUE_MIN: Int = 36
    private const val BG_BLUE_R_DELTA: Int = 14
    private const val RATIO_THREE: Int = 3
    private const val RATIO_TWO: Int = 2
    private const val MIN_UNIFORM_DIFF_RULE_LEN: Int = 4
    private const val MAX_LINE_NUM_DIGITS: Int = 6
    private const val LINE_NUM_TOKEN_PASSES: Int = 2
    private const val PROBE_CHAR_LIMIT: Int = 64
    private const val FILE_HDR_LOOKAHEAD_LEN: Int = 8
    private const val FILE_HDR_PREFIX_LEN: Int = 4
    private const val FILE_HDR_MARKER_LEN: Int = 3
    private const val ANSI_RED: Int = 1
    private const val ANSI_GREEN: Int = 2
    private const val ANSI_BLUE: Int = 4
    private const val ANSI_CYAN: Int = 6
    private const val ANSI_BRIGHT_RED: Int = 9
    private const val ANSI_BRIGHT_GREEN: Int = 10
    private const val ANSI_BRIGHT_BLUE: Int = 12
    private const val ANSI_BRIGHT_CYAN: Int = 14
    private const val BYTE_MASK: Int = 0xFF
    private const val SHIFT_R: Int = 16
    private const val SHIFT_G: Int = 8
    private val DIFF_METADATA_PREFIXES = listOf(
        "index ",
        "new file ",
        "deleted file ",
        "old mode ",
        "new mode ",
        "rename ",
        "similarity ",
        "copy from ",
        "copy to ",
        "Binary files "
    )

    fun detectVisibleDiffRows(
        buffer: TerminalScreenBuffer,
        rowsCount: Int,
        scrollOffset: Int
    ): Array<EinkDiffRowHighlight?> {
        val visibleRows = List(rowsCount) { r -> buffer.getVisibleRow(r, scrollOffset) }
        return detectRows(visibleRows)
    }

    fun detectRows(rows: List<TerminalRow>): Array<EinkDiffRowHighlight?> {
        val out = arrayOfNulls<EinkDiffRowHighlight>(rows.size)
        val state = DiffLineState()
        for (r in rows.indices) {
            out[r] = classifyRow(rows, r, state, out)
        }
        return out
    }

    private fun classifyRow(
        rows: List<TerminalRow>,
        r: Int,
        state: DiffLineState,
        out: Array<EinkDiffRowHighlight?>
    ): EinkDiffRowHighlight? {
        val row = rows[r]
        if (row.cols <= 0) return null
        detectWrappedContinuation(rows, r, out)?.let { return it }

        val prefix = scanRowPrefix(row)
        val c = prefix.contentCol
        if (c >= row.cols) {
            val bar = prefix.coloredBar
            if (bar != null) {
                state.inDiffContext = true
                state.inUncoloredHunk = false
                return highlightFromColoredBar(bar)
            }
            if (!state.inUncoloredHunk) {
                state.inDiffContext = false
            }
            return null
        }

        val tail = rowSlice(row, c, minOf(row.cols, c + PROBE_CHAR_LIMIT)).trimEnd()
        if (isDiffCommandStart(tail)) {
            state.resetOnDiffStart()
            return null
        }

        val prevKind = if (r > 0) out[r - 1]?.kind else null
        return matchHunkOrHeaderOrLine(rows, r, prefix, tail, state, prevKind)
            ?: handleFallbackRow(prefix.coloredBar, row, tail, state)
    }

    private fun DiffLineState.resetOnDiffStart() {
        inDiffContext = true
        inUncoloredHunk = false
        hunkBaseCol = null
    }

    private fun isDiffCommandStart(tail: String): Boolean =
        tail.startsWith("diff --git ") || tail.startsWith("diff -u ")

    private fun isDiffMetadataLine(tail: String): Boolean = DIFF_METADATA_PREFIXES.any { tail.startsWith(it) }

    private fun isDecorativeBannerTail(rest: String): Boolean =
        rest.endsWith("---") || rest.endsWith("+++") || rest.endsWith("===")

    @Suppress("LongParameterList")
    private fun matchHunkOrHeaderOrLine(
        rows: List<TerminalRow>,
        r: Int,
        prefix: PrefixScan,
        tail: String,
        state: DiffLineState,
        prevKind: EinkDiffKind?
    ): EinkDiffRowHighlight? {
        val row = rows[r]
        val c = prefix.contentCol
        tryMatchHunkHeader(row, c, row.cols, tail)?.let { hunk ->
            state.inDiffContext = true
            state.inUncoloredHunk = true
            state.hunkBaseCol = c
            return hunk
        }
        tryMatchDiffFileHeader(rows, r, c, tail, state, prefix.coloredBar?.first)?.let { hdr ->
            state.inDiffContext = true
            state.inUncoloredHunk = false
            state.hunkBaseCol = null
            return hdr
        }
        tryMatchDiffLine(row, prefix, tail, state, prevKind)?.let { lineHighlight ->
            state.inDiffContext = true
            if (state.hunkBaseCol != c) {
                state.inUncoloredHunk = false
            }
            return lineHighlight
        }
        return null
    }

    private fun handleFallbackRow(
        coloredBar: Pair<Int, DiffHue>?,
        row: TerminalRow,
        tail: String,
        state: DiffLineState
    ): EinkDiffRowHighlight? {
        if (coloredBar != null) {
            state.inDiffContext = true
            state.inUncoloredHunk = false
            return highlightFromColoredBar(coloredBar)
        }
        if (state.inUncoloredHunk) {
            val bc = state.hunkBaseCol
            val baseCp = if (bc != null && bc < row.cols) row.codePoints[bc] else -1
            if (baseCp != ' '.code && baseCp != '\\'.code) {
                state.inUncoloredHunk = false
                state.hunkBaseCol = null
                if (!isDiffMetadataLine(tail)) {
                    state.inDiffContext = false
                }
            }
        } else if (!isDiffMetadataLine(tail)) {
            state.inDiffContext = false
        }
        return null
    }

    private fun detectWrappedContinuation(
        rows: List<TerminalRow>,
        r: Int,
        out: Array<EinkDiffRowHighlight?>
    ): EinkDiffRowHighlight? {
        if (r <= 0 || !rows[r - 1].wrapped) return null
        val prev = out[r - 1] ?: return null
        val isChange = prev.kind == EinkDiffKind.ADD || prev.kind == EinkDiffKind.REMOVE
        return EinkDiffRowHighlight(
            kind = prev.kind,
            markerStartCol = 0,
            markerEndColExcl = 0,
            sideBarCol = null,
            drawSideBorder = isChange
        )
    }

    private fun highlightFromColoredBar(bar: Pair<Int, DiffHue>): EinkDiffRowHighlight = EinkDiffRowHighlight(
        kind = hueToKind(bar.second),
        markerStartCol = bar.first,
        markerEndColExcl = bar.first + 1,
        drawSideBorder = true
    )

    private fun scanRowPrefix(row: TerminalRow): PrefixScan {
        val cols = row.cols
        var c = skipSpaces(row, 0)
        var coloredBar = readColoredThickBar(row, c)
        if (c < cols && (isThickSideBar(row.codePoints[c]) || isBoxBorder(row.codePoints[c]))) {
            c = skipSpaces(row, c + 1)
            if (coloredBar == null) {
                coloredBar = readColoredThickBar(row, c)
                if (coloredBar != null) {
                    c = skipSpaces(row, c + 1)
                }
            }
        }
        return PrefixScan(skipLineNumberPrefixes(row, c), coloredBar)
    }

    private fun skipSpaces(row: TerminalRow, startCol: Int): Int {
        var c = startCol
        while (c < row.cols && isSpaceCell(row, c)) c++
        return c
    }

    private fun readColoredThickBar(row: TerminalRow, col: Int): Pair<Int, DiffHue>? {
        if (col >= row.cols || !isThickSideBar(row.codePoints[col])) return null
        return cellDiffHue(row, col)?.let { col to it }
    }

    private fun skipLineNumberPrefixes(row: TerminalRow, startCol: Int): Int {
        var c = startCol
        repeat(LINE_NUM_TOKEN_PASSES) {
            c = skipSingleLineNumberToken(row, c) ?: return c
        }
        return c
    }

    private fun skipSingleLineNumberToken(row: TerminalRow, startCol: Int): Int? {
        val cols = row.cols
        var c = startCol
        var digits = 0
        while (c < cols && digits < MAX_LINE_NUM_DIGITS && row.codePoints[c] in '0'.code..'9'.code) {
            digits++
            c++
        }
        if (digits == 0) return null
        var afterNum = c
        var hadSep = false
        val scan = skipSpaces(row, c)
        if (scan < cols && isLineNumSeparator(row.codePoints[scan])) {
            c = scan + 1
            afterNum = c
            hadSep = true
        }
        c = skipSpaces(row, c)
        val nextCp = if (c < cols) row.codePoints[c] else -1
        return if (!hadSep && c == afterNum && nextCp != '+'.code && nextCp != '-'.code) null else c
    }

    private fun isLineNumSeparator(cp: Int): Boolean = cp == ':'.code || cp == '|'.code || cp == '│'.code

    private fun tryMatchHunkHeader(row: TerminalRow, c: Int, cols: Int, tail: String): EinkDiffRowHighlight? {
        if (!tail.startsWith("@@ ")) return null
        val rest = tail.removePrefix("@@ ")
        val closeRel = rest.indexOf(" @@")
        if (closeRel < 0) return null
        val hue = cellDiffHue(row, c)
        val range = rest.substring(0, closeRel).trim()
        val looksUnified = range.startsWith("-") && range.contains('+')
        if (hue != DiffHue.BLUE_CYAN && !looksUnified) return null
        val endCol = minOf(cols, c + FILE_HDR_MARKER_LEN + rest.substring(0, closeRel).length + FILE_HDR_MARKER_LEN)
        return EinkDiffRowHighlight(
            kind = EinkDiffKind.HUNK,
            markerStartCol = c,
            markerEndColExcl = endCol
        )
    }

    @Suppress("LongParameterList")
    private fun tryMatchDiffFileHeader(
        rows: List<TerminalRow>,
        r: Int,
        c: Int,
        tail: String,
        state: DiffLineState,
        sideBarCol: Int?
    ): EinkDiffRowHighlight? {
        if (!tail.startsWith("--- ") && !tail.startsWith("+++ ")) return null
        val row = rows[r]
        val isAdd = tail.startsWith("+++ ")
        val rest = tail.substring(FILE_HDR_PREFIX_LEN).trim()
        if (rest.isEmpty()) return null
        val hasPathShape = matchesFileHeaderPathShape(rows, r, c, isAdd, rest, state)
        val wantHue = if (isAdd) DiffHue.GREEN else DiffHue.RED
        val colorMatches = !state.inUncoloredHunk && cellDiffHue(row, c) == wantHue
        if (!colorMatches && !hasPathShape) return null
        return EinkDiffRowHighlight(
            kind = if (isAdd) EinkDiffKind.ADD else EinkDiffKind.REMOVE,
            markerStartCol = c,
            markerEndColExcl = minOf(row.cols, c + FILE_HDR_MARKER_LEN),
            sideBarCol = sideBarCol,
            drawSideBorder = true
        )
    }

    @Suppress("LongParameterList")
    private fun matchesFileHeaderPathShape(
        rows: List<TerminalRow>,
        r: Int,
        c: Int,
        isAdd: Boolean,
        rest: String,
        state: DiffLineState
    ): Boolean {
        if (isDecorativeBannerTail(rest)) return false
        val pairedNextAdd = !isAdd && rowStartsWithToken(rows.getOrNull(r + 1), c, "+++ ")
        val pairedNextHunk = pairedNextAdd && rowStartsWithToken(rows.getOrNull(r + 2), c, "@@ ")
        if (pairedNextHunk) return true
        if (state.inUncoloredHunk) return false
        return rest.startsWith("a/") ||
            rest.startsWith("b/") ||
            rest.startsWith("/dev/null") ||
            pairedNextAdd ||
            state.inDiffContext
    }

    private fun rowStartsWithToken(row: TerminalRow?, c: Int, token: String): Boolean {
        if (row == null || c >= row.cols) return false
        return rowSlice(row, c, minOf(row.cols, c + FILE_HDR_LOOKAHEAD_LEN)).startsWith(token)
    }

    private fun tryMatchDiffLine(
        row: TerminalRow,
        prefix: PrefixScan,
        tail: String,
        state: DiffLineState,
        prevKind: EinkDiffKind?
    ): EinkDiffRowHighlight? {
        val c = prefix.contentCol
        val cp = row.codePoints[c]
        if (cp != '+'.code && cp != '-'.code) return null
        val isAdd = cp == '+'.code
        val sameNext = c + 1 < row.cols && row.codePoints[c + 1] == cp
        val decorativeBanner = tail.length > FILE_HDR_PREFIX_LEN &&
            isDecorativeBannerTail(tail.substring(FILE_HDR_PREFIX_LEN).trim())
        val colorMatches = hasMatchingDiffHue(row, c, isAdd, prefix.coloredBar)
        val uncoloredOk = isUncoloredHunkDiffLine(row, c, state)
        val confirmed = isDiffLineConfirmed(
            sameNext = sameNext,
            uniformRule = sameNext && isUniformMarkerRule(tail, if (isAdd) '+' else '-'),
            decorativeBanner = decorativeBanner,
            tailLength = tail.length,
            colorMatches = colorMatches,
            uncoloredOk = uncoloredOk,
            state = state,
            prevKind = prevKind
        )
        if (!confirmed) return null
        return EinkDiffRowHighlight(
            kind = if (isAdd) EinkDiffKind.ADD else EinkDiffKind.REMOVE,
            markerStartCol = c,
            markerEndColExcl = c + 1,
            sideBarCol = prefix.coloredBar?.first,
            drawSideBorder = true
        )
    }

    @Suppress("LongParameterList")
    private fun isDiffLineConfirmed(
        sameNext: Boolean,
        uniformRule: Boolean,
        decorativeBanner: Boolean,
        tailLength: Int,
        colorMatches: Boolean,
        uncoloredOk: Boolean,
        state: DiffLineState,
        prevKind: EinkDiffKind?
    ): Boolean {
        if (!sameNext) return colorMatches || uncoloredOk
        val inDiffOrPrev = state.inDiffContext ||
            prevKind == EinkDiffKind.ADD ||
            prevKind == EinkDiffKind.REMOVE
        val uncoloredDouble = uncoloredOk &&
            !decorativeBanner &&
            (!uniformRule || tailLength >= MIN_UNIFORM_DIFF_RULE_LEN)
        val coloredDouble = colorMatches && inDiffOrPrev && (!uniformRule || state.inUncoloredHunk)
        return uncoloredDouble || coloredDouble
    }

    private fun hasMatchingDiffHue(row: TerminalRow, c: Int, isAdd: Boolean, coloredBar: Pair<Int, DiffHue>?): Boolean {
        val wantHue = if (isAdd) DiffHue.GREEN else DiffHue.RED
        return classifyDiffTokenHue(row.fgColors[c], isBg = false) == wantHue ||
            classifyDiffTokenHue(row.bgColors[c], isBg = true) == wantHue ||
            coloredBar?.second == wantHue
    }

    private fun isUncoloredHunkDiffLine(row: TerminalRow, c: Int, state: DiffLineState): Boolean =
        state.inUncoloredHunk &&
            state.hunkBaseCol == c &&
            classifyDiffTokenHue(row.fgColors[c], isBg = false) == null &&
            classifyDiffTokenHue(row.bgColors[c], isBg = true) == null

    private fun isUniformMarkerRule(tail: String, markerCh: Char): Boolean =
        tail.all { it == markerCh || it.isWhitespace() }

    private fun hueToKind(hue: DiffHue): EinkDiffKind = when (hue) {
        DiffHue.GREEN -> EinkDiffKind.ADD
        DiffHue.RED -> EinkDiffKind.REMOVE
        DiffHue.BLUE_CYAN -> EinkDiffKind.HUNK
    }

    private fun cellDiffHue(row: TerminalRow, col: Int): DiffHue? =
        classifyDiffTokenHue(row.fgColors[col], isBg = false)
            ?: classifyDiffTokenHue(row.bgColors[col], isBg = true)

    private fun classifyDiffTokenHue(token: Int, isBg: Boolean): DiffHue? {
        if (AnsiPalette.isIndexedToken(token)) {
            val idx = AnsiPalette.indexedTokenIndex(token)
            return when (idx) {
                ANSI_RED, ANSI_BRIGHT_RED -> DiffHue.RED
                ANSI_GREEN, ANSI_BRIGHT_GREEN -> DiffHue.GREEN
                ANSI_BLUE, ANSI_CYAN, ANSI_BRIGHT_BLUE, ANSI_BRIGHT_CYAN -> DiffHue.BLUE_CYAN
                else -> classifyRgbHue(AnsiPalette.COLORS_256[idx], isBg)
            }
        }
        val rgb = AnsiPalette.rawRgbForDiffToken(token) ?: return null
        return classifyRgbHue(rgb, isBg)
    }

    private fun classifyRgbHue(rgb: Int, isBg: Boolean): DiffHue? {
        val r = (rgb ushr SHIFT_R) and BYTE_MASK
        val g = (rgb ushr SHIFT_G) and BYTE_MASK
        val b = rgb and BYTE_MASK
        return if (isBg) classifyBgRgbHue(r, g, b) else classifyFgRgbHue(r, g, b)
    }

    private fun classifyBgRgbHue(r: Int, g: Int, b: Int): DiffHue? {
        val isRedBg = r >= BG_RED_MIN &&
            r >= g + BG_RED_G_DELTA &&
            r >= b + BG_RED_B_DELTA &&
            (g * RATIO_THREE <= r * RATIO_TWO || (r >= g + BG_RED_STRONG_DELTA && b <= g + BG_RED_BLUE_SLOP))
        return when {
            isRedBg -> DiffHue.RED
            g >= BG_GREEN_MIN && g >= r + BG_GREEN_R_DELTA && g >= b + BG_GREEN_B_DELTA -> DiffHue.GREEN
            b >= BG_BLUE_MIN && b >= r + BG_BLUE_R_DELTA && b >= g -> DiffHue.BLUE_CYAN
            else -> null
        }
    }

    private fun classifyFgRgbHue(r: Int, g: Int, b: Int): DiffHue? = when {
        r >= FG_RED_MIN && r >= g + FG_RED_G_DELTA && r >= b + FG_RED_B_DELTA && g * RATIO_THREE <= r * RATIO_TWO ->
            DiffHue.RED
        g >= FG_GREEN_MIN && g >= r + FG_GREEN_R_DELTA && g >= b + FG_GREEN_B_DELTA -> DiffHue.GREEN
        b >= FG_BLUE_MIN && b >= r + FG_BLUE_R_DELTA -> DiffHue.BLUE_CYAN
        else -> null
    }

    private fun isSpaceCell(row: TerminalRow, c: Int): Boolean =
        (row.flags[c].toInt() and AnsiPalette.FLAG_WIDE_CONT) == 0 &&
            (row.codePoints[c] == ' '.code || row.codePoints[c] == 0)

    private fun isThickSideBar(cp: Int): Boolean =
        cp == '▎'.code || cp == '▌'.code || cp == '▍'.code || cp == '▏'.code ||
            cp == '▕'.code || cp == '▊'.code || cp == '▉'.code || cp == '█'.code

    private fun isBoxBorder(cp: Int): Boolean = cp == '│'.code || cp == '┃'.code || cp == '|'.code

    private fun rowSlice(row: TerminalRow, startCol: Int, endColExcl: Int): String {
        val sb = StringBuilder(endColExcl - startCol)
        for (c in startCol until endColExcl) {
            if ((row.flags[c].toInt() and AnsiPalette.FLAG_WIDE_CONT) != 0) continue
            val cp = row.codePoints[c]
            val safe = if (cp <= 0) ' '.code else cp
            if (isValidUnicodeCodePoint(safe)) sb.appendUnicodeCodePoint(safe)
        }
        return sb.toString()
    }
}
