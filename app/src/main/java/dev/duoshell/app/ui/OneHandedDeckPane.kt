/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import android.graphics.Typeface
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.deck.T9SubPanel
import dev.duoshell.app.feedback.LocalBandInstrumentConfig
import dev.duoshell.app.feedback.LocalKeySoundStyle
import dev.duoshell.app.ime.duo.IntegratedDuoImePanel
import dev.duoshell.app.ime.duo.LocalDuoShellDuoImeHost
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DeckInputScenario
import dev.duoshell.app.settings.DeckProportionConstraints
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.settings.DockToolAction
import dev.duoshell.app.settings.KeyboardMode
import dev.duoshell.app.ssh.ShellSession
import dev.duoshell.app.ui.components.BoundT9SymbolPanel
import dev.duoshell.app.ui.components.DeckKeypadImeOverlay
import dev.duoshell.app.ui.components.DeckKeypadImeOverlayConfig
import dev.duoshell.app.ui.components.HorizontalZoneSplitter
import dev.duoshell.app.ui.components.LocalSideRailMotionSuppressed
import dev.duoshell.app.ui.components.ModifierIndicatorState
import dev.duoshell.app.ui.components.OneHandedSideRail
import dev.duoshell.app.ui.components.deckAuroraBackdrop
import dev.duoshell.app.ui.components.liquidGlassPanel
import dev.duoshell.app.ui.components.resolveT9HiddenLeftColumnRowCount
import dev.duoshell.app.ui.i18n.AppStrings
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.DeckSurfaceTokens
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.isEink
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import dev.duoshell.app.ui.voice.VoiceHintKind

private data class MergedOneHandedColumnState(
    val handMode: DeckHandMode,
    val widthDp: Float,
    val effectiveKeypadHeightDp: Float,
    val bottomDockHeightDp: Float,
    val bottomPaddingDp: Float,
    val layoutUnlocked: Boolean,
    val visualTheme: DeckVisualTheme,
    val neonGlassIntensity: Float,
    val isStreamlinedLayout: Boolean = false,
    val auxCollapsed: Boolean = false,
    val pinnedDockTools: List<DockToolAction> = emptyList(),
    val activeSession: ShellSession? = null,
    val mergedAuxRows: List<List<KeySpec>>,
    val mergedKeypadRows: List<List<KeySpec>>,
    val showT9SymbolPanel: Boolean,
    val t9LeftRailActive: Boolean = false,
    val imeSnapshot: LiteEngineSnapshot = LiteEngineSnapshot(),
    val modifiers: ModifierIndicatorState,
    val primaryBayModule: DeckBayModule,
    val onSelectPrimaryBayModule: (DeckBayModule) -> Unit,
    val onToggleAuxCollapsed: () -> Unit = {},
    val onAdjustBottomPadding: (Float) -> Unit,
    val onDragKeypadHeight: (Float) -> Unit,
    val keyboardMode: KeyboardMode = KeyboardMode.INTEGRATED_DUOIME,
    val onOpenSettings: () -> Unit = {}
)

private data class MergedOneHandedColumnDeps(
    val voice: VoiceInputUiState,
    val bayActions: DeckBayHostActions,
    val gridBindings: DeckKeyGridBindings,
    val sessionBindings: DeckSessionDockBindings,
    val toolCallbacks: DeckDockToolCallbacks,
    val candidateCallbacks: DeckCandidateActions
)

