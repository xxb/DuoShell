/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private object DungeonPalette {
    val Cyan = Color(0xFF00E0FF)
    val Emerald = Color(0xFF00F59B)
    val CyberGold = Color(0xFFFFB000)
    val GoldCore = Color(0xFFFFF8E1)
    val NeonPink = Color(0xFFFF38BC)
    val Scarlet = Color(0xFFFF1E4D)
    val CorridorSlate = Color(0xFF1A2444)
}

internal fun DrawScope.drawDungeonRogueStage(
    dungeon: DungeonRogueSnapshot,
    intensity: BattleIntensity,
    phaseSec: Float,
    scratchPath: Path
) {
    if (size.width <= 1f || size.height <= 1f) return
    val w = size.width
    val h = size.height
    val groundY = h * 0.82f

    drawDungeonCorridor(w, h, groundY, dungeon, intensity)
    drawDungeonRogueHero(w, groundY, dungeon, phaseSec, scratchPath)
    drawDungeonEncounter(w, groundY, dungeon, phaseSec, scratchPath)
    drawDungeonEffects(w, h, groundY, dungeon)
}

private fun DrawScope.drawDungeonCorridor(
    w: Float,
    h: Float,
    groundY: Float,
    dungeon: DungeonRogueSnapshot,
    intensity: BattleIntensity
) {
    val gridAlpha = if (intensity == BattleIntensity.CLIMAX) 0.42f else 0.24f
    drawLine(
        color = DungeonPalette.CyberGold.copy(alpha = 0.55f),
        start = Offset(0f, groundY),
        end = Offset(w, groundY),
        strokeWidth = 1.8.dp.toPx()
    )
    drawLine(
        color = DungeonPalette.CorridorSlate.copy(alpha = 0.7f),
        start = Offset(0f, h * 0.20f),
        end = Offset(w, h * 0.20f),
        strokeWidth = 1.2.dp.toPx()
    )

    val tileSpacing = w / 6f
    val shift = dungeon.corridorScroll * tileSpacing
    for (idx in 0..7) {
        val x = idx * tileSpacing - shift
        drawLine(
            color = DungeonPalette.Cyan.copy(alpha = gridAlpha),
            start = Offset(x, groundY),
            end = Offset(x - tileSpacing * 0.28f, h),
            strokeWidth = 1.1f
        )
        if (idx % 2 == 0) {
            drawLine(
                color = DungeonPalette.CorridorSlate.copy(alpha = 0.55f),
                start = Offset(x, h * 0.20f),
                end = Offset(x, groundY),
                strokeWidth = 2.dp.toPx()
            )
        }
    }

    val floorDots = ((dungeon.depthFloor - 1) % 6) + 1
    for (i in 0 until floorDots) {
        drawCircle(
            color = DungeonPalette.Emerald.copy(alpha = 0.85f),
            radius = 2.dp.toPx(),
            center = Offset(10.dp.toPx() + i * 6.dp.toPx(), h - 6.dp.toPx())
        )
    }
}

private fun DrawScope.drawDungeonRogueHero(
    w: Float,
    groundY: Float,
    dungeon: DungeonRogueSnapshot,
    phaseSec: Float,
    scratchPath: Path
) {
    val hx = w * dungeon.rogueX
    val hy = groundY - dungeon.rogueHopY * groundY
    val heroH = (groundY * 0.34f).coerceIn(18f, 44f)

    scratchPath.reset()
    scratchPath.moveTo(hx - heroH * 0.38f, hy)
    scratchPath.lineTo(hx - heroH * 0.14f, hy - heroH * 0.88f)
    scratchPath.lineTo(hx + heroH * 0.20f, hy - heroH * 0.82f)
    scratchPath.lineTo(hx + heroH * 0.18f, hy)
    scratchPath.close()
    drawPath(path = scratchPath, color = DungeonPalette.Cyan.copy(alpha = 0.32f))
    drawPath(path = scratchPath, color = DungeonPalette.Cyan, style = Stroke(width = 1.6f))

    drawLine(
        color = DungeonPalette.GoldCore,
        start = Offset(hx - heroH * 0.02f, hy - heroH * 0.70f),
        end = Offset(hx + heroH * 0.22f, hy - heroH * 0.72f),
        strokeWidth = 2.2f,
        cap = StrokeCap.Round
    )

    val swingReach = heroH * (0.65f + dungeon.dashSlashProgress * 0.55f)
    drawLine(
        color = DungeonPalette.Emerald,
        start = Offset(hx + heroH * 0.14f, hy - heroH * 0.42f),
        end = Offset(hx + swingReach, hy - heroH * (0.58f + sin(phaseSec * 8f) * 0.08f)),
        strokeWidth = 2.6f,
        cap = StrokeCap.Round
    )

    if (dungeon.dashSlashProgress > 0.04f) {
        drawArc(
            color = DungeonPalette.Emerald.copy(alpha = 0.85f * dungeon.dashSlashProgress),
            startAngle = -55f,
            sweepAngle = 110f,
            useCenter = false,
            topLeft = Offset(hx + heroH * 0.15f, hy - heroH * 1.05f),
            size = Size(heroH * 1.15f, heroH * 0.95f),
            style = Stroke(width = 3.2f, cap = StrokeCap.Round)
        )
    }

    if (dungeon.shieldReflectProgress > 0.04f) {
        drawHexBarrier(
            Offset(hx + heroH * 0.1f, hy - heroH * 0.48f),
            heroH * 0.72f,
            dungeon.shieldReflectProgress,
            scratchPath
        )
    }
}

