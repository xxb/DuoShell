/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ios

import dev.duoshell.app.platform.InMemorySettingsKeyValueStore
import dev.duoshell.app.platform.SettingsKeyValueStore
import dev.duoshell.app.platform.SharedLock
import dev.duoshell.app.platform.sharedSynchronized
import dev.duoshell.app.ssh.HostProfile
import dev.duoshell.app.ssh.HostSecret
import dev.duoshell.app.ssh.OutOfBandExecSession
import dev.duoshell.app.ssh.buildSshSourceTag
import dev.duoshell.app.ui.components.HerdrReaderFocus
import dev.duoshell.terminal.TerminalEmulator
import kotlin.concurrent.AtomicInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val KEY_IOS_HOST_PROFILES = "ios_host_profiles_v1"

private val IosProfilesJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

private val GlobalIosProfileStoreLock = SharedLock()
private val GlobalActiveIosControllers = mutableSetOf<IosDuoShellSessionController>()
internal val GlobalIosProfilesRevision = MutableStateFlow(0L)

/**
 * Thread-safe multi-tab iOS session controller managing concurrent SSH & local sandbox tabs
 * per iPad/iPhone window, synchronized shared [HostProfile] persistence, and active-tab
 * backward-compatible flows/methods (`emulator`, `connectionState`, `statusMessage`, `activeProfile`).
 */
