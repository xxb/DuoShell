/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import dev.duoshell.app.ssh.SshVaultEntryKind
import dev.duoshell.app.ssh.SshVaultEntryMetadata
import dev.duoshell.app.ui.i18n.AppStrings
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.settings.resolveVaultDialogSizeFractions
import dev.duoshell.app.ui.ssh.HostManagerVaultPort
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import kotlinx.coroutines.launch

fun formatVaultEntryKindLabel(kind: SshVaultEntryKind, strings: AppStrings): String = when (kind) {
    SshVaultEntryKind.PRIVATE_KEY -> strings.ssh.vaultKindPrivateKey
    SshVaultEntryKind.PUBLIC_KEY -> strings.ssh.vaultKindPublicKey
    SshVaultEntryKind.CONFIG -> strings.ssh.vaultKindConfig
    SshVaultEntryKind.KNOWN_HOSTS -> strings.ssh.vaultKindKnownHosts
    SshVaultEntryKind.AUTHORIZED_KEYS -> strings.ssh.vaultKindAuthorizedKeys
    SshVaultEntryKind.OTHER -> strings.ssh.vaultKindOther
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HostManagerVaultToolbar(
    onOpenSync: (() -> Unit)? = null,
    onOpenVaultBrowser: (() -> Unit)? = null,
    onOpenOpenSshImport: (() -> Unit)? = null
) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (onOpenSync != null) {
            Button(
                onClick = onOpenSync,
                colors = ButtonDefaults.buttonColors(containerColor = tokens.primaryAccent),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    text = strings.ssh.syncSshButton,
                    color = tokens.onPrimaryAccent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (onOpenOpenSshImport != null) {
            OutlinedButton(
                onClick = onOpenOpenSshImport,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text(
                    text = strings.ssh.importSshConfigButton,
                    color = tokens.textUtility,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (onOpenVaultBrowser != null) {
            OutlinedButton(
                onClick = onOpenVaultBrowser,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text(
                    text = strings.ssh.vaultBrowserButton,
                    color = tokens.textUtility,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun SshVaultEntriesDialog(vaultPort: HostManagerVaultPort, onDismiss: () -> Unit) {
    val strings = LocalAppStrings.current
    val scope = rememberCoroutineScope()
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    var entries by remember { mutableStateOf<List<SshVaultEntryMetadata>>(emptyList()) }
    var vaultError by remember { mutableStateOf<String?>(null) }
    var refreshTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(vaultPort, refreshTick) {
        vaultPort.listAllEntries()
            .onSuccess {
                entries = it
                vaultError = null
            }
            .onFailure { err ->
                entries = emptyList()
                vaultError = err.message ?: err::class.simpleName ?: "Error"
            }
    }

    VaultDialogShell(
        title = strings.ssh.vaultBrowserTitle,
        widthFraction = 0.66f,
        heightFraction = 0.76f,
        onDismiss = onDismiss
    ) {
        Column(modifier = Modifier.fillMaxWidth().fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = strings.ssh.vaultBrowserSubtitle, color = tokens.textSecondary, fontSize = 11.sp)
            if (vaultError != null) {
                Text(
                    text = "${strings.ssh.vaultReadFailedPrefix}$vaultError",
                    color = tokens.dangerAccent,
                    fontSize = 11.sp
                )
            }
            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (entries.isEmpty() && vaultError == null) {
                    Text(strings.ssh.vaultEmptyNotice, color = tokens.textMuted, fontSize = 12.sp)
                }
                for (meta in entries) {
                    VaultMetadataRowCard(
                        meta = meta,
                        onDelete = {
                            scope.launch {
                                vaultPort.removeEntry(meta.logicalPath).onFailure { err ->
                                    vaultError = err.message ?: err::class.simpleName ?: "Error"
                                }
                                refreshTick++
                            }
                        }
                    )
                }
            }
            OutlinedButton(onClick = onDismiss) { Text(strings.common.close) }
        }
    }
}

@Composable
private fun VaultMetadataRowCard(meta: SshVaultEntryMetadata, onDelete: () -> Unit) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val kindLabel = formatVaultEntryKindLabel(meta.kind, strings)
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = tokens.cardBg,
        border = BorderStroke(1.dp, tokens.border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = meta.logicalPath,
                    color = tokens.textPrimary,
                    fontSize = 12.sp,
                    fontFamily = LocalCyberMonoFont.current
                )
                Text(
                    text = "$kindLabel · ${meta.sizeBytes} B",
                    color = tokens.textSecondary,
                    fontSize = 10.sp
                )
            }
            TextButton(onClick = onDelete) {
                Text(strings.common.deleteShort, color = tokens.dangerAccent, fontSize = 11.sp)
            }
        }
    }
}

@Composable
fun VaultDialogShell(
    title: String,
    widthFraction: Float,
    heightFraction: Float,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val tokens = themeSurfaceTokens(visualTheme)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 8.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            val (resolvedW, resolvedH) = resolveVaultDialogSizeFractions(
                maxWidthDp = maxWidth.value,
                wideWidthFraction = widthFraction,
                wideHeightFraction = heightFraction
            )
            Surface(
                modifier = Modifier.fillMaxWidth(resolvedW).fillMaxHeight(resolvedH),
                shape = RoundedCornerShape(14.dp),
                color = Color.Transparent,
                shadowElevation = 18.dp
            ) {
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .liquidGlassPanel(
                            visualTheme = visualTheme,
                            intensity = intensity,
                            cornerRadius = 14.dp,
                            classicFill = tokens.panelBg,
                            classicBorder = tokens.border,
                            glassFill = NeonGlassColors.GlassOverlay.copy(alpha = 0.92f),
                            topLeftRim = NeonGlassColors.NeonCyanSoft.copy(alpha = 0.45f),
                            bottomRightRim = NeonGlassColors.NeonPink.copy(alpha = 0.30f),
                            topSheenAlpha = 0.14f,
                            ambientAuroraOverlay = true,
                            strokeWidthDp = 1.2.dp
                        )
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = title,
                            color = tokens.infoAccent,
                            fontWeight = FontWeight.Bold,
                            fontFamily = LocalCyberMonoFont.current,
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onDismiss) { Text("✕", color = tokens.textSecondary) }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    content()
                }
            }
        }
    }
}
