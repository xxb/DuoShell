/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import dev.duoshell.app.platform.randomUuidString
import dev.duoshell.app.ssh.AuthMethod
import dev.duoshell.app.ssh.DEFAULT_SSH_PORT
import dev.duoshell.app.ssh.HostProfile
import dev.duoshell.app.ssh.HostSecret
import dev.duoshell.app.ssh.SshVaultEntryMetadata
import dev.duoshell.app.ssh.normalizeSavedFallbackHosts
import dev.duoshell.app.ssh.validatePrimaryPort
import dev.duoshell.app.ui.components.DirectPemPrivateKeyCallbacks
import dev.duoshell.app.ui.components.DirectPemPrivateKeyUiState
import dev.duoshell.app.ui.components.HostPrivateKeyCallbacks
import dev.duoshell.app.ui.components.HostPrivateKeyUiState
import dev.duoshell.app.ui.i18n.AppStrings
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.ssh.HostManagerPlatformHooks
import dev.duoshell.app.ui.ssh.HostPrivateKeyMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Stable
internal class HostEditorFormState {
    var editingProfile by mutableStateOf<HostProfile?>(null)
    var alias by mutableStateOf("")
    var host by mutableStateOf("")
    var portStr by mutableStateOf("22")
    var username by mutableStateOf("")
    var startupCmd by mutableStateOf("")
    var fallbackHosts by mutableStateOf<List<String>>(emptyList())
    var authMethod by mutableStateOf(AuthMethod.PASSWORD)
    var password by mutableStateOf("")
    var selectedVaultKeyPath by mutableStateOf<String?>(null)
    var hasUnmigratedLegacyKey by mutableStateOf(false)
    var vaultPrivateKeys by mutableStateOf<List<SshVaultEntryMetadata>>(emptyList())
    var vaultKeyRefreshTick by mutableIntStateOf(0)
    var pendingNewPrivateKeyInput by mutableStateOf("")
    var pendingKeyName by mutableStateOf("")
    var showImportKeyField by mutableStateOf(false)
    var directPrivateKeyPem by mutableStateOf("")
    var passphrase by mutableStateOf("")
    var generatedPubKey by mutableStateOf("")
    var statusBanner by mutableStateOf("")
    var saveErrorBanner by mutableStateOf("")
    var isSavingHost by mutableStateOf(false)

    fun loadForEdit(profile: HostProfile?, getSecret: (String) -> HostSecret) {
        editingProfile = profile
        generatedPubKey = ""
        statusBanner = ""
        saveErrorBanner = ""
        pendingNewPrivateKeyInput = ""
        pendingKeyName = ""
        showImportKeyField = false
        if (profile == null) {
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
            directPrivateKeyPem = ""
            passphrase = ""
        } else {
            val sec = getSecret(profile.id)
            alias = profile.alias
            host = profile.host
            portStr = profile.port.toString()
            username = profile.username
            startupCmd = profile.startupCommand
            fallbackHosts = profile.fallbackHosts
            authMethod = profile.authMethod
            password = sec.password
            selectedVaultKeyPath = profile.vaultKeyPath
            hasUnmigratedLegacyKey = profile.vaultKeyPath.isNullOrBlank() && sec.privateKeyPem.isNotBlank()
            directPrivateKeyPem = sec.privateKeyPem
            passphrase = sec.passphrase
        }
    }

    fun buildDraftProfile(effectiveVaultKeyPath: String?, mode: HostPrivateKeyMode): HostProfile = HostProfile(
        id = editingProfile?.id ?: randomUuidString(),
        alias = alias.trim(),
        host = host.trim(),
        port = validatePrimaryPort(portStr) ?: DEFAULT_SSH_PORT,
        username = username.trim(),
        authMethod = authMethod,
        startupCommand = startupCmd.trim(),
        fallbackHosts = normalizeSavedFallbackHosts(fallbackHosts),
        vaultKeyPath = if (authMethod == AuthMethod.PRIVATE_KEY && mode == HostPrivateKeyMode.VAULT_STORE) {
            effectiveVaultKeyPath
        } else {
            editingProfile?.vaultKeyPath?.takeIf { mode == HostPrivateKeyMode.DIRECT_PEM_KEYCHAIN }
        }
    )

