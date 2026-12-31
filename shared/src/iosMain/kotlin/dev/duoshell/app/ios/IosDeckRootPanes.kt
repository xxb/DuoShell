/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.duoime.embed.ChromePolicy
import dev.duoime.embed.DuoImeKeyboard
import dev.duoime.embed.DuoImeState
import dev.duoime.embed.HostChrome
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.deck.T9SubPanel
import dev.duoshell.app.ime.duo.DuoShellTerminalInputSink
import dev.duoshell.app.ime.duo.IntegratedExtensionButtonRouter
import dev.duoshell.app.platform.DuoShellPlatformCapabilities
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.settings.DeckInputScenario
import dev.duoshell.app.settings.DeckProportionConstraints
import dev.duoshell.app.settings.KeyboardMode
import dev.duoshell.app.settings.resolveActiveInputScenario
import dev.duoshell.app.ui.BottomOffsetStepperPill
import dev.duoshell.app.ui.BoundMultiTouchDeckGrid
import dev.duoshell.app.ui.DeckOverlayAnchorState
import dev.duoshell.app.ui.OverlayCursorPanState
import dev.duoshell.app.ui.SharedClassicKeypadArea
import dev.duoshell.app.ui.SharedClassicKeypadState
import dev.duoshell.app.ui.SharedOverlayCandidateStrip
import dev.duoshell.app.ui.SharedOverlayControlPills
import dev.duoshell.app.ui.SharedOverlayDeckLayout
import dev.duoshell.app.ui.SharedPortraitDeckLayout
import dev.duoshell.app.ui.components.DeckQuickMenuCallbacks
import dev.duoshell.app.ui.components.DeckQuickMenuOverlay
import dev.duoshell.app.ui.components.DockedCandidateStripSlot
import dev.duoshell.app.ui.components.EnglishBubbleUiState
import dev.duoshell.app.ui.components.FingerCloudCandidateBubble
import dev.duoshell.app.ui.components.FloatingCandidateBar
import dev.duoshell.app.ui.components.HorizontalZoneSplitter
import dev.duoshell.app.ui.components.LocalBayAllowsNone
import dev.duoshell.app.ui.components.PortraitControlStripRow
import dev.duoshell.app.ui.components.QuickMenuDualScreenState
import dev.duoshell.app.ui.components.deckAuroraBackdrop
import dev.duoshell.app.ui.components.resolveSpacebarRowHeightWeights
import dev.duoshell.app.ui.components.resolveSupportedBayModule
import dev.duoshell.app.ui.dock.DeckBottomDockSeparator
import dev.duoshell.app.ui.dock.QuickToolButtonSpec
import dev.duoshell.app.ui.dock.SharedCompactDeckDock
import dev.duoshell.app.ui.dock.SharedCompactDeckDockState
import dev.duoshell.app.ui.dock.SharedMergedDeckBottomDock
import dev.duoshell.app.ui.dock.rememberEffectiveDualScreenDockHeightsDp
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.rememberAnimatedOverlayCursorPanPx
import dev.duoshell.app.ui.resolveFingerCloudGeometry
import dev.duoshell.app.ui.resolvePortraitIntegratedDuoImeHeightDp
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.isEink
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import dev.duoshell.terminal.TerminalCursorAnchor

@Stable
internal data class IosDuoImeEmbedBindings(
    val duoImeState: DuoImeState,
    val terminalSink: DuoShellTerminalInputSink,
    val chromePolicy: ChromePolicy,
    val hostChrome: HostChrome,
    val extensionRouter: IntegratedExtensionButtonRouter
)

@Immutable
internal data class IosQuickMenuHostState(
    val settings: AppSettings,
    val isTerminalEink: Boolean,
    val deckVisible: Boolean,
    val singleScreenOverlayActive: Boolean,
    val activeScenario: DeckInputScenario
)

