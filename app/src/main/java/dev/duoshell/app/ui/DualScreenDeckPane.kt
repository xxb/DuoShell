/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.deck.T9SubPanel
import dev.duoshell.app.ime.duo.IntegratedDuoImePanel
import dev.duoshell.app.ime.duo.LocalDuoShellDuoImeHost
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.settings.DeckInputScenario
import dev.duoshell.app.settings.DeckProportionConstraints
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.settings.DockToolAction
import dev.duoshell.app.settings.KeyboardMode
import dev.duoshell.app.ui.components.BoundT9SymbolPanel
import dev.duoshell.app.ui.components.DeckKeypadImeOverlay
import dev.duoshell.app.ui.components.DeckKeypadImeOverlayConfig
import dev.duoshell.app.ui.components.DockedCandidateStripSlot
import dev.duoshell.app.ui.components.deckAuroraBackdrop
import dev.duoshell.app.ui.components.liquidGlassPanel
import dev.duoshell.app.ui.components.rememberEinkHeldPressedState
import dev.duoshell.app.ui.components.resolveSpacebarRowHeightWeights
import dev.duoshell.app.ui.components.resolveT9HiddenLeftColumnRowCount
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalCyberMonoTypeface
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.isEink
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import dev.duoshell.app.ui.voice.VoiceHintKind
import dev.duoshell.terminal.TerminalPaletteSpec

@Composable
internal fun DualScreenDeckControllerLayout(
    uiState: DuoShellUiState,
    metrics: DeckViewportMetrics,
    actions: DuoShellActions,
    deckOrbitDimModifier: Modifier
) {
    val monoTypeface = LocalCyberMonoTypeface.current
    val visualTheme = LocalDeckVisualTheme.current
    val streams = uiState.streams
    val settings = streams.settings
    val layoutConfig = streams.layoutConfig
    val modifiers = streams.modifiers
    val aurora = uiState.aurora
    val screensaver = uiState.screensaver
    val effectiveAuroraEnergy = aurora.effectiveEnergy(
        suppressed = screensaver.isDeckDimmed || screensaver.isScreensaverActive
    )
    val bayActions = buildDeckBayHostActions(uiState, actions)
    val gridBindings = buildDeckKeyGridBindings(uiState, actions, monoTypeface)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(deckOrbitDimModifier)
            .deckAuroraBackdrop(
                visualTheme = visualTheme,
                intensity = settings.neonGlassIntensity,
                auroraPhaseRad = aurora.phaseRad,
                auroraEnergy = effectiveAuroraEnergy
            )
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
            .padding(top = DeckProportionConstraints.DUAL_SCREEN_TOP_PAD_DP.dp)
    ) {
        val boardActive = uiState.deckVisibility.dualScreenBoardActive
        val duoImeHost = LocalDuoShellDuoImeHost.current
        val useIntegratedDuoIme = settings.keyboardMode == KeyboardMode.INTEGRATED_DUOIME && duoImeHost != null
        val fillRemaining = boardActive || useIntegratedDuoIme || metrics.dualScreenKeypadFillsRemaining
        if (!fillRemaining) {
            Spacer(modifier = Modifier.weight(1f))
        }

        val bodyModifier = if (fillRemaining) {
            Modifier
                .weight(1f)
                .fillMaxWidth()
        } else {
            Modifier.fillMaxWidth()
        }

        if (boardActive) {
            DualScreenUtilityBoardBody(
                uiState = uiState,
                bayActions = bayActions,
                actions = actions,
                modifier = bodyModifier
            )
        } else if (settings.keyboardMode == KeyboardMode.INTEGRATED_DUOIME && duoImeHost != null) {
            IntegratedDuoImePanel(
                host = duoImeHost,
                modifier = bodyModifier,
                onOpenSettings = uiState.dialogs::openSettingsDialog
            )
        } else {
            DualScreenDeckBodyZone(
                uiState = uiState,
                metrics = metrics,
                actions = actions,
                gridBindings = gridBindings,
                modifier = bodyModifier
            )
        }

        DeckBottomDockSeparator()

        DualScreenCompactDock(
            state = DualScreenCompactDockState(
                singleRow = metrics.dualScreenSingleRowDock,
                dockHeightDp = metrics.dualScreenDockHeightDp,
                bayModule = settings.dualScreenBayModule,
                bayExpanded = boardActive,
                onToggleBayExpanded = actions.layout.onToggleDualScreenBayExpanded,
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
                    hideHandModeControls = true
                ),
                toolCallbacks = buildDeckToolCallbacks(uiState, actions)
            )
        )
    }
}

