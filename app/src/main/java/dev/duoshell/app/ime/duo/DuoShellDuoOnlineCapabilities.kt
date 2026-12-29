/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ime.duo

import android.content.Context
import dev.duoime.core.model.catalog.ModelCatalog
import dev.duoime.core.voice.VoiceEngineKind
import dev.duoime.core.voice.VoiceErrorCode
import dev.duoime.core.voice.VoicePolishRequest
import dev.duoime.core.voice.VoicePolishResult
import dev.duoime.core.voice.VoiceRecognitionRequest
import dev.duoime.core.voice.VoiceRecognitionResult
import dev.duoime.core.voice.VoiceRecognizer
import dev.duoime.core.voice.VoiceRecognizerStatus
import dev.duoime.core.voice.VoiceTextPolisher
import dev.duoime.engine.handwriting.HandwritingEngineMetadata
import dev.duoime.engine.handwriting.HandwritingImportResult
import dev.duoime.engine.handwriting.HandwritingWorkspaceInstaller
import dev.duoime.engine.voice.offline.VoiceModelImportResult
import dev.duoime.engine.voice.offline.VoiceModelInstaller
import dev.duoime.engine.voice.online.OnlinePolishConfig
import dev.duoime.engine.voice.online.OnlineSttConfig
import dev.duoime.engine.voice.online.OpenAiCompatibleTextPolisher
import dev.duoime.engine.voice.online.OpenAiCompatibleVoiceRecognizer
import dev.duoime.engine.voice.online.VoiceConnectionTestResult
import dev.duoime.engine.voice.online.VoiceDownloadFailureReason
import dev.duoime.engine.voice.online.VoiceDownloadResult
import dev.duoime.engine.voice.online.VoiceDownloadableModelId
import dev.duoime.engine.voice.online.VoiceEndpointPolicy
import dev.duoime.engine.voice.online.VoiceEndpointValidation
import dev.duoime.engine.voice.online.VoiceModelHttpsDownloader
import dev.duoime.model.download.ModelDownloadFailureReason
import dev.duoime.model.download.ModelDownloadResult
import dev.duoime.model.download.ResumableModelDownloader
import dev.duoime.runtime.download.DuoImeHandwritingDownloadCapability
import dev.duoime.runtime.download.DuoImeVoiceDownloadCapability
import dev.duoime.runtime.download.ModelDownloadFailureKind
import dev.duoime.runtime.download.ModelDownloadFeedback
import dev.duoime.runtime.download.ModelDownloadPhase
import dev.duoime.runtime.download.ModelDownloadUiState
import dev.duoime.runtime.handwriting.HandwritingVersionMetadata
import dev.duoime.runtime.handwriting.HandwritingWorkspaceCoordinator
import dev.duoime.runtime.settings.DuoImeSettings
import dev.duoime.runtime.voice.AndroidKeystoreSecretStore
import dev.duoime.runtime.voice.DuoImeOnlineVoiceCapability
import dev.duoime.runtime.voice.DuoImeVoiceSecretStore
import dev.duoime.runtime.voice.VoiceEndpointTestResult
import dev.duoime.runtime.voice.VoiceSecretReadResult
import dev.duoime.runtime.voice.VoiceWorkspaceCoordinator
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val KEYSTORE_UNAVAILABLE_DETAIL: String = "Android Keystore temporarily unavailable"

private object KeystoreUnavailableOnlineRecognizer : VoiceRecognizer {
    override val kind: VoiceEngineKind = VoiceEngineKind.ONLINE
    override val status: VoiceRecognizerStatus = VoiceRecognizerStatus.ERROR

    override suspend fun recognize(request: VoiceRecognitionRequest): VoiceRecognitionResult = VoiceRecognitionResult(
        rawText = "",
        status = VoiceRecognizerStatus.ERROR,
        errorCode = VoiceErrorCode.RECOGNITION_FAILED,
        errorDetail = KEYSTORE_UNAVAILABLE_DETAIL
    )

    override fun reloadModel(): VoiceRecognizerStatus = status
    override fun unloadSession() = Unit
    override fun close() = Unit
}

private object KeystoreUnavailablePolisher : VoiceTextPolisher {
    override suspend fun polish(request: VoicePolishRequest): VoicePolishResult = VoicePolishResult(
        polishedText = null,
        targetVariantApplied = false,
        fellBackToRaw = true,
        errorCode = VoiceErrorCode.RECOGNITION_FAILED,
        errorDetail = KEYSTORE_UNAVAILABLE_DETAIL
    )
}

