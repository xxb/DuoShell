/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import dev.duoshell.app.BuildConfig
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.ssh.AntigravityMicBridge
import dev.duoshell.app.ssh.GeneratedSshKeyPair
import dev.duoshell.app.ssh.HostProfile
import dev.duoshell.app.ssh.HostSecret
import dev.duoshell.app.ssh.SshKeyGenerator
import dev.duoshell.app.ssh.SshSessionManager
import dev.duoshell.app.ssh.SshVaultEntryMetadata
import dev.duoshell.app.ui.components.HostManagerVaultModalHost
import dev.duoshell.app.ui.components.HostVaultModalState
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.settings.DuoImeSdkSettingsSection
import dev.duoshell.app.ui.settings.SettingsDialogHost
import dev.duoshell.app.ui.settings.SettingsPlatformHooks
import dev.duoshell.app.ui.settings.SettingsViewportConfig
import dev.duoshell.app.ui.ssh.HostManagerPlatformHooks
import dev.duoshell.app.ui.ssh.HostManagerVaultPort
import dev.duoshell.app.ui.ssh.HostPrivateKeyMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
    val strings = LocalAppStrings.current
    var syncModalState by remember { mutableStateOf<HostVaultModalState?>(null) }

    val vaultPort = remember(context, strings.ssh.vaultUnavailableError) {
        object : HostManagerVaultPort {
            override suspend fun listPrivateKeys(): List<SshVaultEntryMetadata> = withContext(Dispatchers.IO) {
                runCatching {
                    SshSessionManager.resolveVaultStore(context)?.listPrivateKeys().orEmpty()
                }.getOrDefault(emptyList())
            }

            override suspend fun listAllEntries(): Result<List<SshVaultEntryMetadata>> = withContext(Dispatchers.IO) {
                runCatching {
                    SshSessionManager.resolveVaultStore(context)?.listEntries().orEmpty()
                }
            }

            override suspend fun removeEntry(logicalPath: String): Result<Unit> = withContext(Dispatchers.IO) {
                runCatching {
                    SshSessionManager.resolveVaultStore(context)?.removeEntry(logicalPath)
                    Unit
                }
            }

            override suspend fun importPrivateKey(
                rawKeyText: String,
                preferredName: String?,
                fallbackSlug: String,
                publicKeyAuthorizedLine: String?
            ): Result<String> = withContext(Dispatchers.IO) {
                runCatching {
                    val store = SshSessionManager.resolveVaultStore(context)
                        ?: error(strings.ssh.vaultUnavailableError)
                    val rawBytes = rawKeyText.toByteArray(Charsets.UTF_8)
                    try {
                        store.importPrivateKeyWithDedup(
                            privateKeyBytes = rawBytes,
                            preferredName = preferredName,
                            fallbackSlug = fallbackSlug,
                            publicKeyAuthorizedLine = publicKeyAuthorizedLine
                        ).metadata.logicalPath
                    } finally {
                        rawBytes.fill(0)
                    }
                }
            }

            override suspend fun generateKeyPair(): GeneratedSshKeyPair = withContext(Dispatchers.Default) {
                val pair = SshKeyGenerator.generateKeyPair()
                GeneratedSshKeyPair(
                    publicKeyAuthorizedLine = pair.publicKeyAuthorizedLine,
                    privateKeyPem = pair.privateKeyPem
                )
            }
        }
    }

    val hooks = remember(context, vaultPort) {
        HostManagerPlatformHooks(
            privateKeyMode = HostPrivateKeyMode.VAULT_STORE,
            vaultPort = vaultPort,
            onCopyToClipboard = { text ->
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("SSH Public Key", text))
            },
            onOpenRemoteSync = { syncModalState = HostVaultModalState.Sync() }
        )
    }

    SharedHostManagerDialog(
        profiles = profiles,
        getSecret = getSecret,
        onConnectExisting = onConnectExisting,
        onSaveHost = onSaveHost,
        onDeleteHost = onDeleteHost,
        onDismiss = onDismiss,
        platformHooks = hooks
    )

    HostManagerVaultModalHost(
        modalState = syncModalState,
        profiles = profiles,
        getSecret = getSecret,
        onSaveHost = onSaveHost,
        onChangeModal = { syncModalState = it }
    )
}

@Composable
fun SettingsDialog(
    settings: AppSettings,
    viewport: SettingsViewportConfig = SettingsViewportConfig(),
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onDismiss: () -> Unit
) {
    val hooks = remember {
        SettingsPlatformHooks(
            appVersionName = BuildConfig.VERSION_NAME,
            appVersionCode = BuildConfig.VERSION_CODE.toString(),
            onRequestRemoteMicPermission = { AntigravityMicBridge.onPermissionRequired?.invoke() },
            integratedDuoImeSection = { DuoImeSdkSettingsSection() }
        )
    }
    SettingsDialogHost(
        settings = settings,
        viewport = viewport,
        onUpdate = onUpdate,
        onDismiss = onDismiss,
        platformHooks = hooks
    )
}
