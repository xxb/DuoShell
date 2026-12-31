/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ssh.GpuTelemetry
import dev.duoshell.app.ssh.HostTelemetrySnapshot
import dev.duoshell.app.ssh.OutOfBandExecSession
import dev.duoshell.app.ssh.formatFixedDecimal
import dev.duoshell.app.ssh.formatLoadAverage
import dev.duoshell.app.ssh.formatTelemetryPercent
import dev.duoshell.app.ssh.formatTelemetryRate
import dev.duoshell.app.ssh.formatTelemetryRateCompact
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.isPaperLike
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import kotlin.math.roundToInt

private data class TelemetryPanelRenderState(
    val snapshot: HostTelemetrySnapshot?,
    val error: String?,
    val effectiveConnState: ConnectionState,
    val headerTitle: String,
    val dotColor: androidx.compose.ui.graphics.Color,
    val isRefreshing: Boolean,
    val isGlass: Boolean,
    val showTargetToggle: Boolean,
    val targetMode: TelemetryTargetMode,
    val layoutMode: TelemetryLayoutMode,
    val narrowWidth: Boolean,
    val tightStandard: Boolean,
    val colors: TelemetryBodyColors
)

@Suppress("LongParameterList")
@Composable
fun SharedHostTelemetryPanel(
    telemetryState: HostTelemetryState,
    activeSession: OutOfBandExecSession?,
    onRefresh: () -> Unit,
    onMarkInteraction: () -> Unit,
    modifier: Modifier = Modifier,
    supportsLocalTelemetry: Boolean = false
) {
    DisposableEffect(telemetryState) {
        telemetryState.visibleInstanceCount += 1
        onDispose {
            telemetryState.visibleInstanceCount = (telemetryState.visibleInstanceCount - 1).coerceAtLeast(0)
        }
    }
    val strings = LocalAppStrings.current
    val visualTheme = LocalDeckVisualTheme.current
    val isGlass = visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS
    val tokens = themeSurfaceTokens(visualTheme)
    val activeProfile = activeSession?.hostProfileState?.collectAsState()?.value
    val sessionTitle = activeSession?.titleState?.collectAsState()?.value ?: strings.deck.sessionLocalFallback
    val connectionState = activeSession?.state?.collectAsState()?.value ?: ConnectionState.DISCONNECTED
    val requestedMode = if (supportsLocalTelemetry) telemetryState.targetMode else TelemetryTargetMode.REMOTE
    val activeTarget = resolveTelemetryActiveTarget(
        activeSessionId = activeSession?.id,
        sessionState = if (activeSession != null && supportsLocalTelemetry) connectionState else null,
        requestedMode = requestedMode
    )
    val displayKey = activeTarget.sessionKey.ifEmpty { null }
    val snapshot = telemetryState.snapshotFor(displayKey)
    val error = telemetryState.errorFor(displayKey)
    val effectiveConnState = resolveEffectiveTelemetryConnState(
        supportsLocalTelemetry = supportsLocalTelemetry,
        mode = activeTarget.mode,
        sessionState = connectionState
    )
    val colors = resolveTelemetryBodyColors(visualTheme, tokens)
    val targetTitle = resolveTelemetryPanelTargetTitle(
        connectionState = effectiveConnState,
        activeProfile = activeProfile,
        sessionTitle = sessionTitle,
        snapshotHostLabel = snapshot?.hostLabel,
        localLabel = strings.overlays.telemetryLocalTitle
    )
    BoxWithConstraints(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .liquidGlassPanel(
                visualTheme = visualTheme,
                intensity = LocalNeonGlassIntensity.current,
                cornerRadius = 8.dp,
                classicFill = if (visualTheme.isPaperLike) tokens.cardBg else CyberColors.VoidBg,
                classicBorder = tokens.border,
                glassFill = NeonGlassColors.NightDeckTop.copy(alpha = 0.84f),
                topLeftRim = NeonGlassColors.NeonCyanSoft.copy(alpha = 0.45f),
                bottomRightRim = NeonGlassColors.NeonPink.copy(alpha = 0.40f),
                topSheenAlpha = 0.08f
            )
            .padding(horizontal = 6.dp, vertical = 4.dp)
    ) {
        val layoutMode = resolveTelemetryLayoutMode(maxHeight.value)
        val narrowWidth = maxWidth < 192.dp
        val tightStandard = maxHeight < 164.dp
        val loadStr = formatLoadAverage(
            snapshot?.loadAverage,
            includeAll = !narrowWidth && layoutMode == TelemetryLayoutMode.STANDARD
        )
        TelemetryPanelContent(
            renderState = TelemetryPanelRenderState(
                snapshot = snapshot,
                error = error,
                effectiveConnState = effectiveConnState,
                headerTitle = if (snapshot?.loadAverage != null) "$targetTitle · L $loadStr" else targetTitle,
                dotColor = resolveTelemetryStatusDotColor(effectiveConnState, error, snapshot, tokens),
                isRefreshing = displayKey != null && telemetryState.refreshingSessionId == displayKey,
                isGlass = isGlass,
                showTargetToggle = supportsLocalTelemetry && activeTarget.showTargetToggle,
                targetMode = activeTarget.mode,
                layoutMode = layoutMode,
                narrowWidth = narrowWidth,
                tightStandard = tightStandard,
                colors = colors
            ),
            onRefresh = {
                onMarkInteraction()
                onRefresh()
            },
            onSelectTargetMode = { nextMode ->
                onMarkInteraction()
                telemetryState.targetMode = nextMode
            }
        )
    }
}