/**
 * Full-parity iOS portrait single-screen deck supporting both Integrated DuoIME and Classic/T9
 * ortholinear keyboards, draggable splitter, bottom lift stepper, and unified bottom thumb dock.
 * Reads `auroraMotion` strictly inside [IosPortraitBottomDeckBody] so decay frames never recompose
 * the terminal viewport.
 */
@Composable
internal fun IosPortraitDeckPane(
    ctx: IosDeckSharedPaneContext,
    renderTerminal: @Composable (Modifier, Float, ((Int) -> Unit)?) -> Unit
) {
    val settings = ctx.settings
    val metrics = ctx.metrics
    SharedPortraitDeckLayout(
        bottomDeckModifier = Modifier.iosDeckDim(ctx),
        terminalContent = {
            renderTerminal(Modifier.fillMaxSize(), 0f, null)
        },
        splitterContent = {
            HorizontalZoneSplitter(
                unlocked = settings.layoutUnlocked,
                onDragDeltaDp = { dy -> ctx.layoutActions.onDragPortraitKeypadHeight(dy, metrics) },
                modifier = Modifier.iosDeckDim(ctx)
            )
        },
        bottomDeckContent = {
            IosPortraitBottomDeckBody(ctx)
        }
    )
}

@Composable
private fun IosPortraitBottomDeckBody(ctx: IosDeckSharedPaneContext) {
    val settings = ctx.settings
    val metrics = ctx.metrics
    val useIntegratedDuoIme = ctx.effectiveKeyboardMode == KeyboardMode.INTEGRATED_DUOIME
    val lowerContentHeightDp = metrics.portraitAuxGridHeightDp + metrics.portraitKeypadHeightDp
    val integratedHeightDp = resolvePortraitIntegratedDuoImeHeightDp(
        screenHeightDp = metrics.screenHeightDp,
        lowerContentHeightDp = lowerContentHeightDp,
        effectiveBottomPaddingDp = metrics.effectiveBottomPaddingDp,
        effectiveBottomDockHeightDp = metrics.effectiveBottomDockHeightDp
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .deckAuroraBackdrop(
                visualTheme = settings.visualTheme,
                intensity = settings.neonGlassIntensity,
                auroraPhaseRad = ctx.auroraMotion.phaseRad,
                auroraEnergy = ctx.effectiveAuroraEnergy()
            )
    ) {
        if (metrics.portraitShowStepper) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(DeckProportionConstraints.PORTRAIT_STEPPER_HEIGHT_DP.dp)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                contentAlignment = Alignment.Center
            ) {
                BottomOffsetStepperPill(
                    bottomPaddingDp = metrics.effectiveBottomPaddingDp,
                    onAdjustBottomPadding = { delta -> ctx.layoutActions.onAdjustBottomPadding(delta, metrics) }
                )
            }
        }
        IosPortraitStripSlot(ctx, boardActive = ctx.portraitBoardActive, useIntegratedDuoIme)
        if (ctx.portraitBoardActive) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(lowerContentHeightDp.dp)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                CompositionLocalProvider(LocalBayAllowsNone provides false) {
                    IosDeckModuleBay(
                        module = settings.portraitBayModule,
                        onSelectModule = { target ->
                            if (target == DeckBayModule.NONE) {
                                ctx.layoutActions.onSetPortraitBayExpanded(false)
                            } else {
                                ctx.layoutActions.onSelectPortraitBayModule(target)
                            }
                        },
                        ctx = ctx,
                        defaultFallbackModule = DeckBayModule.WHITEBOARD,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        } else if (useIntegratedDuoIme) {
            DuoImeKeyboard(
                state = ctx.imeBindings.duoImeState,
                sink = ctx.imeBindings.terminalSink,
                chromePolicy = ctx.imeBindings.chromePolicy,
                hostChrome = ctx.imeBindings.hostChrome,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(integratedHeightDp.dp)
            )
        } else {
            IosPortraitClassicSection(ctx)
        }
        DeckBottomDockSeparator()
        SharedMergedDeckBottomDock(
            handMode = settings.handMode,
            sessionDockState = ctx.sessionDockState,
            dockToolState = ctx.dockToolState.copy(hideHandModeControls = true),
            toolCallbacks = ctx.dockToolCallbacks,
            dockHeight = metrics.effectiveBottomDockHeightDp.dp
        )
        Spacer(modifier = Modifier.height(metrics.effectiveBottomPaddingDp.dp))
    }
}

