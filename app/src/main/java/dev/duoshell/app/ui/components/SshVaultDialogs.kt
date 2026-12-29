/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.duoshell.app.ssh.AuthMethod
import dev.duoshell.app.ssh.HostProfile
import dev.duoshell.app.ssh.HostSecret
import dev.duoshell.app.ssh.OneWaySshSyncOutcome
import dev.duoshell.app.ssh.PreparedSshSync
import dev.duoshell.app.ssh.ShellSession
import dev.duoshell.app.ssh.SshComposeAuthPrompt
import dev.duoshell.app.ssh.SshComposeAuthResponse
import dev.duoshell.app.ssh.SshSessionManager
import dev.duoshell.app.ssh.SshVaultEntryKind
import dev.duoshell.app.ssh.SshVaultEntryMetadata
import dev.duoshell.app.ssh.commitOneWaySshSyncAndImportHosts
import dev.duoshell.app.ui.i18n.AppStrings
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.settings.resolveVaultDialogSizeFractions
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface SshSyncTarget {
    data class SavedHost(val profile: HostProfile, val secret: HostSecret) : SshSyncTarget
    data class ActiveSession(val session: ShellSession) : SshSyncTarget

    val label: String
        get() = when (this) {
            is SavedHost -> profile.displayTitle
            is ActiveSession -> session.title
        }
}

sealed interface HostVaultModalState {
    data class Sync(val initialTarget: SshSyncTarget? = null) : HostVaultModalState
    data object VaultBrowser : HostVaultModalState
}

data class SshSyncHostImportContext(
    val existingProfiles: List<HostProfile>,
    val getSecret: (String) -> HostSecret,
    val onSaveHost: (HostProfile, HostSecret, Boolean) -> Boolean
)

internal data class OneWaySyncSummaryModel(
    val title: String,
    val lines: List<String>,
    val warningLine: String? = null,
    val filteredLine: String? = null
)

internal fun resolveAutoStartSyncTarget(
    initialTarget: SshSyncTarget?,
    activeConnectedSession: ShellSession?,
    savedProfiles: List<HostProfile>
): SshSyncTarget? = when {
    initialTarget != null -> initialTarget
    activeConnectedSession != null && savedProfiles.isEmpty() -> SshSyncTarget.ActiveSession(activeConnectedSession)
    else -> null
}

internal fun formatOneWaySyncSummary(outcome: OneWaySshSyncOutcome, strings: AppStrings): OneWaySyncSummaryModel {
    val ssh = strings.ssh
    val title = if (outcome.hasAnyChange) ssh.syncDoneTitle else ssh.syncAlreadyUpToDateTitle
    val lines = mutableListOf<String>()
    val writtenCount = outcome.commitResult.writtenPaths.size
    when {
        writtenCount > 0 ->
            lines.add("${ssh.syncSummaryFilesUpdatedPrefix}$writtenCount${ssh.syncSummaryFilesUnit}")
        outcome.identicalFileCount > 0 ->
            lines.add(
                "${ssh.syncSummaryFilesUpToDatePrefix}${outcome.identicalFileCount}${ssh.syncSummaryFilesUpToDateSuffix}"
            )
        else ->
            lines.add(ssh.syncSummaryNoRemoteFiles)
    }
    if (outcome.commitResult.mergedKnownHostsAddedLines > 0) {
        lines.add(
            "${ssh.syncSummaryKnownHostsAddedPrefix}${outcome.commitResult.mergedKnownHostsAddedLines}" +
                ssh.syncSummaryKnownHostsAddedSuffix
        )
    }
    lines.add(formatHostSyncSummaryLine(outcome, strings))
    val jumpAliases = outcome.hostSyncResult?.unsupportedJumpAliases.orEmpty()
    val warningLine = if (jumpAliases.isNotEmpty()) {
        "${ssh.syncSummaryUnsupportedJumpPrefix}${jumpAliases.joinToString(", ")}"
    } else {
        null
    }
    val rejectedCount = outcome.commitResult.rejectedItems.size
    val filteredLine = if (rejectedCount > 0) {
        "${ssh.syncSummaryFilteredPrefix}$rejectedCount${ssh.syncSummaryFilteredSuffix}"
    } else {
        null
    }
    return OneWaySyncSummaryModel(
        title = title,
        lines = lines,
        warningLine = warningLine,
        filteredLine = filteredLine
    )
}

