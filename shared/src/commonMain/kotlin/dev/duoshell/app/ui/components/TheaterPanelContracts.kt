/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import dev.duoshell.app.feedback.DeckKeyFeedbackPort
import dev.duoshell.app.platform.MonotonicClock
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.IdleProtectionStage
import dev.duoshell.app.settings.TheaterMatchup
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.terminal.TerminalEmulator
import kotlin.math.PI

internal const val THEATER_DEG_TO_RAD = (PI / 180.0).toFloat()

internal object TheaterColors {
    val Emerald = Color(0xFF00F59B)
    val EmeraldCore = Color(0xFFD8FFF2)
    val Cyan = Color(0xFF00E0FF)
    val CyberGold = Color(0xFFFFB000)
    val SolarAmber = Color(0xFFFFD54F)
    val GoldCore = Color(0xFFFFF8E1)
    val NeonPink = Color(0xFFFF38BC)
    val NeonPinkSoft = Color(0xFFFF80D5)
    val KryptonBlue = Color(0xFF19A8FF)
    val KryptonCore = Color(0xFFD9F5FF)
    val Scarlet = Color(0xFFFF1E4D)
    val ScarletBright = Color(0xFFFF6B81)
    val LaserCore = Color(0xFFFFEDF2)
    val ArenaVoidTop = Color(0xFF070814)
    val ArenaVoidBottom = Color(0xFF0E1328)
}

enum class TheaterViewportTier {
    TINY_FALLBACK,
    COMPACT_BANNER,
    FULL_STAGE
}

fun resolveTheaterViewportTier(maxWidthDp: Float, maxHeightDp: Float): TheaterViewportTier {
    if (!maxWidthDp.isFinite() || !maxHeightDp.isFinite()) {
        return TheaterViewportTier.TINY_FALLBACK
    }
    return when {
        maxWidthDp < 68f || maxHeightDp < 40f -> TheaterViewportTier.TINY_FALLBACK
        maxHeightDp < 76f -> TheaterViewportTier.COMPACT_BANNER
        else -> TheaterViewportTier.FULL_STAGE
    }
}

fun theaterIntensityLabel(intensity: BattleIntensity): String = when (intensity) {
    BattleIntensity.STANDOFF -> "STANDOFF"
    BattleIntensity.SKIRMISH -> "SKIRMISH"
    BattleIntensity.CLIMAX -> "CLIMAX"
    BattleIntensity.FINISHER -> "FINISHER"
}

fun theaterIntensityAccent(intensity: BattleIntensity): Color = when (intensity) {
    BattleIntensity.STANDOFF -> TheaterColors.Cyan
    BattleIntensity.SKIRMISH -> TheaterColors.CyberGold
    BattleIntensity.CLIMAX -> TheaterColors.NeonPink
    BattleIntensity.FINISHER -> TheaterColors.Emerald
}

internal data class TheaterPaletteColors(
    val accent: Color,
    val leftTint: Color,
    val rightTint: Color
)

