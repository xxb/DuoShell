/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import androidx.compose.ui.graphics.nativeCanvas
import dev.duoshell.terminal.PlatformTypeface

private class AndroidKeycapTextRenderer(typeface: PlatformTypeface?) : KeycapTextRenderer {
    private val resolvedTypeface: Typeface = typeface ?: Typeface.MONOSPACE
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = resolvedTypeface
    }

    override val useFallbackPasteEmoji: Boolean = resolvedTypeface === Typeface.MONOSPACE

    override fun configureFrame(isEinkTheme: Boolean) {
        paint.isSubpixelText = !isEinkTheme
    }

    override fun measureTextWidth(text: String, textSizePx: Float, bold: Boolean): Float {
        paint.textSize = textSizePx
        paint.isFakeBoldText = bold
        return paint.measureText(text)
    }

    override fun baselineCenterOffset(textSizePx: Float, bold: Boolean): Float {
        paint.textSize = textSizePx
        paint.isFakeBoldText = bold
        return (paint.descent() + paint.ascent()) * 0.5f
    }

    @Suppress("LongParameterList")
    override fun drawText(
        canvas: ComposeCanvas,
        text: String,
        x: Float,
        baselineY: Float,
        textSizePx: Float,
        colorArgb: Int,
        bold: Boolean,
        align: KeycapTextAlign
    ) {
        paint.textSize = textSizePx
        paint.isFakeBoldText = bold
        paint.color = colorArgb
        paint.textAlign = when (align) {
            KeycapTextAlign.CENTER -> Paint.Align.CENTER
            KeycapTextAlign.RIGHT -> Paint.Align.RIGHT
        }
        canvas.nativeCanvas.drawText(text, x, baselineY, paint)
    }

    override fun close() = Unit
}

@Composable
internal actual fun rememberKeycapTextRenderer(typeface: PlatformTypeface?): KeycapTextRenderer =
    remember(typeface) { AndroidKeycapTextRenderer(typeface) }
