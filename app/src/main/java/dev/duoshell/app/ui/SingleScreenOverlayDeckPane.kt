/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.deck.T9SubPanel
import dev.duoshell.app.feedback.LocalKeyMotionSuppressed
import dev.duoshell.app.ime.duo.IntegratedDuoImePanel
import dev.duoshell.app.ime.duo.LocalDuoShellDuoImeHost
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.settings.DeckInputScenario
import dev.duoshell.app.settings.DeckProportionConstraints
import dev.duoshell.app.settings.KeyboardMode
import dev.duoshell.app.settings.resolveActiveInputScenario
import dev.duoshell.app.ui.components.BoundT9SymbolPanel
import dev.duoshell.app.ui.components.DeckKeypadImeOverlay
import dev.duoshell.app.ui.components.DeckKeypadImeOverlayConfig
import dev.duoshell.app.ui.components.DockedCandidateStripSlot
import dev.duoshell.app.ui.components.DualScreenOverlayControlPill
import dev.duoshell.app.ui.components.deckAuroraBackdrop
import dev.duoshell.app.ui.components.resolveSpacebarRowHeightWeights
import dev.duoshell.app.ui.components.resolveT9HiddenLeftColumnRowCount
import dev.duoshell.app.ui.dock.DeckBottomDockSeparator
import dev.duoshell.app.ui.dock.QuickToolButtonSpec
import dev.duoshell.app.ui.dock.rememberEffectiveDualScreenDockHeightsDp
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.LocalCyberMonoTypeface
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.themeSurfaceTokens

/**
 * Fullscreen fixed-geometry terminal host used once the user hides the single-screen deck.
 * Subsequent show/hide cycles slide an overlay sheet over the bottom edge and pan ONLY the
 * terminal visual layer when the live cursor would otherwise be covered — preventing PTY
 * `SIGWINCH` resize and text reflow jitter.
 */
@Composable
internal fun SingleScreenOverlayHost(
    uiState: DuoShellUiState,
    metrics: DeckViewportMetrics,
    actions: DuoShellActions,
    deckOrbitDimModifier: Modifier
) {
    val monoTypeface = LocalCyberMonoTypeface.current
    val strings = LocalAppStrings.current
    val density = LocalDensity.current
    val motionSuppressed = LocalKeyMotionSuppressed.current
    val overlayVisible = uiState.deckVisibility.singleScreenOverlayVisible
    var terminalViewportHeightPx by remember { mutableIntStateOf(0) }
    var overlaySheetHeightPx by remember { mutableIntStateOf(0) }
    val targetPanPx = resolveOverlayCursorPanPx(
        overlayVisible = overlayVisible,
        overlayHeightPx = overlaySheetHeightPx,
        viewportHeightPx = terminalViewportHeightPx,
        cursorAnchor = uiState.anchors.terminalCursorAnchor,
        clearancePx = with(density) { 12.dp.roundToPx() }
    )
    val animatedPanPx by animateFloatAsState(
        targetValue = targetPanPx,
        animationSpec = if (motionSuppressed) {
            snap()
        } else {
            tween(durationMillis = 150, easing = FastOutSlowInEasing)
        },
        label = "singleScreenOverlayCursorPan"
    )

    SharedOverlayDeckLayout(
        overlayVisible = overlayVisible,
        terminalViewportModifier = Modifier.onSizeChanged { terminalViewportHeightPx = it.height },
        terminalContent = {
            BoundCenterTerminalPane(
                uiState = uiState,
                metrics = metrics,
                typeface = monoTypeface,
                actions = actions,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { translationY = -animatedPanPx }
            )
        },
        overlayControlsContent = {
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .topOverlayControlsPadding(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DualScreenOverlayControlPill(
                    glyph = if (overlayVisible) "⌨▾" else "⌨",
                    contentDesc = if (overlayVisible) {
                        strings.deck.hideKeyboardAction
                    } else {
                        strings.deck.showKeyboardAction
                    },
                    highlighted = !overlayVisible,
                    onClick = actions.layout.onToggleDeckVisibility
                )
                if (!overlayVisible) {
                    DualScreenOverlayControlPill(
                        glyph = "📌",
                        contentDesc = strings.deck.dockKeyboardAction,
                        onClick = actions.layout.onDockSingleScreenDeck
                    )
                    DualScreenOverlayControlPill(
                        glyph = "≡",
                        contentDesc = strings.deck.dualScreenMenuAction,
                        onClick = uiState.dialogs::openQuickMenu
                    )
                }
            }
        },
        bottomOverlayContent = {
            val duoImeHost = LocalDuoShellDuoImeHost.current
            val useIntegratedDuoIme = uiState.streams.settings.keyboardMode == KeyboardMode.INTEGRATED_DUOIME &&
                duoImeHost != null
            Column(
                modifier = Modifier
                    .then(deckOrbitDimModifier)
                    .onSizeChanged { overlaySheetHeightPx = it.height }
            ) {
                val streams = uiState.streams
                if (!useIntegratedDuoIme && (streams.imeSnapshot.hasPreEdit || streams.modifiers.asciiBypassActive)) {
                    val stripHeightDp = if (streams.imeSnapshot.hasPreEdit && !streams.imeSnapshot.isExpandedWindow) {
                        DeckProportionConstraints.PORTRAIT_CANDIDATE_STRIP_HEIGHT_DP
                    } else {
                        DeckProportionConstraints.PORTRAIT_CONTROL_STRIP_HEIGHT_DP
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(stripHeightDp.dp)
                    ) {
                        DockedCandidateStripSlot(
                            imeSnapshot = streams.imeSnapshot,
                            modifiers = streams.modifiers,
                            callbacks = actions.candidate
                        )
                    }
                }
                SingleScreenOverlayDeckSheet(
                    uiState = uiState,
                    metrics = metrics,
                    actions = actions
                )
            }
        }
    )
}