@Composable
internal fun BoundMergedOneHandedDeckColumn(
    uiState: DuoShellUiState,
    metrics: DeckViewportMetrics,
    typeface: Typeface?,
    actions: DuoShellActions,
    modifier: Modifier = Modifier
) {
    val streams = uiState.streams
    val settings = streams.settings
    val layoutConfig = streams.layoutConfig
    val modifiers = streams.modifiers
    val scenario = if (settings.handMode == DeckHandMode.LEFT_ONE_HANDED) {
        DeckInputScenario.LEFT_ONE_HANDED
    } else {
        DeckInputScenario.RIGHT_ONE_HANDED
    }
    val oneHandedT9 = settings.isT9EnabledForScenario(scenario)
    val showT9SymbolPanel = oneHandedT9 &&
        streams.imeSnapshot.mode == LiteSchemaMode.T9_PINYIN &&
        !modifiers.fnActive &&
        modifiers.t9SubPanel == T9SubPanel.SYMBOL
    val mergedKeypadRows = layoutConfig?.resolveOneHandedKeypadRows(
        fnActive = modifiers.fnActive,
        imeMode = streams.imeSnapshot.mode,
        oneHandedChineseT9Enabled = oneHandedT9,
        t9SubPanel = modifiers.t9SubPanel,
        streamlined = settings.isStreamlinedLayout
    ).orEmpty()
    val mergedAuxRows = if (settings.isStreamlinedLayout) {
        layoutConfig?.streamlinedMergedAux
    } else {
        layoutConfig?.mergedAux
    }.orEmpty()

    MergedOneHandedDeckColumn(
        columnState = MergedOneHandedColumnState(
            handMode = settings.handMode,
            widthDp = metrics.effectiveOneHandedWidthDp,
            effectiveKeypadHeightDp = metrics.effectiveKeypadHeightDp,
            bottomDockHeightDp = metrics.effectiveBottomDockHeightDp,
            bottomPaddingDp = metrics.effectiveBottomPaddingDp,
            layoutUnlocked = settings.layoutUnlocked,
            visualTheme = settings.visualTheme,
            neonGlassIntensity = settings.neonGlassIntensity,
            isStreamlinedLayout = settings.isStreamlinedLayout,
            auxCollapsed = settings.streamlinedAuxCollapsed,
            pinnedDockTools = settings.pinnedDockTools,
            activeSession = streams.activeSession,
            mergedAuxRows = mergedAuxRows,
            mergedKeypadRows = mergedKeypadRows,
            showT9SymbolPanel = showT9SymbolPanel,
            t9LeftRailActive = oneHandedT9 &&
                streams.imeSnapshot.mode == LiteSchemaMode.T9_PINYIN &&
                !modifiers.fnActive &&
                modifiers.t9SubPanel == T9SubPanel.NONE,
            imeSnapshot = streams.imeSnapshot,
            modifiers = modifiers,
            primaryBayModule = settings.primaryBayModule,
            onSelectPrimaryBayModule = actions.layout.onSelectPrimaryBayModule,
            onToggleAuxCollapsed = actions.layout.onToggleAuxCollapsed,
            onAdjustBottomPadding = { delta -> actions.layout.onAdjustBottomPadding(delta, metrics) },
            onDragKeypadHeight = { dy -> actions.layout.onDragKeypadHeight(dy, metrics) },
            keyboardMode = settings.keyboardMode,
            onOpenSettings = uiState.dialogs::openSettingsDialog
        ),
        aurora = uiState.aurora,
        screensaver = uiState.screensaver,
        columnDeps = MergedOneHandedColumnDeps(
            voice = uiState.voice,
            bayActions = buildDeckBayHostActions(uiState, actions),
            gridBindings = buildDeckKeyGridBindings(uiState, actions, typeface),
            sessionBindings = buildDeckSessionDockBindings(uiState, actions),
            toolCallbacks = buildDeckToolCallbacks(uiState, actions),
            candidateCallbacks = actions.candidate
        ),
        modifier = modifier
    )
}