/**
 * Activity-scoped online STT + LLM polish capability backed by [AndroidKeystoreSecretStore],
 * [OpenAiCompatibleVoiceRecognizer], and [OpenAiCompatibleTextPolisher].
 */
internal class DuoShellOnlineVoiceCapability(
    private val store: AndroidKeystoreSecretStore
) : DuoImeOnlineVoiceCapability {
    override val secretStore: DuoImeVoiceSecretStore = store

    override fun createRecognizer(settings: DuoImeSettings): VoiceRecognizer {
        val secrets = when (val read = store.readSecretsResult()) {
            is VoiceSecretReadResult.Loaded -> read.secrets
            VoiceSecretReadResult.TransientUnavailable -> return KeystoreUnavailableOnlineRecognizer
        }
        return OpenAiCompatibleVoiceRecognizer(
            OnlineSttConfig(
                baseUrl = settings.voiceSttBaseUrl,
                apiKey = secrets.sttApiKey,
                model = settings.voiceSttModel,
                allowLocalHttp = settings.voiceAllowLanHttp
            )
        )
    }

    override fun createTextPolisher(settings: DuoImeSettings): VoiceTextPolisher {
        val secrets = when (val read = store.readSecretsResult()) {
            is VoiceSecretReadResult.Loaded -> read.secrets
            VoiceSecretReadResult.TransientUnavailable -> return KeystoreUnavailablePolisher
        }
        val effectiveBaseUrl = if (settings.voicePolishReuseStt) {
            settings.voiceSttBaseUrl
        } else {
            settings.voicePolishBaseUrl
        }
        val effectiveApiKey = if (settings.voicePolishReuseStt) {
            secrets.sttApiKey
        } else {
            secrets.polishApiKey
        }
        return OpenAiCompatibleTextPolisher(
            OnlinePolishConfig(
                baseUrl = effectiveBaseUrl,
                apiKey = effectiveApiKey,
                model = settings.voicePolishModel,
                customPrompt = settings.voicePolishCustomPrompt,
                allowLocalHttp = settings.voiceAllowLanHttp
            )
        )
    }

    override fun validateEndpointUrl(url: String, allowLocalHttp: Boolean): String? =
        (VoiceEndpointPolicy.validateBaseUrl(url, allowLocalHttp) as? VoiceEndpointValidation.Invalid)?.reason

    override suspend fun testSttConnection(settings: DuoImeSettings): VoiceEndpointTestResult =
        when (val read = store.readSecretsResult()) {
            VoiceSecretReadResult.TransientUnavailable -> VoiceEndpointTestResult.Failure(
                VoiceErrorCode.RECOGNITION_FAILED,
                KEYSTORE_UNAVAILABLE_DETAIL
            )
            is VoiceSecretReadResult.Loaded -> OpenAiCompatibleVoiceRecognizer.testConnection(
                OnlineSttConfig(
                    baseUrl = settings.voiceSttBaseUrl,
                    apiKey = read.secrets.sttApiKey,
                    model = settings.voiceSttModel,
                    allowLocalHttp = settings.voiceAllowLanHttp
                )
            ).toRuntimeTestResult()
        }

    override suspend fun testPolishConnection(settings: DuoImeSettings): VoiceEndpointTestResult =
        when (val read = store.readSecretsResult()) {
            VoiceSecretReadResult.TransientUnavailable -> VoiceEndpointTestResult.Failure(
                VoiceErrorCode.RECOGNITION_FAILED,
                KEYSTORE_UNAVAILABLE_DETAIL
            )
            is VoiceSecretReadResult.Loaded -> {
                val effectiveBaseUrl = if (settings.voicePolishReuseStt) {
                    settings.voiceSttBaseUrl
                } else {
                    settings.voicePolishBaseUrl
                }
                val effectiveKey = if (settings.voicePolishReuseStt) {
                    read.secrets.sttApiKey
                } else {
                    read.secrets.polishApiKey
                }
                OpenAiCompatibleTextPolisher.testConnection(
                    OnlinePolishConfig(
                        baseUrl = effectiveBaseUrl,
                        apiKey = effectiveKey,
                        model = settings.voicePolishModel,
                        customPrompt = settings.voicePolishCustomPrompt,
                        allowLocalHttp = settings.voiceAllowLanHttp
                    )
                ).toRuntimeTestResult()
            }
        }

    override fun clearApiKeysOnRestore(clearStt: Boolean, clearPolish: Boolean): Boolean {
        if (!clearStt && !clearPolish) return true
        val sttOk = !clearStt || store.clearSttApiKey()
        val polishOk = !clearPolish || store.clearPolishApiKey()
        return sttOk && polishOk
    }

    private fun VoiceConnectionTestResult.toRuntimeTestResult(): VoiceEndpointTestResult = when (this) {
        is VoiceConnectionTestResult.Success -> VoiceEndpointTestResult.Success(httpStatus, detail)
        is VoiceConnectionTestResult.Failure -> VoiceEndpointTestResult.Failure(errorCode, detail)
    }
}