@Composable
private fun SingleScreenOverlayDeckSheet(
    uiState: DuoShellUiState,
    metrics: DeckViewportMetrics,
    actions: DuoShellActions,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val visualTheme = LocalDeckVisualTheme.current
    val tokens = themeSurfaceTokens(visualTheme)
    val streams = uiState.streams
    val settings = streams.settings
    val aurora = uiState.aurora
    val screensaver = uiState.screensaver
    val effectiveAuroraEnergy = aurora.effectiveEnergy(
        suppressed = screensaver.isDeckDimmed || screensaver.isScreensaverActive
    )
    val (singleRowDockHeightDp, _) = rememberEffectiveDualScreenDockHeightsDp()
    val budget = DeckProportionConstraints.resolveSingleScreenOverlayDeckBudget(
        DeckProportionConstraints.SingleScreenOverlayBudgetRequest(
            screenWidthDp = metrics.screenWidthDp,
            screenHeightDp = metrics.screenHeightDp,
            isStreamlinedLayout = settings.isStreamlinedLayout,
            auxCollapsed = settings.streamlinedAuxCollapsed,
            dockHeightDp = singleRowDockHeightDp
        )
    )
    val sheetTouchSwallow = remember { MutableInteractionSource() }
    val duoImeHost = LocalDuoShellDuoImeHost.current
    val useIntegratedDuoIme = settings.keyboardMode == KeyboardMode.INTEGRATED_DUOIME && duoImeHost != null
    val effectiveSheetHeightDp = if (useIntegratedDuoIme) {
        maxOf(
            budget.totalSheetHeightDp,
            DeckProportionConstraints.MIN_INTEGRATED_DUOIME_HEIGHT_DP + budget.effectiveDockHeightDp + 6f
        )
    } else {
        budget.totalSheetHeightDp
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(effectiveSheetHeightDp.dp)
            .deckAuroraBackdrop(
                visualTheme = visualTheme,
                intensity = settings.neonGlassIntensity,
                auroraPhaseRad = aurora.phaseRad,
                auroraEnergy = effectiveAuroraEnergy
            )
            .clickable(interactionSource = sheetTouchSwallow, indication = null, onClick = {})
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(tokens.borderStrong)
        )

        if (settings.keyboardMode == KeyboardMode.INTEGRATED_DUOIME && duoImeHost != null) {
            IntegratedDuoImePanel(
                host = duoImeHost,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(top = DeckProportionConstraints.DUAL_SCREEN_TOP_PAD_DP.dp),
                onOpenSettings = uiState.dialogs::openSettingsDialog,
                onDismiss = actions.layout.onHideDeck
            )
        } else {
            SingleScreenOverlayKeyArea(
                uiState = uiState,
                actions = actions,
                auxHeightDp = budget.effectiveAuxHeightDp,
                activeScenario = resolveActiveInputScenario(
                    isDualScreenDeck = false,
                    isPortraitLayout = metrics.isPortraitLayout,
                    handMode = settings.handMode
                ),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(top = DeckProportionConstraints.DUAL_SCREEN_TOP_PAD_DP.dp)
            )
        }

        DeckBottomDockSeparator()

        DualScreenCompactDock(
            state = DualScreenCompactDockState(
                singleRow = budget.useSingleRowDock,
                dockHeightDp = budget.effectiveDockHeightDp,
                bayModule = DeckBayModule.NONE,
                bayExpanded = false,
                onToggleBayExpanded = {},
                sessionBindings = buildDeckSessionDockBindings(uiState, actions),
                dockState = DeckDockToolState(
                    layoutUnlocked = settings.layoutUnlocked,
                    voiceListening = uiState.voice.isListening,
                    voicePartial = uiState.voice.partialText,
                    voiceHintKind = uiState.voice.hintKind,
                    isStreamlinedLayout = settings.isStreamlinedLayout,
                    pinnedDockTools = settings.pinnedDockTools,
                    handMode = settings.handMode,
                    activeSession = streams.activeSession,
                    hideHandModeControls = metrics.isPortraitLayout
                ),
                toolCallbacks = buildDeckToolCallbacks(uiState, actions),
                showBayToggle = false,
                extraLeadingButton = QuickToolButtonSpec(
                    label = "📌",
                    accent = tokens.primaryAccent,
                    active = false,
                    weight = 0.80f,
                    onClick = actions.layout.onDockSingleScreenDeck,
                    contentDescription = strings.deck.dockKeyboardAction
                )
            )
        )
    }
}