@Composable
internal fun OneHandedSideRailSlot(
    dockOnRightEdge: Boolean,
    uiState: DuoShellUiState,
    metrics: DeckViewportMetrics,
    actions: DuoShellActions,
    modifier: Modifier = Modifier
) {
    if (metrics.effectiveSideRailWidthDp <= 0f) return
    val streams = uiState.streams
    val settings = streams.settings
    val aurora = uiState.aurora
    val screensaver = uiState.screensaver
    val duoImeHost = LocalDuoShellDuoImeHost.current
    val useIntegratedDuoIme = settings.keyboardMode == KeyboardMode.INTEGRATED_DUOIME && duoImeHost != null
    val motionSuppressed = settings.visualTheme.isEink ||
        screensaver.isDeckDimmed ||
        screensaver.isScreensaverActive
    val effectiveAuroraEnergy = aurora.effectiveEnergy(suppressed = motionSuppressed)
    val railOnKeyDown: (KeySpec) -> Unit = if (useIntegratedDuoIme) {
        { spec ->
            screensaver.recordUserInteraction()
            if (spec.action == "SPECIAL:ESCAPE" && uiState.terminalPointer.dragLockActive) {
                uiState.terminalPointer.cancelActiveDrag()
            } else {
                uiState.terminalPointer.onKeyboardTyping()
            }
            uiState.theaterSignals.recordKeySpec(spec)
            duoImeHost.dispatchSideRailKey(spec)
        }
    } else {
        actions.keyInput.onKeyDown
    }
    val railOnKeyUp: (KeySpec, Boolean) -> Unit = if (useIntegratedDuoIme) {
        { _, _ -> screensaver.recordUserInteraction() }
    } else {
        actions.keyInput.onKeyUp
    }
    CompositionLocalProvider(
        LocalSideRailMotionSuppressed provides motionSuppressed,
        LocalKeySoundStyle provides settings.soundStyle,
        LocalBandInstrumentConfig provides settings.resolveBandInstrumentConfig()
    ) {
        OneHandedSideRail(
            dockOnRightEdge = dockOnRightEdge,
            widthDp = metrics.effectiveSideRailWidthDp,
            collapsed = settings.oneHandedSideRailCollapsed,
            canExpand = metrics.canExpandSideRail,
            bottomPaddingDp = metrics.effectiveBottomPaddingDp,
            modifiers = streams.modifiers,
            hapticEnabled = settings.hapticEnabled,
            hapticStrength = settings.hapticStrength,
            soundEnabled = settings.soundEnabled,
            soundVolume = settings.soundVolume,
            feedbackController = uiState.feedbackController,
            auroraPhaseRad = aurora.phaseRad,
            auroraEnergy = effectiveAuroraEnergy,
            onStrikeContact = aurora::strike,
            onKeyDown = railOnKeyDown,
            onKeyUp = railOnKeyUp,
            onSetCollapsed = actions.layout.onSetSideRailCollapsed,
            modifier = modifier
        )
    }
}

