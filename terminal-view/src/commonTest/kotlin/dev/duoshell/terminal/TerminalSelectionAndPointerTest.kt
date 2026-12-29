/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.terminal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

class TerminalSelectionAndPointerTest {

    @Test
    fun `extractSelectionText handles ascii reverse drag trailing spaces soft wraps CJK wide chars and scrollback`() {
        val term = TerminalEmulator(initialCols = 10, initialRows = 5, maxScrollback = 20)
        // Row 0: "hello   " (hard newline)
        // Row 1-2: "abcdefghij" + "kl" (soft wrapped -> joined without '\n')
        // Row 3: "你好AB" (wide CJK at 0..1 and 2..3, 'A' at 4, 'B' at 5)
        term.processText("hello\r\nabcdefghijkl\r\n你好AB")

        // Forward single-line selection
        assertEquals(
            "ell",
            term.extractSelectionText(TerminalLocalSelection(anchorCol = 1, anchorRow = 0, focusCol = 3, focusRow = 0))
        )

        // Reverse drag across soft-wrapped rows joins cleanly without spurious newline
        assertEquals(
            "ijk",
            term.extractSelectionText(TerminalLocalSelection(anchorCol = 0, anchorRow = 2, focusCol = 8, focusRow = 1))
        )

        // Multi-line selection across hard newline trims trailing padding on hard line
        assertEquals(
            "hello\nabc",
            term.extractSelectionText(TerminalLocalSelection(anchorCol = 0, anchorRow = 0, focusCol = 2, focusRow = 1))
        )

        // CJK wide char selection starting/ending on continuation half (col 1 / col 3) includes full glyph
        assertEquals(
            "你好A",
            term.extractSelectionText(TerminalLocalSelection(anchorCol = 1, anchorRow = 3, focusCol = 4, focusRow = 3))
        )
        assertEquals(
            "好",
            term.extractSelectionText(TerminalLocalSelection(anchorCol = 2, anchorRow = 3, focusCol = 3, focusRow = 3))
        )

        // Blank-only selection returns empty string so idle accidental copy never clobbers clipboard
        assertEquals(
            "",
            term.extractSelectionText(TerminalLocalSelection(anchorCol = 2, anchorRow = 4, focusCol = 8, focusRow = 4))
        )

        // Highlighting wide char when either lead or continuation cell falls in selection
        term.withLock {
            val row3 = activeBuffer.getVisibleRow(3, scrollOffset)
            val selLead = TerminalLocalSelection(anchorCol = 1, anchorRow = 3, focusCol = 4, focusRow = 3)
            assertTrue(selLead.containsCell(row = 3, col = 0, rowObj = row3, colsCount = cols))
            assertTrue(selLead.containsCell(row = 3, col = 2, rowObj = row3, colsCount = cols))
            assertTrue(selLead.containsCell(row = 3, col = 4, rowObj = row3, colsCount = cols))
            assertFalse(selLead.containsCell(row = 3, col = 5, rowObj = row3, colsCount = cols))
        }

        // Scrollback offset selection reads scrolled-into-view history accurately
        val histTerm = TerminalEmulator(initialCols = 16, initialRows = 3, maxScrollback = 20)
        for (i in 1..6) {
            histTerm.processText("hist-$i\r\n")
        }
        histTerm.scrollBy(3)
        val scrolledText = histTerm.extractSelectionText(
            TerminalLocalSelection(anchorCol = 0, anchorRow = 0, focusCol = 5, focusRow = 0)
        )
        assertTrue(scrolledText.startsWith("hist-"))
    }

    @Test
    fun `selection colors provide pure eink contrast and readable contrast across all palettes`() {
        val einkBg = TerminalSelectionColors.resolveBackground(TerminalPaletteRegistry.EINK_MONOCHROME)
        val einkFg = TerminalSelectionColors.resolveForeground(
            TerminalPaletteRegistry.EINK_MONOCHROME,
            originalFg = 0xFF000000.toInt(),
            selectionBg = einkBg
        )
        assertEquals(0xFF000000.toInt(), einkBg)
        assertEquals(0xFFFFFFFF.toInt(), einkFg)

        for (palette in TerminalPaletteRegistry.allSpecs) {
            val bg = TerminalSelectionColors.resolveBackground(palette)
            val fg = TerminalSelectionColors.resolveForeground(palette, palette.defaultFg, bg)
            assertTrue(AnsiPalette.contrastRatio(fg, bg) >= 4.5, "Expected >= 4.5 contrast for palette ${palette.id}")
        }
    }

