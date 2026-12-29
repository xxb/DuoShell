/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import android.content.Context
import android.util.Log
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.UserInfo
import java.io.ByteArrayInputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/**
 * Resolves the effective [HostProfile] for an inline `ssh` command inside the sandbox tab,
 * preserving any matching saved profile's `id` and `alias` so live alias edits and telemetry
 * labels match standalone SSH tabs.
 */
internal fun resolveInlineSshProfile(
    request: SshCliRequest,
    resolvedUser: String,
    savedProfiles: List<HostProfile>
): Pair<HostProfile?, HostProfile> {
    val primaryMatch = savedProfiles.firstOrNull {
        it.host.equals(request.host, ignoreCase = true) &&
            it.port == request.port &&
            it.username == resolvedUser
    }
    val fallbackMatch = if (primaryMatch == null) {
        savedProfiles.firstOrNull { saved ->
            saved.username == resolvedUser &&
                resolveEndpointCandidates(saved).drop(1).any { ep ->
                    ep.host.equals(request.host, ignoreCase = true) && ep.port == request.port
                }
        }
    } else {
        null
    }
    return when {
        primaryMatch != null -> primaryMatch to HostProfile(
            id = primaryMatch.id,
            alias = primaryMatch.alias,
            host = request.host,
            port = request.port,
            username = resolvedUser,
            authMethod = primaryMatch.authMethod,
            startupCommand = request.remoteCommand.ifBlank { primaryMatch.startupCommand },
            fallbackHosts = primaryMatch.fallbackHosts,
            vaultKeyPath = primaryMatch.vaultKeyPath
        )
        fallbackMatch != null -> fallbackMatch to HostProfile(
            id = fallbackMatch.id,
            alias = fallbackMatch.alias,
            host = request.host,
            port = request.port,
            username = resolvedUser,
            authMethod = fallbackMatch.authMethod,
            startupCommand = request.remoteCommand.ifBlank { fallbackMatch.startupCommand },
            fallbackHosts = emptyList(),
            vaultKeyPath = fallbackMatch.vaultKeyPath
        )
        else -> null to HostProfile(
            alias = "",
            host = request.host,
            port = request.port,
            username = resolvedUser,
            authMethod = AuthMethod.PASSWORD,
            startupCommand = request.remoteCommand
        )
    }
}

internal data class InlineSshPrePromptPlan(
    val originalRequest: SshCliRequest,
    val effectiveHost: String,
    val effectivePort: Int,
    val preResolvedUser: String?,
    val vaultIdentityPaths: List<String>,
    val warnings: List<String>,
    val aliasFallbackTitle: String
)

internal sealed interface InlineSshPrePromptOutcome {
    data class Ready(val plan: InlineSshPrePromptPlan) : InlineSshPrePromptOutcome
    data class Error(val message: String) : InlineSshPrePromptOutcome
}

internal data class InlineSshConnectionPlan(
    val profile: HostProfile,
    val secret: HostSecret,
    val vaultIdentityPaths: List<String>
)

internal fun resolveInlineSshPrePromptPlan(
    request: SshCliRequest,
    store: EncryptedSshStore?,
    savedProfiles: List<HostProfile>
): InlineSshPrePromptOutcome {
    val warnings = mutableListOf<String>()
    val configResolved = InlineSshConfigResolver.resolveConfigBlock(request, store, warnings)
        ?: return InlineSshPrePromptOutcome.Error(
            "ssh: Can't open user config file '${request.configPath}' in encrypted vault"
        )

    val effectiveHost = configResolved.effectiveHost()
    val effectivePort = if (request.hasExplicitPort) request.port else (configResolved.port ?: request.port)
    if (configResolved.hasUnsupportedJumpOptions) {
        warnings.add("[DuoShell] Notice: ProxyJump/ProxyCommand in config is unsupported; connecting directly.")
    }

    val vaultIdentityPaths = InlineSshConfigResolver.collectResolvedVaultIdentities(
        cliIdentityPaths = request.identityFiles,
        configIdentityPaths = configResolved.identityFiles,
        store = store,
        warnings = warnings
    )

    val preUser = request.username?.takeIf { it.isNotBlank() }
        ?: configResolved.user?.takeIf { it.isNotBlank() }
        ?: InlineSshConfigResolver.findUnambiguousVaultUser(request.host, effectiveHost, effectivePort, savedProfiles)

    val aliasTitle = if (effectiveHost != request.host) request.host else ""
    return InlineSshPrePromptOutcome.Ready(
        InlineSshPrePromptPlan(
            originalRequest = request,
            effectiveHost = effectiveHost,
            effectivePort = effectivePort,
            preResolvedUser = preUser,
            vaultIdentityPaths = vaultIdentityPaths,
            warnings = warnings,
            aliasFallbackTitle = aliasTitle
        )
    )
}