    fun toEditorUiState(
        privateKeyMode: HostPrivateKeyMode,
        supportsEndpointFailover: Boolean = true
    ): HostDraftEditorState = HostDraftEditorState(
        editingProfile = editingProfile,
        alias = alias,
        host = host,
        portStr = portStr,
        username = username,
        startupCmd = startupCmd,
        fallbackHosts = fallbackHosts,
        authMethod = authMethod,
        password = password,
        privateKeyMode = privateKeyMode,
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
        directPemState = DirectPemPrivateKeyUiState(
            privateKeyPem = directPrivateKeyPem,
            generatedPubKey = generatedPubKey,
            statusBanner = statusBanner
        ),
        saveErrorBanner = saveErrorBanner,
        isSavingHost = isSavingHost,
        supportsEndpointFailover = supportsEndpointFailover
    )
}

@Suppress("LongParameterList")
@Composable
internal fun rememberHostEditorCallbacks(
    form: HostEditorFormState,
    platformHooks: HostManagerPlatformHooks,
    getSecret: (String) -> HostSecret,
    onSaveHost: (HostProfile, HostSecret, Boolean) -> Boolean,
    onSavedToList: () -> Unit,
    onDismiss: () -> Unit
): HostDraftEditorCallbacks {
    val scope = rememberCoroutineScope()
    val strings = LocalAppStrings.current
    val vaultPort = platformHooks.vaultPort

    LaunchedEffect(vaultPort, form.vaultKeyRefreshTick) {
        if (vaultPort != null && platformHooks.privateKeyMode == HostPrivateKeyMode.VAULT_STORE) {
            form.vaultPrivateKeys = runCatching { vaultPort.listPrivateKeys() }.getOrDefault(emptyList())
        }
    }

    val vaultCallbacks = rememberVaultKeyCallbacks(form, scope, platformHooks, strings)
    val directPemCallbacks = remember(form, platformHooks, strings) {
        DirectPemPrivateKeyCallbacks(
            onGenerateKeypair = {
                val port = platformHooks.directKeyPort ?: return@DirectPemPrivateKeyCallbacks
                val pair = port.generateEd25519KeyPair(form.alias.ifBlank { "duoshell-ios" })
                form.directPrivateKeyPem = pair.privateKeyPem
                form.generatedPubKey = pair.publicKeyAuthorizedLine
                form.saveErrorBanner = ""
                form.statusBanner = strings.ssh.keyGeneratedKeychainNotice
            },
            onCopyPublicKey = {
                platformHooks.onCopyToClipboard(form.generatedPubKey)
                form.statusBanner = strings.ssh.pubKeyCopiedNotice
            },
            onPrivateKeyPemChange = {
                form.directPrivateKeyPem = it
                form.saveErrorBanner = ""
            }
        )
    }

    return HostDraftEditorCallbacks(
        onAliasChange = { form.alias = it },
        onHostChange = { form.host = it },
        onPortChange = { form.portStr = it.filter { ch -> ch.isDigit() } },
        onUsernameChange = { form.username = it },
        onStartupCmdChange = { form.startupCmd = it },
        onFallbackHostsChange = { form.fallbackHosts = it },
        onAuthMethodChange = { form.authMethod = it },
        onPasswordChange = { form.password = it },
        keyCallbacks = vaultCallbacks,
        directPemCallbacks = directPemCallbacks,
        onSubmit = { connectNow ->
            submitHostForm(form, scope, platformHooks, strings, getSecret, onSaveHost, connectNow, onSavedToList, onDismiss)
        }
    )
}

