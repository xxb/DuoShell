/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.ssh.AuthMethod
import dev.duoshell.app.ssh.HostProfile
import dev.duoshell.app.ssh.MAX_OPENSSH_CONFIG_BYTES
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.ssh.OpenSshConfigImportPort
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.themeSurfaceTokens

@Composable
fun OpenSshConfigImportDialog(importPort: OpenSshConfigImportPort, onImported: () -> Unit, onDismiss: () -> Unit) {
    val strings = LocalAppStrings.current

    var configText by remember { mutableStateOf("") }
    var parsedProfiles by remember { mutableStateOf<List<HostProfile>>(emptyList()) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var warnings by remember { mutableStateOf<List<String>>(emptyList()) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    fun parseCurrent(raw: String) {
        errorMessage = null
        statusBanner = null
        if (raw.encodeToByteArray().size > MAX_OPENSSH_CONFIG_BYTES) {
            parsedProfiles = emptyList()
            selectedIds = emptySet()
            warnings = emptyList()
            errorMessage = strings.ssh.importConfigTooLargeError
            return
        }
        val result = importPort.parseConfig(raw)
        parsedProfiles = result.profiles
        selectedIds = result.profiles.mapTo(mutableSetOf()) { it.id }
        warnings = result.warnings
    }

    VaultDialogShell(
        title = strings.ssh.importSshConfigTitle,
        widthFraction = 0.70f,
        heightFraction = 0.84f,
        onDismiss = onDismiss
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OpenSshConfigImportContent(
                state = OpenSshImportContentState(
                    configText = configText,
                    preview = OpenSshImportPreview(
                        profiles = parsedProfiles,
                        selectedIds = selectedIds,
                        warnings = warnings
                    ),
                    statusBanner = statusBanner,
                    errorMessage = errorMessage,
                    supportsFilePicker = importPort.supportsFilePicker
                ),
                actions = OpenSshImportContentActions(
                    onConfigTextChange = { configText = it },
                    onPickFile = {
                        importPort.launchFilePicker { text, err ->
                            if (err != null) {
                                errorMessage = err
                            } else if (text != null) {
                                configText = text
                                parseCurrent(text)
                            }
                        }
                    },
                    onParseClick = { parseCurrent(configText) },
                    onToggleProfile = { id ->
                        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
                    }
                ),
                modifier = Modifier.weight(1f)
            )
            OpenSshConfigImportActions(
                canImport = selectedIds.isNotEmpty(),
                onDismiss = onDismiss,
                onImport = {
                    val chosen = parsedProfiles.filter { it.id in selectedIds }
                    val summary = importPort.importSelectedProfiles(chosen)
                    onImported()
                    if (summary.importedCount == 0 && summary.skippedDuplicateCount > 0) {
                        statusBanner = strings.ssh.importAllDuplicatesNotice
                    } else {
                        onDismiss()
                    }
                }
            )
        }
    }
}

private data class OpenSshImportPreview(
    val profiles: List<HostProfile>,
    val selectedIds: Set<String>,
    val warnings: List<String>
)

private data class OpenSshImportContentState(
    val configText: String,
    val preview: OpenSshImportPreview,
    val statusBanner: String?,
    val errorMessage: String?,
    val supportsFilePicker: Boolean
)

private data class OpenSshImportContentActions(
    val onConfigTextChange: (String) -> Unit,
    val onPickFile: () -> Unit,
    val onParseClick: () -> Unit,
    val onToggleProfile: (String) -> Unit
)

@Composable
private fun OpenSshConfigImportContent(
    state: OpenSshImportContentState,
    actions: OpenSshImportContentActions,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val monoFont = LocalCyberMonoFont.current

    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (state.supportsFilePicker) {
            OutlinedButton(onClick = actions.onPickFile) {
                Text(strings.ssh.importChooseFileButton, fontSize = 12.sp)
            }
        }
        Text(text = strings.ssh.importPasteHint, color = tokens.textSecondary, fontSize = 11.sp)
        OutlinedTextField(
            value = state.configText,
            onValueChange = actions.onConfigTextChange,
            textStyle = TextStyle(fontFamily = monoFont, fontSize = 11.sp),
            minLines = 5,
            maxLines = 9,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedButton(
            enabled = state.configText.isNotBlank(),
            onClick = actions.onParseClick
        ) {
            Text(strings.ssh.importParsePreviewButton, fontSize = 12.sp)
        }
        state.errorMessage?.let { Text(text = it, color = tokens.dangerAccent, fontSize = 11.sp) }
        state.statusBanner?.let { Text(text = it, color = tokens.successAccent, fontSize = 11.sp) }
        ImportWarningsSection(state.preview.warnings)
        ImportPreviewListSection(state.preview.profiles, state.preview.selectedIds, actions.onToggleProfile)
    }
}

@Composable
private fun ImportWarningsSection(warnings: List<String>) {
    if (warnings.isEmpty()) return
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    Text(
        text = strings.ssh.importParserNotesTitle,
        color = tokens.warningAccent,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold
    )
    warnings.forEach { warning ->
        Text(text = "• $warning", color = tokens.warningAccent, fontSize = 10.sp)
    }
}

@Composable
private fun ImportPreviewListSection(
    parsedProfiles: List<HostProfile>,
    selectedIds: Set<String>,
    onToggleProfile: (String) -> Unit
) {
    if (parsedProfiles.isEmpty()) return
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    Text(
        text = "${selectedIds.size} / ${parsedProfiles.size} ${strings.ssh.importPreviewSelectedLabel}",
        color = tokens.textSecondary,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold
    )
    parsedProfiles.forEach { profile ->
        ImportPreviewHostCard(profile, profile.id in selectedIds) {
            onToggleProfile(profile.id)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OpenSshConfigImportActions(canImport: Boolean, onDismiss: () -> Unit, onImport: () -> Unit) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        OutlinedButton(onClick = onDismiss) { Text(strings.common.cancel) }
        Button(
            enabled = canImport,
            colors = ButtonDefaults.buttonColors(containerColor = tokens.primaryAccent),
            onClick = onImport
        ) {
            Text(
                strings.ssh.importSelectedButton,
                color = tokens.onPrimaryAccent,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun ImportPreviewHostCard(profile: HostProfile, selected: Boolean, onToggle: () -> Unit) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val authBadge = if (profile.authMethod == AuthMethod.PRIVATE_KEY) {
        strings.ssh.authKeyBadge
    } else {
        strings.ssh.authPasswordBadge
    }
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (selected) tokens.infoBg else tokens.cardBg,
        border = BorderStroke(1.dp, if (selected) tokens.primaryAccent else tokens.border),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onToggle)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (selected) "●" else "○",
                color = if (selected) tokens.primaryAccent else tokens.textMuted,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = profile.displayTitle,
                    color = tokens.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${profile.username}@${profile.host}:${profile.port} · $authBadge",
                    color = tokens.textSecondary,
                    fontSize = 10.sp,
                    fontFamily = LocalCyberMonoFont.current,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