@Composable
private fun DualScreenDeckBodyZone(
    uiState: DuoShellUiState,
    metrics: DeckViewportMetrics,
    actions: DuoShellActions,
    gridBindings: DeckKeyGridBindings,
    modifier: Modifier = Modifier
) {
    val streams = uiState.streams
    val settings = streams.settings
    val layoutConfig = streams.layoutConfig
    val modifiers = streams.modifiers
    val mergedAuxRows = if (settings.isStreamlinedLayout) {
        layoutConfig?.dualScreenStreamlinedAux
    } else {
        layoutConfig?.mergedAux
    }.orEmpty()
    val t9Active = settings.isT9EnabledForScenario(DeckInputScenario.DUAL_SCREEN)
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
    val deckColumnModifier = if (metrics.dualScreenKeypadFillsRemaining) {
        Modifier.fillMaxSize()
    } else {
        Modifier.fillMaxWidth()
    }
    Box(modifier = modifier) {
        Column(modifier = deckColumnModifier) {
            DualScreenAuxAndKeypadArea(
                auxRows = mergedAuxRows,
                keypadRows = keypadRows,
                t9Active = t9Active,
                showT9SymbolPanel = showT9SymbolPanel,
                uiState = uiState,
                actions = actions,
                metrics = metrics,
                gridBindings = gridBindings
            )
        }
        val needsTopStripFallback =
            (metrics.dualScreenAuxHeightDp <= 0f || mergedAuxRows.isEmpty()) &&
                (streams.imeSnapshot.hasPreEdit || modifiers.asciiBypassActive)
        if (needsTopStripFallback) {
            val stripHeightDp = if (streams.imeSnapshot.hasPreEdit && !streams.imeSnapshot.isExpandedWindow) {
                DeckProportionConstraints.PORTRAIT_CANDIDATE_STRIP_HEIGHT_DP
            } else {
                DeckProportionConstraints.PORTRAIT_CONTROL_STRIP_HEIGHT_DP
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(stripHeightDp.dp)
            ) {
                DockedCandidateStripSlot(
                    imeSnapshot = streams.imeSnapshot,
                    modifiers = modifiers,
                    callbacks = actions.candidate
                )
            }
        }
    }
}

@Composable
private fun DualScreenUtilityBoardBody(
    uiState: DuoShellUiState,
    bayActions: DeckBayHostActions,
    actions: DuoShellActions,
    modifier: Modifier = Modifier
) {
    val settings = uiState.streams.settings
    Box(
        modifier = modifier.padding(horizontal = 4.dp, vertical = 2.dp)
    ) {
        BoundDeckModuleBay(
            module = settings.dualScreenBayModule,
            onSelectModule = { target ->
                if (target == DeckBayModule.NONE) {
                    actions.layout.onSetDualScreenBayExpanded(false)
                } else {
                    actions.layout.onSelectDualScreenBayModule(target)
                }
            },
            actions = bayActions,
            modifier = Modifier.fillMaxSize(),
            allowNone = false
        )
    }
}

internal fun resolveDualScreenCandidateStripWidthFraction(topAuxRow: List<KeySpec>): Float {
    if (topAuxRow.isEmpty()) return 1f
    val upIndex = topAuxRow.indexOfFirst { it.action == "SPECIAL:UP" }
    if (upIndex <= 0) return 1f
    val totalCols = topAuxRow.sumOf { it.span.coerceAtLeast(1) }
    if (totalCols <= 0) return 1f
    val colsBeforeUp = topAuxRow.take(upIndex).sumOf { it.span.coerceAtLeast(1) }
    return (colsBeforeUp.toFloat() / totalCols.toFloat()).coerceIn(0.60f, 1f)
}

