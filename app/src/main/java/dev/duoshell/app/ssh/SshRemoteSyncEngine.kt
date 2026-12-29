/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.SftpATTRS
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

internal const val MAX_SYNC_SINGLE_FILE_BYTES = 1L * 1024L * 1024L
internal const val MAX_SYNC_FILE_COUNT = 64
internal const val MAX_SYNC_TOTAL_BYTES = 4L * 1024L * 1024L
internal const val MAX_SYNC_DIRECTORY_DEPTH = 4
internal const val DEFAULT_SFTP_CONNECT_TIMEOUT_MS = 15_000
private const val SFTP_READ_CHUNK_BYTES = 8192
private const val KNOWN_HOSTS_ENTRY_PATH = "known_hosts"

enum class RemoteEntryKind {
    REGULAR_FILE,
    DIRECTORY,
    SYMLINK,
    SPECIAL
}

data class RemoteSshEntryMeta(
    val relativePath: String,
    val remoteFullPath: String,
    val kind: RemoteEntryKind,
    val sizeBytes: Long,
    val mtimeEpochSec: Long = 0L
)

data class RemoteStatMeta(
    val kind: RemoteEntryKind,
    val sizeBytes: Long,
    val mtimeEpochSec: Long = 0L
)

enum class SyncRejectionReason {
    INVALID_PATH,
    PATH_TRAVERSAL,
    SYMLINK,
    BROKEN_SYMLINK,
    SYMLINK_CYCLE,
    SPECIAL_FILE,
    FILE_TOO_LARGE,
    MAX_FILES_EXCEEDED,
    TOTAL_SIZE_EXCEEDED,
    MAX_DEPTH_EXCEEDED
}

data class RejectedRemoteEntry(
    val relativePath: String,
    val reason: SyncRejectionReason,
    val detail: String
)

enum class SyncConflictStrategy {
    BACKUP_AND_OVERWRITE,
    ADD_MISSING_ONLY,
    MERGE_KNOWN_HOSTS
}

data class ExistingVaultEntrySummary(
    val relativePath: String,
    val sha256Hex: String,
    val byteSize: Long
)

data class StagedSyncItem(
    val relativePath: String,
    val byteSize: Long,
    val sha256Hex: String,
    val hasConflict: Boolean,
    val isIdenticalToExisting: Boolean,
    val isKnownHosts: Boolean,
    val knownHostsNewLineCount: Int = 0
)

data class SyncStagePreview(
    val stagingId: String,
    val remoteSshDir: String,
    val stagedItems: List<StagedSyncItem>,
    val rejectedItems: List<RejectedRemoteEntry>
) {
    val conflictCount: Int get() = stagedItems.count { it.hasConflict }
    val newCount: Int get() = stagedItems.count { !it.hasConflict }
}

data class SyncCommitResult(
    val writtenPaths: List<String>,
    val mergedKnownHostsAddedLines: Int,
    val skippedConflictPaths: List<String>,
    val rejectedItems: List<RejectedRemoteEntry>,
    val backupSnapshotId: String?
)

/**
 * Strictly read-only remote SFTP browser interface for `.ssh` synchronization.
 * Implementations MUST NEVER invoke remote write, delete, rename, or permission-changing operations.
 */
interface RemoteSshBrowser {
    fun resolveRemoteSshDir(): String
    fun lstatKind(remotePath: String): RemoteEntryKind?
    fun statMeta(remotePath: String): RemoteStatMeta?
    fun realpath(remotePath: String): String?
    fun listDirectory(remoteDirPath: String, relativePrefix: String): List<RemoteSshEntryMeta>
    fun readFileBytes(remoteFullPath: String, maxBytes: Long): ByteArray
}

interface SshSyncVaultStagingSession {
    val stagingId: String
    fun stageEncryptedEntry(relativePath: String, plainBytes: ByteArray, sha256Hex: String)
    fun commit(strategy: SyncConflictStrategy, mergeKnownHostsOnOverwrite: Boolean = false): SyncCommitResult
    fun abort()
}

interface SshSyncVaultStorage {
    fun listExistingSummaries(): Map<String, ExistingVaultEntrySummary>
    fun <T> withDecryptedEntryBytes(relativePath: String, block: (ByteArray?) -> T): T
    fun beginSyncStaging(): SshSyncVaultStagingSession
}

class PreparedSshSync internal constructor(
    private val session: SshSyncVaultStagingSession,
    val preview: SyncStagePreview
) {
    private val stateLock = Any()
    private var finalized = false
    private var committedResult: SyncCommitResult? = null

    fun commit(strategy: SyncConflictStrategy, mergeKnownHostsOnOverwrite: Boolean = false): SyncCommitResult {
        synchronized(stateLock) {
            committedResult?.let { return it }
            check(!finalized) { "Staging session already finalized" }
            return try {
                val res = session.commit(strategy, mergeKnownHostsOnOverwrite)
                    .copy(rejectedItems = preview.rejectedItems)
                finalized = true
                committedResult = res
                res
            } catch (t: Throwable) {
                if (!finalized) {
                    finalized = true
                    runCatching { session.abort() }
                }
                throw t
            }
        }
    }

    fun abort() {
        synchronized(stateLock) {
            if (!finalized) {
                finalized = true
                runCatching { session.abort() }
            }
        }
    }
}

