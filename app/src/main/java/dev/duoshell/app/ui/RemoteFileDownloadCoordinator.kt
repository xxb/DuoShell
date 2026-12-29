/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import android.net.Uri
import dev.duoshell.app.platform.MonotonicClock
import dev.duoshell.app.ssh.RemoteDownloadErrorKind
import dev.duoshell.app.ssh.ShellSession
import dev.duoshell.app.ssh.classifyDownloadError
import dev.duoshell.app.ssh.extractDownloadFileName
import dev.duoshell.app.ssh.resolveDownloadMimeType
import dev.duoshell.app.ssh.validateRemoteDownloadPath
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val DEFAULT_DOWNLOAD_DISMISS_COOLDOWN_MS = 1_500L
private const val MAX_SUPPRESSED_BURST_COUNT = 99
private const val MAX_ERROR_DETAIL_LEN = 180

data class CreateDocumentRequest(
    val fileName: String,
    val mimeType: String
)

interface DownloadTargetRef

data class SafUriTarget(val uri: Uri) : DownloadTargetRef

data class RemoteDownloadHostBridge(
    val onCreateDocument: (requestId: Long, CreateDocumentRequest) -> Boolean,
    val onOpenDocument: (Uri, String) -> Boolean
)

sealed interface RemoteFileDownloadPhase {
    data class AwaitingConfirmation(
        val inspectingMetadata: Boolean = true,
        val fileSizeBytes: Long? = null,
        val isSymlink: Boolean = false,
        val metadataError: RemoteDownloadErrorKind? = null,
        val metadataErrorDetail: String? = null,
        val awaitingSavePicker: Boolean = false
    ) : RemoteFileDownloadPhase

    data class Downloading(
        val destination: DownloadTargetRef,
        val bytesTransferred: Long = 0L,
        val totalBytes: Long? = null
    ) : RemoteFileDownloadPhase

    data class Completed(
        val destination: DownloadTargetRef,
        val bytesTransferred: Long,
        val openFailed: Boolean = false
    ) : RemoteFileDownloadPhase

    data class Failed(
        val reason: RemoteDownloadErrorKind,
        val detailMessage: String? = null,
        val retryable: Boolean = true
    ) : RemoteFileDownloadPhase
}

data class RemoteFileDownloadState(
    val requestId: Long,
    val sessionId: String,
    val hostLabel: String,
    val remotePath: String,
    val fileName: String,
    val mimeType: String,
    val phase: RemoteFileDownloadPhase,
    val suppressedBurstCount: Int = 0
)

internal data class RemoteFileDownloadDeps(
    val activeSessionIdProvider: () -> String,
    val isAppInForegroundProvider: () -> Boolean,
    val sessionByIdProvider: (String) -> ShellSession?,
    val openOutputStream: (DownloadTargetRef) -> OutputStream?,
    val deletePartialTarget: (DownloadTargetRef) -> Boolean,
    val clockMs: () -> Long = MonotonicClock::nowMs,
    val dismissCooldownMs: Long = DEFAULT_DOWNLOAD_DISMISS_COOLDOWN_MS
)

internal fun isRetryableDownloadFailure(kind: RemoteDownloadErrorKind): Boolean = when (kind) {
    RemoteDownloadErrorKind.TIMEOUT,
    RemoteDownloadErrorKind.SFTP_UNAVAILABLE,
    RemoteDownloadErrorKind.WRITE_FAILED,
    RemoteDownloadErrorKind.TRANSFER_FAILED -> true
    RemoteDownloadErrorKind.NOT_CONNECTED,
    RemoteDownloadErrorKind.INVALID_PATH,
    RemoteDownloadErrorKind.FILE_NOT_FOUND,
    RemoteDownloadErrorKind.PERMISSION_DENIED,
    RemoteDownloadErrorKind.NOT_REGULAR_FILE,
    RemoteDownloadErrorKind.FILE_TOO_LARGE -> false
}

