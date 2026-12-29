/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.terminal

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private const val READ_ONLY_REF_TEXT_SIZE_PX = 20f
private const val READ_ONLY_MIN_TEXT_SIZE_PX = 3.5f
private const val READ_ONLY_MAX_TEXT_SIZE_PX = 48f
private const val READ_ONLY_MIN_ZOOM = 1f
private const val READ_ONLY_MAX_ZOOM = 3.5f
private const val READ_ONLY_ZOOM_ACTIVE_EPSILON = 1.01f

@Immutable
data class ReadOnlyTerminalConfig(
    val typeface: PlatformTypeface? = defaultMonospaceTypeface(),
    val showCursor: Boolean = false,
    val minFrameIntervalMs: Long = 33L,
    val enablePinchZoomAndPan: Boolean = false,
    val zoomResetLabel: String = "Fit",
    val processRowFontScale: Float = DEFAULT_PROCESS_ROW_FONT_SCALE
)

internal fun computeAutoFitScale(viewportSize: Size, cols: Int, rows: Int, refCellSize: Size): Float {
    val safeW = viewportSize.width.coerceAtLeast(1f)
    val safeH = viewportSize.height.coerceAtLeast(1f)
    val safeCols = cols.coerceAtLeast(1)
    val safeRows = rows.coerceAtLeast(1)
    val safeCellW = refCellSize.width.coerceAtLeast(0.5f)
    val safeCellH = refCellSize.height.coerceAtLeast(0.5f)
    return minOf(safeW / (safeCols * safeCellW), safeH / (safeRows * safeCellH))
}

internal fun clampReadOnlyTerminalPan(pan: Offset, contentSize: Size, viewportSize: Size): Offset {
    val maxPanX = ((contentSize.width - viewportSize.width) * 0.5f).coerceAtLeast(0f)
    val maxPanY = ((contentSize.height - viewportSize.height) * 0.5f).coerceAtLeast(0f)
    return Offset(
        x = if (maxPanX <= 0f) 0f else pan.x.coerceIn(-maxPanX, maxPanX),
        y = if (maxPanY <= 0f) 0f else pan.y.coerceIn(-maxPanY, maxPanY)
    )
}

/**
 * Strictly read-only, non-resizing VT100/ANSI/TrueColor Canvas view that auto-fits the observed
 * remote `(cols × rows)` grid cleanly inside any viewport without wrapping lines or emitting
 * PTY resize/input events.
 */