internal fun finalizeInlineSshConnectionPlan(
    prePrompt: InlineSshPrePromptPlan,
    resolvedUser: String,
    savedProfiles: List<HostProfile>,
    secretProvider: (String) -> HostSecret
): InlineSshConnectionPlan {
    val resolvedReq = prePrompt.originalRequest.copy(
        host = prePrompt.effectiveHost,
        port = prePrompt.effectivePort,
        username = resolvedUser
    )
    val (matchedProfile, baseProfile) = resolveInlineSshProfile(
        request = resolvedReq,
        resolvedUser = resolvedUser,
        savedProfiles = savedProfiles
    )
    val savedSecret = matchedProfile?.let { secretProvider(it.id) } ?: HostSecret()
    val hasVaultKey = prePrompt.vaultIdentityPaths.isNotEmpty()
    val effectiveProfile = baseProfile.copy(
        alias = baseProfile.alias.ifBlank { prePrompt.aliasFallbackTitle },
        authMethod = if (hasVaultKey) AuthMethod.PRIVATE_KEY else baseProfile.authMethod,
        vaultKeyPath = if (hasVaultKey) null else baseProfile.vaultKeyPath
    )
    val effectiveSecret = if (hasVaultKey) {
        HostSecret(password = "", privateKeyPem = "", passphrase = "")
    } else {
        savedSecret
    }
    return InlineSshConnectionPlan(
        profile = effectiveProfile,
        secret = effectiveSecret,
        vaultIdentityPaths = prePrompt.vaultIdentityPaths
    )
}

internal fun configureJschKnownHostsInMemory(jsch: JSch, context: Context?, store: EncryptedSshStore?) {
    if (store == null) return
    val filesDir = safeFilesDir(context)
    SshSessionManager.migrateLegacyKnownHostsIfPresent(filesDir, store)
    store.useBytesOrNull(EncryptedSshStore.KNOWN_HOSTS_PATH) { khBytes ->
        if (khBytes.isNotEmpty()) {
            jsch.setKnownHosts(ByteArrayInputStream(khBytes))
        }
    }
    val baseRepo = jsch.hostKeyRepository ?: return
    jsch.setHostKeyRepository(VaultBackedHostKeyRepository(baseRepo, store))
}

internal fun loadJschIdentitiesInMemory(
    jsch: JSch,
    store: EncryptedSshStore?,
    vaultIdentityPaths: List<String>,
    profile: HostProfile,
    secret: HostSecret
) {
    val candidateVaultPaths = linkedSetOf<String>()
    val profileVaultKeyPath = profile.vaultKeyPath
    if (profile.authMethod == AuthMethod.PRIVATE_KEY && !profileVaultKeyPath.isNullOrBlank()) {
        EncryptedSshStore.normalizeSshReferencePath(profileVaultKeyPath)?.let(candidateVaultPaths::add)
    }
    candidateVaultPaths.addAll(vaultIdentityPaths)

    if (store != null) {
        for (vaultPath in candidateVaultPaths) {
            store.useBytesOrNull(vaultPath) { privBytes ->
                val pubBytes = store.useBytesOrNull("$vaultPath.pub") { it.copyOf() }
                val passBytes = secret.passphrase.takeIf { it.isNotEmpty() }?.toByteArray(Charsets.UTF_8)
                try {
                    jsch.addIdentity("vault-$vaultPath", privBytes, pubBytes, passBytes)
                } finally {
                    pubBytes?.fill(0)
                    passBytes?.fill(0)
                }
            }
        }
    }
    if (profile.authMethod == AuthMethod.PRIVATE_KEY && secret.privateKeyPem.isNotBlank()) {
        val privBytes = secret.privateKeyPem.trim().toByteArray(Charsets.UTF_8)
        val passBytes = secret.passphrase.takeIf { it.isNotEmpty() }?.toByteArray(Charsets.UTF_8)
        try {
            jsch.addIdentity("key-${profile.id}", privBytes, null, passBytes)
        } finally {
            privBytes.fill(0)
            passBytes?.fill(0)
        }
    }
}