@Composable
private fun IosPortraitStripSlot(ctx: IosDeckSharedPaneContext, boardActive: Boolean, useIntegratedDuoIme: Boolean) {
    val settings = ctx.settings
    val candidateStripActive = !boardActive &&
        !useIntegratedDuoIme &&
        (ctx.imeSnapshot.hasPreEdit || ctx.modifiers.asciiBypassActive)
    val strings = LocalAppStrings.current
    val stripHeightDp = if (candidateStripActive && ctx.imeSnapshot.hasPreEdit && !ctx.imeSnapshot.isExpandedWindow) {
        DeckProportionConstraints.PORTRAIT_CANDIDATE_STRIP_HEIGHT_DP
    } else {
        DeckProportionConstraints.PORTRAIT_CONTROL_STRIP_HEIGHT_DP
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(stripHeightDp.dp)
    ) {
        if (candidateStripActive) {
            DockedCandidateStripSlot(
                imeSnapshot = ctx.imeSnapshot,
                modifiers = ctx.modifiers,
                callbacks = ctx.candidateCallbacks
            )
        } else {
            val bayShort = strings.deckBayModuleShortLabel(
                resolveSupportedBayModule(
                    requested = settings.portraitBayModule,
                    capabilities = DuoShellPlatformCapabilities.IosDefault,
                    allowNone = false,
                    fallback = DeckBayModule.WHITEBOARD
                )
            )
            val bayLabel = if (boardActive) {
                strings.deck.portraitBoardReturnKeyboard
            } else {
                "${strings.deck.portraitBayExpandPrefix} · $bayShort"
            }
            val showAuxToggle = !boardActive && settings.isStreamlinedLayout
            val auxLabel = if (settings.streamlinedAuxCollapsed) {
                strings.deck.auxStripRestore
            } else {
                strings.deck.auxStripCollapse
            }
            PortraitControlStripRow(
                primaryLabel = bayLabel,
                primaryHighlighted = boardActive,
                onPrimaryClick = ctx.layoutActions.onTogglePortraitBayExpanded,
                secondaryLabel = if (showAuxToggle) auxLabel else null,
                secondaryHighlighted = settings.streamlinedAuxCollapsed,
                onSecondaryClick = if (showAuxToggle) ctx.layoutActions.onToggleAuxCollapsed else null
            )
        }
    }
}

@Composable
private fun IosPortraitClassicSection(ctx: IosDeckSharedPaneContext) {
    val settings = ctx.settings
    val metrics = ctx.metrics
    val layoutConfig = ctx.layoutConfig
    if (metrics.portraitAuxGridHeightDp > 0f) {
        val auxRows = if (settings.isStreamlinedLayout) {
            layoutConfig?.streamlinedMergedAux
        } else {
            layoutConfig?.mergedAux
        }.orEmpty()
        if (auxRows.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(metrics.portraitAuxGridHeightDp.dp)
                    .padding(horizontal = 2.dp)
            ) {
                BoundMultiTouchDeckGrid(
                    rows = auxRows,
                    modifiers = ctx.modifiers,
                    bindings = ctx.gridBindings
                )
            }
        }
    }
    val t9Enabled = settings.isT9EnabledForScenario(DeckInputScenario.PORTRAIT)
    val t9Active = t9Enabled && ctx.imeSnapshot.mode == LiteSchemaMode.T9_PINYIN && !ctx.modifiers.fnActive
    val keypadRows = layoutConfig?.resolveOneHandedKeypadRows(
        fnActive = ctx.modifiers.fnActive,
        imeMode = ctx.imeSnapshot.mode,
        oneHandedChineseT9Enabled = t9Enabled,
        t9SubPanel = ctx.modifiers.t9SubPanel,
        streamlined = settings.isStreamlinedLayout
    ).orEmpty()
    SharedClassicKeypadArea(
        state = SharedClassicKeypadState(
            keypadRows = keypadRows,
            modifiers = ctx.modifiers,
            imeSnapshot = ctx.imeSnapshot,
            showT9SymbolPanel = t9Active && ctx.modifiers.t9SubPanel == T9SubPanel.SYMBOL,
            t9ModeActive = t9Active && ctx.modifiers.t9SubPanel == T9SubPanel.NONE,
            heightDp = metrics.portraitKeypadHeightDp
        ),
        candidateCallbacks = ctx.candidateCallbacks,
        gridBindings = ctx.gridBindings
    )
}