@Composable
private fun TelemetryPanelContent(
    renderState: TelemetryPanelRenderState,
    onRefresh: () -> Unit,
    onSelectTargetMode: (TelemetryTargetMode) -> Unit
) {
    val density = LocalDensity.current
    val snapshot = renderState.snapshot
    val error = renderState.error
    val colors = renderState.colors
    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(
                if (renderState.tightStandard || renderState.layoutMode != TelemetryLayoutMode.STANDARD) 2.dp else 4.dp
            )
        ) {
            TelemetryHeaderRow(
                model = TelemetryHeaderModel(
                    dotColor = renderState.dotColor,
                    title = renderState.headerTitle,
                    isRefreshing = renderState.isRefreshing,
                    inkPrimary = colors.inkPrimary,
                    inkSub = colors.inkSub,
                    isGlass = renderState.isGlass,
                    showTargetToggle = renderState.showTargetToggle,
                    targetMode = renderState.targetMode
                ),
                onClickRefresh = onRefresh,
                onSelectTargetMode = onSelectTargetMode
            )
            if (snapshot == null) {
                TelemetryEmptyPlaceholder(
                    effectiveConnState = renderState.effectiveConnState,
                    error = error,
                    inkSub = colors.inkSub,
                    fontSizeSp = with(density) { 9.5.dp.toSp() },
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
            } else {
                when (renderState.layoutMode) {
                    TelemetryLayoutMode.ULTRA_COMPACT -> TelemetryUltraCompactBody(snapshot, colors)
                    TelemetryLayoutMode.COMPACT ->
                        TelemetryCompactBody(snapshot, renderState.narrowWidth, colors)
                    TelemetryLayoutMode.STANDARD -> TelemetryStandardBody(
                        snapshot,
                        renderState.narrowWidth,
                        renderState.tightStandard,
                        colors,
                        Modifier.weight(1f).fillMaxWidth()
                    )
                }
            }
        }
        if (snapshot != null && error != null && renderState.layoutMode != TelemetryLayoutMode.ULTRA_COMPACT) {
            TelemetryErrorCapsule(error, renderState.isGlass, onRefresh, Modifier.align(Alignment.BottomEnd))
        }
    }
}

