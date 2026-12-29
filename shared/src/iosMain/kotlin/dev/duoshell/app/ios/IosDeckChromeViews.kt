/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ios

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoime.embed.ChromePolicy
import dev.duoime.embed.DuoImeKeyboard
import dev.duoime.embed.DuoImeState
import dev.duoime.embed.HostChrome
import dev.duoshell.app.ime.duo.DuoShellTerminalInputSink
import dev.duoshell.app.settings.DeckProportionConstraints
import dev.duoshell.app.ssh.HostProfile
import dev.duoshell.app.ui.SharedLandscapeSplitLayout
import dev.duoshell.app.ui.SharedOverlayDeckLayout
import dev.duoshell.app.ui.SharedPortraitDeckLayout
import dev.duoshell.app.ui.resolveOverlayCursorPanPx
import dev.duoshell.terminal.DuoShellTerminalView
import dev.duoshell.terminal.PlatformTypeface
import dev.duoshell.terminal.SpecialKey
import dev.duoshell.terminal.TerminalCursorAnchor
import dev.duoshell.terminal.TerminalEmulator
import platform.UIKit.UIPasteboard

private val IosChromeBg = Color(0xFF121722)
private val IosChipBg = Color(0xFF1B2333)
private val IosBorder = Color(0xFF28354D)
private val IosAccent = Color(0xFF00F59B)
private val IosTextPrimary = Color(0xFFE6EDF3)
private val IosTextMuted = Color(0xFF8B949E)
internal const val IOS_TOP_STATUS_BAR_HEIGHT_DP = 34f
private const val IOS_LANDSCAPE_SIDE_RAIL_WIDTH_DP = 76f
private const val OVERLAY_CURSOR_PAN_DURATION_MS = 150

@Suppress("LongParameterList")
@Composable
internal fun IosPortraitDeckView(
    portraitImeHeightDp: Float,
    duoImeState: DuoImeState,
    terminalSink: DuoShellTerminalInputSink,
    chromePolicy: ChromePolicy,
    hostChrome: HostChrome = HostChrome.NONE,
    renderTerminal: @Composable (Modifier, Float, ((Int) -> Unit)?) -> Unit
) {
    SharedPortraitDeckLayout(
        bottomDeckModifier = Modifier.windowInsetsPadding(
            WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
        ),
        terminalContent = { renderTerminal(Modifier.fillMaxSize(), 0f, null) },
        bottomDeckContent = {
            DuoImeKeyboard(
                state = duoImeState,
                sink = terminalSink,
                chromePolicy = chromePolicy,
                hostChrome = hostChrome,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(portraitImeHeightDp.dp)
            )
        }
    )
}

@Suppress("LongParameterList")
@Composable
internal fun IosTerminalColumn(
    sessionController: IosDuoShellSessionController,
    activeEmulator: TerminalEmulator,
    tabs: List<IosSessionTabSnapshot>,
    connectionState: IosSshConnectionState,
    statusMessage: String,
    profiles: List<HostProfile>,
    fontSizeSp: Float,
    monoTypeface: PlatformTypeface,
    preferOverlay: Boolean,
    panPx: Float,
    onToggleOverlay: () -> Unit,
    onTapTerminal: () -> Unit,
    onFontSizeChange: ((Float) -> Unit)? = null,
    onCursorAnchorChanged: (TerminalCursorAnchor?) -> Unit,
    onOpenHostManager: (() -> Unit)?,
    onOpenSettings: (() -> Unit)? = null,
    onTerminalHeightPx: ((Int) -> Unit)?,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        IosTopStatusStrip(
            connectionState = connectionState,
            statusMessage = statusMessage,
            profiles = profiles,
            preferOverlay = preferOverlay,
            onToggleOverlay = onToggleOverlay,
            onSelectProfile = { profile -> sessionController.connect(profile) },
            onDisconnect = { sessionController.disconnect() },
            onOpenHostManager = onOpenHostManager,
            onOpenSettings = onOpenSettings
        )
        IosTabStrip(
            tabs = tabs,
            onSelectTab = { tabId -> sessionController.selectTab(tabId) },
            onCloseTab = { tabId -> sessionController.closeTab(tabId) },
            onCreateTab = { sessionController.createLocalTab() }
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds()
                .onSizeChanged { onTerminalHeightPx?.invoke(it.height) }
        ) {
            DuoShellTerminalView(
                emulator = activeEmulator,
                fontSizeSp = fontSizeSp,
                typeface = monoTypeface,
                onFontSizeChange = onFontSizeChange,
                onTerminalResize = { cols, rows, _, _ ->
                    sessionController.resizeTerminal(cols, rows)
                },
                onRemoteBytes = { bytes -> sessionController.sendInputBytes(bytes) },
                onTap = onTapTerminal,
                onCursorAnchorChanged = onCursorAnchorChanged,
                onLocalSelectionCopy = { copied ->
                    UIPasteboard.generalPasteboard.string = copied
                },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { translationY = -panPx }
            )
        }
    }
}

