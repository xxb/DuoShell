/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.terminal

import kotlin.math.roundToInt

/**
 * Hue- and chroma-preserving minimum contrast floor for 24-bit TrueColor foreground text on
 * colored light terminal palettes.
 *
 * Dark-mode TrueColor CLI themes (for example `#C0CAF5` prose or `#7DCFFF` cyan accents on a
 * transparent default background) become illegible on light paper backgrounds. This guard deepens
 * overly pale foregrounds (or lightens overly dark foregrounds on explicit dark backgrounds) while
 * keeping original hue, non-monochrome colorfulness, and visual hierarchy between body text and
 * muted/dimmed text.
 */
internal object LightThemeContrastGuard {
    private const val BASE_MIN_CONTRAST = 4.5
    private const val BODY_MAX_BOOST = 3.0
    private const val DIM_MIN_CONTRAST = 3.5
    private const val BODY_LUM_START = 0.42
    private const val BODY_LUM_SPAN = 0.23
    private const val BODY_SAT_CEILING = 0.40
    private const val BODY_SAT_SPAN = 0.15
    private const val PURE_BLACK = 0xFF000000.toInt()
    private const val PURE_WHITE = 0xFFFFFFFF.toInt()
    private const val BINARY_SEARCH_STEPS = 16
    private const val SEARCH_ZERO = 0.0
    private const val SEARCH_ONE = 1.0
    private const val SEARCH_HALF = 0.5
    private const val RGB_MAX = 255
    private const val CACHE_SIZE = 256
    private const val CACHE_MASK = CACHE_SIZE - 1
    private const val HASH_MULT_FG = 31
    private const val HASH_MULT_BG = 17
    private const val HASH_MULT_MODE = 13
    private const val HASH_SHIFT_MID = 8
    private const val HASH_SHIFT_HIGH = 16
    private const val MODE_NORMAL = 1
    private const val MODE_DIM = 2

    private class ContrastCacheTable {
        val fgKeys = IntArray(CACHE_SIZE)
        val bgKeys = IntArray(CACHE_SIZE)
        val modeKeys = IntArray(CACHE_SIZE)
        val values = IntArray(CACHE_SIZE)
    }

    private val cacheSlot: TerminalCacheSlot<ContrastCacheTable> = TerminalCacheSlot { ContrastCacheTable() }

    fun ensureNormalContrast(fgArgb: Int, bgArgb: Int): Int = lookupOrCompute(fgArgb, bgArgb, MODE_NORMAL)

    fun ensureDimContrast(fgArgb: Int, bgArgb: Int): Int = lookupOrCompute(fgArgb, bgArgb, MODE_DIM)

    private fun lookupOrCompute(fgArgb: Int, bgArgb: Int, mode: Int): Int = cacheSlot.withCache { table ->
        val slot = cacheSlot(fgArgb, bgArgb, mode)
        if (table.modeKeys[slot] == mode &&
            table.fgKeys[slot] == fgArgb &&
            table.bgKeys[slot] == bgArgb
        ) {
            return@withCache table.values[slot]
        }
        val target = if (mode == MODE_DIM) DIM_MIN_CONTRAST else resolveNormalTargetContrast(fgArgb, bgArgb)
        val resolved = adjustContrastHuePreserving(fgArgb, bgArgb, target)
        table.fgKeys[slot] = fgArgb
        table.bgKeys[slot] = bgArgb
        table.modeKeys[slot] = mode
        table.values[slot] = resolved
        resolved
    }

    private fun cacheSlot(fgArgb: Int, bgArgb: Int, mode: Int): Int {
        val raw = (fgArgb * HASH_MULT_FG) xor (bgArgb * HASH_MULT_BG) xor (mode * HASH_MULT_MODE)
        return (raw xor (raw ushr HASH_SHIFT_MID) xor (raw ushr HASH_SHIFT_HIGH)) and CACHE_MASK
    }

    private fun resolveNormalTargetContrast(fgArgb: Int, bgArgb: Int): Double {
        if (AnsiPalette.contrastRatio(PURE_BLACK, bgArgb) < AnsiPalette.contrastRatio(PURE_WHITE, bgArgb)) {
            return BASE_MIN_CONTRAST
        }
        val r = AnsiPalette.channelR(fgArgb)
        val g = AnsiPalette.channelG(fgArgb)
        val b = AnsiPalette.channelB(fgArgb)
        val mx = maxOf(r, g, b)
        val mn = minOf(r, g, b)
        val sat = if (mx == 0) SEARCH_ZERO else (mx - mn) / mx.toDouble()
        val lum = AnsiPalette.relativeLuminance(fgArgb)
        val brightFactor = ((lum - BODY_LUM_START) / BODY_LUM_SPAN).coerceIn(SEARCH_ZERO, SEARCH_ONE)
        val neutralFactor = ((BODY_SAT_CEILING - sat) / BODY_SAT_SPAN).coerceIn(SEARCH_ZERO, SEARCH_ONE)
        return BASE_MIN_CONTRAST + BODY_MAX_BOOST * brightFactor * neutralFactor
    }