internal sealed interface SyncPathValidation {
    data class Valid(val normalizedPath: String) : SyncPathValidation
    data class Invalid(val reason: SyncRejectionReason, val detail: String) : SyncPathValidation
}

internal fun validateSyncRelativePath(rawPath: String): SyncPathValidation {
    if (rawPath.isEmpty()) {
        return SyncPathValidation.Invalid(SyncRejectionReason.INVALID_PATH, "Empty relative path")
    }
    if (rawPath.any { it.code < 0x20 || it.code == 0x7F }) {
        return SyncPathValidation.Invalid(SyncRejectionReason.INVALID_PATH, "Control character in path")
    }
    if (rawPath.startsWith('/') || rawPath.startsWith('~')) {
        return SyncPathValidation.Invalid(SyncRejectionReason.PATH_TRAVERSAL, "Absolute or tilde path rejected")
    }
    if (rawPath.contains('\\')) {
        return SyncPathValidation.Invalid(SyncRejectionReason.PATH_TRAVERSAL, "Backslash rejected in path")
    }
    val segments = rawPath.split('/')
    for (seg in segments) {
        if (seg.isEmpty() || seg == "." || seg == "..") {
            return SyncPathValidation.Invalid(
                SyncRejectionReason.PATH_TRAVERSAL,
                "Illegal path segment '$seg'"
            )
        }
    }
    return SyncPathValidation.Valid(segments.joinToString("/"))
}

internal data class SftpTypeFlags(
    val isLink: Boolean = false,
    val isDir: Boolean = false,
    val isReg: Boolean = false,
    val isSock: Boolean = false,
    val isFifo: Boolean = false,
    val isChr: Boolean = false,
    val isBlk: Boolean = false
)

internal fun classifySftpAttrs(attrs: SftpATTRS): RemoteEntryKind = classifySftpFlags(
    SftpTypeFlags(
        isLink = attrs.isLink,
        isDir = attrs.isDir,
        isReg = attrs.isReg,
        isSock = attrs.isSock,
        isFifo = attrs.isFifo,
        isChr = attrs.isChr,
        isBlk = attrs.isBlk
    )
)

internal fun classifySftpFlags(flags: SftpTypeFlags): RemoteEntryKind = when {
    flags.isLink -> RemoteEntryKind.SYMLINK
    flags.isSock || flags.isFifo || flags.isChr || flags.isBlk -> RemoteEntryKind.SPECIAL
    flags.isDir -> RemoteEntryKind.DIRECTORY
    flags.isReg -> RemoteEntryKind.REGULAR_FILE
    else -> RemoteEntryKind.SPECIAL
}

private fun computeSha256Hex(bytes: ByteArray): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
    return digest.joinToString("") { "%02x".format(Locale.ROOT, it) }
}

internal fun countNewKnownHostsLines(existingBytes: ByteArray?, incomingBytes: ByteArray): Int {
    val merged = mergeKnownHostsBytes(existingBytes, incomingBytes)
    return try {
        merged.addedLines
    } finally {
        merged.mergedBytes.fill(0)
    }
}

/**
 * JSch `ChannelSftp` adapter enforcing strictly read-only SFTP calls (`getHome`, `realpath`, `lstat`, `stat`, `ls`, `get`).
 */
class JschChannelSftpBrowser(
    private val channel: ChannelSftp
) : RemoteSshBrowser {

    override fun resolveRemoteSshDir(): String {
        val rawHome = runCatching { channel.home }.getOrNull()?.trimEnd('/')
            ?.takeIf { it.isNotEmpty() }
            ?: runCatching { channel.realpath(".") }.getOrNull()?.trimEnd('/').orEmpty()
        return if (rawHome.isEmpty()) ".ssh" else "$rawHome/.ssh"
    }

    override fun lstatKind(remotePath: String): RemoteEntryKind? {
        val attrs = runCatching { channel.lstat(remotePath) }.getOrNull() ?: return null
        return classifySftpAttrs(attrs)
    }

    override fun statMeta(remotePath: String): RemoteStatMeta? {
        val attrs = runCatching { channel.stat(remotePath) }.getOrNull() ?: return null
        return RemoteStatMeta(
            kind = classifySftpAttrs(attrs),
            sizeBytes = attrs.size,
            mtimeEpochSec = attrs.mTime.toLong()
        )
    }

    override fun realpath(remotePath: String): String? =
        runCatching { channel.realpath(remotePath) }.getOrNull()?.takeIf { it.isNotEmpty() }

    override fun listDirectory(remoteDirPath: String, relativePrefix: String): List<RemoteSshEntryMeta> {
        val rawList = channel.ls(remoteDirPath)
        val out = ArrayList<RemoteSshEntryMeta>(rawList.size)
        for (obj in rawList) {
            val entry = obj as? ChannelSftp.LsEntry ?: continue
            val name = entry.filename ?: continue
            if (name == "." || name == "..") continue
            val attrs = entry.attrs ?: continue
            val relPath = if (relativePrefix.isEmpty()) name else "$relativePrefix/$name"
            val fullPath = "${remoteDirPath.trimEnd('/')}/$name"
            out.add(
                RemoteSshEntryMeta(
                    relativePath = relPath,
                    remoteFullPath = fullPath,
                    kind = classifySftpAttrs(attrs),
                    sizeBytes = attrs.size,
                    mtimeEpochSec = attrs.mTime.toLong()
                )
            )
        }
        return out
    }

    override fun readFileBytes(remoteFullPath: String, maxBytes: Long): ByteArray {
        val buf = ByteArray(SFTP_READ_CHUNK_BYTES)
        val out = ByteArrayOutputStream()
        return try {
            channel.get(remoteFullPath).use { input ->
                copyBoundedStream(input, remoteFullPath, maxBytes, buf, out)
            }
            out.toByteArray()
        } finally {
            buf.fill(0)
        }
    }

    private fun copyBoundedStream(
        input: java.io.InputStream,
        remoteFullPath: String,
        maxBytes: Long,
        buf: ByteArray,
        out: ByteArrayOutputStream
    ) {
        var total = 0L
        while (true) {
            val read = input.read(buf)
            if (read < 0) break
            if (read == 0) continue
            total += read
            if (total > maxBytes) {
                throw IllegalStateException(
                    "Remote file $remoteFullPath exceeds $maxBytes byte sync cap"
                )
            }
            out.write(buf, 0, read)
        }
    }
}