internal fun formatKnownHostLine(hostKey: HostKey): String? {
    val host = hostKey.host?.trim().orEmpty()
    val type = hostKey.type?.trim().orEmpty()
    val key = hostKey.key?.trim().orEmpty()
    val hasValidFields = host.isNotEmpty() && key.isNotEmpty() && type.isNotEmpty() && type != "UNKNOWN"
    return if (!hasValidFields) {
        null
    } else {
        val marker = hostKey.marker?.trim().orEmpty()
        val comment = hostKey.comment?.trim().orEmpty()
        buildString {
            if (marker.isNotEmpty()) {
                append(marker).append(' ')
            }
            append(host).append(' ').append(type).append(' ').append(key)
            if (comment.isNotEmpty()) {
                append(' ').append(comment)
            }
        }
    }
}

internal class SshVaultStoreCache {
    private val lock = Any()
    private var cachedDir: File? = null
    private var cachedStore: EncryptedSshStore? = null

    fun resolve(effectiveCtx: Context?): EncryptedSshStore? {
        val filesDir = safeFilesDir(effectiveCtx) ?: return null
        val store = synchronized(lock) {
            val existing = cachedStore
            if (existing != null && cachedDir == filesDir) {
                existing
            } else {
                val created = createPlatformVaultStore(effectiveCtx, filesDir)
                cachedDir = filesDir
                cachedStore = created
                created
            }
        }
        InlineSshAndVaultCli.migrateLegacyKnownHostsFile(filesDir, store)
        return store
    }

    fun clear() {
        synchronized(lock) {
            cachedDir = null
            cachedStore = null
        }
    }

    private fun createPlatformVaultStore(effectiveCtx: Context?, filesDir: File): EncryptedSshStore =
        if (effectiveCtx != null) {
            EncryptedSshStore.open(effectiveCtx)
        } else {
            EncryptedSshStore(
                vaultDir = File(filesDir, EncryptedSshStore.DEFAULT_VAULT_DIR_NAME),
                cipher = AesGcmSshVaultCipher(AndroidKeystoreSecretKeyProvider())
            )
        }
}

internal object InlineSshAndVaultCli {
    private val knownHostsMigrationLock = Any()

    fun migrateLegacyKnownHostsFile(filesDir: File?, store: EncryptedSshStore?): LegacyKnownHostsMigrationResult? {
        val legacyFile = if (filesDir != null && store != null) File(filesDir, "known_hosts") else null
        return if (legacyFile == null || !legacyFile.exists()) {
            null
        } else {
            synchronized(knownHostsMigrationLock) {
                if (!legacyFile.exists()) {
                    null
                } else {
                    runCatching { store?.migrateLegacyKnownHosts(legacyFile) }.getOrNull()
                }
            }
        }
    }

    fun launchInlineSandboxJob(ctx: Context?, sessionObj: ShellSession, block: suspend () -> Unit) {
        sessionObj.resetDisconnectTrackingForConnect()
        sessionObj.clearPendingConnectingInput()
        sessionObj.clearOscTitle()
        sessionObj.updateState(ConnectionState.CONNECTING)

        val cleanedUp = AtomicBoolean(false)
        fun restoreLocalShellOnce() {
            if (cleanedUp.compareAndSet(false, true)) {
                sessionObj.clearPendingConnectingInput()
                if (sessionObj.isSandbox) {
                    sessionObj.restoreLocalSandboxIdentity()
                    sessionObj.updateState(ConnectionState.SANDBOX)
                    sessionObj.emulator.processText(sessionObj.localPrompt())
                }
                ctx?.let { SshSessionManager.refreshServiceStateIfNeeded(it) }
            }
        }

        val job = SessionIoPool.scope.launch(start = CoroutineStart.LAZY) {
            try {
                runCatching {
                    SshKeyGenerator.ensureCryptoProvider()
                    block()
                }.onFailure { err ->
                    rethrowIfFatal(err)
                    runCatching { Log.e("SshSessionManager", "Inline sandbox job failed", err) }
                    sessionObj.emulator.processText(
                        "\u001B[31m[DuoShell] Error: ${err.message ?: err.javaClass.simpleName}\u001B[0m\r\n"
                    )
                }
            } finally {
                restoreLocalShellOnce()
            }
        }
        job.invokeOnCompletion { restoreLocalShellOnce() }
        sessionObj.readerJob = job
        job.start()
    }

