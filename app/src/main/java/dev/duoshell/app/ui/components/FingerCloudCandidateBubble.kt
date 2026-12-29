/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.feedback.LocalKeyMotionSuppressed
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.theme.CyberColors
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.ParchmentColors
import dev.duoshell.app.ui.theme.isEink
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal const val ENGLISH_KEYCAP_AUTO_HIDE_MS = 1500L
internal const val ENGLISH_STREAK_MAX_VISIBLE_CHARS = 16

internal fun formatEnglishStreakPreview(
    rawStreak: String,
    maxVisibleChars: Int = ENGLISH_STREAK_MAX_VISIBLE_CHARS
): String {
    if (rawStreak.isEmpty()) return ""
    val safeMax = maxVisibleChars.coerceAtLeast(4)
    return if (rawStreak.length <= safeMax) {
        rawStreak
    } else {
        "…" + rawStreak.takeLast(safeMax - 1)
    }
}

@Immutable
data class EnglishBubbleUiState(
    val keycapPreview: String = "",
    val shadowWord: String = "",
    val previewSeq: Long = 0L
) {
    val isVisible: Boolean
        get() = keycapPreview.isNotEmpty()
}

internal enum class CloudBubbleDisplayMode {
    HIDDEN,
    CHINESE_CANDIDATES,
    ENGLISH_KEYCAP_PREVIEW
}

internal data class UnifiedCloudActivityKey(
    val displayMode: CloudBubbleDisplayMode,
    val chineseKey: CloudActivityKey?,
    val englishState: EnglishBubbleUiState?,
    val strikeSeq: Long,
    val cloudInteractionSeq: Long
)