internal const val IOS_TAB_STRIP_HEIGHT_DP = 28f

@Composable
private fun IosTabStrip(
    tabs: List<IosSessionTabSnapshot>,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onCreateTab: () -> Unit
) {
    val scrollState = rememberScrollState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IOS_TAB_STRIP_HEIGHT_DP.dp)
            .background(IosSurfaceBg)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(scrollState),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            for (tab in tabs) {
                IosTabPill(
                    tab = tab,
                    showClose = tabs.size > 1,
                    onSelect = { onSelectTab(tab.id) },
                    onClose = { onCloseTab(tab.id) }
                )
            }
        }
        IosChip(label = "+", accent = false, onClick = onCreateTab)
    }
}

@Composable
private fun IosTabPill(tab: IosSessionTabSnapshot, showClose: Boolean, onSelect: () -> Unit, onClose: () -> Unit) {
    val bg = if (tab.isActive) Color(0xFF1D2A3A) else IosChromeBg
    val fg = if (tab.isActive) IosAccent else IosTextMuted
    val statusDot = when (tab.connectionState) {
        IosSshConnectionState.CONNECTED -> IosAccent
        IosSshConnectionState.CONNECTING -> Color(0xFFFFC107)
        IosSshConnectionState.ERROR -> Color(0xFFFF5252)
        IosSshConnectionState.DISCONNECTED -> IosTextMuted
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .clickable(onClick = onSelect)
            .padding(horizontal = 7.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .width(6.dp)
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(statusDot)
        )
        BasicText(
            text = tab.title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                color = fg,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = if (tab.isActive) FontWeight.SemiBold else FontWeight.Normal
            )
        )
        if (tab.hasUnreadOutput && !tab.isActive) {
            Box(
                modifier = Modifier
                    .width(6.dp)
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color(0xFF00D4FF))
            )
        }
        if (showClose) {
            BasicText(
                text = "×",
                style = TextStyle(
                    color = IosTextMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                ),
                modifier = Modifier
                    .clickable(onClick = onClose)
                    .padding(horizontal = 2.dp)
            )
        }
    }
}

@Suppress("LongParameterList")
@Composable
internal fun IosOverlayDeckView(
    overlayKeyboardVisible: Boolean,
    onToggleOverlayKeyboard: () -> Unit,
    cursorAnchor: TerminalCursorAnchor?,
    portraitImeHeightDp: Float,
    duoImeState: DuoImeState,
    terminalSink: DuoShellTerminalInputSink,
    chromePolicy: ChromePolicy,
    hostChrome: HostChrome = HostChrome.NONE,
    renderTerminal: @Composable (Modifier, Float, ((Int) -> Unit)?) -> Unit
) {
    val density = LocalDensity.current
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
        animationSpec = tween(durationMillis = OVERLAY_CURSOR_PAN_DURATION_MS, easing = FastOutSlowInEasing),
        label = "iosOverlayCursorPan"
    )
    SharedOverlayDeckLayout(
        overlayVisible = overlayKeyboardVisible,
        terminalViewportModifier = Modifier.windowInsetsPadding(
            WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
        ),
        terminalContent = {
            renderTerminal(
                Modifier.fillMaxSize(),
                animatedPanPx,
                { heightPx -> terminalOnlyHeightPx = heightPx }
            )
        },
        overlayControlsContent = {
            IosChip(
                label = if (overlayKeyboardVisible) "Hide KB" else "Show KB",
                accent = !overlayKeyboardVisible,
                onClick = onToggleOverlayKeyboard,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.End))
                    .padding(top = (IOS_TOP_STATUS_BAR_HEIGHT_DP + IOS_TAB_STRIP_HEIGHT_DP + 8f).dp, end = 10.dp)
            )
        },
        bottomOverlayContent = {
            // Measure full occluded sheet height BEFORE applying bottom/horizontal safe-area padding.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { overlaySheetHeightPx = it.height }
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                    )
            ) {
                DuoImeKeyboard(
                    state = duoImeState,
                    sink = terminalSink,
                    chromePolicy = chromePolicy,
                    hostChrome = hostChrome,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(portraitImeHeightDp.dp)
                )
            }
        }
    )
}

