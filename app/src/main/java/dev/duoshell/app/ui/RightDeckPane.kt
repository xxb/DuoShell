/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.duoshell.app.settings.DockToolAction
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ssh.ShellSession
import dev.duoshell.app.ui.dock.SharedRightDeckBottomDock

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
    val dockState = DeckDockToolState(
        layoutUnlocked = columnState.layoutUnlocked,
        voiceListening = voice.isListening,
        voicePartial = voice.partialText,
        voiceHintKind = voice.hintKind,
        isStreamlinedLayout = columnState.isStreamlinedLayout,
        pinnedDockTools = columnState.pinnedDockTools,
        handMode = columnState.handMode,
        activeSession = columnState.activeSession
    )
    SharedSplitDeckColumn(
        config = SharedSplitColumnConfig(
            widthDp = columnState.widthDp,
            keypadHeightDp = columnState.effectiveKeypadHeightDp,
            bottomDockHeightDp = columnState.effectiveBottomDockHeightDp,
            bottomPaddingDp = columnState.effectiveBottomPaddingDp,
            layoutUnlocked = columnState.layoutUnlocked,
            visualTheme = columnState.visualTheme,
            neonGlassIntensity = columnState.neonGlassIntensity,
            auroraPhaseRad = aurora.phaseRad,
            auroraEnergy = effectiveAuroraEnergy,
            mirrorHorizontally = true,
            auxState = SharedUpperAuxState(
                auxRows = columnState.auxRows,
                modifiers = columnState.modifiers,
                isStreamlinedLayout = columnState.isStreamlinedLayout,
                auxCollapsed = columnState.auxCollapsed,
                onToggleAuxCollapsed = columnState.onToggleAuxCollapsed
            ),
            keypadRows = columnState.keypadRows,
            onDragKeypadHeight = columnState.onDragKeypadHeight
        ),
        gridBindings = columnDeps.gridBindings,
        modifier = deckOrbitDimModifier,
        bayContent = { bayModifier ->
            BoundDeckModuleBay(
                module = columnState.bayModule,
                onSelectModule = columnState.onSelectBayModule,
                actions = columnDeps.bayActions,
                modifier = bayModifier
            )
        },
        bottomDockContent = {
            val observeSshSync = dockState.isStreamlinedLayout && DockToolAction.SSH_SYNC in dockState.pinnedDockTools
            val sshSyncConnected = if (observeSshSync) {
                rememberSshSyncAvailable(dockState.activeSession)
            } else {
                false
            }
            SharedRightDeckBottomDock(
                dockToolState = dockState.toShared(sshSyncAvailable = sshSyncConnected),
                toolCallbacks = columnDeps.toolCallbacks.toShared(),
                dockHeight = columnState.effectiveBottomDockHeightDp.dp
            )
        }
    )
}

@Composable
internal fun rememberSshSyncAvailable(activeSession: ShellSession?): Boolean {
    val stateFlow = activeSession?.state ?: return false
    val connState by key(stateFlow) { stateFlow.collectAsState() }
    return connState == ConnectionState.CONNECTED && activeSession.canStageRemoteSshSync
}
