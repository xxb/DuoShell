/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ios

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import dev.duoshell.app.platform.LocalPlatformCapabilities
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ssh.DisconnectReason
import dev.duoshell.app.ui.components.EinkAntiGhostingOverlay
import dev.duoshell.app.ui.components.TerminalConnectionBannerSpec
import dev.duoshell.app.ui.components.TerminalConnectionOverlayBanner
import dev.duoshell.app.ui.components.TerminalSelectionCopiedPillOverlay
import dev.duoshell.app.ui.dock.DeckBottomDockSeparator
import dev.duoshell.app.ui.dock.SessionDockState
import dev.duoshell.app.ui.dock.SessionTabItem
import dev.duoshell.app.ui.dock.SharedDockToolCallbacks
import dev.duoshell.app.ui.dock.SharedDockToolState
import dev.duoshell.app.ui.dock.SharedMergedDeckBottomDock
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.LocalCyberMonoTypeface
import dev.duoshell.terminal.DuoShellTerminalView
import dev.duoshell.terminal.LocalTerminalPalette
import dev.duoshell.terminal.TerminalCursorAnchor
import dev.duoshell.terminal.TerminalEmulator
import dev.duoshell.terminal.defaultMonospaceTypeface
import platform.UIKit.UIPasteboard

@Immutable
internal data class IosTerminalViewportBindings(
    val sessionController: IosDuoShellSessionController,
    val activeEmulator: TerminalEmulator,
    val fontSizeSp: Float,
    val copiedBadgeSeq: Long,
    val einkRefreshSeq: Long,
    val connectionBannerSpec: TerminalConnectionBannerSpec?,
    val onSelectionCopied: () -> Unit,
    val onTriggerEinkRefresh: () -> Unit,
    val onRetryConnection: () -> Unit,
    val onDismissBanner: () -> Unit,
    val onTapTerminal: () -> Unit,
    val onFontSizeChange: (Float) -> Unit,
    val onCursorAnchorChanged: (TerminalCursorAnchor?) -> Unit
)

@Immutable
internal data class IosUnifiedDockBindings(
    val settings: AppSettings,
    val tabs: List<SessionTabItem>,
    val activeTabId: String?,
    val closeArmedTabId: String?,
    val dockHeightDp: Float,
    val onSelectTab: (String) -> Unit,
    val onToggleCloseArm: (tabId: String, isSandbox: Boolean, isLongPress: Boolean) -> Unit,
    val onCloseTab: (String) -> Unit,
    val onClearCloseArm: () -> Unit,
    val onCreateTab: () -> Unit,
    val onOpenHosts: () -> Unit,
    val onOpenSettings: () -> Unit,
    val onOpenQuickMenu: () -> Unit,
    val onHideKeyboard: (() -> Unit)?
)

internal fun mapIosConnectionState(
    state: IosSshConnectionState,
    hasProfile: Boolean
): Pair<ConnectionState, DisconnectReason> = when (state) {
    IosSshConnectionState.CONNECTED -> ConnectionState.CONNECTED to DisconnectReason.NONE
    IosSshConnectionState.CONNECTING -> ConnectionState.CONNECTING to DisconnectReason.NONE
    IosSshConnectionState.ERROR -> ConnectionState.ERROR to DisconnectReason.ABNORMAL_DROP
    IosSshConnectionState.DISCONNECTED -> if (hasProfile) {
        ConnectionState.DISCONNECTED to DisconnectReason.USER_EOF_EXIT
    } else {
        ConnectionState.SANDBOX to DisconnectReason.NONE
    }
}

internal fun mapIosTabsToSessionItems(tabs: List<IosSessionTabSnapshot>): List<SessionTabItem> = tabs.map { tab ->
    val hasProfile = tab.profileId != null
    val (connState, reason) = mapIosConnectionState(tab.connectionState, hasProfile)
    SessionTabItem(
        id = tab.id,
        title = tab.title,
        isSandbox = !hasProfile && tab.connectionState != IosSshConnectionState.ERROR && tabs.size <= 1,
        connectionState = connState,
        disconnectReason = reason,
        hasUnreadOutput = tab.hasUnreadOutput
    )
}