private data class ScanRemoteResult(
    val remoteSshDir: String,
    val accepted: List<RemoteSshEntryMeta>,
    val rejected: List<RejectedRemoteEntry>
)

private class ScanState(val browser: RemoteSshBrowser) {
    val accepted = mutableListOf<RemoteSshEntryMeta>()
    val rejected = mutableListOf<RejectedRemoteEntry>()
    var cumulativeBytes = 0L
}

private data class SyncStageContext(
    val browser: RemoteSshBrowser,
    val storage: SshSyncVaultStorage,
    val staging: SshSyncVaultStagingSession,
    val existingSummaries: Map<String, ExistingVaultEntrySummary>
)

object SshRemoteSyncEngine {

    fun prepareStagedSync(browser: RemoteSshBrowser, storage: SshSyncVaultStorage): PreparedSshSync {
        val scan = scanRemoteSshTree(browser)
        val existingSummaries = storage.listExistingSummaries()
        val staging = storage.beginSyncStaging()
        val stageCtx = SyncStageContext(browser, storage, staging, existingSummaries)
        val stagedItems = ArrayList<StagedSyncItem>(scan.accepted.size)
        var actualCumulativeBytes = 0L

        try {
            for (entry in scan.accepted) {
                val item = stageSingleRemoteEntry(stageCtx, entry, actualCumulativeBytes)
                actualCumulativeBytes += item.byteSize
                stagedItems.add(item)
            }
            val preview = SyncStagePreview(
                stagingId = staging.stagingId,
                remoteSshDir = scan.remoteSshDir,
                stagedItems = stagedItems,
                rejectedItems = scan.rejected
            )
            return PreparedSshSync(staging, preview)
        } catch (t: Throwable) {
            runCatching { staging.abort() }
            throw t
        }
    }

    fun syncOneWay(
        browser: RemoteSshBrowser,
        storage: SshSyncVaultStorage,
        strategy: SyncConflictStrategy,
        mergeKnownHostsOnOverwrite: Boolean = false
    ): SyncCommitResult {
        val prepared = prepareStagedSync(browser, storage)
        return try {
            prepared.commit(strategy, mergeKnownHostsOnOverwrite)
        } catch (t: Throwable) {
            prepared.abort()
            throw t
        }
    }

    private fun stageSingleRemoteEntry(
        ctx: SyncStageContext,
        entry: RemoteSshEntryMeta,
        currentTotalBytes: Long
    ): StagedSyncItem {
        val existing = ctx.existingSummaries[entry.relativePath]
        val bytes = ctx.browser.readFileBytes(entry.remoteFullPath, MAX_SYNC_SINGLE_FILE_BYTES)
        try {
            val actualSize = bytes.size.toLong()
            if (actualSize > MAX_SYNC_SINGLE_FILE_BYTES) {
                throw IllegalStateException(
                    "Entry ${entry.relativePath} exceeded $MAX_SYNC_SINGLE_FILE_BYTES bytes during transfer"
                )
            }
            if (currentTotalBytes + actualSize > MAX_SYNC_TOTAL_BYTES) {
                throw IllegalStateException(
                    "Total synced payload exceeded $MAX_SYNC_TOTAL_BYTES bytes during transfer"
                )
            }
            val digest = computeSha256Hex(bytes)
            ctx.staging.stageEncryptedEntry(entry.relativePath, bytes, digest)
            val isKnownHosts = entry.relativePath == KNOWN_HOSTS_ENTRY_PATH
            val newLines = if (isKnownHosts) {
                ctx.storage.withDecryptedEntryBytes(KNOWN_HOSTS_ENTRY_PATH) { existingKh ->
                    countNewKnownHostsLines(existingKh, bytes)
                }
            } else {
                0
            }
            return StagedSyncItem(
                relativePath = entry.relativePath,
                byteSize = actualSize,
                sha256Hex = digest,
                hasConflict = existing != null,
                isIdenticalToExisting = existing != null && existing.sha256Hex == digest,
                isKnownHosts = isKnownHosts,
                knownHostsNewLineCount = newLines
            )
        } finally {
            bytes.fill(0)
        }
    }

