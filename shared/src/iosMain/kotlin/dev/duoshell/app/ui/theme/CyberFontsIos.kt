/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font as ComposePlatformFont
import dev.duoshell.app.ios.nsDataToByteArray
import dev.duoshell.terminal.PlatformTypeface
import dev.duoshell.terminal.createPlatformTypefaceFromBytes
import dev.duoshell.terminal.defaultMonospaceTypeface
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

private const val BUNDLED_FONT_RESOURCE_NAME = "MapleMono-NF-CN-Regular"
private const val BUNDLED_FONT_RESOURCE_EXT = "ttf"
private const val BUNDLED_FONT_FAMILY_KEY = "maple-mono-nf-cn-regular"

/**
 * Singleton loader for the bundled `Maple Mono NF CN` typeface (SIL OFL 1.1) on iOS.
 *
 * Loads font bytes once on [Dispatchers.Default] and caches both the Skia [PlatformTypeface]
 * (for `:terminal-view`) and the Compose Multiplatform [FontFamily] (for shared UI chrome).
 */
internal object IosCyberFonts {
    private val loadMutex = Mutex()
    private val _fonts = MutableStateFlow<Pair<PlatformTypeface?, FontFamily>>(
        defaultMonospaceTypeface() to FontFamily.Monospace
    )
    val fonts: StateFlow<Pair<PlatformTypeface?, FontFamily>> = _fonts.asStateFlow()

    private val loaded = AtomicInt(0)

    suspend fun ensureLoaded() {
        if (loaded.value != 0) return
        loadMutex.withLock {
            if (loaded.value != 0) return
            val resolved = withContext(Dispatchers.Default) {
                loadBundledMapleMonoOrNull()
            }
            if (resolved != null) {
                _fonts.value = resolved
            }
            loaded.value = 1
        }
    }

    private fun loadBundledMapleMonoOrNull(): Pair<PlatformTypeface?, FontFamily>? {
        val bundle = NSBundle.mainBundle
        val path = bundle.pathForResource(
            name = BUNDLED_FONT_RESOURCE_NAME,
            ofType = BUNDLED_FONT_RESOURCE_EXT
        ) ?: bundle.pathForResource(
            name = BUNDLED_FONT_RESOURCE_NAME,
            ofType = BUNDLED_FONT_RESOURCE_EXT,
            inDirectory = "fonts"
        )
        return path
            ?.let { NSData.dataWithContentsOfFile(it) }
            ?.let(::nsDataToByteArray)
            ?.takeIf { it.isNotEmpty() }
            ?.let { bytes ->
                val platformTypeface = createPlatformTypefaceFromBytes(bytes, BUNDLED_FONT_FAMILY_KEY)
                    ?: defaultMonospaceTypeface()
                val fontFamily = runCatching {
                    FontFamily(
                        ComposePlatformFont(
                            identity = BUNDLED_FONT_RESOURCE_NAME,
                            data = bytes,
                            weight = FontWeight.Normal,
                            style = FontStyle.Normal
                        )
                    )
                }.getOrDefault(FontFamily.Monospace)
                platformTypeface to fontFamily
            }
    }
}

@Composable
internal actual fun rememberLoadedCyberMonoFonts(): Pair<PlatformTypeface?, FontFamily> {
    LaunchedEffect(Unit) {
        IosCyberFonts.ensureLoaded()
    }
    val fonts by IosCyberFonts.fonts.collectAsState()
    return fonts
}