@Composable
fun AutoFitReadOnlyTerminalView(
    emulator: TerminalEmulator,
    palette: TerminalPaletteSpec,
    config: ReadOnlyTerminalConfig = ReadOnlyTerminalConfig(),
    onTap: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val isStarted = rememberTerminalLifecycleStarted()

    var displayedTick by remember(emulator) { mutableLongStateOf(emulator.renderVersion.value) }
    LaunchedEffect(emulator, config.minFrameIntervalMs, isStarted) {
        if (!isStarted) return@LaunchedEffect
        var lastEmitMs = 0L
        emulator.renderVersion.collect {
            if (config.minFrameIntervalMs > 0L && lastEmitMs > 0L) {
                val remaining = config.minFrameIntervalMs - (TerminalMonotonicClock.nowMs() - lastEmitMs)
                if (remaining > 0L) delay(remaining)
            }
            displayedTick = emulator.renderVersion.value
            lastEmitMs = TerminalMonotonicClock.nowMs()
        }
    }

    var viewportW by remember { mutableIntStateOf(0) }
    var viewportH by remember { mutableIntStateOf(0) }
    var zoom by remember(emulator, config.enablePinchZoomAndPan) { mutableFloatStateOf(READ_ONLY_MIN_ZOOM) }
    var pan by remember(emulator, config.enablePinchZoomAndPan) { mutableStateOf(Offset.Zero) }

    val baseTypeface = config.typeface ?: defaultMonospaceTypeface()
    val backend = rememberScopedTerminalCanvasBackend(baseTypeface)
    val metricsCache = remember(backend) { ReadOnlyAutoFitMetricsCache() }

    val gestureModifier = buildReadOnlyGestureModifier(
        emulator = emulator,
        enablePinchZoomAndPan = config.enablePinchZoomAndPan,
        onTap = onTap,
        onTransform = { zoomChange, panChange ->
            val nextZoom = (zoom * zoomChange).coerceIn(READ_ONLY_MIN_ZOOM, READ_ONLY_MAX_ZOOM)
            zoom = nextZoom
            pan = if (nextZoom <= READ_ONLY_ZOOM_ACTIVE_EPSILON) Offset.Zero else pan + panChange
        },
        onDoubleTapReset = {
            zoom = READ_ONLY_MIN_ZOOM
            pan = Offset.Zero
        }
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(palette.defaultBg))
            .onSizeChanged { sz ->
                if (sz.width != viewportW || sz.height != viewportH) {
                    viewportW = sz.width
                    viewportH = sz.height
                }
            }
            .then(gestureModifier)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val tick = displayedTick
            if (tick < 0L || size.width <= 1f || size.height <= 1f) return@Canvas
            drawIntoCanvas { canvas ->
                backend.drawOnComposeCanvas(canvas) { activeBackend ->
                    emulator.withLock {
                        val metrics = metricsCache.resolve(
                            backend = activeBackend,
                            isMono = palette.isMonochrome,
                            viewportSize = size,
                            cols = cols,
                            rows = rows,
                            zoom = zoom,
                            pan = pan
                        )
                        activeBackend.save()
                        activeBackend.clipRect(0f, 0f, size.width, size.height)
                        drawTerminalBufferCells(
                            backend = activeBackend,
                            emulator = this,
                            drawCtx = TerminalCellDrawContext(
                                palette = palette,
                                metrics = metrics,
                                drawCursor = config.showCursor,
                                drawDiffGutter = false,
                                processRowFontScale = config.processRowFontScale
                            )
                        )
                        activeBackend.restore()
                    }
                }
            }
        }

        if (config.enablePinchZoomAndPan && zoom > READ_ONLY_ZOOM_ACTIVE_EPSILON) {
            ReadOnlyZoomResetPill(
                zoom = zoom,
                resetLabel = config.zoomResetLabel,
                palette = palette,
                onReset = {
                    zoom = READ_ONLY_MIN_ZOOM
                    pan = Offset.Zero
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
            )
        }
    }
}

private fun buildReadOnlyGestureModifier(
    emulator: TerminalEmulator,
    enablePinchZoomAndPan: Boolean,
    onTap: (() -> Unit)?,
    onTransform: (zoomChange: Float, panChange: Offset) -> Unit,
    onDoubleTapReset: () -> Unit
): Modifier = when {
    enablePinchZoomAndPan -> {
        Modifier
            .pointerInput(emulator) {
                detectTransformGestures { _, panChange, zoomChange, _ ->
                    onTransform(zoomChange, panChange)
                }
            }
            .pointerInput(emulator) {
                detectTapGestures(onDoubleTap = { onDoubleTapReset() })
            }
    }
    onTap != null -> Modifier.clickable(onClick = onTap)
    else -> Modifier
}

internal class ReadOnlyAutoFitMetricsCache {
    private var cachedIsMono: Boolean = false
    private var cachedViewportWidth: Float = Float.NaN
    private var cachedViewportHeight: Float = Float.NaN
    private var cachedCols: Int = -1
    private var cachedRows: Int = -1
    private var cachedZoom: Float = Float.NaN
    private var cachedPanX: Float = Float.NaN
    private var cachedPanY: Float = Float.NaN
    private var cachedMetrics: TerminalGridMetrics? = null

    private fun matchesLayout(isMono: Boolean, viewportSize: Size, cols: Int, rows: Int): Boolean {
        val sameViewport = cachedIsMono == isMono &&
            cachedViewportWidth == viewportSize.width &&
            cachedViewportHeight == viewportSize.height
        return sameViewport && cachedCols == cols && cachedRows == rows
    }

    private fun matchesTransform(zoom: Float, pan: Offset): Boolean =
        cachedZoom == zoom && cachedPanX == pan.x && cachedPanY == pan.y

    @Suppress("LongParameterList")
    fun resolve(
        backend: TerminalCanvasBackend,
        isMono: Boolean,
        viewportSize: Size,
        cols: Int,
        rows: Int,
        zoom: Float,
        pan: Offset
    ): TerminalGridMetrics {
        val existing = cachedMetrics
        if (existing != null &&
            matchesLayout(isMono, viewportSize, cols, rows) &&
            matchesTransform(zoom, pan)
        ) {
            return existing
        }
        val measured = measureAutoFitGridMetrics(
            backend = backend,
            isMono = isMono,
            viewportSize = viewportSize,
            cols = cols,
            rows = rows,
            zoom = zoom,
            pan = pan
        )
        cachedIsMono = isMono
        cachedViewportWidth = viewportSize.width
        cachedViewportHeight = viewportSize.height
        cachedCols = cols
        cachedRows = rows
        cachedZoom = zoom
        cachedPanX = pan.x
        cachedPanY = pan.y
        cachedMetrics = measured
        return measured
    }
}