internal class RemoteFileDownloadCoordinator(
    private val scope: CoroutineScope,
    private val deps: RemoteFileDownloadDeps
) {
    private val stateLock = Any()
    private val _state = MutableStateFlow<RemoteFileDownloadState?>(null)
    val state: StateFlow<RemoteFileDownloadState?> = _state.asStateFlow()

    private var nextRequestId: Long = 0L
    private var cooldownUntilMs: Long = Long.MIN_VALUE
    private var activeInspectJob: Job? = null
    private var activeDownloadJob: Job? = null

    fun onRemoteDownloadSignal(session: ShellSession, remotePath: String) {
        if (!deps.isAppInForegroundProvider()) return
        if (session.id != deps.activeSessionIdProvider()) return
        if (!session.canDownloadRemoteFiles() || session.isHiddenPromptActive) return
        val validPath = validateRemoteDownloadPath(remotePath) ?: return

        val requestId = synchronized(stateLock) {
            val current = _state.value
            if (current != null) {
                val nextBurst = (current.suppressedBurstCount + 1).coerceAtMost(MAX_SUPPRESSED_BURST_COUNT)
                _state.value = current.copy(suppressedBurstCount = nextBurst)
                return
            }
            if (deps.clockMs() < cooldownUntilMs) return

            val newId = ++nextRequestId
            val fileName = extractDownloadFileName(validPath)
            val mimeType = resolveDownloadMimeType(fileName)
            val hostLabel = session.title.ifBlank { session.hostProfile?.displayTitle ?: "SSH" }
            _state.value = RemoteFileDownloadState(
                requestId = newId,
                sessionId = session.id,
                hostLabel = hostLabel,
                remotePath = validPath,
                fileName = fileName,
                mimeType = mimeType,
                phase = RemoteFileDownloadPhase.AwaitingConfirmation(inspectingMetadata = true)
            )
            newId
        }
        launchMetadataInspect(requestId, session, validPath)
    }

    fun retryInspect(requestId: Long) {
        val target = synchronized(stateLock) {
            val current = _state.value ?: return
            if (current.requestId != requestId) return
            val session = deps.sessionByIdProvider(current.sessionId)
            if (session == null || !session.canDownloadRemoteFiles()) {
                _state.value = current.copy(
                    phase = RemoteFileDownloadPhase.Failed(
                        reason = RemoteDownloadErrorKind.NOT_CONNECTED,
                        retryable = false
                    )
                )
                return
            }
            activeInspectJob?.cancel()
            activeInspectJob = null
            _state.value = current.copy(
                phase = RemoteFileDownloadPhase.AwaitingConfirmation(inspectingMetadata = true)
            )
            session to current.remotePath
        }
        launchMetadataInspect(requestId, target.first, target.second)
    }

    fun beginSavePicker(requestId: Long): CreateDocumentRequest? = synchronized(stateLock) {
        val current = _state.value ?: return@synchronized null
        if (current.requestId != requestId) return@synchronized null
        val phase = current.phase as? RemoteFileDownloadPhase.AwaitingConfirmation ?: return@synchronized null
        if (phase.inspectingMetadata || phase.metadataError != null || phase.awaitingSavePicker) {
            return@synchronized null
        }
        val session = deps.sessionByIdProvider(current.sessionId)
        if (session == null || !session.canDownloadRemoteFiles()) {
            _state.value = current.copy(
                phase = RemoteFileDownloadPhase.Failed(
                    reason = RemoteDownloadErrorKind.NOT_CONNECTED,
                    retryable = false
                )
            )
            return@synchronized null
        }
        _state.value = current.copy(phase = phase.copy(awaitingSavePicker = true))
        CreateDocumentRequest(fileName = current.fileName, mimeType = current.mimeType)
    }

    fun onSavePickerLaunchFailed(requestId: Long) {
        synchronized(stateLock) {
            val current = _state.value ?: return
            if (current.requestId != requestId) return
            _state.value = current.copy(
                phase = RemoteFileDownloadPhase.Failed(
                    reason = RemoteDownloadErrorKind.WRITE_FAILED,
                    retryable = true
                )
            )
        }
    }

    fun onSaveDestinationPicked(requestId: Long, destination: DownloadTargetRef?) {
        val launchSpec = synchronized(stateLock) {
            val current = _state.value
            val phase = current?.phase as? RemoteFileDownloadPhase.AwaitingConfirmation
            if (current == null || current.requestId != requestId || phase == null) {
                if (destination != null) {
                    cleanupTargetAsync(destination)
                }
                return
            }
            if (destination == null) {
                _state.value = current.copy(phase = phase.copy(awaitingSavePicker = false))
                return
            }
            val session = deps.sessionByIdProvider(current.sessionId)
            if (session == null || !session.canDownloadRemoteFiles()) {
                _state.value = current.copy(
                    phase = RemoteFileDownloadPhase.Failed(
                        reason = RemoteDownloadErrorKind.NOT_CONNECTED,
                        retryable = false
                    )
                )
                cleanupTargetAsync(destination)
                return
            }
            activeInspectJob?.cancel()
            activeInspectJob = null
            activeDownloadJob?.cancel()
            _state.value = current.copy(
                phase = RemoteFileDownloadPhase.Downloading(
                    destination = destination,
                    bytesTransferred = 0L,
                    totalBytes = phase.fileSizeBytes
                )
            )
            Triple(session, current.remotePath, destination)
        }
        launchDownloadTransfer(requestId, launchSpec.first, launchSpec.second, launchSpec.third)
    }

    fun onOpenDocumentResult(requestId: Long, opened: Boolean) {
        synchronized(stateLock) {
            val current = _state.value ?: return
            if (current.requestId != requestId) return
            val phase = current.phase as? RemoteFileDownloadPhase.Completed ?: return
            if (opened) {
                _state.value = null
            } else {
                _state.value = current.copy(phase = phase.copy(openFailed = true))
            }
        }
    }

    fun cancelOrDismiss() {
        val (inspectJob, downloadJob) = synchronized(stateLock) {
            val jobs = activeInspectJob to activeDownloadJob
            activeInspectJob = null
            activeDownloadJob = null
            cooldownUntilMs = deps.clockMs() + deps.dismissCooldownMs.coerceAtLeast(0L)
            _state.value = null
            jobs
        }
        inspectJob?.cancel()
        downloadJob?.cancel()
    }

    fun cleanupOrphanedTarget(destination: DownloadTargetRef) {
        cleanupTargetAsync(destination)
    }

    private fun cleanupTargetAsync(destination: DownloadTargetRef) {
        scope.launch {
            withContext(Dispatchers.IO) {
                runCatching { deps.deletePartialTarget(destination) }
            }
        }
    }

    private fun launchMetadataInspect(requestId: Long, session: ShellSession, remotePath: String) {
        val job = scope.launch {
            val result = try {
                session.inspectRemoteFileForDownload(remotePath)
            } catch (e: CancellationException) {
                throw e
            }
            synchronized(stateLock) {
                val current = _state.value ?: return@synchronized
                if (current.requestId != requestId) return@synchronized
                val phase = current.phase as? RemoteFileDownloadPhase.AwaitingConfirmation ?: return@synchronized
                result.onSuccess { meta ->
                    _state.value = current.copy(
                        phase = phase.copy(
                            inspectingMetadata = false,
                            fileSizeBytes = meta.sizeBytes,
                            isSymlink = meta.isSymlink,
                            metadataError = null,
                            metadataErrorDetail = null
                        )
                    )
                }.onFailure { err ->
                    val kind = classifyDownloadError(err)
                    val detail = err.message?.trim()?.take(MAX_ERROR_DETAIL_LEN)?.takeIf { it.isNotEmpty() }
                    _state.value = current.copy(
                        phase = phase.copy(
                            inspectingMetadata = false,
                            metadataError = kind,
                            metadataErrorDetail = detail
                        )
                    )
                }
            }
        }
        synchronized(stateLock) {
            if (_state.value?.requestId == requestId) {
                activeInspectJob = job
            } else {
                job.cancel()
            }
        }
    }

    private fun launchDownloadTransfer(
        requestId: Long,
        session: ShellSession,
        remotePath: String,
        destination: DownloadTargetRef
    ) {
        val job = scope.launch {
            val result = try {
                session.downloadRemoteFileStream(
                    remotePath = remotePath,
                    openOutputStream = { deps.openOutputStream(destination) },
                    onCleanupPartialTarget = { deps.deletePartialTarget(destination) },
                    onProgress = { transferred, total ->
                        updateDownloadProgress(requestId, transferred, total)
                    }
                )
            } catch (e: CancellationException) {
                withContext(NonCancellable + Dispatchers.IO) {
                    runCatching { deps.deletePartialTarget(destination) }
                }
                throw e
            }
            synchronized(stateLock) {
                val current = _state.value ?: return@synchronized
                if (current.requestId != requestId) return@synchronized
                result.onSuccess { completed ->
                    _state.value = current.copy(
                        phase = RemoteFileDownloadPhase.Completed(
                            destination = destination,
                            bytesTransferred = completed.bytesTransferred
                        )
                    )
                }.onFailure { err ->
                    val kind = classifyDownloadError(err)
                    val detail = err.message?.trim()?.take(MAX_ERROR_DETAIL_LEN)?.takeIf { it.isNotEmpty() }
                    _state.value = current.copy(
                        phase = RemoteFileDownloadPhase.Failed(
                            reason = kind,
                            detailMessage = detail,
                            retryable = isRetryableDownloadFailure(kind)
                        )
                    )
                }
            }
        }
        synchronized(stateLock) {
            if (_state.value?.requestId == requestId) {
                activeDownloadJob = job
            } else {
                job.cancel()
                cleanupTargetAsync(destination)
            }
        }
    }

    private fun updateDownloadProgress(requestId: Long, transferred: Long, total: Long?) {
        synchronized(stateLock) {
            val current = _state.value ?: return
            if (current.requestId != requestId) return
            val phase = current.phase as? RemoteFileDownloadPhase.Downloading ?: return
            _state.value = current.copy(
                phase = phase.copy(
                    bytesTransferred = transferred,
                    totalBytes = total ?: phase.totalBytes
                )
            )
        }
    }
}
