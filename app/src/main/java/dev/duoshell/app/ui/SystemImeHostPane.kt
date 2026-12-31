/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import android.view.KeyEvent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.captionBarIgnoringVisibility
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.ime.duo.TerminalSystemImeModifiers
import dev.duoshell.app.ime.duo.TerminalSystemImeProcessor
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.ui.components.SystemImeCommandBar
import dev.duoshell.app.ui.components.SystemImeCommandBarCallbacks
import dev.duoshell.app.ui.dock.SessionHostConnectButton
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.DeckSurfaceTokens
import dev.duoshell.app.ui.theme.LocalCyberMonoTypeface
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.themeSurfaceTokens

internal const val MIN_FLOATING_TOP_CONTROL_CLEARANCE_DP = 20f
internal const val MAX_HIDDEN_STATUS_BAR_RESERVE_DP = 48f
internal const val FLOATING_TOP_CONTROL_EXTRA_PAD_DP = 6f
internal const val MIN_DOCKED_TOP_BAR_BEZEL_CLEARANCE_DP = 12f
internal const val MAX_DOCKED_HIDDEN_STATUS_BAR_RESERVE_DP = 28f

internal fun resolveFloatingTopControlOffsetDp(liveSafeTopDp: Float, hiddenBarsTopDp: Float): Float {
    val cleanLive = liveSafeTopDp.coerceAtLeast(0f)
    val cappedHidden = hiddenBarsTopDp.coerceIn(0f, MAX_HIDDEN_STATUS_BAR_RESERVE_DP)
    return maxOf(cleanLive, cappedHidden, MIN_FLOATING_TOP_CONTROL_CLEARANCE_DP) +
        FLOATING_TOP_CONTROL_EXTRA_PAD_DP
}

internal fun resolveDockedTopBarTopPadDp(liveSafeTopDp: Float, hiddenBarsTopDp: Float): Float {
    val cleanLive = liveSafeTopDp.coerceAtLeast(0f)
    val cappedHidden = hiddenBarsTopDp.coerceIn(0f, MAX_DOCKED_HIDDEN_STATUS_BAR_RESERVE_DP)
    return maxOf(cleanLive, cappedHidden, MIN_DOCKED_TOP_BAR_BEZEL_CLEARANCE_DP)
}

@OptIn(ExperimentalLayoutApi::class)
internal fun Modifier.topOverlayControlsPadding(): Modifier = composed {
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val liveSafeTopDp = with(density) { WindowInsets.safeDrawing.getTop(density).toDp().value }
    val hiddenBarsTopDp = with(density) {
        WindowInsets.statusBarsIgnoringVisibility
            .union(WindowInsets.captionBarIgnoringVisibility)
            .getTop(density)
            .toDp()
            .value
    }
    val topDp = resolveFloatingTopControlOffsetDp(
        liveSafeTopDp = liveSafeTopDp,
        hiddenBarsTopDp = hiddenBarsTopDp
    )
    val safeEndDp = WindowInsets.safeDrawing.asPaddingValues().calculateRightPadding(layoutDirection).value
    val endDp = maxOf(safeEndDp, 10f)
    padding(top = topDp.dp, end = endDp.dp, start = 10.dp)
}

/**
 * Primary-window host for `KeyboardMode.SYSTEM_IME`:
 * - When the primary window hosts the terminal, shows a compact session/menu bar, full terminal
 *   surface (tap anywhere to bring the system IME back up), and a 1-row Termux-style extra-keys bar
 *   backed by a `TYPE_NULL` direct-stream [dev.duoshell.app.ui.components.TerminalImeInputView].
 * - When the secondary `Presentation` hosts the terminal (`isDualScreenDeckOnly`), keeps the
 *   primary utility bay above the extra-keys bar while streaming straight into the secondary PTY.
 */
