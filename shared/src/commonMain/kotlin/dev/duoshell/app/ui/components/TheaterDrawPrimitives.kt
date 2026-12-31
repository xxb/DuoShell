/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

internal data class NeonStroke(
    val glowColor: Color,
    val coreColor: Color,
    val strokeWidth: Float,
    val alphaScale: Float
)

internal data class LightningBoltSpec(
    val start: Offset,
    val end: Offset,
    val seed: Float,
    val glowColor: Color,
    val coreColor: Color,
    val alpha: Float,
    val path: Path,
    val segments: Int = 5,
    val jitter: Float = 6f
)

internal data class SparkBurstSpec(
    val center: Offset,
    val phaseSec: Float,
    val sparkCount: Int,
    val maxRadius: Float,
    val colorA: Color,
    val colorB: Color,
    val impactPulse: Float
)

internal data class ClashVfxDrawSpec(
    val bout: BoutChoreographyFrame,
    val metrics: StageMetrics,
    val colorA: Color,
    val colorB: Color,
    val phaseSec: Float,
    val lightningPath: Path
)

internal fun computeImpactPulse(intensity: BattleIntensity, phaseSec: Float, lastBurstPhaseSec: Float): Float {
    val sinceBurst = (phaseSec - lastBurstPhaseSec).coerceAtLeast(0f)
    val manualFlash = if (sinceBurst < 0.45f) (1f - sinceBurst / 0.45f) else 0f
    return when (intensity) {
        BattleIntensity.CLIMAX -> maxOf(0.55f + 0.45f * abs(sin(phaseSec * 10f)), manualFlash)
        BattleIntensity.SKIRMISH -> maxOf(0.25f + 0.25f * abs(sin(phaseSec * 5f)), manualFlash)
        else -> manualFlash * 0.4f
    }.coerceIn(0f, 1f)
}

internal fun DrawScope.drawNeonLine(start: Offset, end: Offset, style: NeonStroke) {
    val a = style.alphaScale.coerceIn(0f, 1f)
    if (a <= 0.01f) return
    drawLine(
        color = style.glowColor.copy(alpha = 0.22f * a),
        start = start,
        end = end,
        strokeWidth = style.strokeWidth * 2.8f,
        cap = StrokeCap.Round
    )
    drawLine(
        color = style.glowColor.copy(alpha = 0.68f * a),
        start = start,
        end = end,
        strokeWidth = style.strokeWidth * 1.35f,
        cap = StrokeCap.Round
    )
    drawLine(
        color = style.coreColor.copy(alpha = 0.94f * a),
        start = start,
        end = end,
        strokeWidth = style.strokeWidth * 0.58f,
        cap = StrokeCap.Round
    )
}

