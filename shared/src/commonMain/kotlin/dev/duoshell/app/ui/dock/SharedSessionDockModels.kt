/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.dock

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import dev.duoshell.app.platform.DuoShellPlatformCapabilities
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DeckProportionConstraints
import dev.duoshell.app.settings.DockToolAction
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ssh.DisconnectReason
import dev.duoshell.app.ui.i18n.AppStrings
import dev.duoshell.app.ui.theme.DeckSurfaceTokens
import dev.duoshell.app.ui.voice.VoiceHintKind

@Immutable
data class SessionTabItem(
    val id: String,
    val title: String,
    val oscTitle: String = "",
    val isSandbox: Boolean,
    val connectionState: ConnectionState,
    val disconnectReason: DisconnectReason = DisconnectReason.NONE,
    val hasUnreadOutput: Boolean = false
)

@Immutable
data class SessionDockState(
    val tabs: List<SessionTabItem>,
    val activeTabId: String?,
    val closeArmedTabId: String?,
    val hapticEnabled: Boolean,
    val onSelectTab: (String) -> Unit,
    val onToggleCloseArm: (tabId: String, isSandbox: Boolean, isLongPress: Boolean) -> Unit,
    val onCloseTab: (String) -> Unit,
    val onClearCloseArm: () -> Unit,
    val onCreateTab: (() -> Unit)? = null
)

@Immutable
data class QuickToolButtonSpec(
    val label: String,
    val accent: Color,
    val active: Boolean,
    val weight: Float,
    val onClick: () -> Unit,
    val contentDescription: String? = null
)

@Immutable
data class SharedDockToolState(
    val layoutUnlocked: Boolean,
    val voiceListening: Boolean = false,
    val voicePartial: String = "",
    val voiceHintKind: VoiceHintKind = VoiceHintKind.NONE,
    val isStreamlinedLayout: Boolean = true,
    val pinnedDockTools: List<DockToolAction> = emptyList(),
    val handMode: DeckHandMode = DeckHandMode.SPLIT,
    val sshSyncAvailable: Boolean = false,
    val hideHandModeControls: Boolean = false
)

@Immutable
data class SharedDockToolCallbacks(
    val onOpenHosts: () -> Unit,
    val onOpenSettings: () -> Unit,
    val onToggleVoice: () -> Unit = {},
    val onOpenBookReader: () -> Unit = {},
    val onCycleHandMode: () -> Unit = {},
    val onToggleLayoutLock: () -> Unit = {},
    val onEnterScreensaver: () -> Unit = {},
    val onOpenQuickMenu: () -> Unit = {},
    val onOpenSshSync: () -> Unit = {},
    val onHideKeyboard: (() -> Unit)? = null
)

@Immutable
data class DockButtonStyleEnv(
    val tokens: DeckSurfaceTokens,
    val strings: AppStrings,
    val sshSyncConnected: Boolean = false,
    val capabilities: DuoShellPlatformCapabilities = DuoShellPlatformCapabilities.AndroidDefault
)

@Composable
fun rememberEffectiveBottomDockHeightDp(): Float {
    val density = LocalDensity.current
    return maxOf(
        DeckProportionConstraints.BOTTOM_DOCK_HEIGHT_DP,
        with(density) { 30.sp.toDp().value + 48f }
    )
}

@Composable
fun rememberEffectiveDualScreenDockHeightsDp(): Pair<Float, Float> {
    val density = LocalDensity.current
    val singleRowDp = maxOf(
        DeckProportionConstraints.DUAL_SCREEN_SINGLE_ROW_DOCK_HEIGHT_DP,
        with(density) { 15.sp.toDp().value + 20f }
    )
    val twoRowDp = maxOf(
        DeckProportionConstraints.DUAL_SCREEN_TWO_ROW_DOCK_HEIGHT_DP,
        with(density) { 30.sp.toDp().value + 36f }
    )
    return singleRowDp to twoRowDp
}

fun resolveNextCloseArmedSessionId(
    currentArmedId: String?,
    targetSessionId: String,
    isSandbox: Boolean,
    isLongPress: Boolean
): String? {
    if (isSandbox || !isLongPress) return null
    return if (currentArmedId == targetSessionId) null else targetSessionId
}

fun resolveConnectionStatusLabel(
    connState: ConnectionState,
    disconnectReason: DisconnectReason,
    strings: AppStrings? = null
): String = if (strings != null) {
    strings.connectionStatusPillLabel(connState, disconnectReason)
} else {
    when (connState) {
        ConnectionState.CONNECTED -> "CONNECTED"
        ConnectionState.CONNECTING ->
            if (disconnectReason == DisconnectReason.ABNORMAL_DROP) "RECONNECTING" else "CONNECTING"
        ConnectionState.SANDBOX -> "SANDBOX"
        ConnectionState.ERROR ->
            if (disconnectReason == DisconnectReason.ABNORMAL_DROP) "DROPPED" else "ERROR"
        ConnectionState.DISCONNECTED ->
            if (disconnectReason == DisconnectReason.ABNORMAL_DROP) "DROPPED" else "DISCONNECTED"
    }
}