@Composable
internal fun SystemImeHostPane(
    uiState: DuoShellUiState,
    metrics: DeckViewportMetrics,
    actions: DuoShellActions,
    onGamepadPreImeKey: (KeyEvent) -> Boolean,
    modifier: Modifier = Modifier
) {
    val monoTypeface = LocalCyberMonoTypeface.current
    val settings = uiState.streams.settings
    val latestSession by rememberUpdatedState(uiState.streams.activeSession)
    var imeModifiers by remember { mutableStateOf(TerminalSystemImeModifiers()) }
    var showImeTrigger by remember { mutableIntStateOf(0) }
    var externalImeHandlesAccessoryBar by remember { mutableStateOf(false) }

    val processor = remember(uiState, actions) {
        TerminalSystemImeProcessor(
            emulatorProvider = { latestSession?.emulator },
            sendBytes = { bytes ->
                val session = latestSession ?: return@TerminalSystemImeProcessor
                actions.keyInput.onTerminalDirectInput(session, bytes)
            },
            onUserActivity = { uiState.screensaver.recordUserInteraction() },
            onModifiersChanged = { updated -> imeModifiers = updated }
        )
    }

    LaunchedEffect(uiState.streams.modifiers.ctrlActive) {
        processor.setHardwareCtrlHeld(uiState.streams.modifiers.ctrlActive)
    }

    LaunchedEffect(uiState.streams.activeSession?.id) {
        uiState.updateSystemImeComposingText("")
    }

    DisposableEffect(Unit) {
        onDispose {
            uiState.updateSystemImeComposingText("")
        }
    }

    val callbacks = remember(
        processor,
        imeModifiers,
        onGamepadPreImeKey,
        settings.keyboardMode,
        metrics.isDualScreenDeckOnly,
        uiState.systemImeComposingText,
        showImeTrigger,
        externalImeHandlesAccessoryBar,
        uiState.streams.settings.imeQuickInputs
    ) {
        SystemImeCommandBarCallbacks(
            processor = processor,
            modifiers = imeModifiers,
            onGamepadPreImeKey = onGamepadPreImeKey,
            onComposingChanged = uiState::updateSystemImeComposingText,
            quickInputs = uiState.streams.settings.imeQuickInputs,
            onCycleKeyboardMode = {
                actions.layout.onSelectKeyboardMode(settings.keyboardMode.nextCycle())
            },
            composingText = uiState.systemImeComposingText,
            showComposingPill = metrics.isDualScreenDeckOnly,
            requestShowImeTrigger = showImeTrigger,
            clearComposingSessionId = uiState.streams.activeSession?.id,
            externalImeHandlesAccessoryBar = externalImeHandlesAccessoryBar,
            onAccessoryBarAck = { active -> externalImeHandlesAccessoryBar = active }
        )
    }

    val visualTheme = LocalDeckVisualTheme.current
    val tokens = themeSurfaceTokens(visualTheme)
    val sessionBindings = buildDeckSessionDockBindings(uiState, actions)
    val isDualScreenActive = metrics.isDualScreenDeckOnly || metrics.isDualScreenTerminalOnly

    Column(modifier = modifier.fillMaxSize()) {
        SystemImeTerminalTopBar(
            uiState = uiState,
            sessionBindings = sessionBindings,
            tokens = tokens,
            dualScreenAvailable = metrics.dualScreenAvailable,
            onDualScreenAction = {
                if (isDualScreenActive) {
                    actions.layout.onSwapDualScreenRole()
                } else {
                    actions.layout.onToggleDualScreenMode(metrics.isDualScreenSecondaryWireless)
                }
            },
            onShowIme = {
                uiState.screensaver.recordUserInteraction()
                showImeTrigger++
            },
            onCycleKeyboardMode = {
                actions.layout.onSelectKeyboardMode(settings.keyboardMode.nextCycle())
            }
        )
        SystemImePaneBody(
            uiState = uiState,
            metrics = metrics,
            monoTypeface = monoTypeface,
            actions = actions,
            onRequestShowIme = {
                uiState.screensaver.recordUserInteraction()
                showImeTrigger++
            },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        )
        SystemImeCommandBar(callbacks = callbacks)
    }
}

