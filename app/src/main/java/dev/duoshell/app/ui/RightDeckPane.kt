/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DockToolAction
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ssh.ShellSession
import dev.duoshell.app.ui.components.HorizontalZoneSplitter
import dev.duoshell.app.ui.components.deckAuroraBackdrop
import dev.duoshell.app.ui.i18n.AppStrings
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.DeckSurfaceTokens
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import dev.duoshell.app.ui.voice.VoiceHintKind

internal data class RightSplitDeckColumnDeps(
    val voice: VoiceInputUiState,
    val bayActions: DeckBayHostActions,
    val gridBindings: DeckKeyGridBindings,
    val toolCallbacks: DeckDockToolCallbacks
)

@Composable
internal fun RightSplitDeckColumn(
    columnState: SplitDeckColumnState,
    aurora: AuroraStrikeState,
    screensaver: OledScreensaverState,
    columnDeps: RightSplitDeckColumnDeps,
    deckOrbitDimModifier: Modifier
) {
    val effectiveAuroraEnergy = aurora.effectiveEnergy(
        suppressed = screensaver.isDeckDimmed || screensaver.isScreensaverActive
    )
    val voice = columnDeps.voice
    Column(
        modifier = Modifier
            .width(columnState.widthDp.dp)
            .fillMaxHeight()
            .then(deckOrbitDimModifier)
            .deckAuroraBackdrop(
                visualTheme = columnState.visualTheme,
                intensity = columnState.neonGlassIntensity,
                auroraPhaseRad = aurora.phaseRad,
                auroraEnergy = effectiveAuroraEnergy,
                mirrorHorizontally = true
            )
    ) {
        RightUpperAuxPanel(
            auxState = DeckUpperAuxState(
                auxRows = columnState.auxRows,
                modifiers = columnState.modifiers,
                bayModule = columnState.bayModule,
                onSelectBayModule = columnState.onSelectBayModule,
                isStreamlinedLayout = columnState.isStreamlinedLayout,
                auxCollapsed = columnState.auxCollapsed,
                onToggleAuxCollapsed = columnState.onToggleAuxCollapsed
            ),
            bayActions = columnDeps.bayActions,
            gridBindings = columnDeps.gridBindings,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        )

        HorizontalZoneSplitter(
            unlocked = columnState.layoutUnlocked,
            onDragDeltaDp = columnState.onDragKeypadHeight
        )

        // Right Golden Thumb Zone: 6x5 Ortholinear Matrix lifted above Bottom Dock
        DeckKeypadZone(
            rows = columnState.keypadRows,
            modifiers = columnState.modifiers,
            heightDp = columnState.effectiveKeypadHeightDp,
            gridBindings = columnDeps.gridBindings
        )

        DeckBottomDockSeparator()

        RightDeckBottomDock(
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
            dockHeight = columnState.effectiveBottomDockHeightDp.dp
        )

        Spacer(modifier = Modifier.height(columnState.effectiveBottomPaddingDp.dp))
    }
}

@Composable
private fun RightUpperAuxPanel(
    auxState: DeckUpperAuxState,
    bayActions: DeckBayHostActions,
    gridBindings: DeckKeyGridBindings,
    modifier: Modifier = Modifier
) {
    // Right Symmetric 2x3 Navigation Cluster ([中/英][↑][NL] / [←][↓][→]) anchored above 6x5 keypad
    DeckUpperAuxPanelBody(
        auxState = auxState,
        bayActions = bayActions,
        gridBindings = gridBindings,
        modifier = modifier
    )
}

internal data class QuickToolButtonSpec(
    val label: String,
    val accent: Color,
    val active: Boolean,
    val weight: Float,
    val onClick: () -> Unit,
    val contentDescription: String? = null
)

internal data class DockButtonStyleEnv(
    val tokens: DeckSurfaceTokens,
    val strings: AppStrings,
    val sshSyncConnected: Boolean = false
)

@Composable
internal fun rememberSshSyncAvailable(activeSession: ShellSession?): Boolean {
    val stateFlow = activeSession?.state ?: return false
    val connState by key(stateFlow) { stateFlow.collectAsState() }
    return connState == ConnectionState.CONNECTED && activeSession.canStageRemoteSshSync
}