    suspend fun executeInlineSshCoroutine(
        ctx: Context?,
        sessionObj: ShellSession,
        request: SshCliRequest,
        store: EncryptedSshStore?
    ) {
        val savedProfiles = SshSessionManager.currentSavedProfiles()
        val prePrompt = when (val prep = resolveInlineSshPrePromptPlan(request, store, savedProfiles)) {
            is InlineSshPrePromptOutcome.Error -> {
                sessionObj.emulator.processText("\u001B[31m${prep.message}\u001B[0m\r\n")
                return
            }
            is InlineSshPrePromptOutcome.Ready -> prep.plan
        }

        prePrompt.warnings.forEach { warn ->
            sessionObj.emulator.processText("\u001B[33m$warn\u001B[0m\r\n")
        }

        val resolvedUser = prePrompt.preResolvedUser
            ?: sessionObj.promptInTerminal("login as: ", echoInput = true)?.trim()?.takeIf { it.isNotEmpty() }
            ?: return

        val connPlan = finalizeInlineSshConnectionPlan(
            prePrompt = prePrompt,
            resolvedUser = resolvedUser,
            savedProfiles = savedProfiles,
            secretProvider = SshSessionManager::currentSavedSecret
        )

        sessionObj.applyInlineSshProfile(connPlan.profile)
        if (ctx != null) SshSessionManager.refreshServiceStateIfNeeded(ctx)

        val connRequest = SshConnectionRequest(
            context = ctx,
            sessionObj = sessionObj,
            profile = connPlan.profile,
            secret = connPlan.secret,
            mode = SshConnectMode.INLINE_SANDBOX,
            vaultIdentityPaths = connPlan.vaultIdentityPaths,
            sshVaultStore = store
        )
        val outcome = SshSessionManager.sshStreamExecutor.execute(connRequest)
        SshSessionManager.applyDisconnectOutcome(
            context = ctx,
            sessionObj = sessionObj,
            profile = connPlan.profile,
            mode = SshConnectMode.INLINE_SANDBOX,
            outcome = outcome
        )
    }

    fun dispatchSshVaultBuiltinCommand(
        ctx: Context?,
        sessionObj: ShellSession,
        store: EncryptedSshStore?,
        cmd: String
    ) {
        if (store == null) {
            sessionObj.emulator.processText(
                "\u001B[31mssh-vault: encrypted vault unavailable in this context\u001B[0m\r\n" +
                    sessionObj.localPrompt()
            )
            return
        }
        val tokens = SshCliParser.tokenizeShellWords(cmd)
        val sub = tokens.getOrNull(1)?.lowercase(Locale.ROOT)
        val isHelpSub = sub == null || sub in VaultCliFormatter.HELP_FLAGS
        when {
            isHelpSub -> sessionObj.emulator.processText(VaultCliFormatter.formatHelpText() + sessionObj.localPrompt())
            sub == "sync" -> dispatchSyncSubcommand(ctx, sessionObj, store, tokens.drop(2))
            else -> {
                val output = runCatching {
                    VaultCliFormatter.executeNonNetworkCommand(store, sub, tokens.drop(2))
                }.getOrElse { err ->
                    rethrowIfFatal(err)
                    "\u001B[31mssh-vault: ${err.message ?: err.javaClass.simpleName}\u001B[0m\r\n"
                }
                sessionObj.emulator.processText(output + sessionObj.localPrompt())
            }
        }
    }

    private fun dispatchSyncSubcommand(
        ctx: Context?,
        sessionObj: ShellSession,
        store: EncryptedSshStore,
        args: List<String>
    ) {
        val parsed = TerminalVaultSyncRunner.parseSyncArgs(args)
        if (parsed == null) {
            sessionObj.emulator.processText(
                "usage: ssh-vault sync <host_or_alias> [--overwrite|--add-missing|--merge|--no-merge]\r\n" +
                    sessionObj.localPrompt()
            )
        } else {
            launchInlineSandboxJob(ctx, sessionObj) {
                TerminalVaultSyncRunner.executeTerminalSync(ctx, sessionObj, store, parsed)
            }
        }
    }
}