@Composable
private fun DualScreenAuxStripZone(
    auxRows: List<List<KeySpec>>,
    auxHeightDp: Float,
    uiState: DuoShellUiState,
    actions: DuoShellActions,
    gridBindings: DeckKeyGridBindings
) {
    val streams = uiState.streams
    val modifiers = streams.modifiers
    val candidateStripFraction = resolveDualScreenCandidateStripWidthFraction(auxRows[0])
    val topStripOccludesAux = streams.imeSnapshot.hasPreEdit || modifiers.asciiBypassActive
    val hasTwoAuxRows = auxRows.size >= 2
    val topAuxRowHeightDp = if (hasTwoAuxRows) auxHeightDp * 0.5f else auxHeightDp
    val bottomHitOverhangDp = if (
        hasTwoAuxRows &&
        streams.imeSnapshot.hasPreEdit &&
        !streams.imeSnapshot.isExpandedWindow
    ) {
        minOf(6f, (auxHeightDp - topAuxRowHeightDp).coerceAtLeast(0f))
    } else {
        0f
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(auxHeightDp.dp)
            .padding(horizontal = 2.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                val occludedTopAuxActions = if (topStripOccludesAux) {
                    auxRows[0].takeWhile { it.action != "SPECIAL:UP" }.map { it.action }.toSet()
                } else {
                    emptySet()
                }
                BoundMultiTouchDeckGrid(
                    rows = listOf(auxRows[0]),
                    modifiers = modifiers,
                    bindings = gridBindings,
                    layoutOptions = DeckGridLayoutOptions(occludedActions = occludedTopAuxActions)
                )
            }
            if (hasTwoAuxRows) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    BoundMultiTouchDeckGrid(
                        rows = auxRows.drop(1),
                        modifiers = modifiers,
                        bindings = gridBindings
                    )
                }
            }
        }
        if (topStripOccludesAux) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth(candidateStripFraction)
                    .height((topAuxRowHeightDp + bottomHitOverhangDp).dp)
            ) {
                DockedCandidateStripSlot(
                    imeSnapshot = streams.imeSnapshot,
                    modifiers = modifiers,
                    callbacks = actions.candidate,
                    extraBottomHitPadDp = bottomHitOverhangDp.dp
                )
            }
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun ColumnScope.DualScreenAuxAndKeypadArea(
    auxRows: List<List<KeySpec>>,
    keypadRows: List<List<KeySpec>>,
    t9Active: Boolean,
    showT9SymbolPanel: Boolean,
    uiState: DuoShellUiState,
    actions: DuoShellActions,
    metrics: DeckViewportMetrics,
    gridBindings: DeckKeyGridBindings
) {
    val streams = uiState.streams
    val settings = streams.settings
    val modifiers = streams.modifiers
    val rowWeights = DeckProportionConstraints.resolveDualScreenRowWeights(settings.dualScreenRowHeightPreset)

    if (metrics.dualScreenAuxHeightDp > 0f && auxRows.isNotEmpty()) {
        DualScreenAuxStripZone(
            auxRows = auxRows,
            auxHeightDp = metrics.dualScreenAuxHeightDp,
            uiState = uiState,
            actions = actions,
            gridBindings = gridBindings
        )
    }

    val keypadModifier = if (metrics.dualScreenKeypadFillsRemaining) {
        Modifier
            .weight(1f)
            .fillMaxWidth()
    } else {
        Modifier
            .fillMaxWidth()
            .height(metrics.dualScreenKeypadHeightDp.dp)
    }
    if (showT9SymbolPanel) {
        BoundT9SymbolPanel(
            activeCategory = modifiers.t9SymbolCategory,
            heightDp = null,
            gridBindings = gridBindings,
            modifier = keypadModifier
        )
    } else {
        val keyRowWeights = resolveSpacebarRowHeightWeights(
            rows = keypadRows,
            spacebarRowWeight = rowWeights.spaceRowWeight
        )
        val t9OverlayActive = t9Active &&
            streams.imeSnapshot.mode == LiteSchemaMode.T9_PINYIN &&
            !modifiers.fnActive &&
            modifiers.t9SubPanel == T9SubPanel.NONE
        val hiddenLeftRows = resolveT9HiddenLeftColumnRowCount(
            t9ModeActive = t9OverlayActive,
            imeSnapshot = streams.imeSnapshot
        )
        Box(
            modifier = keypadModifier.padding(horizontal = 2.dp, vertical = 1.dp)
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

internal data class DualScreenCompactDockState(
    val singleRow: Boolean,
    val dockHeightDp: Float,
    val bayModule: DeckBayModule,
    val bayExpanded: Boolean,
    val onToggleBayExpanded: () -> Unit,
    val sessionBindings: DeckSessionDockBindings,
    val dockState: DeckDockToolState,
    val toolCallbacks: DeckDockToolCallbacks,
    val showBayToggle: Boolean = true,
    val extraLeadingButton: QuickToolButtonSpec? = null
)

@Composable
internal fun DualScreenCompactDock(state: DualScreenCompactDockState) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val observeSshSync = state.dockState.isStreamlinedLayout &&
        DockToolAction.SSH_SYNC in state.dockState.pinnedDockTools
    val sshSyncConnected = if (observeSshSync) {
        rememberSshSyncAvailable(state.dockState.activeSession)
    } else {
        false
    }
    val dockHeight = state.dockHeightDp.dp
    val displayModule = if (state.bayModule == DeckBayModule.NONE) {
        DeckBayModule.WHITEBOARD
    } else {
        state.bayModule
    }
    val bayDescription = if (state.bayExpanded) {
        strings.deck.portraitBoardReturnKeyboard
    } else {
        "${strings.deck.portraitBayExpandPrefix} · ${strings.deckBayModuleShortLabel(displayModule)}"
    }
    val baySpec = QuickToolButtonSpec(
        label = if (state.bayExpanded) "⌨" else displayModule.icon,
        accent = if (state.bayExpanded) tokens.selectedText else tokens.textUtility,
        active = state.bayExpanded,
        weight = 0.88f,
        onClick = state.onToggleBayExpanded,
        contentDescription = bayDescription
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(dockHeight)
    ) {
        val isCompactWidth = if (state.singleRow) maxWidth < 520.dp else maxWidth < 360.dp
        val toolButtons = if (state.dockState.isStreamlinedLayout) {
            buildStreamlinedDockButtonSpecs(
                isCompactWidth = isCompactWidth,
                dockState = state.dockState,
                callbacks = state.toolCallbacks,
                env = DockButtonStyleEnv(
                    tokens = tokens,
                    strings = strings,
                    sshSyncConnected = sshSyncConnected
                )
            )
        } else {
            buildMergedDockButtonSpecs(
                handMode = state.dockState.handMode,
                isCompactWidth = isCompactWidth,
                dockState = state.dockState,
                callbacks = state.toolCallbacks,
                env = MergedDockRenderEnv(tokens = tokens, strings = strings)
            )
        }
        val leadingButtons = buildList {
            state.extraLeadingButton?.let { add(it) }
            if (state.showBayToggle) {
                add(baySpec)
            }
        }
        val allButtons = leadingButtons + toolButtons

        if (state.singleRow) {
            DualScreenSingleRowDockBody(
                state = state,
                allButtons = allButtons,
                dockHeight = dockHeight,
                maxWidth = maxWidth
            )
        } else {
            DualScreenTwoRowDockBody(
                state = state,
                allButtons = allButtons,
                dockHeight = dockHeight
            )
        }
    }
}

@Composable
private fun DualScreenSingleRowDockBody(
    state: DualScreenCompactDockState,
    allButtons: List<QuickToolButtonSpec>,
    dockHeight: Dp,
    maxWidth: Dp
) {
    val rowHeight = maxOf(30.dp, dockHeight - 6.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(dockHeight)
            .padding(horizontal = 4.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        DualScreenDockSessionStrip(
            state = state,
            rowHeight = rowHeight,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        )
        Row(
            modifier = Modifier
                .widthIn(max = (maxWidth * 0.58f).coerceAtLeast(180.dp))
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (spec in allButtons) {
                QuickToolButton(
                    spec = spec,
                    modifier = Modifier.widthIn(min = 34.dp),
                    buttonHeight = rowHeight,
                    fontSizeDp = 10.5.dp,
                    horizontalPadding = 8.dp
                )
            }
        }
    }
}

@Composable
private fun DualScreenTwoRowDockBody(
    state: DualScreenCompactDockState,
    allButtons: List<QuickToolButtonSpec>,
    dockHeight: Dp
) {
    val rowHeight = maxOf(28.dp, (dockHeight - 10.dp) / 2)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(dockHeight)
            .padding(horizontal = 4.dp, vertical = 3.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)
    ) {
        DualScreenDockSessionStrip(
            state = state,
            rowHeight = rowHeight,
            modifier = Modifier
                .fillMaxWidth()
                .height(rowHeight)
        )
        DeckQuickToolbarRow(
            buttons = allButtons,
            spacing = 3.dp,
            buttonHeight = rowHeight,
            fontSizeDp = 9.5.dp
        )
    }
}

@Composable
private fun DualScreenDockSessionStrip(
    state: DualScreenCompactDockState,
    rowHeight: Dp,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        SessionHostConnectButton(
            onClick = state.toolCallbacks.onOpenHosts,
            modifier = Modifier.fillMaxHeight()
        )
        if (state.dockState.voiceListening || state.dockState.voicePartial.isNotEmpty()) {
            val voiceText = if (state.dockState.voiceHintKind != VoiceHintKind.NONE) {
                strings.voiceHintMessage(state.dockState.voiceHintKind)
            } else {
                state.dockState.voicePartial
            }
            Text(
                text = "🎙 $voiceText",
                color = tokens.infoAccent,
                fontSize = 11.sp,
                lineHeight = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        } else {
            SessionSwitcherRow(
                sessionBindings = state.sessionBindings,
                modifier = Modifier.weight(1f),
                tabHeight = rowHeight
            )
        }
    }
}

@Composable
internal fun DualScreenTerminalDisplayLayout(
    uiState: DuoShellUiState,
    metrics: DeckViewportMetrics,
    actions: DuoShellActions,
    overridePaletteSpec: TerminalPaletteSpec? = null,
    showOverlayControls: Boolean = true
) {
    val monoTypeface = LocalCyberMonoTypeface.current
    val strings = LocalAppStrings.current

    Box(modifier = Modifier.fillMaxSize()) {
        BoundCenterTerminalPane(
            uiState = uiState,
            metrics = metrics,
            typeface = monoTypeface,
            actions = actions,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)),
            overridePaletteSpec = overridePaletteSpec
        )

        if (showOverlayControls) {
            val deckHidden = uiState.deckVisibility.dualScreenDeckHidden
            val quickMenuOpen = uiState.dialogs.showQuickMenu
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .topOverlayControlsPadding(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DualScreenOverlayControlPill(
                    glyph = if (deckHidden) "⌨" else "⌨▾",
                    contentDesc = if (deckHidden) {
                        strings.deck.showKeyboardAction
                    } else {
                        strings.deck.hideKeyboardAction
                    },
                    highlighted = deckHidden,
                    onClick = actions.layout.onToggleDeckVisibility
                )
                DualScreenOverlayControlPill(
                    glyph = "⇄",
                    contentDesc = strings.deck.dualScreenSwapAction,
                    onClick = actions.layout.onSwapDualScreenRole
                )
                DualScreenOverlayControlPill(
                    glyph = "≡",
                    contentDesc = strings.deck.dualScreenMenuAction,
                    highlighted = quickMenuOpen,
                    onClick = {
                        if (quickMenuOpen) {
                            actions.onDismissQuickMenu()
                        } else {
                            uiState.dialogs.openQuickMenu()
                        }
                    }
                )
            }
        }
    }
}

