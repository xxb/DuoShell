/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.feedback.DeckKeyFeedbackPort
import dev.duoshell.app.feedback.LocalBandInstrumentConfig
import dev.duoshell.app.feedback.LocalKeyMotionSuppressed
import dev.duoshell.app.feedback.LocalKeySoundStyle
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.i18n.AppStrings
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.isEink
import dev.duoshell.terminal.PlatformTypeface
import dev.duoshell.terminal.defaultMonospaceTypeface
import kotlinx.coroutines.CoroutineScope

private class DeckGridCellLayoutInput(
    val rows: List<List<KeySpec>>,
    val gapPx: Float,
    val edgePadPx: Float,
    val rowHeightWeights: List<Float>,
    val hiddenLeftColumnRowCount: Int,
    val maxSnapDistSq: Float
)

private class DeckGridThemeEnv(
    val visualTheme: DeckVisualTheme,
    val neonGlassIntensity: Float,
    val pulseMotionAllowed: Boolean,
    val einkFeedbackAllowed: Boolean
)

private class DeckGridDrawEnv(
    val modifiers: ModifierIndicatorState,
    val theme: DeckGridThemeEnv,
    val strings: AppStrings,
    val chineseQwertySwipeDownEnglish: Boolean
)

private class DeckGridPointerStateHolder(
    val feedbackProvider: () -> DeckGridPointerFeedbackState,
    val configProvider: () -> DeckGridPointerConfig,
    val callbacksProvider: () -> DeckGridPointerCallbacks
)

/**
 * Zero-latency multi-touch ortholinear matrix rendered on a single hardware-accelerated Canvas
 * shared across Android and iOS.
 */
