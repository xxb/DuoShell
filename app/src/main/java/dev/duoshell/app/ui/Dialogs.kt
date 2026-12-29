/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import android.content.ClipData
import android.content.ClipboardManager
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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.duoshell.app.settings.AppLanguage
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.ssh.AuthMethod
import dev.duoshell.app.ssh.DEFAULT_SSH_PORT
import dev.duoshell.app.ssh.EndpointParseResult
import dev.duoshell.app.ssh.HostProfile
import dev.duoshell.app.ssh.HostSecret
import dev.duoshell.app.ssh.SshKeyGenerator
import dev.duoshell.app.ssh.SshSessionManager
import dev.duoshell.app.ssh.SshVaultEntryMetadata
import dev.duoshell.app.ssh.isDuplicateFallbackEntry
import dev.duoshell.app.ssh.moveFallbackHost
import dev.duoshell.app.ssh.normalizeSavedFallbackHosts
import dev.duoshell.app.ssh.parseEndpointSpec
import dev.duoshell.app.ssh.validatePrimaryPort
import dev.duoshell.app.ui.components.HostManagerVaultModalHost
import dev.duoshell.app.ui.components.HostManagerVaultToolbar
import dev.duoshell.app.ui.components.HostPrivateKeyAuthSection
import dev.duoshell.app.ui.components.HostPrivateKeyCallbacks
import dev.duoshell.app.ui.components.HostPrivateKeyUiState
import dev.duoshell.app.ui.components.HostVaultModalState
import dev.duoshell.app.ui.components.liquidGlassPanel
import dev.duoshell.app.ui.i18n.AppStrings
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.settings.SettingsDialogHost
import dev.duoshell.app.ui.settings.SettingsViewportConfig
import dev.duoshell.app.ui.settings.resolveHostManagerSizeFractions
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class HostManagerPage {
    HOSTS_LIST,
    EDITOR
}

@Immutable
private data class HostDraftEditorState(
    val editingProfile: HostProfile?,
    val alias: String,
    val host: String,
    val portStr: String,
    val username: String,
    val startupCmd: String,
    val fallbackHosts: List<String>,
    val authMethod: AuthMethod,
    val password: String,
    val privateKeyState: HostPrivateKeyUiState,
    val saveErrorBanner: String,
    val isSavingHost: Boolean
)

@Immutable
private data class HostDraftEditorCallbacks(
    val onAliasChange: (String) -> Unit,
    val onHostChange: (String) -> Unit,
    val onPortChange: (String) -> Unit,
    val onUsernameChange: (String) -> Unit,
    val onStartupCmdChange: (String) -> Unit,
    val onFallbackHostsChange: (List<String>) -> Unit,
    val onAuthMethodChange: (AuthMethod) -> Unit,
    val onPasswordChange: (String) -> Unit,
    val keyCallbacks: HostPrivateKeyCallbacks,
    val onSubmit: (connectNow: Boolean) -> Unit
)

