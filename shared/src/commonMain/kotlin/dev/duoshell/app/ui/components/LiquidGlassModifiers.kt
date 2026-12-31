/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.ParchmentColors
import dev.duoshell.app.ui.theme.isEink
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Renders the deck panel backdrop:
 * - [DeckVisualTheme.CLASSIC_CHARCOAL]: flat restrained charcoal (`CyberColors.DeckBg`).
 * - [DeckVisualTheme.PAPER_PARCHMENT]: serene warm book-paper matte surface.
 * - [DeckVisualTheme.EINK_MONOCHROME]: pure crisp white (`#FFFFFF`).
 * - [DeckVisualTheme.NEON_LIQUID_GLASS]: deep night obsidian-violet gradient with soft, flowing
 *   Neon Cyan, Electric Violet, and Synthwave Pink ambient aurora blooms.
 */
fun Modifier.deckAuroraBackdrop(
    visualTheme: DeckVisualTheme,
    intensity: Float,
    auroraPhaseRad: Float = 0.65f,
    auroraEnergy: Float = 0f,
    mirrorHorizontally: Boolean = false
): Modifier = this.drawWithCache {
    when (visualTheme) {
        DeckVisualTheme.CLASSIC_CHARCOAL -> {
            onDrawBehind {
                drawRect(color = CyberColors.DeckBg)
            }
        }
        DeckVisualTheme.EINK_MONOCHROME -> {
            onDrawBehind {
                drawRect(color = EinkMonochromeColors.PureWhite)
            }
        }
        DeckVisualTheme.PAPER_PARCHMENT -> {
            val h = max(size.height, 1f)
            val paperBrush = Brush.verticalGradient(
                colors = listOf(
                    ParchmentColors.PanelBg,
                    lerp(ParchmentColors.PanelBg, ParchmentColors.VoidBg, 0.55f)
                ),
                startY = 0f,
                endY = h
            )
            onDrawBehind {
                drawRect(brush = paperBrush)
            }
        }
        DeckVisualTheme.NEON_LIQUID_GLASS -> {
            val k = AppSettings.sanitizeNeonGlassIntensity(intensity)
            val w = max(size.width, 1f)
            val h = max(size.height, 1f)
            val baseBrush = Brush.verticalGradient(
                colors = listOf(
                    NeonGlassColors.NightDeckTop,
                    NeonGlassColors.NightDeckMid,
                    NeonGlassColors.NightDeckBottom
                ),
                startY = 0f,
                endY = h
            )
            val boost = 1f + auroraEnergy.coerceIn(0f, 1f) * 0.28f
            val dir = if (mirrorHorizontally) -1f else 1f
            val dx1 = cos(auroraPhaseRad) * w * 0.14f * dir
            val dy1 = sin(auroraPhaseRad * 0.85f) * h * 0.06f
            val dx2 = sin(auroraPhaseRad * 1.1f + 1.1f) * w * 0.16f * dir
            val dy2 = cos(auroraPhaseRad * 0.9f + 0.6f) * h * 0.07f
            val dx3 = cos(auroraPhaseRad * 0.75f + 2.3f) * w * 0.12f * dir

            val cyanCenter = Offset(
                x = (if (mirrorHorizontally) w * 0.30f else w * 0.70f) + dx1,
                y = h * 0.24f + dy1
            )
            val pinkCenter = Offset(
                x = (if (mirrorHorizontally) w * 0.64f else w * 0.36f) + dx2,
                y = h * 0.66f + dy2
            )
            val violetCenter = Offset(
                x = w * 0.52f + dx3,
                y = h * 0.86f - dy1 * 0.6f
            )

            val cyanBloom = Brush.radialGradient(
                colors = listOf(
                    NeonGlassColors.NeonCyan.copy(alpha = (0.20f * k * boost).coerceAtMost(0.34f)),
                    NeonGlassColors.NeonCyan.copy(alpha = (0.07f * k * boost).coerceAtMost(0.14f)),
                    Color.Transparent
                ),
                center = cyanCenter,
                radius = max(w, h) * 0.64f
            )
            val pinkBloom = Brush.radialGradient(
                colors = listOf(
                    NeonGlassColors.NeonPink.copy(alpha = (0.23f * k * boost).coerceAtMost(0.38f)),
                    NeonGlassColors.NeonViolet.copy(alpha = (0.12f * k * boost).coerceAtMost(0.22f)),
                    Color.Transparent
                ),
                center = pinkCenter,
                radius = max(w, h) * 0.68f
            )
            val violetBloom = Brush.radialGradient(
                colors = listOf(
                    NeonGlassColors.NeonViolet.copy(alpha = (0.20f * k * boost).coerceAtMost(0.32f)),
                    NeonGlassColors.NeonCyan.copy(alpha = (0.06f * k * boost).coerceAtMost(0.12f)),
                    Color.Transparent
                ),
                center = violetCenter,
                radius = max(w, h) * 0.60f
            )

            onDrawBehind {
                drawRect(brush = baseBrush)
                drawRect(brush = cyanBloom)
                drawRect(brush = pinkBloom)
                drawRect(brush = violetBloom)
            }
        }
    }
}

/**
 * Multi-layer Liquid Glass surface modifier for UI controls, toolbar pills, session tabs,
 * trackpad strip, floating candidate bar, and modal dialogs.
 */
