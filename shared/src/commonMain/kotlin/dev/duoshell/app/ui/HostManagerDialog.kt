/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.duoshell.app.ssh.AuthMethod
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ssh.HostProfile
import dev.duoshell.app.ssh.HostSecret
import dev.duoshell.app.ssh.TrustedHostKeyEntry
import dev.duoshell.app.ui.components.HostManagerVaultToolbar
import dev.duoshell.app.ui.components.OpenSshConfigImportDialog
import dev.duoshell.app.ui.components.SshVaultEntriesDialog
import dev.duoshell.app.ui.components.TrustedHostKeysSection
import dev.duoshell.app.ui.components.liquidGlassPanel
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.settings.resolveHostManagerSizeFractions
import dev.duoshell.app.ui.ssh.HostManagerActiveSessionInfo
import dev.duoshell.app.ui.ssh.HostManagerPlatformHooks
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.themeSurfaceTokens

private enum class HostManagerPage {
    HOSTS_LIST,
    EDITOR
}

@Immutable
private data class HostManagerListUiState(
    val profiles: List<HostProfile>,
    val currentPage: HostManagerPage,
    val activeSessionInfo: HostManagerActiveSessionInfo,
    val trustedHosts: List<TrustedHostKeyEntry>,
    val supportsEndpointFailover: Boolean = true
)

@Immutable
private data class SavedHostCardActions(
    val onConnect: () -> Unit,
    val onEdit: () -> Unit,
    val onDelete: () -> Unit
)

@Immutable
private data class HostManagerListActions(
    val onBackToList: () -> Unit,
    val onNewHost: () -> Unit,
    val onEditHost: (HostProfile) -> Unit,
    val onConnectExisting: (HostProfile) -> Unit,
    val onDeleteHost: (String) -> Unit,
    val onResetTrustedHost: (String) -> Unit,
    val onOpenSync: (() -> Unit)?,
    val onOpenVaultBrowser: (() -> Unit)?,
    val onOpenOpenSshImport: (() -> Unit)?
)

fun resolveHostEditorPairFields(availableWidthDp: Float): Boolean =
    !availableWidthDp.isFinite() || availableWidthDp >= 420f

@Suppress("LongParameterList")
@Composable
fun SharedHostManagerDialog(
    profiles: List<HostProfile>,
    getSecret: (String) -> HostSecret,
    onConnectExisting: (HostProfile) -> Unit,
    onSaveHost: (HostProfile, HostSecret, Boolean) -> Boolean,
    onDeleteHost: (String) -> Unit,
    onDismiss: () -> Unit,
    platformHooks: HostManagerPlatformHooks,
    activeSessionInfo: HostManagerActiveSessionInfo = HostManagerActiveSessionInfo()
) {
    val form = remember { HostEditorFormState() }
    var currentPage by rememberSaveable { mutableStateOf(HostManagerPage.HOSTS_LIST) }
    var showVaultBrowser by remember { mutableStateOf(false) }
    var showOpenSshImport by remember { mutableStateOf(false) }
    val trustedHosts = platformHooks.tofuPort?.trustedHosts?.collectAsState()?.value.orEmpty()

    val editorCallbacks = rememberHostEditorCallbacks(
        form = form,
        platformHooks = platformHooks,
        getSecret = getSecret,
        onSaveHost = onSaveHost,
        onSavedToList = {
            form.loadForEdit(null, getSecret)
            currentPage = HostManagerPage.HOSTS_LIST
        },
        onDismiss = onDismiss
    )

    val listState = HostManagerListUiState(
        profiles = profiles,
        currentPage = currentPage,
        activeSessionInfo = activeSessionInfo,
        trustedHosts = trustedHosts,
        supportsEndpointFailover = platformHooks.supportsEndpointFailover
    )
    val listActions = HostManagerListActions(
        onBackToList = {
            form.saveErrorBanner = ""
            currentPage = HostManagerPage.HOSTS_LIST
        },
        onNewHost = {
            form.loadForEdit(null, getSecret)
            currentPage = HostManagerPage.EDITOR
        },
        onEditHost = { profile ->
            form.loadForEdit(profile, getSecret)
            currentPage = HostManagerPage.EDITOR
        },
        onConnectExisting = { profile ->
            onConnectExisting(profile)
            onDismiss()
        },
        onDeleteHost = onDeleteHost,
        onResetTrustedHost = { canonical -> platformHooks.tofuPort?.resetTrustedHost(canonical) },
        onOpenSync = platformHooks.onOpenRemoteSync,
        onOpenVaultBrowser = platformHooks.vaultPort?.let { ({ showVaultBrowser = true }) },
        onOpenOpenSshImport = platformHooks.openSshImportPort?.let { ({ showOpenSshImport = true }) }
    )

    HostManagerDialogContent(
        listState = listState,
        listActions = listActions,
        editorState = form.toEditorUiState(platformHooks.privateKeyMode, platformHooks.supportsEndpointFailover),
        editorCallbacks = editorCallbacks,
        onDismiss = onDismiss
    )

    val vaultPort = platformHooks.vaultPort
    if (showVaultBrowser && vaultPort != null) {
        SshVaultEntriesDialog(
            vaultPort = vaultPort,
            onDismiss = {
                showVaultBrowser = false
                form.vaultKeyRefreshTick++
            }
        )
    }

    val importPort = platformHooks.openSshImportPort
    if (showOpenSshImport && importPort != null) {
        OpenSshConfigImportDialog(
            importPort = importPort,
            onImported = { form.vaultKeyRefreshTick++ },
            onDismiss = { showOpenSshImport = false }
        )
    }
}