@Immutable
internal data class IosOverlayPaneActions(
    val onToggleOverlayKeyboard: () -> Unit,
    val onDockOverlayBack: () -> Unit,
    val onOpenQuickMenu: () -> Unit
)

/**
 * Full-parity iOS fullscreen overlay deck sliding over the bottom edge with zero-PTY-resize GPU
 * cursor panning and compact single/two-row dock.
 */
@Composable
internal fun IosOverlayDeckPane(
    overlayKeyboardVisible: Boolean,
    cursorAnchor: TerminalCursorAnchor?,
    ctx: IosDeckSharedPaneContext,
    actions: IosOverlayPaneActions,
    renderTerminal: @Composable (Modifier, Float, ((Int) -> Unit)?) -> Unit
) {
    val visualTheme = LocalDeckVisualTheme.current
    var terminalOnlyHeightPx by remember { mutableIntStateOf(0) }
    var overlaySheetHeightPx by remember { mutableIntStateOf(0) }
    val animatedPanPx = rememberAnimatedOverlayCursorPanPx(
        OverlayCursorPanState(
            overlayVisible = overlayKeyboardVisible,
            overlayHeightPx = overlaySheetHeightPx,
            viewportHeightPx = terminalOnlyHeightPx,
            cursorAnchor = cursorAnchor,
            motionSuppressed = visualTheme.isEink
        )
    )
    val useIntegratedDuoIme = ctx.effectiveKeyboardMode == KeyboardMode.INTEGRATED_DUOIME

    SharedOverlayDeckLayout(
        overlayVisible = overlayKeyboardVisible,
        terminalViewportModifier = Modifier.windowInsetsPadding(
            WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
        ),
        terminalContent = {
            renderTerminal(Modifier.fillMaxSize(), animatedPanPx) { heightPx ->
                terminalOnlyHeightPx = heightPx
            }
        },
        overlayControlsContent = {
            SharedOverlayControlPills(
                overlayVisible = overlayKeyboardVisible,
                onToggleOverlay = actions.onToggleOverlayKeyboard,
                onDockBack = actions.onDockOverlayBack,
                onOpenQuickMenu = actions.onOpenQuickMenu,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.End))
                    .padding(top = 8.dp, end = 10.dp)
            )
        },
        bottomOverlayContent = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { overlaySheetHeightPx = it.height }
                    .iosDeckDim(ctx)
            ) {
                if (!useIntegratedDuoIme) {
                    SharedOverlayCandidateStrip(ctx.imeSnapshot, ctx.modifiers, ctx.candidateCallbacks)
                }
                IosOverlayDeckSheet(ctx, useIntegratedDuoIme, actions.onDockOverlayBack)
            }
        }
    )
}