@Composable
fun HostManagerDialog(
    profiles: List<HostProfile>,
    getSecret: (String) -> HostSecret,
    onConnectExisting: (HostProfile) -> Unit,
    onSaveHost: (HostProfile, HostSecret, Boolean) -> Boolean,
    onDeleteHost: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val strings = LocalAppStrings.current

    var editingProfile by remember { mutableStateOf<HostProfile?>(null) }
    var alias by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }
    var portStr by remember { mutableStateOf("22") }
    var username by remember { mutableStateOf("") }
    var startupCmd by remember { mutableStateOf("") }
    var fallbackHosts by remember { mutableStateOf<List<String>>(emptyList()) }
    var authMethod by remember { mutableStateOf(AuthMethod.PASSWORD) }
    var password by remember { mutableStateOf("") }
    var selectedVaultKeyPath by remember { mutableStateOf<String?>(null) }
    var hasUnmigratedLegacyKey by remember { mutableStateOf(false) }
    var vaultPrivateKeys by remember { mutableStateOf<List<SshVaultEntryMetadata>>(emptyList()) }
    var vaultKeyRefreshTick by remember { mutableIntStateOf(0) }
    var pendingNewPrivateKeyInput by remember { mutableStateOf("") }
    var pendingKeyName by remember { mutableStateOf("") }
    var showImportKeyField by remember { mutableStateOf(false) }
    var passphrase by remember { mutableStateOf("") }
    var generatedPubKey by remember { mutableStateOf("") }
    var statusBanner by remember { mutableStateOf("") }
    var saveErrorBanner by remember { mutableStateOf("") }
    var isSavingHost by remember { mutableStateOf(false) }
    var vaultModalState by remember { mutableStateOf<HostVaultModalState?>(null) }
    var currentPage by rememberSaveable { mutableStateOf(HostManagerPage.HOSTS_LIST) }

    LaunchedEffect(vaultKeyRefreshTick, vaultModalState) {
        if (vaultModalState == null) {
            vaultPrivateKeys = withContext(Dispatchers.IO) {
                runCatching {
                    SshSessionManager.resolveVaultStore(context)?.listPrivateKeys().orEmpty()
                }.getOrDefault(emptyList())
            }
        }
    }

    fun loadForEdit(p: HostProfile?) {
        editingProfile = p
        generatedPubKey = ""
        statusBanner = ""
        saveErrorBanner = ""
        pendingNewPrivateKeyInput = ""
        pendingKeyName = ""
        showImportKeyField = false
        if (p == null) {
            alias = ""
            host = ""
            portStr = "22"
            username = ""
            startupCmd = ""
            fallbackHosts = emptyList()
            authMethod = AuthMethod.PASSWORD
            password = ""
            selectedVaultKeyPath = null
            hasUnmigratedLegacyKey = false
            passphrase = ""
        } else {
            val sec = getSecret(p.id)
            alias = p.alias
            host = p.host
            portStr = p.port.toString()
            username = p.username
            startupCmd = p.startupCommand
            fallbackHosts = p.fallbackHosts
            authMethod = p.authMethod
            password = sec.password
            selectedVaultKeyPath = p.vaultKeyPath
            hasUnmigratedLegacyKey = p.vaultKeyPath.isNullOrBlank() && sec.privateKeyPem.isNotBlank()
            passphrase = sec.passphrase
        }
    }

    suspend fun importKeyBytesIntoVault(
        rawKeyText: String,
        preferredName: String?,
        pubLine: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val store = SshSessionManager.resolveVaultStore(context)
                ?: error(strings.ssh.vaultUnavailableError)
            val rawBytes = rawKeyText.toByteArray(Charsets.UTF_8)
            try {
                store.importPrivateKeyWithDedup(
                    privateKeyBytes = rawBytes,
                    preferredName = preferredName,
                    fallbackSlug = alias.ifBlank { host }.ifBlank { "key" },
                    publicKeyAuthorizedLine = pubLine
                ).metadata.logicalPath
            } finally {
                rawBytes.fill(0)
            }
        }
    }

    fun buildDraftProfile(effectiveVaultKeyPath: String?): HostProfile = HostProfile(
        id = editingProfile?.id ?: java.util.UUID.randomUUID().toString(),
        alias = alias.trim(),
        host = host.trim(),
        port = validatePrimaryPort(portStr) ?: DEFAULT_SSH_PORT,
        username = username.trim(),
        authMethod = authMethod,
        startupCommand = startupCmd.trim(),
        fallbackHosts = normalizeSavedFallbackHosts(fallbackHosts),
        vaultKeyPath = if (authMethod == AuthMethod.PRIVATE_KEY) effectiveVaultKeyPath else null
    )

    fun submitSaveHost(connectNow: Boolean) {
        if (isSavingHost) return
        isSavingHost = true
        scope.launch {
            val resolvedKeyPath = when {
                authMethod != AuthMethod.PRIVATE_KEY -> null
                pendingNewPrivateKeyInput.isNotBlank() -> {
                    val res = importKeyBytesIntoVault(
                        rawKeyText = pendingNewPrivateKeyInput,
                        preferredName = pendingKeyName.takeIf { it.isNotBlank() }
                    )
                    res.fold(
                        onSuccess = { importedPath ->
                            pendingNewPrivateKeyInput = ""
                            pendingKeyName = ""
                            showImportKeyField = false
                            selectedVaultKeyPath = importedPath
                            hasUnmigratedLegacyKey = false
                            importedPath
                        },
                        onFailure = { err ->
                            saveErrorBanner =
                                "${strings.ssh.keyImportFailedPrefix}${err.message ?: err.javaClass.simpleName}"
                            isSavingHost = false
                            return@launch
                        }
                    )
                }
                selectedVaultKeyPath == null && editingProfile != null && hasUnmigratedLegacyKey -> {
                    val legacyPem = withContext(Dispatchers.IO) { getSecret(editingProfile!!.id).privateKeyPem }
                    if (legacyPem.isNotBlank()) {
                        importKeyBytesIntoVault(rawKeyText = legacyPem, preferredName = null).getOrNull()
                    } else {
                        null
                    }
                }
                else -> selectedVaultKeyPath
            }
            val saved = onSaveHost(
                buildDraftProfile(resolvedKeyPath),
                HostSecret(password, "", passphrase),
                connectNow
            )
            isSavingHost = false
            if (saved) {
                pendingNewPrivateKeyInput = ""
                pendingKeyName = ""
                generatedPubKey = ""
                vaultKeyRefreshTick++
                saveErrorBanner = ""
                if (connectNow) {
                    onDismiss()
                } else {
                    loadForEdit(null)
                    currentPage = HostManagerPage.HOSTS_LIST
                }
            } else {
                saveErrorBanner = if (connectNow) {
                    strings.ssh.saveFailedConnectHint
                } else {
                    strings.ssh.saveFailedKeepDraftHint
                }
            }
        }
    }

    val keyCallbacks = HostPrivateKeyCallbacks(
        onSelectVaultKey = { keyPath ->
            selectedVaultKeyPath = keyPath
            hasUnmigratedLegacyKey = false
            pendingNewPrivateKeyInput = ""
            showImportKeyField = false
            saveErrorBanner = ""
        },
        onGenerateKeypair = {
            scope.launch {
                val pair = withContext(Dispatchers.Default) { SshKeyGenerator.generateKeyPair() }
                val imported = importKeyBytesIntoVault(
                    rawKeyText = pair.privateKeyPem,
                    preferredName = pendingKeyName.takeIf { it.isNotBlank() },
                    pubLine = pair.publicKeyAuthorizedLine
                )
                imported.fold(
                    onSuccess = { path ->
                        selectedVaultKeyPath = path
                        hasUnmigratedLegacyKey = false
                        generatedPubKey = pair.publicKeyAuthorizedLine
                        pendingNewPrivateKeyInput = ""
                        pendingKeyName = ""
                        showImportKeyField = false
                        vaultKeyRefreshTick++
                        saveErrorBanner = ""
                        statusBanner = "${strings.ssh.keyGeneratedNoticePrefix}$path"
                    },
                    onFailure = { err ->
                        saveErrorBanner =
                            "${strings.ssh.keyGenerateFailedPrefix}${err.message ?: err.javaClass.simpleName}"
                    }
                )
            }
        },
        onCopyPublicKey = {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("SSH Public Key", generatedPubKey))
            statusBanner = strings.ssh.pubKeyCopiedNotice
        },
        onToggleImportField = { showImportKeyField = !showImportKeyField },
        onPendingKeyNameChange = { pendingKeyName = it },
        onPendingKeyInputChange = { pendingNewPrivateKeyInput = it },
        onCommitImportedKey = {
            scope.launch {
                val imported = importKeyBytesIntoVault(
                    rawKeyText = pendingNewPrivateKeyInput,
                    preferredName = pendingKeyName.takeIf { it.isNotBlank() }
                )
                imported.fold(
                    onSuccess = { path ->
                        selectedVaultKeyPath = path
                        hasUnmigratedLegacyKey = false
                        pendingNewPrivateKeyInput = ""
                        pendingKeyName = ""
                        showImportKeyField = false
                        generatedPubKey = ""
                        vaultKeyRefreshTick++
                        saveErrorBanner = ""
                        statusBanner = "${strings.ssh.keyImportedNoticePrefix}$path"
                    },
                    onFailure = { err ->
                        saveErrorBanner =
                            "${strings.ssh.keyImportErrorPrefix}${err.message ?: err.javaClass.simpleName}"
                    }
                )
            }
        },
        onPassphraseChange = { passphrase = it }
    )

    val editorState = HostDraftEditorState(
        editingProfile = editingProfile,
        alias = alias,
        host = host,
        portStr = portStr,
        username = username,
        startupCmd = startupCmd,
        fallbackHosts = fallbackHosts,
        authMethod = authMethod,
        password = password,
        privateKeyState = HostPrivateKeyUiState(
            selectedVaultKeyPath = selectedVaultKeyPath,
            vaultPrivateKeys = vaultPrivateKeys,
            pendingNewPrivateKeyInput = pendingNewPrivateKeyInput,
            pendingKeyName = pendingKeyName,
            showImportKeyField = showImportKeyField,
            generatedPubKey = generatedPubKey,
            passphrase = passphrase,
            statusBanner = statusBanner,
            hasUnmigratedLegacyKey = hasUnmigratedLegacyKey
        ),
        saveErrorBanner = saveErrorBanner,
        isSavingHost = isSavingHost
    )
    val editorCallbacks = HostDraftEditorCallbacks(
        onAliasChange = { alias = it },
        onHostChange = { host = it },
        onPortChange = { portStr = it.filter { c -> c.isDigit() } },
        onUsernameChange = { username = it },
        onStartupCmdChange = { startupCmd = it },
        onFallbackHostsChange = { fallbackHosts = it },
        onAuthMethodChange = { authMethod = it },
        onPasswordChange = { password = it },
        keyCallbacks = keyCallbacks,
        onSubmit = ::submitSaveHost
    )

    val listState = HostManagerListUiState(
        profiles = profiles,
        currentPage = currentPage
    )
    val listActions = HostManagerListActions(
        onBackToList = {
            saveErrorBanner = ""
            currentPage = HostManagerPage.HOSTS_LIST
        },
        onNewHost = {
            loadForEdit(null)
            currentPage = HostManagerPage.EDITOR
        },
        onEditHost = { profile ->
            loadForEdit(profile)
            currentPage = HostManagerPage.EDITOR
        },
        onConnectExisting = { profile ->
            onConnectExisting(profile)
            onDismiss()
        },
        onDeleteHost = onDeleteHost,
        onOpenVaultModal = { vaultModalState = it }
    )

    HostManagerDialogContent(
        listState = listState,
        listActions = listActions,
        editorState = editorState,
        editorCallbacks = editorCallbacks,
        onDismiss = onDismiss
    )

    HostManagerVaultModalHost(
        modalState = vaultModalState,
        profiles = profiles,
        getSecret = getSecret,
        onSaveHost = onSaveHost,
        onChangeModal = { vaultModalState = it }
    )
}