@Suppress("LongParameterList")
@Composable
internal fun IosLandscapeSplitDeckView(
    heightDp: Float,
    landscapeKeyboardVisible: Boolean,
    onToggleLandscapeKeyboard: () -> Unit,
    duoImeState: DuoImeState,
    terminalSink: DuoShellTerminalInputSink,
    chromePolicy: ChromePolicy,
    hostChrome: HostChrome = HostChrome.NONE,
    sessionController: IosDuoShellSessionController,
    feedbackBridge: IosHostFeedbackBridge,
    renderTerminal: @Composable (Modifier, Float, ((Int) -> Unit)?) -> Unit
) {
    val railWidth = IOS_LANDSCAPE_SIDE_RAIL_WIDTH_DP.dp
    SharedLandscapeSplitLayout(
        leftDeckContent = {
            IosLandscapeQuickRail(
                keys = listOf(
                    "ESC" to SpecialKey.ESCAPE,
                    "TAB" to SpecialKey.TAB,
                    "HOME" to SpecialKey.HOME,
                    "END" to SpecialKey.END
                ),
                onSpecialKey = { key ->
                    feedbackBridge.performKeyHaptic(strong = false)
                    sessionController.sendInputBytes(sessionController.emulator.encodeSpecialKey(key))
                },
                footerLabel = if (landscapeKeyboardVisible) "KB▾" else "KB",
                onFooterClick = onToggleLandscapeKeyboard,
                modifier = Modifier
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical)
                    )
                    .width(railWidth)
                    .fillMaxHeight()
            )
        },
        centerTerminalContent = { centerMod ->
            Column(
                modifier = centerMod.windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical)
                )
            ) {
                renderTerminal(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    0f,
                    null
                )
                if (landscapeKeyboardVisible) {
                    DuoImeKeyboard(
                        state = duoImeState,
                        sink = terminalSink,
                        chromePolicy = chromePolicy,
                        hostChrome = hostChrome,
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
            }
        },
        rightDeckContent = {
            IosLandscapeQuickRail(
                keys = listOf(
                    "▲" to SpecialKey.UP,
                    "▼" to SpecialKey.DOWN,
                    "◀" to SpecialKey.LEFT,
                    "▶" to SpecialKey.RIGHT
                ),
                onSpecialKey = { key ->
                    feedbackBridge.performKeyHaptic(strong = false)
                    sessionController.sendInputBytes(sessionController.emulator.encodeSpecialKey(key))
                },
                footerLabel = "CTRL+C",
                onFooterClick = {
                    feedbackBridge.performKeyHaptic(strong = true)
                    sessionController.sendInputBytes(byteArrayOf(0x03))
                },
                modifier = Modifier
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.End + WindowInsetsSides.Vertical)
                    )
                    .width(railWidth)
                    .fillMaxHeight()
            )
        }
    )
}

@Suppress("LongParameterList")
@Composable
private fun IosTopStatusStrip(
    connectionState: IosSshConnectionState,
    statusMessage: String,
    profiles: List<HostProfile>,
    preferOverlay: Boolean,
    onToggleOverlay: () -> Unit,
    onSelectProfile: (HostProfile) -> Unit,
    onDisconnect: () -> Unit,
    onOpenHostManager: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null
) {
    val dotColor = when (connectionState) {
        IosSshConnectionState.CONNECTED -> IosAccent
        IosSshConnectionState.CONNECTING -> Color(0xFFFFC107)
        IosSshConnectionState.ERROR -> Color(0xFFFF5252)
        IosSshConnectionState.DISCONNECTED -> IosTextMuted
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IOS_TOP_STATUS_BAR_HEIGHT_DP.dp)
            .background(IosChromeBg)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .width(8.dp)
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(dotColor)
        )
        BasicText(
            text = statusMessage,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                color = IosTextPrimary,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium
            ),
            modifier = Modifier.weight(1f)
        )
        if (onOpenHostManager != null) {
            IosChip(label = "Hosts", accent = false, onClick = onOpenHostManager)
        }
        if (onOpenSettings != null) {
            IosChip(label = "⚙", accent = false, onClick = onOpenSettings)
        }
        if (connectionState == IosSshConnectionState.CONNECTED || connectionState == IosSshConnectionState.CONNECTING) {
            IosChip(label = "Close", accent = false, onClick = onDisconnect)
        } else if (profiles.isNotEmpty()) {
            IosChip(
                label = profiles.first().displayTitle,
                accent = true,
                onClick = { onSelectProfile(profiles.first()) }
            )
        }
        IosChip(
            label = if (preferOverlay) "Dock" else "Overlay",
            accent = preferOverlay,
            onClick = onToggleOverlay
        )
    }
}

@Composable
private fun IosLandscapeQuickRail(
    keys: List<Pair<String, SpecialKey>>,
    onSpecialKey: (SpecialKey) -> Unit,
    footerLabel: String,
    onFooterClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(IosChromeBg)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        for ((label, key) in keys) {
            IosChip(
                label = label,
                accent = false,
                onClick = { onSpecialKey(key) },
                modifier = Modifier.fillMaxWidth()
            )
        }
        Spacer(modifier = Modifier.weight(1f))
        IosChip(
            label = footerLabel,
            accent = true,
            onClick = onFooterClick,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun IosChip(label: String, accent: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (accent) IosAccent.copy(alpha = 0.16f) else IosChipBg)
            .border(1.dp, if (accent) IosAccent else IosBorder, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        BasicText(
            text = label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                color = if (accent) IosAccent else IosTextPrimary,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold
            )
        )
    }
}