@Suppress("LongParameterList")
@Composable
fun MultiTouchDeckGrid(
    rows: List<List<KeySpec>>,
    modifiers: ModifierIndicatorState,
    hapticEnabled: Boolean,
    swipeUpEnabled: Boolean,
    onKeyDown: (KeySpec) -> Unit,
    onKeyUp: (KeySpec, Boolean) -> Unit,
    onKeyRepeat: (KeySpec) -> Unit,
    onKeySwipeUpAdjust: (KeySpec) -> Unit,
    typeface: PlatformTypeface? = defaultMonospaceTypeface(),
    hapticStrength: Int = 2,
    soundEnabled: Boolean = true,
    soundVolume: Float = 0.55f,
    feedbackController: DeckKeyFeedbackPort? = null,
    onStrikeContact: (() -> Unit)? = null,
    onKeyStrikeAnchor: ((KeyStrikeAnchorReport) -> Unit)? = null,
    spacebarScrubEnabled: Boolean = false,
    onCancelDeferredKey: (KeySpec) -> Boolean = { true },
    onHorizontalStep: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
    keySessionListener: MultiTouchKeySessionListener? = null,
    invertFlickDirection: Boolean = false,
    chineseQwertySwipeDownEnglish: Boolean = false,
    onKeyFlickPreviewChanged: (KeySpec, FlickDirection?) -> Unit = { _, _ -> },
    onKeyFlick: (KeySpec, FlickDirection) -> Unit = { spec, dir ->
        if (dir == FlickDirection.UP) onKeySwipeUpAdjust(spec)
    },
    rowHeightWeights: List<Float> = emptyList(),
    hiddenLeftColumnRowCount: Int = 0,
    occludedActions: Set<String> = emptySet(),
    occluded: Boolean = false
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val visualTheme = LocalDeckVisualTheme.current
    val isEinkTheme = visualTheme.isEink
    val (isUiStarted, pulseMotionAllowed) = rememberKeyPulseMotionAllowed(
        motionSuppressed = LocalKeyMotionSuppressed.current || isEinkTheme
    )
    val einkFeedbackAllowed = isEinkKeyFeedbackAllowed(isEinkTheme, isUiStarted, occluded)
    val textRenderer = rememberKeycapTextRenderer(typeface)

    var widthPx by remember { mutableIntStateOf(0) }
    var heightPx by remember { mutableIntStateOf(0) }
    var canvasPosInRoot by remember { mutableStateOf(Offset.Zero) }
    val (visuals, gamepadPressedCellIds) = rememberDeckGridVisualState(rows, pulseMotionAllowed, einkFeedbackAllowed)

    val gapPx = with(density) { resolveInterKeyGapDp(visualTheme) * this.density }
    val edgePadPx = with(density) { 4f * this.density }.coerceAtMost(gapPx)
    val maxSnapDistSq = with(density) { (10.0f * this.density).let { it * it } }
    val isLargeT9Grid = rows.size in 3..4 && rows.all { it.size <= 5 }
    val isGlassTheme = visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS
    val drawMetrics = remember(density, isGlassTheme, isEinkTheme, isLargeT9Grid, spacebarScrubEnabled) {
        buildKeycapDrawMetrics(density.density, isGlassTheme, isLargeT9Grid, spacebarScrubEnabled, isEinkTheme)
    }
    val rawHitCells = remember(rows, widthPx, heightPx, gapPx, edgePadPx, rowHeightWeights) {
        buildHitCells(rows, widthPx.toFloat(), heightPx.toFloat(), gapPx, edgePadPx, rowHeightWeights)
    }
    val hitCells = remember(rawHitCells, hiddenLeftColumnRowCount) {
        filterHiddenLeftColumnCells(rawHitCells, hiddenLeftColumnRowCount)
    }
    BindGamepadGridFeedback(
        hitCells,
        rows,
        occluded,
        occludedActions,
        gamepadPressedCellIds,
        visuals,
        pulseMotionAllowed
    )

    val themeEnv =
        DeckGridThemeEnv(visualTheme, LocalNeonGlassIntensity.current, pulseMotionAllowed, einkFeedbackAllowed)
    val pointerState = rememberDeckGridPointerState(
        feedback = DeckGridPointerFeedbackState(
            haptic = DeckGridHapticConfig(hapticEnabled, hapticStrength),
            sound = DeckGridSoundConfig(
                soundEnabled,
                soundVolume,
                LocalKeySoundStyle.current,
                LocalBandInstrumentConfig.current
            ),
            feedbackPort = feedbackController,
            platformHaptics = LocalHapticFeedback.current
        ),
        config = buildDeckGridPointerConfig(
            density,
            modifiers,
            themeEnv,
            swipeUpEnabled,
            invertFlickDirection,
            chineseQwertySwipeDownEnglish,
            spacebarScrubEnabled,
            canvasPosInRoot
        ),
        callbacks = DeckGridPointerCallbacks(
            lifecycle = DeckGridKeyLifecycleCallbacks(
                onKeyDown,
                onKeyUp,
                onKeyRepeat,
                onCancelDeferredKey,
                keySessionListener
            ),
            flick = DeckGridFlickCallbacks(
                onKeyFlickPreviewChanged,
                onKeyFlick,
                onHorizontalStep,
                onStrikeContact,
                onKeyStrikeAnchor
            )
        )
    )
    val currentHitCells by rememberUpdatedState(hitCells)
    val currentLayout by rememberUpdatedState(
        DeckGridCellLayoutInput(rows, gapPx, edgePadPx, rowHeightWeights, hiddenLeftColumnRowCount, maxSnapDistSq)
    )
    val drawEnv = DeckGridDrawEnv(modifiers, themeEnv, LocalAppStrings.current, chineseQwertySwipeDownEnglish)

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { sz ->
                widthPx = sz.width
                heightPx = sz.height
            }
            .onGloballyPositioned { coords -> canvasPosInRoot = coords.positionInRoot() }
            .deckGridPointerInput(scope, visuals, { currentHitCells }, { currentLayout }, pointerState)
    ) {
        textRenderer.configureFrame(isEinkTheme)
        drawDeckGridCells(hitCells, visuals, gamepadPressedCellIds, drawEnv, drawMetrics, textRenderer)
    }
}

@Composable
private fun rememberDeckGridPointerState(
    feedback: DeckGridPointerFeedbackState,
    config: DeckGridPointerConfig,
    callbacks: DeckGridPointerCallbacks
): DeckGridPointerStateHolder {
    val currentFeedback by rememberUpdatedState(feedback)
    val currentConfig by rememberUpdatedState(config)
    val currentCallbacks by rememberUpdatedState(callbacks)
    return remember {
        DeckGridPointerStateHolder(
            feedbackProvider = { currentFeedback },
            configProvider = { currentConfig },
            callbacksProvider = { currentCallbacks }
        )
    }
}