@Suppress("LongParameterList")
@Composable
private fun SystemImePaneBody(
    uiState: DuoShellUiState,
    metrics: DeckViewportMetrics,
    monoTypeface: android.graphics.Typeface?,
    actions: DuoShellActions,
    onRequestShowIme: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (metrics.isDualScreenDeckOnly) {
        val bayActions = buildDeckBayHostActions(uiState, actions)
        Box(modifier = modifier.padding(horizontal = 6.dp, vertical = 4.dp)) {
            BoundDeckModuleBay(
                module = uiState.streams.settings.dualScreenBayModule,
                onSelectModule = { target ->
                    if (target != DeckBayModule.NONE) {
                        actions.layout.onSelectDualScreenBayModule(target)
                    }
                },
                actions = bayActions,
                modifier = Modifier.fillMaxSize(),
                allowNone = false
            )
        }
    } else {
        Box(modifier = modifier) {
            BoundCenterTerminalPane(
                uiState = uiState,
                metrics = metrics,
                typeface = monoTypeface,
                actions = actions,
                modifier = Modifier.fillMaxSize(),
                onTerminalTapOverride = onRequestShowIme
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Suppress("LongParameterList")
@Composable
private fun SystemImeTerminalTopBar(
    uiState: DuoShellUiState,
    sessionBindings: DeckSessionDockBindings,
    tokens: DeckSurfaceTokens,
    dualScreenAvailable: Boolean,
    onDualScreenAction: () -> Unit,
    onShowIme: () -> Unit,
    onCycleKeyboardMode: () -> Unit
) {
    val strings = LocalAppStrings.current
    val density = LocalDensity.current
    val liveSafeTopDp = with(density) { WindowInsets.safeDrawing.getTop(density).toDp().value }
    val hiddenBarsTopDp = with(density) {
        WindowInsets.statusBarsIgnoringVisibility
            .union(WindowInsets.captionBarIgnoringVisibility)
            .getTop(density)
            .toDp()
            .value
    }
    val topPadDp = resolveDockedTopBarTopPadDp(
        liveSafeTopDp = liveSafeTopDp,
        hiddenBarsTopDp = hiddenBarsTopDp
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.panelBg)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .padding(start = 6.dp, end = 6.dp, top = topPadDp.dp, bottom = 5.dp)
            .height(38.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        SessionHostConnectButton(
            onClick = uiState.dialogs::openHostDialog,
            modifier = Modifier.fillMaxHeight()
        )
        SessionSwitcherRow(
            sessionBindings = sessionBindings,
            modifier = Modifier.weight(1f),
            tabHeight = 38.dp
        )
        TopBarUtilityButton(
            label = strings.systemIme.switchModeChip,
            contentDesc = strings.systemIme.switchModeChip,
            tokens = tokens,
            onClick = onCycleKeyboardMode
        )
        if (dualScreenAvailable) {
            TopBarUtilityButton(
                label = "⇄",
                contentDesc = strings.deck.dualScreenSwapAction,
                tokens = tokens,
                onClick = onDualScreenAction
            )
        }
        TopBarUtilityButton(
            label = "⌨",
            contentDesc = strings.systemIme.toggleImeLabel,
            tokens = tokens,
            onClick = onShowIme
        )
        TopBarUtilityButton(
            label = "≡",
            contentDesc = strings.deck.dualScreenMenuAction,
            tokens = tokens,
            onClick = uiState.dialogs::openQuickMenu
        )
        TopBarUtilityButton(
            label = "⚙",
            contentDesc = strings.settings.dialogTitle,
            tokens = tokens,
            onClick = uiState.dialogs::openSettingsDialog
        )
    }
}

@Composable
private fun TopBarUtilityButton(label: String, contentDesc: String, tokens: DeckSurfaceTokens, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(7.dp),
        color = tokens.keyFn,
        border = BorderStroke(1.dp, tokens.border),
        modifier = Modifier
            .fillMaxHeight()
            .defaultMinSize(minWidth = 40.dp)
            .clickable(onClickLabel = contentDesc, onClick = onClick)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 11.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = tokens.textUtility,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}
