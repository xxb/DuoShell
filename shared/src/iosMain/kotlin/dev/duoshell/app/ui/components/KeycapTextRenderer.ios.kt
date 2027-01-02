/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import androidx.compose.ui.graphics.nativeCanvas
import dev.duoshell.terminal.PlatformTypeface
import kotlin.concurrent.AtomicInt
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontEdging
import org.jetbrains.skia.FontHinting
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.Paint as SkiaPaint
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.Typeface as SkiaTypeface

private const val MAX_FALLBACK_CP_CACHE_ENTRIES = 512
private const val MAX_FALLBACK_TF_CACHE_ENTRIES = 64
private const val MAX_SCRATCH_RUNS = 16
private const val DEFAULT_KEYCAP_TEXT_SIZE_PX = 16f

private class FallbackKeycapFontEntry(
    val typeface: SkiaTypeface,
    val font: Font
)

private fun sliceOrFull(text: String, runStart: Int, runEnd: Int): String =
    if (runStart == 0 && runEnd == text.length) text else text.substring(runStart, runEnd)

private fun decodeUtf32RunCodePoints(text: String, start: Int, end: Int): IntArray {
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
    val codePoints = IntArray(cpCount)
    var outIdx = 0
    i = safeStart
    while (i < safeEnd) {
        val first = text[i]
        if (first.isHighSurrogate() && i + 1 < safeEnd && text[i + 1].isLowSurrogate()) {
            codePoints[outIdx++] = 0x10000 + ((first.code - 0xD800) shl 10) + (text[i + 1].code - 0xDC00)
            i += 2
        } else {
            codePoints[outIdx++] = if (first.isSurrogate()) 0xFFFD else first.code
            i += 1
        }
    }
    return codePoints
}

/**
 * Measures `text[start until end]` using Skia's UTF-32 `getUTF32Glyphs` + `getWidths` instead of
 * `Font.measureTextWidth`, which suffers from a Skiko Native UTF-8/UTF-16 interop mismatch
 * (`toInterop(String)` passes UTF-8 bytes while `_nMeasureTextWidth` reads `len * 2` bytes as
 * `SkTextEncoding::kUTF16`).
 */
private fun measureSkiaRunWidth(font: Font, text: String, start: Int, end: Int): Float {
    val codePoints = decodeUtf32RunCodePoints(text, start, end)
    if (codePoints.isEmpty()) return 0f
    val glyphs = font.getUTF32Glyphs(codePoints)
    var total = 0f
    if (glyphs.isNotEmpty()) {
        val widths = font.getWidths(glyphs)
        for (width in widths) {
            total += width
        }
    }
    return total
}

private class IosKeycapRunScratch {
    private val starts = IntArray(MAX_SCRATCH_RUNS)
    private val ends = IntArray(MAX_SCRATCH_RUNS)
    private val widths = FloatArray(MAX_SCRATCH_RUNS)
    private val fonts = arrayOfNulls<Font>(MAX_SCRATCH_RUNS)
    var count: Int = 0
        private set
    var totalWidth: Float = 0f
        private set
    var overflowed: Boolean = false
        private set

    fun reset() {
        count = 0
        totalWidth = 0f
        overflowed = false
    }

    fun record(runStart: Int, runEnd: Int, width: Float, font: Font) {
        totalWidth += width
        if (count < MAX_SCRATCH_RUNS) {
            starts[count] = runStart
            ends[count] = runEnd
            widths[count] = width
            fonts[count] = font
            count++
        } else {
            overflowed = true
        }
    }

    fun drawBuffered(
        canvas: ComposeCanvas,
        text: String,
        origin: Offset,
        paint: SkiaPaint,
        applyStyle: (Font) -> Unit
    ) {
        val native = canvas.nativeCanvas
        var cursorX = origin.x
        for (r in 0 until count) {
            val font = fonts[r] ?: continue
            val slice = sliceOrFull(text, starts[r], ends[r])
            applyStyle(font)
            native.drawString(slice, cursorX, origin.y, font, paint)
            cursorX += widths[r]
        }
    }

    fun clear() {
        for (r in fonts.indices) {
            fonts[r] = null
        }
        count = 0
    }
}

