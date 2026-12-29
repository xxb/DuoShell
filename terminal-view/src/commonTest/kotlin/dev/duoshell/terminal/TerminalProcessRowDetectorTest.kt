/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.terminal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TerminalProcessRowDetectorTest {

    private fun detect(
        emulator: TerminalEmulator,
        palette: TerminalPaletteSpec = TerminalPaletteRegistry.CYBERDECK_DARK,
        diffRows: Array<EinkDiffRowHighlight?>? = null,
        fontScale: Float = DEFAULT_PROCESS_ROW_FONT_SCALE,
        advanceScale: Float = DEFAULT_PROCESS_ROW_FONT_SCALE,
        isAgentSessionHint: Boolean? = null
    ): Array<CompactProcessRowLayout?>? = emulator.withLock {
        TerminalProcessRowDetector.detectVisibleProcessRows(
            ProcessRowDetectionRequest(
                emulator = this,
                palette = palette,
                diffRows = diffRows,
                fontScale = fontScale,
                advanceScale = advanceScale,
                isAgentSessionHint = isAgentSessionHint
            )
        )
    }

    @Test
    fun `returns null when scale is disabled or session hint marks plain shell`() {
        val term = TerminalEmulator(initialCols = 80, initialRows = 8)
        term.processText("▸ Thought for 2s\r\n● Ran 1 command\r\nReply line\r\n")

        assertNull(detect(term, fontScale = 1.0f))
        assertNull(detect(term, fontScale = 0.995f))
        assertNull(detect(term, fontScale = 0.78f, isAgentSessionHint = false))
    }

    @Test
    fun `never shrinks rows in non hct alternate screen editors like vim`() {
        val term = TerminalEmulator(initialCols = 80, initialRows = 8)
        term.processText("\u001B[?1049h")
        // Dim + italic lines inside vim (e.g. comments or prose)
        term.processText("\u001B[2;3m// regular code comment\u001B[0m\r\n")
        term.processText("\u001B[2;3m▸ Thought for 2s\u001B[0m\r\n")
        term.processText("fun main() {}\r\n")

        assertNull(detect(term, fontScale = 0.78f, isAgentSessionHint = null))
    }

    @Test
    fun `hct normal mode detects dim italic process rows while protecting chrome prose code and cursor`() {
        val term = TerminalEmulator(initialCols = 80, initialRows = 14)
        term.processText("\u001B[?1049h")
        // Row 0: hct top tab bar
        term.processText("[ ⏏ ] [ ▾ Work ] ╱ [ 1:claude ] [ + ]\r\n")
        // Row 1: user prompt
        term.processText("❯ fix the bug\r\n")
        // Row 2: hct normal-mode styled process row (DIM + ITALIC)
        term.processText("\u001B[2;3m▸ Thought for 3.2s\u001B[0m\r\n")
        // Row 3: indented dim-italic continuation
        term.processText("\u001B[2;3m  Inspecting terminal renderer...\u001B[0m\r\n")
        // Row 4: tool call
        term.processText("\u001B[2;3m● Read(TerminalCanvasRenderer.kt)\u001B[0m\r\n")
        // Row 5: substep
        term.processText("\u001B[2;3m  └ Read 120 lines\u001B[0m\r\n")
        // Row 6: collapsed summary
        term.processText("\u001B[2;3m… 3 more actions …\u001B[0m\r\n")
        // Row 7: normal AI reply prose
        term.processText("Here is the fix:\r\n")
        // Row 8-10: fenced code block containing a fake thought line
        term.processText("```kotlin\r\n")
        term.processText("▸ Thought for 9s\r\n")
        term.processText("```\r\n")
        // Row 11: numbered code line
        term.processText("  42 │ val x = 1\r\n")
        // Row 12: cursor row (should never shrink even if styled)
        term.processText("\u001B[2;3m❯ typing here\u001B[0m\r\n")
        // Row 13: hct bottom quota bar with interactive ▼ BOT badge (must stay normal size)
        term.processText("\u001B[2;3m██████▋░ 83% [ ▼ BOT (+3) ]\u001B[0m")
        term.processText("\u001B[13;5H")

        val rows = detect(term, fontScale = 0.78f)
        assertNotNull(rows)
        val detected = rows!!

        assertNull(detected[0], "Row 0 hct top bar must stay normal size")
        assertNull(detected[1], "Row 1 user prompt must stay normal size")
        assertNotNull(detected[2], "Row 2 thought header should shrink")
        assertNotNull(detected[3], "Row 3 indented thought continuation should shrink")
        assertEquals(2, detected[3]!!.indentCol)
        assertNotNull(detected[4], "Row 4 tool call should shrink")
        assertNotNull(detected[5], "Row 5 substep should shrink")
        assertEquals(2, detected[5]!!.indentCol)
        assertNotNull(detected[6], "Row 6 collapsed summary should shrink")
        assertNull(detected[7], "Row 7 AI reply prose must stay normal size")
        assertNull(detected[8], "Row 8 code fence opener must stay normal size")
        assertNull(detected[9], "Row 9 line inside code fence must stay normal size")
        assertNull(detected[10], "Row 10 code fence closer must stay normal size")
        assertNull(detected[11], "Row 11 numbered code line must stay normal size")
        assertNull(detected[12], "Row 12 active cursor row must stay normal size")
        assertNull(detected[13], "Row 13 hct bottom bar with ▼ BOT badge must stay normal size")
    }

    @Test
    fun `hct eink mode detects 777777 italic process rows without SGR DIM`() {
        val term = TerminalEmulator(initialCols = 80, initialRows = 8)
        term.processText("\u001B[?1049h")
        term.processText("[ ⏏ ] [ ▾ Work ] ╱ [ 1:codex ] [ + ]\r\n")
        // E-Ink process row: #777777 TrueColor + ITALIC, no DIM
        term.processText("\u001B[3;38;2;119;119;119mChecking git status for changes\u001B[0m\r\n")
        // Normal reply text in black
        term.processText("\u001B[38;2;0;0;0mAll checks pass.\u001B[0m\r\n")

        val rows = detect(
            term,
            palette = TerminalPaletteRegistry.EINK_MONOCHROME,
            fontScale = 0.78f
        )
        assertNotNull(rows)
        assertNull(rows!![0])
        assertNotNull(rows[1], "E-Ink #777777 italic process row should shrink")
        assertNull(rows[2], "Normal reply text must stay normal size")
    }

    @Test
    fun `direct ssh agent session detects heuristic tool calls spinners and excludes comments or box frames`() {
        val term = TerminalEmulator(initialCols = 80, initialRows = 12)
        // Row 0: heuristic tool call without italic/dim
        term.processText("● Explored 4 files\r\n")
        // Row 1: braille spinner
        term.processText("⠋ Thinking about edge cases...\r\n")
        // Row 2: substep
        term.processText("  └ Tip: check tests\r\n")
        // Row 3: dimmed italic code comment (must NOT shrink)
        term.processText("\u001B[2;3m// This is a code comment\u001B[0m\r\n")
        // Row 4: box frame border (must NOT shrink)
        term.processText("└────────────────────┘\r\n")
        // Row 5: inverse banner (must NOT shrink)
        term.processText("\u001B[7m● Ran 1 command\u001B[0m\r\n")
        // Row 6: normal prose
        term.processText("Done.\r\n")

        val rows = detect(term, fontScale = 0.75f)
        assertNotNull(rows)
        val detected = rows!!

        assertNotNull(detected[0], "Row 0 tool action should shrink")
        assertNotNull(detected[1], "Row 1 braille spinner should shrink")
        assertNotNull(detected[2], "Row 2 substep should shrink")
        assertNull(detected[3], "Row 3 code comment must stay normal size")
        assertNull(detected[4], "Row 4 box frame must stay normal size")
        assertNull(detected[5], "Row 5 inverse banner must stay normal size")
        assertNull(detected[6], "Row 6 normal prose must stay normal size")
    }

    @Test
    fun `bottom statuslines for agy pi codex and claude shrink while preserving full width bg and protecting prose`() {
        val term = TerminalEmulator(initialCols = 100, initialRows = 10)
        // Row 0..5: normal reply & prompt above bottom zone
        term.processText("Reply mentioning Claude Opus · 80% left in body.\r\n")
        term.processText("Second reply line.\r\n")
        term.processText("\r\n\r\n\r\n")
        // Row 5: cursor row
        term.processText("❯ \r\n")
        // Row 6 (bottom zone -4): pi path + branch line
        term.processText("~/codes/DuoShell (main)\r\n")
        // Row 7 (bottom zone -3): pi token + model line
        term.processText("↑4.2k ↓1.8k R12k W3.1k $0.024 14.2%/200k (auto)   (google) gemini-4-neon • medium\r\n")
        // Row 8 (bottom zone -2): agy tinted custom-bg statusline
        term.processText(
            "\u001B[48;2;30;34;42m Orchestrator · Gemini 3.1 Pro · 85% left · ? for shortcuts \u001B[0m\r\n"
        )
        // Row 9 (bottom zone -1): codex statusline
        term.processText("gpt-5.4 high · 72% context left · ~/codes/DuoShell")
        // Place cursor on row 5
        term.processText("\u001B[6;3H")

        val rows = detect(term, fontScale = 0.78f)
        assertNotNull(rows)
        val detected = rows!!

        assertNull(detected[0], "Row 0 body mention outside bottom zone must stay normal size")
        assertNull(detected[5], "Row 5 cursor prompt row must stay normal size")
        assertNotNull(detected[6], "Row 6 pi path/branch footer should shrink")
        assertTrue(detected[6]!!.preserveFullRowBackground)
        assertNotNull(detected[7], "Row 7 pi token/model footer should shrink")
        assertTrue(detected[7]!!.preserveFullRowBackground)
        assertNotNull(detected[8], "Row 8 agy custom-bg statusline should shrink")
        assertTrue(detected[8]!!.preserveFullRowBackground)
        assertNotNull(detected[9], "Row 9 codex statusline should shrink")
        assertTrue(detected[9]!!.preserveFullRowBackground)
    }

    @Test
    fun `bottom zone protects normal reply prose and bullet lists from shrinking`() {
        val term = TerminalEmulator(initialCols = 100, initialRows = 6)
        term.processText("Intro\r\n")
        term.processText("❯ \r\n")
        term.processText("1. Use Claude Opus for planning.\r\n")
        term.processText("Here is the updated code in ~/codes/DuoShell.\r\n")
        term.processText("⏵⏵ accept edits on (shift+tab to cycle)")
        term.processText("\u001B[2;3H")

        val rows = detect(term, fontScale = 0.78f)
        assertNotNull(rows)
        val detected = rows!!

        assertNull(detected[2], "Numbered reply list in bottom zone must stay normal size")
        assertNull(detected[3], "Sentence ending with period in bottom zone must stay normal size")
        assertNotNull(detected[4], "Claude shortcut/mode footer should shrink")
    }

    @Test
    fun `wrapped bottom statuslines stay compact across soft wrapped and multi row continuations`() {
        // 1. Soft-wrapped statusline on narrow 45-col phone screen
        val narrow = TerminalEmulator(initialCols = 45, initialRows = 8)
        narrow.processText("Reply\r\n\r\n\r\n❯ \r\n")
        // Row 4 wraps into Row 5 (no \r\n -> terminal sets wrapped = true on Row 4)
        narrow.processText("↑4.2k ↓1.8k $0.024 14.2%/200k (google) gemini-4-neon • medium")
        narrow.processText("\u001B[4;3H")

        val narrowRows = detect(narrow, fontScale = 0.78f)
        assertNotNull(narrowRows)
        assertNull(narrowRows!![3], "Cursor prompt row stays normal")
        assertNotNull(narrowRows[4], "Wrapped statusline row 1 should shrink")
        assertNotNull(narrowRows[5], "Soft-wrapped statusline continuation row 2 should also shrink")
        assertTrue(narrowRows[5]!!.preserveFullRowBackground)

        // 2. Hard-wrapped 2-row custom-bg agy statusline + hard-wrapped tail
        val wide = TerminalEmulator(initialCols = 80, initialRows = 10)
        wide.processText("Reply\r\n\r\n\r\n\r\n❯ \r\n")
        // Row 5: custom-bg header half without status tokens
        wide.processText("\u001B[48;2;30;34;42m DuoShell-workspace \u001B[0m\r\n")
        // Row 6: custom-bg main statusline row
        wide.processText("\u001B[48;2;30;34;42m Gemini 3.1 Pro · 85% left \u001B[0m\r\n")
        // Row 7: custom-bg wrapped continuation without keywords
        wide.processText("\u001B[48;2;30;34;42m feat/branch-name \u001B[0m\r\n")
        // Row 8: hard-wrapped muted tail without custom bg
        wide.processText("• medium")
        wide.processText("\u001B[5;3H")

        val wideRows = detect(wide, fontScale = 0.78f)
        assertNotNull(wideRows)
        val detected = wideRows!!
        assertNull(detected[4], "Row 4 cursor prompt stays normal")
        assertNotNull(detected[5], "Row 5 custom-bg header backfill should shrink")
        assertNotNull(detected[6], "Row 6 custom-bg statusline should shrink")
        assertNotNull(detected[7], "Row 7 custom-bg wrapped continuation should shrink")
        assertNotNull(detected[8], "Row 8 hard-wrapped statusline tail should shrink")
    }

    @Test
    fun `compact layout geometry preserves indent and packs glyphs smoothly`() {
        val layout = CompactProcessRowLayout(
            indentCol = 2,
            fontScale = 0.78f,
            advanceScale = 0.80f
        )
        val originX = 10f
        val cellWidth = 10f

        // Leading indent stays on exact grid coordinates
        assertEquals(10f, layout.colLeftX(originX, cellWidth, 0), 0.001f)
        assertEquals(20f, layout.colLeftX(originX, cellWidth, 1), 0.001f)
        assertEquals(30f, layout.colLeftX(originX, cellWidth, 2), 0.001f)

        // Columns after indentCol pack tightly at cellWidth * advanceScale
        assertEquals(38f, layout.colLeftX(originX, cellWidth, 3), 0.001f)
        assertEquals(46f, layout.colLeftX(originX, cellWidth, 4), 0.001f)
        assertEquals(8f, layout.spanWidth(cellWidth, 2, 1), 0.001f)
        assertEquals(16f, layout.spanWidth(cellWidth, 2, 2), 0.001f)
        assertEquals(MIN_PROCESS_ROW_FONT_SCALE, sanitizeProcessRowFontScale(0.40f), 0.001f)
        assertEquals(0.55f, MIN_PROCESS_ROW_FONT_SCALE, 0.001f)
        assertTrue(sanitizeProcessRowFontScale(Float.NaN) == DEFAULT_PROCESS_ROW_FONT_SCALE)
    }

    @Test
    fun `bridges single blank line in muted thinking block and detects error cross tool prefix`() {
        val term = TerminalEmulator(initialCols = 80, initialRows = 10)
        // Row 0: dim-italic thinking with a short non-italic inline code span (~80% styled >= 75%)
        term.processText("\u001B[2;3mInspecting renderer \u001B[0;2mfoo\u001B[2;3m layout\u001B[0m\r\n")
        // Row 1: blank separator inside thinking
        term.processText("\r\n")
        // Row 2: muted non-italic continuation after 1 blank line
        term.processText("\u001B[2mSecond paragraph of reasoning without italic\u001B[0m\r\n")
        // Row 3: compact error tool line with ✗ prefix
        term.processText("✗ Ran \$ gradle test\r\n")
        // Row 4: normal reply prose
        term.processText("Fixed the issue.\r\n")

        val rows = detect(term, fontScale = 0.65f)
        assertNotNull(rows)
        val detected = rows!!
        assertNotNull(detected[0], "Row 0 mixed inline-code thinking row should shrink")
        assertNull(detected[1], "Row 1 blank row stays null")
        assertNotNull(detected[2], "Row 2 muted continuation after 1 blank should shrink")
        assertNotNull(detected[3], "Row 3 error tool prefix should shrink")
        assertNull(detected[4], "Row 4 normal prose must stay normal size")
    }

    @Test
    fun `visual row layout compresses heights pulls scrollback bottom anchored and preserves hit mapping`() {
        val term = TerminalEmulator(initialCols = 80, initialRows = 8, maxScrollback = 50)
        // Push 5 history lines into scrollback
        for (i in 1..5) {
            term.processText("History line $i\r\n")
        }
        // Now fill the 8-row live viewport with 5 compact process rows + 2 prose rows + cursor row
        term.processText("● Read(a.kt)\r\n")
        term.processText("● Read(b.kt)\r\n")
        term.processText("● Read(c.kt)\r\n")
        term.processText("● Read(d.kt)\r\n")
        term.processText("● Read(e.kt)\r\n")
        term.processText("Reply line 1\r\n")
        term.processText("Reply line 2\r\n")
        term.processText("❯ ")

        val metrics = TerminalGridMetrics(
            textSizePx = 20f,
            cellWidth = 12f,
            cellHeight = 20f,
            baselineOffset = 15f,
            originX = 4f,
            originY = 10f
        )
        val layout = term.withLock {
            val processRows = TerminalProcessRowDetector.detectVisibleProcessRows(
                ProcessRowDetectionRequest(
                    emulator = this,
                    palette = TerminalPaletteRegistry.CYBERDECK_DARK,
                    diffRows = null,
                    fontScale = 0.65f,
                    advanceScale = 0.65f
                )
            )
            TerminalVisualRowLayout.build(
                VisualRowLayoutRequest(
                    emulator = this,
                    metrics = metrics,
                    palette = TerminalPaletteRegistry.CYBERDECK_DARK,
                    diffRows = null,
                    processRows = processRows,
                    rowRange = null,
                    fontScale = 0.65f,
                    advanceScale = 0.65f
                )
            )
        }

        assertTrue(layout.hasCompressedHeights, "Normal screen with compact rows must compress heights")
        // 5 process rows * (1 - 0.65) = 1.75 rows freed -> at least 1 extra scrollback row pulled (viewportRow = -1)
        assertTrue(layout.slots.first().viewportRow < 0, "Freed vertical space must pull at least 1 scrollback row")
        // Bottom live row (row 7) must remain flush at originY + rows * cellHeight = 10 + 160 = 170
        val lastSlot = layout.slots.last()
        assertEquals(7, lastSlot.viewportRow)
        assertEquals(170f, lastSlot.botY, 0.5f)
        // Hit-testing roundtrip: clicking middle of pulled scrollback row returns viewportRow = -1
        val pulledSlot = layout.slots.first()
        assertEquals(pulledSlot.viewportRow, layout.yToViewportRow(pulledSlot.topY + pulledSlot.height * 0.5f))
        assertEquals(0, layout.yToClampedViewportRow0(pulledSlot.topY + pulledSlot.height * 0.5f))
        // Clicking middle of cursor row (row 7) maps back to row 7
        assertEquals(7, layout.yToViewportRow(layout.rowTopY(7) + layout.rowHeight(7) * 0.5f))
    }

    @Test
    fun `visual row layout stays top anchored without scrollback and uniform in alternate screen`() {
        val metrics = TerminalGridMetrics(
            textSizePx = 20f,
            cellWidth = 12f,
            cellHeight = 20f,
            baselineOffset = 15f,
            originX = 4f,
            originY = 10f
        )

        // 1. Fresh main screen without scrollback stays top-anchored at originY
        val fresh = TerminalEmulator(initialCols = 80, initialRows = 8, maxScrollback = 50)
        fresh.processText("● Read(a.kt)\r\n● Read(b.kt)\r\nReply\r\n❯ ")
        val freshLayout = fresh.withLock {
            val processRows = TerminalProcessRowDetector.detectVisibleProcessRows(
                ProcessRowDetectionRequest(
                    emulator = this,
                    palette = TerminalPaletteRegistry.CYBERDECK_DARK,
                    diffRows = null,
                    fontScale = 0.65f,
                    advanceScale = 0.65f
                )
            )
            TerminalVisualRowLayout.build(
                VisualRowLayoutRequest(
                    emulator = this,
                    metrics = metrics,
                    palette = TerminalPaletteRegistry.CYBERDECK_DARK,
                    diffRows = null,
                    processRows = processRows,
                    rowRange = null,
                    fontScale = 0.65f,
                    advanceScale = 0.65f
                )
            )
        }
        assertTrue(freshLayout.hasCompressedHeights)
        assertEquals(0, freshLayout.slots.first().viewportRow)
        assertEquals(10f, freshLayout.slots.first().topY, 0.01f)
        assertEquals(13f, freshLayout.slots.first().height, 0.01f)

        // 2. Alternate screen (hct) stays uniform so top/bottom TUI bars never float
        val alt = TerminalEmulator(initialCols = 80, initialRows = 8, maxScrollback = 50)
        alt.processText("\u001B[?1049h")
        alt.processText("[ ⏏ ] [ ▾ Work ] ╱ [ 1:claude ] [ + ]\r\n")
        alt.processText("\u001B[2;3m▸ Thought for 3s\u001B[0m\r\n")
        alt.processText("Reply\r\n")
        val altLayout = alt.withLock {
            val processRows = TerminalProcessRowDetector.detectVisibleProcessRows(
                ProcessRowDetectionRequest(
                    emulator = this,
                    palette = TerminalPaletteRegistry.CYBERDECK_DARK,
                    diffRows = null,
                    fontScale = 0.65f,
                    advanceScale = 0.65f
                )
            )
            TerminalVisualRowLayout.build(
                VisualRowLayoutRequest(
                    emulator = this,
                    metrics = metrics,
                    palette = TerminalPaletteRegistry.CYBERDECK_DARK,
                    diffRows = null,
                    processRows = processRows,
                    rowRange = null,
                    fontScale = 0.65f,
                    advanceScale = 0.65f
                )
            )
        }
        assertTrue(!altLayout.hasCompressedHeights, "Alt screen must preserve uniform grid row heights")
        assertEquals(20f, altLayout.rowHeight(1), 0.01f)
        assertNotNull(altLayout.slots[1].compactRow, "Alt screen process row still shrinks font scale")
    }

    @Test
    fun `magnifier maps compressed rows and signed scrollback rows accurately`() {
        val term = TerminalEmulator(initialCols = 80, initialRows = 8, maxScrollback = 50)
        for (i in 1..4) {
            term.processText("History line $i\r\n")
        }
        term.processText("● Read(a.kt)\r\n")
        term.processText("● Read(b.kt)\r\n")
        term.processText("● Read(c.kt)\r\n")
        term.processText("● Read(d.kt)\r\n")
        term.processText("● Read(e.kt)\r\n")
        term.processText("Reply line 1\r\n")
        term.processText("Reply line 2\r\n")
        term.processText("❯ ")

        val metrics = TerminalGridMetrics(
            textSizePx = 20f,
            cellWidth = 12f,
            cellHeight = 20f,
            baselineOffset = 15f,
            originX = 4f,
            originY = 10f
        )
        val (compressed, uniformWithScrollback) = term.withLock {
            val processRows = TerminalProcessRowDetector.detectVisibleProcessRows(
                ProcessRowDetectionRequest(
                    emulator = this,
                    palette = TerminalPaletteRegistry.CYBERDECK_DARK,
                    diffRows = null,
                    fontScale = 0.65f,
                    advanceScale = 0.65f
                )
            )
            val comp = TerminalVisualRowLayout.build(
                VisualRowLayoutRequest(
                    emulator = this,
                    metrics = metrics,
                    palette = TerminalPaletteRegistry.CYBERDECK_DARK,
                    diffRows = null,
                    processRows = processRows,
                    rowRange = null,
                    fontScale = 0.65f,
                    advanceScale = 0.65f
                )
            )
            val uni = TerminalVisualRowLayout.build(
                VisualRowLayoutRequest(
                    emulator = this,
                    metrics = metrics,
                    palette = TerminalPaletteRegistry.CYBERDECK_DARK,
                    diffRows = null,
                    processRows = null,
                    rowRange = -1..2,
                    fontScale = 1.0f,
                    advanceScale = 1.0f
                )
            )
            comp to uni
        }

        assertTrue(compressed.minViewportRow <= -1, "Expected pulled scrollback row < 0")

        // Monochrome layout preserves negative focusRow0 = -1, anchors to slot center, and flips below near top
        val pulledSlot = compressed.slots.first { it.viewportRow == -1 }
        val magLayout = resolveTerminalMagnifierLayout(
            TerminalMagnifierInput(
                focusCol0 = 5,
                focusRow0 = -1,
                viewportWidthPx = 900f,
                viewportHeightPx = 600f,
                cellWidth = metrics.cellWidth,
                cellHeight = metrics.cellHeight,
                padHorizontalPx = metrics.originX,
                padVerticalPx = metrics.originY,
                density = 2f,
                cols = 80,
                rows = 8,
                visualLayout = compressed
            )
        )
        assertEquals(-1, magLayout.focusRow0)
        assertEquals(pulledSlot.topY + 0.5f * pulledSlot.height, magLayout.anchorYPx, 0.01f)
        assertTrue(magLayout.flippedBelow, "Pulled scrollback row near top should flip loupe below")

        // Continuous center row maps pulled row -1 and shifted row 5 accurately
        assertEquals(
            -0.5f,
            resolveMagnifierGridCenterRow(pulledSlot.topY + 0.5f * pulledSlot.height, metrics, 8, compressed),
            0.01f
        )
        val shiftedSlot = compressed.slots.first { it.viewportRow == 5 }
        val shiftedCenterY = shiftedSlot.topY + 0.5f * shiftedSlot.height
        assertEquals(5.5f, resolveMagnifierGridCenterRow(shiftedCenterY, metrics, 8, compressed), 0.01f)

        // Row range allows negative scrollback rows and uniform builder resolves row -1 content
        val range = resolveMagnifierRowRange(
            layout = magLayout.copy(topPx = 0f, heightPx = 80f),
            magOriginY = 40f,
            magCellH = 20f,
            rows = 8,
            minRow = compressed.minViewportRow
        )
        assertTrue(-1 in range, "Magnifier row range must include -1")
        val uniformNegSlot = uniformWithScrollback.slots.first()
        assertEquals(-1, uniformNegSlot.viewportRow)
        assertEquals("History line 4", uniformNegSlot.rowObj.toPlainString())
    }

    @Test
    fun `virtual pointer bounds and tip follow compressed visual row geometry`() {
        val term = TerminalEmulator(initialCols = 80, initialRows = 8, maxScrollback = 50)
        term.processText("● Read(a.kt)\r\n● Read(b.kt)\r\nReply line\r\n❯ ")

        val metrics = TerminalGridMetrics(
            textSizePx = 20f,
            cellWidth = 12f,
            cellHeight = 20f,
            baselineOffset = 15f,
            originX = 4f,
            originY = 10f
        )
        val layout = term.withLock {
            val processRows = TerminalProcessRowDetector.detectVisibleProcessRows(
                ProcessRowDetectionRequest(
                    emulator = this,
                    palette = TerminalPaletteRegistry.CYBERDECK_DARK,
                    diffRows = null,
                    fontScale = 0.65f,
                    advanceScale = 0.65f
                )
            )
            TerminalVisualRowLayout.build(
                VisualRowLayoutRequest(
                    emulator = this,
                    metrics = metrics,
                    palette = TerminalPaletteRegistry.CYBERDECK_DARK,
                    diffRows = null,
                    processRows = processRows,
                    rowRange = null,
                    fontScale = 0.65f,
                    advanceScale = 0.65f
                )
            )
        }

        // Row 0 is compressed (height = 13px); row 2 ("Reply line") is shifted upward to topY = 36px
        val compactBounds = term.withLock { resolvePointerCellBounds(this, metrics, 2, 0, layout) }
        assertEquals(10f, compactBounds.top, 0.01f)
        assertEquals(23f, compactBounds.bottom, 0.01f)

        val shiftedBounds = term.withLock { resolvePointerCellBounds(this, metrics, 2, 2, layout) }
        assertEquals(36f, shiftedBounds.top, 0.01f)
        assertEquals(56f, shiftedBounds.bottom, 0.01f)

        // Monochrome tip stays at 88% of compressed row height
        val (_, monoTipY) = resolvePointerTip(
            metrics = metrics,
            bounds = compactBounds,
            position = PointerPosition(2f, 0f, 80, 8),
            isMonochrome = true,
            visualLayout = layout
        )
        assertEquals(10f + 13f * 0.88f, monoTipY, 0.01f)

        // Color tip tracks continuousRowToY smoothly across compact/normal boundaries
        val (_, colorTipMidCompact) = resolvePointerTip(
            metrics = metrics,
            bounds = compactBounds,
            position = PointerPosition(2f, 0.5f, 80, 8),
            isMonochrome = false,
            visualLayout = layout
        )
        assertEquals(16.5f, colorTipMidCompact, 0.01f)
        val (_, colorTipMidShifted) = resolvePointerTip(
            metrics = metrics,
            bounds = shiftedBounds,
            position = PointerPosition(2f, 2.5f, 80, 8),
            isMonochrome = false,
            visualLayout = layout
        )
        assertEquals(46f, colorTipMidShifted, 0.01f)
    }

    @Test
    fun `ime pre edit vertical metrics and cursor visual geometry react to compressed scale`() {
        val term = TerminalEmulator(initialCols = 80, initialRows = 8, maxScrollback = 50)
        term.processText("● Read(a.kt)\r\n● Read(b.kt)\r\n❯ ")

        val metrics = TerminalGridMetrics(
            textSizePx = 20f,
            cellWidth = 12f,
            cellHeight = 20f,
            baselineOffset = 15f,
            originX = 4f,
            originY = 10f
        )
        val (uniformLayout, compressedLayout) = term.withLock {
            val uni = TerminalVisualRowLayout.build(
                VisualRowLayoutRequest(
                    emulator = this,
                    metrics = metrics,
                    palette = TerminalPaletteRegistry.CYBERDECK_DARK,
                    diffRows = null,
                    processRows = null,
                    rowRange = null,
                    fontScale = 1.0f,
                    advanceScale = 1.0f
                )
            )
            val processRows = TerminalProcessRowDetector.detectVisibleProcessRows(
                ProcessRowDetectionRequest(
                    emulator = this,
                    palette = TerminalPaletteRegistry.CYBERDECK_DARK,
                    diffRows = null,
                    fontScale = 0.65f,
                    advanceScale = 0.65f
                )
            )
            val comp = TerminalVisualRowLayout.build(
                VisualRowLayoutRequest(
                    emulator = this,
                    metrics = metrics,
                    palette = TerminalPaletteRegistry.CYBERDECK_DARK,
                    diffRows = null,
                    processRows = processRows,
                    rowRange = null,
                    fontScale = 0.65f,
                    advanceScale = 0.65f
                )
            )
            uni to comp
        }

        // Pre-edit on compressed row 0 shrinks height and scales font to 0.65f
        val compactPreEdit = resolveInlineImePreEditVerticalMetrics(0, metrics, compressedLayout)
        assertEquals(10f, compactPreEdit.topPx, 0.01f)
        assertEquals(13f, compactPreEdit.rowHeightPx, 0.01f)
        assertEquals(23f, compactPreEdit.bottomPx, 0.01f)
        assertEquals(0.65f, compactPreEdit.heightScale, 0.01f)

        // Pre-edit on normal row 2 keeps full heightScale = 1f at shifted topPx
        val normalPreEdit = resolveInlineImePreEditVerticalMetrics(2, metrics, compressedLayout)
        assertEquals(36f, normalPreEdit.topPx, 0.01f)
        assertEquals(20f, normalPreEdit.rowHeightPx, 0.01f)
        assertEquals(56f, normalPreEdit.bottomPx, 0.01f)
        assertEquals(1.0f, normalPreEdit.heightScale, 0.01f)

        // Changing processRowFontScale on an idle fresh screen changes cursor visual geometry
        val uniformCursor = resolveCursorVisualGeometry(uniformLayout, term.cursorRow)
        val compressedCursor = resolveCursorVisualGeometry(compressedLayout, term.cursorRow)
        assertEquals(50f, uniformCursor.topPx, 0.01f)
        assertEquals(36f, compressedCursor.topPx, 0.01f)
        assertTrue(uniformCursor != compressedCursor, "Cursor geometry must differ when scale changes")
    }
}
