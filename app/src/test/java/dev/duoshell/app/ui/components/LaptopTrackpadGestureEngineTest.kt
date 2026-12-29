/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LaptopTrackpadGestureEngineTest {

    @Test
    fun `single finger glide moves pointer continuously without mode toggle and quick tap clicks`() {
        val engine = LaptopTrackpadGestureEngine()

        // 1-finger move > 4dp slop emits MovePointer
        assertEquals(
            emptyList<TrackpadGestureAction>(),
            engine.startGesture(listOf(TrackpadPointerSample(1L, 10f, 10f)), eventTimeMs = 100L, dragLockActive = false)
        )
        val firstMove = engine.updatePointers(
            listOf(TrackpadPointerSample(1L, 18f, 13f)),
            eventTimeMs = 116L,
            dragLockActive = false
        )
        assertEquals(listOf(TrackpadGestureAction.MovePointer(8f, 3f)), firstMove)
        assertEquals(TrackpadGesturePhase.SINGLE_POINTER_MOVING, engine.phase)

        val secondMove = engine.updatePointers(
            listOf(TrackpadPointerSample(1L, 21f, 14f)),
            eventTimeMs = 132L,
            dragLockActive = false
        )
        assertEquals(listOf(TrackpadGestureAction.MovePointer(3f, 1f)), secondMove)
        assertEquals(emptyList<TrackpadGestureAction>(), engine.updatePointers(emptyList(), 150L, false))
        assertEquals(TrackpadGesturePhase.IDLE, engine.phase)

        // Quick tap emits PrimaryClick
        engine.startGesture(listOf(TrackpadPointerSample(2L, 30f, 20f)), eventTimeMs = 500L, dragLockActive = false)
        assertEquals(
            listOf(TrackpadGestureAction.PrimaryClick),
            engine.updatePointers(emptyList(), eventTimeMs = 580L, dragLockActive = false)
        )
    }

    @Test
    fun `double tap and drag or hold triggers BeginDrag MovePointer EndDrag while quick double tap double clicks`() {
        val engine = LaptopTrackpadGestureEngine()

        // 1. Double-tap and slide drag
        engine.startGesture(listOf(TrackpadPointerSample(1L, 20f, 20f)), eventTimeMs = 100L, dragLockActive = false)
        assertEquals(
            listOf(TrackpadGestureAction.PrimaryClick),
            engine.updatePointers(emptyList(), eventTimeMs = 170L, dragLockActive = false)
        )
        engine.startGesture(listOf(TrackpadPointerSample(2L, 22f, 21f)), eventTimeMs = 260L, dragLockActive = false)
        assertEquals(TrackpadGesturePhase.SINGLE_POTENTIAL_TAP_DRAG, engine.phase)

        val dragStart = engine.updatePointers(
            listOf(TrackpadPointerSample(2L, 32f, 21f)),
            eventTimeMs = 280L,
            dragLockActive = false
        )
        assertEquals(
            listOf(TrackpadGestureAction.BeginDrag, TrackpadGestureAction.MovePointer(10f, 0f)),
            dragStart
        )
        assertEquals(TrackpadGesturePhase.SINGLE_TAP_DRAGGING, engine.phase)

        assertEquals(
            listOf(TrackpadGestureAction.EndDrag(cancel = false)),
            engine.updatePointers(emptyList(), eventTimeMs = 360L, dragLockActive = false)
        )

        // 2. Double-tap + hold timeout before moving engages BeginDrag
        engine.startGesture(listOf(TrackpadPointerSample(3L, 20f, 20f)), eventTimeMs = 1000L, dragLockActive = false)
        engine.updatePointers(emptyList(), eventTimeMs = 1060L, dragLockActive = false)
        engine.startGesture(listOf(TrackpadPointerSample(4L, 21f, 20f)), eventTimeMs = 1150L, dragLockActive = false)
        assertTrue(engine.isWaitingForHoldDrag)
        assertEquals(listOf(TrackpadGestureAction.BeginDrag), engine.onHoldTimeout())
        assertEquals(TrackpadGesturePhase.SINGLE_TAP_DRAGGING, engine.phase)
        assertEquals(
            listOf(TrackpadGestureAction.EndDrag(cancel = false)),
            engine.updatePointers(emptyList(), eventTimeMs = 1400L, dragLockActive = false)
        )

        // 3. Quick double-tap without drag emits two PrimaryClicks
        engine.startGesture(listOf(TrackpadPointerSample(5L, 20f, 20f)), eventTimeMs = 2000L, dragLockActive = false)
        assertEquals(
            listOf(TrackpadGestureAction.PrimaryClick),
            engine.updatePointers(emptyList(), eventTimeMs = 2050L, dragLockActive = false)
        )
        engine.startGesture(listOf(TrackpadPointerSample(6L, 22f, 21f)), eventTimeMs = 2130L, dragLockActive = false)
        assertEquals(
            listOf(TrackpadGestureAction.PrimaryClick),
            engine.updatePointers(emptyList(), eventTimeMs = 2180L, dragLockActive = false)
        )
    }

    @Test
    fun `two finger tap emits SecondaryClick and two finger scroll avoids cursor jump on staggered liftoff`() {
        val engine = LaptopTrackpadGestureEngine()

        // 1. Staggered 2-finger tap -> SecondaryClick
        engine.startGesture(listOf(TrackpadPointerSample(1L, 10f, 10f)), eventTimeMs = 100L, dragLockActive = false)
        engine.updatePointers(
            listOf(TrackpadPointerSample(1L, 10f, 10f), TrackpadPointerSample(2L, 30f, 10f)),
            eventTimeMs = 120L,
            dragLockActive = false
        )
        assertEquals(TrackpadGesturePhase.TWO_FINGER_UNDECIDED, engine.phase)
        // Finger 1 lifts 20ms before Finger 2
        assertEquals(
            emptyList<TrackpadGestureAction>(),
            engine.updatePointers(
                listOf(TrackpadPointerSample(2L, 30f, 10f)),
                eventTimeMs = 160L,
                dragLockActive = false
            )
        )
        assertEquals(TrackpadGesturePhase.TWO_FINGER_COOLDOWN, engine.phase)
        assertEquals(
            listOf(TrackpadGestureAction.SecondaryClick),
            engine.updatePointers(emptyList(), eventTimeMs = 180L, dragLockActive = false)
        )

        // 2. 2-finger vertical & horizontal scroll + staggered liftoff produces zero MovePointer
        engine.startGesture(listOf(TrackpadPointerSample(3L, 20f, 20f)), eventTimeMs = 500L, dragLockActive = false)
        engine.updatePointers(
            listOf(TrackpadPointerSample(3L, 20f, 20f), TrackpadPointerSample(4L, 40f, 20f)),
            eventTimeMs = 510L,
            dragLockActive = false
        )
        val scrollActions = engine.updatePointers(
            listOf(TrackpadPointerSample(3L, 20f, 48f), TrackpadPointerSample(4L, 40f, 48f)),
            eventTimeMs = 540L,
            dragLockActive = false
        )
        assertTrue(scrollActions.any { it is TrackpadGestureAction.VerticalScroll && it.scrollUp })

        // Lift 1 finger early and wiggle remaining finger -> MUST NOT emit MovePointer
        assertEquals(
            emptyList<TrackpadGestureAction>(),
            engine.updatePointers(
                listOf(TrackpadPointerSample(4L, 55f, 48f)),
                eventTimeMs = 560L,
                dragLockActive = false
            )
        )
        assertEquals(
            emptyList<TrackpadGestureAction>(),
            engine.updatePointers(
                listOf(TrackpadPointerSample(4L, 80f, 48f)),
                eventTimeMs = 580L,
                dragLockActive = false
            )
        )
        assertEquals(emptyList<TrackpadGestureAction>(), engine.updatePointers(emptyList(), 600L, false))
    }

    @Test
    fun `drag lock allows multi-stroke pointer glides and two finger scroll until tap commits`() {
        val engine = LaptopTrackpadGestureEngine()

        // Stroke 1 with dragLockActive = true moves pointer cleanly
        engine.startGesture(listOf(TrackpadPointerSample(1L, 10f, 10f)), eventTimeMs = 100L, dragLockActive = true)
        val move1 = engine.updatePointers(
            listOf(TrackpadPointerSample(1L, 20f, 10f)),
            eventTimeMs = 120L,
            dragLockActive = true
        )
        assertEquals(listOf(TrackpadGestureAction.MovePointer(10f, 0f)), move1)
        assertEquals(emptyList<TrackpadGestureAction>(), engine.updatePointers(emptyList(), 140L, true))

        // Tap while dragLockActive emits PrimaryClick immediately (without waiting for double-tap)
        engine.startGesture(listOf(TrackpadPointerSample(2L, 15f, 15f)), eventTimeMs = 200L, dragLockActive = true)
        assertEquals(TrackpadGesturePhase.SINGLE_UNDECIDED, engine.phase)
        assertEquals(
            listOf(TrackpadGestureAction.PrimaryClick),
            engine.updatePointers(emptyList(), eventTimeMs = 240L, dragLockActive = true)
        )
    }
}
