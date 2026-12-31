/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import dev.duoshell.app.ui.components.deckAuroraBackdrop
import dev.duoshell.app.ui.components.resolveSpacebarRowHeightWeights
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
    val motionSuppressed = LocalKeyMotionSuppressed.current
    val overlayVisible = uiState.deckVisibility.singleScreenOverlayVisible
    var terminalViewportHeightPx by remember { mutableIntStateOf(0) }
    var overlaySheetHeightPx by remember { mutableIntStateOf(0) }
    val animatedPanPx = rememberAnimatedOverlayCursorPanPx(
        OverlayCursorPanState(
            overlayVisible = overlayVisible,
            overlayHeightPx = overlaySheetHeightPx,
            viewportHeightPx = terminalViewportHeightPx,
            cursorAnchor = uiState.anchors.terminalCursorAnchor,
            motionSuppressed = motionSuppressed
        )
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
            SharedOverlayControlPills(
                overlayVisible = overlayVisible,
                onToggleOverlay = actions.layout.onToggleDeckVisibility,
                onDockBack = actions.layout.onDockSingleScreenDeck,
                onOpenQuickMenu = uiState.dialogs::openQuickMenu,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .topOverlayControlsPadding()
            )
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
                if (!useIntegratedDuoIme) {
                    SharedOverlayCandidateStrip(
                        imeSnapshot = uiState.streams.imeSnapshot,
                        modifiers = uiState.streams.modifiers,
                        callbacks = actions.candidate
                    )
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
            val keyRowWeights = resolveSpacebarRowHeightWeights(keypadRows)
            val t9OverlayActive = t9Active &&
                streams.imeSnapshot.mode == LiteSchemaMode.T9_PINYIN &&
                !modifiers.fnActive &&
                modifiers.t9SubPanel == T9SubPanel.NONE
            SharedClassicKeypadArea(
                state = SharedClassicKeypadState(
                    keypadRows = keypadRows,
                    modifiers = modifiers,
                    imeSnapshot = streams.imeSnapshot,
                    showT9SymbolPanel = showT9SymbolPanel,
                    t9ModeActive = t9OverlayActive,
                    heightDp = null,
                    rowHeightWeights = keyRowWeights,
                    verticalPaddingDp = 1.dp
                ),
                candidateCallbacks = actions.candidate,
                gridBindings = gridBindings,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            )
        }
    }
}