@Composable
private fun IosOverlayDeckSheet(
    ctx: IosDeckSharedPaneContext,
    useIntegratedDuoIme: Boolean,
    onDockOverlayBack: () -> Unit
) {
    val strings = LocalAppStrings.current
    val visualTheme = LocalDeckVisualTheme.current
    val tokens = themeSurfaceTokens(visualTheme)
    val settings = ctx.settings
    val metrics = ctx.metrics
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
    val effectiveSheetHeightDp = if (useIntegratedDuoIme) {
        maxOf(
            budget.totalSheetHeightDp,
            DeckProportionConstraints.MIN_INTEGRATED_DUOIME_HEIGHT_DP + budget.effectiveDockHeightDp + 6f
        )
    } else {
        budget.totalSheetHeightDp
    }
    val sheetTouchSwallow = remember { MutableInteractionSource() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .deckAuroraBackdrop(
                visualTheme = visualTheme,
                intensity = settings.neonGlassIntensity,
                auroraPhaseRad = ctx.auroraMotion.phaseRad,
                auroraEnergy = ctx.effectiveAuroraEnergy()
            )
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
            )
            .height(effectiveSheetHeightDp.dp)
            .clickable(interactionSource = sheetTouchSwallow, indication = null, onClick = {})
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(tokens.borderStrong)
        )
        if (useIntegratedDuoIme) {
            DuoImeKeyboard(
                state = ctx.imeBindings.duoImeState,
                sink = ctx.imeBindings.terminalSink,
                chromePolicy = ctx.imeBindings.chromePolicy,
                hostChrome = ctx.imeBindings.hostChrome,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(top = DeckProportionConstraints.DUAL_SCREEN_TOP_PAD_DP.dp)
            )
        } else {
            IosOverlayClassicKeyArea(
                ctx = ctx,
                auxHeightDp = budget.effectiveAuxHeightDp,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(top = DeckProportionConstraints.DUAL_SCREEN_TOP_PAD_DP.dp)
            )
        }
        DeckBottomDockSeparator()
        SharedCompactDeckDock(
            state = SharedCompactDeckDockState(
                singleRow = budget.useSingleRowDock,
                dockHeightDp = budget.effectiveDockHeightDp,
                bayModule = DeckBayModule.NONE,
                bayExpanded = false,
                sessionDockState = ctx.sessionDockState,
                dockToolState = ctx.dockToolState.copy(hideHandModeControls = metrics.isPortraitLayout),
                toolCallbacks = ctx.dockToolCallbacks,
                showBayToggle = false,
                extraLeadingButton = QuickToolButtonSpec(
                    label = "📌",
                    accent = tokens.primaryAccent,
                    active = false,
                    weight = 0.80f,
                    onClick = onDockOverlayBack,
                    contentDescription = strings.deck.dockKeyboardAction
                )
            )
        )
    }
}

@Composable
private fun IosOverlayClassicKeyArea(ctx: IosDeckSharedPaneContext, auxHeightDp: Float, modifier: Modifier = Modifier) {
    val settings = ctx.settings
    val layoutConfig = ctx.layoutConfig
    val auxRows = if (settings.isStreamlinedLayout) {
        layoutConfig?.streamlinedMergedAux
    } else {
        layoutConfig?.mergedAux
    }.orEmpty()
    val scenario = resolveActiveInputScenario(
        isDualScreenDeck = false,
        isPortraitLayout = ctx.metrics.isPortraitLayout,
        handMode = settings.handMode
    )
    val t9Enabled = settings.isT9EnabledForScenario(scenario)
    val t9Active = t9Enabled && ctx.imeSnapshot.mode == LiteSchemaMode.T9_PINYIN && !ctx.modifiers.fnActive
    val keypadRows = layoutConfig?.resolveOneHandedKeypadRows(
        fnActive = ctx.modifiers.fnActive,
        imeMode = ctx.imeSnapshot.mode,
        oneHandedChineseT9Enabled = t9Enabled,
        t9SubPanel = ctx.modifiers.t9SubPanel,
        streamlined = settings.isStreamlinedLayout
    ).orEmpty()

    Column(modifier = modifier) {
        if (auxHeightDp > 0f && auxRows.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(auxHeightDp.dp)
                    .padding(horizontal = 2.dp)
            ) {
                BoundMultiTouchDeckGrid(
                    rows = auxRows,
                    modifiers = ctx.modifiers,
                    bindings = ctx.gridBindings
                )
            }
        }
        SharedClassicKeypadArea(
            state = SharedClassicKeypadState(
                keypadRows = keypadRows,
                modifiers = ctx.modifiers,
                imeSnapshot = ctx.imeSnapshot,
                showT9SymbolPanel = t9Active && ctx.modifiers.t9SubPanel == T9SubPanel.SYMBOL,
                t9ModeActive = t9Active && ctx.modifiers.t9SubPanel == T9SubPanel.NONE,
                heightDp = null,
                rowHeightWeights = resolveSpacebarRowHeightWeights(keypadRows),
                verticalPaddingDp = 1.dp
            ),
            candidateCallbacks = ctx.candidateCallbacks,
            gridBindings = ctx.gridBindings,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        )
    }
}

