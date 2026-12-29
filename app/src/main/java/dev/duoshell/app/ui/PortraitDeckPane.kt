/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.deck.T9SubPanel
import dev.duoshell.app.ime.duo.IntegratedDuoImePanel
import dev.duoshell.app.ime.duo.LocalDuoShellDuoImeHost
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.settings.DeckInputScenario
import dev.duoshell.app.settings.DeckProportionConstraints
import dev.duoshell.app.settings.KeyboardMode
import dev.duoshell.app.ui.components.BoundT9SymbolPanel
import dev.duoshell.app.ui.components.DeckKeypadImeOverlay
import dev.duoshell.app.ui.components.DeckKeypadImeOverlayConfig
import dev.duoshell.app.ui.components.DockedCandidateStripSlot
import dev.duoshell.app.ui.components.HorizontalZoneSplitter
import dev.duoshell.app.ui.components.deckAuroraBackdrop
import dev.duoshell.app.ui.components.liquidGlassPanel
import dev.duoshell.app.ui.components.resolveT9HiddenLeftColumnRowCount
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalCyberMonoTypeface
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.themeSurfaceTokens

@Composable
internal fun PortraitDeckLayout(
    uiState: DuoShellUiState,
    metrics: DeckViewportMetrics,
    actions: DuoShellActions,
    deckOrbitDimModifier: Modifier
) {
    val monoTypeface = LocalCyberMonoTypeface.current
    val settings = uiState.streams.settings
    val aurora = uiState.aurora
    val screensaver = uiState.screensaver
    val effectiveAuroraEnergy = aurora.effectiveEnergy(
        suppressed = screensaver.isDeckDimmed || screensaver.isScreensaverActive
    )

    SharedPortraitDeckLayout(
        bottomDeckModifier = deckOrbitDimModifier.deckAuroraBackdrop(
            visualTheme = settings.visualTheme,
            intensity = settings.neonGlassIntensity,
            auroraPhaseRad = aurora.phaseRad,
            auroraEnergy = effectiveAuroraEnergy
        ),
        terminalContent = {
            BoundCenterTerminalPane(
                uiState = uiState,
                metrics = metrics,
                typeface = monoTypeface,
                actions = actions,
                modifier = Modifier.fillMaxSize()
            )
        },
        splitterContent = {
            HorizontalZoneSplitter(
                unlocked = settings.layoutUnlocked,
                onDragDeltaDp = { dy -> actions.layout.onDragPortraitKeypadHeight(dy, metrics) },
                modifier = deckOrbitDimModifier
            )
        },
        bottomDeckContent = {
            PortraitBottomDeckContent(
                uiState = uiState,
                metrics = metrics,
                actions = actions
            )
        }
    )
}

private fun resolvePortraitIntegratedHeightDp(metrics: DeckViewportMetrics, lowerContentHeightDp: Float): Float =
    resolvePortraitIntegratedDuoImeHeightDp(
        screenHeightDp = metrics.screenHeightDp,
        lowerContentHeightDp = lowerContentHeightDp,
        effectiveBottomPaddingDp = metrics.effectiveBottomPaddingDp,
        effectiveBottomDockHeightDp = metrics.effectiveBottomDockHeightDp
    )