    @Test
    fun `resolveTerminalMagnifierLayout floats above finger flips near top edge and clamps to narrow viewports`() {
        // Middle of viewport -> floats above focused cell
        val normal = resolveTerminalMagnifierLayout(
            TerminalMagnifierInput(
                focusCol0 = 20,
                focusRow0 = 10,
                viewportWidthPx = 900f,
                viewportHeightPx = 600f,
                cellWidth = 10f,
                cellHeight = 20f,
                padHorizontalPx = 12f,
                padVerticalPx = 8f,
                density = 2f,
                cols = 80,
                rows = 24
            )
        )
        assertFalse(normal.flippedBelow)
        assertTrue(normal.topPx + normal.heightPx < 8f + 10f * 20f)
        assertTrue(normal.leftPx >= 16f && normal.leftPx + normal.widthPx <= 900f - 16f)

        // Top row -> flips cleanly below focused cell
        val topEdge = resolveTerminalMagnifierLayout(
            TerminalMagnifierInput(
                focusCol0 = 2,
                focusRow0 = 0,
                viewportWidthPx = 900f,
                viewportHeightPx = 600f,
                cellWidth = 10f,
                cellHeight = 20f,
                padHorizontalPx = 12f,
                padVerticalPx = 8f,
                density = 2f,
                cols = 80,
                rows = 24
            )
        )
        assertTrue(topEdge.flippedBelow)
        assertTrue(topEdge.topPx > 8f + 20f)
        assertEquals(16f, topEdge.leftPx, 0.01f)

        // Very narrow split pane -> clamps width inside margins
        val narrow = resolveTerminalMagnifierLayout(
            TerminalMagnifierInput(
                focusCol0 = 8,
                focusRow0 = 5,
                viewportWidthPx = 220f,
                viewportHeightPx = 400f,
                cellWidth = 10f,
                cellHeight = 20f,
                padHorizontalPx = 8f,
                padVerticalPx = 6f,
                density = 2f,
                cols = 20,
                rows = 18
            )
        )
        assertTrue(narrow.leftPx >= 16f)
        assertTrue(narrow.leftPx + narrow.widthPx <= 220f - 16f + 0.1f)
    }

    @Test
    fun `pointer kinematics scales precision vs fast flick and isotropic vertical cell aspect`() {
        val (slowDx, slowDy) = TerminalPointerKinematics.computeCellDelta(
            dxDp = 2f,
            dyDp = 2f,
            cellAspectRatio = 0.5f
        )
        val (fastDx, fastDy) = TerminalPointerKinematics.computeCellDelta(
            dxDp = 30f,
            dyDp = 30f,
            cellAspectRatio = 0.5f
        )
        // Slow glide gain < fast flick gain
        assertTrue((fastDx / 30f) > (slowDx / 2f) * 2.5f)
        // Isotropic aspect scaling: vertical cell delta is half horizontal cell delta when aspect=0.5
        assertEquals(slowDx * 0.5f, slowDy, 0.001f)
        assertEquals(fastDx * 0.5f, fastDy, 0.001f)
    }

