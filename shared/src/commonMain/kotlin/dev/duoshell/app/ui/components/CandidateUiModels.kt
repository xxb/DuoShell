/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.runtime.Immutable
import dev.duoime.engine.lite.LiteEngineSnapshot

@Immutable
data class EnglishBubbleUiState(
    val keycapPreview: String = "",
    val shadowWord: String = "",
    val previewSeq: Long = 0L
) {
    val isVisible: Boolean
        get() = keycapPreview.isNotEmpty()
}

@Immutable
data class FingerStrikeAnchor(
    val anchorXPx: Float,
    val keyTopYPx: Float,
    val keyBottomYPx: Float,
    val strikeSeq: Long
)

@Immutable
data class DeckKeypadImeOverlayConfig(
    val imeSnapshot: LiteEngineSnapshot,
    val t9ModeActive: Boolean,
    val rowHeightWeights: List<Float> = emptyList(),
    val showExpandedGrid: Boolean = true
)
