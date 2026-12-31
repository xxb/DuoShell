/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.runtime.Immutable
import dev.duoshell.app.deck.T9SubPanel
import dev.duoshell.app.deck.T9SymbolCategory

enum class BattleIntensity {
    STANDOFF,
    SKIRMISH,
    CLIMAX,
    FINISHER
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
    THEATER_SCENE_APPLIED,
    CLIPBOARD_PNG_COPIED
}

@Immutable
data class SketchHostStatus(
    val code: SketchStatusCode,
    val fallbackMessage: String,
    val isError: Boolean = false,
    val seq: Long = 0L
)

@Immutable
data class ModifierIndicatorState(
    val fnActive: Boolean = false,
    val fnLocked: Boolean = false,
    val shiftActive: Boolean = false,
    val shiftLocked: Boolean = false,
    val ctrlActive: Boolean = false,
    val ctrlLocked: Boolean = false,
    val altActive: Boolean = false,
    val altLocked: Boolean = false,
    val superActive: Boolean = false,
    val superLocked: Boolean = false,
    val isChineseMode: Boolean = false,
    val chineseBadge: String = "全拼",
    val asciiBypassActive: Boolean = false,
    val hasChinesePreEdit: Boolean = false,
    val t9SubPanel: T9SubPanel = T9SubPanel.NONE,
    val t9SymbolCategory: T9SymbolCategory = T9SymbolCategory.COMMON,
    val isTraditionalChinese: Boolean = false
)
