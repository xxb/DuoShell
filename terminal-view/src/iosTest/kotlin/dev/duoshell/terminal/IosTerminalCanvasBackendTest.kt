/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.terminal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class IosTerminalCanvasBackendTest {

    @Test
    fun skiaTypefaceMetricsCjkEmojiFallbackAndPostCloseGuardsWorkOnIosSimulator() {
        val tf1 = defaultMonospaceTypeface()
        val tf2 = defaultMonospaceTypeface()
        assertEquals(tf1, tf2)
        assertEquals(tf1.hashCode(), tf2.hashCode())

        val backend = IosTerminalCanvasBackend(tf1)
        try {
            val metrics = backend.fontMetrics(textSizePx = 20f, isMonochrome = false)
            assertTrue(metrics.ascent < 0f, "Expected negative Skia font ascent, got ${metrics.ascent}")
            assertTrue(metrics.descent > 0f, "Expected positive Skia font descent, got ${metrics.descent}")

            val monoAdvance = backend.measureMonospaceAdvance(20f)
            assertTrue(monoAdvance > 0f, "Expected positive monospace advance, got $monoAdvance")

            val textWidth = backend.measureText("DuoShell", textSizePx = 20f, fakeBold = true)
            assertTrue(textWidth > monoAdvance, "Expected word width ($textWidth) > single cell ($monoAdvance)")

            val asciiCount = encodeCodePointToUtf16('W'.code, backend.charBuf)
            assertEquals(1, asciiCount)
            assertTrue(backend.measureChars(asciiCount) > 0f)

            // Verify CJK and supplementary emoji fallback coverage & positive widths on iOS.
            assertTrue(backend.hasGlyphCoverage('中'.code), "Expected non-zero Skia fallback glyph for CJK '中'")
            val cjkCount = encodeCodePointToUtf16('中'.code, backend.charBuf)
            assertEquals(1, cjkCount)
            assertTrue(backend.measureChars(cjkCount) > 0f)

            val rocketCp = 0x1F680
            assertTrue(backend.hasGlyphCoverage(rocketCp), "Expected non-zero Skia fallback glyph for emoji '🚀'")
            val emojiCount = encodeCodePointToUtf16(rocketCp, backend.charBuf)
            assertEquals(2, emojiCount)
            assertTrue(backend.measureChars(emojiCount) > 0f)

            val mixedWidth = backend.measureText("中文🚀", textSizePx = 20f, fakeBold = false)
            assertTrue(mixedWidth > monoAdvance, "Expected CJK+emoji width ($mixedWidth) > single cell ($monoAdvance)")
        } finally {
            backend.close()
            // Closing twice must be idempotent and never crash native Skia finalizers.
            backend.close()
        }

        // Post-close calls must safely no-op without touching released Skia handles.
        assertEquals(TerminalFontMetrics(0f, 0f, 0f), backend.fontMetrics(20f, isMonochrome = false))
        assertEquals(0f, backend.measureMonospaceAdvance(20f))
        assertEquals(0f, backend.measureText("after-close", 20f, fakeBold = false))
        assertEquals(0f, backend.measureChars(1))
        backend.save()
        backend.clipRect(0f, 0f, 10f, 10f)
        backend.clipRoundRect(0f, 0f, 10f, 10f, 2f, 2f)
        backend.fillRect(0f, 0f, 10f, 10f, 0xFF000000.toInt())
        backend.strokeRect(0f, 0f, 10f, 10f, 0xFFFFFFFF.toInt(), 1f)
        backend.fillRoundRect(0f, 0f, 10f, 10f, 2f, 2f, 0xFF000000.toInt())
        backend.strokeRoundRect(0f, 0f, 10f, 10f, 2f, 2f, 0xFFFFFFFF.toInt(), 1f)
        backend.fillAndStrokePolygon(
            0f,
            0f,
            1f,
            floatArrayOf(
                0f,
                0f,
                1f,
                1f
            ),
            0xFF000000.toInt(),
            0xFFFFFFFF.toInt(),
            1f
        )
        backend.drawChars(1, 0f, 10f)
        backend.restore()
    }
}