@Composable
private fun MergedOneHandedDeckColumn(
    columnState: MergedOneHandedColumnState,
    aurora: AuroraStrikeState,
    screensaver: OledScreensaverState,
    columnDeps: MergedOneHandedColumnDeps,
    modifier: Modifier = Modifier
) {
    val effectiveAuroraEnergy = aurora.effectiveEnergy(
        suppressed = screensaver.isDeckDimmed || screensaver.isScreensaverActive
    )
    val voice = columnDeps.voice
    val duoImeHost = LocalDuoShellDuoImeHost.current
    val useIntegratedDuoIme = columnState.keyboardMode == KeyboardMode.INTEGRATED_DUOIME && duoImeHost != null

    BoxWithConstraints(
        modifier = modifier
            .width(columnState.widthDp.dp)
            .fillMaxHeight()
            .deckAuroraBackdrop(
                visualTheme = columnState.visualTheme,
                intensity = columnState.neonGlassIntensity,
                auroraPhaseRad = aurora.phaseRad,
                auroraEnergy = effectiveAuroraEnergy,
                mirrorHorizontally = columnState.handMode == DeckHandMode.RIGHT_ONE_HANDED
            )
    ) {
        val totalHeightDp = maxHeight.value
        val chromeHeightDp = columnState.bottomDockHeightDp + columnState.bottomPaddingDp + 12f
        val availForBayAndKeyboardDp = (totalHeightDp - chromeHeightDp).coerceAtLeast(0f)
        val desiredKeyboardDp = maxOf(
            columnState.effectiveKeypadHeightDp,
            DeckProportionConstraints.MIN_INTEGRATED_DUOIME_HEIGHT_DP
        )
        val (integratedBayBudgetDp, integratedKeyboardDp) = DeckProportionConstraints.resolveIntegratedKeyboardBudget(
            availableHeightDp = availForBayAndKeyboardDp,
            desiredBayHeightDp = (availForBayAndKeyboardDp - desiredKeyboardDp).coerceAtLeast(0f)
        )

        Column(modifier = Modifier.fillMaxHeight()) {
            if (!useIntegratedDuoIme || integratedBayBudgetDp >= DeckProportionConstraints.MIN_COMPACT_AUX_HEIGHT_DP) {
                // Upper auxiliary section: modular DeckModuleBay + optional Stretch stepper + 2x6 merged cluster
                DeckUpperAuxPanelBody(
                    auxState = DeckUpperAuxState(
                        auxRows = if (useIntegratedDuoIme) emptyList() else columnState.mergedAuxRows,
                        modifiers = columnState.modifiers,
                        bayModule = columnState.primaryBayModule,
                        onSelectBayModule = columnState.onSelectPrimaryBayModule,
                        liftStepper = DeckLiftStepperState(
                            layoutUnlocked = columnState.layoutUnlocked,
                            bottomPaddingDp = columnState.bottomPaddingDp,
                            onAdjustBottomPadding = columnState.onAdjustBottomPadding
                        ),
                        isStreamlinedLayout = columnState.isStreamlinedLayout,
                        auxCollapsed = columnState.auxCollapsed || useIntegratedDuoIme,
                        onToggleAuxCollapsed = columnState.onToggleAuxCollapsed
                    ),
                    bayActions = columnDeps.bayActions,
                    gridBindings = columnDeps.gridBindings,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            }

            HorizontalZoneSplitter(
                unlocked = columnState.layoutUnlocked,
                onDragDeltaDp = columnState.onDragKeypadHeight
            )

            OneHandedLowerKeypadSlot(
                columnState = columnState,
                columnDeps = columnDeps,
                integratedKeyboardDp = integratedKeyboardDp,
                bayCollapsedForIntegrated = integratedBayBudgetDp < DeckProportionConstraints.MIN_COMPACT_AUX_HEIGHT_DP,
                modifier = if (useIntegratedDuoIme &&
                    integratedBayBudgetDp < DeckProportionConstraints.MIN_COMPACT_AUX_HEIGHT_DP
                ) {
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                } else {
                    Modifier.fillMaxWidth()
                }
            )

            DeckBottomDockSeparator()

            MergedDeckBottomDock(
                handMode = columnState.handMode,
                sessionBindings = columnDeps.sessionBindings,
                dockState = DeckDockToolState(
                    layoutUnlocked = columnState.layoutUnlocked,
                    voiceListening = voice.isListening,
                    voicePartial = voice.partialText,
                    voiceHintKind = voice.hintKind,
                    isStreamlinedLayout = columnState.isStreamlinedLayout,
                    pinnedDockTools = columnState.pinnedDockTools,
                    handMode = columnState.handMode,
                    activeSession = columnState.activeSession
                ),
                toolCallbacks = columnDeps.toolCallbacks,
                dockHeight = columnState.bottomDockHeightDp.dp
            )

            Spacer(modifier = Modifier.height(columnState.bottomPaddingDp.dp))
        }
    }
}

@Composable
private fun OneHandedLowerKeypadSlot(
    columnState: MergedOneHandedColumnState,
    columnDeps: MergedOneHandedColumnDeps,
    integratedKeyboardDp: Float,
    bayCollapsedForIntegrated: Boolean,
    modifier: Modifier = Modifier
) {
    val duoImeHost = LocalDuoShellDuoImeHost.current
    if (columnState.keyboardMode == KeyboardMode.INTEGRATED_DUOIME && duoImeHost != null) {
        val panelModifier = if (bayCollapsedForIntegrated) {
            modifier
        } else {
            modifier.height(integratedKeyboardDp.dp)
        }
        IntegratedDuoImePanel(
            host = duoImeHost,
            modifier = panelModifier,
            onOpenSettings = columnState.onOpenSettings
        )
    } else if (columnState.showT9SymbolPanel) {
        BoundT9SymbolPanel(
            activeCategory = columnState.modifiers.t9SymbolCategory,
            heightDp = columnState.effectiveKeypadHeightDp,
            gridBindings = columnDeps.gridBindings
        )
    } else {
        // Golden Thumb Zone: Full 10x6 Ortholinear Matrix (or 5x4 T9 / 123 panel) lifted above Bottom Dock
        val hiddenLeftRows = resolveT9HiddenLeftColumnRowCount(
            t9ModeActive = columnState.t9LeftRailActive,
            imeSnapshot = columnState.imeSnapshot
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(columnState.effectiveKeypadHeightDp.dp)
                .padding(horizontal = 2.dp, vertical = 2.dp)
        ) {
            BoundMultiTouchDeckGrid(
                rows = columnState.mergedKeypadRows,
                modifiers = columnState.modifiers,
                bindings = columnDeps.gridBindings,
                layoutOptions = DeckGridLayoutOptions(hiddenLeftColumnRowCount = hiddenLeftRows)
            )
            DeckKeypadImeOverlay(
                config = DeckKeypadImeOverlayConfig(
                    imeSnapshot = columnState.imeSnapshot,
                    t9ModeActive = columnState.t9LeftRailActive,
                    showExpandedGrid = false
                ),
                callbacks = columnDeps.candidateCallbacks,
                gridBindings = columnDeps.gridBindings
            )
        }
    }
}

@Composable
internal fun DeckBottomDockSeparator() {
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp)
            .height(1.dp)
            .background(tokens.divider)
    )
}