private fun DrawScope.drawDungeonEncounter(
    w: Float,
    groundY: Float,
    dungeon: DungeonRogueSnapshot,
    phaseSec: Float,
    scratchPath: Path
) {
    val ex = w * dungeon.encounterX
    val entitySize = (groundY * 0.32f).coerceIn(16f, 40f)
    when (dungeon.encounterKind) {
        DungeonEncounterKind.PATROL_STRIDE -> Unit
        DungeonEncounterKind.BUG_SWARM -> drawBugSwarm(ex, groundY, entitySize, phaseSec)
        DungeonEncounterKind.DAEMON_SENTINEL -> drawDaemonSentinel(ex, groundY, entitySize, phaseSec, scratchPath)
        DungeonEncounterKind.BOSS_CORE -> drawBossCore(ex, groundY, entitySize * 1.2f, phaseSec, scratchPath)
        DungeonEncounterKind.AMBUSH_ALERT -> drawAmbushDrone(ex, groundY, entitySize, phaseSec)
        DungeonEncounterKind.LOOT_CACHE -> drawLootChest(ex, groundY, entitySize, phaseSec)
    }
    if (dungeon.encounterKind != DungeonEncounterKind.PATROL_STRIDE && dungeon.encounterKind != DungeonEncounterKind.LOOT_CACHE) {
        val barW = entitySize * 1.3f
        val barX = (ex - barW * 0.5f).coerceIn(4f, w - barW - 4f)
        val barY = (groundY - entitySize * 1.45f).coerceAtLeast(24f)
        drawRect(color = DungeonPalette.CorridorSlate, topLeft = Offset(barX, barY), size = Size(barW, 3.dp.toPx()))
        drawRect(
            color = DungeonPalette.NeonPink,
            topLeft = Offset(barX, barY),
            size = Size(barW * dungeon.encounterHpRatio.coerceIn(0f, 1f), 3.dp.toPx())
        )
    }
}

private fun DrawScope.drawBugSwarm(ex: Float, groundY: Float, sizePx: Float, phaseSec: Float) {
    for (idx in 0..2) {
        val bx = ex + (idx - 1) * sizePx * 0.42f + cos(phaseSec * 7f + idx) * 4f
        val by = groundY - sizePx * (0.35f + idx * 0.18f) + sin(phaseSec * 9f + idx) * 4f
        drawCircle(color = DungeonPalette.NeonPink, radius = sizePx * 0.20f, center = Offset(bx, by))
        drawCircle(color = DungeonPalette.GoldCore, radius = 1.6f, center = Offset(bx - 2f, by))
    }
}

private fun DrawScope.drawDaemonSentinel(ex: Float, groundY: Float, sizePx: Float, phaseSec: Float, scratchPath: Path) {
    scratchPath.reset()
    scratchPath.moveTo(ex - sizePx * 0.42f, groundY)
    scratchPath.lineTo(ex - sizePx * 0.32f, groundY - sizePx * 0.95f)
    scratchPath.lineTo(ex, groundY - sizePx * 0.74f)
    scratchPath.lineTo(ex + sizePx * 0.32f, groundY - sizePx * 0.95f)
    scratchPath.lineTo(ex + sizePx * 0.42f, groundY)
    scratchPath.close()
    drawPath(path = scratchPath, color = DungeonPalette.Scarlet.copy(alpha = 0.28f))
    drawPath(path = scratchPath, color = DungeonPalette.Scarlet, style = Stroke(width = 1.7f))
    drawCircle(
        color = DungeonPalette.GoldCore,
        radius = (2.6f + sin(phaseSec * 8f) * 0.6f).coerceAtLeast(1.5f),
        center = Offset(ex - sizePx * 0.08f, groundY - sizePx * 0.56f)
    )
}

