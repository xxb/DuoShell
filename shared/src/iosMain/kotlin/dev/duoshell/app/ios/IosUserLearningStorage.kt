/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package dev.duoshell.app.ios

import dev.duoime.engine.handwriting.IosVisionHandwritingRecognizer
import dev.duoime.engine.lite.LiteBundledResources
import dev.duoime.engine.lite.UserLearningStorage
import dev.duoime.engine.lite.UserLearningStore
import dev.duoshell.app.platform.SharedLock
import dev.duoshell.app.platform.sharedSynchronized
import kotlin.concurrent.Volatile
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSError
import platform.Foundation.NSFileManager
import platform.Foundation.NSLibraryDirectory
import platform.Foundation.NSLog
import platform.Foundation.NSString
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUserDomainMask
import platform.Foundation.stringWithContentsOfFile
import platform.Foundation.writeToFile

/**
 * Atomic file-backed [UserLearningStorage] storing DuoIME learned phrases inside iOS
 * `NSApplicationSupportDirectory/DuoShell/duoime-user-learning.json` (falling back through
 * durable `NSLibraryDirectory` / `NSDocumentDirectory` before non-durable temporary storage,
 * with an injectable [baseDirectoryPath] for deterministic `iosTest` isolation).
 */
class IosFileUserLearningStorage(
    baseDirectoryPath: String? = null,
    fileName: String = DEFAULT_LEARNING_FILE_NAME
) : UserLearningStorage {
    private val ioLock = SharedLock()
    private val directoryPath: String
    internal val filePath: String
    val isDurableDirectory: Boolean

    @Volatile
    var lastWriteSucceeded: Boolean = true
        private set

    init {
        val safeName = sanitizeFileName(fileName)
        val explicit = baseDirectoryPath?.trim()?.takeIf { it.isNotEmpty() }
        val (resolvedDir, durable) = if (explicit != null) {
            explicit to true
        } else {
            resolveDurableDuoShellDir()
        }
        directoryPath = resolvedDir.trimEnd('/')
        filePath = "$directoryPath/$safeName"
        isDurableDirectory = durable
    }

    override fun readPayload(): String? = sharedSynchronized(ioLock) {
        val fileManager = NSFileManager.defaultManager
        if (!fileManager.fileExistsAtPath(filePath)) {
            return@sharedSynchronized null
        }
        memScoped {
            val errPtr = alloc<ObjCObjectVar<NSError?>>()
            val text = NSString.stringWithContentsOfFile(
                path = filePath,
                encoding = NSUTF8StringEncoding,
                error = errPtr.ptr
            )
            if (errPtr.value != null) null else text
        }
    }

    override fun writePayload(payload: String) {
        sharedSynchronized(ioLock) {
            val fileManager = NSFileManager.defaultManager
            memScoped {
                val dirErrPtr = alloc<ObjCObjectVar<NSError?>>()
                if (!fileManager.fileExistsAtPath(directoryPath)) {
                    val created = fileManager.createDirectoryAtPath(
                        path = directoryPath,
                        withIntermediateDirectories = true,
                        attributes = null,
                        error = dirErrPtr.ptr
                    )
                    if (!created || dirErrPtr.value != null) {
                        lastWriteSucceeded = false
                        NSLog(
                            "DuoShell: failed creating learning directory at %@: %@",
                            directoryPath,
                            dirErrPtr.value?.localizedDescription ?: "unknown"
                        )
                        return@memScoped
                    }
                }
                val data = byteArrayToNSData(payload.encodeToByteArray())
                val wrote = data.writeToFile(filePath, atomically = true)
                lastWriteSucceeded = wrote
                if (!wrote) {
                    NSLog("DuoShell: failed atomic write to learning storage at %@", filePath)
                }
            }
        }
    }

    companion object {
        const val DEFAULT_LEARNING_FILE_NAME: String = "duoime-user-learning.json"

        private fun sanitizeFileName(raw: String): String {
            val trimmed = raw.trim()
            require(
                trimmed.isNotEmpty() &&
                    '/' !in trimmed &&
                    '\\' !in trimmed &&
                    ".." !in trimmed
            ) {
                "Invalid learning storage filename: '$raw'"
            }
            return trimmed
        }

        private fun resolveDurableDuoShellDir(): Pair<String, Boolean> {
            val durableCandidates = listOf(
                NSApplicationSupportDirectory,
                NSLibraryDirectory,
                NSDocumentDirectory
            )
            for (dir in durableCandidates) {
                val resolved = memScoped {
                    val errPtr = alloc<ObjCObjectVar<NSError?>>()
                    NSFileManager.defaultManager.URLForDirectory(
                        directory = dir,
                        inDomain = NSUserDomainMask,
                        appropriateForURL = null,
                        create = true,
                        error = errPtr.ptr
                    )?.path
                }
                if (!resolved.isNullOrBlank()) {
                    return "${resolved.trimEnd('/')}/DuoShell" to true
                }
            }
            return "${NSTemporaryDirectory().trimEnd('/')}/DuoShell" to false
        }
    }
}

/**
 * Process-wide singleton [UserLearningStore] backed by [IosFileUserLearningStorage] with a serial
 * background coalescing save scheduler so rapid Pinyin commits never block the IME actor thread
 * and all open iPadOS Stage Manager windows share learned phrases cleanly.
 */
internal object SharedIosUserLearningStore {
    private val saveScope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))

    val storage: IosFileUserLearningStorage by lazy { IosFileUserLearningStorage() }

    val store: UserLearningStore by lazy {
        UserLearningStore(
            storage = storage,
            asyncSaveScheduler = { saveTask ->
                saveScope.launch { saveTask() }
            }
        )
    }
}

/**
 * Creates a DuoShell-configured [IosVisionHandwritingRecognizer] wired to DuoIME's bundled
 * Simplified-to-Traditional converter for Traditional handwriting output.
 */
internal fun createIosVisionHandwritingRecognizer(): IosVisionHandwritingRecognizer {
    val converter = LiteBundledResources.defaultBundle().chineseConverter
    return IosVisionHandwritingRecognizer(
        s2tTransform = converter::toTraditional
    )
}

/**
 * Swift-callable status helper verifying that `IosVisionHandwritingRecognizer` and `Vision.framework`
 * link and initialize cleanly inside `DuoShellShared.framework`, returning its initial status name.
 */
fun iosHandwritingEngineStatusName(): String {
    val recognizer = createIosVisionHandwritingRecognizer()
    return try {
        recognizer.status.name
    } finally {
        recognizer.close()
    }
}

/**
 * Swift-callable status helper reporting the live durability and write health of DuoShell's
 * iOS persistent user learning storage for the Settings sheet.
 */
fun iosLearningStorageStatusLabel(): String {
    val storage = SharedIosUserLearningStore.storage
    return when {
        !storage.isDurableDirectory -> "Session Only"
        !storage.lastWriteSucceeded -> "Write Error"
        else -> "Persistent"
    }
}