@Composable
internal fun IosCandidateOverlays(
    ctx: IosDeckSharedPaneContext,
    anchors: DeckOverlayAnchorState,
    englishBubbleState: EnglishBubbleUiState,
    deckVisible: Boolean,
    isSingleScreenOverlay: Boolean
) {
    val metrics = ctx.metrics
    val settings = ctx.settings
    val showFloating = ctx.effectiveKeyboardMode == KeyboardMode.CLASSIC &&
        !metrics.isPortraitLayout &&
        !isSingleScreenOverlay
    if (showFloating) {
        val terminalPaneWidthPx = if (anchors.terminalPaneWidthPx > 0) {
            anchors.terminalPaneWidthPx
        } else {
            metrics.containerWidthPx
        }
        FloatingCandidateBar(
            imeSnapshot = ctx.imeSnapshot,
            chineseBadge = ctx.modifiers.chineseBadge,
            containerWidthPx = metrics.containerWidthPx,
            containerHeightPx = metrics.containerHeightPx,
            savedNormX = settings.candidateOverlayNormX,
            savedNormY = settings.candidateOverlayNormY,
            cursorFollowEnabled = settings.candidateCursorFollow,
            asciiBypassActive = ctx.modifiers.asciiBypassActive,
            terminalCursorAnchor = anchors.terminalCursorAnchor,
            terminalPaneLeftPx = anchors.terminalPaneLeftPx,
            terminalPaneTopPx = anchors.terminalPaneTopPx,
            terminalPaneWidthPx = terminalPaneWidthPx,
            onSaveNormalizedPosition = ctx.candidateCallbacks.onSaveNormalizedPosition,
            onToggleCursorFollow = ctx.candidateCallbacks.onToggleCursorFollow,
            onDisableCursorFollowOnDrag = ctx.candidateCallbacks.onDisableCursorFollowOnDrag,
            onSelectCandidate = ctx.candidateCallbacks.onSelectCandidate,
            onSelectSyllableFilter = ctx.candidateCallbacks.onSelectSyllableFilter,
            onUnlockSyllablesFrom = ctx.candidateCallbacks.onUnlockSyllablesFrom,
            onPrevPage = ctx.candidateCallbacks.onPrevPage,
            onNextPage = ctx.candidateCallbacks.onNextPage,
            onToggleExpanded = ctx.candidateCallbacks.onToggleExpanded,
            onBackspacePreEdit = ctx.candidateCallbacks.onBackspacePreEdit,
            onToggleScheme = ctx.candidateCallbacks.onToggleScheme,
            onToggleVariant = ctx.candidateCallbacks.onToggleVariant,
            onClearPreEdit = ctx.candidateCallbacks.onClearPreEdit,
            onUpdateCandidateRowWidthBudget = ctx.candidateCallbacks.onUpdateCandidateRowWidthBudget,
            onBoundsChanged = anchors::updateFloatingBarBounds
        )
    } else {
        LaunchedEffect(Unit) { anchors.updateFloatingBarBounds(null) }
    }

    if (ctx.effectiveKeyboardMode != KeyboardMode.CLASSIC || !deckVisible) return
    val showChineseCloud = showFloating && settings.thumbCandidateStripEnabled && ctx.imeSnapshot.hasPreEdit
    val showEnglishCloud = !ctx.imeSnapshot.hasPreEdit &&
        ctx.imeSnapshot.mode == LiteSchemaMode.ENGLISH &&
        settings.englishKeyBubbleEnabled &&
        englishBubbleState.isVisible
    if (!showChineseCloud && !showEnglishCloud) return
    val geometry = resolveFingerCloudGeometry(settings, anchors, metrics, LocalDensity.current)
    FingerCloudCandidateBubble(
        imeSnapshot = ctx.imeSnapshot,
        anchor = geometry.anchor,
        containerWidthPx = metrics.containerWidthPx,
        containerHeightPx = metrics.containerHeightPx,
        maxBubbleWidthDp = geometry.maxBubbleWidthDp,
        onSelectCandidate = ctx.candidateCallbacks.onSelectCandidate,
        terminalPaneLeftPx = geometry.terminalPaneLeftPx,
        terminalPaneWidthPx = geometry.terminalPaneWidthPx,
        keypadTopYPx = geometry.keypadTopYPx,
        bottomClearancePx = geometry.bottomClearancePx,
        avoidBounds = anchors.floatingBarBounds,
        englishBubbleState = englishBubbleState,
        englishBubbleEnabled = settings.englishKeyBubbleEnabled,
        stackedVerticalDeck = geometry.stackedVerticalDeck
    )
}

