/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntRect
import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.ParchmentColors

const val ENGLISH_KEYCAP_AUTO_HIDE_MS = 1500L
const val ENGLISH_STREAK_MAX_VISIBLE_CHARS = 16

fun formatEnglishStreakPreview(rawStreak: String, maxVisibleChars: Int = ENGLISH_STREAK_MAX_VISIBLE_CHARS): String {
    if (rawStreak.isEmpty()) return ""
    val safeMax = maxVisibleChars.coerceAtLeast(4)
    return if (rawStreak.length <= safeMax) {
        rawStreak
    } else {
        "…" + rawStreak.takeLast(safeMax - 1)
    }
}

enum class CloudBubbleDisplayMode {
    HIDDEN,
    CHINESE_CANDIDATES,
    ENGLISH_KEYCAP_PREVIEW
}

data class UnifiedCloudActivityKey(
    val displayMode: CloudBubbleDisplayMode,
    val chineseKey: CloudActivityKey?,
    val englishState: EnglishBubbleUiState?,
    val strikeSeq: Long,
    val cloudInteractionSeq: Long
)

@Immutable
internal data class CloudBubbleBodyModel(
    val displayMode: CloudBubbleDisplayMode,
    val imeSnapshot: LiteEngineSnapshot,
    val englishState: EnglishBubbleUiState,
    val anchor: FingerStrikeAnchor,
    val isExiting: Boolean,
    val motionAllowed: Boolean
)

@Immutable
internal data class CloudBubbleCallbacks(
    val onSelectCandidate: (Int) -> Unit,
    val onInteractionStateChanged: (Boolean) -> Unit
)

@Immutable
internal data class CloudBubbleLayoutBounds(
    val containerWidthPx: Int,
    val containerHeightPx: Int,
    val terminalPaneLeftPx: Int,
    val terminalPaneWidthPx: Int,
    val keypadTopYPx: Int,
    val bottomClearancePx: Int,
    val avoidBounds: IntRect?,
    val maxBubbleWidthDp: Float,
    val stackedVerticalDeck: Boolean = false
)

@Immutable
internal data class CloudMetricsPx(
    val sidePadPx: Int,
    val crownPadPx: Int,
    val bellyPadPx: Int,
    val tailHeightPx: Float,
    val tailHeightIntPx: Int,
    val marginPx: Int,
    val dockGapPx: Int,
    val dockLiftPx: Int,
    val arcPeakPx: Int,
    val sproutOverlapPx: Int,
    val tailEdgeInsetPx: Float,
    val tailBaseInsetPx: Float,
    val tailHalfBasePx: Float,
    val tailOverlapPx: Float,
    val minInnerWidthPx: Int,
    val maxInnerWidthPx: Int
)

@Stable
internal class FingerCloudMotionState(
    val originAnchor: FingerStrikeAnchor,
    initialTargetSideFraction: Float,
    initialMotionAllowed: Boolean = true
) {
    val emergeProgress: Animatable<Float, AnimationVector1D> = Animatable(if (initialMotionAllowed) 0f else 1f)
    val animSideFraction: Animatable<Float, AnimationVector1D> = Animatable(initialTargetSideFraction)
    val animAnchorX: Animatable<Float, AnimationVector1D> = Animatable(originAnchor.anchorXPx)
    val animKeyTopY: Animatable<Float, AnimationVector1D> = Animatable(originAnchor.keyTopYPx)
    val animKeyBottomY: Animatable<Float, AnimationVector1D> = Animatable(originAnchor.keyBottomYPx)
    val popScale: Animatable<Float, AnimationVector1D> = Animatable(if (initialMotionAllowed) 0.70f else 1f)
    val cloudAlpha: Animatable<Float, AnimationVector1D> = Animatable(if (initialMotionAllowed) 0.76f else 1f)
    var lastStrikeSeq by mutableLongStateOf(originAnchor.strikeSeq)
    var entranceDone by mutableStateOf(!initialMotionAllowed)
    var emergeFinished by mutableStateOf(!initialMotionAllowed)
    var overlapsKeypadState by mutableStateOf(initialMotionAllowed)
    val frameGeom = CloudFrameGeometry()
}

@Stable
internal class CloudCandidateScrollHolder(
    val scrollState: ScrollState
) {
    var candViewportWidthPx by mutableIntStateOf(0)
    var primaryLeftPx by mutableIntStateOf(0)
    var primaryRightPx by mutableIntStateOf(0)
}

@Immutable
internal data class CloudInnerContentState(
    val displayMode: CloudBubbleDisplayMode,
    val displayHeaderText: String,
    val keycapPreview: String,
    val slots: List<CandidateCellSlot>,
    val scrollHolder: CloudCandidateScrollHolder,
    val shieldTouches: Boolean,
    val canTapCandidates: Boolean
)

@Immutable
data class CloudChipPalette(
    val backgroundColor: Color,
    val badgeColor: Color,
    val textColor: Color
)