    private fun scanRemoteSshTree(browser: RemoteSshBrowser): ScanRemoteResult {
        val sshDir = browser.resolveRemoteSshDir()
        val rootKind = browser.lstatKind(sshDir)
            ?: throw IllegalStateException("Remote ~/.ssh directory not found at $sshDir")
        val effectiveRootKind = if (rootKind == RemoteEntryKind.SYMLINK) {
            val targetMeta = browser.statMeta(sshDir)
                ?: throw IllegalStateException("Remote ~/.ssh symlink target not found at $sshDir")
            targetMeta.kind
        } else {
            rootKind
        }
        if (effectiveRootKind != RemoteEntryKind.DIRECTORY) {
            throw IllegalStateException("Remote $sshDir is not a directory")
        }

        val rootCanonical = browser.realpath(sshDir)
            ?.let(::normalizeCanonicalRemotePath)
            ?: normalizeCanonicalRemotePath(sshDir)
        val state = ScanState(browser)
        walkRemoteDir(
            remoteDir = sshDir,
            relativePrefix = "",
            depth = 0,
            activeCanonicalAncestors = setOf(rootCanonical),
            state = state
        )
        return ScanRemoteResult(
            remoteSshDir = sshDir,
            accepted = state.accepted,
            rejected = state.rejected
        )
    }

    private fun walkRemoteDir(
        remoteDir: String,
        relativePrefix: String,
        depth: Int,
        activeCanonicalAncestors: Set<String>,
        state: ScanState
    ) {
        val entries = state.browser.listDirectory(remoteDir, relativePrefix)
            .sortedBy { it.relativePath }
        for (entry in entries) {
            val validation = validateSyncRelativePath(entry.relativePath)
            if (validation is SyncPathValidation.Invalid) {
                state.rejected.add(
                    RejectedRemoteEntry(entry.relativePath, validation.reason, validation.detail)
                )
                continue
            }
            val normalizedPath = (validation as SyncPathValidation.Valid).normalizedPath
            val normalizedEntry = entry.copy(relativePath = normalizedPath)
            handleValidatedEntry(normalizedEntry, depth, activeCanonicalAncestors, state)
        }
    }

    private fun handleValidatedEntry(
        entry: RemoteSshEntryMeta,
        depth: Int,
        activeCanonicalAncestors: Set<String>,
        state: ScanState
    ) {
        when (entry.kind) {
            RemoteEntryKind.SYMLINK -> handleSymlinkEntry(
                entry = entry,
                depth = depth,
                activeCanonicalAncestors = activeCanonicalAncestors,
                state = state
            )
            RemoteEntryKind.SPECIAL -> state.rejected.add(
                RejectedRemoteEntry(
                    entry.relativePath,
                    SyncRejectionReason.SPECIAL_FILE,
                    "Socket/FIFO/device skipped"
                )
            )
            RemoteEntryKind.DIRECTORY -> enterDirectoryEntry(
                entry = entry,
                depth = depth,
                activeCanonicalAncestors = activeCanonicalAncestors,
                state = state
            )
            RemoteEntryKind.REGULAR_FILE -> evaluateRegularFileLimits(entry, state)
        }
    }

    private fun handleSymlinkEntry(
        entry: RemoteSshEntryMeta,
        depth: Int,
        activeCanonicalAncestors: Set<String>,
        state: ScanState
    ) {
        val targetMeta = state.browser.statMeta(entry.remoteFullPath)
        if (targetMeta == null) {
            state.rejected.add(
                RejectedRemoteEntry(
                    entry.relativePath,
                    SyncRejectionReason.BROKEN_SYMLINK,
                    "Broken symlink skipped (target missing or unreadable)"
                )
            )
            return
        }
        val resolvedCanonical = state.browser.realpath(entry.remoteFullPath)
            ?.let(::normalizeCanonicalRemotePath)
        when (targetMeta.kind) {
            RemoteEntryKind.REGULAR_FILE -> evaluateRegularFileLimits(
                entry.copy(
                    kind = RemoteEntryKind.REGULAR_FILE,
                    sizeBytes = targetMeta.sizeBytes,
                    mtimeEpochSec = targetMeta.mtimeEpochSec
                ),
                state
            )
            RemoteEntryKind.DIRECTORY -> enterDirectoryEntry(
                entry = entry.copy(
                    kind = RemoteEntryKind.DIRECTORY,
                    sizeBytes = targetMeta.sizeBytes,
                    mtimeEpochSec = targetMeta.mtimeEpochSec
                ),
                depth = depth,
                activeCanonicalAncestors = activeCanonicalAncestors,
                state = state,
                preResolvedCanonical = resolvedCanonical
            )
            RemoteEntryKind.SPECIAL -> state.rejected.add(
                RejectedRemoteEntry(
                    entry.relativePath,
                    SyncRejectionReason.SPECIAL_FILE,
                    "Symlink target socket/FIFO/device skipped"
                )
            )
            RemoteEntryKind.SYMLINK -> state.rejected.add(
                RejectedRemoteEntry(
                    entry.relativePath,
                    SyncRejectionReason.BROKEN_SYMLINK,
                    "Unresolvable symlink target skipped"
                )
            )
        }
    }