@Suppress("LongParameterList")
internal fun measureAutoFitGridMetrics(
    backend: TerminalCanvasBackend,
    isMono: Boolean,
    viewportSize: Size,
    cols: Int,
    rows: Int,
    zoom: Float,
    pan: Offset
): TerminalGridMetrics {
    val refFm = backend.fontMetrics(READ_ONLY_REF_TEXT_SIZE_PX, isMono)
    val refCellW = backend.measureMonospaceAdvance(READ_ONLY_REF_TEXT_SIZE_PX).coerceAtLeast(1f)
    // Omit extra leading gap so btop Braille curves & box-drawing borders connect cleanly.
    val refCellH = (refFm.descent - refFm.ascent + refFm.leading).coerceAtLeast(1f)
    val initialScale = computeAutoFitScale(viewportSize, cols, rows, Size(refCellW, refCellH))
    val firstPassSizePx = (READ_ONLY_REF_TEXT_SIZE_PX * initialScale)
        .coerceIn(READ_ONLY_MIN_TEXT_SIZE_PX, READ_ONLY_MAX_TEXT_SIZE_PX)

    val refinedFm = backend.fontMetrics(firstPassSizePx, isMono)
    val refinedW = backend.measureMonospaceAdvance(firstPassSizePx).coerceAtLeast(1f)
    val refinedH = (refinedFm.descent - refinedFm.ascent + refinedFm.leading).coerceAtLeast(1f)
    val correction = computeAutoFitScale(viewportSize, cols, rows, Size(refinedW, refinedH)).coerceAtMost(1f)

    val safeZoom = zoom.coerceIn(READ_ONLY_MIN_ZOOM, READ_ONLY_MAX_ZOOM)
    val finalTextSizePx = (firstPassSizePx * correction * safeZoom)
        .coerceIn(READ_ONLY_MIN_TEXT_SIZE_PX, READ_ONLY_MAX_TEXT_SIZE_PX * READ_ONLY_MAX_ZOOM)

    val finalFm = backend.fontMetrics(finalTextSizePx, isMono)
    val cellW = backend.measureMonospaceAdvance(finalTextSizePx).coerceAtLeast(1f)
    val cellH = (finalFm.descent - finalFm.ascent + finalFm.leading).coerceAtLeast(1f)
    val contentSize = Size(cellW * cols.coerceAtLeast(1), cellH * rows.coerceAtLeast(1))
    val clampedPan = if (safeZoom > READ_ONLY_ZOOM_ACTIVE_EPSILON) {
        clampReadOnlyTerminalPan(pan, contentSize, viewportSize)
    } else {
        Offset.Zero
    }
    return TerminalGridMetrics(
        textSizePx = finalTextSizePx,
        cellWidth = cellW,
        cellHeight = cellH,
        baselineOffset = -finalFm.ascent,
        originX = (viewportSize.width - contentSize.width) * 0.5f + clampedPan.x,
        originY = (viewportSize.height - contentSize.height) * 0.5f + clampedPan.y
    )
}

@Composable
private fun ReadOnlyZoomResetPill(
    zoom: Float,
    resetLabel: String,
    palette: TerminalPaletteSpec,
    onReset: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor = if (palette.isLight) Color(palette.defaultBg) else Color(0xCC111622)
    val fgColor = Color(palette.defaultFg)
    val borderColor = fgColor.copy(alpha = if (palette.isMonochrome) 1f else 0.45f)
    val shape = RoundedCornerShape(999.dp)
    val zoomText = remember(zoom, resetLabel) {
        formatZoomResetLabel(zoom, resetLabel)
    }
    Box(
        modifier = modifier
            .clip(shape)
            .background(bgColor)
            .border(1.dp, borderColor, shape)
            .clickable(onClick = onReset)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        BasicText(
            text = zoomText,
            style = TextStyle(
                color = fgColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace
            )
        )
    }
}