/**
 * Activity-scoped resumable downloader for PP-OCRv5 handwriting models.
 */
internal class DuoShellHandwritingDownloadCoordinator(
    private val appContext: Context,
    private val scope: CoroutineScope,
    private val workspaceProvider: () -> HandwritingWorkspaceCoordinator
) : DuoImeHandwritingDownloadCapability, AutoCloseable {
    private val _uiState = MutableStateFlow(ModelDownloadUiState())
    override val uiState: StateFlow<ModelDownloadUiState> = _uiState.asStateFlow()

    private val lock = Any()
    private var activeJob: Job? = null

    override fun startDownload() {
        val entry = ModelCatalog.PPOCRV5_HANDWRITING
        val workspace = workspaceProvider()
        synchronized(lock) {
            if (activeJob?.isActive == true || workspace.uiState.value.isBusy) return
            val retiringJob = activeJob
            _uiState.value = ModelDownloadUiState(
                activeModelId = entry.modelId,
                phase = ModelDownloadPhase.DOWNLOADING,
                bytesDownloaded = 0L,
                totalBytes = entry.sizeBytes,
                fraction = 0f,
                feedback = null
            )
            activeJob = scope.launch(Dispatchers.IO) {
                val myJob = currentCoroutineContext().job
                runDownloadAndInstall(myJob, retiringJob)
            }
        }
    }

    override fun cancelDownload() {
        synchronized(lock) {
            activeJob?.cancel()
        }
    }

    override fun close() {
        cancelDownload()
    }

    private suspend fun runDownloadAndInstall(myJob: Job, retiringJob: Job?) {
        val entry = ModelCatalog.PPOCRV5_HANDWRITING
        val workspaceRoot = HandwritingWorkspaceInstaller.workspaceRootDir(appContext)
        val cacheDir = File(workspaceRoot, CACHE_DIR_NAME)
        var keepPartialCache = false
        try {
            retiringJob?.cancelAndJoin()
            workspaceRoot.mkdirs()
            val result = ResumableModelDownloader.downloadCatalogEntry(
                entry = entry,
                destDir = cacheDir,
                licenseConsentAccepted = true,
                preservePartialOnInterrupt = true,
                onProgress = { progress ->
                    updateIfCurrent(myJob) { cur ->
                        cur.copy(
                            bytesDownloaded = progress.bytesDownloaded,
                            totalBytes = progress.totalBytes,
                            fraction = progress.fraction
                        )
                    }
                },
                ioDispatcher = Dispatchers.IO
            )
            keepPartialCache = shouldPreserveHandwritingCache(result)
            handleDownloadResult(cacheDir, result, myJob)
        } catch (_: CancellationException) {
            keepPartialCache = true
            finishIfCurrent(myJob, ModelDownloadFeedback.Cancelled)
        } catch (_: Exception) {
            keepPartialCache = true
            finishIfCurrent(myJob, ModelDownloadFeedback.Failed(ModelDownloadFailureKind.IO_ERROR, "IO_ERROR"))
        } finally {
            if (!keepPartialCache) {
                withContext(NonCancellable + Dispatchers.IO) {
                    if (cacheDir.exists()) runCatching { cacheDir.deleteRecursively() }
                }
            }
            synchronized(lock) {
                if (activeJob === myJob) activeJob = null
            }
        }
    }

    private suspend fun handleDownloadResult(cacheDir: File, result: ModelDownloadResult, myJob: Job) {
        val entry = ModelCatalog.PPOCRV5_HANDWRITING
        when (result) {
            ModelDownloadResult.Cancelled -> finishIfCurrent(myJob, ModelDownloadFeedback.Cancelled)
            is ModelDownloadResult.Failure -> finishIfCurrent(
                myJob,
                ModelDownloadFeedback.Failed(result.reason.toFailureKind(), result.reason.name)
            )
            is ModelDownloadResult.Success -> {
                updateIfCurrent(myJob) { cur -> cur.copy(phase = ModelDownloadPhase.INSTALLING, fraction = 1f) }
                val modelFile = result.files[HandwritingEngineMetadata.MODEL_FILE_NAME]
                    ?: File(cacheDir, HandwritingEngineMetadata.MODEL_FILE_NAME)
                val dictFile = result.files[HandwritingEngineMetadata.DICT_FILE_NAME]
                    ?: File(cacheDir, HandwritingEngineMetadata.DICT_FILE_NAME)
                val installed = workspaceProvider().installDownloadedFiles(
                    modelFile = modelFile,
                    dictFile = dictFile,
                    metadata = HandwritingVersionMetadata(
                        modelId = entry.modelId,
                        version = entry.version,
                        displayName = entry.displayName,
                        licenseId = entry.licenseId
                    )
                )
                val feedback = when (installed) {
                    is HandwritingImportResult.Success -> ModelDownloadFeedback.Installed(entry.displayName)
                    is HandwritingImportResult.Failure -> ModelDownloadFeedback.Failed(
                        kind = ModelDownloadFailureKind.INSTALL_FAILED,
                        detail = installed.reason.name
                    )
                }
                finishIfCurrent(myJob, feedback)
            }
        }
    }

    private fun updateIfCurrent(myJob: Job, transform: (ModelDownloadUiState) -> ModelDownloadUiState) {
        synchronized(lock) {
            if (activeJob === myJob) _uiState.value = transform(_uiState.value)
        }
    }

    private fun finishIfCurrent(myJob: Job, feedback: ModelDownloadFeedback) {
        synchronized(lock) {
            if (activeJob === myJob) {
                _uiState.value = ModelDownloadUiState(phase = ModelDownloadPhase.IDLE, feedback = feedback)
            }
        }
    }

    private companion object {
        const val CACHE_DIR_NAME: String = ".hw_dl_ppocrv5"
    }
}

