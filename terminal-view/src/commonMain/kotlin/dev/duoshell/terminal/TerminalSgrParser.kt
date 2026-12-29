/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.terminal

internal class SgrStyleState(
    var fg: Int = AnsiPalette.SEMANTIC_DEFAULT_FG,
    var bg: Int = AnsiPalette.SEMANTIC_DEFAULT_BG,
    var underline: Int = AnsiPalette.SEMANTIC_DEFAULT_UNDERLINE,
    var flags: Int = 0
) {
    fun reset() {
        fg = AnsiPalette.SEMANTIC_DEFAULT_FG
        bg = AnsiPalette.SEMANTIC_DEFAULT_BG
        underline = AnsiPalette.SEMANTIC_DEFAULT_UNDERLINE
        flags = 0
    }
}

/**
 * Parses semicolon- and ITU T.416 colon-delimited SGR parameter strings (including `38`/`48`/`58`
 * extended foreground, background, and underline colors, `59` underline reset, and `4:<style>`
 * underline sub-parameters, where `4:0` clears `FLAG_UNDERLINE` and non-zero sub-styles flatten to
 * standard `FLAG_UNDERLINE`) without leaking sub-parameters into standalone SGR codes.
 */
internal object TerminalSgrParser {
    fun apply(cleanParams: String, state: SgrStyleState) {
        if (cleanParams.isEmpty()) {
            state.reset()
            return
        }
        val groups = cleanParams.split(';')
        var i = 0
        while (i < groups.size) {
            val group = groups[i]
            if (group.indexOf(':') >= 0) {
                applyColonSgrGroup(group, state)
                i++
            } else {
                i += applySemicolonSgrGroup(groups, i, state)
            }
        }
    }
}

private const val SGR_UNDERLINE = 4
private const val SGR_EXT_FG = 38
private const val SGR_EXT_BG = 48
private const val SGR_EXT_UNDERLINE = 58
private const val SGR_RESET_UNDERLINE = 59
private const val EXT_MODE_RGB = 2
private const val EXT_MODE_INDEXED = 5
private const val ITU_COLON_RGB_PARTS = 6
private const val SHORT_COLON_RGB_PARTS = 5

private fun applyColonSgrGroup(group: String, state: SgrStyleState) {
    val parts = group.split(':')
    when (val lead = parts[0].toIntOrNull() ?: 0) {
        0 -> state.reset()
        SGR_UNDERLINE -> {
            val style = parts.getOrNull(1)?.toIntOrNull() ?: 1
            state.flags = if (style == 0) {
                state.flags and AnsiPalette.FLAG_UNDERLINE.inv()
            } else {
                state.flags or AnsiPalette.FLAG_UNDERLINE
            }
        }
        SGR_EXT_FG, SGR_EXT_BG, SGR_EXT_UNDERLINE -> {
            parseColonExtendedColor(parts)?.let { color -> assignExtendedColor(lead, color, state) }
        }
        SGR_RESET_UNDERLINE -> state.underline = AnsiPalette.SEMANTIC_DEFAULT_UNDERLINE
    }
}

private fun parseColonExtendedColor(parts: List<String>): Int? = when (parts.getOrNull(1)?.toIntOrNull()) {
    EXT_MODE_INDEXED -> parseColonIndexedColor(parts)
    EXT_MODE_RGB -> parseColonRgbColor(parts)
    else -> null
}

private fun parseColonIndexedColor(parts: List<String>): Int? {
    if (parts.size < 3) return null
    val idx = (parts[2].toIntOrNull() ?: 0).coerceIn(0, 255)
    return AnsiPalette.indexedColorToken(idx)
}

private fun parseColonRgbColor(parts: List<String>): Int? {
    val offset = when {
        parts.size >= ITU_COLON_RGB_PARTS -> 3
        parts.size == SHORT_COLON_RGB_PARTS -> 2
        else -> return null
    }
    return AnsiPalette.packRgb(
        parts[offset].toIntOrNull() ?: 0,
        parts[offset + 1].toIntOrNull() ?: 0,
        parts[offset + 2].toIntOrNull() ?: 0
    )
}