@Composable
private fun TelemetryUltraCompactBody(snapshot: HostTelemetrySnapshot, colors: TelemetryBodyColors) {
    val density = LocalDensity.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val model = resolveUltraCompactDisplayModel(snapshot)
    val leadColor = if (model.showBatteryLead) {
        resolveBatteryColor(snapshot.batteryPercent, colors.cpuAccent, tokens)
    } else {
        colors.cpuAccent
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = model.leadText,
            color = leadColor,
            fontSize = with(density) { 9.dp.toSp() },
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            softWrap = false
        )
        if (model.leadTempText != null && model.leadTempC != null) {
            Text(
                text = model.leadTempText,
                color = resolveTemperatureColor(model.leadTempC, colors.cpuAccent, tokens),
                fontSize = with(density) { 8.5.dp.toSp() },
                fontWeight = FontWeight.SemiBold,
                fontFamily = LocalCyberMonoFont.current,
                maxLines = 1,
                softWrap = false
            )
        }
        Text(
            text = model.summaryText,
            color = if (snapshot.gpus.isNotEmpty()) colors.inkPrimary else colors.inkSub,
            fontSize = with(density) { 8.5.dp.toSp() },
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun TelemetryCompactBody(snapshot: HostTelemetrySnapshot, narrowWidth: Boolean, colors: TelemetryBodyColors) {
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val density = LocalDensity.current
    val cpuTempLabel = resolveStandardCpuTemperatureLabel(snapshot.cpuTemperatureC)
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().height(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "CPU ${formatTelemetryPercent(snapshot.cpuPercent)}",
                color = colors.cpuAccent,
                fontSize = with(density) { 9.dp.toSp() },
                fontWeight = FontWeight.Bold,
                fontFamily = LocalCyberMonoFont.current,
                maxLines = 1,
                softWrap = false
            )
            if (cpuTempLabel != null && snapshot.cpuTemperatureC != null) {
                Text(
                    text = cpuTempLabel,
                    color = resolveTemperatureColor(snapshot.cpuTemperatureC, colors.cpuAccent, tokens),
                    fontSize = with(density) { 8.5.dp.toSp() },
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = LocalCyberMonoFont.current,
                    maxLines = 1,
                    softWrap = false
                )
            }
            TelemetrySparkline(
                TelemetrySparklineSpec(snapshot.cpuHistory, colors.cpuAccent, colors.trackColor, fixedMax = 100f),
                modifier = Modifier.weight(1f).fillMaxHeight()
            )
        }
        val mem = snapshot.memory
        TelemetryProgressRow(
            TelemetryProgressRowSpec(
                label = "MEM",
                valueText = formatUsageRatioLabel(mem?.usedBytes, mem?.totalBytes, mem?.usedPercent, narrowWidth),
                percent = mem?.usedPercent ?: 0f,
                hasData = mem != null,
                accentColor = resolveThresholdColor(mem?.usedPercent, colors.cpuAccent, tokens)
            ),
            colors = colors,
            barHeight = 3.dp
        )
        TelemetryCompactFooterRow(snapshot, narrowWidth, colors)
    }
}

