/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ios

import dev.duoshell.app.platform.SharedLock
import dev.duoshell.app.platform.sharedSynchronized
import dev.duoshell.app.ssh.GeneratedSshKeyPair
import dev.duoshell.app.ssh.HostSecret
import dev.duoshell.app.ssh.TrustedHostKeyEntry
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * Native Swift bridge backing shared Compose Host Manager, Keychain atomic saves, CryptoKit Ed25519
 * keygen/validation, TOFU trust store, and `UIDocumentPickerViewController` OpenSSH config import.
 */
interface IosHostModalBridge {
    fun saveSecretWithError(profileId: String, secret: HostSecret): String?

    fun loadSecret(profileId: String): HostSecret?

    fun generateEd25519KeyPair(comment: String): GeneratedSshKeyPair

    fun validateEd25519PrivateKeyPem(pem: String): String?

    fun listTrustedHosts(): List<TrustedHostKeyEntry>

    fun resetTrustedHost(canonicalHostPort: String)

    fun observeTrustedHostsChanges(onChanged: () -> Unit): IosBridgeSubscription

    fun pickOpenSshConfigFile(onResult: (configText: String?, errorMessage: String?) -> Unit)
}

/**
 * Thread-safe in-memory [IosHostModalBridge] for previews, simulator unit tests, and fallbacks.
 */
class DefaultInMemoryIosHostModalBridge : IosHostModalBridge {
    private val lock = SharedLock()
    private val secrets = mutableMapOf<String, HostSecret>()
    private val trusted = mutableMapOf<String, String>()
    private val listeners = mutableSetOf<() -> Unit>()

    override fun saveSecretWithError(profileId: String, secret: HostSecret): String? {
        sharedSynchronized(lock) {
            secrets[profileId] = secret
        }
        return null
    }

    override fun loadSecret(profileId: String): HostSecret? = sharedSynchronized(lock) {
        secrets[profileId]
    }

    override fun generateEd25519KeyPair(comment: String): GeneratedSshKeyPair = GeneratedSshKeyPair(
        publicKeyAuthorizedLine = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIInMemoryPreviewKey $comment",
        privateKeyPem = "",
        fingerprintSha256 = "SHA256:in-memory-preview"
    )

    override fun validateEd25519PrivateKeyPem(pem: String): String? =
        if (pem.contains("BEGIN OPENSSH PRIVATE KEY")) null else "Invalid OpenSSH private key PEM."

    fun putTrustedHostForTest(canonicalHostPort: String, fingerprint: String) {
        val snapshot = sharedSynchronized(lock) {
            trusted[canonicalHostPort] = fingerprint
            listeners.toList()
        }
        snapshot.forEach { it() }
    }

    override fun listTrustedHosts(): List<TrustedHostKeyEntry> = sharedSynchronized(lock) {
        trusted.entries.sortedBy { it.key }.map { TrustedHostKeyEntry(it.key, it.value) }
    }

    override fun resetTrustedHost(canonicalHostPort: String) {
        val snapshot = sharedSynchronized(lock) {
            if (trusted.remove(canonicalHostPort) != null) listeners.toList() else emptyList()
        }
        snapshot.forEach { it() }
    }

    override fun observeTrustedHostsChanges(onChanged: () -> Unit): IosBridgeSubscription {
        sharedSynchronized(lock) { listeners.add(onChanged) }
        return object : IosBridgeSubscription {
            override fun cancel() {
                sharedSynchronized(lock) { listeners.remove(onChanged) }
            }
        }
    }

    override fun pickOpenSshConfigFile(onResult: (String?, String?) -> Unit) {
        onResult(null, "File picker unavailable in preview mode.")
    }
}

/**
 * Window-scoped modal visibility controller shared between SwiftUI menu/keyboard commands,
 * gamepad shortcuts, and the unified Compose Settings / Host Manager / Quick Menu modals.
 */
class IosModalHostController {
    private val lock = SharedLock()
    private val _showHostManager = MutableStateFlow(false)
    val showHostManager: StateFlow<Boolean> = _showHostManager.asStateFlow()

    private val _showSettings = MutableStateFlow(false)
    val showSettings: StateFlow<Boolean> = _showSettings.asStateFlow()

    private val _isModalPresented = MutableStateFlow(false)
    val isModalPresented: StateFlow<Boolean> = _isModalPresented.asStateFlow()

    private val _isAppForeground = MutableStateFlow(true)
    val isAppForeground: StateFlow<Boolean> = _isAppForeground.asStateFlow()

    private val _hardwareInteractionSeq = MutableStateFlow(0L)
    val hardwareInteractionSeq: StateFlow<Long> = _hardwareInteractionSeq.asStateFlow()

    private var quickMenuOpen = false
    private var _expandedWhiteboardOpen = false
    private var _expandedHerdrBoardOpen = false
    private var _bookReaderOpen = false
    private var screensaverActive = false

    val isScreensaverActive: Boolean
        get() = sharedSynchronized(lock) { screensaverActive }

    @Volatile
    internal var activeFontStepHandler: ((Float) -> Unit)? = null

    @Volatile
    internal var activeFontSetHandler: ((Float) -> Unit)? = null

