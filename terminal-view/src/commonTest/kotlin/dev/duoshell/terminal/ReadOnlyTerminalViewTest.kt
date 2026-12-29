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
import kotlin.test.assertTrue

class ReadOnlyTerminalViewTest {

    @Test
    fun `computeAutoFitScale fits width and height without clipping or wrapping`() {
        // Wide grid (160 cols x 40 rows), 10x20 ref cells -> 1600x800 natural vs 320x200 viewport:
        // width factor = 320 / 1600 = 0.20, height factor = 200 / 800 = 0.25 -> min = 0.20
        val wideScale = computeAutoFitScale(
            viewportSize = Size(320f, 200f),
            cols = 160,
            rows = 40,
            refCellSize = Size(10f, 20f)
        )
        assertEquals(0.20f, wideScale, 0.0001f)

        // Tall grid (40 cols x 40 rows), 10x20 ref cells -> 400x800 natural vs 320x200 viewport:
        // width factor = 320 / 400 = 0.80, height factor = 200 / 800 = 0.25 -> min = 0.25
        val tallScale = computeAutoFitScale(
            viewportSize = Size(320f, 200f),
            cols = 40,
            rows = 40,
            refCellSize = Size(10f, 20f)
        )
        assertEquals(0.25f, tallScale, 0.0001f)

        // Degenerate zero/negative inputs clamp safely and return positive scale
        val degenerate = computeAutoFitScale(
            viewportSize = Size(0f, -10f),
            cols = 0,
            rows = -5,
            refCellSize = Size(0f, 0f)
        )
        assertTrue(degenerate > 0f)
    }

    @Test
    fun `clampReadOnlyTerminalPan centers fitted content and bounds zoomed panning symmetrically`() {
        val centered = clampReadOnlyTerminalPan(
            pan = Offset(45f, -30f),
            contentSize = Size(280f, 160f),
            viewportSize = Size(320f, 200f)
        )
        assertEquals(Offset.Zero, centered)

        // Content is 520x300 in 320x200 -> max symmetric pan is (+/-100, +/-50)
        val zoomedClamp = clampReadOnlyTerminalPan(
            pan = Offset(180f, -120f),
            contentSize = Size(520f, 300f),
            viewportSize = Size(320f, 200f)
        )
        assertEquals(Offset(100f, -50f), zoomedClamp)
    }

    @Test
    fun `read only emulator consumes raw hc observe stream with TrueColor and alt screen without write back`() {
        val rawObserveChunk = (
            "\u001B]10;?\u001B\\" +
                "\u001B]11;?\u001B\\" +
                "\u001B[16t\u001B[c" +
                "\u001B[!p\u001B[?1049l\u001B[H\u001B[2J\u001B[?1049h" +
                "\u001B[1;1H\u001B[0m\u001B[38;2;255;100;50mHELLO_TRUECOLOR\u001B[0m\r\n" +
                "\u001B[38;5;2mLINE2\u001B[0m"
            ).encodeToByteArray()

        // Strictly read-only observe emulator registers no onWriteBack callback
        val emulator = TerminalEmulator(initialCols = 68, initialRows = 25, maxScrollback = 200)
        emulator.processBytes(rawObserveChunk)

        emulator.withLock {
            assertTrue(isUsingAltBuffer)
            assertEquals(68, cols)
            assertEquals(25, rows)
            val row0 = activeBuffer.getScreenRow(0)
            val row1 = activeBuffer.getScreenRow(1)
            assertEquals("HELLO_TRUECOLOR", row0.toPlainString())
            assertEquals("LINE2", row1.toPlainString())
            assertEquals(AnsiPalette.packRgb(255, 100, 50), row0.fgColors[0])
            assertEquals(AnsiPalette.indexedColorToken(2), row1.fgColors[0])
            assertFalse(AnsiPalette.isDefaultFgToken(row0.fgColors[0]))
        }
    }
}