/**
 * Skia/Skiko implementation of [KeycapTextRenderer] for Apple/iOS.
 *
 * Borrows [SkiaTypeface] handles from [PlatformTypeface] without closing them; owns and
 * deterministically closes only its [SkiaPaint], primary [Font] wrappers, and system fallback
 * [FallbackKeycapFontEntry] handles in [close].
 */
private class IosKeycapTextRenderer(typeface: PlatformTypeface?) : KeycapTextRenderer {
    private val textPaint = SkiaPaint().apply {
        isAntiAlias = true
        mode = PaintMode.FILL
    }
    private val regularTypeface = typeface?.resolveSkiaTypeface(bold = false)
    private val boldTypeface = typeface?.resolveSkiaTypeface(bold = true)
    private val regularFont = createConfiguredFont(regularTypeface)
    private val boldFont = createConfiguredFont(boldTypeface)
    private val needsFakeBold = typeface == null || boldTypeface === regularTypeface
    private val fallbackByTypefaceKey = HashMap<Long, FallbackKeycapFontEntry>()
    private val fallbackFontByCpKey = HashMap<Long, Font>()
    private val runScratch = IosKeycapRunScratch()
    private val closed = AtomicInt(0)
    private var isMonochrome: Boolean = false

    override val useFallbackPasteEmoji: Boolean =
        typeface == null || typeface.isDefaultMonospaceFallback

    override fun configureFrame(isEinkTheme: Boolean) {
        if (closed.value != 0) return
        isMonochrome = isEinkTheme
        if (fallbackByTypefaceKey.size >= MAX_FALLBACK_TF_CACHE_ENTRIES) {
            for (entry in fallbackByTypefaceKey.values) {
                entry.font.close()
                entry.typeface.close()
            }
            fallbackByTypefaceKey.clear()
            fallbackFontByCpKey.clear()
        }
    }

    override fun measureTextWidth(text: String, textSizePx: Float, bold: Boolean): Float {
        if (closed.value != 0 || text.isEmpty()) return 0f
        var totalWidth = 0f
        forEachFontRunSpan(text, bold) { runStart, runEnd, font ->
            applyFontStyle(font, textSizePx, bold)
            totalWidth += measureSkiaRunWidth(font, text, runStart, runEnd)
        }
        return totalWidth
    }

    override fun baselineCenterOffset(textSizePx: Float, bold: Boolean): Float {
        if (closed.value != 0) return 0f
        val font = if (bold) boldFont else regularFont
        applyFontStyle(font, textSizePx, bold)
        val metrics = font.metrics
        return (metrics.descent + metrics.ascent) * 0.5f
    }

    @Suppress("LongParameterList")
    override fun drawText(
        canvas: ComposeCanvas,
        text: String,
        x: Float,
        baselineY: Float,
        textSizePx: Float,
        colorArgb: Int,
        bold: Boolean,
        align: KeycapTextAlign
    ) {
        if (closed.value != 0 || text.isEmpty()) return
        textPaint.color = colorArgb
        try {
            runScratch.reset()
            forEachFontRunSpan(text, bold) { runStart, runEnd, font ->
                applyFontStyle(font, textSizePx, bold)
                val width = measureSkiaRunWidth(font, text, runStart, runEnd)
                runScratch.record(runStart, runEnd, width, font)
            }
            val startX = when (align) {
                KeycapTextAlign.CENTER -> x - runScratch.totalWidth * 0.5f
                KeycapTextAlign.RIGHT -> x - runScratch.totalWidth
            }
            if (!runScratch.overflowed) {
                runScratch.drawBuffered(canvas, text, Offset(startX, baselineY), textPaint) { font ->
                    applyFontStyle(font, textSizePx, bold)
                }
            } else {
                var cursorX = startX
                val native = canvas.nativeCanvas
                forEachFontRunSpan(text, bold) { runStart, runEnd, font ->
                    val slice = sliceOrFull(text, runStart, runEnd)
                    applyFontStyle(font, textSizePx, bold)
                    native.drawString(slice, cursorX, baselineY, font, textPaint)
                    cursorX += measureSkiaRunWidth(font, text, runStart, runEnd)
                }
            }
        } finally {
            runScratch.clear()
        }
    }