internal val THEATER_PALETTE_COLORS: Map<TheaterMatchup, TheaterPaletteColors> = mapOf(
    TheaterMatchup.GUAN_YU_VS_QIN_QIONG to TheaterPaletteColors(
        accent = TheaterColors.Emerald,
        leftTint = TheaterColors.Emerald,
        rightTint = TheaterColors.CyberGold
    ),
    TheaterMatchup.WUKONG_VS_SUPERMAN to TheaterPaletteColors(
        accent = TheaterColors.NeonPink,
        leftTint = TheaterColors.CyberGold,
        rightTint = TheaterColors.Scarlet
    ),
    TheaterMatchup.CYBER_DUNGEON_ROGUE to TheaterPaletteColors(
        accent = TheaterColors.CyberGold,
        leftTint = TheaterColors.Emerald,
        rightTint = TheaterColors.Scarlet
    ),
    TheaterMatchup.NEON_PACHINKO_REACTOR to TheaterPaletteColors(
        accent = TheaterColors.Cyan,
        leftTint = TheaterColors.Cyan,
        rightTint = TheaterColors.NeonPink
    ),
    TheaterMatchup.ORBITAL_MISSILE_DEFENSE to TheaterPaletteColors(
        accent = TheaterColors.KryptonBlue,
        leftTint = TheaterColors.KryptonBlue,
        rightTint = TheaterColors.Emerald
    ),
    TheaterMatchup.CYBER_BONGO_CAT to TheaterPaletteColors(
        accent = TheaterColors.NeonPinkSoft,
        leftTint = TheaterColors.NeonPinkSoft,
        rightTint = TheaterColors.Cyan
    ),
    TheaterMatchup.GHIBLI_MEADOW_TRAIN to TheaterPaletteColors(
        accent = Color(0xFF7AE582),
        leftTint = Color(0xFF56B4E9),
        rightTint = Color(0xFF6BCB77)
    ),
    TheaterMatchup.CALCIFER_COZY_HEARTH to TheaterPaletteColors(
        accent = Color(0xFFFF8C42),
        leftTint = Color(0xFFFF5E3A),
        rightTint = Color(0xFFFFC145)
    ),
    TheaterMatchup.MAGICAL_STAR_CIRCLE to TheaterPaletteColors(
        accent = Color(0xFFFF8EC7),
        leftTint = Color(0xFFFF8EC7),
        rightTint = Color(0xFFFFDF73)
    ),
    TheaterMatchup.LOFI_RAINY_STUDY to TheaterPaletteColors(
        accent = Color(0xFF90CDF4),
        leftTint = Color(0xFF2E3D6B),
        rightTint = Color(0xFFF6BD60)
    ),
    TheaterMatchup.SKY_SAKURA_ISLAND to TheaterPaletteColors(
        accent = Color(0xFFFF9EBB),
        leftTint = Color(0xFF4CA9DF),
        rightTint = Color(0xFFFFB5B5)
    ),
    TheaterMatchup.SKETCH_PHYSICS_SANDBOX to TheaterPaletteColors(
        accent = Color(0xFF00E0FF),
        leftTint = Color(0xFF00E0FF),
        rightTint = Color(0xFFFF38BC)
    ),
    TheaterMatchup.EINK_POETRY_SCROLL to TheaterPaletteColors(
        accent = EinkMonochromeColors.PureBlack,
        leftTint = EinkMonochromeColors.PureBlack,
        rightTint = EinkMonochromeColors.PureBlack
    ),
    TheaterMatchup.EINK_ZEN_BAMBOO to TheaterPaletteColors(
        accent = EinkMonochromeColors.PureBlack,
        leftTint = EinkMonochromeColors.PureBlack,
        rightTint = EinkMonochromeColors.PureBlack
    ),
    TheaterMatchup.EINK_FLIP_HOURGLASS to TheaterPaletteColors(
        accent = EinkMonochromeColors.PureBlack,
        leftTint = EinkMonochromeColors.PureBlack,
        rightTint = EinkMonochromeColors.PureBlack
    ),
    TheaterMatchup.EINK_BONSAI_GROWTH to TheaterPaletteColors(
        accent = EinkMonochromeColors.PureBlack,
        leftTint = EinkMonochromeColors.PureBlack,
        rightTint = EinkMonochromeColors.PureBlack
    )
)

internal fun matchupAccentColor(matchup: TheaterMatchup): Color =
    THEATER_PALETTE_COLORS[matchup]?.accent ?: TheaterColors.Cyan

internal fun resolveMatchupBottomRim(matchup: TheaterMatchup): Color =
    if (matchup == TheaterMatchup.GUAN_YU_VS_QIN_QIONG) {
        TheaterColors.CyberGold.copy(alpha = 0.78f)
    } else {
        matchupAccentColor(matchup).copy(alpha = 0.82f)
    }

/**
 * Platform-neutral terminal stream binding feeding Cyber Theater tempo and ANSI tone detection.
 */
@Stable
data class TheaterSessionSource(
    val sessionId: String,
    val emulator: TerminalEmulator
)

@Stable
data class SharedCyberTheaterState(
    val activeSession: TheaterSessionSource?,
    val protectionStage: IdleProtectionStage,
    val matchup: TheaterMatchup
)

@Stable
data class SharedCyberTheaterCallbacks(
    val onSelectMatchup: (TheaterMatchup) -> Unit,
    val onMarkInteraction: () -> Unit
)

@Stable
data class SharedCyberTheaterOptions(
    val isVisible: Boolean = true,
    val isLifecycleStarted: Boolean = true,
    val hapticEnabled: Boolean = true,
    val hapticStrength: Int = AppSettings.DEFAULT_HAPTIC_STRENGTH,
    val feedbackPort: DeckKeyFeedbackPort? = null,
    val clockMs: () -> Long = MonotonicClock::nowMs
)

internal val LocalArenaStageState = compositionLocalOf { ArenaStageState() }
internal val LocalTheaterCartridgeState = compositionLocalOf { TheaterCartridgeState() }
internal val LocalTheaterEinkStyle = compositionLocalOf { false }
val LocalSketchTheaterSceneJson = compositionLocalOf { "" }

internal class TheaterVectorScratch {
    val pathA = Path()
    val pathB = Path()
    val pathC = Path()
    val pathD = Path()
    var stageState: ArenaStageState = ArenaStageState()
}