@Composable
private fun TelemetryCompactFooterRow(
    snapshot: HostTelemetrySnapshot,
    narrowWidth: Boolean,
    colors: TelemetryBodyColors
) {
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val density = LocalDensity.current
    val rxStr = if (narrowWidth) {
        formatTelemetryRateCompact(snapshot.rxBytesPerSec)
    } else {
        formatTelemetryRate(snapshot.rxBytesPerSec)
    }
    val txStr = if (narrowWidth) {
        formatTelemetryRateCompact(snapshot.txBytesPerSec)
    } else {
        formatTelemetryRate(snapshot.txBytesPerSec)
    }
    val primaryGpu = snapshot.gpus.firstOrNull()
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = "↓$rxStr ↑$txStr",
            color = colors.netAccent,
            fontSize = with(density) { 8.5.dp.toSp() },
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (primaryGpu != null) {
            Text(
                text = "GPU ${formatTelemetryPercent(primaryGpu.utilizationPercent)}",
                color = colors.gpuAccent,
                fontSize = with(density) { 8.5.dp.toSp() },
                fontWeight = FontWeight.Bold,
                fontFamily = LocalCyberMonoFont.current,
                maxLines = 1,
                softWrap = false
            )
        } else {
            val trailingColor = when {
                snapshot.batteryPercent != null ->
                    resolveBatteryColor(snapshot.batteryPercent, colors.inkPrimary, tokens)
                snapshot.cpuTemperatureC == null && snapshot.batteryTemperatureC != null ->
                    resolveTemperatureColor(snapshot.batteryTemperatureC, colors.inkPrimary, tokens)
                else -> colors.inkSub
            }
            Text(
                text = resolveCompactTrailingBatteryAndDiskLabel(snapshot),
                color = trailingColor,
                fontSize = with(density) { 8.5.dp.toSp() },
                fontFamily = LocalCyberMonoFont.current,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun TelemetryStandardBody(
    snapshot: HostTelemetrySnapshot,
    narrowWidth: Boolean,
    tightStandard: Boolean,
    colors: TelemetryBodyColors,
    modifier: Modifier = Modifier
) {
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val sparkHeight = if (tightStandard) 18.dp else 24.dp
    val barHeight = if (tightStandard) 3.5.dp else 4.5.dp
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(if (tightStandard) 2.dp else 4.dp)) {
        TelemetryStandardCpuRow(snapshot, narrowWidth, sparkHeight, colors)
        TelemetryStandardNetRow(snapshot, narrowWidth, sparkHeight, colors)
        val mem = snapshot.memory
        TelemetryProgressRow(
            TelemetryProgressRowSpec(
                "MEM",
                formatUsageRatioLabel(mem?.usedBytes, mem?.totalBytes, mem?.usedPercent, narrowWidth),
                mem?.usedPercent ?: 0f,
                mem != null,
                resolveThresholdColor(mem?.usedPercent, colors.cpuAccent, tokens)
            ),
            colors,
            barHeight
        )
        val disk = snapshot.disk
        TelemetryProgressRow(
            TelemetryProgressRowSpec(
                "DSK /",
                formatUsageRatioLabel(disk?.usedBytes, disk?.totalBytes, disk?.usedPercent, narrowWidth),
                disk?.usedPercent ?: 0f,
                disk != null,
                resolveThresholdColor(disk?.usedPercent, tokens.infoAccent, tokens)
            ),
            colors,
            barHeight
        )
        val primaryGpu = snapshot.gpus.firstOrNull()
        if (primaryGpu != null) {
            TelemetryGpuRow(snapshot.gpus, primaryGpu, narrowWidth, colors, barHeight)
        } else if (snapshot.batteryPercent != null || snapshot.batteryTemperatureC != null) {
            TelemetryBatteryRow(snapshot.batteryPercent, snapshot.batteryTemperatureC, colors, barHeight)
        }
    }
}

@Composable
private fun TelemetryStandardCpuRow(
    snapshot: HostTelemetrySnapshot,
    narrowWidth: Boolean,
    sparkHeight: Dp,
    colors: TelemetryBodyColors
) {
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val density = LocalDensity.current
    val cpuTempLabel = resolveStandardCpuTemperatureLabel(snapshot.cpuTemperatureC)
    Row(
        modifier = Modifier.fillMaxWidth().height(sparkHeight),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Column(modifier = Modifier.width(if (narrowWidth) 58.dp else 72.dp), verticalArrangement = Arrangement.Center) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = "CPU",
                    color = colors.inkSub,
                    fontSize = with(density) { 8.dp.toSp() },
                    lineHeight = with(density) { 9.dp.toSp() },
                    fontFamily = LocalCyberMonoFont.current,
                    maxLines = 1
                )
                if (cpuTempLabel != null && snapshot.cpuTemperatureC != null) {
                    Text(
                        text = cpuTempLabel,
                        color = resolveTemperatureColor(snapshot.cpuTemperatureC, colors.cpuAccent, tokens),
                        fontSize = with(density) { 8.dp.toSp() },
                        lineHeight = with(density) { 9.dp.toSp() },
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = LocalCyberMonoFont.current,
                        maxLines = 1
                    )
                }
            }
            Text(
                text = formatTelemetryPercent(snapshot.cpuPercent),
                color = resolveThresholdColor(snapshot.cpuPercent, colors.cpuAccent, tokens),
                fontSize = with(density) { 10.dp.toSp() },
                lineHeight = with(density) { 11.dp.toSp() },
                fontWeight = FontWeight.Bold,
                fontFamily = LocalCyberMonoFont.current,
                maxLines = 1
            )
        }
        TelemetrySparkline(
            TelemetrySparklineSpec(snapshot.cpuHistory, colors.cpuAccent, colors.trackColor, fixedMax = 100f),
            modifier = Modifier.weight(1f).fillMaxHeight()
        )
    }
}