@Immutable
private data class HostManagerListUiState(
    val profiles: List<HostProfile>,
    val currentPage: HostManagerPage
)

@Immutable
private data class HostManagerListActions(
    val onBackToList: () -> Unit,
    val onNewHost: () -> Unit,
    val onEditHost: (HostProfile) -> Unit,
    val onConnectExisting: (HostProfile) -> Unit,
    val onDeleteHost: (String) -> Unit,
    val onOpenVaultModal: (HostVaultModalState) -> Unit
)

internal fun resolveHostEditorPairFields(availableWidthDp: Float): Boolean =
    !availableWidthDp.isFinite() || availableWidthDp >= 420f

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
            if (listState.currentPage == HostManagerPage.EDITOR) {
                listActions.onBackToList()
            } else {
                onDismiss()
            }
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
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
                    SavedHostsColumn(
                        modifier = panelModifier,
                        listState = listState,
                        listActions = listActions,
                        onDismiss = onDismiss
                    )
                } else {
                    HostEditorColumn(
                        modifier = panelModifier,
                        state = editorState,
                        callbacks = editorCallbacks,
                        onBack = listActions.onBackToList,
                        onDismiss = onDismiss
                    )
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
                    text = strings.ssh.newHostButton,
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
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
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
            for (p in listState.profiles) {
                SavedHostCard(
                    profile = p,
                    onConnect = { listActions.onConnectExisting(p) },
                    onEdit = { listActions.onEditHost(p) },
                    onDelete = { listActions.onDeleteHost(p.id) }
                )
            }
        }

        HorizontalDivider(color = tokens.border.copy(alpha = 0.55f))
        HostVaultToolsFooter(
            hasHosts = listState.profiles.isNotEmpty(),
            onOpenVaultModal = listActions.onOpenVaultModal
        )
    }
}

