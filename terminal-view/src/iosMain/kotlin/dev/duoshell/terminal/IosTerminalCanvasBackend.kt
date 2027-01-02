/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.terminal

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import androidx.compose.ui.graphics.nativeCanvas
import kotlin.concurrent.AtomicInt
import kotlinx.coroutines.flow.StateFlow
import org.jetbrains.skia.Canvas as SkiaCanvas
import org.jetbrains.skia.Data as SkiaData
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontEdging
import org.jetbrains.skia.FontHinting
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.Path
import org.jetbrains.skia.RRect
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Typeface as SkiaTypeface
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationState
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.UIKit.UIImpactFeedbackGenerator
import platform.UIKit.UIImpactFeedbackStyle

private const val MAX_FALLBACK_CP_CACHE_ENTRIES = 2048
private const val DEFAULT_TEXT_SIZE_PX = 16f
private const val DEFAULT_IOS_MONOSPACE_FAMILY_KEY = "ios-monospace-default"

/**
 * Apple/iOS [PlatformTypeface] wrapping a lazily-resolved Skia regular/bold [SkiaTypeface] pair
 * with value-based equality so `@Immutable` configs skip redundant recompositions cleanly.
 */
actual class PlatformTypeface internal constructor(
    internal val skiaTypeface: SkiaTypeface?,
    internal val boldSkiaTypeface: SkiaTypeface?,
    private val familyKey: String
) {
    /**
     * Returns the borrowed Skia [SkiaTypeface] (do NOT call `close()` on the returned handle;
     * lifetime is owned by [PlatformTypeface]).
     */
    fun resolveSkiaTypeface(bold: Boolean = false): SkiaTypeface? =
        if (bold) boldSkiaTypeface ?: skiaTypeface else skiaTypeface

    val isDefaultMonospaceFallback: Boolean
        get() = familyKey == DEFAULT_IOS_MONOSPACE_FAMILY_KEY

    override fun equals(other: Any?): Boolean =
        this === other || (other is PlatformTypeface && familyKey == other.familyKey)

    override fun hashCode(): Int = familyKey.hashCode()

    override fun toString(): String = "PlatformTypeface($familyKey)"
}

private val defaultIosMonospaceTypeface: PlatformTypeface by lazy {
    val mgr = FontMgr.default
    val regular = mgr.matchFamilyStyle("Menlo", FontStyle.NORMAL)
        ?: mgr.matchFamilyStyle("Courier New", FontStyle.NORMAL)
        ?: mgr.matchFamilyStyle("Courier", FontStyle.NORMAL)
        ?: mgr.legacyMakeTypeface("", FontStyle.NORMAL)
    val bold = mgr.matchFamilyStyle("Menlo", FontStyle.BOLD)
        ?: mgr.matchFamilyStyle("Courier New", FontStyle.BOLD)
        ?: mgr.matchFamilyStyle("Courier", FontStyle.BOLD)
        ?: mgr.legacyMakeTypeface("", FontStyle.BOLD)
        ?: regular
    PlatformTypeface(
        skiaTypeface = regular,
        boldSkiaTypeface = bold,
        familyKey = DEFAULT_IOS_MONOSPACE_FAMILY_KEY
    )
}

actual fun defaultMonospaceTypeface(): PlatformTypeface = defaultIosMonospaceTypeface

actual fun createPlatformTypefaceFromBytes(bytes: ByteArray, familyKey: String): PlatformTypeface? =
    bytes.takeIf { it.isNotEmpty() }?.let { rawBytes ->
        runCatching {
            val data = SkiaData.makeFromBytes(rawBytes)
            try {
                FontMgr.default.makeFromData(data)
            } finally {
                data.close()
            }
        }.getOrNull()?.let { typeface ->
            PlatformTypeface(
                skiaTypeface = typeface,
                boldSkiaTypeface = typeface,
                familyKey = familyKey
            )
        }
    }

private class FallbackFontEntry(
    val typeface: SkiaTypeface,
    val font: Font
)

/**
 * Skia/Skiko implementation of [ScopedTerminalCanvasBackend] for Apple/iOS Compose Multiplatform.
 *
 * Pre-allocates all native Skia [Paint], [Path], and [Font] handles once at construction for zero
 * per-frame native heap allocations, caches system fallback [Font]/[SkiaTypeface] pairs for CJK,
 * Kana/Hangul, and supplementary emoji glyphs not covered by Menlo/Courier, guards every entry
 * point against post-[close] invocation, and releases all native handles deterministically in
 * [close] when disposed.
 */
