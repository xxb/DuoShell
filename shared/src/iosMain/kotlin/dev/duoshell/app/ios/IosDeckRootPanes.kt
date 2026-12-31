/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ios

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoime.embed.ChromePolicy
import dev.duoime.embed.DuoImeKeyboard
import dev.duoime.embed.DuoImeState
import dev.duoime.embed.HostChrome
import dev.duoshell.app.ime.duo.DuoShellTerminalInputSink
import dev.duoshell.app.platform.DuoShellPlatformCapabilities
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckProportionConstraints
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.DuoShellViewportMode
import dev.duoshell.app.ui.SharedLandscapeSplitLayout
import dev.duoshell.app.ui.SharedOverlayDeckLayout
import dev.duoshell.app.ui.SharedPortraitDeckLayout
import dev.duoshell.app.ui.components.AuroraMotionState
import dev.duoshell.app.ui.components.DeckQuickMenuCallbacks
import dev.duoshell.app.ui.components.DeckQuickMenuOverlay
import dev.duoshell.app.ui.components.DualScreenOverlayControlPill
import dev.duoshell.app.ui.components.QuickMenuDualScreenState
import dev.duoshell.app.ui.components.deckAuroraBackdrop
import dev.duoshell.app.ui.components.liquidGlassPanel
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.resolveOverlayCursorPanPx
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.isEink
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import dev.duoshell.terminal.SpecialKey
import dev.duoshell.terminal.TerminalCursorAnchor

private const val IOS_LANDSCAPE_SIDE_RAIL_WIDTH_DP = 76f
private const val OVERLAY_CURSOR_PAN_DURATION_MS = 150

@Immutable
internal data class IosDuoImeEmbedBindings(
    val duoImeState: DuoImeState,
    val terminalSink: DuoShellTerminalInputSink,
    val chromePolicy: ChromePolicy,
    val hostChrome: HostChrome
)

@Immutable
internal data class IosQuickMenuHostState(
    val settings: AppSettings,
    val isTerminalEink: Boolean,
    val deckVisible: Boolean,
    val viewportMode: DuoShellViewportMode
)

@Composable
internal fun IosPortraitDeckPane(
    portraitImeHeightDp: Float,
    auroraMotion: AuroraMotionState,
    imeBindings: IosDuoImeEmbedBindings,
    dockBindings: IosUnifiedDockBindings,
    renderTerminal: @Composable (Modifier, Float, ((Int) -> Unit)?) -> Unit
) {
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current

    SharedPortraitDeckLayout(
        bottomDeckModifier = Modifier
            .deckAuroraBackdrop(
                visualTheme = visualTheme,
                intensity = intensity,
                auroraPhaseRad = auroraMotion.phaseRad,
                auroraEnergy = auroraMotion.energy
            )
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
            ),
        terminalContent = {
            renderTerminal(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
                0f,
                null
            )
        },
        bottomDeckContent = {
            Column(modifier = Modifier.fillMaxWidth()) {
                DuoImeKeyboard(
                    state = imeBindings.duoImeState,
                    sink = imeBindings.terminalSink,
                    chromePolicy = imeBindings.chromePolicy,
                    hostChrome = imeBindings.hostChrome,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(portraitImeHeightDp.dp)
                )
                IosUnifiedBottomDock(bindings = dockBindings)
            }
        }
    )
}