@Composable
private fun HostVaultToolsFooter(hasHosts: Boolean, onOpenVaultModal: (HostVaultModalState) -> Unit) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    var expanded by rememberSaveable(hasHosts) { mutableStateOf(!hasHosts) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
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
                onOpenSync = { onOpenVaultModal(HostVaultModalState.Sync()) },
                onOpenVaultBrowser = { onOpenVaultModal(HostVaultModalState.VaultBrowser) }
            )
        }
    }
}

@Composable
private fun SavedHostCard(profile: HostProfile, onConnect: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    val strings = LocalAppStrings.current
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val tokens = themeSurfaceTokens(visualTheme)
    val authSummary = if (profile.authMethod == AuthMethod.PRIVATE_KEY && !profile.vaultKeyPath.isNullOrBlank()) {
        "${strings.ssh.authKeyBadge}:${profile.vaultKeyPath}"
    } else if (profile.authMethod == AuthMethod.PRIVATE_KEY) {
        strings.ssh.authKeyBadge
    } else {
        strings.ssh.authPasswordBadge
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
            .clickable(onClickLabel = strings.common.connect, onClick = onConnect)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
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
                if (profile.fallbackHosts.isNotEmpty()) {
                    FallbackCountBadge(
                        count = profile.fallbackHosts.size,
                        accentColor = tokens.primaryAccent,
                        strings = strings
                    )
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
        Row(
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                onClick = onEdit,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = Modifier.defaultMinSize(minWidth = 42.dp, minHeight = 32.dp)
            ) {
                Text(strings.common.edit, color = tokens.textSecondary, fontSize = 11.sp)
            }
            TextButton(
                onClick = onDelete,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                modifier = Modifier.defaultMinSize(minWidth = 28.dp, minHeight = 32.dp)
            ) {
                Text("✕", color = tokens.dangerAccent, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun HostEditorColumn(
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

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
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
                text = if (state.editingProfile == null) {
                    strings.ssh.newConnectionTitle
                } else {
                    strings.ssh.editHostTitle
                },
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

        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            val pairFields = resolveHostEditorPairFields(maxWidth.value)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HostPrimaryFields(
                    twoColumns = pairFields,
                    state = state,
                    parsedPrimaryPort = parsedPrimaryPort,
                    callbacks = callbacks,
                    strings = strings
                )
                HostAuthEditorSection(state = state, callbacks = callbacks)
                HostAdvancedOptionsSection(
                    state = state,
                    effectivePrimaryPort = effectivePrimaryPort,
                    accentColor = tokens.primaryAccent,
                    callbacks = callbacks
                )
            }
        }

        if (state.saveErrorBanner.isNotEmpty()) {
            Text(state.saveErrorBanner, color = tokens.dangerAccent, fontSize = 11.sp)
        }
        HorizontalDivider(color = tokens.border.copy(alpha = 0.55f))
        HostEditorSubmitBar(
            state = state,
            parsedPrimaryPort = parsedPrimaryPort,
            onSubmit = callbacks.onSubmit
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HostAuthEditorSection(state: HostDraftEditorState, callbacks: HostDraftEditorCallbacks) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)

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
            label = { Text(strings.ssh.authPrivateKeyChip) }
        )
    }

    if (state.authMethod == AuthMethod.PASSWORD) {
        OutlinedTextField(
            value = state.password,
            onValueChange = callbacks.onPasswordChange,
            label = { Text(strings.ssh.sshPasswordLabel) },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
    } else {
        HostPrivateKeyAuthSection(
            state = state.privateKeyState,
            callbacks = callbacks.keyCallbacks
        )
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
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        HorizontalDivider(color = tokens.border.copy(alpha = 0.45f))
        Text(
            text = strings.ssh.advancedOptionsTitle,
            color = tokens.textSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
        FallbackHostsEditorSection(
            fallbackHosts = state.fallbackHosts,
            primaryHost = state.host,
            primaryPort = effectivePrimaryPort,
            accentColor = accentColor,
            onFallbackHostsChange = callbacks.onFallbackHostsChange
        )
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
        val allFallbacksValid = state.fallbackHosts.all {
            parseEndpointSpec(it) is EndpointParseResult.Valid
        }
        val canSave = !state.isSavingHost &&
            state.host.isNotBlank() &&
            state.username.isNotBlank() &&
            parsedPrimaryPort != null &&
            allFallbacksValid
        OutlinedButton(
            enabled = canSave,
            onClick = { onSubmit(false) }
        ) {
            Text(strings.ssh.saveOnlyButton)
        }
        Button(
            enabled = canSave,
            onClick = { onSubmit(true) },
            colors = ButtonDefaults.buttonColors(containerColor = tokens.primaryAccent)
        ) {
            Text(
                strings.ssh.saveAndConnectButton,
                color = tokens.onPrimaryAccent,
                fontWeight = FontWeight.Bold
            )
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
                supportingText = if (parsedPrimaryPort == null) {
                    { Text(strings.ssh.portErrorHint, fontSize = 10.sp) }
                } else {
                    null
                },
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
            supportingText = if (parsedPrimaryPort == null) {
                { Text(strings.ssh.portErrorHint, fontSize = 10.sp) }
            } else {
                null
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

private data class FallbackRowUiState(
    val index: Int,
    val totalCount: Int,
    val value: String,
    val primaryPort: Int,
    val isDuplicate: Boolean
)

@Composable
private fun FallbackCountBadge(count: Int, accentColor: Color, strings: AppStrings) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = accentColor.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f))
    ) {
        Text(
            text = "+$count${strings.ssh.fallbackCountSuffix}",
            color = accentColor,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = LocalCyberMonoFont.current,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun FallbackHostsEditorSection(
    fallbackHosts: List<String>,
    primaryHost: String,
    primaryPort: Int,
    accentColor: Color,
    onFallbackHostsChange: (List<String>) -> Unit
) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = strings.ssh.fallbackSectionTitle,
                color = tokens.textSecondary,
                fontSize = 12.sp,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = { onFallbackHostsChange(fallbackHosts + "") },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text(
                    strings.ssh.fallbackAddButton,
                    color = accentColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        if (fallbackHosts.isEmpty()) {
            val suffix = if (strings.effectiveLanguage == AppLanguage.EN) ")" else "）"
            Text(
                text = "${strings.ssh.fallbackEmptyHintPrefix}$primaryPort$suffix",
                color = tokens.textMuted,
                fontSize = 11.sp
            )
        } else {
            fallbackHosts.forEachIndexed { idx, entry ->
                val isDup = isDuplicateFallbackEntry(
                    rawEntry = entry,
                    primaryHost = primaryHost,
                    primaryPort = primaryPort,
                    previousEntries = fallbackHosts.take(idx)
                )
                FallbackHostRow(
                    rowState = FallbackRowUiState(
                        index = idx,
                        totalCount = fallbackHosts.size,
                        value = entry,
                        primaryPort = primaryPort,
                        isDuplicate = isDup
                    ),
                    onValueChange = { updated ->
                        val next = fallbackHosts.toMutableList().apply { set(idx, updated) }
                        onFallbackHostsChange(next)
                    },
                    onMove = { delta ->
                        onFallbackHostsChange(moveFallbackHost(fallbackHosts, idx, delta))
                    },
                    onDelete = {
                        val next = fallbackHosts.toMutableList().apply { removeAt(idx) }
                        onFallbackHostsChange(next)
                    }
                )
            }
        }
    }
}

@Composable
private fun FallbackHostRow(
    rowState: FallbackRowUiState,
    onValueChange: (String) -> Unit,
    onMove: (Int) -> Unit,
    onDelete: () -> Unit
) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(LocalDeckVisualTheme.current)
    val parsed = parseEndpointSpec(rowState.value)
    val invalid = parsed as? EndpointParseResult.Invalid
    val errorMsg = invalid?.let { strings.endpointErrorMessage(it.errorKind, it.errorMessage) }
    val supportingContent: (@Composable () -> Unit)? = when {
        errorMsg != null -> {
            { Text(errorMsg, fontSize = 10.sp) }
        }
        rowState.isDuplicate -> {
            {
                Text(
                    strings.ssh.fallbackDuplicateHint,
                    color = tokens.warningAccent,
                    fontSize = 10.sp
                )
            }
        }
        parsed is EndpointParseResult.Valid && parsed.explicitPort == null -> {
            {
                Text(
                    "${strings.ssh.fallbackInheritPortPrefix}${rowState.primaryPort}",
                    color = tokens.textMuted,
                    fontSize = 10.sp
                )
            }
        }
        else -> null
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = "#${rowState.index + 1}",
            color = tokens.textMuted,
            fontSize = 11.sp,
            fontFamily = LocalCyberMonoFont.current,
            modifier = Modifier.padding(top = 18.dp, end = 2.dp)
        )
        OutlinedTextField(
            value = rowState.value,
            onValueChange = onValueChange,
            placeholder = { Text(strings.ssh.fallbackRowPlaceholder, fontSize = 11.sp) },
            isError = errorMsg != null,
            supportingText = supportingContent,
            singleLine = true,
            modifier = Modifier.weight(1f)
        )
        TextButton(
            enabled = rowState.index > 0,
            onClick = { onMove(-1) },
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
            modifier = Modifier
                .padding(top = 8.dp)
                .defaultMinSize(minWidth = 28.dp, minHeight = 36.dp)
        ) {
            Text("↑", fontSize = 13.sp)
        }
        TextButton(
            enabled = rowState.index < rowState.totalCount - 1,
            onClick = { onMove(1) },
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
            modifier = Modifier
                .padding(top = 8.dp)
                .defaultMinSize(minWidth = 28.dp, minHeight = 36.dp)
        ) {
            Text("↓", fontSize = 13.sp)
        }
        TextButton(
            onClick = onDelete,
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
            modifier = Modifier
                .padding(top = 8.dp)
                .defaultMinSize(minWidth = 28.dp, minHeight = 36.dp)
        ) {
            Text("✕", color = tokens.dangerAccent, fontSize = 12.sp)
        }
    }
}

@Composable
fun SettingsDialog(
    settings: AppSettings,
    viewport: SettingsViewportConfig = SettingsViewportConfig(),
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onDismiss: () -> Unit
) {
    SettingsDialogHost(
        settings = settings,
        viewport = viewport,
        onUpdate = onUpdate,
        onDismiss = onDismiss
    )
}