    private fun enterDirectoryEntry(
        entry: RemoteSshEntryMeta,
        depth: Int,
        activeCanonicalAncestors: Set<String>,
        state: ScanState,
        preResolvedCanonical: String? = null
    ) {
        val canonicalDir = preResolvedCanonical
            ?: state.browser.realpath(entry.remoteFullPath)?.let(::normalizeCanonicalRemotePath)
            ?: normalizeCanonicalRemotePath(entry.remoteFullPath)
        if (canonicalDir in activeCanonicalAncestors) {
            state.rejected.add(
                RejectedRemoteEntry(
                    entry.relativePath,
                    SyncRejectionReason.SYMLINK_CYCLE,
                    "Symlink directory cycle to $canonicalDir skipped"
                )
            )
            return
        }
        if (depth + 1 > MAX_SYNC_DIRECTORY_DEPTH) {
            state.rejected.add(
                RejectedRemoteEntry(
                    entry.relativePath,
                    SyncRejectionReason.MAX_DEPTH_EXCEEDED,
                    "Directory depth > $MAX_SYNC_DIRECTORY_DEPTH skipped"
                )
            )
            return
        }
        walkRemoteDir(
            remoteDir = entry.remoteFullPath,
            relativePrefix = entry.relativePath,
            depth = depth + 1,
            activeCanonicalAncestors = activeCanonicalAncestors + canonicalDir,
            state = state
        )
    }

    private fun normalizeCanonicalRemotePath(path: String): String = if (path.length > 1) path.trimEnd('/') else path

    private fun evaluateRegularFileLimits(entry: RemoteSshEntryMeta, state: ScanState) {
        when {
            entry.sizeBytes < 0L || entry.sizeBytes > MAX_SYNC_SINGLE_FILE_BYTES -> state.rejected.add(
                RejectedRemoteEntry(
                    entry.relativePath,
                    SyncRejectionReason.FILE_TOO_LARGE,
                    "File size ${entry.sizeBytes} exceeds $MAX_SYNC_SINGLE_FILE_BYTES byte limit"
                )
            )
            state.accepted.size >= MAX_SYNC_FILE_COUNT -> state.rejected.add(
                RejectedRemoteEntry(
                    entry.relativePath,
                    SyncRejectionReason.MAX_FILES_EXCEEDED,
                    "Exceeded $MAX_SYNC_FILE_COUNT file sync limit"
                )
            )
            state.cumulativeBytes + entry.sizeBytes > MAX_SYNC_TOTAL_BYTES -> state.rejected.add(
                RejectedRemoteEntry(
                    entry.relativePath,
                    SyncRejectionReason.TOTAL_SIZE_EXCEEDED,
                    "Total payload exceeds $MAX_SYNC_TOTAL_BYTES byte sync limit"
                )
            )
            else -> {
                state.accepted.add(entry)
                state.cumulativeBytes += entry.sizeBytes
            }
        }
    }
}

/**
 * Bridges [EncryptedSshStore] into [SshSyncVaultStorage] with zero-plaintext AES-256-GCM staging,
 * snapshot backup before overwrite, exact-line `known_hosts` deduplicating merge, and atomic rollback.
 */
class EncryptedSshStoreSyncStorage(
    private val store: EncryptedSshStore
) : SshSyncVaultStorage {

    override fun listExistingSummaries(): Map<String, ExistingVaultEntrySummary> =
        store.listEntries().associate { meta ->
            meta.logicalPath to ExistingVaultEntrySummary(
                relativePath = meta.logicalPath,
                sha256Hex = meta.sha256Hex,
                byteSize = meta.sizeBytes
            )
        }

    override fun <T> withDecryptedEntryBytes(relativePath: String, block: (ByteArray?) -> T): T {
        val norm = EncryptedSshStore.normalizeSshReferencePath(relativePath)
            ?: return block(null)
        return store.useBytesOrNull(norm) { plain -> block(plain) } ?: block(null)
    }

    override fun beginSyncStaging(): SshSyncVaultStagingSession {
        return EncryptedSshStoreSyncStagingSession(
            store = store,
            tx = store.openStagingTransaction(),
            stagingId = UUID.randomUUID().toString()
        )
    }
}

