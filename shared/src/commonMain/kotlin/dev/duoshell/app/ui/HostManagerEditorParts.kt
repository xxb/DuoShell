/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.ssh.AuthMethod
import dev.duoshell.app.ssh.DEFAULT_SSH_PORT
import dev.duoshell.app.ssh.EndpointParseResult
import dev.duoshell.app.ssh.HostProfile
import dev.duoshell.app.ssh.parseEndpointSpec
import dev.duoshell.app.ssh.validatePrimaryPort
import dev.duoshell.app.ui.components.DirectPemPrivateKeyAuthSection
import dev.duoshell.app.ui.components.DirectPemPrivateKeyCallbacks
import dev.duoshell.app.ui.components.DirectPemPrivateKeyUiState
import dev.duoshell.app.ui.components.HostPrivateKeyAuthSection
import dev.duoshell.app.ui.components.HostPrivateKeyCallbacks
import dev.duoshell.app.ui.components.HostPrivateKeyUiState
import dev.duoshell.app.ui.i18n.AppStrings
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.ssh.HostPrivateKeyMode
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.themeSurfaceTokens

@Immutable
internal data class HostDraftEditorState(
    val editingProfile: HostProfile?,
    val alias: String,
    val host: String,
    val portStr: String,
    val username: String,
    val startupCmd: String,
    val fallbackHosts: List<String>,
    val authMethod: AuthMethod,
    val password: String,
    val privateKeyMode: HostPrivateKeyMode,
    val privateKeyState: HostPrivateKeyUiState,
    val directPemState: DirectPemPrivateKeyUiState,
    val saveErrorBanner: String,
    val isSavingHost: Boolean,
    val supportsEndpointFailover: Boolean = true
)

@Immutable
internal data class HostDraftEditorCallbacks(
    val onAliasChange: (String) -> Unit,
    val onHostChange: (String) -> Unit,
    val onPortChange: (String) -> Unit,
    val onUsernameChange: (String) -> Unit,
    val onStartupCmdChange: (String) -> Unit,
    val onFallbackHostsChange: (List<String>) -> Unit,
    val onAuthMethodChange: (AuthMethod) -> Unit,
    val onPasswordChange: (String) -> Unit,
    val keyCallbacks: HostPrivateKeyCallbacks,
    val directPemCallbacks: DirectPemPrivateKeyCallbacks,
    val onSubmit: (connectNow: Boolean) -> Unit
)

@Composable
internal fun HostEditorColumn(
    modifier: Modifier,
    state: HostDraftEditorState,
    callbacks: HostDraftEditorCallbacks,
    onBack: () -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val parsedPrimaryPort = validatePrimaryPort(state.portStr)
    val effectivePrimaryPort = parsedPrimaryPort ?: DEFAULT_SSH_PORT

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                onClick = onBack,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                modifier = Modifier.defaultMinSize(minWidth = 44.dp, minHeight = 32.dp)
            ) {
                Text("← ${strings.common.back}", color = tokens.infoAccent, fontSize = 12.sp)
            }
            Text(
                text = if (state.editingProfile == null) strings.ssh.newConnectionTitle else strings.ssh.editHostTitle,
                color = tokens.secondaryAccent,
                fontWeight = FontWeight.Bold,
                fontFamily = LocalCyberMonoFont.current,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = onDismiss,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                modifier = Modifier.defaultMinSize(minWidth = 32.dp, minHeight = 32.dp)
            ) {
                Text("✕", color = tokens.textSecondary, fontSize = 14.sp)
            }
        }

        HorizontalDivider(color = tokens.border.copy(alpha = 0.55f))

        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val pairFields = resolveHostEditorPairFields(maxWidth.value)
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HostPrimaryFields(pairFields, state, parsedPrimaryPort, callbacks, strings)
                HostAuthEditorSection(state, callbacks)
                HostAdvancedOptionsSection(state, effectivePrimaryPort, tokens.primaryAccent, callbacks)
            }
        }

        if (state.saveErrorBanner.isNotEmpty()) {
            Text(state.saveErrorBanner, color = tokens.dangerAccent, fontSize = 11.sp)
        }
        HorizontalDivider(color = tokens.border.copy(alpha = 0.55f))
        HostEditorSubmitBar(state, parsedPrimaryPort, callbacks.onSubmit)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HostAuthEditorSection(state: HostDraftEditorState, callbacks: HostDraftEditorCallbacks) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    var showPassword by remember { mutableStateOf(false) }
    val keyChipLabel = if (state.privateKeyMode == HostPrivateKeyMode.DIRECT_PEM_KEYCHAIN) {
        strings.ssh.authPrivateKeyEd25519Chip
    } else {
        strings.ssh.authPrivateKeyChip
    }

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = strings.ssh.authLabel,
            color = tokens.textSecondary,
            fontSize = 12.sp,
            modifier = Modifier.align(Alignment.CenterVertically)
        )
        FilterChip(
            selected = state.authMethod == AuthMethod.PASSWORD,
            onClick = { callbacks.onAuthMethodChange(AuthMethod.PASSWORD) },
            label = { Text(strings.ssh.authPasswordChip) }
        )
        FilterChip(
            selected = state.authMethod == AuthMethod.PRIVATE_KEY,
            onClick = { callbacks.onAuthMethodChange(AuthMethod.PRIVATE_KEY) },
            label = { Text(keyChipLabel) }
        )
    }

    if (state.authMethod == AuthMethod.PASSWORD) {
        val passwordLabel = if (state.privateKeyMode == HostPrivateKeyMode.DIRECT_PEM_KEYCHAIN) {
            strings.ssh.sshPasswordKeychainLabel
        } else {
            strings.ssh.sshPasswordLabel
        }
        OutlinedTextField(
            value = state.password,
            onValueChange = callbacks.onPasswordChange,
            label = { Text(passwordLabel) },
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                TextButton(
                    onClick = { showPassword = !showPassword },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = if (showPassword) strings.ssh.hidePasswordLabel else strings.ssh.showPasswordLabel,
                        color = tokens.textSecondary,
                        fontSize = 11.sp
                    )
                }
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
    } else if (state.privateKeyMode == HostPrivateKeyMode.DIRECT_PEM_KEYCHAIN) {
        DirectPemPrivateKeyAuthSection(state = state.directPemState, callbacks = callbacks.directPemCallbacks)
    } else {
        HostPrivateKeyAuthSection(state = state.privateKeyState, callbacks = callbacks.keyCallbacks)
    }
}