@Composable
private fun SingleScreenOverlayKeyArea(
    uiState: DuoShellUiState,
    actions: DuoShellActions,
    auxHeightDp: Float,
    activeScenario: DeckInputScenario,
    modifier: Modifier = Modifier
) {
    val monoTypeface = LocalCyberMonoTypeface.current
    val streams = uiState.streams
    val settings = streams.settings
    val layoutConfig = streams.layoutConfig
    val modifiers = streams.modifiers
    val gridBindings = buildDeckKeyGridBindings(uiState, actions, monoTypeface)
    val auxRows = if (settings.isStreamlinedLayout) {
        layoutConfig?.streamlinedMergedAux
    } else {
        layoutConfig?.mergedAux
    }.orEmpty()
    val t9Active = settings.isT9EnabledForScenario(activeScenario)
    val showT9SymbolPanel = t9Active &&
        streams.imeSnapshot.mode == LiteSchemaMode.T9_PINYIN &&
        !modifiers.fnActive &&
        modifiers.t9SubPanel == T9SubPanel.SYMBOL
    val keypadRows = layoutConfig?.resolveOneHandedKeypadRows(
        fnActive = modifiers.fnActive,
        imeMode = streams.imeSnapshot.mode,
        oneHandedChineseT9Enabled = t9Active,
        t9SubPanel = modifiers.t9SubPanel,
        streamlined = settings.isStreamlinedLayout
    ).orEmpty()

    Box(modifier = modifier) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (auxHeightDp > 0f && auxRows.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(auxHeightDp.dp)
                        .padding(horizontal = 2.dp)
                ) {
                    BoundMultiTouchDeckGrid(
                        rows = auxRows,
                        modifiers = modifiers,
                        bindings = gridBindings
                    )
                }
            }
            if (showT9SymbolPanel) {
                BoundT9SymbolPanel(
                    activeCategory = modifiers.t9SymbolCategory,
                    heightDp = null,
                    gridBindings = gridBindings,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            } else {
                val keyRowWeights = resolveSpacebarRowHeightWeights(keypadRows)
                val t9OverlayActive = t9Active &&
                    streams.imeSnapshot.mode == LiteSchemaMode.T9_PINYIN &&
                    !modifiers.fnActive &&
                    modifiers.t9SubPanel == T9SubPanel.NONE
                val hiddenLeftRows = resolveT9HiddenLeftColumnRowCount(
                    t9ModeActive = t9OverlayActive,
                    imeSnapshot = streams.imeSnapshot
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp, vertical = 1.dp)
                ) {
                    BoundMultiTouchDeckGrid(
                        rows = keypadRows,
                        modifiers = modifiers,
                        bindings = gridBindings,
                        layoutOptions = DeckGridLayoutOptions(
                            rowHeightWeights = keyRowWeights,
                            hiddenLeftColumnRowCount = hiddenLeftRows,
                            occluded = streams.imeSnapshot.hasPreEdit && streams.imeSnapshot.isExpandedWindow
                        )
                    )
                    DeckKeypadImeOverlay(
                        config = DeckKeypadImeOverlayConfig(
                            imeSnapshot = streams.imeSnapshot,
                            t9ModeActive = t9OverlayActive,
                            rowHeightWeights = keyRowWeights
                        ),
                        callbacks = actions.candidate,
                        gridBindings = gridBindings
                    )
                }
            }
        }
    }
}
