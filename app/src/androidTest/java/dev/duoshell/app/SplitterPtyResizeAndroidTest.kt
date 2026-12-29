/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckProportionConstraints
import dev.duoshell.app.ssh.ShellSession
import dev.duoshell.app.ui.adjustSplitLeftDeckWidth
import dev.duoshell.app.ui.adjustSplitRightDeckWidth
import dev.duoshell.app.ui.components.VerticalDeckSplitter
import dev.duoshell.terminal.DuoShellTerminalView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SplitterPtyResizeAndroidTest {

    @get:Rule
    val composeRule = createComposeRule()

    private data class PtyResizeSample(
        val cols: Int,
        val rows: Int,
        val widthPx: Int,
        val heightPx: Int
    )

    @Test
    fun verticalDeckSplitterDrag_updatesDeckRatioAndMonotonicallyResizesPtyDimensions() {
        val session = ShellSession(initialTitle = "resize-smoke", isSandbox = true)
        val resizeHistory = mutableListOf<PtyResizeSample>()
        var settings by mutableStateOf(
            AppSettings.freshDefaults().copy(
                leftDeckWidthDp = 148f,
                rightDeckWidthDp = 148f,
                symmetricDeckWidths = false,
                layoutUnlocked = false
            )
        )
        var measuredScreenWidthDp = 0f

        composeRule.setContent {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(280.dp)
                    .testTag(ROOT_TAG)
            ) {
                val screenWidthDp = maxWidth.value
                measuredScreenWidthDp = screenWidthDp
                val splitterTotalDp = if (settings.layoutUnlocked) 24f else 2f
                val (leftWidthDp, rightWidthDp) = DeckProportionConstraints.resolveEffectiveWidths(
                    leftWidthDp = settings.leftDeckWidthDp,
                    rightWidthDp = settings.rightDeckWidthDp,
                    symmetric = settings.symmetricDeckWidths,
                    screenWidthDp = screenWidthDp,
                    splitterTotalWidthDp = splitterTotalDp
                )

                Row(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .width(leftWidthDp.dp)
                            .fillMaxHeight()
                            .testTag(LEFT_DECK_TAG)
                    )
                    VerticalDeckSplitter(
                        unlocked = settings.layoutUnlocked,
                        onDragDeltaDp = { dx ->
                            settings = adjustSplitLeftDeckWidth(settings, dx, screenWidthDp)
                        },
                        modifier = Modifier.testTag(LEFT_SPLITTER_TAG)
                    )
                    DuoShellTerminalView(
                        emulator = session.emulator,
                        fontSizeSp = settings.terminalFontSizeSp,
                        onTerminalResize = { cols, rows, widthPx, heightPx ->
                            resizeHistory.add(PtyResizeSample(cols, rows, widthPx, heightPx))
                            session.notifyResize(cols, rows, widthPx, heightPx)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .testTag(TERMINAL_TAG)
                    )
                    VerticalDeckSplitter(
                        unlocked = settings.layoutUnlocked,
                        onDragDeltaDp = { dx ->
                            settings = adjustSplitRightDeckWidth(settings, -dx, screenWidthDp)
                        },
                        modifier = Modifier.testTag(RIGHT_SPLITTER_TAG)
                    )
                    Box(
                        modifier = Modifier
                            .width(rightWidthDp.dp)
                            .fillMaxHeight()
                            .testTag(RIGHT_DECK_TAG)
                    )
                }
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            resizeHistory.isNotEmpty() &&
                session.dimensions.value == (resizeHistory.last().cols to resizeHistory.last().rows)
        }
        composeRule.waitForIdle()

        val initialCount = resizeHistory.size
        val initialSample = resizeHistory.last()
        val initialLeftWidthDp = settings.leftDeckWidthDp
        assertTrue(initialSample.cols >= 10)
        assertTrue(initialSample.rows >= 4)

        // Locked splitter must stay inert on horizontal drag.
        val density = composeRule.density.density
        val lockedDragPx = 80f * density
        val lockedStart = splitterCenterInRoot(LEFT_SPLITTER_TAG)
        composeRule.onNodeWithTag(ROOT_TAG).performTouchInput {
            swipe(
                start = lockedStart,
                end = lockedStart + Offset(lockedDragPx, 0f),
                durationMillis = 150
            )
        }
        composeRule.waitForIdle()
        assertEquals(initialLeftWidthDp, settings.leftDeckWidthDp, 0.01f)
        assertEquals(initialCount, resizeHistory.size)

        // Unlock splitter and drag right to widen left deck and narrow terminal columns.
        composeRule.runOnIdle {
            settings = settings.copy(layoutUnlocked = true)
        }
        composeRule.waitForIdle()

        val afterUnlockCount = resizeHistory.size
        val sampleBeforeShrink = resizeHistory.last()
        val leftBeforeShrinkDp = settings.leftDeckWidthDp
        val maxLeftDp = DeckProportionConstraints.maxLeftDeckWidthDp(
            screenWidthDp = measuredScreenWidthDp,
            currentRightWidthDp = settings.rightDeckWidthDp,
            symmetric = false,
            splitterTotalWidthDp = 24f
        )
        val dragRightDp = ((maxLeftDp - leftBeforeShrinkDp) * 0.75f).coerceIn(60f, 200f)
        val dragRightPx = dragRightDp * density
        val shrinkStart = splitterCenterInRoot(LEFT_SPLITTER_TAG)

        composeRule.onNodeWithTag(ROOT_TAG).performTouchInput {
            swipe(
                start = shrinkStart,
                end = shrinkStart + Offset(dragRightPx, 0f),
                durationMillis = 350
            )
        }
        composeRule.waitForIdle()

        val shrinkEvents = resizeHistory.subList(afterUnlockCount, resizeHistory.size)
        assertTrue("Expected PTY resize events during rightward splitter drag", shrinkEvents.isNotEmpty())
        val shrinkColsSequence = listOf(sampleBeforeShrink.cols) + shrinkEvents.map { it.cols }
        for (idx in 1 until shrinkColsSequence.size) {
            assertTrue(
                "Expected non-increasing cols during rightward drag: $shrinkColsSequence",
                shrinkColsSequence[idx] <= shrinkColsSequence[idx - 1]
            )
        }
        val shrunkSample = shrinkEvents.last()
        assertTrue(
            "Expected cols to decrease from ${sampleBeforeShrink.cols} to < ${sampleBeforeShrink.cols}, " +
                "got ${shrunkSample.cols}",
            shrunkSample.cols < sampleBeforeShrink.cols
        )
        assertEquals(sampleBeforeShrink.rows, shrunkSample.rows)
        assertTrue(settings.leftDeckWidthDp > leftBeforeShrinkDp)
        assertEquals(shrunkSample.cols to shrunkSample.rows, session.dimensions.value)
        assertTrue(session.lastWidthPx < sampleBeforeShrink.widthPx)

        // Enforce 1/3 center minimum invariant after drag.
        val terminalBounds = composeRule.onNodeWithTag(TERMINAL_TAG).fetchSemanticsNode().boundsInRoot
        val minCenterPx = DeckProportionConstraints.minCenterWidthDp(measuredScreenWidthDp) * density
        assertTrue(terminalBounds.width >= minCenterPx - 2f)

        // Drag splitter back left to shrink left deck and expand terminal columns monotonically.
        val countBeforeExpand = resizeHistory.size
        val leftBeforeExpandDp = settings.leftDeckWidthDp
        val expandStart = splitterCenterInRoot(LEFT_SPLITTER_TAG)
        composeRule.onNodeWithTag(ROOT_TAG).performTouchInput {
            swipe(
                start = expandStart,
                end = expandStart - Offset(dragRightPx, 0f),
                durationMillis = 350
            )
        }
        composeRule.waitForIdle()

        val expandEvents = resizeHistory.subList(countBeforeExpand, resizeHistory.size)
        assertTrue("Expected PTY resize events during leftward splitter drag", expandEvents.isNotEmpty())
        val expandColsSequence = listOf(shrunkSample.cols) + expandEvents.map { it.cols }
        for (idx in 1 until expandColsSequence.size) {
            assertTrue(
                "Expected non-decreasing cols during leftward drag: $expandColsSequence",
                expandColsSequence[idx] >= expandColsSequence[idx - 1]
            )
        }
        val expandedSample = expandEvents.last()
        assertTrue(expandedSample.cols > shrunkSample.cols)
        assertEquals(shrunkSample.rows, expandedSample.rows)
        assertTrue(settings.leftDeckWidthDp < leftBeforeExpandDp)
        assertEquals(expandedSample.cols to expandedSample.rows, session.dimensions.value)
        assertTrue(session.lastWidthPx > shrunkSample.widthPx)
    }

    private fun splitterCenterInRoot(splitterTag: String): Offset {
        val rootBounds = composeRule.onNodeWithTag(ROOT_TAG).fetchSemanticsNode().boundsInRoot
        val splitterBounds = composeRule.onNodeWithTag(splitterTag).fetchSemanticsNode().boundsInRoot
        return Offset(
            x = splitterBounds.center.x - rootBounds.left,
            y = splitterBounds.center.y - rootBounds.top
        )
    }

    private companion object {
        const val ROOT_TAG = "splitter_pty_root"
        const val LEFT_DECK_TAG = "splitter_left_deck"
        const val RIGHT_DECK_TAG = "splitter_right_deck"
        const val LEFT_SPLITTER_TAG = "left_deck_splitter"
        const val RIGHT_SPLITTER_TAG = "right_deck_splitter"
        const val TERMINAL_TAG = "center_terminal_pane"
    }
}