    private val hasAnyModalOpenLocked: Boolean
        get() = listOf(
            _showHostManager.value,
            _showSettings.value,
            quickMenuOpen,
            _expandedWhiteboardOpen,
            _expandedHerdrBoardOpen,
            _bookReaderOpen
        ).any { it }

    internal var expandedWhiteboardOpen: Boolean
        get() = sharedSynchronized(lock) { _expandedWhiteboardOpen }
        set(value) {
            sharedSynchronized(lock) {
                if (_expandedWhiteboardOpen != value) {
                    _expandedWhiteboardOpen = value
                    _isModalPresented.value = hasAnyModalOpenLocked
                }
            }
        }

    internal var expandedHerdrBoardOpen: Boolean
        get() = sharedSynchronized(lock) { _expandedHerdrBoardOpen }
        set(value) {
            sharedSynchronized(lock) {
                if (_expandedHerdrBoardOpen != value) {
                    _expandedHerdrBoardOpen = value
                    _isModalPresented.value = hasAnyModalOpenLocked
                }
            }
        }

    internal var bookReaderOpen: Boolean
        get() = sharedSynchronized(lock) { _bookReaderOpen }
        set(value) {
            sharedSynchronized(lock) {
                if (_bookReaderOpen != value) {
                    _bookReaderOpen = value
                    _isModalPresented.value = hasAnyModalOpenLocked
                }
            }
        }

    fun openHostManager() {
        sharedSynchronized(lock) {
            _showSettings.value = false
            _showHostManager.value = true
            _isModalPresented.value = hasAnyModalOpenLocked
        }
    }

    fun toggleHostManager() {
        sharedSynchronized(lock) {
            _showSettings.value = false
            _showHostManager.value = !_showHostManager.value
            _isModalPresented.value = hasAnyModalOpenLocked
        }
    }

    fun dismissHostManager() {
        sharedSynchronized(lock) {
            _showHostManager.value = false
            _isModalPresented.value = hasAnyModalOpenLocked
        }
    }

    fun openSettings() {
        sharedSynchronized(lock) {
            _showHostManager.value = false
            _showSettings.value = true
            _isModalPresented.value = hasAnyModalOpenLocked
        }
    }

    fun dismissSettings() {
        sharedSynchronized(lock) {
            _showSettings.value = false
            _isModalPresented.value = hasAnyModalOpenLocked
        }
    }

    fun dismissAll() {
        sharedSynchronized(lock) {
            _showHostManager.value = false
            _showSettings.value = false
            quickMenuOpen = false
            _expandedWhiteboardOpen = false
            _expandedHerdrBoardOpen = false
            _bookReaderOpen = false
            screensaverActive = false
            _isModalPresented.value = false
        }
    }

    fun setAppForeground(foreground: Boolean) {
        _isAppForeground.value = foreground
    }

    /**
     * Records hardware keyboard or gamepad activity. Returns `true` when the OLED screensaver was
     * active so callers swallow the wake input without forwarding bytes or commands to the session.
     */
    fun notifyHardwareInteraction(): Boolean = sharedSynchronized(lock) {
        val wasScreensaver = screensaverActive
        screensaverActive = false
        _hardwareInteractionSeq.value += 1L
        wasScreensaver
    }

    internal fun updateQuickMenuOpen(open: Boolean) {
        sharedSynchronized(lock) {
            if (quickMenuOpen != open) {
                quickMenuOpen = open
                _isModalPresented.value = hasAnyModalOpenLocked
            }
        }
    }

    internal fun updateScreensaverActive(active: Boolean) {
        sharedSynchronized(lock) {
            screensaverActive = active
        }
    }
}

/**
 * Observes [IosModalHostController.isModalPresented] on the main dispatcher so SwiftUI can suspend
 * hardware keyboard capture and gamepad input whenever any Compose modal is open.
 */
fun observeModalPresentation(controller: IosModalHostController, onChanged: (Boolean) -> Unit): IosBridgeSubscription {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    scope.launch {
        controller.isModalPresented.drop(1).collect { presented ->
            onChanged(presented)
        }
    }
    return object : IosBridgeSubscription {
        override fun cancel() {
            scope.cancel()
        }
    }
}

/**
 * Strongly-typed Swift-friendly result of parsing a canonical TOFU key (`[host]:port`).
 */
data class CanonicalHostPort(
    val host: String,
    val port: Int
)

/**
 * Parses a canonical TOFU key formatted as `[host]:port` (including IPv6 addresses such as
 * `[::1]:2222`) into a [CanonicalHostPort].
 */
fun parseCanonicalHostPort(canonicalKey: String): CanonicalHostPort? {
    val closeBracket = canonicalKey.lastIndexOf(']')
    val validBrackets = canonicalKey.startsWith("[") && closeBracket > 1 && closeBracket + 1 < canonicalKey.length
    val host = if (validBrackets) canonicalKey.substring(1, closeBracket) else ""
    val hasColon = validBrackets && canonicalKey[closeBracket + 1] == ':'
    val port = if (hasColon) canonicalKey.substring(closeBracket + 2).toIntOrNull() else null
    return if (host.isNotBlank() && port != null && port in 1..65_535) {
        CanonicalHostPort(host = host, port = port)
    } else {
        null
    }
}