private fun DrawScope.drawBossCore(ex: Float, groundY: Float, sizePx: Float, phaseSec: Float, scratchPath: Path) {
    val cy = groundY - sizePx * 0.65f
    scratchPath.reset()
    for (i in 0 until 6) {
        val angle = i * (PI / 3.0) + phaseSec * 1.8
        val px = ex + (cos(angle) * sizePx * 0.52f).toFloat()
        val py = cy + (sin(angle) * sizePx * 0.52f).toFloat()
        if (i == 0) scratchPath.moveTo(px, py) else scratchPath.lineTo(px, py)
    }
    scratchPath.close()
    drawPath(path = scratchPath, color = DungeonPalette.CyberGold.copy(alpha = 0.26f))
    drawPath(path = scratchPath, color = DungeonPalette.NeonPink, style = Stroke(width = 2.0f))
    drawCircle(color = DungeonPalette.GoldCore, radius = sizePx * 0.18f, center = Offset(ex, cy))
}

private fun DrawScope.drawAmbushDrone(ex: Float, groundY: Float, sizePx: Float, phaseSec: Float) {
    val cy = groundY - sizePx * 0.72f + sin(phaseSec * 11f) * 3f
    drawCircle(color = DungeonPalette.Scarlet.copy(alpha = 0.45f), radius = sizePx * 0.38f, center = Offset(ex, cy))
    drawCircle(
        color = DungeonPalette.Scarlet,
        radius = sizePx * 0.38f,
        center = Offset(ex, cy),
        style = Stroke(width = 2f)
    )
    drawLine(
        color = DungeonPalette.GoldCore,
        start = Offset(ex, cy - 6f),
        end = Offset(ex, cy + 2f),
        strokeWidth = 2.2f
    )
    drawCircle(color = DungeonPalette.GoldCore, radius = 1.5f, center = Offset(ex, cy + 6f))
}

private fun DrawScope.drawLootChest(ex: Float, groundY: Float, sizePx: Float, phaseSec: Float) {
    val chestW = sizePx * 0.9f
    val chestH = sizePx * 0.6f
    val left = ex - chestW * 0.5f
    val top = groundY - chestH
    drawRect(
        color = DungeonPalette.CyberGold.copy(alpha = 0.34f),
        topLeft = Offset(left, top),
        size = Size(chestW, chestH)
    )
    drawRect(
        color = DungeonPalette.CyberGold,
        topLeft = Offset(left, top),
        size = Size(chestW, chestH),
        style = Stroke(width = 1.8f)
    )
    drawCircle(
        color = DungeonPalette.GoldCore.copy(alpha = (0.65f + 0.35f * sin(phaseSec * 7f)).coerceIn(0f, 1f)),
        radius = 3f,
        center = Offset(ex, top - 5f)
    )
}

private fun DrawScope.drawHexBarrier(center: Offset, radius: Float, alphaScale: Float, scratchPath: Path) {
    scratchPath.reset()
    for (i in 0 until 6) {
        val angle = i * (PI / 3.0)
        val px = center.x + (cos(angle) * radius).toFloat()
        val py = center.y + (sin(angle) * radius).toFloat()
        if (i == 0) scratchPath.moveTo(px, py) else scratchPath.lineTo(px, py)
    }
    scratchPath.close()
    drawPath(
        path = scratchPath,
        color = DungeonPalette.Cyan.copy(alpha = 0.85f * alphaScale),
        style = Stroke(width = 2.2f)
    )
}

private fun DrawScope.drawDungeonEffects(w: Float, h: Float, groundY: Float, dungeon: DungeonRogueSnapshot) {
    if (dungeon.lootSparkProgress > 0.04f) {
        for (i in 0..3) {
            val lift = (1f - dungeon.lootSparkProgress) * h * 0.35f
            val sx = w * (0.28f + i * 0.14f)
            drawCircle(
                color = DungeonPalette.GoldCore.copy(alpha = 0.85f * dungeon.lootSparkProgress),
                radius = 2.2f,
                center = Offset(sx, groundY - 12f - lift)
            )
        }
    }
    if (dungeon.ambushFlash > 0.04f) {
        drawRect(
            color = DungeonPalette.Scarlet.copy(alpha = 0.35f * dungeon.ambushFlash),
            topLeft = Offset(1f, 1f),
            size = Size((w - 2f).coerceAtLeast(0f), (h - 2f).coerceAtLeast(0f)),
            style = Stroke(width = 3f)
        )
    }
}