private class EncryptedSshStoreSyncStagingSession(
    private val store: EncryptedSshStore,
    private val tx: EncryptedSshStore.SshVaultStagingTransaction,
    override val stagingId: String
) : SshSyncVaultStagingSession {

    private val stagedSha256ByPath = mutableMapOf<String, String>()

    override fun stageEncryptedEntry(relativePath: String, plainBytes: ByteArray, sha256Hex: String) {
        stagedSha256ByPath[relativePath] = sha256Hex
        tx.stagePut(relativePath, plainBytes)
    }

    private class CommitScanState(
        val writtenPaths: MutableList<String> = mutableListOf(),
        val skippedConflicts: MutableList<String> = mutableListOf(),
        var mergedAddedLines: Int = 0,
        var hasOverwriteConflict: Boolean = false
    )

    override fun commit(strategy: SyncConflictStrategy, mergeKnownHostsOnOverwrite: Boolean): SyncCommitResult {
        return store.withStoreLock {
            val existingByPath = store.listEntries().associateBy { it.logicalPath }
            val state = CommitScanState()
            for (path in tx.listStagedPaths()) {
                applyCommitStrategyForPath(
                    path = path,
                    existingEntry = existingByPath[path],
                    strategy = strategy,
                    mergeKnownHostsOnOverwrite = mergeKnownHostsOnOverwrite,
                    state = state
                )
            }
            if (tx.listStagedPaths().isEmpty()) {
                tx.rollback()
                return@withStoreLock SyncCommitResult(
                    writtenPaths = emptyList(),
                    mergedKnownHostsAddedLines = state.mergedAddedLines,
                    skippedConflictPaths = state.skippedConflicts,
                    rejectedItems = emptyList(),
                    backupSnapshotId = null
                )
            }
            store.preCommitSyncHook?.invoke()
            val createBackup = strategy == SyncConflictStrategy.BACKUP_AND_OVERWRITE && state.hasOverwriteConflict
            val batchResult = tx.commit(createBackupBeforeOverwrite = createBackup, replaceAll = false)
            SyncCommitResult(
                writtenPaths = state.writtenPaths,
                mergedKnownHostsAddedLines = state.mergedAddedLines,
                skippedConflictPaths = state.skippedConflicts,
                rejectedItems = emptyList(),
                backupSnapshotId = batchResult.backupSnapshot?.snapshotId
            )
        }
    }

    private fun applyCommitStrategyForPath(
        path: String,
        existingEntry: SshVaultEntryMetadata?,
        strategy: SyncConflictStrategy,
        mergeKnownHostsOnOverwrite: Boolean,
        state: CommitScanState
    ) {
        val exists = existingEntry != null
        when (strategy) {
            SyncConflictStrategy.ADD_MISSING_ONLY -> if (exists) {
                tx.unstagePut(path)
                state.skippedConflicts.add(path)
            } else {
                state.writtenPaths.add(path)
            }
            SyncConflictStrategy.MERGE_KNOWN_HOSTS -> applyMergeStrategyForPath(path, exists, state)
            SyncConflictStrategy.BACKUP_AND_OVERWRITE -> applyBackupAndOverwriteStrategyForPath(
                path = path,
                existingEntry = existingEntry,
                mergeKnownHostsOnOverwrite = mergeKnownHostsOnOverwrite,
                state = state
            )
        }
    }

    private fun applyBackupAndOverwriteStrategyForPath(
        path: String,
        existingEntry: SshVaultEntryMetadata?,
        mergeKnownHostsOnOverwrite: Boolean,
        state: CommitScanState
    ) {
        if (existingEntry != null && existingEntry.sha256Hex == stagedSha256ByPath[path]) {
            tx.unstagePut(path)
            return
        }
        if (existingEntry != null && mergeKnownHostsOnOverwrite && path == EncryptedSshStore.KNOWN_HOSTS_PATH) {
            val added = mergeStagedKnownHosts()
            state.mergedAddedLines = added
            if (added > 0) {
                state.hasOverwriteConflict = true
                state.writtenPaths.add(path)
            } else {
                tx.unstagePut(path)
            }
            return
        }
        if (existingEntry != null) {
            state.hasOverwriteConflict = true
        }
        state.writtenPaths.add(path)
    }

    private fun applyMergeStrategyForPath(path: String, exists: Boolean, state: CommitScanState) {
        when {
            path == EncryptedSshStore.KNOWN_HOSTS_PATH -> {
                state.mergedAddedLines = mergeStagedKnownHosts()
                if (state.mergedAddedLines > 0 || !exists) {
                    state.writtenPaths.add(path)
                }
            }
            exists -> {
                tx.unstagePut(path)
                state.skippedConflicts.add(path)
            }
            else -> state.writtenPaths.add(path)
        }
    }

    override fun abort() {
        tx.rollback()
    }

    private fun mergeStagedKnownHosts(): Int {
        var stagedCopy: ByteArray? = null
        return try {
            tx.useStagedBytesOrNull(EncryptedSshStore.KNOWN_HOSTS_PATH) { plain ->
                stagedCopy = plain.copyOf()
            }
            val incoming = stagedCopy ?: return 0
            tx.unstagePut(EncryptedSshStore.KNOWN_HOSTS_PATH)
            tx.stageMergeKnownHosts(incoming).addedLines
        } finally {
            stagedCopy?.fill(0)
        }
    }
}

enum class ConfigImportConflictPolicy {
    SKIP_EXISTING,
    UPDATE_EXISTING,
    SAVE_AS_NEW
}

enum class ConfigImportConflictKind {
    NONE,
    MATCHED_ALIAS,
    MATCHED_ENDPOINT
}

data class ConfigImportPreviewItem(
    val entry: ImportableSshHostEntry,
    val matchedExistingProfile: HostProfile?,
    val conflictKind: ConfigImportConflictKind,
    val resolvedKeyVaultPath: String?
) {
    val hasVaultPrivateKey: Boolean
        get() = resolvedKeyVaultPath != null
}

data class ConfigImportPlanResult(
    val importedCount: Int,
    val updatedCount: Int,
    val skippedCount: Int,
    val unchangedCount: Int = 0,
    val unsupportedJumpAliases: List<String> = emptyList()
)

data class OneWaySshSyncOutcome(
    val commitResult: SyncCommitResult,
    val identicalFileCount: Int,
    val hasConfigFile: Boolean,
    val hostSyncResult: ConfigImportPlanResult?
) {
    val hasAnyChange: Boolean
        get() = commitResult.writtenPaths.isNotEmpty() ||
            commitResult.mergedKnownHostsAddedLines > 0 ||
            (hostSyncResult != null && (hostSyncResult.importedCount > 0 || hostSyncResult.updatedCount > 0))
}

