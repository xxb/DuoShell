/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.theme

import android.content.Context
import android.graphics.Typeface
import androidx.compose.material3.Typography
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.AndroidFont
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Singleton loader for the bundled `Maple Mono NF CN` typeface (SIL OFL 1.1).
 *
 * - Provides exact 2:1 CJK/ASCII monospace geometry (`WcWidth` aligned), crisp coding glyphs
 *   (`0`, `1`, `l`, `I`, `@`, `~`, `/`), Nerd Font symbols, and full Simplified/Traditional Hanzi.
 * - Loads asynchronously once on [Dispatchers.IO] and shares a single [Typeface] instance across
 *   the terminal Canvas, multi-touch keycap Canvas, and Compose [Typography].
 */
object CyberFonts {
    const val BUNDLED_FONT_ASSET_PATH = "fonts/MapleMono-NF-CN-Regular.ttf"
    const val BUNDLED_FONT_LICENSE_ASSET_PATH = "fonts/OFL-MapleMono.txt"

    private val loadMutex = Mutex()

    @Volatile
    private var loadedSuccessfully = false

    private val _monoTypeface = MutableStateFlow<Typeface?>(Typeface.MONOSPACE)
    val monoTypeface: StateFlow<Typeface?> = _monoTypeface.asStateFlow()

    suspend fun ensureLoaded(context: Context) {
        if (loadedSuccessfully) return
        val appContext = context.applicationContext ?: context
        loadMutex.withLock {
            if (loadedSuccessfully) return
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    Typeface.createFromAsset(appContext.assets, BUNDLED_FONT_ASSET_PATH)
                }.onFailure { err ->
                    if (err is CancellationException) throw err
                }.getOrNull()
            }
            if (loaded != null) {
                _monoTypeface.value = loaded
                loadedSuccessfully = true
            }
        }
    }

    fun toComposeFontFamily(typeface: Typeface?): FontFamily =
        if (typeface == null || typeface === Typeface.MONOSPACE) {
            FontFamily.Monospace
        } else {
            FontFamily(PreloadedTypefaceFont(typeface))
        }
}

val LocalCyberMonoTypeface = staticCompositionLocalOf<Typeface?> { Typeface.MONOSPACE }
val LocalCyberMonoFont = staticCompositionLocalOf<FontFamily> { FontFamily.Monospace }

@OptIn(ExperimentalTextApi::class)
private class PreloadedTypefaceFont(
    private val nativeTypeface: Typeface,
    override val weight: FontWeight = FontWeight.Normal,
    override val style: FontStyle = FontStyle.Normal
) : AndroidFont(
    loadingStrategy = FontLoadingStrategy.Blocking,
    typefaceLoader = Loader,
    variationSettings = FontVariation.Settings()
) {
    private object Loader : TypefaceLoader {
        override fun loadBlocking(context: Context, font: AndroidFont): Typeface? =
            (font as? PreloadedTypefaceFont)?.nativeTypeface

        override suspend fun awaitLoad(context: Context, font: AndroidFont): Typeface =
            (font as? PreloadedTypefaceFont)?.nativeTypeface ?: Typeface.MONOSPACE
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PreloadedTypefaceFont) return false
        return nativeTypeface == other.nativeTypeface &&
            weight == other.weight &&
            style == other.style
    }

    override fun hashCode(): Int {
        var result = nativeTypeface.hashCode()
        result = 31 * result + weight.hashCode()
        result = 31 * result + style.hashCode()
        return result
    }
}

private val BaselineTypography = Typography()

internal fun buildCyberdeckTypography(fontFamily: FontFamily): Typography = Typography(
    displayLarge = BaselineTypography.displayLarge.copy(fontFamily = fontFamily),
    displayMedium = BaselineTypography.displayMedium.copy(fontFamily = fontFamily),
    displaySmall = BaselineTypography.displaySmall.copy(fontFamily = fontFamily),
    headlineLarge = BaselineTypography.headlineLarge.copy(fontFamily = fontFamily),
    headlineMedium = BaselineTypography.headlineMedium.copy(fontFamily = fontFamily),
    headlineSmall = BaselineTypography.headlineSmall.copy(fontFamily = fontFamily),
    titleLarge = BaselineTypography.titleLarge.copy(fontFamily = fontFamily),
    titleMedium = BaselineTypography.titleMedium.copy(fontFamily = fontFamily),
    titleSmall = BaselineTypography.titleSmall.copy(fontFamily = fontFamily),
    bodyLarge = BaselineTypography.bodyLarge.copy(fontFamily = fontFamily),
    bodyMedium = BaselineTypography.bodyMedium.copy(fontFamily = fontFamily),
    bodySmall = BaselineTypography.bodySmall.copy(fontFamily = fontFamily),
    labelLarge = BaselineTypography.labelLarge.copy(fontFamily = fontFamily),
    labelMedium = BaselineTypography.labelMedium.copy(fontFamily = fontFamily),
    labelSmall = BaselineTypography.labelSmall.copy(fontFamily = fontFamily)
)