internal fun DrawScope.drawNeonPath(path: Path, style: NeonStroke) {
    val a = style.alphaScale.coerceIn(0f, 1f)
    if (a <= 0.01f) return
    drawPath(
        path = path,
        color = style.glowColor.copy(alpha = 0.22f * a),
        style = Stroke(width = style.strokeWidth * 2.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    drawPath(
        path = path,
        color = style.glowColor.copy(alpha = 0.72f * a),
        style = Stroke(width = style.strokeWidth * 1.35f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    drawPath(
        path = path,
        color = style.coreColor.copy(alpha = 0.94f * a),
        style = Stroke(width = style.strokeWidth * 0.55f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

internal fun DrawScope.drawZigzagLightning(spec: LightningBoltSpec) {
    val count = spec.segments.coerceAtLeast(2)
    val dx = spec.end.x - spec.start.x
    val dy = spec.end.y - spec.start.y
    val len = hypot(dx, dy).coerceAtLeast(1f)
    val nx = -dy / len
    val ny = dx / len

    spec.path.reset()
    spec.path.moveTo(spec.start.x, spec.start.y)
    for (i in 1 until count) {
        val t = i.toFloat() / count.toFloat()
        val offsetMag = sin(spec.seed + i * 2.37f) * spec.jitter
        spec.path.lineTo(
            spec.start.x + dx * t + nx * offsetMag,
            spec.start.y + dy * t + ny * offsetMag
        )
    }
    spec.path.lineTo(spec.end.x, spec.end.y)
    drawNeonPath(spec.path, NeonStroke(spec.glowColor, spec.coreColor, 1.8f, spec.alpha))
}

internal fun DrawScope.drawClashSparks(spec: SparkBurstSpec) {
    val pulseRadius = (8f + spec.maxRadius * 0.45f) * (0.65f + 0.55f * spec.impactPulse)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.78f * spec.impactPulse),
                spec.colorA.copy(alpha = 0.45f * spec.impactPulse),
                Color.Transparent
            ),
            center = spec.center,
            radius = pulseRadius.coerceAtLeast(4f)
        ),
        radius = pulseRadius,
        center = spec.center
    )
    val waveT = (spec.phaseSec * 2.4f) % 1f
    val ringR = 6f + spec.maxRadius * waveT
    drawCircle(
        color = spec.colorB.copy(alpha = (1f - waveT) * 0.65f),
        radius = ringR,
        center = spec.center,
        style = Stroke(width = 2.2f * (1f - waveT) + 0.6f)
    )
    for (i in 0 until spec.sparkCount) {
        val baseAngle = (i * (360f / spec.sparkCount.toFloat()) + spec.phaseSec * 68f) * THEATER_DEG_TO_RAD
        val life = ((spec.phaseSec * 2.8f + i * 0.19f) % 1f)
        val rStart = 5f + spec.maxRadius * life * 0.68f
        val rEnd = rStart + 6f + (i % 3) * 3f
        val c = if (i % 2 == 0) spec.colorA else spec.colorB
        drawLine(
            color = c.copy(alpha = (1f - life).coerceIn(0f, 1f) * 0.92f),
            start = Offset(spec.center.x + cos(baseAngle) * rStart, spec.center.y + sin(baseAngle) * rStart),
            end = Offset(spec.center.x + cos(baseAngle) * rEnd, spec.center.y + sin(baseAngle) * rEnd),
            strokeWidth = 1.9f,
            cap = StrokeCap.Round
        )
    }
}

internal fun DrawScope.drawFighterMobilityFeedback(
    pose: FighterPose,
    metrics: StageMetrics,
    accent: Color,
    phaseSec: Float
) {
    if (pose.dustIntensity > 0.05f) {
        drawGroundFootworkDust(pose, metrics.groundY, accent, phaseSec)
    }
    if (pose.wallBounceSide != 0) {
        drawWallReboundRipple(pose, metrics.stageW, accent, phaseSec)
    }
}

private fun DrawScope.drawGroundFootworkDust(pose: FighterPose, groundY: Float, color: Color, phaseSec: Float) {
    val a = pose.dustIntensity.coerceIn(0f, 1f) * 0.72f
    val back = -pose.facing
    for (i in 0 until 3) {
        val frac = (i + 1) / 3f
        val len = 10f + frac * 14f * pose.dustIntensity
        val lift = 3f + frac * 9f + sin(phaseSec * 22f + i) * 1.5f
        drawLine(
            color = color.copy(alpha = a * (1.1f - frac * 0.4f)),
            start = Offset(pose.x, groundY - 1f),
            end = Offset(pose.x + back * len, groundY - lift),
            strokeWidth = 2.0f - frac * 0.6f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = Color.White.copy(alpha = a * 0.55f),
            start = Offset(pose.x, groundY - 1f),
            end = Offset(pose.x + pose.facing * (6f + i * 3f), groundY - lift * 0.55f),
            strokeWidth = 1.3f,
            cap = StrokeCap.Round
        )
    }
}

private fun DrawScope.drawWallReboundRipple(pose: FighterPose, stageW: Float, color: Color, phaseSec: Float) {
    val side = pose.wallBounceSide
    val contactY = pose.footY - 22f
    val wallX = if (side < 0) 2.5f else stageW - 2.5f
    val dir = if (side < 0) 1f else -1f
    val pulse = 0.7f + 0.3f * sin(phaseSec * 24f)
    for (ring in 0..1) {
        val r = 10f + ring * 10f
        drawArc(
            color = color.copy(alpha = (0.78f - ring * 0.28f) * pulse),
            startAngle = if (side < 0) -75f else 105f,
            sweepAngle = 150f,
            useCenter = false,
            topLeft = Offset(wallX - r, contactY - r),
            size = Size(r * 2f, r * 2f),
            style = Stroke(width = 2.4f - ring * 0.8f, cap = StrokeCap.Round)
        )
    }
    drawCircle(
        color = Color.White.copy(alpha = 0.85f * pulse),
        radius = 4f,
        center = Offset(wallX + dir * 2f, contactY)
    )
}

internal fun DrawScope.drawArcadeClashVfx(spec: ClashVfxDrawSpec) {
    val bout = spec.bout
    if (bout.clashKind == ClashVisualKind.NONE || bout.clashPower <= 0.04f) return
    val center = Offset(bout.clashX, bout.clashY)
    val power = bout.clashPower
    when (bout.clashKind) {
        ClashVisualKind.PARRY_SPARK ->
            drawClashSparks(SparkBurstSpec(center, spec.phaseSec, 8, 22f, spec.colorA, spec.colorB, power))
        ClashVisualKind.HEAVY_HIT_CROSS -> {
            drawClashSparks(SparkBurstSpec(center, spec.phaseSec, 14, 34f, spec.colorA, spec.colorB, power))
            val span = 18f + 16f * power
            drawNeonLine(
                Offset(center.x - span, center.y - span * 0.72f),
                Offset(center.x + span, center.y + span * 0.72f),
                NeonStroke(spec.colorA, Color.White, 2.6f, power)
            )
            drawNeonLine(
                Offset(center.x - span, center.y + span * 0.72f),
                Offset(center.x + span, center.y - span * 0.72f),
                NeonStroke(spec.colorB, Color.White, 2.6f, power)
            )
        }
        ClashVisualKind.LAUNCHER_PILLAR -> {
            drawClashSparks(SparkBurstSpec(center, spec.phaseSec, 12, 32f, spec.colorA, spec.colorB, power))
            drawNeonLine(
                Offset(bout.clashX, spec.metrics.groundY),
                Offset(bout.clashX, spec.metrics.minFootY - 40f),
                NeonStroke(spec.colorA, TheaterColors.GoldCore, 3.8f, power * 0.85f)
            )
            drawNeonLine(
                Offset(bout.clashX - 7f, spec.metrics.groundY - 4f),
                Offset(bout.clashX - 7f, spec.metrics.minFootY - 22f),
                NeonStroke(spec.colorB, Color.White, 1.8f, power * 0.65f)
            )
        }
        ClashVisualKind.AIR_CLASH_BURST, ClashVisualKind.SUPER_BEAM_STRUGGLE -> {
            drawClashSparks(SparkBurstSpec(center, spec.phaseSec, 18, 46f, spec.colorA, spec.colorB, power))
            val boltCount = if (bout.clashKind == ClashVisualKind.SUPER_BEAM_STRUGGLE) 5 else 3
            for (bolt in 0 until boltCount) {
                val angle = (bolt * (360f / boltCount) + spec.phaseSec * 210f) * THEATER_DEG_TO_RAD
                val endX = center.x + cos(angle) * (32f + (bolt % 2) * 14f)
                val endY = center.y + sin(angle) * (24f + (bolt % 2) * 10f)
                drawZigzagLightning(
                    LightningBoltSpec(
                        start = center,
                        end = Offset(endX, endY),
                        seed = spec.phaseSec * 16f + bolt * 3.1f,
                        glowColor = if (bolt % 2 == 0) spec.colorA else spec.colorB,
                        coreColor = TheaterColors.GoldCore,
                        alpha = 0.90f * power,
                        path = spec.lightningPath
                    )
                )
            }
        }
        ClashVisualKind.GROUND_SLAM_WAVE -> {
            val slamCenter = Offset(bout.clashX.coerceIn(18f, spec.metrics.stageW - 18f), spec.metrics.groundY - 2f)
            val waveW = 28f + 42f * (1f - power * 0.5f)
            drawOval(
                color = spec.colorB.copy(alpha = 0.72f * power),
                topLeft = Offset(slamCenter.x - waveW, spec.metrics.groundY - 7f),
                size = Size(waveW * 2f, 10f),
                style = Stroke(width = 2.4f)
            )
            drawClashSparks(SparkBurstSpec(slamCenter, spec.phaseSec, 12, 30f, spec.colorB, Color.White, power))
        }
        ClashVisualKind.NONE -> Unit
    }
}
