/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ssh.HostTelemetrySnapshot
import dev.duoshell.app.ssh.TelemetrySource
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.DeckSurfaceTokens
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.themeSurfaceTokens

internal fun resolveTelemetryStatusDotColor(
    effectiveConnState: ConnectionState,
    error: String?,
    snapshot: HostTelemetrySnapshot?,
    tokens: DeckSurfaceTokens
): Color = when {
    effectiveConnState == ConnectionState.CONNECTING -> tokens.warningAccent
    effectiveConnState == ConnectionState.DISCONNECTED || effectiveConnState == ConnectionState.ERROR ->
        tokens.dangerAccent
    error != null -> tokens.warningAccent
    snapshot != null && snapshot.source == TelemetrySource.LOCAL_SANDBOX -> tokens.infoAccent
    snapshot != null -> tokens.successAccent
    else -> tokens.warningAccent
}

@Composable
internal fun TelemetryEmptyPlaceholder(
    effectiveConnState: ConnectionState,
    error: String?,
    inkSub: Color,
    fontSizeSp: TextUnit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        val placeholder = when {
            error != null -> if (effectiveConnState == ConnectionState.CONNECTED) "⚠ $error" else "○ $error"
            effectiveConnState == ConnectionState.CONNECTING -> "⏳ ${strings.overlays.telemetryConnectingSsh}"
            else -> strings.overlays.telemetryCollecting
        }
        Text(
            text = placeholder,
            color = inkSub,
            fontSize = fontSizeSp,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun TelemetryHeaderRow(
    model: TelemetryHeaderModel,
    onClickRefresh: () -> Unit,
    onSelectTargetMode: (TelemetryTargetMode) -> Unit
) {
    val density = LocalDensity.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val btnBg = if (model.isGlass) NeonGlassColors.GlassUtilityBase.copy(alpha = 0.72f) else tokens.keyFn
    val btnBorder = if (model.isGlass) NeonGlassColors.NeonCyanSoft.copy(alpha = 0.35f) else tokens.border
    Row(
        modifier = Modifier.fillMaxWidth().height(18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(model.dotColor))
        Text(
            text = model.title,
            color = model.inkPrimary,
            fontSize = with(density) { 9.5.dp.toSp() },
            lineHeight = with(density) { 11.dp.toSp() },
            fontWeight = FontWeight.SemiBold,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (model.showTargetToggle) {
            TelemetryTargetTogglePill(
                selectedMode = model.targetMode,
                style = TelemetryTogglePillStyle(model.isGlass, btnBg, btnBorder, model.inkSub),
                onSelectMode = onSelectTargetMode
            )
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .height(18.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(btnBg)
                .border(0.7.dp, btnBorder, RoundedCornerShape(5.dp))
                .clickable(onClick = onClickRefresh)
                .padding(horizontal = 5.dp)
        ) {
            Text(
                text = if (model.isRefreshing) "⏳" else "↻",
                color = if (model.isRefreshing) tokens.warningAccent else model.inkSub,
                fontSize = with(density) { 9.5.dp.toSp() },
                lineHeight = with(density) { 11.dp.toSp() },
                fontFamily = LocalCyberMonoFont.current,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun TelemetryTargetTogglePill(
    selectedMode: TelemetryTargetMode,
    style: TelemetryTogglePillStyle,
    onSelectMode: (TelemetryTargetMode) -> Unit
) {
    val strings = LocalAppStrings.current
    val density = LocalDensity.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val activeBg = if (style.isGlass) NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.85f) else tokens.selectedBg
    val activeFg = if (style.isGlass) NeonGlassColors.ActiveCyanInk else tokens.selectedText
    Row(
        modifier = Modifier
            .height(18.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(style.btnBg)
            .border(0.7.dp, style.btnBorder, RoundedCornerShape(5.dp)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val options = listOf(
            TelemetryTargetMode.REMOTE to strings.overlays.telemetryTargetRemote,
            TelemetryTargetMode.LOCAL_ANDROID to strings.overlays.telemetryTargetLocal
        )
        for ((mode, label) in options) {
            val active = selectedMode == mode
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxHeight()
                    .background(if (active) activeBg else Color.Transparent)
                    .clickable { onSelectMode(mode) }
                    .padding(horizontal = 4.dp)
            ) {
                Text(
                    text = label,
                    color = if (active) activeFg else style.inkSub,
                    fontSize = with(density) { 8.5.dp.toSp() },
                    lineHeight = with(density) { 10.dp.toSp() },
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    fontFamily = LocalCyberMonoFont.current,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

internal data class TelemetryProgressRowSpec(
    val label: String,
    val valueText: String,
    val percent: Float,
    val hasData: Boolean,
    val accentColor: Color
)

@Composable
internal fun TelemetryProgressRow(spec: TelemetryProgressRowSpec, colors: TelemetryBodyColors, barHeight: Dp) {
    val density = LocalDensity.current
    val fraction = if (spec.hasData && spec.percent.isFinite()) (spec.percent / 100f).coerceIn(0f, 1f) else 0f
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = spec.label,
                color = colors.inkSub,
                fontSize = with(density) { 8.5.dp.toSp() },
                lineHeight = with(density) { 10.dp.toSp() },
                fontWeight = FontWeight.Medium,
                fontFamily = LocalCyberMonoFont.current,
                maxLines = 1,
                softWrap = false
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = spec.valueText,
                color = if (spec.hasData) colors.inkPrimary else colors.inkSub,
                fontSize = with(density) { 8.5.dp.toSp() },
                lineHeight = with(density) { 10.dp.toSp() },
                fontFamily = LocalCyberMonoFont.current,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(barHeight)
                .clip(RoundedCornerShape(999.dp))
                .background(colors.trackColor)
        ) {
            if (fraction > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(999.dp))
                        .background(spec.accentColor)
                )
            }
        }
    }
}

internal data class TelemetrySparklineSpec(
    val values: List<Float>,
    val strokeColor: Color,
    val trackColor: Color,
    val minCeiling: Float = 1f,
    val fixedMax: Float? = null
)

@Composable
internal fun TelemetrySparkline(spec: TelemetrySparklineSpec, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(spec.trackColor.copy(alpha = 0.55f))
            .padding(horizontal = 3.dp, vertical = 2.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val baselineY = size.height * 0.92f
            drawLine(
                color = spec.strokeColor.copy(alpha = 0.20f),
                start = Offset(0f, baselineY),
                end = Offset(size.width, baselineY),
                strokeWidth = 1f
            )
            val pts = computeSparklinePoints(spec.values, size.width, size.height, spec.minCeiling, spec.fixedMax)
            if (pts.isEmpty()) return@Canvas
            if (pts.size == 1) {
                drawCircle(color = spec.strokeColor, radius = 2.6f, center = pts.first())
                return@Canvas
            }
            val strokePath = Path().apply {
                moveTo(pts.first().x, pts.first().y)
                for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
            }
            val fillPath = Path().apply {
                moveTo(pts.first().x, baselineY)
                for (p in pts) lineTo(p.x, p.y)
                lineTo(pts.last().x, baselineY)
                close()
            }
            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    listOf(spec.strokeColor.copy(alpha = 0.30f), spec.strokeColor.copy(alpha = 0.02f))
                )
            )
            drawPath(
                path = strokePath,
                color = spec.strokeColor,
                style = Stroke(width = 2.0f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            val tail = pts.last()
            drawCircle(color = spec.strokeColor.copy(alpha = 0.36f), radius = 4.2f, center = tail)
            drawCircle(color = spec.strokeColor, radius = 2.2f, center = tail)
        }
    }
}

@Composable
internal fun TelemetryErrorCapsule(
    message: String,
    isGlass: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val bg = when {
        isGlass -> NeonGlassColors.GlassOverlay.copy(alpha = 0.88f)
        tokens.isLight -> tokens.warningBg
        else -> CyberColors.DangerRedDim.copy(alpha = 0.90f)
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .border(0.8.dp, tokens.warningAccent.copy(alpha = 0.85f), RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = "⚠ $message",
            color = tokens.warningAccent,
            fontSize = with(density) { 8.5.dp.toSp() },
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

internal fun resolveThresholdColor(percent: Float?, normalColor: Color, tokens: DeckSurfaceTokens): Color = when {
    percent == null || !percent.isFinite() -> normalColor
    percent >= 88f -> tokens.dangerAccent
    percent >= 72f -> tokens.warningAccent
    else -> normalColor
}

fun resolveTemperatureColor(tempC: Float?, normalColor: Color, tokens: DeckSurfaceTokens): Color = when {
    tempC == null || !tempC.isFinite() -> normalColor
    tempC >= 85f -> tokens.dangerAccent
    tempC >= 72f -> tokens.warningAccent
    else -> normalColor
}

fun resolveBatteryColor(percent: Int?, normalColor: Color, tokens: DeckSurfaceTokens): Color = when {
    percent == null -> normalColor
    percent <= 15 -> tokens.dangerAccent
    percent <= 25 -> tokens.warningAccent
    else -> normalColor
}