    override fun close() {
        if (closed.compareAndSet(0, 1)) {
            textPaint.close()
            regularFont.close()
            boldFont.close()
            for (entry in fallbackByTypefaceKey.values) {
                entry.font.close()
                entry.typeface.close()
            }
            fallbackByTypefaceKey.clear()
            fallbackFontByCpKey.clear()
            runScratch.clear()
        }
    }

    private fun createConfiguredFont(typeface: SkiaTypeface?): Font = Font(typeface).apply {
        size = DEFAULT_KEYCAP_TEXT_SIZE_PX
        isSubpixel = true
        hinting = FontHinting.NONE
        edging = FontEdging.ANTI_ALIAS
    }

    private fun applyFontStyle(font: Font, textSizePx: Float, bold: Boolean) {
        font.size = textSizePx
        font.isSubpixel = !isMonochrome
        font.hinting = if (isMonochrome) FontHinting.FULL else FontHinting.NONE
        font.edging = if (isMonochrome) FontEdging.ALIAS else FontEdging.ANTI_ALIAS
        font.isEmboldened = bold && font === boldFont && needsFakeBold
    }

    private fun resolveFontForCodePoint(codePoint: Int, bold: Boolean): Font {
        val primary = if (bold) boldFont else regularFont
        return if (primary.getUTF32Glyph(codePoint) != 0.toShort()) {
            primary
        } else {
            val cpKey = ((if (bold) 1L else 0L) shl 32) or (codePoint.toLong() and 0xFFFF_FFFFL)
            fallbackFontByCpKey[cpKey] ?: resolveAndCacheFallbackFont(primary, codePoint, bold, cpKey)
        }
    }

    private fun resolveAndCacheFallbackFont(primary: Font, codePoint: Int, bold: Boolean, cpKey: Long): Font {
        val style = if (bold) FontStyle.BOLD else FontStyle.NORMAL
        val matched = FontMgr.default.matchFamilyStyleCharacter(null, style, null, codePoint)
        val resolved = if (matched == null) {
            primary
        } else {
            val tfKey = ((if (bold) 1L else 0L) shl 32) or (matched.uniqueId.toLong() and 0xFFFF_FFFFL)
            val existing = fallbackByTypefaceKey[tfKey]
            if (existing != null) {
                matched.close()
                existing.font
            } else if (fallbackByTypefaceKey.size >= MAX_FALLBACK_TF_CACHE_ENTRIES) {
                matched.close()
                primary
            } else {
                val created = createConfiguredFont(matched)
                fallbackByTypefaceKey[tfKey] = FallbackKeycapFontEntry(matched, created)
                created
            }
        }
        if (fallbackFontByCpKey.size >= MAX_FALLBACK_CP_CACHE_ENTRIES) {
            fallbackFontByCpKey.clear()
        }
        fallbackFontByCpKey[cpKey] = resolved
        return resolved
    }

    private inline fun forEachFontRunSpan(
        text: String,
        bold: Boolean,
        onRun: (runStart: Int, runEnd: Int, font: Font) -> Unit
    ) {
        var i = 0
        var runStart = 0
        var runFont: Font? = null
        while (i < text.length) {
            val first = text[i]
            val step = if (first.isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()) 2 else 1
            val cp = if (step == 2) {
                0x10000 + ((first.code - 0xD800) shl 10) + (text[i + 1].code - 0xDC00)
            } else if (first.isSurrogate()) {
                0xFFFD
            } else {
                first.code
            }
            val cpFont = resolveFontForCodePoint(cp, bold)
            if (runFont != null && runFont !== cpFont) {
                onRun(runStart, i, runFont)
                runStart = i
            }
            runFont = cpFont
            i += step
        }
        if (runFont != null && runStart < text.length) {
            onRun(runStart, text.length, runFont)
        }
    }
}

@Composable
internal actual fun rememberKeycapTextRenderer(typeface: PlatformTypeface?): KeycapTextRenderer {
    val renderer = remember(typeface) { IosKeycapTextRenderer(typeface) }
    DisposableEffect(renderer) {
        onDispose { renderer.close() }
    }
    return renderer
}

internal fun createIosKeycapTextRendererForTest(typeface: PlatformTypeface?): KeycapTextRenderer =
    IosKeycapTextRenderer(typeface)
