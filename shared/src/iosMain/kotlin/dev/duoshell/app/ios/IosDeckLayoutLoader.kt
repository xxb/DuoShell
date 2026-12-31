/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package dev.duoshell.app.ios

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import dev.duoshell.app.deck.DeckLayoutConfig
import dev.duoshell.app.platform.DeckAssetTextReader
import kotlin.concurrent.AtomicInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.dataWithContentsOfFile

/**
 * Resolves DuoShell JSON assets from an iOS [NSBundle].
 *
 * XcodeGen's `buildPhase: resources` flattens files like `layouts/default_deck.json` into the
 * bundle root, so lookups check the flattened root name first and fall back to the relative
 * subdirectory path when present.
 */
internal class IosBundleDeckAssetTextReader(
    private val bundle: NSBundle = NSBundle.mainBundle
) : DeckAssetTextReader {
    override fun readText(assetPath: String): String {
        val (dir, baseName, ext) = splitAssetPath(assetPath)
        val resolvedPath = bundle.pathForResource(name = baseName, ofType = ext)
            ?: dir?.let { bundle.pathForResource(name = baseName, ofType = ext, inDirectory = it) }
            ?: error("Missing bundled deck asset: $assetPath")
        val data = NSData.dataWithContentsOfFile(resolvedPath)
            ?: error("Failed reading bundled deck asset: $resolvedPath")
        return nsDataToByteArray(data).decodeToString()
    }
}

internal fun splitAssetPath(assetPath: String): Triple<String?, String, String> {
    val normalized = assetPath.trim().trimStart('/')
    val slashIdx = normalized.lastIndexOf('/')
    val dir = if (slashIdx >= 0) normalized.substring(0, slashIdx).takeIf { it.isNotEmpty() } else null
    val fileName = if (slashIdx >= 0) normalized.substring(slashIdx + 1) else normalized
    val dotIdx = fileName.lastIndexOf('.')
    val baseName = if (dotIdx > 0) fileName.substring(0, dotIdx) else fileName
    val ext = if (dotIdx > 0 && dotIdx < fileName.lastIndex) fileName.substring(dotIdx + 1) else ""
    return Triple(dir, baseName, ext)
}

/**
 * Process-wide cache for the parsed [DeckLayoutConfig] loaded once off the main thread from
 * `default_deck.json` (matching Android's `DeckLayoutConfig.load(...)` single source of truth).
 */
internal object IosDeckLayoutCache {
    private val loadMutex = Mutex()
    private val loaded = AtomicInt(0)
    private val _layout = MutableStateFlow<DeckLayoutConfig?>(null)
    val layout: StateFlow<DeckLayoutConfig?> = _layout.asStateFlow()

    suspend fun ensureLoaded(reader: DeckAssetTextReader = IosBundleDeckAssetTextReader()) {
        if (loaded.value != 0) return
        loadMutex.withLock {
            if (loaded.value != 0) return
            val parsed = withContext(Dispatchers.Default) {
                runCatching { DeckLayoutConfig.load(reader) }.getOrNull()
            }
            if (parsed != null) {
                _layout.value = parsed
                loaded.value = 1
            }
        }
    }
}

@Composable
internal fun rememberIosDeckLayoutConfig(): DeckLayoutConfig? {
    LaunchedEffect(Unit) {
        IosDeckLayoutCache.ensureLoaded()
    }
    val config by IosDeckLayoutCache.layout.collectAsState()
    return config
}