@Composable
private fun ColumnScope.PortraitBottomDeckContent(
    uiState: DuoShellUiState,
    metrics: DeckViewportMetrics,
    actions: DuoShellActions
) {
    val streams = uiState.streams
    val settings = streams.settings
    val monoTypeface = LocalCyberMonoTypeface.current
    val bayActions = buildDeckBayHostActions(uiState, actions)
    val gridBindings = buildDeckKeyGridBindings(uiState, actions, monoTypeface)
    val boardActive = uiState.deckVisibility.portraitBoardActive
    val duoImeHost = LocalDuoShellDuoImeHost.current
    val useIntegratedDuoIme = settings.keyboardMode == KeyboardMode.INTEGRATED_DUOIME && duoImeHost != null
    val lowerContentHeightDp = metrics.portraitAuxGridHeightDp + metrics.portraitKeypadHeightDp
    val integratedHeightDp = resolvePortraitIntegratedHeightDp(metrics, lowerContentHeightDp)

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
                onAdjustBottomPadding = { delta -> actions.layout.onAdjustBottomPadding(delta, metrics) }
            )
        }
    }

    val candidateStripActive = !boardActive &&
        !useIntegratedDuoIme &&
        (streams.imeSnapshot.hasPreEdit || streams.modifiers.asciiBypassActive)
    val stripHeightDp = if (candidateStripActive && streams.imeSnapshot.hasPreEdit && !streams.imeSnapshot.isExpandedWindow) {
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
                imeSnapshot = streams.imeSnapshot,
                modifiers = streams.modifiers,
                callbacks = actions.candidate
            )
        } else {
            PortraitControlStrip(
                settings = settings,
                boardActive = boardActive,
                onToggleBayDrawer = actions.layout.onTogglePortraitBayExpanded,
                onToggleAux = actions.layout.onToggleAuxCollapsed
            )
        }
    }

    if (boardActive) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(lowerContentHeightDp.dp)
                .padding(horizontal = 6.dp, vertical = 2.dp)
        ) {
            BoundDeckModuleBay(
                module = settings.portraitBayModule,
                onSelectModule = { target ->
                    if (target == DeckBayModule.NONE) {
                        actions.layout.onSetPortraitBayExpanded(false)
                    } else {
                        actions.layout.onSelectPortraitBayModule(target)
                    }
                },
                actions = bayActions,
                modifier = Modifier.fillMaxSize(),
                allowNone = false
            )
        }
    } else if (settings.keyboardMode == KeyboardMode.INTEGRATED_DUOIME && duoImeHost != null) {
        IntegratedDuoImePanel(
            host = duoImeHost,
            modifier = Modifier
                .fillMaxWidth()
                .height(integratedHeightDp.dp),
            onOpenSettings = uiState.dialogs::openSettingsDialog
        )
    } else {
        PortraitAuxAndKeypadSection(
            uiState = uiState,
            metrics = metrics,
            callbacks = actions.candidate,
            gridBindings = gridBindings
        )
    }

    DeckBottomDockSeparator()

    MergedDeckBottomDock(
        handMode = settings.handMode,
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
        toolCallbacks = buildDeckToolCallbacks(uiState, actions),
        dockHeight = metrics.effectiveBottomDockHeightDp.dp
    )

    Spacer(modifier = Modifier.height(metrics.effectiveBottomPaddingDp.dp))
}