@Suppress("LongParameterList", "LongMethod")
fun Modifier.liquidGlassPanel(
    visualTheme: DeckVisualTheme,
    intensity: Float,
    cornerRadius: Dp,
    classicFill: Color,
    classicBorder: Color,
    glassFill: Color,
    topLeftRim: Color,
    bottomRightRim: Color,
    topSheenAlpha: Float = 0.13f,
    ambientAuroraOverlay: Boolean = false,
    strokeWidthDp: Dp = 1.dp
): Modifier = this.drawWithCache {
    val radiusPx = cornerRadius.toPx()
    val strokePx = strokeWidthDp.toPx().coerceAtLeast(1f)
    val corner = CornerRadius(radiusPx, radiusPx)

    if (visualTheme != DeckVisualTheme.NEON_LIQUID_GLASS) {
        val effectiveStroke = if (visualTheme.isEink) max(strokePx, 1.35.dp.toPx()) else strokePx
        onDrawBehind {
            drawRoundRect(color = classicFill, cornerRadius = corner)
            if (classicBorder.alpha > 0.005f) {
                drawRoundRect(
                    color = classicBorder,
                    cornerRadius = corner,
                    style = Stroke(width = effectiveStroke)
                )
            }
        }
    } else {
        val k = AppSettings.sanitizeNeonGlassIntensity(intensity)
        val w = max(size.width, 1f)
        val h = max(size.height, 1f)
        val sheenHeight = (h * 0.50f).coerceAtLeast(1f)
        val sheenBrush = Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = (topSheenAlpha * (0.65f + 0.35f * k)).coerceIn(0f, 0.38f)),
                Color.White.copy(alpha = (topSheenAlpha * 0.16f).coerceIn(0f, 0.10f)),
                Color.Transparent
            ),
            startY = 0f,
            endY = sheenHeight
        )
        val midRim = lerp(topLeftRim, bottomRightRim, 0.5f)
        val rimBrush = Brush.linearGradient(
            colors = listOf(topLeftRim, midRim, bottomRightRim),
            start = Offset.Zero,
            end = Offset(w, h)
        )
        val innerGlowBrush = Brush.linearGradient(
            colors = listOf(
                topLeftRim.copy(alpha = (topLeftRim.alpha * 0.22f * k).coerceIn(0f, 0.24f)),
                bottomRightRim.copy(alpha = (bottomRightRim.alpha * 0.22f * k).coerceIn(0f, 0.24f))
            ),
            start = Offset.Zero,
            end = Offset(w, h)
        )
        val auroraCyan = if (ambientAuroraOverlay) {
            Brush.radialGradient(
                colors = listOf(NeonGlassColors.NeonCyan.copy(alpha = 0.14f * k), Color.Transparent),
                center = Offset(w * 0.16f, h * 0.18f),
                radius = max(w, h) * 0.65f
            )
        } else {
            null
        }
        val auroraPink = if (ambientAuroraOverlay) {
            Brush.radialGradient(
                colors = listOf(
                    NeonGlassColors.NeonPink.copy(alpha = 0.16f * k),
                    NeonGlassColors.NeonViolet.copy(alpha = 0.07f * k),
                    Color.Transparent
                ),
                center = Offset(w * 0.86f, h * 0.84f),
                radius = max(w, h) * 0.70f
            )
        } else {
            null
        }
        val catchlightInset = (radiusPx * 0.78f).coerceAtMost(w * 0.35f)
        val catchlightAlpha = (topSheenAlpha * 1.55f * (0.6f + 0.4f * k)).coerceIn(0f, 0.52f)

        onDrawBehind {
            drawRoundRect(color = glassFill, cornerRadius = corner)
            if (auroraCyan != null) drawRoundRect(brush = auroraCyan, cornerRadius = corner)
            if (auroraPink != null) drawRoundRect(brush = auroraPink, cornerRadius = corner)
            if (topSheenAlpha > 0.005f) {
                drawRoundRect(
                    brush = sheenBrush,
                    topLeft = Offset(1f, 1f),
                    size = Size((w - 2f).coerceAtLeast(1f), sheenHeight),
                    cornerRadius = CornerRadius((radiusPx - 1f).coerceAtLeast(1f))
                )
                if (w > catchlightInset * 2f + 4f) {
                    drawLine(
                        color = Color.White.copy(alpha = catchlightAlpha),
                        start = Offset(catchlightInset, 1.2f),
                        end = Offset(w - catchlightInset, 1.2f),
                        strokeWidth = 1.1f
                    )
                }
            }
            val innerStroke = strokePx * 1.85f
            if (w > innerStroke * 2f + 2f && h > innerStroke * 2f + 2f) {
                drawRoundRect(
                    brush = innerGlowBrush,
                    topLeft = Offset(innerStroke * 0.5f, innerStroke * 0.5f),
                    size = Size(w - innerStroke, h - innerStroke),
                    cornerRadius = CornerRadius((radiusPx - innerStroke * 0.35f).coerceAtLeast(1f)),
                    style = Stroke(width = innerStroke)
                )
            }
            drawRoundRect(
                brush = rimBrush,
                topLeft = Offset(strokePx * 0.5f, strokePx * 0.5f),
                size = Size((w - strokePx).coerceAtLeast(1f), (h - strokePx).coerceAtLeast(1f)),
                cornerRadius = corner,
                style = Stroke(width = strokePx)
            )
        }
    }
}
