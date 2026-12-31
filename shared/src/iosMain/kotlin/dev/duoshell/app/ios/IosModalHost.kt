/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ios

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.ssh.AuthMethod
import dev.duoshell.app.ssh.GeneratedSshKeyPair
import dev.duoshell.app.ssh.HostProfile
import dev.duoshell.app.ssh.HostSecret
import dev.duoshell.app.ssh.OpenSshConfigParsePreview
import dev.duoshell.app.ssh.OpenSshImportMergeResult
import dev.duoshell.app.ssh.TrustedHostKeyEntry
import dev.duoshell.app.ssh.parseOpenSshConfigPreview
import dev.duoshell.app.ui.DeckViewportMetrics
import dev.duoshell.app.ui.SharedHostManagerDialog
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.settings.SettingsDialogHost
import dev.duoshell.app.ui.settings.SettingsPlatformHooks
import dev.duoshell.app.ui.settings.SettingsSectionCard
import dev.duoshell.app.ui.settings.SettingsViewportConfig
import dev.duoshell.app.ui.ssh.HostDirectKeyPort
import dev.duoshell.app.ui.ssh.HostManagerActiveSessionInfo
import dev.duoshell.app.ui.ssh.HostManagerPlatformHooks
import dev.duoshell.app.ui.ssh.HostPrivateKeyMode
import dev.duoshell.app.ui.ssh.HostTofuPort
import dev.duoshell.app.ui.ssh.OpenSshConfigImportPort
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import platform.Foundation.NSBundle
import platform.UIKit.UIPasteboard

@Composable
internal fun IosUnifiedModalsHost(settings: AppSettings, metrics: DeckViewportMetrics, services: IosRootServices) {
    val showSettings by services.modalController.showSettings.collectAsState()
    val showHostManager by services.modalController.showHostManager.collectAsState()

    if (showSettings) {
        IosSettingsModalHost(settings, metrics, services)
    }
    if (showHostManager) {
        IosHostManagerModalHost(services)
    }
}

@Composable
private fun IosSettingsModalHost(settings: AppSettings, metrics: DeckViewportMetrics, services: IosRootServices) {
    var hwAutoHide by remember(services.settingsStore) {
        mutableStateOf(getIosAutoHideHardwareKeyboard(services.settingsStore))
    }
    DisposableEffect(services.settingsStore) {
        val subscription = observeIosAutoHideHardwareKeyboard {
            hwAutoHide = getIosAutoHideHardwareKeyboard(services.settingsStore)
        }
        onDispose { subscription.cancel() }
    }
    val versionName = remember {
        NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String ?: "0.1.0"
    }
    val versionCode = remember {
        NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleVersion") as? String ?: "1"
    }
    val onDismissSettings: () -> Unit = remember(services.modalController) {
        { services.modalController.dismissSettings() }
    }
    val onToggleHwAutoHide: (Boolean) -> Unit = remember(services.settingsStore) {
        { enabled ->
            hwAutoHide = enabled
            setIosAutoHideHardwareKeyboard(services.settingsStore, enabled)
        }
    }
    val hooks = remember(versionName, versionCode, hwAutoHide, onToggleHwAutoHide, settings) {
        SettingsPlatformHooks(
            appVersionName = versionName,
            appVersionCode = versionCode,
            hardwareKeyboardAutoHide = hwAutoHide,
            onToggleHardwareKeyboardAutoHide = onToggleHwAutoHide,
            integratedDuoImeSection = { IosDuoImeEngineStatusCard(settings) }
        )
    }
    SettingsDialogHost(
        settings = settings,
        viewport = SettingsViewportConfig(
            screenWidthDp = metrics.screenWidthDp,
            screenHeightDp = metrics.screenHeightDp,
            dualScreenActive = false,
            dualScreenAvailable = false
        ),
        onUpdate = services.settingsRepo::update,
        onDismiss = onDismissSettings,
        platformHooks = hooks
    )
}

@Composable
private fun IosDuoImeEngineStatusCard(settings: AppSettings) {
    val strings = LocalAppStrings.current
    val tokens = themeSurfaceTokens(settings.visualTheme)
    val monoFont = LocalCyberMonoFont.current
    val handwritingRaw = remember { iosHandwritingEngineStatusName() }
    val learningRaw = remember { iosLearningStorageStatusLabel() }
    val handwritingLabel = if (handwritingRaw == "READY") {
        strings.settings.iosHandwritingReadyValue
    } else {
        handwritingRaw
    }
    val learningLabel = when (learningRaw) {
        "Persistent" -> strings.settings.iosWordLearningPersistentValue
        "Session Only" -> strings.settings.iosWordLearningSessionOnlyValue
        "Write Error" -> strings.settings.iosWordLearningErrorValue
        else -> learningRaw
    }
    SettingsSectionCard(visualTheme = settings.visualTheme, intensity = settings.neonGlassIntensity) {
        Text(
            text = strings.settings.iosEngineSectionTitle,
            color = tokens.primaryAccent,
            fontWeight = FontWeight.Bold,
            fontFamily = monoFont,
            fontSize = 12.sp
        )
        StatusRow(strings.settings.iosHandwritingLabel, handwritingLabel, tokens.textSecondary, tokens.textPrimary)
        StatusRow(strings.settings.iosWordLearningLabel, learningLabel, tokens.textSecondary, tokens.textPrimary)
    }
}

