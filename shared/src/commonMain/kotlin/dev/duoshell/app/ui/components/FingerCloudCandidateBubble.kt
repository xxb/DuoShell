/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoshell.app.feedback.LocalKeyMotionSuppressed
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.isEink
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
fun FingerCloudCandidateBubble(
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

    val (_, platformMotionAllowed) = rememberKeyPulseMotionAllowed(motionSuppressed = false)
    val motionAllowed = !LocalKeyMotionSuppressed.current &&
        !LocalDeckVisualTheme.current.isEink &&
        platformMotionAllowed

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
            isExiting = isExiting,
            motionAllowed = motionAllowed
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
        isExiting = bodyModel.isExiting,
        motionAllowed = bodyModel.motionAllowed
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
    isExiting: Boolean,
    motionAllowed: Boolean
): FingerCloudMotionState {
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
