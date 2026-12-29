/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import dev.duoshell.app.settings.DualScreenRole
import dev.duoshell.app.ui.resolveSecondaryPresentationEnabled
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookReaderSpanTest {

    @Test
    fun `pocket duo geometry constrains span width to narrower bottom screen and places controls in top wings`() {
        val pocketTop = ReaderDisplayMetrics(
            widthPx = 1920,
            heightPx = 1080,
            density = 1.5f,
            fontScale = 1.0f,
            xdpi = 319f
        )
        val pocketBottom = ReaderDisplayMetrics(
            widthPx = 1280,
            heightPx = 960,
            density = 1.33125f,
            fontScale = 1.0f,
            xdpi = 320f
        )

        val geometry = resolveDualScreenReaderGeometry(
            primary = pocketTop,
            secondary = pocketBottom,
            dualScreenRole = DualScreenRole.TERMINAL_ON_SECONDARY,
            isS5ProSecondary = false
        )

        assertTrue(geometry.topIsPrimary)
        assertEquals(1.5f, geometry.primaryRenderDensity.density, 0.001f)
        // Preserve OEM-calibrated per-display density (213/160 = 1.33125) despite hardcoded ~320 xdpi
        assertEquals(1.33125f, geometry.secondaryRenderDensity.density, 0.001f)
        assertEquals(961.50f, geometry.sharedColumnWidthDp, 0.5f)
        assertEquals(159.25f, geometry.topWingEachSideDp, 0.5f)
        assertEquals(0f, geometry.bottomWingEachSideDp, 0.01f)
        assertTrue(geometry.useSideWingControls)
    }

    @Test
    fun `pocket duo portrait geometry aligns physical column width without narrow side wings`() {
        val pocketTopPortrait = ReaderDisplayMetrics(
            widthPx = 1080,
            heightPx = 1920,
            density = 1.5f,
            fontScale = 1.0f,
            xdpi = 319f
        )
        val pocketBottomPortrait = ReaderDisplayMetrics(
            widthPx = 960,
            heightPx = 1280,
            density = 1.33125f,
            fontScale = 1.0f,
            xdpi = 320f
        )

        val geometry = resolveDualScreenReaderGeometry(
            primary = pocketTopPortrait,
            secondary = pocketBottomPortrait,
            dualScreenRole = DualScreenRole.TERMINAL_ON_SECONDARY,
            isS5ProSecondary = false
        )

        assertTrue(geometry.topIsPrimary)
        assertEquals(720.0f, geometry.sharedColumnWidthDp, 0.5f)
        assertEquals(0f, geometry.topWingEachSideDp, 0.01f)
        assertEquals(0.56f, geometry.bottomWingEachSideDp, 0.1f)
        assertFalse(geometry.useSideWingControls)
    }

    @Test
    fun `equal width dual displays use top header and bottom footer instead of narrow side wings`() {
        val display = ReaderDisplayMetrics(
            widthPx = 1920,
            heightPx = 1080,
            density = 2.0f,
            xdpi = 320f
        )
        val geometry = resolveDualScreenReaderGeometry(
            primary = display,
            secondary = display,
            dualScreenRole = DualScreenRole.TERMINAL_ON_PRIMARY,
            isS5ProSecondary = false
        )

        assertTrue(geometry.topIsPrimary)
        assertEquals(960f, geometry.sharedColumnWidthDp, 0.1f)
        assertEquals(0f, geometry.topWingEachSideDp, 0.01f)
        assertEquals(0f, geometry.bottomWingEachSideDp, 0.01f)
        assertFalse(geometry.useSideWingControls)
    }

    @Test
    fun `okay s5 pro swapped posture places secondary eink screen on top`() {
        val lcd = ReaderDisplayMetrics(widthPx = 1080, heightPx = 1920, density = 2.5f, xdpi = 380f)
        val eink = ReaderDisplayMetrics(widthPx = 1404, heightPx = 1872, density = 2.0f, xdpi = 300f)

        val geometry = resolveDualScreenReaderGeometry(
            primary = lcd,
            secondary = eink,
            dualScreenRole = DualScreenRole.TERMINAL_ON_SECONDARY,
            isS5ProSecondary = true
        )

        assertFalse(geometry.topIsPrimary)
    }

    @Test
    fun `span session state isolates scroll across short medium and long turns and resets on turn switch`() {
        val state = BookReaderSpanSessionState()
        state.updateTopViewportHeightDp(700f)
        state.updateBottomViewportHeightDp(630f)

        // Document fitting across both screens (1100dp < 1330dp combined height) needs no scrolling
        state.updateContentHeightDp(1100f)
        assertEquals(0f, state.maxOffsetDp, 0.01f)
        assertEquals(100, state.scrollPercent)
        assertFalse(state.canScrollBackward)
        assertFalse(state.canScrollForward)
        assertEquals(0f, state.scrollByDp(200f), 0.01f)

        // Long 3-screen turn (2500dp): maxOffset = 2500 - 1330 = 1170dp
        state.updateContentHeightDp(2500f)
        assertEquals(1170f, state.maxOffsetDp, 0.01f)
        assertEquals(0, state.scrollPercent)
        assertTrue(state.canScrollForward)

        state.stepPage(1)
        assertTrue(state.offsetDp > 1000f)
        assertTrue(state.canScrollBackward)

        // Shrinking content height clamps offset safely
        state.updateContentHeightDp(1600f)
        assertEquals(270f, state.maxOffsetDp, 0.01f)
        assertEquals(270f, state.offsetDp, 0.01f)

        // Switching turns resets scroll offset to top (0f)
        state.selectTurn(0, 3)
        assertEquals(0, state.selectedTurnIndex)
        assertEquals(0f, state.offsetDp, 0.01f)
    }

    @Test
    fun `span reading mode wakes secondary presentation even when deck is hidden on primary terminal role`() {
        assertFalse(
            resolveSecondaryPresentationEnabled(
                dualScreenActive = true,
                role = DualScreenRole.TERMINAL_ON_PRIMARY,
                dualScreenDeckHidden = true,
                bookReaderSpanActive = false
            )
        )
        assertTrue(
            resolveSecondaryPresentationEnabled(
                dualScreenActive = true,
                role = DualScreenRole.TERMINAL_ON_PRIMARY,
                dualScreenDeckHidden = true,
                bookReaderSpanActive = true
            )
        )
    }

    @Test
    fun `span floating bottom clearance preserves zero scroll on fitting turns and adds scroll room on overflow`() {
        assertEquals(
            0f,
            computeSpanMaxOffsetDp(
                contentHeightDp = 1100f,
                topViewportHeightDp = 700f,
                bottomViewportHeightDp = 630f,
                bottomClearanceDp = BOOK_FLOATING_PAGER_CLEARANCE_DP
            ),
            0.01f
        )
        assertEquals(
            270f + BOOK_FLOATING_PAGER_CLEARANCE_DP,
            computeSpanMaxOffsetDp(
                contentHeightDp = 1600f,
                topViewportHeightDp = 700f,
                bottomViewportHeightDp = 630f,
                bottomClearanceDp = BOOK_FLOATING_PAGER_CLEARANCE_DP
            ),
            0.01f
        )

        val state = BookReaderSpanSessionState()
        state.updateTopViewportHeightDp(700f)
        state.updateBottomViewportHeightDp(630f)
        state.updateFloatingClearanceDp(BOOK_FLOATING_PAGER_CLEARANCE_DP)

        state.updateContentHeightDp(1100f)
        assertEquals(0f, state.maxOffsetDp, 0.01f)
        assertFalse(state.canScrollBackward)
        assertFalse(state.canScrollForward)

        state.updateContentHeightDp(1600f)
        assertEquals(270f + BOOK_FLOATING_PAGER_CLEARANCE_DP, state.maxOffsetDp, 0.01f)
        assertTrue(state.canScrollForward)
        state.jumpToBottom()
        assertEquals(270f + BOOK_FLOATING_PAGER_CLEARANCE_DP, state.offsetDp, 0.01f)

        state.updateFloatingClearanceDp(0f)
        assertEquals(270f, state.maxOffsetDp, 0.01f)
        assertEquals(270f, state.offsetDp, 0.01f)
    }
}
