/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import dev.duoime.core.sketch.SketchColorId
import dev.duoime.core.sketch.SketchMode
import dev.duoime.core.sketch.SketchShapeKind
import dev.duoime.core.sketch.SketchStroke as DuoSketchStroke
import dev.duoime.core.sketch.SketchTool
import dev.duoime.ui.sketch.SketchBoardState as DuoSketchBoardState
import dev.duoshell.app.settings.AppSettings

/**
 * Deterministic single-active-editor arbitration for DuoShell's unified DuoIME whiteboard.
 *
 * Precedence: [FULLSCREEN_MODAL] > [KEYBOARD_PANEL] > [BAY_STRIP].
 * Non-owning surfaces stay mounted as live read-only mirrors (`inputEnabled = false`) and
 * ownership transitions invoke [DuoSketchBoardState.cancelActiveGesture].
 */
enum class WhiteboardInputOwner {
    FULLSCREEN_MODAL,
    KEYBOARD_PANEL,
    BAY_STRIP
}

fun resolveWhiteboardInputOwner(modalOpen: Boolean, integratedKeyboardOnWhiteboard: Boolean): WhiteboardInputOwner =
    when {
        modalOpen -> WhiteboardInputOwner.FULLSCREEN_MODAL
        integratedKeyboardOnWhiteboard -> WhiteboardInputOwner.KEYBOARD_PANEL
        else -> WhiteboardInputOwner.BAY_STRIP
    }

internal data class IntegratedKeyboardMountContext(
    val isIntegratedDuoIme: Boolean,
    val deckVisible: Boolean,
    val dualScreenActive: Boolean,
    val isSingleScreenOverlay: Boolean,
    val isPortraitLayout: Boolean,
    val dualScreenBoardActive: Boolean,
    val portraitBoardActive: Boolean
)

internal fun isIntegratedKeyboardSurfaceMounted(ctx: IntegratedKeyboardMountContext): Boolean {
    if (!ctx.isIntegratedDuoIme || !ctx.deckVisible) return false
    return when {
        ctx.dualScreenActive -> !ctx.dualScreenBoardActive
        ctx.isSingleScreenOverlay -> true
        ctx.isPortraitLayout -> !ctx.portraitBoardActive
        else -> true
    }
}

/**
 * Typed host-level status codes emitted by DuoShell's whiteboard upload, clipboard import,
 * file transfer, and Theater physics bridge.
 */
enum class SketchStatusCode {
    CLEARED_BACKGROUND,
    BACKGROUND_LOADED,
    NO_ACTIVE_SESSION,
    PATH_INSERTED,
    CLIPBOARD_NO_IMAGE,
    IMAGE_DECODE_FAILED,
    UPLOAD_FAILED,
    FILE_UPLOADING,
    FILE_READ_FAILED,
    FILE_NO_PERMISSION,
    FILE_TOO_LARGE,
    FILE_PICKER_UNAVAILABLE,
    THEATER_SCENE_EMPTY,
    THEATER_SCENE_APPLIED
}

@Immutable
data class SketchHostStatus(
    val code: SketchStatusCode,
    val fallbackMessage: String,
    val isError: Boolean = false,
    val seq: Long = 0L
)

@Immutable
internal data class SketchHapticSettings(
    val enabled: Boolean = true,
    val strength: Int = AppSettings.DEFAULT_HAPTIC_STRENGTH
)

internal val LocalSketchToTheaterAction = compositionLocalOf<(() -> Unit)?> { null }
internal val LocalSketchHapticSettings = compositionLocalOf { SketchHapticSettings() }
internal val LocalWhiteboardInputOwner = compositionLocalOf { WhiteboardInputOwner.BAY_STRIP }

/**
 * Maps DuoIME's [SketchColorId] tokens onto `SketchPhysicsRenderer.SketchPhysicsPalette` indices:
 * `0 = Cyan`, `1 = Coral`, `2 = Amber`, `3 = IceWhite`.
 */
fun mapDuoColorIdToPhysicsColorIdx(colorId: SketchColorId): Int = when (colorId) {
    SketchColorId.ACCENT_CYAN -> 0
    SketchColorId.ACCENT_RED -> 1
    SketchColorId.ACCENT_AMBER -> 2
    SketchColorId.INK_PRIMARY -> 3
}

/**
 * Converts DuoIME whiteboard strokes into decoupled [SketchPhysicsStrokeInput] items for
 * [buildSketchPhysicsScene], strictly filtering out transient [SketchMode.HANDWRITING] strokes.
 */
fun mapDuoStrokesToPhysicsInputs(strokes: List<DuoSketchStroke>): List<SketchPhysicsStrokeInput> = strokes
    .asSequence()
    .filter { it.originMode == SketchMode.WHITEBOARD }
    .map { stroke ->
        SketchPhysicsStrokeInput(
            points = stroke.points.map { pt -> SketchPhysicsPoint(pt.x, pt.y) },
            colorIdx = mapDuoColorIdToPhysicsColorIdx(stroke.colorId),
            isCircle = stroke.shapeKind == SketchShapeKind.CIRCLE,
            isArrow = stroke.tool == SketchTool.ARROW,
            isEraser = stroke.tool == SketchTool.ERASER || stroke.tool == SketchTool.LASSO
        )
    }
    .toList()

/**
 * Builds a Theater [SketchPhysicsScene] from a DuoIME [DuoSketchBoardState], returning `null`
 * when no drawable whiteboard strokes exist (even if a background image is loaded).
 */
fun buildPhysicsSceneFromDuoBoard(boardState: DuoSketchBoardState): SketchPhysicsScene? {
    val inputs = mapDuoStrokesToPhysicsInputs(boardState.strokes)
    if (inputs.none { !it.isEraser && it.points.size >= 2 }) return null
    val scene = buildSketchPhysicsScene(
        strokes = inputs,
        aspect = boardState.resolveExportAspect()
    )
    return scene.takeIf { it.segments.isNotEmpty() || it.orbs.isNotEmpty() }
}