@Composable
private fun HostManagerDialogContent(
    listState: HostManagerListUiState,
    listActions: HostManagerListActions,
    editorState: HostDraftEditorState,
    editorCallbacks: HostDraftEditorCallbacks,
    onDismiss: () -> Unit
) {
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val tokens = themeSurfaceTokens(visualTheme)

    Dialog(
        onDismissRequest = {
            if (listState.currentPage == HostManagerPage.EDITOR) listActions.onBackToList() else onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 8.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            val isWide = maxWidth >= 680.dp
            val (widthFraction, heightFraction) = resolveHostManagerSizeFractions(maxWidth.value)

            Surface(
                modifier = Modifier
                    .fillMaxWidth(widthFraction)
                    .widthIn(max = 620.dp)
                    .fillMaxHeight(heightFraction),
                shape = RoundedCornerShape(14.dp),
                color = Color.Transparent,
                shadowElevation = 18.dp
            ) {
                val panelModifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(14.dp))
                    .liquidGlassPanel(
                        visualTheme = visualTheme,
                        intensity = intensity,
                        cornerRadius = 14.dp,
                        classicFill = tokens.panelBg,
                        classicBorder = tokens.border,
                        glassFill = NeonGlassColors.GlassOverlay.copy(alpha = 0.90f),
                        topLeftRim = NeonGlassColors.NeonCyanSoft.copy(alpha = 0.42f + 0.24f * intensity),
                        bottomRightRim = NeonGlassColors.NeonPink.copy(alpha = 0.28f + 0.24f * intensity),
                        topSheenAlpha = 0.14f,
                        ambientAuroraOverlay = true,
                        strokeWidthDp = 1.2.dp
                    )
                    .padding(if (isWide) 16.dp else 12.dp)

                if (listState.currentPage == HostManagerPage.HOSTS_LIST) {
                    SavedHostsColumn(panelModifier, listState, listActions, onDismiss)
                } else {
                    HostEditorColumn(panelModifier, editorState, editorCallbacks, listActions.onBackToList, onDismiss)
                }
            }
        }
    }
}

@Composable
private fun SavedHostsColumn(
    modifier: Modifier,
    listState: HostManagerListUiState,
    listActions: HostManagerListActions,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val hasFooterTools = listActions.onOpenSync != null ||
        listActions.onOpenVaultBrowser != null ||
        listActions.onOpenOpenSshImport != null

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = strings.ssh.savedHostsTitle,
                color = tokens.primaryAccent,
                fontWeight = FontWeight.Bold,
                fontFamily = LocalCyberMonoFont.current,
                fontSize = 14.sp,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Button(
                onClick = listActions.onNewHost,
                colors = ButtonDefaults.buttonColors(containerColor = tokens.primaryAccent),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                modifier = Modifier.defaultMinSize(minWidth = 54.dp, minHeight = 32.dp)
            ) {
                Text(
                    strings.ssh.newHostButton,
                    color = tokens.onPrimaryAccent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            TextButton(
                onClick = onDismiss,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                modifier = Modifier.defaultMinSize(minWidth = 32.dp, minHeight = 32.dp)
            ) {
                Text("✕", color = tokens.textSecondary, fontSize = 14.sp)
            }
        }

        HorizontalDivider(color = tokens.border.copy(alpha = 0.55f))

        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (listState.profiles.isEmpty()) {
                Text(
                    text = strings.ssh.noSavedHostsHint,
                    color = tokens.textMuted,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            }
            for (profile in listState.profiles) {
                SavedHostCard(
                    profile = profile,
                    activeSessionInfo = listState.activeSessionInfo,
                    showFallbackBadge = listState.supportsEndpointFailover,
                    actions = SavedHostCardActions(
                        onConnect = { listActions.onConnectExisting(profile) },
                        onEdit = { listActions.onEditHost(profile) },
                        onDelete = { listActions.onDeleteHost(profile.id) }
                    )
                )
            }
            TrustedHostKeysSection(
                trustedHosts = listState.trustedHosts,
                onResetHost = listActions.onResetTrustedHost
            )
        }

        if (hasFooterTools) {
            HorizontalDivider(color = tokens.border.copy(alpha = 0.55f))
            HostVaultToolsFooter(
                hasHosts = listState.profiles.isNotEmpty(),
                onOpenSync = listActions.onOpenSync,
                onOpenVaultBrowser = listActions.onOpenVaultBrowser,
                onOpenOpenSshImport = listActions.onOpenOpenSshImport
            )
        }
    }
}