private fun applySemicolonSgrGroup(groups: List<String>, index: Int, state: SgrStyleState): Int {
    val code = groups[index].toIntOrNull() ?: 0
    if (code == SGR_EXT_FG || code == SGR_EXT_BG || code == SGR_EXT_UNDERLINE) {
        return consumeSemicolonExtendedColor(groups, index, code, state)
    }
    applySimpleSgrCode(code, state)
    return 1
}

private fun consumeSemicolonExtendedColor(
    groups: List<String>,
    index: Int,
    targetCode: Int,
    state: SgrStyleState
): Int {
    val mode = groups.getOrNull(index + 1)?.substringBefore(':')?.toIntOrNull()
    return when (mode) {
        null -> groups.size - index
        EXT_MODE_INDEXED -> {
            if (index + 2 < groups.size) {
                val idx = (groups[index + 2].toIntOrNull() ?: 0).coerceIn(0, 255)
                assignExtendedColor(targetCode, AnsiPalette.indexedColorToken(idx), state)
            }
            minOf(3, groups.size - index)
        }
        EXT_MODE_RGB -> {
            if (index + 4 < groups.size) {
                val r = groups[index + 2].toIntOrNull() ?: 0
                val g = groups[index + 3].toIntOrNull() ?: 0
                val b = groups[index + 4].toIntOrNull() ?: 0
                assignExtendedColor(targetCode, AnsiPalette.packRgb(r, g, b), state)
            }
            minOf(5, groups.size - index)
        }
        else -> minOf(2, groups.size - index)
    }
}

private fun applySimpleSgrCode(code: Int, state: SgrStyleState) {
    if (code < 30) {
        applyStyleFlagSgrCode(code, state)
    } else {
        applyBasicColorSgrCode(code, state)
    }
}

private fun applyStyleFlagSgrCode(code: Int, state: SgrStyleState) {
    when (code) {
        0 -> state.reset()
        1 -> state.flags = state.flags or AnsiPalette.FLAG_BOLD
        2 -> state.flags = state.flags or AnsiPalette.FLAG_DIM
        3 -> state.flags = state.flags or AnsiPalette.FLAG_ITALIC
        4 -> state.flags = state.flags or AnsiPalette.FLAG_UNDERLINE
        7 -> state.flags = state.flags or AnsiPalette.FLAG_INVERSE
        9 -> state.flags = state.flags or AnsiPalette.FLAG_STRIKETHROUGH
        21, 22 -> state.flags = state.flags and (AnsiPalette.FLAG_BOLD or AnsiPalette.FLAG_DIM).inv()
        23 -> state.flags = state.flags and AnsiPalette.FLAG_ITALIC.inv()
        24 -> state.flags = state.flags and AnsiPalette.FLAG_UNDERLINE.inv()
        27 -> state.flags = state.flags and AnsiPalette.FLAG_INVERSE.inv()
        29 -> state.flags = state.flags and AnsiPalette.FLAG_STRIKETHROUGH.inv()
    }
}

private fun applyBasicColorSgrCode(code: Int, state: SgrStyleState) {
    when (code) {
        in 30..37 -> state.fg = AnsiPalette.indexedColorToken(code - 30)
        39 -> state.fg = AnsiPalette.SEMANTIC_DEFAULT_FG
        in 40..47 -> state.bg = AnsiPalette.indexedColorToken(code - 40)
        49 -> state.bg = AnsiPalette.SEMANTIC_DEFAULT_BG
        SGR_RESET_UNDERLINE -> state.underline = AnsiPalette.SEMANTIC_DEFAULT_UNDERLINE
        in 90..97 -> state.fg = AnsiPalette.indexedColorToken(code - 90 + 8)
        in 100..107 -> state.bg = AnsiPalette.indexedColorToken(code - 100 + 8)
    }
}

private fun assignExtendedColor(targetCode: Int, colorToken: Int, state: SgrStyleState) {
    when (targetCode) {
        SGR_EXT_FG -> state.fg = colorToken
        SGR_EXT_BG -> state.bg = colorToken
        SGR_EXT_UNDERLINE -> state.underline = colorToken
    }
}