@Composable
internal fun DualScreenHiddenDeckWakeSurface(uiState: DuoShellUiState, actions: DuoShellActions) {
    val strings = LocalAppStrings.current
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val tokens = themeSurfaceTokens(visualTheme)
    val isGlass = visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS
    val wakeBg = if (isGlass) NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.88f) else tokens.selectedBg
    val wakeFg = if (isGlass) NeonGlassColors.ActiveCyanInk else tokens.selectedText

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.voidBg)
    ) {
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .topOverlayControlsPadding(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DualScreenOverlayControlPill(
                glyph = "⇄",
                contentDesc = strings.deck.dualScreenSwapAction,
                onClick = actions.layout.onSwapDualScreenRole
            )
            DualScreenOverlayControlPill(
                glyph = "≡",
                contentDesc = strings.deck.dualScreenMenuAction,
                onClick = uiState.dialogs::openQuickMenu
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .widthIn(max = 360.dp)
                .clip(RoundedCornerShape(14.dp))
                .liquidGlassPanel(
                    visualTheme = visualTheme,
                    intensity = intensity,
                    cornerRadius = 14.dp,
                    classicFill = tokens.cardBg,
                    classicBorder = tokens.border,
                    glassFill = NeonGlassColors.GlassOverlay.copy(alpha = 0.84f),
                    topLeftRim = NeonGlassColors.NeonCyan.copy(alpha = 0.45f),
                    bottomRightRim = NeonGlassColors.NeonPinkSoft.copy(alpha = 0.35f),
                    topSheenAlpha = 0.14f
                )
                .padding(horizontal = 20.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = strings.deck.deckHiddenTitle,
                color = tokens.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = LocalCyberMonoFont.current
            )
            Text(
                text = strings.deck.deckHiddenHint,
                color = tokens.textSecondary,
                fontSize = 12.sp,
                fontFamily = LocalCyberMonoFont.current
            )
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(wakeBg)
                    .border(1.dp, tokens.primaryAccent, RoundedCornerShape(10.dp))
                    .clickable(onClick = actions.layout.onShowDeck)
                    .padding(horizontal = 18.dp, vertical = 9.dp)
            ) {
                Text(
                    text = "⌨ ${strings.deck.showKeyboardAction}",
                    color = wakeFg,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = LocalCyberMonoFont.current
                )
            }
        }
    }
}