private object InlineSshConfigResolver {
    fun resolveConfigBlock(
        request: SshCliRequest,
        store: EncryptedSshStore?,
        warnings: MutableList<String>
    ): ResolvedSshHostConfig? {
        val explicitConfig = request.configPath
        return when {
            explicitConfig != null -> {
                val norm = EncryptedSshStore.normalizeSshReferencePath(explicitConfig)
                if (norm == null || store == null || !store.exists(norm)) {
                    null
                } else {
                    OpenSshConfigParser.parseFromStore(store, norm).resolve(request.host)
                }
            }
            store == null || !store.exists(EncryptedSshStore.DEFAULT_CONFIG_PATH) ->
                ResolvedSshHostConfig(queryHost = request.host)
            else -> {
                val doc = OpenSshConfigParser.parseFromStore(store, EncryptedSshStore.DEFAULT_CONFIG_PATH)
                val resolved = doc.resolve(request.host)
                if (resolved.hostName == null && request.host.isBlank()) {
                    warnings.add("[DuoShell] Empty host in ssh config")
                }
                resolved
            }
        }
    }

    fun collectResolvedVaultIdentities(
        cliIdentityPaths: List<String>,
        configIdentityPaths: List<String>,
        store: EncryptedSshStore?,
        warnings: MutableList<String>
    ): List<String> {
        val result = linkedSetOf<String>()
        for (rawCliPath in cliIdentityPaths) {
            val norm = EncryptedSshStore.normalizeSshReferencePath(rawCliPath)
            if (norm != null && store?.exists(norm) == true) {
                result.add(norm)
            } else {
                warnings.add("Warning: Identity file $rawCliPath not found in encrypted vault.")
            }
        }
        for (cfgPath in configIdentityPaths) {
            if (store?.exists(cfgPath) == true) {
                result.add(cfgPath)
            }
        }
        return result.toList()
    }

    fun findUnambiguousVaultUser(
        rawHostOrAlias: String,
        resolvedHost: String,
        resolvedPort: Int,
        savedProfiles: List<HostProfile>
    ): String? {
        val aliasMatch = savedProfiles.firstOrNull {
            it.alias.isNotBlank() && it.alias.equals(rawHostOrAlias, ignoreCase = true)
        }
        if (aliasMatch != null && aliasMatch.username.isNotBlank()) {
            return aliasMatch.username
        }
        val endpointUsers = savedProfiles
            .filter {
                it.host.equals(resolvedHost, ignoreCase = true) &&
                    it.port == resolvedPort &&
                    it.username.isNotBlank()
            }
            .map { it.username }
            .distinct()
        return endpointUsers.singleOrNull()
    }
}

private class VaultBackedHostKeyRepository(
    private val delegate: HostKeyRepository,
    private val store: EncryptedSshStore
) : HostKeyRepository {
    override fun check(host: String?, key: ByteArray?): Int = delegate.check(host, key)

    override fun add(hostkey: HostKey?, userinfo: UserInfo?) {
        delegate.add(hostkey, userinfo)
        if (hostkey == null) return
        val line = formatKnownHostLine(hostkey) ?: return
        val bytes = "$line\n".toByteArray(Charsets.UTF_8)
        try {
            store.appendOrMergeKnownHosts(bytes)
        } finally {
            bytes.fill(0)
        }
    }

    override fun remove(host: String?, type: String?) = delegate.remove(host, type)

    override fun remove(host: String?, type: String?, key: ByteArray?) = delegate.remove(host, type, key)

    override fun getKnownHostsRepositoryID(): String = "duoshell-encrypted-vault"

    override fun getHostKey(): Array<HostKey> = delegate.hostKey

    override fun getHostKey(host: String?, type: String?): Array<HostKey> = delegate.getHostKey(host, type)
}

private object VaultCliFormatter {
    val HELP_FLAGS = setOf("help", "-h", "--help")

    fun formatHelpText(): String = buildString {
        append("ssh-vault commands (encrypted Keystore vault, zero plaintext on disk):\r\n")
        append("  ssh-vault ls                          List encrypted .ssh entries\r\n")
        append("  ssh-vault info <path>                 Inspect safe metadata & host summary\r\n")
        append("  ssh-vault rm <path>                   Remove an encrypted entry\r\n")
        append("  ssh-vault backups                     List encrypted pre-sync backup snapshots\r\n")
        append("  ssh-vault restore [snapshotId]        Restore latest or specific backup snapshot\r\n")
        append("  ssh-vault sync <host> [options]       One-way SFTP sync ")
        append("(--overwrite|--add-missing|--merge|--no-merge)\r\n")
    }