@Immutable
data class CloudBubbleChromePalette(
    val bodyGradientTop: Color,
    val bodyGradientBottom: Color,
    val crownHighlightTop: Color,
    val contourColors: List<Color>,
    val shadowColor: Color,
    val dropletFill: Color,
    val dropletRim: Color,
    val hasNeonAura: Boolean,
    val starColor: Color,
    val headerTextColor: Color,
    val keycapPreviewBg: Color,
    val keycapPreviewBorder: Color,
    val keycapPreviewText: Color
)

fun resolveCloudBubbleDisplayMode(
    imeSnapshot: LiteEngineSnapshot,
    englishBubbleState: EnglishBubbleUiState,
    englishBubbleEnabled: Boolean
): CloudBubbleDisplayMode = when {
    imeSnapshot.hasPreEdit -> CloudBubbleDisplayMode.CHINESE_CANDIDATES
    imeSnapshot.mode == LiteSchemaMode.ENGLISH &&
        englishBubbleEnabled &&
        englishBubbleState.keycapPreview.isNotEmpty() -> CloudBubbleDisplayMode.ENGLISH_KEYCAP_PREVIEW
    else -> CloudBubbleDisplayMode.HIDDEN
}

fun resolveCloudAutoHideTimeoutMs(mode: CloudBubbleDisplayMode): Long = when (mode) {
    CloudBubbleDisplayMode.ENGLISH_KEYCAP_PREVIEW -> ENGLISH_KEYCAP_AUTO_HIDE_MS
    else -> FloatingCandidatePlacement.DEFAULT_CLOUD_AUTO_HIDE_MS
}

fun buildCloudActivityKeyUnified(
    displayMode: CloudBubbleDisplayMode,
    imeSnapshot: LiteEngineSnapshot,
    englishBubbleState: EnglishBubbleUiState,
    strikeSeq: Long,
    cloudInteractionSeq: Long
): UnifiedCloudActivityKey = if (displayMode == CloudBubbleDisplayMode.CHINESE_CANDIDATES) {
    UnifiedCloudActivityKey(
        displayMode = displayMode,
        chineseKey = FloatingCandidatePlacement.buildCloudActivityKey(
            imeSnapshot = imeSnapshot,
            strikeSeq = strikeSeq,
            cloudInteractionSeq = cloudInteractionSeq
        ),
        englishState = null,
        strikeSeq = strikeSeq,
        cloudInteractionSeq = cloudInteractionSeq
    )
} else {
    UnifiedCloudActivityKey(
        displayMode = displayMode,
        chineseKey = null,
        englishState = englishBubbleState,
        strikeSeq = strikeSeq,
        cloudInteractionSeq = cloudInteractionSeq
    )
}

fun resolveCloudChipPalette(isPrimary: Boolean, visualTheme: DeckVisualTheme): CloudChipPalette = if (isPrimary) {
    when (visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS -> CloudChipPalette(
            backgroundColor = NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.95f),
            badgeColor = NeonGlassColors.ActiveCyanInk.copy(alpha = 0.74f),
            textColor = NeonGlassColors.ActiveCyanInk
        )
        DeckVisualTheme.CLASSIC_CHARCOAL -> CloudChipPalette(
            backgroundColor = CyberColors.KeySelected,
            badgeColor = CyberColors.KeySelectedInk.copy(alpha = 0.70f),
            textColor = CyberColors.KeySelectedInk
        )
        DeckVisualTheme.PAPER_PARCHMENT -> CloudChipPalette(
            backgroundColor = ParchmentColors.ActiveAccent,
            badgeColor = ParchmentColors.ActiveText.copy(alpha = 0.86f),
            textColor = ParchmentColors.ActiveText
        )
        DeckVisualTheme.EINK_MONOCHROME -> CloudChipPalette(
            backgroundColor = EinkMonochromeColors.PureBlack,
            badgeColor = EinkMonochromeColors.PureWhite,
            textColor = EinkMonochromeColors.PureWhite
        )
    }
} else {
    when (visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS -> CloudChipPalette(
            backgroundColor = NeonGlassColors.GlassUtilityBase.copy(alpha = 0.48f),
            badgeColor = NeonGlassColors.NeonPinkSoft.copy(alpha = 0.92f),
            textColor = NeonGlassColors.InkChar
        )
        DeckVisualTheme.CLASSIC_CHARCOAL -> CloudChipPalette(
            backgroundColor = CyberColors.KeyBase.copy(alpha = 0.78f),
            badgeColor = CyberColors.TextSecondary,
            textColor = CyberColors.TextPrimary
        )
        DeckVisualTheme.PAPER_PARCHMENT -> CloudChipPalette(
            backgroundColor = ParchmentColors.KeyFn,
            badgeColor = ParchmentColors.ImeAccent,
            textColor = ParchmentColors.TextPrimary
        )
        DeckVisualTheme.EINK_MONOCHROME -> CloudChipPalette(
            backgroundColor = EinkMonochromeColors.KeyFn,
            badgeColor = EinkMonochromeColors.PureBlack,
            textColor = EinkMonochromeColors.PureBlack
        )
    }
}