@Composable
private fun PortraitAuxAndKeypadSection(
    uiState: DuoShellUiState,
    metrics: DeckViewportMetrics,
    callbacks: DeckCandidateActions,
    gridBindings: DeckKeyGridBindings
) {
    val streams = uiState.streams
    val settings = streams.settings
    val layoutConfig = streams.layoutConfig
    val modifiers = streams.modifiers

    if (metrics.portraitAuxGridHeightDp > 0f) {
        val auxRows = if (settings.isStreamlinedLayout) {
            layoutConfig?.streamlinedMergedAux
        } else {
            layoutConfig?.mergedAux
        }.orEmpty()
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(metrics.portraitAuxGridHeightDp.dp)
                .padding(horizontal = 2.dp)
        ) {
            BoundMultiTouchDeckGrid(
                rows = auxRows,
                modifiers = modifiers,
                bindings = gridBindings
            )
        }
    }

    val t9ActiveInPortrait = settings.isT9EnabledForScenario(DeckInputScenario.PORTRAIT)
    val showT9SymbolPanel = t9ActiveInPortrait &&
        streams.imeSnapshot.mode == LiteSchemaMode.T9_PINYIN &&
        !modifiers.fnActive &&
        modifiers.t9SubPanel == T9SubPanel.SYMBOL
    val keypadRows = layoutConfig?.resolveOneHandedKeypadRows(
        fnActive = modifiers.fnActive,
        imeMode = streams.imeSnapshot.mode,
        oneHandedChineseT9Enabled = t9ActiveInPortrait,
        t9SubPanel = modifiers.t9SubPanel,
        streamlined = settings.isStreamlinedLayout
    ).orEmpty()

    if (showT9SymbolPanel) {
        BoundT9SymbolPanel(
            activeCategory = modifiers.t9SymbolCategory,
            heightDp = metrics.portraitKeypadHeightDp,
            gridBindings = gridBindings
        )
    } else {
        val t9OverlayActive = t9ActiveInPortrait &&
            streams.imeSnapshot.mode == LiteSchemaMode.T9_PINYIN &&
            !modifiers.fnActive &&
            modifiers.t9SubPanel == T9SubPanel.NONE
        val hiddenLeftRows = resolveT9HiddenLeftColumnRowCount(
            t9ModeActive = t9OverlayActive,
            imeSnapshot = streams.imeSnapshot
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(metrics.portraitKeypadHeightDp.dp)
                .padding(horizontal = 2.dp, vertical = 2.dp)
        ) {
            BoundMultiTouchDeckGrid(
                rows = keypadRows,
                modifiers = modifiers,
                bindings = gridBindings,
                layoutOptions = DeckGridLayoutOptions(
                    hiddenLeftColumnRowCount = hiddenLeftRows,
                    occluded = streams.imeSnapshot.hasPreEdit && streams.imeSnapshot.isExpandedWindow
                )
            )
            DeckKeypadImeOverlay(
                config = DeckKeypadImeOverlayConfig(
                    imeSnapshot = streams.imeSnapshot,
                    t9ModeActive = t9OverlayActive
                ),
                callbacks = callbacks,
                gridBindings = gridBindings
            )
        }
    }
}

@Composable
private fun PortraitControlStrip(
    settings: AppSettings,
    boardActive: Boolean,
    onToggleBayDrawer: () -> Unit,
    onToggleAux: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val bayShort = strings.deckBayModuleShortLabel(settings.portraitBayModule)
    val bayLabel = if (boardActive) {
        strings.deck.portraitBoardReturnKeyboard
    } else {
        "${strings.deck.portraitBayExpandPrefix} · $bayShort"
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(DeckProportionConstraints.PORTRAIT_CONTROL_STRIP_HEIGHT_DP.dp)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PortraitStripPill(
            label = bayLabel,
            highlighted = boardActive,
            onClick = onToggleBayDrawer,
            modifier = Modifier.weight(1f)
        )
        if (!boardActive && settings.isStreamlinedLayout) {
            val auxLabel = if (settings.streamlinedAuxCollapsed) {
                strings.deck.auxStripRestore
            } else {
                strings.deck.auxStripCollapse
            }
            PortraitStripPill(
                label = auxLabel,
                highlighted = settings.streamlinedAuxCollapsed,
                onClick = onToggleAux,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun PortraitStripPill(label: String, highlighted: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val tokens = themeSurfaceTokens(visualTheme)
    val textColor = if (highlighted) tokens.selectedText else tokens.textSecondary
    val classicFill = if (highlighted) tokens.selectedBg else tokens.cardBg.copy(alpha = 0.72f)
    val classicBorder = if (tokens.isLight) tokens.border else Color.Transparent

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .liquidGlassPanel(
                visualTheme = visualTheme,
                intensity = intensity,
                cornerRadius = 6.dp,
                classicFill = classicFill,
                classicBorder = classicBorder,
                glassFill = NeonGlassColors.GlassCharPressed.copy(alpha = 0.44f),
                topLeftRim = NeonGlassColors.NeonCyan.copy(alpha = 0.35f),
                bottomRightRim = NeonGlassColors.NeonPinkSoft.copy(alpha = 0.25f),
                topSheenAlpha = 0.10f
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