    fun executeNonNetworkCommand(store: EncryptedSshStore, subcommand: String, args: List<String>): String =
        when (subcommand) {
            "ls", "list" -> formatLsOutput(store)
            "info" -> formatInfoOutput(store, args.firstOrNull())
            "rm", "delete" -> executeRemove(store, args.firstOrNull())
            "backups", "snapshots" -> formatBackupsOutput(store)
            "restore" -> executeRestore(store, args.firstOrNull())
            else -> "ssh-vault: unknown subcommand '$subcommand'\r\n" + formatHelpText()
        }

    private fun formatBackupsOutput(store: EncryptedSshStore): String {
        val snapshots = store.listBackupSnapshots()
        if (snapshots.isEmpty()) {
            return "No encrypted backup snapshots stored.\r\n"
        }
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT)
        return buildString {
            append("Encrypted backup snapshots (${snapshots.size}):\r\n")
            for (snap in snapshots) {
                val timeStr = fmt.format(Date(snap.createdAtMs))
                append("  ${snap.snapshotId}  [${snap.reason}]  ${snap.entryCount} entries  $timeStr\r\n")
            }
        }
    }

    private fun executeRestore(store: EncryptedSshStore, requestedId: String?): String {
        val targetId = requestedId?.trim()?.takeIf { it.isNotEmpty() }
            ?: store.listBackupSnapshots().firstOrNull()?.snapshotId
            ?: return "ssh-vault: no backup snapshots available to restore.\r\n"
        return runCatching {
            val count = store.restoreBackupSnapshot(targetId)
            "Restored backup snapshot '$targetId' ($count encrypted entries).\r\n"
        }.getOrElse { err ->
            rethrowIfFatal(err)
            "ssh-vault: failed to restore snapshot '$targetId': ${err.message}\r\n"
        }
    }

    private fun formatLsOutput(store: EncryptedSshStore): String {
        val entries = store.listEntries()
        if (entries.isEmpty()) {
            return "Encrypted SSH vault is empty.\r\n"
        }
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT)
        return buildString {
            append("Encrypted .ssh vault (${entries.size} entries):\r\n")
            for (entry in entries) {
                val timeStr = fmt.format(Date(entry.updatedAtMs))
                append(
                    "  ${entry.logicalPath}  [${entry.kind.name}]  " +
                        "${entry.sizeBytes}B  sha256:${entry.sha256Hex.take(12)}  $timeStr\r\n"
                )
            }
        }
    }

    private fun formatInfoOutput(store: EncryptedSshStore, rawPath: String?): String {
        val norm = rawPath?.takeIf { it.isNotBlank() }?.let(EncryptedSshStore::normalizeSshReferencePath)
        val meta = norm?.let(store::getMetadata)
        return when {
            rawPath.isNullOrBlank() -> "usage: ssh-vault info <path>\r\n"
            norm == null -> "ssh-vault: invalid vault path '$rawPath'\r\n"
            meta == null -> "ssh-vault: entry not found '$norm'\r\n"
            else -> buildString {
                append("Path: ${meta.logicalPath}\r\n")
                append("Kind: ${meta.kind.name}\r\n")
                append("Size: ${meta.sizeBytes} bytes\r\n")
                append("SHA-256: ${meta.sha256Hex}\r\n")
                appendSafeEntrySummary(this, store, meta)
            }
        }
    }

    private fun appendSafeEntrySummary(sb: StringBuilder, store: EncryptedSshStore, meta: SshVaultEntryMetadata) {
        when (meta.kind) {
            SshVaultEntryKind.PRIVATE_KEY -> {
                sb.append("Secret: [encrypted Keystore AES-256-GCM; private key bytes never printed]\r\n")
            }
            SshVaultEntryKind.CONFIG -> {
                val entries = OpenSshConfigParser.parseFromStore(store, meta.logicalPath).listImportableHostEntries()
                sb.append("Concrete Hosts: ${entries.size}\r\n")
                for (h in entries) {
                    val warn = if (h.hasUnsupportedJumpOptions) " [ProxyJump/ProxyCommand unsupported]" else ""
                    sb.append("  ${h.alias} -> ${h.user ?: "<default>"}@${h.hostName}:${h.port}$warn\r\n")
                }
            }
            SshVaultEntryKind.KNOWN_HOSTS -> {
                val count = store.useBytesOrNull(meta.logicalPath) { bytes ->
                    String(bytes, Charsets.UTF_8).lineSequence().count { it.isNotBlank() }
                } ?: 0
                sb.append("Known Host Lines: $count\r\n")
            }
            SshVaultEntryKind.PUBLIC_KEY -> {
                val pubLine = store.useBytesOrNull(meta.logicalPath) { bytes ->
                    String(bytes, Charsets.UTF_8).trim().lineSequence().firstOrNull().orEmpty()
                }.orEmpty()
                val parts = pubLine.split(Regex("\\s+")).filter { it.isNotEmpty() }
                val alg = parts.getOrNull(0).orEmpty()
                val comment = parts.getOrNull(2).orEmpty()
                sb.append("Public Key: $alg $comment\r\n")
            }
            else -> Unit
        }
    }

    private fun executeRemove(store: EncryptedSshStore, rawPath: String?): String {
        val norm = rawPath?.takeIf { it.isNotBlank() }?.let(EncryptedSshStore::normalizeSshReferencePath)
        return when {
            rawPath.isNullOrBlank() -> "usage: ssh-vault rm <path>\r\n"
            norm == null -> "ssh-vault: invalid vault path '$rawPath'\r\n"
            store.removeEntry(norm) -> "Removed '$norm' from encrypted vault.\r\n"
            else -> "ssh-vault: entry not found '$norm'\r\n"
        }
    }
}

