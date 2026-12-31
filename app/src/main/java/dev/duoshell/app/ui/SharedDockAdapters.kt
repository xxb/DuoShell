/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import dev.duoshell.app.platform.DuoShellPlatformCapabilities
import dev.duoshell.app.platform.LocalPlatformCapabilities
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ssh.DisconnectReason
import dev.duoshell.app.ui.dock.DockButtonStyleEnv
import dev.duoshell.app.ui.dock.QuickToolButtonSpec
import dev.duoshell.app.ui.dock.SessionDockState
import dev.duoshell.app.ui.dock.SessionTabItem
import dev.duoshell.app.ui.dock.SharedDockToolCallbacks
import dev.duoshell.app.ui.dock.SharedDockToolState
import dev.duoshell.app.ui.dock.buildMergedDockButtonSpecs as buildSharedMergedDockButtonSpecs
import dev.duoshell.app.ui.dock.buildRightDockButtonSpecs as buildSharedRightDockButtonSpecs
import dev.duoshell.app.ui.dock.buildStreamlinedDockButtonSpecs as buildSharedStreamlinedDockButtonSpecs
import dev.duoshell.app.ui.dock.resolveConnectionStatusLabel as resolveSharedConnectionStatusLabel
import dev.duoshell.app.ui.dock.resolveNextCloseArmedSessionId as resolveSharedNextCloseArmedSessionId
import dev.duoshell.app.ui.i18n.AppStrings
import dev.duoshell.app.ui.theme.DeckSurfaceTokens

internal fun resolveNextCloseArmedSessionId(
    currentArmedId: String?,
    targetSessionId: String,
    isSandbox: Boolean,
    isLongPress: Boolean
): String? = resolveSharedNextCloseArmedSessionId(
    currentArmedId = currentArmedId,
    targetSessionId = targetSessionId,
    isSandbox = isSandbox,
    isLongPress = isLongPress
)

internal fun resolveConnectionStatusLabel(
    connState: ConnectionState,
    disconnectReason: DisconnectReason,
    strings: AppStrings? = null
): String = resolveSharedConnectionStatusLabel(connState, disconnectReason, strings)

internal fun DeckDockToolState.toShared(sshSyncAvailable: Boolean = false): SharedDockToolState = SharedDockToolState(
    layoutUnlocked = layoutUnlocked,
    voiceListening = voiceListening,
    voicePartial = voicePartial,
    voiceHintKind = voiceHintKind,
    isStreamlinedLayout = isStreamlinedLayout,
    pinnedDockTools = pinnedDockTools,
    handMode = handMode,
    sshSyncAvailable = sshSyncAvailable,
    hideHandModeControls = hideHandModeControls
)

internal fun DeckDockToolCallbacks.toShared(): SharedDockToolCallbacks = SharedDockToolCallbacks(
    onOpenHosts = onOpenHosts,
    onOpenSettings = onOpenSettings,
    onToggleVoice = onToggleVoice,
    onOpenBookReader = onOpenBookReader,
    onCycleHandMode = onCycleHandMode,
    onToggleLayoutLock = onToggleLayoutLock,
    onEnterScreensaver = onEnterScreensaver,
    onOpenQuickMenu = onOpenQuickMenu,
    onOpenSshSync = onOpenSshSync,
    onHideKeyboard = onHideKeyboard
)

internal data class MergedDockRenderEnv(
    val tokens: DeckSurfaceTokens,
    val strings: AppStrings,
    val capabilities: DuoShellPlatformCapabilities = DuoShellPlatformCapabilities.AndroidDefault
)

internal fun buildStreamlinedDockButtonSpecs(
    isCompactWidth: Boolean,
    dockState: DeckDockToolState,
    callbacks: DeckDockToolCallbacks,
    env: DockButtonStyleEnv
): List<QuickToolButtonSpec> = buildSharedStreamlinedDockButtonSpecs(
    isCompactWidth = isCompactWidth,
    dockState = dockState.toShared(sshSyncAvailable = env.sshSyncConnected),
    callbacks = callbacks.toShared(),
    env = env
)

internal fun buildRightDockButtonSpecs(
    isCompactWidth: Boolean,
    dockState: DeckDockToolState,
    callbacks: DeckDockToolCallbacks,
    env: DockButtonStyleEnv
): List<QuickToolButtonSpec> = buildSharedRightDockButtonSpecs(
    isCompactWidth = isCompactWidth,
    dockState = dockState.toShared(sshSyncAvailable = env.sshSyncConnected),
    callbacks = callbacks.toShared(),
    env = env
)

internal fun buildMergedDockButtonSpecs(
    handMode: dev.duoshell.app.settings.DeckHandMode,
    isCompactWidth: Boolean,
    dockState: DeckDockToolState,
    callbacks: DeckDockToolCallbacks,
    env: MergedDockRenderEnv
): List<QuickToolButtonSpec> = buildSharedMergedDockButtonSpecs(
    handMode = handMode,
    isCompactWidth = isCompactWidth,
    dockState = dockState.toShared(),
    callbacks = callbacks.toShared(),
    env = DockButtonStyleEnv(
        tokens = env.tokens,
        strings = env.strings,
        capabilities = env.capabilities
    )
)

@Composable
internal fun rememberSessionDockState(sessionBindings: DeckSessionDockBindings): SessionDockState {
    val tabs = sessionBindings.sessions.map { session ->
        key(session.id) {
            val tabTitle by session.titleState.collectAsState()
            val oscTitle by session.oscTitleState.collectAsState()
            val connState by key(session.state) { session.state.collectAsState() }
            val disconnectReason by key(session.disconnectReasonState) {
                session.disconnectReasonState.collectAsState()
            }
            SessionTabItem(
                id = session.id,
                title = tabTitle,
                oscTitle = oscTitle,
                isSandbox = session.isSandbox,
                connectionState = connState,
                disconnectReason = disconnectReason
            )
        }
    }
    val activeTabId = sessionBindings.activeSession?.id
    val closeArmedTabId = sessionBindings.dialogState.closeArmedSessionId
    return remember(tabs, activeTabId, closeArmedTabId, sessionBindings) {
        SessionDockState(
            tabs = tabs,
            activeTabId = activeTabId,
            closeArmedTabId = closeArmedTabId,
            hapticEnabled = sessionBindings.hapticEnabled,
            onSelectTab = sessionBindings.onSelectSession,
            onToggleCloseArm = { id, isSandbox, isLongPress ->
                sessionBindings.dialogState.resolveCloseArmedSession(
                    targetSessionId = id,
                    isSandbox = isSandbox,
                    isLongPress = isLongPress
                )
            },
            onCloseTab = sessionBindings.onCloseSession,
            onClearCloseArm = sessionBindings.dialogState::clearCloseArmedSession
        )
    }
}

@Composable
internal fun currentAndroidDockEnv(
    tokens: DeckSurfaceTokens,
    strings: AppStrings,
    sshSyncConnected: Boolean = false
): DockButtonStyleEnv = DockButtonStyleEnv(
    tokens = tokens,
    strings = strings,
    sshSyncConnected = sshSyncConnected,
    capabilities = LocalPlatformCapabilities.current
)
