/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.terminal

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure-Kotlin font metric snapshot decoupled from `android.graphics.Paint.FontMetrics`.
 */
data class TerminalFontMetrics(
    val ascent: Float,
    val descent: Float,
    val leading: Float
)

/**
 * Reusable pure-Kotlin rectangle scratch replacing `android.graphics.RectF`.
 */
internal class TerminalRect(
    var left: Float = 0f,
    var top: Float = 0f,
    var right: Float = 0f,
    var bottom: Float = 0f
) {
    fun set(l: Float, t: Float, r: Float, b: Float) {
        left = l
        top = t
        right = r
        bottom = b
    }

    fun height(): Float = bottom - top
}

/**
 * Reusable scratch geometry buffers for [drawTerminalMagnifier].
 */
internal class TerminalMagnifierScratch {
    val rect = TerminalRect()
    val auxRect = TerminalRect()
}

/**
 * Cross-platform host view bridge for terminal haptics and explicit E-Ink display refresh hints.
 */
interface TerminalHostViewBridge {
    fun performLongPressHaptic()

    fun requestDisplayRefresh()

    companion object {
        val NoOp: TerminalHostViewBridge = object : TerminalHostViewBridge {
            override fun performLongPressHaptic() = Unit

            override fun requestDisplayRefresh() = Unit
        }
    }
}

/**
 * Cross-platform 2D drawing and font-measurement backend decoupling terminal renderers from
 * `android.graphics.Canvas`, `Paint`, `Path`, `RectF`, and `Typeface`.
 *
 * When [alphaOverride] is negative (`-1`, the default), implementations MUST preserve the alpha
 * channel embedded in `colorArgb`. Non-negative values override alpha (`0..255`).
 */
@Suppress("LongParameterList", "TooManyFunctions")
interface TerminalCanvasBackend {
    val charBuf: CharArray

    fun save()

    fun restore()

    fun clipRect(left: Float, top: Float, right: Float, bottom: Float)

    fun clipRoundRect(left: Float, top: Float, right: Float, bottom: Float, rx: Float, ry: Float)

    fun fillRect(left: Float, top: Float, right: Float, bottom: Float, colorArgb: Int, alphaOverride: Int = -1)

    fun strokeRect(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        colorArgb: Int,
        strokeWidthPx: Float,
        alphaOverride: Int = -1
    )

    fun fillRoundRect(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        rx: Float,
        ry: Float,
        colorArgb: Int,
        alphaOverride: Int = -1
    )

    fun strokeRoundRect(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        rx: Float,
        ry: Float,
        colorArgb: Int,
        strokeWidthPx: Float,
        alphaOverride: Int = -1
    )

    fun fillAndStrokePolygon(
        originX: Float,
        originY: Float,
        scale: Float,
        offsetsXY: FloatArray,
        fillColorArgb: Int,
        strokeColorArgb: Int,
        strokeWidthPx: Float
    )

    fun resetBaseTextStyle(textSizePx: Float, isMonochrome: Boolean)

    fun setTextSize(textSizePx: Float)

    fun fontMetrics(textSizePx: Float, isMonochrome: Boolean = false): TerminalFontMetrics

    fun measureMonospaceAdvance(textSizePx: Float): Float

    fun measureText(text: String, textSizePx: Float, fakeBold: Boolean = false): Float

    fun measureChars(count: Int): Float

    fun configureGlyphStyle(
        colorArgb: Int,
        useBoldTypeface: Boolean,
        useFakeBold: Boolean,
        skewX: Float,
        useFillAndStroke: Boolean,
        strokeWidthPx: Float
    )

    fun drawChars(count: Int, x: Float, baselineY: Float, scaleX: Float = 1f)

    fun drawText(text: String, x: Float, baselineY: Float, textSizePx: Float, colorArgb: Int, fakeBold: Boolean)
}

/**
 * Encodes a Unicode code point into UTF-16 code units inside [out] without JVM `Character.*` calls.
 * Invalid code points and lone UTF-16 surrogates are replaced with `U+FFFD`.
 */
internal fun encodeCodePointToUtf16(codePoint: Int, out: CharArray): Int {
    val safeCp = if (codePoint in 0..0x10FFFF && codePoint !in 0xD800..0xDFFF) codePoint else 0xFFFD
    return if (safeCp <= 0xFFFF) {
        out[0] = safeCp.toChar()
        1
    } else {
        val u = safeCp - 0x10000
        out[0] = (0xD800 + (u ushr 10)).toChar()
        out[1] = (0xDC00 + (u and 0x3FF)).toChar()
        2
    }
}

/**
 * Decodes UTF-16 code units in `text[start until end]` into UTF-32 Unicode code points without
 * JVM `String.codePoints()`. Valid surrogate pairs combine into supplementary code points;
 * unpaired surrogates are replaced with `U+FFFD` to match UTF-8 rendering semantics.
 */
internal fun decodeUtf32CodePoints(text: String, start: Int = 0, end: Int = text.length): IntArray {
    val safeStart = start.coerceIn(0, text.length)
    val safeEnd = end.coerceIn(safeStart, text.length)
    if (safeStart >= safeEnd) return IntArray(0)
    var cpCount = 0
    var i = safeStart
    while (i < safeEnd) {
        val ch = text[i]
        i += if (ch.isHighSurrogate() && i + 1 < safeEnd && text[i + 1].isLowSurrogate()) 2 else 1
        cpCount++
    }
    val out = IntArray(cpCount)
    var outIdx = 0
    i = safeStart
    while (i < safeEnd) {
        val first = text[i]
        if (first.isHighSurrogate() && i + 1 < safeEnd && text[i + 1].isLowSurrogate()) {
            out[outIdx++] = 0x10000 + ((first.code - 0xD800) shl 10) + (text[i + 1].code - 0xDC00)
            i += 2
        } else {
            out[outIdx++] = if (first.isSurrogate()) 0xFFFD else first.code
            i += 1
        }
    }
    return out
}

/**
 * Formats the read-only terminal zoom reset pill label without JVM `String.format(Locale.US, ...)`.
 */
internal fun formatZoomResetLabel(zoom: Float, resetLabel: String): String {
    val safeZoom = if (zoom.isFinite()) zoom else 1f
    val tenths = (safeZoom * 10f).roundToInt()
    return "${tenths / 10}.${abs(tenths % 10)}× · $resetLabel"
}

/**
 * Resolves the effective ARGB color for a draw operation: preserves embedded alpha in [colorArgb]
 * when [alphaOverride] is negative (`-1`), and otherwise replaces only the top 8 alpha bits with
 * `[alphaOverride].coerceIn(0, 255)`.
 */
internal fun resolveEffectiveColorArgb(colorArgb: Int, alphaOverride: Int): Int {
    if (alphaOverride < 0) return colorArgb
    val clampedAlpha = alphaOverride.coerceIn(0, 255)
    return (clampedAlpha shl 24) or (colorArgb and 0x00FF_FFFF)
}

/**
 * Reentrant scoped holder for the active native canvas during platform backend drawing.
 */
internal class ActiveCanvasSlot<T : Any> {
    @PublishedApi
    internal var current: T? = null

    inline fun withValue(value: T, block: () -> Unit) {
        val previous = current
        current = value
        try {
            block()
        } finally {
            current = previous
        }
    }

    fun require(): T = checkNotNull(current) { "TerminalCanvasBackend draw called outside active canvas scope" }
}
