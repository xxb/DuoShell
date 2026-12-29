/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import android.content.ContextWrapper
import dev.duoime.core.sketch.SketchColorId
import dev.duoime.core.sketch.SketchMode
import dev.duoime.core.sketch.SketchPoint as DuoSketchPoint
import dev.duoime.core.sketch.SketchShapeKind
import dev.duoime.core.sketch.SketchStatusCode as DuoSketchStatusCode
import dev.duoime.core.sketch.SketchStroke as DuoSketchStroke
import dev.duoime.core.sketch.SketchTool
import dev.duoime.ui.sketch.SketchBoardState as DuoSketchBoardState
import dev.duoshell.app.ime.duo.DuoShellDuoThemeMapper
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.DeckSketchController
import dev.duoshell.app.ui.SketchControllerCallbacks
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WhiteboardHostBridgeTest {

    @Test
    fun `resolveWhiteboardInputOwner enforces FULLSCREEN_MODAL over KEYBOARD_PANEL over BAY_STRIP`() {
        assertEquals(
            WhiteboardInputOwner.FULLSCREEN_MODAL,
            resolveWhiteboardInputOwner(modalOpen = true, integratedKeyboardOnWhiteboard = true)
        )
        assertEquals(
            WhiteboardInputOwner.FULLSCREEN_MODAL,
            resolveWhiteboardInputOwner(modalOpen = true, integratedKeyboardOnWhiteboard = false)
        )
        assertEquals(
            WhiteboardInputOwner.KEYBOARD_PANEL,
            resolveWhiteboardInputOwner(modalOpen = false, integratedKeyboardOnWhiteboard = true)
        )
        assertEquals(
            WhiteboardInputOwner.BAY_STRIP,
            resolveWhiteboardInputOwner(modalOpen = false, integratedKeyboardOnWhiteboard = false)
        )
    }

    @Test
    fun `isIntegratedKeyboardSurfaceMounted accurately gates DualScreen Portrait OneHanded and Overlay`() {
        // Hidden deck or non-integrated mode -> never mounted
        assertFalse(
            isIntegratedKeyboardSurfaceMounted(
                IntegratedKeyboardMountContext(
                    isIntegratedDuoIme = false,
                    deckVisible = true,
                    dualScreenActive = false,
                    isSingleScreenOverlay = false,
                    isPortraitLayout = false,
                    dualScreenBoardActive = false,
                    portraitBoardActive = false
                )
            )
        )
        assertFalse(
            isIntegratedKeyboardSurfaceMounted(
                IntegratedKeyboardMountContext(
                    isIntegratedDuoIme = true,
                    deckVisible = false,
                    dualScreenActive = true,
                    isSingleScreenOverlay = false,
                    isPortraitLayout = false,
                    dualScreenBoardActive = false,
                    portraitBoardActive = false
                )
            )
        )
        // DualScreen: mounted ONLY when utility board is NOT replacing the keyboard
        assertFalse(
            isIntegratedKeyboardSurfaceMounted(
                IntegratedKeyboardMountContext(
                    isIntegratedDuoIme = true,
                    deckVisible = true,
                    dualScreenActive = true,
                    isSingleScreenOverlay = false,
                    isPortraitLayout = false,
                    dualScreenBoardActive = true,
                    portraitBoardActive = false
                )
            )
        )
        assertTrue(
            isIntegratedKeyboardSurfaceMounted(
                IntegratedKeyboardMountContext(
                    isIntegratedDuoIme = true,
                    deckVisible = true,
                    dualScreenActive = true,
                    isSingleScreenOverlay = false,
                    isPortraitLayout = false,
                    dualScreenBoardActive = false,
                    portraitBoardActive = false
                )
            )
        )
        // Portrait: mounted ONLY when portrait bay drawer is NOT expanded
        assertFalse(
            isIntegratedKeyboardSurfaceMounted(
                IntegratedKeyboardMountContext(
                    isIntegratedDuoIme = true,
                    deckVisible = true,
                    dualScreenActive = false,
                    isSingleScreenOverlay = false,
                    isPortraitLayout = true,
                    dualScreenBoardActive = false,
                    portraitBoardActive = true
                )
            )
        )
        assertTrue(
            isIntegratedKeyboardSurfaceMounted(
                IntegratedKeyboardMountContext(
                    isIntegratedDuoIme = true,
                    deckVisible = true,
                    dualScreenActive = false,
                    isSingleScreenOverlay = false,
                    isPortraitLayout = true,
                    dualScreenBoardActive = false,
                    portraitBoardActive = false
                )
            )
        )
        // One-Handed: co-mounted simultaneously alongside upper bay!
        assertTrue(
            isIntegratedKeyboardSurfaceMounted(
                IntegratedKeyboardMountContext(
                    isIntegratedDuoIme = true,
                    deckVisible = true,
                    dualScreenActive = false,
                    isSingleScreenOverlay = false,
                    isPortraitLayout = false,
                    dualScreenBoardActive = false,
                    portraitBoardActive = false
                )
            )
        )
        // SingleScreenOverlay: mounted
        assertTrue(
            isIntegratedKeyboardSurfaceMounted(
                IntegratedKeyboardMountContext(
                    isIntegratedDuoIme = true,
                    deckVisible = true,
                    dualScreenActive = false,
                    isSingleScreenOverlay = true,
                    isPortraitLayout = false,
                    dualScreenBoardActive = true,
                    portraitBoardActive = true
                )
            )
        )
    }

    @Test
    fun `pinned WHITEBOARD SketchBoardState stays isolated from handwriting resets and cancels live gestures`() {
        val board = DuoSketchBoardState(pinnedMode = SketchMode.WHITEBOARD)
        assertEquals(SketchMode.WHITEBOARD, board.mode)
        board.mode = SketchMode.HANDWRITING
        assertEquals("pinnedMode must prevent flipping to HANDWRITING", SketchMode.WHITEBOARD, board.mode)

        board.beginStroke(DuoSketchPoint(0.15f, 0.25f))
        board.moveStroke(DuoSketchPoint(0.75f, 0.35f))
        board.finishStroke()
        assertEquals(1, board.strokes.size)
        assertEquals(SketchMode.WHITEBOARD, board.strokes.single().originMode)

        // Handwriting scratchpad reset must never wipe whiteboard strokes
        board.clearHandwritingStrokesSilent()
        assertEquals(1, board.strokes.size)

        // Ownership switch calls cancelActiveGesture(), dropping in-flight stroke while preserving saved strokes
        board.beginStroke(DuoSketchPoint(0.20f, 0.80f))
        assertNotNull(board.activeStroke)
        board.cancelActiveGesture()
        assertNull(board.activeStroke)
        assertEquals(1, board.strokes.size)
    }

    @Test
    fun `mapDuoColorIdToPhysicsColorIdx matches SketchPhysicsPalette indices`() {
        assertEquals(0, mapDuoColorIdToPhysicsColorIdx(SketchColorId.ACCENT_CYAN))
        assertEquals(1, mapDuoColorIdToPhysicsColorIdx(SketchColorId.ACCENT_RED))
        assertEquals(2, mapDuoColorIdToPhysicsColorIdx(SketchColorId.ACCENT_AMBER))
        assertEquals(3, mapDuoColorIdToPhysicsColorIdx(SketchColorId.INK_PRIMARY))
    }

    @Test
    fun `buildPhysicsSceneFromDuoBoard filters handwriting and eraser strokes and rejects empty boards`() {
        val board = DuoSketchBoardState(pinnedMode = SketchMode.WHITEBOARD)
        assertNull("Empty board must return null", buildPhysicsSceneFromDuoBoard(board))

        // Single-point tap cannot form a segment or orb
        board.beginStroke(DuoSketchPoint(0.5f, 0.5f))
        board.finishStroke()
        assertNull("Single-point tap must return null", buildPhysicsSceneFromDuoBoard(board))

        // Handwriting-origin & eraser strokes injected directly must be filtered out
        board.strokes.clear()
        board.strokes.add(
            DuoSketchStroke(
                id = 1L,
                tool = SketchTool.PEN,
                colorId = SketchColorId.INK_PRIMARY,
                points = listOf(DuoSketchPoint(0.1f, 0.2f), DuoSketchPoint(0.9f, 0.2f)),
                originMode = SketchMode.HANDWRITING
            )
        )
        board.strokes.add(
            DuoSketchStroke(
                id = 2L,
                tool = SketchTool.ERASER,
                colorId = SketchColorId.ACCENT_CYAN,
                points = listOf(DuoSketchPoint(0.1f, 0.4f), DuoSketchPoint(0.9f, 0.4f)),
                originMode = SketchMode.WHITEBOARD
            )
        )
        assertNull("Only handwriting/eraser strokes must return null", buildPhysicsSceneFromDuoBoard(board))

        // Add real whiteboard strokes (snapped circle + arrow + freehand ramp)
        val circlePts = (0 until 36).map { i ->
            val a = 2.0 * PI * i / 36.0
            DuoSketchPoint(0.50f + 0.08f * cos(a).toFloat(), 0.50f + 0.12f * sin(a).toFloat())
        }
        board.strokes.add(
            DuoSketchStroke(
                id = 3L,
                tool = SketchTool.PEN,
                colorId = SketchColorId.ACCENT_RED,
                points = circlePts,
                shapeKind = SketchShapeKind.CIRCLE,
                originMode = SketchMode.WHITEBOARD
            )
        )
        board.strokes.add(
            DuoSketchStroke(
                id = 4L,
                tool = SketchTool.ARROW,
                colorId = SketchColorId.ACCENT_CYAN,
                points = listOf(
                    DuoSketchPoint(0.10f, 0.30f),
                    DuoSketchPoint(0.50f, 0.40f),
                    DuoSketchPoint(0.85f, 0.50f)
                ),
                originMode = SketchMode.WHITEBOARD
            )
        )

        val scene = buildPhysicsSceneFromDuoBoard(board)
        assertNotNull(scene)
        scene!!
        assertEquals(1, scene.orbs.size)
        assertEquals(1, scene.orbs.single().colorIdx)
        assertEquals(1, scene.segments.size)
        assertEquals(0, scene.segments.single().colorIdx)
    }

    @Test
    fun `DuoShellDuoThemeMapper enforces fixed dark-neon exportPalette across all themes and Kaleido`() {
        val cases = listOf(
            DeckVisualTheme.NEON_LIQUID_GLASS to false,
            DeckVisualTheme.CLASSIC_CHARCOAL to false,
            DeckVisualTheme.PAPER_PARCHMENT to false,
            DeckVisualTheme.EINK_MONOCHROME to false,
            DeckVisualTheme.EINK_MONOCHROME to true
        )
        for ((theme, kaleido) in cases) {
            val spec = DuoShellDuoThemeMapper.resolve(
                visualTheme = theme,
                einkKaleidoAccent = kaleido
            )
            val exportPalette = spec.sketchPalette.exportPalette
            assertNotNull("Expected explicit exportPalette for $theme (kaleido=$kaleido)", exportPalette)
            assertEquals(DuoShellDuoThemeMapper.DUOSHELL_DARK_EXPORT_SKETCH_PALETTE, exportPalette)
            assertFalse("Exported whiteboard PNG must never use E-Ink palette", exportPalette!!.isEink)
        }
    }

    @Test
    fun `DeckSketchController suppresses double status banners and enforces empty Theater and missing session guards`() {
        val board = DuoSketchBoardState(pinnedMode = SketchMode.WHITEBOARD)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val fakeCtx = object : ContextWrapper(null) {}
        try {
            val controller = DeckSketchController(
                context = fakeCtx,
                coroutineScope = scope,
                callbacks = SketchControllerCallbacks(
                    activeSessionProvider = { null },
                    onMarkInteraction = {},
                    onExpandModal = {},
                    onSketchUploaded = { _, _ -> }
                ),
                externalBoardState = board
            )

            // 1. DuoSketchPanel emits EXPORT_SENT synchronously before onExportPngBytes;
            //    DeckSketchController must clear boardState.statusCode immediately so only one banner shows.
            board.showStatus(DuoSketchStatusCode.EXPORT_SENT)
            assertEquals(DuoSketchStatusCode.EXPORT_SENT, board.statusCode)
            controller.uploadPngBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47))
            assertNull("DuoIME EXPORT_SENT banner must be cleared on host upload", board.statusCode)
            assertEquals(SketchStatusCode.NO_ACTIVE_SESSION, controller.hostStatus?.code)
            assertTrue(controller.hostStatus?.isError == true)

            // 2. Empty board cannot be sent to Theater
            var appliedJson: String? = null
            assertFalse(controller.sendToTheater { appliedJson = it })
            assertNull(appliedJson)
            assertEquals(SketchStatusCode.THEATER_SCENE_EMPTY, controller.hostStatus?.code)
            assertTrue(controller.hostStatus?.isError == true)

            // 3. Board with whiteboard stroke exports Theater JSON and clears any stale DuoIME banner
            board.beginStroke(DuoSketchPoint(0.15f, 0.30f))
            board.moveStroke(DuoSketchPoint(0.85f, 0.45f))
            board.finishStroke()
            board.showStatus(DuoSketchStatusCode.SNAPPED_LINE)
            assertTrue(controller.sendToTheater { appliedJson = it })
            assertNotNull(appliedJson)
            assertNotNull(decodeSketchPhysicsScene(appliedJson!!))
            assertNull("DuoIME status banner must clear when Theater status pill appears", board.statusCode)
            assertEquals(SketchStatusCode.THEATER_SCENE_APPLIED, controller.hostStatus?.code)
            assertFalse(controller.hostStatus?.isError == true)

            // 4. Photo picker unavailable emits FILE_PICKER_UNAVAILABLE
            controller.onLaunchPhotoPicker = { false }
            controller.pickBackgroundPhoto()
            assertEquals(SketchStatusCode.FILE_PICKER_UNAVAILABLE, controller.hostStatus?.code)
            assertTrue(controller.hostStatus?.isError == true)
        } finally {
            scope.cancel()
        }
    }
}