internal fun hideKeyboardDockButtonSpec(
    tokens: DeckSurfaceTokens,
    strings: AppStrings,
    onHideKeyboard: () -> Unit
): QuickToolButtonSpec = QuickToolButtonSpec(
    label = "⌄",
    accent = tokens.textUtility,
    active = false,
    weight = 0.76f,
    onClick = onHideKeyboard,
    contentDescription = strings.deck.hideKeyboardAction
)

internal fun buildStreamlinedDockButtonSpecs(
    isCompactWidth: Boolean,
    dockState: DeckDockToolState,
    callbacks: DeckDockToolCallbacks,
    env: DockButtonStyleEnv
): List<QuickToolButtonSpec> = buildList {
    val tokens = env.tokens
    val strings = env.strings
    add(
        QuickToolButtonSpec(
            label = "📖",
            accent = tokens.textUtility,
            active = false,
            weight = 0.86f,
            onClick = callbacks.onOpenBookReader
        )
    )
    add(
        QuickToolButtonSpec(
            label = if (dockState.voiceListening) strings.deck.dockVoiceActive else "🎙",
            accent = if (dockState.voiceListening) tokens.dangerAccent else tokens.textUtility,
            active = dockState.voiceListening,
            weight = if (isCompactWidth) 0.90f else 0.96f,
            onClick = callbacks.onToggleVoice
        )
    )
    if (dockState.layoutUnlocked && DockToolAction.LAYOUT_LOCK !in dockState.pinnedDockTools) {
        add(
            QuickToolButtonSpec(
                label = "🔓",
                accent = tokens.selectedText,
                active = true,
                weight = 0.78f,
                onClick = callbacks.onToggleLayoutLock
            )
        )
    }
    for (action in dockState.pinnedDockTools) {
        if (dockState.hideHandModeControls && action == DockToolAction.HAND_MODE) continue
        add(
            buildPinnedDockButtonSpec(
                action = action,
                isCompactWidth = isCompactWidth,
                dockState = dockState,
                callbacks = callbacks,
                env = env
            )
        )
    }
    callbacks.onHideKeyboard?.let { onHide ->
        add(hideKeyboardDockButtonSpec(tokens, strings, onHide))
    }
    add(
        QuickToolButtonSpec(
            label = "≡",
            accent = tokens.primaryAccent,
            active = false,
            weight = 0.78f,
            onClick = callbacks.onOpenQuickMenu
        )
    )
}

private fun buildPinnedDockButtonSpec(
    action: DockToolAction,
    isCompactWidth: Boolean,
    dockState: DeckDockToolState,
    callbacks: DeckDockToolCallbacks,
    env: DockButtonStyleEnv
): QuickToolButtonSpec {
    val tokens = env.tokens
    val strings = env.strings
    return when (action) {
        DockToolAction.HAND_MODE -> QuickToolButtonSpec(
            label = if (dockState.handMode == DeckHandMode.SPLIT) {
                strings.deck.dockOneHandedToggle
            } else {
                strings.dockMergedHandToggleLabel(dockState.handMode)
            },
            accent = tokens.textUtility,
            active = false,
            weight = if (isCompactWidth) 1.0f else 1.08f,
            onClick = callbacks.onCycleHandMode
        )
        DockToolAction.LAYOUT_LOCK -> QuickToolButtonSpec(
            label = if (dockState.layoutUnlocked) "🔓" else "🔒",
            accent = if (dockState.layoutUnlocked) tokens.selectedText else tokens.textUtility,
            active = dockState.layoutUnlocked,
            weight = 0.78f,
            onClick = callbacks.onToggleLayoutLock
        )
        DockToolAction.SCREENSAVER -> QuickToolButtonSpec(
            label = "🌙",
            accent = tokens.textUtility,
            active = false,
            weight = 0.78f,
            onClick = callbacks.onEnterScreensaver
        )
        DockToolAction.SSH_SYNC -> QuickToolButtonSpec(
            label = "⇅",
            accent = if (env.sshSyncConnected) tokens.infoAccent else tokens.textMuted,
            active = false,
            weight = 0.78f,
            onClick = { if (env.sshSyncConnected) callbacks.onOpenSshSync() }
        )
        DockToolAction.SETTINGS -> QuickToolButtonSpec(
            label = "⚙",
            accent = tokens.textUtility,
            active = false,
            weight = 0.78f,
            onClick = callbacks.onOpenSettings
        )
    }
}

