/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.terminal

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class TerminalCanvasBackendAndRenderTest {

    private data class RecordedRect(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val colorArgb: Int,
        val alphaOverride: Int,
        val isStroke: Boolean,
        val isRound: Boolean
    )

    private data class RecordedGlyph(
        val text: String,
        val x: Float,
        val baselineY: Float,
        val scaleX: Float,
        val colorArgb: Int,
        val useBoldTypeface: Boolean,
        val useFakeBold: Boolean,
        val skewX: Float,
        val useFillAndStroke: Boolean,
        val strokeWidthPx: Float
    )

    private data class RecordedPolygon(
        val originX: Float,
        val originY: Float,
        val scale: Float,
        val pointCount: Int,
        val fillColorArgb: Int,
        val strokeColorArgb: Int
    )

    private class RecordingTerminalCanvasBackend(
        private val wideGlyphAdvanceMultiplier: Float = 2.0f
    ) : TerminalCanvasBackend {
        override val charBuf: CharArray = CharArray(2)
        val rects = mutableListOf<RecordedRect>()
        val glyphs = mutableListOf<RecordedGlyph>()
        val polygons = mutableListOf<RecordedPolygon>()
        var clipRoundRectCount = 0
        var saveCount = 0
        var restoreCount = 0
        var fontMetricsCallCount = 0

        private var curTextSizePx = 12f
        private var curColorArgb = 0
        private var curBoldTypeface = false
        private var curFakeBold = false
        private var curSkewX = 0f
        private var curFillAndStroke = false
        private var curStrokeWidth = 0f

        override fun save() {
            saveCount++
        }

        override fun restore() {
            restoreCount++
        }

        override fun clipRect(left: Float, top: Float, right: Float, bottom: Float) = Unit

        override fun clipRoundRect(left: Float, top: Float, right: Float, bottom: Float, rx: Float, ry: Float) {
            clipRoundRectCount++
        }

        override fun fillRect(
            left: Float,
            top: Float,
            right: Float,
            bottom: Float,
            colorArgb: Int,
            alphaOverride: Int
        ) {
            rects += RecordedRect(left, top, right, bottom, colorArgb, alphaOverride, isStroke = false, isRound = false)
        }

        override fun strokeRect(
            left: Float,
            top: Float,
            right: Float,
            bottom: Float,
            colorArgb: Int,
            strokeWidthPx: Float,
            alphaOverride: Int
        ) {
            rects += RecordedRect(left, top, right, bottom, colorArgb, alphaOverride, isStroke = true, isRound = false)
        }

        override fun fillRoundRect(
            left: Float,
            top: Float,
            right: Float,
            bottom: Float,
            rx: Float,
            ry: Float,
            colorArgb: Int,
            alphaOverride: Int
        ) {
            rects += RecordedRect(left, top, right, bottom, colorArgb, alphaOverride, isStroke = false, isRound = true)
        }

        override fun strokeRoundRect(
            left: Float,
            top: Float,
            right: Float,
            bottom: Float,
            rx: Float,
            ry: Float,
            colorArgb: Int,
            strokeWidthPx: Float,
            alphaOverride: Int
        ) {
            rects += RecordedRect(left, top, right, bottom, colorArgb, alphaOverride, isStroke = true, isRound = true)
        }

        override fun fillAndStrokePolygon(
            originX: Float,
            originY: Float,
            scale: Float,
            offsetsXY: FloatArray,
            fillColorArgb: Int,
            strokeColorArgb: Int,
            strokeWidthPx: Float
        ) {
            polygons += RecordedPolygon(
                originX = originX,
                originY = originY,
                scale = scale,
                pointCount = offsetsXY.size / 2,
                fillColorArgb = fillColorArgb,
                strokeColorArgb = strokeColorArgb
            )
        }

        override fun resetBaseTextStyle(textSizePx: Float, isMonochrome: Boolean) {
            curTextSizePx = textSizePx
            curBoldTypeface = false
            curFakeBold = false
            curSkewX = 0f
            curFillAndStroke = false
            curStrokeWidth = 0f
        }

        override fun setTextSize(textSizePx: Float) {
            curTextSizePx = textSizePx
        }

        override fun fontMetrics(textSizePx: Float, isMonochrome: Boolean): TerminalFontMetrics {
            fontMetricsCallCount++
            curTextSizePx = textSizePx
            return TerminalFontMetrics(
                ascent = -textSizePx * 0.8f,
                descent = textSizePx * 0.25f,
                leading = 0f
            )
        }

        override fun measureMonospaceAdvance(textSizePx: Float): Float {
            curTextSizePx = textSizePx
            return textSizePx * 0.6f
        }

        override fun measureText(text: String, textSizePx: Float, fakeBold: Boolean): Float =
            text.length * textSizePx * 0.6f

        override fun measureChars(count: Int): Float = curTextSizePx * 0.6f * wideGlyphAdvanceMultiplier

        override fun configureGlyphStyle(
            colorArgb: Int,
            useBoldTypeface: Boolean,
            useFakeBold: Boolean,
            skewX: Float,
            useFillAndStroke: Boolean,
            strokeWidthPx: Float
        ) {
            curColorArgb = colorArgb
            curBoldTypeface = useBoldTypeface
            curFakeBold = useFakeBold
            curSkewX = skewX
            curFillAndStroke = useFillAndStroke
            curStrokeWidth = strokeWidthPx
        }

        override fun drawChars(count: Int, x: Float, baselineY: Float, scaleX: Float) {
            glyphs += RecordedGlyph(
                text = charBuf.concatToString(0, count),
                x = x,
                baselineY = baselineY,
                scaleX = scaleX,
                colorArgb = curColorArgb,
                useBoldTypeface = curBoldTypeface,
                useFakeBold = curFakeBold,
                skewX = curSkewX,
                useFillAndStroke = curFillAndStroke,
                strokeWidthPx = curStrokeWidth
            )
        }

        override fun drawText(
            text: String,
            x: Float,
            baselineY: Float,
            textSizePx: Float,
            colorArgb: Int,
            fakeBold: Boolean
        ) {
            glyphs += RecordedGlyph(
                text = text,
                x = x,
                baselineY = baselineY,
                scaleX = 1f,
                colorArgb = colorArgb,
                useBoldTypeface = false,
                useFakeBold = fakeBold,
                skewX = 0f,
                useFillAndStroke = false,
                strokeWidthPx = 0f
            )
        }
    }

    @Test
    fun `encodeCodePointToUtf16 encodes BMP surrogate pairs and invalid code points`() {
        val buf = CharArray(2)

        assertEquals(1, encodeCodePointToUtf16('A'.code, buf))
        assertEquals("A", buf.concatToString(0, 1))

        assertEquals(1, encodeCodePointToUtf16('中'.code, buf))
        assertEquals("中", buf.concatToString(0, 1))

        assertEquals(2, encodeCodePointToUtf16(0x1F680, buf))
        assertEquals("\uD83D\uDE80", buf.concatToString(0, 2))

        for (invalid in listOf(-1, 0xD800, 0xDFFF, 0x110000)) {
            assertEquals(1, encodeCodePointToUtf16(invalid, buf))
            assertEquals('\uFFFD', buf[0])
        }
    }

    @Test
    fun `decodeUtf32CodePoints decodes ASCII CJK surrogate pairs slices and lone surrogates`() {
        assertEquals(emptyList(), decodeUtf32CodePoints("").toList())
        assertEquals(
            listOf('中'.code, '文'.code, '测'.code, '试'.code, 'a'.code, 'b'.code, 'c'.code),
            decodeUtf32CodePoints("中文测试abc").toList()
        )
        assertEquals(
            listOf('中'.code, 0x1F680, '，'.code),
            decodeUtf32CodePoints("中\uD83D\uDE80，").toList()
        )
        // Slice spanning only the surrogate pair inside a longer string.
        assertEquals(
            listOf(0x1F680),
            decodeUtf32CodePoints("A\uD83D\uDE80B", start = 1, end = 3).toList()
        )
        // Lone high/low surrogates and split slices map safely to U+FFFD.
        assertEquals(
            listOf(0xFFFD, 'a'.code, 0xFFFD),
            decodeUtf32CodePoints("\uD83Da\uDE80").toList()
        )
        assertEquals(
            listOf(0xFFFD),
            decodeUtf32CodePoints("A\uD83D\uDE80B", start = 1, end = 2).toList()
        )
    }

    @Test
    fun `formatZoomResetLabel formats tenths without JVM Locale`() {
        assertEquals("1.0× · Fit", formatZoomResetLabel(1.0f, "Fit"))
        assertEquals("2.4× · Reset", formatZoomResetLabel(2.36f, "Reset"))
        assertEquals("1.0× · Fit", formatZoomResetLabel(Float.NaN, "Fit"))
    }

    @Test
    fun `grid metric helpers compute interactive and auto fit clamped bounds`() {
        val backend = RecordingTerminalCanvasBackend()
        val interactive = measureInteractiveGridMetrics(
            backend = backend,
            textSizePx = 20f,
            padHorizontalPx = 6f,
            padVerticalPx = 4f
        )
        assertEquals(12f, interactive.cellWidth, 0.001f)
        assertEquals(23f, interactive.cellHeight, 0.001f)
        assertEquals(16f, interactive.baselineOffset, 0.001f)
        assertEquals(6f, interactive.originX, 0.001f)
        assertEquals(4f, interactive.originY, 0.001f)

        val autoFit = measureAutoFitGridMetrics(
            backend = backend,
            isMono = false,
            viewportSize = Size(480f, 320f),
            cols = 80,
            rows = 24,
            zoom = 1f,
            pan = Offset(50f, 50f)
        )
        assertTrue(autoFit.cellWidth * 80f <= 480.5f)
        assertTrue(autoFit.cellHeight * 24f <= 320.5f)

        val zoomed = measureAutoFitGridMetrics(
            backend = backend,
            isMono = false,
            viewportSize = Size(480f, 320f),
            cols = 80,
            rows = 24,
            zoom = 2.5f,
            pan = Offset(10_000f, -10_000f)
        )
        assertTrue(zoomed.originX <= 0.5f)
        assertTrue(zoomed.originY >= 320f - zoomed.cellHeight * 24f - 0.5f)
    }

    @Test
    fun `drawTerminalBufferCells renders cursor ANSI styles wide CJK compression and E Ink tiers`() {
        val emulator = TerminalEmulator(initialCols = 24, initialRows = 6)
        emulator.processText("\u001b[1mH\u001b[0m\u001b[2m.\u001b[0m\u001b[4;9mX\u001b[0m\u001b[31m中\u001b[0m")

        val colorBackend = RecordingTerminalCanvasBackend(wideGlyphAdvanceMultiplier = 2.4f)
        val colorPalette = TerminalPaletteRegistry.CYBERDECK_DARK
        val metrics =
            measureInteractiveGridMetrics(colorBackend, textSizePx = 20f, padHorizontalPx = 6f, padVerticalPx = 4f)
        emulator.withLock {
            drawTerminalBufferCells(
                backend = colorBackend,
                emulator = this,
                drawCtx = TerminalCellDrawContext(
                    palette = colorPalette,
                    metrics = metrics,
                    drawCursor = true,
                    drawDiffGutter = false
                )
            )
        }

        assertTrue(
            colorBackend.rects.any {
                it.colorArgb == colorPalette.cursorColor && it.alphaOverride == colorPalette.cursorAlpha
            },
            "Expected cursor block with palette cursorAlpha"
        )
        val boldGlyph = colorBackend.glyphs.first { it.text == "H" }
        assertTrue(boldGlyph.useFakeBold)
        val wideGlyph = colorBackend.glyphs.first { it.text == "中" }
        assertTrue(wideGlyph.scaleX < 1f, "Expected scaleX < 1 when glyph exceeds 2*cellWidth*1.04f")
        assertTrue(
            colorBackend.rects.count {
                !it.isStroke && !it.isRound && it.bottom - it.top == 1.5f
            } >= 2,
            "Expected underline and strikethrough rects for X"
        )

        val monoBackend = RecordingTerminalCanvasBackend()
        val monoPalette = TerminalPaletteRegistry.EINK_MONOCHROME
        emulator.withLock {
            drawTerminalBufferCells(
                backend = monoBackend,
                emulator = this,
                drawCtx = TerminalCellDrawContext(
                    palette = monoPalette,
                    metrics = metrics,
                    drawCursor = false,
                    drawDiffGutter = false
                )
            )
        }
        val monoHeading = monoBackend.glyphs.first { it.text == "H" }
        val monoMuted = monoBackend.glyphs.first { it.text == "." }
        val monoBody = monoBackend.glyphs.first { it.text == "X" }
        assertTrue(monoHeading.useBoldTypeface && monoHeading.useFillAndStroke)
        assertFalse(monoMuted.useFillAndStroke)
        assertTrue(monoBody.useFillAndStroke && !monoBody.useBoldTypeface)
    }

    @Test
    fun `drawTerminalBufferCells draws Kaleido diff gutter and preserves embedded ARGB alpha`() {
        val emulator = TerminalEmulator(initialCols = 24, initialRows = 6)
        emulator.processText("\u001b[32m+ added line\u001b[0m\r\n")
        val backend = RecordingTerminalCanvasBackend()
        val kaleido = TerminalPaletteRegistry.EINK_KALEIDO
        val metrics = measureInteractiveGridMetrics(backend, textSizePx = 18f, padHorizontalPx = 6f, padVerticalPx = 4f)
        emulator.withLock {
            drawTerminalBufferCells(
                backend = backend,
                emulator = this,
                drawCtx = TerminalCellDrawContext(
                    palette = kaleido,
                    metrics = metrics,
                    drawCursor = false,
                    drawDiffGutter = true
                )
            )
        }
        assertTrue(backend.rects.any { it.colorArgb == EinkDiffKind.ADD.kaleidoColor && it.alphaOverride == -1 })
    }

    @Test
    fun `drawTerminalVirtualPointer and drawTerminalMagnifier render cleanly via pure backend`() {
        val emulator = TerminalEmulator(initialCols = 30, initialRows = 10)
        emulator.processText("Hello magnifying glass\r\n")
        val backend = RecordingTerminalCanvasBackend()
        val palette = TerminalPaletteRegistry.CYBERDECK_DARK
        val metrics = measureInteractiveGridMetrics(backend, textSizePx = 20f, padHorizontalPx = 6f, padVerticalPx = 4f)

        emulator.withLock {
            drawTerminalVirtualPointer(
                backend = backend,
                emulator = this,
                spec = TerminalPointerDrawSpec(
                    palette = palette,
                    metrics = metrics,
                    pointerCol = 3.5f,
                    pointerRow = 0.5f,
                    snappedCol0 = 3,
                    snappedRow0 = 0,
                    isDragging = false,
                    density = 2f
                )
            )
            val magLayout = resolveTerminalMagnifierLayout(
                TerminalMagnifierInput(
                    focusCol0 = 3,
                    focusRow0 = 0,
                    viewportWidthPx = 600f,
                    viewportHeightPx = 400f,
                    cellWidth = metrics.cellWidth,
                    cellHeight = metrics.cellHeight,
                    padHorizontalPx = metrics.originX,
                    padVerticalPx = metrics.originY,
                    density = 2f,
                    cols = cols,
                    rows = rows
                )
            )
            drawTerminalMagnifier(
                backend = backend,
                emulator = this,
                ctx = TerminalMagnifierDrawContext(
                    layout = magLayout,
                    palette = palette,
                    baseMetrics = metrics,
                    density = 2f,
                    localSelection = null,
                    scratch = TerminalMagnifierScratch()
                )
            )
        }

        assertEquals(1, backend.polygons.size)
        assertEquals(7, backend.polygons.single().pointCount)
        assertEquals(1, backend.clipRoundRectCount)
        assertEquals(backend.saveCount, backend.restoreCount)
        assertTrue(backend.rects.any { it.isRound && it.alphaOverride == 34 })
        assertTrue(backend.glyphs.any { it.text == "H" })
    }

    @Test
    fun `resolveEffectiveColorArgb preserves embedded alpha on sentinel and clamps explicit overrides`() {
        val translucent = 0x44336699
        assertEquals(translucent, resolveEffectiveColorArgb(translucent, -1))
        assertEquals(0x80336699.toInt(), resolveEffectiveColorArgb(translucent, 0x80))
        assertEquals(0x00336699, resolveEffectiveColorArgb(translucent, 0))
        assertEquals(0xFF336699.toInt(), resolveEffectiveColorArgb(translucent, 400))
    }

    @Test
    fun `ActiveCanvasSlot enforces scoped access reentrancy and restoration on exception`() {
        val slot = ActiveCanvasSlot<String>()
        val outsideFailure = runCatching { slot.require() }.exceptionOrNull()
        assertTrue(outsideFailure is IllegalStateException)

        slot.withValue("outer") {
            assertEquals("outer", slot.require())
            slot.withValue("inner") {
                assertEquals("inner", slot.require())
            }
            assertEquals("outer", slot.require())

            val innerErr = runCatching {
                slot.withValue("throwing") {
                    assertEquals("throwing", slot.require())
                    error("boom")
                }
            }.exceptionOrNull()
            assertTrue(innerErr is IllegalStateException)
            assertEquals("outer", slot.require())
        }

        val afterFailure = runCatching { slot.require() }.exceptionOrNull()
        assertTrue(afterFailure is IllegalStateException)
    }

    @Test
    fun `ReadOnlyAutoFitMetricsCache reuses cached metrics on identical frames and invalidates on changes`() {
        val backend = RecordingTerminalCanvasBackend()
        val cache = ReadOnlyAutoFitMetricsCache()

        val first = cache.resolve(
            backend = backend,
            isMono = false,
            viewportSize = Size(800f, 480f),
            cols = 80,
            rows = 24,
            zoom = 1f,
            pan = Offset.Zero
        )
        val callsAfterFirst = backend.fontMetricsCallCount
        assertTrue(callsAfterFirst > 0)

        val second = cache.resolve(
            backend = backend,
            isMono = false,
            viewportSize = Size(800f, 480f),
            cols = 80,
            rows = 24,
            zoom = 1f,
            pan = Offset.Zero
        )
        assertSame(first, second)
        assertEquals(callsAfterFirst, backend.fontMetricsCallCount)

        val zoomed = cache.resolve(
            backend = backend,
            isMono = false,
            viewportSize = Size(800f, 480f),
            cols = 80,
            rows = 24,
            zoom = 2f,
            pan = Offset(12f, -6f)
        )
        assertTrue(zoomed.textSizePx > first.textSizePx)
        assertTrue(backend.fontMetricsCallCount > callsAfterFirst)

        val callsAfterZoom = backend.fontMetricsCallCount
        val resized = cache.resolve(
            backend = backend,
            isMono = true,
            viewportSize = Size(1024f, 600f),
            cols = 100,
            rows = 30,
            zoom = 2f,
            pan = Offset(12f, -6f)
        )
        assertTrue(resized !== zoomed)
        assertTrue(backend.fontMetricsCallCount > callsAfterZoom)
    }
}