internal fun resolveCloudBubbleDisplayMode(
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

internal fun resolveCloudAutoHideTimeoutMs(mode: CloudBubbleDisplayMode): Long = when (mode) {
    CloudBubbleDisplayMode.ENGLISH_KEYCAP_PREVIEW -> ENGLISH_KEYCAP_AUTO_HIDE_MS
    else -> FloatingCandidatePlacement.DEFAULT_CLOUD_AUTO_HIDE_MS
}

internal fun buildCloudActivityKeyUnified(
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

/**
 * Compact, buoyant comic speech-cloud candidate bubble that sprouts at the struck keycap and
 * floats smoothly into the Center Terminal's inner margin so keys are never obstructed:
 * - **Immediate foveal emergence + non-blocking dock**: Spawns right at the pressed fingertip
 *   (`emergeProgress = 0f`) so the candidate is seen immediately, then glides along an upward-inward
 *   arc into the adjacent Center Terminal inner edge (`emergeProgress = 1f`), completely clear of all keys.
 * - **Zero touch blocking while over keys**: Emits zero pointer-input hit targets during emergence over
 *   the keypad so rapid consecutive keystrokes pass 100% straight through to `MultiTouchDeckGrid`.
 * - **Dual-mode Chinese & English**: Shows 2 Chinese candidates (`21sp` + `17.5sp`) during Chinese pre-edit,
 *   or a crisp English rapid-typing letter-streak bubble in `LiteSchemaMode.ENGLISH` with zero touch capture.
 */
@Suppress("LongParameterList")
@Composable
internal fun FingerCloudCandidateBubble(
    imeSnapshot: LiteEngineSnapshot,
    anchor: FingerStrikeAnchor,
    containerWidthPx: Int,
    containerHeightPx: Int,
    maxBubbleWidthDp: Float,
    onSelectCandidate: (Int) -> Unit,
    terminalPaneLeftPx: Int = 0,
    terminalPaneWidthPx: Int = containerWidthPx,
    keypadTopYPx: Int = (containerHeightPx * 0.45f).roundToInt(),
    bottomClearancePx: Int = 0,
    avoidBounds: IntRect? = null,
    modifier: Modifier = Modifier,
    englishBubbleState: EnglishBubbleUiState = EnglishBubbleUiState(),
    englishBubbleEnabled: Boolean = true,
    stackedVerticalDeck: Boolean = false
) {
    val displayMode = resolveCloudBubbleDisplayMode(
        imeSnapshot = imeSnapshot,
        englishBubbleState = englishBubbleState,
        englishBubbleEnabled = englishBubbleEnabled
    )
    if (displayMode == CloudBubbleDisplayMode.HIDDEN || containerWidthPx <= 0 || containerHeightPx <= 0) return

    var isInteractingWithCloud by remember { mutableStateOf(false) }
    var cloudInteractionSeq by remember { mutableLongStateOf(0L) }
    val activityKey = buildCloudActivityKeyUnified(
        displayMode = displayMode,
        imeSnapshot = imeSnapshot,
        englishBubbleState = englishBubbleState,
        strikeSeq = anchor.strikeSeq,
        cloudInteractionSeq = cloudInteractionSeq
    )
    val autoHideTimeoutMs = resolveCloudAutoHideTimeoutMs(displayMode)
    // Unique reference token per activity transition so returning to an earlier snapshot
    // (e.g. SIMPLIFIED -> TRADITIONAL -> SIMPLIFIED) never matches a previous timedOutToken.
    val activityToken = remember(activityKey) { Any() }

    var exitingToken by remember { mutableStateOf<Any?>(null) }
    var timedOutToken by remember { mutableStateOf<Any?>(null) }

    val isHidden = timedOutToken === activityToken && !isInteractingWithCloud
    val isExiting = exitingToken === activityToken && !isInteractingWithCloud && !isHidden

    val motionAllowed = !LocalKeyMotionSuppressed.current &&
        !LocalDeckVisualTheme.current.isEink &&
        isKeyPulseMotionAllowed(LocalContext.current)

    LaunchedEffect(activityToken, isInteractingWithCloud, autoHideTimeoutMs, motionAllowed) {
        exitingToken = null
        timedOutToken = null
        if (!isInteractingWithCloud) {
            delay(autoHideTimeoutMs)
            if (FloatingCandidatePlacement.shouldAutoHideCloud(
                    hasPreEdit = true,
                    isInteractingWithCloud = isInteractingWithCloud,
                    idleElapsedMs = autoHideTimeoutMs,
                    timeoutMs = autoHideTimeoutMs
                )
            ) {
                if (motionAllowed) {
                    exitingToken = activityToken
                    delay(FloatingCandidatePlacement.DEFAULT_CLOUD_EXIT_ANIM_MS)
                }
                timedOutToken = activityToken
            }
        }
    }

    if (isHidden) return

    FingerCloudActiveBody(
        bodyModel = CloudBubbleBodyModel(
            displayMode = displayMode,
            imeSnapshot = imeSnapshot,
            englishState = englishBubbleState,
            anchor = anchor,
            isExiting = isExiting
        ),
        layoutBounds = CloudBubbleLayoutBounds(
            containerWidthPx = containerWidthPx,
            containerHeightPx = containerHeightPx,
            terminalPaneLeftPx = terminalPaneLeftPx,
            terminalPaneWidthPx = terminalPaneWidthPx,
            keypadTopYPx = keypadTopYPx,
            bottomClearancePx = bottomClearancePx,
            avoidBounds = avoidBounds,
            maxBubbleWidthDp = maxBubbleWidthDp,
            stackedVerticalDeck = stackedVerticalDeck
        ),
        callbacks = CloudBubbleCallbacks(
            onSelectCandidate = onSelectCandidate,
            onInteractionStateChanged = { active ->
                if (isInteractingWithCloud != active) {
                    isInteractingWithCloud = active
                    cloudInteractionSeq++
                }
            }
        ),
        modifier = modifier
    )
}

@Immutable
private data class CloudBubbleBodyModel(
    val displayMode: CloudBubbleDisplayMode,
    val imeSnapshot: LiteEngineSnapshot,
    val englishState: EnglishBubbleUiState,
    val anchor: FingerStrikeAnchor,
    val isExiting: Boolean
)

@Immutable
private data class CloudBubbleCallbacks(
    val onSelectCandidate: (Int) -> Unit,
    val onInteractionStateChanged: (Boolean) -> Unit
)

@Immutable
private data class CloudBubbleLayoutBounds(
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
private data class CloudMetricsPx(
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
private class FingerCloudMotionState(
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
private class CloudCandidateScrollHolder(
    val scrollState: ScrollState
) {
    var candViewportWidthPx by mutableIntStateOf(0)
    var primaryLeftPx by mutableIntStateOf(0)
    var primaryRightPx by mutableIntStateOf(0)
}

@Composable
private fun FingerCloudActiveBody(
    bodyModel: CloudBubbleBodyModel,
    layoutBounds: CloudBubbleLayoutBounds,
    callbacks: CloudBubbleCallbacks,
    modifier: Modifier = Modifier
) {
    val themeStyle = CandidateBarThemeStyle(
        visualTheme = LocalDeckVisualTheme.current,
        intensity = LocalNeonGlassIntensity.current
    )
    val currentOnInteractionChanged by rememberUpdatedState(callbacks.onInteractionStateChanged)
    val isChineseMode = bodyModel.displayMode == CloudBubbleDisplayMode.CHINESE_CANDIDATES
    val isKeycapOnly = bodyModel.displayMode == CloudBubbleDisplayMode.ENGLISH_KEYCAP_PREVIEW
    val slots = remember(bodyModel.imeSnapshot, isChineseMode) {
        if (isChineseMode) {
            CandidatePageGrid.selectBubbleSlots(
                bodyModel.imeSnapshot,
                maxCount = CandidatePageGrid.CLOUD_BUBBLE_MAX_SLOTS
            )
        } else {
            emptyList()
        }
    }
    val displayHeaderText = remember(
        bodyModel.imeSnapshot.formattedPreEdit,
        layoutBounds.maxBubbleWidthDp
    ) {
        CandidatePageGrid.compactTailPreEdit(
            formattedPreEdit = bodyModel.imeSnapshot.formattedPreEdit,
            maxChars = if (layoutBounds.maxBubbleWidthDp < 220f) 12 else 18
        )
    }

    val motion = rememberFingerCloudMotionState(
        anchor = bodyModel.anchor,
        layoutBounds = layoutBounds,
        isExiting = bodyModel.isExiting
    )
    val scrollHolder = rememberCloudCandidateScrollHolder(bodyModel.imeSnapshot)
    val metricsPx = rememberCloudMetricsPx(layoutBounds, compactKeycap = isKeycapOnly)
    val pathBuffers = remember { CloudPathBuffers() }

    val interactiveContent = !isKeycapOnly
    val shieldTouches = interactiveContent && !motion.overlapsKeypadState && !bodyModel.isExiting
    val canTapCandidates = interactiveContent && (!motion.overlapsKeypadState || motion.emergeFinished)

    Layout(
        content = {
            CloudTouchShieldBox(shieldTouches = shieldTouches)
            CloudBubbleInnerContent(
                contentState = CloudInnerContentState(
                    displayMode = bodyModel.displayMode,
                    displayHeaderText = displayHeaderText,
                    keycapPreview = bodyModel.englishState.keycapPreview,
                    slots = slots,
                    scrollHolder = scrollHolder,
                    shieldTouches = shieldTouches,
                    canTapCandidates = canTapCandidates
                ),
                themeStyle = themeStyle,
                callbacks = callbacks
            )
        },
        modifier = modifier
            .cloudMotionTransform(motion = motion)
            .cloudInteractionTracker(
                shieldTouches = shieldTouches,
                onInteractionChanged = { active -> currentOnInteractionChanged(active) }
            )
            .drawCloudBubble(
                motion = motion,
                metrics = metricsPx,
                themeStyle = themeStyle,
                buffers = pathBuffers
            )
    ) { measurables, _ ->
        measureCloudBubbleLayout(
            measurables = measurables,
            motion = motion,
            layoutBounds = layoutBounds,
            metricsPx = metricsPx
        )
    }
}

@Composable
private fun rememberFingerCloudMotionState(
    anchor: FingerStrikeAnchor,
    layoutBounds: CloudBubbleLayoutBounds,
    isExiting: Boolean
): FingerCloudMotionState {
    val motionAllowed = !LocalKeyMotionSuppressed.current &&
        !LocalDeckVisualTheme.current.isEink &&
        isKeyPulseMotionAllowed(LocalContext.current)
    val targetSideFraction = FloatingCandidatePlacement.resolveTargetDockSideFraction(
        anchorXPx = anchor.anchorXPx,
        terminalPaneLeftPx = layoutBounds.terminalPaneLeftPx,
        terminalPaneWidthPx = layoutBounds.terminalPaneWidthPx
    )
    val state = remember {
        FingerCloudMotionState(
            originAnchor = anchor,
            initialTargetSideFraction = targetSideFraction,
            initialMotionAllowed = motionAllowed
        )
    }
    BindCloudEntranceAndExitEffects(state = state, isExiting = isExiting, motionAllowed = motionAllowed)
    BindCloudAnchorEffects(
        state = state,
        anchor = anchor,
        targetSideFraction = targetSideFraction,
        isExiting = isExiting,
        motionAllowed = motionAllowed
    )
    return state
}

@Composable
private fun BindCloudEntranceAndExitEffects(state: FingerCloudMotionState, isExiting: Boolean, motionAllowed: Boolean) {
    LaunchedEffect(motionAllowed) {
        if (!motionAllowed) {
            state.cloudAlpha.snapTo(1f)
            state.popScale.snapTo(1f)
            state.emergeProgress.snapTo(1f)
            state.entranceDone = true
            state.emergeFinished = true
            return@LaunchedEffect
        }
        coroutineScope {
            launch {
                state.cloudAlpha.animateTo(1f, tween(durationMillis = 95, easing = FastOutSlowInEasing))
            }
            launch {
                state.popScale.animateTo(1.04f, tween(durationMillis = 120, easing = FastOutSlowInEasing))
                state.popScale.animateTo(1.0f, spring(dampingRatio = 0.68f, stiffness = 560f))
                state.entranceDone = true
            }
            launch {
                state.emergeProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        durationMillis = FloatingCandidatePlacement.DEFAULT_CLOUD_EMERGE_MS.toInt(),
                        easing = LinearEasing
                    )
                )
                state.emergeFinished = true
            }
        }
    }

    LaunchedEffect(isExiting, motionAllowed) {
        if (!motionAllowed) {
            state.cloudAlpha.snapTo(if (isExiting) 0f else 1f)
            state.popScale.snapTo(1f)
            return@LaunchedEffect
        }
        if (isExiting) {
            coroutineScope {
                launch {
                    state.cloudAlpha.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(
                            durationMillis = FloatingCandidatePlacement.DEFAULT_CLOUD_EXIT_ANIM_MS.toInt(),
                            easing = FastOutSlowInEasing
                        )
                    )
                }
                launch {
                    state.popScale.animateTo(
                        targetValue = 0.84f,
                        animationSpec = tween(
                            durationMillis = FloatingCandidatePlacement.DEFAULT_CLOUD_EXIT_ANIM_MS.toInt(),
                            easing = FastOutSlowInEasing
                        )
                    )
                }
            }
        } else if (state.entranceDone && state.cloudAlpha.value < 1f) {
            coroutineScope {
                launch { state.cloudAlpha.animateTo(1f, tween(durationMillis = 80)) }
                launch { state.popScale.animateTo(1f, spring(dampingRatio = 0.64f, stiffness = 680f)) }
            }
        }
    }
}

@Composable
private fun BindCloudAnchorEffects(
    state: FingerCloudMotionState,
    anchor: FingerStrikeAnchor,
    targetSideFraction: Float,
    isExiting: Boolean,
    motionAllowed: Boolean
) {
    LaunchedEffect(anchor.anchorXPx, anchor.keyTopYPx, anchor.keyBottomYPx, targetSideFraction, motionAllowed) {
        if (!motionAllowed) {
            state.animSideFraction.snapTo(targetSideFraction)
            state.animAnchorX.snapTo(anchor.anchorXPx)
            state.animKeyTopY.snapTo(anchor.keyTopYPx)
            state.animKeyBottomY.snapTo(anchor.keyBottomYPx)
            return@LaunchedEffect
        }
        val dockGlideSpring = spring<Float>(dampingRatio = 0.84f, stiffness = 440f)
        val tailTrackSpring = spring<Float>(dampingRatio = 0.78f, stiffness = 760f)
        coroutineScope {
            launch { state.animSideFraction.animateTo(targetSideFraction, dockGlideSpring) }
            launch { state.animAnchorX.animateTo(anchor.anchorXPx, tailTrackSpring) }
            launch { state.animKeyTopY.animateTo(anchor.keyTopYPx, dockGlideSpring) }
            launch { state.animKeyBottomY.animateTo(anchor.keyBottomYPx, dockGlideSpring) }
        }
    }

    LaunchedEffect(anchor.strikeSeq, motionAllowed) {
        if (anchor.strikeSeq != state.lastStrikeSeq) {
            state.lastStrikeSeq = anchor.strikeSeq
            if (motionAllowed && state.entranceDone && !isExiting) {
                state.popScale.snapTo(0.95f)
                state.popScale.animateTo(1.03f, tween(durationMillis = 55, easing = FastOutSlowInEasing))
                state.popScale.animateTo(1.0f, spring(dampingRatio = 0.66f, stiffness = 680f))
            }
        }
    }
}

@Composable
private fun rememberCloudCandidateScrollHolder(imeSnapshot: LiteEngineSnapshot): CloudCandidateScrollHolder {
    val scrollState = rememberScrollState()
    val holder = remember(scrollState) { CloudCandidateScrollHolder(scrollState) }
    LaunchedEffect(
        imeSnapshot.rawBuffer,
        imeSnapshot.formattedPreEdit,
        imeSnapshot.candidatePage,
        imeSnapshot.candidateSubPage
    ) {
        holder.primaryLeftPx = 0
        holder.primaryRightPx = 0
        holder.scrollState.scrollTo(0)
    }
    LaunchedEffect(
        imeSnapshot.highlightedIndex,
        holder.candViewportWidthPx,
        holder.primaryLeftPx,
        holder.primaryRightPx
    ) {
        val targetScroll = FloatingCandidatePlacement.resolveEnsureVisibleScrollPx(
            currentScrollPx = holder.scrollState.value,
            viewportWidthPx = holder.candViewportWidthPx,
            itemLeftPx = holder.primaryLeftPx,
            itemRightPx = holder.primaryRightPx
        )
        if (targetScroll != holder.scrollState.value) {
            holder.scrollState.scrollTo(targetScroll)
        }
    }
    return holder
}

@Composable
private fun rememberCloudMetricsPx(
    layoutBounds: CloudBubbleLayoutBounds,
    compactKeycap: Boolean = false
): CloudMetricsPx {
    val density = LocalDensity.current
    return remember(density, layoutBounds.containerWidthPx, layoutBounds.maxBubbleWidthDp, compactKeycap) {
        with(density) {
            val sidePadPx = if (compactKeycap) 12.dp.roundToPx() else 14.dp.roundToPx()
            val tailHeightPx = 12.dp.toPx()
            val marginPx = 8.dp.roundToPx()
            val minInnerWidthPx = if (compactKeycap) 44.dp.roundToPx() else 84.dp.roundToPx()
            val maxOuterWidthPx = layoutBounds.maxBubbleWidthDp.coerceAtLeast(156f).dp.roundToPx()
                .coerceAtMost(
                    (layoutBounds.containerWidthPx - marginPx * 2).coerceAtLeast(minInnerWidthPx + sidePadPx * 2)
                )
            CloudMetricsPx(
                sidePadPx = sidePadPx,
                crownPadPx = if (compactKeycap) 8.dp.roundToPx() else 11.dp.roundToPx(),
                bellyPadPx = if (compactKeycap) 7.dp.roundToPx() else 9.dp.roundToPx(),
                tailHeightPx = tailHeightPx,
                tailHeightIntPx = tailHeightPx.roundToInt(),
                marginPx = marginPx,
                dockGapPx = FloatingCandidatePlacement.DEFAULT_CLOUD_DOCK_GAP_DP.dp.roundToPx(),
                dockLiftPx = FloatingCandidatePlacement.DEFAULT_CLOUD_DOCK_LIFT_DP.dp.roundToPx(),
                arcPeakPx = FloatingCandidatePlacement.DEFAULT_CLOUD_ARC_PEAK_DP.dp.roundToPx(),
                sproutOverlapPx = FloatingCandidatePlacement.DEFAULT_CLOUD_SPROUT_OVERLAP_DP.dp.roundToPx(),
                tailEdgeInsetPx = 12.dp.toPx(),
                tailBaseInsetPx = 24.dp.toPx(),
                tailHalfBasePx = 8.5.dp.toPx(),
                tailOverlapPx = 8.dp.toPx(),
                minInnerWidthPx = minInnerWidthPx,
                maxInnerWidthPx = (maxOuterWidthPx - sidePadPx * 2).coerceAtLeast(minInnerWidthPx)
            )
        }
    }
}

@Composable
private fun CloudTouchShieldBox(shieldTouches: Boolean) {
    // Cloud-body touch shield active ONLY once safely docked outside the keypad
    Box(
        modifier = if (shieldTouches) {
            Modifier.pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        for (change in event.changes) {
                            change.consume()
                        }
                    }
                }
            }
        } else {
            Modifier
        }
    )
}

