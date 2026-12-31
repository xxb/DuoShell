/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import dev.duoime.engine.lite.LiteCandidate
import dev.duoime.engine.lite.LiteEngineSnapshot

data class CloudActivityKey(
    val imeSnapshot: LiteEngineSnapshot,
    val strikeSeq: Long,
    val cloudInteractionSeq: Long
)

data class FingerCloudPlacement(
    val leftPx: Int,
    val topPx: Int,
    val tailTipLocalXPx: Float,
    val tailBaseCenterLocalXPx: Float,
    val tailPointsUp: Boolean
)

data class EmergenceCloudPlacement(
    val leftPx: Int,
    val topPx: Int,
    val tailTipLocalXPx: Float,
    val tailBaseCenterLocalXPx: Float,
    val tailPointsUp: Boolean,
    val overlapsKeypad: Boolean
)

data class CandidateBarLayoutMetrics(
    val rowHeightDp: Float,
    val rowGapDp: Float,
    val sectionGapDp: Float,
    val cardVerticalPaddingDp: Float,
    val headerHeightDp: Float,
    val t9ChipHeightDp: Float,
    val typographyScale: Float,
    val estimatedTotalHeightDp: Float
)

data class CandidateCellSlot(
    val slot: Int,
    val badge: String,
    val globalIndex: Int?,
    val candidate: LiteCandidate?,
    val isPagePrimary: Boolean,
    val widthWeight: Float
)

class CloudFrameGeometry {
    var placement: EmergenceCloudPlacement = EmergenceCloudPlacement(
        leftPx = 0,
        topPx = 0,
        tailTipLocalXPx = 0f,
        tailBaseCenterLocalXPx = 0f,
        tailPointsUp = false,
        overlapsKeypad = true
    )
}

class CloudPathBuffers {
    val outPath: Path = Path()
    val partPath: Path = Path()
    val scratchPath: Path = Path()
}

data class CloudPathSpec(
    val width: Float,
    val height: Float,
    val tailHeight: Float,
    val tailTipX: Float,
    val tailBaseX: Float,
    val tailHalfBase: Float,
    val tailOverlap: Float,
    val tailPointsUp: Boolean
)

/**
 * Pure zero-pointer-node horizontal viewport matching `Modifier.horizontalScroll(scrollState)` layout
 * constraints (`maxWidth = Constraints.Infinity`) to the pixel while contributing 0 hit-test nodes
 * during finger-emergence over the keypad.
 */
fun Modifier.passiveHorizontalScrollLayout(scrollState: ScrollState): Modifier = this
    .clipToBounds()
    .layout { measurable, constraints ->
        val placeable = measurable.measure(constraints.copy(maxWidth = Constraints.Infinity))
        val width = placeable.width.coerceAtMost(constraints.maxWidth)
        val maxScroll = (placeable.width - width).coerceAtLeast(0)
        val scrollX = scrollState.value.coerceIn(0, maxScroll)
        layout(width, placeable.height) {
            placeable.placeRelative(-scrollX, 0)
        }
    }