@Suppress("TooManyFunctions")
class IosDuoShellSessionController(
    private val transportFactory: IosSshTransportFactory? = null,
    private val credentialStore: IosCredentialStoreBridge = InMemoryIosCredentialStoreBridge(),
    private val profileStore: SettingsKeyValueStore = InMemorySettingsKeyValueStore()
) {
    private val lock = SharedLock()
    private val disposed = AtomicInt(0)

    private var currentCols: Int = DEFAULT_IOS_TAB_COLS
    private var currentRows: Int = DEFAULT_IOS_TAB_ROWS
    private var nextTabSeq: Int = 1

    private val tabList = mutableListOf<IosTerminalTabState>()
    private val tabOobSessions = mutableMapOf<String, IosTabOutOfBandSession>()
    private var currentActiveTab: IosTerminalTabState

    private val _profiles = MutableStateFlow(
        sharedSynchronized(GlobalIosProfileStoreLock) { loadIosProfiles(profileStore) }
    )
    val profiles: StateFlow<List<HostProfile>> = _profiles.asStateFlow()

    private val _tabs: MutableStateFlow<List<IosSessionTabSnapshot>>
    val tabs: StateFlow<List<IosSessionTabSnapshot>>
        get() = _tabs.asStateFlow()

    private val _activeTabId: MutableStateFlow<String>
    val activeTabId: StateFlow<String>
        get() = _activeTabId.asStateFlow()

    private val _activeEmulator: MutableStateFlow<TerminalEmulator>
    val activeEmulator: StateFlow<TerminalEmulator>
        get() = _activeEmulator.asStateFlow()

    val emulator: TerminalEmulator
        get() = _activeEmulator.value

    private val _activeOutOfBandSession: MutableStateFlow<OutOfBandExecSession>
    val activeOutOfBandSession: StateFlow<OutOfBandExecSession>
        get() = _activeOutOfBandSession.asStateFlow()

    private val _activeHerdrTerminal = MutableStateFlow<String?>(null)
    val activeHerdrTerminal: StateFlow<String?> = _activeHerdrTerminal.asStateFlow()

    private val _connectionState = MutableStateFlow(IosSshConnectionState.DISCONNECTED)
    val connectionState: StateFlow<IosSshConnectionState> = _connectionState.asStateFlow()

    private val _statusMessage = MutableStateFlow("Local Sandbox")
    val statusMessage: StateFlow<String> = _statusMessage.asStateFlow()

    private val _activeProfile = MutableStateFlow<HostProfile?>(null)
    val activeProfile: StateFlow<HostProfile?> = _activeProfile.asStateFlow()

    init {
        val initialTab = allocateLocalTabLocked(title = "Local Sandbox")
        tabList.add(initialTab)
        currentActiveTab = initialTab
        _tabs = MutableStateFlow(listOf(initialTab.toSnapshot(isActive = true)))
        _activeTabId = MutableStateFlow(initialTab.id)
        _activeEmulator = MutableStateFlow(initialTab.emulator)
        _activeOutOfBandSession = MutableStateFlow(tabOobSessions.getValue(initialTab.id))
        sharedSynchronized(GlobalIosProfileStoreLock) {
            GlobalActiveIosControllers.add(this)
        }
    }

    fun tabsSnapshot(): List<IosSessionTabSnapshot> = _tabs.value

    fun createLocalTab(title: String? = null): String {
        if (disposed.value != 0) return currentActiveTab.id
        return sharedSynchronized(lock) {
            val tabTitle = title?.trim()?.takeIf { it.isNotEmpty() } ?: "Local $nextTabSeq"
            val tab = allocateLocalTabLocked(title = tabTitle)
            tabList.add(tab)
            currentActiveTab = tab
            publishActiveTabStateLocked()
            tab.id
        }
    }

    fun selectTab(tabId: String) {
        if (disposed.value != 0) return
        val selected = sharedSynchronized(lock) {
            val target = tabList.firstOrNull { it.id == tabId } ?: return
            target.hasUnreadOutput = false
            currentActiveTab = target
            publishActiveTabStateLocked()
            target
        }
        syncTabDimensions(selected)
    }

    fun selectTabAtIndex(index: Int) {
        if (disposed.value != 0 || index < 0) return
        val tabId = sharedSynchronized(lock) {
            tabList.getOrNull(index)?.id
        } ?: return
        selectTab(tabId)
    }

    fun closeActiveTab() {
        val activeId = sharedSynchronized(lock) { currentActiveTab.id }
        closeTab(activeId)
    }

    @Suppress("ReturnCount")
    fun closeTab(tabId: String) {
        if (disposed.value != 0) return
        val target = sharedSynchronized(lock) {
            tabList.firstOrNull { it.id == tabId }
        } ?: return

        val (handleToClose, newlyActive) = sharedSynchronized(target.terminalIoLock) {
            sharedSynchronized(lock) {
                val idx = tabList.indexOfFirst { it.id == tabId }
                if (idx < 0) return
                target.closed = true
                target.epoch++
                val prevHandle = target.handle
                target.handle = null
                target.herdrTerminal = null
                target.herdrSession = null
                target.localLineBuffer.clear()
                tabList.removeAt(idx)
                tabOobSessions.remove(tabId)

                val replacementActive = if (tabList.isEmpty()) {
                    val fresh = allocateLocalTabLocked(title = "Local Sandbox")
                    tabList.add(fresh)
                    fresh
                } else if (currentActiveTab.id == tabId) {
                    val nextIdx = (idx - 1).coerceAtLeast(0).coerceAtMost(tabList.lastIndex)
                    tabList[nextIdx]
                } else {
                    currentActiveTab
                }
                replacementActive.hasUnreadOutput = false
                currentActiveTab = replacementActive
                publishActiveTabStateLocked()
                prevHandle to replacementActive
            }
        }
        target.emulator.onWriteBack = null
        target.emulator.onUserVarChanged = null
        handleToClose?.disconnect()
        syncTabDimensions(newlyActive)
    }

    fun clearActiveTerminal() {
        if (disposed.value != 0) return
        val tab = sharedSynchronized(lock) { currentActiveTab }
        val liveHandle = sharedSynchronized(tab.terminalIoLock) {
            val (state, handle) = sharedSynchronized(lock) {
                if (tab.connectionState != IosSshConnectionState.CONNECTED &&
                    tab.connectionState != IosSshConnectionState.CONNECTING
                ) {
                    tab.localLineBuffer.clear()
                }
                tab.connectionState to tab.handle
            }
            tab.emulator.scrollToBottom()
            if (state == IosSshConnectionState.CONNECTED && handle != null) {
                if (!tab.emulator.isUsingAltBuffer) {
                    tab.emulator.processText("\u001B[3J")
                }
                handle
            } else {
                if (state != IosSshConnectionState.CONNECTING) {
                    tab.emulator.processText("\u001B[2J\u001B[3J\u001B[H$IOS_SANDBOX_PROMPT")
                }
                null
            }
        }
        liveHandle?.sendBytes(byteArrayOf(0x0C))
    }

    fun syncProfilesFromStore(): List<HostProfile> = sharedSynchronized(GlobalIosProfileStoreLock) {
        val latest = loadIosProfiles(profileStore)
        _profiles.value = latest
        latest
    }

    fun upsertProfile(profile: HostProfile, secret: HostSecret? = null) {
        if (disposed.value != 0) return
        sharedSynchronized(GlobalIosProfileStoreLock) {
            val current = loadIosProfiles(profileStore).toMutableList()
            val idx = current.indexOfFirst { it.id == profile.id }
            if (idx >= 0) current[idx] = profile else current.add(profile)
            val updated = current.toList()
            saveIosProfiles(profileStore, updated)
            for (peer in GlobalActiveIosControllers) {
                if (peer.profileStore === profileStore) {
                    peer._profiles.value = updated
                }
            }
            GlobalIosProfilesRevision.value += 1L
        }
        if (secret != null) {
            credentialStore.saveSecret(profile.id, secret)
        }
    }

    internal fun importProfilesAtomic(candidates: List<HostProfile>): IosOpenSshMergeSummary {
        if (disposed.value != 0 || candidates.isEmpty()) {
            return IosOpenSshMergeSummary(importedCount = 0, skippedDuplicateCount = 0)
        }
        return sharedSynchronized(GlobalIosProfileStoreLock) {
            val current = loadIosProfiles(profileStore).toMutableList()
            val seenEndpoints = current.map { iosEndpointDedupeKey(it) }.toMutableSet()
            val seenAliases = current.mapNotNull { iosNormalizedAliasKey(it) }.toMutableSet()
            var imported = 0
            var skipped = 0
            for (candidate in candidates) {
                val epKey = iosEndpointDedupeKey(candidate)
                val aliasKey = iosNormalizedAliasKey(candidate)
                if (epKey in seenEndpoints || (aliasKey != null && aliasKey in seenAliases)) {
                    skipped++
                } else {
                    current.add(candidate)
                    seenEndpoints.add(epKey)
                    if (aliasKey != null) seenAliases.add(aliasKey)
                    imported++
                }
            }
            if (imported > 0) {
                val updated = current.toList()
                saveIosProfiles(profileStore, updated)
                for (peer in GlobalActiveIosControllers) {
                    if (peer.profileStore === profileStore) {
                        peer._profiles.value = updated
                    }
                }
                GlobalIosProfilesRevision.value += 1L
            }
            IosOpenSshMergeSummary(importedCount = imported, skippedDuplicateCount = skipped)
        }
    }

    fun deleteProfile(profileId: String) {
        if (disposed.value != 0) return
        sharedSynchronized(GlobalIosProfileStoreLock) {
            val filtered = loadIosProfiles(profileStore).filterNot { it.id == profileId }
            saveIosProfiles(profileStore, filtered)
            for (peer in GlobalActiveIosControllers) {
                if (peer.profileStore === profileStore) {
                    peer._profiles.value = filtered
                }
            }
            GlobalIosProfilesRevision.value += 1L
        }
        val tabsUsingProfile = sharedSynchronized(lock) {
            tabList.filter { it.profile?.id == profileId }
        }
        credentialStore.deleteSecret(profileId)
        for (tab in tabsUsingProfile) {
            disconnectTab(tab)
        }
    }

    fun connect(profile: HostProfile) {
        if (disposed.value != 0) return
        val targetTab = sharedSynchronized(lock) {
            val active = currentActiveTab
            val activeBusy = active.connectionState == IosSshConnectionState.CONNECTED ||
                active.connectionState == IosSshConnectionState.CONNECTING
            if (activeBusy) {
                val fresh = allocateLocalTabLocked(title = profile.displayTitle)
                tabList.add(fresh)
                currentActiveTab = fresh
                publishActiveTabStateLocked()
                fresh
            } else {
                active
            }
        }
        connectOnTab(targetTab, profile)
    }

    fun connectInNewTab(profile: HostProfile): String {
        if (disposed.value != 0) return currentActiveTab.id
        val fresh = sharedSynchronized(lock) {
            val tab = allocateLocalTabLocked(title = profile.displayTitle)
            tabList.add(tab)
            currentActiveTab = tab
            publishActiveTabStateLocked()
            tab
        }
        connectOnTab(fresh, profile)
        return fresh.id
    }

    fun disconnect() {
        val active = sharedSynchronized(lock) { currentActiveTab }
        disconnectTab(active)
    }

    fun resizeTerminal(cols: Int, rows: Int) {
        if (disposed.value != 0) return
        val safeCols = cols.coerceAtLeast(1)
        val safeRows = rows.coerceAtLeast(1)
        val tab = sharedSynchronized(lock) {
            currentCols = safeCols
            currentRows = safeRows
            currentActiveTab
        }
        sharedSynchronized(tab.resizeLock) {
            tab.emulator.resize(safeCols, safeRows)
            val handle = sharedSynchronized(lock) { if (tab.closed) null else tab.handle }
            handle?.resizePty(safeCols, safeRows)
        }
    }

    fun sendInputBytes(bytes: ByteArray) {
        if (disposed.value != 0 || bytes.isEmpty()) return
        val tab = sharedSynchronized(lock) { currentActiveTab }
        sendInputBytesToTab(tab, bytes)
    }

    fun dispose() {
        if (disposed.compareAndSet(0, 1)) {
            sharedSynchronized(GlobalIosProfileStoreLock) {
                GlobalActiveIosControllers.remove(this)
            }
            val snapshotTabs = sharedSynchronized(lock) {
                tabOobSessions.clear()
                tabList.toList()
            }
            val handlesToClose = mutableListOf<IosSshConnectionHandle>()
            for (tab in snapshotTabs) {
                sharedSynchronized(tab.terminalIoLock) {
                    sharedSynchronized(lock) {
                        tab.closed = true
                        tab.epoch++
                        tab.handle?.let { handlesToClose += it }
                        tab.handle = null
                        tab.herdrTerminal = null
                        tab.herdrSession = null
                        tab.localLineBuffer.clear()
                    }
                }
                tab.emulator.onWriteBack = null
                tab.emulator.onUserVarChanged = null
            }
            for (handle in handlesToClose) {
                handle.disconnect()
            }
        }
    }

    internal fun canRunOutOfBandExec(tab: IosTerminalTabState): Boolean = activeHandleFor(tab) != null

    internal fun activeHandleFor(tab: IosTerminalTabState): IosSshConnectionHandle? = sharedSynchronized(lock) {
        if (disposed.value == 0 && !tab.closed && tab.connectionState == IosSshConnectionState.CONNECTED) {
            tab.handle
        } else {
            null
        }
    }

    internal fun activeSourceTagFor(tab: IosTerminalTabState): String? = sharedSynchronized(lock) {
        val handle = tab.handle
        val profile = tab.profile
        val live = disposed.value == 0 && !tab.closed && tab.connectionState == IosSshConnectionState.CONNECTED
        if (live && handle != null && profile != null) {
            buildSshSourceTag(profile.username, profile.host, profile.port, handle.hashCode())
        } else {
            null
        }
    }

    internal fun activeBookReaderSource(): IosBookReaderSource {
        val snapshot = sharedSynchronized(lock) {
            val tab = currentActiveTab
            val focus = tab.herdrTerminal?.let { terminal ->
                HerdrReaderFocus(terminal = terminal, session = tab.herdrSession)
            }
            IosBookReaderSource(
                tabId = tab.id,
                title = tab.title,
                emulator = tab.emulator,
                oobSession = tabOobSessions[tab.id],
                herdrFocus = focus
            )
        }
        val fallbackTitle = snapshot.emulator.windowTitle.trim().ifEmpty { snapshot.title }
        return snapshot.copy(title = fallbackTitle)
    }

    private fun handleTabHerdrTerminalChanged(tab: IosTerminalTabState, value: String?) {
        sharedSynchronized(lock) {
            if (disposed.value != 0 || tab.closed) return
            tab.herdrTerminal = value
            if (currentActiveTab.id == tab.id) {
                _activeHerdrTerminal.value = value
            }
        }
    }

    private fun handleTabHerdrSessionChanged(tab: IosTerminalTabState, value: String?) {
        sharedSynchronized(lock) {
            if (disposed.value != 0 || tab.closed) return
            tab.herdrSession = value
        }
    }

    private fun allocateLocalTabLocked(title: String): IosTerminalTabState {
        val id = "tab-${nextTabSeq++}"
        lateinit var tabRef: IosTerminalTabState
        tabRef = IosTerminalTabState(
            id = id,
            initialTitle = title,
            initialCols = currentCols,
            initialRows = currentRows,
            onWriteBack = { bytes -> sendInputBytesToTab(tabRef, bytes) },
            onHerdrUserVarChanged = { key, value ->
                if (key == "herdr_terminal") {
                    handleTabHerdrTerminalChanged(tabRef, value)
                } else {
                    handleTabHerdrSessionChanged(tabRef, value)
                }
            }
        )
        tabOobSessions[id] = IosTabOutOfBandSession(this, tabRef)
        return tabRef
    }

    private fun publishActiveTabStateLocked() {
        val active = currentActiveTab
        for (tab in tabList) {
            tab.mappedConnectionState.value = mapIosConnectionState(
                state = tab.connectionState,
                hasProfile = tab.profile != null
            ).first
            tab.hostProfileFlow.value = tab.profile
            tab.titleFlow.value = tab.title
        }
        _tabs.value = tabList.map { it.toSnapshot(isActive = it.id == active.id) }
        _activeTabId.value = active.id
        _activeEmulator.value = active.emulator
        _activeOutOfBandSession.value = tabOobSessions.getValue(active.id)
        _activeHerdrTerminal.value = active.herdrTerminal
        _connectionState.value = active.connectionState
        _statusMessage.value = active.statusMessage
        _activeProfile.value = active.profile
    }

    private fun syncTabDimensions(tab: IosTerminalTabState) {
        sharedSynchronized(tab.resizeLock) {
            val (cols, rows, handle) = sharedSynchronized(lock) {
                if (tab.closed) return
                Triple(currentCols, currentRows, tab.handle)
            }
            tab.emulator.resize(cols, rows)
            handle?.resizePty(cols, rows)
        }
    }

    @Suppress("ReturnCount")
    private fun sendInputBytesToTab(tab: IosTerminalTabState, bytes: ByteArray) {
        if (disposed.value != 0 || bytes.isEmpty()) return
        val (closed, state, liveHandle) = sharedSynchronized(lock) {
            Triple(tab.closed, tab.connectionState, tab.handle)
        }
        if (closed) return
        when {
            state == IosSshConnectionState.CONNECTED && liveHandle != null -> liveHandle.sendBytes(bytes)
            state == IosSshConnectionState.CONNECTING || state == IosSshConnectionState.CONNECTED -> return
            else -> processTabSandboxInput(
                tab = tab,
                stateLock = lock,
                bytes = bytes,
                profilesProvider = { _profiles.value },
                onConnect = { profile -> connectOnTab(tab, profile) }
            )
        }
    }

    private fun disconnectTab(tab: IosTerminalTabState) {
        val handleToClose = sharedSynchronized(tab.terminalIoLock) {
            val prev = sharedSynchronized(lock) {
                if (tab.closed) return
                tab.epoch++
                val existing = tab.handle
                tab.handle = null
                tab.herdrTerminal = null
                tab.herdrSession = null
                tab.localLineBuffer.clear()
                tab.profile = null
                tab.connectionState = IosSshConnectionState.DISCONNECTED
                tab.title = "Local Sandbox"
                tab.statusMessage = "Local Sandbox"
                publishActiveTabStateLocked()
                existing
            }
            if (disposed.value == 0) {
                tab.emulator.resetSessionModes()
                tab.emulator.processText("\r\n\u001B[90m[Disconnected]\u001B[0m\r\n$IOS_SANDBOX_PROMPT")
            }
            prev
        }
        handleToClose?.disconnect()
    }

    @Suppress("ReturnCount")
    private fun connectOnTab(tab: IosTerminalTabState, profile: HostProfile) {
        val factory = transportFactory
        if (factory == null) {
            sharedSynchronized(tab.terminalIoLock) {
                sharedSynchronized(lock) {
                    if (tab.closed) return
                    tab.epoch++
                    tab.herdrTerminal = null
                    tab.herdrSession = null
                    tab.connectionState = IosSshConnectionState.ERROR
                    tab.statusMessage = "SSH transport unavailable"
                    publishActiveTabStateLocked()
                }
                tab.emulator.processText(
                    "\r\n\u001B[31mNo SSH transport configured for ${profile.displayTitle}.\u001B[0m\r\n" +
                        IOS_SANDBOX_PROMPT
                )
            }
            return
        }

        val previousHandle: IosSshConnectionHandle?
        val cols: Int
        val rows: Int
        val epoch: Long
        sharedSynchronized(tab.terminalIoLock) {
            sharedSynchronized(lock) {
                if (tab.closed) return
                previousHandle = tab.handle
                tab.handle = null
                tab.herdrTerminal = null
                tab.herdrSession = null
                tab.epoch++
                epoch = tab.epoch
                cols = currentCols
                rows = currentRows
                tab.localLineBuffer.clear()
                tab.profile = profile
                tab.title = profile.displayTitle
                tab.connectionState = IosSshConnectionState.CONNECTING
                tab.statusMessage = "Connecting to ${profile.displayTitle}..."
                publishActiveTabStateLocked()
            }
            tab.emulator.resetSessionModes()
            tab.emulator.processText(
                "\r\n\u001B[33mConnecting to ${profile.username}@${profile.host}:${profile.port}...\u001B[0m\r\n"
            )
        }
        previousHandle?.disconnect()

        runCatching {
            val secret = credentialStore.loadSecret(profile.id)
            val canStart = sharedSynchronized(lock) { disposed.value == 0 && !tab.closed && tab.epoch == epoch }
            if (!canStart) {
                null
            } else {
                factory.connect(
                    profile = profile,
                    secret = secret,
                    initialCols = cols,
                    initialRows = rows,
                    onBytesReceived = { bytes -> deliverBytesToTab(tab, epoch, bytes) },
                    onStateChanged = { state, message -> handleTabStateChange(tab, epoch, profile, state, message) }
                )
            }
        }.onSuccess { handle ->
            if (handle != null) {
                adoptConnectedHandle(
                    handle = handle,
                    resizeLock = tab.resizeLock,
                    stateLock = lock,
                    initialCols = cols,
                    initialRows = rows,
                    installIfActive = {
                        if (disposed.value == 0 && !tab.closed && tab.epoch == epoch) {
                            tab.handle = handle
                            currentCols to currentRows
                        } else {
                            null
                        }
                    }
                )
            }
        }.onFailure { err ->
            handleTabStateChange(tab, epoch, profile, IosSshConnectionState.ERROR, err.message ?: "Connect failed")
        }
    }

    private fun deliverBytesToTab(tab: IosTerminalTabState, epoch: Long, bytes: ByteArray) {
        if (bytes.isEmpty()) return
        sharedSynchronized(tab.terminalIoLock) {
            val accepted = sharedSynchronized(lock) {
                val active = disposed.value == 0 && !tab.closed && tab.epoch == epoch
                if (active && currentActiveTab.id != tab.id && !tab.hasUnreadOutput) {
                    tab.hasUnreadOutput = true
                    publishActiveTabStateLocked()
                }
                active
            }
            if (accepted) {
                tab.emulator.processBytes(bytes)
            }
        }
    }

    private fun handleTabStateChange(
        tab: IosTerminalTabState,
        epoch: Long,
        profile: HostProfile,
        state: IosSshConnectionState,
        message: String?
    ) {
        sharedSynchronized(tab.terminalIoLock) {
            val terminalFailure = sharedSynchronized(lock) {
                if (disposed.value != 0 || tab.closed || tab.epoch != epoch) return
                tab.connectionState = state
                tab.statusMessage = message?.takeIf { it.isNotBlank() } ?: defaultTabStatusMessage(state, profile)
                val failedOrClosed = state == IosSshConnectionState.DISCONNECTED || state == IosSshConnectionState.ERROR
                if (failedOrClosed) {
                    tab.epoch++
                    tab.handle = null
                    tab.herdrTerminal = null
                    tab.herdrSession = null
                    tab.profile = null
                    if (state == IosSshConnectionState.DISCONNECTED) {
                        tab.title = "Local Sandbox"
                    }
                    if (currentActiveTab.id != tab.id) {
                        tab.hasUnreadOutput = true
                    }
                }
                publishActiveTabStateLocked()
                failedOrClosed
            }
            if (terminalFailure) {
                tab.emulator.resetSessionModes()
                val label = message ?: state.name
                tab.emulator.processText("\r\n\u001B[31m[$label]\u001B[0m\r\n$IOS_SANDBOX_PROMPT")
            }
        }
    }
}