@Composable
internal fun BottomOffsetStepperPill(
    bottomPaddingDp: Float,
    onAdjustBottomPadding: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val isGlass = visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS
    val tokens = themeSurfaceTokens(visualTheme)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(7.dp))
            .liquidGlassPanel(
                visualTheme = visualTheme,
                intensity = intensity,
                cornerRadius = 7.dp,
                classicFill = tokens.warningBg,
                classicBorder = if (tokens.isLight) tokens.warningAccent.copy(alpha = 0.45f) else Color.Transparent,
                glassFill = NeonGlassColors.GlassCharPressed.copy(alpha = 0.56f),
                topLeftRim = NeonGlassColors.NeonPinkSoft.copy(alpha = 0.55f),
                bottomRightRim = NeonGlassColors.NeonCyan.copy(alpha = 0.35f),
                topSheenAlpha = 0.14f
            )
            .padding(horizontal = 6.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "${strings.deck.bottomLiftPrefix}${bottomPaddingDp.toInt()}dp",
            color = if (isGlass) NeonGlassColors.NeonPinkSoft else tokens.warningAccent,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontFamily = LocalCyberMonoFont.current
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "[-8]",
                color = tokens.textPrimary,
                fontSize = 10.sp,
                lineHeight = 12.sp,
                fontFamily = LocalCyberMonoFont.current,
                modifier = Modifier.clickable { onAdjustBottomPadding(-8f) }
            )
            Text(
                text = "[+8]",
                color = tokens.textPrimary,
                fontSize = 10.sp,
                lineHeight = 12.sp,
                fontFamily = LocalCyberMonoFont.current,
                modifier = Modifier.clickable { onAdjustBottomPadding(8f) }
            )
        }
    }
}

internal data class MergedDockRenderEnv(
    val tokens: DeckSurfaceTokens,
    val strings: AppStrings
)