@Composable
private fun HostVaultToolsFooter(
    hasHosts: Boolean,
    onOpenSync: (() -> Unit)?,
    onOpenVaultBrowser: (() -> Unit)?,
    onOpenOpenSshImport: (() -> Unit)?
) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    var expanded by rememberSaveable(hasHosts) { mutableStateOf(!hasHosts) }

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .clickable { expanded = !expanded }
                .padding(horizontal = 2.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = strings.ssh.vaultToolsSectionTitle,
                color = tokens.textSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = if (expanded) "▾" else "▸",
                color = tokens.textSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }
        if (expanded) {
            HostManagerVaultToolbar(
                onOpenSync = onOpenSync,
                onOpenVaultBrowser = onOpenVaultBrowser,
                onOpenOpenSshImport = onOpenOpenSshImport
            )
        }
    }
}

@Composable
private fun SavedHostCard(
    profile: HostProfile,
    activeSessionInfo: HostManagerActiveSessionInfo,
    showFallbackBadge: Boolean,
    actions: SavedHostCardActions
) {
    val strings = LocalAppStrings.current
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val tokens = themeSurfaceTokens(visualTheme)
    val isActive = activeSessionInfo.activeProfileId == profile.id &&
        (
            activeSessionInfo.connectionState == ConnectionState.CONNECTED ||
                activeSessionInfo.connectionState == ConnectionState.CONNECTING
            )
    val authSummary = when {
        profile.authMethod == AuthMethod.PRIVATE_KEY && !profile.vaultKeyPath.isNullOrBlank() ->
            "${strings.ssh.authKeyBadge}:${profile.vaultKeyPath}"
        profile.authMethod == AuthMethod.PRIVATE_KEY -> strings.ssh.authKeyBadge
        else -> strings.ssh.authPasswordBadge
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .liquidGlassPanel(
                visualTheme = visualTheme,
                intensity = intensity,
                cornerRadius = 9.dp,
                classicFill = tokens.cardBg,
                classicBorder = tokens.border,
                glassFill = NeonGlassColors.GlassUtilityBase.copy(alpha = 0.56f),
                topLeftRim = NeonGlassColors.NeonCyanSoft.copy(alpha = 0.28f + 0.16f * intensity),
                bottomRightRim = NeonGlassColors.NeonPink.copy(alpha = 0.16f + 0.14f * intensity),
                topSheenAlpha = 0.10f
            )
            .clickable(onClickLabel = strings.common.connect, onClick = actions.onConnect)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = profile.displayTitle,
                    color = tokens.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (isActive) {
                    val badgeLabel = if (activeSessionInfo.connectionState == ConnectionState.CONNECTED) {
                        strings.ssh.connectedBadge
                    } else {
                        strings.ssh.connectingBadge
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = tokens.successAccent.copy(alpha = 0.18f),
                        border = BorderStroke(1.dp, tokens.successAccent.copy(alpha = 0.55f))
                    ) {
                        Text(
                            text = badgeLabel,
                            color = tokens.successAccent,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
                if (showFallbackBadge && profile.fallbackHosts.isNotEmpty()) {
                    FallbackCountBadge(profile.fallbackHosts.size, tokens.primaryAccent, strings)
                }
            }
            Text(
                text = "${profile.username}@${profile.host}:${profile.port} • $authSummary",
                color = tokens.textSecondary,
                fontSize = 11.sp,
                fontFamily = LocalCyberMonoFont.current,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
            if (isActive && activeSessionInfo.onDisconnect != null) {
                TextButton(
                    onClick = activeSessionInfo.onDisconnect,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                    modifier = Modifier.defaultMinSize(minWidth = 42.dp, minHeight = 32.dp)
                ) {
                    Text(strings.ssh.disconnectButton, color = tokens.warningAccent, fontSize = 11.sp)
                }
            }
            TextButton(
                onClick = actions.onEdit,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = Modifier.defaultMinSize(minWidth = 42.dp, minHeight = 32.dp)
            ) {
                Text(strings.common.edit, color = tokens.textSecondary, fontSize = 11.sp)
            }
            TextButton(
                onClick = actions.onDelete,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                modifier = Modifier.defaultMinSize(minWidth = 28.dp, minHeight = 32.dp)
            ) {
                Text("✕", color = tokens.dangerAccent, fontSize = 12.sp)
            }
        }
    }
}