@Suppress("LongParameterList")
private fun buildDeckGridPointerConfig(
    density: androidx.compose.ui.unit.Density,
    modifiers: ModifierIndicatorState,
    theme: DeckGridThemeEnv,
    swipeUpEnabled: Boolean,
    invertFlickDirection: Boolean,
    chineseQwertySwipeDownEnglish: Boolean,
    spacebarScrubEnabled: Boolean,
    canvasPosInRoot: Offset
): DeckGridPointerConfig {
    val isChineseQwertyMode = modifiers.isChineseQwertyMode()
    return DeckGridPointerConfig(
        thresholds = DeckGridGestureThresholds(
            deadzonePx = with(density) { FlickGesturePhysics.DEADZONE_DP * this.density },
            swipeThresholdPx = with(density) { FlickGesturePhysics.COMMIT_THRESHOLD_DP * this.density },
            scrubThresholdPx = with(density) { 18f * this.density }
        ),
        ime = DeckGridImeContext(
            isChineseQwertyMode = isChineseQwertyMode,
            chineseQwertySwipeDownEnglish = isChineseQwertyMode && chineseQwertySwipeDownEnglish,
            isChinesePreEditMode = isChinesePreEditEligible(modifiers),
            hasChinesePreEdit = modifiers.hasChinesePreEdit
        ),
        motion = DeckGridMotionFlags(
            swipeUpEnabled = swipeUpEnabled,
            invertFlickDirection = invertFlickDirection,
            spacebarScrubEnabled = spacebarScrubEnabled,
            pulseMotionAllowed = theme.pulseMotionAllowed,
            einkFeedbackAllowed = theme.einkFeedbackAllowed
        ),
        canvasPosInRoot = canvasPosInRoot
    )
}

private fun isChinesePreEditEligible(modifiers: ModifierIndicatorState): Boolean = modifiers.isChineseMode &&
    !modifiers.asciiBypassActive &&
    !modifiers.shiftActive &&
    !modifiers.ctrlActive &&
    !modifiers.altActive &&
    !modifiers.superActive

@Composable
private fun rememberDeckGridVisualState(
    rows: List<List<KeySpec>>,
    pulseMotionAllowed: Boolean,
    einkFeedbackAllowed: Boolean
): Pair<DeckGridVisualCollections, MutableList<Int>> {
    val pressedCellIds = remember { mutableStateListOf<Int>() }
    val gamepadPressedCellIds = remember { mutableStateListOf<Int>() }
    val scrubbingCellIds = remember { mutableStateListOf<Int>() }
    val strikePulses = remember { mutableStateMapOf<Int, KeyStrikePulse>() }
    val flickProgresses = remember { mutableStateMapOf<Int, Float>() }
    val flickReleaseSprings = remember { mutableStateMapOf<Int, FlickSpringBack>() }
    val einkHoldTokens = remember { mutableStateMapOf<Int, Int>() }
    val einkLockedFlicks = remember { mutableStateMapOf<Int, FlickDirection>() }
    var nextEinkHoldToken by remember { mutableIntStateOf(0) }

    LaunchedEffect(einkFeedbackAllowed) {
        if (!einkFeedbackAllowed) {
            einkHoldTokens.clear()
            einkLockedFlicks.clear()
        }
    }
    KeyStrikePulseEffect(strikePulses, flickReleaseSprings, flickProgresses, pulseMotionAllowed)
    DisposableEffect(rows) {
        onDispose {
            pressedCellIds.clear()
            gamepadPressedCellIds.clear()
            scrubbingCellIds.clear()
            strikePulses.clear()
            flickProgresses.clear()
            flickReleaseSprings.clear()
            einkHoldTokens.clear()
            einkLockedFlicks.clear()
        }
    }
    val visuals = remember {
        DeckGridVisualCollections(
            pressedCellIds = pressedCellIds,
            scrubbingCellIds = scrubbingCellIds,
            strikePulses = strikePulses,
            flickProgresses = flickProgresses,
            flickReleaseSprings = flickReleaseSprings,
            eink = DeckGridEinkVisualState(einkHoldTokens, einkLockedFlicks) { ++nextEinkHoldToken }
        )
    }
    return visuals to gamepadPressedCellIds
}

@Suppress("LongParameterList")
@Composable
private fun BindGamepadGridFeedback(
    hitCells: List<HitCell>,
    rows: List<List<KeySpec>>,
    occluded: Boolean,
    occludedActions: Set<String>,
    gamepadPressedCellIds: MutableList<Int>,
    visuals: DeckGridVisualCollections,
    pulseMotionAllowed: Boolean
) {
    val gridToken = remember { Any() }
    val gamepadFeedback = LocalGamepadKeyFeedback.current
    val visibleActions = remember(hitCells, rows, occluded, occludedActions) {
        resolveVisibleGridActions(hitCells, rows, occluded, occludedActions)
    }
    DisposableEffect(gamepadFeedback, gridToken, visibleActions) {
        gamepadFeedback?.registerGrid(gridToken, visibleActions)
        onDispose { gamepadFeedback?.unregisterGrid(gridToken) }
    }
    GamepadKeycapPulseEffect(
        gamepadFeedback = gamepadFeedback,
        hitCells = hitCells,
        occluded = occluded,
        occludedActions = occludedActions,
        gamepadPressedCellIds = gamepadPressedCellIds,
        strikePulses = visuals.strikePulses,
        pulseMotionAllowed = pulseMotionAllowed
    )
}