internal fun buildMergedDockButtonSpecs(
    handMode: DeckHandMode,
    isCompactWidth: Boolean,
    dockState: DeckDockToolState,
    callbacks: DeckDockToolCallbacks,
    env: MergedDockRenderEnv
): List<QuickToolButtonSpec> = buildList {
    val tokens = env.tokens
    val strings = env.strings
    add(
        QuickToolButtonSpec(
            label = if (dockState.voiceListening) strings.deck.dockVoiceActive else "🎙",
            accent = if (dockState.voiceListening) tokens.dangerAccent else tokens.textUtility,
            active = dockState.voiceListening,
            weight = 0.90f,
            onClick = callbacks.onToggleVoice
        )
    )
    add(
        QuickToolButtonSpec(
            label = "📖",
            accent = tokens.textUtility,
            active = false,
            weight = 0.85f,
            onClick = callbacks.onOpenBookReader
        )
    )
    if (!dockState.hideHandModeControls) {
        add(
            QuickToolButtonSpec(
                label = strings.dockMergedHandToggleLabel(handMode),
                accent = tokens.textUtility,
                active = false,
                weight = if (isCompactWidth) 1.25f else 1.15f,
                onClick = callbacks.onCycleHandMode
            )
        )
    }
    add(
        QuickToolButtonSpec(
            label = if (dockState.layoutUnlocked) "🔓" else "🔒",
            accent = if (dockState.layoutUnlocked) tokens.selectedText else tokens.textUtility,
            active = dockState.layoutUnlocked,
            weight = 0.80f,
            onClick = callbacks.onToggleLayoutLock
        )
    )
    add(
        QuickToolButtonSpec(
            label = "🌙",
            accent = tokens.textUtility,
            active = false,
            weight = 0.80f,
            onClick = callbacks.onEnterScreensaver
        )
    )
    callbacks.onHideKeyboard?.let { onHide ->
        add(hideKeyboardDockButtonSpec(tokens, strings, onHide))
    }
    add(
        QuickToolButtonSpec(
            label = "⚙",
            accent = tokens.textUtility,
            active = false,
            weight = 0.80f,
            onClick = callbacks.onOpenSettings
        )
    )
}

@Composable
internal fun MergedDeckBottomDock(
    handMode: DeckHandMode,
    sessionBindings: DeckSessionDockBindings,
    dockState: DeckDockToolState,
    toolCallbacks: DeckDockToolCallbacks,
    dockHeight: Dp = DECK_BOTTOM_DOCK_HEIGHT
) {
    val strings = LocalAppStrings.current
    val density = LocalDensity.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val observeSshSync = dockState.isStreamlinedLayout && DockToolAction.SSH_SYNC in dockState.pinnedDockTools
    val sshSyncConnected = if (observeSshSync) {
        rememberSshSyncAvailable(dockState.activeSession)
    } else {
        false
    }
    val rowHeight = maxOf(38.dp, with(density) { 15.sp.toDp() + 16.dp })

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(dockHeight)
    ) {
        val isCompactWidth = maxWidth < 245.dp
        val buttonSpacing = if (isCompactWidth) 3.dp else 5.dp
        val buttonFontSizeDp = if (isCompactWidth) 9.5.dp else 11.dp
        val buttons = if (dockState.isStreamlinedLayout) {
            buildStreamlinedDockButtonSpecs(
                isCompactWidth = isCompactWidth,
                dockState = dockState,
                callbacks = toolCallbacks,
                env = DockButtonStyleEnv(
                    tokens = tokens,
                    strings = strings,
                    sshSyncConnected = sshSyncConnected
                )
            )
        } else {
            buildMergedDockButtonSpecs(
                handMode = handMode,
                isCompactWidth = isCompactWidth,
                dockState = dockState,
                callbacks = toolCallbacks,
                env = MergedDockRenderEnv(tokens = tokens, strings = strings)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(dockHeight)
                .padding(horizontal = if (isCompactWidth) 4.dp else 6.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)
        ) {
            // Row 1: SSH Host Connect Entry + Session Tabs (or live Voice preview)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(rowHeight),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                SessionHostConnectButton(
                    onClick = toolCallbacks.onOpenHosts,
                    modifier = Modifier.fillMaxHeight()
                )

                if (dockState.voiceListening || dockState.voicePartial.isNotEmpty()) {
                    val voiceText = if (dockState.voiceHintKind != VoiceHintKind.NONE) {
                        strings.voiceHintMessage(dockState.voiceHintKind)
                    } else {
                        dockState.voicePartial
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
                        sessionBindings = sessionBindings,
                        modifier = Modifier.weight(1f),
                        tabHeight = rowHeight
                    )
                }
            }

            // Row 2: Unified Quick Toolbar
            DeckQuickToolbarRow(
                buttons = buttons,
                spacing = buttonSpacing,
                buttonHeight = rowHeight,
                fontSizeDp = buttonFontSizeDp
            )
        }
    }
}
