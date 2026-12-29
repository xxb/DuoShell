/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DEFAULT_THEATER_ROTATION_SECONDS
import dev.duoshell.app.settings.TheaterMatchup
import dev.duoshell.app.settings.TheaterRotationMode
import dev.duoshell.app.settings.sanitizeTheaterRotationSeconds
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import kotlin.math.PI
import kotlin.math.sin

internal const val MAX_CLIMAX_GUARD_SEC = 8f
internal const val ROTATION_VEIL_DURATION_SEC = 0.60f
internal const val MAX_ROTATION_STEP_MS = 250L

@Immutable
data class TheaterRotationBinding(
    val mode: TheaterRotationMode = TheaterRotationMode.OFF,
    val intervalSeconds: Int = DEFAULT_THEATER_ROTATION_SECONDS,
    val onSelectMode: (TheaterRotationMode) -> Unit = {},
    val onSelectModePinned: (TheaterRotationMode, TheaterMatchup?) -> Unit = { mode, _ ->
        onSelectMode(mode)
    }
)

val LocalTheaterRotationBinding = compositionLocalOf { TheaterRotationBinding() }
internal val LocalTheaterTransitionVeil = compositionLocalOf { 0f }

/**
 * Pure-Kotlin active-only theater auto-rotation state machine.
 * Advances only when the Theater panel calls [onFrameStep] during granted vsync frames,
 * consuming zero timers or background wakeups while hidden or OLED-protected.
 */
internal class TheaterAutoRotator(
    initialMatchup: TheaterMatchup = TheaterMatchup.GUAN_YU_VS_QIN_QIONG
) {
    var currentMatchup: TheaterMatchup = initialMatchup
        private set
    private var lastConfiguredMatchup: TheaterMatchup = initialMatchup
    private var lastMode: TheaterRotationMode = TheaterRotationMode.OFF
    private var lastIntervalSeconds: Int = DEFAULT_THEATER_ROTATION_SECONDS
    private var lastJumpSeq: Long = 0L
    private var elapsedActiveSec: Float = 0f
    private var climaxGuardSec: Float = 0f
    var veilProgress: Float = 0f
        private set
    private var lastStepMs: Long? = null

    fun onActivate(nowMs: Long) {
        lastStepMs = nowMs
    }

    fun onDeactivate() {
        lastStepMs = null
        veilProgress = 0f
    }

    fun syncConfig(
        configuredMatchup: TheaterMatchup,
        mode: TheaterRotationMode,
        manualJumpSeq: Long = lastJumpSeq,
        intervalSeconds: Int = lastIntervalSeconds
    ): TheaterMatchup {
        val cleanInterval = sanitizeTheaterRotationSeconds(intervalSeconds)
        if (mode == TheaterRotationMode.OFF) {
            currentMatchup = configuredMatchup
            resetTimers()
        } else {
            syncActivePoolConfig(
                configuredMatchup = configuredMatchup,
                mode = mode,
                jumpRequested = manualJumpSeq != lastJumpSeq,
                intervalChanged = cleanInterval != lastIntervalSeconds
            )
        }
        lastConfiguredMatchup = configuredMatchup
        lastMode = mode
        lastIntervalSeconds = cleanInterval
        lastJumpSeq = manualJumpSeq
        return currentMatchup
    }

    private fun syncActivePoolConfig(
        configuredMatchup: TheaterMatchup,
        mode: TheaterRotationMode,
        jumpRequested: Boolean,
        intervalChanged: Boolean
    ) {
        val activePool = mode.pool()
        val targetFromConfig = if (configuredMatchup in activePool) configuredMatchup else activePool.first()
        if (configuredMatchup != lastConfiguredMatchup || jumpRequested) {
            if (currentMatchup != targetFromConfig) {
                currentMatchup = targetFromConfig
                veilProgress = 0.55f
            }
            resetTimers()
        } else if (mode != lastMode || intervalChanged) {
            resetTimers()
            if (currentMatchup !in activePool) {
                currentMatchup = targetFromConfig
                veilProgress = 1f
            }
        }
    }

    fun onManualAdvance(mode: TheaterRotationMode): TheaterMatchup {
        currentMatchup = mode.nextInPool(currentMatchup)
        resetTimers()
        veilProgress = 0.55f
        return currentMatchup
    }

    fun onFrameStep(
        nowMs: Long,
        mode: TheaterRotationMode,
        intervalSeconds: Int,
        isHighMoment: Boolean
    ): Pair<TheaterMatchup, Float> {
        val dtSec = resolveDeltaSec(nowMs)
        veilProgress = (veilProgress - dtSec / ROTATION_VEIL_DURATION_SEC).coerceAtLeast(0f)

        val activePool = mode.pool()
        if (mode == TheaterRotationMode.OFF || activePool.size <= 1) {
            resetTimers()
            return currentMatchup to veilProgress
        }

        val cleanInterval = sanitizeTheaterRotationSeconds(intervalSeconds)
        if (cleanInterval != lastIntervalSeconds) {
            resetTimers()
            lastIntervalSeconds = cleanInterval
        }
        val targetSec = cleanInterval.toFloat()
        elapsedActiveSec += dtSec
        if (elapsedActiveSec >= targetSec) {
            if (isHighMoment && climaxGuardSec < MAX_CLIMAX_GUARD_SEC) {
                climaxGuardSec += dtSec
            } else {
                currentMatchup = mode.nextInPool(currentMatchup)
                resetTimers()
                veilProgress = 1f
            }
        }
        return currentMatchup to veilProgress
    }

    private fun resolveDeltaSec(nowMs: Long): Float {
        val prev = lastStepMs
        lastStepMs = nowMs
        if (prev == null) return 0f
        return safeMonotonicElapsed(nowMs, prev).coerceAtMost(MAX_ROTATION_STEP_MS) / 1000f
    }

    private fun resetTimers() {
        elapsedActiveSec = 0f
        climaxGuardSec = 0f
    }
}