private data class SshVaultSyncCliArgs(
    val target: String,
    val explicitStrategy: SyncConflictStrategy?,
    val mergeKnownHostsOnOverwrite: Boolean = true
)

private object TerminalVaultSyncRunner {
    fun parseSyncArgs(args: List<String>): SshVaultSyncCliArgs? {
        var target: String? = null
        var strategy: SyncConflictStrategy? = null
        var mergeKnownHosts = true
        for (arg in args) {
            when (arg) {
                "--overwrite", "--backup-overwrite" -> strategy = SyncConflictStrategy.BACKUP_AND_OVERWRITE
                "--add-missing" -> strategy = SyncConflictStrategy.ADD_MISSING_ONLY
                "--merge", "--merge-known-hosts" -> strategy = SyncConflictStrategy.MERGE_KNOWN_HOSTS
                "--no-merge" -> mergeKnownHosts = false
                else -> if (!arg.startsWith("-") && target == null) target = arg else return null
            }
        }
        return target?.let { SshVaultSyncCliArgs(it, strategy, mergeKnownHosts) }
    }

    suspend fun executeTerminalSync(
        ctx: Context?,
        sessionObj: ShellSession,
        store: EncryptedSshStore,
        args: SshVaultSyncCliArgs
    ) {
        val connPlan = resolveSyncConnectionPlan(sessionObj, store, args) ?: return
        sessionObj.emulator.processText(
            "[ssh-vault] Connecting read-only SFTP to ${connPlan.profile.displayTitle}...\r\n"
        )
        val connReq = SshConnectionRequest(
            context = ctx,
            sessionObj = sessionObj,
            profile = connPlan.profile,
            secret = connPlan.secret,
            mode = SshConnectMode.INLINE_SANDBOX,
            vaultIdentityPaths = connPlan.vaultIdentityPaths,
            sshVaultStore = store
        )
        runStagedSyncSession(sessionObj, store, connReq, args)
    }

    private suspend fun resolveSyncConnectionPlan(
        sessionObj: ShellSession,
        store: EncryptedSshStore,
        args: SshVaultSyncCliArgs
    ): InlineSshConnectionPlan? {
        val request = (SshCliParser.parse("ssh ${args.target}") as? SshCliParseResult.Success)?.request
        val savedProfiles = SshSessionManager.currentSavedProfiles()
        val prePrompt = when {
            request == null -> {
                sessionObj.emulator.processText("ssh-vault sync: invalid target '${args.target}'\r\n")
                null
            }
            else -> when (val prep = resolveInlineSshPrePromptPlan(request, store, savedProfiles)) {
                is InlineSshPrePromptOutcome.Error -> {
                    sessionObj.emulator.processText("${prep.message}\r\n")
                    null
                }
                is InlineSshPrePromptOutcome.Ready -> prep.plan
            }
        }
        val resolvedUser = prePrompt?.let { plan ->
            plan.preResolvedUser
                ?: sessionObj.promptInTerminal("login as: ", echoInput = true)?.trim()?.takeIf { it.isNotEmpty() }
        }
        return if (prePrompt != null && resolvedUser != null) {
            finalizeInlineSshConnectionPlan(prePrompt, resolvedUser, savedProfiles) { id ->
                SshSessionManager.currentSavedSecret(id)
            }
        } else {
            null
        }
    }