@Composable
private fun HostAdvancedOptionsSection(
    state: HostDraftEditorState,
    effectivePrimaryPort: Int,
    accentColor: Color,
    callbacks: HostDraftEditorCallbacks
) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)

    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        HorizontalDivider(color = tokens.border.copy(alpha = 0.45f))
        Text(
            text = strings.ssh.advancedOptionsTitle,
            color = tokens.textSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
        if (state.supportsEndpointFailover) {
            FallbackHostsEditorSection(
                fallbackHosts = state.fallbackHosts,
                primaryHost = state.host,
                primaryPort = effectivePrimaryPort,
                accentColor = accentColor,
                onFallbackHostsChange = callbacks.onFallbackHostsChange
            )
        }
        OutlinedTextField(
            value = state.startupCmd,
            onValueChange = callbacks.onStartupCmdChange,
            label = { Text(strings.ssh.startupCmdLabel) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HostEditorSubmitBar(
    state: HostDraftEditorState,
    parsedPrimaryPort: Int?,
    onSubmit: (connectNow: Boolean) -> Unit
) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val allFallbacksValid = state.fallbackHosts.all { parseEndpointSpec(it) is EndpointParseResult.Valid }
        val canSave = !state.isSavingHost &&
            state.host.isNotBlank() &&
            state.username.isNotBlank() &&
            parsedPrimaryPort != null &&
            allFallbacksValid
        OutlinedButton(enabled = canSave, onClick = { onSubmit(false) }) {
            Text(strings.ssh.saveOnlyButton)
        }
        Button(
            enabled = canSave,
            onClick = { onSubmit(true) },
            colors = ButtonDefaults.buttonColors(containerColor = tokens.primaryAccent)
        ) {
            Text(strings.ssh.saveAndConnectButton, color = tokens.onPrimaryAccent, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun HostPrimaryFields(
    twoColumns: Boolean,
    state: HostDraftEditorState,
    parsedPrimaryPort: Int?,
    callbacks: HostDraftEditorCallbacks,
    strings: AppStrings
) {
    val portSupporting: (@Composable () -> Unit)? = if (parsedPrimaryPort == null) {
        { Text(strings.ssh.portErrorHint, fontSize = 10.sp) }
    } else {
        null
    }
    if (twoColumns) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = state.alias,
                onValueChange = callbacks.onAliasChange,
                label = { Text(strings.ssh.aliasLabel) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = state.username,
                onValueChange = callbacks.onUsernameChange,
                label = { Text(strings.ssh.usernameLabel) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = state.host,
                onValueChange = callbacks.onHostChange,
                label = { Text(strings.ssh.hostnameLabel) },
                placeholder = { Text(strings.ssh.hostnamePlaceholder) },
                singleLine = true,
                modifier = Modifier.weight(0.72f)
            )
            OutlinedTextField(
                value = state.portStr,
                onValueChange = callbacks.onPortChange,
                label = { Text(strings.ssh.portLabel) },
                placeholder = { Text("22") },
                isError = parsedPrimaryPort == null,
                supportingText = portSupporting,
                singleLine = true,
                modifier = Modifier.weight(0.28f)
            )
        }
    } else {
        OutlinedTextField(
            value = state.alias,
            onValueChange = callbacks.onAliasChange,
            label = { Text(strings.ssh.aliasLabel) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = state.username,
            onValueChange = callbacks.onUsernameChange,
            label = { Text(strings.ssh.usernameLabel) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = state.host,
            onValueChange = callbacks.onHostChange,
            label = { Text(strings.ssh.hostnameLabel) },
            placeholder = { Text(strings.ssh.hostnamePlaceholder) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = state.portStr,
            onValueChange = callbacks.onPortChange,
            label = { Text(strings.ssh.portLabel) },
            placeholder = { Text("22") },
            isError = parsedPrimaryPort == null,
            supportingText = portSupporting,
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