internal fun resolveSettingsRotationSelection(
    current: AppSettings,
    targetMode: TheaterRotationMode,
    liveDisplayedMatchup: TheaterMatchup?
): AppSettings {
    val pinnedMatchup = if (targetMode == TheaterRotationMode.OFF &&
        current.theaterRotationMode != TheaterRotationMode.OFF &&
        liveDisplayedMatchup != null
    ) {
        liveDisplayedMatchup
    } else {
        current.theaterMatchup
    }
    return current.copy(
        theaterMatchup = pinnedMatchup,
        theaterRotationMode = targetMode
    )
}

internal fun resolveSettingsHighlightedMatchup(
    settings: AppSettings,
    liveDisplayedMatchup: TheaterMatchup?
): TheaterMatchup = if (settings.theaterRotationMode != TheaterRotationMode.OFF && liveDisplayedMatchup != null) {
    liveDisplayedMatchup
} else {
    settings.theaterMatchup
}

internal fun isTheaterHighMoment(matchup: TheaterMatchup, state: BattlePublishState): Boolean {
    if (matchup.isEinkInk) return false
    val intenseTempo = state.snapshot.intensity == BattleIntensity.CLIMAX ||
        state.snapshot.intensity == BattleIntensity.FINISHER
    val dramaticFighterMoment = matchup.isArcadeFighter &&
        (state.stage.koFlashProgress > 0f || state.stage.signatureSpecial != SignatureSpecialKind.NONE)
    return intenseTempo || dramaticFighterMoment
}

internal fun resolveRotationAccentColor(mode: TheaterRotationMode): Color = when (mode) {
    TheaterRotationMode.OFF -> Color(0xFF7D93B8)
    TheaterRotationMode.ALL -> Color(0xFF00E0FF)
    TheaterRotationMode.COZY_ANIME -> Color(0xFFFF8EC7)
    TheaterRotationMode.CYBER_ARCADE -> Color(0xFF00F59B)
    TheaterRotationMode.EINK_INK -> Color(0xFFE6EDF3)
}

@Composable
internal fun RotationModeCapsuleChip(
    mode: TheaterRotationMode,
    compactOnly: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isEinkStyle: Boolean = false
) {
    val strings = LocalAppStrings.current
    val density = LocalDensity.current
    val accent = resolveRotationAccentColor(mode)
    val label = if (mode == TheaterRotationMode.OFF || compactOnly) {
        mode.compactBadge
    } else {
        strings.theaterRotationModeChipLabel(mode)
    }
    val bgAlpha = if (mode == TheaterRotationMode.OFF) 0.72f else 0.86f
    val chipColors = resolveTheaterHudChipColors(
        isEinkStyle = isEinkStyle,
        darkFill = Color(0xFF0A1022).copy(alpha = bgAlpha),
        darkBorder = accent.copy(alpha = 0.78f),
        darkText = Color(0xFFF3F8FF)
    )
    val borderWidth = if (isEinkStyle) 1.dp else 0.85.dp
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(20.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(chipColors.fill)
            .border(borderWidth, chipColors.border, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = if (mode == TheaterRotationMode.OFF || compactOnly) 5.dp else 6.dp)
    ) {
        Text(
            text = label,
            color = chipColors.text,
            fontSize = with(density) { 8.dp.toSp() },
            lineHeight = with(density) { 9.5.dp.toSp() },
            fontWeight = FontWeight.SemiBold,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            softWrap = false
        )
    }
}

internal fun DrawScope.drawTheaterTransitionVeil(veilProgress: Float, accent: Color) {
    val clamped = veilProgress.coerceIn(0f, 1f)
    if (clamped <= 0.01f || size.width <= 1f || size.height <= 1f) return
    val mistAlpha = (sin(clamped * PI).toFloat() * 0.42f).coerceIn(0f, 0.45f)
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                accent.copy(alpha = mistAlpha * 0.75f),
                Color(0xFFF7F2FF).copy(alpha = mistAlpha),
                accent.copy(alpha = mistAlpha * 0.55f)
            )
        )
    )
}