/**
 * Activity-scoped resumable downloader for offline ASR models (SenseVoice / Paraformer).
 */
internal class DuoShellVoiceDownloadCoordinator(
    private val appContext: Context,
    private val scope: CoroutineScope,
    private val workspaceProvider: () -> VoiceWorkspaceCoordinator
) : DuoImeVoiceDownloadCapability, AutoCloseable {
    private val _uiState = MutableStateFlow(ModelDownloadUiState())
    override val uiState: StateFlow<ModelDownloadUiState> = _uiState.asStateFlow()

    private val lock = Any()
    private var activeJob: Job? = null

    override fun startDownload(modelId: String, licenseConsentAccepted: Boolean) {
        val parsed = runCatching { VoiceDownloadableModelId.valueOf(modelId) }.getOrNull() ?: return
        val entry = VoiceModelHttpsDownloader.catalogEntry(parsed)
        val workspace = workspaceProvider()
        synchronized(lock) {
            if (activeJob?.isActive == true || workspace.uiState.value.isBusy) return
            if (entry.requiresFunAsrLicenseConsent && !licenseConsentAccepted) {
                _uiState.value = ModelDownloadUiState(
                    phase = ModelDownloadPhase.IDLE,
                    feedback = ModelDownloadFeedback.Failed(
                        kind = ModelDownloadFailureKind.CONSENT_REQUIRED,
                        detail = VoiceDownloadFailureReason.CONSENT_REQUIRED.name
                    )
                )
                return
            }
            val retiringJob = activeJob
            _uiState.value = ModelDownloadUiState(
                activeModelId = parsed.name,
                phase = ModelDownloadPhase.DOWNLOADING,
                bytesDownloaded = 0L,
                totalBytes = entry.totalExpectedBytes,
                fraction = 0f,
                feedback = null
            )
            activeJob = scope.launch(Dispatchers.IO) {
                val myJob = currentCoroutineContext().job
                runDownloadAndInstall(parsed, licenseConsentAccepted, myJob, retiringJob)
            }
        }
    }

    override fun cancelDownload() {
        synchronized(lock) {
            activeJob?.cancel()
        }
    }

    override fun close() {
        cancelDownload()
    }

    private suspend fun runDownloadAndInstall(
        modelId: VoiceDownloadableModelId,
        licenseConsentAccepted: Boolean,
        myJob: Job,
        retiringJob: Job?
    ) {
        val entry = VoiceModelHttpsDownloader.catalogEntry(modelId)
        val workspaceParent = VoiceModelInstaller.userModelDir(appContext).parentFile
        var downloadDir: File? = null
        var keepPartialCache = false
        try {
            retiringJob?.cancelAndJoin()
            if (workspaceParent == null) {
                finishIfCurrent(myJob, ModelDownloadFeedback.Failed(ModelDownloadFailureKind.IO_ERROR, "IO_ERROR"))
                return
            }
            workspaceParent.mkdirs()
            val cacheDirName = ".voice_dl_${modelId.name.lowercase()}"
            val stagedDir = File(workspaceParent, cacheDirName).also { downloadDir = it }
            pruneStaleVoiceCaches(workspaceParent, excludeName = cacheDirName)
            val result = VoiceModelHttpsDownloader.downloadModelFiles(
                entry = entry,
                destDir = stagedDir,
                licenseConsentAccepted = licenseConsentAccepted,
                preservePartialOnInterrupt = true,
                onProgress = { progress ->
                    updateIfCurrent(myJob) { cur ->
                        cur.copy(
                            bytesDownloaded = progress.bytesDownloaded,
                            totalBytes = progress.totalBytes,
                            fraction = progress.fraction
                        )
                    }
                },
                ioDispatcher = Dispatchers.IO
            )
            keepPartialCache = shouldPreserveVoiceCache(result)
            handleVoiceOutcome(entry.displayName, result, myJob)
        } catch (_: CancellationException) {
            keepPartialCache = true
            finishIfCurrent(myJob, ModelDownloadFeedback.Cancelled)
        } catch (_: Exception) {
            keepPartialCache = true
            finishIfCurrent(myJob, ModelDownloadFeedback.Failed(ModelDownloadFailureKind.IO_ERROR, "IO_ERROR"))
        } finally {
            if (!keepPartialCache) {
                downloadDir?.let { dir ->
                    withContext(NonCancellable + Dispatchers.IO) {
                        if (dir.exists()) runCatching { dir.deleteRecursively() }
                    }
                }
            }
            synchronized(lock) {
                if (activeJob === myJob) activeJob = null
            }
        }
    }

    private suspend fun handleVoiceOutcome(displayName: String, result: VoiceDownloadResult, myJob: Job) {
        when (result) {
            VoiceDownloadResult.Cancelled -> finishIfCurrent(myJob, ModelDownloadFeedback.Cancelled)
            is VoiceDownloadResult.Failure -> finishIfCurrent(
                myJob,
                ModelDownloadFeedback.Failed(result.reason.toFailureKind(), result.reason.name)
            )
            is VoiceDownloadResult.Success -> {
                updateIfCurrent(myJob) { cur -> cur.copy(phase = ModelDownloadPhase.INSTALLING, fraction = 1f) }
                val installed = workspaceProvider().installDownloadedFiles(
                    modelFile = result.modelFile,
                    tokensFile = result.tokensFile
                )
                val feedback = when (installed) {
                    is VoiceModelImportResult.Success -> ModelDownloadFeedback.Installed(displayName)
                    is VoiceModelImportResult.Failure -> ModelDownloadFeedback.Failed(
                        kind = ModelDownloadFailureKind.INSTALL_FAILED,
                        detail = installed.reason.name
                    )
                }
                finishIfCurrent(myJob, feedback)
            }
        }
    }

    private fun updateIfCurrent(myJob: Job, transform: (ModelDownloadUiState) -> ModelDownloadUiState) {
        synchronized(lock) {
            if (activeJob === myJob) _uiState.value = transform(_uiState.value)
        }
    }

    private fun finishIfCurrent(myJob: Job, feedback: ModelDownloadFeedback) {
        synchronized(lock) {
            if (activeJob === myJob) {
                _uiState.value = ModelDownloadUiState(phase = ModelDownloadPhase.IDLE, feedback = feedback)
            }
        }
    }

    private fun pruneStaleVoiceCaches(parent: File, excludeName: String) {
        val children = parent.listFiles() ?: return
        for (child in children) {
            if (child.isDirectory && child.name.startsWith(".voice_dl_") && child.name != excludeName) {
                runCatching { child.deleteRecursively() }
            }
        }
    }
}