@Composable
internal fun IosTerminalViewportPane(
    bindings: IosTerminalViewportBindings,
    panPx: Float,
    onTerminalHeightPx: ((Int) -> Unit)?,
    modifier: Modifier = Modifier
) {
    val paletteSpec = LocalTerminalPalette.current
    val strings = LocalAppStrings.current
    val monoTypeface = LocalCyberMonoTypeface.current ?: remember { defaultMonospaceTypeface() }
    val overlayTopInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)

    Box(
        modifier = modifier
            .clipToBounds()
            .onSizeChanged { onTerminalHeightPx?.invoke(it.height) }
    ) {
        DuoShellTerminalView(
            emulator = bindings.activeEmulator,
            fontSizeSp = bindings.fontSizeSp,
            typeface = monoTypeface,
            onFontSizeChange = bindings.onFontSizeChange,
            onTerminalResize = { cols, rows, _, _ ->
                bindings.sessionController.resizeTerminal(cols, rows)
            },
            onRemoteBytes = { bytes -> bindings.sessionController.sendInputBytes(bytes) },
            onTap = bindings.onTapTerminal,
            onCursorAnchorChanged = bindings.onCursorAnchorChanged,
            onLocalSelectionCopy = { copied ->
                UIPasteboard.generalPasteboard.string = copied
                bindings.onSelectionCopied()
            },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { translationY = -panPx }
        )

        bindings.connectionBannerSpec?.let { spec ->
            TerminalConnectionOverlayBanner(
                spec = spec,
                onRetry = bindings.onRetryConnection,
                onDismiss = bindings.onDismissBanner,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(overlayTopInsets)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            )
        }

        TerminalSelectionCopiedPillOverlay(
            copiedBadgeSeq = bindings.copiedBadgeSeq,
            paletteSpec = paletteSpec,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .windowInsetsPadding(overlayTopInsets)
                .padding(top = if (bindings.connectionBannerSpec != null) 42.dp else 10.dp)
        )

        if (paletteSpec.isMonochrome) {
            EinkAntiGhostingOverlay(
                einkRefreshSeq = bindings.einkRefreshSeq,
                onRequestRefresh = bindings.onTriggerEinkRefresh,
                contentDesc = strings.deck.einkFullRefreshAction
            )
        }
    }
}

@Composable
internal fun IosUnifiedBottomDock(bindings: IosUnifiedDockBindings) {
    val sessionDockState = remember(bindings) {
        SessionDockState(
            tabs = bindings.tabs,
            activeTabId = bindings.activeTabId,
            closeArmedTabId = bindings.closeArmedTabId,
            hapticEnabled = bindings.settings.hapticEnabled,
            onSelectTab = bindings.onSelectTab,
            onToggleCloseArm = bindings.onToggleCloseArm,
            onCloseTab = bindings.onCloseTab,
            onClearCloseArm = bindings.onClearCloseArm,
            onCreateTab = bindings.onCreateTab
        )
    }
    val toolState = remember(
        bindings.settings.isStreamlinedLayout,
        bindings.settings.pinnedDockTools,
        bindings.settings.handMode
    ) {
        SharedDockToolState(
            layoutUnlocked = false,
            isStreamlinedLayout = bindings.settings.isStreamlinedLayout,
            pinnedDockTools = bindings.settings.pinnedDockTools,
            handMode = bindings.settings.handMode,
            hideHandModeControls = true
        )
    }
    val toolCallbacks = remember(
        bindings.onOpenHosts,
        bindings.onOpenSettings,
        bindings.onOpenQuickMenu,
        bindings.onHideKeyboard
    ) {
        SharedDockToolCallbacks(
            onOpenHosts = bindings.onOpenHosts,
            onOpenSettings = bindings.onOpenSettings,
            onOpenQuickMenu = bindings.onOpenQuickMenu,
            onHideKeyboard = bindings.onHideKeyboard
        )
    }
    DeckBottomDockSeparator()
    SharedMergedDeckBottomDock(
        handMode = bindings.settings.handMode,
        sessionDockState = sessionDockState,
        dockToolState = toolState,
        toolCallbacks = toolCallbacks,
        dockHeight = bindings.dockHeightDp.dp,
        capabilities = LocalPlatformCapabilities.current
    )
}
