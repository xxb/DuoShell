/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.ssh.AuthMethod
import dev.duoshell.app.ssh.HostProfile
import dev.duoshell.app.ssh.HostSecret
import dev.duoshell.app.ssh.OneWaySshSyncOutcome
import dev.duoshell.app.ssh.PreparedSshSync
import dev.duoshell.app.ssh.ShellSession
import dev.duoshell.app.ssh.SshComposeAuthPrompt
import dev.duoshell.app.ssh.SshComposeAuthResponse
import dev.duoshell.app.ssh.SshSessionManager
import dev.duoshell.app.ssh.commitOneWaySshSyncAndImportHosts
import dev.duoshell.app.ui.i18n.AppStrings
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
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
        HostVaultModalState.VaultBrowser -> Unit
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
