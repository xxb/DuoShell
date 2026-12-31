/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import dev.duoshell.terminal.PlatformTypeface

enum class KeycapTextAlign {
    CENTER,
    RIGHT
}

/**
 * Zero-allocation cross-platform text measuring and drawing backend for [MultiTouchDeckGrid]
 * keycaps (`android.graphics.Paint` on Android, Skia `Font`/`Paint` on iOS).
 */
interface KeycapTextRenderer {
    val useFallbackPasteEmoji: Boolean

    fun configureFrame(isEinkTheme: Boolean)

    fun measureTextWidth(text: String, textSizePx: Float, bold: Boolean): Float

    fun baselineCenterOffset(textSizePx: Float, bold: Boolean): Float

    @Suppress("LongParameterList")
    fun drawText(
        canvas: ComposeCanvas,
        text: String,
        x: Float,
        baselineY: Float,
        textSizePx: Float,
        colorArgb: Int,
        bold: Boolean,
        align: KeycapTextAlign
    )

    fun close()
}

@Composable
internal expect fun rememberKeycapTextRenderer(typeface: PlatformTypeface?): KeycapTextRenderer