internal fun commitOneWaySshSyncAndImportHosts(
    prepared: PreparedSshSync,
    store: EncryptedSshStore,
    existingProfiles: List<HostProfile>,
    getExistingSecret: (String) -> HostSecret,
    saveHost: (HostProfile, HostSecret) -> Unit
): OneWaySshSyncOutcome {
    val identicalCount = prepared.preview.stagedItems.count { it.isIdenticalToExisting }
    val commitResult = prepared.commit(
        strategy = SyncConflictStrategy.BACKUP_AND_OVERWRITE,
        mergeKnownHostsOnOverwrite = true
    )
    val hasConfig = store.exists(EncryptedSshStore.DEFAULT_CONFIG_PATH)
    val hostSyncResult = if (hasConfig) {
        val preview = buildConfigImportPreview(store, existingProfiles)
        executeConfigImport(
            store = store,
            selectedItems = preview,
            conflictPolicy = ConfigImportConflictPolicy.UPDATE_EXISTING,
            getExistingSecret = getExistingSecret,
            saveHost = saveHost
        )
    } else {
        null
    }
    return OneWaySshSyncOutcome(
        commitResult = commitResult,
        identicalFileCount = identicalCount,
        hasConfigFile = hasConfig,
        hostSyncResult = hostSyncResult
    )
}

internal fun buildConfigImportPreview(
    store: EncryptedSshStore,
    existingProfiles: List<HostProfile>,
    configPath: String = EncryptedSshStore.DEFAULT_CONFIG_PATH
): List<ConfigImportPreviewItem> {
    val doc = OpenSshConfigParser.parseFromStore(store, configPath)
    val entries = doc.listImportableHostEntries()
    return entries.map { entry ->
        val aliasMatch = existingProfiles.firstOrNull {
            it.alias.isNotBlank() && it.alias.equals(entry.alias, ignoreCase = true)
        }
        val endpointMatch = if (aliasMatch != null) {
            null
        } else {
            existingProfiles.firstOrNull { saved ->
                val userMatches = entry.user.isNullOrBlank() || saved.username == entry.user
                userMatches &&
                    saved.host.equals(entry.hostName, ignoreCase = true) &&
                    saved.port == entry.port
            }
        }
        val matched = aliasMatch ?: endpointMatch
        val conflictKind = when {
            aliasMatch != null -> ConfigImportConflictKind.MATCHED_ALIAS
            endpointMatch != null -> ConfigImportConflictKind.MATCHED_ENDPOINT
            else -> ConfigImportConflictKind.NONE
        }
        val keyPath = entry.identityFiles.firstOrNull { store.exists(it) }
        ConfigImportPreviewItem(
            entry = entry,
            matchedExistingProfile = matched,
            conflictKind = conflictKind,
            resolvedKeyVaultPath = keyPath
        )
    }
}

private class ConfigImportCounters(
    var imported: Int = 0,
    var updated: Int = 0,
    var skipped: Int = 0,
    var unchanged: Int = 0,
    val unsupportedJumpAliases: MutableList<String> = mutableListOf(),
    val updatedProfileIds: MutableSet<String> = mutableSetOf()
)

internal fun executeConfigImport(
    store: EncryptedSshStore,
    selectedItems: List<ConfigImportPreviewItem>,
    conflictPolicy: ConfigImportConflictPolicy,
    getExistingSecret: (String) -> HostSecret = { HostSecret() },
    saveHost: (HostProfile, HostSecret) -> Unit
): ConfigImportPlanResult {
    val counters = ConfigImportCounters()
    for (item in selectedItems) {
        importSingleConfigItem(
            ConfigImportItemExec(store, item, conflictPolicy, getExistingSecret, saveHost, counters)
        )
    }
    return ConfigImportPlanResult(
        importedCount = counters.imported,
        updatedCount = counters.updated,
        skippedCount = counters.skipped,
        unchangedCount = counters.unchanged,
        unsupportedJumpAliases = counters.unsupportedJumpAliases.distinct()
    )
}

private data class ConfigImportItemExec(
    val store: EncryptedSshStore,
    val item: ConfigImportPreviewItem,
    val conflictPolicy: ConfigImportConflictPolicy,
    val getExistingSecret: (String) -> HostSecret,
    val saveHost: (HostProfile, HostSecret) -> Unit,
    val counters: ConfigImportCounters
)

private fun importSingleConfigItem(exec: ConfigImportItemExec) {
    val item = exec.item
    val conflictPolicy = exec.conflictPolicy
    val counters = exec.counters
    val existing = item.matchedExistingProfile
    if (existing != null && conflictPolicy == ConfigImportConflictPolicy.SKIP_EXISTING) {
        counters.skipped++
        return
    }
    val canUpdateExisting = existing != null &&
        conflictPolicy == ConfigImportConflictPolicy.UPDATE_EXISTING &&
        existing.id !in counters.updatedProfileIds
    val updateTarget = if (canUpdateExisting) existing else null
    if (item.entry.hasUnsupportedJumpOptions) {
        counters.unsupportedJumpAliases.add(item.entry.alias)
    }
    val priorSecret = if (updateTarget != null) exec.getExistingSecret(updateTarget.id) else HostSecret()
    val (nextProfile, nextSecret) = buildImportedProfileAndSecret(exec, updateTarget, priorSecret)
    if (updateTarget != null) {
        counters.updatedProfileIds.add(updateTarget.id)
        if (nextProfile == updateTarget && nextSecret == priorSecret) {
            counters.unchanged++
            return
        }
        exec.saveHost(nextProfile, nextSecret)
        counters.updated++
    } else {
        exec.saveHost(nextProfile, nextSecret)
        counters.imported++
    }
}

