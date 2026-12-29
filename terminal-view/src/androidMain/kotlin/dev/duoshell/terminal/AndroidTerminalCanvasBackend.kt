/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.terminal

import android.graphics.Canvas as NativeCanvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import androidx.compose.ui.graphics.nativeCanvas

/**
 * Android `Canvas`/`Paint`/`Path`/`RectF` implementation of [ScopedTerminalCanvasBackend].
 * Pre-allocates all paints and scratch geometry objects for zero per-frame allocations.
 */
@Suppress("LongParameterList", "TooManyFunctions")
internal class AndroidTerminalCanvasBackend(
    private val baseTypeface: Typeface,
    private val boldTypeface: Typeface = Typeface.create(baseTypeface, Typeface.BOLD)
) : ScopedTerminalCanvasBackend {
    override val charBuf: CharArray = CharArray(2)

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = baseTypeface
    }
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val scratchRect = RectF()
    private val scratchPath = Path()
    private val canvasSlot = ActiveCanvasSlot<NativeCanvas>()

    inline fun withCanvas(canvas: NativeCanvas, block: (AndroidTerminalCanvasBackend) -> Unit) {
        canvasSlot.withValue(canvas) {
            block(this)
        }
    }

    override fun drawOnComposeCanvas(canvas: ComposeCanvas, block: (TerminalCanvasBackend) -> Unit) {
        withCanvas(canvas.nativeCanvas, block)
    }

    override fun close() = Unit

    private fun requireCanvas(): NativeCanvas = canvasSlot.require()

    private fun applyColorAndOptionalAlpha(paint: Paint, colorArgb: Int, alphaOverride: Int) {
        paint.color = resolveEffectiveColorArgb(colorArgb, alphaOverride)
    }

    override fun save() {
        requireCanvas().save()
    }

    override fun restore() {
        requireCanvas().restore()
    }

    override fun clipRect(left: Float, top: Float, right: Float, bottom: Float) {
        requireCanvas().clipRect(left, top, right, bottom)
    }

    override fun clipRoundRect(left: Float, top: Float, right: Float, bottom: Float, rx: Float, ry: Float) {
        scratchRect.set(left, top, right, bottom)
        scratchPath.rewind()
        scratchPath.addRoundRect(scratchRect, rx, ry, Path.Direction.CW)
        requireCanvas().clipPath(scratchPath)
    }

    override fun fillRect(left: Float, top: Float, right: Float, bottom: Float, colorArgb: Int, alphaOverride: Int) {
        applyColorAndOptionalAlpha(bgPaint, colorArgb, alphaOverride)
        requireCanvas().drawRect(left, top, right, bottom, bgPaint)
    }

    override fun strokeRect(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        colorArgb: Int,
        strokeWidthPx: Float,
        alphaOverride: Int
    ) {
        applyColorAndOptionalAlpha(strokePaint, colorArgb, alphaOverride)
        strokePaint.strokeWidth = strokeWidthPx
        requireCanvas().drawRect(left, top, right, bottom, strokePaint)
    }

    override fun fillRoundRect(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        rx: Float,
        ry: Float,
        colorArgb: Int,
        alphaOverride: Int
    ) {
        applyColorAndOptionalAlpha(bgPaint, colorArgb, alphaOverride)
        scratchRect.set(left, top, right, bottom)
        requireCanvas().drawRoundRect(scratchRect, rx, ry, bgPaint)
    }

    override fun strokeRoundRect(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        rx: Float,
        ry: Float,
        colorArgb: Int,
        strokeWidthPx: Float,
        alphaOverride: Int
    ) {
        applyColorAndOptionalAlpha(strokePaint, colorArgb, alphaOverride)
        strokePaint.strokeWidth = strokeWidthPx
        scratchRect.set(left, top, right, bottom)
        requireCanvas().drawRoundRect(scratchRect, rx, ry, strokePaint)
    }

    override fun fillAndStrokePolygon(
        originX: Float,
        originY: Float,
        scale: Float,
        offsetsXY: FloatArray,
        fillColorArgb: Int,
        strokeColorArgb: Int,
        strokeWidthPx: Float
    ) {
        if (offsetsXY.size < 4) return
        scratchPath.rewind()
        scratchPath.moveTo(originX + offsetsXY[0] * scale, originY + offsetsXY[1] * scale)
        var i = 2
        while (i + 1 < offsetsXY.size) {
            scratchPath.lineTo(originX + offsetsXY[i] * scale, originY + offsetsXY[i + 1] * scale)
            i += 2
        }
        scratchPath.close()
        val canvas = requireCanvas()
        bgPaint.color = fillColorArgb
        canvas.drawPath(scratchPath, bgPaint)
        strokePaint.color = strokeColorArgb
        strokePaint.strokeWidth = strokeWidthPx
        canvas.drawPath(scratchPath, strokePaint)
    }

    private fun clearGlyphOverrides() {
        if (textPaint.typeface !== baseTypeface) {
            textPaint.typeface = baseTypeface
        }
        textPaint.isFakeBoldText = false
        textPaint.textSkewX = 0f
        textPaint.textScaleX = 1f
        textPaint.style = Paint.Style.FILL
        textPaint.strokeWidth = 0f
    }

    override fun resetBaseTextStyle(textSizePx: Float, isMonochrome: Boolean) {
        clearGlyphOverrides()
        textPaint.textSize = textSizePx
        textPaint.isSubpixelText = !isMonochrome
        textPaint.hinting = if (isMonochrome) Paint.HINTING_ON else Paint.HINTING_OFF
    }

    override fun setTextSize(textSizePx: Float) {
        textPaint.textSize = textSizePx
    }

    override fun fontMetrics(textSizePx: Float, isMonochrome: Boolean): TerminalFontMetrics {
        resetBaseTextStyle(textSizePx, isMonochrome)
        val fm = textPaint.fontMetrics
        return TerminalFontMetrics(ascent = fm.ascent, descent = fm.descent, leading = fm.leading)
    }

    override fun measureMonospaceAdvance(textSizePx: Float): Float {
        clearGlyphOverrides()
        textPaint.textSize = textSizePx
        return textPaint.measureText("M")
    }

    override fun measureText(text: String, textSizePx: Float, fakeBold: Boolean): Float {
        clearGlyphOverrides()
        textPaint.textSize = textSizePx
        textPaint.isFakeBoldText = fakeBold
        return textPaint.measureText(text)
    }

    override fun measureChars(count: Int): Float = textPaint.measureText(charBuf, 0, count)

    override fun configureGlyphStyle(
        colorArgb: Int,
        useBoldTypeface: Boolean,
        useFakeBold: Boolean,
        skewX: Float,
        useFillAndStroke: Boolean,
        strokeWidthPx: Float
    ) {
        textPaint.color = colorArgb
        val desiredTypeface = if (useBoldTypeface) boldTypeface else baseTypeface
        if (textPaint.typeface !== desiredTypeface) {
            textPaint.typeface = desiredTypeface
        }
        textPaint.isFakeBoldText = useFakeBold
        textPaint.textSkewX = skewX
        if (useFillAndStroke) {
            textPaint.style = Paint.Style.FILL_AND_STROKE
            textPaint.strokeWidth = strokeWidthPx
        } else {
            textPaint.style = Paint.Style.FILL
            textPaint.strokeWidth = 0f
        }
    }

    override fun drawChars(count: Int, x: Float, baselineY: Float, scaleX: Float) {
        val canvas = requireCanvas()
        if (scaleX != 1f) {
            textPaint.textScaleX = scaleX
            canvas.drawText(charBuf, 0, count, x, baselineY, textPaint)
            textPaint.textScaleX = 1f
        } else {
            canvas.drawText(charBuf, 0, count, x, baselineY, textPaint)
        }
    }

    override fun drawText(
        text: String,
        x: Float,
        baselineY: Float,
        textSizePx: Float,
        colorArgb: Int,
        fakeBold: Boolean
    ) {
        clearGlyphOverrides()
        textPaint.textSize = textSizePx
        textPaint.isFakeBoldText = fakeBold
        textPaint.color = colorArgb
        requireCanvas().drawText(text, x, baselineY, textPaint)
    }
}

/**
 * Android `View`-backed implementation of [TerminalHostViewBridge].
 */
internal class AndroidViewHostBridge(
    private val view: View
) : TerminalHostViewBridge {
    override fun performLongPressHaptic() {
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    override fun requestDisplayRefresh() {
        view.invalidate()
    }
}