private fun rememberVaultKeyCallbacks(
    form: HostEditorFormState,
    scope: CoroutineScope,
    platformHooks: HostManagerPlatformHooks,
    strings: AppStrings
): HostPrivateKeyCallbacks = HostPrivateKeyCallbacks(
    onSelectVaultKey = { keyPath ->
        form.selectedVaultKeyPath = keyPath
        form.hasUnmigratedLegacyKey = false
        form.pendingNewPrivateKeyInput = ""
        form.showImportKeyField = false
        form.saveErrorBanner = ""
    },
    onGenerateKeypair = {
        val vaultPort = platformHooks.vaultPort ?: return@HostPrivateKeyCallbacks
        scope.launch {
            val pair = vaultPort.generateKeyPair()
            val fallbackSlug = form.alias.ifBlank { form.host }.ifBlank { "key" }
            vaultPort.importPrivateKey(
                rawKeyText = pair.privateKeyPem,
                preferredName = form.pendingKeyName.takeIf { it.isNotBlank() },
                fallbackSlug = fallbackSlug,
                publicKeyAuthorizedLine = pair.publicKeyAuthorizedLine
            ).fold(
                onSuccess = { path ->
                    form.selectedVaultKeyPath = path
                    form.hasUnmigratedLegacyKey = false
                    form.generatedPubKey = pair.publicKeyAuthorizedLine
                    form.pendingNewPrivateKeyInput = ""
                    form.pendingKeyName = ""
                    form.showImportKeyField = false
                    form.vaultKeyRefreshTick++
                    form.saveErrorBanner = ""
                    form.statusBanner = "${strings.ssh.keyGeneratedNoticePrefix}$path"
                },
                onFailure = { err ->
                    form.saveErrorBanner = "${strings.ssh.keyGenerateFailedPrefix}${err.message ?: err::class.simpleName}"
                }
            )
        }
    },
    onCopyPublicKey = {
        platformHooks.onCopyToClipboard(form.generatedPubKey)
        form.statusBanner = strings.ssh.pubKeyCopiedNotice
    },
    onToggleImportField = { form.showImportKeyField = !form.showImportKeyField },
    onPendingKeyNameChange = { form.pendingKeyName = it },
    onPendingKeyInputChange = { form.pendingNewPrivateKeyInput = it },
    onCommitImportedKey = {
        val vaultPort = platformHooks.vaultPort ?: return@HostPrivateKeyCallbacks
        scope.launch {
            val fallbackSlug = form.alias.ifBlank { form.host }.ifBlank { "key" }
            vaultPort.importPrivateKey(
                rawKeyText = form.pendingNewPrivateKeyInput,
                preferredName = form.pendingKeyName.takeIf { it.isNotBlank() },
                fallbackSlug = fallbackSlug
            ).fold(
                onSuccess = { path ->
                    form.selectedVaultKeyPath = path
                    form.hasUnmigratedLegacyKey = false
                    form.pendingNewPrivateKeyInput = ""
                    form.pendingKeyName = ""
                    form.showImportKeyField = false
                    form.generatedPubKey = ""
                    form.vaultKeyRefreshTick++
                    form.saveErrorBanner = ""
                    form.statusBanner = "${strings.ssh.keyImportedNoticePrefix}$path"
                },
                onFailure = { err ->
                    form.saveErrorBanner = "${strings.ssh.keyImportErrorPrefix}${err.message ?: err::class.simpleName}"
                }
            )
        }
    },
    onPassphraseChange = { form.passphrase = it }
)