    @Test
    fun `pointer controller routes remote mouse drag with tab switch safety and local fallback copy`() {
        val ptr = TerminalPointerController()

        // 1. Remote mouse drag session
        val mouseTerm = TerminalEmulator(initialCols = 40, initialRows = 12)
        mouseTerm.processText("\u001B[?1000h\u001B[?1002h\u001B[?1006h")
        val sentMouse = mutableListOf<String>()
        val copied = mutableListOf<String>()

        ptr.beginPointerDrag(
            sessionId = "s1",
            emulator = mouseTerm,
            sendRemoteBytes = { sentMouse.add(it.decodeToString()) },
            lock = false
        )
        assertEquals(TerminalPointerDragMode.REMOTE_MOUSE_DRAG, ptr.dragMode)
        assertEquals(1, sentMouse.size)
        assertTrue(sentMouse[0].endsWith("M"))

        // Switching active session mid-drag cleanly sends release to originating s1 and never leaks
        ptr.onSessionChanged("s2")
        assertEquals(TerminalPointerDragMode.NONE, ptr.dragMode)
        assertEquals(2, sentMouse.size)
        assertTrue(sentMouse[1].endsWith("m"))

        // 2. Local fallback selection without mouse mode + requireMovementForLocalCopy guard
        val plainTerm = TerminalEmulator(initialCols = 40, initialRows = 6)
        plainTerm.processText("alpha beta gamma")
        // Position pointer at col 0, row 0 by moving far up-left
        ptr.moveByDp(-400f, -400f, plainTerm.cols, plainTerm.rows)
        assertEquals(0, ptr.snappedCol)
        assertEquals(0, ptr.snappedRow)

        // Button press & release WITHOUT moving -> requireMovementForLocalCopy skips copy
        ptr.beginPointerDrag("s2", plainTerm, sendRemoteBytes = null, lock = false)
        assertEquals(TerminalPointerDragMode.LOCAL_SELECTING, ptr.dragMode)
        ptr.endPointerDrag(
            emulator = plainTerm,
            onCopyLocalText = { copied.add(it) },
            cancel = false,
            requireMovementForLocalCopy = true
        )
        assertTrue(copied.isEmpty())
        assertNull(ptr.localSelection)

        // Drag Lock: anchor -> multi-stroke move -> primary click commits & copies
        ptr.beginPointerDrag("s2", plainTerm, sendRemoteBytes = null, lock = true)
        assertTrue(ptr.dragLockActive)
        // Advance ~4.5 columns cleanly right
        repeat(6) {
            ptr.moveByDp(10f, 0f, plainTerm.cols, plainTerm.rows)
        }
        assertTrue(ptr.snappedCol >= 4)
        ptr.clickAtPointer(
            button = 0,
            emulator = plainTerm,
            sendRemoteBytes = null,
            onCopyLocalText = { copied.add(it) }
        )
        assertFalse(ptr.dragLockActive)
        assertEquals(TerminalPointerDragMode.NONE, ptr.dragMode)
        assertEquals(1, copied.size)
        assertTrue(copied[0].startsWith("alpha"))
        assertNotNull(ptr.localSelection)
        assertEquals(1L, ptr.copiedBadgeSeq)

        // Local selection gesture guard compatibility
        assertTrue(TerminalTouchGeometry.canEnterLongPressLocalSelection(hasLocalSelectionSupport = true))
        assertFalse(TerminalTouchGeometry.canEnterLongPressLocalSelection(hasLocalSelectionSupport = false))
        assertEquals(
            TerminalGestureMode.LOCAL_SELECTING,
            TerminalTouchGeometry.resolveMultiTouchMode(
                currentMode = TerminalGestureMode.LOCAL_SELECTING,
                scrollStepDispatched = false
            )
        )
    }

    @Test
    fun `extractSelectionText omits synthetic wide char wrap padding while keeping real spaces on wrapped lines`() {
        val cjkWrapTerm = TerminalEmulator(initialCols = 10, initialRows = 3, maxScrollback = 10)
        cjkWrapTerm.processText("abcdefghi你")
        assertEquals(
            "abcdefghi你",
            cjkWrapTerm.extractSelectionText(
                TerminalLocalSelection(anchorCol = 0, anchorRow = 0, focusCol = 2, focusRow = 1)
            )
        )

        val spaceWrapTerm = TerminalEmulator(initialCols = 10, initialRows = 3, maxScrollback = 10)
        spaceWrapTerm.processText("abcdefghi x")
        assertEquals(
            "abcdefghi x",
            spaceWrapTerm.extractSelectionText(
                TerminalLocalSelection(anchorCol = 0, anchorRow = 0, focusCol = 0, focusRow = 1)
            )
        )
    }

    @Test
    fun `press only 1000h mode emits left click on button tap without move and local copy on drag`() {
        val term = TerminalEmulator(initialCols = 20, initialRows = 6, maxScrollback = 10)
        term.processText("alpha beta gamma")
        term.processText("\u001b[?1000h\u001b[?1006h")

        val sent = mutableListOf<String>()
        val copied = mutableListOf<String>()
        val ptr = TerminalPointerController()

        // Move pointer to col=0, row=0 -> begin non-locked Left Hold Drag and release immediately -> sends click
        ptr.moveByDp(-500f, -500f, term)
        ptr.beginPointerDrag(
            sessionId = "s1",
            emulator = term,
            sendRemoteBytes = { sent.add(it.decodeToString()) },
            lock = false
        )
        ptr.endPointerDrag(
            emulator = term,
            onCopyLocalText = { copied.add(it) },
            cancel = false,
            requireMovementForLocalCopy = true
        )
        assertEquals(listOf("\u001b[<0;1;1M", "\u001b[<0;1;1m"), sent)
        assertTrue(copied.isEmpty())

        // Dragging across local text copies selection instead of sending a click
        sent.clear()
        ptr.beginPointerDrag(
            sessionId = "s1",
            emulator = term,
            sendRemoteBytes = { sent.add(it.decodeToString()) },
            lock = false
        )
        ptr.moveByDp(60f, 0f, term)
        ptr.endPointerDrag(
            emulator = term,
            onCopyLocalText = { copied.add(it) },
            cancel = false,
            requireMovementForLocalCopy = true
        )
        assertTrue(sent.isEmpty())
        assertEquals(1, copied.size)
        assertTrue(copied[0].startsWith("a"))

        // Cancelled press must emit neither click nor copy
        sent.clear()
        copied.clear()
        ptr.beginPointerDrag(
            sessionId = "s1",
            emulator = term,
            sendRemoteBytes = { sent.add(it.decodeToString()) },
            lock = false
        )
        ptr.cancelActiveDrag()
        assertTrue(sent.isEmpty())
        assertTrue(copied.isEmpty())
    }