    private fun adjustContrastHuePreserving(fgArgb: Int, bgArgb: Int, targetContrast: Double): Int {
        if (AnsiPalette.contrastRatio(fgArgb, bgArgb) >= targetContrast) return fgArgb
        val blackContrast = AnsiPalette.contrastRatio(PURE_BLACK, bgArgb)
        val whiteContrast = AnsiPalette.contrastRatio(PURE_WHITE, bgArgb)
        return if (blackContrast >= whiteContrast) {
            darkenHuePreserving(fgArgb, bgArgb, targetContrast, blackContrast)
        } else {
            lightenHuePreserving(fgArgb, bgArgb, targetContrast, whiteContrast)
        }
    }

    private fun darkenHuePreserving(fgArgb: Int, bgArgb: Int, targetContrast: Double, blackContrast: Double): Int {
        if (blackContrast < targetContrast) return PURE_BLACK
        val r = AnsiPalette.channelR(fgArgb)
        val g = AnsiPalette.channelG(fgArgb)
        val b = AnsiPalette.channelB(fgArgb)
        val mn = minOf(r, g, b)
        val baseR = r - mn
        val baseG = g - mn
        val baseB = b - mn
        val base = AnsiPalette.packRgb(baseR, baseG, baseB)
        return if (AnsiPalette.contrastRatio(base, bgArgb) >= targetContrast) {
            binarySearchThreshold(mn.toDouble(), passAtHigh = true, bgArgb, targetContrast) { delta ->
                packShiftedDown(r, g, b, delta)
            }
        } else {
            binarySearchThreshold(SEARCH_ONE, passAtHigh = false, bgArgb, targetContrast) { scale ->
                packScaled(baseR, baseG, baseB, scale)
            }
        }
    }

    private fun lightenHuePreserving(fgArgb: Int, bgArgb: Int, targetContrast: Double, whiteContrast: Double): Int {
        if (whiteContrast < targetContrast) return PURE_WHITE
        val r = AnsiPalette.channelR(fgArgb)
        val g = AnsiPalette.channelG(fgArgb)
        val b = AnsiPalette.channelB(fgArgb)
        val headroom = RGB_MAX - maxOf(r, g, b)
        val baseR = r + headroom
        val baseG = g + headroom
        val baseB = b + headroom
        val base = AnsiPalette.packRgb(baseR, baseG, baseB)
        return if (AnsiPalette.contrastRatio(base, bgArgb) >= targetContrast) {
            binarySearchThreshold(headroom.toDouble(), passAtHigh = true, bgArgb, targetContrast) { delta ->
                packShiftedUp(r, g, b, delta)
            }
        } else {
            binarySearchThreshold(SEARCH_ONE, passAtHigh = true, bgArgb, targetContrast) { t ->
                packTowardWhite(baseR, baseG, baseB, t)
            }
        }
    }

    private inline fun binarySearchThreshold(
        hiBound: Double,
        passAtHigh: Boolean,
        bgArgb: Int,
        targetContrast: Double,
        colorAt: (Double) -> Int
    ): Int {
        var lo = SEARCH_ZERO
        var hi = hiBound
        repeat(BINARY_SEARCH_STEPS) {
            val mid = (lo + hi) * SEARCH_HALF
            val passes = AnsiPalette.contrastRatio(colorAt(mid), bgArgb) >= targetContrast
            if (passes == passAtHigh) hi = mid else lo = mid
        }
        val best = colorAt(if (passAtHigh) hi else lo)
        return if (AnsiPalette.contrastRatio(best, bgArgb) >= targetContrast) {
            best
        } else {
            colorAt(if (passAtHigh) hiBound else SEARCH_ZERO)
        }
    }

    private fun packShiftedDown(r: Int, g: Int, b: Int, delta: Double): Int = AnsiPalette.packRgb(
        (r - delta).roundToInt().coerceIn(0, RGB_MAX),
        (g - delta).roundToInt().coerceIn(0, RGB_MAX),
        (b - delta).roundToInt().coerceIn(0, RGB_MAX)
    )

    private fun packScaled(r: Int, g: Int, b: Int, scale: Double): Int = AnsiPalette.packRgb(
        (r * scale).roundToInt().coerceIn(0, RGB_MAX),
        (g * scale).roundToInt().coerceIn(0, RGB_MAX),
        (b * scale).roundToInt().coerceIn(0, RGB_MAX)
    )

    private fun packShiftedUp(r: Int, g: Int, b: Int, delta: Double): Int = AnsiPalette.packRgb(
        (r + delta).roundToInt().coerceIn(0, RGB_MAX),
        (g + delta).roundToInt().coerceIn(0, RGB_MAX),
        (b + delta).roundToInt().coerceIn(0, RGB_MAX)
    )

    private fun packTowardWhite(r: Int, g: Int, b: Int, t: Double): Int = AnsiPalette.packRgb(
        (r + (RGB_MAX - r) * t).roundToInt().coerceIn(0, RGB_MAX),
        (g + (RGB_MAX - g) * t).roundToInt().coerceIn(0, RGB_MAX),
        (b + (RGB_MAX - b) * t).roundToInt().coerceIn(0, RGB_MAX)
    )
}
