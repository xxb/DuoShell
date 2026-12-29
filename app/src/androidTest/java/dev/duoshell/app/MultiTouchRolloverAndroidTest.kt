/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.down
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.moveBy
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.up
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.deck.DeckLayoutConfig
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.deck.loadFromAssets
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.DeckKeyActionDispatcher
import dev.duoshell.app.ui.DeckTerminalSink
import dev.duoshell.app.ui.components.FlickDirection
import dev.duoshell.app.ui.components.LocalKeyPulseCountObserver
import dev.duoshell.app.ui.components.LocalKeyPulseMotionOverride
import dev.duoshell.app.ui.components.ModifierIndicatorState
import dev.duoshell.app.ui.components.MultiTouchDeckGrid
import dev.duoshell.app.ui.components.MultiTouchKeySessionListener
import dev.duoshell.app.ui.components.resolveInterKeyGapDp
import dev.duoshell.terminal.SpecialKey
import dev.duoshell.terminal.TerminalEmulator
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MultiTouchRolloverAndroidTest {

    @get:Rule
    val composeRule = createComposeRule()

    private enum class KeyEventKind {
        DOWN,
        UP,
        REPEAT,
        SWIPE_UP,
        SWIPE_DOWN
    }

    private data class RecordedKeyEvent(
        val kind: KeyEventKind,
        val action: String,
        val cancelled: Boolean,
        val pressToken: Any
    )

    private class RecordingTerminalSink : DeckTerminalSink {
        override val emulator = TerminalEmulator(initialCols = 80, initialRows = 24)
        private val rawWrites = mutableListOf<ByteArray>()

        val outputText: String
            get() = rawWrites.joinToString(separator = "") { String(it, Charsets.UTF_8) }

        override fun sendBytes(bytes: ByteArray) {
            rawWrites.add(bytes.copyOf())
        }

        override fun clearScreenAndScrollback() {
            emulator.clearScrollbackOnly()
        }
    }

    private class DeckGridHarness(
        val layout: DeckLayoutConfig,
        val fnKeyAction: String = "TOGGLE_FN"
    ) {
        val sink = RecordingTerminalSink()
        val events = CopyOnWriteArrayList<RecordedKeyEvent>()
        var modifiers by mutableStateOf(ModifierIndicatorState())
            private set

        val leftBaseRows: List<List<KeySpec>> = if (fnKeyAction == "TOGGLE_FN") {
            layout.leftBase
        } else {
            layout.leftBase.map { row ->
                row.map { spec ->
                    if (spec.action == "TOGGLE_FN") spec.copy(label = "L1", action = fnKeyAction) else spec
                }
            }
        }

        val leftFnRows: List<List<KeySpec>> = if (fnKeyAction == "TOGGLE_FN") {
            layout.resolvedLeftFn
        } else {
            layout.resolvedLeftFn.map { row ->
                row.map { spec ->
                    if (spec.action == "TOGGLE_FN") spec.copy(label = "L1", action = fnKeyAction) else spec
                }
            }
        }

        val rightBaseRows: List<List<KeySpec>> = layout.rightBase
        val rightFnRows: List<List<KeySpec>> = layout.resolvedRightFn

        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { null },
            preferredChineseSchemeProvider = { LiteSchemaMode.QUANPIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { _, nextModifiers ->
                modifiers = nextModifiers
            },
            spacebarScrubEnabledProvider = { false }
        )

        val listener = object : MultiTouchKeySessionListener {
            override fun onKeyDown(spec: KeySpec, pressToken: Any) {
                events.add(
                    RecordedKeyEvent(
                        kind = KeyEventKind.DOWN,
                        action = spec.action,
                        cancelled = false,
                        pressToken = pressToken
                    )
                )
                dispatcher.onKeyDown(spec, pressToken)
            }

            override fun onKeyUp(spec: KeySpec, cancelled: Boolean, pressToken: Any) {
                events.add(
                    RecordedKeyEvent(
                        kind = KeyEventKind.UP,
                        action = spec.action,
                        cancelled = cancelled,
                        pressToken = pressToken
                    )
                )
                dispatcher.onKeyUp(spec, cancelled, pressToken)
            }

            override fun onKeyRepeat(spec: KeySpec, pressToken: Any) {
                events.add(
                    RecordedKeyEvent(
                        kind = KeyEventKind.REPEAT,
                        action = spec.action,
                        cancelled = false,
                        pressToken = pressToken
                    )
                )
                dispatcher.onKeyRepeat(spec, pressToken)
            }

            override fun onKeySwipeUpAdjust(spec: KeySpec, pressToken: Any) {
                events.add(
                    RecordedKeyEvent(KeyEventKind.SWIPE_UP, spec.action, cancelled = false, pressToken = pressToken)
                )
                dispatcher.onKeySwipeUpAdjust(spec, pressToken)
            }

            override fun onKeyFlickPreviewChanged(spec: KeySpec, direction: FlickDirection?, pressToken: Any) {
                dispatcher.onKeyFlickPreviewChanged(spec, direction, pressToken)
            }

            override fun onKeyFlick(spec: KeySpec, direction: FlickDirection, pressToken: Any) {
                val kind = if (direction == FlickDirection.UP) KeyEventKind.SWIPE_UP else KeyEventKind.SWIPE_DOWN
                events.add(
                    RecordedKeyEvent(kind, spec.action, cancelled = false, pressToken = pressToken)
                )
                dispatcher.onKeyFlick(spec, direction, pressToken)
            }

            override fun cancelPendingDeferredKey(spec: KeySpec, pressToken: Any): Boolean =
                dispatcher.cancelPendingDeferredKey(spec, pressToken)
        }
    }

    private fun setSplitDeckContent(
        harness: DeckGridHarness,
        forcePulseMotion: Boolean? = null,
        pulseCountObserver: ((Int) -> Unit)? = null,
        invertFlickDirection: Boolean = false
    ) {
        composeRule.setContent {
            val activeModifiers = harness.modifiers
            val leftRows = if (activeModifiers.fnActive) harness.leftFnRows else harness.leftBaseRows
            val rightRows = if (activeModifiers.fnActive) harness.rightFnRows else harness.rightBaseRows
            CompositionLocalProvider(
                LocalKeyPulseMotionOverride provides forcePulseMotion,
                LocalKeyPulseCountObserver provides pulseCountObserver
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(280.dp)
                        .testTag(ROOT_TAG)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .testTag(LEFT_GRID_TAG)
                    ) {
                        MultiTouchDeckGrid(
                            rows = leftRows,
                            modifiers = activeModifiers,
                            hapticEnabled = false,
                            swipeUpEnabled = true,
                            onKeyDown = {},
                            onKeyUp = { _, _ -> },
                            onKeyRepeat = {},
                            onKeySwipeUpAdjust = {},
                            soundEnabled = false,
                            keySessionListener = harness.listener,
                            invertFlickDirection = invertFlickDirection,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Spacer(modifier = Modifier.width(32.dp))
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .testTag(RIGHT_GRID_TAG)
                    ) {
                        MultiTouchDeckGrid(
                            rows = rightRows,
                            modifiers = activeModifiers,
                            hapticEnabled = false,
                            swipeUpEnabled = true,
                            onKeyDown = {},
                            onKeyUp = { _, _ -> },
                            onKeyRepeat = {},
                            onKeySwipeUpAdjust = {},
                            soundEnabled = false,
                            keySessionListener = harness.listener,
                            invertFlickDirection = invertFlickDirection,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
    }

    private fun keyCenterInRoot(gridTag: String, rows: List<List<KeySpec>>, targetAction: String): Offset {
        val rootBounds = composeRule.onNodeWithTag(ROOT_TAG).fetchSemanticsNode().boundsInRoot
        val gridBounds = composeRule.onNodeWithTag(gridTag).fetchSemanticsNode().boundsInRoot
        val density = composeRule.density.density
        val gapPx = resolveInterKeyGapDp(DeckVisualTheme.NEON_LIQUID_GLASS) * density
        val edgePadPx = (4f * density).coerceAtMost(gapPx)
        val cellH = ((gridBounds.height - 2f * edgePadPx - gapPx * (rows.size - 1)) / rows.size)
            .coerceAtLeast(12f)

        for ((rowIdx, row) in rows.withIndex()) {
            val totalSpan = row.sumOf { it.span.coerceAtLeast(1) }.coerceAtLeast(1)
            val unitW = ((gridBounds.width - 2f * edgePadPx - gapPx * (totalSpan - 1)) / totalSpan)
                .coerceAtLeast(8f)
            val top = edgePadPx + rowIdx * (cellH + gapPx)
            var colCursor = 0
            for (spec in row) {
                val span = spec.span.coerceAtLeast(1)
                val left = edgePadPx + colCursor * (unitW + gapPx)
                val width = span * unitW + (span - 1) * gapPx
                if (spec.action == targetAction) {
                    val localX = left + width * 0.5f
                    val localY = top + cellH * 0.5f
                    return Offset(
                        x = gridBounds.left - rootBounds.left + localX,
                        y = gridBounds.top - rootBounds.top + localY
                    )
                }
                colCursor += span
            }
        }
        error("Key action '$targetAction' not found in $gridTag")
    }

    @Test
    fun dualThumbRollover_dispatchesBothDecksAtFrameZeroWithoutPointerCrosstalk() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val harness = DeckGridHarness(DeckLayoutConfig.loadFromAssets(context))
        setSplitDeckContent(harness)
        composeRule.waitForIdle()

        val leftKeyCenter = keyCenterInRoot(LEFT_GRID_TAG, harness.leftBaseRows, "CHAR:f")
        val rightKeyCenter = keyCenterInRoot(RIGHT_GRID_TAG, harness.rightBaseRows, "CHAR:j")

        composeRule.onNodeWithTag(ROOT_TAG).performTouchInput {
            down(0, leftKeyCenter)
        }
        composeRule.waitForIdle()

        val firstDownEvents = harness.events.filter { it.kind == KeyEventKind.DOWN }
        assertEquals(listOf("CHAR:f"), firstDownEvents.map { it.action })
        assertEquals("", harness.sink.outputText)
        assertTrue(harness.events.none { it.kind == KeyEventKind.UP })

        composeRule.onNodeWithTag(ROOT_TAG).performTouchInput {
            down(1, rightKeyCenter)
        }
        composeRule.waitForIdle()

        val bothDownEvents = harness.events.filter { it.kind == KeyEventKind.DOWN }
        assertEquals(listOf("CHAR:f", "CHAR:j"), bothDownEvents.map { it.action })
        assertNotSame(bothDownEvents[0].pressToken, bothDownEvents[1].pressToken)
        assertEquals("f", harness.sink.outputText)
        assertTrue(harness.events.none { it.kind == KeyEventKind.UP })

        composeRule.onNodeWithTag(ROOT_TAG).performTouchInput {
            up(0)
            up(1)
        }
        composeRule.waitForIdle()

        assertEquals("fj", harness.sink.outputText)

        val upEvents = harness.events.filter { it.kind == KeyEventKind.UP }
        assertEquals(listOf("CHAR:f", "CHAR:j"), upEvents.map { it.action })
        assertTrue(upEvents.none { it.cancelled })
        assertSame(bothDownEvents[0].pressToken, upEvents[0].pressToken)
        assertSame(bothDownEvents[1].pressToken, upEvents[1].pressToken)
    }

    @Test
    fun crossDeckLayerHold_fnHeldWhileOppositeDeckFlicksUpwardDispatchesSecondarySymbol() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val harness = DeckGridHarness(
            layout = DeckLayoutConfig.loadFromAssets(context),
            fnKeyAction = "TOGGLE_L1"
        )
        setSplitDeckContent(harness)
        composeRule.waitForIdle()

        val leftLayerCenter = keyCenterInRoot(LEFT_GRID_TAG, harness.leftBaseRows, "TOGGLE_L1")
        val swipeUpDistancePx = 32f * composeRule.density.density

        // Hold L1/Fn with pointer 0 on Left Deck; frame 0 flips fnActive and swaps Right Deck to rightFn.
        composeRule.onNodeWithTag(ROOT_TAG).performTouchInput {
            down(0, leftLayerCenter)
        }
        composeRule.waitForIdle()
        assertTrue(harness.modifiers.fnActive)

        val rightFnF6Center = keyCenterInRoot(RIGHT_GRID_TAG, harness.rightFnRows, "SPECIAL:F6")

        // While pointer 0 continues holding L1/Fn on Left Deck, pointer 1 flicks F6 upward -> F11.
        composeRule.onNodeWithTag(ROOT_TAG).performTouchInput {
            down(1, rightFnF6Center)
            moveBy(1, Offset(0f, -swipeUpDistancePx * 0.5f))
            moveBy(1, Offset(0f, -swipeUpDistancePx * 0.5f))
            up(1)
            up(0)
        }
        composeRule.waitForIdle()

        val expectedF11 = String(harness.sink.emulator.encodeSpecialKey(SpecialKey.F11), Charsets.UTF_8)
        assertEquals(expectedF11, harness.sink.outputText)

        val swipeEvents = harness.events.filter { it.kind == KeyEventKind.SWIPE_UP }
        assertEquals(listOf("SPECIAL:F6"), swipeEvents.map { it.action })

        val upEvents = harness.events.filter { it.kind == KeyEventKind.UP }
        assertEquals(listOf("SPECIAL:F6", "TOGGLE_L1"), upEvents.map { it.action })
        assertTrue(upEvents.none { it.cancelled })
    }

    @Test
    fun sameGridMultiPointerRollover_preservesPointerIdIsolationAcrossFlickAndOutOfOrderLift() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val harness = DeckGridHarness(DeckLayoutConfig.loadFromAssets(context))
        setSplitDeckContent(harness)
        composeRule.waitForIdle()

        val leftKeyACenter = keyCenterInRoot(LEFT_GRID_TAG, harness.leftBaseRows, "CHAR:a")
        val leftKeyDCenter = keyCenterInRoot(LEFT_GRID_TAG, harness.leftBaseRows, "CHAR:d")
        val swipeUpDistancePx = 32f * composeRule.density.density

        composeRule.onNodeWithTag(ROOT_TAG).performTouchInput {
            down(0, leftKeyACenter)
            down(1, leftKeyDCenter)
        }
        composeRule.waitForIdle()

        val downEvents = harness.events.filter { it.kind == KeyEventKind.DOWN }
        assertEquals(listOf("CHAR:a", "CHAR:d"), downEvents.map { it.action })
        val tokenA = downEvents[0].pressToken
        val tokenD = downEvents[1].pressToken
        assertNotSame(tokenA, tokenD)
        assertEquals("a", harness.sink.outputText)

        // Flick pointer 1 ('d' -> '_') upward while pointer 0 continues holding 'a', then lift pointer 0 first.
        composeRule.onNodeWithTag(ROOT_TAG).performTouchInput {
            moveBy(1, Offset(0f, -swipeUpDistancePx * 0.5f))
            moveBy(1, Offset(0f, -swipeUpDistancePx * 0.5f))
            up(0)
            up(1)
        }
        composeRule.waitForIdle()

        val swipeEvents = harness.events.filter { it.kind == KeyEventKind.SWIPE_UP }
        assertEquals(1, swipeEvents.size)
        assertEquals("CHAR:d", swipeEvents[0].action)
        assertSame(tokenD, swipeEvents[0].pressToken)

        assertEquals("a_", harness.sink.outputText)

        val upEvents = harness.events.filter { it.kind == KeyEventKind.UP }
        assertEquals(listOf("CHAR:a", "CHAR:d"), upEvents.map { it.action })
        assertTrue(upEvents.none { it.cancelled })
        assertSame(tokenA, upEvents[0].pressToken)
        assertSame(tokenD, upEvents[1].pressToken)
    }

    @Test
    fun rapidConsecutiveAndOverlappingMultiKeyTaps_withPulseMotionEnabled_drainsPulsesWithoutCrash() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val harness = DeckGridHarness(DeckLayoutConfig.loadFromAssets(context))
        val observedPulseCounts = CopyOnWriteArrayList<Int>()
        setSplitDeckContent(
            harness = harness,
            forcePulseMotion = true,
            pulseCountObserver = { count -> observedPulseCounts.add(count) }
        )
        composeRule.waitForIdle()

        val qCenter = keyCenterInRoot(LEFT_GRID_TAG, harness.leftBaseRows, "CHAR:q")
        val wCenter = keyCenterInRoot(LEFT_GRID_TAG, harness.leftBaseRows, "CHAR:w")
        val eCenter = keyCenterInRoot(LEFT_GRID_TAG, harness.leftBaseRows, "CHAR:e")
        val aCenter = keyCenterInRoot(LEFT_GRID_TAG, harness.leftBaseRows, "CHAR:a")
        val sCenter = keyCenterInRoot(LEFT_GRID_TAG, harness.leftBaseRows, "CHAR:s")
        val dCenter = keyCenterInRoot(LEFT_GRID_TAG, harness.leftBaseRows, "CHAR:d")

        // Stagger rapid taps and overlapping pointers across Compose frames so strikePulses holds multiple entries.
        composeRule.onNodeWithTag(ROOT_TAG).performTouchInput {
            down(0, qCenter)
            advanceEventTime(16L)
            down(1, wCenter)
            advanceEventTime(16L)
            up(0)
            down(0, eCenter)
            advanceEventTime(16L)
            up(1)
            down(1, aCenter)
            advanceEventTime(16L)
            up(0)
            down(0, sCenter)
            advanceEventTime(16L)
            up(1)
            down(1, dCenter)
            advanceEventTime(16L)
            up(0)
            up(1)
        }
        composeRule.waitForIdle()

        assertEquals("qweasd", harness.sink.outputText)
        assertEquals(6, harness.events.count { it.kind == KeyEventKind.DOWN })
        assertEquals(6, harness.events.count { it.kind == KeyEventKind.UP && !it.cancelled })
        assertTrue(
            "Expected multi-key strike pulses (>= 2) during rapid burst, observed=$observedPulseCounts",
            (observedPulseCounts.maxOrNull() ?: 0) >= 2
        )
        assertEquals(
            "Expected active strike pulses to drain cleanly to 0, observed=$observedPulseCounts",
            0,
            observedPulseCounts.lastOrNull()
        )
    }

    @Test
    fun bidirectionalFlick_andSlideBackCancel_workWithZeroExtraBackspace_andZeroPulseFrames() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val layout = DeckLayoutConfig.loadFromAssets(context)
        val normalHarness = DeckGridHarness(layout)
        val observedPulseCounts = CopyOnWriteArrayList<Int>()
        setSplitDeckContent(
            harness = normalHarness,
            forcePulseMotion = false,
            pulseCountObserver = { count -> observedPulseCounts.add(count) }
        )
        composeRule.waitForIdle()

        val colonCenter = keyCenterInRoot(RIGHT_GRID_TAG, normalHarness.rightBaseRows, "RAW::")
        val commaCenter = keyCenterInRoot(RIGHT_GRID_TAG, normalHarness.rightBaseRows, "CHAR:,")
        val swipeDistPx = 30f * composeRule.density.density

        // 1. Downward flick on ':' emits '、' with zero 0x7F and zero pulse frames when motion suppressed
        composeRule.onNodeWithTag(ROOT_TAG).performTouchInput {
            down(0, colonCenter)
            moveBy(0, Offset(0f, swipeDistPx * 0.5f))
            moveBy(0, Offset(0f, swipeDistPx * 0.5f))
            up(0)
        }
        composeRule.waitForIdle()
        assertEquals("、", normalHarness.sink.outputText)
        assertEquals(1, normalHarness.events.count { it.kind == KeyEventKind.SWIPE_DOWN })

        // 2. Dragging ',' past 22dp then sliding back into +-6dp deadzone before UP restores primary ','
        composeRule.onNodeWithTag(ROOT_TAG).performTouchInput {
            down(0, commaCenter)
            moveBy(0, Offset(0f, swipeDistPx))
            moveBy(0, Offset(0f, -swipeDistPx))
            up(0)
        }
        composeRule.waitForIdle()
        assertEquals("、,", normalHarness.sink.outputText)
        assertTrue(
            "Expected zero active strike pulses when pulse motion is suppressed, observed=$observedPulseCounts",
            observedPulseCounts.all { it == 0 }
        )
    }

    @Test
    fun invertedFlickDirection_naturalPullDownAndPushUp_swapActions() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val layout = DeckLayoutConfig.loadFromAssets(context)
        val invertedHarness = DeckGridHarness(layout)
        setSplitDeckContent(invertedHarness, invertFlickDirection = true)
        composeRule.waitForIdle()

        val invColonCenter = keyCenterInRoot(RIGHT_GRID_TAG, invertedHarness.rightBaseRows, "RAW::")
        val swipeDistPx = 30f * composeRule.density.density
        composeRule.onNodeWithTag(ROOT_TAG).performTouchInput {
            down(0, invColonCenter)
            moveBy(0, Offset(0f, swipeDistPx))
            up(0)
            down(0, invColonCenter)
            moveBy(0, Offset(0f, -swipeDistPx))
            up(0)
        }
        composeRule.waitForIdle()
        assertEquals(";、", invertedHarness.sink.outputText)
        assertEquals(1, invertedHarness.events.count { it.kind == KeyEventKind.SWIPE_UP })
        assertEquals(1, invertedHarness.events.count { it.kind == KeyEventKind.SWIPE_DOWN })
    }

    @Test
    fun backspaceAutoRepeat_pausesDuringUncommittedPreview_andResumesOnCenterReturn_untilFlickLocked() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val harness = DeckGridHarness(DeckLayoutConfig.loadFromAssets(context))
        setSplitDeckContent(harness)
        composeRule.waitForIdle()

        val bkspCenter = keyCenterInRoot(RIGHT_GRID_TAG, harness.rightBaseRows, "BACKSPACE")
        val previewDriftPx = 12f * composeRule.density.density
        val lockDistPx = 30f * composeRule.density.density

        // Drift past 6dp deadzone (< 22dp lock) before initial 310ms delay elapses -> repeat must pause (0 events).
        composeRule.onNodeWithTag(ROOT_TAG).performTouchInput {
            down(0, bkspCenter)
            moveBy(0, Offset(0f, previewDriftPx))
        }
        Thread.sleep(420L)
        assertEquals(0, harness.events.count { it.kind == KeyEventKind.REPEAT })

        // Return inside +-6dp deadzone -> repeat coroutine stays alive and resumes repeating!
        composeRule.onNodeWithTag(ROOT_TAG).performTouchInput {
            moveBy(0, Offset(0f, -previewDriftPx))
        }
        composeRule.waitUntil(timeoutMillis = 2000L) {
            harness.events.any { it.kind == KeyEventKind.REPEAT }
        }
        composeRule.onNodeWithTag(ROOT_TAG).performTouchInput {
            up(0)
        }
        composeRule.waitForIdle()
        val repeatsAfterResume = harness.events.count { it.kind == KeyEventKind.REPEAT }
        assertTrue(repeatsAfterResume >= 1)

        // Start a second hold: dragging past 22dp permanently cancels & locks out repeat even after return.
        composeRule.onNodeWithTag(ROOT_TAG).performTouchInput {
            down(0, bkspCenter)
            moveBy(0, Offset(0f, lockDistPx))
            moveBy(0, Offset(0f, -lockDistPx))
        }
        Thread.sleep(420L)
        composeRule.onNodeWithTag(ROOT_TAG).performTouchInput {
            up(0)
        }
        composeRule.waitForIdle()
        assertEquals(repeatsAfterResume, harness.events.count { it.kind == KeyEventKind.REPEAT })
    }

    private companion object {
        const val ROOT_TAG = "split_deck_root"
        const val LEFT_GRID_TAG = "left_deck_grid"
        const val RIGHT_GRID_TAG = "right_deck_grid"
    }
}