    @Test
    fun `select lock preserves buffer anchor across scrollback scrolling and clears on alt screen`() {
        val term = TerminalEmulator(initialCols = 24, initialRows = 3, maxScrollback = 20)
        for (i in 1..6) {
            term.processText("line-$i\r\n")
        }
        term.processText("line-7")

        val ptr = TerminalPointerController()
        // Move to end of row 1 ("line-6") while at scrollOffset = 0 and start Select Lock
        ptr.moveByDp(-500f, -500f, term)
        ptr.moveByDp(500f, 0f, term)
        ptr.moveByDp(0f, 10f, term)
        ptr.moveByDp(0f, 10f, term)
        assertEquals(1, ptr.snappedRow)

        ptr.beginPointerDrag(sessionId = "s1", emulator = term, sendRemoteBytes = null, lock = true)
        val anchorLogicalBefore = ptr.localSelection?.anchorLogicalRow
        assertNotNull(anchorLogicalBefore)

        // Two-finger scroll up 2 lines and extend focus up-left to (col=0, row=0) on "line-3"
        term.scrollBy(2)
        ptr.updateViewportMetrics(term.cols, term.rows, 10f, 20f, term.scrollOffset)
        ptr.moveByDp(-500f, -500f, term)
        assertEquals(0, ptr.snappedRow)
        assertEquals(anchorLogicalBefore, ptr.localSelection?.anchorLogicalRow)

        val copied = mutableListOf<String>()
        ptr.endPointerDrag(
            emulator = term,
            onCopyLocalText = { copied.add(it) },
            cancel = false,
            requireMovementForLocalCopy = false
        )
        assertEquals(1, copied.size)
        assertEquals("line-3\nline-4\nline-5\nline-6", copied[0])

        // Entering alternate screen resets active local selection
        ptr.beginPointerDrag(sessionId = "s1", emulator = term, sendRemoteBytes = null, lock = true)
        assertNotNull(ptr.localSelection)
        ptr.syncAltScreenMode(isUsingAltBuffer = true)
        assertNull(ptr.localSelection)
        assertEquals(TerminalPointerDragMode.NONE, ptr.dragMode)
    }

    @Test
    fun `resolveHysteresisCell1Based dampens minor boundary jitter while allowing deliberate crossing`() {
        val grid = TerminalCellGridGeometry(
            padHorizontalPx = 10f,
            padVerticalPx = 8f,
            cellWidth = 20f,
            cellHeight = 40f,
            cols = 40,
            rows = 20
        )
        val prevCell = 5 to 3
        // Col 5 occupies x=[90..110), Row 3 occupies y=[88..128)
        // Slight tremor +/-15% beyond col 5 / row 3 seams stays anchored on prevCell
        assertEquals(prevCell, TerminalTouchGeometry.resolveHysteresisCell1Based(113f, 108f, prevCell, grid))
        assertEquals(prevCell, TerminalTouchGeometry.resolveHysteresisCell1Based(87f, 108f, prevCell, grid))
        assertEquals(prevCell, TerminalTouchGeometry.resolveHysteresisCell1Based(100f, 134f, prevCell, grid))
        assertEquals(prevCell, TerminalTouchGeometry.resolveHysteresisCell1Based(100f, 82f, prevCell, grid))

        // Deliberate move beyond 18% horizontal / 20% vertical deadband transitions cleanly
        assertEquals(6 to 3, TerminalTouchGeometry.resolveHysteresisCell1Based(115f, 108f, prevCell, grid))
        assertEquals(4 to 3, TerminalTouchGeometry.resolveHysteresisCell1Based(85f, 108f, prevCell, grid))
        assertEquals(5 to 4, TerminalTouchGeometry.resolveHysteresisCell1Based(100f, 138f, prevCell, grid))
        assertEquals(5 to 2, TerminalTouchGeometry.resolveHysteresisCell1Based(100f, 78f, prevCell, grid))
    }