private fun defaultTabStatusMessage(state: IosSshConnectionState, profile: HostProfile): String = when (state) {
    IosSshConnectionState.CONNECTED -> profile.displayTitle
    IosSshConnectionState.CONNECTING -> "Connecting to ${profile.displayTitle}..."
    IosSshConnectionState.DISCONNECTED -> "Local Sandbox"
    IosSshConnectionState.ERROR -> "Connection error"
}

@Suppress("LongParameterList")
private fun adoptConnectedHandle(
    handle: IosSshConnectionHandle,
    resizeLock: SharedLock,
    stateLock: SharedLock,
    initialCols: Int,
    initialRows: Int,
    installIfActive: () -> Pair<Int, Int>?
) {
    var stale = false
    sharedSynchronized(resizeLock) {
        val currentDims = sharedSynchronized(stateLock) { installIfActive() }
        if (currentDims == null) {
            stale = true
        } else if (currentDims.first != initialCols || currentDims.second != initialRows) {
            handle.resizePty(currentDims.first, currentDims.second)
        }
    }
    if (stale) {
        handle.disconnect()
    }
}

private fun loadIosProfiles(store: SettingsKeyValueStore): List<HostProfile> {
    val raw = store.getString(KEY_IOS_HOST_PROFILES) ?: return emptyList()
    return runCatching { IosProfilesJson.decodeFromString<List<HostProfile>>(raw) }.getOrDefault(emptyList())
}

private fun saveIosProfiles(store: SettingsKeyValueStore, profiles: List<HostProfile>) {
    store.putString(KEY_IOS_HOST_PROFILES, IosProfilesJson.encodeToString(profiles))
}