@Immutable
private data class CloudInnerContentState(
    val displayMode: CloudBubbleDisplayMode,
    val displayHeaderText: String,
    val keycapPreview: String,
    val slots: List<CandidateCellSlot>,
    val scrollHolder: CloudCandidateScrollHolder,
    val shieldTouches: Boolean,
    val canTapCandidates: Boolean
)

@Composable
private fun CloudBubbleInnerContent(
    contentState: CloudInnerContentState,
    themeStyle: CandidateBarThemeStyle,
    callbacks: CloudBubbleCallbacks
) {
    val chrome = resolveCloudBubbleChromePalette(themeStyle)
    when (contentState.displayMode) {
        CloudBubbleDisplayMode.ENGLISH_KEYCAP_PREVIEW -> {
            CloudEnglishKeycapPreviewContent(
                keycapPreview = contentState.keycapPreview,
                themeStyle = themeStyle
            )
        }
        CloudBubbleDisplayMode.CHINESE_CANDIDATES,
        CloudBubbleDisplayMode.HIDDEN -> {
            val primaryCandidateIdx = contentState.slots.firstOrNull()?.globalIndex
            Column(
                verticalArrangement = Arrangement.spacedBy(0.dp),
                horizontalAlignment = Alignment.Start
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = if (contentState.canTapCandidates && primaryCandidateIdx != null) {
                        Modifier.clickable { callbacks.onSelectCandidate(primaryCandidateIdx) }
                    } else {
                        Modifier
                    }
                ) {
                    Text(
                        text = "✦",
                        color = chrome.starColor,
                        fontSize = 10.5.sp,
                        lineHeight = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = contentState.displayHeaderText,
                        color = chrome.headerTextColor,
                        fontSize = 13.sp,
                        lineHeight = 15.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = LocalCyberMonoFont.current,
                        maxLines = 1,
                        overflow = TextOverflow.Clip
                    )
                }

                if (contentState.slots.isNotEmpty()) {
                    CloudCandidateSlotStrip(
                        contentState = contentState,
                        themeStyle = themeStyle,
                        onSelectCandidate = callbacks.onSelectCandidate
                    )
                }
            }
        }
    }
}