    @Test
    fun `resolveTerminalMagnifierLayout supports continuous anchors and vertical flip hysteresis`() {
        val baseInput = TerminalMagnifierInput(
            focusCol0 = 12,
            focusRow0 = 4,
            viewportWidthPx = 900f,
            viewportHeightPx = 600f,
            cellWidth = 10f,
            cellHeight = 20f,
            padHorizontalPx = 12f,
            padVerticalPx = 8f,
            density = 2f,
            cols = 80,
            rows = 24
        )
        val continuousA = resolveTerminalMagnifierLayout(
            baseInput.copy(focusXPx = 200f, focusYPx = 300f)
        )
        val continuousB = resolveTerminalMagnifierLayout(
            baseInput.copy(focusXPx = 206f, focusYPx = 300f)
        )
        assertEquals(6f, continuousB.anchorXPx - continuousA.anchorXPx, 0.01f)
        assertEquals(6f, continuousB.leftPx - continuousA.leftPx, 0.01f)

        // Near top deadband: freshly approaching stays above (when aboveTop >= margin),
        // whereas already-flipped loupe holds below until clearing hysteresis
        val yInDeadband = 245f
        val freshNearTop = resolveTerminalMagnifierLayout(
            baseInput.copy(focusCol0 = 12, focusRow0 = 5, focusXPx = 200f, focusYPx = yInDeadband)
        )
        val alreadyFlippedNearTop = resolveTerminalMagnifierLayout(
            baseInput.copy(
                focusCol0 = 12,
                focusRow0 = 5,
                focusXPx = 200f,
                focusYPx = yInDeadband,
                previouslyFlippedBelow = true
            )
        )
        assertFalse(freshNearTop.flippedBelow)
        assertTrue(alreadyFlippedNearTop.flippedBelow)
    }

    @Test
    fun `DEC synchronized output 2026 defers mid frame invalidation until frame completion`() {
        val term = TerminalEmulator(initialCols = 40, initialRows = 10, maxScrollback = 20)
        val initialVersion = term.renderVersion.value

        // Enter synchronized output (?2026h) and simulate a clear + partial redraw across chunks
        term.processText("\u001b[?2026h\u001b[2Jhello ")
        assertEquals(initialVersion, term.renderVersion.value)

        // Next chunk finishes redraw and exits synchronized output (?2026l)
        term.processText("world\u001b[?2026l")
        assertTrue(term.renderVersion.value > initialVersion)

        // Normal output outside ?2026h invalidates immediately again
        val afterSyncVersion = term.renderVersion.value
        term.processText("!")
        assertTrue(term.renderVersion.value > afterSyncVersion)

        // Back-to-back frame transition (?2026l ... ?2026h) inside one chunk keeps frame 2 held
        term.processText("\u001b[?2026hframe1")
        assertEquals(afterSyncVersion + 1L, term.renderVersion.value)
        val beforeBoundaryVersion = term.renderVersion.value
        term.processText("-end\u001b[?2026l\u001b[?2026h\u001b[2Jframe2")
        assertEquals(beforeBoundaryVersion, term.renderVersion.value)
        term.processText("-more")
        assertEquals(beforeBoundaryVersion, term.renderVersion.value)
        term.processText("\u001b[?2026l")
        assertTrue(term.renderVersion.value > beforeBoundaryVersion)

        // Independent timeout flushes a stalled ?2026h frame even if no further bytes arrive
        val beforeStallVersion = term.renderVersion.value
        term.processText("\u001b[?2026hstalled")
        assertEquals(beforeStallVersion, term.renderVersion.value)
        val flushedByTimerVersion = runBlocking {
            withTimeout(1_500L) {
                term.renderVersion.first { it > beforeStallVersion }
            }
        }
        assertTrue(flushedByTimerVersion > beforeStallVersion)

        // fullReset clears any stuck synchronized output guard
        term.processText("\u001b[?2026hpartial")
        val stuckVersion = term.renderVersion.value
        term.fullReset()
        assertTrue(term.renderVersion.value > stuckVersion)
    }
}