@Composable
private fun TelemetryStandardNetRow(
    snapshot: HostTelemetrySnapshot,
    narrowWidth: Boolean,
    sparkHeight: Dp,
    colors: TelemetryBodyColors
) {
    val density = LocalDensity.current
    val rxText = if (narrowWidth) {
        formatTelemetryRateCompact(snapshot.rxBytesPerSec)
    } else {
        formatTelemetryRate(snapshot.rxBytesPerSec)
    }
    val txText = if (narrowWidth) {
        formatTelemetryRateCompact(snapshot.txBytesPerSec)
    } else {
        formatTelemetryRate(snapshot.txBytesPerSec)
    }
    Row(
        modifier = Modifier.fillMaxWidth().height(sparkHeight),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Column(modifier = Modifier.width(if (narrowWidth) 66.dp else 94.dp), verticalArrangement = Arrangement.Center) {
            Text(
                text = "↓$rxText",
                color = colors.netAccent,
                fontSize = with(density) { 8.5.dp.toSp() },
                lineHeight = with(density) { 9.5.dp.toSp() },
                fontWeight = FontWeight.SemiBold,
                fontFamily = LocalCyberMonoFont.current,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "↑$txText",
                color = colors.inkSub,
                fontSize = with(density) { 8.5.dp.toSp() },
                lineHeight = with(density) { 9.5.dp.toSp() },
                fontFamily = LocalCyberMonoFont.current,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        TelemetrySparkline(
            TelemetrySparklineSpec(
                values = snapshot.netHistoryBytesPerSec.map { it.toFloat() },
                strokeColor = colors.netAccent,
                trackColor = colors.trackColor,
                minCeiling = 1024f
            ),
            modifier = Modifier.weight(1f).fillMaxHeight()
        )
    }
}

@Composable
private fun TelemetryBatteryRow(
    batteryPercent: Int?,
    batteryTemperatureC: Float?,
    colors: TelemetryBodyColors,
    barHeight: Dp
) {
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val label = if (batteryTemperatureC != null) "🔋 BAT · 🌡${batteryTemperatureC.roundToInt()}°C" else "🔋 BAT"
    val accent = when {
        batteryPercent != null -> resolveBatteryColor(batteryPercent, tokens.successAccent, tokens)
        batteryTemperatureC != null -> resolveTemperatureColor(batteryTemperatureC, tokens.successAccent, tokens)
        else -> tokens.successAccent
    }
    TelemetryProgressRow(
        TelemetryProgressRowSpec(
            label = label,
            valueText = batteryPercent?.let { "$it%" } ?: "—",
            percent = batteryPercent?.toFloat() ?: 0f,
            hasData = batteryPercent != null,
            accentColor = accent
        ),
        colors,
        barHeight
    )
}

@Composable
private fun TelemetryGpuRow(
    gpus: List<GpuTelemetry>,
    primary: GpuTelemetry,
    narrowWidth: Boolean,
    colors: TelemetryBodyColors,
    barHeight: Dp
) {
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val label = buildString {
        append(if (gpus.size > 1) "GPU×${gpus.size}" else "GPU")
        primary.temperatureC?.let { append(" ${it.roundToInt()}°C") }
    }
    val vramText = if (primary.memoryUsedMiB != null && primary.memoryTotalMiB != null) {
        val usedGib = primary.memoryUsedMiB / 1024.0
        val totalGib = primary.memoryTotalMiB / 1024.0
        if (narrowWidth) {
            "${formatFixedDecimal(usedGib, 1)}/${formatFixedDecimal(totalGib, 0)}G"
        } else {
            "${formatFixedDecimal(usedGib, 1)} / ${formatFixedDecimal(totalGib, 1)} GiB"
        }
    } else {
        "—"
    }
    val barPercent = primary.memoryUsedPercent ?: primary.utilizationPercent ?: 0f
    val hasBar = primary.memoryUsedPercent != null || primary.utilizationPercent != null
    TelemetryProgressRow(
        TelemetryProgressRowSpec(
            label = label,
            valueText = "${formatTelemetryPercent(primary.utilizationPercent)} · $vramText",
            percent = barPercent,
            hasData = hasBar,
            accentColor = resolveThresholdColor(primary.utilizationPercent ?: barPercent, colors.gpuAccent, tokens)
        ),
        colors,
        barHeight
    )
}