@Composable
private fun CloudEnglishKeycapPreviewContent(keycapPreview: String, themeStyle: CandidateBarThemeStyle) {
    val chrome = resolveCloudBubbleChromePalette(themeStyle)
    val shownText = formatEnglishStreakPreview(keycapPreview)
    val (fontSizeSp, lineHeightSp) = when {
        shownText.length <= 8 -> 19.sp to 23.sp
        shownText.length <= 12 -> 16.5.sp to 20.sp
        else -> 14.5.sp to 18.sp
    }
    val previewShape = RoundedCornerShape(10.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .defaultMinSize(minWidth = 36.dp, minHeight = 32.dp)
            .clip(previewShape)
            .background(chrome.keycapPreviewBg)
            .then(
                if (chrome.keycapPreviewBorder.alpha > 0.005f) {
                    Modifier.border(1.dp, chrome.keycapPreviewBorder, previewShape)
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 10.dp, vertical = 3.dp)
    ) {
        Text(
            text = shownText,
            color = chrome.keycapPreviewText,
            fontSize = fontSizeSp,
            lineHeight = lineHeightSp,
            letterSpacing = 0.4.sp,
            fontWeight = FontWeight.ExtraBold,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip
        )
    }
}

@Composable
private fun CloudCandidateSlotStrip(
    contentState: CloudInnerContentState,
    themeStyle: CandidateBarThemeStyle,
    onSelectCandidate: (Int) -> Unit
) {
    val scrollHolder = contentState.scrollHolder
    val visibleSlots = remember(contentState.slots) {
        contentState.slots.filter { it.candidate != null && it.globalIndex != null }
    }
    Box(
        modifier = Modifier.onSizeChanged { scrollHolder.candViewportWidthPx = it.width }
    ) {
        Row(
            modifier = if (contentState.shieldTouches) {
                Modifier.horizontalScroll(scrollHolder.scrollState)
            } else {
                Modifier.passiveHorizontalScrollLayout(scrollHolder.scrollState)
            },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            visibleSlots.forEachIndexed { slotIdx, cell ->
                val idx = cell.globalIndex ?: return@forEachIndexed
                CloudCandidateChip(
                    cell = cell,
                    themeStyle = themeStyle,
                    canTapCandidates = contentState.canTapCandidates,
                    startHitPadDp = if (slotIdx == 0) 4.dp else 3.dp,
                    endHitPadDp = if (slotIdx == visibleSlots.lastIndex) 4.dp else 3.dp,
                    topHitPadDp = 3.dp,
                    bottomHitPadDp = 4.dp,
                    onPositionedPrimaryX = { left, right ->
                        scrollHolder.primaryLeftPx = left
                        scrollHolder.primaryRightPx = right
                    },
                    onClick = { onSelectCandidate(idx) }
                )
            }
        }
    }
}

@Immutable
internal data class CloudChipPalette(
    val backgroundColor: Color,
    val badgeColor: Color,
    val textColor: Color
)

@Immutable
internal data class CloudBubbleChromePalette(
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

@Suppress("LongParameterList")
@Composable
private fun CloudCandidateChip(
    cell: CandidateCellSlot,
    themeStyle: CandidateBarThemeStyle,
    canTapCandidates: Boolean,
    startHitPadDp: Dp = 0.dp,
    endHitPadDp: Dp = 0.dp,
    topHitPadDp: Dp = 0.dp,
    bottomHitPadDp: Dp = 0.dp,
    onPositionedPrimaryX: (Int, Int) -> Unit,
    onClick: () -> Unit
) {
    val candidateText = cell.candidate?.text ?: return
    val isPrimary = cell.isPagePrimary
    val chipShape = RoundedCornerShape(if (isPrimary) 13.dp else 11.dp)
    val palette = resolveCloudChipPalette(isPrimary = isPrimary, visualTheme = themeStyle.visualTheme)
    Box(
        modifier = Modifier
            .then(
                if (isPrimary) {
                    Modifier.onGloballyPositioned { coords ->
                        val x = coords.positionInParent().x.roundToInt()
                        onPositionedPrimaryX(x, x + coords.size.width)
                    }
                } else {
                    Modifier
                }
            )
            .then(if (canTapCandidates) Modifier.clickable { onClick() } else Modifier)
            .padding(start = startHitPadDp, end = endHitPadDp, top = topHitPadDp, bottom = bottomHitPadDp)
    ) {
        Row(
            modifier = Modifier
                .defaultMinSize(minHeight = if (isPrimary) 34.dp else 32.dp)
                .clip(chipShape)
                .background(palette.backgroundColor)
                .padding(horizontal = if (isPrimary) 11.dp else 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.5.dp)
        ) {
            if (!isPrimary || cell.slot != 0) {
                Text(
                    text = cell.badge,
                    color = palette.badgeColor,
                    fontSize = 12.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = LocalCyberMonoFont.current
                )
            }
            Text(
                text = candidateText,
                color = palette.textColor,
                fontSize = if (isPrimary) 21.sp else 17.5.sp,
                lineHeight = if (isPrimary) 25.sp else 21.sp,
                fontWeight = if (isPrimary) FontWeight.ExtraBold else FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

internal fun resolveCloudChipPalette(isPrimary: Boolean, visualTheme: DeckVisualTheme): CloudChipPalette =
    if (isPrimary) {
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

internal fun resolveCloudBubbleChromePalette(themeStyle: CandidateBarThemeStyle): CloudBubbleChromePalette {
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

private fun Modifier.cloudMotionTransform(motion: FingerCloudMotionState): Modifier = this
    .offset {
        motion.emergeProgress.value
        motion.animSideFraction.value
        motion.animAnchorX.value
        motion.animKeyTopY.value
        motion.animKeyBottomY.value
        IntOffset(motion.frameGeom.placement.leftPx, motion.frameGeom.placement.topPx)
    }
    .graphicsLayer {
        val placement = motion.frameGeom.placement
        val w = size.width
        val s = motion.popScale.value
        val emergeBank = (1f - motion.emergeProgress.value) *
            (if (motion.animSideFraction.value < 0.5f) -2.8f else 2.8f)
        alpha = motion.cloudAlpha.value
        scaleX = s
        scaleY = 1f + (s - 1f) * 0.86f
        rotationZ = (emergeBank + motion.animSideFraction.velocity * 0.9f).coerceIn(-4.5f, 4.5f)
        transformOrigin = TransformOrigin(
            pivotFractionX = if (w > 1f) (placement.tailTipLocalXPx / w).coerceIn(0f, 1f) else 0.5f,
            pivotFractionY = if (placement.tailPointsUp) 0f else 1f
        )
        clip = false
    }

private fun Modifier.cloudInteractionTracker(
    shieldTouches: Boolean,
    onInteractionChanged: (Boolean) -> Unit
): Modifier {
    if (!shieldTouches) return this
    return this.pointerInput(Unit) {
        try {
            awaitPointerEventScope {
                while (true) {
                    val initEvent = awaitPointerEvent(PointerEventPass.Initial)
                    val anyPressed = initEvent.changes.any { it.pressed }
                    onInteractionChanged(anyPressed)
                }
            }
        } finally {
            onInteractionChanged(false)
        }
    }
}

private fun Modifier.drawCloudBubble(
    motion: FingerCloudMotionState,
    metrics: CloudMetricsPx,
    themeStyle: CandidateBarThemeStyle,
    buffers: CloudPathBuffers
): Modifier = this.drawWithContent {
    val placement = motion.frameGeom.placement
    val w = size.width
    val h = size.height
    if (w <= 1f || h <= 1f) return@drawWithContent

    buildLivelyCloudPath(
        buffers = buffers,
        spec = CloudPathSpec(
            width = w,
            height = h,
            tailHeight = metrics.tailHeightPx,
            tailTipX = placement.tailTipLocalXPx,
            tailBaseX = placement.tailBaseCenterLocalXPx,
            tailHalfBase = metrics.tailHalfBasePx,
            tailOverlap = metrics.tailOverlapPx,
            tailPointsUp = placement.tailPointsUp
        )
    )

    drawCloudTrailDroplets(placement = placement, motion = motion, themeStyle = themeStyle)
    drawCloudElevationAndAura(cloudPath = buffers.outPath, themeStyle = themeStyle)
    drawCloudFillAndContour(cloudPath = buffers.outPath, themeStyle = themeStyle)
    this@drawWithContent.drawContent()
}

private fun DrawScope.drawCloudTrailDroplets(
    placement: EmergenceCloudPlacement,
    motion: FingerCloudMotionState,
    themeStyle: CandidateBarThemeStyle
) {
    val tipX = placement.tailTipLocalXPx
    val tipY = if (placement.tailPointsUp) 0f else size.height
    val dx = (motion.animAnchorX.value - placement.leftPx) - tipX
    val dy = (((motion.animKeyTopY.value + motion.animKeyBottomY.value) * 0.5f) - placement.topPx) - tipY
    val dist = hypot(dx, dy)
    val minDropDist = 4.dp.toPx()
    if (dist <= minDropDist) return

    val ux = dx / dist
    val uy = dy / dist
    val dropletFade = ((dist - minDropDist) / 16.dp.toPx()).coerceIn(0f, 1f)
    val chrome = resolveCloudBubbleChromePalette(themeStyle)
    val baseFill = chrome.dropletFill
    val baseRim = chrome.dropletRim
    val dropFill = baseFill.copy(alpha = baseFill.alpha * dropletFade)
    val dropRim = baseRim.copy(alpha = baseRim.alpha * dropletFade)
    val rimStrokePx = 1.75.dp.toPx()

    drawCloudDroplet(
        center = Offset(tipX + ux * minOf(10.dp.toPx(), dist * 0.38f), tipY + uy * minOf(10.dp.toPx(), dist * 0.38f)),
        radii = Size(4.0.dp.toPx(), 3.1.dp.toPx()),
        fill = dropFill,
        rim = dropRim,
        strokeWidthPx = rimStrokePx * 0.82f
    )
    drawCloudDroplet(
        center = Offset(tipX + ux * minOf(20.dp.toPx(), dist * 0.72f), tipY + uy * minOf(20.dp.toPx(), dist * 0.72f)),
        radii = Size(2.5.dp.toPx(), 2.1.dp.toPx()),
        fill = dropFill,
        rim = dropRim.copy(alpha = dropRim.alpha * 0.82f),
        strokeWidthPx = rimStrokePx * 0.72f
    )
}

private fun DrawScope.drawCloudDroplet(center: Offset, radii: Size, fill: Color, rim: Color, strokeWidthPx: Float) {
    val topLeft = Offset(center.x - radii.width, center.y - radii.height)
    val ovalSize = Size(radii.width * 2f, radii.height * 2f)
    drawOval(color = fill, topLeft = topLeft, size = ovalSize)
    drawOval(color = rim, topLeft = topLeft, size = ovalSize, style = Stroke(width = strokeWidthPx))
}

private fun DrawScope.drawCloudElevationAndAura(cloudPath: Path, themeStyle: CandidateBarThemeStyle) {
    val chrome = resolveCloudBubbleChromePalette(themeStyle)
    if (chrome.shadowColor.alpha > 0.005f) {
        val shadowDropPx = 3.dp.toPx()
        withTransform({ translate(left = 0f, top = shadowDropPx) }) {
            drawPath(
                path = cloudPath,
                color = chrome.shadowColor
            )
        }
    }
    if (!chrome.hasNeonAura) return
    val auraAlpha = (0.20f + 0.18f * themeStyle.intensity).coerceIn(0f, 0.42f)
    drawPath(
        path = cloudPath,
        brush = Brush.linearGradient(
            colors = listOf(
                NeonGlassColors.NeonCyan.copy(alpha = auraAlpha),
                NeonGlassColors.NeonPink.copy(alpha = auraAlpha * 0.9f)
            ),
            start = Offset.Zero,
            end = Offset(size.width, size.height)
        ),
        style = Stroke(
            width = 5.5.dp.toPx(),
            join = StrokeJoin.Round,
            cap = StrokeCap.Round
        )
    )
}

private fun DrawScope.drawCloudFillAndContour(cloudPath: Path, themeStyle: CandidateBarThemeStyle) {
    val w = size.width
    val h = size.height
    val chrome = resolveCloudBubbleChromePalette(themeStyle)

    // High-legibility cloud body fill
    drawPath(
        path = cloudPath,
        brush = Brush.verticalGradient(
            colors = listOf(chrome.bodyGradientTop, chrome.bodyGradientBottom),
            startY = 0f,
            endY = h
        )
    )

    // Soft crown highlight inside upper cloud domes
    clipPath(cloudPath) {
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(chrome.crownHighlightTop, Color.Transparent),
                startY = 0f,
                endY = h * 0.44f
            ),
            topLeft = Offset.Zero,
            size = size.copy(height = h * 0.46f)
        )
    }

    // Crisp dual-tone contour stroke
    drawPath(
        path = cloudPath,
        brush = Brush.linearGradient(colors = chrome.contourColors, start = Offset.Zero, end = Offset(w, h)),
        style = Stroke(width = 1.75.dp.toPx(), join = StrokeJoin.Round, cap = StrokeCap.Round)
    )
}

private fun MeasureScope.measureCloudBubbleLayout(
    measurables: List<Measurable>,
    motion: FingerCloudMotionState,
    layoutBounds: CloudBubbleLayoutBounds,
    metricsPx: CloudMetricsPx
): MeasureResult {
    val contentPlaceable = measurables[1].measure(
        Constraints(
            minWidth = metricsPx.minInnerWidthPx,
            maxWidth = metricsPx.maxInnerWidthPx,
            minHeight = 0,
            maxHeight = Constraints.Infinity
        )
    )
    val totalW = contentPlaceable.width + metricsPx.sidePadPx * 2
    val bodyH = contentPlaceable.height + metricsPx.crownPadPx + metricsPx.bellyPadPx
    val totalH = bodyH + metricsPx.tailHeightIntPx
    val shieldPlaceable = measurables[0].measure(Constraints.fixed(totalW, bodyH))
    val placement = FloatingCandidatePlacement.resolveEmergenceDockPlacement(
        originAnchorXPx = motion.originAnchor.anchorXPx,
        originKeyTopYPx = motion.originAnchor.keyTopYPx,
        originKeyBottomYPx = motion.originAnchor.keyBottomYPx,
        currentAnchorXPx = motion.animAnchorX.value,
        currentKeyTopYPx = motion.animKeyTopY.value,
        currentKeyBottomYPx = motion.animKeyBottomY.value,
        dockSideFraction = motion.animSideFraction.value,
        emergeProgress = motion.emergeProgress.value,
        terminalPaneLeftPx = layoutBounds.terminalPaneLeftPx,
        terminalPaneWidthPx = layoutBounds.terminalPaneWidthPx,
        keypadTopYPx = layoutBounds.keypadTopYPx,
        bottomClearancePx = layoutBounds.bottomClearancePx,
        containerWidthPx = layoutBounds.containerWidthPx,
        containerHeightPx = layoutBounds.containerHeightPx,
        bubbleWidthPx = totalW,
        bubbleHeightPx = totalH,
        marginPx = metricsPx.marginPx,
        dockGapPx = metricsPx.dockGapPx,
        dockLiftPx = metricsPx.dockLiftPx,
        arcPeakPx = metricsPx.arcPeakPx,
        sproutOverlapPx = metricsPx.sproutOverlapPx,
        tailEdgeInsetPx = metricsPx.tailEdgeInsetPx,
        tailBaseInsetPx = metricsPx.tailBaseInsetPx,
        avoidBounds = layoutBounds.avoidBounds,
        stackedVerticalDeck = layoutBounds.stackedVerticalDeck
    )
    motion.frameGeom.placement = placement
    if (motion.overlapsKeypadState != placement.overlapsKeypad) {
        motion.overlapsKeypadState = placement.overlapsKeypad
    }
    val bodyTopY = if (placement.tailPointsUp) metricsPx.tailHeightIntPx else 0
    val innerTopY = bodyTopY + metricsPx.crownPadPx
    return layout(totalW, totalH) {
        shieldPlaceable.placeRelative(0, bodyTopY)
        contentPlaceable.placeRelative(metricsPx.sidePadPx, innerTopY)
    }
}