@Suppress("LongParameterList")
@Composable
internal fun IosOverlayDeckPane(
    overlayKeyboardVisible: Boolean,
    onToggleOverlayKeyboard: () -> Unit,
    onDockOverlayBack: () -> Unit,
    onOpenQuickMenu: () -> Unit,
    cursorAnchor: TerminalCursorAnchor?,
    portraitImeHeightDp: Float,
    auroraMotion: AuroraMotionState,
    imeBindings: IosDuoImeEmbedBindings,
    dockBindings: IosUnifiedDockBindings,
    renderTerminal: @Composable (Modifier, Float, ((Int) -> Unit)?) -> Unit
) {
    val strings = LocalAppStrings.current
    val density = LocalDensity.current
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    var terminalOnlyHeightPx by remember { mutableIntStateOf(0) }
    var overlaySheetHeightPx by remember { mutableIntStateOf(0) }
    val targetPanPx = resolveOverlayCursorPanPx(
        overlayVisible = overlayKeyboardVisible,
        overlayHeightPx = overlaySheetHeightPx,
        viewportHeightPx = terminalOnlyHeightPx,
        cursorAnchor = cursorAnchor,
        clearancePx = with(density) { 12.dp.roundToPx() }
    )
    val animatedPanPx by animateFloatAsState(
        targetValue = targetPanPx,
        animationSpec = if (visualTheme.isEink) {
            snap()
        } else {
            tween(durationMillis = OVERLAY_CURSOR_PAN_DURATION_MS, easing = FastOutSlowInEasing)
        },
        label = "iosOverlayCursorPan"
    )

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
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.End))
                    .padding(top = 8.dp, end = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DualScreenOverlayControlPill(
                    glyph = if (overlayKeyboardVisible) "⌨▾" else "⌨",
                    contentDesc = if (overlayKeyboardVisible) {
                        strings.deck.hideKeyboardAction
                    } else {
                        strings.deck.showKeyboardAction
                    },
                    highlighted = !overlayKeyboardVisible,
                    onClick = onToggleOverlayKeyboard
                )
                if (!overlayKeyboardVisible) {
                    DualScreenOverlayControlPill(
                        glyph = "📌",
                        contentDesc = strings.deck.dockKeyboardAction,
                        onClick = onDockOverlayBack
                    )
                    DualScreenOverlayControlPill(
                        glyph = "≡",
                        contentDesc = strings.deck.dualScreenMenuAction,
                        onClick = onOpenQuickMenu
                    )
                }
            }
        },
        bottomOverlayContent = {
            // Measure full occluded sheet height BEFORE applying bottom/horizontal safe-area padding.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { overlaySheetHeightPx = it.height }
                    .deckAuroraBackdrop(
                        visualTheme = visualTheme,
                        intensity = intensity,
                        auroraPhaseRad = auroraMotion.phaseRad,
                        auroraEnergy = auroraMotion.energy
                    )
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                    )
            ) {
                DuoImeKeyboard(
                    state = imeBindings.duoImeState,
                    sink = imeBindings.terminalSink,
                    chromePolicy = imeBindings.chromePolicy,
                    hostChrome = imeBindings.hostChrome,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(portraitImeHeightDp.dp)
                )
                IosUnifiedBottomDock(bindings = dockBindings)
            }
        }
    )
}

@Suppress("LongParameterList")
@Composable
internal fun IosLandscapeSplitDeckPane(
    heightDp: Float,
    landscapeKeyboardVisible: Boolean,
    onToggleLandscapeKeyboard: () -> Unit,
    auroraMotion: AuroraMotionState,
    imeBindings: IosDuoImeEmbedBindings,
    sessionController: IosDuoShellSessionController,
    feedbackBridge: IosHostFeedbackBridge,
    dockBindings: IosUnifiedDockBindings,
    renderTerminal: @Composable (Modifier, Float, ((Int) -> Unit)?) -> Unit
) {
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val railWidth: Dp = IOS_LANDSCAPE_SIDE_RAIL_WIDTH_DP.dp
    val sendSpecial = remember(feedbackBridge, sessionController) {
        { key: SpecialKey ->
            feedbackBridge.performKeyHaptic(strong = false)
            sessionController.sendInputBytes(sessionController.emulator.encodeSpecialKey(key))
        }
    }

    SharedLandscapeSplitLayout(
        leftDeckContent = {
            IosThemedSideRail(
                keys = listOf(
                    "ESC" to SpecialKey.ESCAPE,
                    "TAB" to SpecialKey.TAB,
                    "HOME" to SpecialKey.HOME,
                    "END" to SpecialKey.END
                ),
                onSpecialKey = sendSpecial,
                footerLabel = if (landscapeKeyboardVisible) "KB▾" else "KB",
                onFooterClick = onToggleLandscapeKeyboard,
                auroraMotion = auroraMotion,
                mirrorHorizontally = false,
                modifier = Modifier
                    .width(railWidth)
                    .fillMaxHeight()
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical)
                    )
            )
        },
        centerTerminalContent = { centerMod ->
            Column(
                modifier = centerMod.windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Bottom)
                )
            ) {
                renderTerminal(Modifier.weight(1f).fillMaxWidth(), 0f, null)
                // Read auroraMotion inside the lower Column so decay frames never recompose the terminal.
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .deckAuroraBackdrop(
                            visualTheme = visualTheme,
                            intensity = intensity,
                            auroraPhaseRad = auroraMotion.phaseRad,
                            auroraEnergy = auroraMotion.energy
                        )
                ) {
                    if (landscapeKeyboardVisible) {
                        DuoImeKeyboard(
                            state = imeBindings.duoImeState,
                            sink = imeBindings.terminalSink,
                            chromePolicy = imeBindings.chromePolicy,
                            hostChrome = imeBindings.hostChrome,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(
                                    minOf(
                                        DeckProportionConstraints.MIN_INTEGRATED_DUOIME_HEIGHT_DP,
                                        heightDp * 0.45f
                                    ).dp
                                )
                        )
                    }
                    IosUnifiedBottomDock(bindings = dockBindings)
                }
            }
        },
        rightDeckContent = {
            IosThemedSideRail(
                keys = listOf(
                    "▲" to SpecialKey.UP,
                    "▼" to SpecialKey.DOWN,
                    "◀" to SpecialKey.LEFT,
                    "▶" to SpecialKey.RIGHT
                ),
                onSpecialKey = sendSpecial,
                footerLabel = "CTRL+C",
                onFooterClick = {
                    feedbackBridge.performKeyHaptic(strong = true)
                    sessionController.sendInputBytes(byteArrayOf(0x03))
                },
                auroraMotion = auroraMotion,
                mirrorHorizontally = true,
                modifier = Modifier
                    .width(railWidth)
                    .fillMaxHeight()
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.End + WindowInsetsSides.Vertical)
                    )
            )
        }
    )
}