@Immutable
internal data class IosQuickMenuActions(
    val layoutActions: IosDeckLayoutActions,
    val onToggleDeckVisibility: () -> Unit,
    val onDockSingleScreenDeck: () -> Unit,
    val onTriggerEinkRefresh: () -> Unit,
    val onEnterScreensaver: () -> Unit,
    val onOpenSettings: () -> Unit,
    val onDismiss: () -> Unit
)

@Composable
internal fun IosRootQuickMenuOverlay(state: IosQuickMenuHostState, actions: IosQuickMenuActions) {
    val callbacks = remember(actions, state.activeScenario) {
        DeckQuickMenuCallbacks(
            onSelectLayoutStyle = actions.layoutActions.onSelectLayoutStyle,
            onToggleAuxCollapsed = actions.layoutActions.onToggleAuxCollapsed,
            onTogglePinTool = actions.layoutActions.onTogglePinTool,
            onToggleDeckVisibility = actions.onToggleDeckVisibility,
            onDockSingleScreenDeck = actions.onDockSingleScreenDeck,
            onTriggerEinkRefresh = actions.onTriggerEinkRefresh,
            onToggleScenarioT9 = { actions.layoutActions.onToggleScenarioT9(state.activeScenario) },
            onSelectKeyboardMode = actions.layoutActions.onSelectKeyboardMode,
            onToggleLayoutLock = actions.layoutActions.onToggleLayoutLock,
            onCycleHandMode = actions.layoutActions.onCycleHandMode,
            onEnterScreensaver = actions.onEnterScreensaver,
            onOpenSshSync = {},
            onOpenSettings = actions.onOpenSettings,
            onDismiss = actions.onDismiss
        )
    }
    DeckQuickMenuOverlay(
        settings = state.settings,
        sshSyncAvailable = false,
        callbacks = callbacks,
        dualScreen = QuickMenuDualScreenState(
            available = false,
            active = false,
            activeTerminalEink = state.isTerminalEink,
            deckVisible = state.deckVisible,
            singleScreenOverlayActive = state.singleScreenOverlayActive,
            activeScenario = state.activeScenario
        ),
        capabilities = DuoShellPlatformCapabilities.IosDefault
    )
}