@Composable
private fun StatusRow(
    label: String,
    value: String,
    labelColor: androidx.compose.ui.graphics.Color,
    valueColor: androidx.compose.ui.graphics.Color
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.Start),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, color = labelColor, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Text(text = value, color = valueColor, fontSize = 12.sp, fontFamily = LocalCyberMonoFont.current)
    }
}

@Composable
private fun IosHostManagerModalHost(services: IosRootServices) {
    val strings = LocalAppStrings.current
    val profiles by services.sessionController.profiles.collectAsState()
    val activeProfile by services.sessionController.activeProfile.collectAsState()
    val connectionState by services.sessionController.connectionState.collectAsState()
    val trustedFlow = remember(services.hostModalBridge) {
        MutableStateFlow(services.hostModalBridge.listTrustedHosts())
    }
    DisposableEffect(services.hostModalBridge, trustedFlow) {
        val subscription = services.hostModalBridge.observeTrustedHostsChanges {
            trustedFlow.value = services.hostModalBridge.listTrustedHosts()
        }
        onDispose { subscription.cancel() }
    }
    val hooks =
        rememberIosHostManagerHooks(
            services,
            trustedFlow,
            strings.ssh.passwordRequiredError,
            strings.ssh.keyDirectPemHint
        )
    val (mappedConnState, _) = mapIosConnectionState(connectionState, hasProfile = activeProfile != null)
    val activeInfo = remember(activeProfile, mappedConnState, services.sessionController) {
        HostManagerActiveSessionInfo(
            activeProfileId = activeProfile?.id,
            connectionState = mappedConnState,
            onDisconnect = services.sessionController::disconnect
        )
    }
    val onDismissHostManager: () -> Unit = remember(services.modalController) {
        { services.modalController.dismissHostManager() }
    }
    SharedHostManagerDialog(
        profiles = profiles,
        getSecret = { id -> services.hostModalBridge.loadSecret(id) ?: HostSecret() },
        onConnectExisting = services.sessionController::connect,
        onSaveHost = { profile, secret, connectNow ->
            hooks.onSaveHostDetailed?.invoke(profile, secret, connectNow) == null
        },
        onDeleteHost = services.sessionController::deleteProfile,
        onDismiss = onDismissHostManager,
        platformHooks = hooks,
        activeSessionInfo = activeInfo
    )
}

@Composable
private fun rememberIosHostManagerHooks(
    services: IosRootServices,
    trustedFlow: MutableStateFlow<List<TrustedHostKeyEntry>>,
    passwordRequiredMsg: String,
    directPemRequiredMsg: String
): HostManagerPlatformHooks {
    val bridge = services.hostModalBridge
    val controller = services.sessionController
    return remember(bridge, controller, trustedFlow, passwordRequiredMsg, directPemRequiredMsg) {
        val directKeyPort = object : HostDirectKeyPort {
            override fun generateEd25519KeyPair(comment: String): GeneratedSshKeyPair =
                bridge.generateEd25519KeyPair(comment)

            override fun validatePrivateKeyPem(pem: String): String? = bridge.validateEd25519PrivateKeyPem(pem)
        }
        val tofuPort = object : HostTofuPort {
            override val trustedHosts: StateFlow<List<TrustedHostKeyEntry>> = trustedFlow.asStateFlow()

            override fun resetTrustedHost(canonicalHostPort: String) {
                bridge.resetTrustedHost(canonicalHostPort)
                trustedFlow.value = bridge.listTrustedHosts()
            }
        }
        val openSshImportPort = object : OpenSshConfigImportPort {
            override val supportsFilePicker: Boolean = true

            override fun launchFilePicker(onResult: (String?, String?) -> Unit) {
                bridge.pickOpenSshConfigFile(onResult)
            }

            override fun parseConfig(configText: String): OpenSshConfigParsePreview =
                parseOpenSshConfigPreview(configText)

            override fun importSelectedProfiles(profiles: List<HostProfile>): OpenSshImportMergeResult {
                val summary = importIosProfilesDeduplicated(controller, profiles)
                return OpenSshImportMergeResult(summary.importedCount, summary.skippedDuplicateCount)
            }
        }
        HostManagerPlatformHooks(
            privateKeyMode = HostPrivateKeyMode.DIRECT_PEM_KEYCHAIN,
            directKeyPort = directKeyPort,
            tofuPort = tofuPort,
            openSshImportPort = openSshImportPort,
            onCopyToClipboard = { text -> UIPasteboard.generalPasteboard.string = text },
            validateBeforeSave = { profile, secret ->
                when (profile.authMethod) {
                    AuthMethod.PASSWORD -> if (secret.password.isEmpty()) passwordRequiredMsg else null
                    AuthMethod.PRIVATE_KEY -> {
                        val pem = secret.privateKeyPem.trim()
                        if (pem.isEmpty()) directPemRequiredMsg else bridge.validateEd25519PrivateKeyPem(pem)
                    }
                }
            },
            onSaveHostDetailed = { profile, secret, connectNow ->
                val keychainError = bridge.saveSecretWithError(profile.id, secret)
                if (keychainError != null) {
                    keychainError
                } else {
                    controller.upsertProfile(profile = profile, secret = null)
                    if (connectNow) controller.connect(profile)
                    null
                }
            },
            supportsEndpointFailover = false
        )
    }
}
