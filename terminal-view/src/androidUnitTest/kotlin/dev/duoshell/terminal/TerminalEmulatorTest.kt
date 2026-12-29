/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.terminal

import androidx.lifecycle.Lifecycle
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TerminalEmulatorTest {

    @Test
    fun `utf8 streaming split across chunks and cjk double width align accurately`() {
        val term = TerminalEmulator(initialCols = 20, initialRows = 6)
        val fullBytes = "你好Claude!".toByteArray(Charsets.UTF_8)

        // Feed 1 byte at a time to verify streaming UTF-8 state machine
        for (b in fullBytes) {
            term.processBytes(byteArrayOf(b))
        }

        // '你' (2 cols) + '好' (2 cols) + "Claude!" (7 cols) = cursor at col 11
        assertEquals(0, term.cursorRow)
        assertEquals(11, term.cursorCol)
        assertEquals("你好Claude!", term.activeBuffer.getScreenRow(0).toPlainString())

        // Box-drawing & Braille spinners stay width 1
        assertEquals(1, WcWidth.width('─'.code))
        assertEquals(1, WcWidth.width('⠋'.code))
        assertEquals(2, WcWidth.width('中'.code))
    }

    @Test
    fun `truecolor sgr alt screen buffer and dsr cursor query respond properly`() {
        var response = ""
        val term = TerminalEmulator(
            initialCols = 40,
            initialRows = 10,
            onWriteBack = { response = String(it, Charsets.US_ASCII) }
        )

        term.processText("PrimaryPrompt$ ")
        // Switch to Alt Screen (?1049h), move to row 3 col 5, print TrueColor text, query DSR 6n
        term.processText("\u001B[?1049h\u001B[3;5H\u001B[38;2;0;245;155mTUI\u001B[0m\u001B[6n")
        assertEquals("\u001B[3;8R", response)
        assertTrue(term.activeBuffer.dumpVisibleText().contains("TUI"))

        // Exit Alt Screen (?1049l) -> restores PrimaryPrompt$ and saved cursor
        term.processText("\u001B[?1049l")
        assertEquals("PrimaryPrompt$", term.activeBuffer.getScreenRow(0).toPlainString())
        assertEquals(15, term.cursorCol)
    }

    @Test
    fun `sgr mouse click drag and center wheel avoid row 1 tab collision in herdr tui`() {
        val term = TerminalEmulator(initialCols = 80, initialRows = 24)
        assertNull(term.encodeMousePressOrNull(10, 1))
        assertNull(term.encodeWheelOrNull(scrollUp = true))

        // Enable crossterm / herdr-tui mouse capture (?1000h ?1002h ?1003h ?1006h), then disable ?1003l only
        term.processText("\u001B[?1000h\u001B[?1002h\u001B[?1003h\u001B[?1006h\u001B[?1003l")
        assertTrue(term.mouseTrackingMode)
        assertTrue(term.mouseDragTrackingMode)
        assertTrue(term.isRemoteMouseWheelActive())

        // 1. Default / center wheel targets viewport center (40, 12), NEVER row 1 top tab bar!
        assertEquals(
            "\u001B[<64;40;12M",
            String(term.encodeCenterWheelOrNull(scrollUp = true)!!, Charsets.US_ASCII)
        )
        assertEquals(
            "\u001B[<65;40;12M",
            String(term.encodeWheelOrNull(scrollUp = false)!!, Charsets.US_ASCII)
        )

        // 2. Touch geometry maps pixels accurately and guards vertical scroll row >= 2
        val (col1, row1) = TerminalTouchGeometry.pixelToCell1Based(
            x = 6f + 15 * 10f + 2f,
            y = 4f + 0 * 20f + 3f,
            padHorizontalPx = 6f,
            padVerticalPx = 4f,
            cellWidth = 10f,
            cellHeight = 20f,
            cols = 80,
            rows = 24
        )
        assertEquals(16, col1)
        assertEquals(1, row1)
        assertEquals(2, TerminalTouchGeometry.safeScrollRow1Based(row1, totalRows = 24))

        // Tapping row 1 still emits exact SGR click on row 1 so top tabs remain clickable!
        assertEquals(
            "\u001B[<0;16;1M",
            String(term.encodeMousePressOrNull(col1, row1)!!, Charsets.US_ASCII)
        )
        assertEquals(
            "\u001B[<0;16;1m",
            String(term.encodeMouseReleaseOrNull(col1, row1)!!, Charsets.US_ASCII)
        )

        // Long-press drag emits SGR button-motion code 32
        assertEquals(
            "\u001B[<32;22;8M",
            String(term.encodeMouseDragOrNull(22, 8)!!, Charsets.US_ASCII)
        )

        // Wheel step damping scales up when remote SGR wheel is active
        assertTrue(
            TerminalTouchGeometry.wheelStepDistancePx(20f, remoteMouseWheelActive = true) >
                TerminalTouchGeometry.wheelStepDistancePx(20f, remoteMouseWheelActive = false)
        )

        // Long-press mouse drag is entered ONLY when remote sink + drag tracking + press packet exist
        val samplePress = term.encodeMousePressOrNull(10, 5)
        assertTrue(
            TerminalTouchGeometry.canEnterLongPressMouseDrag(
                hasRemoteSink = true,
                mouseDragTrackingMode = term.mouseDragTrackingMode,
                pressSeq = samplePress
            )
        )
        assertFalse(
            TerminalTouchGeometry.canEnterLongPressMouseDrag(
                hasRemoteSink = false,
                mouseDragTrackingMode = true,
                pressSeq = samplePress
            )
        )
        assertFalse(
            TerminalTouchGeometry.canEnterLongPressMouseDrag(
                hasRemoteSink = true,
                mouseDragTrackingMode = false,
                pressSeq = samplePress
            )
        )
        assertFalse(
            TerminalTouchGeometry.canEnterLongPressMouseDrag(
                hasRemoteSink = true,
                mouseDragTrackingMode = true,
                pressSeq = null
            )
        )

        // Session mode reset clears all mouse tracking flags
        term.resetSessionModes()
        assertFalse(term.mouseTrackingMode)
        assertFalse(term.mouseDragTrackingMode)
    }

    @Test
    fun `horizontal wheel encodes xterm buttons 66 and 67 in SGR and X10 modes while staying silent without mouse mode`() {
        val term = TerminalEmulator(initialCols = 300, initialRows = 24)

        // 1. Plain shell (primary screen, no mouse tracking) -> MUST return null (never inject stray bytes!)
        assertNull(term.encodeHorizontalWheelOrNull(scrollLeft = true))
        assertNull(term.encodeHorizontalWheelOrNull(scrollLeft = false, col1Based = 12, row1Based = 5))

        // 2. Non-mouse Alternate Screen (e.g. `less` / `nano`: ?1049h without ?1000h) -> MUST ALSO return null
        //    so horizontal swipes never move the cursor unexpectedly in non-mouse alt-screen apps!
        term.processText("\u001B[?1049h")
        assertNull(term.encodeHorizontalWheelOrNull(scrollLeft = true, col1Based = 12, row1Based = 5))
        assertNull(term.encodeHorizontalWheelOrNull(scrollLeft = false))

        // 3. Legacy X10/normal mouse mode (?1000h without ?1006h):
        //    - ScrollLeft  (btn 66 -> 32 + 66 = 98 = 'b')
        //    - ScrollRight (btn 67 -> 32 + 67 = 99 = 'c')
        //    - Coordinates > 223 return null safely instead of overflowing single-byte encoding
        term.processText("\u001B[?1000h")
        assertArrayEquals(
            byteArrayOf(
                0x1B,
                '['.code.toByte(),
                'M'.code.toByte(),
                (32 + 66).toByte(),
                (32 + 10).toByte(),
                (32 + 4).toByte()
            ),
            term.encodeHorizontalWheelOrNull(scrollLeft = true, col1Based = 10, row1Based = 4)
        )
        assertArrayEquals(
            byteArrayOf(
                0x1B,
                '['.code.toByte(),
                'M'.code.toByte(),
                (32 + 67).toByte(),
                (32 + 10).toByte(),
                (32 + 4).toByte()
            ),
            term.encodeHorizontalWheelOrNull(scrollLeft = false, col1Based = 10, row1Based = 4)
        )
        assertNull(term.encodeHorizontalWheelOrNull(scrollLeft = false, col1Based = 250, row1Based = 4))

        // 4. SGR mouse mode (?1006h): supports wide columns (> 223) and viewport-centered defaults
        term.processText("\u001B[?1006h")
        assertEquals(
            "\u001B[<66;250;4M",
            String(
                term.encodeHorizontalWheelOrNull(scrollLeft = true, col1Based = 250, row1Based = 4)!!,
                Charsets.US_ASCII
            )
        )
        assertEquals(
            "\u001B[<67;250;4M",
            String(
                term.encodeHorizontalWheelOrNull(scrollLeft = false, col1Based = 250, row1Based = 4)!!,
                Charsets.US_ASCII
            )
        )
        assertEquals(
            "\u001B[<67;150;12M",
            String(term.encodeCenterHorizontalWheelOrNull(scrollLeft = false)!!, Charsets.US_ASCII)
        )

        // 5. Touch axis disambiguation (2:1 slope), post-slop fast-flick excess carry, and standard step distance
        // natural shallow curved thumb swipe (~21 deg) -> HORIZONTAL
        assertEquals(
            TerminalScrollAxis.HORIZONTAL,
            TerminalTouchGeometry.classifyScrollAxis(
                totalDx = -90f,
                totalDy = 35f
            )
        )
        // ~33 deg initial fleshy thumb-pad roll -> rejected from horizontal lock (stays VERTICAL)
        assertEquals(
            TerminalScrollAxis.VERTICAL,
            TerminalTouchGeometry.classifyScrollAxis(
                totalDx = 36f,
                totalDy = -24f
            )
        )
        assertEquals(
            TerminalScrollAxis.VERTICAL,
            TerminalTouchGeometry.classifyScrollAxis(totalDx = 35f, totalDy = -90f)
        )
        // 45-deg diagonal defaults to vertical scroll
        assertEquals(
            TerminalScrollAxis.VERTICAL,
            TerminalTouchGeometry.classifyScrollAxis(
                totalDx = 50f,
                totalDy = 50f
            )
        )

        assertEquals(0f, TerminalTouchGeometry.postSlopExcessPx(deltaPx = 18f, touchSlopPx = 20f), 0.001f)
        assertEquals(65f, TerminalTouchGeometry.postSlopExcessPx(deltaPx = 85f, touchSlopPx = 20f), 0.001f)
        assertEquals(-65f, TerminalTouchGeometry.postSlopExcessPx(deltaPx = -85f, touchSlopPx = 20f), 0.001f)

        val density = 2.25f
        val tinyFontStep = TerminalTouchGeometry.horizontalWheelStepDistancePx(cellWidth = 12f, density = density)
        val normalFontStep = TerminalTouchGeometry.horizontalWheelStepDistancePx(cellWidth = 22f, density = density)
        val hugeFontStep = TerminalTouchGeometry.horizontalWheelStepDistancePx(cellWidth = 38f, density = density)
        assertEquals(15f * density, tinyFontStep, 0.01f)
        assertEquals(48.4f, normalFontStep, 0.01f)
        assertEquals(24f * density, hugeFontStep, 0.01f)

        // Standard 2x slop / 18dp horizontal commit slop
        assertEquals(54f, TerminalTouchGeometry.horizontalCommitSlopPx(touchSlopPx = 16f, density = 3f), 0.01f)
        assertEquals(60f, TerminalTouchGeometry.horizontalCommitSlopPx(touchSlopPx = 30f, density = 2f), 0.01f)

        // Two-stage horizontal commit + pre-step vertical escape
        val touchSlop = 18f
        val horizCommit = 40f
        assertEquals(
            TerminalGestureMode.UNDECIDED,
            TerminalTouchGeometry.resolveScrollLockTransition(
                totalDx = 12f,
                totalDy = -4f,
                touchSlopPx = touchSlop,
                horizCommitSlopPx = horizCommit
            )
        )
        // Initial shallow thumb-pad roll past touchSlop stages in PENDING_HORIZONTAL_SCROLL
        assertEquals(
            TerminalGestureMode.PENDING_HORIZONTAL_SCROLL,
            TerminalTouchGeometry.resolveScrollLockTransition(
                totalDx = 22f,
                totalDy = -5f,
                touchSlopPx = touchSlop,
                horizCommitSlopPx = horizCommit
            )
        )
        // Once thumb accelerates vertically, transitions immediately to VERTICAL_SCROLLING
        assertEquals(
            TerminalGestureMode.VERTICAL_SCROLLING,
            TerminalTouchGeometry.resolveScrollLockTransition(
                totalDx = 26f,
                totalDy = -55f,
                touchSlopPx = touchSlop,
                horizCommitSlopPx = horizCommit
            )
        )
        // Deliberate horizontal swipe past horizCommitSlopPx commits to HORIZONTAL_SCROLLING
        assertEquals(
            TerminalGestureMode.HORIZONTAL_SCROLLING,
            TerminalTouchGeometry.resolveScrollLockTransition(
                totalDx = -48f,
                totalDy = 10f,
                touchSlopPx = touchSlop,
                horizCommitSlopPx = horizCommit
            )
        )
        // Pre-step HORIZONTAL_SCROLLING escapes back to VERTICAL ONLY once vertical travel exceeds touchSlop
        assertTrue(
            TerminalTouchGeometry.shouldEscapeHorizontalToVertical(
                scrollStepDispatched = false,
                totalDx = 28f,
                totalDy = -45f,
                touchSlopPx = touchSlop
            )
        )
        assertTrue(
            TerminalTouchGeometry.shouldEscapeHorizontalToVertical(
                scrollStepDispatched = false,
                totalDx = 12f,
                totalDy = -24f,
                touchSlopPx = touchSlop
            )
        )
        // Reversing horizontally near the origin (|dy| <= touchSlop) must NOT mislock to vertical scroll
        assertFalse(
            TerminalTouchGeometry.shouldEscapeHorizontalToVertical(
                scrollStepDispatched = false,
                totalDx = 2f,
                totalDy = 2f,
                touchSlopPx = touchSlop
            )
        )
        assertFalse(
            TerminalTouchGeometry.shouldEscapeHorizontalToVertical(
                scrollStepDispatched = false,
                totalDx = 4f,
                totalDy = 14f,
                touchSlopPx = touchSlop
            )
        )
        assertFalse(
            TerminalTouchGeometry.shouldEscapeHorizontalToVertical(
                scrollStepDispatched = false,
                totalDx = -60f,
                totalDy = 12f,
                touchSlopPx = touchSlop
            )
        )
        assertFalse(
            TerminalTouchGeometry.shouldEscapeHorizontalToVertical(
                scrollStepDispatched = true,
                totalDx = 28f,
                totalDy = -45f,
                touchSlopPx = touchSlop
            )
        )

        // PENDING_HORIZONTAL_SCROLL retains horizontal candidacy when reversing through near-origin (|dy| <= slop)
        assertEquals(
            TerminalGestureMode.PENDING_HORIZONTAL_SCROLL,
            TerminalTouchGeometry.resolvePendingHorizontalTransition(
                totalDx = 2f,
                totalDy = 2f,
                touchSlopPx = touchSlop,
                horizCommitSlopPx = horizCommit
            )
        )
        assertEquals(
            TerminalGestureMode.PENDING_HORIZONTAL_SCROLL,
            TerminalTouchGeometry.resolvePendingHorizontalTransition(
                totalDx = 10f,
                totalDy = 14f,
                touchSlopPx = touchSlop,
                horizCommitSlopPx = horizCommit
            )
        )
        assertEquals(
            TerminalGestureMode.HORIZONTAL_SCROLLING,
            TerminalTouchGeometry.resolvePendingHorizontalTransition(
                totalDx = -48f,
                totalDy = 6f,
                touchSlopPx = touchSlop,
                horizCommitSlopPx = horizCommit
            )
        )
        assertEquals(
            TerminalGestureMode.VERTICAL_SCROLLING,
            TerminalTouchGeometry.resolvePendingHorizontalTransition(
                totalDx = 8f,
                totalDy = -26f,
                touchSlopPx = touchSlop,
                horizCommitSlopPx = horizCommit
            )
        )
    }

    @Test
    fun `horizontal scroll tracker handles angled slop, pause liftoff roll, micro-jitter, reversal, and staggered pinch`() {
        // 1. Axial post-slop projection preserves initial excess on ~25-deg curved thumb swipes
        //    where Euclidean distance (16.55px) exceeds touchSlop (16px) even though |dx| < 16px.
        val angledExcess = TerminalTouchGeometry.axialPostSlopExcessPx(
            primaryDeltaPx = -15f,
            crossDeltaPx = -7f,
            touchSlopPx = 16f
        )
        assertTrue(angledExcess < -0.45f && angledExcess > -0.55f)
        assertEquals(
            0f,
            TerminalTouchGeometry.axialPostSlopExcessPx(primaryDeltaPx = -12f, crossDeltaPx = -8f, touchSlopPx = 16f),
            0.001f
        )

        val stepPx = 71.5f
        val tracker = HorizontalScrollTracker(reversalSlopPx = 8f, minActiveTravelPx = 5.1f)

        // 2. Crisp fast swipe left emits 1 step (-1 -> ScrollRight), leaving -67.5px sub-step carry;
        //    pausing >110ms (even with capacitive micro-tremor <5.1px) drops stale carry so liftoff
        //    roll (-6px) NEVER emits a delayed second tab-switch packet!
        assertEquals(0, tracker.seedInitial(excessDx = -14f, currentX = 970f, eventTimeMs = 16L, stepPx = stepPx))
        assertEquals(-1, tracker.onMove(dx = -70f, currentX = 900f, eventTimeMs = 48L, stepPx = stepPx))
        assertEquals(0, tracker.onMove(dx = -55f, currentX = 845f, eventTimeMs = 80L, stepPx = stepPx))
        assertEquals(-67.5f, tracker.carryPx, 0.01f)

        // Capacitive micro-tremors while user holds finger stationary inspecting new tab
        assertEquals(0, tracker.onMove(dx = -0.6f, currentX = 844.4f, eventTimeMs = 120L, stepPx = stepPx))
        assertEquals(0, tracker.onMove(dx = 0.3f, currentX = 844.7f, eventTimeMs = 160L, stepPx = stepPx))
        // Past 110ms stationary threshold + liftoff roll (-6px) -> stale -67.5px carry is discarded!
        assertEquals(0, tracker.onMove(dx = -6f, currentX = 838.7f, eventTimeMs = 210L, stepPx = stepPx))
        assertEquals(-6f, tracker.carryPx, 0.01f)

        // 3. Transient opposite-sign sensor wiggle (<8px) folds back into exact physical displacement
        tracker.reset()
        assertEquals(0, tracker.seedInitial(excessDx = -67.5f, currentX = 500f, eventTimeMs = 10L, stepPx = stepPx))
        assertEquals(0, tracker.onMove(dx = 2.5f, currentX = 502.5f, eventTimeMs = 26L, stepPx = stepPx))
        assertEquals(-1, tracker.onMove(dx = -6.5f, currentX = 496f, eventTimeMs = 42L, stepPx = stepPx))

        // 4. Intentional mid-gesture direction reversal (>=8px) discards stale opposite carry so
        //    reversing right triggers ScrollLeft (+1) after 1 * stepPx rather than ~2 * stepPx!
        tracker.reset()
        assertEquals(0, tracker.seedInitial(excessDx = -67.5f, currentX = 500f, eventTimeMs = 10L, stepPx = stepPx))
        assertEquals(0, tracker.onMove(dx = 12f, currentX = 512f, eventTimeMs = 26L, stepPx = stepPx))
        assertEquals(12f, tracker.carryPx, 0.01f)
        assertEquals(1, tracker.onMove(dx = 60f, currentX = 572f, eventTimeMs = 42L, stepPx = stepPx))

        // 4b. Multi-step fast flick emits proportional steps (up to MAX_HORIZONTAL_STEPS_PER_FRAME)
        tracker.reset()
        assertEquals(
            -3,
            tracker.seedInitial(excessDx = -3.2f * stepPx, currentX = 300f, eventTimeMs = 10L, stepPx = stepPx)
        )
        assertEquals(
            -3,
            tracker.onMove(dx = -3.2f * stepPx, currentX = 80f, eventTimeMs = 26L, stepPx = stepPx)
        )

        // 5. Staggered two-finger pinch promotes pre-step scroll modes to PINCH_ZOOMING while
        //    preserving already-dispatched scroll or long-press drag modes.
        assertEquals(
            TerminalGestureMode.PINCH_ZOOMING,
            TerminalTouchGeometry.resolveMultiTouchMode(TerminalGestureMode.UNDECIDED, scrollStepDispatched = false)
        )
        assertEquals(
            TerminalGestureMode.PINCH_ZOOMING,
            TerminalTouchGeometry.resolveMultiTouchMode(
                TerminalGestureMode.PENDING_HORIZONTAL_SCROLL,
                scrollStepDispatched = false
            )
        )
        assertEquals(
            TerminalGestureMode.PINCH_ZOOMING,
            TerminalTouchGeometry.resolveMultiTouchMode(
                TerminalGestureMode.HORIZONTAL_SCROLLING,
                scrollStepDispatched = false
            )
        )
        assertEquals(
            TerminalGestureMode.PINCH_ZOOMING,
            TerminalTouchGeometry.resolveMultiTouchMode(
                TerminalGestureMode.VERTICAL_SCROLLING,
                scrollStepDispatched = false
            )
        )
        assertEquals(
            TerminalGestureMode.HORIZONTAL_SCROLLING,
            TerminalTouchGeometry.resolveMultiTouchMode(
                TerminalGestureMode.HORIZONTAL_SCROLLING,
                scrollStepDispatched = true
            )
        )
        assertEquals(
            TerminalGestureMode.MOUSE_DRAGGING,
            TerminalTouchGeometry.resolveMultiTouchMode(
                TerminalGestureMode.MOUSE_DRAGGING,
                scrollStepDispatched = false
            )
        )
    }

    @Test
    fun `inline IME pre-edit horizontal bounds align to cursor and shift left cleanly near right margin`() {
        // Normal cursor in left/middle columns -> starts right at cursorLeftPx
        val (leftNormal, rightNormal) = TerminalTouchGeometry.resolveInlinePreEditHorizontalBounds(
            cursorLeftPx = 120f,
            desiredWidthPx = 180f,
            viewportWidthPx = 900f,
            padHorizontalPx = 12f
        )
        assertEquals(120f, leftNormal, 0.01f)
        assertEquals(300f, rightNormal, 0.01f)

        // Cursor near right terminal margin -> shifts left so rightPx never exceeds (viewportWidth - pad)
        val (leftNearEdge, rightNearEdge) = TerminalTouchGeometry.resolveInlinePreEditHorizontalBounds(
            cursorLeftPx = 810f,
            desiredWidthPx = 200f,
            viewportWidthPx = 900f,
            padHorizontalPx = 12f
        )
        assertEquals(688f, leftNearEdge, 0.01f)
        assertEquals(888f, rightNearEdge, 0.01f)

        // Very long sentence exceeding narrow split-screen viewport -> clamps strictly to [pad, viewport - pad]
        val (leftWide, rightWide) = TerminalTouchGeometry.resolveInlinePreEditHorizontalBounds(
            cursorLeftPx = 200f,
            desiredWidthPx = 1200f,
            viewportWidthPx = 420f,
            padHorizontalPx = 10f
        )
        assertEquals(10f, leftWide, 0.01f)
        assertEquals(410f, rightWide, 0.01f)
    }

    @Test
    fun `osc52 decodes utf8 multiline clipboard payloads with bel 7bit st 8bit st and target variants`() {
        val copied = mutableListOf<String>()
        val term = TerminalEmulator(
            initialCols = 40,
            initialRows = 6,
            onClipboardCopy = { copied.add(it) }
        )
        val sample = "你好，Helix!\nval x = 1 + 2"
        val b64 = Base64.getEncoder().encodeToString(sample.toByteArray(Charsets.UTF_8))

        term.processText("\u001B]52;c;$b64\u0007")
        term.processText("\u001B]52;c;$b64\u001B\\")
        term.processText("\u001B]52;;$b64\u001B\\")
        term.processText("\u001B]52;p;$b64\u0007")
        term.processText("\u001B]52;s0;$b64\u0007")
        term.processText("\u001B]52;$b64\u0007")

        val eightBitStFrame = "\u001B]52;c;$b64".toByteArray(Charsets.UTF_8) + byteArrayOf(0x9C.toByte())
        term.processBytes(eightBitStFrame)

        assertEquals(7, copied.size)
        copied.forEach { assertEquals(sample, it) }
        assertEquals("", term.activeBuffer.dumpVisibleText().trim())
    }

    @Test
    fun `osc52 handles chunked delivery mime wrapped base64 and large payloads over 10kb`() {
        val copied = mutableListOf<String>()
        val term = TerminalEmulator(
            initialCols = 80,
            initialRows = 10,
            onClipboardCopy = { copied.add(it) }
        )

        val largeText = buildString {
            repeat(300) { idx ->
                append("line-$idx: 中文剪贴板同步测试 payload_alpha_beta_gamma\n")
            }
        }
        assertTrue(largeText.toByteArray(Charsets.UTF_8).size > 16_000)

        val mimeBase64 = Base64.getMimeEncoder(76, "\r\n".toByteArray(Charsets.US_ASCII))
            .encodeToString(largeText.toByteArray(Charsets.UTF_8))
        assertTrue(mimeBase64.length > 8192)
        assertTrue(mimeBase64.contains("\r\n"))

        val frameBytes = "\u001B]52;c;$mimeBase64\u001B\\".toByteArray(Charsets.UTF_8)
        // Feed in uneven chunks that split escape sequences, base64 lines, and ST terminator
        var pos = 0
        while (pos < frameBytes.size) {
            val step = ((pos % 17) + 1).coerceAtMost(frameBytes.size - pos)
            term.processBytes(frameBytes, offset = pos, length = step)
            pos += step
        }

        assertEquals(listOf(largeText), copied)
        assertEquals("", term.activeBuffer.dumpVisibleText().trim())
    }

    @Test
    fun `osc52 handles empty clear ignores query and invalid base64 and discards overflow safely`() {
        val copied = mutableListOf<String>()
        val term = TerminalEmulator(
            initialCols = 40,
            initialRows = 6,
            onClipboardCopy = { copied.add(it) }
        )

        // Query must be ignored (no privacy leak, no callback)
        term.processText("\u001B]52;c;?\u0007")
        term.processText("\u001B]52;?\u001B\\")
        assertTrue(copied.isEmpty())

        // Invalid Base64 must not invoke callback
        term.processText("\u001B]52;c;not!valid*base64\u0007")
        assertTrue(copied.isEmpty())

        // Empty payload clears clipboard (`""`)
        term.processText("\u001B]52;c;\u0007")
        term.processText("\u001B]52;;\u001B\\")
        assertEquals(listOf("", ""), copied)
        copied.clear()

        // Overflow (>262144 chars) must be dropped cleanly without decoding partial Base64 or printing garbage
        val hugePayload = "A".repeat(262_200)
        term.processText("\u001B]52;c;$hugePayload\u0007")
        assertTrue(copied.isEmpty())
        assertEquals("", term.activeBuffer.dumpVisibleText().trim())

        // Subsequent valid OSC 52 must recover and succeed after overflow
        val okB64 = Base64.getEncoder().encodeToString("recovered".toByteArray(Charsets.UTF_8))
        term.processText("\u001B]52;c;$okB64\u0007")
        assertEquals(listOf("recovered"), copied)

        // CAN (0x18) / SUB (0x1A) mid-OSC aborts sequence and leaves emulator ready for next frame
        copied.clear()
        term.processText("\u001B]52;c;$okB64\u0018after-can")
        assertTrue(copied.isEmpty())
        assertTrue(term.activeBuffer.dumpVisibleText().contains("after-can"))

        term.processText("\u001B]52;c;$okB64\u0007")
        assertEquals(listOf("recovered"), copied)
    }

    @Test
    fun `tmux and screen dcs passthrough unwrap osc52 cleanly while unknown dcs is suppressed`() {
        val copied = mutableListOf<String>()
        val titles = mutableListOf<String>()
        val term = TerminalEmulator(
            initialCols = 50,
            initialRows = 8,
            onTitleChanged = { titles.add(it) },
            onClipboardCopy = { copied.add(it) }
        )

        val expected = "tmux-clipboard: 中文与换行\nline2"
        val b64 = Base64.getEncoder().encodeToString(expected.toByteArray(Charsets.UTF_8))

        // 1. tmux DCS passthrough with BEL inside, split across multiple chunks
        val tmuxBelFrame = "\u001BPtmux;\u001B\u001B]52;c;$b64\u0007\u001B\\".toByteArray(Charsets.UTF_8)
        for (i in tmuxBelFrame.indices step 5) {
            val len = minOf(5, tmuxBelFrame.size - i)
            term.processBytes(tmuxBelFrame, offset = i, length = len)
        }
        assertEquals(listOf(expected), copied)

        // 2. tmux DCS passthrough with doubled 7-bit ST (`ESC ESC \`) inside and outer `ESC \`
        val tmuxStFrame = "\u001BPtmux;\u001B\u001B]52;c;$b64\u001B\u001B\\\u001B\\"
        term.processText(tmuxStFrame)
        assertEquals(listOf(expected, expected), copied)

        // 3. tmux DCS passthrough with UTF-8 title containing '东' (0xE4 0xB8 0x9C; trailing 0x9C must NOT end DCS)
        val tmuxTitleFrame = "\u001BPtmux;\u001B\u001B]0;东京主机\u0007\u001B\\"
        term.processText(tmuxTitleFrame)
        assertEquals(listOf("东京主机"), titles)

        // 4. screen DCS passthrough (`ESC P ESC ] 52;... BEL ESC \`)
        val screenFrame = "\u001BP\u001B]52;c;$b64\u0007\u001B\\"
        term.processText(screenFrame)
        assertEquals(3, copied.size)
        assertEquals(expected, copied.last())

        // 5. Unknown DCS (DECRQSS / Sixel) is silently suppressed without leaking garbage onto screen
        term.processText("\u001BP\$q\"p\u001B\\\u001BP0;1;0q#0;2;100;100;100~\u001B\\")
        assertEquals("", term.activeBuffer.dumpVisibleText().trim())

        // 6. Oversized DCS (>262144 chars) is safely discarded and emulator recovers cleanly
        copied.clear()
        val oversizedDcs = "\u001BPtmux;\u001B\u001B]52;c;${"A".repeat(262_200)}\u0007\u001B\\"
        term.processText(oversizedDcs)
        assertTrue(copied.isEmpty())
        term.processText(tmuxStFrame)
        assertEquals(listOf(expected), copied)
        assertEquals("", term.activeBuffer.dumpVisibleText().trim())
    }

    @Test
    fun `osc52 callback runtime exception is not swallowed by base64 decode guard`() {
        val term = TerminalEmulator(initialCols = 40, initialRows = 6)
        val b64 = Base64.getEncoder().encodeToString("hello".toByteArray(Charsets.UTF_8))
        term.onClipboardCopy = { throw IllegalStateException("clipboard service unavailable") }

        try {
            term.processText("\u001B]52;c;$b64\u0007")
            fail("Expected IllegalStateException from onClipboardCopy to propagate")
        } catch (expected: IllegalStateException) {
            assertEquals("clipboard service unavailable", expected.message)
        }

        // Parser state must remain GROUND so subsequent terminal text and OSC 52 still work
        val copiedAfter = mutableListOf<String>()
        term.onClipboardCopy = { copiedAfter.add(it) }
        term.processText("ok\u001B]52;c;$b64\u0007")
        assertEquals("ok", term.activeBuffer.getScreenRow(0).toPlainString())
        assertEquals(listOf("hello"), copiedAfter)
    }

    @Test
    fun `resetSessionModes and fullReset clear in-progress overflowed osc state`() {
        val copied = mutableListOf<String>()
        val term = TerminalEmulator(
            initialCols = 40,
            initialRows = 6,
            onClipboardCopy = { copied.add(it) }
        )
        val okB64 = Base64.getEncoder().encodeToString("after-reset".toByteArray(Charsets.UTF_8))

        // Start an overflowing OSC without terminator, then reset modes
        term.processText("\u001B]52;c;${"A".repeat(262_200)}")
        term.resetSessionModes()
        term.processText("\u001B]52;c;$okB64\u0007")
        assertEquals(listOf("after-reset"), copied)

        // Repeat with fullReset()
        copied.clear()
        term.processText("\u001BPtmux;${"B".repeat(262_200)}")
        term.fullReset()
        term.processText("\u001BPtmux;\u001B\u001B]52;c;$okB64\u0007\u001B\\")
        assertEquals(listOf("after-reset"), copied)
    }

    @Test
    fun `resetInputModesPreservingScreen resets input modes while keeping alt buffer frame intact`() {
        val copied = mutableListOf<String>()
        val term = TerminalEmulator(
            initialCols = 40,
            initialRows = 6,
            onClipboardCopy = { copied.add(it) }
        )

        term.processText("primary-shell-line\r\n")
        assertFalse(term.isUsingAltBuffer)

        // Enter alternate screen (vim/htop), enable mouse/paste/app-cursor, hide cursor, draw frame
        term.processText("\u001B[?1049h\u001B[?1000h\u001B[?1002h\u001B[?1006h\u001B[?2004h\u001B[?1h\u001B[?25l")
        term.processText("\u001B[2;3HALT_VIM_FRAME")
        // Leave an incomplete/overflowed OSC in flight before drop
        term.processText("\u001B]52;c;${"A".repeat(262_200)}")

        assertTrue(term.isUsingAltBuffer)
        assertTrue(term.mouseTrackingMode)
        assertTrue(term.mouseDragTrackingMode)
        assertTrue(term.sgrMouseMode)
        assertTrue(term.bracketedPasteMode)
        assertTrue(term.applicationCursorKeys)
        assertFalse(term.cursorVisible)
        val altFrameBefore = term.activeBuffer.dumpVisibleText()
        assertTrue(altFrameBefore.contains("ALT_VIM_FRAME"))

        val versionBefore = term.renderVersion.value
        term.resetInputModesPreservingScreen()

        // Screen & alt buffer state must be completely preserved
        assertTrue(term.isUsingAltBuffer)
        assertEquals(altFrameBefore, term.activeBuffer.dumpVisibleText())
        assertTrue(term.renderVersion.value > versionBefore)

        // Interactive input/parser modes & visible cursor must be reset
        assertFalse(term.mouseTrackingMode)
        assertFalse(term.mouseDragTrackingMode)
        assertFalse(term.sgrMouseMode)
        assertFalse(term.bracketedPasteMode)
        assertFalse(term.applicationCursorKeys)
        assertTrue(term.cursorVisible)

        // Parser must be back in GROUND so subsequent OSC/text works after reconnect
        val okB64 = Base64.getEncoder().encodeToString("recovered".toByteArray(Charsets.UTF_8))
        term.processText("\u001B]52;c;$okB64\u0007")
        assertEquals(listOf("recovered"), copied)

        // Exiting alt buffer later still restores primary buffer untouched
        term.processText("\u001B[?1049l")
        assertFalse(term.isUsingAltBuffer)
        assertTrue(term.activeBuffer.dumpVisibleText().contains("primary-shell-line"))
    }

    @Test
    fun `resetInputModesPreservingScreen preserves primary buffer scrollback and scroll offset`() {
        val term = TerminalEmulator(initialCols = 40, initialRows = 4, maxScrollback = 100)
        for (i in 1..10) {
            term.processText("line-$i\r\n")
        }
        term.scrollBy(3)
        val scrollbackBefore = term.activeBuffer.scrollbackSize
        val offsetBefore = term.scrollOffset
        val frameBefore = term.activeBuffer.dumpVisibleText()
        assertTrue(scrollbackBefore > 0)
        assertEquals(3, offsetBefore)

        term.processText("\u001B[?1000h\u001B[?2004h\u001B[?25l")
        term.resetInputModesPreservingScreen()

        assertFalse(term.isUsingAltBuffer)
        assertEquals(scrollbackBefore, term.activeBuffer.scrollbackSize)
        assertEquals(offsetBefore, term.scrollOffset)
        assertEquals(frameBefore, term.activeBuffer.dumpVisibleText())
        assertFalse(term.mouseTrackingMode)
        assertFalse(term.bracketedPasteMode)
        assertTrue(term.cursorVisible)
    }

    @Test
    fun `shouldComputeTerminalCursorAnchor gates on Lifecycle STARTED and positive viewport`() {
        assertFalse(shouldComputeTerminalCursorAnchor(Lifecycle.State.CREATED, 1080, 720))
        assertFalse(shouldComputeTerminalCursorAnchor(Lifecycle.State.INITIALIZED, 1080, 720))
        assertFalse(shouldComputeTerminalCursorAnchor(Lifecycle.State.STARTED, 0, 720))
        assertFalse(shouldComputeTerminalCursorAnchor(Lifecycle.State.STARTED, 1080, 0))
        assertTrue(shouldComputeTerminalCursorAnchor(Lifecycle.State.STARTED, 1080, 720))
        assertTrue(shouldComputeTerminalCursorAnchor(Lifecycle.State.RESUMED, 1080, 720))
    }

    @Test
    fun `semantic color tokens survive resize alt screen and cursor save while truecolor keeps exact argb`() {
        val term = TerminalEmulator(initialCols = 16, initialRows = 4, maxScrollback = 20)
        term.processText("\u001B[36mA\u001B[93mB\u001B[38;5;196mC\u001B[38;2;13;17;23m\u001B[48;2;13;17;23mD\u001B[0m")

        val row = term.activeBuffer.getScreenRow(0)
        assertEquals(AnsiPalette.indexedColorToken(6), row.fgColors[0])
        assertEquals(AnsiPalette.SEMANTIC_DEFAULT_BG, row.bgColors[0])
        assertEquals(AnsiPalette.indexedColorToken(11), row.fgColors[1])
        assertEquals(AnsiPalette.indexedColorToken(196), row.fgColors[2])
        assertEquals(AnsiPalette.packRgb(13, 17, 23), row.fgColors[3])
        assertEquals(AnsiPalette.packRgb(13, 17, 23), row.bgColors[3])
        assertFalse(AnsiPalette.isSemanticToken(row.bgColors[3]))
        assertTrue(AnsiPalette.isDefaultFgToken(row.fgColors[4]))
        assertTrue(AnsiPalette.isDefaultBgToken(row.bgColors[4]))

        // Resize expands row with semantic default tokens, not hardcoded ARGB
        assertTrue(term.resize(24, 5))
        val resizedRow = term.activeBuffer.getScreenRow(0)
        assertTrue(AnsiPalette.isDefaultFgToken(resizedRow.fgColors[20]))
        assertTrue(AnsiPalette.isDefaultBgToken(resizedRow.bgColors[20]))

        // Save cursor with semantic color, enter alt screen, exit alt screen restores semantic color
        term.processText("\u001B[35m\u001B[?1049h")
        val altRow = term.activeBuffer.getScreenRow(0)
        assertTrue(AnsiPalette.isDefaultFgToken(altRow.fgColors[0]))
        assertTrue(AnsiPalette.isDefaultBgToken(altRow.bgColors[0]))
        term.processText("\u001B[?1049lZ")
        val afterAlt = term.activeBuffer.getScreenRow(0)
        val zCol = afterAlt.toPlainString().indexOf('Z')
        assertEquals(AnsiPalette.indexedColorToken(5), afterAlt.fgColors[zCol])

        // resetSessionModes restores semantic defaults
        term.resetSessionModes()
        term.processText("R")
        val resetRow = term.activeBuffer.getScreenRow(0)
        val rCol = resetRow.toPlainString().indexOf('R')
        assertTrue(AnsiPalette.isDefaultFgToken(resetRow.fgColors[rCol]))
        assertTrue(AnsiPalette.isDefaultBgToken(resetRow.bgColors[rCol]))
    }

    @Test
    fun `invalid utf8 overlong surrogate and above U+10FFFF bytes emit U+FFFD without crashing cursor or char conversion`() {
        val term = TerminalEmulator(initialCols = 40, initialRows = 4)
        val maliciousBytes = byteArrayOf(
            // Above U+10FFFF: U+110000 and 0x1FFFFF
            0xF4.toByte(), 0x90.toByte(), 0x80.toByte(), 0x80.toByte(),
            0xF7.toByte(), 0xBF.toByte(), 0xBF.toByte(), 0xBF.toByte(),
            // UTF-16 high surrogate U+D800
            0xED.toByte(), 0xA0.toByte(), 0x80.toByte(),
            // Overlong 2-byte '/', 3-byte '/', 4-byte '/'
            0xC0.toByte(), 0xAF.toByte(),
            0xE0.toByte(), 0x80.toByte(), 0xAF.toByte(),
            0xF0.toByte(), 0x80.toByte(), 0x80.toByte(), 0xAF.toByte(),
            // Standalone invalid byte
            0xFF.toByte()
        ) + "你🚀A".toByteArray(Charsets.UTF_8)

        // Feed byte-by-byte to stress streaming boundary checks
        for (b in maliciousBytes) {
            term.processBytes(byteArrayOf(b))
        }

        val rendered = term.textBeforeCursorOnCurrentLine()
        assertTrue("Valid characters after invalid UTF-8 must still render", rendered.endsWith("你🚀A"))
        assertTrue("Invalid sequences must produce replacement glyph U+FFFD", rendered.contains('\uFFFD'))

        val row = term.activeBuffer.getScreenRow(0)
        val plain = row.toPlainString()
        assertTrue(plain.endsWith("你🚀A"))

        val charBuf = CharArray(2)
        for (c in 0 until term.cols) {
            val cp = row.codePoints[c]
            if (cp != 0) {
                assertTrue(Character.isValidCodePoint(cp))
                assertTrue(cp !in 0xD800..0xDFFF)
                assertTrue(Character.toChars(cp, charBuf, 0) in 1..2)
            }
        }
    }

    @Test
    fun `osc 777 duoshell dispatches eink-refresh via direct and dcs passthrough while ignoring deprecated payloads`() {
        val term = TerminalEmulator(initialCols = 40, initialRows = 4)

        assertEquals(0L, term.einkRefreshVersion.value)

        // Direct OSC 777 eink-refresh
        term.processText("\u001B]777;duoshell;eink-refresh\u0007")
        assertEquals(1L, term.einkRefreshVersion.value)

        // Tmux DCS passthrough forwards inner OSC 777;duoshell;eink-refresh
        term.processText("\u001BPtmux;\u001B\u001B]777;duoshell;eink-refresh\u0007\u001B\\")
        assertEquals(2L, term.einkRefreshVersion.value)

        // Screen/raw DCS passthrough forwards inner OSC 777;duoshell;eink-refresh
        term.processText("\u001BP\u001B]777;duoshell;eink-refresh\u0007\u001B\\")
        assertEquals(3L, term.einkRefreshVersion.value)

        // Deprecated reader-open / book and oversized (> 8KB) OSC 777 payloads are ignored cleanly
        val largeB64 = "A".repeat(12_000)
        term.processText("\u001B]777;duoshell;reader-open;$largeB64\u0007")
        term.processText("\u001B]777;duoshell;book;dGVzdA==\u0007")
        term.processText("\u001B]777;duoshell;eink-refresh;$largeB64\u0007")
        assertEquals(3L, term.einkRefreshVersion.value)

        // Non-duoshell OSC 777 namespaces are ignored cleanly and parser recovers after overflow
        term.processText("\u001B]777;notify;Title;Body\u0007")
        assertEquals(3L, term.einkRefreshVersion.value)
        term.processText("\u001B]777;duoshell;eink-refresh\u0007")
        assertEquals(4L, term.einkRefreshVersion.value)
    }

    @Test
    fun `chunked tmux and screen dcs passthrough reassemble ~64kb osc52 payload cleanly`() {
        val copied = mutableListOf<String>()
        val term = TerminalEmulator(
            initialCols = 40,
            initialRows = 4,
            onClipboardCopy = { copied.add(it) }
        )

        val payloadText = "R".repeat(47_500)
        val expectedB64 = Base64.getEncoder().encodeToString(payloadText.toByteArray(Charsets.UTF_8))
        assertTrue(expectedB64.length > 63_000)
        val fullOsc = "\u001B]52;c;$expectedB64\u0007"

        // 1. Chunked tmux DCS format (<=76-byte pre-escape chunks, doubled ESC inside each chunk)
        val tmuxChunked = buildString {
            for (start in fullOsc.indices step 76) {
                val end = minOf(start + 76, fullOsc.length)
                append("\u001BPtmux;")
                for (i in start until end) {
                    val ch = fullOsc[i]
                    if (ch == '\u001B') append("\u001B\u001B") else append(ch)
                }
                append("\u001B\\")
            }
        }
        // Interleave normal screen output cleanly at a DCS frame boundary to verify outer/inner isolation
        val stIdx = tmuxChunked.indexOf("\u001B\\", tmuxChunked.length / 2)
        val splitPoint = stIdx + 2
        term.processText(tmuxChunked.substring(0, splitPoint))
        term.processText("live-line\r\n")
        term.processText(tmuxChunked.substring(splitPoint))
        assertEquals(listOf(payloadText), copied)
        assertEquals("live-line", term.activeBuffer.dumpVisibleText().trim())

        // 2. Chunked screen DCS format (<=76-byte DCS frames), fed in arbitrary small byte reads
        val screenChunked = buildString {
            for (start in fullOsc.indices step 76) {
                val end = minOf(start + 76, fullOsc.length)
                append("\u001BP")
                append(fullOsc.substring(start, end))
                append("\u001B\\")
            }
        }
        val screenBytes = screenChunked.toByteArray(Charsets.UTF_8)
        for (i in screenBytes.indices step 37) {
            val len = minOf(37, screenBytes.size - i)
            term.processBytes(screenBytes, offset = i, length = len)
        }
        assertEquals(2, copied.size)
        assertEquals(payloadText, copied[1])
        assertEquals("live-line", term.activeBuffer.dumpVisibleText().trim())

        // 3. Aborted chunked DCS followed by a fresh chunked OSC 52 recovers cleanly
        val smallB64 = Base64.getEncoder().encodeToString("test".toByteArray(Charsets.UTF_8))
        term.processText("\u001BP\u001B]52;c;partial\u001B\\")
        term.processText("\u001BPtmux;\u001B\u001B]52;c;$smallB64\u0007\u001B\\")
        assertEquals(3, copied.size)
        assertEquals("test", copied[2])

        // 4. ST (ESC \) split across two DCS chunks (both screen and tmux) terminates passthrough cleanly
        term.processText("\u001BP\u001B]52;c;$smallB64\u001B\u001B\\")
        term.processText("\u001BP\\\u001B\\")
        assertEquals(4, copied.size)
        assertEquals("test", copied[3])

        term.processText("\u001BPtmux;\u001B\u001B]52;c;$smallB64\u001B\u001B\u001B\\")
        term.processText("\u001BPtmux;\\\u001B\\")
        assertEquals(5, copied.size)
        assertEquals("test", copied[4])

        // 5. Unsplit ST inside tmux DCS passthrough (\x1b\x1b\) does not terminate outer DCS prematurely
        term.processText("\u001BPtmux;\u001B\u001B]52;c;$smallB64\u001B\u001B\\\u001B\\")
        assertEquals(6, copied.size)
        assertEquals("test", copied[5])
    }

    @Test
    fun `osc 1337 SetUserVar stores updates and clears herdr_terminal and herdr_session`() {
        val events = mutableListOf<Pair<String, String?>>()
        val term = TerminalEmulator(initialCols = 40, initialRows = 6).apply {
            onUserVarChanged = { key, value -> events += key to value }
        }

        val t7B64 = Base64.getEncoder().encodeToString("t7".toByteArray(Charsets.UTF_8))
        val qualifiedB64 = Base64.getEncoder().encodeToString("workstation/t7".toByteArray(Charsets.UTF_8))
        val sessionB64 = Base64.getEncoder().encodeToString("dev-main".toByteArray(Charsets.UTF_8))

        term.processText("\u001B]1337;SetUserVar=herdr_terminal=$t7B64\u0007")
        assertEquals("t7", term.getUserVar("herdr_terminal"))
        assertEquals(mapOf("herdr_terminal" to "t7"), term.userVarsSnapshot())

        val snapshotBeforeUpdate = term.userVarsSnapshot()
        term.processText("\u001B]1337;SetUserVar=herdr_terminal=$qualifiedB64\u0007")
        term.processText("\u001B]1337;SetUserVar=herdr_session=$sessionB64\u0007")
        assertEquals("workstation/t7", term.getUserVar("herdr_terminal"))
        assertEquals("dev-main", term.getUserVar("herdr_session"))
        assertEquals(
            mapOf("herdr_terminal" to "workstation/t7", "herdr_session" to "dev-main"),
            term.userVarsSnapshot()
        )
        assertEquals(mapOf("herdr_terminal" to "t7"), snapshotBeforeUpdate)

        // Empty Base64 clears individual keys and emits null notifications
        term.processText("\u001B]1337;SetUserVar=herdr_terminal=\u0007")
        term.processText("\u001B]1337;SetUserVar=herdr_session=\u0007")
        assertNull(term.getUserVar("herdr_terminal"))
        assertNull(term.getUserVar("herdr_session"))
        assertTrue(term.userVarsSnapshot().isEmpty())
        assertEquals(
            listOf(
                "herdr_terminal" to "t7",
                "herdr_terminal" to "workstation/t7",
                "herdr_session" to "dev-main",
                "herdr_terminal" to null,
                "herdr_session" to null
            ),
            events
        )
    }

    @Test
    fun `osc 1337 SetUserVar supports BEL 7-bit ST 8-bit ST terminators and whitespace in base64`() {
        val events = mutableListOf<Pair<String, String?>>()
        val term = TerminalEmulator(initialCols = 40, initialRows = 6).apply {
            onUserVarChanged = { key, value -> events += key to value }
        }

        val belB64 = Base64.getEncoder().encodeToString("bel-val".toByteArray(Charsets.UTF_8))
        val st7B64 = Base64.getEncoder().encodeToString("st7-val".toByteArray(Charsets.UTF_8))
        val utf8B64 = Base64.getEncoder().encodeToString("会话-α".toByteArray(Charsets.UTF_8))
        val wrappedUtf8B64 = " ${utf8B64.substring(0, 4)}\r\n\t${utf8B64.substring(4)} "
        val rawByteStB64 = Base64.getEncoder().encodeToString("raw-9c".toByteArray(Charsets.UTF_8))

        // BEL terminator
        term.processText("\u001B]1337;SetUserVar=var_bel=$belB64\u0007")
        // 7-bit ST (ESC \)
        term.processText("\u001B]1337;SetUserVar=var_st7=$st7B64\u001B\\")
        // 8-bit ST (U+009C) + whitespace/newlines inside Base64
        term.processText("\u001B]1337;SetUserVar=var_st8=$wrappedUtf8B64\u009C")
        // Raw single-byte 0x9C ST terminator
        val rawFrame = "\u001B]1337;SetUserVar=var_raw=$rawByteStB64".toByteArray(Charsets.UTF_8) +
            byteArrayOf(0x9C.toByte())
        term.processBytes(rawFrame)

        assertEquals("bel-val", term.getUserVar("var_bel"))
        assertEquals("st7-val", term.getUserVar("var_st7"))
        assertEquals("会话-α", term.getUserVar("var_st8"))
        assertEquals("raw-9c", term.getUserVar("var_raw"))

        // Whitespace-only Base64 clears key and notifies null
        term.processText("\u001B]1337;SetUserVar=var_st8= \t\r\n \u001B\\")
        assertNull(term.getUserVar("var_st8"))
        assertEquals("var_st8" to null, events.last())
    }

    @Test
    fun `osc 1337 SetUserVar validates keys ignores invalid base64 without clobbering and enforces caps`() {
        val events = mutableListOf<Pair<String, String?>>()
        val term = TerminalEmulator(initialCols = 40, initialRows = 6).apply {
            onUserVarChanged = { key, value -> events += key to value }
        }

        val t7B64 = Base64.getEncoder().encodeToString("t7".toByteArray(Charsets.UTF_8))
        term.processText("\u001B]1337;SetUserVar=herdr_terminal=$t7B64\u0007")
        events.clear()

        // Invalid Base64 must not throw or overwrite/clear existing key
        term.processText("\u001B]1337;SetUserVar=herdr_terminal=!!!not-valid-base64===\u0007")
        assertEquals("t7", term.getUserVar("herdr_terminal"))
        assertTrue(events.isEmpty())

        // Invalid keys and non-SetUserVar OSC 1337 payloads are ignored cleanly
        term.processText("\u001B]1337;CurrentDir=/tmp\u0007")
        term.processText("\u001B]1337;SetUserVar=no_equals\u0007")
        term.processText("\u001B]1337;SetUserVar==$t7B64\u0007")
        term.processText("\u001B]1337;SetUserVar=bad key=$t7B64\u0007")
        term.processText("\u001B]1337;SetUserVar=bad/key=$t7B64\u0007")
        term.processText("\u001B]1337;SetUserVar=bad;key=$t7B64\u0007")
        term.processText("\u001B]1337;SetUserVar=bad\n=$t7B64\u0007")
        term.processText("\u001B]1337;SetUserVar=${"k".repeat(65)}=$t7B64\u0007")
        assertEquals(mapOf("herdr_terminal" to "t7"), term.userVarsSnapshot())
        assertTrue(events.isEmpty())

        // Value length limit: 4097 chars ignored without clobbering; 4096 chars accepted
        val tooLongB64 = Base64.getEncoder().encodeToString("x".repeat(4097).toByteArray(Charsets.UTF_8))
        term.processText("\u001B]1337;SetUserVar=herdr_terminal=$tooLongB64\u0007")
        assertEquals("t7", term.getUserVar("herdr_terminal"))
        assertTrue(events.isEmpty())

        val maxLenVal = "y".repeat(4096)
        val maxLenB64 = Base64.getEncoder().encodeToString(maxLenVal.toByteArray(Charsets.UTF_8))
        val maxKey = "A_b-1.${"z".repeat(58)}"
        assertEquals(64, maxKey.length)
        term.processText("\u001B]1337;SetUserVar=$maxKey=$maxLenB64\u0007")
        assertEquals(maxLenVal, term.getUserVar(maxKey))

        // 64-key capacity cap: fill remaining 62 slots, then 65th new key is ignored
        for (i in 3..64) {
            val vB64 = Base64.getEncoder().encodeToString("v$i".toByteArray(Charsets.UTF_8))
            term.processText("\u001B]1337;SetUserVar=k$i=$vB64\u0007")
        }
        assertEquals(64, term.userVarsSnapshot().size)
        term.processText("\u001B]1337;SetUserVar=k65=$t7B64\u0007")
        assertNull(term.getUserVar("k65"))
        assertEquals(64, term.userVarsSnapshot().size)

        // Updating or clearing an existing key still works at capacity, freeing a slot
        val updatedB64 = Base64.getEncoder().encodeToString("t9".toByteArray(Charsets.UTF_8))
        term.processText("\u001B]1337;SetUserVar=herdr_terminal=$updatedB64\u0007")
        assertEquals("t9", term.getUserVar("herdr_terminal"))
        term.processText("\u001B]1337;SetUserVar=$maxKey=\u0007")
        assertEquals(63, term.userVarsSnapshot().size)
        term.processText("\u001B]1337;SetUserVar=k65=$t7B64\u0007")
        assertEquals("t7", term.getUserVar("k65"))

        // Callback runtime exceptions must propagate instead of being swallowed by Base64 decode guard
        term.onUserVarChanged = { _, _ -> throw IllegalStateException("listener failed") }
        try {
            term.processText("\u001B]1337;SetUserVar=herdr_terminal=$t7B64\u0007")
            fail("Expected IllegalStateException from onUserVarChanged to propagate")
        } catch (expected: IllegalStateException) {
            assertEquals("listener failed", expected.message)
        }
        term.onUserVarChanged = null
        term.processText("ok")
        assertEquals("ok", term.activeBuffer.getScreenRow(0).toPlainString())
    }

    @Test
    fun `osc 1337 user vars isolate per emulator and forward through tmux and screen dcs passthrough`() {
        val termA = TerminalEmulator(initialCols = 40, initialRows = 6)
        val termB = TerminalEmulator(initialCols = 40, initialRows = 6)

        val alphaB64 = Base64.getEncoder().encodeToString("alpha/t1".toByteArray(Charsets.UTF_8))
        val betaB64 = Base64.getEncoder().encodeToString("beta/t2".toByteArray(Charsets.UTF_8))
        val sessB64 = Base64.getEncoder().encodeToString("sess-b".toByteArray(Charsets.UTF_8))

        // Tmux DCS passthrough (BEL) on termA, split into small byte chunks
        val tmuxBel = "\u001BPtmux;\u001B\u001B]1337;SetUserVar=herdr_terminal=$alphaB64\u0007\u001B\\"
            .toByteArray(Charsets.UTF_8)
        for (i in tmuxBel.indices step 4) {
            termA.processBytes(tmuxBel, offset = i, length = minOf(4, tmuxBel.size - i))
        }

        // Screen DCS passthrough split across two frames on termB + tmux doubled-ST for session
        termB.processText("\u001BP\u001B]1337;SetUserVar=herdr_terminal=\u001B\\")
        termB.processText("visible\r\n")
        termB.processText("\u001BP$betaB64\u0007\u001B\\")
        termB.processText("\u001BPtmux;\u001B\u001B]1337;SetUserVar=herdr_session=$sessB64\u001B\u001B\\\u001B\\")

        assertEquals("alpha/t1", termA.getUserVar("herdr_terminal"))
        assertNull(termA.getUserVar("herdr_session"))
        assertEquals("beta/t2", termB.getUserVar("herdr_terminal"))
        assertEquals("sess-b", termB.getUserVar("herdr_session"))
        assertEquals("visible", termB.activeBuffer.dumpVisibleText().trim())

        // Clearing or resetting termA must not disturb termB
        termA.clearUserVars()
        assertTrue(termA.userVarsSnapshot().isEmpty())
        assertEquals("beta/t2", termB.getUserVar("herdr_terminal"))
        assertEquals("sess-b", termB.getUserVar("herdr_session"))
    }

    @Test
    fun `osc 1337 user vars clear on clearUserVars fullReset ESC c resetSessionModes and resetInputModesPreservingScreen`() {
        val events = mutableListOf<Pair<String, String?>>()
        val term = TerminalEmulator(initialCols = 40, initialRows = 6).apply {
            onUserVarChanged = { key, value -> events += key to value }
        }
        val t7B64 = Base64.getEncoder().encodeToString("t7".toByteArray(Charsets.UTF_8))
        val sessB64 = Base64.getEncoder().encodeToString("dev".toByteArray(Charsets.UTF_8))

        fun seedVars() {
            events.clear()
            term.processText("\u001B]1337;SetUserVar=herdr_terminal=$t7B64\u0007")
            term.processText("\u001B]1337;SetUserVar=herdr_session=$sessB64\u0007")
            assertEquals(2, term.userVarsSnapshot().size)
            events.clear()
        }

        // CAN (0x18) aborts an in-flight OSC without wiping previously stored vars
        seedVars()
        term.processText("\u001B]1337;SetUserVar=herdr_terminal=partial\u0018")
        assertEquals("t7", term.getUserVar("herdr_terminal"))
        assertTrue(events.isEmpty())

        // 1. clearUserVars()
        term.clearUserVars()
        assertTrue(term.userVarsSnapshot().isEmpty())
        assertEquals(listOf("herdr_terminal" to null, "herdr_session" to null), events)
        events.clear()
        term.clearUserVars()
        assertTrue(events.isEmpty())

        // 2. fullReset()
        seedVars()
        term.fullReset()
        assertNull(term.getUserVar("herdr_terminal"))
        assertTrue(term.userVarsSnapshot().isEmpty())
        assertEquals(listOf("herdr_terminal" to null, "herdr_session" to null), events)

        // 3. ESC c (RIS)
        seedVars()
        term.processText("\u001Bc")
        assertTrue(term.userVarsSnapshot().isEmpty())
        assertEquals(listOf("herdr_terminal" to null, "herdr_session" to null), events)

        // 4. resetSessionModes()
        seedVars()
        term.resetSessionModes()
        assertTrue(term.userVarsSnapshot().isEmpty())
        assertEquals(listOf("herdr_terminal" to null, "herdr_session" to null), events)

        // 5. resetInputModesPreservingScreen() clears userVars while preserving screen contents
        seedVars()
        term.processText("keep-screen")
        term.resetInputModesPreservingScreen()
        assertTrue(term.userVarsSnapshot().isEmpty())
        assertEquals(listOf("herdr_terminal" to null, "herdr_session" to null), events)
        assertEquals("keep-screen", term.activeBuffer.getScreenRow(0).toPlainString())
    }

    @Test
    fun `onUserVarChanged runs outside emulator lock for OSC 1337 SetUserVar set clear and ESC c`() {
        val term = TerminalEmulator(initialCols = 40, initialRows = 6)
        val events = mutableListOf<Pair<String, String?>>()
        val lockFailure = AtomicReference<Throwable?>(null)

        term.onUserVarChanged = { key, value ->
            events += key to value
            val acquired = CountDownLatch(1)
            val probe = Thread {
                try {
                    term.withLock {
                        // Lock acquisition from another thread succeeds only if caller released lock.
                        userVarsSnapshot()
                    }
                    acquired.countDown()
                } catch (t: Throwable) {
                    lockFailure.compareAndSet(null, t)
                }
            }
            probe.isDaemon = true
            probe.start()
            val unlocked = acquired.await(2, TimeUnit.SECONDS)
            probe.join(2_000)
            assertNull(lockFailure.get())
            assertTrue("onUserVarChanged must be invoked outside lock for $key=$value", unlocked)
        }

        val t7B64 = Base64.getEncoder().encodeToString("t7".toByteArray(Charsets.UTF_8))
        val emptyDecodedB64 = Base64.getEncoder().encodeToString(ByteArray(0))
        val sessB64 = Base64.getEncoder().encodeToString("dev".toByteArray(Charsets.UTF_8))

        // 1. Set via OSC 1337
        term.processText("\u001B]1337;SetUserVar=herdr_terminal=$t7B64\u0007")
        // 2. Clear via empty Base64
        term.processText("\u001B]1337;SetUserVar=herdr_terminal=\u0007")
        // 3. Re-set then clear via Base64 decoding to empty string
        term.processText("\u001B]1337;SetUserVar=herdr_terminal=$t7B64\u0007")
        term.processText("\u001B]1337;SetUserVar=herdr_terminal=$emptyDecodedB64\u0007")
        // 4. Set then clear via in-stream ESC c
        term.processText("\u001B]1337;SetUserVar=herdr_session=$sessB64\u0007")
        term.processText("\u001Bc")

        assertTrue(term.userVarsSnapshot().isEmpty())
        assertEquals(
            listOf(
                "herdr_terminal" to "t7",
                "herdr_terminal" to null,
                "herdr_terminal" to "t7",
                "herdr_terminal" to null,
                "herdr_session" to "dev",
                "herdr_session" to null
            ),
            events
        )
    }

    @Test
    fun `isQuickTapRelease fires only for uncancelled undecided gestures`() {
        assertTrue(TerminalTouchGeometry.isQuickTapRelease(TerminalGestureMode.UNDECIDED, gestureCancelled = false))
        assertFalse(TerminalTouchGeometry.isQuickTapRelease(TerminalGestureMode.UNDECIDED, gestureCancelled = true))
        assertFalse(
            TerminalTouchGeometry.isQuickTapRelease(
                TerminalGestureMode.PENDING_HORIZONTAL_SCROLL,
                gestureCancelled = false
            )
        )
        assertFalse(
            TerminalTouchGeometry.isQuickTapRelease(
                TerminalGestureMode.VERTICAL_SCROLLING,
                gestureCancelled = false
            )
        )
        assertFalse(
            TerminalTouchGeometry.isQuickTapRelease(
                TerminalGestureMode.HORIZONTAL_SCROLLING,
                gestureCancelled = false
            )
        )
        assertFalse(
            TerminalTouchGeometry.isQuickTapRelease(
                TerminalGestureMode.MOUSE_DRAGGING,
                gestureCancelled = false
            )
        )
        assertFalse(
            TerminalTouchGeometry.isQuickTapRelease(
                TerminalGestureMode.PINCH_ZOOMING,
                gestureCancelled = false
            )
        )
    }

    @Test
    fun `osc 777 duoshell download supports direct, tmux, chunked tmux, and screen passthrough with utf8 paths`() {
        val requests = mutableListOf<String>()
        val term = TerminalEmulator(initialCols = 40, initialRows = 4)
        term.onFileDownloadRequested = { path ->
            assertFalse("Callback must run outside emulator lock", Thread.holdsLock(term))
            term.withLock {
                // Verify re-entrant withLock inside callback does not deadlock
            }
            requests.add(path)
        }

        val cjkPath = "/Users/xxb/我的 文档/报告 2026..v2.pdf"
        val cjkB64 = Base64.getEncoder().encodeToString(cjkPath.toByteArray(Charsets.UTF_8))

        // 1. Direct BEL-terminated OSC 777 download
        term.processText("\u001B]777;duoshell;download;$cjkB64\u0007")
        // 2. Direct ST-terminated OSC 777 download with wrapped Base64 whitespace
        val wrappedB64 = cjkB64.chunked(12).joinToString("\n ")
        term.processText("\u001B]777;duoshell;download;$wrappedB64\u001B\\")
        // 3. Tmux DCS passthrough
        term.processText("\u001BPtmux;\u001B\u001B]777;duoshell;download;$cjkB64\u0007\u001B\\")
        // 4. Chunked tmux DCS passthrough
        val fullOsc = "\u001B]777;duoshell;download;$cjkB64\u0007"
        val chunkedTmux = buildString {
            for (start in fullOsc.indices step 20) {
                val end = minOf(start + 20, fullOsc.length)
                append("\u001BPtmux;")
                for (i in start until end) {
                    val ch = fullOsc[i]
                    if (ch == '\u001B') append("\u001B\u001B") else append(ch)
                }
                append("\u001B\\")
            }
        }
        term.processText(chunkedTmux)
        // 5. GNU screen raw DCS passthrough
        term.processText("\u001BP\u001B]777;duoshell;download;$cjkB64\u0007\u001B\\")

        assertEquals(List(5) { cjkPath }, requests)
    }

    @Test
    fun `osc 777 duoshell download rejects malformed hostile oversized payloads and caps burst per read`() {
        val requests = mutableListOf<String>()
        val term = TerminalEmulator(initialCols = 40, initialRows = 4)
        term.onFileDownloadRequested = { requests.add(it) }

        fun b64(s: String): String = Base64.getEncoder().encodeToString(s.toByteArray(Charsets.UTF_8))

        // Missing arg, invalid Base64, invalid UTF-8 bytes
        term.processText("\u001B]777;duoshell;download\u0007")
        term.processText("\u001B]777;duoshell;download;\u0007")
        term.processText("\u001B]777;duoshell;download;!!!not-b64!!!\u0007")
        val badUtf8B64 = Base64.getEncoder().encodeToString(
            byteArrayOf('/'.code.toByte(), 0xFF.toByte(), 0xFE.toByte())
        )
        term.processText("\u001B]777;duoshell;download;$badUtf8B64\u0007")

        // Relative, root/trailing slash, traversal segments, extra semicolon, blank basename
        val invalidPaths = listOf(
            "relative/file.pdf",
            "/",
            "/tmp/dir/",
            "/tmp/../etc/passwd",
            "/tmp/./secret.pdf",
            "/tmp/   ",
            "/tmp/a\u0000b.pdf",
            "/tmp/a\nb.pdf",
            "/tmp/a\tb.pdf",
            "/tmp/a\u001Bb.pdf",
            "/tmp/a\u0085b.pdf",
            "/tmp/rtlo\u202Efdp.exe",
            "/tmp/" + "a".repeat(4092)
        )
        for (bad in invalidPaths) {
            term.processText("\u001B]777;duoshell;download;${b64(bad)}\u0007")
        }
        term.processText("\u001B]777;duoshell;download;${b64("/tmp/ok.pdf")};extra\u0007")
        assertTrue("All malformed/hostile payloads must be ignored: $requests", requests.isEmpty())

        // Burst cap: multiple valid OSC 777 download signals in one processText call fire only once
        val firstB64 = b64("/tmp/first.pdf")
        val secondB64 = b64("/tmp/second.pdf")
        term.processText(
            "\u001B]777;duoshell;download;$firstB64\u0007" +
                "\u001B]777;duoshell;download;$secondB64\u0007" +
                "after-burst\r\n"
        )
        assertEquals(listOf("/tmp/first.pdf"), requests)
        assertEquals("after-burst", term.activeBuffer.dumpVisibleText().trim())
    }

    @Test
    fun `kitty keyboard protocol manages per-buffer stacks queries resets and encoding`() {
        val writeBacks = mutableListOf<String>()
        val term = TerminalEmulator(
            initialCols = 40,
            initialRows = 8,
            onWriteBack = { writeBacks.add(it.toString(Charsets.US_ASCII)) }
        )

        // Alt buffer starts with its own clean Kitty stack without disturbing primary flags
        term.processText("\u001B[>1u\u001B[?u")
        assertEquals(1, term.kittyKeyboardFlags)
        term.processText("\u001B[>31u\u001B[?u")
        assertEquals(5, term.kittyKeyboardFlags)

        term.processText("\u001B[?1049h\u001B[?u")
        assertEquals(0, term.kittyKeyboardFlags)
        term.processText("\u001B[>1u\u001B[?u")
        assertEquals(1, term.kittyKeyboardFlags)
        term.processText("\u001B[?1049l\u001B[?u")
        assertEquals(5, term.kittyKeyboardFlags)

        // Position cursor at (2, 5) and save via CSI s so we verify < u / = u never hijack CSI u cursor restore
        term.processText("\u001B[3;6H\u001B[s\u001B[1;1H")

        // Encodes Ctrl+/ and Ctrl+^ (with alternate key), Esc, and canonical CSI functional keys while active
        term.processText("\u001B[?1h")
        assertEquals("\u001B[A", term.encodeSpecialKey(SpecialKey.UP).decodeToString())
        assertEquals("\u001B[F", term.encodeSpecialKey(SpecialKey.END).decodeToString())
        assertEquals("\u001B[P", term.encodeSpecialKey(SpecialKey.F1).decodeToString())
        assertEquals("\u001B[S", term.encodeSpecialKey(SpecialKey.F4).decodeToString())
        term.processText("\u001B[?1l")
        assertEquals(
            "\u001B[47;5u",
            term.encodeModifiedPrintableKey(
                baseCodePoint = '/'.code,
                modifiers = TerminalKeyModifiers(ctrl = true)
            )!!.decodeToString()
        )
        assertEquals(
            "\u001B[54:94;6u",
            term.encodeModifiedPrintableKey(
                baseCodePoint = '6'.code,
                shiftedCodePoint = '^'.code,
                modifiers = TerminalKeyModifiers(shift = true, ctrl = true)
            )!!.decodeToString()
        )
        assertEquals("\u001B[27u", term.encodeSpecialKey(SpecialKey.ESCAPE).decodeToString())
        assertEquals("\u001B[13;3u", term.encodeSpecialKey(SpecialKey.ENTER, alt = true).decodeToString())
        assertEquals("\u001B[127;3u", term.encodeSpecialKey(SpecialKey.BACKSPACE, alt = true).decodeToString())

        // Set / OR / clear modes (= flags ; mode u) and pop (< count u)
        term.processText("\u001B[=1;1u")
        assertEquals(
            "\u001B[54;6u",
            term.encodeModifiedPrintableKey(
                baseCodePoint = '6'.code,
                shiftedCodePoint = '^'.code,
                modifiers = TerminalKeyModifiers(shift = true, ctrl = true)
            )!!.decodeToString()
        )
        term.processText("\u001B[=4;2u")
        assertEquals(5, term.kittyKeyboardFlags)
        term.processText("\u001B[=4;3u")
        assertEquals(1, term.kittyKeyboardFlags)
        term.processText("\u001B[<u")
        assertEquals(1, term.kittyKeyboardFlags)
        term.processText("\u001B[<2147483647u")
        assertEquals(0, term.kittyKeyboardFlags)
        assertEquals("\u001B", term.encodeSpecialKey(SpecialKey.ESCAPE).decodeToString())

        // CSI u (without ?, >, <, =) still restores saved cursor (row 2, col 5)
        term.processText("\u001B[u")
        assertEquals(2, term.cursorRow)
        assertEquals(5, term.cursorCol)

        assertEquals(
            listOf("\u001B[?1u", "\u001B[?5u", "\u001B[?0u", "\u001B[?1u", "\u001B[?5u"),
            writeBacks
        )
    }

    @Test
    fun `modifyOtherKeys negotiation encodes ambiguous ctrl chords and resets cleanly`() {
        val writeBacks = mutableListOf<String>()
        val term = TerminalEmulator(
            initialCols = 40,
            initialRows = 8,
            onWriteBack = { writeBacks.add(it.toString(Charsets.US_ASCII)) }
        )

        term.processText("\u001B[>4;2m\u001B[?4m")
        assertEquals(2, term.modifyOtherKeysMode)
        assertEquals(
            "\u001B[27;5;47~",
            term.encodeModifiedPrintableKey(
                baseCodePoint = '/'.code,
                modifiers = TerminalKeyModifiers(ctrl = true)
            )!!.decodeToString()
        )
        assertEquals(
            "\u001B[27;5;97~",
            term.encodeModifiedPrintableKey(
                baseCodePoint = 'a'.code,
                modifiers = TerminalKeyModifiers(ctrl = true)
            )!!.decodeToString()
        )

        // Level 1 escalates Ctrl+/ and Alt+key/Alt+special while leaving Ctrl+A, Shift+Tab, and Shift-only text legacy
        term.processText("\u001B[>4;1m\u001B[?4m")
        assertEquals(1, term.modifyOtherKeysMode)
        assertEquals(
            "\u001B[27;5;47~",
            term.encodeModifiedPrintableKey(
                baseCodePoint = '/'.code,
                modifiers = TerminalKeyModifiers(ctrl = true)
            )!!.decodeToString()
        )
        assertEquals(
            "\u001B[27;3;97~",
            term.encodeModifiedPrintableKey(
                baseCodePoint = 'a'.code,
                modifiers = TerminalKeyModifiers(alt = true)
            )!!.decodeToString()
        )
        assertEquals("\u001B[27;3;9~", term.encodeSpecialKey(SpecialKey.TAB, alt = true).decodeToString())
        assertEquals("\u001B[27;3;13~", term.encodeSpecialKey(SpecialKey.ENTER, alt = true).decodeToString())
        assertEquals("\u001B[Z", term.encodeSpecialKey(SpecialKey.SHIFT_TAB).decodeToString())
        assertNull(
            term.encodeModifiedPrintableKey(
                baseCodePoint = ' '.code,
                shiftedCodePoint = ' '.code,
                modifiers = TerminalKeyModifiers(shift = true)
            )
        )
        assertNull(
            term.encodeModifiedPrintableKey(
                baseCodePoint = 'a'.code,
                modifiers = TerminalKeyModifiers(ctrl = true)
            )
        )

        // CSI > 4 m and empty CSI > m both reset modifyOtherKeys to 0; fullReset clears both protocols
        term.processText("\u001B[>4m\u001B[?4m")
        assertEquals(0, term.modifyOtherKeysMode)
        term.processText("\u001B[>4;2m\u001B[>m\u001B[?4m")
        assertEquals(0, term.modifyOtherKeysMode)
        // Full reset and modifyOtherKeys=2 coverage for Shift-only chords, special keys, and Kitty precedence
        term.processText("\u001B[>4;2m")
        assertEquals(
            "\u001B[27;2;32~",
            term.encodeModifiedPrintableKey(
                baseCodePoint = ' '.code,
                shiftedCodePoint = ' '.code,
                modifiers = TerminalKeyModifiers(shift = true)
            )!!.decodeToString()
        )
        assertEquals(
            "\u001B[27;2;65~",
            term.encodeModifiedPrintableKey(
                baseCodePoint = 'a'.code,
                shiftedCodePoint = 'A'.code,
                modifiers = TerminalKeyModifiers(shift = true)
            )!!.decodeToString()
        )
        assertEquals("\u001B[27;2;9~", term.encodeSpecialKey(SpecialKey.TAB, shift = true).decodeToString())
        assertEquals("\u001B[27;2;9~", term.encodeSpecialKey(SpecialKey.SHIFT_TAB).decodeToString())
        assertEquals("\u001B[27;3;9~", term.encodeSpecialKey(SpecialKey.TAB, alt = true).decodeToString())
        assertEquals("\u001B[27;5;13~", term.encodeSpecialKey(SpecialKey.ENTER, ctrl = true).decodeToString())
        assertEquals("\u001B[27;3;127~", term.encodeSpecialKey(SpecialKey.BACKSPACE, alt = true).decodeToString())
        assertEquals("\u001B[27;5;27~", term.encodeSpecialKey(SpecialKey.ESCAPE, ctrl = true).decodeToString())

        // Kitty disambiguate takes precedence over modifyOtherKeys=2 (and keeps Shift-only text null)
        term.processText("\u001B[>1u")
        assertEquals("\u001B[9;3u", term.encodeSpecialKey(SpecialKey.TAB, alt = true).decodeToString())
        assertEquals("\u001B[Z", term.encodeSpecialKey(SpecialKey.SHIFT_TAB).decodeToString())
        assertNull(
            term.encodeModifiedPrintableKey(
                baseCodePoint = ' '.code,
                shiftedCodePoint = ' '.code,
                modifiers = TerminalKeyModifiers(shift = true)
            )
        )
        term.processText("\u001B[<u")

        term.processText("\u001B[>5u\u001B[>4;2m")
        term.fullReset()
        assertEquals(0, term.kittyKeyboardFlags)
        assertEquals(0, term.modifyOtherKeysMode)
        assertNull(
            term.encodeModifiedPrintableKey(
                baseCodePoint = '/'.code,
                modifiers = TerminalKeyModifiers(ctrl = true)
            )
        )

        assertEquals(listOf("\u001B[>4;2m", "\u001B[>4;1m", "\u001B[>4;0m", "\u001B[>4;0m"), writeBacks)
    }

    @Test
    fun `alt screen resize anchors row 0 across transient height bounce while primary preserves scrollback`() {
        val term = TerminalEmulator(initialCols = 90, initialRows = 19, maxScrollback = 200)
        // Fill primary buffer so scrollback behavior remains verified after leaving alt screen
        for (i in 0 until 22) {
            term.processText("PRIMARY_$i\r\n")
        }
        assertTrue(term.activeBuffer.scrollbackSize > 0)

        // Enter alternate screen (?1049h) and paint a full-screen TUI frame with cursor near bottom
        term.processText("\u001B[?1049h")
        term.processText("\u001B[1;1H  \u23CF   \u25BE work / 1:agent   +   \u001B[1;86H  ?  ")
        term.processText("\u001B[3;1H  ROW2_CONTENT_STAYS_AT_ROW2")
        term.processText("\u001B[7;86H[+5]")
        term.processText("\u001B[16;1H> prompt")
        assertEquals(15, term.cursorRow)

        // Transient height shrink 19 -> 17 then bounce back 17 -> 19
        assertTrue(term.resize(90, 17))
        assertEquals(0, term.activeBuffer.scrollbackSize)
        assertTrue(term.activeBuffer.getScreenRow(0).toPlainString().contains("\u23CF"))
        assertTrue(term.activeBuffer.getScreenRow(0).toPlainString().endsWith("?"))
        assertEquals("  ROW2_CONTENT_STAYS_AT_ROW2", term.activeBuffer.getScreenRow(2).toPlainString())
        assertTrue(term.activeBuffer.getScreenRow(6).toPlainString().endsWith("[+5]"))

        assertTrue(term.resize(90, 19))
        assertTrue(term.activeBuffer.getScreenRow(0).toPlainString().contains("\u23CF"))
        assertTrue(term.activeBuffer.getScreenRow(0).toPlainString().endsWith("?"))
        assertEquals("  ROW2_CONTENT_STAYS_AT_ROW2", term.activeBuffer.getScreenRow(2).toPlainString())
        assertTrue(term.activeBuffer.getScreenRow(6).toPlainString().endsWith("[+5]"))
        assertEquals("", term.activeBuffer.getScreenRow(17).toPlainString())
        assertEquals("", term.activeBuffer.getScreenRow(18).toPlainString())
    }

    @Test
    fun `sgr 58 59 underline colors and colon subparameters never leak into italic dim or inverse`() {
        val term = TerminalEmulator(initialCols = 40, initialRows = 4)
        // Semicolon SGR 58;5;3 (yellow), 58;5;2 (green), 58;2;17;34;51 (RGB), 59 reset
        // Colon SGR 58:5:3, 58:2::255:128:0, 58:2:10:20:30, 4:3 (curly), 4:0 (off)
        term.processText(
            "\u001B[1;4;58;5;3mY" +
                "\u001B[58;5;2mG" +
                "\u001B[58;2;17;34;51mR" +
                "\u001B[59mD" +
                "\u001B[0;4:3;58:5:3mC" +
                "\u001B[58:2::255:128:0mI" +
                "\u001B[58:2:10:20:30mS" +
                "\u001B[4:0mN" +
                "\u001B[0mZ"
        )

        val row = term.activeBuffer.getScreenRow(0)
        assertEquals("YGRDCISNZ", row.toPlainString())

        // 'Y': bold + underline + yellow underline color (index 3), NOT italic
        assertEquals(AnsiPalette.indexedColorToken(3), row.underlineColors[0])
        assertTrue((row.flags[0].toInt() and AnsiPalette.FLAG_UNDERLINE) != 0)
        assertTrue((row.flags[0].toInt() and AnsiPalette.FLAG_BOLD) != 0)
        assertEquals(0, row.flags[0].toInt() and AnsiPalette.FLAG_ITALIC)
        assertEquals(0, row.flags[0].toInt() and AnsiPalette.FLAG_DIM)

        // 'G': green underline color (index 2), NOT dim
        assertEquals(AnsiPalette.indexedColorToken(2), row.underlineColors[1])
        assertEquals(0, row.flags[1].toInt() and AnsiPalette.FLAG_DIM)

        // 'R': RGB underline color (17, 34, 51), NOT dim or inverse
        assertEquals(AnsiPalette.packRgb(17, 34, 51), row.underlineColors[2])
        assertEquals(0, row.flags[2].toInt() and (AnsiPalette.FLAG_DIM or AnsiPalette.FLAG_INVERSE))

        // 'D': SGR 59 resets underline color to default while keeping underline flag
        assertTrue(AnsiPalette.isDefaultUnderlineToken(row.underlineColors[3]))
        assertTrue((row.flags[3].toInt() and AnsiPalette.FLAG_UNDERLINE) != 0)

        // 'C': 4:3 curly underline + 58:5:3 must NOT leak 3 into FLAG_ITALIC
        assertEquals(AnsiPalette.indexedColorToken(3), row.underlineColors[4])
        assertTrue((row.flags[4].toInt() and AnsiPalette.FLAG_UNDERLINE) != 0)
        assertEquals(0, row.flags[4].toInt() and AnsiPalette.FLAG_ITALIC)

        // 'I': ITU colon 58:2::255:128:0
        assertEquals(AnsiPalette.packRgb(255, 128, 0), row.underlineColors[5])
        assertEquals(0, row.flags[5].toInt() and (AnsiPalette.FLAG_ITALIC or AnsiPalette.FLAG_INVERSE))

        // 'S': 5-part colon 58:2:10:20:30
        assertEquals(AnsiPalette.packRgb(10, 20, 30), row.underlineColors[6])

        // 'N': 4:0 clears underline without resetting attributes
        assertEquals(0, row.flags[7].toInt() and AnsiPalette.FLAG_UNDERLINE)
        assertEquals(AnsiPalette.packRgb(10, 20, 30), row.underlineColors[7])

        // 'Z': SGR 0 resets underline color back to default
        assertTrue(AnsiPalette.isDefaultUnderlineToken(row.underlineColors[8]))

        // Palette resolution uses explicit underline color and falls back to cellFg when default
        val dark = TerminalPaletteRegistry.CYBERDECK_DARK
        val yFg = AnsiPalette.resolveRenderedCellForeground(row, 0, isAtCursor = false, palette = dark)
        val yUl = AnsiPalette.resolveRenderedCellUnderlineColor(row, 0, yFg, isAtCursor = false, palette = dark)
        assertEquals(dark.colorForIndex(3), yUl)
        val dFg = AnsiPalette.resolveRenderedCellForeground(row, 3, isAtCursor = false, palette = dark)
        val dUl = AnsiPalette.resolveRenderedCellUnderlineColor(row, 3, dFg, isAtCursor = false, palette = dark)
        assertEquals(dFg, dUl)
    }
}