private data class OverlayControlPillColors(
    val classicFill: Color,
    val classicBorder: Color,
    val glassFill: Color,
    val textColor: Color,
    val strokeWidthDp: Dp
)

private fun resolveOverlayControlPillColors(
    visualTheme: DeckVisualTheme,
    highlighted: Boolean,
    einkPressed: Boolean
): OverlayControlPillColors {
    val tokens = themeSurfaceTokens(visualTheme)
    val isGlass = visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS
    val baseFill = if (highlighted) tokens.selectedBg else tokens.cardBg.copy(alpha = 0.84f)
    val baseBorder = when {
        highlighted -> tokens.primaryAccent
        tokens.isLight -> tokens.borderStrong
        else -> tokens.border
    }
    val glassFill = if (highlighted) {
        NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.88f)
    } else {
        NeonGlassColors.GlassOverlay.copy(alpha = 0.72f)
    }
    val baseText = when {
        highlighted && isGlass -> NeonGlassColors.ActiveCyanInk
        highlighted -> tokens.selectedText
        else -> tokens.primaryAccent
    }
    if (visualTheme.isEink && einkPressed) {
        val invFill = if (highlighted) EinkMonochromeColors.PureWhite else EinkMonochromeColors.PureBlack
        val invText = if (highlighted) EinkMonochromeColors.PureBlack else EinkMonochromeColors.PureWhite
        return OverlayControlPillColors(
            classicFill = invFill,
            classicBorder = EinkMonochromeColors.PureBlack,
            glassFill = glassFill,
            textColor = invText,
            strokeWidthDp = 2.4.dp
        )
    }
    return OverlayControlPillColors(
        classicFill = baseFill,
        classicBorder = baseBorder,
        glassFill = glassFill,
        textColor = baseText,
        strokeWidthDp = 1.dp
    )
}