private fun shouldPreserveHandwritingCache(result: ModelDownloadResult): Boolean = when (result) {
    ModelDownloadResult.Cancelled -> true
    is ModelDownloadResult.Success -> false
    is ModelDownloadResult.Failure -> when (result.reason) {
        ModelDownloadFailureReason.NETWORK_ERROR,
        ModelDownloadFailureReason.HTTP_ERROR,
        ModelDownloadFailureReason.TIMEOUT,
        ModelDownloadFailureReason.IO_ERROR -> true
        ModelDownloadFailureReason.CONSENT_REQUIRED,
        ModelDownloadFailureReason.UNSAFE_URL,
        ModelDownloadFailureReason.SIZE_LIMIT_EXCEEDED,
        ModelDownloadFailureReason.SHA256_MISMATCH -> false
    }
}

private fun shouldPreserveVoiceCache(result: VoiceDownloadResult): Boolean = when (result) {
    VoiceDownloadResult.Cancelled -> true
    is VoiceDownloadResult.Success -> false
    is VoiceDownloadResult.Failure -> when (result.reason) {
        VoiceDownloadFailureReason.NETWORK_ERROR,
        VoiceDownloadFailureReason.HTTP_ERROR,
        VoiceDownloadFailureReason.TIMEOUT,
        VoiceDownloadFailureReason.IO_ERROR -> true
        VoiceDownloadFailureReason.CONSENT_REQUIRED,
        VoiceDownloadFailureReason.UNSAFE_URL,
        VoiceDownloadFailureReason.SIZE_LIMIT_EXCEEDED,
        VoiceDownloadFailureReason.SHA256_MISMATCH -> false
    }
}

