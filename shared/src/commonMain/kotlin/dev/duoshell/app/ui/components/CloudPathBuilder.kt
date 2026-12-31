/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation

fun unionIntoCloud(target: Path, part: Path, scratch: Path) {
    if (scratch.op(target, part, PathOperation.Union) && !scratch.isEmpty) {
        target.reset()
        target.addPath(scratch)
    } else {
        target.addPath(part)
    }
}

/**
 * Constructs a single unified outer contour for an asymmetric, multi-puff comic speech cloud
 * with a curved pointer tail aimed at [CloudPathSpec.tailTipX].
 */
fun buildLivelyCloudPath(buffers: CloudPathBuffers, spec: CloudPathSpec) {
    val safeTailH = spec.tailHeight.coerceIn(0f, spec.height * 0.35f)
    val bodyTop = if (spec.tailPointsUp) safeTailH else 0f
    val bodyBottom = if (spec.tailPointsUp) spec.height else (spec.height - safeTailH).coerceAtLeast(1f)
    val bodyH = (bodyBottom - bodyTop).coerceAtLeast(1f)
    val cornerR = bodyH * 0.38f

    buffers.outPath.reset()
    // Safe interior capsule guaranteeing full text clearance inside scalloped valleys
    buffers.outPath.addRoundRect(
        RoundRect(
            rect = Rect(
                left = spec.width * 0.05f,
                top = bodyTop + bodyH * 0.14f,
                right = spec.width * 0.95f,
                bottom = bodyBottom - bodyH * 0.05f
            ),
            cornerRadius = CornerRadius(cornerR, cornerR)
        )
    )

    // Plush asymmetric left & right cheeks
    addCloudPuffOval(buffers, 0f, bodyTop + bodyH * 0.17f, spec.width * 0.31f, bodyBottom - bodyH * 0.02f)
    addCloudPuffOval(
        buffers,
        spec.width * 0.69f,
        bodyTop + bodyH * 0.12f,
        spec.width,
        bodyBottom - bodyH * 0.02f
    )

    // Staggered 3-dome comic cloud crown (tall hero left-center, medium valley dip, perky right puff)
    addCloudPuffOval(buffers, spec.width * 0.10f, bodyTop, spec.width * 0.54f, bodyBottom - bodyH * 0.08f)
    addCloudPuffOval(
        buffers,
        spec.width * 0.42f,
        bodyTop + bodyH * 0.08f,
        spec.width * 0.80f,
        bodyBottom - bodyH * 0.07f
    )
    addCloudPuffOval(
        buffers,
        spec.width * 0.66f,
        bodyTop + bodyH * 0.03f,
        spec.width * 0.95f,
        bodyBottom - bodyH * 0.11f
    )

    // Soft twin belly lobes
    addCloudPuffOval(buffers, spec.width * 0.11f, bodyTop + bodyH * 0.28f, spec.width * 0.53f, bodyBottom)
    addCloudPuffOval(buffers, spec.width * 0.45f, bodyTop + bodyH * 0.26f, spec.width * 0.89f, bodyBottom)

    appendCloudTailPath(
        buffers = buffers,
        spec = spec,
        bodyTop = bodyTop,
        bodyBottom = bodyBottom,
        safeTailH = safeTailH
    )
}

private fun addCloudPuffOval(buffers: CloudPathBuffers, left: Float, top: Float, right: Float, bottom: Float) {
    if (right <= left + 1f || bottom <= top + 1f) return
    buffers.partPath.reset()
    buffers.partPath.addOval(Rect(left, top, right, bottom))
    unionIntoCloud(buffers.outPath, buffers.partPath, buffers.scratchPath)
}

private fun appendCloudTailPath(
    buffers: CloudPathBuffers,
    spec: CloudPathSpec,
    bodyTop: Float,
    bodyBottom: Float,
    safeTailH: Float
) {
    val bodyH = (bodyBottom - bodyTop).coerceAtLeast(1f)
    val clampedHalfBase = spec.tailHalfBase.coerceAtMost(spec.width * 0.18f)
    val leftBaseX = (spec.tailBaseX - clampedHalfBase).coerceAtLeast(4f)
    val rightBaseX = (spec.tailBaseX + clampedHalfBase).coerceAtMost(spec.width - 4f)
    val clampedTipX = spec.tailTipX.coerceIn(4f, (spec.width - 4f).coerceAtLeast(4f))
    val safeOverlap = spec.tailOverlap.coerceAtMost(bodyH * 0.45f)

    val baseY = if (spec.tailPointsUp) bodyTop + safeOverlap else bodyBottom - safeOverlap
    val tipY = if (spec.tailPointsUp) 0f else spec.height
    val ctrlY = if (spec.tailPointsUp) bodyTop - safeTailH * 0.28f else bodyBottom + safeTailH * 0.28f
    val leftCtrlX = leftBaseX + (clampedTipX - leftBaseX) * 0.58f + clampedHalfBase * 0.18f
    val rightCtrlX = rightBaseX + (clampedTipX - rightBaseX) * 0.58f - clampedHalfBase * 0.18f

    buffers.partPath.reset()
    buffers.partPath.moveTo(leftBaseX, baseY)
    buffers.partPath.quadraticTo(leftCtrlX, ctrlY, clampedTipX, tipY)
    buffers.partPath.quadraticTo(rightCtrlX, ctrlY, rightBaseX, baseY)
    buffers.partPath.close()
    unionIntoCloud(buffers.outPath, buffers.partPath, buffers.scratchPath)
}