private fun buildRightDockButtonSpecs(
    isCompactWidth: Boolean,
    dockState: DeckDockToolState,
    callbacks: DeckDockToolCallbacks,
    env: DockButtonStyleEnv
): List<QuickToolButtonSpec> = buildList {
    val tokens = env.tokens
    val strings = env.strings
    add(
        QuickToolButtonSpec(
            label = if (dockState.voiceListening) strings.deck.dockVoiceActive else "🎙",
            accent = if (dockState.voiceListening) tokens.dangerAccent else tokens.textUtility,
            active = dockState.voiceListening,
            weight = if (isCompactWidth) 0.90f else 0.96f,
            onClick = callbacks.onToggleVoice
        )
    )
    add(
        QuickToolButtonSpec(
            label = "📖",
            accent = tokens.textUtility,
            active = false,
            weight = 0.86f,
            onClick = callbacks.onOpenBookReader
        )
    )
    add(
        QuickToolButtonSpec(
            label = strings.deck.dockOneHandedToggle,
            accent = tokens.textUtility,
            active = false,
            weight = 0.94f,
            onClick = callbacks.onCycleHandMode
        )
    )
    add(
        QuickToolButtonSpec(
            label = if (dockState.layoutUnlocked) "🔓" else "🔒",
            accent = if (dockState.layoutUnlocked) tokens.selectedText else tokens.textUtility,
            active = dockState.layoutUnlocked,
            weight = 0.74f,
            onClick = callbacks.onToggleLayoutLock
        )
    )
    add(
        QuickToolButtonSpec(
            label = "🌙",
            accent = tokens.textUtility,
            active = false,
            weight = 0.74f,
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
            weight = 0.74f,
            onClick = callbacks.onOpenSettings
        )
    )
}

@Composable
internal fun DeckQuickToolbarRow(
    buttons: List<QuickToolButtonSpec>,
    spacing: Dp,
    buttonHeight: Dp,
    fontSizeDp: Dp = 11.dp
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(spacing)
    ) {
        for (spec in buttons) {
            QuickToolButton(
                spec = spec,
                modifier = Modifier.weight(spec.weight),
                buttonHeight = buttonHeight,
                fontSizeDp = fontSizeDp
            )
        }
    }
}

@Composable
private fun RightDeckBottomDock(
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
    val showVoiceBanner = dockState.voiceListening || dockState.voicePartial.isNotEmpty()
    val buttonHeight = if (showVoiceBanner) {
        maxOf(46.dp, with(density) { 15.sp.toDp() + 18.dp })
    } else {
        maxOf(52.dp, with(density) { 15.sp.toDp() + 24.dp })
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(dockHeight)
    ) {
        val isCompactWidth = maxWidth < 205.dp
        val buttonSpacing = if (isCompactWidth) 2.5.dp else 4.dp
        val horizontalPad = if (isCompactWidth) 4.dp else 6.dp
        val buttonFontSizeDp = if (isCompactWidth) 9.dp else 10.5.dp
        val env = DockButtonStyleEnv(
            tokens = tokens,
            strings = strings,
            sshSyncConnected = sshSyncConnected
        )
        val buttons = if (dockState.isStreamlinedLayout) {
            buildStreamlinedDockButtonSpecs(
                isCompactWidth = isCompactWidth,
                dockState = dockState,
                callbacks = toolCallbacks,
                env = env
            )
        } else {
            buildRightDockButtonSpecs(
                isCompactWidth = isCompactWidth,
                dockState = dockState,
                callbacks = toolCallbacks,
                env = env
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = horizontalPad, vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)
        ) {
            if (showVoiceBanner) {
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
                    overflow = TextOverflow.Ellipsis
                )
            }

            DeckQuickToolbarRow(
                buttons = buttons,
                spacing = buttonSpacing,
                buttonHeight = buttonHeight,
                fontSizeDp = buttonFontSizeDp
            )
        }
    }
}