@Suppress("LongParameterList", "TooManyFunctions")
internal class IosTerminalCanvasBackend(
    baseTypeface: PlatformTypeface = defaultMonospaceTypeface()
) : ScopedTerminalCanvasBackend {
    override val charBuf: CharArray = CharArray(2)
    private val singleGlyphBuf: ShortArray = ShortArray(1)

    private val fillPaint = Paint().apply {
        isAntiAlias = true
        mode = PaintMode.FILL
    }
    private val strokePaint = Paint().apply {
        isAntiAlias = true
        mode = PaintMode.STROKE
    }
    private val textPaint = Paint().apply {
        isAntiAlias = true
        mode = PaintMode.FILL
    }
    private val scratchPath = Path()
    private val regularFont = createConfiguredFont(baseTypeface.skiaTypeface)
    private val boldFont = createConfiguredFont(baseTypeface.boldSkiaTypeface ?: baseTypeface.skiaTypeface)
    private val fallbackByTypefaceKey = HashMap<Long, FallbackFontEntry>()
    private val fallbackFontByCpKey = HashMap<Long, Font>()

    private var currentTextSizePx: Float = DEFAULT_TEXT_SIZE_PX
    private var currentIsMonochrome: Boolean = false
    private var currentUseBold: Boolean = false
    private var currentFakeBold: Boolean = false
    private var currentSkewX: Float = 0f

    private val canvasSlot = ActiveCanvasSlot<SkiaCanvas>()
    private val closed = AtomicInt(0)

    override fun drawOnComposeCanvas(canvas: ComposeCanvas, block: (TerminalCanvasBackend) -> Unit) {
        if (closed.value != 0) return
        canvasSlot.withValue(canvas.nativeCanvas) {
            block(this)
        }
    }

    override fun close() {
        if (closed.compareAndSet(0, 1)) {
            fillPaint.close()
            strokePaint.close()
            textPaint.close()
            scratchPath.close()
            regularFont.close()
            boldFont.close()
            for (entry in fallbackByTypefaceKey.values) {
                entry.font.close()
                entry.typeface.close()
            }
            fallbackByTypefaceKey.clear()
            fallbackFontByCpKey.clear()
        }
    }

    private fun createConfiguredFont(typeface: SkiaTypeface?): Font = Font(typeface).apply {
        size = DEFAULT_TEXT_SIZE_PX
        isSubpixel = true
        hinting = FontHinting.NONE
        edging = FontEdging.ANTI_ALIAS
    }

    private fun requireCanvas(): SkiaCanvas = canvasSlot.require()

    private fun applyColorAndOptionalAlpha(paint: Paint, colorArgb: Int, alphaOverride: Int) {
        paint.color = resolveEffectiveColorArgb(colorArgb, alphaOverride)
    }

    override fun save() {
        if (closed.value != 0) return
        requireCanvas().save()
    }

    override fun restore() {
        if (closed.value != 0) return
        requireCanvas().restore()
    }

    override fun clipRect(left: Float, top: Float, right: Float, bottom: Float) {
        if (closed.value != 0) return
        requireCanvas().clipRect(Rect.makeLTRB(left, top, right, bottom))
    }

    override fun clipRoundRect(left: Float, top: Float, right: Float, bottom: Float, rx: Float, ry: Float) {
        if (closed.value != 0) return
        requireCanvas().clipRRect(RRect.makeLTRB(left, top, right, bottom, rx, ry), antiAlias = true)
    }

    override fun fillRect(left: Float, top: Float, right: Float, bottom: Float, colorArgb: Int, alphaOverride: Int) {
        if (closed.value != 0) return
        applyColorAndOptionalAlpha(fillPaint, colorArgb, alphaOverride)
        requireCanvas().drawRect(Rect.makeLTRB(left, top, right, bottom), fillPaint)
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
        if (closed.value != 0) return
        applyColorAndOptionalAlpha(strokePaint, colorArgb, alphaOverride)
        strokePaint.strokeWidth = strokeWidthPx
        requireCanvas().drawRect(Rect.makeLTRB(left, top, right, bottom), strokePaint)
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
        if (closed.value != 0) return
        applyColorAndOptionalAlpha(fillPaint, colorArgb, alphaOverride)
        requireCanvas().drawRRect(RRect.makeLTRB(left, top, right, bottom, rx, ry), fillPaint)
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
        if (closed.value != 0) return
        applyColorAndOptionalAlpha(strokePaint, colorArgb, alphaOverride)
        strokePaint.strokeWidth = strokeWidthPx
        requireCanvas().drawRRect(RRect.makeLTRB(left, top, right, bottom, rx, ry), strokePaint)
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
        if (closed.value != 0 || offsetsXY.size < 4) return
        scratchPath.reset()
        scratchPath.moveTo(originX + offsetsXY[0] * scale, originY + offsetsXY[1] * scale)
        var i = 2
        while (i + 1 < offsetsXY.size) {
            scratchPath.lineTo(originX + offsetsXY[i] * scale, originY + offsetsXY[i + 1] * scale)
            i += 2
        }
        scratchPath.closePath()
        val canvas = requireCanvas()
        fillPaint.color = fillColorArgb
        canvas.drawPath(scratchPath, fillPaint)
        strokePaint.color = strokeColorArgb
        strokePaint.strokeWidth = strokeWidthPx
        canvas.drawPath(scratchPath, strokePaint)
    }

    private fun clearGlyphOverrides() {
        currentUseBold = false
        currentFakeBold = false
        currentSkewX = 0f
        textPaint.mode = PaintMode.FILL
        textPaint.strokeWidth = 0f
    }

    private fun applyStyleToFont(
        font: Font,
        sizePx: Float = currentTextSizePx,
        isMonochrome: Boolean = currentIsMonochrome,
        fakeBold: Boolean = currentFakeBold,
        skewX: Float = currentSkewX,
        scaleX: Float = 1f
    ) {
        font.size = sizePx
        font.isSubpixel = !isMonochrome
        font.hinting = if (isMonochrome) FontHinting.FULL else FontHinting.NONE
        font.edging = if (isMonochrome) FontEdging.ALIAS else FontEdging.ANTI_ALIAS
        font.isEmboldened = fakeBold
        font.skewX = skewX
        font.scaleX = scaleX
    }

    private fun resolveFontForCodePoint(codePoint: Int, useBold: Boolean): Font {
        val primary = if (useBold) boldFont else regularFont
        return if (primary.getUTF32Glyph(codePoint) != 0.toShort()) {
            primary
        } else {
            val cpKey = ((if (useBold) 1L else 0L) shl 32) or (codePoint.toLong() and 0xFFFF_FFFFL)
            fallbackFontByCpKey[cpKey] ?: resolveAndCacheFallbackFont(primary, codePoint, useBold, cpKey)
        }
    }

    private fun resolveAndCacheFallbackFont(primary: Font, codePoint: Int, useBold: Boolean, cpKey: Long): Font {
        val style = if (useBold) FontStyle.BOLD else FontStyle.NORMAL
        val matched = FontMgr.default.matchFamilyStyleCharacter(null, style, null, codePoint)
        val resolved = if (matched == null) {
            primary
        } else {
            val tfKey = ((if (useBold) 1L else 0L) shl 32) or (matched.uniqueId.toLong() and 0xFFFF_FFFFL)
            val existing = fallbackByTypefaceKey[tfKey]
            if (existing != null) {
                matched.close()
                existing.font
            } else {
                val created = createConfiguredFont(matched)
                fallbackByTypefaceKey[tfKey] = FallbackFontEntry(matched, created)
                created
            }
        }
        if (fallbackFontByCpKey.size >= MAX_FALLBACK_CP_CACHE_ENTRIES) {
            fallbackFontByCpKey.clear()
        }
        fallbackFontByCpKey[cpKey] = resolved
        return resolved
    }

    internal fun hasGlyphCoverage(codePoint: Int, useBold: Boolean = false): Boolean {
        if (closed.value != 0) return false
        return resolveFontForCodePoint(codePoint, useBold).getUTF32Glyph(codePoint) != 0.toShort()
    }

    private fun decodeCharBufCodePoint(count: Int): Int = when {
        count <= 0 -> ' '.code
        count >= 2 && charBuf[0].isHighSurrogate() && charBuf[1].isLowSurrogate() ->
            0x10000 + ((charBuf[0].code - 0xD800) shl 10) + (charBuf[1].code - 0xDC00)
        charBuf[0].isSurrogate() -> 0xFFFD
        else -> charBuf[0].code
    }

    /**
     * Measures a single UTF-32 code point via Skia `getUTF32Glyph` + `getWidths` instead of
     * `Font.measureTextWidth`, which suffers from a Skiko Native UTF-8/UTF-16 mismatch
     * (`toInterop(String)` passes UTF-8 bytes while `_nMeasureTextWidth` reads `len * 2` bytes
     * as `SkTextEncoding::kUTF16`).
     */
    private fun measureSingleCodePointWidth(font: Font, codePoint: Int): Float {
        singleGlyphBuf[0] = font.getUTF32Glyph(codePoint)
        return font.getWidths(singleGlyphBuf).firstOrNull() ?: 0f
    }

    /**
     * Measures a single-font slice `text[start until end]` via Skia `getUTF32Glyphs` + `getWidths`,
     * avoiding Skiko Native's broken `Font.measureTextWidth`.
     */
    private fun measureFontRunWidth(font: Font, text: String, start: Int, end: Int): Float {
        val codePoints = decodeUtf32CodePoints(text, start, end)
        if (codePoints.isEmpty()) return 0f
        val glyphs = font.getUTF32Glyphs(codePoints)
        var total = 0f
        if (glyphs.isNotEmpty()) {
            val widths = font.getWidths(glyphs)
            for (width in widths) {
                total += width
            }
        }
        return total
    }

    private inline fun forEachFontRunSpan(
        text: String,
        useBold: Boolean,
        onRun: (runStart: Int, runEnd: Int, font: Font) -> Unit
    ) {
        if (text.isEmpty()) return
        var i = 0
        var runStart = 0
        var runFont: Font? = null
        while (i < text.length) {
            val first = text[i]
            val step = if (first.isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()) 2 else 1
            val cp = if (step == 2) {
                0x10000 + ((first.code - 0xD800) shl 10) + (text[i + 1].code - 0xDC00)
            } else if (first.isSurrogate()) {
                0xFFFD
            } else {
                first.code
            }
            val cpFont = resolveFontForCodePoint(cp, useBold)
            if (runFont != null && runFont !== cpFont) {
                onRun(runStart, i, runFont)
                runStart = i
            }
            runFont = cpFont
            i += step
        }
        if (runFont != null && runStart < text.length) {
            onRun(runStart, text.length, runFont)
        }
    }

    override fun resetBaseTextStyle(textSizePx: Float, isMonochrome: Boolean) {
        if (closed.value != 0) return
        clearGlyphOverrides()
        currentTextSizePx = textSizePx
        currentIsMonochrome = isMonochrome
        applyStyleToFont(regularFont)
        applyStyleToFont(boldFont)
    }

    override fun setTextSize(textSizePx: Float) {
        if (closed.value != 0) return
        currentTextSizePx = textSizePx
        regularFont.size = textSizePx
        boldFont.size = textSizePx
    }

    override fun fontMetrics(textSizePx: Float, isMonochrome: Boolean): TerminalFontMetrics {
        if (closed.value != 0) return TerminalFontMetrics(ascent = 0f, descent = 0f, leading = 0f)
        resetBaseTextStyle(textSizePx, isMonochrome)
        val fm = regularFont.metrics
        return TerminalFontMetrics(ascent = fm.ascent, descent = fm.descent, leading = fm.leading)
    }

    override fun measureMonospaceAdvance(textSizePx: Float): Float {
        if (closed.value != 0) return 0f
        clearGlyphOverrides()
        currentTextSizePx = textSizePx
        applyStyleToFont(regularFont)
        return measureSingleCodePointWidth(regularFont, 'M'.code)
    }

    override fun measureText(text: String, textSizePx: Float, fakeBold: Boolean): Float {
        if (closed.value != 0 || text.isEmpty()) return 0f
        clearGlyphOverrides()
        currentTextSizePx = textSizePx
        var totalWidth = 0f
        forEachFontRunSpan(text, useBold = false) { runStart, runEnd, font ->
            applyStyleToFont(font, sizePx = textSizePx, fakeBold = fakeBold, skewX = 0f, scaleX = 1f)
            totalWidth += measureFontRunWidth(font, text, runStart, runEnd)
        }
        return totalWidth
    }

    override fun measureChars(count: Int): Float {
        if (closed.value != 0 || count <= 0) return 0f
        val clampedCount = count.coerceAtMost(charBuf.size)
        val isSingleCodePoint = clampedCount == 1 ||
            (clampedCount == 2 && charBuf[0].isHighSurrogate() && charBuf[1].isLowSurrogate())
        return if (isSingleCodePoint) {
            val codePoint = decodeCharBufCodePoint(clampedCount)
            val font = resolveFontForCodePoint(codePoint, currentUseBold)
            applyStyleToFont(font)
            measureSingleCodePointWidth(font, codePoint)
        } else {
            var totalWidth = 0f
            for (i in 0 until clampedCount) {
                val cp = if (charBuf[i].isSurrogate()) 0xFFFD else charBuf[i].code
                val font = resolveFontForCodePoint(cp, currentUseBold)
                applyStyleToFont(font)
                totalWidth += measureSingleCodePointWidth(font, cp)
            }
            totalWidth
        }
    }

    override fun configureGlyphStyle(
        colorArgb: Int,
        useBoldTypeface: Boolean,
        useFakeBold: Boolean,
        skewX: Float,
        useFillAndStroke: Boolean,
        strokeWidthPx: Float
    ) {
        if (closed.value != 0) return
        textPaint.color = colorArgb
        currentUseBold = useBoldTypeface
        currentFakeBold = useFakeBold
        currentSkewX = skewX
        if (useFillAndStroke) {
            textPaint.mode = PaintMode.STROKE_AND_FILL
            textPaint.strokeWidth = strokeWidthPx
        } else {
            textPaint.mode = PaintMode.FILL
            textPaint.strokeWidth = 0f
        }
    }

    override fun drawChars(count: Int, x: Float, baselineY: Float, scaleX: Float) {
        if (closed.value != 0 || count <= 0) return
        val clampedCount = count.coerceAtMost(charBuf.size)
        val canvas = requireCanvas()
        val font = resolveFontForCodePoint(decodeCharBufCodePoint(clampedCount), currentUseBold)
        applyStyleToFont(font, scaleX = scaleX)
        canvas.drawString(charBuf.concatToString(0, clampedCount), x, baselineY, font, textPaint)
        if (scaleX != 1f) {
            font.scaleX = 1f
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
        if (closed.value != 0 || text.isEmpty()) return
        clearGlyphOverrides()
        currentTextSizePx = textSizePx
        textPaint.color = colorArgb
        val canvas = requireCanvas()
        var cursorX = x
        forEachFontRunSpan(text, useBold = false) { runStart, runEnd, font ->
            applyStyleToFont(font, sizePx = textSizePx, fakeBold = fakeBold, skewX = 0f, scaleX = 1f)
            val runText = if (runStart == 0 && runEnd == text.length) text else text.substring(runStart, runEnd)
            canvas.drawString(runText, cursorX, baselineY, font, textPaint)
            cursorX += measureFontRunWidth(font, text, runStart, runEnd)
        }
    }
}

/**
 * UIKit-backed [TerminalHostViewBridge] providing native tactile long-press feedback on iOS.
 */
internal class IosViewHostBridge : TerminalHostViewBridge {
    private val impactGenerator = UIImpactFeedbackGenerator(UIImpactFeedbackStyle.UIImpactFeedbackStyleMedium)

    override fun performLongPressHaptic() {
        impactGenerator.prepare()
        impactGenerator.impactOccurred()
    }

    override fun requestDisplayRefresh() = Unit
}

@Composable
internal actual fun rememberScopedTerminalCanvasBackend(typeface: PlatformTypeface): ScopedTerminalCanvasBackend {
    val backend = remember(typeface) { IosTerminalCanvasBackend(typeface) }
    DisposableEffect(backend) {
        onDispose {
            backend.close()
        }
    }
    return backend
}

@Composable
internal actual fun rememberTerminalHostViewBridge(): TerminalHostViewBridge = remember { IosViewHostBridge() }

@Composable
internal actual fun rememberTerminalLifecycleStarted(): Boolean {
    var started by remember {
        mutableStateOf(
            UIApplication.sharedApplication.applicationState != UIApplicationState.UIApplicationStateBackground
        )
    }
    DisposableEffect(Unit) {
        val center = NSNotificationCenter.defaultCenter
        val bgToken = center.addObserverForName(
            name = UIApplicationDidEnterBackgroundNotification,
            `object` = null,
            queue = NSOperationQueue.mainQueue
        ) { started = false }
        val fgToken = center.addObserverForName(
            name = UIApplicationWillEnterForegroundNotification,
            `object` = null,
            queue = NSOperationQueue.mainQueue
        ) { started = true }
        val activeToken = center.addObserverForName(
            name = UIApplicationDidBecomeActiveNotification,
            `object` = null,
            queue = NSOperationQueue.mainQueue
        ) { started = true }
        onDispose {
            center.removeObserver(bgToken)
            center.removeObserver(fgToken)
            center.removeObserver(activeToken)
        }
    }
    return started
}

@Composable
internal actual fun <T> StateFlow<T>.collectTerminalState(): State<T> {
    val started = rememberTerminalLifecycleStarted()
    val state = remember(this) { mutableStateOf(value) }
    LaunchedEffect(this, started) {
        if (started) {
            collect { state.value = it }
        }
    }
    return state
}