private fun Modifier.deckGridPointerInput(
    scope: CoroutineScope,
    visuals: DeckGridVisualCollections,
    hitCellsProvider: () -> List<HitCell>,
    layoutProvider: () -> DeckGridCellLayoutInput,
    pointerState: DeckGridPointerStateHolder
): Modifier = pointerInput(Unit) {
    val driver = DeckGridPointerDriver(
        scope = scope,
        activeMap = HashMap<PointerId, ActivePointerSession>(),
        visuals = visuals,
        feedbackProvider = pointerState.feedbackProvider,
        configProvider = pointerState.configProvider,
        callbacksProvider = pointerState.callbacksProvider
    )
    try {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                for (change in event.changes) {
                    when {
                        change.changedToDownIgnoreConsumed() -> {
                            val layout = layoutProvider()
                            val cells = resolvePointerHitCells(hitCellsProvider(), layout, size.width, size.height)
                            findCellAt(cells, change.position, layout.maxSnapDistSq)?.let { cell ->
                                driver.handleDown(change, cell)
                            }
                        }
                        change.pressed -> driver.handleMove(change)
                        else -> driver.handleUpOrCancel(change)
                    }
                }
            }
        }
    } finally {
        driver.cancelAllActiveSessions()
    }
}

private fun resolvePointerHitCells(
    cached: List<HitCell>,
    layout: DeckGridCellLayoutInput,
    width: Int,
    height: Int
): List<HitCell> = when {
    cached.isNotEmpty() -> cached
    width > 10 && height > 10 -> filterHiddenLeftColumnCells(
        buildHitCells(
            layout.rows,
            width.toFloat(),
            height.toFloat(),
            layout.gapPx,
            layout.edgePadPx,
            layout.rowHeightWeights
        ),
        layout.hiddenLeftColumnRowCount
    )
    else -> emptyList()
}

@Suppress("LongParameterList")
private fun DrawScope.drawDeckGridCells(
    hitCells: List<HitCell>,
    visuals: DeckGridVisualCollections,
    gamepadPressedCellIds: List<Int>,
    env: DeckGridDrawEnv,
    metrics: KeycapDrawMetrics,
    textRenderer: KeycapTextRenderer
) {
    for (cell in hitCells) {
        val isCellPressed = resolveCellPressedState(
            cell.id,
            visuals.pressedCellIds,
            gamepadPressedCellIds,
            visuals.eink.einkHoldTokens,
            env.theme.einkFeedbackAllowed
        )
        val flickVisual = resolveKeycapFlickVisualState(
            env.theme.pulseMotionAllowed,
            visuals.flickProgresses[cell.id] ?: 0f,
            env.theme.einkFeedbackAllowed,
            visuals.eink.einkLockedFlicks[cell.id]
        )
        drawKeycapCell(
            cell = cell,
            state = KeycapCellState(
                isPressed = isCellPressed,
                isScrubbing = visuals.scrubbingCellIds.contains(cell.id),
                pulse = visuals.strikePulses[cell.id],
                flickProgress = flickVisual.flickProgress,
                isBinaryEinkFlick = flickVisual.isBinaryEink,
                modifiers = env.modifiers,
                visualTheme = env.theme.visualTheme,
                neonGlassIntensity = env.theme.neonGlassIntensity,
                allowPressMotion = env.theme.pulseMotionAllowed,
                strings = env.strings,
                chineseQwertySwipeDownEnglish = env.chineseQwertySwipeDownEnglish
            ),
            metrics = metrics,
            textRenderer = textRenderer
        )
    }
}

private fun resolveVisibleGridActions(
    hitCells: List<HitCell>,
    rows: List<List<KeySpec>>,
    occluded: Boolean,
    occludedActions: Set<String>
): Set<String> = when {
    occluded -> emptySet()
    hitCells.isNotEmpty() -> hitCells.mapNotNullTo(LinkedHashSet(hitCells.size)) { cell ->
        cell.spec.action.takeIf { it.isNotEmpty() && it !in occludedActions }
    }
    else -> rows.flatten().mapNotNullTo(LinkedHashSet()) { spec ->
        spec.action.takeIf { it.isNotEmpty() && it !in occludedActions }
    }
}