@Composable
internal fun DualScreenOverlayControlPill(
    glyph: String,
    contentDesc: String,
    onClick: () -> Unit,
    highlighted: Boolean = false
) {
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val interactionSource = remember { MutableInteractionSource() }
    val einkPressed = rememberEinkHeldPressedState(interactionSource, visualTheme.isEink)
    val colors = resolveOverlayControlPillColors(visualTheme, highlighted, einkPressed)

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .defaultMinSize(minWidth = 42.dp, minHeight = 38.dp)
            .clip(RoundedCornerShape(9.dp))
            .liquidGlassPanel(
                visualTheme = visualTheme,
                intensity = intensity,
                cornerRadius = 9.dp,
                classicFill = colors.classicFill,
                classicBorder = colors.classicBorder,
                glassFill = colors.glassFill,
                topLeftRim = NeonGlassColors.NeonCyan.copy(alpha = if (highlighted) 0.78f else 0.45f),
                bottomRightRim = NeonGlassColors.NeonPinkSoft.copy(alpha = if (highlighted) 0.60f else 0.30f),
                topSheenAlpha = if (highlighted) 0.24f else 0.14f,
                strokeWidthDp = colors.strokeWidthDp
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .semantics { contentDescription = contentDesc }
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Text(
            text = glyph,
            color = colors.textColor,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current
        )
    }
}