@Suppress("LongParameterList", "ReturnCount")
private fun submitHostForm(
    form: HostEditorFormState,
    scope: CoroutineScope,
    platformHooks: HostManagerPlatformHooks,
    strings: AppStrings,
    getSecret: (String) -> HostSecret,
    onSaveHost: (HostProfile, HostSecret, Boolean) -> Boolean,
    connectNow: Boolean,
    onSavedToList: () -> Unit,
    onDismiss: () -> Unit
) {
    if (form.isSavingHost) return
    form.isSavingHost = true
    scope.launch {
        val resolvedKeyPath = resolveVaultKeyPathBeforeSave(form, platformHooks, strings, getSecret)
        if (resolvedKeyPath == null && form.saveErrorBanner.isNotEmpty()) {
            form.isSavingHost = false
            return@launch
        }
        val profile = form.buildDraftProfile(resolvedKeyPath, platformHooks.privateKeyMode)
        val secret = if (platformHooks.privateKeyMode == HostPrivateKeyMode.DIRECT_PEM_KEYCHAIN) {
            HostSecret(
                password = if (form.authMethod == AuthMethod.PASSWORD) form.password else "",
                privateKeyPem = if (form.authMethod == AuthMethod.PRIVATE_KEY) form.directPrivateKeyPem.trim() else "",
                passphrase = ""
            )
        } else {
            HostSecret(form.password, "", form.passphrase)
        }
        val validationError = platformHooks.validateBeforeSave?.invoke(profile, secret)
        if (validationError != null) {
            form.saveErrorBanner = validationError
            form.isSavingHost = false
            return@launch
        }
        val saveError = if (platformHooks.onSaveHostDetailed != null) {
            platformHooks.onSaveHostDetailed.invoke(profile, secret, connectNow)
        } else if (onSaveHost(profile, secret, connectNow)) {
            null
        } else {
            if (connectNow) strings.ssh.saveFailedConnectHint else strings.ssh.saveFailedKeepDraftHint
        }
        form.isSavingHost = false
        if (saveError == null) {
            form.pendingNewPrivateKeyInput = ""
            form.pendingKeyName = ""
            form.generatedPubKey = ""
            form.vaultKeyRefreshTick++
            form.saveErrorBanner = ""
            if (connectNow) onDismiss() else onSavedToList()
        } else {
            form.saveErrorBanner = saveError
        }
    }
}

@Suppress("ReturnCount")
private suspend fun resolveVaultKeyPathBeforeSave(
    form: HostEditorFormState,
    platformHooks: HostManagerPlatformHooks,
    strings: AppStrings,
    getSecret: (String) -> HostSecret
): String? {
    if (platformHooks.privateKeyMode != HostPrivateKeyMode.VAULT_STORE) return null
    val vaultPort = platformHooks.vaultPort ?: return form.selectedVaultKeyPath
    if (form.authMethod != AuthMethod.PRIVATE_KEY) return null
    val fallbackSlug = form.alias.ifBlank { form.host }.ifBlank { "key" }
    return when {
        form.pendingNewPrivateKeyInput.isNotBlank() -> {
            vaultPort.importPrivateKey(
                rawKeyText = form.pendingNewPrivateKeyInput,
                preferredName = form.pendingKeyName.takeIf { it.isNotBlank() },
                fallbackSlug = fallbackSlug
            ).fold(
                onSuccess = { importedPath ->
                    form.pendingNewPrivateKeyInput = ""
                    form.pendingKeyName = ""
                    form.showImportKeyField = false
                    form.selectedVaultKeyPath = importedPath
                    form.hasUnmigratedLegacyKey = false
                    importedPath
                },
                onFailure = { err ->
                    form.saveErrorBanner = "${strings.ssh.keyImportFailedPrefix}${err.message ?: err::class.simpleName}"
                    null
                }
            )
        }
        form.selectedVaultKeyPath == null && form.editingProfile != null && form.hasUnmigratedLegacyKey -> {
            val legacyPem = getSecret(form.editingProfile!!.id).privateKeyPem
            if (legacyPem.isNotBlank()) {
                vaultPort.importPrivateKey(legacyPem, preferredName = null, fallbackSlug = fallbackSlug).getOrNull()
            } else {
                null
            }
        }
        else -> form.selectedVaultKeyPath
    }
}