    private suspend fun runStagedSyncSession(
        sessionObj: ShellSession,
        store: EncryptedSshStore,
        connReq: SshConnectionRequest,
        args: SshVaultSyncCliArgs
    ) {
        var sshSession: Session? = null
        var sftpChannel: ChannelSftp? = null
        var prepared: PreparedSshSync? = null
        try {
            runCatching {
                val connected = connectJschSessionWithFailover(
                    request = connReq,
                    keepAlivePlan = SshSessionManager.currentKeepAlivePlan(),
                    probeConfig = SshSessionManager.endpointProbeTimeoutMs to SshSessionManager.endpointProbeRunner
                )
                sshSession = connected
                val ch = connected.openChannel("sftp") as ChannelSftp
                sftpChannel = ch
                ch.connect(DEFAULT_SFTP_CONNECT_TIMEOUT_MS)
                val staged = SshRemoteSyncEngine.prepareStagedSync(
                    browser = JschChannelSftpBrowser(ch),
                    storage = EncryptedSshStoreSyncStorage(store)
                )
                prepared = staged
                runCatching { ch.disconnect() }
                runCatching { connected.disconnect() }
                sshSession = null
                sftpChannel = null
                commitOrAbortStagedSync(sessionObj, staged, args)
            }.onFailure { err ->
                prepared?.abort()
                if (err is Error) throw err
                if (err is CancellationException) throw err
                sessionObj.emulator.processText("\u001B[31m[ssh-vault] Sync failed: ${err.message}\u001B[0m\r\n")
            }
        } finally {
            runCatching { sftpChannel?.disconnect() }
            runCatching { sshSession?.disconnect() }
            sessionObj.jschSession = null
        }
    }

    private suspend fun commitOrAbortStagedSync(
        sessionObj: ShellSession,
        prepared: PreparedSshSync,
        args: SshVaultSyncCliArgs
    ) {
        val preview = prepared.preview
        sessionObj.emulator.processText(
            "[ssh-vault] Staged ${preview.stagedItems.size} file(s) " +
                "(new=${preview.newCount}, conflicts=${preview.conflictCount}, " +
                "skipped=${preview.rejectedItems.size})\r\n"
        )
        val chosenStrategy = resolveSyncStrategy(sessionObj, args.explicitStrategy, preview.conflictCount)
        if (chosenStrategy == null) {
            prepared.abort()
            sessionObj.emulator.processText("[ssh-vault] Sync cancelled; staging rolled back.\r\n")
        } else {
            val summary = prepared.commit(
                strategy = chosenStrategy,
                mergeKnownHostsOnOverwrite = args.mergeKnownHostsOnOverwrite
            )
            sessionObj.emulator.processText(
                "[ssh-vault] Synced ${summary.writtenPaths.size} entry(s), " +
                    "known_hosts +${summary.mergedKnownHostsAddedLines} line(s), " +
                    "skipped ${summary.skippedConflictPaths.size}.\r\n"
            )
        }
    }

    private suspend fun resolveSyncStrategy(
        sessionObj: ShellSession,
        explicitStrategy: SyncConflictStrategy?,
        conflictCount: Int
    ): SyncConflictStrategy? = when {
        explicitStrategy != null -> explicitStrategy
        conflictCount == 0 -> SyncConflictStrategy.ADD_MISSING_ONLY
        else -> {
            val ans = sessionObj.promptInTerminal(
                "Conflicts ($conflictCount): [b]ackup+overwrite / [a]dd-missing / [m]erge-known-hosts / [c]ancel? ",
                echoInput = true
            )?.trim()?.lowercase(Locale.ROOT)
            when (ans) {
                "b", "backup", "overwrite" -> SyncConflictStrategy.BACKUP_AND_OVERWRITE
                "a", "add", "missing" -> SyncConflictStrategy.ADD_MISSING_ONLY
                "m", "merge" -> SyncConflictStrategy.MERGE_KNOWN_HOSTS
                else -> null
            }
        }
    }
}