@Composable
internal fun SecondaryOledScreensaverBlackout(active: Boolean, onWake: () -> Unit, modifier: Modifier = Modifier) {
    val currentActive by rememberUpdatedState(active)
    val currentOnWake by rememberUpdatedState(onWake)
    var absorbingWakeGesture by remember { mutableStateOf(false) }
    val wakeDispatched = remember { mutableStateOf(false) }

    LaunchedEffect(active) {
        wakeDispatched.value = false
    }

    if (!active && !absorbingWakeGesture) return

    DisposableEffect(Unit) {
        onDispose {
            absorbingWakeGesture = false
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                try {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            absorbingWakeGesture = handleSecondaryWakePointerEvent(
                                event = event,
                                isActiveNow = currentActive,
                                wasAbsorbing = absorbingWakeGesture,
                                wakeDispatched = wakeDispatched,
                                onWake = currentOnWake
                            )
                        }
                    }
                } finally {
                    absorbingWakeGesture = false
                }
            }
    ) {
        if (active) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
            )
        }
    }
}

private fun handleSecondaryWakePointerEvent(
    event: PointerEvent,
    isActiveNow: Boolean,
    wasAbsorbing: Boolean,
    wakeDispatched: MutableState<Boolean>,
    onWake: () -> Unit
): Boolean {
    if (isActiveNow) {
        event.changes.forEach { it.consume() }
        val hasNewDown = event.changes.any { it.changedToDownIgnoreConsumed() }
        if (hasNewDown && !wakeDispatched.value) {
            wakeDispatched.value = true
            onWake()
        }
        val stillPressed = event.changes.any { it.pressed }
        if (!stillPressed) {
            wakeDispatched.value = false
        }
        return stillPressed
    }
    if (!wasAbsorbing) return false
    val freshGesture = event.changes.isNotEmpty() && event.changes.all { it.changedToDownIgnoreConsumed() }
    if (freshGesture) return false
    event.changes.forEach { it.consume() }
    return event.changes.any { it.pressed }
}