private fun buildImportedProfileAndSecret(
    exec: ConfigImportItemExec,
    updateTarget: HostProfile?,
    priorSecret: HostSecret
): Pair<HostProfile, HostSecret> {
    val item = exec.item
    val effectiveUser = resolveImportedUser(item, item.matchedExistingProfile)
    val configVaultKeyPath = item.resolvedKeyVaultPath?.takeIf { exec.store.exists(it) }
    val resolvedVaultKeyPath = resolveImportedVaultKeyPath(
        store = exec.store,
        configVaultKeyPath = configVaultKeyPath,
        existing = updateTarget,
        priorSecret = priorSecret
    )
    val nextAuth = resolveImportedAuthMethod(configVaultKeyPath, resolvedVaultKeyPath, updateTarget)
    val retainedSameKey = updateTarget != null && isSameRetainedPrivateKey(
        store = exec.store,
        configVaultKeyPath = configVaultKeyPath,
        resolvedVaultKeyPath = resolvedVaultKeyPath,
        existing = updateTarget,
        priorSecret = priorSecret
    )
    val boundKeyPath = if (nextAuth == AuthMethod.PRIVATE_KEY) resolvedVaultKeyPath else null
    val nextSecret = HostSecret(
        password = if (nextAuth == AuthMethod.PASSWORD) priorSecret.password else "",
        privateKeyPem = "",
        passphrase = if (nextAuth == AuthMethod.PRIVATE_KEY && retainedSameKey) priorSecret.passphrase else ""
    )
    val nextProfile = if (updateTarget != null) {
        updateTarget.mergeFromRemoteConfig(
            RemoteHostConfigFields(
                alias = item.entry.alias,
                host = item.entry.hostName,
                port = item.entry.port,
                username = effectiveUser,
                authMethod = nextAuth,
                vaultKeyPath = boundKeyPath
            )
        )
    } else {
        HostProfile(
            id = UUID.randomUUID().toString(),
            alias = resolveImportedAlias(item, exec.conflictPolicy),
            host = item.entry.hostName,
            port = item.entry.port,
            username = effectiveUser,
            authMethod = nextAuth,
            vaultKeyPath = boundKeyPath
        )
    }
    return nextProfile to nextSecret
}

private fun resolveImportedAuthMethod(
    configVaultKeyPath: String?,
    resolvedVaultKeyPath: String?,
    updateTarget: HostProfile?
): AuthMethod = if (configVaultKeyPath != null || resolvedVaultKeyPath != null) {
    AuthMethod.PRIVATE_KEY
} else {
    updateTarget?.authMethod ?: AuthMethod.PASSWORD
}

private fun resolveImportedVaultKeyPath(
    store: EncryptedSshStore,
    configVaultKeyPath: String?,
    existing: HostProfile?,
    priorSecret: HostSecret
): String? {
    if (configVaultKeyPath != null) return configVaultKeyPath
    if (existing != null && !existing.vaultKeyPath.isNullOrBlank()) return existing.vaultKeyPath
    if (existing != null && priorSecret.privateKeyPem.isNotBlank()) {
        val pemBytes = priorSecret.privateKeyPem.toByteArray(Charsets.UTF_8)
        return try {
            store.importPrivateKeyWithDedup(
                privateKeyBytes = pemBytes,
                fallbackSlug = existing.alias.ifBlank { existing.host }
            ).metadata.logicalPath
        } finally {
            pemBytes.fill(0)
        }
    }
    return null
}

private fun isSameRetainedPrivateKey(
    store: EncryptedSshStore,
    configVaultKeyPath: String?,
    resolvedVaultKeyPath: String?,
    existing: HostProfile,
    priorSecret: HostSecret
): Boolean {
    if (resolvedVaultKeyPath == null) return false
    if (configVaultKeyPath == null) return true
    if (existing.vaultKeyPath == resolvedVaultKeyPath) return true
    if (existing.vaultKeyPath == null && priorSecret.privateKeyPem.isNotBlank()) {
        return doesVaultKeyMatchLegacyPem(store, resolvedVaultKeyPath, priorSecret.privateKeyPem)
    }
    return false
}

private fun doesVaultKeyMatchLegacyPem(store: EncryptedSshStore, keyPath: String, legacyPem: String): Boolean {
    val rawIncoming = legacyPem.toByteArray(Charsets.UTF_8)
    var normIncoming: ByteArray? = null
    return try {
        normIncoming = normalizePrivateKeyPemBytes(rawIncoming)
        store.useBytesOrNull(keyPath) { existingBytes ->
            val normExisting = normalizePrivateKeyPemBytes(existingBytes)
            try {
                normExisting.contentEquals(normIncoming)
            } finally {
                normExisting.fill(0)
            }
        } ?: false
    } finally {
        rawIncoming.fill(0)
        normIncoming?.fill(0)
    }
}

private fun resolveImportedUser(item: ConfigImportPreviewItem, existing: HostProfile?): String =
    item.entry.user?.takeIf { it.isNotBlank() }
        ?: existing?.username?.takeIf { it.isNotBlank() }
        ?: "root"

private fun resolveImportedAlias(item: ConfigImportPreviewItem, conflictPolicy: ConfigImportConflictPolicy): String {
    return if (item.conflictKind == ConfigImportConflictKind.MATCHED_ALIAS &&
        conflictPolicy == ConfigImportConflictPolicy.SAVE_AS_NEW
    ) {
        "${item.entry.alias} (imported)"
    } else {
        item.entry.alias
    }
}