@Immutable
internal data class IosQuickMenuActions(
    val onToggleDeckVisibility: () -> Unit,
    val onDockSingleScreenDeck: () -> Unit,
    val onTriggerEinkRefresh: () -> Unit,
    val onOpenSettings: () -> Unit,
    val onDismiss: () -> Unit
)

@Composable
internal fun IosRootQuickMenuOverlay(state: IosQuickMenuHostState, actions: IosQuickMenuActions) {
    val callbacks = remember(actions) {
        DeckQuickMenuCallbacks(
            onSelectLayoutStyle = {},
            onToggleAuxCollapsed = {},
            onTogglePinTool = {},
            onToggleDeckVisibility = actions.onToggleDeckVisibility,
            onDockSingleScreenDeck = actions.onDockSingleScreenDeck,
            onTriggerEinkRefresh = actions.onTriggerEinkRefresh,
            onToggleLayoutLock = {},
            onCycleHandMode = {},
            onEnterScreensaver = {},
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
            singleScreenOverlayActive = state.viewportMode == DuoShellViewportMode.SINGLE_SCREEN_OVERLAY
        ),
        capabilities = DuoShellPlatformCapabilities.IosDefault
    )
}

@Suppress("LongParameterList")
@Composable
private fun IosThemedSideRail(
    keys: List<Pair<String, SpecialKey>>,
    onSpecialKey: (SpecialKey) -> Unit,
    footerLabel: String,
    onFooterClick: () -> Unit,
    auroraMotion: AuroraMotionState,
    mirrorHorizontally: Boolean,
    modifier: Modifier = Modifier
) {
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    Column(
        modifier = modifier
            .deckAuroraBackdrop(
                visualTheme = visualTheme,
                intensity = intensity,
                auroraPhaseRad = auroraMotion.phaseRad,
                auroraEnergy = auroraMotion.energy,
                mirrorHorizontally = mirrorHorizontally
            )
            .padding(horizontal = 6.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        for ((label, key) in keys) {
            IosThemedRailPill(
                label = label,
                accent = false,
                onClick = { onSpecialKey(key) },
                modifier = Modifier.fillMaxWidth()
            )
        }
        Spacer(modifier = Modifier.weight(1f))
        IosThemedRailPill(
            label = footerLabel,
            accent = true,
            onClick = onFooterClick,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun IosThemedRailPill(label: String, accent: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val tokens = themeSurfaceTokens(visualTheme)
    val classicFill = if (accent) tokens.selectedBg else tokens.keyFn
    val classicBorder = if (accent) tokens.primaryAccent else tokens.border
    val glassFill = if (accent) {
        NeonGlassColors.ActiveCyanPlate.copy(alpha = 0.88f)
    } else {
        NeonGlassColors.GlassUtilityBase.copy(alpha = 0.56f)
    }
    val textColor = when {
        accent && visualTheme == DeckVisualTheme.NEON_LIQUID_GLASS -> NeonGlassColors.ActiveCyanInk
        accent -> tokens.selectedText
        else -> tokens.textUtility
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .liquidGlassPanel(
                visualTheme = visualTheme,
                intensity = intensity,
                cornerRadius = 8.dp,
                classicFill = classicFill,
                classicBorder = classicBorder,
                glassFill = glassFill,
                topLeftRim = if (accent) NeonGlassColors.NeonCyan else NeonGlassColors.NeonCyanSoft.copy(alpha = 0.5f),
                bottomRightRim = NeonGlassColors.NeonPinkSoft.copy(alpha = if (accent) 0.72f else 0.34f),
                topSheenAlpha = if (accent) 0.22f else 0.12f
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 9.dp)
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            fontWeight = FontWeight.SemiBold,
            fontFamily = LocalCyberMonoFont.current
        )
    }
}