private fun ModelDownloadFailureReason.toFailureKind(): ModelDownloadFailureKind = when (this) {
    ModelDownloadFailureReason.CONSENT_REQUIRED -> ModelDownloadFailureKind.CONSENT_REQUIRED
    ModelDownloadFailureReason.UNSAFE_URL -> ModelDownloadFailureKind.UNSAFE_URL
    ModelDownloadFailureReason.HTTP_ERROR -> ModelDownloadFailureKind.HTTP_ERROR
    ModelDownloadFailureReason.NETWORK_ERROR -> ModelDownloadFailureKind.NETWORK_ERROR
    ModelDownloadFailureReason.TIMEOUT -> ModelDownloadFailureKind.TIMEOUT
    ModelDownloadFailureReason.SHA256_MISMATCH -> ModelDownloadFailureKind.SHA256_MISMATCH
    ModelDownloadFailureReason.SIZE_LIMIT_EXCEEDED -> ModelDownloadFailureKind.SIZE_LIMIT_EXCEEDED
    ModelDownloadFailureReason.IO_ERROR -> ModelDownloadFailureKind.IO_ERROR
}

private fun VoiceDownloadFailureReason.toFailureKind(): ModelDownloadFailureKind = when (this) {
    VoiceDownloadFailureReason.CONSENT_REQUIRED -> ModelDownloadFailureKind.CONSENT_REQUIRED
    VoiceDownloadFailureReason.UNSAFE_URL -> ModelDownloadFailureKind.UNSAFE_URL
    VoiceDownloadFailureReason.HTTP_ERROR -> ModelDownloadFailureKind.HTTP_ERROR
    VoiceDownloadFailureReason.NETWORK_ERROR -> ModelDownloadFailureKind.NETWORK_ERROR
    VoiceDownloadFailureReason.TIMEOUT -> ModelDownloadFailureKind.TIMEOUT
    VoiceDownloadFailureReason.SHA256_MISMATCH -> ModelDownloadFailureKind.SHA256_MISMATCH
    VoiceDownloadFailureReason.SIZE_LIMIT_EXCEEDED -> ModelDownloadFailureKind.SIZE_LIMIT_EXCEEDED
    VoiceDownloadFailureReason.IO_ERROR -> ModelDownloadFailureKind.IO_ERROR
}