private fun formatHostSyncSummaryLine(outcome: OneWaySshSyncOutcome, strings: AppStrings): String {
    val ssh = strings.ssh
    if (!outcome.hasConfigFile) return ssh.syncSummaryNoConfigFile
    val hostRes = outcome.hostSyncResult ?: return ssh.syncSummaryNoConfigHosts
    if (hostRes.importedCount > 0 || hostRes.updatedCount > 0) {
        val parts = buildList {
            if (hostRes.importedCount > 0) {
                add("${ssh.syncSummaryHostsAddedPrefix}${hostRes.importedCount}${ssh.syncSummaryHostsUnit}")
            }
            if (hostRes.updatedCount > 0) {
                add("${ssh.syncSummaryHostsUpdatedPrefix}${hostRes.updatedCount}${ssh.syncSummaryHostsUnit}")
            }
        }
        return "${ssh.syncSummaryHostsPrefix}${parts.joinToString(" · ")}"
    }
    if (hostRes.unchangedCount > 0) {
        return "${ssh.syncSummaryHostsUpToDatePrefix}${hostRes.unchangedCount}${ssh.syncSummaryHostsUpToDateSuffix}"
    }
    return ssh.syncSummaryNoConfigHosts
}

internal fun formatVaultEntryKindLabel(kind: SshVaultEntryKind, strings: AppStrings): String = when (kind) {
    SshVaultEntryKind.PRIVATE_KEY -> strings.ssh.vaultKindPrivateKey
    SshVaultEntryKind.PUBLIC_KEY -> strings.ssh.vaultKindPublicKey
    SshVaultEntryKind.CONFIG -> strings.ssh.vaultKindConfig
    SshVaultEntryKind.KNOWN_HOSTS -> strings.ssh.vaultKindKnownHosts
    SshVaultEntryKind.AUTHORIZED_KEYS -> strings.ssh.vaultKindAuthorizedKeys
    SshVaultEntryKind.OTHER -> strings.ssh.vaultKindOther
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HostManagerVaultToolbar(onOpenSync: () -> Unit, onOpenVaultBrowser: () -> Unit) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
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

@Composable
fun HostManagerVaultModalHost(
    modalState: HostVaultModalState?,
    profiles: List<HostProfile>,
    getSecret: (String) -> HostSecret,
    onSaveHost: (HostProfile, HostSecret, Boolean) -> Boolean,
    onChangeModal: (HostVaultModalState?) -> Unit
) {
    val sessionsSnapshot by SshSessionManager.sessions.collectAsState()
    val activeConnectedSession = remember(sessionsSnapshot) {
        SshSessionManager.findActiveConnectedSshSession()
    }
    when (modalState) {
        null -> Unit
        is HostVaultModalState.Sync -> SshRemoteSyncDialog(
            initialTarget = modalState.initialTarget,
            activeConnectedSession = activeConnectedSession,
            hostImportContext = SshSyncHostImportContext(
                existingProfiles = profiles,
                getSecret = getSecret,
                onSaveHost = onSaveHost
            ),
            onDismiss = { onChangeModal(null) }
        )
        HostVaultModalState.VaultBrowser -> SshVaultEntriesDialog(
            onDismiss = { onChangeModal(null) }
        )
    }
}

private sealed interface SyncModalPhase {
    data object ChoosingSource : SyncModalPhase
    data class Syncing(val target: SshSyncTarget) : SyncModalPhase
    data class Completed(val target: SshSyncTarget, val outcome: OneWaySshSyncOutcome) : SyncModalPhase
    data class Failed(val target: SshSyncTarget, val message: String) : SyncModalPhase

    fun dialogTitle(strings: AppStrings): String = when (this) {
        ChoosingSource -> strings.ssh.syncDialogTitle
        is Syncing -> "${strings.ssh.syncDialogTitlePrefix}${target.label}"
        is Completed -> "${strings.ssh.syncDialogTitlePrefix}${target.label}"
        is Failed -> "${strings.ssh.syncDialogTitlePrefix}${target.label}"
    }
}

private data class ActiveComposePrompt(
    val prompt: SshComposeAuthPrompt,
    val deferred: CompletableDeferred<SshComposeAuthResponse>
)

@Composable
fun SshRemoteSyncDialog(
    initialTarget: SshSyncTarget? = null,
    activeConnectedSession: ShellSession? = null,
    hostImportContext: SshSyncHostImportContext? = null,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val context = LocalContext.current
    val currentHostImportContext by rememberUpdatedState(hostImportContext)
    val startTarget = remember(initialTarget) {
        resolveAutoStartSyncTarget(
            initialTarget = initialTarget,
            activeConnectedSession = activeConnectedSession,
            savedProfiles = hostImportContext?.existingProfiles.orEmpty()
        )
    }
    var phase by remember(initialTarget) {
        mutableStateOf<SyncModalPhase>(
            if (startTarget != null) SyncModalPhase.Syncing(startTarget) else SyncModalPhase.ChoosingSource
        )
    }
    var stagedHandle by remember { mutableStateOf<PreparedSshSync?>(null) }
    var isCommitting by remember { mutableStateOf(false) }
    var activePrompt by remember { mutableStateOf<ActiveComposePrompt?>(null) }
    var retryNonce by remember { mutableIntStateOf(0) }

    DisposableEffect(Unit) {
        onDispose {
            activePrompt?.deferred?.complete(SshComposeAuthResponse.Cancelled)
            stagedHandle?.abort()
        }
    }

    val syncingTarget = (phase as? SyncModalPhase.Syncing)?.target
    LaunchedEffect(syncingTarget, retryNonce) {
        if (syncingTarget == null) return@LaunchedEffect
        var localPrepared: PreparedSshSync? = null
        try {
            val prepared = prepareSyncForSshTarget(context, syncingTarget) { prompt ->
                awaitComposeAuthPrompt(prompt) { activePrompt = it }
            }.getOrThrow()
            localPrepared = prepared
            stagedHandle = prepared
            isCommitting = true
            val outcome = withContext(Dispatchers.IO) {
                executeOneWaySyncCommit(context, prepared, currentHostImportContext, strings)
            }
            stagedHandle = null
            phase = SyncModalPhase.Completed(syncingTarget, outcome)
        } catch (cancel: CancellationException) {
            localPrepared?.abort()
            stagedHandle = null
            throw cancel
        } catch (err: Throwable) {
            localPrepared?.abort()
            stagedHandle = null
            phase = SyncModalPhase.Failed(
                target = syncingTarget,
                message = err.message ?: strings.ssh.syncFailedPrefix.trimEnd()
            )
        } finally {
            isCommitting = false
        }
    }

    VaultDialogShell(
        title = phase.dialogTitle(strings),
        widthFraction = 0.68f,
        heightFraction = 0.74f,
        onDismiss = {
            if (isCommitting) return@VaultDialogShell
            activePrompt?.deferred?.complete(SshComposeAuthResponse.Cancelled)
            stagedHandle?.abort()
            onDismiss()
        }
    ) {
        val currentPrompt = activePrompt
        if (currentPrompt != null) {
            SshComposeAuthPromptCard(
                prompt = currentPrompt.prompt,
                onSubmit = { resp ->
                    activePrompt = null
                    currentPrompt.deferred.complete(resp)
                },
                onCancel = {
                    activePrompt = null
                    currentPrompt.deferred.complete(SshComposeAuthResponse.Cancelled)
                }
            )
        } else {
            SyncModalPhaseBody(
                phase = phase,
                sourceContext = SyncModalSourceContext(
                    activeConnectedSession = activeConnectedSession,
                    savedProfiles = currentHostImportContext?.existingProfiles.orEmpty(),
                    getSecret = { id -> currentHostImportContext?.getSecret?.invoke(id) ?: HostSecret() },
                    onStartSync = { target -> phase = SyncModalPhase.Syncing(target) }
                ),
                onRetry = { target ->
                    phase = SyncModalPhase.Syncing(target)
                    retryNonce++
                },
                onDismiss = onDismiss
            )
        }
    }
}

private data class SyncModalSourceContext(
    val activeConnectedSession: ShellSession?,
    val savedProfiles: List<HostProfile>,
    val getSecret: (String) -> HostSecret,
    val onStartSync: (SshSyncTarget) -> Unit
)

private fun executeOneWaySyncCommit(
    context: Context,
    prepared: PreparedSshSync,
    importCtx: SshSyncHostImportContext?,
    strings: AppStrings
): OneWaySshSyncOutcome {
    val store = SshSessionManager.resolveVaultStore(context)
        ?: error(strings.ssh.vaultUnavailableError)
    return commitOneWaySshSyncAndImportHosts(
        prepared = prepared,
        store = store,
        existingProfiles = importCtx?.existingProfiles.orEmpty(),
        getExistingSecret = { id -> importCtx?.getSecret?.invoke(id) ?: HostSecret() },
        saveHost = { profile, secret ->
            if (importCtx != null) {
                check(importCtx.onSaveHost(profile, secret, false)) {
                    "${strings.ssh.saveFailedKeepDraftHint} (${profile.displayTitle})"
                }
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SyncModalPhaseBody(
    phase: SyncModalPhase,
    sourceContext: SyncModalSourceContext,
    onRetry: (SshSyncTarget) -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    when (phase) {
        SyncModalPhase.ChoosingSource -> SyncSourcePickerBody(
            sourceContext = sourceContext,
            onDismiss = onDismiss
        )
        is SyncModalPhase.Syncing -> Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = strings.ssh.syncInProgressTitle,
                color = tokens.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = strings.ssh.syncInProgressDesc,
                color = tokens.textSecondary,
                fontSize = 11.sp
            )
        }
        is SyncModalPhase.Completed -> SyncCompletedSummaryBody(
            outcome = phase.outcome,
            onDismiss = onDismiss
        )
        is SyncModalPhase.Failed -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("${strings.ssh.syncFailedPrefix}${phase.message}", color = tokens.dangerAccent, fontSize = 13.sp)
            Text(strings.ssh.syncFailedRollbackHint, color = tokens.textSecondary, fontSize = 11.sp)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Button(
                    onClick = { onRetry(phase.target) },
                    colors = ButtonDefaults.buttonColors(containerColor = tokens.primaryAccent)
                ) {
                    Text(
                        strings.ssh.syncRetryButton,
                        color = tokens.onPrimaryAccent,
                        fontWeight = FontWeight.Bold
                    )
                }
                OutlinedButton(onClick = onDismiss) { Text(strings.common.close) }
            }
        }
    }
}

@Composable
private fun SyncSourcePickerBody(sourceContext: SyncModalSourceContext, onDismiss: () -> Unit) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val activeConnectedSession = sourceContext.activeConnectedSession
    val savedProfiles = sourceContext.savedProfiles
    Column(
        modifier = Modifier.fillMaxWidth().fillMaxHeight(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = strings.ssh.syncSourcePickerDesc,
            color = tokens.textSecondary,
            fontSize = 11.sp
        )
        if (activeConnectedSession == null && savedProfiles.isEmpty()) {
            Text(
                text = strings.ssh.syncSourceEmptyHint,
                color = tokens.textPrimary,
                fontSize = 12.sp,
                modifier = Modifier.padding(vertical = 8.dp)
            )
            Spacer(modifier = Modifier.weight(1f))
            OutlinedButton(onClick = onDismiss) { Text(strings.common.close) }
            return@Column
        }
        activeConnectedSession?.let { session ->
            Button(
                onClick = { sourceContext.onStartSync(SshSyncTarget.ActiveSession(session)) },
                colors = ButtonDefaults.buttonColors(containerColor = tokens.primaryAccent),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "${strings.ssh.syncActiveSessionLabelPrefix}${session.title}",
                    color = tokens.onPrimaryAccent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (savedProfiles.isNotEmpty()) {
            if (activeConnectedSession != null) {
                Text(
                    text = strings.ssh.syncSavedHostsHeader,
                    color = tokens.textSecondary,
                    fontSize = 11.sp
                )
            }
            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (profile in savedProfiles) {
                    SavedHostSyncPickerRow(
                        profile = profile,
                        actionLabel = strings.ssh.syncActionLabel,
                        onClick = {
                            sourceContext.onStartSync(
                                SshSyncTarget.SavedHost(profile, sourceContext.getSecret(profile.id))
                            )
                        }
                    )
                }
            }
        } else {
            Spacer(modifier = Modifier.weight(1f))
        }
        OutlinedButton(onClick = onDismiss) { Text(strings.common.cancel) }
    }
}

@Composable
private fun SyncCompletedSummaryBody(outcome: OneWaySshSyncOutcome, onDismiss: () -> Unit) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val summary = remember(outcome, strings) { formatOneWaySyncSummary(outcome, strings) }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = summary.title,
            color = tokens.successAccent,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold
        )
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (line in summary.lines) {
                Text(text = line, color = tokens.textPrimary, fontSize = 12.sp)
            }
            summary.warningLine?.let { warning ->
                Text(text = warning, color = tokens.warningAccent, fontSize = 11.sp)
            }
            summary.filteredLine?.let { filtered ->
                Text(text = filtered, color = tokens.textSecondary, fontSize = 11.sp)
            }
        }
        Button(
            onClick = onDismiss,
            colors = ButtonDefaults.buttonColors(containerColor = tokens.primaryAccent)
        ) {
            Text(
                text = strings.common.done,
                color = tokens.onPrimaryAccent,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun SshComposeAuthPromptCard(
    prompt: SshComposeAuthPrompt,
    onSubmit: (SshComposeAuthResponse) -> Unit,
    onCancel: () -> Unit
) {
    val strings = LocalAppStrings.current
    when (prompt) {
        is SshComposeAuthPrompt.ConfirmHostKey -> HostKeyConfirmPromptBody(prompt, onSubmit, onCancel)
        is SshComposeAuthPrompt.Password -> SingleSecretPromptBody(
            title = "${strings.ssh.authPromptPasswordTitlePrefix}${prompt.userAtHost}",
            label = strings.ssh.authPromptPasswordField,
            onSubmit = { onSubmit(SshComposeAuthResponse.SecretText(it)) },
            onCancel = onCancel
        )
        is SshComposeAuthPrompt.Passphrase -> SingleSecretPromptBody(
            title = "${strings.ssh.authPromptPassphraseTitlePrefix}${prompt.userAtHost}",
            label = strings.ssh.authPromptPassphraseField,
            onSubmit = { onSubmit(SshComposeAuthResponse.SecretText(it)) },
            onCancel = onCancel
        )
        is SshComposeAuthPrompt.KeyboardInteractive -> KeyboardInteractivePromptBody(prompt, onSubmit, onCancel)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HostKeyConfirmPromptBody(
    prompt: SshComposeAuthPrompt.ConfirmHostKey,
    onSubmit: (SshComposeAuthResponse) -> Unit,
    onCancel: () -> Unit
) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            strings.ssh.authPromptHostKeyTitle,
            color = tokens.warningAccent,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp
        )
        Text(prompt.message, color = tokens.textPrimary, fontSize = 12.sp, fontFamily = LocalCyberMonoFont.current)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedButton(onClick = onCancel) { Text(strings.ssh.authPromptHostKeyReject) }
            Button(
                onClick = { onSubmit(SshComposeAuthResponse.YesNo(true)) },
                colors = ButtonDefaults.buttonColors(containerColor = tokens.primaryAccent)
            ) {
                Text(strings.ssh.authPromptHostKeyTrust, color = tokens.onPrimaryAccent, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SingleSecretPromptBody(title: String, label: String, onSubmit: (String) -> Unit, onCancel: () -> Unit) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    var secretText by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, color = tokens.infoAccent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        OutlinedTextField(
            value = secretText,
            onValueChange = { secretText = it },
            label = { Text(label) },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedButton(onClick = onCancel) { Text(strings.common.cancel) }
            Button(
                onClick = {
                    val value = secretText
                    secretText = ""
                    onSubmit(value)
                },
                colors = ButtonDefaults.buttonColors(containerColor = tokens.primaryAccent)
            ) {
                Text(
                    strings.ssh.authPromptConfirmContinue,
                    color = tokens.onPrimaryAccent,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeyboardInteractivePromptBody(
    prompt: SshComposeAuthPrompt.KeyboardInteractive,
    onSubmit: (SshComposeAuthResponse) -> Unit,
    onCancel: () -> Unit
) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val answers = remember(prompt) { mutableStateListOf(*Array(prompt.prompts.size) { "" }) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "${strings.ssh.authPromptKeyboardInteractivePrefix}${prompt.destination}",
            color = tokens.infoAccent,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp
        )
        if (prompt.instruction.isNotBlank()) {
            Text(prompt.instruction, color = tokens.textSecondary, fontSize = 12.sp)
        }
        prompt.prompts.forEachIndexed { idx, (label, echo) ->
            OutlinedTextField(
                value = answers[idx],
                onValueChange = { answers[idx] = it },
                label = { Text(label.ifBlank { strings.ssh.authPromptDefaultLabel }) },
                visualTransformation = if (echo) VisualTransformation.None else PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedButton(onClick = onCancel) { Text(strings.common.cancel) }
            Button(
                onClick = {
                    val submitted = answers.toList()
                    for (i in answers.indices) answers[i] = ""
                    onSubmit(SshComposeAuthResponse.MultiAnswers(submitted))
                }
            ) {
                Text(strings.ssh.authPromptSubmit)
            }
        }
    }
}

private suspend fun awaitComposeAuthPrompt(
    prompt: SshComposeAuthPrompt,
    setActivePrompt: (ActiveComposePrompt?) -> Unit
): SshComposeAuthResponse {
    val deferred = CompletableDeferred<SshComposeAuthResponse>()
    withContext(Dispatchers.Main) {
        setActivePrompt(ActiveComposePrompt(prompt, deferred))
    }
    return try {
        deferred.await()
    } finally {
        withContext(Dispatchers.Main) {
            setActivePrompt(null)
        }
    }
}

private suspend fun prepareSyncForSshTarget(
    context: Context,
    target: SshSyncTarget,
    promptCallback: suspend (SshComposeAuthPrompt) -> SshComposeAuthResponse
): Result<PreparedSshSync> = when (target) {
    is SshSyncTarget.ActiveSession -> SshSessionManager.prepareRemoteSshSyncForActiveSession(
        context = context,
        sessionObj = target.session
    )
    is SshSyncTarget.SavedHost -> SshSessionManager.prepareRemoteSshSyncForProfile(
        context = context,
        profile = target.profile,
        secret = target.secret,
        promptCallback = promptCallback
    )
}

@Composable
private fun SavedHostSyncPickerRow(profile: HostProfile, actionLabel: String, onClick: () -> Unit) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val authBadge = if (profile.authMethod == AuthMethod.PRIVATE_KEY) {
        strings.ssh.authKeyBadge
    } else {
        strings.ssh.authPasswordBadge
    }
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = tokens.cardBg,
        border = BorderStroke(1.dp, tokens.border),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    profile.displayTitle,
                    color = tokens.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                val keySuffix = profile.vaultKeyPath?.let { " • $it" }.orEmpty()
                Text(
                    text = "${profile.username}@${profile.host}:${profile.port} • $authBadge$keySuffix",
                    color = tokens.textSecondary,
                    fontSize = 10.sp,
                    fontFamily = LocalCyberMonoFont.current
                )
            }
            Text(actionLabel, color = tokens.infoAccent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun SshVaultEntriesDialog(onDismiss: () -> Unit) {
    val strings = LocalAppStrings.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    var entries by remember { mutableStateOf<List<SshVaultEntryMetadata>>(emptyList()) }
    var vaultError by remember { mutableStateOf<String?>(null) }
    var refreshTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(refreshTick) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                SshSessionManager.resolveVaultStore(context)?.listEntries().orEmpty()
            }
        }
        loaded.onSuccess {
            entries = it
            vaultError = null
        }.onFailure { err ->
            entries = emptyList()
            vaultError = err.message ?: err.javaClass.simpleName
        }
    }

    VaultDialogShell(
        title = strings.ssh.vaultBrowserTitle,
        widthFraction = 0.66f,
        heightFraction = 0.76f,
        onDismiss = onDismiss
    ) {
        Column(modifier = Modifier.fillMaxWidth().fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = strings.ssh.vaultBrowserSubtitle,
                color = tokens.textSecondary,
                fontSize = 11.sp
            )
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
                                val deleted = withContext(Dispatchers.IO) {
                                    runCatching {
                                        SshSessionManager.resolveVaultStore(context)?.removeEntry(meta.logicalPath)
                                    }
                                }
                                deleted.onFailure { err ->
                                    vaultError = err.message ?: err.javaClass.simpleName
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
        Text(
            text = strings.ssh.keyPickerHeader,
            color = tokens.textSecondary,
            fontSize = 11.sp
        )
        if (vaultPrivateKeys.isEmpty()) {
            Text(
                text = strings.ssh.keyPickerEmptyHint,
                color = tokens.textMuted,
                fontSize = 11.sp
            )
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
                        border = BorderStroke(
                            1.dp,
                            if (selected) tokens.primaryAccent else tokens.border
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectVaultKey(meta.logicalPath) }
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
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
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
private fun VaultDialogShell(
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
                .padding(horizontal = 8.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            val (resolvedW, resolvedH) = resolveVaultDialogSizeFractions(
                maxWidthDp = maxWidth.value,
                wideWidthFraction = widthFraction,
                wideHeightFraction = heightFraction
            )
            Surface(
                modifier = Modifier
                    .fillMaxWidth(resolvedW)
                    .fillMaxHeight(resolvedH),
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