fun resolveCloudBubbleChromePalette(themeStyle: CandidateBarThemeStyle): CloudBubbleChromePalette {
    val intensity = themeStyle.intensity
    return when (themeStyle.visualTheme) {
        DeckVisualTheme.NEON_LIQUID_GLASS -> CloudBubbleChromePalette(
            bodyGradientTop = Color(0xF0132038),
            bodyGradientBottom = Color(0xEC0B1222),
            crownHighlightTop = Color.White.copy(alpha = 0.16f),
            contourColors = listOf(
                Color(0xFF84F7FF).copy(alpha = (0.68f + 0.26f * intensity).coerceIn(0f, 0.96f)),
                Color(0xFFC084FC).copy(alpha = (0.58f + 0.26f * intensity).coerceIn(0f, 0.90f)),
                NeonGlassColors.NeonPink.copy(alpha = (0.60f + 0.28f * intensity).coerceIn(0f, 0.92f))
            ),
            shadowColor = Color.Black.copy(alpha = 0.44f),
            dropletFill = Color(0xE8132038),
            dropletRim = Color(0xFF84F7FF).copy(alpha = (0.64f + 0.24f * intensity).coerceIn(0f, 0.92f)),
            hasNeonAura = true,
            starColor = NeonGlassColors.NeonPinkSoft,
            headerTextColor = NeonGlassColors.NeonCyanSoft,
            keycapPreviewBg = NeonGlassColors.GlassCharPressed.copy(alpha = 0.72f),
            keycapPreviewBorder = Color.Transparent,
            keycapPreviewText = NeonGlassColors.InkChar
        )
        DeckVisualTheme.CLASSIC_CHARCOAL -> CloudBubbleChromePalette(
            bodyGradientTop = CyberColors.CardBg.copy(alpha = 0.97f),
            bodyGradientBottom = CyberColors.VoidBg.copy(alpha = 0.96f),
            crownHighlightTop = Color.White.copy(alpha = 0.07f),
            contourColors = listOf(CyberColors.KeySelected, CyberColors.CyberAmber.copy(alpha = 0.85f)),
            shadowColor = Color.Black.copy(alpha = 0.52f),
            dropletFill = CyberColors.CardBg.copy(alpha = 0.94f),
            dropletRim = CyberColors.KeySelected.copy(alpha = 0.90f),
            hasNeonAura = false,
            starColor = CyberColors.CyberAmber,
            headerTextColor = CyberColors.CyberAmber,
            keycapPreviewBg = CyberColors.KeyPressed,
            keycapPreviewBorder = Color.Transparent,
            keycapPreviewText = Color.White
        )
        DeckVisualTheme.PAPER_PARCHMENT -> CloudBubbleChromePalette(
            bodyGradientTop = ParchmentColors.KeyBase.copy(alpha = 0.99f),
            bodyGradientBottom = ParchmentColors.PanelBg.copy(alpha = 0.99f),
            crownHighlightTop = Color.White.copy(alpha = 0.34f),
            contourColors = listOf(ParchmentColors.BorderStrong, ParchmentColors.ActiveAccent.copy(alpha = 0.78f)),
            shadowColor = ParchmentColors.TextPrimary.copy(alpha = 0.24f),
            dropletFill = ParchmentColors.KeyBase.copy(alpha = 0.98f),
            dropletRim = ParchmentColors.BorderStrong.copy(alpha = 0.92f),
            hasNeonAura = false,
            starColor = ParchmentColors.ImeAccent,
            headerTextColor = ParchmentColors.ActiveAccent,
            keycapPreviewBg = ParchmentColors.KeyFn,
            keycapPreviewBorder = ParchmentColors.Border,
            keycapPreviewText = ParchmentColors.TextPrimary
        )
        DeckVisualTheme.EINK_MONOCHROME -> CloudBubbleChromePalette(
            bodyGradientTop = EinkMonochromeColors.PureWhite,
            bodyGradientBottom = EinkMonochromeColors.PureWhite,
            crownHighlightTop = Color.Transparent,
            contourColors = listOf(EinkMonochromeColors.PureBlack, EinkMonochromeColors.PureBlack),
            shadowColor = Color.Transparent,
            dropletFill = EinkMonochromeColors.PureWhite,
            dropletRim = EinkMonochromeColors.PureBlack,
            hasNeonAura = false,
            starColor = EinkMonochromeColors.PureBlack,
            headerTextColor = EinkMonochromeColors.PureBlack,
            keycapPreviewBg = EinkMonochromeColors.KeyFn,
            keycapPreviewBorder = EinkMonochromeColors.PureBlack,
            keycapPreviewText = EinkMonochromeColors.PureBlack
        )
    }
}
