/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.ssh.SshVaultEntryMetadata
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.themeSurfaceTokens

@Immutable
data class HostPrivateKeyUiState(
    val selectedVaultKeyPath: String?,
    val vaultPrivateKeys: List<SshVaultEntryMetadata>,
    val pendingNewPrivateKeyInput: String,
    val pendingKeyName: String,
    val showImportKeyField: Boolean,
    val generatedPubKey: String,
    val passphrase: String,
    val statusBanner: String,
    val hasUnmigratedLegacyKey: Boolean = false
)

@Immutable
data class HostPrivateKeyCallbacks(
    val onSelectVaultKey: (String?) -> Unit,
    val onGenerateKeypair: () -> Unit,
    val onCopyPublicKey: () -> Unit,
    val onToggleImportField: () -> Unit,
    val onPendingKeyNameChange: (String) -> Unit,
    val onPendingKeyInputChange: (String) -> Unit,
    val onCommitImportedKey: () -> Unit,
    val onPassphraseChange: (String) -> Unit
)

@Immutable
data class DirectPemPrivateKeyUiState(
    val privateKeyPem: String,
    val generatedPubKey: String,
    val statusBanner: String
)

@Immutable
data class DirectPemPrivateKeyCallbacks(
    val onGenerateKeypair: () -> Unit,
    val onCopyPublicKey: () -> Unit,
    val onPrivateKeyPemChange: (String) -> Unit
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HostPrivateKeyAuthSection(state: HostPrivateKeyUiState, callbacks: HostPrivateKeyCallbacks) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BoundVaultKeyCard(
            selectedVaultKeyPath = state.selectedVaultKeyPath,
            vaultPrivateKeys = state.vaultPrivateKeys,
            hasUnmigratedLegacyKey = state.hasUnmigratedLegacyKey,
            onClearSelection = { callbacks.onSelectVaultKey(null) }
        )
        SavedVaultKeyPickerList(
            selectedVaultKeyPath = state.selectedVaultKeyPath,
            vaultPrivateKeys = state.vaultPrivateKeys,
            onSelectVaultKey = callbacks.onSelectVaultKey
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedButton(onClick = callbacks.onGenerateKeypair) {
                Text(strings.ssh.keyGenerateButton, fontSize = 11.sp)
            }
            if (state.generatedPubKey.isNotEmpty()) {
                OutlinedButton(onClick = callbacks.onCopyPublicKey) {
                    Text(strings.ssh.keyCopyPublicButton, color = tokens.successAccent, fontSize = 11.sp)
                }
            }
            OutlinedButton(onClick = callbacks.onToggleImportField) {
                Text(
                    text = if (state.showImportKeyField) {
                        strings.ssh.keyHideImportField
                    } else {
                        strings.ssh.keyShowImportField
                    },
                    fontSize = 11.sp
                )
            }
        }
        if (state.statusBanner.isNotEmpty()) {
            Text(state.statusBanner, color = tokens.successAccent, fontSize = 11.sp)
        }
        if (state.showImportKeyField) {
            ImportPrivateKeyPanel(state = state, callbacks = callbacks)
        }
        OutlinedTextField(
            value = state.passphrase,
            onValueChange = callbacks.onPassphraseChange,
            label = { Text(strings.ssh.keyPassphraseLabel) },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DirectPemPrivateKeyAuthSection(state: DirectPemPrivateKeyUiState, callbacks: DirectPemPrivateKeyCallbacks) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val monoFont = LocalCyberMonoFont.current
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedButton(onClick = callbacks.onGenerateKeypair) {
                Text(strings.ssh.keyGenerateButton, fontSize = 11.sp)
            }
            if (state.generatedPubKey.isNotEmpty()) {
                OutlinedButton(onClick = callbacks.onCopyPublicKey) {
                    Text(strings.ssh.keyCopyPublicButton, color = tokens.successAccent, fontSize = 11.sp)
                }
            }
        }
        if (state.generatedPubKey.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(9.dp),
                color = tokens.cardBg,
                border = BorderStroke(1.dp, tokens.successAccent.copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(strings.ssh.publicKeySectionHint, color = tokens.textSecondary, fontSize = 11.sp)
                    SelectionContainer {
                        Text(
                            text = state.generatedPubKey,
                            color = tokens.textPrimary,
                            fontSize = 10.sp,
                            fontFamily = monoFont
                        )
                    }
                }
            }
        }
        if (state.statusBanner.isNotEmpty()) {
            Text(state.statusBanner, color = tokens.successAccent, fontSize = 11.sp)
        }
        OutlinedTextField(
            value = state.privateKeyPem,
            onValueChange = callbacks.onPrivateKeyPemChange,
            label = { Text(strings.ssh.keyDirectPemLabel, fontSize = 12.sp) },
            textStyle = TextStyle(fontFamily = monoFont, fontSize = 11.sp),
            minLines = 5,
            maxLines = 8,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun BoundVaultKeyCard(
    selectedVaultKeyPath: String?,
    vaultPrivateKeys: List<SshVaultEntryMetadata>,
    hasUnmigratedLegacyKey: Boolean,
    onClearSelection: () -> Unit
) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    if (selectedVaultKeyPath == null && !hasUnmigratedLegacyKey) return
    val boundMeta = vaultPrivateKeys.firstOrNull { it.logicalPath == selectedVaultKeyPath }
    val isMissingInVault = selectedVaultKeyPath != null && boundMeta == null
    val borderColor = if (isMissingInVault) tokens.warningAccent else tokens.successAccent.copy(alpha = 0.65f)
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = tokens.cardBg,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val headline = when {
                    boundMeta != null -> "🔒 ${boundMeta.logicalPath} · sha256:${boundMeta.sha256Hex.take(12)}"
                    selectedVaultKeyPath != null -> "⚠ $selectedVaultKeyPath${strings.ssh.keyBoundMissingSuffix}"
                    else -> strings.ssh.keyBoundLegacyNotice
                }
                Text(
                    text = headline,
                    color = if (isMissingInVault) tokens.warningAccent else tokens.successAccent,
                    fontSize = 11.sp,
                    fontFamily = LocalCyberMonoFont.current,
                    fontWeight = FontWeight.SemiBold
                )
                boundMeta?.let {
                    Text(
                        text = "${it.sizeBytes} ${strings.ssh.keyBoundStorageHint}",
                        color = tokens.textSecondary,
                        fontSize = 10.sp
                    )
                }
            }
            if (selectedVaultKeyPath != null) {
                TextButton(
                    onClick = onClearSelection,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(strings.ssh.keyUnbindButton, color = tokens.textSecondary, fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun SavedVaultKeyPickerList(
    selectedVaultKeyPath: String?,
    vaultPrivateKeys: List<SshVaultEntryMetadata>,
    onSelectVaultKey: (String?) -> Unit
) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text = strings.ssh.keyPickerHeader, color = tokens.textSecondary, fontSize = 11.sp)
        if (vaultPrivateKeys.isEmpty()) {
            Text(text = strings.ssh.keyPickerEmptyHint, color = tokens.textMuted, fontSize = 11.sp)
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 132.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                for (meta in vaultPrivateKeys) {
                    val selected = meta.logicalPath == selectedVaultKeyPath
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (selected) tokens.infoBg else tokens.cardBg,
                        border = BorderStroke(1.dp, if (selected) tokens.primaryAccent else tokens.border),
                        modifier = Modifier.fillMaxWidth().clickable { onSelectVaultKey(meta.logicalPath) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${if (selected) "●" else "○"} ${meta.logicalPath}",
                                color = if (selected) tokens.primaryAccent else tokens.textPrimary,
                                fontSize = 11.sp,
                                fontFamily = LocalCyberMonoFont.current,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "sha256:${meta.sha256Hex.take(12)} • ${meta.sizeBytes}B",
                                color = tokens.textSecondary,
                                fontSize = 10.sp,
                                fontFamily = LocalCyberMonoFont.current
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ImportPrivateKeyPanel(state: HostPrivateKeyUiState, callbacks: HostPrivateKeyCallbacks) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = tokens.cardBg,
        border = BorderStroke(1.dp, tokens.border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = state.pendingKeyName,
                onValueChange = callbacks.onPendingKeyNameChange,
                label = { Text(strings.ssh.keyNameFieldLabel) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = state.pendingNewPrivateKeyInput,
                onValueChange = callbacks.onPendingKeyInputChange,
                label = { Text(strings.ssh.keyPemFieldLabel) },
                visualTransformation = PasswordVisualTransformation(),
                maxLines = 4,
                modifier = Modifier.fillMaxWidth()
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = strings.ssh.keyImportPrivacyHint,
                    color = tokens.textMuted,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(end = 8.dp)
                )
                Button(
                    enabled = state.pendingNewPrivateKeyInput.isNotBlank(),
                    onClick = callbacks.onCommitImportedKey,
                    colors = ButtonDefaults.buttonColors(containerColor = tokens.primaryAccent)
                ) {
                    Text(
                        strings.ssh.keyImportBindButton,
                        color = tokens.onPrimaryAccent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
