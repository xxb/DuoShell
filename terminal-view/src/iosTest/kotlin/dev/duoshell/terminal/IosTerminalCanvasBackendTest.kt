/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.terminal

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.dataWithContentsOfFile
import platform.posix.memcpy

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

            val asciiCount = encodeCodePointToUtf16('W'.code, backend.charBuf)
            assertEquals(1, asciiCount)
            assertTrue(
                abs(backend.measureChars(asciiCount) - monoAdvance) <= 0.25f,
                "Expected ASCII 'W' advance ≈ monoAdvance ($monoAdvance)"
            )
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

    @Test
    fun cjkMultiCharAndEmojiWidthsAvoidSkikoUtf16CorruptionOnIosSimulator() {
        val backend = IosTerminalCanvasBackend(defaultMonospaceTypeface())
        try {
            val monoAdvance = backend.measureMonospaceAdvance(20f)
            assertTrue(monoAdvance > 0f, "Expected positive monospace advance, got $monoAdvance")

            // Multi-char ASCII must match N * monoAdvance (guards against Skiko UTF-8/UTF-16 over-read).
            val asciiWord = "DuoShell"
            val textWidth = backend.measureText(asciiWord, textSizePx = 20f, fakeBold = false)
            val expectedAsciiWordWidth = asciiWord.length * monoAdvance
            assertTrue(
                abs(textWidth - expectedAsciiWordWidth) <= 0.5f,
                "Expected '$asciiWord' width ($textWidth) ≈ $expectedAsciiWordWidth"
            )

            // Every CJK sample must have non-zero coverage, wide advance (> 1.4x monoAdvance, not 1-cell .notdef),
            // and uniform width across all samples (guards against Skiko UTF-8->UTF-16 CJK corruption).
            val cjkSamples = listOf('中', '文', '终', '端', '挤', '，')
            val cjkWidths = cjkSamples.map { ch ->
                assertTrue(backend.hasGlyphCoverage(ch.code), "Expected non-zero Skia glyph for CJK '$ch'")
                val count = encodeCodePointToUtf16(ch.code, backend.charBuf)
                assertEquals(1, count)
                backend.measureChars(count)
            }
            val referenceCjkWidth = cjkWidths.first()
            cjkSamples.zip(cjkWidths).forEach { (ch, width) ->
                assertTrue(
                    width > monoAdvance * 1.4f && width <= monoAdvance * 2.2f,
                    "Expected wide CJK advance for '$ch' ($width) in (1.4x..2.2x) of monoAdvance ($monoAdvance)"
                )
                assertTrue(
                    abs(width - referenceCjkWidth) <= 0.1f,
                    "Expected uniform CJK advance for '$ch' ($width) matching '中' ($referenceCjkWidth)"
                )
            }

            // Multi-char mixed CJK + ASCII must equal the exact sum of individual glyph advances.
            val mixedSample = "中文测试abc"
            var expectedMixedSum = 0f
            for (ch in mixedSample) {
                val count = encodeCodePointToUtf16(ch.code, backend.charBuf)
                expectedMixedSum += backend.measureChars(count)
            }
            val measuredMixed = backend.measureText(mixedSample, textSizePx = 20f, fakeBold = false)
            assertTrue(
                abs(measuredMixed - expectedMixedSum) <= 0.5f,
                "Expected measureText('$mixedSample') ($measuredMixed) ≈ sum of glyph advances ($expectedMixedSum)"
            )

            // Surrogate-pair emoji must decode as a single UTF-32 code point cleanly.
            val rocketCp = 0x1F680
            assertTrue(backend.hasGlyphCoverage(rocketCp), "Expected non-zero Skia fallback glyph for emoji '🚀'")
            val emojiCount = encodeCodePointToUtf16(rocketCp, backend.charBuf)
            assertEquals(2, emojiCount)
            val emojiCharWidth = backend.measureChars(emojiCount)
            assertTrue(
                emojiCharWidth > monoAdvance,
                "Expected emoji width ($emojiCharWidth) > single cell ($monoAdvance)"
            )
            val emojiTextWidth = backend.measureText("🚀", textSizePx = 20f, fakeBold = false)
            assertTrue(
                abs(emojiTextWidth - emojiCharWidth) <= 0.5f,
                "Expected measureText('🚀') ($emojiTextWidth) ≈ measureChars ($emojiCharWidth)"
            )

            val mixedEmojiWidth = backend.measureText("中文🚀", textSizePx = 20f, fakeBold = false)
            val expectedMixedEmoji = cjkWidths[0] + cjkWidths[1] + emojiCharWidth
            assertTrue(
                abs(mixedEmojiWidth - expectedMixedEmoji) <= 0.5f,
                "Expected measureText('中文🚀') ($mixedEmojiWidth) ≈ $expectedMixedEmoji"
            )
        } finally {
            backend.close()
        }
    }

    @Test
    fun bundledMapleMonoCjkGlyphsMeasureExactlyTwoMonospaceCellsWhenAvailable() {
        val bytes = loadMapleMonoFontBytesOrNull() ?: return
        val typeface = assertNotNull(
            createPlatformTypefaceFromBytes(bytes, "maple-mono-test"),
            "Expected bundled MapleMono-NF-CN-Regular.ttf to load into Skia"
        )

        val backend = IosTerminalCanvasBackend(typeface)
        try {
            val monoAdvance = backend.measureMonospaceAdvance(20f)
            assertTrue(monoAdvance > 0f, "Expected positive MapleMono advance, got $monoAdvance")
            val expectedDoubleCell = monoAdvance * 2f
            for (ch in listOf('中', '文', '终', '端', '挤', '，')) {
                val count = encodeCodePointToUtf16(ch.code, backend.charBuf)
                val width = backend.measureChars(count)
                assertTrue(
                    abs(width - expectedDoubleCell) <= 0.25f,
                    "Expected MapleMono '$ch' advance ($width) ≈ 2 * monoAdvance ($expectedDoubleCell)"
                )
            }
            val mixedWidth = backend.measureText("中文测试abc", textSizePx = 20f, fakeBold = false)
            val expectedMixedWidth = monoAdvance * 11f
            assertTrue(
                abs(mixedWidth - expectedMixedWidth) <= 0.5f,
                "Expected MapleMono '中文测试abc' width ($mixedWidth) ≈ 11 * monoAdvance ($expectedMixedWidth)"
            )
        } finally {
            backend.close()
        }
    }

    @OptIn(ExperimentalForeignApi::class)
    private fun loadMapleMonoFontBytesOrNull(): ByteArray? {
        val bundlePath = NSBundle.mainBundle.pathForResource(
            name = "MapleMono-NF-CN-Regular",
            ofType = "ttf"
        ) ?: NSBundle.mainBundle.pathForResource(
            name = "MapleMono-NF-CN-Regular",
            ofType = "ttf",
            inDirectory = "fonts"
        )
        val candidatePaths = listOfNotNull(
            bundlePath,
            "../shared/src/commonMain/assets/fonts/MapleMono-NF-CN-Regular.ttf",
            "shared/src/commonMain/assets/fonts/MapleMono-NF-CN-Regular.ttf"
        )
        val data = candidatePaths.firstNotNullOfOrNull { path -> NSData.dataWithContentsOfFile(path) } ?: return null
        val length = data.length.toInt()
        val src = data.bytes
        return if (length <= 0 || src == null) {
            null
        } else {
            ByteArray(length).also { out ->
                out.usePinned { pinned ->
                    memcpy(pinned.addressOf(0), src, data.length)
                }
            }
        }
    }
}
